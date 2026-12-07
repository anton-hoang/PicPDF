package com.example.picpdf.data.model;

import android.net.Uri;

import androidx.annotation.NonNull;

import java.util.Objects;
import java.util.UUID;

/**
 * Model bất biến (immutable) đại diện cho một trang ảnh trong màn hình chỉnh sửa PDF.
 * Thiết kế bất biến giúp DiffUtil của ListAdapter so sánh thay đổi chính xác và an toàn.
 */
public class PageItem {

    @NonNull
    private final String id;

    @NonNull
    private final Uri uri;

    // Góc xoay tính theo độ: 0, 90, 180 hoặc 270
    private final int rotation;

    public PageItem(@NonNull Uri uri) {
        this(UUID.randomUUID().toString(), uri, 0);
    }

    public PageItem(@NonNull String id, @NonNull Uri uri, int rotation) {
        this.id = id;
        this.uri = uri;
        this.rotation = ((rotation % 360) + 360) % 360;
    }

    @NonNull
    public String getId() {
        return id;
    }

    @NonNull
    public Uri getUri() {
        return uri;
    }

    public int getRotation() {
        return rotation;
    }

    /**
     * Tạo bản sao mới với góc xoay cộng thêm 90 độ theo chiều kim đồng hồ.
     */
    @NonNull
    public PageItem rotate90() {
        return new PageItem(id, uri, (rotation + 90) % 360);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PageItem)) return false;
        PageItem pageItem = (PageItem) o;
        return rotation == pageItem.rotation
                && id.equals(pageItem.id)
                && uri.equals(pageItem.uri);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, uri, rotation);
    }
}
