import AVFoundation
import CallKit
import Combine
import Foundation
import UIKit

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

// MARK: - CallSessionManager (CallKit + AVAudioSession + Rust Core Signaling)

/// Coordinates `CoreEvent.callSignalingReceived` and `sendWsCall*` methods in `SoulLinkEngine`
/// with native iOS `CallKit` (`CXProvider` / `CXCallController`) and `AVAudioSession`.
@MainActor
final class CallSessionManager: NSObject, ObservableObject {
    static let shared = CallSessionManager()

    @Published var activeCall: ActiveCallSession?
    @Published var isMuted: Bool = false
    @Published var isSpeakerEnabled: Bool = false
    @Published var isLocalVideoEnabled: Bool = true
    @Published var elapsedSeconds: Int = 0
    @Published var statusNotice: String?

    private let provider: CXProvider
    private let callController = CXCallController()
    private var callIdByUuid: [UUID: String] = [:]
    private var cancellables: Set<AnyCancellable> = []
    private var durationTimer: Timer?
    private var autoDismissTask: Task<Void, Never>?
    private var isBoundToEvents: Bool = false

    private override init() {
        let config = CXProviderConfiguration()
        config.supportsVideo = true
        config.maximumCallGroups = 1
        config.maximumCallsPerCallGroup = 1
        config.supportedHandleTypes = [.generic]
        self.provider = CXProvider(configuration: config)
        super.init()
        self.provider.setDelegate(self, queue: DispatchQueue.main)
    }

    func startObserving(engineManager: EngineManager) {
        guard !isBoundToEvents else { return }
        isBoundToEvents = true

        engineManager.eventBridge.eventsPublisher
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
        guard let engine = EngineManager.shared.engine else {
            statusNotice = "Rust Core chưa sẵn sàng cho cuộc gọi."
            return
        }

        let cleanName = peerName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? "Người dùng DoffZuck"
            : peerName
        let uuid = UUID()
        let callId = uuid.uuidString.lowercased()

        callIdByUuid[uuid] = callId
        isMuted = false
        isSpeakerEnabled = isVideo
        isLocalVideoEnabled = isVideo
        elapsedSeconds = 0
        statusNotice = nil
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

        // Register outgoing call with native iOS CallKit
        let handle = CXHandle(type: .generic, value: cleanName)
        let startAction = CXStartCallAction(call: uuid, handle: handle)
        startAction.isVideo = isVideo
        startAction.contactIdentifier = cleanName

        let transaction = CXTransaction(action: startAction)
        callController.request(transaction) { [weak self] error in
            Task { @MainActor [weak self] in
                if let error {
                    self?.statusNotice = "CallKit: \(error.localizedDescription)"
                }
            }
        }

        let offerSdp = Self.buildMinimalSignalingSdp(isVideo: isVideo, isOffer: true)
        do {
            try engine.sendWsCallInvite(
                targetUserId: peerId,
                callId: callId,
                isVideo: isVideo,
                sdpOffer: offerSdp
            )
            provider.reportOutgoingCall(with: uuid, startedConnectingAt: Date())
            HapticFeedback.medium()
        } catch {
            let formatted = EngineManager.formatCoreError(error)
            terminateLocalCall(
                reasonText: formatted,
                callKitReason: .failed,
                sendRemoteSignal: false
            )
        }
    }

