package com.videofetch.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Automatic, zero-login media URL resolver for public pages (such as Instagram Reels/Posts)
 * where anonymous raw HTTP/Python requests get blocked by TLS checks or dynamic rendering.
 * Runs a silent muted Android Chromium WebView briefly and stops immediately once a real
 * video URL is captured or timeout expires. Does not log in or bypass private access/CAPTCHAs.
 */
public class WebMediaSniffer {
    public static class SniffResult {
        public final String videoUrl;
        public final String title;
        public final String userAgent;

        public SniffResult(String videoUrl, String title, String userAgent) {
            this.videoUrl = videoUrl;
            this.title = title;
            this.userAgent = userAgent;
        }
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long TIMEOUT_MS = 14000L;

    public static SniffResult resolve(Context ctx, String targetUrl) {
        final Context appCtx = ctx.getApplicationContext();
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean done = new AtomicBoolean(false);
        final AtomicReference<String> foundVideo = new AtomicReference<>(null);
        final AtomicReference<String> foundTitle = new AtomicReference<>(null);
        final AtomicReference<String> uaRef = new AtomicReference<>("");
        final AtomicReference<WebView> wvRef = new AtomicReference<>(null);

        final Runnable finish = () -> {
            if (done.compareAndSet(false, true)) {
                WebView wv = wvRef.getAndSet(null);
                if (wv != null) {
                    try {
                        wv.stopLoading();
                        wv.loadUrl("about:blank");
                        wv.destroy();
                    } catch (Throwable ignored) {
                    }
                }
                latch.countDown();
            }
        };

        final Runnable pollJs = new Runnable() {
            int attempts = 0;

            @Override
            public void run() {
                if (done.get()) return;
                WebView wv = wvRef.get();
                if (wv == null) return;
                attempts++;

                String js = "(function(){"
                        + "var t = document.title || '';"
                        + "var og = document.querySelector('meta[property=\"og:title\"]');"
                        + "if (og && og.content) t = og.content;"
                        + "var vs = document.querySelectorAll('video');"
                        + "for (var i=0;i<vs.length;i++){"
                        + "  var v = vs[i];"
                        + "  var s = v.currentSrc || v.src || '';"
                        + "  if (s && s.indexOf('http')===0 && s.indexOf('blob:')!==0) return JSON.stringify({url:s,title:t});"
                        + "  var srcEl = v.querySelector('source');"
                        + "  if (srcEl && srcEl.src && srcEl.src.indexOf('http')===0) return JSON.stringify({url:srcEl.src,title:t});"
                        + "}"
                        + "var ogv = document.querySelector('meta[property=\"og:video\"],meta[property=\"og:video:secure_url\"]');"
                        + "if (ogv && ogv.content && ogv.content.indexOf('http')===0) return JSON.stringify({url:ogv.content,title:t});"
                        + "var sc = document.querySelectorAll('script');"
                        + "for (var j=0;j<sc.length;j++){"
                        + "  var txt = sc[j].textContent || '';"
                        + "  if (txt.indexOf('video_versions')>-1 || txt.indexOf('video_url')>-1){"
                        + "    var m = txt.match(/\"video_url\"\\s*:\\s*\"(https:[^\"\\\\]*(?:\\\\\\/[^\"\\\\]*)*)\"/);"
                        + "    if (m) return JSON.stringify({url:m[1].replace(/\\\\\\//g,'/').replace(/\\\\u0026/g,'&'),title:t});"
                        + "    var m2 = txt.match(/\"url\"\\s*:\\s*\"(https:\\\\\\/\\\\\\/[^\" ]*\\.mp4[^\" ]*)\"/);"
                        + "    if (m2) return JSON.stringify({url:m2[1].replace(/\\\\\\//g,'/').replace(/\\\\u0026/g,'&'),title:t});"
                        + "  }"
                        + "}"
                        + "return JSON.stringify({url:'',title:t});"
                        + "})()";

                wv.evaluateJavascript(js, value -> {
                    if (done.get() || value == null) return;
                    try {
                        // evaluateJavascript returns a JSON-encoded string literal
                        String decoded = new JSONArray("[" + value + "]").getString(0);
                        JSONObject o = new JSONObject(decoded);
                        String title = o.optString("title", "").trim();
                        if (!title.isEmpty() && foundTitle.get() == null) {
                            foundTitle.set(cleanTitle(title));
                        }
                        String url = o.optString("url", "").trim();
                        if (!url.isEmpty()) {
                            foundVideo.set(stripByteRange(url));
                            finish.run();
                            return;
                        }
                    } catch (Throwable ignored) {
                    }
                    if (attempts < 18 && !done.get()) {
                        MAIN.postDelayed(this, 650);
                    }
                });
            }
        };

        MAIN.post(() -> {
            try {
                WebView wv = new WebView(appCtx);
                wvRef.set(wv);
                CookieManager.getInstance().setAcceptCookie(true);
                WebSettings ws = wv.getSettings();
                ws.setJavaScriptEnabled(true);
                ws.setDomStorageEnabled(true);
                ws.setMediaPlaybackRequiresUserGesture(false);
                ws.setLoadsImagesAutomatically(false);
                ws.setBlockNetworkImage(true);
                ws.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
                uaRef.set(ws.getUserAgentString());

                wv.setWebViewClient(new WebViewClient() {
                    @Override
                    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                        if (done.get()) return null;
                        Uri u = request.getUrl();
                        if (u != null) {
                            String urlStr = u.toString();
                            if (isLikelyVideoAsset(urlStr)) {
                                String clean = stripByteRange(urlStr);
                                foundVideo.compareAndSet(null, clean);
                                MAIN.post(finish);
                            }
                        }
                        return null;
                    }

                    @Override
                    public void onPageFinished(WebView view, String url) {
                        super.onPageFinished(view, url);
                        if (!done.get()) {
                            MAIN.postDelayed(pollJs, 500);
                        }
                    }
                });

                wv.loadUrl(targetUrl);
                MAIN.postDelayed(finish, TIMEOUT_MS);
            } catch (Throwable t) {
                finish.run();
            }
        });

