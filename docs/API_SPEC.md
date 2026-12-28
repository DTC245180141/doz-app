# API SPECIFICATION (REST & WebSocket Protocol)

> **Scope:** Standardized Zero-Trust communication contract between `client-tauri` (Rust core + React UI) and `backend-rust` (Axum + Tokio). All shared DTOs live in `shared-types/` so client and backend never drift.

---

## 1. Zero-Trust Request Signing (MANDATORY)

Every HTTP API request under `/api/v1/*` and every WebSocket upgrade handshake (`/api/v1/ws`) MUST include the following 4 security headers (computed inside the Tauri Rust core using secrets provided by `VaultProvider`):

| Header | Format | Rules & Validation |
| :--- | :--- | :--- |
| `X-Device-Id` | UUID v4 string (e.g. `550e8400-e29b-41d4-a716-446655440000`) | Hardware/app-bound unique device identifier. |
| `X-Timestamp` | Unix epoch seconds (ASCII integer, e.g. `1794990000`) | Server rejects any request with `|server_now - X-Timestamp| > 30` seconds (`ERR_TIMESTAMP_EXPIRED`). |
| `X-Nonce` | 32-char lowercase hex string (16 random bytes) | Anti-replay token. Server validates atomically via Redis `SET nonce:<device_id>:<nonce> 1 NX EX 60`. Duplicate nonces return `401 Unauthorized` (`ERR_NONCE_REPLAYED`). |
| `X-Signature` | 64-char lowercase hex string (HMAC-SHA256) | Computed over the canonical payload defined below. Verified in constant time (`subtle` / `hmac::Mac::verify_slice`). |

### Canonical Signature Formula

```text
body_sha256 = LOWERCASE_HEX(SHA256(raw_request_body_bytes))
              // For empty bodies (e.g. GET / WS upgrade):
              // e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855

canonical   = UPPERCASE(method) + "\n" + path + "\n" + timestamp + "\n" + nonce + "\n" + body_sha256
X-Signature = LOWERCASE_HEX(HMAC-SHA256(hmac_secret, canonical))
```

- `method`: HTTP method in uppercase (`GET`, `POST`, `PUT`, `PATCH`, `DELETE`).
- `path`: Request path including query string if present (e.g. `/api/v1/posts?limit=20`).
- `timestamp`: Exact string sent in `X-Timestamp`.
- `nonce`: Exact string sent in `X-Nonce`.
- `body_sha256`: Lowercase hex SHA-256 digest of the exact raw HTTP body bytes.

### Transport Hardening & Zstd Compression

- Production traffic MUST run over TLS 1.3 (Cloudflare Tunnel) with **SSL Certificate Pinning** (SPKI SHA-256 pin retrieved from `VaultProvider::ssl_pin_sha256()`).
- Sensitive client strings (endpoints, header names, vault defaults) are obfuscated at compile time with `obfstr!`.
- **Zstd Level 3 Compression:** Client sends `Accept-Encoding: zstd`; backend compresses JSON responses >= 512 bytes (such as Feed & Chat History) with Zstd level 3 and sets `Content-Encoding: zstd`. Outgoing JSON payloads >= 1024 bytes may also be sent with `Content-Encoding: zstd` (HMAC is verified over the exact wire bytes before decompression).

---

## 2. Unified JSON Response Envelope (`ApiResponse<T>`)

Every HTTP endpoint returns the same JSON envelope defined in `shared_types::ApiResponse<T>`:

```json
{
  "success": true,
  "data": {},
  "error_code": null,
  "message": null
}
```

Fields with `None` are omitted during serialization (`skip_serializing_if = "Option::is_none"`):

### Success Example (`200 OK`)

```json
{
  "success": true,
  "data": {
    "status": "ok"
  }
}
```

### Error Example (`401 Unauthorized` / `503 Service Unavailable`)

```json
{
  "success": false,
  "error_code": "ERR_INVALID_SIGNATURE",
  "message": "Request HMAC signature verification failed"
}
```

### Standard Error Codes

