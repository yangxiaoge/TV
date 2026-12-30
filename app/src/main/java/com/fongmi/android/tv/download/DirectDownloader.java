package com.fongmi.android.tv.download;

import android.text.TextUtils;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.Download;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.lang.reflect.Type;
import java.util.Map;

import okhttp3.Request;

/**
 * 直链视频下载器，直接组合复用 catvod 模块的 Download 实现
 */
public class DirectDownloader implements VideoDownloader {

    private final Download task;
    private final File target;
    private com.github.catvod.net.Download delegate;

    public DirectDownloader(Download task, File target) {
        this.task = task;
        this.target = target;
    }

    static void applyHeaders(Request.Builder builder, String headerJson) {
        if (TextUtils.isEmpty(headerJson)) return;
        try {
            Type type = TypeToken.getParameterized(Map.class, String.class, String.class).getType();
            Map<String, String> headers = App.gson().fromJson(headerJson, type);
            if (headers == null) return;
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (!TextUtils.isEmpty(entry.getKey()) && entry.getValue() != null) {
                    builder.header(entry.getKey(), entry.getValue());
                }
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public void start(Callback callback) {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        Request.Builder builder = new Request.Builder().url(task.getUrl()).tag(task.getId());
        applyHeaders(builder, task.getHeader());
        delegate = new com.github.catvod.net.Download(builder.build(), target);
        delegate.start(new com.github.catvod.net.Download.Callback() {
            @Override
            public void progress(long total, long downloaded, long speed) {
                int percent = total > 0 ? (int) Math.min(100, downloaded * 100L / total) : task.getProgress();
                callback.onProgress(percent, downloaded, total, speed);
            }

            @Override
            public void paused() {
                callback.onPaused();
            }

            @Override
            public void error(String msg) {
                callback.onError(msg == null ? "Download error" : msg);
            }

            @Override
            public void success(File file) {
                callback.onSuccess(file);
            }
        });
    }

    @Override
    public void pause() {
        if (delegate != null) delegate.pause();
    }

    @Override
    public void cancel() {
        if (delegate != null) delegate.cancel();
    }
}
