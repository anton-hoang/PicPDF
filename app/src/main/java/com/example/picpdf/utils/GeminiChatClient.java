package com.example.picpdf.utils;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.exifinterface.media.ExifInterface;

import com.example.picpdf.BuildConfig;
import com.example.picpdf.R;
import com.example.picpdf.data.model.ChatMessage;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Client thuần Java gọi Gemini REST API (gemini-3.5-flash-lite) trên ExecutorService.
 * - Hỗ trợ cả văn bản và hình ảnh (multimodal inline_data Base64 JPEG).
 * - Tự động giảm kích thước ảnh tối đa 1024px & recycle() ngay để tiết kiệm RAM và băng thông.
 */
public class GeminiChatClient {

    private static final String ENDPOINT_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent";

    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 45_000;
    private static final int MAX_HISTORY_MESSAGES = 20;
    private static final int MAX_IMAGE_DIMENSION_PX = 1024;
    private static final int IMAGE_JPEG_QUALITY = 80;

    private static final String SYSTEM_PROMPT =
            "Bạn là trợ lý AI thân thiện được tích hợp trong ứng dụng Android PicPDF "
                    + "(chuyển đổi ảnh và quét tài liệu sang PDF). Hãy trả lời câu hỏi của người dùng "
                    + "(bao gồm cả phân tích hình ảnh nếu có) một cách rõ ràng, ngắn gọn, chính xác "
                    + "và bằng cùng ngôn ngữ người dùng sử dụng.";

    public interface ChatCallback {
        void onReply(@NonNull String replyText);

        void onError(@NonNull String errorMessage);
    }

    private final Context appContext;
    private final ExecutorService executorService;
    private final Handler mainHandler;

