import AVFoundation
import Combine
import Foundation
import Network
import SwiftUI
import UIKit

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

/// Process-wide singleton managing the unique `SoulLinkEngine` instance,
/// UniFFI event dispatch on `@MainActor`, Keychain persistence, PIN lock lifecycle,
/// and the post-login anti-loop grace window.
@MainActor
final class EngineManager: ObservableObject {
    static let shared = EngineManager()

    static let defaultApiBaseUrl = "https://api.duanlqd.tech"
    static let currentTermsVersion = "2026-04-v1"
    static let fallbackAppVersionName = "1.0.35"
    static let fallbackAppVersionCode: Int32 = 35
    /// Minimum 5-second immunity window after login to ignore stale `SessionExpired` / `GateRequired` events.
    static let postLoginGraceWindowSeconds: TimeInterval = 6.0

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
    private var wasBackgrounded = false
    private var autoReconnectTask: Task<Void, Never>?
    private var autoReconnectAttempt: Int = 0
    private var fullSyncTask: Task<Void, Never>?
    private var lastFullSyncAt: Date = .distantPast
    private var wasPreviouslyDisconnected: Bool = false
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

    @Published var sessionExpiredNotice: String?
    @Published var gateRequiredNotice: String?
    @Published var deviceBannedReason: String?
    @Published var forceUpdateNotice: ForceUpdateNotice?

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
                if let offset = try? await engine.syncServerClock() {
                    self.lastClockOffsetSecs = offset
                }
            } else if lowerReason.contains("401") || lowerReason.contains("token") || lowerReason.contains("expired") {
                _ = try? await engine.refreshSessionToken()
            }

            engine.notifyNetworkChanged()
            engine.connectRealtimeWs()
            self.wsState = engine.getWsConnectionState()
        }
    }

    /// Synchronizes Profile, Friends/DM metadata, Chat Groups, Notifications, Archived Conversations, and Feed
    /// immediately after login, session restore, foreground resume, or WebSocket recovery.
    func triggerFullRealtimeSync(force: Bool = false) {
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
                self.unreadNotificationsCount = max(0, Int(notifSnapshot.unreadNotificationsCount))
                self.unreadMessagesCount = max(0, Int(notifSnapshot.unreadMessagesCount))
                self.lastSyncErrorMessage = nil
            } catch {
                self.lastSyncErrorMessage = Self.formatCoreError(error)
            }
            guard !Task.isCancelled, self.stage == .main else { return }

            // 3. Friends & Direct Conversation metadata
            let friends = await engine.getFriendsByArea(areaFilter: nil)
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
            guard !Task.isCancelled, self.stage == .main else { return }

            // 4. Groups (chat & community)
            if let groups = try? await engine.fetchMyGroups() {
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
            }
            guard !Task.isCancelled, self.stage == .main else { return }

            // 5. Archived conversations & Feed warm-up
            _ = try? await engine.syncArchivedConversations()
            _ = try? await engine.fetchFeedPosts()

            if !engine.isRealtimeWsConnected() && !self.isNetworkOffline {
                engine.connectRealtimeWs()
            }
        }
    }

    // MARK: - Initialization

    func initializeEngine() {
        do {
            if let existing = engine, let existingListenerId = listenerId {
                existing.unregisterEventListener(listenerId: existingListenerId)
                listenerId = nil
            }

            let appSupport = try FileManager.default.url(
                for: .applicationSupportDirectory,
                in: .userDomainMask,
                appropriateFor: nil,
                create: true
            )
            let dataDir = appSupport.appendingPathComponent("SoulLinkCore", isDirectory: true)
            try FileManager.default.createDirectory(at: dataDir, withIntermediateDirectories: true)

            let targetUrl = Self.normalizeServerUrlOrDefault(apiBaseUrl)
            let created = try SoulLinkEngine(dataDir: dataDir.path, apiBaseUrl: targetUrl)

            let fixedFingerprint = keychain.loadOrCreateDeviceFingerprint(
                vendorIdentifier: UIDevice.current.identifierForVendor?.uuidString
            )
            created.setDeviceFingerprint(fingerprint: fixedFingerprint)
            created.setDeviceModel(deviceModel: UIDevice.current.model)

            let versionName = Self.resolvedAppVersionName()
            let versionCode = Self.resolvedAppVersionCode()
            created.setAppVersion(versionCode: versionCode, versionName: versionName)

            let registeredId = created.registerEventListener(listener: eventBridge)

            self.engine = created
            self.listenerId = registeredId
            self.initError = nil
            self.forceUpdateNotice = nil
            self.apiBaseUrl = targetUrl

            refreshLocalCoreState()
            evaluateColdStartPinLock()

            if stage == .main {
                created.connectRealtimeWs()
            }

            Task {
                await performBackgroundStartupSync()
            }
        } catch {
            let formatted = Self.formatCoreError(error)
            self.engine = nil
            self.coreStatus = nil
            self.initError = formatted
            self.stage = .error(formatted)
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
        case "AUTH":
            self.stage = .auth
        default:
            self.stage = .gate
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
                completeAuthentication(session: restored)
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
        }
    }

    // MARK: - ScenePhase Lifecycle (PIN Auto-Lock & WS)

    func handleScenePhaseChange(_ phase: ScenePhase) {
        guard let engine else { return }

        switch phase {
        case .background:
            wasBackgrounded = true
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
                return
            }
            if wasBackgrounded {
                wasBackgrounded = false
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
                // iOS suspends TCP sockets in background: force clean WS reconnect + catch-up sync
                reconnectRealtimeNow(triggerFullSync: true)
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

        case .directMessageReceived(_, _, _, let unreadCount):
            self.unreadMessagesCount = max(0, Int(unreadCount))

        case .notificationReceived(_, let unreadCount):
            self.unreadNotificationsCount = max(0, Int(unreadCount))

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

        case .gateRequired(let reason):
            guard !isWithinPostLoginGraceWindow else {
                return
            }
            requireGate(
                reason: reason.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    ? "Phiên Developer Gate đã hết hạn hoặc không khớp thiết bị. Vui lòng nhập lại Access Key."
                    : reason
            )

        case .appVersionOutdated(let minCode, let latestCode, let updateUrl, let message):
            // iOS dùng ngưỡng phiên bản độc lập với Android; không tự động khóa màn hình nếu phiên bản đã hợp lệ
            let currentCode = Self.resolvedAppVersionCode()
            if minCode <= currentCode {
                self.forceUpdateNotice = nil
                return
            }
            print("[DoffZuck iOS] Cảnh báo phiên bản (không khóa màn hình): current=\(currentCode), min=\(minCode), latest=\(latestCode), url=\(updateUrl), msg=\(message)")

        case .deviceBanned(let reason):
            self.deviceBannedReason = reason
            logout(notice: nil)

        default:
            break
        }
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
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let offset = try await engine.syncServerClock()
        self.lastClockOffsetSecs = offset
        refreshLocalCoreState()
        return offset
    }

    // MARK: - Developer Gate

    func verifyAccessKey(_ accessKey: String, serverUrl: String? = nil) async throws {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        if let serverUrl, !serverUrl.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            try updateApiBaseUrl(serverUrl)
        }
        if let offset = try? await engine.syncServerClock() {
            self.lastClockOffsetSecs = offset
        }

        let trimmedKey = accessKey.trimmingCharacters(in: .whitespacesAndNewlines)
        let totalRamMb = Int64(ProcessInfo.processInfo.physicalMemory / (1024 * 1024))
        let gateToken = try await engine.verifyAccessKey(
            accessKey: trimmedKey,
            deviceModel: UIDevice.current.model,
            manufacturer: "Apple",
            androidSdk: 0,
            totalRamMb: totalRamMb
        )
        keychain.saveGateToken(gateToken)
        self.gateRequiredNotice = nil
        refreshLocalCoreState()
    }

    func requireGate(reason: String) {
        if let engine {
            engine.disconnectRealtimeWs()
            try? engine.clearGateSession()
        }
        keychain.clearGateToken()
        self.sessionExpiredNotice = nil
        self.gateRequiredNotice = reason
        self.isAppLocked = false
        refreshLocalCoreState()
    }

    // MARK: - Authentication

    func acceptCurrentTerms() {
        UserDefaults.standard.set(Self.currentTermsVersion, forKey: Self.acceptedTermsDefaultsKey)
    }

    func login(username: String, password: String) async throws -> AuthSessionDto {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let cleanUser = Self.normalizeLoginUsername(username)
        let session = try await executeWithSilentGateRefresh {
            try await engine.login(
                username: cleanUser,
                password: password,
                acceptedTermsVersion: Self.currentTermsVersion
            )
        }
        acceptCurrentTerms()
        completeAuthentication(session: session)
        return session
    }

    func register(username: String, displayName: String, password: String) async throws -> AuthSessionDto {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let cleanUser = Self.normalizeLoginUsername(username)
        let cleanDisplay = displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        let session = try await executeWithSilentGateRefresh {
            try await engine.register(
                username: cleanUser,
                displayName: cleanDisplay.isEmpty ? cleanUser : cleanDisplay,
                password: password,
                acceptedTermsVersion: Self.currentTermsVersion
            )
        }
        acceptCurrentTerms()
        completeAuthentication(session: session)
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
        let session = try await executeWithSilentGateRefresh {
            try await engine.loginWithSavedRefreshToken(refreshToken: account.refreshToken)
        }
        completeAuthentication(session: session, existingAvatarUrl: account.avatarUrl)
        return session
    }

    func removeSavedQuickAccount(_ account: SavedAccountSlot) {
        self.savedQuickAccounts = keychain.removeSavedAccountSlot(
            userId: account.userId,
            username: account.username
        )
    }

    func invalidateSavedQuickAccountToken(_ account: SavedAccountSlot) {
        let cleared = SavedAccountSlot(
            userId: account.userId,
            username: account.username,
            displayName: account.displayName,
            avatarUrl: account.avatarUrl,
            accessToken: "",
            refreshToken: "",
            updatedAtMs: Self.currentEpochMs()
        )
        self.savedQuickAccounts = keychain.upsertSavedAccountSlot(cleared)
    }

    func biometricLogin(account: BiometricAccountEntry) async throws -> AuthSessionDto {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let challenge = try await engine.requestBiometricChallenge()
        let bioLabel = keychain.availableBiometricKind().displayName
        try await keychain.evaluateBiometrics(
            reason: "Xác thực \(bioLabel) để đăng nhập @\(account.username)"
        )
        let signatureB64 = try keychain.signBiometricChallenge(
            for: account.username,
            challengeB64: challenge.challenge
        )
        let session = try await executeWithSilentGateRefresh {
            try await engine.biometricLogin(
                username: account.username,
                challengeId: challenge.challengeId,
                signatureB64: signatureB64
            )
        }
        completeAuthentication(session: session, existingAvatarUrl: account.avatarUrl)
        return session
    }

    func enrollBiometricForCurrentUser() async throws -> Bool {
        guard let engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let snapshot = currentProfile ?? engine.getProfileSnapshot()
        let username = snapshot.username.trimmingCharacters(in: .whitespacesAndNewlines)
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
        let username = (currentProfile ?? engine.getProfileSnapshot()).username
        _ = try? await engine.deleteBiometricKey()
        if !username.isEmpty {
            self.savedBiometricAccounts = keychain.removeBiometricAccount(username: username)
        }
    }

    func isBiometricEnrolledForCurrentUser() -> Bool {
        guard let username = (currentProfile ?? engine?.getProfileSnapshot())?.username,
              !username.isEmpty else {
            return false
        }
        return savedBiometricAccounts.contains {
            $0.username.caseInsensitiveCompare(username) == .orderedSame
        }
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
        let cleanUser = Self.normalizeLoginUsername(username)
        let challenge = try await engine.requestBiometricChallenge()
        let bioLabel = keychain.availableBiometricKind().displayName
        try await keychain.evaluateBiometrics(
            reason: "Xác thực \(bioLabel) để đặt lại mật khẩu cho @\(cleanUser)"
        )
        let signatureB64 = try keychain.signBiometricChallenge(
            for: cleanUser,
            challengeB64: challenge.challenge
        )
        return try await engine.biometricResetPassword(
            username: cleanUser,
            challengeId: challenge.challengeId,
            signatureB64: signatureB64,
            newPassword: newPassword
        )
    }

    func refreshProfile() async {
        guard let engine, stage == .main else { return }
        if let profile = try? await engine.fetchMyProfile() {
            self.currentProfile = profile
            // Sync avatar & displayName into saved quick account slot
            if let existing = savedQuickAccounts.first(where: {
                $0.userId.caseInsensitiveCompare(profile.id) == .orderedSame ||
                    $0.username.caseInsensitiveCompare(profile.username) == .orderedSame
            }) {
                let updated = SavedAccountSlot(
                    userId: profile.id,
                    username: profile.username,
                    displayName: profile.displayName.isEmpty ? existing.displayName : profile.displayName,
                    avatarUrl: profile.avatarUrl ?? existing.avatarUrl,
                    accessToken: existing.accessToken,
                    refreshToken: engine.getCurrentRefreshToken() ?? existing.refreshToken,
                    updatedAtMs: Self.currentEpochMs()
                )
                self.savedQuickAccounts = keychain.upsertSavedAccountSlot(updated)
            }
        }
    }

    func logout(notice: String? = nil) {
        autoReconnectTask?.cancel()
        autoReconnectTask = nil
        fullSyncTask?.cancel()
        fullSyncTask = nil
        autoReconnectAttempt = 0
        wasPreviouslyDisconnected = false
        if let engine {
            engine.disconnectRealtimeWs()
            try? engine.logout()
        }
        keychain.clearAuthTokens()
        self.lastAuthenticatedAt = nil
        self.currentProfile = nil
        self.isAppLocked = false
        self.isLockedGracePeriod = false
        self.graceExpiresAt = nil
        self.sensitiveChangeLockedUntil = nil
        self.latestCreatedPost = nil
        self.unreadMessagesCount = 0
        self.unreadNotificationsCount = 0
        self.lastSyncErrorMessage = nil
        self.sessionExpiredNotice = notice
        self.wsState = .disconnected(endpoint: "/api/v1/ws/chat", reason: notice ?? "Đã đăng xuất")
        refreshLocalCoreState()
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
        if trimmed.hasPrefix("file://"), let localUrl = URL(string: trimmed) {
            return AVPlayerItem(asset: AVURLAsset(url: localUrl))
        }
        if let req = buildMediaRequestHeaders(for: trimmed) {
            if req.headers.isEmpty {
                return AVPlayerItem(asset: AVURLAsset(url: req.url))
            }
            let asset = AVURLAsset(url: req.url, options: ["AVURLAssetHTTPHeaderFieldsKey": req.headers])
            return AVPlayerItem(asset: asset)
        }
        guard let url = URL(string: resolveServerUrl(trimmed)) else { return nil }
        return AVPlayerItem(url: url)
    }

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

        for _ in 0..<2 {
            let auth = try engine.getMediaAuthHeaders(pathOrUrl: path)
            let signed = try engine.signZeroTrustRequest(
                method: upperMethod,
                path: path,
                body: bodyString ?? ""
            )
            guard let url = URL(string: auth.fullUrl) else {
                throw SoulLinkError.InvalidInput(reason: "URL không hợp lệ: \(auth.fullUrl)")
            }

            var request = URLRequest(url: url)
            request.httpMethod = upperMethod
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

            let (data, response) = try await URLSession.shared.data(for: request)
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
                if (try? await engine.syncServerClock()) != nil {
                    continue
                }
            }
            if (httpResp.statusCode == 401 || errCode == "ERR_TOKEN_EXPIRED") && !didRefreshToken {
                didRefreshToken = true
                if (try? await engine.refreshSessionToken()) != nil {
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
            if let offset = try? await engine.syncServerClock() {
                self.lastClockOffsetSecs = offset
                return true
            }
        }
        if lower.contains("401") || lower.contains("err_token_expired") || lower.contains("expired") {
            if (try? await engine.refreshSessionToken()) != nil {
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
        return try await engine.reactivateAccount()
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

    // MARK: - Helpers

    private func completeAuthentication(session: AuthSessionDto, existingAvatarUrl: String? = nil) {
        self.lastAuthenticatedAt = Date()
        self.sessionExpiryHandled = false
        self.sessionExpiredNotice = nil
        self.gateRequiredNotice = nil
        self.lastSyncErrorMessage = nil
        self.autoReconnectAttempt = 0
        self.wasPreviouslyDisconnected = false
        self.isLockedGracePeriod = session.isLockedGracePeriod
        self.graceExpiresAt = session.graceExpiresAt
        self.sensitiveChangeLockedUntil = session.sensitiveChangeLockedUntil ?? engine?.getSensitiveChangeLockedUntil()

        let refreshToken = engine?.getCurrentRefreshToken() ?? ""
        keychain.saveSessionTokens(
            accessToken: session.accessToken,
            refreshToken: refreshToken.isEmpty ? nil : refreshToken
        )

        let slot = SavedAccountSlot(
            userId: session.userId,
            username: session.username,
            displayName: session.displayName.isEmpty ? session.username : session.displayName,
            avatarUrl: existingAvatarUrl,
            accessToken: session.accessToken,
            refreshToken: refreshToken,
            updatedAtMs: Self.currentEpochMs()
        )
        self.savedQuickAccounts = keychain.upsertSavedAccountSlot(slot)

        refreshLocalCoreState()
        reconnectRealtimeNow(triggerFullSync: true)
    }

    private func executeWithSilentGateRefresh<T>(
        operation: () async throws -> T
    ) async throws -> T {
        do {
            return try await operation()
        } catch {
            guard Self.isGateExpiredError(error), let engine else {
                if Self.isGateRequiredOnlyError(error) {
                    requireGate(
                        reason: "Phiên Developer Gate đã hết hạn. Vui lòng nhập lại Developer Access Key."
                    )
                }
                throw error
            }

            let totalRamMb = Int64(ProcessInfo.processInfo.physicalMemory / (1024 * 1024))
            do {
                let freshGate = try await engine.refreshGateSession(
                    deviceModel: UIDevice.current.model,
                    manufacturer: "Apple",
                    androidSdk: 0,
                    totalRamMb: totalRamMb
                )
                keychain.saveGateToken(freshGate)
                return try await operation()
            } catch {
                if Self.isGateExpiredError(error) || Self.isGateRequiredOnlyError(error) {
                    requireGate(
                        reason: "Phiên Developer Gate đã hết hạn. Vui lòng nhập lại Developer Access Key."
                    )
                }
                throw error
            }
        }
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
        return String(lowered.unicodeScalars.filter { allowed.contains($0) })
    }

    static func currentEpochMs() -> Int64 {
        Int64(Date().timeIntervalSince1970 * 1000.0)
    }

    static func isGateExpiredError(_ error: Error) -> Bool {
        if let coreError = error as? SoulLinkError, case .Api(let code, let detail) = coreError {
            let upperCode = code.uppercased()
            let lowerDetail = detail.lowercased()
            return upperCode == "ERR_GATE_EXPIRED" ||
                (upperCode == "HTTP_401" && lowerDetail.contains("gate token")) ||
                (lowerDetail.contains("gate token") && (lowerDetail.contains("expired") || lowerDetail.contains("invalid")))
        }
        return false
    }

    static func isGateRequiredOnlyError(_ error: Error) -> Bool {
        if let coreError = error as? SoulLinkError {
            switch coreError {
            case .Api(let code, _):
                return code.uppercased() == "ERR_GATE_REQUIRED"
            case .InvalidInput(let reason):
                return reason.lowercased().contains("developer gate")
            default:
                return false
            }
        }
        return false
    }

    static func isTokenExpiredOrRevokedError(_ error: Error) -> Bool {
        let text = formatCoreError(error).lowercased()
        return text.contains("err_session_expired") ||
            text.contains("err_token_expired") ||
            text.contains("err_unauthorized") ||
            text.contains("http_401") ||
            text.contains("http_403") ||
            text.contains("expired") ||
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
