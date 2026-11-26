-- 0004_create_couples.up.sql
-- Couple Mode (InLove Style): pairing rooms, 6-char invite code, anniversary tracking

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
