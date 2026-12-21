import SwiftUI

struct GracePeriodView: View {
    @ObservedObject private var engineManager = EngineManager.shared

    @State private var isReactivating: Bool = false
    @State private var errorMessage: String?
    @State private var showLogoutConfirm: Bool = false

    private var expirationDate: Date? {
        EngineManager.parseIso8601Date(engineManager.graceExpiresAt)
    }

    private static let deadlineFormatterLock = NSLock()
    private static let deadlineFormatter: DateFormatter = {
        let display = DateFormatter()
        display.locale = Locale(identifier: "vi_VN")
        display.dateFormat = "HH:mm · dd/MM/yyyy"
        return display
    }()

    private var formattedDeadline: String? {
        if let date = expirationDate {
            Self.deadlineFormatterLock.lock()
            defer { Self.deadlineFormatterLock.unlock() }
            return Self.deadlineFormatter.string(from: date)
        }
        let raw = engineManager.graceExpiresAt?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return raw.isEmpty ? nil : raw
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
                    Text("Tài khoản đang trong thời gian chờ xóa (7 ngày)")
                        .font(.title3.bold())
                        .foregroundColor(AppPalette.textPrimary)
                        .multilineTextAlignment(.center)

                    Text("Tài khoản của bạn hiện đang bị tạm khóa trong giai đoạn ân hạn (Grace Period). Nếu không khôi phục hoặc gửi khiếu nại trước hạn, hệ thống sẽ tự động xóa vĩnh viễn tài khoản và toàn bộ dữ liệu sau 7 ngày.")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textSecondary)
                        .multilineTextAlignment(.center)
                }

                countdownCard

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
                        HapticFeedback.light()
                        Task { await handleReactivate() }
                    } label: {
                        HStack(spacing: 8) {
                            if isReactivating {
                                MeyinLoadingView()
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
                        showLogoutConfirm = true
                    } label: {
                        Label("Đăng xuất an toàn", systemImage: "rectangle.portrait.and.arrow.right")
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
        .alert("Đăng xuất khỏi thiết bị?", isPresented: $showLogoutConfirm) {
            Button("Hủy", role: .cancel) {}
            Button("Đăng xuất", role: .destructive) {
                HapticFeedback.medium()
                engineManager.logout(notice: nil)
            }
        } message: {
            Text("Phiên hiện tại sẽ được đóng an toàn và ngắt kết nối thời gian thực. Bạn vẫn có thể đăng nhập lại để khôi phục trước khi hết hạn 7 ngày.")
        }
    }

    private var countdownCard: some View {
        TimelineView(.periodic(from: .now, by: 1.0)) { context in
            let remaining = expirationDate.map { max(0, Int($0.timeIntervalSince(context.date))) }

            VStack(spacing: 8) {
                Text("Thời gian còn lại trước khi xóa vĩnh viễn")
                    .font(.caption.weight(.medium))
                    .foregroundColor(AppPalette.textSecondary)

                if let remaining {
                    if remaining <= 0 {
                        Text("Đã hết thời hạn ân hạn 7 ngày")
                            .font(.headline.weight(.bold))
                            .foregroundColor(AppPalette.danger)
                    } else {
                        let days = remaining / 86_400
                        let hours = (remaining % 86_400) / 3_600
                        let minutes = (remaining % 3_600) / 60
                        let seconds = remaining % 60
                        Text(String(format: "Còn %d ngày %02d:%02d:%02d", days, hours, minutes, seconds))
                            .font(.title3.bold().monospacedDigit())
                            .foregroundColor(AppPalette.danger)
                    }
                } else {
                    Text("Trong vòng 7 ngày ân hạn")
                        .font(.headline.weight(.bold))
                        .foregroundColor(AppPalette.warning)
                }

                if let deadline = formattedDeadline {
                    Divider().opacity(0.45)
                    Text("Hạn cuối dự kiến: \(deadline)")
                        .font(.caption.monospacedDigit())
                        .foregroundColor(AppPalette.textSecondary)
                }
            }
            .frame(maxWidth: .infinity)
            .solidCard()
        }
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
                await EngineManager.shared.refreshProfile()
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
