import AVFoundation
import AVKit
import CryptoKit
import ImageIO
import SwiftUI
import UIKit
import UniformTypeIdentifiers

// MARK: - Verified Real User Star Badge

/// Sky-blue star icon (#38BDF8) for CCCD-verified users ("Người dùng thực").
struct VerifiedRealUserStarBadge: View {
    var compact: Bool = false

    private static let skyBlue = Color(red: 0.22, green: 0.74, blue: 0.97)

    var body: some View {
        Image(systemName: "star.fill")
            .font(.system(size: compact ? 12 : 14, weight: .semibold))
            .foregroundColor(Self.skyBlue)
            .accessibilityLabel("Người dùng thực")
    }
}

// MARK: - Feed Reaction Kinds

enum FeedReactionKind: String, CaseIterable, Identifiable {
    case heart
    case like
    case haha
    case wow
    case sad
    case angry

    var id: String { rawValue }

    var emoji: String {
        switch self {
        case .heart: return "❤️"
        case .like: return "👍"
        case .haha: return "😂"
        case .wow: return "😮"
        case .sad: return "😢"
        case .angry: return "😡"
        }
    }

    var label: String {
        switch self {
        case .heart: return "Tim"
        case .like: return "Thích"
        case .haha: return "Haha"
        case .wow: return "Wow"
        case .sad: return "Buồn"
        case .angry: return "Phẫn nộ"
        }
    }

    var tintColor: Color {
        switch self {
        case .heart: return AppPalette.primary
        case .like: return Color(red: 0.14, green: 0.49, blue: 0.95)
        case .haha: return Color(red: 0.92, green: 0.65, blue: 0.10)
        case .wow: return Color(red: 0.92, green: 0.56, blue: 0.12)
        case .sad: return Color(red: 0.33, green: 0.55, blue: 0.88)
        case .angry: return AppPalette.danger
        }
    }

    static func from(key: String?) -> FeedReactionKind? {
        guard let clean = key?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased(),
              !clean.isEmpty else {
            return nil
        }
        if clean == "love" { return .heart }
        return FeedReactionKind(rawValue: clean)
    }
}

// MARK: - Vietnamese Relative Timestamp Formatter

enum VietnameseTimeFormatter {
    private static let isoWithFractional: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f
    }()

    private static let isoBasic: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime]
        return f
    }()

    private static let dateFormatterLock = NSLock()
    private static let shortDateFormatter: DateFormatter = {
        let df = DateFormatter()
        df.dateFormat = "dd/MM/yyyy"
        df.locale = Locale(identifier: "vi_VN")
        return df
    }()

    static func parseDate(_ raw: String) -> Date? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        dateFormatterLock.lock()
        defer { dateFormatterLock.unlock() }
        return isoWithFractional.date(from: trimmed) ?? isoBasic.date(from: trimmed)
    }

    static func relative(from isoString: String) -> String {
        guard let date = parseDate(isoString) else { return "" }
        return relative(from: date)
    }

    static func relative(fromEpochMs epochMs: Int64) -> String {
        guard epochMs > 0 else { return "" }
        let date = Date(timeIntervalSince1970: Double(epochMs) / 1000.0)
        return relative(from: date)
    }

    static func relative(from date: Date) -> String {
        let seconds = max(0, Int(Date().timeIntervalSince(date)))
        if seconds < 45 {
            return "Vừa xong"
        }
        let minutes = seconds / 60
        if minutes < 60 {
            return "\(minutes) phút trước"
        }
        let hours = minutes / 60
        if hours < 24 {
            return "\(hours) giờ trước"
        }
        let days = hours / 24
        if days < 7 {
            return "\(days) ngày trước"
        }
        dateFormatterLock.lock()
        defer { dateFormatterLock.unlock() }
        return shortDateFormatter.string(from: date)
    }
}

// MARK: - In-Memory & Disk Media Cache

final class ImageMemoryCache: @unchecked Sendable {
    static let shared = ImageMemoryCache()

    private let cache: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.countLimit = 80
        c.totalCostLimit = 36 * 1024 * 1024 // ~36 MB cap to keep total app RAM well under 150 MB
        return c
    }()

    private init() {}

    func image(for key: String) -> UIImage? {
        cache.object(forKey: key as NSString)
    }

    func store(_ image: UIImage, for key: String) {
        let cost = Int(image.size.width * image.size.height * image.scale * image.scale * 4)
        cache.setObject(image, forKey: key as NSString, cost: max(1, cost))
    }

    func clearMemoryOnly() {
        cache.removeAllObjects()
    }

    func clearAll() {
        cache.removeAllObjects()
        MediaDiskCache.shared.clearAll()
    }
}

/// Persistent local cache for authenticated remote images (`Caches/DoffZuckMediaCache/images`, max 512 MB)
/// and downloaded MP4/MOV videos (`Caches/DoffZuckVideoCache`, max 1.5 GB -> prune to ~1.2 GB).
/// Total disk ceiling = 2.0 GB (2048 MB), excluded from iCloud backup.
final class MediaDiskCache: @unchecked Sendable {
    static let shared = MediaDiskCache()

    static let maxVideoCacheBytes: Int64 = 1_536 * 1024 * 1024 // 1.5 GB (1536 MB)
    static let targetVideoCacheBytesAfterPrune: Int64 = 1_228 * 1024 * 1024 // ~1.2 GB (1228 MB)
    static let maxImageCacheBytes: Int64 = 512 * 1024 * 1024 // 512 MB (0.5 GB)
    static let targetImageCacheBytesAfterPrune: Int64 = 410 * 1024 * 1024 // ~410 MB (80%)

    private let fileManager = FileManager.default
    private let ioQueue = DispatchQueue(label: "com.doffzuck.ios.media-disk-cache", qos: .utility)

    let imagesDirectory: URL
    let videosDirectory: URL

