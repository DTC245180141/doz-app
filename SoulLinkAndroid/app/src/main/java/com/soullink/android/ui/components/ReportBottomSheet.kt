package com.soullink.android.ui.components

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.theme.IosDivider
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine

private data class ReportReasonOption(
    val id: String,
    val label: String,
    val severityLevel: String,
    val isCritical: Boolean,
)

private val CRITICAL_REPORT_REASONS = listOf(
    ReportReasonOption(
        id = "critical_nsfw",
        label = "Video/File khiêu dâm 18+++",
        severityLevel = "critical_media",
        isCritical = true,
    ),
    ReportReasonOption(
        id = "critical_hate_war",
        label = "Nội dung thù địch / chiến tranh / bạo lực",
        severityLevel = "critical_media",
        isCritical = true,
    ),
    ReportReasonOption(
        id = "critical_ethics",
        label = "Vi phạm đạo đức con người",
        severityLevel = "critical_media",
        isCritical = true,
    ),
)

private val OTHER_REPORT_REASONS = listOf(
    ReportReasonOption(
        id = "fraud_scam",
        label = "Lừa đảo / Gian lận tài sản",
        severityLevel = "fraud_or_spam",
        isCritical = false,
    ),
    ReportReasonOption(
        id = "harassment_text",
        label = "Quấy rối / Xúc phạm bằng văn bản",
        severityLevel = "low_text",
        isCritical = false,
    ),
    ReportReasonOption(
        id = "spam",
        label = "Spam / Quấy nhiễu",
        severityLevel = "fraud_or_spam",
        isCritical = false,
    ),
)

private const val MAX_EVIDENCE_BYTES = 10L * 1024L * 1024L

private fun readEvidencePayload(
    context: Context,
    uri: Uri,
): Triple<String, String, ByteArray> {
    val resolver = context.contentResolver
    val mimeType = resolver.getType(uri)?.trim().orEmpty().ifEmpty { "application/octet-stream" }
    var fileName = "evidence_${System.currentTimeMillis()}"
    var reportedSize = -1L
    resolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
        null,
        null,
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIdx >= 0) {
                cursor.getString(nameIdx)?.trim()?.takeIf { it.isNotEmpty() }?.let { fileName = it }
            }
            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                reportedSize = cursor.getLong(sizeIdx)
            }
        }
    }
    if (reportedSize > MAX_EVIDENCE_BYTES) {
        throw IllegalArgumentException("Tệp bằng chứng vượt quá giới hạn 10 MB.")
    }
    val bytes = resolver.openInputStream(uri)?.use { input ->
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream(
            if (reportedSize in 1L..MAX_EVIDENCE_BYTES) reportedSize.toInt() else 16_384,
        )
        var totalRead = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            totalRead += read
            if (totalRead > MAX_EVIDENCE_BYTES) {
                throw IllegalArgumentException("Tệp bằng chứng vượt quá giới hạn 10 MB.")
            }
            out.write(buffer, 0, read)
        }
        out.toByteArray()
    } ?: error("Không thể đọc tệp bằng chứng đã chọn.")
    return Triple(fileName, mimeType, bytes)
}

