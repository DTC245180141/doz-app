import AVFoundation
import Combine
import SwiftUI
import WebRTC

// MARK: - Start Live Title Dialog

struct StartLiveTitleSheet: View {
    @Environment(\.dismiss) private var dismiss

    @State private var title: String = ""
    let isStarting: Bool
    let onStart: (String) -> Void

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 16) {
                Text("Đặt tiêu đề ngắn gọn cho buổi phát trực tiếp của bạn:")
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textSecondary)

                TextField("Hôm nay thế nào?...", text: $title)
                    .padding(12)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .onChange(of: title) { val in
                        if val.count > 120 { title = String(val.prefix(120)) }
                    }
                    .disabled(isStarting)

                Button {
                    let clean = title.trimmingCharacters(in: .whitespacesAndNewlines)
                    onStart(clean.isEmpty ? "Phát trực tiếp trên Meyin" : clean)
                } label: {
                    HStack(spacing: 8) {
                        if isStarting { MeyinLoadingView() }
                        Text(isStarting ? "Đang mở phòng..." : "Phát Live ngay")
                    }
                }
                .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isStarting))
                .disabled(isStarting)

                Spacer()
            }
            .padding(20)
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Bắt đầu phát Live")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                        .disabled(isStarting)
                }
            }
        }
        .presentationDetents([.height(260)])
    }
}

// MARK: - LiveStream WebRTC Session Manager (Host + Viewer)

private struct FloatingLiveHeart: Identifiable {
    let id = UUID()
    let xOffset: CGFloat
    var yOffset: CGFloat = 0
    var opacity: Double = 1.0
}

private struct LiveChatDisplayItem: Identifiable {
    let id = UUID()
    let record: LiveChatMessageRecord
}

@MainActor
private final class LiveStreamViewModel: NSObject, ObservableObject {
    @Published var room: LiveRoomRecord
    @Published var chatMessages: [LiveChatDisplayItem] = []
    @Published var viewerCount: Int32
    @Published var likeCount: Int64
    @Published var isMuted: Bool = false
    @Published var isUsingFrontCamera: Bool = true
    @Published var isEnded: Bool = false
    @Published var statusMessage: String?
    @Published var localVideoTrack: RTCVideoTrack?
    @Published var remoteVideoTrack: RTCVideoTrack?
    @Published var floatingHearts: [FloatingLiveHeart] = []

    let isHost: Bool

    private let rtcFactory: RTCPeerConnectionFactory
    private var hostConnections: [String: RTCPeerConnection] = [:]
    private var hostRemoteDescriptionReady: Set<String> = []
    private var pendingHostIceCandidates: [String: [RTCIceCandidate]] = [:]
    private var viewerConnection: RTCPeerConnection?
    private var viewerRemoteDescriptionReady: Bool = false
    private var pendingViewerIceCandidates: [RTCIceCandidate] = []
    private var localAudioTrack: RTCAudioTrack?
    private var videoSource: RTCVideoSource?
    private var videoCapturer: RTCCameraVideoCapturer?
    private var iceServersCache: [RTCIceServer]?
    private var cancellables: Set<AnyCancellable> = []
    private var hasStopped: Bool = false

    init(room: LiveRoomRecord, isHost: Bool) {
        self.room = room
        self.isHost = isHost
        self.viewerCount = room.viewerCount
        self.likeCount = room.likeCount

        RTCInitializeSSL()
        self.rtcFactory = RTCPeerConnectionFactory(
            encoderFactory: RTCDefaultVideoEncoderFactory(),
            decoderFactory: RTCDefaultVideoDecoderFactory()
        )
        super.init()
    }

    func start(using engineManager: EngineManager) async {
        hasStopped = false
        DozMediaPlayerManager.shared.pauseIfPlaying()
        configureAudioSession()
        bindCoreEvents(from: engineManager)

        guard let engine = engineManager.engine else { return }
        _ = try? engine.joinLiveRoom(roomId: room.id)

        if isHost {
            await setupHostCapture()
        }
    }

