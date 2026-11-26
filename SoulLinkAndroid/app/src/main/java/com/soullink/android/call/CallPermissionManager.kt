package com.soullink.android.call

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Ngữ cảnh kích hoạt xin quyền Nghe gọi:
 * - [VOICE_CALL]: Người dùng bấm nút Gọi thoại.
 * - [VIDEO_CALL]: Người dùng bấm nút Gọi video.
 * - [INCOMING_CALL]: Người dùng nhận cuộc gọi đến (hoặc mở màn hình cuộc gọi đến).
 */
enum class CallTriggerMode {
    VOICE_CALL,
    VIDEO_CALL,
    INCOMING_CALL,
}

/**
 * Ảnh chụp nhanh trạng thái toàn bộ cụm quyền Nghe gọi trên Android 13+ (minSdk 33).
 */
@Immutable
data class CallPermissionSnapshot(
    val hasRecordAudio: Boolean,
    val hasCamera: Boolean,
    val hasBluetoothConnect: Boolean,
    val hasPostNotifications: Boolean,
    val missingPermissions: List<String>,
) {
    val allGranted: Boolean
        get() = missingPermissions.isEmpty()

    /**
     * Kiểm tra điều kiện tối thiểu để cuộc gọi có thể vận hành:
     * - Mọi cuộc gọi đều bắt buộc quyền Microphone ([Manifest.permission.RECORD_AUDIO]).
     * - Cuộc gọi video cần thêm quyền Camera ([Manifest.permission.CAMERA]).
     */
    fun canStartCall(mode: CallTriggerMode): Boolean = when (mode) {
        CallTriggerMode.VIDEO_CALL -> hasRecordAudio && hasCamera
        CallTriggerMode.VOICE_CALL,
        CallTriggerMode.INCOMING_CALL,
        -> hasRecordAudio
    }
}

private data class PendingCallPermissionRequest(
    val mode: CallTriggerMode,
    val onReady: (CallPermissionSnapshot) -> Unit,
)

private data class CallPermissionDialogState(
    val mode: CallTriggerMode,
    val deniedPermissions: List<String>,
    val isPermanentlyDenied: Boolean,
    val onReadyAfterSettings: ((CallPermissionSnapshot) -> Unit)? = null,
)

/**
 * Helper tập trung kiểm tra, xin quyền Runtime và điều hướng Cài đặt hệ thống cho hệ thống
 * Nghe gọi (Voice/Video Call) trên Android 13+ (minSdk 33).
 *
 * Cụm quyền Runtime được kiểm tra & yêu cầu đồng bộ ngay lần đầu bấm Gọi / Nhận cuộc gọi:
 * - `android.permission.RECORD_AUDIO`
 * - `android.permission.CAMERA`
 * - `android.permission.BLUETOOTH_CONNECT`
 * - `android.permission.POST_NOTIFICATIONS`
 */
object CallPermissionManager {

    private const val PREFS_NAME = "soullink_call_permissions"
    private const val KEY_REQUESTED_PREFIX = "requested_"

