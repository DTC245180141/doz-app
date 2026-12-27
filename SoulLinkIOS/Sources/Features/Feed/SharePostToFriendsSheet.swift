import SwiftUI
import UIKit

/// Helper mã hóa & giải mã thẻ chia sẻ bài viết trong Chat (`[[SOULLINK_POST]]...`) tương thích Android.
struct SharedPostCardPayload {
    let postId: String
    let authorId: String
    let authorName: String
    let authorHandle: String
    let content: String
    let thumbnailUrl: String?
    let mediaType: String

    static let marker = "[[SOULLINK_POST]]"

    static func encode(post: FeedPostRecord) -> String {
        let authorName = post.authorDisplayName.isEmpty ? post.authorUsername : post.authorDisplayName
        let thumb = post.videoThumbnailUrl ?? post.thumbnailUrl ?? post.imageUrls.first ?? ""
        let dict: [String: Any] = [
            "type": "post_share",
            "post_id": post.id,
            "author_id": post.authorId,
            "author_name": authorName,
            "author_handle": post.authorUsername,
            "content": String(post.content.prefix(240)),
            "thumbnail_url": thumb,
            "media_type": post.mediaType,
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: dict, options: []),
              let json = String(data: data, encoding: .utf8) else {
            return "Xem bài viết của \(authorName): \(post.content)"
        }
        return "\(marker)\(json)"
    }

    static func parse(from raw: String) -> SharedPostCardPayload? {
        guard let range = raw.range(of: marker) else { return nil }
        let jsonStr = String(raw[range.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
        guard let data = jsonStr.data(using: .utf8),
              let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let postId = obj["post_id"] as? String, !postId.isEmpty else {
            return nil
        }
        let thumb = (obj["thumbnail_url"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        return SharedPostCardPayload(
            postId: postId,
            authorId: (obj["author_id"] as? String) ?? "",
            authorName: (obj["author_name"] as? String) ?? "Người dùng Meyin",
            authorHandle: (obj["author_handle"] as? String) ?? "",
            content: (obj["content"] as? String) ?? "",
            thumbnailUrl: (thumb?.isEmpty == false ? thumb : nil),
            mediaType: (obj["media_type"] as? String) ?? "text"
        )
    }
}

/// Bottom Sheet chia sẻ bài viết cho bạn bè/nhóm chat (tương đương `SharePostToFriendsBottomSheet` trên Android).
struct SharePostToFriendsSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let post: FeedPostRecord
    var onRequestReport: (() -> Void)? = nil

    @State private var friends: [FriendLocationInfo] = []
    @State private var chatGroups: [GroupSummaryRecord] = []
    @State private var sentKeys: Set<String> = []
    @State private var isLoading: Bool = false
    @State private var showSystemShare: Bool = false
    @State private var feedbackText: String?

    private var shareSummaryText: String {
        let author = post.authorDisplayName.isEmpty ? post.authorUsername : post.authorDisplayName
        let body = post.content.trimmingCharacters(in: .whitespacesAndNewlines)
        let link = "https://api.duanlqd.tech/posts/\(post.id)"
        return body.isEmpty ? "Xem bài viết của \(author) trên Meyin: \(link)" : "\(author): \(body)\n\(link)"
    }

    private var hasDownloadableVideo: Bool {
        let hasUrl = !(post.videoUrl?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
        return hasUrl && !VideoDownloadManager.isBlockedBySystemMusic(post)
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 14) {
                    HStack(spacing: 10) {
                        if hasDownloadableVideo {
                            let isAllowed = post.allowDownload
                            actionPill(
                                icon: "arrow.down.to.line",
                                title: isAllowed ? "Tải xuống" : "Đã tắt tải",
                                tint: isAllowed ? AppPalette.primary : AppPalette.textSecondary
                            ) {
                                let targetPost = post
                                dismiss()
                                VideoDownloadManager.shared.startDownload(clip: targetPost)
                            }
                        }
                        actionPill(icon: "link", title: "Sao chép link") {
                            UIPasteboard.general.string = "https://api.duanlqd.tech/posts/\(post.id)"
                            HapticFeedback.success()
                            feedbackText = "Đã sao chép liên kết bài viết."
                        }
                        actionPill(icon: "square.and.arrow.up", title: "Ứng dụng khác") {
                            showSystemShare = true
                        }
                        if let onRequestReport {
                            actionPill(icon: "flag.fill", title: "Báo cáo", tint: AppPalette.danger) {
                                dismiss()
                                onRequestReport()
                            }
                        }
                    }

                    if let feedbackText {
                        Text(feedbackText)
                            .font(.caption.weight(.semibold))
                            .foregroundColor(AppPalette.success)
                    }

                    Text("Gửi nhanh tới bạn bè & nhóm chat")
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(AppPalette.textPrimary)

                    if isLoading && friends.isEmpty && chatGroups.isEmpty {
                        MeyinLoadingView()
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 24)
                    } else if friends.isEmpty && chatGroups.isEmpty {
                        Text("Chưa có bạn bè hoặc nhóm chat nào.")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)
                            .padding(.vertical, 16)
                    } else {
                        ForEach(friends, id: \.userId) { friend in
                            let key = "DIRECT:\(friend.userId)"
                            shareTargetRow(
                                key: key,
                                avatarUrl: friend.avatarUrl,
                                name: friend.displayName.isEmpty ? friend.username : friend.displayName,
                                subtitle: "@\(friend.username)"
                            ) {
                                await sendPostToDirect(peerId: friend.userId, key: key)
                            }
                        }
                        ForEach(chatGroups, id: \.id) { group in
                            let key = "GROUP:\(group.id)"
                            shareTargetRow(
                                key: key,
                                avatarUrl: group.avatarUrl,
                                name: group.name,
                                subtitle: "Nhóm · \(group.membersCount) thành viên"
                            ) {
                                await sendPostToGroup(groupId: group.id, key: key)
                            }
                        }
                    }
                }
                .padding(18)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Chia sẻ bài viết")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
            .task {
                await loadTargets()
            }
            .sheet(isPresented: $showSystemShare) {
                ActivityShareWrapper(items: [shareSummaryText])
            }
        }
        .presentationDetents([.medium, .large])
    }

