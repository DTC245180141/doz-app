import SwiftUI

/// Mini-Player / Dynamic Media Pill nổi trên thanh điều hướng đáy khi đang phát nhạc nền
/// (tương đương `DynamicMediaPill.kt` trên Android).
struct DynamicMediaPillHost: View {
    @ObservedObject private var player = DozMediaPlayerManager.shared
    let onOpenMusicPlayer: () -> Void

    var body: some View {
        if let track = player.currentTrack {
            HStack(spacing: 10) {
                Button {
                    HapticFeedback.light()
                    onOpenMusicPlayer()
                } label: {
                    HStack(spacing: 10) {
                        Group {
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
                                        .fill(AppPalette.primarySoft)
                                        .frame(width: 34, height: 34)
                                    Image(systemName: player.isPlaying ? "waveform" : "music.note")
                                        .font(.caption.weight(.bold))
                                        .foregroundColor(AppPalette.primary)
                                }
                            }
                        }

                        VStack(alignment: .leading, spacing: 1) {
                            Text(track.title)
                                .font(.caption.weight(.bold))
                                .foregroundColor(AppPalette.textPrimary)
                                .lineLimit(1)
                            Text(track.artist)
                                .font(.caption2)
                                .foregroundColor(AppPalette.textSecondary)
                                .lineLimit(1)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .buttonStyle(.plain)

                Button {
                    HapticFeedback.light()
                    player.togglePlayPause()
                } label: {
                    Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(AppPalette.primary)
                        .frame(width: 32, height: 32)
                        .background(AppPalette.primarySoft)
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)

                Button {
                    HapticFeedback.light()
                    player.stopAndDismiss()
                } label: {
                    Image(systemName: "xmark")
                        .font(.caption.weight(.bold))
                        .foregroundColor(AppPalette.textSecondary)
                        .frame(width: 28, height: 28)
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(AppPalette.canvas)
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .stroke(AppPalette.border.opacity(0.55), lineWidth: 0.75)
            )
            .shadow(color: Color.black.opacity(0.1), radius: 8, y: 3)
            .transition(.move(edge: .bottom).combined(with: .opacity))
        }
    }
}
