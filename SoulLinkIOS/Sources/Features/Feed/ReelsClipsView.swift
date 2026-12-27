import AVFoundation
import Photos
import SwiftUI
import UIKit

// MARK: - Media Download Eligibility

private func canDownloadReelMedia(_ clip: FeedPostRecord) -> Bool {
    let hasMusicTrack = clip.hasMusic || !(clip.musicId?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
    return clip.allowDownload && !hasMusicTrack
}

private struct FloatingHeartBurst: Identifiable {
    let id = UUID()
    let location: CGPoint
    let rotationDegrees: Double
}

// MARK: - Reels ViewModel

@MainActor
private final class ReelsClipsViewModel: ObservableObject {
    @Published var clips: [FeedPostRecord] = []
    @Published var locationByClipId: [String: String] = [:]
    @Published var isLoading: Bool = false
    @Published var isLoadingMore: Bool = false
    @Published var errorMessage: String?
    @Published var downloadNotice: String?

    private var hasLoadedOnce = false
    private var hasMoreClips = true
    private var nextBeforeTs: String?
    private var nextBeforeId: String?
    private var likeInFlightIds: Set<String> = []
    private var bookmarkInFlightIds: Set<String> = []

    func loadInitialIfNeeded() async {
        guard !hasLoadedOnce else { return }
        hasLoadedOnce = true
        await fetchClips()
    }

    func fetchClips() async {
        guard !isLoading else { return }
        isLoading = true
        errorMessage = nil
        hasMoreClips = true
        nextBeforeTs = nil
        nextBeforeId = nil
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
                    if let loc = ((item["location_name"] as? String) ?? (item["location"] as? String))?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !loc.isEmpty {
                        locationByClipId[record.id] = loc
                    }
                }
            }
            clips = loaded
            nextBeforeTs = (data["next_before_ts"] as? String) ?? loaded.last?.createdAt
            nextBeforeId = (data["next_before_id"] as? String) ?? loaded.last?.id
            hasMoreClips = (data["has_more"] as? Bool) ?? (loaded.count >= 10)
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }
    }

    func prefetchMoreIfNeeded(activeId: String?) {
        guard let activeId, !clips.isEmpty, !isLoading, !isLoadingMore, hasMoreClips else { return }
        guard let idx = clips.firstIndex(where: { $0.id == activeId }) else { return }
        let threshold = max(0, Int(floor(Double(clips.count) * 0.7)) - 1)
        guard idx >= threshold else { return }

        isLoadingMore = true
        Task { @MainActor [weak self] in
            guard let self else { return }
            defer { self.isLoadingMore = false }
            do {
                var queryItems: [URLQueryItem] = [
                    URLQueryItem(name: "limit", value: "20"),
                ]
                let beforeTs = nextBeforeTs ?? clips.last?.createdAt
                let beforeId = nextBeforeId ?? clips.last?.id
                if let beforeTs, !beforeTs.isEmpty {
                    queryItems.append(URLQueryItem(name: "before_ts", value: beforeTs))
                }
                if let beforeId, !beforeId.isEmpty {
                    queryItems.append(URLQueryItem(name: "before_id", value: beforeId))
                }
                let path = EngineManager.buildApiPath("/api/v1/posts/clips", queryItems: queryItems)
                let response = try await EngineManager.shared.sendSignedJsonRequest(
                    method: "GET",
                    path: path
                )
                let data = (response["data"] as? [String: Any]) ?? response
                let rawPosts = data["posts"] as? [[String: Any]] ?? []
                let existingIds = Set(self.clips.map { $0.id })
                var appended: [FeedPostRecord] = []
                for item in rawPosts {
                    if let record = FeedPostRecord.fromApiJson(item),
                       !existingIds.contains(record.id),
                       let vUrl = record.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !vUrl.isEmpty {
                        appended.append(record)
                    }
                }
                if !appended.isEmpty {
                    self.clips.append(contentsOf: appended)
                }
                self.nextBeforeTs = (data["next_before_ts"] as? String) ?? appended.last?.createdAt ?? self.nextBeforeTs
                self.nextBeforeId = (data["next_before_id"] as? String) ?? appended.last?.id ?? self.nextBeforeId
                let serverHasMore = (data["has_more"] as? Bool) ?? (rawPosts.count >= 20)
                self.hasMoreClips = serverHasMore && !appended.isEmpty
            } catch {
                // Silent prefetch failure
            }
        }
    }

    func downloadClipToPhotos(_ clip: FeedPostRecord) async {
        guard canDownloadReelMedia(clip) else {
            HapticFeedback.error()
            downloadNotice = clip.hasMusic || !(clip.musicId?.isEmpty ?? true)
                ? "Video có nhạc bản quyền hệ thống nên không thể tải xuống."
                : "Tác giả đã tắt quyền tải xuống video này."
            return
        }
        guard let rawPath = clip.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines),
              !rawPath.isEmpty else {
            return
        }

        let authStatus = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        guard authStatus == .authorized || authStatus == .limited else {
            HapticFeedback.error()
            downloadNotice = "Vui lòng cấp quyền lưu vào Thư viện ảnh trong Cài đặt."
            return
        }

        do {
            let item = try await ProtectedVideoLoader.preparePlayableItem(
                for: rawPath,
                using: EngineManager.shared
            )
            guard let urlAsset = item.asset as? AVURLAsset else {
                throw VideoPlaybackError.playerFailed("Không tìm thấy tệp video cục bộ để lưu.")
            }
            let localUrl = urlAsset.url
            if localUrl.isFileURL {
                try await PHPhotoLibrary.shared().performChanges {
                    PHAssetChangeRequest.creationRequestForAssetFromVideo(atFileURL: localUrl)
                }
                HapticFeedback.success()
                downloadNotice = "Đã lưu video vào Thư viện ảnh."
            } else {
                throw VideoPlaybackError.playerFailed("Định dạng luồng phát trực tiếp không hỗ trợ lưu ngoại tuyến.")
            }
        } catch {
            HapticFeedback.error()
            downloadNotice = ProtectedVideoLoader.formatPlaybackError(error)
        }
    }

    func toggleLike(for clip: FeedPostRecord, forceLike: Bool = false) async {
        guard let engine = EngineManager.shared.engine else { return }
        guard !likeInFlightIds.contains(clip.id) else { return }
        if forceLike && clip.isLiked {
            return
        }
        likeInFlightIds.insert(clip.id)
        defer { likeInFlightIds.remove(clip.id) }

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
        guard !bookmarkInFlightIds.contains(clip.id) else { return }
        bookmarkInFlightIds.insert(clip.id)
        defer { bookmarkInFlightIds.remove(clip.id) }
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

    func setCommentCount(postId: String, count: Int64) {
        guard let idx = clips.firstIndex(where: { $0.id == postId }) else { return }
        let item = clips[idx]
        let clamped = max(0, count)
        if item.commentsCount != clamped {
            clips[idx] = item.updating(commentsCount: clamped)
        }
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
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var vm = ReelsClipsViewModel()

    var bottomOverlayPadding: CGFloat = 20
    var refreshTrigger: Int = 0
    var isTabActive: Bool = true

    @State private var activePostId: String?
    @State private var previousActivePostId: String?
    @State private var isMuted: Bool = false
    @State private var commentingClip: FeedPostRecord?
    @State private var sharingClipTarget: FeedPostRecord?
    @State private var reportingClipTarget: FeedPostRecord?
    @State private var showSearchSheet: Bool = false
    @State private var showCreateClipSheet: Bool = false
    @State private var isGridMode: Bool = false
    @State private var inspectingProfileUserId: String?

    private var activeClipRecord: FeedPostRecord? {
        guard let activePostId else { return vm.clips.first }
        return vm.clips.first { $0.id == activePostId } ?? vm.clips.first
    }

    var body: some View {
        let base = reelsMainZStack
        let withLifecycle = attachReelsLifecycle(to: base)
        return attachReelsSheets(to: withLifecycle)
    }

    @MainActor
    private var reelsMainZStack: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            reelsStateContent
            VStack {
                clipsTopOverlayBar
                Spacer()
            }
            if let notice = vm.downloadNotice, !notice.isEmpty {
                reelsDownloadNoticeBanner(notice)
            }
        }
    }

    @MainActor
    @ViewBuilder
    private var reelsStateContent: some View {
        if vm.isLoading && vm.clips.isEmpty {
            reelsLoadingView
        } else if let error = vm.errorMessage, !error.isEmpty, vm.clips.isEmpty {
            reelsErrorView(error)
        } else if vm.clips.isEmpty {
            reelsEmptyView
        } else if isGridMode {
            ReelsClipsGridOverlayView(
                clips: vm.clips,
                onSelectClip: { chosen in
                    activePostId = chosen.id
                    isGridMode = false
                }
            )
        } else {
            reelsPagerView
        }
    }

    private var reelsLoadingView: some View {
        VStack(spacing: 12) {
            MeyinLoadingView()
                .tint(.white)
            Text("Đang tải Reels / Video Clips...")
                .font(.footnote)
                .foregroundColor(.white.opacity(0.82))
        }
    }

    @MainActor
    private func reelsErrorView(_ error: String) -> some View {
        VStack(spacing: 14) {
            Image(systemName: "video.slash.fill")
                .font(.system(size: 38))
                .foregroundColor(AppPalette.warning)
            Text("Không thể tải Video Clips")
                .font(.headline)
                .foregroundColor(.white)
            Text(verbatim: error)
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
    }

    @MainActor
    private var reelsEmptyView: some View {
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
    }

    @MainActor
    private var reelsPagerView: some View {
        GeometryReader { proxy in
            let width = proxy.size.width
            let height = proxy.size.height
            if width > 0 && height > 0 {
                TabView(selection: $activePostId) {
                    ForEach(vm.clips, id: \.id) { clip in
                        reelClipPage(for: clip, width: width, height: height)
                    }
                }
                .frame(width: height, height: width)
                .rotationEffect(.degrees(90), anchor: .topLeading)
                .offset(x: width)
                .tabViewStyle(.page(indexDisplayMode: .never))
            }
        }
    }

    private var isEffectivelyActive: Bool {
        isTabActive && scenePhase == .active
    }

    private func isClipPageActive(_ clipId: String) -> Bool {
        isEffectivelyActive
            && activePostId == clipId
            && commentingClip == nil
            && sharingClipTarget == nil
            && reportingClipTarget == nil
            && !showSearchSheet
            && !showCreateClipSheet
            && !isGridMode
            && inspectingProfileUserId == nil
    }

    @MainActor
    private func reelClipPage(for clip: FeedPostRecord, width: CGFloat, height: CGFloat) -> some View {
        ReelClipPageView(
            clip: clip,
            locationLabel: vm.locationByClipId[clip.id],
            isActive: isClipPageActive(clip.id),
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
            onDownload: {
                VideoDownloadManager.shared.startDownload(clip: clip)
            },
            onShare: {
                HapticFeedback.light()
                FeedEventTracker.shared.trackShare(post: clip)
                sharingClipTarget = clip
            },
            onOpenAuthorProfile: {
                inspectingProfileUserId = clip.authorId
            },
            onInquireAttachedProduct: { product in
                Task { await inquireProductFromClip(clip: clip, product: product) }
            }
        )
        .frame(width: width, height: height)
        .rotationEffect(.degrees(-90))
        .frame(width: height, height: width)
        .tag(Optional(clip.id))
    }

    @MainActor
    private func reelsDownloadNoticeBanner(_ notice: String) -> some View {
        VStack {
            Text(verbatim: notice)
                .font(.caption.weight(.semibold))
                .foregroundColor(.white)
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(Color.black.opacity(0.78))
                .clipShape(Capsule())
                .padding(.top, 14)
            Spacer()
        }
        .transition(.opacity)
        .task(id: notice) {
            try? await Task.sleep(nanoseconds: 2_600_000_000)
            if vm.downloadNotice == notice {
                vm.downloadNotice = nil
            }
        }
    }

    private var reelsClipIds: [String] {
        vm.clips.map(\.id)
    }

    @MainActor
    private func attachReelsLifecycle<Content: View>(to content: Content) -> some View {
        content
            .task { await handleReelsInitialTask() }
            .onChange(of: isTabActive) { active in handleReelsTabActiveChanged(active) }
            .onChange(of: scenePhase) { newPhase in handleReelsScenePhaseChanged(newPhase) }
            .onChange(of: refreshTrigger) { _ in handleReelsRefresh() }
            .onChange(of: reelsClipIds) { ids in handleClipIdsChanged(ids) }
            .onChange(of: activePostId) { nextId in handleActivePostChanged(nextId) }
            .onDisappear { handleReelsDisappear() }
    }

    @MainActor
    private func attachReelsSheets<Content: View>(to content: Content) -> some View {
        content
            .sheet(item: $commentingClip) { clip in
                reelCommentsSheetContent(for: clip)
            }
            .sheet(item: $sharingClipTarget) { target in
                SharePostToFriendsSheet(post: target) {
                    reportingClipTarget = target
                }
                .environmentObject(engineManager)
            }
            .sheet(item: $reportingClipTarget) { target in
                reelReportSheetContent(for: target)
            }
            .sheet(isPresented: $showSearchSheet) {
                PostSearchSheetView(initialTab: .video, localPosts: vm.clips)
                    .environmentObject(engineManager)
            }
            .sheet(isPresented: $showCreateClipSheet) {
                reelCreateClipSheetContent
            }
            .sheet(isPresented: inspectingProfilePresentedBinding) {
                reelInspectingProfileSheetContent
            }
    }

    @MainActor
    private func handleReelsInitialTask() async {
        FeedEventTracker.shared.startIfNeeded()
        if isEffectivelyActive {
            DozMediaPlayerManager.shared.pauseIfPlaying()
        }
        await vm.loadInitialIfNeeded()
        if activePostId == nil, let first = vm.clips.first {
            activePostId = first.id
        }
    }

    @MainActor
    private func handleReelsTabActiveChanged(_ active: Bool) {
        if active && scenePhase == .active {
            DozMediaPlayerManager.shared.pauseIfPlaying()
        } else {
            FeedEventTracker.shared.endAllImpressions()
            Task { await FeedEventTracker.shared.flushNow() }
        }
    }

    @MainActor
    private func handleReelsScenePhaseChanged(_ phase: ScenePhase) {
        guard phase != .active else { return }
        FeedEventTracker.shared.endAllImpressions()
        Task { await FeedEventTracker.shared.flushNow() }
    }

    @MainActor
    private func handleReelsRefresh() {
        activePostId = nil
        previousActivePostId = nil
        Task {
            await vm.fetchClips()
            if let first = vm.clips.first {
                withAnimation(.easeOut(duration: 0.25)) {
                    activePostId = first.id
                }
            }
        }
    }

    @MainActor
    private func handleClipIdsChanged(_ ids: [String]) {
        if let current = activePostId, ids.contains(current) {
            return
        }
        activePostId = ids.first
    }

    @MainActor
    private func handleActivePostChanged(_ nextId: String?) {
        if let prev = previousActivePostId, prev != nextId {
            FeedEventTracker.shared.endImpression(postId: prev)
        }
        if let nextId, let clip = vm.clips.first(where: { $0.id == nextId }) {
            FeedEventTracker.shared.beginImpression(post: clip)
        }
        previousActivePostId = nextId
        vm.prefetchMoreIfNeeded(activeId: nextId)
    }

    @MainActor
    private func handleReelsDisappear() {
        FeedEventTracker.shared.endAllImpressions()
        Task { await FeedEventTracker.shared.flushNow() }
        previousActivePostId = nil
    }

    private var inspectingProfilePresentedBinding: Binding<Bool> {
        Binding(
            get: { inspectingProfileUserId != nil },
            set: { isPresented in
                if !isPresented { inspectingProfileUserId = nil }
            }
        )
    }

    @MainActor
    private func reelCommentsSheetContent(for clip: FeedPostRecord) -> some View {
        CommentsSheetView(
            post: clip,
            onCommentAdded: {
                vm.incrementCommentCount(postId: clip.id)
                FeedEventTracker.shared.trackComment(post: clip)
            },
            onCommentsCountSynced: { (syncedCount: Int64) in
                vm.setCommentCount(postId: clip.id, count: syncedCount)
            }
        )
        .environmentObject(engineManager)
        .environmentObject(layoutMetrics)
    }

    @MainActor
    private func reelReportSheetContent(for target: FeedPostRecord) -> some View {
        ReportSheetView(
            reportedUserId: target.authorId,
            reportedDisplayName: target.authorDisplayName.isEmpty ? target.authorUsername : target.authorDisplayName,
            targetType: "public_video"
        )
        .environmentObject(engineManager)
    }

    @MainActor
    private var reelCreateClipSheetContent: some View {
        CreatePostSheetView { created in
            if let vUrl = created.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines), !vUrl.isEmpty {
                vm.clips.removeAll { $0.id == created.id }
                vm.clips.insert(created, at: 0)
                activePostId = created.id
                isGridMode = false
            }
        }
        .environmentObject(engineManager)
        .environmentObject(layoutMetrics)
    }

    @MainActor
    @ViewBuilder
    private var reelInspectingProfileSheetContent: some View {
        if let uid = inspectingProfileUserId {
            NavigationStack {
                PublicUserProfileView(userId: uid) { target in
                    inspectingProfileUserId = nil
                    engineManager.activeChatSwitchTarget = target
                }
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Đóng") { inspectingProfileUserId = nil }
                    }
                }
            }
        }
    }

    private var clipsTopOverlayBar: some View {
        HStack(spacing: 8) {
            Text("Clips")
                .font(.subheadline.weight(.bold))
                .foregroundColor(.white)
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(Color.black.opacity(0.42))
                .clipShape(Capsule())
                .overlay(
                    Capsule()
                        .stroke(Color.white.opacity(0.18), lineWidth: 0.6)
                )

            Spacer(minLength: 4)

            Button {
                HapticFeedback.light()
                showCreateClipSheet = true
            } label: {
                HStack(spacing: 4) {
                    Image(systemName: "plus")
                        .font(.caption.weight(.bold))
                    Text("Đăng Clip")
                        .font(.caption.weight(.semibold))
                }
                .foregroundColor(.white)
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(Color.white.opacity(0.18))
                .clipShape(Capsule())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Đăng Clip")

            Button {
                HapticFeedback.light()
                isGridMode.toggle()
            } label: {
                Image(systemName: isGridMode ? "rectangle.fill" : "square.grid.2x2")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(.white)
                    .frame(width: 36, height: 36)
                    .background(Color.white.opacity(0.16))
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isGridMode ? "Chế độ toàn màn hình" : "Chế độ lưới")

            Button {
                HapticFeedback.light()
                showSearchSheet = true
            } label: {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(.white)
                    .frame(width: 36, height: 36)
                    .background(Color.white.opacity(0.16))
                    .clipShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Tìm kiếm Video")

            Menu {
                Button {
                    Task { await vm.fetchClips() }
                } label: {
                    Label("Làm mới Clips", systemImage: "arrow.clockwise")
                }
                Button {
                    isMuted.toggle()
                } label: {
                    Label(isMuted ? "Bật âm thanh" : "Tắt tiếng", systemImage: isMuted ? "speaker.wave.2.fill" : "speaker.slash.fill")
                }
                Button {
                    isGridMode.toggle()
                } label: {
                    Label(isGridMode ? "Xem toàn màn hình" : "Xem dạng lưới", systemImage: isGridMode ? "rectangle.fill" : "square.grid.2x2")
                }
                if let current = activeClipRecord {
                    Divider()
                    Button {
                        sharingClipTarget = current
                    } label: {
                        Label("Chia sẻ Clip", systemImage: "square.and.arrow.up")
                    }
                    Button(role: .destructive) {
                        reportingClipTarget = current
                    } label: {
                        Label("Báo cáo Clip", systemImage: "flag")
                    }
                }
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundColor(.white)
                    .rotationEffect(.degrees(90))
                    .frame(width: 36, height: 36)
                    .background(Color.white.opacity(0.16))
                    .clipShape(Circle())
            }
            .accessibilityLabel("Tùy chọn khác")
        }
        .padding(.horizontal, 14)
        .padding(.top, 8)
    }

    private func inquireProductFromClip(clip: FeedPostRecord, product: AttachedProductSummaryRecord) async {
        let myId = engineManager.currentProfile?.id ?? ""
        guard clip.authorId.caseInsensitiveCompare(myId) != .orderedSame else { return }
        let target = ChatConversationTarget(
            kind: .direct,
            targetId: clip.authorId,
            title: clip.authorDisplayName.isEmpty ? clip.authorUsername : clip.authorDisplayName,
            subtitle: "@\(clip.authorUsername)",
            avatarUrl: clip.authorAvatarUrl,
            isOnline: false,
            isVerified: clip.authorIsVerifiedRealUser
        )
        let payloadDict: [String: Any] = [
            "item_id": product.id,
            "title": product.title,
            "price": product.price,
            "thumbnail_url": product.thumbnailUrl ?? "",
            "note": "Chào bạn, mình quan tâm sản phẩm \"\(product.title)\" từ Video của bạn trên Meyin.",
        ]
        if let data = try? JSONSerialization.data(withJSONObject: payloadDict, options: []),
           let json = String(data: data, encoding: .utf8) {
            _ = try? await engineManager.sendDirectMessage(
                peerId: clip.authorId,
                messageType: "PRODUCT_INQUIRY",
                content: json
            )
        }
        engineManager.activeChatSwitchTarget = target
    }
}

// MARK: - Single Full-Screen OLED Reel Page (Vertical + Horizontal + 3 TikTok Gestures)

private struct ReelClipPageView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.scenePhase) private var scenePhase

    let clip: FeedPostRecord
    var locationLabel: String? = nil
    let isActive: Bool
    @Binding var isMuted: Bool
    let bottomOverlayPadding: CGFloat

    let onDoubleTapLike: () -> Void
    let onToggleLike: () -> Void
    let onOpenComments: () -> Void
    let onToggleBookmark: () -> Void
    let onDownload: () -> Void
    let onShare: () -> Void
    var onOpenAuthorProfile: () -> Void = {}
    var onInquireAttachedProduct: (AttachedProductSummaryRecord) -> Void = { _ in }

    @State private var player: AVPlayer?
    @State private var preparePlayerTask: Task<Void, Never>?
    @State private var loopObserver: NSObjectProtocol?
    @State private var timeObserverToken: Any?
    @State private var isHoldPaused: Bool = false
    @State private var isManuallyPaused: Bool = false

    @State private var floatingHearts: [FloatingHeartBurst] = []
    @State private var lastTapDate: Date = .distantPast
    @State private var lastLongPressEndedAt: Date = .distantPast
    @State private var pendingSingleTapTask: Task<Void, Never>?

    @State private var currentSeconds: Double = 0
    @State private var durationSeconds: Double = 0
    @State private var isScrubbing: Bool = false
    @State private var scrubSeconds: Double = 0
    @State private var scrubStartSeconds: Double = 0
    @State private var isHorizontalScrubbing: Bool = false
    @State private var showSeekbarOverlay: Bool = false
    @State private var seekbarAutoHideTask: Task<Void, Never>?
    @State private var captionExpanded: Bool = false

    private var canPlayNow: Bool {
        isActive && scenePhase == .active && !isHoldPaused && !isManuallyPaused
    }

    private var authorName: String {
        clip.authorDisplayName.isEmpty ? clip.authorUsername : clip.authorDisplayName
    }

    private var isOwnClip: Bool {
        guard let myId = engineManager.currentProfile?.id, !myId.isEmpty else { return false }
        return clip.authorId.caseInsensitiveCompare(myId) == .orderedSame
    }

    private var isAuthorVerified: Bool {
        isOwnClip ? (engineManager.currentProfile?.isVerifiedRealUser ?? clip.authorIsVerifiedRealUser) : clip.authorIsVerifiedRealUser
    }

    var body: some View {
        GeometryReader { geo in
            ZStack {
                Color.black

                if let thumb = clip.videoThumbnailUrl ?? clip.thumbnailUrl, !thumb.isEmpty {
                    ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fit)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(Color.black)
                        .ignoresSafeArea()
                }

                if let player {
                    ReelAVPlayerLayerView(player: player)
                        .ignoresSafeArea()
                }

                // Bottom OLED readability gradient
                VStack {
                    Spacer()
                    LinearGradient(
                        colors: [.clear, Color.black.opacity(0.45), Color.black.opacity(0.84)],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                    .frame(height: 250)
                }
                .allowsHitTesting(false)

                // Center Play/Pause status indicator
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
                } else if isManuallyPaused {
                    Image(systemName: "play.fill")
                        .font(.system(size: 46, weight: .bold))
                        .foregroundColor(.white.opacity(0.85))
                        .shadow(color: .black.opacity(0.5), radius: 10)
                        .allowsHitTesting(false)
                }

                // 3 TikTok Gesture Layer:
                // 1) Long press -> pause, release -> resume
                // 2) Double / multi-tap -> floating heart burst at finger position + like API
                // 3) Horizontal drag -> fast scrub seekbar (auto-hide after 2s)
                Color.clear
                    .contentShape(Rectangle())
                    .onLongPressGesture(
                        minimumDuration: 0.22,
                        maximumDistance: 28,
                        pressing: { isPressing in
                            if !isPressing && isHoldPaused {
                                isHoldPaused = false
                                lastLongPressEndedAt = Date()
                                syncPlayback()
                            }
                        },
                        perform: {
                            pendingSingleTapTask?.cancel()
                            HapticFeedback.light()
                            isHoldPaused = true
                            player?.pause()
                        }
                    )
                    .simultaneousGesture(
                        SpatialTapGesture(count: 1)
                            .onEnded { value in
                                guard Date().timeIntervalSince(lastLongPressEndedAt) > 0.2 else { return }
                                handleTap(at: value.location)
                            }
                    )
                    .simultaneousGesture(
                        DragGesture(minimumDistance: 16, coordinateSpace: .local)
                            .onChanged { value in
                                guard !isHoldPaused else { return }
                                let dx = value.translation.width
                                let dy = value.translation.height
                                if !isHorizontalScrubbing {
                                    guard abs(dx) > abs(dy) * 1.35, durationSeconds > 0.5 else { return }
                                    isHorizontalScrubbing = true
                                    isScrubbing = true
                                    scrubStartSeconds = currentSeconds
                                    revealSeekbarOverlay(autoHide: false)
                                }
                                let span = max(geo.size.width, 220)
                                let delta = Double(dx / span) * min(max(durationSeconds, 10), 90)
                                scrubSeconds = max(0, min(durationSeconds, scrubStartSeconds + delta))
                            }
                            .onEnded { _ in
                                guard isHorizontalScrubbing else { return }
                                isHorizontalScrubbing = false
                                seekPlayer(toSeconds: scrubSeconds)
                                isScrubbing = false
                                revealSeekbarOverlay(autoHide: true)
                            }
                    )

                // Floating hearts spawned at exact tap coordinates
                ForEach(floatingHearts) { burst in
                    FloatingHeartBurstView(burst: burst)
                        .allowsHitTesting(false)
                }

                // Foreground HUD overlay (clean shadow icons, zero heavy circles)
                VStack(spacing: 8) {
                    Spacer()

                    if isHorizontalScrubbing {
                        Text("\(formatMediaTime(scrubSeconds)) / \(formatMediaTime(durationSeconds))")
                            .font(.subheadline.bold().monospacedDigit())
                            .foregroundColor(.white)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 5)
                            .background(Color.black.opacity(0.75))
                            .clipShape(Capsule())
                    }

                    HStack(alignment: .bottom, spacing: 14) {
                        bottomCaptionInfo
                        Spacer(minLength: 8)
                        rightActionRail
                    }

                    if (showSeekbarOverlay || isScrubbing) && durationSeconds > 0.2 {
                        reelsThinSeekbar(trackWidth: max(120, geo.size.width - 32))
                            .transition(.opacity)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, bottomOverlayPadding)
            }
        }
        .onAppear {
            if canPlayNow {
                syncPlayback()
            } else {
                player?.pause()
            }
        }
        .onChange(of: isActive) { active in
            if !active {
                pendingSingleTapTask?.cancel()
                pendingSingleTapTask = nil
                isManuallyPaused = false
                isHoldPaused = false
                showSeekbarOverlay = false
                seekbarAutoHideTask?.cancel()
                teardownPlayer()
            } else {
                syncPlayback()
            }
        }
        .onChange(of: scenePhase) { newPhase in
            if newPhase != .active {
                pendingSingleTapTask?.cancel()
                pendingSingleTapTask = nil
                preparePlayerTask?.cancel()
                preparePlayerTask = nil
                isHoldPaused = false
                player?.pause()
                AudioPlaybackCoordinator.shared.releaseFocus(owner: .video(id: clip.id), deactivateSession: true)
            } else {
                syncPlayback()
            }
        }
        .onChange(of: isMuted) { muted in
            player?.isMuted = muted
            if !muted && canPlayNow {
                AudioPlaybackCoordinator.shared.claimVideoFocus(id: clip.id, hasSound: true)
            } else if muted {
                AudioPlaybackCoordinator.shared.releaseFocus(owner: .video(id: clip.id), deactivateSession: true)
            }
        }
        .onReceive(AudioPlaybackCoordinator.shared.yieldVideoPublisher) { exceptId in
            guard exceptId != clip.id else { return }
            if player != nil || preparePlayerTask != nil {
                isManuallyPaused = true
                player?.pause()
            }
        }
        .onDisappear {
            pendingSingleTapTask?.cancel()
            seekbarAutoHideTask?.cancel()
            teardownPlayer()
        }
    }

    private var bottomCaptionInfo: some View {
        VStack(alignment: .leading, spacing: 7) {
            Button {
                HapticFeedback.light()
                onOpenAuthorProfile()
            } label: {
                HStack(spacing: 8) {
                    AvatarCircleView(
                        avatarUrl: clip.authorAvatarUrl,
                        displayName: authorName,
                        size: 36
                    )
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 4) {
                            Text(authorName)
                                .font(.subheadline.weight(.bold))
                                .foregroundColor(.white)
                                .shadow(color: .black.opacity(0.7), radius: 3, x: 0, y: 1)
                                .lineLimit(1)
                            if isAuthorVerified {
                                VerifiedRealUserStarBadge(compact: true)
                            }
                        }
                        if !clip.authorUsername.isEmpty {
                            let metaText = buildClipMetaLine()
                            Text(verbatim: metaText)
                                .font(.caption2)
                                .foregroundColor(.white.opacity(0.84))
                                .shadow(color: .black.opacity(0.7), radius: 3, x: 0, y: 1)
                                .lineLimit(2)
                        }
                    }
                }
            }
            .buttonStyle(.plain)

            if let product = clip.attachedProduct, !isOwnClip {
                Button {
                    HapticFeedback.light()
                    onInquireAttachedProduct(product)
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "bag.fill")
                            .font(.caption2)
                        Text("\(product.title) · \(MarketCategoryOption.formatVndPrice(product.price))")
                            .font(.caption2.weight(.bold))
                            .lineLimit(1)
                        Text("Hỏi mua")
                            .font(.caption2.weight(.heavy))
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(AppPalette.primary)
                            .clipShape(Capsule())
                    }
                    .foregroundColor(.white)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(Color.black.opacity(0.65))
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }

            if !clip.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Text(clip.content)
                    .font(.subheadline)
                    .foregroundColor(.white)
                    .shadow(color: .black.opacity(0.7), radius: 3, x: 0, y: 1)
                    .lineLimit(captionExpanded ? nil : 2)
                    .fixedSize(horizontal: false, vertical: true)
                    .onTapGesture {
                        withAnimation(.easeInOut(duration: 0.15)) {
                            captionExpanded.toggle()
                        }
                    }
            }

            if clip.hasMusic || !(clip.musicId?.isEmpty ?? true) {
                HStack(spacing: 6) {
                    Image(systemName: "music.note")
                        .font(.caption2.bold())
                    Text("Âm thanh từ Kho nhạc Meyin")
                        .font(.caption2.weight(.semibold))
                        .lineLimit(1)
                }
                .foregroundColor(.white)
                .shadow(color: .black.opacity(0.7), radius: 3, x: 0, y: 1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func buildClipMetaLine() -> String {
        let timeLabel = VietnameseTimeFormatter.relative(from: clip.createdAt)
        let privacyLabel: String = {
            switch clip.visibility.uppercased() {
            case "FRIENDS": return "Bạn bè"
            case "PRIVATE", "ONLY_ME": return "Chỉ mình tôi"
            case "COUPLE": return "Couple"
            default: return "Công khai"
            }
        }()
        let parts = [
            "@\(clip.authorUsername)",
            timeLabel,
            locationLabel ?? "",
            privacyLabel,
        ].filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
        return parts.joined(separator: " • ")
    }

    private var rightActionRail: some View {
        VStack(spacing: 16) {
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
                icon: "square.and.arrow.up.fill",
                tint: .white,
                label: "Chia sẻ",
                action: onShare
            )
            railButton(
                icon: clip.isBookmarked ? "bookmark.fill" : "bookmark",
                tint: clip.isBookmarked ? AppPalette.warning : .white,
                label: clip.isBookmarked ? "Đã lưu" : "Lưu",
                action: onToggleBookmark
            )
            if canDownloadReelMedia(clip) {
                railButton(
                    icon: "arrow.down.to.line",
                    tint: .white,
                    label: "Tải về",
                    action: onDownload
                )
            }
            railButton(
                icon: isMuted ? "speaker.slash.fill" : "speaker.wave.2.fill",
                tint: .white,
                label: isMuted ? "Tắt loa" : "Âm thanh",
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
            VStack(alignment: .center, spacing: 3) {
                Image(systemName: icon)
                    .font(.system(size: 24, weight: .semibold))
                    .foregroundColor(tint)
                    .frame(width: 30, height: 28, alignment: .center)
                    .shadow(color: .black.opacity(0.68), radius: 4, x: 0, y: 1)
                Text(label)
                    .font(.caption2.weight(.semibold))
                    .foregroundColor(.white)
                    .multilineTextAlignment(.center)
                    .lineLimit(1)
                    .minimumScaleFactor(0.75)
                    .frame(maxWidth: .infinity, alignment: .center)
                    .shadow(color: .black.opacity(0.68), radius: 3, x: 0, y: 1)
            }
            .frame(width: 56, alignment: .center)
            .padding(.vertical, 2)
        }
        .buttonStyle(.plain)
    }

    private func reelsThinSeekbar(trackWidth: CGFloat) -> some View {
        let displaySec = isScrubbing ? scrubSeconds : currentSeconds
        let safeDuration = max(durationSeconds, 0.1)
        let fraction = max(0, min(1, displaySec / safeDuration))

        return VStack(spacing: 4) {
            HStack {
                Spacer()
                Text("\(formatMediaTime(displaySec)) / \(formatMediaTime(durationSeconds))")
                    .font(.caption2.bold().monospacedDigit())
                    .foregroundColor(.white)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(Color.black.opacity(0.68))
                    .clipShape(Capsule())
            }

            ZStack(alignment: .leading) {
                Capsule()
                    .fill(Color.white.opacity(0.28))
                    .frame(height: isScrubbing ? 4.5 : 2.5)

                Capsule()
                    .fill(Color.white)
                    .frame(width: max(0, trackWidth * fraction), height: isScrubbing ? 4.5 : 2.5)

                Circle()
                    .fill(Color.white)
                    .frame(width: isScrubbing ? 12 : 8, height: isScrubbing ? 12 : 8)
                    .offset(x: max(0, min(trackWidth - (isScrubbing ? 12 : 8), trackWidth * fraction - (isScrubbing ? 6 : 4))))
            }
            .frame(height: 24)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        isScrubbing = true
                        revealSeekbarOverlay(autoHide: false)
                        let pct = max(0, min(1, Double(value.location.x / trackWidth)))
                        scrubSeconds = pct * safeDuration
                    }
                    .onEnded { _ in
                        seekPlayer(toSeconds: scrubSeconds)
                        isScrubbing = false
                        revealSeekbarOverlay(autoHide: true)
                    }
            )
        }
    }

    // MARK: - Gestures & Seekbar Helpers

    private func handleTap(at location: CGPoint) {
        let now = Date()
        if now.timeIntervalSince(lastTapDate) <= 0.28 {
            pendingSingleTapTask?.cancel()
            lastTapDate = now
            spawnHeart(at: location)
            HapticFeedback.medium()
            onDoubleTapLike()
        } else {
            lastTapDate = now
            pendingSingleTapTask?.cancel()
            pendingSingleTapTask = Task { @MainActor in
                try? await Task.sleep(nanoseconds: 270_000_000)
                guard !Task.isCancelled else { return }
                togglePlayPauseAndRevealSeekbar()
            }
        }
    }

    private func togglePlayPauseAndRevealSeekbar() {
        HapticFeedback.light()
        isManuallyPaused.toggle()
        syncPlayback()
        revealSeekbarOverlay(autoHide: true)
    }

    private func revealSeekbarOverlay(autoHide: Bool) {
        withAnimation(.easeInOut(duration: 0.16)) {
            showSeekbarOverlay = true
        }
        seekbarAutoHideTask?.cancel()
        guard autoHide else { return }
        seekbarAutoHideTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 2_000_000_000)
            guard !Task.isCancelled, !isScrubbing, !isHorizontalScrubbing else { return }
            withAnimation(.easeOut(duration: 0.2)) {
                showSeekbarOverlay = false
            }
        }
    }

    private func spawnHeart(at location: CGPoint) {
        if floatingHearts.count >= 12 {
            floatingHearts.removeFirst()
        }
        let burst = FloatingHeartBurst(
            location: location,
            rotationDegrees: Double.random(in: -18...18)
        )
        floatingHearts.append(burst)
        let burstId = burst.id
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 780_000_000)
            floatingHearts.removeAll { $0.id == burstId }
        }
    }

    private func seekPlayer(toSeconds target: Double) {
        guard let player else { return }
        let clamped = max(0, min(durationSeconds, target))
        currentSeconds = clamped
        let cmTime = CMTime(seconds: clamped, preferredTimescale: 600)
        player.seek(to: cmTime, toleranceBefore: .zero, toleranceAfter: .zero)
    }

    private func formatMediaTime(_ seconds: Double) -> String {
        guard seconds.isFinite && seconds >= 0 else { return "00:00" }
        let total = Int(seconds.rounded(.down))
        let mins = total / 60
        let secs = total % 60
        return String(format: "%02d:%02d", mins, secs)
    }

    // MARK: - Player Lifecycle

    private func preparePlayerIfNeeded() {
        guard canPlayNow,
              player == nil,
              preparePlayerTask == nil,
              let rawVideo = clip.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines),
              !rawVideo.isEmpty else {
            return
        }

        preparePlayerTask = Task { @MainActor in
            defer { preparePlayerTask = nil }
            // Let tab opacity transition finish cleanly before heavy video decode/download starts.
            try? await Task.sleep(nanoseconds: MeyinMotion.tabTransitionDelayNs)
            guard !Task.isCancelled, canPlayNow, player == nil else { return }
            let item: AVPlayerItem
            if let prepared = try? await ProtectedVideoLoader.preparePlayableItem(
                for: rawVideo,
                using: EngineManager.shared,
                configureAudio: !isMuted && canPlayNow
            ) {
                item = prepared
            } else if let fallback = EngineManager.shared.makeProtectedPlayerItem(for: rawVideo) {
                item = fallback
            } else {
                return
            }

            guard !Task.isCancelled, canPlayNow, player == nil else { return }
            let created = AVPlayer(playerItem: item)
            created.isMuted = isMuted
            created.actionAtItemEnd = .none

            let interval = CMTime(seconds: 0.25, preferredTimescale: 600)
            timeObserverToken = created.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak created] time in
                Task { @MainActor in
                    let sec = CMTimeGetSeconds(time)
                    if sec.isFinite && sec >= 0 && !isScrubbing {
                        currentSeconds = sec
                    }
                    if let durTime = created?.currentItem?.duration, durTime.isNumeric {
                        let durSec = CMTimeGetSeconds(durTime)
                        if durSec.isFinite && durSec > 0 {
                            durationSeconds = durSec
                        }
                    }
                }
            }

            loopObserver = NotificationCenter.default.addObserver(
                forName: .AVPlayerItemDidPlayToEndTime,
                object: item,
                queue: .main
            ) { [weak created] _ in
                Task { @MainActor in
                    guard let created else { return }
                    FeedEventTracker.shared.trackLoop(post: clip)
                    created.seek(to: .zero)
                    currentSeconds = 0
                    if canPlayNow {
                        created.play()
                    }
                }
            }

            self.player = created
            syncPlayback()
        }
    }

    private func syncPlayback() {
        if canPlayNow {
            preparePlayerIfNeeded()
            guard player != nil else { return }
            if !isMuted {
                AudioPlaybackCoordinator.shared.claimVideoFocus(id: clip.id, hasSound: true)
            }
            player?.isMuted = isMuted
            player?.play()
        } else {
            preparePlayerTask?.cancel()
            preparePlayerTask = nil
            player?.pause()
            AudioPlaybackCoordinator.shared.releaseFocus(owner: .video(id: clip.id), deactivateSession: true)
        }
    }

    private func teardownPlayer() {
        preparePlayerTask?.cancel()
        preparePlayerTask = nil
        if let token = timeObserverToken, let p = player {
            p.removeTimeObserver(token)
            timeObserverToken = nil
        }
        if let loopObserver {
            NotificationCenter.default.removeObserver(loopObserver)
            self.loopObserver = nil
        }
        player?.pause()
        player?.replaceCurrentItem(with: nil)
        player = nil
        AudioPlaybackCoordinator.shared.releaseFocus(owner: .video(id: clip.id), deactivateSession: true)
    }
}

