import PhotosUI
import SwiftUI
import UIKit

extension GroupSummaryRecord: Identifiable {}
extension GroupFeedEntryRecord: Identifiable {}

// MARK: - Community Groups Directory (fetchMyGroups & discoverCommunityGroups)

@MainActor
final class CommunityGroupsViewModel: ObservableObject {
    @Published var myGroups: [GroupSummaryRecord] = []
    @Published var discoveredGroups: [GroupSummaryRecord] = []
    @Published var isLoading: Bool = false
    @Published var errorMessage: String?

    func loadAll(query: String = "", using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            async let mineTask = engine.fetchMyGroups()
            async let discoverTask = engine.discoverCommunityGroups(query: query)
            let (mine, discovered) = try await (mineTask, discoverTask)
            self.myGroups = mine
            self.discoveredGroups = discovered
        } catch {
            self.errorMessage = EngineManager.formatCoreError(error)
        }
    }

    func joinGroup(_ group: GroupSummaryRecord, using engineManager: EngineManager) async -> GroupSummaryRecord? {
        guard let engine = engineManager.engine else { return nil }
        do {
            let joined = try await engine.joinCommunityGroup(groupId: group.id)
            myGroups.removeAll { $0.id == joined.id }
            myGroups.insert(joined, at: 0)
            if let idx = discoveredGroups.firstIndex(where: { $0.id == joined.id }) {
                discoveredGroups[idx] = joined
            }
            HapticFeedback.success()
            return joined
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
            return nil
        }
    }

    func createCommunityGroup(
        name: String,
        description: String,
        using engineManager: EngineManager
    ) async throws -> GroupSummaryRecord {
        guard let engine = engineManager.engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }
        let created = try await engine.createGroup(
            name: name,
            description: description,
            groupType: "COMMUNITY"
        )
        myGroups.removeAll { $0.id == created.id }
        myGroups.insert(created, at: 0)
        return created
    }
}

