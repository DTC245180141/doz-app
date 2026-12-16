-- 0118_recommendation_feed_tags_and_seen.sql
-- Recommendation Feed Level 1: Tag & Engagement Scoring

ALTER TABLE posts
    ADD COLUMN IF NOT EXISTS tags TEXT[] NOT NULL DEFAULT '{}',
    ADD COLUMN IF NOT EXISTS engagement_score DOUBLE PRECISION NOT NULL DEFAULT 1.0;

CREATE INDEX IF NOT EXISTS idx_posts_tags
    ON posts USING GIN (tags);

CREATE TABLE IF NOT EXISTS user_seen_posts (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    post_id UUID NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
    seen_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, post_id)
);

CREATE INDEX IF NOT EXISTS idx_user_seen_posts_user_seen_at
    ON user_seen_posts (user_id, seen_at DESC);
