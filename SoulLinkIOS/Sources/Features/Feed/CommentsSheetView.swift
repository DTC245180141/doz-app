import SwiftUI

struct ThreadedCommentItem: Identifiable, Equatable {
    let id: String
    let postId: String
    let authorId: String
    let authorUsername: String
    let authorDisplayName: String
    let authorAvatarUrl: String?
    let authorIsVerifiedRealUser: Bool
    let content: String
    let createdAt: String
    let parentId: String?
    var likesCount: Int64
    var isLiked: Bool
    var userReaction: String?
    var reactionsCount: [String: Int64]

    init(
        record: PostCommentRecord,
        parentId: String? = nil,
        likesCount: Int64 = 0,
        isLiked: Bool = false,
        userReaction: String? = nil,
        reactionsCount: [String: Int64] = [:]
    ) {
        self.id = record.id
        self.postId = record.postId
        self.authorId = record.authorId
        self.authorUsername = record.authorUsername
        self.authorDisplayName = record.authorDisplayName
        self.authorAvatarUrl = record.authorAvatarUrl
        self.authorIsVerifiedRealUser = record.authorIsVerifiedRealUser
        self.content = record.content
        self.createdAt = record.createdAt
        self.parentId = parentId
        self.likesCount = likesCount
        self.isLiked = isLiked
        self.userReaction = userReaction
        self.reactionsCount = reactionsCount
    }

