-- 0026_user_devices_and_audit_logs.up.sql
-- Tạo bảng user_devices để lưu thông số phần cứng, điểm giả lập, IP cuối và trạng thái cấm thiết bị (is_banned)
-- Tạo bảng audit_logs để ghi nhận nhật ký hành động bảo mật quan trọng của người dùng và thiết bị

CREATE TABLE IF NOT EXISTS user_devices (
    -- Mã định danh duy nhất của thiết bị (Primary Key)
    device_id       VARCHAR(128) PRIMARY KEY,
    -- Khóa ngoại trỏ tới người dùng sở hữu thiết bị (NULL nếu thiết bị chưa đăng nhập)
    user_id         UUID NULL REFERENCES users(id) ON DELETE SET NULL,
    -- Thông tin định danh phần cứng
    manufacturer    VARCHAR(128) NOT NULL DEFAULT '',
    model           VARCHAR(128) NOT NULL DEFAULT '',
    device_code     VARCHAR(128) NOT NULL DEFAULT '',
    brand           VARCHAR(128) NOT NULL DEFAULT '',
    board           VARCHAR(128) NOT NULL DEFAULT '',
    hardware        VARCHAR(128) NOT NULL DEFAULT '',
    -- Thông tin hệ điều hành
    os_version      VARCHAR(64) NOT NULL DEFAULT '',
    sdk_int         INTEGER NOT NULL DEFAULT 0,
    security_patch  VARCHAR(32) NOT NULL DEFAULT '',
    -- Tài nguyên phần cứng & hiển thị
    total_ram_mb    BIGINT NOT NULL DEFAULT 0,
    cpu_cores       INTEGER NOT NULL DEFAULT 0,
    cpu_abi         VARCHAR(64) NOT NULL DEFAULT '',
    screen_info     VARCHAR(64) NOT NULL DEFAULT '',
    -- Kết quả chấm điểm phát hiện giả lập (chạy ngầm)
    is_emulator     BOOLEAN NOT NULL DEFAULT FALSE,
    emulator_score  INTEGER NOT NULL DEFAULT 0 CHECK (emulator_score >= 0 AND emulator_score <= 100),
    -- Địa chỉ IP thực tế cuối cùng (lấy từ CF-Connecting-IP hoặc socket IP)
    last_ip         VARCHAR(64) NOT NULL DEFAULT '',
    -- Cờ cấm thiết bị vĩnh viễn (mặc định false)
    is_banned       BOOLEAN NOT NULL DEFAULT FALSE,
    -- Thời điểm ghi nhận hoạt động gần nhất
    last_seen_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Chỉ mục tăng tốc kiểm tra device_id / user_id bị cấm và truy vấn thiết bị theo user
CREATE INDEX IF NOT EXISTS idx_user_devices_user_id
    ON user_devices (user_id)
    WHERE user_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_user_devices_is_banned
    ON user_devices (is_banned)
    WHERE is_banned = TRUE;

CREATE INDEX IF NOT EXISTS idx_user_devices_is_emulator
    ON user_devices (is_emulator, emulator_score DESC);

CREATE TABLE IF NOT EXISTS audit_logs (
    -- Khóa chính UUID của bản ghi nhật ký kiểm toán
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    -- Người dùng thực hiện hành động (nullable cho sự kiện trước đăng nhập)
    user_id       UUID NULL REFERENCES users(id) ON DELETE SET NULL,
    -- Thiết bị thực hiện hành động
    device_id     VARCHAR(128) NULL,
    -- Tên hành động (LOGIN, CREATE_POST, CREATE_STORY, PAIR_COUPLE, VERIFY_CCCD, REPORT, ...)
    action        VARCHAR(64) NOT NULL,
    -- Dữ liệu ngữ cảnh bổ sung dạng JSONB
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    -- Địa chỉ IP tại thời điểm thực hiện hành động
    ip_address    VARCHAR(64) NOT NULL DEFAULT '',
    -- Thời điểm tạo bản ghi
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_audit_logs_user_id_created
    ON audit_logs (user_id, created_at DESC)
    WHERE user_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_audit_logs_device_id_created
    ON audit_logs (device_id, created_at DESC)
    WHERE device_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_audit_logs_action_created
    ON audit_logs (action, created_at DESC);
