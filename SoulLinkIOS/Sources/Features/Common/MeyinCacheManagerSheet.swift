import Foundation
import SwiftUI

enum MeyinCacheCategory: String, CaseIterable, Identifiable {
    case images
    case videos
    case audio
    case other

    var id: String { rawValue }

    var title: String {
        switch self {
        case .images: return "Cache ảnh"
        case .videos: return "Cache video / Clips & Moment"
        case .audio: return "Cache âm thanh / Nhạc"
        case .other: return "Dữ liệu tạm khác"
        }
    }

    var systemImage: String {
        switch self {
        case .images: return "photo.fill"
        case .videos: return "play.square.stack.fill"
        case .audio: return "waveform"
        case .other: return "folder.fill"
        }
    }

    var iconColor: Color {
        switch self {
        case .images: return MeyinAccent.skyBlue
        case .videos: return MeyinAccent.pink
        case .audio: return MeyinAccent.violet
        case .other: return Color(red: 148.0 / 255.0, green: 163.0 / 255.0, blue: 184.0 / 255.0)
        }
    }
}

struct MeyinCacheSnapshot: Equatable {
    var bytesByCategory: [MeyinCacheCategory: Int64] = [:]

    var totalBytes: Int64 {
        bytesByCategory.values.reduce(0, +)
    }

    func size(of category: MeyinCacheCategory) -> Int64 {
        bytesByCategory[category] ?? 0
    }

    func selectedBytes(_ selected: Set<MeyinCacheCategory>) -> Int64 {
        selected.reduce(0) { $0 + size(of: $1) }
    }
}

enum MeyinCacheInspector {
    private static let imageExtensions: Set<String> = ["jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "img"]
    private static let videoExtensions: Set<String> = ["mp4", "mkv", "mov", "webm", "avi", "m4v", "ts"]
    private static let audioExtensions: Set<String> = ["mp3", "m4a", "aac", "ogg", "wav", "flac", "opus"]

    static func formatBytes(_ bytes: Int64) -> String {
        let safe = max(0, bytes)
        if safe < 1024 {
            return "\(safe) B"
        }
        let kb = Double(safe) / 1024.0
        if kb < 1024.0 {
            return String(format: "%.1f KB", kb)
        }
        let mb = kb / 1024.0
        if mb < 1024.0 {
            return String(format: "%.1f MB", mb)
        }
        let gb = mb / 1024.0
        return String(format: "%.2f GB", gb)
    }

    static func scanAsync() async -> MeyinCacheSnapshot {
        await Task.detached(priority: .utility) {
            scanSync()
        }.value
    }

    static func scanSync() -> MeyinCacheSnapshot {
        let fm = FileManager.default
        var totals: [MeyinCacheCategory: Int64] = [
            .images: 0,
            .videos: 0,
            .audio: 0,
            .other: 0,
        ]
        for (root, forcedCategory) in cacheRoots() {
            guard fm.fileExists(atPath: root.path) else { continue }
            guard let enumerator = fm.enumerator(
                at: root,
                includingPropertiesForKeys: [.isRegularFileKey, .fileSizeKey],
                options: [.skipsHiddenFiles]
            ) else {
                continue
            }
            for case let fileUrl as URL in enumerator {
                guard let vals = try? fileUrl.resourceValues(forKeys: [.isRegularFileKey, .fileSizeKey]),
                      vals.isRegularFile == true else {
                    continue
                }
                let size = Int64(vals.fileSize ?? 0)
                let cat = forcedCategory ?? classify(fileUrl: fileUrl)
                totals[cat, default: 0] += max(0, size)
            }
        }
        return MeyinCacheSnapshot(bytesByCategory: totals)
    }

    static func clear(categories: Set<MeyinCacheCategory>) async -> (freedBytes: Int64, after: MeyinCacheSnapshot) {
        let before = await scanAsync()
        if categories.contains(.images) {
            await MainActor.run {
                ImageMemoryCache.shared.clearMemoryOnly()
            }
        }
        await Task.detached(priority: .userInitiated) {
            let fm = FileManager.default
            if categories.contains(.images) {
                MediaDiskCache.shared.clearImagesSync()
            }
            if categories.contains(.videos) {
                MediaDiskCache.shared.clearVideosSync()
            }
            if categories.contains(.other) {
                URLCache.shared.removeAllCachedResponses()
            }
            for (root, forcedCategory) in cacheRoots() {
                guard fm.fileExists(atPath: root.path) else { continue }
                guard let enumerator = fm.enumerator(
                    at: root,
                    includingPropertiesForKeys: [.isRegularFileKey],
                    options: [.skipsHiddenFiles]
                ) else {
                    continue
                }
                var toDelete: [URL] = []
                for case let fileUrl as URL in enumerator {
                    guard let vals = try? fileUrl.resourceValues(forKeys: [.isRegularFileKey]),
                          vals.isRegularFile == true else {
                        continue
                    }
                    let cat = forcedCategory ?? classify(fileUrl: fileUrl)
                    if categories.contains(cat) {
                        toDelete.append(fileUrl)
                    }
                }
                for url in toDelete {
                    try? fm.removeItem(at: url)
                }
            }
        }.value
        let after = await scanAsync()
        let freed = max(0, before.totalBytes - after.totalBytes)
        return (freed, after)
    }

    private static func cacheRoots() -> [(URL, MeyinCacheCategory?)] {
        let fm = FileManager.default
        var roots: [(URL, MeyinCacheCategory?)] = []
        if let cachesDir = fm.urls(for: .cachesDirectory, in: .userDomainMask).first {
            roots.append((cachesDir, nil))
        }
        roots.append((fm.temporaryDirectory, .other))
        return roots
    }

    private static func classify(fileUrl: URL) -> MeyinCacheCategory {
        let pathLower = fileUrl.path.lowercased()
        if pathLower.contains("videocache") || pathLower.contains("/videos/") || pathLower.contains("moment_cache") {
            return .videos
        }
        if pathLower.contains("music_cache") || pathLower.contains("audio") || pathLower.contains("voice") {
            return .audio
        }
        if pathLower.contains("mediacache/images") || pathLower.contains("image_cache") || pathLower.contains("thumbnails") {
            return .images
        }
        let ext = fileUrl.pathExtension.lowercased()
        if imageExtensions.contains(ext) { return .images }
        if videoExtensions.contains(ext) { return .videos }
        if audioExtensions.contains(ext) { return .audio }
        return .other
    }
}

/// Bottom Sheet quản lý & dọn bộ nhớ đệm theo danh mục (đồng bộ Android `MeyinCacheManagerSheet`).
struct MeyinCacheManagerSheet: View {
    @Environment(\.dismiss) private var dismiss

