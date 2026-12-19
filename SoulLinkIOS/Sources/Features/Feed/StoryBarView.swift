import PhotosUI
import SwiftUI
import UIKit

/// Compact horizontal 24h Story strip shown at the top of the Home feed, with `+` story creator
/// and tight circular rings around avatars (X-style compact layout).
struct StoryBarView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics

    let buckets: [StoryAuthorBucketRecord]
    let isLoading: Bool
    let onSelectBucket: (Int) -> Void
    let onCreateStoryTap: () -> Void
    var onOpenArchiveTap: (() -> Void)? = nil

    private var myDisplayName: String {
        let name = engineManager.currentProfile?.displayName ?? ""
        return name.isEmpty ? (engineManager.currentProfile?.username ?? "Bạn") : name
    }

    private var compactAvatarSize: CGFloat {
        layoutMetrics.isCompact ? 46 : 50
    }

    private var compactRingSize: CGFloat {
        compactAvatarSize + 6
    }

    private var compactItemWidth: CGFloat {
        layoutMetrics.isCompact ? 56 : 60
    }

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: layoutMetrics.isCompact ? 10 : 12) {
                createStoryButton

                if isLoading && buckets.isEmpty {
                    ForEach(0..<4, id: \.self) { _ in
                        VStack(spacing: 4) {
                            Circle()
                                .fill(AppPalette.surfaceElevated)
                                .frame(width: compactRingSize, height: compactRingSize)
                                .aspectRatio(1, contentMode: .fit)
                            RoundedRectangle(cornerRadius: 4)
                                .fill(AppPalette.surfaceElevated)
                                .frame(width: 44, height: 9)
                        }
                    }
                } else {
                    ForEach(Array(buckets.enumerated()), id: \.element.authorId) { index, bucket in
                        storyBucketItem(bucket: bucket) {
                            HapticFeedback.light()
                            onSelectBucket(index)
                        }
                    }
                }
            }
            .padding(.horizontal, layoutMetrics.horizontalPadding)
            .padding(.vertical, 8)
        }
        .background(AppPalette.canvas)
    }

    private var createStoryButton: some View {
        Button {
            HapticFeedback.light()
            onCreateStoryTap()
        } label: {
            VStack(spacing: 4) {
                ZStack(alignment: .bottomTrailing) {
                    AvatarCircleView(
                        avatarUrl: engineManager.currentProfile?.avatarUrl,
                        displayName: myDisplayName,
                        size: compactAvatarSize
                    )
                    .frame(width: compactRingSize, height: compactRingSize)
                    .overlay(
                        Circle()
                            .stroke(AppPalette.border.opacity(0.6), style: StrokeStyle(lineWidth: 1.5, dash: [4, 3]))
                    )

                    ZStack {
                        Circle()
                            .fill(AppPalette.primary)
                            .frame(width: 19, height: 19)
                            .aspectRatio(1, contentMode: .fit)
                            .overlay(
                                Circle()
                                    .stroke(AppPalette.canvas, lineWidth: 2)
                            )
                        Image(systemName: "plus")
                            .font(.system(size: 10, weight: .bold))
                            .foregroundColor(.white)
                    }
                }

                Text("Tạo tin")
                    .font(.caption2.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                    .frame(width: compactItemWidth)
            }
        }
        .buttonStyle(.plain)
    }

    private func storyBucketItem(bucket: StoryAuthorBucketRecord, action: @escaping () -> Void) -> some View {
        let label = bucket.isMine
            ? "Tin của bạn"
            : (bucket.authorDisplayName.isEmpty ? bucket.authorUsername : bucket.authorDisplayName)

        return Button(action: action) {
            VStack(spacing: 4) {
                AvatarCircleView(
                    avatarUrl: bucket.authorAvatarUrl,
                    displayName: label,
                    size: compactAvatarSize
                )
                .frame(width: compactRingSize, height: compactRingSize)
                .overlay(
                    Circle()
                        .stroke(
                            bucket.hasUnviewed
                                ? AnyShapeStyle(LinearGradient(
                                    colors: [AppPalette.primary, AppPalette.secondary],
                                    startPoint: .topLeading,
                                    endPoint: .bottomTrailing
                                ))
                                : AnyShapeStyle(AppPalette.border.opacity(0.55)),
                            lineWidth: bucket.hasUnviewed ? 2.2 : 1.3
                        )
                )

                Text(label)
                    .font(.caption2.weight(bucket.hasUnviewed ? .semibold : .regular))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                    .frame(width: compactItemWidth)
            }
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Create Story Sheet (PhotosPicker + Rust Core Upload + createStoryRemote)

struct CreateStorySheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let onStoryCreated: (StoryRecord) -> Void

    @State private var selectedItem: PhotosPickerItem?
    @State private var selectedImageData: Data?
    @State private var selectedVideoUrl: URL?
    @State private var caption: String = ""
    @State private var selectedColorHex: Int64 = 0xFFFFFFFF

    @State private var showInAppCamera: Bool = false
    @State private var showPhotoFilterEditor: Bool = false

    @State private var isUploading: Bool = false
    @State private var uploadProgress: Double = 0
    @State private var statusText: String?
    @State private var errorMessage: String?

    private let colorChoices: [(name: String, argb: Int64, color: Color)] = [
        ("Trắng", 0xFFFFFFFF, .white),
        ("Hồng", 0xFFFF4D8D, Color(red: 1.0, green: 0.30, blue: 0.55)),
        ("Vàng", 0xFFFFD54F, Color(red: 1.0, green: 0.84, blue: 0.31)),
        ("Xanh", 0xFF38BDF8, Color(red: 0.22, green: 0.74, blue: 0.97)),
    ]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    PhotosPicker(
                        selection: $selectedItem,
                        matching: .any(of: [.images, .videos]),
                        photoLibrary: .shared()
                    ) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 16, style: .continuous)
                                .fill(AppPalette.surface)
                                .frame(height: 260)
                                .overlay(
                                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                                        .stroke(AppPalette.border.opacity(0.5), lineWidth: 1)
                                )

                            if let imageData = selectedImageData, let uiImg = UIImage(data: imageData) {
                                Color.clear
                                    .frame(maxWidth: .infinity)
                                    .frame(height: 260)
                                    .overlay(
                                        Image(uiImage: uiImg)
                                            .resizable()
                                            .scaledToFill()
                                    )
                                    .clipped()
                                    .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                            } else if let videoUrl = selectedVideoUrl {
                                VStack(spacing: 10) {
                                    Image(systemName: "video.fill")
                                        .font(.system(size: 40))
                                        .foregroundColor(AppPalette.primary)
                                    Text("Đã chọn video: \(videoUrl.lastPathComponent)")
                                        .font(.footnote.weight(.semibold))
                                        .foregroundColor(AppPalette.textPrimary)
                                        .lineLimit(2)
                                        .multilineTextAlignment(.center)
                                        .padding(.horizontal, 16)
                                }
                            } else {
                                VStack(spacing: 10) {
                                    Image(systemName: "photo.on.rectangle.angled")
                                        .font(.system(size: 38))
                                        .foregroundColor(AppPalette.primary)
                                    Text("Chọn ảnh hoặc video cho Khoảnh khắc 24h")
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundColor(AppPalette.textPrimary)
                                    Text("Tự động lưu vào Kho lưu trữ cá nhân sau 24 giờ")
                                        .font(.caption)
                                        .foregroundColor(AppPalette.textSecondary)
                                }
                            }
                        }
                    }
                    .disabled(isUploading)

                    HStack(spacing: 10) {
                        Button {
                            HapticFeedback.light()
                            showInAppCamera = true
                        } label: {
                            Label("Chụp / Quay trực tiếp", systemImage: "camera.fill")
                                .font(.caption.weight(.semibold))
                                .foregroundColor(AppPalette.textPrimary)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 10)
                                .background(AppPalette.surface)
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
                                )
                        }
                        .disabled(isUploading)

                        if selectedImageData != nil {
                            Button {
                                HapticFeedback.light()
                                showPhotoFilterEditor = true
                            } label: {
                                Label("Bộ lọc màu", systemImage: "wand.and.stars")
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(AppPalette.primary)
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 10)
                                    .background(AppPalette.primarySoft)
                                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            }
                            .disabled(isUploading)
                        }
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        Text("Chú thích (tuỳ chọn)")
                            .font(.caption.weight(.medium))
                            .foregroundColor(AppPalette.textSecondary)
                        TextField("Viết cảm nghĩ ngắn...", text: $caption, axis: .vertical)
                            .lineLimit(2...4)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        HStack(spacing: 10) {
                            Text("Màu chữ:")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                            ForEach(colorChoices, id: \.argb) { choice in
                                Button {
                                    selectedColorHex = choice.argb
                                } label: {
                                    Circle()
                                        .fill(choice.color)
                                        .frame(width: 24, height: 24)
                                        .overlay(
                                            Circle()
                                                .stroke(
                                                    selectedColorHex == choice.argb ? AppPalette.primary : AppPalette.border,
                                                    lineWidth: selectedColorHex == choice.argb ? 2.5 : 1
                                                )
                                        )
                                }
                            }
                        }
                    }
                    .solidCard()

                    if isUploading {
                        VStack(alignment: .leading, spacing: 6) {
                            ProgressView(value: uploadProgress, total: 1.0)
                                .tint(AppPalette.primary)
                            Text(statusText ?? "Đang tải Story lên...")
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
                        Task { await publishStory() }
                    } label: {
                        HStack(spacing: 8) {
                            if isUploading {
                                MeyinLoadingView()
                                    .progressViewStyle(CircularProgressViewStyle(tint: .white))
                            }
                            Text(isUploading ? "Đang đăng Story..." : "Đăng Khoảnh khắc 24h")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isPublishDisabled))
                    .disabled(isPublishDisabled)
                }
                .padding(20)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Tạo Khoảnh khắc 24h")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                        .disabled(isUploading)
                }
            }
            .onChange(of: selectedItem) { newItem in
                Task { await loadPickedMedia(newItem) }
            }
            .fullScreenCover(isPresented: $showInAppCamera) {
                InAppCameraSheetView(allowVideo: true) { captured in
                    errorMessage = nil
                    switch captured {
                    case .photo(let data):
                        cleanupTempVideo(at: selectedVideoUrl)
                        selectedVideoUrl = nil
                        selectedImageData = data
                    case .video(let url):
                        if selectedVideoUrl != url {
                            cleanupTempVideo(at: selectedVideoUrl)
                        }
                        selectedImageData = nil
                        selectedVideoUrl = url
                    }
                }
            }
            .sheet(isPresented: $showPhotoFilterEditor) {
                if let imgData = selectedImageData {
                    PhotoFilterEditorSheet(sourceImageData: imgData) { filtered in
                        selectedImageData = filtered
                    }
                }
            }
        }
    }

    private var isPublishDisabled: Bool {
        isUploading || (selectedImageData == nil && selectedVideoUrl == nil)
    }

    private func loadPickedMedia(_ item: PhotosPickerItem?) async {
        guard let item else { return }
        errorMessage = nil
        selectedImageData = nil
        cleanupTempVideo(at: selectedVideoUrl)
        selectedVideoUrl = nil

        if let movie = try? await item.loadTransferable(type: PickedMovieFile.self) {
            selectedVideoUrl = movie.url
            return
        }
        if let rawData = try? await item.loadTransferable(type: Data.self) {
            selectedImageData = rawData
            return
        }
        errorMessage = "Không thể đọc ảnh hoặc video đã chọn."
    }

    private func publishStory() async {
        guard let engine = engineManager.engine, !isUploading else { return }
        isUploading = true
        uploadProgress = 0.08
        errorMessage = nil
        defer { isUploading = false }

        do {
            let mediaType: String
            let uploadedMediaUrl: String
            var thumbUrl: String? = nil

            if let videoUrl = selectedVideoUrl {
                mediaType = "video"
                statusText = "Đang nén video Story chuẩn MP4..."
                let preparedUrl = (try? await NativeVideoExporter.exportStandardMp4(
                    sourceUrl: videoUrl,
                    quality: .hd720,
                    onProgress: { p in
                        self.uploadProgress = max(0.08, min(0.35, 0.08 + p * 0.27))
                    }
                )) ?? videoUrl
                defer {
                    if preparedUrl != videoUrl {
                        try? FileManager.default.removeItem(at: preparedUrl)
                    }
                }

                statusText = "Đang chuẩn bị phân mảnh video..."
                let meta = await LocalMediaProcessor.inspectVideo(at: preparedUrl)
                let plan = try engine.planVideoChunks(totalSize: meta.fileSize, chunkSize: 2 * 1024 * 1024)
                let reader = FileVideoChunkStreamReader(fileUrl: preparedUrl)
                let listener = ClosureVideoUploadProgressListener { uploaded, total, chunkIdx, totalChunks in
                    let fraction = total > 0 ? Double(uploaded) / Double(total) : 0
                    self.uploadProgress = max(0.36, min(0.95, 0.36 + fraction * 0.59))
                    self.statusText = "Đang tải mảnh \(chunkIdx + 1)/\(max(1, totalChunks))..."
                }
                let resumeKey = "ios-story-\(preparedUrl.lastPathComponent)-\(meta.fileSize)"
                let uploadedVideo = try await engine.uploadVideoFromStream(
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
                uploadedMediaUrl = uploadedVideo.videoUrl
                thumbUrl = uploadedVideo.thumbnailUrl
            } else if let rawImage = selectedImageData {
                mediaType = "image"
                statusText = "Đang nén & tải ảnh Story..."
                let compressed = LocalMediaProcessor.compressImageForUpload(data: rawImage) ?? rawImage
                uploadProgress = 0.45
                uploadedMediaUrl = try await engine.uploadPostImageBytes(imageBytes: compressed)
                uploadProgress = 0.85
            } else {
                throw SoulLinkError.InvalidInput(reason: "Vui lòng chọn ảnh hoặc video.")
            }

            statusText = "Đang phát hành Story..."
            let created = try await engine.createStoryRemote(
                mediaType: mediaType,
                mediaUrl: uploadedMediaUrl,
                thumbnailUrl: thumbUrl,
                caption: caption.trimmingCharacters(in: .whitespacesAndNewlines),
                captionColorArgb: selectedColorHex,
                musicTrackId: nil
            )
            uploadProgress = 1.0
            HapticFeedback.success()
            let completedVideoUrl = selectedVideoUrl
            selectedVideoUrl = nil
            cleanupTempVideo(at: completedVideoUrl)
            onStoryCreated(created)
            dismiss()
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

// MARK: - Story Archive Sheet (fetchArchivedStories)

struct StoryArchiveSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let onStoryReposted: () -> Void

    @State private var archivedStories: [StoryRecord] = []
    @State private var isLoading: Bool = false
    @State private var errorMessage: String?
    @State private var actionNotice: String?
    @State private var selectedPreviewStory: StoryRecord?

    private let columns = [
        GridItem(.flexible(), spacing: 10),
        GridItem(.flexible(), spacing: 10),
        GridItem(.flexible(), spacing: 10),
    ]

    var body: some View {
        NavigationStack {
            Group {
                if isLoading && archivedStories.isEmpty {
                    VStack(spacing: 12) {
                        MeyinLoadingView()
                        Text("Đang tải Kho lưu trữ Story...")
                            .font(.footnote)
                            .foregroundColor(AppPalette.textSecondary)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if let errorMessage, archivedStories.isEmpty {
                    VStack(spacing: 12) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .font(.largeTitle)
                            .foregroundColor(AppPalette.warning)
                        Text(errorMessage)
                            .font(.footnote)
                            .foregroundColor(AppPalette.textSecondary)
                            .multilineTextAlignment(.center)
                        Button("Thử lại") {
                            Task { await loadArchive() }
                        }
                        .buttonStyle(SolidSecondaryButtonStyle())
                        .padding(.horizontal, 40)
                    }
                    .padding(24)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if archivedStories.isEmpty {
                    VStack(spacing: 12) {
                        Image(systemName: "archivebox")
                            .font(.system(size: 40))
                            .foregroundColor(AppPalette.textSecondary)
                        Text("Kho lưu trữ đang trống")
                            .font(.headline)
                            .foregroundColor(AppPalette.textPrimary)
                        Text("Mọi Khoảnh khắc 24h bạn đăng sẽ tự động lưu trữ tại đây.")
                            .font(.footnote)
                            .foregroundColor(AppPalette.textSecondary)
                            .multilineTextAlignment(.center)
                    }
                    .padding(24)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    ScrollView {
                        VStack(spacing: 12) {
                            if let actionNotice {
                                Text(actionNotice)
                                    .font(.caption)
                                    .foregroundColor(AppPalette.success)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .padding(10)
                                    .background(AppPalette.successSoft)
                                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            }

                            LazyVGrid(columns: columns, spacing: 10) {
                                ForEach(archivedStories, id: \.id) { story in
                                    archiveGridCell(story)
                                }
                            }
                        }
                        .padding(16)
                    }
                }
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Kho lưu trữ Story")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
            .task {
                await loadArchive()
            }
            .confirmationDialog(
                "Tùy chọn Story lưu trữ",
                isPresented: Binding(
                    get: { selectedPreviewStory != nil },
                    set: { if !$0 { selectedPreviewStory = nil } }
                ),
                titleVisibility: .visible
            ) {
                if let target = selectedPreviewStory {
                    Button("Đăng lại lên 24h") {
                        Task { await repost(target) }
                    }
                    Button("Xóa vĩnh viễn", role: .destructive) {
                        Task { await deleteStory(target) }
                    }
                }
                Button("Hủy", role: .cancel) {
                    selectedPreviewStory = nil
                }
            }
        }
    }

    private func archiveGridCell(_ story: StoryRecord) -> some View {
        let previewPath = story.mediaType.lowercased() == "video"
            ? (story.thumbnailUrl ?? story.mediaUrl)
            : story.mediaUrl

        return Button {
            HapticFeedback.light()
            selectedPreviewStory = story
        } label: {
            ZStack(alignment: .bottomLeading) {
                ProtectedAsyncImage(urlOrPath: previewPath, contentMode: .fill)
                    .frame(height: 150)
                    .frame(maxWidth: .infinity)
                    .clipped()

                Color.black.opacity(0.32)

                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        if story.mediaType.lowercased() == "video" {
                            Image(systemName: "play.circle.fill")
                                .font(.caption)
                                .foregroundColor(.white)
                        }
                        Spacer()
                    }
                    Spacer()
                    Text(VietnameseTimeFormatter.relative(fromEpochMs: story.createdAtMs))
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundColor(.white)
                        .lineLimit(1)
                    if !story.caption.isEmpty {
                        Text(story.caption)
                            .font(.system(size: 10))
                            .foregroundColor(.white.opacity(0.9))
                            .lineLimit(1)
                    }
                }
                .padding(8)
            }
            .frame(height: 150)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func loadArchive() async {
        guard let engine = engineManager.engine else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            archivedStories = try await engine.fetchArchivedStories()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }
    }

    private func repost(_ story: StoryRecord) async {
        guard let engine = engineManager.engine else { return }
        do {
            _ = try await engine.repostArchivedStory(storyId: story.id)
            actionNotice = "Đã đăng lại Story lên Khoảnh khắc 24h."
            HapticFeedback.success()
            onStoryReposted()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func deleteStory(_ story: StoryRecord) async {
        guard let engine = engineManager.engine else { return }
        do {
            try await engine.deleteArchivedStory(storyId: story.id)
            archivedStories.removeAll { $0.id == story.id }
            actionNotice = "Đã xóa Story khỏi Kho lưu trữ."
            HapticFeedback.success()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}
