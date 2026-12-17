<p align="center">
  <img src="docs/images/banner.png" alt="PicPDF Banner" width="100%" />
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android API 24+" />
  <img src="https://img.shields.io/badge/Language-Java%2011-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 11" />
  <img src="https://img.shields.io/badge/UI-Material%203%20(Light%2FDark)-1565C0?style=flat-square" alt="Material 3" />
  <img src="https://img.shields.io/badge/Architecture-MVVM%20%2B%20Navigation-5C6BC0?style=flat-square" alt="MVVM" />
  <img src="https://img.shields.io/badge/Privacy-100%25%20Offline-2E7D32?style=flat-square" alt="100% Offline" />
</p>

# PicPDF — Chuyển đổi ảnh & Quét tài liệu sang PDF

**PicPDF** là ứng dụng Android thuần **Java** giúp chuyển nhiều ảnh hoặc quét tài liệu giấy thành file PDF ngay trên điện thoại — **100% cục bộ (offline)**, không dùng máy chủ, không đóng dấu watermark và không cần xin quyền bộ nhớ hay camera rườm rà.

---

## Giao diện & Luồng sử dụng

### 1. Luồng chuyển đổi Ảnh & Tài liệu sang PDF (Home → Editor → Result)
<p align="center">
  <img src="docs/images/screens_preview.png" alt="PicPDF Modern Material 3 Workflow" width="100%" />
</p>

### 2. Trợ lý AI Gemini (Đính kèm ảnh + Markdown & Copy Code) & Nén PDF tối đa X MB
<p align="center">
  <img src="docs/images/ai_chat_preview.png" alt="PicPDF AI Chat and Compress PDF" width="90%" />
</p>

---

## Tính năng nổi bật

- **Chọn nhiều ảnh không cần quyền bộ nhớ:** Tích hợp Android **Photo Picker** (`ActivityResultContracts.PickMultipleVisualMedia`).
- **Quét tài liệu thông minh:** Tích hợp **ML Kit Document Scanner** (`GmsDocumentScanning`) hỗ trợ quét nhiều trang, tự động nhận diện & căn chỉnh viền, xoay ảnh và áp bộ lọc màu/đen trắng.
- **Chỉnh sửa trực quan trước khi xuất:**
  - Hiển thị lưới thumbnail nhẹ với **Glide** (`override()` giới hạn bộ nhớ tránh `OutOfMemoryError`).
  - Nhấn giữ và **kéo thả đổi thứ tự trang** bằng `ItemTouchHelper` + `ListAdapter` (`DiffUtil`).
  - Xoay từng trang 90°, xóa trang hoặc chọn thêm ảnh.
- **Xuất PDF cục bộ bằng `PdfDocument`:**
  - Tùy chọn khổ giấy (**A4**, **Letter**, **Vừa theo ảnh**), hướng trang (**Dọc / Ngang / Tự động**), lề (**Không lề / Nhỏ / Vừa**) và chất lượng ảnh (**Thấp / Vừa / Cao**).
  - Tự động đọc hướng **EXIF**, áp dụng góc xoay bằng `Matrix`, căn giữa giữ đúng tỷ lệ và `bitmap.recycle()` ngay sau mỗi trang.
  - Chạy nền trên `ExecutorService`, lưu file qua **MediaStore** (`Downloads/PicPDF` trên Android 10+) và thư mục tương thích trên Android 7–9.
- **Nén PDF tối đa X MB:** Thuật toán lặp giảm dần độ phân giải và chất lượng JPEG qua `PdfCompressor` + giao diện `CompressPdfBottomSheet` (có thanh tiến độ & hỗ trợ hủy).
- **Màn hình kết quả đầy đủ:** Xem trước trang đầu bằng `PdfRenderer` trên luồng nền, **Mở** (`ACTION_VIEW`), **Chia sẻ** (`ACTION_SEND` + `FileProvider`), **Đổi tên** (`MaterialAlertDialogBuilder`) và **Tạo PDF mới**.
- **Trợ lý AI Gemini (hỗ trợ văn bản, hình ảnh & Markdown):** Tích hợp `ChatFragment` dùng Gemini API (`gemini-3.5-flash-lite`) cho phép hỏi đáp nhiều lượt, đính kèm ảnh để AI phân tích, gợi ý câu hỏi nhanh và **render Markdown đẹp** (tiêu đề, danh sách, in đậm/nghiêng, **khung code tối màu có nút Sao chép**); API key được đọc an toàn từ `local.properties` (không lưu trong Git).
- **Giao diện Material 3 hiện đại & Đa ngôn ngữ:** Thiết kế Hero Gradient + lưới Bento, nút Pill bo tròn, hỗ trợ **Sáng / Tối** (`values` & `values-night`), hỗ trợ **Tiếng Việt** (`values-vi`) và **Tiếng Anh** (`values`).

