# LiteBoard v1.8 — Chống mất chữ khi gõ nhanh · Kho ~18.000 từ nén GZIP · Dán nhanh ảnh & chữ trên thanh công cụ

## Đột phá ở bản v1.8

- **Khắc phục triệt để lỗi mất chữ khi gõ nhanh:**
  - Chỉ dùng `beginBatchEdit()` / `deleteSurroundingText()` khi Telex/VNI thực sự biến đổi dấu; mọi ký tự bình thường đều gọi `commitText()` trực tiếp (giảm ~75% xung đột IPC với Zalo/Chrome/Facebook).
  - Đưa toàn bộ tính toán gợi ý & `SmartCorrector` sang luồng nền (`ExecutorService`) để luồng gõ phím luôn phản hồi tức thì 0 ms.
- **Kho từ vựng khổng lồ nén GZIP (`res/raw/vi_dict.gz`):** Nạp hơn **18.000 từ & âm tiết tiếng Việt + tiếng Anh**, nén GZIP gọn nhẹ chỉ khoảng ~45 KB trong APK.
- **Thanh dán nhanh Ảnh & Văn bản vừa sao chép (giống Gboard):** Ngay sau khi bạn copy ảnh hoặc chữ (mã OTP, link, đoạn văn...), thanh công cụ tự động hiện chip dán nhanh 1 chạm (kèm nút `✕` ẩn nhanh). Ảnh sao chép được dán trực tiếp vào ứng dụng nhắn tin qua `InputConnection.commitContent`.
