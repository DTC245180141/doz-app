@preconcurrency import AVFoundation
import SwiftUI
import UIKit

// MARK: - In-App Capture Output Result

enum InAppCapturedMedia {
    case photo(Data)
    case video(URL)
}

// MARK: - AVFoundation Camera Controller (Photo + Video Recording)

@MainActor
final class InAppCameraController: NSObject, ObservableObject {
    enum CaptureMode: Int, CaseIterable {
        case photo = 0
        case video = 1
    }

    @Published var mode: CaptureMode = .photo
    @Published var isRecording: Bool = false
    @Published var recordingSeconds: Int = 0
    @Published var isFlashEnabled: Bool = false
    @Published var cameraPosition: AVCaptureDevice.Position = .back
    @Published var permissionDenied: Bool = false
    @Published var errorMessage: String?

    let session = AVCaptureSession()

    private let sessionQueue = DispatchQueue(label: "com.doffzuck.ios.inapp-camera")
    private let photoOutput = AVCapturePhotoOutput()
    private let movieOutput = AVCaptureMovieFileOutput()
    private let workerState = CameraWorkerState()
    private var recordingTimer: Timer?
    private var activeRecordingToken: UUID?
    private var onCaptured: ((InAppCapturedMedia) -> Void)?

    private final class CameraWorkerState: @unchecked Sendable {
        var videoInput: AVCaptureDeviceInput?
        var audioInput: AVCaptureDeviceInput?
        var isConfigured: Bool = false
        private let tokenLock = NSLock()
        private var recordingTokensByURL: [URL: UUID] = [:]

        func setRecordingToken(_ token: UUID, for url: URL) {
            tokenLock.lock()
            recordingTokensByURL[url] = token
            tokenLock.unlock()
        }

        func takeRecordingToken(for url: URL) -> UUID? {
            tokenLock.lock()
            defer { tokenLock.unlock() }
            return recordingTokensByURL.removeValue(forKey: url)
        }
    }

