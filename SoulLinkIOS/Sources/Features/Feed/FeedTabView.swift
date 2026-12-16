import Combine
import SwiftUI
import UIKit

// MARK: - Feed ViewModel (iOS 16.0 ObservableObject)

@MainActor
final class FeedViewModel: ObservableObject {
    @Published var posts: [FeedPostRecord] = []
    @Published var storyBuckets: [StoryAuthorBucketRecord] = []
    @Published var userReactions: [String: FeedReactionKind] = [:]
    @Published var isLoadingFeed: Bool = false
    @Published var isLoadingStories: Bool = false
    @Published var errorMessage: String?

    private var hasLoadedOnce: Bool = false
    private var cancellables: Set<AnyCancellable> = []

    func bindEvents(from engineManager: EngineManager) {
        guard cancellables.isEmpty else { return }
        engineManager.eventBridge.eventsPublisher
            .sink { [weak self] event in
                guard let self else { return }
                if case .feedSnapshotUpdated(let snapshot) = event, !snapshot.feedPosts.isEmpty {
                    if self.posts.isEmpty {
                        self.posts = snapshot.feedPosts
                    }
                }
            }
            .store(in: &cancellables)
    }

    func loadInitialIfNeeded(using engineManager: EngineManager) async {
        bindEvents(from: engineManager)
        if posts.isEmpty, let engine = engineManager.engine {
            if let cached = try? engine.getCachedFeedPosts(bucket: "FEED"), !cached.isEmpty {
                self.posts = cached
                seedDefaultReactions(from: cached)
            }
        }
        guard !hasLoadedOnce else { return }
        hasLoadedOnce = true
        await refreshAll(using: engineManager)
    }

    func refreshAll(using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        isLoadingFeed = true
        isLoadingStories = true
        errorMessage = nil

        do {
            let recommended = try await fetchRecommendedPosts(using: engineManager)
            if !recommended.isEmpty {
                self.posts = recommended
                seedDefaultReactions(from: recommended)
            } else {
                let fetched = try await engine.fetchFeedPosts()
                self.posts = fetched
                seedDefaultReactions(from: fetched)
            }
        } catch {
            do {
                let fetched = try await engine.fetchFeedPosts()
                self.posts = fetched
                seedDefaultReactions(from: fetched)
            } catch let fallbackError {
                self.errorMessage = EngineManager.formatCoreError(fallbackError)
            }
        }
        isLoadingFeed = false

        do {
            self.storyBuckets = try await engine.fetchActiveStories()
        } catch {
            // Keep existing story buckets if story fetch fails temporarily
        }
        isLoadingStories = false
    }

    private func fetchRecommendedPosts(using engineManager: EngineManager) async throws -> [FeedPostRecord] {
        let response = try await engineManager.sendSignedJsonRequest(
            method: "GET",
            path: "/api/v1/feed/recommended?limit=20"
        )
        let data = (response["data"] as? [String: Any]) ?? response
        let rawPosts = data["posts"] as? [[String: Any]] ?? []
        var parsedPosts: [FeedPostRecord] = []
        parsedPosts.reserveCapacity(rawPosts.count)

        for item in rawPosts {
            guard let record = FeedPostRecord.fromApiJson(item) else { continue }
            parsedPosts.append(record)
            if record.isLiked {
                let reactionStr = (item["user_reaction"] as? String) ?? (item["my_reaction"] as? String)
                if let kind = FeedReactionKind.from(key: reactionStr) {
                    userReactions[record.id] = kind
                }
            }
        }
        return parsedPosts
    }

    func refreshStoriesOnly(using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        isLoadingStories = true
        defer { isLoadingStories = false }
        if let buckets = try? await engine.fetchActiveStories() {
            self.storyBuckets = buckets
        }
    }

    func prependCreatedPost(_ post: FeedPostRecord) {
        posts.removeAll { $0.id == post.id }
        posts.insert(post, at: 0)
    }

