package com.example.picpdf.ui.result;

import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.os.BundleCompat;

import com.example.picpdf.R;
import com.example.picpdf.data.model.PdfResult;
import com.example.picpdf.databinding.BottomSheetCompressPdfBinding;
import com.example.picpdf.utils.PdfCompressor;
import com.example.picpdf.utils.PdfException;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.snackbar.Snackbar;

/**
 * BottomSheetDialogFragment cho phép người dùng nhập dung lượng mục tiêu (MB),
 * chạy PdfCompressor ở luồng nền, hiển thị tiến độ và trả kết quả về Fragment gọi qua FragmentResult.
 */
public class CompressPdfBottomSheet extends BottomSheetDialogFragment {

    public static final String TAG = "CompressPdfBottomSheet";
    public static final String REQUEST_KEY = "request_compress_pdf";

    public static final String RESULT_URI = "result_uri";
    public static final String RESULT_FILE_NAME = "result_file_name";
    public static final String RESULT_PAGE_COUNT = "result_page_count";
    public static final String RESULT_FILE_SIZE = "result_file_size";
    public static final String RESULT_TARGET_REACHED = "result_target_reached";
    public static final String RESULT_MESSAGE = "result_message";

    private static final String ARG_SOURCE_URI = "arg_source_uri";
    private static final String ARG_SOURCE_NAME = "arg_source_name";

    private static final double MIN_TARGET_MB = 0.1;
    private static final long BYTES_PER_MB = 1024L * 1024L;

    private BottomSheetCompressPdfBinding binding;
    private PdfCompressor pdfCompressor;
    private boolean isCompressing = false;

    @Nullable
    private Uri sourcePdfUri;
    private String sourceFileName = "PicPDF.pdf";

    @NonNull
    public static CompressPdfBottomSheet newInstance(@NonNull Uri sourcePdfUri,
                                                     @NonNull String sourceFileName) {
        CompressPdfBottomSheet sheet = new CompressPdfBottomSheet();
        Bundle args = new Bundle();
        args.putParcelable(ARG_SOURCE_URI, sourcePdfUri);
        args.putString(ARG_SOURCE_NAME, sourceFileName);
        sheet.setArguments(args);
        return sheet;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = BottomSheetCompressPdfBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (getArguments() != null) {
            sourcePdfUri = BundleCompat.getParcelable(getArguments(), ARG_SOURCE_URI, Uri.class);
            sourceFileName = getArguments().getString(ARG_SOURCE_NAME, "PicPDF.pdf");
        }

        if (pdfCompressor == null) {
            pdfCompressor = new PdfCompressor(requireContext());
        }

        setupInputAndChips();
        setupButtons();
    }

    private void setupInputAndChips() {
        // Xóa lỗi ngay khi người dùng gõ lại
        binding.etTargetSize.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                binding.tilTargetSize.setError(null);
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        // Gán nhanh dung lượng từ các Chip gợi ý
        binding.chip1mb.setOnClickListener(v -> setTargetInput("1"));
        binding.chip2mb.setOnClickListener(v -> setTargetInput("2"));
        binding.chip5mb.setOnClickListener(v -> setTargetInput("5"));
        binding.chip10mb.setOnClickListener(v -> setTargetInput("10"));
    }

    private void setTargetInput(@NonNull String value) {
        if (isCompressing) return;
        binding.etTargetSize.setText(value);
        binding.etTargetSize.setSelection(value.length());
        binding.tilTargetSize.setError(null);
    }

    private void setupButtons() {
        binding.btnCancel.setOnClickListener(v -> {
            if (isCompressing) {
                pdfCompressor.cancel();
            } else {
                dismiss();
            }
        });

        binding.btnCompress.setOnClickListener(v -> validateAndStartCompress());
    }