    func start(onCaptured: @escaping (InAppCapturedMedia) -> Void) {
        self.onCaptured = onCaptured
        let videoStatus = AVCaptureDevice.authorizationStatus(for: .video)
        switch videoStatus {
        case .authorized:
            configureAndRunSession()
        case .notDetermined:
            AVCaptureDevice.requestAccess(for: .video) { granted in
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    if granted {
                        self.configureAndRunSession()
                    } else {
                        self.permissionDenied = true
                    }
                }
            }
        default:
            permissionDenied = true
        }
    }

    func stop() {
        onCaptured = nil
        activeRecordingToken = nil
        isRecording = false
        recordingTimer?.invalidate()
        recordingTimer = nil
        let session = self.session
        let movieOutput = self.movieOutput
        let state = self.workerState
        sessionQueue.async {
            if movieOutput.isRecording {
                movieOutput.stopRecording()
            }
            if session.isRunning {
                session.stopRunning()
            }
        }
    }

    func flipCamera() {
        guard !isRecording else { return }
        let nextPosition: AVCaptureDevice.Position = (cameraPosition == .back) ? .front : .back
        cameraPosition = nextPosition
        let session = self.session
        let state = self.workerState

        sessionQueue.async {
            guard state.isConfigured else { return }
            guard let newDevice = Self.cameraDevice(for: nextPosition),
                  let newInput = try? AVCaptureDeviceInput(device: newDevice) else {
                return
            }

            session.beginConfiguration()
            if let old = state.videoInput {
                session.removeInput(old)
            }
            if session.canAddInput(newInput) {
                session.addInput(newInput)
                state.videoInput = newInput
            } else if let old = state.videoInput, session.canAddInput(old) {
                session.addInput(old)
            }
            session.commitConfiguration()
        }
    }

    func capturePhoto() {
        guard !isRecording else { return }
        let flash = isFlashEnabled
        let session = self.session
        let photoOutput = self.photoOutput
        sessionQueue.async { [weak self] in
            guard let self, session.isRunning else { return }
            let settings = AVCapturePhotoSettings()
            if photoOutput.supportedFlashModes.contains(.on) && flash {
                settings.flashMode = .on
            } else if photoOutput.supportedFlashModes.contains(.off) {
                settings.flashMode = .off
            }
            photoOutput.capturePhoto(with: settings, delegate: self)
        }
    }

    func toggleVideoRecording() {
        if isRecording {
            stopVideoRecording()
            return
        }

        let micStatus = AVCaptureDevice.authorizationStatus(for: .audio)
        if micStatus == .notDetermined {
            AVCaptureDevice.requestAccess(for: .audio) { _ in
                Task { @MainActor [weak self] in
                    self?.beginMovieRecording()
                }
            }
        } else {
            beginMovieRecording()
        }
    }

    private func beginMovieRecording() {
        guard !isRecording, activeRecordingToken == nil else { return }
        let token = UUID()
        activeRecordingToken = token
        let outputUrl = FileManager.default.temporaryDirectory
            .appendingPathComponent("meyin_cam_\(token.uuidString).mov")
        if FileManager.default.fileExists(atPath: outputUrl.path) {
            try? FileManager.default.removeItem(at: outputUrl)
        }

        let session = self.session
        let movieOutput = self.movieOutput
        let state = self.workerState
        sessionQueue.async { [weak self] in
            guard let self, session.isRunning, !movieOutput.isRecording else {
                Task { @MainActor [weak self] in
                    if self?.activeRecordingToken == token {
                        self?.activeRecordingToken = nil
                    }
                }
                return
            }
            state.setRecordingToken(token, for: outputUrl)
            Self.attachAudioInputIfAuthorized(session: session, state: state)
            movieOutput.maxRecordedDuration = CMTime(seconds: 60, preferredTimescale: 600)
            movieOutput.startRecording(to: outputUrl, recordingDelegate: self)
            Task { @MainActor [weak self] in
                guard let self, self.activeRecordingToken == token else { return }
                self.isRecording = true
                self.recordingSeconds = 0
                self.startRecordingTimer()
            }
        }
    }

    private func stopVideoRecording() {
        recordingTimer?.invalidate()
        recordingTimer = nil
        let movieOutput = self.movieOutput
        sessionQueue.async {
            if movieOutput.isRecording {
                movieOutput.stopRecording()
            }
        }
    }

    private func startRecordingTimer() {
        recordingTimer?.invalidate()
        recordingTimer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self, self.isRecording else { return }
                self.recordingSeconds += 1
                if self.recordingSeconds >= 60 {
                    self.stopVideoRecording()
                }
            }
        }
    }

    private func configureAndRunSession() {
        let position = cameraPosition
        let session = self.session
        let photoOutput = self.photoOutput
        let movieOutput = self.movieOutput
        let state = self.workerState

        sessionQueue.async { [weak self] in
            if !state.isConfigured {
                session.beginConfiguration()
                session.sessionPreset = .high

                guard let device = Self.cameraDevice(for: position) else {
                    session.commitConfiguration()
                    Task { @MainActor [weak self] in
                        self?.errorMessage = "Thiết bị không có camera khả dụng."
                    }
                    return
                }

                do {
                    let input = try AVCaptureDeviceInput(device: device)
                    if session.canAddInput(input) {
                        session.addInput(input)
                        state.videoInput = input
                    }
                    Self.attachAudioInputIfAuthorized(session: session, state: state)
                    if session.canAddOutput(photoOutput) {
                        session.addOutput(photoOutput)
                    }
                    if session.canAddOutput(movieOutput) {
                        session.addOutput(movieOutput)
                    }
                    state.isConfigured = true
                } catch {
                    session.commitConfiguration()
                    Task { @MainActor [weak self] in
                        self?.errorMessage = "Không thể mở camera: \(error.localizedDescription)"
                    }
                    return
                }
                session.commitConfiguration()
            }

            if !session.isRunning {
                session.startRunning()
            }
        }
    }

    nonisolated private static func attachAudioInputIfAuthorized(
        session: AVCaptureSession,
        state: CameraWorkerState
    ) {
        guard AVCaptureDevice.authorizationStatus(for: .audio) == .authorized else { return }
        guard state.audioInput == nil,
              let mic = AVCaptureDevice.default(for: .audio),
              let micInput = try? AVCaptureDeviceInput(device: mic),
              session.canAddInput(micInput) else {
            return
        }
        session.beginConfiguration()
        session.addInput(micInput)
        state.audioInput = micInput
        session.commitConfiguration()
    }

    nonisolated private static func cameraDevice(for position: AVCaptureDevice.Position) -> AVCaptureDevice? {
        if let wide = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: position) {
            return wide
        }
        return AVCaptureDevice.default(for: .video)
    }
}