private struct FloatingHeartBurstView: View {
    let burst: FloatingHeartBurst

    @State private var scale: CGFloat = 0.35
    @State private var opacity: Double = 0.95
    @State private var yOffset: CGFloat = 0

    var body: some View {
        Image(systemName: "heart.fill")
            .font(.system(size: 74, weight: .bold))
            .foregroundColor(AppPalette.primary)
            .shadow(color: .black.opacity(0.42), radius: 8)
            .rotationEffect(.degrees(burst.rotationDegrees))
            .scaleEffect(scale)
            .opacity(opacity)
            .position(x: burst.location.x, y: burst.location.y + yOffset)
            .onAppear {
                withAnimation(.spring(response: 0.28, dampingFraction: 0.58)) {
                    scale = 1.15
                }
                withAnimation(.easeOut(duration: 0.72)) {
                    yOffset = -56
                    opacity = 0
                }
            }
    }
}

// MARK: - AVPlayerLayer Container (Supports both Vertical 9:16 and Horizontal 16:9 on OLED Black)

private struct ReelAVPlayerLayerView: UIViewRepresentable {
    let player: AVPlayer

    func makeUIView(context: Context) -> PlayerLayerHostView {
        let view = PlayerLayerHostView()
        view.backgroundColor = .black
        view.playerLayer?.player = player
        view.playerLayer?.videoGravity = .resizeAspect
        return view
    }

