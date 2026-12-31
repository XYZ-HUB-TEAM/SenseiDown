package com.videofetch.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Offline FFmpeg media tools for saved Library items:
 * - Extract MP3 (at user's chosen bitrate: 128 / 192 / 320 kbps)
 * - Compress Video (720p max H.264 + AAC 96k faststart)
 * - Convert to GIF (10s max, 420px wide, 12fps Lanczos)
 */
public class MediaConverter {
    public enum Mode {
        EXTRACT_MP3,
        COMPRESS_VIDEO,
        MAKE_GIF
    }

    public static volatile Process activeProcess = null;

    public static void cancelActive() {
        Process p = activeProcess;
        if (p != null) {
            try {
                p.destroyForcibly();
            } catch (Throwable ignored) {
            }
        }
    }

    public static DownloadItem convert(Context ctx, DownloadItem srcItem, Mode mode) throws Exception {
        if (srcItem == null) throw new IOException("No source file");
        DownloadEngine.ensureEngineReady(ctx, null);

        String jobId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        File workDir = new File(ctx.getCacheDir(), "conv_" + jobId);
        if (!workDir.exists()) workDir.mkdirs();

        try {
            File inputFile = materializeInput(ctx, srcItem, workDir);
            String cleanTitle = UrlUtils.sanitizeFileName(srcItem.title, "media");

            File outFile;
            String mime;
            String formatLabel;
            boolean outIsAudio = false;
            boolean outIsImage = false;
            String[] ffArgs;

            if (mode == Mode.EXTRACT_MP3) {
                int kbps = AppSettings.getMp3Bitrate(ctx);
                outFile = new File(workDir, cleanTitle + ".mp3");
                mime = "audio/mpeg";
                formatLabel = "MP3 " + kbps + "k";
                outIsAudio = true;
                ffArgs = new String[]{
                        "-y", "-i", inputFile.getAbsolutePath(),
                        "-vn", "-c:a", "libmp3lame", "-b:a", kbps + "k",
                        outFile.getAbsolutePath()
                };
            } else if (mode == Mode.COMPRESS_VIDEO) {
                outFile = new File(workDir, cleanTitle + " (Compressed).mp4");
                mime = "video/mp4";
                formatLabel = "Compressed MP4";
                ffArgs = new String[]{
                        "-y", "-i", inputFile.getAbsolutePath(),
                        "-vf", "scale='min(720,iw)':-2",
                        "-c:v", "libx264", "-preset", "veryfast", "-crf", "28",
                        "-c:a", "aac", "-b:a", "96k",
                        "-movflags", "+faststart",
                        outFile.getAbsolutePath()
                };
            } else {
                outFile = new File(workDir, cleanTitle + ".gif");
                mime = "image/gif";
                formatLabel = "GIF";
                outIsImage = true;
                ffArgs = new String[]{
                        "-y", "-t", "10", "-i", inputFile.getAbsolutePath(),
                        "-vf", "fps=12,scale=420:-1:flags=lanczos",
                        outFile.getAbsolutePath()
                };
            }

            runFfmpeg(ctx, ffArgs);

            if (!outFile.exists() || outFile.length() == 0) {
                throw new IOException("Conversion produced an empty file.");
            }

            MediaSaver.SavedFile saved = MediaSaver.saveToDownloads(ctx, outFile, outFile.getName(), mime);

            DownloadItem item = new DownloadItem();
            item.id = jobId;
            item.title = stripExt(saved.displayName);
            item.fileName = saved.displayName;
            item.sourceUrl = srcItem.sourceUrl;
            item.contentUri = saved.contentUri;
            item.localPath = saved.localPath;
            item.mimeType = saved.mimeType;
            item.formatLabel = formatLabel;
            item.platform = srcItem.platform != null && !srcItem.platform.isEmpty() ? srcItem.platform : "Sensei";
            item.sizeBytes = saved.sizeBytes;
            item.timestamp = System.currentTimeMillis();
            item.isAudio = outIsAudio;
            item.isImage = outIsImage;
            if (!outIsAudio && !outIsImage) {
                item.durationSeconds = ThumbCache.extractDurationSeconds(ctx, item);
                Bitmap bmp = ThumbCache.loadFromDisk(srcItem.id, srcItem.thumbPath);
                if (bmp != null) {
                    item.thumbPath = ThumbCache.saveThumbnail(ctx, item.id, bmp);
                }
            } else if (outIsImage) {
                ThumbCache.LoadedMeta m = ThumbCache.loadOrExtract(ctx, item);
                item.thumbPath = m.thumbPath;
            } else {
                item.durationSeconds = ThumbCache.extractDurationSeconds(ctx, item);
            }
            HistoryStore.addTop(ctx, item);
            return item;
        } finally {
            activeProcess = null;
            deleteRec(workDir);
        }
    }

    private static File materializeInput(Context ctx, DownloadItem item, File workDir) throws IOException {
        String ext = ".mp4";
        if (item.fileName != null && item.fileName.lastIndexOf('.') >= 0) {
            ext = item.fileName.substring(item.fileName.lastIndexOf('.'));
        }
        File dest = new File(workDir, "input" + ext);
        if (item.contentUri != null && !item.contentUri.isEmpty()) {
            try (InputStream in = ctx.getContentResolver().openInputStream(Uri.parse(item.contentUri));
                 FileOutputStream out = new FileOutputStream(dest)) {
                if (in == null) throw new IOException("Cannot open saved file");
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                out.flush();
                return dest;
            }
        }
        if (item.localPath != null && new File(item.localPath).exists()) {
            return new File(item.localPath);
        }
        throw new IOException("Source file is no longer available on device.");
    }

    private static void runFfmpeg(Context ctx, String[] args) throws Exception {
        File bin = new File(ctx.getApplicationInfo().nativeLibraryDir, "libffmpeg.so");
        if (!bin.exists()) throw new IOException("FFmpeg binary missing");
        File pkgRoot = new File(ctx.getNoBackupFilesDir(), "youtubedl-android/packages");
        String ldPath = pkgRoot.getAbsolutePath() + "/ffmpeg/usr/lib:"
                + pkgRoot.getAbsolutePath() + "/python/usr/lib:"
                + pkgRoot.getAbsolutePath() + "/aria2c/usr/lib";

        List<String> cmd = new ArrayList<>();
        cmd.add(bin.getAbsolutePath());
        Collections.addAll(cmd, args);

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        pb.environment().put("LD_LIBRARY_PATH", ldPath);
        Process p = pb.start();
        activeProcess = p;

        ByteArrayOutputStream log = new ByteArrayOutputStream();
        try (InputStream in = p.getInputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                if (log.size() < 32768) log.write(buf, 0, n);
            }
        }
        int exit = p.waitFor();
        if (exit != 0) {
            throw new IOException("FFmpeg conversion failed (code " + exit + ")");
        }
    }

    private static String stripExt(String name) {
        int d = name.lastIndexOf('.');
        return d > 0 ? name.substring(0, d) : name;
    }

    private static void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRec(c);
            }
        }
        try {
            f.delete();
        } catch (Throwable ignored) {
        }
    }
}
