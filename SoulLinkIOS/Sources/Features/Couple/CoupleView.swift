import Combine
import SwiftUI
import UIKit
#if canImport(WidgetKit)
import WidgetKit
#endif

// MARK: - Mood Presets

struct CoupleMoodPreset: Identifiable, Hashable {
    let emoji: String
    let label: String

    var id: String { "\(emoji)-\(label)" }

    static let defaults: [CoupleMoodPreset] = [
        CoupleMoodPreset(emoji: "🥰", label: "Nhớ người yêu"),
        CoupleMoodPreset(emoji: "😊", label: "Vui vẻ"),
        CoupleMoodPreset(emoji: "🤗", label: "Muốn ôm"),
        CoupleMoodPreset(emoji: "🍽️", label: "Đói bụng"),
        CoupleMoodPreset(emoji: "💼", label: "Đang bận"),
        CoupleMoodPreset(emoji: "😴", label: "Buồn ngủ"),
        CoupleMoodPreset(emoji: "🌧️", label: "Hơi buồn"),
        CoupleMoodPreset(emoji: "✨", label: "Hào hứng"),
    ]
}

// MARK: - CoupleViewModel (iOS 16.0 ObservableObject)

@MainActor
final class CoupleViewModel: ObservableObject {
    @Published var dashboard: CoupleDashboardRecord?
    @Published var widgetSnapshot: CoupleWidgetSnapshotRecord?
    @Published var pendingCelebration: MilestoneCelebrationRecord?
    @Published var friendsMoods: [FriendMoodStatusRecord] = []
    @Published var cachedAnniversaries: [AnniversaryRecord] = []
    @Published var cachedMemories: [JournalMemoryRecord] = []
    @Published var isLoading: Bool = false
    @Published var isUpdatingMood: Bool = false
    @Published var isSavingNickname: Bool = false
    @Published var isMutatingLifecycle: Bool = false
    @Published var errorMessage: String?
    @Published var feedbackMessage: String?
    @Published var feedbackIsError: Bool = false

    private var cancellables: Set<AnyCancellable> = []
    private var hasLoadedOnce: Bool = false

    func bindEvents(from engineManager: EngineManager) {
        guard cancellables.isEmpty else { return }
        engineManager.eventBridge.eventsPublisher
            .sink { [weak self] event in
                guard let self else { return }
                switch event {
                case .coupleDashboardUpdated(let updatedDashboard, let celebration):
                    self.dashboard = updatedDashboard
                    if let celebration {
                        self.pendingCelebration = celebration
                    }
                    if let engine = engineManager.engine {
                        let snap = engine.getCoupleWidgetSnapshot()
                        self.widgetSnapshot = snap
                        Self.persistSnapshotToAppGroup(snap)
                    }
                case .coupleLifecycleNotified(_, let message):
                    if let message, !message.isEmpty {
                        self.feedbackIsError = false
                        self.feedbackMessage = message
                    }
                    Task { [weak self] in
                        await self?.refreshDashboard(using: engineManager)
                    }
                default:
                    break
                }
            }
            .store(in: &cancellables)
    }

    func loadInitialIfNeeded(using engineManager: EngineManager) async {
        bindEvents(from: engineManager)
        if widgetSnapshot == nil, let engine = engineManager.engine {
            let snap = engine.getCoupleWidgetSnapshot()
            widgetSnapshot = snap
            Self.persistSnapshotToAppGroup(snap)
            friendsMoods = engine.getCachedFriendsMoods()
            cachedAnniversaries = engine.getCachedAnniversaries()
            cachedMemories = engine.getCachedJournalMemories()
        }
        guard !hasLoadedOnce else { return }
        await refreshDashboard(using: engineManager)
    }