    func markStoryViewedLocally(storyId: String) {
        storyBuckets = storyBuckets.map { bucket in
            let updatedStories = bucket.stories.map { st -> StoryRecord in
                guard st.id == storyId else { return st }
                return StoryRecord(
                    id: st.id,
                    authorId: st.authorId,
                    authorUsername: st.authorUsername,
                    authorDisplayName: st.authorDisplayName,
                    authorAvatarUrl: st.authorAvatarUrl,
                    mediaType: st.mediaType,
                    mediaUrl: st.mediaUrl,
                    thumbnailUrl: st.thumbnailUrl,
                    caption: st.caption,
                    captionColorArgb: st.captionColorArgb,
                    musicTrackId: st.musicTrackId,
                    isArchived: st.isArchived,
                    isViewed: true,
                    isExpired: st.isExpired,
                    isMine: st.isMine,
                    userReaction: st.userReaction,
                    totalReactions: st.totalReactions,
                    createdAtMs: st.createdAtMs,
                    expiresAtMs: st.expiresAtMs
                )
            }
            let stillHasUnviewed = updatedStories.contains { !$0.isViewed }
            return StoryAuthorBucketRecord(
                authorId: bucket.authorId,
                authorUsername: bucket.authorUsername,
                authorDisplayName: bucket.authorDisplayName,
                authorAvatarUrl: bucket.authorAvatarUrl,
                isMine: bucket.isMine,
                hasUnviewed: stillHasUnviewed,
                stories: updatedStories
            )
        }
    }

    func toggleQuickLike(post: FeedPostRecord, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        let prevLiked = post.isLiked
        let prevCount = post.likesCount
        let prevReaction = userReactions[post.id]

        let nextLiked = !prevLiked
        let nextCount = prevLiked ? max(0, prevCount - 1) : prevCount + 1

        HapticFeedback.light()
        if nextLiked {
            FeedEventTracker.shared.trackLike(post: post)
        }
        updatePost(id: post.id, isLiked: nextLiked, likesCount: nextCount)
        userReactions[post.id] = nextLiked ? .heart : nil

        do {
            let authoritativeCount = try await engine.togglePostLike(
                postId: post.id,
                currentlyLiked: prevLiked
            )
            updatePost(id: post.id, isLiked: nextLiked, likesCount: authoritativeCount)
        } catch {
            // Rollback on failure
            updatePost(id: post.id, isLiked: prevLiked, likesCount: prevCount)
            userReactions[post.id] = prevReaction
        }
    }

    func selectReaction(
        post: FeedPostRecord,
        reaction: FeedReactionKind,
        using engineManager: EngineManager
    ) async {
        guard let engine = engineManager.engine else { return }
        let prevLiked = post.isLiked
        let prevCount = post.likesCount
        let prevReaction = userReactions[post.id]

        let isRemoving = prevLiked && prevReaction == reaction
        let nextLiked = !isRemoving
        let nextCount: Int64
        if isRemoving {
            nextCount = max(0, prevCount - 1)
        } else if prevLiked {
            nextCount = prevCount
        } else {
            nextCount = prevCount + 1
        }

        HapticFeedback.light()
        if nextLiked {
            FeedEventTracker.shared.trackLike(post: post)
        }
        updatePost(id: post.id, isLiked: nextLiked, likesCount: nextCount)
        userReactions[post.id] = nextLiked ? reaction : nil

        do {
            let response: [String: Any]
            if isRemoving {
                response = try await engineManager.sendSignedJsonRequest(
                    method: "DELETE",
                    path: "/api/v1/posts/\(post.id)/react"
                )
            } else {
                response = try await engineManager.sendSignedJsonRequest(
                    method: "POST",
                    path: "/api/v1/posts/\(post.id)/react",
                    jsonObject: [
                        "reaction_type": reaction.rawValue,
                        "reaction": reaction.rawValue,
                    ]
                )
            }
            if let data = response["data"] as? [String: Any] {
                let serverLikes = (data["likes_count"] as? NSNumber)?.int64Value ?? nextCount
                let serverLiked = (data["is_liked"] as? Bool) ?? nextLiked
                let serverReactionStr = data["user_reaction"] as? String
                updatePost(id: post.id, isLiked: serverLiked, likesCount: serverLikes)
                userReactions[post.id] = serverLiked ? (FeedReactionKind.from(key: serverReactionStr) ?? reaction) : nil
            }
        } catch {
            // Fallback to Rust Core `togglePostLike` if extended multi-react endpoint fails
            do {
                let authoritativeCount = try await engine.togglePostLike(
                    postId: post.id,
                    currentlyLiked: prevLiked
                )
                updatePost(id: post.id, isLiked: !prevLiked, likesCount: authoritativeCount)
                userReactions[post.id] = !prevLiked ? reaction : nil
            } catch {
                updatePost(id: post.id, isLiked: prevLiked, likesCount: prevCount)
                userReactions[post.id] = prevReaction
            }
        }
    }

