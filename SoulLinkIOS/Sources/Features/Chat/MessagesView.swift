import Combine
import SwiftUI

enum MessagesFilter: Int, CaseIterable, Identifiable {
    case all = 0
    case direct = 1
    case groups = 2

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .all: return "Tất cả"
        case .direct: return "Cá nhân"
        case .groups: return "Nhóm"
        }
    }
}

struct ConversationListItem: Identifiable, Hashable {
    let target: ChatConversationTarget
    let lastPreview: String
    let lastAtIso: String
    let unreadCount: Int
    let isCouple: Bool

    var id: String { target.conversationKey }
}

@MainActor
final class MessagesViewModel: ObservableObject {
    @Published var friends: [FriendLocationInfo] = []
    @Published var chatGroups: [GroupSummaryRecord] = []
    @Published var archivedConversations: [ArchivedConversationRecord] = []
    @Published var friendsMoods: [FriendMoodStatusRecord] = []
    @Published var myCurrentMood: MoodRecord?
    @Published var previewByKey: [String: (preview: String, atIso: String, unread: Int)] = [:]
    @Published var isLoading: Bool = false
    @Published var errorMessage: String?

    private var cancellables: Set<AnyCancellable> = []
    private var hasLoadedOnce: Bool = false
    private var lastRefreshedAt: Date = .distantPast

    func bindEvents(from engineManager: EngineManager) {
        guard cancellables.isEmpty else { return }
        engineManager.eventBridge.eventsPublisher
            .receive(on: DispatchQueue.main)
            .sink { [weak self] event in
                guard let self else { return }
                switch event {
                case .directMessageReceived(let peerId, let msg, _, _):
                    let key = "DIRECT:\(peerId.lowercased())"
                    let rawPreview = msg.isRecalled ? "Tin nhắn đã bị thu hồi" : self.formatPreview(msg.content, messageType: msg.messageType)
                    let preview = msg.isMine ? "Bạn: \(rawPreview)" : rawPreview
                    let prevUnread = self.previewByKey[key]?.unread ?? 0
                    self.previewByKey[key] = (preview, msg.sentAt, msg.isMine ? 0 : prevUnread + 1)

                case .groupMessageReceived(let groupId, let entry, let updatedGroup):
                    let key = "GROUP:\(groupId.lowercased())"
                    let preview = "\(entry.authorDisplayName): \(self.formatPreview(entry.content))"
                    let myId = engineManager.currentProfile?.id ?? ""
                    let isMine = !myId.isEmpty && entry.authorId.caseInsensitiveCompare(myId) == .orderedSame
                    let prevUnread = self.previewByKey[key]?.unread ?? 0
                    self.previewByKey[key] = (preview, entry.createdAt, isMine ? prevUnread : prevUnread + 1)
                    if let updatedGroup, updatedGroup.groupType.uppercased() == "CHAT" {
                        self.chatGroups.removeAll { $0.id == updatedGroup.id }
                        self.chatGroups.insert(updatedGroup, at: 0)
                    }

                case .chatThreadUpdated(let thread):
                    let key = "\(thread.conversationType.uppercased()):\(thread.targetId.lowercased())"
                    if let p = thread.lastMessagePreview, !p.isEmpty {
                        self.previewByKey[key] = (self.formatPreview(p), thread.lastMessageAt ?? "", Int(thread.unreadCount))
                    } else if let newest = thread.messages.first {
                        let rawPreview = newest.isRecalled ? "Tin nhắn đã bị thu hồi" : self.formatPreview(newest.content, messageType: newest.messageType)
                        let preview = newest.isMine ? "Bạn: \(rawPreview)" : rawPreview
                        self.previewByKey[key] = (preview, newest.sentAt, Int(thread.unreadCount))
                    }

                case .wsConnectionChanged(let state):
                    if case .connected = state {
                        self.errorMessage = nil
                        guard !self.hasLoadedOnce || Date().timeIntervalSince(self.lastRefreshedAt) >= 60.0 else {
                            return
                        }
                        Task { [weak self] in
                            await self?.refreshAll(using: engineManager)
                        }
                    }

                case .archivedConversationsUpdated(let list):
                    self.archivedConversations = list

                case .groupSummaryUpdated(let group):
                    if group.groupType.uppercased() == "CHAT" {
                        self.chatGroups.removeAll { $0.id == group.id }
                        self.chatGroups.insert(group, at: 0)
                    }

                case .presenceUpdated(let userId, let isOnline):
                    self.friends = self.friends.map { f in
                        guard f.userId.caseInsensitiveCompare(userId) == .orderedSame else { return f }
                        return FriendLocationInfo(
                            userId: f.userId,
                            friendshipId: f.friendshipId,
                            username: f.username,
                            displayName: f.displayName,
                            avatarUrl: f.avatarUrl,
                            relationType: f.relationType,
                            isOnline: isOnline,
                            isVerifiedRealUser: f.isVerifiedRealUser,
                            moodEmoji: f.moodEmoji,
                            moodText: f.moodText,
                            latitude: f.latitude,
                            longitude: f.longitude,
                            cityDistrict: f.cityDistrict,
                            distanceKm: f.distanceKm,
                            isSharingEnabled: f.isSharingEnabled,
                            updatedAt: f.updatedAt
                        )
                    }

                default:
                    break
                }
            }
            .store(in: &cancellables)
    }

    func loadInitialIfNeeded(using engineManager: EngineManager) async {
        bindEvents(from: engineManager)
        engineManager.ensureRealtimeConnected()

        if let engine = engineManager.engine {
            if friends.isEmpty {
                friends = engine.getCachedFriendsByArea(areaFilter: nil)
            }
            if archivedConversations.isEmpty {
                archivedConversations = (try? engine.getCachedArchivedConversations()) ?? []
            }
            if myCurrentMood == nil {
                myCurrentMood = engine.getCurrentMood()
            }
            if friendsMoods.isEmpty {
                friendsMoods = engine.getCachedFriendsMoods()
            }
            seedPreviewsFromCache(using: engine)
        }

        guard !hasLoadedOnce else { return }
        await refreshAll(using: engineManager)
    }

    func refreshAll(using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isLoading else { return }
        isLoading = true
        errorMessage = nil
        engine.connectRealtimeWs()
        defer { isLoading = false }

        let fetchedFriends = await engine.getFriendsByArea(areaFilter: nil)
        self.friends = fetchedFriends
        for f in fetchedFriends {
            try? engine.cacheConversationMetadata(
                conversationType: "DIRECT",
                targetId: f.userId,
                title: f.displayName,
                subtitle: "@\(f.username)",
                avatarUrl: f.avatarUrl,
                lastMessagePreview: nil
            )
        }

        do {
            let groups = try await engine.fetchMyGroups()
            let chatOnly = groups.filter { $0.groupType.uppercased() == "CHAT" }
            self.chatGroups = chatOnly
            for g in chatOnly {
                try? engine.cacheConversationMetadata(
                    conversationType: "GROUP",
                    targetId: g.id,
                    title: g.name,
                    subtitle: "Nhóm · \(g.membersCount) thành viên",
                    avatarUrl: g.avatarUrl,
                    lastMessagePreview: g.lastMessagePreview
                )
            }
            self.hasLoadedOnce = true
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }

        if let syncedArchive = try? await engine.syncArchivedConversations() {
            self.archivedConversations = syncedArchive
        }
        if let moods = try? await engine.fetchFriendsMoods() {
            self.friendsMoods = moods
        }
        self.myCurrentMood = engine.getCurrentMood()
        self.lastRefreshedAt = Date()

        seedPreviewsFromCache(using: engine)
    }

    func updateMyMood(emoji: String, statusText: String, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        if let saved = try? await engine.updateMyMood(emoji: emoji, statusText: statusText.trimmingCharacters(in: .whitespacesAndNewlines)) {
            self.myCurrentMood = saved
            HapticFeedback.success()
        }
    }

