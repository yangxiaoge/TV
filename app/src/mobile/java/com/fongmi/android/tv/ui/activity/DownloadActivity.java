package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Download;
import com.fongmi.android.tv.databinding.ActivityDownloadBinding;
import com.fongmi.android.tv.download.DownloadManager;
import com.fongmi.android.tv.event.DownloadEvent;
import com.fongmi.android.tv.ui.adapter.DownloadAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.Notify;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 离线视频下载管理页面（支持一级剧集文件夹分组与二级剧集列表复用）
 */
public class DownloadActivity extends BaseActivity implements DownloadAdapter.OnClickListener {

    private static final String EXTRA_SERIES = "series_name";

    private ActivityDownloadBinding mBinding;
    private DownloadAdapter mAdapter;
    private final Map<String, Download> mSpeedCache = new LinkedHashMap<>();
    private String mSeriesName;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, DownloadActivity.class));
    }

    public static void openSeries(Activity activity, String seriesName) {
        Intent intent = new Intent(activity, DownloadActivity.class);
        intent.putExtra(EXTRA_SERIES, seriesName);
        activity.startActivity(intent);
    }

    @Override
    protected ViewBinding getBinding() {
        return mBinding = ActivityDownloadBinding.inflate(getLayoutInflater());
    }

    @Override
    public void setSupportActionBar(@Nullable Toolbar toolbar) {
        super.setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        mSeriesName = getIntent().getStringExtra(EXTRA_SERIES);
        setSupportActionBar(mBinding.toolbar);
        if (!TextUtils.isEmpty(mSeriesName)) mBinding.toolbar.setTitle(mSeriesName);
        setRecyclerView();
        refreshList();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshList();
    }

    private void setRecyclerView() {
        mBinding.recycler.setLayoutManager(new LinearLayoutManager(this));
        mBinding.recycler.setItemAnimator(null);
        mBinding.recycler.setAdapter(mAdapter = new DownloadAdapter(this));
    }

    private void refreshList() {
        DownloadManager.get();
        List<Download> all = Download.get();
        for (Download item : all) {
            Download cached = mSpeedCache.get(item.getId());
            if (cached != null && item.isDownloading()) item.setSpeed(cached.getSpeed());
        }

        List<DownloadAdapter.Entry> entries = new ArrayList<>();
        if (!TextUtils.isEmpty(mSeriesName)) {
            List<Download> episodes = new ArrayList<>();
            for (Download item : all) {
                if (mSeriesName.equals(item.getSeriesName())) episodes.add(item);
            }
            episodes.sort(Comparator.comparing(Download::getEpisodeLabel));
            for (Download episode : episodes) entries.add(DownloadAdapter.Entry.ofItem(episode));
        } else {
            Map<String, List<Download>> grouped = new LinkedHashMap<>();
            for (Download item : all) {
                grouped.computeIfAbsent(item.getSeriesName(), k -> new ArrayList<>()).add(item);
            }
            for (Map.Entry<String, List<Download>> entry : grouped.entrySet()) {
                List<Download> list = entry.getValue();
                if (list.size() == 1) {
                    entries.add(DownloadAdapter.Entry.ofItem(list.get(0)));
                } else {
                    entries.add(DownloadAdapter.Entry.ofGroup(new DownloadAdapter.Group(entry.getKey(), list)));
                }
            }
        }
        mAdapter.setEntries(entries);
        updateEmptyState();
    }

    private void updateEmptyState() {
        mBinding.progressLayout.showContent(true, mAdapter.getItemCount());
    }

    private void onClear() {
        if (mAdapter.getItemCount() == 0) return;
        if (!TextUtils.isEmpty(mSeriesName)) {
            List<Download> seriesItems = new ArrayList<>();
            for (Download item : Download.get()) {
                if (mSeriesName.equals(item.getSeriesName())) seriesItems.add(item);
            }
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.download_dialog_delete_group_title)
                    .setMessage(getString(R.string.download_dialog_clear_group_msg, mSeriesName))
                    .setNegativeButton(R.string.dialog_negative, null)
                    .setPositiveButton(R.string.dialog_positive, (dialog, which) -> {
                        DownloadManager.get().deleteGroup(seriesItems);
                        finish();
                    })
                    .show();
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.download_dialog_clear_title)
                .setMessage(R.string.download_dialog_clear_msg)
                .setNegativeButton(R.string.dialog_negative, null)
                .setPositiveButton(R.string.dialog_positive, (dialog, which) -> {
                    mSpeedCache.clear();
                    DownloadManager.get().clearAll();
                    mAdapter.clear();
                    updateEmptyState();
                })
                .show();
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onDownloadEvent(DownloadEvent event) {
        Download item = event.getItem();
        if (item != null) {
            if (event.isRemoved()) mSpeedCache.remove(item.getId());
            else mSpeedCache.put(item.getId(), item);
        }
        refreshList();
    }

    @Override
    public void onItemClick(Download item) {
        if (item.isCompleted()) {
            String path = item.getSavePath();
            if (TextUtils.isEmpty(path) || !new File(path).exists()) {
                Notify.show(R.string.download_file_missing);
                return;
            }
            VideoActivity.file(this, Uri.fromFile(new File(path)), item.getVodName());
        } else if (item.isDownloading() || item.getStatus() == Download.STATE_PENDING) {
            DownloadManager.get().pause(item.getId());
        } else {
            DownloadManager.get().resume(item.getId());
        }
    }

    @Override
    public void onItemDelete(Download item) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.download_action_delete)
                .setMessage(getString(R.string.download_dialog_delete_msg, item.getVodName()))
                .setNegativeButton(R.string.dialog_negative, null)
                .setPositiveButton(R.string.dialog_positive, (dialog, which) -> DownloadManager.get().delete(item))
                .show();
    }

    @Override
    public void onGroupClick(DownloadAdapter.Group group) {
        openSeries(this, group.seriesName);
    }

    @Override
    public void onGroupDelete(DownloadAdapter.Group group) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.download_dialog_delete_group_title)
                .setMessage(getString(R.string.download_dialog_delete_group_msg, group.seriesName, group.items.size()))
                .setNegativeButton(R.string.dialog_negative, null)
                .setPositiveButton(R.string.dialog_positive, (dialog, which) -> DownloadManager.get().deleteGroup(group.items))
                .show();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_download, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.delete) onClear();
        else if (item.getItemId() == android.R.id.home) finish();
        return true;
    }
}
