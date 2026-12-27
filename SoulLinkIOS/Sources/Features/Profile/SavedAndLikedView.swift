import SwiftUI
import UIKit

// MARK: - Sub-tab & ViewModel

private enum SavedAndLikedTab: String, CaseIterable, Identifiable {
    case saved = "Đã lưu"
    case liked = "Đã thích"

    var id: String { rawValue }
}

@MainActor
private final class SavedAndLikedViewModel: ObservableObject {
    @Published var savedPosts: [FeedPostRecord] = []
    @Published var likedPosts: [FeedPostRecord] = []

    @Published var isLoadingSaved: Bool = false
    @Published var isLoadingLiked: Bool = false

    @Published var savedError: String?
    @Published var likedError: String?

    private var hasLoadedSavedOnce = false
    private var hasLoadedLikedOnce = false
    private var inFlightLikeIds: Set<String> = []
    private var inFlightBookmarkIds: Set<String> = []

    func loadTabIfNeeded(_ tab: SavedAndLikedTab) async {
        switch tab {
        case .saved:
            if savedPosts.isEmpty, let snapshot = EngineManager.shared.getFeedStateSnapshot(), !snapshot.bookmarkedPosts.isEmpty {
                savedPosts = snapshot.bookmarkedPosts
            }
            if !hasLoadedSavedOnce {
                hasLoadedSavedOnce = true
                await refresh(tab: .saved)
            }
        case .liked:
            if likedPosts.isEmpty, let snapshot = EngineManager.shared.getFeedStateSnapshot(), !snapshot.likedPosts.isEmpty {
                likedPosts = snapshot.likedPosts
            }
            if !hasLoadedLikedOnce {
                hasLoadedLikedOnce = true
                await refresh(tab: .liked)
            }
        }
    }

    func refresh(tab: SavedAndLikedTab) async {
        switch tab {
        case .saved:
            guard !isLoadingSaved else { return }
            isLoadingSaved = true
            savedError = nil
            defer { isLoadingSaved = false }
            do {
                savedPosts = try await EngineManager.shared.fetchMyBookmarkedPosts()
            } catch {
                savedError = EngineManager.formatCoreError(error)
            }

        case .liked:
            guard !isLoadingLiked else { return }
            isLoadingLiked = true
            likedError = nil
            defer { isLoadingLiked = false }
            do {
                likedPosts = try await EngineManager.shared.fetchMyLikedPosts()
            } catch {
                likedError = EngineManager.formatCoreError(error)
            }
        }
    }

    func toggleLike(post: FeedPostRecord, in tab: SavedAndLikedTab) async {
        guard let engine = EngineManager.shared.engine, !inFlightLikeIds.contains(post.id) else { return }
        inFlightLikeIds.insert(post.id)
        defer { inFlightLikeIds.remove(post.id) }
        HapticFeedback.light()
        do {
            _ = try await engine.togglePostLike(postId: post.id, currentlyLiked: post.isLiked)
            await refresh(tab: tab)
        } catch {
            HapticFeedback.error()
        }
    }

    func setCommentCount(postId: String, count: Int64) {
        let clamped = max(0, count)
        savedPosts = savedPosts.map { $0.id == postId ? $0.updating(commentsCount: clamped) : $0 }
        likedPosts = likedPosts.map { $0.id == postId ? $0.updating(commentsCount: clamped) : $0 }
    }

    func toggleBookmark(post: FeedPostRecord, in tab: SavedAndLikedTab) async {
        guard let engine = EngineManager.shared.engine, !inFlightBookmarkIds.contains(post.id) else { return }
        inFlightBookmarkIds.insert(post.id)
        defer { inFlightBookmarkIds.remove(post.id) }
        HapticFeedback.light()
        do {
            _ = try await engine.togglePostBookmark(postId: post.id)
            await refresh(tab: tab)
        } catch {
            HapticFeedback.error()
        }
    }
}

// MARK: - SavedAndLikedView

