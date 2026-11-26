import SwiftUI

struct RootRouterView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @ObservedObject private var callManager = CallSessionManager.shared
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        ZStack {
            AppPalette.background.ignoresSafeArea()

            switch engineManager.stage {
            case .loading:
                loadingView
            case .error(let message):
                initErrorView(message: message)
            case .gate:
                DeveloperGateView()
            case .auth:
                AuthView()
            case .main:
                MainHomeView()
            }

            if engineManager.stage == .main && callManager.activeCall != nil {
                CallOverlayView(callManager: callManager)
                    .transition(.opacity)
                    .zIndex(15)
            }

            if engineManager.stage == .main && engineManager.isAppLocked {
                PinLockOverlay()
                    .transition(.opacity)
                    .zIndex(20)
            }

            if let forceUpdate = engineManager.forceUpdateNotice {
                forceUpdateBlockingView(notice: forceUpdate)
                    .zIndex(30)
            }

            if let banReason = engineManager.deviceBannedReason {
                deviceBannedBlockingView(reason: banReason)
                    .zIndex(40)
            }
        }
        .onAppear {
            callManager.startObserving(engineManager: engineManager)
        }
        .onChange(of: scenePhase) { newPhase in
            engineManager.handleScenePhaseChange(newPhase)
        }
    }

    private var loadingView: some View {
        VStack(spacing: 16) {
            Image(systemName: "heart.circle.fill")
                .font(.system(size: 56))
                .foregroundColor(AppPalette.primary)
            Text("DoffZuck")
                .font(.title2.bold())
                .foregroundColor(AppPalette.textPrimary)
            ProgressView("Đang khởi tạo Rust Core...")
                .font(.footnote)
                .foregroundColor(AppPalette.textSecondary)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppPalette.background.ignoresSafeArea())
    }

    private func initErrorView(message: String) -> some View {
        VStack(spacing: 16) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 48))
                .foregroundColor(AppPalette.danger)
            Text("Không thể khởi tạo DoffZuck Core")
                .font(.headline)
                .foregroundColor(AppPalette.textPrimary)
            Text(message)
                .font(.footnote)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 24)
            Button("Thử lại") {
                HapticFeedback.light()
                engineManager.initializeEngine()
            }
            .buttonStyle(SolidPrimaryButtonStyle())
            .padding(.horizontal, 32)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppPalette.background.ignoresSafeArea())
    }

    private func forceUpdateBlockingView(notice: ForceUpdateNotice) -> some View {
        VStack(spacing: 16) {
            Image(systemName: "arrow.down.app.fill")
                .font(.system(size: 52))
                .foregroundColor(AppPalette.primary)
            Text("Cần cập nhật ứng dụng")
                .font(.title3.bold())
                .foregroundColor(AppPalette.textPrimary)
            Text(notice.message.isEmpty ? "Phiên bản hiện tại đã cũ. Vui lòng cập nhật DoffZuck để tiếp tục." : notice.message)
                .font(.subheadline)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
            if let url = URL(string: notice.updateUrl), !notice.updateUrl.isEmpty {
                Link("Cập nhật ngay", destination: url)
                    .font(.headline)
                    .foregroundColor(.white)
                    .frame(maxWidth: .infinity)
                    .frame(height: 48)
                    .background(AppPalette.primary)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
        }
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppPalette.background.ignoresSafeArea())
    }

    private func deviceBannedBlockingView(reason: String) -> some View {
        VStack(spacing: 16) {
            Image(systemName: "hand.raised.fill")
                .font(.system(size: 52))
                .foregroundColor(AppPalette.danger)
            Text("Thiết bị đã bị khóa")
                .font(.title3.bold())
                .foregroundColor(AppPalette.textPrimary)
            Text(reason)
                .font(.subheadline)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
        }
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppPalette.background.ignoresSafeArea())
    }
}