    private func actionPill(
        icon: String,
        title: String,
        tint: Color = AppPalette.primary,
        action: @escaping () -> Void
    ) -> some View {
        Button {
            HapticFeedback.light()
            action()
        } label: {
            VStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(tint)
                Text(title)
                    .font(.caption2.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 10)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func shareTargetRow(
        key: String,
        avatarUrl: String?,
        name: String,
        subtitle: String,
        onSend: @escaping () async -> Void
    ) -> some View {
        let alreadySent = sentKeys.contains(key)
        return HStack(spacing: 10) {
            AvatarCircleView(avatarUrl: avatarUrl, displayName: name, size: 40)
            VStack(alignment: .leading, spacing: 2) {
                Text(name)
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                Text(subtitle)
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
            }
            Spacer()
            Button {
                guard !alreadySent else { return }
                Task { await onSend() }
            } label: {
                Text(alreadySent ? "Đã gửi" : "Gửi")
                    .font(.caption.weight(.bold))
                    .foregroundColor(alreadySent ? AppPalette.textSecondary : .white)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 7)
                    .background(alreadySent ? AppPalette.surfaceElevated : AppPalette.primary)
                    .clipShape(Capsule())
            }
            .disabled(alreadySent)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func loadTargets() async {
        guard let engine = engineManager.engine else { return }
        isLoading = true
        defer { isLoading = false }
        let myId = engineManager.currentProfile?.id ?? ""
        let fetchedFriends = await engine.getFriendsByArea(areaFilter: nil)
        friends = fetchedFriends.filter { $0.userId.caseInsensitiveCompare(myId) != .orderedSame }
        if let groups = try? await engine.fetchMyGroups() {
            chatGroups = groups.filter { $0.groupType.uppercased() == "CHAT" }
        }
    }

    private func sendPostToDirect(peerId: String, key: String) async {
        guard !sentKeys.contains(key) else { return }
        sentKeys.insert(key)
        let payload = SharedPostCardPayload.encode(post: post)
        do {
            _ = try await engineManager.sendDirectMessage(peerId: peerId, messageType: "TEXT", content: payload)
            FeedEventTracker.shared.trackShare(post: post)
            HapticFeedback.success()
        } catch {
            sentKeys.remove(key)
            HapticFeedback.error()
        }
    }

    private func sendPostToGroup(groupId: String, key: String) async {
        guard !sentKeys.contains(key) else { return }
        sentKeys.insert(key)
        let payload = SharedPostCardPayload.encode(post: post)
        do {
            _ = try await engineManager.sendGroupChatMessage(groupId: groupId, content: payload)
            FeedEventTracker.shared.trackShare(post: post)
            HapticFeedback.success()
        } catch {
            sentKeys.remove(key)
            HapticFeedback.error()
        }
    }
}

private struct ActivityShareWrapper: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
