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
    @State private var showEqualizerSheet: Bool = false
    @State private var pickedVideoItem: PhotosPickerItem?
    @State private var pendingTrimSource: TrimSourceTarget?

    @State private var coverPickerTargetTrack: DozMusicTrack?
    @State private var pickedCoverItem: PhotosPickerItem?
    @State private var showCoverPhotosPicker: Bool = false
    @State private var pendingCoverCrop: PendingCoverCrop?
    @State private var isSavingTrackCover: Bool = false
    @State private var coverFeedbackMessage: String?
    @State private var isDraggingSeekSlider: Bool = false
    @State private var draggingSeekMs: Double = 0

    private struct PendingCoverCrop: Identifiable {
        let id = UUID()
        let track: DozMusicTrack
        let image: UIImage
    }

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
                        showEqualizerSheet = true
                    } label: {
                        Label("Chỉnh âm thanh (EQ)", systemImage: "slider.vertical.3")
                    }
                    Divider()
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
        .sheet(isPresented: $showEqualizerSheet) {
            AudioEqualizerSheetView()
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
        .photosPicker(isPresented: $showCoverPhotosPicker, selection: $pickedCoverItem, matching: .images)
        .onChange(of: pickedCoverItem) { newItem in
            guard let newItem else { return }
            let target = coverPickerTargetTrack
            coverPickerTargetTrack = nil
            Task {
                if let target,
                   let data = try? await newItem.loadTransferable(type: Data.self),
                   let uiImage = UIImage(data: data) {
                    pendingCoverCrop = PendingCoverCrop(track: target, image: uiImage)
                }
                pickedCoverItem = nil
            }
        }
        .sheet(item: $pendingCoverCrop) { payload in
            SquareImageCropSheet(
                title: "Đổi ảnh bìa bài nhạc",
                sourceImage: payload.image,
                isCircularMask: false,
                previewSubtitle: payload.track.title,
                outputSize: 640,
                isSaving: isSavingTrackCover,
                onCancel: {
                    if !isSavingTrackCover {
                        pendingCoverCrop = nil
                    }
                },
                onConfirm: { jpegData, croppedImage in
                    Task {
                        await saveTrackCover(for: payload.track, jpegData: jpegData, croppedImage: croppedImage)
                    }
                }
            )
        }
        .alert("Ảnh bìa nhạc", isPresented: Binding(
            get: { coverFeedbackMessage != nil },
            set: { if !$0 { coverFeedbackMessage = nil } }
        )) {
            Button("Đóng", role: .cancel) {}
        } message: {
            Text(coverFeedbackMessage ?? "")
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
        let displayMs = isDraggingSeekSlider ? draggingSeekMs : Double(player.currentPositionMs)
        let current = min(total, max(0, displayMs))
        return VStack(spacing: 12) {
            HStack(spacing: 12) {
                Button {
                    HapticFeedback.light()
                    coverPickerTargetTrack = track
                    showCoverPhotosPicker = true
                } label: {
                    ZStack(alignment: .bottomTrailing) {
                        trackArtworkView(track: track, size: 56, cornerRadius: 14, isCurrent: true)
                        Image(systemName: "camera.fill")
                            .font(.system(size: 9, weight: .bold))
                            .foregroundColor(.white)
                            .padding(4)
                            .background(AppPalette.primary)
                            .clipShape(Circle())
                            .overlay(Circle().stroke(AppPalette.surface, lineWidth: 1.5))
                            .offset(x: 3, y: 3)
                    }
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Đổi ảnh bìa cho \(track.title)")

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
                        set: { newValue in
                            draggingSeekMs = newValue
                            if !isDraggingSeekSlider {
                                isDraggingSeekSlider = true
                            }
                        }
                    ),
                    in: 0...total,
                    onEditingChanged: { editing in
                        if editing {
                            draggingSeekMs = Double(player.currentPositionMs)
                            isDraggingSeekSlider = true
                        } else {
                            let targetMs = Int64(min(total, max(0, draggingSeekMs)))
                            isDraggingSeekSlider = false
                            player.seek(toMs: targetMs)
                        }
                    }
                )
                .tint(AppPalette.primary)

                HStack {
                    Text(DozMusicTrack.formatDuration(ms: Int64(current)))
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
        .padding(16)
        .liquidGlass(cornerRadius: 20, variant: .thin, shadowRadius: 12, shadowY: 4)
    }

    private func trackRow(_ track: DozMusicTrack, index: Int) -> some View {
        let isCurrent = player.currentTrack?.id == track.id
        return HStack(spacing: 12) {
            trackArtworkView(track: track, size: 44, cornerRadius: 10, isCurrent: isCurrent)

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

            Button {
                HapticFeedback.light()
                coverPickerTargetTrack = track
                showCoverPhotosPicker = true
            } label: {
                Image(systemName: "photo")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
                    .padding(6)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Đổi ảnh bìa bài nhạc")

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

    @ViewBuilder
    private func trackArtworkView(track: DozMusicTrack, size: CGFloat, cornerRadius: CGFloat, isCurrent: Bool) -> some View {
        let cleanArt = track.artworkUrl?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if isCurrent, let liveImage = player.currentArtworkImage {
            Image(uiImage: liveImage)
                .resizable()
                .scaledToFill()
                .frame(width: size, height: size)
                .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        } else if !cleanArt.isEmpty {
            ProtectedAsyncImage(urlOrPath: cleanArt, contentMode: .fill)
                .frame(width: size, height: size)
                .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        } else {
            ZStack {
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(isCurrent ? AppPalette.primarySoft : AppPalette.surfaceElevated)
                    .frame(width: size, height: size)
                Image(systemName: isCurrent && player.isPlaying ? "waveform" : "music.note")
                    .font(size >= 52 ? .title2 : .body)
                    .foregroundColor(isCurrent ? AppPalette.primary : AppPalette.textSecondary)
            }
        }
    }

    private func saveTrackCover(for track: DozMusicTrack, jpegData: Data, croppedImage: UIImage) async {
        guard !isSavingTrackCover, !jpegData.isEmpty else { return }
        isSavingTrackCover = true
        defer { isSavingTrackCover = false }

        let localUri = LocalMusicLibraryStore.saveTrackCoverOverride(trackId: track.id, imageData: jpegData)
        var effectiveArtworkUrl = localUri ?? track.artworkUrl
        var syncedToServer = false

        if !track.isLocalTrim, let engine = engineManager.engine {
            if let remoteArtworkUrl = try? await engine.uploadMusicCoverBytes(
                trackId: track.id,
                imageBytes: jpegData
            ), !remoteArtworkUrl.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                effectiveArtworkUrl = remoteArtworkUrl
                LocalMusicLibraryStore.setTrackCoverOverrideUrl(trackId: track.id, artworkUrl: remoteArtworkUrl)
                syncedToServer = true
            }
        }

        for idx in tracks.indices where tracks[idx].id == track.id {
            let old = tracks[idx]
            tracks[idx] = DozMusicTrack(
                id: old.id,
                title: old.title,
                artist: old.artist,
                genre: old.genre,
                durationMs: old.durationMs,
                streamPath: old.streamPath,
                artworkUrl: effectiveArtworkUrl,
                localFilePath: old.localFilePath,
                isLocalTrim: old.isLocalTrim
            )
        }
        player.updateTrackArtwork(trackId: track.id, artworkUrl: effectiveArtworkUrl, image: croppedImage)
        pendingCoverCrop = nil
        HapticFeedback.success()
        if track.isLocalTrim || syncedToServer {
            coverFeedbackMessage = syncedToServer
                ? "Đã cập nhật ảnh bìa và đồng bộ lên máy chủ."
                : "Đã lưu ảnh bìa cho bài nhạc."
        } else {
            coverFeedbackMessage = "Đã lưu ảnh bìa trên thiết bị (chưa đồng bộ lên máy chủ)."
        }
    }

    private func loadLibrary() async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        let overrides = LocalMusicLibraryStore.loadTrackCoverOverrides()
        let local = LocalMusicLibraryStore.loadLocalTracks().map { track -> DozMusicTrack in
            let overrideArt = overrides[track.id]
            guard let overrideArt, !overrideArt.isEmpty else { return track }
            return DozMusicTrack(
                id: track.id,
                title: track.title,
                artist: track.artist,
                genre: track.genre,
                durationMs: track.durationMs,
                streamPath: track.streamPath,
                artworkUrl: overrideArt,
                localFilePath: track.localFilePath,
                isLocalTrim: track.isLocalTrim
            )
        }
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
                    let serverArt = (item["artwork_url"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
                    let effectiveArt = (serverArt?.isEmpty == false ? serverArt : nil) ?? overrides[id]
                    let safeArtist = (artist?.isEmpty == false ? artist : nil) ?? "Meyin Audio"
                    let safeGenre = (genre?.isEmpty == false ? genre : nil) ?? "320kbps"
                    remote.append(
                        DozMusicTrack(
                            id: id,
                            title: title,
                            artist: safeArtist,
                            genre: safeGenre,
                            durationMs: durMs,
                            streamPath: "/api/v1/music/stream/\(id)",
                            artworkUrl: effectiveArt,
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

// MARK: - Liquid Glass Audio Equalizer Sheet

private struct AudioEqualizerSheetView: View {
    @ObservedObject private var eq = DozAudioEqualizerManager.shared
    @Environment(\.dismiss) private var dismiss

    private let presetColumns = [
        GridItem(.adaptive(minimum: 96), spacing: 8)
    ]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Bộ chỉnh âm (EQ)")
                                .font(.headline.bold())
                                .foregroundColor(AppPalette.textPrimary)
                            Text("Lưu tự động cấu hình cá nhân")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                        }
                        Spacer()
                        Toggle("", isOn: $eq.isEnabled)
                            .labelsHidden()
                            .tint(AppPalette.primary)
                    }
                    .padding(14)
                    .liquidGlass(cornerRadius: 16, variant: .thin, shadowRadius: 6, shadowY: 2)

                    VStack(alignment: .leading, spacing: 10) {
                        Text("Chế độ có sẵn (Preset)")
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)

                        LazyVGrid(columns: presetColumns, spacing: 8) {
                            ForEach(DozEqPreset.allCases) { preset in
                                let isSelected = eq.selectedPreset == preset
                                Button {
                                    HapticFeedback.light()
                                    eq.applyPreset(preset)
                                } label: {
                                    Text(preset.displayName)
                                        .font(.caption.weight(isSelected ? .bold : .medium))
                                        .foregroundColor(isSelected ? .white : AppPalette.textPrimary)
                                        .frame(maxWidth: .infinity)
                                        .padding(.vertical, 9)
                                        .background(isSelected ? AppPalette.primary : AppPalette.surfaceElevated)
                                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    .padding(14)
                    .liquidGlass(cornerRadius: 16, variant: .ultraThin, shadowRadius: 6, shadowY: 2)

                    VStack(alignment: .leading, spacing: 12) {
                        HStack {
                            Text("Tùy chỉnh dải tần (-12dB đến +12dB)")
                                .font(.subheadline.weight(.bold))
                                .foregroundColor(AppPalette.textPrimary)
                            Spacer()
                            Button("Đặt lại") {
                                HapticFeedback.light()
                                eq.reset()
                            }
                            .font(.caption.weight(.bold))
                            .foregroundColor(AppPalette.primary)
                        }

                        ForEach(0..<DozAudioEqualizerManager.bandLabels.count, id: \.self) { idx in
                            let label = DozAudioEqualizerManager.bandLabels[idx]
                            let val = eq.gains[idx]
                            VStack(spacing: 4) {
                                HStack {
                                    Text(label)
                                        .font(.caption.weight(.semibold))
                                        .foregroundColor(AppPalette.textPrimary)
                                    Spacer()
                                    Text(String(format: "%+.1f dB", val))
                                        .font(.caption.monospacedDigit())
                                        .foregroundColor(eq.isEnabled ? AppPalette.primary : AppPalette.textSecondary)
                                }
                                Slider(
                                    value: Binding(
                                        get: { Double(eq.gains[idx]) },
                                        set: { eq.setGain(bandIndex: idx, value: Float($0)) }
                                    ),
                                    in: Double(DozAudioEqualizerManager.minGainDb)...Double(DozAudioEqualizerManager.maxGainDb),
                                    step: 0.5
                                )
                                .tint(eq.isEnabled ? AppPalette.primary : AppPalette.textSecondary)
                                .disabled(!eq.isEnabled)
                            }
                        }
                    }
                    .padding(14)
                    .liquidGlass(cornerRadius: 16, variant: .ultraThin, shadowRadius: 6, shadowY: 2)
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Chỉnh âm thanh (EQ)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Xong") { dismiss() }
                }
            }
        }
    }
}
