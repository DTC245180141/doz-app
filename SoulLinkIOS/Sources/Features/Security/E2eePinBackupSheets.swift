import SwiftUI
import UIKit

/// Bottom Sheet tạo / cập nhật mã PIN 6 số cho Zero-Knowledge Encrypted Key Backup.
/// Khóa X25519 được mã hóa cục bộ bằng Argon2id + ChaCha20-Poly1305 trong Rust Core trước khi tải lên server.
struct CreateE2eePinBackupSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    var onSuccess: (() -> Void)? = nil

    @State private var pin: String = ""
    @State private var confirmPin: String = ""
    @State private var isLoading: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    HStack(spacing: 12) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .fill(AppPalette.primarySoft)
                                .frame(width: 44, height: 44)
                            Image(systemName: "shield.lefthalf.filled")
                                .font(.title3)
                                .foregroundColor(AppPalette.primary)
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Sao lưu khóa E2EE bằng PIN 6 số")
                                .font(.headline.bold())
                                .foregroundColor(AppPalette.textPrimary)
                            Text("Zero-Knowledge · Đổi máy vẫn đọc được tin nhắn cũ")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                        }
                    }

                    Text("Mã PIN 6 số dùng để mã hóa khóa riêng tư X25519 ngay trên máy trước khi đồng bộ. Máy chủ tuyệt đối không biết mã PIN hay nội dung tin nhắn của bạn.")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .padding(12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                    VStack(alignment: .leading, spacing: 6) {
                        Text("Nhập mã PIN 6 số")
                            .font(.caption.weight(.medium))
                            .foregroundColor(AppPalette.textSecondary)
                        SecureField("••••••", text: $pin)
                            .keyboardType(.numberPad)
                            .onChange(of: pin) { newVal in
                                let filtered = String(newVal.filter(\.isNumber).prefix(6))
                                if filtered != newVal { pin = filtered }
                                errorMessage = nil
                            }
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    VStack(alignment: .leading, spacing: 6) {
                        Text("Nhập lại mã PIN 6 số")
                            .font(.caption.weight(.medium))
                            .foregroundColor(AppPalette.textSecondary)
                        SecureField("••••••", text: $confirmPin)
                            .keyboardType(.numberPad)
                            .onChange(of: confirmPin) { newVal in
                                let filtered = String(newVal.filter(\.isNumber).prefix(6))
                                if filtered != newVal { confirmPin = filtered }
                                errorMessage = nil
                            }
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
                        Task { await createBackup() }
                    } label: {
                        HStack(spacing: 8) {
                            if isLoading {
                                MeyinLoadingView()
                            }
                            Text(isLoading ? "Đang mã hóa..." : "Sao lưu khóa an toàn")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isLoading || pin.count != 6 || confirmPin.count != 6))
                    .disabled(isLoading || pin.count != 6 || confirmPin.count != 6)

                    Button("Để sau") {
                        engineManager.dismissE2eeBackupPromptForSession()
                        dismiss()
                    }
                    .buttonStyle(SolidSecondaryButtonStyle())
                    .disabled(isLoading)
                }
                .padding(20)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Sao lưu khóa E2EE")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") {
                        engineManager.dismissE2eeBackupPromptForSession()
                        dismiss()
                    }
                    .disabled(isLoading)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private func createBackup() async {
        guard pin.count == 6 else {
            errorMessage = "Mã PIN phải gồm đúng 6 chữ số."
            HapticFeedback.error()
            return
        }
        guard pin == confirmPin else {
            errorMessage = "Mã PIN xác nhận không khớp."
            HapticFeedback.error()
            return
        }
        guard let engine = engineManager.engine else {
            errorMessage = "Rust Core chưa khởi tạo."
            return
        }

        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            try await engine.createPinKeyBackup(pin6Digits: pin)
            HapticFeedback.success()
            onSuccess?()
            dismiss()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}

