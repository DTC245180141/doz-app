-- Task 2: Couple Lifecycle (IN_LOVE/ACTIVE, MARRIED, BREAKUP_PENDING) & Exclusive Milestones

ALTER TABLE couples
    DROP CONSTRAINT IF EXISTS couples_status_check;

ALTER TABLE couples
    ADD CONSTRAINT couples_status_check
    CHECK (status IN ('PENDING', 'ACTIVE', 'MARRIED', 'BREAKUP_PENDING', 'BROKEN'));

DROP INDEX IF EXISTS uq_couples_live_user_1;
DROP INDEX IF EXISTS uq_couples_live_user_2;

CREATE UNIQUE INDEX uq_couples_live_user_1
    ON couples (user_1_id)
    WHERE status IN ('PENDING', 'ACTIVE', 'MARRIED', 'BREAKUP_PENDING');

CREATE UNIQUE INDEX uq_couples_live_user_2
    ON couples (user_2_id)
    WHERE status IN ('PENDING', 'ACTIVE', 'MARRIED', 'BREAKUP_PENDING') AND user_2_id IS NOT NULL;

ALTER TABLE couples
    ADD COLUMN IF NOT EXISTS married_at TIMESTAMPTZ NULL,
    ADD COLUMN IF NOT EXISTS frozen_days INTEGER NULL,
    ADD COLUMN IF NOT EXISTS marriage_confirmed_by JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS breakup_requested_at TIMESTAMPTZ NULL,
    ADD COLUMN IF NOT EXISTS breakup_requested_by UUID NULL,
    ADD COLUMN IF NOT EXISTS scheduled_delete_at TIMESTAMPTZ NULL,
    ADD COLUMN IF NOT EXISTS reunion_confirmed_by JSONB NOT NULL DEFAULT '[]'::jsonb;

CREATE INDEX IF NOT EXISTS idx_couples_breakup_expiry
    ON couples (status, scheduled_delete_at, breakup_requested_at)
    WHERE status = 'BREAKUP_PENDING';

CREATE TABLE IF NOT EXISTS couple_milestones (
    couple_id UUID NOT NULL REFERENCES couples(id) ON DELETE CASCADE,
    milestone_days INTEGER NOT NULL,
    icon_key VARCHAR(64) NOT NULL,
    title VARCHAR(128) NOT NULL,
    unlocked_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (couple_id, milestone_days)
);
