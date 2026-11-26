use crate::error::{CoreDiagnosticError, DiagnosticScope, SoulLinkError};
use crate::events::CoreEventBus;

/// Xác định phạm vi màn hình/module từ đường dẫn API để tự động đẩy Diagnostic lên Debug Banner.
pub fn classify_diagnostic_scope(path_or_url: &str) -> Option<DiagnosticScope> {
    let lower = path_or_url.to_ascii_lowercase();
    if lower.contains("/users/me/bookmarks") || lower.contains("/bookmark") {
        Some(DiagnosticScope::Bookmarks)
    } else if lower.contains("/users/me/likes") || lower.contains("/react") {
        Some(DiagnosticScope::Likes)
    } else if lower.contains("/posts/feed") || lower.contains("/api/v1/posts") {
        Some(DiagnosticScope::Feed)
    } else if lower.contains("/api/v1/stories") {
        Some(DiagnosticScope::Stories)
    } else if lower.contains("/api/v1/couple") || lower.contains("/api/v1/moods") {
        Some(DiagnosticScope::Couple)
    } else if lower.contains("/api/v1/notifications") {
        Some(DiagnosticScope::Notifications)
    } else if lower.contains("/api/v1/media/video") || lower.contains("/api/media/upload") {
        Some(DiagnosticScope::VideoUpload)
    } else if lower.contains("/api/v1/account/verify-cccd") || lower.contains("/api/account/verify-cccd") {
        Some(DiagnosticScope::CccdVerify)
    } else if lower.contains("/telemetry/device") {
        Some(DiagnosticScope::Telemetry)
    } else if lower.contains("/api/v1/gate") {
        Some(DiagnosticScope::Gate)
    } else if lower.contains("/api/v1/auth") {
        Some(DiagnosticScope::Auth)
    } else if lower.contains("/api/v1/friends") {
        Some(DiagnosticScope::Friends)
    } else if lower.contains("/api/v1/chat") {
        Some(DiagnosticScope::ChatDirect)
    } else if lower.contains("/api/v1/groups") {
        Some(DiagnosticScope::ChatGroup)
    } else {
        None
    }
}

/// Kiểm tra mã HTTP tạm thời có thể tự động retry một cách an toàn.
pub fn is_retryable_status(status: u16) -> bool {
    matches!(status, 408 | 429 | 500 | 502 | 503 | 504 | 520..=524)
}

pub fn is_retryable_reqwest_error(err: &reqwest::Error) -> bool {
    err.is_timeout() || err.is_connect() || err.is_request()
}

pub fn is_retryable_error(err: &SoulLinkError) -> bool {
    match err {
        SoulLinkError::Network { .. } => true,
        SoulLinkError::Api { code, .. } => {
            if let Some(rest) = code.strip_prefix("HTTP_")
                && let Ok(status) = rest.parse::<u16>()
            {
                return is_retryable_status(status);
            }
            false
        }
        _ => false,
    }
}

pub fn is_session_expired_error(err: &SoulLinkError) -> bool {
    matches!(err, SoulLinkError::Api { code, .. } if code == "ERR_SESSION_EXPIRED")
}

pub fn emit_http_diagnostic(
    event_bus: &CoreEventBus,
    explicit_scope: Option<DiagnosticScope>,
    endpoint_url: &str,
    err: &SoulLinkError,
) {
    if is_session_expired_error(err) {
        return;
    }
    let Some(scope) = explicit_scope.or_else(|| classify_diagnostic_scope(endpoint_url)) else {
        return;
    };
    let diag = CoreDiagnosticError::from_app_error(scope, endpoint_url.to_string(), err);
    event_bus.raise_diagnostic(diag);
}

pub fn clear_http_diagnostic(
    event_bus: &CoreEventBus,
    explicit_scope: Option<DiagnosticScope>,
    endpoint_url: &str,
) {
    if let Some(scope) = explicit_scope.or_else(|| classify_diagnostic_scope(endpoint_url)) {
        event_bus.clear_diagnostic(scope);
    }
}
