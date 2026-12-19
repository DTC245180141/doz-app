---
name: build-optimization-and-guidance
description: Quy tắc tối ưu build & cache cho Android/iOS (tránh build release/clean không cần thiết, kiểm tra đúng tầng code, kiểm tra local HMAC/URL trước khi đẩy iOS GitHub Actions) và bắt buộc nhắc đúng loại build nhanh nhất (`Chay-Nhanh-UI.bat` / Run Debug vs `release-new-version.ps1` / `DongGoi-APK.bat`) ở cuối mỗi câu trả lời sau khi sửa code. Luôn kích hoạt sau mọi phiên chỉnh sửa code trên Android, iOS, rust-core hoặc backend-rust.
---

# Quy tắc Tối ưu Build, Cache & Chỉ định Loại Build (Android & iOS)

## 1. Quy tắc tối ưu Build & Cache

1. **TUYỆT ĐỐI KHÔNG tự ý chạy Build Release / Clean Build:**
   - Sau mỗi lần sửa lỗi nhỏ (UI, chữ, màu sắc, layout, state nhỏ), **CHỈ sửa code**.
   - Tuyệt đối không tự động chạy `release-new-version.ps1`, `DongGoi-APK.bat`, `gradlew clean`, hay xóa thư mục build/cache trừ khi người dùng yêu cầu rõ ràng `"đóng gói release"` / `"xuất APK"`.

2. **Phân loại phạm vi kiểm tra theo tầng code:**
   - **Chỉ sửa Kotlin / Jetpack Compose (UI, ViewModel, Navigation):** KHÔNG được build lại Rust Core (`soullink_core` / `buildRust*`). Nếu cần kiểm tra lỗi biên dịch cú pháp, chỉ chạy lệnh nhẹ `./gradlew compileDebugKotlin` (hoặc để người dùng tự bấm Run Debug trong Android Studio).
   - **Chỉ sửa `rust-core` / UniFFI:** Chỉ chạy `cargo check` nhẹ để kiểm tra cú pháp, không tự chạy đóng gói toàn bộ APK.
   - **Chỉ sửa `backend-rust`:** Chỉ chạy `cargo check` (hoặc báo lệnh restart server), tuyệt đối không đụng vào thư mục build Android/iOS.

3. **Quy tắc riêng cho iOS & GitHub Actions:**
   - **Không tự ý trigger / gợi ý push build iOS** chỉ vì vài dòng sửa nhỏ. Gom nhiều bản sửa xong mới build IPA 1 lần.
   - Với các cấu hình nhạy cảm như `SOULLINK_HMAC_SECRET`, API URL, hoặc logic ký HMAC: bắt buộc kiểm tra đối chiếu bằng script/check nhẹ ở local (chỉ so khớp SHA-256 fingerprint, **không** in secret thô) trước khi xác nhận đẩy lên GitHub Actions để tránh lỗi 401/502 làm tốn thời gian build lại.
   - Khi sửa file SwiftUI / iOS, luôn kiểm tra kỹ ràng buộc chiều rộng (`maxWidth: .infinity`, `.fixedSize(horizontal: false, vertical: true)`, `padding` ngoài `background`, bọc `GeometryReader` nếu dùng ảnh `scaledToFill()`) để không bị lỗi tràn ngang khi bàn phím chưa bật.

4. **Cách báo cáo sau khi sửa:**
   - Chỉ liệt kê ngắn gọn: (1) File đã sửa, (2) Đoạn logic chính đã đổi, (3) Bước nhẹ nhất để người dùng tự test (theo mục 2 bên dưới).

---

## 2. Bắt buộc chỉ định loại Build ở cuối câu trả lời

Sau **mỗi lần chỉnh sửa code xong**, Agent **BẮT BUỘC** kết thúc câu trả lời bằng đúng **1 trong 2 dòng hướng dẫn** sau:

1. **Chỉ sửa Kotlin / Jetpack Compose (UI, chữ, màu, layout, ViewModel, Navigation):**
   > `👉 Lệnh khuyên dùng: Chạy nhanh bản Debug (Chay-Nhanh-UI.bat hoặc nút Run Debug trong Android Studio) — KHÔNG cần build lại Rust hay Release.`

2. **Bắt buộc phải build bản Full (`release-new-version.ps1` / `DongGoi-APK.bat`):**
   - Chỉ dùng khi có thay đổi ở: `rust-core` / `soullink_core` / UniFFI (`.udl`), `AndroidManifest.xml`, thêm dependency mới trong `build.gradle.kts`, đổi `SOULLINK_HMAC_SECRET` / keystore, hoặc khi người dùng yêu cầu xuất bản Release cuối.
   > `⚠️ BẮT BUỘC build Full: Chạy release-new-version.ps1 / DongGoi-APK.bat vì đã sửa [nêu ngắn gọn lý do: ví dụ rust-core / manifest / nâng version].`
