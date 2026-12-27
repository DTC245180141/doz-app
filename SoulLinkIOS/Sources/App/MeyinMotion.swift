import SwiftUI

/// Quy chuẩn animation & transition dùng chung trên Meyin iOS (tương thích iOS 16.0+,
/// đồng bộ đường cong emphasized decelerate với Android và chỉ animate thuộc tính GPU nhẹ).
enum MeyinMotion {
    /// Đường cong chuẩn (0.2, 0.0, 0.0, 1.0) — không nảy gắt, tương đương `.smooth` trên iOS 17+.
    static let standard: Animation = .timingCurve(0.2, 0.0, 0.0, 1.0, duration: 0.24)
    /// Trượt drawer / overlay / modal nhẹ nhàng.
    static let panel: Animation = .timingCurve(0.2, 0.0, 0.0, 1.0, duration: 0.26)
    /// Chuyển mờ cực nhẹ khi đổi tab dưới cùng (giữ nguyên state, không chớp).
    static let tabFade: Animation = .timingCurve(0.2, 0.0, 0.0, 1.0, duration: 0.18)
    /// Hiện / ẩn thanh MiniMusicPlayer từ cạnh dưới.
    static let miniPlayer: Animation = .timingCurve(0.2, 0.0, 0.0, 1.0, duration: 0.24)
    /// Phản hồi thu nhỏ nhẹ khi nhấn giữ nút.
    static let press: Animation = .timingCurve(0.2, 0.0, 0.0, 1.0, duration: 0.12)

    /// Khoảng chờ nhẹ giúp animation chuyển tab hoàn tất trước khi khởi chạy tác vụ load media nặng.
    static let tabTransitionDelayNs: UInt64 = 190_000_000
    /// Khoảng chờ nhẹ giúp drawer trượt xong trước khi quét dung lượng bộ nhớ đệm.
    static let panelTransitionDelayNs: UInt64 = 270_000_000

    static func effective(_ animation: Animation, reduceMotion: Bool) -> Animation? {
        reduceMotion ? nil : animation
    }
}

extension AnyTransition {
    static let meyinDrawer: AnyTransition = .move(edge: .leading)
    static let meyinTrailingOverlay: AnyTransition = .move(edge: .trailing).combined(with: .opacity)
    static let meyinMiniPlayer: AnyTransition = .move(edge: .bottom).combined(with: .opacity)
    static let meyinFade: AnyTransition = .opacity
}

/// ButtonStyle dùng chung tạo phản hồi đàn hồi nhẹ (`scaleEffect(0.97)`) trên GPU.
struct MeyinPressScaleButtonStyle: ButtonStyle {
    var pressedScale: CGFloat = 0.97
    var pressedOpacity: Double = 0.92

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? pressedScale : 1.0)
            .opacity(configuration.isPressed ? pressedOpacity : 1.0)
            .animation(MeyinMotion.press, value: configuration.isPressed)
    }
}

extension ButtonStyle where Self == MeyinPressScaleButtonStyle {
    static var meyinPress: MeyinPressScaleButtonStyle {
        MeyinPressScaleButtonStyle()
    }
}
