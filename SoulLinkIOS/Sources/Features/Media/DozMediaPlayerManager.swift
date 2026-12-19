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

    var durationFormatted: String {
        Self.formatDuration(ms: durationMs)
    }

    static func formatDuration(ms: Int64) -> String {
        let totalSecs = max(0, Int(ms / 1000))
        return String(format: "%d:%02d", totalSecs / 60, totalSecs % 60)
    }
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

    static func studioDirectory() -> URL {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        let dir = docs.appendingPathComponent("MeyinMusicStudio", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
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
    @Published var isShuffleEnabled: Bool = false
    @Published var repeatMode: DozRepeatMode = .off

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
    private var remoteConfigured = false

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

    func stopAndDismiss() {
        cleanupPlayer()
        queue = []
        currentIndex = -1
        isPlaying = false
        isBuffering = false
        currentPositionMs = 0
        durationMs = 0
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
                if self.repeatMode == .one {
                    self.seek(toMs: 0)
                    self.player?.play()
                } else {
                    self.nextTrack()
                }
            }
        }

        avPlayer.play()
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

    private func updateNowPlayingInfo() {
        guard let track = currentTrack else { return }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: track.title,
            MPMediaItemPropertyArtist: track.artist,
            MPMediaItemPropertyPlaybackDuration: Double(durationMs) / 1000.0,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: Double(currentPositionMs) / 1000.0,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? 1.0 : 0.0,
        ]
        if let appIcon = UIImage(named: "AppIcon") {
            let artwork = MPMediaItemArtwork(boundsSize: appIcon.size) { _ in appIcon }
            info[MPMediaItemPropertyArtwork] = artwork
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
}
