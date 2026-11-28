package com.soullink.android.hardware

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

@Immutable
enum class SocVendorTier(
    val priority: Int,
    val displayName: String,
) {
    QUALCOMM_SNAPDRAGON(1, "Qualcomm Snapdragon"),
    MEDIATEK(2, "MediaTek Dimensity / Helio"),
    SAMSUNG_EXYNOS(3, "Samsung Exynos"),
    GOOGLE_TENSOR(4, "Google Tensor"),
    UNISOC(5, "Unisoc Tiger / 64-bit"),
    OTHER_ARM64(6, "ARM64 Generic"),
}

@Immutable
enum class HardwarePerformanceTier {
    LITE,
    BALANCED,
    HIGH,
}

@Immutable
data class DeviceHardwareProfile(
    val socVendorTier: SocVendorTier,
    val performanceTier: HardwarePerformanceTier,
    val socModel: String,
    val hardware: String,
    val board: String,
    val totalRamBytes: Long,
    val availRamBytes: Long,
    val totalRamGb: Double,
    val screenWidthDp: Int,
    val screenHeightDp: Int,
    val densityDpi: Int,
    val fontScale: Float,
    val preferredHardwareCodecPrefixes: List<String>,
    val maxExportFps: Float,
    val prefer30FpsExport: Boolean,
    val enableSoftwareEncoderFallback: Boolean,
    val maxAutoPlayVideos: Int,
    val preferCenterAutoPlay: Boolean,
    val precacheVideoCount: Int,
    val coilMemoryCacheAvailFraction: Double,
    val coilMemoryCacheCapBytes: Long,
    val maxImageDecodePx: Int,
    val preferMaxRefreshRate: Boolean,
) {
    companion object {
        private const val MB = 1024L * 1024L
        private const val GB = 1024L * MB
        private const val RAM_4_5_GB_BYTES = 4_500L * MB
        private const val RAM_9_0_GB_BYTES = 9_000L * MB

        private val SNAPDRAGON_KEYWORDS = listOf(
            "snapdragon", "sm8", "sm7", "sm6", "qcom", "qualcomm",
            "8 elite", "8 gen", "7+ gen", "7s gen", "6 gen",
            "870", "865", "855", "sdm", "msm", "apq",
        )
        private val MEDIATEK_KEYWORDS = listOf(
            "dimensity", "mt68", "mt69", "mt67", "helio", "mediatek",
            "9600", "9400", "9300", "8300", "7200", "g99", "mt8",
        )
        private val EXYNOS_KEYWORDS = listOf(
            "exynos", "s5e", "universal", "2400", "2200", "1480",
            "1380", "1280", "2100", "990", "9820",
        )
        private val TENSOR_KEYWORDS = listOf(
            "tensor", "gs101", "gs201", "zuma", "zumapro",
            "gs301", "gs401", "tangor", "felix",
        )
        private val UNISOC_KEYWORDS = listOf(
            "unisoc", "tiger", "ums", "t606", "t612", "t616",
            "t618", "t760", "t820", "sc9863", "spreadtrum", "sprd",
        )

        @Volatile
        private var cachedProfile: DeviceHardwareProfile? = null

        fun detect(context: Context): DeviceHardwareProfile {
            cachedProfile?.let { return it }
            synchronized(this) {
                cachedProfile?.let { return it }
                return buildProfile(context.applicationContext).also { cachedProfile = it }
            }
        }

        fun buildProfile(
            context: Context,
            screenWidthDpOverride: Int? = null,
            screenHeightDpOverride: Int? = null,
            densityDpiOverride: Int? = null,
            fontScaleOverride: Float? = null,
        ): DeviceHardwareProfile {
            val appContext = context.applicationContext
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            val totalRamBytes = memInfo.totalMem.coerceAtLeast(0L)
            val availRamBytes = memInfo.availMem.coerceAtLeast(0L)
            val totalRamGb = totalRamBytes.toDouble() / GB.toDouble()

            val config = appContext.resources.configuration
            val screenWidthDp = screenWidthDpOverride ?: config.screenWidthDp
            val screenHeightDp = screenHeightDpOverride ?: config.screenHeightDp
            val densityDpi = densityDpiOverride ?: config.densityDpi
            val fontScale = fontScaleOverride ?: config.fontScale

            val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Build.SOC_MODEL.orEmpty()
            } else {
                ""
            }
            val socManufacturer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Build.SOC_MANUFACTURER.orEmpty()
            } else {
                ""
            }
            val hardware = Build.HARDWARE.orEmpty()
            val board = Build.BOARD.orEmpty()
            val fingerprint = listOf(
                socModel,
                socManufacturer,
                hardware,
                board,
                Build.DEVICE.orEmpty(),
                Build.PRODUCT.orEmpty(),
            ).joinToString(" ").lowercase(Locale.US)

            val vendorTier = resolveSocVendorTier(fingerprint)
            val isLowRamByCapacity = totalRamBytes in 1L..RAM_4_5_GB_BYTES
            val isHighRamByCapacity = totalRamBytes > RAM_9_0_GB_BYTES
            val preferredCodecs = when (vendorTier) {
                SocVendorTier.QUALCOMM_SNAPDRAGON -> listOf("c2.qti.", "omx.qcom.")
                SocVendorTier.MEDIATEK -> listOf("c2.mtk.", "omx.mtk.")
                SocVendorTier.SAMSUNG_EXYNOS -> listOf("c2.exynos.", "omx.exynos.", "c2.sec.")
                SocVendorTier.GOOGLE_TENSOR -> listOf("c2.exynos.", "c2.google.", "omx.google.")
                SocVendorTier.UNISOC -> listOf("c2.unisoc.", "omx.sprd.")
                SocVendorTier.OTHER_ARM64 -> emptyList()
            }

            if (isLowRamByCapacity) {
                return DeviceHardwareProfile(
                    socVendorTier = vendorTier,
                    performanceTier = HardwarePerformanceTier.LITE,
                    socModel = socModel,
                    hardware = hardware,
                    board = board,
                    totalRamBytes = totalRamBytes,
                    availRamBytes = availRamBytes,
                    totalRamGb = totalRamGb,
                    screenWidthDp = screenWidthDp,
                    screenHeightDp = screenHeightDp,
                    densityDpi = densityDpi,
                    fontScale = fontScale,
                    preferredHardwareCodecPrefixes = preferredCodecs,
                    maxExportFps = 30f,
                    prefer30FpsExport = true,
                    enableSoftwareEncoderFallback = true,
                    maxAutoPlayVideos = 1,
                    preferCenterAutoPlay = true,
                    precacheVideoCount = 0,
                    coilMemoryCacheAvailFraction = 0.14,
                    coilMemoryCacheCapBytes = 24L * MB,
                    maxImageDecodePx = 720,
                    preferMaxRefreshRate = false,
                )
            }

            return when (vendorTier) {
                SocVendorTier.QUALCOMM_SNAPDRAGON -> DeviceHardwareProfile(
                    socVendorTier = vendorTier,
                    performanceTier = HardwarePerformanceTier.HIGH,
                    socModel = socModel,
                    hardware = hardware,
                    board = board,
                    totalRamBytes = totalRamBytes,
                    availRamBytes = availRamBytes,
                    totalRamGb = totalRamGb,
                    screenWidthDp = screenWidthDp,
                    screenHeightDp = screenHeightDp,
                    densityDpi = densityDpi,
                    fontScale = fontScale,
                    preferredHardwareCodecPrefixes = preferredCodecs,
                    maxExportFps = 60f,
                    prefer30FpsExport = false,
                    enableSoftwareEncoderFallback = true,
                    maxAutoPlayVideos = 1,
                    preferCenterAutoPlay = false,
                    precacheVideoCount = 2,
                    coilMemoryCacheAvailFraction = 0.15,
                    coilMemoryCacheCapBytes = if (isHighRamByCapacity) 48L * MB else 36L * MB,
                    maxImageDecodePx = 1080,
                    preferMaxRefreshRate = true,
                )

                SocVendorTier.MEDIATEK -> DeviceHardwareProfile(
                    socVendorTier = vendorTier,
                    performanceTier = HardwarePerformanceTier.HIGH,
                    socModel = socModel,
                    hardware = hardware,
                    board = board,
                    totalRamBytes = totalRamBytes,
                    availRamBytes = availRamBytes,
                    totalRamGb = totalRamGb,
                    screenWidthDp = screenWidthDp,
                    screenHeightDp = screenHeightDp,
                    densityDpi = densityDpi,
                    fontScale = fontScale,
                    preferredHardwareCodecPrefixes = preferredCodecs,
                    maxExportFps = 60f,
                    prefer30FpsExport = false,
                    enableSoftwareEncoderFallback = true,
                    maxAutoPlayVideos = 1,
                    preferCenterAutoPlay = false,
                    precacheVideoCount = 2,
                    coilMemoryCacheAvailFraction = 0.14,
                    coilMemoryCacheCapBytes = if (isHighRamByCapacity) 42L * MB else 36L * MB,
                    maxImageDecodePx = 1080,
                    preferMaxRefreshRate = true,
                )

                SocVendorTier.SAMSUNG_EXYNOS -> DeviceHardwareProfile(
                    socVendorTier = vendorTier,
                    performanceTier = HardwarePerformanceTier.BALANCED,
                    socModel = socModel,
                    hardware = hardware,
                    board = board,
                    totalRamBytes = totalRamBytes,
                    availRamBytes = availRamBytes,
                    totalRamGb = totalRamGb,
                    screenWidthDp = screenWidthDp,
                    screenHeightDp = screenHeightDp,
                    densityDpi = densityDpi,
                    fontScale = fontScale,
                    preferredHardwareCodecPrefixes = preferredCodecs,
                    maxExportFps = 60f,
                    prefer30FpsExport = false,
                    enableSoftwareEncoderFallback = true,
                    maxAutoPlayVideos = 1,
                    preferCenterAutoPlay = true,
                    precacheVideoCount = 1,
                    coilMemoryCacheAvailFraction = 0.135,
                    coilMemoryCacheCapBytes = 36L * MB,
                    maxImageDecodePx = 1080,
                    preferMaxRefreshRate = true,
                )

                SocVendorTier.GOOGLE_TENSOR -> DeviceHardwareProfile(
                    socVendorTier = vendorTier,
                    performanceTier = HardwarePerformanceTier.HIGH,
                    socModel = socModel,
                    hardware = hardware,
                    board = board,
                    totalRamBytes = totalRamBytes,
                    availRamBytes = availRamBytes,
                    totalRamGb = totalRamGb,
                    screenWidthDp = screenWidthDp,
                    screenHeightDp = screenHeightDp,
                    densityDpi = densityDpi,
                    fontScale = fontScale,
                    preferredHardwareCodecPrefixes = preferredCodecs,
                    maxExportFps = 60f,
                    prefer30FpsExport = false,
                    enableSoftwareEncoderFallback = true,
                    maxAutoPlayVideos = 1,
                    preferCenterAutoPlay = false,
                    precacheVideoCount = 2,
                    coilMemoryCacheAvailFraction = 0.14,
                    coilMemoryCacheCapBytes = 36L * MB,
                    maxImageDecodePx = 1080,
                    preferMaxRefreshRate = true,
                )

                SocVendorTier.UNISOC -> DeviceHardwareProfile(
                    socVendorTier = vendorTier,
                    performanceTier = HardwarePerformanceTier.LITE,
                    socModel = socModel,
                    hardware = hardware,
                    board = board,
                    totalRamBytes = totalRamBytes,
                    availRamBytes = availRamBytes,
                    totalRamGb = totalRamGb,
                    screenWidthDp = screenWidthDp,
                    screenHeightDp = screenHeightDp,
                    densityDpi = densityDpi,
                    fontScale = fontScale,
                    preferredHardwareCodecPrefixes = preferredCodecs,
                    maxExportFps = 30f,
                    prefer30FpsExport = true,
                    enableSoftwareEncoderFallback = true,
                    maxAutoPlayVideos = 1,
                    preferCenterAutoPlay = true,
                    precacheVideoCount = 1,
                    coilMemoryCacheAvailFraction = 0.15,
                    coilMemoryCacheCapBytes = 24L * MB,
                    maxImageDecodePx = 720,
                    preferMaxRefreshRate = false,
                )

                SocVendorTier.OTHER_ARM64 -> {
                    val perfTier = if (isHighRamByCapacity) {
                        HardwarePerformanceTier.HIGH
                    } else {
                        HardwarePerformanceTier.BALANCED
                    }
                    val isHigh = perfTier == HardwarePerformanceTier.HIGH
                    DeviceHardwareProfile(
                        socVendorTier = vendorTier,
                        performanceTier = perfTier,
                        socModel = socModel,
                        hardware = hardware,
                        board = board,
                        totalRamBytes = totalRamBytes,
                        availRamBytes = availRamBytes,
                        totalRamGb = totalRamGb,
                        screenWidthDp = screenWidthDp,
                        screenHeightDp = screenHeightDp,
                        densityDpi = densityDpi,
                        fontScale = fontScale,
                        preferredHardwareCodecPrefixes = preferredCodecs,
                        maxExportFps = 60f,
                        prefer30FpsExport = false,
                        enableSoftwareEncoderFallback = true,
                        maxAutoPlayVideos = 1,
                        preferCenterAutoPlay = false,
                        precacheVideoCount = if (isHigh) 2 else 1,
                        coilMemoryCacheAvailFraction = 0.135,
                        coilMemoryCacheCapBytes = if (isHigh) 48L * MB else 36L * MB,
                        maxImageDecodePx = 1080,
                        preferMaxRefreshRate = true,
                    )
                }
            }
        }

        private fun resolveSocVendorTier(fingerprint: String): SocVendorTier = when {
            SNAPDRAGON_KEYWORDS.any { fingerprint.contains(it) } -> SocVendorTier.QUALCOMM_SNAPDRAGON
            MEDIATEK_KEYWORDS.any { fingerprint.contains(it) } -> SocVendorTier.MEDIATEK
            EXYNOS_KEYWORDS.any { fingerprint.contains(it) } -> SocVendorTier.SAMSUNG_EXYNOS
            TENSOR_KEYWORDS.any { fingerprint.contains(it) } -> SocVendorTier.GOOGLE_TENSOR
            UNISOC_KEYWORDS.any { fingerprint.contains(it) } -> SocVendorTier.UNISOC
            else -> SocVendorTier.OTHER_ARM64
        }
    }
}

typealias DeviceProfile = DeviceHardwareProfile

val LocalDeviceHardwareProfile = staticCompositionLocalOf<DeviceHardwareProfile> {
    error("DeviceHardwareProfile must be provided at root")
}

val LocalDeviceProfile = LocalDeviceHardwareProfile

@Composable
fun rememberDeviceHardwareProfile(): DeviceHardwareProfile {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val baseProfile = remember(context) {
        DeviceHardwareProfile.detect(context)
    }
    return remember(
        baseProfile,
        configuration.screenWidthDp,
        configuration.screenHeightDp,
        configuration.densityDpi,
        configuration.fontScale,
    ) {
        if (
            baseProfile.screenWidthDp == configuration.screenWidthDp &&
            baseProfile.screenHeightDp == configuration.screenHeightDp &&
            baseProfile.densityDpi == configuration.densityDpi &&
            baseProfile.fontScale == configuration.fontScale
        ) {
            baseProfile
        } else {
            baseProfile.copy(
                screenWidthDp = configuration.screenWidthDp,
                screenHeightDp = configuration.screenHeightDp,
                densityDpi = configuration.densityDpi,
                fontScale = configuration.fontScale,
            )
        }
    }
}
