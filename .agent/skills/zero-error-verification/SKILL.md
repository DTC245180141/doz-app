---
name: zero-error-verification
description: Quy trình tự kiểm tra biên dịch và đối chiếu toàn bộ ảnh hưởng sau mỗi lần sửa code trên backend-rust, soullink_core (rust-core) và app Android.
---

# Zero-Error Verification Workflow

Sau mỗi lần thêm, sửa hoặc xóa code ở bất kỳ tầng nào của dự án (`backend-rust`, `SoulLinkAndroid/rust-core`, hoặc Android Kotlin/Compose), agent **BẮT BUỘC** phải hoàn thành đủ 4 bước sau trước khi trả lời người dùng *(trừ khi người dùng chủ động bật chế độ opt-in `soul-link-fast-rules`)*:

1. **Rà soát toàn bộ điểm gọi (Call-site Sweep):**
   - Nếu sửa chữ ký hàm, thêm/bớt field của struct/enum, hoặc thêm nhánh mới vào `enum` (ví dụ trong Rust hoặc `sealed class` trong Kotlin), phải tìm kiếm toàn bộ các file gọi tới nó để cập nhật đồng bộ (đặc biệt là các nhánh `match` trong Rust và `when` trong Kotlin).
   - Nếu sửa DTO dùng chung (`UserProfile`, `AuthResponse`, v.v.), đối chiếu đồng bộ cả `backend-rust`, `shared-types` và `SoulLinkAndroid/rust-core`.

2. **Chạy kiểm tra biên dịch & lint (Fast Compile & Lint Check):**
   - Nếu sửa `backend-rust`: chạy `cargo check --manifest-path backend-rust/Cargo.toml` và `cargo clippy --manifest-path backend-rust/Cargo.toml -- -D warnings` (kèm `cargo test` nếu có unit test liên quan).
   - Nếu sửa `SoulLinkAndroid/rust-core` (hoặc `soullink_core`): chạy `cargo check` và `cargo clippy -- -D warnings` trong thư mục core tương ứng (và kiểm tra lại binding UniFFI nếu có đổi public API).
   - Nếu sửa code Android Kotlin/Compose: ở Phase 1 (mặc định đóng băng thiết bị), chỉ chạy `.\SoulLinkAndroid\gradlew.bat -p SoulLinkAndroid compileDebugKotlin`; **KHÔNG** build APK hoặc chạy `adb install` trừ khi có lệnh Phase 2 từ người dùng.

3. **Vòng lặp tự sửa (Self-Heal Loop):**
   - Nếu lệnh kiểm tra phát sinh bất kỳ lỗi `error` hoặc warning nào (`E0425`, `E0382`, `E0277`, `unresolved reference`, `non-exhaustive when/match`, clippy warning...), agent **PHẢI** tự đọc log và sửa dứt điểm rồi chạy lại check cho tới khi `0 errors, 0 warnings`. Tuyệt đối không báo cáo hoàn thành khi vẫn còn lỗi biên dịch.

4. **Báo cáo ngắn gọn, trung thực:**
   - Liệt kê đúng tên file đã sửa, lệnh kiểm tra đã chạy và kết quả thực tế (gắn nhãn `[COMPILED]` hoặc `[VERIFIED ON DEVICE]` theo đúng trạng thái). Không tạo file tạm hay file rác dư thừa trong repo.
