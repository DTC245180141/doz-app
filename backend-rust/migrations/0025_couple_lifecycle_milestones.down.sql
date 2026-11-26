DROP TABLE IF EXISTS couple_milestones;
DROP INDEX IF EXISTS idx_couples_breakup_expiry;

ALTER TABLE couples
    DROP COLUMN IF EXISTS reunion_confirmed_by,
    DROP COLUMN IF EXISTS scheduled_delete_at,
    DROP COLUMN IF EXISTS breakup_requested_by,
    DROP COLUMN IF EXISTS breakup_requested_at,
    DROP COLUMN IF EXISTS marriage_confirmed_by,
    DROP COLUMN IF EXISTS frozen_days,
    DROP COLUMN IF EXISTS married_at;

DROP INDEX IF EXISTS uq_couples_live_user_1;
DROP INDEX IF EXISTS uq_couples_live_user_2;

CREATE UNIQUE INDEX uq_couples_live_user_1
    ON couples (user_1_id)
    WHERE status IN ('PENDING', 'ACTIVE');

CREATE UNIQUE INDEX uq_couples_live_user_2
    ON couples (user_2_id)
    WHERE status IN ('PENDING', 'ACTIVE') AND user_2_id IS NOT NULL;

ALTER TABLE couples
    DROP CONSTRAINT IF EXISTS couples_status_check;

ALTER TABLE couples
    ADD CONSTRAINT couples_status_check
    CHECK (status IN ('PENDING', 'ACTIVE', 'BROKEN'));
