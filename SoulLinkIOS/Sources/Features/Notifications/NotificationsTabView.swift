import Combine
import SwiftUI

enum NotificationFilterTab: Int, CaseIterable, Identifiable {
    case all = 0
    case interactions = 1
    case systemAndModeration = 2

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .all: return "Tất cả"
        case .interactions: return "Tương tác"
        case .systemAndModeration: return "Hệ thống & Nhắc lịch"
        }
    }
}

/// Shared unified model merging interaction notifications (`NotificationRecord`)
/// and security/system notifications (`SystemNotificationRecord`) from `EngineManager`.
enum UnifiedNotificationItem: Identifiable {
    case interaction(NotificationRecord)
    case system(SystemNotificationRecord)

    var id: String {
        switch self {
        case .interaction(let n): return "i:\(n.id)"
        case .system(let s): return "s:\(s.id)"
        }
    }

    var createdAt: String {
        switch self {
        case .interaction(let n): return n.createdAt
        case .system(let s): return s.createdAt
        }
    }

    var isRead: Bool {
        switch self {
        case .interaction(let n): return n.isRead
        case .system(let s): return s.isRead
        }
    }

    var isSystemOrReminder: Bool {
        switch self {
        case .system:
            return true
        case .interaction(let n):
            let t = n.notificationType.uppercased()
            return NotificationsViewModel.moderationAndSystemTypes.contains(t)
                || NotificationsViewModel.reminderTypes.contains(t)
        }
    }
}

enum UnifiedNotificationHelper {
    private static let bodyFallbackKeys = ["message", "body", "content", "detail", "description", "reason", "text"]

    static func mergedAndSorted(
        interactions: [NotificationRecord],
        system: [SystemNotificationRecord]
    ) -> [UnifiedNotificationItem] {
        var seen = Set<String>()
        var combined: [UnifiedNotificationItem] = []
        combined.reserveCapacity(interactions.count + system.count)

        for sys in system {
            let item = UnifiedNotificationItem.system(sys)
            if seen.insert(item.id).inserted {
                combined.append(item)
            }
        }
        for notif in interactions {
            let item = UnifiedNotificationItem.interaction(notif)
            if seen.insert(item.id).inserted {
                combined.append(item)
            }
        }

        return combined.sorted { lhs, rhs in
            let lTs = VietnameseTimeFormatter.parseDate(lhs.createdAt)?.timeIntervalSince1970 ?? 0
            let rTs = VietnameseTimeFormatter.parseDate(rhs.createdAt)?.timeIntervalSince1970 ?? 0
            if lTs != rTs { return lTs > rTs }
            return lhs.createdAt > rhs.createdAt
        }
    }

    static func filter(
        _ items: [UnifiedNotificationItem],
        by tab: NotificationFilterTab
    ) -> [UnifiedNotificationItem] {
        switch tab {
        case .all:
            return items
        case .interactions:
            return items.filter { !$0.isSystemOrReminder }
        case .systemAndModeration:
            return items.filter { $0.isSystemOrReminder }
        }
    }

    static func latestBannerSummary(
        interactions: [NotificationRecord],
        system: [SystemNotificationRecord]
    ) -> String {
        guard let newest = mergedAndSorted(interactions: interactions, system: system).first else {
            return "Tương tác, bảo mật & thông báo hệ thống"
        }
        switch newest {
        case .system(let sys):
            let title = resolvedSystemTitle(for: sys)
            let body = resolvedSystemBody(for: sys)
            return body.isEmpty ? title : "\(title) — \(body)"
        case .interaction(let notif):
            let type = notif.notificationType.uppercased()
            let actor = resolvedActorName(for: notif, normalizedType: type)
            let (actionText, _, _) = interactionPresentation(for: type)
            let detail = notif.previewText.trimmingCharacters(in: .whitespacesAndNewlines)
            if !detail.isEmpty {
                return "\(actor) \(actionText): \(detail)"
            }
            return "\(actor) \(actionText)"
        }
    }

