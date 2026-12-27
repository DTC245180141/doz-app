import SwiftUI
import UIKit

enum AppAppearanceMode: String, CaseIterable, Identifiable {
    case dark
    case light
    case system

    var id: String { rawValue }

    var label: String {
        switch self {
        case .dark: return "Tối (OLED)"
        case .light: return "Sáng"
        case .system: return "Hệ thống"
        }
    }

    var systemImage: String {
        switch self {
        case .dark: return "moon.fill"
        case .light: return "sun.max.fill"
        case .system: return "circle.lefthalf.filled"
        }
    }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }

    var next: AppAppearanceMode {
        switch self {
        case .system: return .light
        case .light: return .dark
        case .dark: return .system
        }
    }
}

/// Bảng màu nhấn thương hiệu Meyin dùng đồng bộ trên Android & iOS.
enum MeyinAccent {
    static let purple = Color(red: 139.0 / 255.0, green: 92.0 / 255.0, blue: 246.0 / 255.0)    // #8B5CF6
    static let violet = Color(red: 157.0 / 255.0, green: 123.0 / 255.0, blue: 255.0 / 255.0)   // #9D7BFF
    static let lavender = Color(red: 192.0 / 255.0, green: 132.0 / 255.0, blue: 252.0 / 255.0) // #C084FC
    static let magenta = Color(red: 217.0 / 255.0, green: 70.0 / 255.0, blue: 239.0 / 255.0)   // #D946EF
    static let heart = Color(red: 224.0 / 255.0, green: 64.0 / 255.0, blue: 251.0 / 255.0)     // #E040FB
    static let pink = Color(red: 244.0 / 255.0, green: 63.0 / 255.0, blue: 94.0 / 255.0)       // #F43F5E
    static let brandPink = Color(red: 1.0, green: 95.0 / 255.0, blue: 162.0 / 255.0)           // #FF5FA2
    static let skyBlue = Color(red: 56.0 / 255.0, green: 189.0 / 255.0, blue: 248.0 / 255.0)   // #38BDF8
    static let teal = Color(red: 20.0 / 255.0, green: 184.0 / 255.0, blue: 166.0 / 255.0)      // #14B8A6
    static let tealDeep = Color(red: 15.0 / 255.0, green: 118.0 / 255.0, blue: 110.0 / 255.0)  // #0F766E
    static let onlineGreen = Color(red: 34.0 / 255.0, green: 197.0 / 255.0, blue: 94.0 / 255.0) // #22C55E
    static let redBadge = Color(red: 229.0 / 255.0, green: 57.0 / 255.0, blue: 53.0 / 255.0)   // #E53935

    static var gradient: LinearGradient {
        LinearGradient(
            colors: [violet, pink],
            startPoint: .leading,
            endPoint: .trailing
        )
    }

    static var diagonalGradient: LinearGradient {
        LinearGradient(
            colors: [violet, pink],
            startPoint: .topLeading,
            endPoint: .bottomTrailing
        )
    }

    static func activeNavPillGradient(isDark: Bool) -> LinearGradient {
        LinearGradient(
            colors: isDark
                ? [purple.opacity(0.28), magenta.opacity(0.24)]
                : [Color(red: 243.0 / 255.0, green: 232.0 / 255.0, blue: 1.0),
                   Color(red: 252.0 / 255.0, green: 231.0 / 255.0, blue: 243.0 / 255.0)],
            startPoint: .leading,
            endPoint: .trailing
        )
    }
}

