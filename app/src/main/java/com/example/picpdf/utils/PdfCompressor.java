package com.example.picpdf.utils;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.picpdf.data.model.PdfResult;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lớp nén file PDF xuống tối đa X MB chạy trên luồng nền (ExecutorService).
 * Thuật toán:
 * - Thử tối đa MAX_ATTEMPTS vòng lặp với bộ (scale độ phân giải + chất lượng JPEG) giảm dần.
 * - Dừng ngay khi kích thước file <= mục tiêu.
 * - Nếu hết vòng lặp vẫn chưa đạt mục tiêu, lưu bản nhỏ nhất đạt được và báo về onTargetNotReached().
 * - Giải phóng Bitmap ngay sau từng trang (bitmap.recycle()) và đóng stream bằng try-with-resources.
 */
public class PdfCompressor {

    private static final String SUB_FOLDER_NAME = "PicPDF";
    private static final String MIME_TYPE_PDF = "application/pdf";
    private static final int MIN_RENDER_SIDE_PX = 240;

    /**
     * Các mức nén giảm dần từ chất lượng cao xuống thấp nhất có thể (tối đa 7 vòng lặp).
     */
    private static final CompressionStep[] COMPRESSION_STEPS = new CompressionStep[]{
            new CompressionStep(2.00f, 85),
            new CompressionStep(1.60f, 72),
            new CompressionStep(1.30f, 60),
            new CompressionStep(1.00f, 50),
            new CompressionStep(0.85f, 40),
            new CompressionStep(0.70f, 30),
            new CompressionStep(0.55f, 22)
    };

    private static class CompressionStep {
        final float renderScale;
        final int jpegQuality;

        CompressionStep(float renderScale, int jpegQuality) {
            this.renderScale = renderScale;
            this.jpegQuality = jpegQuality;
        }
    }

    public interface CompressCallback {
        void onProgress(int attempt, int maxAttempts, int currentPage, int totalPages);

        void onSuccess(@NonNull PdfResult compressedResult);

        void onTargetNotReached(@NonNull PdfResult smallestResult, long targetSizeBytes);

        void onCancelled();

        void onError(@NonNull Exception e);
    }

