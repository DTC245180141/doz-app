use axum::{
    http::StatusCode,
    response::{IntoResponse, Response},
    Json,
};
use shared_types::ApiResponse;
use thiserror::Error;

pub type AppResult<T> = Result<T, AppError>;

#[derive(Debug, Error)]
pub enum AppError {
    #[error("configuration error: {0}")]
    Config(String),

    #[error("database error: {0}")]
    Database(#[from] sqlx::Error),

    #[error("redis error: {0}")]
    Redis(#[from] redis::RedisError),

    #[error("bad request: {0}")]
    BadRequest(String),

    #[error("unauthorized: {0}")]
    Unauthorized(String),

    #[error("token expired: {0}")]
    TokenExpired(String),

    #[error("session kicked by new device: {0}")]
    SessionKickedNewDevice(String),

    #[error("gate token expired: {0}")]
    GateExpired(String),

    #[error("request expired: {0}")]
    RequestExpired(String),

    #[error("replay attack detected: {0}")]
    ReplayAttack(String),

    #[error("invalid signature: {0}")]
    InvalidSignature(String),

    #[error("forbidden: {0}")]
    Forbidden(String),

    #[error("device mismatch: {0}")]
    DeviceMismatch(String),

    #[error("not found: {0}")]
    NotFound(String),

    #[error("conflict: {0}")]
    Conflict(String),

    #[error("too many requests: {0}")]
    TooManyRequests(String),

    #[error("service unavailable: {0}")]
    ServiceUnavailable(String),

    #[error("internal server error: {0}")]
    Internal(String),
}

impl AppError {
    pub fn status_and_code(&self) -> (StatusCode, &'static str, String) {
        match self {
            Self::Config(msg) => {
                tracing::error!(error = %msg, "Server configuration error");
                (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    "ERR_INTERNAL",
                    "Internal server configuration error".to_string(),
                )
            }
            Self::Database(err) => {
                tracing::error!(error = %err, "Database operation failed");
                (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    "ERR_INTERNAL",
                    "Database operation failed".to_string(),
                )
            }
            Self::Redis(err) => {
                tracing::error!(error = %err, "Redis operation failed");
                (
                    StatusCode::SERVICE_UNAVAILABLE,
                    "ERR_SERVICE_UNAVAILABLE",
                    "Cache service unavailable".to_string(),
                )
            }
            Self::BadRequest(msg) => (StatusCode::BAD_REQUEST, "ERR_BAD_REQUEST", msg.clone()),
            Self::Unauthorized(msg) => (StatusCode::UNAUTHORIZED, "ERR_UNAUTHORIZED", msg.clone()),
            Self::TokenExpired(msg) => (
                StatusCode::UNAUTHORIZED,
                "ERR_TOKEN_EXPIRED",
                msg.clone(),
            ),
            Self::SessionKickedNewDevice(msg) => (
                StatusCode::UNAUTHORIZED,
                "ERR_SESSION_KICKED_NEW_DEVICE",
                msg.clone(),
            ),
            Self::GateExpired(msg) => (StatusCode::UNAUTHORIZED, "ERR_GATE_EXPIRED", msg.clone()),
            Self::RequestExpired(msg) => (
                StatusCode::UNAUTHORIZED,
                "ERR_TIMESTAMP_EXPIRED",
                msg.clone(),
            ),
            Self::ReplayAttack(msg) => (
                StatusCode::UNAUTHORIZED,
                "ERR_NONCE_REPLAYED",
                msg.clone(),
            ),
            Self::InvalidSignature(msg) => (
                StatusCode::UNAUTHORIZED,
                "ERR_INVALID_SIGNATURE",
                msg.clone(),
            ),
            Self::Forbidden(msg) => (StatusCode::FORBIDDEN, "ERR_FORBIDDEN", msg.clone()),
            Self::DeviceMismatch(msg) => {
                (StatusCode::FORBIDDEN, "ERR_DEVICE_MISMATCH", msg.clone())
            }
            Self::NotFound(msg) => (StatusCode::NOT_FOUND, "ERR_NOT_FOUND", msg.clone()),
            Self::Conflict(msg) => (StatusCode::CONFLICT, "ERR_CONFLICT", msg.clone()),
            Self::TooManyRequests(msg) => (
                StatusCode::TOO_MANY_REQUESTS,
                "ERR_TOO_MANY_REQUESTS",
                msg.clone(),
            ),
            Self::ServiceUnavailable(msg) => (
                StatusCode::SERVICE_UNAVAILABLE,
                "ERR_SERVICE_UNAVAILABLE",
                msg.clone(),
            ),
            Self::Internal(msg) => {
                tracing::error!(error = %msg, "Internal server error");
                (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    "ERR_INTERNAL",
                    "Internal server error".to_string(),
                )
            }
        }
    }
}

impl IntoResponse for AppError {
    fn into_response(self) -> Response {
        let (status, error_code, client_message) = self.status_and_code();
        let body = ApiResponse::<()>::err(error_code, client_message);
        (status, Json(body)).into_response()
    }
}
