package com.fongmi.android.tv.service;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.download.DownloadManager;

/**
 * 视频离线下载前台服务（FOREGROUND_SERVICE_DATA_SYNC）
 */
public class DownloadService extends Service {

    public static final String ACTION_START = "com.fongmi.android.tv.DOWNLOAD_START";
    public static final String ACTION_PAUSE_ALL = "com.fongmi.android.tv.DOWNLOAD_PAUSE_ALL";
    private static final String CHANNEL_ID = "download_channel";
    private static final int NOTIFICATION_ID = 9530;

    public static void start(String title, int progress) {
        Intent intent = new Intent(App.get(), DownloadService.class);
        intent.setAction(ACTION_START);
        intent.putExtra("title", title);
        intent.putExtra("progress", progress);
        ContextCompat.startForegroundService(App.get(), intent);
    }

    public static void update(String title, int progress) {
        notifyIfPermitted(buildProgress(title, progress));
    }

    public static void complete(String title) {
        notifyIfPermitted(buildFinished(title, App.get().getString(R.string.download_notify_complete)));
    }

    public static void error(String title) {
        notifyIfPermitted(buildFinished(title, App.get().getString(R.string.download_notify_error)));
    }

    public static void stop() {
        App.get().stopService(new Intent(App.get(), DownloadService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel();
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildProgress(getString(R.string.app_download), 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_PAUSE_ALL.equals(intent.getAction())) {
            DownloadManager.get().pauseAll();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null) {
            String title = intent.getStringExtra("title");
            int progress = intent.getIntExtra("progress", 0);
            notifyIfPermitted(buildProgress(title == null ? getString(R.string.app_download) : title, progress));
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static void ensureChannel() {
        NotificationManager manager = App.get().getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, App.get().getString(R.string.download_notify_channel), NotificationManager.IMPORTANCE_LOW);
        manager.createNotificationChannel(channel);
    }

    private static Notification buildProgress(String title, int progress) {
        ensureChannel();
        PendingIntent content = createLaunchIntent();
        PendingIntent pause = PendingIntent.getService(
                App.get(),
                NOTIFICATION_ID + 1,
                new Intent(App.get(), DownloadService.class).setAction(ACTION_PAUSE_ALL),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        return new NotificationCompat.Builder(App.get(), CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(App.get().getString(R.string.download_notify_progress, progress))
                .setContentIntent(content)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setProgress(100, Math.max(0, Math.min(100, progress)), progress <= 0)
                .addAction(0, App.get().getString(R.string.download_action_pause), pause)
                .build();
    }

    private static Notification buildFinished(String title, String message) {
        ensureChannel();
        return new NotificationCompat.Builder(App.get(), CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(message)
                .setContentIntent(createLaunchIntent())
                .setAutoCancel(true)
                .build();
    }

    private static PendingIntent createLaunchIntent() {
        Intent launch = App.get().getPackageManager().getLaunchIntentForPackage(App.get().getPackageName());
        return PendingIntent.getActivity(App.get(), NOTIFICATION_ID, launch, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void notifyIfPermitted(Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(App.get(), Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager manager = App.get().getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, notification);
    }
}
