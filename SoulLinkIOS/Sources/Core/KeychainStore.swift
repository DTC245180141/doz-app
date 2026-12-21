import CryptoKit
import Foundation
import LocalAuthentication
import Security

struct SavedAccountSlot: Codable, Identifiable, Equatable {
    let userId: String
    /// Public `@handle` (or fallback username returned by backend).
    let username: String
    /// Private login username (`^[a-z0-9]{3,32}$`), distinct from public `@handle`.
    let loginUsername: String?
    let displayName: String
    let avatarUrl: String?
    let isVerifiedRealUser: Bool
    let accessToken: String
    let refreshToken: String
    let updatedAtMs: Int64

    var id: String {
        userId.isEmpty ? username.lowercased() : userId.lowercased()
    }

    init(
        userId: String,
        username: String,
        loginUsername: String? = nil,
        displayName: String,
        avatarUrl: String?,
        isVerifiedRealUser: Bool = false,
        accessToken: String,
        refreshToken: String,
        updatedAtMs: Int64
    ) {
        self.userId = userId
        self.username = username
        let cleanLogin = loginUsername?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        self.loginUsername = (cleanLogin?.isEmpty == false) ? cleanLogin : nil
        self.displayName = displayName
        self.avatarUrl = avatarUrl
        self.isVerifiedRealUser = isVerifiedRealUser
        self.accessToken = accessToken
        self.refreshToken = refreshToken
        self.updatedAtMs = updatedAtMs
    }

    private enum CodingKeys: String, CodingKey {
        case userId
        case username
        case loginUsername
        case displayName
        case avatarUrl
        case isVerifiedRealUser
        case accessToken
        case refreshToken
        case updatedAtMs
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.userId = try c.decodeIfPresent(String.self, forKey: .userId) ?? ""
        self.username = try c.decodeIfPresent(String.self, forKey: .username) ?? ""
        let rawLogin = try c.decodeIfPresent(String.self, forKey: .loginUsername)?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
        self.loginUsername = (rawLogin?.isEmpty == false) ? rawLogin : nil
        self.displayName = try c.decodeIfPresent(String.self, forKey: .displayName) ?? self.username
        self.avatarUrl = try c.decodeIfPresent(String.self, forKey: .avatarUrl)
        self.isVerifiedRealUser = try c.decodeIfPresent(Bool.self, forKey: .isVerifiedRealUser) ?? false
        self.accessToken = try c.decodeIfPresent(String.self, forKey: .accessToken) ?? ""
        self.refreshToken = try c.decodeIfPresent(String.self, forKey: .refreshToken) ?? ""
        self.updatedAtMs = try c.decodeIfPresent(Int64.self, forKey: .updatedAtMs) ?? 0
    }
}

struct BiometricAccountEntry: Codable, Identifiable, Equatable {
    let username: String
    let displayName: String
    let avatarUrl: String?
    let enrolledAtMs: Int64

    var id: String {
        username.lowercased()
    }
}

enum DeviceBiometricKind {
    case faceID
    case touchID
    case none

    var displayName: String {
        switch self {
        case .faceID:
            return "Face ID"
        case .touchID:
            return "Touch ID"
        case .none:
            return "Sinh trắc học"
        }
    }

    var systemImageName: String {
        switch self {
        case .faceID:
            return "faceid"
        case .touchID:
            return "touchid"
        case .none:
            return "lock.shield"
        }
    }
}

enum KeychainStoreError: LocalizedError {
    case encodingFailed
    case keyGenerationFailed(String)
    case keyNotFound
    case signingFailed(String)
    case biometricUnavailable(String)
    case biometricCancelled
    case biometricFailed(String)

