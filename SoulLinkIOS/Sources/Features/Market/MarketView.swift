import PhotosUI
import SwiftUI
import UIKit

// MARK: - DoZ Marketplace Models

struct MarketCategoryOption: Identifiable, Hashable {
    let id: String
    let label: String

    static let allOptions: [MarketCategoryOption] = [
        MarketCategoryOption(id: "all", label: "Tất cả"),
        MarketCategoryOption(id: "tech", label: "Đồ công nghệ"),
        MarketCategoryOption(id: "fashion", label: "Thời trang"),
        MarketCategoryOption(id: "home", label: "Đồ gia dụng"),
        MarketCategoryOption(id: "other", label: "Khác"),
    ]

    static func displayLabel(for raw: String) -> String {
        switch raw.lowercased() {
        case "tech": return "Đồ công nghệ"
        case "fashion": return "Thời trang"
        case "home": return "Đồ gia dụng"
        case "other": return "Khác"
        default: return "Tổng hợp"
        }
    }

    static func conditionLabel(for raw: String) -> String {
        switch raw.lowercased() {
        case "new": return "Mới 100%"
        case "like_new": return "Như mới"
        default: return "Đã sử dụng"
        }
    }

    private static let vndFormatterLock = NSLock()
    private static let vndFormatter: NumberFormatter = {
        let formatter = NumberFormatter()
        formatter.numberStyle = .decimal
        formatter.groupingSeparator = "."
        return formatter
    }()

    static func formatVndPrice(_ price: Int64) -> String {
        if price <= 0 { return "Miễn phí / Thỏa thuận" }
        vndFormatterLock.lock()
        let formatted = vndFormatter.string(from: NSNumber(value: price)) ?? "\(price)"
        vndFormatterLock.unlock()
        return "\(formatted) đ"
    }
}

struct MarketSellerModel: Equatable, Hashable {
    let id: String
    let username: String
    let displayName: String
    let avatarUrl: String?
    let isVerified: Bool
    let sellerTier: String
    let shopName: String?
    var sellerRatingAvg: Double
    var sellerRatingCount: Int
}

struct MarketItemModel: Identifiable, Equatable, Hashable {
    let id: String
    let sellerId: String
    let title: String
    let description: String
    let price: Int64
    let category: String
    let conditionStatus: String
    let locationText: String?
    let mediaUrls: [String]
    var status: String
    let createdAt: String
    let updatedAt: String
    var seller: MarketSellerModel
    let isMine: Bool
}

struct SellerReviewModel: Identifiable, Equatable {
    let id: String
    let sellerId: String
    let reviewerId: String
    let reviewerUsername: String
    let reviewerDisplayName: String
    let reviewerAvatarUrl: String?
    let reviewerIsVerified: Bool
    let itemId: String?
    let rating: Int
    let comment: String?
    let createdAt: String
}

struct SellerReviewsSummaryModel: Equatable {
    let sellerId: String
    let sellerRatingAvg: Double
    let sellerRatingCount: Int
    let reviews: [SellerReviewModel]
}

// MARK: - MarketViewModel (iOS 16.0 ObservableObject)

@MainActor
final class MarketViewModel: ObservableObject {
    @Published var items: [MarketItemModel] = []
    @Published var myItems: [MarketItemModel] = []
    @Published var isLoading: Bool = false
    @Published var errorMessage: String?

    func fetchItems(
        search: String,
        category: String,
        mine: Bool,
        using engineManager: EngineManager
    ) async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        var queryItems: [URLQueryItem] = [
            URLQueryItem(name: "limit", value: "30"),
            URLQueryItem(name: "offset", value: "0"),
        ]
        if mine {
            queryItems.append(URLQueryItem(name: "mine", value: "true"))
        }
        let cleanSearch = search.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleanSearch.isEmpty {
            queryItems.append(URLQueryItem(name: "search", value: cleanSearch))
        }
        let cleanCat = category.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleanCat.isEmpty && cleanCat.lowercased() != "all" {
            queryItems.append(URLQueryItem(name: "category", value: cleanCat))
        }

