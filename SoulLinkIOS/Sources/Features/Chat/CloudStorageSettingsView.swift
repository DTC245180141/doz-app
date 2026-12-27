import SwiftUI
import UIKit

/// E2EE X25519 key backup (export/import) and encrypted Cloud Chat Backup (1.0 GB quota) settings.
struct CloudStorageSettingsView: View {
    @EnvironmentObject private var engineManager: EngineManager

    private let maxBatchBytes = 14 * 1024 * 1024 // < 15 MB per batch for Cloudflare Tunnel safety
    private let oneGbBytes: Int64 = 1_073_741_824

    @State private var cloudStatus: CloudStatusRecord?
    @State private var isLoading: Bool = false
    @State private var isSyncing: Bool = false
    @State private var isExportingBackup: Bool = false

    @State private var e2eeFingerprint: String = ""
    @State private var exportedE2eeKeyB64: String?
    @State private var importKeyInput: String = ""
    @State private var showImportKeySheet: Bool = false

    @State private var showPassphraseSheet: Bool = false
    @State private var backupPassphraseInput: String = ""
    @State private var backupPassphraseConfirm: String = ""

    @State private var exportedCloudSummary: String?
    @State private var feedbackMessage: String?
    @State private var feedbackIsError: Bool = false
    @State private var sheetErrorMessage: String?
    @State private var isUpdatingSettings: Bool = false

    private var currentUserId: String {
        engineManager.currentProfile?.id ?? "default"
    }