    func toggleBookmark(post: FeedPostRecord, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        let prevBookmarked = post.isBookmarked
        HapticFeedback.light()
        updatePost(id: post.id, isBookmarked: !prevBookmarked)

        do {
            let authoritative = try await engine.togglePostBookmark(postId: post.id)
            updatePost(id: post.id, isBookmarked: authoritative)
        } catch {
            updatePost(id: post.id, isBookmarked: prevBookmarked)
        }
    }

    func incrementCommentCount(postId: String) {
        guard let idx = posts.firstIndex(where: { $0.id == postId }) else { return }
        let p = posts[idx]
        posts[idx] = copyPost(p, commentsCount: p.commentsCount + 1)
    }

    func deletePost(_ post: FeedPostRecord, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        let backup = posts
        posts.removeAll { $0.id == post.id }
        do {
            try await engine.deleteFeedPost(postId: post.id)
            HapticFeedback.success()
        } catch {
            posts = backup
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func seedDefaultReactions(from list: [FeedPostRecord]) {
        for p in list where p.isLiked && userReactions[p.id] == nil {
            userReactions[p.id] = .heart
        }
    }

    private func updatePost(
        id: String,
        isLiked: Bool? = nil,
        likesCount: Int64? = nil,
        isBookmarked: Bool? = nil
    ) {
        guard let idx = posts.firstIndex(where: { $0.id == id }) else { return }
        posts[idx] = copyPost(
            posts[idx],
            likesCount: likesCount,
            isLiked: isLiked,
            isBookmarked: isBookmarked
        )
    }

    private func copyPost(
        _ p: FeedPostRecord,
        likesCount: Int64? = nil,
        commentsCount: Int64? = nil,
        isLiked: Bool? = nil,
        isBookmarked: Bool? = nil
    ) -> FeedPostRecord {
        p.updating(
            likesCount: likesCount,
            commentsCount: commentsCount,
            isLiked: isLiked,
            isBookmarked: isBookmarked
        )
    }
}

private enum FeedTabMode: String, CaseIterable, Identifiable {
    case feed = "Bảng tin"
    case clips = "Clips"

    var id: String { rawValue }
}

// MARK: - FeedTabView

struct FeedTabView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @StateObject private var vm = FeedViewModel()

    let onOpenMessages: () -> Void
    let onOpenCouple: () -> Void
    let onOpenCommunityGroups: () -> Void

    @State private var activeTabMode: FeedTabMode = .feed
    @State private var showCreatePostSheet: Bool = false
    @State private var showCreateStorySheet: Bool = false
    @State private var showStoryArchiveSheet: Bool = false
    @State private var activeStoryBucketIndex: Int?
    @State private var commentingPost: FeedPostRecord?
    @State private var sharingPostText: String?
    @State private var expandedReactionPostId: String?

    var body: some View {
        VStack(spacing: 0) {
            feedTopHeader
            feedModeSwitcherBar
            Divider().opacity(0.45)

            if activeTabMode == .clips {
                ReelsClipsView(bottomOverlayPadding: layoutMetrics.bottomTabBarClearance)
                    .environmentObject(engineManager)
            } else {
                ScrollView {
                LazyVStack(spacing: layoutMetrics.sectionSpacing) {
                    feedQuickBar

                    StoryBarView(
                        buckets: vm.storyBuckets,
                        isLoading: vm.isLoadingStories,
                        onSelectBucket: { idx in
                            activeStoryBucketIndex = idx
                        },
                        onCreateStoryTap: {
                            showCreateStorySheet = true
                        },
                        onOpenArchiveTap: {
                            showStoryArchiveSheet = true
                        }
                    )

                    if let errorMsg = vm.errorMessage, !errorMsg.isEmpty {
                        HStack(spacing: 8) {
                            Image(systemName: "exclamationmark.triangle.fill")
                                .foregroundColor(AppPalette.warning)
                            Text(errorMsg)
                                .font(.caption)
                                .foregroundColor(AppPalette.textPrimary)
                                .frame(maxWidth: .infinity, alignment: .leading)
                            Button("Thử lại") {
                                Task { await vm.refreshAll(using: engineManager) }
                            }
                            .font(.caption.weight(.bold))
                            .foregroundColor(AppPalette.primary)
                        }
                        .padding(12)
                        .background(AppPalette.warningSoft)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    if vm.isLoadingFeed && vm.posts.isEmpty {
                        VStack(spacing: 10) {
                            ProgressView()
                            Text("Đang tải bảng tin DoffZuck...")
                                .font(.footnote)
                                .foregroundColor(AppPalette.textSecondary)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 48)
                        .solidCard(padding: layoutMetrics.cardPadding)
                    } else if vm.posts.isEmpty {
                        VStack(spacing: 12) {
                            Image(systemName: "newspaper.fill")
                                .font(.system(size: 36))
                                .foregroundColor(AppPalette.primary)
                            Text("Chưa có bài viết nào")
                                .font(layoutMetrics.headlineFont)
                                .foregroundColor(AppPalette.textPrimary)
                            Text("Hãy chia sẻ khoảnh khắc, hình ảnh hoặc video đầu tiên lên bảng tin DoffZuck.")
                                .font(.footnote)
                                .foregroundColor(AppPalette.textSecondary)
                                .multilineTextAlignment(.center)
                            Button("Tạo bài viết mới") {
                                HapticFeedback.light()
                                showCreatePostSheet = true
                            }
                            .buttonStyle(SolidPrimaryButtonStyle())
                            .padding(.top, 4)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 16)
                        .solidCard(padding: layoutMetrics.cardPadding)
                    } else {
                        ForEach(vm.posts, id: \.id) { post in
                            FeedPostCardView(
                                post: post,
                                selectedReaction: vm.userReactions[post.id],
                                isOwnPost: isOwnPost(post),
                                isReactionTrayOpen: expandedReactionPostId == post.id,
                                onToggleReactionTray: {
                                    withAnimation(.easeInOut(duration: 0.16)) {
                                        expandedReactionPostId = expandedReactionPostId == post.id ? nil : post.id
                                    }
                                },
                                onQuickLike: {
                                    expandedReactionPostId = nil
                                    Task { await vm.toggleQuickLike(post: post, using: engineManager) }
                                },
                                onSelectReaction: { rx in
                                    expandedReactionPostId = nil
                                    Task { await vm.selectReaction(post: post, reaction: rx, using: engineManager) }
                                },
                                onOpenComments: {
                                    HapticFeedback.light()
                                    commentingPost = post
                                },
                                onSharePost: {
                                    HapticFeedback.light()
                                    FeedEventTracker.shared.trackShare(post: post)
                                    let shareHeader = post.authorDisplayName.isEmpty ? post.authorUsername : post.authorDisplayName
                                    let snippet = post.content.trimmingCharacters(in: .whitespacesAndNewlines)
                                    sharingPostText = snippet.isEmpty
                                        ? "Xem bài viết của \(shareHeader) trên DoffZuck"
                                        : "\(shareHeader): \(snippet)"
                                },
                                onToggleBookmark: {
                                    Task { await vm.toggleBookmark(post: post, using: engineManager) }
                                },
                                onDeletePost: {
                                    Task { await vm.deletePost(post, using: engineManager) }
                                }
                            )
                            .onAppear {
                                FeedEventTracker.shared.beginImpression(post: post)
                            }
                            .onDisappear {
                                FeedEventTracker.shared.endImpression(postId: post.id)
                            }
                        }
                    }
                }
                .padding(.horizontal, layoutMetrics.horizontalPadding)
                .padding(.top, 12)
                .padding(.bottom, layoutMetrics.bottomTabBarClearance)
                .frame(maxWidth: .infinity)
            }
            .refreshable {
                await vm.refreshAll(using: engineManager)
            }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppPalette.background.ignoresSafeArea())
        .task {
            FeedEventTracker.shared.startIfNeeded()
            await vm.loadInitialIfNeeded(using: engineManager)
        }
        .onDisappear {
            FeedEventTracker.shared.endAllImpressions()
            Task { await FeedEventTracker.shared.flushNow() }
        }
        .onReceive(engineManager.$latestCreatedPost) { created in
            if let created {
                vm.prependCreatedPost(created)
            }
        }
        .sheet(isPresented: $showCreatePostSheet) {
            CreatePostSheetView { created in
                vm.prependCreatedPost(created)
            }
            .environmentObject(engineManager)
            .environmentObject(layoutMetrics)
        }
        .sheet(isPresented: $showCreateStorySheet) {
            CreateStorySheetView { _ in
                Task { await vm.refreshStoriesOnly(using: engineManager) }
            }
            .environmentObject(engineManager)
            .environmentObject(layoutMetrics)
        }
        .sheet(isPresented: $showStoryArchiveSheet) {
            StoryArchiveSheetView {
                Task { await vm.refreshStoriesOnly(using: engineManager) }
            }
            .environmentObject(engineManager)
            .environmentObject(layoutMetrics)
        }
        .sheet(item: $commentingPost) { activePost in
            CommentsSheetView(post: activePost) {
                vm.incrementCommentCount(postId: activePost.id)
                FeedEventTracker.shared.trackComment(post: activePost)
            }
            .environmentObject(engineManager)
            .environmentObject(layoutMetrics)
        }
        .sheet(isPresented: Binding(
            get: { sharingPostText != nil },
            set: { if !$0 { sharingPostText = nil } }
        )) {
            if let text = sharingPostText {
                FeedActivityShareSheet(items: [text])
            }
        }
        .fullScreenCover(
            isPresented: Binding(
                get: { activeStoryBucketIndex != nil },
                set: { if !$0 { activeStoryBucketIndex = nil } }
            )
        ) {
            StoryViewerView(
                buckets: vm.storyBuckets,
                initialBucketIndex: activeStoryBucketIndex ?? 0
            ) { viewedStoryId in
                vm.markStoryViewedLocally(storyId: viewedStoryId)
            }
            .environmentObject(engineManager)
            .environmentObject(layoutMetrics)
        }
    }

    // MARK: - Adaptive Top Header ("DoffZuck" never truncated + exact 1:1 circular buttons)

    private var feedTopHeader: some View {
        let iconSize = layoutMetrics.headerIconSize
        let iconFont = layoutMetrics.headerIconFontSize

        return HStack(spacing: layoutMetrics.isCompact ? 8 : 10) {
            Text("DoffZuck")
                .font(.system(size: layoutMetrics.brandTitleFontSize, weight: .heavy, design: .rounded))
                .foregroundColor(AppPalette.primary)
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .layoutPriority(2)

            feedConnectionPill
                .layoutPriority(0)

            Spacer(minLength: 6)

            Button {
                HapticFeedback.light()
                onOpenCouple()
            } label: {
                Image(systemName: "heart.fill")
                    .font(.system(size: iconFont, weight: .semibold))
                    .foregroundColor(AppPalette.primary)
                    .frame(width: iconSize, height: iconSize)
                    .aspectRatio(1, contentMode: .fit)
                    .background(AppPalette.primarySoft)
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .fixedSize()
            .accessibilityLabel("Mở Couple")

            Button {
                HapticFeedback.light()
                onOpenMessages()
            } label: {
                Image(systemName: "bubble.left.and.bubble.right.fill")
                    .font(.system(size: iconFont, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: iconSize, height: iconSize)
                    .aspectRatio(1, contentMode: .fit)
                    .background(AppPalette.surface)
                    .clipShape(Circle())
                    .overlay(
                        Circle()
                            .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
                    )
                    .overlay(alignment: .topTrailing) {
                        if engineManager.unreadMessagesCount > 0 {
                            Text(engineManager.unreadMessagesCount > 99 ? "99+" : "\(engineManager.unreadMessagesCount)")
                                .font(.system(size: 9, weight: .bold))
                                .foregroundColor(.white)
                                .padding(.horizontal, 4)
                                .padding(.vertical, 1)
                                .background(AppPalette.danger)
                                .clipShape(Capsule())
                                .offset(x: 4, y: -3)
                        }
                    }
            }
            .buttonStyle(.plain)
            .fixedSize()
            .accessibilityLabel("Mở Tin nhắn")
        }
        .padding(.horizontal, layoutMetrics.horizontalPadding)
        .padding(.vertical, layoutMetrics.isCompact ? 8 : 10)
        .frame(maxWidth: .infinity)
        .background(AppPalette.canvas)
    }

    private var feedModeSwitcherBar: some View {
        HStack(spacing: 8) {
            ForEach(FeedTabMode.allCases) { mode in
                let isSelected = activeTabMode == mode
                Button {
                    HapticFeedback.light()
                    withAnimation(.easeInOut(duration: 0.18)) {
                        activeTabMode = mode
                    }
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: mode == .feed ? "newspaper.fill" : "play.rectangle.fill")
                            .font(.caption.weight(.bold))
                        Text(mode.rawValue)
                            .font(.caption.weight(.bold))
                    }
                    .foregroundColor(isSelected ? .white : AppPalette.textPrimary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background(isSelected ? AppPalette.primary : AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, layoutMetrics.horizontalPadding)
        .padding(.bottom, 8)
        .background(AppPalette.canvas)
    }

    private var feedConnectionPill: some View {
        let badge = engineManager.connectionBadgeStatus
        let dotColor: Color = {
            switch badge {
            case .connected:
                return AppPalette.success
            case .connecting, .reconnecting:
                return AppPalette.warning
            case .disconnected:
                return AppPalette.danger
            }
        }()

        return Button {
            if !badge.isConnected {
                HapticFeedback.light()
                engineManager.reconnectRealtimeNow(triggerFullSync: true)
            }
        } label: {
            HStack(spacing: 4) {
                Circle()
                    .fill(dotColor)
                    .frame(width: 7, height: 7)
                    .aspectRatio(1, contentMode: .fit)
                Text(badge.label)
                    .font(.caption2.weight(.semibold))
                    .foregroundColor(badge.isConnected ? AppPalette.textSecondary : dotColor)
                    .lineLimit(1)
            }
            .padding(.horizontal, 8)
            .padding(.vertical, 4)
            .background(badge.isConnected ? AppPalette.surface : dotColor.opacity(0.12))
            .clipShape(Capsule())
            .fixedSize(horizontal: true, vertical: false)
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Trạng thái kết nối: \(badge.label)")
    }

    private var feedQuickBar: some View {
        VStack(spacing: 10) {
            HStack(spacing: layoutMetrics.isCompact ? 8 : 10) {
                AvatarCircleView(
                    avatarUrl: engineManager.currentProfile?.avatarUrl,
                    displayName: engineManager.currentProfile?.displayName ?? "D",
                    size: layoutMetrics.isCompact ? 34 : 38
                )

                Button {
                    HapticFeedback.light()
                    showCreatePostSheet = true
                } label: {
                    HStack {
                        Text("Bạn đang nghĩ gì?")
                            .font(layoutMetrics.subheadlineFont)
                            .foregroundColor(AppPalette.textSecondary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                        Spacer(minLength: 6)
                        Image(systemName: "photo.on.rectangle.angled")
                            .foregroundColor(AppPalette.primary)
                    }
                    .padding(.horizontal, layoutMetrics.isCompact ? 12 : 14)
                    .padding(.vertical, 10)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }

            HStack(spacing: layoutMetrics.isCompact ? 6 : 8) {
                quickPillButton(title: "Tin nhắn", icon: "bubble.left.and.bubble.right.fill", tint: AppPalette.secondary) {
                    onOpenMessages()
                }
                quickPillButton(title: "Couple", icon: "heart.fill", tint: AppPalette.primary) {
                    onOpenCouple()
                }
                quickPillButton(title: "Nhóm", icon: "person.3.fill", tint: AppPalette.success) {
                    onOpenCommunityGroups()
                }
            }
        }
        .solidCard(cornerRadius: 16, padding: layoutMetrics.cardPadding)
    }

    private func quickPillButton(
        title: String,
        icon: String,
        tint: Color,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            HapticFeedback.light()
            action()
        } label: {
            HStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.caption.bold())
                    .foregroundColor(tint)
                Text(title)
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, 4)
            .padding(.vertical, 8)
            .background(AppPalette.surfaceElevated)
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func isOwnPost(_ post: FeedPostRecord) -> Bool {
        guard let myId = engineManager.currentProfile?.id, !myId.isEmpty else { return false }
        return post.authorId.caseInsensitiveCompare(myId) == .orderedSame
    }
}

// MARK: - FeedPostRecord Identifiable Conformance

extension FeedPostRecord: Identifiable {}

// MARK: - Single Post Card

private struct FeedPostCardView: View {
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics

    let post: FeedPostRecord
    let selectedReaction: FeedReactionKind?
    let isOwnPost: Bool
    let isReactionTrayOpen: Bool

    let onToggleReactionTray: () -> Void
    let onQuickLike: () -> Void
    let onSelectReaction: (FeedReactionKind) -> Void
    let onOpenComments: () -> Void
    let onSharePost: () -> Void
    let onToggleBookmark: () -> Void
    let onDeletePost: () -> Void

    @State private var currentPhotoPage: Int = 0
    @State private var showDeleteConfirm: Bool = false

    private var authorName: String {
        post.authorDisplayName.isEmpty ? post.authorUsername : post.authorDisplayName
    }

    private var resolvedVideoPath: String? {
        if let v = post.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines), !v.isEmpty {
            return v
        }
        return post.imageUrls.first { isVideoUrl($0) }
    }

    private var photoUrls: [String] {
        post.imageUrls.filter { !isVideoUrl($0) }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            postHeader

            if !post.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Text(post.content)
                    .font(layoutMetrics.bodyFont)
                    .foregroundColor(AppPalette.textPrimary)
                    .fixedSize(horizontal: false, vertical: true)
            }

            mediaSection

            if isReactionTrayOpen {
                reactionTray
            }

            Divider()
            actionBar
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .solidCard(cornerRadius: 16, padding: layoutMetrics.cardPadding)
        .alert("Xóa bài viết này?", isPresented: $showDeleteConfirm) {
            Button("Hủy", role: .cancel) {}
            Button("Xóa", role: .destructive) {
                onDeletePost()
            }
        } message: {
            Text("Hành động này không thể hoàn tác.")
        }
    }

    private var postHeader: some View {
        HStack(spacing: 10) {
            AvatarCircleView(
                avatarUrl: post.authorAvatarUrl,
                displayName: authorName,
                size: layoutMetrics.isCompact ? 38 : 42
            )

            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 5) {
                    Text(authorName)
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)
                    if post.authorIsVerifiedRealUser {
                        VerifiedRealUserStarBadge(compact: false)
                    }
                }
                HStack(spacing: 4) {
                    if !post.authorUsername.isEmpty {
                        Text("@\(post.authorUsername)")
                            .lineLimit(1)
                    }
                    let relTime = VietnameseTimeFormatter.relative(from: post.createdAt)
                    if !relTime.isEmpty {
                        Text("·")
                        Text(relTime)
                            .lineLimit(1)
                    }
                    Text("·")
                    Image(systemName: visibilityIcon(post.visibility))
                }
                .font(.caption2)
                .foregroundColor(AppPalette.textSecondary)
                .lineLimit(1)
                .minimumScaleFactor(0.85)
            }
            .frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)

            if isOwnPost {
                Menu {
                    Button(role: .destructive) {
                        showDeleteConfirm = true
                    } label: {
                        Label("Xóa bài viết", systemImage: "trash")
                    }
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.subheadline.bold())
                        .foregroundColor(AppPalette.textSecondary)
                        .frame(width: 32, height: 32)
                        .aspectRatio(1, contentMode: .fit)
                }
                .fixedSize()
            }
        }
    }

    @ViewBuilder
    private var mediaSection: some View {
        if let videoPath = resolvedVideoPath {
            FeedVideoPlayerView(
                videoPath: videoPath,
                thumbnailUrl: post.videoThumbnailUrl,
                thumbnailMediaId: post.videoThumbnailMediaId,
                height: 240
            )
        } else if photoUrls.count == 1 {
            ProtectedAsyncImage(urlOrPath: photoUrls[0], contentMode: .fill)
                .frame(maxWidth: .infinity)
                .frame(height: 240)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        } else if photoUrls.count > 1 {
            ZStack(alignment: .topTrailing) {
                TabView(selection: $currentPhotoPage) {
                    ForEach(Array(photoUrls.enumerated()), id: \.offset) { idx, path in
                        ProtectedAsyncImage(urlOrPath: path, contentMode: .fill)
                            .frame(maxWidth: .infinity)
                            .frame(height: 240)
                            .clipped()
                            .tag(idx)
                    }
                }
                .tabViewStyle(.page(indexDisplayMode: .automatic))
                .frame(height: 240)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

                Text("\(currentPhotoPage + 1)/\(photoUrls.count)")
                    .font(.caption2.bold())
                    .foregroundColor(.white)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(Color.black.opacity(0.68))
                    .clipShape(Capsule())
                    .padding(10)
            }
        }
    }

    private var reactionTray: some View {
        HStack(spacing: layoutMetrics.isCompact ? 4 : 8) {
            ForEach(FeedReactionKind.allCases) { rx in
                let isSelected = post.isLiked && selectedReaction == rx
                Button {
                    onSelectReaction(rx)
                } label: {
                    VStack(spacing: 2) {
                        Text(rx.emoji)
                            .font(layoutMetrics.isCompact ? .headline : .title3)
                        Text(rx.label)
                            .font(.system(size: layoutMetrics.isCompact ? 8.5 : 9, weight: .semibold))
                            .foregroundColor(isSelected ? rx.tintColor : AppPalette.textSecondary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 6)
                    .background(isSelected ? rx.tintColor.opacity(0.14) : AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(layoutMetrics.isCompact ? 6 : 8)
        .background(AppPalette.canvas)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75)
        )
    }

    private var actionBar: some View {
        let activeRx = post.isLiked ? (selectedReaction ?? .heart) : nil

        return HStack(spacing: layoutMetrics.isCompact ? 8 : 14) {
            HStack(spacing: 6) {
                Button {
                    onQuickLike()
                } label: {
                    HStack(spacing: 5) {
                        if let activeRx {
                            Text(activeRx.emoji)
                                .font(.subheadline)
                            Text("\(activeRx.label) (\(post.likesCount))")
                                .font(.caption.weight(.semibold))
                                .foregroundColor(activeRx.tintColor)
                                .lineLimit(1)
                                .minimumScaleFactor(0.85)
                        } else {
                            Image(systemName: "heart")
                                .font(.subheadline)
                                .foregroundColor(AppPalette.textSecondary)
                            Text("\(post.likesCount)")
                                .font(.caption.weight(.semibold))
                                .foregroundColor(AppPalette.textSecondary)
                                .lineLimit(1)
                        }
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(activeRx.map { $0.tintColor.opacity(0.12) } ?? AppPalette.surfaceElevated)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .simultaneousGesture(
                    LongPressGesture(minimumDuration: 0.35).onEnded { _ in
                        HapticFeedback.medium()
                        onToggleReactionTray()
                    }
                )

                Button {
                    HapticFeedback.light()
                    onToggleReactionTray()
                } label: {
                    Image(systemName: isReactionTrayOpen ? "chevron.up.circle.fill" : "face.smiling")
                        .font(.subheadline)
                        .foregroundColor(isReactionTrayOpen ? AppPalette.primary : AppPalette.textSecondary)
                        .frame(width: 28, height: 28)
                        .aspectRatio(1, contentMode: .fit)
                }
                .buttonStyle(.plain)
                .fixedSize()
                .accessibilityLabel("Chọn cảm xúc")
            }

            Button {
                onOpenComments()
            } label: {
                HStack(spacing: 5) {
                    Image(systemName: "bubble.right")
                        .font(.subheadline)
                    Text("\(post.commentsCount)")
                        .font(.caption.weight(.semibold))
                        .lineLimit(1)
                }
                .foregroundColor(AppPalette.textSecondary)
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(AppPalette.surfaceElevated)
                .clipShape(Capsule())
            }
            .buttonStyle(.plain)

            Button {
                onSharePost()
            } label: {
                Image(systemName: "square.and.arrow.up")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textSecondary)
                    .frame(width: 34, height: 34)
                    .aspectRatio(1, contentMode: .fit)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .fixedSize()
            .accessibilityLabel("Chia sẻ bài viết")

            Spacer(minLength: 4)

            Button {
                onToggleBookmark()
            } label: {
                Image(systemName: post.isBookmarked ? "bookmark.fill" : "bookmark")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(post.isBookmarked ? AppPalette.primary : AppPalette.textSecondary)
                    .frame(width: 34, height: 34)
                    .aspectRatio(1, contentMode: .fit)
                    .background(post.isBookmarked ? AppPalette.primarySoft : AppPalette.surfaceElevated)
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .fixedSize()
            .accessibilityLabel(post.isBookmarked ? "Bỏ lưu bài viết" : "Lưu bài viết")
        }
    }

    private func isVideoUrl(_ raw: String) -> Bool {
        let lower = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let base = lower.split(separator: "?").first.map(String.init) ?? lower
        return base.hasSuffix(".mp4") || base.hasSuffix(".mov") || base.hasSuffix(".webm")
    }

    private func visibilityIcon(_ visibility: String) -> String {
        switch visibility.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() {
        case "COUPLE": return "heart.fill"
        case "FRIENDS": return "person.2.fill"
        case "PRIVATE", "ONLY_ME": return "lock.fill"
        default: return "globe.asia.australia.fill"
        }
    }
}

private struct FeedActivityShareSheet: UIViewControllerRepresentable {
    let items: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
