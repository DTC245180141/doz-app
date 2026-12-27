import AVFoundation
import Combine
import Foundation
import MediaPlayer
import UIKit

struct DozMusicTrack: Identifiable, Codable, Equatable {
    let id: String
    let title: String
    let artist: String
    let genre: String
    let durationMs: Int64
    let streamPath: String
    let artworkUrl: String?
    let localFilePath: String?
    let isLocalTrim: Bool
    let formatLabel: String
    let sizeBytes: Int64

    init(
        id: String,
        title: String,
        artist: String,
        genre: String,
        durationMs: Int64,
        streamPath: String,
        artworkUrl: String?,
        localFilePath: String?,
        isLocalTrim: Bool,
        formatLabel: String = "",
        sizeBytes: Int64 = 0
    ) {
        self.id = id
        self.title = title
        self.artist = artist
        self.genre = genre
        self.durationMs = durationMs
        self.streamPath = streamPath
        self.artworkUrl = artworkUrl
        self.localFilePath = localFilePath
        self.isLocalTrim = isLocalTrim
        self.formatLabel = formatLabel
        self.sizeBytes = sizeBytes
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        title = try c.decode(String.self, forKey: .title)
        artist = try c.decode(String.self, forKey: .artist)
        genre = try c.decode(String.self, forKey: .genre)
        durationMs = try c.decode(Int64.self, forKey: .durationMs)
        streamPath = try c.decode(String.self, forKey: .streamPath)
        artworkUrl = try c.decodeIfPresent(String.self, forKey: .artworkUrl)
        localFilePath = try c.decodeIfPresent(String.self, forKey: .localFilePath)
        isLocalTrim = try c.decode(Bool.self, forKey: .isLocalTrim)
        formatLabel = try c.decodeIfPresent(String.self, forKey: .formatLabel) ?? ""
        sizeBytes = try c.decodeIfPresent(Int64.self, forKey: .sizeBytes) ?? 0
    }

    var durationFormatted: String {
        Self.formatDuration(ms: durationMs)
    }

    var inferredFormatLabel: String {
        let clean = formatLabel.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if !clean.isEmpty { return clean }
        if let localPath = localFilePath, !localPath.isEmpty {
            let ext = URL(fileURLWithPath: localPath).pathExtension.uppercased()
            if !ext.isEmpty { return ext }
        }
        let lowerPath = streamPath.lowercased()
        if lowerPath.contains(".m4a") || lowerPath.contains(".aac") { return "M4A" }
        if lowerPath.contains(".flac") { return "FLAC" }
        if lowerPath.contains(".wav") { return "WAV" }
        if lowerPath.contains(".ogg") { return "OGG" }
        return isLocalTrim ? "M4A" : "MP3"
    }

    var formattedSizeLabel: String {
        let effectiveBytes: Int64
        if sizeBytes > 0 {
            effectiveBytes = sizeBytes
        } else if let localPath = localFilePath,
                  let attrs = try? FileManager.default.attributesOfItem(atPath: localPath),
                  let fileSize = attrs[.size] as? NSNumber {
            effectiveBytes = fileSize.int64Value
        } else {
            effectiveBytes = 0
        }
        guard effectiveBytes > 0 else { return "" }
        if effectiveBytes < 1024 * 1024 {
            return String(format: "%d KB", max(1, effectiveBytes / 1024))
        }
        return String(format: "%.1f MB", Double(effectiveBytes) / (1024.0 * 1024.0))
    }

    var metadataLine: String {
        let parts = [
            artist.isEmpty ? "Meyin" : artist,
            inferredFormatLabel,
            durationFormatted,
            formattedSizeLabel,
        ].filter { !$0.isEmpty }
        return parts.joined(separator: " • ")
    }

    static func formatDuration(ms: Int64) -> String {
        let totalSecs = max(0, Int(ms / 1000))
        return String(format: "%d:%02d", totalSecs / 60, totalSecs % 60)
    }
}

