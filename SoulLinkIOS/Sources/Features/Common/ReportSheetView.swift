import PhotosUI
import SwiftUI
import UIKit

struct ReportReasonOption: Identifiable, Equatable {
    let id: String
    let label: String
    let severityLevel: String
    let isCritical: Bool

    static let criticalOptions: [ReportReasonOption] = [
        ReportReasonOption(
            id: "critical_nsfw",
            label: "Video / Hình ảnh khiêu dâm 18+++",
            severityLevel: "critical_media",
            isCritical: true
        ),
        ReportReasonOption(
            id: "critical_hate_war",
            label: "Nội dung thù địch / chiến tranh / bạo lực",
            severityLevel: "critical_media",
            isCritical: true
        ),
        ReportReasonOption(
            id: "critical_ethics",
            label: "Vi phạm đạo đức con người",
            severityLevel: "critical_media",
            isCritical: true
        ),
    ]

    static let otherOptions: [ReportReasonOption] = [
        ReportReasonOption(
            id: "fraud_scam",
            label: "Lừa đảo / Gian lận tài sản",
            severityLevel: "fraud_or_spam",
            isCritical: false
        ),
        ReportReasonOption(
            id: "harassment_text",
            label: "Quấy rối / Xúc phạm bằng văn bản",
            severityLevel: "low_text",
            isCritical: false
        ),
        ReportReasonOption(
            id: "spam",
            label: "Spam / Quấy nhiễu",
            severityLevel: "fraud_or_spam",
            isCritical: false
        ),
    ]
}

struct ReportEvidenceDraft: Identifiable {
    let id = UUID()
    let fileName: String
    let mimeType: String
    let data: Data
    let previewImage: UIImage?
    let isVideo: Bool
}

