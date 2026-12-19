import SwiftUI

struct DeveloperGateView: View {
    @EnvironmentObject private var engineManager: EngineManager

    @State private var apiUrlInput: String = ""

    @State private var isSyncingClock: Bool = false
    @State private var clockSyncMessage: String?
    @State private var clockSyncSuccess: Bool = false

    @State private var isProceeding: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 18) {
                    headerSection

                    deviceIdentityCard
                    serverAndClockCard

                    if let errorMessage, !errorMessage.isEmpty {
                        noticeBanner(text: errorMessage, color: AppPalette.danger, bg: AppPalette.dangerSoft)
                    }

                    Button {
                        proceedToAuth()
                    } label: {
                        HStack(spacing: 10) {
                            if isProceeding {
                                MeyinLoadingView()
                                    .progressViewStyle(CircularProgressViewStyle(tint: .white))
                            } else {
                                Image(systemName: "arrow.right.circle.fill")
                            }
                            Text(isProceeding ? "Đang chuyển..." : "Tiếp tục tới Đăng nhập")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isProceeding || isSyncingClock))
                    .disabled(isProceeding || isSyncingClock)
                }
                .padding(.horizontal, 20)
                .padding(.vertical, 24)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationBarTitleDisplayMode(.inline)
            .onAppear {
                if apiUrlInput.isEmpty {
                    apiUrlInput = engineManager.apiBaseUrl
                }
            }
        }
    }

    private var headerSection: some View {
        VStack(spacing: 8) {
            ZStack {
                Circle()
                    .fill(AppPalette.primarySoft)
                    .frame(width: 68, height: 68)
                Image(systemName: "shield.lefthalf.filled")
                    .font(.system(size: 32, weight: .semibold))
                    .foregroundColor(AppPalette.primary)
            }

            Text("Meyin Developer Gate")
                .font(.title2.bold())
                .foregroundColor(AppPalette.textPrimary)

            if let status = engineManager.coreStatus {
                Text("Rust Core v\(status.coreVersion) · UniFFI · iOS Zero-Trust")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 8)
    }

    private var deviceIdentityCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Định danh thiết bị")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)

            if let status = engineManager.coreStatus {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Device Fingerprint")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                    Text(status.deviceId)
                        .font(.caption.monospaced())
                        .foregroundColor(AppPalette.textPrimary)
                        .textSelection(.enabled)
                }

                Divider()

                VStack(alignment: .leading, spacing: 6) {
                    Text("Khóa công khai X25519")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                    Text(String(status.publicKeyX25519.prefix(32)) + "...")
                        .font(.caption.monospaced())
                        .foregroundColor(AppPalette.secondary)
                        .textSelection(.enabled)
                }
            } else {
                Text("Đang tải trạng thái Rust Core...")
                    .font(.footnote)
                    .foregroundColor(AppPalette.textSecondary)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .solidCard()
    }

    private var serverAndClockCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Kết nối máy chủ & Đồng bộ giờ")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)

            TextField("https://api.duanlqd.tech", text: $apiUrlInput)
                .keyboardType(.URL)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .padding(12)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75)
                )

            Button {
                Task { await checkServerClock() }
            } label: {
                HStack(spacing: 8) {
                    if isSyncingClock {
                        MeyinLoadingView()
                    } else {
                        Image(systemName: "clock.arrow.2.circlepath")
                    }
                    Text(isSyncingClock ? "Đang kiểm tra đồng hồ server..." : "Kiểm tra kết nối & syncServerClock()")
                }
            }
            .buttonStyle(SolidSecondaryButtonStyle())
            .disabled(isSyncingClock || isProceeding)

            if let clockSyncMessage {
                HStack(spacing: 8) {
                    Image(systemName: clockSyncSuccess ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                        .foregroundColor(clockSyncSuccess ? AppPalette.success : AppPalette.warning)
                    Text(clockSyncMessage)
                        .font(.caption)
                        .foregroundColor(clockSyncSuccess ? AppPalette.success : AppPalette.warning)
                }
            } else if let offset = engineManager.lastClockOffsetSecs {
                Text("Độ lệch đồng hồ hiện tại: \(offset)s")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .solidCard()
    }

    private func noticeBanner(text: String, color: Color, bg: Color) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "info.circle.fill")
                .foregroundColor(color)
                .padding(.top, 1)
            Text(text)
                .font(.footnote)
                .foregroundColor(color)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(12)
        .background(bg)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func checkServerClock() async {
        guard !isSyncingClock else { return }
        isSyncingClock = true
        errorMessage = nil
        defer { isSyncingClock = false }

        do {
            try engineManager.updateApiBaseUrl(apiUrlInput)
            let startedAt = Date()
            let offsetSecs = try await engineManager.syncServerClock()
            let elapsedMs = Int(Date().timeIntervalSince(startedAt) * 1000)
            clockSyncSuccess = true
            clockSyncMessage = "Kết nối OK (\(elapsedMs) ms) · Độ lệch đồng hồ: \(offsetSecs)s"
            HapticFeedback.success()
        } catch {
            clockSyncSuccess = false
            clockSyncMessage = "Đồng bộ giờ thất bại: \(EngineManager.formatCoreError(error))"
            HapticFeedback.error()
        }
    }

    private func proceedToAuth() {
        guard !isProceeding else { return }
        isProceeding = true
        errorMessage = nil
        defer { isProceeding = false }

        do {
            if !apiUrlInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                try engineManager.updateApiBaseUrl(apiUrlInput)
            } else {
                engineManager.refreshLocalCoreState()
            }
            HapticFeedback.success()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}
