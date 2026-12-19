import SwiftUI

struct AuthView: View {
    @EnvironmentObject private var engineManager: EngineManager

    @State private var isRegisterMode: Bool = false
    @State private var usernameInput: String = ""
    @State private var displayNameInput: String = ""
    @State private var passwordInput: String = ""
    @State private var isPasswordVisible: Bool = false

    @State private var termsAccepted: Bool = false
    @State private var showTermsSheet: Bool = false
    @State private var showForgotPasswordSheet: Bool = false
    @State private var showServerConfigSheet: Bool = false

    @State private var isLoading: Bool = false
    @State private var errorMessage: String?
    @State private var quickLoginNotice: String?
    @State private var biometricNotice: String?
    @State private var geoLockAlertMessage: String?
    @State private var violationLockInfo: ViolationLockInfo?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 18) {
                    headerSection

                    if let sessionNotice = engineManager.sessionExpiredNotice, !sessionNotice.isEmpty {
                        bannerView(text: sessionNotice, color: AppPalette.warning, bg: AppPalette.warningSoft)
                    }

                    if !isRegisterMode && !engineManager.savedQuickAccounts.isEmpty {
                        savedAccountsSection
                    }

                    if !isRegisterMode && !engineManager.savedBiometricAccounts.isEmpty {
                        biometricAccountsSection
                    }

                    credentialsCard
                    footerActionsSection
                }
                .frame(maxWidth: .infinity)
                .padding(.horizontal, 20)
                .padding(.vertical, 24)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background {
                MeyinLuminousBackground(darkScrimOpacity: 0.52, lightScrimOpacity: 0.25)
            }
            .navigationBarTitleDisplayMode(.inline)
            .onAppear {
                if engineManager.hasAcceptedCurrentTerms {
                    termsAccepted = true
                }
                if let prefill = engineManager.consumePendingLoginUsernamePrefill(), !prefill.isEmpty {
                    usernameInput = prefill
                }
            }
            .sheet(isPresented: $showForgotPasswordSheet) {
                ForgotPasswordSheet(initialUsername: usernameInput)
                    .environmentObject(engineManager)
            }
            .sheet(isPresented: $showServerConfigSheet) {
                ServerUrlConfigSheet()
                    .environmentObject(engineManager)
            }
            .sheet(isPresented: $showTermsSheet) {
                TermsSummarySheet {
                    termsAccepted = true
                    showTermsSheet = false
                }
            }
            .alert("Tài khoản tạm khóa bảo mật (24h)", isPresented: Binding(
                get: { geoLockAlertMessage != nil },
                set: { if !$0 { geoLockAlertMessage = nil } }
            )) {
                Button("Đã hiểu", role: .cancel) {
                    geoLockAlertMessage = nil
                }
            } message: {
                Text(geoLockAlertMessage ?? "")
            }
            .sheet(item: $violationLockInfo) { info in
                ViolationLockAppealSheet(info: info)
                    .environmentObject(engineManager)
            }
        }
    }

    // MARK: - Sections

    private var headerSection: some View {
        VStack(spacing: 8) {
            ZStack {
                Circle()
                    .fill(AppPalette.primarySoft)
                    .frame(width: 64, height: 64)
                Image(systemName: "lock.shield.fill")
                    .font(.system(size: 28, weight: .semibold))
                    .foregroundColor(AppPalette.primary)
            }
            Text(isRegisterMode ? "Tạo tài khoản Meyin" : "Đăng nhập Meyin")
                .font(.title2.bold())
                .foregroundColor(AppPalette.textPrimary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
            Text("Khóa E2EE X25519 đã sẵn sàng trên thiết bị iOS")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity)
    }

    private var savedAccountsSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Tài khoản đã lưu trên thiết bị (\(engineManager.savedQuickAccounts.count)/\(KeychainStore.maxSavedAccountSlots))")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
            }

            ForEach(engineManager.savedQuickAccounts) { account in
                let displayLabel = account.displayName.isEmpty ? account.username : account.displayName
                let needsReauth = account.refreshToken.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                HStack(spacing: 12) {
                    Button {
                        HapticFeedback.light()
                        Task { await handleQuickLogin(account) }
                    } label: {
                        HStack(spacing: 12) {
                            AvatarCircleView(
                                avatarUrl: account.avatarUrl,
                                displayName: displayLabel,
                                size: 40
                            )
                            VStack(alignment: .leading, spacing: 2) {
                                HStack(spacing: 5) {
                                    Text(displayLabel)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundColor(AppPalette.textPrimary)
                                        .lineLimit(1)
                                    if account.isVerifiedRealUser {
                                        VerifiedRealUserStarBadge(compact: true)
                                    }
                                }
                                Text(needsReauth ? "@\(account.username) · Cần nhập lại mật khẩu" : "@\(account.username)")
                                    .font(.caption)
                                    .foregroundColor(needsReauth ? AppPalette.warning : AppPalette.textSecondary)
                                    .lineLimit(1)
                            }
                            Spacer()
                            Image(systemName: needsReauth ? "key.fill" : "arrow.right.circle.fill")
                                .font(.title3)
                                .foregroundColor(needsReauth ? AppPalette.warning : AppPalette.primary)
                        }
                    }
                    .disabled(isLoading)

                    Button {
                        HapticFeedback.light()
                        engineManager.removeSavedQuickAccount(account)
                    } label: {
                        Image(systemName: "xmark")
                            .font(.caption.bold())
                            .foregroundColor(AppPalette.textSecondary)
                            .padding(8)
                    }
                    .disabled(isLoading)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            }

            if let quickLoginNotice, !quickLoginNotice.isEmpty {
                Text(quickLoginNotice)
                    .font(.caption)
                    .foregroundColor(AppPalette.danger)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .solidCard()
    }

    private var biometricAccountsSection: some View {
        let bioKind = engineManager.keychain.availableBiometricKind()
        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: bioKind.systemImageName)
                    .foregroundColor(AppPalette.primary)
                Text("Đăng nhập nhanh bằng \(bioKind.displayName)")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
            }

            ForEach(engineManager.savedBiometricAccounts) { account in
                Button {
                    HapticFeedback.light()
                    Task { await handleBiometricLogin(account) }
                } label: {
                    HStack(spacing: 12) {
                        avatarCircle(name: account.displayName)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(account.displayName)
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(AppPalette.textPrimary)
                            Text("@\(account.username)")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                        }
                        Spacer()
                        Image(systemName: bioKind.systemImageName)
                            .font(.title3)
                            .foregroundColor(AppPalette.primary)
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 10)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .disabled(isLoading)
            }

            if let biometricNotice, !biometricNotice.isEmpty {
                Text(biometricNotice)
                    .font(.caption)
                    .foregroundColor(AppPalette.danger)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .solidCard()
    }

    private var credentialsCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            VStack(alignment: .leading, spacing: 6) {
                Text("Tên đăng nhập (riêng tư)")
                    .font(.caption.weight(.medium))
                    .foregroundColor(AppPalette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                TextField("chữ thường không dấu và số (3–32 ký tự)", text: $usernameInput)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .keyboardType(.asciiCapable)
                    .onChange(of: usernameInput) { newValue in
                        let filtered = EngineManager.normalizeLoginUsername(newValue)
                        if filtered != newValue {
                            usernameInput = filtered
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(12)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                Text("Chỉ gồm a-z, 0-9, dùng riêng để đăng nhập và tách biệt với @handle công khai.")
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            if isRegisterMode {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Tên hiển thị")
                        .font(.caption.weight(.medium))
                        .foregroundColor(AppPalette.textSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                    TextField("Tên hiển thị của bạn", text: $displayNameInput)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    Text("@handle công khai (3–15 ký tự) sẽ được cấp tự động và có thể đổi trong Hồ sơ (7 ngày/lần).")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }

            VStack(alignment: .leading, spacing: 6) {
                Text("Mật khẩu")
                    .font(.caption.weight(.medium))
                    .foregroundColor(AppPalette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                HStack(spacing: 8) {
                    Group {
                        if isPasswordVisible {
                            TextField("Nhập mật khẩu", text: $passwordInput)
                        } else {
                            SecureField("Nhập mật khẩu", text: $passwordInput)
                        }
                    }
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .frame(maxWidth: .infinity, alignment: .leading)

                    Button {
                        isPasswordVisible.toggle()
                    } label: {
                        Image(systemName: isPasswordVisible ? "eye.slash.fill" : "eye.fill")
                            .foregroundColor(AppPalette.textSecondary)
                            .frame(width: 24, height: 24)
                    }
                    .layoutPriority(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                if isRegisterMode || !passwordInput.isEmpty {
                    passwordStrengthView(password: passwordInput)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            if !engineManager.hasAcceptedCurrentTerms {
                HStack(alignment: .top, spacing: 10) {
                    Button {
                        HapticFeedback.light()
                        termsAccepted.toggle()
                    } label: {
                        Image(systemName: termsAccepted ? "checkmark.square.fill" : "square")
                            .font(.title3)
                            .foregroundColor(termsAccepted ? AppPalette.primary : AppPalette.textSecondary)
                    }
                    .layoutPriority(1)
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Tôi đồng ý với Điều khoản sử dụng & Chính sách bảo mật của Meyin.")
                            .font(.caption)
                            .foregroundColor(AppPalette.textPrimary)
                            .fixedSize(horizontal: false, vertical: true)
                        Button("Xem chi tiết") {
                            showTermsSheet = true
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.primary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.top, 2)
            }

            if let errorMessage, !errorMessage.isEmpty {
                bannerView(text: errorMessage, color: AppPalette.danger, bg: AppPalette.dangerSoft)
            }

            Button {
                Task { await submitCredentials() }
            } label: {
                HStack(spacing: 8) {
                    if isLoading {
                        MeyinLoadingView()
                            .progressViewStyle(CircularProgressViewStyle(tint: .white))
                    }
                    Text(isRegisterMode ? "Đăng ký E2EE" : "Đăng nhập")
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSubmitDisabled))
            .disabled(isSubmitDisabled)

            Button {
                HapticFeedback.light()
                isRegisterMode.toggle()
                errorMessage = nil
            } label: {
                Text(isRegisterMode ? "Đã có tài khoản? Đăng nhập" : "Chưa có tài khoản? Đăng ký ngay")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(SolidSecondaryButtonStyle())
            .disabled(isLoading)

            if !isRegisterMode {
                Button {
                    HapticFeedback.light()
                    showForgotPasswordSheet = true
                } label: {
                    Text("Quên mật khẩu?")
                        .font(.footnote.weight(.semibold))
                        .foregroundColor(AppPalette.primary)
                        .frame(maxWidth: .infinity)
                        .padding(.top, 4)
                }
                .disabled(isLoading)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .solidCard()
    }

    private var footerActionsSection: some View {
        VStack(spacing: 8) {
            Text("API: \(engineManager.apiBaseUrl)")
                .font(.caption2.monospaced())
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)

            Button {
                HapticFeedback.light()
                showServerConfigSheet = true
            } label: {
                Label("Cấu hình Server URL", systemImage: "server.rack")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.primary)
            }
            .disabled(isLoading)
        }
        .frame(maxWidth: .infinity)
        .padding(.bottom, 8)
    }

    // MARK: - Helper Views

    private func avatarCircle(name: String) -> some View {
        let initial = String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(1)).uppercased()
        return ZStack {
            Circle()
                .fill(AppPalette.primarySoft)
                .frame(width: 40, height: 40)
            Text(initial.isEmpty ? "D" : initial)
                .font(.headline)
                .foregroundColor(AppPalette.primary)
        }
    }

    private func bannerView(text: String, color: Color, bg: Color) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: "exclamationmark.circle.fill")
                .foregroundColor(color)
            Text(text)
                .font(.caption)
                .foregroundColor(color)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(10)
        .background(bg)
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
    }

    private func passwordStrengthView(password: String) -> some View {
        let hasValidLen = password.count >= 8 && password.count <= 64
        let hasUpper = password.contains(where: { $0.isUppercase })
        let hasLower = password.contains(where: { $0.isLowercase })
        let hasDigit = password.contains(where: { $0.isNumber })
        let hasSpecial = password.contains(where: { !$0.isLetter && !$0.isNumber })
        let score = [hasValidLen, hasUpper, hasLower, hasDigit, hasSpecial].filter { $0 }.count
        let progress = password.isEmpty ? 0.0 : Double(score) / 5.0

        let (label, color): (String, Color) = {
            if password.isEmpty {
                return ("8–64 ký tự chuẩn (hoa, thường, số, ký tự đặc biệt ASCII)", AppPalette.textSecondary)
            }
            if password.count > 64 {
                return ("Quá dài (tối đa 64 ký tự)", AppPalette.danger)
            }
            if !hasValidLen || score <= 2 {
                return ("Yếu (cần tối thiểu 8 ký tự)", AppPalette.danger)
            }
            if score == 3 {
                return ("Trung bình", AppPalette.warning)
            }
            if score == 4 {
                return ("Khá", AppPalette.primary)
            }
            return ("Mạnh", AppPalette.success)
        }()

        return VStack(alignment: .leading, spacing: 4) {
            ProgressView(value: progress, total: 1.0)
                .tint(color)
            Text(password.isEmpty ? label : "Độ mạnh mật khẩu: \(label)")
                .font(.caption2)
                .foregroundColor(color)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: - Actions

    private var isSubmitDisabled: Bool {
        let hasTerms = engineManager.hasAcceptedCurrentTerms || termsAccepted
        let cleanUser = EngineManager.normalizeLoginUsername(usernameInput)
        let pwdValid = isRegisterMode ? (passwordInput.count >= 8 && passwordInput.count <= 64) : !passwordInput.isEmpty
        return isLoading ||
            cleanUser.count < 3 ||
            !pwdValid ||
            !hasTerms
    }

    private func submitCredentials() async {
        guard !isLoading else { return }
        isLoading = true
        errorMessage = nil
        quickLoginNotice = nil
        biometricNotice = nil
        defer { isLoading = false }

        do {
            if isRegisterMode {
                _ = try await engineManager.register(
                    username: usernameInput,
                    displayName: displayNameInput,
                    password: passwordInput
                )
            } else {
                _ = try await engineManager.login(
                    username: usernameInput,
                    password: passwordInput
                )
            }
            passwordInput = ""
            HapticFeedback.success()
        } catch {
            HapticFeedback.error()
            let formatted = EngineManager.formatCoreError(error)
            if formatted.localizedCaseInsensitiveContains("ERR_ACCOUNT_LOCKED_VIOLATION") {
                violationLockInfo = ViolationLockInfo.parse(
                    username: EngineManager.normalizeLoginUsername(usernameInput),
                    password: passwordInput,
                    rawError: formatted
                )
            } else if EngineManager.isGeoTempLockedError(error) {
                geoLockAlertMessage = Self.buildGeoLockMessage(from: formatted)
            } else {
                errorMessage = formatted
            }
        }
    }

    private func handleQuickLogin(_ account: SavedAccountSlot) async {
        guard !isLoading else { return }
        let prefillUser: String
        if let rawLogin = account.loginUsername?.trimmingCharacters(in: .whitespacesAndNewlines),
           !rawLogin.isEmpty {
            prefillUser = rawLogin
        } else {
            prefillUser = EngineManager.normalizeLoginUsername(account.username)
        }
        if account.refreshToken.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            if !prefillUser.isEmpty {
                usernameInput = prefillUser
            }
            quickLoginNotice = "Phiên đăng nhập của @\(account.username) đã hết hạn. Vui lòng nhập tên đăng nhập và mật khẩu."
            HapticFeedback.error()
            return
        }

        isLoading = true
        errorMessage = nil
        quickLoginNotice = nil
        defer { isLoading = false }

        do {
            _ = try await engineManager.quickLogin(account: account)
            HapticFeedback.success()
        } catch {
            HapticFeedback.error()
            if EngineManager.isTokenExpiredOrRevokedError(error) {
                if !prefillUser.isEmpty {
                    usernameInput = prefillUser
                }
                engineManager.invalidateSavedQuickAccountToken(account)
                quickLoginNotice = "Phiên đăng nhập của @\(account.username) đã hết hạn hoặc bị thu hồi. Vui lòng nhập lại mật khẩu."
            } else {
                errorMessage = EngineManager.formatCoreError(error)
            }
        }
    }

    private func handleBiometricLogin(_ account: BiometricAccountEntry) async {
        guard !isLoading else { return }
        isLoading = true
        errorMessage = nil
        biometricNotice = nil
        defer { isLoading = false }

        do {
            _ = try await engineManager.biometricLogin(account: account)
            HapticFeedback.success()
        } catch KeychainStoreError.biometricCancelled {
            // User dismissed Face ID / Touch ID sheet silently
        } catch {
            HapticFeedback.error()
            let formatted = EngineManager.formatCoreError(error)
            if EngineManager.isGeoTempLockedError(error) {
                geoLockAlertMessage = Self.buildGeoLockMessage(from: formatted)
            } else {
                biometricNotice = formatted
            }
        }
    }

    private static func buildGeoLockMessage(from rawError: String) -> String {
        let base = "Phát hiện đăng nhập bất thường từ thiết bị lạ ở quốc gia khác. Để bảo vệ tài khoản, hệ thống tạm khóa đăng nhập trong 24 giờ."
        if let jsonStart = rawError.firstIndex(of: "{"),
           let data = String(rawError[jsonStart...]).data(using: .utf8),
           let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            let payload = (root["data"] as? [String: Any]) ?? root
            if let unlockIso = payload["unlock_at"] as? String,
               let unlockDate = EngineManager.parseIso8601Date(unlockIso) {
                let remaining = max(0, Int(unlockDate.timeIntervalSinceNow))
                let hours = remaining / 3600
                let mins = (remaining % 3600) / 60
                return "\(base)\n\nCòn \(hours) giờ \(mins) phút (mở khóa lúc \(EngineManager.formatLocalDateTime(unlockDate)))."
            }
        }
        return base
    }
}

// MARK: - Violation Lock Appeal Sheet

private struct ViolationLockInfo: Identifiable {
    let id = UUID()
    let username: String
    let password: String
    let reason: String
    let appealDeadlineIso: String?

    static func parse(username: String, password: String, rawError: String) -> ViolationLockInfo {
        var reason = "Vi phạm quy định cộng đồng"
        var deadlineIso: String?
        if let jsonStart = rawError.firstIndex(of: "{"),
           let data = String(rawError[jsonStart...]).data(using: .utf8),
           let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            let payload = (root["data"] as? [String: Any]) ?? root
            if let r = (payload["reason"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !r.isEmpty {
                reason = r
            }
            if let d = (payload["appeal_deadline"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines), !d.isEmpty {
                deadlineIso = d
            }
        }
        return ViolationLockInfo(
            username: username,
            password: password,
            reason: reason,
            appealDeadlineIso: deadlineIso
        )
    }
}

private struct ViolationLockAppealSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let info: ViolationLockInfo

    @State private var appealText: String = ""
    @State private var isSubmitting: Bool = false
    @State private var errorMessage: String?
    @State private var submittedSuccess: Bool = false

    private var countdownText: String {
        guard let iso = info.appealDeadlineIso,
              let deadline = EngineManager.parseIso8601Date(iso) else {
            return "Còn trong thời hạn 7 ngày để gửi khiếu nại trước khi dữ liệu bị xóa vĩnh viễn."
        }
        let remaining = Int(deadline.timeIntervalSinceNow)
        if remaining <= 0 {
            return "Đã hết thời hạn 7 ngày khiếu nại; tài khoản đang chờ hệ thống xóa dữ liệu."
        }
        let days = remaining / 86400
        let hours = (remaining % 86400) / 3600
        let mins = (remaining % 3600) / 60
        return "Còn \(days) ngày \(hours) giờ \(mins) phút trước khi toàn bộ dữ liệu và bài viết bị xóa vĩnh viễn."
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    HStack(spacing: 12) {
                        ZStack {
                            Circle()
                                .fill(AppPalette.dangerSoft)
                                .frame(width: 44, height: 44)
                            Image(systemName: "lock.fill")
                                .foregroundColor(AppPalette.danger)
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Tài khoản bị khóa do vi phạm")
                                .font(.headline.bold())
                                .foregroundColor(AppPalette.textPrimary)
                            Text("Lý do: \(info.reason)")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                        }
                    }

                    Text(countdownText)
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.danger)
                        .padding(12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AppPalette.dangerSoft)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                    if submittedSuccess {
                        Text("Đã gửi đơn khiếu nại thành công. Quản trị viên sẽ xem xét và phản hồi sớm nhất.")
                            .font(.subheadline)
                            .foregroundColor(AppPalette.success)
                            .padding(12)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(AppPalette.successSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        Button("Đóng") { dismiss() }
                            .buttonStyle(SolidPrimaryButtonStyle())
                    } else {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("Nội dung khiếu nại (tối thiểu 10 ký tự)")
                                .font(.caption.weight(.medium))
                                .foregroundColor(AppPalette.textSecondary)
                            TextField("Trình bày lý do khiếu nại...", text: $appealText, axis: .vertical)
                                .lineLimit(4...8)
                                .padding(12)
                                .background(AppPalette.surfaceElevated)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                .disabled(isSubmitting)
                        }

                        if let errorMessage, !errorMessage.isEmpty {
                            Text(errorMessage)
                                .font(.caption)
                                .foregroundColor(AppPalette.danger)
                        }

                        Button {
                            Task { await sendAppeal() }
                        } label: {
                            HStack(spacing: 8) {
                                if isSubmitting { MeyinLoadingView() }
                                Text(isSubmitting ? "Đang gửi..." : "Gửi khiếu nại")
                            }
                        }
                        .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSubmitting || appealText.trimmingCharacters(in: .whitespacesAndNewlines).count < 10))
                        .disabled(isSubmitting || appealText.trimmingCharacters(in: .whitespacesAndNewlines).count < 10)
                    }
                }
                .padding(20)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Khiếu nại tài khoản")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                        .disabled(isSubmitting)
                }
            }
        }
    }

    private func sendAppeal() async {
        guard !isSubmitting else { return }
        isSubmitting = true
        errorMessage = nil
        defer { isSubmitting = false }

        do {
            _ = try await engineManager.submitAccountAppeal(
                username: info.username,
                password: info.password,
                reason: appealText.trimmingCharacters(in: .whitespacesAndNewlines)
            )
            submittedSuccess = true
            HapticFeedback.success()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}

// MARK: - Forgot Password OTP & Biometric Recovery Sheet

private struct ForgotPasswordSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let initialUsername: String

    @State private var targetUsername: String = ""
    @State private var newPassword: String = ""
    @State private var confirmPassword: String = ""
    @State private var emailInput: String = ""
    @State private var isProcessing: Bool = false
    @State private var feedbackMessage: String?
    @State private var isError: Bool = false

    private var hasBiometricForTarget: Bool {
        engineManager.resolveBiometricKeyUsername(for: targetUsername) != nil
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Tên đăng nhập / @handle")
                            .font(.caption.weight(.medium))
                            .foregroundColor(AppPalette.textSecondary)
                        TextField("Nhập username hoặc @handle", text: $targetUsername)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .solidCard()

                    if hasBiometricForTarget {
                        let bioKind = engineManager.keychain.availableBiometricKind()
                        VStack(alignment: .leading, spacing: 10) {
                            Label(
                                "Đặt lại mật khẩu nhanh bằng \(bioKind.displayName)",
                                systemImage: bioKind.systemImageName
                            )
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(AppPalette.primary)

                            SecureField("Mật khẩu mới (8–128 ký tự)", text: $newPassword)
                                .padding(12)
                                .background(AppPalette.surfaceElevated)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                            SecureField("Nhập lại mật khẩu mới", text: $confirmPassword)
                                .padding(12)
                                .background(AppPalette.surfaceElevated)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                            Button {
                                Task { await submitBiometricReset() }
                            } label: {
                                HStack {
                                    if isProcessing {
                                        MeyinLoadingView()
                                            .progressViewStyle(CircularProgressViewStyle(tint: .white))
                                    }
                                    Text("Xác thực \(bioKind.displayName) để đặt lại")
                                }
                            }
                            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isProcessing))
                            .disabled(isProcessing)
                        }
                        .solidCard()
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        Text("Nhận mã OTP khôi phục qua Email đã đăng ký")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(AppPalette.textPrimary)

                        TextField("Email của bạn", text: $emailInput)
                            .keyboardType(.emailAddress)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        Button {
                            Task { await submitForgotPasswordOtp() }
                        } label: {
                            HStack {
                                if isProcessing {
                                    MeyinLoadingView()
                                }
                                Text("Gửi OTP qua Email")
                            }
                        }
                        .buttonStyle(SolidSecondaryButtonStyle())
                        .disabled(isProcessing || !emailInput.contains("@"))
                    }
                    .solidCard()

                    if let feedbackMessage, !feedbackMessage.isEmpty {
                        Text(feedbackMessage)
                            .font(.footnote)
                            .foregroundColor(isError ? AppPalette.danger : AppPalette.success)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .background(isError ? AppPalette.dangerSoft : AppPalette.successSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                }
                .padding(20)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Khôi phục mật khẩu")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") {
                        dismiss()
                    }
                    .disabled(isProcessing)
                }
            }
            .onAppear {
                targetUsername = initialUsername
            }
        }
    }

    private func submitForgotPasswordOtp() async {
        guard !isProcessing else { return }
        isProcessing = true
        feedbackMessage = nil
        defer { isProcessing = false }

        do {
            let msg = try await engineManager.requestForgotPasswordOtp(email: emailInput)
            isError = false
            feedbackMessage = msg
            HapticFeedback.success()
        } catch {
            isError = true
            feedbackMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func submitBiometricReset() async {
        guard !isProcessing else { return }
        guard newPassword.count >= 8 else {
            isError = true
            feedbackMessage = "Mật khẩu mới phải có ít nhất 8 ký tự."
            HapticFeedback.error()
            return
        }
        guard newPassword == confirmPassword else {
            isError = true
            feedbackMessage = "Mật khẩu xác nhận không khớp."
            HapticFeedback.error()
            return
        }

        isProcessing = true
        feedbackMessage = nil
        defer { isProcessing = false }

        do {
            let msg = try await engineManager.biometricResetPassword(
                username: targetUsername,
                newPassword: newPassword
            )
            isError = false
            feedbackMessage = msg
            newPassword = ""
            confirmPassword = ""
            HapticFeedback.success()
        } catch KeychainStoreError.biometricCancelled {
            // Cancelled
        } catch {
            isError = true
            feedbackMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}

// MARK: - Server URL Config Sheet

private struct ServerUrlConfigSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    @State private var urlInput: String = ""
    @State private var isTesting: Bool = false
    @State private var statusText: String?
    @State private var isError: Bool = false

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                VStack(alignment: .leading, spacing: 8) {
                    Text("API Base URL")
                        .font(.caption.weight(.medium))
                        .foregroundColor(AppPalette.textSecondary)
                    TextField("https://api.duanlqd.tech", text: $urlInput)
                        .keyboardType(.URL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .padding(12)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .solidCard()

                Button {
                    Task { await saveAndSync() }
                } label: {
                    HStack {
                        if isTesting {
                            MeyinLoadingView()
                                .progressViewStyle(CircularProgressViewStyle(tint: .white))
                        }
                        Text("Lưu & Kiểm tra kết nối")
                    }
                }
                .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isTesting))
                .disabled(isTesting)

                if let statusText {
                    Text(statusText)
                        .font(.footnote)
                        .foregroundColor(isError ? AppPalette.danger : AppPalette.success)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }

                Spacer()
            }
            .padding(20)
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Cấu hình Server")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
            .onAppear {
                urlInput = engineManager.apiBaseUrl
            }
        }
    }

    private func saveAndSync() async {
        guard !isTesting else { return }
        isTesting = true
        statusText = nil
        defer { isTesting = false }

        do {
            try engineManager.updateApiBaseUrl(urlInput)
            let offset = try await engineManager.syncServerClock()
            isError = false
            statusText = "Đã lưu URL mới · Clock offset: \(offset)s"
            HapticFeedback.success()
        } catch {
            isError = true
            statusText = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}

// MARK: - Terms Summary Sheet

private struct TermsSummarySheet: View {
    @Environment(\.dismiss) private var dismiss
    let onAccept: () -> Void

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    Text("Điều khoản sử dụng & Chính sách bảo mật Meyin")
                        .font(.headline)
                        .foregroundColor(AppPalette.textPrimary)
                    Text("1. Tin nhắn cá nhân được mã hóa đầu cuối (E2EE X25519 + AES-GCM) trực tiếp trên thiết bị của bạn.")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textSecondary)
                    Text("2. Khóa riêng tư và mã PIN bảo vệ phiên được lưu cục bộ trong iOS Keychain (ThisDeviceOnly) và không đồng bộ lên máy chủ.")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textSecondary)
                    Text("3. Người dùng chịu trách nhiệm tuân thủ tiêu chuẩn cộng đồng và bảo mật tài khoản cá nhân.")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .solidCard()
                .padding(20)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Điều khoản sử dụng")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Đồng ý") {
                        onAccept()
                    }
                    .fontWeight(.semibold)
                }
            }
        }
    }
}
