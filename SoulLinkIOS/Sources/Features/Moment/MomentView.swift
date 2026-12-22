import PhotosUI
import SwiftUI
import UIKit

// MARK: - Meyin Moment Models & Local Store

struct MomentEntry: Identifiable, Codable, Equatable {
    let id: String
    let authorId: String
    let authorName: String
    let caption: String
    let imageDataBase64: String?
    let capturedAtMillis: Int64

    var capturedDate: Date {
        Date(timeIntervalSince1970: Double(capturedAtMillis) / 1000.0)
    }
}

enum MomentLocalStore {
    private static func storageKey(for userId: String) -> String {
        "meyin_moments_\(userId)"
    }

    static func load(userId: String) -> [MomentEntry] {
        guard !userId.isEmpty,
              let data = UserDefaults.standard.data(forKey: storageKey(for: userId)),
              let decoded = try? JSONDecoder().decode([MomentEntry].self, from: data) else {
            return []
        }
        return decoded.sorted { $0.capturedAtMillis > $1.capturedAtMillis }
    }

    static func save(_ entries: [MomentEntry], userId: String) {
        guard !userId.isEmpty else { return }
        let trimmed = Array(entries.prefix(60))
        if let data = try? JSONEncoder().encode(trimmed) {
            UserDefaults.standard.set(data, forKey: storageKey(for: userId))
        }
    }

    static func formatTimePill(_ millis: Int64) -> String {
        let formatter = DateFormatter()
        formatter.dateFormat = "HH:mm · dd/MM"
        return formatter.string(from: Date(timeIntervalSince1970: Double(millis) / 1000.0))
    }

    static func formatDayHeader(_ millis: Int64) -> String {
        let date = Date(timeIntervalSince1970: Double(millis) / 1000.0)
        if Calendar.current.isDateInToday(date) {
            return "Hôm nay"
        }
        if Calendar.current.isDateInYesterday(date) {
            return "Hôm qua"
        }
        let formatter = DateFormatter()
        formatter.dateFormat = "dd/MM/yyyy"
        return formatter.string(from: date)
    }
}

// MARK: - Moment View (Tab 2)

