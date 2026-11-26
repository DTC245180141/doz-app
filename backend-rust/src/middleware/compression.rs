use axum::{
    body::{to_bytes, Body},
    extract::Request,
    http::{header, HeaderValue, StatusCode},
    middleware::Next,
    response::Response,
};

const ZSTD_LEVEL: i32 = 3;
const MIN_COMPRESS_BYTES: usize = 512;
const MAX_COMPRESS_RESPONSE_BYTES: usize = 8 * 1024 * 1024;

fn client_accepts_zstd(request: &Request) -> bool {
    request
        .headers()
        .get(header::ACCEPT_ENCODING)
        .and_then(|v| v.to_str().ok())
        .is_some_and(|raw| {
            raw.split(',')
                .map(|part| part.split(';').next().unwrap_or("").trim())
                .any(|enc| enc.eq_ignore_ascii_case("zstd"))
        })
}

fn is_websocket_upgrade(request: &Request) -> bool {
    request
        .headers()
        .get(header::UPGRADE)
        .and_then(|v| v.to_str().ok())
        .is_some_and(|v| v.eq_ignore_ascii_case("websocket"))
}

pub async fn compress_zstd_response(request: Request, next: Next) -> Response {
    let should_try_zstd = !is_websocket_upgrade(&request) && client_accepts_zstd(&request);
    let response = next.run(request).await;

    if !should_try_zstd || response.status() == StatusCode::SWITCHING_PROTOCOLS {
        return response;
    }

    if response.headers().contains_key(header::CONTENT_ENCODING) {
        return response;
    }

    let is_json = response
        .headers()
        .get(header::CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .is_some_and(|ct| ct.to_ascii_lowercase().starts_with("application/json"));

    if !is_json {
        return response;
    }

    let (mut parts, body) = response.into_parts();
    let Ok(raw_bytes) = to_bytes(body, MAX_COMPRESS_RESPONSE_BYTES).await else {
        return Response::from_parts(parts, Body::empty());
    };

    if raw_bytes.len() < MIN_COMPRESS_BYTES {
        return Response::from_parts(parts, Body::from(raw_bytes));
    }

    let raw_for_compress = raw_bytes.clone();
    let compressed_res = tokio::task::spawn_blocking(move || {
        zstd::bulk::compress(&raw_for_compress, ZSTD_LEVEL)
    })
    .await;

    let compressed = match compressed_res {
        Ok(Ok(buf)) if buf.len() < raw_bytes.len() => buf,
        _ => return Response::from_parts(parts, Body::from(raw_bytes)),
    };

    parts.headers.remove(header::CONTENT_LENGTH);
    if let Ok(len_val) = HeaderValue::from_str(&compressed.len().to_string()) {
        parts.headers.insert(header::CONTENT_LENGTH, len_val);
    }
    parts
        .headers
        .insert(header::CONTENT_ENCODING, HeaderValue::from_static("zstd"));
    parts
        .headers
        .insert(header::VARY, HeaderValue::from_static("Accept-Encoding"));

    Response::from_parts(parts, Body::from(compressed))
}