    func stop(using engineManager: EngineManager) async {
        guard !hasStopped else { return }
        hasStopped = true
        disposeRtc()
        cancellables.removeAll()
        if let engine = engineManager.engine {
            if isHost {
                _ = try? await engine.endLiveRoom(roomId: room.id)
            } else {
                _ = try? engine.leaveLiveRoom(roomId: room.id)
            }
        }
    }

    func toggleMute() {
        isMuted.toggle()
        localAudioTrack?.isEnabled = !isMuted
    }

    func switchCamera() {
        guard isHost, let capturer = videoCapturer else { return }
        isUsingFrontCamera.toggle()
        startCameraCapture(capturer: capturer, front: isUsingFrontCamera)
    }

    func sendChat(_ text: String, using engineManager: EngineManager) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, let engine = engineManager.engine else { return }
        try? engine.sendLiveChat(roomId: room.id, text: trimmed)
    }

    func sendHeart(using engineManager: EngineManager) {
        spawnHeartBurst()
        HapticFeedback.light()
        try? engineManager.engine?.sendLiveHeart(roomId: room.id)
    }

    private func spawnHeartBurst() {
        let heart = FloatingLiveHeart(xOffset: CGFloat.random(in: -24...24))
        let id = heart.id
        floatingHearts.append(heart)
        withAnimation(.easeOut(duration: 1.4)) {
            if let idx = floatingHearts.firstIndex(where: { $0.id == id }) {
                floatingHearts[idx].yOffset = -180
                floatingHearts[idx].opacity = 0
            }
        }
        Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 1_450_000_000)
            self?.floatingHearts.removeAll { $0.id == id }
        }
    }

    private func bindCoreEvents(from engineManager: EngineManager) {
        engineManager.eventBridge.eventsPublisher
            .receive(on: DispatchQueue.main)
            .sink { [weak self] event in
                guard let self else { return }
                switch event {
                case .liveRoomUpdated(let roomId, let viewers, let likes, let isActive):
                    guard roomId == self.room.id else { return }
                    self.viewerCount = viewers
                    self.likeCount = likes
                    if !isActive {
                        self.isEnded = true
                        self.statusMessage = "Phiên phát trực tiếp đã kết thúc."
                    }

                case .liveRoomEnded(let roomId, _):
                    guard roomId == self.room.id else { return }
                    self.isEnded = true
                    self.statusMessage = "Người phát đã kết thúc buổi Live."
                    self.disposeRtc()

                case .liveChatReceived(let msg):
                    guard msg.roomId == self.room.id else { return }
                    self.chatMessages.append(LiveChatDisplayItem(record: msg))
                    if self.chatMessages.count > 120 {
                        self.chatMessages.removeFirst(self.chatMessages.count - 120)
                    }

                case .liveHeartReceived(let roomId, let senderId, let totalLikes):
                    guard roomId == self.room.id else { return }
                    self.likeCount = totalLikes
                    let myId = engineManager.currentProfile?.id ?? ""
                    if myId.isEmpty || senderId.caseInsensitiveCompare(myId) != .orderedSame {
                        self.spawnHeartBurst()
                    }

                case .liveViewerJoined(let roomId, let viewerId):
                    guard roomId == self.room.id, self.isHost else { return }
                    Task { [weak self] in
                        await self?.handleViewerJoined(viewerId: viewerId, using: engineManager)
                    }

                case .liveOfferReceived(let roomId, let fromUserId, let sdp):
                    guard roomId == self.room.id, !self.isHost else { return }
                    Task { [weak self] in
                        await self?.handleOfferFromHost(fromUserId: fromUserId, sdp: sdp, using: engineManager)
                    }

                case .liveAnswerReceived(let roomId, let fromUserId, let sdp):
                    guard roomId == self.room.id, self.isHost else { return }
                    self.handleAnswerFromViewer(viewerId: fromUserId, sdp: sdp)

                case .liveIceCandidateReceived(let roomId, let fromUserId, let candidate, let sdpMid, let sdpMlineIndex):
                    guard roomId == self.room.id else { return }
                    self.handleIceCandidate(
                        fromUserId: fromUserId,
                        candidate: candidate,
                        sdpMid: sdpMid,
                        sdpMlineIndex: sdpMlineIndex
                    )

                default:
                    break
                }
            }
            .store(in: &cancellables)
    }

    private func setupHostCapture() async {
        let audioGranted = await AVCaptureDevice.requestAccess(for: .audio)
        let videoGranted = await AVCaptureDevice.requestAccess(for: .video)
        guard audioGranted && videoGranted else {
            statusMessage = "Cần cấp quyền Camera và Micro để phát trực tiếp."
            return
        }

        let aSource = rtcFactory.audioSource(with: RTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: nil))
        let aTrack = rtcFactory.audioTrack(with: aSource, trackId: "live-audio-0")
        aTrack.isEnabled = !isMuted
        self.localAudioTrack = aTrack

        let vSource = rtcFactory.videoSource()
        let capturer = RTCCameraVideoCapturer(delegate: vSource)
        let vTrack = rtcFactory.videoTrack(with: vSource, trackId: "live-video-0")
        self.videoSource = vSource
        self.videoCapturer = capturer
        self.localVideoTrack = vTrack
        startCameraCapture(capturer: capturer, front: isUsingFrontCamera)
    }

    private func handleViewerJoined(viewerId: String, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        let ice = await resolveIceServers()
        let config = RTCConfiguration()
        config.iceServers = ice
        config.sdpSemantics = .unifiedPlan

        guard let pc = rtcFactory.peerConnection(
            with: config,
            constraints: RTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: nil),
            delegate: self
        ) else { return }

        if let aTrack = localAudioTrack {
            pc.add(aTrack, streamIds: ["live-stream"])
        }
        if let vTrack = localVideoTrack,
           let videoSender = pc.add(vTrack, streamIds: ["live-stream"]) {
            let params = videoSender.parameters
            if let encoding = params.encodings.first {
                encoding.minBitrateBps = NSNumber(value: 300_000)
                encoding.maxBitrateBps = NSNumber(value: 1_500_000)
                encoding.maxFramerate = NSNumber(value: 30)
                videoSender.parameters = params
            }
        }
        cleanupHostConnection(for: viewerId)
        hostConnections[viewerId] = pc

        let offerConstraints = RTCMediaConstraints(
            mandatoryConstraints: ["OfferToReceiveAudio": "false", "OfferToReceiveVideo": "false"],
            optionalConstraints: nil
        )
        pc.offer(for: offerConstraints) { [weak self] sdp, _ in
            guard let self, let sdp else { return }
            pc.setLocalDescription(sdp) { _ in
                Task { @MainActor in
                    try? engine.sendLiveOffer(
                        roomId: self.room.id,
                        targetUserId: viewerId,
                        sdp: sdp.sdp
                    )
                }
            }
        }
    }

    private func handleOfferFromHost(fromUserId: String, sdp: String, using engineManager: EngineManager) async {
        guard fromUserId.caseInsensitiveCompare(room.hostUserId) == .orderedSame else { return }
        guard let engine = engineManager.engine else { return }
        let ice = await resolveIceServers()
        let config = RTCConfiguration()
        config.iceServers = ice
        config.sdpSemantics = .unifiedPlan

        viewerConnection?.close()
        viewerRemoteDescriptionReady = false
        pendingViewerIceCandidates.removeAll()
        guard let pc = rtcFactory.peerConnection(
            with: config,
            constraints: RTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: nil),
            delegate: self
        ) else { return }
        viewerConnection = pc

        let remote = RTCSessionDescription(type: .offer, sdp: sdp)
        pc.setRemoteDescription(remote) { [weak self] err in
            guard let self, err == nil else { return }
            Task { @MainActor in
                self.viewerRemoteDescriptionReady = true
                let pending = self.pendingViewerIceCandidates
                self.pendingViewerIceCandidates.removeAll()
                for ice in pending {
                    pc.add(ice) { _ in }
                }
            }
            let answerConstraints = RTCMediaConstraints(
                mandatoryConstraints: ["OfferToReceiveAudio": "true", "OfferToReceiveVideo": "true"],
                optionalConstraints: nil
            )
            pc.answer(for: answerConstraints) { answerSdp, _ in
                guard let answerSdp else { return }
                pc.setLocalDescription(answerSdp) { _ in
                    Task { @MainActor in
                        try? engine.sendLiveAnswer(
                            roomId: self.room.id,
                            targetUserId: fromUserId,
                            sdp: answerSdp.sdp
                        )
                    }
                }
            }
        }
    }

    private func handleAnswerFromViewer(viewerId: String, sdp: String) {
        guard let pc = hostConnections[viewerId] else { return }
        let remote = RTCSessionDescription(type: .answer, sdp: sdp)
        pc.setRemoteDescription(remote) { [weak self] err in
            guard let self, err == nil else { return }
            Task { @MainActor in
                self.hostRemoteDescriptionReady.insert(viewerId)
                let pending = self.pendingHostIceCandidates.removeValue(forKey: viewerId) ?? []
                for ice in pending {
                    pc.add(ice) { _ in }
                }
            }
        }
    }

    private func handleIceCandidate(
        fromUserId: String,
        candidate: String,
        sdpMid: String?,
        sdpMlineIndex: Int32
    ) {
        let ice = RTCIceCandidate(sdp: candidate, sdpMLineIndex: sdpMlineIndex, sdpMid: sdpMid)
        if isHost {
            if let pc = hostConnections[fromUserId], hostRemoteDescriptionReady.contains(fromUserId) {
                pc.add(ice) { _ in }
            } else {
                pendingHostIceCandidates[fromUserId, default: []].append(ice)
            }
        } else {
            guard fromUserId.caseInsensitiveCompare(room.hostUserId) == .orderedSame else { return }
            if let pc = viewerConnection, viewerRemoteDescriptionReady {
                pc.add(ice) { _ in }
            } else {
                pendingViewerIceCandidates.append(ice)
            }
        }
    }

    private func cleanupHostConnection(for viewerId: String) {
        hostConnections.removeValue(forKey: viewerId)?.close()
        hostRemoteDescriptionReady.remove(viewerId)
        pendingHostIceCandidates.removeValue(forKey: viewerId)
    }

    private func startCameraCapture(capturer: RTCCameraVideoCapturer, front: Bool) {
        let pos: AVCaptureDevice.Position = front ? .front : .back
        let devices = RTCCameraVideoCapturer.captureDevices()
        guard let device = devices.first(where: { $0.position == pos }) ?? devices.first else { return }
        let allFormats = RTCCameraVideoCapturer.supportedFormats(for: device)
        // Strictly prefer 8-bit 4:2:0 BiPlanar (NV12 VideoRange/FullRange) so Android/WebRTC hardware
        // decoders always receive valid Y + UV chroma planes (avoids 10-bit/gray/washed-out video).
        let compatibleFormats = allFormats.filter { format in
            let subType = CMFormatDescriptionGetMediaSubType(format.formatDescription)
            return subType == kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
                || subType == kCVPixelFormatType_420YpCbCr8BiPlanarFullRange
        }
        let candidateFormats = compatibleFormats.isEmpty ? allFormats : compatibleFormats
        let preferredFormat = candidateFormats.sorted { lhs, rhs in
            let lSub = CMFormatDescriptionGetMediaSubType(lhs.formatDescription)
            let rSub = CMFormatDescriptionGetMediaSubType(rhs.formatDescription)
            let lIsVideoRange = lSub == kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
            let rIsVideoRange = rSub == kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
            let lDim = CMVideoFormatDescriptionGetDimensions(lhs.formatDescription)
            let rDim = CMVideoFormatDescriptionGetDimensions(rhs.formatDescription)
            // Target 720p (1280x720) for smooth real-time cross-platform playback
            let lDiff = abs(Int(lDim.height) - 720) + abs(Int(lDim.width) - 1280)
            let rDiff = abs(Int(rDim.height) - 720) + abs(Int(rDim.width) - 1280)
            if lDiff != rDiff { return lDiff < rDiff }
            return lIsVideoRange && !rIsVideoRange
        }.first
        guard let format = preferredFormat else { return }
        let maxFps = format.videoSupportedFrameRateRanges.map(\.maxFrameRate).max() ?? 30
        let targetFps = max(24, min(30, Int(maxFps)))
        capturer.startCapture(with: device, format: format, fps: targetFps, completionHandler: nil)
    }

    private func resolveIceServers() async -> [RTCIceServer] {
        if let iceServersCache { return iceServersCache }
        var servers: [RTCIceServer] = []
        if let raw = try? await EngineManager.shared.sendSignedJsonRequest(method: "GET", path: "/api/v1/calls/ice-servers") {
            let dataObj = (raw["data"] as? [String: Any]) ?? raw
            let list = (dataObj["iceServers"] as? [[String: Any]]) ?? (dataObj["ice_servers"] as? [[String: Any]]) ?? []
            for entry in list {
                let urls = (entry["urls"] as? [String])?.filter { !$0.isEmpty } ?? []
                guard !urls.isEmpty else { continue }
                if let u = entry["username"] as? String, let c = entry["credential"] as? String, !u.isEmpty, !c.isEmpty {
                    servers.append(RTCIceServer(urlStrings: urls, username: u, credential: c))
                } else {
                    servers.append(RTCIceServer(urlStrings: urls))
                }
            }
        }
        if servers.isEmpty {
            servers.append(RTCIceServer(urlStrings: ["stun:stun.l.google.com:19302", "stun:stun.cloudflare.com:3478"]))
        }
        iceServersCache = servers
        return servers
    }

    private func configureAudioSession() {
        let session = AVAudioSession.sharedInstance()
#if compiler(>=6.2)
        let options: AVAudioSession.CategoryOptions = [.defaultToSpeaker, .allowBluetoothHFP]
#else
        let options: AVAudioSession.CategoryOptions = [.defaultToSpeaker, .allowBluetooth]
#endif
        try? session.setCategory(.playAndRecord, mode: .videoChat, options: options)
        try? session.setActive(true)
    }

    private func disposeRtc() {
        videoCapturer?.stopCapture()
        videoCapturer = nil
        localVideoTrack = nil
        remoteVideoTrack = nil
        localAudioTrack = nil
        videoSource = nil
        for (_, pc) in hostConnections { pc.close() }
        hostConnections.removeAll()
        hostRemoteDescriptionReady.removeAll()
        pendingHostIceCandidates.removeAll()
        viewerConnection?.close()
        viewerConnection = nil
        viewerRemoteDescriptionReady = false
        pendingViewerIceCandidates.removeAll()
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
}

