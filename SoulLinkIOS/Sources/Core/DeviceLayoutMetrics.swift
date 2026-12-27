import Darwin
import SwiftUI
import UIKit

/// Centralized iPhone hardware detection & adaptive layout metrics for iPhone X through iPhone 18 Pro Max.
@MainActor
final class DeviceLayoutMetrics: ObservableObject {
    static let shared = DeviceLayoutMetrics()

    enum SizeClass: String, Equatable {
        /// width <= 375 pt (iPhone X, XS, 11 Pro, 12 mini, 13 mini, SE)
        case compact
        /// width 390...402 pt (iPhone 12, 13, 14, 15, 16, 17, 18 / Pro)
        case standard
        /// width 414...440+ pt (iPhone XR, 11, XS Max, 11–18 Plus, Air & Pro Max)
        case large

        var displayName: String {
            switch self {
            case .compact:
                return "Compact (≤375pt)"
            case .standard:
                return "Standard (390–402pt)"
            case .large:
                return "Large (414–440pt)"
            }
        }
    }

    /// Raw utsname.machine identifier (e.g. "iPhone15,3", "iPhone17,2")
    let machineIdentifier: String

    /// Human-readable iPhone model name with UIScreen.main.bounds fallback
    let deviceModelName: String

    @Published private(set) var screenWidth: CGFloat
    @Published private(set) var screenHeight: CGFloat
    @Published private(set) var sizeClass: SizeClass

    private init() {
        let initialBounds = Self.currentScreenBounds()
        let width = min(initialBounds.width, initialBounds.height)
        let height = max(initialBounds.width, initialBounds.height)
        let machine = Self.readHardwareMachineIdentifier()

        self.machineIdentifier = machine
        self.screenWidth = width
        self.screenHeight = height
        self.sizeClass = Self.classify(width: width)
        self.deviceModelName = Self.resolveModelName(
            machine: machine,
            screenWidth: width,
            screenHeight: height
        )
    }

    // MARK: - Live Geometry Synchronization

    /// Keeps layout metrics synced with actual SwiftUI root window bounds.
    func update(for size: CGSize) {
        guard size.width > 0, size.height > 0 else { return }
        let roundedW = size.width.rounded()
        let roundedH = size.height.rounded()
        guard abs(roundedW - screenWidth.rounded()) >= 1 || abs(roundedH - screenHeight.rounded()) >= 1 else {
            return
        }
        screenWidth = size.width
        screenHeight = size.height
        let nextClass = Self.classify(width: size.width)
        if nextClass != sizeClass {
            sizeClass = nextClass
        }
    }

    // MARK: - Adaptive Layout Tokens

    var isCompact: Bool { sizeClass == .compact }
    var isStandard: Bool { sizeClass == .standard }
    var isLarge: Bool { sizeClass == .large }

    /// Outer horizontal margin for tab screens (12pt compact, 16pt standard, 18pt large)
    var horizontalPadding: CGFloat {
        switch sizeClass {
        case .compact: return 12
        case .standard: return 16
        case .large: return 18
        }
    }

    /// Inner padding for solid cards
    var cardPadding: CGFloat {
        switch sizeClass {
        case .compact: return 12
        case .standard: return 14
        case .large: return 16
        }
    }

    /// Vertical spacing between stacked cards/sections
    var sectionSpacing: CGFloat {
        switch sizeClass {
        case .compact: return 12
        case .standard: return 14
        case .large: return 16
        }
    }

    /// Grid column spacing
    var gridSpacing: CGFloat {
        switch sizeClass {
        case .compact: return 10
        case .standard: return 12
        case .large: return 14
        }
    }

    /// Top header 1:1 circular action button diameter
    var headerIconSize: CGFloat {
        switch sizeClass {
        case .compact: return 34
        case .standard: return 36
        case .large: return 38
        }
    }

    /// Top header action glyph font size
    var headerIconFontSize: CGFloat {
        switch sizeClass {
        case .compact: return 14
        case .standard: return 15
        case .large: return 16
        }
    }

