package com.soullink.android

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.util.Log
import coil3.ImageLoader
import com.soullink.android.service.SoulLinkNotificationHelper
import com.soullink.android.service.SoulLinkRealtimeHub
import com.soullink.android.ui.media.GlobalVideoUploadState
import com.soullink.android.ui.media.MediaTaskCoordinator
import com.soullink.android.ui.media.NetworkStateMonitor
import com.soullink.android.ui.media.SoulLinkCacheManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import java.lang.ref.WeakReference

/**
 * Lớp Application chính của Soul-Link, đăng ký và xử lý ComponentCallbacks2 (onTrimMemory / onLowMemory)
 * ở cấp toàn ứng dụng để chủ động xả bớt bộ nhớ đệm RAM (MemoryCache của Coil 3) khi hệ thống báo
 * ẩn giao diện (TRIM_MEMORY_UI_HIDDEN) hoặc thiếu RAM ở nền (TRIM_MEMORY_BACKGROUND).
 *
 * Mục tiêu: Giữ mức RAM tổng dưới ngưỡng 150MB, giúp tiến trình Soul-Link "sống dai" nhất trong
 * đa nhiệm (Recents) và hạn chế tối đa việc Android LMK (Low Memory Killer) thu hồi tiến trình.
 */
class SoulLinkApplication : Application(), ComponentCallbacks2 {

    @Volatile
    private var imageLoaderRef: WeakReference<ImageLoader>? = null

    /**
     * CoroutineScope cấp Application với SupervisorJob(), sống độc lập hoàn toàn với
     * Activity/Composable lifecycle để tiến trình nén & upload video không bao giờ bị hủy
     * khi xoay màn hình hay chuyển tab.
     */
    val mediaProcessingScope: CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * StateFlow toàn cục theo dõi tiến trình nén & tải lên video nền qua WorkManager.
     */
    val globalVideoUploadState: StateFlow<GlobalVideoUploadState>
        get() = MediaTaskCoordinator.globalUploadState

    /**
     * Lưu tham chiếu yếu tới ImageLoader đang dùng chung để onTrimMemory có thể xả cache
     * mà không giữ rò rỉ bộ nhớ (memory leak).
     */
    fun registerImageLoader(imageLoader: ImageLoader) {
        imageLoaderRef = WeakReference(imageLoader)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        val activityManager = getSystemService(ActivityManager::class.java)
        isLowRamDeviceDetected = activityManager?.isLowRamDevice == true
        if (isLowRamDeviceDetected) {
            Log.w(
                "SoulLinkApp",
                "ActivityManager.isLowRamDevice() == true: skipping background services and displaying minimum-spec warning screen.",
            )
            return
        }
        SoulLinkNotificationHelper.ensureNotificationChannels(this)
        NetworkStateMonitor.init(this)
        SoulLinkRealtimeHub.registerProcessLifecycleObserver()
    }

    /**
     * Được Android gọi tự động khi ứng dụng chuyển xuống nền hoặc khi hệ thống thiếu RAM.
     * - TRIM_MEMORY_BACKGROUND / MODERATE / COMPLETE (>= 40): Tiến trình đang ở danh sách LRU nền,
     *   xả toàn bộ MemoryCache ảnh trong RAM (vẫn giữ DiskCache & trạng thái ViewModel/SavedStateHandle).
     * - TRIM_MEMORY_UI_HIDDEN (>= 20): Người dùng vừa thoát ra Home / Recents, xả 75% MemoryCache
     *   để giảm RAM tức thì nhưng giữ lại một phần nhỏ thumbnail giúp quay lại mượt mà.
     * - TRIM_MEMORY_RUNNING_CRITICAL (>= 15): Hệ thống sắp hết RAM khi app đang mở -> xóa sạch cache.
     * - TRIM_MEMORY_RUNNING_LOW (>= 10): Hệ thống bắt đầu thiếu RAM -> cắt giảm 50% MemoryCache.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val cache = imageLoaderRef?.get()?.memoryCache

        @Suppress("DEPRECATION")
        when {
            level >= TRIM_MEMORY_BACKGROUND -> {
                cache?.clear()
                SoulLinkCacheManager.trimSharedMemoryCache(null)
            }
            level >= TRIM_MEMORY_UI_HIDDEN -> {
                if (cache != null) {
                    val targetBytes = (cache.maxSize / 4L).coerceAtLeast(0L)
                    cache.trimToSize(targetBytes)
                }
                SoulLinkCacheManager.trimSharedMemoryCache(0.25)
            }
            level >= TRIM_MEMORY_RUNNING_CRITICAL -> {
                cache?.clear()
                SoulLinkCacheManager.trimSharedMemoryCache(null)
            }
            level >= TRIM_MEMORY_RUNNING_LOW -> {
                if (cache != null) {
                    val targetBytes = (cache.maxSize / 2L).coerceAtLeast(0L)
                    cache.trimToSize(targetBytes)
                }
                SoulLinkCacheManager.trimSharedMemoryCache(0.50)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        // Khi hệ thống báo thiếu RAM nghiêm trọng, giải phóng toàn bộ bộ đệm ảnh trong RAM
        imageLoaderRef?.get()?.memoryCache?.clear()
        SoulLinkCacheManager.trimSharedMemoryCache(null)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
    }

    companion object {
        @Volatile
        var instance: SoulLinkApplication? = null
            private set

        @Volatile
        var isLowRamDeviceDetected: Boolean = false
            private set

        private val fallbackMediaScope: CoroutineScope by lazy {
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        }

        fun getMediaScope(context: Context): CoroutineScope {
            val app = (context.applicationContext as? SoulLinkApplication) ?: instance
            return app?.mediaProcessingScope ?: fallbackMediaScope
        }
    }
}
