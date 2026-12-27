import CoreLocation
import Foundation

/// Manages foreground & opt-in background CoreLocation updates (`NSLocationAlwaysAndWhenInUseUsageDescription`),
/// throttles background GPS syncs to the Rust Core, and guards `allowsBackgroundLocationUpdates` strictly behind `.authorizedAlways`.
@MainActor
final class LocationTrackerService: NSObject, ObservableObject, CLLocationManagerDelegate {
    static let shared = LocationTrackerService()

    private static let bgEnabledDefaultsKey = "com.doffzuck.ios.bg_location_enabled_v1"

    @Published var authorizationStatus: CLAuthorizationStatus
    @Published var isLocating: Bool = false
    @Published var isBackgroundTrackingEnabled: Bool

    private let manager = CLLocationManager()
    private let geocoder = CLGeocoder()
    private var pendingLocationContinuation: CheckedContinuation<CLLocation, Error>?
    private var pendingAuthContinuation: CheckedContinuation<CLAuthorizationStatus, Never>?
    private var inFlightAuthTask: Task<CLAuthorizationStatus, Never>?
    private var inFlightLocationTask: Task<CLLocation, Error>?
    private var lastBackgroundSyncAt: Date = .distantPast
    private var isSyncingBackgroundUpdate: Bool = false

    private override init() {
        self.authorizationStatus = manager.authorizationStatus
        self.isBackgroundTrackingEnabled = UserDefaults.standard.bool(forKey: Self.bgEnabledDefaultsKey)
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyHundredMeters
        manager.distanceFilter = 250
        manager.pausesLocationUpdatesAutomatically = true
    }

    var isAuthorized: Bool {
        authorizationStatus == .authorizedWhenInUse || authorizationStatus == .authorizedAlways
    }

    var isAlwaysAuthorized: Bool {
        authorizationStatus == .authorizedAlways
    }

    var isDenied: Bool {
        authorizationStatus == .denied || authorizationStatus == .restricted
    }

    func restoreTrackingIfAuthorized() {
        refreshBackgroundMonitoringState()
    }

    func resetOnLogout() {
        isBackgroundTrackingEnabled = false
        UserDefaults.standard.set(false, forKey: Self.bgEnabledDefaultsKey)
        inFlightAuthTask?.cancel()
        inFlightAuthTask = nil
        inFlightLocationTask?.cancel()
        inFlightLocationTask = nil
        lastBackgroundSyncAt = .distantPast
        isSyncingBackgroundUpdate = false
        isLocating = false
        if let cont = pendingAuthContinuation {
            pendingAuthContinuation = nil
            cont.resume(returning: manager.authorizationStatus)
        }
        if let cont = pendingLocationContinuation {
            pendingLocationContinuation = nil
            cont.resume(throwing: CancellationError())
        }
        manager.allowsBackgroundLocationUpdates = false
        manager.stopMonitoringSignificantLocationChanges()
        manager.stopUpdatingLocation()
    }

    func setBackgroundTrackingEnabled(_ enabled: Bool) async -> Bool {
        if enabled {
            let whenInUse = await requestWhenInUseAuthorizationIfNeeded()
            guard whenInUse == .authorizedWhenInUse || whenInUse == .authorizedAlways else {
                isBackgroundTrackingEnabled = false
                UserDefaults.standard.set(false, forKey: Self.bgEnabledDefaultsKey)
                refreshBackgroundMonitoringState()
                return false
            }
            let always = await requestAlwaysAuthorizationIfNeeded()
            let granted = (always == .authorizedAlways)
            isBackgroundTrackingEnabled = granted
            UserDefaults.standard.set(granted, forKey: Self.bgEnabledDefaultsKey)
            refreshBackgroundMonitoringState()
            return granted
        } else {
            isBackgroundTrackingEnabled = false
            UserDefaults.standard.set(false, forKey: Self.bgEnabledDefaultsKey)
            refreshBackgroundMonitoringState()
            return false
        }
    }

    func requestWhenInUseAuthorizationIfNeeded() async -> CLAuthorizationStatus {
        let current = manager.authorizationStatus
        self.authorizationStatus = current
        guard current == .notDetermined else { return current }

        if let existing = inFlightAuthTask {
            return await existing.value
        }
        let task = Task<CLAuthorizationStatus, Never> {
            await withCheckedContinuation { continuation in
                self.pendingAuthContinuation = continuation
                self.manager.requestWhenInUseAuthorization()
            }
        }
        inFlightAuthTask = task
        defer { inFlightAuthTask = nil }
        return await task.value
    }

    func requestAlwaysAuthorizationIfNeeded() async -> CLAuthorizationStatus {
        let current = manager.authorizationStatus
        self.authorizationStatus = current
        if current == .authorizedAlways {
            return current
        }
        guard current == .authorizedWhenInUse else {
            return current
        }

        if let existing = inFlightAuthTask {
            return await existing.value
        }
        let task = Task<CLAuthorizationStatus, Never> {
            await withCheckedContinuation { continuation in
                self.pendingAuthContinuation = continuation
                self.manager.requestAlwaysAuthorization()
                // If user selects "Keep Only When Using", CoreLocation may not fire didChangeAuthorization.
                Task { @MainActor [weak self] in
                    try? await Task.sleep(nanoseconds: 12_000_000_000)
                    guard let self, let pending = self.pendingAuthContinuation else { return }
                    self.pendingAuthContinuation = nil
                    pending.resume(returning: self.manager.authorizationStatus)
                }
            }
        }
        inFlightAuthTask = task
        defer { inFlightAuthTask = nil }
        return await task.value
    }

