import PhotosUI
import SwiftUI

struct ChatThreadComposerBar: View {
    @EnvironmentObject private var engineManager: EngineManager
    @ObservedObject var draftStore: ChatDraftAndScrollStore
    @ObservedObject var vm: ChatThreadViewModel

    @Binding var pickedPhotoItems: [PhotosPickerItem]
    @Binding var showFileImporter: Bool
    @Binding var draftText: String
    @Binding var replyingTo: ChatMessageItem?

    private var canSendText: Bool {
        !vm.isSending && !vm.isSpamLocked && !draftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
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
}