    var errorDescription: String? {
        switch self {
        case .encodingFailed:
            return "Không thể mã hóa dữ liệu bảo mật."
        case .keyGenerationFailed(let detail):
            return "Không thể tạo khóa sinh trắc học trên thiết bị: \(detail)"
        case .keyNotFound:
            return "Không tìm thấy khóa sinh trắc học trên thiết bị. Vui lòng đăng nhập bằng mật khẩu."
        case .signingFailed(let detail):
            return "Ký thử thách sinh trắc học thất bại: \(detail)"
        case .biometricUnavailable(let detail):
            return detail
        case .biometricCancelled:
            return "Đã hủy xác thực sinh trắc học."
        case .biometricFailed(let detail):
            return detail
        }
    }
}

/// Device-bound iOS Keychain storage for session tokens, persistent device fingerprint,
/// biometric secrets / ECDSA P-256 signing keys, saved quick-login slots, and app lock PIN.
final class KeychainStore: @unchecked Sendable {
    static let shared = KeychainStore()

    private let service = "com.doffzuck.ios.keychain"
    private let biometricKeyTagPrefix = "com.doffzuck.ios.biometric.p256."
    private let biometricSecretPrefix = "biometric.secret."
    private let pinSaltPrefix = "doffzuck:ios:pin:v1:"

    private enum AccountKey {
        static let deviceFingerprint = "device.fingerprint"
        static let gateToken = "session.gate_token"
        static let accessToken = "session.access_token"
        static let refreshToken = "session.refresh_token"
        static let appPinHash = "security.app_pin_hash"
        static let savedAccounts = "auth.saved_account_slots"
        static let biometricAccounts = "auth.biometric_accounts"
        static let chatBackupKeyPrefix = "chat.backup.passphrase."
        static let apnsDeviceToken = "push.apns_device_token"
        static let voipPushToken = "push.voip_device_token"
    }

    /// Standard ASN.1 DER SubjectPublicKeyInfo prefix for uncompressed ECDSA P-256 (secp256r1) public key (65 bytes).
    private static let ecP256SpkiHeader: [UInt8] = [
        0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2A, 0x86,
        0x48, 0xCE, 0x3D, 0x02, 0x01, 0x06, 0x08, 0x2A,
        0x86, 0x48, 0xCE, 0x3D, 0x03, 0x01, 0x07, 0x03,
        0x42, 0x00,
    ]

    private let lock = NSLock()

    private init() {}

    // MARK: - Device Fingerprint (Fixed per iOS device)

    func loadOrCreateDeviceFingerprint(vendorIdentifier: String? = nil) -> String {
        lock.lock()
        defer { lock.unlock() }

        if let existing = loadStringUnlocked(for: AccountKey.deviceFingerprint),
           !existing.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return existing
        }

