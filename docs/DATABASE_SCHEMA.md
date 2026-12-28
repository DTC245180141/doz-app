# DATABASE SCHEMA SPECIFICATION (PostgreSQL 16)

> **Constitution Alignment:** Strictly aligned with `.agent/AGENTS.md` (Zero-Server-Knowledge E2EE, Android 13 / Snapdragon 855 performance budget, PostgreSQL 16 + `sqlx`) and synchronized 1:1 with `backend-rust/migrations/0001..0010` (auto-applied on startup via `sqlx::migrate!`).

---

## 0. UUID & Indexing Conventions

- **PostgreSQL Version:** PostgreSQL 16 (`postgres:16-alpine`).
- **Primary Keys (`UUID`):**
  - **Time-ordered entities** (`users`, `couples`, `messages`, `posts`, `post_comments`, `couple_memories`): Application layer generates **UUIDv7** (`uuid::Uuid::now_v7()`) to keep B-Tree index inserts sequential and minimize page splits. `DEFAULT gen_random_uuid()` (built-in UUIDv4 in PG 16) acts only as a safe database-level fallback.
  - **Gate entities** (`access_keys`): **UUIDv4** (`gen_random_uuid()`).
- **Zero-Server-Knowledge E2EE:** `messages.ciphertext` and `couple_memories.encrypted_note` store **ONLY Base64-encoded ChaCha20-Poly1305 AEAD ciphertext (`TEXT`)** with a per-record `nonce` (`VARCHAR(64)`). The backend NEVER receives, logs, or persists plaintext messages or memory notes.
- **Timestamps & Dates:** Timestamps always use `TIMESTAMPTZ` (UTC); calendar dates (`couple_memories.memory_date`) use `DATE` (`chrono::NaiveDate`).

---

## 1. Developer Gate (`access_keys`) — `0001_create_access_keys` + `0010_access_keys_multi_device`

Device-bound Access Key gate validated before registration/authentication. Supports up to `max_devices` devices tracked in `bound_device_ids` (JSONB array) with `bound_device_id` preserved for legacy single-device compatibility.

```sql
CREATE TABLE access_keys (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    key_hash         VARCHAR(64) UNIQUE NOT NULL,
    owner_note       TEXT NOT NULL DEFAULT '',
    bound_device_id  VARCHAR(128) NULL,
    bound_device_ids JSONB NOT NULL DEFAULT '[]'::jsonb
                     CHECK (jsonb_typeof(bound_device_ids) = 'array'),
    max_devices      INT NOT NULL DEFAULT 1 CHECK (max_devices >= 1),
    is_active        BOOLEAN NOT NULL DEFAULT TRUE,
    expires_at       TIMESTAMPTZ NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_access_keys_active
    ON access_keys (is_active)
    WHERE is_active = TRUE;

CREATE INDEX idx_access_keys_bound_device
    ON access_keys (bound_device_id)
    WHERE bound_device_id IS NOT NULL;

CREATE INDEX idx_access_keys_bound_device_ids
    ON access_keys USING GIN (bound_device_ids);
```

---

## 2. Users & E2EE Identity (`users`) — `0002_create_users`

Stores user credentials (Argon2id hash) and static X25519 public key (Base64-encoded 32 bytes) for client-side E2EE key agreement.

```sql
CREATE TABLE users (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    access_key_id     UUID NOT NULL REFERENCES access_keys(id) ON DELETE RESTRICT,
    username          VARCHAR(32) UNIQUE NOT NULL,
    display_name      VARCHAR(64) NOT NULL,
    password_hash     TEXT NOT NULL,
    public_key_x25519 TEXT NOT NULL,
    avatar_url        TEXT NULL,
    last_seen_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_users_access_key_id
    ON users (access_key_id);

CREATE INDEX idx_users_last_seen_at
    ON users (last_seen_at DESC);
```

---

## 3. Real-Time E2EE Chat (`messages`) — `0003_create_messages`

Blind-relay message store. `ciphertext` is Base64-encoded ChaCha20-Poly1305 ciphertext derived on-device via X25519 + HKDF-SHA256.

```sql
CREATE TABLE messages (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    sender_id   UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    receiver_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    msg_type    VARCHAR(16) NOT NULL DEFAULT 'TEXT'
                CHECK (msg_type IN ('TEXT', 'IMAGE', 'SYSTEM')),
    ciphertext  TEXT NOT NULL,
    nonce       VARCHAR(64) NOT NULL,
    is_read     BOOLEAN NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_messages_distinct_peers CHECK (sender_id <> receiver_id)
);

CREATE INDEX idx_messages_conversation
    ON messages (sender_id, receiver_id, created_at DESC);

CREATE INDEX idx_messages_conversation_reverse
    ON messages (receiver_id, sender_id, created_at DESC);

CREATE INDEX idx_messages_unread_receiver
    ON messages (receiver_id, created_at DESC)
    WHERE is_read = FALSE;
```

---

## 4. Couple Mode — InLove Style (`couples`, `couple_memories`)

### 4.1 `couples` — `0004_create_couples`

