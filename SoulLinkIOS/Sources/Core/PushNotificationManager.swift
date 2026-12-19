import Foundation
import PushKit
import UIKit
import UserNotifications

@MainActor
final class PushNotificationManager: ObservableObject {
    static let shared = PushNotificationManager()

    @Published private(set) var apnsDeviceToken: String?
    @Published private(set) var voipPushToken: String?
    @Published private(set) var notificationPermissionGranted: Bool = false

    private var lastUploadedSignature: String?

    private init() {
        self.apnsDeviceToken = KeychainStore.shared.loadApnsToken()
        self.voipPushToken = KeychainStore.shared.loadVoipPushToken()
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

        center.requestAuthorization(options: [.alert, .badge, .sound]) { granted, _ in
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
        completionHandler([.banner, .badge, .sound])
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        let userInfo = response.notification.request.content.userInfo
        Task { @MainActor in
            EngineManager.shared.handlePushNotificationTap(userInfo: userInfo)
        }
        completionHandler()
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

        let reportIncomingCall = {
            MainActor.assumeIsolated {
                CallSessionManager.shared.presentIncomingVoipPushCall(
                    callId: callId,
                    peerId: peerId,
                    peerName: peerName,
                    peerAvatar: peerAvatar,
                    isVideo: isVideo,
                    sdpOffer: sdpOffer
                )
            }
        }
        if Thread.isMainThread {
            reportIncomingCall()
        } else {
            DispatchQueue.main.sync(execute: reportIncomingCall)
        }
        completion()
    }

    nonisolated private static func hexString(from data: Data) -> String {
        data.map { String(format: "%02x", $0) }.joined()
    }
}
