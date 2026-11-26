import CryptoKit
import Foundation
import LocalAuthentication
import Security

struct SavedAccountSlot: Codable, Identifiable, Equatable {
    let userId: String
    let username: String
    let displayName: String
    let avatarUrl: String?
    let accessToken: String
    let refreshToken: String
    let updatedAtMs: Int64

    var id: String {
        userId.isEmpty ? username.lowercased() : userId.lowercased()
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

    // MARK: - Saved Quick-Login Accounts

    func loadSavedAccountSlots() -> [SavedAccountSlot] {
        lock.lock()
        defer { lock.unlock() }
        guard let data = loadDataUnlocked(for: AccountKey.savedAccounts) else { return [] }
        return (try? JSONDecoder().decode([SavedAccountSlot].self, from: data)) ?? []
    }

    @discardableResult
    func upsertSavedAccountSlot(_ slot: SavedAccountSlot) -> [SavedAccountSlot] {
        lock.lock()
        defer { lock.unlock() }
        var slots: [SavedAccountSlot] = {
            guard let data = loadDataUnlocked(for: AccountKey.savedAccounts) else { return [] }
            return (try? JSONDecoder().decode([SavedAccountSlot].self, from: data)) ?? []
        }()

        slots.removeAll { existing in
            (!slot.userId.isEmpty && existing.userId.caseInsensitiveCompare(slot.userId) == .orderedSame) ||
                existing.username.caseInsensitiveCompare(slot.username) == .orderedSame
        }
        slots.insert(slot, at: 0)
        if slots.count > 5 {
            slots = Array(slots.prefix(5))
        }
        if let encoded = try? JSONEncoder().encode(slots) {
            saveDataUnlocked(encoded, for: AccountKey.savedAccounts)
        }
        return slots
    }

    @discardableResult
    func removeSavedAccountSlot(userId: String, username: String) -> [SavedAccountSlot] {
        lock.lock()
        defer { lock.unlock() }
        var slots: [SavedAccountSlot] = {
            guard let data = loadDataUnlocked(for: AccountKey.savedAccounts) else { return [] }
            return (try? JSONDecoder().decode([SavedAccountSlot].self, from: data)) ?? []
        }()
        slots.removeAll { existing in
            (!userId.isEmpty && existing.userId.caseInsensitiveCompare(userId) == .orderedSame) ||
                existing.username.caseInsensitiveCompare(username) == .orderedSame
        }
        if let encoded = try? JSONEncoder().encode(slots) {
            saveDataUnlocked(encoded, for: AccountKey.savedAccounts)
        }
        return slots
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
        return (item as! SecKey)
    }

    private func normalizeUsername(_ raw: String) -> String {
        raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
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
