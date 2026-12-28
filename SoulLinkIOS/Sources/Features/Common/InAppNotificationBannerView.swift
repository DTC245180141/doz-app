import SwiftUI
import UIKit

enum InAppBannerCategory: String, Equatable {
    case message
    case call
    case interaction
    case couple
    case security

    var systemImage: String {
        switch self {
        case .message: return "bubble.left.fill"
        case .call: return "phone.fill"
        case .interaction: return "bell.badge.fill"
        case .couple: return "heart.fill"
        case .security: return "lock.shield.fill"
        }
    }

    var accentColor: Color {
        switch self {
        case .message: return AppPalette.primary
        case .call: return AppPalette.success
        case .interaction: return AppPalette.secondary
        case .couple: return Color(red: 1.0, green: 0.29, blue: 0.48)
        case .security: return AppPalette.warning
        }
    }
}

struct InAppBannerNotification: Identifiable, Equatable {
    let id: String
    let title: String
    let body: String
    let category: InAppBannerCategory
    let avatarUrl: String?
    let directPeerId: String?
    let groupId: String?
    let openCouple: Bool
    let openNotifications: Bool
    let targetTab: MainTab?
    let postId: String?
    let commentId: String?
    let createdAt: Date

    init(
        id: String = UUID().uuidString,
        title: String,
        body: String,
        category: InAppBannerCategory,
        avatarUrl: String? = nil,
        directPeerId: String? = nil,
        groupId: String? = nil,
        openCouple: Bool = false,
        openNotifications: Bool = false,
        targetTab: MainTab? = nil,
        postId: String? = nil,
        commentId: String? = nil,
        createdAt: Date = Date()
    ) {
        self.id = id
        self.title = title
        self.body = body
        self.category = category
        self.avatarUrl = avatarUrl
        self.directPeerId = directPeerId
        self.groupId = groupId
        self.openCouple = openCouple
        self.openNotifications = openNotifications
        self.targetTab = targetTab
        self.postId = postId
        self.commentId = commentId
        self.createdAt = createdAt
    }
}

/// Banner thông báo nổi chuẩn 100% Liquid Glass của iOS:
/// - Tái sử dụng modifier `.liquidGlass(...)` chung từ `AppTheme.swift`
/// - `.ultraThinMaterial`, viền sáng mảnh specular hairline, bóng đổ mềm
/// - Tự động thu gọn sau 3.5 giây, vuốt lên để tắt ngay, nhấn để mở đúng màn hình
/// - Kèm phản hồi rung nhẹ (Haptic Feedback) chuẩn iOS
struct InAppNotificationBannerHost: View {
    let banner: InAppBannerNotification?
    let onDismiss: () -> Void
    let onTap: (InAppBannerNotification) -> Void

    @Environment(\.colorScheme) private var colorScheme
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @State private var dragOffsetY: CGFloat = 0

    private let autoDismissSeconds: Double = 3.5

    var body: some View {
        VStack(spacing: 0) {
            if let active = banner {
                bannerCard(active)
                    .padding(.horizontal, layoutMetrics.horizontalPadding)
                    .padding(.top, 6)
                    .offset(y: dragOffsetY)
                    .transition(
                        .asymmetric(
                            insertion: .move(edge: .top).combined(with: .opacity).combined(with: .scale(scale: 0.96)),
                            removal: .move(edge: .top).combined(with: .opacity)
                        )
                    )
                    .gesture(
                        DragGesture(minimumDistance: 8)
                            .onChanged { value in
                                if value.translation.height < 0 {
                                    dragOffsetY = value.translation.height
                                }
                            }
                            .onEnded { value in
                                if value.translation.height < -32 || value.predictedEndTranslation.height < -80 {
                                    withAnimation(.spring(response: 0.28, dampingFraction: 0.85)) {
                                        dragOffsetY = -120
                                    }
                                    onDismiss()
                                } else {
                                    withAnimation(.spring(response: 0.3, dampingFraction: 0.78)) {
                                        dragOffsetY = 0
                                    }
                                }
                            }
                    )
                    .onTapGesture {
                        HapticFeedback.light()
                        onTap(active)
                        onDismiss()
                    }
                    .task(id: active.id) {
                        dragOffsetY = 0
                        if active.category == .security {
                            UINotificationFeedbackGenerator().notificationOccurred(.warning)
                        } else {
                            HapticFeedback.light()
                        }
                        try? await Task.sleep(nanoseconds: UInt64(autoDismissSeconds * 1_000_000_000))
                        guard !Task.isCancelled else { return }
                        onDismiss()
                    }
            }
            Spacer(minLength: 0)
        }
        .animation(.spring(response: 0.42, dampingFraction: 0.78), value: banner?.id)
        .allowsHitTesting(banner != nil)
    }

    @ViewBuilder
    private func bannerCard(_ item: InAppBannerNotification) -> some View {
        VStack(spacing: 6) {
            HStack(spacing: 12) {
                leadingVisual(item)

                VStack(alignment: .leading, spacing: 2) {
                    Text(item.title)
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)

                    Text(item.body)
                        .font(.caption)
                        .foregroundColor(colorScheme == .dark ? Color.white.opacity(0.82) : AppPalette.textSecondary)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                Circle()
                    .fill(item.category.accentColor)
                    .frame(width: 8, height: 8)
            }

            // Thanh gợi ý vuốt lên để đóng
            Capsule()
                .fill(colorScheme == .dark ? Color.white.opacity(0.32) : Color.black.opacity(0.18))
                .frame(width: 34, height: 3.5)
        }
        .padding(.horizontal, 14)
        .padding(.top, 12)
        .padding(.bottom, 8)
        .frame(maxWidth: .infinity)
        .liquidGlass(
            cornerRadius: 22,
            variant: .ultraThin,
            isDarkSurface: colorScheme == .dark,
            shadowRadius: 16,
            shadowY: 8
        )
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(item.title). \(item.body)")
    }

    @ViewBuilder
    private func leadingVisual(_ item: InAppBannerNotification) -> some View {
        if let avatar = item.avatarUrl, !avatar.isEmpty {
            AvatarCircleView(
                avatarUrl: avatar,
                displayName: item.title,
                size: 40
            )
            .overlay(
                Circle()
                    .stroke(Color.white.opacity(colorScheme == .dark ? 0.25 : 0.6), lineWidth: 0.75)
            )
        } else {
            ZStack {
                Circle()
                    .fill(item.category.accentColor.opacity(colorScheme == .dark ? 0.22 : 0.14))
                    .frame(width: 40, height: 40)
                Image(systemName: item.category.systemImage)
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundColor(item.category.accentColor)
            }
        }
    }
}