        let path = EngineManager.buildApiPath("/api/v1/market/items", queryItems: queryItems)
        do {
            let root = try await engineManager.sendSignedJsonRequest(method: "GET", path: path)
            let myUserId = engineManager.currentProfile?.id ?? ""
            let arr = root["data"] as? [[String: Any]] ?? []
            let parsed = arr.compactMap { Self.parseMarketItem($0, myUserId: myUserId) }
            if mine {
                self.myItems = parsed
            } else {
                self.items = parsed
            }
        } catch {
            self.errorMessage = EngineManager.formatCoreError(error)
        }
    }

    func fetchItemDetail(itemId: String, using engineManager: EngineManager) async -> MarketItemModel? {
        do {
            let root = try await engineManager.sendSignedJsonRequest(
                method: "GET",
                path: "/api/v1/market/items/\(itemId)"
            )
            guard let obj = root["data"] as? [String: Any] else { return nil }
            let myUserId = engineManager.currentProfile?.id ?? ""
            return Self.parseMarketItem(obj, myUserId: myUserId)
        } catch {
            return nil
        }
    }

    func createItem(
        title: String,
        description: String,
        price: Int64,
        category: String,
        conditionStatus: String,
        locationText: String,
        imagesData: [Data],
        using engineManager: EngineManager
    ) async throws -> MarketItemModel {
        guard let engine = engineManager.engine else {
            throw SoulLinkError.Network(reason: "Rust Core chưa khởi tạo.")
        }

        var uploadedUrls: [String] = []
        for rawData in imagesData.prefix(5) {
            let compressed = LocalMediaProcessor.compressImageForUpload(data: rawData) ?? rawData
            let url = try await engine.uploadMarketImageBytes(imageBytes: compressed)
            if !url.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                uploadedUrls.append(url)
            }
        }

        var payload: [String: Any] = [
            "title": title.trimmingCharacters(in: .whitespacesAndNewlines),
            "description": description.trimmingCharacters(in: .whitespacesAndNewlines),
            "price": price,
            "category": category,
            "condition_status": conditionStatus,
            "media_urls": uploadedUrls,
        ]
        let cleanLoc = locationText.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleanLoc.isEmpty {
            payload["location_text"] = cleanLoc
        }

        let root = try await engineManager.sendSignedJsonRequest(
            method: "POST",
            path: "/api/v1/market/items",
            jsonObject: payload
        )
        guard let obj = root["data"] as? [String: Any],
              let created = Self.parseMarketItem(obj, myUserId: engineManager.currentProfile?.id ?? "") else {
            throw SoulLinkError.Api(code: "ERR_MARKET_CREATE", detail: "Dữ liệu sản phẩm trả về không hợp lệ.")
        }

        self.items.removeAll { $0.id == created.id }
        self.items.insert(created, at: 0)
        self.myItems.removeAll { $0.id == created.id }
        self.myItems.insert(created, at: 0)
        return created
    }

    func updateItemStatus(
        itemId: String,
        nextStatus: String,
        using engineManager: EngineManager
    ) async throws -> MarketItemModel {
        let root = try await engineManager.sendSignedJsonRequest(
            method: "PATCH",
            path: "/api/v1/market/items/\(itemId)/status",
            jsonObject: ["status": nextStatus]
        )
        guard let obj = root["data"] as? [String: Any],
              let updated = Self.parseMarketItem(obj, myUserId: engineManager.currentProfile?.id ?? "") else {
            throw SoulLinkError.Api(code: "ERR_MARKET_STATUS", detail: "Không thể cập nhật trạng thái tin đăng.")
        }

        if updated.status == "active" {
            self.items = self.items.map { $0.id == itemId ? updated : $0 }
        } else {
            self.items.removeAll { $0.id == itemId }
        }
        self.myItems = self.myItems.map { $0.id == itemId ? updated : $0 }
        return updated
    }

    func deleteItem(itemId: String, using engineManager: EngineManager) async throws {
        _ = try await engineManager.sendSignedJsonRequest(
            method: "DELETE",
            path: "/api/v1/market/items/\(itemId)"
        )
        self.items.removeAll { $0.id == itemId }
        self.myItems.removeAll { $0.id == itemId }
    }

    func fetchSellerReviews(
        sellerId: String,
        using engineManager: EngineManager
    ) async throws -> SellerReviewsSummaryModel {
        let root = try await engineManager.sendSignedJsonRequest(
            method: "GET",
            path: "/api/v1/market/sellers/\(sellerId)/reviews"
        )
        let data = root["data"] as? [String: Any] ?? [:]
        return Self.parseReviewsSummary(data, fallbackSellerId: sellerId)
    }

    func submitSellerReview(
        sellerId: String,
        itemId: String?,
        rating: Int,
        comment: String?,
        using engineManager: EngineManager
    ) async throws -> SellerReviewsSummaryModel {
        var payload: [String: Any] = [
            "rating": max(1, min(5, rating)),
        ]
        if let itemId, !itemId.isEmpty {
            payload["item_id"] = itemId
        }
        if let comment, !comment.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            payload["comment"] = comment.trimmingCharacters(in: .whitespacesAndNewlines)
        }

        let root = try await engineManager.sendSignedJsonRequest(
            method: "POST",
            path: "/api/v1/market/sellers/\(sellerId)/reviews",
            jsonObject: payload
        )
        let data = root["data"] as? [String: Any] ?? [:]
        let summary = Self.parseReviewsSummary(data, fallbackSellerId: sellerId)

        self.items = self.items.map { item in
            guard item.seller.id == sellerId else { return item }
            var copy = item
            copy.seller.sellerRatingAvg = summary.sellerRatingAvg
            copy.seller.sellerRatingCount = summary.sellerRatingCount
            return copy
        }
        return summary
    }

    func sendProductInquiry(item: MarketItemModel, using engineManager: EngineManager) async {
        guard let engine = engineManager.engine else { return }
        let myId = engineManager.currentProfile?.id ?? ""
        guard item.seller.id.caseInsensitiveCompare(myId) != .orderedSame else { return }

        let payloadDict: [String: Any] = [
            "item_id": item.id,
            "title": item.title,
            "price": item.price,
            "thumbnail_url": item.mediaUrls.first ?? "",
            "note": "Chào bạn, mình quan tâm sản phẩm \"\(item.title)\" trên Meyin.",
        ]
        let contentStr: String
        if let data = try? JSONSerialization.data(withJSONObject: payloadDict, options: []),
           let json = String(data: data, encoding: .utf8) {
            contentStr = json
        } else {
            contentStr = "Chào bạn, mình quan tâm sản phẩm \(item.title)."
        }

        _ = try? await engine.sendDirectMessage(
            peerId: item.seller.id,
            messageType: "PRODUCT_INQUIRY",
            content: contentStr,
            imageUrls: [],
            videoUrl: nil,
            videoThumbnailMediaId: nil,
            replyToId: nil,
            replyPreview: nil
        )
    }

    // MARK: - JSON Parsing

    static func parseMarketItem(_ obj: [String: Any], myUserId: String) -> MarketItemModel? {
        guard let id = nonEmptyString(obj["id"]) else { return nil }
        let sellerObj = obj["seller"] as? [String: Any] ?? [:]
        let sellerId = nonEmptyString(obj["seller_id"]) ?? nonEmptyString(sellerObj["id"]) ?? ""

        let rawMedia = obj["media_urls"] as? [Any] ?? []
        let mediaUrls = rawMedia.compactMap { ($0 as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }

        let ratingAvgRaw = (sellerObj["seller_rating_avg"] as? NSNumber)?.doubleValue ?? 0.0
        let ratingAvg = ratingAvgRaw.isFinite ? ratingAvgRaw : 0.0
        let ratingCount = (sellerObj["seller_rating_count"] as? NSNumber)?.intValue ?? 0

        let seller = MarketSellerModel(
            id: nonEmptyString(sellerObj["id"]) ?? sellerId,
            username: nonEmptyString(sellerObj["username"]) ?? "",
            displayName: nonEmptyString(sellerObj["display_name"]) ?? "",
            avatarUrl: nonEmptyString(sellerObj["avatar_url"]),
            isVerified: (sellerObj["is_verified"] as? Bool) ?? false,
            sellerTier: nonEmptyString(sellerObj["seller_tier"]) ?? "personal",
            shopName: nonEmptyString(sellerObj["shop_name"]),
            sellerRatingAvg: ratingAvg,
            sellerRatingCount: ratingCount
        )

        let isMineFlag = (obj["is_mine"] as? Bool) ?? false
        let isMine = isMineFlag || (!myUserId.isEmpty && sellerId.caseInsensitiveCompare(myUserId) == .orderedSame)

        return MarketItemModel(
            id: id,
            sellerId: sellerId,
            title: (obj["title"] as? String) ?? "",
            description: (obj["description"] as? String) ?? "",
            price: (obj["price"] as? NSNumber)?.int64Value ?? 0,
            category: nonEmptyString(obj["category"]) ?? "other",
            conditionStatus: nonEmptyString(obj["condition_status"]) ?? "used",
            locationText: nonEmptyString(obj["location_text"]),
            mediaUrls: mediaUrls,
            status: nonEmptyString(obj["status"]) ?? "active",
            createdAt: nonEmptyString(obj["created_at"]) ?? "",
            updatedAt: nonEmptyString(obj["updated_at"]) ?? "",
            seller: seller,
            isMine: isMine
        )
    }

    private static func parseReviewsSummary(_ obj: [String: Any], fallbackSellerId: String) -> SellerReviewsSummaryModel {
        let rawReviews = obj["reviews"] as? [[String: Any]] ?? []
        let reviews: [SellerReviewModel] = rawReviews.compactMap { r in
            guard let id = nonEmptyString(r["id"]) else { return nil }
            let rating = max(1, min(5, (r["rating"] as? NSNumber)?.intValue ?? 5))
            return SellerReviewModel(
                id: id,
                sellerId: nonEmptyString(r["seller_id"]) ?? fallbackSellerId,
                reviewerId: nonEmptyString(r["reviewer_id"]) ?? "",
                reviewerUsername: nonEmptyString(r["reviewer_username"]) ?? "",
                reviewerDisplayName: nonEmptyString(r["reviewer_display_name"]) ?? "",
                reviewerAvatarUrl: nonEmptyString(r["reviewer_avatar_url"]),
                reviewerIsVerified: (r["reviewer_is_verified"] as? Bool) ?? false,
                itemId: nonEmptyString(r["item_id"]),
                rating: rating,
                comment: nonEmptyString(r["comment"]),
                createdAt: nonEmptyString(r["created_at"]) ?? ""
            )
        }
        let avgRaw = (obj["seller_rating_avg"] as? NSNumber)?.doubleValue ?? 0.0
        let avg = avgRaw.isFinite ? avgRaw : 0.0
        let count = (obj["seller_rating_count"] as? NSNumber)?.intValue ?? reviews.count
        return SellerReviewsSummaryModel(
            sellerId: nonEmptyString(obj["seller_id"]) ?? fallbackSellerId,
            sellerRatingAvg: avg,
            sellerRatingCount: count,
            reviews: reviews
        )
    }

    private static func nonEmptyString(_ raw: Any?) -> String? {
        guard let str = raw as? String else { return nil }
        let trimmed = str.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }
}

