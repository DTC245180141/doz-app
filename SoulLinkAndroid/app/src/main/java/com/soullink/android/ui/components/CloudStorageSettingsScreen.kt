package com.soullink.android.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.soullink.android.security.ChatBackupKeyManager
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.CloudBackupSyncItemInput
import uniffi.soullink_core.CloudStatusRecord
import uniffi.soullink_core.SoulLinkEngine
import java.util.Locale

private const val MAX_CLOUD_CHUNK_BYTES = 14 * 1024 * 1024 // < 15MB per batch for Cloudflare Tunnel safety
private const val ONE_GB_BYTES = 1_073_741_824L

/**
 * Flat Material 3 screen for managing E2EE Cloud Backup & 1GB storage quota.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudStorageSettingsScreen(
    engine: SoulLinkEngine,
    userId: String,
    deviceId: String,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    var cloudStatus by remember { mutableStateOf<CloudStatusRecord?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isSyncing by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }
    var showDisableConfirmDialog by remember { mutableStateOf(false) }
    var showKeySetupDialog by remember { mutableStateOf(false) }
    var pendingEnableAfterKey by remember { mutableStateOf(false) }
    var showQuotaFullDialog by remember { mutableStateOf(false) }

    suspend fun reloadStatus() {
        isLoading = true
        val res = withContext(Dispatchers.IO) {
            runCatching { engine.fetchCloudStatus() }
        }
        res.onSuccess {
            cloudStatus = it
        }.onFailure { err ->
            feedbackMessage = err.message ?: "Không thể tải trạng thái Cloud Backup."
            feedbackIsError = true
        }
        isLoading = false
    }

    LaunchedEffect(userId) {
        reloadStatus()
    }

    suspend fun runChunkedBackupSync() {
        isSyncing = true
        feedbackMessage = null
        val res = withContext(Dispatchers.IO) {
            runCatching {
                val cached = engine.getLocalMessagesForCloudBackup()
                val items = cached.mapNotNull { msg ->
                    val encrypted = ChatBackupKeyManager.encryptPayload(
                        context = context,
                        userId = userId,
                        plaintext = msg.plaintext,
                    ) ?: return@mapNotNull null
                    CloudBackupSyncItemInput(
                        messageId = msg.id,
                        peerId = msg.peerId,
                        msgType = msg.msgType,
                        encryptedPayload = encrypted,
                        nonce = null,
                        createdAt = msg.createdAt,
                    )
                }

                var currentBatch = mutableListOf<CloudBackupSyncItemInput>()
                var currentBytes = 0
                var syncedTotal = 0L

                for (item in items) {
                    val itemBytes = item.encryptedPayload.length
                    if (currentBytes + itemBytes > MAX_CLOUD_CHUNK_BYTES && currentBatch.isNotEmpty()) {
                        val syncRes = engine.syncCloudBackupBatch(currentBatch.toList())
                        syncedTotal += syncRes.syncedCount.toLong()
                        currentBatch = mutableListOf()
                        currentBytes = 0
                    }
                    currentBatch.add(item)
                    currentBytes += itemBytes
                }

                if (currentBatch.isNotEmpty()) {
                    val syncRes = engine.syncCloudBackupBatch(currentBatch.toList())
                    syncedTotal += syncRes.syncedCount.toLong()
                }
                syncedTotal
            }
        }
        res.onSuccess { count ->
            haptics.onPinUnlockSuccess()
            feedbackMessage = "Đã đồng bộ an toàn $count tin nhắn mã hóa lên Cloud."
            feedbackIsError = false
            reloadStatus()
        }.onFailure { err ->
            haptics.onPinUnlockError()
            val msg = err.message.orEmpty()
            if (msg.contains("CLOUD_QUOTA_EXCEEDED", ignoreCase = true) || msg.contains("507")) {
                showQuotaFullDialog = true
                feedbackMessage = "Bộ nhớ Cloud 1.0 GB đã đầy. Đã dừng đồng bộ."
            } else {
                feedbackMessage = msg.ifBlank { "Đồng bộ Cloud Backup thất bại." }
            }
            feedbackIsError = true
        }
        isSyncing = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sao lưu Cloud & Dung lượng 1GB", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = {
                        haptics.onSegmentTick()
                        onBack()
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (isLoading && cloudStatus == null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else {
                val status = cloudStatus
                val usedBytes = status?.usedBytes ?: 0L
                val quotaBytes = (status?.quotaBytes ?: ONE_GB_BYTES).coerceAtLeast(1L)
                val usedMb = usedBytes / (1024.0 * 1024.0)
                val ratio = (usedBytes.toFloat() / quotaBytes.toFloat()).coerceIn(0f, 1f)

                val progressColor = when {
                    ratio >= 1f -> MaterialTheme.colorScheme.error
                    ratio > 0.8f -> Color(0xFFEA580C)
                    else -> MaterialTheme.colorScheme.primary
                }

                // Quota Progress Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (status?.enabled == true) Icons.Default.CloudDone else Icons.Default.CloudOff,
                                contentDescription = null,
                                tint = progressColor,
                            )
                            Text(
                                text = String.format(Locale.US, "Đã dùng: %.1f MB / 1.0 GB", usedMb),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = progressColor,
                            )
                        }

                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp),
                            color = progressColor,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        )

                        Text(
                            text = if (ratio >= 1f) {
                                "Đã chạm giới hạn tối đa 1.0 GB. Vui lòng dọn dẹp bớt dữ liệu cũ."
                            } else if (ratio > 0.8f) {
                                "Dung lượng sắp đầy (> 80%). Hãy cân nhắc dọn dẹp dữ liệu không cần thiết."
                            } else {
                                "Tin nhắn sao lưu được mã hóa E2EE bằng Mã khóa đoạn chat trước khi tải lên."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Toggle Cloud Backup Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Bật / Tắt Sao lưu tin nhắn lên Cloud",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = if (status?.enabled == true) {
                                        "Đang bật · Đồng bộ theo từng lô nhỏ (< 15MB)"
                                    } else {
                                        "Đang tắt · Tin nhắn chỉ lưu trên SQLite cục bộ"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = status?.enabled == true,
                                enabled = !isSyncing,
                                onCheckedChange = { wantEnable ->
                                    haptics.onSegmentTick()
                                    if (wantEnable) {
                                        val hasLocal = ChatBackupKeyManager.hasLocalKey(context, userId)
                                        if (status?.hasChatKey != true || !hasLocal) {
                                            pendingEnableAfterKey = true
                                            showKeySetupDialog = true
                                        } else {
                                            scope.launch {
                                                val updated = withContext(Dispatchers.IO) {
                                                    runCatching {
                                                        engine.updateCloudSettings(true, null, null, deviceId)
                                                    }
                                                }
                                                updated.onSuccess {
                                                    cloudStatus = it
                                                    runChunkedBackupSync()
                                                }.onFailure { err ->
                                                    feedbackMessage = err.message ?: "Không thể bật Cloud Backup."
                                                    feedbackIsError = true
                                                }
                                            }
                                        }
                                    } else {
                                        showDisableConfirmDialog = true
                                    }
                                },
                            )
                        }

                        if (status?.enabled == true) {
                            Button(
                                onClick = {
                                    haptics.onSegmentTick()
                                    if (!ChatBackupKeyManager.hasLocalKey(context, userId)) {
                                        pendingEnableAfterKey = false
                                        showKeySetupDialog = true
                                    } else {
                                        scope.launch { runChunkedBackupSync() }
                                    }
                                },
                                enabled = !isSyncing,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (isSyncing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Đang đồng bộ theo lô...")
                                } else {
                                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Đồng bộ sao lưu ngay")
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                haptics.onSegmentTick()
                                pendingEnableAfterKey = false
                                showKeySetupDialog = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Thiết lập / Đổi Mã khóa đoạn chat")
                        }
                    }
                }

                if (!feedbackMessage.isNullOrBlank()) {
                    Surface(
                        color = if (feedbackIsError) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = feedbackMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (feedbackIsError) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }
    }

    if (showDisableConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDisableConfirmDialog = false },
            title = { Text("Tắt Sao lưu Cloud?") },
            text = {
                Text("Khi tắt, tin nhắn mới sẽ chỉ được lưu trên SQLite cục bộ của thiết bị này và bị xóa khỏi server ngay sau khi nhận.")
            },
            confirmButton = {
                Button(onClick = {
                    showDisableConfirmDialog = false
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            runCatching { engine.updateCloudSettings(false, null, null, null) }
                        }
                        res.onSuccess {
                            cloudStatus = it
                            feedbackMessage = "Đã tắt Sao lưu Cloud. Tin nhắn chỉ lưu cục bộ."
                            feedbackIsError = false
                        }.onFailure { err ->
                            feedbackMessage = err.message ?: "Không thể tắt Sao lưu Cloud."
                            feedbackIsError = true
                        }
                    }
                }) {
                    Text("Xác nhận tắt")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisableConfirmDialog = false }) {
                    Text("Hủy")
                }
            },
        )
    }

    if (showQuotaFullDialog) {
        AlertDialog(
            onDismissRequest = { showQuotaFullDialog = false },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Đầy bộ nhớ Cloud 1.0 GB") },
            text = {
                Text("Dung lượng sao lưu đã chạm trần 1.0 GB. Quá trình đồng bộ đã dừng lại. Bạn có thể tắt sao lưu Cloud hoặc dọn dẹp dữ liệu cũ.")
            },
            confirmButton = {
                Button(onClick = {
                    showQuotaFullDialog = false
                    showDisableConfirmDialog = true
                }) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Dọn dẹp / Tắt Cloud")
                }
            },
            dismissButton = {
                TextButton(onClick = { showQuotaFullDialog = false }) {
                    Text("Đóng")
                }
            },
        )
    }

    if (showKeySetupDialog) {
        ChatBackupKeySetupDialog(
            onDismiss = {
                showKeySetupDialog = false
                pendingEnableAfterKey = false
            },
            onConfirm = { passphrase ->
                showKeySetupDialog = false
                scope.launch {
                    val bundle = withContext(Dispatchers.IO) {
                        ChatBackupKeyManager.deriveAndSaveKey(context, userId, passphrase)
                    }
                    val res = withContext(Dispatchers.IO) {
                        runCatching {
                            engine.updateCloudSettings(
                                cloudBackupEnabled = if (pendingEnableAfterKey) true else null,
                                chatKeySalt = bundle.saltB64,
                                chatKeyVerifier = bundle.verifierB64,
                                activeDeviceId = deviceId,
                            )
                        }
                    }
                    res.onSuccess { updated ->
                        cloudStatus = updated
                        feedbackMessage = "Đã lưu Mã khóa đoạn chat an toàn trên thiết bị."
                        feedbackIsError = false
                        if (pendingEnableAfterKey) {
                            pendingEnableAfterKey = false
                            runChunkedBackupSync()
                        }
                    }.onFailure { err ->
                        feedbackMessage = err.message ?: "Không thể lưu Mã khóa đoạn chat."
                        feedbackIsError = true
                    }
                }
            },
        )
    }
}

@Composable
fun ChatBackupKeySetupDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var passphrase by rememberSaveable { mutableStateOf("") }
    var confirmPassphrase by rememberSaveable { mutableStateOf("") }
    var acknowledgedWarning by rememberSaveable { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Thiết lập Mã khóa đoạn chat", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = "Nếu quên Mã khóa đoạn chat này, dữ liệu sao lưu trên Cloud sẽ vĩnh viễn không thể giải mã được.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        errorMsg = null
                    },
                    label = { Text("Mã khóa đoạn chat (tối thiểu 6 ký tự)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = confirmPassphrase,
                    onValueChange = {
                        confirmPassphrase = it
                        errorMsg = null
                    },
                    label = { Text("Nhập lại Mã khóa đoạn chat") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Checkbox(
                        checked = acknowledgedWarning,
                        onCheckedChange = { acknowledgedWarning = it },
                    )
                    Text(
                        text = "Tôi đã lưu lại mã khôi phục và hiểu rõ cảnh báo trên.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (errorMsg != null) {
                    Text(
                        text = errorMsg.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val clean = passphrase.trim()
                    if (clean.length < 6) {
                        errorMsg = "Mã khóa phải có ít nhất 6 ký tự."
                        return@Button
                    }
                    if (clean != confirmPassphrase.trim()) {
                        errorMsg = "Mã khóa nhập lại không khớp."
                        return@Button
                    }
                    if (!acknowledgedWarning) {
                        errorMsg = "Vui lòng xác nhận đã lưu mã khôi phục."
                        return@Button
                    }
                    onConfirm(clean)
                },
            ) {
                Text("Lưu Mã khóa")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        },
    )
}