Pairing via 6-character unique `invite_code`, relationship anniversary tracking, and lifecycle status.

```sql
CREATE TABLE couples (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    invite_code      VARCHAR(6) UNIQUE NOT NULL,
    user_1_id        UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    user_2_id        UUID NULL REFERENCES users(id) ON DELETE SET NULL,
    couple_title     VARCHAR(64) NOT NULL DEFAULT 'Bên nhau',
    anniversary_date TIMESTAMPTZ NOT NULL,
    status           VARCHAR(16) NOT NULL DEFAULT 'PENDING'
                     CHECK (status IN ('PENDING', 'ACTIVE', 'BROKEN')),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_couples_distinct_users CHECK (user_2_id IS NULL OR user_1_id <> user_2_id)
);

-- Enforce at most 1 PENDING or ACTIVE couple per user while allowing re-pairing after BROKEN
CREATE UNIQUE INDEX uq_couples_live_user_1
    ON couples (user_1_id)
    WHERE status IN ('PENDING', 'ACTIVE');

CREATE UNIQUE INDEX uq_couples_live_user_2
    ON couples (user_2_id)
    WHERE status IN ('PENDING', 'ACTIVE') AND user_2_id IS NOT NULL;

CREATE INDEX idx_couples_status_invite
    ON couples (invite_code)
    WHERE status = 'PENDING';
```

### 4.2 `couple_memories` — `0005_create_couple_memories`

Encrypted timeline memories shared exclusively between paired partners.

```sql
CREATE TABLE couple_memories (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    couple_id      UUID NOT NULL REFERENCES couples(id) ON DELETE CASCADE,
    author_id      UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title          VARCHAR(120) NOT NULL,
    encrypted_note TEXT NOT NULL,
    nonce          VARCHAR(64) NOT NULL,
    image_url      TEXT NULL,
    memory_date    DATE NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_couple_memories_date
    ON couple_memories (couple_id, memory_date DESC, created_at DESC);

CREATE INDEX idx_couple_memories_author
    ON couple_memories (author_id);
```

---

## 5. Social Feed (`posts`, `post_reactions`, `post_comments`)

### 5.1 `posts` — `0006_create_posts`

```sql
CREATE TABLE posts (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    author_id  UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    content    TEXT NOT NULL,
    image_urls JSONB NOT NULL DEFAULT '[]'::jsonb
               CHECK (jsonb_typeof(image_urls) = 'array'),
    visibility VARCHAR(16) NOT NULL DEFAULT 'PUBLIC'
               CHECK (visibility IN ('PUBLIC', 'COUPLE')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_posts_feed_cursor
    ON posts (created_at DESC, id DESC);

CREATE INDEX idx_posts_author_created
    ON posts (author_id, created_at DESC);
```

### 5.2 `post_reactions` — `0007_create_post_reactions`

One reaction per `(post_id, user_id)` pair enforced by composite primary key.

```sql
CREATE TABLE post_reactions (
    post_id       UUID NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
    user_id       UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reaction_type VARCHAR(16) NOT NULL
                  CHECK (reaction_type IN ('LIKE', 'LOVE', 'HAHA', 'SAD', 'ANGRY')),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (post_id, user_id)
);

CREATE INDEX idx_post_reactions_user_id
    ON post_reactions (user_id);
```

### 5.3 `post_comments` — `0008_create_post_comments`

Chronological comment thread per post.

```sql
CREATE TABLE post_comments (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    post_id    UUID NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
    author_id  UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    content    TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_post_comments_post
    ON post_comments (post_id, created_at ASC);

CREATE INDEX idx_post_comments_author
    ON post_comments (author_id);
```

---

## 6. Device Hardware Telemetry (`device_telemetries`) — `0009_device_telemetry_and_demo_keys`

Stores scanned hardware capabilities per device (RAM, CPU cores/arch, Android API level, model/manufacturer) and classifies each device into `LOW_END` (< 4096MB RAM), `MID_RANGE` (< 6144MB RAM), or `HIGH_END` (>= 6144MB RAM). Migration `0009` also seeds 15 single-device Demo Access Keys (`DEMO-SOULLINK-01` .. `DEMO-SOULLINK-15`, `max_devices = 1`).

```sql
CREATE TABLE device_telemetries (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id            VARCHAR(128) UNIQUE NOT NULL,
    access_key_id        UUID NULL REFERENCES access_keys(id) ON DELETE SET NULL,
    device_model         VARCHAR(128) NOT NULL,
    manufacturer         VARCHAR(128) NOT NULL,
    android_sdk          INT NOT NULL DEFAULT 0,
    total_ram_mb         BIGINT NOT NULL CHECK (total_ram_mb >= 0),
    available_ram_mb     BIGINT NOT NULL CHECK (available_ram_mb >= 0),
    cpu_cores            INT NOT NULL CHECK (cpu_cores >= 1),
    cpu_arch             VARCHAR(32) NOT NULL,
    performance_tier     VARCHAR(16) NOT NULL
                         CHECK (performance_tier IN ('LOW_END', 'MID_RANGE', 'HIGH_END')),
    app_version          VARCHAR(32) NOT NULL DEFAULT '0.1.0',
    last_diagnostic_note TEXT NULL,
    last_ping_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at           TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
```

