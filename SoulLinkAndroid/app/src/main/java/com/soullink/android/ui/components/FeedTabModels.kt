package com.soullink.android.ui.components

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.model.FeedPostUiModel
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import uniffi.soullink_core.SoulLinkEngine
import kotlin.math.abs
import kotlin.math.roundToInt

@Immutable
internal data class FeedImageViewerTarget(
    val post: FeedPostUiModel,
    val initialIndex: Int,
)

@Immutable
internal data class FeedVideoViewerTarget(
    val post: FeedPostUiModel,
    val videoUrl: String,
    val initialPositionMs: Long,
)

internal fun isOwnFeedPost(
    post: FeedPostUiModel,
    currentUserId: String,
    currentUserUsername: String,
): Boolean {
    if (post.isMine) return true
    val normalizedCurrentId = currentUserId.trim()
    val normalizedAuthorId = post.authorId.trim()
    if (normalizedCurrentId.isNotEmpty() &&
        normalizedAuthorId.isNotEmpty() &&
        normalizedAuthorId.equals(normalizedCurrentId, ignoreCase = true)
    ) {
        return true
    }
    val normalizedCurrentUsername = currentUserUsername.trim().removePrefix("@")
    val normalizedAuthorUsername = post.authorUsername.trim().removePrefix("@")
    return normalizedCurrentUsername.isNotEmpty() &&
        normalizedAuthorUsername.isNotEmpty() &&
        normalizedAuthorUsername.equals(normalizedCurrentUsername, ignoreCase = true)
}

@OptIn(ExperimentalMaterial3Api::class)
internal enum class PostVisibilityOption(
    val apiValue: String,
    val label: String,
    val subtitle: String,
    val icon: ImageVector,
) {
    PUBLIC("public", "Công khai", "Mọi người đều có thể xem", Icons.Rounded.Public),
    FRIENDS("friends", "Bạn bè", "Chỉ bạn bè của bạn xem được", Icons.Rounded.Group),
    COUPLE("couple", "Couple", "Chỉ bạn và người yêu xem được", Icons.Rounded.Favorite),
    PRIVATE("private", "Chỉ mình tôi", "Chỉ riêng bạn nhìn thấy bài viết", Icons.Rounded.Lock);

    companion object {
        fun fromRaw(raw: String): PostVisibilityOption =
            when (raw.trim().lowercase()) {
                "friends" -> FRIENDS
                "couple" -> COUPLE
                "private", "only_me" -> PRIVATE
                else -> PUBLIC
            }
    }
}

internal fun postPrivacyIconAndLabel(visibility: String): Pair<ImageVector, String> {
    val option = PostVisibilityOption.fromRaw(visibility)
    return option.icon to option.label
}

internal fun formatPostLocationBadge(distanceKm: Double?, province: String?): String? {
    if (distanceKm != null && distanceKm.isFinite() && distanceKm >= 0.0) {
        return when {
            distanceKm < 1.0 -> {
                val meters = (distanceKm * 1000.0).roundToInt().coerceAtLeast(1)
                "Cách $meters m"
            }
            distanceKm < 10.0 -> String.format(Locale.US, "Cách %.1f km", distanceKm)
            else -> "Cách ${distanceKm.roundToInt()} km"
        }
    }
    return province?.trim()?.takeIf { it.isNotEmpty() }
}

internal fun resolveFeedImageModel(rawPath: String): Any {
    val trimmed = rawPath.trim()
    return when {
        trimmed.startsWith("http://") || trimmed.startsWith("https://") -> {
            if (trimmed.contains("/uploads/") || trimmed.contains("/media/") || trimmed.contains("/api/")) {
                ProtectedRemoteImageModel(path = trimmed)
            } else {
                trimmed
            }
        }
        trimmed.startsWith("content://") || trimmed.startsWith("file://") -> trimmed
        trimmed.startsWith("/") -> ProtectedRemoteImageModel(path = trimmed)
        else -> EncryptedMediaModel(mediaId = trimmed)
    }
}

