package com.soullink.android.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Callback cập nhật giai đoạn & tiến độ thực (0..100) cho UI trong ứng dụng.
 */
class VideoTaskProgressReporter internal constructor(
    private val onUpdate: (stage: String, progressPercent: Int) -> Unit,
) {
    fun report(stage: String, progressPercent: Int) {
        onUpdate(stage, progressPercent.coerceIn(0, 100))
    }
}

/**
 * Bộ giữ scope nền trong tiến trình cho các tác vụ nén/tải video lên.
 * Đã gỡ bỏ hoàn toàn Android ForegroundService và Notification hệ thống để tránh
 * rối mắt và tránh crash ForegroundService trên Android 13+.
 */
object VideoUploadForegroundService {
    private val activeTaskJobs = ConcurrentHashMap<String, Job>()
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun cancelActiveTask() {
        val snapshot = activeTaskJobs.entries.toList()
        activeTaskJobs.clear()
        snapshot.forEach { (_, job) ->
            job.cancel(CancellationException("Người dùng đã hủy xử lý video"))
        }
    }

    /**
     * Thực thi tác vụ nén/tải video trong scope độc lập với vòng đời Composable
     * mà không tạo ForegroundService hay thông báo hệ thống.
     */
    suspend fun <T> runWithForegroundProtection(
        @Suppress("UNUSED_PARAMETER") context: android.content.Context,
        @Suppress("UNUSED_PARAMETER") initialStage: String,
        @Suppress("UNUSED_PARAMETER") useForegroundService: Boolean,
        block: suspend (VideoTaskProgressReporter) -> T,
    ): T {
        val taskKey = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<T>()
        val job = backgroundScope.launch {
            val reporter = VideoTaskProgressReporter { _, _ -> }
            try {
                val result = block(reporter)
                deferred.complete(result)
            } catch (t: Throwable) {
                deferred.completeExceptionally(t)
            } finally {
                activeTaskJobs.remove(taskKey)
            }
        }
        activeTaskJobs[taskKey] = job
        return deferred.await()
    }
}
