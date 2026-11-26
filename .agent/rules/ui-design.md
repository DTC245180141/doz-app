# UI DESIGN & COMPONENT STANDARDS (SOUL-LINK CLIENT)

## 1. TECH STACK & ARCHITECTURE
- **Framework & Runtime:** React 19 + TypeScript (strict mode) + Vite.
- **Styling:** Tailwind CSS (v4) với zero-runtime CSS, tối ưu không tải thư viện UI nặng (Không dùng MUI, AntD, Framer Motion).
- **Component Pattern:** Cấu trúc theo triết lý **shadcn/ui**:
  - Tiện ích kết hợp class: `cn()` tại `@/lib/utils` (kết hợp `clsx` + `tailwind-merge`).
  - Hỗ trợ biến thể component với `class-variance-authority` (cva).
  - Tách bạch components theo từng file độc lập tại `src/components/ui/` khi cần tái sử dụng.
- **Iconography:** `lucide-react` làm thư viện icon tiêu chuẩn duy nhất (kích thước icon chuẩn: `w-4 h-4` cho nút nhỏ, `w-5 h-5` cho navigation/actions, `w-6 h-6` cho tiêu đề/header).

---

## 2. PHONG CÁCH THIẾT KẾ (DESIGN SYSTEM & THEMING)
Toàn bộ giao diện tuân thủ bảng màu **Dark Mode Hiện Đại**:
- **Backgrounds:**
  - Nền tối sâu tổng thể: `#090d16` hoặc `bg-slate-950` / `#0f172a` (`bg-slate-900`).
  - Nền container / Card con: `#111827` (`bg-slate-900/80` hoặc `bg-slate-800/40`), có độ tương phản rõ với nền gốc.
- **Borders & Dividers:**
  - Viền mảnh, tinh tế: `border border-slate-800` hoặc `border-slate-800/60`.
  - Tuyệt đối không dùng viền quá sáng gây gắt mắt trong nền tối.
- **Border Radius:**
  - Card & Container chính: `rounded-2xl` hoặc `rounded-3xl` cho modal/bottom sheets.
  - Buttons / Inputs: `rounded-xl` hoặc `rounded-full` tùy ngữ cảnh action.
- **Theme Accents theo Module:**
  - **Tab Tình Yêu (Couple Mode):** Điểm nhấn màu hồng/đỏ (`rose-500`, `pink-500`, `red-500`), tạo cảm giác ấm áp, lãng mạn.
  - **Chat E2EE & Hệ Thống:** Điểm nhấn màu xanh dương / tím sapphire (`indigo-500`, `violet-500`, `blue-500`, `cyan-400`), tạo phong cách bảo mật công nghệ cao, tin cậy.
  - **Feed Mạng Xã Hội:** Tông màu trung tính, hỗ trợ reaction nổi bật.
- **Tối Ưu Hiệu Năng 60 FPS (Hardware Budget):**
  - Giữ DOM phẳng, tránh lồng ghép quá nhiều `div` rườm rà.
  - Tận dụng quy tắc `data-perf-tier="LOW_END"` sẵn có trong `index.css` (bỏ blur/animation nặng trên thiết bị yếu).

---

## 3. RESPONSIVE & MOBILE-FIRST
- **Mobile-first UI:**
  - Thiết kế ưu tiên hàng đầu cho màn hình dọc điện thoại Android (tỉ lệ 9:19.5, 9:20), sau đó co giãn thích ứng với cửa sổ ngang giả lập máy tính để bàn.
  - Luôn có container giới hạn chiều rộng chuẩn mobile (`max-w-md mx-auto` hoặc tương đương) nếu hiển thị trên khung nhìn lớn.
- **Touch Target & Padding:**
  - Kích thước vùng chạm cảm ứng tối thiểu đạt chuẩn ngón tay: `min-h-[44px]` và `min-w-[44px]`.
  - Khoảng cách padding màn hình chuẩn: `px-4 py-3` hoặc `p-4`, đảm bảo không bị sát viền màn hình cong/tai thỏ.
  - Thanh Bottom Navigation phải cố định ở dưới cùng (`fixed bottom-0 left-0 right-0`), có đệm `pb-[env(safe-area-inset-bottom)]`.

---

## 4. QUY TRÌNH TỰ KIỂM TRA (VERIFICATION WORKFLOW)
Mọi thay đổi giao diện phải tuân thủ nghiêm ngặt chu trình sau trước khi bàn giao:
1. **Kiểm tra TypeScript & Build:**
   - Chạy lệnh kiểm tra trong thư mục `client-tauri`:
     ```powershell
     npm run build
     ```
   - Đảm bảo `tsc` và `vite build` thoát với mã `0`, không có lỗi Type hay Warning phá vỡ build.
2. **Kiểm tra trực quan bằng Dev Server & Browser Agent:**
   - Khởi chạy dev server (nếu chưa chạy) trên cổng `5173`.
   - Sử dụng subagent trình duyệt (Browser Agent) mở preview URL (`http://localhost:5173/`).
   - Kiểm tra trực quan layout:
     - Xác nhận không có phần tử bị tràn ngang (horizontal overflow/scroll ngoài ý muốn).
     - Kiểm tra khoảng cách lề, kích thước font chữ, độ tương phản text trên nền tối.
     - Kiểm tra khả năng hiển thị của Bottom Navigation và các nút thao tác chính.
   - Tự động căn chỉnh ngay nếu phát hiện lệch khung hoặc lỗi hiển thị.
