import AVFoundation
import Combine
import CryptoKit
import Foundation
import Network
import SwiftUI
import UIKit

enum DeepLinkDestination: Equatable, Identifiable {
    case profile(userId: String)
    case group(groupIdOrCode: String)
    case couple(codeOrId: String?)

    var id: String {
        switch self {
        case .profile(let id): return "profile:\(id)"
        case .group(let id): return "group:\(id)"
        case .couple(let code): return "couple:\(code ?? "")"
        }
    }
}

enum AppStage: Equatable {
    case loading
    case gate
    case auth
    case main
    case error(String)
}

struct ForceUpdateNotice: Equatable {
    let minSupportedVersionCode: Int32
    let latestVersionCode: Int32
    let updateUrl: String
    let message: String
}

struct SessionKickedNotice: Equatable {
    let reason: String
    let newDeviceModel: String?
    let kickedAtIso: String?
    let formattedMessage: String
}

/// Process-wide singleton managing the unique `SoulLinkEngine` instance,
/// UniFFI event dispatch on `@MainActor`, Keychain persistence, PIN lock lifecycle,
/// and the post-login anti-loop grace window.
@MainActor
final class EngineManager: ObservableObject {
    static let shared = EngineManager()

    static let defaultApiBaseUrl = "https://api.duanlqd.tech"
    static let currentTermsVersion = "2026-04-v1"
    static let fallbackAppVersionName = "1.0.67"
    static let fallbackAppVersionCode: Int32 = 67
    /// Minimum 5-second immunity window after login to ignore stale `SessionExpired` events.
    static let postLoginGraceWindowSeconds: TimeInterval = 6.0
    /// Minimum age before returning from background triggers a quiet catch-up sync.
    static let staleSyncThresholdSeconds: TimeInterval = 120.0

