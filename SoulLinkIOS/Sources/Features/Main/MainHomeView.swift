import SwiftUI

enum MainTab: Int, CaseIterable, Identifiable {
    case home = 0
    case notifications = 1
    case market = 2
    case friends = 3
    case profile = 4

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .home:
            return "Trang chủ"
        case .notifications:
            return "Thông báo"
        case .market:
            return "Cửa hàng"
        case .friends:
            return "Bạn bè"
        case .profile:
            return "Hồ sơ"
        }
    }

    var systemImage: String {
        switch self {
        case .home:
            return "house.fill"
        case .notifications:
            return "bell.fill"
        case .market:
            return "storefront.fill"
        case .friends:
            return "safari.fill"
        case .profile:
            return "person.fill"
        }
    }
}

/// 5-Tab root shell mirroring `SoulLinkApp.kt` (`Trang chủ`, `Thông báo`, `Cửa hàng`, `Bạn bè`, `Hồ sơ`)
/// with a `.safeAreaInset(edge: .bottom)` Floating Tab Bar and adaptive top headers across all iPhone sizes.
struct MainHomeView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics

    @State private var selectedTab: MainTab = .home
    @State private var visitedTabs: Set<MainTab> = [.home]
    @State private var showMessagesSubScreen: Bool = false
    @State private var showCoupleSubScreen: Bool = false
    @State private var showCommunityGroupsSubScreen: Bool = false
    @State private var showCloudStorageSettings: Bool = false
    @State private var showPinSettingsSheet: Bool = false
    @State private var openCccdOnProfileAppear: Bool = false

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if selectedTab != .home {
                    subTabTopHeader
                    Divider().opacity(0.45)
                }

                ZStack {
                    if visitedTabs.contains(.home) {
                        FeedTabView(
                            onOpenMessages: { showMessagesSubScreen = true },
                            onOpenCouple: { showCoupleSubScreen = true },
                            onOpenCommunityGroups: { showCommunityGroupsSubScreen = true }
                        )
                        .opacity(selectedTab == .home ? 1 : 0)
                        .allowsHitTesting(selectedTab == .home)
                        .accessibilityHidden(selectedTab != .home)
                    }

                    if visitedTabs.contains(.notifications) {
                        NotificationsTabView(
                            onOpenFriendsTab: { selectTab(.friends) },
                            onOpenCouple: { showCoupleSubScreen = true },
                            onOpenCommunityGroups: { showCommunityGroupsSubScreen = true }
                        )
                        .opacity(selectedTab == .notifications ? 1 : 0)
                        .allowsHitTesting(selectedTab == .notifications)
                        .accessibilityHidden(selectedTab != .notifications)
                    }

                    if visitedTabs.contains(.market) {
                        MarketView(
                            onNavigateToCccdVerification: {
                                openCccdOnProfileAppear = true
                                selectTab(.profile)
                            }
                        )
                        .opacity(selectedTab == .market ? 1 : 0)
                        .allowsHitTesting(selectedTab == .market)
                        .accessibilityHidden(selectedTab != .market)
                    }

                    if visitedTabs.contains(.friends) {
                        FriendsAreaView()
                            .opacity(selectedTab == .friends ? 1 : 0)
                            .allowsHitTesting(selectedTab == .friends)
                            .accessibilityHidden(selectedTab != .friends)
                    }

                    if visitedTabs.contains(.profile) {
                        ProfileView(
                            onOpenCloudStorage: { showCloudStorageSettings = true },
                            onOpenPinSettings: { showPinSettingsSheet = true },
                            onOpenCouple: { showCoupleSubScreen = true },
                            openCccdOnAppear: $openCccdOnProfileAppear
                        )
                        .opacity(selectedTab == .profile ? 1 : 0)
                        .allowsHitTesting(selectedTab == .profile)
                        .accessibilityHidden(selectedTab != .profile)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(AppPalette.background.ignoresSafeArea())
            .safeAreaInset(edge: .bottom, spacing: 0) {
                floatingBottomTabBar
            }
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(isPresented: $showMessagesSubScreen) {
                MessagesView()
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showCoupleSubScreen) {
                CoupleView(
                    onOpenMessages: {
                        showCoupleSubScreen = false
                        showMessagesSubScreen = true
                    },
                    onOpenFriendsTab: {
                        showCoupleSubScreen = false
                        selectTab(.friends)
                    }
                )
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
                .toolbar(.visible, for: .navigationBar)
                .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showCommunityGroupsSubScreen) {
                CommunityGroupsBrowserView()
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showCloudStorageSettings) {
                CloudStorageSettingsView()
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
        }
        .sheet(isPresented: $showPinSettingsSheet) {
            PinSecuritySettingsSheet()
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
        }
    }

    private func selectTab(_ tab: MainTab) {
        visitedTabs.insert(tab)
        selectedTab = tab
    }

    // MARK: - Sub-Tab Adaptive Top Header (Notifications / Market / Friends / Profile)

    private var subTabTopHeader: some View {
        let iconSize = layoutMetrics.headerIconSize
        let iconFont = layoutMetrics.headerIconFontSize

        return HStack(spacing: layoutMetrics.isCompact ? 8 : 10) {
            Text(selectedTab.title)
                .font(.system(size: layoutMetrics.isCompact ? 19 : 21, weight: .bold, design: .rounded))
                .foregroundColor(AppPalette.textPrimary)
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .layoutPriority(2)

            wsConnectionPill
                .layoutPriority(0)

            Spacer(minLength: 6)

            Button {
                HapticFeedback.light()
                showCoupleSubScreen = true
            } label: {
                Image(systemName: "heart.fill")
                    .font(.system(size: iconFont, weight: .semibold))
                    .foregroundColor(AppPalette.primary)
                    .frame(width: iconSize, height: iconSize)
                    .aspectRatio(1, contentMode: .fit)
                    .background(AppPalette.primarySoft)
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .fixedSize()
            .accessibilityLabel("Mở Couple")

            Button {
                HapticFeedback.light()
                showMessagesSubScreen = true
            } label: {
                Image(systemName: "bubble.left.and.bubble.right.fill")
                    .font(.system(size: iconFont, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: iconSize, height: iconSize)
                    .aspectRatio(1, contentMode: .fit)
                    .background(AppPalette.surface)
                    .clipShape(Circle())
                    .overlay(
                        Circle()
                            .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
                    )
                    .overlay(alignment: .topTrailing) {
                        if engineManager.unreadMessagesCount > 0 {
                            Text(engineManager.unreadMessagesCount > 99 ? "99+" : "\(engineManager.unreadMessagesCount)")
                                .font(.system(size: 9, weight: .bold))
                                .foregroundColor(.white)
                                .padding(.horizontal, 4)
                                .padding(.vertical, 1)
                                .background(AppPalette.danger)
                                .clipShape(Capsule())
                                .offset(x: 4, y: -3)
                        }
                    }
            }
            .buttonStyle(.plain)
            .fixedSize()
            .accessibilityLabel("Mở Tin nhắn")
        }
        .padding(.horizontal, layoutMetrics.horizontalPadding)
        .padding(.vertical, layoutMetrics.isCompact ? 8 : 10)
        .frame(maxWidth: .infinity)
        .background(AppPalette.canvas)
    }

    // MARK: - Bottom Floating Tab Bar (Separated via .safeAreaInset(edge: .bottom))

    private var floatingBottomTabBar: some View {
        HStack(spacing: layoutMetrics.isCompact ? 2 : 4) {
            ForEach(MainTab.allCases) { tab in
                let isSelected = selectedTab == tab
                Button {
                    HapticFeedback.light()
                    selectTab(tab)
                } label: {
                    VStack(spacing: layoutMetrics.isCompact ? 2 : 3) {
                        ZStack(alignment: .topTrailing) {
                            Image(systemName: tab.systemImage)
                                .font(.system(size: layoutMetrics.isCompact ? 17 : 19, weight: .semibold))
                                .frame(width: 24, height: 22)

                            if tab == .notifications && engineManager.unreadNotificationsCount > 0 {
                                Text(engineManager.unreadNotificationsCount > 99 ? "99+" : "\(engineManager.unreadNotificationsCount)")
                                    .font(.system(size: 8, weight: .bold))
                                    .foregroundColor(.white)
                                    .padding(.horizontal, 4)
                                    .padding(.vertical, 1)
                                    .background(AppPalette.danger)
                                    .clipShape(Capsule())
                                    .offset(x: 8, y: -4)
                            }
                        }

                        Text(tab.title)
                            .font(.system(size: layoutMetrics.isCompact ? 9.5 : 10.5, weight: isSelected ? .bold : .medium))
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                    }
                    .foregroundColor(isSelected ? AppPalette.primary : AppPalette.textSecondary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, layoutMetrics.isCompact ? 7 : 9)
                    .background(
                        isSelected
                            ? AppPalette.primarySoft
                            : Color.clear
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(tab.title)
            }
        }
        .padding(.horizontal, layoutMetrics.isCompact ? 6 : 8)
        .padding(.vertical, 6)
        .background(AppPalette.canvas)
        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
        )
        .shadow(color: Color.black.opacity(0.08), radius: 10, x: 0, y: 4)
        .padding(.horizontal, layoutMetrics.horizontalPadding)
        .padding(.top, 6)
        .padding(.bottom, 6)
        .frame(maxWidth: .infinity)
    }

    // MARK: - Top Bar Status Pill (Real Rust Core WebSocket & Network Status)

    private var wsConnectionPill: some View {
        let badge = engineManager.connectionBadgeStatus
        let dotColor: Color = {
            switch badge {
            case .connected:
                return AppPalette.success
            case .connecting, .reconnecting:
                return AppPalette.warning
            case .disconnected:
                return AppPalette.danger
            }
        }()

        return Button {
            if !badge.isConnected {
                HapticFeedback.light()
                engineManager.reconnectRealtimeNow(triggerFullSync: true)
            }
        } label: {
            HStack(spacing: 5) {
                Circle()
                    .fill(dotColor)
                    .frame(width: 7, height: 7)
                    .aspectRatio(1, contentMode: .fit)
                Text(badge.label)
                    .font(.caption2.weight(.semibold))
                    .foregroundColor(badge.isConnected ? AppPalette.textSecondary : dotColor)
                    .lineLimit(1)
            }
            .padding(.horizontal, 8)
            .padding(.vertical, 4)
            .background(badge.isConnected ? AppPalette.surface : dotColor.opacity(0.12))
            .clipShape(Capsule())
            .fixedSize(horizontal: true, vertical: false)
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Trạng thái kết nối: \(badge.label)")
    }
}
