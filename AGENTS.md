# RÀNG BUỘC KIẾN TRÚC GIAO DIỆN & ĐIỀU HƯỚNG (BẮT BUỘC TUÂN THỦ 100%)

> **Phạm vi áp dụng:** Bắt buộc cho toàn bộ các phiên làm việc hiện tại và tiếp theo trên dự án **Soul-Link** (`SoulLinkAndroid/`).
> **Tài liệu kỹ thuật bổ trợ:** Kết hợp chặt chẽ với hiến pháp hệ thống tại `.agent/AGENTS.md`.

---

## 1. KHÓA CỨNG THANH MENU ĐÁY (BOTTOM NAVIGATION BAR)
- Thanh điều hướng dưới cùng (Bottom Navigation Bar — `LiquidFloatingNavBar`) đã được chốt thiết kế hoàn chỉnh và **TUYỆT ĐỐI KHÔNG ĐƯỢC PHÉP**:
  - Thêm bất kỳ tab/mục mới nào vào thanh menu dưới.
  - Xóa, đổi thứ tự hoặc thay đổi cấu trúc layout hiện tại của thanh menu dưới.
  - Đưa các tính năng phụ, nút cài đặt nhanh hay tab chức năng mới ra thanh điều hướng chính.

## 2. QUY TẮC PHÂN CẤP CHỨC NĂNG CON (SUB-FEATURES)
- Mọi tính năng phát triển thêm về sau (bao gồm: kỷ niệm ngày yêu, chuỗi mốc icon, widget, chia tay/kết hôn, nhóm chat, nhóm cộng đồng, tìm kiếm, QR cá nhân, xác thực CCCD, bảo mật, cài đặt, thông báo, v.v.) **BẮT BUỘC phải được thiết kế dưới dạng màn hình con (Sub-screen), thẻ chức năng (Card), BottomSheet hoặc Dialog nằm bên trong các tab chính hiện có** của menu dưới.
- Sử dụng điều hướng lồng nhau (Nested Navigation / Route con) và ẩn thanh menu dưới khi đi sâu vào màn hình chi tiết nếu cần không gian hiển thị.

## 3. NGUYÊN TẮC BẢO TOÀN UI/UX
- Mọi thay đổi code mới không được làm phá vỡ hiệu ứng **Liquid Glass** (`LiquidGlassContainer`, `LiquidFloatingNavBar`, `LIQUID_METABALL_INDICATOR_AGSL`), hệ thống màu **Sáng/Tối (Light/Dark Mode)** và bố cục thanh menu dưới đang chạy ổn định.
- Trước khi thêm bất kỳ màn hình mới nào, Agent **BẮT BUỘC** phải đối chiếu với file `AGENTS.md` này để xác định đúng tab cha chứa chức năng con đó.

---

## 4. DANH SÁCH GỐC THANH MENU ĐÁY (BASELINE — KHÓA CỨNG 5 TAB)

Nguồn tham chiếu mã nguồn:
- Khai báo tab: `SoulLinkAndroid/app/src/main/java/com/soullink/android/ui/SoulLinkApp.kt` (`MainNavTabs`)
- Component hiển thị: `SoulLinkAndroid/app/src/main/java/com/soullink/android/ui/theme/glass/LiquidGlassComponents.kt` (`LiquidFloatingNavBar`)

| Thứ tự (Index) | Nhãn hiển thị (Label) | Biểu tượng (Icon) | Composable gốc | Phạm vi chức năng con (Sub-features) thuộc Tab |
| :---: | :--- | :--- | :--- | :--- |
| **0** | **Trang chủ** | `Icons.Default.Home` | `FeedTabContent` | Bảng tin xã hội, bài viết, tương tác, bình luận, nhóm cộng đồng (`GroupDetailScreen`), thông báo bảng tin |
| **1** | **Tin nhắn** | `Icons.Default.ChatBubble` | `MessagesScreen` | Hợp nhất Chat 1-1 & Nhóm chat (kiểu Messenger), gửi ảnh/video/bộ lọc, phòng chat chi tiết |
| **2** | **Couple** | `Icons.Default.Favorite` | `CoupleTabContent` | Kỷ niệm ngày yêu, chuỗi mốc icon, widget Couple, tâm trạng, ghép đôi (`CouplePairingDialog`), album kỷ niệm (`AlbumMemoriesTabContent`), kết hôn/chia tay/hàn gắn |
| **3** | **Bạn bè** | `Icons.Default.Explore` | `FriendsAreaScreen` | Danh sách bạn bè, tìm kiếm Mọi người/Nhóm, quét QR/Link kết bạn, GPS lân cận |
| **4** | **Hồ sơ** | `Icons.Default.Person` | `ProfileTabContent` | Hồ sơ cá nhân, QR cá nhân, xác thực CCCD, bảo mật/mã PIN, cài đặt ứng dụng, giao diện Sáng/Tối, thông báo |

---

