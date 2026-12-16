import PhotosUI
import SwiftUI
import UIKit

/// New post composer with `PhotosPicker` (images & video) and Rust Core streaming video upload
/// (`planVideoChunks` + `uploadVideoFromStream`).
struct CreatePostSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    var isEmbeddedInTab: Bool = false
    let onPostCreated: (FeedPostRecord) -> Void

    @State private var contentText: String = ""
    @State private var selectedPhotoItems: [PhotosPickerItem] = []
    @State private var selectedVideoItem: PhotosPickerItem?

    @State private var pickedImagesData: [Data] = []
    @State private var pickedVideoUrl: URL?
    @State private var exportQuality: VideoExportQualityPreset = .hd720

    @State private var showInAppCamera: Bool = false
    @State private var showMusicPicker: Bool = false
    @State private var selectedMusic: MusicTrackItem?
    @State private var publishAsClip: Bool = false
    @State private var editingImageIndex: Int?
    @State private var showFullScreenVideoPreview: Bool = false

    @State private var isPublishing: Bool = false
    @State private var uploadProgress: Double = 0
    @State private var statusLabel: String?
    @State private var errorMessage: String?

    var body: some View {
        Group {
            if isEmbeddedInTab {
                composerContent
            } else {
                NavigationStack {
                    composerContent
                        .navigationTitle("Tạo bài viết mới")
                        .navigationBarTitleDisplayMode(.inline)
                        .toolbar {
                            ToolbarItem(placement: .cancellationAction) {
                                Button("Hủy") { dismiss() }
                                    .disabled(isPublishing)
                            }
                        }
                }
            }
        }
    }

    private var composerContent: some View {
        ScrollView {
                VStack(spacing: 16) {
                    authorHeader
                    textEditorCard
                    mediaPickerToolbar
                    selectedMusicBanner
                    mediaPreviewArea

                    if isPublishing {
                        VStack(alignment: .leading, spacing: 8) {
                            ProgressView(value: uploadProgress, total: 1.0)
                                .tint(AppPalette.primary)
                            Text(statusLabel ?? "Đang xử lý bài viết...")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                        }
                        .solidCard()
                    }

                    if let errorMessage, !errorMessage.isEmpty {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundColor(AppPalette.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .background(AppPalette.dangerSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    Button {
                        Task { await publishPost() }
                    } label: {
                        HStack(spacing: 8) {
                            if isPublishing {
                                ProgressView()
                                    .progressViewStyle(CircularProgressViewStyle(tint: .white))
                            }
                            Text(isPublishing ? "Đang đăng..." : "Đăng bài viết")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: !canPublish))
                    .disabled(!canPublish)
                }
            .padding(18)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .onChange(of: selectedPhotoItems) { newItems in
                Task { await loadPickedImages(newItems) }
            }
            .onChange(of: selectedVideoItem) { newItem in
                Task { await loadPickedVideo(newItem) }
            }
            .fullScreenCover(isPresented: $showInAppCamera) {
                InAppCameraSheetView(
                    allowVideo: true,
                    selectedMusic: selectedMusic,
                    onMusicSelected: { track in
                        selectedMusic = track
                    }
                ) { captured in
                    errorMessage = nil
                    switch captured {
                    case .photo(let data):
                        pickedVideoUrl = nil
                        selectedVideoItem = nil
                        pickedImagesData.append(data)
                        editingImageIndex = pickedImagesData.count - 1
                    case .video(let url):
                        pickedImagesData = []
                        selectedPhotoItems = []
                        pickedVideoUrl = url
                    }
                }
            }
            .sheet(isPresented: $showMusicPicker) {
                MusicPickerSheetView(selectedTrackId: selectedMusic?.id) { track in
                    selectedMusic = track
                }
            }
            .sheet(isPresented: Binding(
                get: { editingImageIndex != nil },
                set: { if !$0 { editingImageIndex = nil } }
            )) {
                if let idx = editingImageIndex, pickedImagesData.indices.contains(idx) {
                    PhotoFilterEditorSheet(sourceImageData: pickedImagesData[idx]) { filteredData in
                        if pickedImagesData.indices.contains(idx) {
                            pickedImagesData[idx] = filteredData
                        }
                    }
                }
            }
            .fullScreenCover(isPresented: $showFullScreenVideoPreview) {
                if let url = pickedVideoUrl {
                    FullScreenVideoPlayerSheet(videoPath: url.absoluteString, title: "Xem trước video")
                        .environmentObject(engineManager)
                }
            }
    }

    private var canPublish: Bool {
        guard !isPublishing else { return false }
        let hasText = !contentText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return hasText || !pickedImagesData.isEmpty || pickedVideoUrl != nil
    }

    private var authorHeader: some View {
        let profile = engineManager.currentProfile
        let name = (profile?.displayName.isEmpty == false ? profile?.displayName : profile?.username) ?? "Bạn"
        return HStack(spacing: 10) {
            AvatarCircleView(avatarUrl: profile?.avatarUrl, displayName: name, size: 42)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 5) {
                    Text(name)
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(AppPalette.textPrimary)
                    if profile?.isVerifiedRealUser == true {
                        VerifiedRealUserStarBadge(compact: true)
                    }
                }
                Label("Công khai", systemImage: "globe.asia.australia.fill")
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
            }
            Spacer()
        }
        .solidCard(cornerRadius: 14, padding: 12)
    }

    private var textEditorCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            TextField("Bạn đang nghĩ gì?", text: $contentText, axis: .vertical)
                .lineLimit(4...10)
                .font(.body)
                .foregroundColor(AppPalette.textPrimary)
                .disabled(isPublishing)
        }
        .solidCard(cornerRadius: 14, padding: 14)
    }

    private var mediaPickerToolbar: some View {
        HStack(spacing: 10) {
            Button {
                HapticFeedback.light()
                showInAppCamera = true
            } label: {
                Label("Camera", systemImage: "camera.fill")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .background(AppPalette.surface)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75)
                    )
            }
            .disabled(isPublishing)

            PhotosPicker(
                selection: $selectedPhotoItems,
                maxSelectionCount: 6,
                matching: .images,
                photoLibrary: .shared()
            ) {
                Label("Chọn ảnh", systemImage: "photo.on.rectangle")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.primary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .background(AppPalette.surface)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75)
                    )
            }
            .disabled(isPublishing)

            PhotosPicker(
                selection: $selectedVideoItem,
                matching: .videos,
                photoLibrary: .shared()
            ) {
                Label("Video", systemImage: "video.fill")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.secondary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .background(AppPalette.surface)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75)
                    )
            }
            .disabled(isPublishing)

            Button {
                HapticFeedback.light()
                showMusicPicker = true
            } label: {
                Label("Nhạc", systemImage: "music.note")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(selectedMusic != nil ? .white : AppPalette.primary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .background(selectedMusic != nil ? AppPalette.primary : AppPalette.surface)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75)
                    )
            }
            .disabled(isPublishing)
        }
    }

    @ViewBuilder
    private var selectedMusicBanner: some View {
        if let music = selectedMusic {
            HStack(spacing: 10) {
                ZStack {
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(AppPalette.primarySoft)
                        .frame(width: 40, height: 40)
                    Image(systemName: "music.note")
                        .foregroundColor(AppPalette.primary)
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text(music.title)
                        .font(.caption.weight(.bold))
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)
                    Text(music.artist.map { "\($0) · \(music.formattedDuration)" } ?? "Kho nhạc DoffZuck · \(music.formattedDuration)")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }

                Spacer()

                Button {
                    selectedMusic = nil
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundColor(AppPalette.textSecondary)
                }
                .disabled(isPublishing)
            }
            .solidCard(cornerRadius: 14, padding: 10)
        }
    }

    @ViewBuilder
    private var mediaPreviewArea: some View {
        if let videoUrl = pickedVideoUrl {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 12) {
                    Button {
                        HapticFeedback.light()
                        showFullScreenVideoPreview = true
                    } label: {
                        ZStack {
                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                .fill(AppPalette.primarySoft)
                                .frame(width: 52, height: 52)
                            Image(systemName: "play.fill")
                                .font(.title3)
                                .foregroundColor(AppPalette.primary)
                        }
                    }
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Video đính kèm (Nén MP4 & Chunked Upload)")
                            .font(.caption.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)
                        Text(videoUrl.lastPathComponent)
                            .font(.caption2)
                            .foregroundColor(AppPalette.textSecondary)
                            .lineLimit(1)
                    }
                    Spacer()
                    Button {
                        pickedVideoUrl = nil
                        selectedVideoItem = nil
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundColor(AppPalette.textSecondary)
                    }
                    .disabled(isPublishing)
                }

                Picker("Chất lượng nén video", selection: $exportQuality) {
                    ForEach(VideoExportQualityPreset.allCases) { preset in
                        Text(preset.label).tag(preset)
                    }
                }
                .pickerStyle(.segmented)
                .disabled(isPublishing)

                Toggle("Đăng thành Video Clip (Reels)", isOn: $publishAsClip)
                    .font(.caption.weight(.semibold))
                    .tint(AppPalette.primary)
                    .disabled(isPublishing)
            }
            .solidCard(cornerRadius: 14, padding: 12)
        } else if !pickedImagesData.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                Text("Chạm vào ảnh để chỉnh bộ lọc màu CoreImage")
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(Array(pickedImagesData.enumerated()), id: \.offset) { index, imgData in
                            if let uiImg = UIImage(data: imgData) {
                                ZStack(alignment: .topTrailing) {
                                    Button {
                                        HapticFeedback.light()
                                        editingImageIndex = index
                                    } label: {
                                        ZStack(alignment: .bottomLeading) {
                                            Image(uiImage: uiImg)
                                                .resizable()
                                                .scaledToFill()
                                                .frame(width: 110, height: 110)
                                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                                            Image(systemName: "wand.and.stars")
                                                .font(.caption2.bold())
                                                .foregroundColor(.white)
                                                .padding(5)
                                                .background(Color.black.opacity(0.68))
                                                .clipShape(Circle())
                                                .padding(6)
                                        }
                                    }
                                    .buttonStyle(.plain)
                                    .disabled(isPublishing)

                                    Button {
                                        pickedImagesData.remove(at: index)
                                    } label: {
                                        Image(systemName: "xmark.circle.fill")
                                            .foregroundColor(.white)
                                            .background(Circle().fill(Color.black.opacity(0.7)))
                                    }
                                    .padding(6)
                                    .disabled(isPublishing)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // MARK: - Media Loading & Publishing

    private func loadPickedImages(_ items: [PhotosPickerItem]) async {
        guard !items.isEmpty else { return }
        pickedVideoUrl = nil
        selectedVideoItem = nil
        errorMessage = nil

        var loaded: [Data] = []
        for item in items {
            if let data = try? await item.loadTransferable(type: Data.self) {
                loaded.append(data)
            }
        }
        pickedImagesData = loaded
    }

    private func loadPickedVideo(_ item: PhotosPickerItem?) async {
        guard let item else { return }
        pickedImagesData = []
        selectedPhotoItems = []
        errorMessage = nil

        if let movie = try? await item.loadTransferable(type: PickedMovieFile.self) {
            pickedVideoUrl = movie.url
        } else {
            errorMessage = "Không thể đọc tệp video đã chọn."
        }
    }

    private func publishPost() async {
        guard let engine = engineManager.engine, canPublish else { return }
        isPublishing = true
        uploadProgress = 0.05
        errorMessage = nil
        defer { isPublishing = false }

        do {
            var uploadedImageUrls: [String] = []
            var uploadedVideoUrl: String? = nil
            var uploadedVideoThumbUrl: String? = nil

            if let videoUrl = pickedVideoUrl {
                statusLabel = "Đang nén & tối ưu video MP4 (\(exportQuality.label))..."
                let preparedUrl = (try? await NativeVideoExporter.exportStandardMp4(
                    sourceUrl: videoUrl,
                    quality: exportQuality,
                    onProgress: { p in
                        self.uploadProgress = max(0.05, min(0.32, 0.05 + p * 0.27))
                    }
                )) ?? videoUrl
                defer {
                    if preparedUrl != videoUrl {
                        try? FileManager.default.removeItem(at: preparedUrl)
                    }
                }

                statusLabel = "Đang phân tích & chia mảnh video..."
                let meta = await LocalMediaProcessor.inspectVideo(at: preparedUrl)
                let plan = try engine.planVideoChunks(totalSize: meta.fileSize, chunkSize: 2 * 1024 * 1024)
                let reader = FileVideoChunkStreamReader(fileUrl: preparedUrl)
                let listener = ClosureVideoUploadProgressListener { uploaded, total, chunkIdx, totalChunks in
                    let fraction = total > 0 ? Double(uploaded) / Double(total) : 0
                    self.uploadProgress = max(0.34, min(0.94, 0.34 + fraction * 0.60))
                    self.statusLabel = "Đang tải lên mảnh \(chunkIdx + 1)/\(max(1, totalChunks))..."
                }
                let resumeKey = "ios-post-\(preparedUrl.lastPathComponent)-\(meta.fileSize)"
                let videoRec = try await engine.uploadVideoFromStream(
                    resumeKey: resumeKey,
                    fileName: preparedUrl.lastPathComponent,
                    totalSize: plan.totalSize,
                    thumbnailBytes: meta.thumbnailData,
                    width: meta.width,
                    height: meta.height,
                    durationMs: meta.durationMs,
                    streamReader: reader,
                    progressListener: listener
                )
                uploadedVideoUrl = videoRec.videoUrl
                uploadedVideoThumbUrl = videoRec.thumbnailUrl
            } else if !pickedImagesData.isEmpty {
                let total = pickedImagesData.count
                for (index, rawData) in pickedImagesData.enumerated() {
                    statusLabel = "Đang nén & tải ảnh \(index + 1)/\(total)..."
                    let compressed = LocalMediaProcessor.compressImageForUpload(data: rawData) ?? rawData
                    let url = try await engine.uploadPostImageBytes(imageBytes: compressed)
                    uploadedImageUrls.append(url)
                    uploadProgress = Double(index + 1) / Double(total + 1)
                }
            }

            statusLabel = "Đang đăng bài viết..."
            let cleanContent = contentText.trimmingCharacters(in: .whitespacesAndNewlines)
            let resolvedKind = (uploadedVideoUrl != nil && publishAsClip) ? "clip" : "post"
            let created: FeedPostRecord

            if let music = selectedMusic {
                var body: [String: Any] = [
                    "content": cleanContent,
                    "image_urls": uploadedImageUrls,
                    "media_type": uploadedVideoUrl != nil ? "video" : (!uploadedImageUrls.isEmpty ? "image" : "text"),
                    "post_kind": resolvedKind,
                    "visibility": "PUBLIC",
                    "allow_download": false,
                    "music_id": music.id,
                    "has_music": true,
                ]
                if let uploadedVideoUrl {
                    body["video_url"] = uploadedVideoUrl
                }
                if let uploadedVideoThumbUrl {
                    body["video_thumbnail_url"] = uploadedVideoThumbUrl
                }
                let response = try await engineManager.sendSignedJsonRequest(
                    method: "POST",
                    path: "/api/v1/posts",
                    jsonObject: body
                )
                let postJson = (response["data"] as? [String: Any]) ?? response
                if let parsed = FeedPostRecord.fromApiJson(postJson) {
                    created = parsed
                } else {
                    created = try await engine.createFeedPost(
                        content: cleanContent,
                        imageUrls: uploadedImageUrls,
                        videoUrl: uploadedVideoUrl,
                        videoThumbnailUrl: uploadedVideoThumbUrl,
                        postKind: resolvedKind
                    )
                }
            } else {
                created = try await engine.createFeedPost(
                    content: cleanContent,
                    imageUrls: uploadedImageUrls,
                    videoUrl: uploadedVideoUrl,
                    videoThumbnailUrl: uploadedVideoThumbUrl,
                    postKind: resolvedKind
                )
            }

            uploadProgress = 1.0
            HapticFeedback.success()
            if isEmbeddedInTab {
                contentText = ""
                selectedPhotoItems = []
                selectedVideoItem = nil
                pickedImagesData = []
                pickedVideoUrl = nil
                selectedMusic = nil
                publishAsClip = false
                statusLabel = nil
                uploadProgress = 0
                onPostCreated(created)
            } else {
                onPostCreated(created)
                dismiss()
            }
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}
