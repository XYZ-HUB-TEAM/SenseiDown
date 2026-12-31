package com.videofetch.app;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;

public class VideoFetchApp extends Application {
    public static final String CHANNEL_DOWNLOADS = "videofetch_downloads";
    // New channel ID ensures existing installs upgrade to IMPORTANCE_HIGH (heads-up banner + sound + vibration)
    public static final String CHANNEL_COMPLETE = "videofetch_alerts_v2";

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannels();
    }

    private void createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;

            NotificationChannel dl = new NotificationChannel(
                    CHANNEL_DOWNLOADS,
                    "Active Downloads",
                    NotificationManager.IMPORTANCE_LOW
            );
            dl.setDescription("Live download progress, speed, and ETA");
            dl.setShowBadge(false);
            dl.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(dl);

            NotificationChannel done = new NotificationChannel(
                    CHANNEL_COMPLETE,
                    "Download Alerts",
                    NotificationManager.IMPORTANCE_HIGH
            );
            done.setDescription("Pop-up alerts when a video finishes or fails");
            done.enableVibration(true);
            done.setShowBadge(true);
            done.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(done);
        }
    }
}
