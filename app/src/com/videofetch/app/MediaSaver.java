package com.videofetch.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

public class MediaSaver {
    public static final String RELATIVE_SUBDIR = "SenseiDown";

    public static class SavedFile {
        public final String displayName;
        public final String contentUri;
        public final String localPath;
        public final String mimeType;
        public final long sizeBytes;

        public SavedFile(String displayName, String contentUri, String localPath, String mimeType, long sizeBytes) {
            this.displayName = displayName;
            this.contentUri = contentUri;
            this.localPath = localPath;
            this.mimeType = mimeType;
            this.sizeBytes = sizeBytes;
        }
    }

    public static SavedFile saveToDownloads(Context ctx, File sourceFile, String desiredName, String mimeType) throws IOException {
        if (sourceFile == null || !sourceFile.exists() || sourceFile.length() == 0) {
            throw new IOException("Downloaded file is empty or missing");
        }
        String safeName = ensureUniqueExtension(desiredName, sourceFile.getName());
        long size = sourceFile.length();

        String folderSetting = AppSettings.getSaveFolder(ctx);
        String envDir = "Movies".equals(folderSetting) ? Environment.DIRECTORY_MOVIES
                : "Music".equals(folderSetting) ? Environment.DIRECTORY_MUSIC
                : Environment.DIRECTORY_DOWNLOADS;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = ctx.getContentResolver();
            Uri collection;
            ContentValues values = new ContentValues();
            if ("Movies".equals(folderSetting) && mimeType.startsWith("video/")) {
                collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, safeName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + RELATIVE_SUBDIR);
                values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            } else if ("Music".equals(folderSetting) && mimeType.startsWith("audio/")) {
                collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, safeName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/" + RELATIVE_SUBDIR);
                values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            } else {
                // MediaStore.Downloads safely accepts video, audio, and images on Android 10-15
                collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
                values.put(MediaStore.Downloads.DISPLAY_NAME, safeName);
                values.put(MediaStore.Downloads.MIME_TYPE, mimeType);
                values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + RELATIVE_SUBDIR);
                values.put(MediaStore.Downloads.IS_PENDING, 1);
                envDir = Environment.DIRECTORY_DOWNLOADS;
            }

            Uri uri = resolver.insert(collection, values);
            if (uri == null) {
                throw new IOException("Unable to create file in " + envDir);
            }
            try (FileInputStream in = new FileInputStream(sourceFile);
                 OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IOException("Unable to open output stream");
                copyStream(in, out);
            } catch (IOException e) {
                resolver.delete(uri, null, null);
                throw e;
            }

            ContentValues doneValues = new ContentValues();
            doneValues.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, doneValues, null, null);

            String approxPath = Environment.getExternalStoragePublicDirectory(envDir)
                    .getAbsolutePath() + "/" + RELATIVE_SUBDIR + "/" + safeName;
            return new SavedFile(safeName, uri.toString(), approxPath, mimeType, size);
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(envDir), RELATIVE_SUBDIR);
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IOException("Cannot create folder: " + dir.getAbsolutePath());
            }
            File dest = uniqueFile(dir, safeName);
            try (FileInputStream in = new FileInputStream(sourceFile);
                 FileOutputStream out = new FileOutputStream(dest)) {
                copyStream(in, out);
            }
            MediaScannerConnection.scanFile(
                    ctx,
                    new String[]{dest.getAbsolutePath()},
                    new String[]{mimeType},
                    null
            );
            return new SavedFile(dest.getName(), Uri.fromFile(dest).toString(), dest.getAbsolutePath(), mimeType, size);
        }
    }

    public static boolean deleteSavedItem(Context ctx, DownloadItem item) {
        boolean deleted = false;
        if (item.contentUri != null && item.contentUri.startsWith("content://")) {
            try {
                int count = ctx.getContentResolver().delete(Uri.parse(item.contentUri), null, null);
                deleted = count > 0;
            } catch (Exception ignored) {
            }
        }
        if (!deleted && item.localPath != null && !item.localPath.isEmpty()) {
            try {
                File f = new File(item.localPath);
                if (f.exists()) {
                    deleted = f.delete();
                }
            } catch (Exception ignored) {
            }
        }
        if (item.thumbPath != null && !item.thumbPath.isEmpty()) {
            try {
                File tf = new File(item.thumbPath);
                if (tf.exists()) tf.delete();
            } catch (Exception ignored) {
            }
        }
        return deleted;
    }

    private static String ensureUniqueExtension(String desiredName, String sourceName) {
        String ext = "";
        int sDot = sourceName.lastIndexOf('.');
        if (sDot >= 0 && sDot < sourceName.length() - 1) {
            ext = sourceName.substring(sDot).toLowerCase();
        }
        String base = desiredName;
        int dDot = desiredName.lastIndexOf('.');
        if (dDot > 0) {
            base = desiredName.substring(0, dDot);
        }
        base = UrlUtils.sanitizeFileName(base, "video_" + System.currentTimeMillis());
        if (ext.isEmpty()) ext = ".mp4";
        return base + ext;
    }

    private static File uniqueFile(File dir, String name) {
        File candidate = new File(dir, name);
        if (!candidate.exists()) return candidate;
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int i = 1; i < 1000; i++) {
            File alt = new File(dir, base + " (" + i + ")" + ext);
            if (!alt.exists()) return alt;
        }
        return new File(dir, base + "_" + System.currentTimeMillis() + ext);
    }

    private static void copyStream(FileInputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        out.flush();
    }
}
