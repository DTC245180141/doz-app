package com.soullink.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine

private val OledSurface = Color(0xFF0A0A0D)
private val OledCard = Color(0xFF141419)
private val OledBorder = Color(0xFF272732)
private val OledAccent = Color(0xFF7C6BFF)

/**
 * Bottom Sheet tạo / cập nhật mã PIN 6 số cho Zero-Knowledge Encrypted Key Backup.
 * Mã PIN không bao giờ được gửi lên server; khóa X25519 được mã hóa cục bộ bằng Argon2id + ChaCha20-Poly1305.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateE2eePinBackupSheet(
    engine: SoulLinkEngine,
    onDismiss: () -> Unit,
    onBackupSuccess: () -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = {
            if (!loading) {
                runCatching { engine.markPinKeyBackupPrompted() }
                onDismiss()
            }
        },
        sheetState = sheetState,
        containerColor = OledSurface,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .background(OledAccent.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                        .border(1.dp, OledAccent.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = OledAccent,
                    )
                }
                Column {
                    Text(
                        text = "Đặt mã PIN sao lưu",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = "Đổi máy vẫn đọc được tin nhắn cũ",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF9CA3AF),
                    )
                }
            }

            Surface(
                color = OledCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, OledBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Mã PIN 6 số giúp bảo vệ tin nhắn cũ khi bạn đổi điện thoại. Chỉ mình bạn biết mã PIN này.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFD1D5DB),
                    modifier = Modifier.padding(12.dp),
                )
            }

            OutlinedTextField(
                value = pin,
                onValueChange = { raw ->
                    val filtered = raw.filter { it.isDigit() }.take(6)
                    pin = filtered
                    errorMessage = null
                },
                label = { Text("Nhập mã PIN 6 số") },
                placeholder = { Text("••••••") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OledAccent,
                    unfocusedBorderColor = OledBorder,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedLabelColor = OledAccent,
                    unfocusedLabelColor = Color(0xFF9CA3AF),
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = confirmPin,
                onValueChange = { raw ->
                    val filtered = raw.filter { it.isDigit() }.take(6)
                    confirmPin = filtered
                    errorMessage = null
                },
                label = { Text("Nhập lại mã PIN 6 số") },
                placeholder = { Text("••••••") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OledAccent,
                    unfocusedBorderColor = OledBorder,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedLabelColor = OledAccent,
                    unfocusedLabelColor = Color(0xFF9CA3AF),
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            errorMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFFF6B6B),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        haptics.onSegmentTick()
                        runCatching { engine.markPinKeyBackupPrompted() }
                        onDismiss()
                    },
                    enabled = !loading,
                    border = BorderStroke(1.dp, OledBorder),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Để sau", color = Color(0xFFD1D5DB))
                }

                Button(
                    onClick = {
                        if (pin.length != 6) {
                            errorMessage = "Vui lòng nhập đủ 6 chữ số."
                            haptics.onPinUnlockError()
                            return@Button
                        }
                        if (pin != confirmPin) {
                            errorMessage = "Mã PIN xác nhận không khớp."
                            haptics.onPinUnlockError()
                            return@Button
                        }
                        loading = true
                        errorMessage = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { engine.createPinKeyBackup(pin) }
                            }
                            loading = false
                            result.onSuccess {
                                haptics.onPinUnlockSuccess()
                                onBackupSuccess()
                            }.onFailure { err ->
                                haptics.onPinUnlockError()
                                errorMessage = err.message?.takeIf { it.isNotBlank() }
                                    ?: "Không thể sao lưu khóa lúc này. Vui lòng thử lại."
                            }
                        }
                    },
                    enabled = !loading && pin.length == 6 && confirmPin.length == 6,
                    colors = ButtonDefaults.buttonColors(containerColor = OledAccent),
                    modifier = Modifier.weight(1.3f),
                ) {
                    if (loading) {
                        MeyinLoadingIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("Lưu mã PIN", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

/**
 * Dialog khôi phục tin nhắn cũ bằng mã PIN 6 số khi đăng nhập trên thiết bị mới.
 * Tự động thích ứng theo Light Mode / Dark OLED Mode của ứng dụng.
 */
