import SwiftUI
import UIKit
import WebRTC

// MARK: - Metal-Backed WebRTC Video Renderer (RTCMTLVideoView)

struct RTCVideoTrackView: UIViewRepresentable {
    let track: RTCVideoTrack?
    var isMirrored: Bool = false
    var contentMode: UIView.ContentMode = .scaleAspectFill

    func makeCoordinator() -> Coordinator {
        Coordinator()
    }

    func makeUIView(context: Context) -> RTCMTLVideoView {
        let view = RTCMTLVideoView(frame: .zero)
        view.videoContentMode = contentMode
        view.clipsToBounds = true
        view.backgroundColor = .black
        if isMirrored {
            view.transform = CGAffineTransform(scaleX: -1, y: 1)
        }
        if let track {
            track.add(view)
            context.coordinator.attachedTrack = track
        }
        return view
    }

    func updateUIView(_ uiView: RTCMTLVideoView, context: Context) {
        uiView.videoContentMode = contentMode
        uiView.transform = isMirrored ? CGAffineTransform(scaleX: -1, y: 1) : .identity
        if context.coordinator.attachedTrack !== track {
            context.coordinator.attachedTrack?.remove(uiView)
            if let track {
                track.add(uiView)
            }
            context.coordinator.attachedTrack = track
        }
    }

    static func dismantleUIView(_ uiView: RTCMTLVideoView, coordinator: Coordinator) {
        coordinator.attachedTrack?.remove(uiView)
        coordinator.attachedTrack = nil
    }

    final class Coordinator {
        weak var attachedTrack: RTCVideoTrack?
    }
}

// MARK: - Fullscreen WebRTC Audio/Video Call Overlay

struct CallOverlayView: View {
    @ObservedObject var callManager: CallSessionManager

    private var formattedDuration: String {
        let mins = callManager.elapsedSeconds / 60
        let secs = callManager.elapsedSeconds % 60
        return String(format: "%02d:%02d", mins, secs)
    }

    var body: some View {
        if let call = callManager.activeCall {
            ZStack {
                ZStack {
                    LinearGradient(
                        colors: [
                            Color(red: 0.08, green: 0.09, blue: 0.15),
                            Color(red: 0.04, green: 0.05, blue: 0.09)
                        ],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                    Rectangle()
                        .fill(.ultraThinMaterial)
                        .opacity(0.28)
                }
                .ignoresSafeArea()

                if call.isVideo {
                    if let remoteTrack = callManager.remoteVideoTrack {
                        RTCVideoTrackView(
                            track: remoteTrack,
                            isMirrored: false,
                            contentMode: .scaleAspectFill
                        )
                        .ignoresSafeArea()
                        .overlay(Color.black.opacity(0.18).ignoresSafeArea())
                    } else if callManager.isLocalVideoEnabled, let localTrack = callManager.localVideoTrack {
                        RTCVideoTrackView(
                            track: localTrack,
                            isMirrored: callManager.isUsingFrontCamera,
                            contentMode: .scaleAspectFill
                        )
                        .ignoresSafeArea()
                        .overlay(Color.black.opacity(0.32).ignoresSafeArea())
                    }
                }

                VStack(spacing: 20) {
                    topBadgeBar(call)

                    if call.isVideo && callManager.remoteVideoTrack != nil && callManager.isLocalVideoEnabled,
                       let localTrack = callManager.localVideoTrack {
                        HStack {
                            Spacer()
                            RTCVideoTrackView(
                                track: localTrack,
                                isMirrored: callManager.isUsingFrontCamera,
                                contentMode: .scaleAspectFill
                            )
                            .frame(width: 112, height: 162)
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 16, style: .continuous)
                                    .stroke(Color.white.opacity(0.35), lineWidth: 1)
                            )
                            .shadow(color: .black.opacity(0.45), radius: 8)
                        }
                    }

                    Spacer()

                    if !call.isVideo || callManager.remoteVideoTrack == nil {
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
                                .foregroundColor(Color.white.opacity(0.84))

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
                    } else {
                        VStack(spacing: 4) {
                            Text(call.peerName)
                                .font(.headline.bold())
                                .foregroundColor(.white)
                                .shadow(color: .black.opacity(0.6), radius: 4)
                            Text(phaseSubtitle(for: call))
                                .font(.subheadline.weight(.medium))
                                .foregroundColor(.white.opacity(0.9))
                                .shadow(color: .black.opacity(0.6), radius: 4)
                        }
                    }

                    Spacer(minLength: 24)

                    callControlsBar(for: call)
                        .padding(.bottom, 18)
                }
                .padding(.horizontal, 24)
                .padding(.top, 16)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .ignoresSafeArea(.keyboard, edges: .bottom)
        }
    }

    private func topBadgeBar(_ call: ActiveCallSession) -> some View {
        HStack {
            HStack(spacing: 6) {
                Image(systemName: call.isVideo ? "video.fill" : "phone.fill")
                    .font(.caption.bold())
                    .foregroundColor(AppPalette.primary)
                Text(call.isVideo ? "WebRTC Video · E2EE" : "WebRTC Audio · E2EE")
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
                    callManager.flipCamera()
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
            return "Đang kết nối WebRTC..."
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
                    .foregroundColor(Color.white.opacity(0.9))
            }
        }
        .buttonStyle(.plain)
    }
}
