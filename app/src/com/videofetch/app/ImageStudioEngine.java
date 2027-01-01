package com.videofetch.app;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Offline Image Studio processing engine (v2 Mastering Pipeline).
 * - Live preview: progressive area-downscale (1440px), Rec.709 ColorMatrix, filmic S-curve LUT,
 *   luma-only thresholded Unsharp Mask, organic triangular grain, linear-time StackBlur,
 *   and real 45-degree rotated Manga/Halftone/Ink screentone rendering.
 * - Export: full-resolution Bitmap pipeline + bundled FFmpeg 7.1.1
 *   (yuv444p deband / hqdn3d / AMD CAS / micro-unsharp / Lanczos 2x / yuvj444p / WebP photo method 6).
 */
public class ImageStudioEngine {
    public static final int MAX_PREVIEW_DIM = 1440;
    public static final int MAX_BLUR_WORK_DIM = 900;
    public static final int MAX_EXPORT_DIM = 4096;
    public static final int MAX_EXPORT_BASE_FOR_2X = 2048;

    private static final float COS45 = 0.70710678f;
    private static final float SIN45 = 0.70710678f;

    private static final AtomicBoolean CANCEL_FLAG = new AtomicBoolean(false);
    private static volatile Process activeProc = null;

    public enum FilterPreset {
        NONE("Original"),
        NOIR("Noir"),
        SILVER_FILM("Silver"),
        OLED_CONTRAST("OLED"),
        FADE_MATTE("Matte"),
        MOODY_WARM("Amber"),
        COOL_SLATE("Slate");

        public final String label;

        FilterPreset(String label) {
            this.label = label;
        }
    }

    public enum MangaMode {
        NONE("Off"),
        SCREENTONE("Halftone"),
        INK_LINE("Ink Line"),
        CLASSIC_PRINT("Print Tone");

        public final String label;

        MangaMode(String label) {
            this.label = label;
        }
    }

    public enum MangaPaper {
        WHITE("White", 0xFFFBFBF9, 0xFF0A0A0C),
        CREAM("Cream", 0xFFF2ECE0, 0xFF141210),
        NOIR_INK("Noir Ink", 0xFF070709, 0xFFF4F4F0);

        public final String label;
        public final int paperColor;
        public final int inkColor;

        MangaPaper(String label, int paperColor, int inkColor) {
            this.label = label;
            this.paperColor = paperColor;
            this.inkColor = inkColor;
        }
    }

    public enum BlurMode {
        NONE("Off"),
        FULL("Full"),
        RADIAL_PORTRAIT("Portrait");

        public final String label;

        BlurMode(String label) {
            this.label = label;
        }
    }

    public enum AspectRatio {
        FREE("Original", 0f),
        SQ("1:1", 1f),
        PORTRAIT("4:5", 4f / 5f),
        STORY("9:16", 9f / 16f),
        WIDE("16:9", 16f / 9f);

        public final String label;
        public final float ratio;

        AspectRatio(String label, float ratio) {
            this.label = label;
            this.ratio = ratio;
        }
    }

    public enum UpscaleMode {
        OFF("Off"),
        FAST_2X("Fast 2×"),
        AI_NORMAL("AI Normal"),
        AI_ANIME("AI Anime");

        public final String label;

        UpscaleMode(String label) {
            this.label = label;
        }
    }

    public enum ExportFormat {
        JPG("JPG", "image/jpeg", ".jpg"),
        PNG("PNG", "image/png", ".png"),
        WEBP("WEBP", "image/webp", ".webp");

        public final String label;
        public final String mime;
        public final String ext;

        ExportFormat(String label, String mime, String ext) {
            this.label = label;
            this.mime = mime;
            this.ext = ext;
        }
    }

    public static class EditParams {
        public int brightness = 0;      // -100..100
        public int contrast = 0;        // -50..100
        public int saturation = 0;      // -100..100
        public int warmth = 0;          // -100..100
        public int fade = 0;            // 0..100
        public int shadows = 0;         // -100..100
        public int highlights = 0;      // -100..100
        public int grain = 0;           // 0..100

        public FilterPreset filterPreset = FilterPreset.NONE;
        public int filterStrength = 85; // 0..100

        public MangaMode mangaMode = MangaMode.NONE;
        public MangaPaper mangaPaper = MangaPaper.WHITE;
        public int mangaDotSize = 38;    // 1..100
        public int mangaEdge = 62;       // 0..100
        public int mangaThreshold = 0;   // -50..50

        public BlurMode blurMode = BlurMode.NONE;
        public int blurAmount = 35;     // 0..100
        public int vignette = 0;        // 0..100

        public int rotationDeg = 0;     // 0, 90, 180, 270
        public boolean flipH = false;
        public boolean flipV = false;
        public AspectRatio aspectRatio = AspectRatio.FREE;

        public int sharpenPct = 0;      // 0..100 (Live luma USM + FFmpeg AMD CAS on export)
        public int denoisePct = 0;      // 0..100 (hqdn3d via FFmpeg on export)
        public boolean deband = false;  // FFmpeg deband
        public UpscaleMode upscaleMode = UpscaleMode.OFF;
        public boolean animePro = true;  // true = RealESRGAN_x4plus_anime_6B, false = animevideov3 (fast)
        public boolean normalPro = false; // true = 4x-UltraSharp (download-once), false = general-x4v3 (fast)
        public int aiScale = 2;          // 2 or 4 (for AI_NORMAL / AI_ANIME)

        public ExportFormat exportFormat = ExportFormat.JPG;
        public int quality = 92;        // 50..100

        public EditParams copy() {
            EditParams c = new EditParams();
            c.brightness = brightness;
            c.contrast = contrast;
            c.saturation = saturation;
            c.warmth = warmth;
            c.fade = fade;
            c.shadows = shadows;
            c.highlights = highlights;
            c.grain = grain;
            c.filterPreset = filterPreset;
            c.filterStrength = filterStrength;
            c.mangaMode = mangaMode;
            c.mangaPaper = mangaPaper;
            c.mangaDotSize = mangaDotSize;
            c.mangaEdge = mangaEdge;
            c.mangaThreshold = mangaThreshold;
            c.blurMode = blurMode;
            c.blurAmount = blurAmount;
            c.vignette = vignette;
            c.rotationDeg = rotationDeg;
            c.flipH = flipH;
            c.flipV = flipV;
            c.aspectRatio = aspectRatio;
            c.sharpenPct = sharpenPct;
            c.denoisePct = denoisePct;
            c.deband = deband;
            c.upscaleMode = upscaleMode;
            c.animePro = animePro;
            c.normalPro = normalPro;
            c.aiScale = aiScale;
            c.exportFormat = exportFormat;
            c.quality = quality;
            return c;
        }

        public void resetVisuals() {
            brightness = 0;
            contrast = 0;
            saturation = 0;
            warmth = 0;
            fade = 0;
            shadows = 0;
            highlights = 0;
            grain = 0;
            filterPreset = FilterPreset.NONE;
            filterStrength = 85;
            mangaMode = MangaMode.NONE;
            mangaPaper = MangaPaper.WHITE;
            mangaDotSize = 38;
            mangaEdge = 62;
            mangaThreshold = 0;
            blurMode = BlurMode.NONE;
            blurAmount = 35;
            vignette = 0;
            rotationDeg = 0;
            flipH = false;
            flipV = false;
            aspectRatio = AspectRatio.FREE;
            sharpenPct = 0;
            denoisePct = 0;
            deband = false;
            upscaleMode = UpscaleMode.OFF;
            animePro = true;
            normalPro = false;
            aiScale = 2;
        }

