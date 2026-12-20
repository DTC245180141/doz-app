import Combine
import PhotosUI
import SwiftUI
import UIKit
import UniformTypeIdentifiers

// MARK: - Conversation Target & Draft/Scroll Persistence Store

enum ChatConversationKind: String, Hashable {
    case direct = "DIRECT"
    case group = "GROUP"
}

struct ChatConversationTarget: Identifiable, Hashable {
    let kind: ChatConversationKind
    let targetId: String
    let title: String
    let subtitle: String
    let avatarUrl: String?
    let isOnline: Bool
    let isVerified: Bool

    var conversationKey: String {
        "\(kind.rawValue):\(targetId.lowercased())"
    }

    var id: String { conversationKey }
}

/// Persists unsent message drafts and last viewed scroll anchor per `conversationKey`.
@MainActor
final class ChatDraftAndScrollStore: ObservableObject {
    static let shared = ChatDraftAndScrollStore()

    private static let draftsDefaultsKey = "com.doffzuck.ios.chat_drafts_v1"

    @Published private(set) var drafts: [String: String] = [:]
    private var scrollMessageIds: [String: String] = [:]

    private init() {
        if let saved = UserDefaults.standard.dictionary(forKey: Self.draftsDefaultsKey) as? [String: String] {
            self.drafts = saved
        }
    }

    func draft(for conversationKey: String) -> String {
        drafts[conversationKey] ?? ""
    }

    func setDraft(_ text: String, for conversationKey: String) {
        if text.isEmpty {
            drafts.removeValue(forKey: conversationKey)
        } else {
            drafts[conversationKey] = text
        }
        UserDefaults.standard.set(drafts, forKey: Self.draftsDefaultsKey)
    }

    func savedScrollMessageId(for conversationKey: String) -> String? {
        scrollMessageIds[conversationKey]
    }

    func saveScrollMessageId(_ messageId: String, for conversationKey: String) {
        guard !messageId.isEmpty else { return }
        scrollMessageIds[conversationKey] = messageId
    }
}

// MARK: - Chat File Attachment Parsing (Android-Compatible Marker)

struct ChatFileAttachmentInfo {
    let fileUrl: String
    let fileName: String
    let fileSize: Int64
    let mimeType: String

    static let marker = "[[SOULLINK_FILE]]"

    static func encode(_ uploaded: UploadedChatFileRecord) -> String {
        let dict: [String: Any] = [
            "type": "file",
            "file_url": uploaded.fileUrl.isEmpty ? uploaded.url : uploaded.fileUrl,
            "file_name": uploaded.fileName,
            "file_size": uploaded.fileSize,
            "mime_type": uploaded.mimeType,
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: dict, options: []),
              let json = String(data: data, encoding: .utf8) else {
            return "📎 \(uploaded.fileName)"
        }
        return "\(marker)\(json)"
    }

