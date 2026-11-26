@preconcurrency import AVFoundation
import SwiftUI

// MARK: - Local Camera Preview Controller for Video Calls

@MainActor
private final class CallLocalVideoController: ObservableObject {
    let session = AVCaptureSession()

    private let queue = DispatchQueue(label: "com.doffzuck.ios.call-video")
    private let state = WorkerState()
    @Published var position: AVCaptureDevice.Position = .front

    private final class WorkerState: @unchecked Sendable {
        var videoInput: AVCaptureDeviceInput?
        var configured: Bool = false
    }

    func start() {
        guard AVCaptureDevice.authorizationStatus(for: .video) == .authorized else { return }
        let session = self.session
        let state = self.state
        let position = self.position
        queue.async {
            if !state.configured {
                session.beginConfiguration()
                session.sessionPreset = .medium
                if let device = Self.device(for: position),
                   let input = try? AVCaptureDeviceInput(device: device),
                   session.canAddInput(input) {
                    session.addInput(input)
                    state.videoInput = input
                    state.configured = true
                }
                session.commitConfiguration()
            }
            if state.configured && !session.isRunning {
                session.startRunning()
            }
        }
    }

    func stop() {
        let session = self.session
        queue.async {
            if session.isRunning {
                session.stopRunning()
            }
        }
    }

