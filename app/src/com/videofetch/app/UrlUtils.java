package com.videofetch.app;

import android.net.Uri;
import android.webkit.MimeTypeMap;

import java.text.DecimalFormat;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class UrlUtils {
    private static final Pattern URL_PATTERN = Pattern.compile("(https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+)", Pattern.CASE_INSENSITIVE);

    public static String extractUrl(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return null;
        Matcher m = URL_PATTERN.matcher(trimmed);
        if (m.find()) {
            String found = m.group(1);
            // Strip trailing punctuation commonly included when sharing text
            while (found.length() > 8 && (found.endsWith(".") || found.endsWith(",") || found.endsWith(")") || found.endsWith("]") || found.endsWith("\"") || found.endsWith("'"))) {
                found = found.substring(0, found.length() - 1);
            }
            return found;
        }
        return null;
    }

    public static boolean isValidHttpUrl(String url) {
        if (url == null) return false;
        String lower = url.trim().toLowerCase(Locale.US);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    public static String extractYouTubeVideoId(String url) {
        if (url == null) return null;
        try {
            Uri uri = Uri.parse(url.trim());
            String host = uri.getHost();
            if (host == null) return null;
            host = host.toLowerCase(Locale.US);
            if (host.contains("youtu.be")) {
                String seg = uri.getLastPathSegment();
                return (seg != null && seg.length() == 11) ? seg : null;
            }
            if (host.contains("youtube.com") || host.contains("youtube-nocookie.com")) {
                String v = uri.getQueryParameter("v");
                if (v != null && v.length() == 11) return v;
                String path = uri.getPath();
                if (path != null) {
                    Matcher m = Pattern.compile("/(?:shorts|embed|live|v)/([A-Za-z0-9_-]{11})").matcher(path);
                    if (m.find()) return m.group(1);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static String extractYouTubePlaylistId(String url) {
        if (url == null) return null;
        try {
            Uri uri = Uri.parse(url.trim());
            String host = uri.getHost();
            if (host == null) return null;
            host = host.toLowerCase(Locale.US);
            if (!host.contains("youtube.com") && !host.contains("youtu.be") && !host.contains("youtube-nocookie.com")) {
                return null;
            }
            String list = uri.getQueryParameter("list");
            if (list == null) return null;
            list = list.trim();
            if (list.length() < 10) return null;
            // Skip personalized/auto-generated mixes that cannot be browsed anonymously
            if (list.equals("WL") || list.equals("LL") || list.equals("LM") || list.startsWith("RD")) {
                return null;
            }
            return list;
        } catch (Exception ignored) {
        }
        return null;
    }

    public static boolean isPurePlaylistUrl(String url) {
        if (url == null) return false;
        try {
            Uri uri = Uri.parse(url.trim());
            String host = uri.getHost();
            String path = uri.getPath();
            if (host == null || path == null) return false;
            String lowHost = host.toLowerCase(Locale.US);
            String lowPath = path.toLowerCase(Locale.US);
            if (lowHost.contains("youtube.com") && lowPath.startsWith("/playlist")) {
                return extractYouTubePlaylistId(url) != null;
            }
            if (lowHost.contains("soundcloud.com") && lowPath.contains("/sets/")) {
                return true;
            }
            if ((lowHost.contains("youtube.com") || lowHost.contains("youtube-nocookie.com"))
                    && !lowPath.startsWith("/watch")
                    && !lowPath.startsWith("/shorts/")
                    && !lowPath.startsWith("/live/")
                    && (lowPath.startsWith("/@") || lowPath.startsWith("/channel/") || lowPath.startsWith("/c/") || lowPath.startsWith("/user/"))) {
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /**
     * Strips noisy share tracking query parameters (Instagram ?igsh/?jplx, YouTube ?si, ?utm_*, etc.)
     * so extractors receive canonical URLs and avoid unnecessary redirects or rate limits.
     */
    public static String normalizeUrl(String url) {
        if (url == null) return null;
        String trimmed = url.trim();
        try {
            Uri uri = Uri.parse(trimmed);
            String host = uri.getHost();
            if (host == null) return trimmed;
            String lowHost = host.toLowerCase(Locale.US);
            String path = uri.getPath();
            if (lowHost.contains("instagram.com") && path != null) {
                // Canonicalize /reel/ID/ or /p/ID/ or /tv/ID/ and strip ?igsh=, ?jplx=, etc.
                String cleanPath = path.endsWith("/") ? path : path + "/";
                return "https://www.instagram.com" + cleanPath;
            }
            if ((lowHost.contains("x.com") || lowHost.contains("twitter.com")) && path != null && path.contains("/status/")) {
                return "https://x.com" + path;
            }
            if (lowHost.contains("tiktok.com") && path != null && path.contains("/video/")) {
                return "https://" + host + path;
            }
        } catch (Exception ignored) {
        }
        return trimmed;
    }

    public static String detectPlatform(String url) {
        if (url == null) return "Video";
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return "Video";
            host = host.toLowerCase(Locale.US);
            if (host.contains("youtube.com") || host.contains("youtu.be")) return "YouTube";
            if (host.contains("instagram.com")) return "Instagram";
            if (host.contains("tiktok.com")) return "TikTok";
            if (host.contains("twitter.com") || host.equals("x.com") || host.endsWith(".x.com")) return "X / Twitter";
            if (host.contains("reddit.com") || host.contains("redd.it")) return "Reddit";
            if (host.contains("facebook.com") || host.contains("fb.watch") || host.contains("fb.com")) return "Facebook";
            if (host.contains("vimeo.com")) return "Vimeo";
            if (host.contains("dailymotion.com") || host.contains("dai.ly")) return "Dailymotion";
            if (host.contains("pinterest.") || host.contains("pin.it")) return "Pinterest";
            if (host.contains("twitch.tv")) return "Twitch";
            if (host.contains("soundcloud.com")) return "SoundCloud";
            if (host.contains("threads.net")) return "Threads";
            if (host.contains("bilibili.com") || host.contains("b23.tv")) return "Bilibili";
            if (hasDirectMediaExtension(url)) return "Direct Media";
            return host.startsWith("www.") ? host.substring(4) : host;
        } catch (Exception e) {
            return "Video";
        }
    }

    public static boolean hasDirectMediaExtension(String url) {
        if (url == null) return false;
        String path;
        try {
            path = Uri.parse(url).getPath();
        } catch (Exception e) {
            path = url;
        }
        if (path == null) return false;
        String lower = path.toLowerCase(Locale.US);
        return lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".webm")
                || lower.endsWith(".mkv") || lower.endsWith(".m4v") || lower.endsWith(".3gp")
                || lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".wav")
                || lower.endsWith(".ogg") || lower.endsWith(".aac");
    }

    public static String guessMimeType(String fileName, boolean isAudio) {
        if (fileName != null) {
            int dot = fileName.lastIndexOf('.');
            if (dot >= 0 && dot < fileName.length() - 1) {
                String ext = fileName.substring(dot + 1).toLowerCase(Locale.US);
                if (ext.equals("mp4") || ext.equals("m4v")) return "video/mp4";
                if (ext.equals("mkv")) return "video/x-matroska";
                if (ext.equals("webm")) return "video/webm";
                if (ext.equals("mov")) return "video/quicktime";
                if (ext.equals("mp3")) return "audio/mpeg";
                if (ext.equals("m4a")) return "audio/mp4";
                if (ext.equals("wav")) return "audio/wav";
                if (ext.equals("ogg")) return "audio/ogg";
                String guessed = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                if (guessed != null) return guessed;
            }
        }
        return isAudio ? "audio/mpeg" : "video/mp4";
    }

    public static boolean isAudioFile(String fileName) {
        if (fileName == null) return false;
        String lower = fileName.toLowerCase(Locale.US);
        return lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".aac")
                || lower.endsWith(".wav") || lower.endsWith(".ogg") || lower.endsWith(".flac")
                || lower.endsWith(".opus");
    }

    public static String sanitizeFileName(String name, String fallback) {
        if (name == null || name.trim().isEmpty()) return fallback;
        String clean = name.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]+", "_")
                .replaceAll("\\s+", " ")
                .trim();
        while (clean.startsWith(".")) clean = clean.substring(1).trim();
        if (clean.length() > 80) clean = clean.substring(0, 80).trim();
        return clean.isEmpty() ? fallback : clean;
    }

    public static String formatBytes(long bytes) {
        if (bytes <= 0) return "";
        String[] units = new String[]{"B", "KB", "MB", "GB"};
        int idx = 0;
        double v = bytes;
        while (v >= 1024.0 && idx < units.length - 1) {
            v /= 1024.0;
            idx++;
        }
        return new DecimalFormat(idx == 0 ? "#,##0" : "#,##0.0").format(v) + " " + units[idx];
    }

    public static String formatDuration(long seconds) {
        if (seconds <= 0) return "";
        long h = seconds / 3600;
        long m = (seconds % 3600) / 60;
        long s = seconds % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    public static String formatEta(long seconds) {
        if (seconds < 0) return "";
        long m = seconds / 60;
        long s = seconds % 60;
        return String.format(Locale.US, "%02d:%02d", m, s);
    }
}
