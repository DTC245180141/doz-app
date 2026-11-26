package com.soullink.android.security

import android.app.ActivityManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.telephony.TelephonyManager
import android.view.Display
import android.view.WindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import uniffi.soullink_core.DeviceTelemetryInput
import uniffi.soullink_core.SoulLinkEngine
import java.util.Locale

/**
 * Kết quả chấm điểm phát hiện giả lập trên thiết bị Android.
 * Lưu ý: Chỉ dùng nội bộ để gửi ngầm lên backend, tuyệt đối không hiển thị lên UI.
 */
data class EmulatorDetectionResult(
    val isEmulator: Boolean,
    val emulatorScore: Int,
    val matchedSignals: List<String>,
)

/**
 * Toàn bộ gói thông số phần cứng, hệ điều hành, màn hình và điểm giả lập của thiết bị.
 */
data class CollectedDeviceTelemetry(
    val deviceId: String,
    val userId: String?,
    val manufacturer: String,
    val model: String,
    val brand: String,
    val deviceCode: String,
    val board: String,
    val hardware: String,
    val osVersion: String,
    val sdkInt: Int,
    val securityPatch: String,
    val totalRamMb: Long,
    val cpuCores: Int,
    val cpuAbi: String,
    val supportedAbis: List<String>,
    val screenWidth: Int,
    val screenHeight: Int,
    val refreshRateHz: Float,
    val screenInfo: String,
    val emulatorResult: EmulatorDetectionResult,
)

/**
 * Bộ thu thập thông số phần cứng & phát hiện giả lập chạy ngầm 100%.
 * - Không hiển thị bất kỳ thông báo, toast hay màn hình kỹ thuật nào lên UI.
 * - Mọi thao tác I/O mạng chạy hoàn toàn trên Dispatchers.IO và được bọc try-catch im lặng.
 */
object DeviceTelemetryCollector {

    // Scope chạy ngầm độc lập với SupervisorJob để không bị hủy khi màn hình Compose chuyển đổi (ví dụ từ AUTH sang MAIN)
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Ngưỡng điểm tối thiểu (thang 0..100) để kết luận thiết bị là môi trường giả lập
    private const val EMULATOR_SCORE_THRESHOLD = 50

    /**
     * Hàm đọc toàn bộ thông số phần cứng, hệ điều hành, tài nguyên CPU/RAM, màn hình
     * và thực thi kiểm tra chéo dấu hiệu giả lập.
     */
    fun collect(
        context: Context,
        deviceId: String,
        userId: String? = null,
    ): CollectedDeviceTelemetry {
        val appContext = context.applicationContext

        // 1. Thu thập định danh phần cứng thực tế từ android.os.Build
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val brand = Build.BRAND.orEmpty().trim()
        val deviceCode = Build.DEVICE.orEmpty().trim()
        val board = Build.BOARD.orEmpty().trim()
        val hardware = Build.HARDWARE.orEmpty().trim()

        // 2. Thu thập thông tin phiên bản hệ điều hành Android & bản vá bảo mật
        val osVersion = Build.VERSION.RELEASE.orEmpty().trim()
        val sdkInt = Build.VERSION.SDK_INT
        val securityPatch = Build.VERSION.SECURITY_PATCH.orEmpty().trim()

        // 3. Đọc tổng dung lượng RAM vật lý qua ActivityManager.MemoryInfo.totalMem và quy đổi ra MB
        val totalRamMb = readTotalPhysicalRamMb(appContext)

        // 4. Đọc số nhân CPU logic khả dụng và danh sách ABI hỗ trợ (phân biệt arm64-v8a với x86/x86_64)
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val primaryAbi = supportedAbis.firstOrNull().orEmpty().trim()

        // 5. Đọc độ phân giải màn hình vật lý (width x height) và tần số quét (refreshRate Hz)
        val (screenWidth, screenHeight, refreshRateHz) = readDisplayMetricsInfo(appContext)
        val formattedRefresh = String.format(Locale.US, "%.1f", refreshRateHz)
        val screenInfo = "${screenWidth}x${screenHeight}@${formattedRefresh}Hz"

        // 6. Chấm điểm giả lập từ 0..100 dựa trên 4 nhóm dấu hiệu kiểm tra chéo
        val emulatorResult = detectEmulator(appContext)

        return CollectedDeviceTelemetry(
            deviceId = deviceId,
            userId = userId?.takeIf { it.isNotBlank() },
            manufacturer = manufacturer,
            model = model,
            brand = brand,
            deviceCode = deviceCode,
            board = board,
            hardware = hardware,
            osVersion = osVersion,
            sdkInt = sdkInt,
            securityPatch = securityPatch,
            totalRamMb = totalRamMb,
            cpuCores = cpuCores,
            cpuAbi = primaryAbi,
            supportedAbis = supportedAbis,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            refreshRateHz = refreshRateHz,
            screenInfo = screenInfo,
            emulatorResult = emulatorResult,
        )
    }

