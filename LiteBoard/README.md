# LiteBoard v1.1 — Bàn phím Android siêu nhẹ (Kotlin thuần)

**LiteBoard** là bàn phím Android (IME) viết hoàn toàn bằng **Kotlin + Android SDK thuần** (không dùng Compose, Material hay AppCompat), vẽ phím trực tiếp bằng `Canvas`, không xin quyền Internet và bật nén mã R8 để cho ra file `.apk` cực nhẹ.

## Điểm mới ở bản v1.1

- **Theme độc quyền "LiteBoard Signature":** Nền obsidian chuyển sắc tinh tế, viền phím mảnh ánh ngọc lam, phím Enter chuyển sắc Mint–Cobalt và thanh phát sáng đặc trưng trên phím Space.
- **Ảnh nền cá nhân từ thư viện ảnh:** Chọn bất kỳ ảnh nào trên máy làm nền bàn phím, tự động nén gọn trong bộ nhớ cục bộ và có thanh chỉnh độ tối lớp phủ (20%–85%) để chữ luôn rõ nét.
- **Bảng phím tắt chỉnh sửa văn bản (`✂`):** Điều hướng 4 chiều (Trái/Phải/Lên/Xuống), nhảy Đầu/Cuối dòng, chế độ bôi đen (**Chọn**), cùng các nút 1 chạm **Chọn tất cả**, **Cắt**, **Sao chép**, **Dán** và **Hoàn tác (Undo)**.
- **Từ điển tiếng Việt mở rộng & Gợi ý từ tiếp theo (Next-Word):** Tích hợp hơn 450 từ phổ biến Việt–Anh cùng gợi ý cụm từ tiếng Việt thông minh ngay sau khi bấm dấu cách (như *cảm → ơn*, *thời → gian*, *công → việc*...) và tự học từ mới bạn hay gõ.

## Tính năng cốt lõi

- **Gõ tiếng Việt Telex / VNI** và chuyển nhanh sang **EN**.
- **Cử chỉ vuốt:** Vuốt trái/phải trên Space để dời con trỏ, vuốt trái trên Backspace để xóa cả từ, nhấn giữ phím để nhập nhanh số/ký tự phụ.
- **Tiện ích đầy đủ:** Hàng số riêng, Emoji Picker (Unicode thuần), Clipboard Manager (lưu lịch sử, ghim & dán 1 chạm), Chế độ một tay trái/phải.
- **Tùy biến sâu:** 7 theme (gồm LiteBoard Signature & AMOLED đen tuyền), đổi màu nhấn, ảnh nền tùy chỉnh, chỉnh chiều cao 80%–130%, viền phím, popup, độ rung và âm thanh.

## Cách tạo file `.apk` nhanh nhất (không cần cài Android Studio)

1. Giải nén file `LiteBoard-Android-IME.zip`.
2. Tạo một kho lưu trữ (Repository) mới trên [GitHub](https://github.com) và tải toàn bộ thư mục `LiteBoard` lên (giữ nguyên thư mục ẩn `.github/workflows/build-apk.yml`).
3. Vào tab **Actions** trên GitHub → chọn workflow **Build LiteBoard APK** → chờ 1–2 phút.
4. Tải gói **LiteBoard-Release-APK** ở mục **Artifacts**, giải nén lấy file `.apk` và cài lên điện thoại.

## Cách build bằng Android Studio

Mở thư mục `LiteBoard` bằng **Android Studio** (JDK 17+) → **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
