import SwiftUI

struct RootRouterView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @ObservedObject private var callManager = CallSessionManager.shared
    @Environment(\.scenePhase) private var scenePhase

    private var sessionKickedPresentedBinding: Binding<Bool> {
        Binding(
            get: { engineManager.sessionKickedNotice != nil },
            set: { if !$0 { engineManager.dismissSessionKickedNotice() } }
        )
    }

    var body: some View {
        GeometryReader { proxy in
            let boundedWidth: CGFloat? = proxy.size.width > 0 ? proxy.size.width : nil
            let minHeight = max(proxy.size.height, 0)
            rootLayersStack(boundedWidth: boundedWidth, minHeight: minHeight)
                .frame(width: boundedWidth)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .animation(MeyinMotion.standard, value: engineManager.stage)
                .animation(MeyinMotion.standard, value: engineManager.isAppLocked)
                .animation(MeyinMotion.standard, value: callManager.activeCall != nil)
                .onAppear {
                    layoutMetrics.update(for: proxy.size)
                }
                .onChange(of: proxy.size) { newSize in
                    layoutMetrics.update(for: newSize)
                }
        }
        .background(AppPalette.background.ignoresSafeArea())
        .onAppear {
            callManager.startObserving(engineManager: engineManager)
        }
        .onOpenURL { url in
            engineManager.handleIncomingDeepLink(url)
        }
        .onChange(of: scenePhase) { newPhase in
            engineManager.handleScenePhaseChange(newPhase)
        }
        .alert("Tài khoản đã đăng nhập ở nơi khác", isPresented: sessionKickedPresentedBinding) {
            Button("Đã hiểu", role: .cancel) {
                engineManager.dismissSessionKickedNotice()
            }
        } message: {
            Text(verbatim: engineManager.sessionKickedNotice?.formattedMessage ?? "")
        }
    }

    private func rootLayersStack(boundedWidth: CGFloat?, minHeight: CGFloat) -> some View {
        ZStack {
            AppPalette.background.ignoresSafeArea()

            Group {
                switch engineManager.stage {
                case .loading:
                    loadingView(maxWidth: boundedWidth, minHeight: minHeight)
                case .error(let message):
                    initErrorView(message: message, maxWidth: boundedWidth, minHeight: minHeight)
                case .gate:
                    DeveloperGateView()
                case .auth:
                    AuthView()
                case .main:
                    MainHomeView()
                }
            }
            .frame(width: boundedWidth)
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            if engineManager.stage == .main && callManager.activeCall != nil {
                CallOverlayView(callManager: callManager)
                    .frame(width: boundedWidth)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .transition(.opacity)
                    .zIndex(15)
            }

            if engineManager.stage == .main && engineManager.isLockedGracePeriod {
                GracePeriodView()
                    .frame(width: boundedWidth)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .transition(.opacity)
                    .zIndex(20)
            }

            if engineManager.stage == .main && engineManager.isAppLocked {
                PinLockOverlay()
                    .frame(width: boundedWidth)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .transition(.opacity)
                    .zIndex(25)
            }

            if let forceUpdate = engineManager.forceUpdateNotice,
               forceUpdate.minSupportedVersionCode > EngineManager.resolvedAppVersionCode() {
                forceUpdateBlockingView(notice: forceUpdate, maxWidth: boundedWidth, minHeight: minHeight)
                    .zIndex(30)
            }

            if engineManager.shouldShowAppSwitcherPrivacyMask && (scenePhase == .inactive || scenePhase == .background) {
                privacyShieldView(maxWidth: boundedWidth, minHeight: minHeight)
                    .zIndex(35)
            }

            if let banReason = engineManager.deviceBannedReason {
                deviceBannedBlockingView(reason: banReason, maxWidth: boundedWidth, minHeight: minHeight)
                    .zIndex(40)
            }
        }
    }

    private func blockingContainer<Content: View>(
        maxWidth: CGFloat?,
        minHeight: CGFloat,
        @ViewBuilder content: () -> Content
    ) -> some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(spacing: 16) {
                content()
            }
            .multilineTextAlignment(.center)
            .padding(.horizontal, 24)
            .padding(.vertical, 32)
            .frame(maxWidth: maxWidth ?? .infinity)
            .frame(minHeight: minHeight)
        }
        .frame(width: maxWidth)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppPalette.background.ignoresSafeArea())
    }

    private func loadingView(maxWidth: CGFloat?, minHeight: CGFloat) -> some View {
        ZStack {
            MeyinLuminousBackground(darkScrimOpacity: 0.24, lightScrimOpacity: 0.04)

            VStack(spacing: 14) {
                MeyinRefreshIndicator(size: 52, isRefreshing: true)
                Text("Meyin")
                    .font(.title2.bold())
                    .foregroundColor(.white)
                    .shadow(color: .black.opacity(0.25), radius: 6, y: 2)
                Text("Đang khởi tạo...")
                    .font(.footnote)
                    .foregroundColor(.white.opacity(0.88))
            }
            .multilineTextAlignment(.center)
            .padding(.horizontal, 24)
            .frame(maxWidth: maxWidth ?? .infinity)
            .frame(minHeight: minHeight)
        }
        .frame(width: maxWidth)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func initErrorView(message: String, maxWidth: CGFloat?, minHeight: CGFloat) -> some View {
        blockingContainer(maxWidth: maxWidth, minHeight: minHeight) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 48))
                .foregroundColor(AppPalette.danger)
            Text("Không thể khởi tạo Meyin Core")
                .font(.headline)
                .foregroundColor(AppPalette.textPrimary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .fixedSize(horizontal: false, vertical: true)
            Text(message)
                .font(.footnote)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .fixedSize(horizontal: false, vertical: true)
            Button("Thử lại") {
                HapticFeedback.light()
                engineManager.initializeEngine()
            }
            .buttonStyle(SolidPrimaryButtonStyle())
            .padding(.top, 4)
        }
    }

    private func forceUpdateBlockingView(notice: ForceUpdateNotice, maxWidth: CGFloat?, minHeight: CGFloat) -> some View {
        blockingContainer(maxWidth: maxWidth, minHeight: minHeight) {
            Image(systemName: "arrow.down.app.fill")
                .font(.system(size: 52))
                .foregroundColor(AppPalette.primary)
            Text("Cần cập nhật ứng dụng")
                .font(.title3.bold())
                .foregroundColor(AppPalette.textPrimary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .fixedSize(horizontal: false, vertical: true)
            Text(notice.message.isEmpty ? "Phiên bản hiện tại đã cũ. Vui lòng cập nhật Meyin để tiếp tục." : notice.message)
                .font(.subheadline)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .fixedSize(horizontal: false, vertical: true)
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
    }

    @ViewBuilder
    private func privacyShieldView(maxWidth: CGFloat?, minHeight: CGFloat) -> some View {
        ZStack {
            MeyinLuminousBackground(darkScrimOpacity: 0.35, lightScrimOpacity: 0.12)
            VStack(spacing: 12) {
                Image(systemName: "lock.shield.fill")
                    .font(.system(size: 46, weight: .semibold))
                    .foregroundColor(.white)
                Text("Meyin")
                    .font(.title2.bold())
                    .foregroundColor(.white)
            }
            .frame(maxWidth: maxWidth ?? .infinity)
            .frame(minHeight: minHeight)
        }
        .frame(width: maxWidth)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .allowsHitTesting(false)
    }

    private func deviceBannedBlockingView(reason: String, maxWidth: CGFloat?, minHeight: CGFloat) -> some View {
        blockingContainer(maxWidth: maxWidth, minHeight: minHeight) {
            Image(systemName: "hand.raised.fill")
                .font(.system(size: 52))
                .foregroundColor(AppPalette.danger)
            Text("Thiết bị đã bị khóa")
                .font(.title3.bold())
                .foregroundColor(AppPalette.textPrimary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .fixedSize(horizontal: false, vertical: true)
            Text(reason)
                .font(.subheadline)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}