struct CommunityGroupsBrowserView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @StateObject private var vm = CommunityGroupsViewModel()

    var initialGroupOrInvite: String? = nil

    @State private var searchQuery: String = ""
    @State private var selectedSegment: Int = 0
    @State private var showCreateGroupSheet: Bool = false
    @State private var showJoinByInviteSheet: Bool = false
    @State private var selectedGroup: GroupSummaryRecord?

    private var selectedGroupPresentedBinding: Binding<Bool> {
        Binding(
            get: { selectedGroup != nil },
            set: { if !$0 { selectedGroup = nil } }
        )
    }

    var body: some View {
        let base = browserMainContent
        return attachBrowserModalsAndTask(to: base)
    }

    private var browserMainContent: some View {
        VStack(spacing: 12) {
            Picker("Chế độ nhóm", selection: $selectedSegment) {
                Text("Nhóm của tôi (\(vm.myGroups.count))").tag(0)
                Text("Khám phá (\(vm.discoveredGroups.count))").tag(1)
            }
            .pickerStyle(.segmented)
            .padding(.horizontal, 14)
            .padding(.top, 8)

            if selectedSegment == 1 {
                discoverSearchBar
            }

            browserGroupsScrollList
        }
        .background(AppPalette.background.ignoresSafeArea())
        .navigationTitle("Nhóm cộng đồng")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .navigationBarTrailing) {
                browserToolbarButtons
            }
        }
    }

    private var discoverSearchBar: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .foregroundColor(AppPalette.textSecondary)
            TextField("Tìm kiếm nhóm cộng đồng...", text: $searchQuery)
                .onSubmit {
                    Task { await vm.loadAll(query: searchQuery, using: engineManager) }
                }
            if !searchQuery.isEmpty {
                Button {
                    searchQuery = ""
                    Task { await vm.loadAll(query: "", using: engineManager) }
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundColor(AppPalette.textSecondary)
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 9)
        .background(AppPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
        )
        .padding(.horizontal, 14)
    }

    private var browserGroupsScrollList: some View {
        let activeList = selectedSegment == 0 ? vm.myGroups : vm.discoveredGroups
        return ScrollView {
            LazyVStack(spacing: 12) {
                if let errorMsg = vm.errorMessage, !errorMsg.isEmpty {
                    Text(verbatim: errorMsg)
                        .font(.caption)
                        .foregroundColor(AppPalette.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(AppPalette.dangerSoft)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                if vm.isLoading && activeList.isEmpty {
                    ProgressView("Đang tải danh sách nhóm...")
                        .padding(.vertical, 40)
                } else if activeList.isEmpty {
                    emptyGroupsCard
                } else {
                    ForEach(activeList, id: \.id) { group in
                        groupRow(group)
                    }
                }
            }
            .padding(.horizontal, 14)
            .padding(.bottom, 16)
        }
        .refreshable {
            await vm.loadAll(query: searchQuery, using: engineManager)
        }
    }

    private var emptyGroupsCard: some View {
        VStack(spacing: 10) {
            Image(systemName: "person.3.fill")
                .font(.system(size: 34))
                .foregroundColor(AppPalette.primary)
            Text(selectedSegment == 0 ? "Bạn chưa tham gia nhóm nào" : "Không tìm thấy nhóm phù hợp")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)
            Text("Khám phá các nhóm cộng đồng hoặc tự tạo nhóm mới để chia sẻ bài viết.")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 20)
        .solidCard()
    }

    @ViewBuilder
    private var browserToolbarButtons: some View {
        Button {
            HapticFeedback.light()
            showJoinByInviteSheet = true
        } label: {
            Image(systemName: "link.badge.plus")
                .foregroundColor(AppPalette.secondary)
        }
        .accessibilityLabel("Tham gia bằng mã mời")

        Button {
            HapticFeedback.light()
            showCreateGroupSheet = true
        } label: {
            Image(systemName: "plus.circle.fill")
                .foregroundColor(AppPalette.primary)
        }
        .accessibilityLabel("Tạo nhóm mới")
    }

    @MainActor
    private func attachBrowserModalsAndTask<Content: View>(to content: Content) -> some View {
        content
            .sheet(isPresented: $showJoinByInviteSheet) {
                JoinGroupByInviteSheet { joined in
                    vm.myGroups.removeAll { $0.id == joined.id }
                    vm.myGroups.insert(joined, at: 0)
                    selectedGroup = joined
                }
                .environmentObject(engineManager)
            }
            .navigationDestination(isPresented: selectedGroupPresentedBinding) {
                if let group = selectedGroup {
                    GroupDetailView(group: group)
                        .environmentObject(engineManager)
                        .toolbar(.hidden, for: .tabBar)
                }
            }
            .sheet(isPresented: $showCreateGroupSheet) {
                CreateCommunityGroupSheet { name, desc in
                    let created = try await vm.createCommunityGroup(
                        name: name,
                        description: desc,
                        using: engineManager
                    )
                    selectedGroup = created
                }
            }
            .task {
                await handleInitialLoadAndDeepLink()
            }
    }

    private func handleInitialLoadAndDeepLink() async {
        await vm.loadAll(query: searchQuery, using: engineManager)
        guard let target = initialGroupOrInvite?.trimmingCharacters(in: .whitespacesAndNewlines),
              !target.isEmpty else {
            return
        }
        let matched = vm.myGroups.first(where: {
            $0.id.caseInsensitiveCompare(target) == .orderedSame ||
                $0.inviteCode.caseInsensitiveCompare(target) == .orderedSame
        }) ?? vm.discoveredGroups.first(where: {
            $0.id.caseInsensitiveCompare(target) == .orderedSame ||
                $0.inviteCode.caseInsensitiveCompare(target) == .orderedSame
        })
        if let matched {
            if matched.isMember {
                selectedGroup = matched
            } else if let joined = await vm.joinGroup(matched, using: engineManager) {
                selectedGroup = joined
            }
        } else {
            selectedSegment = 1
            searchQuery = target
            await vm.loadAll(query: target, using: engineManager)
        }
    }

    private func groupRow(_ group: GroupSummaryRecord) -> some View {
        HStack(spacing: 12) {
            AvatarCircleView(avatarUrl: group.avatarUrl, displayName: group.name, size: 46)

            VStack(alignment: .leading, spacing: 3) {
                Text(group.name)
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                if !group.description.isEmpty {
                    Text(group.description)
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(2)
                }
                Text("\(group.membersCount) thành viên · \(group.groupType.uppercased() == "CHAT" ? "Nhóm chat" : "Cộng đồng")")
                    .font(.caption2)
                    .foregroundColor(AppPalette.textSecondary)
            }

            Spacer()

            if group.isMember {
                Button("Xem") {
                    HapticFeedback.light()
                    selectedGroup = group
                }
                .font(.caption.weight(.bold))
                .foregroundColor(.white)
                .padding(.horizontal, 14)
                .padding(.vertical, 7)
                .background(AppPalette.primary)
                .clipShape(Capsule())
            } else {
                Button("Tham gia") {
                    Task {
                        if let joined = await vm.joinGroup(group, using: engineManager) {
                            selectedGroup = joined
                        }
                    }
                }
                .font(.caption.weight(.bold))
                .foregroundColor(AppPalette.primary)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(AppPalette.primarySoft)
                .clipShape(Capsule())
            }
        }
        .solidCard(cornerRadius: 14, padding: 12)
        .onTapGesture {
            HapticFeedback.light()
            selectedGroup = group
        }
    }
}