    func refreshDashboard(using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isLoading else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            let state = try await engine.fetchCoupleDashboardState()
            self.dashboard = state.dashboard
            self.widgetSnapshot = state.widgetSnapshot
            Self.persistSnapshotToAppGroup(state.widgetSnapshot)
            self.pendingCelebration = state.pendingCelebration
            if let moods = try? await engine.fetchFriendsMoods() {
                self.friendsMoods = moods
            }
            self.cachedAnniversaries = engine.getCachedAnniversaries()
            self.cachedMemories = engine.getCachedJournalMemories()
            self.hasLoadedOnce = true
        } catch {
            self.errorMessage = EngineManager.formatCoreError(error)
        }
    }

    func dismissCelebration(using engineManager: EngineManager) {
        guard let cel = pendingCelebration else { return }
        pendingCelebration = nil
        if let engine = engineManager.engine {
            _ = try? engine.markMilestoneCelebrated(milestoneDays: cel.milestoneDays)
        }
        HapticFeedback.success()
    }

    func selectMood(_ preset: CoupleMoodPreset, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isUpdatingMood else { return }
        isUpdatingMood = true
        feedbackMessage = nil
        defer { isUpdatingMood = false }

        do {
            _ = try await engine.updateMyMood(emoji: preset.emoji, statusText: preset.label)
            HapticFeedback.success()
            feedbackIsError = false
            feedbackMessage = "Đã cập nhật tâm trạng: \(preset.emoji) \(preset.label)"
            await refreshDashboard(using: engineManager)
        } catch {
            HapticFeedback.error()
            feedbackIsError = true
            feedbackMessage = EngineManager.formatCoreError(error)
        }
    }

    func savePartnerNickname(_ nickname: String, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isSavingNickname else { return }
        isSavingNickname = true
        feedbackMessage = nil
        defer { isSavingNickname = false }

        do {
            let profile = engineManager.currentProfile
            let updated = try await engine.updateMyProfile(
                displayName: (profile?.displayName.isEmpty == false ? profile?.displayName : profile?.username),
                bio: profile?.bio,
                nicknameForPartner: nickname.trimmingCharacters(in: .whitespacesAndNewlines),
                profileTheme: profile?.profileTheme
            )
            engineManager.currentProfile = updated
            HapticFeedback.success()
            feedbackIsError = false
            feedbackMessage = "Đã lưu biệt danh dành cho người thương."
        } catch {
            HapticFeedback.error()
            feedbackIsError = true
            feedbackMessage = EngineManager.formatCoreError(error)
        }
    }

    func marryCouple(
        password: String?,
        pinVerified: Bool,
        requirePartnerConfirm: Bool,
        using engineManager: EngineManager
    ) async -> Bool {
        guard let engine = engineManager.engine, !isMutatingLifecycle else { return false }
        isMutatingLifecycle = true
        feedbackMessage = nil
        defer { isMutatingLifecycle = false }

        do {
            let updated = try await engine.marryCouple(
                password: password,
                pinVerified: pinVerified,
                requirePartnerConfirm: requirePartnerConfirm
            )
            self.dashboard = updated
            let snap = engine.getCoupleWidgetSnapshot()
            self.widgetSnapshot = snap
            Self.persistSnapshotToAppGroup(snap)
            HapticFeedback.success()
            feedbackIsError = false
            feedbackMessage = updated.statusMessage
                ?? "Chúc mừng hai bạn! Trạng thái kết hôn đã được ghi nhận."
            return true
        } catch {
            HapticFeedback.error()
            feedbackIsError = true
            feedbackMessage = EngineManager.formatCoreError(error)
            return false
        }
    }

    func requestBreakup(using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isMutatingLifecycle else { return }
        isMutatingLifecycle = true
        feedbackMessage = nil
        defer { isMutatingLifecycle = false }

        do {
            let updated = try await engine.requestCoupleBreakup()
            self.dashboard = updated
            let snap = engine.getCoupleWidgetSnapshot()
            self.widgetSnapshot = snap
            Self.persistSnapshotToAppGroup(snap)
            HapticFeedback.medium()
            feedbackIsError = false
            feedbackMessage = updated.statusMessage ?? "Đã chuyển sang trạng thái tạm dừng 30 ngày."
        } catch {
            HapticFeedback.error()
            feedbackIsError = true
            feedbackMessage = EngineManager.formatCoreError(error)
        }
    }

    func confirmPermanentBreakup(cancel: Bool, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isMutatingLifecycle else { return }
        isMutatingLifecycle = true
        feedbackMessage = nil
        defer { isMutatingLifecycle = false }

        do {
            let updated = try await engine.confirmPermanentBreakup(cancel: cancel)
            self.dashboard = updated
            let snap = engine.getCoupleWidgetSnapshot()
            self.widgetSnapshot = snap
            Self.persistSnapshotToAppGroup(snap)
            HapticFeedback.success()
            feedbackIsError = false
            feedbackMessage = updated.statusMessage
                ?? (cancel ? "Đã hủy lịch chấm dứt vĩnh viễn." : "Đã xác nhận lịch chấm dứt Couple.")
        } catch {
            HapticFeedback.error()
            feedbackIsError = true
            feedbackMessage = EngineManager.formatCoreError(error)
        }
    }

    func reuniteCouple(using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isMutatingLifecycle else { return }
        isMutatingLifecycle = true
        feedbackMessage = nil
        defer { isMutatingLifecycle = false }

        do {
            let updated = try await engine.reuniteCouple()
            self.dashboard = updated
            let snap = engine.getCoupleWidgetSnapshot()
            self.widgetSnapshot = snap
            Self.persistSnapshotToAppGroup(snap)
            HapticFeedback.success()
            feedbackIsError = false
            feedbackMessage = updated.statusMessage ?? "Chào mừng hai bạn quay lại bên nhau!"
        } catch {
            HapticFeedback.error()
            feedbackIsError = true
            feedbackMessage = EngineManager.formatCoreError(error)
        }
    }

    static func persistSnapshotToAppGroup(_ snapshot: CoupleWidgetSnapshotRecord?) {
        guard let snapshot else { return }
        let shared = SharedCoupleWidgetSnapshot(
            isPaired: snapshot.isPaired,
            coupleStatus: snapshot.coupleStatus,
            loveStartDate: snapshot.loveStartDate,
            loveDaysCount: snapshot.loveDaysCount,
            frozenDays: snapshot.frozenDays,
            myDisplayName: snapshot.myDisplayName,
            partnerName: snapshot.partnerName,
            myInitials: snapshot.myInitials,
            partnerInitials: snapshot.partnerInitials,
            displayHeadline: snapshot.displayHeadline,
            milestoneBadgeText: snapshot.milestoneBadgeText,
            milestoneEmoji: snapshot.milestoneEmoji,
            milestoneTitle: snapshot.milestoneTitle,
            milestoneDays: snapshot.milestoneDays,
            nextMilestoneDays: snapshot.nextMilestoneDays,
            daysToNextMilestone: snapshot.daysToNextMilestone,
            updatedAt: snapshot.updatedAt
        )
        CoupleWidgetSharedStore.save(shared)
#if canImport(WidgetKit)
        WidgetCenter.shared.reloadAllTimelines()
#endif
    }

    static func clearAppGroupSnapshot() {
        CoupleWidgetSharedStore.clear()
#if canImport(WidgetKit)
        WidgetCenter.shared.reloadAllTimelines()
#endif
    }
}

// MARK: - CoupleView