    var onCacheUpdated: ((Int64) -> Void)?

    @State private var isScanning: Bool = true
    @State private var isClearing: Bool = false
    @State private var snapshot = MeyinCacheSnapshot()
    @State private var selectedCategories: Set<MeyinCacheCategory> = Set(MeyinCacheCategory.allCases)
    @State private var feedbackMessage: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            headerRow
            bodyContent
            if let feedbackMessage {
                Text(verbatim: feedbackMessage)
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.success)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            actionFooter
        }
        .padding(.horizontal, 20)
        .padding(.top, 18)
        .padding(.bottom, 22)
        .background(AppPalette.background.ignoresSafeArea())
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
        .task {
            isScanning = true
            let scanned = await MeyinCacheInspector.scanAsync()
            snapshot = scanned
            onCacheUpdated?(scanned.totalBytes)
            isScanning = false
        }
    }

    private var headerRow: some View {
        HStack {
            Text("Bộ nhớ đệm")
                .font(.title3.bold())
                .foregroundColor(AppPalette.textPrimary)
            Spacer()
            if !isScanning {
                Text("Tổng: \(MeyinCacheInspector.formatBytes(snapshot.totalBytes))")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textSecondary)
            }
        }
    }

    @ViewBuilder
    private var bodyContent: some View {
        if isScanning {
            HStack(spacing: 10) {
                ProgressView()
                Text("Đang tính toán dung lượng...")
                    .font(.subheadline)
                    .foregroundColor(AppPalette.textSecondary)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 32)
        } else {
            VStack(spacing: 0) {
                ForEach(Array(MeyinCacheCategory.allCases.enumerated()), id: \.element.id) { idx, cat in
                    categoryRow(cat)
                    if idx < MeyinCacheCategory.allCases.count - 1 {
                        Divider()
                            .background(AppPalette.border)
                    }
                }
            }
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .stroke(AppPalette.border, lineWidth: 0.6)
            )
        }
    }

    private func categoryRow(_ category: MeyinCacheCategory) -> some View {
        let isChecked = selectedCategories.contains(category)
        let bytes = snapshot.size(of: category)

        return Button {
            guard !isClearing else { return }
            HapticFeedback.light()
            if isChecked {
                selectedCategories.remove(category)
            } else {
                selectedCategories.insert(category)
            }
        } label: {
            HStack(spacing: 12) {
                Image(systemName: category.systemImage)
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundColor(category.iconColor)
                    .frame(width: 24)

                Text(category.title)
                    .font(.subheadline.weight(.medium))
                    .foregroundColor(AppPalette.textPrimary)
                    .frame(maxWidth: .infinity, alignment: .leading)

                Text(MeyinCacheInspector.formatBytes(bytes))
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textSecondary)

                Image(systemName: isChecked ? "checkmark.square.fill" : "square")
                    .font(.system(size: 20))
                    .foregroundColor(isChecked ? MeyinAccent.pink : AppPalette.textSecondary)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private var actionFooter: some View {
        let selectedBytes = snapshot.selectedBytes(selectedCategories)
        let canClear = !isScanning && !isClearing && !selectedCategories.isEmpty

        return HStack(spacing: 12) {
            Button("Đóng") {
                if !isClearing { dismiss() }
            }
            .font(.subheadline.weight(.medium))
            .foregroundColor(AppPalette.textSecondary)
            .frame(maxWidth: .infinity)
            .frame(height: 46)
            .disabled(isClearing)

            Button {
                guard canClear else { return }
                let toClear = selectedCategories
                Task {
                    isClearing = true
                    feedbackMessage = nil
                    let result = await MeyinCacheInspector.clear(categories: toClear)
                    snapshot = result.after
                    onCacheUpdated?(result.after.totalBytes)
                    isClearing = false
                    HapticFeedback.success()
                    feedbackMessage = "Đã giải phóng \(MeyinCacheInspector.formatBytes(result.freedBytes))"
                }
            } label: {
                HStack(spacing: 6) {
                    if isClearing {
                        ProgressView().tint(.white)
                    } else {
                        Image(systemName: "trash")
                            .font(.caption.weight(.bold))
                    }
                    Text(isClearing ? "Đang dọn..." : "Xóa (\(MeyinCacheInspector.formatBytes(selectedBytes)))")
                        .font(.subheadline.weight(.semibold))
                }
                .foregroundColor(.white)
                .frame(maxWidth: .infinity)
                .frame(height: 46)
                .background(canClear ? MeyinAccent.pink : MeyinAccent.pink.opacity(0.4))
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
            .buttonStyle(.plain)
            .disabled(!canClear)
        }
    }
}
