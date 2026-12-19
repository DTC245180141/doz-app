import SwiftUI

private enum MeyinBrandColors {
    static let pink = Color(red: 1.0, green: 95.0 / 255.0, blue: 162.0 / 255.0)   // #FF5FA2
    static let purple = Color(red: 139.0 / 255.0, green: 92.0 / 255.0, blue: 246.0 / 255.0) // #8B5CF6
}

/// Nền dọc Meyin1 kèm hiệu ứng ánh sáng gợn sóng nhẹ 60 FPS và lớp giảm chói cho Dark Mode.
struct MeyinLuminousBackground: View {
    var darkScrimOpacity: Double = 0.28
    var lightScrimOpacity: Double = 0.06

    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        GeometryReader { proxy in
            let size = proxy.size
            ZStack {
                Color.black

                Image("MeyinBackground")
                    .resizable()
                    .scaledToFill()
                    .frame(width: size.width, height: size.height)
                    .clipped()

                TimelineView(.animation(minimumInterval: 1.0 / 60.0)) { timeline in
                    let t = timeline.date.timeIntervalSinceReferenceDate
                    let wavePhase = (t / 5.2).truncatingRemainder(dividingBy: 1.0)
                    let ripplePhase = (t / 3.6).truncatingRemainder(dividingBy: 1.0)

                    Canvas { context, canvasSize in
                        let w = canvasSize.width
                        let h = canvasSize.height
                        let center = CGPoint(x: w * 0.5, y: h * 0.48)

                        // 1. Sóng ánh sáng chéo lướt chậm nhẹ nhàng (opacity 0.08 - 0.16)
                        let shift = CGFloat(wavePhase * 2.2 - 0.6) * (w + h)
                        let shimmerGradient = Gradient(colors: [
                            .clear,
                            MeyinBrandColors.pink.opacity(0.09),
                            Color.white.opacity(0.15),
                            MeyinBrandColors.purple.opacity(0.10),
                            .clear,
                        ])
                        context.fill(
                            Path(CGRect(origin: .zero, size: canvasSize)),
                            with: .linearGradient(
                                shimmerGradient,
                                startPoint: CGPoint(x: shift - w * 0.45, y: shift * 0.55 - h * 0.35),
                                endPoint: CGPoint(x: shift + w * 0.35, y: shift * 0.55 + h * 0.45)
                            )
                        )

                        // 2. Gợn sáng lan tỏa dịu mắt từ tâm logo
                        let minRadius = w * 0.18
                        let maxRadius = max(w, h) * 0.68
                        let currentRadius = minRadius + (maxRadius - minRadius) * CGFloat(ripplePhase)
                        let rippleOpacity = max(0.0, (1.0 - ripplePhase) * 0.14)
                        let rippleGradient = Gradient(colors: [
                            .clear,
                            MeyinBrandColors.pink.opacity(rippleOpacity),
                            Color.white.opacity(rippleOpacity * 0.85),
                            .clear,
                        ])
                        let circleRect = CGRect(
                            x: center.x - currentRadius,
                            y: center.y - currentRadius,
                            width: currentRadius * 2,
                            height: currentRadius * 2
                        )
                        context.fill(
                            Path(ellipseIn: circleRect),
                            with: .radialGradient(
                                rippleGradient,
                                center: center,
                                startRadius: max(0, currentRadius * 0.55),
                                endRadius: currentRadius
                            )
                        )
                    }
                    .allowsHitTesting(false)
                }

                let scrim = colorScheme == .dark ? darkScrimOpacity : lightScrimOpacity
                if scrim > 0 {
                    Color.black
                        .opacity(scrim)
                        .allowsHitTesting(false)
                }
            }
            .frame(width: size.width, height: size.height)
            .clipped()
        }
        .ignoresSafeArea()
    }
}

/// Biểu tượng chữ "Y" mềm mại đồng bộ logo Meyin kèm vòng sáng xoay 360° mượt 60 FPS.
struct MeyinLoadingView: View {
    var size: CGFloat = 22
    var isRefreshing: Bool = true
    var tint: Color? = nil

    var body: some View {
        MeyinRefreshIndicator(
            size: size,
            isRefreshing: isRefreshing,
            customTint: tint
        )
    }
}

