package com.fongmi.android.tv.event;

import com.fongmi.android.tv.bean.Download;

import org.greenrobot.eventbus.EventBus;

/**
 * 下载任务状态与进度变更事件
 */
public class DownloadEvent {

    private final Download item;
    private final boolean removed;

    public DownloadEvent(Download item, boolean removed) {
        this.item = item;
        this.removed = removed;
    }

    public static void post(Download item) {
        EventBus.getDefault().post(new DownloadEvent(item, false));
    }

    public static void remove(Download item) {
        EventBus.getDefault().post(new DownloadEvent(item, true));
    }

    public Download getItem() {
        return item;
    }

    public boolean isRemoved() {
        return removed;
    }
}
