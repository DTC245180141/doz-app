-- 0007_create_post_reactions.up.sql
-- One reaction per (post_id, user_id) enforced via composite primary key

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