    func fetchCurrentLocationAndArea() async throws -> (latitude: Double, longitude: Double, cityDistrict: String) {
        let status = await requestWhenInUseAuthorizationIfNeeded()
        guard status == .authorizedWhenInUse || status == .authorizedAlways else {
            throw SoulLinkError.InvalidInput(
                reason: "Cần cấp quyền Vị trí để chia sẻ và tìm bạn bè lân cận."
            )
        }

        isLocating = true
        defer { isLocating = false }

        let location: CLLocation
        if let recent = manager.location, abs(recent.timestamp.timeIntervalSinceNow) < 45 {
            location = recent
        } else if let existing = inFlightLocationTask {
            location = try await existing.value
        } else {
            let task = Task<CLLocation, Error> {
                try await withCheckedThrowingContinuation { continuation in
                    self.pendingLocationContinuation = continuation
                    self.manager.requestLocation()
                    Task { @MainActor [weak self] in
                        try? await Task.sleep(nanoseconds: 15_000_000_000)
                        guard let self, let pending = self.pendingLocationContinuation else { return }
                        self.pendingLocationContinuation = nil
                        pending.resume(throwing: SoulLinkError.Network(
                            reason: "Không lấy được vị trí GPS (hết thời gian chờ 15 giây)."
                        ))
                    }
                }
            }
            inFlightLocationTask = task
            defer { inFlightLocationTask = nil }
            location = try await task.value
        }

        let areaName = await reverseGeocodeArea(for: location)
        return (location.coordinate.latitude, location.coordinate.longitude, areaName)
    }

    private func refreshBackgroundMonitoringState() {
        let status = manager.authorizationStatus
        self.authorizationStatus = status

        if status == .authorizedAlways && isBackgroundTrackingEnabled {
            manager.allowsBackgroundLocationUpdates = true
            manager.startMonitoringSignificantLocationChanges()
        } else {
            manager.allowsBackgroundLocationUpdates = false
            manager.stopMonitoringSignificantLocationChanges()
        }
    }

    private func handlePassiveLocationUpdate(_ location: CLLocation) {
        guard isBackgroundTrackingEnabled,
              manager.authorizationStatus == .authorizedAlways,
              EngineManager.shared.stage == .main,
              let engine = EngineManager.shared.engine,
              engine.getMyLocationState()?.isSharingEnabled == true,
              !isSyncingBackgroundUpdate else {
            return
        }
        guard Date().timeIntervalSince(lastBackgroundSyncAt) >= 180 else {
            return
        }
        isSyncingBackgroundUpdate = true
        lastBackgroundSyncAt = Date()

        Task { @MainActor [weak self] in
            guard let self else { return }
            defer { self.isSyncingBackgroundUpdate = false }
            let area = await self.reverseGeocodeArea(for: location)
            _ = try? await engine.updateMyLocation(
                lat: location.coordinate.latitude,
                lng: location.coordinate.longitude,
                cityDistrict: area,
                isSharing: true
            )
        }
    }

    private func reverseGeocodeArea(for location: CLLocation) async -> String {
        do {
            let placemarks = try await geocoder.reverseGeocodeLocation(location)
            if let first = placemarks.first {
                let parts = [
                    first.subLocality,
                    first.subAdministrativeArea,
                    first.locality,
                    first.administrativeArea,
                ]
                .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }

                var unique: [String] = []
                for p in parts where !unique.contains(where: { $0.caseInsensitiveCompare(p) == .orderedSame }) {
                    unique.append(p)
                }
                if !unique.isEmpty {
                    return unique.prefix(2).joined(separator: ", ")
                }
            }
        } catch {
            // Fallback to coordinate label
        }
        return String(format: "%.4f, %.4f", location.coordinate.latitude, location.coordinate.longitude)
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let newStatus = manager.authorizationStatus
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.authorizationStatus = newStatus
            self.refreshBackgroundMonitoringState()
            if newStatus != .notDetermined, let cont = self.pendingAuthContinuation {
                self.pendingAuthContinuation = nil
                cont.resume(returning: newStatus)
            }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let latest = locations.last else { return }
        Task { @MainActor [weak self] in
            guard let self else { return }
            if let cont = self.pendingLocationContinuation {
                self.pendingLocationContinuation = nil
                cont.resume(returning: latest)
            } else {
                self.handlePassiveLocationUpdate(latest)
            }
        }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        Task { @MainActor [weak self] in
            guard let self else { return }
            if let cont = self.pendingLocationContinuation {
                self.pendingLocationContinuation = nil
                cont.resume(throwing: error)
            }
        }
    }
}
