package com.soullink.android.service

import android.content.Context
import android.os.Build
import com.soullink.android.BuildConfig
import com.soullink.android.security.DeviceFingerprintProvider
import com.soullink.android.ui.preferences.SoulLinkPreferences
import uniffi.soullink_core.SoulLinkEngine

/**
 * Giữ một thể hiện [SoulLinkEngine] dùng chung ở cấp toàn ứng dụng (`ApplicationContext`),
 * giúp cả UI (`SoulLinkStateViewModel`) lẫn Service chạy nền (`SoulLinkSyncService`) dùng chung
 * phiên đăng nhập, SQLite cục bộ và một kết nối WebSocket duy nhất mà không bị hủy khi vuốt thoát Activity.
 */
object SoulLinkEngineProvider {

    @Volatile
    private var instance: SoulLinkEngine? = null

    fun get(context: Context): SoulLinkEngine {
        instance?.let { return it }
        return synchronized(this) {
            instance ?: SoulLinkEngine(
                dataDir = context.applicationContext.filesDir.absolutePath,
                apiBaseUrl = SoulLinkPreferences.getCustomServerUrl(context.applicationContext),
            ).also { engine ->
                val appCtx = context.applicationContext
                val persistedFp = SoulLinkPreferences.getPersistedDeviceId(appCtx)
                if (persistedFp != null) {
                    runCatching { engine.setDeviceFingerprint(persistedFp) }
                } else {
                    Thread({
                        runCatching {
                            engine.setDeviceFingerprint(
                                DeviceFingerprintProvider.getFingerprint(appCtx),
                            )
                        }
                    }, "meyin-fp-init").apply { isDaemon = true }.start()
                }
                runCatching {
                    val model = listOf(Build.MANUFACTURER, Build.MODEL)
                        .map { it.orEmpty().trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .joinToString(" ")
                    if (model.isNotEmpty()) {
                        engine.setDeviceModel(model)
                    }
                }
                runCatching {
                    engine.setAppVersion(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)
                }
                instance = engine
            }
        }
    }
}
