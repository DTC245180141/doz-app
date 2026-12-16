import SwiftUI

struct GracePeriodView: View {
    @ObservedObject private var engineManager = EngineManager.shared

    @State private var isReactivating: Bool = false
    @State private var errorMessage: String?

    private var formattedDeadline: String? {
        guard let raw = engineManager.graceExpiresAt?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty else {
            return nil
        }

        let isoWithFrac = ISO8601DateFormatter()
        isoWithFrac.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let isoPlain = ISO8601DateFormatter()
        isoPlain.formatOptions = [.withInternetDateTime]

        if let date = isoWithFrac.date(from: raw) ?? isoPlain.date(from: raw) {
            let display = DateFormatter()
            display.locale = Locale(identifier: "vi_VN")
            display.dateFormat = "HH:mm · dd/MM/yyyy"
            return display.string(from: date)
        }
        return raw
    }

    var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(spacing: 20) {
                ZStack {
                    Circle()
                        .fill(AppPalette.warningSoft)
                        .frame(width: 84, height: 84)
                    Image(systemName: "clock.badge.exclamationmark.fill")
                        .font(.system(size: 38, weight: .semibold))
                        .foregroundColor(AppPalette.warning)
                }

                VStack(spacing: 8) {
                    Text("Tài khoản đang trong thời gian chờ xóa")
                        .font(.title3.bold())
                        .foregroundColor(AppPalette.textPrimary)
                        .multilineTextAlignment(.center)

                    Text("Tài khoản của bạn hiện đang bị tạm khóa trong giai đoạn ân hạn (Grace Period). Bạn có thể khôi phục ngay để tiếp tục sử dụng bình thường, hoặc đăng xuất nếu muốn dùng tài khoản khác.")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textSecondary)
                        .multilineTextAlignment(.center)
                }

                if let deadline = formattedDeadline {
                    VStack(spacing: 6) {
                        Text("Thời hạn xóa vĩnh viễn dự kiến")
                            .font(.caption.weight(.medium))
                            .foregroundColor(AppPalette.textSecondary)
                        Text(deadline)
                            .font(.headline.monospacedDigit())
                            .foregroundColor(AppPalette.danger)
                    }
                    .frame(maxWidth: .infinity)
                    .solidCard()
                }

                if let errorMessage, !errorMessage.isEmpty {
                    HStack(alignment: .top, spacing: 8) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .foregroundColor(AppPalette.danger)
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundColor(AppPalette.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .padding(12)
                    .background(AppPalette.dangerSoft)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                VStack(spacing: 10) {
                    Button {
                        Task { await handleReactivate() }
                    } label: {
                        HStack(spacing: 8) {
                            if isReactivating {
                                ProgressView()
                                    .progressViewStyle(CircularProgressViewStyle(tint: .white))
                            } else {
                                Image(systemName: "arrow.uturn.backward.circle.fill")
                            }
                            Text(isReactivating ? "Đang khôi phục..." : "Khôi phục tài khoản")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isReactivating))
                    .disabled(isReactivating)

                    Button {
                        HapticFeedback.light()
                        engineManager.logout(notice: nil)
                    } label: {
                        Text("Đăng xuất khỏi thiết bị")
                    }
                    .buttonStyle(SolidSecondaryButtonStyle())
                    .disabled(isReactivating)
                }
                .padding(.top, 4)
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 36)
            .frame(maxWidth: .infinity)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppPalette.background.ignoresSafeArea())
    }

    private func handleReactivate() async {
        guard !isReactivating else { return }
        isReactivating = true
        errorMessage = nil
        defer { isReactivating = false }

        do {
            let result = try await EngineManager.shared.reactivateAccount()
            if result.reactivated || result.accountStatus.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() == "ACTIVE" {
                EngineManager.shared.isLockedGracePeriod = false
                EngineManager.shared.graceExpiresAt = nil
                EngineManager.shared.triggerFullRealtimeSync(force: true)
                HapticFeedback.success()
            } else {
                errorMessage = "Không thể khôi phục tài khoản (trạng thái: \(result.accountStatus))."
                HapticFeedback.error()
            }
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}
