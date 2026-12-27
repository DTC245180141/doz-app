import SwiftUI

struct PublicUserProfileView: View {
    @EnvironmentObject private var engineManager: EngineManager

    let userId: String
    let onOpenDirectChat: (ChatConversationTarget) -> Void

    @State private var profile: PublicUserProfileRecord?
    @State private var isLoading: Bool = true
    @State private var isMutatingRelation: Bool = false
    @State private var showCancelFriendConfirm: Bool = false
    @State private var showRemoveFriendConfirm: Bool = false
    @State private var lastMutationAt: Date = .distantPast
    @State private var errorMessage: String?
    @State private var statusFeedback: String?
    @State private var commentingPost: FeedPostRecord?
    @State private var sharingPostTarget: FeedPostRecord?
    @State private var reportingPostTarget: FeedPostRecord?
    @State private var viewerGalleryTarget: PostImageGalleryTarget?
    @State private var showReportSheet: Bool = false
    @State private var inFlightLikePostIds: Set<String> = []
    @State private var inFlightBookmarkPostIds: Set<String> = []

    private struct PostImageGalleryTarget: Identifiable {
        let id = UUID()
        let urls: [String]
        let initialIndex: Int
    }

    private struct IdentifiablePostBox: Identifiable {
        let record: FeedPostRecord
        var id: String { record.id }
    }

