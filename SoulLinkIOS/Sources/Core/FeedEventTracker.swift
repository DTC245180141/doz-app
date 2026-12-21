import Foundation
import UIKit

/// Batches feed interaction telemetry (`skip`, `view`, `like`, `comment`, `share`)
/// and flushes them every 5 seconds to `POST /api/v1/feed/events` via `EngineManager.shared.sendSignedJsonRequest`.
@MainActor
final class FeedEventTracker {
    static let shared = FeedEventTracker()

    private struct QueuedEvent {
        let postId: String
        let tags: [String]
        let action: String
        let watchDurationMs: Int
    }

    private struct ImpressionRecord {
        let startedAt: Date
        let tags: [String]
    }

    private static let flushIntervalNanoseconds: UInt64 = 5_000_000_000
    private static let maxBatchSize = 200
    private static let skipThresholdMs = 1500
    private static let viewThresholdMs = 5000

    private var queue: [QueuedEvent] = []
    private var activeImpressions: [String: ImpressionRecord] = [:]
    private var flushTask: Task<Void, Never>?
    private var isFlushing: Bool = false
    private var sessionGeneration: UInt64 = 0
    private var lifecycleObserver: NSObjectProtocol?

    private init() {
        lifecycleObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.willResignActiveNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor [weak self] in
                self?.endAllImpressions()
                await self?.flushNow()
            }
        }
    }

    func startIfNeeded() {
        guard flushTask == nil else { return }
        flushTask = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: Self.flushIntervalNanoseconds)
                guard !Task.isCancelled else { break }
                await self?.flushNow()
            }
        }
    }

    func resetOnLogout() {
        sessionGeneration &+= 1
        flushTask?.cancel()
        flushTask = nil
        queue.removeAll()
        activeImpressions.removeAll()
        isFlushing = false
    }

    func beginImpression(post: FeedPostRecord) {
        startIfNeeded()
        if activeImpressions[post.id] == nil {
            activeImpressions[post.id] = ImpressionRecord(
                startedAt: Date(),
                tags: Self.extractTags(from: post.content)
            )
        }
    }

    func endImpression(postId: String) {
        guard let record = activeImpressions.removeValue(forKey: postId) else { return }
        let elapsedMs = max(0, Int(Date().timeIntervalSince(record.startedAt) * 1000.0))
        if elapsedMs < Self.skipThresholdMs {
            enqueue(postId: postId, tags: record.tags, action: "skip", watchDurationMs: elapsedMs)
        } else if elapsedMs >= Self.viewThresholdMs {
            enqueue(postId: postId, tags: record.tags, action: "view", watchDurationMs: elapsedMs)
        }
    }

    func endAllImpressions() {
        let ids = Array(activeImpressions.keys)
        for id in ids {
            endImpression(postId: id)
        }
    }

    func trackLike(post: FeedPostRecord) {
        startIfNeeded()
        enqueue(
            postId: post.id,
            tags: Self.extractTags(from: post.content),
            action: "like",
            watchDurationMs: currentDwellMs(for: post.id)
        )
    }

    func trackComment(post: FeedPostRecord) {
        startIfNeeded()
        enqueue(
            postId: post.id,
            tags: Self.extractTags(from: post.content),
            action: "comment",
            watchDurationMs: currentDwellMs(for: post.id)
        )
    }

    func trackShare(post: FeedPostRecord) {
        startIfNeeded()
        enqueue(
            postId: post.id,
            tags: Self.extractTags(from: post.content),
            action: "share",
            watchDurationMs: currentDwellMs(for: post.id)
        )
    }

    func trackLoop(post: FeedPostRecord) {
        startIfNeeded()
        enqueue(
            postId: post.id,
            tags: Self.extractTags(from: post.content),
            action: "loop",
            watchDurationMs: currentDwellMs(for: post.id)
        )
    }

    func flushNow() async {
        guard !isFlushing, !queue.isEmpty else { return }
        let manager = EngineManager.shared
        guard manager.stage == .main, !manager.isNetworkOffline, manager.engine != nil else {
            return
        }

        isFlushing = true
        let flushGen = sessionGeneration
        defer {
            if sessionGeneration == flushGen {
                isFlushing = false
            }
        }

        let batchCount = min(queue.count, Self.maxBatchSize)
        let batch = Array(queue.prefix(batchCount))
        queue.removeFirst(batchCount)

        let payloadEvents: [[String: Any]] = batch.map { item in
            [
                "post_id": item.postId,
                "tags": item.tags,
                "action": item.action,
                "watch_duration_ms": item.watchDurationMs,
            ]
        }

        do {
            if let engine = manager.engine,
               let jsonData = try? JSONSerialization.data(withJSONObject: payloadEvents, options: []),
               let jsonString = String(data: jsonData, encoding: .utf8) {
                _ = try await engine.trackFeedEvents(eventsJson: jsonString)
            } else {
                _ = try await manager.sendSignedJsonRequest(
                    method: "POST",
                    path: "/api/v1/feed/events",
                    jsonObject: ["events": payloadEvents]
                )
            }
        } catch {
            // Re-queue failed batch only if the session has not changed (avoid leaking across logout)
            guard sessionGeneration == flushGen else { return }
            let combined = batch + queue
            queue = Array(combined.prefix(Self.maxBatchSize))
        }
    }

    private func currentDwellMs(for postId: String) -> Int {
        guard let record = activeImpressions[postId] else { return 0 }
        return max(0, Int(Date().timeIntervalSince(record.startedAt) * 1000.0))
    }

    private func enqueue(postId: String, tags: [String], action: String, watchDurationMs: Int) {
        guard UUID(uuidString: postId.trimmingCharacters(in: .whitespacesAndNewlines)) != nil else {
            return
        }
        queue.append(
            QueuedEvent(
                postId: postId,
                tags: tags,
                action: action,
                watchDurationMs: max(0, watchDurationMs)
            )
        )
        if queue.count > Self.maxBatchSize {
            queue.removeFirst(queue.count - Self.maxBatchSize)
        }
    }

    private static func extractTags(from content: String) -> [String] {
        let scalars = content.components(separatedBy: .whitespacesAndNewlines)
        var seen = Set<String>()
        var result: [String] = []
        for token in scalars where token.hasPrefix("#") && token.count > 1 {
            let cleaned = token
                .dropFirst()
                .trimmingCharacters(in: .punctuationCharacters)
                .lowercased()
            if !cleaned.isEmpty, seen.insert(cleaned).inserted {
                result.append(cleaned)
                if result.count >= 10 { break }
            }
        }
        return result
    }
}

