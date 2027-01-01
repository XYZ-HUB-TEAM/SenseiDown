package com.videofetch.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;

import java.io.File;

public class AppSettings {
    private static final String PREFS = "sensei_down_prefs";
    private static final String KEY_SAVE_FOLDER = "save_folder";      // Download | Movies | Music
    private static final String KEY_WIFI_ONLY = "wifi_only";
    private static final String KEY_AUTO_PASTE = "auto_paste";
    private static final String KEY_SKIP_SPLASH = "skip_splash";
    private static final String KEY_MP3_BITRATE = "mp3_bitrate";      // 128 | 192 | 320
    private static final String KEY_SNOW_BG = "snow_bg";
    private static final String KEY_PARTICLE_STYLE = "particle_style"; // snow | embers | stars | rain
    private static final String KEY_PARTICLE_DENSITY = "particle_density"; // 25..150 (default 100)
    private static final String KEY_ACCENT_THEME = "accent_theme"; // silver | cyan | emerald | crimson | amber | sakura
    private static final String KEY_LITE_MODE = "lite_mode";
    private static final String KEY_CACHED_CHANGELOG_TAG = "cached_changelog_tag";
    private static final String KEY_CACHED_CHANGELOG_BODY = "cached_changelog_body";
    private static final String KEY_LAST_UPDATE_CHECK = "last_update_check_ms";
    private static final String KEY_DISMISSED_UPDATE_VER = "dismissed_update_ver";
    private static final String KEY_APP_ICON = "app_icon_variant"; // default | silver | crimson | cyan
    private static final String KEY_HAPTICS_ENABLED = "haptics_enabled";
    private static final String KEY_UI_SOUNDS_ENABLED = "ui_sounds_enabled";

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String getSaveFolder(Context ctx) {
        String v = prefs(ctx).getString(KEY_SAVE_FOLDER, "Download");
        if ("Movies".equals(v) || "Music".equals(v)) return v;
        return "Download";
    }

    public static void setSaveFolder(Context ctx, String folder) {
        prefs(ctx).edit().putString(KEY_SAVE_FOLDER, folder).apply();
    }

    public static String getSaveFolderDisplay(Context ctx) {
        return getSaveFolder(ctx) + "/SenseiDown";
    }

    public static boolean isWifiOnly(Context ctx) {
        return prefs(ctx).getBoolean(KEY_WIFI_ONLY, false);
    }

    public static void setWifiOnly(Context ctx, boolean val) {
        prefs(ctx).edit().putBoolean(KEY_WIFI_ONLY, val).apply();
    }

    public static boolean isAutoPaste(Context ctx) {
        return prefs(ctx).getBoolean(KEY_AUTO_PASTE, false);
    }

    public static void setAutoPaste(Context ctx, boolean val) {
        prefs(ctx).edit().putBoolean(KEY_AUTO_PASTE, val).apply();
    }

