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

// MARK: - ChatThreadViewModel

@MainActor
final class ChatThreadViewModel: ObservableObject {
    @Published var messages: [ChatMessageItem] = [] // chronological oldest -> newest
    @Published var reactionsByMessageId: [String: String] = [:]
    @Published var isLoading: Bool = false
    @Published var isSending: Bool = false
    @Published var typingLabel: String?
    @Published var isPeerOnline: Bool
    @Published var errorMessage: String?

    let target: ChatConversationTarget

    private var cancellables: Set<AnyCancellable> = []
    private var typingClearTask: Task<Void, Never>?
    private var outgoingTypingStopTask: Task<Void, Never>?
    private var isSendingTypingNow: Bool = false

    static let quickReactionEmojis = ["❤️", "😆", "😮", "😢", "😡", "👍"]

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

        if let reactionUpdates = try? await engine.fetchConversationReactions(
            conversationType: target.kind.rawValue,
            targetId: target.targetId
        ) {
            var nextMap = reactionsByMessageId
            for item in reactionUpdates {
                if let latest = item.reactions.last?.emoji, !latest.isEmpty {
                    nextMap[item.messageId] = latest
                }
            }
            reactionsByMessageId = nextMap
        }

        isLoading = false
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
        guard let engine = engineManager.engine, !isSending else { return false }
        let trimmed = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }

        isSending = true
        errorMessage = nil
        sendTypingIndicator(false, using: engineManager)
        defer { isSending = false }

        let replyPreviewText = replyTo.map { sanitizePreview($0.content) }

        do {
            switch target.kind {
            case .direct:
                _ = try await engine.sendDirectMessage(
                    peerId: target.targetId,
                    messageType: "TEXT",
                    content: trimmed,
                    imageUrls: [],
                    videoUrl: nil,
                    videoThumbnailMediaId: nil,
                    replyToId: replyTo?.id,
                    replyPreview: replyPreviewText
                )
            case .group:
                _ = try await engine.sendGroupChatMessage(
                    groupId: target.targetId,
                    content: trimmed,
                    imageUrls: [],
                    videoUrl: nil,
                    videoThumbnailUrl: nil,
                    replyToId: replyTo?.id,
                    replyPreview: replyPreviewText
                )
            }
            refreshFromLocalThreadState(using: engine)
            HapticFeedback.light()
            return true
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
            return false
        }
    }

    func sendPhoto(
        imageData: Data,
        caption: String,
        replyTo: ChatMessageItem?,
        using engineManager: EngineManager
    ) async {
        guard let engine = engineManager.engine, !isSending else { return }
        isSending = true
        errorMessage = nil
        defer { isSending = false }

        do {
            let compressed = LocalMediaProcessor.compressImageForUpload(data: imageData) ?? imageData
            let uploadedUrl = try await engine.uploadPostImageBytes(imageBytes: compressed)
            let replyPreviewText = replyTo.map { sanitizePreview($0.content) }

            switch target.kind {
            case .direct:
                _ = try await engine.sendDirectMessage(
                    peerId: target.targetId,
                    messageType: "IMAGE_GROUP",
                    content: caption.trimmingCharacters(in: .whitespacesAndNewlines),
                    imageUrls: [uploadedUrl],
                    videoUrl: nil,
                    videoThumbnailMediaId: nil,
                    replyToId: replyTo?.id,
                    replyPreview: replyPreviewText
                )
            case .group:
                _ = try await engine.sendGroupChatMessage(
                    groupId: target.targetId,
                    content: caption.trimmingCharacters(in: .whitespacesAndNewlines),
                    imageUrls: [uploadedUrl],
                    videoUrl: nil,
                    videoThumbnailUrl: nil,
                    replyToId: replyTo?.id,
                    replyPreview: replyPreviewText
                )
            }
            refreshFromLocalThreadState(using: engine)
            HapticFeedback.success()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    func sendFile(
        fileUrl: URL,
        replyTo: ChatMessageItem?,
        using engineManager: EngineManager
    ) async {
        guard let engine = engineManager.engine, !isSending else { return }
        isSending = true
        errorMessage = nil
        defer { isSending = false }

        let didStartScope = fileUrl.startAccessingSecurityScopedResource()
        defer {
            if didStartScope {
                fileUrl.stopAccessingSecurityScopedResource()
            }
        }

        do {
            let attrs = try FileManager.default.attributesOfItem(atPath: fileUrl.path)
            let sizeBytes = (attrs[.size] as? NSNumber)?.int64Value ?? 0
            guard sizeBytes > 0 && sizeBytes <= 50 * 1024 * 1024 else {
                throw SoulLinkError.InvalidInput(reason: "Tệp đính kèm phải lớn hơn 0 byte và tối đa 50 MB.")
            }
            let bytes = try Data(contentsOf: fileUrl)
            let fileName = fileUrl.lastPathComponent.isEmpty ? "attachment.bin" : fileUrl.lastPathComponent
            let mimeType = UTType(filenameExtension: fileUrl.pathExtension)?.preferredMIMEType ?? "application/octet-stream"

            let uploaded = try await engine.uploadChatFileBytes(
                fileName: fileName,
                mimeType: mimeType,
                fileBytes: bytes
            )
            let encodedContent = ChatFileAttachmentInfo.encode(uploaded)
            let replyPreviewText = replyTo.map { sanitizePreview($0.content) }

            switch target.kind {
            case .direct:
                _ = try await engine.sendDirectMessage(
                    peerId: target.targetId,
                    messageType: "TEXT",
                    content: encodedContent,
                    imageUrls: [],
                    videoUrl: nil,
                    videoThumbnailMediaId: nil,
                    replyToId: replyTo?.id,
                    replyPreview: replyPreviewText
                )
            case .group:
                _ = try await engine.sendGroupChatMessage(
                    groupId: target.targetId,
                    content: encodedContent,
                    imageUrls: [],
                    videoUrl: nil,
                    videoThumbnailUrl: nil,
                    replyToId: replyTo?.id,
                    replyPreview: replyPreviewText
                )
            }
            refreshFromLocalThreadState(using: engine)
            HapticFeedback.success()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }

    func toggleMessageHeart(
        messageId: String,
        emoji: String? = "❤️",
        using engineManager: EngineManager
    ) async {
        guard let engine = engineManager.engine else { return }
        HapticFeedback.light()

        let currentEmoji = reactionsByMessageId[messageId]
        let nextEmoji: String? = (currentEmoji == emoji) ? nil : emoji
        reactionsByMessageId[messageId] = nextEmoji

        _ = try? engine.toggleMessageLikeLocally(messageId: messageId)
        refreshFromLocalThreadState(using: engine)

        if let serverReactions = try? await engine.sendMessageReaction(messageId: messageId, emoji: nextEmoji) {
            reactionsByMessageId[messageId] = serverReactions.last?.emoji ?? nextEmoji
        }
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
        return String(raw.trimmingCharacters(in: .whitespacesAndNewlines).prefix(80))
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
        // Rust Core returns newest-first; SwiftUI ScrollView renders chronologically oldest -> newest
        self.messages = newestFirst.reversed()
    }

    private func bindEvents(from engineManager: EngineManager) {
        guard cancellables.isEmpty else { return }
        engineManager.eventBridge.eventsPublisher
            .sink { [weak self] event in
                guard let self else { return }
                switch event {
                case .chatThreadUpdated(let thread):
                    if thread.conversationType.caseInsensitiveCompare(self.target.kind.rawValue) == .orderedSame,
                       thread.targetId.caseInsensitiveCompare(self.target.targetId) == .orderedSame {
                        self.applyRustThreadMessages(thread.messages)
                    }

                case .directMessageReceived(let peerId, _, _, _):
                    if self.target.kind == .direct,
                       peerId.caseInsensitiveCompare(self.target.targetId) == .orderedSame,
                       let engine = engineManager.engine {
                        self.refreshFromLocalThreadState(using: engine)
                        Task { _ = try? await engine.markDirectMessagesRead(peerId: self.target.targetId) }
                    }

                case .groupMessageReceived(let groupId, _, _):
                    if self.target.kind == .group,
                       groupId.caseInsensitiveCompare(self.target.targetId) == .orderedSame,
                       let engine = engineManager.engine {
                        self.refreshFromLocalThreadState(using: engine)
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
    @State private var pickedPhotoItem: PhotosPickerItem?
    @State private var showFileImporter: Bool = false
    @State private var didPerformInitialScroll: Bool = false
    @State private var reactionPickerMessageId: String?

    init(target: ChatConversationTarget, initialScrollMessageId: String? = nil) {
        self.initialScrollMessageId = initialScrollMessageId
        _vm = StateObject(wrappedValue: ChatThreadViewModel(target: target))
    }

    var body: some View {
        VStack(spacing: 0) {
            if engineManager.isNetworkOffline || !engineManager.isWsConnected {
                connectionBanner
            }

            if let errorMsg = vm.errorMessage, !errorMsg.isEmpty {
                HStack(spacing: 8) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .foregroundColor(AppPalette.danger)
                    Text(errorMsg)
                        .font(.caption)
                        .foregroundColor(AppPalette.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(AppPalette.dangerSoft)
            }

            messagesScrollArea

            if let typingLabel = vm.typingLabel {
                HStack(spacing: 6) {
                    ProgressView()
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
            }
        }
        .onAppear {
            draftText = draftStore.draft(for: vm.target.conversationKey)
        }
        .onDisappear {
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
        .onChange(of: pickedPhotoItem) { newItem in
            guard let newItem else { return }
            Task {
                if let data = try? await newItem.loadTransferable(type: Data.self) {
                    await vm.sendPhoto(
                        imageData: data,
                        caption: draftText,
                        replyTo: replyingTo,
                        using: engineManager
                    )
                    draftText = ""
                    replyingTo = nil
                }
                pickedPhotoItem = nil
            }
        }
        .fileImporter(
            isPresented: $showFileImporter,
            allowedContentTypes: [.item],
            allowsMultipleSelection: false
        ) { result in
            if case .success(let urls) = result, let firstUrl = urls.first {
                Task {
                    await vm.sendFile(fileUrl: firstUrl, replyTo: replyingTo, using: engineManager)
                    replyingTo = nil
                }
            }
        }
    }

    private var connectionBanner: some View {
        HStack(spacing: 8) {
            Image(systemName: engineManager.isNetworkOffline ? "wifi.slash" : "arrow.triangle.2.circlepath")
                .font(.caption)
                .foregroundColor(AppPalette.warning)
            Text(engineManager.isNetworkOffline
                 ? "Mất kết nối mạng. Tin nhắn sẽ tự đồng bộ khi có mạng lại."
                 : "Đang kết nối lại WebSocket realtime...")
                .font(.caption2.weight(.medium))
                .foregroundColor(AppPalette.warning)
            Spacer()
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 6)
        .background(AppPalette.warningSoft)
    }

    private var messagesScrollArea: some View {
        ScrollViewReader { proxy in
            Group {
                if vm.isLoading && vm.messages.isEmpty {
                    VStack(spacing: 10) {
                        ProgressView()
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
                                messageBubbleRow(msg)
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

    private func messageBubbleRow(_ msg: ChatMessageItem) -> some View {
        let activeEmoji = vm.reactionsByMessageId[msg.id] ?? (msg.isLiked ? "❤️" : nil)
        let filePayload = msg.isRecalled ? nil : ChatFileAttachmentInfo.parse(from: msg.content)

        return VStack(alignment: msg.isMine ? .trailing : .leading, spacing: 4) {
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
                                .background(activeEmoji == emoji ? AppPalette.primarySoft : AppPalette.surface)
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
                        if let replyPreview = msg.replyPreview, !replyPreview.isEmpty, !msg.isRecalled {
                            HStack(spacing: 6) {
                                Rectangle()
                                    .fill(msg.isMine ? Color.white.opacity(0.85) : AppPalette.primary)
                                    .frame(width: 3)
                                Text(vm.sanitizePreview(replyPreview))
                                    .font(.caption2)
                                    .foregroundColor(msg.isMine ? Color.white.opacity(0.9) : AppPalette.textSecondary)
                                    .lineLimit(2)
                            }
                            .padding(.horizontal, 8)
                            .padding(.vertical, 5)
                            .background(msg.isMine ? Color.black.opacity(0.18) : AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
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
                                    height: 180
                                )
                                .frame(width: 220)
                            }

                            if !msg.imageMediaIds.isEmpty {
                                ForEach(msg.imageMediaIds, id: \.self) { imgPath in
                                    ProtectedAsyncImage(urlOrPath: imgPath, contentMode: .fill)
                                        .frame(width: 210, height: 180)
                                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                }
                            }

                            if let filePayload {
                                HStack(spacing: 10) {
                                    Image(systemName: "doc.fill")
                                        .font(.title3)
                                        .foregroundColor(msg.isMine ? .white : AppPalette.primary)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(filePayload.fileName)
                                            .font(.caption.weight(.semibold))
                                            .foregroundColor(msg.isMine ? .white : AppPalette.textPrimary)
                                            .lineLimit(2)
                                        Text(filePayload.formattedSize)
                                            .font(.caption2)
                                            .foregroundColor(msg.isMine ? Color.white.opacity(0.8) : AppPalette.textSecondary)
                                    }
                                }
                                .padding(8)
                                .background(msg.isMine ? Color.black.opacity(0.18) : AppPalette.surfaceElevated)
                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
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
                            .stroke(msg.isMine ? Color.clear : AppPalette.border.opacity(0.45), lineWidth: 0.75)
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
                                Label(activeEmoji != nil ? "Bỏ tim" : "Thả tim ❤️", systemImage: "heart")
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

                    if let activeEmoji, !msg.isRecalled {
                        Text(activeEmoji)
                            .font(.caption)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2)
                            .background(AppPalette.canvas)
                            .clipShape(Capsule())
                            .overlay(Capsule().stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75))
                            .offset(y: -4)
                    }
                }

                if !msg.isMine {
                    Spacer(minLength: 48)
                }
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
            PhotosPicker(selection: $pickedPhotoItem, matching: .images, photoLibrary: .shared()) {
                Image(systemName: "photo.fill")
                    .font(.body)
                    .foregroundColor(AppPalette.primary)
                    .frame(width: 36, height: 36)
                    .background(AppPalette.surface)
                    .clipShape(Circle())
            }
            .disabled(vm.isSending)

            Button {
                HapticFeedback.light()
                showFileImporter = true
            } label: {
                Image(systemName: "paperclip")
                    .font(.body)
                    .foregroundColor(AppPalette.secondary)
                    .frame(width: 36, height: 36)
                    .background(AppPalette.surface)
                    .clipShape(Circle())
            }
            .disabled(vm.isSending)

            TextField("Nhắn tin E2EE...", text: $draftText, axis: .vertical)
                .lineLimit(1...4)
                .padding(.horizontal, 12)
                .padding(.vertical, 9)
                .background(AppPalette.surface)
                .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .stroke(AppPalette.border.opacity(0.5), lineWidth: 0.75)
                )
                .disabled(vm.isSending)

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
                        ProgressView()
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
        !vm.isSending && !draftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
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
}
