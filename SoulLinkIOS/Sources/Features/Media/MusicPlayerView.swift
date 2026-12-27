import AVFoundation
import PhotosUI
import SwiftUI
import UIKit
import UniformTypeIdentifiers

private enum MusicLibraryTab: Int, CaseIterable, Identifiable {
    case all = 0
    case favorites = 1
    case albums = 2

    var id: Int { rawValue }

    var label: String {
        switch self {
        case .all: return "Tất cả"
        case .favorites: return "Yêu thích"
        case .albums: return "Album"
        }
    }
}

/// Trình phát nhạc nền & thư viện Meyin Studio đồng bộ 100% với Android `MusicScreen.kt`.
struct MusicPlayerView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @ObservedObject private var player = DozMediaPlayerManager.shared
    @Environment(\.dismiss) private var dismiss

    @State private var tracks: [DozMusicTrack] = []
    @State private var isLoading: Bool = false
    @State private var errorMessage: String?
    @State private var searchQuery: String = ""
    @State private var selectedTab: MusicLibraryTab = .all
    @State private var favoriteTrackIds: Set<String> = []
    @State private var downloadedTrackIds: Set<String> = []
    @State private var downloadingTrackIds: Set<String> = []
    @State private var personalAlbums: [PersonalMusicAlbum] = []
    @State private var selectedAlbumId: String?

    @State private var showAudioImporter: Bool = false
    @State private var showImportDeviceAudio: Bool = false
    @State private var showEqualizerSheet: Bool = false
    @State private var showSleepTimerDialog: Bool = false
    @State private var showQualityDialog: Bool = false
    @State private var showFullPlayerSheet: Bool = false
    @State private var showCreateAlbumAlert: Bool = false
    @State private var newAlbumName: String = ""
    @State private var renamingAlbum: PersonalMusicAlbum?
    @State private var renameAlbumName: String = ""
    @State private var albumTargetTrack: DozMusicTrack?
    @State private var noticeToast: String?

    @State private var pickedVideoItem: PhotosPickerItem?
    @State private var showVideoPickerForExtract: Bool = false
    @State private var pendingTrimSource: TrimSourceTarget?

    @State private var coverPickerTargetTrack: DozMusicTrack?
    @State private var pickedCoverItem: PhotosPickerItem?
    @State private var showCoverPhotosPicker: Bool = false
    @State private var pendingCoverCrop: PendingCoverCrop?
    @State private var isSavingTrackCover: Bool = false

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
                $0.genre.lowercased().contains(q) ||
                $0.inferredFormatLabel.lowercased().contains(q)
        }
    }

    private var favoriteTracks: [DozMusicTrack] {
        filteredTracks.filter { favoriteTrackIds.contains($0.id) }
    }

    private var activeAlbum: PersonalMusicAlbum? {
        personalAlbums.first { $0.id == selectedAlbumId }
    }

    private var renamingAlbumPresentedBinding: Binding<Bool> {
        Binding(
            get: { renamingAlbum != nil },
            set: { if !$0 { renamingAlbum = nil } }
        )
    }

    var body: some View {
        let base = musicMainContent
        let withImporters = attachMusicImportersAndPickers(to: base)
        let withPrimarySheets = attachMusicPrimarySheets(to: withImporters)
        let withStudioSheets = attachMusicStudioSheets(to: withPrimarySheets)
        return attachMusicDialogsAndAlerts(to: withStudioSheets)
    }

    private var musicMainContent: some View {
        ZStack(alignment: .bottom) {
            VStack(spacing: 0) {
                topHeaderBar
                Divider().background(AppPalette.border.opacity(0.7))
                quickStudioActionsRow
                searchBar
                libraryTabRow
                libraryMainContent
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(AppPalette.background.ignoresSafeArea())

            if searchQuery.isEmpty {
                MusicCompactMiniPlayerBar(
                    onOpenFullPlayer: {
                        HapticFeedback.light()
                        showFullPlayerSheet = true
                    },
                    onOpenEq: {
                        HapticFeedback.light()
                        showEqualizerSheet = true
                    },
                    onPlayFirstTrack: {
                        let source = filteredTracks.isEmpty ? tracks : filteredTracks
                        if !source.isEmpty {
                            player.playQueue(source, startAt: 0)
                        }
                    }
                )
            }

            if let toast = noticeToast, !toast.isEmpty {
                toastOverlay(toast)
            }
        }
        .toolbar(.hidden, for: .navigationBar)
    }

    @MainActor
    private func attachMusicImportersAndPickers<Content: View>(to content: Content) -> some View {
        content
            .task {
                favoriteTrackIds = LocalMusicLibraryStore.loadFavoriteTrackIds()
                personalAlbums = LocalMusicLibraryStore.loadPersonalAlbums()
                await loadLibrary()
            }
            .fileImporter(
                isPresented: $showAudioImporter,
                allowedContentTypes: [.audio],
                allowsMultipleSelection: false
            ) { result in
                if case .success(let urls) = result, let url = urls.first {
                    if let copied = copySecurityScopedToTemp(url: url, prefix: "studio_aud_") {
                        pendingTrimSource = TrimSourceTarget(url: copied, isVideo: false)
                    }
                }
            }
            .fileImporter(
                isPresented: $showImportDeviceAudio,
                allowedContentTypes: [.audio],
                allowsMultipleSelection: false
            ) { result in
                if case .success(let urls) = result, let url = urls.first {
                    Task { await importAudioFromDevice(url: url) }
                }
            }
            .photosPicker(isPresented: $showVideoPickerForExtract, selection: $pickedVideoItem, matching: .videos)
            .onChange(of: pickedVideoItem) { newItem in
                handlePickedExtractVideo(newItem)
            }
    }

    @MainActor
    private func attachMusicPrimarySheets<Content: View>(to content: Content) -> some View {
        content
            .photosPicker(isPresented: $showCoverPhotosPicker, selection: $pickedCoverItem, matching: .images)
            .onChange(of: pickedCoverItem) { newItem in
                handlePickedCoverImage(newItem)
            }
            .sheet(isPresented: $showEqualizerSheet) {
                AudioEqualizerSheetView()
                    .presentationDragIndicator(.visible)
            }
            .sheet(isPresented: $showFullPlayerSheet) {
                fullPlayerSheetContent
            }
            .sheet(item: $albumTargetTrack) { target in
                AddTrackToAlbumSheet(
                    track: target,
                    albums: personalAlbums,
                    onCreateAlbum: {
                        albumTargetTrack = nil
                        newAlbumName = ""
                        showCreateAlbumAlert = true
                    },
                    onSave: { selectedIds in
                        saveTrackAlbumMembership(trackId: target.id, selectedAlbumIds: selectedIds)
                        albumTargetTrack = nil
                    }
                )
            }
    }

    @MainActor
    private func attachMusicStudioSheets<Content: View>(to content: Content) -> some View {
        content
            .sheet(item: $pendingTrimSource, onDismiss: { cleanupStudioTempFiles() }) { target in
                AudioTrimEditView(sourceUrl: target.url, isFromVideo: target.isVideo) { savedTrack in
                    tracks.removeAll { $0.id == savedTrack.id }
                    tracks.insert(savedTrack, at: 0)
                    downloadedTrackIds = LocalMusicLibraryStore.findDownloadedTrackIds(among: tracks)
                    player.playQueue(tracks, startAt: 0)
                }
                .onDisappear { cleanupTempFileIfOwned(target.url) }
                .presentationDragIndicator(.visible)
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
                        if !isSavingTrackCover { pendingCoverCrop = nil }
                    },
                    onConfirm: { jpegData, croppedImage in
                        Task { await saveTrackCover(for: payload.track, jpegData: jpegData, croppedImage: croppedImage) }
                    }
                )
            }
    }

    @MainActor
    private func attachMusicDialogsAndAlerts<Content: View>(to content: Content) -> some View {
        content
            .confirmationDialog("Hẹn giờ tắt nhạc", isPresented: $showSleepTimerDialog, titleVisibility: .visible) {
                sleepTimerDialogButtons
            }
            .confirmationDialog("Chất lượng âm thanh", isPresented: $showQualityDialog, titleVisibility: .visible) {
                qualityDialogButtons
            }
            .alert("Tạo album mới", isPresented: $showCreateAlbumAlert) {
                createAlbumAlertFields
            }
            .alert("Đổi tên album", isPresented: renamingAlbumPresentedBinding) {
                renameAlbumAlertFields
            }
    }

    private func handlePickedExtractVideo(_ newItem: PhotosPickerItem?) {
        guard let newItem else { return }
        Task {
            if let movie = try? await newItem.loadTransferable(type: PickedMovieFile.self) {
                pendingTrimSource = TrimSourceTarget(url: movie.url, isVideo: true)
            }
            pickedVideoItem = nil
        }
    }

    private func handlePickedCoverImage(_ newItem: PhotosPickerItem?) {
        guard let newItem else { return }
        let target = coverPickerTargetTrack
        coverPickerTargetTrack = nil
        Task {
            if let target,
               let data = try? await newItem.loadTransferable(type: Data.self) {
                let uiImage = await Task.detached(priority: .userInitiated) {
                    UIImage(data: data)
                }.value
                if let uiImage {
                    pendingCoverCrop = PendingCoverCrop(track: target, image: uiImage)
                }
            }
            pickedCoverItem = nil
        }
    }

    // MARK: - Top Header, Quick Studio Buttons, Search & Tabs

    private var topHeaderBar: some View {
        HStack(spacing: 6) {
            Button {
                HapticFeedback.light()
                if selectedTab == .albums && selectedAlbumId != nil {
                    selectedAlbumId = nil
                } else {
                    dismiss()
                }
            } label: {
                Image(systemName: "arrow.left")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 40, height: 40)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Quay lại")

            Text("Nghe nhạc")
                .font(.title3.bold())
                .foregroundColor(AppPalette.textPrimary)
                .frame(maxWidth: .infinity, alignment: .leading)

            Menu {
                Button {
                    showVideoPickerForExtract = true
                } label: {
                    Label("Tách nhạc từ video", systemImage: "film")
                }
                Button {
                    showAudioImporter = true
                } label: {
                    Label("Cắt & chỉnh sửa âm thanh", systemImage: "scissors")
                }
                Button {
                    showImportDeviceAudio = true
                } label: {
                    Label("Tải nhạc lên", systemImage: "square.and.arrow.up")
                }
                Divider()
                Button {
                    newAlbumName = ""
                    showCreateAlbumAlert = true
                } label: {
                    Label("Tạo album mới", systemImage: "opticaldisc")
                }
            } label: {
                Image(systemName: "plus")
                    .font(.system(size: 19, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 40, height: 40)
            }
            .accessibilityLabel("Thêm nhạc & công cụ")

            Menu {
                Button {
                    showEqualizerSheet = true
                } label: {
                    Label("Bộ chỉnh âm (EQ)", systemImage: "waveform.path.ecg")
                }
                Button {
                    showSleepTimerDialog = true
                } label: {
                    let suffix = player.sleepTimerFormattedLabel.map { " (\($0))" } ?? ""
                    Label("Hẹn giờ tắt nhạc\(suffix)", systemImage: "timer")
                }
                Button {
                    showQualityDialog = true
                } label: {
                    Label("Chất lượng: \(player.selectedQuality.label)", systemImage: "slider.horizontal.3")
                }
                Divider()
                Button {
                    Task { await loadLibrary() }
                } label: {
                    Label("Làm mới danh sách", systemImage: "arrow.clockwise")
                }
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .rotationEffect(.degrees(90))
                    .frame(width: 40, height: 40)
            }
            .accessibilityLabel("Tùy chọn khác")
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 6)
        .background(AppPalette.background)
    }

    private var quickStudioActionsRow: some View {
        HStack(spacing: 8) {
            Button {
                HapticFeedback.light()
                showVideoPickerForExtract = true
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "film.fill")
                        .font(.system(size: 13, weight: .semibold))
                    Text("Tách nhạc video")
                        .font(.caption.weight(.semibold))
                        .lineLimit(1)
                }
                .foregroundColor(AppPalette.textPrimary)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 10)
                .background(AppPalette.surface)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .stroke(AppPalette.border.opacity(0.65), lineWidth: 0.6)
                )
            }
            .buttonStyle(.plain)

            Button {
                HapticFeedback.light()
                showAudioImporter = true
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "scissors")
                        .font(.system(size: 13, weight: .semibold))
                    Text("Cắt âm thanh")
                        .font(.caption.weight(.semibold))
                        .lineLimit(1)
                }
                .foregroundColor(AppPalette.textPrimary)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 10)
                .background(AppPalette.surface)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .stroke(AppPalette.border.opacity(0.65), lineWidth: 0.6)
                )
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 16)
        .padding(.top, 10)
    }

    private var searchBar: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 15))
                .foregroundColor(AppPalette.textSecondary)
            TextField("Tìm bài hát, ca sĩ, định dạng...", text: $searchQuery)
                .font(.footnote)
                .foregroundColor(AppPalette.textPrimary)
            if !searchQuery.isEmpty {
                Button {
                    searchQuery = ""
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 15))
                        .foregroundColor(AppPalette.textSecondary)
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .stroke(AppPalette.border.opacity(0.65), lineWidth: 0.6)
        )
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
    }

    private var libraryTabRow: some View {
        HStack(spacing: 8) {
            ForEach(MusicLibraryTab.allCases) { tab in
                let isSelected = selectedTab == tab
                let countSuffix: String = {
                    switch tab {
                    case .all: return ""
                    case .favorites: return favoriteTrackIds.isEmpty ? "" : " (\(favoriteTrackIds.count))"
                    case .albums: return personalAlbums.isEmpty ? "" : " (\(personalAlbums.count))"
                    }
                }()
                let bgColor: Color = isSelected
                    ? (tab == .favorites ? MeyinAccent.heart : AppPalette.textPrimary)
                    : AppPalette.surface
                let fgColor: Color = isSelected
                    ? (tab == .favorites ? Color.white : AppPalette.background)
                    : AppPalette.textPrimary

                Button {
                    HapticFeedback.light()
                    selectedTab = tab
                    if tab != .albums { selectedAlbumId = nil }
                } label: {
                    HStack(spacing: 4) {
                        if tab == .favorites {
                            Image(systemName: "heart.fill")
                                .font(.system(size: 12))
                                .foregroundColor(isSelected ? .white : MeyinAccent.heart)
                        } else if tab == .albums {
                            Image(systemName: "opticaldisc.fill")
                                .font(.system(size: 12))
                                .foregroundColor(fgColor)
                        }
                        Text("\(tab.label)\(countSuffix)")
                            .font(.caption.weight(isSelected ? .bold : .medium))
                            .foregroundColor(fgColor)
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background(bgColor)
                    .clipShape(Capsule())
                    .overlay(
                        Capsule()
                            .stroke(isSelected ? bgColor : AppPalette.border.opacity(0.65), lineWidth: 0.6)
                    )
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 16)
        .padding(.bottom, 8)
    }

    // MARK: - Library Content

    @ViewBuilder
    private var libraryMainContent: some View {
        if let errorMessage, !errorMessage.isEmpty, tracks.isEmpty {
            VStack(spacing: 12) {
                Image(systemName: "music.note.list")
                    .font(.largeTitle)
                    .foregroundColor(AppPalette.warning)
                Text(verbatim: errorMessage)
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
                    .multilineTextAlignment(.center)
                Button("Thử lại") { Task { await loadLibrary() } }
                    .buttonStyle(SolidSecondaryButtonStyle())
                    .frame(width: 140)
            }
            .padding(24)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if isLoading && tracks.isEmpty {
            VStack(spacing: 10) {
                MeyinLoadingView()
                Text("Đang tải kho nhạc...")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            switch selectedTab {
            case .all:
                trackListScroll(filteredTracks, emptyText: "Không tìm thấy bài hát phù hợp.", albumContext: nil)
            case .favorites:
                favoritesContent
            case .albums:
                albumsContent
            }
        }
    }

    private var favoritesContent: some View {
        VStack(spacing: 6) {
            collectionHeader(
                title: "Bộ nhạc yêu thích",
                subtitle: "\(favoriteTracks.count) bài hát đã thích",
                enabled: !favoriteTracks.isEmpty,
                onPlayAll: { player.playQueue(favoriteTracks, startAt: 0) },
                onShuffle: {
                    let shuffled = favoriteTracks.shuffled()
                    player.playQueue(shuffled, startAt: 0)
                }
            )
            trackListScroll(
                favoriteTracks,
                emptyText: "Chưa có bài hát yêu thích nào. Bấm biểu tượng trái tim để lưu vào đây.",
                albumContext: nil
            )
        }
    }

    @ViewBuilder
    private var albumsContent: some View {
        if let album = activeAlbum {
            let map = Dictionary(uniqueKeysWithValues: tracks.map { ($0.id, $0) })
            let albumTracks = album.trackIds.compactMap { map[$0] }
            VStack(spacing: 6) {
                albumDetailHeader(album: album, tracks: albumTracks)
                trackListScroll(
                    albumTracks,
                    emptyText: "Album này chưa có bài hát nào. Dùng menu ⋮ trên bài hát để thêm vào album.",
                    albumContext: album
                )
            }
        } else {
            ScrollView {
                LazyVStack(spacing: 8) {
                    createAlbumCtaCard
                    if personalAlbums.isEmpty {
                        Text("Bạn chưa tạo album cá nhân nào.")
                            .font(.subheadline)
                            .foregroundColor(AppPalette.textSecondary)
                            .padding(.vertical, 36)
                    } else {
                        ForEach(personalAlbums) { album in
                            albumRowCard(album)
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 4)
                .padding(.bottom, 96)
            }
        }
    }

    private func trackListScroll(_ list: [DozMusicTrack], emptyText: String, albumContext: PersonalMusicAlbum?) -> some View {
        ScrollView {
            LazyVStack(spacing: 8) {
                if list.isEmpty {
                    Text(emptyText)
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textSecondary)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                        .padding(.vertical, 44)
                } else {
                    ForEach(Array(list.enumerated()), id: \.element.id) { idx, track in
                        MusicTrackRowCard(
                            index: idx + 1,
                            track: track,
                            isCurrent: player.currentTrack?.id == track.id,
                            isPlaying: player.currentTrack?.id == track.id && player.isPlaying,
                            isFavorite: favoriteTrackIds.contains(track.id),
                            isDownloading: downloadingTrackIds.contains(track.id),
                            isDownloaded: downloadedTrackIds.contains(track.id),
                            showRemoveFromAlbum: albumContext != nil,
                            onTap: {
                                HapticFeedback.light()
                                if player.currentTrack?.id == track.id {
                                    player.togglePlayPause()
                                } else {
                                    player.playQueue(list, startAt: idx)
                                }
                            },
                            onToggleFavorite: { toggleFavorite(track.id) },
                            onDownload: { Task { await downloadTrack(track) } },
                            onAddToAlbum: { albumTargetTrack = track },
                            onRemoveFromAlbum: {
                                if let albumContext {
                                    removeTrack(track.id, fromAlbum: albumContext.id)
                                }
                            },
                            onChangeCover: {
                                coverPickerTargetTrack = track
                                showCoverPhotosPicker = true
                            },
                            onDeleteLocal: track.isLocalTrim ? {
                                LocalMusicLibraryStore.deleteLocalTrack(id: track.id)
                                tracks.removeAll { $0.id == track.id }
                                downloadedTrackIds.remove(track.id)
                            } : nil
                        )
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 2)
            .padding(.bottom, 96)
        }
        .refreshable { await loadLibrary() }
    }

    private func collectionHeader(
        title: String,
        subtitle: String,
        enabled: Bool,
        onPlayAll: @escaping () -> Void,
        onShuffle: @escaping () -> Void
    ) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.subheadline.bold())
                    .foregroundColor(AppPalette.textPrimary)
                Text(subtitle)
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
            Spacer()
            Button(action: onShuffle) {
                Image(systemName: "shuffle")
                    .font(.caption.bold())
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 34, height: 34)
                    .background(AppPalette.surface)
                    .clipShape(Circle())
                    .overlay(Circle().stroke(AppPalette.border, lineWidth: 0.6))
            }
            .disabled(!enabled)
            Button(action: onPlayAll) {
                Label("Phát", systemImage: "play.fill")
                    .font(.caption.bold())
                    .foregroundColor(.white)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(enabled ? MeyinAccent.heart : MeyinAccent.heart.opacity(0.4))
                    .clipShape(Capsule())
            }
            .disabled(!enabled)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 4)
    }

    private var createAlbumCtaCard: some View {
        Button {
            HapticFeedback.light()
            newAlbumName = ""
            showCreateAlbumAlert = true
        } label: {
            HStack(spacing: 10) {
                ZStack {
                    Circle()
                        .fill(MeyinAccent.heart.opacity(0.16))
                        .frame(width: 40, height: 40)
                    Image(systemName: "plus")
                        .font(.system(size: 17, weight: .bold))
                        .foregroundColor(MeyinAccent.heart)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text("Tạo album mới")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                    Text("Gom các bài hát yêu thích của riêng bạn")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                }
                Spacer()
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(AppPalette.border, lineWidth: 0.6))
        }
        .buttonStyle(.plain)
    }

    private func albumRowCard(_ album: PersonalMusicAlbum) -> some View {
        HStack(spacing: 12) {
            ZStack {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(AppPalette.surfaceElevated)
                    .frame(width: 48, height: 48)
                Image(systemName: "opticaldisc.fill")
                    .font(.system(size: 22))
                    .foregroundColor(MeyinAccent.heart)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(album.name)
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                Text("\(album.trackIds.count) bài hát")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
            Spacer()
            Menu {
                Button("Đổi tên") {
                    renameAlbumName = album.name
                    renamingAlbum = album
                }
                Button("Xóa album", role: .destructive) {
                    deleteAlbum(album.id)
                }
            } label: {
                Image(systemName: "ellipsis")
                    .rotationEffect(.degrees(90))
                    .foregroundColor(AppPalette.textSecondary)
                    .frame(width: 32, height: 32)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(AppPalette.border, lineWidth: 0.6))
        .contentShape(Rectangle())
        .onTapGesture {
            HapticFeedback.light()
            selectedAlbumId = album.id
        }
    }

    private func albumDetailHeader(album: PersonalMusicAlbum, tracks: [DozMusicTrack]) -> some View {
        HStack(spacing: 10) {
            Button {
                selectedAlbumId = nil
            } label: {
                Image(systemName: "chevron.left")
                    .font(.subheadline.bold())
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 32, height: 32)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(album.name)
                    .font(.subheadline.bold())
                    .foregroundColor(AppPalette.textPrimary)
                Text("\(tracks.count) bài hát")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
            Spacer()
            Button {
                player.playQueue(tracks.shuffled(), startAt: 0)
            } label: {
                Image(systemName: "shuffle")
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 34, height: 34)
            }
            .disabled(tracks.isEmpty)
            Button {
                player.playQueue(tracks, startAt: 0)
            } label: {
                Label("Phát", systemImage: "play.fill")
                    .font(.caption.bold())
                    .foregroundColor(.white)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 7)
                    .background(tracks.isEmpty ? MeyinAccent.heart.opacity(0.4) : MeyinAccent.heart)
                    .clipShape(Capsule())
            }
            .disabled(tracks.isEmpty)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 4)
    }

    // MARK: - Dialogs, Alerts & Full Player Sheet

    @ViewBuilder
    private var sleepTimerDialogButtons: some View {
        Button("15 phút") { player.setSleepTimerMinutes(15); showToast("Hẹn giờ tắt nhạc sau 15 phút") }
        Button("30 phút") { player.setSleepTimerMinutes(30); showToast("Hẹn giờ tắt nhạc sau 30 phút") }
        Button("60 phút") { player.setSleepTimerMinutes(60); showToast("Hẹn giờ tắt nhạc sau 60 phút") }
        Button("Hết bài hiện tại") { player.setSleepTimerEndOfTrack(); showToast("Sẽ tạm dừng khi hết bài") }
        if player.isSleepTimerActive {
            Button("Hủy hẹn giờ", role: .destructive) { player.cancelSleepTimer(); showToast("Đã hủy hẹn giờ") }
        }
        Button("Đóng", role: .cancel) {}
    }

    @ViewBuilder
    private var qualityDialogButtons: some View {
        ForEach(MeyinAudioQualityOption.allCases) { opt in
            Button(opt.label) {
                player.setAudioQuality(opt)
                showToast("Đã chọn: \(opt.label)")
            }
        }
        Button("Đóng", role: .cancel) {}
    }

    @ViewBuilder
    private var createAlbumAlertFields: some View {
        TextField("Tên album", text: $newAlbumName)
        Button("Hủy", role: .cancel) {}
        Button("Tạo") {
            let trimmed = newAlbumName.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { return }
            let alb = PersonalMusicAlbum(
                id: UUID().uuidString,
                name: trimmed,
                coverUrl: nil,
                trackIds: [],
                createdAtMs: EngineManager.currentEpochMs()
            )
            personalAlbums.insert(alb, at: 0)
            LocalMusicLibraryStore.savePersonalAlbums(personalAlbums)
            showToast("Đã tạo album \"\(trimmed)\"")
        }
    }

    @ViewBuilder
    private var renameAlbumAlertFields: some View {
        TextField("Tên mới", text: $renameAlbumName)
        Button("Hủy", role: .cancel) { renamingAlbum = nil }
        Button("Lưu") {
            let trimmed = renameAlbumName.trimmingCharacters(in: .whitespacesAndNewlines)
            guard let target = renamingAlbum, !trimmed.isEmpty else { return }
            personalAlbums = personalAlbums.map { item in
                guard item.id == target.id else { return item }
                var copy = item
                copy.name = trimmed
                return copy
            }
            LocalMusicLibraryStore.savePersonalAlbums(personalAlbums)
            renamingAlbum = nil
        }
    }

    @ViewBuilder
    private var fullPlayerSheetContent: some View {
        MusicFullPlayerSheet(
            isFavorite: player.currentTrack.map { favoriteTrackIds.contains($0.id) } ?? false,
            onToggleFavorite: {
                if let id = player.currentTrack?.id { toggleFavorite(id) }
            },
            onAddToAlbum: {
                if let current = player.currentTrack {
                    showFullPlayerSheet = false
                    albumTargetTrack = current
                }
            },
            onOpenEq: {
                showFullPlayerSheet = false
                showEqualizerSheet = true
            },
            onOpenSleepTimer: {
                showFullPlayerSheet = false
                showSleepTimerDialog = true
            },
            onPlayDefaultFirst: {
                let source = filteredTracks.isEmpty ? tracks : filteredTracks
                if !source.isEmpty { player.playQueue(source, startAt: 0) }
            },
            onChangeCover: {
                if let current = player.currentTrack {
                    showFullPlayerSheet = false
                    coverPickerTargetTrack = current
                    showCoverPhotosPicker = true
                }
            }
        )
        .presentationDetents([.fraction(0.76), .large])
        .presentationDragIndicator(.visible)
    }

    private func toastOverlay(_ text: String) -> some View {
        Text(verbatim: text)
            .font(.caption.weight(.semibold))
            .foregroundColor(.white)
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .background(Color.black.opacity(0.82))
            .clipShape(Capsule())
            .padding(.bottom, 86)
            .transition(.opacity)
            .task(id: text) {
                try? await Task.sleep(nanoseconds: 2_200_000_000)
                if noticeToast == text { noticeToast = nil }
            }
    }

    // MARK: - Actions & Networking

    private func showToast(_ message: String) {
        withAnimation(.easeInOut(duration: 0.2)) { noticeToast = message }
    }

    private func toggleFavorite(_ trackId: String) {
        HapticFeedback.light()
        if favoriteTrackIds.contains(trackId) {
            favoriteTrackIds.remove(trackId)
        } else {
            favoriteTrackIds.insert(trackId)
        }
        LocalMusicLibraryStore.saveFavoriteTrackIds(favoriteTrackIds)
    }

    private func saveTrackAlbumMembership(trackId: String, selectedAlbumIds: Set<String>) {
        personalAlbums = personalAlbums.map { album in
            var copy = album
            if selectedAlbumIds.contains(album.id) {
                if !copy.trackIds.contains(trackId) { copy.trackIds.append(trackId) }
            } else {
                copy.trackIds.removeAll { $0 == trackId }
            }
            return copy
        }
        LocalMusicLibraryStore.savePersonalAlbums(personalAlbums)
        showToast("Đã cập nhật album")
    }

    private func removeTrack(_ trackId: String, fromAlbum albumId: String) {
        personalAlbums = personalAlbums.map { album in
            guard album.id == albumId else { return album }
            var copy = album
            copy.trackIds.removeAll { $0 == trackId }
            return copy
        }
        LocalMusicLibraryStore.savePersonalAlbums(personalAlbums)
        showToast("Đã xóa bài hát khỏi album")
    }

    private func deleteAlbum(_ albumId: String) {
        personalAlbums.removeAll { $0.id == albumId }
        if selectedAlbumId == albumId { selectedAlbumId = nil }
        LocalMusicLibraryStore.savePersonalAlbums(personalAlbums)
        showToast("Đã xóa album")
    }

    private func downloadTrack(_ track: DozMusicTrack) async {
        guard !downloadingTrackIds.contains(track.id) else { return }
        if downloadedTrackIds.contains(track.id) {
            showToast("Đã tải sẵn trên máy")
            return
        }
        downloadingTrackIds.insert(track.id)
        defer { downloadingTrackIds.remove(track.id) }

        do {
            let dest = LocalMusicLibraryStore.downloadedFileUrl(for: track)
            if let localPath = track.localFilePath, FileManager.default.fileExists(atPath: localPath) {
                downloadedTrackIds.insert(track.id)
                showToast("Đã có trên thiết bị")
                return
            }
            guard let req = engineManager.buildMediaRequestHeaders(for: track.streamPath) else {
                throw NSError(domain: "MeyinMusic", code: -1, userInfo: [NSLocalizedDescriptionKey: "URL không hợp lệ"])
            }
            var urlRequest = URLRequest(url: req.url)
            req.headers.forEach { urlRequest.setValue($1, forHTTPHeaderField: $0) }
            let (data, resp) = try await URLSession.shared.data(for: urlRequest)
            guard let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode), !data.isEmpty else {
                throw NSError(domain: "MeyinMusic", code: -1, userInfo: [NSLocalizedDescriptionKey: "Tải xuống thất bại"])
            }
            try data.write(to: dest, options: Data.WritingOptions.atomic)
            downloadedTrackIds.insert(track.id)
            HapticFeedback.success()
            showToast("Đã tải xuống \"\(track.title)\"")
        } catch {
            HapticFeedback.error()
            showToast("Tải xuống thất bại")
        }
    }

    private func importAudioFromDevice(url: URL) async {
        let ext = url.pathExtension.isEmpty ? "m4a" : url.pathExtension
        let id = "local_\(UUID().uuidString.prefix(12))"
        let dest = LocalMusicLibraryStore.studioDirectory().appendingPathComponent("\(id).\(ext)")
        do {
            let fileSize: Int64 = try await Task.detached(priority: .userInitiated) {
                let accessed = url.startAccessingSecurityScopedResource()
                defer { if accessed { url.stopAccessingSecurityScopedResource() } }
                try? FileManager.default.removeItem(at: dest)
                try FileManager.default.copyItem(at: url, to: dest)
                return ((try? FileManager.default.attributesOfItem(atPath: dest.path)[.size]) as? NSNumber)?.int64Value ?? 0
            }.value
            let asset = AVURLAsset(url: dest)
            var durMs: Int64 = 0
            if let cmDuration = try? await asset.load(.duration), cmDuration.isNumeric {
                let durSecs = CMTimeGetSeconds(cmDuration)
                if durSecs.isFinite && durSecs > 0 {
                    durMs = Int64(durSecs * 1000)
                }
            }
            let title = url.deletingPathExtension().lastPathComponent
            let imported = DozMusicTrack(
                id: id,
                title: title.isEmpty ? "Âm thanh đã nhập" : title,
                artist: "Meyin Studio",
                genre: "Cá nhân",
                durationMs: durMs,
                streamPath: "",
                artworkUrl: nil,
                localFilePath: dest.path,
                isLocalTrim: true,
                formatLabel: ext.uppercased(),
                sizeBytes: fileSize
            )
            await Task.detached(priority: .utility) {
                LocalMusicLibraryStore.addLocalTrack(imported)
            }.value
            tracks.removeAll { $0.id == imported.id }
            tracks.insert(imported, at: 0)
            downloadedTrackIds.insert(imported.id)
            player.playQueue(tracks, startAt: 0)
            showToast("Đã thêm \"\(imported.title)\"")
        } catch {
            showToast("Không thể thêm file nhạc")
        }
    }

    private func saveTrackCover(for track: DozMusicTrack, jpegData: Data, croppedImage: UIImage) async {
        guard !isSavingTrackCover, !jpegData.isEmpty else { return }
        isSavingTrackCover = true
        defer { isSavingTrackCover = false }

        let localUri = LocalMusicLibraryStore.saveTrackCoverOverride(trackId: track.id, imageData: jpegData)
        var effectiveArtworkUrl = localUri ?? track.artworkUrl
        if !track.isLocalTrim, let engine = engineManager.engine {
            if let remoteArtworkUrl = try? await engine.uploadMusicCoverBytes(
                trackId: track.id,
                imageBytes: jpegData
            ), !remoteArtworkUrl.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                effectiveArtworkUrl = remoteArtworkUrl
                LocalMusicLibraryStore.setTrackCoverOverrideUrl(trackId: track.id, artworkUrl: remoteArtworkUrl)
            }
        }
        for idx in tracks.indices where tracks[idx].id == track.id {
            let old = tracks[idx]
            tracks[idx] = DozMusicTrack(
                id: old.id, title: old.title, artist: old.artist, genre: old.genre,
                durationMs: old.durationMs, streamPath: old.streamPath, artworkUrl: effectiveArtworkUrl,
                localFilePath: old.localFilePath, isLocalTrim: old.isLocalTrim,
                formatLabel: old.formatLabel, sizeBytes: old.sizeBytes
            )
        }
        player.updateTrackArtwork(trackId: track.id, artworkUrl: effectiveArtworkUrl, image: croppedImage)
        pendingCoverCrop = nil
        HapticFeedback.success()
        showToast("Đã cập nhật ảnh bìa bài nhạc")
    }

    private func loadLibrary() async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        let overrides = LocalMusicLibraryStore.loadTrackCoverOverrides()
        let local = LocalMusicLibraryStore.loadLocalTracks().map { track -> DozMusicTrack in
            guard let art = overrides[track.id], !art.isEmpty else { return track }
            return DozMusicTrack(
                id: track.id, title: track.title, artist: track.artist, genre: track.genre,
                durationMs: track.durationMs, streamPath: track.streamPath, artworkUrl: art,
                localFilePath: track.localFilePath, isLocalTrim: track.isLocalTrim,
                formatLabel: track.formatLabel, sizeBytes: track.sizeBytes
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
                    let durMs = (item["duration_ms"] as? NSNumber)?.int64Value ?? 30_000
                    let sizeBytes = (item["size_bytes"] as? NSNumber)?.int64Value
                        ?? (item["file_size"] as? NSNumber)?.int64Value ?? 0
                    let rawFormat = (item["format"] as? String)
                        ?? (item["mime_type"] as? String).flatMap { mime -> String? in
                            if mime.contains("m4a") || mime.contains("mp4") || mime.contains("aac") { return "M4A" }
                            if mime.contains("flac") { return "FLAC" }
                            if mime.contains("wav") { return "WAV" }
                            if mime.contains("ogg") { return "OGG" }
                            return "MP3"
                        } ?? "MP3"
                    let serverArt = (item["artwork_url"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
                    let effectiveArt = (serverArt?.isEmpty == false ? serverArt : nil) ?? overrides[id]
                    remote.append(
                        DozMusicTrack(
                            id: id,
                            title: title,
                            artist: (artist?.isEmpty == false ? artist! : "Nhạc nền"),
                            genre: (genre?.isEmpty == false ? genre! : "Meyin"),
                            durationMs: durMs,
                            streamPath: "/api/v1/music/stream/\(id)",
                            artworkUrl: effectiveArt,
                            localFilePath: nil,
                            isLocalTrim: false,
                            formatLabel: rawFormat.uppercased(),
                            sizeBytes: sizeBytes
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
        downloadedTrackIds = LocalMusicLibraryStore.findDownloadedTrackIds(among: combined)
    }

    private func copySecurityScopedToTemp(url: URL, prefix: String) -> URL? {
        let accessed = url.startAccessingSecurityScopedResource()
        defer { if accessed { url.stopAccessingSecurityScopedResource() } }
        let ext = url.pathExtension.isEmpty ? "m4a" : url.pathExtension
        let dest = FileManager.default.temporaryDirectory
            .appendingPathComponent("\(prefix)\(UUID().uuidString).\(ext)")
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
        let fileName = url.lastPathComponent
        guard url.standardizedFileURL.path.hasPrefix(tmpRoot),
              fileName.hasPrefix("studio_vid_") || fileName.hasPrefix("studio_aud_") else { return }
        try? FileManager.default.removeItem(at: url)
    }

    private func cleanupStudioTempFiles() {
        let tmpDir = FileManager.default.temporaryDirectory
        guard let files = try? FileManager.default.contentsOfDirectory(
            at: tmpDir, includingPropertiesForKeys: nil, options: [.skipsHiddenFiles]
        ) else { return }
        for f in files where f.lastPathComponent.hasPrefix("studio_vid_") || f.lastPathComponent.hasPrefix("studio_aud_") {
            try? FileManager.default.removeItem(at: f)
        }
    }
}

// MARK: - Track Row Card

private struct MusicTrackRowCard: View {
    @ObservedObject private var player = DozMediaPlayerManager.shared

    let index: Int
    let track: DozMusicTrack
    let isCurrent: Bool
    let isPlaying: Bool
    let isFavorite: Bool
    let isDownloading: Bool
    let isDownloaded: Bool
    let showRemoveFromAlbum: Bool
    let onTap: () -> Void
    let onToggleFavorite: () -> Void
    let onDownload: () -> Void
    let onAddToAlbum: () -> Void
    let onRemoveFromAlbum: () -> Void
    let onChangeCover: () -> Void
    let onDeleteLocal: (() -> Void)?

    var body: some View {
        HStack(spacing: 12) {
            leadingBadge

            VStack(alignment: .leading, spacing: 2) {
                Text(track.title)
                    .font(.subheadline.weight(isCurrent ? .bold : .medium))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                Text(verbatim: track.metadataLine)
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            Button(action: onToggleFavorite) {
                Image(systemName: isFavorite ? "heart.fill" : "heart")
                    .font(.system(size: 16))
                    .foregroundColor(isFavorite ? MeyinAccent.heart : AppPalette.textSecondary)
                    .frame(width: 32, height: 32)
            }
            .buttonStyle(.plain)

            Button(action: onDownload) {
                if isDownloading {
                    ProgressView().scaleEffect(0.75).frame(width: 32, height: 32)
                } else {
                    Image(systemName: isDownloaded ? "checkmark" : "arrow.down.to.line")
                        .font(.system(size: 15, weight: .medium))
                        .foregroundColor(isDownloaded ? AppPalette.primary : AppPalette.textSecondary)
                        .frame(width: 32, height: 32)
                }
            }
            .buttonStyle(.plain)
            .disabled(isDownloading)

            Menu {
                Button(action: onAddToAlbum) {
                    Label("Thêm vào album", systemImage: "text.badge.plus")
                }
                if showRemoveFromAlbum {
                    Button(role: .destructive, action: onRemoveFromAlbum) {
                        Label("Xóa khỏi album", systemImage: "minus.circle")
                    }
                }
                Button(action: onChangeCover) {
                    Label("Đổi ảnh bìa bài nhạc", systemImage: "photo")
                }
                if let onDeleteLocal {
                    Divider()
                    Button(role: .destructive, action: onDeleteLocal) {
                        Label("Xóa khỏi máy", systemImage: "trash")
                    }
                }
            } label: {
                Image(systemName: "ellipsis")
                    .rotationEffect(.degrees(90))
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundColor(AppPalette.textSecondary)
                    .frame(width: 28, height: 32)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(isCurrent ? AppPalette.surfaceElevated : AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(isCurrent ? MeyinAccent.heart.opacity(0.72) : AppPalette.border.opacity(0.55), lineWidth: isCurrent ? 1.0 : 0.6)
        )
        .contentShape(Rectangle())
        .onTapGesture(perform: onTap)
    }

    @ViewBuilder
    private var leadingBadge: some View {
        let cleanArt = track.artworkUrl?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        ZStack {
            if isCurrent, let liveImg = player.currentArtworkImage {
                Image(uiImage: liveImg)
                    .resizable()
                    .scaledToFill()
                    .frame(width: 46, height: 46)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(Color.black.opacity(0.45))
                    .frame(width: 46, height: 46)
                Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                    .foregroundColor(.white)
                    .font(.system(size: 16, weight: .bold))
            } else if !cleanArt.isEmpty {
                ProtectedAsyncImage(urlOrPath: cleanArt, contentMode: .fill)
                    .frame(width: 46, height: 46)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                if isCurrent {
                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                        .fill(Color.black.opacity(0.45))
                        .frame(width: 46, height: 46)
                    Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                        .foregroundColor(.white)
                        .font(.system(size: 16, weight: .bold))
                }
            } else if isCurrent {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(MeyinAccent.heart)
                    .frame(width: 46, height: 46)
                Image(systemName: isPlaying ? "pause.fill" : "play.fill")
                    .foregroundColor(.white)
                    .font(.system(size: 16, weight: .bold))
            } else {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(AppPalette.surfaceElevated)
                    .frame(width: 46, height: 46)
                Text("\(index)")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textSecondary)
            }
        }
        .frame(width: 46, height: 46)
    }
}

// MARK: - Bottom Floating Mini-Player Bar (Đồng bộ Android `CompactNowPlayingCard`)

private struct MusicCompactMiniPlayerBar: View {
    @ObservedObject private var player = DozMediaPlayerManager.shared

    let onOpenFullPlayer: () -> Void
    let onOpenEq: () -> Void
    let onPlayFirstTrack: () -> Void

    var body: some View {
        let progress: CGFloat = player.durationMs > 0
            ? min(1, max(0, CGFloat(player.currentPositionMs) / CGFloat(player.durationMs)))
            : 0
        let titleText = player.currentTrack?.title ?? "Chưa phát bài hát"
        let subText: String = {
            guard player.isActive else { return "Chạm để mở trình phát" }
            let pos = DozMusicTrack.formatDuration(ms: player.currentPositionMs)
            let dur = player.durationMs > 0 ? DozMusicTrack.formatDuration(ms: player.durationMs) : "0:00"
            return "\(pos) / \(dur)"
        }()

        VStack(spacing: 0) {
            HStack(spacing: 10) {
                discThumbnail

                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: titleText)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)
                    Text(verbatim: subText)
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                Button(action: onOpenEq) {
                    Image(systemName: "waveform")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundColor(AppPalette.textPrimary)
                        .frame(width: 34, height: 34)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Bộ chỉnh âm EQ")

                Button {
                    HapticFeedback.light()
                    if player.isActive {
                        player.togglePlayPause()
                    } else {
                        onPlayFirstTrack()
                    }
                } label: {
                    ZStack {
                        Circle()
                            .fill(MeyinAccent.heart)
                            .frame(width: 38, height: 38)
                        Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                            .font(.system(size: 15, weight: .bold))
                            .foregroundColor(.white)
                    }
                }
                .buttonStyle(.plain)

                Button {
                    HapticFeedback.light()
                    player.nextTrack()
                } label: {
                    Image(systemName: "forward.end.fill")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundColor(player.isActive ? AppPalette.textPrimary : AppPalette.textSecondary.opacity(0.45))
                        .frame(width: 34, height: 34)
                }
                .buttonStyle(.plain)
                .disabled(!player.isActive)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 8)

            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Rectangle().fill(AppPalette.surfaceElevated)
                    Rectangle().fill(MeyinAccent.heart)
                        .frame(width: geo.size.width * progress)
                }
            }
            .frame(height: 2.5)
        }
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(AppPalette.border.opacity(0.8), lineWidth: 0.8)
        )
        .shadow(color: Color.black.opacity(0.08), radius: 10, y: 3)
        .padding(.horizontal, 12)
        .padding(.bottom, 8)
        .contentShape(Rectangle())
        .onTapGesture(perform: onOpenFullPlayer)
    }

    @ViewBuilder
    private var discThumbnail: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .fill(AppPalette.surfaceElevated)
                .frame(width: 46, height: 46)
            if let liveImg = player.currentArtworkImage {
                Image(uiImage: liveImg)
                    .resizable()
                    .scaledToFill()
                    .frame(width: 46, height: 46)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            } else if let artUrl = player.currentTrack?.artworkUrl, !artUrl.isEmpty {
                ProtectedAsyncImage(urlOrPath: artUrl, contentMode: .fill)
                    .frame(width: 46, height: 46)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            } else {
                Image(systemName: "opticaldisc.fill")
                    .font(.system(size: 22))
                    .foregroundColor(AppPalette.textSecondary)
            }
        }
        .frame(width: 46, height: 46)
    }
}

// MARK: - Full Player Modal Sheet

private struct MusicFullPlayerSheet: View {
    @ObservedObject private var player = DozMediaPlayerManager.shared

    let isFavorite: Bool
    let onToggleFavorite: () -> Void
    let onAddToAlbum: () -> Void
    let onOpenEq: () -> Void
    let onOpenSleepTimer: () -> Void
    let onPlayDefaultFirst: () -> Void
    let onChangeCover: () -> Void

    @State private var isDragging: Bool = false
    @State private var dragMs: Double = 0

    var body: some View {
        let total = max(1.0, Double(player.durationMs))
        let displayMs = isDragging ? dragMs : Double(player.currentPositionMs)
        let current = min(total, max(0, displayMs))

        VStack(spacing: 16) {
            artworkHero
            titleAndActionsRow
            badgesRow
            seekSection(current: current, total: total)
            controlsRow
        }
        .padding(.horizontal, 22)
        .padding(.vertical, 20)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppPalette.background.ignoresSafeArea())
    }

    private var artworkHero: some View {
        ZStack(alignment: .bottomTrailing) {
            Group {
                if let img = player.currentArtworkImage {
                    Image(uiImage: img).resizable().scaledToFill()
                } else if let artUrl = player.currentTrack?.artworkUrl, !artUrl.isEmpty {
                    ProtectedAsyncImage(urlOrPath: artUrl, contentMode: .fill)
                } else {
                    ZStack {
                        RoundedRectangle(cornerRadius: 24, style: .continuous).fill(AppPalette.surfaceElevated)
                        Image(systemName: "opticaldisc.fill")
                            .font(.system(size: 64))
                            .foregroundColor(AppPalette.textSecondary)
                    }
                }
            }
            .frame(width: 196, height: 196)
            .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).stroke(AppPalette.border, lineWidth: 0.8))

            if player.currentTrack != nil {
                Button(action: onChangeCover) {
                    Label("Ảnh bìa", systemImage: "photo")
                        .font(.caption2.bold())
                        .foregroundColor(.white)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(Color.black.opacity(0.72))
                        .clipShape(Capsule())
                }
                .padding(8)
            }
        }
    }

    private var titleAndActionsRow: some View {
        HStack(spacing: 8) {
            Button(action: onAddToAlbum) {
                Image(systemName: "text.badge.plus")
                    .font(.system(size: 19))
                    .foregroundColor(player.isActive ? AppPalette.textSecondary : AppPalette.textSecondary.opacity(0.4))
                    .frame(width: 36, height: 36)
            }
            .disabled(!player.isActive)

            VStack(spacing: 3) {
                Text(verbatim: player.currentTrack?.title ?? "Chưa phát bài hát")
                    .font(.title3.bold())
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                Text(verbatim: player.currentTrack?.artist ?? "Chọn một bài hát để thưởng thức")
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textSecondary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity)

            Button(action: onToggleFavorite) {
                Image(systemName: isFavorite ? "heart.fill" : "heart")
                    .font(.system(size: 19))
                    .foregroundColor(!player.isActive ? AppPalette.textSecondary.opacity(0.4) : (isFavorite ? MeyinAccent.heart : AppPalette.textSecondary))
                    .frame(width: 36, height: 36)
            }
            .disabled(!player.isActive)
        }
    }

    private var badgesRow: some View {
        HStack(spacing: 8) {
            let qualityLabel = player.currentTrack.map { "\($0.inferredFormatLabel) • ≤ 320kbps" } ?? "Tối đa 320kbps"
            Text(verbatim: qualityLabel)
                .font(.caption2.weight(.semibold))
                .foregroundColor(AppPalette.textSecondary)
                .padding(.horizontal, 10)
                .padding(.vertical, 4)
                .background(AppPalette.surfaceElevated)
                .clipShape(Capsule())

            Button(action: onOpenEq) {
                Label("EQ", systemImage: "waveform")
                    .font(.caption2.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(Capsule())
            }
            .buttonStyle(.plain)

            Button(action: onOpenSleepTimer) {
                HStack(spacing: 4) {
                    Image(systemName: "timer")
                    if let lbl = player.sleepTimerFormattedLabel {
                        Text(verbatim: lbl)
                    }
                }
                .font(.caption2.weight(.semibold))
                .foregroundColor(player.isSleepTimerActive ? MeyinAccent.heart : AppPalette.textPrimary)
                .padding(.horizontal, 10)
                .padding(.vertical, 4)
                .background(player.isSleepTimerActive ? MeyinAccent.heart.opacity(0.16) : AppPalette.surfaceElevated)
                .clipShape(Capsule())
            }
            .buttonStyle(.plain)
        }
    }

    private func seekSection(current: Double, total: Double) -> some View {
        VStack(spacing: 4) {
            Slider(
                value: Binding(
                    get: { current },
                    set: { newVal in
                        dragMs = newVal
                        if !isDragging { isDragging = true }
                    }
                ),
                in: 0...total,
                onEditingChanged: { editing in
                    if editing {
                        dragMs = Double(player.currentPositionMs)
                        isDragging = true
                    } else {
                        isDragging = false
                        player.seek(toMs: Int64(min(total, max(0, dragMs))))
                    }
                }
            )
            .tint(MeyinAccent.heart)
            .disabled(!player.isActive || player.durationMs <= 0)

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
    }

    private var controlsRow: some View {
        HStack(spacing: 24) {
            Button {
                HapticFeedback.light()
                player.isShuffleEnabled.toggle()
            } label: {
                Image(systemName: "shuffle")
                    .foregroundColor(player.isShuffleEnabled ? MeyinAccent.heart : AppPalette.textSecondary)
            }

            Button {
                HapticFeedback.light()
                player.previousTrack()
            } label: {
                Image(systemName: "backward.end.fill")
                    .font(.title2)
                    .foregroundColor(player.isActive ? AppPalette.textPrimary : AppPalette.textSecondary.opacity(0.4))
            }
            .disabled(!player.isActive)

            Button {
                HapticFeedback.light()
                if player.isActive {
                    player.togglePlayPause()
                } else {
                    onPlayDefaultFirst()
                }
            } label: {
                ZStack {
                    Circle().fill(MeyinAccent.heart).frame(width: 60, height: 60)
                    if player.isBuffering {
                        ProgressView().tint(.white)
                    } else {
                        Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                            .font(.title2.bold())
                            .foregroundColor(.white)
                    }
                }
            }

            Button {
                HapticFeedback.light()
                player.nextTrack()
            } label: {
                Image(systemName: "forward.end.fill")
                    .font(.title2)
                    .foregroundColor(player.isActive ? AppPalette.textPrimary : AppPalette.textSecondary.opacity(0.4))
            }
            .disabled(!player.isActive)

            Button {
                HapticFeedback.light()
                player.repeatMode = player.repeatMode.next
            } label: {
                Image(systemName: player.repeatMode.systemImage)
                    .foregroundColor(player.repeatMode != .off ? MeyinAccent.heart : AppPalette.textSecondary)
            }
        }
    }
}

// MARK: - Add Track To Album Sheet

private struct AddTrackToAlbumSheet: View {
    @Environment(\.dismiss) private var dismiss

    let track: DozMusicTrack
    let albums: [PersonalMusicAlbum]
    let onCreateAlbum: () -> Void
    let onSave: (Set<String>) -> Void

    @State private var selectedIds: Set<String> = []

    var body: some View {
        NavigationStack {
            List {
                Button(action: onCreateAlbum) {
                    Label("Tạo album mới", systemImage: "plus.circle.fill")
                        .foregroundColor(MeyinAccent.heart)
                }
                ForEach(albums) { album in
                    let isSelected = selectedIds.contains(album.id)
                    Button {
                        if isSelected { selectedIds.remove(album.id) } else { selectedIds.insert(album.id) }
                    } label: {
                        HStack {
                            Text(album.name).foregroundColor(AppPalette.textPrimary)
                            Spacer()
                            Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                                .foregroundColor(isSelected ? MeyinAccent.heart : AppPalette.textSecondary)
                        }
                    }
                }
            }
            .navigationTitle("Thêm vào album")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Lưu") { onSave(selectedIds) }
                }
            }
            .onAppear {
                selectedIds = Set(albums.filter { $0.trackIds.contains(track.id) }.map { $0.id })
            }
        }
        .presentationDetents([.medium])
    }
}

