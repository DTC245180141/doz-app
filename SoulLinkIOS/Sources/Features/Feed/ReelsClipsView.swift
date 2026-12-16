import AVFoundation
import SwiftUI
import UIKit

// MARK: - Reels ViewModel

@MainActor
private final class ReelsClipsViewModel: ObservableObject {
    @Published var clips: [FeedPostRecord] = []
    @Published var isLoading: Bool = false
    @Published var errorMessage: String?

    private var hasLoadedOnce = false

    func loadInitialIfNeeded() async {
        guard !hasLoadedOnce else { return }
        hasLoadedOnce = true
        await fetchClips()
    }

    func fetchClips() async {
        guard !isLoading else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            let response = try await EngineManager.shared.sendSignedJsonRequest(
                method: "GET",
                path: "/api/v1/posts/clips?limit=20"
            )
            let data = (response["data"] as? [String: Any]) ?? response
            let rawPosts = data["posts"] as? [[String: Any]] ?? []
            var loaded: [FeedPostRecord] = []
            loaded.reserveCapacity(rawPosts.count)
            for item in rawPosts {
                if let record = FeedPostRecord.fromApiJson(item),
                   let vUrl = record.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !vUrl.isEmpty {
                    loaded.append(record)
                }
            }
            clips = loaded
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }
    }

    func toggleLike(for clip: FeedPostRecord, forceLike: Bool = false) async {
        guard let engine = EngineManager.shared.engine else { return }
        if forceLike && clip.isLiked {
            return
        }

        let prevLiked = clip.isLiked
        let prevCount = clip.likesCount
        let nextLiked = forceLike ? true : !prevLiked
        let nextCount = nextLiked ? (prevLiked ? prevCount : prevCount + 1) : max(0, prevCount - 1)

        HapticFeedback.light()
        if nextLiked {
            FeedEventTracker.shared.trackLike(post: clip)
        }
        updateClip(id: clip.id, isLiked: nextLiked, likesCount: nextCount)

        do {
            let authoritativeCount = try await engine.togglePostLike(
                postId: clip.id,
                currentlyLiked: prevLiked
            )
            updateClip(id: clip.id, isLiked: nextLiked, likesCount: authoritativeCount)
        } catch {
            updateClip(id: clip.id, isLiked: prevLiked, likesCount: prevCount)
        }
    }

    func toggleBookmark(for clip: FeedPostRecord) async {
        guard let engine = EngineManager.shared.engine else { return }
        let prev = clip.isBookmarked
        HapticFeedback.light()
        updateClip(id: clip.id, isBookmarked: !prev)

        do {
            let authoritative = try await engine.togglePostBookmark(postId: clip.id)
            updateClip(id: clip.id, isBookmarked: authoritative)
        } catch {
            updateClip(id: clip.id, isBookmarked: prev)
        }
    }

    func incrementCommentCount(postId: String) {
        guard let idx = clips.firstIndex(where: { $0.id == postId }) else { return }
        let item = clips[idx]
        clips[idx] = item.updating(commentsCount: item.commentsCount + 1)
    }

    private func updateClip(
        id: String,
        isLiked: Bool? = nil,
        likesCount: Int64? = nil,
        isBookmarked: Bool? = nil
    ) {
        guard let idx = clips.firstIndex(where: { $0.id == id }) else { return }
        clips[idx] = clips[idx].updating(
            likesCount: likesCount,
            isLiked: isLiked,
            isBookmarked: isBookmarked
        )
    }
}

// MARK: - ReelsClipsView

