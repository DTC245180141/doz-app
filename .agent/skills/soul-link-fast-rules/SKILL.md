---
name: soul-link-fast-rules
description: >-
  [OPT-IN ONLY] Chế độ sửa nhanh cho DoffZuck / Soul-Link: cấm tự ý chạy terminal
  build/test, cấm quét toàn bộ repo, sửa đúng file chỉ định, đồng bộ manifest khi cần,
  và phản hồi đúng 2 gạch đầu dòng ngắn gọn. CHỈ kích hoạt khi người dùng gọi đích danh
  skill này hoặc yêu cầu rõ "sửa nhanh", "chỉ sửa code", "không chạy build/test".
  KHÔNG tự động áp dụng cho các phiên fix bug thông thường (mặc định vẫn tuân thủ
  kiểm chứng terminal tại `.agent/AGENTS.md` Section 7.B).
---

# SOUL-LINK FAST & STRICT EDIT RULES (OPT-IN MODE)

> **Điều kiện kích hoạt:** CHỈ áp dụng khi người dùng chủ động gọi `soul-link-fast-rules` hoặc nói rõ *"sửa nhanh / không chạy build / tự tao build"*. Khi được kích hoạt, quy tắc số 1 dưới đây tạm thời **ghi đè (override)** bước chạy lệnh kiểm chứng terminal tại `.agent/AGENTS.md` Section 7.B; mọi quy tắc an toàn còn lại (khóa 5 tab, DTO sync, cấm `.unwrap()`) vẫn giữ nguyên.

1. **CẤM TUYỆT ĐỐI** tự ý gọi tool chạy lệnh terminal (`gradlew`, `cargo`, `adb`, `powershell`, `npm`, v.v.). Người dùng sẽ tự chạy build và test.
2. **CẤM** quét toàn bộ dự án (`grep`, `find_by_name`, `list_dir` cả cây thư mục). Chỉ được phép đọc và sửa đúng các file được tag `@` hoặc nêu đích danh trong yêu cầu.
3. **Bảo đâu sửa đấy:** Chỉ chỉnh sửa đúng đoạn code/logic được yêu cầu. Không tự ý refactor, không xóa tính năng khác, không đụng sang file không liên quan.
4. **Đồng bộ cấu hình Android 13+:** Nếu cần thêm quyền, Service, hoặc cấu hình Android 13+ (như `foregroundServiceType`), phải cập nhật đồng bộ cả `AndroidManifest.xml` và file Kotlin được chỉ định.
5. **Báo cáo tối giản:** Không giải thích lý thuyết dài dòng, không tự kết luận *"đã hết lỗi"* (mặc định coi là `[CHƯA KIỂM TRA]`). Sửa xong dừng ngay và trả lời đúng 2 gạch đầu dòng:
   - File đã sửa: `<tên file>`
   - Nội dung đã đổi: `<tóm tắt 1 câu>`
