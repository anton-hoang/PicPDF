package com.example.picpdf.ui.result;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.core.os.BundleCompat;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import com.example.picpdf.R;
import com.example.picpdf.data.model.PdfResult;
import com.example.picpdf.databinding.FragmentResultBinding;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Màn hình hiển thị kết quả sau khi tạo PDF:
 * - Xem trước trang đầu tiên bằng PdfRenderer trên luồng nền (ExecutorService).
 * - Hiển thị tên file, dung lượng, số trang.
 * - Hỗ trợ Mở (ACTION_VIEW), Chia sẻ (ACTION_SEND + FileProvider), Đổi tên và Tạo PDF mới.
 */
public class ResultFragment extends Fragment {

    public static final String ARG_PDF_URI = "arg_pdf_uri";
    public static final String ARG_FILE_NAME = "arg_file_name";
    public static final String ARG_PAGE_COUNT = "arg_page_count";
    public static final String ARG_FILE_SIZE = "arg_file_size";

    private static final String MIME_TYPE_PDF = "application/pdf";
    private static final int PREVIEW_MAX_WIDTH_PX = 720;

    private FragmentResultBinding binding;
    private final ExecutorService previewExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Nullable
    private Uri currentPdfUri;
    private String currentFileName = "";
    private int pageCount = 0;
    private long fileSizeBytes = 0L;

    @Nullable
    private Bitmap previewBitmap;

    /**
     * Hàm tiện ích giúp EditorFragment đóng gói PdfResult vào Bundle khi điều hướng sang ResultFragment.
     */
    @NonNull
    public static Bundle createArgs(@NonNull PdfResult result) {
        Bundle args = new Bundle();
        args.putParcelable(ARG_PDF_URI, result.getFileUri());
        args.putString(ARG_FILE_NAME, result.getFileName());
        args.putInt(ARG_PAGE_COUNT, result.getPageCount());
        args.putLong(ARG_FILE_SIZE, result.getFileSizeBytes());
        return args;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentResultBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // Ưu tiên khôi phục trạng thái đã đổi tên/nén khi xoay màn hình
        readStateOrArguments(savedInstanceState);
        bindFileInfo();
        setupButtons();
        setupCompressResultListener();
        loadFirstPagePreview();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putParcelable(ARG_PDF_URI, currentPdfUri);
        outState.putString(ARG_FILE_NAME, currentFileName);
        outState.putInt(ARG_PAGE_COUNT, pageCount);
        outState.putLong(ARG_FILE_SIZE, fileSizeBytes);
    }

    private void readStateOrArguments(@Nullable Bundle savedInstanceState) {
        Bundle source = savedInstanceState != null ? savedInstanceState : getArguments();
        if (source == null) {
            return;
        }
        currentPdfUri = BundleCompat.getParcelable(source, ARG_PDF_URI, Uri.class);
        currentFileName = source.getString(ARG_FILE_NAME, "PicPDF.pdf");
        pageCount = source.getInt(ARG_PAGE_COUNT, 0);
        fileSizeBytes = source.getLong(ARG_FILE_SIZE, 0L);
    }

    private void bindFileInfo() {
        binding.tvFileName.setText(currentFileName);
        binding.tvFileSize.setText(Formatter.formatShortFileSize(requireContext(), fileSizeBytes));
        binding.tvPageCount.setText(getString(R.string.result_page_count, pageCount));
    }

    private void setupButtons() {
        binding.btnOpen.setOnClickListener(v -> openPdfWithExternalApp());
        binding.btnShare.setOnClickListener(v -> sharePdfFile());
        binding.btnRename.setOnClickListener(v -> showRenameDialog());
        binding.btnCompress.setOnClickListener(v -> {
            if (currentPdfUri != null) {
                CompressPdfBottomSheet.newInstance(currentPdfUri, currentFileName)
                        .show(getParentFragmentManager(), CompressPdfBottomSheet.TAG);
            }
        });
        binding.btnNewPdf.setOnClickListener(v ->
                NavHostFragment.findNavController(this)
                        .navigate(R.id.action_resultFragment_to_homeFragment)
        );
    }

    private void setupCompressResultListener() {
        getParentFragmentManager().setFragmentResultListener(
                CompressPdfBottomSheet.REQUEST_KEY,
                getViewLifecycleOwner(),
                (requestKey, bundle) -> {
                    Uri newUri = BundleCompat.getParcelable(
                            bundle, CompressPdfBottomSheet.RESULT_URI, Uri.class);
                    String newName = bundle.getString(CompressPdfBottomSheet.RESULT_FILE_NAME);
                    long newSize = bundle.getLong(CompressPdfBottomSheet.RESULT_FILE_SIZE, fileSizeBytes);
                    String message = bundle.getString(CompressPdfBottomSheet.RESULT_MESSAGE, "");

                    if (newUri != null && newName != null) {
                        currentPdfUri = newUri;
                        currentFileName = newName;
                        fileSizeBytes = newSize;
                        bindFileInfo();
                        loadFirstPagePreview();
                    }
                    if (binding != null && !message.isEmpty()) {
                        Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
                    }
                }
        );
    }