struct ReelsClipsView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @ObservedObject private var layoutMetrics = DeviceLayoutMetrics.shared
    @StateObject private var vm = ReelsClipsViewModel()

    var bottomOverlayPadding: CGFloat = 20

    @State private var activePostId: String?
    @State private var previousActivePostId: String?
    @State private var isMuted: Bool = false
    @State private var commentingClip: FeedPostRecord?
    @State private var sharingClipText: String?

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            if vm.isLoading && vm.clips.isEmpty {
                VStack(spacing: 12) {
                    ProgressView()
                        .tint(.white)
                    Text("Đang tải Reels / Video Clips...")
                        .font(.footnote)
                        .foregroundColor(.white.opacity(0.82))
                }
            } else if let error = vm.errorMessage, !error.isEmpty, vm.clips.isEmpty {
                VStack(spacing: 14) {
                    Image(systemName: "video.slash.fill")
                        .font(.system(size: 38))
                        .foregroundColor(AppPalette.warning)
                    Text("Không thể tải Video Clips")
                        .font(.headline)
                        .foregroundColor(.white)
                    Text(error)
                        .font(.footnote)
                        .foregroundColor(.white.opacity(0.75))
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 28)
                    Button("Thử lại") {
                        Task { await vm.fetchClips() }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle())
                    .padding(.horizontal, 48)
                }
            } else if vm.clips.isEmpty {
                VStack(spacing: 12) {
                    Image(systemName: "film.stack")
                        .font(.system(size: 40))
                        .foregroundColor(.white.opacity(0.8))
                    Text("Chưa có Video Clip nào")
                        .font(.headline)
                        .foregroundColor(.white)
                    Text("Hãy đăng video ở chế độ Clip hoặc kéo xuống để làm mới.")
                        .font(.footnote)
                        .foregroundColor(.white.opacity(0.7))
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 32)
                    Button("Làm mới") {
                        Task { await vm.fetchClips() }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle())
                    .padding(.horizontal, 48)
                }
            } else {
                GeometryReader { proxy in
                    let width = proxy.size.width
                    let height = proxy.size.height
                    if width > 0 && height > 0 {
                        TabView(selection: $activePostId) {
                            ForEach(vm.clips, id: \.id) { clip in
                                let isPageActive = (activePostId == clip.id)
                                    && commentingClip == nil
                                    && sharingClipText == nil
                                ReelClipPageView(
                                    clip: clip,
                                    isActive: isPageActive,
                                    isMuted: $isMuted,
                                    bottomOverlayPadding: bottomOverlayPadding,
                                    onDoubleTapLike: {
                                        Task { await vm.toggleLike(for: clip, forceLike: true) }
                                    },
                                    onToggleLike: {
                                        Task { await vm.toggleLike(for: clip) }
                                    },
                                    onOpenComments: {
                                        HapticFeedback.light()
                                        commentingClip = clip
                                    },
                                    onToggleBookmark: {
                                        Task { await vm.toggleBookmark(for: clip) }
                                    },
                                    onShare: {
                                        HapticFeedback.light()
                                        FeedEventTracker.shared.trackShare(post: clip)
                                        let author = clip.authorDisplayName.isEmpty ? clip.authorUsername : clip.authorDisplayName
                                        let snippet = clip.content.trimmingCharacters(in: .whitespacesAndNewlines)
                                        sharingClipText = snippet.isEmpty
                                            ? "Xem Video Clip của \(author) trên DoffZuck"
                                            : "\(author): \(snippet)"
                                    }
                                )
                                .frame(width: width, height: height)
                                .rotationEffect(.degrees(-90))
                                .frame(width: height, height: width)
                                .tag(Optional(clip.id))
                            }
                        }
                        .frame(width: height, height: width)
                        .rotationEffect(.degrees(90), anchor: .topLeading)
                        .offset(x: width)
                        .tabViewStyle(.page(indexDisplayMode: .never))
                    }
                }
            }
        }
        .task {
            FeedEventTracker.shared.startIfNeeded()
            await vm.loadInitialIfNeeded()
            if activePostId == nil, let first = vm.clips.first {
                activePostId = first.id
            }
        }
        .onChange(of: vm.clips.map(\.id)) { ids in
            if let current = activePostId, ids.contains(current) {
                return
            }
            activePostId = ids.first
        }
        .onChange(of: activePostId) { nextId in
            if let prev = previousActivePostId, prev != nextId {
                FeedEventTracker.shared.endImpression(postId: prev)
            }
            if let nextId, let clip = vm.clips.first(where: { $0.id == nextId }) {
                FeedEventTracker.shared.beginImpression(post: clip)
            }
            previousActivePostId = nextId
        }
        .onDisappear {
            FeedEventTracker.shared.endAllImpressions()
            Task { await FeedEventTracker.shared.flushNow() }
            previousActivePostId = nil
        }
        .sheet(item: $commentingClip) { clip in
            CommentsSheetView(post: clip) {
                vm.incrementCommentCount(postId: clip.id)
                FeedEventTracker.shared.trackComment(post: clip)
            }
            .environmentObject(engineManager)
            .environmentObject(layoutMetrics)
        }
        .sheet(isPresented: Binding(
            get: { sharingClipText != nil },
            set: { if !$0 { sharingClipText = nil } }
        )) {
            if let text = sharingClipText {
                ReelActivityShareSheet(items: [text])
            }
        }
    }
}