---

## 7. Entity Relationship Overview

```
access_keys (1) ──< (N) users
access_keys (1) ──< (N) device_telemetries (linked via access_key_id & device_id)
users (1) ──< (N) couples (as user_1_id / user_2_id)
couples (1) ──< (N) couple_memories
users (1) ──< (N) couple_memories (as author_id)
users (1) ──< (N) messages (as sender_id / receiver_id)
users (1) ──< (N) posts (as author_id)
posts (1) ──< (N) post_reactions >── (1) users
posts (1) ──< (N) post_comments >── (1) users
users (1) ──< (N) stories
stories (1) ──< (N) story_views >── (1) users
```

---

## 8. Stories & Story Archive (`stories`, `story_views`) — `0027_create_stories`

Cơ chế **24h Auto-Archive**: Story không bao giờ bị xóa tự động khỏi PostgreSQL hay ổ cứng sau 24 giờ.
- `expires_at`: mốc hết hạn hiển thị công khai trên bảng tin (`NOW() + INTERVAL '24 hours'`).
- `is_archived`: mặc định `TRUE` để tự động giữ lại trong Kho lưu trữ cá nhân (`GET /api/stories/archive`) cho tới khi chủ sở hữu chủ động xóa (`DELETE /api/stories/:id`).

```sql
CREATE TABLE stories (
    id                 UUID PRIMARY KEY,
    author_id          UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    media_type         VARCHAR(16) NOT NULL CHECK (media_type IN ('PHOTO', 'VIDEO')),
    media_url          TEXT NOT NULL,
    thumbnail_url      TEXT NULL,
    caption            TEXT NOT NULL DEFAULT '',
    caption_color_argb BIGINT NOT NULL DEFAULT -1,
    music_track_id     VARCHAR(64) NULL,
    is_archived        BOOLEAN NOT NULL DEFAULT TRUE,
    expires_at         TIMESTAMPTZ NOT NULL DEFAULT (NOW() + INTERVAL '24 hours'),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE story_views (
    story_id  UUID NOT NULL REFERENCES stories(id) ON DELETE CASCADE,
    viewer_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    viewed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (story_id, viewer_id)
);
```

---

## 9. Push Tokens, Bug Reports & Performance Indexes (`0125` – `0126`)

### 9.1 `user_push_tokens` & `bug_reports` — `0125_push_tokens_and_bug_reports.sql`

```sql
CREATE TABLE IF NOT EXISTS user_push_tokens (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_id TEXT NOT NULL,
    platform TEXT NOT NULL DEFAULT 'ios',
    apns_token TEXT,
    voip_token TEXT,
    fcm_token TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_user_push_tokens_user_device UNIQUE (user_id, device_id)
);

CREATE INDEX IF NOT EXISTS idx_user_push_tokens_user_id ON user_push_tokens (user_id);
CREATE INDEX IF NOT EXISTS idx_user_push_tokens_apns ON user_push_tokens (apns_token) WHERE apns_token IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_user_push_tokens_voip ON user_push_tokens (voip_token) WHERE voip_token IS NOT NULL;

CREATE TABLE IF NOT EXISTS bug_reports (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device_id TEXT NOT NULL DEFAULT '',
    platform TEXT NOT NULL DEFAULT 'unknown',
    app_version TEXT,
    os_version TEXT,
    device_model TEXT,
    title TEXT NOT NULL DEFAULT '',
    description TEXT NOT NULL,
    screenshot_urls TEXT[] NOT NULL DEFAULT '{}',
    status TEXT NOT NULL DEFAULT 'open',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_bug_reports_user_created ON bug_reports (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_bug_reports_status_created ON bug_reports (status, created_at DESC);
```

### 9.2 Performance & Search Indexes — `0126_performance_indexes_and_search.sql`

- **Cloud Backup Quota Partial Indexes (`messages`):**
  - `idx_messages_sender_encrypted_backup (sender_id) WHERE is_encrypted_backup = TRUE`
  - `idx_messages_receiver_encrypted_backup (receiver_id) WHERE is_encrypted_backup = TRUE`
- **Moments Array GIN Index:** `idx_moments_recipient_ids_gin ON moments USING GIN (recipient_ids)`
- **Reverse User Blocks Composite Index:** `idx_user_blocks_blocked_blocker ON user_blocks (blocked_id, blocker_id)`
- **PostgreSQL Full-Text & Trigram Search (`pg_trgm` + `tsvector`):**
  - `idx_posts_content_trgm` (`GIN (LOWER(content) gin_trgm_ops)`)
  - `idx_posts_content_fts` (`GIN (to_tsvector('simple', COALESCE(content, '')))`)
  - `idx_users_username_trgm` & `idx_users_display_name_trgm`
- **Lifecycle Cleanup:** `lifecycle_cron.rs` định kỳ dọn các bản ghi `auth_challenges` đã hết hạn (`expires_at < NOW()`).