    static func resolvedActorName(for notif: NotificationRecord, normalizedType: String) -> String {
        switch normalizedType {
        case "POST_MODERATION":
            return "Quản trị viên Meyin"
        case "ACCOUNT_MODERATION", "SYSTEM_NOTICE", "APP_UPDATE", "SECURITY_ALERT", "NEW_DEVICE_LOGIN":
            return "Hệ thống Meyin"
        case "ANNIVERSARY_REMINDER", "COUPLE_REMINDER", "REMINDER", "SCHEDULE_REMINDER":
            return notif.actorDisplayName.isEmpty ? "Nhắc lịch Meyin" : notif.actorDisplayName
        default:
            if !notif.actorDisplayName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return notif.actorDisplayName
            }
            if !notif.actorUsername.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return notif.actorUsername
            }
            return "Meyin"
        }
    }

    static func interactionPresentation(for normalizedType: String) -> (String, String, Color) {
        switch normalizedType {
        case "POST_LIKE", "POST_REACTION":
            return ("đã thả cảm xúc bài viết của bạn", "heart.fill", AppPalette.primary)
        case "POST_COMMENT":
            return ("đã bình luận bài viết của bạn", "bubble.right.fill", AppPalette.secondary)
        case "COMMENT_REPLY":
            return ("đã trả lời bình luận của bạn", "arrowshape.turn.up.left.fill", AppPalette.secondary)
        case "MENTION", "POST_MENTION":
            return ("đã nhắc đến bạn (@mention) trong bình luận", "at", AppPalette.primary)
        case "FRIEND_REQUEST":
            return ("đã gửi cho bạn lời mời kết bạn", "person.badge.plus", AppPalette.success)
        case "COUPLE_REQUEST":
            return ("đã gửi cho bạn lời mời ghép đôi", "heart.circle.fill", AppPalette.primary)
        case "ANNIVERSARY_REMINDER", "COUPLE_REMINDER", "REMINDER", "SCHEDULE_REMINDER":
            return ("Nhắc lịch kỷ niệm & sự kiện quan trọng", "calendar.badge.clock", AppPalette.warning)
        case "POST_MODERATION":
            return ("Thông báo bài viết bị kiểm duyệt / xóa", "exclamationmark.shield.fill", AppPalette.danger)
        case "ACCOUNT_MODERATION":
            return ("Thông báo trạng thái & kiểm duyệt tài khoản", "shield.lefthalf.filled", AppPalette.warning)
        case "SECURITY_ALERT", "NEW_DEVICE_LOGIN":
            return ("Cảnh báo bảo mật tài khoản", "lock.shield.fill", AppPalette.danger)
        case "SYSTEM_NOTICE", "APP_UPDATE":
            return ("Thông báo hệ thống Meyin", "bell.badge.fill", AppPalette.secondary)
        default:
            return ("đã gửi một thông báo cho bạn", "bell.fill", AppPalette.secondary)
        }
    }

    static func resolvedSystemTitle(for sys: SystemNotificationRecord) -> String {
        let trimmed = sys.title.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { return trimmed }
        switch sys.category.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() {
        case "NEW_DEVICE_LOGIN", "LOGIN_ALERT":
            return "Đăng nhập từ thiết bị mới"
        case "SECURITY_ALERT", "SECURITY", "PASSWORD_CHANGED", "KEY_CHANGED":
            return "Cảnh báo bảo mật"
        case "POST_MODERATION":
            return "Kiểm duyệt bài viết"
        case "ACCOUNT_MODERATION":
            return "Trạng thái tài khoản"
        case "APP_UPDATE":
            return "Cập nhật ứng dụng"
        default:
            return "Thông báo hệ thống Meyin"
        }
    }

    static func resolvedSystemBody(for sys: SystemNotificationRecord) -> String {
        let trimmed = sys.body.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { return trimmed }

        if let data = sys.metadataJson.data(using: .utf8),
           let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            for key in bodyFallbackKeys {
                if let val = obj[key] as? String {
                    let clean = val.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !clean.isEmpty { return clean }
                }
            }
            var parts: [String] = []
            if let model = (obj["device_model"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
               !model.isEmpty {
                parts.append("Thiết bị: \(model)")
            }
            if let ip = ((obj["masked_ip"] as? String) ?? (obj["ip"] as? String))?.trimmingCharacters(in: .whitespacesAndNewlines),
               !ip.isEmpty {
                parts.append("IP: \(ip)")
            }
            if !parts.isEmpty {
                return parts.joined(separator: " • ")
            }
        }
        return "Nhấn để xem chi tiết thông báo hệ thống từ Meyin."
    }

    static func systemPresentation(for sys: SystemNotificationRecord) -> (String, Color) {
        let cat = sys.category.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if cat.contains("LOGIN") || cat.contains("SECURITY") || cat.contains("DEVICE") || cat.contains("KEY") {
            return ("lock.shield.fill", AppPalette.danger)
        }
        if cat.contains("POST_MODERATION") {
            return ("exclamationmark.shield.fill", AppPalette.danger)
        }
        if cat.contains("ACCOUNT_MODERATION") || cat.contains("WARN") {
            return ("shield.lefthalf.filled", AppPalette.warning)
        }
        if cat.contains("UPDATE") {
            return ("arrow.down.app.fill", AppPalette.primary)
        }
        return ("bell.badge.fill", AppPalette.secondary)
    }

    static func systemAlertTitle(for notif: NotificationRecord?) -> String {
        guard let notif else { return "Thông báo hệ thống" }
        switch notif.notificationType.uppercased() {
        case "POST_MODERATION": return "Kiểm duyệt bài viết"
        case "ACCOUNT_MODERATION": return "Trạng thái tài khoản"
        case "SECURITY_ALERT", "NEW_DEVICE_LOGIN": return "Cảnh báo bảo mật"
        default: return "Thông báo hệ thống"
        }
    }

    static func markReadCopy(_ n: NotificationRecord, isRead: Bool) -> NotificationRecord {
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

    static func markSystemReadCopy(_ s: SystemNotificationRecord, isRead: Bool) -> SystemNotificationRecord {
        SystemNotificationRecord(
            id: s.id,
            userId: s.userId,
            category: s.category,
            title: s.title,
            body: s.body,
            metadataJson: s.metadataJson,
            isRead: isRead,
            createdAt: s.createdAt
        )
    }
}

private struct NotificationAlertDetail: Identifiable {
    let id = UUID()
    let title: String
    let message: String
}

@MainActor
final class NotificationsViewModel: ObservableObject {
    @Published var isLoading: Bool = false
    @Published var errorMessage: String?

    private var hasLoadedOnce: Bool = false

    static let interactionTypes: Set<String> = [
        "POST_LIKE",
        "POST_REACTION",
        "POST_COMMENT",
        "COMMENT_REPLY",
        "MENTION",
        "POST_MENTION",
        "FRIEND_REQUEST",
        "COUPLE_REQUEST",
    ]

    static let reminderTypes: Set<String> = [
        "ANNIVERSARY_REMINDER",
        "COUPLE_REMINDER",
        "REMINDER",
        "SCHEDULE_REMINDER",
    ]

    static let moderationAndSystemTypes: Set<String> = [
        "POST_MODERATION",
        "ACCOUNT_MODERATION",
        "SYSTEM_NOTICE",
        "APP_UPDATE",
        "SECURITY_ALERT",
        "NEW_DEVICE_LOGIN",
    ]

    func loadInitialIfNeeded(using engineManager: EngineManager) async {
        guard !hasLoadedOnce else { return }
        hasLoadedOnce = true
        await refresh(using: engineManager)
    }

    func refresh(using engineManager: EngineManager) async {
        guard engineManager.engine != nil else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        await engineManager.refreshAllNotifications(markAllRead: false)
    }

    func markAllRead(using engineManager: EngineManager) async {
        guard engineManager.engine != nil else { return }
        await engineManager.refreshAllNotifications(markAllRead: true)
        HapticFeedback.success()
    }

    func markSingleInteractionRead(_ notif: NotificationRecord, using engineManager: EngineManager) async {
        guard !notif.isRead, let engine = engineManager.engine else { return }
        engineManager.interactionNotifications = engineManager.interactionNotifications.map { item in
            item.id == notif.id ? UnifiedNotificationHelper.markReadCopy(item, isRead: true) : item
        }
        engineManager.unreadNotificationsCount = max(0, engineManager.unreadNotificationsCount - 1)
        engineManager.syncAppBadgeCount()

        if let remaining = try? await engine.markNotificationsRead(notificationId: notif.id) {
            engineManager.unreadNotificationsCount = max(0, Int(remaining))
            engineManager.syncAppBadgeCount()
        }
    }

    func markSingleSystemRead(_ sys: SystemNotificationRecord, using engineManager: EngineManager) async {
        guard !sys.isRead, let engine = engineManager.engine else { return }
        engineManager.systemNotifications = engineManager.systemNotifications.map { item in
            item.id == sys.id ? UnifiedNotificationHelper.markSystemReadCopy(item, isRead: true) : item
        }
        engineManager.unreadSystemNotificationsCount = max(0, engineManager.unreadSystemNotificationsCount - 1)
        engineManager.syncAppBadgeCount()

        if let remaining = try? await engine.markSystemNotificationsRead(notificationIds: [sys.id]) {
            engineManager.unreadSystemNotificationsCount = max(0, Int(remaining))
            engineManager.syncAppBadgeCount()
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
}

/// Notifications screen synced with `EngineManager` (`interactionNotifications` + `systemNotifications`).
struct NotificationsTabView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @StateObject private var vm = NotificationsViewModel()

    let onOpenFriendsTab: () -> Void
    let onOpenCouple: () -> Void
    let onOpenCommunityGroups: () -> Void

    @State private var activeFilter: NotificationFilterTab = .all
    @State private var commentingPost: FeedPostRecord?
    @State private var commentingHighlightCommentId: String?
    @State private var isOpeningPost: Bool = false
    @State private var selectedAlertDetail: NotificationAlertDetail?
    @State private var unavailablePostAlert: String?

    private var selectedAlertPresentedBinding: Binding<Bool> {
        Binding(
            get: { selectedAlertDetail != nil },
            set: { if !$0 { selectedAlertDetail = nil } }
        )
    }

    private var unavailablePostPresentedBinding: Binding<Bool> {
        Binding(
            get: { unavailablePostAlert != nil },
            set: { if !$0 { unavailablePostAlert = nil } }
        )
    }

    var body: some View {
        let merged = UnifiedNotificationHelper.mergedAndSorted(
            interactions: engineManager.interactionNotifications,
            system: engineManager.systemNotifications
        )
        let visible = UnifiedNotificationHelper.filter(merged, by: activeFilter)
        let unreadCount = merged.reduce(0) { $0 + ($1.isRead ? 0 : 1) }

        let content = scrollContent(visibleItems: visible, unreadTotalCount: unreadCount)
        let withOverlays = attachOverlays(to: content)
        return attachAlerts(to: withOverlays)
    }

    @MainActor
    private func scrollContent(visibleItems: [UnifiedNotificationItem], unreadTotalCount: Int) -> some View {
        ScrollView {
            LazyVStack(spacing: 12) {
                headerCard(unreadTotalCount: unreadTotalCount)
                Picker("Bộ lọc thông báo", selection: $activeFilter) {
                    ForEach(NotificationFilterTab.allCases) { tab in
                        Text(tab.title).tag(tab)
                    }
                }
                .pickerStyle(.segmented)

                if let errorMsg = vm.errorMessage, !errorMsg.isEmpty {
                    errorBanner(errorMsg)
                }

                listStateView(visibleItems: visibleItems)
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
    }

    @MainActor
    private func attachOverlays<Content: View>(to content: Content) -> some View {
        content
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
            .sheet(item: $commentingPost, onDismiss: {
                commentingHighlightCommentId = nil
            }) { activePost in
                CommentsSheetView(
                    post: activePost,
                    onCommentAdded: {},
                    highlightCommentId: commentingHighlightCommentId
                )
                .environmentObject(engineManager)
            }
    }

    @MainActor
    private func attachAlerts<Content: View>(to content: Content) -> some View {
        content
            .alert(
                selectedAlertDetail?.title ?? "Thông báo hệ thống",
                isPresented: selectedAlertPresentedBinding
            ) {
                Button("Đã hiểu", role: .cancel) { selectedAlertDetail = nil }
            } message: {
                Text(verbatim: selectedAlertDetail?.message ?? "")
            }
            .alert(
                "Không thể mở bài viết",
                isPresented: unavailablePostPresentedBinding
            ) {
                Button("Đóng", role: .cancel) { unavailablePostAlert = nil }
            } message: {
                Text(verbatim: unavailablePostAlert ?? "")
            }
    }

    @ViewBuilder
    private func listStateView(visibleItems: [UnifiedNotificationItem]) -> some View {
        if vm.isLoading && visibleItems.isEmpty {
            VStack(spacing: 10) {
                MeyinLoadingView()
                Text("Đang tải thông báo...")
                    .font(.footnote)
                    .foregroundColor(AppPalette.textSecondary)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 48)
            .solidCard()
        } else if visibleItems.isEmpty {
            VStack(spacing: 12) {
                Image(systemName: "bell.slash.fill")
                    .font(.system(size: 36))
                    .foregroundColor(AppPalette.primary)
                Text("Chưa có thông báo mới")
                    .font(.headline)
                    .foregroundColor(AppPalette.textPrimary)
                Text("Thông báo bảo mật, tương tác, @mention, nhắc lịch kỷ niệm, kết bạn và kiểm duyệt nội dung sẽ hiển thị tại đây.")
                    .font(.footnote)
                    .foregroundColor(AppPalette.textSecondary)
                    .multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 20)
            .solidCard()
        } else {
            ForEach(visibleItems) { item in
                switch item {
                case .system(let sys):
                    systemNotificationRow(sys)
                case .interaction(let notif):
                    interactionNotificationRow(notif)
                }
            }
        }
    }

    private func errorBanner(_ errorMsg: String) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundColor(AppPalette.warning)
            Text(verbatim: errorMsg)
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

    private func headerCard(unreadTotalCount: Int) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(unreadTotalCount > 0
                     ? "\(unreadTotalCount) thông báo chưa đọc"
                     : "Tất cả thông báo đã cập nhật")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(2)
                Text("Bảo mật, tương tác, @mention & nhắc lịch")
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
                    .lineLimit(2)
            }
            .frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)

            if unreadTotalCount > 0 {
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

    private func systemNotificationRow(_ sys: SystemNotificationRecord) -> some View {
        let title = UnifiedNotificationHelper.resolvedSystemTitle(for: sys)
        let bodyText = UnifiedNotificationHelper.resolvedSystemBody(for: sys)
        let (badgeIcon, badgeColor) = UnifiedNotificationHelper.systemPresentation(for: sys)

        return Button {
            HapticFeedback.light()
            Task { await vm.markSingleSystemRead(sys, using: engineManager) }
            selectedAlertDetail = NotificationAlertDetail(title: title, message: bodyText)
        } label: {
            HStack(alignment: .top, spacing: 12) {
                ZStack {
                    Circle()
                        .fill(badgeColor.opacity(0.16))
                        .frame(width: 44, height: 44)
                    Image(systemName: badgeIcon)
                        .font(.title3.weight(.semibold))
                        .foregroundColor(badgeColor)
                }

                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 4) {
                        Text(verbatim: title)
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)
                            .lineLimit(2)
                        Spacer()
                        if !sys.isRead {
                            Circle()
                                .fill(AppPalette.primary)
                                .frame(width: 8, height: 8)
                        }
                    }

                    Text(verbatim: bodyText)
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(4)
                        .fixedSize(horizontal: false, vertical: true)

                    Text(VietnameseTimeFormatter.relative(from: sys.createdAt))
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                }
            }
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(sys.isRead ? AppPalette.surface : AppPalette.primarySoft)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(
                        sys.isRead ? AppPalette.border.opacity(0.45) : badgeColor.opacity(0.42),
                        lineWidth: 0.75
                    )
            )
        }
        .buttonStyle(.plain)
    }

    private func interactionNotificationRow(_ notif: NotificationRecord) -> some View {
        let type = notif.notificationType.uppercased()
        let actorName = UnifiedNotificationHelper.resolvedActorName(for: notif, normalizedType: type)
        let (actionText, badgeIcon, badgeColor) = UnifiedNotificationHelper.interactionPresentation(for: type)
        let isModerationOrSystem = NotificationsViewModel.moderationAndSystemTypes.contains(type)
        let preview = notif.previewText.trimmingCharacters(in: .whitespacesAndNewlines)

        return Button {
            HapticFeedback.light()
            Task { await handleInteractionTap(notif) }
        } label: {
            HStack(alignment: .top, spacing: 12) {
                ZStack(alignment: .bottomTrailing) {
                    if isModerationOrSystem {
                        ZStack {
                            Circle()
                                .fill(badgeColor.opacity(0.16))
                                .frame(width: 44, height: 44)
                            Image(systemName: badgeIcon)
                                .font(.title3.weight(.semibold))
                                .foregroundColor(badgeColor)
                        }
                    } else {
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
                }

                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 4) {
                        Text(verbatim: actorName)
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)
                            .lineLimit(1)
                        if !isModerationOrSystem && notif.actorIsVerifiedRealUser {
                            VerifiedRealUserStarBadge(compact: true)
                        }
                        Spacer()
                        if !notif.isRead {
                            Circle()
                                .fill(AppPalette.primary)
                                .frame(width: 8, height: 8)
                        }
                    }

                    Text(verbatim: actionText)
                        .font(.caption.weight(.medium))
                        .foregroundColor(type == "POST_MODERATION" ? AppPalette.danger : AppPalette.textPrimary)
                        .fixedSize(horizontal: false, vertical: true)

                    if !preview.isEmpty {
                        Text(verbatim: isModerationOrSystem ? preview : "\"\(preview)\"")
                            .font(.caption2)
                            .foregroundColor(AppPalette.textSecondary)
                            .lineLimit(isModerationOrSystem ? 3 : 2)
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
                    .stroke(
                        type == "POST_MODERATION" && !notif.isRead
                            ? AppPalette.danger.opacity(0.45)
                            : (notif.isRead ? AppPalette.border.opacity(0.45) : AppPalette.primary.opacity(0.35)),
                        lineWidth: 0.75
                    )
            )
        }
        .buttonStyle(.plain)
    }

    private func handleInteractionTap(_ notif: NotificationRecord) async {
        await vm.markSingleInteractionRead(notif, using: engineManager)
        let type = notif.notificationType.uppercased()
        switch type {
        case "POST_LIKE", "POST_REACTION", "POST_COMMENT", "COMMENT_REPLY", "MENTION", "POST_MENTION":
            guard let postId = notif.postId, !postId.isEmpty else {
                unavailablePostAlert = "Bài viết liên quan không còn khả dụng."
                return
            }
            isOpeningPost = true
            let resolved = await engineManager.resolvePostForNotification(postId: postId)
            isOpeningPost = false
            if let resolved {
                commentingHighlightCommentId = notif.commentId
                commentingPost = resolved
            } else {
                unavailablePostAlert = "Bài viết này có thể đã bị xóa hoặc bạn không còn quyền xem."
            }
        case "FRIEND_REQUEST":
            onOpenFriendsTab()
        case "COUPLE_REQUEST", "ANNIVERSARY_REMINDER", "COUPLE_REMINDER", "REMINDER", "SCHEDULE_REMINDER":
            onOpenCouple()
        default:
            let title = UnifiedNotificationHelper.systemAlertTitle(for: notif)
            let detail = notif.previewText.trimmingCharacters(in: .whitespacesAndNewlines)
            let (fallback, _, _) = UnifiedNotificationHelper.interactionPresentation(for: type)
            selectedAlertDetail = NotificationAlertDetail(
                title: title,
                message: detail.isEmpty ? fallback : detail
            )
        }
    }
}
