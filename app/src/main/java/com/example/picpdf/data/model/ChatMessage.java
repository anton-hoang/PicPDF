package com.example.picpdf.data.model;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;
import java.util.UUID;

/**
 * Model bất biến đại diện cho một tin nhắn (văn bản và/hoặc ảnh đính kèm) trong hộp thoại AI Chat.
 */
public class ChatMessage {

    @NonNull
    private final String id;
    @NonNull
    private final String text;
    @Nullable
    private final Uri imageUri;
    private final boolean isUser;
    private final boolean isError;
    private final long timestamp;

    public ChatMessage(@NonNull String text, boolean isUser, boolean isError) {
        this(text, null, isUser, isError);
    }

    public ChatMessage(@NonNull String text,
                       @Nullable Uri imageUri,
                       boolean isUser,
                       boolean isError) {
        this.id = UUID.randomUUID().toString();
        this.text = text;
        this.imageUri = imageUri;
        this.isUser = isUser;
        this.isError = isError;
        this.timestamp = System.currentTimeMillis();
    }

    @NonNull
    public String getId() {
        return id;
    }

    @NonNull
    public String getText() {
        return text;
    }

    @Nullable
    public Uri getImageUri() {
        return imageUri;
    }

    public boolean isUser() {
        return isUser;
    }

    public boolean isError() {
        return isError;
    }

    public long getTimestamp() {
        return timestamp;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ChatMessage)) return false;
        ChatMessage that = (ChatMessage) o;
        return isUser == that.isUser
                && isError == that.isError
                && timestamp == that.timestamp
                && id.equals(that.id)
                && text.equals(that.text)
                && Objects.equals(imageUri, that.imageUri);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, text, imageUri, isUser, isError, timestamp);
    }
}