// MARK: - Single Full-Screen Reel Page

private struct ReelClipPageView: View {
    let clip: FeedPostRecord
    let isActive: Bool
    @Binding var isMuted: Bool
    let bottomOverlayPadding: CGFloat

    let onDoubleTapLike: () -> Void
    let onToggleLike: () -> Void
    let onOpenComments: () -> Void
    let onToggleBookmark: () -> Void
    let onShare: () -> Void

    @State private var player: AVPlayer?
    @State private var loopObserver: NSObjectProtocol?
    @State private var isHoldPaused: Bool = false
    @State private var showDoubleTapHeart: Bool = false

    private var authorName: String {
        clip.authorDisplayName.isEmpty ? clip.authorUsername : clip.authorDisplayName
    }

    var body: some View {
        ZStack {
            Color.black

            if let player {
                ReelAVPlayerLayerView(player: player)
                    .ignoresSafeArea()
            } else if let thumb = clip.videoThumbnailUrl ?? clip.thumbnailUrl, !thumb.isEmpty {
                ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                    .ignoresSafeArea()
            }

            // Subtle bottom gradient for readable caption & controls
            VStack {
                Spacer()
                LinearGradient(
                    colors: [.clear, Color.black.opacity(0.75)],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: 240)
            }
            .allowsHitTesting(false)

            if isHoldPaused {
                HStack(spacing: 6) {
                    Image(systemName: "pause.fill")
                    Text("Đang tạm dừng")
                        .font(.caption.weight(.semibold))
                }
                .foregroundColor(.white)
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(Color.black.opacity(0.65))
                .clipShape(Capsule())
                .allowsHitTesting(false)
            }

            if showDoubleTapHeart {
                Image(systemName: "heart.fill")
                    .font(.system(size: 86, weight: .bold))
                    .foregroundColor(AppPalette.primary)
                    .shadow(color: .black.opacity(0.35), radius: 10)
                    .transition(.scale.combined(with: .opacity))
                    .allowsHitTesting(false)
            }

            // Gesture surface (double-tap to like, hold to pause, tap to mute/unmute)
            Color.clear
                .contentShape(Rectangle())
                .onTapGesture(count: 2) {
                    triggerDoubleTapHeart()
                    onDoubleTapLike()
                }
                .onTapGesture(count: 1) {
                    HapticFeedback.light()
                    isMuted.toggle()
                    player?.isMuted = isMuted
                }
                .onLongPressGesture(
                    minimumDuration: 0.25,
                    maximumDistance: 30,
                    pressing: { isPressing in
                        if !isPressing && isHoldPaused {
                            isHoldPaused = false
                            syncPlayback()
                        }
                    },
                    perform: {
                        HapticFeedback.light()
                        isHoldPaused = true
                        player?.pause()
                    }
                )

            // Foreground HUD overlay
            VStack {
                Spacer()
                HStack(alignment: .bottom, spacing: 14) {
                    bottomCaptionInfo
                    Spacer(minLength: 8)
                    rightActionRail
                }
                .padding(.horizontal, 16)
                .padding(.bottom, bottomOverlayPadding)
            }
        }
        .onAppear {
            preparePlayerIfNeeded()
            syncPlayback()
        }
        .onChange(of: isActive) { _ in
            syncPlayback()
        }
        .onChange(of: isMuted) { muted in
            player?.isMuted = muted
        }
        .onDisappear {
            teardownPlayer()
        }
    }

