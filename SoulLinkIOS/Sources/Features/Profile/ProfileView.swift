import PhotosUI
import SwiftUI
import UIKit

// MARK: - ProfileViewModel (iOS 16.0 ObservableObject)

@MainActor
final class ProfileViewModel: ObservableObject {
    @Published var isLoadingProfile: Bool = false
    @Published var isUploadingMedia: Bool = false
    @Published var isUpdatingPrivacy: Bool = false
    @Published var isUpdatingBiometric: Bool = false
    @Published var bannerText: String?
    @Published var bannerIsError: Bool = false

    func refreshMyProfile(using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isLoadingProfile else { return }
        isLoadingProfile = true
        defer { isLoadingProfile = false }

        do {
            let fresh = try await engine.fetchMyProfile()
            engineManager.currentProfile = fresh
            engineManager.syncCurrentAccountSlot(profile: fresh)
            await engineManager.fetchHandleMetadata()
            engineManager.refreshLocalCoreState()
        } catch {
            bannerIsError = true
            bannerText = EngineManager.formatCoreError(error)
        }
    }

    func uploadAvatar(data: Data, using engineManager: EngineManager) async -> Bool {
        guard let engine = engineManager.engine, !isUploadingMedia else { return false }
        isUploadingMedia = true
        bannerText = nil
        defer { isUploadingMedia = false }

        do {
            let compressed = await Task.detached(priority: .userInitiated) {
                LocalMediaProcessor.compressImageForUpload(data: data, maxDimension: 720)
            }.value ?? data
            _ = try await engine.uploadAvatarBytes(imageBytes: compressed)
            await refreshMyProfile(using: engineManager)
            HapticFeedback.success()
            bannerIsError = false
            bannerText = "Đã cập nhật ảnh đại diện mới."
            return true
        } catch {
            HapticFeedback.error()
            bannerIsError = true
            bannerText = EngineManager.formatCoreError(error)
            return false
        }
    }

    func uploadCover(data: Data, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isUploadingMedia else { return }
        isUploadingMedia = true
        bannerText = nil
        defer { isUploadingMedia = false }

        do {
            let compressed = await Task.detached(priority: .userInitiated) {
                LocalMediaProcessor.compressImageForUpload(data: data, maxDimension: 1280)
            }.value ?? data
            _ = try await engine.uploadCoverBytes(imageBytes: compressed)
            await refreshMyProfile(using: engineManager)
            HapticFeedback.success()
            bannerIsError = false
            bannerText = "Đã cập nhật ảnh bìa mới."
        } catch {
            HapticFeedback.error()
            bannerIsError = true
            bannerText = EngineManager.formatCoreError(error)
        }
    }

    func updatePrivacy(_ isPrivate: Bool, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isUpdatingPrivacy else { return }
        isUpdatingPrivacy = true
        bannerText = nil
        defer { isUpdatingPrivacy = false }

        do {
            let result = try await engine.updatePrivacy(isPrivate: isPrivate)
            await refreshMyProfile(using: engineManager)
            HapticFeedback.success()
            bannerIsError = false
            bannerText = result ? "Đã bật chế độ tài khoản riêng tư." : "Đã chuyển tài khoản sang chế độ công khai."
        } catch {
            HapticFeedback.error()
            bannerIsError = true
            bannerText = EngineManager.formatCoreError(error)
        }
    }

    func toggleBiometricQuickLogin(currentlyEnrolled: Bool, using engineManager: EngineManager) async {
        guard !isUpdatingBiometric else { return }
        isUpdatingBiometric = true
        bannerText = nil
        defer { isUpdatingBiometric = false }

        do {
            if currentlyEnrolled {
                try await engineManager.disableBiometricForCurrentUser()
                bannerIsError = false
                bannerText = "Đã tắt đăng nhập nhanh bằng sinh trắc học trên thiết bị này."
            } else {
                let ok = try await engineManager.enrollBiometricForCurrentUser()
                bannerIsError = !ok
                bannerText = ok
                    ? "Đã kích hoạt đăng nhập nhanh bằng sinh trắc học (Keychain ECDSA P-256)."
                    : "Máy chủ không xác nhận đăng ký khóa sinh trắc học."
            }
            HapticFeedback.success()
        } catch KeychainStoreError.biometricCancelled {
            // Dismissed by user
        } catch {
            HapticFeedback.error()
            bannerIsError = true
            bannerText = EngineManager.formatCoreError(error)
        }
    }
}

// MARK: - ProfileView

