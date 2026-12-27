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
    pub device_id: String,
    pub jti: Uuid,
    pub iat: i64,
}

#[derive(Debug, Clone, Copy)]
pub struct JwtRevocationChecked;

fn is_ws_route(path: &str) -> bool {
    path == "/api/v1/ws" || path == "/api/v1/ws/chat"
}

fn evaluate_token_revocation(
    claims_iat: i64,
    revoked_jti_present: bool,
    revoked_after: Option<i64>,
    revoked_device_after: Option<i64>,
) -> AppResult<()> {
    if revoked_jti_present {
        return Err(AppError::TokenExpired(
            "Phiên đăng nhập đã bị thu hồi".to_string(),
        ));
    }
    if let Some(ts) = revoked_after
        && claims_iat <= ts {
            return Err(AppError::TokenExpired(
                "Phiên đăng nhập đã bị thu hồi".to_string(),
            ));
        }
    if let Some(ts) = revoked_device_after
        && claims_iat <= ts {
            return Err(AppError::TokenExpired(
                "Phiên đăng nhập trên thiết bị này đã bị thu hồi".to_string(),
            ));
        }
    Ok(())
}

pub(crate) async fn ensure_token_not_revoked(
    state: &AppState,
    jti: Uuid,
    user_id: Uuid,
    device_id: &str,
    claims_iat: i64,
    is_ws: bool,
    req_path: &str,
) -> AppResult<()> {
    let mut conn = state.db.redis_conn.clone();

    let jti_key = format!("revoked_jti:{jti}");
    let user_revoked_key = format!("revoked_after:{user_id}");
    let device_revoked_key = format!("revoked_device_after:{user_id}:{device_id}");
    let vals = redis::cmd("MGET")
        .arg(&jti_key)
        .arg(&user_revoked_key)
        .arg(&device_revoked_key)
        .query_async::<Vec<Option<String>>>(&mut conn)
        .await
        .map_err(|err| {
            tracing::error!(error = %err, "Redis MGET failed while verifying token revocation (fail-closed)");
            AppError::ServiceUnavailable(
                "Dịch vụ xác thực tạm thời gián đoạn, vui lòng thử lại sau.".to_string(),
            )
        })?;

    let jti_revoked = vals.first().and_then(|v| v.as_ref()).is_some();
    let user_revoked_after = vals
        .get(1)
        .and_then(|v| v.as_deref())
        .and_then(|s| s.parse::<i64>().ok());
    let device_revoked_after = vals
        .get(2)
        .and_then(|v| v.as_deref())
        .and_then(|s| s.parse::<i64>().ok());

    if let Err(err) = evaluate_token_revocation(
        claims_iat,
        jti_revoked,
        user_revoked_after,
        device_revoked_after,
    ) {
        if is_ws {
            tracing::warn!(
                path = %req_path,
                user_id = %user_id,
                jti = %jti,
                device_id = %device_id,
                reason = %err,
                "WebSocket handshake rejected: session revoked"
            );
        }
        return Err(err);
    }

    Ok(())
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

    let auth_user = if let Some(cached) = request
        .extensions()
        .get::<AuthenticatedUser>()
        .filter(|u| u.device_id == device_id)
        .cloned()
    {
        cached
    } else {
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

        let user = AuthenticatedUser {
            user_id: claims.sub,
            device_id: device_id.clone(),
            jti: claims.jti,
            iat: claims.iat,
        };
        request.extensions_mut().insert(user.clone());
        user
    };

    // Kiểm tra jti bị thu hồi (fail-closed -> 503 nếu Redis lỗi), bỏ qua nếu middleware trước đã kiểm tra
    if request.extensions().get::<JwtRevocationChecked>().is_none() {
        ensure_token_not_revoked(
            &state,
            auth_user.jti,
            auth_user.user_id,
            &auth_user.device_id,
            auth_user.iat,
            is_ws,
            &req_path,
        )
        .await?;
        request.extensions_mut().insert(JwtRevocationChecked);
    }

    if let Err(err) =
        crate::handlers::auth::check_active_device_or_kicked(&state, auth_user.user_id, &device_id)
            .await
    {
        if is_ws {
            tracing::warn!(
                path = %req_path,
                user_id = %auth_user.user_id,
                device_id = %device_id,
                reason = %err,
                "WebSocket handshake rejected: session kicked by new device"
            );
        }
        return Err(err);
    }

    let mut response = next.run(request).await;
    if response.status().as_u16() >= 400 {
        response.extensions_mut().insert(auth_user);
    }

    Ok(response)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn evaluate_token_revocation_rejects_revoked_jti_and_revoked_after_timestamps() {
        assert!(evaluate_token_revocation(1_700_000_100, true, None, None).is_err());
        assert!(evaluate_token_revocation(1_700_000_100, false, Some(1_700_000_100), None).is_err());
        assert!(evaluate_token_revocation(1_700_000_099, false, Some(1_700_000_100), None).is_err());
        assert!(evaluate_token_revocation(1_700_000_100, false, None, Some(1_700_000_100)).is_err());
        assert!(evaluate_token_revocation(1_700_000_101, false, Some(1_700_000_100), Some(1_700_000_100)).is_ok());
        assert!(evaluate_token_revocation(1_700_000_100, false, None, None).is_ok());
    }
}
