package com.videofetch.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Compact persistent store for:
 *  - #69 Watch-Later Bookmarks (saved links without downloading yet)
 *  - #49 Link History & Re-Grab (retains original URLs even after Library deletion)
 */
public class LinkVaultStore {
    private static final String PREFS = "sensei_link_vault";
    private static final String KEY_BOOKMARKS = "bookmarks_v1";
    private static final String KEY_HISTORY = "link_history_v1";
    private static final int MAX_BOOKMARKS = 100;
    private static final int MAX_HISTORY = 80;

    public static class Entry {
        public String url;
        public String title;
        public String platform;
        public long timestamp;

        public Entry(String url, String title, String platform, long timestamp) {
            this.url = url != null ? url.trim() : "";
            this.title = title != null && !title.trim().isEmpty() ? title.trim() : this.url;
            this.platform = platform != null && !platform.trim().isEmpty() ? platform.trim() : "Link";
            this.timestamp = timestamp;
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<Entry> loadBookmarks(Context ctx) {
        return loadList(ctx, KEY_BOOKMARKS);
    }

    public static boolean isBookmarked(Context ctx, String url) {
        if (url == null || url.trim().isEmpty()) return false;
        String u = url.trim();
        for (Entry e : loadBookmarks(ctx)) {
            if (u.equals(e.url)) return true;
        }
        return false;
    }

    public static void addBookmark(Context ctx, String url, String title, String platform) {
        upsert(ctx, KEY_BOOKMARKS, url, title, platform, MAX_BOOKMARKS);
    }

    public static void removeBookmark(Context ctx, String url) {
        remove(ctx, KEY_BOOKMARKS, url);
    }

    public static void clearBookmarks(Context ctx) {
        prefs(ctx).edit().putString(KEY_BOOKMARKS, "[]").apply();
    }

    public static List<Entry> loadHistory(Context ctx) {
        return loadList(ctx, KEY_HISTORY);
    }

    public static void recordHistory(Context ctx, String url, String title, String platform) {
        if (url == null || url.trim().isEmpty()) return;
        upsert(ctx, KEY_HISTORY, url, title, platform, MAX_HISTORY);
    }

    public static void removeHistory(Context ctx, String url) {
        remove(ctx, KEY_HISTORY, url);
    }

    public static void clearHistory(Context ctx) {
        prefs(ctx).edit().putString(KEY_HISTORY, "[]").apply();
    }

    private static List<Entry> loadList(Context ctx, String key) {
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(ctx).getString(key, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String u = o.optString("url", "");
                if (u.isEmpty()) continue;
                out.add(new Entry(u, o.optString("title", u), o.optString("platform", "Link"), o.optLong("ts", 0L)));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void saveList(Context ctx, String key, List<Entry> items) {
        JSONArray arr = new JSONArray();
        try {
            for (Entry e : items) {
                JSONObject o = new JSONObject();
                o.put("url", e.url);
                o.put("title", e.title);
                o.put("platform", e.platform);
                o.put("ts", e.timestamp);
                arr.put(o);
            }
        } catch (Throwable ignored) {
        }
        prefs(ctx).edit().putString(key, arr.toString()).apply();
    }

    private static void upsert(Context ctx, String key, String url, String title, String platform, int max) {
        if (url == null || url.trim().isEmpty()) return;
        String cleanUrl = url.trim();
        List<Entry> list = loadList(ctx, key);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (cleanUrl.equals(list.get(i).url)) {
                if ((title == null || title.trim().isEmpty()) && list.get(i).title != null) {
                    title = list.get(i).title;
                }
                list.remove(i);
            }
        }
        list.add(0, new Entry(cleanUrl, title, platform, System.currentTimeMillis()));
        while (list.size() > max) list.remove(list.size() - 1);
        saveList(ctx, key, list);
    }

    private static void remove(Context ctx, String key, String url) {
        if (url == null) return;
        String cleanUrl = url.trim();
        List<Entry> list = loadList(ctx, key);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (cleanUrl.equals(list.get(i).url)) list.remove(i);
        }
        saveList(ctx, key, list);
    }
}
