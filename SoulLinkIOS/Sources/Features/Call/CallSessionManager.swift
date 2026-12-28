import AVFoundation
import CallKit
import Combine
import Foundation
import UIKit
import WebRTC

// MARK: - Active Call Session State

enum CallPhase: Equatable {
    case outgoingRinging
    case incomingRinging
    case connecting
    case connected
    case ended(String)
}

struct ActiveCallSession: Identifiable, Equatable {
    let callId: String
    let callKitUuid: UUID
    let peerId: String
    let peerName: String
    let peerAvatar: String?
    let isVideo: Bool
    let isOutgoing: Bool
    var phase: CallPhase
    var remoteSdp: String?
    var receivedIceCount: Int = 0
    var connectedAt: Date?

    var id: String { callId }
}

// MARK: - CallSessionManager (WebRTC RTCPeerConnection + CallKit + AVAudioSession)

@MainActor
final class CallSessionManager: NSObject, ObservableObject {
    static let shared = CallSessionManager()

    private static let sslInitOnce: Void = {
        RTCInitializeSSL()
    }()

    @Published var activeCall: ActiveCallSession?
    @Published var isMuted: Bool = false
    @Published var isSpeakerEnabled: Bool = false
    @Published var isLocalVideoEnabled: Bool = true
    @Published var isUsingFrontCamera: Bool = true
    @Published var elapsedSeconds: Int = 0
    @Published var statusNotice: String?
    @Published var localVideoTrack: RTCVideoTrack?
    @Published var remoteVideoTrack: RTCVideoTrack?

    private let provider: CXProvider
    private let callController = CXCallController()
    private let rtcFactory: RTCPeerConnectionFactory

    private var peerConnection: RTCPeerConnection?
    private var localAudioTrack: RTCAudioTrack?
    private var videoSource: RTCVideoSource?
    private var videoCapturer: RTCCameraVideoCapturer?

    private var callIdByUuid: [UUID: String] = [:]
    private var reportedCallIds: Set<String> = []
    private var pendingIceCandidates: [String: [RTCIceCandidate]] = [:]
    private var pendingRemoteAnswer: (callId: String, sdp: String, uuid: UUID)?
    private var remoteDescriptionSet: Bool = false
    private var isMakingIceRestartOffer: Bool = false
    private var iceRestartTask: Task<Void, Never>?
    private var cancellables: Set<AnyCancellable> = []
    private var durationTimer: Timer?
    private var autoDismissTask: Task<Void, Never>?
    private var isBoundToEvents: Bool = false

    private override init() {
        _ = Self.sslInitOnce
        let encoderFactory = RTCDefaultVideoEncoderFactory()
        let decoderFactory = RTCDefaultVideoDecoderFactory()
        self.rtcFactory = RTCPeerConnectionFactory(
            encoderFactory: encoderFactory,
            decoderFactory: decoderFactory
        )

        let config = CXProviderConfiguration()
        config.supportsVideo = true
        config.maximumCallGroups = 1
        config.maximumCallsPerCallGroup = 1
        config.supportedHandleTypes = [.generic]
        self.provider = CXProvider(configuration: config)
        super.init()

        RTCAudioSession.sharedInstance().useManualAudio = true
        self.provider.setDelegate(self, queue: DispatchQueue.main)
    }

    func startObserving(engineManager: EngineManager) {
        guard !isBoundToEvents else { return }
        isBoundToEvents = true

        engineManager.eventBridge.eventsPublisher
            .receive(on: DispatchQueue.main)
            .sink { [weak self] event in
                guard let self else { return }
                if case .callSignalingReceived(let signal, let autoBusySent) = event {
                    self.handleIncomingSignal(signal, autoBusySent: autoBusySent)
                }
            }
            .store(in: &cancellables)
    }

    // MARK: - Outgoing Call Flow

    func startOutgoingCall(
        peerId: String,
        peerName: String,
        peerAvatar: String?,
        isVideo: Bool
    ) {
        guard activeCall == nil else {
            statusNotice = "Đang có cuộc gọi khác hoạt động."
            return
        }
        guard EngineManager.shared.engine != nil else {
            statusNotice = "Rust Core chưa sẵn sàng cho cuộc gọi."
            return
        }
        DozMediaPlayerManager.shared.pauseIfPlaying()
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)

        let cleanName = peerName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? "Người dùng Meyin"
            : peerName
        let uuid = UUID()
        let callId = uuid.uuidString.lowercased()

        callIdByUuid[uuid] = callId
        isMuted = false
        isSpeakerEnabled = isVideo
        isLocalVideoEnabled = isVideo
        isUsingFrontCamera = true
        elapsedSeconds = 0
        statusNotice = nil
        remoteDescriptionSet = false
        pendingIceCandidates.removeAll()
        autoDismissTask?.cancel()

        activeCall = ActiveCallSession(
            callId: callId,
            callKitUuid: uuid,
            peerId: peerId,
            peerName: cleanName,
            peerAvatar: peerAvatar,
            isVideo: isVideo,
            isOutgoing: true,
            phase: .outgoingRinging
        )

        requestMediaPermissionsIfNeeded(isVideo: isVideo)
        configureAudioSession(isVideo: isVideo, speaker: isVideo)

        let handle = CXHandle(type: .generic, value: cleanName)
        let startAction = CXStartCallAction(call: uuid, handle: handle)
        startAction.isVideo = isVideo
        startAction.contactIdentifier = cleanName

        callController.request(CXTransaction(action: startAction)) { [weak self] error in
            Task { @MainActor [weak self] in
                if let error {
                    self?.statusNotice = "CallKit: \(error.localizedDescription)"
                }
            }
        }

