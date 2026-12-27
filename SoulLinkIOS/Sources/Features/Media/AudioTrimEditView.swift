import AVFoundation
import SwiftUI
import UIKit

/// Thanh trượt mảnh chuẩn iOS dùng chung cho Âm lượng (AudioTrimEditView) và 5 dải tần EQ.
struct MeyinSlimSlider: View {
    @Binding var value: Double
    let range: ClosedRange<Double>
    var step: Double? = nil
    var activeTint: Color = AppPalette.textPrimary
    var trackTint: Color = AppPalette.border.opacity(0.65)
    var centerOrigin: Double? = nil
    var isEnabled: Bool = true
    var onEditingChanged: ((Bool) -> Void)? = nil

    @State private var isDragging: Bool = false

    private var span: Double {
        max(0.0001, range.upperBound - range.lowerBound)
    }

    private var fraction: CGFloat {
        CGFloat(max(0, min(1, (value - range.lowerBound) / span)))
    }

    var body: some View {
        GeometryReader { geo in
            let width = max(1, geo.size.width)
            let thumbSize: CGFloat = isDragging ? 18 : 16
            let usable = max(1, width - thumbSize)
            let thumbX = usable * fraction

            ZStack(alignment: .leading) {
                Capsule()
                    .fill(trackTint)
                    .frame(height: 3)

                activeTrack(width: width, thumbSize: thumbSize, usable: usable)

                Circle()
                    .fill(Color.white)
                    .frame(width: thumbSize, height: thumbSize)
                    .overlay(
                        Circle()
                            .stroke(isEnabled ? activeTint.opacity(0.35) : AppPalette.border, lineWidth: 0.75)
                    )
                    .shadow(color: Color.black.opacity(isEnabled ? 0.16 : 0.06), radius: 2.5, y: 1)
                    .offset(x: thumbX)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { drag in
                        guard isEnabled else { return }
                        if !isDragging {
                            isDragging = true
                            onEditingChanged?(true)
                        }
                        let pct = Double(max(0, min(1, (drag.location.x - thumbSize * 0.5) / usable)))
                        var next = range.lowerBound + pct * span
                        if let step, step > 0 {
                            next = (next / step).rounded() * step
                        }
                        value = max(range.lowerBound, min(range.upperBound, next))
                    }
                    .onEnded { _ in
                        guard isEnabled else { return }
                        isDragging = false
                        onEditingChanged?(false)
                    }
            )
            .opacity(isEnabled ? 1.0 : 0.5)
        }
        .frame(height: 28)
        .accessibilityAdjustableAction { direction in
            guard isEnabled else { return }
            let delta = step ?? (span / 20.0)
            switch direction {
            case .increment: value = min(range.upperBound, value + delta)
            case .decrement: value = max(range.lowerBound, value - delta)
            @unknown default: break
            }
        }
    }

    @ViewBuilder
    private func activeTrack(width: CGFloat, thumbSize: CGFloat, usable: CGFloat) -> some View {
        let halfThumb = thumbSize * 0.5
        if let origin = centerOrigin {
            let originFrac = CGFloat(max(0, min(1, (origin - range.lowerBound) / span)))
            let originX = halfThumb + usable * originFrac
            let currentX = halfThumb + usable * fraction
            let startX = min(originX, currentX)
            let fillW = max(0, abs(currentX - originX))
            Capsule()
                .fill(isEnabled ? activeTint : AppPalette.textSecondary.opacity(0.4))
                .frame(width: fillW, height: 3)
                .offset(x: startX)
        } else {
            Capsule()
                .fill(isEnabled ? activeTint : AppPalette.textSecondary.opacity(0.4))
                .frame(width: max(0, halfThumb + usable * fraction), height: 3)
        }
    }
}

/// Studio cắt & tách nhạc từ tệp âm thanh hoặc video cục bộ trên Meyin iOS.
struct AudioTrimEditView: View {
    @Environment(\.dismiss) private var dismiss
    @FocusState private var focusedField: TrimField?

    let sourceUrl: URL
    let isFromVideo: Bool
    var initialTitle: String = ""
    var initialArtist: String = ""
    let onSaved: (DozMusicTrack) -> Void

    private enum TrimField {
        case title
        case artist
    }

    private let minClipMs: Double = 1000
    private let previewOwnerId = "audio-trim-preview"

    @State private var isInspecting: Bool = true
    @State private var totalDurationMs: Double = 1000
    @State private var startMs: Double = 0
    @State private var endMs: Double = 1000
    @State private var playheadMs: Double = 0
    @State private var volumePercent: Double = 100
    @State private var fadeInOutEnabled: Bool = false
    @State private var titleInput: String = ""
    @State private var artistInput: String = ""
    @State private var waveformSamples: [CGFloat] = []

    @State private var previewPlayer: AVPlayer?
    @State private var previewTimeObserver: Any?
    @State private var previewEndObserver: NSObjectProtocol?
    @State private var isPreviewPlaying: Bool = false
    @State private var isExporting: Bool = false
    @State private var errorMessage: String?

