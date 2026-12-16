import AVFoundation
import CoreLocation
import SwiftUI
import UIKit

// MARK: - Shared Vector QR Matrix Renderer

/// Renders an ISO/IEC 18004 `QrMatrixRecord` returned by `SoulLinkEngine.generateQrMatrix(text:)`
/// with crisp pixel-aligned modules and a quiet zone.
struct QrMatrixView: View {
    let matrix: QrMatrixRecord
    var foregroundColor: Color = .black
    var backgroundColor: Color = .white

    var body: some View {
        Canvas { context, canvasSize in
            let dim = Int(matrix.size)
            guard dim > 0 else { return }
            let bytes = [UInt8](matrix.modules)
            guard bytes.count >= dim * dim else { return }

            let quietZone = 2
            let totalModules = dim + quietZone * 2
            let side = min(canvasSize.width, canvasSize.height)
            let moduleSize = side / CGFloat(totalModules)
            let offsetX = (canvasSize.width - side) / 2.0
            let offsetY = (canvasSize.height - side) / 2.0

            context.fill(
                Path(CGRect(origin: .zero, size: canvasSize)),
                with: .color(backgroundColor)
            )

            var darkPath = Path()
            for row in 0..<dim {
                for col in 0..<dim {
                    if bytes[row * dim + col] != 0 {
                        let rect = CGRect(
                            x: offsetX + CGFloat(col + quietZone) * moduleSize,
                            y: offsetY + CGFloat(row + quietZone) * moduleSize,
                            width: ceil(moduleSize),
                            height: ceil(moduleSize)
                        )
                        darkPath.addRect(rect)
                    }
                }
            }
            context.fill(darkPath, with: .color(foregroundColor))
        }
    }
}

// MARK: - Shared AVFoundation QR Camera Scanner

struct CameraQrScannerView: View {
    var isPaused: Bool = false
    let onDetected: (String) -> Void
    let onError: (String) -> Void

    @State private var permissionStatus: AVAuthorizationStatus = AVCaptureDevice.authorizationStatus(for: .video)
    @State private var cameraUnavailableMessage: String?

    var body: some View {
        ZStack {
            Color.black

            switch permissionStatus {
            case .authorized:
                if let cameraUnavailableMessage {
                    scannerMessageOverlay(
                        icon: "camera.metering.unknown",
                        message: cameraUnavailableMessage,
                        showSettingsButton: false
                    )
                } else {
                    QrCapturePreviewRepresentable(
                        isPaused: isPaused,
                        onDetected: onDetected,
                        onCameraError: { err in
                            cameraUnavailableMessage = err
                            onError(err)
                        }
                    )
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(AppPalette.primary, lineWidth: 2.5)
                        .frame(width: 170, height: 170)
                        .allowsHitTesting(false)
                }

            case .notDetermined:
                VStack(spacing: 12) {
                    Image(systemName: "qrcode.viewfinder")
                        .font(.system(size: 34))
                        .foregroundColor(AppPalette.primary)
                    Text("Cần quyền truy cập Camera để quét mã QR.")
                        .font(.caption)
                        .foregroundColor(.white)
                        .multilineTextAlignment(.center)
                    Button("Cấp quyền Camera") {
                        AVCaptureDevice.requestAccess(for: .video) { granted in
                            DispatchQueue.main.async {
                                permissionStatus = granted ? .authorized : .denied
                            }
                        }
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundColor(.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 8)
                    .background(AppPalette.primary)
                    .clipShape(Capsule())
                }
                .padding(16)

            default:
                scannerMessageOverlay(
                    icon: "video.slash.fill",
                    message: "Quyền Camera đang bị từ chối. Hãy mở Cài đặt iOS để cấp quyền Camera cho DoffZuck.",
                    showSettingsButton: true
                )
            }
        }
        .onAppear {
            permissionStatus = AVCaptureDevice.authorizationStatus(for: .video)
        }
    }

    private func scannerMessageOverlay(icon: String, message: String, showSettingsButton: Bool) -> some View {
        VStack(spacing: 10) {
            Image(systemName: icon)
                .font(.title)
                .foregroundColor(AppPalette.warning)
            Text(message)
                .font(.caption)
                .foregroundColor(.white)
                .multilineTextAlignment(.center)
            if showSettingsButton {
                Button("Mở Cài đặt") {
                    if let url = URL(string: UIApplication.openSettingsURLString) {
                        UIApplication.shared.open(url)
                    }
                }
                .font(.caption.weight(.semibold))
                .foregroundColor(.white)
                .padding(.horizontal, 14)
                .padding(.vertical, 7)
                .background(AppPalette.primary)
                .clipShape(Capsule())
            }
        }
        .padding(16)
    }
}

private struct QrCapturePreviewRepresentable: UIViewControllerRepresentable {
    let isPaused: Bool
    let onDetected: (String) -> Void
    let onCameraError: (String) -> Void

    func makeUIViewController(context: Context) -> QrScannerViewController {
        let vc = QrScannerViewController()
        vc.onDetected = onDetected
        vc.onCameraError = onCameraError
        return vc
    }