extension LiveStreamViewModel: RTCPeerConnectionDelegate {
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didChange stateChanged: RTCSignalingState) {}
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didAdd stream: RTCMediaStream) {
        if let vTrack = stream.videoTracks.first {
            Task { @MainActor [weak self] in
                self?.remoteVideoTrack = vTrack
            }
        }
    }
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didRemove stream: RTCMediaStream) {}
    nonisolated func peerConnectionShouldNegotiate(_ peerConnection: RTCPeerConnection) {}
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didChange newState: RTCIceConnectionState) {
        guard newState == .disconnected || newState == .failed || newState == .closed else { return }
        Task { @MainActor [weak self] in
            guard let self, self.isHost else { return }
            if let viewerId = self.hostConnections.first(where: { $0.value === peerConnection })?.key {
                self.cleanupHostConnection(for: viewerId)
            }
        }
    }
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didChange newState: RTCIceGatheringState) {}
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didGenerate candidate: RTCIceCandidate) {
        Task { @MainActor [weak self] in
            guard let self, let engine = EngineManager.shared.engine else { return }
            let targetUserId: String
            if self.isHost {
                targetUserId = self.hostConnections.first(where: { $0.value === peerConnection })?.key ?? ""
            } else {
                targetUserId = self.room.hostUserId
            }
            guard !targetUserId.isEmpty else { return }
            try? engine.sendLiveIceCandidate(
                roomId: self.room.id,
                targetUserId: targetUserId,
                candidate: candidate.sdp,
                sdpMid: candidate.sdpMid,
                sdpMlineIndex: candidate.sdpMLineIndex
            )
        }
    }
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didRemove candidates: [RTCIceCandidate]) {}
    nonisolated func peerConnection(
        _ peerConnection: RTCPeerConnection,
        didAdd rtpReceiver: RTCRtpReceiver,
        streams mediaStreams: [RTCMediaStream]
    ) {
        if let track = rtpReceiver.track as? RTCVideoTrack {
            Task { @MainActor [weak self] in
                self?.remoteVideoTrack = track
            }
        }
    }
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didOpen dataChannel: RTCDataChannel) {}
}

