package com.fongmi.android.tv.download;

import android.text.TextUtils;

import com.fongmi.android.tv.bean.Download;
import com.github.catvod.net.OkHttp;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 轻量 HLS(M3U8) 下载器，输出本地 index.m3u8 与已解密分片
 */
public class M3u8Downloader implements VideoDownloader {

    private static final int SEGMENT_THREADS = 4;
    private static final int MAX_RETRIES = 2;
    private static final long PROGRESS_INTERVAL_MS = 500;
    private static final Pattern URI_PATTERN = Pattern.compile("URI=\"([^\"]+)\"");
    private static final Pattern METHOD_PATTERN = Pattern.compile("METHOD=([^,\\s]+)");
    private static final Pattern IV_PATTERN = Pattern.compile("IV=0[xX]([0-9a-fA-F]+)");
    private static final Pattern BANDWIDTH_PATTERN = Pattern.compile("BANDWIDTH=(\\d+)");

    private final Download task;
    private final File taskDir;
    private final OkHttpClient client;
    private final Map<String, byte[]> keyCache = new HashMap<>();
    private final AtomicLong downloadedBytes = new AtomicLong();
    private final AtomicInteger finishedCount = new AtomicInteger();

    private volatile boolean paused;
    private volatile boolean canceled;
    private volatile ExecutorService pool;
    private long sampleTime;
    private long sampleBytes;
    private long lastNotifyTime;

    public M3u8Downloader(Download task, File taskDir) {
        this.task = task;
        this.taskDir = taskDir;
        this.client = OkHttp.client();
    }

    @Override
    public void start(Callback callback) {
        paused = false;
        canceled = false;
        if (!taskDir.exists() && !taskDir.mkdirs()) {
            callback.onError("Cannot create download directory");
            return;
        }
        new Thread(() -> execute(callback), "m3u8-dl-" + task.getId().substring(0, Math.min(8, task.getId().length()))).start();
    }

    @Override
    public void pause() {
        paused = true;
        shutdownPool();
    }

    @Override
    public void cancel() {
        canceled = true;
        shutdownPool();
    }

    private void shutdownPool() {
        ExecutorService current = pool;
        if (current != null) current.shutdownNow();
    }

    private void execute(Callback callback) {
        try {
            Playlist playlist = fetchMediaPlaylist(task.getUrl(), 0);
            if (playlist.segments.isEmpty()) {
                callback.onError("Empty m3u8 playlist");
                return;
            }
            int total = playlist.segments.size();
            downloadedBytes.set(0);
            finishedCount.set(0);
            sampleTime = System.currentTimeMillis();
            sampleBytes = 0;
            lastNotifyTime = 0;

            ExecutorService executor = Executors.newFixedThreadPool(Math.min(SEGMENT_THREADS, total));
            pool = executor;
            List<Future<Void>> futures = new ArrayList<>(total);
            for (Segment segment : playlist.segments) {
                futures.add(executor.submit((Callable<Void>) () -> {
                    downloadSegment(segment, total, callback);
                    return null;
                }));
            }
            try {
                for (Future<Void> future : futures) {
                    if (paused || canceled) break;
                    future.get();
                }
            } finally {
                executor.shutdownNow();
                pool = null;
            }

            if (canceled) return;
            if (paused) {
                callback.onPaused();
                return;
            }

            File indexFile = new File(taskDir, "index.m3u8");
            try (FileOutputStream out = new FileOutputStream(indexFile)) {
                out.write(playlist.localContent.getBytes());
            }
            long bytes = downloadedBytes.get();
            callback.onProgress(100, bytes, bytes, 0);
            callback.onSuccess(indexFile);
        } catch (Exception e) {
            if (canceled) return;
            if (paused) callback.onPaused();
            else callback.onError(TextUtils.isEmpty(e.getMessage()) ? "M3U8 download failed" : e.getMessage());
        }
    }

