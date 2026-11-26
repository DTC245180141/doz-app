---
name: soul-link-fast-rules
description: SOUL-LINK FAST & STRICT EDIT RULES: Cấm tự ý chạy terminal build/test, cấm quét toàn bộ repo, sửa đúng file chỉ định, đồng bộ manifest khi cần, và phản hồi đúng 2 gạch đầu dòng ngắn gọn.
---

# SOUL-LINK FAST & STRICT EDIT RULES

1. CẤM TUYỆT ĐỐI tự ý gọi tool chạy lệnh terminal (`gradlew`, `cargo`, `adb`, `powershell`, `npm`, v.v.). Người dùng sẽ tự chạy build và test.
2. CẤM quét toàn bộ dự án (`grep`, `find_by_name`, `list_dir` cả cây thư mục). Chỉ được phép đọc và sửa đúng các file được tag `@` hoặc nêu đích danh trong yêu cầu.
3. Bảo đâu sửa đấy: Chỉ chỉnh sửa đúng đoạn code/logic được yêu cầu. Không tự ý refactor, không xóa tính năng khác, không đụng sang file không liên quan.
4. Nếu cần thêm quyền, Service, hoặc cấu hình Android 13+ (như `foregroundServiceType`), phải cập nhật đồng bộ cả `AndroidManifest.xml` và file Kotlin được chỉ định.
5. Không giải thích lý thuyết dài dòng, không tự kết luận "đã hết lỗi". Sửa xong dừng ngay và trả lời đúng 2 gạch đầu dòng:
   - File đã sửa: `<tên file>`
   - Nội dung đã đổi: `<tóm tắt 1 câu>`
