-- Migration: Live Streaming Rooms (WebRTC + WebSocket Live Chat & Hearts)

CREATE TABLE IF NOT EXISTS live_rooms (
    id UUID PRIMARY KEY,
    host_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    title VARCHAR(160) NOT NULL,
    viewer_count INTEGER NOT NULL DEFAULT 0,
    like_count BIGINT NOT NULL DEFAULT 0,
    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ended_at TIMESTAMPTZ NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX IF NOT EXISTS idx_live_rooms_active_started
    ON live_rooms (is_active, started_at DESC)
    WHERE is_active = TRUE;

CREATE INDEX IF NOT EXISTS idx_live_rooms_host_active
    ON live_rooms (host_user_id, is_active);
