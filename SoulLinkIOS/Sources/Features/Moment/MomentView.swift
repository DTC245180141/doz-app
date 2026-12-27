@preconcurrency import AVFoundation
import SwiftUI
import UIKit

// MARK: - Meyin Moment Models & Store (Local Cache + Backend Sync)

private let kMomentFilterAll = "__ALL__"
private let kMomentFilterMe = "__ME__"
private let kMomentMaxCaptionLength = 50

struct MomentFriend: Identifiable, Codable, Equatable {
    let userId: String
    let username: String
    let displayName: String
    let avatarUrl: String?
    let addedAtMillis: Int64

    var id: String { userId }
}

struct MomentEntry: Identifiable, Codable, Equatable {
    let id: String
    let authorId: String
    let authorName: String
    let authorAvatarUrl: String?
    let imageDataBase64: String?
    let localImageFileName: String?
    let imageUrl: String?
    let caption: String
    let recipientIds: [String]
    let capturedAtMillis: Int64
    var reactions: [String: String]
    var myReaction: String?

    init(
        id: String,
        authorId: String,
        authorName: String,
        authorAvatarUrl: String?,
        imageDataBase64: String? = nil,
        localImageFileName: String? = nil,
        imageUrl: String?,
        caption: String,
        recipientIds: [String],
        capturedAtMillis: Int64,
        reactions: [String: String],
        myReaction: String?
    ) {
        self.id = id
        self.authorId = authorId
        self.authorName = authorName
        self.authorAvatarUrl = authorAvatarUrl
        self.imageDataBase64 = imageDataBase64
        self.localImageFileName = localImageFileName
        self.imageUrl = imageUrl
        self.caption = caption
        self.recipientIds = recipientIds
        self.capturedAtMillis = capturedAtMillis
        self.reactions = reactions
        self.myReaction = myReaction
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        authorId = try c.decode(String.self, forKey: .authorId)
        authorName = try c.decode(String.self, forKey: .authorName)
        authorAvatarUrl = try c.decodeIfPresent(String.self, forKey: .authorAvatarUrl)
        imageDataBase64 = try c.decodeIfPresent(String.self, forKey: .imageDataBase64)
        localImageFileName = try c.decodeIfPresent(String.self, forKey: .localImageFileName)
        imageUrl = try c.decodeIfPresent(String.self, forKey: .imageUrl)
        caption = try c.decode(String.self, forKey: .caption)
        recipientIds = try c.decode([String].self, forKey: .recipientIds)
        capturedAtMillis = try c.decode(Int64.self, forKey: .capturedAtMillis)
        reactions = try c.decode([String: String].self, forKey: .reactions)
        myReaction = try c.decodeIfPresent(String.self, forKey: .myReaction)
    }

