# DoffZuck — Architecture & Agent Rules

> **Scope:** Mandatory for all coding sessions on **DoffZuck** (formerly Soul-Link) inside `SoulLinkAndroid/`, `rust-core/`, `shared-types/`, and `backend-rust/`.
> **Target Platform:** Native Android (`minSdk 33` / Android 13+) & Native iOS (`iOS 16.0+`, build via GitHub Actions).
> **iOS Status:** **`HOẠT ĐỘNG (ACTIVE)`** — Workflow `.github/workflows/build-ios.yml` đã được mở lại.

---

## 0. iOS (`SoulLinkIOS`) — Trạng thái HOẠT ĐỘNG (ACTIVE) & Đồng bộ đa nền tảng

- Đã mở lại workflow GitHub Actions tại `.github/workflows/build-ios.yml` (chạy thủ công bằng `workflow_dispatch`).
- **BẮT BUỘC đồng bộ Android + iOS (Dual-Platform Parity):** Mọi phiên **thêm chức năng mới, sửa bug logic/UI, hoặc thay đổi API/DTO/Auth** đều phải rà soát và cập nhật **đồng thời** cả `SoulLinkAndroid/` lẫn `SoulLinkIOS/` (cùng `backend-rust/` / `rust-core/` nếu liên quan), trừ khi người dùng chỉ định rõ chỉ làm trên 1 nền tảng. Nếu 1 nền tảng chưa có màn hình/route tương ứng, phải nêu rõ trong báo cáo.
- Khi sửa code trong `SoulLinkIOS/`, tuân thủ nghiêm ngặt quy tắc bảo vệ type-check SwiftUI tại mục 7.
- Luôn giữ `SOULLINK_HMAC_SECRET` trên GitHub Actions Secrets khớp với `.env` ở root workspace.

---

## 1. UI & Navigation Locks (STRICT)

### DO

- Keep **5 tabs only** in `LiquidFloatingNavBar` (`MainNavTabs`).
- Place every new feature (couple milestones, widgets, group chat, search, QR, CCCD verification, security/PIN, settings, notifications, etc.) as a **sub-screen, card, BottomSheet, or dialog** under its parent tab below.
- Use nested navigation routes and hide the bottom bar inside deep detail screens when full viewport space is needed.
- Preserve the existing **pure OLED Dark Mode / Light Mode** theme tokens and current navigation layout.

### DON'T

- **NEVER** add, remove, reorder, or restructure tabs in the bottom navigation bar.
- **NEVER** promote secondary features, settings shortcuts, or new modules to the top-level nav bar.
- **NEVER** reintroduce unwanted translucent/liquid-glass blur regressions if a screen has already been migrated to clean flat OLED styling.

### Baseline Navigation Map (Locked)

- Source: `SoulLinkAndroid/app/src/main/java/com/soullink/android/ui/SoulLinkApp.kt` (`MainNavTabs`)
- Component: `SoulLinkAndroid/app/src/main/java/com/soullink/android/ui/theme/glass/LiquidGlassComponents.kt` (`LiquidFloatingNavBar`)

| Index | Label | Icon | Root Composable | Allowed Sub-features |
| :---: | :--- | :--- | :--- | :--- |
| **0** | **Trang chủ** | `Icons.Outlined.Home` | `FeedTabContent` | Feed, posts, interactions, comments, community groups (`GroupDetailScreen`), feed notifications (`FeedTab.kt` đã tách các file con cùng package `com.soullink.android.ui.components`) |
| **1** | **Video** | `Icons.Outlined.SmartDisplay` | Video / Reels Feed | Full-screen vertical video feed, playback & interactions |
| **2** | **Moment** | `Icons.Outlined.PhotoCamera` | Moment / Stories Camera | Couple/friend moments, camera & media capture |
| **3** | **Tin nhắn** | `Icons.AutoMirrored.Outlined.Chat` | `MessagesScreen` | Unified 1-1 & group chat (Messenger style), media/filter sending, chat rooms (`rust-core/src/domain/chat/` đã tách module) |
| **4** | **Hồ sơ** | `Icons.Outlined.Person` | `ProfileTabContent` | Profile, personal QR, CCCD verification, security/PIN, app settings, Light/Dark theme, notifications |

