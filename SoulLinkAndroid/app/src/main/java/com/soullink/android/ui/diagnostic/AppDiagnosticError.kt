package com.soullink.android.ui.diagnostic

import androidx.compose.runtime.Immutable
import uniffi.soullink_core.CoreDiagnosticError

/**
 * Payload lỗi kỹ thuật chuẩn hóa dùng chung cho tầng mạng, Rust Core (UniFFI), SQLite,
 * WebSocket, WebRTC, CameraX và Media3 trên toàn bộ ứng dụng Soul-Link.
 */
@Immutable
data class AppDiagnosticError(
    val featureName: String,
    val reason: String,
    val endpointOrSource: String,
    val rawDetail: String,
    val shortStackTrace: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
) {
    fun formatBannerText(): String =
        "reason=$reason tại $endpointOrSource: $rawDetail"

    fun formatClipboardDump(): String = buildString {
        appendLine("[SoulLink Diagnostic Error]")
        appendLine("featureName=$featureName")
        appendLine("reason=$reason")
        appendLine("endpointOrSource=$endpointOrSource")
        appendLine("rawDetail=$rawDetail")
        if (!shortStackTrace.isNullOrBlank()) {
            appendLine("stacktrace:")
            append(shortStackTrace)
        }
    }.trimEnd()
}

private val LOCATION_SPLIT_REGEX = Regex(
    pattern = """^(.*?)\s+tại\s+(\S+?)(?::\s*(.*))?$""",
    options = setOf(RegexOption.DOT_MATCHES_ALL),
)

private val UNIFFI_API_REGEX = Regex(
    pattern = """^code=([^,]+),\s*detail=(.*)$""",
    options = setOf(RegexOption.DOT_MATCHES_ALL),
)

private const val EMPTY_RESPONSE_FALLBACK = "máy chủ trả về phản hồi rỗng"

fun diagnosticError(
    featureName: String,
    reason: String,
    endpointOrSource: String,
    rawDetail: String?,
    shortStackTrace: String? = null,
): AppDiagnosticError {
    val cleanDetail = rawDetail?.trim().takeIf { !it.isNullOrEmpty() } ?: EMPTY_RESPONSE_FALLBACK
    return AppDiagnosticError(
        featureName = featureName,
        reason = reason.trim().ifBlank { "UnknownError" },
        endpointOrSource = endpointOrSource.trim().ifBlank { featureName },
        rawDetail = cleanDetail,
        shortStackTrace = shortStackTrace,
    )
}

fun Throwable.toDiagnosticError(
    featureName: String,
    endpointOrSource: String = featureName,
): AppDiagnosticError {
    val fallbackSource = endpointOrSource
    val classSimple = this::class.java.simpleName.ifBlank { "Exception" }
    val rawMsg = (message ?: cause?.message).orEmpty().trim()
    val trace = runCatching {
        stackTraceToString().lineSequence().take(12).joinToString("\n")
    }.getOrNull()

    // Bóc tách lớp vỏ mặc định của UniFFI AppException (`reason=...` hoặc `code=..., detail=...`)
    var uniffiCode: String? = null
    val unwrapped = when {
        rawMsg.startsWith("reason=") -> rawMsg.removePrefix("reason=").trim()
        UNIFFI_API_REGEX.matches(rawMsg) -> {
            val m = UNIFFI_API_REGEX.matchEntire(rawMsg)
            uniffiCode = m?.groupValues?.getOrNull(1)?.trim()
            m?.groupValues?.getOrNull(2)?.trim().orEmpty()
        }
        else -> rawMsg
    }

    val locMatch = LOCATION_SPLIT_REGEX.matchEntire(unwrapped)
    if (locMatch != null) {
        val parsedReason = locMatch.groupValues[1].trim().ifBlank {
            uniffiCode?.let { "API $it" } ?: classSimple
        }
        val parsedSource = locMatch.groupValues[2].trim().trimEnd(':')
            .ifBlank { fallbackSource }
        val parsedDetail = locMatch.groupValues[3].trim()
            .ifBlank { cause?.message?.trim().orEmpty() }
            .ifBlank { EMPTY_RESPONSE_FALLBACK }
        val finalReason = if (uniffiCode != null && !parsedReason.contains(uniffiCode)) {
            "$parsedReason ($uniffiCode)"
        } else {
            parsedReason
        }
        return AppDiagnosticError(
            featureName = featureName,
            reason = finalReason,
            endpointOrSource = parsedSource,
            rawDetail = parsedDetail,
            shortStackTrace = trace,
        )
    }

    val inferredReason = when {
        uniffiCode != null -> "UniFFI ApiException ($uniffiCode)"
        classSimple.equals("Storage", ignoreCase = true) ||
            unwrapped.contains("SQLite", ignoreCase = true) -> "SQLite / Storage Error"
        classSimple.equals("Crypto", ignoreCase = true) -> "E2EE Crypto Error"
        classSimple.equals("Network", ignoreCase = true) -> "Network Error"
        classSimple.equals("InvalidInput", ignoreCase = true) -> "InvalidInput"
        classSimple.equals("Api", ignoreCase = true) -> "API Error"
        else -> classSimple
    }

    val detail = unwrapped
        .ifBlank { cause?.message?.trim().orEmpty() }
        .ifBlank { EMPTY_RESPONSE_FALLBACK }

    return AppDiagnosticError(
        featureName = featureName,
        reason = inferredReason,
        endpointOrSource = fallbackSource,
        rawDetail = detail,
        shortStackTrace = trace,
    )
}