    private final Context appContext;
    private final ExecutorService executorService;
    private final Handler mainHandler;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public PdfCompressor(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.executorService = Executors.newSingleThreadExecutor();
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    /**
     * Bắt đầu nén file PDF gốc xuống tối đa targetSizeBytes.
     */
    public void compress(@NonNull Uri sourcePdfUri,
                         @NonNull String sourceFileName,
                         long targetSizeBytes,
                         @NonNull CompressCallback callback) {
        if (targetSizeBytes <= 0) {
            postError(callback, new IllegalArgumentException("Dung lượng mục tiêu phải lớn hơn 0."));
            return;
        }

        cancelled.set(false);

        executorService.execute(() -> {
            File bestTempFile = null;
            int totalPages = 0;
            int maxAttempts = COMPRESSION_STEPS.length;

            try {
                if (!PdfException.hasEnoughStorage(appContext.getCacheDir(), 5L * 1024L * 1024L)) {
                    throw new PdfException(PdfException.ErrorCode.OUT_OF_STORAGE, null);
                }

                // Kiểm tra trước nếu file gốc đã nhỏ hơn hoặc bằng mục tiêu
                long originalSize = getSourceFileSize(sourcePdfUri);
                if (originalSize > 0 && originalSize <= targetSizeBytes) {
                    int pages = countPdfPages(sourcePdfUri);
                    PdfResult alreadySmall = new PdfResult(
                            sourcePdfUri,
                            sourceFileName,
                            pages,
                            originalSize
                    );
                    postSuccess(callback, alreadySmall);
                    return;
                }

                String outputFileName = buildCompressedFileName(sourceFileName);

                for (int i = 0; i < maxAttempts; i++) {
                    checkCancelled();

                    CompressionStep step = COMPRESSION_STEPS[i];
                    int attemptNumber = i + 1;

                    File candidateFile = File.createTempFile(
                            "picpdf_compress_" + attemptNumber + "_",
                            ".pdf",
                            appContext.getCacheDir()
                    );

                    try {
                        totalPages = renderAndWriteCandidate(
                                sourcePdfUri,
                                candidateFile,
                                step,
                                attemptNumber,
                                maxAttempts,
                                callback
                        );
                    } catch (Exception e) {
                        deleteQuietly(candidateFile);
                        throw e;
                    }

                    long candidateSize = candidateFile.length();

                    // Giữ lại file tạm có dung lượng nhỏ nhất tính đến thời điểm hiện tại
                    if (bestTempFile == null || candidateSize < bestTempFile.length()) {
                        deleteQuietly(bestTempFile);
                        bestTempFile = candidateFile;
                    } else {
                        deleteQuietly(candidateFile);
                    }

                    // Đạt dung lượng mục tiêu -> lưu chính thức và kết thúc sớm
                    if (candidateSize <= targetSizeBytes) {
                        PdfResult saved = saveFinalPdf(bestTempFile, outputFileName, totalPages);
                        postSuccess(callback, saved);
                        return;
                    }
                }

                // Hết N vòng lặp nhưng vẫn lớn hơn mục tiêu -> lưu bản nhỏ nhất và thông báo người dùng
                if (bestTempFile != null) {
                    PdfResult smallestSaved = saveFinalPdf(bestTempFile, outputFileName, totalPages);
                    postTargetNotReached(callback, smallestSaved, targetSizeBytes);
                } else {
                    throw new IOException("Không thể tạo file PDF nén.");
                }

            } catch (CancellationException e) {
                postCancelled(callback);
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
                deleteQuietly(bestTempFile);
            }
        });
    }

    /**
     * Hủy quá trình nén đang chạy.
     */
    public void cancel() {
        cancelled.set(true);
    }

    /**
     * Giải phóng ExecutorService khi không còn dùng.
     */
    public void shutdown() {
        cancelled.set(true);
        executorService.shutdown();
    }

    // ==================== RENDER TỪNG TRANG & NÉN JPEG ====================

    private int renderAndWriteCandidate(@NonNull Uri sourcePdfUri,
                                        @NonNull File outFile,
                                        @NonNull CompressionStep step,
                                        int attemptNumber,
                                        int maxAttempts,
                                        @NonNull CompressCallback callback) throws IOException {
        PdfDocument outDocument = new PdfDocument();
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        try (ParcelFileDescriptor pfd = openPdfDescriptor(sourcePdfUri)) {
            if (pfd == null) {
                throw new IOException("Không thể mở file PDF nguồn.");
            }
            try (PdfRenderer renderer = new PdfRenderer(pfd)) {
                int pageCount = renderer.getPageCount();
                if (pageCount <= 0) {
                    throw new IOException("File PDF không có trang nào.");
                }

                for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
                    checkCancelled();
                    postProgress(callback, attemptNumber, maxAttempts, pageIndex + 1, pageCount);

                    try (PdfRenderer.Page srcPage = renderer.openPage(pageIndex)) {
                        int pageWidthPt = Math.max(1, srcPage.getWidth());
                        int pageHeightPt = Math.max(1, srcPage.getHeight());

                        int bmpWidth = Math.max(MIN_RENDER_SIDE_PX, Math.round(pageWidthPt * step.renderScale));
                        int bmpHeight = Math.max(MIN_RENDER_SIDE_PX, Math.round(pageHeightPt * step.renderScale));

                        Bitmap renderedBitmap = Bitmap.createBitmap(
                                bmpWidth,
                                bmpHeight,
                                Bitmap.Config.ARGB_8888
                        );
                        Bitmap compressedBitmap = null;

                        try {
                            Canvas renderCanvas = new Canvas(renderedBitmap);
                            renderCanvas.drawColor(Color.WHITE);
                            srcPage.render(
                                    renderedBitmap,
                                    null,
                                    null,
                                    PdfRenderer.Page.RENDER_MODE_FOR_PRINT
                            );

                            // Nén ảnh trang sang JPEG theo mức chất lượng của vòng lặp hiện tại
                            compressedBitmap = recompressAsJpeg(renderedBitmap, step.jpegQuality);

                            PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(
                                    pageWidthPt,
                                    pageHeightPt,
                                    pageIndex + 1
                            ).create();

                            PdfDocument.Page outPage = outDocument.startPage(pageInfo);
                            Canvas outCanvas = outPage.getCanvas();
                            outCanvas.drawColor(Color.WHITE);
                            outCanvas.drawBitmap(
                                    compressedBitmap,
                                    null,
                                    new RectF(0, 0, pageWidthPt, pageHeightPt),
                                    paint
                            );
                            outDocument.finishPage(outPage);
                        } finally {
                            // Giải phóng ngay cả 2 bitmap sau mỗi trang để tránh OOM
                            if (compressedBitmap != null
                                    && compressedBitmap != renderedBitmap
                                    && !compressedBitmap.isRecycled()) {
                                compressedBitmap.recycle();
                            }
                            if (!renderedBitmap.isRecycled()) {
                                renderedBitmap.recycle();
                            }
                        }
                    }
                }

                try (OutputStream fos = new FileOutputStream(outFile)) {
                    outDocument.writeTo(fos);
                    fos.flush();
                }

                return pageCount;
            }
        } finally {
            outDocument.close();
        }
    }

