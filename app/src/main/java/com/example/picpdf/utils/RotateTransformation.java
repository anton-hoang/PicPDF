package com.example.picpdf.utils;

import android.graphics.Bitmap;
import android.graphics.Matrix;

import androidx.annotation.NonNull;

import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool;
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Transformation cho Glide giúp xoay ảnh thumbnail đã giảm kích thước (override)
 * mà vẫn tận dụng được bộ nhớ đệm (Memory/Disk Cache) của Glide.
 */
public class RotateTransformation extends BitmapTransformation {

    private static final String ID = "com.example.picpdf.utils.RotateTransformation";
    private final int rotateDegrees;

    public RotateTransformation(int rotateDegrees) {
        this.rotateDegrees = ((rotateDegrees % 360) + 360) % 360;
    }

    @Override
    protected Bitmap transform(@NonNull BitmapPool pool,
                               @NonNull Bitmap toTransform,
                               int outWidth,
                               int outHeight) {
        if (rotateDegrees == 0) {
            return toTransform;
        }
        Matrix matrix = new Matrix();
        matrix.postRotate(rotateDegrees);
        return Bitmap.createBitmap(
                toTransform,
                0,
                0,
                toTransform.getWidth(),
                toTransform.getHeight(),
                matrix,
                true
        );
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof RotateTransformation)) return false;
        RotateTransformation that = (RotateTransformation) o;
        return rotateDegrees == that.rotateDegrees;
    }

    @Override
    public int hashCode() {
        return (ID + rotateDegrees).hashCode();
    }

    @Override
    public void updateDiskCacheKey(@NonNull MessageDigest messageDigest) {
        messageDigest.update((ID + rotateDegrees).getBytes(StandardCharsets.UTF_8));
    }
}