enum MeyinAudioQualityOption: String, CaseIterable, Identifiable {
    case high320 = "high_320"
    case balanced192 = "balanced_192"
    case saver128 = "saver_128"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .high320: return "Chất lượng cao (320kbps)"
        case .balanced192: return "Cân bằng (192kbps)"
        case .saver128: return "Tiết kiệm dữ liệu (128kbps)"
        }
    }

    var description: String {
        switch self {
        case .high320: return "Âm thanh sắc nét nhất, tối đa 320kbps"
        case .balanced192: return "Âm thanh ổn định trên 4G/5G"
        case .saver128: return "Giảm dung lượng khi mạng yếu"
        }
    }

    static let defaultsKey = "meyin_audio_quality_pref_v1"

    static func current() -> MeyinAudioQualityOption {
        let raw = UserDefaults.standard.string(forKey: defaultsKey) ?? ""
        return MeyinAudioQualityOption(rawValue: raw) ?? .high320
    }

    static func save(_ option: MeyinAudioQualityOption) {
        UserDefaults.standard.set(option.rawValue, forKey: defaultsKey)
    }
}

struct PersonalMusicAlbum: Identifiable, Codable, Equatable {
    let id: String
    var name: String
    var coverUrl: String?
    var trackIds: [String]
    let createdAtMs: Int64
}

enum DozRepeatMode: Int, CaseIterable {
    case off = 0
    case all = 1
    case one = 2

    var next: DozRepeatMode {
        switch self {
        case .off: return .all
        case .all: return .one
        case .one: return .off
        }
    }

    var systemImage: String {
        switch self {
        case .off: return "repeat"
        case .all: return "repeat"
        case .one: return "repeat.1"
        }
    }
}

/// Quản lý thư viện nhạc cắt cục bộ (Meyin Studio) lưu trong `Documents/MeyinMusicStudio`.
enum LocalMusicLibraryStore {
    private static let indexFileName = "local_tracks_index.json"
    private static let coverOverridesFileName = "track_cover_overrides.json"
    private static let favoritesFileName = "favorite_track_ids.json"
    private static let albumsFileName = "personal_albums.json"