    private var calmAccent: Color {
        Color(uiColor: UIColor { traits in
            traits.userInterfaceStyle == .dark
                ? UIColor(red: 196.0 / 255.0, green: 190.0 / 255.0, blue: 224.0 / 255.0, alpha: 1.0)
                : UIColor(red: 63.0 / 255.0, green: 63.0 / 255.0, blue: 70.0 / 255.0, alpha: 1.0)
        })
    }

    private var calmAccentSoft: Color {
        calmAccent.opacity(0.14)
    }

    private var minimumAllowedClipMs: Double {
        min(minClipMs, max(100, totalDurationMs))
    }

    private var canSave: Bool {
        !isInspecting && !isExporting && (endMs - startMs) >= minimumAllowedClipMs
    }

    var body: some View {
        VStack(spacing: 0) {
            centeredHeaderBar
            Divider().background(AppPalette.border.opacity(0.55))
            mainScrollArea
        }
        .background(AppPalette.background.ignoresSafeArea())
        .safeAreaInset(edge: .bottom, spacing: 0) {
            bottomActionBar
        }
        .toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button("Xong") { focusedField = nil }
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
            }
        }
        .task { await inspectSource() }
        .onDisappear { stopPreview() }
    }

    // MARK: - Centered Header (ZStack prevents left button from shifting title)

    private var centeredHeaderBar: some View {
        ZStack {
            Text(isFromVideo ? "Tách nhạc từ Video" : "Cắt & Chỉnh âm thanh")
                .font(.headline.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)
                .lineLimit(1)
                .padding(.horizontal, 72)

            HStack {
                Button("Hủy") {
                    focusedField = nil
                    stopPreview()
                    dismiss()
                }
                .font(.body)
                .foregroundColor(AppPalette.textPrimary)
                .disabled(isExporting)
                .padding(.horizontal, 4)
                .frame(minHeight: 36)
                Spacer()
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(AppPalette.surface)
    }

    // MARK: - Main Content

    private var mainScrollArea: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if isInspecting {
                    inspectingCard
                } else {
                    metadataCard
                    trimWaveformCard
                    audioEffectsCard
                    if let errorMessage, !errorMessage.isEmpty {
                        errorBanner(errorMessage)
                    }
                }
            }
            .padding(16)
            .padding(.bottom, 12)
        }
        .scrollDismissesKeyboard(.interactively)
        .onTapGesture { focusedField = nil }
    }

    private var inspectingCard: some View {
        VStack(spacing: 12) {
            MeyinLoadingView()
            Text("Đang phân tích luồng âm thanh...")
                .font(.footnote)
                .foregroundColor(AppPalette.textSecondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 44)
        .solidCard()
    }

    private var metadataCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Thông tin bản nhạc")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)

            clearableInputField(
                placeholder: "Nhập tên bài hát...",
                text: $titleInput,
                field: .title
            )
            clearableInputField(
                placeholder: "Nghệ sĩ / Nguồn",
                text: $artistInput,
                field: .artist
            )
        }
        .solidCard(cornerRadius: 16, padding: 14)
    }

    private func clearableInputField(
        placeholder: String,
        text: Binding<String>,
        field: TrimField
    ) -> some View {
        HStack(spacing: 8) {
            TextField(placeholder, text: text)
                .font(.subheadline)
                .foregroundColor(AppPalette.textPrimary)
                .focused($focusedField, equals: field)
                .submitLabel(field == .title ? .next : .done)
                .onSubmit {
                    focusedField = (field == .title) ? .artist : nil
                }

            if !text.wrappedValue.isEmpty {
                Button {
                    HapticFeedback.light()
                    text.wrappedValue = ""
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 16))
                        .foregroundColor(AppPalette.textSecondary.opacity(0.75))
                        .frame(width: 28, height: 28)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Xóa nhanh")
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 9)
        .background(AppPalette.surfaceElevated)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private var trimWaveformCard: some View {
        let clipDur = max(0, Int64((endMs - startMs).rounded()))
        return VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 6) {
                Image(systemName: "scissors")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                Text("Cắt đoạn phát")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
                Text("Tối thiểu 1 giây")
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
            }

            WaveformRangeTrimBar(
                samples: waveformSamples,
                totalDurationMs: totalDurationMs,
                minClipMs: minimumAllowedClipMs,
                accentColor: calmAccent,
                startMs: $startMs,
                endMs: $endMs,
                playheadMs: $playheadMs,
                onScrubSeek: { targetMs in
                    seekPreview(toMs: targetMs)
                }
            )

            HStack(spacing: 6) {
                timestampBadge(
                    label: "Bắt đầu",
                    value: DozMusicTrack.formatDuration(ms: Int64(startMs.rounded())),
                    alignment: .leading
                )
                timestampBadge(
                    label: "Đã chọn",
                    value: DozMusicTrack.formatDuration(ms: clipDur),
                    alignment: .center,
                    highlighted: true
                )
                timestampBadge(
                    label: "Kết thúc",
                    value: DozMusicTrack.formatDuration(ms: Int64(endMs.rounded())),
                    alignment: .trailing
                )
            }
        }
        .solidCard(cornerRadius: 16, padding: 14)
    }

    private func timestampBadge(
        label: String,
        value: String,
        alignment: HorizontalAlignment,
        highlighted: Bool = false
    ) -> some View {
        VStack(alignment: alignment, spacing: 2) {
            Text(label)
                .font(.caption2)
                .foregroundColor(AppPalette.textSecondary)
            Text(verbatim: value)
                .font(.caption.weight(.semibold).monospacedDigit())
                .foregroundColor(highlighted ? AppPalette.textPrimary : AppPalette.textSecondary)
        }
        .frame(maxWidth: .infinity, alignment: Alignment(horizontal: alignment, vertical: .center))
        .padding(.vertical, 6)
        .padding(.horizontal, 8)
        .background(highlighted ? calmAccentSoft : AppPalette.surfaceElevated)
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
    }

    private var audioEffectsCard: some View {
        VStack(spacing: 12) {
            VStack(spacing: 4) {
                HStack {
                    Image(systemName: "speaker.wave.2")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textSecondary)
                    Text("Âm lượng")
                        .font(.subheadline.weight(.medium))
                        .foregroundColor(AppPalette.textPrimary)
                    Spacer()
                    Text(verbatim: "\(Int(volumePercent.rounded()))%")
                        .font(.caption.weight(.semibold).monospacedDigit())
                        .foregroundColor(AppPalette.textSecondary)
                }

                MeyinSlimSlider(
                    value: $volumePercent,
                    range: 10...100,
                    step: 5,
                    activeTint: calmAccent,
                    onEditingChanged: { _ in
                        previewPlayer?.volume = Float(volumePercent / 100.0)
                    }
                )
                .onChange(of: volumePercent) { next in
                    previewPlayer?.volume = Float(next / 100.0)
                }
            }

            Divider().background(AppPalette.border.opacity(0.45))

            Toggle(isOn: $fadeInOutEnabled) {
                Text("Fade In / Out đầu & cuối")
                    .font(.subheadline.weight(.medium))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
            }
            .tint(calmAccent)
        }
        .solidCard(cornerRadius: 16, padding: 14)
    }

    private func errorBanner(_ text: String) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.caption)
                .foregroundColor(AppPalette.danger)
            Text(verbatim: text)
                .font(.caption)
                .foregroundColor(AppPalette.danger)
                .frame(maxWidth: .infinity, alignment: .leading)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(12)
        .background(AppPalette.dangerSoft)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private var bottomActionBar: some View {
        VStack(spacing: 0) {
            Divider().background(AppPalette.border.opacity(0.55))
            HStack(spacing: 10) {
                Button {
                    focusedField = nil
                    HapticFeedback.light()
                    togglePreview()
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: isPreviewPlaying ? "stop.fill" : "play.fill")
                            .font(.caption.weight(.bold))
                        Text(isPreviewPlaying ? "Dừng" : "Nghe thử")
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(1)
                    }
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(maxWidth: .infinity)
                    .frame(height: 44)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AppPalette.border.opacity(0.65), lineWidth: 0.7)
                    )
                }
                .buttonStyle(.meyinPress)
                .disabled(isInspecting || isExporting)

                Button {
                    focusedField = nil
                    HapticFeedback.light()
                    Task { await exportAndSave() }
                } label: {
                    HStack(spacing: 6) {
                        if isExporting {
                            ProgressView()
                                .scaleEffect(0.8)
                                .tint(Color(uiColor: .systemBackground))
                        }
                        Text(isExporting ? "Đang lưu..." : "Lưu vào Thư viện")
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(1)
                    }
                    .foregroundColor(canSave ? Color(uiColor: .systemBackground) : AppPalette.textSecondary)
                    .frame(maxWidth: .infinity)
                    .frame(height: 44)
                    .background(canSave ? calmAccent : AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.meyinPress)
                .disabled(!canSave)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .background(AppPalette.surface)
        }
    }

    // MARK: - Inspect & Waveform Extraction

    private func inspectSource() async {
        isInspecting = true
        errorMessage = nil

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
        let rawSeconds = CMTimeGetSeconds(duration)
        let durMs = max(1000.0, (rawSeconds.isFinite && rawSeconds > 0 ? rawSeconds : 1.0) * 1000.0)
        totalDurationMs = durMs
        startMs = 0
        endMs = durMs
        playheadMs = 0

        // Never prefill internal temporary picker filenames in the song title field.
        titleInput = initialTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        artistInput = initialArtist.trimmingCharacters(in: .whitespacesAndNewlines)
        isInspecting = false

        let samples = await Self.extractWaveformSamples(from: sourceUrl, barCount: 54)
        if !Task.isCancelled {
            waveformSamples = samples
        }
    }

    private static func extractWaveformSamples(from url: URL, barCount: Int) async -> [CGFloat] {
        await Task.detached(priority: .utility) {
            let fallback = Self.deterministicFallbackBars(count: barCount)
            let asset = AVURLAsset(url: url)
            guard let track = (try? await asset.loadTracks(withMediaType: .audio))?.first,
                  let reader = try? AVAssetReader(asset: asset) else {
                return fallback
            }
            let outputSettings: [String: Any] = [
                AVFormatIDKey: kAudioFormatLinearPCM,
                AVLinearPCMBitDepthKey: 16,
                AVLinearPCMIsBigEndianKey: false,
                AVLinearPCMIsFloatKey: false,
                AVLinearPCMIsNonInterleaved: false,
                AVNumberOfChannelsKey: 1,
                AVSampleRateKey: 8000,
            ]
            let output = AVAssetReaderTrackOutput(track: track, outputSettings: outputSettings)
            guard reader.canAdd(output) else { return fallback }
            reader.add(output)
            guard reader.startReading() else { return fallback }

            var rawPeaks: [Float] = []
            rawPeaks.reserveCapacity(1200)
            let strideSamples = 64

            while let sampleBuffer = output.copyNextSampleBuffer() {
                guard let blockBuffer = CMSampleBufferGetDataBuffer(sampleBuffer) else { continue }
                var length = 0
                var dataPointer: UnsafeMutablePointer<Int8>?
                let status = CMBlockBufferGetDataPointer(
                    blockBuffer,
                    atOffset: 0,
                    lengthAtOffsetOut: nil,
                    totalLengthOut: &length,
                    dataPointerOut: &dataPointer
                )
                guard status == kCMBlockBufferNoErr, let ptr = dataPointer, length >= 2 else { continue }
                let sampleCount = length / 2
                let int16Ptr = ptr.withMemoryRebound(to: Int16.self, capacity: sampleCount) { $0 }
                var localMax: Float = 0
                var countInBucket = 0
                for idx in 0..<sampleCount {
                    let absVal = abs(Float(int16Ptr[idx])) / 32768.0
                    if absVal > localMax { localMax = absVal }
                    countInBucket += 1
                    if countInBucket >= strideSamples {
                        rawPeaks.append(localMax)
                        localMax = 0
                        countInBucket = 0
                    }
                }
                if countInBucket > 0 { rawPeaks.append(localMax) }
                if rawPeaks.count >= 6000 { break }
            }

            guard !rawPeaks.isEmpty else { return fallback }
            let bucketSize = max(1, rawPeaks.count / max(1, barCount))
            var bars: [CGFloat] = []
            bars.reserveCapacity(barCount)
            for b in 0..<barCount {
                let lo = b * bucketSize
                let hi = min(rawPeaks.count, lo + bucketSize)
                guard lo < hi else {
                    bars.append(0.18)
                    continue
                }
                var peak: Float = 0
                for k in lo..<hi where rawPeaks[k] > peak { peak = rawPeaks[k] }
                bars.append(CGFloat(max(0.12, min(1.0, peak))))
            }
            let maxPeak = bars.max() ?? 1.0
            guard maxPeak > 0.01 else { return fallback }
            return bars.map { max(0.12, min(1.0, $0 / maxPeak)) }
        }.value
    }

    private static func deterministicFallbackBars(count: Int) -> [CGFloat] {
        (0..<count).map { idx in
            let wave = abs(sin(Double(idx) * 0.42)) * 0.55 + abs(cos(Double(idx) * 0.19)) * 0.30
            return CGFloat(max(0.14, min(0.95, wave + 0.12)))
        }
    }

    // MARK: - Preview Playback & Seek-On-Drag

    private func ensurePreviewPlayerLoaded() -> AVPlayer {
        if let existing = previewPlayer { return existing }
        let item = AVPlayerItem(url: sourceUrl)
        let player = AVPlayer(playerItem: item)
        player.volume = Float(volumePercent / 100.0)

        let interval = CMTime(seconds: 0.05, preferredTimescale: 600)
        previewTimeObserver = player.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak player] time in
            Task { @MainActor in
                let ms = CMTimeGetSeconds(time) * 1000.0
                guard ms.isFinite && ms >= 0 else { return }
                playheadMs = ms
                if isPreviewPlaying && ms >= endMs {
                    player?.pause()
                    isPreviewPlaying = false
                    playheadMs = startMs
                    player?.seek(
                        to: CMTime(value: Int64(startMs), timescale: 1000),
                        toleranceBefore: .zero,
                        toleranceAfter: .zero
                    )
                }
            }
        }

        previewEndObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: item,
            queue: .main
        ) { _ in
            Task { @MainActor in
                isPreviewPlaying = false
                playheadMs = startMs
            }
        }

        self.previewPlayer = player
        return player
    }

    private func seekPreview(toMs targetMs: Double) {
        let clamped = max(0, min(totalDurationMs, targetMs))
        playheadMs = clamped
        guard previewPlayer != nil else { return }
        previewPlayer?.seek(
            to: CMTime(value: Int64(clamped), timescale: 1000),
            toleranceBefore: .zero,
            toleranceAfter: .zero
        )
    }

    private func togglePreview() {
        if isPreviewPlaying {
            previewPlayer?.pause()
            isPreviewPlaying = false
            AudioPlaybackCoordinator.shared.releaseFocus(owner: .preview(id: previewOwnerId), deactivateSession: true)
            return
        }
        AudioPlaybackCoordinator.shared.claimPreviewFocus(id: previewOwnerId)
        let player = ensurePreviewPlayerLoaded()
        player.volume = Float(volumePercent / 100.0)
        let startAt = (playheadMs >= startMs && playheadMs < endMs - 120) ? playheadMs : startMs
        playheadMs = startAt
        player.seek(
            to: CMTime(value: Int64(startAt), timescale: 1000),
            toleranceBefore: .zero,
            toleranceAfter: .zero
        ) { _ in
            Task { @MainActor in
                player.play()
                isPreviewPlaying = true
            }
        }
    }

    private func stopPreview() {
        if let token = previewTimeObserver, let player = previewPlayer {
            player.removeTimeObserver(token)
            previewTimeObserver = nil
        }
        if let obs = previewEndObserver {
            NotificationCenter.default.removeObserver(obs)
            previewEndObserver = nil
        }
        previewPlayer?.pause()
        previewPlayer = nil
        isPreviewPlaying = false
        AudioPlaybackCoordinator.shared.releaseFocus(owner: .preview(id: previewOwnerId), deactivateSession: true)
    }

    // MARK: - Reliable Audio-Only Export (Composition + Reader/Writer Fallback)

    private func exportAndSave() async {
        guard !isExporting else { return }
        stopPreview()
        isExporting = true
        errorMessage = nil
        defer { isExporting = false }

        let dir = LocalMusicLibraryStore.studioDirectory()
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)

        let trackId = "local-\(UUID().uuidString.lowercased())"
        let outUrl = dir.appendingPathComponent("\(trackId).m4a")
        try? FileManager.default.removeItem(at: outUrl)

        let asset = AVURLAsset(url: sourceUrl)
        guard let sourceAudioTrack = (try? await asset.loadTracks(withMediaType: .audio))?.first else {
            errorMessage = "Không tìm thấy track âm thanh hợp lệ để lưu."
            HapticFeedback.error()
            return
        }

        let assetDur = (try? await asset.load(.duration)) ?? .zero
        let assetDurSec = CMTimeGetSeconds(assetDur)
        guard assetDurSec.isFinite && assetDurSec > 0 else {
            errorMessage = "Không đọc được độ dài tệp âm thanh gốc."
            HapticFeedback.error()
            return
        }

        let clampedStartSec = max(0, min(assetDurSec - 0.1, startMs / 1000.0))
        let clampedEndSec = max(clampedStartSec + 0.1, min(assetDurSec, endMs / 1000.0))
        let startTime = CMTime(seconds: clampedStartSec, preferredTimescale: 1000)
        let clipDuration = CMTime(seconds: clampedEndSec - clampedStartSec, preferredTimescale: 1000)
        let sourceRange = CMTimeRange(start: startTime, duration: clipDuration)
        let targetVolume = Float(max(0.05, min(1.0, volumePercent / 100.0)))
        let applyFade = fadeInOutEnabled && (clampedEndSec - clampedStartSec) >= 2.0

        var exportErrorText: String?

        // Primary path: Audio-only AVMutableComposition + AVAssetExportPresetAppleM4A
        do {
            try await exportWithComposition(
                sourceTrack: sourceAudioTrack,
                sourceRange: sourceRange,
                outputUrl: outUrl,
                volume: targetVolume,
                applyFade: applyFade
            )
        } catch {
            exportErrorText = error.localizedDescription
            try? FileManager.default.removeItem(at: outUrl)
        }

        // Fallback path: AVAssetReader + AVAssetWriter PCM -> AAC (handles tricky .mov/spatial/non-AAC tracks)
        if !Self.isValidNonEmptyFile(outUrl) {
            do {
                try await Self.exportWithReaderWriter(
                    asset: asset,
                    audioTrack: sourceAudioTrack,
                    sourceRange: sourceRange,
                    outputUrl: outUrl,
                    volume: targetVolume,
                    applyFade: applyFade
                )
            } catch {
                try? FileManager.default.removeItem(at: outUrl)
                errorMessage = exportErrorText ?? error.localizedDescription
                HapticFeedback.error()
                return
            }
        }

        guard Self.isValidNonEmptyFile(outUrl) else {
            errorMessage = exportErrorText ?? "Không thể xuất tệp âm thanh M4A."
            HapticFeedback.error()
            return
        }

        let fileSize = ((try? FileManager.default.attributesOfItem(atPath: outUrl.path)[.size]) as? NSNumber)?.int64Value ?? 0
        let cleanTitle = titleInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanArtist = artistInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let finalDurMs = max(500, Int64(((clampedEndSec - clampedStartSec) * 1000.0).rounded()))

        let saved = DozMusicTrack(
            id: trackId,
            title: cleanTitle.isEmpty ? "Âm thanh đã tách" : cleanTitle,
            artist: cleanArtist,
            genre: isFromVideo ? "Video Extract" : "Studio Trim",
            durationMs: finalDurMs,
            streamPath: outUrl.absoluteString,
            artworkUrl: nil,
            localFilePath: outUrl.path,
            isLocalTrim: true,
            formatLabel: "M4A",
            sizeBytes: fileSize
        )
        LocalMusicLibraryStore.addLocalTrack(saved)
        HapticFeedback.success()
        onSaved(saved)
        dismiss()
    }

    private func exportWithComposition(
        sourceTrack: AVAssetTrack,
        sourceRange: CMTimeRange,
        outputUrl: URL,
        volume: Float,
        applyFade: Bool
    ) async throws {
        let composition = AVMutableComposition()
        guard let compAudioTrack = composition.addMutableTrack(
            withMediaType: .audio,
            preferredTrackID: kCMPersistentTrackID_Invalid
        ) else {
            throw NSError(domain: "MeyinAudioTrim", code: -1, userInfo: [NSLocalizedDescriptionKey: "Không khởi tạo được track âm thanh."])
        }
        try compAudioTrack.insertTimeRange(sourceRange, of: sourceTrack, at: .zero)

        guard let exporter = AVAssetExportSession(asset: composition, presetName: AVAssetExportPresetAppleM4A) else {
            throw NSError(domain: "MeyinAudioTrim", code: -2, userInfo: [NSLocalizedDescriptionKey: "Thiết bị không hỗ trợ xuất định dạng M4A."])
        }
        guard exporter.supportedFileTypes.contains(.m4a) else {
            throw NSError(domain: "MeyinAudioTrim", code: -3, userInfo: [NSLocalizedDescriptionKey: "Nguồn âm thanh không tương thích định dạng M4A."])
        }

        exporter.outputURL = outputUrl
        exporter.outputFileType = .m4a
        exporter.timeRange = CMTimeRange(start: .zero, duration: sourceRange.duration)

        if applyFade || volume < 0.99 {
            let mix = AVMutableAudioMix()
            let params = AVMutableAudioMixInputParameters(track: compAudioTrack)
            if applyFade {
                let fadeDur = CMTime(seconds: 1.0, preferredTimescale: 1000)
                params.setVolumeRamp(
                    fromStartVolume: 0.0,
                    toEndVolume: volume,
                    timeRange: CMTimeRange(start: .zero, duration: fadeDur)
                )
                let fadeOutStart = CMTimeSubtract(sourceRange.duration, fadeDur)
                params.setVolumeRamp(
                    fromStartVolume: volume,
                    toEndVolume: 0.0,
                    timeRange: CMTimeRange(start: fadeOutStart, duration: fadeDur)
                )
            } else {
                params.setVolume(volume, at: .zero)
            }
            mix.inputParameters = [params]
            exporter.audioMix = mix
        }

        await withCheckedContinuation { continuation in
            exporter.exportAsynchronously { continuation.resume() }
        }

        guard exporter.status == .completed else {
            throw exporter.error ?? NSError(domain: "MeyinAudioTrim", code: -4, userInfo: [NSLocalizedDescriptionKey: "Không thể xuất âm thanh M4A."])
        }
    }

    private static func exportWithReaderWriter(
        asset: AVURLAsset,
        audioTrack: AVAssetTrack,
        sourceRange: CMTimeRange,
        outputUrl: URL,
        volume: Float,
        applyFade: Bool
    ) async throws {
        try await Task.detached(priority: .userInitiated) {
            let reader = try AVAssetReader(asset: asset)
            reader.timeRange = sourceRange

            let readSettings: [String: Any] = [
                AVFormatIDKey: kAudioFormatLinearPCM,
                AVSampleRateKey: 44100,
                AVNumberOfChannelsKey: 2,
                AVLinearPCMBitDepthKey: 16,
                AVLinearPCMIsBigEndianKey: false,
                AVLinearPCMIsFloatKey: false,
                AVLinearPCMIsNonInterleaved: false,
            ]
            let readerOutput = AVAssetReaderTrackOutput(track: audioTrack, outputSettings: readSettings)
            guard reader.canAdd(readerOutput) else {
                throw NSError(domain: "MeyinAudioTrim", code: -10, userInfo: [NSLocalizedDescriptionKey: "Không đọc được luồng âm thanh."])
            }
            reader.add(readerOutput)

            let writer = try AVAssetWriter(outputURL: outputUrl, fileType: .m4a)
            let writeSettings: [String: Any] = [
                AVFormatIDKey: kAudioFormatMPEG4AAC,
                AVSampleRateKey: 44100,
                AVNumberOfChannelsKey: 2,
                AVEncoderBitRateKey: 192_000,
            ]
            let writerInput = AVAssetWriterInput(mediaType: .audio, outputSettings: writeSettings)
            writerInput.expectsMediaDataInRealTime = false
            guard writer.canAdd(writerInput) else {
                throw NSError(domain: "MeyinAudioTrim", code: -11, userInfo: [NSLocalizedDescriptionKey: "Không tạo được tệp M4A đầu ra."])
            }
            writer.add(writerInput)

            guard reader.startReading() else {
                throw reader.error ?? NSError(domain: "MeyinAudioTrim", code: -12, userInfo: [NSLocalizedDescriptionKey: "Không bắt đầu đọc âm thanh được."])
            }
            guard writer.startWriting() else {
                throw writer.error ?? NSError(domain: "MeyinAudioTrim", code: -13, userInfo: [NSLocalizedDescriptionKey: "Không ghi được tệp M4A."])
            }
            writer.startSession(atSourceTime: sourceRange.start)

            let clipStartSec = CMTimeGetSeconds(sourceRange.start)
            let clipDurSec = max(0.1, CMTimeGetSeconds(sourceRange.duration))

            while reader.status == .reading {
                guard let sampleBuffer = readerOutput.copyNextSampleBuffer() else { break }
                if applyFade || volume < 0.99 {
                    let ptsSec = CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sampleBuffer))
                    let relSec = max(0, ptsSec - clipStartSec)
                    var gain = volume
                    if applyFade && clipDurSec >= 2.0 {
                        if relSec < 1.0 {
                            gain *= Float(relSec)
                        } else if relSec > clipDurSec - 1.0 {
                            gain *= Float(max(0, clipDurSec - relSec))
                        }
                    }
                    Self.scaleInt16PcmBuffer(sampleBuffer, gain: gain)
                }
                while !writerInput.isReadyForMoreMediaData && writer.status == .writing {
                    try? await Task.sleep(nanoseconds: 5_000_000)
                }
                if writer.status != .writing { break }
                writerInput.append(sampleBuffer)
            }

            writerInput.markAsFinished()
            await withCheckedContinuation { continuation in
                writer.finishWriting { continuation.resume() }
            }

            if writer.status != .completed {
                throw writer.error ?? NSError(domain: "MeyinAudioTrim", code: -14, userInfo: [NSLocalizedDescriptionKey: "Lưu tệp âm thanh thất bại."])
            }
        }.value
    }

    private static func scaleInt16PcmBuffer(_ sampleBuffer: CMSampleBuffer, gain: Float) {
        guard let blockBuffer = CMSampleBufferGetDataBuffer(sampleBuffer) else { return }
        var length = 0
        var dataPointer: UnsafeMutablePointer<Int8>?
        let status = CMBlockBufferGetDataPointer(
            blockBuffer,
            atOffset: 0,
            lengthAtOffsetOut: nil,
            totalLengthOut: &length,
            dataPointerOut: &dataPointer
        )
        guard status == kCMBlockBufferNoErr,
              let ptr = dataPointer,
              length >= 2,
              CMBlockBufferIsRangeContiguous(blockBuffer, atOffset: 0, length: length) else {
            return
        }
        let count = length / 2
        let int16Ptr = ptr.withMemoryRebound(to: Int16.self, capacity: count) { $0 }
        for idx in 0..<count {
            let scaled = Float(int16Ptr[idx]) * gain
            int16Ptr[idx] = Int16(max(Float(Int16.min), min(Float(Int16.max), scaled)))
        }
    }

    private static func isValidNonEmptyFile(_ url: URL) -> Bool {
        guard let attrs = try? FileManager.default.attributesOfItem(atPath: url.path),
              let size = attrs[.size] as? NSNumber else {
            return false
        }
        return size.int64Value > 1024
    }
}

