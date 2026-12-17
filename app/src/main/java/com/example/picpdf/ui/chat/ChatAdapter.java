package com.example.picpdf.ui.chat;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.example.picpdf.data.model.ChatMessage;
import com.example.picpdf.databinding.ItemChatAiBinding;
import com.example.picpdf.databinding.ItemChatUserBinding;
import com.google.android.material.color.MaterialColors;

/**
 * Adapter hiển thị danh sách tin nhắn giữa người dùng (văn bản + ảnh đính kèm) và Trợ lý AI Gemini.
 */
public class ChatAdapter extends ListAdapter<ChatMessage, RecyclerView.ViewHolder> {

    private static final int VIEW_TYPE_USER = 1;
    private static final int VIEW_TYPE_AI = 2;
    private static final int CHAT_IMAGE_MAX_PX = 600;

    public ChatAdapter() {
        super(DIFF_CALLBACK);
    }

    private static final DiffUtil.ItemCallback<ChatMessage> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<ChatMessage>() {
                @Override
                public boolean areItemsTheSame(@NonNull ChatMessage oldItem,
                                               @NonNull ChatMessage newItem) {
                    return oldItem.getId().equals(newItem.getId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull ChatMessage oldItem,
                                                  @NonNull ChatMessage newItem) {
                    return oldItem.equals(newItem);
                }
            };

    @Override
    public int getItemViewType(int position) {
        return getItem(position).isUser() ? VIEW_TYPE_USER : VIEW_TYPE_AI;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_TYPE_USER) {
            return new UserViewHolder(ItemChatUserBinding.inflate(inflater, parent, false));
        }
        return new AiViewHolder(ItemChatAiBinding.inflate(inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        ChatMessage message = getItem(position);
        if (holder instanceof UserViewHolder) {
            ((UserViewHolder) holder).bind(message);
        } else if (holder instanceof AiViewHolder) {
            ((AiViewHolder) holder).bind(message);
        }
    }

    static class UserViewHolder extends RecyclerView.ViewHolder {
        private final ItemChatUserBinding binding;

        UserViewHolder(@NonNull ItemChatUserBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull ChatMessage message) {
            binding.tvMessage.setText(message.getText());
            binding.tvMessage.setVisibility(
                    message.getText().trim().isEmpty() ? View.GONE : View.VISIBLE
            );

            if (message.getImageUri() != null) {
                binding.ivAttachedImage.setVisibility(View.VISIBLE);
                Glide.with(binding.ivAttachedImage)
                        .load(message.getImageUri())
                        .override(CHAT_IMAGE_MAX_PX, CHAT_IMAGE_MAX_PX)
                        .centerCrop()
                        .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
                        .into(binding.ivAttachedImage);
            } else {
                Glide.with(binding.ivAttachedImage).clear(binding.ivAttachedImage);
                binding.ivAttachedImage.setVisibility(View.GONE);
            }
        }
    }

    static class AiViewHolder extends RecyclerView.ViewHolder {
        private final ItemChatAiBinding binding;

        AiViewHolder(@NonNull ItemChatAiBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull ChatMessage message) {
            binding.tvMessage.setText(message.getText());
            int textColorAttr = message.isError()
                    ? androidx.appcompat.R.attr.colorError
                    : com.google.android.material.R.attr.colorOnSurfaceVariant;
            int color = MaterialColors.getColor(binding.tvMessage, textColorAttr);
            binding.tvMessage.setTextColor(color);
        }
    }
}
