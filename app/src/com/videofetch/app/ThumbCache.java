package com.videofetch.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.util.LruCache;

import java.io.File;
import java.io.FileOutputStream;

public class ThumbCache {
    private static final int MAX_THUMB_DIM = 420;
    private static final LruCache<String, Bitmap> MEM_CACHE = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value != null ? value.getByteCount() : 0;
        }
    };

    public static class LoadedMeta {
        public Bitmap bitmap;
        public String thumbPath;
        public long durationSeconds;
    }

    public static File getThumbDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "thumbs");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static Bitmap getCachedMemory(String id) {
        if (id == null || id.isEmpty()) return null;
        return MEM_CACHE.get(id);
    }

    public static String saveThumbnail(Context ctx, String id, Bitmap src) {
        if (id == null || id.isEmpty() || src == null || src.isRecycled()) return null;
        try {
            Bitmap scaled = scaleDown(src, MAX_THUMB_DIM);
            File out = new File(getThumbDir(ctx), id + ".jpg");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos);
                fos.flush();
            }
            MEM_CACHE.put(id, scaled);
            return out.getAbsolutePath();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static Bitmap loadFromDisk(String id, String thumbPath) {
        if (id == null || id.isEmpty()) return null;
        Bitmap mem = MEM_CACHE.get(id);
        if (mem != null && !mem.isRecycled()) return mem;
        if (thumbPath == null || thumbPath.isEmpty()) return null;
        try {
            File f = new File(thumbPath);
            if (!f.exists() || f.length() == 0) return null;
            Bitmap bmp = BitmapFactory.decodeFile(thumbPath);
            if (bmp != null) {
                MEM_CACHE.put(id, bmp);
            }
            return bmp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static long extractDurationSeconds(Context ctx, DownloadItem item) {
        if (item == null || item.isImage) return 0L;
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            if (item.contentUri != null && !item.contentUri.isEmpty()) {
                mmr.setDataSource(ctx, Uri.parse(item.contentUri));
            } else if (item.localPath != null && new File(item.localPath).exists()) {
                mmr.setDataSource(item.localPath);
            } else {
                return 0L;
            }
            String d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null && !d.isEmpty()) {
                return Long.parseLong(d) / 1000L;
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                mmr.release();
            } catch (Throwable ignored) {
            }
        }
        return 0L;
    }

    public static LoadedMeta loadOrExtract(Context ctx, DownloadItem item) {
        LoadedMeta meta = new LoadedMeta();
        if (item == null) return meta;
        meta.durationSeconds = item.durationSeconds;

        Bitmap existing = loadFromDisk(item.id, item.thumbPath);
        if (existing != null) {
            meta.bitmap = existing;
            meta.thumbPath = item.thumbPath;
            return meta;
        }

        // Also check deterministic path in case thumbPath wasn't recorded yet
        File guess = new File(getThumbDir(ctx), item.id + ".jpg");
        if (guess.exists() && guess.length() > 0) {
            Bitmap bmp = loadFromDisk(item.id, guess.getAbsolutePath());
            if (bmp != null) {
                meta.bitmap = bmp;
                meta.thumbPath = guess.getAbsolutePath();
                return meta;
            }
        }

        if (item.isImage) {
            try {
                Bitmap img = null;
                if (item.contentUri != null && !item.contentUri.isEmpty()) {
                    try (java.io.InputStream in = ctx.getContentResolver().openInputStream(Uri.parse(item.contentUri))) {
                        if (in != null) img = BitmapFactory.decodeStream(in);
                    }
                } else if (item.localPath != null && new File(item.localPath).exists()) {
                    img = BitmapFactory.decodeFile(item.localPath);
                }
                if (img != null) {
                    String savedPath = saveThumbnail(ctx, item.id, img);
                    meta.bitmap = getCachedMemory(item.id);
                    if (meta.bitmap == null) meta.bitmap = img;
                    meta.thumbPath = savedPath;
                }
            } catch (Throwable ignored) {
            }
            return meta;
        }

        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            if (item.contentUri != null && !item.contentUri.isEmpty()) {
                mmr.setDataSource(ctx, Uri.parse(item.contentUri));
            } else if (item.localPath != null && new File(item.localPath).exists()) {
                mmr.setDataSource(item.localPath);
            } else {
                return meta;
            }
            if (meta.durationSeconds <= 0) {
                String d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (d != null && !d.isEmpty()) {
                    try {
                        meta.durationSeconds = Long.parseLong(d) / 1000L;
                    } catch (Exception ignored) {
                    }
                }
            }
            if (!item.isAudio) {
                long timeUs = meta.durationSeconds > 2 ? 1500000L : 500000L;
                Bitmap frame = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (frame == null) {
                    frame = mmr.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                }
                if (frame != null) {
                    String savedPath = saveThumbnail(ctx, item.id, frame);
                    meta.bitmap = getCachedMemory(item.id);
                    if (meta.bitmap == null) meta.bitmap = frame;
                    meta.thumbPath = savedPath;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                mmr.release();
            } catch (Throwable ignored) {
            }
        }
        return meta;
    }

    public static void evict(String id) {
        if (id != null) MEM_CACHE.remove(id);
    }

    private static Bitmap scaleDown(Bitmap src, int maxWidth) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= maxWidth && h <= maxWidth) return src;
        float ratio = w >= h ? ((float) maxWidth / w) : ((float) maxWidth / h);
        int nw = Math.max(1, Math.round(w * ratio));
        int nh = Math.max(1, Math.round(h * ratio));
        return Bitmap.createScaledBitmap(src, nw, nh, true);
    }
}
