import SwiftUI

enum MainTab: Int, CaseIterable, Identifiable {
    case feed = 0
    case reels = 1
    case moment = 2
    case chat = 3
    case profile = 4

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .feed:
            return "Trang chủ"
        case .reels:
            return "Video"
        case .moment:
            return "Moment"
        case .chat:
            return "Tin nhắn"
        case .profile:
            return "Hồ sơ"
        }
    }

    var systemImage: String {
        switch self {
        case .feed:
            return "house.fill"
        case .reels:
            return "play.rectangle.fill"
        case .moment:
            return "camera.fill"
        case .chat:
            return "bubble.left.and.bubble.right.fill"
        case .profile:
            return "person.fill"
        }
    }
}

/// 5-Tab SwiftUI root shell (`Trang chủ`, `Video`, `Moment`, `Tin nhắn`, `Hồ sơ`)
/// matching Android `MainNavTabs` with floating bottom bar, Dynamic Media Pill, LiveStream cover, and E2EE PIN backup prompts.
struct MainHomeView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics

    @State private var selectedTab: MainTab = .feed
    @State private var visitedTabs: Set<MainTab> = [.feed]
    @State private var homeRefreshTrigger: Int = 0
    @State private var videoRefreshTrigger: Int = 0
    @State private var lastTabRetapAt: Date = .distantPast
    @State private var showCoupleSubScreen: Bool = false
    @State private var showStoreSubScreen: Bool = false
    @State private var showFriendsSubScreen: Bool = false
    @State private var showCommunityGroupsSubScreen: Bool = false
    @State private var showCloudStorageSettings: Bool = false
    @State private var showPinSettingsSheet: Bool = false
    @State private var showMusicPlayer: Bool = false
    @State private var showSavedAndLiked: Bool = false
    @State private var showNotificationsSubScreen: Bool = false
    @State private var openCccdOnProfileAppear: Bool = false
    @State private var deepLinkProfileUserId: String?
    @State private var deepLinkGroupTarget: String?
    @State private var deepLinkCoupleCode: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if selectedTab != .feed && selectedTab != .reels {
                    subTabTopHeader
                    Divider().opacity(0.45)
                }

                ZStack {
                    if visitedTabs.contains(.feed) {
                        FeedTabView(
                            onOpenMessages: { selectTab(.chat) },
                            onOpenCouple: { showCoupleSubScreen = true },
                            onOpenCommunityGroups: { showCommunityGroupsSubScreen = true },
                            onOpenMusicPlayer: { showMusicPlayer = true },
                            onOpenSavedPosts: { showSavedAndLiked = true },
                            onOpenFriends: { showFriendsSubScreen = true },
                            onOpenStore: { showStoreSubScreen = true },
                            refreshTrigger: homeRefreshTrigger
                        )
                        .opacity(selectedTab == .feed ? 1 : 0)
                        .allowsHitTesting(selectedTab == .feed)
                        .accessibilityHidden(selectedTab != .feed)
                    }

                    if visitedTabs.contains(.reels) {
                        ReelsClipsView(
                            bottomOverlayPadding: layoutMetrics.bottomTabBarClearance,
                            refreshTrigger: videoRefreshTrigger
                        )
                            .environmentObject(engineManager)
                            .opacity(selectedTab == .reels ? 1 : 0)
                            .allowsHitTesting(selectedTab == .reels)
                            .accessibilityHidden(selectedTab != .reels)
                    }

                    if visitedTabs.contains(.moment) {
                        MomentView()
                            .environmentObject(engineManager)
                            .environmentObject(layoutMetrics)
                            .opacity(selectedTab == .moment ? 1 : 0)
                            .allowsHitTesting(selectedTab == .moment)
                            .accessibilityHidden(selectedTab != .moment)
                    }

                    if visitedTabs.contains(.chat) {
                        MessagesView()
                            .opacity(selectedTab == .chat ? 1 : 0)
                            .allowsHitTesting(selectedTab == .chat)
                            .accessibilityHidden(selectedTab != .chat)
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
                VStack(spacing: 6) {
                    FloatingVideoDownloadBarHost()
                        .padding(.horizontal, layoutMetrics.horizontalPadding)
                    if !showMusicPlayer {
                        MiniPlayerPillWrapper(
                            horizontalPadding: layoutMetrics.horizontalPadding,
                            onOpenMusicPlayer: { showMusicPlayer = true }
                        )
                    }
                    floatingBottomTabBar
                }
                .padding(.top, 4)
                .background(
                    (selectedTab == .reels ? Color(white: 0.06).opacity(0.65) : Color.clear)
                        .background(.ultraThinMaterial)
                        .ignoresSafeArea(edges: .bottom)
                )
            }
            .toolbar(.hidden, for: .navigationBar)
            .overlay(alignment: .top) {
                InAppNotificationBannerHost(
                    banner: engineManager.activeInAppBanner,
                    onDismiss: { engineManager.dismissInAppBanner() },
                    onTap: { banner in
                        if banner.openCouple {
                            showCoupleSubScreen = true
                        } else if banner.openNotifications {
                            showNotificationsSubScreen = true
                        } else if let tab = banner.targetTab {
                            selectTab(tab)
                        }
                    }
                )
                .environmentObject(layoutMetrics)
            }
            .navigationDestination(isPresented: $showFriendsSubScreen) {
                FriendsAreaView()
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .navigationTitle("Bạn bè")
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showStoreSubScreen) {
                MarketView(
                    onNavigateToCccdVerification: {
                        showStoreSubScreen = false
                        openCccdOnProfileAppear = true
                        selectTab(.profile)
                    }
                )
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
                .navigationTitle("Store")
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
            .navigationDestination(isPresented: $showMusicPlayer) {
                MusicPlayerView()
                    .environmentObject(engineManager)
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showSavedAndLiked) {
                SavedAndLikedView()
                    .environmentObject(engineManager)
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
            .navigationDestination(isPresented: $showNotificationsSubScreen) {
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
        }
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
        .fullScreenCover(item: Binding(
            get: { engineManager.activeLiveRoom.map { IdentifiableLiveRoom(room: $0) } },
            set: { if $0 == nil { engineManager.activeLiveRoom = nil; engineManager.activeLiveIsHost = false } }
        )) { wrapper in
            LiveStreamView(
                room: wrapper.room,
                isHost: engineManager.activeLiveIsHost
            ) {
                engineManager.activeLiveRoom = nil
                engineManager.activeLiveIsHost = false
            }
            .environmentObject(engineManager)
        }
        .sheet(isPresented: Binding(
            get: { deepLinkProfileUserId != nil },
            set: { if !$0 { deepLinkProfileUserId = nil } }
        )) {
            if let uid = deepLinkProfileUserId {
                NavigationStack {
                    PublicUserProfileView(userId: uid) { target in
                        deepLinkProfileUserId = nil
                        engineManager.activeChatSwitchTarget = target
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
        .onReceive(engineManager.$activeChatSwitchTarget) { target in
            if target != nil {
                selectTab(.chat)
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
        selectedTab = tab
    }

    // MARK: - Sub-Tab Adaptive Top Header

    private var subTabTopHeader: some View {
        let iconSize = layoutMetrics.headerIconSize
        let iconFont = layoutMetrics.headerIconFontSize
        let totalUnreadNotif = engineManager.unreadNotificationsCount + engineManager.unreadSystemNotificationsCount

        return HStack(spacing: layoutMetrics.isCompact ? 8 : 10) {
            if selectedTab == .profile {
                Button {
                    HapticFeedback.light()
                    showNotificationsSubScreen = true
                } label: {
                    Image(systemName: "line.3.horizontal")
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
                .accessibilityLabel("Menu Hồ sơ")
            }

            Text(selectedTab.title)
                .font(layoutMetrics.isCompact ? .headline.weight(.bold) : .title3.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .fixedSize(horizontal: true, vertical: false)
                .layoutPriority(2)

            wsConnectionPill
                .layoutPriority(0)

            Spacer(minLength: 6)

            Button {
                HapticFeedback.light()
                showNotificationsSubScreen = true
            } label: {
                Image(systemName: "bell.fill")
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
                        if totalUnreadNotif > 0 {
                            Text(totalUnreadNotif > 99 ? "99+" : "\(totalUnreadNotif)")
                                .font(.system(size: 8, weight: .bold))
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
            .accessibilityLabel("Mở Thông báo")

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

    // MARK: - Bottom Floating Tab Bar

    private var floatingBottomTabBar: some View {
        let isDarkReelsBar = (selectedTab == .reels)
        let inactiveTint: Color = isDarkReelsBar ? Color.white.opacity(0.72) : AppPalette.textSecondary
        let activePillBg: Color = isDarkReelsBar ? AppPalette.primary.opacity(0.22) : AppPalette.primarySoft
        let chatTabBadge = engineManager.unreadMessagesCount

        return HStack(spacing: layoutMetrics.isCompact ? 2 : 4) {
            ForEach(MainTab.allCases) { tab in
                let isSelected = selectedTab == tab
                Button {
                    HapticFeedback.light()
                    selectTab(tab)
                } label: {
                    VStack(alignment: .center, spacing: layoutMetrics.isCompact ? 2 : 3) {
                        ZStack(alignment: .topTrailing) {
                            Image(systemName: tab.systemImage)
                                .font(.system(size: layoutMetrics.isCompact ? 17 : 19, weight: .semibold))
                                .frame(width: 24, height: 22, alignment: .center)

                            let badgeCount: Int = (tab == .chat) ? chatTabBadge : 0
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
                        .frame(maxWidth: .infinity, alignment: .center)

                        Text(tab.title)
                            .font(.caption2.weight(isSelected ? .bold : .medium))
                            .multilineTextAlignment(.center)
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                            .frame(maxWidth: .infinity, alignment: .center)
                    }
                    .foregroundColor(isSelected ? AppPalette.primary : inactiveTint)
                    .frame(maxWidth: .infinity, alignment: .center)
                    .padding(.vertical, layoutMetrics.isCompact ? 7 : 9)
                    .background(
                        isSelected
                            ? activePillBg
                            : Color.clear
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(tab.title)
            }
        }
        .padding(.horizontal, layoutMetrics.horizontalPadding)
        .padding(.vertical, 6)
        .liquidGlass(
            cornerRadius: 22,
            variant: .ultraThin,
            isDarkSurface: isDarkReelsBar,
            shadowRadius: 12,
            shadowY: 4
        )
        .padding(.horizontal, layoutMetrics.horizontalPadding)
        .padding(.top, 2)
        .padding(.bottom, 2)
        .frame(maxWidth: .infinity)
    }

    // MARK: - Top Bar Status Pill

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
                    .minimumScaleFactor(0.8)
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

private struct IdentifiableLiveRoom: Identifiable {
    let room: LiveRoomRecord
    var id: String { room.id }
}

private struct MiniPlayerPillWrapper: View {
    @ObservedObject private var mediaPlayer = DozMediaPlayerManager.shared
    let horizontalPadding: CGFloat
    let onOpenMusicPlayer: () -> Void

    var body: some View {
        if mediaPlayer.isActive {
            DynamicMediaPillHost(onOpenMusicPlayer: onOpenMusicPlayer)
                .padding(.horizontal, horizontalPadding)
        }
    }
}