    static func parse(from rawContent: String) -> ChatFileAttachmentInfo? {
        let jsonStr: String
        if let range = rawContent.range(of: marker) {
            jsonStr = String(rawContent[range.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
        } else if rawContent.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("{"),
                  rawContent.contains("\"file_url\"") {
            jsonStr = rawContent.trimmingCharacters(in: .whitespacesAndNewlines)
        } else {
            return nil
        }

        guard let data = jsonStr.data(using: .utf8),
              let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              (obj["type"] as? String)?.lowercased() == "file",
              let fileUrl = (obj["file_url"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
              !fileUrl.isEmpty else {
            return nil
        }

        let name = (obj["file_name"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let size = (obj["file_size"] as? NSNumber)?.int64Value ?? 0
        let mime = (obj["mime_type"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        return ChatFileAttachmentInfo(
            fileUrl: fileUrl,
            fileName: (name?.isEmpty == false ? name! : "Tệp đính kèm"),
            fileSize: max(0, size),
            mimeType: (mime?.isEmpty == false ? mime! : "application/octet-stream")
        )
    }

    var formattedSize: String {
        if fileSize <= 0 { return "0 KB" }
        let kb = Double(fileSize) / 1024.0
        if kb < 1024.0 {
            return String(format: "%.1f KB", max(0.1, kb))
        }
        return String(format: "%.2f MB", kb / 1024.0)
    }
}

// MARK: - Story Reply Context Parsing (Android-Compatible JSON)

struct ChatStoryReplyQuote: Identifiable, Equatable {
    let storyId: String
    let mediaUrl: String
    let mediaType: String
    let caption: String
    let thumbnailUrl: String?
    let expiresAtMs: Int64

    var id: String { storyId.isEmpty ? mediaUrl : storyId }
    var isVideo: Bool { mediaType.caseInsensitiveCompare("VIDEO") == .orderedSame }
    var isExpired: Bool {
        guard expiresAtMs > 0 else { return false }
        return Int64(Date().timeIntervalSince1970 * 1000) >= expiresAtMs
    }

    static func parse(from rawJson: String?) -> ChatStoryReplyQuote? {
        guard let clean = rawJson?.trimmingCharacters(in: .whitespacesAndNewlines),
              !clean.isEmpty,
              let data = clean.data(using: .utf8),
              let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            return nil
        }
        let storyId = (obj["reply_to_story_id"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let mediaUrl = (obj["reply_to_story_media_url"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !storyId.isEmpty || !mediaUrl.isEmpty else { return nil }

        let rawType = (obj["reply_to_story_media_type"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "PHOTO"
        let caption = (obj["reply_to_story_caption"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let thumb = (obj["reply_to_story_thumbnail_url"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let expiresMs = (obj["reply_to_story_expires_at_ms"] as? NSNumber)?.int64Value ?? 0

        return ChatStoryReplyQuote(
            storyId: storyId,
            mediaUrl: mediaUrl,
            mediaType: rawType.isEmpty ? "PHOTO" : rawType,
            caption: caption,
            thumbnailUrl: thumb?.isEmpty == false ? thumb : nil,
            expiresAtMs: max(0, expiresMs)
        )
    }
}

// MARK: - ChatThreadViewModel

@MainActor
final class ChatThreadViewModel: ObservableObject {
    @Published var messages: [ChatMessageItem] = [] // chronological oldest -> newest
    @Published var reactionsByMessageId: [String: [MessageReactionRecord]] = [:]
    @Published var isLoading: Bool = false
    @Published var isSending: Bool = false
    @Published var typingLabel: String?
    @Published var isPeerOnline: Bool
    @Published var errorMessage: String?
    @Published var spamBlockedUntil: Date?

    let target: ChatConversationTarget

    private var cancellables: Set<AnyCancellable> = []
    private var typingClearTask: Task<Void, Never>?
    private var outgoingTypingStopTask: Task<Void, Never>?
    private var isSendingTypingNow: Bool = false

    static let quickReactionEmojis = ["❤️", "😆", "😮", "😢", "😡", "👍"]

    var isSpamLocked: Bool {
        guard let until = spamBlockedUntil else { return false }
        return Date() < until
    }

    init(target: ChatConversationTarget) {
        self.target = target
        self.isPeerOnline = target.isOnline
    }

    func start(using engineManager: EngineManager) async {
        bindEvents(from: engineManager)
        guard let engine = engineManager.engine else { return }

        engine.connectRealtimeWs()
        try? engine.joinWsConversation(
            conversationType: target.kind.rawValue,
            targetId: target.targetId
        )

        if let cachedThread = try? engine.getChatThreadState(
            conversationType: target.kind.rawValue,
            targetId: target.targetId
        ), !cachedThread.messages.isEmpty {
            applyRustThreadMessages(cachedThread.messages)
        }

        isLoading = messages.isEmpty
        errorMessage = nil

        do {
            switch target.kind {
            case .direct:
                _ = try await engine.fetchDirectMessages(peerId: target.targetId)
                _ = try? await engine.markDirectMessagesRead(peerId: target.targetId)
            case .group:
                _ = try await engine.fetchGroupFeed(groupId: target.targetId)
            }
            if let freshThread = try? engine.getChatThreadState(
                conversationType: target.kind.rawValue,
                targetId: target.targetId
            ) {
                applyRustThreadMessages(freshThread.messages)
            }
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }

        await refreshReactions(using: engine)
        isLoading = false
    }

    func refreshReactions(using engine: SoulLinkEngine) async {
        if let reactionUpdates = try? await engine.fetchConversationReactions(
            conversationType: target.kind.rawValue,
            targetId: target.targetId
        ) {
            var nextMap = reactionsByMessageId
            for item in reactionUpdates {
                if item.reactions.isEmpty {
                    nextMap.removeValue(forKey: item.messageId)
                } else {
                    nextMap[item.messageId] = item.reactions
                }
            }
            reactionsByMessageId = nextMap
        }
    }

    func stop(using engineManager: EngineManager) {
        typingClearTask?.cancel()
        outgoingTypingStopTask?.cancel()
        if isSendingTypingNow {
            sendTypingIndicator(false, using: engineManager)
        }
    }

    func notifyDraftChanged(_ text: String, using engineManager: EngineManager) {
        let hasText = !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        outgoingTypingStopTask?.cancel()

        if hasText {
            if !isSendingTypingNow {
                sendTypingIndicator(true, using: engineManager)
            }
            outgoingTypingStopTask = Task { [weak self] in
                try? await Task.sleep(nanoseconds: 2_500_000_000)
                guard !Task.isCancelled, let self else { return }
                self.sendTypingIndicator(false, using: engineManager)
            }
        } else if isSendingTypingNow {
            sendTypingIndicator(false, using: engineManager)
        }
    }

    func sendText(
        _ rawText: String,
        replyTo: ChatMessageItem?,
        using engineManager: EngineManager
    ) async -> Bool {
        guard let engine = engineManager.engine, !isSending, !isSpamLocked else { return false }
        let trimmed = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }

        isSending = true
        errorMessage = nil
        sendTypingIndicator(false, using: engineManager)
        defer { isSending = false }

        let replyPreviewText = replyTo.map { sanitizePreview($0.content) }
        let localId = "local-pending-\(UUID().uuidString)"
        let optimistic = makeOptimisticMessage(
            localId: localId,
            messageType: "TEXT",
            content: trimmed,
            imageUrls: [],
            replyTo: replyTo,
            replyPreview: replyPreviewText,
            engineManager: engineManager
        )
        messages.append(optimistic)

        do {
            switch target.kind {
            case .direct:
                let sent = try await engineManager.sendDirectMessage(
                    peerId: target.targetId,
                    messageType: "TEXT",
                    content: trimmed,
                    imageUrls: [],
                    videoUrl: nil,
                    videoThumbnailMediaId: nil,
                    replyToId: replyTo?.id,
                    replyPreview: replyPreviewText
                )
                reconcileSentDirectMessage(localId: localId, sent: sent, engine: engine)
            case .group:
                let sentEntry = try await engineManager.sendGroupChatMessage(
                    groupId: target.targetId,
                    content: trimmed,
                    imageUrls: [],
                    videoUrl: nil,
                    videoThumbnailUrl: nil,
                    replyToId: replyTo?.id,
                    replyPreview: replyPreviewText
                )
                reconcileSentGroupMessage(localId: localId, entry: sentEntry, engine: engine)
            }
            HapticFeedback.light()
            return true
        } catch {
            markOptimisticFailed(localId: localId)
            handleSendError(error, prefix: "Gửi tin nhắn thất bại")
            HapticFeedback.error()
            return false
        }
    }

    @discardableResult
    func sendPhotos(
        imagesData: [Data],
        caption: String,
        replyTo: ChatMessageItem?,
        using engineManager: EngineManager
    ) async -> Bool {
        guard let engine = engineManager.engine, !isSending, !isSpamLocked, !imagesData.isEmpty else { return false }
        isSending = true
        errorMessage = nil
        defer { isSending = false }

        let batch = Array(imagesData.prefix(10))
        let cleanCaption = caption.trimmingCharacters(in: .whitespacesAndNewlines)
        let replyPreviewText = replyTo.map { sanitizePreview($0.content) }
        let localId = "local-pending-\(UUID().uuidString)"
        let optimistic = makeOptimisticMessage(
            localId: localId,
            messageType: "IMAGE_GROUP",
            content: cleanCaption.isEmpty ? "📷 Đang gửi \(batch.count) ảnh..." : cleanCaption,
            imageUrls: [],
            replyTo: replyTo,
            replyPreview: replyPreviewText,
            engineManager: engineManager
        )
        messages.append(optimistic)

        do {
            var uploadedUrls: [String] = []
            uploadedUrls.reserveCapacity(batch.count)
            for rawData in batch {
                let compressed = LocalMediaProcessor.compressImageForUpload(data: rawData) ?? rawData
                let uploadedUrl = try await engine.uploadPostImageBytes(imageBytes: compressed)
                uploadedUrls.append(uploadedUrl)
            }

            switch target.kind {
            case .direct:
                let sent = try await engineManager.sendDirectMessage(
                    peerId: target.targetId,
                    messageType: "IMAGE_GROUP",
                    content: cleanCaption,
                    imageUrls: uploadedUrls,
                    videoUrl: nil,
                    videoThumbnailMediaId: nil,
                    replyToId: replyTo?.id,
                    replyPreview: replyPreviewText
                )
                reconcileSentDirectMessage(localId: localId, sent: sent, engine: engine)
            case .group:
                let sentEntry = try await engineManager.sendGroupChatMessage(
                    groupId: target.targetId,
                    content: cleanCaption,
                    imageUrls: uploadedUrls,
                    videoUrl: nil,
                    videoThumbnailUrl: nil,
                    replyToId: replyTo?.id,
                    replyPreview: replyPreviewText
                )
                reconcileSentGroupMessage(localId: localId, entry: sentEntry, engine: engine)
            }
            HapticFeedback.success()
            return true
        } catch {
            markOptimisticFailed(localId: localId)
            handleSendError(error, prefix: "Gửi ảnh thất bại")
            HapticFeedback.error()
            return false
        }
    }

    @discardableResult
    func sendFile(
        fileUrl: URL,
        replyTo: ChatMessageItem?,
        using engineManager: EngineManager
    ) async -> Bool {
        guard let engine = engineManager.engine, !isSending, !isSpamLocked else { return false }
        isSending = true
        errorMessage = nil
        defer { isSending = false }

        let didStartScope = fileUrl.startAccessingSecurityScopedResource()
        defer {
            if didStartScope {
                fileUrl.stopAccessingSecurityScopedResource()
            }
        }

        let fileName = fileUrl.lastPathComponent.isEmpty ? "attachment.bin" : fileUrl.lastPathComponent
        let replyPreviewText = replyTo.map { sanitizePreview($0.content) }
        let localId = "local-pending-\(UUID().uuidString)"
        let optimistic = makeOptimisticMessage(
            localId: localId,
            messageType: "TEXT",
            content: "📎 Đang gửi \(fileName)...",
            imageUrls: [],
            replyTo: replyTo,
            replyPreview: replyPreviewText,
            engineManager: engineManager
        )
        messages.append(optimistic)

        do {
            let attrs = try FileManager.default.attributesOfItem(atPath: fileUrl.path)
            let sizeBytes = (attrs[.size] as? NSNumber)?.int64Value ?? 0
            guard sizeBytes > 0 && sizeBytes <= 50 * 1024 * 1024 else {
                throw SoulLinkError.InvalidInput(reason: "Tệp đính kèm phải lớn hơn 0 byte và tối đa 50 MB.")
            }
            let mimeType = UTType(filenameExtension: fileUrl.pathExtension)?.preferredMIMEType ?? "application/octet-stream"
            let tempFileUrl = FileManager.default.temporaryDirectory
                .appendingPathComponent("chat_upload_\(UUID().uuidString)_\(fileName)")
            try await Task.detached(priority: .userInitiated) {
                if FileManager.default.fileExists(atPath: tempFileUrl.path) {
                    try? FileManager.default.removeItem(at: tempFileUrl)
                }
                try FileManager.default.copyItem(at: fileUrl, to: tempFileUrl)
            }.value
            defer { try? FileManager.default.removeItem(at: tempFileUrl) }

            let peerIdForUpload: String? = (target.kind == .direct) ? target.targetId : nil
            let uploaded = try await engine.uploadChatFileFromPath(
                peerId: peerIdForUpload,
                fileName: fileName,
                mimeType: mimeType,
                filePath: tempFileUrl.path
            )
            let encodedContent = ChatFileAttachmentInfo.encode(uploaded)

            switch target.kind {
            case .direct:
                let sent = try await engineManager.sendDirectMessage(
                    peerId: target.targetId,
                    messageType: "TEXT",
                    content: encodedContent,
                    imageUrls: [],
                    videoUrl: nil,
                    videoThumbnailMediaId: nil,
                    replyToId: replyTo?.id,
                    replyPreview: replyPreviewText
                )
                reconcileSentDirectMessage(localId: localId, sent: sent, engine: engine)
            case .group:
                let sentEntry = try await engineManager.sendGroupChatMessage(
                    groupId: target.targetId,
                    content: encodedContent,
                    imageUrls: [],
                    videoUrl: nil,
                    videoThumbnailUrl: nil,
                    replyToId: replyTo?.id,
                    replyPreview: replyPreviewText
                )
                reconcileSentGroupMessage(localId: localId, entry: sentEntry, engine: engine)
            }
            HapticFeedback.success()
            return true
        } catch {
            markOptimisticFailed(localId: localId)
            handleSendError(error, prefix: "Gửi tệp thất bại")
            HapticFeedback.error()
            return false
        }
    }

    func myReactionEmoji(for message: ChatMessageItem, myUserId: String) -> String? {
        if let list = reactionsByMessageId[message.id] {
            if !myUserId.isEmpty,
               let mine = list.first(where: { $0.userId.caseInsensitiveCompare(myUserId) == .orderedSame }) {
                return mine.emoji
            }
        }
        return message.isLiked ? "❤️" : nil
    }

    func groupedReactions(for message: ChatMessageItem) -> [(emoji: String, count: Int)] {
        let list = reactionsByMessageId[message.id] ?? []
        if !list.isEmpty {
            var order: [String] = []
            var counts: [String: Int] = [:]
            for r in list where !r.emoji.isEmpty {
                if counts[r.emoji] == nil {
                    order.append(r.emoji)
                }
                counts[r.emoji, default: 0] += 1
            }
            return order.map { ($0, counts[$0] ?? 1) }
        }
        if message.isLiked {
            return [("❤️", 1)]
        }
        return []
    }

    func toggleMessageHeart(
        messageId: String,
        emoji: String? = "❤️",
        using engineManager: EngineManager
    ) async {
        guard let engine = engineManager.engine else { return }
        HapticFeedback.light()

        let myId = engineManager.currentProfile?.id ?? ""
        var currentList = reactionsByMessageId[messageId] ?? []
        let myCurrentEmoji = currentList.first(where: {
            !myId.isEmpty && $0.userId.caseInsensitiveCompare(myId) == .orderedSame
        })?.emoji
        let nextEmoji: String? = (myCurrentEmoji == emoji) ? nil : emoji

        if !myId.isEmpty {
            currentList.removeAll { $0.userId.caseInsensitiveCompare(myId) == .orderedSame }
            if let nextEmoji, !nextEmoji.isEmpty {
                currentList.append(MessageReactionRecord(userId: myId, emoji: nextEmoji, createdAt: nil))
            }
            if currentList.isEmpty {
                reactionsByMessageId.removeValue(forKey: messageId)
            } else {
                reactionsByMessageId[messageId] = currentList
            }
        }

        if emoji == "❤️" || myCurrentEmoji == "❤️" {
            _ = try? engine.toggleMessageLikeLocally(messageId: messageId)
            refreshFromLocalThreadState(using: engine)
        }

        do {
            let serverReactions = try await engine.sendMessageReaction(messageId: messageId, emoji: nextEmoji)
            if serverReactions.isEmpty {
                reactionsByMessageId.removeValue(forKey: messageId)
            } else {
                reactionsByMessageId[messageId] = serverReactions
            }
        } catch {
            // Fallback via signed JSON endpoint if Core reaction wrapper hits transient error
            if let resp = try? await engineManager.sendSignedJsonRequest(
                method: nextEmoji == nil ? "DELETE" : "POST",
                path: "/api/v1/messages/\(messageId)/reactions",
                jsonObject: nextEmoji.map { ["emoji": $0, "reaction_type": $0] }
            ) {
                let dataObj = (resp["data"] as? [String: Any]) ?? resp
                if let arr = dataObj["reactions"] as? [[String: Any]] {
                    let parsed: [MessageReactionRecord] = arr.compactMap { item in
                        guard let uid = item["user_id"] as? String,
                              let em = item["emoji"] as? String, !em.isEmpty else {
                            return nil
                        }
                        return MessageReactionRecord(
                            userId: uid,
                            emoji: em,
                            createdAt: item["created_at"] as? String
                        )
                    }
                    if parsed.isEmpty {
                        reactionsByMessageId.removeValue(forKey: messageId)
                    } else {
                        reactionsByMessageId[messageId] = parsed
                    }
                }
            }
        }
    }

    func downloadAndShareFile(
        _ info: ChatFileAttachmentInfo,
        using engineManager: EngineManager
    ) async -> URL? {
        guard let engine = engineManager.engine else { return nil }
        do {
            let bytes = try await engine.fetchProtectedMediaBytes(pathOrUrl: info.fileUrl)
            let safeName = info.fileName.replacingOccurrences(of: "/", with: "_")
            let dest = FileManager.default.temporaryDirectory
                .appendingPathComponent("dl_\(UUID().uuidString)_\(safeName)")
            try await Task.detached(priority: .userInitiated) {
                try bytes.write(to: dest, options: .atomic)
            }.value
            HapticFeedback.success()
            return dest
        } catch {
            errorMessage = "Không thể tải tệp: \(EngineManager.formatCoreError(error))"
            HapticFeedback.error()
            return nil
        }
    }

    private func handleSendError(_ error: Error, prefix: String) {
        let formatted = EngineManager.formatCoreError(error)
        let lower = formatted.lowercased()
        if lower.contains("429") ||
            lower.contains("too_many") ||
            lower.contains("rate limit") ||
            lower.contains("quá nhanh") ||
            lower.contains("khóa trong 5 phút") ||
            lower.contains("lặp lại nội dung") {
            let remainingSecs = Self.extractCooldownSeconds(from: formatted) ?? 300
            spamBlockedUntil = Date().addingTimeInterval(TimeInterval(remainingSecs))
            errorMessage = nil
        } else {
            errorMessage = "\(prefix): \(formatted)"
        }
    }

    private static func extractCooldownSeconds(from text: String) -> Int? {
        guard let regex = try? NSRegularExpression(pattern: "còn\\s+(\\d+)\\s+giây", options: .caseInsensitive) else {
            return nil
        }
        let range = NSRange(text.startIndex..<text.endIndex, in: text)
        guard let match = regex.firstMatch(in: text, options: [], range: range),
              match.numberOfRanges > 1,
              let secRange = Range(match.range(at: 1), in: text),
              let secs = Int(text[secRange]) else {
            return nil
        }
        return max(10, min(600, secs))
    }

    func recallMessage(messageId: String, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        do {
            try await engine.recallMessage(messageId: messageId)
            refreshFromLocalThreadState(using: engine)
            HapticFeedback.success()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    func deleteMessageLocally(messageId: String, using engineManager: EngineManager) {
        guard let engine = engineManager.engine else { return }
        do {
            try engine.deleteMessageLocally(messageId: messageId)
            messages.removeAll { $0.id == messageId }
            HapticFeedback.light()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    func sanitizePreview(_ raw: String) -> String {
        if let file = ChatFileAttachmentInfo.parse(from: raw) {
            return "📎 \(file.fileName)"
        }
        if SharedPostCardPayload.parse(from: raw) != nil {
            return "📝 Đã chia sẻ bài viết"
        }
        if ChatLocationCardInfo.parse(from: raw) != nil {
            return "📍 Đã chia sẻ vị trí"
        }
        return String(raw.trimmingCharacters(in: .whitespacesAndNewlines).prefix(80))
    }

    func sendCurrentLocation(replyTo: ChatMessageItem?, using engineManager: EngineManager) async -> Bool {
        guard !isSending else { return false }
        isSending = true
        errorMessage = nil
        defer { isSending = false }
        do {
            let loc = try await LocationTrackerService.shared.fetchCurrentLocationAndArea()
            let content = ChatLocationCardInfo.encode(
                lat: loc.latitude,
                lng: loc.longitude,
                label: loc.cityDistrict.isEmpty ? "Vị trí hiện tại" : loc.cityDistrict
            )
            switch target.kind {
            case .direct:
                _ = try await engineManager.sendDirectMessage(
                    peerId: target.targetId,
                    messageType: "TEXT",
                    content: content,
                    replyToId: replyTo?.id,
                    replyPreview: replyTo.map { sanitizePreview($0.content) }
                )
            case .group:
                _ = try await engineManager.sendGroupChatMessage(
                    groupId: target.targetId,
                    content: content,
                    replyToId: replyTo?.id,
                    replyPreview: replyTo.map { sanitizePreview($0.content) }
                )
            }
            if let engine = engineManager.engine {
                refreshFromLocalThreadState(using: engine)
            }
            HapticFeedback.success()
            return true
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
            return false
        }
    }

    func clearConversation(scope: String, using engineManager: EngineManager) async -> Bool {
        guard let engine = engineManager.engine else { return false }
        do {
            _ = try await engine.clearConversationMessages(
                conversationType: target.kind.rawValue,
                targetId: target.targetId,
                scope: scope
            )
            messages.removeAll()
            HapticFeedback.success()
            return true
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
            return false
        }
    }

    // MARK: - Optimistic & Realtime Merge Helpers

    private func makeOptimisticMessage(
        localId: String,
        messageType: String,
        content: String,
        imageUrls: [String],
        replyTo: ChatMessageItem?,
        replyPreview: String?,
        engineManager: EngineManager
    ) -> ChatMessageItem {
        let profile = engineManager.currentProfile
        let myId = profile?.id ?? ""
        let myName = (profile?.displayName.isEmpty == false ? profile?.displayName : profile?.username) ?? "Bạn"
        let nowIso = ISO8601DateFormatter().string(from: Date())
        return ChatMessageItem(
            id: localId,
            conversationType: target.kind.rawValue,
            targetId: target.targetId,
            messageType: messageType,
            senderId: myId,
            senderName: myName,
            content: content,
            replyToId: replyTo?.id,
            replyPreview: replyPreview,
            replyToStoryJson: nil,
            imageMediaIds: imageUrls,
            videoUrl: nil,
            videoThumbnailMediaId: nil,
            memoryTitle: nil,
            memoryDate: nil,
            isMine: true,
            isLiked: false,
            isRecalled: false,
            isOptimistic: true,
            sentAt: nowIso,
            isEncrypted: target.kind == .direct,
            decryptError: nil,
            deliveryStatus: "SENDING"
        )
    }

    private func markOptimisticFailed(localId: String) {
        guard let idx = messages.firstIndex(where: { $0.id == localId }) else { return }
        let old = messages[idx]
        messages[idx] = ChatMessageItem(
            id: old.id,
            conversationType: old.conversationType,
            targetId: old.targetId,
            messageType: old.messageType,
            senderId: old.senderId,
            senderName: old.senderName,
            content: old.content,
            replyToId: old.replyToId,
            replyPreview: old.replyPreview,
            replyToStoryJson: old.replyToStoryJson,
            imageMediaIds: old.imageMediaIds,
            videoUrl: old.videoUrl,
            videoThumbnailMediaId: old.videoThumbnailMediaId,
            memoryTitle: old.memoryTitle,
            memoryDate: old.memoryDate,
            isMine: old.isMine,
            isLiked: old.isLiked,
            isRecalled: old.isRecalled,
            isOptimistic: true,
            sentAt: old.sentAt,
            isEncrypted: old.isEncrypted,
            decryptError: old.decryptError,
            deliveryStatus: "FAILED"
        )
    }

    private func reconcileSentDirectMessage(localId: String, sent: MessageRecord, engine: SoulLinkEngine) {
        messages.removeAll { $0.id == localId }
        refreshFromLocalThreadState(using: engine)
        mergeDirectMessageRecord(sent)
    }

    private func reconcileSentGroupMessage(localId: String, entry: GroupFeedEntryRecord, engine: SoulLinkEngine) {
        messages.removeAll { $0.id == localId }
        refreshFromLocalThreadState(using: engine)
        mergeGroupEntryRecord(entry, myUserId: nil)
    }

    private func mergeDirectMessageRecord(_ msg: MessageRecord) {
        let converted = ChatMessageItem(
            id: msg.id,
            conversationType: "DIRECT",
            targetId: target.targetId,
            messageType: msg.messageType,
            senderId: msg.senderId,
            senderName: msg.senderName,
            content: msg.content,
            replyToId: msg.replyToId,
            replyPreview: msg.replyPreview,
            replyToStoryJson: msg.replyToStoryJson,
            imageMediaIds: msg.imageMediaIds,
            videoUrl: msg.videoUrl,
            videoThumbnailMediaId: msg.videoThumbnailMediaId,
            memoryTitle: msg.memoryTitle,
            memoryDate: msg.memoryDate,
            isMine: msg.isMine,
            isLiked: msg.isLiked,
            isRecalled: msg.isRecalled,
            isOptimistic: false,
            sentAt: msg.sentAt,
            isEncrypted: msg.isEncrypted,
            decryptError: msg.decryptError,
            deliveryStatus: msg.deliveryStatus.isEmpty ? "SENT" : msg.deliveryStatus
        )
        if let idx = messages.firstIndex(where: { $0.id.caseInsensitiveCompare(msg.id) == .orderedSame }) {
            messages[idx] = converted
        } else {
            messages.append(converted)
        }
    }

    private func mergeGroupEntryRecord(_ entry: GroupFeedEntryRecord, myUserId: String?, isMineFallback: Bool = false) {
        let isMine = myUserId.map { !$0.isEmpty && entry.authorId.caseInsensitiveCompare($0) == .orderedSame } ?? isMineFallback
        let converted = ChatMessageItem(
            id: entry.id,
            conversationType: "GROUP",
            targetId: entry.groupId,
            messageType: entry.entryKind,
            senderId: entry.authorId,
            senderName: entry.authorDisplayName.isEmpty ? entry.authorUsername : entry.authorDisplayName,
            content: entry.content,
            replyToId: entry.replyToId,
            replyPreview: entry.replyPreview,
            replyToStoryJson: nil,
            imageMediaIds: entry.imageUrls,
            videoUrl: entry.videoUrl,
            videoThumbnailMediaId: entry.videoThumbnailMediaId,
            memoryTitle: nil,
            memoryDate: nil,
            isMine: isMine,
            isLiked: false,
            isRecalled: entry.isRecalled,
            isOptimistic: false,
            sentAt: entry.createdAt,
            isEncrypted: false,
            decryptError: nil,
            deliveryStatus: "SENT"
        )
        if let idx = messages.firstIndex(where: { $0.id.caseInsensitiveCompare(entry.id) == .orderedSame }) {
            messages[idx] = converted
        } else {
            messages.append(converted)
        }
    }

    // MARK: - Private Helpers

    private func sendTypingIndicator(_ isTyping: Bool, using engineManager: EngineManager) {
        guard let engine = engineManager.engine else { return }
        isSendingTypingNow = isTyping
        switch target.kind {
        case .direct:
            try? engine.sendWsTyping(toUserId: target.targetId, isTyping: isTyping)
        case .group:
            try? engine.sendWsGroupTyping(groupId: target.targetId, isTyping: isTyping)
        }
    }

    private func refreshFromLocalThreadState(using engine: SoulLinkEngine) {
        if let state = try? engine.getChatThreadState(
            conversationType: target.kind.rawValue,
            targetId: target.targetId
        ) {
            applyRustThreadMessages(state.messages)
        }
    }

    private func applyRustThreadMessages(_ newestFirst: [ChatMessageItem]) {
        // Preserve any local FAILED optimistic bubbles so user can see send errors
        let failedLocal = self.messages.filter { $0.id.hasPrefix("local-pending-") && $0.deliveryStatus == "FAILED" }
        // Rust Core returns newest-first; SwiftUI ScrollView renders chronologically oldest -> newest
        self.messages = Array(newestFirst.reversed()) + failedLocal
    }

    private func bindEvents(from engineManager: EngineManager) {
        guard cancellables.isEmpty else { return }
        engineManager.eventBridge.eventsPublisher
            .receive(on: DispatchQueue.main)
            .sink { [weak self] event in
                guard let self else { return }
                switch event {
                case .chatThreadUpdated(let thread):
                    if thread.conversationType.caseInsensitiveCompare(self.target.kind.rawValue) == .orderedSame,
                       thread.targetId.caseInsensitiveCompare(self.target.targetId) == .orderedSame {
                        self.applyRustThreadMessages(thread.messages)
                    }

                case .directMessageReceived(let peerId, let msg, _, _):
                    if self.target.kind == .direct,
                       peerId.caseInsensitiveCompare(self.target.targetId) == .orderedSame,
                       let engine = engineManager.engine {
                        self.refreshFromLocalThreadState(using: engine)
                        self.mergeDirectMessageRecord(msg)
                        if !msg.isMine {
                            Task {
                                _ = try? await engine.markDirectMessagesRead(peerId: self.target.targetId)
                                await self.refreshReactions(using: engine)
                            }
                        }
                    }

                case .groupMessageReceived(let groupId, let entry, _):
                    if self.target.kind == .group,
                       groupId.caseInsensitiveCompare(self.target.targetId) == .orderedSame,
                       let engine = engineManager.engine {
                        self.refreshFromLocalThreadState(using: engine)
                        self.mergeGroupEntryRecord(entry, myUserId: engineManager.currentProfile?.id)
                        Task { await self.refreshReactions(using: engine) }
                    }

                case .typingChanged(let convType, let targetId, let senderName, let isTyping):
                    if convType.caseInsensitiveCompare(self.target.kind.rawValue) == .orderedSame,
                       targetId.caseInsensitiveCompare(self.target.targetId) == .orderedSame {
                        self.typingClearTask?.cancel()
                        if isTyping {
                            let who: String
                            if let senderName, !senderName.isEmpty {
                                who = senderName
                            } else {
                                who = self.target.title
                            }
                            self.typingLabel = "\(who) đang nhập..."
                            self.typingClearTask = Task { [weak self] in
                                try? await Task.sleep(nanoseconds: 3_500_000_000)
                                guard !Task.isCancelled else { return }
                                self?.typingLabel = nil
                            }
                        } else {
                            self.typingLabel = nil
                        }
                    }

                case .presenceUpdated(let userId, let isOnline):
                    if self.target.kind == .direct,
                       userId.caseInsensitiveCompare(self.target.targetId) == .orderedSame {
                        self.isPeerOnline = isOnline
                    }

                case .messageRecalled(let convType, let targetId, _):
                    if convType.caseInsensitiveCompare(self.target.kind.rawValue) == .orderedSame,
                       targetId.caseInsensitiveCompare(self.target.targetId) == .orderedSame,
                       let engine = engineManager.engine {
                        self.refreshFromLocalThreadState(using: engine)
                    }

                case .wsConnectionChanged(let state):
                    if case .connected = state, let engine = engineManager.engine {
                        try? engine.joinWsConversation(
                            conversationType: self.target.kind.rawValue,
                            targetId: self.target.targetId
                        )
                        Task { [weak self] in
                            guard let self else { return }
                            switch self.target.kind {
                            case .direct:
                                _ = try? await engine.fetchDirectMessages(peerId: self.target.targetId)
                            case .group:
                                _ = try? await engine.fetchGroupFeed(groupId: self.target.targetId)
                            }
                            self.refreshFromLocalThreadState(using: engine)
                            await self.refreshReactions(using: engine)
                        }
                    }

                default:
                    break
                }
            }
            .store(in: &cancellables)
    }
}

// MARK: - ChatThreadView

struct ChatThreadView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @ObservedObject private var draftStore = ChatDraftAndScrollStore.shared
    @StateObject private var vm: ChatThreadViewModel

    let initialScrollMessageId: String?

    @State private var draftText: String = ""
    @State private var replyingTo: ChatMessageItem?
    @State private var pickedPhotoItems: [PhotosPickerItem] = []
    @State private var showFileImporter: Bool = false
    @State private var didPerformInitialScroll: Bool = false
    @State private var reactionPickerMessageId: String?
    @State private var highlightedMessageId: String?
    @State private var highlightClearTask: Task<Void, Never>?
    @State private var previewImagePath: String?
    @State private var viewingReplyStory: ChatStoryReplyQuote?
    @State private var sharedFileUrl: URL?
    @State private var downloadingMessageId: String?
    @State private var showClearConversationDialog: Bool = false
    @State private var showReportSheet: Bool = false
    @State private var showPeerProfile: Bool = false

    init(target: ChatConversationTarget, initialScrollMessageId: String? = nil) {
        self.initialScrollMessageId = initialScrollMessageId
        _vm = StateObject(wrappedValue: ChatThreadViewModel(target: target))
    }

    var body: some View {
        VStack(spacing: 0) {
            if engineManager.isNetworkOffline || !engineManager.isWsConnected {
                connectionBanner
            }

            if let until = vm.spamBlockedUntil {
                spamCooldownBanner(until: until)
            }

            if let errorMsg = vm.errorMessage, !errorMsg.isEmpty {
                HStack(spacing: 8) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .foregroundColor(AppPalette.danger)
                    Text(errorMsg)
                        .font(.caption)
                        .foregroundColor(AppPalette.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Button("Thử lại") {
                        HapticFeedback.light()
                        Task { await vm.start(using: engineManager) }
                    }
                    .font(.caption.weight(.bold))
                    .foregroundColor(AppPalette.primary)
                    Button {
                        vm.errorMessage = nil
                    } label: {
                        Image(systemName: "xmark")
                            .font(.caption2.bold())
                            .foregroundColor(AppPalette.danger)
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(AppPalette.dangerSoft)
            }

            messagesScrollArea

            if let typingLabel = vm.typingLabel {
                HStack(spacing: 6) {
                    MeyinLoadingView()
                        .scaleEffect(0.7)
                    Text(typingLabel)
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                    Spacer()
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 6)
                .background(AppPalette.background)
            }

            Divider()
            replyPreviewBanner
            composerBar
        }
        .background(AppPalette.background.ignoresSafeArea())
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .principal) {
                HStack(spacing: 8) {
                    AvatarCircleView(avatarUrl: vm.target.avatarUrl, displayName: vm.target.title, size: 30)
                    VStack(alignment: .leading, spacing: 1) {
                        HStack(spacing: 4) {
                            Text(vm.target.title)
                                .font(.subheadline.weight(.bold))
                                .foregroundColor(AppPalette.textPrimary)
                                .lineLimit(1)
                            if vm.target.isVerified {
                                VerifiedRealUserStarBadge(compact: true)
                            }
                        }
                        HStack(spacing: 4) {
                            if vm.target.kind == .direct {
                                Circle()
                                    .fill(vm.isPeerOnline ? AppPalette.success : AppPalette.textSecondary.opacity(0.5))
                                    .frame(width: 6, height: 6)
                                Text(vm.isPeerOnline ? "Đang hoạt động · E2EE" : "Ngoại tuyến · E2EE")
                                    .font(.caption2)
                                    .foregroundColor(AppPalette.textSecondary)
                            } else {
                                Text(vm.target.subtitle)
                                    .font(.caption2)
                                    .foregroundColor(AppPalette.textSecondary)
                            }
                        }
                    }
                }
            }
            ToolbarItemGroup(placement: .navigationBarTrailing) {
                if vm.target.kind == .direct {
                    Button {
                        HapticFeedback.light()
                        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                        CallSessionManager.shared.startOutgoingCall(
                            peerId: vm.target.targetId,
                            peerName: vm.target.title,
                            peerAvatar: vm.target.avatarUrl,
                            isVideo: false
                        )
                    } label: {
                        Image(systemName: "phone.fill")
                            .font(.subheadline)
                            .foregroundColor(AppPalette.primary)
                    }
                    .accessibilityLabel("Gọi thoại")

                    Button {
                        HapticFeedback.light()
                        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                        CallSessionManager.shared.startOutgoingCall(
                            peerId: vm.target.targetId,
                            peerName: vm.target.title,
                            peerAvatar: vm.target.avatarUrl,
                            isVideo: true
                        )
                    } label: {
                        Image(systemName: "video.fill")
                            .font(.subheadline)
                            .foregroundColor(AppPalette.primary)
                    }
                    .accessibilityLabel("Gọi video")
                }

                Menu {
                    if vm.target.kind == .direct {
                        Button {
                            showPeerProfile = true
                        } label: {
                            Label("Xem trang cá nhân", systemImage: "person.crop.circle")
                        }
                    }
                    Button {
                        showClearConversationDialog = true
                    } label: {
                        Label("Xóa lịch sử trò chuyện", systemImage: "trash")
                    }
                    if vm.target.kind == .direct {
                        Button(role: .destructive) {
                            showReportSheet = true
                        } label: {
                            Label("Báo cáo người dùng", systemImage: "flag")
                        }
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textPrimary)
                }
            }
        }
        .onAppear {
            draftText = draftStore.draft(for: vm.target.conversationKey)
        }
        .onDisappear {
            highlightClearTask?.cancel()
            draftStore.setDraft(draftText, for: vm.target.conversationKey)
            vm.stop(using: engineManager)
        }
        .task {
            await vm.start(using: engineManager)
        }
        .onChange(of: draftText) { newText in
            draftStore.setDraft(newText, for: vm.target.conversationKey)
            vm.notifyDraftChanged(newText, using: engineManager)
        }
        .onChange(of: pickedPhotoItems) { newItems in
            guard !newItems.isEmpty else { return }
            Task {
                var imagesData: [Data] = []
                imagesData.reserveCapacity(newItems.count)
                for item in newItems.prefix(10) {
                    if let data = try? await item.loadTransferable(type: Data.self) {
                        imagesData.append(data)
                    }
                }
                if !imagesData.isEmpty {
                    let sent = await vm.sendPhotos(
                        imagesData: imagesData,
                        caption: draftText,
                        replyTo: replyingTo,
                        using: engineManager
                    )
                    if sent {
                        draftText = ""
                        replyingTo = nil
                    }
                }
                pickedPhotoItems = []
            }
        }
        .fileImporter(
            isPresented: $showFileImporter,
            allowedContentTypes: [.item],
            allowsMultipleSelection: true
        ) { result in
            if case .success(let urls) = result, !urls.isEmpty {
                Task {
                    let currentReply = replyingTo
                    var anySent = false
                    for url in urls.prefix(5) {
                        if await vm.sendFile(fileUrl: url, replyTo: currentReply, using: engineManager) {
                            anySent = true
                        }
                    }
                    if anySent {
                        replyingTo = nil
                    }
                }
            }
        }
        .fullScreenCover(isPresented: Binding(
            get: { previewImagePath != nil },
            set: { if !$0 { previewImagePath = nil } }
        )) {
            if let path = previewImagePath {
                ZStack(alignment: .topTrailing) {
                    Color.black.ignoresSafeArea()
                    ProtectedAsyncImage(urlOrPath: path, contentMode: .fit)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                    Button {
                        previewImagePath = nil
                    } label: {
                        Image(systemName: "xmark")
                            .font(.headline.bold())
                            .foregroundColor(.white)
                            .frame(width: 38, height: 38)
                            .background(Color.black.opacity(0.65))
                            .clipShape(Circle())
                    }
                    .padding(18)
                }
            }
        }
        .fullScreenCover(item: $viewingReplyStory) { story in
            ChatStoryReplyPreviewSheet(story: story)
                .environmentObject(engineManager)
        }
        .sheet(isPresented: Binding(
            get: { sharedFileUrl != nil },
            set: {
                if !$0 {
                    if let url = sharedFileUrl {
                        try? FileManager.default.removeItem(at: url)
                    }
                    sharedFileUrl = nil
                }
            }
        )) {
            if let url = sharedFileUrl {
                ChatFileShareSheet(items: [url])
            }
        }
        .confirmationDialog(
            "Xóa lịch sử cuộc trò chuyện?",
            isPresented: $showClearConversationDialog,
            titleVisibility: .visible
        ) {
            Button("Chỉ xóa ở phía tôi", role: .destructive) {
                Task { _ = await vm.clearConversation(scope: "ME", using: engineManager) }
            }
            if vm.target.kind == .direct {
                Button("Xóa với cả hai người", role: .destructive) {
                    Task { _ = await vm.clearConversation(scope: "EVERYONE", using: engineManager) }
                }
            }
            Button("Hủy", role: .cancel) {}
        } message: {
            Text("Tin nhắn sẽ bị xóa khỏi đoạn chat này.")
        }
        .sheet(isPresented: $showReportSheet) {
            ReportSheetView(
                reportedUserId: vm.target.targetId,
                reportedDisplayName: vm.target.title,
                targetType: "private_chat"
            )
            .environmentObject(engineManager)
        }
        .sheet(isPresented: $showPeerProfile) {
            NavigationStack {
                PublicUserProfileView(userId: vm.target.targetId) { _ in
                    showPeerProfile = false
                }
                .environmentObject(engineManager)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Đóng") { showPeerProfile = false }
                    }
                }
            }
        }
    }

    private func spamCooldownBanner(until: Date) -> some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            let remaining = max(0, Int(until.timeIntervalSince(context.date).rounded(.down)))
            let mins = remaining / 60
            let secs = remaining % 60
            if remaining > 0 {
                HStack(spacing: 10) {
                    Image(systemName: "clock.badge.exclamationmark.fill")
                        .foregroundColor(AppPalette.danger)
                    Text(String(format: "Tạm khóa gửi tin nhắn do gửi quá nhanh (chống spam). Mở khóa sau %02d:%02d.", mins, secs))
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 9)
                .background(AppPalette.dangerSoft)
            } else {
                Color.clear
                    .frame(height: 0)
                    .onAppear {
                        vm.spamBlockedUntil = nil
                    }
            }
        }
    }

    private var connectionBanner: some View {
        let isOffline = engineManager.isNetworkOffline
        let accent: Color = isOffline ? AppPalette.danger : AppPalette.warning
        return HStack(spacing: 8) {
            Image(systemName: isOffline ? "wifi.slash" : "arrow.triangle.2.circlepath")
                .font(.caption)
                .foregroundColor(accent)
            Text(isOffline
                 ? "Mất kết nối mạng. Tin nhắn sẽ tự đồng bộ khi có mạng lại."
                 : "WebSocket chưa thông — đang kết nối lại...")
                .font(.caption2.weight(.medium))
                .foregroundColor(accent)
                .frame(maxWidth: .infinity, alignment: .leading)
            if !isOffline {
                Button("Kết nối lại") {
                    HapticFeedback.light()
                    engineManager.reconnectRealtimeNow(triggerFullSync: true)
                    Task { await vm.start(using: engineManager) }
                }
                .font(.caption2.weight(.bold))
                .foregroundColor(AppPalette.primary)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 6)
        .background(isOffline ? AppPalette.dangerSoft : AppPalette.warningSoft)
    }

    private var messagesScrollArea: some View {
        ScrollViewReader { proxy in
            Group {
                if vm.isLoading && vm.messages.isEmpty {
                    VStack(spacing: 10) {
                        MeyinLoadingView()
                        Text("Đang giải mã E2EE & tải hội thoại...")
                            .font(.footnote)
                            .foregroundColor(AppPalette.textSecondary)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if vm.messages.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "lock.shield.fill")
                            .font(.system(size: 36))
                            .foregroundColor(AppPalette.primary)
                        Text("Bắt đầu cuộc trò chuyện bảo mật")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(AppPalette.textPrimary)
                        Text("Tin nhắn 1-1 được mã hóa đầu cuối X25519 + AES-256-GCM trực tiếp trong Rust Core.")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 28)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    ScrollView {
                        LazyVStack(spacing: 10) {
                            ForEach(vm.messages, id: \.id) { msg in
                                messageBubbleRow(msg, scrollProxy: proxy)
                                    .id(msg.id)
                                    .onAppear {
                                        draftStore.saveScrollMessageId(msg.id, for: vm.target.conversationKey)
                                    }
                            }
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 12)
                    }
                }
            }
            .onChange(of: vm.messages.count) { _ in
                scrollAppropriately(proxy: proxy)
            }
            .onChange(of: vm.messages.last?.id) { newLastId in
                if didPerformInitialScroll, let newLastId {
                    withAnimation(.easeOut(duration: 0.2)) {
                        proxy.scrollTo(newLastId, anchor: .bottom)
                    }
                }
            }
        }
    }

    private func scrollAppropriately(proxy: ScrollViewProxy) {
        guard !vm.messages.isEmpty else { return }
        if !didPerformInitialScroll {
            didPerformInitialScroll = true
            let preferredId = initialScrollMessageId
                ?? draftStore.savedScrollMessageId(for: vm.target.conversationKey)
            if let preferredId, vm.messages.contains(where: { $0.id == preferredId }) {
                proxy.scrollTo(preferredId, anchor: .center)
            } else if let lastId = vm.messages.last?.id {
                proxy.scrollTo(lastId, anchor: .bottom)
            }
        }
    }

    private func scrollToAndHighlightMessage(_ targetId: String, scrollProxy: ScrollViewProxy) {
        let cleanId = targetId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanId.isEmpty,
              let matched = vm.messages.first(where: { $0.id.caseInsensitiveCompare(cleanId) == .orderedSame }) else {
            return
        }
        HapticFeedback.light()
        withAnimation(.easeInOut(duration: 0.25)) {
            scrollProxy.scrollTo(matched.id, anchor: .center)
        }
        highlightClearTask?.cancel()
        highlightedMessageId = matched.id
        highlightClearTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 1_800_000_000)
            guard !Task.isCancelled else { return }
            if highlightedMessageId == matched.id {
                withAnimation(.easeOut(duration: 0.25)) {
                    highlightedMessageId = nil
                }
            }
        }
    }

    private func messageBubbleRow(_ msg: ChatMessageItem, scrollProxy: ScrollViewProxy) -> some View {
        let myUserId = engineManager.currentProfile?.id ?? ""
        let myReaction = vm.myReactionEmoji(for: msg, myUserId: myUserId)
        let groupedRx = vm.groupedReactions(for: msg)
        let filePayload = msg.isRecalled ? nil : ChatFileAttachmentInfo.parse(from: msg.content)
        let storyQuote = msg.isRecalled ? nil : ChatStoryReplyQuote.parse(from: msg.replyToStoryJson)
        let isHighlighted = highlightedMessageId == msg.id

        if msg.messageType.uppercased() == "CALL_LOG" {
            return AnyView(
                HStack(spacing: 8) {
                    Image(systemName: "phone.fill")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                    Text(msg.content.isEmpty ? "Nhật ký cuộc gọi" : msg.content)
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                    Text("· \(VietnameseTimeFormatter.relative(from: msg.sentAt))")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary.opacity(0.8))
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(AppPalette.surface)
                .clipShape(Capsule())
                .frame(maxWidth: .infinity)
            )
        }

        return AnyView(VStack(alignment: msg.isMine ? .trailing : .leading, spacing: 4) {
            if reactionPickerMessageId == msg.id {
                HStack(spacing: 8) {
                    ForEach(ChatThreadViewModel.quickReactionEmojis, id: \.self) { emoji in
                        Button {
                            reactionPickerMessageId = nil
                            Task { await vm.toggleMessageHeart(messageId: msg.id, emoji: emoji, using: engineManager) }
                        } label: {
                            Text(emoji)
                                .font(.title3)
                                .padding(6)
                                .background(myReaction == emoji ? AppPalette.primarySoft : AppPalette.surface)
                                .clipShape(Circle())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 8)
                .padding(.vertical, 4)
                .background(AppPalette.canvas)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75))
            }

            HStack(alignment: .bottom, spacing: 8) {
                if msg.isMine {
                    Spacer(minLength: 48)
                }

                VStack(alignment: msg.isMine ? .trailing : .leading, spacing: 4) {
                    if !msg.isMine && vm.target.kind == .group && !msg.senderName.isEmpty {
                        Text(msg.senderName)
                            .font(.caption2.weight(.semibold))
                            .foregroundColor(AppPalette.textSecondary)
                            .padding(.leading, 4)
                    }

                    VStack(alignment: .leading, spacing: 6) {
                        if let storyQuote {
                            storyReplyContextCard(storyQuote, isMine: msg.isMine)
                        } else if let replyPreview = msg.replyPreview, !replyPreview.isEmpty, !msg.isRecalled {
                            Button {
                                if let replyId = msg.replyToId, !replyId.isEmpty {
                                    scrollToAndHighlightMessage(replyId, scrollProxy: scrollProxy)
                                }
                            } label: {
                                HStack(spacing: 6) {
                                    Rectangle()
                                        .fill(msg.isMine ? Color.white.opacity(0.85) : AppPalette.primary)
                                        .frame(width: 3)
                                    Text("↩ \(vm.sanitizePreview(replyPreview))")
                                        .font(.caption2)
                                        .foregroundColor(msg.isMine ? Color.white.opacity(0.92) : AppPalette.textSecondary)
                                        .lineLimit(2)
                                        .multilineTextAlignment(.leading)
                                }
                                .padding(.horizontal, 8)
                                .padding(.vertical, 5)
                                .background(msg.isMine ? Color.black.opacity(0.18) : AppPalette.surfaceElevated)
                                .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                            }
                            .buttonStyle(.plain)
                        }

                        if msg.isRecalled {
                            Text("Tin nhắn đã bị thu hồi")
                                .font(.subheadline.italic())
                                .foregroundColor(msg.isMine ? Color.white.opacity(0.8) : AppPalette.textSecondary)
                        } else if let decryptErr = msg.decryptError, !decryptErr.isEmpty {
                            HStack(spacing: 6) {
                                Image(systemName: "lock.slash.fill")
                                    .font(.caption)
                                Text("Không thể giải mã E2EE: \(decryptErr)")
                                    .font(.caption)
                            }
                            .foregroundColor(msg.isMine ? .white : AppPalette.warning)
                        } else {
                            if let videoUrl = msg.videoUrl, !videoUrl.isEmpty {
                                FeedVideoPlayerView(
                                    videoPath: videoUrl,
                                    thumbnailUrl: nil,
                                    thumbnailMediaId: msg.videoThumbnailMediaId,
                                    height: 180
                                )
                                .id(videoUrl)
                                .frame(maxWidth: 230)
                            }

                            if msg.imageMediaIds.count == 1, let singleImg = msg.imageMediaIds.first {
                                Button {
                                    HapticFeedback.light()
                                    previewImagePath = singleImg
                                } label: {
                                    ProtectedAsyncImage(urlOrPath: singleImg, contentMode: .fill)
                                        .id(singleImg)
                                        .frame(width: 215, height: 180)
                                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                }
                                .buttonStyle(.plain)
                            } else if msg.imageMediaIds.count > 1 {
                                LazyVGrid(
                                    columns: [
                                        GridItem(.flexible(), spacing: 4),
                                        GridItem(.flexible(), spacing: 4),
                                    ],
                                    spacing: 4
                                ) {
                                    ForEach(Array(msg.imageMediaIds.enumerated()), id: \.offset) { _, imgPath in
                                        Button {
                                            HapticFeedback.light()
                                            previewImagePath = imgPath
                                        } label: {
                                            ProtectedAsyncImage(urlOrPath: imgPath, contentMode: .fill)
                                                .id(imgPath)
                                                .frame(height: 108)
                                                .frame(maxWidth: .infinity)
                                                .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }
                                .frame(width: 224)
                            }

                            if let filePayload {
                                Button {
                                    guard downloadingMessageId == nil else { return }
                                    downloadingMessageId = msg.id
                                    Task {
                                        defer { downloadingMessageId = nil }
                                        if let url = await vm.downloadAndShareFile(filePayload, using: engineManager) {
                                            sharedFileUrl = url
                                        }
                                    }
                                } label: {
                                    HStack(spacing: 10) {
                                        if downloadingMessageId == msg.id {
                                            MeyinLoadingView()
                                                .tint(msg.isMine ? .white : AppPalette.primary)
                                        } else {
                                            Image(systemName: "doc.fill")
                                                .font(.title3)
                                                .foregroundColor(msg.isMine ? .white : AppPalette.primary)
                                        }
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(filePayload.fileName)
                                                .font(.caption.weight(.semibold))
                                                .foregroundColor(msg.isMine ? .white : AppPalette.textPrimary)
                                                .lineLimit(2)
                                            Text("\(filePayload.formattedSize) · Nhấn để tải")
                                                .font(.caption2)
                                                .foregroundColor(msg.isMine ? Color.white.opacity(0.8) : AppPalette.textSecondary)
                                        }
                                    }
                                    .padding(8)
                                    .background(msg.isMine ? Color.black.opacity(0.18) : AppPalette.surfaceElevated)
                                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                                }
                                .buttonStyle(.plain)
                            } else if let sharedPost = SharedPostCardPayload.parse(from: msg.content) {
                                sharedPostCardBubble(sharedPost, isMine: msg.isMine)
                            } else if let locationInfo = ChatLocationCardInfo.parse(from: msg.content) {
                                locationCardBubble(locationInfo, isMine: msg.isMine)
                            } else if let productInfo = ChatProductInquiryInfo.parse(from: msg.content, messageType: msg.messageType) {
                                productInquiryBubble(productInfo, isMine: msg.isMine)
                            } else if !msg.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                                Text(msg.content)
                                    .font(.subheadline)
                                    .foregroundColor(msg.isMine ? .white : AppPalette.textPrimary)
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                        }

                        HStack(spacing: 4) {
                            if msg.isEncrypted {
                                Image(systemName: "lock.fill")
                                    .font(.system(size: 8))
                            }
                            Text(VietnameseTimeFormatter.relative(from: msg.sentAt))
                                .font(.system(size: 10))
                            if msg.isMine {
                                Text("·")
                                Text(deliveryLabel(msg.deliveryStatus))
                                    .font(.system(size: 10))
                            }
                        }
                        .foregroundColor(msg.isMine ? Color.white.opacity(0.78) : AppPalette.textSecondary)
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 9)
                    .background(msg.isMine ? AppPalette.primary : AppPalette.surface)
                    .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .stroke(
                                isHighlighted ? AppPalette.warning : (msg.isMine ? Color.clear : AppPalette.border.opacity(0.45)),
                                lineWidth: isHighlighted ? 2.2 : 0.75
                            )
                    )
                    .onTapGesture(count: 2) {
                        guard !msg.isRecalled else { return }
                        Task { await vm.toggleMessageHeart(messageId: msg.id, emoji: "❤️", using: engineManager) }
                    }
                    .contextMenu {
                        if !msg.isRecalled {
                            Button {
                                replyingTo = msg
                            } label: {
                                Label("Trả lời", systemImage: "arrowshape.turn.up.left")
                            }

                            Button {
                                reactionPickerMessageId = reactionPickerMessageId == msg.id ? nil : msg.id
                            } label: {
                                Label("Thả cảm xúc", systemImage: "face.smiling")
                            }

                            Button {
                                Task { await vm.toggleMessageHeart(messageId: msg.id, emoji: "❤️", using: engineManager) }
                            } label: {
                                Label(myReaction != nil ? "Bỏ cảm xúc" : "Thả tim ❤️", systemImage: "heart")
                            }
                        }

                        if msg.isMine && !msg.isRecalled {
                            Button(role: .destructive) {
                                Task { await vm.recallMessage(messageId: msg.id, using: engineManager) }
                            } label: {
                                Label("Thu hồi tin nhắn", systemImage: "arrow.uturn.backward")
                            }
                        }

                        Button(role: .destructive) {
                            vm.deleteMessageLocally(messageId: msg.id, using: engineManager)
                        } label: {
                            Label("Xóa ở máy này", systemImage: "trash")
                        }
                    }

                    if !groupedRx.isEmpty && !msg.isRecalled {
                        Button {
                            Task {
                                await vm.toggleMessageHeart(
                                    messageId: msg.id,
                                    emoji: myReaction ?? groupedRx.first?.emoji ?? "❤️",
                                    using: engineManager
                                )
                            }
                        } label: {
                            HStack(spacing: 4) {
                                ForEach(groupedRx, id: \.emoji) { entry in
                                    Text(entry.count > 1 ? "\(entry.emoji)\(entry.count)" : entry.emoji)
                                        .font(.caption2.weight(.semibold))
                                }
                            }
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2)
                            .background(myReaction != nil ? AppPalette.primarySoft : AppPalette.canvas)
                            .clipShape(Capsule())
                            .overlay(
                                Capsule().stroke(
                                    myReaction != nil ? AppPalette.primary.opacity(0.45) : AppPalette.border.opacity(0.5),
                                    lineWidth: 0.75
                                )
                            )
                        }
                        .buttonStyle(.plain)
                        .offset(y: -4)
                    }
                }

                if !msg.isMine {
                    Spacer(minLength: 48)
                }
            }
        })
    }

    @ViewBuilder
    private func storyReplyContextCard(_ storyQuote: ChatStoryReplyQuote, isMine: Bool) -> some View {
        let header = isMine ? "Bạn đã trả lời tin" : "Đã trả lời tin của bạn"
        VStack(alignment: .leading, spacing: 4) {
            Text(header)
                .font(.caption2.weight(.semibold))
                .foregroundColor(isMine ? Color.white.opacity(0.85) : AppPalette.textSecondary)

            if storyQuote.storyId.isEmpty || storyQuote.isExpired {
                Text("Tin (Story) này không còn khả dụng")
                    .font(.caption2.italic())
                    .foregroundColor(isMine ? Color.white.opacity(0.8) : AppPalette.textSecondary)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 8)
                    .background(isMine ? Color.black.opacity(0.18) : AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
            } else {
                let thumb = storyQuote.thumbnailUrl ?? storyQuote.mediaUrl
                Button {
                    HapticFeedback.light()
                    viewingReplyStory = storyQuote
                } label: {
                    HStack(spacing: 8) {
                        ZStack {
                            if !thumb.isEmpty {
                                ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                                    .frame(width: 48, height: 68)
                                    .clipped()
                            } else {
                                Color.black.opacity(0.25)
                                    .frame(width: 48, height: 68)
                            }
                            if storyQuote.isVideo {
                                Image(systemName: "play.circle.fill")
                                    .font(.title3)
                                    .foregroundColor(.white)
                                    .shadow(radius: 2)
                            }
                        }
                        .frame(width: 48, height: 68)
                        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

                        Text(storyQuote.caption.isEmpty ? (storyQuote.isVideo ? "Video Story" : "Ảnh Story") : storyQuote.caption)
                            .font(.caption2)
                            .foregroundColor(isMine ? .white : AppPalette.textPrimary)
                            .lineLimit(3)
                            .multilineTextAlignment(.leading)
                    }
                    .padding(6)
                    .background(isMine ? Color.black.opacity(0.22) : AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                }
                .buttonStyle(.plain)
            }
        }
    }

    @ViewBuilder
    private var replyPreviewBanner: some View {
        if let replyingTo {
            HStack(spacing: 8) {
                Rectangle()
                    .fill(AppPalette.primary)
                    .frame(width: 3, height: 28)
                VStack(alignment: .leading, spacing: 1) {
                    Text("Đang trả lời \(replyingTo.isMine ? "chính bạn" : replyingTo.senderName)")
                        .font(.caption2.weight(.bold))
                        .foregroundColor(AppPalette.primary)
                    Text(vm.sanitizePreview(replyingTo.content))
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }
                Spacer()
                Button {
                    self.replyingTo = nil
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundColor(AppPalette.textSecondary)
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .background(AppPalette.surfaceElevated)
        }
    }

    private var composerBar: some View {
        HStack(spacing: 8) {
            PhotosPicker(
                selection: $pickedPhotoItems,
                maxSelectionCount: 10,
                matching: .images,
                photoLibrary: .shared()
            ) {
                Image(systemName: "photo.on.rectangle.angled")
                    .font(.body)
                    .foregroundColor(AppPalette.primary)
                    .frame(width: 36, height: 36)
                    .aspectRatio(1, contentMode: .fit)
                    .background(AppPalette.surface)
                    .clipShape(Circle())
            }
            .fixedSize()
            .disabled(vm.isSending || vm.isSpamLocked)

            Button {
                HapticFeedback.light()
                showFileImporter = true
            } label: {
                Image(systemName: "paperclip")
                    .font(.body)
                    .foregroundColor(AppPalette.secondary)
                    .frame(width: 36, height: 36)
                    .aspectRatio(1, contentMode: .fit)
                    .background(AppPalette.surface)
                    .clipShape(Circle())
            }
            .fixedSize()
            .disabled(vm.isSending || vm.isSpamLocked)

            Button {
                HapticFeedback.light()
                Task {
                    let currentReply = replyingTo
                    if await vm.sendCurrentLocation(replyTo: currentReply, using: engineManager) {
                        replyingTo = nil
                    }
                }
            } label: {
                Image(systemName: "location.fill")
                    .font(.body)
                    .foregroundColor(AppPalette.success)
                    .frame(width: 36, height: 36)
                    .aspectRatio(1, contentMode: .fit)
                    .background(AppPalette.surface)
                    .clipShape(Circle())
            }
            .fixedSize()
            .disabled(vm.isSending || vm.isSpamLocked)
            .accessibilityLabel("Gửi vị trí hiện tại")

            TextField(
                vm.isSpamLocked ? "Đang tạm khóa chống spam..." : "Nhắn tin E2EE...",
                text: $draftText,
                axis: .vertical
            )
            .lineLimit(1...4)
            .padding(.horizontal, 12)
            .padding(.vertical, 9)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75)
            )
            .disabled(vm.isSending || vm.isSpamLocked)

            Button {
                Task {
                    let currentReply = replyingTo
                    let ok = await vm.sendText(draftText, replyTo: currentReply, using: engineManager)
                    if ok {
                        draftText = ""
                        replyingTo = nil
                        draftStore.setDraft("", for: vm.target.conversationKey)
                    }
                }
            } label: {
                ZStack {
                    Circle()
                        .fill(canSendText ? AppPalette.primary : AppPalette.primary.opacity(0.4))
                        .frame(width: 38, height: 38)
                    if vm.isSending {
                        MeyinLoadingView()
                            .progressViewStyle(CircularProgressViewStyle(tint: .white))
                    } else {
                        Image(systemName: "paperplane.fill")
                            .font(.subheadline.bold())
                            .foregroundColor(.white)
                    }
                }
            }
            .disabled(!canSendText)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(AppPalette.canvas)
    }

    private var canSendText: Bool {
        !vm.isSending && !vm.isSpamLocked && !draftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private func deliveryLabel(_ status: String) -> String {
        switch status.uppercased() {
        case "READ": return "Đã xem"
        case "DELIVERED": return "Đã nhận"
        case "SENDING": return "Đang gửi"
        case "FAILED": return "Lỗi"
        default: return "Đã gửi"
        }
    }

    private func sharedPostCardBubble(_ post: SharedPostCardPayload, isMine: Bool) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Image(systemName: "newspaper.fill")
                    .font(.caption)
                Text("Bài viết từ \(post.authorName)")
                    .font(.caption.weight(.bold))
                    .lineLimit(1)
            }
            .foregroundColor(isMine ? .white : AppPalette.primary)

            if let thumb = post.thumbnailUrl {
                ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                    .frame(width: 210, height: 120)
                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            }

            if !post.content.isEmpty {
                Text(post.content)
                    .font(.caption)
                    .foregroundColor(isMine ? Color.white.opacity(0.92) : AppPalette.textPrimary)
                    .lineLimit(3)
            }
        }
        .padding(8)
        .background(isMine ? Color.black.opacity(0.18) : AppPalette.surfaceElevated)
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
    }

    private func locationCardBubble(_ loc: ChatLocationCardInfo, isMine: Bool) -> some View {
        Button {
            if let url = URL(string: "http://maps.apple.com/?ll=\(loc.lat),\(loc.lng)&q=\(loc.label.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? "Location")") {
                UIApplication.shared.open(url)
            }
        } label: {
            HStack(spacing: 10) {
                Image(systemName: "mappin.and.ellipse")
                    .font(.title3)
                    .foregroundColor(isMine ? .white : AppPalette.danger)
                VStack(alignment: .leading, spacing: 2) {
                    Text(loc.label)
                        .font(.caption.weight(.bold))
                        .foregroundColor(isMine ? .white : AppPalette.textPrimary)
                    Text(String(format: "%.5f, %.5f · Mở bản đồ", loc.lat, loc.lng))
                        .font(.caption2)
                        .foregroundColor(isMine ? Color.white.opacity(0.8) : AppPalette.textSecondary)
                }
            }
            .padding(8)
            .background(isMine ? Color.black.opacity(0.18) : AppPalette.surfaceElevated)
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private func productInquiryBubble(_ prod: ChatProductInquiryInfo, isMine: Bool) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                if let thumb = prod.thumbnailUrl, !thumb.isEmpty {
                    ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                        .frame(width: 44, height: 44)
                        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(prod.title)
                        .font(.caption.weight(.bold))
                        .foregroundColor(isMine ? .white : AppPalette.textPrimary)
                        .lineLimit(1)
                    Text(MarketCategoryOption.formatVndPrice(prod.price))
                        .font(.caption2.weight(.heavy))
                        .foregroundColor(isMine ? Color.white.opacity(0.9) : AppPalette.primary)
                }
            }
            if !prod.note.isEmpty {
                Text(prod.note)
                    .font(.caption)
                    .foregroundColor(isMine ? Color.white.opacity(0.92) : AppPalette.textPrimary)
            }
        }
        .padding(8)
        .background(isMine ? Color.black.opacity(0.18) : AppPalette.surfaceElevated)
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
    }
}

struct ChatLocationCardInfo {
    let lat: Double
    let lng: Double
    let label: String

    static let marker = "[[SOULLINK_LOCATION]]"

    static func encode(lat: Double, lng: Double, label: String) -> String {
        let dict: [String: Any] = [
            "type": "location",
            "lat": lat,
            "lng": lng,
            "label": label,
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: dict, options: []),
              let json = String(data: data, encoding: .utf8) else {
            return "📍 \(label) (\(lat), \(lng))"
        }
        return "\(marker)\(json)"
    }

    static func parse(from raw: String) -> ChatLocationCardInfo? {
        guard let range = raw.range(of: marker) else { return nil }
        let jsonStr = String(raw[range.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
        guard let data = jsonStr.data(using: .utf8),
              let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let lat = (obj["lat"] as? NSNumber)?.doubleValue,
              let lng = (obj["lng"] as? NSNumber)?.doubleValue else {
            return nil
        }
        let label = (obj["label"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        return ChatLocationCardInfo(lat: lat, lng: lng, label: label?.isEmpty == false ? label! : "Vị trí được chia sẻ")
    }
}

struct ChatProductInquiryInfo {
    let itemId: String
    let title: String
    let price: Int64
    let thumbnailUrl: String?
    let note: String

    static func parse(from raw: String, messageType: String) -> ChatProductInquiryInfo? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard (messageType.uppercased() == "PRODUCT_INQUIRY" || trimmed.contains("\"item_id\"")),
              trimmed.hasPrefix("{"),
              let data = trimmed.data(using: .utf8),
              let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let title = obj["title"] as? String else {
            return nil
        }
        let itemId = (obj["item_id"] as? String) ?? ""
        let price = (obj["price"] as? NSNumber)?.int64Value ?? 0
        let thumb = obj["thumbnail_url"] as? String
        let note = (obj["note"] as? String) ?? ""
        return ChatProductInquiryInfo(itemId: itemId, title: title, price: price, thumbnailUrl: thumb, note: note)
    }
}

private struct ChatStoryReplyPreviewSheet: View {
    @Environment(\.dismiss) private var dismiss
    let story: ChatStoryReplyQuote

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if story.isVideo && !story.mediaUrl.isEmpty {
                FeedVideoPlayerView(
                    videoPath: story.mediaUrl,
                    thumbnailUrl: story.thumbnailUrl,
                    thumbnailMediaId: nil,
                    height: 460
                )
                .padding(.horizontal, 12)
            } else if !story.mediaUrl.isEmpty {
                ProtectedAsyncImage(urlOrPath: story.mediaUrl, contentMode: .fit)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if let thumb = story.thumbnailUrl, !thumb.isEmpty {
                ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fit)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }

            VStack {
                HStack {
                    Spacer()
                    Button {
                        dismiss()
                    } label: {
                        Image(systemName: "xmark")
                            .font(.headline.bold())
                            .foregroundColor(.white)
                            .frame(width: 38, height: 38)
                            .background(Color.black.opacity(0.65))
                            .clipShape(Circle())
                    }
                    .padding(18)
                }
                Spacer()
                if !story.caption.isEmpty {
                    Text(story.caption)
                        .font(.subheadline.weight(.medium))
                        .foregroundColor(.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .background(Color.black.opacity(0.72))
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .padding(.bottom, 26)
                        .padding(.horizontal, 16)
                }
            }
        }
    }
}

private struct ChatFileShareSheet: UIViewControllerRepresentable {
    let items: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