    public GeminiChatClient(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.executorService = Executors.newSingleThreadExecutor();
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    /**
     * Gửi lịch sử hội thoại hiện tại (văn bản + ảnh đính kèm nếu có) lên Gemini API.
     */
    public void sendMessage(@NonNull List<ChatMessage> conversation, @NonNull ChatCallback callback) {
        final String apiKey = BuildConfig.GEMINI_API_KEY;
        if (apiKey == null || apiKey.trim().isEmpty()) {
            postError(callback, appContext.getString(R.string.chat_err_missing_key));
            return;
        }

        final List<ChatMessage> snapshot = new ArrayList<>(conversation);

        executorService.execute(() -> {
            HttpURLConnection conn = null;
            try {
                String requestBody = buildRequestJson(snapshot);

                URL url = new URL(ENDPOINT_URL);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setRequestProperty("x-goog-api-key", apiKey.trim());

                byte[] bodyBytes = requestBody.getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bodyBytes);
                    os.flush();
                }

                int statusCode = conn.getResponseCode();
                InputStream responseStream = (statusCode >= 200 && statusCode < 300)
                        ? conn.getInputStream()
                        : conn.getErrorStream();

                String responseText = readAll(responseStream);

                if (statusCode >= 200 && statusCode < 300) {
                    String reply = parseReplyText(responseText);
                    if (reply != null && !reply.trim().isEmpty()) {
                        postReply(callback, reply.trim());
                    } else {
                        postError(callback, appContext.getString(R.string.chat_err_empty_reply));
                    }
                } else {
                    postError(callback, mapHttpError(statusCode, responseText));
                }

            } catch (UnknownHostException e) {
                postError(callback, appContext.getString(R.string.chat_err_no_internet));
            } catch (SocketTimeoutException e) {
                postError(callback, appContext.getString(R.string.chat_err_timeout));
            } catch (Exception e) {
                postError(callback, appContext.getString(R.string.chat_err_generic));
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
    }

    public void shutdown() {
        executorService.shutdown();
    }

    @NonNull
    private String buildRequestJson(@NonNull List<ChatMessage> messages) throws JSONException {
        JSONObject root = new JSONObject();

        JSONObject sysPart = new JSONObject().put("text", SYSTEM_PROMPT);
        JSONObject sysInstruction = new JSONObject()
                .put("parts", new JSONArray().put(sysPart));
        root.put("system_instruction", sysInstruction);

        List<ChatMessage> validMessages = new ArrayList<>();
        for (ChatMessage msg : messages) {
            if (!msg.isError()) {
                validMessages.add(msg);
            }
        }
        int startIndex = Math.max(0, validMessages.size() - MAX_HISTORY_MESSAGES);
        // Chỉ gửi dữ liệu ảnh Base64 cho tối đa 3 tin nhắn gần nhất để tránh payload quá lớn
        int imageCutoffIndex = Math.max(startIndex, validMessages.size() - 3);

        JSONArray contents = new JSONArray();
        for (int i = startIndex; i < validMessages.size(); i++) {
            ChatMessage msg = validMessages.get(i);
            if (contents.length() == 0 && !msg.isUser()) {
                continue;
            }

            JSONArray parts = new JSONArray();

            // Đính kèm ảnh Base64 (inline_data) nếu tin nhắn có ảnh
            if (msg.getImageUri() != null && i >= imageCutoffIndex) {
                String base64Jpeg = encodeImageToBase64(msg.getImageUri());
                if (base64Jpeg != null) {
                    JSONObject inlineData = new JSONObject()
                            .put("mime_type", "image/jpeg")
                            .put("data", base64Jpeg);
                    parts.put(new JSONObject().put("inline_data", inlineData));
                }
            }

            String text = msg.getText().trim();
            if (!text.isEmpty()) {
                parts.put(new JSONObject().put("text", text));
            }

            if (parts.length() > 0) {
                JSONObject content = new JSONObject()
                        .put("role", msg.isUser() ? "user" : "model")
                        .put("parts", parts);
                contents.put(content);
            }
        }

        root.put("contents", contents);
        return root.toString();
    }

    /**
     * Đọc, xoay đúng chiều EXIF, thu nhỏ tối đa 1024px, nén JPEG và mã hóa Base64.
     * Giải phóng toàn bộ Bitmap ngay sau khi nén để tránh OOM.
     */
    @Nullable
    private String encodeImageToBase64(@NonNull Uri uri) {
        ContentResolver resolver = appContext.getContentResolver();
        Bitmap decoded = null;
        Bitmap transformed = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = resolver.openInputStream(uri)) {
                if (is == null) return null;
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }

            int inSampleSize = 1;
            int longest = Math.max(bounds.outWidth, bounds.outHeight);
            while ((longest / (inSampleSize * 2)) >= MAX_IMAGE_DIMENSION_PX) {
                inSampleSize *= 2;
            }

            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = inSampleSize;
            try (InputStream is = resolver.openInputStream(uri)) {
                if (is == null) return null;
                decoded = BitmapFactory.decodeStream(is, null, decodeOpts);
            }
            if (decoded == null) {
                return null;
            }

            int exifDegrees = readExifRotation(resolver, uri);
            int curLongest = Math.max(decoded.getWidth(), decoded.getHeight());
            float scale = curLongest > MAX_IMAGE_DIMENSION_PX
                    ? (float) MAX_IMAGE_DIMENSION_PX / curLongest
                    : 1f;

            if (exifDegrees != 0 || scale < 1f) {
                Matrix matrix = new Matrix();
                if (scale < 1f) matrix.postScale(scale, scale);
                if (exifDegrees != 0) matrix.postRotate(exifDegrees);
                transformed = Bitmap.createBitmap(
                        decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true
                );
            } else {
                transformed = decoded;
            }

            try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                transformed.compress(Bitmap.CompressFormat.JPEG, IMAGE_JPEG_QUALITY, baos);
                return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
            }
        } catch (IOException | SecurityException | OutOfMemoryError e) {
            return null;
        } finally {
            if (transformed != null && transformed != decoded && !transformed.isRecycled()) {
                transformed.recycle();
            }
            if (decoded != null && !decoded.isRecycled()) {
                decoded.recycle();
            }
        }
    }

    private int readExifRotation(@NonNull ContentResolver resolver, @NonNull Uri uri) {
        try (InputStream is = resolver.openInputStream(uri)) {
            if (is == null) return 0;
            ExifInterface exif = new ExifInterface(is);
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

    private String parseReplyText(@NonNull String responseJson) throws JSONException {
        JSONObject root = new JSONObject(responseJson);
        JSONArray candidates = root.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) {
            return null;
        }
        JSONObject firstCandidate = candidates.optJSONObject(0);
        if (firstCandidate == null) {
            return null;
        }
        JSONObject content = firstCandidate.optJSONObject("content");
        if (content == null) {
            return null;
        }
        JSONArray parts = content.optJSONArray("parts");
        if (parts == null || parts.length() == 0) {
            return null;
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) {
            JSONObject part = parts.optJSONObject(i);
            if (part != null && part.has("text")) {
                if (sb.length() > 0) sb.append("\n");
                sb.append(part.optString("text", ""));
            }
        }
        return sb.toString();
    }

    @NonNull
    private String mapHttpError(int statusCode, @NonNull String errorBody) {
        if (statusCode == 401 || statusCode == 403) {
            return appContext.getString(R.string.chat_err_invalid_key);
        }
        if (statusCode == 429) {
            return appContext.getString(R.string.chat_err_rate_limit);
        }
        try {
            JSONObject errRoot = new JSONObject(errorBody);
            JSONObject errObj = errRoot.optJSONObject("error");
            if (errObj != null) {
                String apiMsg = errObj.optString("message", "");
                if (!apiMsg.isEmpty()) {
                    return apiMsg;
                }
            }
        } catch (JSONException ignored) {
            // Dùng thông báo mặc định
        }
        return appContext.getString(R.string.chat_err_generic);
    }

    @NonNull
    private String readAll(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    private void postReply(@NonNull ChatCallback callback, @NonNull String replyText) {
        mainHandler.post(() -> callback.onReply(replyText));
    }

    private void postError(@NonNull ChatCallback callback, @NonNull String errorMessage) {
        mainHandler.post(() -> callback.onError(errorMessage));
    }
}
