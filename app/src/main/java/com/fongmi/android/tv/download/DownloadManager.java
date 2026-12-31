package com.fongmi.android.tv.download;

import android.net.Uri;
import android.os.Environment;
import android.os.StatFs;
import android.text.TextUtils;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Download;
import com.fongmi.android.tv.db.DownloadDatabase;
import com.fongmi.android.tv.event.DownloadEvent;
import com.fongmi.android.tv.service.DownloadService;
import com.fongmi.android.tv.utils.Notify;
import com.github.catvod.utils.Path;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 离线视频下载统一调度器（单例）
 */
public class DownloadManager {

    private static final int MAX_CONCURRENT = 2;
    private static final long MIN_FREE_BYTES = 50L * 1024 * 1024;

    private static volatile DownloadManager instance;

    private final Map<String, VideoDownloader> active = new ConcurrentHashMap<>();
    private final Map<String, Download> tasks = new ConcurrentHashMap<>();

    public static synchronized DownloadManager get() {
        if (instance == null) instance = new DownloadManager();
        return instance;
    }

    private DownloadManager() {
        DownloadDatabase.get().getDownloadDao().resetStatus(Download.STATE_DOWNLOADING, Download.STATE_PAUSED);
    }

    public File getRootDir() {
        File base = App.get().getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (base == null) base = new File(App.get().getFilesDir(), "downloads");
        File root = new File(base, "video_downloader");
        if (!root.exists()) root.mkdirs();
        return root;
    }

