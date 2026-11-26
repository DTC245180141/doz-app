-- 0104: Anti-spam, Device Accounts Limit (max 3/device), CCCD Unique Index, and @mention Notifications

-- 1. Track accounts linked to each device_id (maximum 3 accounts per device)
CREATE TABLE IF NOT EXISTS device_accounts (
    device_id VARCHAR(128) NOT NULL,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    last_login_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (device_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_device_accounts_device_id ON device_accounts(device_id);
CREATE INDEX IF NOT EXISTS idx_device_accounts_user_id ON device_accounts(user_id);

-- 2. Enforce strictly 1 verified CCCD per account across the entire system
UPDATE users SET cccd_hash = NULL WHERE cccd_hash = '';
CREATE UNIQUE INDEX IF NOT EXISTS idx_users_cccd_hash_unique
    ON users (cccd_hash)
    WHERE cccd_hash IS NOT NULL;

-- 3. Allow 'MENTION' notification type in notifications table
DO $$
DECLARE
    c RECORD;
BEGIN
    FOR c IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'notifications'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%notification_type%'
    LOOP
        EXECUTE format('ALTER TABLE notifications DROP CONSTRAINT IF EXISTS %I', c.conname);
    END LOOP;
END $$;

ALTER TABLE notifications
    ADD CONSTRAINT chk_notifications_type
    CHECK (notification_type IN ('POST_LIKE', 'POST_COMMENT', 'FRIEND_REQUEST', 'COUPLE_REQUEST', 'MENTION'));

-- 4. Indexes supporting 70/30 home feed queries
CREATE INDEX IF NOT EXISTS idx_posts_author_created
    ON posts (author_id, created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_posts_public_created
    ON posts (created_at DESC, id DESC)
    WHERE visibility = 'PUBLIC';