    var isSynced: Bool {
        guard let url = imageUrl else { return false }
        return !url.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var capturedDate: Date {
        Date(timeIntervalSince1970: Double(capturedAtMillis) / 1000.0)
    }

    var localImageCacheKey: String? {
        if let fileName = localImageFileName, !fileName.isEmpty {
            return "moment_disk://\(fileName)"
        }
        return nil
    }
}

enum MomentLocalStore {
    private static let formatterLock = NSLock()
    private static let timePillFormatter: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "HH:mm · dd/MM"
        return f
    }()
    private static let dayTitleFormatter: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "vi_VN")
        f.dateFormat = "dd/MM/yyyy"
        return f
    }()

    private static func momentsKey(for userId: String) -> String {
        "meyin_moments_v2_\(userId)"
    }

    private static func friendsKey(for userId: String) -> String {
        "meyin_moment_friends_v2_\(userId)"
    }

    static func momentsMediaDirectory() -> URL {
        let fm = FileManager.default
        let caches = fm.urls(for: .cachesDirectory, in: .userDomainMask).first ?? fm.temporaryDirectory
        var dir = caches.appendingPathComponent("MeyinMoments", isDirectory: true)
        if !fm.fileExists(atPath: dir.path) {
            try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try? dir.setResourceValues(values)
        }
        return dir
    }

    @discardableResult
    static func saveLocalPhoto(_ data: Data, for entryId: String) -> String? {
        let safeId = entryId
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "\\", with: "_")
        guard !safeId.isEmpty, !data.isEmpty else { return nil }
        let fileName = "\(safeId).jpg"
        let url = momentsMediaDirectory().appendingPathComponent(fileName)
        do {
            try data.write(to: url, options: .atomic)
            return fileName
        } catch {
            return nil
        }
    }

    static func loadLocalPhotoImage(fileName: String) -> UIImage? {
        guard !fileName.isEmpty else { return nil }
        let url = momentsMediaDirectory().appendingPathComponent(fileName)
        guard let data = try? Data(contentsOf: url) else { return nil }
        return UIImage(data: data)
    }

    static func deleteLocalPhoto(fileName: String?) {
        guard let fileName, !fileName.isEmpty else { return }
        let url = momentsMediaDirectory().appendingPathComponent(fileName)
        try? FileManager.default.removeItem(at: url)
    }

    static func loadMoments(userId: String) -> [MomentEntry] {
        guard !userId.isEmpty,
              let data = UserDefaults.standard.data(forKey: momentsKey(for: userId)),
              let decoded = try? JSONDecoder().decode([MomentEntry].self, from: data) else {
            return []
        }

        // Auto-migrate any legacy base64 blobs from UserDefaults to Caches/MeyinMoments/
        var didMigrate = false
        let migrated: [MomentEntry] = decoded.map { entry in
            guard let b64 = entry.imageDataBase64, !b64.isEmpty else {
                return entry
            }
            didMigrate = true
            var resolvedFile = entry.localImageFileName
            if resolvedFile == nil, let rawBytes = Data(base64Encoded: b64) {
                resolvedFile = saveLocalPhoto(rawBytes, for: entry.id)
            }
            return MomentEntry(
                id: entry.id,
                authorId: entry.authorId,
                authorName: entry.authorName,
                authorAvatarUrl: entry.authorAvatarUrl,
                imageDataBase64: nil,
                localImageFileName: resolvedFile,
                imageUrl: entry.imageUrl,
                caption: entry.caption,
                recipientIds: entry.recipientIds,
                capturedAtMillis: entry.capturedAtMillis,
                reactions: entry.reactions,
                myReaction: entry.myReaction
            )
        }.sorted { $0.capturedAtMillis > $1.capturedAtMillis }

        if didMigrate {
            saveMoments(migrated, userId: userId)
        }
        return migrated
    }

    static func saveMoments(_ entries: [MomentEntry], userId: String) {
        guard !userId.isEmpty else { return }
        let trimmed = Array(entries.prefix(120)).map { entry in
            MomentEntry(
                id: entry.id,
                authorId: entry.authorId,
                authorName: entry.authorName,
                authorAvatarUrl: entry.authorAvatarUrl,
                imageDataBase64: nil,
                localImageFileName: entry.localImageFileName,
                imageUrl: entry.imageUrl,
                caption: entry.caption,
                recipientIds: entry.recipientIds,
                capturedAtMillis: entry.capturedAtMillis,
                reactions: entry.reactions,
                myReaction: entry.myReaction
            )
        }
        if let data = try? JSONEncoder().encode(trimmed) {
            UserDefaults.standard.set(data, forKey: momentsKey(for: userId))
        }
    }

    static func loadFriends(userId: String) -> [MomentFriend] {
        guard !userId.isEmpty,
              let data = UserDefaults.standard.data(forKey: friendsKey(for: userId)),
              let decoded = try? JSONDecoder().decode([MomentFriend].self, from: data) else {
            return []
        }
        return decoded
    }

    static func saveFriends(_ friends: [MomentFriend], userId: String) {
        guard !userId.isEmpty else { return }
        if let data = try? JSONEncoder().encode(friends) {
            UserDefaults.standard.set(data, forKey: friendsKey(for: userId))
        }
    }

    static func formatTimePill(_ millis: Int64) -> String {
        formatterLock.lock()
        defer { formatterLock.unlock() }
        return timePillFormatter.string(from: Date(timeIntervalSince1970: Double(millis) / 1000.0))
    }

    static func formatDayTitle(_ date: Date) -> String {
        formatterLock.lock()
        defer { formatterLock.unlock() }
        return dayTitleFormatter.string(from: date)
    }

    static func parseFriendJson(_ obj: [String: Any]) -> MomentFriend? {
        let id = ((obj["id"] as? String) ?? (obj["user_id"] as? String) ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !id.isEmpty else { return nil }
        let username = ((obj["username"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let display = ((obj["display_name"] as? String) ?? (obj["displayName"] as? String) ?? username)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let avatar = ((obj["avatar_url"] as? String) ?? (obj["avatarUrl"] as? String))
            .flatMap { $0.isEmpty || $0 == "null" ? nil : $0 }
        let createdRaw = (obj["created_at"] as? String) ?? ""
        let addedMs = EngineManager.parseIso8601Date(createdRaw)
            .map { Int64($0.timeIntervalSince1970 * 1000) } ?? EngineManager.currentEpochMs()
        return MomentFriend(
            userId: id,
            username: username,
            displayName: display.isEmpty ? username : display,
            avatarUrl: avatar,
            addedAtMillis: addedMs
        )
    }

    static func parseMomentJson(_ obj: [String: Any], currentUserId: String) -> MomentEntry? {
        let id = ((obj["id"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !id.isEmpty else { return nil }
        let authorId = ((obj["author_id"] as? String) ?? (obj["user_id"] as? String) ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let authorName = ((obj["author_display_name"] as? String)
            ?? (obj["author_name"] as? String)
            ?? (obj["author_username"] as? String)
            ?? "Bạn bè").trimmingCharacters(in: .whitespacesAndNewlines)
        let authorAvatar = (obj["author_avatar_url"] as? String)
            .flatMap { $0.isEmpty || $0 == "null" ? nil : $0 }
        let imageUrl = (obj["image_url"] as? String)
            .flatMap { $0.isEmpty || $0 == "null" ? nil : $0 }
        let caption = ((obj["caption"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let recipients = (obj["recipient_ids"] as? [String]) ?? []

        let capturedMs: Int64 = {
            if let num = obj["captured_at"] as? NSNumber {
                return num.int64Value
            }
            if let str = obj["captured_at"] as? String {
                if let parsedMs = Int64(str) { return parsedMs }
                if let d = EngineManager.parseIso8601Date(str) {
                    return Int64(d.timeIntervalSince1970 * 1000)
                }
            }
            if let created = obj["created_at"] as? String, let d = EngineManager.parseIso8601Date(created) {
                return Int64(d.timeIntervalSince1970 * 1000)
            }
            return EngineManager.currentEpochMs()
        }()

        var reactionsMap: [String: String] = [:]
        if let rawRx = obj["reactions"] as? [String: String] {
            reactionsMap = rawRx
        }
        let myRx = (obj["my_reaction"] as? String)
            .flatMap { $0.isEmpty ? nil : $0 } ?? reactionsMap[currentUserId]

        return MomentEntry(
            id: id,
            authorId: authorId,
            authorName: authorName,
            authorAvatarUrl: authorAvatar,
            imageDataBase64: nil,
            imageUrl: imageUrl,
            caption: caption,
            recipientIds: recipients,
            capturedAtMillis: capturedMs,
            reactions: reactionsMap,
            myReaction: myRx
        )
    }

    static func compressSquarePhoto(_ rawData: Data, maxSize: CGFloat = 1080) -> Data? {
        guard let img = UIImage(data: rawData) else { return rawData }
        let w = img.size.width
        let h = img.size.height
        let side = min(w, h)
        let cropRect = CGRect(x: (w - side) / 2, y: (h - side) / 2, width: side, height: side)
        let targetSide = min(side, maxSize)
        let scale = targetSide / max(1, side)

        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: targetSide, height: targetSide), format: format)
        let output = renderer.image { _ in
            img.draw(in: CGRect(
                x: -cropRect.origin.x * scale,
                y: -cropRect.origin.y * scale,
                width: w * scale,
                height: h * scale
            ))
        }
        return output.jpegData(compressionQuality: 0.84)
    }
}

// MARK: - Moment Camera Controller (AVCaptureSession)

private final class MomentCameraWorkerState: @unchecked Sendable {
    var isConfigured: Bool = false
    var currentInput: AVCaptureDeviceInput?
}

@MainActor
private final class MomentCameraController: NSObject, ObservableObject {
    @Published var cameraPosition: AVCaptureDevice.Position = .back
    @Published var permissionGranted: Bool = false
    @Published var permissionDenied: Bool = false
    @Published var isCapturing: Bool = false
    @Published var errorMessage: String?

    let session = AVCaptureSession()

    private let sessionQueue = DispatchQueue(label: "com.meyin.ios.moment-camera")
    private let photoOutput = AVCapturePhotoOutput()
    private let workerState = MomentCameraWorkerState()
    private var captureCompletion: ((Data?) -> Void)?

    func checkAndStart() {
        let status = AVCaptureDevice.authorizationStatus(for: .video)
        switch status {
        case .authorized:
            permissionGranted = true
            permissionDenied = false
            startSession()
        case .notDetermined:
            AVCaptureDevice.requestAccess(for: .video) { granted in
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    self.permissionGranted = granted
                    self.permissionDenied = !granted
                    if granted { self.startSession() }
                }
            }
        default:
            permissionGranted = false
            permissionDenied = true
        }
    }

    func stopSession() {
        let session = self.session
        sessionQueue.async {
            if session.isRunning { session.stopRunning() }
        }
    }

    func flipCamera() {
        let next: AVCaptureDevice.Position = (cameraPosition == .back) ? .front : .back
        cameraPosition = next
        let session = self.session
        let state = self.workerState
        sessionQueue.async {
            guard state.isConfigured else { return }
            guard let dev = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: next),
                  let newInput = try? AVCaptureDeviceInput(device: dev) else {
                return
            }
            session.beginConfiguration()
            if let old = state.currentInput { session.removeInput(old) }
            if session.canAddInput(newInput) {
                session.addInput(newInput)
                state.currentInput = newInput
            } else if let old = state.currentInput, session.canAddInput(old) {
                session.addInput(old)
            }
            session.commitConfiguration()
        }
    }

    func capturePhoto(completion: @escaping (Data?) -> Void) {
        guard permissionGranted, !isCapturing else { return }
        isCapturing = true
        captureCompletion = completion
        let position = cameraPosition
        let output = photoOutput
        let session = self.session
        sessionQueue.async { [weak self] in
            guard let self else { return }
            guard session.isRunning else {
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    self.isCapturing = false
                    let cb = self.captureCompletion
                    self.captureCompletion = nil
                    cb?(nil)
                }
                return
            }
            let settings = AVCapturePhotoSettings()
            if let conn = output.connection(with: .video), conn.isVideoMirroringSupported {
                conn.isVideoMirrored = (position == .front)
            }
            output.capturePhoto(with: settings, delegate: self)
        }
    }

    private func startSession() {
        let session = self.session
        let pos = self.cameraPosition
        let output = self.photoOutput
        let state = self.workerState
        sessionQueue.async {
            if !state.isConfigured {
                session.beginConfiguration()
                session.sessionPreset = .photo
                if let dev = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: pos),
                   let input = try? AVCaptureDeviceInput(device: dev),
                   session.canAddInput(input) {
                    session.addInput(input)
                    state.currentInput = input
                }
                if session.canAddOutput(output) {
                    session.addOutput(output)
                }
                session.commitConfiguration()
                state.isConfigured = true
            }
            if !session.isRunning {
                session.startRunning()
            }
        }
    }
}

extension MomentCameraController: AVCapturePhotoCaptureDelegate {
    nonisolated func photoOutput(
        _ output: AVCapturePhotoOutput,
        didFinishProcessingPhoto photo: AVCapturePhoto,
        error: Error?
    ) {
        let data = error == nil ? photo.fileDataRepresentation() : nil
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.isCapturing = false
            let cb = self.captureCompletion
            self.captureCompletion = nil
            cb?(data)
        }
    }
}

private struct MomentCameraPreviewView: UIViewRepresentable {
    let session: AVCaptureSession

    func makeUIView(context: Context) -> CameraPreviewHostView {
        let view = CameraPreviewHostView()
        view.previewLayer.session = session
        view.previewLayer.videoGravity = .resizeAspectFill
        return view
    }

    func updateUIView(_ uiView: CameraPreviewHostView, context: Context) {
        if uiView.previewLayer.session !== session {
            uiView.previewLayer.session = session
        }
    }

    final class CameraPreviewHostView: UIView {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        var previewLayer: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
    }
}

// MARK: - MomentView (Camera + Calendar History + Friends Circle)

struct MomentView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @StateObject private var camera = MomentCameraController()

    var isActive: Bool = true
    var bottomClearance: CGFloat = 84
    @Binding var showHistoryView: Bool

    @State private var moments: [MomentEntry] = []
    @State private var momentFriends: [MomentFriend] = []
    @State private var allAppFriends: [FriendLocationInfo] = []
    @State private var selectedFilterId: String = kMomentFilterAll
    @State private var showFriendsSheet: Bool = false
    @State private var selectedDay: CalendarDaySelection?

    @State private var capturedData: Data?
    @State private var capturedPreviewImage: UIImage?
    @State private var capturedAtMs: Int64 = 0
    @State private var captionText: String = ""
    @State private var isSaving: Bool = false
    @State private var statusMessage: String?

    private struct CalendarDaySelection: Identifiable {
        let date: Date
        var id: Int { Int(Calendar.current.startOfDay(for: date).timeIntervalSince1970) }
    }

    private var currentUserId: String {
        engineManager.currentProfile?.id ?? ""
    }

    private var currentDisplayName: String {
        let dn = engineManager.currentProfile?.displayName ?? ""
        return dn.isEmpty ? (engineManager.currentProfile?.username ?? "Bạn") : dn
    }

    private var selectedFilterLabel: String {
        if selectedFilterId == kMomentFilterAll { return "Mọi người" }
        if selectedFilterId == kMomentFilterMe { return "Của tôi" }
        return momentFriends.first { $0.userId == selectedFilterId }?.displayName ?? "Mọi người"
    }

    private var filteredMoments: [MomentEntry] {
        let allowedIds = Set(momentFriends.map { $0.userId })
        switch selectedFilterId {
        case kMomentFilterMe:
            return moments.filter { $0.authorId == currentUserId }
        case kMomentFilterAll:
            return moments.filter { $0.authorId == currentUserId || allowedIds.contains($0.authorId) }
        default:
            return moments.filter {
                $0.authorId == selectedFilterId ||
                    ($0.authorId == currentUserId && $0.recipientIds.contains(selectedFilterId))
            }
        }
    }

    var body: some View {
        let base = momentMainContent
        let withLifecycle = attachMomentLifecycle(to: base)
        return attachMomentSheets(to: withLifecycle)
    }

    private var momentMainContent: some View {
        Group {
            if showHistoryView {
                MomentCalendarHistoryView(
                    moments: filteredMoments,
                    filterLabel: selectedFilterLabel,
                    momentFriends: momentFriends,
                    bottomClearance: bottomClearance,
                    onSelectFilter: { selectedFilterId = $0 },
                    onBack: { showHistoryView = false },
                    onOpenFriends: { showFriendsSheet = true },
                    onOpenDay: { date in selectedDay = CalendarDaySelection(date: date) }
                )
            } else {
                cameraScreenContent
            }
        }
        .background(AppPalette.background.ignoresSafeArea())
    }

    @MainActor
    private func attachMomentLifecycle<Content: View>(to content: Content) -> some View {
        content
            .task(id: currentUserId) {
                await loadAndSyncAll()
            }
            .onAppear {
                if isActive && !showHistoryView && capturedData == nil {
                    camera.checkAndStart()
                }
            }
            .onChange(of: isActive) { active in
                if active && !showHistoryView && capturedData == nil {
                    camera.checkAndStart()
                } else {
                    camera.stopSession()
                }
            }
            .onChange(of: showHistoryView) { inHistory in
                if inHistory {
                    camera.stopSession()
                    Task { await syncMomentsFromServer() }
                } else if isActive && capturedData == nil {
                    camera.checkAndStart()
                }
            }
            .onDisappear {
                camera.stopSession()
            }
    }

    @MainActor
    private func attachMomentSheets<Content: View>(to content: Content) -> some View {
        content
            .sheet(isPresented: $showFriendsSheet) {
                MomentFriendsSheetView(
                    momentFriends: momentFriends,
                    allAppFriends: allAppFriends,
                    onAddFriend: { friend in Task { await addMomentFriend(friend) } },
                    onRemoveFriend: { friendId in Task { await removeMomentFriend(friendId) } }
                )
            }
            .sheet(item: $selectedDay) { selection in
                let dayList = filteredMoments.filter { Calendar.current.isDate($0.capturedDate, inSameDayAs: selection.date) }
                MomentDayViewerSheet(
                    date: selection.date,
                    moments: dayList,
                    currentUserId: currentUserId,
                    onReact: { entry, emoji in Task { await reactToMoment(entry: entry, emoji: emoji) } },
                    onReply: { entry, text in Task { await replyToMoment(entry: entry, text: text) } },
                    onDelete: { entry in Task { await deleteMoment(entry: entry) } }
                )
            }
    }

    // MARK: - Camera Screen

    private var cameraScreenContent: some View {
        VStack(spacing: 0) {
            cameraTopHeader
                .padding(.top, 8)

            Spacer(minLength: 10)

            cameraSquarePreviewFrame

            if momentFriends.isEmpty && capturedData == nil {
                Text("Chưa có ai trong Bạn bè Moment • Nhấn biểu tượng nhóm ở trên để thêm")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 18)
                    .padding(.top, 14)
            }

            Spacer(minLength: 10)

            if capturedData != nil {
                postCaptureActionRow
            } else {
                cameraControlsRow
            }

            Spacer().frame(height: bottomClearance)
        }
        .padding(.horizontal, 16)
    }

    private var cameraTopHeader: some View {
        ZStack {
            Menu {
                Button("Mọi người (\(momentFriends.count))") { selectedFilterId = kMomentFilterAll }
                Button("Của tôi") { selectedFilterId = kMomentFilterMe }
                if !momentFriends.isEmpty {
                    Divider()
                    ForEach(momentFriends) { f in
                        Button(f.displayName) { selectedFilterId = f.userId }
                    }
                }
            } label: {
                HStack(spacing: 4) {
                    Text(verbatim: selectedFilterLabel)
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                    Image(systemName: "chevron.down")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(AppPalette.surface)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(AppPalette.border.opacity(0.6), lineWidth: 0.6))
            }

            HStack {
                Text("Moment")
                    .font(.title3.bold())
                    .foregroundColor(AppPalette.textPrimary)

                Spacer()

                Button {
                    HapticFeedback.light()
                    showFriendsSheet = true
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "person.badge.plus")
                            .font(.system(size: 14, weight: .semibold))
                        Text("\(momentFriends.count)")
                            .font(.caption.weight(.bold))
                    }
                    .foregroundColor(AppPalette.textPrimary)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(AppPalette.surface)
                    .clipShape(Capsule())
                    .overlay(Capsule().stroke(AppPalette.border.opacity(0.6), lineWidth: 0.6))
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Quản lý Bạn bè Moment")
            }
        }
        .frame(height: 44)
    }

    private var cameraSquarePreviewFrame: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 32, style: .continuous)
                .fill(AppPalette.surfaceElevated)

            if let uiImg = capturedPreviewImage {
                capturedPhotoPreview(uiImg)
            } else if camera.permissionGranted {
                MomentCameraPreviewView(session: camera.session)
            } else {
                cameraPermissionPlaceholder
            }

            if let statusMessage, !statusMessage.isEmpty {
                VStack {
                    Spacer()
                    Text(verbatim: statusMessage)
                        .font(.caption.weight(.semibold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 7)
                        .background(Color.black.opacity(0.72))
                        .clipShape(Capsule())
                        .padding(.bottom, 16)
                }
                .task(id: statusMessage) {
                    try? await Task.sleep(nanoseconds: 2_200_000_000)
                    if self.statusMessage == statusMessage { self.statusMessage = nil }
                }
            }
        }
        .aspectRatio(1, contentMode: .fit)
        .clipShape(RoundedRectangle(cornerRadius: 32, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 32, style: .continuous)
                .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.9)
        )
    }

    private func capturedPhotoPreview(_ image: UIImage) -> some View {
        ZStack {
            Image(uiImage: image)
                .resizable()
                .scaledToFill()

            VStack {
                HStack {
                    Text(MomentLocalStore.formatTimePill(capturedAtMs))
                        .font(.caption2.weight(.semibold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(Color.black.opacity(0.52))
                        .clipShape(Capsule())
                    Spacer()
                }
                .padding(14)

                Spacer()

                TextField("Thêm ghi chú...", text: $captionText)
                    .font(.subheadline.weight(.medium))
                    .foregroundColor(.white)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 9)
                    .background(Color.black.opacity(0.54))
                    .clipShape(Capsule())
                    .padding(.horizontal, 18)
                    .padding(.bottom, 14)
                    .onChange(of: captionText) { val in
                        if val.count > kMomentMaxCaptionLength {
                            captionText = String(val.prefix(kMomentMaxCaptionLength))
                        }
                    }
            }
        }
    }

    private var cameraPermissionPlaceholder: some View {
        VStack(spacing: 12) {
            Image(systemName: "camera.fill")
                .font(.system(size: 38))
                .foregroundColor(MeyinAccent.purple)
            Text("Cần quyền Camera")
                .font(.headline)
                .foregroundColor(AppPalette.textPrimary)
            Text("Cấp quyền camera để chụp và chia sẻ khoảnh khắc cùng vòng bạn bè Moment.")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 20)
            HStack(spacing: 10) {
                Button("Cấp quyền") { camera.checkAndStart() }
                    .font(.caption.weight(.bold))
                    .foregroundColor(.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 9)
                    .background(MeyinAccent.gradient)
                    .clipShape(Capsule())
                Button("Cài đặt") {
                    if let url = URL(string: UIApplication.openSettingsURLString) {
                        UIApplication.shared.open(url)
                    }
                }
                .font(.caption.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)
            }
        }
    }

    private var cameraControlsRow: some View {
        HStack {
            // Left: Latest photo thumbnail with Calendar badge, or centered calendar icon
            Button {
                HapticFeedback.light()
                showHistoryView = true
            } label: {
                Group {
                    if let latest = filteredMoments.first {
                        ZStack(alignment: .bottomTrailing) {
                            MomentThumbnailView(entry: latest)
                                .frame(width: 56, height: 56)
                                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                            Image(systemName: "calendar")
                                .font(.system(size: 10, weight: .bold))
                                .foregroundColor(.white)
                                .frame(width: 18, height: 18)
                                .background(Color.black.opacity(0.74))
                                .clipShape(Circle())
                                .padding(4)
                        }
                    } else {
                        ZStack(alignment: .center) {
                            RoundedRectangle(cornerRadius: 16, style: .continuous)
                                .fill(AppPalette.surface)
                            Image(systemName: "calendar")
                                .font(.system(size: 23, weight: .medium))
                                .foregroundColor(AppPalette.textPrimary)
                        }
                    }
                }
                .frame(width: 56, height: 56)
                .overlay(
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(AppPalette.border, lineWidth: 0.9)
                )
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Lịch Moment")

            Spacer()

            // Center: Large circular shutter with gradient ring
            Button {
                guard camera.permissionGranted, !camera.isCapturing else { return }
                HapticFeedback.medium()
                camera.capturePhoto { raw in
                    guard let raw else {
                        statusMessage = "Chụp ảnh thất bại"
                        return
                    }
                    Task {
                        let processed: (Data, UIImage)? = await Task.detached(priority: .userInitiated) {
                            guard let square = MomentLocalStore.compressSquarePhoto(raw),
                                  let img = UIImage(data: square) else {
                                return nil
                            }
                            return (square, img)
                        }.value
                        guard let (square, preview) = processed else {
                            statusMessage = "Chụp ảnh thất bại"
                            return
                        }
                        capturedAtMs = EngineManager.currentEpochMs()
                        capturedData = square
                        capturedPreviewImage = preview
                        camera.stopSession()
                    }
                }
            } label: {
                ZStack {
                    Circle()
                        .stroke(MeyinAccent.diagonalGradient, lineWidth: 4)
                        .frame(width: 84, height: 84)
                    Circle()
                        .fill(MeyinAccent.diagonalGradient)
                        .frame(width: 68, height: 68)
                    if camera.isCapturing {
                        ProgressView().tint(.white)
                    }
                }
            }
            .buttonStyle(.plain)
            .disabled(!camera.permissionGranted || camera.isCapturing)
            .accessibilityLabel("Chụp ảnh Moment")

            Spacer()

            // Right: Flip camera
            Button {
                HapticFeedback.light()
                camera.flipCamera()
            } label: {
                Image(systemName: "arrow.triangle.2.circlepath.camera")
                    .font(.system(size: 22, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 56, height: 56)
                    .background(AppPalette.surface)
                    .clipShape(Circle())
                    .overlay(Circle().stroke(AppPalette.border, lineWidth: 0.9))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Xoay camera")
        }
        .padding(.horizontal, 16)
    }

    private var postCaptureActionRow: some View {
        HStack(spacing: 12) {
            Button {
                guard !isSaving else { return }
                capturedData = nil
                capturedPreviewImage = nil
                captionText = ""
                camera.checkAndStart()
            } label: {
                Label("Chụp lại", systemImage: "arrow.clockwise")
            }
            .buttonStyle(SolidSecondaryButtonStyle())
            .disabled(isSaving)

            Button {
                Task { await sendCapturedMoment() }
            } label: {
                if isSaving {
                    ProgressView().tint(.white)
                } else {
                    Label("Gửi", systemImage: "paperplane.fill")
                }
            }
            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSaving))
            .disabled(isSaving)
        }
    }

    // MARK: - Sync & Actions

    private func loadAndSyncAll() async {
        guard !currentUserId.isEmpty else { return }
        momentFriends = MomentLocalStore.loadFriends(userId: currentUserId)
        moments = MomentLocalStore.loadMoments(userId: currentUserId)
        if let engine = engineManager.engine {
            allAppFriends = await engine.getFriendsByArea(areaFilter: nil)
        }
        await syncFriendsFromServer()
        await syncMomentsFromServer()
    }

    private func syncFriendsFromServer() async {
        guard !currentUserId.isEmpty else { return }
        do {
            let resp = try await engineManager.sendSignedJsonRequest(method: "GET", path: "/api/v1/moments/friends")
            if let arr = resp["data"] as? [[String: Any]] {
                let parsed = arr.compactMap { MomentLocalStore.parseFriendJson($0) }
                momentFriends = parsed
                MomentLocalStore.saveFriends(parsed, userId: currentUserId)
            }
        } catch {
            // Keep local cached friends
        }
    }

    private func syncMomentsFromServer() async {
        guard !currentUserId.isEmpty else { return }
        do {
            let resp = try await engineManager.sendSignedJsonRequest(method: "GET", path: "/api/v1/moments")
            if let arr = resp["data"] as? [[String: Any]] {
                let existingLocalMap = Dictionary(uniqueKeysWithValues: moments.compactMap { item -> (String, String)? in
                    guard let fileName = item.localImageFileName, !fileName.isEmpty else { return nil }
                    return (item.id, fileName)
                })
                let parsed = arr.compactMap { raw -> MomentEntry? in
                    guard var entry = MomentLocalStore.parseMomentJson(raw, currentUserId: currentUserId) else { return nil }
                    if let cachedFile = existingLocalMap[entry.id] {
                        entry = MomentEntry(
                            id: entry.id, authorId: entry.authorId, authorName: entry.authorName,
                            authorAvatarUrl: entry.authorAvatarUrl, imageDataBase64: nil,
                            localImageFileName: cachedFile,
                            imageUrl: entry.imageUrl, caption: entry.caption, recipientIds: entry.recipientIds,
                            capturedAtMillis: entry.capturedAtMillis, reactions: entry.reactions, myReaction: entry.myReaction
                        )
                    }
                    return entry
                }.sorted { $0.capturedAtMillis > $1.capturedAtMillis }
                moments = parsed
                MomentLocalStore.saveMoments(parsed, userId: currentUserId)
            }
        } catch {
            // Keep local cached moments
        }
    }

    private func sendCapturedMoment() async {
        guard let data = capturedData, !isSaving else { return }
        isSaving = true
        defer { isSaving = false }

        let targetRecipients: [String] = {
            if selectedFilterId == kMomentFilterAll { return momentFriends.map { $0.userId } }
            if selectedFilterId == kMomentFilterMe { return [] }
            return [selectedFilterId]
        }()

        let newId = UUID().uuidString.lowercased()
        let trimmedCaption = captionText.trimmingCharacters(in: .whitespacesAndNewlines)
        let encodedAndSaved: (String, String?) = await Task.detached(priority: .userInitiated) {
            let b64 = data.base64EncodedString()
            let savedFile = MomentLocalStore.saveLocalPhoto(data, for: newId)
            return (b64, savedFile)
        }.value
        let b64 = encodedAndSaved.0
        let savedFileName = encodedAndSaved.1

        var payload: [String: Any] = [
            "id": newId,
            "image_base64": b64,
            "content_type": "image/jpeg",
            "recipient_ids": targetRecipients,
            "captured_at": String(capturedAtMs),
        ]
        if !trimmedCaption.isEmpty { payload["caption"] = trimmedCaption }

        var finalEntry = MomentEntry(
            id: newId,
            authorId: currentUserId,
            authorName: currentDisplayName,
            authorAvatarUrl: engineManager.currentProfile?.avatarUrl,
            imageDataBase64: nil,
            localImageFileName: savedFileName,
            imageUrl: nil,
            caption: trimmedCaption,
            recipientIds: targetRecipients,
            capturedAtMillis: capturedAtMs,
            reactions: [:],
            myReaction: nil
        )
        var synced = false
        if let resp = try? await engineManager.sendSignedJsonRequest(
            method: "POST",
            path: "/api/v1/moments/upload-json",
            jsonObject: payload
        ), let obj = resp["data"] as? [String: Any],
           let parsed = MomentLocalStore.parseMomentJson(obj, currentUserId: currentUserId) {
            finalEntry = MomentEntry(
                id: parsed.id, authorId: parsed.authorId, authorName: parsed.authorName,
                authorAvatarUrl: parsed.authorAvatarUrl, imageDataBase64: nil,
                localImageFileName: savedFileName, imageUrl: parsed.imageUrl,
                caption: parsed.caption, recipientIds: parsed.recipientIds,
                capturedAtMillis: parsed.capturedAtMillis, reactions: parsed.reactions, myReaction: parsed.myReaction
            )
            synced = true
        }

        moments.removeAll { $0.id == finalEntry.id }
        moments.insert(finalEntry, at: 0)
        MomentLocalStore.saveMoments(moments, userId: currentUserId)
        capturedData = nil
        capturedPreviewImage = nil
        captionText = ""
        camera.checkAndStart()
        HapticFeedback.success()
        statusMessage = synced
            ? (targetRecipients.isEmpty ? "Đã lưu khoảnh khắc lên máy chủ" : "Đã gửi Moment tới \(targetRecipients.count) bạn bè")
            : "Đã lưu tạm trên máy"
    }

    private func addMomentFriend(_ friend: FriendLocationInfo) async {
        do {
            _ = try await engineManager.sendSignedJsonRequest(
                method: "POST",
                path: "/api/v1/moments/friends",
                jsonObject: ["friend_id": friend.userId]
            )
            await syncFriendsFromServer()
            HapticFeedback.success()
        } catch {
            HapticFeedback.error()
        }
    }

    private func removeMomentFriend(_ friendId: String) async {
        do {
            _ = try await engineManager.sendSignedJsonRequest(
                method: "DELETE",
                path: "/api/v1/moments/friends/\(friendId)"
            )
            momentFriends.removeAll { $0.userId == friendId }
            MomentLocalStore.saveFriends(momentFriends, userId: currentUserId)
        } catch {
            HapticFeedback.error()
        }
    }

    private func reactToMoment(entry: MomentEntry, emoji: String) async {
        guard entry.isSynced else { return }
        _ = try? await engineManager.sendSignedJsonRequest(
            method: "POST",
            path: "/api/v1/moments/\(entry.id)/reactions",
            jsonObject: ["emoji": emoji]
        )
        await syncMomentsFromServer()
    }

    private func replyToMoment(entry: MomentEntry, text: String) async {
        let timeLabel = MomentLocalStore.formatTimePill(entry.capturedAtMillis)
        let quote = entry.caption.isEmpty
            ? "📸 Moment (\(timeLabel)): \(text)"
            : "📸 Moment (\(timeLabel)) \"\(entry.caption)\": \(text)"
        _ = try? await engineManager.sendDirectMessage(
            peerId: entry.authorId,
            messageType: "TEXT",
            content: quote
        )
        HapticFeedback.success()
    }

    private func deleteMoment(entry: MomentEntry) async {
        if entry.isSynced {
            _ = try? await engineManager.sendSignedJsonRequest(method: "DELETE", path: "/api/v1/moments/\(entry.id)")
        }
        MomentLocalStore.deleteLocalPhoto(fileName: entry.localImageFileName)
        moments.removeAll { $0.id == entry.id }
        MomentLocalStore.saveMoments(moments, userId: currentUserId)
        HapticFeedback.light()
    }
}

