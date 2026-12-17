package com.example.picpdf.ui.chat;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.example.picpdf.databinding.FragmentChatBinding;

/**
 * Màn hình Chat Box AI dùng Gemini API (hỗ trợ hỏi đáp văn bản và gửi kèm ảnh qua Photo Picker).
 */
public class ChatFragment extends Fragment {

    private static final int PREVIEW_THUMB_PX = 200;

    private FragmentChatBinding binding;
    private ChatViewModel viewModel;
    private ChatAdapter chatAdapter;

    // Photo Picker chọn 1 ảnh để gửi kèm câu hỏi cho Gemini phân tích
    private final ActivityResultLauncher<PickVisualMediaRequest> pickImageLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.PickVisualMedia(),
                    uri -> {
                        if (uri != null && viewModel != null) {
                            viewModel.setPendingImage(uri);
                        }
                    }
            );

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentChatBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewModel = new ViewModelProvider(this).get(ChatViewModel.class);

        setupRecyclerView();
        setupInput();
        observeViewModel();
    }

    private void setupRecyclerView() {
        chatAdapter = new ChatAdapter();
        LinearLayoutManager layoutManager = new LinearLayoutManager(requireContext());
        layoutManager.setStackFromEnd(true);

        binding.rvMessages.setLayoutManager(layoutManager);
        binding.rvMessages.setAdapter(chatAdapter);

        // Tự động cuộn xuống tin mới nhất khi bàn phím bật lên làm thay đổi chiều cao danh sách
        binding.rvMessages.addOnLayoutChangeListener((v, left, top, right, bottom,
                                                     oldLeft, oldTop, oldRight, oldBottom) -> {
            if (bottom < oldBottom && chatAdapter.getItemCount() > 0) {
                binding.rvMessages.post(() -> {
                    if (binding != null && chatAdapter.getItemCount() > 0) {
                        binding.rvMessages.scrollToPosition(chatAdapter.getItemCount() - 1);
                    }
                });
            }
        });
    }

    private void setupInput() {
        binding.btnAttachImage.setOnClickListener(v ->
                pickImageLauncher.launch(
                        new PickVisualMediaRequest.Builder()
                                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                                .build()
                )
        );

        binding.btnRemoveImage.setOnClickListener(v -> viewModel.clearPendingImage());

        binding.chipSuggest1.setOnClickListener(v -> viewModel.sendMessage(binding.chipSuggest1.getText().toString()));
        binding.chipSuggest2.setOnClickListener(v -> viewModel.sendMessage(binding.chipSuggest2.getText().toString()));
        binding.chipSuggest3.setOnClickListener(v -> viewModel.sendMessage(binding.chipSuggest3.getText().toString()));

        binding.btnSend.setOnClickListener(v -> triggerSend());

        binding.etMessage.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                triggerSend();
                return true;
            }
            return false;
        });
    }

    private void triggerSend() {
        if (binding == null) {
            return;
        }
        String text = binding.etMessage.getText() != null
                ? binding.etMessage.getText().toString().trim()
                : "";
        if (text.isEmpty() && viewModel.getPendingImage().getValue() == null) {
            return;
        }
        binding.etMessage.setText("");
        viewModel.sendMessage(text);
    }

    private void observeViewModel() {
        viewModel.getMessages().observe(getViewLifecycleOwner(), messages -> {
            if (binding == null || messages == null) {
                return;
            }
            // Chỉ hiển thị gợi ý nhanh khi mới có lời chào ban đầu
            binding.scrollSuggestions.setVisibility(messages.size() <= 1 ? View.VISIBLE : View.GONE);
            chatAdapter.submitList(messages, () -> {
                if (binding != null && !messages.isEmpty()) {
                    binding.rvMessages.smoothScrollToPosition(messages.size() - 1);
                }
            });
        });

        viewModel.getPendingImage().observe(getViewLifecycleOwner(), uri -> {
            if (binding == null) {
                return;
            }
            if (uri != null) {
                binding.layoutAttachedPreview.setVisibility(View.VISIBLE);
                Glide.with(binding.ivAttachedPreview)
                        .load(uri)
                        .override(PREVIEW_THUMB_PX, PREVIEW_THUMB_PX)
                        .centerCrop()
                        .into(binding.ivAttachedPreview);
            } else {
                Glide.with(binding.ivAttachedPreview).clear(binding.ivAttachedPreview);
                binding.layoutAttachedPreview.setVisibility(View.GONE);
            }
        });

        viewModel.getIsLoading().observe(getViewLifecycleOwner(), isLoading -> {
            if (binding == null) {
                return;
            }
            boolean loading = Boolean.TRUE.equals(isLoading);
            binding.layoutTyping.setVisibility(loading ? View.VISIBLE : View.GONE);
            binding.btnSend.setEnabled(!loading);
            binding.btnAttachImage.setEnabled(!loading);
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (binding != null) {
            binding.rvMessages.setAdapter(null);
        }
        binding = null;
    }
}
