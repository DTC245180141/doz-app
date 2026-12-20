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

    func uploadAvatar(data: Data, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isUploadingMedia else { return }
        isUploadingMedia = true
        bannerText = nil
        defer { isUploadingMedia = false }

        do {
            let compressed = LocalMediaProcessor.compressImageForUpload(data: data, maxDimension: 720) ?? data
            _ = try await engine.uploadAvatarBytes(imageBytes: compressed)
            await refreshMyProfile(using: engineManager)
            HapticFeedback.success()
            bannerIsError = false
            bannerText = "Đã cập nhật ảnh đại diện mới."
        } catch {
            HapticFeedback.error()
            bannerIsError = true
            bannerText = EngineManager.formatCoreError(error)
        }
    }

    func uploadCover(data: Data, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isUploadingMedia else { return }
        isUploadingMedia = true
        bannerText = nil
        defer { isUploadingMedia = false }

        do {
            let compressed = LocalMediaProcessor.compressImageForUpload(data: data, maxDimension: 1280) ?? data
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
    @Binding var openCccdOnAppear: Bool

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

    @State private var phoneInput: String = ""
    @State private var emailInput: String = ""
    @State private var contactFeedback: String?
    @State private var contactFeedbackIsError: Bool = false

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
        ScrollView {
            VStack(spacing: 16) {
                profileHeaderCard

                if let banner = vm.bannerText, !banner.isEmpty {
                    Text(banner)
                        .font(.caption.weight(.medium))
                        .foregroundColor(vm.bannerIsError ? AppPalette.danger : AppPalette.success)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(vm.bannerIsError ? AppPalette.dangerSoft : AppPalette.successSoft)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                if let lockBanner = sensitiveChangeLockMessage {
                    HStack(alignment: .top, spacing: 8) {
                        Image(systemName: "shield.slash.fill")
                            .foregroundColor(AppPalette.danger)
                        Text(lockBanner)
                            .font(.caption)
                            .foregroundColor(AppPalette.danger)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(12)
                    .background(AppPalette.dangerSoft)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                profileStatsAndTabsCard
                contactMetadataCard
                cccdVerificationCard
                securitySettingsCard
                cryptoAndDeviceInfoCard
                logoutButton
            }
            .padding(.horizontal, layoutMetrics.horizontalPadding)
            .padding(.top, 12)
            .padding(.bottom, layoutMetrics.bottomTabBarClearance)
            .frame(maxWidth: .infinity)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .refreshable {
            await vm.refreshMyProfile(using: engineManager)
            await loadExtendedProfileData()
        }
        .task {
            if engineManager.currentProfile == nil {
                await vm.refreshMyProfile(using: engineManager)
            } else {
                await engineManager.fetchHandleMetadata()
            }
            await loadExtendedProfileData()
            if openCccdOnAppear {
                openCccdOnAppear = false
                showCccdSheet = true
            }
        }
        .onChange(of: openCccdOnAppear) { shouldOpen in
            if shouldOpen {
                openCccdOnAppear = false
                showCccdSheet = true
            }
        }
        .onChange(of: pickedAvatarItem) { newItem in
            guard let newItem else { return }
            Task {
                if let data = try? await newItem.loadTransferable(type: Data.self),
                   let uiImage = UIImage(data: data) {
                    pendingAvatarCrop = PendingAvatarCrop(image: uiImage)
                }
                pickedAvatarItem = nil
            }
        }
        .sheet(item: $pendingAvatarCrop) { payload in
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
                    Task {
                        await vm.uploadAvatar(data: jpegData, using: engineManager)
                        pendingAvatarCrop = nil
                    }
                }
            )
        }
        .onChange(of: pickedCoverItem) { newItem in
            guard let newItem else { return }
            Task {
                if let data = try? await newItem.loadTransferable(type: Data.self) {
                    await vm.uploadCover(data: data, using: engineManager)
                }
                pickedCoverItem = nil
            }
        }
        .sheet(isPresented: $showCccdSheet) {
            CccdVerificationSheet(
                onVerified: { msg in
                    vm.bannerIsError = false
                    vm.bannerText = msg
                    if let current = engineManager.currentProfile {
                        let optimistic = UserProfileRecord(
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
                            isVerifiedRealUser: true,
                            isPrivate: current.isPrivate,
                            lastSeenAt: current.lastSeenAt,
                            createdAt: current.createdAt
                        )
                        engineManager.currentProfile = optimistic
                        engineManager.syncCurrentAccountSlot(profile: optimistic)
                    }
                    Task { await vm.refreshMyProfile(using: engineManager) }
                }
            )
            .environmentObject(engineManager)
        }
        .sheet(isPresented: $showRevokeCccdSheet) {
            RevokeCccdSheet(
                onRevoked: { msg in
                    vm.bannerIsError = false
                    vm.bannerText = msg
                    if let current = engineManager.currentProfile {
                        let optimistic = UserProfileRecord(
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
                            isVerifiedRealUser: false,
                            isPrivate: current.isPrivate,
                            lastSeenAt: current.lastSeenAt,
                            createdAt: current.createdAt
                        )
                        engineManager.currentProfile = optimistic
                        engineManager.syncCurrentAccountSlot(profile: optimistic)
                    }
                    Task { await vm.refreshMyProfile(using: engineManager) }
                }
            )
            .environmentObject(engineManager)
        }
        .sheet(isPresented: $showAppInfoSheet) {
            AppInfoSheetView()
                .environmentObject(engineManager)
        }
        .sheet(isPresented: $showEditProfileSheet) {
            EditProfileSheet(
                initialProfile: profile,
                onSaved: { updated in
                    engineManager.currentProfile = updated
                    engineManager.syncCurrentAccountSlot(profile: updated)
                    vm.bannerIsError = false
                    vm.bannerText = "Đã lưu thay đổi hồ sơ."
                }
            )
            .environmentObject(engineManager)
        }
        .sheet(isPresented: $showChangeHandleSheet) {
            ChangeHandleSheet(
                currentHandle: resolvedPublicHandle,
                onUpdated: { (newHandle: String) in
                    vm.bannerIsError = false
                    let handleDisplay: String = newHandle
                    vm.bannerText = "Đã cập nhật @handle công khai thành @" + handleDisplay + "."
                }
            )
            .environmentObject(engineManager)
        }
        .sheet(isPresented: $showAccountSwitcherSheet) {
            AccountSwitcherSheet(
                onNotice: { msg, isErr in
                    vm.bannerIsError = isErr
                    vm.bannerText = msg
                }
            )
            .environmentObject(engineManager)
        }
        .sheet(isPresented: $showChangePasswordSheet) {
            ChangePasswordSheet(
                onChanged: {
                    vm.bannerIsError = false
                    vm.bannerText = "Đã đổi mật khẩu tài khoản thành công."
                }
            )
            .environmentObject(engineManager)
        }
        .sheet(isPresented: $showMyQrSheet) {
            myQrInviteSheetContent
        }
        .navigationDestination(isPresented: $showPublicSelfProfile) {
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
        .navigationDestination(isPresented: $showSavedAndLiked) {
            SavedAndLikedView()
                .environmentObject(engineManager)
                .toolbar(.visible, for: .navigationBar)
                .toolbar(.hidden, for: .tabBar)
        }
        .navigationDestination(isPresented: Binding(
            get: { activeChatTarget != nil },
            set: { if !$0 { activeChatTarget = nil } }
        )) {
            if let target = activeChatTarget {
                ChatThreadView(target: target)
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
        }
        .alert("Đăng xuất khỏi Meyin?", isPresented: $showLogoutConfirm) {
            logoutConfirmAlertActions
        } message: {
            Text("Chọn lưu tài khoản để đăng nhập nhanh 1 chạm lần sau, hoặc đăng xuất hẳn khỏi thiết bị này.")
        }
        .sheet(isPresented: $showStoryArchiveSheet) {
            StoryArchiveSheetView {
                Task { await loadExtendedProfileData() }
            }
            .environmentObject(engineManager)
            .environmentObject(layoutMetrics)
        }
        .sheet(isPresented: $showE2eeKeysSheet) {
            E2eeKeyManagementSheet()
                .environmentObject(engineManager)
        }
        .sheet(isPresented: $showActiveDevicesSheet) {
            ActiveSessionsSheetView()
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
        }
        .sheet(isPresented: $showProSellerSheet) {
            ProSellerApplySheetView(currentTier: proSellerTier) { nextTier in
                proSellerTier = nextTier
                vm.bannerIsError = false
                vm.bannerText = "Đã gửi hồ sơ đăng ký Bán chuyên Meyin!"
            }
            .environmentObject(engineManager)
        }
        .sheet(isPresented: $showBugReportSheet) {
            BugReportSheetView()
                .environmentObject(engineManager)
        }
        .sheet(isPresented: $showDataQualitySheet) {
            DataQualitySettingsSheetView()
                .environmentObject(engineManager)
        }
        .alert("Bảo vệ thiết bị mới", isPresented: $showSensitiveLockAlert) {
            Button("Đã hiểu", role: .cancel) {}
        } message: {
            Text(verbatim: sensitiveChangeLockText)
        }
        .sheet(item: selectedProfilePostBinding) { box in
            CommentsSheetView(post: box.record) { newCount in
                updateProfilePostCommentCount(postId: box.record.id, newCount: newCount)
            }
            .environmentObject(engineManager)
        }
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

    // MARK: - Profile Header Card

    private var profileHeaderCard: some View {
        VStack(spacing: 0) {
            ZStack(alignment: .topTrailing) {
                if let cover = profile?.coverUrl, !cover.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    ProtectedAsyncImage(urlOrPath: cover, contentMode: .fill)
                        .frame(maxWidth: .infinity)
                        .frame(height: 120)
                        .clipped()
                } else {
                    Rectangle()
                        .fill(AppPalette.primarySoft)
                        .frame(maxWidth: .infinity)
                        .frame(height: 120)
                }

                PhotosPicker(selection: $pickedCoverItem, matching: .images) {
                    Label("Ảnh bìa", systemImage: "camera.fill")
                        .font(.caption2.weight(.semibold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(Color.black.opacity(0.68))
                        .clipShape(Capsule())
                }
                .padding(10)
                .disabled(vm.isUploadingMedia)
            }

            VStack(spacing: 10) {
                ZStack(alignment: .bottomTrailing) {
                    AvatarCircleView(
                        avatarUrl: profile?.avatarUrl,
                        displayName: resolvedDisplayName,
                        size: 80
                    )
                    .overlay(Circle().stroke(AppPalette.surface, lineWidth: 3))

                    PhotosPicker(selection: $pickedAvatarItem, matching: .images) {
                        Image(systemName: "camera.fill")
                            .font(.caption2.bold())
                            .foregroundColor(.white)
                            .frame(width: 26, height: 26)
                            .background(AppPalette.primary)
                            .clipShape(Circle())
                            .overlay(Circle().stroke(AppPalette.surface, lineWidth: 2))
                    }
                    .disabled(vm.isUploadingMedia)
                }
                .offset(y: -36)
                .padding(.bottom, -30)

                HStack(spacing: 6) {
                    Text(resolvedDisplayName)
                        .font(.title3.bold())
                        .foregroundColor(AppPalette.textPrimary)
                    if profile?.isVerifiedRealUser == true {
                        VerifiedRealUserStarBadge(compact: false)
                    }
                }

                if !resolvedPublicHandle.isEmpty {
                    HStack(spacing: 8) {
                        Text("@\(resolvedPublicHandle)")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(AppPalette.primary)

                        Button {
                            UIPasteboard.general.string = "@\(resolvedPublicHandle)"
                            HapticFeedback.success()
                            vm.bannerIsError = false
                            vm.bannerText = "Đã sao chép @\(resolvedPublicHandle)."
                        } label: {
                            Image(systemName: "doc.on.doc")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                                .padding(6)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Sao chép @handle")

                        Button {
                            HapticFeedback.light()
                            if isSensitiveChangeLocked {
                                showSensitiveLockAlert = true
                            } else {
                                showChangeHandleSheet = true
                            }
                        } label: {
                            Label("Đổi @handle", systemImage: isSensitiveChangeLocked ? "lock.fill" : "pencil")
                                .font(.caption2.weight(.semibold))
                                .foregroundColor(isSensitiveChangeLocked ? AppPalette.warning : AppPalette.primary)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 4)
                                .background(isSensitiveChangeLocked ? AppPalette.warningSoft : AppPalette.primarySoft)
                                .clipShape(Capsule())
                                .contentShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }

                if profile?.isVerifiedRealUser == true {
                    HStack(spacing: 5) {
                        VerifiedRealUserStarBadge(compact: true)
                        Text("Người dùng thực (Đã xác thực CCCD)")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(Color(red: 0.08, green: 0.52, blue: 0.78))
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 5)
                    .background(Color(red: 0.22, green: 0.74, blue: 0.97).opacity(0.14))
                    .clipShape(Capsule())
                }

                if let bio = profile?.bio, !bio.isEmpty {
                    Text(bio)
                        .font(.footnote)
                        .foregroundColor(AppPalette.textSecondary)
                        .multilineTextAlignment(.center)
                }

                HStack(spacing: layoutMetrics.isCompact ? 6 : 8) {
                    Button {
                        HapticFeedback.light()
                        showEditProfileSheet = true
                    } label: {
                        VStack(spacing: 4) {
                            Image(systemName: "pencil")
                                .font(.caption.weight(.bold))
                            Text("Sửa hồ sơ")
                                .font(.caption2.weight(.semibold))
                                .lineLimit(1)
                                .minimumScaleFactor(0.78)
                        }
                        .foregroundColor(AppPalette.primary)
                        .frame(maxWidth: .infinity)
                        .padding(.horizontal, 4)
                        .padding(.vertical, 9)
                        .background(AppPalette.primarySoft)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        .contentShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                    .buttonStyle(.plain)

                    Button {
                        HapticFeedback.light()
                        showMyQrSheet = true
                    } label: {
                        VStack(spacing: 4) {
                            Image(systemName: "qrcode")
                                .font(.caption.weight(.bold))
                            Text("QR cá nhân")
                                .font(.caption2.weight(.semibold))
                                .lineLimit(1)
                                .minimumScaleFactor(0.78)
                        }
                        .foregroundColor(AppPalette.textPrimary)
                        .frame(maxWidth: .infinity)
                        .padding(.horizontal, 4)
                        .padding(.vertical, 9)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        .contentShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                    .buttonStyle(.plain)

                    Button {
                        HapticFeedback.light()
                        showPublicSelfProfile = true
                    } label: {
                        VStack(spacing: 4) {
                            Image(systemName: "person.crop.rectangle")
                                .font(.caption.weight(.bold))
                            Text("Công khai")
                                .font(.caption2.weight(.semibold))
                                .lineLimit(1)
                                .minimumScaleFactor(0.78)
                        }
                        .foregroundColor(AppPalette.textPrimary)
                        .frame(maxWidth: .infinity)
                        .padding(.horizontal, 4)
                        .padding(.vertical, 9)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        .contentShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
                .padding(.top, 4)
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 16)
        }
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
        )
    }

    // MARK: - CCCD Verification Card

    private var cccdVerificationCard: some View {
        let verified = profile?.isVerifiedRealUser == true
        return VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .center, spacing: 8) {
                VerifiedRealUserStarBadge(compact: false)
                    .frame(width: 22, height: 22, alignment: .center)
                Text("Định danh CCCD — Người dùng thực")
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(2)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 6)
                Text(verified ? "Đã xác thực" : "Chưa xác thực")
                    .font(.caption2.weight(.bold))
                    .foregroundColor(verified ? AppPalette.success : AppPalette.warning)
                    .lineLimit(1)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(verified ? AppPalette.successSoft : AppPalette.warningSoft)
                    .clipShape(Capsule())
                    .fixedSize(horizontal: true, vertical: false)
            }

            Text(
                verified
                    ? "Tài khoản của bạn đã nhận huy hiệu ngôi sao xanh \"Người dùng thực\" và có quyền đăng bán trên DoZ Marketplace."
                    : "Quét mã QR trên CCCD gắn chip hoặc nhập 12 chữ số CCCD (kiểm tra cục bộ ngay trên RAM bằng Rust Core) để nhận huy hiệu ngôi sao xanh \"Người dùng thực\"."
            )
            .font(.caption)
            .foregroundColor(AppPalette.textSecondary)

            if verified {
                Button {
                    HapticFeedback.light()
                    showRevokeCccdSheet = true
                } label: {
                    Text("Gỡ / Đổi liên kết CCCD")
                }
                .buttonStyle(SolidSecondaryButtonStyle())
                .disabled(isSensitiveChangeLocked)
            } else {
                Button {
                    HapticFeedback.light()
                    showCccdSheet = true
                } label: {
                    Label("Xác thực CCCD ngay", systemImage: "checkmark.shield.fill")
                }
                .buttonStyle(SolidPrimaryButtonStyle())
            }
        }
        .solidCard()
    }

    // MARK: - Security & Privacy Settings Card

    private var securitySettingsCard: some View {
        let bioKind = engineManager.keychain.availableBiometricKind()
        let isBioEnrolled = engineManager.isBiometricEnrolledForCurrentUser()
        let pinEnabled = engineManager.pinSecurityState?.pinEnabled == true
        let pinBioUnlock = engineManager.pinSecurityState?.biometricEnabled == true

        return VStack(alignment: .leading, spacing: 12) {
            Text("Bảo mật, Quyền riêng tư & Tiện ích")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            Button {
                HapticFeedback.light()
                showAccountSwitcherSheet = true
            } label: {
                HStack {
                    Label("Chuyển đổi tài khoản nhanh", systemImage: "person.2.fill")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Text("\(engineManager.savedQuickAccounts.count)/\(KeychainStore.maxSavedAccountSlots)")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.primary)
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }

            Divider()

            Button {
                HapticFeedback.light()
                showChangeHandleSheet = true
            } label: {
                HStack {
                    Label("Đổi @handle công khai", systemImage: "at")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    if !resolvedPublicHandle.isEmpty {
                        Text("@\(resolvedPublicHandle)")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(AppPalette.textSecondary)
                            .lineLimit(1)
                    }
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }
            .disabled(isSensitiveChangeLocked)

            Divider()

            Button {
                HapticFeedback.light()
                onOpenPinSettings()
            } label: {
                HStack {
                    Label("Đổi / Cài đặt mã PIN ứng dụng", systemImage: "lock.fill")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Text(pinEnabled ? "Đang bật" : "Chưa bật")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(pinEnabled ? AppPalette.success : AppPalette.textSecondary)
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }

            if pinEnabled {
                Divider()
                Button {
                    HapticFeedback.medium()
                    engineManager.lockAppNow()
                } label: {
                    HStack {
                        Label("Khóa ứng dụng ngay lập tức", systemImage: "lock.rotation")
                            .font(.subheadline)
                            .foregroundColor(AppPalette.primary)
                        Spacer()
                    }
                    .padding(.vertical, 3)
                }

                if bioKind != .none {
                    Divider()
                    Toggle(isOn: Binding(
                        get: { pinBioUnlock },
                        set: { nextVal in
                            do {
                                try engineManager.setBiometricUnlockEnabled(nextVal)
                                HapticFeedback.success()
                                vm.bannerIsError = false
                                vm.bannerText = nextVal
                                    ? "Đã bật mở khóa PIN bằng \(bioKind.displayName)."
                                    : "Đã tắt mở khóa PIN bằng \(bioKind.displayName)."
                            } catch {
                                HapticFeedback.error()
                                vm.bannerIsError = true
                                vm.bannerText = EngineManager.formatCoreError(error)
                            }
                        }
                    )) {
                        Label("Mở khóa app bằng \(bioKind.displayName)", systemImage: bioKind.systemImageName)
                            .font(.subheadline)
                    }
                    .tint(AppPalette.primary)
                }
            }

            if bioKind != .none {
                Divider()
                Toggle(isOn: Binding(
                    get: { isBioEnrolled },
                    set: { _ in
                        Task {
                            await vm.toggleBiometricQuickLogin(
                                currentlyEnrolled: isBioEnrolled,
                                using: engineManager
                            )
                        }
                    }
                )) {
                    Label("Đăng nhập nhanh bằng \(bioKind.displayName)", systemImage: bioKind.systemImageName)
                        .font(.subheadline)
                }
                .tint(AppPalette.primary)
                .disabled(vm.isUpdatingBiometric)
            }

            Divider()

            Toggle(isOn: Binding(
                get: { profile?.isPrivate == true },
                set: { nextVal in
                    Task { await vm.updatePrivacy(nextVal, using: engineManager) }
                }
            )) {
                Label("Tài khoản riêng tư", systemImage: "eye.slash.fill")
                    .font(.subheadline)
            }
            .tint(AppPalette.primary)
            .disabled(vm.isUpdatingPrivacy)

            Divider()

            Button {
                HapticFeedback.light()
                showChangePasswordSheet = true
            } label: {
                HStack {
                    Label("Đổi mật khẩu tài khoản", systemImage: "key.fill")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }
            .disabled(isSensitiveChangeLocked)

            Divider()

            Button {
                HapticFeedback.light()
                showStoryArchiveSheet = true
            } label: {
                HStack {
                    Label("Kho lưu trữ Story", systemImage: "clock.arrow.circlepath")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }

            Divider()

            Button {
                HapticFeedback.light()
                showSavedAndLiked = true
            } label: {
                HStack {
                    Label("Bài viết Đã lưu & Đã thích", systemImage: "bookmark.fill")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }

            Divider()

            Button {
                HapticFeedback.light()
                showE2eeKeysSheet = true
            } label: {
                HStack {
                    Label("Sao lưu & khôi phục khóa E2EE", systemImage: "lock.shield.fill")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }

            Divider()

            Button {
                HapticFeedback.light()
                onOpenCloudStorage()
            } label: {
                HStack {
                    Label("Sao lưu tin nhắn lên Cloud", systemImage: "icloud.and.arrow.up.fill")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }

            Divider()

            Button {
                HapticFeedback.light()
                showActiveDevicesSheet = true
            } label: {
                HStack {
                    Label("Thiết bị đang đăng nhập", systemImage: "iphone.and.arrow.forward")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }

            Divider()

            Button {
                HapticFeedback.light()
                if profile?.isVerifiedRealUser == true {
                    showProSellerSheet = true
                } else {
                    showCccdSheet = true
                }
            } label: {
                HStack {
                    Label(
                        proSellerTier == "pro"
                            ? "Tài khoản Bán chuyên (Pro)"
                            : (proSellerTier == "pending_pro" ? "Đang duyệt Bán chuyên" : "Đăng ký Bán chuyên"),
                        systemImage: "storefront.fill"
                    )
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }

            Divider()

            Button {
                HapticFeedback.light()
                showDataQualitySheet = true
            } label: {
                HStack {
                    Label("Chất lượng hiển thị & Dữ liệu", systemImage: "slider.horizontal.3")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }

            Divider()

            Button {
                HapticFeedback.light()
                onOpenCouple()
            } label: {
                HStack {
                    Label("Không gian Couple & Kỷ niệm", systemImage: "heart.fill")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.primary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }

            Divider()

            Button {
                HapticFeedback.light()
                showBugReportSheet = true
            } label: {
                HStack {
                    Label("Liên hệ & Báo cáo sự cố", systemImage: "ladybug.fill")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }

            Divider()

            Button {
                HapticFeedback.light()
                ImageMemoryCache.shared.clearAll()
                URLCache.shared.removeAllCachedResponses()
                HapticFeedback.success()
                vm.bannerIsError = false
                vm.bannerText = "Đã dọn sạch bộ nhớ đệm ảnh & dữ liệu tạm."
            } label: {
                HStack {
                    Label("Dọn bộ nhớ đệm (Cache)", systemImage: "trash.circle.fill")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }

            Divider()

            Button {
                HapticFeedback.light()
                showAppInfoSheet = true
            } label: {
                HStack {
                    Label("Thông tin ứng dụng", systemImage: "info.circle.fill")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.vertical, 3)
            }
        }
        .solidCard()
    }

    // MARK: - X25519 Public Key & Device ID Card

    private var cryptoAndDeviceInfoCard: some View {
        let status = engineManager.coreStatus
        let fingerprint = engineManager.engine?.getE2eeKeyFingerprint() ?? ""

        return VStack(alignment: .leading, spacing: 10) {
            Label("Khóa công khai E2EE & Thiết bị", systemImage: "lock.shield.fill")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            LabeledContent("Thiết bị", value: layoutMetrics.deviceModelName)
                .font(.caption)
            LabeledContent("Mã phần cứng", value: layoutMetrics.machineIdentifier.isEmpty ? "Không xác định" : layoutMetrics.machineIdentifier)
                .font(.caption)
            LabeledContent("Khung hiển thị", value: layoutMetrics.resolutionSummary)
                .font(.caption)

            Divider()

            if let status {
                copyableInfoRow(label: "Device ID", value: status.deviceId)
                Divider()
                copyableInfoRow(label: "Khóa công khai X25519", value: status.publicKeyX25519)
                if !fingerprint.isEmpty {
                    Divider()
                    copyableInfoRow(label: "Dấu vân tay E2EE", value: fingerprint)
                }
                Divider()
                LabeledContent("Core Version", value: status.coreVersion)
                    .font(.caption)
                LabeledContent("API Base URL", value: status.apiBaseUrl)
                    .font(.caption)
                    .lineLimit(1)
                    .truncationMode(.middle)
            } else {
                Text("Chưa đọc được trạng thái Rust Core.")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
        }
        .solidCard(padding: layoutMetrics.cardPadding)
    }

    private func copyableInfoRow(label: String, value: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(label)
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textSecondary)
                Spacer()
                Button {
                    UIPasteboard.general.string = value
                    HapticFeedback.success()
                    vm.bannerIsError = false
                    vm.bannerText = "Đã sao chép \(label)."
                } label: {
                    Label("Sao chép", systemImage: "doc.on.doc")
                        .font(.caption2.weight(.semibold))
                        .foregroundColor(AppPalette.primary)
                }
            }
            Text(value)
                .font(.caption.monospaced())
                .foregroundColor(AppPalette.textPrimary)
                .lineLimit(3)
                .textSelection(.enabled)
        }
    }

    private var logoutButton: some View {
        Button(role: .destructive) {
            HapticFeedback.light()
            showLogoutConfirm = true
        } label: {
            Label("Đăng xuất sạch sẽ", systemImage: "rectangle.portrait.and.arrow.right")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.danger)
                .frame(maxWidth: .infinity)
                .frame(height: 48)
                .background(AppPalette.dangerSoft)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
    }

    // MARK: - Sensitive Lock, Stats Tabs & Contact Metadata Helpers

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

    private var profileStatsAndTabsCard: some View {
        let publicPosts = myPosts.filter {
            $0.visibility.caseInsensitiveCompare("COUPLE") != .orderedSame
        }
        let couplePosts = myPosts.filter {
            $0.visibility.caseInsensitiveCompare("COUPLE") == .orderedSame
        }

        return VStack(spacing: 12) {
            HStack {
                statPill(value: "\(myPosts.count)", label: "Bài đăng")
                Divider().frame(height: 26)
                statPill(value: "\(friendsCount)", label: "Bạn bè")
                Divider().frame(height: 26)
                statPill(value: "\(likedPosts.count)", label: "Đã thích")
            }
            .padding(.vertical, 4)

            Picker("Nội dung cá nhân", selection: $selectedContentTab) {
                Image(systemName: "square.grid.2x2.fill").tag(0)
                Image(systemName: "bag.fill").tag(1)
                Image(systemName: "heart.circle.fill").tag(2)
                Image(systemName: "bookmark.fill").tag(3)
                Image(systemName: "heart.fill").tag(4)
            }
            .pickerStyle(.segmented)

            switch selectedContentTab {
            case 0:
                compactPostList(publicPosts, emptyText: "Chưa có bài đăng công khai nào.")
            case 1:
                if myMarketItems.isEmpty {
                    Text("Chưa có sản phẩm nào trong cửa hàng.")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .padding(.vertical, 12)
                } else {
                    ForEach(myMarketItems.prefix(6)) { item in
                        HStack(spacing: 10) {
                            if let thumb = item.mediaUrls.first {
                                ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                                    .frame(width: 44, height: 44)
                                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                            }
                            VStack(alignment: .leading, spacing: 2) {
                                Text(item.title)
                                    .font(.caption.weight(.bold))
                                    .lineLimit(1)
                                Text(MarketCategoryOption.formatVndPrice(item.price))
                                    .font(.caption2.weight(.heavy))
                                    .foregroundColor(AppPalette.primary)
                            }
                            Spacer()
                        }
                        .padding(8)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                }
            case 2:
                compactPostList(couplePosts, emptyText: "Chưa có bài viết Couple nào.")
            case 3:
                compactPostList(savedPosts, emptyText: "Chưa có nội dung đã lưu.")
            default:
                compactPostList(likedPosts, emptyText: "Chưa có nội dung đã thích.")
            }
        }
        .solidCard()
    }

    private func statPill(value: String, label: String) -> some View {
        VStack(spacing: 2) {
            Text(value)
                .font(.headline.bold())
                .foregroundColor(AppPalette.textPrimary)
            Text(label)
                .font(.caption2)
                .foregroundColor(AppPalette.textSecondary)
        }
        .frame(maxWidth: .infinity)
    }

    @ViewBuilder
    private func compactPostList(_ list: [FeedPostRecord], emptyText: String) -> some View {
        if list.isEmpty {
            Text(emptyText)
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
                .padding(.vertical, 12)
        } else {
            VStack(spacing: 8) {
                ForEach(list.prefix(6), id: \.id) { post in
                    Button {
                        HapticFeedback.light()
                        selectedProfilePost = post
                    } label: {
                        HStack(spacing: 10) {
                            if let thumb = post.videoThumbnailUrl ?? post.imageUrls.first {
                                ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                                    .frame(width: 44, height: 44)
                                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                            } else {
                                ZStack {
                                    RoundedRectangle(cornerRadius: 8, style: .continuous)
                                        .fill(AppPalette.primarySoft)
                                        .frame(width: 44, height: 44)
                                    Image(systemName: "text.quote")
                                        .foregroundColor(AppPalette.primary)
                                }
                            }
                            VStack(alignment: .leading, spacing: 2) {
                                Text(post.content.isEmpty ? "Bài đăng đa phương tiện" : post.content)
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(AppPalette.textPrimary)
                                    .lineLimit(2)
                                    .multilineTextAlignment(.leading)
                                Text("\(post.likesCount) thích · \(post.commentsCount) bình luận")
                                    .font(.caption2)
                                    .foregroundColor(AppPalette.textSecondary)
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.caption2.weight(.semibold))
                                .foregroundColor(AppPalette.textSecondary)
                        }
                        .padding(8)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        .contentShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private var contactMetadataCard: some View {
        let trimmedPhone = phoneInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedEmail = emailInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let phoneResult = Self.validateInternationalPhone(trimmedPhone)
        let emailResult = Self.validateStrictEmail(trimmedEmail)
        let hasAnyInput = !trimmedPhone.isEmpty || !trimmedEmail.isEmpty
        let canSave = hasAnyInput && phoneResult.isValid && emailResult.isValid

        return VStack(alignment: .leading, spacing: 10) {
            Label("Thông tin liên hệ cục bộ", systemImage: "person.text.rectangle.fill")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            TextField("Số điện thoại (+84..., 0084..., 0...)", text: $phoneInput)
                .keyboardType(.phonePad)
                .onChange(of: phoneInput) { _ in
                    contactFeedback = nil
                }
                .padding(10)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

            if !trimmedPhone.isEmpty {
                if let err = phoneResult.error {
                    Text(err)
                        .font(.caption2)
                        .foregroundColor(AppPalette.danger)
                } else if let hint = phoneResult.countryHint {
                    Text("Nhận diện: \(hint) · Chuẩn hóa: \(phoneResult.normalized)")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                }
            }

            TextField("Email liên hệ", text: $emailInput)
                .keyboardType(.emailAddress)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .onChange(of: emailInput) { _ in
                    contactFeedback = nil
                }
                .padding(10)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

            if !trimmedEmail.isEmpty, let err = emailResult.error {
                Text(err)
                    .font(.caption2)
                    .foregroundColor(AppPalette.danger)
            }

            if let contactFeedback, !contactFeedback.isEmpty {
                Text(contactFeedback)
                    .font(.caption)
                    .foregroundColor(contactFeedbackIsError ? AppPalette.danger : AppPalette.success)
            }

            Button {
                guard hasAnyInput else {
                    contactFeedbackIsError = true
                    contactFeedback = "Vui lòng nhập Số điện thoại hoặc Email liên hệ."
                    HapticFeedback.error()
                    return
                }
                guard phoneResult.isValid && emailResult.isValid else {
                    contactFeedbackIsError = true
                    contactFeedback = phoneResult.error ?? emailResult.error ?? "Vui lòng kiểm tra lại định dạng Số điện thoại hoặc Email."
                    HapticFeedback.error()
                    return
                }
                guard let uid = profile?.id, !uid.isEmpty else { return }
                do {
                    let finalPhone = trimmedPhone.isEmpty ? "" : phoneResult.normalized
                    let saved = try engineManager.setUserContactMetadata(userId: uid, phone: finalPhone, email: trimmedEmail)
                    phoneInput = saved.phoneNumber
                    emailInput = saved.email
                    contactFeedbackIsError = false
                    contactFeedback = "Đã lưu thông tin liên hệ an toàn trên thiết bị!"
                    HapticFeedback.success()
                } catch {
                    contactFeedbackIsError = true
                    contactFeedback = EngineManager.formatCoreError(error)
                    HapticFeedback.error()
                }
            } label: {
                Text("Lưu thông tin liên hệ")
            }
            .buttonStyle(SolidSecondaryButtonStyle())
            .opacity(canSave ? 1.0 : 0.6)
        }
        .solidCard()
    }

    private static func validateStrictEmail(_ raw: String) -> (isValid: Bool, error: String?) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return (true, nil) }
        if trimmed.contains(where: { $0.isWhitespace }) {
            return (false, "Email không được chứa khoảng trắng.")
        }
        let pattern = #"^[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,24}$"#
        let regex = try? NSRegularExpression(pattern: pattern)
        let range = NSRange(trimmed.startIndex..<trimmed.endIndex, in: trimmed)
        let matched = regex?.firstMatch(in: trimmed, options: [], range: range) != nil
        if !matched || trimmed.contains("..") {
            return (false, "Email không hợp lệ (ví dụ: ten@domain.com, .vn, .tech).")
        }
        return (true, nil)
    }

    private static func validateInternationalPhone(_ raw: String) -> (isValid: Bool, normalized: String, countryHint: String?, error: String?) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return (true, "", nil, nil) }

        let allowedChars = CharacterSet(charactersIn: "+0123456789 -().")
        if trimmed.unicodeScalars.contains(where: { !allowedChars.contains($0) }) {
            return (false, "", nil, "Số điện thoại chỉ được chứa chữ số, dấu +, -, (), khoảng trắng.")
        }

        var cleaned = trimmed.filter { $0.isNumber || $0 == "+" }
        if cleaned.hasPrefix("00") {
            cleaned = "+" + cleaned.dropFirst(2)
        } else if cleaned.hasPrefix("0") {
            cleaned = "+84" + cleaned.dropFirst()
        } else if !cleaned.hasPrefix("+") {
            return (false, "", nil, "Vui lòng nhập tiền tố quốc tế (+84, 0084) hoặc bắt đầu bằng 0.")
        }

        let digitsOnly = cleaned.dropFirst()
        if digitsOnly.isEmpty || digitsOnly.contains("+") {
            return (false, "", nil, "Định dạng mã quốc gia không hợp lệ.")
        }

        let rules: [(code: String, name: String, minLen: Int, maxLen: Int)] = [
            ("84", "Việt Nam (+84)", 9, 10),
            ("1", "Hoa Kỳ / Canada (+1)", 10, 10),
            ("44", "Anh (+44)", 9, 10),
            ("81", "Nhật Bản (+81)", 9, 10),
            ("82", "Hàn Quốc (+82)", 9, 10),
            ("86", "Trung Quốc (+86)", 10, 11),
            ("65", "Singapore (+65)", 8, 8),
            ("66", "Thái Lan (+66)", 8, 9),
            ("61", "Úc (+61)", 9, 9),
            ("33", "Pháp (+33)", 9, 9),
            ("49", "Đức (+49)", 7, 12),
            ("60", "Malaysia (+60)", 9, 10),
            ("62", "Indonesia (+62)", 9, 12),
            ("63", "Philippines (+63)", 10, 10),
            ("886", "Đài Loan (+886)", 9, 9)
        ]

        if let rule = rules.first(where: { digitsOnly.hasPrefix($0.code) }) {
            let subscriberCount = digitsOnly.count - rule.code.count
            if subscriberCount < rule.minLen || subscriberCount > rule.maxLen {
                let lenText = rule.minLen == rule.maxLen ? "\(rule.minLen)" : "\(rule.minLen)–\(rule.maxLen)"
                return (false, cleaned, rule.name, "\(rule.name) cần \(lenText) chữ số sau mã vùng (hiện có \(subscriberCount)).")
            }
            return (true, cleaned, rule.name, nil)
        }

        if digitsOnly.count < 7 || digitsOnly.count > 15 {
            return (false, cleaned, nil, "Số điện thoại quốc tế (E.164) phải có từ 7 đến 15 chữ số.")
        }
        return (true, cleaned, "Quốc tế (E.164)", nil)
    }

    private func loadExtendedProfileData() async {
        guard let engine = engineManager.engine else { return }
        if let uid = engineManager.currentProfile?.id, !uid.isEmpty {
            if let meta = engineManager.getUserContactMetadata(userId: uid),
               phoneInput.isEmpty && emailInput.isEmpty {
                phoneInput = meta.phoneNumber
                emailInput = meta.email
            }
            if let pub = try? await engine.getPublicUserProfile(userId: uid) {
                myPosts = pub.posts
            }
        }
        friendsCount = (await engine.getFriendsByArea(areaFilter: nil)).count
        savedPosts = (try? await engineManager.fetchMyBookmarkedPosts()) ?? []
        likedPosts = (try? await engineManager.fetchMyLikedPosts()) ?? []

        if let resp = try? await engineManager.sendSignedJsonRequest(method: "GET", path: "/api/v1/market/items?mine=true&limit=20&offset=0"),
           let arr = resp["data"] as? [[String: Any]] {
            let myId = engineManager.currentProfile?.id ?? ""
            myMarketItems = arr.compactMap { MarketViewModel.parseMarketItem($0, myUserId: myId) }
        }
        if let proResp = try? await engineManager.sendSignedJsonRequest(method: "GET", path: "/api/v1/market/pro-seller/status"),
           let data = proResp["data"] as? [String: Any],
           let tier = data["seller_tier"] as? String {
            proSellerTier = tier.lowercased()
        }
    }
}

// MARK: - CCCD Verification Sheet (`parseCccdQr`, `validateManualCccd`, `verifyCccd`)

private struct CccdVerificationSheet: View {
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

                    Picker("Phương thức", selection: $mode) {
                        Text("Quét QR CCCD").tag(VerifyMode.qrScan)
                        Text("Nhập số CCCD").tag(VerifyMode.manual)
                    }
                    .pickerStyle(.segmented)
                    .onChange(of: mode) { _ in
                        parsedPreview = nil
                        errorMessage = nil
                    }

                    if mode == .qrScan {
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

                            Button("Kiểm tra chuỗi QR trên RAM") {
                                validateQrLocally(rawQrInput)
                            }
                            .buttonStyle(SolidSecondaryButtonStyle())
                            .disabled(rawQrInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                        .solidCard()
                    } else {
                        VStack(alignment: .leading, spacing: 10) {
                            TextField("Số CCCD (đúng 12 chữ số)", text: $manualNumber)
                                .keyboardType(.numberPad)
                                .padding(12)
                                .background(AppPalette.surfaceElevated)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                .onChange(of: manualNumber) { val in
                                    let digits = String(val.filter { $0.isNumber }.prefix(12))
                                    if digits != val { manualNumber = digits }
                                }

                            TextField("Năm sinh (tùy chọn, VD: 2001)", text: $manualBirthYear)
                                .keyboardType(.numberPad)
                                .padding(12)
                                .background(AppPalette.surfaceElevated)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                .onChange(of: manualBirthYear) { val in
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

                    if let preview = parsedPreview {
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
                        Task { await submitVerification() }
                    } label: {
                        HStack(spacing: 8) {
                            if isSubmitting {
                                MeyinLoadingView()
                                    .progressViewStyle(CircularProgressViewStyle(tint: .white))
                            }
                            Text(isSubmitting ? "Đang xác thực..." : "Gửi xác thực nhận ngôi sao xanh")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSubmitting || parsedPreview == nil))
                    .disabled(isSubmitting || parsedPreview == nil)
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

private struct AppInfoSheetView: View {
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

private struct RevokeCccdSheet: View {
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


private struct ChangeHandleSheet: View {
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
                    VStack(alignment: .leading, spacing: 10) {
                        Text("@handle hiển thị công khai")
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)

                        Text("@handle dùng để hiển thị trên hồ sơ, bài viết và tìm kiếm (3–15 ký tự: a-z, 0-9, _). Tên đăng nhập riêng tư của bạn vẫn giữ nguyên không thay đổi.")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)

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
                            Text("\(normalizedInput.count)/15")
                                .font(.caption2.monospacedDigit())
                                .foregroundColor(AppPalette.textSecondary)
                        }
                        .padding(12)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        Text("Giới hạn đổi @handle: tối đa 7 ngày một lần.")
                            .font(.caption2)
                            .foregroundColor(AppPalette.textSecondary)

                        if isCooldownActive, let formatted = nextAvailableFormatted {
                            HStack(spacing: 6) {
                                Image(systemName: "clock.fill")
                                    .foregroundColor(AppPalette.warning)
                                Text("Bạn có thể đổi lại @handle vào: \(formatted)")
                                    .font(.caption.weight(.medium))
                                    .foregroundColor(AppPalette.warning)
                            }
                            .padding(10)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(AppPalette.warningSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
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
                        Task { await submitHandle() }
                    } label: {
                        HStack(spacing: 8) {
                            if isSaving {
                                MeyinLoadingView()
                                    .progressViewStyle(CircularProgressViewStyle(tint: .white))
                            }
                            Text(isSaving ? "Đang cập nhật..." : "Lưu @handle mới")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: !isValidToSubmit))
                    .disabled(!isValidToSubmit)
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
                            let currentId = engineManager.currentProfile?.id ?? ""
                            let currentHandle = engineManager.publicHandle.isEmpty
                                ? (engineManager.currentProfile?.username ?? "")
                                : engineManager.publicHandle
                            let isCurrent = (!currentId.isEmpty && slot.userId.caseInsensitiveCompare(currentId) == .orderedSame) ||
                                (!currentHandle.isEmpty && slot.username.caseInsensitiveCompare(currentHandle) == .orderedSame)
                            let displayLabel = slot.displayName.isEmpty ? slot.username : slot.displayName

                            HStack(spacing: 12) {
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
                                                Text(displayLabel)
                                                    .font(.subheadline.weight(.semibold))
                                                    .foregroundColor(AppPalette.textPrimary)
                                                    .lineLimit(1)
                                                if slot.isVerifiedRealUser {
                                                    VerifiedRealUserStarBadge(compact: true)
                                                }
                                            }
                                            Text("@\(slot.username)" + (isCurrent ? " · Đang sử dụng" : " · Chạm để chuyển"))
                                                .font(.caption)
                                                .foregroundColor(isCurrent ? AppPalette.primary : AppPalette.textSecondary)
                                                .lineLimit(1)
                                        }
                                        Spacer()
                                    }
                                }
                                .disabled(isCurrent || isSwitching)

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
                            .padding(.horizontal, 12)
                            .padding(.vertical, 10)
                            .background(isCurrent ? AppPalette.primarySoft : AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 14, style: .continuous)
                                    .stroke(isCurrent ? AppPalette.primary : AppPalette.border.opacity(0.4), lineWidth: isCurrent ? 1.2 : 0.75)
                            )
                        }

                        Button {
                            guard canAddMore && !isSwitching else { return }
                            HapticFeedback.light()
                            dismiss()
                            engineManager.beginAddAnotherAccount()
                        } label: {
                            Label(
                                canAddMore
                                    ? "Thêm tài khoản (\(slots.count)/\(KeychainStore.maxSavedAccountSlots))"
                                    : "Đã đạt giới hạn 3/3 tài khoản",
                                systemImage: "plus.circle.fill"
                            )
                        }
                        .buttonStyle(SolidSecondaryButtonStyle())
                        .disabled(!canAddMore || isSwitching)

                        if !canAddMore {
                            Text("Thiết bị đã lưu tối đa 3/3 tài khoản. Hãy bấm nút X để xóa bớt trước khi thêm tài khoản mới.")
                                .font(.caption2)
                                .foregroundColor(AppPalette.danger)
                        }

                        if let localMessage, !localMessage.isEmpty {
                            Text(localMessage)
                                .font(.caption)
                                .foregroundColor(localIsError ? AppPalette.danger : AppPalette.primary)
                        }
                    }
                    .solidCard()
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


private struct ChangePasswordSheet: View {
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


struct PublicUserProfileView: View {
    @EnvironmentObject private var engineManager: EngineManager

    let userId: String
    let onOpenDirectChat: (ChatConversationTarget) -> Void

    @State private var profile: PublicUserProfileRecord?
    @State private var isLoading: Bool = true
    @State private var isMutatingRelation: Bool = false
    @State private var showCancelFriendConfirm: Bool = false
    @State private var showRemoveFriendConfirm: Bool = false
    @State private var lastMutationAt: Date = .distantPast
    @State private var errorMessage: String?
    @State private var statusFeedback: String?
    @State private var commentingPost: FeedPostRecord?
    @State private var sharingPostTarget: FeedPostRecord?
    @State private var reportingPostTarget: FeedPostRecord?
    @State private var viewerGalleryTarget: PostImageGalleryTarget?
    @State private var showReportSheet: Bool = false

    private struct PostImageGalleryTarget: Identifiable {
        let id = UUID()
        let urls: [String]
        let initialIndex: Int
    }

    private var relationUpper: String {
        (profile?.relationStatus ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
    }

    private var pendingDirectionUpper: String {
        (profile?.pendingDirection ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
    }

    private var canViewPrivateContent: Bool {
        guard let profile else { return false }
        if !profile.isPrivate { return true }
        return relationUpper == "SELF" || relationUpper == "FRIEND" || relationUpper == "ACCEPTED" || relationUpper == "PARTNER"
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                if isLoading && profile == nil {
                    VStack(spacing: 12) {
                        MeyinLoadingView()
                        Text("Đang tải trang cá nhân...")
                            .font(.footnote)
                            .foregroundColor(AppPalette.textSecondary)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 52)
                    .solidCard()
                } else if let loaded = profile {
                    headerCard(loaded)

                    if let statusFeedback, !statusFeedback.isEmpty {
                        Text(statusFeedback)
                            .font(.caption.weight(.medium))
                            .foregroundColor(AppPalette.primary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .background(AppPalette.primarySoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    if !canViewPrivateContent {
                        HStack(spacing: 12) {
                            Image(systemName: "lock.fill")
                                .font(.title3)
                                .foregroundColor(AppPalette.primary)
                            VStack(alignment: .leading, spacing: 3) {
                                Text("Tài khoản ở chế độ riêng tư")
                                    .font(.subheadline.weight(.bold))
                                    .foregroundColor(AppPalette.textPrimary)
                                Text("Kết bạn để xem bài viết và thông tin chi tiết của người này.")
                                    .font(.caption)
                                    .foregroundColor(AppPalette.textSecondary)
                            }
                            Spacer()
                        }
                        .solidCard()
                    } else {
                        postsSection(loaded.posts)
                    }
                } else {
                    VStack(spacing: 12) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .font(.title)
                            .foregroundColor(AppPalette.danger)
                        Text(errorMessage ?? "Không thể tải trang cá nhân này.")
                            .font(.footnote)
                            .foregroundColor(AppPalette.textSecondary)
                            .multilineTextAlignment(.center)
                        Button("Thử lại") {
                            Task { await loadProfile() }
                        }
                        .buttonStyle(SolidPrimaryButtonStyle())
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 24)
                    .solidCard()
                }
            }
            .padding(16)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .navigationTitle(profile?.displayName.isEmpty == false ? (profile?.displayName ?? "Hồ sơ") : "Trang cá nhân")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .navigationBarTrailing) {
                if let loaded = profile,
                   loaded.id.caseInsensitiveCompare(engineManager.currentProfile?.id ?? "") != .orderedSame {
                    Button {
                        showReportSheet = true
                    } label: {
                        Image(systemName: "flag.fill")
                            .foregroundColor(AppPalette.danger)
                    }
                }
                Button {
                    Task { await loadProfile() }
                } label: {
                    Image(systemName: "arrow.clockwise")
                }
            }
        }
        .refreshable {
            await loadProfile()
        }
        .task {
            await loadProfile()
        }
        .sheet(item: Binding(
            get: { commentingPost.map { IdentifiablePostBox(record: $0) } },
            set: { commentingPost = $0?.record }
        )) { box in
            CommentsSheetView(
                post: box.record,
                onCommentAdded: {
                    updatePostCommentCount(postId: box.record.id, newCount: box.record.commentsCount + 1)
                },
                onCommentsCountSynced: { syncedCount in
                    updatePostCommentCount(postId: box.record.id, newCount: syncedCount)
                }
            )
            .environmentObject(engineManager)
        }
        .sheet(item: $sharingPostTarget) { target in
            SharePostToFriendsSheet(post: target) {
                reportingPostTarget = target
            }
            .environmentObject(engineManager)
        }
        .sheet(item: $reportingPostTarget) { target in
            ReportSheetView(
                reportedUserId: target.authorId,
                reportedDisplayName: target.authorDisplayName.isEmpty ? target.authorUsername : target.authorDisplayName,
                targetType: "public_post"
            ) { reportId in
                statusFeedback = "Đã gửi báo cáo bài viết (#\(reportId.prefix(8)))."
            }
            .environmentObject(engineManager)
        }
        .fullScreenCover(item: $viewerGalleryTarget) { gallery in
            FullScreenImageGallerySheet(imageUrls: gallery.urls, initialIndex: gallery.initialIndex)
        }
        .sheet(isPresented: $showReportSheet) {
            if let loaded = profile {
                ReportSheetView(
                    reportedUserId: loaded.id,
                    reportedDisplayName: loaded.displayName.isEmpty ? loaded.username : loaded.displayName,
                    targetType: "user_profile"
                ) { reportId in
                    statusFeedback = "Đã tiếp nhận báo cáo (#\(reportId.prefix(8)))."
                }
                .environmentObject(engineManager)
            }
        }
        .alert("Hủy lời mời kết bạn", isPresented: $showCancelFriendConfirm) {
            Button("Hủy lời mời", role: .destructive) {
                if let loaded = profile {
                    Task { await cancelFriendRequest(loaded) }
                }
            }
            Button("Đóng", role: .cancel) {}
        } message: {
            let handle = (profile?.username ?? "").isEmpty ? (profile?.displayName ?? "") : (profile?.username ?? "")
            Text("Hủy lời mời kết bạn với @\(handle)?")
        }
        .alert("Hủy kết bạn", isPresented: $showRemoveFriendConfirm) {
            Button("Hủy kết bạn", role: .destructive) {
                if let loaded = profile {
                    Task { await removeExistingFriend(loaded) }
                }
            }
            Button("Đóng", role: .cancel) {}
        } message: {
            let name = (profile?.displayName ?? "").isEmpty ? (profile?.username ?? "người dùng này") : (profile?.displayName ?? "")
            Text("Bạn có chắc muốn hủy kết bạn với \(name)?")
        }
    }

    private func headerCard(_ loaded: PublicUserProfileRecord) -> some View {
        let effectiveName = loaded.displayName.isEmpty ? loaded.username : loaded.displayName
        return VStack(spacing: 0) {
            if let cover = loaded.coverUrl, !cover.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                ProtectedAsyncImage(urlOrPath: cover, contentMode: .fill)
                    .frame(maxWidth: .infinity)
                    .frame(height: 132)
                    .clipped()
            } else {
                Rectangle()
                    .fill(AppPalette.primarySoft)
                    .frame(maxWidth: .infinity)
                    .frame(height: 132)
            }

            VStack(spacing: 10) {
                ZStack(alignment: .bottomTrailing) {
                    AvatarCircleView(avatarUrl: loaded.avatarUrl, displayName: effectiveName, size: 78)
                        .overlay(Circle().stroke(AppPalette.surface, lineWidth: 3))
                    if loaded.isOnline {
                        Circle()
                            .fill(AppPalette.success)
                            .frame(width: 14, height: 14)
                            .overlay(Circle().stroke(AppPalette.surface, lineWidth: 2))
                    }
                }
                .offset(y: -36)
                .padding(.bottom, -30)

                HStack(spacing: 6) {
                    Text(effectiveName)
                        .font(.title3.bold())
                        .foregroundColor(AppPalette.textPrimary)
                    if loaded.isVerified || (relationUpper == "SELF" && engineManager.currentProfile?.isVerifiedRealUser == true) {
                        VerifiedRealUserStarBadge(compact: false)
                    }
                }

                Text("@\(loaded.username)")
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textSecondary)

                if !loaded.bio.isEmpty {
                    Text(loaded.bio)
                        .font(.footnote)
                        .foregroundColor(AppPalette.textSecondary)
                        .multilineTextAlignment(.center)
                }

                if relationUpper != "SELF" {
                    HStack(spacing: 10) {
                        relationActionButton(loaded)

                        Button {
                            HapticFeedback.light()
                            onOpenDirectChat(
                                ChatConversationTarget(
                                    kind: .direct,
                                    targetId: loaded.id,
                                    title: effectiveName,
                                    subtitle: "@\(loaded.username)",
                                    avatarUrl: loaded.avatarUrl,
                                    isOnline: loaded.isOnline,
                                    isVerified: loaded.isVerified
                                )
                            )
                        } label: {
                            Label("Nhắn tin", systemImage: "bubble.left.fill")
                        }
                        .buttonStyle(SolidSecondaryButtonStyle())
                    }
                    .padding(.top, 4)
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 16)
        }
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
        )
    }

    @ViewBuilder
    private func relationActionButton(_ loaded: PublicUserProfileRecord) -> some View {
        switch relationUpper {
        case "PARTNER":
            Label("Người thương 💞", systemImage: "heart.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.primary)
                .frame(maxWidth: .infinity)
                .frame(height: 46)
                .background(AppPalette.primarySoft)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

        case "FRIEND", "ACCEPTED":
            Button {
                let now = Date()
                guard !isMutatingRelation, now.timeIntervalSince(lastMutationAt) >= 0.6 else { return }
                lastMutationAt = now
                HapticFeedback.light()
                showRemoveFriendConfirm = true
            } label: {
                if isMutatingRelation {
                    MeyinLoadingView(size: 20)
                        .frame(maxWidth: .infinity)
                        .frame(height: 46)
                } else {
                    Label("Bạn bè", systemImage: "checkmark.circle.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.success)
                        .frame(maxWidth: .infinity)
                        .frame(height: 46)
                }
            }
            .background(AppPalette.successSoft)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .disabled(isMutatingRelation)

        case "PENDING" where pendingDirectionUpper == "PENDING_RECEIVED":
            Button {
                Task { await acceptIncomingRequest(loaded) }
            } label: {
                Text(isMutatingRelation ? "Đang xử lý..." : "Chấp nhận kết bạn")
            }
            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isMutatingRelation))
            .disabled(isMutatingRelation)

        case "PENDING":
            Button {
                let now = Date()
                guard !isMutatingRelation, now.timeIntervalSince(lastMutationAt) >= 0.6 else { return }
                lastMutationAt = now
                HapticFeedback.light()
                showCancelFriendConfirm = true
            } label: {
                if isMutatingRelation {
                    MeyinLoadingView(size: 20)
                        .frame(maxWidth: .infinity)
                        .frame(height: 46)
                } else {
                    Label("Đã gửi lời mời", systemImage: "clock.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textSecondary)
                        .frame(maxWidth: .infinity)
                        .frame(height: 46)
                }
            }
            .background(AppPalette.surfaceElevated)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .disabled(isMutatingRelation)

        default:
            Button {
                Task { await sendFriendRequest(loaded) }
            } label: {
                Label(isMutatingRelation ? "Đang gửi..." : "Kết bạn", systemImage: "person.badge.plus")
            }
            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isMutatingRelation))
            .disabled(isMutatingRelation)
        }
    }

    private func postsSection(_ posts: [FeedPostRecord]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Bài viết (\(posts.count))")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            if posts.isEmpty {
                Text("Người dùng này chưa có bài viết công khai nào.")
                    .font(.footnote)
                    .foregroundColor(AppPalette.textSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .solidCard()
            } else {
                ForEach(posts, id: \.id) { post in
                    VStack(alignment: .leading, spacing: 10) {
                        HStack(spacing: 8) {
                            AvatarCircleView(avatarUrl: post.authorAvatarUrl, displayName: post.authorDisplayName, size: 34)
                            VStack(alignment: .leading, spacing: 2) {
                                HStack(spacing: 4) {
                                    Text(post.authorDisplayName.isEmpty ? post.authorUsername : post.authorDisplayName)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundColor(AppPalette.textPrimary)
                                    let isOwn = post.authorId.caseInsensitiveCompare(engineManager.currentProfile?.id ?? "") == .orderedSame
                                    if isOwn ? (engineManager.currentProfile?.isVerifiedRealUser ?? post.authorIsVerifiedRealUser) : post.authorIsVerifiedRealUser {
                                        VerifiedRealUserStarBadge(compact: true)
                                    }
                                }
                                Text(VietnameseTimeFormatter.relative(from: post.createdAt))
                                    .font(.caption2)
                                    .foregroundColor(AppPalette.textSecondary)
                            }
                            Spacer()
                        }

                        let isLiveReplay = post.content.hasPrefix("[Đã phát trực tiếp]")
                        let displayBody = isLiveReplay
                            ? post.content.replacingOccurrences(of: "[Đã phát trực tiếp]", with: "").trimmingCharacters(in: .whitespacesAndNewlines)
                            : post.content
                        if isLiveReplay {
                            HStack(spacing: 5) {
                                Circle()
                                    .fill(Color.red)
                                    .frame(width: 6, height: 6)
                                Text("Đã phát trực tiếp")
                                    .font(.caption2.weight(.semibold))
                                    .foregroundColor(.red)
                            }
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(Color.red.opacity(0.14))
                            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                        }
                        if !displayBody.isEmpty {
                            Text(displayBody)
                                .font(.body)
                                .foregroundColor(AppPalette.textPrimary)
                        }

                        if let firstImg = post.imageUrls.first {
                            Button {
                                HapticFeedback.light()
                                viewerGalleryTarget = PostImageGalleryTarget(urls: post.imageUrls, initialIndex: 0)
                            } label: {
                                ProtectedAsyncImage(urlOrPath: firstImg, contentMode: .fill)
                                    .frame(maxWidth: .infinity)
                                    .frame(maxHeight: 260)
                                    .clipped()
                                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            }
                            .buttonStyle(.plain)
                        } else if let videoUrl = post.videoUrl, !videoUrl.isEmpty {
                            FeedVideoPlayerView(videoPath: videoUrl, thumbnailUrl: post.videoThumbnailUrl, height: 220)
                        }

                        HStack(spacing: 18) {
                            Button {
                                Task { await toggleLike(post) }
                            } label: {
                                Label("\(post.likesCount)", systemImage: post.isLiked ? "heart.fill" : "heart")
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(post.isLiked ? AppPalette.primary : AppPalette.textSecondary)
                            }

                            Button {
                                commentingPost = post
                            } label: {
                                Label("\(post.commentsCount)", systemImage: "bubble.right")
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(AppPalette.textSecondary)
                            }

                            Button {
                                HapticFeedback.light()
                                sharingPostTarget = post
                            } label: {
                                Image(systemName: "arrowshape.turn.up.right")
                                    .font(.subheadline)
                                    .foregroundColor(AppPalette.textSecondary)
                            }
                            .accessibilityLabel("Chia sẻ bài viết")

                            Spacer()

                            Button {
                                Task { await toggleBookmark(post) }
                            } label: {
                                Image(systemName: post.isBookmarked ? "bookmark.fill" : "bookmark")
                                    .font(.subheadline)
                                    .foregroundColor(post.isBookmarked ? AppPalette.primary : AppPalette.textSecondary)
                            }
                        }
                    }
                    .solidCard()
                }
            }
        }
    }

    private func loadProfile() async {
        guard let engine = engineManager.engine else { return }
        if profile == nil { isLoading = true }
        errorMessage = nil
        defer { isLoading = false }

        do {
            profile = try await engine.getPublicUserProfile(userId: userId)
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }
    }

    private func sendFriendRequest(_ loaded: PublicUserProfileRecord) async {
        let now = Date()
        guard let engine = engineManager.engine,
              !isMutatingRelation,
              now.timeIntervalSince(lastMutationAt) >= 0.6 else { return }
        lastMutationAt = now
        isMutatingRelation = true
        defer { isMutatingRelation = false }

        do {
            _ = try await engine.sendFriendRequest(targetUserId: loaded.id, relationType: "friend")
            HapticFeedback.success()
            statusFeedback = "Đã gửi lời mời kết bạn."
            await loadProfile()
        } catch {
            HapticFeedback.error()
            statusFeedback = EngineManager.formatCoreError(error)
        }
    }

    private func cancelFriendRequest(_ loaded: PublicUserProfileRecord) async {
        let now = Date()
        guard let engine = engineManager.engine,
              !isMutatingRelation,
              now.timeIntervalSince(lastMutationAt) >= 0.6 else { return }
        lastMutationAt = now
        isMutatingRelation = true
        defer { isMutatingRelation = false }

        do {
            _ = try await engine.cancelFriendRequest(targetUserId: loaded.id)
            HapticFeedback.success()
            statusFeedback = nil
            await loadProfile()
        } catch {
            HapticFeedback.error()
            statusFeedback = EngineManager.formatCoreError(error)
        }
    }

    private func acceptIncomingRequest(_ loaded: PublicUserProfileRecord) async {
        guard let engine = engineManager.engine, !isMutatingRelation else { return }
        isMutatingRelation = true
        defer { isMutatingRelation = false }

        do {
            let reqId = loaded.friendshipId ?? loaded.id
            _ = try await engine.acceptFriendRequest(requestId: reqId)
            HapticFeedback.success()
            statusFeedback = "Đã trở thành bạn bè!"
            await loadProfile()
        } catch {
            HapticFeedback.error()
            statusFeedback = EngineManager.formatCoreError(error)
        }
    }

    private func removeExistingFriend(_ loaded: PublicUserProfileRecord) async {
        let now = Date()
        guard let engine = engineManager.engine,
              !isMutatingRelation,
              now.timeIntervalSince(lastMutationAt) >= 0.6 else { return }
        lastMutationAt = now
        isMutatingRelation = true
        defer { isMutatingRelation = false }

        do {
            _ = try await engine.removeFriend(friendId: loaded.id)
            HapticFeedback.success()
            statusFeedback = "Đã hủy kết bạn."
            await loadProfile()
        } catch {
            HapticFeedback.error()
            statusFeedback = EngineManager.formatCoreError(error)
        }
    }

    private func updatePostCommentCount(postId: String, newCount: Int64) {
        guard let current = profile else { return }
        let updatedPosts = current.posts.map { post in
            post.id == postId ? post.updating(commentsCount: max(0, newCount)) : post
        }
        profile = PublicUserProfileRecord(
            id: current.id,
            displayName: current.displayName,
            username: current.username,
            avatarUrl: current.avatarUrl,
            coverUrl: current.coverUrl,
            bio: current.bio,
            isVerified: current.isVerified,
            isPrivate: current.isPrivate,
            isOnline: current.isOnline,
            relationStatus: current.relationStatus,
            pendingDirection: current.pendingDirection,
            friendshipId: current.friendshipId,
            posts: updatedPosts
        )
        if let active = commentingPost, active.id == postId {
            commentingPost = active.updating(commentsCount: max(0, newCount))
        }
    }

    private func toggleLike(_ post: FeedPostRecord) async {
        guard let engine = engineManager.engine else { return }
        HapticFeedback.light()
        if (try? await engine.togglePostLike(postId: post.id, currentlyLiked: post.isLiked)) != nil {
            await loadProfile()
        }
    }

    private func toggleBookmark(_ post: FeedPostRecord) async {
        guard let engine = engineManager.engine else { return }
        HapticFeedback.light()
        if (try? await engine.togglePostBookmark(postId: post.id)) != nil {
            await loadProfile()
        }
    }
}

private struct IdentifiablePostBox: Identifiable {
    let record: FeedPostRecord
    var id: String { record.id }
}

// MARK: - Active Sessions / Devices Sheet

private struct ActiveSessionsSheetView: View {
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
                if let errorMessage, !errorMessage.isEmpty {
                    Text(errorMessage)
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
                        HStack(alignment: .top, spacing: 12) {
                            Image(systemName: session.isCurrent ? "iphone.radiowaves.left.and.right" : "desktopcomputer")
                                .font(.title3)
                                .foregroundColor(session.isCurrent ? AppPalette.primary : AppPalette.textSecondary)
                                .padding(.top, 2)
                            VStack(alignment: .leading, spacing: 4) {
                                HStack(spacing: 6) {
                                    Text(resolvedDeviceTitle(for: session))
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
                                    Text("\(UIDevice.current.systemName) \(UIDevice.current.systemVersion) · \(appVersionSummary)")
                                        .font(.caption2.weight(.medium))
                                        .foregroundColor(AppPalette.textSecondary)
                                }

                                Text("\(locationLabel(for: session.ipAddress)) · IP: \(session.ipAddress.isEmpty ? "—" : session.ipAddress)")
                                    .font(.caption2)
                                    .foregroundColor(AppPalette.textSecondary)

                                Text(session.isCurrent
                                     ? "Đang hoạt động · \(VietnameseTimeFormatter.relative(from: session.lastActiveAt))"
                                     : "Hoạt động gần nhất · \(VietnameseTimeFormatter.relative(from: session.lastActiveAt))")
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
                }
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

    private func resolveIpLocations(for items: [ActiveSessionItemDto]) async {
        let uniqueIps = Set(items.map { $0.ipAddress.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty })
        for ip in uniqueIps {
            if ipLocations[ip] != nil { continue }
            if ip == "127.0.0.1" || ip == "::1" || ip.hasPrefix("10.") || ip.hasPrefix("192.168.") || ip.hasPrefix("172.16.") {
                ipLocations[ip] = "Mạng nội bộ"
                continue
            }
            guard let url = URL(string: "https://ipwho.is/\(ip)") else { continue }
            if let (data, response) = try? await URLSession.shared.data(from: url),
               let http = response as? HTTPURLResponse,
               (200...299).contains(http.statusCode),
               let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
               (json["success"] as? Bool) == true {
                let city = (json["city"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let region = (json["region"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let country = (json["country"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let parts = [city.isEmpty ? region : city, country].filter { !$0.isEmpty }
                if !parts.isEmpty {
                    ipLocations[ip] = parts.joined(separator: ", ")
                }
            }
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

private struct ProSellerApplySheetView: View {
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
                        Text(errorMessage)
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

private struct BugReportSheetView: View {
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

private struct DataQualitySettingsSheetView: View {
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