// MARK: - Equalizer Sheet (Minimal Calm UI + Real 5-Band AVAudioUnitEQ)

private struct AudioEqualizerSheetView: View {
    @ObservedObject private var eq = DozAudioEqualizerManager.shared
    @Environment(\.dismiss) private var dismiss

    private let presetColumns = [
        GridItem(.flexible(), spacing: 8),
        GridItem(.flexible(), spacing: 8),
        GridItem(.flexible(), spacing: 8),
    ]

    private var eqAccent: Color {
        Color(uiColor: UIColor { traits in
            traits.userInterfaceStyle == .dark
                ? UIColor(red: 196.0 / 255.0, green: 190.0 / 255.0, blue: 224.0 / 255.0, alpha: 1.0)
                : UIColor(red: 63.0 / 255.0, green: 63.0 / 255.0, blue: 70.0 / 255.0, alpha: 1.0)
        })
    }

    private var eqOnAccentText: Color {
        Color(uiColor: UIColor { traits in
            traits.userInterfaceStyle == .dark ? UIColor.black : UIColor.white
        })
    }

    var body: some View {
        VStack(spacing: 0) {
            centeredHeaderBar
            Divider().background(AppPalette.border.opacity(0.55))
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    toggleCard
                    presetGridCard
                    bandsCard
                }
                .padding(16)
            }
        }
        .background(AppPalette.background.ignoresSafeArea())
    }

    private var centeredHeaderBar: some View {
        ZStack {
            Text("Chỉnh âm thanh (EQ)")
                .font(.headline.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)
                .lineLimit(1)
                .padding(.horizontal, 72)

            HStack {
                Button("Xong") { dismiss() }
                    .font(.body.weight(.medium))
                    .foregroundColor(AppPalette.textPrimary)
                    .padding(.horizontal, 4)
                    .frame(minHeight: 36)
                Spacer()
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .background(AppPalette.surface)
    }

    private var toggleCard: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Bộ chỉnh âm (EQ)")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                Text("Áp dụng trực tiếp cho trình phát nhạc nền")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
            Spacer()
            Toggle("", isOn: $eq.isEnabled)
                .labelsHidden()
                .tint(eqAccent)
        }
        .solidCard(cornerRadius: 16, padding: 14)
    }

    private var presetGridCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Chế độ có sẵn")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)

            LazyVGrid(columns: presetColumns, spacing: 8) {
                ForEach(DozEqPreset.allCases) { preset in
                    let isSelected = eq.selectedPreset == preset
                    Button {
                        HapticFeedback.light()
                        eq.applyPreset(preset)
                    } label: {
                        Text(preset.displayName)
                            .font(.caption.weight(isSelected ? .semibold : .medium))
                            .foregroundColor(isSelected ? eqOnAccentText : AppPalette.textPrimary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                            .frame(maxWidth: .infinity)
                            .frame(height: 36)
                            .background(isSelected ? eqAccent : AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                    .buttonStyle(.meyinPress)
                }
            }
        }
        .solidCard(cornerRadius: 16, padding: 14)
    }

    private var bandsCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Dải tần (-12 đến +12 dB)")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
                Button("Đặt lại") {
                    HapticFeedback.light()
                    eq.reset()
                }
                .font(.caption.weight(.semibold))
                .foregroundColor(AppPalette.textSecondary)
            }

            ForEach(0..<DozAudioEqualizerManager.bandLabels.count, id: \.self) { idx in
                eqBandRow(index: idx)
            }
        }
        .solidCard(cornerRadius: 16, padding: 14)
    }

    private func eqBandRow(index idx: Int) -> some View {
        let val = eq.gains[idx]
        let dbText = String(format: "%+.1f dB", val)
        return VStack(spacing: 2) {
            HStack {
                Text(DozAudioEqualizerManager.bandLabels[idx])
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
                Text(verbatim: dbText)
                    .font(.caption.monospacedDigit())
                    .foregroundColor(eq.isEnabled && abs(val) > 0.05 ? AppPalette.textPrimary : AppPalette.textSecondary)
            }
            MeyinSlimSlider(
                value: Binding(
                    get: { Double(eq.gains[idx]) },
                    set: { eq.setGain(bandIndex: idx, value: Float($0)) }
                ),
                range: Double(DozAudioEqualizerManager.minGainDb)...Double(DozAudioEqualizerManager.maxGainDb),
                step: 0.5,
                activeTint: eqAccent,
                trackTint: AppPalette.border.opacity(0.75),
                centerOrigin: 0.0,
                isEnabled: eq.isEnabled
            )
        }
    }
}
