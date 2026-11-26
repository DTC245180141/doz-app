package com.soullink.android.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.soullink.android.security.ChatBackupKeyManager
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uniffi.soullink_core.SoulLinkEngine
import java.io.File
import java.time.Duration
import java.time.Instant

/**
 * Flat Material 3 screen shown when `is_locked_grace_period == true` (7-day grace window
 * before permanent account deletion).
 */
@Composable
fun GracePeriodScreen(
    engine: SoulLinkEngine,
    userId: String,
    graceExpiresAtIso: String?,
    onReactivated: () -> Unit,
    onLogout: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    var isDownloading by remember { mutableStateOf(false) }
    var isReactivating by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    val remainingText = remember(graceExpiresAtIso) {
        if (graceExpiresAtIso.isNullOrBlank()) {
            "Trong vòng 7 ngày ân hạn"
        } else {
            runCatching {
                val expires = Instant.parse(graceExpiresAtIso)
                val diff = Duration.between(Instant.now(), expires)
                if (diff.isNegative || diff.isZero) {
                    "Sắp hết hạn"
                } else {
                    val days = diff.toDays()
                    val hours = diff.toHours() % 24
                    "Còn lại: $days ngày $hours giờ"
                }
            }.getOrDefault("Hết hạn lúc: $graceExpiresAtIso")
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(56.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Tài khoản đang trong chế độ ân hạn 7 ngày",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "$remainingText trước khi toàn bộ dữ liệu và tài khoản bị xóa vĩnh viễn.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(14.dp),
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = {
                    haptics.onSegmentTick()
                    scope.launch {
                        isReactivating = true
                        statusMessage = null
                        val res = withContext(Dispatchers.IO) {
                            runCatching { engine.reactivateAccount() }
                        }
                        res.onSuccess {
                            haptics.onPinUnlockSuccess()
                            onReactivated()
                        }.onFailure { err ->
                            haptics.onPinUnlockError()
                            statusMessage = err.message ?: "Không thể khôi phục tài khoản lúc này."
                            statusIsError = true
                        }
                        isReactivating = false
                    }
                },
                enabled = !isReactivating && !isDownloading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isReactivating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text("Khôi phục hoạt động tài khoản ngay")
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = {
                    haptics.onSegmentTick()
                    scope.launch {
                        isDownloading = true
                        statusMessage = null
                        val res = withContext(Dispatchers.IO) {
                            runCatching {
                                val exportedArray = JSONArray()
                                var before: String? = null
                                do {
                                    val page = engine.exportChatBackup(before, 200L)
                                    for (item in page.items) {
                                        val rawPayload = item.encryptedPayload ?: item.ciphertext
                                        val decrypted = ChatBackupKeyManager.decryptPayload(
                                            context = context,
                                            userId = userId,
                                            encryptedB64 = rawPayload,
                                        )
                                        exportedArray.put(
                                            JSONObject().apply {
                                                put("id", item.id)
                                                put("sender_id", item.senderId)
                                                put("receiver_id", item.receiverId)
                                                put("msg_type", item.msgType)
                                                put("created_at", item.createdAt)
                                                put("encrypted_payload", rawPayload)
                                                if (decrypted != null) {
                                                    put("decrypted_text", decrypted)
                                                }
                                            },
                                        )
                                    }
                                    before = page.nextBefore
                                } while (page.hasMore && before != null)

                                val exportDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "exports")
                                exportDir.mkdirs()
                                val outFile = File(exportDir, "soullink_backup_${System.currentTimeMillis()}.json")
                                outFile.writeText(exportedArray.toString(2), Charsets.UTF_8)
                                outFile.absolutePath to exportedArray.length()
                            }
                        }
                        res.onSuccess { (path, count) ->
                            haptics.onPinUnlockSuccess()
                            statusMessage = "Đã tải $count bản ghi sao lưu về: $path"
                            statusIsError = false
                        }.onFailure { err ->
                            haptics.onPinUnlockError()
                            statusMessage = err.message ?: "Không thể tải dữ liệu sao lưu."
                            statusIsError = true
                        }
                        isDownloading = false
                    }
                },
                enabled = !isDownloading && !isReactivating,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isDownloading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text("Tải toàn bộ dữ liệu về máy")
            }

            if (!statusMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    color = if (statusIsError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = statusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (statusIsError) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            TextButton(onClick = onLogout) {
                Text("Đăng xuất")
            }
        }
    }
}
