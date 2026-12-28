package com.soullink.android.ui.components

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Group
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.util.Locale
import uniffi.soullink_core.SoulLinkEngine


internal data class FileAttachmentPayload(
    val fileUrl: String,
    val fileName: String,
    val fileSize: Long,
    val mimeType: String,
)

internal fun parseFileAttachmentCard(rawContent: String): FileAttachmentPayload? {
    val jsonStr = when {
        rawContent.contains(FILE_ATTACHMENT_MARKER) ->
            rawContent.substringAfter(FILE_ATTACHMENT_MARKER, "").trim()
        rawContent.trim().startsWith("{") && rawContent.contains("\"file_url\"") ->
            rawContent.trim()
        else -> ""
    }
    if (jsonStr.isBlank()) return null
    return runCatching {
        val obj = JSONObject(jsonStr)
        if (!obj.optString("type").equals("file", ignoreCase = true)) return null
        val fileUrl = obj.optString("file_url", "").trim()
        if (fileUrl.isEmpty()) return null
        FileAttachmentPayload(
            fileUrl = fileUrl,
            fileName = obj.optString("file_name", "Tệp đính kèm").trim().ifBlank { "Tệp đính kèm" },
            fileSize = obj.optLong("file_size", 0L).coerceAtLeast(0L),
            mimeType = obj.optString("mime_type", "application/octet-stream").trim()
                .ifBlank { "application/octet-stream" },
        )
    }.getOrNull()
}

internal fun formatFileSizeLabel(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) {
        return String.format(Locale.US, "%.1f KB", kb.coerceAtLeast(0.1))
    }
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}

internal fun copyPickedFileToTempFile(
    context: android.content.Context,
    uri: Uri,
): Triple<String, String, java.io.File> {
    val resolver = context.contentResolver
    var fileName = "attachment.bin"
    var fileSize = -1L
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0) {
                    cursor.getString(nameIdx)?.trim()?.takeIf { it.isNotEmpty() }?.let {
                        fileName = it
                    }
                }
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    fileSize = cursor.getLong(sizeIdx)
                }
            }
        }
    if (fileSize > MAX_CHAT_FILE_BYTES) {
        throw IllegalArgumentException("Tệp vượt quá giới hạn dung lượng 50 MB")
    }
    val mimeType = resolver.getType(uri)?.trim()?.takeIf { it.isNotEmpty() }
        ?: "application/octet-stream"
    val tempFile = java.io.File.createTempFile("chat_upload_", ".tmp", context.cacheDir)
    try {
        resolver.openInputStream(uri)?.use { input ->
            tempFile.outputStream().use { output ->
                val chunk = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_CHAT_FILE_BYTES) {
                        throw IllegalArgumentException("Tệp vượt quá giới hạn dung lượng 50 MB")
                    }
                    output.write(chunk, 0, read)
                }
                output.flush()
            }
        } ?: throw IllegalStateException("Không thể đọc nội dung tệp đã chọn")
        return Triple(fileName, mimeType, tempFile)
    } catch (t: Throwable) {
        runCatching { tempFile.delete() }
        throw t
    }
}

internal suspend fun downloadAndOpenChatFile(
    context: android.content.Context,
    engine: SoulLinkEngine,
    payload: FileAttachmentPayload,
): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val bytes = engine.fetchProtectedMediaBytes(payload.fileUrl)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, payload.fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, payload.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Meyin")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Không thể tạo tệp trong Download/Meyin")
        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                out.write(bytes)
            } ?: throw IllegalStateException("Không thể ghi dữ liệu tệp")
            val doneValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, doneValues, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw t
        }

        withContext(Dispatchers.Main) {
            val openIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(itemUri, payload.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(openIntent, "Mở tệp với").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(openIntent) }
                .onFailure { context.startActivity(chooser) }
            Unit
        }
    }
}

internal data class PostShareCardPayload(
    val postId: String,
    val title: String,
    val authorId: String,
    val authorName: String,
    val authorUsername: String,
    val authorAvatar: String?,
    val thumbnailUrl: String?,
    val videoUrl: String?,
    val mediaType: String,
    val imageUrls: List<String>,
) {
    val isVideo: Boolean
        get() = !videoUrl.isNullOrBlank() || mediaType.equals("video", ignoreCase = true)
}