    val ALL_CALL_RUNTIME_PERMISSIONS: List<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.CAMERA)
        add(Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun isPermissionGranted(context: Context, permission: String): Boolean {
        if (permission == Manifest.permission.POST_NOTIFICATIONS &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        ) {
            return true
        }
        return ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun checkPermissions(context: Context): CallPermissionSnapshot {
        val hasAudio = isPermissionGranted(context, Manifest.permission.RECORD_AUDIO)
        val hasCam = isPermissionGranted(context, Manifest.permission.CAMERA)
        val hasBluetooth = isPermissionGranted(context, Manifest.permission.BLUETOOTH_CONNECT)
        val hasNotifications = isPermissionGranted(context, Manifest.permission.POST_NOTIFICATIONS)
        val missing = ALL_CALL_RUNTIME_PERMISSIONS.filterNot { isPermissionGranted(context, it) }
        return CallPermissionSnapshot(
            hasRecordAudio = hasAudio,
            hasCamera = hasCam,
            hasBluetoothConnect = hasBluetooth,
            hasPostNotifications = hasNotifications,
            missingPermissions = missing,
        )
    }

    fun getMissingPermissions(context: Context): List<String> =
        ALL_CALL_RUNTIME_PERMISSIONS.filterNot { isPermissionGranted(context, it) }

    fun markPermissionsRequested(context: Context, permissions: Collection<String>) {
        if (permissions.isEmpty()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            permissions.forEach { perm ->
                putBoolean("$KEY_REQUESTED_PREFIX$perm", true)
            }
        }.apply()
    }

    fun wasPermissionRequestedBefore(context: Context, permission: String): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean("$KEY_REQUESTED_PREFIX$permission", false)
    }

    /**
     * Xác định danh sách quyền đã bị từ chối vĩnh viễn ("Không hỏi lại" / từ chối 2 lần).
     * Chỉ đánh dấu vĩnh viễn khi quyền đã từng được hỏi trước đó (hoặc vừa nhận kết quả từ
     * hệ thống) và `shouldShowRequestPermissionRationale` trả về `false`.
     */
    fun getPermanentlyDeniedPermissions(
        context: Context,
        activity: Activity?,
        permissions: Collection<String>,
        justReturnedFromPrompt: Boolean = false,
    ): List<String> {
        if (activity == null) return emptyList()
        return permissions.filter { permission ->
            if (isPermissionGranted(context, permission)) {
                return@filter false
            }
            val askedBefore = justReturnedFromPrompt || wasPermissionRequestedBefore(context, permission)
            askedBefore && !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
        }
    }

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return true
        }
        val nm = context.getSystemService(NotificationManager::class.java) ?: return true
        return nm.canUseFullScreenIntent()
    }

    fun openAppSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openFullScreenIntentSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return openAppSettings(context)
        }
        val intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            openAppSettings(context)
        }
    }

    fun permissionLabelVi(permission: String): String = when (permission) {
        Manifest.permission.RECORD_AUDIO -> "Micro (Thu âm cuộc gọi)"
        Manifest.permission.CAMERA -> "Camera (Gọi video)"
        Manifest.permission.BLUETOOTH_CONNECT -> "Bluetooth (Tai nghe không dây)"
        Manifest.permission.POST_NOTIFICATIONS -> "Thông báo (Báo cuộc gọi đến & chạy nền)"
        else -> permission.substringAfterLast('.')
    }

    fun permissionDescriptionVi(permission: String): String = when (permission) {
        Manifest.permission.RECORD_AUDIO ->
            "Thu và truyền giọng nói thời gian thực trong cuộc gọi thoại và video."
        Manifest.permission.CAMERA ->
            "Hiển thị hình ảnh của bạn khi thực hiện hoặc chuyển sang cuộc gọi video."
        Manifest.permission.BLUETOOTH_CONNECT ->
            "Tự động kết nối và định tuyến âm thanh qua tai nghe Bluetooth."
        Manifest.permission.POST_NOTIFICATIONS ->
            "Hiển thị thông báo cuộc gọi đến trên màn hình khóa và trạng thái cuộc gọi đang diễn ra."
        else ->
            "Quyền hệ thống cần thiết để đảm bảo cuộc gọi ổn định."
    }
}

@Stable
class CallPermissionRequester internal constructor(
    private val launchRequest: (
        mode: CallTriggerMode,
        onReady: (CallPermissionSnapshot) -> Unit,
    ) -> Unit,
) {
    /**
     * Kiểm tra toàn bộ cụm quyền Nghe gọi (`RECORD_AUDIO`, `CAMERA`, `BLUETOOTH_CONNECT`,
     * `POST_NOTIFICATIONS`). Nếu thiếu bất kỳ quyền nào, tự động xin quyền ngay; nếu phát hiện
     * bị từ chối vĩnh viễn sẽ hiển thị hộp thoại hướng dẫn mở Cài đặt hệ thống.
     */
    fun ensurePermissions(
        mode: CallTriggerMode,
        onReady: (CallPermissionSnapshot) -> Unit,
    ) {
        launchRequest(mode, onReady)
    }
}