## 5. RÀNG BUỘC CẬP NHẬT APK & ĐÓNG BĂNG THIẾT BỊ (THEO SKILL MULTI-VERSION COMPATIBILITY)
Tuân thủ tuyệt đối quy trình 2 giai đoạn tại skill [multi-version-compatibility](file:///c:/androi/.agent/skills/multi-version-compatibility/SKILL.md):
- **Giai đoạn 1 (Mặc định): Đóng băng cập nhật trên thiết bị:** TUYỆT ĐỐI KHÔNG tự ý build APK, KHÔNG đẩy app qua ADB lên điện thoại, và KHÔNG bật Force Update khi chưa có lệnh trực tiếp từ người dùng. Giữ nguyên toàn bộ các bản app đang cài trên thiết bị. Mọi cập nhật Backend/Database phải tương thích ngược 100% với app cũ.
- **Giai đoạn 2: Chốt sổ & Cập nhật đồng loạt (CHỈ CHẠY KHI CÓ LỆNH TRỰC TIẾP):** Khi người dùng ra lệnh đích danh cập nhật/xóa bản cũ:
  1. Biên dịch sạch bản mới: `.\SoulLinkAndroid\gradlew.bat -p SoulLinkAndroid clean assembleDebug --no-build-cache` và cập nhật vào `C:\androi\SoulLink-Share.apk`.
  2. Nạp lên thiết bị đủ điều kiện đang cắm (`adb install -r ...`), khởi động lại app và xác minh SHA-256.
  3. Xóa sạch các file APK cũ / bản build dự phòng trên hệ thống.
- **Tách độc lập ngưỡng phiên bản tối thiểu giữa Android và iOS (CHỐNG KHÓA BẢN iOS KHI ANDROID TĂNG `versionCode`):**
  - Backend phân tách chính sách phiên bản theo nền tảng qua header `X-Platform` (`android` / `ios`, kèm fallback nhận diện `X-Device-Id` tiền tố `ios-` và `User-Agent` iOS cho các bản iOS đã cài sẵn):
    - **Android:** Dùng `LATEST_APP_VERSION_CODE` và `MAX_VERSION_LAG` (giữ nguyên luồng Wi-Fi OTA & HTTP `426 Upgrade Required`).
    - **iOS:** Dùng cấu hình riêng `MIN_SUPPORTED_VERSION_IOS` (mặc định `35`), `LATEST_APP_VERSION_CODE_IOS` (mặc định `35`) và `IOS_ENFORCE_FORCE_UPDATE` (mặc định `false` — chỉ ghi log cảnh báo nhẹ, không chặn khóa màn hình `AppVersionOutdated`).
  - **QUY TẮC BẮT BUỘC:** Mọi lần nâng cấp tính năng hoặc tăng `versionCode` cho Android về sau **TUYỆT ĐỐI KHÔNG** được nâng `MIN_SUPPORTED_VERSION_IOS` hay bật `IOS_ENFORCE_FORCE_UPDATE=true` làm chặn bản iOS đang cài trên máy test, trừ khi có yêu cầu cập nhật iOS riêng từ người dùng.

---

## 6. BẢO VỆ AN TOÀN DỮ LIỆU & HỆ THỐNG (SAFE-GUARD)
- Mọi thao tác terminal, file, Git và Docker **BẮT BUỘC** tuân thủ skill [safe-guard](file:///c:/androi/.agent/skills/safe-guard/SKILL.md): cấm chạy `docker compose down -v`, cấm xóa volume/database/media/file `.env`, cấm `rm -rf` hoặc `git reset --hard` khi chưa hỏi ý kiến người dùng, và luôn tạo Git commit checkpoint trước khi sửa đổi lớn.

---

## 7. QUY TẮC BẮT BUỘC VỀ AUTH, SESSION & ĐIỀU HƯỚNG (CHỐNG VĂNG LOGIN LOOP)
1. **Cô lập nguồn kích hoạt `SessionExpired` / `AuthState.Unauthenticated`:**
   - Tuyệt đối KHÔNG để lỗi HTTP `401 Unauthorized` từ các API dữ liệu thông thường (như Feed, Profile, Bookmarks, Comments, Music, Realtime...) tự động bắn `CoreEvent.SessionExpired` hay đá người dùng về `AuthScreen`.
   - Chỉ được phép kích hoạt `SessionExpired` và reset về `stage = "AUTH"` khi và chỉ khi:
     - (a) Người dùng chủ động bấm Đăng xuất (`logout`), HOẶC
     - (b) Luồng làm mới phiên (`/api/v1/auth/refresh` hoặc kiểm tra session gốc) xác nhận token đã hết hạn/bị thu hồi hoàn toàn và không thể khôi phục.
2. **Chống lặp & Xung đột sự kiện sau Login (Post-Login Grace Window):**
   - Ngay sau khi `engine.login()` thành công và cập nhật `access_token` mới, hệ thống phải bỏ qua (debounce/ignore) mọi sự kiện `SessionExpired` phát sinh từ các request cũ đang chạy dở trước thời điểm login trong tối thiểu 5 giây.
   - Không được gọi đồng thời nhiều luồng làm mới token hoặc ghi đè session gây race condition làm mất token mới vừa nhận.
3. **Đồng bộ DTO & Schema giữa `backend-rust`, `shared-types` và `rust-core`:**
   - Mọi thay đổi liên quan đến `UserProfile`, `AuthResponse`, trường đăng nhập (`username` dùng riêng để login vs `handle` hiển thị công khai) bắt buộc phải cập nhật đồng bộ trên cả `backend-rust`, `shared-types` và `SoulLinkAndroid/rust-core`, tuyệt đối không để lệch trường JSON gây lỗi parse ngầm sau khi đăng nhập.
4. **Kiểm tra sau mỗi lần sửa luồng Auth / UI:**
   - Bất cứ khi nào chỉnh sửa luồng đăng nhập, token, WebSocket hoặc điều hướng màn hình chính (`MainHomeScreen`), phải kiểm tra chắc chắn rằng sau khi login thành công UI chuyển mượt sang `MainHomeScreen` và không bị đá ngược về `AuthScreen`.
