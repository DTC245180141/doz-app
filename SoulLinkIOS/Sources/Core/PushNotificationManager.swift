import Foundation
import PushKit
import UIKit
import UserNotifications

@MainActor
final class PushNotificationManager: ObservableObject {
    static let shared = PushNotificationManager()

    enum CategoryID {
        static let message = "MEYIN_MESSAGE"
        static let call = "MEYIN_CALL"
        static let interaction = "MEYIN_INTERACTION"
        static let security = "MEYIN_SECURITY"
    }

    enum ActionID {
        static let replyMessage = "ACTION_REPLY_MESSAGE"
        static let markRead = "ACTION_MARK_READ"
        static let answerCall = "ACTION_ANSWER_CALL"
        static let declineCall = "ACTION_DECLINE_CALL"
        static let viewDetail = "ACTION_VIEW_DETAIL"
    }

    @Published private(set) var apnsDeviceToken: String?
    @Published private(set) var voipPushToken: String?
    @Published private(set) var notificationPermissionGranted: Bool = false

    /// Cuộc trò chuyện đang mở để không bắn banner trùng khi người dùng đang đọc trực tiếp.
    var activeDirectPeerId: String?
    var activeGroupId: String?

    private var lastUploadedSignature: String?

    private init() {
        self.apnsDeviceToken = KeychainStore.shared.loadApnsToken()
        self.voipPushToken = KeychainStore.shared.loadVoipPushToken()
    }

    func registerNotificationCategories() {
        let replyAction = UNTextInputNotificationAction(
            identifier: ActionID.replyMessage,
            title: "Trả lời",
            options: [],
            textInputButtonTitle: "Gửi",
            textInputPlaceholder: "Nhập tin nhắn..."
        )
        let markReadAction = UNNotificationAction(
            identifier: ActionID.markRead,
            title: "Đánh dấu đã đọc",
            options: []
        )
        let messageCategory = UNNotificationCategory(
            identifier: CategoryID.message,
            actions: [replyAction, markReadAction],
            intentIdentifiers: [],
            options: [.customDismissAction]
        )

        let answerCallAction = UNNotificationAction(
            identifier: ActionID.answerCall,
            title: "Nghe máy",
            options: [.foreground]
        )
        let declineCallAction = UNNotificationAction(
            identifier: ActionID.declineCall,
            title: "Từ chối",
            options: [.destructive]
        )
        let callCategory = UNNotificationCategory(
            identifier: CategoryID.call,
            actions: [answerCallAction, declineCallAction],
            intentIdentifiers: [],
            options: [.customDismissAction]
        )

        let viewInteractionAction = UNNotificationAction(
            identifier: ActionID.viewDetail,
            title: "Xem ngay",
            options: [.foreground]
        )
        let interactionCategory = UNNotificationCategory(
            identifier: CategoryID.interaction,
            actions: [viewInteractionAction],
            intentIdentifiers: [],
            options: []
        )

        let checkSecurityAction = UNNotificationAction(
            identifier: ActionID.viewDetail,
            title: "Kiểm tra",
            options: [.foreground]
        )
        let securityCategory = UNNotificationCategory(
            identifier: CategoryID.security,
            actions: [checkSecurityAction],
            intentIdentifiers: [],
            options: []
        )

        UNUserNotificationCenter.current().setNotificationCategories([
            messageCategory,
            callCategory,
            interactionCategory,
            securityCategory,
        ])
    }