| `error_code` | HTTP Status | Description |
| :--- | :--- | :--- |
| `ERR_BAD_REQUEST` | `400` | Malformed request payload or headers |
| `ERR_UNAUTHORIZED` | `401` | Missing or invalid JWT / auth credentials |
| `ERR_TOKEN_EXPIRED` | `401` | Access JWT expired (client automatically refreshes via `POST /api/v1/auth/refresh`) |
| `ERR_GATE_EXPIRED` | `401` | Gate token missing, invalid, or expired |
| `ERR_TIMESTAMP_EXPIRED` | `401` | `X-Timestamp` drifted more than 30 seconds |
| `ERR_NONCE_REPLAYED` | `401` | `X-Nonce` already seen within 60s Redis window |
| `ERR_INVALID_SIGNATURE` | `401` | `X-Signature` mismatch |
| `ERR_FORBIDDEN` | `403` | Device gate denied or insufficient permissions |
| `ERR_DEVICE_MISMATCH` | `403` | Device ID mismatch between token, payload, and `X-Device-Id` |
| `ERR_NOT_FOUND` | `404` | Requested resource does not exist |
| `ERR_CONFLICT` | `409` | Resource state conflict (e.g., duplicate username or active couple) |
| `ERR_SERVICE_UNAVAILABLE` | `503` | Upstream dependency (PostgreSQL or Redis) unavailable |
| `ERR_INTERNAL` | `500` | Unexpected internal server error |

---

## 3. Shared Data Contracts (`shared-types`)

### 3.1 `EncryptedPacket` (E2EE Payload)

Used for chat messages and encrypted couple memories. The server treats `ciphertext` as opaque data.

```json
{
  "ciphertext": "<base64-encoded-aead-ciphertext>",
  "nonce": "<hex-or-base64-nonce>",
  "sender_public_key": "<optional-base64-x25519-public-key>",
  "algorithm": "AES_256_GCM"
}
```

- `algorithm`: `"AES_256_GCM"` | `"CHACHA20_POLY1305"`.

### 3.2 Standardized Enums (`SCREAMING_SNAKE_CASE`)

- **`MessageType`**: `"TEXT"` | `"IMAGE"` | `"SYSTEM"`
- **`CoupleStatus`**: `"PENDING"` | `"ACTIVE"` | `"BROKEN"`
- **`CoupleStateKind`**: `"NONE"` | `"PENDING"` | `"ACTIVE"`
- **`PostVisibility`**: `"PUBLIC"` | `"COUPLE"`
- **`ReactionType`**: `"LIKE"` | `"LOVE"` | `"HAHA"` | `"SAD"` | `"ANGRY"`
- **`PresenceStatus`**: `"ONLINE"` | `"OFFLINE"`
- **`PostUpdateAction`**: `"CREATED"` | `"UPDATED"` | `"DELETED"` | `"REACTION_CHANGED"` | `"COMMENT_ADDED"`

---

## 4. WebSocket Protocol (`WsClientMessage` & `WsEvent`)

Endpoint: `wss://<host>/api/v1/ws` (authenticated with JWT `Authorization: Bearer <access_token>` + Zero-Trust handshake headers).

All WebSocket frames carry compact JSON objects tagged by `"event"` and `"payload"` matching `shared_types::WsEvent`:

### 4.1 `NEW_MESSAGE`

Blind-relayed E2EE message packet.

```json
{
  "event": "NEW_MESSAGE",
  "payload": {
    "id": "01933f90-8b2a-7c10-9a11-2c4f8a1e0001",
    "sender_id": "550e8400-e29b-41d4-a716-446655440001",
    "receiver_id": "550e8400-e29b-41d4-a716-446655440002",
    "msg_type": "TEXT",
    "packet": {
      "ciphertext": "base64_ciphertext_here",
      "nonce": "a1b2c3d4e5f60718293a4b5c",
      "sender_public_key": "base64_x25519_pubkey",
      "algorithm": "CHACHA20_POLY1305"
    },
    "created_at": "2026-11-18T13:30:00Z"
  }
}
```

### 4.2 `TYPING`

Real-time ephemeral typing indicator routed via Redis Pub/Sub (never persisted to PostgreSQL).

```json
{
  "event": "TYPING",
  "payload": {
    "sender_id": "550e8400-e29b-41d4-a716-446655440001",
    "receiver_id": "550e8400-e29b-41d4-a716-446655440002",
    "is_typing": true
  }
}
```

### 4.3 `PRESENCE_UPDATE`

User online/offline heartbeat state propagated via Redis.

```json
{
  "event": "PRESENCE_UPDATE",
  "payload": {
    "user_id": "550e8400-e29b-41d4-a716-446655440001",
    "status": "ONLINE",
    "last_seen_at": "2026-11-18T13:30:00Z"
  }
}
```

### 4.4 `COUPLE_PAIRED`

Broadcast to both partners immediately when an `invite_code` is accepted and couple status transitions to `ACTIVE`.

