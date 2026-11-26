-- 0006_create_posts.up.sql
-- Social Feed posts table with cursor-based pagination index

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
