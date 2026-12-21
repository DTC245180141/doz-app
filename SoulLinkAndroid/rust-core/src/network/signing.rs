use chrono::Utc;
use hmac::{Hmac, Mac};
use reqwest::header::{HeaderMap, HeaderName, HeaderValue, AUTHORIZATION, CONTENT_TYPE};
use serde::de::DeserializeOwned;
use sha2::{Digest, Sha256};
use uuid::Uuid;

use crate::error::SoulLinkError;
use crate::{ApiResponse, SignedHeadersDto};

type HmacSha256 = Hmac<Sha256>;

#[derive(Debug, Clone)]
pub struct SignedApiOutcome<Res> {
    pub status: reqwest::StatusCode,
    pub url: String,
    pub response: ApiResponse<Res>,
}

pub fn build_canonical_string(
    method: &str,
    path: &str,
    timestamp: &str,
    nonce: &str,
    body_sha256_hex: &str,
) -> String {
    format!(
        "{}\n{}\n{}\n{}\n{}",
        method.trim().to_uppercase(),
        path.trim(),
        timestamp.trim(),
        nonce.trim(),
        body_sha256_hex.trim()
    )
}

/// Safe non-secret identifier for diagnosing HMAC secret mismatches between client and backend.
pub fn secret_fingerprint_label(hmac_secret: &str) -> String {
    if hmac_secret == obfstr::obfstr!("dev-mock-hmac-secret-do-not-use-in-prod") {
        return "MOCK_FALLBACK(dev-mock-hmac-secret)".to_string();
    }
    let digest = Sha256::digest(hmac_secret.as_bytes());
    let hex_digest = hex::encode(digest);
    format!("sha256:{}", &hex_digest[..8])
}

pub fn sign_zero_trust_digest(
    device_id: &str,
    hmac_secret: &str,
    server_time_offset_secs: i64,
    method: &str,
    path: &str,
    body_sha256_hex: &str,
) -> Result<SignedHeadersDto, SoulLinkError> {
    let secret = hmac_secret.trim();
    if secret.is_empty() {
        return Err(SoulLinkError::Crypto {
            reason: "Meyin: thiếu SOULLINK_HMAC_SECRET hợp lệ để ký yêu cầu Zero-Trust"
                .to_string(),
        });
    }

    let timestamp = (Utc::now().timestamp() + server_time_offset_secs).to_string();
    let nonce = Uuid::new_v4().simple().to_string();
    let canonical = build_canonical_string(method, path, &timestamp, &nonce, body_sha256_hex);

    let mut mac = <HmacSha256 as Mac>::new_from_slice(secret.as_bytes()).map_err(|err| {
        SoulLinkError::Crypto {
            reason: format!("HMAC key init failed: {err}"),
        }
    })?;
    mac.update(canonical.as_bytes());
    let signature = hex::encode(mac.finalize().into_bytes());

    Ok(SignedHeadersDto {
        device_id: device_id.to_string(),
        timestamp,
        nonce,
        signature,
    })
}

pub fn sign_zero_trust_bytes(
    device_id: &str,
    hmac_secret: &str,
    server_time_offset_secs: i64,
    method: &str,
    path: &str,
    body_bytes: &[u8],
) -> Result<SignedHeadersDto, SoulLinkError> {
    let body_hash = hex::encode(Sha256::digest(body_bytes));
    sign_zero_trust_digest(
        device_id,
        hmac_secret,
        server_time_offset_secs,
        method,
        path,
        &body_hash,
    )
}

#[allow(clippy::too_many_arguments)]
pub fn build_signed_headers_from_digest(
    device_id: &str,
    hmac_secret: &str,
    server_time_offset_secs: i64,
    method: &str,
    path: &str,
    body_sha256_hex: &str,
    content_type: Option<&str>,
    bearer: Option<&str>,
) -> Result<HeaderMap, SoulLinkError> {
    let signed = sign_zero_trust_digest(
        device_id,
        hmac_secret,
        server_time_offset_secs,
        method,
        path,
        body_sha256_hex,
    )?;

    let mut headers = HeaderMap::new();
    if let Some(ct) = content_type {
        let hv = HeaderValue::from_str(ct).map_err(|err| SoulLinkError::InvalidInput {
            reason: err.to_string(),
        })?;
        headers.insert(CONTENT_TYPE, hv);
    }

    headers.insert(
        HeaderName::from_static("x-device-id"),
        HeaderValue::from_str(&signed.device_id).map_err(|err| SoulLinkError::InvalidInput {
            reason: err.to_string(),
        })?,
    );
    headers.insert(
        HeaderName::from_static("x-timestamp"),
        HeaderValue::from_str(&signed.timestamp).map_err(|err| SoulLinkError::InvalidInput {
            reason: err.to_string(),
        })?,
    );
    headers.insert(
        HeaderName::from_static("x-nonce"),
        HeaderValue::from_str(&signed.nonce).map_err(|err| SoulLinkError::InvalidInput {
            reason: err.to_string(),
        })?,
    );
    headers.insert(
        HeaderName::from_static("x-signature"),
        HeaderValue::from_str(&signed.signature).map_err(|err| SoulLinkError::InvalidInput {
            reason: err.to_string(),
        })?,
    );

    if let Some(token) = bearer.map(str::trim).filter(|t| !t.is_empty()) {
        headers.insert(
            AUTHORIZATION,
            HeaderValue::from_str(&format!("Bearer {token}")).map_err(|err| {
                SoulLinkError::InvalidInput {
                    reason: err.to_string(),
                }
            })?,
        );
    }

    Ok(headers)
}