internal fun isVideoMediaUrl(rawUrl: String): Boolean {
    val clean = rawUrl.trim().substringBefore('?').substringBefore('#').lowercase()
    return clean.endsWith(".mp4") || clean.endsWith(".mov") || clean.endsWith(".webm")
}

internal fun resolvePostVideoPath(post: FeedPostUiModel): String? {
    val explicitVideo = post.videoUrl?.trim().takeIf { !it.isNullOrBlank() }
    val candidate = explicitVideo ?: post.imageUrls.firstOrNull { isVideoMediaUrl(it) }
    val hasVideo = post.mediaType.equals("video", ignoreCase = true) || !candidate.isNullOrBlank()
    return if (hasVideo) candidate else null
}

internal fun feedPostContentType(post: FeedPostUiModel): String {
    val resolvedVideo = resolvePostVideoPath(post)
    return when {
        !resolvedVideo.isNullOrBlank() -> "feed_post_video"
        post.imageUrls.isNotEmpty() -> "feed_post_image"
        else -> "feed_post_text"
    }
}

/**
 * Thuật toán phát hiện bài viết video nằm rõ nhất trong vùng nhìn thấy của `LazyColumn`:
 * - Tính chiều cao thực tế lọt trong `[viewportStartOffset, viewportEndOffset]`.
 * - Chỉ chọn 1 `postId` có tỷ lệ hiển thị >= 60% lớn nhất (ưu tiên gần tâm màn hình khi ngang nhau).
 * - Trả về `null` nếu không có bài viết video nào đạt ngưỡng >= 60%.
 */
internal fun findMostVisibleVideoPostId(
    layoutInfo: LazyListLayoutInfo,
    videoPostIds: Set<String>,
): String? {
    if (videoPostIds.isEmpty()) return null
    val visibleItems = layoutInfo.visibleItemsInfo
    if (visibleItems.isEmpty()) return null

    val viewportStart = layoutInfo.viewportStartOffset
    val viewportEnd = layoutInfo.viewportEndOffset
    if (viewportEnd <= viewportStart) return null
    val viewportCenter = (viewportStart + viewportEnd) / 2f

    var bestPostId: String? = null
    var bestVisibleRatio = 0f
    var bestCenterDistance = Float.MAX_VALUE

    for (item in visibleItems) {
        val postId = item.key as? String ?: continue
        if (postId !in videoPostIds || item.size <= 0) continue

        val itemTop = item.offset
        val itemBottom = item.offset + item.size
        val visibleTop = maxOf(itemTop, viewportStart)
        val visibleBottom = minOf(itemBottom, viewportEnd)
        val visibleHeight = (visibleBottom - visibleTop).coerceAtLeast(0)
        val visibleRatio = visibleHeight.toFloat() / item.size.toFloat()
        if (visibleRatio < 0.60f) continue

        val itemCenter = (itemTop + itemBottom) / 2f
        val centerDistance = abs(itemCenter - viewportCenter)

        val isBetterRatio = visibleRatio > bestVisibleRatio + 0.01f
        val isTiedCloserToCenter =
            abs(visibleRatio - bestVisibleRatio) <= 0.01f && centerDistance < bestCenterDistance
        if (bestPostId == null || isBetterRatio || isTiedCloserToCenter) {
            bestPostId = postId
            bestVisibleRatio = visibleRatio
            bestCenterDistance = centerDistance
        }
    }
    return bestPostId
}

