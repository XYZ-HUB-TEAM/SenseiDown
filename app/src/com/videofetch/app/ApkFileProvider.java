package com.videofetch.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * Minimal read-only ContentProvider serving downloaded update APKs from cache/updates/
 * without requiring AndroidX FileProvider.
 */
public class ApkFileProvider extends ContentProvider {
    public static final String AUTHORITY = "com.videofetch.app.apkprovider";
    private static final String MIME_APK = "application/vnd.android.package-archive";

    public static Uri uriForFile(File file) {
        return Uri.parse("content://" + AUTHORITY + "/" + Uri.encode(file.getName()));
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    private File resolveSafeApk(Uri uri) throws FileNotFoundException {
        if (getContext() == null || uri == null) {
            throw new FileNotFoundException("Invalid APK URI");
        }
        String seg = uri.getLastPathSegment();
        if (seg == null || seg.isEmpty() || seg.contains("/") || seg.contains("\\") || seg.contains("..") || !seg.endsWith(".apk")) {
            throw new FileNotFoundException("Disallowed APK path");
        }
        File dir = new File(getContext().getCacheDir(), "updates");
        File file = new File(dir, seg);
        try {
            String dirCanon = dir.getCanonicalPath() + File.separator;
            String fileCanon = file.getCanonicalPath();
            if (!fileCanon.startsWith(dirCanon) || !file.isFile()) {
                throw new FileNotFoundException("APK not found");
            }
        } catch (IOException e) {
            throw new FileNotFoundException("APK path error");
        }
        return file;
    }

    @Override
    public String getType(Uri uri) {
        return MIME_APK;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && (mode.contains("w") || mode.contains("t"))) {
            throw new SecurityException("Read-only provider");
        }
        File apk = resolveSafeApk(uri);
        return ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File apk;
        try {
            apk = resolveSafeApk(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = apk.getName();
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = apk.length();
            } else {
                row[i] = null;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }
}