extension FeedPostRecord {
    static func fromApiJson(_ json: [String: Any]) -> FeedPostRecord? {
        guard let id = json["id"] as? String, !id.isEmpty else { return nil }
        let author = json["author"] as? [String: Any] ?? [:]
        let authorId = (author["id"] as? String) ?? ""
        let authorHandle = (author["handle"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let authorUsername = !authorHandle.isEmpty ? authorHandle : ((author["username"] as? String) ?? "")
        let authorDisplayName = (author["display_name"] as? String) ?? authorUsername
        let authorAvatarUrl = author["avatar_url"] as? String
        let authorVerified = (author["is_verified_real_user"] as? Bool)
            ?? (author["is_verified"] as? Bool)
            ?? (json["author_is_verified_real_user"] as? Bool)
            ?? false

        let content = (json["content"] as? String) ?? ""
        let imageUrls = json["image_urls"] as? [String] ?? []
        let videoUrl = json["video_url"] as? String
        let videoThumb = json["video_thumbnail_url"] as? String
        let thumbUrl = json["thumbnail_url"] as? String
        let effectiveThumb = videoThumb ?? thumbUrl
        let thumbMediaId: String? = {
            guard let videoUrl,
                  let fileName = videoUrl.split(separator: "/").last,
                  fileName.hasSuffix(".mp4") else {
                return nil
            }
            let stem = String(fileName.dropLast(4))
            return stem.isEmpty ? nil : "vthumb-\(stem)"
        }()

        let reactions = json["reactions"] as? [String: Any] ?? [:]
        let likesTotal = (reactions["total"] as? NSNumber)?.int64Value
            ?? (json["likes_count"] as? NSNumber)?.int64Value
            ?? 0
        let commentsCount = (json["comments_count"] as? NSNumber)?.int64Value ?? 0
        let myReaction = json["my_reaction"] as? String
        let userReaction = json["user_reaction"] as? String
        let isLiked = (myReaction != nil) || (userReaction != nil) || ((json["is_liked"] as? Bool) ?? false)

        let attachedProduct: AttachedProductSummaryRecord? = {
            guard let prod = json["attached_product"] as? [String: Any],
                  let prodId = prod["id"] as? String,
                  let prodTitle = prod["title"] as? String else {
                return nil
            }
            let price = (prod["price"] as? NSNumber)?.int64Value ?? 0
            let prodThumb = prod["thumbnail_url"] as? String
            return AttachedProductSummaryRecord(
                id: prodId,
                title: prodTitle,
                price: price,
                thumbnailUrl: prodThumb
            )
        }()

        let parsedMusicId = ((json["music_id"] as? String) ?? (json["music_track_id"] as? String))?
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveMusicId = (parsedMusicId?.isEmpty == false) ? parsedMusicId : nil
        let effectiveHasMusic = ((json["has_music"] as? Bool) ?? false) || (effectiveMusicId != nil)
        let allowDownload = (json["allow_download"] as? Bool) ?? true

        return FeedPostRecord(
            id: id,
            authorId: authorId,
            authorUsername: authorUsername,
            authorDisplayName: authorDisplayName,
            authorAvatarUrl: authorAvatarUrl,
            authorIsVerifiedRealUser: authorVerified,
            content: content,
            imageUrls: imageUrls,
            videoUrl: videoUrl,
            videoThumbnailUrl: effectiveThumb,
            thumbnailUrl: effectiveThumb,
            videoThumbnailMediaId: thumbMediaId,
            mediaType: (json["media_type"] as? String) ?? "text",
            postKind: (json["post_kind"] as? String) ?? "post",
            visibility: (json["visibility"] as? String) ?? "PUBLIC",
            likesCount: likesTotal,
            commentsCount: commentsCount,
            isLiked: isLiked,
            isBookmarked: (json["is_bookmarked"] as? Bool) ?? false,
            allowDownload: allowDownload,
            musicId: effectiveMusicId,
            hasMusic: effectiveHasMusic,
            attachedProductId: json["attached_product_id"] as? String,
            attachedProduct: attachedProduct,
            createdAt: (json["created_at"] as? String) ?? ""
        )
    }

    func updating(
        likesCount: Int64? = nil,
        commentsCount: Int64? = nil,
        isLiked: Bool? = nil,
        isBookmarked: Bool? = nil
    ) -> FeedPostRecord {
        FeedPostRecord(
            id: id,
            authorId: authorId,
            authorUsername: authorUsername,
            authorDisplayName: authorDisplayName,
            authorAvatarUrl: authorAvatarUrl,
            authorIsVerifiedRealUser: authorIsVerifiedRealUser,
            content: content,
            imageUrls: imageUrls,
            videoUrl: videoUrl,
            videoThumbnailUrl: videoThumbnailUrl,
            thumbnailUrl: thumbnailUrl,
            videoThumbnailMediaId: videoThumbnailMediaId,
            mediaType: mediaType,
            postKind: postKind,
            visibility: visibility,
            likesCount: likesCount ?? self.likesCount,
            commentsCount: commentsCount ?? self.commentsCount,
            isLiked: isLiked ?? self.isLiked,
            isBookmarked: isBookmarked ?? self.isBookmarked,
            allowDownload: allowDownload,
            musicId: musicId,
            hasMusic: hasMusic,
            attachedProductId: attachedProductId,
            attachedProduct: attachedProduct,
            createdAt: createdAt
        )
    }
}
