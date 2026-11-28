---
name: rust-edition-2024-upgrade
description: Quy trình nâng cấp crate Rust lên Edition 2024 (tương thích let chains, unsafe attributes, FFI) và kiểm tra biên dịch 0 errors.
---

# Rust Edition 2024 Upgrade & Verification

Áp dụng khi nâng cấp crate trong workspace (`backend-rust`, `shared-types`, `SoulLinkAndroid/rust-core`) lên Rust Edition 2024 hoặc xử lý lỗi tương thích Edition/scope:

1. **Nâng cấp `Cargo.toml`:**
   - Đổi `edition = "2021"` thành `edition = "2024"` trong `Cargo.toml` của crate mục tiêu và các crate phụ thuộc nội bộ liên quan (ví dụ `shared-types/Cargo.toml`).

2. **Chuẩn hóa cú pháp & thuộc tính Rust 2024:**
   - **FFI / Unsafe attributes:** Nếu có `#[no_mangle]` hoặc `extern "C"`, cập nhật sang `#[unsafe(no_mangle)]` và `unsafe extern "C"` theo cảnh báo/yêu cầu của Edition 2024.
   - **Let chains:** Edition 2024 hỗ trợ gốc `if let ... && let ...` và `if let ... && ...`, không cần tách lồng nhau nếu crate đã ở `edition = "2024"`.

3. **Kiểm tra import & biến scope thường gặp trong handler (`auth.rs`):**
   - Đảm bảo import `use serde::{Deserialize, Serialize};` khi struct dùng `#[derive(Serialize, Deserialize)]`.
   - Trong các handler Axum (`register`, `login`, `refresh`), đối chiếu chữ ký để lấy đủ `client_ip` (`extract_client_ip(&headers, connect_info.as_ref().map(|Extension(ci)| ci))`) và `platform` (`detect_client_platform(&headers).as_str()`) trước khi gọi `resolve_device_model`, `upsert_device_activity`, `upsert_user_session`.

4. **Kiểm chứng biên dịch:**
   - Chạy `cargo check` trên crate vừa sửa và xử lý triệt để mọi lỗi/cảnh báo trước khi báo cáo.