    private init() {
        let cachesRoot = fileManager.urls(for: .cachesDirectory, in: .userDomainMask).first
            ?? fileManager.temporaryDirectory
        self.imagesDirectory = cachesRoot
            .appendingPathComponent("DoffZuckMediaCache", isDirectory: true)
            .appendingPathComponent("images", isDirectory: true)
        self.videosDirectory = cachesRoot
            .appendingPathComponent("DoffZuckVideoCache", isDirectory: true)

        ensureDirectoriesExist()
    }

    func ensureDirectoriesExist() {
        try? fileManager.createDirectory(at: imagesDirectory, withIntermediateDirectories: true)
        try? fileManager.createDirectory(at: videosDirectory, withIntermediateDirectories: true)
        markExcludedFromBackup(imagesDirectory)
        markExcludedFromBackup(videosDirectory)
    }

    private func markExcludedFromBackup(_ directory: URL) {
        var mutableUrl = directory
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? mutableUrl.setResourceValues(values)
    }

    private static let ephemeralQueryParams: Set<String> = [
        "sig", "signature", "token", "access_token", "auth", "hmac", "nonce",
        "expires", "exp", "expire", "ts", "t", "_t", "cb", "policy", "key-pair-id",
        "x-amz-signature", "x-amz-date", "x-amz-expires", "x-amz-credential",
        "x-amz-security-token", "x-amz-algorithm", "x-amz-signedheaders",
        "x-goog-signature", "x-goog-date", "x-goog-expires", "x-goog-credential",
        "x-goog-algorithm", "x-goog-signedheaders",
        "sv", "se", "st", "sp", "sr", "skoid", "sktid", "skt", "ske", "sks", "skv"
    ]

    /// Strips only temporary signature / expiry query parameters & fragments
    /// while preserving functional query params (e.g. `?id=1` vs `?id=2`).
    func canonicalCacheKey(for rawKey: String) -> String {
        let trimmed = rawKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard var components = URLComponents(string: trimmed) else {
            return trimmed
        }
        if let items = components.queryItems, !items.isEmpty {
            let kept = items
                .filter { !Self.ephemeralQueryParams.contains($0.name.lowercased()) }
                .sorted { lhs, rhs in
                    if lhs.name != rhs.name { return lhs.name < rhs.name }
                    return (lhs.value ?? "") < (rhs.value ?? "")
                }
            components.queryItems = kept.isEmpty ? nil : kept
        }
        components.fragment = nil
        return components.string ?? trimmed
    }

    func cacheHash(for key: String) -> String {
        let normalized = canonicalCacheKey(for: key)
        let digest = SHA256.hash(data: Data(normalized.utf8))
        return digest.map { String(format: "%02x", $0) }.joined()
    }

    private func touchAccessDate(at url: URL) {
        let now = Date()
        ioQueue.async { [fileManager] in
            try? fileManager.setAttributes([.modificationDate: now], ofItemAtPath: url.path)
        }
    }

    func imageFileUrl(for key: String) -> URL {
        imagesDirectory.appendingPathComponent("\(cacheHash(for: key)).img")
    }

    func loadImageData(for key: String) -> Data? {
        let url = imageFileUrl(for: key)
        guard fileManager.fileExists(atPath: url.path) else { return nil }
        touchAccessDate(at: url)
        return try? Data(contentsOf: url)
    }

    func storeImageData(_ data: Data, for key: String) {
        guard !data.isEmpty else { return }
        let url = imageFileUrl(for: key)
        ioQueue.async { [weak self, fileManager, imagesDirectory] in
            if !fileManager.fileExists(atPath: imagesDirectory.path) {
                try? fileManager.createDirectory(at: imagesDirectory, withIntermediateDirectories: true)
            }
            try? data.write(to: url, options: .atomic)
            self?.pruneImagesIfNeeded()
        }
    }

    func videoFileUrl(for key: String, fileExtension: String = "mp4") -> URL {
        let cleanExt = fileExtension.trimmingCharacters(in: CharacterSet(charactersIn: ".")).lowercased()
        let ext = (cleanExt == "mov" || cleanExt == "m4v" || cleanExt == "mp4") ? cleanExt : "mp4"
        return videosDirectory.appendingPathComponent("\(cacheHash(for: key)).\(ext)")
    }

    func existingVideoFileUrl(for key: String) -> URL? {
        for ext in ["mp4", "mov", "m4v"] {
            let candidate = videoFileUrl(for: key, fileExtension: ext)
            if let attrs = try? fileManager.attributesOfItem(atPath: candidate.path),
               let size = attrs[.size] as? NSNumber,
               size.int64Value > 1024 {
                touchAccessDate(at: candidate)
                return candidate
            }
        }
        return nil
    }

    func pruneVideosIfNeeded(
        maxBytes: Int64 = MediaDiskCache.maxVideoCacheBytes,
        targetBytes: Int64 = MediaDiskCache.targetVideoCacheBytesAfterPrune
    ) {
        pruneDirectoryIfNeeded(directory: videosDirectory, maxBytes: maxBytes, targetBytes: targetBytes)
    }

    func pruneImagesIfNeeded(
        maxBytes: Int64 = MediaDiskCache.maxImageCacheBytes,
        targetBytes: Int64 = MediaDiskCache.targetImageCacheBytesAfterPrune
    ) {
        pruneDirectoryIfNeeded(directory: imagesDirectory, maxBytes: maxBytes, targetBytes: targetBytes)
    }