fun Throwable.isSessionExpiredError(): Boolean {
    val combined = buildString {
        append(message.orEmpty())
        append(' ')
        append(cause?.message.orEmpty())
    }
    return isSessionExpiredMessage(combined)
}

fun Throwable.isGateDeviceMismatchError(): Boolean {
    val combined = buildString {
        append(message.orEmpty())
        append(' ')
        append(cause?.message.orEmpty())
    }
    return combined.contains("ERR_DEVICE_MISMATCH", ignoreCase = true) &&
        (combined.contains("gate_token", ignoreCase = true) ||
            combined.contains("gate token", ignoreCase = true))
}

fun Throwable.isGateExpiredOrRequiredError(): Boolean {
    val combined = buildString {
        append(message.orEmpty())
        append(' ')
        append(cause?.message.orEmpty())
    }
    return isGateDeviceMismatchError() ||
        combined.contains("ERR_GATE_EXPIRED", ignoreCase = true) ||
        combined.contains("ERR_GATE_REQUIRED", ignoreCase = true) ||
        combined.contains("Invalid or expired gate token", ignoreCase = true) ||
        combined.contains("Missing or malformed gate token", ignoreCase = true) ||
        combined.contains("Cần xác thực Developer Gate", ignoreCase = true)
}

fun Throwable.isGateRequiredOnlyError(): Boolean {
    val combined = buildString {
        append(message.orEmpty())
        append(' ')
        append(cause?.message.orEmpty())
    }
    return isGateDeviceMismatchError() ||
        combined.contains("ERR_GATE_REQUIRED", ignoreCase = true) ||
        combined.contains("Cần xác thực Developer Gate", ignoreCase = true)
}

fun AppDiagnosticError.isSessionExpiredBanner(): Boolean =
    isSessionExpiredMessage("$reason $rawDetail")

fun AppDiagnosticError.isNetworkOrGatewayError(): Boolean {
    val text = "$reason $rawDetail $endpointOrSource".lowercase()
    if (text.contains("502") || text.contains("503") || text.contains("504") ||
        text.contains("520") || text.contains("521") || text.contains("522") ||
        text.contains("523") || text.contains("524") || text.contains("408") ||
        text.contains("bad gateway") || text.contains("gateway timeout") ||
        text.contains("service unavailable")
    ) {
        return true
    }
    if (text.contains("sockettimeoutexception") || text.contains("connectexception") ||
        text.contains("unknownhostexception") || text.contains("ioexception") ||
        text.contains("no route to host") || text.contains("network is unreachable") ||
        text.contains("connection refused") || text.contains("connection reset") ||
        text.contains("connection aborted") || text.contains("connection closed") ||
        text.contains("broken pipe") || text.contains("error sending request") ||
        text.contains("dns error") || text.contains("failed to connect") ||
        text.contains("timed out") || text.contains("timeout") ||
        text.contains("no internet") || text.contains("chập chờn") ||
        text.contains("mất kết nối") || text.contains("không có kết nối") ||
        text.contains("ngoại tuyến") || text.contains("offline") ||
        text.contains("failed to lookup") || text.contains("name or service not known") ||
        reason.equals("Network Error", ignoreCase = true)
    ) {
        return true
    }
    return false
}

private fun isSessionExpiredMessage(text: String): Boolean {
    if (text.isBlank()) return false
    return text.contains("ERR_SESSION_EXPIRED", ignoreCase = true) ||
        text.contains("ERR_SESSION_KICKED_NEW_DEVICE", ignoreCase = true) ||
        text.contains("Refresh token has been revoked or expired", ignoreCase = true) ||
        text.contains("Invalid refresh token signature", ignoreCase = true) ||
        text.contains("Phiên đăng nhập đã hết hạn", ignoreCase = true) ||
        text.contains("Phiên đăng nhập không hợp lệ", ignoreCase = true) ||
        text.contains("Bạn chưa đăng nhập phiên tài khoản hợp lệ", ignoreCase = true) ||
        text.contains("Cần đăng nhập để phát media", ignoreCase = true) ||
        (text.contains("/api/v1/auth/refresh", ignoreCase = true) &&
            (text.contains("401") || text.contains("403")))
}

fun CoreDiagnosticError.toAppDiagnosticError(): AppDiagnosticError {
    val reasonLabel = buildString {
        httpStatus?.let { status ->
            append("HTTP ")
            append(status.toInt())
            append(' ')
        }
        if (errorCode.isNotBlank()) {
            if (isNotEmpty()) append('(')
            append(errorCode)
            if (httpStatus != null) append(')')
        }
    }.ifBlank { "RustCoreError" }

    return AppDiagnosticError(
        featureName = scope.name,
        reason = reasonLabel,
        endpointOrSource = endpointUrl.ifBlank { "rust-core::${scope.name}" },
        rawDetail = rawDetail.ifBlank { message.ifBlank { EMPTY_RESPONSE_FALLBACK } },
        shortStackTrace = null,
        timestampMs = timestampMs,
    )
}
