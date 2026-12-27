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
        guard sizeBytes > 0 else { return "" }
        if sizeBytes < 1024 * 1024 {
            return String(format: "%d KB", max(1, sizeBytes / 1024))
        }
        return String(format: "%.1f MB", Double(sizeBytes) / (1024.0 * 1024.0))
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

    static let maxAudioStreamCacheBytes: Int64 = 128 * 1024 * 1024 // 128 MB LRU cap
    static let targetAudioStreamCacheBytes: Int64 = 96 * 1024 * 1024 // prune down to 96 MB

    static func audioStreamCacheDirectory() -> URL {
        let caches = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        let dir = caches.appendingPathComponent("MeyinAudioStreamCache", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    static func pruneAudioStreamCacheIfNeeded() {
        let fm = FileManager.default
        let dir = audioStreamCacheDirectory()
        guard let files = try? fm.contentsOfDirectory(
            at: dir,
            includingPropertiesForKeys: [.fileSizeKey, .contentAccessDateKey, .contentModificationDateKey],
            options: [.skipsHiddenFiles]
        ) else { return }

        var entries: [(url: URL, size: Int64, lastUsed: Date)] = []
        var totalSize: Int64 = 0
        for url in files {
            let vals = try? url.resourceValues(forKeys: [.fileSizeKey, .contentAccessDateKey, .contentModificationDateKey])
            let size = Int64(vals?.fileSize ?? 0)
            let lastUsed = max(vals?.contentAccessDate ?? .distantPast, vals?.contentModificationDate ?? .distantPast)
            entries.append((url, size, lastUsed))
            totalSize += size
        }
        guard totalSize > maxAudioStreamCacheBytes else { return }
        let sorted = entries.sorted { $0.lastUsed < $1.lastUsed }
        var remaining = totalSize
        for item in sorted {
            guard remaining > targetAudioStreamCacheBytes else { break }
            try? fm.removeItem(at: item.url)
            remaining -= item.size
        }
    }

    static func cachedRemoteAudioFileUrl(for track: DozMusicTrack, extOverride: String? = nil) -> URL {
        let safeId = track.id
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "\\", with: "_")
        let rawExt = (extOverride ?? track.inferredFormatLabel).trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let finalExt = rawExt.isEmpty ? "mp3" : rawExt
        return audioStreamCacheDirectory().appendingPathComponent("\(safeId).\(finalExt)")
    }

    static func existingLocalAudioFileUrl(for track: DozMusicTrack) -> URL? {
        let fm = FileManager.default
        if let localPath = track.localFilePath,
           !localPath.isEmpty,
           let attrs = try? fm.attributesOfItem(atPath: localPath),
           ((attrs[.size] as? NSNumber)?.int64Value ?? 0) > 1024 {
            return URL(fileURLWithPath: localPath)
        }
        let downloaded = downloadedFileUrl(for: track)
        if let attrs = try? fm.attributesOfItem(atPath: downloaded.path),
           ((attrs[.size] as? NSNumber)?.int64Value ?? 0) > 1024 {
            return downloaded
        }
        for ext in [track.inferredFormatLabel.lowercased(), "mp3", "m4a", "aac", "wav", "flac", "caf", "aiff"] where !ext.isEmpty {
            let candidate = cachedRemoteAudioFileUrl(for: track, extOverride: ext)
            if let attrs = try? fm.attributesOfItem(atPath: candidate.path),
               ((attrs[.size] as? NSNumber)?.int64Value ?? 0) > 1024 {
                return candidate
            }
        }
        return nil
    }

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
        return decoded.compactMap { track -> DozMusicTrack? in
            guard let path = track.localFilePath,
                  FileManager.default.fileExists(atPath: path) else {
                return nil
            }
            if track.sizeBytes > 0 {
                return track
            }
            let fileSize = (try? FileManager.default.attributesOfItem(atPath: path)[.size] as? NSNumber)?.int64Value ?? 0
            return DozMusicTrack(
                id: track.id,
                title: track.title,
                artist: track.artist,
                genre: track.genre,
                durationMs: track.durationMs,
                streamPath: track.streamPath,
                artworkUrl: track.artworkUrl,
                localFilePath: track.localFilePath,
                isLocalTrim: track.isLocalTrim,
                formatLabel: track.formatLabel,
                sizeBytes: fileSize
            )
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

/// Quản lý tập trung audio focus giữa Nhạc nền (`DozMediaPlayerManager`), Video (Clips/Feed/Story) và Preview nhạc.
enum AudioFocusOwner: Equatable {
    case none
    case backgroundMusic
    case video(id: String)
    case preview(id: String)
}

@MainActor
final class AudioPlaybackCoordinator {
    static let shared = AudioPlaybackCoordinator()

    /// Phát tín hiệu tạm dừng cho toàn bộ video trừ `exceptVideoId` (`nil` = tạm dừng tất cả video).
    let yieldVideoPublisher = PassthroughSubject<String?, Never>()

    private(set) var currentOwner: AudioFocusOwner = .none

    private init() {}

    func claimBackgroundMusicFocus() {
        currentOwner = .backgroundMusic
        yieldVideoPublisher.send(nil)
        configureAudioSession(mode: .default)
    }

    func claimVideoFocus(id: String, hasSound: Bool) {
        guard hasSound else { return }
        currentOwner = .video(id: id)
        DozMediaPlayerManager.shared.pauseIfPlaying()
        yieldVideoPublisher.send(id)
        configureAudioSession(mode: .moviePlayback)
    }

    func claimPreviewFocus(id: String) {
        currentOwner = .preview(id: id)
        DozMediaPlayerManager.shared.pauseIfPlaying()
        yieldVideoPublisher.send(nil)
        configureAudioSession(mode: .default)
    }

    func releaseFocus(owner: AudioFocusOwner, deactivateSession: Bool = true) {
        if currentOwner == owner {
            currentOwner = .none
            if deactivateSession {
                deactivateAudioSessionIfIdle()
            }
        }
    }

    func deactivateAudioSessionIfIdle() {
        guard currentOwner == .none, CallSessionManager.shared.activeCall == nil else { return }
        let session = AVAudioSession.sharedInstance()
        try? session.setActive(false, options: [.notifyOthersOnDeactivation])
    }

    func configureAudioSession(mode: AVAudioSession.Mode) {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: mode, options: [])
        try? session.setActive(true)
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
    @Published private(set) var isMiniPlayerVisible: Bool = false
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
        currentTrack != nil && isMiniPlayerVisible
    }

    private var player: AVPlayer?
    private let playerNode = AVAudioPlayerNode()
    private var audioFile: AVAudioFile?
    private var isUsingAudioEngine: Bool = false
    private var segmentStartFrame: AVAudioFramePosition = 0
    private var playbackGeneration: Int = 0
    private var wasPlayingBeforeInterruption: Bool = false
    private var loadTrackTask: Task<Void, Never>?
    private var engineProgressTimer: Timer?
    private var engineConfigObserver: NSObjectProtocol?
    private var interruptionObserver: NSObjectProtocol?
    private var routeChangeObserver: NSObjectProtocol?
    private var timeObserver: Any?
    private var endObserver: NSObjectProtocol?
    private var statusObserver: NSKeyValueObservation?
    private var timeControlObserver: NSKeyValueObservation?
    private var artworkLoadTask: Task<Void, Never>?
    private var sleepTimerTask: Task<Void, Never>?
    private let artworkCache: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.countLimit = 40
        c.totalCostLimit = 20 * 1024 * 1024
        return c
    }()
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
        configureAudioSystemObservers()
    }

    private func configureAudioSystemObservers() {
        engineConfigObserver = NotificationCenter.default.addObserver(
            forName: .AVAudioEngineConfigurationChange,
            object: DozAudioEqualizerManager.shared.audioEngine,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.handleAudioEngineConfigurationChange()
            }
        }
        interruptionObserver = NotificationCenter.default.addObserver(
            forName: AVAudioSession.interruptionNotification,
            object: AVAudioSession.sharedInstance(),
            queue: .main
        ) { [weak self] note in
            let typeRaw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
            let optRaw = note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt
            Task { @MainActor [weak self] in
                self?.handleAudioInterruption(typeRaw: typeRaw, optionsRaw: optRaw)
            }
        }
        routeChangeObserver = NotificationCenter.default.addObserver(
            forName: AVAudioSession.routeChangeNotification,
            object: AVAudioSession.sharedInstance(),
            queue: .main
        ) { [weak self] note in
            let reasonRaw = note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt
            Task { @MainActor [weak self] in
                guard reasonRaw == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue else { return }
                self?.pauseIfPlaying()
            }
        }
    }

    private func handleAudioEngineConfigurationChange() {
        guard isUsingAudioEngine, let file = audioFile else { return }
        let resumeMs = currentPositionMs
        let resumePlay = isPlaying
        do {
            try DozAudioEqualizerManager.shared.prepareConnection(playerNode: playerNode, format: file.processingFormat)
            let sampleRate = file.processingFormat.sampleRate
            let targetFrame = sampleRate > 0 ? AVAudioFramePosition((Double(resumeMs) / 1000.0) * sampleRate) : 0
            scheduleEngineSegment(fromFrame: targetFrame, autoPlay: resumePlay)
        } catch {
            isPlaying = false
        }
    }

    private func handleAudioInterruption(typeRaw: UInt?, optionsRaw: UInt?) {
        guard let typeRaw, let type = AVAudioSession.InterruptionType(rawValue: typeRaw) else { return }
        switch type {
        case .began:
            wasPlayingBeforeInterruption = isPlaying
            if isPlaying {
                pauseIfPlaying()
            }
        case .ended:
            let opts = AVAudioSession.InterruptionOptions(rawValue: optionsRaw ?? 0)
            if wasPlayingBeforeInterruption && opts.contains(.shouldResume) && isActive {
                wasPlayingBeforeInterruption = false
                if !isPlaying {
                    togglePlayPause()
                }
            } else {
                wasPlayingBeforeInterruption = false
            }
        @unknown default:
            break
        }
    }

    func playQueue(_ tracks: [DozMusicTrack], startAt index: Int) {
        guard !tracks.isEmpty, tracks.indices.contains(index) else { return }
        self.queue = tracks
        playTrack(at: index)
    }

    func togglePlayPause() {
        if isUsingAudioEngine, audioFile != nil {
            if isPlaying {
                playerNode.pause()
                isPlaying = false
                AudioPlaybackCoordinator.shared.releaseFocus(owner: .backgroundMusic, deactivateSession: true)
            } else {
                AudioPlaybackCoordinator.shared.claimBackgroundMusicFocus()
                do {
                    try DozAudioEqualizerManager.shared.ensureRunning()
                    if !playerNode.isPlaying {
                        if currentPositionMs >= max(0, durationMs - 250) && durationMs > 0 {
                            scheduleEngineSegment(fromFrame: 0, autoPlay: true)
                        } else {
                            playerNode.play()
                        }
                    }
                    isPlaying = true
                } catch {
                    isPlaying = false
                }
            }
            updateNowPlayingInfo()
            return
        }

        guard let player else { return }
        if isPlaying {
            player.pause()
            isPlaying = false
            AudioPlaybackCoordinator.shared.releaseFocus(owner: .backgroundMusic)
        } else {
            AudioPlaybackCoordinator.shared.claimBackgroundMusicFocus()
            player.play()
            isPlaying = true
        }
        updateNowPlayingInfo()
    }

    func pauseIfPlaying() {
        if isUsingAudioEngine {
            guard isPlaying || isBuffering || playerNode.isPlaying else { return }
            playerNode.pause()
            isPlaying = false
            isBuffering = false
            AudioPlaybackCoordinator.shared.releaseFocus(owner: .backgroundMusic, deactivateSession: true)
            updateNowPlayingInfo()
            return
        }
        guard let player else { return }
        let shouldPause = isPlaying || isBuffering || player.rate != 0 || player.timeControlStatus != .paused
        guard shouldPause else { return }
        player.pause()
        isPlaying = false
        isBuffering = false
        AudioPlaybackCoordinator.shared.releaseFocus(owner: .backgroundMusic)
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
            let cost = Int(image.size.width * image.size.height * image.scale * image.scale * 4)
            artworkCache.setObject(image, forKey: key as NSString, cost: max(1, cost))
            if currentTrack?.id == trackId {
                currentArtworkImage = image
                updateNowPlayingInfo()
            }
        } else if currentTrack?.id == trackId {
            loadArtworkForCurrentTrackIfNeeded()
        }
    }

    func stopAndDismiss() {
        cancelSleepTimer()
        loadTrackTask?.cancel()
        loadTrackTask = nil
        artworkLoadTask?.cancel()
        artworkLoadTask = nil
        cleanupPlayer()
        queue = []
        currentIndex = -1
        isPlaying = false
        isBuffering = false
        isMiniPlayerVisible = false
        currentPositionMs = 0
        durationMs = 0
        currentArtworkImage = nil
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        AudioPlaybackCoordinator.shared.releaseFocus(owner: .backgroundMusic, deactivateSession: true)
    }

    func seek(toMs ms: Int64) {
        let clamped = max(0, durationMs > 0 ? min(durationMs, ms) : ms)
        if isUsingAudioEngine, let file = audioFile {
            let sr = file.processingFormat.sampleRate
            let targetFrame = sr > 0 ? AVAudioFramePosition((Double(clamped) / 1000.0) * sr) : 0
            let wasPlaying = isPlaying
            scheduleEngineSegment(fromFrame: targetFrame, autoPlay: wasPlaying)
            currentPositionMs = clamped
            updateNowPlayingInfo()
            return
        }
        guard let player else { return }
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
        loadTrackTask?.cancel()
        loadTrackTask = nil
        cleanupPlayer()

        let activeGen = playbackGeneration
        currentIndex = index
        currentPositionMs = 0
        durationMs = max(0, track.durationMs)
        isMiniPlayerVisible = true
        isBuffering = true
        isPlaying = false

        AudioPlaybackCoordinator.shared.claimBackgroundMusicFocus()
        loadArtworkForCurrentTrackIfNeeded()
        updateNowPlayingInfo()

        // Primary path: play via AVAudioEngine + AVAudioUnitEQ(numberOfBands: 5) for real-time 5-band EQ.
        if let localUrl = LocalMusicLibraryStore.existingLocalAudioFileUrl(for: track) {
            if startAudioEnginePlayback(fileUrl: localUrl, generation: activeGen) {
                return
            }
            startAVPlayerFallback(for: track)
            return
        }

        // Remote track: download once into Caches/MeyinAudioStreamCache/ so AVAudioEngine processes EQ natively.
        loadTrackTask = Task { @MainActor [weak self] in
            guard let self else { return }
            defer { self.loadTrackTask = nil }
            if let cachedUrl = await Self.downloadRemoteAudioToCache(track: track),
               !Task.isCancelled,
               self.playbackGeneration == activeGen {
                if self.startAudioEnginePlayback(fileUrl: cachedUrl, generation: activeGen) {
                    return
                }
            }
            guard !Task.isCancelled, self.playbackGeneration == activeGen else { return }
            self.startAVPlayerFallback(for: track)
        }
    }

    private func startAudioEnginePlayback(fileUrl: URL, generation: Int) -> Bool {
        guard playbackGeneration == generation else { return false }
        do {
            let file = try AVAudioFile(forReading: fileUrl)
            let sampleRate = file.processingFormat.sampleRate
            guard sampleRate > 0, file.length > 0 else { return false }

            AudioPlaybackCoordinator.shared.configureAudioSession(mode: .default)
            try DozAudioEqualizerManager.shared.prepareConnection(playerNode: playerNode, format: file.processingFormat)

            self.audioFile = file
            self.isUsingAudioEngine = true
            self.durationMs = max(0, Int64((Double(file.length) / sampleRate) * 1000.0))
            self.isBuffering = false

            scheduleEngineSegment(fromFrame: 0, autoPlay: true)
            startEngineProgressTimer()
            updateNowPlayingInfo()
            return true
        } catch {
            audioFile = nil
            isUsingAudioEngine = false
            return false
        }
    }

    private func scheduleEngineSegment(fromFrame frame: AVAudioFramePosition, autoPlay: Bool) {
        guard let file = audioFile else { return }
        let sampleRate = file.processingFormat.sampleRate
        guard sampleRate > 0 else { return }

        let safeStart = max(0, min(file.length, frame))
        let remaining = AVAudioFrameCount(max(0, file.length - safeStart))

        playbackGeneration += 1
        let activeGen = playbackGeneration

        playerNode.stop()
        segmentStartFrame = safeStart
        currentPositionMs = Int64((Double(safeStart) / sampleRate) * 1000.0)

        guard remaining > 0 else {
            if autoPlay { handleTrackFinished() }
            return
        }

        try? DozAudioEqualizerManager.shared.ensureRunning()
        playerNode.scheduleSegment(
            file,
            startingFrame: safeStart,
            frameCount: remaining,
            at: nil,
            completionCallbackType: .dataPlayedBack
        ) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self,
                      self.isUsingAudioEngine,
                      self.playbackGeneration == activeGen,
                      self.isPlaying else {
                    return
                }
                self.handleTrackFinished()
            }
        }

        if autoPlay {
            playerNode.play()
            isPlaying = true
        } else {
            isPlaying = false
        }
    }

    private func startEngineProgressTimer() {
        engineProgressTimer?.invalidate()
        engineProgressTimer = Timer.scheduledTimer(withTimeInterval: 0.25, repeats: true) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self, self.isUsingAudioEngine, let file = self.audioFile, self.isPlaying else { return }
                guard let nodeTime = self.playerNode.lastRenderTime,
                      let playerTime = self.playerNode.playerTime(forNodeTime: nodeTime) else {
                    return
                }
                let sampleRate = file.processingFormat.sampleRate
                guard sampleRate > 0 else { return }
                let absFrame = max(0, min(file.length, self.segmentStartFrame + playerTime.sampleTime))
                self.currentPositionMs = Int64((Double(absFrame) / sampleRate) * 1000.0)
            }
        }
    }

    private func handleTrackFinished() {
        if sleepTimerEndOfTrack {
            sleepTimerEndOfTrack = false
            pauseIfPlaying()
            return
        }
        if repeatMode == .one {
            if isUsingAudioEngine, audioFile != nil {
                scheduleEngineSegment(fromFrame: 0, autoPlay: true)
            } else {
                seek(toMs: 0)
                player?.play()
                isPlaying = true
            }
            updateNowPlayingInfo()
        } else {
            nextTrack()
        }
    }

    private static func downloadRemoteAudioToCache(track: DozMusicTrack) async -> URL? {
        guard let req = EngineManager.shared.buildMediaRequestHeaders(for: track.streamPath) else {
            return nil
        }
        var urlRequest = URLRequest(url: req.url)
        req.headers.forEach { urlRequest.setValue($1, forHTTPHeaderField: $0) }
        guard let (data, resp) = try? await URLSession.shared.data(for: urlRequest),
              let http = resp as? HTTPURLResponse,
              (200...299).contains(http.statusCode),
              data.count > 1024 else {
            return nil
        }
        let contentType = (http.value(forHTTPHeaderField: "Content-Type") ?? "").lowercased()
        let ext: String = {
            if contentType.contains("mp4") || contentType.contains("m4a") || contentType.contains("aac") { return "m4a" }
            if contentType.contains("flac") { return "flac" }
            if contentType.contains("wav") { return "wav" }
            if contentType.contains("mpeg") || contentType.contains("mp3") { return "mp3" }
            return track.inferredFormatLabel.lowercased()
        }()
        let dest = LocalMusicLibraryStore.cachedRemoteAudioFileUrl(for: track, extOverride: ext)
        return await Task.detached(priority: .utility) {
            do {
                try data.write(to: dest, options: [.atomic])
                LocalMusicLibraryStore.pruneAudioStreamCacheIfNeeded()
                return dest
            } catch {
                return nil
            }
        }.value
    }

    private func startAVPlayerFallback(for track: DozMusicTrack) {
        isUsingAudioEngine = false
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
                self?.handleTrackFinished()
            }
        }

        avPlayer.play()
        updateNowPlayingInfo()
    }

    private func cleanupPlayer() {
        playbackGeneration += 1
        engineProgressTimer?.invalidate()
        engineProgressTimer = nil
        if isUsingAudioEngine || playerNode.isPlaying {
            playerNode.stop()
        }
        audioFile = nil
        isUsingAudioEngine = false
        segmentStartFrame = 0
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
        AudioPlaybackCoordinator.shared.configureAudioSession(mode: .default)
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
        let directUrl = track.artworkUrl?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !directUrl.isEmpty {
            let cacheKey = "\(track.id)|\(directUrl)"
            if let cached = artworkCache.object(forKey: cacheKey as NSString) {
                currentArtworkImage = cached
                updateNowPlayingInfo()
                return
            }
        }

        currentArtworkImage = nil
        let targetTrackId = track.id
        artworkLoadTask = Task { [weak self] in
            let rawUrl: String
            if !directUrl.isEmpty {
                rawUrl = directUrl
            } else {
                let overrides = await Task.detached(priority: .utility) {
                    LocalMusicLibraryStore.loadTrackCoverOverrides()
                }.value
                rawUrl = overrides[targetTrackId]?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            }
            guard !Task.isCancelled, !rawUrl.isEmpty else { return }

            let cacheKey = "\(targetTrackId)|\(rawUrl)"
            let memCached = await MainActor.run { self?.artworkCache.object(forKey: cacheKey as NSString) }
            if let memCached {
                await MainActor.run { [weak self] in
                    guard let self, self.currentTrack?.id == targetTrackId else { return }
                    self.currentArtworkImage = memCached
                    self.updateNowPlayingInfo()
                }
                return
            }

            let loaded = await Self.fetchArtworkImage(from: rawUrl)
            guard !Task.isCancelled else { return }
            await MainActor.run { [weak self] in
                guard let self, let loaded else { return }
                let cost = Int(loaded.size.width * loaded.size.height * loaded.scale * loaded.scale * 4)
                self.artworkCache.setObject(loaded, forKey: cacheKey as NSString, cost: max(1, cost))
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
    private var connectedSampleRate: Double = 0
    private var connectedChannelCount: AVAudioChannelCount = 0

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

    func prepareConnection(playerNode: AVAudioPlayerNode, format: AVAudioFormat) throws {
        if !audioEngine.attachedNodes.contains(playerNode) {
            audioEngine.attach(playerNode)
        }
        if !audioEngine.attachedNodes.contains(eqNode) {
            audioEngine.attach(eqNode)
        }
        let needsRewire = connectedSampleRate != format.sampleRate || connectedChannelCount != format.channelCount
        if needsRewire {
            if audioEngine.isRunning {
                audioEngine.stop()
            }
            audioEngine.disconnectNodeOutput(playerNode)
            audioEngine.disconnectNodeOutput(eqNode)
            audioEngine.connect(playerNode, to: eqNode, format: format)
            audioEngine.connect(eqNode, to: audioEngine.mainMixerNode, format: format)
            connectedSampleRate = format.sampleRate
            connectedChannelCount = format.channelCount
        }
        syncNodeParameters()
        audioEngine.prepare()
        if !audioEngine.isRunning {
            try audioEngine.start()
        }
    }

    func ensureRunning() throws {
        syncNodeParameters()
        if !audioEngine.isRunning {
            audioEngine.prepare()
            try audioEngine.start()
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
        if isEnabled {
            let maxPositive = gains.max() ?? 0
            eqNode.globalGain = maxPositive > 2.0 ? -min(3.5, (maxPositive - 2.0) * 0.35) : 0
        } else {
            eqNode.globalGain = 0
        }
        for idx in 0..<min(gains.count, eqNode.bands.count) {
            let band = eqNode.bands[idx]
            band.bypass = false
            band.gain = isEnabled ? gains[idx] : 0
        }
    }
}