    static func downloadsDirectory() -> URL {
        let dir = studioDirectory().appendingPathComponent("Downloads", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    static func downloadedFileUrl(for track: DozMusicTrack) -> URL {
        let safeId = track.id
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "\\", with: "_")
        let ext = track.inferredFormatLabel.lowercased()
        let finalExt = ext.isEmpty ? "mp3" : ext
        return downloadsDirectory().appendingPathComponent("\(safeId).\(finalExt)")
    }

    static func findDownloadedTrackIds(among tracks: [DozMusicTrack]) -> Set<String> {
        let fm = FileManager.default
        var ids = Set<String>()
        for track in tracks {
            if track.isLocalTrim, let path = track.localFilePath, fm.fileExists(atPath: path) {
                ids.insert(track.id)
                continue
            }
            let dest = downloadedFileUrl(for: track)
            if fm.fileExists(atPath: dest.path) {
                ids.insert(track.id)
            }
        }
        return ids
    }

    static func loadFavoriteTrackIds() -> Set<String> {
        let url = studioDirectory().appendingPathComponent(favoritesFileName)
        guard let data = try? Data(contentsOf: url),
              let arr = try? JSONDecoder().decode([String].self, from: data) else {
            return []
        }
        return Set(arr)
    }

    static func saveFavoriteTrackIds(_ ids: Set<String>) {
        let url = studioDirectory().appendingPathComponent(favoritesFileName)
        if let data = try? JSONEncoder().encode(Array(ids).sorted()) {
            try? data.write(to: url, options: [.atomic])
        }
    }

    static func loadPersonalAlbums() -> [PersonalMusicAlbum] {
        let url = studioDirectory().appendingPathComponent(albumsFileName)
        guard let data = try? Data(contentsOf: url),
              let decoded = try? JSONDecoder().decode([PersonalMusicAlbum].self, from: data) else {
            return []
        }
        return decoded
    }

    static func savePersonalAlbums(_ albums: [PersonalMusicAlbum]) {
        let url = studioDirectory().appendingPathComponent(albumsFileName)
        if let data = try? JSONEncoder().encode(albums) {
            try? data.write(to: url, options: [.atomic])
        }
    }

    static func studioDirectory() -> URL {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        let dir = docs.appendingPathComponent("MeyinMusicStudio", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    static func coversDirectory() -> URL {
        let dir = studioDirectory().appendingPathComponent("Covers", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    static func loadTrackCoverOverrides() -> [String: String] {
        let url = studioDirectory().appendingPathComponent(coverOverridesFileName)
        guard let data = try? Data(contentsOf: url),
              let decoded = try? JSONDecoder().decode([String: String].self, from: data) else {
            return [:]
        }
        var valid: [String: String] = [:]
        for (trackId, value) in decoded {
            if value.hasPrefix("file://"), let fileUrl = URL(string: value),
               FileManager.default.fileExists(atPath: fileUrl.path) {
                valid[trackId] = value
            } else if value.hasPrefix("/") {
                if FileManager.default.fileExists(atPath: value) ||
                    value.hasPrefix("/uploads/") ||
                    value.hasPrefix("/media/") ||
                    value.hasPrefix("/api/") {
                    valid[trackId] = value
                }
            } else if value.hasPrefix("http://") || value.hasPrefix("https://") {
                valid[trackId] = value
            }
        }
        return valid
    }

    @discardableResult
    static func saveTrackCoverOverride(trackId: String, imageData: Data) -> String? {
        let safeId = trackId
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "\\", with: "_")
        guard !safeId.isEmpty else { return nil }
        let fileUrl = coversDirectory().appendingPathComponent("\(safeId).jpg")
        do {
            try imageData.write(to: fileUrl, options: [.atomic])
            let uriString = fileUrl.absoluteString
            var overrides = loadTrackCoverOverrides()
            overrides[trackId] = uriString
            persistCoverOverrides(overrides)
            return uriString
        } catch {
            return nil
        }
    }

    static func setTrackCoverOverrideUrl(trackId: String, artworkUrl: String) {
        let clean = artworkUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        var overrides = loadTrackCoverOverrides()
        overrides[trackId] = clean
        persistCoverOverrides(overrides)
    }

    private static func persistCoverOverrides(_ overrides: [String: String]) {
        let url = studioDirectory().appendingPathComponent(coverOverridesFileName)
        if let data = try? JSONEncoder().encode(overrides) {
            try? data.write(to: url, options: [.atomic])
        }
    }

    static func loadLocalTracks() -> [DozMusicTrack] {
        let idxUrl = studioDirectory().appendingPathComponent(indexFileName)
        guard let data = try? Data(contentsOf: idxUrl),
              let decoded = try? JSONDecoder().decode([DozMusicTrack].self, from: data) else {
            return []
        }
        return decoded.filter { track in
            guard let path = track.localFilePath else { return false }
            return FileManager.default.fileExists(atPath: path)
        }
    }

    static func addLocalTrack(_ track: DozMusicTrack) {
        var existing = loadLocalTracks().filter { $0.id != track.id }
        existing.insert(track, at: 0)
        persist(existing)
    }

    static func deleteLocalTrack(id: String) {
        var existing = loadLocalTracks()
        if let target = existing.first(where: { $0.id == id }),
           let path = target.localFilePath {
            try? FileManager.default.removeItem(atPath: path)
        }
        existing.removeAll { $0.id == id }
        persist(existing)
    }

    private static func persist(_ tracks: [DozMusicTrack]) {
        let idxUrl = studioDirectory().appendingPathComponent(indexFileName)
        if let data = try? JSONEncoder().encode(tracks) {
            try? data.write(to: idxUrl, options: [.atomic])
        }
    }
}

/// Trình phát nhạc nền toàn app (`AVPlayer` + `MPNowPlayingInfoCenter` + `MPRemoteCommandCenter`),
/// tương đương `DozMediaPlaybackController` trên Android.
@MainActor
final class DozMediaPlayerManager: ObservableObject {
    static let shared = DozMediaPlayerManager()

    @Published private(set) var queue: [DozMusicTrack] = []
    @Published private(set) var currentIndex: Int = -1
    @Published private(set) var isPlaying: Bool = false
    @Published private(set) var isBuffering: Bool = false
    @Published private(set) var currentPositionMs: Int64 = 0
    @Published private(set) var durationMs: Int64 = 0
    @Published private(set) var currentArtworkImage: UIImage?
    @Published var isShuffleEnabled: Bool = false
    @Published var repeatMode: DozRepeatMode = .off
    @Published private(set) var sleepTimerEndOfTrack: Bool = false
    @Published private(set) var sleepTimerRemainingSeconds: Int = 0
    @Published var selectedQuality: MeyinAudioQualityOption = MeyinAudioQualityOption.current()

    var isSleepTimerActive: Bool {
        sleepTimerEndOfTrack || sleepTimerRemainingSeconds > 0
    }

    var sleepTimerFormattedLabel: String? {
        if sleepTimerEndOfTrack { return "Hết bài" }
        guard sleepTimerRemainingSeconds > 0 else { return nil }
        let mins = sleepTimerRemainingSeconds / 60
        let secs = sleepTimerRemainingSeconds % 60
        return String(format: "%d:%02d", mins, secs)
    }

    var currentTrack: DozMusicTrack? {
        guard currentIndex >= 0 && currentIndex < queue.count else { return nil }
        return queue[currentIndex]
    }

    var isActive: Bool {
        currentTrack != nil
    }

    private var player: AVPlayer?
    private var timeObserver: Any?
    private var endObserver: NSObjectProtocol?
    private var statusObserver: NSKeyValueObservation?
    private var timeControlObserver: NSKeyValueObservation?
    private var artworkLoadTask: Task<Void, Never>?
    private var sleepTimerTask: Task<Void, Never>?
    private var artworkCache: [String: UIImage] = [:]
    private var remoteConfigured = false

    func setAudioQuality(_ option: MeyinAudioQualityOption) {
        selectedQuality = option
        MeyinAudioQualityOption.save(option)
    }

    func setSleepTimerMinutes(_ minutes: Int) {
        cancelSleepTimer()
        let secs = max(1, minutes) * 60
        sleepTimerRemainingSeconds = secs
        sleepTimerTask = Task { @MainActor [weak self] in
            guard let self else { return }
            while self.sleepTimerRemainingSeconds > 0 && !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                if Task.isCancelled { break }
                self.sleepTimerRemainingSeconds = max(0, self.sleepTimerRemainingSeconds - 1)
            }
            if !Task.isCancelled && self.sleepTimerRemainingSeconds == 0 {
                self.pauseIfPlaying()
            }
        }
    }

    func setSleepTimerEndOfTrack() {
        cancelSleepTimer()
        sleepTimerEndOfTrack = true
    }

    func cancelSleepTimer() {
        sleepTimerTask?.cancel()
        sleepTimerTask = nil
        sleepTimerEndOfTrack = false
        sleepTimerRemainingSeconds = 0
    }

    private init() {
        configureRemoteCommandsIfNeeded()
    }

    func playQueue(_ tracks: [DozMusicTrack], startAt index: Int) {
        guard !tracks.isEmpty, tracks.indices.contains(index) else { return }
        self.queue = tracks
        playTrack(at: index)
    }

    func togglePlayPause() {
        guard let player else { return }
        if isPlaying {
            player.pause()
            isPlaying = false
        } else {
            activateAudioSession()
            player.play()
            isPlaying = true
        }
        updateNowPlayingInfo()
    }

    func pauseIfPlaying() {
        guard isPlaying, let player else { return }
        player.pause()
        isPlaying = false
        updateNowPlayingInfo()
    }

    func updateTrackArtwork(trackId: String, artworkUrl: String?, image: UIImage? = nil) {
        for idx in queue.indices where queue[idx].id == trackId {
            let old = queue[idx]
            queue[idx] = DozMusicTrack(
                id: old.id,
                title: old.title,
                artist: old.artist,
                genre: old.genre,
                durationMs: old.durationMs,
                streamPath: old.streamPath,
                artworkUrl: artworkUrl,
                localFilePath: old.localFilePath,
                isLocalTrim: old.isLocalTrim,
                formatLabel: old.formatLabel,
                sizeBytes: old.sizeBytes
            )
        }
        if let image {
            let key = "\(trackId)|\(artworkUrl ?? "")"
            artworkCache[key] = image
            if currentTrack?.id == trackId {
                currentArtworkImage = image
                updateNowPlayingInfo()
            }
        } else if currentTrack?.id == trackId {
            loadArtworkForCurrentTrackIfNeeded()
        }
    }

    func stopAndDismiss() {
        artworkLoadTask?.cancel()
        artworkLoadTask = nil
        cleanupPlayer()
        queue = []
        currentIndex = -1
        isPlaying = false
        isBuffering = false
        currentPositionMs = 0
        durationMs = 0
        currentArtworkImage = nil
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    }

    func seek(toMs ms: Int64) {
        guard let player else { return }
        let clamped = max(0, ms)
        let targetTime = CMTime(value: clamped, timescale: 1000)
        player.seek(to: targetTime, toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.currentPositionMs = clamped
                self?.updateNowPlayingInfo()
            }
        }
    }

    func nextTrack() {
        guard !queue.isEmpty else { return }
        if isShuffleEnabled && queue.count > 1 {
            var next = Int.random(in: 0..<queue.count)
            if next == currentIndex {
                next = (currentIndex + 1) % queue.count
            }
            playTrack(at: next)
            return
        }
        if currentIndex + 1 < queue.count {
            playTrack(at: currentIndex + 1)
        } else if repeatMode == .all {
            playTrack(at: 0)
        } else {
            pauseIfPlaying()
            seek(toMs: 0)
        }
    }

    func previousTrack() {
        guard !queue.isEmpty else { return }
        if currentPositionMs > 3000 {
            seek(toMs: 0)
            return
        }
        if currentIndex > 0 {
            playTrack(at: currentIndex - 1)
        } else if repeatMode == .all {
            playTrack(at: queue.count - 1)
        } else {
            seek(toMs: 0)
        }
    }

    private func playTrack(at index: Int) {
        guard queue.indices.contains(index) else { return }
        let track = queue[index]
        cleanupPlayer()

        currentIndex = index
        currentPositionMs = 0
        durationMs = max(0, track.durationMs)
        isBuffering = true
        isPlaying = false

        activateAudioSession()

        let playerItem: AVPlayerItem?
        if let localPath = track.localFilePath, FileManager.default.fileExists(atPath: localPath) {
            playerItem = AVPlayerItem(url: URL(fileURLWithPath: localPath))
        } else {
            playerItem = EngineManager.shared.makeProtectedPlayerItem(for: track.streamPath)
        }

        guard let item = playerItem else {
            isBuffering = false
            return
        }

        let avPlayer = AVPlayer(playerItem: item)
        avPlayer.automaticallyWaitsToMinimizeStalling = true
        self.player = avPlayer

        statusObserver = item.observe(\.status, options: [.new]) { [weak self] obsItem, _ in
            Task { @MainActor [weak self] in
                guard let self else { return }
                if obsItem.status == .readyToPlay {
                    self.isBuffering = false
                    let durSecs = CMTimeGetSeconds(obsItem.duration)
                    if durSecs.isFinite && durSecs > 0 {
                        self.durationMs = Int64(durSecs * 1000.0)
                    }
                    self.updateNowPlayingInfo()
                } else if obsItem.status == .failed {
                    self.isBuffering = false
                    self.isPlaying = false
                }
            }
        }

        timeControlObserver = avPlayer.observe(\.timeControlStatus, options: [.new]) { [weak self] pl, _ in
            Task { @MainActor [weak self] in
                guard let self else { return }
                switch pl.timeControlStatus {
                case .playing:
                    self.isPlaying = true
                    self.isBuffering = false
                case .waitingToPlayAtSpecifiedRate:
                    self.isBuffering = true
                case .paused:
                    self.isPlaying = false
                    self.isBuffering = false
                @unknown default:
                    break
                }
                self.updateNowPlayingInfo()
            }
        }

        let interval = CMTime(seconds: 0.4, preferredTimescale: CMTimeScale(NSEC_PER_SEC))
        timeObserver = avPlayer.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak self] time in
            Task { @MainActor [weak self] in
                guard let self else { return }
                let secs = CMTimeGetSeconds(time)
                if secs.isFinite && secs >= 0 {
                    self.currentPositionMs = Int64(secs * 1000.0)
                }
            }
        }

        endObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: item,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self else { return }
                if self.sleepTimerEndOfTrack {
                    self.sleepTimerEndOfTrack = false
                    self.pauseIfPlaying()
                    return
                }
                if self.repeatMode == .one {
                    self.seek(toMs: 0)
                    self.player?.play()
                } else {
                    self.nextTrack()
                }
            }
        }

        avPlayer.play()
        loadArtworkForCurrentTrackIfNeeded()
        updateNowPlayingInfo()
    }

    private func cleanupPlayer() {
        if let timeObserver, let player {
            player.removeTimeObserver(timeObserver)
            self.timeObserver = nil
        }
        if let endObserver {
            NotificationCenter.default.removeObserver(endObserver)
            self.endObserver = nil
        }
        statusObserver?.invalidate()
        statusObserver = nil
        timeControlObserver?.invalidate()
        timeControlObserver = nil
        player?.pause()
        player = nil
    }

    private func activateAudioSession() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .default, options: [])
        try? session.setActive(true)
    }

    private func configureRemoteCommandsIfNeeded() {
        guard !remoteConfigured else { return }
        remoteConfigured = true
        let center = MPRemoteCommandCenter.shared()
        center.playCommand.addTarget { [weak self] _ in
            Task { @MainActor in
                if self?.isPlaying == false { self?.togglePlayPause() }
            }
            return .success
        }
        center.pauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in
                if self?.isPlaying == true { self?.togglePlayPause() }
            }
            return .success
        }
        center.nextTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.nextTrack() }
            return .success
        }
        center.previousTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.previousTrack() }
            return .success
        }
    }

    private func loadArtworkForCurrentTrackIfNeeded() {
        artworkLoadTask?.cancel()
        artworkLoadTask = nil

        guard let track = currentTrack else {
            currentArtworkImage = nil
            return
        }
        let overrides = LocalMusicLibraryStore.loadTrackCoverOverrides()
        let rawUrl = (track.artworkUrl?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
            ? track.artworkUrl!.trimmingCharacters(in: .whitespacesAndNewlines)
            : (overrides[track.id]?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")
        guard !rawUrl.isEmpty else {
            currentArtworkImage = nil
            return
        }

        let cacheKey = "\(track.id)|\(rawUrl)"
        if let cached = artworkCache[cacheKey] {
            currentArtworkImage = cached
            updateNowPlayingInfo()
            return
        }

        currentArtworkImage = nil
        let targetTrackId = track.id
        artworkLoadTask = Task { [weak self] in
            let loaded = await Self.fetchArtworkImage(from: rawUrl)
            guard !Task.isCancelled else { return }
            await MainActor.run { [weak self] in
                guard let self, let loaded else { return }
                self.artworkCache[cacheKey] = loaded
                if self.currentTrack?.id == targetTrackId {
                    self.currentArtworkImage = loaded
                    self.updateNowPlayingInfo()
                }
            }
        }
    }

    private static func fetchArtworkImage(from rawUrl: String) async -> UIImage? {
        let clean = rawUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return nil }

        if clean.hasPrefix("file://"), let fileUrl = URL(string: clean) {
            return await Task.detached(priority: .utility) {
                guard let data = try? Data(contentsOf: fileUrl) else { return nil }
                return UIImage(data: data)
            }.value
        }

        if clean.hasPrefix("/") {
            if clean.hasPrefix("/uploads/") || clean.hasPrefix("/media/") || clean.hasPrefix("/api/") {
                guard let engine = EngineManager.shared.engine,
                      let bytes = try? await engine.fetchProtectedMediaBytes(pathOrUrl: clean) else {
                    return nil
                }
                return UIImage(data: bytes)
            }
            return await Task.detached(priority: .utility) {
                guard let data = try? Data(contentsOf: URL(fileURLWithPath: clean)) else { return nil }
                return UIImage(data: data)
            }.value
        }

        if clean.lowercased().hasPrefix("http://") || clean.lowercased().hasPrefix("https://") {
            if clean.contains("/uploads/") || clean.contains("/media/") || clean.contains("/api/") {
                if let engine = EngineManager.shared.engine,
                   let bytes = try? await engine.fetchProtectedMediaBytes(pathOrUrl: clean),
                   let img = UIImage(data: bytes) {
                    return img
                }
            }
            guard let url = URL(string: clean) else { return nil }
            guard let (data, resp) = try? await URLSession.shared.data(from: url),
                  let http = resp as? HTTPURLResponse,
                  (200...299).contains(http.statusCode) else {
                return nil
            }
            return UIImage(data: data)
        }

        return nil
    }

    private func updateNowPlayingInfo() {
        guard let track = currentTrack else { return }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: track.title,
            MPMediaItemPropertyArtist: track.artist,
            MPMediaItemPropertyPlaybackDuration: Double(durationMs) / 1000.0,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: Double(currentPositionMs) / 1000.0,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? 1.0 : 0.0,
        ]
        if let artworkImg = currentArtworkImage ?? UIImage(named: "AppIcon") {
            let artwork = MPMediaItemArtwork(boundsSize: artworkImg.size) { _ in artworkImg }
            info[MPMediaItemPropertyArtwork] = artwork
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
}

// MARK: - Equalizer (EQ) Presets & Persistent Manager (AVAudioEngine + AVAudioUnitEQ)

enum DozEqPreset: String, CaseIterable, Identifiable, Codable {
    case flat
    case bassBoost
    case pop
    case rock
    case jazz
    case vocal
    case edm
    case acoustic

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .flat: return "Bình thường"
        case .bassBoost: return "Bass Boost"
        case .pop: return "Pop"
        case .rock: return "Rock"
        case .jazz: return "Jazz"
        case .vocal: return "Vocal"
        case .edm: return "EDM"
        case .acoustic: return "Acoustic"
        }
    }

    /// 5-band gains (60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz) in dB (-12...12)
    var gains: [Float] {
        switch self {
        case .flat:      return [0, 0, 0, 0, 0]
        case .bassBoost: return [7, 4, 0, -1, 1]
        case .pop:       return [-1, 2, 4, 2, -1]
        case .rock:      return [5, 2, -1, 3, 5]
        case .jazz:      return [4, 2, -2, 2, 4]
        case .vocal:     return [-2, 0, 4, 4, 1]
        case .edm:       return [6, 3, 0, 2, 6]
        case .acoustic:  return [3, 2, 1, 3, 2]
        }
    }
}