    func updateBadgeCount(_ count: Int) {
        let clamped = max(0, count)
        if #available(iOS 16.0, *) {
            UNUserNotificationCenter.current().setBadgeCount(clamped) { _ in }
        } else {
            UIApplication.shared.applicationIconBadgeNumber = clamped
        }
    }

    func scheduleLocalNotification(
        identifier: String,
        title: String,
        body: String,
        categoryIdentifier: String,
        userInfo: [AnyHashable: Any] = [:],
        badgeCount: Int? = nil
    ) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.categoryIdentifier = categoryIdentifier
        content.userInfo = userInfo
        if let badgeCount {
            content.badge = NSNumber(value: max(0, badgeCount))
        }
        let request = UNNotificationRequest(
            identifier: identifier,
            content: content,
            trigger: nil
        )
        UNUserNotificationCenter.current().add(request) { _ in }
    }

    func updateApnsToken(_ hexToken: String) {
        let clean = hexToken.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        apnsDeviceToken = clean
        KeychainStore.shared.saveApnsToken(clean)
        syncPushTokensToServerIfNeeded()
    }

    func updateVoipToken(_ hexToken: String) {
        let clean = hexToken.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        voipPushToken = clean
        KeychainStore.shared.saveVoipPushToken(clean)
        syncPushTokensToServerIfNeeded()
    }

    func updatePermissionStatus(_ granted: Bool) {
        notificationPermissionGranted = granted
    }

    func syncPushTokensToServerIfNeeded(force: Bool = false) {
        let apns = apnsDeviceToken ?? KeychainStore.shared.loadApnsToken()
        let voip = voipPushToken ?? KeychainStore.shared.loadVoipPushToken()
        guard (apns?.isEmpty == false) || (voip?.isEmpty == false) else { return }
        guard EngineManager.shared.stage == .main, EngineManager.shared.engine != nil else { return }

        let sig = "\(apns ?? "")|\(voip ?? "")"
        if !force && lastUploadedSignature == sig {
            return
        }

        Task { @MainActor [weak self] in
            guard let self else { return }
            var body: [String: Any] = ["platform": "ios"]
            if let apns, !apns.isEmpty {
                body["apns_token"] = apns
            }
            if let voip, !voip.isEmpty {
                body["voip_token"] = voip
            }
            do {
                // TODO(backend): Bổ sung route POST /api/v1/users/me/push-tokens bên backend-rust để lưu APNs/VoIP token.
                _ = try await EngineManager.shared.sendSignedJsonRequest(
                    method: "POST",
                    path: "/api/v1/users/me/push-tokens",
                    jsonObject: body
                )
                self.lastUploadedSignature = sig
            } catch {
                // Safe no-op: backend chưa mở route /api/v1/users/me/push-tokens hoặc đang offline
            }
        }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate, PKPushRegistryDelegate {
    private var voipRegistry: PKPushRegistry?

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        let center = UNUserNotificationCenter.current()
        center.delegate = self

        Task { @MainActor in
            PushNotificationManager.shared.registerNotificationCategories()
        }

        center.requestAuthorization(options: [.alert, .badge, .sound, .provisional]) { granted, _ in
            Task { @MainActor in
                PushNotificationManager.shared.updatePermissionStatus(granted)
            }
            DispatchQueue.main.async {
                application.registerForRemoteNotifications()
            }
        }

        let registry = PKPushRegistry(queue: .main)
        registry.delegate = self
        registry.desiredPushTypes = [.voIP]
        self.voipRegistry = registry

        return true
    }

    func application(
        _ application: UIApplication,
        didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data
    ) {
        let hex = Self.hexString(from: deviceToken)
        Task { @MainActor in
            PushNotificationManager.shared.updateApnsToken(hex)
        }
    }

    func application(
        _ application: UIApplication,
        didFailToRegisterForRemoteNotificationsWithError error: Error
    ) {
        // Simulator or unsigned builds do not receive APNs tokens; fail silently.
    }

    // MARK: - UNUserNotificationCenterDelegate

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        let userInfo = notification.request.content.userInfo
        let peerId = ((userInfo["peer_id"] as? String) ?? (userInfo["sender_id"] as? String) ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let groupId = ((userInfo["group_id"] as? String) ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)

        Task { @MainActor in
            let activePeer = PushNotificationManager.shared.activeDirectPeerId?
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let activeGroup = PushNotificationManager.shared.activeGroupId?
                .trimmingCharacters(in: .whitespacesAndNewlines)

            let isSameDirect = !peerId.isEmpty
                && (activePeer?.caseInsensitiveCompare(peerId) == .orderedSame)
            let isSameGroup = !groupId.isEmpty
                && (activeGroup?.caseInsensitiveCompare(groupId) == .orderedSame)

            if isSameDirect || isSameGroup {
                completionHandler([])
            } else {
                completionHandler([.banner, .badge, .sound])
            }
        }
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        let userInfo = response.notification.request.content.userInfo
        let actionId = response.actionIdentifier
        let replyText = (response as? UNTextInputNotificationResponse)?.userText
            .trimmingCharacters(in: .whitespacesAndNewlines)

        Task { @MainActor in
            defer { completionHandler() }
            let peerId = (userInfo["peer_id"] as? String) ?? (userInfo["sender_id"] as? String) ?? ""
            let groupId = (userInfo["group_id"] as? String) ?? ""

            switch actionId {
            case PushNotificationManager.ActionID.replyMessage:
                if let text = replyText, !text.isEmpty, let engine = EngineManager.shared.engine {
                    if !groupId.isEmpty {
                        _ = try? await engine.sendGroupChatMessage(
                            groupId: groupId,
                            content: text,
                            imageUrls: [],
                            videoUrl: nil,
                            videoThumbnailUrl: nil,
                            replyToId: nil,
                            replyPreview: nil
                        )
                    } else if !peerId.isEmpty {
                        _ = try? await engine.sendDirectMessage(
                            peerId: peerId,
                            messageType: "TEXT",
                            content: text,
                            imageUrls: [],
                            videoUrl: nil,
                            videoThumbnailMediaId: nil,
                            replyToId: nil,
                            replyPreview: nil
                        )
                        _ = try? await engine.markDirectMessagesRead(peerId: peerId)
                    }
                    EngineManager.shared.syncAppBadgeCount()
                }
            case PushNotificationManager.ActionID.markRead:
                if !peerId.isEmpty, let engine = EngineManager.shared.engine {
                    _ = try? await engine.markDirectMessagesRead(peerId: peerId)
                    EngineManager.shared.syncAppBadgeCount()
                }
            case PushNotificationManager.ActionID.declineCall:
                break
            default:
                EngineManager.shared.handlePushNotificationTap(userInfo: userInfo)
            }
        }
    }

    // MARK: - PKPushRegistryDelegate (VoIP PushKit -> CallKit)

    nonisolated func pushRegistry(
        _ registry: PKPushRegistry,
        didUpdate pushCredentials: PKPushCredentials,
        for type: PKPushType
    ) {
        guard type == .voIP else { return }
        let hex = Self.hexString(from: pushCredentials.token)
        Task { @MainActor in
            PushNotificationManager.shared.updateVoipToken(hex)
        }
    }

    nonisolated func pushRegistry(
        _ registry: PKPushRegistry,
        didInvalidatePushTokenFor type: PKPushType
    ) {
        // Next launch will re-register VoIP push credentials
    }

    nonisolated func pushRegistry(
        _ registry: PKPushRegistry,
        didReceiveIncomingPushWith payload: PKPushPayload,
        for type: PKPushType,
        completion: @escaping () -> Void
    ) {
        guard type == .voIP else {
            completion()
            return
        }
        let dict = payload.dictionaryPayload
        let callId = ((dict["call_id"] as? String) ?? UUID().uuidString).lowercased()
        let peerId = (dict["peer_id"] as? String) ?? (dict["caller_id"] as? String) ?? ""
        let peerName = (dict["peer_name"] as? String) ?? (dict["caller_name"] as? String) ?? "Người dùng Meyin"
        let peerAvatar = (dict["peer_avatar"] as? String) ?? (dict["caller_avatar"] as? String)
        let isVideo = (dict["is_video"] as? Bool) ?? ((dict["is_video"] as? NSNumber)?.boolValue ?? false)
        let sdpOffer = (dict["sdp"] as? String) ?? (dict["sdp_offer"] as? String)

        if Thread.isMainThread {
            MainActor.assumeIsolated {
                CallSessionManager.shared.presentIncomingVoipPushCall(
                    callId: callId,
                    peerId: peerId,
                    peerName: peerName,
                    peerAvatar: peerAvatar,
                    isVideo: isVideo,
                    sdpOffer: sdpOffer,
                    completion: completion
                )
            }
        } else {
            Task { @MainActor in
                CallSessionManager.shared.presentIncomingVoipPushCall(
                    callId: callId,
                    peerId: peerId,
                    peerName: peerName,
                    peerAvatar: peerAvatar,
                    isVideo: isVideo,
                    sdpOffer: sdpOffer,
                    completion: completion
                )
            }
        }
    }

    nonisolated private static func hexString(from data: Data) -> String {
        data.map { String(format: "%02x", $0) }.joined()
    }
}
