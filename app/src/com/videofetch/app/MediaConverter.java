package com.videofetch.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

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

    private static final Pattern TITLE_NOISE = Pattern.compile(
            "\\s*[\\(\\[]\\s*(official\\s*(music\\s*)?(video|audio|mv|lyric(s)?(\\s*video)?|visualizer|hd|4k)|mv|m/v|lyrics?|audio|hd|hq|4k|1080p|full\\s*song|prod\\.?[^\\)\\]]*)\\s*[\\)\\]]\\s*$",
            Pattern.CASE_INSENSITIVE
    );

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

                String[] tags = parseSmartTags(srcItem.title, srcItem.platform);
                String year = String.valueOf(Calendar.getInstance().get(Calendar.YEAR));
                File coverFile = null;
                try {
                    Bitmap coverBmp = ThumbCache.loadFromDisk(srcItem.id, srcItem.thumbPath);
                    if (coverBmp == null) {
                        coverBmp = extractFrameForCover(inputFile);
                    }
                    if (coverBmp != null) {
                        coverFile = writeSquareCoverJpeg(coverBmp, new File(workDir, "cover.jpg"));
                    }
                } catch (Throwable ignored) {
                }

                if (coverFile != null && coverFile.exists() && coverFile.length() > 0) {
                    try {
                        runFfmpeg(ctx, new String[]{
                                "-y",
                                "-i", inputFile.getAbsolutePath(),
                                "-i", coverFile.getAbsolutePath(),
                                "-map", "0:a:0", "-map", "1:v:0",
                                "-c:a", "libmp3lame", "-b:a", kbps + "k",
                                "-c:v", "copy",
                                "-id3v2_version", "3",
                                "-metadata", "title=" + tags[0],
                                "-metadata", "artist=" + tags[1],
                                "-metadata", "album=Sensei Down",
                                "-metadata", "date=" + year,
                                "-metadata", "comment=Extracted by Sensei Down",
                                "-metadata:s:v", "title=Album cover",
                                "-metadata:s:v", "comment=Cover (front)",
                                "-disposition:v", "attached_pic",
                                outFile.getAbsolutePath()
                        });
                        ffArgs = null;
                    } catch (Throwable ignored) {
                        try { outFile.delete(); } catch (Throwable ignored2) {}
                        ffArgs = buildPlainMp3Args(inputFile, outFile, kbps, tags, year);
                    }
                } else {
                    ffArgs = buildPlainMp3Args(inputFile, outFile, kbps, tags, year);
                }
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

            if (ffArgs != null) {
                runFfmpeg(ctx, ffArgs);
            }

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
                Bitmap coverBmp = ThumbCache.loadFromDisk(srcItem.id, srcItem.thumbPath);
                if (coverBmp != null) {
                    item.thumbPath = ThumbCache.saveThumbnail(ctx, item.id, coverBmp);
                }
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

    /**
     * Smart MP3 ID3v2.3 Tag & Square Cover Art Writer (#36).
     * Never throws: if cover fetching or remuxing fails, leaves the original MP3 intact.
     */
    public static void tagMp3WithArt(Context ctx, File mp3File, File workDir,
                                     String rawTitle, String platform, String thumbUrl,
                                     Bitmap preloadedThumb) {
        if (ctx == null || mp3File == null || !mp3File.exists() || mp3File.length() == 0) return;
        File tagged = null;
        File coverFile = null;
        try {
            File dir = (workDir != null && workDir.exists()) ? workDir : ctx.getCacheDir();
            String[] tags = parseSmartTags(rawTitle, platform);
            String year = String.valueOf(Calendar.getInstance().get(Calendar.YEAR));

            Bitmap bmp = preloadedThumb;
            if (bmp == null && thumbUrl != null && !thumbUrl.trim().isEmpty()) {
                bmp = fetchCoverBitmap(thumbUrl.trim());
            }
            if (bmp != null) {
                coverFile = writeSquareCoverJpeg(bmp, new File(dir, "id3_cover_" + System.nanoTime() + ".jpg"));
                if (preloadedThumb == null && !bmp.isRecycled()) {
                    bmp.recycle();
                }
            }

            tagged = new File(dir, "id3_tagged_" + System.nanoTime() + ".mp3");
            List<String> args = new ArrayList<>();
            args.add("-y");
            args.add("-i");
            args.add(mp3File.getAbsolutePath());
            if (coverFile != null && coverFile.exists() && coverFile.length() > 0) {
                args.add("-i");
                args.add(coverFile.getAbsolutePath());
                args.add("-map");
                args.add("0:a:0");
                args.add("-map");
                args.add("1:v:0");
                args.add("-c:a");
                args.add("copy");
                args.add("-c:v");
                args.add("copy");
                args.add("-metadata:s:v");
                args.add("title=Album cover");
                args.add("-metadata:s:v");
                args.add("comment=Cover (front)");
                args.add("-disposition:v");
                args.add("attached_pic");
            } else {
                args.add("-map");
                args.add("0:a:0");
                args.add("-c:a");
                args.add("copy");
            }
            args.add("-id3v2_version");
            args.add("3");
            args.add("-metadata");
            args.add("title=" + tags[0]);
            args.add("-metadata");
            args.add("artist=" + tags[1]);
            args.add("-metadata");
            args.add("album=Sensei Down");
            args.add("-metadata");
            args.add("date=" + year);
            args.add("-metadata");
            args.add("comment=Downloaded with Sensei Down");
            args.add(tagged.getAbsolutePath());

            runFfmpeg(ctx, args.toArray(new String[0]));

            if (tagged.exists() && tagged.length() >= (long) (mp3File.length() * 0.85)) {
                if (mp3File.delete()) {
                    if (!tagged.renameTo(mp3File)) {
                        copyFile(tagged, mp3File);
                    }
                } else {
                    copyFile(tagged, mp3File);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            activeProcess = null;
            if (coverFile != null && coverFile.exists()) {
                try { coverFile.delete(); } catch (Throwable ignored) {}
            }
            if (tagged != null && tagged.exists()) {
                try { tagged.delete(); } catch (Throwable ignored) {}
            }
        }
    }

    private static String[] buildPlainMp3Args(File inputFile, File outFile, int kbps, String[] tags, String year) {
        return new String[]{
                "-y", "-i", inputFile.getAbsolutePath(),
                "-vn", "-c:a", "libmp3lame", "-b:a", kbps + "k",
                "-id3v2_version", "3",
                "-metadata", "title=" + tags[0],
                "-metadata", "artist=" + tags[1],
                "-metadata", "album=Sensei Down",
                "-metadata", "date=" + year,
                "-metadata", "comment=Extracted by Sensei Down",
                outFile.getAbsolutePath()
        };
    }

    public static String[] parseSmartTags(String rawTitle, String fallbackArtist) {
        String title = rawTitle == null ? "" : rawTitle.trim();
        for (int i = 0; i < 3; i++) {
            String stripped = TITLE_NOISE.matcher(title).replaceAll("").trim();
            if (stripped.equals(title)) break;
            if (!stripped.isEmpty()) title = stripped;
        }
        title = title.replaceAll("\\s+", " ").trim();
        String artist = (fallbackArtist != null && !fallbackArtist.trim().isEmpty())
                ? fallbackArtist.trim() : "Sensei Down";

        String[] seps = new String[]{" - ", " — ", " – "};
        for (String sep : seps) {
            int idx = title.indexOf(sep);
            if (idx > 0 && idx + sep.length() < title.length()) {
                String left = title.substring(0, idx).trim();
                String right = title.substring(idx + sep.length()).trim();
                if (!left.isEmpty() && left.length() <= 48 && !right.isEmpty()) {
                    artist = left;
                    title = right;
                    break;
                }
            }
        }
        if (title.isEmpty()) title = "Sensei Down Audio";
        return new String[]{title, artist};
    }

    private static Bitmap extractFrameForCover(File videoFile) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(videoFile.getAbsolutePath());
            return mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        } catch (Throwable ignored) {
            return null;
        } finally {
            try { mmr.release(); } catch (Throwable ignored) {}
        }
    }

    private static Bitmap fetchCoverBitmap(String thumbUrl) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(thumbUrl).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(7000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            if (conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) return null;
            try (InputStream in = conn.getInputStream()) {
                return BitmapFactory.decodeStream(in);
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static File writeSquareCoverJpeg(Bitmap src, File dest) {
        Bitmap crop = null;
        Bitmap scaled = null;
        try {
            int w = src.getWidth();
            int h = src.getHeight();
            if (w <= 0 || h <= 0) return null;
            int side = Math.min(w, h);
            int x = (w - side) / 2;
            int y = (h - side) / 2;
            Bitmap out = src;
            if (w != h) {
                crop = Bitmap.createBitmap(src, x, y, side, side);
                out = crop;
            }
            if (side > 640) {
                scaled = Bitmap.createScaledBitmap(out, 640, 640, true);
                out = scaled;
            }
            try (FileOutputStream fos = new FileOutputStream(dest)) {
                if (!out.compress(Bitmap.CompressFormat.JPEG, 90, fos)) return null;
                fos.flush();
            }
            return dest.exists() && dest.length() > 0 ? dest : null;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (scaled != null && scaled != src && scaled != crop && !scaled.isRecycled()) {
                scaled.recycle();
            }
            if (crop != null && crop != src && !crop.isRecycled()) {
                crop.recycle();
            }
        }
    }

    private static void copyFile(File src, File dst) throws IOException {
        try (InputStream in = new java.io.FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            out.flush();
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