    static func fromApiJson(_ obj: [String: Any], fallbackPostId: String) -> ThreadedCommentItem? {
        guard let id = (obj["id"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
              !id.isEmpty else {
            return nil
        }
        let author = obj["author"] as? [String: Any] ?? [:]
        let rawParent = (obj["parent_id"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let parentId = (rawParent?.isEmpty == false) ? rawParent : nil

        var rxMap: [String: Int64] = [:]
        if let rawCounts = obj["reactions_count"] as? [String: Any] {
            for (k, v) in rawCounts {
                if let num = (v as? NSNumber)?.int64Value, num > 0 {
                    rxMap[k.lowercased()] = num
                }
            }
        }
        let rawUserRx = (obj["user_reaction"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let userReaction = (rawUserRx?.isEmpty == false) ? rawUserRx : nil
        let likesCount = (obj["likes_count"] as? NSNumber)?.int64Value ?? rxMap.values.reduce(0, +)
        let isLiked = (obj["is_liked"] as? Bool) ?? (userReaction != nil)

        let record = PostCommentRecord(
            id: id,
            postId: (obj["post_id"] as? String) ?? fallbackPostId,
            authorId: (author["id"] as? String) ?? "",
            authorUsername: (author["username"] as? String) ?? "",
            authorDisplayName: (author["display_name"] as? String) ?? "",
            authorAvatarUrl: author["avatar_url"] as? String,
            authorIsVerifiedRealUser: (author["is_verified_real_user"] as? Bool) ?? false,
            content: (obj["content"] as? String) ?? "",
            createdAt: (obj["created_at"] as? String) ?? ""
        )
        return ThreadedCommentItem(
            record: record,
            parentId: parentId,
            likesCount: max(0, likesCount),
            isLiked: isLiked,
            userReaction: userReaction,
            reactionsCount: rxMap
        )
    }
}

/// Hierarchical post comments sheet supporting:
/// - `@mention` friend autocomplete suggestions
/// - Nested comment replies (`parent_id`)
/// - Multi-reaction picker (`❤️`, `👍`, `😂`, `😮`, `😢`, `😡`) synced via `/api/v1/comments/{id}/react`
struct CommentsSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let post: FeedPostRecord
    let onCommentAdded: () -> Void
    var onCommentsCountSynced: ((Int64) -> Void)? = nil
    var highlightCommentId: String? = nil

    @State private var comments: [ThreadedCommentItem] = []
    @State private var activeHighlightCommentId: String?
    @State private var friends: [FriendLocationInfo] = []
    @State private var isLoading: Bool = false
    @State private var isSending: Bool = false
    @State private var errorMessage: String?
    @State private var draftText: String = ""
    @State private var replyingTo: ThreadedCommentItem?
    @State private var openReactionPickerCommentId: String?
    @State private var reactionInFlightIds: Set<String> = []
    @State private var commentPendingDelete: ThreadedCommentItem?
    @State private var isDeletingComment: Bool = false

    private static let activeMentionRegex: NSRegularExpression? = try? NSRegularExpression(
        pattern: "(?:^|\\s)@([A-Za-z0-9_]*)$"
    )
    private static let highlightMentionRegex: NSRegularExpression? = try? NSRegularExpression(
        pattern: "(?<![A-Za-z0-9_])@[A-Za-z0-9_]{2,20}"
    )

    private var activeMentionMatch: (rangeStart: String.Index, query: String)? {
        guard let regex = Self.activeMentionRegex,
              let match = regex.firstMatch(
                in: draftText,
                options: [],
                range: NSRange(draftText.startIndex..<draftText.endIndex, in: draftText)
              ),
              let atRange = draftText.range(of: "@", options: .backwards) else {
            return nil
        }
        let query: String
        if match.numberOfRanges > 1, let qRange = Range(match.range(at: 1), in: draftText) {
            query = String(draftText[qRange])
        } else {
            query = ""
        }
        return (atRange.lowerBound, query)
    }

    private var mentionSuggestions: [FriendLocationInfo] {
        guard let active = activeMentionMatch else { return [] }
        let query = active.query.trimmingCharacters(in: .whitespacesAndNewlines)
        let myId = engineManager.currentProfile?.id ?? ""
        return friends
            .filter { friend in
                guard friend.userId.caseInsensitiveCompare(myId) != .orderedSame else { return false }
                let handle = friend.username.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !handle.isEmpty else { return false }
                if query.isEmpty { return true }
                return handle.localizedCaseInsensitiveContains(query) ||
                    friend.displayName.localizedCaseInsensitiveContains(query)
            }
            .prefix(8)
            .map { $0 }
    }

    private var orderedDisplayItems: [(comment: ThreadedCommentItem, depth: Int)] {
        let validIds = Set(comments.map { $0.id })
        let roots = comments.filter { item in
            guard let pid = item.parentId, !pid.isEmpty else { return true }
            return !validIds.contains(pid)
        }
        let childrenByParent = Dictionary(grouping: comments.filter {
            if let pid = $0.parentId { return !pid.isEmpty }
            return false
        }) { $0.parentId ?? "" }

        var result: [(ThreadedCommentItem, Int)] = []
        var visited: Set<String> = []

        func appendChildren(of parentId: String, depth: Int) {
            guard let children = childrenByParent[parentId] else { return }
            for child in children where !visited.contains(child.id) {
                visited.insert(child.id)
                result.append((child, min(depth, 2)))
                appendChildren(of: child.id, depth: depth + 1)
            }
        }

        for root in roots where !visited.contains(root.id) {
            visited.insert(root.id)
            result.append((root, 0))
            appendChildren(of: root.id, depth: 1)
        }
        return result
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                contentListArea
                Divider()
                mentionSuggestionsTray
                replyBannerArea
                composerBar
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Bình luận (\(max(Int(post.commentsCount), comments.count)))")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
            .task {
                activeHighlightCommentId = highlightCommentId?.trimmingCharacters(in: .whitespacesAndNewlines)
                await loadFriendsForMentions()
                await loadComments()
            }
            .alert(
                "Xóa bình luận này?",
                isPresented: Binding(
                    get: { commentPendingDelete != nil },
                    set: { if !$0 && !isDeletingComment { commentPendingDelete = nil } }
                ),
                presenting: commentPendingDelete
            ) { target in
                Button("Xóa", role: .destructive) {
                    Task { await deleteComment(target) }
                }
                Button("Hủy", role: .cancel) {
                    commentPendingDelete = nil
                }
            }
        }
    }

    @ViewBuilder
    private var contentListArea: some View {
        if isLoading && comments.isEmpty {
            VStack(spacing: 10) {
                MeyinLoadingView()
                Text("Đang tải bình luận...")
                    .font(.footnote)
                    .foregroundColor(AppPalette.textSecondary)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if let errorMessage, comments.isEmpty {
            VStack(spacing: 12) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .font(.title2)
                    .foregroundColor(AppPalette.warning)
                Text(errorMessage)
                    .font(.footnote)
                    .foregroundColor(AppPalette.textSecondary)
                    .multilineTextAlignment(.center)
                Button("Thử lại") {
                    Task { await loadComments() }
                }
                .buttonStyle(SolidSecondaryButtonStyle())
                .padding(.horizontal, 48)
            }
            .padding(24)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if comments.isEmpty {
            VStack(spacing: 10) {
                Image(systemName: "bubble.left.and.bubble.right")
                    .font(.system(size: 34))
                    .foregroundColor(AppPalette.textSecondary)
                Text("Chưa có bình luận nào")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                Text("Hãy là người đầu tiên bình luận về bài viết này. Gõ @ để nhắc bạn bè.")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
                    .multilineTextAlignment(.center)
            }
            .padding(24)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 12) {
                        if let errorMessage {
                            Text(errorMessage)
                                .font(.caption)
                                .foregroundColor(AppPalette.danger)
                                .padding(10)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(AppPalette.dangerSoft)
                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        }

                        ForEach(orderedDisplayItems, id: \.comment.id) { entry in
                            commentRow(comment: entry.comment, depth: entry.depth)
                                .id(entry.comment.id.lowercased())
                        }
                    }
                    .padding(16)
                }
                .onChange(of: comments.count) { _ in
                    scrollToHighlightedCommentIfNeeded(using: proxy)
                }
                .onAppear {
                    scrollToHighlightedCommentIfNeeded(using: proxy)
                }
            }
        }
    }

    private func scrollToHighlightedCommentIfNeeded(using proxy: ScrollViewProxy) {
        guard let targetId = activeHighlightCommentId?.trimmingCharacters(in: .whitespacesAndNewlines),
              !targetId.isEmpty,
              let matched = comments.first(where: { $0.id.caseInsensitiveCompare(targetId) == .orderedSame }) else {
            return
        }
        let normalizedId = matched.id.lowercased()
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) {
            withAnimation(.easeInOut(duration: 0.25)) {
                proxy.scrollTo(normalizedId, anchor: .center)
            }
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 3.5) {
            if activeHighlightCommentId?.caseInsensitiveCompare(targetId) == .orderedSame {
                withAnimation(.easeOut(duration: 0.3)) {
                    activeHighlightCommentId = nil
                }
            }
        }
    }

    private func commentRow(comment: ThreadedCommentItem, depth: Int) -> some View {
        let displayName = comment.authorDisplayName.isEmpty ? comment.authorUsername : comment.authorDisplayName
        let indent = CGFloat(depth) * 26.0
        let activeRx = comment.isLiked ? (FeedReactionKind.from(key: comment.userReaction) ?? .heart) : nil
        let isHighlighted = activeHighlightCommentId.map {
            !$0.isEmpty && comment.id.caseInsensitiveCompare($0) == .orderedSame
        } ?? false

        return HStack(alignment: .top, spacing: 10) {
            if depth > 0 {
                Rectangle()
                    .fill(AppPalette.border.opacity(0.45))
                    .frame(width: 1.5)
                    .padding(.vertical, 4)
            }

            AvatarCircleView(
                avatarUrl: comment.authorAvatarUrl,
                displayName: displayName,
                size: depth > 0 ? 28 : 34
            )

            VStack(alignment: .leading, spacing: 5) {
                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 5) {
                        Text(displayName)
                            .font(.caption.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)
                            .lineLimit(1)
                        if comment.authorIsVerifiedRealUser {
                            VerifiedRealUserStarBadge(compact: true)
                        }
                        Spacer()
                        Text(VietnameseTimeFormatter.relative(from: comment.createdAt))
                            .font(.caption2)
                            .foregroundColor(AppPalette.textSecondary)
                    }

                    Text(highlightedCommentText(comment.content))
                        .font(.subheadline)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 9)
                .background(isHighlighted ? AppPalette.primarySoft : AppPalette.surface)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .stroke(
                            isHighlighted ? AppPalette.primary : AppPalette.border.opacity(0.4),
                            lineWidth: isHighlighted ? 1.5 : 0.75
                        )
                )

                if openReactionPickerCommentId == comment.id {
                    HStack(spacing: 8) {
                        ForEach(FeedReactionKind.allCases) { rx in
                            let isSelected = activeRx == rx
                            Button {
                                openReactionPickerCommentId = nil
                                Task { await reactToComment(comment, selected: rx) }
                            } label: {
                                VStack(spacing: 1) {
                                    Text(rx.emoji)
                                        .font(.title3)
                                    Text(rx.label)
                                        .font(.system(size: 8.5, weight: .semibold))
                                        .foregroundColor(isSelected ? rx.tintColor : AppPalette.textSecondary)
                                }
                                .padding(.horizontal, 6)
                                .padding(.vertical, 4)
                                .background(isSelected ? rx.tintColor.opacity(0.14) : Color.clear)
                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 8)
                    .padding(.vertical, 5)
                    .background(AppPalette.canvas)
                    .clipShape(Capsule())
                    .overlay(Capsule().stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75))
                }

                HStack(spacing: 12) {
                    Button {
                        Task { await toggleQuickCommentHeart(comment) }
                    } label: {
                        HStack(spacing: 3) {
                            if let activeRx {
                                Text(activeRx.emoji)
                                    .font(.caption)
                                Text(activeRx.label)
                                    .font(.caption.weight(.bold))
                                    .foregroundColor(activeRx.tintColor)
                            } else {
                                Text("Thích")
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(AppPalette.textSecondary)
                            }
                        }
                    }
                    .buttonStyle(.plain)
                    .simultaneousGesture(
                        LongPressGesture(minimumDuration: 0.32).onEnded { _ in
                            HapticFeedback.medium()
                            openReactionPickerCommentId = openReactionPickerCommentId == comment.id ? nil : comment.id
                        }
                    )

                    Button {
                        HapticFeedback.light()
                        openReactionPickerCommentId = openReactionPickerCommentId == comment.id ? nil : comment.id
                    } label: {
                        Image(systemName: "face.smiling")
                            .font(.caption)
                            .foregroundColor(openReactionPickerCommentId == comment.id ? AppPalette.primary : AppPalette.textSecondary)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Chọn cảm xúc bình luận")

                    Button {
                        HapticFeedback.light()
                        replyingTo = comment
                        if !comment.authorUsername.isEmpty && draftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            draftText = "@\(comment.authorUsername) "
                        }
                    } label: {
                        Text("Trả lời")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(AppPalette.primary)
                    }
                    .buttonStyle(.plain)

                    if let myId = engineManager.currentProfile?.id,
                       !myId.isEmpty,
                       comment.authorId.caseInsensitiveCompare(myId) == .orderedSame {
                        Button {
                            HapticFeedback.light()
                            commentPendingDelete = comment
                        } label: {
                            Text("Xóa")
                                .font(.caption.weight(.medium))
                                .foregroundColor(AppPalette.danger.opacity(0.85))
                        }
                        .buttonStyle(.plain)
                    }

                    Spacer(minLength: 4)

                    if comment.likesCount > 0 {
                        let topEmojis = topReactionEmojis(for: comment)
                        HStack(spacing: 3) {
                            ForEach(topEmojis, id: \.self) { emoji in
                                Text(emoji)
                                    .font(.caption2)
                            }
                            Text("\(comment.likesCount)")
                                .font(.caption2.weight(.semibold))
                                .foregroundColor(AppPalette.textSecondary)
                        }
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(Capsule())
                    }
                }
                .padding(.horizontal, 6)
            }
        }
        .padding(.leading, indent)
    }

