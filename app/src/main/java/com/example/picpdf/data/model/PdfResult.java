package com.example.picpdf.data.model;

import android.net.Uri;

import androidx.annotation.NonNull;

/**
 * Thông tin kết quả sau khi xuất file PDF thành công.
 */
public class PdfResult {

    @NonNull
    private final Uri fileUri;

    @NonNull
    private final String fileName;

    private final int pageCount;
    private final long fileSizeBytes;

    public PdfResult(@NonNull Uri fileUri,
                     @NonNull String fileName,
                     int pageCount,
                     long fileSizeBytes) {
        this.fileUri = fileUri;
        this.fileName = fileName;
        this.pageCount = pageCount;
        this.fileSizeBytes = fileSizeBytes;
    }

    @NonNull
    public Uri getFileUri() {
        return fileUri;
    }

    @NonNull
    public String getFileName() {
        return fileName;
    }

    public int getPageCount() {
        return pageCount;
    }

    public long getFileSizeBytes() {
        return fileSizeBytes;
    }
}