    private Playlist fetchMediaPlaylist(String playlistUrl, int depth) throws IOException {
        if (depth > 3) throw new IOException("Too many playlist redirects");
        String content = fetchText(playlistUrl);
        HttpUrl baseUrl = HttpUrl.parse(playlistUrl);
        if (baseUrl == null) throw new IOException("Invalid m3u8 URL");

        // Master Playlist：选取码率最高的一条子流
        if (content.contains("#EXT-X-STREAM-INF")) {
            String bestUrl = null;
            long bestBandwidth = -1;
            long currentBandwidth = 0;
            try (BufferedReader reader = new BufferedReader(new StringReader(content))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.startsWith("#EXT-X-STREAM-INF")) {
                        Matcher matcher = BANDWIDTH_PATTERN.matcher(line);
                        currentBandwidth = matcher.find() ? Long.parseLong(matcher.group(1)) : 0;
                    } else if (!line.isEmpty() && !line.startsWith("#")) {
                        if (currentBandwidth >= bestBandwidth) {
                            bestBandwidth = currentBandwidth;
                            bestUrl = resolveUrl(baseUrl, line);
                        }
                        currentBandwidth = 0;
                    }
                }
            }
            if (bestUrl == null) throw new IOException("No stream found in master playlist");
            return fetchMediaPlaylist(bestUrl, depth + 1);
        }

        List<Segment> segments = new ArrayList<>();
        StringBuilder local = new StringBuilder();
        long mediaSequence = 0;
        int index = 0;
        String keyMethod = null;
        String keyUri = null;
        byte[] keyIv = null;

        try (BufferedReader reader = new BufferedReader(new StringReader(content))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                if (trimmed.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                    mediaSequence = parseLongSafe(trimmed.substring("#EXT-X-MEDIA-SEQUENCE:".length()).trim());
                    local.append(trimmed).append('\n');
                } else if (trimmed.startsWith("#EXT-X-KEY:")) {
                    Matcher methodMatcher = METHOD_PATTERN.matcher(trimmed);
                    keyMethod = methodMatcher.find() ? methodMatcher.group(1) : null;
                    if ("AES-128".equalsIgnoreCase(keyMethod)) {
                        Matcher uriMatcher = URI_PATTERN.matcher(trimmed);
                        keyUri = uriMatcher.find() ? resolveUrl(baseUrl, uriMatcher.group(1)) : null;
                        Matcher ivMatcher = IV_PATTERN.matcher(trimmed);
                        keyIv = ivMatcher.find() ? hexToBytes(ivMatcher.group(1)) : null;
                    } else {
                        keyUri = null;
                        keyIv = null;
                    }
                    // 分片落盘前已解密，本地索引不再写入 KEY 标签
                } else if (trimmed.startsWith("#EXT-X-MAP:")) {
                    Matcher uriMatcher = URI_PATTERN.matcher(trimmed);
                    if (uriMatcher.find()) {
                        String initUrl = resolveUrl(baseUrl, uriMatcher.group(1));
                        String initName = "init.mp4";
                        segments.add(new Segment(initUrl, initName, null, null, null));
                        local.append(trimmed.replace(uriMatcher.group(1), initName)).append('\n');
                    }
                } else if (trimmed.startsWith("#")) {
                    local.append(trimmed).append('\n');
                } else {
                    String segUrl = resolveUrl(baseUrl, trimmed);
                    String segName = String.format(Locale.ROOT, "seg_%05d.ts", index);
                    byte[] iv = keyIv != null ? keyIv : buildSequenceIv(mediaSequence + index);
                    segments.add(new Segment(segUrl, segName, keyMethod, keyUri, "AES-128".equalsIgnoreCase(keyMethod) ? iv : null));
                    local.append(segName).append('\n');
                    index++;
                }
            }
        }
        if (!content.contains("#EXT-X-ENDLIST")) local.append("#EXT-X-ENDLIST\n");
        return new Playlist(segments, local.toString());
    }

    private void downloadSegment(Segment segment, int total, Callback callback) throws Exception {
        if (paused || canceled || Thread.currentThread().isInterrupted()) return;
        File outFile = new File(taskDir, segment.fileName);
        if (outFile.isFile() && outFile.length() > 0) {
            downloadedBytes.addAndGet(outFile.length());
            reportProgress(finishedCount.incrementAndGet(), total, callback);
            return;
        }
        IOException lastError = null;
        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
            if (paused || canceled || Thread.currentThread().isInterrupted()) return;
            File tmpFile = new File(taskDir, segment.fileName + ".tmp");
            try {
                byte[] data = fetchBytes(segment.url);
                if ("AES-128".equalsIgnoreCase(segment.keyMethod) && segment.keyUri != null) {
                    byte[] key = getKey(segment.keyUri);
                    data = decryptAes128(data, key, segment.iv);
                }
                try (FileOutputStream out = new FileOutputStream(tmpFile)) {
                    out.write(data);
                }
                if (!tmpFile.renameTo(outFile)) {
                    if (outFile.exists()) outFile.delete();
                    if (!tmpFile.renameTo(outFile)) throw new IOException("Rename failed: " + segment.fileName);
                }
                downloadedBytes.addAndGet(data.length);
                reportProgress(finishedCount.incrementAndGet(), total, callback);
                return;
            } catch (IOException e) {
                if (tmpFile.exists()) tmpFile.delete();
                lastError = e;
            }
        }
        if (lastError != null) throw lastError;
    }

    private void reportProgress(int done, int total, Callback callback) {
        long now = System.currentTimeMillis();
        if (done < total && now - lastNotifyTime < PROGRESS_INTERVAL_MS) return;
        lastNotifyTime = now;
        long bytes = downloadedBytes.get();
        long elapsed = Math.max(1, now - sampleTime);
        long speed = (bytes - sampleBytes) * 1000L / elapsed;
        if (elapsed >= 1000) {
            sampleTime = now;
            sampleBytes = bytes;
        }
        int percent = Math.min(99, (int) (done * 100L / total));
        callback.onProgress(percent, bytes, 0, Math.max(0, speed));
    }

    private synchronized byte[] getKey(String keyUrl) throws IOException {
        byte[] cached = keyCache.get(keyUrl);
        if (cached != null) return cached;
        byte[] key = fetchBytes(keyUrl);
        keyCache.put(keyUrl, key);
        return key;
    }

    private byte[] decryptAes128(byte[] data, byte[] key, byte[] iv) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        return cipher.doFinal(data);
    }

    private String fetchText(String url) throws IOException {
        return new String(fetchBytes(url));
    }

    private byte[] fetchBytes(String url) throws IOException {
        Request.Builder builder = new Request.Builder().url(url).tag(task.getId());
        DirectDownloader.applyHeaders(builder, task.getHeader());
        try (Response response = client.newCall(builder.build()).execute()) {
            if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
            ResponseBody body = response.body();
            if (body == null) throw new IOException("Empty response body");
            return body.bytes();
        }
    }

    private String resolveUrl(HttpUrl base, String raw) {
        HttpUrl resolved = base.resolve(raw);
        return resolved == null ? raw : resolved.toString();
    }

    private byte[] buildSequenceIv(long sequence) {
        byte[] iv = new byte[16];
        ByteBuffer.wrap(iv).putLong(8, sequence);
        return iv;
    }

    private byte[] hexToBytes(String hex) {
        byte[] iv = new byte[16];
        String normalized = hex.length() > 32 ? hex.substring(hex.length() - 32) : hex;
        int offset = 16 - (normalized.length() + 1) / 2;
        if (normalized.length() % 2 != 0) normalized = "0" + normalized;
        for (int i = 0; i < normalized.length(); i += 2) {
            iv[offset + i / 2] = (byte) Integer.parseInt(normalized.substring(i, i + 2), 16);
        }
        return iv;
    }

    private long parseLongSafe(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private record Playlist(List<Segment> segments, String localContent) {
    }

    private record Segment(String url, String fileName, String keyMethod, String keyUri, byte[] iv) {
    }
}