    func updateUIView(_ uiView: PlayerLayerHostView, context: Context) {
        if uiView.playerLayer?.player !== player {
            uiView.playerLayer?.player = player
        }
    }

    final class PlayerLayerHostView: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }

        var playerLayer: AVPlayerLayer? {
            layer as? AVPlayerLayer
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

private struct ReelsClipsGridOverlayView: View {
    let clips: [FeedPostRecord]
    let onSelectClip: (FeedPostRecord) -> Void

    private let columns = [
        GridItem(.flexible(), spacing: 4),
        GridItem(.flexible(), spacing: 4),
        GridItem(.flexible(), spacing: 4),
    ]

    var body: some View {
        ScrollView {
            LazyVGrid(columns: columns, spacing: 4) {
                ForEach(clips, id: \.id) { clip in
                    Button {
                        HapticFeedback.light()
                        onSelectClip(clip)
                    } label: {
                        GeometryReader { geo in
                            ZStack(alignment: .bottomLeading) {
                                Color(white: 0.12)
                                if let thumb = clip.videoThumbnailUrl ?? clip.thumbnailUrl ?? clip.imageUrls.first,
                                   !thumb.isEmpty {
                                    ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                                        .frame(width: geo.size.width, height: geo.size.height)
                                        .clipped()
                                } else {
                                    Image(systemName: "play.rectangle.fill")
                                        .foregroundColor(.white.opacity(0.6))
                                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                                }

                                LinearGradient(
                                    colors: [.clear, Color.black.opacity(0.72)],
                                    startPoint: .center,
                                    endPoint: .bottom
                                )

                                VStack(alignment: .leading, spacing: 2) {
                                    if !clip.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                                        Text(clip.content)
                                            .font(.system(size: 10, weight: .semibold))
                                            .foregroundColor(.white)
                                            .lineLimit(1)
                                    }
                                    HStack(spacing: 3) {
                                        Image(systemName: "play.fill")
                                            .font(.system(size: 8))
                                        Text("\(clip.likesCount)")
                                            .font(.system(size: 10, weight: .semibold))
                                    }
                                    .foregroundColor(.white.opacity(0.9))
                                }
                                .padding(6)
                            }
                            .frame(width: geo.size.width, height: geo.size.height)
                            .clipped()
                        }
                        .aspectRatio(0.72, contentMode: .fit)
                        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 6)
            .padding(.top, 56)
            .padding(.bottom, 100)
        }
        .background(Color.black.ignoresSafeArea())
    }
}
