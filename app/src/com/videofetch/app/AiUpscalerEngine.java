package com.videofetch.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Offline Neural Super-Resolution engine powered by bundled ARM64 Tencent NCNN (Vulkan GPU + CPU fallback).
 * Supports:
 *  - Normal Fast: Real-ESRGAN general-x4v3 (built-in, 2x supersampled or 4x direct)
 *  - Normal Pro (UltraSharp): 4x-UltraSharp FP16 (23-block RRDB, download-once w/ SHA-256, Realism Blend)
 *  - Anime Fast: realesr-animevideov3-x2 / x4 (built-in)
 *  - Anime Pro (6B): RealESRGAN_x4plus_anime_6B (built-in 268-layer RRDB, 2x supersampled or 4x direct)
 */
public class AiUpscalerEngine {
    private static final int SISR_MAGIC = 0x52534953; // "SISR"
    // Stability-tuned power-of-2 / 64-aligned padded tiles (tile + 2*pad = 256 or 192)
    // with generous receptive-field padding to eliminate Vulkan banding & tile seams.
    private static final int FAST_TILE = 236;       // + 2*10 = 256
    private static final int FAST_PAD = 10;
    private static final int PRO_6B_TILE = 232;     // + 2*12 = 256
    private static final int PRO_6B_PAD = 12;
    private static final int ULTRASHARP_TILE = 168; // + 2*12 = 192
    private static final int ULTRASHARP_PAD = 12;

    private static final String US_BASE = "https://huggingface.co/tumuyan2/realsr-models/resolve/main/models-ESRGAN-UltraSharp-fp16";
    private static final String US_PARAM_SHA256 = "0332002123306541c803cd675280eee7f9cdd96f0804a47129f86ebbf9ed4174";
    private static final String US_BIN_SHA256 = "713ce69a8642b1907cc24da7573560dcc933faf0c74e48ab0b3b379245618701";
    private static final long US_BIN_EXPECTED_BYTES = 33424520L;

    private static volatile Process activeProc = null;

    public interface TileCallback {
        void onTile(String backend, int done, int total);
    }

    public interface DownloadCallback {
        void onProgress(long downloadedBytes, long totalBytes, String status);
    }

    public static boolean isNormalProInstalled(Context ctx) {
        File dir = new File(ctx.getNoBackupFilesDir(), "sr_models");
        File p = new File(dir, "ultrasharp_x4.param");
        File b = new File(dir, "ultrasharp_x4.bin");
        return p.exists() && p.length() > 100000 && b.exists() && b.length() == US_BIN_EXPECTED_BYTES;
    }

    public static void downloadNormalPro(Context ctx, AtomicBoolean cancelFlag, DownloadCallback cb) throws Exception {
        File dir = new File(ctx.getNoBackupFilesDir(), "sr_models");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Cannot create AI model directory.");
        }
        File paramDest = new File(dir, "ultrasharp_x4.param");
        File binDest = new File(dir, "ultrasharp_x4.bin");

