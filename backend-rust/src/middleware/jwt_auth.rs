use axum::{
    extract::{Request, State},
    middleware::Next,
    response::Response,
};
use uuid::Uuid;

use crate::{
    error::{AppError, AppResult},
    jwt::{authenticate_access_request, authenticate_ws_access_request},
    middleware::zero_trust::VerifiedDevice,
    state::AppState,
};

#[derive(Debug, Clone)]
pub struct AuthenticatedUser {
    pub user_id: Uuid,
    pub access_key_id: Uuid,
    pub device_id: String,
}

fn is_ws_route(path: &str) -> bool {
    path == "/api/v1/ws" || path == "/api/v1/ws/chat"
}

pub async fn require_jwt_auth(
    State(state): State<AppState>,
    mut request: Request,
    next: Next,
) -> AppResult<Response> {
    let req_path = request.uri().path().to_string();
    let is_ws = is_ws_route(&req_path);

    let device_id = request
        .extensions()
        .get::<VerifiedDevice>()
        .map(|dev| dev.device_id.clone())
        .ok_or_else(|| {
            let err = AppError::Unauthorized("Missing verified device context".to_string());
            if is_ws {
                tracing::warn!(path = %req_path, reason = %err, "WebSocket handshake rejected");
            }
            err
        })?;

    let claims = if is_ws {
        authenticate_ws_access_request(
            request.headers(),
            request.uri(),
            &state.config.jwt_secret,
            &device_id,
        )
    } else {
        authenticate_access_request(
            request.headers(),
            &state.config.jwt_secret,
            &device_id,
        )
    }
    .map_err(|err| {
        if is_ws {
            tracing::warn!(
                path = %req_path,
                device_id = %device_id,
                reason = %err,
                "WebSocket handshake JWT auth failed"
            );
        }
        err
    })?;

    // Kiểm tra xem phiên đăng nhập của user đã bị admin thu hồi trên Redis chưa
    if let Ok(mut conn) = state
        .db
        .redis_client
        .get_multiplexed_async_connection()
        .await
    {
        if let Ok(Some(revoked_after)) = redis::cmd("GET")
            .arg(format!("revoked_after:{}", claims.sub))
            .query_async::<Option<i64>>(&mut conn)
            .await
        {
            if claims.iat <= revoked_after {
                let err = AppError::TokenExpired(
                    "Phiên đăng nhập đã bị thu hồi bởi quản trị viên".to_string(),
                );
                if is_ws {
                    tracing::warn!(
                        path = %req_path,
                        user_id = %claims.sub,
                        device_id = %device_id,
                        reason = %err,
                        "WebSocket handshake rejected: session revoked"
                    );
                }
                return Err(err);
            }
        }
    }

    request.extensions_mut().insert(AuthenticatedUser {
        user_id: claims.sub,
        access_key_id: claims.access_key_id,
        device_id,
    });

    Ok(next.run(request).await)
}