// MARK: - GroupDetailView (fetchGroupFeed & createGroupEntry)

@MainActor
final class GroupDetailViewModel: ObservableObject {
    @Published var entries: [GroupFeedEntryRecord] = []
    @Published var isLoading: Bool = false
    @Published var isPosting: Bool = false
    @Published var errorMessage: String?

    func loadFeed(groupId: String, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            self.entries = try await engine.fetchGroupFeed(groupId: groupId)
        } catch {
            self.errorMessage = EngineManager.formatCoreError(error)
        }
    }

    func publishEntry(
        groupId: String,
        content: String,
        imageData: Data?,
        using engineManager: EngineManager
    ) async -> Bool {
        guard let engine = engineManager.engine, !isPosting else { return false }
        let trimmed = content.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty || imageData != nil else { return false }

        isPosting = true
        errorMessage = nil
        defer { isPosting = false }

        do {
            var uploadedImages: [String] = []
            if let rawData = imageData {
                let compressed = await Task.detached(priority: .userInitiated) {
                    LocalMediaProcessor.compressImageForUpload(data: rawData)
                }.value ?? rawData
                let url = try await engine.uploadPostImageBytes(imageBytes: compressed)
                uploadedImages.append(url)
            }

            let created = try await engine.createGroupEntry(
                groupId: groupId,
                entryKind: "POST",
                content: trimmed,
                imageUrls: uploadedImages,
                videoUrl: nil,
                videoThumbnailUrl: nil
            )
            entries.removeAll { $0.id == created.id }
            entries.insert(created, at: 0)
            HapticFeedback.success()
            return true
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
            return false
        }
    }
}

