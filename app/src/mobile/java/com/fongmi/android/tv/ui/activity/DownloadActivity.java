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

/**
 * 离线视频下载管理页面
 */
public class DownloadActivity extends BaseActivity implements DownloadAdapter.OnClickListener {

    private ActivityDownloadBinding mBinding;
    private DownloadAdapter mAdapter;

    public static void start(Activity activity) {
        activity.startActivity(new Intent(activity, DownloadActivity.class));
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
        setSupportActionBar(mBinding.toolbar);
        setRecyclerView();
        loadItems();
    }

    private void setRecyclerView() {
        mBinding.recycler.setLayoutManager(new LinearLayoutManager(this));
        mBinding.recycler.setItemAnimator(null);
        mBinding.recycler.setAdapter(mAdapter = new DownloadAdapter(this));
    }

    private void loadItems() {
        DownloadManager.get();
        mAdapter.setItems(Download.get());
        updateEmptyState();
    }

    private void updateEmptyState() {
        mBinding.progressLayout.showContent(true, mAdapter.getItemCount());
    }

    private void onClear() {
        if (mAdapter.getItemCount() == 0) return;
        if (mAdapter.isDelete()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.download_dialog_clear_title)
                    .setMessage(R.string.download_dialog_clear_msg)
                    .setNegativeButton(R.string.dialog_negative, null)
                    .setPositiveButton(R.string.dialog_positive, (dialog, which) -> {
                        DownloadManager.get().clearAll();
                        mAdapter.clear();
                        updateEmptyState();
                    })
                    .show();
        } else {
            mAdapter.setDelete(true);
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onDownloadEvent(DownloadEvent event) {
        if (event.isRemoved()) mAdapter.remove(event.getItem());
        else mAdapter.upsert(event.getItem());
        if (mAdapter.getItemCount() == 0) mAdapter.setDelete(false);
        updateEmptyState();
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
    public boolean onItemLongClick(Download item) {
        mAdapter.setDelete(!mAdapter.isDelete());
        return true;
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