struct CoupleView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @StateObject private var vm = CoupleViewModel()

    let onOpenMessages: () -> Void
    let onOpenFriendsTab: () -> Void
    var initialPairingCode: String? = nil

    @State private var showPairingSheet: Bool = false
    @State private var showAlbumView: Bool = false
    @State private var activePartnerChatTarget: ChatConversationTarget?
    @State private var nicknameInput: String = ""
    @State private var didSeedNickname: Bool = false

    @State private var showMarrySheet: Bool = false
    @State private var showBreakupConfirmAlert: Bool = false
    @State private var showTerminateConfirmAlert: Bool = false

    private var currentUserId: String {
        engineManager.currentProfile?.id ?? ""
    }

    private var activePartnerChatBinding: Binding<Bool> {
        Binding(
            get: { activePartnerChatTarget != nil },
            set: { if !$0 { activePartnerChatTarget = nil } }
        )
    }

    var body: some View {
        let base = coupleScrollBody
        let withLifecycle = attachCoupleLifecycle(to: base)
        let withSheets = attachCoupleSheets(to: withLifecycle)
        return attachCoupleNavigationAndAlerts(to: withSheets)
    }

    private var coupleScrollBody: some View {
        ScrollView {
            VStack(spacing: 16) {
                coupleStatusBanners
                if vm.isLoading && vm.dashboard == nil && vm.widgetSnapshot == nil {
                    loadingStateCard
                } else {
                    coupleDashboardCards
                }
            }
            .padding(.horizontal, layoutMetrics.horizontalPadding)
            .padding(.top, 12)
            .padding(.bottom, 32)
            .frame(maxWidth: .infinity)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .navigationTitle("Couple")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Button {
                    Task { await vm.refreshDashboard(using: engineManager) }
                } label: {
                    if vm.isLoading {
                        MeyinLoadingView()
                    } else {
                        Image(systemName: "arrow.clockwise")
                    }
                }
                .disabled(vm.isLoading)
            }
        }
    }

    @ViewBuilder
    private var coupleStatusBanners: some View {
        if let errorMessage = vm.errorMessage, !errorMessage.isEmpty {
            errorBanner(errorMessage)
        }
        if let feedback = vm.feedbackMessage, !feedback.isEmpty {
            Text(verbatim: feedback)
                .font(.caption.weight(.medium))
                .foregroundColor(vm.feedbackIsError ? AppPalette.danger : AppPalette.success)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background(vm.feedbackIsError ? AppPalette.dangerSoft : AppPalette.successSoft)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        if let cel = vm.pendingCelebration {
            milestoneCelebrationCard(cel)
        }
    }

    @ViewBuilder
    private var coupleDashboardCards: some View {
        heroLoveCounterCard

        if let dash = vm.dashboard, dash.isPaired, dash.coupleStatus.uppercased() == "BREAKUP_PENDING" {
            breakupRecoveryCard(dash)
        }

        if let dash = vm.dashboard, dash.isPaired, !dash.milestones.isEmpty {
            milestonesCard(dash)
        }

        partnerNicknameCard
        widgetGuideCard
        memoriesPreviewCard
        moodSelectorCard
        if !vm.friendsMoods.isEmpty {
            friendsMoodsCard
        }
        anniversariesCard

        if let dash = vm.dashboard, dash.isPaired, dash.coupleStatus.uppercased() != "BREAKUP_PENDING" {
            lifecycleSettingsCard(dash)
        }
    }

    @MainActor
    private func attachCoupleLifecycle<Content: View>(to content: Content) -> some View {
        content
            .refreshable {
                await vm.refreshDashboard(using: engineManager)
            }
            .task {
                if !didSeedNickname {
                    nicknameInput = engineManager.currentProfile?.nicknameForPartner ?? ""
                    didSeedNickname = true
                }
                if let code = initialPairingCode, !code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    showPairingSheet = true
                }
                await vm.loadInitialIfNeeded(using: engineManager)
            }
    }

    @MainActor
    private func attachCoupleSheets<Content: View>(to content: Content) -> some View {
        content
            .sheet(isPresented: $showPairingSheet) {
                CouplePairingSheet(
                    initialInviteCode: vm.dashboard?.inviteCode,
                    prefilledPartnerCode: initialPairingCode,
                    onPairedOrSent: { msg in
                        vm.feedbackIsError = false
                        vm.feedbackMessage = msg
                        Task { await vm.refreshDashboard(using: engineManager) }
                    },
                    onNavigateToFriendsTab: {
                        showPairingSheet = false
                        onOpenFriendsTab()
                    }
                )
                .environmentObject(engineManager)
            }
            .sheet(isPresented: $showMarrySheet) {
                MarryCoupleSheet(
                    isBusy: vm.isMutatingLifecycle,
                    alreadyConfirmedByMe: vm.dashboard?.marriageConfirmedBy.contains(where: {
                        $0.caseInsensitiveCompare(currentUserId) == .orderedSame
                    }) ?? false,
                    onConfirm: { password, requirePartner in
                        let ok = await vm.marryCouple(
                            password: password,
                            pinVerified: false,
                            requirePartnerConfirm: requirePartner,
                            using: engineManager
                        )
                        if ok {
                            showMarrySheet = false
                        }
                    }
                )
            }
    }

    @MainActor
    private func attachCoupleNavigationAndAlerts<Content: View>(to content: Content) -> some View {
        content
            .navigationDestination(isPresented: $showAlbumView) {
                AlbumMemoriesView(
                    initialMemories: vm.dashboard?.memories ?? [],
                    partnerDisplayName: vm.dashboard?.partnerName
                )
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
                .toolbar(.visible, for: .navigationBar)
            }
            .navigationDestination(isPresented: activePartnerChatBinding) {
                if let target = activePartnerChatTarget {
                    ChatThreadView(target: target)
                        .environmentObject(engineManager)
                        .environmentObject(layoutMetrics)
                        .toolbar(.visible, for: .navigationBar)
                }
            }
            .alert("Chuyển sang trạng thái Chia tay?", isPresented: $showBreakupConfirmAlert) {
                Button("Giữ lại", role: .cancel) {}
                Button("Tạm dừng / Chia tay", role: .destructive) {
                    Task { await vm.requestBreakup(using: engineManager) }
                }
            } message: {
                Text("Cặp đôi sẽ tạm đóng băng trong 30 ngày. Bạn có thể chọn Quay lại với nhau bất kỳ lúc nào để khôi phục nguyên vẹn số ngày yêu và cột mốc.")
            }
            .alert("Chấm dứt Couple hoàn toàn?", isPresented: $showTerminateConfirmAlert) {
                Button("Hủy", role: .cancel) {}
                Button("Xác nhận chấm dứt", role: .destructive) {
                    Task { await vm.confirmPermanentBreakup(cancel: false, using: engineManager) }
                }
            } message: {
                Text("Dữ liệu ghép đôi sẽ được lên lịch xóa sau 3 ngày nếu không hủy bỏ.")
            }
    }

    // MARK: - Subviews

    private var loadingStateCard: some View {
        VStack(spacing: 12) {
            MeyinLoadingView()
            Text("Đang tải bảng điều khiển Couple...")
                .font(.footnote)
                .foregroundColor(AppPalette.textSecondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 44)
        .solidCard()
    }

    private func errorBanner(_ text: String) -> some View {
        HStack(spacing: 10) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundColor(AppPalette.danger)
            Text(text)
                .font(.caption)
                .foregroundColor(AppPalette.danger)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button("Thử lại") {
                Task { await vm.refreshDashboard(using: engineManager) }
            }
            .font(.caption.weight(.semibold))
            .foregroundColor(AppPalette.danger)
        }
        .padding(12)
        .background(AppPalette.dangerSoft)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func milestoneCelebrationCard(_ cel: MilestoneCelebrationRecord) -> some View {
        VStack(spacing: 10) {
            Text(cel.emoji)
                .font(.system(size: 44))

            Text(cel.headline)
                .font(.headline.bold())
                .foregroundColor(AppPalette.textPrimary)
                .multilineTextAlignment(.center)

            Text(cel.body)
                .font(.subheadline)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)

            Text("Cột mốc \(cel.milestoneDays) ngày · \(cel.title)")
                .font(.caption.weight(.semibold))
                .foregroundColor(AppPalette.primary)
                .padding(.horizontal, 12)
                .padding(.vertical, 5)
                .background(AppPalette.primarySoft)
                .clipShape(Capsule())

            Button("Chúc mừng! Đã nhận") {
                vm.dismissCelebration(using: engineManager)
            }
            .buttonStyle(SolidPrimaryButtonStyle())
            .padding(.top, 4)
        }
        .frame(maxWidth: .infinity)
        .padding(18)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .stroke(AppPalette.primary, lineWidth: 1.5)
        )
    }

    private var heroLoveCounterCard: some View {
        let isPaired = vm.dashboard?.isPaired ?? vm.widgetSnapshot?.isPaired ?? false
        let statusRaw = (vm.dashboard?.coupleStatus ?? vm.widgetSnapshot?.coupleStatus ?? "NONE").uppercased()
        let dashboardDays = vm.dashboard?.frozenDays ?? vm.dashboard?.loveDaysCount
        let widgetDays = vm.widgetSnapshot?.frozenDays ?? vm.widgetSnapshot?.loveDaysCount
        let effectiveDays = max(0, dashboardDays ?? widgetDays ?? 0)
        let myProfile = engineManager.currentProfile
        let myName = (myProfile?.displayName.isEmpty == false ? myProfile?.displayName : myProfile?.username) ?? "Bạn"
        let partnerName = vm.dashboard?.partnerName ?? vm.widgetSnapshot?.partnerName ?? "Người thương"

        return VStack(spacing: 16) {
            if isPaired {
                statusBadge(for: statusRaw)

                HStack(spacing: layoutMetrics.isCompact ? 10 : 18) {
                    VStack(spacing: 6) {
                        AvatarCircleView(
                            avatarUrl: myProfile?.avatarUrl,
                            displayName: myName,
                            size: layoutMetrics.isCompact ? 54 : 62
                        )
                        Text(myName)
                            .font(.caption.weight(.semibold))
                            .foregroundColor(AppPalette.textPrimary)
                            .lineLimit(1)
                    }
                    .frame(minWidth: 0, maxWidth: .infinity)

                    VStack(spacing: 4) {
                        ZStack {
                            Circle()
                                .fill(AppPalette.primarySoft)
                                .frame(
                                    width: layoutMetrics.isCompact ? 48 : 54,
                                    height: layoutMetrics.isCompact ? 48 : 54
                                )
                                .aspectRatio(1, contentMode: .fit)
                            Image(systemName: statusRaw == "MARRIED" ? "heart.circle.fill" : "heart.fill")
                                .font(.system(size: layoutMetrics.isCompact ? 22 : 26))
                                .foregroundColor(AppPalette.primary)
                        }
                        Text("\(effectiveDays)")
                            .font(layoutMetrics.isCompact ? .title2.weight(.heavy) : .largeTitle.weight(.heavy))
                            .foregroundColor(AppPalette.primary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                        Text("NGÀY YÊU")
                            .font(.caption2.weight(.bold))
                            .foregroundColor(AppPalette.textSecondary)
                            .lineLimit(1)
                    }
                    .fixedSize(horizontal: true, vertical: false)

                    VStack(spacing: 6) {
                        AvatarCircleView(
                            avatarUrl: vm.dashboard?.partnerAvatarUrl,
                            displayName: partnerName,
                            size: layoutMetrics.isCompact ? 54 : 62
                        )
                        HStack(spacing: 3) {
                            Text(partnerName)
                                .font(.caption.weight(.semibold))
                                .foregroundColor(AppPalette.textPrimary)
                                .lineLimit(1)
                            if vm.dashboard?.partnerIsVerified == true {
                                VerifiedRealUserStarBadge(compact: true)
                            }
                        }
                    }
                    .frame(minWidth: 0, maxWidth: .infinity)
                }

                if let nextTarget = vm.dashboard?.nextMilestoneDays, nextTarget > 0 {
                    let progress = min(1.0, max(0.0, Double(effectiveDays) / Double(nextTarget)))
                    let remaining = max(0, nextTarget - effectiveDays)
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Text("Cột mốc tiếp theo: \(nextTarget) ngày")
                                .font(.caption.weight(.semibold))
                                .foregroundColor(AppPalette.textPrimary)
                            Spacer()
                            Text("Còn \(remaining) ngày")
                                .font(.caption)
                                .foregroundColor(AppPalette.primary)
                        }
                        ProgressView(value: progress, total: 1.0)
                            .tint(AppPalette.primary)
                    }
                    .padding(12)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                HStack(spacing: 10) {
                    Button {
                        HapticFeedback.light()
                        openPartnerChat()
                    } label: {
                        Label("Nhắn tin", systemImage: "bubble.left.fill")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(.white)
                            .frame(maxWidth: .infinity)
                            .frame(height: 44)
                            .background(AppPalette.primary)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    Button {
                        HapticFeedback.light()
                        showAlbumView = true
                    } label: {
                        Label("Album ảnh", systemImage: "photo.on.rectangle.angled")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(AppPalette.primary)
                            .frame(maxWidth: .infinity)
                            .frame(height: 44)
                            .background(AppPalette.primarySoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                }
            } else {
                ZStack {
                    Circle()
                        .fill(AppPalette.primarySoft)
                        .frame(width: 72, height: 72)
                    Image(systemName: "heart.fill")
                        .font(.system(size: 32))
                        .foregroundColor(AppPalette.primary)
                }

                Text("Chưa ghép đôi Couple")
                    .font(.title3.bold())
                    .foregroundColor(AppPalette.textPrimary)

                Text(
                    vm.dashboard?.statusMessage
                        ?? "Kết nối với người thương bằng mã mời 6 ký tự, @username hoặc quét mã QR để bắt đầu đếm ngày yêu và mở khóa chuỗi cột mốc."
                )
                .font(.footnote)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)

                if let code = vm.dashboard?.inviteCode, !code.isEmpty {
                    HStack(spacing: 8) {
                        Text("Mã chờ ghép đôi:")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)
                        Text(code)
                            .font(.subheadline.monospaced().bold())
                            .foregroundColor(AppPalette.primary)
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(Capsule())
                }

                VStack(spacing: 10) {
                    Button {
                        HapticFeedback.light()
                        showPairingSheet = true
                    } label: {
                        Label("Ghép đôi ngay (Mã mời / QR)", systemImage: "qrcode.viewfinder")
                    }
                    .buttonStyle(SolidPrimaryButtonStyle())

                    Button {
                        HapticFeedback.light()
                        onOpenFriendsTab()
                    } label: {
                        Label("Tìm người thương trong Bạn bè", systemImage: "safari.fill")
                    }
                    .buttonStyle(SolidSecondaryButtonStyle())
                }
            }
        }
        .frame(maxWidth: .infinity)
        .solidCard(cornerRadius: 20, padding: 18)
    }

    private func statusBadge(for statusRaw: String) -> some View {
        let (label, color, soft): (String, Color, Color) = {
            switch statusRaw {
            case "MARRIED":
                return ("💍 Đã kết hôn", AppPalette.warning, AppPalette.warningSoft)
            case "BREAKUP_PENDING":
                return ("⏳ Tạm đóng băng 30 ngày", AppPalette.danger, AppPalette.dangerSoft)
            default:
                return ("💞 Đang bên nhau", AppPalette.primary, AppPalette.primarySoft)
            }
        }()

        return Text(label)
            .font(.caption.weight(.bold))
            .foregroundColor(color)
            .padding(.horizontal, 12)
            .padding(.vertical, 5)
            .background(soft)
            .clipShape(Capsule())
    }

    private func breakupRecoveryCard(_ dash: CoupleDashboardRecord) -> some View {
        let hasScheduledDelete = !(dash.scheduledDeleteAt ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return VStack(alignment: .leading, spacing: 12) {
            Label("Chế độ tạm dừng 30 ngày", systemImage: "heart.slash.fill")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.danger)

            Text(
                hasScheduledDelete
                    ? "Đã lên lịch chấm dứt vĩnh viễn. Bạn vẫn có thể hủy lịch hoặc chọn quay lại bên nhau trước hạn."
                    : "Số ngày yêu đang tạm đóng băng để hai bạn suy nghĩ. Cả hai có thể xác nhận quay lại để giữ nguyên toàn bộ kỷ niệm."
            )
            .font(.caption)
            .foregroundColor(AppPalette.textSecondary)

            Button {
                Task { await vm.reuniteCouple(using: engineManager) }
            } label: {
                Label("💞 Quay lại với nhau", systemImage: "arrow.uturn.backward.circle.fill")
            }
            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: vm.isMutatingLifecycle))
            .disabled(vm.isMutatingLifecycle)

            if hasScheduledDelete {
                Button {
                    Task { await vm.confirmPermanentBreakup(cancel: true, using: engineManager) }
                } label: {
                    Text("Hủy lịch chấm dứt vĩnh viễn")
                }
                .buttonStyle(SolidSecondaryButtonStyle())
                .disabled(vm.isMutatingLifecycle)
            } else {
                Button(role: .destructive) {
                    showTerminateConfirmAlert = true
                } label: {
                    Text("Chấm dứt hoàn toàn (xóa sau 3 ngày)")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.danger)
                        .frame(maxWidth: .infinity)
                        .frame(height: 44)
                        .background(AppPalette.dangerSoft)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .disabled(vm.isMutatingLifecycle)
            }
        }
        .solidCard()
    }

    private func milestonesCard(_ dash: CoupleDashboardRecord) -> some View {
        let unlockedCount = dash.milestones.filter { $0.unlocked }.count
        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("Chuỗi cột mốc tình yêu", systemImage: "trophy.fill")
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
                Text("\(unlockedCount)/\(dash.milestones.count)")
                    .font(.caption.weight(.bold))
                    .foregroundColor(AppPalette.primary)
            }

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(dash.milestones, id: \.milestoneDays) { m in
                        VStack(spacing: 6) {
                            Text(m.emoji)
                                .font(.title2)
                                .opacity(m.unlocked ? 1.0 : 0.35)
                            Text("\(m.milestoneDays) ngày")
                                .font(.caption.weight(.bold))
                                .foregroundColor(m.unlocked ? AppPalette.textPrimary : AppPalette.textSecondary)
                            Text(m.title)
                                .font(.caption2)
                                .foregroundColor(AppPalette.textSecondary)
                                .lineLimit(1)
                        }
                        .frame(width: 94)
                        .padding(.vertical, 10)
                        .padding(.horizontal, 6)
                        .background(m.unlocked ? AppPalette.primarySoft : AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: 14, style: .continuous)
                                .stroke(m.unlocked ? AppPalette.primary.opacity(0.6) : AppPalette.border.opacity(0.35), lineWidth: 1)
                        )
                    }
                }
            }
        }
        .solidCard()
    }

    private var partnerNicknameCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label("Biệt danh dành cho người thương", systemImage: "heart.text.square.fill")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            TextField("Ví dụ: Em yêu, Gấu nhỏ...", text: $nicknameInput)
                .font(.subheadline)
                .padding(12)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

            Button {
                Task { await vm.savePartnerNickname(nicknameInput, using: engineManager) }
            } label: {
                HStack(spacing: 8) {
                    if vm.isSavingNickname {
                        MeyinLoadingView(tint: .white)
                    }
                    Text(vm.isSavingNickname ? "Đang lưu..." : "Lưu biệt danh")
                }
            }
            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: vm.isSavingNickname))
            .disabled(vm.isSavingNickname)
        }
        .solidCard()
    }

    private var memoriesPreviewCard: some View {
        let memories = vm.dashboard?.memories ?? []
        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("Album kỷ niệm (\(memories.count))", systemImage: "photo.stack.fill")
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
                Button("Xem tất cả") {
                    HapticFeedback.light()
                    showAlbumView = true
                }
                .font(.caption.weight(.semibold))
                .foregroundColor(AppPalette.primary)
            }

            if memories.isEmpty {
                Text("Chưa có kỷ niệm nào được đồng bộ. Khi hai bạn lưu kỷ niệm mới, album sẽ hiển thị tại đây.")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(memories.prefix(8), id: \.id) { memory in
                            Button {
                                HapticFeedback.light()
                                showAlbumView = true
                            } label: {
                                VStack(alignment: .leading, spacing: 6) {
                                    if !memory.mediaId.isEmpty {
                                        ProtectedAsyncImage(urlOrPath: memory.mediaId, contentMode: .fill)
                                            .frame(width: 124, height: 100)
                                            .clipped()
                                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                    } else {
                                        ZStack {
                                            AppPalette.primarySoft
                                            Image(systemName: "heart.fill")
                                                .foregroundColor(AppPalette.primary)
                                        }
                                        .frame(width: 124, height: 100)
                                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                    }
                                    Text(memory.title.isEmpty ? "Kỷ niệm" : memory.title)
                                        .font(.caption.weight(.semibold))
                                        .foregroundColor(AppPalette.textPrimary)
                                        .lineLimit(1)
                                    Text(memory.memoryDate)
                                        .font(.caption2)
                                        .foregroundColor(AppPalette.textSecondary)
                                }
                                .frame(width: 124, alignment: .leading)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
        .solidCard()
    }

    private var moodSelectorCard: some View {
        let currentMood = vm.dashboard?.currentMood
        return VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 8) {
                Label("Trạng thái cảm xúc (Mood)", systemImage: "face.smiling.fill")
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
                Spacer(minLength: 4)
                if let currentMood, !currentMood.statusText.isEmpty {
                    Text("\(currentMood.emoji) \(currentMood.statusText)")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.primary)
                        .lineLimit(1)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 4)
                        .background(AppPalette.primarySoft)
                        .clipShape(Capsule())
                        .fixedSize(horizontal: true, vertical: false)
                }
            }

            LazyVGrid(columns: [GridItem(.adaptive(minimum: layoutMetrics.isCompact ? 115 : 135), spacing: 8)], spacing: 8) {
                ForEach(CoupleMoodPreset.defaults) { preset in
                    let isSelected = currentMood?.statusText == preset.label
                    Button {
                        HapticFeedback.light()
                        Task { await vm.selectMood(preset, using: engineManager) }
                    } label: {
                        Text("\(preset.emoji) \(preset.label)")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(isSelected ? .white : AppPalette.textPrimary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.82)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 9)
                            .padding(.horizontal, 8)
                            .background(isSelected ? AppPalette.primary : AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .disabled(vm.isUpdatingMood)
                }
            }
        }
        .solidCard()
    }

    private var widgetGuideCard: some View {
        HStack(spacing: 12) {
            ZStack {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(AppPalette.primarySoft)
                    .frame(width: 42, height: 42)
                Image(systemName: "rectangle.3.group.fill")
                    .foregroundColor(AppPalette.primary)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text("Widget Đếm ngày yêu trên Màn hình chính")
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
                Text("Nhấn giữ màn hình chính iPhone → bấm '+' → tìm 'Meyin Couple' để ghim bộ đếm ngày yêu.")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
        }
        .solidCard()
    }

    private var friendsMoodsCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label("Tâm trạng bạn bè", systemImage: "sparkles")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 12) {
                    ForEach(vm.friendsMoods, id: \.userId) { item in
                        VStack(spacing: 5) {
                            ZStack(alignment: .bottomTrailing) {
                                AvatarCircleView(
                                    avatarUrl: item.avatarUrl,
                                    displayName: item.displayName.isEmpty ? item.username : item.displayName,
                                    size: 48
                                )
                                Text(item.emoji.isEmpty ? "😊" : item.emoji)
                                    .font(.caption)
                                    .padding(3)
                                    .background(AppPalette.canvas)
                                    .clipShape(Circle())
                            }
                            Text(item.displayName.isEmpty ? item.username : item.displayName)
                                .font(.caption2.weight(.semibold))
                                .foregroundColor(AppPalette.textPrimary)
                                .lineLimit(1)
                            Text(item.statusText)
                                .font(.system(size: 10))
                                .foregroundColor(AppPalette.textSecondary)
                                .lineLimit(1)
                        }
                        .frame(width: 72)
                    }
                }
            }
        }
        .solidCard()
    }

    private var anniversariesCard: some View {
        let anniversaries = (vm.dashboard?.anniversaries.isEmpty == false)
            ? (vm.dashboard?.anniversaries ?? [])
            : vm.cachedAnniversaries
        return VStack(alignment: .leading, spacing: 12) {
            Label("Ngày kỷ niệm sắp tới", systemImage: "calendar")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            if anniversaries.isEmpty {
                Text("Chưa có ngày kỷ niệm nào được lưu trên máy chủ.")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            } else {
                ForEach(anniversaries, id: \.id) { anniv in
                    HStack(spacing: 12) {
                        Text(anniv.icon.isEmpty ? "📅" : anniv.icon)
                            .font(.title3)
                            .frame(width: 38, height: 38)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(Circle())

                        VStack(alignment: .leading, spacing: 2) {
                            Text(anniv.title)
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(AppPalette.textPrimary)
                            Text(anniv.eventDate)
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                        }

                        Spacer()

                        Text(anniv.daysRemaining == 0 ? "Hôm nay!" : "Còn \(anniv.daysRemaining) ngày")
                            .font(.caption.weight(.bold))
                            .foregroundColor(AppPalette.primary)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(AppPalette.primarySoft)
                            .clipShape(Capsule())
                    }
                    .padding(.vertical, 4)
                }
            }
        }
        .solidCard()
    }

    private func lifecycleSettingsCard(_ dash: CoupleDashboardRecord) -> some View {
        let isMarried = dash.coupleStatus.uppercased() == "MARRIED"
        return VStack(alignment: .leading, spacing: 12) {
            Label("Cột mốc quan hệ", systemImage: "sparkles")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            if !isMarried {
                Button {
                    HapticFeedback.light()
                    showMarrySheet = true
                } label: {
                    Label("💍 Chuyển sang chế độ Kết hôn", systemImage: "heart.circle.fill")
                }
                .buttonStyle(SolidSecondaryButtonStyle())
                .disabled(vm.isMutatingLifecycle)
            }

            Button(role: .destructive) {
                HapticFeedback.light()
                showBreakupConfirmAlert = true
            } label: {
                Label("Tạm dừng / Chia tay (30 ngày chờ)", systemImage: "heart.slash")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.danger)
                    .frame(maxWidth: .infinity)
                    .frame(height: 44)
                    .background(AppPalette.dangerSoft)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
            .disabled(vm.isMutatingLifecycle)
        }
        .solidCard()
    }

    private func openPartnerChat() {
        if let dash = vm.dashboard, let pid = dash.partnerId, !pid.isEmpty {
            let partnerTitle = (dash.partnerName?.isEmpty == false ? dash.partnerName : nil)
                ?? dash.partnerUsername
                ?? "Người thương"
            activePartnerChatTarget = ChatConversationTarget(
                kind: .direct,
                targetId: pid,
                title: partnerTitle,
                subtitle: dash.partnerUsername.map { "@\($0)" } ?? "Couple",
                avatarUrl: dash.partnerAvatarUrl,
                isOnline: true,
                isVerified: dash.partnerIsVerified
            )
        } else {
            onOpenMessages()
        }
    }
}