extension InAppCameraController: AVCapturePhotoCaptureDelegate {
    nonisolated func photoOutput(
        _ output: AVCapturePhotoOutput,
        didFinishProcessingPhoto photo: AVCapturePhoto,
        error: Error?
    ) {
        if let error {
            Task { @MainActor [weak self] in
                self?.errorMessage = "Lỗi chụp ảnh: \(error.localizedDescription)"
            }
            return
        }
        guard let data = photo.fileDataRepresentation() else {
            Task { @MainActor [weak self] in
                self?.errorMessage = "Không đọc được dữ liệu ảnh chụp."
            }
            return
        }
        Task { @MainActor [weak self] in
            HapticFeedback.success()
            self?.onCaptured?(.photo(data))
        }
    }
}

extension InAppCameraController: AVCaptureFileOutputRecordingDelegate {
    nonisolated func fileOutput(
        _ output: AVCaptureFileOutput,
        didFinishRecordingTo outputFileURL: URL,
        from connections: [AVCaptureConnection],
        error: Error?
    ) {
        let callbackToken = workerState.takeRecordingToken(for: outputFileURL)
        Task { @MainActor [weak self] in
            guard let self else {
                try? FileManager.default.removeItem(at: outputFileURL)
                return
            }
            guard let callbackToken, self.activeRecordingToken == callbackToken else {
                try? FileManager.default.removeItem(at: outputFileURL)
                return
            }
            self.activeRecordingToken = nil
            self.isRecording = false
            self.recordingTimer?.invalidate()
            self.recordingTimer = nil

            if let error, (error as NSError).code != AVError.maximumDurationReached.rawValue {
                try? FileManager.default.removeItem(at: outputFileURL)
                self.errorMessage = "Lỗi quay video: \(error.localizedDescription)"
                return
            }
            guard let callback = self.onCaptured else {
                try? FileManager.default.removeItem(at: outputFileURL)
                return
            }
            HapticFeedback.success()
            callback(.video(outputFileURL))
        }
    }
}

// MARK: - Camera Preview UIViewRepresentable

struct CameraSessionPreviewView: UIViewRepresentable {
    let session: AVCaptureSession

    func makeUIView(context: Context) -> PreviewContainerView {
        let view = PreviewContainerView()
        if let previewLayer = view.previewLayer {
            previewLayer.session = session
            previewLayer.videoGravity = .resizeAspectFill
        }
        return view
    }

    func updateUIView(_ uiView: PreviewContainerView, context: Context) {
        if let previewLayer = uiView.previewLayer, previewLayer.session !== session {
            previewLayer.session = session
        }
    }

    final class PreviewContainerView: UIView {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }

        var previewLayer: AVCaptureVideoPreviewLayer? {
            layer as? AVCaptureVideoPreviewLayer
        }
    }
}

// MARK: - InAppCameraSheetView

struct InAppCameraSheetView: View {
    @Environment(\.dismiss) private var dismiss
    @StateObject private var camera = InAppCameraController()

    var allowVideo: Bool = true
    var selectedMusic: MusicTrackItem? = nil
    var onMusicSelected: ((MusicTrackItem?) -> Void)? = nil
    let onCaptured: (InAppCapturedMedia) -> Void

    @State private var showMusicPicker: Bool = false
    @State private var localSelectedMusic: MusicTrackItem?

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            if camera.permissionDenied {
                permissionDeniedView
            } else if let err = camera.errorMessage {
                VStack(spacing: 12) {
                    Image(systemName: "camera.metering.unknown")
                        .font(.system(size: 40))
                        .foregroundColor(AppPalette.warning)
                    Text(err)
                        .font(.subheadline)
                        .foregroundColor(.white)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                    Button("Đóng") { dismiss() }
                        .buttonStyle(SolidPrimaryButtonStyle())
                        .padding(.horizontal, 40)
                }
            } else {
                CameraSessionPreviewView(session: camera.session)
                    .ignoresSafeArea()
            }

