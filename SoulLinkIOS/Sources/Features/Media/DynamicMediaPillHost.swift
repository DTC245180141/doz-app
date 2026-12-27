import SwiftUI

/// Mini-Player / Dynamic Media Pill nổi trên thanh điều hướng đáy khi đang phát nhạc nền
/// (tương đương `DynamicMediaPill.kt` trên Android).
struct DynamicMediaPillHost: View {
    @ObservedObject private var player = DozMediaPlayerManager.shared
    @Environment(\.colorScheme) private var colorScheme

    var isDarkSurface: Bool = false
    let onOpenMusicPlayer: () -> Void

    var body: some View {
        if player.isMiniPlayerVisible, let track = player.currentTrack {
            let useDark = isDarkSurface || colorScheme == .dark
            let titleColor: Color = useDark ? .white : AppPalette.textPrimary
            let subtitleColor: Color = useDark ? Color.white.opacity(0.68) : AppPalette.textSecondary
            let fallbackCircleBg: Color = useDark ? Color.white.opacity(0.14) : AppPalette.primarySoft
            let fallbackIconColor: Color = useDark ? MeyinAccent.lavender : AppPalette.primary
            let playButtonBg: Color = useDark ? MeyinAccent.purple : MeyinAccent.heart
            let closeIconColor: Color = useDark ? Color.white.opacity(0.72) : AppPalette.textSecondary
            let shape = RoundedRectangle(cornerRadius: 18, style: .continuous)

            HStack(spacing: 8) {
                Button {
                    HapticFeedback.light()
                    onOpenMusicPlayer()
                } label: {
                    HStack(spacing: 10) {
                        artworkThumb(track: track, bg: fallbackCircleBg, iconColor: fallbackIconColor)

                        VStack(alignment: .leading, spacing: 1) {
                            Text(verbatim: track.title)
                                .font(.caption.weight(.bold))
                                .foregroundColor(titleColor)
                                .lineLimit(1)
                            Text(verbatim: track.artist)
                                .font(.caption2)
                                .foregroundColor(subtitleColor)
                                .lineLimit(1)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .buttonStyle(.meyinPress)

                Button {
                    HapticFeedback.light()
                    player.togglePlayPause()
                } label: {
                    Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(.white)
                        .frame(width: 34, height: 34)
                        .background(playButtonBg)
                        .clipShape(Circle())
                }
                .buttonStyle(.meyinPress)
                .accessibilityLabel(player.isPlaying ? "Tạm dừng nhạc" : "Phát nhạc")

                Button {
                    HapticFeedback.light()
                    player.nextTrack()
                } label: {
                    Image(systemName: "forward.end.fill")
                        .font(.caption.weight(.bold))
                        .foregroundColor(titleColor)
                        .frame(width: 32, height: 32)
                        .contentShape(Circle())
                }
                .buttonStyle(.meyinPress)
                .accessibilityLabel("Bài tiếp theo")

                Button {
                    HapticFeedback.light()
                    withAnimation(MeyinMotion.miniPlayer) {
                        player.stopAndDismiss()
                    }
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 12, weight: .bold))
                        .foregroundColor(closeIconColor)
                        .frame(width: 32, height: 32)
                        .contentShape(Circle())
                }
                .buttonStyle(.meyinPress)
                .accessibilityLabel("Đóng trình phát nhạc")
            }
            .padding(.leading, 12)
            .padding(.trailing, 8)
            .padding(.vertical, 8)
            .background {
                pillBackground(useDark: useDark, shape: shape)
            }
            .clipShape(shape)
            .overlay(
                shape.stroke(
                    useDark ? Color.white.opacity(0.16) : AppPalette.border.opacity(0.55),
                    lineWidth: 0.75
                )
            )
            .shadow(color: Color.black.opacity(useDark ? 0.42 : 0.10), radius: 10, x: 0, y: 3)
            .transition(.meyinMiniPlayer)
        }
    }

    @ViewBuilder
    private func pillBackground(useDark: Bool, shape: RoundedRectangle) -> some View {
        if useDark {
            ZStack {
                shape.fill(.ultraThinMaterial)
                shape.fill(Color(red: 22.0 / 255.0, green: 22.0 / 255.0, blue: 26.0 / 255.0).opacity(0.76))
            }
            .environment(\.colorScheme, .dark)
        } else {
            ZStack {
                shape.fill(.thinMaterial)
                shape.fill(Color.white.opacity(0.28))
            }
        }
    }

    @ViewBuilder
    private func artworkThumb(track: DozMusicTrack, bg: Color, iconColor: Color) -> some View {
        if let artwork = player.currentArtworkImage {
            Image(uiImage: artwork)
                .resizable()
                .scaledToFill()
                .frame(width: 34, height: 34)
                .clipShape(Circle())
        } else if let artUrl = track.artworkUrl, !artUrl.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            ProtectedAsyncImage(urlOrPath: artUrl, contentMode: .fill)
                .frame(width: 34, height: 34)
                .clipShape(Circle())
        } else {
            ZStack {
                Circle()
                    .fill(bg)
                    .frame(width: 34, height: 34)
                Image(systemName: player.isPlaying ? "waveform" : "music.note")
                    .font(.caption.weight(.bold))
                    .foregroundColor(iconColor)
            }
        }
    }
}
