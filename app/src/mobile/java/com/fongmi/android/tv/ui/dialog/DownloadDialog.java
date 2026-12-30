package com.fongmi.android.tv.ui.dialog;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.databinding.AdapterEpisodeGridBinding;
import com.fongmi.android.tv.databinding.DialogDownloadBinding;
import com.fongmi.android.tv.ui.activity.DownloadActivity;
import com.fongmi.android.tv.ui.activity.VideoActivity;
import com.fongmi.android.tv.utils.Notify;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 批量选集下载弹窗，支持连续点击多集并一键入队下载
 */
public class DownloadDialog extends BaseBottomSheetDialog {

    private final List<Episode> episodes = new ArrayList<>();
    private final Set<Integer> selectedPositions = new HashSet<>();
    private DialogDownloadBinding binding;
    private SelectAdapter adapter;

    public static DownloadDialog create() {
        return new DownloadDialog();
    }

    public DownloadDialog episodes(List<Episode> items) {
        this.episodes.clear();
        if (items != null) this.episodes.addAll(items);
        return this;
    }

    public void show(FragmentActivity activity) {
        for (Fragment f : activity.getSupportFragmentManager().getFragments()) if (f instanceof DownloadDialog) return;
        show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogDownloadBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        for (int i = 0; i < episodes.size(); i++) {
            if (episodes.get(i).isSelected()) selectedPositions.add(i);
        }
        int span = calcSpanCount();
        binding.recycler.setLayoutManager(new GridLayoutManager(requireContext(), span));
        binding.recycler.setAdapter(adapter = new SelectAdapter());
        updateFooter();
    }

    @Override
    protected void initEvent() {
        binding.selectAll.setOnClickListener(v -> toggleSelectAll());
        binding.manage.setOnClickListener(v -> {
            dismiss();
            DownloadActivity.start(requireActivity());
        });
        binding.confirm.setOnClickListener(v -> submitDownload());
    }

    private int calcSpanCount() {
        int avg = (int) Math.ceil(episodes.stream().mapToInt(e -> e.getName().length()).average().orElse(0));
        if (avg >= 12) return 1;
        if (avg >= 8) return 2;
        if (avg >= 4) return 3;
        return 4;
    }

    private void toggleSelectAll() {
        if (selectedPositions.size() == episodes.size()) {
            selectedPositions.clear();
        } else {
            selectedPositions.clear();
            for (int i = 0; i < episodes.size(); i++) selectedPositions.add(i);
        }
        adapter.notifyDataSetChanged();
        updateFooter();
    }

    private void updateFooter() {
        int count = selectedPositions.size();
        binding.confirm.setText(getString(R.string.download_start_selected, count));
        binding.selectAll.setText(count == episodes.size() && !episodes.isEmpty() ? R.string.download_unselect_all : R.string.download_select_all);
    }

    private void submitDownload() {
        if (selectedPositions.isEmpty()) {
            Notify.show(R.string.download_batch_empty);
            return;
        }
        if (!(requireActivity() instanceof VideoActivity activity)) return;
        List<Episode> targets = new ArrayList<>();
        for (int i = 0; i < episodes.size(); i++) {
            if (selectedPositions.contains(i)) targets.add(episodes.get(i));
        }
        dismiss();
        activity.downloadEpisodes(targets);
    }

    private class SelectAdapter extends RecyclerView.Adapter<SelectAdapter.ViewHolder> {

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new ViewHolder(AdapterEpisodeGridBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            Episode item = episodes.get(position);
            boolean checked = selectedPositions.contains(position);
            holder.binding.text.setText(TextUtils.isEmpty(item.getName()) ? String.valueOf(position + 1) : item.getName());
            holder.binding.text.setSelected(checked);
            holder.binding.text.setActivated(checked);
            holder.binding.text.setOnClickListener(v -> {
                int pos = holder.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION) return;
                if (selectedPositions.contains(pos)) selectedPositions.remove(pos);
                else selectedPositions.add(pos);
                notifyItemChanged(pos);
                updateFooter();
            });
        }

        @Override
        public int getItemCount() {
            return episodes.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {

            private final AdapterEpisodeGridBinding binding;

            ViewHolder(AdapterEpisodeGridBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
