import AVFoundation
import AVKit
import Combine
import SwiftUI

/// Fullscreen 24h Story viewer supporting multi-bucket playback, tap-to-skip,
/// authenticated AVKit video playback (with AudioSession & temp MP4 cache),
/// and automatic `markStoryViewedRemote` sync.
struct StoryViewerView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let buckets: [StoryAuthorBucketRecord]
    let initialBucketIndex: Int
    let onMarkedViewed: (String) -> Void

    @StateObject private var videoMonitor = PlayerItemMonitor()
    @State private var currentBucketIndex: Int = 0
    @State private var currentStoryIndex: Int = 0
    @State private var progressResetNonce: Int = 0
    @State private var isPaused: Bool = false
    @State private var markedStoryIds: Set<String> = []
    @State private var videoPlayer: AVPlayer?
    @State private var isPreparingVideo: Bool = false
    @State private var videoLoadError: String?
    @State private var videoLoadTask: Task<Void, Never>?
    @State private var activeVideoLoadToken: UUID?
    @State private var replyText: String = ""
    @State private var isSendingReply: Bool = false
    @State private var replyStatusNotice: String?
    @FocusState private var isReplyFieldFocused: Bool

    private let photoStoryDurationSeconds: Double = 5.5

    private var activeBucket: StoryAuthorBucketRecord? {
        guard buckets.indices.contains(currentBucketIndex) else { return nil }
        return buckets[currentBucketIndex]
    }

    private var activeStory: StoryRecord? {
        guard let bucket = activeBucket, bucket.stories.indices.contains(currentStoryIndex) else {
            return nil
        }
        return bucket.stories[currentStoryIndex]
    }

    private var activeVideoError: String? {
        if let videoLoadError, !videoLoadError.isEmpty { return videoLoadError }
        if case .failed(let detail) = videoMonitor.state { return detail }
        return nil
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            if let bucket = activeBucket, let story = activeStory {
                storyActiveContent(bucket: bucket, story: story)
            } else {
                emptyStoryFallbackView
            }
        }
        .onAppear {
            initializeStoryCursor()
        }
        .onReceive(AudioPlaybackCoordinator.shared.yieldVideoPublisher) { exceptId in
            let currentId = activeStory.map { "story-\($0.id)" }
            if exceptId != currentId {
                isPaused = true
                videoPlayer?.pause()
            }
        }
        .onDisappear {
            teardownVideo()
        }
        .onChange(of: isReplyFieldFocused) { focused in
            if focused {
                videoPlayer?.pause()
            } else if !isPaused {
                videoPlayer?.play()
            }
        }
    }

    @ViewBuilder
    private func storyActiveContent(bucket: StoryAuthorBucketRecord, story: StoryRecord) -> some View {
        storyMediaLayer(story: story)
        storyTapNavigationLayer
        if story.mediaType.lowercased() == "video" {
            storyVideoStatusOverlay
        }
        storyForegroundChrome(bucket: bucket, story: story)
    }

    private var storyTapNavigationLayer: some View {
        HStack(spacing: 0) {
            Color.clear
                .contentShape(Rectangle())
                .onTapGesture { goPrevious() }
            Color.clear
                .contentShape(Rectangle())
                .onTapGesture { goNext() }
        }
        .ignoresSafeArea()
    }

    @ViewBuilder
    private var storyVideoStatusOverlay: some View {
        if isPreparingVideo {
            VStack(spacing: 10) {
                MeyinLoadingView(tint: .white)
                    .scaleEffect(1.1)
                Text("Đang tải video Story...")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(.white)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(Color.black.opacity(0.65))
                    .clipShape(Capsule())
            }
        } else if let errText = activeVideoError {
            VStack(spacing: 12) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .font(.system(size: 34))
                    .foregroundColor(AppPalette.warning)
                Text(verbatim: errText)
                    .font(.caption)
                    .foregroundColor(.white)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 24)
                Button("Thử lại") {
                    HapticFeedback.light()
                    prepareActiveStory()
                }
                .font(.caption.weight(.bold))
                .foregroundColor(.white)
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
                .background(AppPalette.primary)
                .clipShape(Capsule())
            }
            .padding(18)
            .background(Color.black.opacity(0.75))
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .padding(.horizontal, 24)
        }
    }

    private func storyForegroundChrome(bucket: StoryAuthorBucketRecord, story: StoryRecord) -> some View {
        VStack(spacing: 12) {
            StoryProgressBarsView(
                total: bucket.stories.count,
                currentIndex: currentStoryIndex,
                storyId: story.id,
                isVideo: story.mediaType.lowercased() == "video",
                isPaused: isPaused || isReplyFieldFocused || isSendingReply,
                videoPlayer: videoPlayer,
                photoDurationSeconds: photoStoryDurationSeconds,
                resetNonce: progressResetNonce,
                onComplete: { goNext() }
            )
            headerBar(bucket: bucket, story: story)
            Spacer()
            if !story.caption.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                captionBox(story: story)
            }
            if let notice = replyStatusNotice, !notice.isEmpty {
                Text(verbatim: notice)
                    .font(.caption.weight(.semibold))
                    .foregroundColor(.white)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(Color.black.opacity(0.72))
                    .clipShape(Capsule())
                    .task(id: notice) {
                        try? await Task.sleep(nanoseconds: 2_200_000_000)
                        if replyStatusNotice == notice {
                            replyStatusNotice = nil
                        }
                    }
            }
            if !story.isMine {
                storyReplyBar(bucket: bucket, story: story)
            }
        }
        .padding(.horizontal, 14)
        .padding(.top, 12)
        .padding(.bottom, 18)
    }

    private var emptyStoryFallbackView: some View {
        VStack(spacing: 12) {
            Text("Không có Story để hiển thị")
                .foregroundColor(.white)
            Button("Đóng") { dismiss() }
                .foregroundColor(AppPalette.primary)
        }
    }

    private func initializeStoryCursor() {
        let safeIdx = max(0, min(initialBucketIndex, max(0, buckets.count - 1)))
        currentBucketIndex = safeIdx
        if let bucket = buckets[safe: safeIdx],
           let firstUnviewed = bucket.stories.firstIndex(where: { !$0.isViewed }) {
            currentStoryIndex = firstUnviewed
        } else {
            currentStoryIndex = 0
        }
        prepareActiveStory()
    }

    @ViewBuilder
    private func storyMediaLayer(story: StoryRecord) -> some View {
        if story.mediaType.lowercased() == "video" {
            if let videoPlayer, activeVideoError == nil {
                VideoPlayer(player: videoPlayer)
                    .ignoresSafeArea()
            } else if let thumb = story.thumbnailUrl, !thumb.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fit)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Color.black)
                    .ignoresSafeArea()
            } else {
                Color.black.ignoresSafeArea()
            }
        } else {
            ProtectedAsyncImage(urlOrPath: story.mediaUrl, contentMode: .fit)
                .id(story.id)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color.black)
                .ignoresSafeArea()
        }
    }

    // Progress timer is isolated in `StoryProgressBarsView` so only the 3pt bar redraws at 20fps.

    private func headerBar(bucket: StoryAuthorBucketRecord, story: StoryRecord) -> some View {
        let authorName = bucket.authorDisplayName.isEmpty ? bucket.authorUsername : bucket.authorDisplayName
        return HStack(spacing: 10) {
            AvatarCircleView(avatarUrl: bucket.authorAvatarUrl, displayName: authorName, size: 36)

            VStack(alignment: .leading, spacing: 2) {
                Text(authorName)
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(.white)
                    .lineLimit(1)
                Text(VietnameseTimeFormatter.relative(fromEpochMs: story.createdAtMs))
                    .font(.caption2)
                    .foregroundColor(.white.opacity(0.8))
            }

            Spacer()

            Button {
                isPaused.toggle()
                if isPaused {
                    videoPlayer?.pause()
                } else {
                    videoPlayer?.play()
                }
            } label: {
                Image(systemName: isPaused ? "play.fill" : "pause.fill")
                    .font(.subheadline.bold())
                    .foregroundColor(.white)
                    .frame(width: 34, height: 34)
                    .aspectRatio(1, contentMode: .fit)
                    .background(Color.black.opacity(0.55))
                    .clipShape(Circle())
            }
            .fixedSize()

            Button {
                teardownVideo()
                dismiss()
            } label: {
                Image(systemName: "xmark")
                    .font(.subheadline.bold())
                    .foregroundColor(.white)
                    .frame(width: 34, height: 34)
                    .aspectRatio(1, contentMode: .fit)
                    .background(Color.black.opacity(0.55))
                    .clipShape(Circle())
            }
            .fixedSize()
        }
    }

    private func captionBox(story: StoryRecord) -> some View {
        let color = argbToColor(story.captionColorArgb)
        return Text(story.caption)
            .font(.subheadline.weight(.semibold))
            .foregroundColor(color)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(Color.black.opacity(0.68))
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func storyReplyBar(bucket: StoryAuthorBucketRecord, story: StoryRecord) -> some View {
        let cleanText = replyText.trimmingCharacters(in: .whitespacesAndNewlines)
        return HStack(spacing: 8) {
            TextField(
                "Trả lời tin của \(bucket.authorDisplayName.isEmpty ? bucket.authorUsername : bucket.authorDisplayName)...",
                text: $replyText
            )
            .focused($isReplyFieldFocused)
            .font(.subheadline)
            .foregroundColor(.white)
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(Color.white.opacity(0.16))
            .clipShape(Capsule())
            .overlay(Capsule().stroke(Color.white.opacity(0.32), lineWidth: 0.75))
            .disabled(isSendingReply)

            Button {
                Task { await sendStoryReply(story: story) }
            } label: {
                ZStack {
                    Circle()
                        .fill(cleanText.isEmpty || isSendingReply ? Color.white.opacity(0.22) : AppPalette.primary)
                        .frame(width: 40, height: 40)
                    if isSendingReply {
                        MeyinLoadingView(tint: .white)
                    } else {
                        Image(systemName: "paperplane.fill")
                            .font(.subheadline.bold())
                            .foregroundColor(.white)
                    }
                }
            }
            .disabled(cleanText.isEmpty || isSendingReply)
        }
    }

    private func sendStoryReply(story: StoryRecord) async {
        let trimmed = replyText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !isSendingReply, let engine = engineManager.engine else { return }
        isSendingReply = true
        defer { isSendingReply = false }

        do {
            _ = try await engine.sendStoryReplyMessage(
                peerId: story.authorId,
                content: trimmed,
                replyPreview: story.caption.isEmpty ? "Story" : story.caption,
                storyId: story.id,
                storyMediaUrl: story.mediaUrl,
                storyMediaType: story.mediaType,
                storyCaption: story.caption,
                storyThumbnailUrl: story.thumbnailUrl,
                storyExpiresAtMs: story.expiresAtMs
            )
            replyText = ""
            isReplyFieldFocused = false
            HapticFeedback.success()
            replyStatusNotice = "Đã gửi phản hồi Story vào tin nhắn."
        } catch {
            HapticFeedback.error()
            replyStatusNotice = EngineManager.formatCoreError(error)
        }
    }

    // MARK: - Playback & Navigation

    private func prepareActiveStory() {
        progressResetNonce += 1
        isPaused = false
        teardownVideo()

        guard let story = activeStory else { return }

        if story.mediaType.lowercased() == "video" {
            let targetUrl = story.mediaUrl
            let token = UUID()
            activeVideoLoadToken = token
            isPreparingVideo = true
            videoLoadError = nil
            AudioPlaybackCoordinator.shared.claimVideoFocus(id: "story-\(story.id)", hasSound: true)

            videoLoadTask = Task {
                do {
                    let item = try await ProtectedVideoLoader.preparePlayableItem(
                        for: targetUrl,
                        using: engineManager,
                        configureAudio: true
                    )
                    guard !Task.isCancelled && activeVideoLoadToken == token else { return }
                    let player = AVPlayer(playerItem: item)
                    player.isMuted = false
                    videoMonitor.observe(item: item)
                    self.videoPlayer = player
                    self.isPreparingVideo = false
                    if !self.isPaused {
                        AudioPlaybackCoordinator.shared.claimVideoFocus(id: "story-\(story.id)", hasSound: true)
                        player.play()
                    }
                } catch is CancellationError {
                    guard activeVideoLoadToken == token else { return }
                    self.isPreparingVideo = false
                } catch {
                    guard !Task.isCancelled && activeVideoLoadToken == token else { return }
                    self.isPreparingVideo = false
                    self.videoLoadError = ProtectedVideoLoader.formatPlaybackError(error)
                }
            }
        }

        if !markedStoryIds.contains(story.id) {
            markedStoryIds.insert(story.id)
            let storyId = story.id
            Task {
                if let engine = engineManager.engine {
                    _ = try? engine.markStoryViewedLocal(storyId: storyId)
                    try? await engine.markStoryViewedRemote(storyId: storyId)
                }
                onMarkedViewed(storyId)
            }
        }
    }

    private func goNext() {
        guard let bucket = activeBucket else {
            dismiss()
            return
        }
        if currentStoryIndex + 1 < bucket.stories.count {
            currentStoryIndex += 1
            prepareActiveStory()
        } else if currentBucketIndex + 1 < buckets.count {
            currentBucketIndex += 1
            currentStoryIndex = 0
            prepareActiveStory()
        } else {
            teardownVideo()
            dismiss()
        }
    }

    private func goPrevious() {
        if currentStoryIndex > 0 {
            currentStoryIndex -= 1
            prepareActiveStory()
        } else if currentBucketIndex > 0 {
            currentBucketIndex -= 1
            let prevCount = buckets[safe: currentBucketIndex]?.stories.count ?? 1
            currentStoryIndex = max(0, prevCount - 1)
            prepareActiveStory()
        } else {
            progressResetNonce += 1
            videoPlayer?.seek(to: .zero)
        }
    }

    private func teardownVideo() {
        let activeId = activeStory.map { "story-\($0.id)" }
        activeVideoLoadToken = nil
        videoLoadTask?.cancel()
        videoLoadTask = nil
        videoMonitor.stopObserving()
        videoPlayer?.pause()
        videoPlayer?.replaceCurrentItem(with: nil)
        videoPlayer = nil
        isPreparingVideo = false
        videoLoadError = nil
        if let activeId {
            AudioPlaybackCoordinator.shared.releaseFocus(owner: .video(id: activeId))
        }
    }

    private func argbToColor(_ argb: Int64) -> Color {
        guard argb != 0 else { return .white }
        let r = Double((argb >> 16) & 0xFF) / 255.0
        let g = Double((argb >> 8) & 0xFF) / 255.0
        let b = Double(argb & 0xFF) / 255.0
        return Color(red: r, green: g, blue: b)
    }
}

