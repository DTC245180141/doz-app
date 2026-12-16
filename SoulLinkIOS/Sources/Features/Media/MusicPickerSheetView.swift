import AVFoundation
import SwiftUI

// MARK: - Music Model

struct MusicTrackItem: Identifiable, Equatable {
    let id: String
    let title: String
    let artist: String?
    let durationSeconds: Int
    let streamPath: String

    var formattedDuration: String {
        let secs = max(0, durationSeconds)
        return String(format: "%d:%02d", secs / 60, secs % 60)
    }
}

// MARK: - Music Library ViewModel & Preview Player

@MainActor
private final class MusicPickerViewModel: ObservableObject {
    @Published var tracks: [MusicTrackItem] = []
    @Published var isLoading: Bool = false
    @Published var errorMessage: String?
    @Published var previewingTrackId: String?
    @Published var isLoadingPreview: Bool = false

    private var previewPlayer: AVPlayer?
    private var endObserver: NSObjectProtocol?

    func loadTracks(query: String = "") async {
        guard !isLoading else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        let trimmedQuery = query.trimmingCharacters(in: .whitespacesAndNewlines)
        let encodedQuery = trimmedQuery.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? trimmedQuery
        let libraryPath = trimmedQuery.isEmpty
            ? "/api/v1/music/library"
            : "/api/v1/music/library?q=\(encodedQuery)"

        async let libraryTask: [String: Any]? = try? EngineManager.shared.sendSignedJsonRequest(
            method: "GET",
            path: libraryPath
        )
        async let legacyTask: [String: Any]? = try? EngineManager.shared.sendSignedJsonRequest(
            method: "GET",
            path: "/api/v1/music"
        )

        let (libraryResp, legacyResp) = await (libraryTask, legacyTask)

        var merged: [MusicTrackItem] = []
        var seenIds = Set<String>()
        var seenNormalizedTitles = Set<String>()

        if let libRaw = libraryResp?["data"] as? [[String: Any]] {
            for item in libRaw {
                guard let id = item["id"] as? String, !id.isEmpty,
                      let title = item["title"] as? String else { continue }
                let artist = (item["artist"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
                let durationMs = (item["duration_ms"] as? NSNumber)?.int64Value ?? 15_000
                let durationSec = max(1, Int(durationMs / 1000))
                let streamPath = "/api/v1/music/stream/\(id)"

                if seenIds.insert(id).inserted {
                    seenNormalizedTitles.insert(title.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
                    merged.append(
                        MusicTrackItem(
                            id: id,
                            title: title,
                            artist: (artist?.isEmpty == false) ? artist : nil,
                            durationSeconds: durationSec,
                            streamPath: streamPath
                        )
                    )
                }
            }
        }

        if let legacyRaw = legacyResp?["data"] as? [[String: Any]] {
            for item in legacyRaw {
                guard let id = item["id"] as? String, !id.isEmpty,
                      let title = item["title"] as? String else { continue }
                let normTitle = title.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                if !trimmedQuery.isEmpty {
                    let qLower = trimmedQuery.lowercased()
                    if !normTitle.contains(qLower) && !id.lowercased().contains(qLower) {
                        continue
                    }
                }
                guard !seenIds.contains(id), !seenNormalizedTitles.contains(normTitle) else { continue }
                let durationSec = (item["duration_sec"] as? NSNumber)?.intValue ?? 15
                let rawStream = (item["stream_url"] as? String) ?? "/api/v1/music/stream/\(id)"
                seenIds.insert(id)
                seenNormalizedTitles.insert(normTitle)
                merged.append(
                    MusicTrackItem(
                        id: id,
                        title: title,
                        artist: nil,
                        durationSeconds: max(1, durationSec),
                        streamPath: rawStream
                    )
                )
            }
        }

        if merged.isEmpty && libraryResp == nil && legacyResp == nil {
            errorMessage = "Không thể tải danh sách kho nhạc từ máy chủ."
        }
        tracks = merged
    }

    func togglePreview(for track: MusicTrackItem) {
        if previewingTrackId == track.id {
            stopPreview()
            return
        }

        stopPreview()
        HapticFeedback.light()

        do {
            try AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
            try AVAudioSession.sharedInstance().setActive(true)
        } catch {
            // Continue playback attempt even if audio session category fails
        }

        let streamTarget = "/api/v1/music/stream/\(track.id)"
        guard let item = EngineManager.shared.makeProtectedPlayerItem(for: streamTarget)
            ?? EngineManager.shared.makeProtectedPlayerItem(for: track.streamPath) else {
            return
        }

        let player = AVPlayer(playerItem: item)
        self.previewPlayer = player
        self.previewingTrackId = track.id

        endObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: item,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.stopPreview()
            }
        }
        player.play()
    }

    func stopPreview() {
        if let endObserver {
            NotificationCenter.default.removeObserver(endObserver)
            self.endObserver = nil
        }
        previewPlayer?.pause()
        previewPlayer = nil
        previewingTrackId = nil
    }
}

// MARK: - MusicPickerSheetView

struct MusicPickerSheetView: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var layoutMetrics = DeviceLayoutMetrics.shared
    @StateObject private var vm = MusicPickerViewModel()

    let selectedTrackId: String?
    let onSelectTrack: (MusicTrackItem?) -> Void

    @State private var searchQuery: String = ""
    @State private var searchDebounceTask: Task<Void, Never>?

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                searchBar
                Divider().opacity(0.45)