    private func pruneDirectoryIfNeeded(directory: URL, maxBytes: Int64, targetBytes: Int64) {
        ioQueue.async { [fileManager] in
            guard let files = try? fileManager.contentsOfDirectory(
                at: directory,
                includingPropertiesForKeys: [.fileSizeKey, .contentAccessDateKey, .contentModificationDateKey],
                options: [.skipsHiddenFiles]
            ) else { return }

            var entries: [(url: URL, size: Int64, lastUsed: Date)] = []
            var totalSize: Int64 = 0
            for url in files {
                let vals = try? url.resourceValues(forKeys: [.fileSizeKey, .contentAccessDateKey, .contentModificationDateKey])
                let size = Int64(vals?.fileSize ?? 0)
                let accessDate = vals?.contentAccessDate ?? .distantPast
                let modDate = vals?.contentModificationDate ?? .distantPast
                let lastUsed = max(accessDate, modDate)
                entries.append((url, size, lastUsed))
                totalSize += size
            }
            guard totalSize > maxBytes else { return }
            let sorted = entries.sorted { $0.lastUsed < $1.lastUsed }
            var current = totalSize
            let floorBytes = max(0, min(targetBytes, maxBytes))
            for item in sorted {
                guard current > floorBytes else { break }
                try? fileManager.removeItem(at: item.url)
                current -= item.size
            }
        }
    }

    func clearImagesSync() {
        ioQueue.sync { [weak self, fileManager, imagesDirectory] in
            try? fileManager.removeItem(at: imagesDirectory)
            try? fileManager.createDirectory(at: imagesDirectory, withIntermediateDirectories: true)
            self?.markExcludedFromBackup(imagesDirectory)
        }
    }

    func clearVideosSync() {
        ioQueue.sync { [weak self, fileManager, videosDirectory] in
            try? fileManager.removeItem(at: videosDirectory)
            try? fileManager.createDirectory(at: videosDirectory, withIntermediateDirectories: true)
            self?.markExcludedFromBackup(videosDirectory)
        }
    }

    func clearAll() {
        ioQueue.async { [weak self, fileManager, imagesDirectory, videosDirectory] in
            try? fileManager.removeItem(at: imagesDirectory)
            try? fileManager.removeItem(at: videosDirectory)
            try? fileManager.createDirectory(at: imagesDirectory, withIntermediateDirectories: true)
            try? fileManager.createDirectory(at: videosDirectory, withIntermediateDirectories: true)
            self?.markExcludedFromBackup(imagesDirectory)
            self?.markExcludedFromBackup(videosDirectory)
        }
    }
}

// MARK: - Authenticated Image Pipeline (URLSession + Disk/RAM Cache + Rust E2EE Decryption)

enum AuthenticatedImageFetcher {
    private static let session: URLSession = {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 22
        config.timeoutIntervalForResource = 45
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        return URLSession(configuration: config)
    }()

    private static let inFlightRequests = InFlightImageRequests()

    private actor InFlightImageRequests {
        private var tasks: [String: Task<UIImage?, Never>] = [:]

        func value(for key: String, operation: @escaping @Sendable () async -> UIImage?) async -> UIImage? {
            if let existing = tasks[key] {
                return await existing.value
            }
            let task = Task<UIImage?, Never> {
                await operation()
            }
            tasks[key] = task
            let result = await task.value
            tasks[key] = nil
            return result
        }
    }

    /// Resolves server-relative paths (`/uploads/...`, `/api/v1/...`), decrypts E2EE cached media via Rust Core,
    /// or downloads with `Authorization: Bearer <token>` + `X-Device-Id` + Zero-Trust HMAC headers.
    static func loadImage(
        rawPathOrUrl: String,
        engineManager: EngineManager
    ) async -> UIImage? {
        let trimmed = rawPathOrUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        let normalizedUrlString = await MainActor.run {
            normalizeUrlOrMediaKey(trimmed, engineManager: engineManager)
        }
        let cacheKey = normalizedUrlString.isEmpty ? trimmed : normalizedUrlString

        if let cached = ImageMemoryCache.shared.image(for: cacheKey) {
            return cached
        }

        let canonicalKey = MediaDiskCache.shared.canonicalCacheKey(for: cacheKey)
        return await inFlightRequests.value(for: canonicalKey) {
            if let cached = ImageMemoryCache.shared.image(for: cacheKey) {
                return cached
            }

            // 1. Local file:// URI
            if trimmed.hasPrefix("file://"), let fileUrl = URL(string: trimmed) {
                if let data = try? Data(contentsOf: fileUrl), let img = decodeImage(from: data) {
                    ImageMemoryCache.shared.store(img, for: cacheKey)
                    return img
                }
            }

            // 2. Local disk cache
            if let diskData = MediaDiskCache.shared.loadImageData(for: cacheKey),
               let diskImage = decodeImage(from: diskData) {
                ImageMemoryCache.shared.store(diskImage, for: cacheKey)
                return diskImage
            }

            let engine = await MainActor.run { engineManager.engine }

            // 3. Rust Core local E2EE encrypted media cache (mirrors Android's EncryptedMediaFetcher)
            if let engine, !trimmed.hasPrefix("http://"), !trimmed.hasPrefix("https://"), !trimmed.hasPrefix("/") {
                if engine.hasCachedMedia(mediaId: trimmed) {
                    if let decrypted = try? await engine.decryptAndDownsampleImage(
                        mediaId: trimmed,
                        targetWidth: 1080,
                        targetHeight: 1080
                    ), let img = decodeImage(from: decrypted) {
                        ImageMemoryCache.shared.store(img, for: cacheKey)
                        return img
                    }
                }
            }

            // 4. Authenticated URLSession fetch with Bearer token + X-Device-Id + Zero-Trust headers
            if let data = await fetchViaAuthenticatedURLSession(trimmed: trimmed, engineManager: engineManager),
               let img = decodeImage(from: data) {
                MediaDiskCache.shared.storeImageData(data, for: cacheKey)
                ImageMemoryCache.shared.store(img, for: cacheKey)
                return img
            }

            // 5. Fallback via Rust Core protected fetcher (handles E2EE/encrypted envelopes & Rust TLS/clock retry)
            if let engine {
                if let bytes = try? await engine.fetchProtectedMediaBytes(pathOrUrl: trimmed),
                   let img = decodeImage(from: bytes) {
                    MediaDiskCache.shared.storeImageData(bytes, for: cacheKey)
                    ImageMemoryCache.shared.store(img, for: cacheKey)
                    return img
                }
                if let bytes = try? await engine.fetchExternalOrProtectedBytes(urlOrPath: trimmed),
                   let img = decodeImage(from: bytes) {
                    MediaDiskCache.shared.storeImageData(bytes, for: cacheKey)
                    ImageMemoryCache.shared.store(img, for: cacheKey)
                    return img
                }
                // Final E2EE mediaId decryption attempt in case Rust Core populated encrypted cache
                if engine.hasCachedMedia(mediaId: trimmed),
                   let decrypted = try? await engine.decryptAndDownsampleImage(
                       mediaId: trimmed,
                       targetWidth: 1080,
                       targetHeight: 1080
                   ), let img = decodeImage(from: decrypted) {
                    ImageMemoryCache.shared.store(img, for: cacheKey)
                    return img
                }
            }

            return nil
        }
    }