@Composable
fun RestoreE2eePinBackupDialog(
    engine: SoulLinkEngine,
    onDismissSkip: () -> Unit,
    onRestored: (publicKeyB64: String) -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val dialogSurface = if (isDark) OledSurface else Color.White
    val dialogBorder = if (isDark) OledBorder else Color(0xFFE5E7EB)
    val titleColor = if (isDark) Color.White else Color(0xFF111827)
    val subtitleColor = if (isDark) Color(0xFF9CA3AF) else Color(0xFF6B7280)
    val bodyColor = if (isDark) Color(0xFFD1D5DB) else Color(0xFF374151)
    val inputBg = if (isDark) OledCard else Color(0xFFF3F4F6)
    val inputBorderUnfocused = if (isDark) OledBorder else Color(0xFFD1D5DB)
    val inputBorderFocused = if (isDark) Color(0xFF9D7BFF) else Color(0xFF8B5CF6)
    val accentIconBg = if (isDark) Color(0xFF8B5CF6).copy(alpha = 0.18f) else Color(0xFFF3E8FF)
    val accentIconTint = if (isDark) Color(0xFFC084FC) else Color(0xFF8B5CF6)
    var pin by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val canSubmit = !loading && pin.length == 6
    val pinkPurpleGradient = Brush.horizontalGradient(
        colors = listOf(Color(0xFFF43F5E), Color(0xFF9D7BFF)),
    )
    val disabledGradient = Brush.horizontalGradient(
        colors = listOf(
            Color(0xFFF43F5E).copy(alpha = 0.4f),
            Color(0xFF9D7BFF).copy(alpha = 0.4f),
        ),
    )

    Dialog(
        onDismissRequest = {
            if (!loading) {
                runCatching { engine.markPinKeyBackupPrompted() }
                onDismissSkip()
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = !loading,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            color = dialogSurface,
            contentColor = titleColor,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, dialogBorder),
            tonalElevation = if (isDark) 0.dp else 4.dp,
            shadowElevation = if (isDark) 0.dp else 8.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(accentIconBg, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Restore,
                            contentDescription = null,
                            tint = accentIconTint,
                        )
                    }
                    Column {
                        Text(
                            text = "Khôi phục tin nhắn cũ",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = titleColor,
                        )
                        Text(
                            text = "Phát hiện thiết bị mới",
                            style = MaterialTheme.typography.labelSmall,
                            color = subtitleColor,
                        )
                    }
                }

                Text(
                    text = "Nhập mã PIN 6 số bạn đã tạo trước đó để khôi phục toàn bộ lịch sử tin nhắn.",
                    style = MaterialTheme.typography.bodySmall,
                    color = bodyColor,
                )

                OutlinedTextField(
                    value = pin,
                    onValueChange = { raw ->
                        pin = raw.filter { it.isDigit() }.take(6)
                        errorMessage = null
                    },
                    label = { Text("Mã PIN 6 số") },
                    placeholder = {
                        Text(
                            text = "••••••",
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                            color = subtitleColor,
                        )
                    },
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(
                        textAlign = TextAlign.Center,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        letterSpacing = 8.sp,
                        color = titleColor,
                    ),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = inputBg,
                        unfocusedContainerColor = inputBg,
                        focusedBorderColor = inputBorderFocused,
                        unfocusedBorderColor = inputBorderUnfocused,
                        focusedTextColor = titleColor,
                        unfocusedTextColor = titleColor,
                        focusedLabelColor = inputBorderFocused,
                        unfocusedLabelColor = subtitleColor,
                        cursorColor = inputBorderFocused,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                errorMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isDark) Color(0xFFFF6B6B) else Color(0xFFDC2626),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            runCatching { engine.markPinKeyBackupPrompted() }
                            onDismissSkip()
                        },
                        enabled = !loading,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, dialogBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                    ) {
                        Text(
                            text = "Bỏ qua tạm",
                            color = bodyColor,
                            fontWeight = FontWeight.Medium,
                        )
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (canSubmit) pinkPurpleGradient else disabledGradient)
                            .clickable(enabled = canSubmit) {
                                if (pin.length != 6) {
                                    errorMessage = "Vui lòng nhập đủ 6 chữ số."
                                    haptics.onPinUnlockError()
                                    return@clickable
                                }
                                loading = true
                                errorMessage = null
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching { engine.restorePinKeyBackup(pin) }
                                    }
                                    loading = false
                                    result.onSuccess { pubKey ->
                                        haptics.onPinUnlockSuccess()
                                        onRestored(pubKey)
                                    }.onFailure { err ->
                                        haptics.onPinUnlockError()
                                        errorMessage = err.message?.takeIf { it.isNotBlank() }
                                            ?: "Mã PIN không đúng hoặc không thể khôi phục."
                                    }
                                }
                            },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (loading) {
                                MeyinLoadingIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = "Khôi phục",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}