    @ViewBuilder
    private var mentionSuggestionsTray: some View {
        if !mentionSuggestions.isEmpty {
            ScrollView {
                VStack(spacing: 0) {
                    ForEach(mentionSuggestions, id: \.userId) { friend in
                        let handle = friend.username.trimmingCharacters(in: .whitespacesAndNewlines)
                        let displayName = friend.displayName.isEmpty ? handle : friend.displayName
                        Button {
                            HapticFeedback.light()
                            insertMentionHandle(handle)
                        } label: {
                            HStack(spacing: 10) {
                                AvatarCircleView(avatarUrl: friend.avatarUrl, displayName: displayName, size: 30)
                                VStack(alignment: .leading, spacing: 1) {
                                    HStack(spacing: 4) {
                                        Text(displayName)
                                            .font(.caption.weight(.bold))
                                            .foregroundColor(AppPalette.textPrimary)
                                            .lineLimit(1)
                                        if friend.isVerifiedRealUser {
                                            VerifiedRealUserStarBadge(compact: true)
                                        }
                                    }
                                    Text("@\(handle)")
                                        .font(.caption2.weight(.medium))
                                        .foregroundColor(AppPalette.primary)
                                        .lineLimit(1)
                                }
                                Spacer()
                            }
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                        }
                        .buttonStyle(.plain)
                        Divider()
                            .background(AppPalette.border.opacity(0.35))
                    }
                }
            }
            .frame(maxHeight: 170)
            .background(AppPalette.surfaceElevated)
        }
    }

