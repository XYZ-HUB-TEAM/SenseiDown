package com.videofetch.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class HistoryStore {
    private static final String FILE_NAME = "downloads_history.json";

    private static File storeFile(Context ctx) {
        return new File(ctx.getFilesDir(), FILE_NAME);
    }

    public static synchronized List<DownloadItem> loadAll(Context ctx) {
        List<DownloadItem> list = new ArrayList<>();
        File f = storeFile(ctx);
        if (!f.exists()) return list;
        try (FileInputStream in = new FileInputStream(f);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            String json = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                DownloadItem item = new DownloadItem();
                item.id = o.optString("id", "");
                item.title = o.optString("title", "Video");
                item.fileName = o.optString("fileName", "");
                item.sourceUrl = o.optString("sourceUrl", "");
                item.contentUri = o.optString("contentUri", "");
                item.localPath = o.optString("localPath", "");
                item.mimeType = o.optString("mimeType", "video/mp4");
                item.formatLabel = o.optString("formatLabel", "MP4");
                item.platform = o.optString("platform", "Video");
                item.sizeBytes = o.optLong("sizeBytes", 0L);
                item.timestamp = o.optLong("timestamp", 0L);
                item.isAudio = o.optBoolean("isAudio", false);
                item.isImage = o.optBoolean("isImage", false);
                item.thumbPath = o.optString("thumbPath", "");
                item.durationSeconds = o.optLong("durationSeconds", 0L);
                list.add(item);
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public static synchronized void saveAll(Context ctx, List<DownloadItem> items) {
        try {
            JSONArray arr = new JSONArray();
            for (DownloadItem item : items) {
                JSONObject o = new JSONObject();
                o.put("id", item.id);
                o.put("title", item.title);
                o.put("fileName", item.fileName);
                o.put("sourceUrl", item.sourceUrl);
                o.put("contentUri", item.contentUri);
                o.put("localPath", item.localPath);
                o.put("mimeType", item.mimeType);
                o.put("formatLabel", item.formatLabel);
                o.put("platform", item.platform);
                o.put("sizeBytes", item.sizeBytes);
                o.put("timestamp", item.timestamp);
                o.put("isAudio", item.isAudio);
                o.put("isImage", item.isImage);
                o.put("thumbPath", item.thumbPath != null ? item.thumbPath : "");
                o.put("durationSeconds", item.durationSeconds);
                arr.put(o);
            }
            byte[] data = arr.toString().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream out = new FileOutputStream(storeFile(ctx))) {
                out.write(data);
            }
        } catch (Exception ignored) {
        }
    }

    public static synchronized void addTop(Context ctx, DownloadItem item) {
        List<DownloadItem> items = loadAll(ctx);
        items.add(0, item);
        if (items.size() > 150) {
            items = new ArrayList<>(items.subList(0, 150));
        }
        saveAll(ctx, items);
    }

    public static synchronized void updateMeta(Context ctx, String id, String thumbPath, long durationSeconds) {
        if (id == null || id.isEmpty()) return;
        List<DownloadItem> items = loadAll(ctx);
        boolean changed = false;
        for (DownloadItem item : items) {
            if (id.equals(item.id)) {
                if (thumbPath != null && !thumbPath.isEmpty()) {
                    item.thumbPath = thumbPath;
                    changed = true;
                }
                if (durationSeconds > 0 && item.durationSeconds <= 0) {
                    item.durationSeconds = durationSeconds;
                    changed = true;
                }
                break;
            }
        }
        if (changed) {
            saveAll(ctx, items);
        }
    }

    public static synchronized void removeById(Context ctx, String id) {
        List<DownloadItem> items = loadAll(ctx);
        List<DownloadItem> kept = new ArrayList<>();
        for (DownloadItem item : items) {
            if (!id.equals(item.id)) {
                kept.add(item);
            }
        }
        saveAll(ctx, kept);
    }

    public static synchronized void clearAll(Context ctx) {
        saveAll(ctx, new ArrayList<>());
    }
}