> **Architecture Notes:** `rust-core/src/domain/chat/` has been split into modular files (`mod.rs`, `models.rs`, `crypto.rs`, `db.rs`, `helpers.rs`, `sync.rs`, `tests.rs`), `FeedTab.kt` has been split into sibling files under `com.soullink.android.ui.components`, and Android release signing uses `enableV1Signing = false`.

---

## 2. Auth, Session & Data Sync Rules (Anti-Login-Loop)

### Session & `SessionExpired` Isolation

- **DO** trigger `CoreEvent.SessionExpired` / reset `stage = "AUTH"` **only** when:
  1. The user explicitly taps **Logout**, OR
  2. `/api/v1/auth/refresh` (or primary session check) confirms the token is permanently expired/revoked.
- **DON'T** emit `SessionExpired` or kick the user to `AuthScreen` on HTTP `401` errors from ordinary data APIs (Feed, Profile, Bookmarks, Comments, Music, Realtime, etc.).

### Post-Login Grace Window

- **DO** ignore/debounce any `SessionExpired` events originating from stale in-flight requests for at least **5 seconds** immediately after `engine.login()` succeeds and updates `access_token`.
- **DON'T** trigger concurrent token refresh calls or allow race conditions that overwrite a freshly issued token.

### Cross-Layer DTO Sync

- **DO** update `backend-rust`, `shared-types`, and `SoulLinkAndroid/rust-core` **in lockstep** whenever modifying `UserProfile`, `AuthResponse`, login `username` (auth-only) vs public `@handle`, or any shared JSON field.
- **DON'T** ship asymmetric field changes that cause silent JSON parse failures post-login.

---

## 3. Build, Release & Device Freeze Policy

Follow `.agent/skills/multi-version-compatibility/SKILL.md`:

- **Phase 1 — Default (Device Freeze):**
  - **NEVER** auto-build APKs, push apps via `adb install`, or enable Force Update without an explicit user command.
  - All Backend/DB changes **must remain 100% backward compatible** with currently installed APKs.
- **Phase 2 — Release (Explicit Command Only):**
  - Run clean debug build and deploy to eligible connected device, verify SHA-256, and clean old backup APKs as instructed in the skill.
- **Platform Version Separation (Legacy iOS Protection):**
  - Backend checks `X-Platform` (`android` / `ios`, fallback via `X-Device-Id` prefix `ios-` / `User-Agent`).
  - **NEVER** raise `MIN_SUPPORTED_VERSION_IOS` or set `IOS_ENFORCE_FORCE_UPDATE=true` when bumping Android `versionCode`, unless the user explicitly requests an iOS update.

---

## 4. Safe-Guard Rules (Data & System Protection)

Follow `.agent/skills/safe-guard/SKILL.md`:

- **NEVER** run `docker compose down -v`, delete Docker volumes/databases/media/`.env`, execute `rm -rf`, or run `git reset --hard` without explicit user confirmation.
- **ALWAYS** create a Git commit checkpoint before large refactors.

---

## 5. Verification Gate (Before Reporting Done)

Before finishing any task, verify:

1. Bottom navigation still has the exact 5 locked tabs in `MainNavTabs`.
2. Any modified Auth/DTO fields match across `backend-rust` ↔ `shared-types` ↔ `rust-core`.
3. If Auth, token, WebSocket, or `MainHomeScreen` routing was touched: successful login lands cleanly on `MainHomeScreen` with no redirect loop back to `AuthScreen`.
4. No unauthorized APK build, `adb install`, or destructive shell command was executed.
5. Follow `.agent/skills/build-optimization-and-guidance/SKILL.md`: avoid unnecessary release/clean builds, check only the modified layer, and **always end code-edit replies** with either:
   - `👉 Lệnh khuyên dùng: Chạy nhanh bản Debug (Chay-Nhanh-UI.bat hoặc nút Run Debug trong Android Studio) — KHÔNG cần build lại Rust hay Release.` (Kotlin/Compose-only edits), or
   - `⚠️ BẮT BUỘC build Full: Chạy release-new-version.ps1 / DongGoi-APK.bat vì đã sửa [reason].` (changes in `rust-core`/UniFFI/`AndroidManifest.xml`/new Gradle dep/`SOULLINK_HMAC_SECRET`/keystore/explicit Release).

