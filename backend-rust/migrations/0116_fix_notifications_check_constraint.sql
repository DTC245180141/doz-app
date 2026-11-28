-- 0116_fix_notifications_check_constraint.sql
-- Khắc phục xung đột CHECK constraint từ 0104 (chk_notifications_type) và 0113 (notifications_notification_type_check)
-- để đảm bảo mọi loại thông báo bao gồm POST_MODERATION và ACCOUNT_MODERATION được chèn thành công.

ALTER TABLE notifications DROP CONSTRAINT IF EXISTS chk_notifications_type;
ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_notification_type_check;

ALTER TABLE notifications
    ADD CONSTRAINT chk_notifications_type
    CHECK (
        notification_type IN (
            'POST_LIKE',
            'POST_COMMENT',
            'FRIEND_REQUEST',
            'COUPLE_REQUEST',
            'MENTION',
            'POST_MODERATION',
            'ACCOUNT_MODERATION'
        )
    );
