-- 0016_create_friendships.up.sql
-- Friendships & Couple Pairing Relationships

CREATE TABLE IF NOT EXISTS friendships (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    requester_id  UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    addressee_id  UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status        VARCHAR(16) NOT NULL DEFAULT 'pending'
                  CHECK (status IN ('pending', 'accepted', 'blocked')),
    relation_type VARCHAR(16) NOT NULL DEFAULT 'friend'
                  CHECK (relation_type IN ('friend', 'couple')),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_friendships_distinct_users CHECK (requester_id <> addressee_id)
);

-- Ensure only one active (pending or accepted) relationship exists between two users
CREATE UNIQUE INDEX IF NOT EXISTS uq_friendships_active_pair
    ON friendships (LEAST(requester_id, addressee_id), GREATEST(requester_id, addressee_id))
    WHERE status IN ('pending', 'accepted');

CREATE INDEX IF NOT EXISTS idx_friendships_requester
    ON friendships (requester_id, status);

CREATE INDEX IF NOT EXISTS idx_friendships_addressee
    ON friendships (addressee_id, status);

CREATE INDEX IF NOT EXISTS idx_friendships_updated_at
    ON friendships (updated_at DESC);