        public boolean hasVisualEdits() {
            return brightness != 0 || contrast != 0 || saturation != 0 || warmth != 0
                    || fade != 0 || shadows != 0 || highlights != 0 || grain != 0
                    || (filterPreset != FilterPreset.NONE && filterStrength > 0)
                    || mangaMode != MangaMode.NONE
                    || (blurMode != BlurMode.NONE && blurAmount > 0)
                    || vignette > 0 || rotationDeg != 0 || flipH || flipV
                    || aspectRatio != AspectRatio.FREE
                    || sharpenPct > 0 || denoisePct > 0 || deband || upscaleMode != UpscaleMode.OFF;
        }

        public boolean hasFfmpegEnhanceEdits() {
            return sharpenPct > 0 || denoisePct > 0 || deband || upscaleMode == UpscaleMode.FAST_2X;
        }

        public boolean hasEnhanceEdits() {
            return hasFfmpegEnhanceEdits() || upscaleMode == UpscaleMode.AI_NORMAL || upscaleMode == UpscaleMode.AI_ANIME;
        }

        public boolean isAiUpscale() {
            return upscaleMode == UpscaleMode.AI_NORMAL || upscaleMode == UpscaleMode.AI_ANIME;
        }

        public int outputMultiplier() {
            if (upscaleMode == UpscaleMode.FAST_2X) return 2;
            if (isAiUpscale()) return (aiScale == 4) ? 4 : 2;
            return 1;
        }

        public boolean hasColorEdits() {
            return brightness != 0 || contrast != 0 || saturation != 0 || warmth != 0
                    || fade != 0 || (filterPreset != FilterPreset.NONE && filterStrength > 0);
        }

        public boolean hasTransform() {
            return rotationDeg != 0 || flipH || flipV || aspectRatio != AspectRatio.FREE;
        }
    }

    public static class LoadedSource {
        public Bitmap preview;
        public Bitmap filterThumb;
        public int origWidth;
        public int origHeight;
        public long fileSizeBytes;
        public String displayName;
        public boolean hasAlpha;
    }

    public static class ExportResult {
        public MediaSaver.SavedFile saved;
        public DownloadItem item;
        public int width;
        public int height;
        public String formatLabel;
    }

    public interface ProgressCallback {
        void onStage(String stage, int pct);
    }

    public static void cancelActive() {
        CANCEL_FLAG.set(true);
        AiUpscalerEngine.cancelActive();
        Process p = activeProc;
        if (p != null) {
            try {
                p.destroyForcibly();
            } catch (Throwable ignored) {
            }
        }
    }