// MARK: - Unified Dual-Handle Waveform Trim Range Bar

private struct WaveformRangeTrimBar: View {
    let samples: [CGFloat]
    let totalDurationMs: Double
    let minClipMs: Double
    let accentColor: Color

    @Binding var startMs: Double
    @Binding var endMs: Double
    @Binding var playheadMs: Double
    let onScrubSeek: (Double) -> Void

    @State private var dragStartAnchorMs: Double?
    @State private var dragEndAnchorMs: Double?

    private let handleWidth: CGFloat = 14
    private let barHeight: CGFloat = 68

    var body: some View {
        GeometryReader { geo in
            let totalWidth = max(60, geo.size.width)
            let trackWidth = max(20, totalWidth - handleWidth * 2)
            let safeDur = max(1, totalDurationMs)
            let startFrac = CGFloat(max(0, min(1, startMs / safeDur)))
            let endFrac = CGFloat(max(startFrac, min(1, endMs / safeDur)))
            let headFrac = CGFloat(max(0, min(1, playheadMs / safeDur)))

            let startX = handleWidth + trackWidth * startFrac
            let endX = handleWidth + trackWidth * endFrac
            let headX = handleWidth + trackWidth * headFrac

            ZStack(alignment: .leading) {
                ZStack(alignment: .leading) {
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(AppPalette.surfaceElevated)
                        .frame(height: barHeight)

                    waveformBarsRow(width: trackWidth)
                        .offset(x: handleWidth)

                    // Dim unselected left & right regions
                    if startX > 0 {
                        Rectangle()
                            .fill(Color.black.opacity(0.28))
                            .frame(width: max(0, startX), height: barHeight)
                    }
                    if endX < totalWidth {
                        Rectangle()
                            .fill(Color.black.opacity(0.28))
                            .frame(width: max(0, totalWidth - endX), height: barHeight)
                            .offset(x: endX)
                    }

                    // Selected frame outline (crisp thin border)
                    RoundedRectangle(cornerRadius: 6, style: .continuous)
                        .fill(accentColor.opacity(0.10))
                        .frame(width: max(2, endX - startX), height: barHeight)
                        .overlay(
                            RoundedRectangle(cornerRadius: 6, style: .continuous)
                                .stroke(accentColor, lineWidth: 1.5)
                        )
                        .offset(x: startX)

                    // Real-time moving playhead indicator
                    if headX >= startX - 1 && headX <= endX + 1 {
                        Capsule()
                            .fill(Color.white)
                            .frame(width: 2.5, height: barHeight - 6)
                            .shadow(color: Color.black.opacity(0.35), radius: 2)
                            .offset(x: headX - 1.25)
                    }
                }
                .frame(width: totalWidth, height: barHeight)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                // Left draggable handle (kept outside clipShape so full 28pt hit zone stays active)
                trimHandle(isLeft: true)
                    .offset(x: startX - handleWidth)
                    .gesture(
                        DragGesture(minimumDistance: 0)
                            .onChanged { drag in
                                let anchor = dragStartAnchorMs ?? startMs
                                if dragStartAnchorMs == nil { dragStartAnchorMs = anchor }
                                let deltaMs = Double(drag.translation.width / trackWidth) * safeDur
                                let maxAllowedStart = max(0, endMs - minClipMs)
                                let next = max(0, min(maxAllowedStart, anchor + deltaMs))
                                startMs = next
                                onScrubSeek(next)
                            }
                            .onEnded { _ in
                                dragStartAnchorMs = nil
                                HapticFeedback.light()
                            }
                    )

                // Right draggable handle
                trimHandle(isLeft: false)
                    .offset(x: endX)
                    .gesture(
                        DragGesture(minimumDistance: 0)
                            .onChanged { drag in
                                let anchor = dragEndAnchorMs ?? endMs
                                if dragEndAnchorMs == nil { dragEndAnchorMs = anchor }
                                let deltaMs = Double(drag.translation.width / trackWidth) * safeDur
                                let minAllowedEnd = min(safeDur, startMs + minClipMs)
                                let next = max(minAllowedEnd, min(safeDur, anchor + deltaMs))
                                endMs = next
                                onScrubSeek(next)
                            }
                            .onEnded { _ in
                                dragEndAnchorMs = nil
                                HapticFeedback.light()
                            }
                    )
            }
            .frame(height: barHeight)
        }
        .frame(height: barHeight)
    }

