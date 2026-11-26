use chrono::Utc;
use serde::{Deserialize, Serialize};
use thiserror::Error;

#[derive(Debug, Error, uniffi::Error)]
pub enum SoulLinkError {
    #[error("Storage error: {reason}")]
    Storage { reason: String },

    #[error("Cryptography error: {reason}")]
    Crypto { reason: String },

    #[error("Network error: {reason}")]
    Network { reason: String },

    #[error("API error ({code}): {detail}")]
    Api { code: String, detail: String },

    #[error("Invalid input: {reason}")]
    InvalidInput { reason: String },
}

/// Internal backward-compatibility alias while modules migrate incrementally.
pub type AppError = SoulLinkError;

/// Feature/domain scope associated with an in-app diagnostic error banner.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize, uniffi::Enum)]
pub enum DiagnosticScope {
    Gate,
    Auth,
    Feed,
    Bookmarks,
    Likes,
    Stories,
    ChatDirect,
    ChatGroup,
    ChatArchive,
    Couple,
    Friends,
    Notifications,
    Profile,
    VideoUpload,
    WebSocket,
    Storage,
    CccdVerify,
    Telemetry,
    Unknown,
}

/// Structured cross-platform diagnostic payload pushed to Kotlin / SwiftUI Debug Banners.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct CoreDiagnosticError {
    pub scope: DiagnosticScope,
    pub http_status: Option<u16>,
    pub error_code: String,
    pub endpoint_url: String,
    pub message: String,
    pub raw_detail: String,
    pub timestamp_ms: i64,
}

impl CoreDiagnosticError {
    pub fn new(
        scope: DiagnosticScope,
        http_status: Option<u16>,
        error_code: impl Into<String>,
        endpoint_url: impl Into<String>,
        message: impl Into<String>,
        raw_detail: impl Into<String>,
    ) -> Self {
        let raw_code = error_code.into();
        let clean_code = if raw_code.trim().is_empty() {
            "ERR_UNKNOWN".to_string()
        } else {
            raw_code.trim().to_string()
        };

        let raw_msg = message.into();
        let clean_msg = if raw_msg.trim().is_empty() {
            "Yêu cầu thất bại".to_string()
        } else {
            raw_msg.trim().to_string()
        };

        let raw_det = raw_detail.into();
        let clean_det = if raw_det.trim().is_empty() {
            clean_msg.clone()
        } else {
            raw_det.trim().to_string()
        };

        Self {
            scope,
            http_status,
            error_code: clean_code,
            endpoint_url: endpoint_url.into().trim().to_string(),
            message: clean_msg,
            raw_detail: clean_det,
            timestamp_ms: Utc::now().timestamp_millis(),
        }
    }

    pub fn from_app_error(
        scope: DiagnosticScope,
        endpoint_url: impl Into<String>,
        err: &AppError,
    ) -> Self {
        let fallback_url = endpoint_url.into();
        match err {
            AppError::Api { code, detail } => {
                let status = parse_http_status_from_text(detail);
                Self::new(
                    scope,
                    status,
                    code.clone(),
                    extract_endpoint_from_text(detail).unwrap_or(fallback_url),
                    detail.clone(),
                    detail.clone(),
                )
            }
            AppError::Network { reason } => {
                let status = parse_http_status_from_text(reason);
                let code = if let Some(st) = status {
                    format!("HTTP_{st}")
                } else if reason.contains("SocketTimeoutException") {
                    "ERR_TIMEOUT".to_string()
                } else if reason.contains("ConnectException") {
                    "ERR_CONNECT".to_string()
                } else if reason.contains("JsonParseException") {
                    "ERR_JSON_PARSE".to_string()
                } else {
                    "ERR_NETWORK".to_string()
                };
                Self::new(
                    scope,
                    status,
                    code,
                    extract_endpoint_from_text(reason).unwrap_or(fallback_url),
                    reason.clone(),
                    reason.clone(),
                )
            }
            AppError::Storage { reason } => Self::new(
                scope,
                None,
                "ERR_STORAGE",
                fallback_url,
                reason.clone(),
                reason.clone(),
            ),
            AppError::Crypto { reason } => Self::new(
                scope,
                None,
                "ERR_CRYPTO",
                fallback_url,
                reason.clone(),
                reason.clone(),
            ),
            AppError::InvalidInput { reason } => Self::new(
                scope,
                None,
                "ERR_INVALID_INPUT",
                fallback_url,
                reason.clone(),
                reason.clone(),
            ),
        }
    }
}

/// Extracts an HTTP 3-digit status code from strings like `"HTTP 404 Not Found tại https://..."`.
pub fn parse_http_status_from_text(text: &str) -> Option<u16> {
    let idx = text.find("HTTP ")?;
    let after = &text[idx + 5..];
    let digits: String = after.chars().take_while(|c| c.is_ascii_digit()).collect();
    if digits.len() == 3 {
        digits.parse::<u16>().ok()
    } else {
        None
    }
}

/// Extracts endpoint URL from standardized `"<reason> tại <url>: <detail>"` strings.
pub fn extract_endpoint_from_text(text: &str) -> Option<String> {
    let marker = " tại ";
    let idx = text.find(marker)?;
    let rest = &text[idx + marker.len()..];
    let token = rest
        .split_whitespace()
        .next()?
        .trim_end_matches(':')
        .trim();
    if token.is_empty() {
        None
    } else {
        Some(token.to_string())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn diagnostic_error_extracts_http_404_and_bookmarks_endpoint() {
        let err = AppError::Api {
            code: "ERR_NOT_FOUND".to_string(),
            detail: "HTTP 404 Not Found tại https://api.soullink.test/api/v1/users/me/bookmarks: [ERR_NOT_FOUND] Không tìm thấy tài nguyên".to_string(),
        };

        let diag = CoreDiagnosticError::from_app_error(
            DiagnosticScope::Bookmarks,
            "https://api.soullink.test/api/v1/users/me/bookmarks",
            &err,
        );

        assert_eq!(diag.scope, DiagnosticScope::Bookmarks);
        assert_eq!(diag.http_status, Some(404));
        assert_eq!(diag.error_code, "ERR_NOT_FOUND");
        assert_eq!(
            diag.endpoint_url,
            "https://api.soullink.test/api/v1/users/me/bookmarks"
        );
        assert!(diag.timestamp_ms > 0);
    }
}