private struct StoryProgressBarsView: View {
    let total: Int
    let currentIndex: Int
    let storyId: String
    let isVideo: Bool
    let isPaused: Bool
    let videoPlayer: AVPlayer?
    let photoDurationSeconds: Double
    let resetNonce: Int
    let onComplete: () -> Void

    @State private var progress: Double = 0.0
    @State private var completedToken: String = ""

    private let tickTimer = Timer.publish(every: 0.05, on: .main, in: .common).autoconnect()

    private var currentToken: String {
        "\(storyId)#\(resetNonce)"
    }

    var body: some View {
        HStack(spacing: 4) {
            ForEach(0..<max(1, total), id: \.self) { idx in
                GeometryReader { geo in
                    ZStack(alignment: .leading) {
                        Capsule()
                            .fill(Color.white.opacity(0.32))
                        Capsule()
                            .fill(Color.white)
                            .frame(width: barWidth(index: idx, totalWidth: geo.size.width))
                    }
                }
                .frame(height: 3)
            }
        }
        .onChange(of: storyId) { _ in
            progress = 0.0
        }
        .onChange(of: resetNonce) { _ in
            progress = 0.0
        }
        .onReceive(tickTimer) { _ in
            guard !isPaused else { return }
            let token = currentToken
            guard completedToken != token else { return }

            if isVideo {
                guard let player = videoPlayer, let item = player.currentItem else { return }
                let duration = CMTimeGetSeconds(item.duration)
                let current = CMTimeGetSeconds(player.currentTime())
                guard duration.isFinite && duration > 0 && current.isFinite else { return }
                progress = max(0.0, min(1.0, current / duration))
                if current >= duration - 0.12 {
                    completedToken = token
                    onComplete()
                }
            } else {
                let step = 0.05 / max(0.5, photoDurationSeconds)
                if progress + step >= 1.0 {
                    progress = 1.0
                    completedToken = token
                    onComplete()
                } else {
                    progress += step
                }
            }
        }
    }

    private func barWidth(index: Int, totalWidth: CGFloat) -> CGFloat {
        if index < currentIndex { return totalWidth }
        if index == currentIndex { return totalWidth * CGFloat(max(0.0, min(1.0, progress))) }
        return 0
    }
}

private extension Array {
    subscript(safe index: Int) -> Element? {
        indices.contains(index) ? self[index] : nil
    }
}