// MARK: - CouplePairingSheet

struct CouplePairingSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let initialInviteCode: String?
    var prefilledPartnerCode: String? = nil
    let onPairedOrSent: (String) -> Void
    let onNavigateToFriendsTab: () -> Void

    enum PairMode: Int, CaseIterable {
        case codeOrId = 0
        case qrScan = 1
    }

    @State private var mode: PairMode = .codeOrId
    @State private var myInviteCode: String = ""
    @State private var myQrMatrix: QrMatrixRecord?
    @State private var isLoadingCode: Bool = false
    @State private var partnerInput: String = ""
    @State private var isSubmitting: Bool = false
    @State private var statusMessage: String?
    @State private var isError: Bool = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    myInviteCodeCard

                    Picker("Chế độ ghép đôi", selection: $mode) {
                        Text("Nhập Mã / @username").tag(PairMode.codeOrId)
                        Text("Quét mã QR").tag(PairMode.qrScan)
                    }
                    .pickerStyle(.segmented)

                    if mode == .codeOrId {
                        partnerCodeInputCard
                    } else {
                        qrPairScannerCard
                    }

                    if let statusMessage, !statusMessage.isEmpty {
                        Text(verbatim: statusMessage)
                            .font(.caption.weight(.medium))
                            .foregroundColor(isError ? AppPalette.danger : AppPalette.success)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .background(isError ? AppPalette.dangerSoft : AppPalette.successSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    Button {
                        onNavigateToFriendsTab()
                    } label: {
                        Label("Tìm người thương trong Bạn bè", systemImage: "safari.fill")
                    }
                    .buttonStyle(SolidSecondaryButtonStyle())
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Ghép đôi E2EE")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                        .disabled(isSubmitting)
                }
            }
            .task {
                if let prefill = prefilledPartnerCode?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !prefill.isEmpty, partnerInput.isEmpty {
                    partnerInput = normalizeCoupleQr(prefill)
                }
                await loadOrCreateInviteCode()
            }
        }
    }

    private var partnerCodeInputCard: some View {
        let isEmptyInput = partnerInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return VStack(alignment: .leading, spacing: 10) {
            Text("Nhập mã mời 6 ký tự, @username hoặc ID người thương")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)

            TextField("Ví dụ: AB29XY hoặc @nguoithuong", text: $partnerInput)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .padding(12)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

            Button {
                Task { await submitPair(partnerInput) }
            } label: {
                HStack(spacing: 8) {
                    if isSubmitting {
                        MeyinLoadingView(tint: .white)
                    }
                    Text(isSubmitting ? "Đang kết nối..." : "Gửi lời mời / Ghép đôi ngay")
                }
            }
            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSubmitting || isEmptyInput))
            .disabled(isSubmitting || isEmptyInput)
        }
        .solidCard()
    }

    private var qrPairScannerCard: some View {
        VStack(spacing: 12) {
            CameraQrScannerView(
                isPaused: isSubmitting,
                onDetected: { raw in
                    let normalized = normalizeCoupleQr(raw)
                    partnerInput = normalized
                    Task { await submitPair(normalized) }
                },
                onError: { err in
                    isError = true
                    statusMessage = err
                }
            )
            .frame(height: 240)
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))

            Text("Đưa mã QR ghép đôi của người thương vào khung hình.")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
        }
        .solidCard()
    }

    private var myInviteCodeCard: some View {
        VStack(spacing: 12) {
            HStack {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Mã mời ghép đôi của bạn")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                    Text(
                        !myInviteCode.isEmpty
                            ? myInviteCode
                            : (isLoadingCode ? "Đang tạo mã..." : "@\(engineManager.currentProfile?.username ?? "")")
                    )
                    .font(.title3.monospaced().bold())
                    .foregroundColor(AppPalette.primary)
                }
                Spacer()
                Button {
                    let textToCopy = myInviteCode.isEmpty ? (engineManager.currentProfile?.username ?? "") : myInviteCode
                    if !textToCopy.isEmpty {
                        UIPasteboard.general.string = textToCopy
                        HapticFeedback.success()
                        isError = false
                        statusMessage = "Đã sao chép mã: \(textToCopy)"
                    }
                } label: {
                    Label("Sao chép", systemImage: "doc.on.doc")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.primary)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(AppPalette.primarySoft)
                        .clipShape(Capsule())
                }
            }

            if let myQrMatrix {
                QrMatrixView(matrix: myQrMatrix)
                    .frame(width: 150, height: 150)
                    .padding(10)
                    .background(Color.white)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
        }
        .frame(maxWidth: .infinity)
        .solidCard()
    }

    private func loadOrCreateInviteCode() async {
        if let initialInviteCode, !initialInviteCode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            myInviteCode = initialInviteCode.trimmingCharacters(in: .whitespacesAndNewlines)
            generateMyQr()
            return
        }
        guard let engine = engineManager.engine else { return }
        isLoadingCode = true
        defer { isLoadingCode = false }

        do {
            let code = try await engine.getOrCreateCoupleInviteCode()
            myInviteCode = code
            generateMyQr()
        } catch {
            isError = true
            statusMessage = EngineManager.formatCoreError(error)
        }
    }

    private func generateMyQr() {
        guard let engine = engineManager.engine, !myInviteCode.isEmpty else { return }
        myQrMatrix = try? engine.generateQrMatrix(text: "soullink://couple/\(myInviteCode)")
    }

    private func normalizeCoupleQr(_ raw: String) -> String {
        var trimmed = raw.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
        if let url = URL(string: trimmed),
           let scheme = url.scheme?.lowercased(),
           ["soullink", "doffzuck", "meyin", "http", "https"].contains(scheme) {
            if let queryItems = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems,
               let code = queryItems.first(where: { ["code", "invite", "invite_code"].contains($0.name.lowercased()) })?.value,
               !code.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines).isEmpty {
                return code.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
            }
            if let last = url.pathComponents.last(where: { $0 != "/" && !$0.isEmpty }) {
                return last.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
            }
            if let host = url.host, !host.isEmpty, host.lowercased() != "couple", host.lowercased() != "duanlqd.tech" {
                return host.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
            }
        }
        for prefix in ["soullink://couple/", "doffzuck://couple/", "meyin://couple/", "soullink:", "doffzuck:", "meyin:"] {
            if trimmed.lowercased().hasPrefix(prefix) {
                trimmed = String(trimmed.dropFirst(prefix.count))
            }
        }
        return trimmed.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
    }

    private func submitPair(_ rawValue: String) async {
        guard let engine = engineManager.engine, !isSubmitting else { return }
        let cleaned = rawValue.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return }

        isSubmitting = true
        statusMessage = nil
        defer { isSubmitting = false }

        do {
            let msg = try await engine.pairCoupleByCodeOrId(rawInput: cleaned)
            HapticFeedback.success()
            isError = false
            statusMessage = msg
            onPairedOrSent(msg)
            dismiss()
        } catch {
            HapticFeedback.error()
            isError = true
            statusMessage = EngineManager.formatCoreError(error)
        }
    }
}