    func updateUIViewController(_ uiViewController: QrScannerViewController, context: Context) {
        uiViewController.isScanningPaused = isPaused
        uiViewController.onDetected = onDetected
        uiViewController.onCameraError = onCameraError
    }
}

private final class QrScannerViewController: UIViewController, AVCaptureMetadataOutputObjectsDelegate {
    var isScanningPaused: Bool = false
    var onDetected: ((String) -> Void)?
    var onCameraError: ((String) -> Void)?

    private let captureSession = AVCaptureSession()
    private var previewLayer: AVCaptureVideoPreviewLayer?
    private let sessionQueue = DispatchQueue(label: "com.doffzuck.ios.qr-scanner")
    private var lastDetectedValue: String?
    private var lastDetectedAt: Date = .distantPast
    private var isConfigured: Bool = false

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        configureCaptureSession()
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        previewLayer?.frame = view.bounds
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        sessionQueue.async { [weak self] in
            guard let self, self.isConfigured, !self.captureSession.isRunning else { return }
            self.captureSession.startRunning()
        }
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        sessionQueue.async { [weak self] in
            guard let self, self.captureSession.isRunning else { return }
            self.captureSession.stopRunning()
        }
    }

    private func configureCaptureSession() {
        guard let device = AVCaptureDevice.default(for: .video) else {
            DispatchQueue.main.async { [weak self] in
                self?.onCameraError?("Thiết bị không có camera khả dụng để quét QR.")
            }
            return
        }

        do {
            let input = try AVCaptureDeviceInput(device: device)
            guard captureSession.canAddInput(input) else {
                DispatchQueue.main.async { [weak self] in
                    self?.onCameraError?("Không thể gắn đầu vào camera.")
                }
                return
            }
            captureSession.addInput(input)

            let output = AVCaptureMetadataOutput()
            guard captureSession.canAddOutput(output) else {
                DispatchQueue.main.async { [weak self] in
                    self?.onCameraError?("Không thể khởi tạo bộ đọc mã QR.")
                }
                return
            }
            captureSession.addOutput(output)
            output.setMetadataObjectsDelegate(self, queue: DispatchQueue.main)
            output.metadataObjectTypes = [.qr]

            let layer = AVCaptureVideoPreviewLayer(session: captureSession)
            layer.videoGravity = .resizeAspectFill
            layer.frame = view.bounds
            view.layer.addSublayer(layer)
            previewLayer = layer
            isConfigured = true

            sessionQueue.async { [weak self] in
                self?.captureSession.startRunning()
            }
        } catch {
            DispatchQueue.main.async { [weak self] in
                self?.onCameraError?("Lỗi mở camera: \(error.localizedDescription)")
            }
        }
    }

    func metadataOutput(
        _ output: AVCaptureMetadataOutput,
        didOutput metadataObjects: [AVMetadataObject],
        from connection: AVCaptureConnection
    ) {
        guard !isScanningPaused else { return }
        guard let readable = metadataObjects.first as? AVMetadataMachineReadableCodeObject,
              readable.type == .qr,
              let raw = readable.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty else {
            return
        }

        let now = Date()
        if raw == lastDetectedValue && now.timeIntervalSince(lastDetectedAt) < 2.2 {
            return
        }
        lastDetectedValue = raw
        lastDetectedAt = now
        onDetected?(raw)
    }
}

// MARK: - Shared Personal QR Invite Sheet