// MARK: - Calendar History Screen (Đồng bộ Screenshot 7)

private struct MomentCalendarHistoryView: View {
    let moments: [MomentEntry]
    let filterLabel: String
    let momentFriends: [MomentFriend]
    let bottomClearance: CGFloat
    let onSelectFilter: (String) -> Void
    let onBack: () -> Void
    let onOpenFriends: () -> Void
    let onOpenDay: (Date) -> Void

    @State private var displayedMonth: Date = Date()
    @State private var showAllGrid: Bool = false

    private let calendar: Calendar = {
        var cal = Calendar.current
        cal.firstWeekday = 2 // Monday = T2
        return cal
    }()

    private var monthHeaderTitle: String {
        let comps = calendar.dateComponents([.month, .year], from: displayedMonth)
        return "Tháng \(comps.month ?? 1), \(comps.year ?? 2026)"
    }

    private var canGoForward: Bool {
        let curComps = calendar.dateComponents([.year, .month], from: Date())
        let dispComps = calendar.dateComponents([.year, .month], from: displayedMonth)
        if let cy = curComps.year, let cm = curComps.month,
           let dy = dispComps.year, let dm = dispComps.month {
            return (dy < cy) || (dy == cy && dm < cm)
        }
        return false
    }

    private var calendarCells: [Date?] {
        let comps = calendar.dateComponents([.year, .month], from: displayedMonth)
        guard let firstOfMonth = calendar.date(from: comps),
              let range = calendar.range(of: .day, in: .month, for: firstOfMonth) else {
            return []
        }
        let weekday = calendar.component(.weekday, from: firstOfMonth)
        // Monday=2 -> 0 leading blanks, ..., Sunday=1 -> 6 leading blanks
        let leading = (weekday + 5) % 7
        var cells: [Date?] = Array(repeating: nil, count: leading)
        for day in range {
            if let d = calendar.date(byAdding: .day, value: day - 1, to: firstOfMonth) {
                cells.append(d)
            }
        }
        return cells
    }

