import Combine
import SwiftUI

@MainActor
final class NotificationsViewModel: ObservableObject {
    @Published var notifications: [NotificationRecord] = []
    @Published var isLoading: Bool = false
    @Published var errorMessage: String?

    private var hasLoadedOnce: Bool = false
    private var cancellables: Set<AnyCancellable> = []

    private static let allowedTypes: Set<String> = [
        "POST_LIKE",
        "POST_COMMENT",
        "FRIEND_REQUEST",
        "COUPLE_REQUEST",
    ]

    var hasUnread: Bool {
        notifications.contains { !$0.isRead }
    }

    var unreadInteractionCount: Int {
        notifications.filter {
            !$0.isRead && ($0.notificationType.uppercased() == "POST_LIKE" || $0.notificationType.uppercased() == "POST_COMMENT")
        }.count
    }

    func bindEvents(from engineManager: EngineManager) {
        guard cancellables.isEmpty else { return }
        engineManager.eventBridge.eventsPublisher
            .sink { [weak self] event in
                guard let self else { return }
                if case .notificationReceived(let incoming, let unreadCount) = event {
                    guard Self.allowedTypes.contains(incoming.notificationType.uppercased()) else { return }
                    self.notifications.removeAll { $0.id == incoming.id }
                    self.notifications.insert(incoming, at: 0)
                    engineManager.unreadNotificationsCount = max(0, Int(unreadCount))
                }
            }
            .store(in: &cancellables)
    }

    func loadInitialIfNeeded(using engineManager: EngineManager) async {
        bindEvents(from: engineManager)
        if notifications.isEmpty, let engine = engineManager.engine {
            if let cached = try? engine.getCachedNotifications() {
                self.notifications = cached.filter { Self.allowedTypes.contains($0.notificationType.uppercased()) }
            }
        }
        guard !hasLoadedOnce else { return }
        hasLoadedOnce = true
        await refresh(using: engineManager)
    }

