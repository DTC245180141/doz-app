---
name: multi-version-compatibility
description: Quản lý tính tương thích đa phiên bản và cổng đóng băng/cập nhật app giữa Android Client và Rust Backend (chạy song song đa phiên bản mặc định, chỉ cập nhật & xóa bản cũ khi có lệnh).
---

# SKILL: MULTI-VERSION COMPATIBILITY & DEPRECATION GATE

## GIAI ĐOẠN 1: CHẠY SONG SONG ĐA PHIÊN BẢN (MẶC ĐỊNH HIỆN TẠI)
1. **Đóng băng cập nhật trên điện thoại:**
   - TUYỆT ĐỐI KHÔNG build APK, KHÔNG đẩy app qua ADB/OTA lên điện thoại, và KHÔNG bật bắt buộc cập nhật (Force Update) khi chưa có lệnh trực tiếp từ người dùng.
   - Giữ nguyên toàn bộ các phiên bản app đang cài sẵn trên điện thoại để người dùng tiếp tục sử dụng và đối chiếu.

2. **Tương thích chéo tuyệt đối trên Hệ thống (Rust Axum Backend & Database):**
   - Mọi bản cập nhật ở Backend (`https://api.duanlqd.tech`), Database PostgreSQL, Redis, WebSocket và Admin Dashboard **luôn chạy bản mới nhất**, nhưng bắt buộc phải tương thích ngược với **TẤT CẢ các phiên bản app cũ** đang tồn tại.
   - **Luật sửa API & JSON (Rust Structs):**
     + Chỉ được phép **thêm mới** trường dữ liệu kèm `#[serde(default)]` hoặc kiểu `Option<T>`.
     + **CẤM XÓA**, **CẤM ĐỔI TÊN**, **CẤM ĐỔI KIỂU DỮ LIỆU** của bất kỳ endpoint, WebSocket event, hay trường JSON cũ nào đang phục vụ các phiên bản app cũ.
   - **Luật sửa Database (PostgreSQL):** Mọi cột mới thêm vào bảng phải có `DEFAULT` hoặc cho phép `NULL` để request từ app phiên bản cũ ghi dữ liệu không bao giờ bị lỗi constraint.
   - **Luật kiểm tra phiên bản (`app_version`) & tách nền tảng Android/iOS:**
     + Không chặn hay từ chối kết nối từ bất kỳ `versionCode` / `versionName` cũ nào ở Phase 1.
     + Backend phân tách nền tảng qua header `X-Platform` (`android` / `ios`, fallback theo `X-Device-Id` tiền tố `ios-` và `User-Agent` iOS).
     + **TUYỆT ĐỐI KHÔNG** nâng `MIN_SUPPORTED_VERSION_IOS` hoặc bật `IOS_ENFORCE_FORCE_UPDATE=true` khi tăng `versionCode` của Android, trừ khi người dùng ra lệnh cập nhật iOS.

## GIAI ĐOẠN 2: CHỐT SỔ, CẬP NHẬT ĐỒNG LOẠT & XÓA BẢN CŨ (CHỈ CHẠY KHI CÓ LỆNH)
- Chỉ kích hoạt giai đoạn này khi người dùng xác nhận đã test ổn định và ra lệnh đích danh (ví dụ: *"Test ok hết rồi, cập nhật lên bản mới nhất và xóa hết bản cũ đi"*).
- Khi nhận lệnh này, thực hiện tuần tự 3 việc:
  1. Đóng gói bản APK mới nhất, đẩy cập nhật đồng bộ lên điện thoại và bật chế độ ngừng hỗ trợ các `versionCode` cũ (`426 Upgrade Required` / Force Update).
  2. Dọn dẹp code thừa, các nhánh xử lý tương thích ngược cũ trong Rust Backend & Android Client.
  3. Xóa các file APK cũ / bản build dự phòng không còn dùng tới.
