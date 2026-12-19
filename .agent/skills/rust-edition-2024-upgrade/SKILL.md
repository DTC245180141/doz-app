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

3. **Kiểm tra import & scope khi nâng cấp handler/module:**
   - Đảm bảo import đầy đủ `use serde::{Deserialize, Serialize};` khi struct dùng `#[derive(Serialize, Deserialize)]`.
   - Kiểm tra lại các biến rút trích từ request/header (như `client_ip`, `platform` trong các handler Axum) để không bị mất scope hoặc sai chữ ký sau khi tái cấu trúc nhánh `if let` / `let` chains.

4. **Kiểm chứng biên dịch & lint:**
   - Chạy `cargo check` và `cargo clippy -- -D warnings` trên crate vừa sửa, xử lý triệt để mọi lỗi/cảnh báo trước khi báo cáo.