/// Sheet nhập mã PIN 6 số để khôi phục khóa E2EE X25519 từ bản sao lưu Cloud.
struct RestoreE2eePinBackupSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    var onRestored: ((String) -> Void)? = nil

    @State private var pin: String = ""
    @State private var isLoading: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    HStack(spacing: 12) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .fill(AppPalette.primarySoft)
                                .frame(width: 44, height: 44)
                            Image(systemName: "arrow.counterclockwise.icloud.fill")
                                .font(.title3)
                                .foregroundColor(AppPalette.primary)
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Khôi phục tin nhắn mã hóa E2EE")
                                .font(.headline.bold())
                                .foregroundColor(AppPalette.textPrimary)
                            Text("Phát hiện bản sao lưu khóa trên tài khoản của bạn")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                        }
                    }

                    Text("Nhập mã PIN 6 số bạn đã tạo trước đây để giải mã khóa riêng tư X25519 và khôi phục toàn bộ lịch sử tin nhắn đã mã hóa trên thiết bị này.")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .padding(12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                    VStack(alignment: .leading, spacing: 6) {
                        Text("Mã PIN khôi phục (6 số)")
                            .font(.caption.weight(.medium))
                            .foregroundColor(AppPalette.textSecondary)
                        SecureField("••••••", text: $pin)
                            .keyboardType(.numberPad)
                            .onChange(of: pin) { newVal in
                                let filtered = String(newVal.filter(\.isNumber).prefix(6))
                                if filtered != newVal { pin = filtered }
                                errorMessage = nil
                            }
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
                        Task { await restoreBackup() }
                    } label: {
                        HStack(spacing: 8) {
                            if isLoading {
                                MeyinLoadingView()
                            }
                            Text(isLoading ? "Đang khôi phục..." : "Giải mã & Khôi phục khóa")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isLoading || pin.count != 6))
                    .disabled(isLoading || pin.count != 6)

                    Button("Bỏ qua (Dùng khóa mới)") {
                        engineManager.dismissE2eeBackupPromptForSession()
                        dismiss()
                    }
                    .buttonStyle(SolidSecondaryButtonStyle())
                    .disabled(isLoading)
                }
                .padding(20)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Khôi phục khóa E2EE")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") {
                        engineManager.dismissE2eeBackupPromptForSession()
                        dismiss()
                    }
                    .disabled(isLoading)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private func restoreBackup() async {
        guard pin.count == 6, let engine = engineManager.engine else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            let pubKey = try await engine.restorePinKeyBackup(pin6Digits: pin)
            engineManager.refreshLocalCoreState()
            HapticFeedback.success()
            onRestored?(pubKey)
            dismiss()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}