    @MainActor
    private static func normalizeUrlOrMediaKey(_ trimmed: String, engineManager: EngineManager) -> String {
        if trimmed.hasPrefix("http://") || trimmed.hasPrefix("https://") || trimmed.hasPrefix("file://") {
            return trimmed
        }
        if trimmed.hasPrefix("/") || trimmed.hasPrefix("uploads/") || trimmed.hasPrefix("api/") || trimmed.hasPrefix("media/") {
            return engineManager.resolveServerUrl(trimmed)
        }
        if let engine = engineManager.engine, engine.hasCachedMedia(mediaId: trimmed) {
            return "e2ee://\(trimmed)"
        }
        return engineManager.resolveServerUrl(trimmed)
    }

    private static func fetchViaAuthenticatedURLSession(
        trimmed: String,
        engineManager: EngineManager
    ) async -> Data? {
        var didRefreshToken = false
        var didResyncClock = false

        for _ in 0..<3 {
            let reqSpec = await MainActor.run {
                engineManager.buildMediaRequestHeaders(for: trimmed)
            }
            guard let reqSpec else { return nil }

            var request = URLRequest(url: reqSpec.url)
            request.httpMethod = "GET"
            request.timeoutInterval = 22
            for (k, v) in reqSpec.headers {
                request.setValue(v, forHTTPHeaderField: k)
            }

            do {
                let (data, response) = try await session.data(for: request)
                guard let http = response as? HTTPURLResponse else {
                    return data.isEmpty ? nil : data
                }
                if (200...299).contains(http.statusCode), !data.isEmpty {
                    return data
                }

                if http.statusCode == 401 && reqSpec.isBackend {
                    let bodyText = String(data: data, encoding: .utf8) ?? ""
                    let isClockError = bodyText.contains("ERR_TIMESTAMP_EXPIRED") || bodyText.contains("ERR_REQUEST_EXPIRED")
                    if isClockError && !didResyncClock {
                        didResyncClock = true
                        if (try? await engineManager.syncServerClockCoalesced()) != nil {
                            continue
                        }
                    } else if !didRefreshToken {
                        didRefreshToken = true
                        if (try? await engineManager.refreshSessionTokenCoalesced()) != nil {
                            continue
                        }
                    }
                }
                return nil
            } catch {
                return nil
            }
        }
        return nil
    }

    private static func decodeImage(from data: Data, maxPixelSize: CGFloat = 1280) -> UIImage? {
        guard !data.isEmpty else { return nil }
        let sourceOptions: [CFString: Any] = [kCGImageSourceShouldCache: false]
        if let source = CGImageSourceCreateWithData(data as CFData, sourceOptions as CFDictionary) {
            let thumbnailOptions: [CFString: Any] = [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceShouldCacheImmediately: true,
                kCGImageSourceCreateThumbnailWithTransform: true,
                kCGImageSourceThumbnailMaxPixelSize: maxPixelSize
            ]
            if let cgImage = CGImageSourceCreateThumbnailAtIndex(source, 0, thumbnailOptions as CFDictionary) {
                return UIImage(cgImage: cgImage)
            }
        }
        return UIImage(data: data)
    }
}

/// Unified authenticated image view replacing SwiftUI's unauthenticated `AsyncImage` across the entire app
/// (avatars, covers, 24h stories, feed posts, chat messages, marketplace, and couple memories).
struct ProtectedAsyncImage: View {
    @EnvironmentObject private var engineManager: EngineManager

    let urlOrPath: String?
    var contentMode: ContentMode = .fill

    @State private var loadedImage: UIImage?
    @State private var isLoading: Bool = false
    @State private var failedToLoad: Bool = false
    @State private var retryNonce: Int = 0

