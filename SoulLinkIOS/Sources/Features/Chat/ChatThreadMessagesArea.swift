import SwiftUI
import UIKit

struct ChatThreadMessagesArea: View {
    @EnvironmentObject private var engineManager: EngineManager
    @ObservedObject var draftStore: ChatDraftAndScrollStore
    @ObservedObject var vm: ChatThreadViewModel

    let initialScrollMessageId: String?

    @Binding var didPerformInitialScroll: Bool
    @Binding var reactionPickerMessageId: String?
    @Binding var highlightedMessageId: String?
    @Binding var highlightClearTask: Task<Void, Never>?
    @Binding var previewImagePath: String?
    @Binding var viewingReplyStory: ChatStoryReplyQuote?
    @Binding var sharedFileUrl: URL?
    @Binding var downloadingMessageId: String?
    @Binding var replyingTo: ChatMessageItem?

    var body: some View {
        ScrollViewReader { proxy in
            Group {
                if vm.isLoading && vm.messages.isEmpty {
                    loadingView
                } else if vm.messages.isEmpty {
                    emptyView
                } else {
                    messagesList(proxy: proxy)
                }
            }
            .onChange(of: vm.messages.count) { _ in
                scrollAppropriately(proxy: proxy)
            }
            .onChange(of: engineManager.e2eeRestoreRevision) { _ in
                Task {
                    await vm.start(using: engineManager)
                }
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

    private var loadingView: some View {
        VStack(spacing: 10) {
            MeyinLoadingView()
            Text("Đang giải mã E2EE & tải hội thoại...")
                .font(.footnote)
                .foregroundColor(AppPalette.textSecondary)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var emptyView: some View {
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
    }

    private func messagesList(proxy: ScrollViewProxy) -> some View {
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

    @ViewBuilder
    private func messageBubbleRow(_ msg: ChatMessageItem, scrollProxy: ScrollViewProxy) -> some View {
        if msg.messageType.uppercased() == "CALL_LOG" {
            callLogRow(msg)
        } else {
            regularMessageRow(msg, scrollProxy: scrollProxy)
        }
    }

    private func callLogRow(_ msg: ChatMessageItem) -> some View {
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
    }

    private func regularMessageRow(_ msg: ChatMessageItem, scrollProxy: ScrollViewProxy) -> some View {
        let myUserId = engineManager.currentProfile?.id ?? ""
        let myReaction = vm.myReactionEmoji(for: msg, myUserId: myUserId)
        let groupedRx = vm.groupedReactions(for: msg)
        let isHighlighted = highlightedMessageId == msg.id

        return VStack(alignment: msg.isMine ? .trailing : .leading, spacing: 4) {
            if reactionPickerMessageId == msg.id {
                reactionPickerBar(msg: msg, myReaction: myReaction)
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

                    messageBubbleCard(msg, isHighlighted: isHighlighted, myReaction: myReaction, scrollProxy: scrollProxy)

                    if !groupedRx.isEmpty && !msg.isRecalled {
                        reactionSummaryBadge(msg: msg, groupedRx: groupedRx, myReaction: myReaction)
                    }
                }

                if !msg.isMine {
                    Spacer(minLength: 48)
                }
            }
        }
    }

    private func reactionPickerBar(msg: ChatMessageItem, myReaction: String?) -> some View {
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

    private func messageBubbleCard(
        _ msg: ChatMessageItem,
        isHighlighted: Bool,
        myReaction: String?,
        scrollProxy: ScrollViewProxy
    ) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            messageQuoteSection(msg, scrollProxy: scrollProxy)
            messageBodyContent(msg)
            messageMetaRow(msg)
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
            messageContextMenu(msg, myReaction: myReaction)
        }
    }

    @ViewBuilder
    private func messageQuoteSection(_ msg: ChatMessageItem, scrollProxy: ScrollViewProxy) -> some View {
        let storyQuote = msg.isRecalled ? nil : ChatStoryReplyQuote.parse(from: msg.replyToStoryJson)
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
    }

    @ViewBuilder
    private func messageBodyContent(_ msg: ChatMessageItem) -> some View {
        let filePayload = msg.isRecalled ? nil : ChatFileAttachmentInfo.parse(from: msg.content)

        if msg.isRecalled {
            Text("Tin nhắn đã bị thu hồi")
                .font(.subheadline.italic())
                .foregroundColor(msg.isMine ? Color.white.opacity(0.8) : AppPalette.textSecondary)
        } else if let decryptErr = msg.decryptError, !decryptErr.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 6) {
                    Image(systemName: "lock.slash.fill")
                        .font(.caption)
                    Text("Tin nhắn được mã hóa bằng khóa thiết bị cũ, không thể giải mã trên thiết bị này.")
                        .font(.caption)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .foregroundColor(msg.isMine ? Color.white.opacity(0.9) : AppPalette.textSecondary)

                Button {
                    HapticFeedback.light()
                    engineManager.showRestorePinKeyBackupSheet = true
                } label: {
                    Text("Khôi phục tin nhắn cũ")
                        .font(.caption2.weight(.semibold))
                        .foregroundColor(msg.isMine ? .white : AppPalette.primary)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(
                            (msg.isMine ? Color.white.opacity(0.2) : AppPalette.primarySoft)
                        )
                        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                }
                .buttonStyle(.plain)
            }
        } else {
            messageMediaSection(msg)

            if let filePayload {
                fileAttachmentButton(msg: msg, filePayload: filePayload)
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
    }

    @ViewBuilder
    private func messageMediaSection(_ msg: ChatMessageItem) -> some View {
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
    }

    private func fileAttachmentButton(msg: ChatMessageItem, filePayload: ChatFileAttachmentInfo) -> some View {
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
                    MeyinLoadingView(tint: msg.isMine ? .white : AppPalette.primary)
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
    }

    private func messageMetaRow(_ msg: ChatMessageItem) -> some View {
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

    @ViewBuilder
    private func messageContextMenu(_ msg: ChatMessageItem, myReaction: String?) -> some View {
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

    private func reactionSummaryBadge(
        msg: ChatMessageItem,
        groupedRx: [(emoji: String, count: Int)],
        myReaction: String?
    ) -> some View {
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
            guard loc.lat.isFinite && loc.lng.isFinite else { return }
            var components = URLComponents(string: "https://maps.apple.com/")
            components?.queryItems = [
                URLQueryItem(name: "ll", value: "\(loc.lat),\(loc.lng)"),
                URLQueryItem(name: "q", value: loc.label),
            ]
            if let url = components?.url {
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