    /// Brand title ("Meyin") font size in top header
    var brandTitleFontSize: CGFloat {
        switch sizeClass {
        case .compact: return 20
        case .standard: return 22
        case .large: return 24
        }
    }

    /// Story bar avatar diameter
    var storyAvatarSize: CGFloat {
        switch sizeClass {
        case .compact: return 54
        case .standard: return 60
        case .large: return 64
        }
    }

    /// Story bar item column width
    var storyItemWidth: CGFloat {
        switch sizeClass {
        case .compact: return 62
        case .standard: return 68
        case .large: return 72
        }
    }

    /// Adaptive typography scale (1 step smaller on compact iPhones)
    var headlineFont: Font {
        switch sizeClass {
        case .compact: return .subheadline.weight(.bold)
        case .standard: return .headline
        case .large: return .headline
        }
    }

    var bodyFont: Font {
        switch sizeClass {
        case .compact: return .subheadline
        case .standard: return .body
        case .large: return .body
        }
    }

    var subheadlineFont: Font {
        switch sizeClass {
        case .compact: return .footnote
        case .standard: return .subheadline
        case .large: return .subheadline
        }
    }

    var captionFont: Font {
        switch sizeClass {
        case .compact: return .caption2
        case .standard: return .caption
        case .large: return .caption
        }
    }

    /// Minimum bottom clearance (>= 104pt) for ScrollView/List content inside the 5 main tabs
    var bottomTabBarClearance: CGFloat {
        switch sizeClass {
        case .compact: return 104
        case .standard: return 110
        case .large: return 116
        }
    }

    /// Actual top safe area inset from the key UIWindow (handles Dynamic Island 59pt, notch 47pt, SE 20pt).
    var safeAreaTopInset: CGFloat {
        let windows = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap { $0.windows }
        let top = windows.first(where: { $0.isKeyWindow })?.safeAreaInsets.top
            ?? windows.first?.safeAreaInsets.top
            ?? 47
        return top > 0 ? top : 47
    }

    /// Formatted viewport & size-class summary for Profile / Settings diagnostics
    var resolutionSummary: String {
        "\(Int(screenWidth.rounded())) × \(Int(screenHeight.rounded())) pt · \(sizeClass.displayName)"
    }

    // MARK: - Classification & Hardware Lookup

    static func classify(width: CGFloat) -> SizeClass {
        if width <= 375 {
            return .compact
        } else if width <= 408 {
            return .standard
        } else {
            return .large
        }
    }

    private static func currentScreenBounds() -> CGRect {
        if let windowScene = UIApplication.shared.connectedScenes
            .compactMap({ $0 as? UIWindowScene })
            .first {
            return windowScene.screen.bounds
        }
        return UIScreen.main.bounds
    }

    static func readHardwareMachineIdentifier() -> String {
        var systemInfo = utsname()
        uname(&systemInfo)
        let raw = withUnsafePointer(to: &systemInfo.machine) { ptr in
            ptr.withMemoryRebound(to: CChar.self, capacity: Int(_SYS_NAMELEN)) { cString in
                String(cString: cString)
            }
        }
        let cleaned = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned == "x86_64" || cleaned == "arm64" || cleaned == "i386" {
            if let simId = ProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"]?
                .trimmingCharacters(in: .whitespacesAndNewlines),
               !simId.isEmpty {
                return simId
            }
        }
        return cleaned
    }

    static func resolveModelName(
        machine: String,
        screenWidth: CGFloat,
        screenHeight: CGFloat
    ) -> String {
        if let known = knownIPhoneModels[machine] {
            return known
        }
        return fallbackModelName(
            machine: machine,
            width: Int(screenWidth.rounded()),
            height: Int(screenHeight.rounded())
        )
    }

