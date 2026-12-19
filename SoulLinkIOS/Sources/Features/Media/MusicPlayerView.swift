import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

/// Trình phát nhạc nền & thư viện Meyin Studio (tương đương `MusicScreen.kt` trên Android).
struct MusicPlayerView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @ObservedObject private var player = DozMediaPlayerManager.shared

    @State private var tracks: [DozMusicTrack] = []
    @State private var isLoading: Bool = false
    @State private var errorMessage: String?
    @State private var searchQuery: String = ""

    @State private var showAudioImporter: Bool = false
    @State private var pickedVideoItem: PhotosPickerItem?
    @State private var pendingTrimSource: TrimSourceTarget?

    private struct TrimSourceTarget: Identifiable {
        let id = UUID()
        let url: URL
        let isVideo: Bool
    }

    private var filteredTracks: [DozMusicTrack] {
        let q = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !q.isEmpty else { return tracks }
        return tracks.filter {
            $0.title.lowercased().contains(q) ||
                $0.artist.lowercased().contains(q) ||
                $0.genre.lowercased().contains(q)
        }
    }

    var body: some View {
        VStack(spacing: 0) {
            searchBar
                .padding(.horizontal, 16)
                .padding(.vertical, 10)

            ScrollView {
                LazyVStack(spacing: 10) {
                    if let current = player.currentTrack {
                        nowPlayingCard(current)
                            .padding(.bottom, 6)
                    }

                    if let errorMessage, !errorMessage.isEmpty, tracks.isEmpty {
                        VStack(spacing: 10) {
                            Image(systemName: "music.note.list")
                                .font(.largeTitle)
                                .foregroundColor(AppPalette.warning)
                            Text(errorMessage)
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                                .multilineTextAlignment(.center)
                            Button("Thử lại") {
                                Task { await loadLibrary() }
                            }
                            .buttonStyle(SolidSecondaryButtonStyle())
                        }
                        .padding(24)
                        .solidCard()
                    } else if isLoading && tracks.isEmpty {
                        VStack(spacing: 10) {
                            MeyinLoadingView()
                            Text("Đang tải kho nhạc Meyin...")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 48)
                    } else if filteredTracks.isEmpty {
                        Text("Không tìm thấy bài hát phù hợp.")
                            .font(.subheadline)
                            .foregroundColor(AppPalette.textSecondary)
                            .padding(.vertical, 40)
                    } else {
                        ForEach(Array(filteredTracks.enumerated()), id: \.element.id) { index, track in
                            trackRow(track, index: index)
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 32)
            }
            .refreshable {
                await loadLibrary()
            }
        }
        .background(AppPalette.background.ignoresSafeArea())
        .navigationTitle("Nghe nhạc")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Menu {
                    Button {
                        showAudioImporter = true
                    } label: {
                        Label("Cắt tệp âm thanh (MP3/M4A)", systemImage: "scissors")
                    }
                    PhotosPicker(selection: $pickedVideoItem, matching: .videos) {
                        Label("Tách nhạc từ Video", systemImage: "film")
                    }
                } label: {
                    Image(systemName: "plus.circle.fill")
                        .foregroundColor(AppPalette.primary)
                }
            }
        }
        .task {
            await loadLibrary()
        }
        .fileImporter(
            isPresented: $showAudioImporter,
            allowedContentTypes: [.audio],
            allowsMultipleSelection: false
        ) { result in
            if case .success(let urls) = result, let url = urls.first {
                if let copied = copySecurityScopedToTemp(url: url) {
                    pendingTrimSource = TrimSourceTarget(url: copied, isVideo: false)
                }
            }
        }
        .onChange(of: pickedVideoItem) { newItem in
            guard let newItem else { return }
            Task {
                if let movie = try? await newItem.loadTransferable(type: PickedMovieFile.self) {
                    pendingTrimSource = TrimSourceTarget(url: movie.url, isVideo: true)
                }
                pickedVideoItem = nil
            }
        }
        .sheet(item: $pendingTrimSource, onDismiss: {
            cleanupStudioTempFiles()
        }) { target in
            AudioTrimEditView(
                sourceUrl: target.url,
                isFromVideo: target.isVideo
            ) { savedTrack in
                tracks.removeAll { $0.id == savedTrack.id }
                tracks.insert(savedTrack, at: 0)
                player.playQueue(tracks, startAt: 0)
            }
            .onDisappear {
                cleanupTempFileIfOwned(target.url)
            }
        }
    }

    private var searchBar: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .foregroundColor(AppPalette.textSecondary)
            TextField("Tìm bài hát, nghệ sĩ, thể loại...", text: $searchQuery)
            if !searchQuery.isEmpty {
                Button {
                    searchQuery = ""
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundColor(AppPalette.textSecondary)
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 9)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
        )
    }

    private func nowPlayingCard(_ track: DozMusicTrack) -> some View {
        let total = max(1.0, Double(player.durationMs))
        let current = min(total, Double(player.currentPositionMs))
        return VStack(spacing: 12) {
            HStack(spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .fill(AppPalette.primarySoft)
                        .frame(width: 56, height: 56)
                    Image(systemName: "music.note")
                        .font(.title2)
                        .foregroundColor(AppPalette.primary)
                }
                VStack(alignment: .leading, spacing: 3) {
                    Text(track.title)
                        .font(.headline.bold())
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)
                    Text("\(track.artist) · \(track.genre)")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }
                Spacer()
                Button {
                    player.stopAndDismiss()
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundColor(AppPalette.textSecondary)
                }
            }

            VStack(spacing: 4) {
                Slider(
                    value: Binding(
                        get: { current },
                        set: { player.seek(toMs: Int64($0)) }
                    ),
                    in: 0...total
                )
                .tint(AppPalette.primary)

                HStack {
                    Text(DozMusicTrack.formatDuration(ms: player.currentPositionMs))
                        .font(.caption2.monospacedDigit())
                        .foregroundColor(AppPalette.textSecondary)
                    Spacer()
                    Text(DozMusicTrack.formatDuration(ms: player.durationMs))
                        .font(.caption2.monospacedDigit())
                        .foregroundColor(AppPalette.textSecondary)
                }
            }

            HStack(spacing: 24) {
                Button {
                    HapticFeedback.light()
                    player.isShuffleEnabled.toggle()
                } label: {
                    Image(systemName: "shuffle")
                        .foregroundColor(player.isShuffleEnabled ? AppPalette.primary : AppPalette.textSecondary)
                }

                Button {
                    HapticFeedback.light()
                    player.previousTrack()
                } label: {
                    Image(systemName: "backward.fill")
                        .font(.title3)
                        .foregroundColor(AppPalette.textPrimary)
                }

                Button {
                    HapticFeedback.light()
                    player.togglePlayPause()
                } label: {
                    ZStack {
                        Circle()
                            .fill(AppPalette.primary)
                            .frame(width: 50, height: 50)
                        if player.isBuffering {
                            ProgressView().tint(.white)
                        } else {
                            Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                                .font(.title3)
                                .foregroundColor(.white)
                        }
                    }
                }

                Button {
                    HapticFeedback.light()
                    player.nextTrack()
                } label: {
                    Image(systemName: "forward.fill")
                        .font(.title3)
                        .foregroundColor(AppPalette.textPrimary)
                }

                Button {
                    HapticFeedback.light()
                    player.repeatMode = player.repeatMode.next
                } label: {
                    Image(systemName: player.repeatMode.systemImage)
                        .foregroundColor(player.repeatMode != .off ? AppPalette.primary : AppPalette.textSecondary)
                }
            }
        }
        .solidCard()
    }

    private func trackRow(_ track: DozMusicTrack, index: Int) -> some View {
        let isCurrent = player.currentTrack?.id == track.id
        return HStack(spacing: 12) {
            ZStack {
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(isCurrent ? AppPalette.primarySoft : AppPalette.surfaceElevated)
                    .frame(width: 44, height: 44)
                Image(systemName: isCurrent && player.isPlaying ? "waveform" : "music.note")
                    .foregroundColor(isCurrent ? AppPalette.primary : AppPalette.textSecondary)
            }

            VStack(alignment: .leading, spacing: 3) {
                Text(track.title)
                    .font(.subheadline.weight(isCurrent ? .bold : .semibold))
                    .foregroundColor(isCurrent ? AppPalette.primary : AppPalette.textPrimary)
                    .lineLimit(1)
                Text("\(track.artist) · \(track.durationFormatted)")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
                    .lineLimit(1)
            }

            Spacer()

            if track.isLocalTrim {
                Button {
                    LocalMusicLibraryStore.deleteLocalTrack(id: track.id)
                    tracks.removeAll { $0.id == track.id }
                } label: {
                    Image(systemName: "trash")
                        .font(.caption)
                        .foregroundColor(AppPalette.danger)
                        .padding(6)
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(isCurrent ? AppPalette.primary.opacity(0.6) : AppPalette.border.opacity(0.35), lineWidth: 0.75)
        )
        .contentShape(Rectangle())
        .onTapGesture {
            HapticFeedback.light()
            if isCurrent {
                player.togglePlayPause()
            } else {
                player.playQueue(filteredTracks, startAt: index)
            }
        }
    }

    private func loadLibrary() async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        let local = LocalMusicLibraryStore.loadLocalTracks()
        var remote: [DozMusicTrack] = []
        do {
            let resp = try await engineManager.sendSignedJsonRequest(method: "GET", path: "/api/v1/music/library")
            if let arr = resp["data"] as? [[String: Any]] {
                for item in arr {
                    guard let id = item["id"] as? String, !id.isEmpty,
                          let title = item["title"] as? String else { continue }
                    let artist = (item["artist"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
                    let genre = (item["genre"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
                    let durMs = (item["duration_ms"] as? NSNumber)?.int64Value ?? 180_000
                    remote.append(
                        DozMusicTrack(
                            id: id,
                            title: title,
                            artist: (artist?.isEmpty == false ? artist! : "Meyin Audio"),
                            genre: (genre?.isEmpty == false ? genre! : "320kbps"),
                            durationMs: durMs,
                            streamPath: "/api/v1/music/stream/\(id)",
                            artworkUrl: item["artwork_url"] as? String,
                            localFilePath: nil,
                            isLocalTrim: false
                        )
                    )
                }
            }
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }

        var seen = Set<String>()
        var combined: [DozMusicTrack] = []
        for t in (local + remote) where seen.insert(t.id).inserted {
            combined.append(t)
        }
        tracks = combined
    }

    private func copySecurityScopedToTemp(url: URL) -> URL? {
        let accessed = url.startAccessingSecurityScopedResource()
        defer { if accessed { url.stopAccessingSecurityScopedResource() } }
        let ext = url.pathExtension.isEmpty ? "m4a" : url.pathExtension
        let dest = FileManager.default.temporaryDirectory
            .appendingPathComponent("studio_aud_\(UUID().uuidString).\(ext)")
        try? FileManager.default.removeItem(at: dest)
        do {
            try FileManager.default.copyItem(at: url, to: dest)
            return dest
        } catch {
            return nil
        }
    }

    private func cleanupTempFileIfOwned(_ url: URL) {
        let tmpRoot = FileManager.default.temporaryDirectory.standardizedFileURL.path
        let targetPath = url.standardizedFileURL.path
        let fileName = url.lastPathComponent
        guard targetPath.hasPrefix(tmpRoot),
              fileName.hasPrefix("studio_vid_") ||
              fileName.hasPrefix("studio_aud_") ||
              fileName.hasPrefix("doffzuck_pick_") else {
            return
        }
        try? FileManager.default.removeItem(at: url)
    }

    private func cleanupStudioTempFiles() {
        let tmpDir = FileManager.default.temporaryDirectory
        guard let files = try? FileManager.default.contentsOfDirectory(
            at: tmpDir,
            includingPropertiesForKeys: nil,
            options: [.skipsHiddenFiles]
        ) else {
            return
        }
        for fileUrl in files {
            let name = fileUrl.lastPathComponent
            if name.hasPrefix("studio_vid_") || name.hasPrefix("studio_aud_") {
                try? FileManager.default.removeItem(at: fileUrl)
            }
        }
    }
}
