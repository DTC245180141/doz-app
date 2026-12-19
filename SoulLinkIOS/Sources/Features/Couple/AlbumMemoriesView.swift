import SwiftUI

/// Shared couple album memories screen displaying `JournalMemoryRecord` items
/// with search/favorite filtering and a solid full-detail sheet.
struct AlbumMemoriesView: View {
    @EnvironmentObject private var engineManager: EngineManager

    let initialMemories: [JournalMemoryRecord]
    let partnerDisplayName: String?

    @State private var memories: [JournalMemoryRecord]
    @State private var searchQuery: String = ""
    @State private var favoritesOnly: Bool = false
    @State private var isRefreshing: Bool = false
    @State private var errorMessage: String?
    @State private var inspectingMemory: JournalMemoryRecord?

    private let columns = [
        GridItem(.flexible(), spacing: 12),
        GridItem(.flexible(), spacing: 12),
    ]

    init(initialMemories: [JournalMemoryRecord], partnerDisplayName: String? = nil) {
        self.initialMemories = initialMemories
        self.partnerDisplayName = partnerDisplayName
        _memories = State(initialValue: initialMemories)
    }

    private var filteredMemories: [JournalMemoryRecord] {
        let q = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return memories.filter { item in
            if favoritesOnly && !item.isFavorite {
                return false
            }
            if q.isEmpty {
                return true
            }
            return item.title.lowercased().contains(q)
                || item.note.lowercased().contains(q)
                || item.location.lowercased().contains(q)
                || item.memoryDate.lowercased().contains(q)
        }
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                headerFilterSection

                if let errorMessage, !errorMessage.isEmpty {
                    errorBanner(errorMessage)
                }

                if isRefreshing && memories.isEmpty {
                    VStack(spacing: 12) {
                        MeyinLoadingView()
                        Text("Đang tải album kỷ niệm...")
                            .font(.footnote)
                            .foregroundColor(AppPalette.textSecondary)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 48)
                    .solidCard()
                } else if filteredMemories.isEmpty {
                    emptyStateCard
                } else {
                    LazyVGrid(columns: columns, spacing: 12) {
                        ForEach(filteredMemories, id: \.id) { memory in
                            Button {
                                HapticFeedback.light()
                                inspectingMemory = memory
                            } label: {
                                memoryGridCard(memory)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(16)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .navigationTitle("Album kỷ niệm")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Button {
                    Task { await refreshMemories() }
                } label: {
                    if isRefreshing {
                        MeyinLoadingView()
                    } else {
                        Image(systemName: "arrow.clockwise")
                    }
                }
                .disabled(isRefreshing)
                .accessibilityLabel("Làm mới album")
            }
        }
        .refreshable {
            await refreshMemories()
        }
        .task {
            if memories.isEmpty {
                await refreshMemories()
            }
        }
        .sheet(item: Binding(
            get: { inspectingMemory.map { IdentifiableMemoryBox(record: $0) } },
            set: { inspectingMemory = $0?.record }
        )) { box in
            MemoryDetailSheet(memory: box.record)
                .environmentObject(engineManager)
        }
    }

    private var headerFilterSection: some View {
        VStack(spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass")
                    .foregroundColor(AppPalette.textSecondary)
                TextField("Tìm kỷ niệm, ngày, địa điểm...", text: $searchQuery)
                    .font(.subheadline)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                if !searchQuery.isEmpty {
                    Button {
                        searchQuery = ""
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundColor(AppPalette.textSecondary)
                    }
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .background(AppPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
            )

            HStack(spacing: 8) {
                filterChip(title: "Tất cả (\(memories.count))", selected: !favoritesOnly) {
                    HapticFeedback.light()
                    favoritesOnly = false
                }
                let favCount = memories.filter { $0.isFavorite }.count
                filterChip(title: "Yêu thích (\(favCount))", selected: favoritesOnly) {
                    HapticFeedback.light()
                    favoritesOnly = true
                }
                Spacer()
            }
        }
    }

    private func filterChip(title: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.caption.weight(.semibold))
                .foregroundColor(selected ? .white : AppPalette.textPrimary)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(selected ? AppPalette.primary : AppPalette.surface)
                .clipShape(Capsule())
                .overlay(
                    Capsule()
                        .stroke(selected ? AppPalette.primary : AppPalette.border.opacity(0.45), lineWidth: 0.75)
                )
        }
    }

    private func memoryGridCard(_ memory: JournalMemoryRecord) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            ZStack(alignment: .topTrailing) {
                if !memory.mediaId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    ProtectedAsyncImage(urlOrPath: memory.mediaId, contentMode: .fill)
                        .frame(maxWidth: .infinity)
                        .frame(height: 156)
                        .clipped()
                } else {
                    ZStack {
                        AppPalette.primarySoft
                        Image(systemName: "photo.on.rectangle.angled")
                            .font(.title2)
                            .foregroundColor(AppPalette.primary)
                    }
                    .frame(maxWidth: .infinity)
                    .frame(height: 156)
                }

                if memory.isFavorite {
                    Image(systemName: "heart.fill")
                        .font(.caption.bold())
                        .foregroundColor(.white)
                        .padding(6)
                        .background(AppPalette.primary)
                        .clipShape(Circle())
                        .padding(8)
                }
            }