    private static func fallbackModelName(machine: String, width: Int, height: Int) -> String {
        let sizeBucket: String
        switch (width, height) {
        case (375, 812):
            sizeBucket = "iPhone X / XS / 11 Pro / mini"
        case (375, 667):
            sizeBucket = "iPhone SE"
        case (390, 844):
            sizeBucket = "iPhone 12 / 13 / 14"
        case (393, 852):
            sizeBucket = "iPhone 14 Pro / 15 / 16"
        case (402, 874):
            sizeBucket = "iPhone 16 Pro / 17 Pro / 18 Pro"
        case (414, 896):
            sizeBucket = "iPhone XR / 11 / XS Max"
        case (420, 912):
            sizeBucket = "iPhone Air"
        case (428, 926):
            sizeBucket = "iPhone 12–14 Plus / Pro Max"
        case (430, 932):
            sizeBucket = "iPhone 14–16 Plus / Pro Max"
        case (440, 956):
            sizeBucket = "iPhone 16–18 Pro Max"
        default:
            if width <= 375 {
                sizeBucket = "iPhone Compact (\(width)×\(height)pt)"
            } else if width <= 408 {
                sizeBucket = "iPhone Standard (\(width)×\(height)pt)"
            } else {
                sizeBucket = "iPhone Large (\(width)×\(height)pt)"
            }
        }

        if machine.isEmpty || machine == "x86_64" || machine == "arm64" || machine == "i386" {
            return sizeBucket
        }
        return "\(sizeBucket) (\(machine))"
    }

    private static let knownIPhoneModels: [String: String] = [
        // iPhone X / XS / XR / 11
        "iPhone10,3": "iPhone X",
        "iPhone10,6": "iPhone X",
        "iPhone11,2": "iPhone XS",
        "iPhone11,4": "iPhone XS Max",
        "iPhone11,6": "iPhone XS Max",
        "iPhone11,8": "iPhone XR",
        "iPhone12,1": "iPhone 11",
        "iPhone12,3": "iPhone 11 Pro",
        "iPhone12,5": "iPhone 11 Pro Max",
        "iPhone12,8": "iPhone SE (2nd gen)",

        // iPhone 12 series
        "iPhone13,1": "iPhone 12 mini",
        "iPhone13,2": "iPhone 12",
        "iPhone13,3": "iPhone 12 Pro",
        "iPhone13,4": "iPhone 12 Pro Max",

        // iPhone 13 series & SE 3
        "iPhone14,2": "iPhone 13 Pro",
        "iPhone14,3": "iPhone 13 Pro Max",
        "iPhone14,4": "iPhone 13 mini",
        "iPhone14,5": "iPhone 13",
        "iPhone14,6": "iPhone SE (3rd gen)",

        // iPhone 14 series
        "iPhone14,7": "iPhone 14",
        "iPhone14,8": "iPhone 14 Plus",
        "iPhone15,2": "iPhone 14 Pro",
        "iPhone15,3": "iPhone 14 Pro Max",

        // iPhone 15 series
        "iPhone15,4": "iPhone 15",
        "iPhone15,5": "iPhone 15 Plus",
        "iPhone16,1": "iPhone 15 Pro",
        "iPhone16,2": "iPhone 15 Pro Max",

        // iPhone 16 series
        "iPhone17,1": "iPhone 16 Pro",
        "iPhone17,2": "iPhone 16 Pro Max",
        "iPhone17,3": "iPhone 16",
        "iPhone17,4": "iPhone 16 Plus",
        "iPhone17,5": "iPhone 16e",

        // iPhone 17 series
        "iPhone18,1": "iPhone 17 Pro",
        "iPhone18,2": "iPhone 17 Pro Max",
        "iPhone18,3": "iPhone 17",
        "iPhone18,4": "iPhone 17 Air",

        // iPhone 18 series
        "iPhone19,1": "iPhone 18 Pro",
        "iPhone19,2": "iPhone 18 Pro Max",
        "iPhone19,3": "iPhone 18",
        "iPhone19,4": "iPhone 18 Air",
        "iPhone19,5": "iPhone 18 Plus",
    ]
}