    private var cleanedPath: String {
        (urlOrPath ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    var body: some View {
        Group {
            if cleanedPath.isEmpty {
                placeholderView
            } else if let loadedImage {
                renderedImage(Image(uiImage: loadedImage))
            } else if failedToLoad {
                placeholderView
                    .contentShape(Rectangle())
                    .onTapGesture {
                        retryNonce += 1
                    }
            } else {
                ZStack {
                    AppPalette.surfaceElevated
                    MeyinLoadingView()
                        .scaleEffect(0.75)
                }
            }
        }
        .task(id: "\(cleanedPath)#\(retryNonce)") {
            await performLoad()
        }
    }

    @ViewBuilder
    private func renderedImage(_ image: Image) -> some View {
        if contentMode == .fill {
            // Prevents wide/landscape `.fill` images from expanding parent container width beyond screen bounds.
            Color.clear
                .overlay(
                    image
                        .resizable()
                        .aspectRatio(contentMode: .fill)
                )
                .clipped()
        } else {
            image
                .resizable()
                .aspectRatio(contentMode: .fit)
        }
    }

    private var placeholderView: some View {
        ZStack {
            AppPalette.surfaceElevated
            Image(systemName: "photo")
                .foregroundColor(AppPalette.textSecondary.opacity(0.6))
        }
    }

    @MainActor
    private func performLoad() async {
        let key = cleanedPath
        guard !key.isEmpty else {
            loadedImage = nil
            failedToLoad = false
            isLoading = false
            return
        }

        let resolvedKey = engineManager.resolveServerUrl(key)
        if let memCached = ImageMemoryCache.shared.image(for: resolvedKey) ?? ImageMemoryCache.shared.image(for: key) {
            loadedImage = memCached
            failedToLoad = false
            isLoading = false
            return
        }

        loadedImage = nil
        failedToLoad = false
        isLoading = true

        let fetched = await AuthenticatedImageFetcher.loadImage(
            rawPathOrUrl: key,
            engineManager: engineManager
        )
        guard !Task.isCancelled else { return }

        if let fetched {
            loadedImage = fetched
            failedToLoad = false
        } else {
            failedToLoad = true
        }
        isLoading = false
    }
}

struct AvatarCircleView: View {
    let avatarUrl: String?
    let displayName: String
    var size: CGFloat = 40

    private var initialLetter: String {
        let trimmed = displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "M" : String(trimmed.prefix(1)).uppercased()
    }

    var body: some View {
        ZStack {
            Circle()
                .fill(AppPalette.primarySoft)
            Text(initialLetter)
                .font(.system(size: max(12, size * 0.4), weight: .bold))
                .foregroundColor(AppPalette.primary)
            if let avatarUrl, !avatarUrl.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                ProtectedAsyncImage(urlOrPath: avatarUrl, contentMode: .fill)
                    .frame(width: size, height: size)
                    .clipShape(Circle())
            }
        }
        .frame(width: size, height: size)
        .aspectRatio(1, contentMode: .fit)
        .fixedSize()
        .clipShape(Circle())
    }
}

// MARK: - Protected AVKit Video Player (with AudioSession, Temp MP4 Pre-Download & Detailed Errors)

struct FeedVideoPlayerView: View {
    @EnvironmentObject private var engineManager: EngineManager

    let videoPath: String
    let thumbnailUrl: String?
    var thumbnailMediaId: String? = nil
    var height: CGFloat = 240

    @StateObject private var itemMonitor = PlayerItemMonitor()
    @State private var player: AVPlayer?
    @State private var isStarted: Bool = false
    @State private var isPreparing: Bool = false
    @State private var isMuted: Bool = false
    @State private var loadError: String?
    @State private var showFullScreenPlayer: Bool = false
    @State private var loadTask: Task<Void, Never>?

    private var effectiveThumbnailSource: String? {
        if let thumb = thumbnailUrl?.trimmingCharacters(in: .whitespacesAndNewlines), !thumb.isEmpty {
            return thumb
        }
        if let mediaId = thumbnailMediaId?.trimmingCharacters(in: .whitespacesAndNewlines), !mediaId.isEmpty {
            return mediaId
        }
        return nil
    }

    private var activeErrorMessage: String? {
        if let loadError, !loadError.isEmpty { return loadError }
        if case .failed(let detail) = itemMonitor.state { return detail }
        return nil
    }