struct GroupDetailView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @StateObject private var vm = GroupDetailViewModel()

    let group: GroupSummaryRecord

    @State private var draftText: String = ""
    @State private var pickedPhotoItem: PhotosPickerItem?
    @State private var pickedImageData: Data?
    @State private var pickedPreviewImage: UIImage?
    @State private var activeEntryForComments: GroupFeedEntryRecord?
    @State private var showMembersSheet: Bool = false

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 14) {
                groupHeaderCard
                if group.isMember {
                    groupComposerCard
                }

                if let errorMsg = vm.errorMessage, !errorMsg.isEmpty {
                    Text(errorMsg)
                        .font(.caption)
                        .foregroundColor(AppPalette.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(AppPalette.dangerSoft)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                if vm.isLoading && vm.entries.isEmpty {
                    ProgressView("Đang tải bài viết nhóm...")
                        .padding(.vertical, 40)
                } else if vm.entries.isEmpty {
                    VStack(spacing: 8) {
                        Image(systemName: "doc.text.image")
                            .font(.system(size: 32))
                            .foregroundColor(AppPalette.textSecondary)
                        Text("Nhóm chưa có bài viết nào")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(AppPalette.textPrimary)
                        Text("Hãy đăng bài viết đầu tiên để khởi động thảo luận trong nhóm.")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)
                            .multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 20)
                    .solidCard()
                } else {
                    ForEach(vm.entries, id: \.id) { entry in
                        groupEntryCard(entry)
                    }
                }
            }
            .padding(14)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .navigationTitle(group.name)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Button {
                    HapticFeedback.light()
                    showMembersSheet = true
                } label: {
                    Image(systemName: "person.3.fill")
                        .foregroundColor(AppPalette.primary)
                }
                .accessibilityLabel("Thành viên & Mời bạn")
            }
        }
        .sheet(isPresented: $showMembersSheet) {
            GroupMembersSheet(group: group)
                .environmentObject(engineManager)
        }
        .refreshable {
            await vm.loadFeed(groupId: group.id, using: engineManager)
        }
        .task {
            await vm.loadFeed(groupId: group.id, using: engineManager)
        }
        .onChange(of: pickedPhotoItem) { newItem in
            Task {
                guard let newItem else {
                    pickedImageData = nil
                    pickedPreviewImage = nil
                    return
                }
                if let data = try? await newItem.loadTransferable(type: Data.self) {
                    let preview = await Task.detached(priority: .userInitiated) {
                        UIImage(data: data)
                    }.value
                    pickedImageData = data
                    pickedPreviewImage = preview
                }
            }
        }
        .sheet(item: $activeEntryForComments) { entry in
            GroupEntryCommentsSheet(groupId: group.id, entry: entry)
                .environmentObject(engineManager)
        }
    }

    private var groupHeaderCard: some View {
        HStack(spacing: 12) {
            AvatarCircleView(avatarUrl: group.avatarUrl, displayName: group.name, size: 52)
            VStack(alignment: .leading, spacing: 4) {
                Text(group.name)
                    .font(.headline)
                    .foregroundColor(AppPalette.textPrimary)
                if !group.description.isEmpty {
                    Text(group.description)
                        .font(.caption)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(2)
                }
                Text("\(group.membersCount) thành viên · Mã mời: \(group.inviteCode)")
                    .font(.caption2.monospaced())
                    .foregroundColor(AppPalette.textSecondary)
            }
            Spacer()
        }
        .solidCard(cornerRadius: 16, padding: 14)
    }

    private var groupComposerCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            TextField("Đăng bài viết vào nhóm \(group.name)...", text: $draftText, axis: .vertical)
                .lineLimit(2...5)
                .padding(12)
                .background(AppPalette.surfaceElevated)
                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                .disabled(vm.isPosting)

            if let uiImage = pickedPreviewImage {
                ZStack(alignment: .topTrailing) {
                    Color.clear
                        .frame(maxWidth: .infinity)
                        .frame(height: 160)
                        .overlay(
                            Image(uiImage: uiImage)
                                .resizable()
                                .scaledToFill()
                        )
                        .clipped()
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    Button {
                        pickedImageData = nil
                        pickedPreviewImage = nil
                        pickedPhotoItem = nil
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundColor(.white)
                            .background(Circle().fill(Color.black.opacity(0.65)))
                    }
                    .padding(8)
                }
            }

            HStack {
                PhotosPicker(selection: $pickedPhotoItem, matching: .images, photoLibrary: .shared()) {
                    Label("Thêm ảnh", systemImage: "photo")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.primary)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .background(AppPalette.primarySoft)
                        .clipShape(Capsule())
                }
                .disabled(vm.isPosting)

                Spacer()

                Button {
                    Task {
                        let ok = await vm.publishEntry(
                            groupId: group.id,
                            content: draftText,
                            imageData: pickedImageData,
                            using: engineManager
                        )
                        if ok {
                            draftText = ""
                            pickedImageData = nil
                            pickedPreviewImage = nil
                            pickedPhotoItem = nil
                        }
                    }
                } label: {
                    HStack(spacing: 6) {
                        if vm.isPosting {
                            MeyinLoadingView(tint: .white)
                        }
                        Text(vm.isPosting ? "Đang đăng..." : "Đăng bài")
                    }
                    .font(.caption.weight(.bold))
                    .foregroundColor(.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 8)
                    .background(canPostEntry ? AppPalette.primary : AppPalette.primary.opacity(0.4))
                    .clipShape(Capsule())
                }
                .disabled(!canPostEntry)
            }
        }
        .solidCard(cornerRadius: 16, padding: 14)
    }

    private var canPostEntry: Bool {
        !vm.isPosting && (!draftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || pickedImageData != nil)
    }

    private func groupEntryCard(_ entry: GroupFeedEntryRecord) -> some View {
        let authorName = entry.authorDisplayName.isEmpty ? entry.authorUsername : entry.authorDisplayName
        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                AvatarCircleView(avatarUrl: entry.authorAvatarUrl, displayName: authorName, size: 38)
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 5) {
                        Text(authorName)
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)
                        if entry.authorIsVerifiedRealUser {
                            VerifiedRealUserStarBadge(compact: true)
                        }
                    }
                    Text("@\(entry.authorUsername) · \(VietnameseTimeFormatter.relative(from: entry.createdAt))")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                }
                Spacer()
            }

            if !entry.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Text(entry.content)
                    .font(.body)
                    .foregroundColor(AppPalette.textPrimary)
            }

            if let videoUrl = entry.videoUrl, !videoUrl.isEmpty {
                FeedVideoPlayerView(
                    videoPath: videoUrl,
                    thumbnailUrl: entry.videoThumbnailUrl,
                    height: 220
                )
            } else if let firstImage = entry.imageUrls.first {
                ProtectedAsyncImage(urlOrPath: firstImage, contentMode: .fill)
                    .frame(maxWidth: .infinity)
                    .frame(height: 220)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            }

            Divider()

            Button {
                HapticFeedback.light()
                activeEntryForComments = entry
            } label: {
                Label("Bình luận (\(entry.commentsCount))", systemImage: "bubble.right")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(AppPalette.textSecondary)
            }
            .buttonStyle(.plain)
        }
        .solidCard(cornerRadius: 16, padding: 14)
    }
}