// MARK: - MarketView

struct MarketView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @EnvironmentObject private var layoutMetrics: DeviceLayoutMetrics
    @StateObject private var vm = MarketViewModel()

    let onNavigateToCccdVerification: () -> Void

    @State private var searchQuery: String = ""
    @State private var selectedCategory: String = "all"
    @State private var showMineOnly: Bool = false
    @State private var showCreateSheet: Bool = false
    @State private var showNeedCccdAlert: Bool = false
    @State private var selectedItem: MarketItemModel?
    @State private var activeChatTarget: ChatConversationTarget?
    @State private var debounceTask: Task<Void, Never>?

    private var columns: [GridItem] {
        [
            GridItem(.flexible(), spacing: layoutMetrics.gridSpacing),
            GridItem(.flexible(), spacing: layoutMetrics.gridSpacing),
        ]
    }

    private var displayedItems: [MarketItemModel] {
        showMineOnly ? vm.myItems : vm.items
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                headerControls
                searchBar
                categoryChipsRow

                if let errorMessage = vm.errorMessage, !errorMessage.isEmpty {
                    HStack(spacing: 10) {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .foregroundColor(AppPalette.danger)
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundColor(AppPalette.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        Button("Thử lại") {
                            Task { await reload() }
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.danger)
                    }
                    .padding(12)
                    .background(AppPalette.dangerSoft)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                if vm.isLoading && displayedItems.isEmpty {
                    VStack(spacing: 12) {
                        MeyinLoadingView()
                        Text("Đang tải sản phẩm DoZ Marketplace...")
                            .font(.footnote)
                            .foregroundColor(AppPalette.textSecondary)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 48)
                    .solidCard()
                } else if displayedItems.isEmpty {
                    emptyStateCard
                } else {
                    LazyVGrid(columns: columns, spacing: layoutMetrics.gridSpacing) {
                        ForEach(displayedItems) { item in
                            Button {
                                HapticFeedback.light()
                                selectedItem = item
                            } label: {
                                marketProductCard(item)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(.horizontal, layoutMetrics.horizontalPadding)
            .padding(.top, 12)
            .padding(.bottom, layoutMetrics.bottomTabBarClearance)
            .frame(maxWidth: .infinity)
        }
        .background(AppPalette.background.ignoresSafeArea())
        .refreshable {
            await reload()
        }
        .task {
            if displayedItems.isEmpty {
                await reload()
            }
        }
        .onChange(of: selectedCategory) { _ in
            Task { await reload() }
        }
        .onChange(of: showMineOnly) { _ in
            Task { await reload() }
        }
        .onChange(of: searchQuery) { _ in
            debounceTask?.cancel()
            debounceTask = Task {
                try? await Task.sleep(nanoseconds: 320_000_000)
                guard !Task.isCancelled else { return }
                await reload()
            }
        }
        .sheet(isPresented: $showCreateSheet) {
            CreateMarketItemSheet(
                vm: vm,
                onCreated: {
                    showCreateSheet = false
                    Task { await reload() }
                }
            )
            .environmentObject(engineManager)
        }
        .navigationDestination(isPresented: Binding(
            get: { selectedItem != nil },
            set: { if !$0 { selectedItem = nil } }
        )) {
            if let item = selectedItem {
                MarketItemDetailView(
                    initialItem: item,
                    vm: vm,
                    onMessageSeller: { chosen in
                        selectedItem = nil
                        Task {
                            await vm.sendProductInquiry(item: chosen, using: engineManager)
                            activeChatTarget = ChatConversationTarget(
                                kind: .direct,
                                targetId: chosen.seller.id,
                                title: chosen.seller.displayName.isEmpty ? chosen.seller.username : chosen.seller.displayName,
                                subtitle: "@\(chosen.seller.username)",
                                avatarUrl: chosen.seller.avatarUrl,
                                isOnline: false,
                                isVerified: chosen.seller.isVerified
                            )
                        }
                    },
                    onDeleted: {
                        selectedItem = nil
                    }
                )
                .environmentObject(engineManager)
                .environmentObject(layoutMetrics)
                .toolbar(.visible, for: .navigationBar)
                .toolbar(.hidden, for: .tabBar)
            }
        }
        .navigationDestination(isPresented: Binding(
            get: { activeChatTarget != nil },
            set: { if !$0 { activeChatTarget = nil } }
        )) {
            if let target = activeChatTarget {
                ChatThreadView(target: target)
                    .environmentObject(engineManager)
                    .environmentObject(layoutMetrics)
                    .toolbar(.visible, for: .navigationBar)
                    .toolbar(.hidden, for: .tabBar)
            }
        }
        .alert("Yêu cầu xác thực CCCD", isPresented: $showNeedCccdAlert) {
            Button("Để sau", role: .cancel) {}
            Button("Xác thực CCCD ngay") {
                onNavigateToCccdVerification()
            }
        } message: {
            Text("Để chống lừa đảo và xây dựng chợ cộng đồng uy tín, bạn cần xác thực CCCD (Người dùng thực) trước khi đăng bán sản phẩm. Bạn vẫn có thể xem và hỏi mua hàng bình thường.")
        }
    }

    private var headerControls: some View {
        HStack(spacing: layoutMetrics.isCompact ? 6 : 8) {
            HStack(spacing: 5) {
                Image(systemName: "storefront.fill")
                    .font(layoutMetrics.isCompact ? .subheadline : .body)
                    .foregroundColor(AppPalette.primary)
                Text("DoZ Market")
                    .font(layoutMetrics.isCompact ? .subheadline.weight(.bold) : .headline.bold())
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
            .frame(minWidth: 0, alignment: .leading)

            Spacer(minLength: 4)

            Button {
                HapticFeedback.light()
                showMineOnly.toggle()
            } label: {
                Text(showMineOnly ? "Của tôi" : "Tất cả")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(showMineOnly ? .white : AppPalette.textPrimary)
                    .lineLimit(1)
                    .padding(.horizontal, layoutMetrics.isCompact ? 8 : 10)
                    .padding(.vertical, 6)
                    .background(showMineOnly ? AppPalette.secondary : AppPalette.surface)
                    .clipShape(Capsule())
                    .overlay(
                        Capsule()
                            .stroke(AppPalette.border.opacity(0.45), lineWidth: 0.75)
                    )
            }
            .fixedSize(horizontal: true, vertical: false)

            Button {
                HapticFeedback.light()
                if engineManager.currentProfile?.isVerifiedRealUser == true {
                    showCreateSheet = true
                } else {
                    showNeedCccdAlert = true
                }
            } label: {
                Label("Đăng bán", systemImage: "plus")
                    .font(.caption.weight(.bold))
                    .foregroundColor(.white)
                    .lineLimit(1)
                    .padding(.horizontal, layoutMetrics.isCompact ? 10 : 12)
                    .padding(.vertical, 7)
                    .background(AppPalette.primary)
                    .clipShape(Capsule())
            }
            .fixedSize(horizontal: true, vertical: false)
        }
    }

    private var searchBar: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .foregroundColor(AppPalette.textSecondary)
            TextField("Tìm kiếm sản phẩm, khu vực...", text: $searchQuery)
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
    }

    private var categoryChipsRow: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(MarketCategoryOption.allOptions) { cat in
                    let isSelected = selectedCategory == cat.id
                    Button {
                        HapticFeedback.light()
                        selectedCategory = cat.id
                    } label: {
                        Text(cat.label)
                            .font(.caption.weight(.semibold))
                            .foregroundColor(isSelected ? .white : AppPalette.textPrimary)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 7)
                            .background(isSelected ? AppPalette.primary : AppPalette.surface)
                            .clipShape(Capsule())
                            .overlay(
                                Capsule()
                                    .stroke(isSelected ? AppPalette.primary : AppPalette.border.opacity(0.45), lineWidth: 0.75)
                            )
                    }
                }
            }
        }
    }

    private func marketProductCard(_ item: MarketItemModel) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            ZStack(alignment: .topLeading) {
                if let thumb = item.mediaUrls.first {
                    ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                        .frame(maxWidth: .infinity)
                        .frame(height: 150)
                        .clipped()
                } else {
                    ZStack {
                        AppPalette.surfaceElevated
                        Image(systemName: "storefront")
                            .font(.title2)
                            .foregroundColor(AppPalette.textSecondary)
                    }
                    .frame(maxWidth: .infinity)
                    .frame(height: 150)
                }

                if item.status.lowercased() == "sold" {
                    Text("Đã bán")
                        .font(.caption2.weight(.bold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(Color.black.opacity(0.75))
                        .clipShape(Capsule())
                        .padding(8)
                }
            }

            VStack(alignment: .leading, spacing: 5) {
                Text(item.title)
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(AppPalette.textPrimary)
                    .lineLimit(2)

                Text(MarketCategoryOption.formatVndPrice(item.price))
                    .font(.subheadline.weight(.bold))
                    .foregroundColor(AppPalette.primary)
                    .lineLimit(1)

                if let loc = item.locationText, !loc.isEmpty {
                    Label(loc, systemImage: "mappin.and.ellipse")
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                }

                HStack(spacing: 4) {
                    Text(item.seller.displayName.isEmpty ? "@\(item.seller.username)" : item.seller.displayName)
                        .font(.caption2)
                        .foregroundColor(AppPalette.textSecondary)
                        .lineLimit(1)
                    if item.seller.isVerified {
                        VerifiedRealUserStarBadge(compact: true)
                    }
                    if item.seller.sellerTier.lowercased() == "pro" {
                        Image(systemName: "storefront.fill")
                            .font(.caption2)
                            .foregroundColor(AppPalette.warning)
                    }
                }

                if item.seller.sellerRatingCount > 0 {
                    HStack(spacing: 3) {
                        Image(systemName: "star.fill")
                            .font(.caption2)
                            .foregroundColor(AppPalette.warning)
                        Text(String(format: "%.1f (%d)", item.seller.sellerRatingAvg, item.seller.sellerRatingCount))
                            .font(.caption2.weight(.medium))
                            .foregroundColor(AppPalette.textSecondary)
                    }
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
        VStack(spacing: 10) {
            Image(systemName: "storefront.fill")
                .font(.system(size: 36))
                .foregroundColor(AppPalette.primary)
            Text(showMineOnly ? "Bạn chưa đăng bán sản phẩm nào" : "Chưa có sản phẩm phù hợp")
                .font(.headline)
                .foregroundColor(AppPalette.textPrimary)
            Text("Bấm \"+ Đăng bán\" để chia sẻ món đồ đầu tiên của bạn lên cộng đồng.")
                .font(.caption)
                .foregroundColor(AppPalette.textSecondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 28)
        .solidCard()
    }

    private func reload() async {
        await vm.fetchItems(
            search: searchQuery,
            category: selectedCategory,
            mine: showMineOnly,
            using: engineManager
        )
    }
}

// MARK: - MarketItemDetailView

private struct MarketItemDetailView: View {
    @EnvironmentObject private var engineManager: EngineManager
    @ObservedObject var vm: MarketViewModel

    let initialItem: MarketItemModel
    let onMessageSeller: (MarketItemModel) -> Void
    let onDeleted: () -> Void

    @State private var item: MarketItemModel
    @State private var reviewsSummary: SellerReviewsSummaryModel?
    @State private var showReviewsSheet: Bool = false
    @State private var showRateSheet: Bool = false
    @State private var showDeleteConfirm: Bool = false
    @State private var isBusyAction: Bool = false
    @State private var actionError: String?

    init(
        initialItem: MarketItemModel,
        vm: MarketViewModel,
        onMessageSeller: @escaping (MarketItemModel) -> Void,
        onDeleted: @escaping () -> Void
    ) {
        self.initialItem = initialItem
        self.vm = vm
        self.onMessageSeller = onMessageSeller
        self.onDeleted = onDeleted
        _item = State(initialValue: initialItem)
    }

    private var ratingAvg: Double {
        reviewsSummary?.sellerRatingAvg ?? item.seller.sellerRatingAvg
    }

    private var ratingCount: Int {
        reviewsSummary?.sellerRatingCount ?? item.seller.sellerRatingCount
    }

    var body: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    if !item.mediaUrls.isEmpty {
                        TabView {
                            ForEach(item.mediaUrls, id: \.self) { url in
                                ProtectedAsyncImage(urlOrPath: url, contentMode: .fill)
                                    .frame(maxWidth: .infinity)
                                    .frame(height: 290)
                                    .clipped()
                            }
                        }
                        .frame(height: 290)
                        .tabViewStyle(.page(indexDisplayMode: .automatic))
                        .background(AppPalette.surfaceElevated)
                    }

                    VStack(alignment: .leading, spacing: 12) {
                        Text(MarketCategoryOption.formatVndPrice(item.price))
                            .font(.title2.bold())
                            .foregroundColor(AppPalette.primary)

                        Text(item.title)
                            .font(.title3.bold())
                            .foregroundColor(AppPalette.textPrimary)

                        HStack(spacing: 8) {
                            pillBadge(MarketCategoryOption.displayLabel(for: item.category), tint: AppPalette.secondary)
                            pillBadge(MarketCategoryOption.conditionLabel(for: item.conditionStatus), tint: AppPalette.primary)
                            if item.status.lowercased() == "sold" {
                                pillBadge("Đã bán", tint: AppPalette.danger)
                            }
                        }

                        if let loc = item.locationText, !loc.isEmpty {
                            Label(loc, systemImage: "mappin.and.ellipse")
                                .font(.subheadline)
                                .foregroundColor(AppPalette.textSecondary)
                        }

                        sellerSummaryCard

                        VStack(alignment: .leading, spacing: 8) {
                            Text("Mô tả chi tiết")
                                .font(.subheadline.weight(.bold))
                                .foregroundColor(AppPalette.textPrimary)
                            Text(item.description.isEmpty ? "Người bán chưa thêm mô tả chi tiết." : item.description)
                                .font(.body)
                                .foregroundColor(AppPalette.textPrimary)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .solidCard()
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 16)
                }
            }

            Divider()
            bottomActionBar
        }
        .background(AppPalette.background.ignoresSafeArea())
        .navigationTitle("Chi tiết sản phẩm")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            if let fresh = await vm.fetchItemDetail(itemId: item.id, using: engineManager) {
                self.item = fresh
            }
            if let summary = try? await vm.fetchSellerReviews(sellerId: item.seller.id, using: engineManager) {
                self.reviewsSummary = summary
            }
        }
        .sheet(isPresented: $showReviewsSheet) {
            SellerReviewsListSheet(
                sellerName: item.seller.displayName.isEmpty ? item.seller.username : item.seller.displayName,
                ratingAvg: ratingAvg,
                ratingCount: ratingCount,
                reviews: reviewsSummary?.reviews ?? []
            )
        }
        .sheet(isPresented: $showRateSheet) {
            RateSellerSheet(
                sellerName: item.seller.displayName.isEmpty ? item.seller.username : item.seller.displayName,
                onSubmit: { stars, comment in
                    let summary = try await vm.submitSellerReview(
                        sellerId: item.seller.id,
                        itemId: item.id,
                        rating: stars,
                        comment: comment,
                        using: engineManager
                    )
                    self.reviewsSummary = summary
                    self.item.seller.sellerRatingAvg = summary.sellerRatingAvg
                    self.item.seller.sellerRatingCount = summary.sellerRatingCount
                }
            )
        }
        .alert("Xóa tin đăng này?", isPresented: $showDeleteConfirm) {
            Button("Hủy", role: .cancel) {}
            Button("Xóa tin", role: .destructive) {
                Task { await deleteThisItem() }
            }
        } message: {
            Text("Tin đăng sẽ bị gỡ vĩnh viễn khỏi DoZ Marketplace.")
        }
    }

    private var sellerSummaryCard: some View {
        Button {
            HapticFeedback.light()
            showReviewsSheet = true
        } label: {
            HStack(spacing: 12) {
                AvatarCircleView(
                    avatarUrl: item.seller.avatarUrl,
                    displayName: item.seller.displayName.isEmpty ? item.seller.username : item.seller.displayName,
                    size: 46
                )
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 5) {
                        Text(item.seller.displayName.isEmpty ? item.seller.username : item.seller.displayName)
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(AppPalette.textPrimary)
                        if item.seller.isVerified {
                            VerifiedRealUserStarBadge(compact: false)
                        }
                        if item.seller.sellerTier.lowercased() == "pro" {
                            Text("Bán chuyên")
                                .font(.caption2.weight(.bold))
                                .foregroundColor(AppPalette.warning)
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(AppPalette.warningSoft)
                                .clipShape(Capsule())
                        }
                    }
                    if let shopName = item.seller.shopName, !shopName.isEmpty {
                        Text("Shop: \(shopName)")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(AppPalette.primary)
                    }
                    HStack(spacing: 4) {
                        Text("@\(item.seller.username)")
                            .font(.caption)
                            .foregroundColor(AppPalette.textSecondary)
                        Text("·")
                            .foregroundColor(AppPalette.textSecondary)
                        Image(systemName: "star.fill")
                            .font(.caption)
                            .foregroundColor(AppPalette.warning)
                        Text(
                            ratingCount > 0
                                ? String(format: "%.1f (%d đánh giá)", ratingAvg, ratingCount)
                                : "Chưa có đánh giá"
                        )
                        .font(.caption.weight(.semibold))
                        .foregroundColor(AppPalette.textPrimary)
                    }
                }
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.caption)
                    .foregroundColor(AppPalette.textSecondary)
            }
            .solidCard(cornerRadius: 16, padding: 14)
        }
        .buttonStyle(.plain)
    }

    private var bottomActionBar: some View {
        VStack(spacing: 8) {
            if let actionError, !actionError.isEmpty {
                Text(actionError)
                    .font(.caption)
                    .foregroundColor(AppPalette.danger)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }

            if item.isMine {
                HStack(spacing: 10) {
                    Button {
                        Task { await toggleSoldStatus() }
                    } label: {
                        Label(
                            item.status.lowercased() == "sold" ? "Mở bán lại" : "Đánh dấu đã bán",
                            systemImage: "checkmark.circle.fill"
                        )
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isBusyAction))
                    .disabled(isBusyAction)

                    Button(role: .destructive) {
                        showDeleteConfirm = true
                    } label: {
                        Image(systemName: "trash.fill")
                            .foregroundColor(AppPalette.danger)
                            .frame(width: 50, height: 50)
                            .background(AppPalette.dangerSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .disabled(isBusyAction)
                }
            } else {
                HStack(spacing: 10) {
                    Button {
                        HapticFeedback.light()
                        showRateSheet = true
                    } label: {
                        Label("Đánh giá", systemImage: "star.fill")
                    }
                    .buttonStyle(SolidSecondaryButtonStyle())

                    Button {
                        HapticFeedback.light()
                        onMessageSeller(item)
                    } label: {
                        Label(
                            item.status.lowercased() == "sold" ? "Đã bán" : "Hỏi mua",
                            systemImage: "bubble.left.fill"
                        )
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: item.status.lowercased() != "active"))
                    .disabled(item.status.lowercased() != "active")
                }
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .background(AppPalette.canvas)
    }

    private func pillBadge(_ text: String, tint: Color) -> some View {
        Text(text)
            .font(.caption.weight(.semibold))
            .foregroundColor(tint)
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(tint.opacity(0.14))
            .clipShape(Capsule())
    }

    private func toggleSoldStatus() async {
        guard !isBusyAction else { return }
        isBusyAction = true
        actionError = nil
        defer { isBusyAction = false }

        let next = item.status.lowercased() == "sold" ? "active" : "sold"
        do {
            let updated = try await vm.updateItemStatus(itemId: item.id, nextStatus: next, using: engineManager)
            self.item = updated
            HapticFeedback.success()
        } catch {
            HapticFeedback.error()
            actionError = EngineManager.formatCoreError(error)
        }
    }

    private func deleteThisItem() async {
        guard !isBusyAction else { return }
        isBusyAction = true
        actionError = nil
        defer { isBusyAction = false }

        do {
            try await vm.deleteItem(itemId: item.id, using: engineManager)
            HapticFeedback.success()
            onDeleted()
        } catch {
            HapticFeedback.error()
            actionError = EngineManager.formatCoreError(error)
        }
    }
}

// MARK: - Seller Reviews & Rate Seller Sheets

private struct SellerReviewsListSheet: View {
    @Environment(\.dismiss) private var dismiss

    let sellerName: String
    let ratingAvg: Double
    let ratingCount: Int
    let reviews: [SellerReviewModel]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Đánh giá \(sellerName)")
                            .font(.headline)
                            .foregroundColor(AppPalette.textPrimary)
                        Text(
                            ratingCount > 0
                                ? String(format: "⭐ %.1f / 5.0 · %d lượt đánh giá", ratingAvg, ratingCount)
                                : "Chưa có đánh giá nào"
                        )
                        .font(.subheadline)
                        .foregroundColor(AppPalette.textSecondary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .solidCard()

                    if reviews.isEmpty {
                        Text("Người bán này chưa có nhận xét nào.")
                            .font(.footnote)
                            .foregroundColor(AppPalette.textSecondary)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 28)
                            .solidCard()
                    } else {
                        ForEach(reviews) { rev in
                            VStack(alignment: .leading, spacing: 8) {
                                HStack {
                                    Text(rev.reviewerDisplayName.isEmpty ? "@\(rev.reviewerUsername)" : rev.reviewerDisplayName)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundColor(AppPalette.textPrimary)
                                    if rev.reviewerIsVerified {
                                        VerifiedRealUserStarBadge(compact: true)
                                    }
                                    Spacer()
                                    HStack(spacing: 2) {
                                        ForEach(1...5, id: \.self) { idx in
                                            Image(systemName: idx <= rev.rating ? "star.fill" : "star")
                                                .font(.caption)
                                                .foregroundColor(AppPalette.warning)
                                        }
                                    }
                                }
                                if let comment = rev.comment, !comment.isEmpty {
                                    Text(comment)
                                        .font(.footnote)
                                        .foregroundColor(AppPalette.textPrimary)
                                }
                            }
                            .solidCard(cornerRadius: 14, padding: 12)
                        }
                    }
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Đánh giá người bán")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                }
            }
        }
    }
}