    var body: some View {
        VStack(spacing: 0) {
            if showAllGrid {
                allPhotosGridHeader
                allPhotosGridBody
            } else {
                calendarTopHeader
                monthSwitcherRow
                weekdayHeaderRow
                calendarGridScroll
                Text("Nhấn vào ngày có ảnh để xem toàn bộ khoảnh khắc trong ngày")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 20)
                    .padding(.top, 8)
                    .padding(.bottom, bottomClearance)
            }
        }
        .padding(.horizontal, 16)
    }

    private var calendarTopHeader: some View {
        ZStack {
            Menu {
                Button("Mọi người (\(momentFriends.count))") { onSelectFilter(kMomentFilterAll) }
                Button("Của tôi") { onSelectFilter(kMomentFilterMe) }
                ForEach(momentFriends) { f in
                    Button(f.displayName) { onSelectFilter(f.userId) }
                }
            } label: {
                HStack(spacing: 4) {
                    Text(verbatim: filterLabel)
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                    Image(systemName: "chevron.down")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundColor(AppPalette.textSecondary)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(AppPalette.surface)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(AppPalette.border.opacity(0.6), lineWidth: 0.6))
            }

            HStack {
                Button(action: onBack) {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundColor(AppPalette.textPrimary)
                        .frame(width: 40, height: 40, alignment: .leading)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Quay lại Camera Moment")

                Spacer()

                HStack(spacing: 12) {
                    Button {
                        HapticFeedback.light()
                        showAllGrid = true
                    } label: {
                        Text("Xem tất cả")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(MeyinAccent.purple)
                            .padding(.vertical, 6)
                    }
                    .buttonStyle(.plain)

                    Button(action: onOpenFriends) {
                        Image(systemName: "person.badge.plus")
                            .font(.system(size: 17, weight: .semibold))
                            .foregroundColor(AppPalette.textPrimary)
                            .frame(width: 32, height: 32)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Quản lý Bạn bè Moment")
                }
            }
        }
        .frame(height: 44)
        .padding(.vertical, 4)
    }

    private var monthSwitcherRow: some View {
        HStack {
            Button {
                if let prev = calendar.date(byAdding: .month, value: -1, to: displayedMonth) {
                    displayedMonth = prev
                }
            } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 40, height: 40)
            }
            Spacer()
            Text(verbatim: monthHeaderTitle)
                .font(.subheadline.bold())
                .foregroundColor(AppPalette.textPrimary)
            Spacer()
            Button {
                if let next = calendar.date(byAdding: .month, value: 1, to: displayedMonth) {
                    displayedMonth = next
                }
            } label: {
                Image(systemName: "chevron.right")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(canGoForward ? AppPalette.textPrimary : AppPalette.textSecondary.opacity(0.35))
                    .frame(width: 40, height: 40)
            }
            .disabled(!canGoForward)
        }
        .padding(.vertical, 4)
    }

    private var weekdayHeaderRow: some View {
        HStack(spacing: 6) {
            ForEach(["T2", "T3", "T4", "T5", "T6", "T7", "CN"], id: \.self) { label in
                Text(label)
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary.opacity(0.62))
                    .frame(maxWidth: .infinity)
            }
        }
        .padding(.vertical, 6)
    }

    private var calendarGridScroll: some View {
        let columns = Array(repeating: GridItem(.flexible(), spacing: 6), count: 7)
        let grouped = Dictionary(grouping: moments) { calendar.startOfDay(for: $0.capturedDate) }

        return ScrollView {
            LazyVGrid(columns: columns, spacing: 8) {
                ForEach(Array(calendarCells.enumerated()), id: \.offset) { _, date in
                    if let date {
                        let key = calendar.startOfDay(for: date)
                        let dayEntries = grouped[key] ?? []
                        calendarDayCell(date: date, entries: dayEntries)
                    } else {
                        Color.clear.aspectRatio(0.85, contentMode: .fit)
                    }
                }
            }
            .padding(.top, 4)
        }
    }

    private func calendarDayCell(date: Date, entries: [MomentEntry]) -> some View {
        let isToday = calendar.isDateInToday(date)
        let dayNum = calendar.component(.day, from: date)
        let latest = entries.first

        return Button {
            guard !entries.isEmpty else { return }
            HapticFeedback.light()
            onOpenDay(date)
        } label: {
            GeometryReader { geo in
                ZStack {
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(
                            latest != nil
                                ? AppPalette.surfaceElevated
                                : (isToday ? MeyinAccent.purple.opacity(0.10) : AppPalette.surface)
                        )

                    if let latest {
                        MomentThumbnailView(entry: latest)
                            .frame(width: geo.size.width, height: geo.size.height)
                            .clipped()
                        Color.black.opacity(0.28)
                        Text("\(dayNum)")
                            .font(.subheadline.bold())
                            .foregroundColor(.white)
                        if entries.count > 1 {
                            VStack {
                                Spacer()
                                HStack {
                                    Spacer()
                                    Text("\(entries.count)")
                                        .font(.system(size: 9, weight: .bold))
                                        .foregroundColor(.white)
                                        .padding(.horizontal, 4)
                                        .padding(.vertical, 1)
                                        .background(Color.black.opacity(0.7))
                                        .clipShape(RoundedRectangle(cornerRadius: 5))
                                        .padding(3)
                                }
                            }
                        }
                    } else {
                        Text("\(dayNum)")
                            .font(.subheadline.weight(isToday ? .bold : .medium))
                            .foregroundColor(isToday ? MeyinAccent.purple : AppPalette.textPrimary.opacity(0.78))
                    }
                }
                .frame(width: geo.size.width, height: geo.size.height)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .stroke(
                            isToday ? MeyinAccent.purple : AppPalette.border.opacity(0.55),
                            lineWidth: isToday ? 1.8 : 0.7
                        )
                )
            }
            .aspectRatio(0.85, contentMode: .fit)
        }
        .buttonStyle(.plain)
        .disabled(entries.isEmpty)
    }

    private var allPhotosGridHeader: some View {
        HStack {
            Button {
                showAllGrid = false
            } label: {
                Image(systemName: "arrow.left")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 40, height: 40)
            }
            Text("Tất cả ảnh (\(moments.count))")
                .font(.headline.bold())
                .foregroundColor(AppPalette.textPrimary)
            Spacer()
        }
        .padding(.vertical, 6)
    }

    private var allPhotosGridBody: some View {
        let columns = [
            GridItem(.flexible(), spacing: 4),
            GridItem(.flexible(), spacing: 4),
            GridItem(.flexible(), spacing: 4),
        ]
        return ScrollView {
            if moments.isEmpty {
                Text("Chưa có ảnh Moment nào.")
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textSecondary)
                    .padding(.vertical, 48)
            } else {
                LazyVGrid(columns: columns, spacing: 4) {
                    ForEach(moments) { entry in
                        Button {
                            showAllGrid = false
                            onOpenDay(entry.capturedDate)
                        } label: {
                            GeometryReader { geo in
                                MomentThumbnailView(entry: entry)
                                    .frame(width: geo.size.width, height: geo.size.height)
                                    .clipped()
                            }
                            .aspectRatio(1, contentMode: .fit)
                            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.bottom, bottomClearance)
            }
        }
    }
}

