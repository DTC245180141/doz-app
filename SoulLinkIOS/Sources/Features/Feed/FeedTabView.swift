import Combine
import SwiftUI
import UIKit

// MARK: - Feed ViewModel (iOS 16.0 ObservableObject)

@MainActor
final class FeedViewModel: ObservableObject {
    @Published var posts: [FeedPostRecord] = []
    @Published var storyBuckets: [StoryAuthorBucketRecord] = []
    @Published var userReactions: [String: FeedReactionKind] = [:]
    @Published var friendIds: Set<String> = []
    @Published var isLoadingFeed: Bool = false
    @Published var isLoadingMore: Bool = false
    @Published var hasMorePosts: Bool = true
    @Published var isLoadingStories: Bool = false
    @Published var errorMessage: String?

    private var hasLoadedOnce: Bool = false
    private var nextBeforeTs: String?
    private var nextBeforeId: String?
    private var nearbyLat: Double?
    private var nearbyLng: Double?
    private var cancellables: Set<AnyCancellable> = []
    private var likeInFlightIds: Set<String> = []
    private var bookmarkInFlightIds: Set<String> = []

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
        if let engine = engineManager.engine {
            await refreshFriendIds(using: engine)
            if posts.isEmpty, let cached = try? engine.getCachedFeedPosts(bucket: "FEED"), !cached.isEmpty {
                self.posts = cached
                seedDefaultReactions(from: cached)
            }
        }
        guard !hasLoadedOnce else { return }
        hasLoadedOnce = true
        await refreshAll(using: engineManager)
    }

    func refreshFriendIds(using engine: SoulLinkEngine) async {
        let friends = await engine.getFriendsByArea(areaFilter: nil)
        self.friendIds = Set(friends.map { $0.userId.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }.filter { !$0.isEmpty })
    }

    func refreshAll(using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        isLoadingFeed = true
        isLoadingStories = true
        errorMessage = nil
        nextBeforeTs = nil
        nextBeforeId = nil
        hasMorePosts = true

        await refreshFriendIds(using: engine)

        do {
            let page = try await fetchRecommendedBatch(using: engineManager)
            if !page.posts.isEmpty {
                self.posts = page.posts
                seedDefaultReactions(from: page.posts)
                self.nextBeforeTs = page.nextBeforeTs ?? page.posts.last?.createdAt
                self.nextBeforeId = page.nextBeforeId ?? page.posts.last?.id
                self.hasMorePosts = page.hasMore
            } else {
                let fallbackPage = try await fetchFeedCursorBatch(beforeTs: nil, beforeId: nil, using: engineManager)
                if !fallbackPage.posts.isEmpty {
                    self.posts = fallbackPage.posts
                    seedDefaultReactions(from: fallbackPage.posts)
                    self.nextBeforeTs = fallbackPage.nextBeforeTs
                    self.nextBeforeId = fallbackPage.nextBeforeId
                    self.hasMorePosts = fallbackPage.hasMore
                } else {
                    let fetched = try await engine.fetchFeedPosts()
                    self.posts = fetched
                    seedDefaultReactions(from: fetched)
                    self.nextBeforeTs = fetched.last?.createdAt
                    self.nextBeforeId = fetched.last?.id
                    self.hasMorePosts = fetched.count >= 10
                }
            }
        } catch {
            do {
                let fetched = try await engine.fetchFeedPosts()
                self.posts = fetched
                seedDefaultReactions(from: fetched)
                self.nextBeforeTs = fetched.last?.createdAt
                self.nextBeforeId = fetched.last?.id
                self.hasMorePosts = fetched.count >= 10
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

    func refreshNearby(lat: Double?, lng: Double?, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        isLoadingFeed = true
        errorMessage = nil
        nextBeforeTs = nil
        nextBeforeId = nil
        hasMorePosts = true
        nearbyLat = lat
        nearbyLng = lng

        await refreshFriendIds(using: engine)

        do {
            let page = try await fetchFeedCursorBatch(
                beforeTs: nil,
                beforeId: nil,
                mode: "nearby",
                lat: lat,
                lng: lng,
                using: engineManager
            )
            self.posts = page.posts
            seedDefaultReactions(from: page.posts)
            self.nextBeforeTs = page.nextBeforeTs ?? page.posts.last?.createdAt
            self.nextBeforeId = page.nextBeforeId ?? page.posts.last?.id
            self.hasMorePosts = page.hasMore
        } catch {
            self.errorMessage = EngineManager.formatCoreError(error)
        }
        isLoadingFeed = false
    }

    func ensureFriendsBatchLoaded(using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        await refreshFriendIds(using: engine)
        if let page = try? await fetchFeedCursorBatch(beforeTs: nil, beforeId: nil, using: engineManager),
           !page.posts.isEmpty {
            mergeIncomingPosts(page.posts)
            if nextBeforeTs == nil {
                nextBeforeTs = page.nextBeforeTs ?? page.posts.last?.createdAt
                nextBeforeId = page.nextBeforeId ?? page.posts.last?.id
            }
        }
    }

    fileprivate func prefetchNextBatchIfNeeded(
        currentIndex: Int,
        totalCount: Int,
        mode: FeedTabMode,
        using engineManager: EngineManager
    ) {
        guard totalCount > 0, !isLoadingFeed, !isLoadingMore, hasMorePosts else { return }
        let thresholdIndex = max(0, Int(floor(Double(totalCount) * 0.7)) - 1)
        guard currentIndex >= thresholdIndex else { return }

        isLoadingMore = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            defer { self.isLoadingMore = false }

            do {
                if mode == .recommended {
                    let rec = try await fetchRecommendedBatch(using: engineManager)
                    let appendedCount = mergeIncomingPosts(rec.posts)
                    if appendedCount > 0 {
                        if let ts = rec.nextBeforeTs { self.nextBeforeTs = ts }
                        if let bid = rec.nextBeforeId { self.nextBeforeId = bid }
                        self.hasMorePosts = rec.hasMore
                        return
                    }
                }

                let cursorPage = try await fetchFeedCursorBatch(
                    beforeTs: nextBeforeTs ?? posts.last?.createdAt,
                    beforeId: nextBeforeId ?? posts.last?.id,
                    mode: mode == .nearby ? "nearby" : nil,
                    lat: mode == .nearby ? nearbyLat : nil,
                    lng: mode == .nearby ? nearbyLng : nil,
                    using: engineManager
                )
                let appended = mergeIncomingPosts(cursorPage.posts)
                self.nextBeforeTs = cursorPage.nextBeforeTs ?? cursorPage.posts.last?.createdAt ?? self.nextBeforeTs
                self.nextBeforeId = cursorPage.nextBeforeId ?? cursorPage.posts.last?.id ?? self.nextBeforeId
                self.hasMorePosts = cursorPage.hasMore && appended > 0
            } catch {
                // Silent background prefetch failure; next scroll or manual refresh will retry
            }
        }
    }

    @discardableResult
    private func mergeIncomingPosts(_ incoming: [FeedPostRecord]) -> Int {
        guard !incoming.isEmpty else { return 0 }
        let existingIds = Set(posts.map { $0.id })
        let unique = incoming.filter { !existingIds.contains($0.id) }
        guard !unique.isEmpty else { return 0 }
        posts.append(contentsOf: unique)
        seedDefaultReactions(from: unique)
        return unique.count
    }

    private func fetchRecommendedBatch(
        using engineManager: EngineManager
    ) async throws -> (posts: [FeedPostRecord], hasMore: Bool, nextBeforeTs: String?, nextBeforeId: String?) {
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
        let hasMore = (data["has_more"] as? Bool) ?? !parsedPosts.isEmpty
        return (parsedPosts, hasMore, data["next_before_ts"] as? String, data["next_before_id"] as? String)
    }

    private func fetchFeedCursorBatch(
        beforeTs: String?,
        beforeId: String?,
        mode: String? = nil,
        lat: Double? = nil,
        lng: Double? = nil,
        using engineManager: EngineManager
    ) async throws -> (posts: [FeedPostRecord], hasMore: Bool, nextBeforeTs: String?, nextBeforeId: String?) {
        var queryItems: [URLQueryItem] = [
            URLQueryItem(name: "limit", value: "10"),
            URLQueryItem(name: "kind", value: "post"),
        ]
        if let mode, !mode.isEmpty {
            queryItems.append(URLQueryItem(name: "tab", value: mode))
        }
        if let lat, let lng {
            queryItems.append(URLQueryItem(name: "lat", value: String(lat)))
            queryItems.append(URLQueryItem(name: "lng", value: String(lng)))
        }
        if let beforeTs, !beforeTs.isEmpty {
            queryItems.append(URLQueryItem(name: "before_ts", value: beforeTs))
        }
        if let beforeId, !beforeId.isEmpty {
            queryItems.append(URLQueryItem(name: "before_id", value: beforeId))
        }
        let path = EngineManager.buildApiPath("/api/v1/posts/feed", queryItems: queryItems)
        let response = try await engineManager.sendSignedJsonRequest(method: "GET", path: path)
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
        let hasMore = (data["has_more"] as? Bool) ?? (parsedPosts.count >= 10)
        return (
            parsedPosts,
            hasMore,
            (data["next_before_ts"] as? String) ?? parsedPosts.last?.createdAt,
            (data["next_before_id"] as? String) ?? parsedPosts.last?.id
        )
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
        guard !likeInFlightIds.contains(post.id) else { return }
        likeInFlightIds.insert(post.id)
        defer { likeInFlightIds.remove(post.id) }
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
        guard engineManager.engine != nil else { return }
        guard !likeInFlightIds.contains(post.id) else { return }
        likeInFlightIds.insert(post.id)
        defer { likeInFlightIds.remove(post.id) }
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
            updatePost(id: post.id, isLiked: prevLiked, likesCount: prevCount)
            userReactions[post.id] = prevReaction
        }
    }

    func toggleBookmark(post: FeedPostRecord, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        guard !bookmarkInFlightIds.contains(post.id) else { return }
        bookmarkInFlightIds.insert(post.id)
        defer { bookmarkInFlightIds.remove(post.id) }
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

    func setCommentCount(postId: String, count: Int64) {
        guard let idx = posts.firstIndex(where: { $0.id == postId }) else { return }
        let p = posts[idx]
        let clamped = max(0, count)
        if p.commentsCount != clamped {
            posts[idx] = copyPost(p, commentsCount: clamped)
        }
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

enum FeedTabMode: String, CaseIterable, Identifiable {
    case recommended = "Đề xuất"
    case nearby = "Khu vực"
    case friendsOnly = "Bạn bè"
    case live = "Live"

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
    var onOpenMusicPlayer: () -> Void = {}
    var onOpenSavedPosts: () -> Void = {}
    var onOpenStore: () -> Void = {}
    var onOpenFriends: () -> Void = {}
    var onDrawerVisibilityChanged: (Bool) -> Void = { _ in }
    var refreshTrigger: Int = 0

    @State private var activeTabMode: FeedTabMode = .recommended
    @State private var lastNonLiveMode: FeedTabMode = .recommended
    @State private var showCreatePostSheet: Bool = false
    @State private var showCreateStorySheet: Bool = false
    @State private var showStoryArchiveSheet: Bool = false
    @State private var showSearchSheet: Bool = false
    @State private var showMenuSheet: Bool = false
    @State private var showCacheSheet: Bool = false
    @State private var measuredCacheBytes: Int64?
    @State private var showStartLiveSheet: Bool = false
    @State private var isStartingLive: Bool = false
    @State private var activeStoryBucketIndex: Int?
    @State private var commentingPost: FeedPostRecord?
    @State private var sharingPostTarget: FeedPostRecord?
    @State private var reportingPostTarget: FeedPostRecord?
    @State private var inspectingProfileUserId: String?
    @State private var expandedReactionPostId: String?

    private var displayedPosts: [FeedPostRecord] {
        let myId = engineManager.currentProfile?.id.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
        return vm.posts.filter { post in
            let isHomePost = post.postKind.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() != "clip"
            guard isHomePost else { return false }
            if activeTabMode == .friendsOnly {
                let authorLower = post.authorId.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                let visUpper = post.visibility.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
                return (!myId.isEmpty && authorLower == myId) ||
                    vm.friendIds.contains(authorLower) ||
                    visUpper == "FRIENDS" ||
                    visUpper == "COUPLE"
            }
            return true
        }
    }

    var body: some View {
        ZStack(alignment: .leading) {
            VStack(spacing: 0) {
                feedTopHeader
                feedModeSwitcherBar

                if activeTabMode == .live {
                    FeedTabLiveSectionView(
                        onStartLive: { showStartLiveSheet = true }
                    )
                } else {
                    feedScrollContent
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(AppPalette.canvas.ignoresSafeArea())

            if showMenuSheet {
                homeSideDrawerOverlay
            }
        }
        .animation(MeyinMotion.panel, value: showMenuSheet)
        .onChange(of: showMenuSheet) { isOpen in
            onDrawerVisibilityChanged(isOpen)
            if isOpen {
                Task {
                    try? await Task.sleep(nanoseconds: MeyinMotion.panelTransitionDelayNs)
                    guard !Task.isCancelled, showMenuSheet else { return }
                    let snap = await MeyinCacheInspector.scanAsync()
                    if showMenuSheet {
                        measuredCacheBytes = snap.totalBytes
                    }
                }
            }
        }
        .sheet(isPresented: $showCacheSheet) {
            MeyinCacheManagerSheet { updatedBytes in
                measuredCacheBytes = updatedBytes
            }
        }
        .onChange(of: activeTabMode) { nextMode in
            let prev = lastNonLiveMode
            if nextMode != .live {
                lastNonLiveMode = nextMode
            }
            if nextMode == .friendsOnly {
                Task { await vm.ensureFriendsBatchLoaded(using: engineManager) }
            } else if nextMode == .nearby {
                Task { await reloadNearbyFeed() }
            } else if nextMode == .recommended && prev == .nearby {
                Task { await vm.refreshAll(using: engineManager) }
            } else if nextMode == .live {
                Task { await engineManager.refreshActiveLiveRooms() }
            }
        }
        .task {
            FeedEventTracker.shared.startIfNeeded()
            await vm.loadInitialIfNeeded(using: engineManager)
            if engineManager.activeLiveRooms.isEmpty {
                await engineManager.refreshActiveLiveRooms()
            }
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
        .modifier(
            FeedTabModalsModifier(
                vm: vm,
                activeTabMode: activeTabMode,
                isStartingLive: isStartingLive,
                onSelectMode: { mode in activeTabMode = mode },
                onOpenMessages: onOpenMessages,
                onOpenMusicPlayer: onOpenMusicPlayer,
                onOpenSavedPosts: onOpenSavedPosts,
                onOpenFriends: onOpenFriends,
                onStartLiveStream: { title in
                    Task { await startNewLiveStream(title: title) }
                },
                showCreatePostSheet: $showCreatePostSheet,
                showSearchSheet: $showSearchSheet,
                showMenuSheet: $showMenuSheet,
                showStartLiveSheet: $showStartLiveSheet,
                showCreateStorySheet: $showCreateStorySheet,
                showStoryArchiveSheet: $showStoryArchiveSheet,
                commentingPost: $commentingPost,
                sharingPostTarget: $sharingPostTarget,
                reportingPostTarget: $reportingPostTarget,
                inspectingProfileUserId: $inspectingProfileUserId,
                activeStoryBucketIndex: $activeStoryBucketIndex
            )
        )
    }

    @ViewBuilder
    private var homeSideDrawerOverlay: some View {
        ZStack(alignment: .leading) {
            FeedHomeDrawerDimBackdrop {
                showMenuSheet = false
            }
            .transition(.opacity)

            FeedHomeDrawerContent(
                activeMode: activeTabMode,
                cacheSizeLabel: measuredCacheBytes.map { MeyinCacheInspector.formatBytes($0) },
                onClose: { showMenuSheet = false },
                onOpenMusicPlayer: {
                    showMenuSheet = false
                    onOpenMusicPlayer()
                },
                onSelectMode: { mode in
                    activeTabMode = mode
                    showMenuSheet = false
                },
                onOpenStore: {
                    showMenuSheet = false
                    onOpenStore()
                },
                onOpenSavedPosts: {
                    showMenuSheet = false
                    onOpenSavedPosts()
                },
                onOpenNearbyFriends: {
                    showMenuSheet = false
                    onOpenFriends()
                },
                onOpenCouple: {
                    showMenuSheet = false
                    onOpenCouple()
                },
                onOpenCacheManager: {
                    showMenuSheet = false
                    showCacheSheet = true
                }
            )
            .transition(.meyinDrawer)
        }
        .zIndex(20)
    }

    private var feedScrollContent: some View {
        ScrollViewReader { scrollProxy in
            ScrollView {
                LazyVStack(spacing: 0) {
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
                    .id("feed-top-anchor")

                    xHairlineDivider
                    feedQuickBar
                    xHairlineDivider

                    if let leadLive = engineManager.activeLiveRooms.first(where: { $0.isActive }) {
                        FeedLivePromoBanner(room: leadLive) {
                            engineManager.openLiveRoom(leadLive, isHost: false)
                        }
                        xHairlineDivider
                    }

                    if let errorMsg = vm.errorMessage, !errorMsg.isEmpty {
                        FeedTabErrorBannerView(errorMsg: errorMsg) {
                            Task { await reloadActiveFeed() }
                        }
                        xHairlineDivider
                    }

                    feedMainStateContent
                }
                .padding(.bottom, layoutMetrics.bottomTabBarClearance)
                .frame(maxWidth: .infinity)
            }
            .background(AppPalette.canvas)
            .refreshable {
                await reloadActiveFeed()
            }
            .onChange(of: refreshTrigger) { _ in
                withAnimation(.easeOut(duration: 0.35)) {
                    scrollProxy.scrollTo("feed-top-anchor", anchor: .top)
                }
                Task {
                    await reloadActiveFeed()
                }
            }
        }
    }

    @ViewBuilder
    private var feedMainStateContent: some View {
        if vm.isLoadingFeed && displayedPosts.isEmpty {
            VStack(spacing: 10) {
                MeyinRefreshIndicator(size: 34, isRefreshing: true)
                Text("Đang tải bảng tin Meyin...")
                    .font(.footnote)
                    .foregroundColor(AppPalette.textSecondary)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 48)
            .background(AppPalette.canvas)
        } else if displayedPosts.isEmpty {
            FeedTabEmptyStateView(
                isFriendsOnly: activeTabMode == .friendsOnly,
                onCreatePost: {
                    HapticFeedback.light()
                    showCreatePostSheet = true
                }
            )
        } else {
            FeedTabPostsListView(
                feedItems: displayedPosts,
                vm: vm,
                activeTabMode: activeTabMode,
                expandedReactionPostId: $expandedReactionPostId,
                commentingPost: $commentingPost,
                sharingPostTarget: $sharingPostTarget,
                reportingPostTarget: $reportingPostTarget,
                inspectingProfileUserId: $inspectingProfileUserId,
                isOwnPost: isOwnPost,
                onInquireProduct: { post, prod in
                    Task { await inquireProductFromPost(post: post, product: prod) }
                }
            )

            if vm.isLoadingMore {
                HStack(spacing: 8) {
                    MeyinLoadingView()
                        .scaleEffect(0.85)
                    Text("Đang tải thêm bài viết...")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 16)
                .background(AppPalette.canvas)
            }
        }
    }

    // MARK: - Adaptive Top Header ("Meyin" never truncated + exact 1:1 circular buttons)

    private var feedTopHeader: some View {
        let iconSize = layoutMetrics.headerIconSize
        let iconFont = layoutMetrics.headerIconFontSize

        return HStack(spacing: layoutMetrics.isCompact ? 8 : 10) {
            Button {
                HapticFeedback.light()
                showMenuSheet = true
            } label: {
                Image(systemName: "line.3.horizontal")
                    .font(.system(size: iconFont, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: iconSize, height: iconSize)
                    .aspectRatio(1, contentMode: .fit)
                    .background(AppPalette.surface)
                    .clipShape(Circle())
            }
            .buttonStyle(.meyinPress)
            .fixedSize()
            .accessibilityLabel("Menu Trang chủ")

            (
                Text("Me")
                    .foregroundColor(Color(red: 167.0 / 255.0, green: 139.0 / 255.0, blue: 250.0 / 255.0))
                + Text("yin")
                    .foregroundColor(Color(red: 1.0, green: 95.0 / 255.0, blue: 162.0 / 255.0))
            )
            .font(.system(size: layoutMetrics.brandTitleFontSize, weight: .heavy, design: .rounded))
            .tracking(-0.6)
            .lineLimit(1)
                .minimumScaleFactor(0.8)
                .fixedSize(horizontal: true, vertical: false)
                .layoutPriority(2)

            if vm.isLoadingFeed {
                MeyinRefreshIndicator(size: 20, isRefreshing: true)
            }

            feedConnectionPill
                .layoutPriority(0)

            Spacer(minLength: 6)

            HStack(spacing: layoutMetrics.isCompact ? 8 : 10) {
                Button {
                    HapticFeedback.light()
                    showCreatePostSheet = true
                } label: {
                    Image(systemName: "plus")
                        .font(.system(size: iconFont, weight: .bold))
                        .foregroundColor(AppPalette.textPrimary)
                        .frame(width: iconSize, height: iconSize)
                        .aspectRatio(1, contentMode: .fit)
                        .background(AppPalette.surface)
                        .clipShape(Circle())
                        .overlay(
                            Circle()
                                .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
                        )
                }
                .buttonStyle(.meyinPress)
                .fixedSize()
                .accessibilityLabel("Tạo bài viết mới")

                Button {
                    HapticFeedback.light()
                    showSearchSheet = true
                } label: {
                    Image(systemName: "magnifyingglass")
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
                }
                .buttonStyle(.meyinPress)
                .fixedSize()
                .accessibilityLabel("Tìm kiếm")
            }
        }
        .padding(.horizontal, layoutMetrics.horizontalPadding)
        .padding(.vertical, layoutMetrics.isCompact ? 8 : 10)
        .frame(maxWidth: .infinity)
        .background(AppPalette.canvas)
    }

    private var xHairlineDivider: some View {
        Rectangle()
            .fill(AppPalette.border.opacity(0.42))
            .frame(height: 0.5)
    }

    private var feedModeSwitcherBar: some View {
        let hasActiveLive = engineManager.activeLiveRooms.contains { $0.isActive }
        return VStack(spacing: 0) {
            HStack(spacing: 0) {
                ForEach(FeedTabMode.allCases) { mode in
                    let isSelected = activeTabMode == mode
                    Button {
                        HapticFeedback.light()
                        withAnimation(.easeInOut(duration: 0.18)) {
                            activeTabMode = mode
                        }
                    } label: {
                        VStack(spacing: 6) {
                            HStack(spacing: 4) {
                                Text(mode.rawValue)
                                    .font(.system(size: layoutMetrics.isCompact ? 13.5 : 14.5, weight: isSelected ? .bold : .medium))
                                    .foregroundColor(isSelected ? AppPalette.textPrimary : AppPalette.textSecondary)
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.85)
                                if mode == .live && hasActiveLive {
                                    Circle()
                                        .fill(Color.red)
                                        .frame(width: 6, height: 6)
                                }
                            }
                            Capsule()
                                .fill(isSelected ? AppPalette.primary : Color.clear)
                                .frame(width: 28, height: 2.5)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.top, 4)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, layoutMetrics.horizontalPadding)
            .padding(.top, 2)
            .background(AppPalette.canvas)

            xHairlineDivider
        }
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
                    .minimumScaleFactor(0.8)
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
        VStack(spacing: 8) {
            HStack(spacing: layoutMetrics.isCompact ? 8 : 10) {
                AvatarCircleView(
                    avatarUrl: engineManager.currentProfile?.avatarUrl,
                    displayName: engineManager.currentProfile?.displayName ?? "D",
                    size: layoutMetrics.isCompact ? 34 : 36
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
                    .padding(.vertical, 8)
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
                quickPillButton(title: "Store", icon: "storefront.fill", tint: AppPalette.accent) {
                    onOpenStore()
                }
                quickPillButton(title: "Lưu trữ", icon: "archivebox.fill", tint: AppPalette.primary) {
                    onOpenSavedPosts()
                }
            }
        }
        .padding(.horizontal, layoutMetrics.horizontalPadding)
        .padding(.vertical, 10)
        .background(AppPalette.canvas)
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
            .liquidGlass(
                cornerRadius: 10,
                variant: .ultraThin,
                shadowRadius: 4,
                shadowY: 2
            )
            .contentShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
        .buttonStyle(.meyinPress)
    }

    private func reloadActiveFeed() async {
        if activeTabMode == .nearby {
            await reloadNearbyFeed()
        } else {
            await vm.refreshAll(using: engineManager)
        }
    }

    private func reloadNearbyFeed() async {
        // Chỉ đọc tọa độ cục bộ nếu có quyền, không tự ý gọi updateMyLocation(isSharingEnabled: true)
        let loc = try? await LocationTrackerService.shared.fetchCurrentLocationAndArea()
        await vm.refreshNearby(lat: loc?.latitude, lng: loc?.longitude, using: engineManager)
    }

    private func isOwnPost(_ post: FeedPostRecord) -> Bool {
        guard let myId = engineManager.currentProfile?.id, !myId.isEmpty else { return false }
        return post.authorId.caseInsensitiveCompare(myId) == .orderedSame
    }

    private func startNewLiveStream(title: String) async {
        guard let engine = engineManager.engine, !isStartingLive else { return }
        isStartingLive = true
        defer { isStartingLive = false }
        do {
            let room = try await engine.startLiveRoom(title: title)
            showStartLiveSheet = false
            await engineManager.refreshActiveLiveRooms()
            engineManager.openLiveRoom(room, isHost: true)
        } catch {
            HapticFeedback.error()
        }
    }

    private func inquireProductFromPost(post: FeedPostRecord, product: AttachedProductSummaryRecord) async {
        let myId = engineManager.currentProfile?.id ?? ""
        guard post.authorId.caseInsensitiveCompare(myId) != .orderedSame else { return }
        let target = ChatConversationTarget(
            kind: .direct,
            targetId: post.authorId,
            title: post.authorDisplayName.isEmpty ? post.authorUsername : post.authorDisplayName,
            subtitle: "@\(post.authorUsername)",
            avatarUrl: post.authorAvatarUrl,
            isOnline: false,
            isVerified: post.authorIsVerifiedRealUser
        )
        let payloadDict: [String: Any] = [
            "item_id": product.id,
            "title": product.title,
            "price": product.price,
            "thumbnail_url": product.thumbnailUrl ?? "",
            "note": "Chào bạn, mình quan tâm sản phẩm \"\(product.title)\" từ bài viết của bạn trên Meyin.",
        ]
        if let data = try? JSONSerialization.data(withJSONObject: payloadDict, options: []),
           let json = String(data: data, encoding: .utf8) {
            _ = try? await engineManager.sendDirectMessage(
                peerId: post.authorId,
                messageType: "PRODUCT_INQUIRY",
                content: json
            )
        }
        engineManager.activeChatSwitchTarget = target
        onOpenMessages()
    }
}

// MARK: - Feed Home Side Drawer Content (Full-Height Seamless iOS Drawer)

private struct FeedHomeDrawerDimBackdrop: View {
    @Environment(\.colorScheme) private var colorScheme
    let onTap: () -> Void

    var body: some View {
        // GPU-only flat scrim avoids animating heavy live UIVisualEffectView blur during drawer slide.
        Color.black.opacity(colorScheme == .dark ? 0.62 : 0.42)
            .ignoresSafeArea()
            .contentShape(Rectangle())
            .onTapGesture(perform: onTap)
    }
}

struct FeedHomeDrawerContent: View {
    @ObservedObject private var mediaPlayer = DozMediaPlayerManager.shared

    let activeMode: FeedTabMode
    let cacheSizeLabel: String?
    let onClose: () -> Void
    let onOpenMusicPlayer: () -> Void
    let onSelectMode: (FeedTabMode) -> Void
    let onOpenStore: () -> Void
    let onOpenSavedPosts: () -> Void
    let onOpenNearbyFriends: () -> Void
    let onOpenCouple: () -> Void
    let onOpenCacheManager: () -> Void

    private let filterModes: [FeedTabMode] = [.recommended, .nearby, .friendsOnly]

    private var selectedFilterIndex: Int {
        filterModes.firstIndex(of: activeMode) ?? 0
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                drawerHeader
                drawerDivider
                VStack(alignment: .leading, spacing: 8) {
                    musicCardRow
                    feedFilterSection
                }
                .padding(.vertical, 8)
                drawerDivider
                VStack(alignment: .leading, spacing: 8) {
                    drawerRow(icon: "storefront", title: "Cửa hàng", action: onOpenStore)
                    drawerRow(icon: "bookmark", title: "Bài viết đã lưu", action: onOpenSavedPosts)
                    drawerRow(icon: "safari", title: "Tìm bạn quanh đây", action: onOpenNearbyFriends)
                    drawerRow(
                        icon: "heart",
                        title: "Couple & Hẹn hò",
                        iconTint: MeyinAccent.pink,
                        action: onOpenCouple
                    )
                }
                .padding(.vertical, 8)
                drawerDivider
                drawerRow(
                    icon: "trash",
                    title: "Dọn bộ nhớ đệm",
                    trailingText: cacheSizeLabel,
                    action: onOpenCacheManager
                )
                .padding(.vertical, 8)
            }
            .padding(.top, 14)
            .padding(.bottom, 24)
        }
        .frame(width: 296)
        .frame(maxHeight: .infinity, alignment: .top)
        .background {
            AppPalette.surface
                .ignoresSafeArea(edges: [.top, .bottom, .leading])
        }
        .overlay(alignment: .trailing) {
            Rectangle()
                .fill(AppPalette.border.opacity(0.5))
                .frame(width: 0.5)
                .ignoresSafeArea(edges: [.top, .bottom])
        }
        .shadow(color: Color.black.opacity(0.22), radius: 22, x: 4, y: 0)
        .gesture(
            DragGesture(minimumDistance: 20)
                .onEnded { value in
                    if value.translation.width < -60 {
                        onClose()
                    }
                }
        )
    }

    private var drawerHeader: some View {
        HStack(alignment: .center) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Meyin")
                    .font(.title2.bold())
                    .foregroundColor(AppPalette.textPrimary)
                Text("Menu Trang chủ")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
            Spacer()
            Button {
                HapticFeedback.light()
                onClose()
            } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundColor(AppPalette.textSecondary)
                    .frame(width: 32, height: 32)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Đóng menu")
        }
        .padding(.horizontal, 18)
        .padding(.bottom, 14)
    }

    private var drawerDivider: some View {
        Rectangle()
            .fill(AppPalette.border.opacity(0.45))
            .frame(height: 0.5)
            .padding(.horizontal, 18)
    }

    private var musicCardRow: some View {
        let subtitle = mediaPlayer.currentTrack.map { "Đang phát: \($0.title)" } ?? "Tối đa 320kbps • Phát nền"
        return drawerRow(
            icon: "music.note",
            title: "Nghe nhạc",
            subtitle: subtitle,
            action: onOpenMusicPlayer
        )
    }

    private var feedFilterSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 14) {
                Image(systemName: "slider.horizontal.3")
                    .font(.system(size: 18, weight: .medium))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 24, alignment: .center)
                Text("Lọc bảng tin")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
            }
            .padding(.horizontal, 18)

            MeyinSegmentedControl(
                options: filterModes.map { $0.rawValue },
                selectedIndex: selectedFilterIndex,
                onSelect: { idx in
                    guard filterModes.indices.contains(idx) else { return }
                    onSelectMode(filterModes[idx])
                },
                height: 34,
                cornerRadius: 9
            )
            .padding(.horizontal, 18)
        }
        .padding(.vertical, 8)
    }

    private func drawerRow(
        icon: String,
        title: String,
        subtitle: String? = nil,
        trailingText: String? = nil,
        iconTint: Color? = nil,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            HapticFeedback.light()
            action()
        } label: {
            HStack(alignment: .center, spacing: 14) {
                Image(systemName: icon)
                    .font(.system(size: 18, weight: .medium))
                    .foregroundColor(iconTint ?? AppPalette.textPrimary)
                    .frame(width: 24, alignment: .center)

                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)
                    if let subtitle, !subtitle.isEmpty {
                        Text(subtitle)
                            .font(.caption2)
                            .foregroundColor(AppPalette.textSecondary.opacity(0.82))
                            .lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                if let trailingText, !trailingText.isEmpty {
                    Text(verbatim: trailingText)
                        .font(.caption.weight(.medium).monospacedDigit())
                        .foregroundColor(AppPalette.textSecondary)
                }

                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(Color(uiColor: .tertiaryLabel))
                    .frame(width: 12, alignment: .trailing)
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 10)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Feed Home Menu Sheet (Legacy Compatibility Wrapper)

struct FeedHomeMenuSheet: View {
    @Environment(\.dismiss) private var dismiss

    let activeMode: FeedTabMode
    let onOpenMusicPlayer: () -> Void
    let onSelectMode: (FeedTabMode) -> Void
    let onOpenSavedPosts: () -> Void
    let onOpenNearbyFriends: () -> Void
    let onClearCache: () -> Void

    var body: some View {
        FeedHomeDrawerContent(
            activeMode: activeMode,
            cacheSizeLabel: nil,
            onClose: { dismiss() },
            onOpenMusicPlayer: { dismiss(); onOpenMusicPlayer() },
            onSelectMode: { mode in onSelectMode(mode); dismiss() },
            onOpenStore: { dismiss() },
            onOpenSavedPosts: { dismiss(); onOpenSavedPosts() },
            onOpenNearbyFriends: { dismiss(); onOpenNearbyFriends() },
            onOpenCouple: { dismiss() },
            onOpenCacheManager: { onClearCache(); dismiss() }
        )
        .presentationDetents([.medium, .large])
    }
}

// MARK: - Live Promo Banner & Live Rooms Tab Section

private struct FeedLivePromoBanner: View {
    let room: LiveRoomRecord
    let onWatch: () -> Void

    var body: some View {
        Button {
            HapticFeedback.light()
            onWatch()
        } label: {
            HStack(spacing: 10) {
                AvatarCircleView(
                    avatarUrl: room.hostAvatarUrl,
                    displayName: room.hostDisplayName.isEmpty ? room.hostUsername : room.hostDisplayName,
                    size: 40
                )
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Text("LIVE")
                            .font(.system(size: 10, weight: .heavy))
                            .foregroundColor(.white)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(Color.red)
                            .clipShape(Capsule())
                        Text(room.hostDisplayName.isEmpty ? room.hostUsername : room.hostDisplayName)
                            .font(.caption.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)
                            .lineLimit(1)
                    }
                    Text(room.title)
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }
                Spacer()
                Label("\(room.viewerCount)", systemImage: "eye.fill")
                    .font(.caption2.weight(.semibold))
                    .foregroundColor(.red)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(Color.red.opacity(0.12))
                    .clipShape(Capsule())
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .background(AppPalette.canvas)
        }
        .buttonStyle(.plain)
    }
}

private struct FeedLiveRoomsSection: View {
    let rooms: [LiveRoomRecord]
    let onRefresh: () -> Void
    let onStartLive: () -> Void
    let onJoinRoom: (LiveRoomRecord) -> Void

    var body: some View {
        VStack(spacing: 14) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Phát video trực tiếp")
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(AppPalette.textPrimary)
                    Text("Chia sẻ khoảnh khắc real-time với bạn bè")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                Spacer()
                Button {
                    HapticFeedback.light()
                    onStartLive()
                } label: {
                    Label("Phát Live", systemImage: "video.fill")
                        .font(.caption.weight(.bold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .background(Color.red)
                        .clipShape(Capsule())
                }
            }
            .solidCard()

            if rooms.isEmpty {
                VStack(spacing: 12) {
                    Image(systemName: "video.badge.waveform.fill")
                        .font(.system(size: 36))
                        .foregroundColor(.red)
                    Text("Hiện chưa có ai đang phát trực tiếp")
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(AppPalette.textPrimary)
                    Text("Hãy là người đầu tiên mở phòng Live ngay bây giờ!")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .multilineTextAlignment(.center)
                    HStack(spacing: 10) {
                        Button("Làm mới") { onRefresh() }
                            .buttonStyle(SolidSecondaryButtonStyle())
                        Button("Phát Live ngay") { onStartLive() }
                            .buttonStyle(SolidPrimaryButtonStyle())
                    }
                }
                .solidCard()
            } else {
                ForEach(rooms, id: \.id) { room in
                    Button {
                        onJoinRoom(room)
                    } label: {
                        HStack(spacing: 12) {
                            AvatarCircleView(
                                avatarUrl: room.hostAvatarUrl,
                                displayName: room.hostDisplayName.isEmpty ? room.hostUsername : room.hostDisplayName,
                                size: 46
                            )
                            VStack(alignment: .leading, spacing: 3) {
                                HStack(spacing: 6) {
                                    Text("LIVE")
                                        .font(.system(size: 10, weight: .heavy))
                                        .foregroundColor(.white)
                                        .padding(.horizontal, 6)
                                        .padding(.vertical, 2)
                                        .background(Color.red)
                                        .clipShape(Capsule())
                                    Text(room.hostDisplayName.isEmpty ? room.hostUsername : room.hostDisplayName)
                                        .font(.subheadline.weight(.bold))
                                        .foregroundColor(AppPalette.textPrimary)
                                        .lineLimit(1)
                                }
                                Text(room.title)
                                    .font(.caption)
                                    .foregroundColor(AppPalette.textSecondary)
                                    .lineLimit(2)
                            }
                            Spacer()
                            Label("\(room.viewerCount)", systemImage: "eye.fill")
                                .font(.caption.weight(.semibold))
                                .foregroundColor(AppPalette.textSecondary)
                        }
                        .solidCard()
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

// MARK: - FeedPostRecord Identifiable Conformance

extension FeedPostRecord: Identifiable {}

// MARK: - Single Post Card

private struct FeedPostCardView: View {
    @EnvironmentObject private var engineManager: EngineManager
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
    var onReportPost: () -> Void = {}
    var onOpenAuthorProfile: () -> Void = {}
    var onInquireAttachedProduct: (AttachedProductSummaryRecord) -> Void = { _ in }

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
        HStack(alignment: .top, spacing: 10) {
            Button {
                HapticFeedback.light()
                onOpenAuthorProfile()
            } label: {
                AvatarCircleView(
                    avatarUrl: post.authorAvatarUrl,
                    displayName: authorName,
                    size: layoutMetrics.isCompact ? 36 : 40
                )
            }
            .buttonStyle(.plain)

            VStack(alignment: .leading, spacing: 7) {
                postHeader

                let isLiveReplay = post.content.hasPrefix("[Đã phát trực tiếp]")
                let displayBody = isLiveReplay
                    ? post.content.replacingOccurrences(of: "[Đã phát trực tiếp]", with: "").trimmingCharacters(in: .whitespacesAndNewlines)
                    : post.content
                if isLiveReplay {
                    HStack(spacing: 5) {
                        Circle()
                            .fill(Color.red)
                            .frame(width: 6, height: 6)
                        Text("Đã phát trực tiếp")
                            .font(.caption2.weight(.semibold))
                            .foregroundColor(.red)
                    }
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(Color.red.opacity(0.14))
                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                }
                if !displayBody.isEmpty {
                    Text(displayBody)
                        .font(layoutMetrics.bodyFont)
                        .foregroundColor(AppPalette.textPrimary)
                        .fixedSize(horizontal: false, vertical: true)
                }

                mediaSection

                if let product = post.attachedProduct {
                    attachedProductCard(product)
                }

                if isReactionTrayOpen {
                    reactionTray
                }

                actionBar
                    .padding(.top, 2)
            }
            .frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, layoutMetrics.horizontalPadding)
        .padding(.vertical, 11)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppPalette.canvas)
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
        HStack(spacing: 6) {
            HStack(spacing: 4) {
                Text(authorName)
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                if isOwnPost ? (engineManager.currentProfile?.isVerifiedRealUser ?? post.authorIsVerifiedRealUser) : post.authorIsVerifiedRealUser {
                    VerifiedRealUserStarBadge(compact: true)
                }
                if !post.authorUsername.isEmpty {
                    Text("@\(post.authorUsername)")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }
                let relTime = VietnameseTimeFormatter.relative(from: post.createdAt)
                if !relTime.isEmpty {
                    Text("·")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                    Text(relTime)
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }
                Image(systemName: visibilityIcon(post.visibility))
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
            }
            .frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)

            Menu {
                if isOwnPost {
                    Button(role: .destructive) {
                        showDeleteConfirm = true
                    } label: {
                        Label("Xóa bài viết", systemImage: "trash")
                    }
                } else {
                    Button(role: .destructive) {
                        onReportPost()
                    } label: {
                        Label("Báo cáo bài viết", systemImage: "flag")
                    }
                }
            } label: {
                Image(systemName: "ellipsis")
                    .font(.caption.bold())
                    .foregroundColor(AppPalette.textSecondary)
                    .frame(width: 26, height: 26)
            }
            .fixedSize()
        }
    }

    private func attachedProductCard(_ product: AttachedProductSummaryRecord) -> some View {
        HStack(spacing: 10) {
            if let thumb = product.thumbnailUrl, !thumb.isEmpty {
                ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                    .frame(width: 48, height: 48)
                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(product.title)
                    .font(.caption.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                Text(MarketCategoryOption.formatVndPrice(product.price))
                    .font(.caption.weight(.heavy))
                    .foregroundColor(AppPalette.primary)
            }
            Spacer()
            if !isOwnPost {
                Button {
                    HapticFeedback.light()
                    onInquireAttachedProduct(product)
                } label: {
                    Text("Hỏi mua")
                        .font(.caption2.weight(.bold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(AppPalette.primary)
                        .clipShape(Capsule())
                }
            }
        }
        .padding(10)
        .background(AppPalette.surfaceElevated)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    @ViewBuilder
    private var mediaSection: some View {
        if !photoUrls.isEmpty || resolvedVideoPath != nil {
            VStack(spacing: 8) {
                if photoUrls.count == 1 {
                    ProtectedAsyncImage(urlOrPath: photoUrls[0], contentMode: .fill)
                        .frame(maxWidth: .infinity)
                        .frame(height: 230)
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                } else if photoUrls.count > 1 {
                    ZStack(alignment: .topTrailing) {
                        TabView(selection: $currentPhotoPage) {
                            ForEach(Array(photoUrls.enumerated()), id: \.offset) { idx, path in
                                ProtectedAsyncImage(urlOrPath: path, contentMode: .fill)
                                    .frame(maxWidth: .infinity)
                                    .frame(height: 230)
                                    .clipped()
                                    .tag(idx)
                            }
                        }
                        .tabViewStyle(.page(indexDisplayMode: .automatic))
                        .frame(height: 230)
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

                if let videoPath = resolvedVideoPath {
                    FeedVideoPlayerView(
                        videoPath: videoPath,
                        thumbnailUrl: post.videoThumbnailUrl,
                        thumbnailMediaId: post.videoThumbnailMediaId,
                        height: 230
                    )
                }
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

        return HStack(spacing: layoutMetrics.isCompact ? 14 : 18) {
            HStack(spacing: 4) {
                Button {
                    onQuickLike()
                } label: {
                    HStack(spacing: 4) {
                        if let activeRx {
                            Text(activeRx.emoji)
                                .font(.caption)
                            Text("\(post.likesCount)")
                                .font(.caption2.weight(.semibold))
                                .foregroundColor(activeRx.tintColor)
                                .lineLimit(1)
                        } else {
                            Image(systemName: "heart")
                                .font(.system(size: 14, weight: .medium))
                                .foregroundColor(AppPalette.textSecondary)
                            Text("\(post.likesCount)")
                                .font(.caption2.weight(.medium))
                                .foregroundColor(AppPalette.textSecondary)
                                .lineLimit(1)
                        }
                    }
                    .padding(.vertical, 3)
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
                    Image(systemName: isReactionTrayOpen ? "chevron.up" : "face.smiling")
                        .font(.system(size: 12, weight: .medium))
                        .foregroundColor(isReactionTrayOpen ? AppPalette.primary : AppPalette.textSecondary)
                        .padding(3)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Chọn cảm xúc")
            }

            Button {
                onOpenComments()
            } label: {
                HStack(spacing: 4) {
                    Image(systemName: "bubble.right")
                        .font(.system(size: 14, weight: .medium))
                    Text("\(post.commentsCount)")
                        .font(.caption2.weight(.medium))
                        .lineLimit(1)
                }
                .foregroundColor(AppPalette.textSecondary)
                .padding(.vertical, 3)
            }
            .buttonStyle(.plain)

            Button {
                onSharePost()
            } label: {
                HStack(spacing: 4) {
                    Image(systemName: "square.and.arrow.up")
                        .font(.system(size: 14, weight: .medium))
                }
                .foregroundColor(AppPalette.textSecondary)
                .padding(.vertical, 3)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Chia sẻ bài viết")

            Spacer(minLength: 4)

            Button {
                onToggleBookmark()
            } label: {
                Image(systemName: post.isBookmarked ? "bookmark.fill" : "bookmark")
                    .font(.system(size: 14, weight: .medium))
                    .foregroundColor(post.isBookmarked ? AppPalette.primary : AppPalette.textSecondary)
                    .padding(.vertical, 3)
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

private struct FeedTabLiveSectionView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    let onStartLive: () -> Void

    var body: some View {
        ScrollView {
            FeedLiveRoomsSection(
                rooms: engineManager.activeLiveRooms.filter { $0.isActive },
                onRefresh: {
                    Task { await engineManager.refreshActiveLiveRooms() }
                },
                onStartLive: onStartLive,
                onJoinRoom: { room in
                    engineManager.openLiveRoom(room, isHost: false)
                }
            )
            .padding(.horizontal, layoutMetrics.horizontalPadding)
            .padding(.vertical, 14)
            .padding(.bottom, layoutMetrics.bottomTabBarClearance)
        }
        .background(AppPalette.canvas)
        .refreshable {
            await engineManager.refreshActiveLiveRooms()
        }
    }
}

private struct FeedTabErrorBannerView: View {
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    let errorMsg: String
    let onRetry: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundColor(AppPalette.warning)
            Text(errorMsg)
                .font(.caption)
                .foregroundColor(AppPalette.textPrimary)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button("Thử lại", action: onRetry)
                .font(.caption.weight(.bold))
                .foregroundColor(AppPalette.primary)
        }
        .padding(.horizontal, layoutMetrics.horizontalPadding)
        .padding(.vertical, 10)
        .background(AppPalette.warningSoft)
    }
}

private struct FeedTabEmptyStateView: View {
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    let isFriendsOnly: Bool
    let onCreatePost: () -> Void

    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: isFriendsOnly ? "person.2.fill" : "newspaper.fill")
                .font(.system(size: 34))
                .foregroundColor(AppPalette.primary)
            Text(isFriendsOnly ? "Chưa có bài viết nào từ bạn bè" : "Chưa có bài viết nào")
                .font(layoutMetrics.headlineFont)
                .foregroundColor(AppPalette.textPrimary)
            Text(
                isFriendsOnly
                    ? "Khi bạn bè đăng bài mới hoặc chia sẻ khoảnh khắc, bài viết sẽ xuất hiện tại đây."
                    : "Hãy chia sẻ khoảnh khắc, hình ảnh hoặc video đầu tiên lên bảng tin Meyin."
            )
            .font(.footnote)
            .foregroundColor(AppPalette.textSecondary)
            .multilineTextAlignment(.center)
            Button("Tạo bài viết mới", action: onCreatePost)
                .buttonStyle(SolidPrimaryButtonStyle())
                .padding(.top, 4)
        }
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 24)
        .padding(.vertical, 32)
        .background(AppPalette.canvas)
    }
}

private struct FeedTabPostsListView: View {
    @EnvironmentObject private var engineManager: EngineManager
    let feedItems: [FeedPostRecord]
    @ObservedObject var vm: FeedViewModel
    let activeTabMode: FeedTabMode
    @Binding var expandedReactionPostId: String?
    @Binding var commentingPost: FeedPostRecord?
    @Binding var sharingPostTarget: FeedPostRecord?
    @Binding var reportingPostTarget: FeedPostRecord?
    @Binding var inspectingProfileUserId: String?
    let isOwnPost: (FeedPostRecord) -> Bool
    let onInquireProduct: (FeedPostRecord, AttachedProductSummaryRecord) -> Void

    var body: some View {
        ForEach(Array(feedItems.enumerated()), id: \.element.id) { index, post in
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
                    sharingPostTarget = post
                },
                onToggleBookmark: {
                    Task { await vm.toggleBookmark(post: post, using: engineManager) }
                },
                onDeletePost: {
                    Task { await vm.deletePost(post, using: engineManager) }
                },
                onReportPost: {
                    reportingPostTarget = post
                },
                onOpenAuthorProfile: {
                    inspectingProfileUserId = post.authorId
                },
                onInquireAttachedProduct: { prod in
                    onInquireProduct(post, prod)
                }
            )
            .onAppear {
                FeedEventTracker.shared.beginImpression(post: post)
                vm.prefetchNextBatchIfNeeded(
                    currentIndex: index,
                    totalCount: feedItems.count,
                    mode: activeTabMode,
                    using: engineManager
                )
            }
            .onDisappear {
                FeedEventTracker.shared.endImpression(postId: post.id)
            }

            if index < feedItems.count - 1 {
                Rectangle()
                    .fill(AppPalette.border.opacity(0.45))
                    .frame(height: 0.75)
            }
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