        let trimmedVendor = vendorIdentifier?.trimmingCharacters(in: .whitespacesAndNewlines)
        let candidate = (trimmedVendor?.isEmpty == false ? trimmedVendor : nil) ?? UUID().uuidString
        let fingerprint = "ios-\(candidate.lowercased())"
        saveStringUnlocked(fingerprint, for: AccountKey.deviceFingerprint)
        return fingerprint
    }

    // MARK: - Session Tokens

    func saveSessionTokens(accessToken: String?, refreshToken: String?, gateToken: String? = nil) {
        lock.lock()
        defer { lock.unlock() }

        if let access = accessToken?.trimmingCharacters(in: .whitespacesAndNewlines), !access.isEmpty {
            saveStringUnlocked(access, for: AccountKey.accessToken)
        }
        if let refresh = refreshToken?.trimmingCharacters(in: .whitespacesAndNewlines), !refresh.isEmpty {
            saveStringUnlocked(refresh, for: AccountKey.refreshToken)
        }
        if let gate = gateToken?.trimmingCharacters(in: .whitespacesAndNewlines), !gate.isEmpty {
            saveStringUnlocked(gate, for: AccountKey.gateToken)
        }
    }

    func saveGateToken(_ token: String) {
        let clean = token.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        lock.lock()
        defer { lock.unlock() }
        saveStringUnlocked(clean, for: AccountKey.gateToken)
    }

    func loadAccessToken() -> String? {
        lock.lock()
        defer { lock.unlock() }
        return loadStringUnlocked(for: AccountKey.accessToken)
    }

    func loadRefreshToken() -> String? {
        lock.lock()
        defer { lock.unlock() }
        return loadStringUnlocked(for: AccountKey.refreshToken)
    }

    func loadGateToken() -> String? {
        lock.lock()
        defer { lock.unlock() }
        return loadStringUnlocked(for: AccountKey.gateToken)
    }

    func clearAuthTokens() {
        lock.lock()
        defer { lock.unlock() }
        deleteUnlocked(for: AccountKey.accessToken)
        deleteUnlocked(for: AccountKey.refreshToken)
    }

    func clearGateToken() {
        lock.lock()
        defer { lock.unlock() }
        deleteUnlocked(for: AccountKey.gateToken)
    }

    // MARK: - App Lock PIN

    func saveAppPin(_ pin: String) {
        let clean = pin.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        let digestHex = hashPin(clean)
        lock.lock()
        defer { lock.unlock() }
        saveStringUnlocked(digestHex, for: AccountKey.appPinHash)
    }

    func hasStoredAppPin() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        guard let stored = loadStringUnlocked(for: AccountKey.appPinHash) else { return false }
        return !stored.isEmpty
    }

    func verifyStoredAppPin(_ pin: String) -> Bool {
        let clean = pin.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return false }
        lock.lock()
        let stored = loadStringUnlocked(for: AccountKey.appPinHash)
        lock.unlock()
        guard let stored, !stored.isEmpty else { return false }
        return constantTimeEqual(hashPin(clean), stored)
    }

    func clearAppPin() {
        lock.lock()
        defer { lock.unlock() }
        deleteUnlocked(for: AccountKey.appPinHash)
    }

    // MARK: - Cloud Chat Backup Key (AES-GCM local encryption before upload)

    func saveChatBackupPassphrase(_ passphrase: String, for userId: String) {
        let key = AccountKey.chatBackupKeyPrefix + normalizeUsername(userId.isEmpty ? "default" : userId)
        lock.lock()
        defer { lock.unlock() }
        saveStringUnlocked(passphrase, for: key)
    }

    func loadChatBackupPassphrase(for userId: String) -> String? {
        let key = AccountKey.chatBackupKeyPrefix + normalizeUsername(userId.isEmpty ? "default" : userId)
        lock.lock()
        defer { lock.unlock() }
        return loadStringUnlocked(for: key)
    }

    func hasChatBackupPassphrase(for userId: String) -> Bool {
        guard let value = loadChatBackupPassphrase(for: userId) else { return false }
        return !value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    func encryptCloudBackupMessage(plaintext: String, userId: String) -> (ciphertextB64: String, nonceB64: String)? {
        guard let passphrase = loadChatBackupPassphrase(for: userId), !passphrase.isEmpty else {
            return nil
        }
        let keyMaterial = SHA256.hash(data: Data("doffzuck:cloud:\(userId):\(passphrase)".utf8))
        let symmetricKey = SymmetricKey(data: keyMaterial)
        let nonce = AES.GCM.Nonce()
        guard let sealed = try? AES.GCM.seal(Data(plaintext.utf8), using: symmetricKey, nonce: nonce),
              let combined = sealed.combined else {
            return nil
        }
        return (combined.base64EncodedString(), Data(nonce).base64EncodedString())
    }

    func deriveChatBackupSaltAndVerifier(passphrase: String, userId: String) -> (saltB64: String, verifierHex: String) {
        var saltBytes = [UInt8](repeating: 0, count: 16)
        _ = SecRandomCopyBytes(kSecRandomDefault, saltBytes.count, &saltBytes)
        let saltB64 = Data(saltBytes).base64EncodedString()
        let digest = SHA256.hash(data: Data("doffzuck:verifier:\(userId):\(saltB64):\(passphrase)".utf8))
        let verifierHex = digest.map { String(format: "%02x", $0) }.joined()
        return (saltB64, verifierHex)
    }

    // MARK: - Saved Quick-Login Accounts (Max 3 per device)

    static let maxSavedAccountSlots = 3

    func loadSavedAccountSlots() -> [SavedAccountSlot] {
        lock.lock()
        defer { lock.unlock() }
        return normalizeSavedSlots(loadRawSavedSlotsUnlocked())
    }

    @discardableResult
    func upsertSavedAccountSlot(_ slot: SavedAccountSlot) -> [SavedAccountSlot] {
        lock.lock()
        defer { lock.unlock() }
        var slots = loadRawSavedSlotsUnlocked()

        let existing = slots.first { isSameSlot($0, userId: slot.userId, username: slot.username) }
        slots.removeAll { isSameSlot($0, userId: slot.userId, username: slot.username) }

        let mergedLogin = slot.loginUsername ?? existing?.loginUsername
        let mergedAvatar = (slot.avatarUrl?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
            ? slot.avatarUrl
            : existing?.avatarUrl
        let mergedAccess = slot.accessToken.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? (existing?.accessToken ?? "")
            : slot.accessToken
        let mergedRefresh = slot.refreshToken.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? (existing?.refreshToken ?? "")
            : slot.refreshToken

        let merged = SavedAccountSlot(
            userId: slot.userId.isEmpty ? (existing?.userId ?? "") : slot.userId,
            username: slot.username.isEmpty ? (existing?.username ?? "") : slot.username,
            loginUsername: mergedLogin,
            displayName: slot.displayName.isEmpty ? (existing?.displayName ?? slot.username) : slot.displayName,
            avatarUrl: mergedAvatar,
            isVerifiedRealUser: slot.isVerifiedRealUser,
            accessToken: mergedAccess,
            refreshToken: mergedRefresh,
            updatedAtMs: slot.updatedAtMs
        )
        slots.insert(merged, at: 0)
        let normalized = normalizeSavedSlots(slots)
        if let encoded = try? JSONEncoder().encode(normalized) {
            saveDataUnlocked(encoded, for: AccountKey.savedAccounts)
        }
        return normalized
    }

    @discardableResult
    func clearSavedAccountSlotTokens(userId: String, username: String) -> [SavedAccountSlot] {
        lock.lock()
        defer { lock.unlock() }
        var slots = loadRawSavedSlotsUnlocked()
        slots = slots.map { item in
            guard isSameSlot(item, userId: userId, username: username) else { return item }
            return SavedAccountSlot(
                userId: item.userId,
                username: item.username,
                loginUsername: item.loginUsername,
                displayName: item.displayName,
                avatarUrl: item.avatarUrl,
                isVerifiedRealUser: item.isVerifiedRealUser,
                accessToken: "",
                refreshToken: "",
                updatedAtMs: item.updatedAtMs
            )
        }
        let normalized = normalizeSavedSlots(slots)
        if let encoded = try? JSONEncoder().encode(normalized) {
            saveDataUnlocked(encoded, for: AccountKey.savedAccounts)
        }
        return normalized
    }

    @discardableResult
    func clearAllSavedAccountSlotTokens() -> [SavedAccountSlot] {
        lock.lock()
        defer { lock.unlock() }
        let slots = loadRawSavedSlotsUnlocked().map { item in
            SavedAccountSlot(
                userId: item.userId,
                username: item.username,
                loginUsername: item.loginUsername,
                displayName: item.displayName,
                avatarUrl: item.avatarUrl,
                isVerifiedRealUser: item.isVerifiedRealUser,
                accessToken: "",
                refreshToken: "",
                updatedAtMs: item.updatedAtMs
            )
        }
        let normalized = normalizeSavedSlots(slots)
        if let encoded = try? JSONEncoder().encode(normalized) {
            saveDataUnlocked(encoded, for: AccountKey.savedAccounts)
        }
        return normalized
    }

    @discardableResult
    func removeSavedAccountSlot(userId: String, username: String) -> [SavedAccountSlot] {
        lock.lock()
        defer { lock.unlock() }
        var slots = loadRawSavedSlotsUnlocked()
        slots.removeAll { isSameSlot($0, userId: userId, username: username) }
        let normalized = normalizeSavedSlots(slots)
        if let encoded = try? JSONEncoder().encode(normalized) {
            saveDataUnlocked(encoded, for: AccountKey.savedAccounts)
        }
        return normalized
    }

    private func loadRawSavedSlotsUnlocked() -> [SavedAccountSlot] {
        guard let data = loadDataUnlocked(for: AccountKey.savedAccounts) else { return [] }
        return (try? JSONDecoder().decode([SavedAccountSlot].self, from: data)) ?? []
    }

    private func isSameSlot(_ existing: SavedAccountSlot, userId: String, username: String) -> Bool {
        let cleanUserId = userId.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanUsername = username.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if !cleanUserId.isEmpty && !existing.userId.isEmpty &&
            existing.userId.caseInsensitiveCompare(cleanUserId) == .orderedSame {
            return true
        }
        if !cleanUsername.isEmpty && existing.username.lowercased() == cleanUsername {
            return true
        }
        if !cleanUsername.isEmpty && existing.loginUsername?.lowercased() == cleanUsername {
            return true
        }
        return false
    }

    private func normalizeSavedSlots(_ raw: [SavedAccountSlot]) -> [SavedAccountSlot] {
        var seen: Set<String> = []
        let sorted = raw.sorted { $0.updatedAtMs > $1.updatedAtMs }
        var result: [SavedAccountSlot] = []
        for slot in sorted {
            let key = slot.id
            guard !key.isEmpty, seen.insert(key).inserted else { continue }
            result.append(slot)
            if result.count >= Self.maxSavedAccountSlots {
                break
            }
        }
        return result
    }

    // MARK: - Biometric Secret & ECDSA P-256 Keypair

    func saveBiometricSecret(_ secret: String, for username: String) {
        let normalized = normalizeUsername(username)
        guard !normalized.isEmpty else { return }
        lock.lock()
        defer { lock.unlock() }
        saveStringUnlocked(secret, for: biometricSecretPrefix + normalized)
    }

    func loadBiometricSecret(for username: String) -> String? {
        let normalized = normalizeUsername(username)
        guard !normalized.isEmpty else { return nil }
        lock.lock()
        defer { lock.unlock() }
        return loadStringUnlocked(for: biometricSecretPrefix + normalized)
    }

    func deleteBiometricSecret(for username: String) {
        let normalized = normalizeUsername(username)
        guard !normalized.isEmpty else { return }
        lock.lock()
        defer { lock.unlock() }
        deleteUnlocked(for: biometricSecretPrefix + normalized)
    }

    // MARK: - APNs & VoIP PushKit Tokens

    func saveApnsToken(_ token: String) {
        let clean = token.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        lock.lock()
        defer { lock.unlock() }
        saveStringUnlocked(clean, for: AccountKey.apnsDeviceToken)
    }

    func loadApnsToken() -> String? {
        lock.lock()
        defer { lock.unlock() }
        return loadStringUnlocked(for: AccountKey.apnsDeviceToken)
    }

    func saveVoipPushToken(_ token: String) {
        let clean = token.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        lock.lock()
        defer { lock.unlock() }
        saveStringUnlocked(clean, for: AccountKey.voipPushToken)
    }

    func loadVoipPushToken() -> String? {
        lock.lock()
        defer { lock.unlock() }
        return loadStringUnlocked(for: AccountKey.voipPushToken)
    }

    func availableBiometricKind() -> DeviceBiometricKind {
        let context = LAContext()
        var authError: NSError?
        guard context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &authError) else {
            return .none
        }
        switch context.biometryType {
        case .faceID:
            return .faceID
        case .touchID:
            return .touchID
        default:
            return .none
        }
    }

    func evaluateBiometrics(reason: String) async throws {
        let context = LAContext()
        context.localizedCancelTitle = "Hủy"
        var canEvalError: NSError?
        guard context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &canEvalError) else {
            let message = canEvalError?.localizedDescription
                ?? "Thiết bị chưa bật Face ID / Touch ID hoặc không hỗ trợ sinh trắc học."
            throw KeychainStoreError.biometricUnavailable(message)
        }

        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            context.evaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, localizedReason: reason) { success, evalError in
                if success {
                    continuation.resume(returning: ())
                    return
                }
                if let laError = evalError as? LAError {
                    switch laError.code {
                    case .userCancel, .systemCancel, .appCancel:
                        continuation.resume(throwing: KeychainStoreError.biometricCancelled)
                    case .biometryLockout:
                        continuation.resume(
                            throwing: KeychainStoreError.biometricFailed(
                                "Sinh trắc học tạm khóa do thử sai nhiều lần. Vui lòng dùng mật khẩu hoặc mã PIN."
                            )
                        )
                    default:
                        continuation.resume(
                            throwing: KeychainStoreError.biometricFailed(laError.localizedDescription)
                        )
                    }
                } else {
                    continuation.resume(
                        throwing: KeychainStoreError.biometricFailed(
                            evalError?.localizedDescription ?? "Xác thực sinh trắc học thất bại."
                        )
                    )
                }
            }
        }
    }

    func generateBiometricKeyPair(for username: String) throws -> String {
        let normalized = normalizeUsername(username)
        guard !normalized.isEmpty else {
            throw KeychainStoreError.keyGenerationFailed("Tên đăng nhập không hợp lệ.")
        }

        deleteBiometricKey(for: normalized)

        guard let tagData = (biometricKeyTagPrefix + normalized).data(using: .utf8) else {
            throw KeychainStoreError.encodingFailed
        }

        let attributes: [String: Any] = [
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrKeySizeInBits as String: 256,
            kSecPrivateKeyAttrs as String: [
                kSecAttrIsPermanent as String: true,
                kSecAttrApplicationTag as String: tagData,
                kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
            ],
        ]

        var cfError: Unmanaged<CFError>?
        guard let privateKey = SecKeyCreateRandomKey(attributes as CFDictionary, &cfError) else {
            let detail = cfError?.takeRetainedValue().localizedDescription ?? "SecKeyCreateRandomKey failed"
            throw KeychainStoreError.keyGenerationFailed(detail)
        }

        guard let publicKey = SecKeyCopyPublicKey(privateKey),
              let rawPublicKey = SecKeyCopyExternalRepresentation(publicKey, &cfError) as Data? else {
            let detail = cfError?.takeRetainedValue().localizedDescription ?? "SecKeyCopyExternalRepresentation failed"
            deleteBiometricKey(for: normalized)
            throw KeychainStoreError.keyGenerationFailed(detail)
        }

        var spkiData = Data(Self.ecP256SpkiHeader)
        spkiData.append(rawPublicKey)
        let spkiB64 = spkiData.base64EncodedString()
        saveBiometricSecret(spkiB64, for: normalized)
        return spkiB64
    }

    func hasBiometricKey(for username: String) -> Bool {
        return loadPrivateSecKey(for: username) != nil
    }

    func deleteBiometricKey(for username: String) {
        let normalized = normalizeUsername(username)
        guard !normalized.isEmpty,
              let tagData = (biometricKeyTagPrefix + normalized).data(using: .utf8) else {
            return
        }
        let query: [String: Any] = [
            kSecClass as String: kSecClassKey,
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrApplicationTag as String: tagData,
        ]
        SecItemDelete(query as CFDictionary)
        deleteBiometricSecret(for: normalized)
    }

    func signBiometricChallenge(for username: String, challengeB64: String) throws -> String {
        guard let privateKey = loadPrivateSecKey(for: username) else {
            throw KeychainStoreError.keyNotFound
        }
        guard let challengeData = Data(base64Encoded: challengeB64.trimmingCharacters(in: .whitespacesAndNewlines)) else {
            throw KeychainStoreError.signingFailed("Dữ liệu thử thách không hợp lệ.")
        }

        var cfError: Unmanaged<CFError>?
        guard let signatureData = SecKeyCreateSignature(
            privateKey,
            .ecdsaSignatureMessageX962SHA256,
            challengeData as CFData,
            &cfError
        ) as Data? else {
            let detail = cfError?.takeRetainedValue().localizedDescription ?? "SecKeyCreateSignature failed"
            throw KeychainStoreError.signingFailed(detail)
        }
        return signatureData.base64EncodedString()
    }

    func loadBiometricAccounts() -> [BiometricAccountEntry] {
        lock.lock()
        let raw = loadDataUnlocked(for: AccountKey.biometricAccounts)
        lock.unlock()
        guard let raw,
              let decoded = try? JSONDecoder().decode([BiometricAccountEntry].self, from: raw) else {
            return []
        }
        return decoded.filter { hasBiometricKey(for: $0.username) }
    }

    @discardableResult
    func upsertBiometricAccount(_ entry: BiometricAccountEntry) -> [BiometricAccountEntry] {
        let normalized = normalizeUsername(entry.username)
        guard !normalized.isEmpty else { return loadBiometricAccounts() }

        lock.lock()
        defer { lock.unlock() }
        var list: [BiometricAccountEntry] = {
            guard let raw = loadDataUnlocked(for: AccountKey.biometricAccounts) else { return [] }
            return (try? JSONDecoder().decode([BiometricAccountEntry].self, from: raw)) ?? []
        }()
        list.removeAll { $0.username.caseInsensitiveCompare(normalized) == .orderedSame }
        let cleanEntry = BiometricAccountEntry(
            username: normalized,
            displayName: entry.displayName.isEmpty ? normalized : entry.displayName,
            avatarUrl: entry.avatarUrl,
            enrolledAtMs: entry.enrolledAtMs
        )
        list.insert(cleanEntry, at: 0)
        if let encoded = try? JSONEncoder().encode(list) {
            saveDataUnlocked(encoded, for: AccountKey.biometricAccounts)
        }
        return list.filter { hasBiometricKey(for: $0.username) }
    }

    @discardableResult
    func removeBiometricAccount(username: String) -> [BiometricAccountEntry] {
        let normalized = normalizeUsername(username)
        deleteBiometricKey(for: normalized)

        lock.lock()
        defer { lock.unlock() }
        var list: [BiometricAccountEntry] = {
            guard let raw = loadDataUnlocked(for: AccountKey.biometricAccounts) else { return [] }
            return (try? JSONDecoder().decode([BiometricAccountEntry].self, from: raw)) ?? []
        }()
        list.removeAll { $0.username.caseInsensitiveCompare(normalized) == .orderedSame }
        if let encoded = try? JSONEncoder().encode(list) {
            saveDataUnlocked(encoded, for: AccountKey.biometricAccounts)
        }
        return list.filter { hasBiometricKey(for: $0.username) }
    }

    @discardableResult
    func migrateBiometricAccount(from oldUsername: String, to newUsername: String) -> [BiometricAccountEntry] {
        let oldNorm = normalizeUsername(oldUsername)
        let newNorm = normalizeUsername(newUsername)
        guard !oldNorm.isEmpty, !newNorm.isEmpty,
              oldNorm.caseInsensitiveCompare(newNorm) != .orderedSame else {
            return loadBiometricAccounts()
        }

        if let oldTag = (biometricKeyTagPrefix + oldNorm).data(using: .utf8),
           let newTag = (biometricKeyTagPrefix + newNorm).data(using: .utf8) {
            let query: [String: Any] = [
                kSecClass as String: kSecClassKey,
                kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
                kSecAttrApplicationTag as String: oldTag,
                kSecAttrKeyClass as String: kSecAttrKeyClassPrivate,
            ]
            SecItemUpdate(query as CFDictionary, [kSecAttrApplicationTag as String: newTag] as CFDictionary)
        }

        if let secret = loadBiometricSecret(for: oldNorm) {
            saveBiometricSecret(secret, for: newNorm)
            deleteBiometricSecret(for: oldNorm)
        }

        lock.lock()
        defer { lock.unlock() }
        var list: [BiometricAccountEntry] = {
            guard let raw = loadDataUnlocked(for: AccountKey.biometricAccounts) else { return [] }
            return (try? JSONDecoder().decode([BiometricAccountEntry].self, from: raw)) ?? []
        }()
        if let idx = list.firstIndex(where: { $0.username.caseInsensitiveCompare(oldNorm) == .orderedSame }) {
            let old = list[idx]
            list.removeAll { $0.username.caseInsensitiveCompare(newNorm) == .orderedSame }
            let migrated = BiometricAccountEntry(
                username: newNorm,
                displayName: old.displayName,
                avatarUrl: old.avatarUrl,
                enrolledAtMs: old.enrolledAtMs
            )
            list.insert(migrated, at: min(idx, list.count))
            if let encoded = try? JSONEncoder().encode(list) {
                saveDataUnlocked(encoded, for: AccountKey.biometricAccounts)
            }
        }
        return list.filter { hasBiometricKey(for: $0.username) }
    }

    // MARK: - Private Keychain Helpers

    private func loadPrivateSecKey(for username: String) -> SecKey? {
        let normalized = normalizeUsername(username)
        guard !normalized.isEmpty,
              let tagData = (biometricKeyTagPrefix + normalized).data(using: .utf8) else {
            return nil
        }
        let query: [String: Any] = [
            kSecClass as String: kSecClassKey,
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrApplicationTag as String: tagData,
            kSecAttrKeyClass as String: kSecAttrKeyClassPrivate,
            kSecReturnRef as String: true,
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        guard status == errSecSuccess, let item, CFGetTypeID(item) == SecKeyGetTypeID() else {
            return nil
        }
        let secKey: SecKey? = item as? SecKey
        return secKey
    }

    private func normalizeUsername(_ raw: String) -> String {
        raw.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "@", with: "")
            .lowercased()
    }

    private func hashPin(_ pin: String) -> String {
        let data = Data((pinSaltPrefix + pin).utf8)
        let digest = SHA256.hash(data: data)
        return digest.map { String(format: "%02x", $0) }.joined()
    }

    private func constantTimeEqual(_ lhs: String, _ rhs: String) -> Bool {
        let a = Array(lhs.utf8)
        let b = Array(rhs.utf8)
        guard a.count == b.count else { return false }
        var diff: UInt8 = 0
        for i in 0..<a.count {
            diff |= a[i] ^ b[i]
        }
        return diff == 0
    }

    private func saveStringUnlocked(_ value: String, for account: String) {
        guard let data = value.data(using: .utf8) else { return }
        saveDataUnlocked(data, for: account)
    }

    private func loadStringUnlocked(for account: String) -> String? {
        guard let data = loadDataUnlocked(for: account) else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private func saveDataUnlocked(_ data: Data, for account: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        let attributesToUpdate: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let updateStatus = SecItemUpdate(query as CFDictionary, attributesToUpdate as CFDictionary)
        if updateStatus == errSecItemNotFound {
            var addQuery = query
            addQuery[kSecValueData as String] = data
            addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            SecItemAdd(addQuery as CFDictionary, nil)
        }
    }

    private func loadDataUnlocked(for account: String) -> Data? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess else { return nil }
        return result as? Data
    }

    private func deleteUnlocked(for account: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        SecItemDelete(query as CFDictionary)
    }
}