        Task { @MainActor [weak self] in
            await self?.beginOutgoingPeerConnection(
                callId: callId,
                peerId: peerId,
                isVideo: isVideo,
                uuid: uuid
            )
        }
    }

    private func beginOutgoingPeerConnection(
        callId: String,
        peerId: String,
        isVideo: Bool,
        uuid: UUID
    ) async {
        guard let engine = EngineManager.shared.engine,
              activeCall?.callId.caseInsensitiveCompare(callId) == .orderedSame else {
            return
        }

        let iceServers = await fetchIceServers()
        guard activeCall?.callId.caseInsensitiveCompare(callId) == .orderedSame else { return }

        guard let pc = createPeerConnection(iceServers: iceServers, isVideo: isVideo) else {
            terminateLocalCall(
                reasonText: "Không thể khởi tạo kết nối WebRTC.",
                callKitReason: .failed,
                sendRemoteSignal: false
            )
            return
        }
        self.peerConnection = pc
        engine.setActiveCallId(callId: callId)

        let constraints = RTCMediaConstraints(
            mandatoryConstraints: [
                "OfferToReceiveAudio": "true",
                "OfferToReceiveVideo": isVideo ? "true" : "false",
            ],
            optionalConstraints: nil
        )

        pc.offer(for: constraints) { [weak self, weak pc] sdp, error in
            guard let sdp, let pc else {
                Task { @MainActor [weak self] in
                    self?.terminateLocalCall(
                        reasonText: error?.localizedDescription ?? "Không thể tạo SDP Offer.",
                        callKitReason: .failed,
                        sendRemoteSignal: false
                    )
                }
                return
            }

            pc.setLocalDescription(sdp) { [weak self] setErr in
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    if let setErr {
                        self.terminateLocalCall(
                            reasonText: setErr.localizedDescription,
                            callKitReason: .failed,
                            sendRemoteSignal: false
                        )
                        return
                    }
                    guard self.activeCall?.callId.caseInsensitiveCompare(callId) == .orderedSame,
                          let engine = EngineManager.shared.engine else {
                        return
                    }
                    do {
                        try engine.sendWsCallInvite(
                            targetUserId: peerId,
                            callId: callId,
                            isVideo: isVideo,
                            sdpOffer: sdp.sdp
                        )
                        self.provider.reportOutgoingCall(with: uuid, startedConnectingAt: Date())
                        HapticFeedback.medium()
                        if let pending = self.pendingRemoteAnswer,
                           pending.callId.caseInsensitiveCompare(callId) == .orderedSame {
                            self.pendingRemoteAnswer = nil
                            print("[MeyinWebRTC] Flushing buffered early CallAnswer callId=\(callId)")
                            self.applyRemoteAnswerSdp(pending.sdp, callId: pending.callId, callKitUuid: pending.uuid)
                        }
                    } catch {
                        // Retry once after triggering realtime reconnect to avoid killing outgoing call on transient WS drops
                        self.statusNotice = "Đang kết nối lại máy chủ cuộc gọi..."
                        EngineManager.shared.reconnectRealtimeNow(triggerFullSync: false)
                        Task { @MainActor [weak self] in
                            try? await Task.sleep(nanoseconds: 1_200_000_000)
                            guard let self,
                                  self.activeCall?.callId.caseInsensitiveCompare(callId) == .orderedSame,
                                  let retryEngine = EngineManager.shared.engine else {
                                return
                            }
                            do {
                                try retryEngine.sendWsCallInvite(
                                    targetUserId: peerId,
                                    callId: callId,
                                    isVideo: isVideo,
                                    sdpOffer: sdp.sdp
                                )
                                self.statusNotice = nil
                                self.provider.reportOutgoingCall(with: uuid, startedConnectingAt: Date())
                                HapticFeedback.medium()
                            } catch let retryError {
                                self.statusNotice = "Không gửi được tín hiệu: \(EngineManager.formatCoreError(retryError))"
                            }
                        }
                    }
                }
            }
        }
    }

    // MARK: - Incoming PushKit VoIP Call

    func presentIncomingVoipPushCall(
        callId: String,
        peerId: String,
        peerName: String,
        peerAvatar: String?,
        isVideo: Bool,
        sdpOffer: String?,
        completion: (() -> Void)? = nil
    ) {
        DozMediaPlayerManager.shared.pauseIfPlaying()
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        let signal = CallSignalRecord(
            signalType: "call_invite",
            callId: callId,
            peerId: peerId,
            peerName: peerName,
            peerAvatar: peerAvatar,
            isVideo: isVideo,
            sdp: sdpOffer,
            candidate: nil,
            sdpMid: nil,
            sdpMlineIndex: nil,
            durationSec: 0
        )
        presentIncomingCall(from: signal, completion: completion)
    }

    func forceEndActiveCallForLogout() {
        autoDismissTask?.cancel()
        autoDismissTask = nil
        durationTimer?.invalidate()
        durationTimer = nil

        if let current = activeCall {
            if let engine = EngineManager.shared.engine {
                let durSec = UInt64(max(0, elapsedSeconds))
                _ = try? engine.sendWsCallEnd(
                    targetUserId: current.peerId,
                    callId: current.callId,
                    durationSec: durSec
                )
                engine.setActiveCallId(callId: nil)
            }
            provider.reportCall(with: current.callKitUuid, endedAt: Date(), reason: .remoteEnded)
            callIdByUuid.removeValue(forKey: current.callKitUuid)
            pendingIceCandidates.removeValue(forKey: current.callId)
        } else {
            EngineManager.shared.engine?.setActiveCallId(callId: nil)
        }

        reportedCallIds.removeAll()
        activeCall = nil
        elapsedSeconds = 0
        statusNotice = nil
        disposePeerResources()
        deactivateAudioSession()
    }

    // MARK: - User Actions

    func answerActiveIncomingCall() {
        guard let call = activeCall, call.phase == .incomingRinging else { return }
        let action = CXAnswerCallAction(call: call.callKitUuid)
        callController.request(CXTransaction(action: action)) { [weak self] error in
            Task { @MainActor [weak self] in
                if error != nil {
                    self?.performAnswerInternal()
                }
            }
        }
    }

    func endOrRejectActiveCall() {
        guard let call = activeCall else { return }
        if case .ended = call.phase { return }
        let action = CXEndCallAction(call: call.callKitUuid)
        callController.request(CXTransaction(action: action)) { [weak self] error in
            Task { @MainActor [weak self] in
                if error != nil {
                    self?.performEndOrRejectInternal()
                }
            }
        }
    }

    func toggleMute() {
        guard let call = activeCall else { return }
        let nextMuted = !isMuted
        let action = CXSetMutedCallAction(call: call.callKitUuid, muted: nextMuted)
        callController.request(CXTransaction(action: action)) { [weak self] error in
            Task { @MainActor [weak self] in
                if error != nil {
                    self?.applyMuteState(nextMuted)
                }
            }
        }
    }

    func toggleSpeaker() {
        isSpeakerEnabled.toggle()
        configureAudioSession(isVideo: activeCall?.isVideo ?? false, speaker: isSpeakerEnabled)
        HapticFeedback.light()
    }

    func toggleLocalVideo() {
        isLocalVideoEnabled.toggle()
        localVideoTrack?.isEnabled = isLocalVideoEnabled
        HapticFeedback.light()
    }

    func flipCamera() {
        guard activeCall?.isVideo == true, let capturer = videoCapturer else { return }
        isUsingFrontCamera.toggle()
        startCameraCapture(capturer: capturer, front: isUsingFrontCamera)
        HapticFeedback.light()
    }

    // MARK: - Incoming Rust Core Signaling Handling

    private func handleIncomingSignal(_ signal: CallSignalRecord, autoBusySent: Bool) {
        let type = signal.signalType.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()

        switch type {
        case "call_invite":
            if autoBusySent {
                statusNotice = "Đã tự động báo bận cho cuộc gọi từ \(signal.peerName ?? "người dùng")."
                return
            }
            presentIncomingCall(from: signal)

        case "call_answer":
            guard var current = activeCall,
                  current.callId.caseInsensitiveCompare(signal.callId) == .orderedSame else {
                return
            }
            current.remoteSdp = signal.sdp
            current.phase = .connecting
            activeCall = current
            applyRemoteAnswerSdp(signal.sdp, callId: current.callId, callKitUuid: current.callKitUuid)

        case "call_ice_candidate":
            guard var current = activeCall,
                  current.callId.caseInsensitiveCompare(signal.callId) == .orderedSame else {
                return
            }
            current.receivedIceCount += 1
            activeCall = current

            if let candSdp = signal.candidate?.trimmingCharacters(in: .whitespacesAndNewlines),
               !candSdp.isEmpty {
                let ice = RTCIceCandidate(
                    sdp: candSdp,
                    sdpMLineIndex: signal.sdpMlineIndex ?? 0,
                    sdpMid: signal.sdpMid
                )
                if remoteDescriptionSet, let pc = peerConnection {
                    pc.add(ice) { _ in }
                } else {
                    var queued = pendingIceCandidates[current.callId] ?? []
                    queued.append(ice)
                    pendingIceCandidates[current.callId] = queued
                }
            }

        case "call_ice_restart":
            guard let current = activeCall,
                  current.callId.caseInsensitiveCompare(signal.callId) == .orderedSame else {
                return
            }
            handleRemoteIceRestartOffer(signal.sdp, call: current)

        case "call_reject":
            guard let current = activeCall,
                  current.callId.caseInsensitiveCompare(signal.callId) == .orderedSame else {
                return
            }
            terminateLocalCall(
                reasonText: "Cuộc gọi đã bị từ chối.",
                callKitReason: .remoteEnded,
                sendRemoteSignal: false
            )

        case "call_busy":
            guard let current = activeCall,
                  current.callId.caseInsensitiveCompare(signal.callId) == .orderedSame else {
                return
            }
            terminateLocalCall(
                reasonText: "Đối phương đang bận cuộc gọi khác.",
                callKitReason: .unanswered,
                sendRemoteSignal: false
            )

        case "call_end":
            guard let current = activeCall,
                  current.callId.caseInsensitiveCompare(signal.callId) == .orderedSame else {
                return
            }
            terminateLocalCall(
                reasonText: "Cuộc gọi đã kết thúc.",
                callKitReason: .remoteEnded,
                sendRemoteSignal: false
            )

        default:
            break
        }
    }

    private func presentIncomingCall(from signal: CallSignalRecord, completion: (() -> Void)? = nil) {
        var didComplete = false
        let finishPush: () -> Void = {
            guard !didComplete else { return }
            didComplete = true
            completion?()
        }

        let normalizedCallId = signal.callId.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if let existing = activeCall {
            if existing.callId.caseInsensitiveCompare(normalizedCallId) == .orderedSame {
                if existing.remoteSdp == nil, let incomingSdp = signal.sdp, !incomingSdp.isEmpty {
                    var updated = existing
                    updated.remoteSdp = incomingSdp
                    activeCall = updated
                }
                finishPush()
                return
            }
            if let engine = EngineManager.shared.engine {
                _ = try? engine.sendWsCallBusy(
                    targetUserId: signal.peerId,
                    callId: signal.callId,
                    durationSec: 0
                )
            }
            if completion != nil {
                let busyUuid = UUID()
                let trimmedBusyName = signal.peerName?.trimmingCharacters(in: .whitespacesAndNewlines)
                let busyName = (trimmedBusyName?.isEmpty == false ? trimmedBusyName : nil) ?? "Người dùng Meyin"
                let busyUpdate = CXCallUpdate()
                busyUpdate.remoteHandle = CXHandle(type: .generic, value: busyName)
                busyUpdate.localizedCallerName = busyName
                busyUpdate.hasVideo = signal.isVideo
                provider.reportNewIncomingCall(with: busyUuid, update: busyUpdate) { [weak self] _ in
                    self?.provider.reportCall(with: busyUuid, endedAt: Date(), reason: .declinedElsewhere)
                    finishPush()
                }
            }
            return
        }

        if !normalizedCallId.isEmpty && reportedCallIds.contains(normalizedCallId) {
            finishPush()
            return
        }
        if !normalizedCallId.isEmpty {
            reportedCallIds.insert(normalizedCallId)
            if reportedCallIds.count > 128 {
                reportedCallIds.removeAll()
                reportedCallIds.insert(normalizedCallId)
            }
        }

        let uuid = UUID(uuidString: signal.callId) ?? UUID()
        callIdByUuid[uuid] = signal.callId
        let trimmedCallerName = signal.peerName?.trimmingCharacters(in: .whitespacesAndNewlines)
        let callerName = (trimmedCallerName?.isEmpty == false ? trimmedCallerName : nil) ?? "Người dùng Meyin"

        isMuted = false
        isSpeakerEnabled = signal.isVideo
        isLocalVideoEnabled = signal.isVideo
        isUsingFrontCamera = true
        elapsedSeconds = 0
        statusNotice = nil
        remoteDescriptionSet = false
        autoDismissTask?.cancel()

        let bufferedOffer = signal.sdp ?? EngineManager.shared.engine?.consumeIncomingCallOffer(callId: signal.callId)

        activeCall = ActiveCallSession(
            callId: signal.callId,
            callKitUuid: uuid,
            peerId: signal.peerId,
            peerName: callerName,
            peerAvatar: signal.peerAvatar,
            isVideo: signal.isVideo,
            isOutgoing: false,
            phase: .incomingRinging,
            remoteSdp: bufferedOffer
        )

        let update = CXCallUpdate()
        update.remoteHandle = CXHandle(type: .generic, value: callerName)
        update.localizedCallerName = callerName
        update.hasVideo = signal.isVideo
        update.supportsHolding = false
        update.supportsGrouping = false
        update.supportsUngrouping = false
        update.supportsDTMF = false

        provider.reportNewIncomingCall(with: uuid, update: update) { [weak self] error in
            finishPush()
            Task { @MainActor [weak self] in
                if let error {
                    self?.statusNotice = "Không thể mở thông báo CallKit: \(error.localizedDescription)"
                }
            }
        }
    }

    // MARK: - Internal WebRTC Answer & ICE Helpers

    private func performAnswerInternal() {
        guard var current = activeCall, let engine = EngineManager.shared.engine else { return }
        requestMediaPermissionsIfNeeded(isVideo: current.isVideo)
        configureAudioSession(isVideo: current.isVideo, speaker: current.isVideo)

        let offerSdp = current.remoteSdp ?? engine.consumeIncomingCallOffer(callId: current.callId)
        current.remoteSdp = offerSdp
        current.phase = .connecting
        activeCall = current
        engine.setActiveCallId(callId: current.callId)

        Task { @MainActor [weak self] in
            await self?.beginIncomingPeerConnection(call: current, offerSdp: offerSdp)
        }
    }

    private func beginIncomingPeerConnection(call: ActiveCallSession, offerSdp: String?) async {
        guard activeCall?.callId.caseInsensitiveCompare(call.callId) == .orderedSame else { return }
        guard let cleanOffer = offerSdp?.trimmingCharacters(in: .whitespacesAndNewlines),
              !cleanOffer.isEmpty else {
            terminateLocalCall(
                reasonText: "Thiếu dữ liệu SDP Offer từ người gọi.",
                callKitReason: .failed,
                sendRemoteSignal: true
            )
            return
        }

        let iceServers = await fetchIceServers()
        guard activeCall?.callId.caseInsensitiveCompare(call.callId) == .orderedSame else { return }

        guard let pc = createPeerConnection(iceServers: iceServers, isVideo: call.isVideo) else {
            terminateLocalCall(
                reasonText: "Không thể khởi tạo kết nối WebRTC.",
                callKitReason: .failed,
                sendRemoteSignal: true
            )
            return
        }
        self.peerConnection = pc

        let remoteDesc = RTCSessionDescription(type: .offer, sdp: cleanOffer)
        pc.setRemoteDescription(remoteDesc) { [weak self, weak pc] setRemoteErr in
            Task { @MainActor [weak self] in
                guard let self, let pc else { return }
                if let setRemoteErr {
                    self.terminateLocalCall(
                        reasonText: setRemoteErr.localizedDescription,
                        callKitReason: .failed,
                        sendRemoteSignal: true
                    )
                    return
                }
                self.remoteDescriptionSet = true
                self.flushPendingIceCandidates(callId: call.callId, pc: pc)

                let constraints = RTCMediaConstraints(
                    mandatoryConstraints: [
                        "OfferToReceiveAudio": "true",
                        "OfferToReceiveVideo": call.isVideo ? "true" : "false",
                    ],
                    optionalConstraints: nil
                )

                pc.answer(for: constraints) { [weak self, weak pc] answerSdp, ansErr in
                    guard let answerSdp, let pc else {
                        Task { @MainActor [weak self] in
                            self?.terminateLocalCall(
                                reasonText: ansErr?.localizedDescription ?? "Không thể tạo SDP Answer.",
                                callKitReason: .failed,
                                sendRemoteSignal: true
                            )
                        }
                        return
                    }
                    pc.setLocalDescription(answerSdp) { [weak self] localErr in
                        Task { @MainActor [weak self] in
                            guard let self else { return }
                            if let localErr {
                                self.terminateLocalCall(
                                    reasonText: localErr.localizedDescription,
                                    callKitReason: .failed,
                                    sendRemoteSignal: true
                                )
                                return
                            }
                            guard var latest = self.activeCall,
                                  latest.callId.caseInsensitiveCompare(call.callId) == .orderedSame,
                                  let engine = EngineManager.shared.engine else {
                                return
                            }
                            do {
                                try engine.sendWsCallAnswer(
                                    targetUserId: call.peerId,
                                    callId: call.callId,
                                    sdpAnswer: answerSdp.sdp
                                )
                                latest.phase = .connected
                                latest.connectedAt = Date()
                                self.activeCall = latest
                                self.startDurationTimer()
                                HapticFeedback.success()
                            } catch {
                                self.terminateLocalCall(
                                    reasonText: EngineManager.formatCoreError(error),
                                    callKitReason: .failed,
                                    sendRemoteSignal: false
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private func applyRemoteAnswerSdp(_ rawSdp: String?, callId: String, callKitUuid: UUID) {
        guard let cleanAnswer = rawSdp?.trimmingCharacters(in: .whitespacesAndNewlines),
              !cleanAnswer.isEmpty else {
            return
        }
        guard let pc = peerConnection, pc.signalingState == .haveLocalOffer else {
            let sigState = peerConnection?.signalingState.rawValue ?? -1
            print("[MeyinWebRTC] Buffering early CallAnswer callId=\(callId) pcReady=\(peerConnection != nil) signalingState=\(sigState)")
            pendingRemoteAnswer = (callId: callId, sdp: cleanAnswer, uuid: callKitUuid)
            return
        }
        let remoteAnswer = RTCSessionDescription(type: .answer, sdp: cleanAnswer)
        pc.setRemoteDescription(remoteAnswer) { [weak self, weak pc] err in
            Task { @MainActor [weak self] in
                guard let self, let pc, self.peerConnection === pc else { return }
                if let err {
                    print("[MeyinWebRTC] setRemoteDescription(answer) failed callId=\(callId): \(err.localizedDescription)")
                    self.terminateLocalCall(
                        reasonText: err.localizedDescription,
                        callKitReason: .failed,
                        sendRemoteSignal: true
                    )
                    return
                }
                self.remoteDescriptionSet = true
                self.isMakingIceRestartOffer = false
                print("[MeyinWebRTC] setRemoteDescription(answer) OK callId=\(callId) signaling=\(pc.signalingState.rawValue) ice=\(pc.iceConnectionState.rawValue)")
                self.flushPendingIceCandidates(callId: callId, pc: pc)
                if var current = self.activeCall,
                   current.callId.caseInsensitiveCompare(callId) == .orderedSame {
                    current.phase = .connected
                    current.connectedAt = current.connectedAt ?? Date()
                    self.activeCall = current
                    self.provider.reportOutgoingCall(with: callKitUuid, connectedAt: current.connectedAt)
                    self.configureAudioSession(isVideo: current.isVideo, speaker: self.isSpeakerEnabled)
                    self.startDurationTimer()
                    HapticFeedback.success()
                }
            }
        }
    }

    private func flushPendingIceCandidates(callId: String, pc: RTCPeerConnection) {
        guard let queued = pendingIceCandidates.removeValue(forKey: callId), !queued.isEmpty else {
            return
        }
        for candidate in queued {
            pc.add(candidate) { _ in }
        }
    }

    private func createPeerConnection(iceServers: [RTCIceServer], isVideo: Bool) -> RTCPeerConnection? {
        disposePeerResources()

        let config = RTCConfiguration()
        config.iceServers = iceServers
        config.sdpSemantics = .unifiedPlan
        config.continualGatheringPolicy = .gatherContinually

        let constraints = RTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: nil)
        guard let pc = rtcFactory.peerConnection(with: config, constraints: constraints, delegate: self) else {
            return nil
        }

        let audioSource = rtcFactory.audioSource(
            with: RTCMediaConstraints(mandatoryConstraints: nil, optionalConstraints: nil)
        )
        let audioTrack = rtcFactory.audioTrack(with: audioSource, trackId: "doffzuck-audio-0")
        audioTrack.isEnabled = !isMuted
        pc.add(audioTrack, streamIds: ["doffzuck-media"])
        self.localAudioTrack = audioTrack

        if isVideo {
            let vSource = rtcFactory.videoSource()
            let capturer = RTCCameraVideoCapturer(delegate: vSource)
            let vTrack = rtcFactory.videoTrack(with: vSource, trackId: "doffzuck-video-0")
            vTrack.isEnabled = isLocalVideoEnabled
            pc.add(vTrack, streamIds: ["doffzuck-media"])

            self.videoSource = vSource
            self.videoCapturer = capturer
            self.localVideoTrack = vTrack
            startCameraCapture(capturer: capturer, front: isUsingFrontCamera)
        }

        return pc
    }

    private func startCameraCapture(capturer: RTCCameraVideoCapturer, front: Bool) {
        let desiredPosition: AVCaptureDevice.Position = front ? .front : .back
        let devices = RTCCameraVideoCapturer.captureDevices()
        guard let device = devices.first(where: { $0.position == desiredPosition }) ?? devices.first else {
            return
        }

        let formats = RTCCameraVideoCapturer.supportedFormats(for: device)
        let preferredFormat = formats
            .sorted { lhs, rhs in
                let lDim = CMVideoFormatDescriptionGetDimensions(lhs.formatDescription)
                let rDim = CMVideoFormatDescriptionGetDimensions(rhs.formatDescription)
                return abs(Int(lDim.width) - 640) < abs(Int(rDim.width) - 640)
            }
            .first

        guard let format = preferredFormat else { return }
        let maxFps = format.videoSupportedFrameRateRanges.map(\.maxFrameRate).max() ?? 30
        let targetFps = max(15, min(30, Int(maxFps)))
        capturer.startCapture(with: device, format: format, fps: targetFps, completionHandler: nil)
    }

    private func fetchIceServers() async -> [RTCIceServer] {
        var result: [RTCIceServer] = []
        if let raw = try? await EngineManager.shared.sendSignedJsonRequest(
            method: "GET",
            path: "/api/v1/calls/ice-servers"
        ) {
            let dataObj = (raw["data"] as? [String: Any]) ?? raw
            let list = (dataObj["iceServers"] as? [[String: Any]]) ?? (dataObj["ice_servers"] as? [[String: Any]]) ?? []
            for entry in list {
                let urls = (entry["urls"] as? [String])?.filter { !$0.isEmpty } ?? []
                guard !urls.isEmpty else { continue }
                let user = entry["username"] as? String
                let cred = entry["credential"] as? String
                if let user, !user.isEmpty, let cred, !cred.isEmpty {
                    result.append(RTCIceServer(urlStrings: urls, username: user, credential: cred))
                } else {
                    result.append(RTCIceServer(urlStrings: urls))
                }
            }
        }

        if result.isEmpty {
            result.append(RTCIceServer(urlStrings: [
                "stun:stun.l.google.com:19302",
                "stun:stun1.l.google.com:19302",
                "stun:stun.cloudflare.com:3478",
            ]))
            result.append(RTCIceServer(
                urlStrings: [
                    "turn:openrelay.metered.ca:80",
                    "turn:openrelay.metered.ca:443?transport=tcp",
                ],
                username: "openrelayproject",
                credential: "openrelayproject"
            ))
        }
        return result
    }

    private func performEndOrRejectInternal() {
        guard let current = activeCall else { return }
        let isReject = (!current.isOutgoing && current.phase == .incomingRinging)
        terminateLocalCall(
            reasonText: isReject ? "Đã từ chối cuộc gọi." : "Cuộc gọi đã kết thúc.",
            callKitReason: .remoteEnded,
            sendRemoteSignal: true,
            isRejectSignal: isReject
        )
    }

    private func terminateLocalCall(
        reasonText: String,
        callKitReason: CXCallEndedReason,
        sendRemoteSignal: Bool,
        isRejectSignal: Bool = false
    ) {
        durationTimer?.invalidate()
        durationTimer = nil

        if let current = activeCall {
            let durSec = UInt64(max(0, elapsedSeconds))
            if sendRemoteSignal, let engine = EngineManager.shared.engine {
                if isRejectSignal {
                    _ = try? engine.sendWsCallReject(
                        targetUserId: current.peerId,
                        callId: current.callId,
                        durationSec: durSec
                    )
                } else {
                    _ = try? engine.sendWsCallEnd(
                        targetUserId: current.peerId,
                        callId: current.callId,
                        durationSec: durSec
                    )
                }
            }
            EngineManager.shared.engine?.setActiveCallId(callId: nil)
            provider.reportCall(with: current.callKitUuid, endedAt: Date(), reason: callKitReason)
            callIdByUuid.removeValue(forKey: current.callKitUuid)
            pendingIceCandidates.removeValue(forKey: current.callId)

            var endedSession = current
            endedSession.phase = .ended(reasonText)
            activeCall = endedSession
        }

        disposePeerResources()
        deactivateAudioSession()
        HapticFeedback.light()

        autoDismissTask?.cancel()
        autoDismissTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            guard !Task.isCancelled else { return }
            if let self, case .ended = self.activeCall?.phase {
                self.activeCall = nil
                self.elapsedSeconds = 0
            }
        }
    }

    private func disposePeerResources() {
        iceRestartTask?.cancel()
        iceRestartTask = nil
        isMakingIceRestartOffer = false
        videoCapturer?.stopCapture(completionHandler: nil)
        videoCapturer = nil
        videoSource = nil
        localAudioTrack = nil
        localVideoTrack = nil
        remoteVideoTrack = nil
        remoteDescriptionSet = false
        pendingRemoteAnswer = nil
        peerConnection?.close()
        peerConnection = nil
    }

    // MARK: - ICE Restart (Wi-Fi <-> 4G Seamless Handover)

    private func scheduleIceRestart(afterSeconds delaySeconds: Double) {
        iceRestartTask?.cancel()
        iceRestartTask = Task { @MainActor [weak self] in
            if delaySeconds > 0 {
                try? await Task.sleep(nanoseconds: UInt64(delaySeconds * 1_000_000_000))
            }
            guard !Task.isCancelled, let self else { return }
            self.triggerIceRestart()
        }
    }

    private func triggerIceRestart() {
        guard let call = activeCall,
              let pc = peerConnection,
              let engine = EngineManager.shared.engine else {
            return
        }
        if case .ended = call.phase { return }
        guard !isMakingIceRestartOffer, pc.signalingState == .stable else { return }

        isMakingIceRestartOffer = true
        statusNotice = "Đang khôi phục kết nối mạng cuộc gọi..."
        pc.restartIce()

        let constraints = RTCMediaConstraints(
            mandatoryConstraints: [
                "IceRestart": "true",
                "OfferToReceiveAudio": "true",
                "OfferToReceiveVideo": call.isVideo ? "true" : "false",
            ],
            optionalConstraints: nil
        )
        pc.offer(for: constraints) { [weak self, weak pc] sdp, error in
            guard let sdp, let pc else {
                Task { @MainActor [weak self] in
                    self?.isMakingIceRestartOffer = false
                    print("[MeyinWebRTC] createIceRestartOffer failed: \(error?.localizedDescription ?? "unknown")")
                }
                return
            }
            pc.setLocalDescription(sdp) { [weak self] setErr in
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    if let setErr {
                        self.isMakingIceRestartOffer = false
                        print("[MeyinWebRTC] setLocalIceRestartOffer failed: \(setErr.localizedDescription)")
                        return
                    }
                    guard self.activeCall?.callId.caseInsensitiveCompare(call.callId) == .orderedSame else {
                        self.isMakingIceRestartOffer = false
                        return
                    }
                    do {
                        try engine.sendWsCallIceRestart(
                            targetUserId: call.peerId,
                            callId: call.callId,
                            sdpOffer: sdp.sdp
                        )
                        print("[MeyinWebRTC] Sent call_ice_restart offer callId=\(call.callId)")
                    } catch {
                        self.isMakingIceRestartOffer = false
                        print("[MeyinWebRTC] sendWsCallIceRestart failed: \(error.localizedDescription)")
                    }
                }
            }
        }
    }

    private func handleRemoteIceRestartOffer(_ rawSdp: String?, call: ActiveCallSession) {
        guard let cleanOffer = rawSdp?.trimmingCharacters(in: .whitespacesAndNewlines),
              !cleanOffer.isEmpty,
              let pc = peerConnection else {
            return
        }
        if case .ended = call.phase { return }

        let applyOffer: () -> Void = { [weak self, weak pc] in
            guard let self, let pc, self.peerConnection === pc else { return }
            let remoteDesc = RTCSessionDescription(type: .offer, sdp: cleanOffer)
            pc.setRemoteDescription(remoteDesc) { [weak self, weak pc] setRemoteErr in
                Task { @MainActor [weak self] in
                    guard let self, let pc, self.peerConnection === pc else { return }
                    if let setRemoteErr {
                        print("[MeyinWebRTC] setRemoteDescription(ice_restart) failed: \(setRemoteErr.localizedDescription)")
                        return
                    }
                    self.remoteDescriptionSet = true
                    self.flushPendingIceCandidates(callId: call.callId, pc: pc)
                    let constraints = RTCMediaConstraints(
                        mandatoryConstraints: [
                            "OfferToReceiveAudio": "true",
                            "OfferToReceiveVideo": call.isVideo ? "true" : "false",
                        ],
                        optionalConstraints: nil
                    )
                    pc.answer(for: constraints) { [weak self, weak pc] answerSdp, ansErr in
                        guard let answerSdp, let pc else {
                            Task { @MainActor in
                                print("[MeyinWebRTC] createAnswer(ice_restart) failed: \(ansErr?.localizedDescription ?? "unknown")")
                            }
                            return
                        }
                        pc.setLocalDescription(answerSdp) { [weak self] localErr in
                            Task { @MainActor [weak self] in
                                guard let self else { return }
                                if let localErr {
                                    print("[MeyinWebRTC] setLocalAnswer(ice_restart) failed: \(localErr.localizedDescription)")
                                    return
                                }
                                guard let engine = EngineManager.shared.engine else { return }
                                _ = try? engine.sendWsCallAnswer(
                                    targetUserId: call.peerId,
                                    callId: call.callId,
                                    sdpAnswer: answerSdp.sdp
                                )
                                print("[MeyinWebRTC] Sent CallAnswer for call_ice_restart callId=\(call.callId)")
                            }
                        }
                    }
                }
            }
        }

        if isMakingIceRestartOffer || pc.signalingState != .stable {
            let rollback = RTCSessionDescription(type: .rollback, sdp: "")
            pc.setLocalDescription(rollback) { [weak self] _ in
                Task { @MainActor [weak self] in
                    self?.isMakingIceRestartOffer = false
                    applyOffer()
                }
            }
        } else {
            applyOffer()
        }
    }

    private func applyMuteState(_ muted: Bool) {
        isMuted = muted
        localAudioTrack?.isEnabled = !muted
    }

    private func startDurationTimer() {
        durationTimer?.invalidate()
        durationTimer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self, self.activeCall?.phase == .connected else { return }
                self.elapsedSeconds += 1
            }
        }
    }

    // MARK: - AVAudioSession & Permissions

    private func configureAudioSession(isVideo: Bool, speaker: Bool) {
        let rtcAudio = RTCAudioSession.sharedInstance()
        rtcAudio.lockForConfiguration()
        defer { rtcAudio.unlockForConfiguration() }

        do {
#if compiler(>=6.2)
            let categoryOptions: AVAudioSession.CategoryOptions = [.allowBluetoothHFP, .allowBluetoothA2DP]
#else
            let categoryOptions: AVAudioSession.CategoryOptions = [.allowBluetooth, .allowBluetoothA2DP]
#endif
            try rtcAudio.setCategory(
                AVAudioSession.Category.playAndRecord,
                with: categoryOptions
            )
            try rtcAudio.setMode(isVideo ? .videoChat : .voiceChat)
            try rtcAudio.overrideOutputAudioPort(speaker ? .speaker : .none)
        } catch {
            // Audio routing best-effort on simulator / restricted routes
        }
    }

    private func deactivateAudioSession() {
        let rtcAudio = RTCAudioSession.sharedInstance()
        rtcAudio.lockForConfiguration()
        try? rtcAudio.overrideOutputAudioPort(.none)
        try? rtcAudio.setActive(false)
        rtcAudio.unlockForConfiguration()
    }

    private func requestMediaPermissionsIfNeeded(isVideo: Bool) {
        if AVCaptureDevice.authorizationStatus(for: .audio) == .notDetermined {
            AVCaptureDevice.requestAccess(for: .audio) { _ in }
        }
        if isVideo && AVCaptureDevice.authorizationStatus(for: .video) == .notDetermined {
            AVCaptureDevice.requestAccess(for: .video) { _ in }
        }
    }
}

// MARK: - RTCPeerConnectionDelegate

extension CallSessionManager: RTCPeerConnectionDelegate {
    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didChange stateChanged: RTCSignalingState) {
        Task { @MainActor [weak self] in
            guard let self, self.peerConnection === peerConnection else { return }
            let cid = self.activeCall?.callId ?? "-"
            print("[MeyinWebRTC] signalingState changed callId=\(cid) state=\(stateChanged.rawValue)")
        }
    }

    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didAdd stream: RTCMediaStream) {
        if let firstVideo = stream.videoTracks.first {
            Task { @MainActor [weak self] in
                self?.remoteVideoTrack = firstVideo
            }
        }
    }

    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didRemove stream: RTCMediaStream) {
        let removedVideoTracks = stream.videoTracks
        guard !removedVideoTracks.isEmpty else { return }
        Task { @MainActor [weak self] in
            guard let self else { return }
            if let current = self.remoteVideoTrack,
               removedVideoTracks.contains(where: { $0 === current }) {
                self.remoteVideoTrack = nil
            }
        }
    }

    nonisolated func peerConnectionShouldNegotiate(_ peerConnection: RTCPeerConnection) {}

    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didChange newState: RTCIceConnectionState) {
        Task { @MainActor [weak self] in
            guard let self, self.peerConnection === peerConnection else { return }
            let cid = self.activeCall?.callId ?? "-"
            print("[MeyinWebRTC] iceConnectionState changed callId=\(cid) iceState=\(newState.rawValue) signalingState=\(peerConnection.signalingState.rawValue)")
            switch newState {
            case .connected, .completed:
                self.iceRestartTask?.cancel()
                self.iceRestartTask = nil
                self.isMakingIceRestartOffer = false
                if var current = self.activeCall, current.phase != .connected {
                    current.phase = .connected
                    current.connectedAt = current.connectedAt ?? Date()
                    self.activeCall = current
                    self.startDurationTimer()
                }
                self.statusNotice = nil
            case .disconnected:
                // Transient disconnect (e.g., Wi-Fi <-> 4G handover): schedule ICE restart if it does not self-heal shortly.
                self.statusNotice = "Đang ổn định lại kết nối cuộc gọi..."
                self.scheduleIceRestart(afterSeconds: 2.5)
            case .failed:
                self.statusNotice = "Đang khôi phục kết nối mạng cuộc gọi..."
                self.scheduleIceRestart(afterSeconds: 0.0)
            default:
                break
            }
        }
    }

    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didChange newState: RTCIceGatheringState) {}

    nonisolated func peerConnection(_ peerConnection: RTCPeerConnection, didGenerate candidate: RTCIceCandidate) {
        Task { @MainActor [weak self] in
            guard let self,
                  let call = self.activeCall,
                  let engine = EngineManager.shared.engine else {
                return
            }
            _ = try? engine.sendWsCallIceCandidate(
                targetUserId: call.peerId,
                callId: call.callId,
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

// MARK: - CXProviderDelegate

extension CallSessionManager: CXProviderDelegate {
    nonisolated func providerDidReset(_ provider: CXProvider) {
        Task { @MainActor [weak self] in
            self?.durationTimer?.invalidate()
            self?.durationTimer = nil
            self?.disposePeerResources()
            self?.activeCall = nil
            self?.callIdByUuid.removeAll()
            self?.pendingIceCandidates.removeAll()
            self?.deactivateAudioSession()
            EngineManager.shared.engine?.setActiveCallId(callId: nil)
        }
    }

    nonisolated func provider(_ provider: CXProvider, perform action: CXStartCallAction) {
        Task { @MainActor [weak self] in
            guard let self else {
                action.fail()
                return
            }
            self.configureAudioSession(isVideo: action.isVideo, speaker: action.isVideo)
            action.fulfill()
        }
    }

    nonisolated func provider(_ provider: CXProvider, perform action: CXAnswerCallAction) {
        Task { @MainActor [weak self] in
            guard let self else {
                action.fail()
                return
            }
            self.performAnswerInternal()
            action.fulfill()
        }
    }

    nonisolated func provider(_ provider: CXProvider, perform action: CXEndCallAction) {
        Task { @MainActor [weak self] in
            guard let self else {
                action.fulfill()
                return
            }
            self.performEndOrRejectInternal()
            action.fulfill()
        }
    }

    nonisolated func provider(_ provider: CXProvider, perform action: CXSetMutedCallAction) {
        Task { @MainActor [weak self] in
            self?.applyMuteState(action.isMuted)
            HapticFeedback.light()
            action.fulfill()
        }
    }

    nonisolated func provider(_ provider: CXProvider, didActivate audioSession: AVAudioSession) {
        let rtcAudio = RTCAudioSession.sharedInstance()
        rtcAudio.audioSessionDidActivate(audioSession)
        rtcAudio.isAudioEnabled = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.configureAudioSession(
                isVideo: self.activeCall?.isVideo ?? false,
                speaker: self.isSpeakerEnabled
            )
        }
    }

    nonisolated func provider(_ provider: CXProvider, didDeactivate audioSession: AVAudioSession) {
        let rtcAudio = RTCAudioSession.sharedInstance()
        rtcAudio.isAudioEnabled = false
        rtcAudio.audioSessionDidDeactivate(audioSession)
        Task { @MainActor [weak self] in
            self?.deactivateAudioSession()
        }
    }
}