struct MeyinRefreshIndicator: View {
    var size: CGFloat = 28
    var isRefreshing: Bool = true
    var customTint: Color? = nil

    @State private var isAnimating: Bool = false

    var body: some View {
        let ringOpacity: Double = isRefreshing ? 0.95 : 0.24
        let ringScale: CGFloat = isRefreshing ? 1.0 : 0.86
        let ringStroke = max(1.8, size * 0.095)

        let ringGradientColors: [Color] = {
            if let customTint {
                return [
                    .clear,
                    customTint.opacity(ringOpacity * 0.45),
                    customTint.opacity(ringOpacity),
                    Color.white.opacity(ringOpacity * 0.85),
                    .clear,
                ]
            } else {
                return [
                    .clear,
                    MeyinBrandColors.pink.opacity(ringOpacity * 0.45),
                    MeyinBrandColors.pink.opacity(ringOpacity),
                    MeyinBrandColors.purple.opacity(ringOpacity),
                    Color.white.opacity(ringOpacity * 0.9),
                    .clear,
                ]
            }
        }()

        let yGradient: LinearGradient = {
            if let customTint {
                return LinearGradient(
                    colors: [customTint, customTint.opacity(0.85)],
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )
            } else {
                return LinearGradient(
                    colors: [MeyinBrandColors.pink, MeyinBrandColors.purple],
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )
            }
        }()

        ZStack {
            // Vòng nền mờ cố định
            Circle()
                .stroke(
                    (customTint ?? MeyinBrandColors.purple).opacity(ringOpacity * 0.16),
                    lineWidth: ringStroke * 0.7
                )
                .scaleEffect(ringScale)

            // Vòng sáng tiến trình xoay 360°
            Circle()
                .trim(from: 0.0, to: 0.72)
                .stroke(
                    AngularGradient(
                        gradient: Gradient(colors: ringGradientColors),
                        center: .center
                    ),
                    style: StrokeStyle(lineWidth: ringStroke, lineCap: .round)
                )
                .scaleEffect(ringScale)
                .rotationEffect(.degrees(isRefreshing && isAnimating ? 360 : 0))
                .animation(
                    isRefreshing
                        ? .linear(duration: 1.05).repeatForever(autoreverses: false)
                        : .easeOut(duration: 0.25),
                    value: isAnimating
                )

            // Chữ "Y" mềm mại bo tròn nét
            MeyinYGlyphShape()
                .stroke(
                    yGradient,
                    style: StrokeStyle(
                        lineWidth: max(2.0, size * 0.125),
                        lineCap: .round,
                        lineJoin: .round
                    )
                )
                .shadow(
                    color: (customTint ?? MeyinBrandColors.pink).opacity(0.28),
                    radius: size * 0.08
                )
        }
        .frame(width: size, height: size)
        .animation(.easeInOut(duration: 0.25), value: isRefreshing)
        .onAppear {
            if isRefreshing {
                isAnimating = true
            }
        }
        .onChange(of: isRefreshing) { active in
            isAnimating = active
        }
    }
}

private struct MeyinYGlyphShape: Shape {
    func path(in rect: CGRect) -> Path {
        let w = rect.width
        let h = rect.height
        let centerX = rect.midX
        let yTop = rect.minY + h * 0.28
        let yMid = rect.minY + h * 0.53
        let yBottom = rect.minY + h * 0.74
        let yLeft = rect.minX + w * 0.30
        let yRight = rect.minX + w * 0.70

        var path = Path()
        path.move(to: CGPoint(x: yLeft, y: yTop))
        path.addQuadCurve(
            to: CGPoint(x: centerX, y: yMid),
            control: CGPoint(x: rect.minX + w * 0.36, y: rect.minY + h * 0.45)
        )
        path.addLine(to: CGPoint(x: centerX, y: yBottom))

        path.move(to: CGPoint(x: yRight, y: yTop))
        path.addQuadCurve(
            to: CGPoint(x: centerX, y: yMid),
            control: CGPoint(x: rect.minX + w * 0.64, y: rect.minY + h * 0.45)
        )
        return path
    }
}
