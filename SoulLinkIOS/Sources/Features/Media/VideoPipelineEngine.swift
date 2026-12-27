import AVFoundation
import AVKit
import SwiftUI

// MARK: - Video Export Quality Presets

enum VideoExportQualityPreset: String, CaseIterable, Identifiable {
    case hd720
    case hd1080

    var id: String { rawValue }

    var label: String {
        switch self {
        case .hd720: return "720p (Nhanh & Nhẹ)"
        case .hd1080: return "1080p (Sắc nét)"
        }
    }

    var avPresetName: String {
        switch self {
        case .hd720: return AVAssetExportPreset1280x720
        case .hd1080: return AVAssetExportPreset1920x1080
        }
    }
}

// MARK: - Native AVFoundation Video Compressor & MP4 Exporter

enum NativeVideoExporter {
    /// Transcodes and optimizes any local `.mov` / `.mp4` video into an H.264/AAC MP4
    /// with `shouldOptimizeForNetworkUse = true` before handing off to Rust Core `uploadVideoFromStream`.
    static func exportStandardMp4(
        sourceUrl: URL,
        quality: VideoExportQualityPreset = .hd720,
        onProgress: (@MainActor (Double) -> Void)? = nil
    ) async throws -> URL {
        let asset = AVURLAsset(url: sourceUrl)
        let candidatePresets = [
            quality.avPresetName,
            AVAssetExportPreset1280x720,
            AVAssetExportPresetMediumQuality,
        ]

        var chosenPreset = AVAssetExportPresetPassthrough
        for preset in candidatePresets {
            if await AVAssetExportSession.compatibility(
                ofExportPreset: preset,
                with: asset,
                outputFileType: .mp4
            ) {
                chosenPreset = preset
                break
            }
        }

        guard let exportSession = AVAssetExportSession(asset: asset, presetName: chosenPreset) else {
            return sourceUrl
        }

        let outputFileType: AVFileType = exportSession.supportedFileTypes.contains(.mp4)
            ? .mp4
            : (exportSession.supportedFileTypes.first ?? .mov)
        let fileExt = outputFileType == .mp4 ? "mp4" : "mov"
        let outputUrl = FileManager.default.temporaryDirectory
            .appendingPathComponent("doffzuck_export_\(UUID().uuidString).\(fileExt)")

        if FileManager.default.fileExists(atPath: outputUrl.path) {
            try? FileManager.default.removeItem(at: outputUrl)
        }

        exportSession.outputURL = outputUrl
        exportSession.outputFileType = outputFileType
        exportSession.shouldOptimizeForNetworkUse = true

        let progressTask = Task {
            while !Task.isCancelled && (exportSession.status == .waiting || exportSession.status == .exporting) {
                let p = Double(exportSession.progress)
                if let onProgress {
                    await onProgress(max(0.0, min(1.0, p)))
                }
                try? await Task.sleep(nanoseconds: 120_000_000)
            }
        }

        await exportSession.export()
        progressTask.cancel()

        switch exportSession.status {
        case .completed:
            if let onProgress {
                await onProgress(1.0)
            }
            return outputUrl

        case .cancelled:
            try? FileManager.default.removeItem(at: outputUrl)
            throw CancellationError()

        default:
            try? FileManager.default.removeItem(at: outputUrl)
            let reason = exportSession.error?.localizedDescription ?? "Không thể nén video sang chuẩn MP4."
            throw SoulLinkError.InvalidInput(reason: reason)
        }
    }
}

// MARK: - Protected Video Loader (AudioSession + Authenticated Temp MP4 Cache + AVURLAsset Fallback)

enum VideoPlaybackError: LocalizedError {
    case invalidUrl(String)
    case httpError(statusCode: Int, detail: String)
    case emptyOrInvalidPayload(String)
    case playerFailed(String)

    var errorDescription: String? {
        switch self {
        case .invalidUrl(let raw):
            return "Đường dẫn video không hợp lệ (\(raw))."
        case .httpError(let statusCode, let detail):
            if statusCode == 404 || statusCode == 410 {
                return "Video không tồn tại hoặc đã bị xóa (HTTP \(statusCode))."
            }
            if statusCode == 401 || statusCode == 403 {
                return "Không có quyền phát video hoặc phiên xác thực đã hết hạn (HTTP \(statusCode))."
            }
            return detail.isEmpty
                ? "Máy chủ trả về lỗi HTTP \(statusCode) khi tải video."
                : "Lỗi tải video (HTTP \(statusCode)): \(detail)"
        case .emptyOrInvalidPayload(let detail):
            return "Dữ liệu video không hợp lệ: \(detail)"
        case .playerFailed(let detail):
            return "Không thể phát video: \(detail)"
        }
    }
}