internal suspend fun loadFeedImageBytesForSave(
    context: Context,
    engine: SoulLinkEngine,
    rawPath: String,
): ByteArray {
    val trimmed = rawPath.trim()
    return when {
        trimmed.startsWith("content://") || trimmed.startsWith("file://") -> {
            context.contentResolver.openInputStream(Uri.parse(trimmed))?.use { it.readBytes() }
                ?: error("Không thể đọc ảnh từ thiết bị")
        }
        trimmed.startsWith("http://") ||
            trimmed.startsWith("https://") ||
            trimmed.startsWith("/") -> engine.fetchExternalOrProtectedBytes(trimmed)
        else -> engine.decryptAndDownsampleImage(
            mediaId = trimmed,
            targetWidth = 2048u,
            targetHeight = 2048u,
        )
    }
}

internal fun saveImageBytesToGallery(context: Context, bytes: ByteArray) {
    if (bytes.isEmpty()) error("Dữ liệu ảnh trống")
    val (mimeType, ext) = when {
        bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte() -> "image/webp" to "webp"
        bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte() -> "image/jpeg" to "jpg"
        bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() -> "image/png" to "png"
        else -> "image/webp" to "webp"
    }

    val filename = "Meyin_${System.currentTimeMillis()}.$ext"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, filename)
        put(MediaStore.Images.Media.MIME_TYPE, mimeType)
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Meyin")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }

    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: error("Không thể tạo tệp ảnh trong Thư viện")

    try {
        resolver.openOutputStream(uri)?.use { stream ->
            stream.write(bytes)
            stream.flush()
        } ?: error("Không thể ghi dữ liệu ảnh")
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}

internal fun buildPostShareSummaryLine(post: FeedPostUiModel): String {
    val hasVideo = !resolvePostVideoPath(post).isNullOrBlank()
    val author = post.authorDisplayName.ifBlank { post.authorUsername }.ifBlank { "Meyin" }
    val snippet = post.content.trim().replace('\n', ' ').take(48)
    return when {
        hasVideo && snippet.isNotBlank() -> "🎬 Video từ $author · $snippet"
        hasVideo -> "🎬 Video từ $author"
        snippet.isNotBlank() -> "📝 Bài viết của $author · $snippet"
        else -> "📝 Bài viết của $author"
    }
}

internal fun buildPostShareMessagePayload(
    post: FeedPostUiModel,
    engine: SoulLinkEngine,
): String {
    val resolvedVideo = resolvePostVideoPath(post)
    val fullVideoUrl = resolvedVideo?.let { engine.resolveServerUrl(it) }.orEmpty()
    val thumbRaw = post.videoThumbnailUrl?.takeIf { it.isNotBlank() }
        ?: post.videoThumbnailMediaId?.takeIf { it.isNotBlank() }
        ?: post.imageUrls.firstOrNull { !isVideoMediaUrl(it) }.orEmpty()
    val authorName = post.authorDisplayName.ifBlank { post.authorUsername }.ifBlank { "Meyin" }
    val titleText = post.content.trim().ifBlank {
        if (fullVideoUrl.isNotBlank()) "Video của $authorName" else "Bài viết của $authorName"
    }
    val shortTitle = titleText.replace('\n', ' ').take(44)
    val prefix = if (fullVideoUrl.isNotBlank()) {
        "🎬 Đã chia sẻ video: $shortTitle"
    } else {
        "📝 Đã chia sẻ bài viết: $shortTitle"
    }
    val json = JSONObject().apply {
        put("type", "post_share")
        put("post_id", post.id)
        put("title", titleText.take(240))
        put("author_id", post.authorId)
        put("author_name", authorName)
        put("author_username", post.authorUsername)
        put("author_avatar", post.authorAvatarUrl.orEmpty())
        put("thumbnail_url", thumbRaw)
        put("video_url", fullVideoUrl)
        put("media_type", if (fullVideoUrl.isNotBlank()) "video" else post.mediaType)
        put(
            "image_urls",
            JSONArray().apply {
                post.imageUrls.filterNot { isVideoMediaUrl(it) }.take(4).forEach { put(it) }
            },
        )
    }.toString()
    return "$prefix\n$POST_SHARE_MARKER$json"
}