/// Màn hình quản lý khóa bảo mật E2EE toàn diện (Sao lưu PIN 6 số, Khôi phục từ Cloud, Xuất/Nhập thủ công Base64, Đồng bộ Public Key).
struct E2eeKeyManagementSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    @State private var exportedKey: String = ""
    @State private var importInput: String = ""
    @State private var showCreatePinBackup: Bool = false
    @State private var showRestorePinBackup: Bool = false
    @State private var isSyncing: Bool = false
    @State private var hasCloudBackup: Bool?
    @State private var feedbackMessage: String?
    @State private var feedbackIsError: Bool = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    pinBackupCard
                    manualBackupCard
                    publicKeySyncCard

                    if let feedbackMessage, !feedbackMessage.isEmpty {
                        Text(feedbackMessage)
                            .font(.caption.weight(.medium))
                            .foregroundColor(feedbackIsError ? AppPalette.danger : AppPalette.success)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .background(feedbackIsError ? AppPalette.dangerSoft : AppPalette.successSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                }
                .padding(18)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Quản lý khóa tin nhắn E2EE")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
            .task {
                if let engine = engineManager.engine {
                    hasCloudBackup = (try? await engine.fetchCloudKeyBackup()) != nil
                }
            }
            .sheet(isPresented: $showCreatePinBackup) {
                CreateE2eePinBackupSheet {
                    hasCloudBackup = true
                    feedbackIsError = false
                    feedbackMessage = "Đã sao lưu khóa E2EE lên Cloud bằng PIN 6 số!"
                }
                .environmentObject(engineManager)
            }
            .sheet(isPresented: $showRestorePinBackup) {
                RestoreE2eePinBackupSheet { _ in
                    feedbackIsError = false
                    feedbackMessage = "Đã khôi phục khóa E2EE và giải mã lại tin nhắn!"
                }
                .environmentObject(engineManager)
            }
        }
    }

    private var pinBackupCard: some View {
        let hasLocalDone = engineManager.engine?.hasPinKeyBackupLocal() == true
        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("Sao lưu đám mây bằng PIN 6 số", systemImage: "icloud.and.arrow.up.fill")
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
                if hasLocalDone || hasCloudBackup == true {
                    Text("Đã sao lưu")
                        .font(.caption2.weight(.bold))
                        .foregroundColor(AppPalette.success)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(AppPalette.successSoft)
                        .clipShape(Capsule())
                }
            }

            Text("Mã hóa khóa riêng tư X25519 bằng Argon2id + ChaCha20-Poly1305. Khi đăng nhập trên thiết bị mới, chỉ cần nhập mã PIN 6 số để mở khóa toàn bộ tin nhắn cũ.")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)

            HStack(spacing: 10) {
                Button {
                    HapticFeedback.light()
                    showCreatePinBackup = true
                } label: {
                    Text(hasCloudBackup == true ? "Đổi PIN sao lưu" : "Tạo bản sao lưu")
                }
                .buttonStyle(SolidPrimaryButtonStyle())

                Button {
                    HapticFeedback.light()
                    showRestorePinBackup = true
                } label: {
                    Text("Khôi phục")
                }
                .buttonStyle(SolidSecondaryButtonStyle())
            }
        }
        .solidCard()
    }

    private var manualBackupCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label("Xuất / Nhập mã khóa thủ công (Base64)", systemImage: "key.fill")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            Button {
                guard let engine = engineManager.engine else { return }
                do {
                    let b64 = try engine.exportE2eeKeyBackup()
                    exportedKey = b64
                    UIPasteboard.general.string = b64
                    HapticFeedback.success()
                    feedbackIsError = false
                    feedbackMessage = "Đã xuất và sao chép mã khóa E2EE vào bộ nhớ tạm. Hãy giữ bí mật!"
                } catch {
                    HapticFeedback.error()
                    feedbackIsError = true
                    feedbackMessage = EngineManager.formatCoreError(error)
                }
            } label: {
                Label("Xuất & Sao chép khóa bí mật", systemImage: "doc.on.doc")
            }
            .buttonStyle(SolidSecondaryButtonStyle())

            if !exportedKey.isEmpty {
                Text(exportedKey)
                    .font(.caption2.monospaced())
                    .foregroundColor(AppPalette.textSecondary)
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    .textSelection(.enabled)
            }

            Divider()

            TextField("Dán chuỗi khóa Base64 để nhập...", text: $importInput, axis: .vertical)
                .lineLimit(2...4)
                .font(.caption.monospaced())
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .padding(10)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

            Button {
                guard let engine = engineManager.engine else { return }
                let trimmed = importInput.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !trimmed.isEmpty else { return }
                do {
                    _ = try engine.importE2eeKeyBackup(backupB64: trimmed)
                    engineManager.refreshLocalCoreState()
                    importInput = ""
                    HapticFeedback.success()
                    feedbackIsError = false
                    feedbackMessage = "Đã nhập khóa E2EE và đồng bộ khóa công khai mới thành công!"
                } catch {
                    HapticFeedback.error()
                    feedbackIsError = true
                    feedbackMessage = EngineManager.formatCoreError(error)
                }
            } label: {
                Text("Nhập khóa & Giải mã lại tin nhắn")
            }
            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: importInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
            .disabled(importInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .solidCard()
    }

    private var publicKeySyncCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label("Đồng bộ khóa công khai X25519", systemImage: "arrow.triangle.2.circlepath")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            if let pub = engineManager.coreStatus?.publicKeyX25519 {
                Text(pub)
                    .font(.caption2.monospaced())
                    .foregroundColor(AppPalette.textSecondary)
                    .textSelection(.enabled)
            }

            Button {
                Task { await syncPublicKey() }
            } label: {
                HStack(spacing: 6) {
                    if isSyncing { MeyinLoadingView() }
                    Text(isSyncing ? "Đang đồng bộ..." : "Đồng bộ Public Key lên máy chủ")
                }
            }
            .buttonStyle(SolidSecondaryButtonStyle())
            .disabled(isSyncing)
        }
        .solidCard()
    }

    private func syncPublicKey() async {
        guard let engine = engineManager.engine, !isSyncing else { return }
        isSyncing = true
        defer { isSyncing = false }
        do {
            try await engine.syncE2eePublicKey()
            HapticFeedback.success()
            feedbackIsError = false
            feedbackMessage = "Đã đồng bộ khóa công khai X25519 lên máy chủ."
        } catch {
            HapticFeedback.error()
            feedbackIsError = true
            feedbackMessage = EngineManager.formatCoreError(error)
        }
    }
}