internal enum ProtectedVideoLoader {
    private static let downloadSession: URLSession = {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 30
        config.timeoutIntervalForResource = 180
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        return URLSession(configuration: config)
    }()

    /// Forces movie playback audio category so videos always emit sound even when iPhone silent switch is ON.
    static func configurePlaybackAudioSession() {
        do {
            let audioSession = AVAudioSession.sharedInstance()
            try audioSession.setCategory(.playback, mode: .moviePlayback, options: [])
            try audioSession.setActive(true)
        } catch {
            // Continue playback gracefully if OS audio route rejects category activation
        }
    }

    /// Prepares an `AVPlayerItem` guaranteed to authenticate against `https://api.duanlqd.tech`
    /// and play both H.265/HEVC and H.264 reliably by pre-downloading protected videos into a cached temp `.mp4`
    /// (avoiding AVPlayer multi-Range nonce replay 401 errors on Zero-Trust backends).
    static func preparePlayableItem(
        for rawVideoPath: String,
        using engineManager: EngineManager,
        configureAudio: Bool = true
    ) async throws -> AVPlayerItem {
        if configureAudio {
            configurePlaybackAudioSession()
        }

        let trimmed = rawVideoPath.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            throw VideoPlaybackError.invalidUrl("trống")
        }

        // 1. Already a local file URL
        if trimmed.hasPrefix("file://"), let localUrl = URL(string: trimmed) {
            return AVPlayerItem(asset: AVURLAsset(url: localUrl))
        }

        let resolvedUrlString = await MainActor.run {
            engineManager.resolveServerUrl(trimmed)
        }
        guard let resolvedUrl = URL(string: resolvedUrlString) else {
            throw VideoPlaybackError.invalidUrl(trimmed)
        }

        // 2. Instant hit from temporary local MP4 cache
        if let cachedLocalUrl = MediaDiskCache.shared.existingVideoFileUrl(for: resolvedUrlString) {
            return AVPlayerItem(asset: AVURLAsset(url: cachedLocalUrl))
        }

        let isBackend = await MainActor.run {
            trimmed.hasPrefix("/") || engineManager.isBackendMediaUrl(resolvedUrl)
        }

        // 3. HLS playlists stream directly via AVURLAsset with Authorization headers
        if resolvedUrl.pathExtension.lowercased() == "m3u8" {
            let req = await MainActor.run { engineManager.buildMediaRequestHeaders(for: trimmed) }
            if let req, !req.headers.isEmpty {
                let asset = AVURLAsset(url: req.url, options: ["AVURLAssetHTTPHeaderFieldsKey": req.headers])
                return AVPlayerItem(asset: asset)
            }
            return AVPlayerItem(asset: AVURLAsset(url: resolvedUrl))
        }

        // 4. For DoffZuck backend videos, download to temp `.mp4` with Authorization + X-Device-Id + Zero-Trust HMAC
        if isBackend {
            let localFile = try await downloadProtectedVideoToTempFile(
                rawPath: trimmed,
                cacheKey: resolvedUrlString,
                engineManager: engineManager
            )
            MediaDiskCache.shared.pruneVideosIfNeeded()
            return AVPlayerItem(asset: AVURLAsset(url: localFile))
        }