    private var relationUpper: String {
        (profile?.relationStatus ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
    }

    private var pendingDirectionUpper: String {
        (profile?.pendingDirection ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
    }

    private var canViewPrivateContent: Bool {
        guard let profile else { return false }
        if !profile.isPrivate { return true }
        return relationUpper == "SELF" || relationUpper == "FRIEND" || relationUpper == "ACCEPTED" || relationUpper == "PARTNER"
    }

    private var navTitle: String {
        if let name = profile?.displayName, !name.isEmpty {
            return name
        }
        return "Trang cá nhân"
    }

    private var commentingPostBoxBinding: Binding<IdentifiablePostBox?> {
        Binding(
            get: { commentingPost.map { IdentifiablePostBox(record: $0) } },
            set: { commentingPost = $0?.record }
        )
    }

    var body: some View {
        let base = profileScrollShell
        let withPostModals = attachProfileLifecycleAndPostSheets(to: base)
        return attachProfileAlertsAndReportSheet(to: withPostModals)
    }

    private var profileScrollShell: some View {
        ScrollView {
            profileContentStack
                .padding(16)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .navigationTitle(navTitle)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .navigationBarTrailing) {
                toolbarActions
            }
        }
    }

    @MainActor
    private func attachProfileLifecycleAndPostSheets<Content: View>(to content: Content) -> some View {
        content
            .refreshable {
                await loadProfile()
            }
            .task {
                await loadProfile()
            }
            .sheet(item: commentingPostBoxBinding) { box in
                CommentsSheetView(
                    post: box.record,
                    onCommentAdded: {
                        updatePostCommentCount(postId: box.record.id, newCount: box.record.commentsCount + 1)
                    },
                    onCommentsCountSynced: { syncedCount in
                        updatePostCommentCount(postId: box.record.id, newCount: syncedCount)
                    }
                )
                .environmentObject(engineManager)
            }
            .sheet(item: $sharingPostTarget) { target in
                SharePostToFriendsSheet(post: target) {
                    reportingPostTarget = target
                }
                .environmentObject(engineManager)
            }
            .sheet(item: $reportingPostTarget) { target in
                let displayName = target.authorDisplayName.isEmpty ? target.authorUsername : target.authorDisplayName
                ReportSheetView(
                    reportedUserId: target.authorId,
                    reportedDisplayName: displayName,
                    targetType: "public_post"
                ) { reportId in
                    statusFeedback = "Đã gửi báo cáo bài viết (#\(reportId.prefix(8)))."
                }
                .environmentObject(engineManager)
            }
    }

    @MainActor
    private func attachProfileAlertsAndReportSheet<Content: View>(to content: Content) -> some View {
        content
            .fullScreenCover(item: $viewerGalleryTarget) { gallery in
                FullScreenImageGallerySheet(imageUrls: gallery.urls, initialIndex: gallery.initialIndex)
            }
            .sheet(isPresented: $showReportSheet) {
                userReportSheetContent
            }
            .alert("Hủy lời mời kết bạn", isPresented: $showCancelFriendConfirm) {
                cancelFriendAlertActions
            } message: {
                cancelFriendAlertMessage
            }
            .alert("Hủy kết bạn", isPresented: $showRemoveFriendConfirm) {
                removeFriendAlertActions
            } message: {
                removeFriendAlertMessage
            }
    }

    @ViewBuilder
    private var profileContentStack: some View {
        VStack(spacing: 14) {
            if isLoading && profile == nil {
                loadingCard
            } else if let loaded = profile {
                headerCard(loaded)

                if let statusFeedback, !statusFeedback.isEmpty {
                    Text(statusFeedback)
                        .font(.caption.weight(.medium))
                        .foregroundColor(AppPalette.primary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(AppPalette.primarySoft)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                if !canViewPrivateContent {
                    privateAccountNoticeCard
                } else {
                    postsSection(loaded.posts)
                }
            } else {
                errorStateCard
            }
        }
    }

    private var loadingCard: some View {
        VStack(spacing: 12) {
            MeyinLoadingView()
            Text("Đang tải trang cá nhân...")
                .font(.footnote)
                .foregroundColor(AppPalette.textSecondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 52)
        .solidCard()
    }

    private var privateAccountNoticeCard: some View {
        HStack(spacing: 12) {
            Image(systemName: "lock.fill")
                .font(.title3)
                .foregroundColor(AppPalette.primary)
            VStack(alignment: .leading, spacing: 3) {
                Text("Tài khoản ở chế độ riêng tư")
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
                Text("Kết bạn để xem bài viết và thông tin chi tiết của người này.")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
            Spacer()
        }
        .solidCard()
    }

    private var errorStateCard: some View {
        VStack(spacing: 12) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.title)
                .foregroundColor(AppPalette.danger)
            Text(errorMessage ?? "Không thể tải trang cá nhân này.")
                .font(.footnote)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
            Button("Thử lại") {
                Task { await loadProfile() }
            }
            .buttonStyle(SolidPrimaryButtonStyle())
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 24)
        .solidCard()
    }

    @ViewBuilder
    private var toolbarActions: some View {
        if let loaded = profile,
           loaded.id.caseInsensitiveCompare(engineManager.currentProfile?.id ?? "") != .orderedSame {
            Button {
                showReportSheet = true
            } label: {
                Image(systemName: "flag.fill")
                    .foregroundColor(AppPalette.danger)
            }
        }
        Button {
            Task { await loadProfile() }
        } label: {
            Image(systemName: "arrow.clockwise")
        }
    }

    @ViewBuilder
    private var userReportSheetContent: some View {
        if let loaded = profile {
            let displayName = loaded.displayName.isEmpty ? loaded.username : loaded.displayName
            ReportSheetView(
                reportedUserId: loaded.id,
                reportedDisplayName: displayName,
                targetType: "user_profile"
            ) { reportId in
                statusFeedback = "Đã tiếp nhận báo cáo (#\(reportId.prefix(8)))."
            }
            .environmentObject(engineManager)
        }
    }

    @ViewBuilder
    private var cancelFriendAlertActions: some View {
        Button("Hủy lời mời", role: .destructive) {
            if let loaded = profile {
                Task { await cancelFriendRequest(loaded) }
            }
        }
        Button("Đóng", role: .cancel) {}
    }

    private var cancelFriendAlertMessage: some View {
        let handle = (profile?.username ?? "").isEmpty ? (profile?.displayName ?? "") : (profile?.username ?? "")
        return Text("Hủy lời mời kết bạn với @\(handle)?")
    }

    @ViewBuilder
    private var removeFriendAlertActions: some View {
        Button("Hủy kết bạn", role: .destructive) {
            if let loaded = profile {
                Task { await removeExistingFriend(loaded) }
            }
        }
        Button("Đóng", role: .cancel) {}
    }

    private var removeFriendAlertMessage: some View {
        let name = (profile?.displayName ?? "").isEmpty ? (profile?.username ?? "người dùng này") : (profile?.displayName ?? "")
        return Text("Bạn có chắc muốn hủy kết bạn với \(name)?")
    }

    private func headerCard(_ loaded: PublicUserProfileRecord) -> some View {
        let effectiveName = loaded.displayName.isEmpty ? loaded.username : loaded.displayName
        return VStack(spacing: 0) {
            if let cover = loaded.coverUrl, !cover.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                ProtectedAsyncImage(urlOrPath: cover, contentMode: .fill)
                    .frame(maxWidth: .infinity)
                    .frame(height: 132)
                    .clipped()
            } else {
                Rectangle()
                    .fill(AppPalette.primarySoft)
                    .frame(maxWidth: .infinity)
                    .frame(height: 132)
            }

            VStack(spacing: 10) {
                ZStack(alignment: .bottomTrailing) {
                    AvatarCircleView(avatarUrl: loaded.avatarUrl, displayName: effectiveName, size: 78)
                        .overlay(Circle().stroke(AppPalette.surface, lineWidth: 3))
                    if loaded.isOnline {
                        Circle()
                            .fill(AppPalette.success)
                            .frame(width: 14, height: 14)
                            .overlay(Circle().stroke(AppPalette.surface, lineWidth: 2))
                    }
                }
                .offset(y: -36)
                .padding(.bottom, -30)

                HStack(spacing: 6) {
                    Text(effectiveName)
                        .font(.title3.bold())
                        .foregroundColor(AppPalette.textPrimary)
                    if loaded.isVerified || (relationUpper == "SELF" && engineManager.currentProfile?.isVerifiedRealUser == true) {
                        VerifiedRealUserStarBadge(compact: false)
                    }
                }

                Text("@\(loaded.username)")
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textSecondary)

                if !loaded.bio.isEmpty {
                    Text(loaded.bio)
                        .font(.footnote)
                        .foregroundColor(AppPalette.textSecondary)
                        .multilineTextAlignment(.center)
                }

                if relationUpper != "SELF" {
                    HStack(spacing: 10) {
                        relationActionButton(loaded)

                        Button {
                            HapticFeedback.light()
                            onOpenDirectChat(
                                ChatConversationTarget(
                                    kind: .direct,
                                    targetId: loaded.id,
                                    title: effectiveName,
                                    subtitle: "@\(loaded.username)",
                                    avatarUrl: loaded.avatarUrl,
                                    isOnline: loaded.isOnline,
                                    isVerified: loaded.isVerified
                                )
                            )
                        } label: {
                            Label("Nhắn tin", systemImage: "bubble.left.fill")
                        }
                        .buttonStyle(SolidSecondaryButtonStyle())
                    }
                    .padding(.top, 4)
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 16)
        }
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
        )
    }

    @ViewBuilder
    private func relationActionButton(_ loaded: PublicUserProfileRecord) -> some View {
        switch relationUpper {
        case "PARTNER":
            Label("Người thương 💞", systemImage: "heart.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.primary)
                .frame(maxWidth: .infinity)
                .frame(height: 46)
                .background(AppPalette.primarySoft)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

        case "FRIEND", "ACCEPTED":
            Button {
                let now = Date()
                guard !isMutatingRelation, now.timeIntervalSince(lastMutationAt) >= 0.6 else { return }
                lastMutationAt = now
                HapticFeedback.light()
                showRemoveFriendConfirm = true
            } label: {
                if isMutatingRelation {
                    MeyinLoadingView(size: 20)
                        .frame(maxWidth: .infinity)
                        .frame(height: 46)
                } else {
                    Label("Bạn bè", systemImage: "checkmark.circle.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.success)
                        .frame(maxWidth: .infinity)
                        .frame(height: 46)
                }
            }
            .background(AppPalette.successSoft)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .disabled(isMutatingRelation)

        case "PENDING" where pendingDirectionUpper == "PENDING_RECEIVED":
            Button {
                Task { await acceptIncomingRequest(loaded) }
            } label: {
                Text(isMutatingRelation ? "Đang xử lý..." : "Chấp nhận kết bạn")
            }
            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isMutatingRelation))
            .disabled(isMutatingRelation)

        case "PENDING":
            Button {
                let now = Date()
                guard !isMutatingRelation, now.timeIntervalSince(lastMutationAt) >= 0.6 else { return }
                lastMutationAt = now
                HapticFeedback.light()
                showCancelFriendConfirm = true
            } label: {
                if isMutatingRelation {
                    MeyinLoadingView(size: 20)
                        .frame(maxWidth: .infinity)
                        .frame(height: 46)
                } else {
                    Label("Đã gửi lời mời", systemImage: "clock.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textSecondary)
                        .frame(maxWidth: .infinity)
                        .frame(height: 46)
                }
            }
            .background(AppPalette.surfaceElevated)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .disabled(isMutatingRelation)

        default:
            Button {
                Task { await sendFriendRequest(loaded) }
            } label: {
                Label(isMutatingRelation ? "Đang gửi..." : "Kết bạn", systemImage: "person.badge.plus")
            }
            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isMutatingRelation))
            .disabled(isMutatingRelation)
        }
    }

