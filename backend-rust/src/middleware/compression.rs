use axum::{
    body::{Body, Bytes},
    extract::Request,
    http::{HeaderValue, StatusCode, header},
    middleware::Next,
    response::Response,
};
use futures_util::{StreamExt, stream};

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

    if let Some(content_len) = response
        .headers()
        .get(header::CONTENT_LENGTH)
        .and_then(|v| v.to_str().ok())
        .and_then(|s| s.trim().parse::<usize>().ok())
        && !(MIN_COMPRESS_BYTES..=MAX_COMPRESS_RESPONSE_BYTES).contains(&content_len)
    {
        return response;
    }

    let (mut parts, body) = response.into_parts();
    let mut data_stream = body.into_data_stream();
    let mut raw_buf: Vec<u8> = Vec::new();

    while let Some(next_item) = data_stream.next().await {
        match next_item {
            Ok(chunk) => {
                if raw_buf.len().saturating_add(chunk.len()) > MAX_COMPRESS_RESPONSE_BYTES {
                    let prefix_items = if raw_buf.is_empty() {
                        vec![Ok(chunk)]
                    } else {
                        vec![Ok(Bytes::from(raw_buf)), Ok(chunk)]
                    };
                    let passthrough_stream = stream::iter(prefix_items).chain(data_stream);
                    return Response::from_parts(parts, Body::from_stream(passthrough_stream));
                }
                raw_buf.extend_from_slice(&chunk);
            }
            Err(err) => {
                let prefix_items = if raw_buf.is_empty() {
                    vec![Err(err)]
                } else {
                    vec![Ok(Bytes::from(raw_buf)), Err(err)]
                };
                let passthrough_stream = stream::iter(prefix_items).chain(data_stream);
                return Response::from_parts(parts, Body::from_stream(passthrough_stream));
            }
        }
    }

    let raw_bytes = Bytes::from(raw_buf);

    if raw_bytes.len() < MIN_COMPRESS_BYTES {
        return Response::from_parts(parts, Body::from(raw_bytes));
    }

    let raw_for_compress = raw_bytes.clone();
    let compressed_res =
        tokio::task::spawn_blocking(move || zstd::bulk::compress(&raw_for_compress, ZSTD_LEVEL))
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