// MARK: - Helpers & Sheets

private struct MomentThumbnailView: View {
    let entry: MomentEntry
    @State private var localImage: UIImage?

    var body: some View {
        Group {
            if let localImage {
                Image(uiImage: localImage)
                    .resizable()
                    .scaledToFill()
            } else if let remote = entry.imageUrl, !remote.isEmpty {
                ProtectedAsyncImage(urlOrPath: remote, contentMode: .fill)
            } else {
                Rectangle().fill(AppPalette.surfaceElevated)
            }
        }
        .task(id: entry.localImageFileName ?? "") {
            guard let fileName = entry.localImageFileName, !fileName.isEmpty else {
                localImage = nil
                return
            }
            let cacheKey = "moment_disk://\(fileName)"
            if let cached = ImageMemoryCache.shared.image(for: cacheKey) {
                localImage = cached
                return
            }
            let decoded: UIImage? = await Task.detached(priority: .userInitiated) {
                MomentLocalStore.loadLocalPhotoImage(fileName: fileName)
            }.value
            guard !Task.isCancelled else { return }
            if let decoded {
                ImageMemoryCache.shared.store(decoded, for: cacheKey)
                localImage = decoded
            }
        }
    }
}

private struct MomentFriendsSheetView: View {
    @Environment(\.dismiss) private var dismiss

