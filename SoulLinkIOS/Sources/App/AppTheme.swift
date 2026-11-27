import SwiftUI
import UIKit

enum AppAppearanceMode: String, CaseIterable, Identifiable {
    case system
    case light
    case dark

    var id: String { rawValue }

    var label: String {
        switch self {
        case .system: return "Hệ thống"
        case .light: return "Sáng"
        case .dark: return "Tối"
        }
    }

    var systemImage: String {
        switch self {
        case .system: return "circle.lefthalf.filled"
        case .light: return "sun.max.fill"
        case .dark: return "moon.fill"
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

/// Solid, high-contrast color palette supporting iOS Light & Dark Mode with zero translucent blur materials.
enum AppPalette {
    static let background = Color(uiColor: .systemGroupedBackground)
    static let canvas = Color(uiColor: .systemBackground)
    static let surface = Color(uiColor: .secondarySystemGroupedBackground)
    static let surfaceElevated = Color(uiColor: .tertiarySystemGroupedBackground)
    static let border = Color(uiColor: .separator)
    static let textPrimary = Color(uiColor: .label)
    static let textSecondary = Color(uiColor: .secondaryLabel)

    static let primary = Color(red: 0.90, green: 0.24, blue: 0.44)
    static let primarySoft = Color(red: 0.90, green: 0.24, blue: 0.44).opacity(0.14)
    static let secondary = Color(red: 0.34, green: 0.34, blue: 0.84)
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
                    .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
            )
    }
}

struct SolidPrimaryButtonStyle: ButtonStyle {
    var isDisabled: Bool = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.headline)
            .foregroundColor(.white)
            .frame(maxWidth: .infinity)
            .frame(height: 50)
            .background(
                isDisabled
                    ? AppPalette.primary.opacity(0.45)
                    : (configuration.isPressed ? AppPalette.primary.opacity(0.82) : AppPalette.primary)
            )
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }
}

struct SolidSecondaryButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.subheadline.weight(.semibold))
            .foregroundColor(AppPalette.primary)
            .frame(maxWidth: .infinity)
            .frame(height: 46)
            .background(configuration.isPressed ? AppPalette.surfaceElevated : AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(AppPalette.primary.opacity(0.45), lineWidth: 1)
            )
    }
}

extension View {
    func solidCard(cornerRadius: CGFloat = 16, padding: CGFloat = 16) -> some View {
        modifier(SolidCardStyle(cornerRadius: cornerRadius, padding: padding))
    }
}