    @ViewBuilder
    private var replyBannerArea: some View {
        if let replyingTo {
            let name = replyingTo.authorDisplayName.isEmpty ? replyingTo.authorUsername : replyingTo.authorDisplayName
            HStack {
                Text("Đang trả lời \(name)")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.primary)
                    .lineLimit(1)
                Spacer()
                Button {
                    self.replyingTo = nil
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundColor(AppPalette.textSecondary)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
            .background(AppPalette.surfaceElevated)
        }
    }

    private var composerBar: some View {
        HStack(spacing: 10) {
            TextField(
                replyingTo == nil ? "Viết bình luận (gõ @ để nhắc bạn)..." : "Viết câu trả lời...",
                text: $draftText,
                axis: .vertical
            )
            .lineLimit(1...4)
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 20, style: .continuous)
                    .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75)
            )
            .disabled(isSending)

            Button {
                Task { await sendComment() }
            } label: {
                ZStack {
                    Circle()
                        .fill(canSend ? AppPalette.primary : AppPalette.primary.opacity(0.4))
                        .frame(width: 40, height: 40)
                    if isSending {
                        MeyinLoadingView(tint: .white)
                    } else {
                        Image(systemName: "paperplane.fill")
                            .font(.subheadline.bold())
                            .foregroundColor(.white)
                    }
                }
            }
            .disabled(!canSend)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(AppPalette.canvas)
    }

    private var canSend: Bool {
        !isSending && !draftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    // MARK: - Helpers

    private func insertMentionHandle(_ handle: String) {
        guard let active = activeMentionMatch else { return }
        let prefix = String(draftText[..<active.rangeStart])
        draftText = "\(prefix)@\(handle) "
    }

    private func highlightedCommentText(_ raw: String) -> AttributedString {
        var attr = AttributedString(raw)
        attr.foregroundColor = AppPalette.textPrimary
        if let regex = Self.highlightMentionRegex {
            let nsRange = NSRange(raw.startIndex..<raw.endIndex, in: raw)
            for match in regex.matches(in: raw, options: [], range: nsRange) {
                if let swiftRange = Range(match.range, in: raw),
                   let attrStart = AttributedString.Index(swiftRange.lowerBound, within: attr),
                   let attrEnd = AttributedString.Index(swiftRange.upperBound, within: attr) {
                    attr[attrStart..<attrEnd].foregroundColor = AppPalette.primary
                    attr[attrStart..<attrEnd].font = .subheadline.weight(.semibold)
                }
            }
        }
        return attr
    }

    private func topReactionEmojis(for comment: ThreadedCommentItem) -> [String] {
        let sorted = comment.reactionsCount
            .filter { $0.value > 0 }
            .sorted { $0.value > $1.value }
            .compactMap { FeedReactionKind.from(key: $0.key)?.emoji }
        if !sorted.isEmpty {
            return Array(sorted.prefix(3))
        }
        if let active = FeedReactionKind.from(key: comment.userReaction) {
            return [active.emoji]
        }
        return ["❤️"]
    }

    // MARK: - Networking

    private func loadFriendsForMentions() async {
        guard let engine = engineManager.engine else { return }
        let cached = engine.getCachedFriendsByArea(areaFilter: nil)
        if !cached.isEmpty {
            friends = cached
        } else {
            let fetched = await engine.getFriendsByArea(areaFilter: nil)
            if !fetched.isEmpty {
                friends = fetched
            }
        }
    }

    private func loadComments() async {
        guard let engine = engineManager.engine else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            if let raw = try? await engineManager.sendSignedJsonRequest(
                method: "GET",
                path: "/api/v1/posts/\(post.id)/comments"
            ), let items = raw["data"] as? [[String: Any]] {
                let parsed = items.compactMap { ThreadedCommentItem.fromApiJson($0, fallbackPostId: post.id) }
                self.comments = parsed
                let syncedCount = parsed.count < 200 ? Int64(parsed.count) : max(post.commentsCount, Int64(parsed.count))
                if syncedCount != post.commentsCount {
                    onCommentsCountSynced?(syncedCount)
                }
                return
            }

            let coreRecords = try await engine.fetchPostComments(postId: post.id)
            self.comments = coreRecords.map { ThreadedCommentItem(record: $0) }
            let syncedCount = coreRecords.count < 200 ? Int64(coreRecords.count) : max(post.commentsCount, Int64(coreRecords.count))
            if syncedCount != post.commentsCount {
                onCommentsCountSynced?(syncedCount)
            }
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }
    }

    private func toggleQuickCommentHeart(_ comment: ThreadedCommentItem) async {
        let current = comment.isLiked ? (FeedReactionKind.from(key: comment.userReaction) ?? .heart) : nil
        await reactToComment(comment, selected: current ?? .heart)
    }

    private func reactToComment(_ comment: ThreadedCommentItem, selected: FeedReactionKind) async {
        guard !reactionInFlightIds.contains(comment.id) else { return }
        guard let idx = comments.firstIndex(where: { $0.id == comment.id }) else { return }
        reactionInFlightIds.insert(comment.id)
        defer { reactionInFlightIds.remove(comment.id) }
        let prev = comments[idx]
        let isSame = prev.isLiked && (FeedReactionKind.from(key: prev.userReaction) ?? .heart) == selected
        let nextKey: String? = isSame ? nil : selected.rawValue
        let nextLiked = !isSame

        var nextMap = prev.reactionsCount
        if prev.isLiked, let prevKey = (FeedReactionKind.from(key: prev.userReaction)?.rawValue ?? "heart") as String? {
            let cur = nextMap[prevKey] ?? 0
            if cur <= 1 { nextMap.removeValue(forKey: prevKey) } else { nextMap[prevKey] = cur - 1 }
        }
        if let nextKey {
            nextMap[nextKey, default: 0] += 1
        }
        let nextTotal: Int64
        if isSame {
            nextTotal = max(0, prev.likesCount - 1)
        } else if prev.isLiked {
            nextTotal = prev.likesCount
        } else {
            nextTotal = prev.likesCount + 1
        }

        HapticFeedback.light()
        comments[idx].isLiked = nextLiked
        comments[idx].userReaction = nextKey
        comments[idx].likesCount = nextTotal
        comments[idx].reactionsCount = nextMap

        do {
            let response: [String: Any]
            if let nextKey {
                response = try await engineManager.sendSignedJsonRequest(
                    method: "POST",
                    path: "/api/v1/comments/\(comment.id)/react",
                    jsonObject: ["reaction_type": nextKey]
                )
            } else {
                response = try await engineManager.sendSignedJsonRequest(
                    method: "DELETE",
                    path: "/api/v1/comments/\(comment.id)/react"
                )
            }
            let dataObj = (response["data"] as? [String: Any]) ?? response
            if let latestIdx = comments.firstIndex(where: { $0.id == comment.id }) {
                var updatedMap: [String: Int64] = [:]
                if let rawCounts = dataObj["reactions_count"] as? [String: Any] {
                    for (k, v) in rawCounts {
                        if let num = (v as? NSNumber)?.int64Value, num > 0 {
                            updatedMap[k.lowercased()] = num
                        }
                    }
                }
                let serverUserRx = (dataObj["user_reaction"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
                comments[latestIdx].reactionsCount = updatedMap
                comments[latestIdx].userReaction = (serverUserRx?.isEmpty == false) ? serverUserRx : nil
                comments[latestIdx].likesCount = (dataObj["likes_count"] as? NSNumber)?.int64Value ?? updatedMap.values.reduce(0, +)
                comments[latestIdx].isLiked = (dataObj["is_liked"] as? Bool) ?? (comments[latestIdx].userReaction != nil)
            }
        } catch {
            if let revertIdx = comments.firstIndex(where: { $0.id == comment.id }) {
                comments[revertIdx] = prev
            }
        }
    }

    private func sendComment() async {
        guard engineManager.engine != nil, canSend else { return }
        let content = draftText.trimmingCharacters(in: .whitespacesAndNewlines)
        let targetParentId = replyingTo?.id

        isSending = true
        errorMessage = nil
        defer { isSending = false }

        do {
            let newItem: ThreadedCommentItem
            let response = try await engineManager.sendSignedJsonRequest(
                method: "POST",
                path: "/api/v1/posts/\(post.id)/comments",
                jsonObject: targetParentId.map {
                    ["content": content, "parent_id": $0]
                } ?? ["content": content]
            )
            let obj = (response["data"] as? [String: Any]) ?? response
            if let parsed = ThreadedCommentItem.fromApiJson(obj, fallbackPostId: post.id) {
                newItem = parsed
            } else {
                let me = engineManager.currentProfile
                let rec = PostCommentRecord(
                    id: (obj["id"] as? String) ?? UUID().uuidString,
                    postId: post.id,
                    authorId: me?.id ?? "",
                    authorUsername: me?.username ?? "",
                    authorDisplayName: me?.displayName ?? "",
                    authorAvatarUrl: me?.avatarUrl,
                    authorIsVerifiedRealUser: me?.isVerifiedRealUser ?? false,
                    content: content,
                    createdAt: EngineManager.currentIso8601String()
                )
                newItem = ThreadedCommentItem(record: rec, parentId: targetParentId)
            }

            comments.append(newItem)
            draftText = ""
            replyingTo = nil
            HapticFeedback.success()
            onCommentAdded()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func deleteComment(_ target: ThreadedCommentItem) async {
        guard !isDeletingComment else { return }
        isDeletingComment = true
        defer { isDeletingComment = false }

        do {
            _ = try await engineManager.sendSignedJsonRequest(
                method: "DELETE",
                path: "/api/v1/comments/\(target.id)",
                jsonObject: nil
            )
            commentPendingDelete = nil
            comments.removeAll { $0.id == target.id || $0.parentId == target.id }
            onCommentsCountSynced?(Int64(comments.count))
            HapticFeedback.success()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}