    private func waveformBarsRow(width: CGFloat) -> some View {
        let bars: [CGFloat] = samples.isEmpty
            ? (0..<48).map { idx in CGFloat(0.2 + 0.55 * abs(sin(Double(idx) * 0.45))) }
            : samples
        return HStack(spacing: 2) {
            ForEach(Array(bars.enumerated()), id: \.offset) { _, amp in
                Capsule()
                    .fill(AppPalette.textSecondary.opacity(0.45))
                    .frame(maxWidth: .infinity)
                    .frame(height: max(8, (barHeight - 18) * amp))
            }
        }
        .frame(width: width, height: barHeight)
    }

    private func trimHandle(isLeft: Bool) -> some View {
        let corners: UIRectCorner = isLeft ? [.topLeft, .bottomLeft] : [.topRight, .bottomRight]
        return ZStack {
            TrimHandleCornerShape(corners: corners, radius: 8)
                .fill(accentColor)
                .frame(width: handleWidth, height: barHeight)

            Capsule()
                .fill(Color(uiColor: .systemBackground).opacity(0.85))
                .frame(width: 2.5, height: 22)
        }
        .frame(width: max(handleWidth, 28), height: barHeight)
        .contentShape(Rectangle())
        .offset(x: -(28 - handleWidth) * 0.5)
    }
}

private struct TrimHandleCornerShape: Shape {
    let corners: UIRectCorner
    let radius: CGFloat

    func path(in rect: CGRect) -> Path {
        let path = UIBezierPath(
            roundedRect: rect,
            byRoundingCorners: corners,
            cornerRadii: CGSize(width: radius, height: radius)
        )
        return Path(path.cgPath)
    }
}