```json
{
  "event": "COUPLE_PAIRED",
  "payload": {
    "couple_id": "550e8400-e29b-41d4-a716-446655440099",
    "user_1_id": "550e8400-e29b-41d4-a716-446655440001",
    "user_2_id": "550e8400-e29b-41d4-a716-446655440002",
    "anniversary_date": "2025-02-14T00:00:00Z",
    "status": "ACTIVE"
  }
}
```

### 4.5 `POST_UPDATED`

Real-time notification for feed updates, reactions, and comments.

```json
{
  "event": "POST_UPDATED",
  "payload": {
    "post_id": "01933f90-8b2a-7c10-9a11-2c4f8a1e0099",
    "author_id": "550e8400-e29b-41d4-a716-446655440001",
    "action": "COMMENT_ADDED",
    "updated_at": "2026-11-18T13:31:00Z"
  }
}
```

### 4.6 `MESSAGES_READ`

Real-time read receipt emitted when `POST /api/v1/messages/{peer_id}/read` marks unread messages as read (`is_read = true`).

```json
{
  "event": "MESSAGES_READ",
  "payload": {
    "reader_id": "550e8400-e29b-41d4-a716-446655440002",
    "peer_id": "550e8400-e29b-41d4-a716-446655440001",
    "read_at": "2026-11-18T13:32:00Z"
  }
}
```

---

## 4B. Session Lifecycle, Read Receipts & Protected Media Endpoints

- **`POST /api/v1/auth/refresh`** (Zero-Trust Signed): Rotates a valid Redis-backed `refresh_token` and returns a fresh `AuthResponse` (`access_token` + `refresh_token`).
- **`POST /api/v1/auth/logout`** (Zero-Trust + JWT): Revokes the provided `refresh_token` from Redis.
- **`POST /api/v1/messages/{peer_id}/read`** (Zero-Trust + JWT): Marks all unread messages from `peer_id` as `is_read = true` and publishes `MESSAGES_READ`.
- **`GET /media/couple/{couple_id}/{filename}`** (Zero-Trust + JWT): Private couple memory media; strictly verifies authenticated user belongs to `couple_id`.
- **`GET /uploads/posts/{filename}`** (Zero-Trust + JWT): Protected post media served from `UPLOAD_DIR`.

---

## 5. Infrastructure Health Endpoint (Foundation)

### `GET /health`

Unauthenticated liveness & dependency readiness probe returning live connectivity status for PostgreSQL and Redis.

- **200 OK** when both PostgreSQL (`SELECT 1`) and Redis (`PING`) succeed.
- **503 Service Unavailable** when either dependency is unreachable.

```json
{
  "success": true,
  "data": {
    "status": "healthy",
    "service": "backend-rust",
    "version": "0.1.0",
    "postgres": {
      "connected": true,
      "latency_ms": 2
    },
    "redis": {
      "connected": true,
      "latency_ms": 1
    },
    "timestamp": "2026-11-18T13:30:00Z"
  }
}
```

---

## 6. Gate Hardware Telemetry & Admin Monitoring Endpoints

### `POST /api/v1/gate/verify-key` (Zero-Trust Signed)

Requires `hardware_info` (`device_model`, `manufacturer`, `android_sdk`, `total_ram_mb`, `available_ram_mb`, `cpu_cores`, `cpu_arch`, `app_version`). Requests missing valid hardware telemetry are rejected with `400 Bad Request` (`Missing Hardware Telemetry`). Persists telemetry to `device_telemetries` and returns `gate_token`, `expires_at`, `tier` (`LOW_END` | `MID_RANGE` | `HIGH_END`), `max_image_cache_mb` (`50` or `150`), and `enable_animations`.

### `POST /api/v1/gate/telemetry-ping` (Zero-Trust Signed)

Updates live device RAM/status telemetry and records optional tester diagnostic/lag reports into `device_telemetries.last_diagnostic_note`.

### `GET /api/v1/admin/devices` (`X-Admin-Secret` Header)

Returns all registered test devices, activated key status, tier distribution counts, and hardware telemetry sorted by `last_ping_at DESC`.

---

## 7. Stories & Kho lưu trữ Story (24h Auto-Archive)

Tất cả endpoint bên dưới yêu cầu chữ ký Zero-Trust + JWT Bearer token (`jwt_protected_router`).

