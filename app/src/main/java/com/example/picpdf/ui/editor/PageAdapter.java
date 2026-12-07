package com.example.picpdf.ui.editor;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.resource.bitmap.CenterCrop;
import com.example.picpdf.data.model.PageItem;
import com.example.picpdf.databinding.ItemPageBinding;
import com.example.picpdf.utils.RotateTransformation;

import java.util.List;

/**
 * Adapter hiển thị lưới thumbnail các trang ảnh bằng ListAdapter + DiffUtil.
 * Giới hạn kích thước giải mã ảnh bằng Glide.override() để tránh OutOfMemoryError.
 */
public class PageAdapter extends ListAdapter<PageItem, PageAdapter.PageViewHolder> {

    // Kích thước thumbnail tối đa (pixel) giúp tiết kiệm RAM khi người dùng chọn hàng chục ảnh lớn
    private static final int THUMBNAIL_WIDTH = 360;
    private static final int THUMBNAIL_HEIGHT = 480;

    // Payload cập nhật riêng nhãn số trang sau khi kéo thả mà không phải tải lại ảnh Glide
    private static final String PAYLOAD_PAGE_NUMBER = "payload_page_number";

    public interface OnPageActionListener {
        void onRotateClick(@NonNull PageItem item);

        void onDeleteClick(@NonNull PageItem item);
    }

    private final OnPageActionListener listener;

    public PageAdapter(@NonNull OnPageActionListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    private static final DiffUtil.ItemCallback<PageItem> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<PageItem>() {
                @Override
                public boolean areItemsTheSame(@NonNull PageItem oldItem,
                                               @NonNull PageItem newItem) {
                    return oldItem.getId().equals(newItem.getId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull PageItem oldItem,
                                                  @NonNull PageItem newItem) {
                    return oldItem.equals(newItem);
                }
            };

    @NonNull
    @Override
    public PageViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemPageBinding binding = ItemPageBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new PageViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull PageViewHolder holder, int position) {
        holder.bind(getItem(position), position);
    }

    @Override
    public void onBindViewHolder(@NonNull PageViewHolder holder,
                                 int position,
                                 @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.contains(PAYLOAD_PAGE_NUMBER)) {
            // Chỉ cập nhật lại số thứ tự trang, giữ nguyên ảnh đã tải
            holder.bindPageNumber(position);
        } else {
            super.onBindViewHolder(holder, position, payloads);
        }
    }

    /**
     * Cập nhật lại nhãn số thứ tự (1, 2, 3...) cho toàn bộ item sau khi kết thúc kéo thả hoặc xóa.
     */
    public void refreshPageNumbers() {
        notifyItemRangeChanged(0, getItemCount(), PAYLOAD_PAGE_NUMBER);
    }

    class PageViewHolder extends RecyclerView.ViewHolder {

        private final ItemPageBinding binding;

        PageViewHolder(@NonNull ItemPageBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull PageItem item, int position) {
            bindPageNumber(position);

            // Tải thumbnail nhẹ bằng Glide: giới hạn kích thước giải mã (override) và cache hợp lý
            if (item.getRotation() == 0) {
                Glide.with(binding.ivThumbnail)
                        .load(item.getUri())
                        .override(THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT)
                        .centerCrop()
                        .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
                        .dontAnimate()
                        .into(binding.ivThumbnail);
            } else {
                Glide.with(binding.ivThumbnail)
                        .load(item.getUri())
                        .override(THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT)
                        .transform(new RotateTransformation(item.getRotation()), new CenterCrop())
                        .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
                        .dontAnimate()
                        .into(binding.ivThumbnail);
            }

            binding.btnRotate.setOnClickListener(v -> {
                int adapterPos = getBindingAdapterPosition();
                if (adapterPos != RecyclerView.NO_POSITION) {
                    listener.onRotateClick(getItem(adapterPos));
                }
            });

            binding.btnDelete.setOnClickListener(v -> {
                int adapterPos = getBindingAdapterPosition();
                if (adapterPos != RecyclerView.NO_POSITION) {
                    listener.onDeleteClick(getItem(adapterPos));
                }
            });
        }

        void bindPageNumber(int position) {
            binding.tvPageNumber.setText(String.valueOf(position + 1));
        }
    }
}