    let momentFriends: [MomentFriend]
    let allAppFriends: [FriendLocationInfo]
    let onAddFriend: (FriendLocationInfo) -> Void
    let onRemoveFriend: (String) -> Void

    var body: some View {
        let circleIds = Set(momentFriends.map { $0.userId })
        let candidates = allAppFriends.filter { !circleIds.contains($0.userId) }

        NavigationStack {
            List {
                Section("Trong Bạn bè Moment (\(momentFriends.count))") {
                    if momentFriends.isEmpty {
                        Text("Chưa có ai trong vòng Moment.")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)
                    } else {
                        ForEach(momentFriends) { f in
                            HStack(spacing: 10) {
                                AvatarCircleView(avatarUrl: f.avatarUrl, displayName: f.displayName, size: 36)
                                VStack(alignment: .leading) {
                                    Text(f.displayName).font(.subheadline.weight(.semibold))
                                    Text("@\(f.username)").font(.caption2).foregroundColor(AppPalette.textSecondary)
                                }
                                Spacer()
                                Button("Xóa", role: .destructive) {
                                    onRemoveFriend(f.userId)
                                }
                                .font(.caption.weight(.semibold))
                            }
                        }
                    }
                }

                Section("Thêm từ bạn bè") {
                    if candidates.isEmpty {
                        Text("Tất cả bạn bè đã ở trong vòng Moment hoặc chưa có bạn bè.")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)
                    } else {
                        ForEach(candidates, id: \.userId) { friend in
                            HStack(spacing: 10) {
                                AvatarCircleView(avatarUrl: friend.avatarUrl, displayName: friend.displayName, size: 36)
                                VStack(alignment: .leading) {
                                    Text(friend.displayName).font(.subheadline.weight(.semibold))
                                    Text("@\(friend.username)").font(.caption2).foregroundColor(AppPalette.textSecondary)
                                }
                                Spacer()
                                Button("Thêm") {
                                    onAddFriend(friend)
                                }
                                .font(.caption.weight(.bold))
                                .foregroundColor(.white)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(MeyinAccent.pink)
                                .clipShape(Capsule())
                            }
                        }
                    }
                }
            }
            .navigationTitle("Bạn bè Moment")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

private struct MomentDayViewerSheet: View {
    @Environment(\.dismiss) private var dismiss