// MARK: - Group Entry Comments Sheet

private struct GroupEntryCommentsSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let groupId: String
    let entry: GroupFeedEntryRecord

    @State private var comments: [PostCommentRecord] = []
    @State private var isLoading: Bool = false
    @State private var isSending: Bool = false
    @State private var draft: String = ""
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if isLoading && comments.isEmpty {
                    ProgressView("Đang tải bình luận...")
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if comments.isEmpty {
                    Text("Chưa có bình luận nào cho bài viết nhóm này.")
                        .font(.footnote)
                        .foregroundColor(AppPalette.textSecondary)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    ScrollView {
                        LazyVStack(alignment: .leading, spacing: 10) {
                            ForEach(comments, id: \.id) { c in
                                let name = c.authorDisplayName.isEmpty ? c.authorUsername : c.authorDisplayName
                                HStack(alignment: .top, spacing: 10) {
                                    AvatarCircleView(avatarUrl: c.authorAvatarUrl, displayName: name, size: 32)
                                    VStack(alignment: .leading, spacing: 3) {
                                        HStack(spacing: 4) {
                                            Text(name)
                                                .font(.caption.weight(.bold))
                                                .foregroundColor(AppPalette.textPrimary)
                                            if c.authorIsVerifiedRealUser {
                                                VerifiedRealUserStarBadge(compact: true)
                                            }
                                        }
                                        Text(c.content)
                                            .font(.subheadline)
                                            .foregroundColor(AppPalette.textPrimary)
                                        Text(VietnameseTimeFormatter.relative(from: c.createdAt))
                                            .font(.caption2)
                                            .foregroundColor(AppPalette.textSecondary)
                                    }
                                    .padding(10)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .background(AppPalette.surface)
                                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                }
                            }
                        }
                        .padding(14)
                    }
                }

                if let errorMessage {
                    Text(errorMessage)
                        .font(.caption)
                        .foregroundColor(AppPalette.danger)
                        .padding(.horizontal, 14)
                }

                Divider()
                HStack(spacing: 10) {
                    TextField("Viết bình luận...", text: $draft)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .background(AppPalette.surface)
                        .clipShape(Capsule())
                    Button {
                        Task { await send() }
                    } label: {
                        Image(systemName: "paperplane.fill")
                            .foregroundColor(.white)
                            .frame(width: 38, height: 38)
                            .background(draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isSending ? AppPalette.primary.opacity(0.4) : AppPalette.primary)
                            .clipShape(Circle())
                    }
                    .disabled(draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isSending)
                }
                .padding(12)
                .background(AppPalette.canvas)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Bình luận nhóm")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
            .task {
                await load()
            }
        }
    }

    private func load() async {
        guard let engine = engineManager.engine else { return }
        isLoading = true
        defer { isLoading = false }
        do {
            comments = try await engine.fetchGroupEntryComments(groupId: groupId, entryId: entry.id)
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
        }
    }

    private func send() async {
        guard let engine = engineManager.engine, !isSending else { return }
        let trimmed = draft.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        isSending = true
        defer { isSending = false }
        do {
            let created = try await engine.createGroupEntryComment(
                groupId: groupId,
                entryId: entry.id,
                content: trimmed
            )
            comments.append(created)
            draft = ""
            HapticFeedback.success()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}

// MARK: - Create Community Group Sheet

private struct CreateCommunityGroupSheet: View {
    @Environment(\.dismiss) private var dismiss

    let onCreate: (String, String) async throws -> Void

    @State private var name: String = ""
    @State private var descriptionText: String = ""
    @State private var isSubmitting: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                VStack(alignment: .leading, spacing: 10) {
                    Text("Tên nhóm cộng đồng")
                        .font(.caption.weight(.medium))
                        .foregroundColor(AppPalette.textSecondary)
                    TextField("Nhập tên nhóm", text: $name)
                        .padding(12)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                    Text("Mô tả ngắn")
                        .font(.caption.weight(.medium))
                        .foregroundColor(AppPalette.textSecondary)
                    TextField("Giới thiệu về nhóm...", text: $descriptionText, axis: .vertical)
                        .lineLimit(2...4)
                        .padding(12)
                        .background(AppPalette.surfaceElevated)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .solidCard()

                if let errorMessage {
                    Text(errorMessage)
                        .font(.caption)
                        .foregroundColor(AppPalette.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }

                Button {
                    Task { await submit() }
                } label: {
                    HStack {
                        if isSubmitting {
                            MeyinLoadingView(tint: .white)
                        }
                        Text(isSubmitting ? "Đang tạo..." : "Tạo nhóm cộng đồng")
                    }
                }
                .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSubmitting || name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
                .disabled(isSubmitting || name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

                Spacer()
            }
            .padding(20)
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Tạo nhóm mới")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                        .disabled(isSubmitting)
                }
            }
        }
    }

    private func submit() async {
        guard !isSubmitting else { return }
        isSubmitting = true
        errorMessage = nil
        defer { isSubmitting = false }
        do {
            try await onCreate(name, descriptionText)
            HapticFeedback.success()
            dismiss()
        } catch {
            errorMessage = EngineManager.formatCoreError(error)
            HapticFeedback.error()
        }
    }
}