    public File getTaskDir(String id) {
        File dir = new File(getRootDir(), id);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public boolean enqueue(String vodName, String vodPic, String url, Map<String, String> headers) {
        if (TextUtils.isEmpty(url)) {
            Notify.show(R.string.download_no_url);
            return false;
        }
        if (isUnsupportedUrl(url)) {
            Notify.show(R.string.download_local_unsupported);
            return false;
        }
        if (!hasEnoughSpace()) {
            Notify.show(R.string.download_space_low);
            return false;
        }
        String id = Download.createId(url);
        Download existing = Download.find(id);
        if (existing != null) {
            Notify.show(R.string.download_exist);
            if (!existing.isCompleted() && !existing.isDownloading()) resume(existing.getId());
            return false;
        }
        String headerJson = headers == null || headers.isEmpty() ? "" : App.gson().toJson(headers);
        Download item = new Download(id, vodPic, TextUtils.isEmpty(vodName) ? url : vodName, url, headerJson);
        item.setMimeType(isM3u8Url(url) ? "application/x-mpegurl" : "video/mp4");
        item.save();
        tasks.put(id, item);
        DownloadEvent.post(item);
        Notify.show(R.string.download_add);
        schedule();
        return true;
    }

    public void pause(String id) {
        VideoDownloader downloader = active.remove(id);
        if (downloader != null) downloader.pause();
        Download item = getTask(id);
        if (item == null || item.isCompleted()) return;
        item.setStatus(Download.STATE_PAUSED);
        item.setSpeed(0);
        item.save();
        DownloadEvent.post(item);
        schedule();
    }

    public void resume(String id) {
        Download item = getTask(id);
        if (item == null || item.isCompleted()) return;
        if (active.containsKey(id)) return;
        item.setStatus(Download.STATE_PENDING);
        item.setError("");
        item.setSpeed(0);
        item.save();
        DownloadEvent.post(item);
        schedule();
    }

    public void delete(Download item) {
        if (item == null) return;
        String id = item.getId();
        VideoDownloader downloader = active.remove(id);
        if (downloader != null) downloader.cancel();
        tasks.remove(id);
        item.delete();
        deleteDir(new File(getRootDir(), id));
        DownloadEvent.remove(item);
        schedule();
    }

    public void deleteGroup(List<Download> items) {
        if (items == null || items.isEmpty()) return;
        for (Download item : items) {
            if (item == null) continue;
            String id = item.getId();
            VideoDownloader downloader = active.remove(id);
            if (downloader != null) downloader.cancel();
            tasks.remove(id);
            item.delete();
            deleteDir(new File(getRootDir(), id));
            DownloadEvent.remove(item);
        }
        schedule();
    }

    public void clearAll() {
        for (VideoDownloader downloader : active.values()) downloader.cancel();
        active.clear();
        tasks.clear();
        Download.clear();
        deleteDir(getRootDir());
        DownloadService.stop();
    }

    public void pauseAll() {
        for (String id : active.keySet().toArray(new String[0])) {
            pause(id);
        }
    }

    public int getActiveCount() {
        return active.size();
    }

    private synchronized void schedule() {
        if (active.size() >= MAX_CONCURRENT) return;
        List<Download> all = Download.get();
        for (Download item : all) {
            if (active.size() >= MAX_CONCURRENT) break;
            if (item.getStatus() == Download.STATE_PENDING && !active.containsKey(item.getId())) {
                startTask(item);
            }
        }
        if (active.isEmpty()) DownloadService.stop();
    }

    private void startTask(Download item) {
        String id = item.getId();
        File taskDir = getTaskDir(id);
        VideoDownloader downloader;
        if (item.isM3u8()) {
            downloader = new M3u8Downloader(item, taskDir);
        } else {
            String fileName = resolveFileName(item.getUrl(), id);
            File target = new File(taskDir, fileName);
            item.setFileName(fileName);
            item.setSavePath(target.getAbsolutePath());
            downloader = new DirectDownloader(item, target);
        }
        item.setStatus(Download.STATE_DOWNLOADING);
        item.setError("");
        item.save();
        tasks.put(id, item);
        active.put(id, downloader);
        DownloadEvent.post(item);
        DownloadService.start(item.getVodName(), item.getProgress());

        downloader.start(new VideoDownloader.Callback() {
            @Override
            public void onProgress(int progress, long downloadedSize, long totalSize, long speed) {
                if (!active.containsKey(id)) return;
                item.setStatus(Download.STATE_DOWNLOADING);
                item.setProgress(progress);
                item.setDownloadedSize(downloadedSize);
                if (totalSize > 0) item.setTotalSize(totalSize);
                item.setSpeed(speed);
                DownloadDatabase.get().getDownloadDao().updateProgress(id, Download.STATE_DOWNLOADING, progress, downloadedSize, item.getTotalSize());
                DownloadEvent.post(item);
                DownloadService.update(item.getVodName(), progress);
            }

            @Override
            public void onPaused() {
                active.remove(id);
                item.setStatus(Download.STATE_PAUSED);
                item.setSpeed(0);
                item.save();
                DownloadEvent.post(item);
                schedule();
            }

            @Override
            public void onSuccess(File output) {
                active.remove(id);
                item.setStatus(Download.STATE_COMPLETED);
                item.setProgress(100);
                item.setSpeed(0);
                item.setSavePath(output.getAbsolutePath());
                item.setFileName(output.getName());
                if (item.getTotalSize() <= 0 && item.getDownloadedSize() > 0) {
                    item.setTotalSize(item.getDownloadedSize());
                } else if (item.getTotalSize() <= 0 && output.isFile()) {
                    item.setTotalSize(output.length());
                    item.setDownloadedSize(output.length());
                }
                item.save();
                DownloadEvent.post(item);
                DownloadService.complete(item.getVodName());
                schedule();
            }

            @Override
            public void onError(String message) {
                active.remove(id);
                item.setStatus(Download.STATE_ERROR);
                item.setSpeed(0);
                item.setError(message == null ? "" : message);
                item.save();
                DownloadEvent.post(item);
                DownloadService.error(item.getVodName());
                schedule();
            }
        });
    }

    private Download getTask(String id) {
        Download cached = tasks.get(id);
        if (cached != null) return cached;
        Download fromDb = Download.find(id);
        if (fromDb != null) tasks.put(id, fromDb);
        return fromDb;
    }

    private boolean isUnsupportedUrl(String url) {
        String lower = url.toLowerCase();
        return lower.startsWith("file:")
                || lower.startsWith("content:")
                || lower.startsWith("http://127.0.0.1")
                || lower.startsWith("http://localhost");
    }

    private boolean isM3u8Url(String url) {
        Uri uri = Uri.parse(url);
        String path = uri.getPath();
        return (path != null && path.toLowerCase().contains(".m3u8")) || url.toLowerCase().contains(".m3u8");
    }

    private String resolveFileName(String url, String fallbackId) {
        Uri uri = Uri.parse(url);
        String ext = extractVideoExtension(uri.getQueryParameter("filename"));
        if (ext == null) ext = extractVideoExtension(uri.getLastPathSegment());
        return fallbackId + "." + (ext == null ? "mp4" : ext);
    }

    private String extractVideoExtension(String name) {
        if (TextUtils.isEmpty(name)) return null;
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot >= name.length() - 1) return null;
        String ext = name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
        return switch (ext) {
            case "mp4", "mkv", "webm", "mov", "avi", "flv", "ts" -> ext;
            default -> null;
        };
    }

    private boolean hasEnoughSpace() {
        try {
            StatFs statFs = new StatFs(getRootDir().getAbsolutePath());
            return statFs.getAvailableBytes() > MIN_FREE_BYTES;
        } catch (Exception ignored) {
            return true;
        }
    }

    private void deleteDir(File file) {
        if (file == null || !file.exists()) return;
        try {
            Path.clear(file);
            file.delete();
        } catch (Exception ignored) {
        }
    }
}