        // 5. External public video URL: attach headers if any, else play directly
        let asset = AVURLAsset(url: resolvedUrl)
        return AVPlayerItem(asset: asset)
    }

    static func formatPlaybackError(_ error: Error) -> String {
        if let vErr = error as? VideoPlaybackError, let desc = vErr.errorDescription {
            return desc
        }
        if let coreErr = error as? SoulLinkError {
            switch coreErr {
            case .Storage(let reason):
                return "Lỗi lưu trữ: \(reason)"
            case .Crypto(let reason):
                return "Lỗi mã hóa: \(reason)"
            case .Network(let reason):
                return "Lỗi mạng: \(reason)"
            case .Api(let code, let detail):
                return "[\(code)] \(detail)"
            case .InvalidInput(let reason):
                return reason
            }
        }
        let nsErr = error as NSError
        if let underlying = nsErr.userInfo[NSUnderlyingErrorKey] as? NSError {
            return "Không thể phát video (\(nsErr.domain) \(nsErr.code) / \(underlying.code)): \(nsErr.localizedDescription)"
        }
        return "Không thể phát video (Mã \(nsErr.code)): \(nsErr.localizedDescription)"
    }

    private static func downloadProtectedVideoToTempFile(
        rawPath: String,
        cacheKey: String,
        engineManager: EngineManager
    ) async throws -> URL {
        var didRefreshToken = false
        var didResyncClock = false
        var lastError: Error?

        for _ in 0..<2 {
            let reqSpec = await MainActor.run {
                engineManager.buildMediaRequestHeaders(for: rawPath)
            }
            guard let reqSpec else {
                throw VideoPlaybackError.invalidUrl(rawPath)
            }

            var request = URLRequest(url: reqSpec.url)
            request.httpMethod = "GET"
            request.timeoutInterval = 30
            for (k, v) in reqSpec.headers {
                request.setValue(v, forHTTPHeaderField: k)
            }

            do {
                let (tempDownloadedUrl, response) = try await downloadSession.download(for: request)
                let http = response as? HTTPURLResponse
                let statusCode = http?.statusCode ?? 200

                if !(200...299).contains(statusCode) {
                    let snippet = extractErrorSnippet(from: tempDownloadedUrl)
                    try? FileManager.default.removeItem(at: tempDownloadedUrl)

                    if statusCode == 401 {
                        let isClockErr = snippet.contains("ERR_TIMESTAMP_EXPIRED") || snippet.contains("ERR_REQUEST_EXPIRED")
                        let engine = await MainActor.run { engineManager.engine }
                        if isClockErr && !didResyncClock, let engine {
                            didResyncClock = true
                            if (try? await engine.syncServerClock()) != nil {
                                continue
                            }
                        } else if !didRefreshToken, let engine {
                            didRefreshToken = true
                            if (try? await engine.refreshSessionToken()) != nil {
                                continue
                            }
                        }
                    }
                    throw VideoPlaybackError.httpError(statusCode: statusCode, detail: snippet)
                }

                // Reject unexpected JSON/HTML error payloads returned with HTTP 200
                let contentType = (http?.value(forHTTPHeaderField: "Content-Type") ?? "").lowercased()
                if contentType.contains("application/json") || contentType.contains("text/html") {
                    let snippet = extractErrorSnippet(from: tempDownloadedUrl)
                    try? FileManager.default.removeItem(at: tempDownloadedUrl)
                    throw VideoPlaybackError.emptyOrInvalidPayload(
                        snippet.isEmpty ? "Content-Type \(contentType)" : snippet
                    )
                }

                let fileSize = (try? FileManager.default.attributesOfItem(atPath: tempDownloadedUrl.path)[.size] as? NSNumber)?.int64Value ?? 0
                guard fileSize > 256 else {
                    try? FileManager.default.removeItem(at: tempDownloadedUrl)
                    throw VideoPlaybackError.emptyOrInvalidPayload("Tệp video rỗng (\(fileSize) bytes).")
                }

                let ext = inferredVideoExtension(url: reqSpec.url, contentType: contentType)
                MediaDiskCache.shared.ensureDirectoriesExist()
                let destinationUrl = MediaDiskCache.shared.videoFileUrl(for: cacheKey, fileExtension: ext)
                if FileManager.default.fileExists(atPath: destinationUrl.path) {
                    try? FileManager.default.removeItem(at: destinationUrl)
                }
                try FileManager.default.moveItem(at: tempDownloadedUrl, to: destinationUrl)
                try? FileManager.default.setAttributes([.modificationDate: Date()], ofItemAtPath: destinationUrl.path)
                return destinationUrl
            } catch let vErr as VideoPlaybackError {
                lastError = vErr
                break
            } catch {
                lastError = error
                break
            }
        }

        throw lastError ?? VideoPlaybackError.playerFailed("Không thể tải tệp video từ máy chủ.")
    }

    private static func inferredVideoExtension(url: URL, contentType: String) -> String {
        let pathExt = url.pathExtension.lowercased()
        if pathExt == "mov" || pathExt == "m4v" || pathExt == "mp4" {
            return pathExt
        }
        if contentType.contains("quicktime") {
            return "mov"
        }
        return "mp4"
    }

    private static func extractErrorSnippet(from fileUrl: URL) -> String {
        guard let handle = try? FileHandle(forReadingFrom: fileUrl) else { return "" }
        defer { try? handle.close() }
        let data = (try? handle.read(upToCount: 512)) ?? Data()
        return String(data: data, encoding: .utf8)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }
}

// MARK: - Live AVPlayerItem Status & Error KVO Monitor

@MainActor
internal final class PlayerItemMonitor: ObservableObject {
    enum PlaybackState: Equatable {
        case idle
        case loading
        case readyToPlay
        case failed(String)
    }