/**
 * BottomSheet Báo cáo vi phạm phân cấp (Material 3 bề mặt đặc, không blur).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportBottomSheet(
    engine: SoulLinkEngine,
    reportedUserId: String,
    reportedDisplayName: String,
    targetType: String,
    onDismiss: () -> Unit,
    onSubmitted: (String) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedOption by remember { mutableStateOf<ReportReasonOption?>(null) }
    var detailNote by remember { mutableStateOf("") }
    val selectedUris = remember { mutableStateListOf<Uri>() }
    var isSubmitting by remember { mutableStateOf(false) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5),
    ) { uris ->
        if (uris.isNotEmpty()) {
            val remainingSlots = (5 - selectedUris.size).coerceAtLeast(0)
            uris.filterNot { selectedUris.contains(it) }
                .take(remainingSlots)
                .forEach { selectedUris.add(it) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Flag,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Báo cáo vi phạm",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Đối tượng: $reportedDisplayName",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            IosDivider()
            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Vi phạm nghiêm trọng (Tự động gắn cờ khẩn cấp)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                CRITICAL_REPORT_REASONS.forEach { option ->
                    ReportOptionRow(
                        option = option,
                        selected = selectedOption?.id == option.id,
                        enabled = !isSubmitting,
                        onSelect = {
                            haptics.onSegmentTick()
                            selectedOption = option
                        },
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Lừa đảo & Vi phạm khác",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                OTHER_REPORT_REASONS.forEach { option ->
                    ReportOptionRow(
                        option = option,
                        selected = selectedOption?.id == option.id,
                        enabled = !isSubmitting,
                        onSelect = {
                            haptics.onSegmentTick()
                            selectedOption = option
                        },
                    )
                }

                OutlinedTextField(
                    value = detailNote,
                    onValueChange = { detailNote = it },
                    label = { Text("Mô tả chi tiết bổ sung (tùy chọn)") },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !isSubmitting,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedButton(
                    onClick = {
                        haptics.onSegmentTick()
                        mediaPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                        )
                    },
                    enabled = !isSubmitting && selectedUris.size < 5,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Default.AddPhotoAlternate,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Thêm ảnh chụp màn hình / Video bằng chứng (${selectedUris.size}/5)")
                }

                if (selectedUris.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        items(
                            items = selectedUris,
                            key = { it.toString() },
                            contentType = { "report_attachment_uri" },
                        ) { uri ->
                            val isVideo = remember(uri) {
                                context.contentResolver.getType(uri)?.startsWith("video/") == true
                            }
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            ) {
                                AsyncImage(
                                    model = uri,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (isVideo) {
                                    Icon(
                                        imageVector = Icons.Default.PlayCircle,
                                        contentDescription = "Video",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier
                                            .size(26.dp)
                                            .align(Alignment.Center),
                                    )
                                }
                                IconButton(
                                    onClick = { if (!isSubmitting) selectedUris.remove(uri) },
                                    modifier = Modifier
                                        .size(24.dp)
                                        .align(Alignment.TopEnd)
                                        .padding(2.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Xóa",
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (diagnosticError != null) {
                    InlineErrorDiagnosticText(
                        error = diagnosticError,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = {
                    val chosen = selectedOption ?: return@Button
                    scope.launch {
                        isSubmitting = true
                        diagnosticError = null
                        try {
                            val uploadedUrls = mutableListOf<String>()
                            for (uri in selectedUris.toList()) {
                                val (fileName, mimeType, bytes) = withContext(Dispatchers.IO) {
                                    readEvidencePayload(context, uri)
                                }
                                val url = withContext(Dispatchers.IO) {
                                    engine.uploadReportEvidenceBytes(fileName, mimeType, bytes)
                                }
                                uploadedUrls.add(url)
                            }
                            val combinedReason = buildString {
                                append(chosen.label)
                                val extra = detailNote.trim()
                                if (extra.isNotEmpty()) {
                                    append(" — ")
                                    append(extra)
                                }
                            }
                            withContext(Dispatchers.IO) {
                                engine.submitUserReport(
                                    reportedUserId = reportedUserId,
                                    targetType = targetType,
                                    severityLevel = chosen.severityLevel,
                                    reason = combinedReason,
                                    evidenceUrls = uploadedUrls,
                                )
                            }
                            haptics.onPinUnlockSuccess()
                            onSubmitted("Cảm ơn bạn đã báo cáo. Hệ thống đã tiếp nhận và sẽ xử lý sớm nhất.")
                        } catch (e: Exception) {
                            haptics.onPinUnlockError()
                            val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                            diagnosticError = e.toDiagnosticError(
                                featureName = "User_Report",
                                endpointOrSource = "$baseUrl/api/v1/reports",
                            )
                        } finally {
                            isSubmitting = false
                        }
                    }
                },
                enabled = !isSubmitting && selectedOption != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                if (isSubmitting) {
                    MeyinLoadingIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                } else {
                    Text("Gửi báo cáo")
                }
            }
        }
    }
}

@Composable
private fun ReportOptionRow(
    option: ReportReasonOption,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    Surface(
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onSelect),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RadioButton(
                selected = selected,
                onClick = onSelect,
                enabled = enabled,
            )
            Text(
                text = option.label,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
