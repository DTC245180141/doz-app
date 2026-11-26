-- 0013_anniversaries_and_love_start_date.up.sql
-- Add love_start_date to couples and create anniversaries table

ALTER TABLE couples ADD COLUMN IF NOT EXISTS love_start_date TIMESTAMPTZ NULL;
UPDATE couples SET love_start_date = anniversary_date WHERE love_start_date IS NULL;

CREATE TABLE IF NOT EXISTS anniversaries (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    couple_id    UUID NOT NULL REFERENCES couples(id) ON DELETE CASCADE,
    title        VARCHAR(128) NOT NULL,
    event_date   TIMESTAMPTZ NOT NULL,
    is_recurring BOOLEAN NOT NULL DEFAULT true,
    icon         VARCHAR(32) NOT NULL DEFAULT 'heart',
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_anniversaries_couple_id ON anniversaries (couple_id);
CREATE INDEX IF NOT EXISTS idx_anniversaries_event_date ON anniversaries (event_date);
