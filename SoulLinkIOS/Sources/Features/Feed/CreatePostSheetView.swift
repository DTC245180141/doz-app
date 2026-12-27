import PhotosUI
import SwiftUI
import UIKit

/// New post composer with `PhotosPicker` (images & video) and Rust Core streaming video upload
/// (`planVideoChunks` + `uploadVideoFromStream`).
struct CreatePostSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    private static let maxImagesCount = 10

    var isEmbeddedInTab: Bool = false
    let onPostCreated: (FeedPostRecord) -> Void

    @State private var contentText: String = ""
    @State private var selectedPhotoItems: [PhotosPickerItem] = []
    @State private var selectedVideoItem: PhotosPickerItem?

    private struct PickedPostImage: Identifiable {
        let id = UUID()
        let data: Data
        let preview: UIImage
    }

    @State private var pickedImages: [PickedPostImage] = []
    @State private var pickedVideoUrl: URL?
    @State private var exportQuality: VideoExportQualityPreset = .hd720

    @State private var showInAppCamera: Bool = false
    @State private var showMusicPicker: Bool = false
    @State private var selectedMusic: MusicTrackItem?
    @State private var publishAsClip: Bool = false
    @State private var allowDownload: Bool = true
    @State private var visibility: String = "PUBLIC"
    @State private var myMarketItems: [MarketItemModel] = []
    @State private var attachedProduct: MarketItemModel?
    @State private var showProductPicker: Bool = false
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

    private var editingImagePresentedBinding: Binding<Bool> {
        Binding(
            get: { editingImageIndex != nil },
            set: { if !$0 { editingImageIndex = nil } }
        )
    }

    private var composerContent: some View {
        let base = composerScrollBody
        let withPickers = attachComposerPickersAndSheets(to: base)
        return attachComposerPreviewAndLoad(to: withPickers)
    }

    private var composerScrollBody: some View {
        ScrollView {
            VStack(spacing: 16) {
                authorHeader
                textEditorCard
                mediaPickerToolbar
                selectedMusicBanner
                mediaPreviewArea
                allowDownloadCard

                if isPublishing {
                    VStack(alignment: .leading, spacing: 8) {
                        ProgressView(value: uploadProgress, total: 1.0)
                            .tint(AppPalette.primary)
                        Text(verbatim: statusLabel ?? "Đang xử lý bài viết...")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)
                    }
                    .solidCard()
                }

                if let errorMessage, !errorMessage.isEmpty {
                    Text(verbatim: errorMessage)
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
                            MeyinLoadingView(tint: .white)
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
    }

    @MainActor
    private func attachComposerPickersAndSheets<Content: View>(to content: Content) -> some View {
        content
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
                    handleCameraCapture(captured)
                }
            }
            .sheet(isPresented: $showMusicPicker) {
                MusicPickerSheetView(selectedTrackId: selectedMusic?.id) { track in
                    selectedMusic = track
                }
            }
            .sheet(isPresented: $showProductPicker) {
                AttachedMarketProductPickerSheet(
                    items: myMarketItems,
                    selectedId: attachedProduct?.id,
                    onSelect: { item in
                        attachedProduct = item
                        showProductPicker = false
                    }
                )
            }
    }

    @MainActor
    private func attachComposerPreviewAndLoad<Content: View>(to content: Content) -> some View {
        content
            .task {
                await loadMyMarketItemsForAttach()
            }
            .sheet(isPresented: editingImagePresentedBinding) {
                if let idx = editingImageIndex, pickedImages.indices.contains(idx) {
                    PhotoFilterEditorSheet(sourceImageData: pickedImages[idx].data) { filteredData in
                        Task {
                            let preview = await Task.detached(priority: .userInitiated) {
                                UIImage(data: filteredData)
                            }.value
                            if let preview, pickedImages.indices.contains(idx) {
                                pickedImages[idx] = PickedPostImage(data: filteredData, preview: preview)
                            }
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

    private func handleCameraCapture(_ captured: InAppCapturedMedia) {
        errorMessage = nil
        switch captured {
        case .photo(let data):
            guard pickedImages.count < Self.maxImagesCount else {
                errorMessage = "Chỉ có thể đính kèm tối đa \(Self.maxImagesCount) ảnh trong 1 bài đăng."
                return
            }
            Task {
                if let preview = await Task.detached(priority: .userInitiated, operation: { UIImage(data: data) }).value {
                    pickedImages.append(PickedPostImage(data: data, preview: preview))
                    editingImageIndex = pickedImages.count - 1
                }
            }
        case .video(let url):
            pickedVideoUrl = url
        }
    }

    private func loadMyMarketItemsForAttach() async {
        if let resp = try? await engineManager.sendSignedJsonRequest(
            method: "GET",
            path: "/api/v1/market/items?mine=true&limit=30&offset=0"
        ),
           let arr = resp["data"] as? [[String: Any]] {
            let myId = engineManager.currentProfile?.id ?? ""
            myMarketItems = arr.compactMap { MarketViewModel.parseMarketItem($0, myUserId: myId) }
                .filter { $0.status.lowercased() == "active" }
        }
    }

    private var canPublish: Bool {
        guard !isPublishing else { return false }
        let hasText = !contentText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return hasText || !pickedImages.isEmpty || pickedVideoUrl != nil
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
                Menu {
                    Button { visibility = "PUBLIC" } label: {
                        Label("Công khai", systemImage: "globe.asia.australia.fill")
                    }
                    Button { visibility = "FRIENDS" } label: {
                        Label("Bạn bè", systemImage: "person.2.fill")
                    }
                    Button { visibility = "COUPLE" } label: {
                        Label("Couple", systemImage: "heart.fill")
                    }
                    Button { visibility = "PRIVATE" } label: {
                        Label("Chỉ mình tôi", systemImage: "lock.fill")
                    }
                } label: {
                    HStack(spacing: 4) {
                        Image(systemName: visibilityIcon)
                        Text(visibilityLabel)
                        Image(systemName: "chevron.down")
                            .font(.system(size: 9))
                    }
                    .font(.caption2.weight(.semibold))
                    .foregroundColor(AppPalette.primary)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .liquidGlass(cornerRadius: 12, variant: .ultraThin, shadowRadius: 4, shadowY: 1)
                }
            }
            Spacer()
            if !myMarketItems.isEmpty {
                Button {
                    HapticFeedback.light()
                    showProductPicker = true
                } label: {
                    Label(attachedProduct == nil ? "Gắn SP" : "Đã gắn SP", systemImage: "bag.fill")
                        .font(.caption2.weight(.semibold))
                        .foregroundColor(attachedProduct != nil ? .white : AppPalette.primary)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(attachedProduct != nil ? AppPalette.primary : AppPalette.primarySoft)
                        .clipShape(Capsule())
                }
            }
        }
        .solidCard(cornerRadius: 14, padding: 12)
    }

    private var visibilityIcon: String {
        switch visibility {
        case "FRIENDS": return "person.2.fill"
        case "COUPLE": return "heart.fill"
        case "PRIVATE", "ONLY_ME": return "lock.fill"
        default: return "globe.asia.australia.fill"
        }
    }

    private var visibilityLabel: String {
        switch visibility {
        case "FRIENDS": return "Bạn bè"
        case "COUPLE": return "Couple"
        case "PRIVATE", "ONLY_ME": return "Chỉ mình tôi"
        default: return "Công khai"
        }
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
                maxSelectionCount: max(1, Self.maxImagesCount - pickedImages.count),
                matching: .images,
                photoLibrary: .shared()
            ) {
                Label("Ảnh (\(pickedImages.count)/10)", systemImage: "photo.on.rectangle")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.primary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .background(AppPalette.surface)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75)
                    )
            }
            .disabled(isPublishing || pickedImages.count >= Self.maxImagesCount)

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
                    Text(music.artist.map { "\($0) · \(music.formattedDuration)" } ?? "Kho nhạc Meyin · \(music.formattedDuration)")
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

    private var effectiveAllowDownload: Bool {
        allowDownload && selectedMusic == nil
    }

    @ViewBuilder
    private var allowDownloadCard: some View {
        if pickedVideoUrl != nil || !pickedImages.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                Toggle(isOn: Binding(
                    get: { effectiveAllowDownload },
                    set: { next in
                        allowDownload = next
                    }
                )) {
                    Label("Cho phép người khác tải ảnh/video này", systemImage: "arrow.down.circle.fill")
                        .font(.subheadline.weight(.medium))
                        .foregroundColor(AppPalette.textPrimary)
                }
                .tint(AppPalette.primary)
                .disabled(isPublishing || selectedMusic != nil)

                if selectedMusic != nil {
                    Text("Bài viết có ghép nhạc bản quyền hệ thống sẽ tự động khóa tính năng tải xuống.")
                        .font(.caption2)
                        .foregroundColor(AppPalette.warning)
                }
            }
            .solidCard(cornerRadius: 14, padding: 12)
        }
    }

    @ViewBuilder
    private var mediaPreviewArea: some View {
        if pickedVideoUrl != nil || !pickedImages.isEmpty {
            VStack(spacing: 12) {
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
                                Text("Video đính kèm (1/1 · Nén MP4)")
                                    .font(.caption.weight(.bold))
                                    .foregroundColor(AppPalette.textPrimary)
                                Text(videoUrl.lastPathComponent)
                                    .font(.caption2)
                                    .foregroundColor(AppPalette.textSecondary)
                                    .lineLimit(1)
                            }
                            Spacer()
                            Button {
                                cleanupTempVideo(at: pickedVideoUrl)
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

                        if pickedImages.isEmpty {
                            Toggle("Đăng thành Video Clip (Reels)", isOn: $publishAsClip)
                                .font(.caption.weight(.semibold))
                                .tint(AppPalette.primary)
                                .disabled(isPublishing)
                        } else {
                            Text("Bài viết kết hợp video và ảnh sẽ được đăng ở dạng bài viết bảng tin.")
                                .font(.caption2)
                                .foregroundColor(AppPalette.textSecondary)
                        }
                    }
                    .solidCard(cornerRadius: 14, padding: 12)
                }

                if !pickedImages.isEmpty {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text("Ảnh đính kèm (\(pickedImages.count)/10)")
                                .font(.caption.weight(.bold))
                                .foregroundColor(AppPalette.textPrimary)
                            Spacer()
                            Text("Chạm ảnh để chỉnh bộ lọc")
                                .font(.caption2)
                                .foregroundColor(AppPalette.textSecondary)
                        }

                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 10) {
                                ForEach(Array(pickedImages.enumerated()), id: \.element.id) { index, item in
                                    ZStack(alignment: .topTrailing) {
                                        Button {
                                            HapticFeedback.light()
                                            editingImageIndex = index
                                        } label: {
                                            ZStack(alignment: .bottomLeading) {
                                                Image(uiImage: item.preview)
                                                    .resizable()
                                                    .scaledToFill()
                                                    .frame(width: 104, height: 104)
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
                                            HapticFeedback.light()
                                            pickedImages.removeAll { $0.id == item.id }
                                        } label: {
                                            Image(systemName: "xmark.circle.fill")
                                                .foregroundColor(.white)
                                                .background(Circle().fill(Color.black.opacity(0.72)))
                                        }
                                        .padding(6)
                                        .disabled(isPublishing)
                                    }
                                }
                            }
                        }
                    }
                    .solidCard(cornerRadius: 14, padding: 12)
                }
            }
        }
    }

    // MARK: - Media Loading & Publishing

    private func loadPickedImages(_ items: [PhotosPickerItem]) async {
        guard !items.isEmpty else { return }
        errorMessage = nil

        var combined = pickedImages
        for item in items {
            if combined.count >= Self.maxImagesCount { break }
            if let data = try? await item.loadTransferable(type: Data.self) {
                let preview = await Task.detached(priority: .userInitiated) {
                    UIImage(data: data)
                }.value
                if let preview {
                    combined.append(PickedPostImage(data: data, preview: preview))
                }
            }
        }
        pickedImages = Array(combined.prefix(Self.maxImagesCount))
        selectedPhotoItems = []
    }

    private func loadPickedVideo(_ item: PhotosPickerItem?) async {
        guard let item else { return }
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

            let hasVideo = pickedVideoUrl != nil
            let hasImages = !pickedImages.isEmpty

            if let videoUrl = pickedVideoUrl {
                statusLabel = "Đang nén & tối ưu video MP4 (\(exportQuality.label))..."
                let preparedUrl = (try? await NativeVideoExporter.exportStandardMp4(
                    sourceUrl: videoUrl,
                    quality: exportQuality,
                    onProgress: { p in
                        let cap = hasImages ? 0.25 : 0.32
                        self.uploadProgress = max(0.05, min(cap, 0.05 + p * (cap - 0.05)))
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
                    let upper = hasImages ? 0.72 : 0.94
                    self.uploadProgress = max(0.28, min(upper, 0.28 + fraction * (upper - 0.28)))
                    self.statusLabel = "Đang tải video mảnh \(chunkIdx + 1)/\(max(1, totalChunks))..."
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
            }

            if !pickedImages.isEmpty {
                let imagesToUpload = Array(pickedImages.prefix(Self.maxImagesCount))
                let total = imagesToUpload.count
                let baseProg = hasVideo ? 0.74 : 0.08
                let spanProg = hasVideo ? 0.20 : 0.84
                for (index, item) in imagesToUpload.enumerated() {
                    statusLabel = "Đang nén & tải ảnh \(index + 1)/\(total)..."
                    let rawData = item.data
                    let compressed = await Task.detached(priority: .userInitiated) {
                        LocalMediaProcessor.compressImageForUpload(data: rawData)
                    }.value ?? rawData
                    let url = try await engine.uploadPostImageBytes(imageBytes: compressed)
                    uploadedImageUrls.append(url)
                    uploadProgress = baseProg + (Double(index + 1) / Double(total)) * spanProg
                }
            }

            statusLabel = "Đang đăng bài viết..."
            let cleanContent = contentText.trimmingCharacters(in: .whitespacesAndNewlines)
            let resolvedKind = (uploadedVideoUrl != nil && uploadedImageUrls.isEmpty && publishAsClip) ? "clip" : "post"
            let finalAllowDownload = effectiveAllowDownload

            var body: [String: Any] = [
                "content": cleanContent,
                "image_urls": uploadedImageUrls,
                "media_type": uploadedVideoUrl != nil ? "video" : (!uploadedImageUrls.isEmpty ? "image" : "text"),
                "post_kind": resolvedKind,
                "visibility": visibility,
                "allow_download": finalAllowDownload,
            ]
            if let attachedProduct {
                body["attached_product_id"] = attachedProduct.id
            }
            if let uploadedVideoUrl {
                body["video_url"] = uploadedVideoUrl
            }
            if let uploadedVideoThumbUrl {
                body["video_thumbnail_url"] = uploadedVideoThumbUrl
            }
            if let music = selectedMusic {
                body["music_id"] = music.id
                body["has_music"] = true
            } else {
                body["has_music"] = false
            }

            let response = try await engineManager.sendSignedJsonRequest(
                method: "POST",
                path: "/api/v1/posts",
                jsonObject: body
            )
            let postJson = (response["data"] as? [String: Any]) ?? response
            let created: FeedPostRecord
            if let parsed = FeedPostRecord.fromApiJson(postJson) {
                created = parsed
            } else {
                let me = engineManager.currentProfile
                created = FeedPostRecord(
                    id: (postJson["id"] as? String) ?? UUID().uuidString,
                    authorId: me?.id ?? "",
                    authorUsername: engineManager.publicHandle.isEmpty ? (me?.username ?? "") : engineManager.publicHandle,
                    authorDisplayName: me?.displayName ?? "",
                    authorAvatarUrl: me?.avatarUrl,
                    authorIsVerifiedRealUser: me?.isVerifiedRealUser ?? false,
                    content: cleanContent,
                    imageUrls: uploadedImageUrls,
                    videoUrl: uploadedVideoUrl,
                    videoThumbnailUrl: uploadedVideoThumbUrl,
                    thumbnailUrl: uploadedVideoThumbUrl,
                    videoThumbnailMediaId: nil,
                    mediaType: uploadedVideoUrl != nil ? "video" : (!uploadedImageUrls.isEmpty ? "image" : "text"),
                    postKind: resolvedKind,
                    visibility: visibility,
                    likesCount: 0,
                    commentsCount: 0,
                    isLiked: false,
                    isBookmarked: false,
                    allowDownload: finalAllowDownload,
                    musicId: selectedMusic?.id,
                    hasMusic: selectedMusic != nil,
                    attachedProductId: attachedProduct?.id,
                    attachedProduct: attachedProduct.map {
                        AttachedProductSummaryRecord(
                            id: $0.id,
                            title: $0.title,
                            price: $0.price,
                            thumbnailUrl: $0.mediaUrls.first
                        )
                    },
                    createdAt: EngineManager.currentIso8601String()
                )
            }

            uploadProgress = 1.0
            HapticFeedback.success()
            let completedVideoUrl = pickedVideoUrl
            if isEmbeddedInTab {
                contentText = ""
                selectedPhotoItems = []
                selectedVideoItem = nil
                pickedImages = []
                pickedVideoUrl = nil
                selectedMusic = nil
                publishAsClip = false
                allowDownload = true
                visibility = "PUBLIC"
                attachedProduct = nil
                statusLabel = nil
                uploadProgress = 0
                cleanupTempVideo(at: completedVideoUrl)
                onPostCreated(created)
            } else {
                pickedVideoUrl = nil
                cleanupTempVideo(at: completedVideoUrl)
                onPostCreated(created)
                dismiss()
            }
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }

    private func cleanupTempVideo(at url: URL?) {
        guard let url else { return }
        let tempRoot = FileManager.default.temporaryDirectory.standardizedFileURL.path
        let targetPath = url.standardizedFileURL.path
        if targetPath.hasPrefix(tempRoot) {
            try? FileManager.default.removeItem(at: url)
        }
    }
}

private struct AttachedMarketProductPickerSheet: View {
    @Environment(\.dismiss) private var dismiss

    let items: [MarketItemModel]
    let selectedId: String?
    let onSelect: (MarketItemModel?) -> Void

    var body: some View {
        NavigationStack {
            List {
                if selectedId != nil {
                    Button(role: .destructive) {
                        onSelect(nil)
                    } label: {
                        Label("Gỡ sản phẩm đang đính kèm", systemImage: "xmark.circle")
                    }
                }
                ForEach(items) { item in
                    Button {
                        onSelect(item)
                    } label: {
                        HStack(spacing: 12) {
                            if let thumb = item.mediaUrls.first {
                                ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                                    .frame(width: 48, height: 48)
                                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                            }
                            VStack(alignment: .leading, spacing: 2) {
                                Text(item.title)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundColor(AppPalette.textPrimary)
                                Text(MarketCategoryOption.formatVndPrice(item.price))
                                    .font(.caption.bold())
                                    .foregroundColor(AppPalette.primary)
                            }
                            Spacer()
                            if selectedId == item.id {
                                Image(systemName: "checkmark.circle.fill")
                                    .foregroundColor(AppPalette.primary)
                            }
                        }
                    }
                }
            }
            .navigationTitle("Gắn sản phẩm Cửa hàng")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
        }
    }
}