    static func resolvedAppVersionName() -> String {
        let raw = (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let rawCode = (Bundle.main.infoDictionary?["CFBundleVersion"] as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let parsedCode = Int32(rawCode) ?? 0
        if raw.isEmpty || raw.contains("$(") || parsedCode < fallbackAppVersionCode {
            return fallbackAppVersionName
        }
        return raw
    }

    static func resolvedAppVersionCode() -> Int32 {
        let raw = (Bundle.main.infoDictionary?["CFBundleVersion"] as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if let parsed = Int32(raw), parsed >= fallbackAppVersionCode {
            return parsed
        }
        return fallbackAppVersionCode
    }

    private static let apiUrlDefaultsKey = "com.doffzuck.ios.api_base_url"
    private static let acceptedTermsDefaultsKey = "com.doffzuck.ios.accepted_terms_version"
    private static let appearanceDefaultsKey = "com.doffzuck.ios.appearance_mode"

    private(set) var engine: SoulLinkEngine?
    let eventBridge: CoreEventBridge
    let keychain: KeychainStore

    private var listenerId: UInt64?
    private var lastAuthenticatedAt: Date?
    private var sessionExpiryHandled = false
    private var sessionKickedHandled = false
    private var wasBackgrounded = false
    private var lastBackgroundedAt: Date?
    private var lastFeedWarmupAt: Date = .distantPast
    private var autoReconnectTask: Task<Void, Never>?
    private var autoReconnectAttempt: Int = 0
    private var fullSyncTask: Task<Void, Never>?
    private var inFlightRefreshTask: Task<Void, Error>?
    private var inFlightClockSyncTask: Task<Int64, Error>?
    private var lastFullSyncAt: Date = .distantPast
    private var wasPreviouslyDisconnected: Bool = false
    private var isInitializingEngine: Bool = false
    private var isEvaluatingE2eeBackupPrompt: Bool = false
    private var lastE2eeBackupPromptCheckAt: Date = .distantPast
    private let apiSession: URLSession = {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.urlCache = nil
        cfg.requestCachePolicy = .reloadIgnoringLocalCacheData
        cfg.timeoutIntervalForRequest = 25
        cfg.timeoutIntervalForResource = 60
        return URLSession(configuration: cfg)
    }()
    private let networkMonitor = NWPathMonitor()
    private let networkMonitorQueue = DispatchQueue(label: "com.doffzuck.ios.network-monitor")
    private var hasStartedNetworkMonitor = false
    private var lastNetworkSignature: String?

    enum ConnectionBadgeStatus: Equatable {
        case connected(String)
        case connecting(String)
        case reconnecting(String)
        case disconnected(String)

        var label: String {
            switch self {
            case .connected(let text),
                 .connecting(let text),
                 .reconnecting(let text),
                 .disconnected(let text):
                return text
            }
        }

        var isConnected: Bool {
            if case .connected = self { return true }
            return false
        }
    }

    @Published var stage: AppStage = .loading
    @Published var coreStatus: CoreStatusDto?
    @Published var initError: String?
    @Published var apiBaseUrl: String
    @Published var currentProfile: UserProfileRecord?
    @Published var wsState: WsConnectionState = .disconnected(endpoint: "/api/v1/ws/chat", reason: "")
    @Published var isNetworkOffline: Bool = false
    @Published var lastSyncErrorMessage: String?

    @Published var isAppLocked: Bool = false
    @Published var pinSecurityState: PinSecurityStateRecord?
    @Published var biometricPromptEpoch: Int = 0

    /// True only when the user has enabled App Lock (PIN / Face ID).
    var isAppLockEnabled: Bool {
        guard let sec = pinSecurityState else { return false }
        return sec.pinEnabled && sec.hasPin
    }

    /// Show the App Switcher privacy mask strictly when App Lock is enabled
    /// and either currently locked or configured to auto-lock on background.
    var shouldShowAppSwitcherPrivacyMask: Bool {
        guard stage == .main, isAppLockEnabled else { return false }
        return isAppLocked || (pinSecurityState?.autoLockEnabled ?? false)
    }

    @Published var sessionExpiredNotice: String?
    @Published var sessionKickedNotice: SessionKickedNotice?
    @Published var pendingLoginUsernamePrefill: String?
    @Published var deviceBannedReason: String?
    @Published var forceUpdateNotice: ForceUpdateNotice?

    @Published var publicHandle: String = ""
    @Published var handleUpdatedAt: Date?
    @Published var nextHandleAvailableAt: Date?

    @Published var unreadNotificationsCount: Int = 0
    @Published var unreadMessagesCount: Int = 0
    @Published var lastClockOffsetSecs: Int64?
    @Published var activeDiagnostics: [CoreDiagnosticError] = []

    @Published var savedQuickAccounts: [SavedAccountSlot] = []
    @Published var savedBiometricAccounts: [BiometricAccountEntry] = []

    @Published var isLockedGracePeriod: Bool = false
    @Published var graceExpiresAt: String?
    @Published var sensitiveChangeLockedUntil: String?
    @Published var preferredAppearance: AppAppearanceMode = .system
    @Published var latestCreatedPost: FeedPostRecord?
    @Published var pendingDeepLink: DeepLinkDestination?
    @Published var activeInAppBanner: InAppBannerNotification?

    func showInAppBanner(_ banner: InAppBannerNotification) {
        activeInAppBanner = banner
    }

    func dismissInAppBanner() {
        activeInAppBanner = nil
    }

    func syncAppBadgeCount() {
        let totalUnread = max(0, unreadMessagesCount)
            + max(0, unreadNotificationsCount)
            + max(0, unreadSystemNotificationsCount)
        PushNotificationManager.shared.updateBadgeCount(totalUnread)
    }

    @Published var activeLiveRooms: [LiveRoomRecord] = []
    @Published var activeLiveRoom: LiveRoomRecord?
    @Published var activeLiveIsHost: Bool = false
    @Published var interactionNotifications: [NotificationRecord] = []
    @Published var systemNotifications: [SystemNotificationRecord] = []
    @Published var unreadSystemNotificationsCount: Int = 0
    @Published var showCreatePinKeyBackupSheet: Bool = false
    @Published var showRestorePinKeyBackupSheet: Bool = false
    @Published var hasDismissedE2eeBackupPromptInSession: Bool = false
    @Published var e2eeRestoreRevision: Int = 0
    @Published var activeChatSwitchTarget: ChatConversationTarget?
    @Published var pendingNotificationOpenedPost: FeedPostRecord?
    @Published var pendingNotificationHighlightCommentId: String?

    func openPostFromNotification(postId: String, commentId: String?) {
        let cleanPostId = postId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanPostId.isEmpty else { return }
        let cleanCommentId = commentId?.trimmingCharacters(in: .whitespacesAndNewlines)
        Task { @MainActor [weak self] in
            guard let self, let resolved = await self.resolvePostForNotification(postId: cleanPostId) else {
                return
            }
            self.pendingNotificationHighlightCommentId = (cleanCommentId?.isEmpty == false) ? cleanCommentId : nil
            self.pendingNotificationOpenedPost = resolved
        }
    }

    func resolvePostForNotification(postId: String) async -> FeedPostRecord? {
        guard let engine else { return nil }
        if let cached = try? engine.getCachedFeedPosts(bucket: "FEED"),
           let match = cached.first(where: { $0.id.caseInsensitiveCompare(postId) == .orderedSame }) {
            return match
        }
        if let cachedClips = try? engine.getCachedFeedPosts(bucket: "CLIPS"),
           let match = cachedClips.first(where: { $0.id.caseInsensitiveCompare(postId) == .orderedSame }) {
            return match
        }
        if let fetched = try? await engine.fetchFeedPosts(),
           let match = fetched.first(where: { $0.id.caseInsensitiveCompare(postId) == .orderedSame }) {
            return match
        }
        return nil
    }

    var hasAcceptedCurrentTerms: Bool {
        UserDefaults.standard.string(forKey: Self.acceptedTermsDefaultsKey) == Self.currentTermsVersion
    }

    var isWithinPostLoginGraceWindow: Bool {
        guard let lastAuth = lastAuthenticatedAt else { return false }
        return Date().timeIntervalSince(lastAuth) < Self.postLoginGraceWindowSeconds
    }

    var isWsConnected: Bool {
        guard !isNetworkOffline else { return false }
        if case .connected = wsState {
            return true
        }
        return engine?.isRealtimeWsConnected() == true
    }

    /// Real-time connection badge state reflecting actual NWPathMonitor & Rust Core WebSocket state.
    var connectionBadgeStatus: ConnectionBadgeStatus {
        if isNetworkOffline {
            return .disconnected("Mất mạng")
        }
        switch wsState {
        case .connected:
            return .connected("Online")
        case .connecting:
            return .connecting("Đang nối")
        case .reconnecting:
            return .reconnecting("Thử lại")
        case .disconnected:
            if engine?.isRealtimeWsConnected() == true {
                return .connected("Online")
            }
            return .disconnected("Offline")
        }
    }

    private init(keychain: KeychainStore = .shared) {
        self.keychain = keychain
        let storedUrl = UserDefaults.standard.string(forKey: Self.apiUrlDefaultsKey)
        self.apiBaseUrl = Self.normalizeServerUrlOrDefault(storedUrl)
        let storedAppearance = UserDefaults.standard.string(forKey: Self.appearanceDefaultsKey) ?? ""
        self.preferredAppearance = AppAppearanceMode(rawValue: storedAppearance) ?? .system
        self.eventBridge = CoreEventBridge()
        self.eventBridge.setHandler { [weak self] event in
            self?.handleCoreEvent(event)
        }
        self.savedQuickAccounts = keychain.loadSavedAccountSlots()
        self.savedBiometricAccounts = keychain.loadBiometricAccounts()
        initializeEngine()
        startNetworkMonitoring()
    }

    func shutdown() {
        autoReconnectTask?.cancel()
        autoReconnectTask = nil
        fullSyncTask?.cancel()
        fullSyncTask = nil
        if hasStartedNetworkMonitor {
            networkMonitor.cancel()
            hasStartedNetworkMonitor = false
        }
        if let engine, let listenerId {
            engine.unregisterEventListener(listenerId: listenerId)
            self.listenerId = nil
        }
        engine?.disconnectRealtimeWs()
    }

    // MARK: - Network Reachability (NWPathMonitor -> notifyNetworkChanged)

    func startNetworkMonitoring() {
        guard !hasStartedNetworkMonitor else { return }
        hasStartedNetworkMonitor = true

        networkMonitor.pathUpdateHandler = { [weak self] path in
            let satisfied = path.status == .satisfied
            let signature = [
                path.usesInterfaceType(.wifi) ? "wifi" : "",
                path.usesInterfaceType(.cellular) ? "cell" : "",
                path.usesInterfaceType(.wiredEthernet) ? "eth" : "",
                path.isExpensive ? "exp" : "std",
            ].filter { !$0.isEmpty }.joined(separator: ":")

            Task { @MainActor [weak self] in
                guard let self else { return }
                let wasOffline = self.isNetworkOffline
                self.isNetworkOffline = !satisfied

                guard satisfied else {
                    self.autoReconnectTask?.cancel()
                    self.lastNetworkSignature = nil
                    self.wasPreviouslyDisconnected = true
                    self.wsState = .disconnected(endpoint: "/api/v1/ws/chat", reason: "Mất kết nối mạng")
                    return
                }

                let switched = (self.lastNetworkSignature != nil && self.lastNetworkSignature != signature)
                self.lastNetworkSignature = signature

                guard self.stage == .main, let engine = self.engine else { return }
                if switched || wasOffline {
                    self.autoReconnectAttempt = 0
                    self.reconnectRealtimeNow(triggerFullSync: true)
                } else if !engine.isRealtimeWsConnected() {
                    engine.connectRealtimeWs()
                    self.wsState = engine.getWsConnectionState()
                }
            }
        }
        networkMonitor.start(queue: networkMonitorQueue)
    }

    func ensureRealtimeConnected() {
        guard stage == .main, !isNetworkOffline, let engine else { return }
        if !engine.isRealtimeWsConnected() {
            engine.connectRealtimeWs()
        }
        self.wsState = engine.getWsConnectionState()
    }

    /// Forces immediate WebSocket reconnection (syncing clock if needed, tearing down stale sockets
    /// via `notifyNetworkChanged()`, and optionally syncing messages/notifications/feed/friends).
    func reconnectRealtimeNow(triggerFullSync: Bool = false) {
        guard stage == .main, !isNetworkOffline, let engine else { return }
        autoReconnectTask?.cancel()
        wsState = .connecting(endpoint: "/api/v1/ws/chat")

        Task { @MainActor [weak self] in
            guard let self, self.stage == .main, !self.isNetworkOffline else { return }
            if self.lastClockOffsetSecs == nil {
                if let offset = try? await engine.syncServerClock() {
                    self.lastClockOffsetSecs = offset
                }
            }
            engine.notifyNetworkChanged()
            engine.connectRealtimeWs()
            self.wsState = engine.getWsConnectionState()

            if triggerFullSync {
                self.triggerFullRealtimeSync(force: true)
            }
        }
    }

    private func scheduleAutoReconnect(reason: String) {
        guard stage == .main, !isNetworkOffline, engine != nil else { return }
        autoReconnectTask?.cancel()

        let attempt = autoReconnectAttempt
        autoReconnectAttempt = min(attempt + 1, 5)
        let delaySeconds: UInt64 = [2, 4, 7, 12, 18, 25][min(attempt, 5)]

        autoReconnectTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: delaySeconds * 1_000_000_000)
            guard !Task.isCancelled, let self else { return }
            guard self.stage == .main, !self.isNetworkOffline, let engine = self.engine else { return }
            if engine.isRealtimeWsConnected() {
                self.wsState = engine.getWsConnectionState()
                self.autoReconnectAttempt = 0
                return
            }

            let lowerReason = reason.lowercased()
            if lowerReason.contains("timestamp") || lowerReason.contains("clock") {
                _ = try? await syncServerClockCoalesced()
            } else if lowerReason.contains("401") || lowerReason.contains("token") || lowerReason.contains("expired") {
                try? await refreshSessionTokenCoalesced()
            }

            engine.notifyNetworkChanged()
            engine.connectRealtimeWs()
            self.wsState = engine.getWsConnectionState()
        }
    }

    /// Synchronizes Profile, Friends/DM metadata, Chat Groups, Notifications, Archived Conversations, and Feed
    /// immediately after login, session restore, foreground resume, or WebSocket recovery.
    func triggerFullRealtimeSync(force: Bool = false, includeFeedWarmup: Bool = true) {
        guard stage == .main, !isNetworkOffline, let engine else { return }
        if !force && Date().timeIntervalSince(lastFullSyncAt) < 4.0 {
            return
        }
        lastFullSyncAt = Date()
        fullSyncTask?.cancel()

        fullSyncTask = Task { @MainActor [weak self] in
            guard let self else { return }
            defer {
                if let activeEngine = self.engine {
                    self.wsState = activeEngine.getWsConnectionState()
                }
            }

            if let offset = try? await engine.syncServerClock() {
                self.lastClockOffsetSecs = offset
            }

            // Ensure realtime socket is live right after clock sync
            if !engine.isRealtimeWsConnected() {
                engine.connectRealtimeWs()
            }

            // 1. Profile
            await self.refreshProfile()
            guard !Task.isCancelled, self.stage == .main else { return }

            // 2. Notifications & unread badges
            do {
                let notifSnapshot = try await engine.fetchNotifications()
                self.interactionNotifications = notifSnapshot.notifications
                self.unreadNotificationsCount = max(0, Int(notifSnapshot.unreadNotificationsCount))
                self.unreadMessagesCount = max(0, Int(notifSnapshot.unreadMessagesCount))
                self.lastSyncErrorMessage = nil
            } catch {
                self.lastSyncErrorMessage = Self.formatCoreError(error)
            }
            guard !Task.isCancelled, self.stage == .main else { return }

            // 3. Friends & Direct Conversation metadata (offload SQLite writes off MainActor)
            let friends = await engine.getFriendsByArea(areaFilter: nil)
            await Task.detached(priority: .utility) {
                for f in friends {
                    try? engine.cacheConversationMetadata(
                        conversationType: "DIRECT",
                        targetId: f.userId,
                        title: f.displayName.isEmpty ? f.username : f.displayName,
                        subtitle: "@\(f.username)",
                        avatarUrl: f.avatarUrl,
                        lastMessagePreview: nil
                    )
                }
            }.value
            guard !Task.isCancelled, self.stage == .main else { return }

            // 4. Groups (chat & community)
            if let groups = try? await engine.fetchMyGroups() {
                await Task.detached(priority: .utility) {
                    for g in groups where g.groupType.uppercased() == "CHAT" {
                        try? engine.cacheConversationMetadata(
                            conversationType: "GROUP",
                            targetId: g.id,
                            title: g.name,
                            subtitle: "Nhóm · \(g.membersCount) thành viên",
                            avatarUrl: g.avatarUrl,
                            lastMessagePreview: g.lastMessagePreview
                        )
                    }
                }.value
            }
            guard !Task.isCancelled, self.stage == .main else { return }

            // 5. Archived conversations, System Notifications, Live Rooms & optional Feed warm-up
            _ = try? await engine.syncArchivedConversations()
            if let sysFeed = try? await engine.fetchSystemNotifications() {
                self.systemNotifications = sysFeed.notifications
                self.unreadSystemNotificationsCount = max(0, Int(sysFeed.unreadCount))
            }
            self.syncAppBadgeCount()
            if let rooms = try? await engine.fetchActiveLiveRooms() {
                self.activeLiveRooms = rooms.filter { $0.isActive }
            }
            if includeFeedWarmup && (force || Date().timeIntervalSince(self.lastFeedWarmupAt) >= Self.staleSyncThresholdSeconds) {
                self.lastFeedWarmupAt = Date()
                _ = try? await engine.fetchFeedPosts()
            }

            evaluatePostAuthE2eeBackupPrompts()

            if !engine.isRealtimeWsConnected() && !self.isNetworkOffline {
                engine.connectRealtimeWs()
            }
        }
    }

    // MARK: - Initialization (Off-MainActor Cold Launch)

    private struct EngineInitSnapshot: @unchecked Sendable {
        let engine: SoulLinkEngine
        let listenerId: UInt64
        let targetUrl: String
        let status: CoreStatusDto
        let wsState: WsConnectionState
        let pinState: PinSecurityStateRecord
        let diagnostics: [CoreDiagnosticError]
        let sensitiveLock: String?
        let profileSnapshot: UserProfileRecord?
        let cachedNotifications: [NotificationRecord]
    }

    func initializeEngine() {
        guard !isInitializingEngine else { return }
        isInitializingEngine = true
        self.initError = nil
        self.stage = .loading

        let existingEngine = self.engine
        let existingListenerId = self.listenerId
        self.listenerId = nil

        let targetUrl = Self.normalizeServerUrlOrDefault(self.apiBaseUrl)
        let vendorId = UIDevice.current.identifierForVendor?.uuidString
        let deviceModel = UIDevice.current.model
        let versionName = Self.resolvedAppVersionName()
        let versionCode = Self.resolvedAppVersionCode()
        let bridge = self.eventBridge
        let kc = self.keychain

        Task.detached(priority: .userInitiated) { [weak self] in
            if let existingEngine, let existingListenerId {
                existingEngine.unregisterEventListener(listenerId: existingListenerId)
            }

            do {
                let appSupport = try FileManager.default.url(
                    for: .applicationSupportDirectory,
                    in: .userDomainMask,
                    appropriateFor: nil,
                    create: true
                )
                let dataDir = appSupport.appendingPathComponent("SoulLinkCore", isDirectory: true)
                try FileManager.default.createDirectory(at: dataDir, withIntermediateDirectories: true)

                let created = try SoulLinkEngine(dataDir: dataDir.path, apiBaseUrl: targetUrl)

                let fixedFingerprint = kc.loadOrCreateDeviceFingerprint(vendorIdentifier: vendorId)
                created.setDeviceFingerprint(fingerprint: fixedFingerprint)
                created.setDeviceModel(deviceModel: deviceModel)
                created.setAppVersion(versionCode: versionCode, versionName: versionName)

                let registeredId = created.registerEventListener(listener: bridge)
                let status = created.getCoreStatus()
                let wsState = created.getWsConnectionState()
                let pinState = created.getPinSecurityState()
                let diagnostics = created.getActiveDiagnosticErrors()
                let sensitiveLock = created.getSensitiveChangeLockedUntil()
                let profileSnapshot: UserProfileRecord? = status.stage.uppercased() == "MAIN"
                    ? created.getProfileSnapshot()
                    : nil
                let cachedNotifications: [NotificationRecord] = status.stage.uppercased() == "MAIN"
                    ? ((try? created.getCachedNotifications()) ?? [])
                    : []

                let snapshot = EngineInitSnapshot(
                    engine: created,
                    listenerId: registeredId,
                    targetUrl: targetUrl,
                    status: status,
                    wsState: wsState,
                    pinState: pinState,
                    diagnostics: diagnostics,
                    sensitiveLock: sensitiveLock,
                    profileSnapshot: profileSnapshot,
                    cachedNotifications: cachedNotifications
                )

                await MainActor.run { [weak self] in
                    guard let self else { return }
                    self.isInitializingEngine = false
                    self.applyInitializedEngine(snapshot)
                }
            } catch {
                await MainActor.run { [weak self] in
                    guard let self else { return }
                    let formatted = EngineManager.formatCoreError(error)
                    self.isInitializingEngine = false
                    self.engine = nil
                    self.coreStatus = nil
                    self.initError = formatted
                    self.stage = .error(formatted)
                }
            }
        }
    }

    private func applyInitializedEngine(_ snapshot: EngineInitSnapshot) {
        self.engine = snapshot.engine
        self.listenerId = snapshot.listenerId
        self.initError = nil
        self.forceUpdateNotice = nil
        self.apiBaseUrl = snapshot.targetUrl

        self.coreStatus = snapshot.status
        self.wsState = snapshot.wsState
        self.pinSecurityState = snapshot.pinState
        self.activeDiagnostics = snapshot.diagnostics
        self.sensitiveChangeLockedUntil = snapshot.sensitiveLock
        self.savedQuickAccounts = keychain.loadSavedAccountSlots()
        self.savedBiometricAccounts = keychain.loadBiometricAccounts()

        switch snapshot.status.stage.uppercased() {
        case "MAIN":
            self.stage = .main
            if currentProfile == nil {
                self.currentProfile = snapshot.profileSnapshot ?? snapshot.engine.getProfileSnapshot()
            }
            if interactionNotifications.isEmpty && !snapshot.cachedNotifications.isEmpty {
                self.interactionNotifications = snapshot.cachedNotifications
            }
            if publicHandle.isEmpty, let uname = currentProfile?.username, !uname.isEmpty {
                self.publicHandle = uname
            }
        case "GATE":
            self.stage = .gate
        default:
            self.stage = .auth
        }

        evaluateColdStartPinLock()

        if stage == .main {
            snapshot.engine.connectRealtimeWs()
        }

        Task {
            await performBackgroundStartupSync()
        }
    }

    func refreshLocalCoreState() {
        guard let engine else {
            if let initError {
                stage = .error(initError)
            }
            return
        }

        let status = engine.getCoreStatus()
        self.coreStatus = status
        self.wsState = engine.getWsConnectionState()
        self.pinSecurityState = engine.getPinSecurityState()
        self.activeDiagnostics = engine.getActiveDiagnosticErrors()
        self.sensitiveChangeLockedUntil = engine.getSensitiveChangeLockedUntil()
        self.savedQuickAccounts = keychain.loadSavedAccountSlots()
        self.savedBiometricAccounts = keychain.loadBiometricAccounts()

        switch status.stage.uppercased() {
        case "MAIN":
            self.stage = .main
            if currentProfile == nil {
                self.currentProfile = engine.getProfileSnapshot()
            }
            if publicHandle.isEmpty, let uname = currentProfile?.username, !uname.isEmpty {
                self.publicHandle = uname
            }
        case "GATE":
            self.stage = .gate
        default:
            self.stage = .auth
        }
    }

    private func evaluateColdStartPinLock() {
        guard let engine, stage == .main else {
            isAppLocked = false
            return
        }
        let sec = engine.getPinSecurityState()
        self.pinSecurityState = sec
        guard sec.pinEnabled && sec.hasPin else {
            isAppLocked = false
            return
        }
        let shouldLock = (try? engine.shouldLockOnForeground(nowMs: Self.currentEpochMs())) ?? sec.isLocked
        if shouldLock || sec.isLocked {
            isAppLocked = true
            biometricPromptEpoch += 1
            _ = try? engine.markAppLocked()
        } else {
            isAppLocked = false
            _ = try? engine.markAppUnlocked()
        }
    }

    private func performBackgroundStartupSync() async {
        guard let engine else { return }
        if let offset = try? await engine.syncServerClock() {
            self.lastClockOffsetSecs = offset
        }

        // Restore session from iOS Keychain if Rust Core is on AUTH stage with a saved refresh token
        if stage == .auth,
           let savedRefresh = keychain.loadRefreshToken()?.trimmingCharacters(in: .whitespacesAndNewlines),
           !savedRefresh.isEmpty {
            if let restored = try? await engine.loginWithSavedRefreshToken(refreshToken: savedRefresh) {
                let matchedSlot = savedQuickAccounts.first {
                    $0.userId.caseInsensitiveCompare(restored.userId) == .orderedSame ||
                        $0.username.caseInsensitiveCompare(restored.username) == .orderedSame
                }
                completeAuthentication(
                    session: restored,
                    loginUsername: matchedSlot?.loginUsername,
                    existingAvatarUrl: matchedSlot?.avatarUrl,
                    existingVerified: matchedSlot?.isVerifiedRealUser ?? false
                )
                return
            }
        }

        if let banReason = try? await engine.checkDeviceBanStatus(), !banReason.isEmpty {
            self.deviceBannedReason = banReason
            logout(notice: nil)
            return
        }

        if stage == .main {
            engine.notifyNetworkChanged()
            engine.connectRealtimeWs()
            self.wsState = engine.getWsConnectionState()
            triggerFullRealtimeSync(force: true)
            CoupleViewModel.persistSnapshotToAppGroup(engine.getCoupleWidgetSnapshot())
            PushNotificationManager.shared.syncPushTokensToServerIfNeeded()
            LocationTrackerService.shared.restoreTrackingIfAuthorized()
        }
    }

    // MARK: - ScenePhase Lifecycle (PIN Auto-Lock & WS)

    func handleScenePhaseChange(_ phase: ScenePhase) {
        guard let engine else { return }

        switch phase {
        case .background:
            wasBackgrounded = true
            if lastBackgroundedAt == nil {
                lastBackgroundedAt = Date()
            }
            autoReconnectTask?.cancel()
            guard stage == .main else { return }
            let sec = engine.getPinSecurityState()
            self.pinSecurityState = sec
            if isAppLocked {
                _ = try? engine.markAppLocked()
            } else if sec.pinEnabled && sec.hasPin && sec.autoLockEnabled {
                if sec.timeoutMode == .immediate {
                    isAppLocked = true
                    _ = try? engine.markAppLocked()
                } else {
                    _ = try? engine.recordUnlockedBackgroundTimestamp(nowMs: Self.currentEpochMs())
                }
            }

        case .active:
            let sec = engine.getPinSecurityState()
            self.pinSecurityState = sec
            guard stage == .main else {
                wasBackgrounded = false
                lastBackgroundedAt = nil
                return
            }
            if wasBackgrounded {
                wasBackgrounded = false
                let elapsed = lastBackgroundedAt.map { Date().timeIntervalSince($0) } ?? 0
                lastBackgroundedAt = nil
                let isStale = elapsed >= Self.staleSyncThresholdSeconds
                let shouldLock = (try? engine.shouldLockOnForeground(nowMs: Self.currentEpochMs())) ?? false
                if shouldLock {
                    isAppLocked = true
                    biometricPromptEpoch += 1
                    _ = try? engine.markAppLocked()
                } else if isAppLocked {
                    biometricPromptEpoch += 1
                } else {
                    _ = try? engine.markAppUnlocked()
                }
                // Preserve UI state & scroll position: reconnect socket only if dropped,
                // and run a quiet background catch-up only when data is stale.
                if !engine.isRealtimeWsConnected() && !isNetworkOffline {
                    reconnectRealtimeNow(triggerFullSync: isStale)
                } else if isStale && Date().timeIntervalSince(lastFullSyncAt) >= Self.staleSyncThresholdSeconds {
                    triggerFullRealtimeSync(force: false, includeFeedWarmup: false)
                }
            } else {
                ensureRealtimeConnected()
            }

        case .inactive:
            break

        @unknown default:
            break
        }
    }

    // MARK: - CoreEvent Handling (with Post-Login Immunity Window)

    private func handleCoreEvent(_ event: CoreEvent) {
        switch event {
        case .wsConnectionChanged(let state):
            self.wsState = state
            switch state {
            case .connected:
                autoReconnectTask?.cancel()
                autoReconnectAttempt = 0
                lastSyncErrorMessage = nil
                clearDiagnosticError(.webSocket)
                if wasPreviouslyDisconnected {
                    wasPreviouslyDisconnected = false
                    triggerFullRealtimeSync(force: false)
                }
            case .disconnected(_, let reason):
                wasPreviouslyDisconnected = true
                if !reason.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    lastSyncErrorMessage = reason
                }
                scheduleAutoReconnect(reason: reason)
            case .reconnecting(_, _, _, let reason):
                wasPreviouslyDisconnected = true
                if !reason.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    lastSyncErrorMessage = reason
                }
            case .connecting:
                break
            }

        case .directMessageReceived(let peerId, let message, _, let unreadCount):
            self.unreadMessagesCount = max(0, Int(unreadCount))
            self.syncAppBadgeCount()
            let myId = self.currentProfile?.id ?? ""
            let isMine = message.isMine || (!myId.isEmpty && message.senderId.lowercased() == myId.lowercased())
            if !isMine && message.messageType.uppercased() != "CALL_LOG" {
                let effectivePeerId = peerId.isEmpty ? message.senderId : peerId
                let isViewingSamePeer = PushNotificationManager.shared.activeDirectPeerId?.lowercased() == effectivePeerId.lowercased()
                let title = message.senderName.isEmpty ? "Tin nhắn mới" : message.senderName
                let body = message.content.isEmpty ? "Đã gửi cho bạn một tin nhắn mới" : message.content
                if UIApplication.shared.applicationState == .active {
                    if !isViewingSamePeer {
                        self.showInAppBanner(
                            InAppBannerNotification(
                                id: "msg_\(message.id)",
                                title: title,
                                body: body,
                                category: .message,
                                directPeerId: effectivePeerId,
                                targetTab: .meyc
                            )
                        )
                    }
                } else {
                    PushNotificationManager.shared.scheduleLocalNotification(
                        identifier: "msg_\(message.id)",
                        title: title,
                        body: body,
                        categoryIdentifier: PushNotificationManager.CategoryID.message,
                        userInfo: ["peer_id": effectivePeerId, "sender_id": message.senderId],
                        badgeCount: self.unreadMessagesCount + self.unreadNotificationsCount + self.unreadSystemNotificationsCount
                    )
                }
            }

        case .notificationReceived(let notif, let unreadCount):
            self.interactionNotifications.removeAll { $0.id == notif.id }
            self.interactionNotifications.insert(notif, at: 0)
            self.unreadNotificationsCount = max(0, Int(unreadCount))
            self.syncAppBadgeCount()
            if !notif.isRead {
                let upperType = notif.notificationType.uppercased()
                let category: InAppBannerCategory = (upperType == "COUPLE_REQUEST") ? .couple : .interaction
                let actorName = notif.actorDisplayName.isEmpty ? "Meyin" : notif.actorDisplayName
                let title: String = {
                    switch upperType {
                    case "POST_LIKE", "POST_REACTION": return "\(actorName) đã thả cảm xúc bài viết"
                    case "POST_COMMENT": return "\(actorName) đã bình luận"
                    case "COMMENT_REPLY": return "\(actorName) đã trả lời bình luận"
                    case "MENTION", "POST_MENTION": return "\(actorName) đã nhắc đến bạn"
                    case "FRIEND_REQUEST": return "Lời mời kết bạn mới"
                    case "COUPLE_REQUEST": return "Lời mời ghép đôi"
                    default: return "Thông báo mới"
                    }
                }()
                let isPostInteraction: Bool = [
                    "POST_LIKE",
                    "POST_REACTION",
                    "POST_COMMENT",
                    "COMMENT_REPLY",
                    "MENTION",
                    "POST_MENTION",
                ].contains(upperType)
                let body = notif.previewText.isEmpty ? "Nhấn để xem chi tiết" : notif.previewText
                if UIApplication.shared.applicationState == .active {
                    self.showInAppBanner(
                        InAppBannerNotification(
                            id: "notif_\(notif.id)",
                            title: title,
                            body: body,
                            category: category,
                            avatarUrl: notif.actorAvatarUrl,
                            openCouple: upperType == "COUPLE_REQUEST",
                            openNotifications: upperType != "COUPLE_REQUEST" && !isPostInteraction,
                            targetTab: isPostInteraction ? .feed : nil,
                            postId: isPostInteraction ? notif.postId : nil,
                            commentId: isPostInteraction ? notif.commentId : nil
                        )
                    )
                } else {
                    PushNotificationManager.shared.scheduleLocalNotification(
                        identifier: "notif_\(notif.id)",
                        title: title,
                        body: body,
                        categoryIdentifier: PushNotificationManager.CategoryID.interaction,
                        userInfo: ["notification_type": upperType],
                        badgeCount: self.unreadMessagesCount + self.unreadNotificationsCount + self.unreadSystemNotificationsCount
                    )
                }
            }

        case .systemNotificationReceived(let sysNotif):
            self.systemNotifications.removeAll { $0.id == sysNotif.id }
            self.systemNotifications.insert(sysNotif, at: 0)
            if !sysNotif.isRead {
                self.unreadSystemNotificationsCount += 1
                self.syncAppBadgeCount()
                let title = sysNotif.title.isEmpty ? "Cảnh báo bảo mật Meyin" : sysNotif.title
                let body = sysNotif.body.isEmpty ? "Có cập nhật bảo mật hoặc thông báo hệ thống mới." : sysNotif.body
                if UIApplication.shared.applicationState == .active {
                    self.showInAppBanner(
                        InAppBannerNotification(
                            id: "sys_\(sysNotif.id)",
                            title: title,
                            body: body,
                            category: .security,
                            openNotifications: true
                        )
                    )
                } else {
                    PushNotificationManager.shared.scheduleLocalNotification(
                        identifier: "sys_\(sysNotif.id)",
                        title: title,
                        body: body,
                        categoryIdentifier: PushNotificationManager.CategoryID.security,
                        badgeCount: self.unreadMessagesCount + self.unreadNotificationsCount + self.unreadSystemNotificationsCount
                    )
                }
            }

        case .liveRoomStarted(let room):
            if room.isActive {
                self.activeLiveRooms.removeAll { $0.id == room.id }
                self.activeLiveRooms.insert(room, at: 0)
            }

        case .liveRoomUpdated(let roomId, let viewerCount, let likeCount, let isActive):
            self.activeLiveRooms = self.activeLiveRooms.compactMap { existing in
                guard existing.id == roomId else { return existing }
                guard isActive else { return nil }
                return LiveRoomRecord(
                    id: existing.id,
                    hostUserId: existing.hostUserId,
                    hostUsername: existing.hostUsername,
                    hostDisplayName: existing.hostDisplayName,
                    hostAvatarUrl: existing.hostAvatarUrl,
                    hostIsVerifiedRealUser: existing.hostIsVerifiedRealUser,
                    title: existing.title,
                    viewerCount: viewerCount,
                    likeCount: likeCount,
                    startedAt: existing.startedAt,
                    isActive: isActive
                )
            }
            if let current = self.activeLiveRoom, current.id == roomId {
                self.activeLiveRoom = LiveRoomRecord(
                    id: current.id,
                    hostUserId: current.hostUserId,
                    hostUsername: current.hostUsername,
                    hostDisplayName: current.hostDisplayName,
                    hostAvatarUrl: current.hostAvatarUrl,
                    hostIsVerifiedRealUser: current.hostIsVerifiedRealUser,
                    title: current.title,
                    viewerCount: viewerCount,
                    likeCount: likeCount,
                    startedAt: current.startedAt,
                    isActive: isActive
                )
            }

        case .liveRoomEnded(let roomId, _):
            self.activeLiveRooms.removeAll { $0.id == roomId }
            // Giữ lại activeLiveRoom để LiveStreamView kịp hiển thị thông báo kết thúc trước khi người dùng đóng.

        case .diagnosticErrorRaised(let error):
            activeDiagnostics.removeAll { $0.scope == error.scope }
            activeDiagnostics.append(error)
            if error.scope == .webSocket {
                lastSyncErrorMessage = "[\(error.errorCode)] \(error.rawDetail)"
            }

        case .diagnosticErrorCleared(let scope):
            activeDiagnostics.removeAll { $0.scope == scope }

        case .sessionExpired(let reason):
            guard !isWithinPostLoginGraceWindow else {
                return
            }
            guard stage == .main, !sessionExpiryHandled else {
                return
            }
            sessionExpiryHandled = true
            let notice = reason.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                ? "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại."
                : reason
            logout(notice: notice)

        case .sessionKickedNewDevice(let reason, let newDeviceModel, let kickedAt):
            guard !isWithinPostLoginGraceWindow else {
                return
            }
            guard stage == .main && !sessionKickedHandled else {
                return
            }
            sessionKickedHandled = true
            sessionExpiryHandled = true
            let noticeObj = Self.buildSessionKickedNotice(
                reason: reason,
                newDeviceModel: newDeviceModel,
                kickedAtIso: kickedAt
            )
            self.sessionKickedNotice = noticeObj
            logout(notice: noticeObj.formattedMessage)

        case .appVersionOutdated(let minCode, let latestCode, let updateUrl, let message):
            // iOS dùng ngưỡng phiên bản độc lập với Android; không tự động khóa màn hình nếu phiên bản đã hợp lệ
            let currentCode = Self.resolvedAppVersionCode()
            if minCode <= currentCode {
                self.forceUpdateNotice = nil
                return
            }
            print("[Meyin iOS] Cảnh báo phiên bản (không khóa màn hình): current=\(currentCode), min=\(minCode), latest=\(latestCode), url=\(updateUrl), msg=\(message)")

        case .deviceBanned(let reason):
            self.deviceBannedReason = reason
            logout(notice: nil)

        case .coupleDashboardUpdated:
            CoupleViewModel.persistSnapshotToAppGroup(engine?.getCoupleWidgetSnapshot())

        default:
            break
        }
    }

    // MARK: - Deep Links & Push Notification Routing

    func handleIncomingDeepLink(_ url: URL) {
        let scheme = (url.scheme ?? "").lowercased()
        let parts: [String]
        if scheme == "doffzuck" || scheme == "soullink" || scheme == "meyin" {
            let host = (url.host ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let pathSegs = url.pathComponents.filter { $0 != "/" && !$0.isEmpty }
            parts = (host.isEmpty ? [] : [host]) + pathSegs
        } else if scheme == "https" || scheme == "http" {
            parts = url.pathComponents.filter { $0 != "/" && !$0.isEmpty }
        } else {
            return
        }

        let queryItems = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        let queryCode = queryItems.first(where: {
            ["code", "invite", "id", "user_id", "group_id"].contains($0.name.lowercased())
        })?.value?.trimmingCharacters(in: .whitespacesAndNewlines)

        guard let route = parts.first?.lowercased() else { return }
        let arg = parts.dropFirst().first?.trimmingCharacters(in: .whitespacesAndNewlines) ?? queryCode

        switch route {
        case "profile", "user", "u":
            if let uid = arg, !uid.isEmpty {
                pendingDeepLink = .profile(userId: uid)
            }
        case "group", "groups":
            if let gid = arg, !gid.isEmpty {
                pendingDeepLink = .group(groupIdOrCode: gid)
            }
        case "couple":
            pendingDeepLink = .couple(codeOrId: (arg?.isEmpty == false ? arg : nil))
        default:
            break
        }
    }

    func handlePushNotificationTap(userInfo: [AnyHashable: Any]) {
        if let rawUrl = (userInfo["deep_link"] as? String) ?? (userInfo["url"] as? String),
           let parsedUrl = URL(string: rawUrl) {
            handleIncomingDeepLink(parsedUrl)
            return
        }
        if let profileId = (userInfo["profile_id"] as? String) ?? (userInfo["user_id"] as? String),
           !profileId.isEmpty {
            pendingDeepLink = .profile(userId: profileId)
        } else if let groupId = userInfo["group_id"] as? String, !groupId.isEmpty {
            pendingDeepLink = .group(groupIdOrCode: groupId)
        } else if let coupleCode = userInfo["couple_code"] as? String {
            pendingDeepLink = .couple(codeOrId: coupleCode.isEmpty ? nil : coupleCode)
        }
    }

    func consumePendingDeepLink() -> DeepLinkDestination? {
        defer { pendingDeepLink = nil }
        return pendingDeepLink
    }

    // MARK: - Server URL & Clock Sync

    func updateApiBaseUrl(_ rawUrl: String) throws {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let cleaned = Self.normalizeServerUrlOrDefault(rawUrl)
        try engine.setApiBaseUrl(url: cleaned)
        UserDefaults.standard.set(cleaned, forKey: Self.apiUrlDefaultsKey)
        self.apiBaseUrl = cleaned
        refreshLocalCoreState()
    }

    func syncServerClock() async throws -> Int64 {
        let offset = try await syncServerClockCoalesced()
        refreshLocalCoreState()
        return offset
    }

    func syncServerClockCoalesced() async throws -> Int64 {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        if let existing = inFlightClockSyncTask {
            return try await existing.value
        }
        let task = Task<Int64, Error> {
            try await engine.syncServerClock()
        }
        inFlightClockSyncTask = task
        defer { inFlightClockSyncTask = nil }
        let offset = try await task.value
        self.lastClockOffsetSecs = offset
        return offset
    }

    func refreshSessionTokenCoalesced() async throws {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        if let existing = inFlightRefreshTask {
            try await existing.value
            return
        }
        let task = Task<Void, Error> {
            let newAccessToken = try await engine.refreshSessionToken()
            try Task.checkCancellation()
            let newRefreshToken = engine.getCurrentRefreshToken() ?? ""
            await MainActor.run { [weak self] in
                guard let self else { return }
                let cleanAccess = newAccessToken.trimmingCharacters(in: .whitespacesAndNewlines)
                let cleanRefresh = newRefreshToken.trimmingCharacters(in: .whitespacesAndNewlines)
                self.keychain.saveSessionTokens(
                    accessToken: cleanAccess.isEmpty ? nil : cleanAccess,
                    refreshToken: cleanRefresh.isEmpty ? nil : cleanRefresh
                )
                if let profile = self.currentProfile {
                    let existingSlot = self.savedQuickAccounts.first(where: {
                        (!profile.id.isEmpty && $0.userId.caseInsensitiveCompare(profile.id) == .orderedSame) ||
                            $0.username.caseInsensitiveCompare(profile.username) == .orderedSame
                    })
                    let updated = SavedAccountSlot(
                        userId: profile.id,
                        username: self.publicHandle.isEmpty ? profile.username : self.publicHandle,
                        loginUsername: existingSlot?.loginUsername,
                        displayName: profile.displayName.isEmpty ? (existingSlot?.displayName ?? profile.username) : profile.displayName,
                        avatarUrl: profile.avatarUrl ?? existingSlot?.avatarUrl,
                        isVerifiedRealUser: profile.isVerifiedRealUser,
                        accessToken: cleanAccess.isEmpty ? (existingSlot?.accessToken ?? "") : cleanAccess,
                        refreshToken: cleanRefresh.isEmpty ? (existingSlot?.refreshToken ?? "") : cleanRefresh,
                        updatedAtMs: existingSlot?.updatedAtMs ?? Self.currentEpochMs()
                    )
                    self.savedQuickAccounts = self.keychain.upsertSavedAccountSlot(updated)
                }
            }
        }
        inFlightRefreshTask = task
        defer { inFlightRefreshTask = nil }
        try await task.value
    }

    // MARK: - Authentication

    func acceptCurrentTerms() {
        UserDefaults.standard.set(Self.currentTermsVersion, forKey: Self.acceptedTermsDefaultsKey)
    }

    func dismissSessionKickedNotice() {
        sessionKickedNotice = nil
    }

    func consumePendingLoginUsernamePrefill() -> String? {
        defer { pendingLoginUsernamePrefill = nil }
        return pendingLoginUsernamePrefill
    }

    func login(username: String, password: String) async throws -> AuthSessionDto {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let cleanUser = Self.normalizeLoginUsername(username)
        guard cleanUser.count >= 3 && cleanUser.count <= 32 else {
            throw SoulLinkError.InvalidInput(
                reason: "Tên đăng nhập phải từ 3 đến 32 ký tự chữ thường không dấu và chữ số (a-z, 0-9)."
            )
        }
#if DEBUG
        let loginDevId = engine.getCoreStatus().deviceId
        print("[Meyin ZeroTrust DEBUG] Login request -> POST /api/v1/auth/login | baseUrl=\(apiBaseUrl) | deviceId=\(loginDevId) | clockOffsetSecs=\(lastClockOffsetSecs?.description ?? "nil")")
#endif
        do {
            let session = try await engine.login(
                username: cleanUser,
                password: password,
                acceptedTermsVersion: Self.currentTermsVersion
            )
            acceptCurrentTerms()
            completeAuthentication(session: session, loginUsername: cleanUser)
            return session
        } catch {
#if DEBUG
            let formatted = Self.formatCoreError(error)
            print("[Meyin ZeroTrust DEBUG] Login failed: \(formatted)")
#endif
            throw error
        }
    }

    func register(username: String, displayName: String, password: String) async throws -> AuthSessionDto {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let cleanUser = Self.normalizeLoginUsername(username)
        guard cleanUser.count >= 3 && cleanUser.count <= 32 else {
            throw SoulLinkError.InvalidInput(
                reason: "Tên đăng nhập phải từ 3 đến 32 ký tự chữ thường không dấu và chữ số (a-z, 0-9)."
            )
        }
        let cleanDisplay = displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        let session = try await engine.register(
            username: cleanUser,
            displayName: cleanDisplay.isEmpty ? cleanUser : cleanDisplay,
            password: password,
            acceptedTermsVersion: Self.currentTermsVersion
        )
        acceptCurrentTerms()
        completeAuthentication(session: session, loginUsername: cleanUser)
        return session
    }

    func quickLogin(account: SavedAccountSlot) async throws -> AuthSessionDto {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        guard !account.refreshToken.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw SoulLinkError.Api(
                code: "ERR_SESSION_EXPIRED",
                detail: "Phiên đăng nhập của @\(account.username) đã hết hạn. Vui lòng nhập lại mật khẩu."
            )
        }
        let session = try await engine.loginWithSavedRefreshToken(refreshToken: account.refreshToken)
        completeAuthentication(
            session: session,
            loginUsername: account.loginUsername,
            existingAvatarUrl: account.avatarUrl,
            existingVerified: account.isVerifiedRealUser
        )
        return session
    }

    /// Switches directly to another saved account slot from `ProfileView`, or falls back to `AuthView`
    /// with a pre-filled login username if the saved refresh token has expired or been revoked.
    func switchToSavedAccount(_ account: SavedAccountSlot) async throws {
        let refresh = account.refreshToken.trimmingCharacters(in: .whitespacesAndNewlines)
        if refresh.isEmpty {
            pendingLoginUsernamePrefill = account.loginUsername
            logout(notice: "Phiên đăng nhập của @\(account.username) đã hết hạn. Vui lòng đăng nhập lại bằng tên đăng nhập và mật khẩu.")
            return
        }
        do {
            _ = try await quickLogin(account: account)
        } catch {
            if Self.isTokenExpiredOrRevokedError(error) {
                invalidateSavedQuickAccountToken(account)
                pendingLoginUsernamePrefill = account.loginUsername
                logout(notice: "Phiên đăng nhập của @\(account.username) đã hết hạn hoặc bị thu hồi. Vui lòng nhập lại mật khẩu.")
                return
            }
            throw error
        }
    }

    /// Logs out cleanly to `AuthView` while keeping all saved account slots so the user can add another account (up to 3).
    func beginAddAnotherAccount() {
        pendingLoginUsernamePrefill = nil
        logout(notice: nil)
    }

    func removeSavedQuickAccount(_ account: SavedAccountSlot) {
        self.savedQuickAccounts = keychain.removeSavedAccountSlot(
            userId: account.userId,
            username: account.username
        )
    }

    func invalidateSavedQuickAccountToken(_ account: SavedAccountSlot) {
        self.savedQuickAccounts = keychain.clearSavedAccountSlotTokens(
            userId: account.userId,
            username: account.username
        )
    }

    func biometricLogin(account: BiometricAccountEntry) async throws -> AuthSessionDto {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let keyUsername = resolveBiometricKeyUsername(for: account.username)
            ?? Self.normalizeBiometricAccountKey(account.username)
        let challenge = try await engine.requestBiometricChallenge()
        let bioLabel = keychain.availableBiometricKind().displayName
        try await keychain.evaluateBiometrics(
            reason: "Xác thực \(bioLabel) để đăng nhập @\(keyUsername)"
        )
        let signatureB64 = try keychain.signBiometricChallenge(
            for: keyUsername,
            challengeB64: challenge.challenge
        )
        let session = try await engine.biometricLogin(
            username: keyUsername,
            challengeId: challenge.challengeId,
            signatureB64: signatureB64
        )
        let matchedSlot = savedQuickAccounts.first {
            $0.userId.caseInsensitiveCompare(session.userId) == .orderedSame ||
                Self.normalizeBiometricAccountKey($0.username) == keyUsername ||
                Self.normalizeBiometricAccountKey($0.loginUsername ?? "") == keyUsername
        }
        completeAuthentication(
            session: session,
            loginUsername: matchedSlot?.loginUsername,
            existingAvatarUrl: account.avatarUrl ?? matchedSlot?.avatarUrl,
            existingVerified: matchedSlot?.isVerifiedRealUser ?? false
        )
        return session
    }

    func enrollBiometricForCurrentUser() async throws -> Bool {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let snapshot = currentProfile ?? engine.getProfileSnapshot()
        let username = Self.normalizeBiometricAccountKey(snapshot.username)
        guard !username.isEmpty else {
            throw SoulLinkError.InvalidInput(reason: "Chưa xác định tài khoản hiện tại.")
        }

        let bioLabel = keychain.availableBiometricKind().displayName
        try await keychain.evaluateBiometrics(
            reason: "Kích hoạt đăng nhập nhanh bằng \(bioLabel) cho @\(username)"
        )

        let spkiB64 = try keychain.generateBiometricKeyPair(for: username)
        let registered = try await engine.registerBiometricKey(
            deviceName: "\(UIDevice.current.name) (\(UIDevice.current.model))",
            publicKeySpki: spkiB64
        )
        if registered {
            let entry = BiometricAccountEntry(
                username: username,
                displayName: snapshot.displayName.isEmpty ? username : snapshot.displayName,
                avatarUrl: snapshot.avatarUrl,
                enrolledAtMs: Self.currentEpochMs()
            )
            self.savedBiometricAccounts = keychain.upsertBiometricAccount(entry)
        } else {
            keychain.deleteBiometricKey(for: username)
        }
        return registered
    }

    func disableBiometricForCurrentUser() async throws {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let username = Self.normalizeBiometricAccountKey((currentProfile ?? engine.getProfileSnapshot()).username)
        _ = try? await engine.deleteBiometricKey()
        if !username.isEmpty {
            self.savedBiometricAccounts = keychain.removeBiometricAccount(username: username)
        }
    }

    func isBiometricEnrolledForCurrentUser() -> Bool {
        guard let rawUsername = (currentProfile ?? engine?.getProfileSnapshot())?.username else {
            return false
        }
        let username = Self.normalizeBiometricAccountKey(rawUsername)
        guard !username.isEmpty else { return false }
        return savedBiometricAccounts.contains {
            Self.normalizeBiometricAccountKey($0.username) == username
        }
    }

    func resolveBiometricKeyUsername(for rawInput: String) -> String? {
        let clean = Self.normalizeBiometricAccountKey(rawInput)
        guard !clean.isEmpty else { return nil }
        if keychain.hasBiometricKey(for: clean) {
            return clean
        }
        if let slot = savedQuickAccounts.first(where: {
            Self.normalizeBiometricAccountKey($0.username) == clean ||
                Self.normalizeBiometricAccountKey($0.loginUsername ?? "") == clean
        }) {
            let handleKey = Self.normalizeBiometricAccountKey(slot.username)
            if !handleKey.isEmpty && keychain.hasBiometricKey(for: handleKey) {
                return handleKey
            }
            if let loginKey = slot.loginUsername.map({ Self.normalizeBiometricAccountKey($0) }),
               !loginKey.isEmpty && keychain.hasBiometricKey(for: loginKey) {
                return loginKey
            }
        }
        return nil
    }

    func requestForgotPasswordOtp(email: String) async throws -> String {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let trimmed = email.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.contains("@") else {
            throw SoulLinkError.InvalidInput(reason: "Vui lòng nhập địa chỉ Email hợp lệ.")
        }
        return try await engine.requestForgotPasswordOtp(email: trimmed)
    }

    func biometricResetPassword(username: String, newPassword: String) async throws -> String {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let keyUsername = resolveBiometricKeyUsername(for: username)
            ?? Self.normalizeBiometricAccountKey(username)
        let challenge = try await engine.requestBiometricChallenge()
        let bioLabel = keychain.availableBiometricKind().displayName
        try await keychain.evaluateBiometrics(
            reason: "Xác thực \(bioLabel) để đặt lại mật khẩu cho @\(keyUsername)"
        )
        let signatureB64 = try keychain.signBiometricChallenge(
            for: keyUsername,
            challengeB64: challenge.challenge
        )
        return try await engine.biometricResetPassword(
            username: keyUsername,
            challengeId: challenge.challengeId,
            signatureB64: signatureB64,
            newPassword: newPassword
        )
    }

    func refreshProfile() async {
        guard let engine, stage == .main else { return }
        await fetchHandleMetadata()
        if let profile = try? await engine.fetchMyProfile() {
            self.currentProfile = profile
            if publicHandle.isEmpty {
                self.publicHandle = profile.username
            }
            syncCurrentAccountSlot(profile: profile)
        }
    }

    func syncCurrentAccountSlot(profile: UserProfileRecord) {
        guard let engine else { return }
        let existing = savedQuickAccounts.first(where: {
            (!profile.id.isEmpty && $0.userId.caseInsensitiveCompare(profile.id) == .orderedSame) ||
                $0.username.caseInsensitiveCompare(profile.username) == .orderedSame
        })
        let resolvedHandle = publicHandle.isEmpty ? profile.username : publicHandle
        let access = (try? engine.getMediaAuthHeaders(pathOrUrl: "/api/v1/users/me"))?.authorization
            .replacingOccurrences(of: "Bearer ", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let refresh = engine.getCurrentRefreshToken() ?? ""
        let updated = SavedAccountSlot(
            userId: profile.id,
            username: resolvedHandle.isEmpty ? (existing?.username ?? "") : resolvedHandle,
            loginUsername: existing?.loginUsername,
            displayName: profile.displayName.isEmpty ? (existing?.displayName ?? profile.username) : profile.displayName,
            avatarUrl: profile.avatarUrl ?? existing?.avatarUrl,
            isVerifiedRealUser: profile.isVerifiedRealUser,
            accessToken: access.isEmpty ? (existing?.accessToken ?? "") : access,
            refreshToken: refresh.isEmpty ? (existing?.refreshToken ?? "") : refresh,
            updatedAtMs: existing?.updatedAtMs ?? Self.currentEpochMs()
        )
        self.savedQuickAccounts = keychain.upsertSavedAccountSlot(updated)
    }

    /// Fetches public `@handle` and `handle_updated_at` via `GET /api/v1/users/me`
    /// using `sendSignedJsonRequest` so Rust Core UniFFI bindings remain untouched.
    func fetchHandleMetadata() async {
        guard stage == .main else { return }
        do {
            let response = try await sendSignedJsonRequest(method: "GET", path: "/api/v1/users/me")
            let data = (response["data"] as? [String: Any]) ?? response
            let rawHandle = ((data["handle"] as? String) ?? (data["username"] as? String) ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
                .replacingOccurrences(of: "@", with: "")
                .lowercased()
            if !rawHandle.isEmpty {
                self.publicHandle = rawHandle
            } else if let uname = currentProfile?.username, !uname.isEmpty {
                self.publicHandle = uname
            }

            if let updatedStr = data["handle_updated_at"] as? String,
               let updatedDate = Self.parseIso8601Date(updatedStr) {
                self.handleUpdatedAt = updatedDate
                self.nextHandleAvailableAt = Calendar.current.date(byAdding: .day, value: 7, to: updatedDate)
            } else {
                self.handleUpdatedAt = nil
                self.nextHandleAvailableAt = nil
            }
        } catch {
            // Keep existing cached handle metadata if network temporarily fails
        }
    }

    /// Updates the user's public `@handle` via `PUT /api/v1/users/me/handle` (3–15 chars `[a-z0-9_]`, 7-day cooldown).
    @discardableResult
    func updatePublicHandle(_ rawHandle: String) async throws -> Date {
        let clean = Self.normalizePublicHandle(rawHandle)
        guard clean.count >= 3 && clean.count <= 15 else {
            throw SoulLinkError.InvalidInput(
                reason: "@handle phải có độ dài từ 3 đến 15 ký tự (chữ thường không dấu, số và dấu gạch dưới _)."
            )
        }

        let response = try await sendSignedJsonRequest(
            method: "PUT",
            path: "/api/v1/users/me/handle",
            jsonObject: ["new_handle": clean]
        )
        let data = (response["data"] as? [String: Any]) ?? response
        let savedHandle = ((data["handle"] as? String) ?? clean)
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "@", with: "")
            .lowercased()
        let updatedAt = Self.parseIso8601Date(data["handle_updated_at"] as? String) ?? Date()
        let nextAt = Self.parseIso8601Date(data["next_available_at"] as? String)
            ?? Calendar.current.date(byAdding: .day, value: 7, to: updatedAt)
            ?? updatedAt.addingTimeInterval(7 * 24 * 3600)

        let previousUsername = currentProfile?.username.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        self.publicHandle = savedHandle
        self.handleUpdatedAt = updatedAt
        self.nextHandleAvailableAt = nextAt

        if let engine, let fresh = try? await engine.fetchMyProfile() {
            if !previousUsername.isEmpty,
               previousUsername.caseInsensitiveCompare(fresh.username) != .orderedSame {
                self.savedBiometricAccounts = keychain.migrateBiometricAccount(
                    from: previousUsername,
                    to: fresh.username
                )
            }
            self.currentProfile = fresh
            syncCurrentAccountSlot(profile: fresh)
        } else if let existing = currentProfile {
            syncCurrentAccountSlot(profile: existing)
        }
        return nextAt
    }

    func logout(notice: String? = nil) {
        autoReconnectTask?.cancel()
        autoReconnectTask = nil
        fullSyncTask?.cancel()
        fullSyncTask = nil
        inFlightRefreshTask?.cancel()
        inFlightRefreshTask = nil
        inFlightClockSyncTask?.cancel()
        inFlightClockSyncTask = nil
        autoReconnectAttempt = 0
        wasPreviouslyDisconnected = false
        wasBackgrounded = false

        let prevUserId = currentProfile?.id ?? ""
        let prevUsername = !publicHandle.isEmpty ? publicHandle : (currentProfile?.username ?? "")

        CallSessionManager.shared.forceEndActiveCallForLogout()
        ChatDraftAndScrollStore.shared.clearInMemoryCache()
        FeedEventTracker.shared.resetOnLogout()
        LocationTrackerService.shared.resetOnLogout()
        CoupleViewModel.clearAppGroupSnapshot()
        PushNotificationManager.shared.activeDirectPeerId = nil
        PushNotificationManager.shared.activeGroupId = nil
        self.activeInAppBanner = nil

        if let engine {
            engine.disconnectRealtimeWs()
            do {
                try engine.logout()
            } catch {
                print("[Meyin iOS] engine.logout() error ignored to enforce .auth state: \(Self.formatCoreError(error))")
            }
        }

        keychain.clearAuthTokens()
        if !prevUserId.isEmpty || !prevUsername.isEmpty {
            self.savedQuickAccounts = keychain.clearSavedAccountSlotTokens(
                userId: prevUserId,
                username: prevUsername
            )
        } else {
            self.savedQuickAccounts = keychain.clearAllSavedAccountSlotTokens()
        }
        ImageMemoryCache.shared.clearAll()

        self.lastAuthenticatedAt = nil
        self.currentProfile = nil
        self.publicHandle = ""
        self.handleUpdatedAt = nil
        self.nextHandleAvailableAt = nil
        self.isAppLocked = false
        self.isLockedGracePeriod = false
        self.graceExpiresAt = nil
        self.sensitiveChangeLockedUntil = nil
        self.latestCreatedPost = nil
        self.unreadMessagesCount = 0
        self.unreadNotificationsCount = 0
        self.unreadSystemNotificationsCount = 0
        self.syncAppBadgeCount()
        self.interactionNotifications = []
        self.systemNotifications = []
        self.activeLiveRooms = []
        self.activeLiveRoom = nil
        self.activeLiveIsHost = false
        self.showCreatePinKeyBackupSheet = false
        self.showRestorePinKeyBackupSheet = false
        self.hasDismissedE2eeBackupPromptInSession = false
        self.activeChatSwitchTarget = nil
        self.pendingDeepLink = nil
        self.activeDiagnostics = []
        self.lastSyncErrorMessage = nil
        self.sessionExpiredNotice = notice
        self.sessionExpiryHandled = false
        self.sessionKickedHandled = false
        self.wsState = .disconnected(endpoint: "/api/v1/ws/chat", reason: notice ?? "Đã đăng xuất")

        if let engine {
            self.coreStatus = engine.getCoreStatus()
            self.pinSecurityState = engine.getPinSecurityState()
        }
        self.savedQuickAccounts = keychain.loadSavedAccountSlots()
        self.savedBiometricAccounts = keychain.loadBiometricAccounts()
        // Always force .auth regardless of any FFI error during logout to prevent stuck/looping sessions.
        self.stage = .auth
    }

    // MARK: - PIN Lock Security

    func saveNewPin(_ pin: String) throws {
        guard let engine else {
            throw SoulLinkError.Storage(reason: "Rust Core chưa khởi tạo.")
        }
        let updated = try engine.saveNewPin(newPin: pin)
        keychain.saveAppPin(pin)
        self.pinSecurityState = updated
        self.isAppLocked = false
    }

    func verifyPin(_ pin: String) throws -> Bool {
        guard let engine else {
            return keychain.verifyStoredAppPin(pin)
        }
        let ok = try engine.verifyPin(inputPin: pin)
        self.pinSecurityState = engine.getPinSecurityState()
        if ok {
            _ = try? engine.markAppUnlocked()
            self.pinSecurityState = engine.getPinSecurityState()
            self.isAppLocked = false
            self.wasBackgrounded = false
        }
        return ok
    }

    func clearPin() throws {
        guard let engine else {
            keychain.clearAppPin()
            return
        }
        let updated = try engine.clearPin()
        keychain.clearAppPin()
        self.pinSecurityState = updated
        self.isAppLocked = false
    }

    func setBiometricUnlockEnabled(_ enabled: Bool) throws {
        guard let engine else { return }
        self.pinSecurityState = try engine.setBiometricUnlockEnabled(enabled: enabled)
    }

    func setAutoLockEnabled(_ enabled: Bool) throws {
        guard let engine else { return }
        self.pinSecurityState = try engine.setAutoLockEnabled(enabled: enabled)
    }

    func setAutoLockTimeout(_ mode: PinAutoLockTimeout) throws {
        guard let engine else { return }
        self.pinSecurityState = try engine.setAutoLockTimeout(mode: mode)
    }

    func lockAppNow() {
        guard let engine else { return }
        let sec = engine.getPinSecurityState()
        self.pinSecurityState = sec
        guard sec.pinEnabled && sec.hasPin else { return }
        _ = try? engine.markAppLocked()
        self.pinSecurityState = engine.getPinSecurityState()
        self.isAppLocked = true
        self.biometricPromptEpoch += 1
    }

    func unlockAppAfterBiometric() {
        if let engine {
            _ = try? engine.markAppUnlocked()
            self.pinSecurityState = engine.getPinSecurityState()
        }
        self.isAppLocked = false
        self.wasBackgrounded = false
    }

    // MARK: - Media URL Resolution, Protected AVPlayer & Signed API Helpers

    func resolveServerUrl(_ pathOrUrl: String) -> String {
        let trimmed = pathOrUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        if trimmed.hasPrefix("http://") || trimmed.hasPrefix("https://") || trimmed.hasPrefix("file://") {
            return trimmed
        }
        let base = Self.normalizeServerUrlOrDefault(apiBaseUrl)
        if trimmed.hasPrefix("/") {
            return "\(base)\(trimmed)"
        }
        if let engine {
            let resolved = engine.resolveServerUrl(pathOrUrl: trimmed)
            if resolved.hasPrefix("http://") || resolved.hasPrefix("https://") || resolved.hasPrefix("file://") {
                return resolved
            }
        }
        return "\(base)/\(trimmed)"
    }

    func isBackendMediaUrl(_ url: URL) -> Bool {
        guard let host = url.host?.lowercased(), !host.isEmpty else { return false }
        let activeBaseHost = URL(string: Self.normalizeServerUrlOrDefault(apiBaseUrl))?.host?.lowercased()
        let defaultBaseHost = URL(string: Self.defaultApiBaseUrl)?.host?.lowercased()
        return host == activeBaseHost || host == defaultBaseHost || host.hasSuffix(".duanlqd.tech")
    }

    /// Builds authenticated HTTP headers (`Authorization: Bearer <token>`, `X-Device-Id`, and Zero-Trust HMAC headers)
    /// for protected media requests targeting the DoffZuck backend.
    func buildMediaRequestHeaders(for pathOrUrl: String) -> (url: URL, headers: [String: String], isBackend: Bool)? {
        let trimmed = pathOrUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        let resolvedString = resolveServerUrl(trimmed)
        guard let resolvedUrl = URL(string: resolvedString) else { return nil }

        let isBackend = trimmed.hasPrefix("/") || isBackendMediaUrl(resolvedUrl)
        guard isBackend else {
            return (resolvedUrl, [:], false)
        }

        if let engine,
           let auth = try? engine.getMediaAuthHeaders(pathOrUrl: trimmed),
           let signedUrl = URL(string: auth.fullUrl) {
            let headers: [String: String] = [
                "Authorization": auth.authorization,
                "X-Device-Id": auth.deviceId,
                "x-device-id": auth.deviceId,
                "x-timestamp": auth.timestamp,
                "x-nonce": auth.nonce,
                "x-signature": auth.signature,
                "x-platform": "ios",
                "x-app-version-code": String(Self.resolvedAppVersionCode()),
            ]
            return (signedUrl, headers, true)
        }

        // Fallback to raw session token & device ID if Zero-Trust signing is temporarily unavailable
        var fallbackHeaders: [String: String] = [
            "x-platform": "ios",
            "x-app-version-code": String(Self.resolvedAppVersionCode()),
        ]
        if let ctx = engine?.getTelemetryAuthContext() {
            if let token = ctx.accessToken?.trimmingCharacters(in: .whitespacesAndNewlines), !token.isEmpty {
                fallbackHeaders["Authorization"] = token.hasPrefix("Bearer ") ? token : "Bearer \(token)"
            }
            if !ctx.deviceId.isEmpty {
                fallbackHeaders["X-Device-Id"] = ctx.deviceId
                fallbackHeaders["x-device-id"] = ctx.deviceId
            }
        } else if let deviceId = coreStatus?.deviceId, !deviceId.isEmpty {
            fallbackHeaders["X-Device-Id"] = deviceId
            fallbackHeaders["x-device-id"] = deviceId
        }
        return (resolvedUrl, fallbackHeaders, true)
    }

    func makeProtectedPlayerItem(for pathOrUrl: String) -> AVPlayerItem? {
        let trimmed = pathOrUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        let item: AVPlayerItem
        if trimmed.hasPrefix("file://"), let localUrl = URL(string: trimmed) {
            item = AVPlayerItem(asset: AVURLAsset(url: localUrl))
        } else if let req = buildMediaRequestHeaders(for: trimmed) {
            var options: [String: Any] = [
                AVURLAssetPreferPreciseDurationAndTimingKey: false
            ]
            if !req.headers.isEmpty {
                options["AVURLAssetHTTPHeaderFieldsKey"] = req.headers
            }
            let asset = AVURLAsset(url: req.url, options: options)
            item = AVPlayerItem(asset: asset)
        } else if let url = URL(string: resolveServerUrl(trimmed)) {
            let asset = AVURLAsset(url: url, options: [AVURLAssetPreferPreciseDurationAndTimingKey: false])
            item = AVPlayerItem(asset: asset)
        } else {
            return nil
        }
        item.preferredForwardBufferDuration = 4.0
        item.canUseNetworkResourcesForLiveStreamingWhilePaused = true
        return item
    }

    static func buildApiPath(_ basePath: String, queryItems: [URLQueryItem]) -> String {
        let filtered = queryItems.filter { item in
            guard let value = item.value else { return false }
            return !value.isEmpty
        }
        guard !filtered.isEmpty else { return basePath }
        var components = URLComponents()
        components.path = basePath
        components.queryItems = filtered
        // Encode '+' as '%2B' so ISO-8601 timezone offsets like '+07:00' are preserved
        // and not decoded as spaces by application/x-www-form-urlencoded servers.
        let encodedQuery = components.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        if let encodedQuery, !encodedQuery.isEmpty {
            return "\(basePath)?\(encodedQuery)"
        }
        return basePath
    }

    static func canonicalSignPath(from url: URL) -> String {
        guard let components = URLComponents(url: url, resolvingAgainstBaseURL: false) else {
            return url.path.isEmpty ? "/" : url.path
        }
        let path = components.percentEncodedPath.isEmpty ? "/" : components.percentEncodedPath
        if let query = components.percentEncodedQuery, !query.isEmpty {
            return "\(path)?\(query)"
        }
        return path
    }

#if DEBUG
    private static func sha256Hex(_ data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    static func logZeroTrustSignatureDebug(
        method: String,
        signPath: String,
        bodyData: Data,
        deviceId: String,
        timestamp: String,
        nonce: String,
        signature: String
    ) {
        let bodySha256 = sha256Hex(bodyData)
        let canonical = [
            method.trimmingCharacters(in: .whitespacesAndNewlines).uppercased(),
            signPath.trimmingCharacters(in: .whitespacesAndNewlines),
            timestamp.trimmingCharacters(in: .whitespacesAndNewlines),
            nonce.trimmingCharacters(in: .whitespacesAndNewlines),
            bodySha256,
        ].joined(separator: "\n")
        print(
            """
            [Meyin ZeroTrust DEBUG] \(method.uppercased()) \(signPath) (body_bytes=\(bodyData.count))
            headers: x-device-id=\(deviceId) | x-timestamp=\(timestamp) | x-nonce=\(nonce) | x-signature=\(signature)
            canonical:
            \(canonical)
            """
        )
    }
#endif

    /// Executes a Zero-Trust HMAC-signed JSON API request via Rust Core signing headers
    /// (used for extended endpoints such as multi-reaction posts & threaded comment metadata).
    func sendSignedJsonRequest(
        method: String,
        path: String,
        jsonObject: [String: Any]? = nil
    ) async throws -> [String: Any] {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }

        let upperMethod = method.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let bodyString: String?
        let bodyData: Data?
        if let jsonObject {
            let encoded = try JSONSerialization.data(withJSONObject: jsonObject, options: [])
            bodyData = encoded
            bodyString = String(data: encoded, encoding: .utf8) ?? ""
        } else {
            bodyData = nil
            bodyString = nil
        }

        var didRefreshToken = false
        var didResyncClock = false

        for _ in 0..<3 {
            let auth = try engine.getMediaAuthHeaders(pathOrUrl: path)
            guard let url = URL(string: auth.fullUrl) else {
                throw SoulLinkError.InvalidInput(reason: "URL không hợp lệ: \(auth.fullUrl)")
            }
            let signPath = Self.canonicalSignPath(from: url)
            let signed = try engine.signZeroTrustRequest(
                method: upperMethod,
                path: signPath,
                body: bodyString ?? ""
            )

#if DEBUG
            Self.logZeroTrustSignatureDebug(
                method: upperMethod,
                signPath: signPath,
                bodyData: bodyData ?? Data(),
                deviceId: signed.deviceId,
                timestamp: signed.timestamp,
                nonce: signed.nonce,
                signature: signed.signature
            )
#endif

            var request = URLRequest(url: url)
            request.httpMethod = upperMethod
            request.cachePolicy = .reloadIgnoringLocalCacheData
            request.timeoutInterval = 25
            request.setValue(auth.authorization, forHTTPHeaderField: "Authorization")
            request.setValue(signed.deviceId, forHTTPHeaderField: "x-device-id")
            request.setValue(signed.timestamp, forHTTPHeaderField: "x-timestamp")
            request.setValue(signed.nonce, forHTTPHeaderField: "x-nonce")
            request.setValue(signed.signature, forHTTPHeaderField: "x-signature")
            request.setValue(String(Self.resolvedAppVersionCode()), forHTTPHeaderField: "x-app-version-code")
            request.setValue(Self.resolvedAppVersionName(), forHTTPHeaderField: "x-app-version-name")
            request.setValue("ios", forHTTPHeaderField: "x-platform")
            request.setValue("application/json", forHTTPHeaderField: "Accept")
            if let bodyData {
                request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
                request.httpBody = bodyData
            }

            let (data, response) = try await apiSession.data(for: request)
            guard let httpResp = response as? HTTPURLResponse else {
                throw SoulLinkError.Network(reason: "Phản hồi HTTP không hợp lệ.")
            }

            let parsed = (try? JSONSerialization.jsonObject(with: data, options: [])) as? [String: Any] ?? [:]

            if (200...299).contains(httpResp.statusCode) {
                return parsed
            }

            let errCode = (parsed["error_code"] as? String) ?? "HTTP_\(httpResp.statusCode)"
            let errMsg = (parsed["message"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)

            if httpResp.statusCode == 401 && errCode == "ERR_TIMESTAMP_EXPIRED" && !didResyncClock {
                didResyncClock = true
                if (try? await syncServerClockCoalesced()) != nil {
                    continue
                }
            }
            if (httpResp.statusCode == 401 || errCode == "ERR_TOKEN_EXPIRED") && !didRefreshToken {
                didRefreshToken = true
                if (try? await refreshSessionTokenCoalesced()) != nil {
                    continue
                }
            }

            throw SoulLinkError.Api(
                code: errCode,
                detail: (errMsg?.isEmpty == false ? errMsg! : "Yêu cầu thất bại (HTTP \(httpResp.statusCode))")
            )
        }

        throw SoulLinkError.Network(reason: "Không thể hoàn tất yêu cầu tới \(path)")
    }

    // MARK: - Unified Realtime Messaging Helpers (Auto Clock/Token Recovery)

    func sendDirectMessage(
        peerId: String,
        messageType: String = "TEXT",
        content: String,
        imageUrls: [String] = [],
        videoUrl: String? = nil,
        videoThumbnailMediaId: String? = nil,
        replyToId: String? = nil,
        replyPreview: String? = nil
    ) async throws -> MessageRecord {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        guard !isNetworkOffline else {
            throw SoulLinkError.Network(reason: "Thiết bị đang ngoại tuyến. Vui lòng kiểm tra kết nối Wi-Fi/4G.")
        }

        ensureRealtimeConnected()

        do {
            return try await engine.sendDirectMessage(
                peerId: peerId,
                messageType: messageType,
                content: content,
                imageUrls: imageUrls,
                videoUrl: videoUrl,
                videoThumbnailMediaId: videoThumbnailMediaId,
                replyToId: replyToId,
                replyPreview: replyPreview
            )
        } catch {
            if await attemptSilentAuthOrClockRecovery(for: error, engine: engine) {
                return try await engine.sendDirectMessage(
                    peerId: peerId,
                    messageType: messageType,
                    content: content,
                    imageUrls: imageUrls,
                    videoUrl: videoUrl,
                    videoThumbnailMediaId: videoThumbnailMediaId,
                    replyToId: replyToId,
                    replyPreview: replyPreview
                )
            }
            throw error
        }
    }

    func sendGroupChatMessage(
        groupId: String,
        content: String,
        imageUrls: [String] = [],
        videoUrl: String? = nil,
        videoThumbnailUrl: String? = nil,
        replyToId: String? = nil,
        replyPreview: String? = nil
    ) async throws -> GroupFeedEntryRecord {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        guard !isNetworkOffline else {
            throw SoulLinkError.Network(reason: "Thiết bị đang ngoại tuyến. Vui lòng kiểm tra kết nối Wi-Fi/4G.")
        }

        ensureRealtimeConnected()

        do {
            return try await engine.sendGroupChatMessage(
                groupId: groupId,
                content: content,
                imageUrls: imageUrls,
                videoUrl: videoUrl,
                videoThumbnailUrl: videoThumbnailUrl,
                replyToId: replyToId,
                replyPreview: replyPreview
            )
        } catch {
            if await attemptSilentAuthOrClockRecovery(for: error, engine: engine) {
                return try await engine.sendGroupChatMessage(
                    groupId: groupId,
                    content: content,
                    imageUrls: imageUrls,
                    videoUrl: videoUrl,
                    videoThumbnailUrl: videoThumbnailUrl,
                    replyToId: replyToId,
                    replyPreview: replyPreview
                )
            }
            throw error
        }
    }

    private func attemptSilentAuthOrClockRecovery(for error: Error, engine: SoulLinkEngine) async -> Bool {
        let lower = Self.formatCoreError(error).lowercased()
        if lower.contains("timestamp") || lower.contains("request expired") || lower.contains("err_timestamp_expired") {
            if (try? await syncServerClockCoalesced()) != nil {
                return true
            }
        }
        if lower.contains("401") || lower.contains("err_token_expired") || lower.contains("expired") {
            if (try? await refreshSessionTokenCoalesced()) != nil {
                engine.notifyNetworkChanged()
                engine.connectRealtimeWs()
                return true
            }
        }
        return false
    }

    // MARK: - Appearance & Extended Rust Core Wrappers

    func setAppearanceMode(_ mode: AppAppearanceMode) {
        preferredAppearance = mode
        UserDefaults.standard.set(mode.rawValue, forKey: Self.appearanceDefaultsKey)
        try? engine?.setAppSetting(key: "ios_appearance_mode", value: mode.rawValue)
    }

    func cycleAppearanceMode() {
        setAppearanceMode(preferredAppearance.next)
    }

    func fetchActiveSessions() async throws -> [ActiveSessionItemDto] {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        return try await engine.listSessions()
    }

    func revokeActiveSession(sessionId: String) async throws -> Bool {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        return try await engine.revokeSession(sessionId: sessionId)
    }

    func reactivateAccount() async throws -> ReactivateAccountRecord {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let result = try await engine.reactivateAccount()
        if result.reactivated || result.accountStatus.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() == "ACTIVE" {
            self.isLockedGracePeriod = false
            self.graceExpiresAt = nil
        }
        return result
    }

    func getFeedStateSnapshot() -> FeedStateRecord? {
        engine?.getFeedStateSnapshot()
    }

    func fetchMyBookmarkedPosts() async throws -> [FeedPostRecord] {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        return try await engine.fetchMyBookmarkedPosts()
    }

    func fetchMyLikedPosts() async throws -> [FeedPostRecord] {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        return try await engine.fetchMyLikedPosts()
    }

    func moderateTextLocally(_ text: String) -> ModerationCheckDto? {
        engine?.moderateText(text: text)
    }

    func getAppSetting(key: String) -> String? {
        engine?.getAppSetting(key: key)
    }

    func setAppSetting(key: String, value: String) {
        try? engine?.setAppSetting(key: key, value: value)
    }

    func clearDiagnosticError(_ scope: DiagnosticScope) {
        engine?.clearDiagnosticError(scope: scope)
        activeDiagnostics.removeAll { $0.scope == scope }
    }

    // MARK: - E2EE Key Backup & Verification Wrappers

    func dismissE2eeBackupPromptForSession() {
        hasDismissedE2eeBackupPromptInSession = true
        // Only permanently mark prompted when user does NOT need a key restore
        // (so reinstalling on a new device will keep offering restore until resolved).
        if engine?.needsE2eeKeyBackup() != true {
            engine?.markPinKeyBackupPrompted()
        }
        showCreatePinKeyBackupSheet = false
        showRestorePinKeyBackupSheet = false
    }

    func notifyE2eeKeyRestored() {
        hasDismissedE2eeBackupPromptInSession = false
        showRestorePinKeyBackupSheet = false
        showCreatePinKeyBackupSheet = false
        e2eeRestoreRevision &+= 1
        refreshLocalCoreState()
    }

    func evaluatePostAuthE2eeBackupPrompts() {
        guard let engine, stage == .main else { return }
        guard !hasDismissedE2eeBackupPromptInSession else { return }
        guard !isEvaluatingE2eeBackupPrompt else { return }
        guard Date().timeIntervalSince(lastE2eeBackupPromptCheckAt) >= 60.0 else { return }

        let needsRestore = engine.needsE2eeKeyBackup()
        let hasLocalDone = engine.hasPinKeyBackupLocal()
        let alreadyPrompted = engine.hasPinKeyBackupPrompted()

        if needsRestore || !hasLocalDone {
            isEvaluatingE2eeBackupPrompt = true
            lastE2eeBackupPromptCheckAt = Date()
            Task { @MainActor [weak self] in
                defer { self?.isEvaluatingE2eeBackupPrompt = false }
                guard let self, !self.hasDismissedE2eeBackupPromptInSession else { return }
                let hasCloud = (try? await engine.fetchCloudKeyBackup()) != nil
                if hasCloud {
                    if !self.hasDismissedE2eeBackupPromptInSession {
                        self.showRestorePinKeyBackupSheet = true
                    }
                } else if !alreadyPrompted && !self.hasDismissedE2eeBackupPromptInSession {
                    self.showCreatePinKeyBackupSheet = true
                }
            }
        }
    }

    func verifyOwner(username: String, password: String) async throws -> Bool {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        return try await engine.verifyOwner(username: username, password: password)
    }

    func submitAccountAppeal(username: String, password: String, reason: String) async throws -> String {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        return try await engine.submitAccountAppeal(username: username, password: password, reason: reason)
    }

    // MARK: - System Notifications & Live Rooms Wrappers

    func refreshAllNotifications(markAllRead: Bool = false) async {
        guard let engine else { return }
        if interactionNotifications.isEmpty,
           let cached = try? engine.getCachedNotifications(),
           !cached.isEmpty {
            self.interactionNotifications = cached
        }
        if let snap = try? await engine.fetchNotifications() {
            self.interactionNotifications = snap.notifications
            self.unreadNotificationsCount = max(0, Int(snap.unreadNotificationsCount))
            self.unreadMessagesCount = max(0, Int(snap.unreadMessagesCount))
        }
        await refreshSystemNotifications(markRead: markAllRead)
        if markAllRead && (unreadNotificationsCount > 0 || interactionNotifications.contains { !$0.isRead }) {
            if let remaining = try? await engine.markNotificationsRead(notificationId: nil) {
                self.unreadNotificationsCount = max(0, Int(remaining))
                self.interactionNotifications = self.interactionNotifications.map { n in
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
                        isRead: true,
                        createdAt: n.createdAt
                    )
                }
            }
        }
        self.syncAppBadgeCount()
    }

    func refreshSystemNotifications(markRead: Bool = false) async {
        guard let engine else { return }
        do {
            let feed = try await engine.fetchSystemNotifications()
            self.systemNotifications = feed.notifications
            self.unreadSystemNotificationsCount = max(0, Int(feed.unreadCount))
            if markRead && (feed.unreadCount > 0 || feed.notifications.contains { !$0.isRead }) {
                let remaining = try await engine.markSystemNotificationsRead(notificationIds: [])
                self.unreadSystemNotificationsCount = max(0, Int(remaining))
                self.systemNotifications = self.systemNotifications.map { item in
                    SystemNotificationRecord(
                        id: item.id,
                        userId: item.userId,
                        category: item.category,
                        title: item.title,
                        body: item.body,
                        metadataJson: item.metadataJson,
                        isRead: true,
                        createdAt: item.createdAt
                    )
                }
            }
            self.syncAppBadgeCount()
        } catch {
            // Keep existing system notifications on transient failure
        }
    }

    func refreshActiveLiveRooms() async {
        guard let engine else { return }
        if let rooms = try? await engine.fetchActiveLiveRooms() {
            self.activeLiveRooms = rooms.filter { $0.isActive }
        }
    }

    func openLiveRoom(_ room: LiveRoomRecord, isHost: Bool = false) {
        self.activeLiveIsHost = isHost
        self.activeLiveRoom = room
    }

    func findActiveLiveRoomForUser(_ userId: String) -> LiveRoomRecord? {
        activeLiveRooms.first { $0.isActive && $0.hostUserId.caseInsensitiveCompare(userId) == .orderedSame }
    }

    // MARK: - Contact Metadata & Quality Preferences

    func getUserContactMetadata(userId: String) -> UserContactMetadataRecord? {
        try? engine?.getUserContactMetadata(userKey: userId)
    }

    func setUserContactMetadata(userId: String, phone: String, email: String) throws -> UserContactMetadataRecord {
        guard let engine else {
            throw SoulLinkError.Storage(reason: "Rust Core chưa khởi tạo.")
        }
        return try engine.setUserContactMetadata(userKey: userId, phoneNumber: phone, email: email)
    }

    // MARK: - Helpers

    private func completeAuthentication(
        session: AuthSessionDto,
        loginUsername: String? = nil,
        existingAvatarUrl: String? = nil,
        existingVerified: Bool = false
    ) {
        self.lastAuthenticatedAt = Date()
        self.sessionExpiryHandled = false
        self.sessionKickedHandled = false
        self.sessionKickedNotice = nil
        self.sessionExpiredNotice = nil
        self.pendingLoginUsernamePrefill = nil
        self.lastSyncErrorMessage = nil
        self.autoReconnectAttempt = 0
        self.wasPreviouslyDisconnected = false
        self.isLockedGracePeriod = session.isLockedGracePeriod
        self.graceExpiresAt = session.graceExpiresAt
        self.sensitiveChangeLockedUntil = session.sensitiveChangeLockedUntil ?? engine?.getSensitiveChangeLockedUntil()
        self.publicHandle = session.username
        self.hasDismissedE2eeBackupPromptInSession = false

        let refreshToken = engine?.getCurrentRefreshToken() ?? ""
        keychain.saveSessionTokens(
            accessToken: session.accessToken,
            refreshToken: refreshToken.isEmpty ? nil : refreshToken
        )

        let slot = SavedAccountSlot(
            userId: session.userId,
            username: session.username,
            loginUsername: loginUsername,
            displayName: session.displayName.isEmpty ? session.username : session.displayName,
            avatarUrl: existingAvatarUrl,
            isVerifiedRealUser: existingVerified,
            accessToken: session.accessToken,
            refreshToken: refreshToken,
            updatedAtMs: Self.currentEpochMs()
        )
        self.savedQuickAccounts = keychain.upsertSavedAccountSlot(slot)

        refreshLocalCoreState()
        reconnectRealtimeNow(triggerFullSync: true)
        CoupleViewModel.persistSnapshotToAppGroup(engine?.getCoupleWidgetSnapshot())
        PushNotificationManager.shared.syncPushTokensToServerIfNeeded(force: true)
        LocationTrackerService.shared.restoreTrackingIfAuthorized()
        if let engine {
            DeviceTelemetryService.collectAndSendInBackground(engine: engine)
        }
        evaluatePostAuthE2eeBackupPrompts()
    }

    static func normalizeServerUrlOrDefault(_ raw: String?) -> String {
        let trimmed = (raw ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        if trimmed.hasPrefix("https://") || trimmed.hasPrefix("http://") {
            return trimmed
        }
        return defaultApiBaseUrl
    }

    static func normalizeLoginUsername(_ raw: String) -> String {
        let lowered = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let allowed = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyz0123456789")
        return String(String(lowered.unicodeScalars.filter { allowed.contains($0) }).prefix(32))
    }

    static func normalizePublicHandle(_ raw: String) -> String {
        let lowered = raw
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "@", with: "")
            .lowercased()
        let allowed = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyz0123456789_")
        return String(String(lowered.unicodeScalars.filter { allowed.contains($0) }).prefix(15))
    }

    static func normalizeBiometricAccountKey(_ raw: String) -> String {
        raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "@", with: "")
            .lowercased()
    }

    nonisolated private static let formatterLock = NSLock()
    nonisolated(unsafe) private static let isoFractionalFormatter: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f
    }()
    nonisolated(unsafe) private static let isoPlainFormatter: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime]
        return f
    }()
    private static let localDateTimeFormatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "vi_VN")
        formatter.dateFormat = "HH:mm dd/MM/yyyy"
        return formatter
    }()
    private static let vietnamHandleCooldownFormatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "vi_VN")
        formatter.timeZone = TimeZone(identifier: "Asia/Ho_Chi_Minh")
        formatter.dateFormat = "HH:mm 'ngày' dd/MM/yyyy"
        return formatter
    }()

    static func currentIso8601String() -> String {
        formatterLock.lock()
        defer { formatterLock.unlock() }
        return isoPlainFormatter.string(from: Date())
    }

    nonisolated static func parseIso8601Date(_ raw: String?) -> Date? {
        guard let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines),
              !trimmed.isEmpty else {
            return nil
        }
        formatterLock.lock()
        defer { formatterLock.unlock() }
        return isoFractionalFormatter.date(from: trimmed) ?? isoPlainFormatter.date(from: trimmed)
    }

    static func formatLocalDateTime(_ date: Date) -> String {
        formatterLock.lock()
        defer { formatterLock.unlock() }
        return localDateTimeFormatter.string(from: date)
    }

    static func formatHandleCooldownVietnamTime(_ isoRaw: String?) -> String? {
        guard let date = parseIso8601Date(isoRaw) else { return nil }
        formatterLock.lock()
        defer { formatterLock.unlock() }
        return vietnamHandleCooldownFormatter.string(from: date)
    }

    static func parseHandleUpdateError(_ error: Error) -> (message: String, unlockAt: Date?) {
        var code = ""
        var rawDetail = ""
        if let coreError = error as? SoulLinkError, case .Api(let apiCode, let detail) = coreError {
            code = apiCode
            rawDetail = detail.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if rawDetail.isEmpty {
            rawDetail = formatCoreError(error)
        }

        let unlockIso = extractFirstRegexMatch(
            pattern: "\\[unlock_at=([^\\]]+)\\]",
            in: rawDetail
        ) ?? extractFirstRegexMatch(
            pattern: "(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}:\\d{2}))",
            in: rawDetail
        )
        let unlockDate = parseIso8601Date(unlockIso)
        let formattedVnTime = formatHandleCooldownVietnamTime(unlockIso)

        if code.caseInsensitiveCompare("SENSITIVE_ACTION_COOLDOWN") == .orderedSame ||
            rawDetail.localizedCaseInsensitiveContains("SENSITIVE_ACTION_COOLDOWN") ||
            rawDetail.localizedCaseInsensitiveContains("đóng băng 7 ngày") {
            let msg: String
            if let formattedVnTime {
                msg = "Tài khoản đang trong thời gian bảo vệ 7 ngày do đăng nhập từ thiết bị mới. Bạn có thể đổi @handle lại vào \(formattedVnTime) (giờ Việt Nam)."
            } else {
                msg = "Tài khoản đang trong thời gian bảo vệ 7 ngày do đăng nhập từ thiết bị mới. Vui lòng thử lại sau."
            }
            return (msg, unlockDate)
        }

        if code.caseInsensitiveCompare("ERR_HANDLE_COOLDOWN") == .orderedSame ||
            rawDetail.localizedCaseInsensitiveContains("ERR_HANDLE_COOLDOWN") ||
            rawDetail.localizedCaseInsensitiveContains("7 ngày một lần") {
            let msg: String
            if let formattedVnTime {
                msg = "Bạn chỉ có thể đổi @handle 7 ngày một lần. Có thể đổi lại vào \(formattedVnTime) (giờ Việt Nam)."
            } else {
                msg = "Bạn chỉ có thể đổi @handle 7 ngày một lần. Vui lòng thử lại sau."
            }
            return (msg, unlockDate)
        }

        var cleaned = rawDetail
        if let bracketRegex = try? NSRegularExpression(pattern: "\\[unlock_at=[^\\]]+\\]") {
            let range = NSRange(cleaned.startIndex..<cleaned.endIndex, in: cleaned)
            cleaned = bracketRegex.stringByReplacingMatches(in: cleaned, options: [], range: range, withTemplate: "")
        }
        cleaned = cleaned.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.isEmpty {
            cleaned = "Không thể cập nhật @handle. Vui lòng thử lại."
        }
        return (cleaned, nil)
    }

    private static func extractFirstRegexMatch(pattern: String, in text: String) -> String? {
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return nil }
        let range = NSRange(text.startIndex..<text.endIndex, in: text)
        guard let match = regex.firstMatch(in: text, options: [], range: range),
              match.numberOfRanges >= 2,
              let captureRange = Range(match.range(at: 1), in: text) else {
            return nil
        }
        let value = String(text[captureRange]).trimmingCharacters(in: .whitespacesAndNewlines)
        return value.isEmpty ? nil : value
    }

    static func buildSessionKickedNotice(
        reason: String,
        newDeviceModel: String?,
        kickedAtIso: String?
    ) -> SessionKickedNotice {
        let cleanReason = reason.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanModel = newDeviceModel?.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanKicked = kickedAtIso?.trimmingCharacters(in: .whitespacesAndNewlines)
        let formattedTime = parseIso8601Date(cleanKicked).map { formatLocalDateTime($0) }

        let message: String
        switch (cleanModel?.isEmpty == false ? cleanModel : nil, formattedTime) {
        case (let model?, let time?):
            message = "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác (\(model)) lúc \(time), nên phiên trên thiết bị này đã bị đăng xuất."
        case (let model?, nil):
            message = "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác (\(model)), nên phiên trên thiết bị này đã bị đăng xuất."
        case (nil, let time?):
            message = "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác lúc \(time), nên phiên trên thiết bị này đã bị đăng xuất."
        case (nil, nil):
            message = cleanReason.isEmpty
                ? "Tài khoản của bạn vừa được đăng nhập trên thiết bị khác. Phiên trên thiết bị này đã bị đăng xuất."
                : cleanReason
        }

        return SessionKickedNotice(
            reason: cleanReason.isEmpty ? message : cleanReason,
            newDeviceModel: cleanModel?.isEmpty == false ? cleanModel : nil,
            kickedAtIso: cleanKicked?.isEmpty == false ? cleanKicked : nil,
            formattedMessage: message
        )
    }

    nonisolated static func currentEpochMs() -> Int64 {
        Int64(Date().timeIntervalSince1970 * 1000.0)
    }

    static func isTokenExpiredOrRevokedError(_ error: Error) -> Bool {
        let text = formatCoreError(error).lowercased()
        if text.contains("err_timestamp_expired") ||
            text.contains("err_request_expired") ||
            text.contains("timestamp") ||
            text.contains("request expired") {
            return false
        }
        return text.contains("err_session_expired") ||
            text.contains("err_token_expired") ||
            text.contains("err_unauthorized") ||
            text.contains("http_401") ||
            text.contains("token expired") ||
            text.contains("session expired") ||
            text.contains("revoked")
    }

    static func isGeoTempLockedError(_ error: Error) -> Bool {
        let text = formatCoreError(error).lowercased()
        return text.contains("temp_locked_geo") || text.contains("http_423")
    }

    static func formatCoreError(_ error: Error) -> String {
        if let coreError = error as? SoulLinkError {
            switch coreError {
            case .Storage(let reason):
                return "Lỗi lưu trữ: \(reason)"
            case .Crypto(let reason):
                return "Lỗi mã hóa: \(reason)"
            case .Network(let reason):
                return "Lỗi mạng: \(reason)"
            case .Api(let code, let detail):
                return "[\(code)] \(detail)"
            case .InvalidInput(let reason):
                return reason
            }
        }
        if let kcError = error as? KeychainStoreError, let desc = kcError.errorDescription {
            return desc
        }
        return error.localizedDescription
    }
}
