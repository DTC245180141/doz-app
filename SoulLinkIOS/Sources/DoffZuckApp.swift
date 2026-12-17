import SwiftUI
import UIKit

@main
struct DoffZuckApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @StateObject private var engineManager = EngineManager.shared
    @StateObject private var layoutMetrics = DeviceLayoutMetrics.shared

    init() {
        configureSolidSystemBars()
    }

    var body: some Scene {
        WindowGroup {
            RootRouterView()
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
                .tint(AppPalette.primary)
                .preferredColorScheme(engineManager.preferredAppearance.colorScheme)
        }
    }

    /// Enforce opaque solid navigation and tab bars on iOS 16.0 (avoiding translucent blur materials).
    private func configureSolidSystemBars() {
        let navAppearance = UINavigationBarAppearance()
        navAppearance.configureWithOpaqueBackground()
        navAppearance.backgroundColor = UIColor.systemBackground
        navAppearance.shadowColor = UIColor.separator.withAlphaComponent(0.35)
        UINavigationBar.appearance().standardAppearance = navAppearance
        UINavigationBar.appearance().compactAppearance = navAppearance
        UINavigationBar.appearance().scrollEdgeAppearance = navAppearance

        let tabAppearance = UITabBarAppearance()
        tabAppearance.configureWithOpaqueBackground()
        tabAppearance.backgroundColor = UIColor.systemBackground
        tabAppearance.shadowColor = UIColor.separator.withAlphaComponent(0.35)
        UITabBar.appearance().standardAppearance = tabAppearance
        UITabBar.appearance().scrollEdgeAppearance = tabAppearance
    }
}