struct SavedAndLikedView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @ObservedObject private var layoutMetrics = DeviceLayoutMetrics.shared
    @StateObject private var vm = SavedAndLikedViewModel()

    @State private var selectedTab: SavedAndLikedTab = .saved
    @State private var commentingPost: FeedPostRecord?

    private var activePosts: [FeedPostRecord] {
        selectedTab == .saved ? vm.savedPosts : vm.likedPosts
    }

    private var isActiveLoading: Bool {
        selectedTab == .saved ? vm.isLoadingSaved : vm.isLoadingLiked
    }

    private var activeError: String? {
        selectedTab == .saved ? vm.savedError : vm.likedError
    }

    var body: some View {
        VStack(spacing: 0) {
            tabSelectorBar
            Divider().opacity(0.45)

            ScrollView {
                LazyVStack(spacing: layoutMetrics.sectionSpacing) {
                    if let error = activeError, !error.isEmpty, !activePosts.isEmpty {
                        inlineErrorBanner(error)
                    }

                    if isActiveLoading && activePosts.isEmpty {
                        loadingStateView
                    } else if let error = activeError, !error.isEmpty, activePosts.isEmpty {
                        errorStateView(error)
                    } else if activePosts.isEmpty {
                        emptyStateView
                    } else {
                        ForEach(activePosts, id: \.id) { post in
                            SavedLikedPostCard(
                                post: post,
                                onToggleLike: {
                                    Task { await vm.toggleLike(post: post, in: selectedTab) }
                                },
                                onOpenComments: {
                                    HapticFeedback.light()
                                    commentingPost = post
                                },
                                onToggleBookmark: {
                                    Task { await vm.toggleBookmark(post: post, in: selectedTab) }
                                }
                            )
                        }
                    }
                }
                .padding(.horizontal, layoutMetrics.horizontalPadding)
                .padding(.top, 14)
                .padding(.bottom, 28)
                .frame(maxWidth: .infinity)
            }
            .refreshable {
                await vm.refresh(tab: selectedTab)
            }
        }
        .background(AppPalette.background.ignoresSafeArea())
        .navigationTitle("Đã lưu & Đã thích")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            await vm.loadTabIfNeeded(.saved)
        }
        .onChange(of: selectedTab) { nextTab in
            HapticFeedback.light()
            Task { await vm.loadTabIfNeeded(nextTab) }
        }
        .sheet(item: $commentingPost) { activePost in
            CommentsSheetView(
                post: activePost,
                onCommentAdded: {
                    vm.setCommentCount(postId: activePost.id, count: activePost.commentsCount + 1)
                },
                onCommentsCountSynced: { syncedCount in
                    vm.setCommentCount(postId: activePost.id, count: syncedCount)
                }
            )
            .environmentObject(engineManager)
            .environmentObject(layoutMetrics)
        }
    }

    private var tabSelectorBar: some View {
        HStack(spacing: 8) {
            ForEach(SavedAndLikedTab.allCases) { tab in
                let isSelected = selectedTab == tab
                Button {
                    selectedTab = tab
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: tab == .saved ? "bookmark.fill" : "heart.fill")
                            .font(.caption.weight(.bold))
                        Text(tab.rawValue)
                            .font(.subheadline.weight(.semibold))
                    }
                    .foregroundColor(isSelected ? .white : AppPalette.textPrimary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                    .background(isSelected ? AppPalette.primary : AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, layoutMetrics.horizontalPadding)
        .padding(.vertical, 10)
        .background(AppPalette.canvas)
    }

    private var loadingStateView: some View {
        VStack(spacing: 12) {
            MeyinLoadingView(tint: AppPalette.primary)
            Text(selectedTab == .saved ? "Đang tải bài viết đã lưu..." : "Đang tải bài viết đã thích...")
                .font(.footnote)
                .foregroundColor(AppPalette.textSecondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 48)
        .solidCard(padding: layoutMetrics.cardPadding)
    }

    private var emptyStateView: some View {
        VStack(spacing: 12) {
            ZStack {
                Circle()
                    .fill(AppPalette.primarySoft)
                    .frame(width: 60, height: 60)
                Image(systemName: selectedTab == .saved ? "bookmark.slash" : "heart.slash")
                    .font(.system(size: 26, weight: .semibold))
                    .foregroundColor(AppPalette.primary)
            }
            Text(selectedTab == .saved ? "Chưa có bài viết đã lưu" : "Chưa có bài viết đã thích")
                .font(layoutMetrics.headlineFont)
                .foregroundColor(AppPalette.textPrimary)
            Text(
                selectedTab == .saved
                    ? "Nhấn biểu tượng lưu trên bảng tin để xem lại những bài viết bạn yêu thích tại đây."
                    : "Các bài viết bạn đã thả tim hoặc bày tỏ cảm xúc sẽ xuất hiện tại đây."
            )
            .font(.footnote)
            .foregroundColor(AppPalette.textSecondary)
            .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 28)
        .solidCard(padding: layoutMetrics.cardPadding)
    }

    private func errorStateView(_ message: String) -> some View {
        VStack(spacing: 12) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 34))
                .foregroundColor(AppPalette.danger)
            Text("Không thể tải dữ liệu")
                .font(layoutMetrics.headlineFont)
                .foregroundColor(AppPalette.textPrimary)
            Text(message)
                .font(.footnote)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
            Button("Thử lại") {
                HapticFeedback.light()
                Task { await vm.refresh(tab: selectedTab) }
            }
            .buttonStyle(SolidPrimaryButtonStyle())
            .padding(.top, 4)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 24)
        .solidCard(padding: layoutMetrics.cardPadding)
    }

    private func inlineErrorBanner(_ message: String) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundColor(AppPalette.warning)
            Text(message)
                .font(.caption)
                .foregroundColor(AppPalette.textPrimary)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button("Thử lại") {
                Task { await vm.refresh(tab: selectedTab) }
            }
            .font(.caption.weight(.bold))
            .foregroundColor(AppPalette.primary)
        }
        .padding(12)
        .background(AppPalette.warningSoft)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