struct ProfileView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @StateObject private var vm = ProfileViewModel()

    let onOpenCloudStorage: () -> Void
    let onOpenPinSettings: () -> Void
    let onOpenCouple: () -> Void
    var onOpenSettings: () -> Void = {}
    @Binding var openCccdOnAppear: Bool

    @State private var showProfileMenuSheet: Bool = false
    @State private var showCccdSheet: Bool = false
    @State private var showRevokeCccdSheet: Bool = false
    @State private var showEditProfileSheet: Bool = false
    @State private var showChangeHandleSheet: Bool = false
    @State private var showAccountSwitcherSheet: Bool = false
    @State private var showChangePasswordSheet: Bool = false
    @State private var showMyQrSheet: Bool = false
    @State private var showPublicSelfProfile: Bool = false
    @State private var showSavedAndLiked: Bool = false
    @State private var showAppInfoSheet: Bool = false
    @State private var showLogoutConfirm: Bool = false
    @State private var showStoryArchiveSheet: Bool = false
    @State private var showE2eeKeysSheet: Bool = false
    @State private var showActiveDevicesSheet: Bool = false
    @State private var showProSellerSheet: Bool = false
    @State private var showBugReportSheet: Bool = false
    @State private var showDataQualitySheet: Bool = false
    @State private var showSensitiveLockAlert: Bool = false
    @State private var selectedProfilePost: FeedPostRecord?

    @State private var selectedContentTab: Int = 0
    @State private var myPosts: [FeedPostRecord] = []
    @State private var myMarketItems: [MarketItemModel] = []
    @State private var savedPosts: [FeedPostRecord] = []
    @State private var likedPosts: [FeedPostRecord] = []
    @State private var friendsCount: Int = 0
    @State private var proSellerTier: String = "personal"

    @State private var pickedAvatarItem: PhotosPickerItem?
    @State private var pendingAvatarCrop: PendingAvatarCrop?
    @State private var pickedCoverItem: PhotosPickerItem?
    @State private var activeChatTarget: ChatConversationTarget?

    private struct PendingAvatarCrop: Identifiable {
        let id = UUID()
        let image: UIImage
    }

    private var profile: UserProfileRecord? {
        engineManager.currentProfile
    }

    private var resolvedDisplayName: String {
        if let dn = profile?.displayName, !dn.isEmpty { return dn }
        if !resolvedPublicHandle.isEmpty { return resolvedPublicHandle }
        return "Người dùng Meyin"
    }

    private var resolvedPublicHandle: String {
        let h = engineManager.publicHandle.trimmingCharacters(in: .whitespacesAndNewlines)
        if !h.isEmpty { return h }
        return profile?.username.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    private var avatarPreviewSubtitle: String {
        "@\(resolvedPublicHandle)"
    }

    @ViewBuilder
    private func avatarCropSheet(payload: PendingAvatarCrop) -> some View {
        SquareImageCropSheet(
            title: "Cắt ảnh đại diện",
            sourceImage: payload.image,
            isCircularMask: true,
            previewSubtitle: avatarPreviewSubtitle,
            outputSize: 720,
            isSaving: vm.isUploadingMedia,
            onCancel: {
                if !vm.isUploadingMedia {
                    pendingAvatarCrop = nil
                }
            },
            onConfirm: { jpegData, _ in
                confirmAvatarCrop(jpegData: jpegData)
            }
        )
    }

    @MainActor
    private func handlePickedAvatar(_ uiImage: UIImage) {
        let crop: PendingAvatarCrop = PendingAvatarCrop(image: uiImage)
        self.pendingAvatarCrop = crop
    }

    private func loadSelectedAvatar(_ item: PhotosPickerItem?) {
        guard let item else { return }
        Task { @MainActor in
            if let data = try? await item.loadTransferable(type: Data.self),
               let uiImage = UIImage(data: data) {
                handlePickedAvatar(uiImage)
            }
            pickedAvatarItem = nil
        }
    }

    private func loadSelectedCover(_ item: PhotosPickerItem?) {
        guard let item else { return }
        Task { @MainActor in
            if let data = try? await item.loadTransferable(type: Data.self) {
                await vm.uploadCover(data: data, using: engineManager)
            }
            pickedCoverItem = nil
        }
    }

    private func confirmAvatarCrop(jpegData: Data) {
        Task {
            let ok = await vm.uploadAvatar(data: jpegData, using: engineManager)
            if ok {
                pendingAvatarCrop = nil
            }
        }
    }

    @ViewBuilder
    private var myQrInviteSheetContent: some View {
        let handle: String = resolvedPublicHandle
        let userId: String = profile?.id ?? ""
        let payload: String = handle.isEmpty ? ("soullink://user/" + userId) : ("soullink://user/" + handle)
        let subtitleText: String = resolvedDisplayName + " (@" + handle + ")"
        MyQrInviteSheet(
            title: "Mã QR cá nhân",
            payloadText: payload,
            subtitle: subtitleText
        )
        .environmentObject(engineManager)
    }

    var body: some View {
        let base = profileMainScrollView
        let withLifecycle = attachProfileLifecycle(to: base)
        let withMediaPickers = attachProfileMediaPickers(to: withLifecycle)
        let withAccountSheets = attachProfileAccountSheets(to: withMediaPickers)
        let withSecuritySheets = attachProfileSecuritySheets(to: withAccountSheets)
        let withMoreSheets = attachProfileMoreSheets(to: withSecuritySheets)
        let withNavigation = attachProfileNavigation(to: withMoreSheets)
        return attachProfileAlertsAndComments(to: withNavigation)
    }

    @MainActor
    private var profileMainScrollView: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                profileCoverAndAvatarHeader
                profileStatsAndEditSection
                profileFiveIconTabBar
                profileSelectedTabContent
            }
            .padding(.bottom, layoutMetrics.bottomTabBarClearance + 20)
            .frame(maxWidth: .infinity)
        }
        .ignoresSafeArea(edges: .top)
        .background(AppPalette.canvas.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
    }

    @MainActor
    private func attachProfileLifecycle<Content: View>(to content: Content) -> some View {
        content
            .refreshable {
                await handleProfileRefresh()
            }
            .task {
                await handleProfileInitialTask()
            }
            .onChange(of: openCccdOnAppear) { shouldOpen in
                handleOpenCccdOnAppearChange(shouldOpen)
            }
    }

    @MainActor
    private func attachProfileMediaPickers<Content: View>(to content: Content) -> some View {
        content
            .sheet(isPresented: $showProfileMenuSheet) {
                profileMenuBottomSheet
            }
            .onChange(of: pickedAvatarItem) { newItem in
                loadSelectedAvatar(newItem)
            }
            .sheet(item: $pendingAvatarCrop) { payload in
                avatarCropSheet(payload: payload)
            }
            .onChange(of: pickedCoverItem) { newItem in
                loadSelectedCover(newItem)
            }
    }

    @MainActor
    private func attachProfileAccountSheets<Content: View>(to content: Content) -> some View {
        content
            .sheet(isPresented: $showCccdSheet) {
                cccdVerificationSheetContent
            }
            .sheet(isPresented: $showRevokeCccdSheet) {
                revokeCccdSheetContent
            }
            .sheet(isPresented: $showEditProfileSheet) {
                editProfileSheetContent
            }
            .sheet(isPresented: $showChangeHandleSheet) {
                changeHandleSheetContent
            }
            .sheet(isPresented: $showAccountSwitcherSheet) {
                accountSwitcherSheetContent
            }
    }

    @MainActor
    private func attachProfileSecuritySheets<Content: View>(to content: Content) -> some View {
        content
            .sheet(isPresented: $showChangePasswordSheet) {
                changePasswordSheetContent
            }
            .sheet(isPresented: $showMyQrSheet) {
                myQrInviteSheetContent
            }
            .sheet(isPresented: $showE2eeKeysSheet) {
                e2eeKeysSheetContent
            }
            .sheet(isPresented: $showActiveDevicesSheet) {
                activeDevicesSheetContent
            }
    }

    @MainActor
    private func attachProfileMoreSheets<Content: View>(to content: Content) -> some View {
        content
            .sheet(isPresented: $showAppInfoSheet) {
                appInfoSheetContent
            }
            .sheet(isPresented: $showStoryArchiveSheet) {
                storyArchiveSheetContent
            }
            .sheet(isPresented: $showProSellerSheet) {
                proSellerSheetContent
            }
            .sheet(isPresented: $showBugReportSheet) {
                bugReportSheetContent
            }
            .sheet(isPresented: $showDataQualitySheet) {
                dataQualitySheetContent
            }
    }

    @MainActor
    private func attachProfileNavigation<Content: View>(to content: Content) -> some View {
        content
            .navigationDestination(isPresented: $showPublicSelfProfile) {
                publicSelfProfileDestination
            }
            .navigationDestination(isPresented: $showSavedAndLiked) {
                savedAndLikedDestination
            }
            .navigationDestination(isPresented: activeChatPresentedBinding) {
                activeChatDestination
            }
    }

    @MainActor
    private func attachProfileAlertsAndComments<Content: View>(to content: Content) -> some View {
        content
            .alert("Đăng xuất khỏi Meyin?", isPresented: $showLogoutConfirm) {
                logoutConfirmAlertActions
            } message: {
                logoutConfirmAlertMessage
            }
            .alert("Bảo vệ thiết bị mới", isPresented: $showSensitiveLockAlert) {
                Button("Đã hiểu", role: .cancel) {}
            } message: {
                Text(verbatim: sensitiveChangeLockText)
            }
            .sheet(item: selectedProfilePostBinding) { box in
                profilePostCommentsSheet(for: box)
            }
    }

    // MARK: - Profile Lifecycle & Callback Handlers

    @MainActor
    private func handleProfileRefresh() async {
        await vm.refreshMyProfile(using: engineManager)
        await loadExtendedProfileData()
    }

    @MainActor
    private func handleProfileInitialTask() async {
        if engineManager.currentProfile == nil {
            await vm.refreshMyProfile(using: engineManager)
        } else {
            await engineManager.fetchHandleMetadata()
        }
        await loadExtendedProfileData()
        if openCccdOnAppear {
            openCccdOnAppear = false
            onOpenSettings()
        }
    }

    @MainActor
    private func handleOpenCccdOnAppearChange(_ shouldOpen: Bool) {
        if shouldOpen {
            openCccdOnAppear = false
            onOpenSettings()
        }
    }

    private static func copyProfile(
        _ current: UserProfileRecord,
        isVerifiedRealUser: Bool
    ) -> UserProfileRecord {
        UserProfileRecord(
            id: current.id,
            username: current.username,
            displayName: current.displayName,
            avatarUrl: current.avatarUrl,
            coverUrl: current.coverUrl,
            bio: current.bio,
            moodStatus: current.moodStatus,
            nicknameForPartner: current.nicknameForPartner,
            birthday: current.birthday,
            gender: current.gender,
            profileTheme: current.profileTheme,
            isOnline: current.isOnline,
            isVerifiedRealUser: isVerifiedRealUser,
            isPrivate: current.isPrivate,
            phoneNumber: current.phoneNumber,
            email: current.email,
            lastSeenAt: current.lastSeenAt,
            createdAt: current.createdAt
        )
    }

    @MainActor
    private func applyOptimisticCccdStatus(isVerified: Bool, message: String) {
        vm.bannerIsError = false
        vm.bannerText = message
        if let current = engineManager.currentProfile {
            let optimistic = Self.copyProfile(current, isVerifiedRealUser: isVerified)
            engineManager.currentProfile = optimistic
            engineManager.syncCurrentAccountSlot(profile: optimistic)
        }
        Task { await vm.refreshMyProfile(using: engineManager) }
    }

    @MainActor
    private func handleProfileUpdated(_ updated: UserProfileRecord) {
        engineManager.currentProfile = updated
        engineManager.syncCurrentAccountSlot(profile: updated)
        vm.bannerIsError = false
        vm.bannerText = "Đã lưu thay đổi hồ sơ."
    }

    @MainActor
    private func handlePublicHandleUpdated(_ newHandle: String) {
        vm.bannerIsError = false
        vm.bannerText = "Đã cập nhật @handle công khai thành @" + newHandle + "."
    }

    @MainActor
    private func handleAccountSwitcherNotice(message: String, isError: Bool) {
        vm.bannerIsError = isError
        vm.bannerText = message
    }

    @MainActor
    private func handlePasswordChanged() {
        vm.bannerIsError = false
        vm.bannerText = "Đã đổi mật khẩu tài khoản thành công."
    }

    @MainActor
    private func handleProSellerSubmitted(_ nextTier: String) {
        proSellerTier = nextTier
        vm.bannerIsError = false
        vm.bannerText = "Đã gửi hồ sơ đăng ký Bán chuyên Meyin!"
    }

    @MainActor
    private func handleStoryArchiveChanged() {
        Task { await loadExtendedProfileData() }
    }

    private var activeChatPresentedBinding: Binding<Bool> {
        Binding(
            get: { activeChatTarget != nil },
            set: { isPresented in
                if !isPresented {
                    activeChatTarget = nil
                }
            }
        )
    }

    // MARK: - Profile Sheet & Destination Builders

    @MainActor
    @ViewBuilder
    private var cccdVerificationSheetContent: some View {
        CccdVerificationSheet { msg in
            applyOptimisticCccdStatus(isVerified: true, message: msg)
        }
        .environmentObject(engineManager)
    }

    @MainActor
    @ViewBuilder
    private var revokeCccdSheetContent: some View {
        RevokeCccdSheet { msg in
            applyOptimisticCccdStatus(isVerified: false, message: msg)
        }
        .environmentObject(engineManager)
    }

    @MainActor
    @ViewBuilder
    private var appInfoSheetContent: some View {
        AppInfoSheetView()
            .environmentObject(engineManager)
    }

    @MainActor
    @ViewBuilder
    private var editProfileSheetContent: some View {
        EditProfileSheet(initialProfile: profile) { updated in
            handleProfileUpdated(updated)
        }
        .environmentObject(engineManager)
    }

    @MainActor
    @ViewBuilder
    private var changeHandleSheetContent: some View {
        ChangeHandleSheet(currentHandle: resolvedPublicHandle) { newHandle in
            handlePublicHandleUpdated(newHandle)
        }
        .environmentObject(engineManager)
    }

    @MainActor
    @ViewBuilder
    private var accountSwitcherSheetContent: some View {
        AccountSwitcherSheet { msg, isErr in
            handleAccountSwitcherNotice(message: msg, isError: isErr)
        }
        .environmentObject(engineManager)
    }

    @MainActor
    @ViewBuilder
    private var changePasswordSheetContent: some View {
        ChangePasswordSheet {
            handlePasswordChanged()
        }
        .environmentObject(engineManager)
    }

    @MainActor
    @ViewBuilder
    private var storyArchiveSheetContent: some View {
        StoryArchiveSheetView {
            handleStoryArchiveChanged()
        }
        .environmentObject(engineManager)
        .environmentObject(layoutMetrics)
    }

    @MainActor
    @ViewBuilder
    private var e2eeKeysSheetContent: some View {
        E2eeKeyManagementSheet()
            .environmentObject(engineManager)
    }

    @MainActor
    @ViewBuilder
    private var activeDevicesSheetContent: some View {
        ActiveSessionsSheetView()
            .environmentObject(engineManager)
            .environmentObject(layoutMetrics)
    }

    @MainActor
    @ViewBuilder
    private var proSellerSheetContent: some View {
        ProSellerApplySheetView(currentTier: proSellerTier) { nextTier in
            handleProSellerSubmitted(nextTier)
        }
        .environmentObject(engineManager)
    }

    @MainActor
    @ViewBuilder
    private var bugReportSheetContent: some View {
        BugReportSheetView()
            .environmentObject(engineManager)
    }

    @MainActor
    @ViewBuilder
    private var dataQualitySheetContent: some View {
        DataQualitySettingsSheetView()
            .environmentObject(engineManager)
    }

    @MainActor
    @ViewBuilder
    private var publicSelfProfileDestination: some View {
        if let uid = profile?.id, !uid.isEmpty {
            PublicUserProfileView(
                userId: uid,
                onOpenDirectChat: { target in
                    showPublicSelfProfile = false
                    activeChatTarget = target
                }
            )
            .environmentObject(engineManager)
            .environmentObject(layoutMetrics)
            .toolbar(.visible, for: .navigationBar)
            .toolbar(.hidden, for: .tabBar)
        }
    }

    @MainActor
    @ViewBuilder
    private var savedAndLikedDestination: some View {
        SavedAndLikedView()
            .environmentObject(engineManager)
            .toolbar(.visible, for: .navigationBar)
            .toolbar(.hidden, for: .tabBar)
    }

    @MainActor
    @ViewBuilder
    private var activeChatDestination: some View {
        if let target = activeChatTarget {
            ChatThreadView(target: target)
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
                .toolbar(.visible, for: .navigationBar)
                .toolbar(.hidden, for: .tabBar)
        }
    }

    private var logoutConfirmAlertMessage: some View {
        Text("Chọn lưu tài khoản để đăng nhập nhanh 1 chạm lần sau, hoặc đăng xuất hẳn khỏi thiết bị này.")
    }

    @MainActor
    @ViewBuilder
    private func profilePostCommentsSheet(for box: IdentifiablePostBox) -> some View {
        let postId = box.record.id
        let nextCount = Int(box.record.commentsCount) + 1
        CommentsSheetView(
            post: box.record,
            onCommentAdded: {
                updateProfilePostCommentCount(postId: postId, newCount: nextCount)
            },
            onCommentsCountSynced: { (syncedCount: Int64) in
                updateProfilePostCommentCount(postId: postId, newCount: Int(syncedCount))
            }
        )
        .environmentObject(engineManager)
    }

    @ViewBuilder
    private var logoutConfirmAlertActions: some View {
        Button("Lưu tài khoản & Đăng xuất") {
            HapticFeedback.medium()
            ImageMemoryCache.shared.clearAll()
            engineManager.logout(notice: nil)
        }
        Button("Đăng xuất hẳn (Không lưu)", role: .destructive) {
            performLogoutRemovingSavedAccount()
        }
        Button("Hủy", role: .cancel) {}
    }

    private func performLogoutRemovingSavedAccount() {
        HapticFeedback.medium()
        if let current = profile {
            let slot = SavedAccountSlot(
                userId: current.id,
                username: resolvedPublicHandle,
                displayName: resolvedDisplayName,
                avatarUrl: current.avatarUrl,
                accessToken: "",
                refreshToken: "",
                updatedAtMs: 0
            )
            engineManager.removeSavedQuickAccount(slot)
        }
        ImageMemoryCache.shared.clearAll()
        engineManager.logout(notice: nil)
    }

    private var sensitiveChangeLockText: String {
        sensitiveChangeLockMessage ?? "Tài khoản đang tạm khóa thao tác nhạy cảm trên thiết bị mới."
    }

    @ViewBuilder
    private var profileBannerSection: some View {
        if let banner = vm.bannerText, !banner.isEmpty {
            Text(verbatim: banner)
                .font(.caption.weight(.medium))
                .foregroundColor(vm.bannerIsError ? AppPalette.danger : AppPalette.success)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background(vm.bannerIsError ? AppPalette.dangerSoft : AppPalette.successSoft)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
    }

    @ViewBuilder
    private var sensitiveChangeLockBannerSection: some View {
        if let lockBanner = sensitiveChangeLockMessage {
            HStack(alignment: .top, spacing: 8) {
                Image(systemName: "shield.slash.fill")
                    .foregroundColor(AppPalette.danger)
                Text(verbatim: lockBanner)
                    .font(.caption)
                    .foregroundColor(AppPalette.danger)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(12)
            .background(AppPalette.dangerSoft)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
    }

    private struct IdentifiablePostBox: Identifiable {
        let record: FeedPostRecord
        var id: String { record.id }
    }

    private var selectedProfilePostBinding: Binding<IdentifiablePostBox?> {
        Binding(
            get: { selectedProfilePost.map { IdentifiablePostBox(record: $0) } },
            set: { selectedProfilePost = $0?.record }
        )
    }

    private func updateProfilePostCommentCount(postId: String, newCount: Int) {
        let clamped = max(0, newCount)
        let clampedCount = Int64(clamped)
        myPosts = myPosts.map { $0.id == postId ? $0.updating(commentsCount: clampedCount) : $0 }
        savedPosts = savedPosts.map { $0.id == postId ? $0.updating(commentsCount: clampedCount) : $0 }
        likedPosts = likedPosts.map { $0.id == postId ? $0.updating(commentsCount: clampedCount) : $0 }
    }

    // MARK: - Profile Cover, Avatar, Stats, 5-Tab Bar & Carousels (Screenshots 5 & 6)

    @MainActor
    private var profileCoverAndAvatarHeader: some View {
        let coverHeight: CGFloat = 212
        let avatarSize: CGFloat = 84
        return VStack(alignment: .leading, spacing: 0) {
            profileCoverBanner(height: coverHeight)
            profileAvatarAndIdentityRow(avatarSize: avatarSize)
        }
    }

    @MainActor
    private func profileCoverBanner(height coverHeight: CGFloat) -> some View {
        ZStack(alignment: .topTrailing) {
            profileCoverImageLayer(height: coverHeight)
            profileCoverTopScrim
            profileCoverTopActions
            profileCoverPickerOverlay(height: coverHeight)
        }
        .frame(height: coverHeight)
        .clipShape(ProfileBottomRoundedShape(radius: 18))
    }

    private func profileCoverImageLayer(height coverHeight: CGFloat) -> some View {
        GeometryReader { geo in
            let cover = profile?.coverUrl?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !cover.isEmpty {
                ProtectedAsyncImage(urlOrPath: cover, contentMode: .fill)
                    .frame(width: geo.size.width, height: geo.size.height)
                    .clipped()
            } else {
                LinearGradient(
                    colors: [
                        MeyinAccent.violet.opacity(0.32),
                        MeyinAccent.pink.opacity(0.24),
                        AppPalette.surfaceElevated,
                    ],
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )
            }
        }
        .frame(height: coverHeight)
        .clipped()
    }

    private var profileCoverTopScrim: some View {
        LinearGradient(
            colors: [Color.black.opacity(0.34), .clear],
            startPoint: .top,
            endPoint: .bottom
        )
        .frame(height: 92)
        .allowsHitTesting(false)
    }

    private var profileCoverTopActions: some View {
        HStack(spacing: 8) {
            Button {
                HapticFeedback.light()
                showStoryArchiveSheet = true
            } label: {
                Image(systemName: "clock.arrow.circlepath")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 40, height: 40)
                    .background(AppPalette.surface.opacity(0.92))
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Lịch sử hoạt động & Story")

            Button {
                HapticFeedback.light()
                showProfileMenuSheet = true
            } label: {
                Image(systemName: "line.3.horizontal")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 40, height: 40)
                    .background(AppPalette.surface.opacity(0.92))
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Mở Menu & Tiện ích")
        }
        .padding(.top, layoutMetrics.safeAreaTopInset + 8)
        .padding(.trailing, 14)
    }

    @MainActor
    private func profileCoverPickerOverlay(height coverHeight: CGFloat) -> some View {
        let isUploading = vm.isUploadingMedia
        let coverButtonTitle = isUploading ? "Đang tải..." : "Đổi ảnh bìa"
        return VStack {
            Spacer()
            HStack {
                Spacer()
                PhotosPicker(selection: $pickedCoverItem, matching: .images) {
                    HStack(spacing: 5) {
                        Image(systemName: "camera.fill")
                            .font(.system(size: 11, weight: .semibold))
                        Text(verbatim: coverButtonTitle)
                            .font(.caption2.weight(.semibold))
                    }
                    .foregroundColor(.white)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 7)
                    .background(Color.black.opacity(0.68))
                    .clipShape(Capsule())
                    .overlay(Capsule().stroke(Color.white.opacity(0.24), lineWidth: 0.8))
                }
                .disabled(isUploading)
            }
            .padding(.trailing, 14)
            .padding(.bottom, 12)
        }
        .frame(height: coverHeight)
    }

    private var profileHeaderSubtitleText: String {
        let subtitleParts = [
            resolvedPublicHandle.isEmpty ? "" : "@\(resolvedPublicHandle)",
            profile?.moodStatus.trimmingCharacters(in: .whitespacesAndNewlines) ?? "",
        ].filter { !$0.isEmpty }
        return subtitleParts.joined(separator: " • ")
    }

    @MainActor
    private func profileAvatarAndIdentityRow(avatarSize: CGFloat) -> some View {
        let subtitleText = profileHeaderSubtitleText
        return HStack(alignment: .top, spacing: 14) {
            profileAvatarPickerBadge(avatarSize: avatarSize)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(verbatim: resolvedDisplayName)
                        .font(.title3.bold())
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)
                    if profile?.isVerifiedRealUser == true {
                        VerifiedRealUserStarBadge(compact: true)
                    }
                }
                if !subtitleText.isEmpty {
                    Text(verbatim: subtitleText)
                        .font(.caption.weight(.medium))
                        .foregroundColor(AppPalette.primary)
                        .lineLimit(1)
                }
            }
            .padding(.top, 10)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 16)
    }

    @MainActor
    private func profileAvatarPickerBadge(avatarSize: CGFloat) -> some View {
        let isUploading = vm.isUploadingMedia
        return ZStack(alignment: .bottomTrailing) {
            AvatarCircleView(
                avatarUrl: profile?.avatarUrl,
                displayName: resolvedDisplayName,
                size: avatarSize
            )
            .overlay(Circle().stroke(AppPalette.canvas, lineWidth: 3))

            PhotosPicker(selection: $pickedAvatarItem, matching: .images) {
                Image(systemName: "camera.fill")
                    .font(.system(size: 11, weight: .bold))
                    .foregroundColor(.white)
                    .frame(width: 26, height: 26)
                    .background(MeyinAccent.pink)
                    .clipShape(Circle())
                    .overlay(Circle().stroke(AppPalette.canvas, lineWidth: 2))
            }
            .disabled(isUploading)
        }
        .offset(y: -(avatarSize / 2))
        .padding(.bottom, -(avatarSize / 2))
    }

    private var profileStatsAndEditSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let banner = vm.bannerText, !banner.isEmpty {
                profileBannerSection
            }

            if let bio = profile?.bio.trimmingCharacters(in: .whitespacesAndNewlines), !bio.isEmpty {
                Text(verbatim: bio)
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textPrimary)
            }

            HStack(spacing: 18) {
                inlineStatLabel(value: myPosts.count, label: "Bài đăng")
                inlineStatLabel(value: friendsCount, label: "Bạn bè")
                inlineStatLabel(value: likedPosts.count, label: "Đã thích")
            }

            Button {
                HapticFeedback.light()
                showEditProfileSheet = true
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "pencil")
                        .font(.caption.weight(.bold))
                    Text("Chỉnh sửa hồ sơ")
                        .font(.subheadline.weight(.semibold))
                }
                .foregroundColor(AppPalette.textPrimary)
                .frame(maxWidth: .infinity)
                .frame(height: 40)
                .background(AppPalette.surface)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(AppPalette.border, lineWidth: 0.9))
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 16)
        .padding(.top, 12)
        .padding(.bottom, 10)
    }

    private func inlineStatLabel(value: Int, label: String) -> some View {
        HStack(spacing: 4) {
            Text("\(value)")
                .font(.subheadline.bold())
                .foregroundColor(AppPalette.textPrimary)
            Text(label)
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
        }
    }

    private var profileFiveIconTabBar: some View {
        let icons: [(Int, String, String)] = [
            (0, "square.grid.2x2", "Bài đăng / Video"),
            (1, "bag", "Cửa hàng / Bán chuyên"),
            (2, "lock", "Bài riêng tư"),
            (3, "bookmark", "Đã lưu"),
            (4, "heart", "Đã thích"),
        ]
        return VStack(spacing: 0) {
            HStack(spacing: 0) {
                ForEach(icons, id: \.0) { idx, icon, label in
                    let isSelected = selectedContentTab == idx
                    Button {
                        HapticFeedback.light()
                        selectedContentTab = idx
                    } label: {
                        VStack(spacing: 8) {
                            Image(systemName: isSelected && idx != 0 ? "\(icon).fill" : icon)
                                .font(.system(size: 19, weight: isSelected ? .bold : .regular))
                                .foregroundColor(isSelected ? AppPalette.textPrimary : AppPalette.textSecondary.opacity(0.65))
                                .padding(.top, 8)
                            Rectangle()
                                .fill(isSelected ? AppPalette.textPrimary : Color.clear)
                                .frame(height: 2)
                        }
                        .frame(maxWidth: .infinity)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(label)
                }
            }
            Divider().background(AppPalette.border.opacity(0.7))
        }
    }

    @ViewBuilder
    private var profileSelectedTabContent: some View {
        let publicPosts = myPosts.filter {
            let v = $0.visibility.uppercased()
            return v != "PRIVATE" && v != "ONLY_ME"
        }
        let privatePosts = myPosts.filter {
            let v = $0.visibility.uppercased()
            return v == "PRIVATE" || v == "ONLY_ME"
        }

        switch selectedContentTab {
        case 0:
            profileCarouselsSection(posts: publicPosts, emptyText: "Chưa có bài đăng hoặc video công khai nào.")
        case 1:
            profileMarketTabContent
        case 2:
            profileCarouselsSection(posts: privatePosts, emptyText: "Chưa có nội dung riêng tư nào.")
        case 3:
            profileCarouselsSection(posts: savedPosts, emptyText: "Chưa có nội dung đã lưu.")
        default:
            profileCarouselsSection(posts: likedPosts, emptyText: "Chưa có nội dung đã thích.")
        }
    }

    private func profileCarouselsSection(posts: [FeedPostRecord], emptyText: String) -> some View {
        let regularPosts = posts.filter { ($0.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "").isEmpty }
        let videoPosts = posts.filter { !($0.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "").isEmpty }

        return VStack(alignment: .leading, spacing: 18) {
            if posts.isEmpty {
                Text(verbatim: emptyText)
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 36)
            } else {
                profileRegularPostsCarousel(regularPosts)
                profileVideoPostsCarousel(videoPosts)
            }
        }
        .padding(.vertical, 14)
    }

    private func profileRegularPostsCarousel(_ regularPosts: [FeedPostRecord]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(verbatim: "Bài đăng (\(regularPosts.count))")
                .font(.subheadline.bold())
                .foregroundColor(AppPalette.textPrimary)
                .padding(.horizontal, 16)

            if regularPosts.isEmpty {
                Text("Chưa có bài đăng nào.")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
                    .padding(.horizontal, 16)
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(spacing: 10) {
                        ForEach(regularPosts, id: \.id) { post in
                            profileTextPostCard(post)
                        }
                    }
                    .padding(.horizontal, 16)
                }
            }
        }
    }

    private func profileVideoPostsCarousel(_ videoPosts: [FeedPostRecord]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(verbatim: "Video (\(videoPosts.count))")
                .font(.subheadline.bold())
                .foregroundColor(AppPalette.textPrimary)
                .padding(.horizontal, 16)

            if videoPosts.isEmpty {
                Text("Chưa có video nào.")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
                    .padding(.horizontal, 16)
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(spacing: 10) {
                        ForEach(videoPosts, id: \.id) { video in
                            profileVideoThumbnailCard(video)
                        }
                    }
                    .padding(.horizontal, 16)
                }
            }
        }
    }

    private func profileTextPostCard(_ post: FeedPostRecord) -> some View {
        let timeLabel = VietnameseTimeFormatter.relative(from: post.createdAt)
        let firstLine = post.content
            .components(separatedBy: .newlines)
            .first { !$0.trimmingCharacters(in: .whitespaces).isEmpty }?
            .trimmingCharacters(in: .whitespaces) ?? "Bài viết"

        return Button {
            HapticFeedback.light()
            selectedProfilePost = post
        } label: {
            VStack(alignment: .leading, spacing: 0) {
                Text(timeLabel.isEmpty ? "Gần đây" : timeLabel)
                    .font(.system(size: 11))
                    .foregroundColor(AppPalette.textSecondary)
                    .lineLimit(1)
                Spacer(minLength: 4)
                Text(firstLine)
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
            }
            .padding(10)
            .frame(width: 168, height: 82, alignment: .leading)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(AppPalette.border, lineWidth: 0.7)
            )
        }
        .buttonStyle(.plain)
    }

    private func profileVideoThumbnailCard(_ video: FeedPostRecord) -> some View {
        let caption = video.content
            .components(separatedBy: .newlines)
            .first { !$0.trimmingCharacters(in: .whitespaces).isEmpty }?
            .trimmingCharacters(in: .whitespaces) ?? ""

        return Button {
            HapticFeedback.light()
            selectedProfilePost = video
        } label: {
            GeometryReader { geo in
                ZStack(alignment: .bottomLeading) {
                    Color.black
                    if let thumb = video.videoThumbnailUrl ?? video.thumbnailUrl ?? video.imageUrls.first,
                       !thumb.isEmpty {
                        ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                            .frame(width: geo.size.width, height: geo.size.height)
                            .clipped()
                    }
                    LinearGradient(
                        colors: [.clear, Color.black.opacity(0.76)],
                        startPoint: .center,
                        endPoint: .bottom
                    )
                    VStack(alignment: .leading, spacing: 2) {
                        if !caption.isEmpty {
                            Text(caption)
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundColor(.white)
                                .lineLimit(1)
                        }
                        HStack(spacing: 3) {
                            Image(systemName: "play.fill")
                                .font(.system(size: 9))
                            Text("\(video.likesCount)")
                                .font(.system(size: 11, weight: .semibold))
                        }
                        .foregroundColor(.white)
                    }
                    .padding(8)
                }
                .frame(width: geo.size.width, height: geo.size.height)
                .clipped()
            }
            .frame(width: 125, height: 175)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.6)
            )
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder
    private var profileMarketTabContent: some View {
        if myMarketItems.isEmpty {
            Text("Chưa có sản phẩm nào trong cửa hàng.")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 36)
        } else {
            LazyVStack(spacing: 8) {
                ForEach(myMarketItems) { item in
                    profileMarketItemRow(item)
                }
            }
            .padding(16)
        }
    }

    private func profileMarketItemRow(_ item: MarketItemModel) -> some View {
        HStack(spacing: 12) {
            if let thumb = item.mediaUrls.first {
                ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                    .frame(width: 54, height: 54)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            } else {
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(AppPalette.surfaceElevated)
                    .frame(width: 54, height: 54)
                    .overlay(Image(systemName: "bag.fill").foregroundColor(AppPalette.textSecondary))
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: item.title)
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(1)
                Text(verbatim: MarketCategoryOption.formatVndPrice(item.price))
                    .font(.caption.bold())
                    .foregroundColor(AppPalette.primary)
            }
            Spacer()
        }
        .padding(12)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(AppPalette.border, lineWidth: 0.6))
    }

    private var profileMenuBottomSheet: some View {
        let sellerTitle: String = {
            if proSellerTier == "pro" { return "Tài khoản Bán chuyên (Pro)" }
            if proSellerTier == "pending_pro" { return "Đang duyệt Bán chuyên" }
            return "Đăng ký Bán chuyên"
        }()

        let base = VStack(alignment: .leading, spacing: 0) {
            Text("Menu & Tiện ích")
                .font(.headline.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)
                .padding(.horizontal, 20)
                .padding(.top, 24)
                .padding(.bottom, 14)

            VStack(spacing: 0) {
                profileMenuRow(icon: "qrcode", title: "Chia sẻ trang cá nhân") {
                    showProfileMenuSheet = false
                    showMyQrSheet = true
                }
                profileMenuDivider
                profileMenuRow(icon: "storefront", title: sellerTitle) {
                    showProfileMenuSheet = false
                    if profile?.isVerifiedRealUser == true {
                        showProSellerSheet = true
                    } else {
                        onOpenSettings()
                    }
                }
                profileMenuDivider
                profileMenuRow(icon: "ladybug", title: "Liên hệ & Báo cáo sự cố") {
                    showProfileMenuSheet = false
                    showBugReportSheet = true
                }
                profileMenuDivider
                profileMenuRow(icon: "shield", title: "Cài đặt & Bảo mật") {
                    showProfileMenuSheet = false
                    onOpenSettings()
                }
            }
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .stroke(AppPalette.border.opacity(0.42), lineWidth: 0.5)
            )
            .padding(.horizontal, 16)

            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(AppPalette.background.ignoresSafeArea())

        return applyProfileMenuSheetPresentation(to: base)
    }

    private var profileMenuDivider: some View {
        Rectangle()
            .fill(AppPalette.border.opacity(0.5))
            .frame(height: 0.5)
            .padding(.leading, 54)
    }

    @ViewBuilder
    private func applyProfileMenuSheetPresentation<Content: View>(to content: Content) -> some View {
        if #available(iOS 16.4, *) {
            content
                .presentationDetents([.height(326)])
                .presentationDragIndicator(.visible)
                .presentationBackground(AppPalette.background)
        } else {
            content
                .presentationDetents([.height(326)])
                .presentationDragIndicator(.visible)
        }
    }

    private func profileMenuRow(icon: String, title: String, action: @escaping () -> Void) -> some View {
        Button {
            HapticFeedback.light()
            action()
        } label: {
            HStack(spacing: 14) {
                Image(systemName: icon)
                    .font(.system(size: 17, weight: .medium))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 24, alignment: .center)
                Text(title)
                    .font(.subheadline.weight(.medium))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: "chevron.right")
                    .font(.footnote.weight(.semibold))
                    .foregroundColor(Color(uiColor: .tertiaryLabel))
            }
            .padding(.horizontal, 16)
            .frame(minHeight: 52)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    // MARK: - Sensitive Lock & Extended Profile Loader

    private var sensitiveLockDate: Date? {
        EngineManager.parseIso8601Date(engineManager.sensitiveChangeLockedUntil)
    }

    private var isSensitiveChangeLocked: Bool {
        guard let lockDate = sensitiveLockDate else { return false }
        return lockDate > Date()
    }

    private var sensitiveChangeLockMessage: String? {
        guard isSensitiveChangeLocked, let lockDate = sensitiveLockDate else { return nil }
        let rem = max(0, Int(lockDate.timeIntervalSinceNow))
        let hours = rem / 3600
        let mins = (rem % 3600) / 60
        return "Bảo vệ thiết bị mới: Đang khóa thao tác nhạy cảm (còn \(hours)h \(mins)m · mở lúc \(EngineManager.formatLocalDateTime(lockDate))). Không thể đổi mật khẩu, @handle hoặc gỡ CCCD."
    }

    private func loadExtendedProfileData() async {
        guard let engine = engineManager.engine else { return }
        let uid = engineManager.currentProfile?.id ?? ""

        async let publicProfileTask = uid.isEmpty ? nil : (try? await engine.getPublicUserProfile(userId: uid))
        async let friendsTask = engine.getFriendsByArea(areaFilter: nil)
        async let savedTask: [FeedPostRecord]? = try? await engineManager.fetchMyBookmarkedPosts()
        async let likedTask: [FeedPostRecord]? = try? await engineManager.fetchMyLikedPosts()
        async let marketTask: [String: Any]? = try? await engineManager.sendSignedJsonRequest(method: "GET", path: "/api/v1/market/items?mine=true&limit=20&offset=0")
        async let proTask: [String: Any]? = try? await engineManager.sendSignedJsonRequest(method: "GET", path: "/api/v1/market/pro-seller/status")

        let (pub, friends, saved, liked, resp, proResp) = await (
            publicProfileTask,
            friendsTask,
            savedTask,
            likedTask,
            marketTask,
            proTask
        )

        if let pub {
            myPosts = pub.posts
        }
        friendsCount = friends.count
        savedPosts = saved ?? []
        likedPosts = liked ?? []

        if let resp, let arr = resp["data"] as? [[String: Any]] {
            myMarketItems = arr.compactMap { MarketViewModel.parseMarketItem($0, myUserId: uid) }
        }
        if let proResp,
           let data = proResp["data"] as? [String: Any],
           let tier = data["seller_tier"] as? String {
            proSellerTier = tier.lowercased()
        }
    }
}

