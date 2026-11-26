-- 0032_call_log_msg_type.up.sql
-- Allow CALL_LOG system messages inside direct 1-1 conversations

ALTER TABLE messages
    DROP CONSTRAINT IF EXISTS messages_msg_type_check;

ALTER TABLE messages
    ADD CONSTRAINT messages_msg_type_check
    CHECK (msg_type IN ('TEXT', 'IMAGE', 'VIDEO', 'SYSTEM', 'CALL_LOG'));
