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
/// with top-bar navigation triggers for `Tin nhắn` and `Couple` sub-screens on iOS 16.0.
struct MainHomeView: View {
    @EnvironmentObject private var engineManager: EngineManager

    @State private var selectedTab: MainTab = .home
    @State private var showMessagesSubScreen: Bool = false
    @State private var showCoupleSubScreen: Bool = false
    @State private var showCommunityGroupsSubScreen: Bool = false
    @State private var showCloudStorageSettings: Bool = false
    @State private var showPinSettingsSheet: Bool = false
    @State private var openCccdOnProfileAppear: Bool = false

    var body: some View {
        NavigationStack {
            TabView(selection: $selectedTab) {
                FeedTabView(
                    onOpenMessages: { showMessagesSubScreen = true },
                    onOpenCouple: { showCoupleSubScreen = true },
                    onOpenCommunityGroups: { showCommunityGroupsSubScreen = true }
                )
                    .tabItem {
                        Label(MainTab.home.title, systemImage: MainTab.home.systemImage)
                    }
                    .tag(MainTab.home)

                NotificationsTabView(
                    onOpenFriendsTab: { selectedTab = .friends },
                    onOpenCouple: { showCoupleSubScreen = true },
                    onOpenCommunityGroups: { showCommunityGroupsSubScreen = true }
                )
                    .tabItem {
                        Label(MainTab.notifications.title, systemImage: MainTab.notifications.systemImage)
                    }
                    .badge(engineManager.unreadNotificationsCount)
                    .tag(MainTab.notifications)

                MarketView(
                    onNavigateToCccdVerification: {
                        openCccdOnProfileAppear = true
                        selectedTab = .profile
                    }
                )
                    .tabItem {
                        Label(MainTab.market.title, systemImage: MainTab.market.systemImage)
                    }
                    .tag(MainTab.market)

                FriendsAreaView()
                    .tabItem {
                        Label(MainTab.friends.title, systemImage: MainTab.friends.systemImage)
                    }
                    .tag(MainTab.friends)

                ProfileView(
                    onOpenCloudStorage: { showCloudStorageSettings = true },
                    onOpenPinSettings: { showPinSettingsSheet = true },
                    onOpenCouple: { showCoupleSubScreen = true },
                    openCccdOnAppear: $openCccdOnProfileAppear
                )
                    .tabItem {
                        Label(MainTab.profile.title, systemImage: MainTab.profile.systemImage)
                    }
                    .tag(MainTab.profile)
            }
            .tint(AppPalette.primary)
            .navigationTitle(selectedTab == .home ? "DoffZuck" : selectedTab.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(.visible, for: .navigationBar)
            .toolbarBackground(AppPalette.canvas, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    wsConnectionPill
                }
                ToolbarItemGroup(placement: .navigationBarTrailing) {
                    Button {
                        HapticFeedback.light()
                        showCoupleSubScreen = true
                    } label: {
                        Image(systemName: "heart.fill")
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundColor(AppPalette.primary)
                            .frame(width: 34, height: 34)
                            .background(AppPalette.primarySoft)
                            .clipShape(Circle())
                    }
                    .accessibilityLabel("Mở Couple")

                    Button {
                        HapticFeedback.light()
                        showMessagesSubScreen = true
                    } label: {
                        ZStack(alignment: .topTrailing) {
                            Image(systemName: "bubble.left.and.bubble.right.fill")
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundColor(AppPalette.textPrimary)
                                .frame(width: 34, height: 34)
                                .background(AppPalette.surface)
                                .clipShape(Circle())
                                .overlay(
                                    Circle()
                                        .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
                                )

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
                    .accessibilityLabel("Mở Tin nhắn")
                }
            }
            .navigationDestination(isPresented: $showMessagesSubScreen) {
                MessagesView()
                    .environmentObject(engineManager)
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
                        selectedTab = .friends
                    }
                )
                .environmentObject(engineManager)
                .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showCommunityGroupsSubScreen) {
                CommunityGroupsBrowserView()
                    .environmentObject(engineManager)
                    .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showCloudStorageSettings) {
                CloudStorageSettingsView()
                    .environmentObject(engineManager)
                    .toolbar(.hidden, for: .tabBar)
            }
        }
        .sheet(isPresented: $showPinSettingsSheet) {
            PinSecuritySettingsSheet()
                .environmentObject(engineManager)
        }
    }

    // MARK: - Top Bar Status Pill

    private var wsConnectionPill: some View {
        let (dotColor, label): (Color, String) = {
            switch engineManager.wsState {
            case .connected:
                return (AppPalette.success, "Online")
            case .connecting:
                return (AppPalette.warning, "Đang nối")
            case .reconnecting:
                return (AppPalette.warning, "Thử lại")
            case .disconnected:
                return (AppPalette.textSecondary, "Offline")
            }
        }()

        return HStack(spacing: 5) {
            Circle()
                .fill(dotColor)
                .frame(width: 8, height: 8)
            Text(label)
                .font(.caption2.weight(.semibold))
                .foregroundColor(AppPalette.textSecondary)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
        .background(AppPalette.surface)
        .clipShape(Capsule())
    }
}
