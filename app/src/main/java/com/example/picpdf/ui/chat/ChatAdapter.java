package com.example.picpdf.ui.chat;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.example.picpdf.R;
import com.example.picpdf.data.model.ChatMessage;
import com.example.picpdf.databinding.ItemChatAiBinding;
import com.example.picpdf.databinding.ItemChatCodeBlockBinding;
import com.example.picpdf.databinding.ItemChatUserBinding;
import com.example.picpdf.utils.MarkdownRenderer;
import com.google.android.material.color.MaterialColors;

import java.util.List;
import java.util.Locale;

/**
 * Adapter hiển thị danh sách tin nhắn:
 * - Người dùng: văn bản + ảnh đính kèm (Glide).
 * - Trợ lý AI: render Markdown đẹp (tiêu đề, danh sách, in đậm/nghiêng, inline code)
 *   và khung code tối màu có nút Copy riêng cho từng đoạn mã.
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
            Context context = binding.getRoot().getContext();
            LayoutInflater inflater = LayoutInflater.from(context);
            LinearLayout container = binding.layoutContent;
            container.removeAllViews();

            int textColorAttr = message.isError()
                    ? androidx.appcompat.R.attr.colorError
                    : com.google.android.material.R.attr.colorOnSurfaceVariant;
            int textColor = MaterialColors.getColor(container, textColorAttr);

            // Màu nền nhẹ cho mã nội dòng (`code`) hài hòa cả Light và Dark mode
            int inlineCodeBg = Color.argb(
                    38,
                    Color.red(textColor),
                    Color.green(textColor),
                    Color.blue(textColor)
            );

            float density = context.getResources().getDisplayMetrics().density;
            int listIndentPx = Math.round(12 * density);

            List<MarkdownRenderer.Block> blocks = MarkdownRenderer.parseBlocks(message.getText());

            // Nếu tin nhắn có khung code, mở rộng chiều ngang bong bóng để hiển thị code thoáng hơn
            boolean hasCodeBlock = false;
            for (MarkdownRenderer.Block block : blocks) {
                if (block.type == MarkdownRenderer.Block.Type.CODE) {
                    hasCodeBlock = true;
                    break;
                }
            }
            ViewGroup.LayoutParams cardParams = binding.cardBubble.getLayoutParams();
            cardParams.width = hasCodeBlock
                    ? ViewGroup.LayoutParams.MATCH_PARENT
                    : ViewGroup.LayoutParams.WRAP_CONTENT;
            binding.cardBubble.setLayoutParams(cardParams);

            for (MarkdownRenderer.Block block : blocks) {
                if (block.type == MarkdownRenderer.Block.Type.CODE) {
                    ItemChatCodeBlockBinding codeBinding =
                            ItemChatCodeBlockBinding.inflate(inflater, container, false);

                    String langLabel = block.language.isEmpty()
                            ? context.getString(R.string.code_block_default_lang)
                            : block.language.toUpperCase(Locale.ROOT);
                    codeBinding.tvCodeLanguage.setText(langLabel);
                    codeBinding.tvCodeContent.setText(block.content);

                    final String codeToCopy = block.content;
                    codeBinding.btnCopyCode.setOnClickListener(v -> {
                        copyToClipboard(context, codeToCopy);
                        codeBinding.btnCopyCode.setText(R.string.btn_copied_code);
                        v.postDelayed(() -> codeBinding.btnCopyCode.setText(R.string.btn_copy_code), 1500);
                    });

                    container.addView(codeBinding.getRoot());
                } else {
                    TextView tv = new TextView(context);
                    LinearLayout.LayoutParams tvParams = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                    );
                    tv.setLayoutParams(tvParams);
                    tv.setTextColor(textColor);
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                    tv.setLineSpacing(Math.round(3 * density), 1.0f);
                    tv.setTextIsSelectable(true);

                    CharSequence formatted = message.isError()
                            ? block.content
                            : MarkdownRenderer.formatTextBlock(block.content, inlineCodeBg, listIndentPx);
                    tv.setText(formatted);
                    container.addView(tv);
                }
            }
        }

        private void copyToClipboard(@NonNull Context context, @NonNull String code) {
            ClipboardManager clipboard =
                    (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("code", code));
                Toast.makeText(context, R.string.msg_code_copied, Toast.LENGTH_SHORT).show();
            }
        }
    }
}