    func refresh(using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            let snapshot = try await engine.fetchNotifications()
            self.notifications = snapshot.notifications.filter {
                Self.allowedTypes.contains($0.notificationType.uppercased())
            }
            engineManager.unreadNotificationsCount = max(0, Int(snapshot.unreadNotificationsCount))
            engineManager.unreadMessagesCount = max(0, Int(snapshot.unreadMessagesCount))
        } catch {
            self.errorMessage = EngineManager.formatCoreError(error)
        }
    }

    func markAllRead(using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        let backup = notifications
        notifications = notifications.map { markCopy($0, isRead: true) }
        engineManager.unreadNotificationsCount = 0

        do {
            let remaining = try await engine.markNotificationsRead(notificationId: nil)
            engineManager.unreadNotificationsCount = max(0, Int(remaining))
            HapticFeedback.success()
        } catch {
            notifications = backup
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    func markSingleRead(_ notif: NotificationRecord, using engineManager: EngineManager) async {
        guard !notif.isRead, let engine = engineManager.engine else { return }
        notifications = notifications.map { item in
            item.id == notif.id ? markCopy(item, isRead: true) : item
        }
        engineManager.unreadNotificationsCount = max(0, engineManager.unreadNotificationsCount - 1)

        do {
            let remaining = try await engine.markNotificationsRead(notificationId: notif.id)
            engineManager.unreadNotificationsCount = max(0, Int(remaining))
        } catch {
            // Keep optimistic read locally if transient network error
        }
    }

    func resolvePostForNotification(postId: String, using engineManager: EngineManager) async -> FeedPostRecord? {
        guard let engine = engineManager.engine else { return nil }
        if let cached = try? engine.getCachedFeedPosts(bucket: "FEED"),
           let match = cached.first(where: { $0.id.caseInsensitiveCompare(postId) == .orderedSame }) {
            return match
        }
        if let fetched = try? await engine.fetchFeedPosts(),
           let match = fetched.first(where: { $0.id.caseInsensitiveCompare(postId) == .orderedSame }) {
            return match
        }
        return nil
    }

    private func markCopy(_ n: NotificationRecord, isRead: Bool) -> NotificationRecord {
        NotificationRecord(
            id: n.id,
            notificationType: n.notificationType,
            actorId: n.actorId,
            actorUsername: n.actorUsername,
            actorDisplayName: n.actorDisplayName,
            actorAvatarUrl: n.actorAvatarUrl,
            actorIsVerifiedRealUser: n.actorIsVerifiedRealUser,
            postId: n.postId,
            commentId: n.commentId,
            referenceId: n.referenceId,
            previewText: n.previewText,
            isRead: isRead,
            createdAt: n.createdAt
        )
    }
}

/// Notifications tab (`fetchNotifications`, `markNotificationsRead`) with deep navigation to post comments,
/// Friends tab, or Couple sub-screen.
struct NotificationsTabView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @StateObject private var vm = NotificationsViewModel()

    let onOpenFriendsTab: () -> Void
    let onOpenCouple: () -> Void
    let onOpenCommunityGroups: () -> Void

    @State private var commentingPost: FeedPostRecord?
    @State private var isOpeningPost: Bool = false

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 12) {
                headerCard

                if let errorMsg = vm.errorMessage, !errorMsg.isEmpty {
                    HStack(spacing: 8) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .foregroundColor(AppPalette.warning)
                        Text(errorMsg)
                            .font(.caption)
                            .foregroundColor(AppPalette.textPrimary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        Button("Thử lại") {
                            Task { await vm.refresh(using: engineManager) }
                        }
                        .font(.caption.weight(.bold))
                        .foregroundColor(AppPalette.primary)
                    }
                    .padding(12)
                    .background(AppPalette.warningSoft)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                if vm.isLoading && vm.notifications.isEmpty {
                    VStack(spacing: 10) {
                        ProgressView()
                        Text("Đang tải thông báo...")
                            .font(.footnote)
                            .foregroundColor(AppPalette.textSecondary)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 48)
                    .solidCard()
                } else if vm.notifications.isEmpty {
                    VStack(spacing: 12) {
                        Image(systemName: "bell.slash.fill")
                            .font(.system(size: 36))
                            .foregroundColor(AppPalette.primary)
                        Text("Chưa có thông báo mới")
                            .font(.headline)
                            .foregroundColor(AppPalette.textPrimary)
                        Text("Thông báo sẽ xuất hiện khi có người thả cảm xúc, bình luận bài viết hoặc gửi lời mời kết bạn / ghép đôi.")
                            .font(.footnote)
                            .foregroundColor(AppPalette.textSecondary)
                            .multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 20)
                    .solidCard()
                } else {
                    ForEach(vm.notifications, id: \.id) { notif in
                        notificationRow(notif)
                    }
                }
            }
            .padding(.horizontal, layoutMetrics.horizontalPadding)
            .padding(.top, 12)
            .padding(.bottom, layoutMetrics.bottomTabBarClearance)
            .frame(maxWidth: .infinity)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .refreshable {
            await vm.refresh(using: engineManager)
        }
        .task {
            await vm.loadInitialIfNeeded(using: engineManager)
        }
        .overlay {
            if isOpeningPost {
                ZStack {
                    Color.black.opacity(0.25).ignoresSafeArea()
                    ProgressView("Đang mở bài viết...")
                        .padding(18)
                        .background(AppPalette.surface)
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
            }
        }
        .sheet(item: $commentingPost) { activePost in
            CommentsSheetView(post: activePost) {
                // Comment added from notification sheet
            }
            .environmentObject(engineManager)
        }
    }

    private var headerCard: some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(vm.unreadInteractionCount > 0
                     ? "\(vm.unreadInteractionCount) tương tác chưa đọc"
                     : "Tất cả tương tác đã cập nhật")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(2)
                Text("Tim, bình luận, lời mời bạn bè & ghép đôi")
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
                    .lineLimit(2)
            }
            .frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)

            if vm.hasUnread {
                Button {
                    HapticFeedback.light()
                    Task { await vm.markAllRead(using: engineManager) }
                } label: {
                    Label("Đọc hết", systemImage: "checkmark.circle.fill")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.primary)
                        .lineLimit(1)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(AppPalette.primarySoft)
                        .clipShape(Capsule())
                }
                .fixedSize(horizontal: true, vertical: false)
            }

            Button {
                HapticFeedback.light()
                onOpenCommunityGroups()
            } label: {
                Image(systemName: "person.3.fill")
                    .font(.caption.bold())
                    .foregroundColor(AppPalette.secondary)
                    .frame(width: 34, height: 34)
                    .aspectRatio(1, contentMode: .fit)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(Circle())
            }
            .fixedSize()
            .accessibilityLabel("Nhóm cộng đồng")
        }
        .solidCard(cornerRadius: 14, padding: layoutMetrics.cardPadding)
    }

    private func notificationRow(_ notif: NotificationRecord) -> some View {
        let type = notif.notificationType.uppercased()
        let actorName = notif.actorDisplayName.isEmpty ? notif.actorUsername : notif.actorDisplayName
        let (actionText, badgeIcon, badgeColor): (String, String, Color) = {
            switch type {
            case "POST_LIKE":
                return ("đã thả cảm xúc bài viết của bạn", "heart.fill", AppPalette.primary)
            case "POST_COMMENT":
                return ("đã bình luận bài viết của bạn", "bubble.right.fill", AppPalette.secondary)
            case "FRIEND_REQUEST":
                return ("đã gửi cho bạn lời mời kết bạn", "person.badge.plus", AppPalette.success)
            case "COUPLE_REQUEST":
                return ("đã gửi cho bạn lời mời ghép đôi", "heart.circle.fill", AppPalette.primary)
            default:
                return ("đã tương tác với bạn", "bell.fill", AppPalette.secondary)
            }
        }()

        return Button {
            HapticFeedback.light()
            Task { await handleNotificationTap(notif) }
        } label: {
            HStack(alignment: .top, spacing: 12) {
                ZStack(alignment: .bottomTrailing) {
                    AvatarCircleView(avatarUrl: notif.actorAvatarUrl, displayName: actorName, size: 44)
                    ZStack {
                        Circle()
                            .fill(badgeColor)
                            .frame(width: 18, height: 18)
                        Image(systemName: badgeIcon)
                            .font(.system(size: 9, weight: .bold))
                            .foregroundColor(.white)
                    }
                    .offset(x: 2, y: 2)
                }

                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 4) {
                        Text(actorName)
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)
                            .lineLimit(1)
                        if notif.actorIsVerifiedRealUser {
                            VerifiedRealUserStarBadge(compact: true)
                        }
                        Spacer()
                        if !notif.isRead {
                            Circle()
                                .fill(AppPalette.primary)
                                .frame(width: 8, height: 8)
                        }
                    }

                    Text(actionText)
                        .font(.caption)
                        .foregroundColor(AppPalette.textPrimary)

                    if !notif.previewText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        Text("\"\(notif.previewText)\"")
                            .font(.caption2)
                            .foregroundColor(AppPalette.textSecondary)
                            .lineLimit(2)
                    }

                    Text(VietnameseTimeFormatter.relative(from: notif.createdAt))
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                }
            }
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(notif.isRead ? AppPalette.surface : AppPalette.primarySoft)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(notif.isRead ? AppPalette.border.opacity(0.45) : AppPalette.primary.opacity(0.35), lineWidth: 0.75)
            )
        }
        .buttonStyle(.plain)
    }

    private func handleNotificationTap(_ notif: NotificationRecord) async {
        await vm.markSingleRead(notif, using: engineManager)
        switch notif.notificationType.uppercased() {
        case "POST_LIKE", "POST_COMMENT":
            guard let postId = notif.postId, !postId.isEmpty else { return }
            isOpeningPost = true
            let resolved = await vm.resolvePostForNotification(postId: postId, using: engineManager)
            isOpeningPost = false
            if let resolved {
                commentingPost = resolved
            }
        case "FRIEND_REQUEST":
            onOpenFriendsTab()
        case "COUPLE_REQUEST":
            onOpenCouple()
        default:
            break
        }
    }
}