    @Published var state: PlaybackState = .idle

    nonisolated(unsafe) private var statusObservation: NSKeyValueObservation?
    nonisolated(unsafe) private var failedToEndObserver: NSObjectProtocol?

    func observe(item: AVPlayerItem) {
        stopObserving()
        state = .loading

        statusObservation = item.observe(\.status, options: [.initial, .new]) { [weak self] observedItem, _ in
            Task { @MainActor [weak self] in
                guard let self else { return }
                switch observedItem.status {
                case .readyToPlay:
                    self.state = .readyToPlay
                case .failed:
                    self.state = .failed(Self.describeFailure(for: observedItem))
                case .unknown:
                    self.state = .loading
                @unknown default:
                    break
                }
            }
        }

        failedToEndObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemFailedToPlayToEndTime,
            object: item,
            queue: .main
        ) { [weak self] notif in
            let err = notif.userInfo?[AVPlayerItemFailedToPlayToEndTimeErrorKey] as? Error
            Task { @MainActor [weak self] in
                guard let self else { return }
                if let err {
                    self.state = .failed(ProtectedVideoLoader.formatPlaybackError(err))
                } else {
                    self.state = .failed(Self.describeFailure(for: item))
                }
            }
        }
    }

    func stopObserving() {
        statusObservation?.invalidate()
        statusObservation = nil
        if let observer = failedToEndObserver {
            NotificationCenter.default.removeObserver(observer)
            failedToEndObserver = nil
        }
        state = .idle
    }

    deinit {
        statusObservation?.invalidate()
        if let observer = failedToEndObserver {
            NotificationCenter.default.removeObserver(observer)
        }
    }

    private static func describeFailure(for item: AVPlayerItem) -> String {
        if let logEvent = item.errorLog()?.events.last {
            let code = logEvent.errorStatusCode
            let comment = logEvent.errorComment?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if let err = item.error {
                let extra = comment.isEmpty ? err.localizedDescription : comment
                return "Lỗi phát video (Mã \(code)): \(extra)"
            }
            return comment.isEmpty ? "Lỗi luồng phát video (Mã \(code))." : "Lỗi luồng phát video (Mã \(code)): \(comment)"
        }
        if let err = item.error {
            return ProtectedVideoLoader.formatPlaybackError(err)
        }
        return "Trình phát video gặp sự cố không xác định."
    }
}

// MARK: - Fullscreen Protected AVKit Video Player Sheet

struct FullScreenVideoPlayerSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let videoPath: String
    var title: String = "Video"

    @StateObject private var itemMonitor = PlayerItemMonitor()
    @State private var player: AVPlayer?
    @State private var isMuted: Bool = false
    @State private var playbackRate: Float = 1.0
    @State private var seekIndicatorText: String?
    @State private var isPreparing: Bool = true
    @State private var loadError: String?
    @State private var loadTask: Task<Void, Never>?

    private var activeError: String? {
        if let loadError, !loadError.isEmpty { return loadError }
        if case .failed(let detail) = itemMonitor.state { return detail }
        return nil
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            if let player, activeError == nil {
                VideoPlayer(player: player)
                    .ignoresSafeArea()
                    .overlay(
                        HStack(spacing: 0) {
                            Color.clear
                                .contentShape(Rectangle())
                                .onTapGesture(count: 2) {
                                    seekBy(seconds: -10)
                                }
                            Color.clear
                                .contentShape(Rectangle())
                                .onTapGesture(count: 2) {
                                    seekBy(seconds: 10)
                                }
                        }
                        .padding(.vertical, 72)
                    )
            } else if let errMessage = activeError {
                VStack(spacing: 14) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: 38))
                        .foregroundColor(AppPalette.warning)
                    Text(errMessage)
                        .font(.subheadline)
                        .foregroundColor(.white)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                    Button("Thử lại") {
                        HapticFeedback.light()
                        setupAndPlay()
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(.white)
                    .padding(.horizontal, 20)
                    .padding(.vertical, 10)
                    .background(AppPalette.primary)
                    .clipShape(Capsule())
                }
            } else if isPreparing {
                VStack(spacing: 10) {
                    MeyinLoadingView()
                        .progressViewStyle(CircularProgressViewStyle(tint: .white))
                        .scaleEffect(1.1)
                    Text("Đang tải video...")
                        .font(.caption.weight(.medium))
                        .foregroundColor(.white.opacity(0.85))
                }
            }

            VStack {
                HStack {
                    Button {
                        HapticFeedback.light()
                        dismiss()
                    } label: {
                        Image(systemName: "xmark")
                            .font(.subheadline.bold())
                            .foregroundColor(.white)
                            .frame(width: 38, height: 38)
                            .aspectRatio(1, contentMode: .fit)
                            .background(Color.black.opacity(0.72))
                            .clipShape(Circle())
                    }
                    .fixedSize()
                    .accessibilityLabel("Đóng trình phát video")

                    Spacer()

                    Text(title)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(.white)
                        .lineLimit(1)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(Color.black.opacity(0.65))
                        .clipShape(Capsule())

                    Spacer()

                    Button {
                        HapticFeedback.light()
                        if playbackRate == 1.0 { playbackRate = 1.5 }
                        else if playbackRate == 1.5 { playbackRate = 2.0 }
                        else { playbackRate = 1.0 }
                        if player?.timeControlStatus == .playing {
                            player?.rate = playbackRate
                        }
                    } label: {
                        Text(playbackRate == 1.0 ? "1x" : (playbackRate == 1.5 ? "1.5x" : "2x"))
                            .font(.caption.bold())
                            .foregroundColor(.white)
                            .frame(width: 38, height: 38)
                            .background(Color.black.opacity(0.72))
                            .clipShape(Circle())
                    }
                    .fixedSize()

                    Button {
                        HapticFeedback.light()
                        isMuted.toggle()
                        player?.isMuted = isMuted
                        if !isMuted && player?.timeControlStatus != .paused {
                            AudioPlaybackCoordinator.shared.claimVideoFocus(id: "fullscreen-\(videoPath)", hasSound: true)
                        }
                    } label: {
                        Image(systemName: isMuted ? "speaker.slash.fill" : "speaker.wave.2.fill")
                            .font(.subheadline.bold())
                            .foregroundColor(.white)
                            .frame(width: 38, height: 38)
                            .aspectRatio(1, contentMode: .fit)
                            .background(Color.black.opacity(0.72))
                            .clipShape(Circle())
                    }
                    .fixedSize()
                    .accessibilityLabel(isMuted ? "Bật âm thanh" : "Tắt âm thanh")
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)

                Spacer()

                if let seekIndicatorText {
                    Text(seekIndicatorText)
                        .font(.subheadline.bold())
                        .foregroundColor(.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .background(Color.black.opacity(0.75))
                        .clipShape(Capsule())
                    Spacer()
                }
            }
        }
        .onAppear {
            setupAndPlay()
        }
        .onReceive(AudioPlaybackCoordinator.shared.yieldVideoPublisher) { exceptId in
            if exceptId != "fullscreen-\(videoPath)" {
                player?.pause()
            }
        }
        .onDisappear {
            teardown()
        }
    }

    private func setupAndPlay() {
        teardown()
        loadError = nil
        isPreparing = true
        if !isMuted {
            AudioPlaybackCoordinator.shared.claimVideoFocus(id: "fullscreen-\(videoPath)", hasSound: true)
        }

        loadTask = Task {
            do {
                let item = try await ProtectedVideoLoader.preparePlayableItem(
                    for: videoPath,
                    using: engineManager,
                    configureAudio: !isMuted
                )
                guard !Task.isCancelled else { return }

                let avPlayer = AVPlayer(playerItem: item)
                avPlayer.isMuted = isMuted
                itemMonitor.observe(item: item)
                self.player = avPlayer
                self.isPreparing = false
                if !isMuted {
                    AudioPlaybackCoordinator.shared.claimVideoFocus(id: "fullscreen-\(videoPath)", hasSound: true)
                }
                avPlayer.play()
            } catch is CancellationError {
                self.isPreparing = false
            } catch {
                self.isPreparing = false
                self.loadError = ProtectedVideoLoader.formatPlaybackError(error)
            }
        }
    }

    private func teardown() {
        loadTask?.cancel()
        loadTask = nil
        itemMonitor.stopObserving()
        player?.pause()
        player?.replaceCurrentItem(with: nil)
        player = nil
        isPreparing = false
    }

    private func seekBy(seconds delta: Double) {
        guard let player else { return }
        let current = CMTimeGetSeconds(player.currentTime())
        let target = max(0, (current.isFinite ? current : 0) + delta)
        let cm = CMTime(seconds: target, preferredTimescale: 600)
        player.seek(to: cm, toleranceBefore: .zero, toleranceAfter: .zero)
        HapticFeedback.light()
        let label = delta < 0 ? "« -10 giây" : "+10 giây »"
        seekIndicatorText = label
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 1_000_000_000)
            if seekIndicatorText == label {
                seekIndicatorText = nil
            }
        }
    }
}