    func flipCamera() {
        let next: AVCaptureDevice.Position = (position == .front) ? .back : .front
        position = next
        let session = self.session
        let state = self.state
        queue.async {
            guard state.configured,
                  let newDev = Self.device(for: next),
                  let newInput = try? AVCaptureDeviceInput(device: newDev) else {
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

    nonisolated private static func device(for position: AVCaptureDevice.Position) -> AVCaptureDevice? {
        AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: position)
            ?? AVCaptureDevice.default(for: .video)
    }
}

// MARK: - Fullscreen Solid In-App Audio/Video Call Overlay

struct CallOverlayView: View {
    @ObservedObject var callManager: CallSessionManager
    @StateObject private var localVideo = CallLocalVideoController()

    private var formattedDuration: String {
        let mins = callManager.elapsedSeconds / 60
        let secs = callManager.elapsedSeconds % 60
        return String(format: "%02d:%02d", mins, secs)
    }

    var body: some View {
        if let call = callManager.activeCall {
            ZStack {
                Color(red: 0.08, green: 0.09, blue: 0.13)
                    .ignoresSafeArea()

                if call.isVideo && callManager.isLocalVideoEnabled {
                    CameraSessionPreviewView(session: localVideo.session)
                        .ignoresSafeArea()
                        .overlay(Color.black.opacity(0.32).ignoresSafeArea())
                }

                VStack(spacing: 24) {
                    topBadgeBar(call)

                    Spacer()

                    VStack(spacing: 14) {
                        AvatarCircleView(
                            avatarUrl: call.peerAvatar,
                            displayName: call.peerName,
                            size: 96
                        )
                        .overlay(Circle().stroke(Color.white.opacity(0.35), lineWidth: 2))

                        Text(call.peerName)
                            .font(.title2.bold())
                            .foregroundColor(.white)

                        Text(phaseSubtitle(for: call))
                            .font(.subheadline.weight(.medium))
                            .foregroundColor(Color.white.opacity(0.82))

                        if let notice = callManager.statusNotice, !notice.isEmpty {
                            Text(notice)
                                .font(.caption)
                                .foregroundColor(AppPalette.warning)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(Color.black.opacity(0.65))
                                .clipShape(Capsule())
                        }
                    }

                    Spacer()

                    callControlsBar(for: call)
                        .padding(.bottom, 26)
                }
                .padding(.horizontal, 24)
                .padding(.top, 16)
            }
            .onAppear {
                if call.isVideo {
                    localVideo.start()
                }
            }
            .onChange(of: callManager.isLocalVideoEnabled) { enabled in
                if call.isVideo && enabled {
                    localVideo.start()
                } else {
                    localVideo.stop()
                }
            }
            .onDisappear {
                localVideo.stop()
            }
        }
    }

    private func topBadgeBar(_ call: ActiveCallSession) -> some View {
        HStack {
            HStack(spacing: 6) {
                Image(systemName: call.isVideo ? "video.fill" : "phone.fill")
                    .font(.caption.bold())
                    .foregroundColor(AppPalette.primary)
                Text(call.isVideo ? "Video Call · E2EE" : "Audio Call · E2EE")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(.white)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            .background(Color.black.opacity(0.62))
            .clipShape(Capsule())

            Spacer()

            if call.isVideo && callManager.isLocalVideoEnabled {
                Button {
                    HapticFeedback.light()
                    localVideo.flipCamera()
                } label: {
                    Image(systemName: "arrow.triangle.2.circlepath.camera.fill")
                        .font(.subheadline)
                        .foregroundColor(.white)
                        .frame(width: 38, height: 38)
                        .background(Color.black.opacity(0.62))
                        .clipShape(Circle())
                }
                .accessibilityLabel("Đổi camera trước sau")
            }
        }
    }

    private func phaseSubtitle(for call: ActiveCallSession) -> String {
        switch call.phase {
        case .outgoingRinging:
            return call.isVideo ? "Đang gọi video..." : "Đang đổ chuông..."
        case .incomingRinging:
            return call.isVideo ? "Cuộc gọi video đến" : "Cuộc gọi thoại đến"
        case .connecting:
            return "Đang kết nối..."
        case .connected:
            return formattedDuration
        case .ended(let reason):
            return reason
        }
    }

    @ViewBuilder
    private func callControlsBar(for call: ActiveCallSession) -> some View {
        switch call.phase {
        case .incomingRinging:
            HStack(spacing: 48) {
                callActionButton(
                    icon: "phone.down.fill",
                    label: "Từ chối",
                    bgColor: AppPalette.danger,
                    fgColor: .white
                ) {
                    callManager.endOrRejectActiveCall()
                }

                callActionButton(
                    icon: call.isVideo ? "video.fill" : "phone.fill",
                    label: "Trả lời",
                    bgColor: AppPalette.success,
                    fgColor: .white
                ) {
                    callManager.answerActiveIncomingCall()
                }
            }

        case .ended:
            EmptyView()

        default:
            VStack(spacing: 22) {
                HStack(spacing: 28) {
                    callActionButton(
                        icon: callManager.isMuted ? "mic.slash.fill" : "mic.fill",
                        label: callManager.isMuted ? "Đã tắt mic" : "Micro",
                        bgColor: callManager.isMuted ? .white : Color.white.opacity(0.18),
                        fgColor: callManager.isMuted ? .black : .white
                    ) {
                        callManager.toggleMute()
                    }

                    callActionButton(
                        icon: callManager.isSpeakerEnabled ? "speaker.wave.3.fill" : "speaker.wave.2.fill",
                        label: "Loa ngoài",
                        bgColor: callManager.isSpeakerEnabled ? .white : Color.white.opacity(0.18),
                        fgColor: callManager.isSpeakerEnabled ? .black : .white
                    ) {
                        callManager.toggleSpeaker()
                    }

                    if call.isVideo {
                        callActionButton(
                            icon: callManager.isLocalVideoEnabled ? "video.fill" : "video.slash.fill",
                            label: "Camera",
                            bgColor: callManager.isLocalVideoEnabled ? Color.white.opacity(0.18) : .white,
                            fgColor: callManager.isLocalVideoEnabled ? .white : .black
                        ) {
                            callManager.toggleLocalVideo()
                        }
                    }
                }

                callActionButton(
                    icon: "phone.down.fill",
                    label: "Kết thúc",
                    bgColor: AppPalette.danger,
                    fgColor: .white,
                    size: 68
                ) {
                    callManager.endOrRejectActiveCall()
                }
            }
        }
    }

    private func callActionButton(
        icon: String,
        label: String,
        bgColor: Color,
        fgColor: Color,
        size: CGFloat = 58,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            VStack(spacing: 8) {
                Image(systemName: icon)
                    .font(.system(size: size * 0.38, weight: .semibold))
                    .foregroundColor(fgColor)
                    .frame(width: size, height: size)
                    .background(bgColor)
                    .clipShape(Circle())

                Text(label)
                    .font(.caption2.weight(.medium))
                    .foregroundColor(Color.white.opacity(0.88))
            }
        }
    }
}
