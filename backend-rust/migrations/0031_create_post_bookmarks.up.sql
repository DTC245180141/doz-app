-- 0031_create_post_bookmarks.up.sql
-- Private per-user post/video bookmarks. Bookmarking NEVER creates notifications.

CREATE TABLE IF NOT EXISTS post_bookmarks (
    user_id    UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    post_id    UUID NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, post_id)
);

CREATE INDEX IF NOT EXISTS idx_post_bookmarks_user_created
    ON post_bookmarks (user_id, created_at DESC, post_id DESC);
