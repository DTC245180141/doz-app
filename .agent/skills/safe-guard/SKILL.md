---
name: safe-guard
description: Quy tắc bảo vệ an toàn dữ liệu, database, Docker volumes và mã nguồn khỏi các lệnh xóa hoặc ghi đè nguy hiểm. Luôn kích hoạt trước khi chạy lệnh terminal, thao tác file, Git hoặc Docker.
---

# Quy tắc Bảo vệ An toàn Dữ liệu & Hệ thống (Safe-Guard)

Khi làm việc trên dự án Soul-Link, agent **BẮT BUỘC** tuân thủ các nguyên tắc sau để tránh làm mất dữ liệu hoặc hỏng hệ thống:

## 1. Cấm tuyệt đối các lệnh hủy diệt (Destructive Commands)
Không bao giờ tự ý thực thi các lệnh sau nếu chưa được người dùng xác nhận rõ ràng bằng văn bản:
- **Docker:** Cấm dùng `docker compose down -v`, `docker volume rm`, `docker system prune -a --volumes` (vì sẽ xóa sạch dữ liệu PostgreSQL và Redis). Chỉ dùng `docker compose down` hoặc `docker compose restart` khi cần khởi động lại.
- **Database:** Cấm chạy `DROP TABLE`, `DROP DATABASE`, `TRUNCATE`, hoặc `DELETE` không có điều kiện `WHERE` rõ ràng. Không tự ý chạy migration reset/fresh làm mất dữ liệu test hiện có.
- **Hệ thống file:** Cấm dùng `rm -rf`, `Remove-Item -Recurse -Force`, `del /s /q` trên thư mục chứa mã nguồn (`src/`, `app/`), thư mục lưu trữ media/uploads, hoặc file cấu hình `.env`.
- **Git:** Cấm chạy `git reset --hard`, `git clean -fd`, hoặc `git push --force` khi chưa tạo commit/checkpoint lưu trạng thái hiện tại và chưa hỏi ý kiến người dùng.

## 2. Quy trình bắt buộc trước khi sửa hoặc dọn dẹp
1. **Tạo Git Checkpoint trước khi sửa lớn:** Trước khi refactor hoặc xóa nhiều file, luôn chạy `git status` kiểm tra trước (tránh stage nhầm file tạm/binary lớn không nằm trong `.gitignore`) rồi tạo commit lưu tạm (`git commit -m "checkpoint: truoc khi chinh sua"`) để có thể khôi phục qua `git reflog` nếu có sự cố.
2. **Kiểm tra danh sách trước khi xóa:** Khi dọn file rác hoặc file tạm, liệt kê rõ đường dẫn từng file dự định xóa và hỏi ý kiến người dùng trước khi thực hiện.
3. **Bảo vệ file nhạy cảm & dữ liệu cục bộ:** Tuyệt đối không xóa, ghi đè hoặc làm lộ nội dung file `.env`, chứng chỉ/token tunnel, file SQLite cục bộ và thư mục lưu ảnh/video người dùng tải lên.

## 3. Xử lý khi gặp lỗi
- Nếu gặp lỗi xung đột file hoặc khóa tiến trình (file lock), tìm tiến trình đang chiếm dụng để dừng an toàn thay vì dùng lệnh xóa ép buộc (`force delete`).