struct MomentView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics

    @State private var moments: [MomentEntry] = []
    @State private var selectedPhotoItem: PhotosPickerItem?
    @State private var pendingImageData: Data?
    @State private var captionText: String = ""
    @State private var showComposerSheet: Bool = false
    @State private var isLoading: Bool = false

    private var currentUserId: String {
        engineManager.currentUserProfile?.id ?? ""
    }

    private var currentDisplayName: String {
        let name = engineManager.currentUserProfile?.displayName ?? ""
        if !name.isEmpty { return name }
        return engineManager.currentUserProfile?.username ?? "Bạn"
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                headerCard
                composerBar
                if moments.isEmpty {
                    emptyStateView
                } else {
                    momentsListSection
                }
            }
            .padding(.horizontal, layoutMetrics.horizontalPadding)
            .padding(.top, 12)
            .padding(.bottom, layoutMetrics.bottomTabBarClearance + 24)
        }
        .background(AppPalette.canvas.ignoresSafeArea())
        .task(id: currentUserId) {
            reloadMoments()
        }
        .onChange(of: selectedPhotoItem) { newItem in
            guard let newItem else { return }
            Task {
                if let data = try? await newItem.loadTransferable(type: Data.self) {
                    let compressed = compressMomentImage(data)
                    await MainActor.run {
                        pendingImageData = compressed
                        showComposerSheet = true
                    }
                }
            }
        }
        .sheet(isPresented: $showComposerSheet, onDismiss: {
            selectedPhotoItem = nil
        }) {
            momentComposerSheet
        }
    }

    private var headerCard: some View {
        HStack(spacing: 12) {
            ZStack {
                Circle()
                    .fill(
                        LinearGradient(
                            colors: [
                                Color(red: 167.0 / 255.0, green: 139.0 / 255.0, blue: 250.0 / 255.0),
                                Color(red: 1.0, green: 95.0 / 255.0, blue: 162.0 / 255.0),
                            ],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        )
                    )
                    .frame(width: 44, height: 44)
                Image(systemName: "camera.fill")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundColor(.white)
            }

            VStack(alignment: .leading, spacing: 2) {
                Text("Moment")
                    .font(.title3.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
                Text("Khoảnh khắc riêng tư theo lịch")
                    .font(.footnote)
                    .foregroundColor(AppPalette.textSecondary)
            }

            Spacer()

            Text("\(moments.count)")
                .font(.caption.weight(.bold))
                .foregroundColor(AppPalette.primary)
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(AppPalette.primary.opacity(0.14))
                .clipShape(Capsule())
        }
        .padding(14)
        .background(AppPalette.card)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    private var composerBar: some View {
        HStack(spacing: 10) {
            PhotosPicker(selection: $selectedPhotoItem, matching: .images) {
                HStack(spacing: 8) {
                    Image(systemName: "photo.on.rectangle.angled")
                        .font(.subheadline.weight(.semibold))
                    Text("Thêm khoảnh khắc")
                        .font(.subheadline.weight(.semibold))
                }
                .foregroundColor(.white)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 12)
                .background(
                    LinearGradient(
                        colors: [
                            Color(red: 157.0 / 255.0, green: 123.0 / 255.0, blue: 1.0),
                            Color(red: 244.0 / 255.0, green: 63.0 / 255.0, blue: 94.0 / 255.0),
                        ],
                        startPoint: .leading,
                        endPoint: .trailing
                    )
                )
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            }

            Button {
                HapticFeedback.light()
                pendingImageData = nil
                showComposerSheet = true
            } label: {
                Image(systemName: "square.and.pencil")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(width: 44, height: 44)
                    .background(AppPalette.card)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
            .accessibilityLabel("Viết ghi chú Moment")
        }
    }

    private var emptyStateView: some View {
        VStack(spacing: 10) {
            Image(systemName: "sparkles")
                .font(.system(size: 32, weight: .medium))
                .foregroundColor(AppPalette.textSecondary)
            Text("Chưa có khoảnh khắc nào")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)
            Text("Hãy lưu lại bức ảnh hoặc ghi chú đầu tiên của bạn trong ngày hôm nay.")
                .font(.footnote)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
        }
        .padding(.vertical, 48)
        .padding(.horizontal, 24)
        .frame(maxWidth: .infinity)
        .background(AppPalette.card)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }

    private var momentsListSection: some View {
        LazyVStack(spacing: 14) {
            ForEach(moments) { entry in
                MomentCardRow(entry: entry) {
                    deleteMoment(entry)
                }
            }
        }
    }

    private var momentComposerSheet: some View {
        NavigationStack {
            VStack(spacing: 16) {
                if let data = pendingImageData, let uiImage = UIImage(data: data) {
                    Image(uiImage: uiImage)
                        .resizable()
                        .scaledToFill()
                        .frame(maxWidth: .infinity)
                        .frame(height: 240)
                        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                }

                TextField("Viết dòng cảm xúc cho khoảnh khắc này...", text: $captionText, axis: .vertical)
                    .lineLimit(3...6)
                    .padding(12)
                    .background(AppPalette.card)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

                Spacer()
            }
            .padding(16)
            .background(AppPalette.canvas.ignoresSafeArea())
            .navigationTitle("Moment mới")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") {
                        showComposerSheet = false
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Lưu") {
                        saveNewMoment()
                    }
                    .disabled(pendingImageData == nil && captionText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
    }

    private func reloadMoments() {
        moments = MomentLocalStore.load(userId: currentUserId)
    }

    private func saveNewMoment() {
        let trimmedCaption = captionText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard pendingImageData != nil || !trimmedCaption.isEmpty else { return }
        let entry = MomentEntry(
            id: UUID().uuidString,
            authorId: currentUserId,
            authorName: currentDisplayName,
            caption: trimmedCaption,
            imageDataBase64: pendingImageData?.base64EncodedString(),
            capturedAtMillis: Int64(Date().timeIntervalSince1970 * 1000.0)
        )
        moments.insert(entry, at: 0)
        MomentLocalStore.save(moments, userId: currentUserId)
        captionText = ""
        pendingImageData = nil
        showComposerSheet = false
        HapticFeedback.light()
    }

    private func deleteMoment(_ entry: MomentEntry) {
        moments.removeAll { $0.id == entry.id }
        MomentLocalStore.save(moments, userId: currentUserId)
        HapticFeedback.light()
    }

    private func compressMomentImage(_ rawData: Data) -> Data? {
        guard let image = UIImage(data: rawData) else { return rawData }
        let maxSide: CGFloat = 1080
        let size = image.size
        let scale = min(1.0, maxSide / max(size.width, size.height, 1.0))
        let targetSize = CGSize(width: size.width * scale, height: size.height * scale)
        let renderer = UIGraphicsImageRenderer(size: targetSize)
        let resized = renderer.image { _ in
            image.draw(in: CGRect(origin: .zero, size: targetSize))
        }
        return resized.jpegData(compressionQuality: 0.72)
    }
}

private struct MomentCardRow: View {
    let entry: MomentEntry
    let onDelete: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(MomentLocalStore.formatDayHeader(entry.capturedAtMillis))
                    .font(.caption.weight(.bold))
                    .foregroundColor(AppPalette.primary)
                Spacer()
                Text(MomentLocalStore.formatTimePill(entry.capturedAtMillis))
                    .font(.caption2.weight(.medium))
                    .foregroundColor(AppPalette.textSecondary)
                Button(action: onDelete) {
                    Image(systemName: "trash")
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                }
                .accessibilityLabel("Xóa Moment")
            }

            if let b64 = entry.imageDataBase64,
               let data = Data(base64Encoded: b64),
               let uiImage = UIImage(data: data) {
                Image(uiImage: uiImage)
                    .resizable()
                    .scaledToFill()
                    .frame(maxWidth: .infinity)
                    .frame(height: 220)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            }

            if !entry.caption.isEmpty {
                Text(entry.caption)
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textPrimary)
            }
        }
        .padding(14)
        .background(AppPalette.card)
        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}
