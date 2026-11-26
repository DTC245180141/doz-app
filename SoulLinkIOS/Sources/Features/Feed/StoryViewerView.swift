import AVKit
import Combine
import SwiftUI

/// Fullscreen 24h Story viewer supporting multi-bucket playback, tap-to-skip,
/// AVKit video playback, and automatic `markStoryViewedRemote` sync.
struct StoryViewerView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let buckets: [StoryAuthorBucketRecord]
    let initialBucketIndex: Int
    let onMarkedViewed: (String) -> Void

    @State private var currentBucketIndex: Int = 0
    @State private var currentStoryIndex: Int = 0
    @State private var progress: Double = 0.0
    @State private var isPaused: Bool = false
    @State private var markedStoryIds: Set<String> = []
    @State private var videoPlayer: AVPlayer?

    private let tickTimer = Timer.publish(every: 0.05, on: .main, in: .common).autoconnect()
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

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            if let bucket = activeBucket, let story = activeStory {
                storyMediaLayer(story: story)

                // Invisible tap zones for previous / next navigation
                HStack(spacing: 0) {
                    Color.clear
                        .contentShape(Rectangle())
                        .onTapGesture {
                            goPrevious()
                        }
                    Color.clear
                        .contentShape(Rectangle())
                        .onTapGesture {
                            goNext()
                        }
                }
                .ignoresSafeArea()

                VStack(spacing: 12) {
                    progressBarsRow(total: bucket.stories.count)
                    headerBar(bucket: bucket, story: story)
                    Spacer()
                    if !story.caption.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        captionBox(story: story)
                    }
                }
                .padding(.horizontal, 14)
                .padding(.top, 12)
                .padding(.bottom, 24)
            } else {
                VStack(spacing: 12) {
                    Text("Không có Story để hiển thị")
                        .foregroundColor(.white)
                    Button("Đóng") { dismiss() }
                        .foregroundColor(AppPalette.primary)
                }
            }
        }
        .onAppear {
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
        .onDisappear {
            teardownVideo()
        }
        .onReceive(tickTimer) { _ in
            guard !isPaused, let story = activeStory else { return }
            if story.mediaType.lowercased() == "video" {
                updateVideoProgress()
            } else {
                let step = 0.05 / photoStoryDurationSeconds
                if progress + step >= 1.0 {
                    goNext()
                } else {
                    progress += step
                }
            }
        }
    }

    @ViewBuilder
    private func storyMediaLayer(story: StoryRecord) -> some View {
        if story.mediaType.lowercased() == "video", let videoPlayer {
            VideoPlayer(player: videoPlayer)
                .ignoresSafeArea()
        } else {
            ProtectedAsyncImage(urlOrPath: story.mediaUrl, contentMode: .fit)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color.black)
                .ignoresSafeArea()
        }
    }

    private func progressBarsRow(total: Int) -> some View {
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
    }

    private func barWidth(index: Int, totalWidth: CGFloat) -> CGFloat {
        if index < currentStoryIndex {
            return totalWidth
        }
        if index == currentStoryIndex {
            return totalWidth * CGFloat(max(0.0, min(1.0, progress)))
        }
        return 0
    }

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
                    .background(Color.black.opacity(0.55))
                    .clipShape(Circle())
            }

            Button {
                teardownVideo()
                dismiss()
            } label: {
                Image(systemName: "xmark")
                    .font(.subheadline.bold())
                    .foregroundColor(.white)
                    .frame(width: 34, height: 34)
                    .background(Color.black.opacity(0.55))
                    .clipShape(Circle())
            }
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

    // MARK: - Playback & Navigation

    private func prepareActiveStory() {
        progress = 0
        isPaused = false
        teardownVideo()

        guard let story = activeStory else { return }

        if story.mediaType.lowercased() == "video",
           let item = engineManager.makeProtectedPlayerItem(for: story.mediaUrl) {
            let player = AVPlayer(playerItem: item)
            player.play()
            self.videoPlayer = player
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

    private func updateVideoProgress() {
        guard let player = videoPlayer, let item = player.currentItem else { return }
        let duration = CMTimeGetSeconds(item.duration)
        let current = CMTimeGetSeconds(player.currentTime())
        guard duration.isFinite && duration > 0 && current.isFinite else { return }
        progress = max(0.0, min(1.0, current / duration))
        if current >= duration - 0.12 {
            goNext()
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
            progress = 0
            videoPlayer?.seek(to: .zero)
        }
    }

    private func teardownVideo() {
        videoPlayer?.pause()
        videoPlayer?.replaceCurrentItem(with: nil)
        videoPlayer = nil
    }

    private func argbToColor(_ argb: Int64) -> Color {
        guard argb != 0 else { return .white }
        let r = Double((argb >> 16) & 0xFF) / 255.0
        let g = Double((argb >> 8) & 0xFF) / 255.0
        let b = Double(argb & 0xFF) / 255.0
        return Color(red: r, green: g, blue: b)
    }
}

private extension Array {
    subscript(safe index: Int) -> Element? {
        indices.contains(index) ? self[index] : nil
    }
}
