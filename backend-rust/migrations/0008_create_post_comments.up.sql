-- 0008_create_post_comments.up.sql
-- Chronological comments thread per post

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
