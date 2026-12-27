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

    private static let draftsDefaultsKeyPrefix = "com.doffzuck.ios.chat_drafts_v1"

    @Published private(set) var drafts: [String: String] = [:]
    private var scrollMessageIds: [String: String] = [:]
    private var loadedUserId: String?
    private var persistDraftsTask: Task<Void, Never>?

    private init() {}

    private var activeUserId: String {
        (EngineManager.shared.currentProfile?.id ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    private func storageKey(for userId: String) -> String {
        "\(Self.draftsDefaultsKeyPrefix).\(userId)"
    }

    private func ensureLoadedForCurrentUser() -> String? {
        let uid = activeUserId
        guard !uid.isEmpty else {
            if loadedUserId != nil {
                clearInMemoryCache()
            }
            return nil
        }
        if loadedUserId != uid {
            loadedUserId = uid
            scrollMessageIds.removeAll()
            if let saved = UserDefaults.standard.dictionary(forKey: storageKey(for: uid)) as? [String: String] {
                drafts = saved
            } else {
                drafts = [:]
            }
        }
        return uid
    }

    func clearInMemoryCache() {
        persistDraftsTask?.cancel()
        persistDraftsTask = nil
        loadedUserId = nil
        drafts.removeAll()
        scrollMessageIds.removeAll()
    }

    func draft(for conversationKey: String) -> String {
        guard ensureLoadedForCurrentUser() != nil else { return "" }
        return drafts[conversationKey] ?? ""
    }

    func setDraft(_ text: String, for conversationKey: String) {
        guard let uid = ensureLoadedForCurrentUser() else { return }
        if text.isEmpty {
            drafts.removeValue(forKey: conversationKey)
        } else {
            drafts[conversationKey] = text
        }
        schedulePersistDrafts(for: uid)
    }

    private func schedulePersistDrafts(for userId: String) {
        persistDraftsTask?.cancel()
        let key = storageKey(for: userId)
        persistDraftsTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 350_000_000)
            guard !Task.isCancelled, let self, self.loadedUserId == userId else { return }
            UserDefaults.standard.set(self.drafts, forKey: key)
        }
    }

    func savedScrollMessageId(for conversationKey: String) -> String? {
        guard ensureLoadedForCurrentUser() != nil else { return nil }
        return scrollMessageIds[conversationKey]
    }

    func saveScrollMessageId(_ messageId: String, for conversationKey: String) {
        guard ensureLoadedForCurrentUser() != nil, !messageId.isEmpty else { return }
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
        let safeName = (name?.isEmpty == false ? name : nil) ?? "Tệp đính kèm"
        let safeMime = (mime?.isEmpty == false ? mime : nil) ?? "application/octet-stream"
        return ChatFileAttachmentInfo(
            fileUrl: fileUrl,
            fileName: safeName,
            fileSize: max(0, size),
            mimeType: safeMime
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
                let compressed = await Task.detached(priority: .userInitiated) {
                    LocalMediaProcessor.compressImageForUpload(data: rawData)
                }.value ?? rawData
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
            guard loc.latitude.isFinite && loc.longitude.isFinite else {
                throw SoulLinkError.InvalidInput(reason: "Tọa độ vị trí không hợp lệ.")
            }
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
        let nowIso = EngineManager.currentIso8601String()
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
        mergeGroupEntryRecord(entry, myUserId: nil, isMineFallback: true)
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
        // Preserve any local SENDING/FAILED optimistic bubbles so pending or failed sends remain visible
        let pendingLocal = self.messages.filter {
            $0.id.hasPrefix("local-pending-") && ($0.deliveryStatus == "SENDING" || $0.deliveryStatus == "FAILED")
        }
        // Rust Core returns newest-first; SwiftUI ScrollView renders chronologically oldest -> newest
        self.messages = Array(newestFirst.reversed()) + pendingLocal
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
    @Environment(\.dismiss) private var dismiss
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
    @State private var showLeaveGroupDialog: Bool = false
    @State private var showDeleteGroupDialog: Bool = false
    @State private var isGroupActionRunning: Bool = false
    @State private var showReportSheet: Bool = false
    @State private var showPeerProfile: Bool = false

    init(target: ChatConversationTarget, initialScrollMessageId: String? = nil) {
        self.initialScrollMessageId = initialScrollMessageId
        _vm = StateObject(wrappedValue: ChatThreadViewModel(target: target))
    }

    var body: some View {
        let base = chatStyledContent
        let withLifecycle = attachChatLifecycle(to: base)
        let withPickers = attachChatPickers(to: withLifecycle)
        let withMediaModals = attachChatMediaModals(to: withPickers)
        return attachChatDialogsAndSheets(to: withMediaModals)
    }

    @MainActor
    private var chatStyledContent: some View {
        chatMainVStack
            .background(AppPalette.background.ignoresSafeArea())
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { chatToolbarContent }
    }

    @MainActor
    private var chatMainVStack: some View {
        VStack(spacing: 0) {
            if engineManager.isNetworkOffline || !engineManager.isWsConnected {
                connectionBanner
            }
            if let until = vm.spamBlockedUntil {
                spamCooldownBanner(until: until)
            }
            if let errorMsg = vm.errorMessage, !errorMsg.isEmpty {
                chatErrorBanner(errorMsg)
            }
            messagesScrollArea
            if let typingLabel = vm.typingLabel {
                chatTypingBanner(typingLabel)
            }
            Divider()
            replyPreviewBanner
            composerBar
        }
    }

    @MainActor
    private func chatErrorBanner(_ errorMsg: String) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundColor(AppPalette.danger)
            Text(verbatim: errorMsg)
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

    private func chatTypingBanner(_ typingLabel: String) -> some View {
        HStack(spacing: 6) {
            MeyinLoadingView()
                .scaleEffect(0.7)
            Text(verbatim: typingLabel)
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
            Spacer()
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 6)
        .background(AppPalette.background)
    }

    @ToolbarContentBuilder
    private var chatToolbarContent: some ToolbarContent {
        ToolbarItem(placement: .principal) {
            chatHeaderPrincipal
        }
        ToolbarItemGroup(placement: .navigationBarTrailing) {
            if vm.target.kind == .direct {
                chatDirectCallButtons
            }
            chatHeaderMenu
        }
    }

    private var chatHeaderPrincipal: some View {
        HStack(spacing: 8) {
            AvatarCircleView(avatarUrl: vm.target.avatarUrl, displayName: vm.target.title, size: 30)
            VStack(alignment: .leading, spacing: 1) {
                HStack(spacing: 4) {
                    Text(verbatim: vm.target.title)
                        .font(.subheadline.weight(.bold))
                        .foregroundColor(AppPalette.textPrimary)
                        .lineLimit(1)
                    if vm.target.isVerified {
                        VerifiedRealUserStarBadge(compact: true)
                    }
                }
                chatHeaderSubtitle
            }
        }
    }

    @ViewBuilder
    private var chatHeaderSubtitle: some View {
        HStack(spacing: 4) {
            if vm.target.kind == .direct {
                Circle()
                    .fill(vm.isPeerOnline ? AppPalette.success : AppPalette.textSecondary.opacity(0.5))
                    .frame(width: 6, height: 6)
                Text(vm.isPeerOnline ? "Đang hoạt động · E2EE" : "Ngoại tuyến · E2EE")
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
            } else {
                Text(verbatim: vm.target.subtitle)
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
            }
        }
    }

    @ViewBuilder
    private var chatDirectCallButtons: some View {
        Button {
            startChatCall(isVideo: false)
        } label: {
            Image(systemName: "phone.fill")
                .font(.subheadline)
                .foregroundColor(AppPalette.primary)
        }
        .accessibilityLabel("Gọi thoại")

        Button {
            startChatCall(isVideo: true)
        } label: {
            Image(systemName: "video.fill")
                .font(.subheadline)
                .foregroundColor(AppPalette.primary)
        }
        .accessibilityLabel("Gọi video")
    }

    private var chatHeaderMenu: some View {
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
            if vm.target.kind == .group {
                Button {
                    showLeaveGroupDialog = true
                } label: {
                    Label("Rời nhóm", systemImage: "rectangle.portrait.and.arrow.right")
                }
                Button(role: .destructive) {
                    showDeleteGroupDialog = true
                } label: {
                    Label("Xóa nhóm", systemImage: "trash.fill")
                }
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

    @MainActor
    private func startChatCall(isVideo: Bool) {
        HapticFeedback.light()
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        CallSessionManager.shared.startOutgoingCall(
            peerId: vm.target.targetId,
            peerName: vm.target.title,
            peerAvatar: vm.target.avatarUrl,
            isVideo: isVideo
        )
    }

    @MainActor
    private func attachChatLifecycle<Content: View>(to content: Content) -> some View {
        content
            .onAppear { handleChatAppear() }
            .onDisappear { handleChatDisappear() }
            .task { await vm.start(using: engineManager) }
            .onChange(of: draftText) { newText in handleDraftTextChanged(newText) }
    }

    @MainActor
    private func attachChatPickers<Content: View>(to content: Content) -> some View {
        content
            .onChange(of: pickedPhotoItems) { newItems in
                handlePickedPhotoItems(newItems)
            }
            .fileImporter(
                isPresented: $showFileImporter,
                allowedContentTypes: [.item],
                allowsMultipleSelection: true
            ) { result in
                handleFileImportResult(result)
            }
    }

    @MainActor
    private func attachChatMediaModals<Content: View>(to content: Content) -> some View {
        content
            .fullScreenCover(isPresented: previewImagePresentedBinding) {
                previewImageCoverContent
            }
            .fullScreenCover(item: $viewingReplyStory) { story in
                ChatStoryReplyPreviewSheet(story: story)
                    .environmentObject(engineManager)
            }
            .sheet(isPresented: sharedFilePresentedBinding) {
                sharedFileSheetContent
            }
    }

    @MainActor
    private func attachChatDialogsAndSheets<Content: View>(to content: Content) -> some View {
        content
            .confirmationDialog(
                "Xóa lịch sử cuộc trò chuyện?",
                isPresented: $showClearConversationDialog,
                titleVisibility: .visible
            ) {
                clearConversationDialogActions
            } message: {
                Text("Tin nhắn sẽ bị xóa khỏi đoạn chat này.")
            }
            .alert("Rời nhóm?", isPresented: $showLeaveGroupDialog) {
                Button("Rời nhóm", role: .destructive) {
                    Task { await performLeaveGroup() }
                }
                Button("Hủy", role: .cancel) {}
            } message: {
                Text(verbatim: "Bạn có chắc muốn rời nhóm \(vm.target.title)?")
            }
            .alert("Xóa vĩnh viễn nhóm?", isPresented: $showDeleteGroupDialog) {
                Button("Xóa nhóm", role: .destructive) {
                    Task { await performDeleteGroup() }
                }
                Button("Hủy", role: .cancel) {}
            } message: {
                Text(verbatim: "Nhóm \(vm.target.title) sẽ bị xóa cho tất cả thành viên.")
            }
            .sheet(isPresented: $showReportSheet) {
                chatReportSheetContent
            }
            .sheet(isPresented: $showPeerProfile) {
                chatPeerProfileSheetContent
            }
    }

    @MainActor
    private func handleChatAppear() {
        if vm.target.kind == .direct {
            PushNotificationManager.shared.activeDirectPeerId = vm.target.targetId
        }
        draftText = draftStore.draft(for: vm.target.conversationKey)
    }

    @MainActor
    private func handleChatDisappear() {
        if vm.target.kind == .direct,
           PushNotificationManager.shared.activeDirectPeerId?.caseInsensitiveCompare(vm.target.targetId) == .orderedSame {
            PushNotificationManager.shared.activeDirectPeerId = nil
        }
        highlightClearTask?.cancel()
        draftStore.setDraft(draftText, for: vm.target.conversationKey)
        vm.stop(using: engineManager)
    }

    @MainActor
    private func handleDraftTextChanged(_ newText: String) {
        draftStore.setDraft(newText, for: vm.target.conversationKey)
        vm.notifyDraftChanged(newText, using: engineManager)
    }

    @MainActor
    private func handlePickedPhotoItems(_ newItems: [PhotosPickerItem]) {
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

    @MainActor
    private func handleFileImportResult(_ result: Result<[URL], Error>) {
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

    private var previewImagePresentedBinding: Binding<Bool> {
        Binding(
            get: { previewImagePath != nil },
            set: { isPresented in
                if !isPresented { previewImagePath = nil }
            }
        )
    }

    private var sharedFilePresentedBinding: Binding<Bool> {
        Binding(
            get: { sharedFileUrl != nil },
            set: { isPresented in
                if !isPresented {
                    if let url = sharedFileUrl {
                        try? FileManager.default.removeItem(at: url)
                    }
                    sharedFileUrl = nil
                }
            }
        )
    }

    @ViewBuilder
    private var previewImageCoverContent: some View {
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

    @ViewBuilder
    private var sharedFileSheetContent: some View {
        if let url = sharedFileUrl {
            ChatFileShareSheet(items: [url])
        }
    }

    @ViewBuilder
    private var clearConversationDialogActions: some View {
        Button("Chỉ xóa ở phía tôi", role: .destructive) {
            Task { _ = await vm.clearConversation(scope: "ME", using: engineManager) }
        }
        if vm.target.kind == .direct {
            Button("Xóa với cả hai người", role: .destructive) {
                Task { _ = await vm.clearConversation(scope: "EVERYONE", using: engineManager) }
            }
        }
        Button("Hủy", role: .cancel) {}
    }

    @MainActor
    private var chatReportSheetContent: some View {
        ReportSheetView(
            reportedUserId: vm.target.targetId,
            reportedDisplayName: vm.target.title,
            targetType: "private_chat"
        )
        .environmentObject(engineManager)
    }

    @MainActor
    private var chatPeerProfileSheetContent: some View {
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

    private func performLeaveGroup() async {
        guard vm.target.kind == .group, !isGroupActionRunning else { return }
        isGroupActionRunning = true
        defer { isGroupActionRunning = false }
        do {
            _ = try await engineManager.sendSignedJsonRequest(
                method: "POST",
                path: "/api/v1/groups/\(vm.target.targetId)/leave",
                jsonObject: nil
            )
            HapticFeedback.success()
            dismiss()
        } catch {
            vm.errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    private func performDeleteGroup() async {
        guard vm.target.kind == .group, !isGroupActionRunning else { return }
        isGroupActionRunning = true
        defer { isGroupActionRunning = false }
        do {
            _ = try await engineManager.sendSignedJsonRequest(
                method: "DELETE",
                path: "/api/v1/groups/\(vm.target.targetId)",
                jsonObject: nil
            )
            HapticFeedback.success()
            dismiss()
        } catch {
            vm.errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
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
        ChatThreadMessagesArea(
            draftStore: draftStore,
            vm: vm,
            initialScrollMessageId: initialScrollMessageId,
            didPerformInitialScroll: $didPerformInitialScroll,
            reactionPickerMessageId: $reactionPickerMessageId,
            highlightedMessageId: $highlightedMessageId,
            highlightClearTask: $highlightClearTask,
            previewImagePath: $previewImagePath,
            viewingReplyStory: $viewingReplyStory,
            sharedFileUrl: $sharedFileUrl,
            downloadingMessageId: $downloadingMessageId,
            replyingTo: $replyingTo
        )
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
        ChatThreadComposerBar(
            draftStore: draftStore,
            vm: vm,
            pickedPhotoItems: $pickedPhotoItems,
            showFileImporter: $showFileImporter,
            draftText: $draftText,
            replyingTo: $replyingTo
        )
    }
}

struct ChatLocationCardInfo {
    let lat: Double
    let lng: Double
    let label: String

    static let marker = "[[SOULLINK_LOCATION]]"

    static func encode(lat: Double, lng: Double, label: String) -> String {
        guard lat.isFinite && lng.isFinite else {
            return "📍 \(label)"
        }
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
              let lng = (obj["lng"] as? NSNumber)?.doubleValue,
              lat.isFinite && lng.isFinite else {
            return nil
        }
        let label = (obj["label"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let safeLabel = (label?.isEmpty == false ? label : nil) ?? "Vị trí được chia sẻ"
        return ChatLocationCardInfo(lat: lat, lng: lng, label: safeLabel)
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