// MARK: - CCCD Verification Sheet (`parseCccdQr`, `validateManualCccd`, `verifyCccd`)

struct CccdVerificationSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let onVerified: (String) -> Void

    enum VerifyMode: Int {
        case qrScan = 0
        case manual = 1
    }

    @State private var mode: VerifyMode = .qrScan
    @State private var rawQrInput: String = ""
    @State private var manualNumber: String = ""
    @State private var manualBirthYear: String = ""
    @State private var parsedPreview: ParsedCccdQr?
    @State private var isSubmitting: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    cccdIntroCard
                    cccdModePicker
                    if mode == .qrScan {
                        cccdQrScanCard
                    } else {
                        cccdManualInputCard
                    }
                    if let preview = parsedPreview {
                        cccdPreviewCard(preview)
                    }
                    cccdErrorBanner
                    cccdSubmitButton
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Xác thực CCCD")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                        .disabled(isSubmitting)
                }
            }
        }
    }

    private var cccdIntroCard: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                VerifiedRealUserStarBadge(compact: false)
                Text("Xác thực Người dùng thực")
                    .font(.headline)
                    .foregroundColor(AppPalette.textPrimary)
            }
            Text("Dữ liệu mã QR/CCCD được kiểm tra cấu trúc cục bộ ngay trên RAM bằng Rust Core trước khi gửi xác thực định danh.")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .solidCard()
    }

    private var cccdModePicker: some View {
        Picker("Phương thức", selection: $mode) {
            Text("Quét QR CCCD").tag(VerifyMode.qrScan)
            Text("Nhập số CCCD").tag(VerifyMode.manual)
        }
        .pickerStyle(.segmented)
        .onChange(of: mode) { _ in
            parsedPreview = nil
            errorMessage = nil
        }
    }

    private var cccdQrScanCard: some View {
        VStack(spacing: 12) {
            CameraQrScannerView(
                isPaused: isSubmitting || parsedPreview != nil,
                onDetected: { raw in
                    rawQrInput = raw
                    validateQrLocally(raw)
                },
                onError: { err in
                    errorMessage = err
                }
            )
            .frame(height: 220)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

            TextField("Hoặc dán chuỗi QR CCCD gắn chip (cccd|cmnd|họ tên|...)...", text: $rawQrInput)
                .font(.caption)
                .padding(12)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .onChange(of: rawQrInput) { _ in
                    parsedPreview = nil
                    errorMessage = nil
                }

            Button("Kiểm tra chuỗi QR trên RAM") {
                validateQrLocally(rawQrInput)
            }
            .buttonStyle(SolidSecondaryButtonStyle())
            .disabled(rawQrInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .solidCard()
    }

    private var cccdManualInputCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            TextField("Số CCCD (đúng 12 chữ số)", text: $manualNumber)
                .keyboardType(.numberPad)
                .padding(12)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .onChange(of: manualNumber) { val in
                    parsedPreview = nil
                    let digits = String(val.filter { $0.isNumber }.prefix(12))
                    if digits != val { manualNumber = digits }
                }

            TextField("Năm sinh (tùy chọn, VD: 2001)", text: $manualBirthYear)
                .keyboardType(.numberPad)
                .padding(12)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .onChange(of: manualBirthYear) { val in
                    parsedPreview = nil
                    let digits = String(val.filter { $0.isNumber }.prefix(4))
                    if digits != val { manualBirthYear = digits }
                }

            Button("Kiểm tra hợp lệ CCCD") {
                validateManualLocally()
            }
            .buttonStyle(SolidSecondaryButtonStyle())
            .disabled(manualNumber.count != 12)
        }
        .solidCard()
    }

    private func cccdPreviewCard(_ preview: ParsedCccdQr) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Label("Dữ liệu CCCD hợp lệ", systemImage: "checkmark.seal.fill")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.success)
            LabeledContent("Số CCCD", value: preview.cccdNumber)
                .font(.caption.monospaced())
            if let name = preview.fullName, !name.isEmpty {
                LabeledContent("Họ và tên", value: name)
                    .font(.caption)
            }
            if let dob = preview.dobFormatted, !dob.isEmpty {
                LabeledContent("Ngày sinh", value: dob)
                    .font(.caption)
            } else if let yr = preview.birthYear {
                LabeledContent("Năm sinh", value: "\(yr)")
                    .font(.caption)
            }
            if let gender = preview.gender, !gender.isEmpty {
                LabeledContent("Giới tính", value: gender)
                    .font(.caption)
            }
        }
        .solidCard()
    }

    @ViewBuilder
    private var cccdErrorBanner: some View {
        if let errorMessage, !errorMessage.isEmpty {
            Text(verbatim: errorMessage)
                .font(.caption)
                .foregroundColor(AppPalette.danger)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background(AppPalette.dangerSoft)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
    }

    private var cccdSubmitButton: some View {
        Button {
            Task { await submitVerification() }
        } label: {
            HStack(spacing: 8) {
                if isSubmitting {
                    MeyinLoadingView(tint: .white)
                }
                Text(isSubmitting ? "Đang xác thực..." : "Gửi xác thực nhận ngôi sao xanh")
            }
        }
        .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSubmitting || parsedPreview == nil))
        .disabled(isSubmitting || parsedPreview == nil)
    }

    private func validateQrLocally(_ raw: String) {
        guard let engine = engineManager.engine else { return }
        errorMessage = nil
        do {
            let parsed = try engine.parseCccdQr(rawQr: raw)
            parsedPreview = parsed
            HapticFeedback.success()
        } catch {
            parsedPreview = nil
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func validateManualLocally() {
        guard let engine = engineManager.engine else { return }
        errorMessage = nil
        let birthYearOpt: Int32? = Int32(manualBirthYear)
        do {
            let parsed = try engine.validateManualCccd(cccdNumber: manualNumber, birthYear: birthYearOpt)
            parsedPreview = parsed
            HapticFeedback.success()
        } catch {
            parsedPreview = nil
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func submitVerification() async {
        guard let engine = engineManager.engine, let preview = parsedPreview, !isSubmitting else { return }
        isSubmitting = true
        errorMessage = nil
        defer { isSubmitting = false }

        do {
            let message: String
            if mode == .qrScan {
                message = try await engine.verifyCccd(
                    qrPayload: rawQrInput.trimmingCharacters(in: .whitespacesAndNewlines),
                    cccdNumber: nil,
                    birthYear: preview.birthYear
                )
            } else {
                message = try await engine.verifyCccd(
                    qrPayload: nil,
                    cccdNumber: preview.cccdNumber,
                    birthYear: Int32(manualBirthYear) ?? preview.birthYear
                )
            }
            HapticFeedback.success()
            onVerified(message)
            dismiss()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}

// MARK: - AppInfoSheetView

struct AppInfoSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    @State private var isCheckingUpdate: Bool = false
    @State private var updateStatusText: String?
    @State private var updateErrorText: String?
    @State private var lastCheckAt: Date = .distantPast

    private var versionName: String {
        EngineManager.resolvedAppVersionName()
    }

    private var versionCode: Int32 {
        EngineManager.resolvedAppVersionCode()
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                MeyinRefreshIndicator(size: 58, isRefreshing: isCheckingUpdate)
                    .padding(.top, 8)

                Text("Meyin")
                    .font(.title2.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)

                VStack(spacing: 10) {
                    HStack {
                        Text("Phiên bản")
                            .font(.subheadline)
                            .foregroundColor(AppPalette.textSecondary)
                        Spacer()
                        Text("v\(versionName)")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(AppPalette.textPrimary)
                    }
                    Divider()
                    HStack {
                        Text("Mã build")
                            .font(.subheadline)
                            .foregroundColor(AppPalette.textSecondary)
                        Spacer()
                        Text("\(versionCode)")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(AppPalette.textPrimary)
                    }
                }
                .solidCard()

                if let status = updateStatusText, !status.isEmpty {
                    Text(status)
                        .font(.footnote)
                        .foregroundColor(AppPalette.primary)
                        .multilineTextAlignment(.center)
                }

                if let err = updateErrorText, !err.isEmpty {
                    Text(err)
                        .font(.footnote)
                        .foregroundColor(AppPalette.danger)
                        .multilineTextAlignment(.center)
                }

                Button {
                    Task { await checkForUpdate() }
                } label: {
                    if isCheckingUpdate {
                        HStack(spacing: 8) {
                            MeyinLoadingView(size: 18)
                            Text("Đang kiểm tra...")
                        }
                    } else {
                        Text("Kiểm tra cập nhật")
                    }
                }
                .buttonStyle(SolidSecondaryButtonStyle())
                .disabled(isCheckingUpdate)

                Spacer()
            }
            .padding(20)
            .background(AppPalette.canvas.ignoresSafeArea())
            .navigationTitle("Thông tin ứng dụng")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
        }
    }

    private func checkForUpdate() async {
        let now = Date()
        guard let engine = engineManager.engine,
              !isCheckingUpdate,
              now.timeIntervalSince(lastCheckAt) >= 0.6 else { return }
        lastCheckAt = now
        isCheckingUpdate = true
        updateStatusText = nil
        updateErrorText = nil
        defer { isCheckingUpdate = false }

        do {
            let policy = try await engine.fetchAppVersionPolicy()
            if policy.latestVersionCode > versionCode {
                updateStatusText = "Đã có phiên bản mới (Build \(policy.latestVersionCode))."
            } else {
                updateStatusText = "Bạn đang dùng phiên bản mới nhất."
            }
        } catch {
            updateErrorText = EngineManager.formatCoreError(error)
        }
    }
}

// MARK: - Revoke CCCD Sheet

struct RevokeCccdSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let onRevoked: (String) -> Void

    @State private var fullName: String = ""
    @State private var cccdNumber: String = ""
    @State private var isSubmitting: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Nhập lại Họ tên và Số CCCD đã đăng ký để gỡ liên kết xác thực.")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)

                        TextField("Họ và tên trên CCCD", text: $fullName)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        TextField("Số CCCD (12 chữ số)", text: $cccdNumber)
                            .keyboardType(.numberPad)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .onChange(of: cccdNumber) { val in
                                let digits = String(val.filter { $0.isNumber }.prefix(12))
                                if digits != val { cccdNumber = digits }
                            }
                    }
                    .solidCard()

                    if let errorMessage, !errorMessage.isEmpty {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundColor(AppPalette.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .background(AppPalette.dangerSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    Button {
                        Task { await submitRevoke() }
                    } label: {
                        Text(isSubmitting ? "Đang gỡ liên kết..." : "Xác nhận gỡ liên kết CCCD")
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSubmitting || cccdNumber.count != 12 || fullName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
                    .disabled(isSubmitting || cccdNumber.count != 12 || fullName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Gỡ liên kết CCCD")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                        .disabled(isSubmitting)
                }
            }
        }
    }

    private func submitRevoke() async {
        guard let engine = engineManager.engine, !isSubmitting else { return }
        isSubmitting = true
        errorMessage = nil
        defer { isSubmitting = false }

        do {
            let msg = try await engine.revokeCccd(
                qrPayload: nil,
                fullName: fullName.trimmingCharacters(in: .whitespacesAndNewlines),
                cccdNumber: cccdNumber
            )
            HapticFeedback.success()
            onRevoked(msg)
            dismiss()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}


struct ChangeHandleSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let currentHandle: String
    let onUpdated: (String) -> Void

    @State private var handleInput: String = ""
    @State private var isSaving: Bool = false
    @State private var errorMessage: String?

    private var isCooldownActive: Bool {
        guard let nextAt = engineManager.nextHandleAvailableAt else { return false }
        return nextAt > Date()
    }

    private var nextAvailableFormatted: String? {
        guard let nextAt = engineManager.nextHandleAvailableAt else { return nil }
        return EngineManager.formatLocalDateTime(nextAt)
    }

    private var normalizedInput: String {
        EngineManager.normalizePublicHandle(handleInput)
    }

    private var isValidToSubmit: Bool {
        !isSaving &&
            !isCooldownActive &&
            normalizedInput.count >= 3 &&
            normalizedInput.count <= 15 &&
            normalizedInput != currentHandle.lowercased()
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    handleInputCard
                    handleErrorBanner
                    handleSaveButton
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Đổi @handle định danh")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                        .disabled(isSaving)
                }
            }
            .onAppear {
                handleInput = EngineManager.normalizePublicHandle(currentHandle)
            }
            .task {
                await engineManager.fetchHandleMetadata()
            }
        }
    }

    private var handleInputCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("@handle hiển thị công khai")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            Text("@handle dùng để hiển thị trên hồ sơ, bài viết và tìm kiếm (3–15 ký tự: a-z, 0-9, _). Tên đăng nhập riêng tư của bạn vẫn giữ nguyên không thay đổi.")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)

            handleTextFieldRow

            Text("Giới hạn đổi @handle: tối đa 7 ngày một lần.")
                .font(.caption2)
                .foregroundColor(AppPalette.textSecondary)

            if isCooldownActive, let formatted = nextAvailableFormatted {
                handleCooldownBanner(formatted)
            }
        }
        .solidCard()
    }

    private var handleTextFieldRow: some View {
        HStack(spacing: 6) {
            Text("@")
                .font(.headline)
                .foregroundColor(AppPalette.primary)
            TextField("handle_cua_ban", text: $handleInput)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .keyboardType(.asciiCapable)
                .disabled(isSaving || isCooldownActive)
                .onChange(of: handleInput) { raw in
                    let filtered = EngineManager.normalizePublicHandle(raw)
                    if filtered != raw {
                        handleInput = filtered
                    }
                    errorMessage = nil
                }
            Text(verbatim: "\(normalizedInput.count)/15")
                .font(.caption2.monospacedDigit())
                .foregroundColor(AppPalette.textSecondary)
        }
        .padding(12)
        .background(AppPalette.surfaceElevated)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func handleCooldownBanner(_ formatted: String) -> some View {
        HStack(spacing: 6) {
            Image(systemName: "clock.fill")
                .foregroundColor(AppPalette.warning)
            Text(verbatim: "Bạn có thể đổi lại @handle vào: \(formatted)")
                .font(.caption.weight(.medium))
                .foregroundColor(AppPalette.warning)
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(AppPalette.warningSoft)
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
    }

    @ViewBuilder
    private var handleErrorBanner: some View {
        if let errorMessage, !errorMessage.isEmpty {
            Text(verbatim: errorMessage)
                .font(.caption)
                .foregroundColor(AppPalette.danger)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background(AppPalette.dangerSoft)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
    }

    private var handleSaveButton: some View {
        Button {
            Task { await submitHandle() }
        } label: {
            HStack(spacing: 8) {
                if isSaving {
                    MeyinLoadingView(tint: .white)
                }
                Text(isSaving ? "Đang cập nhật..." : "Lưu @handle mới")
            }
        }
        .buttonStyle(SolidPrimaryButtonStyle(isDisabled: !isValidToSubmit))
        .disabled(!isValidToSubmit)
    }

    private func submitHandle() async {
        guard isValidToSubmit else { return }
        isSaving = true
        errorMessage = nil
        defer { isSaving = false }

        do {
            _ = try await engineManager.updatePublicHandle(normalizedInput)
            HapticFeedback.success()
            onUpdated(normalizedInput)
            dismiss()
        } catch {
            HapticFeedback.error()
            let parsed = EngineManager.parseHandleUpdateError(error)
            errorMessage = parsed.message
            if let unlockAt = parsed.unlockAt {
                engineManager.nextHandleAvailableAt = unlockAt
            }
        }
    }
}


private struct AccountSwitcherSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let onNotice: (String, Bool) -> Void

    @State private var isSwitching: Bool = false
    @State private var localMessage: String?
    @State private var localIsError: Bool = false

    private var slots: [SavedAccountSlot] {
        engineManager.savedQuickAccounts
    }

    private var canAddMore: Bool {
        slots.count < KeychainStore.maxSavedAccountSlots
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    accountListCard
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Chuyển tài khoản")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                        .disabled(isSwitching)
                }
            }
        }
    }

    private var accountListCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label(
                    "Tài khoản trên thiết bị (\(slots.count)/\(KeychainStore.maxSavedAccountSlots))",
                    systemImage: "person.2.fill"
                )
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)
                Spacer()
            }

            Text("Lưu tối đa 3 phiên tài khoản trong iOS Keychain để chuyển đổi qua lại 1 chạm không cần gõ lại mật khẩu.")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)

            ForEach(slots) { slot in
                accountSlotRow(slot)
            }

            addAccountButton

            if !canAddMore {
                Text("Thiết bị đã lưu tối đa 3/3 tài khoản. Hãy bấm nút X để xóa bớt trước khi thêm tài khoản mới.")
                    .font(.caption2)
                    .foregroundColor(AppPalette.danger)
            }

            if let localMessage, !localMessage.isEmpty {
                Text(verbatim: localMessage)
                    .font(.caption)
                    .foregroundColor(localIsError ? AppPalette.danger : AppPalette.primary)
            }
        }
        .solidCard()
    }

    private func isSlotCurrent(_ slot: SavedAccountSlot) -> Bool {
        let currentId = engineManager.currentProfile?.id ?? ""
        let currentHandle = engineManager.publicHandle.isEmpty
            ? (engineManager.currentProfile?.username ?? "")
            : engineManager.publicHandle
        let idMatches = !currentId.isEmpty && slot.userId.caseInsensitiveCompare(currentId) == .orderedSame
        let handleMatches = !currentHandle.isEmpty && slot.username.caseInsensitiveCompare(currentHandle) == .orderedSame
        return idMatches || handleMatches
    }

    private func accountSlotRow(_ slot: SavedAccountSlot) -> some View {
        let isCurrent = isSlotCurrent(slot)
        let displayLabel = slot.displayName.isEmpty ? slot.username : slot.displayName
        return HStack(spacing: 12) {
            accountSlotSelectButton(slot: slot, displayLabel: displayLabel, isCurrent: isCurrent)
            accountSlotTrailingControl(slot: slot, isCurrent: isCurrent)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(isCurrent ? AppPalette.primarySoft : AppPalette.surfaceElevated)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(isCurrent ? AppPalette.primary : AppPalette.border.opacity(0.4), lineWidth: isCurrent ? 1.2 : 0.75)
        )
    }

    private func accountSlotSelectButton(slot: SavedAccountSlot, displayLabel: String, isCurrent: Bool) -> some View {
        Button {
            guard !isCurrent && !isSwitching else { return }
            Task { await switchTo(slot) }
        } label: {
            HStack(spacing: 12) {
                AvatarCircleView(
                    avatarUrl: slot.avatarUrl,
                    displayName: displayLabel,
                    size: 40
                )
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 5) {
                        Text(verbatim: displayLabel)
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(AppPalette.textPrimary)
                            .lineLimit(1)
                        if slot.isVerifiedRealUser {
                            VerifiedRealUserStarBadge(compact: true)
                        }
                    }
                    let statusSuffix = isCurrent ? " · Đang sử dụng" : " · Chạm để chuyển"
                    Text(verbatim: "@\(slot.username)\(statusSuffix)")
                        .font(.caption)
                        .foregroundColor(isCurrent ? AppPalette.primary : AppPalette.textSecondary)
                        .lineLimit(1)
                }
                Spacer()
            }
        }
        .disabled(isCurrent || isSwitching)
    }

    @ViewBuilder
    private func accountSlotTrailingControl(slot: SavedAccountSlot, isCurrent: Bool) -> some View {
        if isCurrent {
            Image(systemName: "checkmark.circle.fill")
                .font(.title3)
                .foregroundColor(AppPalette.primary)
        } else {
            Button {
                HapticFeedback.light()
                engineManager.removeSavedQuickAccount(slot)
                localIsError = false
                localMessage = "Đã xóa @\(slot.username) khỏi thiết bị."
            } label: {
                Image(systemName: "xmark")
                    .font(.caption.bold())
                    .foregroundColor(AppPalette.textSecondary)
                    .padding(8)
            }
            .disabled(isSwitching)
        }
    }

    private var addAccountButton: some View {
        let title = canAddMore
            ? "Thêm tài khoản (\(slots.count)/\(KeychainStore.maxSavedAccountSlots))"
            : "Đã đạt giới hạn 3/3 tài khoản"
        return Button {
            guard canAddMore && !isSwitching else { return }
            HapticFeedback.light()
            dismiss()
            engineManager.beginAddAnotherAccount()
        } label: {
            Label(title, systemImage: "plus.circle.fill")
        }
        .buttonStyle(SolidSecondaryButtonStyle())
        .disabled(!canAddMore || isSwitching)
    }

    private func switchTo(_ slot: SavedAccountSlot) async {
        guard !isSwitching else { return }
        isSwitching = true
        localMessage = nil
        defer { isSwitching = false }

        do {
            try await engineManager.switchToSavedAccount(slot)
            HapticFeedback.success()
            onNotice("Đã chuyển sang tài khoản @\(slot.username).", false)
            dismiss()
        } catch {
            HapticFeedback.error()
            localIsError = true
            localMessage = EngineManager.formatCoreError(error)
        }
    }
}

