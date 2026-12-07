package com.example.picpdf.ui.editor;

import android.app.Application;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.picpdf.R;
import com.example.picpdf.data.model.PageItem;
import com.example.picpdf.data.model.PdfOptions;
import com.example.picpdf.data.model.PdfResult;
import com.example.picpdf.utils.PdfException;
import com.example.picpdf.utils.PdfExporter;

import java.util.ArrayList;
import java.util.List;

/**
 * ViewModel quản lý danh sách trang ảnh và trạng thái xuất PDF (ProgressBar / Thành công / Lỗi).
 * Kế thừa AndroidViewModel để truyền Application Context an toàn cho PdfExporter mà không leak Activity.
 */
public class EditorViewModel extends AndroidViewModel {

    /**
     * Trạng thái quá trình xuất PDF để Fragment lắng nghe và cập nhật ProgressBar / điều hướng.
     */
    public static class ExportState {
        public enum Status { IDLE, EXPORTING, SUCCESS, ERROR }

        @NonNull
        public final Status status;
        public final int currentPage;
        public final int totalPages;
        @Nullable
        public final PdfResult result;
        @Nullable
        public final String errorMessage;

        private ExportState(@NonNull Status status,
                            int currentPage,
                            int totalPages,
                            @Nullable PdfResult result,
                            @Nullable String errorMessage) {
            this.status = status;
            this.currentPage = currentPage;
            this.totalPages = totalPages;
            this.result = result;
            this.errorMessage = errorMessage;
        }

        public static ExportState idle() {
            return new ExportState(Status.IDLE, 0, 0, null, null);
        }

        public static ExportState exporting(int current, int total) {
            return new ExportState(Status.EXPORTING, current, total, null, null);
        }

        public static ExportState success(@NonNull PdfResult result) {
            return new ExportState(Status.SUCCESS, result.getPageCount(), result.getPageCount(), result, null);
        }

        public static ExportState error(@NonNull String message) {
            return new ExportState(Status.ERROR, 0, 0, null, message);
        }
    }

    private final MutableLiveData<List<PageItem>> pagesLiveData =
            new MutableLiveData<>(new ArrayList<>());

    private final MutableLiveData<ExportState> exportStateLiveData =
            new MutableLiveData<>(ExportState.idle());

    private final PdfExporter pdfExporter;

    // Cờ tránh nạp lại danh sách ban đầu từ Bundle khi Fragment bị tạo lại do xoay màn hình
    private boolean isInitialized = false;

    public EditorViewModel(@NonNull Application application) {
        super(application);
        this.pdfExporter = new PdfExporter(application);
    }

    @NonNull
    public LiveData<List<PageItem>> getPages() {
        return pagesLiveData;
    }

    @NonNull
    public LiveData<ExportState> getExportState() {
        return exportStateLiveData;
    }

    public void initPagesIfNeeded(@Nullable List<Uri> initialUris) {
        if (isInitialized) {
            return;
        }
        isInitialized = true;
        if (initialUris != null && !initialUris.isEmpty()) {
            addImages(initialUris);
        }
    }

    public void addImages(@NonNull List<Uri> newUris) {
        if (newUris.isEmpty()) {
            return;
        }
        List<PageItem> currentList = getCurrentListCopy();
        for (Uri uri : newUris) {
            if (uri != null) {
                currentList.add(new PageItem(uri));
            }
        }
        pagesLiveData.setValue(currentList);
    }

    public void rotatePage(@NonNull String pageId) {
        List<PageItem> currentList = getCurrentListCopy();
        for (int i = 0; i < currentList.size(); i++) {
            PageItem item = currentList.get(i);
            if (item.getId().equals(pageId)) {
                currentList.set(i, item.rotate90());
                pagesLiveData.setValue(currentList);
                return;
            }
        }
    }

    public void removePage(@NonNull String pageId) {
        List<PageItem> currentList = getCurrentListCopy();
        for (int i = 0; i < currentList.size(); i++) {
            if (currentList.get(i).getId().equals(pageId)) {
                currentList.remove(i);
                pagesLiveData.setValue(currentList);
                return;
            }
        }
    }

    public void movePage(int fromPosition, int toPosition) {
        List<PageItem> currentList = getCurrentListCopy();
        if (fromPosition < 0 || toPosition < 0
                || fromPosition >= currentList.size()
                || toPosition >= currentList.size()
                || fromPosition == toPosition) {
            return;
        }
        PageItem movedItem = currentList.remove(fromPosition);
        currentList.add(toPosition, movedItem);
        pagesLiveData.setValue(currentList);
    }

    /**
     * Gọi PdfExporter chạy nền để xuất PDF và đẩy tiến độ/kết quả lên LiveData.
     */
    public void exportPdf(@NonNull PdfOptions options) {
        List<PageItem> currentPages = pagesLiveData.getValue();
        if (currentPages == null || currentPages.isEmpty()) {
            exportStateLiveData.setValue(ExportState.error(
                    getApplication().getString(R.string.msg_no_images_to_export)
            ));
            return;
        }

        // Tránh người dùng nhấn xuất nhiều lần khi đang xử lý
        ExportState currentState = exportStateLiveData.getValue();
        if (currentState != null && currentState.status == ExportState.Status.EXPORTING) {
            return;
        }

        exportStateLiveData.setValue(ExportState.exporting(0, currentPages.size()));

        pdfExporter.export(currentPages, options, new PdfExporter.ExportCallback() {
            @Override
            public void onProgress(int currentPage, int totalPages) {
                exportStateLiveData.setValue(ExportState.exporting(currentPage, totalPages));
            }

            @Override
            public void onSuccess(@NonNull PdfResult result) {
                exportStateLiveData.setValue(ExportState.success(result));
            }

            @Override
            public void onError(@NonNull Exception e) {
                String msg = PdfException.toUserMessage(getApplication(), e);
                exportStateLiveData.setValue(ExportState.error(msg));
            }
        });
    }

    /**
     * Đặt lại trạng thái về IDLE sau khi Fragment đã xử lý xong (tránh điều hướng lặp lại khi Back).
     */
    public void resetExportState() {
        exportStateLiveData.setValue(ExportState.idle());
    }

    @NonNull
    private List<PageItem> getCurrentListCopy() {
        List<PageItem> value = pagesLiveData.getValue();
        return value != null ? new ArrayList<>(value) : new ArrayList<>();
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        pdfExporter.shutdown();
    }
}
