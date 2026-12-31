package com.videofetch.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Checks GitHub Releases (XYZ-HUB-TEAM/SenseiDown) for newer signed APKs,
 * downloads with live progress + SHA-256 verification, and launches the system installer.
 */
public class AppUpdater {
    public static final String REPO = "XYZ-HUB-TEAM/SenseiDown";
    private static final String LATEST_API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final long MIN_APK_BYTES = 1024L * 1024L;

    public static class ReleaseInfo {
        public String tagName = "";
        public String versionName = "";
        public String title = "";
        public String body = "";
        public String apkUrl = "";
        public String apkName = "SenseiDown.apk";
        public long apkSize = 0L;
        public String apkSha256 = null;
        public String htmlUrl = "https://github.com/" + REPO + "/releases/latest";
    }

    public interface DownloadCallback {
        void onProgress(long gotBytes, long totalBytes);
    }

    public static String getCurrentVersion(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (pi != null && pi.versionName != null) return pi.versionName;
        } catch (Throwable ignored) {
        }
        return "0.0.0";
    }

    public static String normalizeVersion(String raw) {
        if (raw == null) return "0.0.0";
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash > 0) s = s.substring(0, dash);
        int space = s.indexOf(' ');
        if (space > 0) s = s.substring(0, space);
        return s.trim();
    }

    public static boolean isNewerVersion(String remoteRaw, String currentRaw) {
        int[] r = parseParts(normalizeVersion(remoteRaw));
        int[] c = parseParts(normalizeVersion(currentRaw));
        int n = Math.max(r.length, c.length);
        for (int i = 0; i < n; i++) {
            int rv = i < r.length ? r[i] : 0;
            int cv = i < c.length ? c[i] : 0;
            if (rv != cv) return rv > cv;
        }
        return false;
    }

    private static int[] parseParts(String ver) {
        String[] toks = ver.split("\\.");
        int[] out = new int[toks.length];
        for (int i = 0; i < toks.length; i++) {
            String digits = toks[i].replaceAll("[^0-9]", "");
            try {
                out[i] = digits.isEmpty() ? 0 : Integer.parseInt(digits);
            } catch (NumberFormatException ignored) {
                out[i] = 0;
            }
        }
        return out;
    }

    public static ReleaseInfo fetchLatestRelease(Context ctx) throws Exception {
        String cur = getCurrentVersion(ctx);
        HttpURLConnection conn = (HttpURLConnection) new URL(LATEST_API).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "SenseiDown/" + cur);
        try {
            int code = conn.getResponseCode();
            if (code == 404) {
                throw new IOException("No published release found yet.");
            }
            if (code == 403) {
                throw new IOException("GitHub rate limit reached. Try again shortly.");
            }
            if (code < 200 || code >= 300) {
                throw new IOException("GitHub check failed (HTTP " + code + ").");
            }
            String jsonStr = readAllUtf8(conn.getInputStream());
            JSONObject obj = new JSONObject(jsonStr);
            ReleaseInfo info = new ReleaseInfo();
            info.tagName = obj.optString("tag_name", "");
            info.versionName = normalizeVersion(info.tagName);
            info.title = obj.optString("name", info.tagName);
            info.body = obj.optString("body", "").trim();
            info.htmlUrl = obj.optString("html_url", info.htmlUrl);

            JSONArray assets = obj.optJSONArray("assets");
            if (assets != null) {
                JSONObject picked = null;
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.optJSONObject(i);
                    if (a == null) continue;
                    String name = a.optString("name", "");
                    if (name.equalsIgnoreCase("SenseiDown.apk")) {
                        picked = a;
                        break;
                    }
                    if (picked == null && name.toLowerCase().endsWith(".apk")) {
                        picked = a;
                    }
                }
                if (picked != null) {
                    info.apkName = picked.optString("name", "SenseiDown.apk");
                    info.apkUrl = picked.optString("browser_download_url", "");
                    info.apkSize = picked.optLong("size", 0L);
                    String digest = picked.optString("digest", "");
                    if (digest != null && digest.toLowerCase().startsWith("sha256:")) {
                        info.apkSha256 = digest.substring(7).trim().toLowerCase();
                    }
                }
            }
            return info;
        } finally {
            conn.disconnect();
        }
    }

    public static File downloadAndVerifyApk(
            Context ctx,
            ReleaseInfo info,
            AtomicBoolean cancelFlag,
            DownloadCallback cb
    ) throws Exception {
        if (info == null || info.apkUrl == null || info.apkUrl.isEmpty()) {
            throw new IOException("Release has no downloadable APK asset.");
        }
        File dir = new File(ctx.getCacheDir(), "updates");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Cannot create update cache directory.");
        }
        String safeName = info.apkName != null && info.apkName.endsWith(".apk")
                ? info.apkName.replaceAll("[^A-Za-z0-9._-]", "_")
                : "SenseiDown.apk";
        if (!safeName.endsWith(".apk")) safeName = "SenseiDown.apk";
        File dest = new File(dir, safeName);
        File tmp = new File(dir, safeName + ".dl");

        String currentUrl = info.apkUrl;
        HttpURLConnection conn = null;
        try {
            for (int hop = 0; hop < 6; hop++) {
                conn = (HttpURLConnection) new URL(currentUrl).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("User-Agent", "SenseiDown/" + getCurrentVersion(ctx));
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (loc == null || loc.isEmpty()) throw new IOException("Empty redirect.");
                    currentUrl = new URL(new URL(currentUrl), loc).toString();
                    continue;
                }
                if (code < 200 || code >= 300) {
                    throw new IOException("Download failed (HTTP " + code + ").");
                }
                break;
            }
            if (conn == null) throw new IOException("Unable to reach GitHub release CDN.");

            long total = conn.getContentLengthLong();
            if (total <= 0) total = info.apkSize;

            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            long got = 0L;
            long lastNotify = 0L;
            try (InputStream in = new BufferedInputStream(conn.getInputStream(), 64 * 1024);
                 BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(tmp), 64 * 1024)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelFlag != null && cancelFlag.get()) {
                        throw new CancelledException();
                    }
                    out.write(buf, 0, n);
                    sha.update(buf, 0, n);
                    got += n;
                    if (cb != null) {
                        long now = System.currentTimeMillis();
                        if (now - lastNotify > 150) {
                            lastNotify = now;
                            cb.onProgress(got, Math.max(total, got));
                        }
                    }
                }
                out.flush();
            }

            if (got < MIN_APK_BYTES) {
                throw new IOException("Downloaded APK is too small or incomplete.");
            }
            if (info.apkSize > 0 && got != info.apkSize) {
                throw new IOException("Size mismatch (" + got + "/" + info.apkSize + " bytes).");
            }
            if (info.apkSha256 != null && info.apkSha256.length() == 64) {
                String actual = toHex(sha.digest());
                if (!info.apkSha256.equalsIgnoreCase(actual)) {
                    throw new IOException("APK integrity check failed (SHA-256 mismatch).");
                }
            }
            if (dest.exists()) dest.delete();
            if (!tmp.renameTo(dest)) {
                throw new IOException("Failed to finalize update APK.");
            }
            if (cb != null) cb.onProgress(got, got);
            return dest;
        } catch (Exception e) {
            if (tmp.exists()) tmp.delete();
            throw e;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * Launches the Android package installer for `apkFile`.
     * Returns false if Android requires the user to enable "Install unknown apps" first (opens that settings page).
     */
    public static boolean launchInstallOrRequestPermission(Context ctx, File apkFile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.getPackageManager().canRequestPackageInstalls()) {
            Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + ctx.getPackageName()));
            perm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(perm);
            return false;
        }
        Uri apkUri = ApkFileProvider.uriForFile(apkFile);
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(apkUri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(install);
        return true;
    }

    public static String summarizeNotes(String body) {
        if (body == null || body.trim().isEmpty()) {
            return "Performance improvements, refinements, and bug fixes.";
        }
        String s = body.trim().replace("\r\n", "\n");
        if (s.length() > 750) {
            s = s.substring(0, 747) + "…";
        }
        return s;
    }

    private static String readAllUtf8(InputStream in) throws IOException {
        try (InputStream bin = new BufferedInputStream(in, 16 * 1024);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = bin.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xFF));
        }
        return sb.toString();
    }

    public static class CancelledException extends Exception {
    }
}