// MARK: - LiveStreamView

struct LiveStreamView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @StateObject private var vm: LiveStreamViewModel

    let onClose: () -> Void
    @State private var chatInput: String = ""

    init(room: LiveRoomRecord, isHost: Bool, onClose: @escaping () -> Void) {
        _vm = StateObject(wrappedValue: LiveStreamViewModel(room: room, isHost: isHost))
        self.onClose = onClose
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            if vm.isHost {
                if let localTrack = vm.localVideoTrack {
                    RTCVideoTrackView(track: localTrack, isMirrored: vm.isUsingFrontCamera, contentMode: .scaleAspectFill)
                        .ignoresSafeArea()
                }
            } else {
                if let remoteTrack = vm.remoteVideoTrack {
                    RTCVideoTrackView(track: remoteTrack, isMirrored: false, contentMode: .scaleAspectFill)
                        .ignoresSafeArea()
                } else {
                    VStack(spacing: 12) {
                        MeyinLoadingView()
                        Text(vm.statusMessage ?? "Đang kết nối luồng phát trực tiếp...")
                            .font(.footnote)
                            .foregroundColor(.white.opacity(0.85))
                    }
                }
            }

            VStack(spacing: 0) {
                topOverlayBar
                Spacer()
                if let status = vm.statusMessage, vm.isEnded {
                    Text(status)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(Color.black.opacity(0.72))
                        .clipShape(Capsule())
                        .padding(.bottom, 12)
                }
                bottomChatAndControls
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
        }
        .task {
            await vm.start(using: engineManager)
        }
        .onChange(of: vm.isEnded) { ended in
            guard ended else { return }
            Task { @MainActor in
                try? await Task.sleep(nanoseconds: 2_500_000_000)
                await vm.stop(using: engineManager)
                onClose()
            }
        }
        .onDisappear {
            Task { await vm.stop(using: engineManager) }
        }
    }

    private var topOverlayBar: some View {
        HStack(spacing: 10) {
            HStack(spacing: 8) {
                AvatarCircleView(
                    avatarUrl: vm.room.hostAvatarUrl,
                    displayName: vm.room.hostDisplayName,
                    size: 36
                )
                VStack(alignment: .leading, spacing: 1) {
                    HStack(spacing: 4) {
                        Text(vm.room.hostDisplayName.isEmpty ? vm.room.hostUsername : vm.room.hostDisplayName)
                            .font(.caption.weight(.bold))
                            .foregroundColor(.white)
                            .lineLimit(1)
                        if vm.room.hostIsVerifiedRealUser {
                            VerifiedRealUserStarBadge(compact: true)
                        }
                    }
                    Text(vm.room.title)
                        .font(.caption2)
                        .foregroundColor(.white.opacity(0.82))
                        .lineLimit(1)
                }
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .background(Color.black.opacity(0.55))
            .clipShape(Capsule())

            HStack(spacing: 5) {
                Text("LIVE")
                    .font(.caption2.weight(.heavy))
                    .foregroundColor(.white)
                    .padding(.horizontal, 7)
                    .padding(.vertical, 3)
                    .background(Color.red)
                    .clipShape(Capsule())

                Label("\(vm.viewerCount)", systemImage: "eye.fill")
                    .font(.caption2.weight(.semibold))
                    .foregroundColor(.white)
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 6)
            .background(Color.black.opacity(0.55))
            .clipShape(Capsule())

            Spacer()

            if vm.isHost {
                Button {
                    vm.switchCamera()
                } label: {
                    Image(systemName: "arrow.triangle.2.circlepath.camera.fill")
                        .foregroundColor(.white)
                        .frame(width: 36, height: 36)
                        .background(Color.black.opacity(0.55))
                        .clipShape(Circle())
                }

                Button {
                    vm.toggleMute()
                } label: {
                    Image(systemName: vm.isMuted ? "mic.slash.fill" : "mic.fill")
                        .foregroundColor(vm.isMuted ? .red : .white)
                        .frame(width: 36, height: 36)
                        .background(Color.black.opacity(0.55))
                        .clipShape(Circle())
                }
            }

            Button {
                Task {
                    await vm.stop(using: engineManager)
                    onClose()
                }
            } label: {
                Image(systemName: "xmark")
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(.white)
                    .frame(width: 36, height: 36)
                    .background(vm.isHost ? Color.red.opacity(0.85) : Color.black.opacity(0.55))
                    .clipShape(Circle())
            }
        }
    }

    private var bottomChatAndControls: some View {
        VStack(alignment: .leading, spacing: 10) {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 6) {
                        ForEach(vm.chatMessages) { item in
                            HStack(alignment: .top, spacing: 6) {
                                Text(verbatim: item.record.senderName)
                                    .font(.caption.weight(.bold))
                                    .foregroundColor(Color(red: 1.0, green: 0.72, blue: 0.85))
                                Text(verbatim: item.record.text)
                                    .font(.caption)
                                    .foregroundColor(.white)
                            }
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(Color.black.opacity(0.48))
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .id(item.id)
                        }
                    }
                }
                .frame(maxHeight: 190)
                .onChange(of: vm.chatMessages.last?.id) { lastId in
                    if let lastId {
                        withAnimation { proxy.scrollTo(lastId, anchor: .bottom) }
                    }
                }
            }

            HStack(spacing: 10) {
                HStack(spacing: 8) {
                    TextField("Nói gì đó...", text: $chatInput)
                        .foregroundColor(.white)
                        .font(.subheadline)
                        .onSubmit {
                            vm.sendChat(chatInput, using: engineManager)
                            chatInput = ""
                        }

                    if !chatInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        Button {
                            vm.sendChat(chatInput, using: engineManager)
                            chatInput = ""
                        } label: {
                            Image(systemName: "paperplane.fill")
                                .foregroundColor(AppPalette.primary)
                        }
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(Color.black.opacity(0.6))
                .clipShape(Capsule())

                ZStack(alignment: .top) {
                    ForEach(vm.floatingHearts) { heart in
                        Image(systemName: "heart.fill")
                            .font(.title3)
                            .foregroundColor(AppPalette.primary)
                            .offset(x: heart.xOffset, y: heart.yOffset)
                            .opacity(heart.opacity)
                    }

                    Button {
                        vm.sendHeart(using: engineManager)
                    } label: {
                        VStack(spacing: 2) {
                            Image(systemName: "heart.fill")
                                .font(.title3)
                                .foregroundColor(.white)
                            if vm.likeCount > 0 {
                                Text("\(vm.likeCount)")
                                    .font(.caption2.bold())
                                    .foregroundColor(.white)
                            }
                        }
                        .frame(width: 48, height: 48)
                        .background(AppPalette.primary)
                        .clipShape(Circle())
                    }
                }
            }
        }
    }
}