@MainActor
final class DozAudioEqualizerManager: ObservableObject {
    static let shared = DozAudioEqualizerManager()

    static let bandFrequencies: [Float] = [60, 230, 910, 3600, 14000]
    static let bandLabels: [String] = ["60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz"]
    static let minGainDb: Float = -12.0
    static let maxGainDb: Float = 12.0

    private let enabledKey = "meyin_eq_enabled_v1"
    private let presetKey = "meyin_eq_preset_v1"
    private let gainsKey = "meyin_eq_gains_v1"

    let audioEngine = AVAudioEngine()
    let eqNode = AVAudioUnitEQ(numberOfBands: 5)

    @Published var isEnabled: Bool {
        didSet {
            UserDefaults.standard.set(isEnabled, forKey: enabledKey)
            syncNodeParameters()
        }
    }

    @Published var selectedPreset: DozEqPreset? {
        didSet {
            UserDefaults.standard.set(selectedPreset?.rawValue ?? "custom", forKey: presetKey)
        }
    }

    @Published var gains: [Float] {
        didSet {
            UserDefaults.standard.set(gains, forKey: gainsKey)
            syncNodeParameters()
        }
    }

    private init() {
        let defaults = UserDefaults.standard
        self.isEnabled = defaults.object(forKey: enabledKey) as? Bool ?? false
        if let rawPreset = defaults.string(forKey: presetKey),
           let parsed = DozEqPreset(rawValue: rawPreset) {
            self.selectedPreset = parsed
        } else {
            self.selectedPreset = .flat
        }
        if let savedGains = defaults.array(forKey: gainsKey) as? [Float], savedGains.count == 5 {
            self.gains = savedGains.map { max(Self.minGainDb, min(Self.maxGainDb, $0)) }
        } else if let savedDoubles = defaults.array(forKey: gainsKey) as? [Double], savedDoubles.count == 5 {
            self.gains = savedDoubles.map { Float(max(Double(Self.minGainDb), min(Double(Self.maxGainDb), $0))) }
        } else {
            self.gains = DozEqPreset.flat.gains
        }

        configureEqNode()
        syncNodeParameters()
    }

    private func configureEqNode() {
        for idx in 0..<Self.bandFrequencies.count {
            guard idx < eqNode.bands.count else { break }
            let band = eqNode.bands[idx]
            band.filterType = .parametric
            band.frequency = Self.bandFrequencies[idx]
            band.bandwidth = 1.0
            band.bypass = false
        }
        if !audioEngine.attachedNodes.contains(eqNode) {
            audioEngine.attach(eqNode)
        }
    }

    func applyPreset(_ preset: DozEqPreset) {
        selectedPreset = preset
        gains = preset.gains
        if !isEnabled {
            isEnabled = true
        }
    }

    func setGain(bandIndex: Int, value: Float) {
        guard bandIndex >= 0 && bandIndex < gains.count else { return }
        let clamped = max(Self.minGainDb, min(Self.maxGainDb, value))
        selectedPreset = nil
        var next = gains
        next[bandIndex] = clamped
        gains = next
    }

    func reset() {
        selectedPreset = .flat
        gains = DozEqPreset.flat.gains
    }

    private func syncNodeParameters() {
        eqNode.bypass = !isEnabled
        for idx in 0..<min(gains.count, eqNode.bands.count) {
            eqNode.bands[idx].gain = isEnabled ? gains[idx] : 0
        }
    }
}
