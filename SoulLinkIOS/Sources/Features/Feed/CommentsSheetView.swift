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

    init(record: PostCommentRecord, parentId: String? = nil) {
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
    }
}

/// Hierarchical post comments sheet backed by `fetchPostComments` and `createPostCommentWithParent`.
struct CommentsSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let post: FeedPostRecord
    let onCommentAdded: () -> Void

    @State private var comments: [ThreadedCommentItem] = []
    @State private var isLoading: Bool = false
    @State private var isSending: Bool = false
    @State private var errorMessage: String?
    @State private var draftText: String = ""
    @State private var replyingTo: ThreadedCommentItem?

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
                await loadComments()
            }
        }
    }

    @ViewBuilder
    private var contentListArea: some View {
        if isLoading && comments.isEmpty {
            VStack(spacing: 10) {
                ProgressView()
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
                Text("Hãy là người đầu tiên bình luận về bài viết này.")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
            .padding(24)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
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
                    }
                }
                .padding(16)
            }
        }
    }

    private func commentRow(comment: ThreadedCommentItem, depth: Int) -> some View {
        let displayName = comment.authorDisplayName.isEmpty ? comment.authorUsername : comment.authorDisplayName
        let indent = CGFloat(depth) * 28.0

        return HStack(alignment: .top, spacing: 10) {
            AvatarCircleView(
                avatarUrl: comment.authorAvatarUrl,
                displayName: displayName,
                size: depth > 0 ? 28 : 34
            )

            VStack(alignment: .leading, spacing: 4) {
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

                    Text(comment.content)
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 9)
                .background(AppPalette.surface)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .stroke(AppPalette.border.opacity(0.4), lineWidth: 0.75)
                )

                HStack(spacing: 14) {
                    Button {
                        HapticFeedback.light()
                        replyingTo = comment
                    } label: {
                        Text("Trả lời")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(AppPalette.primary)
                    }

                    if !comment.authorUsername.isEmpty {
                        Text("@\(comment.authorUsername)")
                            .font(.caption2)
                            .foregroundColor(AppPalette.textSecondary)
                    }
                }
                .padding(.leading, 6)
            }
        }
        .padding(.leading, indent)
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
                replyingTo == nil ? "Viết bình luận..." : "Viết câu trả lời...",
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
                        ProgressView()
                            .progressViewStyle(CircularProgressViewStyle(tint: .white))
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

    // MARK: - Networking

    private func loadComments() async {
        guard let engine = engineManager.engine else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            let coreRecords = try await engine.fetchPostComments(postId: post.id)
            var parentMap: [String: String] = [:]

            // Enrich parent_id hierarchy via signed GET /api/v1/posts/{id}/comments
            if let raw = try? await engineManager.sendSignedJsonRequest(
                method: "GET",
                path: "/api/v1/posts/\(post.id)/comments"
            ), let items = raw["data"] as? [[String: Any]] {
                for obj in items {
                    if let cid = obj["id"] as? String,
                       let pid = obj["parent_id"] as? String,
                       !pid.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        parentMap[cid] = pid
                    }
                }
            }

            self.comments = coreRecords.map { rec in
                ThreadedCommentItem(record: rec, parentId: parentMap[rec.id])
            }
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }
    }

    private func sendComment() async {
        guard let engine = engineManager.engine, canSend else { return }
        let content = draftText.trimmingCharacters(in: .whitespacesAndNewlines)
        let targetParentId = replyingTo?.id

        isSending = true
        errorMessage = nil
        defer { isSending = false }

        do {
            let created: PostCommentRecord
            if let parentId = targetParentId, !parentId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                let response = try await engineManager.sendSignedJsonRequest(
                    method: "POST",
                    path: "/api/v1/posts/\(post.id)/comments",
                    jsonObject: [
                        "content": content,
                        "parent_id": parentId,
                    ]
                )
                let obj = (response["data"] as? [String: Any]) ?? response
                let author = obj["author"] as? [String: Any] ?? [:]
                let me = engineManager.currentProfile
                created = PostCommentRecord(
                    id: (obj["id"] as? String) ?? UUID().uuidString,
                    postId: (obj["post_id"] as? String) ?? post.id,
                    authorId: (author["id"] as? String) ?? me?.id ?? "",
                    authorUsername: (author["username"] as? String) ?? me?.username ?? "",
                    authorDisplayName: (author["display_name"] as? String) ?? me?.displayName ?? "",
                    authorAvatarUrl: (author["avatar_url"] as? String) ?? me?.avatarUrl,
                    authorIsVerifiedRealUser: (author["is_verified_real_user"] as? Bool) ?? (me?.isVerifiedRealUser ?? false),
                    content: (obj["content"] as? String) ?? content,
                    createdAt: (obj["created_at"] as? String) ?? ISO8601DateFormatter().string(from: Date())
                )
            } else {
                created = try await engine.createPostComment(
                    postId: post.id,
                    content: content
                )
            }
            let newItem = ThreadedCommentItem(record: created, parentId: targetParentId)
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
}