/// Solid, high-contrast color palette supporting iOS Light Mode & pure OLED Dark Mode (#000000).
enum AppPalette {
    static let background = Color(uiColor: UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor.black
            : UIColor(red: 246.0 / 255.0, green: 246.0 / 255.0, blue: 250.0 / 255.0, alpha: 1.0)
    })
    static let canvas = Color(uiColor: UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor.black
            : UIColor.white
    })
    static let surface = Color(uiColor: UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor(red: 18.0 / 255.0, green: 18.0 / 255.0, blue: 20.0 / 255.0, alpha: 1.0)
            : UIColor.white
    })
    static let surfaceElevated = Color(uiColor: UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor(red: 28.0 / 255.0, green: 28.0 / 255.0, blue: 32.0 / 255.0, alpha: 1.0)
            : UIColor(red: 241.0 / 255.0, green: 242.0 / 255.0, blue: 246.0 / 255.0, alpha: 1.0)
    })
    static let card = surface
    static let border = Color(uiColor: UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor(white: 1.0, alpha: 0.14)
            : UIColor(red: 226.0 / 255.0, green: 228.0 / 255.0, blue: 235.0 / 255.0, alpha: 1.0)
    })
    static let textPrimary = Color(uiColor: .label)
    static let textSecondary = Color(uiColor: .secondaryLabel)

    static let primary = Color(red: 244.0 / 255.0, green: 63.0 / 255.0, blue: 94.0 / 255.0)
    static let primarySoft = Color(red: 244.0 / 255.0, green: 63.0 / 255.0, blue: 94.0 / 255.0).opacity(0.14)
    static let secondary = Color(red: 139.0 / 255.0, green: 92.0 / 255.0, blue: 246.0 / 255.0)
    static let accent = secondary
    static let success = Color(red: 0.16, green: 0.62, blue: 0.34)
    static let successSoft = Color(red: 0.16, green: 0.62, blue: 0.34).opacity(0.14)
    static let warning = Color(red: 0.85, green: 0.52, blue: 0.08)
    static let warningSoft = Color(red: 0.85, green: 0.52, blue: 0.08).opacity(0.15)
    static let danger = Color(red: 0.86, green: 0.21, blue: 0.27)
    static let dangerSoft = Color(red: 0.86, green: 0.21, blue: 0.27).opacity(0.14)
}

@MainActor
enum HapticFeedback {
    static func light() {
        let generator = UIImpactFeedbackGenerator(style: .light)
        generator.impactOccurred()
    }

    static func medium() {
        let generator = UIImpactFeedbackGenerator(style: .medium)
        generator.impactOccurred()
    }

    static func success() {
        let generator = UINotificationFeedbackGenerator()
        generator.notificationOccurred(.success)
    }

    static func error() {
        let generator = UINotificationFeedbackGenerator()
        generator.notificationOccurred(.error)
    }
}

struct SolidCardStyle: ViewModifier {
    var cornerRadius: CGFloat = 16
    var padding: CGFloat = 16

    func body(content: Content) -> some View {
        content
            .padding(padding)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .stroke(AppPalette.border.opacity(0.65), lineWidth: 0.6)
            )
    }
}

struct SolidPrimaryButtonStyle: ButtonStyle {
    var isDisabled: Bool = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.subheadline.weight(.semibold))
            .foregroundColor(.white)
            .frame(maxWidth: .infinity)
            .frame(height: 48)
            .background(
                isDisabled
                    ? AppPalette.primary.opacity(0.45)
                    : (configuration.isPressed ? AppPalette.primary.opacity(0.84) : AppPalette.primary)
            )
            .clipShape(Capsule())
            .scaleEffect(configuration.isPressed && !isDisabled ? 0.97 : 1.0)
            .animation(MeyinMotion.press, value: configuration.isPressed)
    }
}

struct SolidSecondaryButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.subheadline.weight(.semibold))
            .foregroundColor(AppPalette.textPrimary)
            .frame(maxWidth: .infinity)
            .frame(height: 44)
            .background(configuration.isPressed ? AppPalette.surfaceElevated : AppPalette.surface)
            .clipShape(Capsule())
            .overlay(
                Capsule()
                    .stroke(AppPalette.border, lineWidth: 0.8)
            )
            .scaleEffect(configuration.isPressed ? 0.97 : 1.0)
            .animation(MeyinMotion.press, value: configuration.isPressed)
    }
}

/// Segmented Control kiểu iOS đồng bộ Android `IosSegmentedControl`.
struct MeyinSegmentedControl: View {
    let options: [String]
    let selectedIndex: Int
    let onSelect: (Int) -> Void
    var height: CGFloat = 36
    var cornerRadius: CGFloat = 10

    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let trackColor = colorScheme == .dark
            ? Color(white: 0.14)
            : Color(red: 233.0 / 255.0, green: 234.0 / 255.0, blue: 240.0 / 255.0)
        let activeColor = colorScheme == .dark
            ? Color(white: 0.28)
            : Color.white

