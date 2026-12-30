package com.fongmi.android.tv.ui.adapter;

import android.content.Context;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Download;
import com.fongmi.android.tv.databinding.AdapterDownloadBinding;
import com.fongmi.android.tv.utils.ImgUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * 离线下载任务列表适配器
 */
public class DownloadAdapter extends RecyclerView.Adapter<DownloadAdapter.ViewHolder> {

    private final List<Download> mItems = new ArrayList<>();
    private final OnClickListener mListener;
    private boolean mDelete;

    public DownloadAdapter(OnClickListener listener) {
        this.mListener = listener;
    }

    public interface OnClickListener {

        void onItemClick(Download item);

        void onItemDelete(Download item);

        boolean onItemLongClick(Download item);
    }

    public boolean isDelete() {
        return mDelete;
    }

    public void setDelete(boolean delete) {
        if (mDelete == delete) return;
        mDelete = delete;
        notifyItemRangeChanged(0, mItems.size());
    }

    public void setItems(List<Download> items) {
        mItems.clear();
        if (items != null) mItems.addAll(items);
        notifyDataSetChanged();
    }

    public void upsert(Download item) {
        if (item == null) return;
        int index = mItems.indexOf(item);
        if (index >= 0) {
            mItems.set(index, item);
            notifyItemChanged(index);
        } else {
            mItems.add(0, item);
            notifyItemInserted(0);
        }
    }

    public void remove(Download item) {
        if (item == null) return;
        int index = mItems.indexOf(item);
        if (index < 0) return;
        mItems.remove(index);
        notifyItemRemoved(index);
    }

    public void clear() {
        int count = mItems.size();
        mItems.clear();
        mDelete = false;
        if (count > 0) notifyItemRangeRemoved(0, count);
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(AdapterDownloadBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Download item = mItems.get(position);
        AdapterDownloadBinding binding = holder.binding;
        Context context = binding.getRoot().getContext();

        binding.name.setText(item.getVodName());
        binding.progress.setProgress(item.getProgress());
        binding.progress.setVisibility(item.isCompleted() ? View.GONE : View.VISIBLE);
        binding.status.setText(formatStatus(context, item));
        binding.size.setText(formatMeta(context, item));
        ImgUtil.load(item.getVodName(), item.getVodPic(), binding.image);

        if (mDelete) {
            binding.action.setImageResource(R.drawable.ic_action_delete);
            binding.action.setOnClickListener(v -> mListener.onItemDelete(item));
        } else if (item.isCompleted()) {
            binding.action.setImageResource(R.drawable.ic_action_delete);
            binding.action.setOnClickListener(v -> mListener.onItemDelete(item));
        } else if (item.isDownloading()) {
            binding.action.setImageResource(androidx.media3.ui.R.drawable.exo_icon_pause);
            binding.action.setOnClickListener(v -> mListener.onItemClick(item));
        } else {
            binding.action.setImageResource(androidx.media3.ui.R.drawable.exo_icon_play);
            binding.action.setOnClickListener(v -> mListener.onItemClick(item));
        }

        binding.getRoot().setOnClickListener(v -> {
            if (mDelete) mListener.onItemDelete(item);
            else mListener.onItemClick(item);
        });
        binding.getRoot().setOnLongClickListener(v -> mListener.onItemLongClick(item));
    }

    private String formatStatus(Context context, Download item) {
        return switch (item.getStatus()) {
            case Download.STATE_PENDING -> context.getString(R.string.download_state_pending);
            case Download.STATE_DOWNLOADING -> context.getString(R.string.download_state_downloading) + " " + item.getProgress() + "%";
            case Download.STATE_PAUSED -> context.getString(R.string.download_state_paused) + " " + item.getProgress() + "%";
            case Download.STATE_ERROR -> TextUtils.isEmpty(item.getError())
                    ? context.getString(R.string.download_state_error)
                    : context.getString(R.string.download_state_error) + ": " + item.getError();
            case Download.STATE_COMPLETED -> context.getString(R.string.download_state_completed);
            default -> "";
        };
    }

    private String formatMeta(Context context, Download item) {
        if (item.isDownloading() && item.getSpeed() > 0) {
            return Formatter.formatFileSize(context, item.getSpeed()) + "/s";
        }
        long bytes = item.getTotalSize() > 0 ? item.getTotalSize() : item.getDownloadedSize();
        return bytes > 0 ? Formatter.formatFileSize(context, bytes) : "";
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterDownloadBinding binding;

        public ViewHolder(AdapterDownloadBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