        try {
            latch.await(TIMEOUT_MS + 1500L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            MAIN.post(finish);
        }

        String videoUrl = foundVideo.get();
        if (videoUrl == null || videoUrl.isEmpty()) return null;
        return new SniffResult(videoUrl, foundTitle.get(), uaRef.get());
    }

    private static boolean isLikelyVideoAsset(String url) {
        if (url == null) return false;
        String low = url.toLowerCase(Locale.US);
        if (!low.startsWith("http://") && !low.startsWith("https://")) return false;
        // Ignore audio-only, images, thumbnails, manifests, scripts
        if (low.contains(".jpg") || low.contains(".jpeg") || low.contains(".png") || low.contains(".webp")
                || low.contains(".js") || low.contains(".css") || low.contains(".svg")
                || low.contains("t51.") || low.contains("mp4a") || low.contains("heaac")
                || low.contains("audio_only") || low.contains("mime_type=audio")) {
            return false;
        }
        boolean isCdn = low.contains("cdninstagram.com") || low.contains("fbcdn.net") || low.contains("tiktokcdn") || low.contains("twimg.com");
        boolean isMp4 = low.contains(".mp4") || low.contains("mime_type=video_mp4");
        return isMp4 && (isCdn || !low.contains("thumbnail"));
    }

    /**
     * Strips DASH/progressive segment byte-range query parameters so downloading gets the full file.
     */
    private static String stripByteRange(String url) {
        try {
            Uri uri = Uri.parse(url);
            if (uri.getQueryParameter("bytestart") == null && uri.getQueryParameter("byteend") == null) {
                return url;
            }
            Uri.Builder b = uri.buildUpon().clearQuery();
            for (String key : uri.getQueryParameterNames()) {
                if (key.equalsIgnoreCase("bytestart") || key.equalsIgnoreCase("byteend")) continue;
                for (String val : uri.getQueryParameters(key)) {
                    b.appendQueryParameter(key, val);
                }
            }
            return b.build().toString();
        } catch (Exception e) {
            return url;
        }
    }

    private static String cleanTitle(String t) {
        String clean = t.replaceAll("\\s*[-|•]\\s*Instagram.*$", "")
                        .replaceAll("on Instagram:\\s*", "")
                        .replaceAll("^\"|\"$", "")
                        .trim();
        if (clean.length() > 70) clean = clean.substring(0, 70).trim();
        return clean.isEmpty() ? null : clean;
    }
}
