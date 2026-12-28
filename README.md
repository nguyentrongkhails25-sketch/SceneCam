# SceneCam (Android)

Ứng dụng camera nhận diện cảnh bằng AI ngay trên máy (không cần internet), lấy cảm hứng từ video "Pearl Camera".

## Tính năng
- Xem trước 4:3, khung ngắm 4 góc bo tròn, lưới 1/3, tâm ngắm
- Nhận diện vật thể thời gian thực bằng ML Kit Image Labeling → nhãn như `WAVY SKYSCRAPER 72%`
- Tự viết caption kiểu điện ảnh theo vật thể + độ sáng khung hình ("The rippled tower glows in bright daylight"). Chạm vào thẻ caption để sao chép
- Zoom .5 / 1 / 2× / 4 / 8 (tự ẩn mức máy không hỗ trợ), pinch-zoom, chạm để lấy nét
- Chế độ PHOTO / BURST (5 ảnh liên tiếp), flash, đổi camera trước/sau
- Ảnh lưu vào `Pictures/SceneCam`, có ảnh thu nhỏ ảnh vừa chụp

## Cách chạy
1. Cài Android Studio (bản mới, Koala trở lên).
2. `File > Open` và chọn thư mục `SceneCam`. Đợi Gradle sync xong (cần internet lần đầu).
3. Cắm điện thoại Android (bật USB debugging) hoặc dùng emulator, bấm Run.
4. Muốn ra file APK: `Build > Build Bundle(s) / APK(s) > Build APK(s)`.

## Lấy file APK không cần Android Studio
1. Tạo repo mới trên GitHub, tải toàn bộ nội dung thư mục `SceneCam` lên (kể cả thư mục `.github`).
2. Vào tab **Actions**, chọn workflow **Build APK** (tự chạy sau khi push, hoặc bấm *Run workflow*).
3. Khoảng 3 đến 5 phút sau, mở lần chạy đó, tải `SceneCam-debug-apk` ở mục **Artifacts**, giải nén ra `app-debug.apk`.
4. Chép sang điện thoại, bật "Cài đặt ứng dụng không rõ nguồn gốc" cho trình duyệt hoặc trình quản lý file, rồi mở file để cài.

## Cấu trúc
- `MainActivity.kt`: CameraX (preview, chụp, phân tích ảnh), ML Kit, zoom, burst
- `SceneNarrator.kt`: ghép nhãn + độ sáng thành tiêu đề và caption
- `ViewfinderOverlay.kt`: vẽ khung ngắm
- `res/layout/activity_main.xml`: giao diện

## Mở rộng
- Muốn caption hay hơn: thay `SceneNarrator` bằng lời gọi một API LLM (gửi nhãn hoặc ảnh).
- Muốn nhận diện chi tiết hơn: đổi sang ML Kit Object Detection hoặc mô hình TFLite riêng.
