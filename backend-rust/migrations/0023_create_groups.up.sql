-- 0023_create_groups.up.sql
-- Community & Private Groups system with strict membership gating

CREATE TABLE IF NOT EXISTS groups (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name        VARCHAR(80) NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    avatar_url  TEXT NULL,
    group_type  VARCHAR(16) NOT NULL CHECK (group_type IN ('COMMUNITY', 'PRIVATE')),
    invite_code VARCHAR(16) UNIQUE NOT NULL,
    owner_id    UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_groups_type_created
    ON groups (group_type, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_groups_owner
    ON groups (owner_id);

CREATE TABLE IF NOT EXISTS group_members (
    group_id  UUID NOT NULL REFERENCES groups(id) ON DELETE CASCADE,
    user_id   UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role      VARCHAR(16) NOT NULL CHECK (role IN ('OWNER', 'ADMIN', 'MEMBER')),
    joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (group_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_group_members_user
    ON group_members (user_id, joined_at DESC);

CREATE TABLE IF NOT EXISTS group_messages_or_posts (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    group_id            UUID NOT NULL REFERENCES groups(id) ON DELETE CASCADE,
    author_id           UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    entry_kind          VARCHAR(16) NOT NULL DEFAULT 'POST' CHECK (entry_kind IN ('POST', 'CHAT')),
    content             TEXT NOT NULL DEFAULT '',
    image_urls          JSONB NOT NULL DEFAULT '[]'::jsonb
                        CHECK (jsonb_typeof(image_urls) = 'array'),
    video_url           TEXT NULL,
    video_thumbnail_url TEXT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_group_entries_group_created
    ON group_messages_or_posts (group_id, created_at DESC, id DESC);

CREATE TABLE IF NOT EXISTS group_entry_comments (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    entry_id   UUID NOT NULL REFERENCES group_messages_or_posts(id) ON DELETE CASCADE,
    author_id  UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    content    TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_group_entry_comments_entry
    ON group_entry_comments (entry_id, created_at ASC);
