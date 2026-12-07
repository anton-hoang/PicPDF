package com.example.picpdf.utils;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.exifinterface.media.ExifInterface;

import com.example.picpdf.data.model.PageItem;
import com.example.picpdf.data.model.PdfOptions;
import com.example.picpdf.data.model.PdfResult;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lớp xử lý tạo file PDF cục bộ bằng android.graphics.pdf.PdfDocument.
 * - Chạy trên ExecutorService (luồng nền) và gửi callback về Main Thread qua Handler.
 * - Xử lý từng trang một, giảm kích thước + nén JPEG theo chất lượng chọn và recycle() ngay sau khi vẽ
 *   để tránh tràn bộ nhớ (OutOfMemoryError).
 * - Lưu file qua MediaStore (Android 10+) và thư mục ứng dụng tương thích (Android 7 - 9).
 */
public class PdfExporter {

    private static final String SUB_FOLDER_NAME = "PicPDF";
    private static final String MIME_TYPE_PDF = "application/pdf";

    public interface ExportCallback {
        void onProgress(int currentPage, int totalPages);

        void onSuccess(@NonNull PdfResult result);

        void onError(@NonNull Exception e);
    }

    private final Context appContext;
    private final ExecutorService executorService;
    private final Handler mainHandler;

    public PdfExporter(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        // Dùng SingleThreadExecutor để xử lý tuần tự, tránh mở nhiều tác vụ tạo PDF cùng lúc gây tốn RAM
        this.executorService = Executors.newSingleThreadExecutor();
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    /**
     * Bắt đầu xuất PDF trên luồng nền.
     */
    public void export(@NonNull List<PageItem> pages,
                       @NonNull PdfOptions options,
                       @NonNull ExportCallback callback) {
        if (pages.isEmpty()) {
            postError(callback, new IllegalArgumentException("Danh sách ảnh trống."));
            return;
        }

        // Tạo bản sao danh sách để an toàn khi chạy trên luồng nền
        final List<PageItem> snapshot = new ArrayList<>(pages);

        executorService.execute(() -> {
            PdfDocument pdfDocument = new PdfDocument();
            try {
                // Kiểm tra nhanh dung lượng trống tối thiểu (~5 MB) trước khi tạo PDF
                if (!PdfException.hasEnoughStorage(appContext.getCacheDir(), 5L * 1024L * 1024L)) {
                    throw new PdfException(PdfException.ErrorCode.OUT_OF_STORAGE, null);
                }

                int totalPages = snapshot.size();
                Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

                for (int i = 0; i < totalPages; i++) {
                    PageItem pageItem = snapshot.get(i);
                    int pageNumber = i + 1;

                    // Báo tiến độ hiện tại về UI trước khi xử lý trang
                    postProgress(callback, pageNumber, totalPages);

                    // Giải mã ảnh đã tối ưu kích thước, xoay đúng chiều và nén JPEG theo chất lượng
                    Bitmap pageBitmap = loadPreparedBitmap(pageItem, options.getQuality());
                    if (pageBitmap == null) {
                        throw new PdfException(PdfException.ErrorCode.CORRUPT_IMAGE, pageNumber, null);
                    }

                    try {
                        int[] pageDims = computePageDimensions(
                                pageBitmap.getWidth(),
                                pageBitmap.getHeight(),
                                options
                        );
                        int pageWidth = pageDims[0];
                        int pageHeight = pageDims[1];

                        PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(
                                pageWidth,
                                pageHeight,
                                pageNumber
                        ).create();

                        PdfDocument.Page page = pdfDocument.startPage(pageInfo);
                        Canvas canvas = page.getCanvas();

                        // Tô nền trắng cho trang PDF (tránh nền đen với ảnh PNG trong suốt)
                        canvas.drawColor(Color.WHITE);

                        // Tính vùng vẽ có trừ lề, giữ nguyên tỷ lệ và căn giữa trang
                        RectF destRect = computeFitCenterRect(
                                pageBitmap.getWidth(),
                                pageBitmap.getHeight(),
                                pageWidth,
                                pageHeight,
                                options.getMargin().getMarginPt()
                        );

                        canvas.drawBitmap(pageBitmap, null, destRect, bitmapPaint);
                        pdfDocument.finishPage(page);
                    } finally {
                        // Giải phóng ngay bộ nhớ native của Bitmap sau khi vẽ xong trang hiện tại
                        if (!pageBitmap.isRecycled()) {
                            pageBitmap.recycle();
                        }
                    }
                }

                // Lưu PdfDocument ra bộ nhớ bằng MediaStore (API 29+) hoặc File (API 24-28)
                PdfResult result = savePdfDocument(pdfDocument, options.getFileName(), totalPages);
                postSuccess(callback, result);

            } catch (OutOfMemoryError oom) {
                postError(callback, new PdfException(PdfException.ErrorCode.OUT_OF_MEMORY, oom));
            } catch (SecurityException sec) {
                postError(callback, new PdfException(PdfException.ErrorCode.PERMISSION_DENIED, sec));
            } catch (Exception e) {
                if (PdfException.isOutOfStorageException(e)) {
                    postError(callback, new PdfException(PdfException.ErrorCode.OUT_OF_STORAGE, e));
                } else {
                    postError(callback, e);
                }
            } finally {
                // Luôn đóng PdfDocument để giải phóng tài nguyên native
                pdfDocument.close();
            }
        });
    }

    /**
     * Giải phóng ExecutorService khi không còn sử dụng (gọi trong ViewModel.onCleared()).
     */
    public void shutdown() {
        executorService.shutdown();
    }

    // ==================== XỬ LÝ BITMAP & XOAY MATRIX ====================

    /**
     * Đọc ảnh từ Uri với các bước tối ưu RAM:
     * 1. Đọc kích thước gốc (inJustDecodeBounds) & tính inSampleSize.
     * 2. Đọc góc xoay EXIF + góc xoay người dùng chọn.
     * 3. Xoay & thu nhỏ bằng Matrix, giải phóng bitmap trung gian ngay lập tức.
     * 4. Nén JPEG theo mức chất lượng đã chọn để giảm dung lượng file PDF.
     */
    @Nullable
    private Bitmap loadPreparedBitmap(@NonNull PageItem item,
                                      @NonNull PdfOptions.Quality quality) throws IOException {
        ContentResolver resolver = appContext.getContentResolver();
        Uri uri = item.getUri();

        // Bước 1: Đọc kích thước thật của ảnh mà không nạp pixel vào RAM
        BitmapFactory.Options boundsOptions = new BitmapFactory.Options();
        boundsOptions.inJustDecodeBounds = true;
        try (InputStream boundsStream = resolver.openInputStream(uri)) {
            if (boundsStream == null) {
                return null;
            }
            BitmapFactory.decodeStream(boundsStream, null, boundsOptions);
        }

        if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
            return null;
        }

        // Bước 2: Đọc góc xoay EXIF gốc của ảnh chụp từ camera
        int exifDegrees = readExifRotationDegrees(resolver, uri);
        int totalRotation = (exifDegrees + item.getRotation()) % 360;

        // Bước 3: Tính inSampleSize để giải mã ảnh nhỏ gọn ngay từ đầu
        int maxDim = quality.getMaxDimensionPx();
        BitmapFactory.Options decodeOptions = new BitmapFactory.Options();
        decodeOptions.inSampleSize = calculateInSampleSize(
                boundsOptions.outWidth,
                boundsOptions.outHeight,
                maxDim
        );
        decodeOptions.inPreferredConfig = Bitmap.Config.ARGB_8888;

        Bitmap decodedBitmap;
        try (InputStream imageStream = resolver.openInputStream(uri)) {
            if (imageStream == null) {
                return null;
            }
            decodedBitmap = BitmapFactory.decodeStream(imageStream, null, decodeOptions);
        }

        if (decodedBitmap == null) {
            return null;
        }

        // Bước 4: Áp dụng góc xoay & thu nhỏ chính xác về maxDim bằng Matrix
        Bitmap transformedBitmap = transformBitmap(decodedBitmap, totalRotation, maxDim);
        if (transformedBitmap != decodedBitmap && !decodedBitmap.isRecycled()) {
            decodedBitmap.recycle();
        }

        // Bước 5: Nén JPEG theo mức chất lượng để giảm kích thước dữ liệu ảnh trước khi vẽ vào PDF
        Bitmap compressedBitmap = recompressAsJpeg(transformedBitmap, quality.getJpegQuality());
        if (compressedBitmap != transformedBitmap && !transformedBitmap.isRecycled()) {
            transformedBitmap.recycle();
        }

        return compressedBitmap;
    }

