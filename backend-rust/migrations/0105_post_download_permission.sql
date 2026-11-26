-- Migration: Post download permission (`allow_download`) and post music attachment metadata (`music_id`, `has_music`)
-- Backward compatible: uses ADD COLUMN IF NOT EXISTS and safe DEFAULT values for older APK versions.

ALTER TABLE posts
    ADD COLUMN IF NOT EXISTS allow_download BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS music_id TEXT NULL,
    ADD COLUMN IF NOT EXISTS has_music BOOLEAN NOT NULL DEFAULT FALSE;
