package com.example.picpdf.data.model;

import androidx.annotation.NonNull;

import java.util.Locale;

/**
 * Cấu hình xuất file PDF: tên file, khổ giấy, hướng trang, lề và chất lượng ảnh.
 */
public class PdfOptions {

    /**
     * Khổ giấy theo chuẩn 72 DPI (đơn vị point của PdfDocument).
     */
    public enum PageSize {
        A4(595, 842),          // 210mm x 297mm
        LETTER(612, 792),      // 8.5in x 11in
        FIT_IMAGE(0, 0);       // Tự động khớp theo kích thước ảnh

        private final int widthPt;
        private final int heightPt;

        PageSize(int widthPt, int heightPt) {
            this.widthPt = widthPt;
            this.heightPt = heightPt;
        }

        public int getWidthPt() {
            return widthPt;
        }

        public int getHeightPt() {
            return heightPt;
        }
    }

    /**
     * Hướng trang giấy.
     */
    public enum Orientation {
        PORTRAIT,   // Dọc
        LANDSCAPE,  // Ngang
        AUTO        // Tự động theo tỷ lệ ngang/dọc của từng ảnh
    }

    /**
     * Lề trang (đơn vị point, 72 pt = 1 inch).
     */
    public enum Margin {
        NONE(0),
        SMALL(24),
        MEDIUM(48);

        private final int marginPt;

        Margin(int marginPt) {
            this.marginPt = marginPt;
        }

        public int getMarginPt() {
            return marginPt;
        }
    }

    /**
     * Mức chất lượng ảnh: giới hạn cạnh dài nhất (px) và tỷ lệ nén JPEG (0..100).
     */
    public enum Quality {
        LOW(1024, 60),
        MEDIUM(1600, 80),
        HIGH(2400, 92);

        private final int maxDimensionPx;
        private final int jpegQuality;

        Quality(int maxDimensionPx, int jpegQuality) {
            this.maxDimensionPx = maxDimensionPx;
            this.jpegQuality = jpegQuality;
        }

        public int getMaxDimensionPx() {
            return maxDimensionPx;
        }

        public int getJpegQuality() {
            return jpegQuality;
        }
    }

    @NonNull
    private final String fileName;
    @NonNull
    private final PageSize pageSize;
    @NonNull
    private final Orientation orientation;
    @NonNull
    private final Margin margin;
    @NonNull
    private final Quality quality;

    public PdfOptions(@NonNull String fileName,
                      @NonNull PageSize pageSize,
                      @NonNull Orientation orientation,
                      @NonNull Margin margin,
                      @NonNull Quality quality) {
        this.fileName = sanitizeFileName(fileName);
        this.pageSize = pageSize;
        this.orientation = orientation;
        this.margin = margin;
        this.quality = quality;
    }

    @NonNull
    public static PdfOptions createDefault(@NonNull String fileName) {
        return new PdfOptions(
                fileName,
                PageSize.A4,
                Orientation.AUTO,
                Margin.SMALL,
                Quality.MEDIUM
        );
    }

    @NonNull
    private static String sanitizeFileName(@NonNull String rawName) {
        String cleaned = rawName.trim().replaceAll("[\\\\/:*?\"<>|]", "_");
        if (cleaned.isEmpty()) {
            cleaned = "PicPDF_" + System.currentTimeMillis();
        }
        if (!cleaned.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            cleaned = cleaned + ".pdf";
        }
        return cleaned;
    }

    @NonNull
    public String getFileName() {
        return fileName;
    }

    @NonNull
    public PageSize getPageSize() {
        return pageSize;
    }

    @NonNull
    public Orientation getOrientation() {
        return orientation;
    }

    @NonNull
    public Margin getMargin() {
        return margin;
    }

    @NonNull
    public Quality getQuality() {
        return quality;
    }
}
