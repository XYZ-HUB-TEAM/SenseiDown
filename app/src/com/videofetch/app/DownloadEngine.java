package com.videofetch.app;

import android.content.Context;
import android.net.Uri;

import com.yausername.aria2c.Aria2c;
import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.youtubedl_android.mapper.VideoFormat;
import com.yausername.youtubedl_android.mapper.VideoInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import kotlin.Unit;
import kotlin.jvm.functions.Function3;

public class DownloadEngine {
    public static final String DEFAULT_VIDEO_SPEC = "bestvideo[ext=mp4]+bestaudio[ext=m4a]/bestvideo+bestaudio[ext=m4a]/bestvideo+bestaudio/best[ext=mp4]/best";
    public static final String DEFAULT_AUDIO_SPEC = "bestaudio/best";
    public static final String THUMBNAIL_SPEC = "thumbnail";

    public static class FormatOption {
        public final String id;
        public final String chipLabel;
        public final String fullLabel;
        public final String formatSpec;
        public final boolean isAudio;
        public final boolean isImage;
        public final int qualityRank;
        public final int fps;
        public final long estSizeBytes;
        // Cached direct CDN stream URLs from scanRealFormats (skips 2nd yt-dlp boot completely!)
        public String directVideoUrl;
        public String directAudioUrl;
        public String directImageUrl;
        public String directVideoExt = "mp4";
        public String directAudioExt = "m4a";
        public long directVideoSize;
        public long directAudioSize;
        public Map<String, String> httpHeaders;

        public FormatOption(String id, String chipLabel, String fullLabel, String formatSpec,
                            boolean isAudio, int qualityRank, int fps, long estSizeBytes) {
            this(id, chipLabel, fullLabel, formatSpec, isAudio, false, qualityRank, fps, estSizeBytes);
        }

        public FormatOption(String id, String chipLabel, String fullLabel, String formatSpec,
                            boolean isAudio, boolean isImage, int qualityRank, int fps, long estSizeBytes) {
            this.id = id;
            this.chipLabel = chipLabel;
            this.fullLabel = fullLabel;
            this.formatSpec = formatSpec;
            this.isAudio = isAudio;
            this.isImage = isImage;
            this.qualityRank = qualityRank;
            this.fps = fps;
            this.estSizeBytes = estSizeBytes;
        }
    }

    public static class FormatScanResult {
        public String url;
        public String title;
        public String uploader;
        public String platform;
        public String thumbnailUrl;
        public long durationSeconds;
        public boolean scannedReal;
        public long scannedAtMs = System.currentTimeMillis();
        public List<FormatOption> formats = new ArrayList<>();
    }

    public enum QualityPreset {
        BEST("Best MP4", DEFAULT_VIDEO_SPEC, false),
        P2160("4K MP4", "bestvideo[height<=2160][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=2160]+bestaudio[ext=m4a]/bestvideo[height<=2160]+bestaudio/best[height<=2160]/best", false),
        P1440("2K MP4", "bestvideo[height<=1440][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=1440]+bestaudio[ext=m4a]/bestvideo[height<=1440]+bestaudio/best[height<=1440]/best", false),
        P1080("1080p MP4", "bestvideo[height<=1080][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=1080]+bestaudio[ext=m4a]/bestvideo[height<=1080]+bestaudio/best[height<=1080]/best", false),
        P720("720p MP4", "bestvideo[height<=720][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=720]+bestaudio[ext=m4a]/bestvideo[height<=720]+bestaudio/best[height<=720]/best", false),
        P480("480p MP4", "bestvideo[height<=480][ext=mp4]+bestaudio[ext=m4a]/bestvideo[height<=480]+bestaudio[ext=m4a]/bestvideo[height<=480]+bestaudio/best[height<=480]/best", false),
        MP3("MP3", DEFAULT_AUDIO_SPEC, true);

        public final String label;
        public final String formatSpec;
        public final boolean isAudio;

        QualityPreset(String label, String formatSpec, boolean isAudio) {
            this.label = label;
            this.formatSpec = formatSpec;
            this.isAudio = isAudio;
        }
    }

    public static class PreviewInfo {
        public String url;
        public String title;
        public String uploader;
        public String platform;
        public String thumbnailUrl;
        public long durationSeconds;
        public long approxSizeBytes;
        public boolean isDirectMedia;
    }

    public interface Callback {
        void onStage(String stage, int progress, String stats);
        void onTitleResolved(String title);
    }

    public interface WarmupListener {
        void onReady(boolean ariaReady);
        void onFailed(String reason);
    }

    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
    private static final Pattern ARIA_PERCENT = Pattern.compile("\\((\\d{1,3})%\\)");
    private static final Pattern ARIA_DL_SPEED = Pattern.compile("DL:([^\\s\\]]+)");
    private static final Pattern ARIA_ETA = Pattern.compile("ETA:([^\\s\\]]+)");
    private static final Pattern ARIA_CN = Pattern.compile("CN:(\\d+)");

    private static final int DIRECT_RANGE_THREADS = 6;
    private static final long MIN_PARALLEL_BYTES = 2L * 1024L * 1024L;

    private static volatile boolean engineInitialized = false;
    private static volatile boolean ariaInitialized = false;
    private static final Object INIT_LOCK = new Object();
    private static final ExecutorService WARMUP_POOL = Executors.newSingleThreadExecutor();

