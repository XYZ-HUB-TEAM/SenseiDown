package com.videofetch.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class DownloadService extends Service {
    public static final String ACTION_START = "com.videofetch.app.ACTION_START";
    public static final String ACTION_ENQUEUE_BATCH = "com.videofetch.app.ACTION_ENQUEUE_BATCH";
    public static final String ACTION_PAUSE = "com.videofetch.app.ACTION_PAUSE";
    public static final String ACTION_RESUME = "com.videofetch.app.ACTION_RESUME";
    public static final String ACTION_CANCEL = "com.videofetch.app.ACTION_CANCEL";
    public static final String ACTION_CANCEL_ALL = "com.videofetch.app.ACTION_CANCEL_ALL";
    public static final String ACTION_RETRY = "com.videofetch.app.ACTION_RETRY";
    public static final String ACTION_DISMISS = "com.videofetch.app.ACTION_DISMISS";
    public static final String ACTION_CLEAR_FINISHED = "com.videofetch.app.ACTION_CLEAR_FINISHED";

    public static final String EXTRA_JOB_ID = "job_id";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_FORMAT_ID = "format_id";
    public static final String EXTRA_FORMAT_SPEC = "format_spec";
    public static final String EXTRA_FORMAT_LABEL = "format_label";
    public static final String EXTRA_IS_AUDIO = "is_audio";
    public static final String EXTRA_IS_IMAGE = "is_image";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_THUMB_URL = "thumb_url";
    public static final String EXTRA_MP3_BITRATE = "mp3_bitrate";
    public static final String EXTRA_CLIP_RANGE = "clip_range";

    private static final int NOTIF_PROGRESS_ID = 1001;
    private static final int NOTIF_DONE_BASE_ID = 2000;

    public enum JobStatus {
        QUEUED,
        ACTIVE,
        PAUSED,
        DONE,
        FAILED,
        CANCELLED
    }

    public static class QueueJob {
        public String id;
        public String url;
        public String formatId;
        public String formatSpec;
        public String formatLabel;
        public boolean isAudio;
        public boolean isImage;
        public String title;
        public String thumbUrl;
        public int mp3Bitrate = 192;
        public String clipRange = null;

        public JobStatus status = JobStatus.QUEUED;
        public String stage = "Queued";
        public int progress = 0;
        public String stats = "";
        public String error = null;
        public DownloadItem savedItem = null;

        public QueueJob copy() {
            QueueJob c = new QueueJob();
            c.id = id;
            c.url = url;
            c.formatId = formatId;
            c.formatSpec = formatSpec;
            c.formatLabel = formatLabel;
            c.isAudio = isAudio;
            c.isImage = isImage;
            c.title = title;
            c.thumbUrl = thumbUrl;
            c.mp3Bitrate = mp3Bitrate;
            c.clipRange = clipRange;
            c.status = status;
            c.stage = stage;
            c.progress = progress;
            c.stats = stats;
            c.error = error;
            c.savedItem = savedItem;
            return c;
        }
    }

    public interface Listener {
        void onQueueChanged(List<QueueJob> snapshot);
        void onDownloadComplete(DownloadItem item);
        void onDownloadFailed(QueueJob job, String error);
        void onDownloadCancelled(QueueJob job);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Listener listener;
    private static final List<QueueJob> QUEUE = new ArrayList<>();
    private static final ConcurrentLinkedQueue<QueueJob> PENDING_BATCH = new ConcurrentLinkedQueue<>();
    private static volatile String activeJobId = null;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean workerRunning = new AtomicBoolean(false);
    private PowerManager.WakeLock wakeLock;
    private int doneCounter = 0;

    public static void setListener(Listener l) {
        listener = l;
        if (l != null) {
            List<QueueJob> snap = getQueueSnapshot();
            MAIN.post(() -> l.onQueueChanged(snap));
        }
    }

    public static List<QueueJob> getQueueSnapshot() {
        synchronized (QUEUE) {
            List<QueueJob> out = new ArrayList<>(QUEUE.size());
            for (QueueJob j : QUEUE) out.add(j.copy());
            return out;
        }
    }

    public static boolean isDownloading() {
        synchronized (QUEUE) {
            for (QueueJob j : QUEUE) {
                if (j.status == JobStatus.ACTIVE || j.status == JobStatus.QUEUED) {
                    return true;
                }
            }
            return false;
        }
    }

    public static int getPendingCount() {
        synchronized (QUEUE) {
            int n = 0;
            for (QueueJob j : QUEUE) {
                if (j.status == JobStatus.ACTIVE || j.status == JobStatus.QUEUED) n++;
            }
            return n;
        }
    }

    public static void startDownload(Context ctx, String url, String formatId, String formatSpec, String formatLabel,
                                     boolean isAudio, boolean isImage, String title, String thumbUrl) {
        enqueue(ctx, url, formatId, formatSpec, formatLabel, isAudio, isImage, title, thumbUrl);
    }

    public static String enqueue(Context ctx, String url, String formatId, String formatSpec, String formatLabel,
                                 boolean isAudio, boolean isImage, String title, String thumbUrl) {
        return enqueue(ctx, url, formatId, formatSpec, formatLabel, isAudio, isImage, title, thumbUrl, null);
    }

    public static String enqueue(Context ctx, String url, String formatId, String formatSpec, String formatLabel,
                                 boolean isAudio, boolean isImage, String title, String thumbUrl, String clipRange) {
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        Intent intent = new Intent(ctx, DownloadService.class);
        intent.setAction(ACTION_START);
        intent.putExtra(EXTRA_JOB_ID, id);
        intent.putExtra(EXTRA_URL, url);
        if (formatId != null && !formatId.isEmpty()) intent.putExtra(EXTRA_FORMAT_ID, formatId);
        intent.putExtra(EXTRA_FORMAT_SPEC, formatSpec);
        intent.putExtra(EXTRA_FORMAT_LABEL, formatLabel);
        intent.putExtra(EXTRA_IS_AUDIO, isAudio);
        intent.putExtra(EXTRA_IS_IMAGE, isImage);
        if (title != null && !title.isEmpty()) intent.putExtra(EXTRA_TITLE, title);
        if (thumbUrl != null && !thumbUrl.isEmpty()) intent.putExtra(EXTRA_THUMB_URL, thumbUrl);
        if (clipRange != null && !clipRange.trim().isEmpty()) intent.putExtra(EXTRA_CLIP_RANGE, clipRange.trim());
        intent.putExtra(EXTRA_MP3_BITRATE, AppSettings.getMp3Bitrate(ctx));
        startServiceCompat(ctx, intent, true);
        return id;
    }

    public static void enqueueBatch(Context ctx, List<QueueJob> jobs) {
        if (jobs == null || jobs.isEmpty()) return;
        int bitrate = AppSettings.getMp3Bitrate(ctx);
        for (QueueJob j : jobs) {
            if (j == null || j.url == null || j.url.trim().isEmpty()) continue;
            if (j.id == null || j.id.isEmpty()) {
                j.id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            }
            if (j.mp3Bitrate != 128 && j.mp3Bitrate != 192 && j.mp3Bitrate != 320) {
                j.mp3Bitrate = bitrate;
            }
            if (j.title == null || j.title.trim().isEmpty()) {
                j.title = UrlUtils.detectPlatform(j.url) + " video";
            }
            j.status = JobStatus.QUEUED;
            j.stage = "Queued";
            j.progress = 0;
            j.error = null;
            PENDING_BATCH.add(j);
        }
        Intent intent = new Intent(ctx, DownloadService.class);
        intent.setAction(ACTION_ENQUEUE_BATCH);
        startServiceCompat(ctx, intent, true);
    }

    public static void pauseJob(Context ctx, String jobId) {
        if (jobId == null || jobId.isEmpty()) return;
        if (jobId.equals(activeJobId)) {
            new Thread(() -> DownloadEngine.pause(jobId)).start();
        }
        Intent intent = new Intent(ctx, DownloadService.class);
        intent.setAction(ACTION_PAUSE);
        intent.putExtra(EXTRA_JOB_ID, jobId);
        startServiceCompat(ctx, intent, false);
    }

    public static void resumeJob(Context ctx, String jobId) {
        if (jobId == null || jobId.isEmpty()) return;
        Intent intent = new Intent(ctx, DownloadService.class);
        intent.setAction(ACTION_RESUME);
        intent.putExtra(EXTRA_JOB_ID, jobId);
        startServiceCompat(ctx, intent, true);
    }

    public static void cancelJob(Context ctx, String jobId) {
        if (jobId == null || jobId.isEmpty()) {
            cancelDownload(ctx);
            return;
        }
        if (jobId.equals(activeJobId)) {
            new Thread(() -> DownloadEngine.cancel(jobId)).start();
        }
        Intent intent = new Intent(ctx, DownloadService.class);
        intent.setAction(ACTION_CANCEL);
        intent.putExtra(EXTRA_JOB_ID, jobId);
        startServiceCompat(ctx, intent, false);
    }

    public static void cancelDownload(Context ctx) {
        String pid = activeJobId;
        if (pid != null) {
            new Thread(() -> DownloadEngine.cancel(pid)).start();
        }
        Intent intent = new Intent(ctx, DownloadService.class);
        intent.setAction(ACTION_CANCEL);
        if (pid != null) intent.putExtra(EXTRA_JOB_ID, pid);
        startServiceCompat(ctx, intent, false);
    }

    public static void cancelAll(Context ctx) {
        String pid = activeJobId;
        if (pid != null) {
            new Thread(() -> DownloadEngine.cancel(pid)).start();
        }
        Intent intent = new Intent(ctx, DownloadService.class);
        intent.setAction(ACTION_CANCEL_ALL);
        startServiceCompat(ctx, intent, false);
    }

    public static void retryJob(Context ctx, String jobId) {
        if (jobId == null || jobId.isEmpty()) return;
        Intent intent = new Intent(ctx, DownloadService.class);
        intent.setAction(ACTION_RETRY);
        intent.putExtra(EXTRA_JOB_ID, jobId);
        startServiceCompat(ctx, intent, true);
    }

    public static void dismissJob(Context ctx, String jobId) {
        if (jobId == null || jobId.isEmpty()) return;
        synchronized (QUEUE) {
            QUEUE.removeIf(j -> jobId.equals(j.id) && j.status != JobStatus.ACTIVE);
        }
        DownloadEngine.cleanupJobFiles(ctx, jobId);
        notifyQueueChanged();
    }

    public static void clearFinished() {
        synchronized (QUEUE) {
            QUEUE.removeIf(j -> j.status == JobStatus.DONE || j.status == JobStatus.FAILED || j.status == JobStatus.CANCELLED);
        }
        notifyQueueChanged();
    }

    private static void startServiceCompat(Context ctx, Intent intent, boolean foreground) {
        try {
            if (foreground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent);
            } else {
                ctx.startService(intent);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopIfIdle();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_PAUSE.equals(action)) {
            handlePause(intent.getStringExtra(EXTRA_JOB_ID));
            return START_NOT_STICKY;
        }
        if (ACTION_RESUME.equals(action)) {
            String jobId = intent.getStringExtra(EXTRA_JOB_ID);
            boolean requeued = false;
            synchronized (QUEUE) {
                for (QueueJob j : QUEUE) {
                    if (jobId != null && jobId.equals(j.id) && j.status == JobStatus.PAUSED) {
                        j.status = JobStatus.QUEUED;
                        j.stage = "Resuming…";
                        j.error = null;
                        requeued = true;
                        break;
                    }
                }
            }
            if (requeued) {
                notifyQueueChanged();
                ensureForegroundAndPump();
            } else {
                stopIfIdle();
            }
            return START_NOT_STICKY;
        }
        if (ACTION_CANCEL.equals(action)) {
            String jobId = intent.getStringExtra(EXTRA_JOB_ID);
            handleCancel(jobId);
            return START_NOT_STICKY;
        }
        if (ACTION_CANCEL_ALL.equals(action)) {
            handleCancelAll();
            return START_NOT_STICKY;
        }
        if (ACTION_DISMISS.equals(action)) {
            String jobId = intent.getStringExtra(EXTRA_JOB_ID);
            dismissJob(this, jobId);
            stopIfIdle();
            return START_NOT_STICKY;
        }
        if (ACTION_CLEAR_FINISHED.equals(action)) {
            clearFinished();
            stopIfIdle();
            return START_NOT_STICKY;
        }
        if (ACTION_RETRY.equals(action)) {
            String jobId = intent.getStringExtra(EXTRA_JOB_ID);
            boolean requeued = false;
            synchronized (QUEUE) {
                for (QueueJob j : QUEUE) {
                    if (jobId != null && jobId.equals(j.id) &&
                            (j.status == JobStatus.FAILED || j.status == JobStatus.CANCELLED)) {
                        j.status = JobStatus.QUEUED;
                        j.stage = "Queued";
                        j.progress = 0;
                        j.stats = j.formatLabel != null ? j.formatLabel : "";
                        j.error = null;
                        requeued = true;
                        break;
                    }
                }
            }
            if (requeued) {
                notifyQueueChanged();
                ensureForegroundAndPump();
            } else {
                // Retry tapped from notification after app restarted — recreate from extras if present
                String url = intent.getStringExtra(EXTRA_URL);
                if (url != null && !url.isEmpty()) {
                    QueueJob job = buildJobFromIntent(intent);
                    synchronized (QUEUE) {
                        QUEUE.add(job);
                    }
                    notifyQueueChanged();
                    ensureForegroundAndPump();
                } else {
                    stopIfIdle();
                }
            }
            return START_NOT_STICKY;
        }
        if (ACTION_ENQUEUE_BATCH.equals(action)) {
            boolean added = false;
            synchronized (QUEUE) {
                QueueJob j;
                while ((j = PENDING_BATCH.poll()) != null) {
                    QUEUE.add(j);
                    added = true;
                }
            }
            if (added) {
                notifyQueueChanged();
                ensureForegroundAndPump();
            } else {
                stopIfIdle();
            }
            return START_NOT_STICKY;
        }
        if (ACTION_START.equals(action)) {
            String url = intent.getStringExtra(EXTRA_URL);
            if (url == null || url.trim().isEmpty()) {
                stopIfIdle();
                return START_NOT_STICKY;
            }
            QueueJob job = buildJobFromIntent(intent);
            synchronized (QUEUE) {
                QUEUE.add(job);
            }
            notifyQueueChanged();
            ensureForegroundAndPump();
        }
        return START_NOT_STICKY;
    }

    private QueueJob buildJobFromIntent(Intent intent) {
        QueueJob job = new QueueJob();
        String id = intent.getStringExtra(EXTRA_JOB_ID);
        job.id = (id != null && !id.isEmpty()) ? id : UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        job.url = intent.getStringExtra(EXTRA_URL).trim();
        job.formatId = intent.getStringExtra(EXTRA_FORMAT_ID);
        job.isAudio = intent.getBooleanExtra(EXTRA_IS_AUDIO, false);
        job.isImage = intent.getBooleanExtra(EXTRA_IS_IMAGE, false);
        job.mp3Bitrate = intent.getIntExtra(EXTRA_MP3_BITRATE, AppSettings.getMp3Bitrate(this));
        String spec = intent.getStringExtra(EXTRA_FORMAT_SPEC);
        if (spec == null || spec.isEmpty()) {
            spec = job.isImage ? DownloadEngine.THUMBNAIL_SPEC
                    : job.isAudio ? DownloadEngine.DEFAULT_AUDIO_SPEC
                    : DownloadEngine.DEFAULT_VIDEO_SPEC;
        }
        job.formatSpec = spec;
        String label = intent.getStringExtra(EXTRA_FORMAT_LABEL);
        if (label == null || label.isEmpty()) {
            label = job.isImage ? "HD Thumbnail" : job.isAudio ? ("MP3 " + job.mp3Bitrate + "k") : "Best MP4";
        }
        job.formatLabel = label;
        String title = intent.getStringExtra(EXTRA_TITLE);
        job.title = (title != null && !title.trim().isEmpty())
                ? title.trim()
                : UrlUtils.detectPlatform(job.url) + " video";
        job.thumbUrl = intent.getStringExtra(EXTRA_THUMB_URL);
        String clip = intent.getStringExtra(EXTRA_CLIP_RANGE);
        job.clipRange = (clip != null && !clip.trim().isEmpty()) ? clip.trim() : null;
        job.status = JobStatus.QUEUED;
        job.stage = "Queued";
        job.stats = job.formatLabel;
        return job;
    }

    private void handlePause(String jobId) {
        String target = (jobId != null && !jobId.isEmpty()) ? jobId : activeJobId;
        if (target == null) return;
        if (target.equals(activeJobId)) {
            new Thread(() -> DownloadEngine.pause(target)).start();
        }
        synchronized (QUEUE) {
            for (QueueJob j : QUEUE) {
                if (target.equals(j.id) && j.status == JobStatus.QUEUED) {
                    j.status = JobStatus.PAUSED;
                    j.stage = "Paused";
                    break;
                }
            }
        }
        notifyQueueChanged();
        stopIfIdle();
    }

    private void handleCancel(String jobId) {
        String target = (jobId != null && !jobId.isEmpty()) ? jobId : activeJobId;
        if (target == null) return;
        if (target.equals(activeJobId)) {
            new Thread(() -> DownloadEngine.cancel(target)).start();
        }
        boolean wasPaused = false;
        synchronized (QUEUE) {
            for (QueueJob j : QUEUE) {
                if (target.equals(j.id) && (j.status == JobStatus.QUEUED || j.status == JobStatus.PAUSED)) {
                    wasPaused = (j.status == JobStatus.PAUSED);
                    j.status = JobStatus.CANCELLED;
                    j.stage = "Cancelled";
                    break;
                }
            }
        }
        if (wasPaused) DownloadEngine.cleanupJobFiles(this, target);
        notifyQueueChanged();
        stopIfIdle();
    }

    private void handleCancelAll() {
        String pid = activeJobId;
        synchronized (QUEUE) {
            for (QueueJob j : QUEUE) {
                if (j.status == JobStatus.QUEUED) {
                    j.status = JobStatus.CANCELLED;
                    j.stage = "Cancelled";
                }
            }
        }
        notifyQueueChanged();
        if (pid != null) {
            new Thread(() -> DownloadEngine.cancel(pid)).start();
        } else {
            stopIfIdle();
        }
    }

    private void ensureForegroundAndPump() {
        QueueJob next = peekFirstActiveOrQueued();
        String notifTitle = next != null ? next.title : "Preparing queue...";
        String notifJobId = next != null ? next.id : activeJobId;
        int pending = getPendingCount();
        String sub = pending > 1 ? ("Queue · " + pending + " remaining") : (next != null ? next.formatLabel : "Downloading");
        Notification initNotif = buildProgressNotification(notifJobId, notifTitle, sub, "Starting download...", 0, true, null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_PROGRESS_ID, initNotif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_PROGRESS_ID, initNotif);
        }

        if (workerRunning.compareAndSet(false, true)) {
            acquireWakeLock();
            executor.execute(this::pumpQueueLoop);
        }
    }

    private QueueJob peekFirstActiveOrQueued() {
        synchronized (QUEUE) {
            for (QueueJob j : QUEUE) {
                if (j.status == JobStatus.ACTIVE) return j;
            }
            for (QueueJob j : QUEUE) {
                if (j.status == JobStatus.QUEUED) return j;
            }
        }
        return null;
    }

    private QueueJob claimNextQueued() {
        synchronized (QUEUE) {
            for (QueueJob j : QUEUE) {
                if (j.status == JobStatus.QUEUED) {
                    j.status = JobStatus.ACTIVE;
                    j.stage = "Starting download...";
                    j.progress = 0;
                    j.error = null;
                    return j;
                }
            }
        }
        return null;
    }

    private void pumpQueueLoop() {
        try {
            while (true) {
                QueueJob job = claimNextQueued();
                if (job == null) break;
                executeOneJob(job);
            }
        } finally {
            activeJobId = null;
            workerRunning.set(false);
            releaseWakeLock();
            trimDoneJobs();
            notifyQueueChanged();
            // Double check if something arrived right as worker exited
            if (peekFirstActiveOrQueued() != null) {
                ensureForegroundAndPump();
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE);
                } else {
                    stopForeground(true);
                }
                stopSelf();
            }
        }
    }

    private void executeOneJob(QueueJob job) {
        final String processId = job.id;
        activeJobId = processId;
        notifyQueueChanged();

        Bitmap thumbBmp = fetchThumbBitmap(job.thumbUrl);
        long[] lastNotifMs = new long[]{0L};
        try {
            DownloadItem saved = DownloadEngine.download(
                    getApplicationContext(),
                    job.url,
                    job.formatId,
                    job.formatSpec,
                    job.formatLabel,
                    job.isAudio,
                    job.isImage,
                    job.thumbUrl,
                    job.title,
                    job.mp3Bitrate,
                    job.clipRange,
                    processId,
                    new DownloadEngine.Callback() {
                        @Override
                        public void onStage(String stage, int progress, String stats) {
                            String curTitle;
                            synchronized (QUEUE) {
                                job.stage = stage;
                                job.progress = progress;
                                job.stats = stats;
                                curTitle = job.title;
                            }
                            notifyQueueChanged();
                            long now = System.currentTimeMillis();
                            if (now - lastNotifMs[0] > 420 || progress >= 95) {
                                lastNotifMs[0] = now;
                                int rem = getPendingCount();
                                String sub = rem > 1
                                        ? (job.formatLabel + " · " + rem + " in queue")
                                        : job.formatLabel;
                                String line = (stats != null && !stats.isEmpty()) ? (stage + " · " + stats) : stage;
                                updateProgressNotification(processId, curTitle, sub, line, progress, progress <= 0, thumbBmp);
                            }
                        }

                        @Override
                        public void onTitleResolved(String title) {
                            if (title == null || title.trim().isEmpty()) return;
                            synchronized (QUEUE) {
                                job.title = title.trim();
                            }
                            notifyQueueChanged();
                        }
                    }
            );

            Bitmap preview = saved.isImage
                    ? loadSavedImageBitmap(saved)
                    : (thumbBmp != null ? thumbBmp : extractVideoFrame(saved));
            if (preview != null) {
                saved.thumbPath = ThumbCache.saveThumbnail(getApplicationContext(), saved.id, preview);
            }
            saved.durationSeconds = saved.isImage ? 0L : ThumbCache.extractDurationSeconds(getApplicationContext(), saved);
            HistoryStore.addTop(getApplicationContext(), saved);

            synchronized (QUEUE) {
                job.status = JobStatus.DONE;
                job.progress = 100;
                job.stage = "Saved to " + AppSettings.getSaveFolderDisplay(getApplicationContext());
                job.savedItem = saved;
            }
            notifyQueueChanged();
            MAIN.post(() -> {
                Listener l = listener;
                if (l != null) l.onDownloadComplete(saved);
            });
            postCompletedNotification(saved, preview);
        } catch (DownloadEngine.PausedException pe) {
            synchronized (QUEUE) {
                job.status = JobStatus.PAUSED;
                job.stage = job.progress > 0 ? ("Paused · " + job.progress + "%") : "Paused";
                job.error = null;
            }
            notifyQueueChanged();
        } catch (DownloadEngine.CancelledException ce) {
            QueueJob snap;
            synchronized (QUEUE) {
                job.status = JobStatus.CANCELLED;
                job.stage = "Cancelled";
                job.error = null;
                snap = job.copy();
            }
            notifyQueueChanged();
            MAIN.post(() -> {
                Listener l = listener;
                if (l != null) l.onDownloadCancelled(snap);
            });
        } catch (Throwable t) {
            String msg = cleanErrorMessage(t);
            QueueJob snap;
            synchronized (QUEUE) {
                job.status = JobStatus.FAILED;
                job.stage = "Failed";
                job.error = msg;
                snap = job.copy();
            }
            notifyQueueChanged();
            MAIN.post(() -> {
                Listener l = listener;
                if (l != null) l.onDownloadFailed(snap, msg);
            });
            postFailedNotification(snap, msg);
        } finally {
            activeJobId = null;
        }
    }

    private static void trimDoneJobs() {
        synchronized (QUEUE) {
            // Auto-hide DONE items once the entire queue finishes so the home screen stays clean
            boolean anyPending = false;
            for (QueueJob j : QUEUE) {
                if (j.status == JobStatus.ACTIVE || j.status == JobStatus.QUEUED) {
                    anyPending = true;
                    break;
                }
            }
            if (!anyPending) {
                QUEUE.removeIf(j -> j.status == JobStatus.DONE || j.status == JobStatus.CANCELLED);
            }
        }
    }

    private static void notifyQueueChanged() {
        List<QueueJob> snap = getQueueSnapshot();
        MAIN.post(() -> {
            Listener l = listener;
            if (l != null) l.onQueueChanged(snap);
        });
    }

    private Notification buildProgressNotification(String jobId, String title, String subText, String text, int progress, boolean indeterminate, Bitmap thumb) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent cancelIntent = new Intent(this, DownloadService.class);
        cancelIntent.setAction(ACTION_CANCEL);
        if (jobId != null) cancelIntent.putExtra(EXTRA_JOB_ID, jobId);
        PendingIntent cancelPi = PendingIntent.getService(this, 1, cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent pauseIntent = new Intent(this, DownloadService.class);
        pauseIntent.setAction(ACTION_PAUSE);
        if (jobId != null) pauseIntent.putExtra(EXTRA_JOB_ID, jobId);
        PendingIntent pausePi = PendingIntent.getService(this, 2, pauseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, VideoFetchApp.CHANNEL_DOWNLOADS)
                : new Notification.Builder(this);

        b.setSmallIcon(R.drawable.ic_download)
                .setColor(0xFF18181B)
                .setSubText(subText != null && !subText.isEmpty() ? subText : "Downloading")
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setShowWhen(false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, Math.max(0, Math.min(100, progress)), indeterminate)
                .setContentIntent(contentPi)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_pause),
                        "Pause",
                        pausePi
                ).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_close),
                        "Cancel",
                        cancelPi
                ).build());

        if (thumb != null) b.setLargeIcon(thumb);
        return b.build();
    }

    private void updateProgressNotification(String jobId, String title, String subText, String text, int progress, boolean indeterminate, Bitmap thumb) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_PROGRESS_ID, buildProgressNotification(jobId, title, subText, text, progress, indeterminate, thumb));
        }
    }

    private void postCompletedNotification(DownloadItem item, Bitmap thumb) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;

        int reqBase = 100 + (doneCounter * 3);
        PendingIntent playPi;
        if (item.isImage) {
            Intent viewIntent = new Intent(Intent.ACTION_VIEW);
            viewIntent.setDataAndType(Uri.parse(item.contentUri), item.mimeType);
            viewIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            playPi = PendingIntent.getActivity(this, reqBase, viewIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        } else {
            Intent playIntent = new Intent(this, MediaPlayerActivity.class);
            playIntent.putExtra(MediaPlayerActivity.EXTRA_URI, item.contentUri);
            playIntent.putExtra(MediaPlayerActivity.EXTRA_TITLE, item.title);
            playIntent.putExtra(MediaPlayerActivity.EXTRA_MIME, item.mimeType);
            playIntent.putExtra(MediaPlayerActivity.EXTRA_FORMAT, item.formatLabel);
            playIntent.putExtra(MediaPlayerActivity.EXTRA_PLATFORM, item.platform);
            playIntent.putExtra(MediaPlayerActivity.EXTRA_IS_AUDIO, item.isAudio);
            playIntent.putExtra(MediaPlayerActivity.EXTRA_THUMB_PATH, item.thumbPath);
            playIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            playPi = PendingIntent.getActivity(this, reqBase, playIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }

        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.setType(item.mimeType);
        shareIntent.putExtra(Intent.EXTRA_STREAM, Uri.parse(item.contentUri));
        shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(shareIntent, "Share media");
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent sharePi = PendingIntent.getActivity(this, reqBase + 1, chooser,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, VideoFetchApp.CHANNEL_COMPLETE)
                : new Notification.Builder(this);

        String folder = AppSettings.getSaveFolderDisplay(this);
        StringBuilder sub = new StringBuilder();
        if (item.platform != null && !item.platform.isEmpty()) sub.append(item.platform);
        if (item.formatLabel != null && !item.formatLabel.isEmpty()) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append(item.formatLabel);
        }
        if (item.sizeBytes > 0) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append(UrlUtils.formatBytes(item.sizeBytes));
        }
        String summary = sub.length() > 0 ? sub + " · Saved to " + folder : "Saved to " + folder;

        b.setSmallIcon(R.drawable.ic_download)
                .setColor(0xFF18181B)
                .setSubText("Download complete")
                .setContentTitle(item.title)
                .setContentText(summary)
                .setCategory(Notification.CATEGORY_STATUS)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(playPi)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, item.isImage ? R.drawable.ic_image : R.drawable.ic_play),
                        item.isImage ? "View" : item.isAudio ? "Listen" : "Watch",
                        playPi
                ).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_share),
                        "Share",
                        sharePi
                ).build());

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            b.setDefaults(Notification.DEFAULT_ALL).setPriority(Notification.PRIORITY_HIGH);
        }

        if (thumb != null) {
            b.setLargeIcon(thumb);
            b.setStyle(new Notification.BigPictureStyle()
                    .bigPicture(thumb)
                    .bigLargeIcon((Bitmap) null)
                    .setSummaryText(summary));
        } else {
            b.setStyle(new Notification.BigTextStyle()
                    .setBigContentTitle(item.title)
                    .bigText(summary));
        }

        nm.notify(NOTIF_DONE_BASE_ID + (doneCounter++ % 50), b.build());
    }

    private void postFailedNotification(QueueJob job, String error) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;

        int reqBase = 500 + (doneCounter * 2);
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, reqBase, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent retryIntent = new Intent(this, DownloadService.class);
        retryIntent.setAction(ACTION_RETRY);
        retryIntent.putExtra(EXTRA_JOB_ID, job.id);
        retryIntent.putExtra(EXTRA_URL, job.url);
        retryIntent.putExtra(EXTRA_FORMAT_ID, job.formatId);
        retryIntent.putExtra(EXTRA_FORMAT_SPEC, job.formatSpec);
        retryIntent.putExtra(EXTRA_FORMAT_LABEL, job.formatLabel);
        retryIntent.putExtra(EXTRA_IS_AUDIO, job.isAudio);
        retryIntent.putExtra(EXTRA_IS_IMAGE, job.isImage);
        retryIntent.putExtra(EXTRA_TITLE, job.title);
        retryIntent.putExtra(EXTRA_THUMB_URL, job.thumbUrl);
        retryIntent.putExtra(EXTRA_MP3_BITRATE, job.mp3Bitrate);
        PendingIntent retryPi = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? PendingIntent.getForegroundService(this, reqBase + 1, retryIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)
                : PendingIntent.getService(this, reqBase + 1, retryIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, VideoFetchApp.CHANNEL_COMPLETE)
                : new Notification.Builder(this);

        b.setSmallIcon(R.drawable.ic_close)
                .setColor(0xFF3F2024)
                .setSubText("Download failed")
                .setContentTitle(job.title)
                .setContentText(error)
                .setStyle(new Notification.BigTextStyle().setBigContentTitle(job.title).bigText(error))
                .setCategory(Notification.CATEGORY_ERROR)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_refresh),
                        "Retry",
                        retryPi
                ).build());

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            b.setDefaults(Notification.DEFAULT_ALL).setPriority(Notification.PRIORITY_HIGH);
        }

        nm.notify(NOTIF_DONE_BASE_ID + (doneCounter++ % 50), b.build());
    }

    private Bitmap fetchThumbBitmap(String urlStr) {
        if (urlStr == null || urlStr.trim().isEmpty()) return null;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(5000);
            conn.connect();
            try (InputStream in = conn.getInputStream()) {
                return BitmapFactory.decodeStream(in);
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private Bitmap loadSavedImageBitmap(DownloadItem item) {
        if (item == null || item.contentUri == null) return null;
        try (InputStream in = getContentResolver().openInputStream(Uri.parse(item.contentUri))) {
            return in != null ? BitmapFactory.decodeStream(in) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Bitmap extractVideoFrame(DownloadItem item) {
        if (item == null || item.isAudio || item.contentUri == null) return null;
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(this, Uri.parse(item.contentUri));
            return mmr.getFrameAtTime(1000000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        } catch (Throwable ignored) {
            return null;
        } finally {
            try {
                mmr.release();
            } catch (Throwable ignored) {
            }
        }
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SenseiDown:DownloadLock");
                wakeLock.acquire(60 * 60 * 1000L);
            }
        } catch (Exception ignored) {
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {
        }
        wakeLock = null;
    }

    private void stopIfIdle() {
        if (!workerRunning.get() && !isDownloading()) {
            stopSelf();
        }
    }

    private static String cleanErrorMessage(Throwable t) {
        String msg = t.getMessage();
        if (msg == null || msg.trim().isEmpty()) {
            return t.getClass().getSimpleName();
        }
        String[] lines = msg.split("\\r?\\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (line.startsWith("ERROR:")) {
                line = line.substring(6).trim();
                return line.length() > 180 ? line.substring(0, 180) + "…" : line;
            }
        }
        msg = msg.trim();
        return msg.length() > 180 ? msg.substring(0, 180) + "…" : msg;
    }

    @Override
    public void onDestroy() {
        releaseWakeLock();
        executor.shutdownNow();
        super.onDestroy();
    }
}