---

## Công nghệ & Kiến trúc

| Thành phần | Công nghệ sử dụng |
|---|---|
| Ngôn ngữ | Java 11 (không dùng Kotlin) |
| Kiến trúc | MVVM (`AndroidViewModel` + `LiveData`), Single-Activity + Navigation Component |
| Giao diện | XML Layout, Material Components (Material 3), ViewBinding |
| Xử lý ảnh & PDF | `android.graphics.pdf.PdfDocument`, `PdfRenderer`, `ExifInterface`, Glide 4.16 |
| Quét tài liệu | Google ML Kit Document Scanner (`play-services-mlkit-document-scanner:16.0.0`) |
| Xử lý nền | `ExecutorService` + `Handler(Looper.getMainLooper())` (không dùng `AsyncTask`) |
| Tương thích | `minSdk 24` (Android 7.0) → `targetSdk 37` |

---

## Cấu trúc dự án

```text
app/src/main/java/com/example/picpdf
├── MainActivity.java                      # Single-Activity quản lý MaterialToolbar & NavHostFragment
├── data/model
│   ├── PageItem.java                      # Model bất biến của từng trang ảnh (id, uri, rotation)
│   ├── PdfOptions.java                    # Cấu hình khổ giấy, hướng, lề, chất lượng xuất PDF
│   └── PdfResult.java                     # Thông tin file PDF kết quả (Uri, tên, số trang, dung lượng)
├── ui
│   ├── home/HomeFragment.java             # Chọn ảnh (Photo Picker) & Quét tài liệu (ML Kit)
│   ├── editor
│   │   ├── EditorFragment.java            # Lưới ảnh, kéo thả sắp xếp, xoay, xóa & xuất PDF
│   │   ├── EditorViewModel.java           # Quản lý danh sách ảnh & trạng thái xuất PDF
│   │   └── PageAdapter.java               # ListAdapter + DiffUtil + Glide thumbnail nhẹ
│   └── result
│       ├── ResultFragment.java            # Preview PdfRenderer, Mở, Chia sẻ, Đổi tên, Nén PDF
│       └── CompressPdfBottomSheet.java    # BottomSheet nhập dung lượng mục tiêu (MB)
└── utils
    ├── PdfExporter.java                   # Tạo PDF từng trang trên ExecutorService + MediaStore
    ├── PdfCompressor.java                 # Nén PDF tối đa X MB (tối đa 7 vòng giảm dần)
    ├── PdfException.java                  # Chuẩn hóa lỗi (ảnh hỏng, hết dung lượng, quyền, OOM)
    └── RotateTransformation.java          # Glide BitmapTransformation xoay thumbnail mượt
```

---

## Cài đặt & Chạy dự án

1. **Clone repository:**
   ```bash
   git clone https://github.com/anton-hoang/PicPDF.git
   ```
2. Mở thư mục `PicPDF` bằng **Android Studio** (JDK 11+).
3. Thêm Gemini API key của bạn vào file `local.properties` (file này đã được `.gitignore` ẩn khỏi Git):
   ```properties
   GEMINI_API_KEY=your_gemini_api_key_here
   ```
4. Nhấn **Sync Project with Gradle Files** để tải các thư viện và sinh `BuildConfig.GEMINI_API_KEY`.
5. Chọn thiết bị Android (API 24+) hoặc máy ảo có Google Play Services rồi nhấn **Run ▶**.

### Xuất file APK để cài đặt cho nhiều người dùng
1. Trong Android Studio: **Build → Generate Signed App Bundle / APK… → APK**.
2. Chọn hoặc tạo mới file khóa `.jks`, chọn biến thể **release** → **Create**.
3. Lấy file `app/release/app-release.apk` để chia sẻ và cài đặt trên các thiết bị Android.

---

## Giấy phép

Dự án được phát triển phục vụ học tập và sử dụng cá nhân. Bạn có thể tự do tùy biến và mở rộng cho nhu cầu của mình.
