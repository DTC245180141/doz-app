import Combine
import SwiftUI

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
            let fetched = try await engine.fetchFeedPosts()
            self.posts = fetched
            seedDefaultReactions(from: fetched)
        } catch {
            self.errorMessage = EngineManager.formatCoreError(error)
        }
        isLoadingFeed = false

        do {
            self.storyBuckets = try await engine.fetchActiveStories()
        } catch {
            // Keep existing story buckets if story fetch fails temporarily
        }
        isLoadingStories = false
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
        FeedPostRecord(
            id: p.id,
            authorId: p.authorId,
            authorUsername: p.authorUsername,
            authorDisplayName: p.authorDisplayName,
            authorAvatarUrl: p.authorAvatarUrl,
            authorIsVerifiedRealUser: p.authorIsVerifiedRealUser,
            content: p.content,
            imageUrls: p.imageUrls,
            videoUrl: p.videoUrl,
            videoThumbnailUrl: p.videoThumbnailUrl,
            videoThumbnailMediaId: p.videoThumbnailMediaId,
            mediaType: p.mediaType,
            visibility: p.visibility,
            likesCount: likesCount ?? p.likesCount,
            commentsCount: commentsCount ?? p.commentsCount,
            isLiked: isLiked ?? p.isLiked,
            isBookmarked: isBookmarked ?? p.isBookmarked,
            allowDownload: p.allowDownload,
            musicId: p.musicId,
            hasMusic: p.hasMusic,
            createdAt: p.createdAt
        )
    }
}

// MARK: - FeedTabView

struct FeedTabView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @StateObject private var vm = FeedViewModel()

    let onOpenMessages: () -> Void
    let onOpenCouple: () -> Void
    let onOpenCommunityGroups: () -> Void

    @State private var showCreatePostSheet: Bool = false
    @State private var showCreateStorySheet: Bool = false
    @State private var showStoryArchiveSheet: Bool = false
    @State private var activeStoryBucketIndex: Int?
    @State private var commentingPost: FeedPostRecord?
    @State private var expandedReactionPostId: String?

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 14) {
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
                    .solidCard()
                } else if vm.posts.isEmpty {
                    VStack(spacing: 12) {
                        Image(systemName: "newspaper.fill")
                            .font(.system(size: 36))
                            .foregroundColor(AppPalette.primary)
                        Text("Chưa có bài viết nào")
                            .font(.headline)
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
                    .solidCard()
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
                            onToggleBookmark: {
                                Task { await vm.toggleBookmark(post: post, using: engineManager) }
                            },
                            onDeletePost: {
                                Task { await vm.deletePost(post, using: engineManager) }
                            }
                        )
                    }
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .refreshable {
            await vm.refreshAll(using: engineManager)
        }
        .task {
            await vm.loadInitialIfNeeded(using: engineManager)
        }
        .sheet(isPresented: $showCreatePostSheet) {
            CreatePostSheetView { created in
                vm.prependCreatedPost(created)
            }
            .environmentObject(engineManager)
        }
        .sheet(isPresented: $showCreateStorySheet) {
            CreateStorySheetView { _ in
                Task { await vm.refreshStoriesOnly(using: engineManager) }
            }
            .environmentObject(engineManager)
        }
        .sheet(isPresented: $showStoryArchiveSheet) {
            StoryArchiveSheetView {
                Task { await vm.refreshStoriesOnly(using: engineManager) }
            }
            .environmentObject(engineManager)
        }
        .sheet(item: $commentingPost) { activePost in
            CommentsSheetView(post: activePost) {
                vm.incrementCommentCount(postId: activePost.id)
            }
            .environmentObject(engineManager)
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
        }
    }

    private var feedQuickBar: some View {
        VStack(spacing: 10) {
            HStack(spacing: 10) {
                AvatarCircleView(
                    avatarUrl: engineManager.currentProfile?.avatarUrl,
                    displayName: engineManager.currentProfile?.displayName ?? "D",
                    size: 38
                )

                Button {
                    HapticFeedback.light()
                    showCreatePostSheet = true
                } label: {
                    HStack {
                        Text("Bạn đang nghĩ gì?")
                            .font(.subheadline)
                            .foregroundColor(AppPalette.textSecondary)
                        Spacer()
                        Image(systemName: "photo.on.rectangle.angled")
                            .foregroundColor(AppPalette.primary)
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }

            HStack(spacing: 8) {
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
        .solidCard(cornerRadius: 16, padding: 12)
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
            HStack(spacing: 5) {
                Image(systemName: icon)
                    .font(.caption.bold())
                    .foregroundColor(tint)
                Text(title)
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity)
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
    let post: FeedPostRecord
    let selectedReaction: FeedReactionKind?
    let isOwnPost: Bool
    let isReactionTrayOpen: Bool

    let onToggleReactionTray: () -> Void
    let onQuickLike: () -> Void
    let onSelectReaction: (FeedReactionKind) -> Void
    let onOpenComments: () -> Void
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
                    .font(.body)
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
        .solidCard(cornerRadius: 16, padding: 14)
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
            AvatarCircleView(avatarUrl: post.authorAvatarUrl, displayName: authorName, size: 42)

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
                    }
                    Text("·")
                    Image(systemName: visibilityIcon(post.visibility))
                }
                .font(.caption2)
                .foregroundColor(AppPalette.textSecondary)
            }

            Spacer()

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
                }
            }
        }
    }

    @ViewBuilder
    private var mediaSection: some View {
        if let videoPath = resolvedVideoPath {
            FeedVideoPlayerView(
                videoPath: videoPath,
                thumbnailUrl: post.videoThumbnailUrl,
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
        HStack(spacing: 8) {
            ForEach(FeedReactionKind.allCases) { rx in
                let isSelected = post.isLiked && selectedReaction == rx
                Button {
                    onSelectReaction(rx)
                } label: {
                    VStack(spacing: 2) {
                        Text(rx.emoji)
                            .font(.title3)
                        Text(rx.label)
                            .font(.system(size: 9, weight: .semibold))
                            .foregroundColor(isSelected ? rx.tintColor : AppPalette.textSecondary)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 6)
                    .background(isSelected ? rx.tintColor.opacity(0.14) : AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(8)
        .background(AppPalette.canvas)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75)
        )
    }

    private var actionBar: some View {
        let activeRx = post.isLiked ? (selectedReaction ?? .heart) : nil

        return HStack(spacing: 14) {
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
                        } else {
                            Image(systemName: "heart")
                                .font(.subheadline)
                                .foregroundColor(AppPalette.textSecondary)
                            Text("\(post.likesCount)")
                                .font(.caption.weight(.semibold))
                                .foregroundColor(AppPalette.textSecondary)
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
                }
                .buttonStyle(.plain)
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
                }
                .foregroundColor(AppPalette.textSecondary)
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(AppPalette.surfaceElevated)
                .clipShape(Capsule())
            }
            .buttonStyle(.plain)

            Spacer()

            Button {
                onToggleBookmark()
            } label: {
                Image(systemName: post.isBookmarked ? "bookmark.fill" : "bookmark")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(post.isBookmarked ? AppPalette.primary : AppPalette.textSecondary)
                    .padding(8)
                    .background(post.isBookmarked ? AppPalette.primarySoft : AppPalette.surfaceElevated)
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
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
