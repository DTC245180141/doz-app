import SwiftUI

struct FeedTabModalsModifier: ViewModifier {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @ObservedObject var vm: FeedViewModel

    let activeTabMode: FeedTabMode
    let isStartingLive: Bool
    let onSelectMode: (FeedTabMode) -> Void
    let onOpenMessages: () -> Void
    let onOpenMusicPlayer: () -> Void
    let onOpenSavedPosts: () -> Void
    let onOpenFriends: () -> Void
    let onStartLiveStream: (String) -> Void

    @Binding var showCreatePostSheet: Bool
    @Binding var showSearchSheet: Bool
    @Binding var showMenuSheet: Bool
    @Binding var showStartLiveSheet: Bool
    @Binding var showCreateStorySheet: Bool
    @Binding var showStoryArchiveSheet: Bool
    @Binding var commentingPost: FeedPostRecord?
    @Binding var sharingPostTarget: FeedPostRecord?
    @Binding var reportingPostTarget: FeedPostRecord?
    @Binding var inspectingProfileUserId: String?
    @Binding var activeStoryBucketIndex: Int?

    func body(content: Content) -> some View {
        content
            .sheet(isPresented: $showCreatePostSheet) {
                CreatePostSheetView { created in
                    vm.prependCreatedPost(created)
                }
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
            }
            .sheet(isPresented: $showSearchSheet) {
                PostSearchSheetView(
                    initialTab: .post,
                    localPosts: vm.posts,
                    onOpenPeopleSearch: onOpenFriends
                )
                .environmentObject(engineManager)
            }
            .sheet(isPresented: $showMenuSheet) {
                FeedHomeMenuSheet(
                    activeMode: activeTabMode,
                    onOpenMusicPlayer: onOpenMusicPlayer,
                    onSelectMode: onSelectMode,
                    onOpenSavedPosts: onOpenSavedPosts,
                    onOpenNearbyFriends: onOpenFriends,
                    onClearCache: {
                        ImageMemoryCache.shared.clearAll()
                        URLCache.shared.removeAllCachedResponses()
                    }
                )
            }
            .sheet(isPresented: $showStartLiveSheet) {
                StartLiveTitleSheet(isStarting: isStartingLive, onStart: onStartLiveStream)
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
                CommentsSheetView(
                    post: activePost,
                    onCommentAdded: {
                        vm.incrementCommentCount(postId: activePost.id)
                        FeedEventTracker.shared.trackComment(post: activePost)
                    },
                    onCommentsCountSynced: { syncedCount in
                        vm.setCommentCount(postId: activePost.id, count: syncedCount)
                    }
                )
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
            }
            .sheet(item: $sharingPostTarget) { target in
                SharePostToFriendsSheet(post: target) {
                    reportingPostTarget = target
                }
                .environmentObject(engineManager)
            }
            .sheet(item: $reportingPostTarget) { target in
                ReportSheetView(
                    reportedUserId: target.authorId,
                    reportedDisplayName: target.authorDisplayName.isEmpty ? target.authorUsername : target.authorDisplayName,
                    targetType: "public_post"
                )
                .environmentObject(engineManager)
            }
            .sheet(isPresented: Binding(
                get: { inspectingProfileUserId != nil },
                set: { if !$0 { inspectingProfileUserId = nil } }
            )) {
                if let uid = inspectingProfileUserId {
                    NavigationStack {
                        PublicUserProfileView(userId: uid) { target in
                            inspectingProfileUserId = nil
                            engineManager.activeChatSwitchTarget = target
                            onOpenMessages()
                        }
                        .environmentObject(engineManager)
                        .environmentObject(layoutMetrics)
                        .toolbar {
                            ToolbarItem(placement: .cancellationAction) {
                                Button("Đóng") { inspectingProfileUserId = nil }
                            }
                        }
                    }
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
}