                ScrollView {
                    LazyVStack(spacing: 10) {
                        if let currentId = selectedTrackId, !currentId.isEmpty {
                            Button {
                                HapticFeedback.light()
                                vm.stopPreview()
                                onSelectTrack(nil)
                                dismiss()
                            } label: {
                                HStack(spacing: 8) {
                                    Image(systemName: "speaker.slash.fill")
                                    Text("Gỡ nhạc nền đang chọn")
                                        .font(.subheadline.weight(.semibold))
                                }
                                .foregroundColor(AppPalette.danger)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 11)
                                .background(AppPalette.dangerSoft)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            }
                            .buttonStyle(.plain)
                        }

                        if vm.isLoading && vm.tracks.isEmpty {
                            VStack(spacing: 10) {
                                ProgressView()
                                    .tint(AppPalette.primary)
                                Text("Đang tải kho nhạc DoffZuck...")
                                    .font(.footnote)
                                    .foregroundColor(AppPalette.textSecondary)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 48)
                            .solidCard(padding: layoutMetrics.cardPadding)
                        } else if let error = vm.errorMessage, !error.isEmpty, vm.tracks.isEmpty {
                            VStack(spacing: 12) {
                                Image(systemName: "music.note.list")
                                    .font(.system(size: 34))
                                    .foregroundColor(AppPalette.danger)
                                Text(error)
                                    .font(.footnote)
                                    .foregroundColor(AppPalette.textSecondary)
                                    .multilineTextAlignment(.center)
                                Button("Thử lại") {
                                    Task { await vm.loadTracks(query: searchQuery) }
                                }
                                .buttonStyle(SolidPrimaryButtonStyle())
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 24)
                            .solidCard(padding: layoutMetrics.cardPadding)
                        } else if vm.tracks.isEmpty {
                            VStack(spacing: 10) {
                                Image(systemName: "magnifyingglass")
                                    .font(.system(size: 30))
                                    .foregroundColor(AppPalette.textSecondary)
                                Text("Không tìm thấy bài nhạc phù hợp")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundColor(AppPalette.textPrimary)
                                Text("Thử từ khóa khác hoặc làm mới danh sách kho nhạc.")
                                    .font(.caption)
                                    .foregroundColor(AppPalette.textSecondary)
                                    .multilineTextAlignment(.center)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 32)
                            .solidCard(padding: layoutMetrics.cardPadding)
                        } else {
                            ForEach(vm.tracks) { track in
                                trackRow(track)
                            }
                        }
                    }
                    .padding(.horizontal, layoutMetrics.horizontalPadding)
                    .padding(.vertical, 12)
                }
                .refreshable {
                    await vm.loadTracks(query: searchQuery)
                }
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Kho nhạc DoffZuck")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") {
                        vm.stopPreview()
                        dismiss()
                    }
                }
            }
            .task {
                await vm.loadTracks(query: searchQuery)
            }
            .onChange(of: searchQuery) { nextQuery in
                searchDebounceTask?.cancel()
                searchDebounceTask = Task {
                    try? await Task.sleep(nanoseconds: 350_000_000)
                    guard !Task.isCancelled else { return }
                    await vm.loadTracks(query: nextQuery)
                }
            }
            .onDisappear {
                searchDebounceTask?.cancel()
                vm.stopPreview()
            }
        }
    }

    private var searchBar: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .foregroundColor(AppPalette.textSecondary)
            TextField("Tìm tên bài hát hoặc nghệ sĩ...", text: $searchQuery)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .foregroundColor(AppPalette.textPrimary)
            if !searchQuery.isEmpty {
                Button {
                    searchQuery = ""
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundColor(AppPalette.textSecondary)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(AppPalette.surfaceElevated)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .padding(.horizontal, layoutMetrics.horizontalPadding)
        .padding(.vertical, 10)
        .background(AppPalette.canvas)
    }

    private func trackRow(_ track: MusicTrackItem) -> some View {
        let isPreviewing = vm.previewingTrackId == track.id
        let isSelected = selectedTrackId == track.id

        return HStack(spacing: 12) {
            Button {
                vm.togglePreview(for: track)
            } label: {
                ZStack {
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(isPreviewing ? AppPalette.primary : AppPalette.primarySoft)
                        .frame(width: 44, height: 44)
                    Image(systemName: isPreviewing ? "stop.fill" : "play.fill")
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(isPreviewing ? .white : AppPalette.primary)
                }
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isPreviewing ? "Dừng nghe thử" : "Nghe thử")

            VStack(alignment: .leading, spacing: 3) {
                Text(track.title)
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)

                HStack(spacing: 6) {
                    if let artist = track.artist, !artist.isEmpty {
                        Text(artist)
                            .lineLimit(1)
                        Text("·")
                    }
                    Text(track.formattedDuration)
                        .monospacedDigit()
                }
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            Button {
                HapticFeedback.success()
                vm.stopPreview()
                onSelectTrack(track)
                dismiss()
            } label: {
                Text(isSelected ? "Đang chọn" : "Chọn")
                    .font(.caption.weight(.bold))
                    .foregroundColor(isSelected ? AppPalette.primary : .white)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background(isSelected ? AppPalette.primarySoft : AppPalette.primary)
                    .clipShape(Capsule())
            }
            .buttonStyle(.plain)
        }
        .padding(12)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(isSelected ? AppPalette.primary : AppPalette.border.opacity(0.45), lineWidth: isSelected ? 1.2 : 0.75)
        )
    }
}