struct MyQrInviteSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let title: String
    let payloadText: String
    let subtitle: String

    @State private var matrix: QrMatrixRecord?
    @State private var errorMessage: String?
    @State private var copiedNotice: Bool = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 18) {
                    VStack(spacing: 14) {
                        if let matrix {
                            QrMatrixView(matrix: matrix)
                                .frame(width: 220, height: 220)
                                .padding(14)
                                .background(Color.white)
                                .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                                        .stroke(AppPalette.border.opacity(0.45), lineWidth: 1)
                                )
                        } else if let errorMessage {
                            Text(errorMessage)
                                .font(.caption)
                                .foregroundColor(AppPalette.danger)
                                .multilineTextAlignment(.center)
                        } else {
                            ProgressView()
                                .frame(width: 220, height: 220)
                        }

                        Text(subtitle)
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(AppPalette.textPrimary)
                            .multilineTextAlignment(.center)

                        Text(payloadText)
                            .font(.caption.monospaced())
                            .foregroundColor(AppPalette.textSecondary)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                        Button {
                            UIPasteboard.general.string = payloadText
                            HapticFeedback.success()
                            copiedNotice = true
                        } label: {
                            Label(copiedNotice ? "Đã sao chép liên kết!" : "Sao chép liên kết kết bạn", systemImage: copiedNotice ? "checkmark.circle.fill" : "doc.on.doc")
                        }
                        .buttonStyle(SolidPrimaryButtonStyle())
                    }
                    .frame(maxWidth: .infinity)
                    .solidCard(cornerRadius: 20, padding: 20)
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
            .onAppear {
                generateMatrix()
            }
        }
    }

    private func generateMatrix() {
        guard let engine = engineManager.engine else {
            errorMessage = "Rust Core chưa sẵn sàng."
            return
        }
        do {
            matrix = try engine.generateQrMatrix(text: payloadText)
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}

// MARK: - CoreLocation Helper Service

@MainActor
final class FriendsLocationService: NSObject, ObservableObject, CLLocationManagerDelegate {
    @Published var authorizationStatus: CLAuthorizationStatus
    @Published var isLocating: Bool = false

    private let manager = CLLocationManager()
    private let geocoder = CLGeocoder()
    private var pendingLocationContinuation: CheckedContinuation<CLLocation, Error>?
    private var pendingAuthContinuation: CheckedContinuation<CLAuthorizationStatus, Never>?

    override init() {
        self.authorizationStatus = manager.authorizationStatus
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyHundredMeters
    }

    var isAuthorized: Bool {
        authorizationStatus == .authorizedWhenInUse || authorizationStatus == .authorizedAlways
    }

    var isDenied: Bool {
        authorizationStatus == .denied || authorizationStatus == .restricted
    }

    func requestWhenInUseAuthorizationIfNeeded() async -> CLAuthorizationStatus {
        let current = manager.authorizationStatus
        self.authorizationStatus = current
        guard current == .notDetermined else { return current }

        return await withCheckedContinuation { continuation in
            self.pendingAuthContinuation = continuation
            self.manager.requestWhenInUseAuthorization()
        }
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
        } else {
            location = try await withCheckedThrowingContinuation { continuation in
                self.pendingLocationContinuation = continuation
                self.manager.requestLocation()
            }
        }

        let areaName = await reverseGeocodeArea(for: location)
        return (location.coordinate.latitude, location.coordinate.longitude, areaName)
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
            // Fallback to coordinates label
        }
        return String(format: "%.4f, %.4f", location.coordinate.latitude, location.coordinate.longitude)
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let newStatus = manager.authorizationStatus
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.authorizationStatus = newStatus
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

// MARK: - FriendsAreaViewModel (iOS 16.0 ObservableObject)

@MainActor
final class FriendsAreaViewModel: ObservableObject {
    @Published var friends: [FriendLocationInfo] = []
    @Published var incomingRequests: [PendingFriendRequestRecord] = []
    @Published var outgoingRequests: [PendingFriendRequestRecord] = []
    @Published var searchResults: [UserSearchRecord] = []
    @Published var myLocation: UserLocationRecord?
    @Published var selectedFilterId: String = "all"

    @Published var isLoading: Bool = false
    @Published var isSearching: Bool = false
    @Published var isSyncingLocation: Bool = false
    @Published var processingRequestIds: Set<String> = []
    @Published var sendingRequestUserIds: Set<String> = []

    @Published var errorMessage: String?
    @Published var feedbackBanner: String?
    @Published var feedbackIsError: Bool = false

    private var hasLoadedOnce: Bool = false

    var filterChips: [AreaFilterChipRecord] {
        let inputs = friends.map {
            FriendGeoInput(
                userId: $0.userId,
                cityDistrict: $0.cityDistrict,
                latitude: $0.latitude,
                longitude: $0.longitude,
                distanceKm: $0.distanceKm
            )
        }
        return buildAreaFilterChipsShared(friends: inputs, myArea: myLocation?.cityDistrict ?? "")
    }

    var filteredFriends: [FriendLocationInfo] {
        let chips = filterChips
        let active = chips.first(where: { $0.id == selectedFilterId }) ?? chips.first
        guard let active else { return friends }

        switch active.kind {
        case .all:
            return friends
        case .nearby5km:
            return friends.filter { ($0.distanceKm ?? Double.greatestFiniteMagnitude) <= 5.0 }
        case .area:
            let kw = (active.areaKeyword ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            guard !kw.isEmpty else { return friends }
            return friends.filter { $0.cityDistrict.lowercased().contains(kw) }
        }
    }

    func loadInitialIfNeeded(using engineManager: EngineManager) async {
        if let engine = engineManager.engine {
            if friends.isEmpty {
                friends = engine.getCachedFriendsByArea(areaFilter: nil)
            }
            if myLocation == nil {
                myLocation = engine.getMyLocationState()
            }
        }
        guard !hasLoadedOnce else { return }
        hasLoadedOnce = true
        await refreshAll(using: engineManager)
    }

    func refreshAll(using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !isLoading else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        let loadedFriends = await engine.getFriendsByArea(areaFilter: nil)
        self.friends = loadedFriends
        self.myLocation = engine.getMyLocationState()

        do {
            let snapshot = try await engine.getFriendRequests()
            self.incomingRequests = snapshot.incoming
            self.outgoingRequests = snapshot.outgoing
        } catch {
            self.errorMessage = EngineManager.formatCoreError(error)
        }
    }

    func searchUsers(query: String, using engineManager: EngineManager) async {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            searchResults = []
            return
        }
        guard let engine = engineManager.engine else { return }
        isSearching = true
        errorMessage = nil
        defer { isSearching = false }

        do {
            searchResults = try await engine.searchUsers(query: trimmed)
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }
    }

    func sendFriendRequest(
        targetUserId: String,
        relationType: String = "friend",
        using engineManager: EngineManager
    ) async {
        guard let engine = engineManager.engine, !sendingRequestUserIds.contains(targetUserId) else { return }
        sendingRequestUserIds.insert(targetUserId)
        feedbackBanner = nil
        defer { sendingRequestUserIds.remove(targetUserId) }

        do {
            _ = try await engine.sendFriendRequest(targetUserId: targetUserId, relationType: relationType)
            HapticFeedback.success()
            feedbackIsError = false
            feedbackBanner = relationType == "couple"
                ? "Đã gửi lời mời ghép đôi Couple!"
                : "Đã gửi lời mời kết bạn!"
            searchResults = searchResults.map { item in
                guard item.id == targetUserId else { return item }
                return UserSearchRecord(
                    id: item.id,
                    username: item.username,
                    displayName: item.displayName,
                    publicKeyX25519: item.publicKeyX25519,
                    avatarUrl: item.avatarUrl,
                    bio: item.bio,
                    isOnline: item.isOnline,
                    isVerifiedRealUser: item.isVerifiedRealUser,
                    isPrivate: item.isPrivate,
                    relationStatus: "PENDING",
                    relationType: relationType,
                    moodEmoji: item.moodEmoji,
                    moodText: item.moodText,
                    friendshipId: item.friendshipId
                )
            }
            if let snapshot = try? await engine.getFriendRequests() {
                self.incomingRequests = snapshot.incoming
                self.outgoingRequests = snapshot.outgoing
            }
        } catch {
            HapticFeedback.error()
            feedbackIsError = true
            feedbackBanner = EngineManager.formatCoreError(error)
        }
    }

    func acceptFriendRequest(_ req: PendingFriendRequestRecord, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !processingRequestIds.contains(req.id) else { return }
        processingRequestIds.insert(req.id)
        feedbackBanner = nil
        defer { processingRequestIds.remove(req.id) }

        do {
            let result = try await engine.acceptFriendRequest(requestId: req.id)
            HapticFeedback.success()
            incomingRequests.removeAll { $0.id == req.id }
            feedbackIsError = false
            feedbackBanner = result.couplePaired
                ? "Đã ghép đôi Couple thành công cùng \(req.displayName)!"
                : "Đã kết bạn với \(req.displayName)!"
            self.friends = await engine.getFriendsByArea(areaFilter: nil)
        } catch {
            HapticFeedback.error()
            feedbackIsError = true
            feedbackBanner = EngineManager.formatCoreError(error)
        }
    }

    func rejectFriendRequest(_ req: PendingFriendRequestRecord, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine, !processingRequestIds.contains(req.id) else { return }
        processingRequestIds.insert(req.id)
        feedbackBanner = nil
        defer { processingRequestIds.remove(req.id) }

        do {
            _ = try await engine.rejectFriendRequest(requestId: req.id)
            HapticFeedback.light()
            incomingRequests.removeAll { $0.id == req.id }
            feedbackIsError = false
            feedbackBanner = "Đã từ chối lời mời của \(req.displayName)."
        } catch {
            HapticFeedback.error()
            feedbackIsError = true
            feedbackBanner = EngineManager.formatCoreError(error)
        }
    }

    func syncLocationAndNearby(
        locationService: FriendsLocationService,
        isSharing: Bool,
        using engineManager: EngineManager
    ) async {
        guard let engine = engineManager.engine, !isSyncingLocation else { return }
        isSyncingLocation = true
        feedbackBanner = nil
        defer { isSyncingLocation = false }

        do {
            let coords = try await locationService.fetchCurrentLocationAndArea()
            let updatedLoc = try await engine.updateMyLocation(
                lat: coords.latitude,
                lng: coords.longitude,
                cityDistrict: coords.cityDistrict,
                isSharing: isSharing
            )
            self.myLocation = updatedLoc

            let nearby = try await engine.syncNearbyFriends(
                lat: coords.latitude,
                lng: coords.longitude,
                radiusKm: nil,
                areaFilter: nil
            )
            self.friends = nearby
            HapticFeedback.success()
            feedbackIsError = false
            feedbackBanner = isSharing
                ? "Đã cập nhật vị trí (\(updatedLoc.cityDistrict)) và đồng bộ bạn bè lân cận."
                : "Đã tắt chia sẻ vị trí (chế độ ẩn danh)."
        } catch {
            HapticFeedback.error()
            feedbackIsError = true
            feedbackBanner = EngineManager.formatCoreError(error)
        }
    }

    func lookupUserByQrOrLink(_ rawInput: String, using engineManager: EngineManager) async throws -> UserSearchRecord {
        guard let engine = engineManager.engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let normalized = normalizeQrInviteInput(rawInput)
        return try await engine.fetchProfileByLinkOrQr(rawInput: normalized)
    }

    private func normalizeQrInviteInput(_ raw: String) -> String {
        var trimmed = raw.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
        if let url = URL(string: trimmed),
           let scheme = url.scheme?.lowercased(),
           ["soullink", "doffzuck", "http", "https"].contains(scheme) {
            if let queryItems = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems,
               let idOrUser = queryItems.first(where: { ["user_id", "id", "username", "u", "code"].contains($0.name.lowercased()) })?.value,
               !idOrUser.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines).isEmpty {
                return idOrUser.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
            }
            if let last = url.pathComponents.last(where: { $0 != "/" && !$0.isEmpty }) {
                return last.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
            }
            if let host = url.host, !host.isEmpty, !["user", "u", "duanlqd.tech", "api.duanlqd.tech"].contains(host.lowercased()) {
                return host.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
            }
        }
        for prefix in ["soullink://user/", "soullink://u/", "doffzuck://user/", "doffzuck://u/", "soullink:", "doffzuck:"] {
            if trimmed.lowercased().hasPrefix(prefix) {
                trimmed = String(trimmed.dropFirst(prefix.count))
            }
        }
        return trimmed.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines)
    }
}