    // ==================== RENDER PREVIEW TRANG ĐẦU BẰNG PDFRENDERER ====================

    private void loadFirstPagePreview() {
        if (currentPdfUri == null) {
            binding.progressPreview.setVisibility(View.GONE);
            return;
        }

        final Context appContext = requireContext().getApplicationContext();
        final Uri targetUri = currentPdfUri;

        binding.progressPreview.setVisibility(View.VISIBLE);

        previewExecutor.execute(() -> {
            Bitmap rendered = renderFirstPage(appContext, targetUri);
            mainHandler.post(() -> {
                if (binding == null) {
                    if (rendered != null && !rendered.isRecycled()) {
                        rendered.recycle();
                    }
                    return;
                }
                binding.progressPreview.setVisibility(View.GONE);
                if (rendered != null) {
                    recyclePreviewBitmap();
                    previewBitmap = rendered;
                    binding.ivPdfPreview.setImageBitmap(rendered);
                } else {
                    Snackbar.make(binding.getRoot(), R.string.msg_preview_failed, Snackbar.LENGTH_SHORT)
                            .show();
                }
            });
        });
    }

    @Nullable
    private Bitmap renderFirstPage(@NonNull Context context, @NonNull Uri pdfUri) {
        try (ParcelFileDescriptor pfd = openPdfDescriptor(context, pdfUri)) {
            if (pfd == null) {
                return null;
            }
            try (PdfRenderer renderer = new PdfRenderer(pfd)) {
                if (renderer.getPageCount() <= 0) {
                    return null;
                }
                try (PdfRenderer.Page page = renderer.openPage(0)) {
                    // Tính kích thước preview giới hạn theo PREVIEW_MAX_WIDTH_PX để tiết kiệm RAM
                    int pageWidth = Math.max(1, page.getWidth());
                    int pageHeight = Math.max(1, page.getHeight());
                    float scale = (float) PREVIEW_MAX_WIDTH_PX / pageWidth;
                    int bmpWidth = PREVIEW_MAX_WIDTH_PX;
                    int bmpHeight = Math.max(1, Math.round(pageHeight * scale));

                    Bitmap bitmap = Bitmap.createBitmap(bmpWidth, bmpHeight, Bitmap.Config.ARGB_8888);
                    // Tô nền trắng vì PdfRenderer không tự tô nền cho vùng trong suốt
                    Canvas canvas = new Canvas(bitmap);
                    canvas.drawColor(Color.WHITE);

                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    return bitmap;
                }
            }
        } catch (IOException | SecurityException e) {
            return null;
        }
    }

    @Nullable
    private ParcelFileDescriptor openPdfDescriptor(@NonNull Context context, @NonNull Uri uri)
            throws IOException {
        if (ContentResolver.SCHEME_FILE.equals(uri.getScheme()) && uri.getPath() != null) {
            return ParcelFileDescriptor.open(new File(uri.getPath()), ParcelFileDescriptor.MODE_READ_ONLY);
        }
        return context.getContentResolver().openFileDescriptor(uri, "r");
    }

    // ==================== MỞ & CHIA SẺ FILE PDF (FILEPROVIDER) ====================

    /**
     * Chuyển đổi file:// Uri (Android 7 - 9) sang content:// Uri thông qua FileProvider.
     * Với content:// Uri từ MediaStore (Android 10+) thì giữ nguyên.
     */
    @Nullable
    private Uri resolveShareableUri() {
        if (currentPdfUri == null) {
            return null;
        }
        if (ContentResolver.SCHEME_FILE.equals(currentPdfUri.getScheme())
                && currentPdfUri.getPath() != null) {
            Context context = requireContext();
            File pdfFile = new File(currentPdfUri.getPath());
            String authority = context.getPackageName() + ".fileprovider";
            return FileProvider.getUriForFile(context, authority, pdfFile);
        }
        return currentPdfUri;
    }

    private void openPdfWithExternalApp() {
        Uri shareableUri = resolveShareableUri();
        if (shareableUri == null) {
            return;
        }

        Intent viewIntent = new Intent(Intent.ACTION_VIEW);
        viewIntent.setDataAndType(shareableUri, MIME_TYPE_PDF);
        viewIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        try {
            startActivity(viewIntent);
        } catch (ActivityNotFoundException e) {
            Snackbar.make(binding.getRoot(), R.string.msg_no_pdf_viewer, Snackbar.LENGTH_LONG)
                    .show();
        }
    }