            VStack(alignment: .leading, spacing: 4) {
                Text(memory.title.isEmpty ? "Kỷ niệm chung" : memory.title)
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(2)

                if !memory.memoryDate.isEmpty {
                    Label(memory.memoryDate, systemImage: "calendar")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }

                if !memory.location.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    Label(memory.location, systemImage: "mappin.and.ellipse")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
        )
    }

    private var emptyStateCard: some View {
        VStack(spacing: 12) {
            Image(systemName: "photo.stack.fill")
                .font(.system(size: 38))
                .foregroundColor(AppPalette.primary)
            Text(favoritesOnly ? "Chưa có kỷ niệm yêu thích" : "Chưa có kỷ niệm nào trong Album")
                .font(.headline)
                .foregroundColor(AppPalette.textPrimary)
                .multilineTextAlignment(.center)
            Text(
                partnerDisplayName.map { "Những khoảnh khắc đáng nhớ cùng \($0) sẽ được lưu giữ gọn gàng tại đây." }
                    ?? "Những khoảnh khắc chung của hai bạn từ máy chủ sẽ hiển thị tại đây."
            )
            .font(.footnote)
            .foregroundColor(AppPalette.textSecondary)
            .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 24)
        .solidCard()
    }

    private func errorBanner(_ message: String) -> some View {
        HStack(spacing: 10) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundColor(AppPalette.danger)
            Text(message)
                .font(.caption)
                .foregroundColor(AppPalette.danger)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button("Thử lại") {
                Task { await refreshMemories() }
            }
            .font(.caption.weight(.semibold))
            .foregroundColor(AppPalette.danger)
        }
        .padding(12)
        .background(AppPalette.dangerSoft)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func refreshMemories() async {
        guard let engine = engineManager.engine, !isRefreshing else { return }
        isRefreshing = true
        errorMessage = nil
        defer { isRefreshing = false }

        do {
            let state = try await engine.fetchCoupleDashboardState()
            self.memories = state.dashboard.memories
        } catch {
            self.errorMessage = EngineManager.formatCoreError(error)
        }
    }
}

private struct IdentifiableMemoryBox: Identifiable {
    let record: JournalMemoryRecord
    var id: String { record.id }
}

private struct MemoryDetailSheet: View {
    @Environment(\.dismiss) private var dismiss
    let memory: JournalMemoryRecord

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    if !memory.mediaId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        ProtectedAsyncImage(urlOrPath: memory.mediaId, contentMode: .fit)
                            .frame(maxWidth: .infinity)
                            .frame(minHeight: 240, maxHeight: 420)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        HStack(alignment: .top) {
                            Text(memory.title.isEmpty ? "Kỷ niệm chung" : memory.title)
                                .font(.title3.bold())
                                .foregroundColor(AppPalette.textPrimary)
                            Spacer()
                            if memory.isFavorite {
                                Image(systemName: "heart.fill")
                                    .foregroundColor(AppPalette.primary)
                            }
                        }

                        HStack(spacing: 14) {
                            if !memory.memoryDate.isEmpty {
                                Label(memory.memoryDate, systemImage: "calendar")
                                    .font(.caption.weight(.medium))
                                    .foregroundColor(AppPalette.textSecondary)
                            }
                            if !memory.location.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                                Label(memory.location, systemImage: "mappin.and.ellipse")
                                    .font(.caption.weight(.medium))
                                    .foregroundColor(AppPalette.textSecondary)
                            }
                        }

                        if !memory.note.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            Divider()
                            Text(memory.note)
                                .font(.body)
                                .foregroundColor(AppPalette.textPrimary)
                        }
                    }
                    .solidCard()
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Chi tiết kỷ niệm")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
        }
    }
}