internal fun parsePostShareCard(rawContent: String): PostShareCardPayload? {
    val jsonStr = when {
        rawContent.contains(POST_SHARE_MARKER) ->
            rawContent.substringAfter(POST_SHARE_MARKER, "").trim()
        rawContent.trim().startsWith("{") && rawContent.contains("\"post_share\"") ->
            rawContent.trim()
        else -> ""
    }
    if (jsonStr.isBlank()) return null
    return runCatching {
        val obj = JSONObject(jsonStr)
        if (!obj.optString("type").equals("post_share", ignoreCase = true)) return null
        val imgsArr = obj.optJSONArray("image_urls")
        val imgs = buildList {
            if (imgsArr != null) {
                for (i in 0 until imgsArr.length()) {
                    val item = imgsArr.optString(i, "").trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }
        PostShareCardPayload(
            postId = obj.optString("post_id", "").trim(),
            title = obj.optString("title", "").trim(),
            authorId = obj.optString("author_id", "").trim(),
            authorName = obj.optString("author_name", "Meyin").trim().ifBlank { "Meyin" },
            authorUsername = obj.optString("author_username", "").trim(),
            authorAvatar = obj.optString("author_avatar", "").trim().takeIf { it.isNotEmpty() },
            thumbnailUrl = obj.optString("thumbnail_url", "").trim().takeIf { it.isNotEmpty() },
            videoUrl = obj.optString("video_url", "").trim().takeIf { it.isNotEmpty() },
            mediaType = obj.optString("media_type", "text").trim(),
            imageUrls = imgs,
        )
    }.getOrNull()
}

internal fun sanitizeChatSharePreview(raw: String): String {
    parseFileAttachmentCard(raw)?.let { fileCard ->
        return "📎 ${fileCard.fileName}"
    }
    if (raw.contains(POST_SHARE_MARKER)) {
        return raw.substringBefore(POST_SHARE_MARKER).trim().ifBlank { "📝 Đã chia sẻ bài viết" }
    }
    val parsed = parsePostShareCard(raw)
    if (parsed != null) {
        return if (parsed.isVideo) {
            "🎬 Đã chia sẻ video: ${parsed.title.take(40)}"
        } else {
            "📝 Đã chia sẻ bài viết: ${parsed.title.take(40)}"
        }
    }
    return raw
}

@Immutable
internal data class PreviewMediaTarget(
    val sharedKey: String,
    val mediaId: String,
    val caption: String,
)

/**
 * Messenger-style unified MessagesScreen (1-1 E2EE Chat + Real-time Group Chat):
 * - Unified conversation list merging 1-1 Direct Chats and Group Chats with quick filters
 *   (`Tất cả`, `Cá nhân`, `Nhóm`).
 * - TopBar `+` action to create a Group Chat directly from the user's Friends list.
 * - `LazyColumn(reverseLayout = true)` with primitive `key` and distinct `contentType` per message type.
 * - Synchronized frame-by-frame soft keyboard sliding via `WindowInsets.ime`.
 * - GPU-only Swipe-to-Reply + `SharedTransitionLayout` fullscreen image viewer + Media3 1080p video.
 */
@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
internal enum class ConversationClearScope(
    val wireValue: String,
    val title: String,
    val description: String,
) {
    SELF(
        wireValue = "self",
        title = "Xóa ở phía tôi",
        description = "Chỉ xóa lịch sử trò chuyện trên thiết bị của bạn. Người kia vẫn thấy toàn bộ tin nhắn.",
    ),
    EVERYONE(
        wireValue = "everyone",
        title = "Xóa toàn bộ (Cả 2 bên)",
        description = "Xóa vĩnh viễn toàn bộ tin nhắn và file đính kèm trong cuộc trò chuyện này cho cả bạn và người kia.",
    ),
}

internal enum class InboxNotificationFolder {
    INTERACTION,
    SYSTEM,
}

internal fun Modifier.dismissKeyboardOnEmptyTap(
    focusManager: FocusManager,
    keyboardController: SoftwareKeyboardController?,
): Modifier = pointerInput(focusManager, keyboardController) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val downPos = down.position
        var dragged = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if ((change.position - downPos).getDistance() > viewConfiguration.touchSlop) {
                dragged = true
            }
            if (!change.pressed) {
                if (!dragged && !change.isConsumed) {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                }
                break
            }
        }
    }
}
