package com.example.picpdf.ui.home;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import com.example.picpdf.R;
import com.example.picpdf.databinding.FragmentHomeBinding;
import com.example.picpdf.ui.editor.EditorFragment;
import com.google.android.material.snackbar.Snackbar;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanner;
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult;

import java.util.ArrayList;
import java.util.List;

/**
 * Màn hình chính của PicPDF:
 * - Chọn nhiều ảnh từ thư viện bằng Photo Picker (PickMultipleVisualMedia).
 * - Quét tài liệu nhiều trang bằng ML Kit Document Scanner (GmsDocumentScanning).
 * Cả hai luồng đều chuyển danh sách Uri sang EditorFragment để sắp xếp và xuất PDF.
 */
public class HomeFragment extends Fragment {

    private static final int MAX_SCAN_PAGES = 50;

    private FragmentHomeBinding binding;
    private GmsDocumentScanner documentScanner;

    // 1. Launcher chọn nhiều ảnh từ thư viện (Photo Picker)
    private final ActivityResultLauncher<PickVisualMediaRequest> pickImagesLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.PickMultipleVisualMedia(),
                    uris -> {
                        if (uris != null && !uris.isEmpty()) {
                            navigateToEditor(new ArrayList<>(uris));
                        }
                    }
            );

    // 2. Launcher nhận kết quả từ ML Kit Document Scanner (IntentSenderRequest)
    private final ActivityResultLauncher<IntentSenderRequest> documentScannerLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartIntentSenderForResult(),
                    activityResult -> {
                        int resultCode = activityResult.getResultCode();

                        // Người dùng nhấn hủy trong lúc quét
                        if (resultCode == Activity.RESULT_CANCELED) {
                            showSnackbar(getString(R.string.msg_scan_cancelled));
                            return;
                        }

                        if (resultCode != Activity.RESULT_OK || activityResult.getData() == null) {
                            showSnackbar(getString(R.string.msg_scan_empty));
                            return;
                        }

                        GmsDocumentScanningResult result =
                                GmsDocumentScanningResult.fromActivityResultIntent(activityResult.getData());

                        if (result == null || result.getPages() == null || result.getPages().isEmpty()) {
                            showSnackbar(getString(R.string.msg_scan_empty));
                            return;
                        }

                        // Lấy danh sách Uri ảnh đã quét (đã cắt viền & áp bộ lọc) đưa thẳng sang EditorFragment
                        ArrayList<Uri> scannedUris = new ArrayList<>();
                        List<GmsDocumentScanningResult.Page> pages = result.getPages();
                        for (GmsDocumentScanningResult.Page page : pages) {
                            scannedUris.add(page.getImageUri());
                        }
                        navigateToEditor(scannedUris);
                    }
            );

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentHomeBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        initDocumentScanner();
        setupButtons();
    }

    /**
     * Cấu hình ML Kit Document Scanner:
     * - Cho phép quét nhiều trang (tối đa MAX_SCAN_PAGES).
     * - SCANNER_MODE_FULL: bật đầy đủ tính năng tự động bắt viền, cắt chỉnh góc, bộ lọc màu/đen trắng & làm sạch.
     * - RESULT_FORMAT_JPEG: trả về danh sách ảnh JPEG để người dùng tiếp tục sắp xếp/xuất PDF trong EditorFragment.
     */
    private void initDocumentScanner() {
        GmsDocumentScannerOptions options = new GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(MAX_SCAN_PAGES)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build();

        documentScanner = GmsDocumentScanning.getClient(options);
    }

    private void setupButtons() {
        binding.btnPickImages.setOnClickListener(v ->
                pickImagesLauncher.launch(
                        new PickVisualMediaRequest.Builder()
                                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                                .build()
                )
        );

        binding.btnScanDocument.setOnClickListener(v -> startDocumentScan());

        binding.btnAiChat.setOnClickListener(v -> {
            if (isAdded()) {
                NavHostFragment.findNavController(this)
                        .navigate(R.id.action_homeFragment_to_chatFragment);
            }
        });
    }

    /**
     * Khởi chạy giao diện quét tài liệu của ML Kit.
     * Không cần xin quyền CAMERA trong Manifest vì Google Play Services tự đảm nhận Activity quét.
     */
    private void startDocumentScan() {
        if (documentScanner == null || !isAdded()) {
            return;
        }

        documentScanner.getStartScanIntent(requireActivity())
                .addOnSuccessListener(intentSender -> {
                    if (!isAdded()) {
                        return;
                    }
                    IntentSenderRequest request =
                            new IntentSenderRequest.Builder(intentSender).build();
                    documentScannerLauncher.launch(request);
                })
                .addOnFailureListener(e -> {
                    // Xử lý lỗi (ví dụ: thiết bị thiếu Google Play Services hoặc RAM quá thấp)
                    String detail = e.getLocalizedMessage() != null
                            ? e.getLocalizedMessage()
                            : getString(R.string.msg_scan_error_generic);
                    showSnackbar(getString(R.string.msg_scan_failed, detail));
                });
    }

    private void navigateToEditor(@NonNull ArrayList<Uri> imageUris) {
        if (!isAdded()) {
            return;
        }
        Bundle args = EditorFragment.createArgs(imageUris);
        NavHostFragment.findNavController(this)
                .navigate(R.id.action_homeFragment_to_editorFragment, args);
    }

    private void showSnackbar(@NonNull String message) {
        if (binding != null) {
            Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