    // MARK: - User Actions (Accept / Reject / End / Mute / Speaker)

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
                    self?.isMuted = nextMuted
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
        HapticFeedback.light()
    }

    /// Sends a local ICE candidate over `SoulLinkEngine.sendWsCallIceCandidate` when WebRTC trickles candidates.
    func sendLocalIceCandidate(candidate: String, sdpMid: String?, sdpMlineIndex: Int32) {
        guard let call = activeCall, let engine = EngineManager.shared.engine else { return }
        _ = try? engine.sendWsCallIceCandidate(
            targetUserId: call.peerId,
            callId: call.callId,
            candidate: candidate,
            sdpMid: sdpMid,
            sdpMlineIndex: sdpMlineIndex
        )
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
            current.phase = .connected
            current.connectedAt = Date()
            activeCall = current
            provider.reportOutgoingCall(with: current.callKitUuid, connectedAt: current.connectedAt)
            configureAudioSession(isVideo: current.isVideo, speaker: isSpeakerEnabled)
            startDurationTimer()
            HapticFeedback.success()

        case "call_ice_candidate":
            guard var current = activeCall,
                  current.callId.caseInsensitiveCompare(signal.callId) == .orderedSame else {
                return
            }
            current.receivedIceCount += 1
            activeCall = current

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

    private func presentIncomingCall(from signal: CallSignalRecord) {
        if let existing = activeCall,
           existing.callId.caseInsensitiveCompare(signal.callId) != .orderedSame {
            if let engine = EngineManager.shared.engine {
                _ = try? engine.sendWsCallBusy(
                    targetUserId: signal.peerId,
                    callId: signal.callId,
                    durationSec: 0
                )
            }
            return
        }

        let uuid = UUID(uuidString: signal.callId) ?? UUID()
        callIdByUuid[uuid] = signal.callId
        let callerName = (signal.peerName?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
            ? signal.peerName!
            : "Người dùng DoffZuck"

        isMuted = false
        isSpeakerEnabled = signal.isVideo
        isLocalVideoEnabled = signal.isVideo
        elapsedSeconds = 0
        statusNotice = nil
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
            Task { @MainActor [weak self] in
                if let error {
                    self?.statusNotice = "Không thể mở thông báo CallKit: \(error.localizedDescription)"
                }
            }
        }
    }

    // MARK: - Internal State Transitions

    private func performAnswerInternal() {
        guard var current = activeCall, let engine = EngineManager.shared.engine else { return }
        requestMediaPermissionsIfNeeded(isVideo: current.isVideo)
        configureAudioSession(isVideo: current.isVideo, speaker: current.isVideo)

        _ = engine.consumeIncomingCallOffer(callId: current.callId)
        engine.setActiveCallId(callId: current.callId)

        let answerSdp = Self.buildMinimalSignalingSdp(isVideo: current.isVideo, isOffer: false)
        do {
            try engine.sendWsCallAnswer(
                targetUserId: current.peerId,
                callId: current.callId,
                sdpAnswer: answerSdp
            )
            current.phase = .connected
            current.connectedAt = Date()
            activeCall = current
            startDurationTimer()
            HapticFeedback.success()
        } catch {
            terminateLocalCall(
                reasonText: EngineManager.formatCoreError(error),
                callKitReason: .failed,
                sendRemoteSignal: false
            )
        }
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

            var endedSession = current
            endedSession.phase = .ended(reasonText)
            activeCall = endedSession
        }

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
        let session = AVAudioSession.sharedInstance()
        do {
#if compiler(>=6.2)
            let categoryOptions: AVAudioSession.CategoryOptions = [.allowBluetoothHFP, .allowBluetoothA2DP]
#else
            let categoryOptions: AVAudioSession.CategoryOptions = [.allowBluetooth, .allowBluetoothA2DP]
#endif
            try session.setCategory(
                .playAndRecord,
                mode: isVideo ? .videoChat : .voiceChat,
                options: categoryOptions
            )
            try session.setActive(true)
            try session.overrideOutputAudioPort(speaker ? .speaker : .none)
        } catch {
            // Audio session routing is best-effort on simulator / restricted routes
        }
    }

    private func deactivateAudioSession() {
        let session = AVAudioSession.sharedInstance()
        try? session.overrideOutputAudioPort(.none)
        try? session.setActive(false, options: [.notifyOthersOnDeactivation])
    }

    private func requestMediaPermissionsIfNeeded(isVideo: Bool) {
        if AVCaptureDevice.authorizationStatus(for: .audio) == .notDetermined {
            AVCaptureDevice.requestAccess(for: .audio) { _ in }
        }
        if isVideo && AVCaptureDevice.authorizationStatus(for: .video) == .notDetermined {
            AVCaptureDevice.requestAccess(for: .video) { _ in }
        }
    }

    private static func buildMinimalSignalingSdp(isVideo: Bool, isOffer: Bool) -> String {
        let sessionId = Int(Date().timeIntervalSince1970)
        var lines = [
            "v=0",
            "o=doffzuck-ios \(sessionId) 2 IN IP4 127.0.0.1",
            "s=DoffZuck \(isOffer ? "Offer" : "Answer")",
            "t=0 0",
            "m=audio 9 UDP/TLS/RTP/SAVPF 111",
            "c=IN IP4 0.0.0.0",
            "a=rtpmap:111 opus/48000/2",
            "a=sendrecv",
        ]
        if isVideo {
            lines.append("m=video 9 UDP/TLS/RTP/SAVPF 96")
            lines.append("c=IN IP4 0.0.0.0")
            lines.append("a=rtpmap:96 H264/90000")
            lines.append("a=sendrecv")
        }
        return lines.joined(separator: "\r\n") + "\r\n"
    }
}

// MARK: - CXProviderDelegate

extension CallSessionManager: CXProviderDelegate {
    nonisolated func providerDidReset(_ provider: CXProvider) {
        Task { @MainActor [weak self] in
            self?.durationTimer?.invalidate()
            self?.durationTimer = nil
            self?.activeCall = nil
            self?.callIdByUuid.removeAll()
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
            self?.isMuted = action.isMuted
            HapticFeedback.light()
            action.fulfill()
        }
    }

    nonisolated func provider(_ provider: CXProvider, didActivate audioSession: AVAudioSession) {
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.configureAudioSession(
                isVideo: self.activeCall?.isVideo ?? false,
                speaker: self.isSpeakerEnabled
            )
        }
    }

    nonisolated func provider(_ provider: CXProvider, didDeactivate audioSession: AVAudioSession) {
        Task { @MainActor [weak self] in
            self?.deactivateAudioSession()
        }
    }
}