private struct RateSellerSheet: View {
    @Environment(\.dismiss) private var dismiss

    let sellerName: String
    let onSubmit: (_ rating: Int, _ comment: String?) async throws -> Void

    @State private var selectedStars: Int = 5
    @State private var commentText: String = ""
    @State private var isSubmitting: Bool = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    VStack(spacing: 12) {
                        Text("Mức độ hài lòng với \(sellerName)")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(AppPalette.textPrimary)

                        HStack(spacing: 12) {
                            ForEach(1...5, id: \.self) { star in
                                Button {
                                    HapticFeedback.light()
                                    selectedStars = star
                                } label: {
                                    Image(systemName: star <= selectedStars ? "star.fill" : "star")
                                        .font(.title)
                                        .foregroundColor(AppPalette.warning)
                                }
                                .disabled(isSubmitting)
                            }
                        }

                        TextField("Nhận xét ngắn (tùy chọn)...", text: $commentText, axis: .vertical)
                            .lineLimit(3...6)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .solidCard()

                    if let errorMessage, !errorMessage.isEmpty {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundColor(AppPalette.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .background(AppPalette.dangerSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    Button {
                        Task { await submit() }
                    } label: {
                        HStack(spacing: 8) {
                            if isSubmitting {
                                MeyinLoadingView()
                                    .progressViewStyle(CircularProgressViewStyle(tint: .white))
                            }
                            Text(isSubmitting ? "Đang gửi..." : "Gửi đánh giá")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: isSubmitting))
                    .disabled(isSubmitting)
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Đánh giá người bán")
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
            let trimmed = commentText.trimmingCharacters(in: .whitespacesAndNewlines)
            try await onSubmit(selectedStars, trimmed.isEmpty ? nil : trimmed)
            HapticFeedback.success()
            dismiss()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}

// MARK: - CreateMarketItemSheet

private struct CreateMarketItemSheet: View {
    @EnvironmentObject private var engineManager: EngineManager
    @Environment(\.dismiss) private var dismiss
    @ObservedObject var vm: MarketViewModel

    let onCreated: () -> Void

    @State private var title: String = ""
    @State private var priceDigits: String = ""
    @State private var category: String = "tech"
    @State private var conditionStatus: String = "like_new"
    @State private var locationText: String = ""
    @State private var descriptionText: String = ""
    private struct PickedMarketImage: Identifiable {
        let id = UUID()
        let data: Data
        let thumbnail: UIImage
    }

    @State private var pickedPhotoItems: [PhotosPickerItem] = []
    @State private var pickedImages: [PickedMarketImage] = []
    @State private var isSubmitting: Bool = false
    @State private var errorMessage: String?

    private var canSubmit: Bool {
        !isSubmitting && !title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text("Ảnh sản phẩm (\(pickedImages.count)/5)")
                                .font(.subheadline.weight(.semibold))
                                .foregroundColor(AppPalette.textPrimary)
                            Spacer()
                            PhotosPicker(
                                selection: $pickedPhotoItems,
                                maxSelectionCount: 5,
                                matching: .images
                            ) {
                                Label("Chọn ảnh", systemImage: "photo.badge.plus")
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(AppPalette.primary)
                            }
                            .disabled(isSubmitting)
                        }

                        if !pickedImages.isEmpty {
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    ForEach(pickedImages) { item in
                                        ZStack(alignment: .topTrailing) {
                                            Image(uiImage: item.thumbnail)
                                                .resizable()
                                                .scaledToFill()
                                                .frame(width: 76, height: 76)
                                                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                                            Button {
                                                pickedImages.removeAll { $0.id == item.id }
                                            } label: {
                                                Image(systemName: "xmark.circle.fill")
                                                    .font(.caption)
                                                    .foregroundColor(.white)
                                                    .background(Color.black.opacity(0.65).clipShape(Circle()))
                                            }
                                            .padding(3)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    .solidCard()

                    VStack(alignment: .leading, spacing: 10) {
                        TextField("Tên sản phẩm *", text: $title)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        TextField("Giá bán (VNĐ, để 0 nếu thỏa thuận)", text: $priceDigits)
                            .keyboardType(.numberPad)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .onChange(of: priceDigits) { val in
                                let filtered = String(val.filter { $0.isNumber }.prefix(12))
                                if filtered != val {
                                    priceDigits = filtered
                                }
                            }

                        if let parsed = Int64(priceDigits) {
                            Text(MarketCategoryOption.formatVndPrice(parsed))
                                .font(.caption.weight(.semibold))
                                .foregroundColor(AppPalette.primary)
                        }

                        Picker("Danh mục", selection: $category) {
                            ForEach(MarketCategoryOption.allOptions.filter { $0.id != "all" }) { opt in
                                Text(opt.label).tag(opt.id)
                            }
                        }
                        .pickerStyle(.menu)

                        Picker("Tình trạng", selection: $conditionStatus) {
                            Text("Mới 100%").tag("new")
                            Text("Như mới").tag("like_new")
                            Text("Đã sử dụng").tag("used")
                        }
                        .pickerStyle(.segmented)

                        TextField("Khu vực (VD: Cầu Giấy, Hà Nội)", text: $locationText)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        TextField("Mô tả chi tiết tình trạng, phụ kiện...", text: $descriptionText, axis: .vertical)
                            .lineLimit(3...6)
                            .padding(12)
                            .background(AppPalette.surfaceElevated)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .solidCard()

                    if let errorMessage, !errorMessage.isEmpty {
                        Text(errorMessage)
                            .font(.caption)
                            .foregroundColor(AppPalette.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(12)
                            .background(AppPalette.dangerSoft)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }

                    Button {
                        Task { await publishListing() }
                    } label: {
                        HStack(spacing: 8) {
                            if isSubmitting {
                                MeyinLoadingView()
                                    .progressViewStyle(CircularProgressViewStyle(tint: .white))
                            }
                            Text(isSubmitting ? "Đang đăng bán..." : "Đăng bán ngay")
                        }
                    }
                    .buttonStyle(SolidPrimaryButtonStyle(isDisabled: !canSubmit))
                    .disabled(!canSubmit)
                }
                .padding(16)
            }
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle("Đăng bán sản phẩm")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { dismiss() }
                        .disabled(isSubmitting)
                }
            }
            .onChange(of: pickedPhotoItems) { newItems in
                Task { await loadPickedImages(newItems) }
            }
        }
    }

    private func loadPickedImages(_ items: [PhotosPickerItem]) async {
        var loaded: [PickedMarketImage] = []
        for item in items.prefix(5) {
            if let data = try? await item.loadTransferable(type: Data.self) {
                let thumb = await Task.detached(priority: .userInitiated) {
                    UIImage(data: data)
                }.value
                if let thumb {
                    loaded.append(PickedMarketImage(data: data, thumbnail: thumb))
                }
            }
        }
        pickedImages = loaded
    }

    private func publishListing() async {
        guard canSubmit else { return }
        isSubmitting = true
        errorMessage = nil
        defer { isSubmitting = false }

        do {
            let price = Int64(priceDigits) ?? 0
            _ = try await vm.createItem(
                title: title,
                description: descriptionText,
                price: price,
                category: category,
                conditionStatus: conditionStatus,
                locationText: locationText,
                imagesData: pickedImages.map(\.data),
                using: engineManager
            )
            HapticFeedback.success()
            onCreated()
        } catch {
            HapticFeedback.error()
            errorMessage = EngineManager.formatCoreError(error)
        }
    }
}