// MARK: - Edit Profile & Change Password Sheets

private struct EditProfileSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let initialProfile: UserProfileRecord?
    let onSaved: (UserProfileRecord) -> Void

    @State private var displayName: String = ""
    @State private var bio: String = ""
    @State private var nicknameForPartner: String = ""
    @State private var isSaving: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Tên hiển thị")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(AppPalette.textSecondary)
                        TextField("Tên hiển thị", text: $displayName)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        Text("Tiểu sử (Bio)")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(AppPalette.textSecondary)
                        TextField("Giới thiệu ngắn về bạn...", text: $bio, axis: .vertical)
                            .lineLimit(3...5)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        Text("Biệt danh cho người thương")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(AppPalette.textSecondary)
                        TextField("Biệt danh", text: $nicknameForPartner)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .solidCard()

                    if let errorMessage, !errorMessage.isEmpty {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundColor(AppPalette.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .background(AppPalette.dangerSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    Button {
                        Task { await saveProfile() }
                    } label: {
                        Text(isSaving ? "Đang lưu..." : "Lưu thay đổi")
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSaving || displayName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
                    .disabled(isSaving || displayName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Chỉnh sửa hồ sơ")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                        .disabled(isSaving)
                }
            }
            .onAppear {
                displayName = initialProfile?.displayName ?? ""
                bio = initialProfile?.bio ?? ""
                nicknameForPartner = initialProfile?.nicknameForPartner ?? ""
            }
        }
    }

    private func saveProfile() async {
        guard let engine = engineManager.engine, !isSaving else { return }
        isSaving = true
        errorMessage = nil
        defer { isSaving = false }

        do {
            let updated = try await engine.updateMyProfile(
                displayName: displayName.trimmingCharacters(in: .whitespacesAndNewlines),
                bio: bio.trimmingCharacters(in: .whitespacesAndNewlines),
                nicknameForPartner: nicknameForPartner.trimmingCharacters(in: .whitespacesAndNewlines),
                profileTheme: initialProfile?.profileTheme
            )
            HapticFeedback.success()
            onSaved(updated)
            dismiss()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}


struct ChangePasswordSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let onChanged: () -> Void

    @State private var currentPassword: String = ""
    @State private var newPassword: String = ""
    @State private var confirmPassword: String = ""
    @State private var isSaving: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    VStack(spacing: 10) {
                        SecureField("Mật khẩu hiện tại", text: $currentPassword)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        SecureField("Mật khẩu mới (tối thiểu 8 ký tự)", text: $newPassword)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        SecureField("Nhập lại mật khẩu mới", text: $confirmPassword)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .solidCard()

                    if let errorMessage, !errorMessage.isEmpty {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundColor(AppPalette.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .background(AppPalette.dangerSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    Button {
                        Task { await submitChangePassword() }
                    } label: {
                        Text(isSaving ? "Đang cập nhật..." : "Đổi mật khẩu")
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSaving || newPassword.count < 8 || currentPassword.isEmpty))
                    .disabled(isSaving || newPassword.count < 8 || currentPassword.isEmpty)
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Đổi mật khẩu")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                        .disabled(isSaving)
                }
            }
        }
    }

    private func submitChangePassword() async {
        guard let engine = engineManager.engine, !isSaving else { return }
        guard newPassword == confirmPassword else {
            errorMessage = "Mật khẩu xác nhận không khớp."
            HapticFeedback.error()
            return
        }
        isSaving = true
        errorMessage = nil
        defer { isSaving = false }

        do {
            let ok = try await engine.changePassword(currentPassword: currentPassword, newPassword: newPassword)
            if ok {
                HapticFeedback.success()
                onChanged()
                dismiss()
            } else {
                errorMessage = "Máy chủ không xác nhận đổi mật khẩu."
            }
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}


// MARK: - Active Sessions / Devices Sheet

struct ActiveSessionsSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @Environment(\.dismiss) private var dismiss

    @State private var sessions: [ActiveSessionItemDto] = []
    @State private var ipLocations: [String: String] = [:]
    @State private var isLoading: Bool = false
    @State private var errorMessage: String?

    private var appVersionSummary: String {
        let shortVer = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
        let buildNum = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "1"
        return "Meyin iOS v\(shortVer) (\(buildNum))"
    }

    var body: some View {
        NavigationStack {
            List {
                sessionsListContent
            }
            .navigationTitle("Thiết bị đang đăng nhập")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
            .task {
                await loadSessions()
            }
        }
    }

    @ViewBuilder
    private var sessionsListContent: some View {
        if let errorMessage, !errorMessage.isEmpty {
            Text(verbatim: errorMessage)
                .font(.caption)
                .foregroundColor(AppPalette.danger)
        }

        if isLoading && sessions.isEmpty {
            ProgressView("Đang tải phiên đăng nhập...")
        } else if sessions.isEmpty {
            Text("Không có thiết bị nào khác đang đăng nhập.")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
        } else {
            ForEach(sessions, id: \.id) { session in
                sessionRow(session)
            }
        }
    }

    private func sessionRow(_ session: ActiveSessionItemDto) -> some View {
        let relativeTime = VietnameseTimeFormatter.relative(from: session.lastActiveAt)
        let activeLabel = session.isCurrent
            ? "Đang hoạt động · \(relativeTime)"
            : "Hoạt động gần nhất · \(relativeTime)"
        let ipText = session.ipAddress.isEmpty ? "—" : session.ipAddress

        return HStack(alignment: .top, spacing: 12) {
            Image(systemName: session.isCurrent ? "iphone.radiowaves.left.and.right" : "desktopcomputer")
                .font(.title3)
                .foregroundColor(session.isCurrent ? AppPalette.primary : AppPalette.textSecondary)
                .padding(.top, 2)
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 6) {
                    Text(verbatim: resolvedDeviceTitle(for: session))
                        .font(.subheadline.weight(.bold))
                    if session.isCurrent {
                        Text("Hiện tại")
                            .font(.caption2.bold())
                            .foregroundColor(AppPalette.success)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(AppPalette.successSoft)
                            .clipShape(Capsule())
                    }
                }

                if session.isCurrent {
                    Text(verbatim: "\(UIDevice.current.systemName) \(UIDevice.current.systemVersion) · \(appVersionSummary)")
                        .font(.caption2.weight(.medium))
                        .foregroundColor(AppPalette.textSecondary)
                }

                Text(verbatim: "\(locationLabel(for: session.ipAddress)) · IP: \(ipText)")
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)

                Text(verbatim: activeLabel)
                    .font(.caption2)
                    .foregroundColor(session.isCurrent ? AppPalette.success : AppPalette.textSecondary)
            }
            Spacer()
            if !session.isCurrent {
                Button("Đăng xuất") {
                    Task { await revoke(session.id) }
                }
                .font(.caption.weight(.bold))
                .foregroundColor(AppPalette.danger)
            }
        }
        .padding(.vertical, 4)
    }

    private func resolvedDeviceTitle(for session: ActiveSessionItemDto) -> String {
        if session.isCurrent {
            let modelName = layoutMetrics.deviceModelName
            let machine = layoutMetrics.machineIdentifier
            if !machine.isEmpty && !modelName.contains(machine) {
                return "\(modelName) (\(machine))"
            }
            return modelName
        }
        let raw = session.deviceModel.trimmingCharacters(in: .whitespacesAndNewlines)
        if raw.isEmpty { return "Thiết bị Meyin" }
        if raw.hasPrefix("iPhone") {
            let mapped = DeviceLayoutMetrics.resolveModelName(
                machine: raw,
                screenWidth: layoutMetrics.screenWidth,
                screenHeight: layoutMetrics.screenHeight
            )
            return mapped.contains(raw) ? mapped : "\(mapped) (\(raw))"
        }
        return raw
    }

    private func locationLabel(for ip: String) -> String {
        let trimmed = ip.trimmingCharacters(in: .whitespacesAndNewlines)
        if let cached = ipLocations[trimmed], !cached.isEmpty {
            return cached
        }
        return "Không xác định vị trí"
    }

    private static func isPrivateOrLoopbackIp(_ ip: String) -> Bool {
        let lower = ip.lowercased()
        if lower == "127.0.0.1" || lower == "::1" || lower == "localhost" || lower.hasPrefix("10.")
            || lower.hasPrefix("192.168.") || lower.hasPrefix("169.254.")
            || lower.hasPrefix("fc") || lower.hasPrefix("fd") || lower.hasPrefix("fe80:") {
            return true
        }
        let octets = lower.split(separator: ".")
        if octets.count == 4, octets[0] == "172", let second = Int(octets[1]), (16...31).contains(second) {
            return true
        }
        return false
    }

    private func resolveIpLocations(for items: [ActiveSessionItemDto]) async {
        let uniqueIps = Set(items.map { $0.ipAddress.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty })
        var pendingRemote: [String] = []
        for ip in uniqueIps {
            if ipLocations[ip] != nil { continue }
            if Self.isPrivateOrLoopbackIp(ip) {
                ipLocations[ip] = "Mạng nội bộ"
            } else {
                pendingRemote.append(ip)
            }
        }
        guard !pendingRemote.isEmpty else { return }

        let resolvedMap: [String: String] = await withTaskGroup(of: (String, String?).self) { group in
            for ip in pendingRemote {
                group.addTask {
                    guard let encodedIp = ip.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed),
                          let url = URL(string: "https://ipwho.is/\(encodedIp)") else {
                        return (ip, nil)
                    }
                    var request = URLRequest(url: url, timeoutInterval: 5.0)
                    request.cachePolicy = .reloadIgnoringLocalCacheData
                    guard let (data, response) = try? await URLSession.shared.data(for: request),
                          let http = response as? HTTPURLResponse,
                          (200...299).contains(http.statusCode),
                          let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                          (json["success"] as? Bool) == true else {
                        return (ip, nil)
                    }
                    let city = (json["city"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let region = (json["region"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let country = (json["country"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let parts = [city.isEmpty ? region : city, country].filter { !$0.isEmpty }
                    return (ip, parts.isEmpty ? nil : parts.joined(separator: ", "))
                }
            }
            var acc: [String: String] = [:]
            for await (ip, loc) in group {
                if let loc, !loc.isEmpty {
                    acc[ip] = loc
                }
            }
            return acc
        }
        for (ip, loc) in resolvedMap {
            ipLocations[ip] = loc
        }
    }

    private func loadSessions() async {
        isLoading = true
        defer { isLoading = false }
        do {
            let loaded = try await engineManager.fetchActiveSessions()
            sessions = loaded
            await resolveIpLocations(for: loaded)
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }
    }

    private func revoke(_ id: String) async {
        do {
            _ = try await engineManager.revokeActiveSession(sessionId: id)
            sessions.removeAll { $0.id == id }
            HapticFeedback.success()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}

// MARK: - Pro Seller Apply Sheet

struct ProSellerApplySheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let currentTier: String
    let onSubmitted: (String) -> Void

    @State private var shopName: String = ""
    @State private var shopCategory: String = ""
    @State private var note: String = ""
    @State private var isSubmitting: Bool = false
    @State private var errorMessage: String?

    private var cleanShopName: String {
        shopName.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var cleanShopCategory: String {
        shopCategory.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var cleanDescription: String {
        note.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var isFormValid: Bool {
        (1...100).contains(cleanShopName.count) &&
            (1...60).contains(cleanShopCategory.count) &&
            (1...2000).contains(cleanDescription.count)
    }

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 16) {
                proSellerTierContent
                Spacer()
            }
            .padding(20)
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Đăng ký Bán chuyên")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
        }
    }

    @ViewBuilder
    private var proSellerTierContent: some View {
        if currentTier == "pro" {
            Text("Tài khoản của bạn đã đạt cấp Bán chuyên (Pro Seller) trên Meyin Marketplace.")
                .font(.subheadline)
                .foregroundColor(AppPalette.success)
                .solidCard()
        } else if currentTier == "pending_pro" {
            Text("Hồ sơ đăng ký Bán chuyên của bạn đang chờ quản trị viên phê duyệt.")
                .font(.subheadline)
                .foregroundColor(AppPalette.warning)
                .solidCard()
        } else {
            proSellerApplicationForm
        }
    }

    @ViewBuilder
    private var proSellerApplicationForm: some View {
        Text("Tài khoản đã xác thực CCCD có thể đăng ký huy hiệu Bán chuyên để tăng độ tin cậy khi đăng bán sản phẩm.")
            .font(.caption)
            .foregroundColor(AppPalette.textSecondary)

        TextField("Tên cửa hàng / Shop (1–100 ký tự, VD: Meyin Studio)", text: $shopName)
            .padding(12)
            .background(AppPalette.surfaceElevated)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .onChange(of: shopName) { val in
                if val.count > 100 { shopName = String(val.prefix(100)) }
            }

        TextField("Danh mục kinh doanh (1–60 ký tự, VD: Thời trang, Phụ kiện)", text: $shopCategory)
            .padding(12)
            .background(AppPalette.surfaceElevated)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .onChange(of: shopCategory) { val in
                if val.count > 60 { shopCategory = String(val.prefix(60)) }
            }

        TextField("Mô tả cửa hàng & mặt hàng kinh doanh (bắt buộc, 1–2000 ký tự)", text: $note, axis: .vertical)
            .lineLimit(3...5)
            .padding(12)
            .background(AppPalette.surfaceElevated)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .onChange(of: note) { val in
                if val.count > 2000 { note = String(val.prefix(2000)) }
            }

        if let errorMessage, !errorMessage.isEmpty {
            Text(verbatim: errorMessage)
                .font(.caption)
                .foregroundColor(AppPalette.danger)
        }

        Button {
            Task { await applyPro() }
        } label: {
            Text(isSubmitting ? "Đang gửi..." : "Gửi đăng ký Bán chuyên")
        }
        .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSubmitting || !isFormValid))
        .disabled(isSubmitting || !isFormValid)
    }

    private func applyPro() async {
        guard !isSubmitting else { return }
        guard (1...100).contains(cleanShopName.count) else {
            errorMessage = "Tên cửa hàng phải từ 1 đến 100 ký tự."
            HapticFeedback.error()
            return
        }
        guard (1...60).contains(cleanShopCategory.count) else {
            errorMessage = "Danh mục kinh doanh phải từ 1 đến 60 ký tự."
            HapticFeedback.error()
            return
        }
        guard (1...2000).contains(cleanDescription.count) else {
            errorMessage = "Mô tả cửa hàng phải từ 1 đến 2000 ký tự."
            HapticFeedback.error()
            return
        }

        isSubmitting = true
        errorMessage = nil
        defer { isSubmitting = false }
        do {
            _ = try await engineManager.sendSignedJsonRequest(
                method: "POST",
                path: "/api/v1/market/pro-seller/apply",
                jsonObject: [
                    "shop_name": cleanShopName,
                    "shop_category": cleanShopCategory,
                    "description": cleanDescription,
                ]
            )
            HapticFeedback.success()
            onSubmitted("pending_pro")
            dismiss()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}

// MARK: - Bug Report / Support Sheet

struct BugReportSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    @State private var titleInput: String = ""
    @State private var detailInput: String = ""
    @State private var isSubmitting: Bool = false
    @State private var feedbackMessage: String?
    @State private var isError: Bool = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    Text("Gửi góp ý hoặc báo cáo lỗi trực tiếp tới đội ngũ phát triển Meyin.")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)

                    TextField("Tiêu đề sự cố...", text: $titleInput)
                        .padding(12)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                    TextField("Mô tả chi tiết các bước gặp lỗi...", text: $detailInput, axis: .vertical)
                        .lineLimit(4...8)
                        .padding(12)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                    if let feedbackMessage, !feedbackMessage.isEmpty {
                        Text(feedbackMessage)
                            .font(.caption)
                            .foregroundColor(isError ? AppPalette.danger : AppPalette.success)
                    }

                    Button {
                        Task { await sendFeedback() }
                    } label: {
                        Text(isSubmitting ? "Đang gửi..." : "Gửi báo cáo sự cố")
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSubmitting || detailInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
                    .disabled(isSubmitting || detailInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
                .padding(20)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Liên hệ & Báo cáo sự cố")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
        }
    }

    private func sendFeedback() async {
        guard !isSubmitting else { return }
        isSubmitting = true
        feedbackMessage = nil
        defer { isSubmitting = false }
        let version = EngineManager.resolvedAppVersionName()
        let bodyText = "[\(titleInput.trimmingCharacters(in: .whitespacesAndNewlines))] (iOS \(UIDevice.current.systemVersion), v\(version)): \(detailInput.trimmingCharacters(in: .whitespacesAndNewlines))"
        do {
            // TODO(backend): Backend chưa có route POST /api/v1/feedback/bug-report; giữ báo lỗi rõ nếu HTTP 404 thay vì báo thành công giả.
            _ = try await engineManager.sendSignedJsonRequest(
                method: "POST",
                path: "/api/v1/feedback/bug-report",
                jsonObject: [
                    "title": titleInput.trimmingCharacters(in: .whitespacesAndNewlines),
                    "description": bodyText,
                    "platform": "ios",
                ]
            )
            HapticFeedback.success()
            isError = false
            feedbackMessage = "Đã gửi phản hồi thành công. Cảm ơn bạn!"
            titleInput = ""
            detailInput = ""
        } catch {
            HapticFeedback.error()
            isError = true
            let formatted = EngineManager.formatCoreError(error)
            if formatted.contains("HTTP_404") || formatted.contains("404") {
                feedbackMessage = "Máy chủ chưa mở cổng tiếp nhận báo cáo sự cố (/api/v1/feedback/bug-report). Vui lòng thử lại sau khi backend được cập nhật."
            } else {
                feedbackMessage = formatted
            }
        }
    }
}

// MARK: - Data & Display Quality Settings Sheet

struct DataQualitySettingsSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    @State private var selectedQuality: String = "auto"

    var body: some View {
        NavigationStack {
            List {
                Section("Chất lượng ảnh & Video khi tải") {
                    qualityOption(id: "auto", title: "Tự động theo mạng (Khuyên dùng)", subtitle: "Wi-Fi nét cao, 4G/5G tiết kiệm dung lượng")
                    qualityOption(id: "high", title: "Luôn sắc nét (1080p)", subtitle: "Ưu tiên chất lượng tối đa")
                    qualityOption(id: "data_saver", title: "Tiết kiệm dữ liệu", subtitle: "Giảm dung lượng tải ảnh & video")
                }
            }
            .navigationTitle("Chất lượng hiển thị")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
            .onAppear {
                selectedQuality = engineManager.getAppSetting(key: "ios_media_quality") ?? "auto"
            }
        }
    }

    private func qualityOption(id: String, title: String, subtitle: String) -> some View {
        Button {
            selectedQuality = id
            engineManager.setAppSetting(key: "ios_media_quality", value: id)
            HapticFeedback.light()
        } label: {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                    Text(subtitle)
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                Spacer()
                if selectedQuality == id {
                    Image(systemName: "checkmark.circle.fill")
                        .foregroundColor(AppPalette.primary)
                }
            }
        }
    }
}

private struct ProfileBottomRoundedShape: Shape {
    var radius: CGFloat = 18

    func path(in rect: CGRect) -> Path {
        let path = UIBezierPath(
            roundedRect: rect,
            byRoundingCorners: [.bottomLeft, .bottomRight],
            cornerRadii: CGSize(width: radius, height: radius)
        )
        return Path(path.cgPath)
    }
}

