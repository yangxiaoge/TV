package com.fongmi.android.tv.download;

import java.io.File;

/**
 * 统一直链与 HLS 下载器的最小控制接口
 */
public interface VideoDownloader {

    void start(Callback callback);

    void pause();

    void cancel();

    interface Callback {

        void onProgress(int progress, long downloadedSize, long totalSize, long speed);

        void onPaused();

        void onSuccess(File output);

        void onError(String message);
    }
}