// MARK: - Join Group by Invite Code Sheet

private struct JoinGroupByInviteSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let onJoined: (GroupSummaryRecord) -> Void

    @State private var inviteInput: String = ""
    @State private var isJoining: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 16) {
                Text("Nhập mã mời hoặc link nhóm để tham gia ngay.")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)

                TextField("Mã mời nhóm...", text: $inviteInput)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .padding(12)
                    .background(AppPalette.surfaceElevated)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                if let errorMessage, !errorMessage.isEmpty {
                    Text(errorMessage)
                        .font(.caption)
                        .foregroundColor(AppPalette.danger)
                }

                Button {
                    Task { await join() }
                } label: {
                    Text(isJoining ? "Đang tham gia..." : "Tham gia nhóm")
                }
                .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isJoining || inviteInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
                .disabled(isJoining || inviteInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

                Spacer()
            }
            .padding(20)
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Tham gia bằng mã mời")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                }
            }
        }
        .presentationDetents([.height(260)])
    }

    private func join() async {
        guard let engine = engineManager.engine, !isJoining else { return }
        isJoining = true
        errorMessage = nil
        defer { isJoining = false }
        let clean = inviteInput.trimmingCharacters(in: .whitespacesAndNewlines)
            .components(separatedBy: "/").last ?? inviteInput.trimmingCharacters(in: .whitespacesAndNewlines)
        do {
            let joined = try await engine.joinGroupByInvite(rawCodeOrLink: clean)
            HapticFeedback.success()
            onJoined(joined)
            dismiss()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}

// MARK: - Group Members & Invite Friends Sheet

private struct GroupMembersSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss

    let group: GroupSummaryRecord

    @State private var members: [GroupMemberRecord] = []
    @State private var friends: [FriendLocationInfo] = []
    @State private var invitedUserIds: Set<String> = []
    @State private var isLoading: Bool = false

    var body: some View {
        NavigationStack {
            List {
                Section("Mã mời nhóm") {
                    HStack {
                        Text(group.inviteCode)
                            .font(.subheadline.monospaced().bold())
                            .foregroundColor(AppPalette.primary)
                        Spacer()
                        Button("Sao chép") {
                            UIPasteboard.general.string = "soullink://group/\(group.inviteCode)"
                            HapticFeedback.success()
                        }
                        .font(.caption.weight(.bold))
                    }
                }

                Section("Thành viên (\(members.count))") {
                    if isLoading && members.isEmpty {
                        ProgressView("Đang tải...")
                    } else {
                        ForEach(members, id: \.userId) { member in
                            HStack(spacing: 10) {
                                AvatarCircleView(avatarUrl: member.avatarUrl, displayName: member.displayName, size: 36)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(member.displayName.isEmpty ? member.username : member.displayName)
                                        .font(.subheadline.weight(.semibold))
                                    Text("@\(member.username) · \(member.role)")
                                        .font(.caption2)
                                        .foregroundColor(AppPalette.textSecondary)
                                }
                            }
                        }
                    }
                }

                let existingIds = Set(members.map { $0.userId.lowercased() })
                let inviteCandidates = friends.filter { !existingIds.contains($0.userId.lowercased()) }
                if !inviteCandidates.isEmpty {
                    Section("Mời bạn bè vào nhóm") {
                        ForEach(inviteCandidates, id: \.userId) { friend in
                            let already = invitedUserIds.contains(friend.userId)
                            HStack(spacing: 10) {
                                AvatarCircleView(avatarUrl: friend.avatarUrl, displayName: friend.displayName, size: 36)
                                Text(friend.displayName.isEmpty ? friend.username : friend.displayName)
                                    .font(.subheadline.weight(.semibold))
                                Spacer()
                                Button(already ? "Đã mời" : "Mời") {
                                    Task { await invite(friend.userId) }
                                }
                                .font(.caption.weight(.bold))
                                .foregroundColor(already ? AppPalette.textSecondary : AppPalette.primary)
                                .disabled(already)
                            }
                        }
                    }
                }
            }
            .navigationTitle("Thành viên nhóm")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
            .task {
                await loadData()
            }
        }
    }

    private func loadData() async {
        guard let engine = engineManager.engine else { return }
        isLoading = true
        defer { isLoading = false }
        members = (try? await engine.fetchGroupMembers(groupId: group.id)) ?? []
        friends = await engine.getFriendsByArea(areaFilter: nil)
    }

    private func invite(_ userId: String) async {
        guard let engine = engineManager.engine else { return }
        if (try? await engine.inviteGroupMember(groupId: group.id, usernameOrId: userId)) != nil {
            invitedUserIds.insert(userId)
            HapticFeedback.success()
        }
    }
}