    private var currentDeviceId: String {
        engineManager.coreStatus?.deviceId ?? engineManager.keychain.loadOrCreateDeviceFingerprint()
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                e2eeKeyBackupSection
                cloudQuotaSection
                cloudSyncActionsSection

                if let feedbackMessage, !feedbackMessage.isEmpty {
                    Text(feedbackMessage)
                        .font(.caption)
                        .foregroundColor(feedbackIsError ? AppPalette.danger : AppPalette.success)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(feedbackIsError ? AppPalette.dangerSoft : AppPalette.successSoft)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
            }
            .padding(16)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .navigationTitle("Khóa E2EE & Sao lưu Cloud")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            loadLocalE2eeMetadata()
            await reloadCloudStatus()
        }
        .sheet(isPresented: $showImportKeySheet) {
            importE2eeKeySheet
        }
        .sheet(isPresented: $showPassphraseSheet) {
            chatBackupPassphraseSheet
        }
    }

    // MARK: - E2EE Key Export / Import

    private var e2eeKeyBackupSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 8) {
                Image(systemName: "key.fill")
                    .foregroundColor(AppPalette.primary)
                Text("Sao lưu khóa định danh E2EE (X25519)")
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
            }

            if !e2eeFingerprint.isEmpty {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Dấu vân tay khóa hiện tại")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                    Text(e2eeFingerprint)
                        .font(.caption.monospaced())
                        .foregroundColor(AppPalette.secondary)
                        .textSelection(.enabled)
                }
                .padding(10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            }

            HStack(spacing: 10) {
                Button {
                    exportE2eeKeyAction()
                } label: {
                    Label("Xuất khóa E2EE", systemImage: "square.and.arrow.up")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(.white)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .background(AppPalette.primary)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }

                Button {
                    HapticFeedback.light()
                    importKeyInput = ""
                    showImportKeySheet = true
                } label: {
                    Label("Nhập khóa E2EE", systemImage: "square.and.arrow.down")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.primary)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .background(AppPalette.primarySoft)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
            }

            if let exported = exportedE2eeKeyB64 {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Mã sao lưu khóa riêng tư (giữ bí mật tuyệt đối):")
                        .font(.caption2.weight(.semibold))
                        .foregroundColor(AppPalette.warning)
                    Text(exported)
                        .font(.caption2.monospaced())
                        .foregroundColor(AppPalette.textPrimary)
                        .textSelection(.enabled)
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                    HStack {
                        Button("Sao chép khóa") {
                            UIPasteboard.general.string = exported
                            feedbackIsError = false
                            feedbackMessage = "Đã sao chép khóa sao lưu E2EE vào bộ nhớ tạm."
                            HapticFeedback.success()
                        }
                        .font(.caption.weight(.bold))
                        .foregroundColor(AppPalette.primary)
                        Spacer()
                        Button("Ẩn") {
                            exportedE2eeKeyB64 = nil
                        }
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                    }
                }
            }
        }
        .solidCard()
    }

    // MARK: - Cloud Quota Card

    private var cloudQuotaSection: some View {
        let usedBytes = cloudStatus?.usedBytes ?? 0
        let quotaBytes = max(1, cloudStatus?.quotaBytes ?? oneGbBytes)
        let usedMb = Double(usedBytes) / (1024.0 * 1024.0)
        let ratio = min(1.0, max(0.0, Double(usedBytes) / Double(quotaBytes)))

        let progressColor: Color = {
            if ratio >= 1.0 { return AppPalette.danger }
            if ratio > 0.8 { return AppPalette.warning }
            return AppPalette.primary
        }()

        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: cloudStatus?.enabled == true ? "icloud.fill" : "icloud.slash")
                    .foregroundColor(progressColor)
                Text(String(format: "Cloud Backup: %.1f MB / 1.0 GB", usedMb))
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(progressColor)
                Spacer()
                if isLoading {
                    MeyinLoadingView()
                }
            }

            ProgressView(value: ratio, total: 1.0)
                .tint(progressColor)

            Text(ratio >= 1.0
                 ? "Đã chạm giới hạn 1.0 GB. Vui lòng dọn bớt dữ liệu cũ."
                 : "Tin nhắn được mã hóa AES-256-GCM cục bộ bằng mật khẩu sao lưu trước khi đồng bộ lên đám mây.")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
        }
        .solidCard()
    }

    // MARK: - Cloud Backup Sync & Export

    private var cloudSyncActionsSection: some View {
        let hasLocalKey = engineManager.keychain.hasChatBackupPassphrase(for: currentUserId)
        return VStack(alignment: .leading, spacing: 12) {
            Toggle(isOn: Binding(
                get: { cloudStatus?.enabled == true },
                set: { wantEnable in
                    Task { await toggleCloudBackup(enable: wantEnable) }
                }
            )) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Bật Sao lưu tin nhắn lên Cloud")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                    Text(hasLocalKey ? "Đã có Mã khóa đoạn chat trên Keychain iOS" : "Cần thiết lập Mã khóa đoạn chat cục bộ")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                }
            }
            .tint(AppPalette.primary)
            .disabled(isSyncing)

            Button {
                HapticFeedback.light()
                backupPassphraseInput = ""
                backupPassphraseConfirm = ""
                showPassphraseSheet = true
            } label: {
                Label("Thiết lập / Đổi Mã khóa đoạn chat", systemImage: "lock.rectangle.on.rectangle")
            }
            .buttonStyle(SolidSecondaryButtonStyle())
            .disabled(isSyncing)

            Button {
                Task { await runCloudBackupSync() }
            } label: {
                HStack(spacing: 8) {
                    if isSyncing {
                        MeyinLoadingView(tint: .white)
                    } else {
                        Image(systemName: "arrow.triangle.2.circlepath.circle.fill")
                    }
                    Text(isSyncing ? "Đang đồng bộ sao lưu..." : "Đồng bộ sao lưu ngay (syncCloudBackupBatch)")
                }
            }
            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSyncing))
            .disabled(isSyncing)

            Button {
                Task { await runExportChatBackup() }
            } label: {
                HStack(spacing: 8) {
                    if isExportingBackup {
                        MeyinLoadingView()
                    } else {
                        Image(systemName: "tray.and.arrow.down.fill")
                    }
                    Text(isExportingBackup ? "Đang tải bản sao lưu Cloud..." : "Kiểm tra & Xuất bản sao lưu Cloud")
                }
            }
            .buttonStyle(SolidSecondaryButtonStyle())
            .disabled(isExportingBackup || isSyncing)

            if let exportedCloudSummary {
                Text(exportedCloudSummary)
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            }
        }
        .solidCard()
    }

    // MARK: - Sheets

    private var importE2eeKeySheet: some View {
        NavigationStack {
            VStack(spacing: 14) {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Dán chuỗi khóa sao lưu E2EE (Base64)")
                        .font(.caption.weight(.medium))
                        .foregroundColor(AppPalette.textSecondary)
                    TextField("Base64 E2EE key backup...", text: $importKeyInput, axis: .vertical)
                        .lineLimit(3...6)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .padding(12)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .solidCard()

                if let sheetErrorMessage, !sheetErrorMessage.isEmpty {
                    Text(sheetErrorMessage)
                        .font(.caption)
                        .foregroundColor(AppPalette.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(10)
                        .background(AppPalette.dangerSoft)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }

                Button("Khôi phục khóa E2EE") {
                    importE2eeKeyAction()
                }
                .buttonStyle(SolidPrimaryButtonStyle(isDisabled: importKeyInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
                .disabled(importKeyInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

                Spacer()
            }
            .padding(20)
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Nhập khóa sao lưu E2EE")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { showImportKeySheet = false }
                }
            }
        }
    }

    private var chatBackupPassphraseSheet: some View {
        NavigationStack {
            VStack(spacing: 14) {
                VStack(alignment: .leading, spacing: 10) {
                    Text("Mã khóa đoạn chat (tối thiểu 6 ký tự)")
                        .font(.caption.weight(.medium))
                        .foregroundColor(AppPalette.textSecondary)
                    SecureField("Nhập mã khóa...", text: $backupPassphraseInput)
                        .padding(12)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    SecureField("Nhập lại mã khóa...", text: $backupPassphraseConfirm)
                        .padding(12)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .solidCard()

                if let sheetErrorMessage, !sheetErrorMessage.isEmpty {
                    Text(sheetErrorMessage)
                        .font(.caption)
                        .foregroundColor(AppPalette.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(10)
                        .background(AppPalette.dangerSoft)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }

                Button("Lưu mã khóa & Đồng bộ cài đặt") {
                    Task { await saveBackupPassphrase() }
                }
                .buttonStyle(SolidPrimaryButtonStyle(isDisabled: backupPassphraseInput.count < 6 || isUpdatingSettings))
                .disabled(backupPassphraseInput.count < 6 || isUpdatingSettings)

                Spacer()
            }
            .padding(20)
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Mã khóa sao lưu Cloud")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { showPassphraseSheet = false }
                }
            }
        }
    }

    // MARK: - Actions

    private func loadLocalE2eeMetadata() {
        if let engine = engineManager.engine {
            e2eeFingerprint = engine.getE2eeKeyFingerprint()
        }
    }

    private func exportE2eeKeyAction() {
        guard let engine = engineManager.engine else { return }
        do {
            exportedE2eeKeyB64 = try engine.exportE2eeKeyBackup()
            feedbackIsError = false
            feedbackMessage = "Đã xuất khóa sao lưu E2EE thành công."
            HapticFeedback.success()
        } catch {
            feedbackIsError = true
            feedbackMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func importE2eeKeyAction() {
        guard let engine = engineManager.engine else { return }
        sheetErrorMessage = nil
        let clean = importKeyInput.trimmingCharacters(in: .whitespacesAndNewlines)
        do {
            let newFingerprint = try engine.importE2eeKeyBackup(backupB64: clean)
            e2eeFingerprint = newFingerprint
            showImportKeySheet = false
            feedbackIsError = false
            feedbackMessage = "Đã nhập khóa E2EE mới. Khởi động lại phiên để áp dụng hoàn toàn."
            HapticFeedback.success()
        } catch {
            sheetErrorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func reloadCloudStatus() async {
        guard let engine = engineManager.engine else { return }
        isLoading = true
        defer { isLoading = false }
        do {
            cloudStatus = try await engine.fetchCloudStatus()
        } catch {
            feedbackIsError = true
            feedbackMessage = EngineManager.formatCoreError(error)
        }
    }

    private func toggleCloudBackup(enable: Bool) async {
        guard let engine = engineManager.engine, !isUpdatingSettings else { return }
        if enable && !engineManager.keychain.hasChatBackupPassphrase(for: currentUserId) {
            sheetErrorMessage = nil
            showPassphraseSheet = true
            return
        }
        isUpdatingSettings = true
        defer { isUpdatingSettings = false }
        do {
            cloudStatus = try await engine.updateCloudSettings(
                cloudBackupEnabled: enable,
                chatKeySalt: nil,
                chatKeyVerifier: nil,
                activeDeviceId: currentDeviceId
            )
            feedbackIsError = false
            feedbackMessage = enable ? "Đã bật Cloud Backup." : "Đã tắt Cloud Backup."
            HapticFeedback.success()
        } catch {
            feedbackIsError = true
            feedbackMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func saveBackupPassphrase() async {
        guard backupPassphraseInput.count >= 6, !isUpdatingSettings else { return }
        sheetErrorMessage = nil
        guard backupPassphraseInput == backupPassphraseConfirm else {
            sheetErrorMessage = "Mã khóa xác nhận không khớp."
            HapticFeedback.error()
            return
        }
        guard let engine = engineManager.engine else { return }

        isUpdatingSettings = true
        defer { isUpdatingSettings = false }

        let passphrase = backupPassphraseInput
        let derived = engineManager.keychain.deriveChatBackupSaltAndVerifier(
            passphrase: passphrase,
            userId: currentUserId
        )

        do {
            cloudStatus = try await engine.updateCloudSettings(
                cloudBackupEnabled: true,
                chatKeySalt: derived.saltB64,
                chatKeyVerifier: derived.verifierHex,
                activeDeviceId: currentDeviceId
            )
            engineManager.keychain.saveChatBackupPassphrase(passphrase, for: currentUserId)
            showPassphraseSheet = false
            feedbackIsError = false
            feedbackMessage = "Đã lưu Mã khóa đoạn chat vào iOS Keychain và kích hoạt Cloud Backup."
            HapticFeedback.success()
        } catch {
            sheetErrorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func runCloudBackupSync() async {
        guard let engine = engineManager.engine, !isSyncing else { return }
        guard engineManager.keychain.hasChatBackupPassphrase(for: currentUserId) else {
            showPassphraseSheet = true
            return
        }

        isSyncing = true
        feedbackMessage = nil
        defer { isSyncing = false }

        let keychain = engineManager.keychain
        let userId = currentUserId
        let batchLimit = maxBatchBytes

        do {
            let batches: [[CloudBackupSyncItemInput]] = try await Task.detached(priority: .userInitiated) {
                let sources = try engine.getLocalMessagesForCloudBackup()
                var allBatches: [[CloudBackupSyncItemInput]] = []
                var currentBatch: [CloudBackupSyncItemInput] = []
                var currentBytes = 0

                for msg in sources {
                    guard let encrypted = keychain.encryptCloudBackupMessage(
                        plaintext: msg.plaintext,
                        userId: userId
                    ) else { continue }

                    let item = CloudBackupSyncItemInput(
                        messageId: msg.id,
                        peerId: msg.peerId,
                        msgType: msg.msgType,
                        encryptedPayload: encrypted.ciphertextB64,
                        nonce: encrypted.nonceB64,
                        createdAt: msg.createdAt
                    )
                    let size = item.encryptedPayload.utf8.count
                    if currentBytes + size > batchLimit && !currentBatch.isEmpty {
                        allBatches.append(currentBatch)
                        currentBatch = []
                        currentBytes = 0
                    }
                    currentBatch.append(item)
                    currentBytes += size
                }
                if !currentBatch.isEmpty {
                    allBatches.append(currentBatch)
                }
                return allBatches
            }.value

            var totalSynced: UInt64 = 0
            for batch in batches {
                let res = try await engine.syncCloudBackupBatch(items: batch)
                totalSynced += res.syncedCount
            }

            feedbackIsError = false
            feedbackMessage = "Đã đồng bộ an toàn \(totalSynced) tin nhắn mã hóa lên Cloud."
            HapticFeedback.success()
            await reloadCloudStatus()
        } catch {
            feedbackIsError = true
            feedbackMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func runExportChatBackup() async {
        guard let engine = engineManager.engine, !isExportingBackup else { return }
        isExportingBackup = true
        feedbackMessage = nil
        defer { isExportingBackup = false }

        do {
            let exportRecord = try await engine.exportChatBackup(before: nil, limit: 100)
            let totalBytes = exportRecord.items.reduce(Int64(0)) { $0 + $1.payloadSizeBytes }
            let kb = Double(totalBytes) / 1024.0
            exportedCloudSummary = String(
                format: "Đã xuất %d bản ghi mã hóa từ Cloud (%.1f KB)%@.",
                exportRecord.items.count,
                kb,
                exportRecord.hasMore ? " · Còn thêm dữ liệu cũ hơn" : ""
            )
            feedbackIsError = false
            feedbackMessage = "Kiểm tra bản sao lưu Cloud thành công."
            HapticFeedback.success()
        } catch {
            feedbackIsError = true
            feedbackMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}
