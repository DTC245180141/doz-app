import SwiftUI

enum MainTab: Int, CaseIterable, Identifiable {
    case feed = 0
    case reels = 1
    case hub = 2
    case meyc = 3
    case profile = 4

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .feed: return "Trang chủ"
        case .reels: return "Video"
        case .hub: return "A"
        case .meyc: return "Meyc"
        case .profile: return "Hồ sơ"
        }
    }

    func systemImage(selected: Bool) -> String {
        switch self {
        case .feed: return selected ? "house.fill" : "house"
        case .reels: return selected ? "play.rectangle.fill" : "play.rectangle"
        case .hub: return selected ? "square.grid.2x2.fill" : "square.grid.2x2"
        case .meyc: return selected ? "camera.fill" : "camera"
        case .profile: return selected ? "person.fill" : "person"
        }
    }
}

enum MeycSubTab: Int, Equatable {
    case moment = 0
    case messages = 1
}

/// 5-Tab SwiftUI root shell (`Trang chủ`, `Video`, `A`, `Meyc`, `Hồ sơ`) đồng bộ 100% với Android Meyin.
struct MainHomeView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @ObservedObject private var callManager = CallSessionManager.shared
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.scenePhase) private var scenePhase

    @State private var selectedTab: MainTab = .feed
    @State private var meycSubTab: MeycSubTab = .moment
    @State private var isMomentHistoryOpen: Bool = false
    @State private var visitedTabs: Set<MainTab> = [.feed]
    @State private var homeRefreshTrigger: Int = 0
    @State private var videoRefreshTrigger: Int = 0
    @State private var lastTabRetapAt: Date = .distantPast
    @State private var isInChatDetail: Bool = false
    @State private var isHomeDrawerOpen: Bool = false

    @State private var showCoupleSubScreen: Bool = false
    @State private var showStoreSubScreen: Bool = false
    @State private var showFriendsSubScreen: Bool = false
    @State private var showCommunityGroupsSubScreen: Bool = false
    @State private var showCloudStorageSettings: Bool = false
    @State private var showPinSettingsSheet: Bool = false
    @State private var showMusicPlayer: Bool = false
    @State private var showSavedAndLiked: Bool = false
    @State private var showNotificationsSubScreen: Bool = false
    @State private var showProfileSettings: Bool = false
    @State private var openCccdOnProfileAppear: Bool = false

    @State private var deepLinkProfileUserId: String?
    @State private var deepLinkGroupTarget: String?
    @State private var deepLinkCoupleCode: String?

    private var shouldShowBottomNav: Bool {
        selectedTab != .meyc && !isHomeDrawerOpen
    }

    private var shouldShowMeycSwitcher: Bool {
        selectedTab == .meyc && !isInChatDetail
    }

    private var meycUnreadBadge: Int {
        max(0, engineManager.unreadMessagesCount) + max(0, engineManager.unreadNotificationsCount)
    }

    private var isBlockingForceUpdateActive: Bool {
        guard let notice = engineManager.forceUpdateNotice else { return false }
        return notice.minSupportedVersionCode > EngineManager.resolvedAppVersionCode()
    }

    private var isReelsTabActive: Bool {
        selectedTab == .reels
            && scenePhase == .active
            && !engineManager.isAppLocked
            && !engineManager.isLockedGracePeriod
            && !isBlockingForceUpdateActive
            && engineManager.deviceBannedReason == nil
            && callManager.activeCall == nil
            && !showMusicPlayer
            && !showFriendsSubScreen
            && !showStoreSubScreen
            && !showCoupleSubScreen
            && !showCommunityGroupsSubScreen
            && !showCloudStorageSettings
            && !showNotificationsSubScreen
            && !showProfileSettings
            && !showSavedAndLiked
            && !showPinSettingsSheet
            && !engineManager.showCreatePinKeyBackupSheet
            && !engineManager.showRestorePinKeyBackupSheet
            && deepLinkProfileUserId == nil
            && engineManager.activeLiveRoom == nil
    }

    var body: some View {
        let navRoot = NavigationStack {
            let base = mainTabsChromeRoot
            let withPrimary = attachPrimaryDestinations(to: base)
            attachSecondaryDestinations(to: withPrimary)
        }
        let withModals = attachModalSheets(to: navRoot)
        return attachLifecycleObservers(to: withModals)
    }

    private var mainTabsChromeRoot: some View {
        tabContentContainer
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(AppPalette.background.ignoresSafeArea())
            .safeAreaInset(edge: .bottom, spacing: 0) {
                bottomChromeArea
            }
            .toolbar(.hidden, for: .navigationBar)
            .overlay(alignment: .top) {
                notificationBannerOverlay
            }
    }

    @MainActor
    private func attachPrimaryDestinations<Content: View>(to content: Content) -> some View {
        content
            .navigationDestination(isPresented: $showFriendsSubScreen) {
                FriendsAreaView()
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .navigationTitle("Bạn bè & Tìm kiếm")
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showStoreSubScreen) {
                storeDestinationView
            }
            .navigationDestination(isPresented: $showCoupleSubScreen) {
                coupleDestinationView
            }
            .navigationDestination(isPresented: $showCommunityGroupsSubScreen) {
                groupsDestinationView
            }
            .navigationDestination(isPresented: $showCloudStorageSettings) {
                CloudStorageSettingsView()
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
    }

    @MainActor
    private func attachSecondaryDestinations<Content: View>(to content: Content) -> some View {
        content
            .navigationDestination(isPresented: $showMusicPlayer) {
                MusicPlayerView()
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .toolbar(.hidden, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showSavedAndLiked) {
                SavedAndLikedView()
                    .environmentObject(engineManager)
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showNotificationsSubScreen) {
                notificationsDestinationView
            }
            .navigationDestination(isPresented: $showProfileSettings) {
                ProfileSettingsView(
                    onOpenCloudStorage: { showCloudStorageSettings = true },
                    onOpenPinSettings: { showPinSettingsSheet = true },
                    openCccdOnStart: $openCccdOnProfileAppear,
                    onBack: { showProfileSettings = false }
                )
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
                .toolbar(.hidden, for: .navigationBar)
                .toolbar(.hidden, for: .tabBar)
            }
    }

    @MainActor
    private func attachModalSheets<Content: View>(to content: Content) -> some View {
        content
            .sheet(isPresented: $showPinSettingsSheet) {
                PinSecuritySettingsSheet()
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
            }
            .sheet(isPresented: $engineManager.showCreatePinKeyBackupSheet) {
                CreateE2eePinBackupSheet()
                    .environmentObject(engineManager)
            }
            .sheet(isPresented: $engineManager.showRestorePinKeyBackupSheet) {
                RestoreE2eePinBackupSheet()
                    .environmentObject(engineManager)
            }
            .fullScreenCover(item: activeLiveRoomBinding) { wrapper in
                LiveStreamView(
                    room: wrapper.room,
                    isHost: engineManager.activeLiveIsHost
                ) {
                    engineManager.activeLiveRoom = nil
                    engineManager.activeLiveIsHost = false
                }
                .environmentObject(engineManager)
            }
            .sheet(isPresented: deepLinkProfilePresentedBinding) {
                deepLinkProfileSheetContent
            }
            .sheet(
                item: $engineManager.pendingNotificationOpenedPost,
                onDismiss: {
                    engineManager.pendingNotificationHighlightCommentId = nil
                }
            ) { activePost in
                CommentsSheetView(
                    post: activePost,
                    onCommentAdded: {},
                    highlightCommentId: engineManager.pendingNotificationHighlightCommentId
                )
                .environmentObject(engineManager)
            }
    }

    @MainActor
    private func attachLifecycleObservers<Content: View>(to content: Content) -> some View {
        content
            .onAppear {
                processPendingDeepLink()
            }
            .onReceive(engineManager.$pendingDeepLink) { next in
                if next != nil {
                    processPendingDeepLink()
                }
            }
            .onReceive(engineManager.$activeChatSwitchTarget) { target in
                if target != nil {
                    openMessagesSpace()
                }
            }
    }

    // MARK: - Tab Content Stack

    @ViewBuilder
    private var tabContentContainer: some View {
        ZStack {
            if visitedTabs.contains(.feed) {
                FeedTabView(
                    onOpenMessages: { openMessagesSpace() },
                    onOpenCouple: { showCoupleSubScreen = true },
                    onOpenCommunityGroups: { showCommunityGroupsSubScreen = true },
                    onOpenMusicPlayer: { showMusicPlayer = true },
                    onOpenSavedPosts: { showSavedAndLiked = true },
                    onOpenStore: { showStoreSubScreen = true },
                    onOpenFriends: { showFriendsSubScreen = true },
                    onDrawerVisibilityChanged: { visible in
                        isHomeDrawerOpen = visible
                    },
                    refreshTrigger: homeRefreshTrigger
                )
                .opacity(selectedTab == .feed ? 1 : 0)
                .allowsHitTesting(selectedTab == .feed)
                .accessibilityHidden(selectedTab != .feed)
            }

            if visitedTabs.contains(.reels) {
                ReelsClipsView(
                    bottomOverlayPadding: 20,
                    refreshTrigger: videoRefreshTrigger,
                    isTabActive: isReelsTabActive
                )
                .environmentObject(engineManager)
                .opacity(selectedTab == .reels ? 1 : 0)
                .allowsHitTesting(selectedTab == .reels)
                .accessibilityHidden(selectedTab != .reels)
            }

            if visitedTabs.contains(.hub) {
                MeyinHubPlaceholderView()
                    .opacity(selectedTab == .hub ? 1 : 0)
                    .allowsHitTesting(selectedTab == .hub)
                    .accessibilityHidden(selectedTab != .hub)
            }

            if visitedTabs.contains(.meyc) {
                meycSpaceContent
                    .opacity(selectedTab == .meyc ? 1 : 0)
                    .allowsHitTesting(selectedTab == .meyc)
                    .accessibilityHidden(selectedTab != .meyc)
            }

            if visitedTabs.contains(.profile) {
                ProfileView(
                    onOpenCloudStorage: { showCloudStorageSettings = true },
                    onOpenPinSettings: { showPinSettingsSheet = true },
                    onOpenCouple: { showCoupleSubScreen = true },
                    onOpenSettings: { showProfileSettings = true },
                    openCccdOnAppear: $openCccdOnProfileAppear
                )
                .opacity(selectedTab == .profile ? 1 : 0)
                .allowsHitTesting(selectedTab == .profile)
                .accessibilityHidden(selectedTab != .profile)
            }
        }
        .animation(MeyinMotion.tabFade, value: selectedTab)
    }

    @ViewBuilder
    private var meycSpaceContent: some View {
        ZStack {
            MomentView(
                isActive: selectedTab == .meyc && meycSubTab == .moment && !isInChatDetail,
                bottomClearance: shouldShowMeycSwitcher ? 84 : 16,
                showHistoryView: $isMomentHistoryOpen
            )
            .environmentObject(engineManager)
            .environmentObject(layoutMetrics)
            .opacity(meycSubTab == .moment ? 1 : 0)
            .allowsHitTesting(meycSubTab == .moment)
            .accessibilityHidden(meycSubTab != .moment)

            MessagesView(
                isInChatDetail: $isInChatDetail,
                bottomClearance: shouldShowMeycSwitcher ? 84 : 16
            )
            .opacity(meycSubTab == .messages ? 1 : 0)
            .allowsHitTesting(meycSubTab == .messages)
            .accessibilityHidden(meycSubTab != .messages)
        }
        .animation(MeyinMotion.tabFade, value: meycSubTab)
    }

    // MARK: - Bottom Navigation & Floating Chrome

    @ViewBuilder
    private var bottomChromeArea: some View {
        VStack(spacing: 6) {
            FloatingVideoDownloadBarHost()
                .padding(.horizontal, layoutMetrics.horizontalPadding)

            if !showMusicPlayer && !isHomeDrawerOpen {
                MiniPlayerPillWrapper(
                    horizontalPadding: layoutMetrics.horizontalPadding,
                    isDarkSurface: selectedTab == .reels,
                    onOpenMusicPlayer: { showMusicPlayer = true }
                )
                .padding(.top, selectedTab == .reels ? 4 : 0)
            }

            if shouldShowMeycSwitcher {
                MeycSwitcherBar(
                    isCameraActive: meycSubTab == .moment && !isMomentHistoryOpen,
                    isMessagesActive: meycSubTab == .messages,
                    backAccessibilityLabel: (meycSubTab == .moment && isMomentHistoryOpen)
                        ? "Quay lại Camera Moment"
                        : "Quay lại Trang chủ",
                    unreadBadgeCount: meycUnreadBadge,
                    onBack: {
                        if meycSubTab == .moment && isMomentHistoryOpen {
                            withAnimation(MeyinMotion.tabFade) {
                                isMomentHistoryOpen = false
                            }
                        } else {
                            selectTab(.feed)
                        }
                    },
                    onSelectMoment: {
                        withAnimation(MeyinMotion.tabFade) {
                            isMomentHistoryOpen = false
                            meycSubTab = .moment
                        }
                    },
                    onSelectMessages: {
                        withAnimation(MeyinMotion.tabFade) {
                            meycSubTab = .messages
                        }
                    }
                )
                .padding(.bottom, 6)
            } else if shouldShowBottomNav {
                flushBottomTabBar
            }
        }
    }

    private var flushBottomTabBar: some View {
        let isDarkReels = (selectedTab == .reels)
        let isDarkBar = isDarkReels || colorScheme == .dark
        let selectedColor = isDarkBar ? MeyinAccent.lavender : MeyinAccent.purple
        let unselectedColor = isDarkBar ? Color(white: 0.62) : Color(red: 107.0 / 255.0, green: 114.0 / 255.0, blue: 128.0 / 255.0)

        let bgGradient = LinearGradient(
            colors: isDarkBar
                ? [Color.black, Color(red: 10.0 / 255.0, green: 6.0 / 255.0, blue: 16.0 / 255.0), Color(red: 14.0 / 255.0, green: 6.0 / 255.0, blue: 12.0 / 255.0)]
                : [Color.white, Color(red: 252.0 / 255.0, green: 247.0 / 255.0, blue: 1.0), Color(red: 1.0, green: 247.0 / 255.0, blue: 251.0 / 255.0)],
            startPoint: .leading,
            endPoint: .trailing
        )
        let topDividerGradient = LinearGradient(
            colors: isDarkBar
                ? [Color.white.opacity(0.10), MeyinAccent.purple.opacity(0.28), MeyinAccent.magenta.opacity(0.22)]
                : [Color(red: 229.0 / 255.0, green: 231.0 / 255.0, blue: 235.0 / 255.0),
                   Color(red: 233.0 / 255.0, green: 213.0 / 255.0, blue: 1.0),
                   Color(red: 251.0 / 255.0, green: 207.0 / 255.0, blue: 232.0 / 255.0)],
            startPoint: .leading,
            endPoint: .trailing
        )

        return VStack(spacing: 0) {
            Rectangle()
                .fill(topDividerGradient)
                .frame(height: 0.8)

            HStack(spacing: 2) {
                ForEach(MainTab.allCases) { tab in
                    MainNavTabButton(
                        tab: tab,
                        isSelected: selectedTab == tab,
                        selectedColor: selectedColor,
                        unselectedColor: unselectedColor,
                        isDarkBar: isDarkBar,
                        badgeCount: tab == .meyc ? meycUnreadBadge : 0
                    ) {
                        HapticFeedback.light()
                        selectTab(tab)
                    }
                }
            }
            .padding(.horizontal, 6)
            .padding(.vertical, 6)
            .frame(maxWidth: .infinity)
        }
        .background(bgGradient.ignoresSafeArea(edges: .bottom))
    }

    // MARK: - Destinations & Overlays

    @ViewBuilder
    private var notificationBannerOverlay: some View {
        InAppNotificationBannerHost(
            banner: engineManager.activeInAppBanner,
            onDismiss: { engineManager.dismissInAppBanner() },
            onTap: { banner in
                if let postId = banner.postId, !postId.isEmpty {
                    selectTab(.feed)
                    engineManager.openPostFromNotification(postId: postId, commentId: banner.commentId)
                } else if banner.openCouple {
                    showCoupleSubScreen = true
                } else if banner.openNotifications {
                    showNotificationsSubScreen = true
                } else if let tab = banner.targetTab {
                    if tab == .meyc {
                        openMessagesSpace()
                    } else {
                        selectTab(tab)
                    }
                }
            }
        )
        .environmentObject(layoutMetrics)
    }

    @ViewBuilder
    private var storeDestinationView: some View {
        MarketView(
            onNavigateToCccdVerification: {
                showStoreSubScreen = false
                openCccdOnProfileAppear = true
                showProfileSettings = true
            }
        )
        .environmentObject(engineManager)
        .environmentObject(layoutMetrics)
        .navigationTitle("Cửa hàng")
        .toolbar(.visible, for: .navigationBar)
        .toolbar(.hidden, for: .tabBar)
    }

    @ViewBuilder
    private var coupleDestinationView: some View {
        CoupleView(
            onOpenMessages: {
                showCoupleSubScreen = false
                openMessagesSpace()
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
        .onDisappear { deepLinkCoupleCode = nil }
    }

    @ViewBuilder
    private var groupsDestinationView: some View {
        CommunityGroupsBrowserView(initialGroupOrInvite: deepLinkGroupTarget)
            .environmentObject(engineManager)
            .environmentObject(layoutMetrics)
            .toolbar(.visible, for: .navigationBar)
            .toolbar(.hidden, for: .tabBar)
            .onDisappear { deepLinkGroupTarget = nil }
    }

    @ViewBuilder
    private var notificationsDestinationView: some View {
        NotificationsTabView(
            onOpenFriendsTab: {
                showNotificationsSubScreen = false
                showFriendsSubScreen = true
            },
            onOpenCouple: {
                showNotificationsSubScreen = false
                showCoupleSubScreen = true
            },
            onOpenCommunityGroups: {
                showNotificationsSubScreen = false
                showCommunityGroupsSubScreen = true
            }
        )
        .environmentObject(engineManager)
        .environmentObject(layoutMetrics)
        .navigationTitle("Thông báo")
        .toolbar(.visible, for: .navigationBar)
        .toolbar(.hidden, for: .tabBar)
    }

    @ViewBuilder
    private var deepLinkProfileSheetContent: some View {
        if let uid = deepLinkProfileUserId {
            NavigationStack {
                PublicUserProfileView(userId: uid) { target in
                    deepLinkProfileUserId = nil
                    engineManager.activeChatSwitchTarget = target
                    openMessagesSpace()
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

    private var activeLiveRoomBinding: Binding<IdentifiableLiveRoom?> {
        Binding(
            get: { engineManager.activeLiveRoom.map { IdentifiableLiveRoom(room: $0) } },
            set: {
                if $0 == nil {
                    engineManager.activeLiveRoom = nil
                    engineManager.activeLiveIsHost = false
                }
            }
        )
    }

    private var deepLinkProfilePresentedBinding: Binding<Bool> {
        Binding(
            get: { deepLinkProfileUserId != nil },
            set: { if !$0 { deepLinkProfileUserId = nil } }
        )
    }

    // MARK: - Navigation Helpers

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

    private func openMessagesSpace() {
        visitedTabs.insert(.meyc)
        meycSubTab = .messages
        selectedTab = .meyc
    }

    private func selectTab(_ tab: MainTab) {
        if tab == selectedTab {
            let now = Date()
            guard now.timeIntervalSince(lastTabRetapAt) >= 0.7 else { return }
            lastTabRetapAt = now
            switch tab {
            case .feed:
                homeRefreshTrigger += 1
            case .reels:
                videoRefreshTrigger += 1
            default:
                break
            }
            return
        }
        visitedTabs.insert(tab)
        if tab == .reels {
            DozMediaPlayerManager.shared.pauseIfPlaying()
        }
        if tab == .meyc {
            meycSubTab = .moment
            isMomentHistoryOpen = false
        }
        selectedTab = tab
    }
}

// MARK: - Bottom Bar Item & Meyc Floating Switcher

private struct MainNavTabButton: View {
    let tab: MainTab
    let isSelected: Bool
    let selectedColor: Color
    let unselectedColor: Color
    let isDarkBar: Bool
    let badgeCount: Int
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 3) {
                ZStack(alignment: .topTrailing) {
                    if tab == .meyc {
                        Image("MeycLogo")
                            .resizable()
                            .scaledToFit()
                            .frame(width: 24, height: 22)
                            .opacity(isSelected ? 1.0 : 0.88)
                    } else {
                        Image(systemName: tab.systemImage(selected: isSelected))
                            .font(.system(size: 18, weight: isSelected ? .bold : .medium))
                            .foregroundColor(isSelected ? selectedColor : unselectedColor)
                            .frame(width: 24, height: 22)
                    }

                    if badgeCount > 0 {
                        Text(badgeCount > 99 ? "99+" : "\(badgeCount)")
                            .font(.system(size: 8, weight: .bold))
                            .foregroundColor(.white)
                            .padding(.horizontal, 4)
                            .padding(.vertical, 1)
                            .background(MeyinAccent.redBadge)
                            .clipShape(Capsule())
                            .offset(x: 9, y: -4)
                    }
                }
                .frame(maxWidth: .infinity)

                Text(tab.title)
                    .font(.system(size: 10.5, weight: isSelected ? .bold : .medium))
                    .foregroundColor(isSelected ? selectedColor : unselectedColor)
                    .lineLimit(1)
                    .minimumScaleFactor(0.78)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 7)
            .background {
                if isSelected {
                    Capsule()
                        .fill(MeyinAccent.activeNavPillGradient(isDark: isDarkBar))
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.meyinPress)
        .accessibilityLabel(tab.title)
    }
}

/// Thanh chuyển nổi 3 icon cho không gian Meyc (Moment Camera ↔ Tin nhắn) đồng bộ Android `MeycSwitcherBar`.
struct MeycSwitcherBar: View {
    @Environment(\.colorScheme) private var colorScheme

    let isCameraActive: Bool
    let isMessagesActive: Bool
    var backAccessibilityLabel: String = "Quay lại Trang chủ"
    let unreadBadgeCount: Int
    let onBack: () -> Void
    let onSelectMoment: () -> Void
    let onSelectMessages: () -> Void

    var body: some View {
        let isDark = colorScheme == .dark
        let activeIconColor = isDark ? MeyinAccent.lavender : MeyinAccent.purple
        let inactiveIconColor = isDark ? Color(white: 0.62) : Color(red: 107.0 / 255.0, green: 114.0 / 255.0, blue: 128.0 / 255.0)
        let inactiveBorder = isDark ? Color.white.opacity(0.14) : Color.black.opacity(0.08)

        HStack(spacing: 10) {
            Button {
                HapticFeedback.light()
                onBack()
            } label: {
                Image(systemName: "arrow.left")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 44, height: 44)
                    .contentShape(Circle())
            }
            .buttonStyle(.meyinPress)
            .accessibilityLabel(backAccessibilityLabel)

            Button {
                HapticFeedback.light()
                onSelectMoment()
            } label: {
                Image(systemName: isCameraActive ? "camera.fill" : "camera")
                    .font(.system(size: 19, weight: .semibold))
                    .foregroundColor(isCameraActive ? activeIconColor : inactiveIconColor)
                    .frame(width: 46, height: 46)
                    .background {
                        if isCameraActive {
                            RoundedRectangle(cornerRadius: 16, style: .continuous)
                                .fill(MeyinAccent.activeNavPillGradient(isDark: isDark))
                        }
                    }
                    .overlay(
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .stroke(isCameraActive ? Color.clear : inactiveBorder, lineWidth: 0.75)
                    )
            }
            .buttonStyle(.meyinPress)
            .accessibilityLabel("Moment")

            Button {
                HapticFeedback.light()
                onSelectMessages()
            } label: {
                ZStack(alignment: .topTrailing) {
                    Image(systemName: isMessagesActive ? "bubble.left.and.bubble.right.fill" : "bubble.left.and.bubble.right")
                        .font(.system(size: 19, weight: .semibold))
                        .foregroundColor(isMessagesActive ? activeIconColor : inactiveIconColor)
                        .frame(width: 46, height: 46)
                        .background {
                            if isMessagesActive {
                                RoundedRectangle(cornerRadius: 16, style: .continuous)
                                    .fill(MeyinAccent.activeNavPillGradient(isDark: isDark))
                            }
                        }
                        .overlay(
                            RoundedRectangle(cornerRadius: 16, style: .continuous)
                                .stroke(isMessagesActive ? Color.clear : inactiveBorder, lineWidth: 0.75)
                        )

                    if unreadBadgeCount > 0 {
                        Text(unreadBadgeCount > 99 ? "99+" : "\(unreadBadgeCount)")
                            .font(.system(size: 9, weight: .bold))
                            .foregroundColor(.white)
                            .padding(.horizontal, 4.5)
                            .padding(.vertical, 1.5)
                            .background(Color(red: 239.0 / 255.0, green: 68.0 / 255.0, blue: 68.0 / 255.0))
                            .clipShape(Capsule())
                            .offset(x: -2, y: 2)
                    }
                }
            }
            .buttonStyle(.meyinPress)
            .accessibilityLabel("Tin nhắn")
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 24, style: .continuous)
                .stroke(AppPalette.border, lineWidth: 0.6)
        )
        .shadow(color: Color.black.opacity(isDark ? 0.35 : 0.08), radius: 12, y: 4)
    }
}

private struct MeyinHubPlaceholderView: View {
    var body: some View {
        VStack(spacing: 10) {
            Image(systemName: "square.grid.2x2")
                .font(.system(size: 36, weight: .medium))
                .foregroundColor(AppPalette.textSecondary)
            Text("Đang phát triển")
                .font(.subheadline.weight(.medium))
                .foregroundColor(AppPalette.textSecondary)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppPalette.background.ignoresSafeArea())
    }
}

private struct IdentifiableLiveRoom: Identifiable {
    let room: LiveRoomRecord
    var id: String { room.id }
}

private struct MiniPlayerPillWrapper: View {
    @ObservedObject private var mediaPlayer = DozMediaPlayerManager.shared
    let horizontalPadding: CGFloat
    var isDarkSurface: Bool = false
    let onOpenMusicPlayer: () -> Void

    var body: some View {
        let isVisible = mediaPlayer.isActive && mediaPlayer.isMiniPlayerVisible
        return Group {
            if isVisible {
                DynamicMediaPillHost(
                    isDarkSurface: isDarkSurface,
                    onOpenMusicPlayer: onOpenMusicPlayer
                )
                .padding(.horizontal, horizontalPadding)
                .transition(.meyinMiniPlayer)
            }
        }
        .animation(MeyinMotion.miniPlayer, value: isVisible)
    }
}
