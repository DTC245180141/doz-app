package com.soullink.android.ui.diagnostic

import com.soullink.android.BuildConfig

/**
 * Công tắc bật/tắt toàn cục cho hệ thống hiển thị lỗi kỹ thuật trực tiếp trên UI.
 * Tự động bật ở bản `debug` / `staging` và tắt hoàn toàn ở bản `release`.
 */
object DebugDiagnosticConfig {
    val isEnabled: Boolean
        get() = BuildConfig.SHOW_INLINE_DEBUG_ERRORS
}