/**
 * Tạo và quản lý [CallPermissionRequester] gắn với vòng đời Compose hiện tại.
 * Tự động tái kiểm tra quyền khi người dùng quay lại từ Cài đặt hệ thống (`ON_RESUME`)
 * và tự động hiển thị dialog hướng dẫn mở Cài đặt nếu quyền bị từ chối vĩnh viễn.
 */
@Composable
fun rememberCallPermissionRequester(): CallPermissionRequester {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var pendingRequest by remember { mutableStateOf<PendingCallPermissionRequest?>(null) }
    var dialogState by remember { mutableStateOf<CallPermissionDialogState?>(null) }

    val multiplePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        val currentPending = pendingRequest
        pendingRequest = null

        val snapshot = CallPermissionManager.checkPermissions(context)
        val activity = context.findActivity()
        val missing = snapshot.missingPermissions

        if (missing.isEmpty()) {
            dialogState = null
            currentPending?.onReady?.invoke(snapshot)
            return@rememberLauncherForActivityResult
        }

        val permanentlyDenied = CallPermissionManager.getPermanentlyDeniedPermissions(
            context = context,
            activity = activity,
            permissions = missing,
            justReturnedFromPrompt = true,
        )

        val mode = currentPending?.mode ?: CallTriggerMode.VOICE_CALL
        val requiredPermanentlyDenied = permanentlyDenied.filter { perm ->
            perm == Manifest.permission.RECORD_AUDIO ||
                (mode == CallTriggerMode.VIDEO_CALL && perm == Manifest.permission.CAMERA)
        }
        val canContinueImmediately = snapshot.canStartCall(mode) && requiredPermanentlyDenied.isEmpty()

        if (canContinueImmediately) {
            // Người dùng đã cấp đủ quyền lõi để gọi ngay; các quyền phụ thiếu có thể xin lại lần sau
            dialogState = null
            currentPending?.onReady?.invoke(snapshot)
        } else {
            val shownDenied = if (requiredPermanentlyDenied.isNotEmpty()) {
                requiredPermanentlyDenied
            } else {
                missing
            }
            dialogState = CallPermissionDialogState(
                mode = mode,
                deniedPermissions = shownDenied,
                isPermanentlyDenied = requiredPermanentlyDenied.isNotEmpty(),
                onReadyAfterSettings = currentPending?.onReady,
            )
        }
    }

    // Tự động kiểm tra lại quyền khi người dùng quay về ứng dụng từ Cài đặt hệ thống
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val activeDialog = dialogState ?: return@LifecycleEventObserver
                val snapshot = CallPermissionManager.checkPermissions(context)
                if (snapshot.allGranted || snapshot.canStartCall(activeDialog.mode)) {
                    val callback = activeDialog.onReadyAfterSettings
                    dialogState = null
                    callback?.invoke(snapshot)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val requester = remember(context) {
        CallPermissionRequester { mode, onReady ->
            val snapshot = CallPermissionManager.checkPermissions(context)
            val missing = snapshot.missingPermissions
            if (missing.isEmpty()) {
                onReady(snapshot)
                return@CallPermissionRequester
            }

            val activity = context.findActivity()
            val permanentlyDenied = CallPermissionManager.getPermanentlyDeniedPermissions(
                context = context,
                activity = activity,
                permissions = missing,
                justReturnedFromPrompt = false,
            )
            val requiredPermanentlyDenied = permanentlyDenied.filter { perm ->
                perm == Manifest.permission.RECORD_AUDIO ||
                    (mode == CallTriggerMode.VIDEO_CALL && perm == Manifest.permission.CAMERA)
            }

            if (requiredPermanentlyDenied.isNotEmpty()) {
                dialogState = CallPermissionDialogState(
                    mode = mode,
                    deniedPermissions = requiredPermanentlyDenied,
                    isPermanentlyDenied = true,
                    onReadyAfterSettings = onReady,
                )
                return@CallPermissionRequester
            }

            val permissionsToAsk = missing.filterNot { it in permanentlyDenied }
            if (permissionsToAsk.isEmpty() && snapshot.canStartCall(mode)) {
                onReady(snapshot)
                return@CallPermissionRequester
            }

            CallPermissionManager.markPermissionsRequested(context, permissionsToAsk)
            pendingRequest = PendingCallPermissionRequest(
                mode = mode,
                onReady = onReady,
            )
            multiplePermissionsLauncher.launch(permissionsToAsk.toTypedArray())
        }
    }

    dialogState?.let { state ->
        CallPermissionGuidanceDialog(
            state = state,
            onDismiss = {
                dialogState = null
            },
            onRetryRequest = {
                val missing = CallPermissionManager.getMissingPermissions(context)
                if (missing.isEmpty()) {
                    val snapshot = CallPermissionManager.checkPermissions(context)
                    val callback = state.onReadyAfterSettings
                    dialogState = null
                    callback?.invoke(snapshot)
                } else {
                    CallPermissionManager.markPermissionsRequested(context, missing)
                    pendingRequest = PendingCallPermissionRequest(
                        mode = state.mode,
                        onReady = state.onReadyAfterSettings ?: {},
                    )
                    dialogState = null
                    multiplePermissionsLauncher.launch(missing.toTypedArray())
                }
            },
            onOpenSettings = {
                CallPermissionManager.openAppSettings(context)
            },
        )
    }

    return requester
}