    private int readExifRotationDegrees(@NonNull ContentResolver resolver, @NonNull Uri uri) {
        try (InputStream exifStream = resolver.openInputStream(uri)) {
            if (exifStream == null) {
                return 0;
            }
            ExifInterface exif = new ExifInterface(exifStream);
            int orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
            );
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    return 90;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    return 180;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    return 270;
                default:
                    return 0;
            }
        } catch (IOException ignored) {
            return 0;
        }
    }

    private int calculateInSampleSize(int width, int height, int maxDimension) {
        int inSampleSize = 1;
        int longestSide = Math.max(width, height);
        while ((longestSide / (inSampleSize * 2)) >= maxDimension) {
            inSampleSize *= 2;
        }
        return inSampleSize;
    }

    /**
     * Xoay ảnh theo totalRotation và thu nhỏ nếu cạnh lớn nhất vượt quá maxDimension.
     */
    @NonNull
    private Bitmap transformBitmap(@NonNull Bitmap source, int totalRotation, int maxDimension) {
        int srcWidth = source.getWidth();
        int srcHeight = source.getHeight();
        int longestSide = Math.max(srcWidth, srcHeight);

        float scale = longestSide > maxDimension ? (float) maxDimension / longestSide : 1f;
        if (totalRotation == 0 && scale >= 1f) {
            return source;
        }

        Matrix matrix = new Matrix();
        if (scale < 1f) {
            matrix.postScale(scale, scale);
        }
        if (totalRotation != 0) {
            matrix.postRotate(totalRotation);
        }

        return Bitmap.createBitmap(source, 0, 0, srcWidth, srcHeight, matrix, true);
    }

    /**
     * Nén Bitmap sang JPEG trong bộ nhớ đệm rồi giải mã lại (dùng try-with-resources).
     */
    @NonNull
    private Bitmap recompressAsJpeg(@NonNull Bitmap source, int jpegQuality) throws IOException {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            source.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos);
            byte[] jpegBytes = baos.toByteArray();
            Bitmap decoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.length);
            return decoded != null ? decoded : source;
        }
    }

    // ==================== TÍNH KÍCH THƯỚC TRANG & CĂN GIỮA ====================

    /**
     * Tính kích thước [width, height] (point) cho trang PDF dựa theo PageSize, Orientation và Margin.
     */
    @NonNull
    private int[] computePageDimensions(int imgWidth, int imgHeight, @NonNull PdfOptions options) {
        int margin = options.getMargin().getMarginPt();
        PdfOptions.PageSize pageSize = options.getPageSize();

        if (pageSize == PdfOptions.PageSize.FIT_IMAGE) {
            // Giới hạn cạnh lớn nhất theo chuẩn trang A4 (~842pt) để file PDF không bị quá khổ
            float maxPageSide = 842f;
            float scale = Math.min(1f, maxPageSide / Math.max(imgWidth, imgHeight));
            int w = Math.max(1, Math.round(imgWidth * scale)) + margin * 2;
            int h = Math.max(1, Math.round(imgHeight * scale)) + margin * 2;
            return new int[]{w, h};
        }

        int baseW = pageSize.getWidthPt();   // cạnh ngắn (dọc)
        int baseH = pageSize.getHeightPt();  // cạnh dài (dọc)

        boolean useLandscape;
        switch (options.getOrientation()) {
            case LANDSCAPE:
                useLandscape = true;
                break;
            case PORTRAIT:
                useLandscape = false;
                break;
            case AUTO:
            default:
                useLandscape = imgWidth > imgHeight;
                break;
        }

        return useLandscape ? new int[]{baseH, baseW} : new int[]{baseW, baseH};
    }

    /**
     * Tính khung hình chữ nhật đích sao cho ảnh vừa khít vùng nội dung (sau khi trừ lề),
     * giữ đúng tỷ lệ gốc và nằm chính giữa trang.
     */
    @NonNull
    private RectF computeFitCenterRect(int imgWidth,
                                       int imgHeight,
                                       int pageWidth,
                                       int pageHeight,
                                       int margin) {
        float availWidth = Math.max(1f, pageWidth - margin * 2f);
        float availHeight = Math.max(1f, pageHeight - margin * 2f);

        float scale = Math.min(availWidth / imgWidth, availHeight / imgHeight);
        float drawWidth = imgWidth * scale;
        float drawHeight = imgHeight * scale;

        float left = margin + (availWidth - drawWidth) / 2f;
        float top = margin + (availHeight - drawHeight) / 2f;

        return new RectF(left, top, left + drawWidth, top + drawHeight);
    }

    // ==================== LƯU FILE (MEDIASTORE & LEGACY) ====================

    @NonNull
    private PdfResult savePdfDocument(@NonNull PdfDocument pdfDocument,
                                      @NonNull String fileName,
                                      int pageCount) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return saveWithMediaStore(pdfDocument, fileName, pageCount);
        } else {
            return saveLegacy(pdfDocument, fileName, pageCount);
        }
    }

    /**
     * Android 10 (API 29) trở lên: Lưu vào Downloads/PicPDF qua MediaStore (Scoped Storage),
     * không cần xin quyền WRITE_EXTERNAL_STORAGE.
     */
    @NonNull
    private PdfResult saveWithMediaStore(@NonNull PdfDocument pdfDocument,
                                         @NonNull String fileName,
                                         int pageCount) throws IOException {
        ContentResolver resolver = appContext.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, MIME_TYPE_PDF);
        values.put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + File.separator + SUB_FOLDER_NAME
        );
        // Đánh dấu đang ghi để các app khác chưa đọc file dở dang
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IOException("Không thể tạo bản ghi MediaStore cho file PDF.");
        }

        try (OutputStream outputStream = resolver.openOutputStream(uri)) {
            if (outputStream == null) {
                throw new IOException("Không thể mở OutputStream cho Uri: " + uri);
            }
            pdfDocument.writeTo(outputStream);
            outputStream.flush();
        } catch (IOException e) {
            // Xóa bản ghi rác nếu ghi thất bại
            resolver.delete(uri, null, null);
            throw e;
        }

        // Hoàn tất ghi: bỏ cờ IS_PENDING để file hiển thị ngay trong trình quản lý tệp
        ContentValues completedValues = new ContentValues();
        completedValues.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(uri, completedValues, null, null);

        long fileSize = queryFileSize(resolver, uri);
        return new PdfResult(uri, fileName, pageCount, fileSize);
    }

    /**
     * Android 7 - 9 (API 24 - 28): Lưu vào thư mục Documents/PicPDF riêng của ứng dụng
     * (không yêu cầu quyền WRITE_EXTERNAL_STORAGE lúc runtime).
     */
    @NonNull
    private PdfResult saveLegacy(@NonNull PdfDocument pdfDocument,
                                 @NonNull String fileName,
                                 int pageCount) throws IOException {
        File baseDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (baseDir == null) {
            baseDir = appContext.getFilesDir();
        }

        File pdfDir = new File(baseDir, SUB_FOLDER_NAME);
        if (!pdfDir.exists() && !pdfDir.mkdirs()) {
            throw new IOException("Không thể tạo thư mục lưu PDF: " + pdfDir.getAbsolutePath());
        }

        File outFile = createUniqueFile(pdfDir, fileName);
        try (OutputStream outputStream = new FileOutputStream(outFile)) {
            pdfDocument.writeTo(outputStream);
            outputStream.flush();
        }

        return new PdfResult(Uri.fromFile(outFile), outFile.getName(), pageCount, outFile.length());
    }

    @NonNull
    private File createUniqueFile(@NonNull File dir, @NonNull String fileName) {
        File candidate = new File(dir, fileName);
        if (!candidate.exists()) {
            return candidate;
        }
        String baseName = fileName.endsWith(".pdf")
                ? fileName.substring(0, fileName.length() - 4)
                : fileName;
        int index = 1;
        while (candidate.exists()) {
            candidate = new File(dir, baseName + "_" + index + ".pdf");
            index++;
        }
        return candidate;
    }

    private long queryFileSize(@NonNull ContentResolver resolver, @NonNull Uri uri) {
        try (Cursor cursor = resolver.query(
                uri,
                new String[]{OpenableColumns.SIZE},
                null,
                null,
                null
        )) {
            if (cursor != null && cursor.moveToFirst()) {
                int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    return cursor.getLong(sizeIndex);
                }
            }
        } catch (Exception ignored) {
            // Trả về 0 nếu không truy vấn được dung lượng
        }
        return 0L;
    }

    // ==================== GỬI CALLBACK VỀ MAIN THREAD ====================

    private void postProgress(@NonNull ExportCallback callback, int current, int total) {
        mainHandler.post(() -> callback.onProgress(current, total));
    }

    private void postSuccess(@NonNull ExportCallback callback, @NonNull PdfResult result) {
        mainHandler.post(() -> callback.onSuccess(result));
    }

    private void postError(@NonNull ExportCallback callback, @NonNull Exception e) {
        mainHandler.post(() -> callback.onError(e));
    }
}