    func archiveConversation(
        _ item: ConversationListItem,
        using engineManager: EngineManager
    ) async {
        guard let engine = engineManager.engine else { return }
        do {
            let updated = try await engine.setConversationArchived(
                conversationType: item.target.kind.rawValue,
                targetId: item.target.targetId,
                isArchived: true,
                title: item.target.title,
                subtitle: item.target.subtitle,
                avatarUrl: item.target.avatarUrl,
                lastMessagePreview: item.lastPreview.isEmpty ? nil : item.lastPreview
            )
            self.archivedConversations = updated
            HapticFeedback.success()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    func unarchiveConversation(
        _ record: ArchivedConversationRecord,
        using engineManager: EngineManager
    ) async {
        guard let engine = engineManager.engine else { return }
        do {
            let updated = try await engine.setConversationArchived(
                conversationType: record.conversationType,
                targetId: record.targetId,
                isArchived: false,
                title: record.title,
                subtitle: record.subtitle,
                avatarUrl: record.avatarUrl,
                lastMessagePreview: record.lastMessagePreview
            )
            self.archivedConversations = updated
            HapticFeedback.success()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    func createChatGroup(
        name: String,
        memberIds: [String],
        using engineManager: EngineManager
    ) async throws -> GroupSummaryRecord {
        guard let engine = engineManager.engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let created = try await engine.createChatGroup(name: name, memberIds: memberIds)
        chatGroups.removeAll { $0.id == created.id }
        chatGroups.insert(created, at: 0)
        return created
    }

    func onlineFriends(myUserId: String) -> [FriendLocationInfo] {
        var seen = Set<String>()
        return friends.filter { f in
            let normalized = f.userId.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            guard f.isOnline,
                  !normalized.isEmpty,
                  f.userId.caseInsensitiveCompare(myUserId) != .orderedSame,
                  seen.insert(normalized).inserted else {
                return false
            }
            return true
        }
    }

    func buildConversations(
        filter: MessagesFilter,
        query: String,
        myUserId: String
    ) -> [ConversationListItem] {
        let archivedKeys = Set(archivedConversations.map {
            "\($0.conversationType.uppercased()):\($0.targetId.lowercased())"
        })

        var items: [ConversationListItem] = []

        if filter == .all || filter == .direct {
            for f in friends {
                guard !f.userId.isEmpty, f.userId.caseInsensitiveCompare(myUserId) != .orderedSame else {
                    continue
                }
                let target = ChatConversationTarget(
                    kind: .direct,
                    targetId: f.userId,
                    title: f.displayName.isEmpty ? f.username : f.displayName,
                    subtitle: "@\(f.username)",
                    avatarUrl: f.avatarUrl,
                    isOnline: f.isOnline,
                    isVerified: f.isVerifiedRealUser
                )
                guard !archivedKeys.contains(target.conversationKey) else { continue }
                let meta = previewByKey[target.conversationKey]
                items.append(
                    ConversationListItem(
                        target: target,
                        lastPreview: meta?.preview ?? "Chưa có tin nhắn",
                        lastAtIso: meta?.atIso ?? "",
                        unreadCount: meta?.unread ?? 0,
                        isCouple: f.relationType.caseInsensitiveCompare("couple") == .orderedSame
                    )
                )
            }
        }

        if filter == .all || filter == .groups {
            for g in chatGroups {
                let target = ChatConversationTarget(
                    kind: .group,
                    targetId: g.id,
                    title: g.name,
                    subtitle: "Nhóm · \(g.membersCount) thành viên",
                    avatarUrl: g.avatarUrl,
                    isOnline: false,
                    isVerified: false
                )
                guard !archivedKeys.contains(target.conversationKey) else { continue }
                let meta = previewByKey[target.conversationKey]
                let fallbackPreview = formatPreview(g.lastMessagePreview ?? "Chưa có tin nhắn")
                items.append(
                    ConversationListItem(
                        target: target,
                        lastPreview: meta?.preview ?? (fallbackPreview.isEmpty ? "Chưa có tin nhắn" : fallbackPreview),
                        lastAtIso: meta?.atIso ?? (g.lastMessageAt ?? g.createdAt),
                        unreadCount: meta?.unread ?? 0,
                        isCouple: false
                    )
                )
            }
        }

        let trimmedQuery = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if !trimmedQuery.isEmpty {
            items = items.filter {
                $0.target.title.lowercased().contains(trimmedQuery) ||
                    $0.target.subtitle.lowercased().contains(trimmedQuery) ||
                    $0.lastPreview.lowercased().contains(trimmedQuery)
            }
        }

        return items.sorted { lhs, rhs in
            let lTs = VietnameseTimeFormatter.parseDate(lhs.lastAtIso)?.timeIntervalSince1970 ?? 0
            let rTs = VietnameseTimeFormatter.parseDate(rhs.lastAtIso)?.timeIntervalSince1970 ?? 0
            if lTs != rTs {
                return lTs > rTs
            }
            if lhs.lastAtIso != rhs.lastAtIso {
                return lhs.lastAtIso > rhs.lastAtIso
            }
            if (lhs.unreadCount > 0) != (rhs.unreadCount > 0) {
                return lhs.unreadCount > 0
            }
            if lhs.isCouple != rhs.isCouple {
                return lhs.isCouple
            }
            return lhs.target.title.localizedCaseInsensitiveCompare(rhs.target.title) == .orderedAscending
        }
    }

    private func seedPreviewsFromCache(using engine: SoulLinkEngine) {
        for f in friends {
            let key = "DIRECT:\(f.userId.lowercased())"
            if let thread = try? engine.getChatThreadState(conversationType: "DIRECT", targetId: f.userId) {
                if let preview = thread.lastMessagePreview, !preview.isEmpty {
                    previewByKey[key] = (formatPreview(preview), thread.lastMessageAt ?? "", Int(thread.unreadCount))
                } else if let newest = thread.messages.first {
                    let preview = newest.isRecalled ? "Tin nhắn đã bị thu hồi" : formatThreadItemPreview(newest)
                    let text = newest.isMine ? "Bạn: \(preview)" : preview
                    previewByKey[key] = (text, newest.sentAt, Int(thread.unreadCount))
                }
            }
        }
        for g in chatGroups {
            let key = "GROUP:\(g.id.lowercased())"
            if let thread = try? engine.getChatThreadState(conversationType: "GROUP", targetId: g.id) {
                if let preview = thread.lastMessagePreview, !preview.isEmpty {
                    previewByKey[key] = (formatPreview(preview), thread.lastMessageAt ?? "", Int(thread.unreadCount))
                } else if let newest = thread.messages.first {
                    let preview = newest.isRecalled ? "Tin nhắn đã bị thu hồi" : formatThreadItemPreview(newest)
                    let text = newest.senderName.isEmpty ? preview : "\(newest.senderName): \(preview)"
                    previewByKey[key] = (text, newest.sentAt, Int(thread.unreadCount))
                }
            }
        }
    }

    private func formatThreadItemPreview(_ item: ChatMessageItem) -> String {
        let base = formatPreview(item.content, messageType: item.messageType)
        if !base.isEmpty { return base }
        if !(item.videoUrl?.isEmpty ?? true) { return "🎬 Video" }
        if !item.imageMediaIds.isEmpty { return "📷 Hình ảnh" }
        return "Tin nhắn"
    }

    private func formatPreview(_ raw: String, messageType: String = "") -> String {
        let upperType = messageType.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if upperType == "VOICE_OPUS" {
            return "🎤 Tin nhắn thoại"
        }
        if upperType == "PRODUCT_INQUIRY" || upperType == "MARKET_INQUIRY" {
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            if let data = trimmed.data(using: .utf8),
               let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
               let title = ((obj["item_title"] as? String) ?? (obj["title"] as? String))?
                .trimmingCharacters(in: .whitespacesAndNewlines),
               !title.isEmpty {
                return "🛍️ Hỏi mua: \(title)"
            }
            return "🛍️ Quan tâm sản phẩm"
        }
        if let file = ChatFileAttachmentInfo.parse(from: raw) {
            return "📎 \(file.fileName)"
        }
        if raw.contains("[[SOULLINK_POST]]") || raw.contains("[[SOULLINK_POST_SHARE]]") || (raw.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("{") && raw.contains("\"post_share\"")) {
            return "📝 Đã chia sẻ bài viết"
        }
        if raw.contains("[[SOULLINK_LOCATION]]") || upperType == "LOCATION" {
            return "📍 Đã chia sẻ vị trí"
        }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("{"), trimmed.contains("\"item_id\"") {
            if let data = trimmed.data(using: .utf8),
               let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
               let title = ((obj["item_title"] as? String) ?? (obj["title"] as? String))?
                .trimmingCharacters(in: .whitespacesAndNewlines),
               !title.isEmpty {
                return "🛍️ Hỏi mua: \(title)"
            }
            return "🛍️ Hỏi mua sản phẩm"
        }
        return trimmed
    }
}

enum InboxNotificationFolderKind: Identifiable {
    case all
    case interaction
    case system

    var id: String {
        switch self {
        case .all: return "all"
        case .interaction: return "interaction"
        case .system: return "system"
        }
    }
}

// MARK: - MessagesView

struct MessagesView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @ObservedObject private var draftStore = ChatDraftAndScrollStore.shared
    @StateObject private var vm = MessagesViewModel()

    @Binding var isInChatDetail: Bool
    var bottomClearance: CGFloat = 84

    @State private var selectedFilter: MessagesFilter = .all
    @State private var searchQuery: String = ""
    @State private var activeTarget: ChatConversationTarget?
    @State private var pendingScrollMessageId: String?
    @State private var pendingSheetChatTarget: ChatConversationTarget?
    @State private var pendingSheetScrollMessageId: String?

    @State private var showArchiveSheet: Bool = false
    @State private var showCreateGroupSheet: Bool = false
    @State private var showSearchSheet: Bool = false
    @State private var showEditMoodSheet: Bool = false
    @State private var showCloudBackupScreen: Bool = false
    @State private var showPinSettingsSheet: Bool = false
    @State private var activeNotificationFolder: InboxNotificationFolderKind?

    init(isInChatDetail: Binding<Bool> = .constant(false), bottomClearance: CGFloat = 84) {
        self._isInChatDetail = isInChatDetail
        self.bottomClearance = bottomClearance
    }

    private static let onlineGreen = MeyinAccent.onlineGreen

    private var onlineFriendsList: [FriendLocationInfo] {
        vm.onlineFriends(myUserId: engineManager.currentProfile?.id ?? "")
    }

    private var allDirectCount: Int {
        vm.buildConversations(filter: .direct, query: "", myUserId: engineManager.currentProfile?.id ?? "").count
    }

    private var allGroupCount: Int {
        vm.buildConversations(filter: .groups, query: "", myUserId: engineManager.currentProfile?.id ?? "").count
    }

    private var totalUnreadNotifications: Int {
        max(0, engineManager.unreadNotificationsCount) + max(0, engineManager.unreadSystemNotificationsCount)
    }

    private var latestNotificationSummary: String {
        UnifiedNotificationHelper.latestBannerSummary(
            interactions: engineManager.interactionNotifications,
            system: engineManager.systemNotifications
        )
    }

    private var visibleConversations: [ConversationListItem] {
        vm.buildConversations(
            filter: selectedFilter,
            query: searchQuery,
            myUserId: engineManager.currentProfile?.id ?? ""
        )
    }

    var body: some View {
        VStack(spacing: 0) {
            pillInboxHeader
                .padding(.horizontal, 14)
                .padding(.top, 8)
                .padding(.bottom, 6)

            if engineManager.isNetworkOffline || !engineManager.connectionBadgeStatus.isConnected {
                wsStatusHeader
            }

            ScrollView {
                LazyVStack(spacing: 0) {
                    moodAndOnlineStrip
                    Divider().background(AppPalette.border.opacity(0.6))

                    inboxNotificationBannerRow
                    Divider().background(AppPalette.border.opacity(0.6))

                    filterPillTabsRow

                    if let errorMsg = vm.errorMessage, !errorMsg.isEmpty {
                        errorNoticeBanner(errorMsg)
                    }

                    conversationListContent
                }
                .padding(.bottom, bottomClearance + 16)
            }
            .background(AppPalette.canvas)
            .refreshable {
                await vm.refreshAll(using: engineManager)
            }
        }
        .background(AppPalette.canvas.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .onChange(of: activeTarget != nil) { inDetail in
            isInChatDetail = inDetail || showArchiveSheet
        }
        .onChange(of: showArchiveSheet) { showing in
            isInChatDetail = showing || (activeTarget != nil)
        }
        .navigationDestination(isPresented: Binding(
            get: { activeTarget != nil },
            set: {
                if !$0 {
                    activeTarget = nil
                    pendingScrollMessageId = nil
                }
            }
        )) {
            if let target = activeTarget {
                ChatThreadView(target: target, initialScrollMessageId: pendingScrollMessageId)
                    .environmentObject(engineManager)
                    .toolbar(.hidden, for: .tabBar)
            }
        }
        .navigationDestination(isPresented: $showCloudBackupScreen) {
            CloudStorageSettingsView()
                .environmentObject(engineManager)
                .toolbar(.hidden, for: .tabBar)
        }
        .sheet(isPresented: $showArchiveSheet, onDismiss: {
            flushPendingSheetNavigation()
        }) {
            ArchivedConversationsSheetView(
                archived: vm.archivedConversations,
                onUnarchive: { record in
                    Task { await vm.unarchiveConversation(record, using: engineManager) }
                },
                onOpenConversation: { convType, targetId, title, subtitle, avatarUrl, scrollMsgId in
                    pendingSheetScrollMessageId = scrollMsgId
                    pendingSheetChatTarget = ChatConversationTarget(
                        kind: convType.uppercased() == "GROUP" ? .group : .direct,
                        targetId: targetId,
                        title: title,
                        subtitle: subtitle,
                        avatarUrl: avatarUrl,
                        isOnline: false,
                        isVerified: false
                    )
                    showArchiveSheet = false
                }
            )
            .environmentObject(engineManager)
        }
        .sheet(isPresented: $showCreateGroupSheet, onDismiss: {
            flushPendingSheetNavigation()
        }) {
            CreateChatGroupSheet(friends: vm.friends) { name, memberIds in
                let created = try await vm.createChatGroup(
                    name: name,
                    memberIds: memberIds,
                    using: engineManager
                )
                pendingSheetScrollMessageId = nil
                pendingSheetChatTarget = ChatConversationTarget(
                    kind: .group,
                    targetId: created.id,
                    title: created.name,
                    subtitle: "Nhóm · \(created.membersCount) thành viên",
                    avatarUrl: created.avatarUrl,
                    isOnline: false,
                    isVerified: false
                )
            }
        }
        .sheet(isPresented: $showPinSettingsSheet) {
            PinSecuritySettingsSheet()
                .environmentObject(engineManager)
        }
        .sheet(item: $activeNotificationFolder) { folder in
            InboxNotificationsFolderSheetView(folder: folder)
                .environmentObject(engineManager)
                .presentationDragIndicator(.visible)
        }
        .sheet(isPresented: $showSearchSheet) {
            MessagesSearchSheetView(
                friends: vm.friends,
                searchQuery: $searchQuery
            ) { target in
                showSearchSheet = false
                pendingScrollMessageId = nil
                activeTarget = target
            }
        }
        .sheet(isPresented: $showEditMoodSheet) {
            EditMyMoodSheetView(currentMood: vm.myCurrentMood) { emoji, text in
                Task { await vm.updateMyMood(emoji: emoji, statusText: text, using: engineManager) }
            }
        }
        .onReceive(engineManager.$activeChatSwitchTarget) { nextTarget in
            if let nextTarget {
                engineManager.activeChatSwitchTarget = nil
                pendingScrollMessageId = nil
                activeTarget = nextTarget
            }
        }
        .task {
            await vm.loadInitialIfNeeded(using: engineManager)
            if let queued = engineManager.activeChatSwitchTarget {
                engineManager.activeChatSwitchTarget = nil
                pendingScrollMessageId = nil
                activeTarget = queued
            }
        }
    }

    private func flushPendingSheetNavigation() {
        guard let target = pendingSheetChatTarget else { return }
        pendingScrollMessageId = pendingSheetScrollMessageId
        pendingSheetScrollMessageId = nil
        pendingSheetChatTarget = nil
        activeTarget = target
    }

    // MARK: - Pill Header, Mood Strip, Notification Banner & Filter Tabs

    private var pillInboxHeader: some View {
        HStack(spacing: 8) {
            Text("Tin nhắn")
                .font(.title3.bold())
                .foregroundColor(AppPalette.textPrimary)
                .frame(maxWidth: .infinity, alignment: .leading)

            Button {
                HapticFeedback.light()
                showArchiveSheet = true
            } label: {
                ZStack(alignment: .topTrailing) {
                    Image(systemName: "archivebox.fill")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundColor(AppPalette.primary)
                        .frame(width: 36, height: 36)

                    if !vm.archivedConversations.isEmpty {
                        Text("\(vm.archivedConversations.count)")
                            .font(.system(size: 9, weight: .bold))
                            .foregroundColor(.white)
                            .padding(.horizontal, 4.5)
                            .padding(.vertical, 1)
                            .background(MeyinAccent.redBadge)
                            .clipShape(Capsule())
                            .offset(x: 2, y: 1)
                    }
                }
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Tin nhắn chờ và lưu trữ")

            Button {
                HapticFeedback.light()
                showCreateGroupSheet = true
            } label: {
                Image(systemName: "plus")
                    .font(.system(size: 16, weight: .bold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 34, height: 34)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Tạo nhóm hoặc chat mới")

            Button {
                HapticFeedback.light()
                showSearchSheet = true
            } label: {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 34, height: 34)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Tìm kiếm người dùng để nhắn tin")
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(AppPalette.surface)
        .clipShape(Capsule())
        .overlay(
            Capsule()
                .stroke(AppPalette.border.opacity(0.85), lineWidth: 0.75)
        )
    }

    private var moodAndOnlineStrip: some View {
        let myName = engineManager.currentProfile?.displayName ?? engineManager.currentProfile?.username ?? "Tôi"
        let myAvatar = engineManager.currentProfile?.avatarUrl

        return ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 14) {
                Button {
                    HapticFeedback.light()
                    showEditMoodSheet = true
                } label: {
                    VStack(spacing: 5) {
                        ZStack(alignment: .bottomTrailing) {
                            AvatarCircleView(avatarUrl: myAvatar, displayName: myName, size: 52)
                            Text(vm.myCurrentMood?.emoji.isEmpty == false ? (vm.myCurrentMood?.emoji ?? "+") : "+")
                                .font(.system(size: 11, weight: .bold))
                                .padding(4)
                                .background(AppPalette.primarySoft)
                                .clipShape(Circle())
                                .overlay(Circle().stroke(AppPalette.canvas, lineWidth: 1.5))
                        }
                        Text(vm.myCurrentMood?.statusText.isEmpty == false ? (vm.myCurrentMood?.statusText ?? "Ghim tâm trạng") : "Ghim tâm trạng")
                            .font(.caption2)
                            .foregroundColor(AppPalette.textSecondary)
                            .lineLimit(1)
                    }
                    .frame(width: 68)
                }
                .buttonStyle(.plain)

                if !vm.friendsMoods.isEmpty {
                    ForEach(vm.friendsMoods, id: \.userId) { mood in
                        Button {
                            HapticFeedback.light()
                            pendingScrollMessageId = nil
                            activeTarget = ChatConversationTarget(
                                kind: .direct,
                                targetId: mood.userId,
                                title: mood.displayName.isEmpty ? mood.username : mood.displayName,
                                subtitle: "@\(mood.username)",
                                avatarUrl: mood.avatarUrl,
                                isOnline: mood.isOnline,
                                isVerified: false
                            )
                        } label: {
                            VStack(spacing: 5) {
                                ZStack(alignment: .bottomTrailing) {
                                    AvatarCircleView(avatarUrl: mood.avatarUrl, displayName: mood.displayName, size: 52)
                                        .overlay {
                                            if mood.isOnline {
                                                Circle()
                                                    .stroke(mood.isCouple ? MeyinAccent.pink : Self.onlineGreen, lineWidth: 2.2)
                                                    .padding(-2)
                                            }
                                        }
                                    if !mood.emoji.isEmpty {
                                        Text(mood.emoji)
                                            .font(.system(size: 11))
                                            .padding(3.5)
                                            .background(AppPalette.surfaceElevated)
                                            .clipShape(Circle())
                                            .overlay(Circle().stroke(AppPalette.canvas, lineWidth: 1.5))
                                    }
                                }
                                Text(mood.statusText.isEmpty ? mood.displayName : mood.statusText)
                                    .font(.caption2.weight(mood.isCouple ? .semibold : .regular))
                                    .foregroundColor(mood.isCouple ? MeyinAccent.pink : AppPalette.textPrimary)
                                    .lineLimit(1)
                            }
                            .frame(width: 68)
                        }
                        .buttonStyle(.plain)
                    }
                } else {
                    ForEach(onlineFriendsList, id: \.userId) { friend in
                        let displayName = friend.displayName.isEmpty ? friend.username : friend.displayName
                        Button {
                            HapticFeedback.light()
                            pendingScrollMessageId = nil
                            activeTarget = ChatConversationTarget(
                                kind: .direct,
                                targetId: friend.userId,
                                title: displayName,
                                subtitle: "@\(friend.username)",
                                avatarUrl: friend.avatarUrl,
                                isOnline: friend.isOnline,
                                isVerified: friend.isVerifiedRealUser
                            )
                        } label: {
                            VStack(spacing: 5) {
                                ZStack(alignment: .bottomTrailing) {
                                    AvatarCircleView(avatarUrl: friend.avatarUrl, displayName: displayName, size: 52)
                                        .overlay(
                                            Circle()
                                                .stroke(Self.onlineGreen, lineWidth: 2.2)
                                                .padding(-2)
                                        )
                                    Circle()
                                        .fill(Self.onlineGreen)
                                        .frame(width: 13, height: 13)
                                        .overlay(Circle().stroke(AppPalette.canvas, lineWidth: 2))
                                }
                                Text(displayName)
                                    .font(.caption2.weight(.medium))
                                    .foregroundColor(AppPalette.textPrimary)
                                    .lineLimit(1)
                            }
                            .frame(width: 68)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
        }
        .background(AppPalette.canvas)
    }

    private var inboxNotificationBannerRow: some View {
        Button {
            HapticFeedback.light()
            activeNotificationFolder = .all
        } label: {
            HStack(spacing: 12) {
                ZStack {
                    Circle()
                        .fill(Color(red: 1.0, green: 45.0 / 255.0, blue: 85.0 / 255.0).opacity(0.16))
                        .frame(width: 48, height: 48)
                    Image(systemName: "bell.fill")
                        .font(.system(size: 20))
                        .foregroundColor(Color(red: 1.0, green: 45.0 / 255.0, blue: 85.0 / 255.0))
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text("Thông báo")
                        .font(.subheadline.bold())
                        .foregroundColor(AppPalette.textPrimary)
                    Text(verbatim: latestNotificationSummary)
                        .font(.caption)
                        .fontWeight(totalUnreadNotifications > 0 ? .semibold : .regular)
                        .foregroundColor(totalUnreadNotifications > 0 ? AppPalette.textPrimary : AppPalette.textSecondary)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                if totalUnreadNotifications > 0 {
                    Text(totalUnreadNotifications > 99 ? "99+" : "\(totalUnreadNotifications)")
                        .font(.caption2.bold())
                        .foregroundColor(.white)
                        .padding(.horizontal, 6.5)
                        .padding(.vertical, 2)
                        .background(MeyinAccent.redBadge)
                        .clipShape(Capsule())
                }
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textSecondary)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .background(AppPalette.canvas)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private var filterPillTabsRow: some View {
        HStack(spacing: 8) {
            ForEach(MessagesFilter.allCases) { f in
                let isSelected = selectedFilter == f
                let count: Int = {
                    switch f {
                    case .all: return allDirectCount + allGroupCount
                    case .direct: return allDirectCount
                    case .groups: return allGroupCount
                    }
                }()
                Button {
                    HapticFeedback.light()
                    selectedFilter = f
                } label: {
                    Text("\(f.title) (\(count))")
                        .font(.caption.weight(isSelected ? .bold : .medium))
                        .foregroundColor(isSelected ? .white : AppPalette.textPrimary)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 7)
                        .background(isSelected ? MeyinAccent.pink : AppPalette.surfaceElevated)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
    }

    @ViewBuilder
    private var conversationListContent: some View {
        if vm.isLoading && visibleConversations.isEmpty {
            ProgressView("Đang đồng bộ hội thoại...")
                .padding(.vertical, 40)
        } else if visibleConversations.isEmpty {
            VStack(spacing: 10) {
                Image(systemName: "bubble.left.and.bubble.right.fill")
                    .font(.system(size: 36))
                    .foregroundColor(AppPalette.secondary)
                Text("Chưa có cuộc trò chuyện nào")
                    .font(.headline)
                    .foregroundColor(AppPalette.textPrimary)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 32)
        } else {
            ForEach(Array(visibleConversations.enumerated()), id: \.element.id) { index, item in
                conversationRow(item)
                if index < visibleConversations.count - 1 {
                    Divider()
                        .background(AppPalette.border.opacity(0.45))
                        .padding(.leading, 76)
                }
            }
        }
    }

    private func errorNoticeBanner(_ errorMsg: String) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundColor(AppPalette.danger)
            Text(verbatim: errorMsg)
                .font(.caption)
                .foregroundColor(AppPalette.danger)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button("Thử lại") {
                HapticFeedback.light()
                Task { await vm.refreshAll(using: engineManager) }
            }
            .font(.caption.weight(.bold))
            .foregroundColor(AppPalette.primary)
            Button {
                vm.errorMessage = nil
            } label: {
                Image(systemName: "xmark")
                    .font(.caption2.bold())
                    .foregroundColor(AppPalette.danger)
            }
        }
        .padding(12)
        .background(AppPalette.dangerSoft)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
    }

    private func inboxNotificationFolderRow(
        icon: String,
        tint: Color,
        title: String,
        subtitle: String,
        unreadCount: Int,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            HapticFeedback.light()
            action()
        } label: {
            HStack(spacing: 12) {
                ZStack {
                    Circle()
                        .fill(tint.opacity(0.14))
                        .frame(width: 50, height: 50)
                    Image(systemName: icon)
                        .font(.title3)
                        .foregroundColor(tint)
                }

                VStack(alignment: .leading, spacing: 3) {
                    Text(title)
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(AppPalette.textPrimary)
                    Text(subtitle)
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }

                Spacer(minLength: 4)

                if unreadCount > 0 {
                    Text(unreadCount > 99 ? "99+" : "\(unreadCount)")
                        .font(.caption2.bold())
                        .foregroundColor(.white)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(AppPalette.danger)
                        .clipShape(Capsule())
                }

                Image(systemName: "chevron.right")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .background(AppPalette.canvas)
        }
        .buttonStyle(.plain)
    }

    private var wsStatusHeader: some View {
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

        return HStack(spacing: 8) {
            Circle()
                .fill(dotColor)
                .frame(width: 8, height: 8)
                .aspectRatio(1, contentMode: .fit)
            Text(wsStatusLabel)
                .font(.caption.weight(.medium))
                .foregroundColor(badge.isConnected ? AppPalette.textSecondary : dotColor)
                .lineLimit(1)
            Spacer(minLength: 6)
            if !badge.isConnected && !engineManager.isNetworkOffline {
                Button("Kết nối lại") {
                    HapticFeedback.light()
                    engineManager.reconnectRealtimeNow(triggerFullSync: true)
                    Task { await vm.refreshAll(using: engineManager) }
                }
                .font(.caption.weight(.bold))
                .foregroundColor(AppPalette.primary)
                .fixedSize(horizontal: true, vertical: false)
            }
        }
        .padding(.horizontal, 14)
        .padding(.top, 8)
    }

    private var wsStatusLabel: String {
        if engineManager.isNetworkOffline {
            return "Ngoại tuyến · Đang chờ kết nối mạng"
        }
        switch engineManager.wsState {
        case .connected:
            return "WebSocket Realtime đã kết nối · E2EE X25519"
        case .connecting:
            return "Đang kết nối WebSocket..."
        case .reconnecting(_, let attempt, _, _):
            return "Đang thử kết nối lại (lần \(attempt))..."
        case .disconnected(_, let reason):
            return reason.isEmpty ? "Chưa kết nối WebSocket" : reason
        }
    }

    private var searchAndFilterBar: some View {
        VStack(spacing: 8) {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass")
                    .foregroundColor(AppPalette.textSecondary)
                TextField("Tìm kiếm cuộc trò chuyện...", text: $searchQuery)
                if !searchQuery.isEmpty {
                    Button {
                        searchQuery = ""
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundColor(AppPalette.textSecondary)
                    }
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 9)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
            )

            Picker("Lọc hội thoại", selection: $selectedFilter) {
                ForEach(MessagesFilter.allCases) { f in
                    Text(f.title).tag(f)
                }
            }
            .pickerStyle(.segmented)
        }
        .padding(.horizontal, 14)
    }

    private var onlineFriendsStrip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 14) {
                ForEach(onlineFriendsList, id: \.userId) { friend in
                    let displayName = friend.displayName.isEmpty ? friend.username : friend.displayName
                    Button {
                        HapticFeedback.light()
                        pendingScrollMessageId = nil
                        activeTarget = ChatConversationTarget(
                            kind: .direct,
                            targetId: friend.userId,
                            title: displayName,
                            subtitle: "@\(friend.username)",
                            avatarUrl: friend.avatarUrl,
                            isOnline: friend.isOnline,
                            isVerified: friend.isVerifiedRealUser
                        )
                    } label: {
                        VStack(spacing: 5) {
                            ZStack(alignment: .bottomTrailing) {
                                AvatarCircleView(
                                    avatarUrl: friend.avatarUrl,
                                    displayName: displayName,
                                    size: 50
                                )
                                .overlay(
                                    Circle()
                                        .stroke(Self.onlineGreen, lineWidth: 2.5)
                                        .padding(-2.5)
                                )
                                Circle()
                                    .fill(Self.onlineGreen)
                                    .frame(width: 13, height: 13)
                                    .overlay(Circle().stroke(AppPalette.canvas, lineWidth: 2))
                            }
                            .padding(.top, 3)

                            Text(displayName)
                                .font(.caption2.weight(.medium))
                                .foregroundColor(AppPalette.textPrimary)
                                .lineLimit(1)
                        }
                        .frame(width: 62)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
        }
        .background(AppPalette.canvas)
    }

    private func conversationRow(_ item: ConversationListItem) -> some View {
        let draft = draftStore.draft(for: item.target.conversationKey)
        let hasHistory = !item.lastAtIso.isEmpty || item.unreadCount > 0 || !draft.isEmpty
        return Button {
            HapticFeedback.light()
            pendingScrollMessageId = nil
            activeTarget = item.target
        } label: {
            HStack(spacing: 12) {
                if item.target.kind == .group {
                    ZStack {
                        RoundedRectangle(cornerRadius: 15, style: .continuous)
                            .fill(AppPalette.secondary.opacity(0.16))
                            .frame(width: 50, height: 50)
                        Image(systemName: "person.3.fill")
                            .font(.system(size: 20, weight: .semibold))
                            .foregroundColor(AppPalette.secondary)
                    }
                } else {
                    ZStack(alignment: .bottomTrailing) {
                        AvatarCircleView(
                            avatarUrl: item.target.avatarUrl,
                            displayName: item.target.title,
                            size: 50
                        )
                        .overlay {
                            if item.target.isOnline {
                                Circle()
                                    .stroke(Self.onlineGreen, lineWidth: 2.2)
                                    .padding(-2)
                            }
                        }
                        if item.target.isOnline {
                            Circle()
                                .fill(Self.onlineGreen)
                                .frame(width: 13, height: 13)
                                .overlay(Circle().stroke(AppPalette.canvas, lineWidth: 2))
                        }
                    }
                }

                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 5) {
                        Text(item.target.title)
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)
                            .lineLimit(1)
                        if item.target.isVerified {
                            VerifiedRealUserStarBadge(compact: true)
                        }
                        if item.target.kind == .group {
                            Text(item.target.subtitle.replacingOccurrences(of: "·", with: "•"))
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundColor(AppPalette.secondary)
                                .padding(.horizontal, 7)
                                .padding(.vertical, 2)
                                .background(AppPalette.secondary.opacity(0.14))
                                .clipShape(Capsule())
                        } else if item.isCouple {
                            Text("Người thương")
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundColor(AppPalette.primary)
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(AppPalette.primarySoft)
                                .clipShape(Capsule())
                        }
                        Spacer(minLength: 4)
                    }

                    if item.target.kind == .direct && !hasHistory {
                        Text(item.target.subtitle)
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)
                            .lineLimit(1)
                    } else if !draft.isEmpty {
                        Text("[Nháp] \(draft)")
                            .font(.caption)
                            .foregroundColor(AppPalette.primary)
                            .lineLimit(1)
                    } else {
                        Text(item.lastPreview)
                            .font(.caption)
                            .foregroundColor(item.unreadCount > 0 ? AppPalette.textPrimary : AppPalette.textSecondary)
                            .fontWeight(item.unreadCount > 0 ? .semibold : .regular)
                            .lineLimit(1)
                    }
                }

                if item.target.kind == .direct && !hasHistory {
                    Text("Nhắn tin")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 7)
                        .background(MeyinAccent.pink)
                        .clipShape(Capsule())
                } else {
                    VStack(alignment: .trailing, spacing: 4) {
                        let timeText = VietnameseTimeFormatter.relative(from: item.lastAtIso)
                        if !timeText.isEmpty {
                            Text(timeText)
                                .font(.caption2)
                                .foregroundColor(item.unreadCount > 0 ? AppPalette.primary : AppPalette.textSecondary)
                        }
                        if item.unreadCount > 0 {
                            Text(item.unreadCount > 99 ? "99+" : "\(item.unreadCount)")
                                .font(.caption2.bold())
                                .foregroundColor(.white)
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(AppPalette.primary)
                                .clipShape(Capsule())
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .background(AppPalette.canvas)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button {
                Task { await vm.archiveConversation(item, using: engineManager) }
            } label: {
                Label("Lưu trữ hội thoại", systemImage: "archivebox")
            }
        }
    }
}

// MARK: - Archived Conversations & Search Sheet

private struct ArchivedConversationsSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let archived: [ArchivedConversationRecord]
    let onUnarchive: (ArchivedConversationRecord) -> Void
    let onOpenConversation: (String, String, String, String, String?, String?) -> Void

    @State private var searchQuery: String = ""
    @State private var searchHits: [ArchivedMessageSearchHitRecord] = []

    var body: some View {
        NavigationStack {
            VStack(spacing: 12) {
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass")
                        .foregroundColor(AppPalette.textSecondary)
                    TextField("Tìm nội dung tin nhắn đã lưu trữ...", text: $searchQuery)
                        .onChange(of: searchQuery) { newQuery in
                            performArchiveSearch(newQuery)
                        }
                    if !searchQuery.isEmpty {
                        Button {
                            searchQuery = ""
                            searchHits = []
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .foregroundColor(AppPalette.textSecondary)
                        }
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 9)
                .background(AppPalette.surface)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .padding(.horizontal, 16)
                .padding(.top, 10)

                ScrollView {
                    LazyVStack(spacing: 10) {
                        if !searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            if searchHits.isEmpty {
                                Text("Không tìm thấy tin nhắn nào khớp từ khóa.")
                                    .font(.footnote)
                                    .foregroundColor(AppPalette.textSecondary)
                                    .padding(.vertical, 32)
                            } else {
                                ForEach(searchHits, id: \.messageId) { hit in
                                    Button {
                                        onOpenConversation(
                                            hit.conversationType,
                                            hit.targetId,
                                            hit.conversationTitle,
                                            hit.senderName,
                                            hit.avatarUrl,
                                            hit.messageId
                                        )
                                    } label: {
                                        VStack(alignment: .leading, spacing: 4) {
                                            HStack {
                                                Text(hit.conversationTitle)
                                                    .font(.subheadline.weight(.bold))
                                                    .foregroundColor(AppPalette.textPrimary)
                                                Spacer()
                                                Text(VietnameseTimeFormatter.relative(from: hit.createdAtIso))
                                                    .font(.caption2)
                                                    .foregroundColor(AppPalette.textSecondary)
                                            }
                                            Text("\(hit.senderName): \(hit.content)")
                                                .font(.caption)
                                                .foregroundColor(AppPalette.textSecondary)
                                                .lineLimit(2)
                                        }
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .solidCard(cornerRadius: 12, padding: 12)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        } else if archived.isEmpty {
                            VStack(spacing: 10) {
                                Image(systemName: "archivebox")
                                    .font(.system(size: 34))
                                    .foregroundColor(AppPalette.textSecondary)
                                Text("Chưa có hội thoại nào trong Kho lưu trữ")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundColor(AppPalette.textPrimary)
                            }
                            .padding(.vertical, 40)
                        } else {
                            ForEach(archived.map { (id: "\($0.conversationType):\($0.targetId)", rec: $0) }, id: \.id) { item in
                                let rec = item.rec
                                HStack(spacing: 12) {
                                    AvatarCircleView(avatarUrl: rec.avatarUrl, displayName: rec.title, size: 42)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(rec.title)
                                            .font(.subheadline.weight(.bold))
                                            .foregroundColor(AppPalette.textPrimary)
                                        Text(rec.lastMessagePreview ?? rec.subtitle)
                                            .font(.caption)
                                            .foregroundColor(AppPalette.textSecondary)
                                            .lineLimit(1)
                                    }
                                    Spacer()
                                    Button("Bỏ lưu trữ") {
                                        onUnarchive(rec)
                                    }
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(AppPalette.primary)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(AppPalette.primarySoft)
                                    .clipShape(Capsule())
                                }
                                .solidCard(cornerRadius: 12, padding: 12)
                                .onTapGesture {
                                    onOpenConversation(
                                        rec.conversationType,
                                        rec.targetId,
                                        rec.title,
                                        rec.subtitle,
                                        rec.avatarUrl,
                                        nil
                                    )
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 16)
                }
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Kho lưu trữ hội thoại")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
        }
    }

    private func performArchiveSearch(_ query: String) {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, let engine = engineManager.engine else {
            searchHits = []
            return
        }
        searchHits = (try? engine.searchArchivedMessages(query: trimmed)) ?? []
    }
}

// MARK: - Create Chat Group Sheet

private struct CreateChatGroupSheet: View {
    @Environment(\.dismiss) private var dismiss

    let friends: [FriendLocationInfo]
    let onCreate: (String, [String]) async throws -> Void

    @State private var groupName: String = ""
    @State private var selectedMemberIds: Set<String> = []
    @State private var isCreating: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: 14) {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Tên nhóm chat")
                        .font(.caption.weight(.medium))
                        .foregroundColor(AppPalette.textSecondary)
                    TextField("Nhập tên nhóm...", text: $groupName)
                        .padding(12)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .solidCard()
                .padding(.horizontal, 16)
                .padding(.top, 12)

                List(friends, id: \.userId) { friend in
                    let isSelected = selectedMemberIds.contains(friend.userId)
                    Button {
                        if isSelected {
                            selectedMemberIds.remove(friend.userId)
                        } else {
                            selectedMemberIds.insert(friend.userId)
                        }
                    } label: {
                        HStack(spacing: 10) {
                            AvatarCircleView(avatarUrl: friend.avatarUrl, displayName: friend.displayName, size: 36)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(friend.displayName)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundColor(AppPalette.textPrimary)
                                Text("@\(friend.username)")
                                    .font(.caption)
                                    .foregroundColor(AppPalette.textSecondary)
                            }
                            Spacer()
                            Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                                .foregroundColor(isSelected ? AppPalette.primary : AppPalette.textSecondary)
                        }
                    }
                    .listRowBackground(AppPalette.surface)
                }
                .scrollContentBackground(.hidden)

                if let errorMessage {
                    Text(errorMessage)
                        .font(.caption)
                        .foregroundColor(AppPalette.danger)
                        .padding(.horizontal, 16)
                }

                Button {
                    Task { await submit() }
                } label: {
                    HStack {
                        if isCreating {
                            MeyinLoadingView()
                                .progressViewStyle(CircularProgressViewStyle(tint: .white))
                        }
                        Text(isCreating ? "Đang tạo nhóm..." : "Tạo nhóm chat (\(selectedMemberIds.count))")
                    }
                }
                .buttonStyle(SolidPrimaryButtonStyle(isDisabled: !canCreateGroup))
                .disabled(!canCreateGroup)
                .padding(.horizontal, 16)
                .padding(.bottom, 16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Tạo nhóm chat mới")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                        .disabled(isCreating)
                }
            }
        }
    }

    private var canCreateGroup: Bool {
        !isCreating
            && !groupName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && !selectedMemberIds.isEmpty
    }

    private func submit() async {
        guard !isCreating else { return }
        guard !selectedMemberIds.isEmpty else {
            errorMessage = "Vui lòng chọn ít nhất 1 thành viên để tạo nhóm."
            return
        }
        isCreating = true
        errorMessage = nil
        defer { isCreating = false }

        do {
            try await onCreate(groupName, Array(selectedMemberIds))
            HapticFeedback.success()
            dismiss()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}

// MARK: - Inbox Notifications Sheet (Unified Sync with EngineManager & NotificationsTabView)

private struct InboxNotificationsFolderSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let folder: InboxNotificationFolderKind

    @State private var selectedTab: NotificationFilterTab = .all
    @State private var isLoading: Bool = false
    @State private var selectedAlertTitle: String?
    @State private var selectedAlertBody: String = ""

    private var allItems: [UnifiedNotificationItem] {
        UnifiedNotificationHelper.mergedAndSorted(
            interactions: engineManager.interactionNotifications,
            system: engineManager.systemNotifications
        )
    }

    private var visibleItems: [UnifiedNotificationItem] {
        UnifiedNotificationHelper.filter(allItems, by: selectedTab)
    }

    private var hasUnread: Bool {
        allItems.contains { !$0.isRead }
    }

    var body: some View {
        let root = sheetMainContent
        let withToolbar = attachSheetToolbar(to: root)
        return attachSheetLifecycle(to: withToolbar)
    }

    @MainActor
    private var sheetMainContent: some View {
        NavigationStack {
            VStack(spacing: 0) {
                Picker("Bộ lọc thông báo", selection: $selectedTab) {
                    ForEach(NotificationFilterTab.allCases) { tab in
                        Text(tab.title).tag(tab)
                    }
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, 16)
                .padding(.vertical, 10)

                ScrollView {
                    LazyVStack(spacing: 10) {
                        sheetListContent
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 20)
                }
                .refreshable {
                    await refreshNotifications()
                }
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Thông báo")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
                if hasUnread {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Đọc hết") {
                            HapticFeedback.light()
                            Task { await engineManager.refreshAllNotifications(markAllRead: true) }
                        }
                    }
                }
            }
        }
    }

    @MainActor
    private func attachSheetToolbar<Content: View>(to content: Content) -> some View {
        content.alert(
            selectedAlertTitle ?? "Thông báo hệ thống",
            isPresented: Binding(
                get: { selectedAlertTitle != nil },
                set: { if !$0 { selectedAlertTitle = nil } }
            )
        ) {
            Button("Đã hiểu", role: .cancel) { selectedAlertTitle = nil }
        } message: {
            Text(verbatim: selectedAlertBody)
        }
    }

    @MainActor
    private func attachSheetLifecycle<Content: View>(to content: Content) -> some View {
        content.task {
            switch folder {
            case .all: selectedTab = .all
            case .interaction: selectedTab = .interactions
            case .system: selectedTab = .systemAndModeration
            }
            await refreshNotifications()
        }
    }

    @MainActor
    @ViewBuilder
    private var sheetListContent: some View {
        if isLoading && visibleItems.isEmpty {
            MeyinLoadingView()
                .padding(.vertical, 48)
        } else if visibleItems.isEmpty {
            VStack(spacing: 10) {
                Image(systemName: "bell.slash.fill")
                    .font(.system(size: 32))
                    .foregroundColor(AppPalette.textSecondary)
                Text("Chưa có thông báo nào.")
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textSecondary)
            }
            .padding(.vertical, 48)
        } else {
            ForEach(visibleItems) { item in
                switch item {
                case .system(let sys):
                    systemNotificationCard(sys)
                case .interaction(let notif):
                    interactionNotificationCard(notif)
                }
            }
        }
    }

    @MainActor
    private func systemNotificationCard(_ sys: SystemNotificationRecord) -> some View {
        let title = UnifiedNotificationHelper.resolvedSystemTitle(for: sys)
        let bodyText = UnifiedNotificationHelper.resolvedSystemBody(for: sys)
        let (iconName, tint) = UnifiedNotificationHelper.systemPresentation(for: sys)

        return Button {
            HapticFeedback.light()
            Task { await markSystemRead(sys) }
            selectedAlertTitle = title
            selectedAlertBody = bodyText
        } label: {
            HStack(alignment: .top, spacing: 12) {
                ZStack {
                    Circle()
                        .fill(tint.opacity(0.16))
                        .frame(width: 42, height: 42)
                    Image(systemName: iconName)
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundColor(tint)
                }

                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 6) {
                        Text(verbatim: title)
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)
                            .lineLimit(2)
                        Spacer()
                        if !sys.isRead {
                            Circle()
                                .fill(AppPalette.primary)
                                .frame(width: 8, height: 8)
                        }
                    }
                    Text(verbatim: bodyText)
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(4)
                        .fixedSize(horizontal: false, vertical: true)
                    Text(VietnameseTimeFormatter.relative(from: sys.createdAt))
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(12)
            .background(sys.isRead ? AppPalette.surface : AppPalette.primarySoft)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(sys.isRead ? AppPalette.border.opacity(0.45) : tint.opacity(0.42), lineWidth: 0.75)
            )
        }
        .buttonStyle(.plain)
    }

    @MainActor
    private func interactionNotificationCard(_ notif: NotificationRecord) -> some View {
        let type = notif.notificationType.uppercased()
        let actorName = UnifiedNotificationHelper.resolvedActorName(for: notif, normalizedType: type)
        let (actionText, badgeIcon, badgeColor) = UnifiedNotificationHelper.interactionPresentation(for: type)
        let isModerationOrSystem = NotificationsViewModel.moderationAndSystemTypes.contains(type)
        let preview = notif.previewText.trimmingCharacters(in: .whitespacesAndNewlines)

        return Button {
            HapticFeedback.light()
            Task { await markInteractionRead(notif) }
            if isModerationOrSystem {
                selectedAlertTitle = UnifiedNotificationHelper.systemAlertTitle(for: notif)
                selectedAlertBody = preview.isEmpty ? actionText : preview
            }
        } label: {
            HStack(alignment: .top, spacing: 12) {
                ZStack(alignment: .bottomTrailing) {
                    if isModerationOrSystem {
                        ZStack {
                            Circle()
                                .fill(badgeColor.opacity(0.16))
                                .frame(width: 42, height: 42)
                            Image(systemName: badgeIcon)
                                .font(.system(size: 18, weight: .semibold))
                                .foregroundColor(badgeColor)
                        }
                    } else {
                        AvatarCircleView(avatarUrl: notif.actorAvatarUrl, displayName: actorName, size: 42)
                        ZStack {
                            Circle()
                                .fill(badgeColor)
                                .frame(width: 17, height: 17)
                            Image(systemName: badgeIcon)
                                .font(.system(size: 8.5, weight: .bold))
                                .foregroundColor(.white)
                        }
                        .offset(x: 2, y: 2)
                    }
                }

                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 4) {
                        Text(verbatim: actorName)
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)
                            .lineLimit(1)
                        if !isModerationOrSystem && notif.actorIsVerifiedRealUser {
                            VerifiedRealUserStarBadge(compact: true)
                        }
                        Spacer()
                        if !notif.isRead {
                            Circle()
                                .fill(AppPalette.primary)
                                .frame(width: 8, height: 8)
                        }
                    }
                    Text(verbatim: actionText)
                        .font(.caption.weight(.medium))
                        .foregroundColor(type == "POST_MODERATION" ? AppPalette.danger : AppPalette.textPrimary)
                        .fixedSize(horizontal: false, vertical: true)
                    if !preview.isEmpty {
                        Text(verbatim: isModerationOrSystem ? preview : "\"\(preview)\"")
                            .font(.caption2)
                            .foregroundColor(AppPalette.textSecondary)
                            .lineLimit(isModerationOrSystem ? 3 : 2)
                    }
                    Text(VietnameseTimeFormatter.relative(from: notif.createdAt))
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(12)
            .background(notif.isRead ? AppPalette.surface : AppPalette.primarySoft)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(
                        notif.isRead ? AppPalette.border.opacity(0.45) : AppPalette.primary.opacity(0.35),
                        lineWidth: 0.75
                    )
            )
        }
        .buttonStyle(.plain)
    }

    private func refreshNotifications() async {
        isLoading = true
        defer { isLoading = false }
        await engineManager.refreshAllNotifications(markAllRead: false)
    }

    private func markInteractionRead(_ notif: NotificationRecord) async {
        guard !notif.isRead, let engine = engineManager.engine else { return }
        engineManager.interactionNotifications = engineManager.interactionNotifications.map { item in
            item.id == notif.id ? UnifiedNotificationHelper.markReadCopy(item, isRead: true) : item
        }
        engineManager.unreadNotificationsCount = max(0, engineManager.unreadNotificationsCount - 1)
        engineManager.syncAppBadgeCount()
        if let remaining = try? await engine.markNotificationsRead(notificationId: notif.id) {
            engineManager.unreadNotificationsCount = max(0, Int(remaining))
            engineManager.syncAppBadgeCount()
        }
    }

    private func markSystemRead(_ sys: SystemNotificationRecord) async {
        guard !sys.isRead, let engine = engineManager.engine else { return }
        engineManager.systemNotifications = engineManager.systemNotifications.map { item in
            item.id == sys.id ? UnifiedNotificationHelper.markSystemReadCopy(item, isRead: true) : item
        }
        engineManager.unreadSystemNotificationsCount = max(0, engineManager.unreadSystemNotificationsCount - 1)
        engineManager.syncAppBadgeCount()
        if let remaining = try? await engine.markSystemNotificationsRead(notificationIds: [sys.id]) {
            engineManager.unreadSystemNotificationsCount = max(0, Int(remaining))
            engineManager.syncAppBadgeCount()
        }
    }
}

// MARK: - Search Users & Conversations Sheet

private struct MessagesSearchSheetView: View {
    @Environment(\.dismiss) private var dismiss

    let friends: [FriendLocationInfo]
    @Binding var searchQuery: String
    let onSelectTarget: (ChatConversationTarget) -> Void

    @State private var localQuery: String = ""

    private var filteredFriends: [FriendLocationInfo] {
        let q = localQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !q.isEmpty else { return friends }
        return friends.filter {
            $0.displayName.lowercased().contains(q) ||
                $0.username.lowercased().contains(q)
        }
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 10) {
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass")
                        .foregroundColor(AppPalette.textSecondary)
                    TextField("Tìm bạn bè theo tên hoặc @username...", text: $localQuery)
                        .autocorrectionDisabled()
                        .textInputAutocapitalization(.never)
                    if !localQuery.isEmpty {
                        Button { localQuery = "" } label: {
                            Image(systemName: "xmark.circle.fill")
                                .foregroundColor(AppPalette.textSecondary)
                        }
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(AppPalette.surface)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(AppPalette.border, lineWidth: 0.6))
                .padding(.horizontal, 16)
                .padding(.top, 10)

                List(filteredFriends, id: \.userId) { friend in
                    let name = friend.displayName.isEmpty ? friend.username : friend.displayName
                    Button {
                        onSelectTarget(
                            ChatConversationTarget(
                                kind: .direct,
                                targetId: friend.userId,
                                title: name,
                                subtitle: "@\(friend.username)",
                                avatarUrl: friend.avatarUrl,
                                isOnline: friend.isOnline,
                                isVerified: friend.isVerifiedRealUser
                            )
                        )
                    } label: {
                        HStack(spacing: 12) {
                            AvatarCircleView(avatarUrl: friend.avatarUrl, displayName: name, size: 42)
                            VStack(alignment: .leading, spacing: 2) {
                                HStack(spacing: 4) {
                                    Text(name)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundColor(AppPalette.textPrimary)
                                    if friend.isVerifiedRealUser {
                                        VerifiedRealUserStarBadge(compact: true)
                                    }
                                }
                                Text("@\(friend.username)")
                                    .font(.caption)
                                    .foregroundColor(AppPalette.textSecondary)
                            }
                            Spacer()
                            Text("Nhắn tin")
                                .font(.caption.weight(.semibold))
                                .foregroundColor(.white)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(MeyinAccent.pink)
                                .clipShape(Capsule())
                        }
                    }
                    .listRowBackground(AppPalette.surface)
                }
                .scrollContentBackground(.hidden)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Tìm người nhắn tin")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
            .onAppear { localQuery = searchQuery }
            .onChange(of: localQuery) { next in searchQuery = next }
        }
        .presentationDetents([.medium, .large])
    }
}

// MARK: - Edit My Mood Sheet

private struct EditMyMoodSheetView: View {
    @Environment(\.dismiss) private var dismiss

    let currentMood: MoodRecord?
    let onSave: (String, String) -> Void

    @State private var selectedEmoji: String = "✨"
    @State private var statusText: String = ""

    private let presets = ["🥰", "✨", "☕", "😴", "💻", "🥺", "🔥", "🎧"]

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(presets, id: \.self) { emoji in
                            let isSelected = selectedEmoji == emoji
                            Button {
                                HapticFeedback.light()
                                selectedEmoji = emoji
                            } label: {
                                Text(emoji)
                                    .font(.title2)
                                    .frame(width: 46, height: 46)
                                    .background(isSelected ? AppPalette.primarySoft : AppPalette.surface)
                                    .clipShape(Circle())
                                    .overlay(
                                        Circle()
                                            .stroke(isSelected ? MeyinAccent.pink : AppPalette.border, lineWidth: isSelected ? 1.5 : 0.6)
                                    )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 4)
                }

                TextField("Ghi chú ngắn (tối đa 60 ký tự)", text: $statusText)
                    .padding(12)
                    .background(AppPalette.surface)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AppPalette.border, lineWidth: 0.6)
                    )
                    .onChange(of: statusText) { val in
                        if val.count > 60 { statusText = String(val.prefix(60)) }
                    }

                Spacer()
            }
            .padding(18)
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Trạng thái ghim của bạn")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Lưu") {
                        onSave(selectedEmoji, statusText)
                        dismiss()
                    }
                }
            }
            .onAppear {
                selectedEmoji = currentMood?.emoji.isEmpty == false ? (currentMood?.emoji ?? "✨") : "✨"
                statusText = currentMood?.statusText ?? ""
            }
        }
        .presentationDetents([.fraction(0.38), .medium])
    }
}