// MARK: - FriendsAreaView

struct FriendsAreaView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @StateObject private var vm = FriendsAreaViewModel()
    @StateObject private var locationService = FriendsLocationService()

    @State private var searchQuery: String = ""
    @State private var showMyQrSheet: Bool = false
    @State private var showQrScannerSheet: Bool = false
    @State private var activeChatTarget: ChatConversationTarget?
    @State private var inspectingUserId: String?
    @State private var searchDebounceTask: Task<Void, Never>?

    private var myInvitePayload: String {
        let username = engineManager.currentProfile?.username ?? ""
        if !username.isEmpty {
            return "soullink://user/\(username)"
        }
        return "soullink://user/\(engineManager.currentProfile?.id ?? "")"
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                searchAndQrToolbar

                if let errorMessage = vm.errorMessage, !errorMessage.isEmpty {
                    bannerView(text: errorMessage, isError: true)
                }

                if let feedback = vm.feedbackBanner, !feedback.isEmpty {
                    bannerView(text: feedback, isError: vm.feedbackIsError)
                }

                if !searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    searchResultsSection
                } else {
                    locationSharingCard

                    if !vm.incomingRequests.isEmpty || !vm.outgoingRequests.isEmpty {
                        friendRequestsSection
                    }

                    areaFilterChipsRow
                    friendsListSection
                }
            }
            .padding(.horizontal, layoutMetrics.horizontalPadding)
            .padding(.top, 12)
            .padding(.bottom, layoutMetrics.bottomTabBarClearance)
            .frame(maxWidth: .infinity)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .refreshable {
            await vm.refreshAll(using: engineManager)
        }
        .task {
            await vm.loadInitialIfNeeded(using: engineManager)
        }
        .onChange(of: searchQuery) { newQuery in
            searchDebounceTask?.cancel()
            let trimmed = newQuery.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else {
                vm.searchResults = []
                return
            }
            searchDebounceTask = Task {
                try? await Task.sleep(nanoseconds: 320_000_000)
                guard !Task.isCancelled else { return }
                await vm.searchUsers(query: trimmed, using: engineManager)
            }
        }
        .sheet(isPresented: $showMyQrSheet) {
            let profile = engineManager.currentProfile
            let name = (profile?.displayName.isEmpty == false ? profile?.displayName : profile?.username) ?? "Bạn"
            MyQrInviteSheet(
                title: "Mã QR kết bạn của tôi",
                payloadText: myInvitePayload,
                subtitle: "\(name) (@\(profile?.username ?? ""))"
            )
            .environmentObject(engineManager)
        }
        .sheet(isPresented: $showQrScannerSheet) {
            QrFriendLookupSheet(
                onResolve: { raw in
                    try await vm.lookupUserByQrOrLink(raw, using: engineManager)
                },
                onSendRequest: { userId, relType in
                    await vm.sendFriendRequest(targetUserId: userId, relationType: relType, using: engineManager)
                },
                onOpenProfile: { userId in
                    showQrScannerSheet = false
                    inspectingUserId = userId
                }
            )
        }
        .navigationDestination(isPresented: Binding(
            get: { activeChatTarget != nil },
            set: { if !$0 { activeChatTarget = nil } }
        )) {
            if let target = activeChatTarget {
                ChatThreadView(target: target)
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
        }
        .navigationDestination(isPresented: Binding(
            get: { inspectingUserId != nil },
            set: { if !$0 { inspectingUserId = nil } }
        )) {
            if let userId = inspectingUserId {
                PublicUserProfileView(
                    userId: userId,
                    onOpenDirectChat: { target in
                        inspectingUserId = nil
                        activeChatTarget = target
                    }
                )
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
                .toolbar(.visible, for: .navigationBar)
                .toolbar(.hidden, for: .tabBar)
            }
        }
    }

    // MARK: - Search & QR Bar

    private var searchAndQrToolbar: some View {
        VStack(spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass")
                    .foregroundColor(AppPalette.textSecondary)
                TextField("Tìm bạn bè theo tên, @username...", text: $searchQuery)
                    .font(.subheadline)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.search)
                    .onSubmit {
                        Task { await vm.searchUsers(query: searchQuery, using: engineManager) }
                    }
                if !searchQuery.isEmpty {
                    Button {
                        searchQuery = ""
                        vm.searchResults = []
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundColor(AppPalette.textSecondary)
                    }
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
            )

            HStack(spacing: layoutMetrics.isCompact ? 8 : 10) {
                Button {
                    HapticFeedback.light()
                    showMyQrSheet = true
                } label: {
                    Label("Mã QR của tôi", systemImage: "qrcode")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.primary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.82)
                        .frame(maxWidth: .infinity)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 9)
                        .background(AppPalette.primarySoft)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                Button {
                    HapticFeedback.light()
                    showQrScannerSheet = true
                } label: {
                    Label("Quét QR / Link", systemImage: "qrcode.viewfinder")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.82)
                        .frame(maxWidth: .infinity)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 9)
                        .background(AppPalette.surface)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
                        )
                }
            }
        }
    }

    // MARK: - CoreLocation & Nearby Sharing Card

    private var locationSharingCard: some View {
        let isSharing = vm.myLocation?.isSharingEnabled ?? false
        let areaLabel = (vm.myLocation?.cityDistrict.isEmpty == false ? vm.myLocation!.cityDistrict : "Chưa cập nhật vị trí")

        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                ZStack {
                    Circle()
                        .fill(isSharing ? AppPalette.successSoft : AppPalette.surfaceElevated)
                        .frame(width: 40, height: 40)
                        .aspectRatio(1, contentMode: .fit)
                    Image(systemName: isSharing ? "location.fill" : "location.slash.fill")
                        .foregroundColor(isSharing ? AppPalette.success : AppPalette.textSecondary)
                }
                .fixedSize()

                VStack(alignment: .leading, spacing: 2) {
                    Text("Vị trí & Bạn bè lân cận")
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                    Text(isSharing ? areaLabel : "Đang ẩn vị trí với bạn bè")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(2)
                }
                .frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)

                Toggle("", isOn: Binding(
                    get: { isSharing },
                    set: { nextVal in
                        Task {
                            await vm.syncLocationAndNearby(
                                locationService: locationService,
                                isSharing: nextVal,
                                using: engineManager
                            )
                        }
                    }
                ))
                .labelsHidden()
                .tint(AppPalette.primary)
                .disabled(vm.isSyncingLocation)
            }

            HStack(spacing: 10) {
                Button {
                    HapticFeedback.light()
                    Task {
                        await vm.syncLocationAndNearby(
                            locationService: locationService,
                            isSharing: true,
                            using: engineManager
                        )
                    }
                } label: {
                    HStack(spacing: 6) {
                        if vm.isSyncingLocation || locationService.isLocating {
                            ProgressView()
                                .scaleEffect(0.8)
                        } else {
                            Image(systemName: "location.circle.fill")
                        }
                        Text(vm.isSyncingLocation ? "Đang đồng bộ GPS..." : "Cập nhật vị trí & Tìm quanh đây")
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.primary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 9)
                    .background(AppPalette.primarySoft)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
                .disabled(vm.isSyncingLocation)

                if locationService.isDenied {
                    Button("Cài đặt") {
                        if let url = URL(string: UIApplication.openSettingsURLString) {
                            UIApplication.shared.open(url)
                        }
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.warning)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 9)
                    .background(AppPalette.warningSoft)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
            }
        }
        .solidCard()
    }

    // MARK: - Friend Requests

    private var friendRequestsSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            if !vm.incomingRequests.isEmpty {
                Text("Lời mời kết bạn (\(vm.incomingRequests.count))")
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)

                ForEach(vm.incomingRequests, id: \.id) { req in
                    let isBusy = vm.processingRequestIds.contains(req.id)
                    VStack(spacing: 10) {
                        HStack(spacing: 10) {
                            AvatarCircleView(avatarUrl: req.avatarUrl, displayName: req.displayName, size: 46)
                            VStack(alignment: .leading, spacing: 3) {
                                HStack(spacing: 4) {
                                    Text(req.displayName.isEmpty ? req.username : req.displayName)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundColor(AppPalette.textPrimary)
                                    if req.isVerifiedRealUser {
                                        VerifiedRealUserStarBadge(compact: true)
                                    }
                                    if req.relationType.lowercased() == "couple" {
                                        Text("💞 Couple")
                                            .font(.caption2.weight(.bold))
                                            .foregroundColor(AppPalette.primary)
                                            .padding(.horizontal, 6)
                                            .padding(.vertical, 2)
                                            .background(AppPalette.primarySoft)
                                            .clipShape(Capsule())
                                    }
                                }
                                Text("@\(req.username)")
                                    .font(.caption)
                                    .foregroundColor(AppPalette.textSecondary)
                            }
                            Spacer()
                        }
                        .contentShape(Rectangle())
                        .onTapGesture {
                            inspectingUserId = req.userId
                        }

                        HStack(spacing: 10) {
                            Button {
                                Task { await vm.acceptFriendRequest(req, using: engineManager) }
                            } label: {
                                Text(isBusy ? "Đang xử lý..." : "Chấp nhận")
                                    .font(.caption.weight(.bold))
                                    .foregroundColor(.white)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 9)
                                    .background(AppPalette.primary)
                                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            }
                            .disabled(isBusy)

                            Button {
                                Task { await vm.rejectFriendRequest(req, using: engineManager) }
                            } label: {
                                Text("Từ chối")
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(AppPalette.textPrimary)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 9)
                                    .background(AppPalette.surfaceElevated)
                                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            }
                            .disabled(isBusy)
                        }
                    }
                    .solidCard(cornerRadius: 14, padding: 12)
                }
            }

            if !vm.outgoingRequests.isEmpty {
                Text("Lời mời đã gửi (\(vm.outgoingRequests.count))")
                    .font(.caption.weight(.bold))
                    .foregroundColor(AppPalette.textSecondary)

                ForEach(vm.outgoingRequests, id: \.id) { req in
                    HStack(spacing: 10) {
                        AvatarCircleView(avatarUrl: req.avatarUrl, displayName: req.displayName, size: 40)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(req.displayName.isEmpty ? req.username : req.displayName)
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(AppPalette.textPrimary)
                            Text("@\(req.username) · Đang chờ phản hồi")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                        }
                        Spacer()
                    }
                    .solidCard(cornerRadius: 14, padding: 12)
                    .onTapGesture {
                        inspectingUserId = req.userId
                    }
                }
            }
        }
    }

    // MARK: - Search Results

    private var searchResultsSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Kết quả tìm kiếm")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            if vm.isSearching {
                HStack(spacing: 10) {
                    ProgressView()
                    Text("Đang tìm người dùng...")
                        .font(.footnote)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 24)
                .solidCard()
            } else if vm.searchResults.isEmpty {
                VStack(spacing: 8) {
                    Image(systemName: "person.fill.questionmark")
                        .font(.title2)
                        .foregroundColor(AppPalette.textSecondary)
                    Text("Không tìm thấy người dùng phù hợp")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 24)
                .solidCard()
            } else {
                ForEach(vm.searchResults, id: \.id) { user in
                    userSearchRow(user)
                }
            }
        }
    }

    private func userSearchRow(_ user: UserSearchRecord) -> some View {
        let rel = user.relationStatus.uppercased()
        let isSending = vm.sendingRequestUserIds.contains(user.id)

        return HStack(spacing: 12) {
            AvatarCircleView(avatarUrl: user.avatarUrl, displayName: user.displayName, size: 46)

            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 4) {
                    Text(user.displayName.isEmpty ? user.username : user.displayName)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)
                    if user.isVerifiedRealUser {
                        VerifiedRealUserStarBadge(compact: true)
                    }
                }
                Text("@\(user.username)")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
                if !user.bio.isEmpty {
                    Text(user.bio)
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }
            }

            Spacer()

            if rel == "FRIEND" || rel == "ACCEPTED" || rel == "PARTNER" {
                Button {
                    activeChatTarget = ChatConversationTarget(
                        kind: .direct,
                        targetId: user.id,
                        title: user.displayName.isEmpty ? user.username : user.displayName,
                        subtitle: "@\(user.username)",
                        avatarUrl: user.avatarUrl,
                        isOnline: user.isOnline,
                        isVerified: user.isVerifiedRealUser
                    )
                } label: {
                    Text("Nhắn tin")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.primary)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(AppPalette.primarySoft)
                        .clipShape(Capsule())
                }
            } else if rel == "PENDING" {
                Text("Đã gửi")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textSecondary)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 7)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(Capsule())
            } else if rel != "SELF" {
                Button {
                    Task { await vm.sendFriendRequest(targetUserId: user.id, using: engineManager) }
                } label: {
                    Text(isSending ? "..." : "Kết bạn")
                        .font(.caption.weight(.bold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(AppPalette.primary)
                        .clipShape(Capsule())
                }
                .disabled(isSending)
            }
        }
        .solidCard(cornerRadius: 14, padding: 12)
        .contentShape(Rectangle())
        .onTapGesture {
            inspectingUserId = user.id
        }
    }

    // MARK: - Area Filter Chips & Friends List

    private var areaFilterChipsRow: some View {
        let chips = vm.filterChips
        return ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(chips, id: \.id) { chip in
                    let isSelected = vm.selectedFilterId == chip.id
                    Button {
                        HapticFeedback.light()
                        vm.selectedFilterId = chip.id
                    } label: {
                        Text("\(chip.label) (\(chip.count))")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(isSelected ? .white : AppPalette.textPrimary)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 7)
                            .background(isSelected ? AppPalette.primary : AppPalette.surface)
                            .clipShape(Capsule())
                            .overlay(
                                Capsule()
                                    .stroke(isSelected ? AppPalette.primary : AppPalette.border.opacity(0.45), lineWidth: 0.75)
                            )
                    }
                }
            }
        }
    }

    private var friendsListSection: some View {
        let items = vm.filteredFriends
        return VStack(alignment: .leading, spacing: 10) {
            Text("Danh sách bạn bè (\(items.count))")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            if vm.isLoading && items.isEmpty {
                VStack(spacing: 10) {
                    ProgressView()
                    Text("Đang tải danh sách bạn bè...")
                        .font(.footnote)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 32)
                .solidCard()
            } else if items.isEmpty {
                VStack(spacing: 10) {
                    Image(systemName: "person.2.fill")
                        .font(.system(size: 32))
                        .foregroundColor(AppPalette.primary)
                    Text("Chưa có bạn bè trong khu vực này")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                    Text("Tìm kiếm @username hoặc quét mã QR để kết bạn mới.")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 26)
                .solidCard()
            } else {
                ForEach(items, id: \.userId) { friend in
                    friendRowCard(friend)
                }
            }
        }
    }

    private func friendRowCard(_ friend: FriendLocationInfo) -> some View {
        let distText = formatDistanceLabelShared(distanceKm: friend.distanceKm)
        return HStack(spacing: 12) {
            ZStack(alignment: .bottomTrailing) {
                AvatarCircleView(avatarUrl: friend.avatarUrl, displayName: friend.displayName, size: 48)
                if friend.isOnline {
                    Circle()
                        .fill(AppPalette.success)
                        .frame(width: 12, height: 12)
                        .overlay(Circle().stroke(AppPalette.surface, lineWidth: 2))
                }
            }

            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 4) {
                    Text(friend.displayName.isEmpty ? friend.username : friend.displayName)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)
                    if friend.isVerifiedRealUser {
                        VerifiedRealUserStarBadge(compact: true)
                    }
                    if friend.relationType.lowercased() == "couple" {
                        Text("💞")
                            .font(.caption)
                    }
                }

                if !friend.cityDistrict.isEmpty && friend.isSharingEnabled {
                    Label("\(friend.cityDistrict) · \(distText)", systemImage: "mappin.and.ellipse")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                } else {
                    Text("@\(friend.username)")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }

                if !friend.moodText.isEmpty {
                    Text("\(friend.moodEmoji) \(friend.moodText)")
                        .font(.caption2.weight(.medium))
                        .foregroundColor(AppPalette.primary)
                        .lineLimit(1)
                }
            }
            .frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)

            Button {
                HapticFeedback.light()
                activeChatTarget = ChatConversationTarget(
                    kind: .direct,
                    targetId: friend.userId,
                    title: friend.displayName.isEmpty ? friend.username : friend.displayName,
                    subtitle: "@\(friend.username)",
                    avatarUrl: friend.avatarUrl,
                    isOnline: friend.isOnline,
                    isVerified: friend.isVerifiedRealUser
                )
            } label: {
                Image(systemName: "bubble.left.fill")
                    .font(.subheadline)
                    .foregroundColor(AppPalette.primary)
                    .frame(width: 36, height: 36)
                    .aspectRatio(1, contentMode: .fit)
                    .background(AppPalette.primarySoft)
                    .clipShape(Circle())
            }
            .fixedSize()
            .accessibilityLabel("Nhắn tin cho \(friend.displayName)")
        }
        .solidCard(cornerRadius: 14, padding: 12)
        .contentShape(Rectangle())
        .onTapGesture {
            inspectingUserId = friend.userId
        }
    }

    private func bannerView(text: String, isError: Bool) -> some View {
        Text(text)
            .font(.caption.weight(.medium))
            .foregroundColor(isError ? AppPalette.danger : AppPalette.success)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(12)
            .background(isError ? AppPalette.dangerSoft : AppPalette.successSoft)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

// MARK: - QR Scan & Link Lookup Sheet

private struct QrFriendLookupSheet: View {
    @Environment(\.dismiss) private var dismiss

    let onResolve: (String) async throws -> UserSearchRecord
    let onSendRequest: (_ userId: String, _ relationType: String) async -> Void
    let onOpenProfile: (String) -> Void

    @State private var rawInput: String = ""
    @State private var isResolving: Bool = false
    @State private var resolvedUser: UserSearchRecord?
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    VStack(spacing: 10) {
                        CameraQrScannerView(
                            isPaused: isResolving || resolvedUser != nil,
                            onDetected: { raw in
                                rawInput = raw
                                Task { await resolve(raw) }
                            },
                            onError: { err in
                                errorMessage = err
                            }
                        )
                        .frame(height: 230)
                        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))

                        Text("Quét mã QR kết bạn hoặc dán liên kết `soullink://user/...` bên dưới.")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)
                            .multilineTextAlignment(.center)
                    }
                    .solidCard()

                    VStack(spacing: 10) {
                        TextField("Dán link mời hoặc @username...", text: $rawInput)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        Button {
                            Task { await resolve(rawInput) }
                        } label: {
                            HStack(spacing: 8) {
                                if isResolving {
                                    ProgressView()
                                        .progressViewStyle(CircularProgressViewStyle(tint: .white))
                                }
                                Text(isResolving ? "Đang tra cứu..." : "Tra cứu tài khoản")
                            }
                        }
                        .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isResolving || rawInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
                        .disabled(isResolving || rawInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                    .solidCard()

                    if let errorMessage, !errorMessage.isEmpty {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundColor(AppPalette.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .background(AppPalette.dangerSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    if let user = resolvedUser {
                        VStack(spacing: 12) {
                            HStack(spacing: 12) {
                                AvatarCircleView(avatarUrl: user.avatarUrl, displayName: user.displayName, size: 52)
                                VStack(alignment: .leading, spacing: 3) {
                                    HStack(spacing: 4) {
                                        Text(user.displayName.isEmpty ? user.username : user.displayName)
                                            .font(.headline)
                                            .foregroundColor(AppPalette.textPrimary)
                                        if user.isVerifiedRealUser {
                                            VerifiedRealUserStarBadge(compact: false)
                                        }
                                    }
                                    Text("@\(user.username)")
                                        .font(.caption)
                                        .foregroundColor(AppPalette.textSecondary)
                                }
                                Spacer()
                            }

                            HStack(spacing: 10) {
                                Button("Xem hồ sơ") {
                                    onOpenProfile(user.id)
                                }
                                .buttonStyle(SolidSecondaryButtonStyle())

                                Button("Gửi lời mời kết bạn") {
                                    Task {
                                        await onSendRequest(user.id, "friend")
                                        dismiss()
                                    }
                                }
                                .buttonStyle(SolidPrimaryButtonStyle())
                            }
                        }
                        .solidCard()
                    }
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Quét QR & Liên kết")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
        }
    }

    private func resolve(_ text: String) async {
        let cleaned = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty, !isResolving else { return }
        isResolving = true
        errorMessage = nil
        defer { isResolving = false }

        do {
            resolvedUser = try await onResolve(cleaned)
            HapticFeedback.success()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}
