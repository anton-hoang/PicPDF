package com.example.picpdf.ui.chat;

import android.app.Application;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.picpdf.R;
import com.example.picpdf.data.model.ChatMessage;
import com.example.picpdf.utils.GeminiChatClient;

import java.util.ArrayList;
import java.util.List;

/**
 * ViewModel quản lý lịch sử tin nhắn, ảnh đang chọn đính kèm và trạng thái phản hồi của Trợ lý AI Gemini.
 */
public class ChatViewModel extends AndroidViewModel {

    private final MutableLiveData<List<ChatMessage>> messagesLiveData = new MutableLiveData<>();
    private final MutableLiveData<Boolean> isLoadingLiveData = new MutableLiveData<>(false);
    private final MutableLiveData<Uri> pendingImageLiveData = new MutableLiveData<>(null);
    private final GeminiChatClient geminiChatClient;

    public ChatViewModel(@NonNull Application application) {
        super(application);
        this.geminiChatClient = new GeminiChatClient(application);
        initWelcomeMessage();
    }

    private void initWelcomeMessage() {
        List<ChatMessage> initial = new ArrayList<>();
        initial.add(new ChatMessage(
                getApplication().getString(R.string.chat_welcome_message),
                false,
                false
        ));
        messagesLiveData.setValue(initial);
    }

    @NonNull
    public LiveData<List<ChatMessage>> getMessages() {
        return messagesLiveData;
    }

    @NonNull
    public LiveData<Boolean> getIsLoading() {
        return isLoadingLiveData;
    }

    @NonNull
    public LiveData<Uri> getPendingImage() {
        return pendingImageLiveData;
    }

    public void setPendingImage(@Nullable Uri imageUri) {
        pendingImageLiveData.setValue(imageUri);
    }

    public void clearPendingImage() {
        pendingImageLiveData.setValue(null);
    }

    /**
     * Gửi tin nhắn văn bản và/hoặc ảnh đính kèm lên Gemini API.
     */
    public void sendMessage(@NonNull String rawText) {
        if (Boolean.TRUE.equals(isLoadingLiveData.getValue())) {
            return;
        }

        Uri attachedImage = pendingImageLiveData.getValue();
        String trimmed = rawText.trim();
        if (trimmed.isEmpty() && attachedImage == null) {
            return;
        }

        // Nếu người dùng chỉ gửi ảnh mà không gõ chữ, tự gắn câu hỏi mặc định để Gemini mô tả/giải thích
        String messageText = trimmed.isEmpty()
                ? getApplication().getString(R.string.chat_default_image_prompt)
                : trimmed;

        pendingImageLiveData.setValue(null);

        List<ChatMessage> updated = getCurrentMessagesCopy();
        updated.add(new ChatMessage(messageText, attachedImage, true, false));
        messagesLiveData.setValue(updated);
        isLoadingLiveData.setValue(true);

        geminiChatClient.sendMessage(updated, new GeminiChatClient.ChatCallback() {
            @Override
            public void onReply(@NonNull String replyText) {
                List<ChatMessage> list = getCurrentMessagesCopy();
                list.add(new ChatMessage(replyText, false, false));
                messagesLiveData.setValue(list);
                isLoadingLiveData.setValue(false);
            }

            @Override
            public void onError(@NonNull String errorMessage) {
                List<ChatMessage> list = getCurrentMessagesCopy();
                list.add(new ChatMessage(errorMessage, false, true));
                messagesLiveData.setValue(list);
                isLoadingLiveData.setValue(false);
            }
        });
    }

    public void clearChat() {
        if (Boolean.TRUE.equals(isLoadingLiveData.getValue())) {
            return;
        }
        pendingImageLiveData.setValue(null);
        initWelcomeMessage();
    }

    @NonNull
    private List<ChatMessage> getCurrentMessagesCopy() {
        List<ChatMessage> current = messagesLiveData.getValue();
        return current != null ? new ArrayList<>(current) : new ArrayList<>();
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        geminiChatClient.shutdown();
    }
}