        cb.onProgress(0, US_BIN_EXPECTED_BYTES, "Downloading 4x-UltraSharp config...");
        downloadAndVerify(US_BASE + "/x4.param", paramDest, US_PARAM_SHA256, 0, cancelFlag, null);
        downloadAndVerify(US_BASE + "/x4.bin", binDest, US_BIN_SHA256, US_BIN_EXPECTED_BYTES, cancelFlag,
                (got, tot) -> cb.onProgress(got, Math.max(tot, US_BIN_EXPECTED_BYTES), "Downloading 4x-UltraSharp..."));
        cb.onProgress(US_BIN_EXPECTED_BYTES, US_BIN_EXPECTED_BYTES, "4x-UltraSharp ready!");
    }

    private interface BytesListener {
        void onBytes(long got, long total);
    }

    private static void downloadAndVerify(
            String urlStr, File dest, String expectedSha256, long expectedSize,
            AtomicBoolean cancelFlag, BytesListener listener
    ) throws Exception {
        File tmp = new File(dest.getParentFile(), dest.getName() + ".dl");
        String currentUrl = urlStr;
        HttpURLConnection conn = null;
        try {
            // Follow Hugging Face CDN redirects cleanly
            for (int hop = 0; hop < 6; hop++) {
                conn = (HttpURLConnection) new URL(currentUrl).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("User-Agent", "SenseiDown/9.6");
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (loc == null || loc.isEmpty()) throw new IOException("Empty redirect.");
                    currentUrl = new URL(new URL(currentUrl), loc).toString();
                    continue;
                }
                if (code < 200 || code >= 300) {
                    throw new IOException("Download failed (HTTP " + code + ")");
                }
                break;
            }
            if (conn == null) throw new IOException("Unable to connect.");

            long total = conn.getContentLengthLong();
            if (total <= 0) total = expectedSize;
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            long got = 0L;
            long lastNotify = 0L;

            try (InputStream in = new BufferedInputStream(conn.getInputStream(), 64 * 1024);
                 BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(tmp), 64 * 1024)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelFlag != null && cancelFlag.get()) {
                        throw new ImageStudioEngine.CancelledException();
                    }
                    out.write(buf, 0, n);
                    sha.update(buf, 0, n);
                    got += n;
                    if (listener != null) {
                        long now = System.currentTimeMillis();
                        if (now - lastNotify > 150) {
                            lastNotify = now;
                            listener.onBytes(got, total);
                        }
                    }
                }
                out.flush();
            }

            if (expectedSize > 0 && got != expectedSize) {
                throw new IOException("Incomplete download (" + got + "/" + expectedSize + " bytes).");
            }
            String hex = toHex(sha.digest());
            if (!expectedSha256.equalsIgnoreCase(hex)) {
                throw new IOException("Model integrity check failed (SHA-256 mismatch).");
            }
            if (dest.exists()) dest.delete();
            if (!tmp.renameTo(dest)) {
                throw new IOException("Failed to save " + dest.getName());
            }
        } catch (Exception e) {
            if (tmp.exists()) tmp.delete();
            throw e;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xFF));
        }
        return sb.toString();
    }

    public static void cancelActive() {
        Process p = activeProc;
        if (p != null) {
            try {
                p.destroyForcibly();
            } catch (Throwable ignored) {
            }
        }
    }

    private static File ensureRuntimeDir(Context ctx) throws IOException {
        File dir = new File(ctx.getNoBackupFilesDir(), "sr_runtime");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Cannot create AI runtime directory.");
        }
        extractRawIfMissing(ctx, R.raw.sr_libcxx, new File(dir, "libc++_shared.so"));
        return dir;
    }

    private static File ensureShaderCacheDir(Context ctx) {
        File dir = new File(ctx.getNoBackupFilesDir(), "sr_cache");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private static File[] ensureModelPair(Context ctx, boolean isAnime, boolean usePro, int modelScale) throws IOException {
        File dir = new File(ctx.getNoBackupFilesDir(), "sr_models");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Cannot create AI model directory.");
        }
        if (!isAnime && usePro) {
            File paramFile = new File(dir, "ultrasharp_x4.param");
            File binFile = new File(dir, "ultrasharp_x4.bin");
            if (!paramFile.exists() || !binFile.exists() || binFile.length() != US_BIN_EXPECTED_BYTES) {
                throw new IOException("4x-UltraSharp model is not downloaded yet.");
            }
            return new File[]{paramFile, binFile};
        }
        int paramRes, binRes;
        String baseName;
        if (isAnime) {
            if (usePro) {
                baseName = "anime6b_x4";
                paramRes = R.raw.sr_anime6b_param;
                binRes = R.raw.sr_anime6b_bin;
            } else if (modelScale == 2) {
                baseName = "anime_x2";
                paramRes = R.raw.sr_anime_x2_param;
                binRes = R.raw.sr_anime_x2_bin;
            } else {
                baseName = "anime_x4";
                paramRes = R.raw.sr_anime_x4_param;
                binRes = R.raw.sr_anime_x4_bin;
            }
        } else {
            baseName = "normal_x4";
            paramRes = R.raw.sr_normal_x4_param;
            binRes = R.raw.sr_normal_x4_bin;
        }
        File paramFile = new File(dir, baseName + ".param");
        File binFile = new File(dir, baseName + ".bin");
        extractRawIfMissing(ctx, paramRes, paramFile);
        extractRawIfMissing(ctx, binRes, binFile);
        return new File[]{paramFile, binFile};
    }

    private static void extractRawIfMissing(Context ctx, int rawResId, File dest) throws IOException {
        if (dest.exists() && dest.length() > 1024) {
            return;
        }
        File tmp = new File(dest.getParentFile(), dest.getName() + ".tmp");
        try (InputStream in = ctx.getResources().openRawResource(rawResId);
             BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(tmp), 64 * 1024)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            out.flush();
        } catch (IOException e) {
            if (tmp.exists()) tmp.delete();
            throw e;
        }
        if (dest.exists()) dest.delete();
        if (!tmp.renameTo(dest)) {
            throw new IOException("Failed to finalize " + dest.getName());
        }
    }

    /**
     * Runs real tiled NCNN super-resolution on `src`.
     * Note: Normal 2x & Anime Pro (6B) 2x run 4x AI reconstruction, then cleanly downsample 2x for ultra-crisp edges!
     */
    public static Bitmap upscale(
            Context ctx,
            Bitmap src,
            boolean isAnime,
            boolean usePro,
            int targetScale,
            File workDir,
            AtomicBoolean cancelFlag,
            TileCallback cb
    ) throws Exception {
        File bin = new File(ctx.getApplicationInfo().nativeLibraryDir, "libsenseisr.so");
        if (!bin.exists()) {
            throw new IOException("AI upscaler binary missing from APK.");
        }
        File runtimeDir = ensureRuntimeDir(ctx);
        File cacheDir = ensureShaderCacheDir(ctx);
        int modelScale = (isAnime && !usePro && targetScale == 2) ? 2 : 4;
        int tileSize = !usePro ? FAST_TILE : (isAnime ? PRO_6B_TILE : ULTRASHARP_TILE);
        int pad = !usePro ? FAST_PAD : (isAnime ? PRO_6B_PAD : ULTRASHARP_PAD);
        File[] pair = ensureModelPair(ctx, isAnime, usePro, modelScale);

        File inRgb = new File(workDir, "sr_in.rgb");
        File outRgb = new File(workDir, "sr_out.rgb");
        writeSisrRgb(src, inRgb);

        List<String> cmd = new ArrayList<>();
        cmd.add(bin.getAbsolutePath());
        cmd.add(pair[0].getAbsolutePath());
        cmd.add(pair[1].getAbsolutePath());
        cmd.add(String.valueOf(modelScale));
        cmd.add(String.valueOf(tileSize));
        cmd.add(String.valueOf(pad));
        cmd.add(inRgb.getAbsolutePath());
        cmd.add(outRgb.getAbsolutePath());
        cmd.add("auto");
        if (cacheDir.exists()) {
            cmd.add(cacheDir.getAbsolutePath());
        }

        ProcessBuilder pb = new ProcessBuilder(cmd);
        // Isolate NDK r30 libc++_shared.so away from Python/FFmpeg's older libc++_shared.so
        pb.environment().put("LD_LIBRARY_PATH", runtimeDir.getAbsolutePath());
        Process proc = pb.start();
        activeProc = proc;

        final StringBuilder err = new StringBuilder();
        Thread errThread = new Thread(() -> {
            try (BufferedReader er = new BufferedReader(new InputStreamReader(proc.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = er.readLine()) != null) {
                    if (err.length() > 1200) err.delete(0, 600);
                    err.append(line).append('\n');
                }
            } catch (Throwable ignored) {
            }
        });
        errThread.setDaemon(true);
        errThread.start();

        String backend = "GPU";
        try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (cancelFlag.get()) {
                    proc.destroyForcibly();
                    throw new ImageStudioEngine.CancelledException();
                }
                if (line.startsWith("BACKEND ")) {
                    String b = line.substring(8).trim();
                    backend = "vulkan".equalsIgnoreCase(b) ? "Vulkan GPU" : "CPU NEON";
                    cb.onTile(backend, 0, 1);
                } else if (line.startsWith("TILE ")) {
                    String rest = line.substring(5).trim();
                    int slash = rest.indexOf('/');
                    if (slash > 0) {
                        try {
                            int d = Integer.parseInt(rest.substring(0, slash).trim());
                            int tot = Integer.parseInt(rest.substring(slash + 1).trim());
                            cb.onTile(backend, d, Math.max(1, tot));
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        } finally {
            activeProc = null;
        }

        int exit = proc.waitFor();
        try {
            errThread.join(400);
        } catch (InterruptedException ignored) {
        }
        inRgb.delete();
        if (cancelFlag.get()) {
            outRgb.delete();
            throw new ImageStudioEngine.CancelledException();
        }
        if (exit != 0 || !outRgb.exists() || outRgb.length() < 12) {
            String detail = err.toString().trim();
            if (detail.length() > 300) detail = detail.substring(detail.length() - 300);
            throw new IOException("AI upscaler failed (code " + exit + ")" + (detail.isEmpty() ? "" : ": " + detail));
        }

        Bitmap upscaled = readSisrRgb(outRgb);
        outRgb.delete();

        // For Normal 2x & Anime Pro (6B) 2x, 4x AI -> 2x clean downsample yields ultra-crisp antialiased output
        if (modelScale == 4 && targetScale == 2) {
            int tw = src.getWidth() * 2;
            int th = src.getHeight() * 2;
            Bitmap half = Bitmap.createScaledBitmap(upscaled, tw, th, true);
            if (half != upscaled) upscaled.recycle();
            upscaled = half;
        }

        // Subtle Realism Blend on AI Normal (88% AI + 12% clean scaled original) keeps skin & textures natural
        if (!isAnime) {
            int tw = upscaled.getWidth();
            int th = upscaled.getHeight();
            Bitmap blended = Bitmap.createScaledBitmap(src, tw, th, true);
            if (blended == src) blended = src.copy(Bitmap.Config.ARGB_8888, true);
            else if (!blended.isMutable()) {
                Bitmap mut = blended.copy(Bitmap.Config.ARGB_8888, true);
                blended.recycle();
                blended = mut;
            }
            Canvas c = new Canvas(blended);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            p.setAlpha(224); // 88% AI detail + 12% authentic optical texture
            c.drawBitmap(upscaled, 0f, 0f, p);
            upscaled.recycle();
            return blended;
        }
        return upscaled;
    }

    private static void writeSisrRgb(Bitmap bmp, File outFile) throws IOException {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[] row = new int[w];
        byte[] rgb = new byte[w * 3];
        ByteBuffer hdr = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
        hdr.putInt(SISR_MAGIC).putInt(w).putInt(h);
        try (BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), 256 * 1024)) {
            out.write(hdr.array());
            for (int y = 0; y < h; y++) {
                bmp.getPixels(row, 0, w, 0, y, w, 1);
                for (int x = 0; x < w; x++) {
                    int c = row[x];
                    int o = x * 3;
                    rgb[o] = (byte) ((c >> 16) & 0xFF);
                    rgb[o + 1] = (byte) ((c >> 8) & 0xFF);
                    rgb[o + 2] = (byte) (c & 0xFF);
                }
                out.write(rgb);
            }
            out.flush();
        }
    }

    private static Bitmap readSisrRgb(File inFile) throws IOException {
        try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(inFile), 256 * 1024)) {
            byte[] hb = new byte[12];
            readFully(in, hb);
            ByteBuffer bb = ByteBuffer.wrap(hb).order(ByteOrder.LITTLE_ENDIAN);
            int magic = bb.getInt();
            int w = bb.getInt();
            int h = bb.getInt();
            if (magic != SISR_MAGIC || w <= 0 || h <= 0 || w > 8192 || h > 8192) {
                throw new IOException("Corrupted AI output header.");
            }
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            int[] row = new int[w];
            byte[] rgb = new byte[w * 3];
            for (int y = 0; y < h; y++) {
                readFully(in, rgb);
                for (int x = 0; x < w; x++) {
                    int o = x * 3;
                    row[x] = 0xFF000000 | ((rgb[o] & 0xFF) << 16) | ((rgb[o + 1] & 0xFF) << 8) | (rgb[o + 2] & 0xFF);
                }
                bmp.setPixels(row, 0, w, 0, y, w, 1);
            }
            return bmp;
        }
    }

    private static void readFully(InputStream in, byte[] dst) throws IOException {
        int off = 0;
        while (off < dst.length) {
            int r = in.read(dst, off, dst.length - off);
            if (r < 0) throw new IOException("Truncated AI output stream.");
            off += r;
        }
    }
}
