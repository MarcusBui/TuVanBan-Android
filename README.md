# Tủ văn bản – bản Android (Kotlin + Jetpack Compose)

Ứng dụng Android native, dùng chung **định dạng dữ liệu / sao lưu** với bản máy tính (Rust) và bản HTML cũ:
sao lưu ZIP/JSON ở máy này rồi khôi phục ở máy kia và ngược lại.

## Chức năng
- Danh sách văn bản: tìm kiếm, lọc theo loại / lĩnh vực / cơ quan / năm, đánh dấu Quan trọng ★ và Thường dùng
- Thêm – sửa – xóa (vào Thùng rác, khôi phục, xóa vĩnh viễn), cảnh báo trùng số/ký hiệu
- File đính kèm (chọn từ bộ nhớ/Drive…): **Xem toàn văn** mở bằng ứng dụng mặc định của điện thoại; Lưu về máy; Chia sẻ
- Liên kết giữa các văn bản, Danh mục loại & lĩnh vực
- Sao lưu ZIP (kèm file) / JSON, khôi phục (gộp hoặc ghi đè)
- Kích hoạt bản quyền (cùng keygen với bản máy tính)

- **Tự nhận diện (OCR) khi thêm file**: chọn file đính kèm, ứng dụng tự điền số/ký hiệu, loại, trích yếu, cơ quan ban hành, ngày, chức vụ, người ký.
  - DOCX / TXT: đọc thẳng. Ảnh (PNG/JPG) và PDF (kể cả bản scan): OCR bằng Google ML Kit chạy **offline trên máy** (PDF chỉ OCR trang đầu và trang cuối).
  - Chỉ điền vào ô còn trống; nút "Nhận diện lại từ file (ghi đè)" để điền đè. Kết quả chỉ là gợi ý, luôn kiểm tra trước khi lưu.
  - Mô hình Latin của ML Kit nhận chữ tiếng Việt khá tốt nhưng ảnh mờ/nghiêng có thể sai dấu; văn bản bố cục lạ có thể thiếu thông tin.
  - Bộ tách thông tin có kiểm thử: chạy `gradle test` (hoặc chuột phải `DocParserTest` > Run trong Android Studio).

Chưa có: tìm kiếm nâng cao theo khoảng ngày (tạm dùng bộ lọc năm).

## Build
1. Cài **Android Studio** (bản mới, có JDK 17). Mở thư mục này (File > Open) → chờ Gradle Sync (cần Internet lần đầu).
2. Chạy thử trên máy ảo/điện thoại bằng nút ▶, hoặc **Build > Build APK(s)** → `app/build/outputs/apk/debug/app-debug.apk`.
3. Cài APK vào điện thoại (bật "Cài từ nguồn không rõ").
Không muốn cài Android Studio: đẩy thư mục lên GitHub, workflow `android-apk` sẽ build APK để tải ở mục Artifacts.

## Bản quyền – quan trọng
- Mở `app/src/main/java/vn/tuvanban/License.kt`, thay `PUBLIC_KEY_HEX` bằng nội dung file `keys/public.key` **của bạn** (cùng cặp khóa với bản máy tính). Giá trị hiện tại chỉ là khóa mẫu.
- Mã máy trên Android tính từ Android ID của thiết bị, có dạng `XXXXX-XXXXX` như bản máy tính. Khách mở app → thấy Mã máy → gửi cho bạn → bạn tạo khóa bằng keygen trên máy tính (dán Mã máy vào ô "Mã máy khách") → khách dán khóa vào để kích hoạt.
- Cài lại ứng dụng hoặc khôi phục cài đặt gốc có thể làm đổi Android ID → cần cấp khóa mới.

## Dữ liệu
Lưu trong bộ nhớ riêng của ứng dụng (`data.json`, thư mục `files/`). **Gỡ ứng dụng sẽ mất dữ liệu** – hãy sao lưu định kỳ ở mục Khác > Sao lưu / Khôi phục.
