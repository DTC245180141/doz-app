import AVFoundation
import SwiftUI

/// Studio cắt & tách nhạc từ tệp âm thanh hoặc video cục bộ (tương đương `AudioTrimEditSheet.kt` trên Android).
struct AudioTrimEditView: View {
    @Environment(\.dismiss) private var dismiss

    let sourceUrl: URL
    let isFromVideo: Bool
    var initialTitle: String = ""
    var initialArtist: String = "Meyin Studio"
    let onSaved: (DozMusicTrack) -> Void

    @State private var isInspecting: Bool = true
    @State private var totalDurationMs: Double = 1000
    @State private var startMs: Double = 0
    @State private var endMs: Double = 1000
    @State private var volumePercent: Double = 100
    @State private var fadeInOutEnabled: Bool = false
    @State private var titleInput: String = ""
    @State private var artistInput: String = "Meyin Studio"

    @State private var previewPlayer: AVPlayer?
    @State private var isPreviewPlaying: Bool = false
    @State private var isExporting: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    if isInspecting {
                        VStack(spacing: 12) {
                            MeyinLoadingView()
                            Text("Đang phân tích luồng âm thanh...")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 36)
                        .solidCard()
                    } else {
                        metadataCard
                        trimRangeCard
                        audioEffectsCard

                        if let errorMessage, !errorMessage.isEmpty {
                            Text(errorMessage)
                                .font(.caption)
                                .foregroundColor(AppPalette.danger)
                                .padding(12)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(AppPalette.dangerSoft)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }

                        HStack(spacing: 12) {
                            Button {
                                togglePreview()
                            } label: {
                                Label(
                                    isPreviewPlaying ? "Dừng nghe thử" : "Nghe thử đoạn cắt",
                                    systemImage: isPreviewPlaying ? "pause.fill" : "play.fill"
                                )
                            }
                            .buttonStyle(SolidSecondaryButtonStyle())
                            .disabled(isExporting)

                            Button {
                                Task { await exportAndSave() }
                            } label: {
                                HStack(spacing: 6) {
                                    if isExporting { MeyinLoadingView() }
                                    Text(isExporting ? "Đang xuất..." : "Lưu vào Thư viện")
                                }
                            }
                            .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isExporting || endMs - startMs < 500))
                            .disabled(isExporting || endMs - startMs < 500)
                        }
                    }
                }
                .padding(18)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle(isFromVideo ? "Tách nhạc từ Video" : "Cắt & Chỉnh âm thanh")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") {
                        stopPreview()
                        dismiss()
                    }
                    .disabled(isExporting)
                }
            }
            .task {
                await inspectSource()
            }
            .onDisappear {
                stopPreview()
            }
        }
    }

    private var metadataCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Thông tin bản nhạc")
                .font(.subheadline.weight(.bold))
                .foregroundColor(AppPalette.textPrimary)

            TextField("Tên bài nhạc", text: $titleInput)
                .padding(12)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

            TextField("Nghệ sĩ / Nguồn", text: $artistInput)
                .padding(12)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .solidCard()
    }

    private var trimRangeCard: some View {
        let clipDur = max(0, Int64(endMs - startMs))
        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("Cắt đoạn phát", systemImage: "scissors")
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
                Text("Độ dài: \(DozMusicTrack.formatDuration(ms: clipDur))")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.primary)
            }

            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text("Điểm bắt đầu: \(DozMusicTrack.formatDuration(ms: Int64(startMs)))")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                    Spacer()
                }
                Slider(
                    value: Binding(
                        get: { startMs },
                        set: { newVal in
                            startMs = min(newVal, max(0, endMs - 500))
                        }
                    ),
                    in: 0...max(1000, totalDurationMs)
                )
                .tint(AppPalette.primary)
            }

            VStack(alignment: .leading, spacing: 4) {
                HStack {
                    Text("Điểm kết thúc: \(DozMusicTrack.formatDuration(ms: Int64(endMs)))")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                    Spacer()
                }
                Slider(
                    value: Binding(
                        get: { endMs },
                        set: { newVal in
                            endMs = max(newVal, min(totalDurationMs, startMs + 500))
                        }
                    ),
                    in: 0...max(1000, totalDurationMs)
                )
                .tint(AppPalette.primary)
            }
        }
        .solidCard()
    }

    private var audioEffectsCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("Âm lượng: \(Int(volumePercent))%", systemImage: "speaker.wave.2.fill")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
            }
            Slider(value: $volumePercent, in: 10...100, step: 5)
                .tint(AppPalette.primary)

            Toggle("Hiệu ứng nhỏ dần đầu & cuối (Fade In/Out)", isOn: $fadeInOutEnabled)
                .font(.subheadline)
                .tint(AppPalette.primary)
        }
        .solidCard()
    }

    private func inspectSource() async {
        isInspecting = true
        let asset = AVURLAsset(url: sourceUrl)
        let audioTracks = (try? await asset.loadTracks(withMediaType: .audio)) ?? []
        guard !audioTracks.isEmpty else {
            errorMessage = isFromVideo
                ? "Video này không có track âm thanh hợp lệ."
                : "Không tìm thấy luồng âm thanh trong tệp đã chọn."
            isInspecting = false
            return
        }

        let duration = (try? await asset.load(.duration)) ?? .zero
        let durMs = max(1000.0, CMTimeGetSeconds(duration) * 1000.0)
        totalDurationMs = durMs
        startMs = 0
        endMs = durMs
        if titleInput.isEmpty {
            let base = sourceUrl.deletingPathExtension().lastPathComponent
            titleInput = initialTitle.isEmpty ? (base.isEmpty ? "Đoạn nhạc Meyin" : base) : initialTitle
        }
        if artistInput.isEmpty {
            artistInput = initialArtist
        }
        isInspecting = false
    }

    private func togglePreview() {
        if isPreviewPlaying {
            stopPreview()
            return
        }
        DozMediaPlayerManager.shared.pauseIfPlaying()
        let item = AVPlayerItem(url: sourceUrl)
        let player = AVPlayer(playerItem: item)
        player.volume = Float(volumePercent / 100.0)
        let startTime = CMTime(value: Int64(startMs), timescale: 1000)
        player.seek(to: startTime, toleranceBefore: .zero, toleranceAfter: .zero)
        player.play()
        self.previewPlayer = player
        self.isPreviewPlaying = true
    }

    private func stopPreview() {
        previewPlayer?.pause()
        previewPlayer = nil
        isPreviewPlaying = false
    }

    private func exportAndSave() async {
        guard !isExporting else { return }
        stopPreview()
        isExporting = true
        errorMessage = nil
        defer { isExporting = false }

        let asset = AVURLAsset(url: sourceUrl)
        let trackId = "local-\(UUID().uuidString.lowercased())"
        let outUrl = LocalMusicLibraryStore.studioDirectory().appendingPathComponent("\(trackId).m4a")
        try? FileManager.default.removeItem(at: outUrl)

        guard let exporter = AVAssetExportSession(asset: asset, presetName: AVAssetExportPresetAppleM4A) else {
            errorMessage = "Thiết bị không hỗ trợ xuất định dạng âm thanh M4A."
            HapticFeedback.error()
            return
        }

        let start = CMTime(value: Int64(startMs), timescale: 1000)
        let end = CMTime(value: Int64(endMs), timescale: 1000)
        exporter.timeRange = CMTimeRange(start: start, end: end)
        exporter.outputURL = outUrl
        exporter.outputFileType = .m4a

        if let audioTrack = (try? await asset.loadTracks(withMediaType: .audio))?.first {
            let mix = AVMutableAudioMix()
            let params = AVMutableAudioMixInputParameters(track: audioTrack)
            let vol = Float(volumePercent / 100.0)
            if fadeInOutEnabled && (endMs - startMs) >= 2000 {
                let fadeDur = CMTime(seconds: 1.0, preferredTimescale: 1000)
                params.setVolumeRamp(fromStartVolume: 0.0, toEndVolume: vol, timeRange: CMTimeRange(start: start, duration: fadeDur))
                let fadeOutStart = CMTimeSubtract(end, fadeDur)
                params.setVolumeRamp(fromStartVolume: vol, toEndVolume: 0.0, timeRange: CMTimeRange(start: fadeOutStart, duration: fadeDur))
            } else {
                params.setVolume(vol, at: start)
            }
            mix.inputParameters = [params]
            exporter.audioMix = mix
        }

        await withCheckedContinuation { continuation in
            exporter.exportAsynchronously {
                continuation.resume()
            }
        }

        guard exporter.status == .completed else {
            errorMessage = exporter.error?.localizedDescription ?? "Không thể xuất âm thanh."
            HapticFeedback.error()
            return
        }

        let cleanTitle = titleInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanArtist = artistInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let saved = DozMusicTrack(
            id: trackId,
            title: cleanTitle.isEmpty ? "Nhạc Meyin Studio" : cleanTitle,
            artist: cleanArtist.isEmpty ? "Meyin Studio" : cleanArtist,
            genre: isFromVideo ? "Video Extract" : "Studio Trim",
            durationMs: max(500, Int64(endMs - startMs)),
            streamPath: outUrl.absoluteString,
            artworkUrl: nil,
            localFilePath: outUrl.path,
            isLocalTrim: true
        )
        LocalMusicLibraryStore.addLocalTrack(saved)
        HapticFeedback.success()
        onSaved(saved)
        dismiss()
    }
}