    public static boolean isSkipSplash(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SKIP_SPLASH, false);
    }

    public static void setSkipSplash(Context ctx, boolean val) {
        prefs(ctx).edit().putBoolean(KEY_SKIP_SPLASH, val).apply();
    }

    public static boolean isSnowEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SNOW_BG, true);
    }

    public static void setSnowEnabled(Context ctx, boolean val) {
        prefs(ctx).edit().putBoolean(KEY_SNOW_BG, val).apply();
    }

    public static String getParticleStyle(Context ctx) {
        String s = prefs(ctx).getString(KEY_PARTICLE_STYLE, "snow");
        if ("embers".equals(s) || "stars".equals(s) || "rain".equals(s)) return s;
        return "snow";
    }

    public static void setParticleStyle(Context ctx, String style) {
        prefs(ctx).edit().putString(KEY_PARTICLE_STYLE, style == null ? "snow" : style).apply();
    }

    public static int getParticleDensity(Context ctx) {
        int d = prefs(ctx).getInt(KEY_PARTICLE_DENSITY, 100);
        return Math.max(25, Math.min(150, d));
    }

    public static void setParticleDensity(Context ctx, int pct) {
        int clamped = Math.max(25, Math.min(150, pct));
        prefs(ctx).edit().putInt(KEY_PARTICLE_DENSITY, clamped).apply();
    }

    public static String getAccentTheme(Context ctx) {
        String v = prefs(ctx).getString(KEY_ACCENT_THEME, "silver");
        for (String k : AccentTheme.KEYS) {
            if (k.equals(v)) return v;
        }
        return "silver";
    }

    public static void setAccentTheme(Context ctx, String key) {
        prefs(ctx).edit().putString(KEY_ACCENT_THEME, key == null ? "silver" : key).apply();
    }

    public static boolean isLiteMode(Context ctx) {
        return prefs(ctx).getBoolean(KEY_LITE_MODE, false);
    }

    public static void setLiteMode(Context ctx, boolean val) {
        prefs(ctx).edit().putBoolean(KEY_LITE_MODE, val).apply();
    }

    public static void saveCachedChangelog(Context ctx, String tag, String body) {
        prefs(ctx).edit()
                .putString(KEY_CACHED_CHANGELOG_TAG, tag == null ? "" : tag)
                .putString(KEY_CACHED_CHANGELOG_BODY, body == null ? "" : body)
                .apply();
    }

    public static String getCachedChangelogTag(Context ctx) {
        return prefs(ctx).getString(KEY_CACHED_CHANGELOG_TAG, "");
    }

    public static String getCachedChangelogBody(Context ctx) {
        return prefs(ctx).getString(KEY_CACHED_CHANGELOG_BODY, "");
    }

    public static int getMp3Bitrate(Context ctx) {
        int b = prefs(ctx).getInt(KEY_MP3_BITRATE, 192);
        if (b == 128 || b == 320) return b;
        return 192;
    }

    public static void setMp3Bitrate(Context ctx, int bitrate) {
        prefs(ctx).edit().putInt(KEY_MP3_BITRATE, bitrate).apply();
    }

    public static boolean shouldAutoCheckUpdate(Context ctx) {
        long last = prefs(ctx).getLong(KEY_LAST_UPDATE_CHECK, 0L);
        return (System.currentTimeMillis() - last) >= 6L * 60L * 60L * 1000L;
    }

    public static long getLastUpdateCheckMs(Context ctx) {
        return prefs(ctx).getLong(KEY_LAST_UPDATE_CHECK, 0L);
    }

    public static void markUpdateChecked(Context ctx) {
        prefs(ctx).edit().putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply();
    }

    public static String getDismissedUpdateVersion(Context ctx) {
        return prefs(ctx).getString(KEY_DISMISSED_UPDATE_VER, "");
    }

    public static void setDismissedUpdateVersion(Context ctx, String ver) {
        prefs(ctx).edit().putString(KEY_DISMISSED_UPDATE_VER, ver == null ? "" : ver).apply();
    }

    public static String getAppIcon(Context ctx) {
        String v = prefs(ctx).getString(KEY_APP_ICON, "default");
        if ("silver".equals(v) || "crimson".equals(v) || "cyan".equals(v)) return v;
        return "default";
    }

    public static void setAppIcon(Context ctx, String key) {
        prefs(ctx).edit().putString(KEY_APP_ICON, key == null ? "default" : key).apply();
    }

    public static boolean isHapticsEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_HAPTICS_ENABLED, true);
    }

    public static void setHapticsEnabled(Context ctx, boolean val) {
        prefs(ctx).edit().putBoolean(KEY_HAPTICS_ENABLED, val).apply();
    }

    public static boolean isUiSoundsEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_UI_SOUNDS_ENABLED, true);
    }

    public static void setUiSoundsEnabled(Context ctx, boolean val) {
        prefs(ctx).edit().putBoolean(KEY_UI_SOUNDS_ENABLED, val).apply();
    }

    public static boolean isOnWifiOrEthernet(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network n = cm.getActiveNetwork();
                if (n == null) return false;
                NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps == null) return false;
                return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
            }
        } catch (Throwable ignored) {
        }
        return true;
    }

    public static long computeTempCacheBytes(Context ctx) {
        return dirSize(ctx.getCacheDir());
    }

    public static long clearTempCache(Context ctx) {
        long before = computeTempCacheBytes(ctx);
        deleteChildren(ctx.getCacheDir());
        return before;
    }

    private static long dirSize(File f) {
        if (f == null || !f.exists()) return 0L;
        if (f.isFile()) return f.length();
        long sum = 0L;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) sum += dirSize(c);
        }
        return sum;
    }

    private static void deleteChildren(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File c : children) deleteRec(c);
    }

    private static void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRec(c);
            }
        }
        try {
            f.delete();
        } catch (Throwable ignored) {
        }
    }
}
