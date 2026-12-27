import SwiftUI

enum PostSearchTab: String, CaseIterable, Identifiable {
    case video = "Video (Clips)"
    case post = "Bài viết"

    var id: String { rawValue }

    var apiType: String {
        switch self {
        case .video: return "video"
        case .post: return "post"
        }
    }
}

enum BilingualSearchMatcher {
    static func normalize(_ input: String) -> String {
        let folded = input.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: Locale(identifier: "vi_VN"))
        let replaced = folded.replacingOccurrences(of: "đ", with: "d").replacingOccurrences(of: "Đ", with: "d")
        return replaced
            .components(separatedBy: CharacterSet.alphanumerics.inverted)
            .filter { !$0.isEmpty }
            .joined(separator: " ")
    }

    static func matches(query: String, post: FeedPostRecord) -> Bool {
        let normQ = normalize(query)
        guard !normQ.isEmpty else { return false }
        let tokens = normQ.split(separator: " ").map(String.init)
        let haystack = normalize("\(post.content) \(post.authorDisplayName) \(post.authorUsername)")
        if haystack.contains(normQ) { return true }
        return tokens.allSatisfy { haystack.contains($0) }
    }
}

/// Bottom Sheet tìm kiếm Video (Clips) & Bài viết thông minh không dấu (tương đương `PostSearchBottomSheet.kt`).
struct PostSearchSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    var initialTab: PostSearchTab = .video
    var localPosts: [FeedPostRecord] = []
    var onOpenPeopleSearch: (() -> Void)? = nil

    @State private var selectedTab: PostSearchTab = .video
    @State private var query: String = ""
    @State private var isSearching: Bool = false
    @State private var remoteResults: [FeedPostRecord] = []
    @State private var recentKeywords: [String] = []
    @State private var selectedVideoPost: FeedPostRecord?
    @State private var selectedImagePost: FeedPostRecord?
    @State private var selectedDetailPost: FeedPostRecord?
    @State private var searchTask: Task<Void, Never>?

    private static let historyDefaultsKey = "com.doffzuck.ios.post_search_history_v1"

    private var displayedResults: [FeedPostRecord] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }

        var combined = remoteResults
        let existingIds = Set(combined.map(\.id))
        let localMatches = localPosts.filter { post in
            !existingIds.contains(post.id) && BilingualSearchMatcher.matches(query: trimmed, post: post)
        }
        combined.append(contentsOf: localMatches)

        return combined.filter { post in
            let hasVideo = !(post.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            switch selectedTab {
            case .video:
                return hasVideo || post.postKind.caseInsensitiveCompare("clip") == .orderedSame
            case .post:
                return true
            }
        }
    }

    var body: some View {
        let base = searchMainContent
        let withLifecycle = attachSearchLifecycle(to: base)
        return attachSearchModals(to: withLifecycle)
    }

    private var searchMainContent: some View {
        VStack(spacing: 0) {
            searchHeaderBar

            VStack(spacing: 12) {
                MeyinSegmentedControl(
                    options: PostSearchTab.allCases.map(\.rawValue),
                    selectedIndex: selectedTab == .video ? 0 : 1,
                    onSelect: { idx in
                        selectedTab = idx == 0 ? .video : .post
                    },
                    height: 36,
                    cornerRadius: 10
                )
                .padding(.horizontal, 16)

                searchInputField
                    .padding(.horizontal, 16)

                if let onOpenPeopleSearch {
                    peopleSearchRow(onOpenPeopleSearch: onOpenPeopleSearch)
                        .padding(.horizontal, 16)
                }
            }
            .padding(.top, 12)
            .padding(.bottom, 12)

            searchResultsScroll
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(AppPalette.background.ignoresSafeArea())
    }

    private var searchHeaderBar: some View {
        ZStack {
            Text("Tìm kiếm")
                .font(.headline.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)
                .frame(maxWidth: .infinity)
                .multilineTextAlignment(.center)

            HStack {
                Button {
                    HapticFeedback.light()
                    dismiss()
                } label: {
                    Text("Đóng")
                        .font(.body.weight(.regular))
                        .foregroundColor(MeyinAccent.purple)
                        .padding(.vertical, 6)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                Spacer()
            }
            .padding(.horizontal, 16)
        }
        .frame(height: 52)
        .background(AppPalette.canvas)
        .overlay(alignment: .bottom) {
            Rectangle()
                .fill(AppPalette.border.opacity(0.45))
                .frame(height: 0.5)
        }
    }

    private var searchInputField: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .font(.subheadline)
                .foregroundColor(AppPalette.textSecondary)
            TextField("Tìm kiếm bài viết, clip, tác giả...", text: $query)
                .font(.subheadline)
                .submitLabel(.search)
                .onSubmit {
                    saveRecentKeyword(query)
                    triggerSearch(immediate: true)
                }
            if !query.isEmpty {
                Button {
                    query = ""
                    remoteResults = []
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundColor(AppPalette.textSecondary)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 12)
        .frame(height: 44)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(AppPalette.border.opacity(0.55), lineWidth: 0.7)
        )
    }

    private func peopleSearchRow(onOpenPeopleSearch: @escaping () -> Void) -> some View {
        Button {
            HapticFeedback.light()
            dismiss()
            onOpenPeopleSearch()
        } label: {
            HStack(spacing: 8) {
                Image(systemName: "person.2.fill")
                    .font(.subheadline)
                    .foregroundColor(MeyinAccent.purple)
                Text("Tìm kiếm bạn bè & nhóm cộng đồng")
                    .font(.subheadline.weight(.medium))
                    .foregroundColor(MeyinAccent.purple)
                    .lineLimit(1)
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(MeyinAccent.purple.opacity(0.7))
            }
            .padding(.horizontal, 14)
            .frame(height: 44)
            .background(MeyinAccent.purple.opacity(0.10))
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private var searchResultsScroll: some View {
        ScrollView {
            LazyVStack(spacing: 10) {
                if query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    recentKeywordsSection
                } else if isSearching && displayedResults.isEmpty {
                    VStack(spacing: 10) {
                        MeyinLoadingView()
                        Text("Đang tìm kiếm...")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 64)
                } else if displayedResults.isEmpty {
                    Text(verbatim: "Không tìm thấy kết quả phù hợp cho \"\(query)\".")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textSecondary)
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity)
                        .padding(.horizontal, 24)
                        .padding(.vertical, 64)
                } else {
                    ForEach(displayedResults, id: \.id) { post in
                        resultRow(post)
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
        }
    }

    private func attachSearchLifecycle<Content: View>(to content: Content) -> some View {
        content
            .onAppear {
                selectedTab = initialTab
                recentKeywords = UserDefaults.standard.stringArray(forKey: Self.historyDefaultsKey) ?? []
            }
            .onChange(of: query) { _ in
                triggerSearch(immediate: false)
            }
            .onChange(of: selectedTab) { _ in
                triggerSearch(immediate: true)
            }
    }

    private func attachSearchModals<Content: View>(to content: Content) -> some View {
        content
            .fullScreenCover(item: $selectedVideoPost) { post in
                if let videoPath = post.videoUrl {
                    FullScreenVideoPlayerSheet(
                        videoPath: videoPath,
                        title: post.authorDisplayName.isEmpty ? post.authorUsername : post.authorDisplayName
                    )
                    .environmentObject(engineManager)
                }
            }
            .fullScreenCover(item: $selectedImagePost) { post in
                FullScreenImageGallerySheet(
                    imageUrls: post.imageUrls,
                    initialIndex: 0,
                    title: post.authorDisplayName.isEmpty ? post.authorUsername : post.authorDisplayName
                )
            }
            .sheet(item: $selectedDetailPost) { post in
                postDetailSheetContent(post)
            }
    }

    private func postDetailSheetContent(_ post: FeedPostRecord) -> some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(spacing: 10) {
                        AvatarCircleView(
                            avatarUrl: post.authorAvatarUrl,
                            displayName: post.authorDisplayName.isEmpty ? post.authorUsername : post.authorDisplayName,
                            size: 40
                        )
                        VStack(alignment: .leading, spacing: 2) {
                            Text(post.authorDisplayName.isEmpty ? post.authorUsername : post.authorDisplayName)
                                .font(.subheadline.weight(.bold))
                            Text("@\(post.authorUsername)")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                        }
                    }
                    if !post.content.isEmpty {
                        Text(post.content)
                            .font(.body)
                    }
                    if let img = post.imageUrls.first {
                        ProtectedAsyncImage(urlOrPath: img, contentMode: .fill)
                            .frame(maxWidth: .infinity)
                            .frame(height: 240)
                            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                }
                .padding(18)
            }
            .navigationTitle("Chi tiết bài viết")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { selectedDetailPost = nil }
                }
            }
        }
    }

    @ViewBuilder
    private var recentKeywordsSection: some View {
        if !recentKeywords.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text("Tìm kiếm gần đây")
                        .font(.caption.weight(.bold))
                        .foregroundColor(AppPalette.textSecondary)
                    Spacer()
                    Button("Xóa") {
                        recentKeywords = []
                        UserDefaults.standard.removeObject(forKey: Self.historyDefaultsKey)
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundColor(MeyinAccent.purple)
                }

                ForEach(recentKeywords, id: \.self) { kw in
                    Button {
                        query = kw
                        triggerSearch(immediate: true)
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: "clock.arrow.circlepath")
                                .font(.caption)
                                .foregroundColor(AppPalette.textSecondary)
                            Text(kw)
                                .font(.subheadline)
                                .foregroundColor(AppPalette.textPrimary)
                            Spacer()
                        }
                        .padding(.vertical, 6)
                    }
                    .buttonStyle(.plain)
                }
            }
            .solidCard()
        } else {
            VStack(spacing: 12) {
                Image(systemName: "magnifyingglass")
                    .font(.system(size: 32, weight: .light))
                    .foregroundColor(AppPalette.textSecondary.opacity(0.45))
                Text("Nhập từ khóa để tìm Video Clips hoặc Bài viết.")
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textSecondary)
                    .multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, 28)
            .padding(.top, 92)
            .padding(.bottom, 92)
        }
    }

    private func resultRow(_ post: FeedPostRecord) -> some View {
        let author = post.authorDisplayName.isEmpty ? post.authorUsername : post.authorDisplayName
        let thumb = post.videoThumbnailUrl ?? post.thumbnailUrl ?? post.imageUrls.first
        let isVideo = !(post.videoUrl?.isEmpty ?? true)

        return Button {
            saveRecentKeyword(query)
            if isVideo {
                selectedVideoPost = post
            } else if !post.imageUrls.isEmpty {
                selectedImagePost = post
            } else {
                selectedDetailPost = post
            }
        } label: {
            HStack(spacing: 12) {
                if let thumb, !thumb.isEmpty {
                    ZStack {
                        ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                            .frame(width: 64, height: 64)
                            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        if isVideo {
                            Image(systemName: "play.fill")
                                .font(.caption)
                                .foregroundColor(.white)
                                .padding(6)
                                .background(Color.black.opacity(0.65))
                                .clipShape(Circle())
                        }
                    }
                } else {
                    AvatarCircleView(avatarUrl: post.authorAvatarUrl, displayName: author, size: 48)
                }

                VStack(alignment: .leading, spacing: 3) {
                    Text(author)
                        .font(.caption.weight(.bold))
                        .foregroundColor(AppPalette.primary)
                        .lineLimit(1)
                    Text(post.content.isEmpty ? (isVideo ? "Video Clip" : "Bài viết hình ảnh") : post.content)
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                    Text("\(post.likesCount) thích · \(post.commentsCount) bình luận")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                }

                Spacer()
            }
            .padding(10)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func triggerSearch(immediate: Bool) {
        searchTask?.cancel()
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            remoteResults = []
            isSearching = false
            return
        }

        searchTask = Task { @MainActor in
            if !immediate {
                try? await Task.sleep(nanoseconds: 280_000_000)
            }
            guard !Task.isCancelled else { return }
            isSearching = true
            defer { isSearching = false }

            let path = EngineManager.buildApiPath(
                "/api/v1/posts/search",
                queryItems: [
                    URLQueryItem(name: "q", value: trimmed),
                    URLQueryItem(name: "type", value: selectedTab.apiType),
                    URLQueryItem(name: "limit", value: "25"),
                ]
            )
            if let resp = try? await engineManager.sendSignedJsonRequest(
                method: "GET",
                path: path
            ) {
                let data = (resp["data"] as? [String: Any]) ?? resp
                let rawPosts = (data["posts"] as? [[String: Any]]) ?? (resp["posts"] as? [[String: Any]]) ?? []
                self.remoteResults = rawPosts.compactMap { FeedPostRecord.fromApiJson($0) }
            }
        }
    }

    private func saveRecentKeyword(_ raw: String) {
        let clean = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard clean.count >= 2 else { return }
        var updated = recentKeywords.filter { $0.caseInsensitiveCompare(clean) != .orderedSame }
        updated.insert(clean, at: 0)
        if updated.count > 8 { updated = Array(updated.prefix(8)) }
        recentKeywords = updated
        UserDefaults.standard.set(updated, forKey: Self.historyDefaultsKey)
    }
}