    private void sharePdfFile() {
        Uri shareableUri = resolveShareableUri();
        if (shareableUri == null) {
            return;
        }

        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.setType(MIME_TYPE_PDF);
        shareIntent.putExtra(Intent.EXTRA_STREAM, shareableUri);
        shareIntent.putExtra(Intent.EXTRA_SUBJECT, currentFileName);
        shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        // Gắn ClipData giúp Android 10+ hiển thị bản xem trước file trong bảng Share Sheet
        shareIntent.setClipData(ClipData.newRawUri(currentFileName, shareableUri));

        try {
            startActivity(Intent.createChooser(shareIntent, getString(R.string.share_pdf_chooser_title)));
        } catch (ActivityNotFoundException e) {
            Snackbar.make(binding.getRoot(), R.string.msg_share_failed, Snackbar.LENGTH_SHORT)
                    .show();
        }
    }

    // ==================== ĐỔI TÊN FILE (MATERIAL ALERT DIALOG) ====================

    private void showRenameDialog() {
        Context context = requireContext();

        TextInputLayout inputLayout = new TextInputLayout(context);
        inputLayout.setHint(getString(R.string.dialog_rename_hint));
        inputLayout.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);

        TextInputEditText editText = new TextInputEditText(inputLayout.getContext());
        String nameWithoutExt = currentFileName.toLowerCase(Locale.ROOT).endsWith(".pdf")
                ? currentFileName.substring(0, currentFileName.length() - 4)
                : currentFileName;
        editText.setText(nameWithoutExt);
        editText.setSingleLine(true);
        editText.selectAll();
        inputLayout.addView(editText);

        // Tạo khung chứa có lề ngang cho ô nhập trong Dialog
        int horizontalMargin = Math.round(20 * getResources().getDisplayMetrics().density);
        int topMargin = Math.round(12 * getResources().getDisplayMetrics().density);
        FrameLayout container = new FrameLayout(context);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        params.setMargins(horizontalMargin, topMargin, horizontalMargin, 0);
        inputLayout.setLayoutParams(params);
        container.addView(inputLayout);

        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.dialog_rename_title)
                .setView(container)
                .setNegativeButton(R.string.dialog_action_cancel, null)
                .setPositiveButton(R.string.dialog_action_save, (dialog, which) -> {
                    String rawName = editText.getText() != null
                            ? editText.getText().toString().trim()
                            : "";
                    handleRename(rawName);
                })
                .show();
    }

    private void handleRename(@NonNull String rawName) {
        if (currentPdfUri == null) {
            return;
        }
        String sanitized = rawName.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (sanitized.isEmpty()) {
            Snackbar.make(binding.getRoot(), R.string.msg_rename_empty, Snackbar.LENGTH_SHORT)
                    .show();
            return;
        }

        String newFileName = sanitized.toLowerCase(Locale.ROOT).endsWith(".pdf")
                ? sanitized
                : sanitized + ".pdf";

        if (newFileName.equals(currentFileName)) {
            return;
        }

        boolean renamed = renamePdfFile(newFileName);
        if (renamed) {
            currentFileName = newFileName;
            binding.tvFileName.setText(currentFileName);
            Snackbar.make(
                    binding.getRoot(),
                    getString(R.string.msg_rename_success, currentFileName),
                    Snackbar.LENGTH_SHORT
            ).show();
        } else {
            Snackbar.make(binding.getRoot(), R.string.msg_rename_failed, Snackbar.LENGTH_SHORT)
                    .show();
        }
    }

    private boolean renamePdfFile(@NonNull String newFileName) {
        if (currentPdfUri == null) {
            return false;
        }

        // Trường hợp 1: Android 7 - 9 (file:// Uri)
        if (ContentResolver.SCHEME_FILE.equals(currentPdfUri.getScheme())
                && currentPdfUri.getPath() != null) {
            File oldFile = new File(currentPdfUri.getPath());
            File newFile = new File(oldFile.getParentFile(), newFileName);
            if (!newFile.exists() && oldFile.renameTo(newFile)) {
                currentPdfUri = Uri.fromFile(newFile);
                return true;
            }
            return false;
        }

        // Trường hợp 2: Android 10+ (content:// Uri qua MediaStore)
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, newFileName);
            int updatedRows = requireContext().getContentResolver()
                    .update(currentPdfUri, values, null, null);
            return updatedRows > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private void recyclePreviewBitmap() {
        if (previewBitmap != null && !previewBitmap.isRecycled()) {
            previewBitmap.recycle();
        }
        previewBitmap = null;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // Hủy các callback đang chờ trên Main Thread để tránh leak Fragment View
        mainHandler.removeCallbacksAndMessages(null);
        if (binding != null) {
            binding.ivPdfPreview.setImageDrawable(null);
        }
        recyclePreviewBitmap();
        binding = null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        previewExecutor.shutdown();
    }
}
