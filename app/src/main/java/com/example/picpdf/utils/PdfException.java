package com.example.picpdf.utils;

import android.content.Context;
import android.os.StatFs;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.picpdf.R;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

/**
 * Ngoại lệ chuẩn hóa cho các lỗi xử lý PDF (ảnh hỏng, hết dung lượng, bị từ chối quyền, thiếu RAM).
 * Giúp ánh xạ sang thông báo thân thiện đa ngôn ngữ (values / values-vi) cho Snackbar.
 */
public class PdfException extends IOException {

    public enum ErrorCode {
        CORRUPT_IMAGE,
        OUT_OF_STORAGE,
        PERMISSION_DENIED,
        OUT_OF_MEMORY,
        INVALID_PDF,
        UNKNOWN
    }

    @NonNull
    private final ErrorCode errorCode;
    private final int pageNumber;

    public PdfException(@NonNull ErrorCode errorCode, int pageNumber, @Nullable Throwable cause) {
        super(cause);
        this.errorCode = errorCode;
        this.pageNumber = pageNumber;
    }

    public PdfException(@NonNull ErrorCode errorCode, @Nullable Throwable cause) {
        this(errorCode, 0, cause);
    }

    @NonNull
    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public int getPageNumber() {
        return pageNumber;
    }

    /**
     * Kiểm tra dung lượng trống khả dụng bằng StatFs.getAvailableBytes() (API 18+, không deprecated).
     */
    public static boolean hasEnoughStorage(@Nullable File directory, long minRequiredBytes) {
        if (directory == null) {
            return true;
        }
        try {
            StatFs statFs = new StatFs(directory.getAbsolutePath());
            return statFs.getAvailableBytes() >= minRequiredBytes;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    /**
     * Kiểm tra xem IOException có phải do hết bộ nhớ lưu trữ (ENOSPC) hay không.
     */
    public static boolean isOutOfStorageException(@Nullable Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            String msg = current.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase(Locale.ROOT);
                if (lower.contains("enospc") || lower.contains("no space left")) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    /**
     * Chuyển mọi lỗi kỹ thuật thành chuỗi thông báo thân thiện đã bản địa hóa.
     */
    @NonNull
    public static String toUserMessage(@NonNull Context context, @Nullable Throwable throwable) {
        if (throwable instanceof PdfException) {
            PdfException pdfEx = (PdfException) throwable;
            switch (pdfEx.getErrorCode()) {
                case CORRUPT_IMAGE:
                    return context.getString(R.string.err_corrupt_image, Math.max(1, pdfEx.getPageNumber()));
                case OUT_OF_STORAGE:
                    return context.getString(R.string.err_out_of_storage);
                case PERMISSION_DENIED:
                    return context.getString(R.string.err_permission_denied);
                case OUT_OF_MEMORY:
                    return context.getString(R.string.err_out_of_memory);
                case INVALID_PDF:
                    return context.getString(R.string.err_pdf_invalid);
                case UNKNOWN:
                default:
                    return context.getString(R.string.err_export_failed);
            }
        }
        if (throwable instanceof SecurityException) {
            return context.getString(R.string.err_permission_denied);
        }
        if (throwable instanceof OutOfMemoryError) {
            return context.getString(R.string.err_out_of_memory);
        }
        if (isOutOfStorageException(throwable)) {
            return context.getString(R.string.err_out_of_storage);
        }
        return context.getString(R.string.err_export_failed);
    }
}