    let date: Date
    let moments: [MomentEntry]
    let currentUserId: String
    let onReact: (MomentEntry, String) -> Void
    let onReply: (MomentEntry, String) -> Void
    let onDelete: (MomentEntry) -> Void

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVStack(spacing: 16) {
                    ForEach(moments) { entry in
                        MomentDayEntryCard(
                            entry: entry,
                            currentUserId: currentUserId,
                            onReact: { emoji in onReact(entry, emoji) },
                            onReply: { text in onReply(entry, text) },
                            onDelete: { onDelete(entry) }
                        )
                    }
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Ngày \(MomentLocalStore.formatDayTitle(date))")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
        }
    }
}

private struct MomentDayEntryCard: View {
    let entry: MomentEntry
    let currentUserId: String
    let onReact: (String) -> Void
    let onReply: (String) -> Void
    let onDelete: () -> Void

    @State private var replyText: String = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(verbatim: entry.authorName)
                    .font(.subheadline.bold())
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
                Text(MomentLocalStore.formatTimePill(entry.capturedAtMillis))
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
                if entry.authorId == currentUserId {
                    Button(role: .destructive, action: onDelete) {
                        Image(systemName: "trash").font(.caption)
                    }
                }
            }

            GeometryReader { geo in
                MomentThumbnailView(entry: entry)
                    .frame(width: geo.size.width, height: geo.size.height)
                    .clipped()
            }
            .aspectRatio(1, contentMode: .fit)
            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))

            if !entry.caption.isEmpty {
                Text(verbatim: entry.caption)
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textPrimary)
            }

            HStack(spacing: 10) {
                ForEach(["❤️", "🔥", "😂", "😮", "🥺"], id: \.self) { emoji in
                    Button {
                        HapticFeedback.light()
                        onReact(emoji)
                    } label: {
                        Text(emoji)
                            .font(.title3)
                            .padding(6)
                            .background(entry.myReaction == emoji ? AppPalette.primarySoft : AppPalette.surfaceElevated)
                            .clipShape(Circle())
                    }
                    .buttonStyle(.plain)
                }
            }

            if entry.authorId != currentUserId {
                HStack(spacing: 8) {
                    TextField("Trả lời khoảnh khắc...", text: $replyText)
                        .font(.caption)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(Capsule())
                    Button("Gửi") {
                        let trimmed = replyText.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !trimmed.isEmpty else { return }
                        onReply(trimmed)
                        replyText = ""
                    }
                    .font(.caption.bold())
                    .foregroundColor(MeyinAccent.pink)
                }
            }
        }
        .solidCard(cornerRadius: 18, padding: 14)
    }
}
