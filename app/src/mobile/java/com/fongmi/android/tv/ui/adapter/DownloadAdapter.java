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
 * 离线下载列表适配器：一级模式展示剧集文件夹或单集，二级模式展示该剧各集
 */
public class DownloadAdapter extends RecyclerView.Adapter<DownloadAdapter.ViewHolder> {

    private final List<Entry> mItems = new ArrayList<>();
    private final OnClickListener mListener;

    public DownloadAdapter(OnClickListener listener) {
        this.mListener = listener;
    }

    public interface OnClickListener {

        void onItemClick(Download item);

        void onItemDelete(Download item);

        void onGroupClick(Group group);

        void onGroupDelete(Group group);
    }

    public static class Group {

        public final String seriesName;
        public final List<Download> items;

        public Group(String seriesName, List<Download> items) {
            this.seriesName = seriesName;
            this.items = items;
        }

        public Download first() {
            return items.get(0);
        }

        public int completedCount() {
            int count = 0;
            for (Download item : items) if (item.isCompleted()) count++;
            return count;
        }

        public int activeCount() {
            int count = 0;
            for (Download item : items) {
                if (item.isDownloading() || item.getStatus() == Download.STATE_PENDING) count++;
            }
            return count;
        }

        public long totalBytes() {
            long bytes = 0;
            for (Download item : items) {
                bytes += item.getTotalSize() > 0 ? item.getTotalSize() : item.getDownloadedSize();
            }
            return bytes;
        }

        public long totalSpeed() {
            long speed = 0;
            for (Download item : items) {
                if (item.isDownloading()) speed += item.getSpeed();
            }
            return speed;
        }

        public int avgProgress() {
            int sum = 0;
            for (Download item : items) sum += item.isCompleted() ? 100 : item.getProgress();
            return items.isEmpty() ? 0 : sum / items.size();
        }
    }

    public static class Entry {

        public final Download item;
        public final Group group;

        public static Entry ofItem(Download item) {
            return new Entry(item, null);
        }

        public static Entry ofGroup(Group group) {
            return new Entry(null, group);
        }

        private Entry(Download item, Group group) {
            this.item = item;
            this.group = group;
        }

        public boolean isGroup() {
            return group != null;
        }
    }

    public void setEntries(List<Entry> entries) {
        mItems.clear();
        if (entries != null) mItems.addAll(entries);
        notifyDataSetChanged();
    }

    public void clear() {
        int count = mItems.size();
        mItems.clear();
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
        Entry entry = mItems.get(position);
        AdapterDownloadBinding binding = holder.binding;
        Context context = binding.getRoot().getContext();
        if (entry.isGroup()) bindGroup(context, binding, entry.group);
        else bindItem(context, binding, entry.item);
    }

    private void bindGroup(Context context, AdapterDownloadBinding binding, Group group) {
        Download first = group.first();
        int total = group.items.size();
        int done = group.completedCount();
        int active = group.activeCount();

        binding.name.setText(group.seriesName);
        ImgUtil.load(group.seriesName, first.getVodPic(), binding.image);

        if (active > 0) {
            binding.progress.setVisibility(View.VISIBLE);
            binding.progress.setProgress(group.avgProgress());
            binding.status.setText(context.getString(R.string.download_group_summary_downloading, total, done, active));
            long speed = group.totalSpeed();
            binding.size.setText(speed > 0 ? Formatter.formatFileSize(context, speed) + "/s" : formatBytes(context, group.totalBytes()));
        } else {
            binding.progress.setVisibility(View.GONE);
            binding.status.setText(context.getString(R.string.download_group_summary, total, done));
            binding.size.setText(formatBytes(context, group.totalBytes()));
        }

        binding.action.setImageResource(R.drawable.ic_action_more);
        binding.action.setOnClickListener(v -> mListener.onGroupClick(group));
        binding.getRoot().setOnClickListener(v -> mListener.onGroupClick(group));
        binding.getRoot().setOnLongClickListener(v -> {
            mListener.onGroupDelete(group);
            return true;
        });
    }

    private void bindItem(Context context, AdapterDownloadBinding binding, Download item) {
        binding.name.setText(item.getVodName());
        binding.progress.setProgress(item.getProgress());
        binding.progress.setVisibility(item.isCompleted() ? View.GONE : View.VISIBLE);
        binding.status.setText(formatStatus(context, item));
        binding.size.setText(formatMeta(context, item));
        ImgUtil.load(item.getVodName(), item.getVodPic(), binding.image);

        if (item.isCompleted()) {
            binding.action.setImageResource(R.drawable.ic_action_delete);
            binding.action.setOnClickListener(v -> mListener.onItemDelete(item));
        } else if (item.isDownloading()) {
            binding.action.setImageResource(androidx.media3.ui.R.drawable.exo_icon_pause);
            binding.action.setOnClickListener(v -> mListener.onItemClick(item));
        } else {
            binding.action.setImageResource(androidx.media3.ui.R.drawable.exo_icon_play);
            binding.action.setOnClickListener(v -> mListener.onItemClick(item));
        }

        binding.getRoot().setOnClickListener(v -> mListener.onItemClick(item));
        binding.getRoot().setOnLongClickListener(v -> {
            mListener.onItemDelete(item);
            return true;
        });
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
        return formatBytes(context, bytes);
    }

    private String formatBytes(Context context, long bytes) {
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