    private static final ConcurrentHashMap<String, AtomicBoolean> CANCEL_FLAGS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, AtomicBoolean> PAUSE_FLAGS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, List<HttpURLConnection>> ACTIVE_CONNS = new ConcurrentHashMap<>();
    private static final Map<String, FormatScanResult> FORMAT_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, FormatScanResult>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, FormatScanResult> eldest) {
                    return size() > 10;
                }
            }
    );

    public static boolean isEngineInitialized() {
        return engineInitialized;
    }

    public static boolean isAriaInitialized() {
        return ariaInitialized;
    }

    public static void warmUpAsync(Context ctx, WarmupListener listener) {
        if (engineInitialized) {
            if (listener != null) listener.onReady(ariaInitialized);
            return;
        }
        final Context appCtx = ctx.getApplicationContext();
        WARMUP_POOL.execute(() -> {
            try {
                ensureEngineReady(appCtx, null);
                if (listener != null) listener.onReady(ariaInitialized);
            } catch (Throwable t) {
                if (listener != null) {
                    listener.onFailed(t.getMessage() != null ? t.getMessage() : "Init failed");
                }
            }
        });
    }

    private static File getYtCacheDir(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "ytdlp_cache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static void ensureEngineReady(Context ctx, Callback cb) throws Exception {
        if (engineInitialized) return;
        synchronized (INIT_LOCK) {
            if (engineInitialized) return;
            if (cb != null) {
                cb.onStage("Preparing Turbo engine...", 0, "First-run setup");
            }
            Context appCtx = ctx.getApplicationContext();
            YoutubeDL.getInstance().init(appCtx);
            FFmpeg.getInstance().init(appCtx);
            try {
                Aria2c.getInstance().init(appCtx);
                ariaInitialized = true;
            } catch (Throwable ignored) {
                // Gracefully continue with native concurrent-fragment engine if aria2c init ever fails
                ariaInitialized = false;
            }
            engineInitialized = true;
        }
    }

    public static String updateEngine(Context ctx) throws Exception {
        ensureEngineReady(ctx, null);
        YoutubeDL.UpdateStatus status = YoutubeDL.getInstance()
                .updateYoutubeDL(ctx.getApplicationContext(), YoutubeDL.UpdateChannel._STABLE);
        String ver = YoutubeDL.getInstance().versionName(ctx.getApplicationContext());
        if (status == YoutubeDL.UpdateStatus.DONE) {
            return "Updated" + (ver != null ? " · " + ver : "");
        } else {
            return "Up to date" + (ver != null ? " · " + ver : "");
        }
    }

    private static class ProbeResult {
        String contentType;
        long contentLength = -1;
        boolean acceptsRanges = false;
        String finalUrl;
    }

    private static ProbeResult probeUrl(String urlStr, String customUa, String referer) {
        ProbeResult res = new ProbeResult();
        res.finalUrl = urlStr;
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("HEAD");
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(4500);
            conn.setReadTimeout(4500);
            conn.setRequestProperty("User-Agent", (customUa != null && !customUa.isEmpty()) ? customUa : USER_AGENT);
            if (referer != null && !referer.isEmpty()) {
                conn.setRequestProperty("Referer", referer);
            }
            int code = conn.getResponseCode();
            if (code >= 200 && code < 400) {
                res.finalUrl = conn.getURL().toString();
                String ct = conn.getContentType();
                if (ct != null) res.contentType = ct.toLowerCase(Locale.US);
                res.contentLength = conn.getContentLengthLong();
                String ar = conn.getHeaderField("Accept-Ranges");
                if (ar != null && ar.toLowerCase(Locale.US).contains("bytes")) {
                    res.acceptsRanges = true;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return res;
    }

    private static ProbeResult probeUrl(String urlStr) {
        return probeUrl(urlStr, null, null);
    }

    private static boolean looksLikeDirectMedia(String url, String contentType) {
        if (contentType != null) {
            if (contentType.startsWith("video/") || contentType.startsWith("audio/")) {
                if (contentType.contains("mpegurl") || contentType.contains("dash+xml")) {
                    return false;
                }
                return true;
            }
        }
        return UrlUtils.hasDirectMediaExtension(url);
    }

    /**
     * Ultra-fast preview fetching:
     * 1) Direct media HEAD probe (~150ms)
     * 2) Official oEmbed API for YouTube, TikTok, Vimeo (~150-400ms)
     * 3) Pre-warmed yt-dlp with disk cache & short timeout for all other platforms
     */
    public static PreviewInfo fetchPreview(Context ctx, String rawUrl) throws Exception {
        String url = UrlUtils.normalizeUrl(rawUrl);
        PreviewInfo info = new PreviewInfo();
        info.url = url;
        info.platform = UrlUtils.detectPlatform(url);

        // 1) Direct media fast path
        if (UrlUtils.hasDirectMediaExtension(url)) {
            ProbeResult probe = probeUrl(url);
            if (looksLikeDirectMedia(url, probe.contentType)) {
                info.isDirectMedia = true;
                String last = Uri.parse(url).getLastPathSegment();
                info.title = (last != null && !last.isEmpty()) ? last : "Direct Video";
                info.uploader = info.platform;
                if (probe.contentLength > 0) info.approxSizeBytes = probe.contentLength;
                return info;
            }
        }

        // 2) Instant oEmbed fast path (YouTube / TikTok / Vimeo)
        PreviewInfo fast = tryFastOembed(url, info.platform);
        if (fast != null) {
            return fast;
        }

        // 3) Full yt-dlp metadata fetch with persistent disk cache
        ensureEngineReady(ctx, null);
        YoutubeDLRequest req = new YoutubeDLRequest(url);
        req.addOption("--no-playlist");
        req.addOption("--no-warnings");
        req.addOption("--skip-download");
        req.addOption("--cache-dir", getYtCacheDir(ctx).getAbsolutePath());
        req.addOption("--socket-timeout", 12);
        req.addOption("--extractor-retries", 1);
        VideoInfo vi = YoutubeDL.getInstance().getInfo(req);
        info.title = firstNonEmpty(vi.getTitle(), vi.getFulltitle(), info.platform + " Video");
        info.uploader = firstNonEmpty(vi.getUploader(), vi.getExtractorKey(), info.platform);
        info.platform = firstNonEmpty(mapExtractorName(vi.getExtractorKey()), info.platform);
        info.thumbnailUrl = vi.getThumbnail();
        info.durationSeconds = vi.getDuration();
        long size = vi.getFileSize() > 0 ? vi.getFileSize() : vi.getFileSizeApproximate();
        info.approxSizeBytes = size;
        return info;
    }

    /**
     * Scans the video's REAL supported formats (no fake 4K/2K/1080p buttons).
     * Uses exact format IDs so vertical Reels/Shorts (e.g. 1080x1920) keep full resolution.
     */
    public static FormatScanResult scanRealFormats(Context ctx, String rawUrl) throws Exception {
        String url = UrlUtils.normalizeUrl(rawUrl);
        FormatScanResult cached = FORMAT_CACHE.get(url);
        if (cached != null) return cached;

        FormatScanResult result = new FormatScanResult();
        result.url = url;
        result.platform = UrlUtils.detectPlatform(url);

        // 1) Direct media file fast path (real single file only)
        if (UrlUtils.hasDirectMediaExtension(url)) {
            ProbeResult probe = probeUrl(url);
            if (looksLikeDirectMedia(url, probe.contentType)) {
                String last = Uri.parse(url).getLastPathSegment();
                result.title = (last != null && !last.isEmpty()) ? last : "Direct Media";
                result.uploader = result.platform;
                boolean isAud = (probe.contentType != null && probe.contentType.startsWith("audio/"))
                        || UrlUtils.isAudioFile(result.title);
                String extLabel = isAud ? "Audio" : extensionLabelFrom(probe.contentType, result.title);
                FormatOption directOpt = new FormatOption(
                        isAud ? "direct_audio" : "direct_video",
                        extLabel,
                        isAud ? "Original " + extLabel : "Original " + extLabel,
                        isAud ? DEFAULT_AUDIO_SPEC : DEFAULT_VIDEO_SPEC,
                        isAud,
                        isAud ? 0 : 1,
                        0,
                        Math.max(0L, probe.contentLength)
                );
                if (isAud) {
                    directOpt.directAudioUrl = probe.finalUrl;
                    directOpt.directAudioSize = Math.max(0L, probe.contentLength);
                } else {
                    directOpt.directVideoUrl = probe.finalUrl;
                    directOpt.directVideoSize = Math.max(0L, probe.contentLength);
                }
                result.formats.add(directOpt);
                result.scannedReal = true;
                result.scannedAtMs = System.currentTimeMillis();
                FORMAT_CACHE.put(url, result);
                return result;
            }
        }

        // 2) INSTANT pure-Java YouTube InnerTube scan (~0.8s, ZERO Python/QuickJS cold boot!)
        String ytId = UrlUtils.extractYouTubeVideoId(url);
        if (ytId != null) {
            FormatScanResult ytFast = scanYouTubeInnerTube(ytId, url);
            if (ytFast != null && !ytFast.formats.isEmpty()) {
                FORMAT_CACHE.put(url, ytFast);
                return ytFast;
            }
        }

        // 3) Full yt-dlp scan for all other platforms (tight timeouts so blocked sites don't hang)
        ensureEngineReady(ctx, null);
        YoutubeDLRequest req = new YoutubeDLRequest(url);
        req.addOption("--no-config");
        req.addOption("--no-playlist");
        req.addOption("--no-warnings");
        req.addOption("--skip-download");
        req.addOption("--force-ipv4");
        req.addOption("--cache-dir", getYtCacheDir(ctx).getAbsolutePath());
        req.addOption("--socket-timeout", 8);
        req.addOption("--extractor-retries", 0);
        req.addOption("--retries", 0);
        applyYouTubeSpeedArgs(url, req);

        VideoInfo vi = YoutubeDL.getInstance().getInfo(req);
        result.title = firstNonEmpty(vi.getTitle(), vi.getFulltitle(), result.platform + " Video");
        result.uploader = firstNonEmpty(vi.getUploader(), vi.getExtractorKey(), result.platform);
        result.platform = firstNonEmpty(mapExtractorName(vi.getExtractorKey()), result.platform);
        result.thumbnailUrl = vi.getThumbnail();
        result.durationSeconds = vi.getDuration();

        List<VideoFormat> allFormats = vi.getFormats();
        if (allFormats != null && !allFormats.isEmpty()) {
            // Find best audio-only stream (prefer m4a/aac for broad Android compatibility)
            VideoFormat bestAudio = null;
            boolean hasAnyAudio = false;
            for (VideoFormat f : allFormats) {
                if (f == null || f.getFormatId() == null || f.getFormatId().isEmpty()) continue;
                String ac = f.getAcodec();
                String vc = f.getVcodec();
                boolean hasA = ac != null && !ac.isEmpty() && !ac.equalsIgnoreCase("none");
                boolean hasV = vc != null && !vc.isEmpty() && !vc.equalsIgnoreCase("none");
                if (hasA) hasAnyAudio = true;
                if (hasA && !hasV) {
                    if (isBetterAudio(f, bestAudio)) {
                        bestAudio = f;
                    }
                }
            }
            long audioSize = bestAudio != null ? realFormatSize(bestAudio) : 0L;
            String audioId = bestAudio != null ? bestAudio.getFormatId() : null;

            // Group real video streams by their actual short-side quality bucket (4K/2K/1080p/720p/...)
            Map<Integer, VideoFormat> bestByBucket = new LinkedHashMap<>();
            VideoFormat bestUnknownDim = null;
            boolean hasAnyVideo = false;

            for (VideoFormat f : allFormats) {
                if (f == null || f.getFormatId() == null || f.getFormatId().isEmpty()) continue;
                String vc = f.getVcodec();
                String ext = f.getExt() != null ? f.getExt().toLowerCase(Locale.US) : "";
                // Skip storyboard images / mhtml thumbnails
                if (ext.equals("mhtml") || "images".equalsIgnoreCase(f.getFormatNote())) continue;
                boolean hasV = vc != null && !vc.isEmpty() && !vc.equalsIgnoreCase("none");
                // Some extractors leave vcodec null even on mp4/webm progressive streams
                if (!hasV && (vc == null || vc.isEmpty()) && (ext.equals("mp4") || ext.equals("webm") || ext.equals("mov") || ext.equals("mkv"))) {
                    if (f.getHeight() > 0 || f.getWidth() > 0) hasV = true;
                }
                if (!hasV) continue;
                hasAnyVideo = true;

                int w = f.getWidth();
                int h = f.getHeight();
                int bucket = classifyQualityBucket(w, h);
                if (bucket > 0) {
                    VideoFormat cur = bestByBucket.get(bucket);
                    if (isBetterVideo(f, cur)) {
                        bestByBucket.put(bucket, f);
                    }
                } else {
                    if (isBetterVideo(f, bestUnknownDim)) {
                        bestUnknownDim = f;
                    }
                }
            }

            List<Integer> sortedBuckets = new ArrayList<>(bestByBucket.keySet());
            Collections.sort(sortedBuckets, Collections.reverseOrder());

            for (int bucket : sortedBuckets) {
                VideoFormat vf = bestByBucket.get(bucket);
                String ac = vf.getAcodec();
                boolean hasInlineAudio = ac != null && !ac.isEmpty() && !ac.equalsIgnoreCase("none");
                String spec;
                long estSize = realFormatSize(vf);
                if (hasInlineAudio) {
                    spec = vf.getFormatId();
                } else if (audioId != null) {
                    spec = vf.getFormatId() + "+" + audioId + "/" + vf.getFormatId() + "+bestaudio/best";
                    if (estSize > 0 && audioSize > 0) estSize += audioSize;
                } else {
                    spec = vf.getFormatId() + "+bestaudio/" + vf.getFormatId() + "/best";
                }

                String chip = bucketLabel(bucket);
                int fps = vf.getFps();
                String full = chip + (fps >= 50 ? " " + fps + "fps" : "") + " MP4";
                FormatOption opt = new FormatOption(
                        "h" + bucket,
                        chip,
                        full,
                        spec,
                        false,
                        bucket,
                        fps,
                        estSize
                );
                // Attach direct CDN URLs so tapping Download starts INSTANTLY (skips 2nd yt-dlp run!)
                String vUrl = vf.getUrl();
                if (isDirectDownloadableStreamUrl(vUrl)) {
                    opt.directVideoUrl = vUrl;
                    opt.directVideoExt = safeExt(vf.getExt(), "mp4");
                    opt.directVideoSize = realFormatSize(vf);
                    opt.httpHeaders = vf.getHttpHeaders();
                    if (!hasInlineAudio && bestAudio != null && isDirectDownloadableStreamUrl(bestAudio.getUrl())) {
                        opt.directAudioUrl = bestAudio.getUrl();
                        opt.directAudioExt = safeExt(bestAudio.getExt(), "m4a");
                        opt.directAudioSize = audioSize;
                        if (opt.httpHeaders == null) opt.httpHeaders = bestAudio.getHttpHeaders();
                    } else if (!hasInlineAudio) {
                        // Needs audio track that wasn't direct-downloadable; let yt-dlp merge cleanly
                        opt.directVideoUrl = null;
                    }
                }
                result.formats.add(opt);
            }

            if (result.formats.isEmpty() && hasAnyVideo && bestUnknownDim != null) {
                long sz = realFormatSize(bestUnknownDim);
                FormatOption opt = new FormatOption(
                        "orig",
                        "Original",
                        "Original MP4",
                        bestUnknownDim.getFormatId(),
                        false,
                        1,
                        bestUnknownDim.getFps(),
                        sz
                );
                String ac = bestUnknownDim.getAcodec();
                boolean hasInlineAudio = ac != null && !ac.isEmpty() && !ac.equalsIgnoreCase("none");
                if (hasInlineAudio && isDirectDownloadableStreamUrl(bestUnknownDim.getUrl())) {
                    opt.directVideoUrl = bestUnknownDim.getUrl();
                    opt.directVideoExt = safeExt(bestUnknownDim.getExt(), "mp4");
                    opt.directVideoSize = sz;
                    opt.httpHeaders = bestUnknownDim.getHttpHeaders();
                }
                result.formats.add(opt);
            }

            if (hasAnyAudio) {
                FormatOption aOpt = new FormatOption(
                        "mp3",
                        "MP3",
                        "MP3 Audio",
                        audioId != null ? audioId + "/bestaudio/best" : DEFAULT_AUDIO_SPEC,
                        true,
                        0,
                        0,
                        audioSize
                );
                if (bestAudio != null && isDirectDownloadableStreamUrl(bestAudio.getUrl())) {
                    aOpt.directAudioUrl = bestAudio.getUrl();
                    aOpt.directAudioExt = safeExt(bestAudio.getExt(), "m4a");
                    aOpt.directAudioSize = audioSize;
                    aOpt.httpHeaders = bestAudio.getHttpHeaders();
                }
                result.formats.add(aOpt);
            }
        }

        // Single-stream extractors sometimes omit `formats` and fill top-level width/height/ext
        if (result.formats.isEmpty()) {
            int bucket = classifyQualityBucket(vi.getWidth(), vi.getHeight());
            long sz = vi.getFileSize() > 0 ? vi.getFileSize() : vi.getFileSizeApproximate();
            String label = bucket > 0 ? bucketLabel(bucket) : "Original";
            FormatOption single = new FormatOption(
                    "single",
                    label,
                    label + " MP4",
                    DEFAULT_VIDEO_SPEC,
                    false,
                    Math.max(1, bucket),
                    0,
                    Math.max(0L, sz)
            );
            if (isDirectDownloadableStreamUrl(vi.getUrl())) {
                single.directVideoUrl = vi.getUrl();
                single.directVideoExt = safeExt(vi.getExt(), "mp4");
                single.directVideoSize = Math.max(0L, sz);
                single.httpHeaders = vi.getHttpHeaders();
            }
            result.formats.add(single);
            result.formats.add(new FormatOption("mp3", "MP3", "MP3 Audio", DEFAULT_AUDIO_SPEC, true, 0, 0, 0L));
        }

        if (result.thumbnailUrl != null && !result.thumbnailUrl.trim().isEmpty()) {
            FormatOption thumbOpt = new FormatOption(
                    "thumb", "Thumbnail", "HD Thumbnail · JPG", THUMBNAIL_SPEC, false, true, -1, 0, 0L
            );
            thumbOpt.directImageUrl = result.thumbnailUrl.trim();
            result.formats.add(thumbOpt);
        }

        result.scannedReal = true;
        result.scannedAtMs = System.currentTimeMillis();
        FORMAT_CACHE.put(url, result);
        return result;
    }

    private static boolean isDirectDownloadableStreamUrl(String u) {
        if (u == null || u.isEmpty()) return false;
        String low = u.toLowerCase(Locale.US);
        if (!low.startsWith("http://") && !low.startsWith("https://")) return false;
        return !low.contains(".m3u8") && !low.contains(".mpd") && !low.contains("/manifest/");
    }

    private static String safeExt(String ext, String fallback) {
        if (ext == null || ext.trim().isEmpty()) return fallback;
        String clean = ext.trim().toLowerCase(Locale.US).replace(".", "");
        return clean.isEmpty() ? fallback : clean;
    }

    public static FormatOption getCachedFormat(String rawUrl, String formatId) {
        if (rawUrl == null || formatId == null) return null;
        FormatScanResult scan = FORMAT_CACHE.get(UrlUtils.normalizeUrl(rawUrl));
        if (scan == null) return null;
        // CDN signed URLs expire; trust cached URLs for up to 15 minutes
        if (System.currentTimeMillis() - scan.scannedAtMs > 15L * 60L * 1000L) return null;
        for (FormatOption opt : scan.formats) {
            if (formatId.equals(opt.id)) return opt;
        }
        return null;
    }

    private static int classifyQualityBucket(int w, int h) {
        int shortSide = (w > 0 && h > 0) ? Math.min(w, h) : Math.max(w, h);
        int longSide = Math.max(w, h);
        if (shortSide >= 2000 || longSide >= 3600) return 2160;
        if (shortSide >= 1300 || longSide >= 2400) return 1440;
        if (shortSide >= 950) return 1080;
        if (shortSide >= 640) return 720;
        if (shortSide >= 420) return 480;
        if (shortSide >= 300) return 360;
        if (shortSide >= 200) return 240;
        if (shortSide > 0) return 144;
        return 0;
    }

    private static String bucketLabel(int bucket) {
        if (bucket >= 2160) return "4K";
        if (bucket >= 1440) return "2K";
        return bucket + "p";
    }

    private static boolean isBetterVideo(VideoFormat candidate, VideoFormat current) {
        if (current == null) return true;
        boolean cMp4 = "mp4".equalsIgnoreCase(candidate.getExt());
        boolean curMp4 = "mp4".equalsIgnoreCase(current.getExt());
        boolean cAv1 = candidate.getVcodec() != null && candidate.getVcodec().toLowerCase(Locale.US).startsWith("av01");
        boolean curAv1 = current.getVcodec() != null && current.getVcodec().toLowerCase(Locale.US).startsWith("av01");
        // Prefer standard H.264/VP9 mp4 over AV1 only if same bucket & fps; otherwise prefer higher fps / bitrate / inline audio
        int cFps = candidate.getFps();
        int curFps = current.getFps();
        if (cFps >= 50 && curFps < 50) return true;
        if (curFps >= 50 && cFps < 50) return false;
        if (cMp4 != curMp4) return cMp4;
        if (cAv1 != curAv1) return !cAv1; // H.264 plays smoothly on every phone & Gallery app
        int cTbr = candidate.getTbr();
        int curTbr = current.getTbr();
        if (cTbr != curTbr) return cTbr > curTbr;
        return realFormatSize(candidate) > realFormatSize(current);
    }

    private static boolean isBetterAudio(VideoFormat candidate, VideoFormat current) {
        if (current == null) return true;
        boolean cM4a = "m4a".equalsIgnoreCase(candidate.getExt());
        boolean curM4a = "m4a".equalsIgnoreCase(current.getExt());
        if (cM4a != curM4a) return cM4a;
        return candidate.getAbr() > current.getAbr();
    }

    private static long realFormatSize(VideoFormat f) {
        if (f == null) return 0L;
        if (f.getFileSize() > 0) return f.getFileSize();
        if (f.getFileSizeApproximate() > 0) return f.getFileSizeApproximate();
        return 0L;
    }

    private static String extensionLabelFrom(String contentType, String name) {
        String low = (name != null ? name : "").toLowerCase(Locale.US);
        if (low.endsWith(".webm") || (contentType != null && contentType.contains("webm"))) return "WebM";
        if (low.endsWith(".mov") || (contentType != null && contentType.contains("quicktime"))) return "MOV";
        if (low.endsWith(".mkv") || (contentType != null && contentType.contains("matroska"))) return "MKV";
        if (low.endsWith(".mp3") || (contentType != null && contentType.contains("mpeg"))) return "MP3";
        if (low.endsWith(".m4a") || (contentType != null && contentType.contains("audio/mp4"))) return "M4A";
        return "MP4";
    }

    /**
     * Ultra-fast preview ONLY (never invokes yt-dlp), so it can run safely in parallel with scanRealFormats
     * without making duplicate requests to Instagram/X/etc.
     */
    public static PreviewInfo fetchQuickPreview(String rawUrl) {
        String url = UrlUtils.normalizeUrl(rawUrl);
        String platform = UrlUtils.detectPlatform(url);
        return tryFastOembed(url, platform);
    }

    private static PreviewInfo tryFastOembed(String url, String platform) {
        String endpoint = null;
        try {
            String enc = URLEncoder.encode(url, "UTF-8");
            String lower = url.toLowerCase(Locale.US);
            if (lower.contains("youtube.com/") || lower.contains("youtu.be/")) {
                endpoint = "https://www.youtube.com/oembed?format=json&url=" + enc;
            } else if (lower.contains("tiktok.com/")) {
                endpoint = "https://www.tiktok.com/oembed?url=" + enc;
            } else if (lower.contains("vimeo.com/")) {
                endpoint = "https://vimeo.com/api/oembed.json?url=" + enc;
            } else if (lower.contains("soundcloud.com/")) {
                endpoint = "https://soundcloud.com/oembed?format=json&url=" + enc;
            }
        } catch (Exception ignored) {
            return null;
        }
        if (endpoint == null) return null;

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setConnectTimeout(3500);
            conn.setReadTimeout(3500);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            if (conn.getResponseCode() != 200) return null;

            String json;
            try (InputStream in = conn.getInputStream();
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
                json = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
            JSONObject obj = new JSONObject(json);
            String title = obj.optString("title", "").trim();
            if (title.isEmpty()) return null;

            PreviewInfo info = new PreviewInfo();
            info.url = url;
            info.platform = platform;
            info.title = title;
            info.uploader = obj.optString("author_name", platform).trim();
            info.thumbnailUrl = obj.optString("thumbnail_url", null);
            return info;
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static void cancel(String processId) {
        if (processId == null) return;
        AtomicBoolean flag = CANCEL_FLAGS.get(processId);
        if (flag != null) flag.set(true);
        abortActiveIo(processId);
    }

    public static void pause(String processId) {
        if (processId == null) return;
        AtomicBoolean flag = PAUSE_FLAGS.get(processId);
        if (flag != null) flag.set(true);
        abortActiveIo(processId);
    }

    public static void cleanupJobFiles(Context ctx, String processId) {
        if (processId == null || processId.isEmpty() || ctx == null) return;
        deleteRecursive(new File(ctx.getCacheDir(), "dl_" + processId));
    }

    private static boolean isPaused(String processId) {
        AtomicBoolean f = processId != null ? PAUSE_FLAGS.get(processId) : null;
        return f != null && f.get();
    }

    private static void abortActiveIo(String processId) {
        List<HttpURLConnection> conns = ACTIVE_CONNS.remove(processId);
        if (conns != null) {
            synchronized (conns) {
                for (HttpURLConnection c : conns) {
                    try {
                        c.disconnect();
                    } catch (Exception ignored) {
                    }
                }
                conns.clear();
            }
        }
        try {
            YoutubeDL.getInstance().destroyProcessById(processId);
        } catch (Exception ignored) {
        }
    }

    private static void trackConn(String processId, HttpURLConnection conn) {
        List<HttpURLConnection> list = ACTIVE_CONNS.computeIfAbsent(processId, k -> new ArrayList<>());
        synchronized (list) {
            list.add(conn);
        }
    }

    private static void untrackConn(String processId, HttpURLConnection conn) {
        List<HttpURLConnection> list = ACTIVE_CONNS.get(processId);
        if (list != null) {
            synchronized (list) {
                list.remove(conn);
            }
        }
    }

    public static DownloadItem download(Context ctx, String rawUrl, QualityPreset preset, String knownTitle, String processId, Callback cb) throws Exception {
        return download(ctx, rawUrl, preset.formatSpec, preset.label, preset.isAudio, knownTitle, processId, cb);
    }

    public static DownloadItem download(Context ctx, String rawUrl, String formatSpec, String formatLabel, boolean isAudioReq, String knownTitle, String processId, Callback cb) throws Exception {
        return download(ctx, rawUrl, null, formatSpec, formatLabel, isAudioReq, knownTitle, processId, cb);
    }

    public static DownloadItem download(Context ctx, String rawUrl, String formatId, String formatSpec, String formatLabel, boolean isAudioReq, String knownTitle, String processId, Callback cb) throws Exception {
        return download(ctx, rawUrl, formatId, formatSpec, formatLabel, isAudioReq, false, null, knownTitle, processId, cb);
    }

    public static DownloadItem download(Context ctx, String rawUrl, String formatId, String formatSpec, String formatLabel,
                                        boolean isAudioReq, boolean isImageReq, String knownThumbUrl, String knownTitle, String processId, Callback cb) throws Exception {
        return download(ctx, rawUrl, formatId, formatSpec, formatLabel, isAudioReq, isImageReq, knownThumbUrl, knownTitle, AppSettings.getMp3Bitrate(ctx), processId, cb);
    }

    public static DownloadItem download(Context ctx, String rawUrl, String formatId, String formatSpec, String formatLabel,
                                        boolean isAudioReq, boolean isImageReq, String knownThumbUrl, String knownTitle, int mp3BitrateKbps, String processId, Callback cb) throws Exception {
        return download(ctx, rawUrl, formatId, formatSpec, formatLabel, isAudioReq, isImageReq, knownThumbUrl, knownTitle, mp3BitrateKbps, null, processId, cb);
    }

    public static DownloadItem download(Context ctx, String rawUrl, String formatId, String formatSpec, String formatLabel,
                                        boolean isAudioReq, boolean isImageReq, String knownThumbUrl, String knownTitle, int mp3BitrateKbps, String clipRange, String processId, Callback cb) throws Exception {
        String url = UrlUtils.normalizeUrl(rawUrl);
        String effectiveClip = (clipRange != null && !clipRange.trim().isEmpty() && !isImageReq) ? clipRange.trim() : null;
        int bitrateKbps = (mp3BitrateKbps == 128 || mp3BitrateKbps == 320) ? mp3BitrateKbps : 192;
        String effectiveSpec = (formatSpec != null && !formatSpec.trim().isEmpty())
                ? formatSpec.trim()
                : (isAudioReq ? DEFAULT_AUDIO_SPEC : DEFAULT_VIDEO_SPEC);
        String effectiveLabel = (formatLabel != null && !formatLabel.trim().isEmpty())
                ? formatLabel.trim()
                : (isImageReq ? "HD Thumbnail" : isAudioReq ? ("MP3 " + bitrateKbps + "k") : "Best MP4");

        AtomicBoolean cancelled = new AtomicBoolean(false);
        AtomicBoolean paused = new AtomicBoolean(false);
        CANCEL_FLAGS.put(processId, cancelled);
        PAUSE_FLAGS.put(processId, paused);

        File jobDir = new File(ctx.getCacheDir(), "dl_" + processId);
        if (!jobDir.exists()) jobDir.mkdirs();

        boolean keepJobDir = false;
        try {
            String platform = UrlUtils.detectPlatform(url);

            // FAST LANE 0: Direct HD Thumbnail Image Download
            if (isImageReq || THUMBNAIL_SPEC.equalsIgnoreCase(effectiveSpec)) {
                FormatOption cachedThumb = getCachedFormat(url, "thumb");
                String fallbackThumb = (knownThumbUrl != null && !knownThumbUrl.trim().isEmpty())
                        ? knownThumbUrl.trim()
                        : (cachedThumb != null ? cachedThumb.directImageUrl : null);
                return downloadThumbnail(ctx, url, fallbackThumb, knownTitle, platform, jobDir, processId, cancelled, cb);
            }

            // FAST LANE 1: Use ALREADY-RESOLVED direct stream URLs from scanRealFormats (0ms re-extraction!)
            // Bypass when trimming a clip so yt-dlp + FFmpeg perform frame-accurate section cuts.
            if (effectiveClip == null) {
                FormatOption cachedOpt = getCachedFormat(url, formatId);
                if (cachedOpt != null) {
                    try {
                        DownloadItem fast = tryDownloadFromCachedFormat(ctx, cachedOpt, url, knownTitle, knownThumbUrl, platform, bitrateKbps, jobDir, processId, cancelled, cb);
                        if (fast != null) return fast;
                    } catch (PausedException pe) {
                        keepJobDir = true;
                        throw pe;
                    } catch (CancelledException ce) {
                        throw ce;
                    } catch (Exception ignored) {
                        if (paused.get()) { keepJobDir = true; throw new PausedException(); }
                        if (cancelled.get()) throw new CancelledException();
                        clearDir(jobDir); // expired CDN URL or mux fallback -> continue cleanly to yt-dlp
                    }
                }

                // FAST LANE 2: Direct media file URL
                if (!isAudioReq && UrlUtils.hasDirectMediaExtension(url)) {
                    ProbeResult probe = probeUrl(url);
                    if (looksLikeDirectMedia(url, probe.contentType)) {
                        return downloadDirectFast(ctx, probe, url, knownTitle, platform, jobDir, processId, cancelled, cb, null, null);
                    }
                }
            }

            // FULL ENGINE: yt-dlp native turbo (skips slow aria2c 16x handshake stall) + no-login WebView fallback
            cb.onStage(effectiveClip != null ? "Preparing clip cut..." : "Resolving stream...", 0, platform);
            try {
                return downloadWithYtDlpTurbo(ctx, url, effectiveSpec, effectiveLabel, isAudioReq, bitrateKbps, effectiveClip, knownTitle, knownThumbUrl, platform, jobDir, processId, cancelled, cb);
            } catch (PausedException pe) {
                keepJobDir = true;
                throw pe;
            } catch (CancelledException ce) {
                throw ce;
            } catch (Exception ytErr) {
                if (paused.get()) { keepJobDir = true; throw new PausedException(); }
                if (cancelled.get()) throw new CancelledException();
                if (!isAudioReq && shouldTryBrowserSniffer(url, ytErr)) {
                    cb.onStage("Trying smart browser resolver...", 0, platform + " · No login");
                    WebMediaSniffer.SniffResult sniff = trySmartBrowserResolve(ctx, url);
                    if (paused.get()) { keepJobDir = true; throw new PausedException(); }
                    if (cancelled.get()) throw new CancelledException();
                    if (sniff != null && sniff.videoUrl != null && !sniff.videoUrl.isEmpty()) {
                        clearDir(jobDir);
                        String bestTitle = firstNonEmpty(knownTitle, sniff.title, platform + " Video");
                        ProbeResult mediaProbe = probeUrl(sniff.videoUrl, sniff.userAgent, url);
                        if (mediaProbe.finalUrl == null || mediaProbe.finalUrl.isEmpty()) {
                            mediaProbe.finalUrl = sniff.videoUrl;
                        }
                        return downloadDirectFast(ctx, mediaProbe, url, bestTitle, platform, jobDir, processId, cancelled, cb, sniff.userAgent, url);
                    }
                }
                throw ytErr;
            }
        } catch (PausedException pe) {
            keepJobDir = true;
            throw pe;
        } finally {
            CANCEL_FLAGS.remove(processId);
            PAUSE_FLAGS.remove(processId);
            ACTIVE_CONNS.remove(processId);
            if (!keepJobDir) {
                deleteRecursive(jobDir);
            }
        }
    }

    /**
     * Instant download using the direct CDN URLs already extracted during format scan.
     * Bypasses booting Python/yt-dlp/QuickJS a second time — drops "Preparing stream" from ~8s to ~0.2s!
     */
    private static DownloadItem tryDownloadFromCachedFormat(
            Context ctx, FormatOption opt, String origUrl, String knownTitle, String knownThumbUrl,
            String platform, int mp3BitrateKbps, File jobDir, String processId, AtomicBoolean cancelled, Callback cb
    ) throws Exception {
        String customUa = opt.httpHeaders != null ? opt.httpHeaders.get("User-Agent") : null;
        String referer = opt.httpHeaders != null ? opt.httpHeaders.get("Referer") : null;
        String displayTitle = firstNonEmpty(knownTitle, platform + " video");
        String safeBase = UrlUtils.sanitizeFileName(displayTitle, "video_" + System.currentTimeMillis());

        // Case 1: MP3 audio directly from cached audio stream URL
        if (opt.isAudio) {
            if (opt.directAudioUrl == null || opt.directAudioUrl.isEmpty()) return null;
            cb.onTitleResolved(displayTitle);
            File rawAudio = new File(jobDir, "audio_raw." + safeExt(opt.directAudioExt, "m4a"));
            long expected = Math.max(0L, opt.directAudioSize);
            if (isGoogleVideoUrl(opt.directAudioUrl)) {
                final AtomicLong aDone = new AtomicLong(0L);
                final AtomicLong zeroOther = new AtomicLong(0L);
                final AtomicLong lastUi = new AtomicLong(0L);
                final long startMs = System.currentTimeMillis();
                downloadGoogleVideoFast(opt.directAudioUrl, rawAudio, expected, processId, cancelled, opt.httpHeaders, customUa, referer, aDone, zeroOther, Math.max(1L, expected), startMs, lastUi, cb, "MP3", 92);
            } else if (expected >= 1536L * 1024L) {
                final AtomicLong aDone = new AtomicLong(0L);
                final AtomicLong zeroOther = new AtomicLong(0L);
                final AtomicLong lastUi = new AtomicLong(0L);
                final long startMs = System.currentTimeMillis();
                downloadTrackParallel(opt.directAudioUrl, rawAudio, expected, 3, processId, cancelled, opt.httpHeaders, customUa, referer, aDone, zeroOther, expected, startMs, lastUi, cb, "MP3", 92);
            } else {
                downloadUrlStream(opt.directAudioUrl, rawAudio, expected, processId, cancelled, cb, opt.httpHeaders, customUa, referer, "Downloading audio...", 0, 92);
            }
            if (isPaused(processId)) throw new PausedException();
            if (cancelled.get()) throw new CancelledException();

            cb.onStage("Converting to MP3 " + mp3BitrateKbps + "k...", 94, "FFmpeg fast encode");
            File outMp3 = new File(jobDir, safeBase + ".mp3");
            ensureEngineReady(ctx, null);
            runFfmpeg(ctx, new String[]{
                    "-y", "-i", rawAudio.getAbsolutePath(),
                    "-vn", "-c:a", "libmp3lame", "-b:a", mp3BitrateKbps + "k",
                    outMp3.getAbsolutePath()
            });
            if (!outMp3.exists() || outMp3.length() == 0) {
                throw new IOException("FFmpeg MP3 conversion failed");
            }
            cb.onStage("Embedding cover art & ID3 tags...", 97, "ID3v2.3");
            MediaConverter.tagMp3WithArt(ctx, outMp3, jobDir, displayTitle, platform, knownThumbUrl, null);
            cb.onStage("Saving to " + AppSettings.getSaveFolderDisplay(ctx) + "...", 99, UrlUtils.formatBytes(outMp3.length()));
            MediaSaver.SavedFile saved = MediaSaver.saveToDownloads(ctx, outMp3, outMp3.getName(), "audio/mpeg");
            return buildDownloadItem(processId, origUrl, saved, "MP3 " + mp3BitrateKbps + "k", platform, true);
        }

        // Case 2: Combined progressive video+audio OR video + separate audio URL
        if (opt.directVideoUrl == null || opt.directVideoUrl.isEmpty()) return null;
        cb.onTitleResolved(displayTitle);

        boolean needsMux = opt.directAudioUrl != null && !opt.directAudioUrl.isEmpty();
        if (!needsMux) {
            File outFile = new File(jobDir, safeBase + "." + safeExt(opt.directVideoExt, "mp4"));
            long expected = Math.max(0L, opt.directVideoSize);
            cb.onStage("Starting download...", 0, opt.chipLabel);
            if (isGoogleVideoUrl(opt.directVideoUrl)) {
                final AtomicLong vDone = new AtomicLong(0L);
                final AtomicLong zeroOther = new AtomicLong(0L);
                final AtomicLong lastUi = new AtomicLong(0L);
                final long startMs = System.currentTimeMillis();
                downloadGoogleVideoFast(opt.directVideoUrl, outFile, expected, processId, cancelled, opt.httpHeaders, customUa, referer, vDone, zeroOther, Math.max(1L, expected), startMs, lastUi, cb, opt.chipLabel, 98);
            } else if (expected >= 2L * 1024L * 1024L) {
                final AtomicLong vDone = new AtomicLong(0L);
                final AtomicLong zeroOther = new AtomicLong(0L);
                final AtomicLong lastUi = new AtomicLong(0L);
                final long startMs = System.currentTimeMillis();
                downloadTrackParallel(opt.directVideoUrl, outFile, expected, 6, processId, cancelled, opt.httpHeaders, customUa, referer, vDone, zeroOther, expected, startMs, lastUi, cb, opt.chipLabel, 98);
            } else {
                downloadUrlStream(opt.directVideoUrl, outFile, expected, processId, cancelled, cb, opt.httpHeaders, customUa, referer, "Downloading...", 0, 98);
            }
            if (isPaused(processId)) throw new PausedException();
            if (cancelled.get()) throw new CancelledException();
            cb.onStage("Saving to Downloads...", 99, UrlUtils.formatBytes(outFile.length()));
            String mime = UrlUtils.guessMimeType(outFile.getName(), false);
            MediaSaver.SavedFile saved = MediaSaver.saveToDownloads(ctx, outFile, outFile.getName(), mime);
            return buildDownloadItem(processId, origUrl, saved, opt.fullLabel, platform, false);
        }

        // Separate video + audio:
        // - For YouTube (googlevideo.com): use &range= query param (empirically ~1.7x faster and avoids 8-conn IP throttling!)
        // - For other CDNs: use 6+2 parallel HTTP byte-range threads!
        final File vidFile = new File(jobDir, "vid_track." + safeExt(opt.directVideoExt, "mp4"));
        final File audFile = new File(jobDir, "aud_track." + safeExt(opt.directAudioExt, "m4a"));
        final long estTotal = Math.max(1L, opt.directVideoSize + opt.directAudioSize);
        final AtomicLong vidDone = new AtomicLong(0L);
        final AtomicLong audDone = new AtomicLong(0L);
        final AtomicLong lastUi = new AtomicLong(0L);
        final long startMs = System.currentTimeMillis();
        final AtomicReference<Exception> firstErr = new AtomicReference<>(null);
        final boolean isYtCdn = isGoogleVideoUrl(opt.directVideoUrl);

        final int vidThreads = (!isYtCdn && opt.directVideoSize >= 2L * 1024L * 1024L) ? 6 : 1;
        final int audThreads = (!isYtCdn && opt.directAudioSize >= 1536L * 1024L) ? 2 : 1;
        cb.onStage(isYtCdn ? "Downloading " + opt.chipLabel + " (fast)..." : "Downloading " + opt.chipLabel + " (" + (vidThreads + audThreads) + "×)...", 0, opt.estSizeBytes > 0 ? UrlUtils.formatBytes(opt.estSizeBytes) : platform);

        ExecutorService pairPool = Executors.newFixedThreadPool(2);
        try {
            Future<?> vf = pairPool.submit(() -> {
                try {
                    if (isYtCdn) {
                        downloadGoogleVideoFast(opt.directVideoUrl, vidFile, opt.directVideoSize, processId, cancelled, opt.httpHeaders, customUa, referer, vidDone, audDone, estTotal, startMs, lastUi, cb, opt.chipLabel, 94);
                    } else if (vidThreads > 1) {
                        downloadTrackParallel(opt.directVideoUrl, vidFile, opt.directVideoSize, vidThreads, processId, cancelled, opt.httpHeaders, customUa, referer, vidDone, audDone, estTotal, startMs, lastUi, cb, opt.chipLabel, 94);
                    } else {
                        downloadUrlWithCounter(opt.directVideoUrl, vidFile, opt.directVideoSize, processId, cancelled, opt.httpHeaders, customUa, referer, vidDone, audDone, estTotal, startMs, lastUi, cb, opt.chipLabel, 94);
                    }
                } catch (Exception e) {
                    firstErr.compareAndSet(null, e);
                }
            });
            Future<?> af = pairPool.submit(() -> {
                try {
                    if (isGoogleVideoUrl(opt.directAudioUrl)) {
                        downloadGoogleVideoFast(opt.directAudioUrl, audFile, opt.directAudioSize, processId, cancelled, opt.httpHeaders, customUa, referer, audDone, vidDone, estTotal, startMs, lastUi, cb, opt.chipLabel, 94);
                    } else if (audThreads > 1) {
                        downloadTrackParallel(opt.directAudioUrl, audFile, opt.directAudioSize, audThreads, processId, cancelled, opt.httpHeaders, customUa, referer, audDone, vidDone, estTotal, startMs, lastUi, cb, opt.chipLabel, 94);
                    } else {
                        downloadUrlWithCounter(opt.directAudioUrl, audFile, opt.directAudioSize, processId, cancelled, opt.httpHeaders, customUa, referer, audDone, vidDone, estTotal, startMs, lastUi, cb, opt.chipLabel, 94);
                    }
                } catch (Exception e) {
                    firstErr.compareAndSet(null, e);
                }
            });
            vf.get();
            af.get();
        } finally {
            pairPool.shutdownNow();
        }

        if (isPaused(processId)) throw new PausedException();
        if (cancelled.get()) throw new CancelledException();
        if (firstErr.get() != null) throw firstErr.get();
        if (!vidFile.exists() || vidFile.length() == 0 || !audFile.exists() || audFile.length() == 0) {
            throw new IOException("Incomplete stream track");
        }

        cb.onStage("Merging video & audio...", 96, "FFmpeg instant mux");
        File outMp4 = new File(jobDir, safeBase + ".mp4");
        ensureEngineReady(ctx, null);
        runFfmpeg(ctx, new String[]{
                "-y", "-i", vidFile.getAbsolutePath(), "-i", audFile.getAbsolutePath(),
                "-c", "copy", "-movflags", "+faststart",
                outMp4.getAbsolutePath()
        });
        if (!outMp4.exists() || outMp4.length() == 0) {
            // If codec isn't mp4-copy compatible (e.g. opus), remux cleanly to mkv or fall back to yt-dlp
            throw new IOException("FFmpeg mux failed");
        }

        cb.onStage("Saving to Downloads...", 99, UrlUtils.formatBytes(outMp4.length()));
        MediaSaver.SavedFile saved = MediaSaver.saveToDownloads(ctx, outMp4, outMp4.getName(), "video/mp4");
        return buildDownloadItem(processId, origUrl, saved, opt.fullLabel, platform, false);
    }

    private static DownloadItem buildDownloadItem(String id, String origUrl, MediaSaver.SavedFile saved, String formatLabel, String platform, boolean isAudio) {
        DownloadItem item = new DownloadItem();
        item.id = id;
        item.title = stripExtension(saved.displayName);
        item.fileName = saved.displayName;
        item.sourceUrl = origUrl;
        item.contentUri = saved.contentUri;
        item.localPath = saved.localPath;
        item.mimeType = saved.mimeType;
        item.formatLabel = formatLabel;
        item.platform = platform;
        item.sizeBytes = saved.sizeBytes;
        item.timestamp = System.currentTimeMillis();
        item.isAudio = isAudio;
        return item;
    }

    private static void applyHeaders(HttpURLConnection conn, Map<String, String> headers, String customUa, String referer) {
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                String k = e.getKey();
                String v = e.getValue();
                if (k == null || v == null || k.equalsIgnoreCase("Range") || k.equalsIgnoreCase("Accept-Encoding")) continue;
                conn.setRequestProperty(k, v);
            }
        }
        if (conn.getRequestProperty("User-Agent") == null) {
            conn.setRequestProperty("User-Agent", (customUa != null && !customUa.isEmpty()) ? customUa : USER_AGENT);
        }
        if (referer != null && !referer.isEmpty() && conn.getRequestProperty("Referer") == null) {
            conn.setRequestProperty("Referer", referer);
        }
    }

    private static void downloadTrackParallel(
            String urlStr, File outFile, long totalBytes, int threads, String processId, AtomicBoolean cancelled,
            Map<String, String> headers, String customUa, String referer,
            AtomicLong myDone, AtomicLong otherDone, long estTotal, long startMs, AtomicLong lastUi,
            Callback cb, String chipLabel, int maxPct
    ) throws Exception {
        File metaFile = new File(outFile.getParentFile(), outFile.getName() + ".parts");
        File doneMarker = new File(outFile.getParentFile(), outFile.getName() + ".done");
        if (doneMarker.exists() && outFile.exists() && outFile.length() == totalBytes) {
            myDone.addAndGet(totalBytes);
            return;
        }
        final long chunk = (totalBytes + threads - 1) / threads;
        final long[] savedDone = loadParallelProgress(metaFile, threads);

        if (!outFile.exists() || outFile.length() != totalBytes) {
            if (doneMarker.exists()) doneMarker.delete();
            java.util.Arrays.fill(savedDone, 0L);
            try (RandomAccessFile raf = new RandomAccessFile(outFile, "rw")) {
                raf.setLength(totalBytes);
            }
        }

        long resumedSum = 0L;
        for (long d : savedDone) resumedSum += d;
        final long resumedBase = resumedSum;
        myDone.addAndGet(resumedBase);

        final AtomicReference<Exception> firstErr = new AtomicReference<>(null);
        final AtomicBoolean rangeUnsupported = new AtomicBoolean(false);
        final AtomicLong lastMetaSave = new AtomicLong(System.currentTimeMillis());
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                final long start = i * chunk;
                final long end = Math.min(totalBytes - 1, start + chunk - 1);
                if (start > end) break;
                final long already = Math.min(savedDone[idx], (end - start + 1));
                if (already >= (end - start + 1)) continue;
                final long reqStart = start + already;

                futures.add(pool.submit(() -> {
                    HttpURLConnection conn = null;
                    try {
                        conn = (HttpURLConnection) new URL(urlStr).openConnection();
                        trackConn(processId, conn);
                        conn.setInstanceFollowRedirects(true);
                        conn.setConnectTimeout(10000);
                        conn.setReadTimeout(22000);
                        applyHeaders(conn, headers, customUa, referer);
                        conn.setRequestProperty("Range", "bytes=" + reqStart + "-" + end);

                        int code = conn.getResponseCode();
                        if (code == HttpURLConnection.HTTP_OK) {
                            rangeUnsupported.set(true);
                            return;
                        }
                        if (code != HttpURLConnection.HTTP_PARTIAL) {
                            throw new IOException("HTTP " + code);
                        }
                        try (InputStream in = new BufferedInputStream(conn.getInputStream(), 131072);
                             RandomAccessFile raf = new RandomAccessFile(outFile, "rw")) {
                            raf.seek(reqStart);
                            byte[] buf = new byte[128 * 1024];
                            int n;
                            while ((n = in.read(buf)) != -1) {
                                if (isPaused(processId) || cancelled.get() || firstErr.get() != null || rangeUnsupported.get()) {
                                    saveParallelProgress(metaFile, savedDone);
                                    return;
                                }
                                raf.write(buf, 0, n);
                                synchronized (savedDone) { savedDone[idx] += n; }
                                long doneAll = myDone.addAndGet(n) + otherDone.get();
                                long now = System.currentTimeMillis();
                                if (now - lastMetaSave.get() > 600) {
                                    lastMetaSave.set(now);
                                    saveParallelProgress(metaFile, savedDone);
                                }
                                long prev = lastUi.get();
                                if (now - prev > 160 && lastUi.compareAndSet(prev, now)) {
                                    double elapsed = Math.max(0.1, (now - startMs) / 1000.0);
                                    long sessionDone = Math.max(0L, doneAll - resumedBase);
                                    double speed = sessionDone / elapsed;
                                    int pct = (int) Math.min(maxPct, (doneAll * maxPct) / Math.max(estTotal, doneAll));
                                    long rem = Math.max(0L, estTotal - doneAll);
                                    String stats = pct + "%  ·  " + UrlUtils.formatBytes((long) speed) + "/s"
                                            + (speed > 1 && rem > 0 ? "  ·  ETA " + UrlUtils.formatEta((long) (rem / speed)) : "");
                                    cb.onStage("Downloading " + chipLabel + "...", pct, stats);
                                }
                            }
                        }
                        saveParallelProgress(metaFile, savedDone);
                    } catch (Exception e) {
                        saveParallelProgress(metaFile, savedDone);
                        firstErr.compareAndSet(null, e);
                    } finally {
                        if (conn != null) {
                            untrackConn(processId, conn);
                            conn.disconnect();
                        }
                    }
                }));
            }
            for (Future<?> f : futures) f.get();
        } finally {
            pool.shutdownNow();
        }
        if (isPaused(processId)) {
            saveParallelProgress(metaFile, savedDone);
            throw new PausedException();
        }
        if (cancelled.get()) throw new CancelledException();
        if (rangeUnsupported.get()) {
            if (metaFile.exists()) metaFile.delete();
            myDone.set(0L);
            downloadUrlWithCounter(urlStr, outFile, totalBytes, processId, cancelled, headers, customUa, referer, myDone, otherDone, estTotal, startMs, lastUi, cb, chipLabel, maxPct);
            return;
        }
        if (firstErr.get() != null) throw firstErr.get();
        if (metaFile.exists()) metaFile.delete();
        try {
            doneMarker.createNewFile();
        } catch (IOException ignored) {
        }
    }

    private static long[] loadParallelProgress(File metaFile, int threads) {
        long[] arr = new long[threads];
        if (!metaFile.exists()) return arr;
        try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(metaFile))) {
            String line;
            while ((line = br.readLine()) != null) {
                int c = line.indexOf(':');
                if (c <= 0) continue;
                int idx = Integer.parseInt(line.substring(0, c).trim());
                long val = Long.parseLong(line.substring(c + 1).trim());
                if (idx >= 0 && idx < threads && val > 0) arr[idx] = val;
            }
        } catch (Throwable ignored) {
        }
        return arr;
    }

    private static synchronized void saveParallelProgress(File metaFile, long[] done) {
        try (java.io.FileWriter fw = new java.io.FileWriter(metaFile)) {
            synchronized (done) {
                for (int i = 0; i < done.length; i++) {
                    fw.write(i + ":" + done[i] + "\n");
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void downloadUrlWithCounter(
            String urlStr, File outFile, long expectedLen, String processId, AtomicBoolean cancelled,
            Map<String, String> headers, String customUa, String referer, AtomicLong myDone, AtomicLong otherDone,
            long estTotal, long startMs, AtomicLong lastUi, Callback cb, String chipLabel, int maxPct
    ) throws Exception {
        final long chunkSize = 8L * 1024L * 1024L;
        final long initialOffset = outFile.exists() ? outFile.length() : 0L;
        long offset = initialOffset;
        long knownTotal = expectedLen;
        if (knownTotal > 0 && offset >= knownTotal) {
            myDone.addAndGet(offset);
            return;
        }
        myDone.addAndGet(offset);
        boolean append = offset > 0;
        try (FileOutputStream out = new FileOutputStream(outFile, append)) {
            while (!cancelled.get()) {
                if (isPaused(processId)) throw new PausedException();
                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                trackConn(processId, conn);
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(25000);
                applyHeaders(conn, headers, customUa, referer);
                if (knownTotal > chunkSize) {
                    long end = Math.min(knownTotal - 1, offset + chunkSize - 1);
                    conn.setRequestProperty("Range", "bytes=" + offset + "-" + end);
                } else if (offset > 0) {
                    conn.setRequestProperty("Range", "bytes=" + offset + "-");
                }
                try {
                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) {
                        throw new IOException("HTTP " + code);
                    }
                    if (knownTotal <= 0 && code == HttpURLConnection.HTTP_OK) {
                        knownTotal = conn.getContentLengthLong();
                    }
                    if (offset > 0 && code == HttpURLConnection.HTTP_OK) {
                        // Server ignored Range header — restart cleanly
                        myDone.addAndGet(-offset);
                        offset = 0L;
                        out.getChannel().truncate(0);
                    }
                    long gotThisReq = 0L;
                    try (InputStream in = new BufferedInputStream(conn.getInputStream(), 131072)) {
                        byte[] buf = new byte[128 * 1024];
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            if (isPaused(processId)) { out.flush(); throw new PausedException(); }
                            if (cancelled.get()) throw new CancelledException();
                            out.write(buf, 0, n);
                            gotThisReq += n;
                            long doneAll = myDone.addAndGet(n) + otherDone.get();
                            long now = System.currentTimeMillis();
                            long prev = lastUi.get();
                            if (now - prev > 180 && lastUi.compareAndSet(prev, now)) {
                                double elapsed = Math.max(0.1, (now - startMs) / 1000.0);
                                long sessionDone = Math.max(0L, doneAll - initialOffset);
                                double speed = sessionDone / elapsed;
                                int pct = (int) Math.min(maxPct, (doneAll * maxPct) / Math.max(estTotal, doneAll));
                                long rem = Math.max(0L, estTotal - doneAll);
                                String stats = pct + "%  ·  " + UrlUtils.formatBytes((long) speed) + "/s"
                                        + (speed > 1 && rem > 0 ? "  ·  ETA " + UrlUtils.formatEta((long) (rem / speed)) : "");
                                cb.onStage("Downloading " + chipLabel + "...", pct, stats);
                            }
                        }
                    }
                    offset += gotThisReq;
                    if (code == HttpURLConnection.HTTP_OK || gotThisReq == 0 || (knownTotal > 0 && offset >= knownTotal)) {
                        break;
                    }
                } finally {
                    untrackConn(processId, conn);
                    conn.disconnect();
                }
            }
            out.flush();
        }
    }

    private static void downloadUrlStream(
            String urlStr, File outFile, long totalBytes, String processId, AtomicBoolean cancelled, Callback cb,
            Map<String, String> headers, String customUa, String referer, String stageText, int minPct, int maxPct
    ) throws Exception {
        long existing = outFile.exists() ? outFile.length() : 0L;
        if (totalBytes > 0 && existing >= totalBytes) {
            return;
        }
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        trackConn(processId, conn);
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(25000);
        applyHeaders(conn, headers, customUa, referer);
        if (existing > 0) {
            conn.setRequestProperty("Range", "bytes=" + existing + "-");
        }
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            boolean append = existing > 0 && code == HttpURLConnection.HTTP_PARTIAL;
            if (!append) existing = 0L;
            if (totalBytes <= 0 && code == HttpURLConnection.HTTP_OK) totalBytes = conn.getContentLengthLong();
            final long startOffset = existing;
            long downloaded = startOffset;
            long startMs = System.currentTimeMillis();
            long lastUi = 0L;
            try (InputStream in = new BufferedInputStream(conn.getInputStream(), 131072);
                 FileOutputStream out = new FileOutputStream(outFile, append)) {
                byte[] buf = new byte[128 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (isPaused(processId)) { out.flush(); throw new PausedException(); }
                    if (cancelled.get()) throw new CancelledException();
                    out.write(buf, 0, n);
                    downloaded += n;
                    long now = System.currentTimeMillis();
                    if (now - lastUi > 180) {
                        lastUi = now;
                        double elapsed = Math.max(0.1, (now - startMs) / 1000.0);
                        double speed = Math.max(0L, downloaded - startOffset) / elapsed;
                        int pct = totalBytes > 0
                                ? minPct + (int) Math.min(maxPct - minPct, (downloaded * (maxPct - minPct)) / totalBytes)
                                : minPct;
                        String stats = totalBytes > 0
                                ? pct + "%  ·  " + UrlUtils.formatBytes((long) speed) + "/s  ·  ETA " + UrlUtils.formatEta((long) Math.max(0, (totalBytes - downloaded) / Math.max(1, speed)))
                                : UrlUtils.formatBytes(downloaded) + "  ·  " + UrlUtils.formatBytes((long) speed) + "/s";
                        cb.onStage(stageText, pct, stats);
                    }
                }
                out.flush();
            }
        } catch (PausedException pe) {
            throw pe;
        } catch (Exception e) {
            if (isPaused(processId)) throw new PausedException();
            throw e;
        } finally {
            untrackConn(processId, conn);
            conn.disconnect();
        }
    }

    private static void runFfmpeg(Context ctx, String[] args) throws Exception {
        File bin = new File(ctx.getApplicationInfo().nativeLibraryDir, "libffmpeg.so");
        if (!bin.exists()) {
            throw new IOException("FFmpeg binary missing");
        }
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
            throw new IOException("FFmpeg exited " + exit);
        }
    }

    private static DownloadItem downloadDirectFast(
            Context ctx, ProbeResult probe, String origUrl, String knownTitle,
            String platform, File jobDir, String processId, AtomicBoolean cancelled, Callback cb,
            String customUa, String referer
    ) throws Exception {
        String urlStr = probe.finalUrl != null ? probe.finalUrl : origUrl;
        String lastSeg = Uri.parse(urlStr).getLastPathSegment();
        String baseName = firstNonEmpty(knownTitle, lastSeg, "video_" + System.currentTimeMillis());
        if (baseName.indexOf('.') < 0) {
            baseName = UrlUtils.sanitizeFileName(baseName, "video") + extensionFromContentType(probe.contentType);
        }
        cb.onTitleResolved(baseName);

        File outFile = new File(jobDir, UrlUtils.sanitizeFileName(baseName, "video.mp4"));
        long totalBytes = probe.contentLength;

        if (probe.acceptsRanges && totalBytes >= MIN_PARALLEL_BYTES) {
            try {
                AtomicLong myDone = new AtomicLong(0L);
                AtomicLong zeroOther = new AtomicLong(0L);
                AtomicLong lastUi = new AtomicLong(0L);
                long startMs = System.currentTimeMillis();
                downloadTrackParallel(urlStr, outFile, totalBytes, DIRECT_RANGE_THREADS, processId, cancelled, null, customUa, referer, myDone, zeroOther, totalBytes, startMs, lastUi, cb, "6×", 98);
            } catch (PausedException pe) {
                throw pe;
            } catch (CancelledException ce) {
                throw ce;
            } catch (Exception ignored) {
                if (isPaused(processId)) throw new PausedException();
                if (cancelled.get()) throw new CancelledException();
                // Clean fallback to single high-buffer stream
                downloadSingleStream(urlStr, outFile, totalBytes, processId, cancelled, cb, customUa, referer);
            }
        } else {
            downloadSingleStream(urlStr, outFile, totalBytes, processId, cancelled, cb, customUa, referer);
        }

        if (isPaused(processId)) throw new PausedException();
        if (cancelled.get()) throw new CancelledException();
        cb.onStage("Saving to Downloads...", 99, UrlUtils.formatBytes(outFile.length()));

        boolean isAudio = UrlUtils.isAudioFile(outFile.getName());
        String mime = UrlUtils.guessMimeType(outFile.getName(), isAudio);
        MediaSaver.SavedFile saved = MediaSaver.saveToDownloads(ctx, outFile, outFile.getName(), mime);

        DownloadItem item = new DownloadItem();
        item.id = processId;
        item.title = stripExtension(saved.displayName);
        item.fileName = saved.displayName;
        item.sourceUrl = origUrl;
        item.contentUri = saved.contentUri;
        item.localPath = saved.localPath;
        item.mimeType = saved.mimeType;
        item.formatLabel = isAudio ? "Audio" : "Direct";
        item.platform = platform;
        item.sizeBytes = saved.sizeBytes;
        item.timestamp = System.currentTimeMillis();
        item.isAudio = isAudio;
        return item;
    }

    private static void downloadParallelRanges(
            String urlStr, File outFile, long totalBytes, String processId, AtomicBoolean cancelled, Callback cb,
            String customUa, String referer
    ) throws Exception {
        String ua = (customUa != null && !customUa.isEmpty()) ? customUa : USER_AGENT;
        cb.onStage("Turbo downloading (6×)...", 0, UrlUtils.formatBytes(totalBytes));
        try (RandomAccessFile raf = new RandomAccessFile(outFile, "rw")) {
            raf.setLength(totalBytes);
        }

        final AtomicLong totalDownloaded = new AtomicLong(0L);
        final AtomicLong lastUiMs = new AtomicLong(0L);
        final AtomicReference<Exception> firstError = new AtomicReference<>(null);
        final long startMs = System.currentTimeMillis();
        final long chunk = (totalBytes + DIRECT_RANGE_THREADS - 1) / DIRECT_RANGE_THREADS;

        ExecutorService pool = Executors.newFixedThreadPool(DIRECT_RANGE_THREADS);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < DIRECT_RANGE_THREADS; i++) {
                final long start = i * chunk;
                final long end = Math.min(totalBytes - 1, start + chunk - 1);
                if (start > end) break;
                futures.add(pool.submit(() -> {
                    HttpURLConnection conn = null;
                    try {
                        conn = (HttpURLConnection) new URL(urlStr).openConnection();
                        trackConn(processId, conn);
                        conn.setInstanceFollowRedirects(true);
                        conn.setConnectTimeout(12000);
                        conn.setReadTimeout(25000);
                        conn.setRequestProperty("User-Agent", ua);
                        if (referer != null && !referer.isEmpty()) {
                            conn.setRequestProperty("Referer", referer);
                        }
                        conn.setRequestProperty("Range", "bytes=" + start + "-" + end);
                        int code = conn.getResponseCode();
                        if (code != HttpURLConnection.HTTP_PARTIAL && code != HttpURLConnection.HTTP_OK) {
                            throw new IOException("HTTP " + code);
                        }
                        try (InputStream in = new BufferedInputStream(conn.getInputStream(), 65536);
                             RandomAccessFile raf = new RandomAccessFile(outFile, "rw")) {
                            raf.seek(start);
                            byte[] buf = new byte[64 * 1024];
                            int n;
                            while ((n = in.read(buf)) != -1) {
                                if (cancelled.get() || firstError.get() != null) return;
                                raf.write(buf, 0, n);
                                long done = totalDownloaded.addAndGet(n);
                                long now = System.currentTimeMillis();
                                long prev = lastUiMs.get();
                                if (now - prev > 180 && lastUiMs.compareAndSet(prev, now)) {
                                    double elapsed = Math.max(0.1, (now - startMs) / 1000.0);
                                    double speed = done / elapsed;
                                    int pct = (int) Math.min(99, (done * 100L) / totalBytes);
                                    long eta = speed > 1 ? (long) ((totalBytes - done) / speed) : -1;
                                    String stats = pct + "%  ·  " + UrlUtils.formatBytes((long) speed) + "/s  ·  6×"
                                            + (eta >= 0 ? "  ·  ETA " + UrlUtils.formatEta(eta) : "");
                                    cb.onStage("Downloading...", pct, stats);
                                }
                            }
                        }
                    } catch (Exception e) {
                        firstError.compareAndSet(null, e);
                    } finally {
                        if (conn != null) {
                            untrackConn(processId, conn);
                            conn.disconnect();
                        }
                    }
                }));
            }
            for (Future<?> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }

        if (cancelled.get()) throw new CancelledException();
        if (firstError.get() != null) throw firstError.get();
    }

    private static void downloadSingleStream(
            String urlStr, File outFile, long totalBytes, String processId, AtomicBoolean cancelled, Callback cb,
            String customUa, String referer
    ) throws Exception {
        long existing = outFile.exists() ? outFile.length() : 0L;
        if (totalBytes > 0 && existing >= totalBytes) {
            return;
        }
        cb.onStage(existing > 0 ? "Resuming..." : "Downloading...", 0, "Connecting...");
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        trackConn(processId, conn);
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", (customUa != null && !customUa.isEmpty()) ? customUa : USER_AGENT);
        if (referer != null && !referer.isEmpty()) {
            conn.setRequestProperty("Referer", referer);
        }
        if (existing > 0) {
            conn.setRequestProperty("Range", "bytes=" + existing + "-");
        }

        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            boolean append = existing > 0 && code == HttpURLConnection.HTTP_PARTIAL;
            if (!append) existing = 0L;
            if (totalBytes <= 0 && code == HttpURLConnection.HTTP_OK) totalBytes = conn.getContentLengthLong();
            final long startOffset = existing;
            long downloaded = startOffset;
            long startMs = System.currentTimeMillis();
            long lastUiMs = 0L;

            try (InputStream in = new BufferedInputStream(conn.getInputStream(), 131072);
                 FileOutputStream out = new FileOutputStream(outFile, append)) {
                byte[] buf = new byte[128 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (isPaused(processId)) { out.flush(); throw new PausedException(); }
                    if (cancelled.get()) throw new CancelledException();
                    out.write(buf, 0, n);
                    downloaded += n;
                    long now = System.currentTimeMillis();
                    if (now - lastUiMs > 200) {
                        lastUiMs = now;
                        double elapsed = Math.max(0.1, (now - startMs) / 1000.0);
                        double speed = Math.max(0L, downloaded - startOffset) / elapsed;
                        int pct = totalBytes > 0 ? (int) Math.min(99, (downloaded * 100L) / totalBytes) : 0;
                        String stats = totalBytes > 0
                                ? pct + "%  ·  " + UrlUtils.formatBytes((long) speed) + "/s  ·  ETA " + UrlUtils.formatEta((long) Math.max(0, (totalBytes - downloaded) / Math.max(1, speed)))
                                : UrlUtils.formatBytes(downloaded) + "  ·  " + UrlUtils.formatBytes((long) speed) + "/s";
                        cb.onStage("Downloading...", pct, stats);
                    }
                }
                out.flush();
            }
        } catch (PausedException pe) {
            throw pe;
        } catch (Exception e) {
            if (isPaused(processId)) throw new PausedException();
            throw e;
        } finally {
            untrackConn(processId, conn);
            conn.disconnect();
        }
    }

    private static DownloadItem downloadWithYtDlpTurbo(
            Context ctx, String url, String formatSpec, String formatLabel, boolean isAudioReq, int mp3BitrateKbps, String clipRange, String knownTitle,
            String knownThumbUrl, String platform, File jobDir, String processId, AtomicBoolean cancelled, Callback cb
    ) throws Exception {
        ensureEngineReady(ctx, cb);
        if (cancelled.get()) throw new CancelledException();

        // Use yt-dlp's native concurrent-fragment turbo engine directly:
        // avoids aria2c's slow 16-connection handshake stall that left the UI on "Preparing stream..."
        executeYtDlp(ctx, url, formatSpec, isAudioReq, mp3BitrateKbps, clipRange, platform, jobDir, processId, cancelled, cb, false);

        if (isPaused(processId)) throw new PausedException();
        if (cancelled.get()) throw new CancelledException();

        File resultFile = findLargestMediaFile(jobDir);
        if (resultFile == null || !resultFile.exists() || resultFile.length() == 0) {
            throw new IOException("No playable video file was produced. Try tapping Update to refresh the engine.");
        }

        cb.onStage("Saving to " + AppSettings.getSaveFolderDisplay(ctx) + "...", 99, UrlUtils.formatBytes(resultFile.length()));

        String rawName = resultFile.getName();
        boolean isAudio = isAudioReq || UrlUtils.isAudioFile(rawName);
        String mime = UrlUtils.guessMimeType(rawName, isAudio);
        String clipTag = "";
        if (clipRange != null && !clipRange.isEmpty()) {
            String rawR = clipRange.startsWith("*") ? clipRange.substring(1) : clipRange;
            int dash = rawR.indexOf('-');
            if (dash > 0) {
                clipTag = " (" + rawR.substring(0, dash).replace(':', '-') + " to " + rawR.substring(dash + 1).replace(':', '-') + ")";
            } else {
                clipTag = " (clip)";
            }
        }
        String desiredName = (knownTitle != null && !knownTitle.trim().isEmpty())
                ? knownTitle.trim() + clipTag + getExtension(rawName)
                : stripExtension(rawName) + clipTag + getExtension(rawName);

        if (isAudio && rawName.toLowerCase(Locale.US).endsWith(".mp3")) {
            cb.onStage("Embedding cover art & ID3 tags...", 97, "ID3v2.3");
            MediaConverter.tagMp3WithArt(ctx, resultFile, jobDir, stripExtension(desiredName), platform, knownThumbUrl, null);
        }

        MediaSaver.SavedFile saved = MediaSaver.saveToDownloads(ctx, resultFile, desiredName, mime);

        DownloadItem item = new DownloadItem();
        item.id = processId;
        item.title = stripExtension(saved.displayName);
        item.fileName = saved.displayName;
        item.sourceUrl = url;
        item.contentUri = saved.contentUri;
        item.localPath = saved.localPath;
        item.mimeType = saved.mimeType;
        item.formatLabel = formatLabel;
        item.platform = platform;
        item.sizeBytes = saved.sizeBytes;
        item.timestamp = System.currentTimeMillis();
        item.isAudio = isAudio;
        return item;
    }

    private static void executeYtDlp(
            Context ctx, String url, String formatSpec, boolean isAudioReq, int mp3BitrateKbps, String clipRange, String platform,
            File jobDir, String processId, AtomicBoolean cancelled, Callback cb, boolean useAria
    ) throws Exception {
        cb.onStage(clipRange != null ? "Trimming clip..." : (useAria ? "Connecting (16× Turbo)..." : "Resolving stream..."), 0, platform);

        YoutubeDLRequest request = new YoutubeDLRequest(url);
        request.addOption("--no-playlist");
        request.addOption("--no-mtime");
        request.addOption("--no-warnings");
        request.addOption("--newline");
        request.addOption("--force-ipv4");
        request.addOption("--continue");
        request.addOption("--cache-dir", getYtCacheDir(ctx).getAbsolutePath());
        request.addOption("--retries", 3);
        request.addOption("--fragment-retries", 4);
        request.addOption("--socket-timeout", 15);
        request.addOption("--concurrent-fragments", 8);
        request.addOption("--http-chunk-size", "10M");
        request.addOption("--buffer-size", "1M");
        applyYouTubeSpeedArgs(url, request);
        request.addOption("-o", jobDir.getAbsolutePath() + "/%(title).75B [%(id)s].%(ext)s");
        request.addOption("-f", formatSpec);

        if (useAria) {
            request.addOption("--downloader", "libaria2c.so");
            request.addOption("--external-downloader-args", "aria2c:-x 16 -s 16 -k 1M --file-allocation=none --max-tries=4 --retry-wait=1");
        }

        if (clipRange != null && !clipRange.isEmpty()) {
            request.addOption("--download-sections", clipRange);
            request.addOption("--force-keyframes-at-cuts");
        }

        if (isAudioReq) {
            request.addOption("-x");
            request.addOption("--audio-format", "mp3");
            request.addOption("--audio-quality", mp3BitrateKbps + "K");
            request.addOption("--embed-metadata");
        } else {
            request.addOption("--merge-output-format", "mp4");
            request.addOption("--embed-metadata");
        }

        final int[] lastPct = new int[]{0};
        Function3<Float, Long, String, Unit> progressFn = (progress, etaSec, line) -> {
            if (isPaused(processId) || cancelled.get()) return Unit.INSTANCE;
            float p = progress == null ? -1f : progress;
            long eta = etaSec == null ? -1L : etaSec;
            String text = line == null ? "" : line.trim();

            int pct = p >= 0 ? Math.min(99, Math.round(p)) : lastPct[0];
            String lower = text.toLowerCase(Locale.US);
            String stage;
            String stats;

            // Parse aria2c progress output lines if present
            if (text.contains("CN:") && text.contains("DL:")) {
                Matcher mp = ARIA_PERCENT.matcher(text);
                if (mp.find()) {
                    try {
                        pct = Math.min(99, Integer.parseInt(mp.group(1)));
                    } catch (Exception ignored) {
                    }
                }
                String speed = matchGroup(ARIA_DL_SPEED, text);
                String etaStr = matchGroup(ARIA_ETA, text);
                String cn = matchGroup(ARIA_CN, text);
                stage = isAudioReq ? "Turbo downloading audio..." : "Turbo downloading...";
                StringBuilder sb = new StringBuilder();
                if (pct > 0) sb.append(pct).append("%");
                if (speed != null) {
                    if (sb.length() > 0) sb.append("  ·  ");
                    sb.append(speed).append("/s");
                }
                if (cn != null) {
                    if (sb.length() > 0) sb.append("  ·  ");
                    sb.append(cn).append("×");
                }
                if (etaStr != null) {
                    if (sb.length() > 0) sb.append("  ·  ");
                    sb.append("ETA ").append(etaStr);
                }
                stats = sb.toString();
            } else if (lower.contains("[merger]") || lower.contains("merging formats")) {
                stage = "Merging video & audio...";
                pct = Math.max(pct, 96);
                stats = "FFmpeg stream copy";
            } else if (lower.contains("[extractaudio]")) {
                stage = "Extracting MP3...";
                pct = Math.max(pct, 95);
                stats = "FFmpeg encoding";
            } else if (lower.contains("[metadata]")) {
                stage = "Finalizing...";
                pct = Math.max(pct, 98);
                stats = "Writing metadata";
            } else if (lower.contains("[download]") && text.contains("Destination:")) {
                stage = "Starting stream...";
                String destName = text.substring(text.indexOf("Destination:") + 12).trim();
                int slash = destName.lastIndexOf('/');
                if (slash >= 0) destName = destName.substring(slash + 1);
                cb.onTitleResolved(stripExtension(destName));
                stats = useAria ? "16× multi-connection" : "8× fragments";
            } else if (p > 0) {
                stage = isAudioReq ? "Downloading audio..." : "Downloading...";
                stats = buildProgressStats(pct, eta, text);
            } else {
                stage = "Preparing stream...";
                stats = platform;
            }

            if (pct > lastPct[0] || pct == 0) {
                lastPct[0] = pct;
            }
            cb.onStage(stage, pct, stats);
            return Unit.INSTANCE;
        };

        try {
            YoutubeDL.getInstance().execute(request, processId, progressFn);
        } catch (YoutubeDL.CanceledException ce) {
            if (isPaused(processId)) throw new PausedException();
            throw new CancelledException();
        } catch (Exception e) {
            if (isPaused(processId)) throw new PausedException();
            if (cancelled.get()) throw new CancelledException();
            throw e;
        }
    }

    private static void applyYouTubeSpeedArgs(String url, YoutubeDLRequest req) {
        if (url == null) return;
        String low = url.toLowerCase(Locale.US);
        if (low.contains("youtube.com") || low.contains("youtu.be")) {
            // Verified empirically: ANDROID & IOS return full 4K/2K/1080p direct URLs without bot walls or QuickJS!
            req.addOption("--extractor-args", "youtube:player_client=android,ios;skip=translated_subs");
        }
    }

    private static boolean isGoogleVideoUrl(String u) {
        return u != null && u.toLowerCase(Locale.US).contains("googlevideo.com");
    }

    /**
     * Empirical fast downloader for YouTube googlevideo.com streams:
     * Uses the &range=start-end query parameter in 6 MB chunks on a single keep-alive lane per track
     * (measured ~1.7x faster than HTTP Range: header and avoids YouTube's 8-connection IP throttling).
     */
    private static void downloadGoogleVideoFast(
            String urlStr, File outFile, long expectedLen, String processId, AtomicBoolean cancelled,
            Map<String, String> headers, String customUa, String referer,
            AtomicLong myDone, AtomicLong otherDone, long estTotal, long startMs, AtomicLong lastUi,
            Callback cb, String chipLabel, int maxPct
    ) throws Exception {
        final long chunkSize = 6L * 1024L * 1024L;
        long existing = outFile.exists() ? outFile.length() : 0L;
        long offset = existing;
        long total = expectedLen;
        if (total > 0 && offset >= total) {
            myDone.addAndGet(offset);
            return;
        }
        myDone.addAndGet(offset);
        String sep = urlStr.contains("?") ? "&" : "?";

        try (FileOutputStream out = new FileOutputStream(outFile, existing > 0)) {
            while (!cancelled.get()) {
                if (isPaused(processId)) { out.flush(); throw new PausedException(); }
                String reqUrl = total > 0
                        ? urlStr + sep + "range=" + offset + "-" + Math.min(total - 1, offset + chunkSize - 1)
                        : urlStr + sep + "range=" + offset + "-" + (offset + chunkSize - 1);

                HttpURLConnection conn = (HttpURLConnection) new URL(reqUrl).openConnection();
                trackConn(processId, conn);
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(25000);
                conn.setRequestProperty("Connection", "keep-alive");
                applyHeaders(conn, headers, customUa, referer);

                try {
                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) {
                        throw new IOException("HTTP " + code);
                    }
                    long got = 0L;
                    try (InputStream in = new BufferedInputStream(conn.getInputStream(), 131072)) {
                        byte[] buf = new byte[128 * 1024];
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            if (isPaused(processId)) { out.flush(); throw new PausedException(); }
                            if (cancelled.get()) throw new CancelledException();
                            out.write(buf, 0, n);
                            got += n;
                            long doneAll = myDone.addAndGet(n) + otherDone.get();
                            long now = System.currentTimeMillis();
                            long prev = lastUi.get();
                            if (now - prev > 160 && lastUi.compareAndSet(prev, now)) {
                                double elapsed = Math.max(0.1, (now - startMs) / 1000.0);
                                long sessionDone = Math.max(0L, doneAll - existing);
                                double speed = sessionDone / elapsed;
                                int pct = (int) Math.min(maxPct, (doneAll * maxPct) / Math.max(estTotal, doneAll));
                                long rem = Math.max(0L, estTotal - doneAll);
                                String stats = pct + "%  ·  " + UrlUtils.formatBytes((long) speed) + "/s"
                                        + (speed > 1 && rem > 0 ? "  ·  ETA " + UrlUtils.formatEta((long) (rem / speed)) : "");
                                cb.onStage("Downloading " + chipLabel + "...", pct, stats);
                            }
                        }
                    }
                    offset += got;
                    if (got == 0) break;
                    if (total > 0 && offset >= total) break;
                    if (total <= 0 && got < chunkSize) break;
                } finally {
                    untrackConn(processId, conn);
                    conn.disconnect();
                }
            }
            out.flush();
        }
    }

    /**
     * Ultra-fast pure-Java YouTube InnerTube format scanner (~0.4-0.6s, zero Python boot!).
     * Races ANDROID 20.10.38 and IOS 20.10.4 IN PARALLEL with gzip compression and returns
     * whichever valid real format list arrives first.
     */
    private static FormatScanResult scanYouTubeInnerTube(String videoId, String canonicalUrl) {
        String[][] clients = new String[][]{
                {
                        "ANDROID", "20.10.38", "3",
                        "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip",
                        "Google", "Pixel 8", "Android", "14", "34"
                },
                {
                        "IOS", "20.10.4", "5",
                        "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                        "Apple", "iPhone16,2", "iOS", "18.3.2.22D82", ""
                }
        };

        ExecutorService racePool = Executors.newFixedThreadPool(clients.length);
        CompletionService<FormatScanResult> ecs = new ExecutorCompletionService<>(racePool);
        List<Future<FormatScanResult>> futures = new ArrayList<>();
        try {
            for (String[] c : clients) {
                futures.add(ecs.submit(() -> fetchYouTubeInnerTubeClient(videoId, canonicalUrl, c)));
            }
            long deadlineMs = System.currentTimeMillis() + 6500L;
            for (int i = 0; i < futures.size(); i++) {
                long remain = deadlineMs - System.currentTimeMillis();
                if (remain <= 0) break;
                Future<FormatScanResult> done = ecs.poll(remain, TimeUnit.MILLISECONDS);
                if (done == null) break;
                try {
                    FormatScanResult res = done.get();
                    if (res != null && !res.formats.isEmpty()) {
                        for (Future<FormatScanResult> f : futures) {
                            if (f != done) f.cancel(true);
                        }
                        return res;
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        } finally {
            racePool.shutdownNow();
        }
        return null;
    }

    private static FormatScanResult fetchYouTubeInnerTubeClient(String videoId, String canonicalUrl, String[] c) {
        HttpURLConnection conn = null;
        try {
            JSONObject clientObj = new JSONObject();
            clientObj.put("clientName", c[0]);
            clientObj.put("clientVersion", c[1]);
            clientObj.put("deviceMake", c[4]);
            clientObj.put("deviceModel", c[5]);
            clientObj.put("osName", c[6]);
            clientObj.put("osVersion", c[7]);
            clientObj.put("hl", "en");
            clientObj.put("gl", "US");
            if (!c[8].isEmpty()) {
                clientObj.put("androidSdkVersion", Integer.parseInt(c[8]));
            }
            JSONObject ctxObj = new JSONObject();
            ctxObj.put("client", clientObj);

            JSONObject payload = new JSONObject();
            payload.put("videoId", videoId);
            payload.put("context", ctxObj);
            payload.put("contentCheckOk", true);
            payload.put("racyCheckOk", true);

            conn = (HttpURLConnection) new URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(4500);
            conn.setReadTimeout(5500);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept-Encoding", "gzip");
            conn.setRequestProperty("User-Agent", c[3]);
            conn.setRequestProperty("X-YouTube-Client-Name", c[2]);
            conn.setRequestProperty("X-YouTube-Client-Version", c[1]);

            byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(body);
                out.flush();
            }

            if (conn.getResponseCode() != 200) return null;
            if (Thread.currentThread().isInterrupted()) return null;

            String enc = conn.getContentEncoding();
            InputStream rawIn = conn.getInputStream();
            if (enc != null && enc.toLowerCase(Locale.US).contains("gzip")) {
                rawIn = new GZIPInputStream(rawIn);
            }
            String jsonText;
            try (InputStream in = new BufferedInputStream(rawIn, 32768);
                 ByteArrayOutputStream bos = new ByteArrayOutputStream(65536)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (Thread.currentThread().isInterrupted()) return null;
                    bos.write(buf, 0, n);
                }
                jsonText = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }

            JSONObject root = new JSONObject(jsonText);
            JSONObject status = root.optJSONObject("playabilityStatus");
            if (status == null || !"OK".equalsIgnoreCase(status.optString("status"))) return null;

            JSONObject sd = root.optJSONObject("streamingData");
            if (sd == null) return null;
            JSONArray adaptive = sd.optJSONArray("adaptiveFormats");
            JSONArray prog = sd.optJSONArray("formats");
            if ((adaptive == null || adaptive.length() == 0) && (prog == null || prog.length() == 0)) return null;

            JSONObject details = root.optJSONObject("videoDetails");
            FormatScanResult res = new FormatScanResult();
            res.url = canonicalUrl;
            res.platform = "YouTube";
            res.title = details != null ? details.optString("title", "YouTube Video") : "YouTube Video";
            res.uploader = details != null ? details.optString("author", "YouTube") : "YouTube";
            res.durationSeconds = details != null ? details.optLong("lengthSeconds", 0L) : 0L;
            if (details != null) {
                JSONObject thumb = details.optJSONObject("thumbnail");
                JSONArray thumbs = thumb != null ? thumb.optJSONArray("thumbnails") : null;
                if (thumbs != null && thumbs.length() > 0) {
                    res.thumbnailUrl = thumbs.getJSONObject(thumbs.length() - 1).optString("url", null);
                }
            }

            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("User-Agent", c[3]);

            String bestAudioUrl = null;
            String bestAudioExt = "m4a";
            long bestAudioSize = 0L;
            int bestAudioBitrate = -1;
            int bestAudioItag = 0;

            Map<Integer, JSONObject> bestVidObj = new LinkedHashMap<>();
            Map<Integer, Boolean> bestVidMp4 = new LinkedHashMap<>();
            Map<Integer, Boolean> bestVidAv1 = new LinkedHashMap<>();
            Map<Integer, Integer> bestVidFps = new LinkedHashMap<>();
            Map<Integer, Integer> bestVidBitrate = new LinkedHashMap<>();
            Map<Integer, Long> bestVidSize = new LinkedHashMap<>();

            if (adaptive != null) {
                for (int i = 0; i < adaptive.length(); i++) {
                    JSONObject f = adaptive.optJSONObject(i);
                    if (f == null) continue;
                    String directUrl = f.optString("url", "");
                    if (directUrl.isEmpty() || !directUrl.startsWith("http")) continue;
                    String mime = f.optString("mimeType", "").toLowerCase(Locale.US);
                    long size = parseLongSafe(f.optString("contentLength", "0"));
                    int bitrate = f.optInt("bitrate", 0);
                    int itag = f.optInt("itag", 0);

                    if (mime.startsWith("audio/")) {
                        boolean isM4a = mime.contains("audio/mp4");
                        boolean curM4a = "m4a".equals(bestAudioExt);
                        if (bestAudioUrl == null || (isM4a && !curM4a) || (isM4a == curM4a && bitrate > bestAudioBitrate)) {
                            bestAudioUrl = directUrl;
                            bestAudioExt = isM4a ? "m4a" : "webm";
                            bestAudioSize = size;
                            bestAudioBitrate = bitrate;
                            bestAudioItag = itag;
                        }
                    } else if (mime.startsWith("video/")) {
                        int w = f.optInt("width", 0);
                        int h = f.optInt("height", 0);
                        int bucket = classifyQualityBucket(w, h);
                        if (bucket <= 0) continue;
                        boolean isMp4 = mime.contains("video/mp4");
                        boolean isAv1 = mime.contains("av01");
                        int fps = f.optInt("fps", 0);

                        boolean take = !bestVidObj.containsKey(bucket);
                        if (!take) {
                            int cFps = bestVidFps.get(bucket);
                            boolean cMp4 = bestVidMp4.get(bucket);
                            boolean cAv1 = bestVidAv1.get(bucket);
                            int cBr = bestVidBitrate.get(bucket);
                            if (fps >= 50 && cFps < 50) take = true;
                            else if (cFps >= 50 && fps < 50) take = false;
                            else if (isMp4 != cMp4) take = isMp4;
                            else if (isAv1 != cAv1) take = (bucket >= 1440) ? isAv1 : !isAv1;
                            else take = bitrate > cBr;
                        }
                        if (take) {
                            bestVidObj.put(bucket, f);
                            bestVidMp4.put(bucket, isMp4);
                            bestVidAv1.put(bucket, isAv1);
                            bestVidFps.put(bucket, fps);
                            bestVidBitrate.put(bucket, bitrate);
                            bestVidSize.put(bucket, size);
                        }
                    }
                }
            }

            List<Integer> buckets = new ArrayList<>(bestVidObj.keySet());
            Collections.sort(buckets, Collections.reverseOrder());

            for (int bucket : buckets) {
                JSONObject f = bestVidObj.get(bucket);
                int itag = f.optInt("itag", 0);
                int fps = bestVidFps.get(bucket);
                long vSize = bestVidSize.get(bucket);
                String chip = bucketLabel(bucket);
                String full = chip + (fps >= 50 ? " " + fps + "fps" : "") + " MP4";
                String spec = bestAudioItag > 0
                        ? itag + "+" + bestAudioItag + "/bestvideo[height<=" + bucket + "]+bestaudio/best"
                        : itag + "+bestaudio/best";
                long estTotal = vSize + (bestAudioSize > 0 ? bestAudioSize : 0L);

                FormatOption opt = new FormatOption("h" + bucket, chip, full, spec, false, bucket, fps, estTotal);
                opt.directVideoUrl = f.optString("url", "");
                opt.directVideoExt = bestVidMp4.get(bucket) ? "mp4" : "webm";
                opt.directVideoSize = vSize;
                if (bestAudioUrl != null) {
                    opt.directAudioUrl = bestAudioUrl;
                    opt.directAudioExt = bestAudioExt;
                    opt.directAudioSize = bestAudioSize;
                }
                opt.httpHeaders = headers;
                res.formats.add(opt);
            }

            if (res.formats.isEmpty() && prog != null) {
                for (int i = prog.length() - 1; i >= 0; i--) {
                    JSONObject f = prog.optJSONObject(i);
                    if (f == null) continue;
                    String u = f.optString("url", "");
                    if (u.isEmpty() || !u.startsWith("http")) continue;
                    int bucket = Math.max(144, classifyQualityBucket(f.optInt("width", 0), f.optInt("height", 0)));
                    String chip = bucketLabel(bucket);
                    long sz = parseLongSafe(f.optString("contentLength", "0"));
                    FormatOption opt = new FormatOption("h" + bucket, chip, chip + " MP4", String.valueOf(f.optInt("itag", 18)), false, bucket, f.optInt("fps", 0), sz);
                    opt.directVideoUrl = u;
                    opt.directVideoExt = "mp4";
                    opt.directVideoSize = sz;
                    opt.httpHeaders = headers;
                    res.formats.add(opt);
                    break;
                }
            }

            if (bestAudioUrl != null) {
                FormatOption mp3 = new FormatOption(
                        "mp3", "MP3", "MP3 Audio",
                        bestAudioItag > 0 ? bestAudioItag + "/bestaudio/best" : DEFAULT_AUDIO_SPEC,
                        true, 0, 0, bestAudioSize
                );
                mp3.directAudioUrl = bestAudioUrl;
                mp3.directAudioExt = bestAudioExt;
                mp3.directAudioSize = bestAudioSize;
                mp3.httpHeaders = headers;
                res.formats.add(mp3);
            }

            if (videoId != null || (res.thumbnailUrl != null && !res.thumbnailUrl.isEmpty())) {
                FormatOption thumbOpt = new FormatOption(
                        "thumb", "Thumbnail", "HD Thumbnail · JPG", THUMBNAIL_SPEC, false, true, -1, 0, 0L
                );
                thumbOpt.directImageUrl = videoId != null
                        ? "https://i.ytimg.com/vi/" + videoId + "/maxresdefault.jpg"
                        : res.thumbnailUrl;
                res.formats.add(thumbOpt);
            }

            if (!res.formats.isEmpty()) {
                res.scannedReal = true;
                res.scannedAtMs = System.currentTimeMillis();
                return res;
            }
        } catch (Throwable ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    private static DownloadItem downloadThumbnail(
            Context ctx, String origUrl, String fallbackThumbUrl, String knownTitle,
            String platform, File jobDir, String processId, AtomicBoolean cancelled, Callback cb
    ) throws Exception {
        cb.onStage("Finding HD thumbnail...", 0, platform);

        List<String> candidates = new ArrayList<>();
        String ytId = UrlUtils.extractYouTubeVideoId(origUrl);
        if (ytId != null) {
            candidates.add("https://i.ytimg.com/vi/" + ytId + "/maxresdefault.jpg");
            candidates.add("https://i.ytimg.com/vi/" + ytId + "/sddefault.jpg");
            candidates.add("https://i.ytimg.com/vi/" + ytId + "/hqdefault.jpg");
        }
        if (fallbackThumbUrl != null && !fallbackThumbUrl.trim().isEmpty()) {
            String f = fallbackThumbUrl.trim();
            if (!candidates.contains(f)) candidates.add(f);
        }
        if (candidates.isEmpty()) {
            throw new IOException("No thumbnail available for this link.");
        }

        String bestUrl = null;
        String contentType = "image/jpeg";
        byte[] imageBytes = null;

        for (String cand : candidates) {
            if (cancelled.get()) throw new CancelledException();
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(cand).openConnection();
                trackConn(processId, conn);
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(7000);
                conn.setReadTimeout(9000);
                conn.setRequestProperty("User-Agent", USER_AGENT);
                int code = conn.getResponseCode();
                if (code != 200) continue;
                String ct = conn.getContentType();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                try (InputStream in = new BufferedInputStream(conn.getInputStream(), 32768)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        if (cancelled.get()) throw new CancelledException();
                        bos.write(buf, 0, n);
                    }
                }
                byte[] bytes = bos.toByteArray();
                // YouTube returns a small 1097-byte grey placeholder when maxresdefault isn't uploaded
                if (bytes.length > 3500) {
                    imageBytes = bytes;
                    bestUrl = cand;
                    if (ct != null && ct.toLowerCase(Locale.US).startsWith("image/")) {
                        contentType = ct.split(";")[0].trim().toLowerCase(Locale.US);
                    }
                    break;
                }
            } catch (CancelledException ce) {
                throw ce;
            } catch (Throwable ignored) {
            } finally {
                if (conn != null) {
                    untrackConn(processId, conn);
                    conn.disconnect();
                }
            }
        }

        if (imageBytes == null || imageBytes.length == 0) {
            throw new IOException("Could not download thumbnail image.");
        }

        String ext = ".jpg";
        if (contentType.contains("webp")) ext = ".webp";
        else if (contentType.contains("png")) ext = ".png";

        String baseTitle = firstNonEmpty(knownTitle, platform + " Thumbnail");
        cb.onTitleResolved(baseTitle);
        String safeBase = UrlUtils.sanitizeFileName(baseTitle, "thumbnail_" + System.currentTimeMillis());
        if (!safeBase.toLowerCase(Locale.US).contains("thumb")) {
            safeBase = safeBase + " - Thumbnail";
        }
        File outFile = new File(jobDir, safeBase + ext);
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(imageBytes);
            fos.flush();
        }

        cb.onStage("Saving thumbnail...", 95, UrlUtils.formatBytes(outFile.length()));
        MediaSaver.SavedFile saved = MediaSaver.saveToDownloads(ctx, outFile, outFile.getName(), contentType);

        String qualityLabel = (bestUrl != null && bestUrl.contains("maxresdefault"))
                ? "HD Thumbnail"
                : ("image/webp".equals(contentType) ? "Thumbnail WEBP" : "image/png".equals(contentType) ? "Thumbnail PNG" : "Thumbnail JPG");

        DownloadItem item = buildDownloadItem(processId, origUrl, saved, qualityLabel, platform, false);
        item.isImage = true;
        return item;
    }

    private static long parseLongSafe(String s) {
        if (s == null || s.isEmpty()) return 0L;
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return 0L;
        }
    }

    private static boolean shouldTryBrowserSniffer(String url, Throwable err) {
        String lowUrl = url.toLowerCase(Locale.US);
        boolean isSocial = lowUrl.contains("instagram.com")
                || lowUrl.contains("tiktok.com")
                || lowUrl.contains("facebook.com")
                || lowUrl.contains("fb.watch")
                || lowUrl.contains("x.com")
                || lowUrl.contains("twitter.com")
                || lowUrl.contains("threads.net")
                || lowUrl.contains("pinterest.")
                || lowUrl.contains("reddit.com");
        if (!isSocial) return false;
        String msg = err != null && err.getMessage() != null ? err.getMessage().toLowerCase(Locale.US) : "";
        return msg.contains("login")
                || msg.contains("cookie")
                || msg.contains("rate-limit")
                || msg.contains("rate limit")
                || msg.contains("not available")
                || msg.contains("empty media")
                || msg.contains("403")
                || msg.contains("429")
                || msg.contains("unable to extract")
                || msg.contains("no video formats");
    }

    private static WebMediaSniffer.SniffResult trySmartBrowserResolve(Context ctx, String url) {
        // For Instagram Reels/Posts, also try the public /embed/captioned/ page if the main page doesn't expose <video>
        WebMediaSniffer.SniffResult first = WebMediaSniffer.resolve(ctx, url);
        if (first != null && first.videoUrl != null) return first;

        String low = url.toLowerCase(Locale.US);
        if (low.contains("instagram.com/") && (low.contains("/reel/") || low.contains("/p/") || low.contains("/tv/"))) {
            String base = url.endsWith("/") ? url : url + "/";
            return WebMediaSniffer.resolve(ctx, base + "embed/captioned/");
        }
        return null;
    }

    private static boolean isNonRetryableError(Throwable t) {
        String msg = t.getMessage();
        if (msg == null) return false;
        String low = msg.toLowerCase(Locale.US);
        return low.contains("login required")
                || low.contains("rate-limit")
                || low.contains("rate limit")
                || low.contains("cookies")
                || low.contains("not available")
                || low.contains("private video")
                || low.contains("sign in to confirm")
                || low.contains("http error 429")
                || low.contains("http error 403")
                || low.contains("http error 404");
    }

    private static boolean isLikelyHlsUrl(String url) {
        String lower = url.toLowerCase(Locale.US);
        return lower.contains(".m3u8") || lower.contains(".mpd");
    }

    private static String matchGroup(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static String buildProgressStats(int pct, long etaSec, String line) {
        StringBuilder sb = new StringBuilder();
        if (pct > 0) sb.append(pct).append("%");
        if (line != null && !line.isEmpty()) {
            int atIdx = line.indexOf(" at ");
            if (atIdx >= 0) {
                String rest = line.substring(atIdx + 4).trim();
                int sp = rest.indexOf(' ');
                String speed = sp > 0 ? rest.substring(0, sp) : rest;
                if (!speed.equalsIgnoreCase("Unknown") && !speed.equalsIgnoreCase("N/A")) {
                    if (sb.length() > 0) sb.append("  ·  ");
                    sb.append(speed);
                }
            }
        }
        if (etaSec > 0) {
            if (sb.length() > 0) sb.append("  ·  ");
            sb.append("ETA ").append(UrlUtils.formatEta(etaSec));
        }
        return sb.length() > 0 ? sb.toString() : "Working...";
    }

    private static File findLargestMediaFile(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return null;
        File best = null;
        for (File f : files) {
            if (f.isDirectory()) {
                File sub = findLargestMediaFile(f);
                if (sub != null && (best == null || sub.length() > best.length())) {
                    best = sub;
                }
            } else {
                String name = f.getName().toLowerCase(Locale.US);
                if (name.endsWith(".part") || name.endsWith(".ytdl") || name.endsWith(".temp")
                        || name.endsWith(".aria2") || name.endsWith(".jpg")
                        || name.endsWith(".webp") || name.endsWith(".png")) {
                    continue;
                }
                if (best == null || f.length() > best.length()) {
                    best = f;
                }
            }
        }
        return best;
    }

    private static String extensionFromContentType(String ct) {
        if (ct == null) return ".mp4";
        if (ct.contains("webm")) return ".webm";
        if (ct.contains("quicktime")) return ".mov";
        if (ct.contains("matroska")) return ".mkv";
        if (ct.contains("mpeg")) return ".mp3";
        if (ct.contains("audio/mp4")) return ".m4a";
        return ".mp4";
    }

    private static String getExtension(String name) {
        int dot = name.lastIndexOf('.');
        return (dot >= 0 && dot < name.length() - 1) ? name.substring(dot) : ".mp4";
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }

    private static String mapExtractorName(String key) {
        if (key == null) return null;
        String k = key.toLowerCase(Locale.US);
        if (k.contains("youtube")) return "YouTube";
        if (k.contains("instagram")) return "Instagram";
        if (k.contains("tiktok")) return "TikTok";
        if (k.contains("twitter")) return "X / Twitter";
        if (k.contains("reddit")) return "Reddit";
        if (k.contains("facebook")) return "Facebook";
        if (k.contains("vimeo")) return "Vimeo";
        return key;
    }

    private static void clearDir(File dir) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File c : children) deleteRecursive(c);
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        try {
            f.delete();
        } catch (Exception ignored) {
        }
    }

    public static class PlaylistEntry {
        public String videoId;
        public String url;
        public String title;
        public String author;
        public String durationText;
        public String thumbnailUrl;
    }

    public static class PlaylistResult {
        public String title;
        public String author;
        public String playlistUrl;
        public List<PlaylistEntry> entries = new ArrayList<>();
    }

    public static PlaylistResult fetchPlaylist(Context ctx, String rawUrl) throws Exception {
        String url = rawUrl != null ? rawUrl.trim() : "";
        String ytListId = UrlUtils.extractYouTubePlaylistId(url);
        if (ytListId != null) {
            PlaylistResult fast = fetchYouTubePlaylistInnerTube(ytListId, url);
            if (fast != null && !fast.entries.isEmpty()) {
                return fast;
            }
        }
        return fetchPlaylistWithYtDlp(ctx, url);
    }

    private static PlaylistResult fetchYouTubePlaylistInnerTube(String playlistId, String origUrl) {
        HttpURLConnection conn = null;
        try {
            JSONObject client = new JSONObject();
            client.put("clientName", "WEB");
            client.put("clientVersion", "2.20250101.00.00");
            client.put("hl", "en");
            client.put("gl", "US");

            JSONObject ctxObj = new JSONObject();
            ctxObj.put("client", client);

            JSONObject bodyObj = new JSONObject();
            bodyObj.put("browseId", "VL" + playlistId);
            bodyObj.put("context", ctxObj);

            conn = (HttpURLConnection) new URL("https://www.youtube.com/youtubei/v1/browse?prettyPrint=false").openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(9000);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept-Encoding", "gzip");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36");

            byte[] payload = bodyObj.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(payload);
                out.flush();
            }

            if (conn.getResponseCode() != 200) return null;
            String enc = conn.getContentEncoding();
            InputStream rawIn = conn.getInputStream();
            if (enc != null && enc.toLowerCase(Locale.US).contains("gzip")) {
                rawIn = new GZIPInputStream(rawIn);
            }
            String jsonText;
            try (InputStream in = new BufferedInputStream(rawIn, 32768);
                 ByteArrayOutputStream bos = new ByteArrayOutputStream(65536)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                }
                jsonText = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }

            JSONObject root = new JSONObject(jsonText);
            PlaylistResult res = new PlaylistResult();
            res.playlistUrl = origUrl;
            res.title = "YouTube Playlist";
            res.author = "YouTube";

            JSONObject meta = root.optJSONObject("metadata");
            if (meta != null) {
                JSONObject pm = meta.optJSONObject("playlistMetadataRenderer");
                if (pm != null) {
                    String t = pm.optString("title", "").trim();
                    if (!t.isEmpty()) res.title = t;
                }
            }
            JSONObject header = root.optJSONObject("header");
            if (header != null) {
                JSONObject phr = header.optJSONObject("playlistHeaderRenderer");
                if (phr != null) {
                    String t = readYtText(phr.optJSONObject("title"));
                    if (!t.isEmpty()) res.title = t;
                    String a = readYtText(phr.optJSONObject("ownerText"));
                    if (!a.isEmpty()) res.author = a;
                }
                JSONObject phm = header.optJSONObject("pageHeaderRenderer");
                if (phm != null) {
                    String pt = phm.optString("pageTitle", "").trim();
                    if (!pt.isEmpty()) res.title = pt;
                }
            }

            collectPlaylistEntries(root, res.entries, 100);
            if (!res.entries.isEmpty()) {
                return res;
            }
        } catch (Throwable ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    private static void collectPlaylistEntries(Object node, List<PlaylistEntry> out, int limit) {
        if (node == null || out.size() >= limit) return;
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            JSONObject pvr = obj.optJSONObject("playlistVideoRenderer");
            if (pvr != null) {
                String vid = pvr.optString("videoId", "").trim();
                if (!vid.isEmpty()) {
                    PlaylistEntry e = new PlaylistEntry();
                    e.videoId = vid;
                    e.url = "https://www.youtube.com/watch?v=" + vid;
                    String t = readYtText(pvr.optJSONObject("title"));
                    e.title = !t.isEmpty() ? t : ("Video " + vid);
                    e.author = readYtText(pvr.optJSONObject("shortBylineText"));
                    e.durationText = readYtText(pvr.optJSONObject("lengthText"));
                    JSONObject thObj = pvr.optJSONObject("thumbnail");
                    JSONArray thArr = thObj != null ? thObj.optJSONArray("thumbnails") : null;
                    if (thArr != null && thArr.length() > 0) {
                        JSONObject last = thArr.optJSONObject(thArr.length() - 1);
                        if (last != null) e.thumbnailUrl = last.optString("url", "");
                    }
                    if (e.thumbnailUrl == null || e.thumbnailUrl.isEmpty()) {
                        e.thumbnailUrl = "https://i.ytimg.com/vi/" + vid + "/mqdefault.jpg";
                    }
                    out.add(e);
                }
                return;
            }
            JSONArray names = obj.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    if (out.size() >= limit) break;
                    String k = names.optString(i);
                    collectPlaylistEntries(obj.opt(k), out, limit);
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                if (out.size() >= limit) break;
                collectPlaylistEntries(arr.opt(i), out, limit);
            }
        }
    }

    private static String readYtText(JSONObject o) {
        if (o == null) return "";
        String s = o.optString("simpleText", "").trim();
        if (!s.isEmpty()) return s;
        JSONArray runs = o.optJSONArray("runs");
        if (runs != null && runs.length() > 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < runs.length(); i++) {
                JSONObject r = runs.optJSONObject(i);
                if (r != null) sb.append(r.optString("text", ""));
            }
            return sb.toString().trim();
        }
        return "";
    }

    private static PlaylistResult fetchPlaylistWithYtDlp(Context ctx, String url) throws Exception {
        ensureEngineReady(ctx, null);
        YoutubeDLRequest req = new YoutubeDLRequest(url);
        req.addOption("--no-config");
        req.addOption("--flat-playlist");
        req.addOption("--dump-single-json");
        req.addOption("--playlist-end", 60);
        req.addOption("--no-warnings");
        req.addOption("--socket-timeout", 12);
        String out = YoutubeDL.getInstance().execute(req, "pl_" + System.currentTimeMillis(), null).getOut();
        if (out == null || out.trim().isEmpty()) {
            throw new IOException("No playlist data returned");
        }
        JSONObject root = new JSONObject(out.trim());
        PlaylistResult res = new PlaylistResult();
        res.playlistUrl = url;
        res.title = root.optString("title", "Playlist");
        res.author = root.optString("uploader", UrlUtils.detectPlatform(url));
        JSONArray arr = root.optJSONArray("entries");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", "").trim();
                String eu = o.optString("url", "").trim();
                if (eu.isEmpty() && !id.isEmpty() && UrlUtils.detectPlatform(url).equals("YouTube")) {
                    eu = "https://www.youtube.com/watch?v=" + id;
                }
                if (eu.isEmpty()) continue;
                if (!eu.startsWith("http") && id.length() == 11) {
                    eu = "https://www.youtube.com/watch?v=" + id;
                }
                PlaylistEntry e = new PlaylistEntry();
                e.videoId = id;
                e.url = eu;
                e.title = o.optString("title", "Video " + (i + 1));
                e.author = o.optString("uploader", o.optString("channel", ""));
                long dur = o.optLong("duration", 0L);
                e.durationText = dur > 0 ? UrlUtils.formatDuration(dur) : "";
                String thumb = o.optString("thumbnail", "");
                if (thumb.isEmpty()) {
                    JSONArray ths = o.optJSONArray("thumbnails");
                    if (ths != null && ths.length() > 0) {
                        JSONObject last = ths.optJSONObject(ths.length() - 1);
                        if (last != null) thumb = last.optString("url", "");
                    }
                }
                if (thumb.isEmpty() && id.length() == 11) {
                    thumb = "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg";
                }
                e.thumbnailUrl = thumb;
                res.entries.add(e);
            }
        }
        if (res.entries.isEmpty()) {
            throw new IOException("No videos found in this playlist");
        }
        return res;
    }

    public static class CancelledException extends Exception {
        public CancelledException() {
            super("Download cancelled");
        }
    }

    public static class PausedException extends Exception {
        public PausedException() {
            super("Download paused");
        }
    }
}