// MARK: - MarryCoupleSheet

private struct MarryCoupleSheet: View {
    @Environment(\.dismiss) private var dismiss

    let isBusy: Bool
    let alreadyConfirmedByMe: Bool
    let onConfirm: (_ password: String?, _ requirePartnerConfirm: Bool) async -> Void

    @State private var passwordInput: String = ""
    @State private var requirePartnerConfirm: Bool = true

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("💍 Chuyển sang chế độ Kết hôn")
                            .font(.headline)
                            .foregroundColor(AppPalette.textPrimary)
                        Text(
                            alreadyConfirmedByMe
                                ? "Bạn đã xác nhận kết hôn trước đó. Hệ thống đang chờ người thương xác nhận để hoàn tất."
                                : "Khi hai bạn xác nhận kết hôn, số ngày yêu sẽ được lưu niệm trang trọng cùng toàn bộ album và cột mốc."
                        )
                        .font(.footnote)
                        .foregroundColor(AppPalette.textSecondary)
                    }
                    .solidCard()

                    VStack(alignment: .leading, spacing: 12) {
                        SecureField("Mật khẩu xác nhận (nếu máy chủ yêu cầu)", text: $passwordInput)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        Toggle("Yêu cầu người thương cùng xác nhận", isOn: $requirePartnerConfirm)
                            .font(.subheadline)
                            .tint(AppPalette.primary)
                    }
                    .solidCard()

                    Button {
                        Task {
                            let cleanPwd = passwordInput.trimmingCharacters(in: .whitespacesAndNewlines)
                            await onConfirm(cleanPwd.isEmpty ? nil : cleanPwd, requirePartnerConfirm)
                        }
                    } label: {
                        HStack(spacing: 8) {
                            if isBusy {
                                MeyinLoadingView(tint: .white)
                            }
                            Text(isBusy ? "Đang xác nhận..." : "Xác nhận Kết hôn")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isBusy))
                    .disabled(isBusy)
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Xác nhận Kết hôn")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                        .disabled(isBusy)
                }
            }
        }
    }
}