    private func postsSection(_ posts: [FeedPostRecord]) -> some View {
        LazyVStack(alignment: .leading, spacing: 12) {
            Text("Bài viết (\(posts.count))")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            if posts.isEmpty {
                Text("Người dùng này chưa có bài viết công khai nào.")
                    .font(.footnote)
                    .foregroundColor(AppPalette.textSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .solidCard()
            } else {
                ForEach(posts, id: \.id) { post in
                    publicPostCard(post)
                }
            }
        }
    }

    private func publicPostCard(_ post: FeedPostRecord) -> some View {
        let isOwn = post.authorId.caseInsensitiveCompare(engineManager.currentProfile?.id ?? "") == .orderedSame
        let isVerified = isOwn ? (engineManager.currentProfile?.isVerifiedRealUser ?? post.authorIsVerifiedRealUser) : post.authorIsVerifiedRealUser
        let isLiveReplay = post.content.hasPrefix("[Đã phát trực tiếp]")
        let displayBody = isLiveReplay
            ? post.content.replacingOccurrences(of: "[Đã phát trực tiếp]", with: "").trimmingCharacters(in: .whitespacesAndNewlines)
            : post.content

        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                AvatarCircleView(avatarUrl: post.authorAvatarUrl, displayName: post.authorDisplayName, size: 34)
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 4) {
                        Text(post.authorDisplayName.isEmpty ? post.authorUsername : post.authorDisplayName)
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(AppPalette.textPrimary)
                        if isVerified {
                            VerifiedRealUserStarBadge(compact: true)
                        }
                    }
                    Text(VietnameseTimeFormatter.relative(from: post.createdAt))
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                }
                Spacer()
            }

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
                    .font(.body)
                    .foregroundColor(AppPalette.textPrimary)
            }

            if let firstImg = post.imageUrls.first {
                Button {
                    HapticFeedback.light()
                    viewerGalleryTarget = PostImageGalleryTarget(urls: post.imageUrls, initialIndex: 0)
                } label: {
                    ProtectedAsyncImage(urlOrPath: firstImg, contentMode: .fill)
                        .frame(maxWidth: .infinity)
                        .frame(maxHeight: 260)
                        .clipped()
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
            } else if let videoUrl = post.videoUrl, !videoUrl.isEmpty {
                FeedVideoPlayerView(videoPath: videoUrl, thumbnailUrl: post.videoThumbnailUrl, height: 220)
            }

            HStack(spacing: 18) {
                Button {
                    Task { await toggleLike(post) }
                } label: {
                    Label("\(post.likesCount)", systemImage: post.isLiked ? "heart.fill" : "heart")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(post.isLiked ? AppPalette.primary : AppPalette.textSecondary)
                }

                Button {
                    commentingPost = post
                } label: {
                    Label("\(post.commentsCount)", systemImage: "bubble.right")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.textSecondary)
                }

                Button {
                    HapticFeedback.light()
                    sharingPostTarget = post
                } label: {
                    Image(systemName: "arrowshape.turn.up.right")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .accessibilityLabel("Chia sẻ bài viết")

                Spacer()

                Button {
                    Task { await toggleBookmark(post) }
                } label: {
                    Image(systemName: post.isBookmarked ? "bookmark.fill" : "bookmark")
                        .font(.subheadline)
                        .foregroundColor(post.isBookmarked ? AppPalette.primary : AppPalette.textSecondary)
                }
            }
        }
        .solidCard()
    }

    private func loadProfile() async {
        guard let engine = engineManager.engine else { return }
        if profile == nil { isLoading = true }
        errorMessage = nil
        defer { isLoading = false }

        do {
            profile = try await engine.getPublicUserProfile(userId: userId)
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }
    }

    private func sendFriendRequest(_ loaded: PublicUserProfileRecord) async {
        let now = Date()
        guard let engine = engineManager.engine,
              !isMutatingRelation,
              now.timeIntervalSince(lastMutationAt) >= 0.6 else { return }
        lastMutationAt = now
        isMutatingRelation = true
        defer { isMutatingRelation = false }

        do {
            _ = try await engine.sendFriendRequest(targetUserId: loaded.id, relationType: "friend")
            HapticFeedback.success()
            statusFeedback = "Đã gửi lời mời kết bạn."
            await loadProfile()
        } catch {
            HapticFeedback.error()
            statusFeedback = EngineManager.formatCoreError(error)
        }
    }

    private func cancelFriendRequest(_ loaded: PublicUserProfileRecord) async {
        let now = Date()
        guard let engine = engineManager.engine,
              !isMutatingRelation,
              now.timeIntervalSince(lastMutationAt) >= 0.6 else { return }
        lastMutationAt = now
        isMutatingRelation = true
        defer { isMutatingRelation = false }

        do {
            _ = try await engine.cancelFriendRequest(targetUserId: loaded.id)
            HapticFeedback.success()
            statusFeedback = nil
            await loadProfile()
        } catch {
            HapticFeedback.error()
            statusFeedback = EngineManager.formatCoreError(error)
        }
    }

    private func acceptIncomingRequest(_ loaded: PublicUserProfileRecord) async {
        guard let engine = engineManager.engine, !isMutatingRelation else { return }
        isMutatingRelation = true
        defer { isMutatingRelation = false }

        do {
            let reqId = loaded.friendshipId ?? loaded.id
            _ = try await engine.acceptFriendRequest(requestId: reqId)
            HapticFeedback.success()
            statusFeedback = "Đã trở thành bạn bè!"
            await loadProfile()
        } catch {
            HapticFeedback.error()
            statusFeedback = EngineManager.formatCoreError(error)
        }
    }

    private func removeExistingFriend(_ loaded: PublicUserProfileRecord) async {
        let now = Date()
        guard let engine = engineManager.engine,
              !isMutatingRelation,
              now.timeIntervalSince(lastMutationAt) >= 0.6 else { return }
        lastMutationAt = now
        isMutatingRelation = true
        defer { isMutatingRelation = false }

        do {
            _ = try await engine.removeFriend(friendId: loaded.id)
            HapticFeedback.success()
            statusFeedback = "Đã hủy kết bạn."
            await loadProfile()
        } catch {
            HapticFeedback.error()
            statusFeedback = EngineManager.formatCoreError(error)
        }
    }

    private func updatePostCommentCount(postId: String, newCount: Int64) {
        guard let current = profile else { return }
        let updatedPosts = current.posts.map { post in
            post.id == postId ? post.updating(commentsCount: max(0, newCount)) : post
        }
        profile = PublicUserProfileRecord(
            id: current.id,
            displayName: current.displayName,
            username: current.username,
            avatarUrl: current.avatarUrl,
            coverUrl: current.coverUrl,
            bio: current.bio,
            isVerified: current.isVerified,
            isPrivate: current.isPrivate,
            isOnline: current.isOnline,
            relationStatus: current.relationStatus,
            pendingDirection: current.pendingDirection,
            friendshipId: current.friendshipId,
            posts: updatedPosts
        )
        if let active = commentingPost, active.id == postId {
            commentingPost = active.updating(commentsCount: max(0, newCount))
        }
    }

    private func toggleLike(_ post: FeedPostRecord) async {
        guard let engine = engineManager.engine, !inFlightLikePostIds.contains(post.id) else { return }
        inFlightLikePostIds.insert(post.id)
        defer { inFlightLikePostIds.remove(post.id) }
        HapticFeedback.light()
        if (try? await engine.togglePostLike(postId: post.id, currentlyLiked: post.isLiked)) != nil {
            await loadProfile()
        }
    }

    private func toggleBookmark(_ post: FeedPostRecord) async {
        guard let engine = engineManager.engine, !inFlightBookmarkPostIds.contains(post.id) else { return }
        inFlightBookmarkPostIds.insert(post.id)
        defer { inFlightBookmarkPostIds.remove(post.id) }
        HapticFeedback.light()
        if (try? await engine.togglePostBookmark(postId: post.id)) != nil {
            await loadProfile()
        }
    }
}