---

## 6. Branding & Naming Policy (STRICT)

- **Tên thương hiệu duy nhất được phép dùng:** **`Meyin`**.
- **Tên cũ BỊ CẤM dùng khi viết mới:** `Soul-Link`, `SoulLink`, `soullink`, `DoffZuck`, `DoZ`.
- **Quy tắc khi code / sửa code mới:**
  1. **UI, `strings.xml`, text hiển thị, thông báo, log tag, thread name, WakeLock tag, comment, tên biến/hàm/class/file mới:** BẮT BUỘC dùng **`Meyin`** (hoặc `meyin` theo đúng convention ngôn ngữ). TUYỆT ĐỐI KHÔNG tự viết thêm tên cũ (`SoulLink`, `Soul-Link`, `DoffZuck`, `DoZ`).
  2. **Legacy identifiers (GIỮ NGUYÊN để không gãy tương thích):** `package com.soullink.android`, scheme `soullink://`, prefs `soullink_call_permissions`, tên thư mục/module `SoulLinkAndroid`, `soullink_core`, `SoulLinkIOS`, `SOULLINK_HMAC_SECRET`, v.v. Chỉ được *import/gọi lại* để tương thích, **cấm** dùng tên cũ làm mẫu để đẻ thêm file, class, endpoint, log tag hay text UI mới.
  3. **Trước khi hoàn tất task:** Tự rà lại toàn bộ phần diff vừa viết xem có vô tình lọt `soullink`, `soul-link`, `doffzuck`, `doz` nào ở UI text, log, hoặc tên mới tạo không; nếu có phải sửa ngay sang `Meyin` rồi mới báo xong.

---

## 7. iOS SwiftUI Type-Check Protection (CI Release Build)

Vì project phát triển trên Windows và build iOS Release (`-O -whole-module-optimization`) qua GitHub Actions (không có Xcode báo lỗi real-time), khi tạo hoặc sửa code trong `SoulLinkIOS/`:

- **DO** giữ `var body: some View` ngắn gọn (mục tiêu ≤ 60–80 dòng, trần cứng ≤ 120 dòng). Nếu dài hơn, tách thành các `@ViewBuilder private var ...: some View` / `private func ...(...) -> some View` hoặc struct con riêng.
- **DO** giới hạn mỗi chuỗi modifier (`.sheet`, `.fullScreenCover`, `.alert`, `.confirmationDialog`, `.navigationDestination`, `.onChange`, `.task`, `.refreshable`, `.fileImporter`) ở **tối đa 5–6 modifier liên tiếp**. Khi có nhiều modifier, gom vào các helper `@MainActor private func attach...<Content: View>(to content: Content) -> some View` và nối tuần tự bằng các biến `let` trong `body` (tạo ranh giới kiểu mờ `some View` để Swift constraint solver reset hoàn toàn).
- **DO** tách toàn bộ logic dài (khởi tạo model nhiều tham số như `UserProfileRecord(...)`/`FeedPostRecord(...)`, khối `Task { ... }`, `Binding(get:set:)`, `.onChange` nhiều bước) ra `private func` / `private var` riêng; KHÔNG nhét trực tiếp vào closure của `.sheet`/`.alert`/`.onChange`.
- **DO** gắn `@MainActor` cho helper view/callback truy cập `@StateObject` / `ObservableObject` `@MainActor` (như `ProfileViewModel`) và dùng `Text(verbatim:)` khi hiển thị biến `String` động trong `.alert` / `Text`.
- **DO** kiểm tra kích thước `body` và số modifier chuỗi trên `SoulLinkIOS/Sources/` sau các đợt chỉnh sửa lớn; không để `body` vượt 120 dòng lọt lên GitHub Actions.
- **DON'T** nhét trực tiếp nhiều `Button`, `if/else`, `.alert`, `.sheet`, `.confirmationDialog` hoặc logic khởi tạo model dài vào trong `var body: some View`, tránh gây lỗi `the compiler is unable to type-check this expression in reasonable time`.