/// Sheet báo cáo vi phạm phân cấp (đính kèm tối đa 5 ảnh/video bằng chứng, tải lên qua Rust Core `uploadReportEvidenceBytes` -> `submitUserReport`).
struct ReportSheetView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let reportedUserId: String
    let reportedDisplayName: String
    let targetType: String
    var onSubmitted: ((String) -> Void)? = nil

    @State private var selectedOption: ReportReasonOption?
    @State private var detailNote: String = ""
    @State private var pickerItems: [PhotosPickerItem] = []
    @State private var evidenceItems: [ReportEvidenceDraft] = []
    @State private var isSubmitting: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Báo cáo: \(reportedDisplayName)")
                            .font(.headline.bold())
                            .foregroundColor(AppPalette.textPrimary)
                        Text("Chọn mức độ vi phạm và đính kèm bằng chứng nếu có (tối đa 5 tệp).")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)
                    }

                    VStack(alignment: .leading, spacing: 8) {
                        Label("Vi phạm nghiêm trọng (Khẩn cấp)", systemImage: "exclamationmark.triangle.fill")
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(AppPalette.danger)

                        ForEach(ReportReasonOption.criticalOptions) { option in
                            reasonRow(option)
                        }
                    }
                    .solidCard()

                    VStack(alignment: .leading, spacing: 8) {
                        Text("Vi phạm khác")
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)

                        ForEach(ReportReasonOption.otherOptions) { option in
                            reasonRow(option)
                        }
                    }
                    .solidCard()

                    VStack(alignment: .leading, spacing: 8) {
                        Text("Mô tả chi tiết (Tùy chọn)")
                            .font(.caption.weight(.medium))
                            .foregroundColor(AppPalette.textSecondary)
                        TextField("Nhập thêm thông tin ngữ cảnh vi phạm...", text: $detailNote, axis: .vertical)
                            .lineLimit(3...6)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .solidCard()

                    evidenceSection

                    if let errorMessage, !errorMessage.isEmpty {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundColor(AppPalette.danger)
                            .padding(12)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(AppPalette.dangerSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    Button {
                        Task { await submitReport() }
                    } label: {
                        HStack(spacing: 8) {
                            if isSubmitting { MeyinLoadingView() }
                            Text(isSubmitting ? "Đang gửi báo cáo..." : "Gửi báo cáo vi phạm")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: selectedOption == nil || isSubmitting))
                    .disabled(selectedOption == nil || isSubmitting)
                }
                .padding(18)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Báo cáo vi phạm")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                        .disabled(isSubmitting)
                }
            }
            .onChange(of: pickerItems) { newItems in
                Task { await loadPickedEvidence(newItems) }
            }
        }
    }

    private func reasonRow(_ option: ReportReasonOption) -> some View {
        let isSelected = selectedOption == option
        return Button {
            HapticFeedback.light()
            selectedOption = option
            errorMessage = nil
        } label: {
            HStack(spacing: 10) {
                Image(systemName: isSelected ? "largecircle.fill.circle" : "circle")
                    .foregroundColor(
                        isSelected
                            ? (option.isCritical ? AppPalette.danger : AppPalette.primary)
                            : AppPalette.textSecondary
                    )
                Text(option.label)
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.vertical, 6)
        }
        .buttonStyle(.plain)
        .disabled(isSubmitting)
    }

    private var evidenceSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Bằng chứng ảnh / video (\(evidenceItems.count)/5)")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                Spacer()
                if evidenceItems.count < 5 {
                    PhotosPicker(
                        selection: $pickerItems,
                        maxSelectionCount: max(1, 5 - evidenceItems.count),
                        matching: .any(of: [.images, .videos])
                    ) {
                        Label("Thêm tệp", systemImage: "photo.badge.plus")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(AppPalette.primary)
                    }
                    .disabled(isSubmitting)
                }
            }

            if !evidenceItems.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(evidenceItems) { item in
                            ZStack(alignment: .topTrailing) {
                                Group {
                                    if let img = item.previewImage {
                                        Image(uiImage: img)
                                            .resizable()
                                            .scaledToFill()
                                    } else {
                                        ZStack {
                                            AppPalette.surfaceElevated
                                            Image(systemName: item.isVideo ? "play.rectangle.fill" : "doc.fill")
                                                .foregroundColor(AppPalette.primary)
                                        }
                                    }
                                }
                                .frame(width: 78, height: 78)
                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                                Button {
                                    evidenceItems.removeAll { $0.id == item.id }
                                } label: {
                                    Image(systemName: "xmark.circle.fill")
                                        .foregroundColor(.white)
                                        .background(Color.black.opacity(0.6).clipShape(Circle()))
                                }
                                .offset(x: 4, y: -4)
                                .disabled(isSubmitting)
                            }
                        }
                    }
                    .padding(.top, 4)
                }
            }
        }
        .solidCard()
    }

    private func loadPickedEvidence(_ items: [PhotosPickerItem]) async {
        defer { pickerItems = [] }
        for item in items {
            guard evidenceItems.count < 5 else { break }
            guard let data = try? await item.loadTransferable(type: Data.self), !data.isEmpty else {
                continue
            }
            let isVideo = item.supportedContentTypes.contains { $0.conforms(to: .movie) || $0.conforms(to: .video) }
            let mime = isVideo ? "video/mp4" : "image/jpeg"
            let ext = isVideo ? "mp4" : "jpg"
            let preview = isVideo ? nil : UIImage(data: data)
            evidenceItems.append(
                ReportEvidenceDraft(
                    fileName: "evidence_\(Int(Date().timeIntervalSince1970)).\(ext)",
                    mimeType: mime,
                    data: data,
                    previewImage: preview,
                    isVideo: isVideo
                )
            )
        }
    }

    private func submitReport() async {
        guard let option = selectedOption, let engine = engineManager.engine, !isSubmitting else { return }
        isSubmitting = true
        errorMessage = nil
        defer { isSubmitting = false }

        do {
            var uploadedUrls: [String] = []
            for item in evidenceItems {
                let bytes: Data
                let finalMime: String
                let finalName: String
                if !item.isVideo, let compressed = LocalMediaProcessor.compressImageForUpload(data: item.data) {
                    bytes = compressed
                    finalMime = "image/webp"
                    finalName = "evidence_\(Int(Date().timeIntervalSince1970)).webp"
                } else {
                    bytes = item.data
                    finalMime = item.mimeType
                    finalName = item.fileName
                }
                let url = try await engine.uploadReportEvidenceBytes(
                    fileName: finalName,
                    mimeType: finalMime,
                    fileBytes: bytes
                )
                uploadedUrls.append(url)
            }

            let trimmedNote = detailNote.trimmingCharacters(in: .whitespacesAndNewlines)
            let combinedReason = trimmedNote.isEmpty ? option.label : "\(option.label) — \(trimmedNote)"
            let reportId = try await engine.submitUserReport(
                reportedUserId: reportedUserId,
                targetType: targetType,
                severityLevel: option.severityLevel,
                reason: combinedReason,
                evidenceUrls: uploadedUrls
            )
            HapticFeedback.success()
            onSubmitted?(reportId)
            dismiss()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}