#[allow(clippy::too_many_arguments)]
pub fn build_signed_headers(
    device_id: &str,
    hmac_secret: &str,
    server_time_offset_secs: i64,
    method: &str,
    path: &str,
    body_bytes: &[u8],
    content_type: Option<&str>,
    bearer: Option<&str>,
) -> Result<HeaderMap, SoulLinkError> {
    let body_hash = hex::encode(Sha256::digest(body_bytes));
    build_signed_headers_from_digest(
        device_id,
        hmac_secret,
        server_time_offset_secs,
        method,
        path,
        &body_hash,
        content_type,
        bearer,
    )
}

pub fn format_reqwest_error(err: &reqwest::Error, url: &str) -> String {
    let lower = err.to_string().to_lowercase();

    if err.is_timeout() || lower.contains("timed out") || lower.contains("timeout") {
        return format!("SocketTimeoutException tại {url}: {err}");
    }

    if err.is_connect()
        || lower.contains("dns")
        || lower.contains("failed to lookup")
        || lower.contains("name or service not known")
        || lower.contains("connection refused")
        || lower.contains("network is unreachable")
    {
        return format!("ConnectException tại {url}: {err}");
    }

    if lower.contains("connection reset")
        || lower.contains("broken pipe")
        || lower.contains("unexpected eof")
        || lower.contains("connection closed")
        || lower.contains("channel closed")
    {
        return format!("ConnectionReset tại {url}: {err}");
    }

    format!("NetworkError tại {url}: {err}")
}

pub fn parse_api_json_response<Res: DeserializeOwned>(
    status: reqwest::StatusCode,
    raw_body: &str,
    url: &str,
) -> Result<ApiResponse<Res>, SoulLinkError> {
    let trimmed = raw_body.trim();

    if !status.is_success() {
        let lower_body = trimmed.to_lowercase();
        let is_tunnel_gateway_error = matches!(
            status.as_u16(),
            502 | 503 | 504 | 530 | 520..=526
        ) || lower_body.contains("cloudflare")
            || lower_body.contains("error 1033")
            || lower_body.contains("argo tunnel")
            || lower_body.contains("<html");

        if trimmed.is_empty() {
            return Err(SoulLinkError::Api {
                code: format!("HTTP_{}", status.as_u16()),
                detail: format!("HTTP {status} tại {url}: máy chủ trả về phản hồi rỗng"),
            });
        }

        if is_tunnel_gateway_error
            || (url.to_lowercase().contains("trycloudflare.com") && status.as_u16() >= 500)
        {
            let snippet: String = trimmed.chars().take(240).collect();
            return Err(SoulLinkError::Network {
                reason: format!(
                    "HTTP {status} tại {url}: Cloudflare Tunnel / Gateway error ({snippet})"
                ),
            });
        }

        if trimmed.starts_with('{')
            && let Ok(mut parsed) = serde_json::from_str::<ApiResponse<Res>>(trimmed)
            && (!parsed.success || parsed.error_code.is_some() || parsed.message.is_some())
        {
            if let Ok(val) = serde_json::from_str::<serde_json::Value>(trimmed)
                && let Some(unlock_at) = val
                    .get("unlock_at")
                    .and_then(|v| v.as_str())
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
            {
                let base_msg = parsed.message.unwrap_or_default();
                parsed.message = Some(if base_msg.is_empty() {
                    format!("[unlock_at={unlock_at}]")
                } else {
                    format!("{base_msg} [unlock_at={unlock_at}]")
                });
            }
            return Ok(parsed);
        }

        let snippet: String = trimmed.chars().take(300).collect();
        return Err(SoulLinkError::Api {
            code: format!("HTTP_{}", status.as_u16()),
            detail: format!("HTTP {status} tại {url}: {snippet}"),
        });
    }

    if trimmed.is_empty() {
        return Err(SoulLinkError::Api {
            code: "EMPTY_RESPONSE".to_string(),
            detail: format!("HTTP {status} tại {url}: máy chủ trả về phản hồi rỗng"),
        });
    }

    serde_json::from_str::<ApiResponse<Res>>(trimmed).map_err(|err| {
        let snippet: String = trimmed.chars().take(200).collect();
        SoulLinkError::Api {
            code: "JSON_DECODE_ERROR".to_string(),
            detail: format!("JsonParseException (HTTP {status}) tại {url}: {err} | body={snippet}"),
        }
    })
}

pub fn extract_api_data<Res>(
    outcome: SignedApiOutcome<Res>,
    fallback_code: &str,
    fallback_message: &str,
) -> Result<Res, SoulLinkError> {
    let SignedApiOutcome {
        status,
        url,
        response,
    } = outcome;
    if let Some(data) = response.data {
        return Ok(data);
    }
    let code = response.error_code.unwrap_or_else(|| {
        if !status.is_success() {
            format!("HTTP_{}", status.as_u16())
        } else {
            fallback_code.to_string()
        }
    });
    let msg = response
        .message
        .filter(|m| !m.trim().is_empty())
        .unwrap_or_else(|| fallback_message.to_string());
    let detail = if !status.is_success() {
        format!("HTTP {status} tại {url}: [{code}] {msg}")
    } else {
        format!("API {code} tại {url}: {msg}")
    };
    Err(SoulLinkError::Api { code, detail })
}