    private void validateAndStartCompress() {
        if (sourcePdfUri == null || isCompressing) {
            return;
        }

        String rawText = binding.etTargetSize.getText() != null
                ? binding.etTargetSize.getText().toString().trim().replace(',', '.')
                : "";

        double targetMb;
        try {
            targetMb = Double.parseDouble(rawText);
        } catch (NumberFormatException e) {
            binding.tilTargetSize.setError(getString(R.string.compress_error_invalid));
            return;
        }

        if (targetMb <= 0) {
            binding.tilTargetSize.setError(getString(R.string.compress_error_invalid));
            return;
        }
        if (targetMb < MIN_TARGET_MB) {
            binding.tilTargetSize.setError(getString(R.string.compress_error_too_small));
            return;
        }

        long targetBytes = Math.round(targetMb * BYTES_PER_MB);
        startCompression(targetBytes);
    }

    private void startCompression(long targetBytes) {
        setCompressingUi(true);

        pdfCompressor.compress(sourcePdfUri, sourceFileName, targetBytes, new PdfCompressor.CompressCallback() {
            @Override
            public void onProgress(int attempt, int maxAttempts, int currentPage, int totalPages) {
                if (binding == null) return;
                binding.tvProgressStatus.setText(
                        getString(R.string.compress_progress_text, attempt, maxAttempts, currentPage, totalPages)
                );
                binding.progressCompress.setMax(totalPages);
                binding.progressCompress.setProgress(currentPage);
            }

            @Override
            public void onSuccess(@NonNull PdfResult compressedResult) {
                if (!isAdded()) return;
                String formattedSize = Formatter.formatShortFileSize(
                        requireContext(),
                        compressedResult.getFileSizeBytes()
                );
                String msg = getString(
                        R.string.compress_success_msg,
                        compressedResult.getFileName(),
                        formattedSize
                );
                deliverResultAndDismiss(compressedResult, true, msg);
            }

            @Override
            public void onTargetNotReached(@NonNull PdfResult smallestResult, long targetSizeBytes) {
                if (!isAdded()) return;
                String targetStr = Formatter.formatShortFileSize(requireContext(), targetSizeBytes);
                String smallestStr = Formatter.formatShortFileSize(
                        requireContext(),
                        smallestResult.getFileSizeBytes()
                );
                String msg = getString(R.string.compress_not_reached_msg, targetStr, smallestStr);
                deliverResultAndDismiss(smallestResult, false, msg);
            }

            @Override
            public void onCancelled() {
                if (binding == null) return;
                setCompressingUi(false);
                Snackbar.make(binding.getRoot(), R.string.compress_cancelled_msg, Snackbar.LENGTH_SHORT)
                        .show();
            }

            @Override
            public void onError(@NonNull Exception e) {
                if (binding == null || !isAdded()) return;
                setCompressingUi(false);
                String detail = PdfException.toUserMessage(requireContext(), e);
                Snackbar.make(
                        binding.getRoot(),
                        getString(R.string.compress_failed_msg, detail),
                        Snackbar.LENGTH_LONG
                ).show();
            }
        });
    }

    private void setCompressingUi(boolean compressing) {
        isCompressing = compressing;
        setCancelable(!compressing);

        binding.tilTargetSize.setEnabled(!compressing);
        binding.chipGroupPresets.setEnabled(!compressing);
        binding.btnCompress.setEnabled(!compressing);
        binding.layoutProgress.setVisibility(compressing ? View.VISIBLE : View.GONE);
    }

    private void deliverResultAndDismiss(@NonNull PdfResult result,
                                         boolean targetReached,
                                         @NonNull String message) {
        Bundle resultBundle = new Bundle();
        resultBundle.putParcelable(RESULT_URI, result.getFileUri());
        resultBundle.putString(RESULT_FILE_NAME, result.getFileName());
        resultBundle.putInt(RESULT_PAGE_COUNT, result.getPageCount());
        resultBundle.putLong(RESULT_FILE_SIZE, result.getFileSizeBytes());
        resultBundle.putBoolean(RESULT_TARGET_REACHED, targetReached);
        resultBundle.putString(RESULT_MESSAGE, message);

        getParentFragmentManager().setFragmentResult(REQUEST_KEY, resultBundle);
        dismiss();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (pdfCompressor != null) {
            pdfCompressor.shutdown();
        }
    }
}
