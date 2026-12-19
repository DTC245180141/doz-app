import Combine
import SwiftUI

/// Fullscreen solid-background PIN & Face ID lock overlay triggered on cold launch
/// or when returning to foreground according to `PinSecurityStateRecord`.
struct PinLockOverlay: View {
    @EnvironmentObject private var engineManager: EngineManager

    @State private var enteredPin: String = ""
    @State private var errorMessage: String?
    @State private var isAuthenticatingBiometric: Bool = false
    @State private var lastPromptedEpoch: Int = -1
    @State private var nowMs: Int64 = EngineManager.currentEpochMs()
    @State private var showForgotPinSheet: Bool = false

    private let maxPinLength = 8
    private let minPinLength = 4
    private let clockTimer = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    private var lockoutRemainingSeconds: Int {
        guard let lockoutUntil = engineManager.pinSecurityState?.lockoutUntilMs,
              lockoutUntil > nowMs else {
            return 0
        }
        return max(1, Int((lockoutUntil - nowMs + 999) / 1000))
    }

    private var isLockedOut: Bool {
        lockoutRemainingSeconds > 0
    }

    private var canUseBiometricUnlock: Bool {
        let bioEnabled = engineManager.pinSecurityState?.biometricEnabled ?? false
        return bioEnabled && engineManager.keychain.availableBiometricKind() != .none
    }

    var body: some View {
        VStack(spacing: 24) {
            Spacer()

            VStack(spacing: 10) {
                ZStack {
                    Circle()
                        .fill(AppPalette.primarySoft)
                        .frame(width: 68, height: 68)
                    Image(systemName: "lock.fill")
                        .font(.system(size: 28, weight: .semibold))
                        .foregroundColor(AppPalette.primary)
                }

                Text("Meyin đã khóa")
                    .font(.title3.bold())
                    .foregroundColor(AppPalette.textPrimary)

                Text(isLockedOut
                     ? "Tạm khóa do nhập sai nhiều lần (\(lockoutRemainingSeconds)s)"
                     : "Nhập mã PIN (4–8 chữ số) để tiếp tục")
                    .font(.footnote)
                    .foregroundColor(isLockedOut ? AppPalette.danger : AppPalette.textSecondary)
                    .multilineTextAlignment(.center)
            }

            pinIndicatorRow

            if let errorMessage, !errorMessage.isEmpty {
                Text(errorMessage)
                    .font(.caption.weight(.medium))
                    .foregroundColor(AppPalette.danger)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 24)
            }

            keypadGrid

            if canUseBiometricUnlock {
                let bioKind = engineManager.keychain.availableBiometricKind()
                Button {
                    Task { await authenticateWithBiometrics() }
                } label: {
                    Label("Mở khóa bằng \(bioKind.displayName)", systemImage: bioKind.systemImageName)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.primary)
                        .padding(.horizontal, 20)
                        .padding(.vertical, 10)
                        .background(AppPalette.primarySoft)
                        .clipShape(Capsule())
                }
                .disabled(isAuthenticatingBiometric)
            }

            Button {
                HapticFeedback.light()
                showForgotPinSheet = true
            } label: {
                Text("Quên mã PIN?")
                    .font(.footnote.weight(.semibold))
                    .foregroundColor(AppPalette.textSecondary)
            }