    var body: some View {
        ZStack {
            AppPalette.surfaceElevated

            if let player, isStarted, activeErrorMessage == nil {
                activeVideoPlayerView(player)
            } else {
                videoPosterAndStatusOverlay
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: height)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .onReceive(AudioPlaybackCoordinator.shared.yieldVideoPublisher) { exceptId in
            if exceptId != "inline-\(videoPath)" {
                player?.pause()
            }
        }
        .onDisappear {
            teardownPlayer()
        }
        .fullScreenCover(isPresented: $showFullScreenPlayer) {
            FullScreenVideoPlayerSheet(videoPath: videoPath)
                .environmentObject(engineManager)
        }
    }

    private func activeVideoPlayerView(_ activePlayer: AVPlayer) -> some View {
        VideoPlayer(player: activePlayer)
            .frame(maxWidth: .infinity)
            .frame(height: height)
            .overlay(alignment: .topTrailing) {
                HStack(spacing: 8) {
                    Button {
                        HapticFeedback.light()
                        activePlayer.pause()
                        showFullScreenPlayer = true
                    } label: {
                        Image(systemName: "arrow.up.left.and.arrow.down.right")
                            .font(.caption.bold())
                            .foregroundColor(.white)
                            .frame(width: 32, height: 32)
                            .aspectRatio(1, contentMode: .fit)
                            .background(Color.black.opacity(0.68))
                            .clipShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .fixedSize()
                    .accessibilityLabel("Xem toàn màn hình")

                    Button {
                        HapticFeedback.light()
                        isMuted.toggle()
                        activePlayer.isMuted = isMuted
                        if !isMuted && activePlayer.timeControlStatus != .paused {
                            AudioPlaybackCoordinator.shared.claimVideoFocus(id: "inline-\(videoPath)", hasSound: true)
                        }
                    } label: {
                        Image(systemName: isMuted ? "speaker.slash.fill" : "speaker.wave.2.fill")
                            .font(.caption.bold())
                            .foregroundColor(.white)
                            .frame(width: 32, height: 32)
                            .aspectRatio(1, contentMode: .fit)
                            .background(Color.black.opacity(0.68))
                            .clipShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .fixedSize()
                    .accessibilityLabel(isMuted ? "Bật âm thanh" : "Tắt âm thanh")
                }
                .padding(10)
            }
    }

    private var videoPosterAndStatusOverlay: some View {
        ZStack {
            if let thumb = effectiveThumbnailSource {
                ProtectedAsyncImage(urlOrPath: thumb, contentMode: .fill)
                    .frame(maxWidth: .infinity)
                    .frame(height: height)
                    .clipped()
            } else {
                Rectangle()
                    .fill(Color.black.opacity(0.85))
                    .frame(maxWidth: .infinity)
                    .frame(height: height)
            }

            Color.black.opacity(activeErrorMessage != nil ? 0.62 : 0.28)
            videoStatusControlOverlay
                .padding(.horizontal, 12)
        }
    }

    @ViewBuilder
    private var videoStatusControlOverlay: some View {
        VStack(spacing: 10) {
            if isPreparing {
                MeyinLoadingView(tint: .white)
                    .scaleEffect(1.1)
                Text("Đang tải video...")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(.white)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .background(Color.black.opacity(0.65))
                    .clipShape(Capsule())
            } else if let errText = activeErrorMessage {
                Image(systemName: "exclamationmark.triangle.fill")
                    .font(.title2)
                    .foregroundColor(AppPalette.warning)
                Text(verbatim: errText)
                    .font(.caption)
                    .foregroundColor(.white)
                    .multilineTextAlignment(.center)
                    .lineLimit(3)
                    .padding(.horizontal, 14)
                Button {
                    HapticFeedback.light()
                    startPlayback()
                } label: {
                    Label("Thử phát lại", systemImage: "arrow.clockwise")
                        .font(.caption.weight(.bold))
                        .foregroundColor(.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 7)
                        .background(AppPalette.primary)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            } else {
                Button {
                    HapticFeedback.light()
                    startPlayback()
                } label: {
                    ZStack {
                        Circle()
                            .fill(Color.black.opacity(0.72))
                            .frame(width: 56, height: 56)
                            .aspectRatio(1, contentMode: .fit)
                        Image(systemName: "play.fill")
                            .font(.title2)
                            .foregroundColor(.white)
                            .offset(x: 2)
                    }
                }
                .buttonStyle(.plain)
            }
        }
    }

    private func startPlayback() {
        teardownPlayer()
        loadError = nil
        isPreparing = true
        if !isMuted {
            AudioPlaybackCoordinator.shared.claimVideoFocus(id: "inline-\(videoPath)", hasSound: true)
        }

        loadTask = Task {
            do {
                let preparedItem = try await ProtectedVideoLoader.preparePlayableItem(
                    for: videoPath,
                    using: engineManager,
                    configureAudio: !isMuted
                )
                guard !Task.isCancelled else { return }

                preparedItem.preferredForwardBufferDuration = 4.0
                let newPlayer = AVPlayer(playerItem: preparedItem)
                newPlayer.automaticallyWaitsToMinimizeStalling = false
                newPlayer.isMuted = isMuted
                itemMonitor.observe(item: preparedItem)
                self.player = newPlayer
                self.isPreparing = false
                self.isStarted = true
                if !isMuted {
                    AudioPlaybackCoordinator.shared.claimVideoFocus(id: "inline-\(videoPath)", hasSound: true)
                }
                newPlayer.playImmediately(atRate: 1.0)
            } catch is CancellationError {
                self.isPreparing = false
            } catch {
                self.isPreparing = false
                self.isStarted = false
                self.loadError = ProtectedVideoLoader.formatPlaybackError(error)
            }
        }
    }

    private func teardownPlayer() {
        loadTask?.cancel()
        loadTask = nil
        itemMonitor.stopObserving()
        player?.pause()
        player?.replaceCurrentItem(with: nil)
        player = nil
        isPreparing = false
        isStarted = false
        AudioPlaybackCoordinator.shared.releaseFocus(owner: .video(id: "inline-\(videoPath)"))
    }
}

// MARK: - UniFFI Video Chunk Stream Reader & Progress Listener

/// Streams chunks of a local video file directly from disk to Rust Core (`uploadVideoFromStream`)
/// without loading the entire video into RAM.
final class FileVideoChunkStreamReader: VideoChunkStreamReader, @unchecked Sendable {
    private let fileUrl: URL
    private let lock = NSLock()
    private var fileHandle: FileHandle?

    init(fileUrl: URL) {
        self.fileUrl = fileUrl
    }

    deinit {
        try? fileHandle?.close()
    }

    func readChunk(offset: UInt64, maxBytes: UInt32) -> VideoStreamChunkData {
        lock.lock()
        defer { lock.unlock() }

        do {
            if fileHandle == nil {
                fileHandle = try FileHandle(forReadingFrom: fileUrl)
            }
            guard let handle = fileHandle else {
                return VideoStreamChunkData(bytes: Data(), errorMessage: "Không mở được tệp video.")
            }
            try handle.seek(toOffset: offset)
            let data = try handle.read(upToCount: Int(maxBytes)) ?? Data()
            return VideoStreamChunkData(bytes: data, errorMessage: nil)
        } catch {
            return VideoStreamChunkData(bytes: Data(), errorMessage: error.localizedDescription)
        }
    }
}

final class ClosureVideoUploadProgressListener: VideoUploadProgressListener, @unchecked Sendable {
    private let onUpdate: @MainActor (UInt64, UInt64, UInt32, UInt32) -> Void

    init(onUpdate: @escaping @MainActor (UInt64, UInt64, UInt32, UInt32) -> Void) {
        self.onUpdate = onUpdate
    }

    func onProgress(uploadedBytes: UInt64, totalBytes: UInt64, chunkIndex: UInt32, totalChunks: UInt32) {
        let callback = onUpdate
        Task { @MainActor in
            callback(uploadedBytes, totalBytes, chunkIndex, totalChunks)
        }
    }
}

// MARK: - Local Image Compression & Video Metadata Helpers

enum LocalMediaProcessor {
    /// Resizes UIImage to max 1080px and compresses as JPEG (< ~300KB target) off the main thread.
    static func compressImageForUpload(data: Data, maxDimension: CGFloat = 1080) -> Data? {
        guard let image = UIImage(data: data) else { return nil }
        let size = image.size
        let longest = max(size.width, size.height)
        let targetSize: CGSize
        if longest > maxDimension && longest > 0 {
            let ratio = maxDimension / longest
            targetSize = CGSize(width: floor(size.width * ratio), height: floor(size.height * ratio))
        } else {
            targetSize = size
        }

        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1.0
        let renderer = UIGraphicsImageRenderer(size: targetSize, format: format)
        let resized = renderer.image { _ in
            image.draw(in: CGRect(origin: .zero, size: targetSize))
        }

        var quality: CGFloat = 0.82
        var compressed = resized.jpegData(compressionQuality: quality)
        while let current = compressed, current.count > 320 * 1024, quality > 0.35 {
            quality -= 0.12
            compressed = resized.jpegData(compressionQuality: quality)
        }
        return compressed
    }

    struct VideoMetadata {
        let width: UInt32
        let height: UInt32
        let durationMs: UInt64
        let fileSize: UInt64
        let thumbnailData: Data
    }

    static func inspectVideo(at url: URL) async -> VideoMetadata {
        let asset = AVURLAsset(url: url)
        let fileSize = (try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? NSNumber)?.uint64Value ?? 0

        var durationMs: UInt64 = 0
        if let duration = try? await asset.load(.duration), duration.isNumeric {
            let secs = CMTimeGetSeconds(duration)
            if secs.isFinite && secs > 0 {
                durationMs = UInt64(secs * 1000.0)
            }
        }

        var width: UInt32 = 0
        var height: UInt32 = 0
        if let tracks = try? await asset.loadTracks(withMediaType: .video), let firstTrack = tracks.first {
            if let naturalSize = try? await firstTrack.load(.naturalSize),
               let transform = try? await firstTrack.load(.preferredTransform) {
                let transformed = naturalSize.applying(transform)
                width = UInt32(abs(transformed.width))
                height = UInt32(abs(transformed.height))
            }
        }

        var thumbData = Data()
        let generator = AVAssetImageGenerator(asset: asset)
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: 720, height: 720)
        if let cgImage = try? generator.copyCGImage(at: CMTime(seconds: 0.2, preferredTimescale: 600), actualTime: nil) {
            let uiThumb = UIImage(cgImage: cgImage)
            thumbData = uiThumb.jpegData(compressionQuality: 0.72) ?? Data()
        }

        return VideoMetadata(
            width: width,
            height: height,
            durationMs: durationMs,
            fileSize: fileSize,
            thumbnailData: thumbData
        )
    }
}

/// File-backed `Transferable` movie container for iOS 16.0 `PhotosPicker`
/// so large videos are copied to disk rather than loaded into memory.
struct PickedMovieFile: Transferable {
    let url: URL

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(contentType: .movie) { movie in
            SentTransferredFile(movie.url)
        } importing: { received in
            let ext = received.file.pathExtension.isEmpty ? "mp4" : received.file.pathExtension
            let dest = FileManager.default.temporaryDirectory
                .appendingPathComponent("doffzuck_pick_\(UUID().uuidString).\(ext)")
            if FileManager.default.fileExists(atPath: dest.path) {
                try FileManager.default.removeItem(at: dest)
            }
            try FileManager.default.copyItem(at: received.file, to: dest)
            return Self(url: dest)
        }
    }
}

// MARK: - Reusable Square / Circular Image Crop Sheet

/// Pure-SwiftUI crop preview sheet supporting drag-to-pan and pinch-to-zoom,
/// shared by Profile Avatar upload and Music Track Cover upload.
struct SquareImageCropSheet: View {
    let title: String
    let sourceImage: UIImage
    var isCircularMask: Bool = false
    var previewSubtitle: String? = nil
    var outputSize: CGFloat = 720
    var isSaving: Bool = false
    let onCancel: () -> Void
    let onConfirm: (Data, UIImage) -> Void

    @State private var scale: CGFloat = 1.0
    @State private var lastScale: CGFloat = 1.0
    @State private var offset: CGSize = .zero
    @State private var lastOffset: CGSize = .zero
    @State private var isRenderingCrop: Bool = false

    private let cropSide: CGFloat = 280

    private var isBusy: Bool {
        isSaving || isRenderingCrop
    }

    private var baseImageSize: CGSize {
        let w = max(1, sourceImage.size.width)
        let h = max(1, sourceImage.size.height)
        let ratio = max(cropSide / w, cropSide / h)
        return CGSize(width: w * ratio, height: h * ratio)
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 20) {
                Spacer(minLength: 8)
                cropPreviewCanvas
                cropFooterControls
                Spacer(minLength: 8)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(AppPalette.background.ignoresSafeArea())
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hủy") { onCancel() }
                        .disabled(isBusy)
                }
                ToolbarItem(placement: .confirmationAction) {
                    confirmToolbarButton
                }
            }
        }
        .interactiveDismissDisabled(isBusy)
    }