        HStack(spacing: 2) {
            ForEach(Array(options.enumerated()), id: \.offset) { idx, title in
                let isSelected = idx == selectedIndex
                Button {
                    HapticFeedback.light()
                    onSelect(idx)
                } label: {
                    Text(title)
                        .font(.caption.weight(isSelected ? .bold : .medium))
                        .foregroundColor(isSelected ? AppPalette.textPrimary : AppPalette.textSecondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(
                            RoundedRectangle(cornerRadius: max(6, cornerRadius - 2), style: .continuous)
                                .fill(isSelected ? activeColor : Color.clear)
                                .shadow(
                                    color: Color.black.opacity(isSelected && colorScheme == .light ? 0.08 : 0),
                                    radius: 2,
                                    y: 1
                                )
                        )
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(3)
        .frame(height: height)
        .background(trackColor)
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
    }
}

extension View {
    func solidCard(cornerRadius: CGFloat = 16, padding: CGFloat = 16) -> some View {
        modifier(SolidCardStyle(cornerRadius: cornerRadius, padding: padding))
    }

    /// Hiệu ứng kính lỏng (Liquid Glass) dùng cho mini-player, pill nổi và thẻ đặc biệt.
    func liquidGlass(
        cornerRadius: CGFloat = 20,
        variant: LiquidGlassVariant = .ultraThin,
        isDarkSurface: Bool = false,
        shadowRadius: CGFloat = 10,
        shadowY: CGFloat = 4
    ) -> some View {
        modifier(
            LiquidGlassModifier(
                cornerRadius: cornerRadius,
                variant: variant,
                isDarkSurface: isDarkSurface,
                shadowRadius: shadowRadius,
                shadowY: shadowY
            )
        )
    }

    /// Hiệu ứng kính lỏng hình tròn (dùng cho nút tròn nổi).
    func liquidGlassCircle(
        variant: LiquidGlassVariant = .ultraThin,
        isDarkSurface: Bool = false
    ) -> some View {
        modifier(
            LiquidGlassCircleModifier(
                variant: variant,
                isDarkSurface: isDarkSurface
            )
        )
    }
}

enum LiquidGlassVariant {
    case ultraThin
    case thin
    case regular

    var material: Material {
        switch self {
        case .ultraThin: return .ultraThinMaterial
        case .thin: return .thinMaterial
        case .regular: return .regularMaterial
        }
    }
}

/// Reusable Liquid Glass container for floating bars, mini-players, sheets, and pills.
struct LiquidGlassModifier: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    var cornerRadius: CGFloat = 20
    var variant: LiquidGlassVariant = .ultraThin
    var isDarkSurface: Bool = false
    var shadowRadius: CGFloat = 10
    var shadowY: CGFloat = 4

    func body(content: Content) -> some View {
        let dark = isDarkSurface || colorScheme == .dark
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        let borderGradient = LinearGradient(
            colors: dark
                ? [Color.white.opacity(0.24), Color.white.opacity(0.08)]
                : [Color.white.opacity(0.80), AppPalette.border.opacity(0.45)],
            startPoint: .topLeading,
            endPoint: .bottomTrailing
        )

        content
            .background {
                shape
                    .fill(variant.material)
                    .overlay(
                        shape.fill(
                            dark
                                ? Color.black.opacity(isDarkSurface ? 0.35 : 0.18)
                                : Color.white.opacity(0.22)
                        )
                    )
            }
            .clipShape(shape)
            .overlay(
                shape.stroke(borderGradient, lineWidth: 0.75)
            )
            .shadow(
                color: Color.black.opacity(dark ? 0.35 : 0.10),
                radius: shadowRadius,
                x: 0,
                y: shadowY
            )
    }
}

/// Reusable circular Liquid Glass surface for header action icons and floating buttons.
struct LiquidGlassCircleModifier: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme
    var variant: LiquidGlassVariant = .ultraThin
    var isDarkSurface: Bool = false

    func body(content: Content) -> some View {
        let dark = isDarkSurface || colorScheme == .dark
        let borderGradient = LinearGradient(
            colors: dark
                ? [Color.white.opacity(0.24), Color.white.opacity(0.08)]
                : [Color.white.opacity(0.80), AppPalette.border.opacity(0.40)],
            startPoint: .topLeading,
            endPoint: .bottomTrailing
        )

        content
            .background {
                Circle()
                    .fill(variant.material)
                    .overlay(
                        Circle().fill(
                            dark
                                ? Color.black.opacity(isDarkSurface ? 0.32 : 0.16)
                                : Color.white.opacity(0.20)
                        )
                    )
            }
            .clipShape(Circle())
            .overlay(
                Circle().stroke(borderGradient, lineWidth: 0.75)
            )
    }
}