// MARK: - Post Card

private struct SavedLikedPostCard: View {
    @ObservedObject private var layoutMetrics = DeviceLayoutMetrics.shared

    let post: FeedPostRecord
    let onToggleLike: () -> Void
    let onOpenComments: () -> Void
    let onToggleBookmark: () -> Void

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
                        let rel = VietnameseTimeFormatter.relative(from: post.createdAt)
                        if !rel.isEmpty {
                            Text("·")
                            Text(rel).lineLimit(1)
                        }
                    }
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }

            if !post.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Text(post.content)
                    .font(layoutMetrics.bodyFont)
                    .foregroundColor(AppPalette.textPrimary)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if let videoPath = resolvedVideoPath {
                FeedVideoPlayerView(
                    videoPath: videoPath,
                    thumbnailUrl: post.videoThumbnailUrl ?? post.thumbnailUrl,
                    thumbnailMediaId: post.videoThumbnailMediaId,
                    height: 220
                )
            } else if let firstPhoto = photoUrls.first {
                ProtectedAsyncImage(urlOrPath: firstPhoto, contentMode: .fill)
                    .frame(maxWidth: .infinity)
                    .frame(height: 220)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            }

            Divider()

            HStack(spacing: 12) {
                Button(action: onToggleLike) {
                    HStack(spacing: 5) {
                        Image(systemName: post.isLiked ? "heart.fill" : "heart")
                            .foregroundColor(post.isLiked ? AppPalette.danger : AppPalette.textSecondary)
                        Text("\(post.likesCount)")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(post.isLiked ? AppPalette.danger : AppPalette.textSecondary)
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(post.isLiked ? AppPalette.dangerSoft : AppPalette.surfaceElevated)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)

                Button(action: onOpenComments) {
                    HStack(spacing: 5) {
                        Image(systemName: "bubble.right")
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

                Button(action: onToggleBookmark) {
                    Image(systemName: post.isBookmarked ? "bookmark.fill" : "bookmark")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(post.isBookmarked ? AppPalette.primary : AppPalette.textSecondary)
                        .frame(width: 34, height: 34)
                        .background(post.isBookmarked ? AppPalette.primarySoft : AppPalette.surfaceElevated)
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .solidCard(cornerRadius: 16, padding: layoutMetrics.cardPadding)
    }

    private func isVideoUrl(_ raw: String) -> Bool {
        let lower = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let base = lower.split(separator: "?").first.map(String.init) ?? lower
        return base.hasSuffix(".mp4") || base.hasSuffix(".mov") || base.hasSuffix(".webm")
    }
}