    /**
     * Hàm phát hiện môi trường giả lập (Android Emulator, Genymotion, BlueStacks, Nox, Droid4X...).
     * Trả về `isEmulator` và `emulatorScore` (thang điểm 0 - 100) kèm danh sách dấu hiệu khớp.
     */
    fun detectEmulator(context: Context): EmulatorDetectionResult {
        var score = 0
        val matchedSignals = mutableListOf<String>()

        // =========================================================================
        // DẤU HIỆU 1: Kiểm tra Build.FINGERPRINT
        // Máy thật thương mại dùng bản build release-keys gắn nhãn OEM cụ thể.
        // Máy ảo hoặc AOSP test build thường bắt đầu/chứa generic, unknown, sdk_gphone, vbox, test-keys.
        // =========================================================================
        val fingerprintLower = Build.FINGERPRINT.orEmpty().lowercase(Locale.US)
        val fingerprintSuspicious = fingerprintLower.startsWith("generic") ||
            fingerprintLower.startsWith("unknown") ||
            fingerprintLower.contains("generic") ||
            fingerprintLower.contains("unknown") ||
            fingerprintLower.contains("sdk_gphone") ||
            fingerprintLower.contains("vbox") ||
            fingerprintLower.contains("test-keys")
        if (fingerprintSuspicious) {
            // Cộng 25 điểm nếu chuỗi fingerprint mang dấu ấn build thử nghiệm hoặc máy ảo
            score += 25
            matchedSignals.add("FINGERPRINT_EMULATOR_SIGNATURE")
        }

        // =========================================================================
        // DẤU HIỆU 2: Kiểm tra Build.MODEL và Build.PRODUCT
        // Các trình giả lập Android SDK / Genymotion / Droid4X thường khai báo tên thiết bị đặc trưng.
        // =========================================================================
        val modelLower = Build.MODEL.orEmpty().lowercase(Locale.US)
        val productLower = Build.PRODUCT.orEmpty().lowercase(Locale.US)
        val modelOrProductTokens = listOf(
            "emulator",
            "android sdk built for",
            "google_sdk",
            "droid4x",
            "genymotion",
            "sdk",
        )
        val hasSuspiciousModelOrProduct = modelOrProductTokens.any { token ->
            modelLower.contains(token) || productLower.contains(token)
        }
        if (hasSuspiciousModelOrProduct) {
            // Cộng 25 điểm nếu MODEL hoặc PRODUCT trùng khớp mẫu chuỗi của trình giả lập
            score += 25
            matchedSignals.add("MODEL_OR_PRODUCT_EMULATOR")
        }

        // =========================================================================
        // DẤU HIỆU 3: Kiểm tra Build.HARDWARE và kiến trúc CPU chính (SUPPORTED_ABIS)
        // - `goldfish` (QEMU cũ), `ranchu` (QEMU mới), `vbox86` (VirtualBox/Genymotion).
        // - Thiết bị Android di động thực tế gần như luôn dùng ARM (`arm64-v8a` / `armeabi-v7a`),
        //   trong khi giả lập chạy trên PC thường dùng kiến trúc `x86` hoặc `x86_64`.
        // =========================================================================
        val hardwareLower = Build.HARDWARE.orEmpty().lowercase(Locale.US)
        val primaryAbiLower = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty().lowercase(Locale.US)
        val isVirtualHardware = hardwareLower == "goldfish" ||
            hardwareLower == "ranchu" ||
            hardwareLower == "vbox86" ||
            hardwareLower.contains("goldfish") ||
            hardwareLower.contains("ranchu") ||
            hardwareLower.contains("vbox86")
        val isX86PrimaryAbi = primaryAbiLower == "x86" || primaryAbiLower == "x86_64"

        if (isVirtualHardware) {
            // Cộng 15 điểm khi phát hiện nhân phần cứng ảo hóa goldfish/ranchu/vbox86
            score += 15
            matchedSignals.add("HARDWARE_VIRTUAL_PLATFORM")
        }
        if (isX86PrimaryAbi) {
            // Cộng 10 điểm khi kiến trúc CPU chính là x86/x86_64 thay vì ARM
            score += 10
            matchedSignals.add("CPU_ABI_X86_FAMILY")
        }

        // =========================================================================
        // DẤU HIỆU 4: Kiểm tra cảm biến phần cứng thực tế (SensorManager) & nhà mạng (TelephonyManager)
        // - Điện thoại thật luôn có cảm biến từ kế (TYPE_MAGNETIC_FIELD) để làm la bàn;
        //   nhiều máy cao cấp (như Pixel 4) còn có áp kế (TYPE_PRESSURE) hoặc nhiệt kế môi trường.
        // - Giả lập thường không mô phỏng đầy đủ các cảm biến vật lý này và gắn tên nhà mạng là "Android".
        // =========================================================================
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        if (sensorManager != null) {
            // Kiểm tra thiếu cảm biến từ kế (magnetometer) -> dấu hiệu rất mạnh của giả lập
            val hasMagnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null
            if (!hasMagnetometer) {
                score += 10
                matchedSignals.add("MISSING_MAGNETOMETER_SENSOR")
            }

            // Kiểm tra thiếu cả áp kế (barometer) lẫn nhiệt kế môi trường (ambient temperature)
            // Cộng nhẹ 5 điểm vì một số máy Android thật giá rẻ có thể không gắn phần cứng áp kế/nhiệt kế
            val hasBarometer = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) != null
            val hasThermometer = sensorManager.getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE) != null
            if (!hasBarometer && !hasThermometer) {
                score += 5
                matchedSignals.add("MISSING_BAROMETER_AND_THERMOMETER")
            }
        }

        // Kiểm tra tên nhà mạng qua TelephonyManager: trình giả lập mặc định trả về "Android"
        val carrierName = runCatching {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            tm?.networkOperatorName.orEmpty().trim()
        }.getOrDefault("")
        if (carrierName.equals("Android", ignoreCase = true)) {
            score += 10
            matchedSignals.add("TELEPHONY_CARRIER_ANDROID")
        }

        // Chuẩn hóa điểm cuối cùng trong khoảng 0..100 và kết luận giả lập khi đạt ngưỡng >= 50
        val finalScore = score.coerceIn(0, 100)
        val isEmulator = finalScore >= EMULATOR_SCORE_THRESHOLD

        return EmulatorDetectionResult(
            isEmulator = isEmulator,
            emulatorScore = finalScore,
            matchedSignals = matchedSignals,
        )
    }

    /**
     * Đọc tổng dung lượng RAM vật lý của thiết bị và quy đổi từ Byte sang Megabyte (MB).
     */
    private fun readTotalPhysicalRamMb(context: Context): Long {
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return@runCatching 0L
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            memInfo.totalMem / (1024L * 1024L)
        }.getOrDefault(0L)
    }

    /**
     * Đọc độ phân giải màn hình vật lý (width x height) và tần số quét (refreshRate Hz).
     * Ưu tiên dùng DisplayManager / Display.Mode (hỗ trợ tốt API 33+ không cần Activity context),
     * dự phòng bằng WindowManager.maximumWindowMetrics nếu cần.
     */
    private fun readDisplayMetricsInfo(context: Context): Triple<Int, Int, Float> {
        return runCatching {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val defaultDisplay = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            if (defaultDisplay != null) {
                val mode = defaultDisplay.mode
                val width = mode.physicalWidth
                val height = mode.physicalHeight
                val refreshHz = defaultDisplay.refreshRate
                if (width > 0 && height > 0) {
                    return@runCatching Triple(width, height, refreshHz)
                }
            }

            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            if (wm != null) {
                val bounds = wm.maximumWindowMetrics.bounds
                val refreshHz = wm.defaultDisplay?.refreshRate ?: 60f
                return@runCatching Triple(bounds.width(), bounds.height(), refreshHz)
            }

            Triple(0, 0, 60f)
        }.getOrDefault(Triple(0, 0, 60f))
    }

    /**
     * Kích hoạt thu thập thông số và gửi ngầm qua Rust Core (`engine.submitDeviceTelemetry`)
     * tới endpoint `POST /api/telemetry/device`.
     * - Chạy trên coroutine background `Dispatchers.IO`.
     * - Bọc toàn bộ trong `try-catch` im lặng: tuyệt đối không ném ngoại lệ hay làm crash app khi rớt mạng.
     * - Ký Zero-Trust HMAC-SHA256 và gửi qua `reqwest` tập trung trong Rust Core.
     */
    fun collectAndSendInBackground(
        context: Context,
        engine: SoulLinkEngine,
    ) {
        val appContext = context.applicationContext
        backgroundScope.launch {
            try {
                // Kiểm tra định danh thiết bị & URL backend từ Rust Core trước khi thu thập thông số
                val authCtx = engine.getTelemetryAuthContext()
                if (authCtx.apiBaseUrl.isBlank() || authCtx.deviceId.isBlank()) {
                    return@launch
                }

                // Thu thập thông số phần cứng & chấm điểm giả lập hoàn toàn ở background thread
                val telemetry = collect(
                    context = appContext,
                    deviceId = authCtx.deviceId,
                    userId = authCtx.userId,
                )

                // Giao toàn bộ khâu đóng gói JSON, ký Zero-Trust HMAC-SHA256 và HTTP POST cho Rust Core
                engine.submitDeviceTelemetry(
                    DeviceTelemetryInput(
                        userId = telemetry.userId,
                        manufacturer = telemetry.manufacturer,
                        model = telemetry.model,
                        brand = telemetry.brand,
                        deviceCode = telemetry.deviceCode,
                        board = telemetry.board,
                        hardware = telemetry.hardware,
                        osVersion = telemetry.osVersion,
                        sdkInt = telemetry.sdkInt,
                        securityPatch = telemetry.securityPatch,
                        totalRamMb = telemetry.totalRamMb,
                        cpuCores = telemetry.cpuCores,
                        cpuAbi = telemetry.cpuAbi,
                        screenInfo = telemetry.screenInfo,
                        isEmulator = telemetry.emulatorResult.isEmulator,
                        emulatorScore = telemetry.emulatorResult.emulatorScore,
                    ),
                )
            } catch (_: Throwable) {
                // Bỏ qua mọi lỗi mạng hoặc timeout trong im lặng để không bao giờ ảnh hưởng trải nghiệm người dùng
            }
        }
    }
}
