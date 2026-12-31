package com.videofetch.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Private Vault storage backed by app-internal files (`getFilesDir()/vault/`).
 * - Files moved into the Vault are invisible to Gallery, Files apps, and the main Library.
 * - Optional 4-digit PIN stored as salted SHA-256 hash (never plaintext).
 * - Always verifies private copy before removing the public original.
 */
public class PrivateVaultStore {
    private static final String PREFS = "sensei_vault_prefs";
    private static final String KEY_PIN_HASH = "pin_hash";
    private static final String KEY_PIN_SALT = "pin_salt";
    private static final String KEY_BIOMETRIC_ENABLED = "biometric_enabled";
    private static final String INDEX_FILE = "vault_index.json";

    private static File vaultDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "vault");
        if (!dir.exists()) {
            dir.mkdirs();
            try {
                new File(dir, ".nomedia").createNewFile();
            } catch (IOException ignored) {
            }
        }
        return dir;
    }

    private static File thumbsDir(Context ctx) {
        File dir = new File(vaultDir(ctx), "thumbs");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static File indexFile(Context ctx) {
        return new File(vaultDir(ctx), INDEX_FILE);
    }

    // ---- PIN Lock (salted SHA-256) ----

    public static boolean isBiometricEnabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_BIOMETRIC_ENABLED, true);
    }

    public static void setBiometricEnabled(Context ctx, boolean enabled) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_BIOMETRIC_ENABLED, enabled)
                .apply();
    }

    public static boolean hasPin(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return sp.contains(KEY_PIN_HASH) && sp.contains(KEY_PIN_SALT);
    }

    public static void setPin(Context ctx, String pin) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP);
        String hashB64 = hashPin(pin, salt);
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PIN_SALT, saltB64)
                .putString(KEY_PIN_HASH, hashB64)
                .apply();
    }

    public static boolean verifyPin(Context ctx, String pin) {
        if (pin == null) return false;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String saltB64 = sp.getString(KEY_PIN_SALT, null);
        String hashB64 = sp.getString(KEY_PIN_HASH, null);
        if (saltB64 == null || hashB64 == null) return true;
        try {
            byte[] salt = Base64.decode(saltB64, Base64.NO_WRAP);
            String candidate = hashPin(pin, salt);
            return MessageDigest.isEqual(
                    hashB64.getBytes(StandardCharsets.UTF_8),
                    candidate.getBytes(StandardCharsets.UTF_8)
            );
        } catch (Throwable t) {
            return false;
        }
    }

    public static void clearPin(Context ctx) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_PIN_SALT)
                .remove(KEY_PIN_HASH)
                .apply();
    }

    private static String hashPin(String pin, byte[] salt) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt);
            md.update(pin.getBytes(StandardCharsets.UTF_8));
            byte[] dig = md.digest();
            return Base64.encodeToString(dig, Base64.NO_WRAP);
        } catch (Throwable t) {
            return "";
        }
    }

    // ---- Vault Metadata ----

    public static synchronized List<DownloadItem> loadAll(Context ctx) {
        List<DownloadItem> list = new ArrayList<>();
        File f = indexFile(ctx);
        if (!f.exists()) return list;
        try (FileInputStream in = new FileInputStream(f);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            JSONArray arr = new JSONArray(new String(bos.toByteArray(), StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String lp = o.optString("localPath", "");
                if (lp.isEmpty() || !new File(lp).exists()) continue;
                DownloadItem it = new DownloadItem();
                it.id = o.optString("id", "");
                it.title = o.optString("title", "Private media");
                it.fileName = o.optString("fileName", "media");
                it.sourceUrl = o.optString("sourceUrl", "");
                it.localPath = lp;
                it.contentUri = Uri.fromFile(new File(lp)).toString();
                it.mimeType = o.optString("mimeType", "video/mp4");
                it.formatLabel = o.optString("formatLabel", "Private");
                it.platform = o.optString("platform", "Vault");
                it.sizeBytes = new File(lp).length();
                it.timestamp = o.optLong("timestamp", 0L);
                it.isAudio = o.optBoolean("isAudio", false);
                it.isImage = o.optBoolean("isImage", false);
                it.thumbPath = o.optString("thumbPath", "");
                it.durationSeconds = o.optLong("durationSeconds", 0L);
                list.add(it);
            }
        } catch (Throwable ignored) {
        }
        return list;
    }

    private static synchronized void saveAll(Context ctx, List<DownloadItem> items) {
        try {
            JSONArray arr = new JSONArray();
            for (DownloadItem it : items) {
                JSONObject o = new JSONObject();
                o.put("id", it.id);
                o.put("title", it.title);
                o.put("fileName", it.fileName);
                o.put("sourceUrl", it.sourceUrl != null ? it.sourceUrl : "");
                o.put("localPath", it.localPath);
                o.put("mimeType", it.mimeType);
                o.put("formatLabel", it.formatLabel);
                o.put("platform", it.platform);
                o.put("sizeBytes", it.sizeBytes);
                o.put("timestamp", it.timestamp);
                o.put("isAudio", it.isAudio);
                o.put("isImage", it.isImage);
                o.put("thumbPath", it.thumbPath != null ? it.thumbPath : "");
                o.put("durationSeconds", it.durationSeconds);
                arr.put(o);
            }
            try (FileOutputStream out = new FileOutputStream(indexFile(ctx))) {
                out.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }

    public static long getTotalSizeBytes(List<DownloadItem> items) {
        long sum = 0L;
        if (items != null) {
            for (DownloadItem it : items) sum += Math.max(0L, it.sizeBytes);
        }
        return sum;
    }

    // ---- Real Private Move / Import / Restore / Delete ----

    public static DownloadItem moveFromLibrary(Context ctx, DownloadItem src) throws IOException {
        if (src == null) throw new IOException("Invalid item");
        String vid = "v_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String ext = extractExt(src.fileName, src.mimeType);
        File dst = new File(vaultDir(ctx), vid + ext);

        boolean copied = false;
        if (src.contentUri != null && src.contentUri.startsWith("content://")) {
            try (InputStream in = ctx.getContentResolver().openInputStream(Uri.parse(src.contentUri));
                 FileOutputStream out = new FileOutputStream(dst)) {
                if (in != null) {
                    copyStream(in, out);
                    copied = dst.exists() && dst.length() > 0;
                }
            } catch (Throwable ignored) {
            }
        }
        if (!copied && src.localPath != null && new File(src.localPath).exists()) {
            try (FileInputStream in = new FileInputStream(new File(src.localPath));
                 FileOutputStream out = new FileOutputStream(dst)) {
                copyStream(in, out);
                copied = dst.exists() && dst.length() > 0;
            }
        }
        if (!copied) {
            if (dst.exists()) dst.delete();
            throw new IOException("Could not copy file into vault");
        }

        // Copy thumbnail privately before removing original
        String privThumb = "";
        if (src.thumbPath != null && !src.thumbPath.isEmpty()) {
            File st = new File(src.thumbPath);
            if (st.exists()) {
                File dt = new File(thumbsDir(ctx), vid + ".jpg");
                try (FileInputStream in = new FileInputStream(st);
                     FileOutputStream out = new FileOutputStream(dt)) {
                    copyStream(in, out);
                    privThumb = dt.getAbsolutePath();
                } catch (Throwable ignored) {
                }
            }
        }

        DownloadItem vItem = new DownloadItem();
        vItem.id = vid;
        vItem.title = src.title != null && !src.title.isEmpty() ? src.title : "Private media";
        vItem.fileName = src.fileName != null && !src.fileName.isEmpty() ? src.fileName : (vid + ext);
        vItem.sourceUrl = src.sourceUrl;
        vItem.localPath = dst.getAbsolutePath();
        vItem.contentUri = Uri.fromFile(dst).toString();
        vItem.mimeType = src.mimeType != null && !src.mimeType.isEmpty() ? src.mimeType : "video/mp4";
        vItem.formatLabel = src.formatLabel != null && !src.formatLabel.isEmpty() ? src.formatLabel : "Private";
        vItem.platform = src.platform != null && !src.platform.isEmpty() ? src.platform : "Vault";
        vItem.sizeBytes = dst.length();
        vItem.timestamp = System.currentTimeMillis();
        vItem.isAudio = src.isAudio;
        vItem.isImage = src.isImage;
        vItem.thumbPath = privThumb;
        vItem.durationSeconds = src.durationSeconds;

        if (vItem.thumbPath.isEmpty()) {
            vItem.thumbPath = generatePrivateThumb(dst, vid, vItem.isImage, vItem.isAudio, ctx);
        }

        List<DownloadItem> list = loadAll(ctx);
        list.add(0, vItem);
        saveAll(ctx, list);

        // Verified private copy saved -> remove public copy from Phone & Library
        MediaSaver.deleteSavedItem(ctx, src);
        ThumbCache.evict(src.id);
        HistoryStore.removeById(ctx, src.id);
        return vItem;
    }

    public static DownloadItem importFromUri(Context ctx, Uri uri) throws IOException {
        if (uri == null) throw new IOException("No file chosen");
        String vid = "v_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String name = resolveDisplayName(ctx, uri);
        String mime = ctx.getContentResolver().getType(uri);
        if (mime == null || mime.isEmpty()) {
            boolean isAud = UrlUtils.isAudioFile(name);
            mime = UrlUtils.guessMimeType(name, isAud);
        }
        String ext = extractExt(name, mime);
        File dst = new File(vaultDir(ctx), vid + ext);

        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(dst)) {
            if (in == null) throw new IOException("Cannot read selected file");
            copyStream(in, out);
        }
        if (!dst.exists() || dst.length() == 0) {
            if (dst.exists()) dst.delete();
            throw new IOException("Imported file is empty");
        }

        boolean isImg = mime.startsWith("image/");
        boolean isAud = mime.startsWith("audio/");

        DownloadItem vItem = new DownloadItem();
        vItem.id = vid;
        int dot = name.lastIndexOf('.');
        vItem.title = dot > 0 ? name.substring(0, dot) : name;
        vItem.fileName = name;
        vItem.sourceUrl = "";
        vItem.localPath = dst.getAbsolutePath();
        vItem.contentUri = Uri.fromFile(dst).toString();
        vItem.mimeType = mime;
        vItem.formatLabel = isImg ? "Image" : isAud ? "Audio" : "Video";
        vItem.platform = "Imported";
        vItem.sizeBytes = dst.length();
        vItem.timestamp = System.currentTimeMillis();
        vItem.isAudio = isAud;
        vItem.isImage = isImg;
        vItem.durationSeconds = (isImg) ? 0L : extractDurationSec(dst);
        vItem.thumbPath = generatePrivateThumb(dst, vid, isImg, isAud, ctx);

        List<DownloadItem> list = loadAll(ctx);
        list.add(0, vItem);
        saveAll(ctx, list);
        return vItem;
    }

    public static DownloadItem restoreToLibrary(Context ctx, DownloadItem vItem) throws IOException {
        if (vItem == null || vItem.localPath == null) throw new IOException("Invalid vault item");
        File src = new File(vItem.localPath);
        if (!src.exists() || src.length() == 0) throw new IOException("Private file missing");

        MediaSaver.SavedFile saved = MediaSaver.saveToDownloads(ctx, src, vItem.fileName, vItem.mimeType);
        DownloadItem pub = new DownloadItem();
        pub.id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        pub.title = vItem.title;
        pub.fileName = saved.displayName;
        pub.sourceUrl = vItem.sourceUrl != null ? vItem.sourceUrl : "";
        pub.contentUri = saved.contentUri;
        pub.localPath = saved.localPath;
        pub.mimeType = saved.mimeType;
        pub.formatLabel = vItem.formatLabel;
        pub.platform = "Restored".equals(vItem.platform) ? vItem.platform : vItem.platform;
        pub.sizeBytes = saved.sizeBytes;
        pub.timestamp = System.currentTimeMillis();
        pub.isAudio = vItem.isAudio;
        pub.isImage = vItem.isImage;
        pub.durationSeconds = vItem.durationSeconds;

        if (vItem.thumbPath != null && new File(vItem.thumbPath).exists()) {
            Bitmap bmp = BitmapFactory.decodeFile(vItem.thumbPath);
            if (bmp != null) {
                pub.thumbPath = ThumbCache.saveThumbnail(ctx, pub.id, bmp);
            }
        }
        HistoryStore.addTop(ctx, pub);
        deleteForever(ctx, vItem.id);
        return pub;
    }

    public static synchronized boolean deleteForever(Context ctx, String id) {
        if (id == null) return false;
        List<DownloadItem> list = loadAll(ctx);
        DownloadItem removed = null;
        for (int i = 0; i < list.size(); i++) {
            if (id.equals(list.get(i).id)) {
                removed = list.remove(i);
                break;
            }
        }
        if (removed != null) {
            saveAll(ctx, list);
            try {
                if (removed.localPath != null) new File(removed.localPath).delete();
            } catch (Throwable ignored) {
            }
            try {
                if (removed.thumbPath != null && !removed.thumbPath.isEmpty()) new File(removed.thumbPath).delete();
            } catch (Throwable ignored) {
            }
            return true;
        }
        return false;
    }

    private static String generatePrivateThumb(File media, String vid, boolean isImage, boolean isAudio, Context ctx) {
        if (isAudio) return "";
        Bitmap bmp = null;
        try {
            if (isImage) {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = 2;
                bmp = BitmapFactory.decodeFile(media.getAbsolutePath(), opts);
            } else {
                MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                try {
                    mmr.setDataSource(media.getAbsolutePath());
                    bmp = mmr.getFrameAtTime(600_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                } finally {
                    try { mmr.release(); } catch (Throwable ignored) {}
                }
            }
            if (bmp != null) {
                File out = new File(thumbsDir(ctx), vid + ".jpg");
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, fos);
                    fos.flush();
                }
                return out.getAbsolutePath();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static long extractDurationSec(File f) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(f.getAbsolutePath());
            String d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) return Long.parseLong(d) / 1000L;
        } catch (Throwable ignored) {
        } finally {
            try { mmr.release(); } catch (Throwable ignored) {}
        }
        return 0L;
    }

    private static String resolveDisplayName(Context ctx, Uri uri) {
        try (Cursor c = ctx.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.trim().isEmpty()) return n.trim();
            }
        } catch (Throwable ignored) {
        }
        String seg = uri.getLastPathSegment();
        return (seg != null && !seg.isEmpty()) ? seg : ("private_" + System.currentTimeMillis() + ".mp4");
    }

    private static String extractExt(String fileName, String mime) {
        if (fileName != null) {
            int dot = fileName.lastIndexOf('.');
            if (dot >= 0 && dot < fileName.length() - 1) {
                String ext = fileName.substring(dot).toLowerCase(Locale.US);
                if (ext.length() <= 6) return ext;
            }
        }
        if (mime != null) {
            if (mime.startsWith("image/png")) return ".png";
            if (mime.startsWith("image/webp")) return ".webp";
            if (mime.startsWith("image/")) return ".jpg";
            if (mime.contains("mpeg")) return ".mp3";
            if (mime.startsWith("audio/")) return ".m4a";
        }
        return ".mp4";
    }

    private static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[128 * 1024];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        out.flush();
    }
}
