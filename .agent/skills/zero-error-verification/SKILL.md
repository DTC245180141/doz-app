---
name: zero-error-verification
description: Quy trình tự kiểm tra biên dịch và đối chiếu toàn bộ ảnh hưởng sau mỗi lần sửa code trên backend-rust, soullink_core (rust-core) và app Android.
---

# Zero-Error Verification Workflow

Sau mỗi lần thêm, sửa hoặc xóa code ở bất kỳ tầng nào của dự án (`backend-rust`, `SoulLinkAndroid/rust-core`, hoặc Android Kotlin/Compose), agent **BẮT BUỘC** phải hoàn thành đủ 4 bước sau trước khi trả lời người dùng:

1. **Rà soát toàn bộ điểm gọi (Call-site Sweep):**
   - Nếu sửa chữ ký hàm, thêm/bớt field của struct/enum, hoặc thêm nhánh mới vào `enum` (ví dụ trong Rust hoặc `sealed class` trong Kotlin), phải tìm kiếm toàn bộ các file gọi tới nó để cập nhật đồng bộ (đặc biệt là các nhánh `match` trong Rust và `when` trong Kotlin).

2. **Chạy kiểm tra biên dịch nhẹ (Fast Compile Check):**
   - Nếu sửa `backend-rust`: chạy `cargo check --manifest-path backend-rust/Cargo.toml` (hoặc `cargo check` trong `C:\androi\backend-rust`).
   - Nếu sửa `SoulLinkAndroid/rust-core` (hoặc `soullink_core`): chạy `cargo check` trong thư mục core tương ứng (và kiểm tra lại binding UniFFI nếu có đổi public API).
   - Nếu sửa code Android Kotlin/Compose: chạy `.\SoulLinkAndroid\gradlew.bat -p SoulLinkAndroid compileDebugKotlin` (không cần build APK release nặng trừ khi được yêu cầu).

3. **Vòng lặp tự sửa (Self-Heal Loop):**
   - Nếu lệnh kiểm tra phát sinh bất kỳ lỗi `error` nào (`E0425`, `E0382`, `E0277`, `unresolved reference`, `non-exhaustive when/match`,...), agent **PHẢI** tự đọc log và sửa dứt điểm rồi chạy lại check cho tới khi `0 errors`. Tuyệt đối không báo cáo hoàn thành khi vẫn còn lỗi biên dịch.

4. **Báo cáo ngắn gọn:**
   - Chỉ liệt kê đúng tên file, số dòng đã sửa và xác nhận kết quả `cargo check` / `compileDebugKotlin` đã pass sạch lỗi. Không tạo file tạm hay file rác dư thừa trong repo.
