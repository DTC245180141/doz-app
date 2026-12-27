import SwiftUI
import UIKit
import UserNotifications

/// Màn hình con "Cài đặt & Bảo mật" đồng bộ 100% với Android `ProfileSettingsSubScreen.kt`.
struct ProfileSettingsView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @Environment(\.colorScheme) private var colorScheme

    let onOpenCloudStorage: () -> Void
    let onOpenPinSettings: () -> Void
    @Binding var openCccdOnStart: Bool
    let onBack: () -> Void

    @State private var phoneInput: String = ""
    @State private var emailInput: String = ""
    @State private var isSavingContact: Bool = false
    @State private var contactFeedback: String?
    @State private var contactFeedbackIsError: Bool = false

    @State private var isUpdatingPrivacy: Bool = false
    @State private var isUpdatingBiometric: Bool = false
    @State private var securityFeedback: String?
    @State private var securityFeedbackIsError: Bool = false
    @State private var isSwitchingAccount: Bool = false

    @State private var autoPipEnabled: Bool = UserDefaults.standard.bool(forKey: "meyin_auto_pip_enabled_v1")
    @State private var notifAuthorized: Bool = false
    @State private var cacheBytesLabel: String?

    @State private var showCccdSheet: Bool = false
    @State private var showRevokeCccdSheet: Bool = false
    @State private var showChangePasswordSheet: Bool = false
    @State private var showE2eeKeysSheet: Bool = false
    @State private var showDataQualitySheet: Bool = false
    @State private var showActiveDevicesSheet: Bool = false
    @State private var showCacheSheet: Bool = false
    @State private var showAppInfoSheet: Bool = false
    @State private var showLogoutConfirm: Bool = false

    private var profile: UserProfileRecord? {
        engineManager.currentProfile
    }

    private var sensitiveLockDate: Date? {
        EngineManager.parseIso8601Date(engineManager.sensitiveChangeLockedUntil)
    }

    private var isSensitiveLocked: Bool {
        guard let d = sensitiveLockDate else { return false }
        return d > Date()
    }

    private var sensitiveRemainingDuration: String {
        guard let d = sensitiveLockDate, d > Date() else { return "" }
        let totalSecs = max(0, Int(d.timeIntervalSinceNow))
        let days = totalSecs / 86_400
        let hours = (totalSecs % 86_400) / 3_600
        if days > 0 {
            return "\(days) ngày \(hours) giờ"
        }
        let mins = (totalSecs % 3_600) / 60
        return "\(hours) giờ \(mins) phút"
    }

    private static let unlockDateFormatterLock = NSLock()
    private static let unlockDateFormatter: DateFormatter = {
        let df = DateFormatter()
        df.locale = Locale(identifier: "vi_VN")
        df.dateFormat = "HH:mm • dd/MM/yyyy"
        return df
    }()

    private static let emailValidationRegex: NSRegularExpression? = try? NSRegularExpression(
        pattern: #"^[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,24}$"#
    )

    private var sensitiveUnlockTimeText: String {
        guard let d = sensitiveLockDate else { return "" }
        Self.unlockDateFormatterLock.lock()
        defer { Self.unlockDateFormatterLock.unlock() }
        return Self.unlockDateFormatter.string(from: d)
    }

    private var bioKind: DeviceBiometricKind {
        engineManager.keychain.availableBiometricKind()
    }

    private var pinEnabled: Bool {
        engineManager.pinSecurityState?.pinEnabled == true
    }

    private var pinBioUnlockEnabled: Bool {
        engineManager.pinSecurityState?.biometricEnabled == true
    }

    private var bioLoginEnabled: Bool {
        engineManager.isBiometricEnrolledForCurrentUser()
    }

    private var appVersionText: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0"
    }

    private var settingsAccent: Color {
        colorScheme == .dark ? MeyinAccent.teal : MeyinAccent.tealDeep
    }

    var body: some View {
        let base = settingsMainContent
        let withTask = attachSettingsLifecycle(to: base)
        let withPrimarySheets = attachSettingsPrimarySheets(to: withTask)
        return attachSettingsSecondarySheets(to: withPrimarySheets)
    }

    private var settingsMainContent: some View {
        VStack(spacing: 0) {
            settingsTopBar
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    savedAccountsCard
                    sectionHeader("THÔNG TIN LIÊN HỆ & XÁC THỰC")
                    contactAndCccdCard
                    sectionHeader("QUYỀN RIÊNG TƯ & KHÓA ỨNG DỤNG")
                    privacyAndLockCard
                    sectionHeader("TÙY CHỈNH & PHIÊN ĐĂNG NHẬP")
                    preferencesAndSessionCard
                    sectionHeader("THÔNG TIN ỨNG DỤNG")
                    appInfoCard
                }
                .padding(.horizontal, 16)
                .padding(.top, 14)
                .padding(.bottom, 36)
            }
            .background(AppPalette.background)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
    }

    private func attachSettingsLifecycle<Content: View>(to content: Content) -> some View {
        content
            .task {
                loadInitialValues()
                await checkNotificationStatus()
                let snap = await MeyinCacheInspector.scanAsync()
                cacheBytesLabel = MeyinCacheInspector.formatBytes(snap.totalBytes)
                if openCccdOnStart {
                    openCccdOnStart = false
                    if !isSensitiveLocked { showCccdSheet = true }
                }
            }
    }

    private func attachSettingsPrimarySheets<Content: View>(to content: Content) -> some View {
        content
            .sheet(isPresented: $showCccdSheet) {
                CccdVerificationSheet { msg in
                    securityFeedbackIsError = false
                    securityFeedback = msg
                    Task { await refreshMyProfile() }
                }
                .environmentObject(engineManager)
            }
            .sheet(isPresented: $showRevokeCccdSheet) {
                RevokeCccdSheet { msg in
                    securityFeedbackIsError = false
                    securityFeedback = msg
                    Task { await refreshMyProfile() }
                }
                .environmentObject(engineManager)
            }
            .sheet(isPresented: $showChangePasswordSheet) {
                ChangePasswordSheet {
                    securityFeedbackIsError = false
                    securityFeedback = "Đã đổi mật khẩu tài khoản thành công!"
                }
                .environmentObject(engineManager)
            }
            .sheet(isPresented: $showE2eeKeysSheet) {
                E2eeKeyManagementSheet()
                    .environmentObject(engineManager)
            }
    }

    private func attachSettingsSecondarySheets<Content: View>(to content: Content) -> some View {
        content
            .sheet(isPresented: $showDataQualitySheet) {
                DataQualitySettingsSheetView()
                    .environmentObject(engineManager)
            }
            .sheet(isPresented: $showActiveDevicesSheet) {
                ActiveSessionsSheetView()
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
            }
            .sheet(isPresented: $showCacheSheet) {
                MeyinCacheManagerSheet { updatedBytes in
                    cacheBytesLabel = MeyinCacheInspector.formatBytes(updatedBytes)
                }
            }
            .sheet(isPresented: $showAppInfoSheet) {
                AppInfoSheetView()
                    .environmentObject(engineManager)
            }
            .alert("Đăng xuất khỏi Meyin?", isPresented: $showLogoutConfirm) {
                logoutAlertButtons
            } message: {
                Text("Bạn có muốn lưu tài khoản để đăng nhập nhanh 1 chạm lần sau không?")
            }
    }

    // MARK: - Top Bar & Section Header

    private var settingsTopBar: some View {
        HStack(spacing: 8) {
            Button {
                HapticFeedback.light()
                onBack()
            } label: {
                Image(systemName: "arrow.left")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 40, height: 40)
            }
            .buttonStyle(.plain)

            Text("Cài đặt & Bảo mật")
                .font(.headline.bold())
                .foregroundColor(AppPalette.textPrimary)

            Spacer()
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 6)
        .background(AppPalette.canvas)
        .overlay(alignment: .bottom) {
            Rectangle()
                .fill(AppPalette.border.opacity(0.45))
                .frame(height: 0.5)
        }
    }

    private func sectionHeader(_ text: String) -> some View {
        Text(text)
            .font(.caption.weight(.semibold))
            .foregroundColor(AppPalette.textSecondary)
            .padding(.horizontal, 4)
            .padding(.top, 20)
            .padding(.bottom, 8)
    }

    // MARK: - Card 0: Tài khoản trên thiết bị (1/3)

    private var savedAccountsCard: some View {
        let slots = engineManager.savedQuickAccounts
        let maxSlots = KeychainStore.maxSavedAccountSlots
        let canAddMore = slots.count < maxSlots

        return VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 8) {
                Image(systemName: "person.fill")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(AppPalette.textSecondary)
                Text("Tài khoản trên thiết bị (\(slots.count)/\(maxSlots))")
                    .font(.subheadline.bold())
                    .foregroundColor(AppPalette.textPrimary)
            }

            ForEach(slots) { slot in
                savedAccountSlotRow(slot)
            }

            Button {
                guard canAddMore && !isSwitchingAccount else { return }
                HapticFeedback.light()
                engineManager.beginAddAnotherAccount()
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "plus")
                        .font(.caption.weight(.bold))
                    Text(canAddMore ? "Thêm tài khoản (\(slots.count)/\(maxSlots))" : "Đã đạt giới hạn 3/3 tài khoản")
                        .font(.subheadline.weight(.medium))
                }
                .foregroundColor(canAddMore ? AppPalette.textPrimary : AppPalette.textSecondary)
                .frame(maxWidth: .infinity)
                .frame(height: 44)
                .background(AppPalette.surface)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(AppPalette.border, lineWidth: 0.9))
            }
            .buttonStyle(.plain)
            .disabled(!canAddMore || isSwitchingAccount)
        }
        .solidCard(cornerRadius: 18, padding: 16)
    }

    private func savedAccountSlotRow(_ slot: SavedAccountSlot) -> some View {
        let currentId = profile?.id ?? ""
        let currentHandle = engineManager.publicHandle.isEmpty ? (profile?.username ?? "") : engineManager.publicHandle
        let isCurrent = (!currentId.isEmpty && slot.userId.caseInsensitiveCompare(currentId) == .orderedSame)
            || (!currentHandle.isEmpty && slot.username.caseInsensitiveCompare(currentHandle) == .orderedSame)
        let displayLabel = slot.displayName.isEmpty ? slot.username : slot.displayName

        return HStack(spacing: 12) {
            AvatarCircleView(avatarUrl: slot.avatarUrl, displayName: displayLabel, size: 42)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 5) {
                    Text(displayLabel)
                        .font(.subheadline.bold())
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)
                    if slot.isVerifiedRealUser {
                        VerifiedRealUserStarBadge(compact: true)
                    }
                }
                Text("@\(slot.username)" + (isCurrent ? " • Đang sử dụng" : " • Chạm để chuyển"))
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
                    .lineLimit(1)
            }
            Spacer()
            if isCurrent {
                Image(systemName: "checkmark.circle.fill")
                    .font(.system(size: 22))
                    .foregroundColor(settingsAccent)
            } else {
                Button {
                    engineManager.removeSavedQuickAccount(slot)
                } label: {
                    Image(systemName: "xmark")
                        .font(.caption.bold())
                        .foregroundColor(AppPalette.textSecondary)
                        .padding(6)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(AppPalette.surfaceElevated)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AppPalette.border.opacity(isCurrent ? 0.9 : 0.45), lineWidth: isCurrent ? 1.0 : 0.6)
        )
        .contentShape(Rectangle())
        .onTapGesture {
            guard !isCurrent && !isSwitchingAccount else { return }
            Task {
                isSwitchingAccount = true
                defer { isSwitchingAccount = false }
                try? await engineManager.switchToSavedAccount(slot)
            }
        }
    }

    // MARK: - Card 1: Thông tin liên hệ & Xác thực CCCD

    private var contactAndCccdCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 8) {
                Image(systemName: "checkmark.shield.fill")
                    .foregroundColor(AppPalette.textSecondary)
                Text("Thông tin liên hệ & Xác thực")
                    .font(.subheadline.bold())
                    .foregroundColor(AppPalette.textPrimary)
            }

            HStack(spacing: 10) {
                Image(systemName: "phone.fill")
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textSecondary)
                    .frame(width: 20)
                TextField("Số điện thoại (0... hoặc +84...)", text: $phoneInput)
                    .keyboardType(.phonePad)
                    .font(.subheadline)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(AppPalette.border, lineWidth: 0.8))

            HStack(spacing: 10) {
                Image(systemName: "envelope.fill")
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textSecondary)
                    .frame(width: 20)
                TextField("Email liên hệ (Hỗ trợ mọi tên miền)", text: $emailInput)
                    .keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .font(.subheadline)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(AppPalette.border, lineWidth: 0.8))

            if let contactFeedback, !contactFeedback.isEmpty {
                Text(verbatim: contactFeedback)
                    .font(.caption)
                    .foregroundColor(contactFeedbackIsError ? AppPalette.danger : settingsAccent)
            }

            Button {
                Task { await saveContactMetadata() }
            } label: {
                HStack(spacing: 8) {
                    if isSavingContact {
                        ProgressView().tint(.white)
                    } else {
                        Image(systemName: "square.and.arrow.down.fill")
                            .font(.subheadline)
                    }
                    Text(isSavingContact ? "Đang lưu..." : "Lưu thông tin liên hệ")
                        .font(.subheadline.weight(.semibold))
                }
                .foregroundColor(.white)
                .frame(maxWidth: .infinity)
                .frame(height: 44)
                .background(isSavingContact ? settingsAccent.opacity(0.45) : settingsAccent)
                .clipShape(Capsule())
            }
            .buttonStyle(.plain)
            .disabled(isSavingContact)

            cccdStatusBox
        }
        .solidCard(cornerRadius: 18, padding: 16)
    }

    private var cccdStatusBox: some View {
        let verified = profile?.isVerifiedRealUser == true
        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "checkmark.shield.fill")
                    .foregroundColor(settingsAccent)
                Text("Xác thực Người dùng thực (CCCD)")
                    .font(.subheadline.bold())
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                if verified {
                    VerifiedRealUserStarBadge(compact: true)
                }
            }

            if verified {
                Text("Đã xác thực")
                    .font(.caption.weight(.medium))
                    .foregroundColor(settingsAccent)
            }

            if isSensitiveLocked {
                Text(verbatim: "Hạn chế thiết bị mới: Đang khóa thao tác nhạy cảm (còn \(sensitiveRemainingDuration) • mở lúc \(sensitiveUnlockTimeText)).")
                    .font(.caption2)
                    .foregroundColor(AppPalette.danger)
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(AppPalette.dangerSoft)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            }

            Button {
                HapticFeedback.light()
                if verified { showRevokeCccdSheet = true } else { showCccdSheet = true }
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "qrcode.viewfinder")
                        .font(.subheadline)
                    Text(verified ? "Thay đổi / Xóa CCCD" : "Quét QR CCCD để nhận huy hiệu")
                        .font(.subheadline.weight(.semibold))
                }
                .foregroundColor(isSensitiveLocked ? AppPalette.textSecondary : (verified ? AppPalette.textPrimary : .white))
                .frame(maxWidth: .infinity)
                .frame(height: 44)
                .background(isSensitiveLocked ? AppPalette.surfaceElevated : (verified ? Color.clear : settingsAccent))
                .clipShape(Capsule())
                .overlay(
                    Capsule()
                        .stroke(verified ? AppPalette.border.opacity(0.8) : Color.clear, lineWidth: 0.9)
                )
            }
            .buttonStyle(.plain)
            .disabled(isSensitiveLocked)
        }
        .padding(14)
        .background(MeyinAccent.teal.opacity(colorScheme == .dark ? 0.14 : 0.08))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(settingsAccent.opacity(verified ? 0.50 : 0.25), lineWidth: 0.8)
        )
    }

    // MARK: - Card 2: Quyền riêng tư & Khóa ứng dụng

    private var privacyAndLockCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 8) {
                Image(systemName: "shield.fill")
                    .foregroundColor(AppPalette.textSecondary)
                Text("Quyền riêng tư & Khóa ứng dụng")
                    .font(.subheadline.bold())
                    .foregroundColor(AppPalette.textPrimary)
            }

            // Trang cá nhân riêng tư toggle inside rounded surface
            HStack(spacing: 12) {
                circularIconBadge("eye.slash.fill", onElevated: true)
                Text("Trang cá nhân riêng tư")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Toggle("", isOn: Binding(
                    get: { profile?.isPrivate == true },
                    set: { next in Task { await updatePrivacy(next) } }
                ))
                .labelsHidden()
                .tint(settingsAccent)
                .disabled(isUpdatingPrivacy)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(AppPalette.surfaceElevated)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

            Divider().background(AppPalette.border)

            actionRow(
                icon: "key.horizontal.fill",
                title: "Đổi mật khẩu",
                subtitle: isSensitiveLocked ? "Tạm khóa (\(sensitiveRemainingDuration))" : nil,
                pillLabel: "Đổi",
                disabled: isSensitiveLocked,
                action: { showChangePasswordSheet = true }
            )

            Divider().background(AppPalette.border)

            actionRow(
                icon: "lock.fill",
                title: "Mã PIN khóa ứng dụng",
                subtitle: nil,
                pillLabel: pinEnabled ? "Đổi PIN" : "Tạo PIN",
                disabled: false,
                action: onOpenPinSettings
            )

            // Grouped Biometric box
            VStack(spacing: 10) {
                biometricToggleRow(
                    title: "Mở khóa app bằng Khuôn mặt / Vân tay",
                    isOn: Binding(
                        get: { pinEnabled && pinBioUnlockEnabled },
                        set: { nextVal in handlePinBiometricToggle(nextVal) }
                    ),
                    isEnabled: bioKind != .none,
                    dimmed: !pinEnabled
                )
                Divider().background(AppPalette.border)
                biometricToggleRow(
                    title: "Đăng nhập nhanh bằng Khuôn mặt / Vân tay",
                    isOn: Binding(
                        get: { bioLoginEnabled },
                        set: { _ in Task { await handleBiometricQuickLoginToggle() } }
                    ),
                    isEnabled: bioKind != .none && !isUpdatingBiometric,
                    dimmed: !pinEnabled
                )
            }
            .padding(12)
            .background(AppPalette.surfaceElevated)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

            Divider().background(AppPalette.border)

            actionRow(
                icon: "key.fill",
                title: "Sao lưu & khôi phục khóa tin nhắn",
                subtitle: nil,
                pillLabel: "Quản lý",
                disabled: false,
                action: { showE2eeKeysSheet = true }
            )

            Divider().background(AppPalette.border)

            actionRow(
                icon: "cloud.fill",
                title: "Sao lưu tin nhắn lên Cloud",
                subtitle: nil,
                pillLabel: "Cài đặt",
                disabled: false,
                action: onOpenCloudStorage
            )

            if let securityFeedback, !securityFeedback.isEmpty {
                Text(verbatim: securityFeedback)
                    .font(.caption)
                    .foregroundColor(securityFeedbackIsError ? AppPalette.danger : settingsAccent)
            }
        }
        .solidCard(cornerRadius: 18, padding: 16)
    }

    // MARK: - Card 3: Tùy chỉnh & Phiên đăng nhập

    private var preferencesAndSessionCard: some View {
        let modes: [AppAppearanceMode] = [.dark, .light, .system]
        let selectedIdx = modes.firstIndex(of: engineManager.preferredAppearance) ?? 2

        return VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 10) {
                Text("Giao diện ứng dụng")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)

                MeyinSegmentedControl(
                    options: modes.map { $0.label },
                    selectedIndex: selectedIdx,
                    onSelect: { idx in
                        guard modes.indices.contains(idx) else { return }
                        engineManager.setAppearanceMode(modes[idx])
                    },
                    height: 36,
                    cornerRadius: 10
                )
            }

            Divider().background(AppPalette.border)

            HStack {
                Text("Hình trong hình (PiP) tự động")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Toggle("", isOn: $autoPipEnabled)
                    .labelsHidden()
                    .tint(settingsAccent)
                    .onChange(of: autoPipEnabled) { val in
                        UserDefaults.standard.set(val, forKey: "meyin_auto_pip_enabled_v1")
                    }
            }

            Divider().background(AppPalette.border)

            actionRow(
                icon: "slider.horizontal.3",
                title: "Chất lượng hiển thị",
                subtitle: nil,
                pillLabel: "Tùy chỉnh",
                disabled: false,
                action: { showDataQualitySheet = true }
            )

            Divider().background(AppPalette.border)

            actionRow(
                icon: "iphone",
                title: "Thiết bị đang đăng nhập",
                subtitle: nil,
                pillLabel: "Quản lý",
                disabled: false,
                action: { showActiveDevicesSheet = true }
            )

            Divider().background(AppPalette.border)

            actionRow(
                icon: "bell.badge.fill",
                title: "Chạy nền & Thông báo nhanh",
                subtitle: nil,
                pillLabel: notifAuthorized ? "Đã bật" : "Cho phép",
                disabled: false,
                action: {
                    if let url = URL(string: UIApplication.openSettingsURLString) {
                        UIApplication.shared.open(url)
                    }
                }
            )

            Divider().background(AppPalette.border)

            // Bộ nhớ đệm row
            HStack(spacing: 12) {
                circularIconBadge("internaldrive.fill", onElevated: true)
                VStack(alignment: .leading, spacing: 1) {
                    Text("Bộ nhớ đệm")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                    if let cacheBytesLabel {
                        Text(verbatim: cacheBytesLabel)
                            .font(.caption2)
                            .foregroundColor(AppPalette.textSecondary)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                Button {
                    HapticFeedback.light()
                    showCacheSheet = true
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "trash")
                            .font(.caption.bold())
                        Text("Dọn cache")
                            .font(.caption.bold())
                    }
                    .foregroundColor(.white)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background(settingsAccent)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .background(AppPalette.surfaceElevated)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

            Divider().background(AppPalette.border)

            // Khóa PIN ngay + Đăng xuất
            HStack(spacing: 10) {
                Button {
                    HapticFeedback.medium()
                    if pinEnabled {
                        engineManager.lockAppNow()
                    } else {
                        onOpenPinSettings()
                    }
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "lock.fill")
                            .font(.caption.bold())
                        Text("Khóa PIN ngay")
                            .font(.subheadline.weight(.semibold))
                    }
                    .foregroundColor(.white)
                    .frame(maxWidth: .infinity)
                    .frame(height: 44)
                    .background(settingsAccent)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)

                Button {
                    HapticFeedback.light()
                    showLogoutConfirm = true
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "rectangle.portrait.and.arrow.right")
                            .font(.caption.bold())
                        Text("Đăng xuất")
                            .font(.subheadline.weight(.semibold))
                    }
                    .foregroundColor(AppPalette.danger)
                    .frame(maxWidth: .infinity)
                    .frame(height: 44)
                    .background(AppPalette.surface)
                    .clipShape(Capsule())
                    .overlay(Capsule().stroke(AppPalette.danger.opacity(0.38), lineWidth: 0.9))
                }
                .buttonStyle(.plain)
            }
        }
        .solidCard(cornerRadius: 18, padding: 16)
    }

    // MARK: - Card 4: Thông tin ứng dụng

    private var appInfoCard: some View {
        Button {
            HapticFeedback.light()
            showAppInfoSheet = true
        } label: {
            HStack(spacing: 12) {
                Image(systemName: "info.circle.fill")
                    .font(.system(size: 20))
                    .foregroundColor(AppPalette.textSecondary)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Thông tin ứng dụng / Phiên bản")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                    Text(verbatim: "Meyin • Phiên bản \(appVersionText)")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textSecondary)
            }
            .padding(16)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(AppPalette.border.opacity(0.65), lineWidth: 0.6))
        }
        .buttonStyle(.plain)
    }

    // MARK: - Reusable Row Helpers

    private func circularIconBadge(_ systemImage: String, dimmed: Bool = false, onElevated: Bool = false) -> some View {
        ZStack {
            Circle()
                .fill(onElevated ? AppPalette.surface : AppPalette.surfaceElevated)
                .frame(width: 34, height: 34)
            Image(systemName: systemImage)
                .font(.system(size: 15, weight: .medium))
                .foregroundColor(AppPalette.textSecondary.opacity(dimmed ? 0.38 : 1.0))
        }
    }

    private func actionRow(
        icon: String,
        title: String,
        subtitle: String?,
        pillLabel: String,
        disabled: Bool,
        action: @escaping () -> Void
    ) -> some View {
        HStack(spacing: 12) {
            circularIconBadge(icon, dimmed: disabled)
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary.opacity(disabled ? 0.45 : 1.0))
                if let subtitle, !subtitle.isEmpty {
                    Text(verbatim: subtitle)
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            Button {
                HapticFeedback.light()
                action()
            } label: {
                Text(pillLabel)
                    .font(.caption.weight(.semibold))
                    .foregroundColor(disabled ? AppPalette.textSecondary.opacity(0.6) : AppPalette.textPrimary)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 7)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(Capsule())
                    .overlay(Capsule().stroke(AppPalette.border.opacity(0.7), lineWidth: 0.6))
            }
            .buttonStyle(.plain)
            .disabled(disabled)
        }
    }

    private func biometricToggleRow(
        title: String,
        isOn: Binding<Bool>,
        isEnabled: Bool,
        dimmed: Bool
    ) -> some View {
        HStack(spacing: 12) {
            circularIconBadge("faceid", dimmed: dimmed, onElevated: true)
            Text(title)
                .font(.caption.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary.opacity(dimmed ? 0.42 : 1.0))
                .frame(maxWidth: .infinity, alignment: .leading)
            Toggle("", isOn: isOn)
                .labelsHidden()
                .tint(settingsAccent)
                .disabled(!isEnabled)
        }
    }

    @ViewBuilder
    private var logoutAlertButtons: some View {
        Button("Lưu tài khoản & Đăng xuất") {
            HapticFeedback.medium()
            ImageMemoryCache.shared.clearAll()
            engineManager.logout(notice: nil)
        }
        Button("Đăng xuất hẳn (Không lưu)", role: .destructive) {
            HapticFeedback.medium()
            if let current = profile {
                let slot = SavedAccountSlot(
                    userId: current.id,
                    username: current.username,
                    displayName: current.displayName,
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
        Button("Hủy", role: .cancel) {}
    }

    // MARK: - Actions

    private func loadInitialValues() {
        let uid = profile?.id ?? ""
        let localMeta = uid.isEmpty ? nil : engineManager.getUserContactMetadata(userId: uid)
        let localPhone = localMeta?.phoneNumber.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let localEmail = localMeta?.email.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let profilePhone = profile?.phoneNumber?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let profileEmail = profile?.email?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        phoneInput = localPhone.isEmpty ? profilePhone : localPhone
        emailInput = localEmail.isEmpty ? profileEmail : localEmail
    }

    private func checkNotificationStatus() async {
        let settings = await UNUserNotificationCenter.current().notificationSettings()
        notifAuthorized = settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional
    }

    private func refreshMyProfile() async {
        guard let engine = engineManager.engine else { return }
        if let fresh = try? await engine.fetchMyProfile() {
            engineManager.currentProfile = fresh
            engineManager.syncCurrentAccountSlot(profile: fresh)
        }
    }

    private func saveContactMetadata() async {
        let cleanPhone = phoneInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanEmail = emailInput.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanPhone.isEmpty || !cleanEmail.isEmpty else {
            contactFeedbackIsError = true
            contactFeedback = "Vui lòng nhập Số điện thoại hoặc Email liên hệ."
            HapticFeedback.error()
            return
        }
        let phoneCheck = Self.validatePhone(cleanPhone)
        if !phoneCheck.isValid {
            contactFeedbackIsError = true
            contactFeedback = phoneCheck.error ?? "Số điện thoại không hợp lệ."
            HapticFeedback.error()
            return
        }
        let emailCheck = Self.validateEmail(cleanEmail)
        if !emailCheck.isValid {
            contactFeedbackIsError = true
            contactFeedback = emailCheck.error ?? "Email không hợp lệ."
            HapticFeedback.error()
            return
        }

        let normalizedPhone = cleanPhone.isEmpty ? "" : phoneCheck.normalized
        isSavingContact = true
        contactFeedback = nil
        defer { isSavingContact = false }

        do {
            var payload: [String: Any] = [:]
            if !normalizedPhone.isEmpty { payload["phone_number"] = normalizedPhone }
            if !cleanEmail.isEmpty { payload["email"] = cleanEmail }
            _ = try await engineManager.sendSignedJsonRequest(
                method: "PATCH",
                path: "/api/v1/users/profile",
                jsonObject: payload
            )
            if !normalizedPhone.isEmpty { phoneInput = normalizedPhone }
            if let uid = profile?.id, !uid.isEmpty {
                _ = try? engineManager.setUserContactMetadata(userId: uid, phone: normalizedPhone, email: cleanEmail)
            }
            await refreshMyProfile()
            HapticFeedback.success()
            contactFeedbackIsError = false
            contactFeedback = "Đã lưu thông tin liên hệ lên máy chủ!"
        } catch {
            if let uid = profile?.id, !uid.isEmpty,
               (try? engineManager.setUserContactMetadata(userId: uid, phone: normalizedPhone, email: cleanEmail)) != nil {
                contactFeedbackIsError = false
                contactFeedback = "Đã lưu tạm trên thiết bị."
            } else {
                contactFeedbackIsError = true
                contactFeedback = EngineManager.formatCoreError(error)
                HapticFeedback.error()
            }
        }
    }

    private static func validateEmail(_ raw: String) -> (isValid: Bool, error: String?) {
        if raw.isEmpty { return (true, nil) }
        if raw.contains(where: { $0.isWhitespace }) {
            return (false, "Email không được chứa khoảng trắng.")
        }
        let range = NSRange(raw.startIndex..<raw.endIndex, in: raw)
        let matched = emailValidationRegex?.firstMatch(in: raw, options: [], range: range) != nil
        if !matched || raw.contains("..") {
            return (false, "Email không hợp lệ (ví dụ: ten@domain.com).")
        }
        return (true, nil)
    }

    private static func validatePhone(_ raw: String) -> (isValid: Bool, normalized: String, error: String?) {
        if raw.isEmpty { return (true, "", nil) }
        let allowedChars = CharacterSet(charactersIn: "+0123456789 -().")
        if raw.unicodeScalars.contains(where: { !allowedChars.contains($0) }) {
            return (false, "", "Số điện thoại chỉ được chứa chữ số và ký tự +, -, (), khoảng trắng.")
        }
        var cleaned = raw.filter { $0.isNumber || $0 == "+" }
        if cleaned.hasPrefix("00") {
            cleaned = "+" + cleaned.dropFirst(2)
        } else if cleaned.hasPrefix("0") {
            cleaned = "+84" + cleaned.dropFirst()
        } else if !cleaned.hasPrefix("+") {
            return (false, "", "Vui lòng nhập tiền tố quốc tế (+84...) hoặc bắt đầu bằng 0.")
        }
        let digitsOnly = cleaned.dropFirst()
        if digitsOnly.isEmpty || digitsOnly.contains("+") || digitsOnly.count < 7 || digitsOnly.count > 15 {
            return (false, cleaned, "Số điện thoại phải có từ 7 đến 15 chữ số hợp lệ.")
        }
        return (true, cleaned, nil)
    }

    private func updatePrivacy(_ isPrivate: Bool) async {
        guard let engine = engineManager.engine else { return }
        isUpdatingPrivacy = true
        defer { isUpdatingPrivacy = false }
        do {
            let confirmed = try await engine.updatePrivacy(isPrivate: isPrivate)
            await refreshMyProfile()
            securityFeedbackIsError = false
            securityFeedback = confirmed ? "Đã bật Trang cá nhân riêng tư" : "Đã tắt Trang cá nhân riêng tư"
            HapticFeedback.success()
        } catch {
            securityFeedbackIsError = true
            securityFeedback = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func handlePinBiometricToggle(_ wantEnable: Bool) {
        if wantEnable && !pinEnabled {
            securityFeedbackIsError = true
            securityFeedback = "Vui lòng tạo mã PIN 4 số dự phòng trước khi bật."
            onOpenPinSettings()
            return
        }
        do {
            try engineManager.setBiometricUnlockEnabled(wantEnable)
            securityFeedbackIsError = false
            securityFeedback = wantEnable
                ? "Đã bật mở khóa app bằng \(bioKind.displayName)."
                : "Đã tắt mở khóa app bằng \(bioKind.displayName)."
            HapticFeedback.success()
        } catch {
            securityFeedbackIsError = true
            securityFeedback = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func handleBiometricQuickLoginToggle() async {
        guard !isUpdatingBiometric else { return }
        isUpdatingBiometric = true
        defer { isUpdatingBiometric = false }
        do {
            if bioLoginEnabled {
                try await engineManager.disableBiometricForCurrentUser()
                securityFeedbackIsError = false
                securityFeedback = "Đã tắt đăng nhập nhanh bằng \(bioKind.displayName)."
            } else {
                let ok = try await engineManager.enrollBiometricForCurrentUser()
                securityFeedbackIsError = !ok
                securityFeedback = ok
                    ? "Đã bật đăng nhập nhanh bằng \(bioKind.displayName)."
                    : "Máy chủ không xác nhận đăng ký khóa sinh trắc học."
            }
            HapticFeedback.success()
        } catch {
            securityFeedbackIsError = true
            securityFeedback = EngineManager.formatCoreError(error)
        }
    }
}
