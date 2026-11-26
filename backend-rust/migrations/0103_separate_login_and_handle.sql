-- Tách bạch hoàn toàn định danh đăng nhập (login_username) và định danh tìm kiếm công khai (@handle)

-- 1. Thêm các cột mới vào bảng users (cho phép NULL tạm thời để backfill dữ liệu cũ an toàn)
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS login_username VARCHAR(50),
    ADD COLUMN IF NOT EXISTS handle VARCHAR(15),
    ADD COLUMN IF NOT EXISTS handle_updated_at TIMESTAMPTZ NULL;

-- 2. Backfill dữ liệu từ cột username hiện có (nếu bảng đã có dữ liệu)
-- Chuẩn hóa về chữ thường và lọc ký tự hợp lệ để đảm bảo thỏa mãn ràng buộc CHECK
UPDATE users
SET
    login_username = COALESCE(
        login_username,
        NULLIF(regexp_replace(lower(username), '[^a-z0-9]', '', 'g'), ''),
        'user' || substr(md5(id::text), 1, 8)
    ),
    handle = COALESCE(
        handle,
        substr(
            COALESCE(
                NULLIF(regexp_replace(lower(username), '[^a-z0-9_]', '', 'g'), ''),
                'user_' || substr(md5(id::text), 1, 6)
            ),
            1,
            15
        )
    )
WHERE login_username IS NULL OR handle IS NULL;

-- Đảm bảo độ dài tối thiểu 3 ký tự nếu dữ liệu cũ quá ngắn
UPDATE users
SET login_username = rpad(login_username, 3, '0')
WHERE length(login_username) < 3;

UPDATE users
SET handle = rpad(handle, 3, '_')
WHERE length(handle) < 3;

-- 3. Áp dụng ràng buộc NOT NULL, UNIQUE và CHECK
ALTER TABLE users
    ALTER COLUMN login_username SET NOT NULL,
    ALTER COLUMN handle SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'users_login_username_key'
    ) THEN
        ALTER TABLE users ADD CONSTRAINT users_login_username_key UNIQUE (login_username);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'users_handle_key'
    ) THEN
        ALTER TABLE users ADD CONSTRAINT users_handle_key UNIQUE (handle);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_users_login_username_format'
    ) THEN
        ALTER TABLE users ADD CONSTRAINT chk_users_login_username_format CHECK (login_username ~ '^[a-z0-9]{3,32}$');
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_users_handle_format'
    ) THEN
        ALTER TABLE users ADD CONSTRAINT chk_users_handle_format CHECK (handle ~ '^[a-z0-9_]{3,15}$');
    END IF;
END $$;

-- 4. Tạo index tìm kiếm trên handle và display_name (tuyệt đối không index/truy vấn tìm kiếm công khai trên login_username)
CREATE INDEX IF NOT EXISTS idx_users_handle_lower ON users (lower(handle));
CREATE INDEX IF NOT EXISTS idx_users_display_name_lower ON users (lower(display_name));