@Composable
private fun CallPermissionGuidanceDialog(
    state: CallPermissionDialogState,
    onDismiss: () -> Unit,
    onRetryRequest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val titleText = when {
        state.isPermanentlyDenied -> "Cần cấp quyền trong Cài đặt"
        state.mode == CallTriggerMode.VIDEO_CALL -> "Cấp quyền Gọi video SoulLink"
        state.mode == CallTriggerMode.INCOMING_CALL -> "Cấp quyền Nhận cuộc gọi"
        else -> "Cấp quyền Gọi thoại SoulLink"
    }

    val subtitleText = if (state.isPermanentlyDenied) {
        "Bạn đã từ chối vĩnh viễn một hoặc nhiều quyền nghe gọi. Vui lòng mở Cài đặt ứng dụng > Quyền và bật lại các mục sau để thực hiện hoặc nhận cuộc gọi:"
    } else {
        "Để đảm bảo âm thanh, hình ảnh, tai nghe Bluetooth và thông báo cuộc gọi đến hoạt động ổn định, SoulLink cần các quyền sau:"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = if (state.isPermanentlyDenied) {
                    Icons.Default.Settings
                } else {
                    Icons.Default.Shield
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
        },
        title = {
            Text(
                text = titleText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.deniedPermissions.forEach { perm ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = CallPermissionManager.permissionLabelVi(perm),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = CallPermissionManager.permissionDescriptionVi(perm),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (state.isPermanentlyDenied) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Hướng dẫn: Bấm \"Mở Cài đặt\" -> chọn \"Quyền\" (Permissions) -> chọn \"Cho phép khi dùng ứng dụng\" cho Micro, Camera, Thiết bị lân cận (Bluetooth) và bật Thông báo.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            if (state.isPermanentlyDenied) {
                Button(onClick = onOpenSettings) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Mở Cài đặt")
                    }
                }
            } else {
                Button(onClick = onRetryRequest) {
                    Text("Cấp quyền ngay")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Để sau")
            }
        },
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
