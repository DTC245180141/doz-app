import SwiftUI

enum MainTab: Int, CaseIterable, Identifiable {
    case feed = 0
    case chat = 1
    case createPost = 2
    case notifications = 3
    case profile = 4

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .feed:
            return "Feed"
        case .chat:
            return "Chat"
        case .createPost:
            return "Đăng bài"
        case .notifications:
            return "Thông báo"
        case .profile:
            return "Cá nhân"
        }
    }

    var systemImage: String {
        switch self {
        case .feed:
            return "house.fill"
        case .chat:
            return "bubble.left.and.bubble.right.fill"
        case .createPost:
            return "plus.circle.fill"
        case .notifications:
            return "bell.fill"
        case .profile:
            return "person.fill"
        }
    }
}

/// 5-Tab SwiftUI root shell (`Feed`, `Chat`, `Đăng bài`, `Thông báo`, `Cá nhân`)
/// with a `.safeAreaInset(edge: .bottom)` Floating Tab Bar, Light/Dark mode support, and adaptive top headers.
struct MainHomeView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics

    @State private var selectedTab: MainTab = .feed
    @State private var visitedTabs: Set<MainTab> = [.feed]
    @State private var showCoupleSubScreen: Bool = false
    @State private var showFriendsSubScreen: Bool = false
    @State private var showMarketSubScreen: Bool = false
    @State private var showCommunityGroupsSubScreen: Bool = false
    @State private var showCloudStorageSettings: Bool = false
    @State private var showPinSettingsSheet: Bool = false
    @State private var openCccdOnProfileAppear: Bool = false
    @State private var deepLinkProfileUserId: String?
    @State private var deepLinkGroupTarget: String?
    @State private var deepLinkCoupleCode: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if selectedTab != .feed {
                    subTabTopHeader
                    Divider().opacity(0.45)
                }

                ZStack {
                    if visitedTabs.contains(.feed) {
                        FeedTabView(
                            onOpenMessages: { selectTab(.chat) },
                            onOpenCouple: { showCoupleSubScreen = true },
                            onOpenCommunityGroups: { showCommunityGroupsSubScreen = true }
                        )
                        .opacity(selectedTab == .feed ? 1 : 0)
                        .allowsHitTesting(selectedTab == .feed)
                        .accessibilityHidden(selectedTab != .feed)
                    }

                    if visitedTabs.contains(.chat) {
                        MessagesView()
                            .opacity(selectedTab == .chat ? 1 : 0)
                            .allowsHitTesting(selectedTab == .chat)
                            .accessibilityHidden(selectedTab != .chat)
                    }

                    if visitedTabs.contains(.createPost) {
                        CreatePostSheetView(isEmbeddedInTab: true) { createdPost in
                            engineManager.latestCreatedPost = createdPost
                            selectTab(.feed)
                        }
                        .opacity(selectedTab == .createPost ? 1 : 0)
                        .allowsHitTesting(selectedTab == .createPost)
                        .accessibilityHidden(selectedTab != .createPost)
                    }

                    if visitedTabs.contains(.notifications) {
                        NotificationsTabView(
                            onOpenFriendsTab: { showFriendsSubScreen = true },
                            onOpenCouple: { showCoupleSubScreen = true },
                            onOpenCommunityGroups: { showCommunityGroupsSubScreen = true }
                        )
                        .opacity(selectedTab == .notifications ? 1 : 0)
                        .allowsHitTesting(selectedTab == .notifications)
                        .accessibilityHidden(selectedTab != .notifications)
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
            .navigationDestination(isPresented: $showFriendsSubScreen) {
                FriendsAreaView()
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .navigationTitle("Bạn bè")
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showMarketSubScreen) {
                MarketView(
                    onNavigateToCccdVerification: {
                        showMarketSubScreen = false
                        openCccdOnProfileAppear = true
                        selectTab(.profile)
                    }
                )
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
                .navigationTitle("Cửa hàng")
                .toolbar(.visible, for: .navigationBar)
                .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showCoupleSubScreen) {
                CoupleView(
                    onOpenMessages: {
                        showCoupleSubScreen = false
                        selectTab(.chat)
                    },
                    onOpenFriendsTab: {
                        showCoupleSubScreen = false
                        showFriendsSubScreen = true
                    },
                    initialPairingCode: deepLinkCoupleCode
                )
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
                .toolbar(.visible, for: .navigationBar)
                .toolbar(.hidden, for: .tabBar)
                .onDisappear {
                    deepLinkCoupleCode = nil
                }
            }
            .navigationDestination(isPresented: $showCommunityGroupsSubScreen) {
                CommunityGroupsBrowserView(initialGroupOrInvite: deepLinkGroupTarget)
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
                    .onDisappear {
                        deepLinkGroupTarget = nil
                    }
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
        .sheet(isPresented: Binding(
            get: { deepLinkProfileUserId != nil },
            set: { if !$0 { deepLinkProfileUserId = nil } }
        )) {
            if let uid = deepLinkProfileUserId {
                NavigationStack {
                    PublicUserProfileView(userId: uid) { _ in
                        deepLinkProfileUserId = nil
                        selectTab(.chat)
                    }
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button("Đóng") { deepLinkProfileUserId = nil }
                        }
                    }
                }
            }
        }
        .onAppear {
            processPendingDeepLink()
        }
        .onReceive(engineManager.$pendingDeepLink) { next in
            if next != nil {
                processPendingDeepLink()
            }
        }
    }

    private func processPendingDeepLink() {
        guard let dest = engineManager.consumePendingDeepLink() else { return }
        switch dest {
        case .profile(let userId):
            deepLinkProfileUserId = userId
        case .group(let groupIdOrCode):
            deepLinkGroupTarget = groupIdOrCode
            showCommunityGroupsSubScreen = true
        case .couple(let codeOrId):
            deepLinkCoupleCode = codeOrId
            showCoupleSubScreen = true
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
                engineManager.cycleAppearanceMode()
            } label: {
                Image(systemName: engineManager.preferredAppearance.systemImage)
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
            }
            .buttonStyle(.plain)
            .fixedSize()
            .accessibilityLabel("Đổi giao diện: \(engineManager.preferredAppearance.label)")

            Button {
                HapticFeedback.light()
                showFriendsSubScreen = true
            } label: {
                Image(systemName: "person.2.fill")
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
            }
            .buttonStyle(.plain)
            .fixedSize()
            .accessibilityLabel("Mở Bạn bè")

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

                            let badgeCount: Int = {
                                switch tab {
                                case .notifications:
                                    return engineManager.unreadNotificationsCount
                                case .chat:
                                    return engineManager.unreadMessagesCount
                                default:
                                    return 0
                                }
                            }()
                            if badgeCount > 0 {
                                Text(badgeCount > 99 ? "99+" : "\(badgeCount)")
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
