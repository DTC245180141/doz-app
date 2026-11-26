-- Migration 0028: Hỗ trợ trả lời bình luận (parent_id) và tương tác cảm xúc 6 loại cho bình luận & bài viết

-- 1. Bổ sung parent_id vào post_comments (NULL mặc định để tương thích 100% với comment cũ)
ALTER TABLE post_comments
    ADD COLUMN IF NOT EXISTS parent_id UUID REFERENCES post_comments(id) ON DELETE CASCADE;

CREATE INDEX IF NOT EXISTS idx_post_comments_parent_id
    ON post_comments (parent_id)
    WHERE parent_id IS NOT NULL;

-- 2. Tạo bảng comment_reactions (mỗi user chỉ giữ 1 reaction trên mỗi comment)
CREATE TABLE IF NOT EXISTS comment_reactions (
    comment_id    UUID NOT NULL REFERENCES post_comments(id) ON DELETE CASCADE,
    user_id       UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reaction_type VARCHAR(16) NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (comment_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_comment_reactions_comment_id
    ON comment_reactions (comment_id);

CREATE INDEX IF NOT EXISTS idx_comment_reactions_user_id
    ON comment_reactions (user_id);

-- 3. Nới lỏng check constraint trên post_reactions để hỗ trợ đủ 6 loại cảm xúc (HEART, LIKE, HAHA, CARE, ANGRY, RAGE)
ALTER TABLE post_reactions DROP CONSTRAINT IF EXISTS post_reactions_reaction_type_check;
ALTER TABLE post_reactions DROP CONSTRAINT IF EXISTS chk_post_reactions_type;