    public static String resolveDisplayName(Context ctx, Uri uri) {
        try (Cursor c = ctx.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && !name.trim().isEmpty()) return name.trim();
            }
        } catch (Throwable ignored) {
        }
        String seg = uri != null ? uri.getLastPathSegment() : null;
        return (seg != null && !seg.isEmpty()) ? seg : "image.jpg";
    }

    public static int[] computeOutputDimensions(int origW, int origH, EditParams p) {
        if (origW <= 0 || origH <= 0) return new int[]{0, 0};
        int w = origW;
        int h = origH;
        if (p != null && (p.rotationDeg == 90 || p.rotationDeg == 270)) {
            int t = w;
            w = h;
            h = t;
        }
        if (p != null && p.aspectRatio != AspectRatio.FREE && p.aspectRatio.ratio > 0f) {
            float target = p.aspectRatio.ratio;
            float current = (float) w / h;
            if (current > target) {
                w = Math.max(1, Math.round(h * target));
            } else {
                h = Math.max(1, Math.round(w / target));
            }
        }
        int baseCap = computeBaseCap(p);
        int maxSide = Math.max(w, h);
        if (maxSide > baseCap) {
            float scale = (float) baseCap / maxSide;
            w = Math.max(1, Math.round(w * scale));
            h = Math.max(1, Math.round(h * scale));
        }
        int mult = (p != null) ? p.outputMultiplier() : 1;
        return new int[]{w * mult, h * mult};
    }

    private static int computeBaseCap(EditParams p) {
        return computeBaseCap(p, null);
    }

    private static int computeBaseCap(EditParams p, Context ctx) {
        if (p == null) return MAX_EXPORT_DIM;
        boolean lite = ctx != null && AppSettings.isLiteMode(ctx);
        if (p.upscaleMode == UpscaleMode.FAST_2X) return lite ? 1440 : MAX_EXPORT_BASE_FOR_2X;
        if (p.upscaleMode == UpscaleMode.AI_NORMAL) {
            if (p.normalPro) {
                return p.aiScale == 4 ? (lite ? 512 : 640) : (lite ? 576 : 720);
            }
            return p.aiScale == 4 ? (lite ? 640 : 768) : (lite ? 900 : 1080);
        }
        if (p.upscaleMode == UpscaleMode.AI_ANIME) {
            if (p.animePro) {
                return p.aiScale == 4 ? (lite ? 512 : 640) : (lite ? 576 : 720);
            }
            return p.aiScale == 4 ? (lite ? 640 : 768) : (lite ? 960 : 1280);
        }
        return MAX_EXPORT_DIM;
    }

    public static long estimateOutputBytes(int outW, int outH, EditParams p) {
        if (outW <= 0 || outH <= 0 || p == null) return 0L;
        double px = (double) outW * outH;
        if (p.exportFormat == ExportFormat.PNG) {
            return Math.round(px * 1.45);
        } else if (p.exportFormat == ExportFormat.WEBP) {
            double bpp = 0.08 + Math.pow(p.quality / 100.0, 2.2) * 0.42;
            return Math.round(px * bpp);
        } else {
            double bpp = 0.12 + Math.pow(p.quality / 100.0, 2.4) * 0.56;
            return Math.round(px * bpp);
        }
    }

    public static LoadedSource loadSource(Context ctx, String contentUriStr, String localPath, String fallbackTitle) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        long sizeBytes = 0L;
        try (InputStream in = openSourceStream(ctx, contentUriStr, localPath)) {
            if (in == null) throw new IOException("Cannot open image file.");
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("Unsupported or corrupted image.");
        }
        if (localPath != null && !localPath.isEmpty()) {
            File f = new File(localPath);
            if (f.exists()) sizeBytes = f.length();
        }
        if (sizeBytes <= 0 && contentUriStr != null && !contentUriStr.isEmpty()) {
            try (Cursor c = ctx.getContentResolver().query(Uri.parse(contentUriStr), new String[]{OpenableColumns.SIZE}, null, null, null)) {
                if (c != null && c.moveToFirst() && !c.isNull(0)) sizeBytes = c.getLong(0);
            } catch (Throwable ignored) {
            }
        }

        int exifOrientation = readExifOrientation(ctx, contentUriStr, localPath);
        boolean swapDim = exifOrientation == ExifInterface.ORIENTATION_ROTATE_90
                || exifOrientation == ExifInterface.ORIENTATION_ROTATE_270
                || exifOrientation == ExifInterface.ORIENTATION_TRANSPOSE
                || exifOrientation == ExifInterface.ORIENTATION_TRANSVERSE;

        Bitmap raw = decodeSampled(ctx, contentUriStr, localPath, bounds.outWidth, bounds.outHeight, MAX_PREVIEW_DIM);
        if (raw == null) throw new IOException("Failed to decode image preview.");
        Bitmap oriented = applyExifOrientation(raw, exifOrientation);
        if (oriented != raw) raw.recycle();
        Bitmap preview = downscaleIfNeeded(oriented, MAX_PREVIEW_DIM);
        if (preview != oriented) oriented.recycle();

        Bitmap thumb = downscaleIfNeeded(preview, 160);
        if (thumb == preview) {
            thumb = preview.copy(Bitmap.Config.ARGB_8888, false);
        }

        LoadedSource src = new LoadedSource();
        src.preview = preview;
        src.filterThumb = thumb;
        src.origWidth = swapDim ? bounds.outHeight : bounds.outWidth;
        src.origHeight = swapDim ? bounds.outWidth : bounds.outHeight;
        src.fileSizeBytes = sizeBytes;
        src.hasAlpha = preview.hasAlpha();
        if (fallbackTitle != null && !fallbackTitle.trim().isEmpty()) {
            src.displayName = fallbackTitle.trim();
        } else if (contentUriStr != null && !contentUriStr.isEmpty()) {
            src.displayName = resolveDisplayName(ctx, Uri.parse(contentUriStr));
        } else if (localPath != null && !localPath.isEmpty()) {
            src.displayName = new File(localPath).getName();
        } else {
            src.displayName = "image";
        }
        return src;
    }

    public static Bitmap renderFilterChip(Bitmap thumb, FilterPreset preset) {
        if (thumb == null || thumb.isRecycled()) return null;
        EditParams p = new EditParams();
        p.filterPreset = preset;
        p.filterStrength = 95;
        return renderBitmap(thumb, p, false, false);
    }

    public static Bitmap renderPreview(Bitmap srcPreview, EditParams p) {
        return renderBitmap(srcPreview, p, true, true);
    }

    private static Bitmap renderBitmap(Bitmap src, EditParams p, boolean includeBlurAndGrain, boolean previewSharpenHint) {
        if (src == null || src.isRecycled() || p == null) return src;
        Bitmap working = applyTransform(src, p.rotationDeg, p.flipH, p.flipV, p.aspectRatio);
        boolean ownsWorking = working != src;

        int w = working.getWidth();
        int h = working.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (p.hasColorEdits()) {
            paint.setColorFilter(new ColorMatrixColorFilter(buildColorMatrix(p)));
        }
        canvas.drawBitmap(working, 0f, 0f, paint);
        if (ownsWorking) working.recycle();

        if (p.shadows != 0 || p.highlights != 0 || p.contrast >= 25) {
            applyToneLut(out, p.shadows, p.highlights, p.contrast);
        }

        if (includeBlurAndGrain && p.blurMode != BlurMode.NONE && p.blurAmount > 0) {
            applyBlurEffect(out, p.blurMode, p.blurAmount);
        }

        if (previewSharpenHint && p.sharpenPct > 0) {
            applyLumaUnsharpMask(out, p.sharpenPct);
        }

        if (p.mangaMode != MangaMode.NONE) {
            applyMangaComic(out, p.mangaMode, p.mangaPaper, p.mangaDotSize, p.mangaEdge, p.mangaThreshold);
        }

        if (p.vignette > 0) {
            applyVignette(canvas, w, h, p.vignette);
        }

        if (includeBlurAndGrain && p.grain > 0) {
            applyFilmGrain(out, p.grain);
        }

        return out;
    }

    public static ExportResult exportImage(
            Context ctx,
            String contentUriStr,
            String localPath,
            String displayName,
            EditParams params,
            ProgressCallback cb
    ) throws Exception {
        CANCEL_FLAG.set(false);
        cb.onStage("Decoding full resolution...", 10);

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = openSourceStream(ctx, contentUriStr, localPath)) {
            if (in == null) throw new IOException("Source image unavailable.");
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("Unable to read image dimensions.");
        }

        int exifOrientation = readExifOrientation(ctx, contentUriStr, localPath);
        int baseCap = computeBaseCap(params, ctx);
        Bitmap raw = decodeSampled(ctx, contentUriStr, localPath, bounds.outWidth, bounds.outHeight, baseCap);
        if (raw == null) throw new IOException("Failed to decode full-resolution image.");
        if (CANCEL_FLAG.get()) {
            raw.recycle();
            throw new CancelledException();
        }

        Bitmap oriented = applyExifOrientation(raw, exifOrientation);
        if (oriented != raw) raw.recycle();
        boolean preserveAlpha = params.exportFormat == ExportFormat.PNG && oriented.hasAlpha()
                && params.blurMode == BlurMode.NONE && params.mangaMode == MangaMode.NONE
                && !params.deband && params.denoisePct == 0;

        cb.onStage("Applying tone & filters...", 32);
        Bitmap baseCapped = downscaleIfNeeded(oriented, baseCap);
        if (baseCapped != oriented) oriented.recycle();

        Bitmap edited = renderBitmap(baseCapped, params, true, false);
        if (edited != baseCapped) baseCapped.recycle();
        if (CANCEL_FLAG.get()) {
            edited.recycle();
            throw new CancelledException();
        }

        File workDir = new File(ctx.getCacheDir(), "img_studio_" + UUID.randomUUID().toString().substring(0, 8));
        workDir.mkdirs();
        try {
            File outFile;
            int outW = edited.getWidth();
            int outH = edited.getHeight();
            ExportFormat fmt = params.exportFormat;

            if (params.isAiUpscale()) {
                final boolean isAnime = (params.upscaleMode == UpscaleMode.AI_ANIME);
                final boolean usePro = isAnime ? params.animePro : params.normalPro;
                final int scale = (params.aiScale == 4) ? 4 : 2;
                final String modeTitle = isAnime
                        ? (usePro ? "Anime Pro 6B" : "Anime Fast")
                        : (usePro ? "UltraSharp" : "AI Normal");
                cb.onStage("Preparing " + modeTitle + " " + scale + "×...", 40);
                final long srStartMs = System.currentTimeMillis();
                Bitmap srOut = AiUpscalerEngine.upscale(
                        ctx, edited, isAnime, usePro, scale, workDir, CANCEL_FLAG,
                        (backend, done, total) -> {
                            int pct = 42 + Math.round((done / (float) Math.max(1, total)) * 34f);
                            String msg;
                            if (done > 0) {
                                long elapsed = Math.max(1L, System.currentTimeMillis() - srStartMs);
                                long remSec = Math.max(0L, Math.round(((elapsed / (double) done) * (total - done)) / 1000.0));
                                msg = modeTitle + " (" + backend + ") · " + done + "/" + total
                                        + (done < total && remSec > 0 ? (" · ~" + remSec + "s left") : "");
                            } else {
                                msg = modeTitle + " (" + backend + ") · Compiling shaders...";
                            }
                            cb.onStage(msg, pct);
                        }
                );
                if (edited != null && edited != srOut && !edited.isRecycled()) {
                    edited.recycle();
                }
                edited = srOut;
                outW = edited.getWidth();
                outH = edited.getHeight();
            }

            if (CANCEL_FLAG.get()) throw new CancelledException();

            if (params.hasFfmpegEnhanceEdits()) {
                cb.onStage("Preparing FFmpeg pipeline...", 77);
                DownloadEngine.ensureEngineReady(ctx, null);
                if (CANCEL_FLAG.get()) throw new CancelledException();

                File inPng = new File(workDir, "in.png");
                try (FileOutputStream fos = new FileOutputStream(inPng)) {
                    edited.compress(Bitmap.CompressFormat.PNG, 100, fos);
                    fos.flush();
                }
                edited.recycle();
                edited = null;

                boolean doFfmpegScale = (params.upscaleMode == UpscaleMode.FAST_2X);
                String stageLabel = doFfmpegScale ? "Running Lanczos 2× + CAS..." : "Running FFmpeg enhance...";
                cb.onStage(stageLabel, 82);

                outFile = new File(workDir, "out" + fmt.ext);
                runEnhanceFfmpeg(ctx, inPng, outFile, params, preserveAlpha && !params.isAiUpscale());
                if (doFfmpegScale) {
                    outW *= 2;
                    outH *= 2;
                }
            } else {
                cb.onStage("Encoding " + fmt.label + "...", 84);
                outFile = new File(workDir, "out" + fmt.ext);
                writeBitmapCompressed(edited, outFile, fmt, params.quality);
            }

            if (CANCEL_FLAG.get()) throw new CancelledException();
            cb.onStage("Saving to library...", 90);

            String baseName = stripExt(displayName != null && !displayName.isEmpty() ? displayName : "image");
            String suffix = buildSuffix(params);
            String desiredName = UrlUtils.sanitizeFileName(baseName + suffix, "sensei_img") + fmt.ext;
            MediaSaver.SavedFile saved = MediaSaver.saveToDownloads(ctx, outFile, desiredName, fmt.mime);

            String itemId = UUID.randomUUID().toString();
            String thumbPath = null;
            if (edited != null && !edited.isRecycled()) {
                thumbPath = ThumbCache.saveThumbnail(ctx, itemId, edited);
            } else {
                Bitmap tb = decodeSampled(ctx, saved.contentUri, saved.localPath, outW, outH, 420);
                if (tb != null) {
                    thumbPath = ThumbCache.saveThumbnail(ctx, itemId, tb);
                    tb.recycle();
                }
            }

            DownloadItem item = new DownloadItem();
            item.id = itemId;
            item.title = baseName + suffix;
            item.fileName = saved.displayName;
            item.sourceUrl = "";
            item.contentUri = saved.contentUri;
            item.localPath = saved.localPath;
            item.mimeType = saved.mimeType;
            item.formatLabel = fmt.label + (params.upscaleMode != UpscaleMode.OFF ? (" " + params.outputMultiplier() + "×") : "");
            item.platform = "Image Studio";
            item.sizeBytes = saved.sizeBytes;
            item.timestamp = System.currentTimeMillis();
            item.isAudio = false;
            item.isImage = true;
            item.thumbPath = thumbPath != null ? thumbPath : "";
            item.durationSeconds = 0L;
            HistoryStore.addTop(ctx, item);

            ExportResult res = new ExportResult();
            res.saved = saved;
            res.item = item;
            res.width = outW;
            res.height = outH;
            res.formatLabel = item.formatLabel;
            cb.onStage("Done", 100);
            return res;
        } finally {
            if (edited != null && !edited.isRecycled()) edited.recycle();
            deleteRec(workDir);
        }
    }

    private static void writeBitmapCompressed(Bitmap bmp, File outFile, ExportFormat fmt, int quality) throws IOException {
        Bitmap target = bmp;
        boolean ownsTarget = false;
        if (fmt == ExportFormat.JPG && bmp.hasAlpha()) {
            target = Bitmap.createBitmap(bmp.getWidth(), bmp.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(target);
            c.drawColor(Color.BLACK);
            c.drawBitmap(bmp, 0f, 0f, null);
            ownsTarget = true;
        }
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            Bitmap.CompressFormat cf;
            int q = Math.max(50, Math.min(100, quality));
            if (fmt == ExportFormat.PNG) {
                cf = Bitmap.CompressFormat.PNG;
                q = 100;
            } else if (fmt == ExportFormat.WEBP) {
                if (Build.VERSION.SDK_INT >= 30) {
                    cf = Bitmap.CompressFormat.WEBP_LOSSY;
                } else {
                    @SuppressWarnings("deprecation")
                    Bitmap.CompressFormat legacy = Bitmap.CompressFormat.WEBP;
                    cf = legacy;
                }
            } else {
                cf = Bitmap.CompressFormat.JPEG;
            }
            if (!target.compress(cf, q, fos)) {
                throw new IOException("Failed to encode " + fmt.label + " image.");
            }
            fos.flush();
        } finally {
            if (ownsTarget && !target.isRecycled()) target.recycle();
        }
    }

    private static void runEnhanceFfmpeg(
            Context ctx, File inPng, File outFile, EditParams p, boolean preserveAlpha
    ) throws Exception {
        File bin = new File(ctx.getApplicationInfo().nativeLibraryDir, "libffmpeg.so");
        if (!bin.exists()) throw new IOException("FFmpeg binary missing.");

        List<String> vf = new ArrayList<>();
        if (preserveAlpha) {
            vf.add("format=rgba");
        } else {
            // Full chroma YUV keeps AMD CAS luma-only (planes=1) free of chromatic fringing
            vf.add("format=yuv444p");
        }
        if (p.deband && !preserveAlpha) {
            vf.add("deband=1thr=0.02:2thr=0.02:3thr=0.02:range=16:blur=1");
        }
        if (p.denoisePct > 0 && !preserveAlpha) {
            double luma = 0.7 + (p.denoisePct / 100.0) * 4.5;
            double chroma = luma * 0.72;
            vf.add(String.format(Locale.US, "hqdn3d=%.2f:%.2f:0:0", luma, chroma));
        }
        if (p.sharpenPct > 0) {
            double strength = Math.min(0.95, 0.12 + (p.sharpenPct / 100.0) * 0.83);
            vf.add(String.format(Locale.US, "cas=strength=%.2f:planes=%d", strength, preserveAlpha ? 7 : 1));
            // Add subtle luma-only micro-detail bite at high sharpness without haloing color edges
            if (!preserveAlpha && p.sharpenPct >= 55) {
                double usm = 0.10 + ((p.sharpenPct - 55) / 45.0) * 0.36;
                vf.add(String.format(Locale.US, "unsharp=5:5:%.2f:5:5:0.0", usm));
            }
        }
        if (p.upscaleMode == UpscaleMode.FAST_2X) {
            vf.add("scale=iw*2:ih*2:flags=lanczos+accurate_rnd+full_chroma_int+full_chroma_inp");
        }
        if (p.exportFormat == ExportFormat.JPG) {
            // Preserve crisp manga/text/red edges with 4:4:4 chroma at high quality
            vf.add(p.quality >= 95 ? "format=yuvj444p" : "format=yuvj420p");
        } else if (p.exportFormat == ExportFormat.PNG && !preserveAlpha) {
            vf.add("format=rgb24");
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(bin.getAbsolutePath());
        cmd.add("-hide_banner");
        cmd.add("-loglevel");
        cmd.add("error");
        cmd.add("-y");
        cmd.add("-i");
        cmd.add(inPng.getAbsolutePath());
        cmd.add("-vf");
        cmd.add(join(vf, ","));
        cmd.add("-frames:v");
        cmd.add("1");
        if (p.exportFormat == ExportFormat.JPG) {
            int qv = Math.max(1, Math.min(16, 1 + Math.round((100 - p.quality) * 0.24f)));
            cmd.add("-update");
            cmd.add("1");
            cmd.add("-q:v");
            cmd.add(String.valueOf(qv));
        } else if (p.exportFormat == ExportFormat.PNG) {
            cmd.add("-update");
            cmd.add("1");
            cmd.add("-compression_level");
            cmd.add("6");
        } else if (p.exportFormat == ExportFormat.WEBP) {
            cmd.add("-c:v");
            cmd.add("libwebp");
            cmd.add("-preset");
            cmd.add("photo");
            cmd.add("-method");
            cmd.add("6");
            cmd.add("-quality");
            cmd.add(String.valueOf(Math.max(50, Math.min(100, p.quality))));
        }
        cmd.add(outFile.getAbsolutePath());

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().put("LD_LIBRARY_PATH", buildLdPath(ctx));
        Process proc = pb.start();
        activeProc = proc;

        final StringBuilder err = new StringBuilder();
        Thread errThread = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (err.length() > 1600) err.delete(0, 800);
                    err.append(line).append('\n');
                }
            } catch (Throwable ignored) {
            }
        });
        errThread.setDaemon(true);
        errThread.start();

        int exit;
        try {
            exit = proc.waitFor();
        } finally {
            activeProc = null;
        }
        try {
            errThread.join(500);
        } catch (InterruptedException ignored) {
        }
        if (CANCEL_FLAG.get()) throw new CancelledException();
        if (exit != 0 || !outFile.exists() || outFile.length() == 0) {
            String msg = err.toString().trim();
            if (msg.length() > 360) msg = msg.substring(msg.length() - 360);
            throw new IOException("FFmpeg enhance failed (code " + exit + ")" + (msg.isEmpty() ? "" : ": " + msg));
        }
    }

    private static String buildLdPath(Context ctx) {
        File pkgRoot = new File(ctx.getNoBackupFilesDir(), "youtubedl-android/packages");
        return pkgRoot.getAbsolutePath() + "/ffmpeg/usr/lib:"
                + pkgRoot.getAbsolutePath() + "/python/usr/lib:"
                + pkgRoot.getAbsolutePath() + "/aria2c/usr/lib";
    }

    private static ColorMatrix buildColorMatrix(EditParams p) {
        ColorMatrix result = new ColorMatrix();

        // 1. Exposure / Brightness (-100..100) -> (-72..72)
        float bShift = p.brightness * 0.72f;
        // 2. Contrast (-50..100) -> (0.55..1.85)
        float cScale = p.contrast >= 0 ? (1f + p.contrast * 0.0085f) : (1f + p.contrast * 0.009f);
        float cTranslate = (1f - cScale) * 128f + bShift;
        result.postConcat(new ColorMatrix(new float[]{
                cScale, 0, 0, 0, cTranslate,
                0, cScale, 0, 0, cTranslate,
                0, 0, cScale, 0, cTranslate,
                0, 0, 0, 1, 0
        }));

        // 3. Saturation (-100..100)
        if (p.saturation != 0) {
            float sat = p.saturation >= 0 ? (1f + p.saturation * 0.01f) : (1f + p.saturation * 0.01f);
            ColorMatrix satM = new ColorMatrix();
            satM.setSaturation(Math.max(0f, sat));
            result.postConcat(satM);
        }

        // 4. Warmth (-100..100): shift R vs B balance smoothly
        if (p.warmth != 0) {
            float w = p.warmth / 100f;
            float rGain = 1f + w * 0.14f;
            float gGain = 1f + w * 0.02f;
            float bGain = 1f - w * 0.14f;
            result.postConcat(new ColorMatrix(new float[]{
                    rGain, 0, 0, 0, w * 10f,
                    0, gGain, 0, 0, 0,
                    0, 0, bGain, 0, -w * 10f,
                    0, 0, 0, 1, 0
            }));
        }

        // 5. Fade (0..100): lifts blacks gently toward charcoal matte
        if (p.fade > 0) {
            float f = p.fade / 100f;
            float scale = 1f - f * 0.22f;
            float lift = f * 36f;
            result.postConcat(new ColorMatrix(new float[]{
                    scale, 0, 0, 0, lift,
                    0, scale, 0, 0, lift,
                    0, 0, scale, 0, lift,
                    0, 0, 0, 1, 0
            }));
        }

        // 6. Preset Matrix blended by filterStrength (0..100)
        if (p.filterPreset != FilterPreset.NONE && p.filterStrength > 0) {
            float[] target = presetArray(p.filterPreset);
            float t = Math.max(0f, Math.min(1f, p.filterStrength / 100f));
            float[] identity = new ColorMatrix().getArray();
            float[] blended = new float[20];
            for (int i = 0; i < 20; i++) {
                blended[i] = identity[i] + (target[i] - identity[i]) * t;
            }
            result.postConcat(new ColorMatrix(blended));
        }

        return result;
    }

    private static float[] presetArray(FilterPreset preset) {
        switch (preset) {
            case NOIR:
                return new float[]{
                        0.255f, 0.858f, 0.086f, 0, -22f,
                        0.255f, 0.858f, 0.086f, 0, -22f,
                        0.255f, 0.858f, 0.086f, 0, -22f,
                        0, 0, 0, 1, 0
                };
            case SILVER_FILM:
                return new float[]{
                        0.213f, 0.715f, 0.072f, 0, 7f,
                        0.213f, 0.715f, 0.072f, 0, 8f,
                        0.218f, 0.728f, 0.078f, 0, 13f,
                        0, 0, 0, 1, 0
                };
            case OLED_CONTRAST:
                return new float[]{
                        1.26f, 0, 0, 0, -24f,
                        0, 1.26f, 0, 0, -24f,
                        0, 0, 1.28f, 0, -22f,
                        0, 0, 0, 1, 0
                };
            case FADE_MATTE:
                return new float[]{
                        0.86f, 0.04f, 0, 0, 22f,
                        0.02f, 0.85f, 0.02f, 0, 21f,
                        0.01f, 0.03f, 0.84f, 0, 25f,
                        0, 0, 0, 1, 0
                };
            case MOODY_WARM:
                return new float[]{
                        1.14f, 0.06f, 0, 0, 4f,
                        0, 1.03f, 0, 0, -4f,
                        0, 0, 0.86f, 0, -10f,
                        0, 0, 0, 1, 0
                };
            case COOL_SLATE:
                return new float[]{
                        0.90f, 0, 0.04f, 0, -6f,
                        0, 0.98f, 0.03f, 0, -2f,
                        0, 0.04f, 1.12f, 0, 8f,
                        0, 0, 0, 1, 0
                };
            default:
                return new ColorMatrix().getArray();
        }
    }

    private static void applyToneLut(Bitmap bmp, int shadows, int highlights, int contrast) {
        int[] lut = new int[256];
        float sh = shadows / 100f;
        float hi = highlights / 100f;
        float sCurve = contrast >= 25 ? ((contrast - 25) / 75f) * 0.14f : 0f;
        for (int i = 0; i < 256; i++) {
            float x = i / 255f;
            float y = x;
            if (sh != 0f) {
                float w = (1f - x) * (1f - x);
                y += sh * 0.30f * w * (1f - x * 0.28f);
            }
            if (hi != 0f) {
                float w = x * x;
                y += hi * 0.30f * w * (0.72f + 0.28f * x);
            }
            // Gentle filmic S-curve highlight/shadow rolloff prevents harsh clipping at high contrast
            if (sCurve > 0f) {
                float smooth = x * x * (3f - 2f * x);
                y = y * (1f - sCurve) + smooth * sCurve;
            }
            int v = Math.round(y * 255f);
            lut[i] = Math.max(0, Math.min(255, v));
        }

        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            bmp.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                int c = row[x];
                int a = c & 0xFF000000;
                int r = lut[(c >> 16) & 0xFF];
                int g = lut[(c >> 8) & 0xFF];
                int b = lut[c & 0xFF];
                row[x] = a | (r << 16) | (g << 8) | b;
            }
            bmp.setPixels(row, 0, w, 0, y, w, 1);
        }
    }

    private static void applyBlurEffect(Bitmap target, BlurMode mode, int amount) {
        int origW = target.getWidth();
        int origH = target.getHeight();
        float workScale = 1f;
        int maxSide = Math.max(origW, origH);
        if (maxSide > MAX_BLUR_WORK_DIM) {
            workScale = (float) MAX_BLUR_WORK_DIM / maxSide;
        }
        int bw = Math.max(4, Math.round(origW * workScale));
        int bh = Math.max(4, Math.round(origH * workScale));
        Bitmap small = Bitmap.createScaledBitmap(target, bw, bh, true);
        int radius = Math.max(1, Math.min(48, Math.round(1 + (amount / 100f) * 32f)));
        stackBlurInPlace(small, radius);
        Bitmap blurredFull = Bitmap.createScaledBitmap(small, origW, origH, true);
        if (blurredFull != small) small.recycle();

        Canvas c = new Canvas(target);
        if (mode == BlurMode.FULL) {
            c.drawBitmap(blurredFull, 0f, 0f, new Paint(Paint.FILTER_BITMAP_FLAG));
        } else {
            // Portrait radial bokeh: keep center razor-sharp, feather blur outward
            Bitmap masked = Bitmap.createBitmap(origW, origH, Bitmap.Config.ARGB_8888);
            Canvas mc = new Canvas(masked);
            mc.drawBitmap(blurredFull, 0f, 0f, null);
            Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            float cx = origW * 0.5f;
            float cy = origH * 0.45f;
            float r = Math.min(origW, origH) * 0.72f;
            maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            maskPaint.setShader(new RadialGradient(
                    cx, cy, r,
                    new int[]{0x00000000, 0x22000000, 0xCC000000, 0xFF000000},
                    new float[]{0f, 0.34f, 0.72f, 1f},
                    Shader.TileMode.CLAMP
            ));
            mc.drawRect(0, 0, origW, origH, maskPaint);
            c.drawBitmap(masked, 0f, 0f, null);
            masked.recycle();
        }
        blurredFull.recycle();
    }

    private static void applyVignette(Canvas canvas, int w, int h, int strengthPct) {
        int maxAlpha = Math.round(Math.max(0f, Math.min(1f, strengthPct / 100f)) * 185f);
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float radius = (float) Math.hypot(cx, cy);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(
                cx, cy, radius,
                new int[]{0x00000000, 0x00000000, (maxAlpha << 24)},
                new float[]{0f, 0.48f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawRect(0, 0, w, h, p);
    }

    private static void applyFilmGrain(Bitmap bmp, int amountPct) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int amp = Math.max(2, Math.round(amountPct * 0.34f));
        int[] row = new int[w];
        int seed = 0x51A7BEEF;
        for (int y = 0; y < h; y++) {
            bmp.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                // Triangular organic analog noise preserves velvety OLED blacks
                seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5;
                int n1 = (seed & 0xFF);
                seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5;
                int n2 = (seed & 0xFF);
                int tri = ((n1 + n2) >> 1) - 128; // [-128..127], Gaussian-like center
                int c = row[x];
                int a = c & 0xFF000000;
                int r = (c >> 16) & 0xFF;
                int g = (c >> 8) & 0xFF;
                int b = c & 0xFF;
                int luma = (54 * r + 183 * g + 19 * b) >> 8;
                int midMask = 128 + (128 - Math.abs(luma - 128)); // stronger in midtones, gentle in pure black/white
                int n = (tri * amp * midMask) >> 15;
                row[x] = a | (clamp255(r + n) << 16) | (clamp255(g + n) << 8) | clamp255(b + n);
            }
            bmp.setPixels(row, 0, w, 0, y, w, 1);
        }
    }

    /**
     * Perceptual Rec.709 luma-only thresholded Unsharp Mask (zero color fringing, noise-gated flat areas).
     * Mirrors FFmpeg's luma-only AMD CAS during live preview so sliders feel accurate and crisp.
     */
    private static void applyLumaUnsharpMask(Bitmap bmp, int pct) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w < 4 || h < 4) return;
        float gain = 0.25f + (pct / 100f) * 1.45f;
        int coring = pct >= 70 ? 2 : 3;

        int wh = w * h;
        int[] px = new int[wh];
        int[] luma = new int[wh];
        int[] tmp = new int[wh];
        bmp.getPixels(px, 0, w, 0, 0, w, h);

        for (int i = 0; i < wh; i++) {
            int c = px[i];
            luma[i] = (54 * ((c >> 16) & 0xFF) + 183 * ((c >> 8) & 0xFF) + 19 * (c & 0xFF)) >> 8;
        }
        // Separable [1, 2, 1] / 4 Gaussian pass (horizontal)
        for (int y = 0; y < h; y++) {
            int row = y * w;
            tmp[row] = luma[row];
            tmp[row + w - 1] = luma[row + w - 1];
            for (int x = 1; x < w - 1; x++) {
                int i = row + x;
                tmp[i] = (luma[i - 1] + (luma[i] << 1) + luma[i + 1]) >> 2;
            }
        }
        // Separable vertical pass + noise-gated luma boost added evenly to R, G, B
        for (int y = 1; y < h - 1; y++) {
            int row = y * w;
            for (int x = 1; x < w - 1; x++) {
                int i = row + x;
                int blur = (tmp[i - w] + (tmp[i] << 1) + tmp[i + w]) >> 2;
                int diff = luma[i] - blur;
                int absD = diff < 0 ? -diff : diff;
                if (absD <= coring) continue;
                int delta = Math.round(diff * gain);
                if (delta > 56) delta = 56;
                else if (delta < -56) delta = -56;
                int c = px[i];
                int a = c & 0xFF000000;
                int r = clamp255(((c >> 16) & 0xFF) + delta);
                int g = clamp255(((c >> 8) & 0xFF) + delta);
                int b = clamp255((c & 0xFF) + delta);
                px[i] = a | (r << 16) | (g << 8) | b;
            }
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h);
    }

    /**
     * Authentic Japanese Manga / Halftone Comic converter (#27).
     * - SCREENTONE: 45-degree rotated anti-aliased Ben-Day dot screen + Sobel ink contours.
     * - INK_LINE: local adaptive pen-and-ink manga binarization + crisp outlines.
     * - CLASSIC_PRINT: 4-tone tankobon sheet (white paper, dot midtone, cross-hatch shadow, solid ink + lines).
     * Dot scale scales proportionally to resolution so preview and full-res export match cleanly.
     */
    private static void applyMangaComic(Bitmap bmp, MangaMode mode, MangaPaper paper, int dotSize, int edgePct, int threshold) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w < 4 || h < 4) return;

        int wh = w * h;
        int[] px = new int[wh];
        int[] luma = new int[wh];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < wh; i++) {
            int c = px[i];
            luma[i] = (54 * ((c >> 16) & 0xFF) + 183 * ((c >> 8) & 0xFF) + 19 * (c & 0xFF)) >> 8;
        }

        // Pre-smooth luma slightly for cleaner, noise-free ink edges & screentone dots
        int[] smooth = new int[wh];
        int[] tmp = new int[wh];
        for (int y = 0; y < h; y++) {
            int row = y * w;
            tmp[row] = luma[row];
            tmp[row + w - 1] = luma[row + w - 1];
            for (int x = 1; x < w - 1; x++) {
                int i = row + x;
                tmp[i] = (luma[i - 1] + (luma[i] << 1) + luma[i + 1]) >> 2;
            }
        }
        for (int y = 0; y < h; y++) {
            int row = y * w;
            if (y == 0 || y == h - 1) {
                System.arraycopy(tmp, row, smooth, row, w);
                continue;
            }
            smooth[row] = tmp[row];
            smooth[row + w - 1] = tmp[row + w - 1];
            for (int x = 1; x < w - 1; x++) {
                int i = row + x;
                smooth[i] = (tmp[i - w] + (tmp[i] << 1) + tmp[i + w]) >> 2;
            }
        }

        int paperR = (paper.paperColor >> 16) & 0xFF;
        int paperG = (paper.paperColor >> 8) & 0xFF;
        int paperB = paper.paperColor & 0xFF;
        int inkR = (paper.inkColor >> 16) & 0xFF;
        int inkG = (paper.inkColor >> 8) & 0xFF;
        int inkB = paper.inkColor & 0xFF;

        // Resolution-normalized cell size keeps preview & 4K export visually identical!
        float baseCell = Math.max(4.0f, (Math.min(w, h) / 145f) * (0.62f + (dotSize / 100f) * 2.10f));
        float invCell = 1f / baseCell;
        float threshShift = threshold * 1.65f;
        float edgeGain = edgePct / 100f;
        // Edge threshold: higher edgePct -> catches finer ink details
        float edgeCutLow = 115f - edgeGain * 78f;
        float edgeCutHigh = edgeCutLow + 34f;
        float hatchPeriod = Math.max(3.5f, baseCell * 0.78f);

        for (int y = 0; y < h; y++) {
            int row = y * w;
            boolean innerY = y > 0 && y < h - 1;
            for (int x = 0; x < w; x++) {
                int i = row + x;
                float lum = Math.max(0f, Math.min(255f, smooth[i] + threshShift));
                float nLum = lum / 255f;

                // 1) Ink edge detection (Sobel gradient magnitude)
                float edgeInk = 0f;
                if (edgeGain > 0.01f && innerY && x > 0 && x < w - 1) {
                    int tl = smooth[i - w - 1], tc = smooth[i - w], tr = smooth[i - w + 1];
                    int ml = smooth[i - 1], mr = smooth[i + 1];
                    int bl = smooth[i + w - 1], bc = smooth[i + w], br = smooth[i + w + 1];
                    int gx = -tl + tr - (ml << 1) + (mr << 1) - bl + br;
                    int gy = -tl - (tc << 1) - tr + bl + (bc << 1) + br;
                    float mag = (float) Math.hypot(gx, gy) * 0.45f;
                    if (mag > edgeCutLow) {
                        edgeInk = Math.min(1f, (mag - edgeCutLow) / Math.max(1f, edgeCutHigh - edgeCutLow));
                    }
                }

                // 2) Screentone / ink fill calculation
                float toneInk = 0f;
                if (mode == MangaMode.INK_LINE) {
                    // Crisp adaptive manga ink: pure white paper + stark black ink shadow regions
                    float cutoff = 0.42f;
                    float soft = 0.09f;
                    if (nLum < cutoff - soft) toneInk = 1f;
                    else if (nLum < cutoff + soft) toneInk = (cutoff + soft - nLum) / (2f * soft);
                    else toneInk = 0f;
                } else if (mode == MangaMode.SCREENTONE) {
                    // True 45-degree rotated anti-aliased Ben-Day halftone dot matrix
                    float dark = 1f - nLum;
                    if (dark > 0.88f) {
                        toneInk = 1f;
                    } else if (dark < 0.06f) {
                        toneInk = 0f;
                    } else {
                        float u = (x * COS45 + y * SIN45) * invCell;
                        float v = (-x * SIN45 + y * COS45) * invCell;
                        float du = (u - (float) Math.floor(u)) - 0.5f;
                        float dv = (v - (float) Math.floor(v)) - 0.5f;
                        float dist = (float) Math.sqrt(du * du + dv * dv);
                        float dotR = (float) Math.sqrt(dark) * 0.64f;
                        float aa = 0.095f;
                        if (dist <= dotR - aa) toneInk = 1f;
                        else if (dist < dotR + aa) toneInk = (dotR + aa - dist) / (2f * aa);
                    }
                } else { // CLASSIC_PRINT: authentic 4-tone tankobon manga print
                    if (nLum < 0.19f) {
                        toneInk = 1f;
                    } else if (nLum < 0.46f) {
                        // Diagonal cross-hatch ink screen + subtle dot anchor
                        float d1 = Math.abs((((x + y) % hatchPeriod) / hatchPeriod) - 0.5f);
                        float d2 = Math.abs((((x - y + 4096f) % hatchPeriod) / hatchPeriod) - 0.5f);
                        float lineW = 0.23f + (0.46f - nLum) * 0.35f;
                        boolean onLine = (d1 < lineW) || (nLum < 0.30f && d2 < lineW * 0.72f);
                        toneInk = onLine ? 0.94f : 0.12f;
                    } else if (nLum < 0.75f) {
                        // Fine 45-degree halftone dots for midtones
                        float u = (x * COS45 + y * SIN45) * invCell;
                        float v = (-x * SIN45 + y * COS45) * invCell;
                        float du = (u - (float) Math.floor(u)) - 0.5f;
                        float dv = (v - (float) Math.floor(v)) - 0.5f;
                        float dist = (float) Math.sqrt(du * du + dv * dv);
                        float midDark = (0.75f - nLum) / 0.29f;
                        float dotR = (float) Math.sqrt(midDark) * 0.36f;
                        if (dist <= dotR - 0.08f) toneInk = 0.92f;
                        else if (dist < dotR + 0.08f) toneInk = ((dotR + 0.08f - dist) / 0.16f) * 0.92f;
                    } else {
                        toneInk = 0f;
                    }
                }

                float inkAmt = Math.max(toneInk, edgeInk);
                int r = Math.round(paperR + (inkR - paperR) * inkAmt);
                int g = Math.round(paperG + (inkG - paperG) * inkAmt);
                int b = Math.round(paperB + (inkB - paperB) * inkAmt);
                px[i] = 0xFF000000 | (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(b);
            }
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h);
    }

    private static Bitmap applyTransform(Bitmap src, int rotDeg, boolean flipH, boolean flipV, AspectRatio ar) {
        Bitmap transformed = src;
        if (rotDeg != 0 || flipH || flipV) {
            Matrix m = new Matrix();
            if (flipH || flipV) m.postScale(flipH ? -1f : 1f, flipV ? -1f : 1f);
            if (rotDeg != 0) m.postRotate(rotDeg);
            transformed = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
        }
        if (ar != AspectRatio.FREE && ar.ratio > 0f) {
            int w = transformed.getWidth();
            int h = transformed.getHeight();
            float target = ar.ratio;
            float curr = (float) w / h;
            int cw = w, ch = h, ox = 0, oy = 0;
            if (curr > target) {
                cw = Math.max(1, Math.round(h * target));
                ox = (w - cw) / 2;
            } else {
                ch = Math.max(1, Math.round(w / target));
                oy = (h - ch) / 2;
            }
            if (cw != w || ch != h) {
                Bitmap cropped = Bitmap.createBitmap(transformed, ox, oy, cw, ch);
                if (transformed != src) transformed.recycle();
                transformed = cropped;
            }
        }
        return transformed;
    }

    private static Bitmap decodeSampled(Context ctx, String contentUriStr, String localPath, int origW, int origH, int maxDim) throws IOException {
        int inSample = 1;
        int longest = Math.max(origW, origH);
        while ((longest / inSample) > maxDim * 1.45f) {
            inSample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = inSample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        try (InputStream in = openSourceStream(ctx, contentUriStr, localPath)) {
            if (in == null) return null;
            return BitmapFactory.decodeStream(in, null, opts);
        }
    }

    private static InputStream openSourceStream(Context ctx, String contentUriStr, String localPath) throws IOException {
        if (contentUriStr != null && !contentUriStr.isEmpty()) {
            try {
                InputStream is = ctx.getContentResolver().openInputStream(Uri.parse(contentUriStr));
                if (is != null) return is;
            } catch (Exception ignored) {
            }
        }
        if (localPath != null && !localPath.isEmpty()) {
            File f = new File(localPath);
            if (f.exists()) return new FileInputStream(f);
        }
        return null;
    }

    private static int readExifOrientation(Context ctx, String contentUriStr, String localPath) {
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                try (InputStream in = openSourceStream(ctx, contentUriStr, localPath)) {
                    if (in != null) {
                        ExifInterface exif = new ExifInterface(in);
                        return exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                    }
                }
            } else if (localPath != null && new File(localPath).exists()) {
                ExifInterface exif = new ExifInterface(localPath);
                return exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            }
        } catch (Throwable ignored) {
        }
        return ExifInterface.ORIENTATION_NORMAL;
    }

    private static Bitmap applyExifOrientation(Bitmap src, int orientation) {
        Matrix m = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                m.setScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                m.setRotate(180f);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                m.setRotate(180f);
                m.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                m.setRotate(90f);
                m.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                m.setRotate(90f);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                m.setRotate(-90f);
                m.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                m.setRotate(-90f);
                break;
            default:
                return src;
        }
        return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
    }

    private static Bitmap downscaleIfNeeded(Bitmap src, int maxDim) {
        // Multi-stage progressive 2x halving eliminates aliasing & moire on high-MP photos
        Bitmap cur = src;
        int longest = Math.max(cur.getWidth(), cur.getHeight());
        if (longest <= maxDim) return src;
        while (longest > maxDim * 2) {
            int nw = Math.max(1, cur.getWidth() / 2);
            int nh = Math.max(1, cur.getHeight() / 2);
            Bitmap next = Bitmap.createScaledBitmap(cur, nw, nh, true);
            if (cur != src) cur.recycle();
            cur = next;
            longest = Math.max(cur.getWidth(), cur.getHeight());
        }
        float ratio = (float) maxDim / longest;
        Bitmap finalBmp = Bitmap.createScaledBitmap(
                cur, Math.max(1, Math.round(cur.getWidth() * ratio)),
                Math.max(1, Math.round(cur.getHeight() * ratio)), true);
        if (cur != src) cur.recycle();
        return finalBmp;
    }

    private static void stackBlurInPlace(Bitmap bitmap, int radius) {
        if (radius < 1) return;
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int[] pix = new int[w * h];
        bitmap.getPixels(pix, 0, w, 0, 0, w, h);

        int wm = w - 1;
        int hm = h - 1;
        int wh = w * h;
        int div = radius + radius + 1;

        int[] r = new int[wh];
        int[] g = new int[wh];
        int[] b = new int[wh];
        int rsum, gsum, bsum, x, y, i, p, yp, yi, yw;
        int[] vmin = new int[Math.max(w, h)];

        int divsum = (div + 1) >> 1;
        divsum *= divsum;
        int[] dv = new int[256 * divsum];
        for (i = 0; i < 256 * divsum; i++) {
            dv[i] = i / divsum;
        }

        yw = yi = 0;
        int[][] stack = new int[div][3];
        int stackpointer, stackstart, rbs, routsum, goutsum, boutsum, rinsum, ginsum, binsum;
        int r1 = radius + 1;
        int[] sir;

        for (y = 0; y < h; y++) {
            rinsum = ginsum = binsum = routsum = goutsum = boutsum = rsum = gsum = bsum = 0;
            for (i = -radius; i <= radius; i++) {
                p = pix[yi + Math.min(wm, Math.max(i, 0))];
                sir = stack[i + radius];
                sir[0] = (p & 0xFF0000) >> 16;
                sir[1] = (p & 0x00FF00) >> 8;
                sir[2] = p & 0x0000FF;
                rbs = r1 - Math.abs(i);
                rsum += sir[0] * rbs;
                gsum += sir[1] * rbs;
                bsum += sir[2] * rbs;
                if (i > 0) {
                    rinsum += sir[0];
                    ginsum += sir[1];
                    binsum += sir[2];
                } else {
                    routsum += sir[0];
                    goutsum += sir[1];
                    boutsum += sir[2];
                }
            }
            stackpointer = radius;

            for (x = 0; x < w; x++) {
                r[yi] = dv[rsum];
                g[yi] = dv[gsum];
                b[yi] = dv[bsum];

                rsum -= routsum;
                gsum -= goutsum;
                bsum -= boutsum;

                stackstart = stackpointer - radius + div;
                sir = stack[stackstart % div];

                routsum -= sir[0];
                goutsum -= sir[1];
                boutsum -= sir[2];

                if (y == 0) vmin[x] = Math.min(x + radius + 1, wm);
                p = pix[yw + vmin[x]];
                sir[0] = (p & 0xFF0000) >> 16;
                sir[1] = (p & 0x00FF00) >> 8;
                sir[2] = p & 0x0000FF;

                rinsum += sir[0];
                ginsum += sir[1];
                binsum += sir[2];

                rsum += rinsum;
                gsum += ginsum;
                bsum += binsum;

                stackpointer = (stackpointer + 1) % div;
                sir = stack[stackpointer % div];

                routsum += sir[0];
                goutsum += sir[1];
                boutsum += sir[2];

                rinsum -= sir[0];
                ginsum -= sir[1];
                binsum -= sir[2];

                yi++;
            }
            yw += w;
        }
        for (x = 0; x < w; x++) {
            rinsum = ginsum = binsum = routsum = goutsum = boutsum = rsum = gsum = bsum = 0;
            yp = -radius * w;
            for (i = -radius; i <= radius; i++) {
                yi = Math.max(0, yp) + x;
                sir = stack[i + radius];
                sir[0] = r[yi];
                sir[1] = g[yi];
                sir[2] = b[yi];
                rbs = r1 - Math.abs(i);
                rsum += r[yi] * rbs;
                gsum += g[yi] * rbs;
                bsum += b[yi] * rbs;
                if (i > 0) {
                    rinsum += sir[0];
                    ginsum += sir[1];
                    binsum += sir[2];
                } else {
                    routsum += sir[0];
                    goutsum += sir[1];
                    boutsum += sir[2];
                }
                if (i < hm) yp += w;
            }
            yi = x;
            stackpointer = radius;
            for (y = 0; y < h; y++) {
                pix[yi] = (0xFF000000 & pix[yi]) | (dv[rsum] << 16) | (dv[gsum] << 8) | dv[bsum];

                rsum -= routsum;
                gsum -= goutsum;
                bsum -= boutsum;

                stackstart = stackpointer - radius + div;
                sir = stack[stackstart % div];

                routsum -= sir[0];
                goutsum -= sir[1];
                boutsum -= sir[2];

                if (x == 0) vmin[y] = Math.min(y + r1, hm) * w;
                p = x + vmin[y];
                sir[0] = r[p];
                sir[1] = g[p];
                sir[2] = b[p];

                rinsum += sir[0];
                ginsum += sir[1];
                binsum += sir[2];

                rsum += rinsum;
                gsum += ginsum;
                bsum += binsum;

                stackpointer = (stackpointer + 1) % div;
                sir = stack[stackpointer];

                routsum += sir[0];
                goutsum += sir[1];
                boutsum += sir[2];

                rinsum -= sir[0];
                ginsum -= sir[1];
                binsum -= sir[2];

                yi += w;
            }
        }
        bitmap.setPixels(pix, 0, w, 0, 0, w, h);
    }

    private static int clamp255(int v) {
        return v < 0 ? 0 : Math.min(255, v);
    }

    private static String buildSuffix(EditParams p) {
        if (p.upscaleMode == UpscaleMode.AI_ANIME) {
            return (p.animePro ? " (Anime Pro 6B " : " (Anime Fast ") + p.aiScale + "x)";
        }
        if (p.upscaleMode == UpscaleMode.AI_NORMAL) {
            return (p.normalPro ? " (UltraSharp " : " (AI ") + p.aiScale + "x)";
        }
        if (p.mangaMode != MangaMode.NONE) return " (" + p.mangaMode.label + ")";
        if (p.upscaleMode == UpscaleMode.FAST_2X) return " (2x Studio)";
        if (p.filterPreset != FilterPreset.NONE) return " (" + p.filterPreset.label + ")";
        if (p.blurMode == BlurMode.RADIAL_PORTRAIT) return " (Portrait)";
        if (p.blurMode == BlurMode.FULL) return " (Blur)";
        return " (Edited)";
    }

    private static String stripExt(String name) {
        int d = name.lastIndexOf('.');
        return d > 0 ? name.substring(0, d) : name;
    }

    private static String join(List<String> list, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    private static void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] c = f.listFiles();
            if (c != null) for (File child : c) deleteRec(child);
        }
        try {
            f.delete();
        } catch (Throwable ignored) {
        }
    }

    public static class CancelledException extends Exception {
        public CancelledException() {
            super("Export cancelled");
        }
    }
}