    private var cropPreviewCanvas: some View {
        ZStack {
            Color.black.opacity(0.92)
            Image(uiImage: sourceImage)
                .resizable()
                .frame(width: baseImageSize.width, height: baseImageSize.height)
                .scaleEffect(scale)
                .offset(offset)
                .gesture(panGesture)
                .simultaneousGesture(zoomGesture)
            cropMaskStroke
        }
        .frame(width: cropSide, height: cropSide)
        .clipShape(
            isCircularMask
                ? AnyShape(Circle())
                : AnyShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
        )
        .overlay(cropOuterBorder)
    }

    private var panGesture: some Gesture {
        DragGesture()
            .onChanged { value in
                let proposed = CGSize(
                    width: lastOffset.width + value.translation.width,
                    height: lastOffset.height + value.translation.height
                )
                offset = clampedOffset(proposed, for: scale)
            }
            .onEnded { _ in
                lastOffset = offset
            }
    }

    private var zoomGesture: some Gesture {
        MagnificationGesture()
            .onChanged { value in
                let next = min(max(1.0, lastScale * value), 4.0)
                scale = next
                offset = clampedOffset(offset, for: next)
            }
            .onEnded { _ in
                lastScale = scale
                lastOffset = offset
            }
    }

    @ViewBuilder
    private var cropMaskStroke: some View {
        if isCircularMask {
            Circle()
                .stroke(Color.white.opacity(0.9), lineWidth: 2)
                .frame(width: cropSide, height: cropSide)
                .allowsHitTesting(false)
        } else {
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .stroke(Color.white.opacity(0.9), lineWidth: 2)
                .frame(width: cropSide, height: cropSide)
                .allowsHitTesting(false)
        }
    }