            VStack {
                topBar
                Spacer()
                bottomControls
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 14)
        }
        .interactiveDismissDisabled(camera.isRecording)
        .onAppear {
            localSelectedMusic = selectedMusic
            camera.start { captured in
                onCaptured(captured)
                dismiss()
            }
        }
        .onDisappear {
            camera.stop()
        }
        .sheet(isPresented: $showMusicPicker) {
            MusicPickerSheetView(selectedTrackId: localSelectedMusic?.id) { track in
                localSelectedMusic = track
                onMusicSelected?(track)
            }
        }
    }

    private var topBar: some View {
        HStack {
            Button {
                HapticFeedback.light()
                dismiss()
            } label: {
                Image(systemName: "xmark")
                    .font(.headline)
                    .foregroundColor(.white)
                    .frame(width: 40, height: 40)
                    .background(Color.black.opacity(0.68))
                    .clipShape(Circle())
            }
            .disabled(camera.isRecording)

            Spacer()

            if onMusicSelected != nil {
                Button {
                    HapticFeedback.light()
                    showMusicPicker = true
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "music.note")
                            .font(.caption.weight(.bold))
                        Text(localSelectedMusic?.title ?? "Chọn nhạc")
                            .font(.caption.weight(.semibold))
                            .lineLimit(1)
                    }
                    .foregroundColor(.white)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(localSelectedMusic != nil ? AppPalette.primary.opacity(0.88) : Color.black.opacity(0.68))
                    .clipShape(Capsule())
                }
                .disabled(camera.isRecording)
            }

            if camera.isRecording {
                HStack(spacing: 6) {
                    Circle()
                        .fill(AppPalette.danger)
                        .frame(width: 10, height: 10)
                    Text(String(format: "%02d:%02d", camera.recordingSeconds / 60, camera.recordingSeconds % 60))
                        .font(.subheadline.monospacedDigit().bold())
                        .foregroundColor(.white)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(Color.black.opacity(0.72))
                .clipShape(Capsule())
            }

            Spacer()

            Button {
                HapticFeedback.light()
                camera.isFlashEnabled.toggle()
            } label: {
                Image(systemName: camera.isFlashEnabled ? "bolt.fill" : "bolt.slash.fill")
                    .font(.headline)
                    .foregroundColor(camera.isFlashEnabled ? .yellow : .white)
                    .frame(width: 40, height: 40)
                    .background(Color.black.opacity(0.68))
                    .clipShape(Circle())
            }
            .disabled(camera.isRecording)
        }
    }

    private var bottomControls: some View {
        VStack(spacing: 16) {
            if allowVideo {
                HStack(spacing: 12) {
                    modePill("Ảnh", selected: camera.mode == .photo) {
                        guard !camera.isRecording else { return }
                        camera.mode = .photo
                    }
                    modePill("Video", selected: camera.mode == .video) {
                        guard !camera.isRecording else { return }
                        camera.mode = .video
                    }
                }
            }

            HStack {
                Color.clear
                    .frame(width: 48, height: 48)

                Spacer()

                Button {
                    HapticFeedback.medium()
                    if camera.mode == .photo {
                        camera.capturePhoto()
                    } else {
                        camera.toggleVideoRecording()
                    }
                } label: {
                    ZStack {
                        Circle()
                            .stroke(Color.white, lineWidth: 4)
                            .frame(width: 74, height: 74)
                        if camera.mode == .photo {
                            Circle()
                                .fill(Color.white)
                                .frame(width: 60, height: 60)
                        } else if camera.isRecording {
                            RoundedRectangle(cornerRadius: 8, style: .continuous)
                                .fill(AppPalette.danger)
                                .frame(width: 30, height: 30)
                        } else {
                            Circle()
                                .fill(AppPalette.danger)
                                .frame(width: 60, height: 60)
                        }
                    }
                }
                .disabled(camera.permissionDenied || camera.errorMessage != nil)

                Spacer()

                Button {
                    HapticFeedback.light()
                    camera.flipCamera()
                } label: {
                    Image(systemName: "arrow.triangle.2.circlepath.camera.fill")
                        .font(.title3)
                        .foregroundColor(.white)
                        .frame(width: 48, height: 48)
                        .background(Color.black.opacity(0.68))
                        .clipShape(Circle())
                }
                .disabled(camera.isRecording)
            }
        }
        .padding(.bottom, 10)
    }

    private func modePill(_ title: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.caption.weight(.bold))
                .foregroundColor(selected ? .black : .white)
                .padding(.horizontal, 16)
                .padding(.vertical, 7)
                .background(selected ? Color.white : Color.black.opacity(0.65))
                .clipShape(Capsule())
        }
    }

    private var permissionDeniedView: some View {
        VStack(spacing: 14) {
            Image(systemName: "video.slash.fill")
                .font(.system(size: 40))
                .foregroundColor(AppPalette.warning)
            Text("Cần cấp quyền Camera để chụp ảnh & quay video trong Meyin.")
                .font(.subheadline)
                .foregroundColor(.white)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 24)
            Button("Mở Cài đặt iOS") {
                if let url = URL(string: UIApplication.openSettingsURLString) {
                    UIApplication.shared.open(url)
                }
            }
            .buttonStyle(SolidPrimaryButtonStyle())
            .padding(.horizontal, 40)
        }
    }
}
