-- Allow registering users without binding an access_key_id (legacy NOT NULL constraint from 0002_create_users.up.sql).
ALTER TABLE users
    ALTER COLUMN access_key_id DROP NOT NULL;
