import SwiftUI

struct ProfileSecuritySettingsCard: View {
    @EnvironmentObject private var engineManager: EngineManager
    @ObservedObject var vm: ProfileViewModel

    let resolvedPublicHandle: String
    let isSensitiveChangeLocked: Bool
    let proSellerTier: String
    let onOpenPinSettings: () -> Void
    let onOpenCloudStorage: () -> Void
    let onOpenCouple: () -> Void
    let onShowAccountSwitcher: () -> Void
    let onShowChangeHandle: () -> Void
    let onShowChangePassword: () -> Void
    let onShowStoryArchive: () -> Void
    let onShowSavedAndLiked: () -> Void
    let onShowE2eeKeys: () -> Void
    let onShowActiveDevices: () -> Void
    let onShowProSeller: () -> Void
    let onShowCccd: () -> Void
    let onShowDataQuality: () -> Void
    let onShowBugReport: () -> Void
    let onShowAppInfo: () -> Void

    private var profile: UserProfileRecord? {
        engineManager.currentProfile
    }

    private var bioKind: DeviceBiometricKind {
        engineManager.keychain.availableBiometricKind()
    }

    private var isBioEnrolled: Bool {
        engineManager.isBiometricEnrolledForCurrentUser()
    }

    private var pinEnabled: Bool {
        engineManager.pinSecurityState?.pinEnabled == true
    }

    private var pinBioUnlock: Bool {
        engineManager.pinSecurityState?.biometricEnabled == true
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Bảo mật, Quyền riêng tư & Tiện ích")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            accountSecuritySection
            privacyAndKeysSection
            utilitiesSection
        }
        .solidCard()
    }

    @ViewBuilder
    private var accountSecuritySection: some View {
        Button {
            HapticFeedback.light()
            onShowAccountSwitcher()
        } label: {
            HStack {
                Label("Chuyển đổi tài khoản nhanh", systemImage: "person.2.fill")
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
                Text("\(engineManager.savedQuickAccounts.count)/\(KeychainStore.maxSavedAccountSlots)")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.primary)
                chevronIcon
            }
            .padding(.vertical, 3)
        }

        Divider()

        Button {
            HapticFeedback.light()
            onShowChangeHandle()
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
                chevronIcon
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
                chevronIcon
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
    }

    @ViewBuilder
    private var privacyAndKeysSection: some View {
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

        settingsRowButton(title: "Đổi mật khẩu tài khoản", systemImage: "key.fill", action: onShowChangePassword)
            .disabled(isSensitiveChangeLocked)

        Divider()
        settingsRowButton(title: "Kho lưu trữ Story", systemImage: "clock.arrow.circlepath", action: onShowStoryArchive)

        Divider()
        settingsRowButton(title: "Bài viết Đã lưu & Đã thích", systemImage: "bookmark.fill", action: onShowSavedAndLiked)

        Divider()
        settingsRowButton(title: "Sao lưu & khôi phục khóa E2EE", systemImage: "lock.shield.fill", action: onShowE2eeKeys)

        Divider()
        settingsRowButton(title: "Sao lưu tin nhắn lên Cloud", systemImage: "icloud.and.arrow.up.fill", action: onOpenCloudStorage)

        Divider()
        settingsRowButton(title: "Thiết bị đang đăng nhập", systemImage: "iphone.and.arrow.forward", action: onShowActiveDevices)
    }

    @ViewBuilder
    private var utilitiesSection: some View {
        Divider()
        settingsRowButton(
            title: proSellerTier == "pro"
                ? "Tài khoản Bán chuyên (Pro)"
                : (proSellerTier == "pending_pro" ? "Đang duyệt Bán chuyên" : "Đăng ký Bán chuyên"),
            systemImage: "storefront.fill"
        ) {
            if profile?.isVerifiedRealUser == true {
                onShowProSeller()
            } else {
                onShowCccd()
            }
        }

        Divider()
        settingsRowButton(title: "Chất lượng hiển thị & Dữ liệu", systemImage: "slider.horizontal.3", action: onShowDataQuality)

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
                chevronIcon
            }
            .padding(.vertical, 3)
        }

        Divider()
        settingsRowButton(title: "Liên hệ & Báo cáo sự cố", systemImage: "ladybug.fill", action: onShowBugReport)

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
                chevronIcon
            }
            .padding(.vertical, 3)
        }

        Divider()
        settingsRowButton(title: "Thông tin ứng dụng", systemImage: "info.circle.fill", action: onShowAppInfo)
    }

    private func settingsRowButton(
        title: String,
        systemImage: String,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            HapticFeedback.light()
            action()
        } label: {
            HStack {
                Label(title, systemImage: systemImage)
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
                chevronIcon
            }
            .padding(.vertical, 3)
        }
    }

    private var chevronIcon: some View {
        Image(systemName: "chevron.right")
            .font(.caption)
            .foregroundColor(AppPalette.textSecondary)
    }
}