    @ViewBuilder
    private var cropOuterBorder: some View {
        if isCircularMask {
            Circle().stroke(AppPalette.border.opacity(0.5), lineWidth: 1)
        } else {
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .stroke(AppPalette.border.opacity(0.5), lineWidth: 1)
        }
    }

    @ViewBuilder
    private var cropFooterControls: some View {
        if let previewSubtitle, !previewSubtitle.isEmpty {
            Text(verbatim: previewSubtitle)
                .font(.subheadline.weight(.semibold))
                .foregroundColor(AppPalette.textPrimary)
        }

        Text("Kéo để căn chỉnh · Chụm hai ngón tay để phóng to / thu nhỏ")
            .font(.caption)
            .foregroundColor(AppPalette.textSecondary)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 24)

        Button {
            withAnimation(.easeInOut(duration: 0.2)) {
                scale = 1.0
                lastScale = 1.0
                offset = .zero
                lastOffset = .zero
            }
        } label: {
            Label("Đặt lại khung hình", systemImage: "arrow.counterclockwise")
                .font(.caption.weight(.semibold))
                .foregroundColor(AppPalette.primary)
        }
        .disabled(isBusy)
    }

    @ViewBuilder
    private var confirmToolbarButton: some View {
        if isBusy {
            MeyinLoadingView(size: 18)
        } else {
            Button("Lưu") {
                commitCroppedImage()
            }
            .fontWeight(.bold)
        }
    }

    private func commitCroppedImage() {
        guard !isBusy else { return }
        isRenderingCrop = true
        let img = sourceImage
        let baseSize = baseImageSize
        let currentScale = scale
        let currentOffset = offset
        let side = cropSide
        let targetSide = max(128, outputSize)

        Task {
            let result: (Data, UIImage) = await Task.detached(priority: .userInitiated) {
                let rendered = Self.renderCroppedImage(
                    sourceImage: img,
                    baseImageSize: baseSize,
                    scale: currentScale,
                    offset: currentOffset,
                    cropSide: side,
                    targetSide: targetSide
                )
                let jpeg = rendered.jpegData(compressionQuality: 0.86) ?? Data()
                return (jpeg, rendered)
            }.value
            await MainActor.run {
                isRenderingCrop = false
                onConfirm(result.0, result.1)
            }
        }
    }

    private func clampedOffset(_ proposed: CGSize, for currentScale: CGFloat) -> CGSize {
        let scaledW = baseImageSize.width * currentScale
        let scaledH = baseImageSize.height * currentScale
        let maxX = max(0, (scaledW - cropSide) / 2.0)
        let maxY = max(0, (scaledH - cropSide) / 2.0)
        return CGSize(
            width: min(max(proposed.width, -maxX), maxX),
            height: min(max(proposed.height, -maxY), maxY)
        )
    }

    private static func renderCroppedImage(
        sourceImage: UIImage,
        baseImageSize: CGSize,
        scale: CGFloat,
        offset: CGSize,
        cropSide: CGFloat,
        targetSide: CGFloat
    ) -> UIImage {
        let factor = targetSide / cropSide
        let drawW = baseImageSize.width * scale * factor
        let drawH = baseImageSize.height * scale * factor
        let originX = (targetSide - drawW) / 2.0 + offset.width * factor
        let originY = (targetSide - drawH) / 2.0 + offset.height * factor

        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1.0
        format.opaque = true
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: targetSide, height: targetSide), format: format)
        return renderer.image { ctx in
            UIColor.black.setFill()
            ctx.fill(CGRect(x: 0, y: 0, width: targetSide, height: targetSide))
            sourceImage.draw(in: CGRect(x: originX, y: originY, width: drawW, height: drawH))
        }
    }
}

// MARK: - Full Screen Image Gallery Sheet

/// Full-screen swipeable + pinch-zoomable viewer for multi-image posts.
struct FullScreenImageGallerySheet: View {
    @Environment(\.dismiss) private var dismiss

    let imageUrls: [String]
    var initialIndex: Int = 0
    var title: String = "Xem ảnh"

    @State private var currentIndex: Int = 0
    @State private var zoomScale: CGFloat = 1.0

    var body: some View {
        NavigationStack {
            ZStack {
                Color.black.ignoresSafeArea()
                if imageUrls.isEmpty {
                    Text("Không có ảnh để hiển thị.")
                        .font(.subheadline)
                        .foregroundColor(.white.opacity(0.7))
                } else {
                    TabView(selection: $currentIndex) {
                        ForEach(Array(imageUrls.enumerated()), id: \.offset) { idx, url in
                            ProtectedAsyncImage(urlOrPath: url, contentMode: .fit)
                                .scaleEffect(idx == currentIndex ? zoomScale : 1.0)
                                .gesture(
                                    MagnificationGesture()
                                        .onChanged { value in
                                            zoomScale = min(max(1.0, value), 4.0)
                                        }
                                        .onEnded { _ in
                                            if zoomScale < 1.1 {
                                                withAnimation(.easeOut(duration: 0.2)) {
                                                    zoomScale = 1.0
                                                }
                                            }
                                        }
                                )
                                .onTapGesture(count: 2) {
                                    withAnimation(.easeInOut(duration: 0.2)) {
                                        zoomScale = zoomScale > 1.2 ? 1.0 : 2.2
                                    }
                                }
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                                .tag(idx)
                        }
                    }
                    .tabViewStyle(.page(indexDisplayMode: imageUrls.count > 1 ? .automatic : .never))
                    .onChange(of: currentIndex) { _ in
                        zoomScale = 1.0
                    }
                }
            }
            .navigationTitle(imageUrls.count > 1 ? "\(currentIndex + 1) / \(imageUrls.count)" : title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbarBackground(.visible, for: .navigationBar)
            .toolbarBackground(Color.black.opacity(0.85), for: .navigationBar)
            .toolbarColorScheme(.dark, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Đóng") { dismiss() }
                        .foregroundColor(.white)
                }
            }
        }
        .onAppear {
            currentIndex = min(max(0, initialIndex), max(0, imageUrls.count - 1))
        }
    }
}