- **`GET /api/stories`** / **`GET /api/v1/stories`**: Trả về danh sách Story công khai còn hiệu lực trong 24 giờ (`expires_at > NOW()`), gom nhóm theo tác giả (`ActiveStoriesResponse`).
- **`POST /api/stories`** / **`POST /api/v1/stories`**: Đăng Story mới (`PHOTO` | `VIDEO`, nhạc nền `music_track_id`, chú thích), đặt `expires_at = NOW() + 24h` và tự động bật `is_archived = true`.
- **`GET /api/stories/archive`** / **`GET /api/v1/stories/archive`**: Trả về toàn bộ Story từng đăng của người dùng hiện tại (bao gồm cả Story đang hiển thị lẫn đã hết hạn 24h), sắp xếp `created_at DESC` (`StoryArchiveResponse`).
- **`POST /api/stories/{id}/view`** / **`POST /api/v1/stories/{id}/view`**: Đánh dấu người dùng đã xem Story.
- **`POST /api/stories/{id}/repost`** / **`POST /api/v1/stories/{id}/repost`**: Đăng lại Story từ Kho lưu trữ thành một Story 24h mới mà vẫn giữ nguyên bản gốc trong kho.
- **`DELETE /api/stories/{id}`** / **`DELETE /api/v1/stories/{id}`**: Chủ sở hữu xóa vĩnh viễn một Story khỏi kho lưu trữ và xóa tệp media trên đĩa nếu không còn bản ghi nào khác tham chiếu.

---

## 8. Push Tokens, Bug Reports, WebRTC ICE Restart & Observability (Cập nhật mới nhất)

### 8.1 `POST /api/v1/users/me/push-tokens` (Zero-Trust + JWT)

Lưu hoặc cập nhật APNs, PushKit VoIP hoặc FCM token theo cặp `(user_id, device_id)` (bảo toàn các token đã lưu trước đó nếu chỉ gửi một phần). Rate-limit: 30 req / 5 phút.

- **Request Body:**
```json
{
  "platform": "ios",
  "apns_token": "<hex-apns-token>",
  "voip_token": "<hex-pushkit-voip-token>",
  "fcm_token": "<optional-fcm-token>"
}
```
- **Response (`200 OK`):** `{ "success": true, "data": { "saved": true, "platform": "ios", "has_apns_token": true, "has_voip_token": true, "has_fcm_token": false } }`

### 8.2 `POST /api/v1/feedback/bug-report` (Zero-Trust + JWT)

Tiếp nhận báo cáo sự cố / góp ý từ người dùng Android & iOS (kèm thông tin thiết bị, phiên bản và tối đa 5 ảnh chụp màn hình). Rate-limit: 10 req / giờ.

- **Request Body:**
```json
{
  "title": "Tiêu đề sự cố",
  "description": "Mô tả chi tiết các bước tái hiện",
  "platform": "ios",
  "app_version": "1.2.0",
  "os_version": "iOS 18.2",
  "device_model": "iPhone 15 Pro",
  "screenshot_urls": []
}
```
- **Response (`201 Created`):** `{ "success": true, "data": { "id": "<uuid-v7>", "status": "open", "created_at": "..." } }`

### 8.3 WebRTC ICE Restart Signaling (`WsClientMessage::CallIceRestart` / `WsEvent::CallIceRestart`)

- **Client → Server (`CALL_ICE_RESTART`):** `{ "action": "CALL_ICE_RESTART", "payload": { "target_user_id": "<uuid>", "call_id": "<id>", "sdp_offer": "<ice-restart-sdp>" } }`
- **Server → Peer (`CALL_ICE_RESTART`):** Xác thực `call_session:{call_id}` trên Redis và kiểm tra `user_blocks`, sau đó relay `{ "event": "CALL_ICE_RESTART", "payload": { "call_id": "<id>", "sender_id": "<uuid>", "sdp_offer": "<ice-restart-sdp>" } }` giúp cuộc gọi tự phục hồi khi đổi mạng Wi-Fi ↔ 4G/5G.

### 8.4 Search, Cursor Pagination & Rate Limits

- **`GET /api/v1/posts/search`**: Truy vấn trực tiếp PostgreSQL bằng `pg_trgm` + `to_tsvector('simple', ...)` + GIN index (không kéo 500 bài lên RAM). Rate-limit: 30 req / phút.
- **`GET /api/v1/market/items`** & **`GET /api/feed/recommended`**: Hỗ trợ keyset cursor pagination (`before_ts`, `before_id`) thay cho `OFFSET` trong SQL (giữ nguyên tương thích contract trả về hiện tại).
- **`GET /metrics`**: Endpoint Prometheus exposition format (`meyin_http_requests_total`, `meyin_http_requests_errors_total`, `meyin_http_error_rate`, `meyin_http_request_duration_ms_*`, `meyin_ws_active_connections`, `meyin_ws_connections_total`). Mọi HTTP response đều gắn header `x-request-id`.