    @NonNull
    private Bitmap recompressAsJpeg(@NonNull Bitmap source, int jpegQuality) throws IOException {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            source.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos);
            byte[] jpegBytes = baos.toByteArray();
            Bitmap decoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.length);
            return decoded != null ? decoded : source;
        }
    }

    // ==================== LƯU FILE CUỐI (MEDIASTORE / LEGACY) ====================

    @NonNull
    private PdfResult saveFinalPdf(@NonNull File tempFile,
                                   @NonNull String fileName,
                                   int pageCount) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return copyToMediaStore(tempFile, fileName, pageCount);
        } else {
            return copyToLegacyDir(tempFile, fileName, pageCount);
        }
    }

    @NonNull
    private PdfResult copyToMediaStore(@NonNull File tempFile,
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
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            throw new IOException("Không thể tạo bản ghi MediaStore cho file PDF nén.");
        }

        try (InputStream in = new FileInputStream(tempFile);
             OutputStream out = resolver.openOutputStream(uri)) {
            if (out == null) {
                throw new IOException("Không thể mở OutputStream cho Uri: " + uri);
            }
            copyStream(in, out);
        } catch (IOException e) {
            resolver.delete(uri, null, null);
            throw e;
        }

        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(uri, done, null, null);

        return new PdfResult(uri, fileName, pageCount, tempFile.length());
    }

    @NonNull
    private PdfResult copyToLegacyDir(@NonNull File tempFile,
                                      @NonNull String fileName,
                                      int pageCount) throws IOException {
        File baseDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (baseDir == null) {
            baseDir = appContext.getFilesDir();
        }
        File pdfDir = new File(baseDir, SUB_FOLDER_NAME);
        if (!pdfDir.exists() && !pdfDir.mkdirs()) {
            throw new IOException("Không thể tạo thư mục lưu PDF.");
        }

        File outFile = createUniqueFile(pdfDir, fileName);
        try (InputStream in = new FileInputStream(tempFile);
             OutputStream out = new FileOutputStream(outFile)) {
            copyStream(in, out);
        }

        return new PdfResult(Uri.fromFile(outFile), outFile.getName(), pageCount, outFile.length());
    }

    private void copyStream(@NonNull InputStream in, @NonNull OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int bytesRead;
        while ((bytesRead = in.read(buffer)) != -1) {
            out.write(buffer, 0, bytesRead);
        }
        out.flush();
    }

    // ==================== TIỆN ÍCH ====================

    private void checkCancelled() {
        if (cancelled.get()) {
            throw new CancellationException("Đã hủy nén PDF");
        }
    }

    @Nullable
    private ParcelFileDescriptor openPdfDescriptor(@NonNull Uri uri) throws IOException {
        if (ContentResolver.SCHEME_FILE.equals(uri.getScheme()) && uri.getPath() != null) {
            return ParcelFileDescriptor.open(new File(uri.getPath()), ParcelFileDescriptor.MODE_READ_ONLY);
        }
        return appContext.getContentResolver().openFileDescriptor(uri, "r");
    }

    private long getSourceFileSize(@NonNull Uri uri) {
        try (ParcelFileDescriptor pfd = openPdfDescriptor(uri)) {
            return pfd != null ? pfd.getStatSize() : -1L;
        } catch (IOException e) {
            return -1L;
        }
    }

    private int countPdfPages(@NonNull Uri uri) {
        try (ParcelFileDescriptor pfd = openPdfDescriptor(uri)) {
            if (pfd == null) return 0;
            try (PdfRenderer renderer = new PdfRenderer(pfd)) {
                return renderer.getPageCount();
            }
        } catch (IOException e) {
            return 0;
        }
    }

    @NonNull
    private String buildCompressedFileName(@NonNull String sourceFileName) {
        String base = sourceFileName.toLowerCase(Locale.ROOT).endsWith(".pdf")
                ? sourceFileName.substring(0, sourceFileName.length() - 4)
                : sourceFileName;
        return base + "_compressed.pdf";
    }

    @NonNull
    private File createUniqueFile(@NonNull File dir, @NonNull String fileName) {
        File candidate = new File(dir, fileName);
        if (!candidate.exists()) {
            return candidate;
        }
        String base = fileName.endsWith(".pdf")
                ? fileName.substring(0, fileName.length() - 4)
                : fileName;
        int idx = 1;
        while (candidate.exists()) {
            candidate = new File(dir, base + "_" + idx + ".pdf");
            idx++;
        }
        return candidate;
    }

    private void deleteQuietly(@Nullable File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    // ==================== GỬI CALLBACK VỀ MAIN THREAD ====================

    private void postProgress(@NonNull CompressCallback cb, int attempt, int max, int page, int total) {
        mainHandler.post(() -> cb.onProgress(attempt, max, page, total));
    }

    private void postSuccess(@NonNull CompressCallback cb, @NonNull PdfResult result) {
        mainHandler.post(() -> cb.onSuccess(result));
    }

    private void postTargetNotReached(@NonNull CompressCallback cb, @NonNull PdfResult result, long targetBytes) {
        mainHandler.post(() -> cb.onTargetNotReached(result, targetBytes));
    }

    private void postCancelled(@NonNull CompressCallback cb) {
        mainHandler.post(cb::onCancelled);
    }

    private void postError(@NonNull CompressCallback cb, @NonNull Exception e) {
        mainHandler.post(() -> cb.onError(e));
    }
}
