package com.soullink.android.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.soullink.android.ui.media.EqPresetGroup
import com.soullink.android.ui.media.MusicEqPreset
import com.soullink.android.ui.media.MusicEqualizerManager
import kotlin.math.roundToInt

private val EqSheetBg = Color(0xFF0A0A0C)
private val EqCardBg = Color(0xFF141418)
private val EqBorder = Color(0xFF26262E)
private val EqMuted = Color(0xFF8E8E93)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MusicEqualizerBottomSheet(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        MusicEqualizerManager.ensureInitialized(context)
    }

    val eqState by MusicEqualizerManager.state.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var showSaveDialog by remember { mutableStateOf(false) }
    var saveNameInput by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<MusicEqPreset?>(null) }
    var renameInput by remember { mutableStateOf("") }

    val popularPresets = remember {
        MusicEqualizerManager.DEFAULT_PRESETS.filter { it.group == EqPresetGroup.POPULAR }
    }
    val advancedPresets = remember {
        MusicEqualizerManager.DEFAULT_PRESETS.filter { it.group == EqPresetGroup.ADVANCED }
    }
    val isCustomLimitReached = eqState.customPresets.size >= MusicEqualizerManager.MAX_CUSTOM_PRESETS

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = EqSheetBg,
        contentColor = Color.White,
        scrimColor = Color.Black.copy(alpha = 0.56f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color(0xFF1C1C22), CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = if (eqState.isEnabled) Color.White else EqMuted,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "Bộ chỉnh âm 10-band EQ",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Text(
                            text = if (!eqState.isHardwareSupported) {
                                "Thiết bị không hỗ trợ DynamicsProcessing"
                            } else if (eqState.isEnabled) {
                                "Đang bật • Limiter chống rè"
                            } else {
                                "Đang tắt"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = EqMuted,
                        )
                    }
                }
                Switch(
                    checked = eqState.isEnabled,
                    onCheckedChange = { enabled ->
                        MusicEqualizerManager.setEnabled(context, enabled)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = Color.White,
                        uncheckedThumbColor = Color(0xFFB0B0B8),
                        uncheckedTrackColor = Color(0xFF23232A),
                    ),
                )
            }

            HorizontalDivider(color = EqBorder, thickness = 0.6.dp)

            // Preset group: Phổ biến (6)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Phổ biến",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = EqMuted,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    popularPresets.forEach { preset ->
                        EqPresetChip(
                            label = preset.name,
                            selected = eqState.selectedPresetId == preset.id,
                            onClick = { MusicEqualizerManager.selectPreset(context, preset) },
                        )
                    }
                }
            }

            // Preset group: Nâng cao (4)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Nâng cao",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = EqMuted,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    advancedPresets.forEach { preset ->
                        EqPresetChip(
                            label = preset.name,
                            selected = eqState.selectedPresetId == preset.id,
                            onClick = { MusicEqualizerManager.selectPreset(context, preset) },
                        )
                    }
                }
            }

            // Preset group: Của tôi (tối đa 3)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Của tôi (${eqState.customPresets.size}/${MusicEqualizerManager.MAX_CUSTOM_PRESETS})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = EqMuted,
                    )
                    if (isCustomLimitReached) {
                        Text(
                            text = "Đã đạt giới hạn 3 EQ",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFFB74D),
                        )
                    }
                }
                if (eqState.customPresets.isEmpty()) {
                    Text(
                        text = "Chưa có EQ tùy chỉnh. Chỉnh thanh trượt rồi bấm \"+ Lưu EQ\".",
                        style = MaterialTheme.typography.labelSmall,
                        color = EqMuted,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        eqState.customPresets.forEach { preset ->
                            EqCustomPresetChip(
                                label = preset.name,
                                selected = eqState.selectedPresetId == preset.id,
                                onClick = { MusicEqualizerManager.selectPreset(context, preset) },
                                onRename = {
                                    renameTarget = preset
                                    renameInput = preset.name
                                },
                                onDelete = {
                                    MusicEqualizerManager.deleteCustomPreset(context, preset.id)
                                },
                            )
                        }
                    }
                }
            }

            // 10-band vertical sliders wrapped in LazyRow
            Surface(
                color = EqCardBg,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(0.6.dp, EqBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    itemsIndexed(
                        items = MusicEqualizerManager.BAND_LABELS,
                        key = { index, label -> "eq_band_${index}_$label" },
                        contentType = { _, _ -> "eq_band_slider" },
                    ) { index, freqLabel ->
                        val gain = eqState.bandGainsDb.getOrElse(index) { 0f }
                        val rounded = gain.roundToInt()
                        val gainText = when {
                            rounded > 0 -> "+$rounded"
                            else -> "$rounded"
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.width(50.dp),
                        ) {
                            Text(
                                text = gainText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (eqState.isEnabled) Color.White else EqMuted,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                            VerticalEqSlider(
                                value = gain,
                                onValueChange = { next ->
                                    MusicEqualizerManager.updateBandGain(context, index, next)
                                },
                                enabled = eqState.isEnabled,
                                valueRange = MusicEqualizerManager.MIN_GAIN_DB..MusicEqualizerManager.MAX_GAIN_DB,
                            )
                            Text(
                                text = freqLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = EqMuted,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Footer Actions: + Lưu EQ & Đặt lại
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { MusicEqualizerManager.resetToMeyinEq(context) },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.8.dp, EqBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Đặt lại", fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = {
                        if (isCustomLimitReached) {
                            Toast.makeText(
                                context,
                                "Đã đạt giới hạn tối đa 3 EQ tùy chỉnh, hãy xóa bớt để thêm mới",
                                Toast.LENGTH_SHORT,
                            ).show()
                        } else {
                            saveNameInput = ""
                            showSaveDialog = true
                        }
                    },
                    enabled = !isCustomLimitReached,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color.Black,
                        disabledContainerColor = Color(0xFF23232A),
                        disabledContentColor = EqMuted,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Lưu EQ", fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = EqCardBg,
            titleContentColor = Color.White,
            title = { Text("Lưu EQ tùy chỉnh") },
            text = {
                OutlinedTextField(
                    value = saveNameInput,
                    onValueChange = { saveNameInput = it.take(24) },
                    label = { Text("Tên bộ EQ") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = EqBorder,
                        focusedLabelColor = Color.White,
                        unfocusedLabelColor = EqMuted,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val res = MusicEqualizerManager.saveCustomPreset(context, saveNameInput)
                        res.onSuccess {
                            showSaveDialog = false
                            Toast.makeText(context, "Đã lưu \"${it.name}\"", Toast.LENGTH_SHORT).show()
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "Không thể lưu EQ", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Text("Lưu", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Hủy", color = EqMuted)
                }
            },
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = EqCardBg,
            titleContentColor = Color.White,
            title = { Text("Đổi tên EQ") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it.take(24) },
                    label = { Text("Tên mới") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = EqBorder,
                        focusedLabelColor = Color.White,
                        unfocusedLabelColor = EqMuted,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (MusicEqualizerManager.renameCustomPreset(context, target.id, renameInput)) {
                            renameTarget = null
                        } else {
                            Toast.makeText(context, "Tên không được để trống", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) {
                    Text("Cập nhật", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Hủy", color = EqMuted)
                }
            },
        )
    }
}

@Composable
private fun EqPresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) Color.White else Color(0xFF18181F),
        border = BorderStroke(0.7.dp, if (selected) Color.White else EqBorder),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.Black else Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun EqCustomPresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) Color.White else Color(0xFF18181F),
        border = BorderStroke(0.7.dp, if (selected) Color.White else EqBorder),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) Color.Black else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(
                onClick = onRename,
                modifier = Modifier.size(24.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Đổi tên EQ",
                    tint = if (selected) Color.Black.copy(alpha = 0.7f) else EqMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(24.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Xóa EQ",
                    tint = if (selected) Color.Black.copy(alpha = 0.75f) else EqMuted,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun VerticalEqSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    enabled: Boolean,
    valueRange: ClosedFloatingPointRange<Float>,
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        enabled = enabled,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = Color.White,
            inactiveTrackColor = Color(0xFF2C2C34),
            disabledThumbColor = Color(0xFF48484E),
            disabledActiveTrackColor = Color(0xFF48484E),
            disabledInactiveTrackColor = Color(0xFF1F1F24),
        ),
        modifier = Modifier
            .graphicsLayer {
                rotationZ = 270f
                transformOrigin = TransformOrigin(0f, 0f)
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(
                    Constraints(
                        minWidth = constraints.minHeight,
                        maxWidth = constraints.maxHeight,
                        minHeight = constraints.minWidth,
                        maxHeight = constraints.maxHeight,
                    ),
                )
                layout(placeable.height, placeable.width) {
                    placeable.place(-placeable.width, 0)
                }
            }
            .width(150.dp)
            .height(32.dp),
    )
}