            Spacer()
        }
        .padding(.horizontal, 24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppPalette.canvas.ignoresSafeArea())
        .sheet(isPresented: $showForgotPinSheet) {
            VerifyOwnerResetPinSheet {
                enteredPin = ""
                errorMessage = nil
                engineManager.unlockAppAfterBiometric()
            }
            .environmentObject(engineManager)
        }
        .onAppear {
            nowMs = EngineManager.currentEpochMs()
            triggerBiometricIfNeeded()
        }
        .onChange(of: engineManager.biometricPromptEpoch) { _ in
            triggerBiometricIfNeeded()
        }
        .onReceive(clockTimer) { _ in
            nowMs = EngineManager.currentEpochMs()
        }
    }

    private var pinIndicatorRow: some View {
        let dotCount = max(4, min(maxPinLength, enteredPin.count))
        return HStack(spacing: 12) {
            ForEach(0..<dotCount, id: \.self) { index in
                Circle()
                    .fill(index < enteredPin.count ? AppPalette.primary : AppPalette.surfaceElevated)
                    .frame(width: 14, height: 14)
                    .overlay(
                        Circle()
                            .stroke(AppPalette.border.opacity(0.6), lineWidth: 1)
                    )
            }
        }
        .frame(height: 24)
    }

    private var keypadGrid: some View {
        let rows: [[String]] = [
            ["1", "2", "3"],
            ["4", "5", "6"],
            ["7", "8", "9"],
        ]

        return VStack(spacing: 14) {
            ForEach(rows, id: \.self) { row in
                HStack(spacing: 22) {
                    ForEach(row, id: \.self) { digit in
                        digitButton(digit)
                    }
                }
            }

            HStack(spacing: 22) {
                actionPadButton(
                    systemImage: "delete.left.fill",
                    tint: AppPalette.textPrimary,
                    disabled: enteredPin.isEmpty || isLockedOut
                ) {
                    HapticFeedback.light()
                    if !enteredPin.isEmpty {
                        enteredPin.removeLast()
                    }
                    errorMessage = nil
                }

                digitButton("0")

                actionPadButton(
                    systemImage: "checkmark",
                    tint: .white,
                    background: enteredPin.count >= minPinLength && !isLockedOut
                        ? AppPalette.primary
                        : AppPalette.primary.opacity(0.35),
                    disabled: enteredPin.count < minPinLength || isLockedOut
                ) {
                    verifyEnteredPin()
                }
            }
        }
    }

    private func digitButton(_ digit: String) -> some View {
        Button {
            guard !isLockedOut, enteredPin.count < maxPinLength else { return }
            HapticFeedback.light()
            enteredPin.append(digit)
            errorMessage = nil
        } label: {
            Text(digit)
                .font(.title2.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)
                .frame(width: 72, height: 72)
                .background(AppPalette.surface)
                .clipShape(Circle())
                .overlay(
                    Circle()
                        .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
                )
        }
        .disabled(isLockedOut)
    }

    private func actionPadButton(
        systemImage: String,
        tint: Color,
        background: Color = AppPalette.surface,
        disabled: Bool,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            Image(systemName: systemImage)
                .font(.title3.weight(.semibold))
                .foregroundColor(tint)
                .frame(width: 72, height: 72)
                .background(background)
                .clipShape(Circle())
                .overlay(
                    Circle()
                        .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
                )
        }
        .disabled(disabled)
    }

    private func verifyEnteredPin() {
        guard !isLockedOut else { return }
        do {
            let matched = try engineManager.verifyPin(enteredPin)
            if matched {
                enteredPin = ""
                errorMessage = nil
                HapticFeedback.success()
            } else {
                enteredPin = ""
                nowMs = EngineManager.currentEpochMs()
                let attempts = engineManager.pinSecurityState?.failedAttempts ?? 0
                if lockoutRemainingSeconds > 0 {
                    errorMessage = "Nhập sai quá 5 lần. Vui lòng thử lại sau \(lockoutRemainingSeconds) giây."
                } else {
                    errorMessage = "Mã PIN không chính xác (lần sai \(attempts)/5)."
                }
                HapticFeedback.error()
            }
        } catch {
            enteredPin = ""
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func triggerBiometricIfNeeded() {
        guard canUseBiometricUnlock,
              engineManager.biometricPromptEpoch != lastPromptedEpoch else {
            return
        }
        lastPromptedEpoch = engineManager.biometricPromptEpoch
        Task { await authenticateWithBiometrics() }
    }

    private func authenticateWithBiometrics() async {
        guard !isAuthenticatingBiometric, canUseBiometricUnlock else { return }
        isAuthenticatingBiometric = true
        defer { isAuthenticatingBiometric = false }

        do {
            let bioKind = engineManager.keychain.availableBiometricKind()
            try await engineManager.keychain.evaluateBiometrics(
                reason: "Mở khóa Meyin bằng \(bioKind.displayName)"
            )
            engineManager.unlockAppAfterBiometric()
            enteredPin = ""
            errorMessage = nil
            HapticFeedback.success()
        } catch KeychainStoreError.biometricCancelled {
            // User chose to type PIN instead
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}

// MARK: - PIN & Biometric Security Configuration Sheet

struct PinSecuritySettingsSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    @State private var newPinInput: String = ""
    @State private var confirmPinInput: String = ""
    @State private var feedbackText: String?
    @State private var isError: Bool = false
    @State private var showForgotPinSheet: Bool = false

    private var pinState: PinSecurityStateRecord? {
        engineManager.pinSecurityState
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    statusCard
                    setPinCard

                    if pinState?.pinEnabled == true {
                        optionsCard
                        Button {
                            HapticFeedback.light()
                            showForgotPinSheet = true
                        } label: {
                            Text("Quên mã PIN cũ? Xác minh chủ tài khoản")
                        }
                        .buttonStyle(SolidSecondaryButtonStyle())

                        Button(role: .destructive) {
                            clearPinAction()
                        } label: {
                            Text("Tắt & Xóa mã PIN khóa ứng dụng")
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(AppPalette.danger)
                                .frame(maxWidth: .infinity)
                                .frame(height: 46)
                                .background(AppPalette.dangerSoft)
                                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                        }
                    }

                    if let feedbackText, !feedbackText.isEmpty {
                        Text(feedbackText)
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
            .navigationTitle("Khóa PIN & Bảo mật")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
            .sheet(isPresented: $showForgotPinSheet) {
                VerifyOwnerResetPinSheet {
                    isError = false
                    feedbackText = "Đã xác minh chủ tài khoản và xóa mã PIN cũ. Bạn có thể tạo mã PIN mới ngay."
                }
                .environmentObject(engineManager)
            }
        }
    }

    private var statusCard: some View {
        HStack {
            Label(
                pinState?.pinEnabled == true ? "Khóa PIN đang bật" : "Chưa bật khóa PIN",
                systemImage: pinState?.pinEnabled == true ? "lock.shield.fill" : "lock.open"
            )
            .font(.subheadline.weight(.semibold))
            .foregroundColor(pinState?.pinEnabled == true ? AppPalette.success : AppPalette.textSecondary)
            Spacer()
        }
        .solidCard()
    }

    private var setPinCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(pinState?.pinEnabled == true ? "Đổi mã PIN (4–8 chữ số)" : "Thiết lập mã PIN mới (4–8 chữ số)")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)

            SecureField("Nhập mã PIN", text: $newPinInput)
                .keyboardType(.numberPad)
                .padding(12)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

            SecureField("Nhập lại mã PIN", text: $confirmPinInput)
                .keyboardType(.numberPad)
                .padding(12)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

            Button("Lưu mã PIN") {
                savePinAction()
            }
            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: newPinInput.count < 4))
            .disabled(newPinInput.count < 4)
        }
        .solidCard()
    }

    private var optionsCard: some View {
        let bioKind = engineManager.keychain.availableBiometricKind()
        return VStack(alignment: .leading, spacing: 14) {
            if bioKind != .none {
                Toggle(isOn: Binding(
                    get: { pinState?.biometricEnabled ?? false },
                    set: { enabled in
                        do {
                            try engineManager.setBiometricUnlockEnabled(enabled)
                            isError = false
                            feedbackText = enabled
                                ? "Đã bật mở khóa bằng \(bioKind.displayName)."
                                : "Đã tắt mở khóa bằng \(bioKind.displayName)."
                        } catch {
                            isError = true
                            feedbackText = EngineManager.formatCoreError(error)
                        }
                    }
                )) {
                    Label("Mở khóa bằng \(bioKind.displayName)", systemImage: bioKind.systemImageName)
                        .font(.subheadline)
                }
                .tint(AppPalette.primary)
            }

            Toggle(isOn: Binding(
                get: { pinState?.autoLockEnabled ?? true },
                set: { enabled in
                    do {
                        try engineManager.setAutoLockEnabled(enabled)
                        isError = false
                        feedbackText = enabled ? "Đã bật tự động khóa khi thoát nền." : "Đã tắt tự động khóa khi thoát nền."
                    } catch {
                        isError = true
                        feedbackText = EngineManager.formatCoreError(error)
                    }
                }
            )) {
                Text("Tự động khóa khi quay lại từ nền")
                    .font(.subheadline)
            }
            .tint(AppPalette.primary)

            VStack(alignment: .leading, spacing: 8) {
                Text("Thời gian chờ tự động khóa")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)

                Picker("Thời gian chờ", selection: Binding(
                    get: { pinState?.timeoutMode ?? .immediate },
                    set: { mode in
                        do {
                            try engineManager.setAutoLockTimeout(mode)
                        } catch {
                            isError = true
                            feedbackText = EngineManager.formatCoreError(error)
                        }
                    }
                )) {
                    Text("Ngay lập tức").tag(PinAutoLockTimeout.immediate)
                    Text("1 phút").tag(PinAutoLockTimeout.oneMinute)
                    Text("5 phút").tag(PinAutoLockTimeout.fiveMinutes)
                }
                .pickerStyle(.segmented)
            }
        }
        .solidCard()
    }

    private func savePinAction() {
        let digitsOnly = newPinInput.filter { $0.isNumber }
        guard digitsOnly.count >= 4, digitsOnly.count <= 8 else {
            isError = true
            feedbackText = "Mã PIN phải gồm từ 4 đến 8 chữ số."
            HapticFeedback.error()
            return
        }
        guard newPinInput == confirmPinInput else {
            isError = true
            feedbackText = "Mã PIN xác nhận không khớp."
            HapticFeedback.error()
            return
        }
        do {
            try engineManager.saveNewPin(digitsOnly)
            newPinInput = ""
            confirmPinInput = ""
            isError = false
            feedbackText = "Đã lưu mã PIN khóa ứng dụng vào Rust Core & iOS Keychain."
            HapticFeedback.success()
        } catch {
            isError = true
            feedbackText = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func clearPinAction() {
        do {
            try engineManager.clearPin()
            isError = false
            feedbackText = "Đã tắt khóa PIN ứng dụng."
            HapticFeedback.success()
        } catch {
            isError = true
            feedbackText = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}

/// Sheet xác minh chính chủ (username + mật khẩu đăng nhập) để xóa mã PIN cũ khi người dùng quên PIN.
struct VerifyOwnerResetPinSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    var onResetSuccess: (() -> Void)? = nil

    @State private var usernameInput: String = ""
    @State private var passwordInput: String = ""
    @State private var isVerifying: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text("Nhập tên đăng nhập và mật khẩu tài khoản hiện tại để xác minh chính chủ và xóa mã PIN cũ.")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)

                    VStack(alignment: .leading, spacing: 6) {
                        Text("Tên đăng nhập")
                            .font(.caption.weight(.medium))
                            .foregroundColor(AppPalette.textSecondary)
                        TextField("username", text: $usernameInput)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    VStack(alignment: .leading, spacing: 6) {
                        Text("Mật khẩu tài khoản")
                            .font(.caption.weight(.medium))
                            .foregroundColor(AppPalette.textSecondary)
                        SecureField("Nhập mật khẩu", text: $passwordInput)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    if let errorMessage, !errorMessage.isEmpty {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundColor(AppPalette.danger)
                            .padding(10)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(AppPalette.dangerSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }

                    Button {
                        Task { await verifyAndReset() }
                    } label: {
                        HStack(spacing: 8) {
                            if isVerifying { MeyinLoadingView() }
                            Text(isVerifying ? "Đang xác minh..." : "Xác minh & Xóa mã PIN cũ")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isVerifying || usernameInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || passwordInput.isEmpty))
                    .disabled(isVerifying || usernameInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || passwordInput.isEmpty)
                }
                .padding(20)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Quên mã PIN cũ")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                        .disabled(isVerifying)
                }
            }
            .onAppear {
                if usernameInput.isEmpty {
                    let savedLogin = engineManager.savedQuickAccounts.first {
                        $0.userId.caseInsensitiveCompare(engineManager.currentProfile?.id ?? "") == .orderedSame
                    }?.loginUsername
                    usernameInput = savedLogin ?? engineManager.currentProfile?.username ?? ""
                }
            }
        }
    }

    private func verifyAndReset() async {
        guard !isVerifying else { return }
        isVerifying = true
        errorMessage = nil
        defer { isVerifying = false }

        do {
            let ok = try await engineManager.verifyOwner(
                username: usernameInput.trimmingCharacters(in: .whitespacesAndNewlines),
                password: passwordInput
            )
            guard ok else {
                errorMessage = "Thông tin đăng nhập không chính xác."
                HapticFeedback.error()
                return
            }
            try engineManager.clearPin()
            HapticFeedback.success()
            onResetSuccess?()
            dismiss()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}
