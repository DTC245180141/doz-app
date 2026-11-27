use axum::http::{header::AUTHORIZATION, HeaderMap, Uri};
use chrono::{DateTime, Duration, Utc};
use jsonwebtoken::{decode, encode, Algorithm, DecodingKey, EncodingKey, Header, Validation};
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::error::{AppError, AppResult};

pub const GATE_TOKEN_TTL_SECS: i64 = 30 * 24 * 60 * 60;
pub const ACCESS_TOKEN_TTL_SECS: i64 = 24 * 60 * 60;
pub const REFRESH_TOKEN_TTL_SECS: i64 = 30 * 24 * 60 * 60;

const TOKEN_TYPE_GATE: &str = "gate";
const TOKEN_TYPE_ACCESS: &str = "access";
const TOKEN_TYPE_REFRESH: &str = "refresh";

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GateClaims {
    pub sub: Uuid,
    pub device_id: String,
    pub token_type: String,
    pub iat: i64,
    pub exp: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AuthClaims {
    pub sub: Uuid,
    pub access_key_id: Uuid,
    pub device_id: String,
    pub token_type: String,
    pub jti: Uuid,
    pub iat: i64,
    pub exp: i64,
}

#[derive(Debug, Clone)]
pub struct IssuedTokenPair {
    pub access_token: String,
    pub refresh_token: String,
    pub refresh_jti: Uuid,
    pub access_expires_at: DateTime<Utc>,
    pub refresh_expires_at: DateTime<Utc>,
}

pub fn issue_gate_token(
    jwt_secret: &str,
    access_key_id: Uuid,
    device_id: &str,
) -> AppResult<(String, DateTime<Utc>)> {
    let now = Utc::now();
    let expires_at = now + Duration::seconds(GATE_TOKEN_TTL_SECS);
    let claims = GateClaims {
        sub: access_key_id,
        device_id: device_id.to_string(),
        token_type: TOKEN_TYPE_GATE.to_string(),
        iat: now.timestamp(),
        exp: expires_at.timestamp(),
    };

    let token = encode(
        &Header::new(Algorithm::HS256),
        &claims,
        &EncodingKey::from_secret(jwt_secret.as_bytes()),
    )
    .map_err(|err| AppError::Internal(format!("failed to sign gate token: {err}")))?;

    Ok((token, expires_at))
}

pub fn verify_gate_token(jwt_secret: &str, token: &str) -> AppResult<GateClaims> {
    let mut validation = Validation::new(Algorithm::HS256);
    validation.validate_exp = true;

    let decoded = decode::<GateClaims>(
        token,
        &DecodingKey::from_secret(jwt_secret.as_bytes()),
        &validation,
    )
    .map_err(|_| AppError::GateExpired("Invalid or expired gate token".to_string()))?;

    if decoded.claims.token_type != TOKEN_TYPE_GATE {
        return Err(AppError::GateExpired("Invalid gate token type".to_string()));
    }

    Ok(decoded.claims)
}

pub fn verify_access_token(jwt_secret: &str, token: &str) -> AppResult<AuthClaims> {
    let mut validation = Validation::new(Algorithm::HS256);
    validation.validate_exp = true;

    let decoded = decode::<AuthClaims>(
        token,
        &DecodingKey::from_secret(jwt_secret.as_bytes()),
        &validation,
    )
    .map_err(|err| match err.kind() {
        jsonwebtoken::errors::ErrorKind::ExpiredSignature => {
            AppError::TokenExpired("Token Expired".to_string())
        }
        _ => AppError::Unauthorized("Invalid access token".to_string()),
    })?;

    if decoded.claims.token_type != TOKEN_TYPE_ACCESS {
        return Err(AppError::Unauthorized(
            "Invalid access token type".to_string(),
        ));
    }

    Ok(decoded.claims)
}

pub fn verify_refresh_token(jwt_secret: &str, token: &str) -> AppResult<AuthClaims> {
    let mut validation = Validation::new(Algorithm::HS256);
    validation.validate_exp = true;

    let decoded = decode::<AuthClaims>(
        token,
        &DecodingKey::from_secret(jwt_secret.as_bytes()),
        &validation,
    )
    .map_err(|_| AppError::Unauthorized("Invalid or expired refresh token".to_string()))?;

    if decoded.claims.token_type != TOKEN_TYPE_REFRESH {
        return Err(AppError::Unauthorized(
            "Invalid refresh token type".to_string(),
        ));
    }

    Ok(decoded.claims)
}

pub fn issue_auth_tokens(
    jwt_secret: &str,
    user_id: Uuid,
    access_key_id: Uuid,
    device_id: &str,
) -> AppResult<IssuedTokenPair> {
    let now = Utc::now();
    let access_expires_at = now + Duration::seconds(ACCESS_TOKEN_TTL_SECS);
    let refresh_expires_at = now + Duration::seconds(REFRESH_TOKEN_TTL_SECS);
    let encoding_key = EncodingKey::from_secret(jwt_secret.as_bytes());
    let header = Header::new(Algorithm::HS256);

    let session_jti = Uuid::now_v7();
    let access_claims = AuthClaims {
        sub: user_id,
        access_key_id,
        device_id: device_id.to_string(),
        token_type: TOKEN_TYPE_ACCESS.to_string(),
        jti: session_jti,
        iat: now.timestamp(),
        exp: access_expires_at.timestamp(),
    };

    let refresh_jti = session_jti;
    let refresh_claims = AuthClaims {
        sub: user_id,
        access_key_id,
        device_id: device_id.to_string(),
        token_type: TOKEN_TYPE_REFRESH.to_string(),
        jti: refresh_jti,
        iat: now.timestamp(),
        exp: refresh_expires_at.timestamp(),
    };

    let access_token = encode(&header, &access_claims, &encoding_key)
        .map_err(|err| AppError::Internal(format!("failed to sign access token: {err}")))?;
    let refresh_token = encode(&header, &refresh_claims, &encoding_key)
        .map_err(|err| AppError::Internal(format!("failed to sign refresh token: {err}")))?;

    Ok(IssuedTokenPair {
        access_token,
        refresh_token,
        refresh_jti,
        access_expires_at,
        refresh_expires_at,
    })
}

pub fn extract_bearer_token(headers: &HeaderMap) -> AppResult<&str> {
    let auth_header = headers
        .get(AUTHORIZATION)
        .ok_or_else(|| AppError::Unauthorized("Missing Authorization header".to_string()))?
        .to_str()
        .map_err(|_| AppError::Unauthorized("Malformed Authorization header".to_string()))?;

    let token = auth_header
        .strip_prefix("Bearer ")
        .map(str::trim)
        .filter(|value| !value.is_empty())
        .ok_or_else(|| {
            AppError::Unauthorized("Authorization header must use Bearer scheme".to_string())
        })?;

    Ok(token)
}

pub fn extract_query_param(uri: &Uri, key: &str) -> Option<String> {
    let query = uri.query()?;
    for pair in query.split('&') {
        let mut parts = pair.splitn(2, '=');
        let k = parts.next()?.trim();
        if k == key {
            let raw_val = parts.next().unwrap_or("").trim();
            if raw_val.is_empty() {
                return None;
            }
            let decoded = percent_decode_query_value(raw_val);
            let trimmed = decoded.trim();
            if !trimmed.is_empty() {
                return Some(trimmed.to_string());
            }
        }
    }
    None
}

fn percent_decode_query_value(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let (Some(hi), Some(lo)) = (
                (bytes[i + 1] as char).to_digit(16),
                (bytes[i + 2] as char).to_digit(16),
            ) {
                out.push(((hi << 4) | lo) as u8);
                i += 3;
                continue;
            }
        }
        if bytes[i] == b'+' {
            out.push(b' ');
        } else {
            out.push(bytes[i]);
        }
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

pub fn extract_ws_access_token(headers: &HeaderMap, uri: &Uri) -> AppResult<String> {
    if let Ok(bearer) = extract_bearer_token(headers) {
        return Ok(bearer.to_string());
    }
    if let Some(query_token) = extract_query_param(uri, "token")
        .or_else(|| extract_query_param(uri, "access_token"))
    {
        return Ok(query_token);
    }
    Err(AppError::Unauthorized(
        "Missing Authorization header or token query parameter".to_string(),
    ))
}

pub fn authenticate_access_request(
    headers: &HeaderMap,
    jwt_secret: &str,
    expected_device_id: &str,
) -> AppResult<AuthClaims> {
    let bearer = extract_bearer_token(headers)?;
    let claims = verify_access_token(jwt_secret, bearer)?;

    if claims.device_id != expected_device_id {
        return Err(AppError::DeviceMismatch(
            "Device Mismatch: access_token does not belong to this device".to_string(),
        ));
    }

    Ok(claims)
}

pub fn authenticate_ws_access_request(
    headers: &HeaderMap,
    uri: &Uri,
    jwt_secret: &str,
    expected_device_id: &str,
) -> AppResult<AuthClaims> {
    let token = extract_ws_access_token(headers, uri)?;
    let claims = verify_access_token(jwt_secret, &token)?;

    if claims.device_id != expected_device_id {
        return Err(AppError::DeviceMismatch(
            "Device Mismatch: access_token does not belong to this device".to_string(),
        ));
    }

    Ok(claims)
}

#[cfg(test)]
mod tests {
    use super::*;
    use shared_types::WsEvent;

    #[test]
    fn issue_and_verify_gate_token_roundtrip_with_30_day_ttl() {
        let secret = "unit-test-jwt-secret-key-2026";
        let key_id = Uuid::new_v4();
        let device_id = "dev-gate-01";

        let issued = issue_gate_token(secret, key_id, device_id);
        assert!(issued.is_ok());
        if let Ok((token, expires_at)) = issued {
            let remaining = (expires_at - Utc::now()).num_seconds();
            assert!(remaining > 29 * 24 * 60 * 60, "remaining={remaining}");
            let decoded = verify_gate_token(secret, &token);
            assert!(decoded.is_ok());
            if let Ok(claims) = decoded {
                assert_eq!(claims.sub, key_id);
                assert_eq!(claims.device_id, device_id);
            }
        }
    }

    #[test]
    fn issue_and_verify_access_and_refresh_tokens_roundtrip() {
        let secret = "unit-test-jwt-secret-key-2026";
        let user_id = Uuid::now_v7();
        let key_id = Uuid::new_v4();
        let device_id = "dev-unit-01";

        let pair = issue_auth_tokens(secret, user_id, key_id, device_id);
        assert!(pair.is_ok());
        if let Ok(tokens) = pair {
            let access = verify_access_token(secret, &tokens.access_token);
            assert!(access.is_ok());
            if let Ok(claims) = access {
                assert_eq!(claims.sub, user_id);
                assert_eq!(claims.device_id, device_id);
            }

            let refresh = verify_refresh_token(secret, &tokens.refresh_token);
            assert!(refresh.is_ok());
            if let Ok(claims) = refresh {
                assert_eq!(claims.sub, user_id);
                assert_eq!(claims.jti, tokens.refresh_jti);
            }

            // Cross-type token misuse must be rejected
            assert!(verify_access_token(secret, &tokens.refresh_token).is_err());
            assert!(verify_refresh_token(secret, &tokens.access_token).is_err());
        }
    }

    #[test]
    fn ws_event_messages_read_serializes_with_screaming_snake_tag() {
        let reader_id = Uuid::new_v4();
        let peer_id = Uuid::new_v4();
        let read_at = Utc::now();
        let event = WsEvent::MessagesRead {
            reader_id,
            peer_id,
            read_at,
        };

        let encoded = serde_json::to_string(&event);
        assert!(encoded.is_ok());
        if let Ok(json) = encoded {
            assert!(json.contains("\"event\":\"MESSAGES_READ\""));
            let decoded: Result<WsEvent, _> = serde_json::from_str(&json);
            assert_eq!(decoded.ok(), Some(event));
        }
    }

    #[test]
    fn extract_ws_access_token_supports_header_and_query_param() {
        let mut headers = HeaderMap::new();
        let uri_with_query: Uri = "/api/v1/ws/chat?token=jwt.from.query&gate_token=gate.123"
            .parse()
            .expect("valid uri");
        assert_eq!(
            extract_ws_access_token(&headers, &uri_with_query).expect("query token"),
            "jwt.from.query"
        );
        assert_eq!(
            extract_query_param(&uri_with_query, "gate_token").as_deref(),
            Some("gate.123")
        );

        headers.insert(
            AUTHORIZATION,
            axum::http::HeaderValue::from_static("Bearer jwt.from.header"),
        );
        assert_eq!(
            extract_ws_access_token(&headers, &uri_with_query).expect("header takes precedence"),
            "jwt.from.header"
        );
    }
}
