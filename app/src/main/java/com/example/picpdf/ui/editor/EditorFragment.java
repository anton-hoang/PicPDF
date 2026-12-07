package com.example.picpdf.ui.editor;

import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.os.BundleCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.example.picpdf.R;
import com.example.picpdf.data.model.PageItem;
import com.example.picpdf.data.model.PdfOptions;
import com.example.picpdf.databinding.FragmentEditorBinding;
import com.example.picpdf.ui.result.ResultFragment;
import com.google.android.material.snackbar.Snackbar;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Màn hình chỉnh sửa danh sách ảnh trước khi tạo PDF:
 * - Nhận danh sách Uri ban đầu từ HomeFragment qua Bundle.
 * - Hiển thị lưới thumbnail (GridLayoutManager) hỗ trợ kéo thả đổi vị trí (ItemTouchHelper).
 * - Cho phép xoay 90°, xóa ảnh và chọn thêm ảnh bằng Photo Picker.
 */
public class EditorFragment extends Fragment {

    public static final String ARG_IMAGE_URIS = "arg_image_uris";
    private static final int GRID_SPAN_COUNT = 2;

    private FragmentEditorBinding binding;
    private EditorViewModel viewModel;
    private PageAdapter pageAdapter;
    private boolean isDragging = false;

    // Launcher Photo Picker cho phép chọn thêm nhiều ảnh cùng lúc (không cần xin quyền bộ nhớ)
    private final ActivityResultLauncher<PickVisualMediaRequest> pickMoreImagesLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.PickMultipleVisualMedia(),
                    uris -> {
                        if (uris != null && !uris.isEmpty() && viewModel != null) {
                            viewModel.addImages(uris);
                        }
                    }
            );

    /**
     * Hàm tiện ích giúp HomeFragment đóng gói danh sách Uri vào Bundle khi điều hướng sang EditorFragment.
     */
    @NonNull
    public static Bundle createArgs(@NonNull ArrayList<Uri> imageUris) {
        Bundle args = new Bundle();
        args.putParcelableArrayList(ARG_IMAGE_URIS, imageUris);
        return args;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentEditorBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewModel = new ViewModelProvider(this).get(EditorViewModel.class);

        // Đọc danh sách Uri được truyền từ HomeFragment (tương thích an toàn từ API 24 đến mới nhất)
        if (getArguments() != null) {
            ArrayList<Uri> initialUris = BundleCompat.getParcelableArrayList(
                    getArguments(),
                    ARG_IMAGE_URIS,
                    Uri.class
            );
            viewModel.initPagesIfNeeded(initialUris);
        }

        setupRecyclerView();
        setupButtons();
        observePages();
        observeExportState();
    }

    private void setupRecyclerView() {
        pageAdapter = new PageAdapter(new PageAdapter.OnPageActionListener() {
            @Override
            public void onRotateClick(@NonNull PageItem item) {
                viewModel.rotatePage(item.getId());
            }

            @Override
            public void onDeleteClick(@NonNull PageItem item) {
                viewModel.removePage(item.getId());
            }
        });

        binding.rvPages.setLayoutManager(new GridLayoutManager(requireContext(), GRID_SPAN_COUNT));
        binding.rvPages.setAdapter(pageAdapter);
        binding.rvPages.setHasFixedSize(true);

        // Gắn ItemTouchHelper hỗ trợ kéo thả đổi thứ tự theo 4 hướng trên GridLayoutManager
        ItemTouchHelper itemTouchHelper = new ItemTouchHelper(createDragCallback());
        itemTouchHelper.attachToRecyclerView(binding.rvPages);
    }

    @NonNull
    private ItemTouchHelper.SimpleCallback createDragCallback() {
        int dragDirs = ItemTouchHelper.UP
                | ItemTouchHelper.DOWN
                | ItemTouchHelper.LEFT
                | ItemTouchHelper.RIGHT;

        return new ItemTouchHelper.SimpleCallback(dragDirs, 0) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder viewHolder,
                                  @NonNull RecyclerView.ViewHolder target) {
                int fromPos = viewHolder.getBindingAdapterPosition();
                int toPos = target.getBindingAdapterPosition();
                if (fromPos == RecyclerView.NO_POSITION || toPos == RecyclerView.NO_POSITION) {
                    return false;
                }
                viewModel.movePage(fromPos, toPos);
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                // Không dùng thao tác vuốt để xóa (đã có nút Xóa rõ ràng trên từng thẻ)
            }

            @Override
            public void onSelectedChanged(@Nullable RecyclerView.ViewHolder viewHolder,
                                          int actionState) {
                super.onSelectedChanged(viewHolder, actionState);
                // Hiệu ứng nổi nhẹ khi người dùng bắt đầu nhấn giữ để kéo ảnh
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                    isDragging = true;
                    viewHolder.itemView.setAlpha(0.85f);
                    viewHolder.itemView.setScaleX(1.04f);
                    viewHolder.itemView.setScaleY(1.04f);
                }
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                // Khôi phục trạng thái thẻ và cập nhật lại số thứ tự trang sau khi thả tay
                isDragging = false;
                viewHolder.itemView.setAlpha(1.0f);
                viewHolder.itemView.setScaleX(1.0f);
                viewHolder.itemView.setScaleY(1.0f);
                pageAdapter.refreshPageNumbers();
            }
        };
    }

    private void setupButtons() {
        // Mở Photo Picker để chọn thêm ảnh
        binding.btnAddImages.setOnClickListener(v ->
                pickMoreImagesLauncher.launch(
                        new PickVisualMediaRequest.Builder()
                                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                                .build()
                )
        );

        // Nút tạo PDF: chạy nền qua EditorViewModel -> PdfExporter và điều hướng sang ResultFragment
        binding.btnCreatePdf.setOnClickListener(v -> {
            List<PageItem> currentPages = viewModel.getPages().getValue();
            if (currentPages == null || currentPages.isEmpty()) {
                Snackbar.make(binding.getRoot(), R.string.msg_no_images_to_export, Snackbar.LENGTH_SHORT)
                        .show();
                return;
            }
            String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
            PdfOptions options = PdfOptions.createDefault("PicPDF_" + timestamp);
            viewModel.exportPdf(options);
        });
    }

    private void observeExportState() {
        viewModel.getExportState().observe(getViewLifecycleOwner(), state -> {
            if (state == null || binding == null) {
                return;
            }
            boolean isExporting = state.status == EditorViewModel.ExportState.Status.EXPORTING;
            binding.layoutExportProgress.setVisibility(isExporting ? View.VISIBLE : View.GONE);
            binding.btnAddImages.setEnabled(!isExporting);

            List<PageItem> pages = viewModel.getPages().getValue();
            boolean hasPages = pages != null && !pages.isEmpty();
            binding.btnCreatePdf.setEnabled(!isExporting && hasPages);

            switch (state.status) {
                case EXPORTING:
                    binding.progressExport.setMax(Math.max(1, state.totalPages));
                    binding.progressExport.setProgress(state.currentPage);
                    binding.tvExportStatus.setText(
                            getString(R.string.export_progress_text, state.currentPage, state.totalPages)
                    );
                    break;
                case SUCCESS:
                    if (state.result != null && isAdded()) {
                        Bundle args = ResultFragment.createArgs(state.result);
                        viewModel.resetExportState();
                        NavHostFragment.findNavController(this)
                                .navigate(R.id.action_editorFragment_to_resultFragment, args);
                    }
                    break;
                case ERROR:
                    String errorMsg = state.errorMessage != null
                            ? state.errorMessage
                            : getString(R.string.err_export_failed);
                    Snackbar.make(binding.getRoot(), errorMsg, Snackbar.LENGTH_LONG).show();
                    viewModel.resetExportState();
                    break;
                case IDLE:
                default:
                    break;
            }
        });
    }

    private void observePages() {
        viewModel.getPages().observe(getViewLifecycleOwner(), pages -> {
            boolean isEmpty = pages == null || pages.isEmpty();
            int count = isEmpty ? 0 : pages.size();

            // Cập nhật danh sách và đồng bộ lại số trang (tránh ngắt cử chỉ khi đang kéo thả)
            pageAdapter.submitList(pages, () -> {
                if (binding != null && !isDragging) {
                    pageAdapter.refreshPageNumbers();
                }
            });

            binding.tvPageCount.setText(getString(R.string.editor_page_count, count));
            binding.tvEmptyState.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
            binding.rvPages.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
            binding.btnCreatePdf.setEnabled(!isEmpty);
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // Gỡ Adapter khỏi RecyclerView và xóa binding để tránh memory leak khi Fragment nằm trong back stack
        if (binding != null) {
            binding.rvPages.setAdapter(null);
        }
        binding = null;
    }
}