    private var bottomCaptionInfo: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                AvatarCircleView(
                    avatarUrl: clip.authorAvatarUrl,
                    displayName: authorName,
                    size: 38
                )
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 4) {
                        Text(authorName)
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(.white)
                            .lineLimit(1)
                        if clip.authorIsVerifiedRealUser {
                            VerifiedRealUserStarBadge(compact: true)
                        }
                    }
                    if !clip.authorUsername.isEmpty {
                        Text("@\(clip.authorUsername)")
                            .font(.caption2)
                            .foregroundColor(.white.opacity(0.78))
                    }
                }
            }

            if !clip.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Text(clip.content)
                    .font(.subheadline)
                    .foregroundColor(.white)
                    .lineLimit(3)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if clip.hasMusic || (clip.musicId?.isEmpty == false) {
                HStack(spacing: 6) {
                    Image(systemName: "music.note")
                        .font(.caption.bold())
                    Text("Âm thanh từ Kho nhạc DoffZuck")
                        .font(.caption2.weight(.semibold))
                        .lineLimit(1)
                }
                .foregroundColor(.white)
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(Color.black.opacity(0.5))
                .clipShape(Capsule())
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var rightActionRail: some View {
        VStack(spacing: 18) {
            railButton(
                icon: clip.isLiked ? "heart.fill" : "heart",
                tint: clip.isLiked ? AppPalette.primary : .white,
                label: "\(clip.likesCount)",
                action: onToggleLike
            )
            railButton(
                icon: "bubble.right.fill",
                tint: .white,
                label: "\(clip.commentsCount)",
                action: onOpenComments
            )
            railButton(
                icon: clip.isBookmarked ? "bookmark.fill" : "bookmark",
                tint: clip.isBookmarked ? AppPalette.warning : .white,
                label: clip.isBookmarked ? "Đã lưu" : "Lưu",
                action: onToggleBookmark
            )
            railButton(
                icon: "square.and.arrow.up.fill",
                tint: .white,
                label: "Chia sẻ",
                action: onShare
            )
            railButton(
                icon: isMuted ? "speaker.slash.fill" : "speaker.wave.2.fill",
                tint: .white,
                label: isMuted ? "Tắt tiếng" : "Âm thanh",
                action: {
                    HapticFeedback.light()
                    isMuted.toggle()
                    player?.isMuted = isMuted
                }
            )
        }
    }

    private func railButton(
        icon: String,
        tint: Color,
        label: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            VStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.system(size: 24, weight: .semibold))
                    .foregroundColor(tint)
                    .shadow(color: .black.opacity(0.45), radius: 4)
                Text(label)
                    .font(.caption2.weight(.semibold))
                    .foregroundColor(.white)
                    .shadow(color: .black.opacity(0.45), radius: 3)
            }
        }
        .buttonStyle(.plain)
    }

    private func preparePlayerIfNeeded() {
        guard player == nil,
              let rawVideo = clip.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines),
              !rawVideo.isEmpty,
              let item = EngineManager.shared.makeProtectedPlayerItem(for: rawVideo) else {
            return
        }

        let created = AVPlayer(playerItem: item)
        created.isMuted = isMuted
        created.actionAtItemEnd = .none

        loopObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: item,
            queue: .main
        ) { [weak created] _ in
            Task { @MainActor in
                guard let created else { return }
                FeedEventTracker.shared.trackLoop(post: clip)
                created.seek(to: .zero)
                if isActive && !isHoldPaused {
                    created.play()
                }
            }
        }

        self.player = created
    }

    private func syncPlayback() {
        if isActive && !isHoldPaused {
            preparePlayerIfNeeded()
            try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
            player?.isMuted = isMuted
            player?.play()
        } else {
            player?.pause()
        }
    }

    private func teardownPlayer() {
        if let loopObserver {
            NotificationCenter.default.removeObserver(loopObserver)
            self.loopObserver = nil
        }
        player?.pause()
        player = nil
    }

    private func triggerDoubleTapHeart() {
        HapticFeedback.medium()
        withAnimation(.spring(response: 0.28, dampingFraction: 0.65)) {
            showDoubleTapHeart = true
        }
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 650_000_000)
            withAnimation(.easeOut(duration: 0.2)) {
                showDoubleTapHeart = false
            }
        }
    }
}

// MARK: - AVPlayerLayer Container

private struct ReelAVPlayerLayerView: UIViewRepresentable {
    let player: AVPlayer

    func makeUIView(context: Context) -> PlayerLayerHostView {
        let view = PlayerLayerHostView()
        view.playerLayer.player = player
        view.playerLayer.videoGravity = .resizeAspectFill
        return view
    }

    func updateUIView(_ uiView: PlayerLayerHostView, context: Context) {
        if uiView.playerLayer.player !== player {
            uiView.playerLayer.player = player
        }
    }

    final class PlayerLayerHostView: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }

        var playerLayer: AVPlayerLayer {
            layer as! AVPlayerLayer
        }
    }
}

private struct ReelActivityShareSheet: UIViewControllerRepresentable {
    let items: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
