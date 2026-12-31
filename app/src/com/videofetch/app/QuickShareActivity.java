package com.videofetch.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Insets;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class QuickShareActivity extends Activity {
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioPool = Executors.newCachedThreadPool();
    private final AtomicBoolean closing = new AtomicBoolean(false);

    private View sheet;
    private ImageView ivThumb;
    private TextView tvPlatform, tvTitle, tvMeta, tvFormatMeta, tvDownloadBtn;
    private LinearLayout chipsRow;
    private View btnDownload;

    private final List<DownloadEngine.FormatOption> formats = new ArrayList<>();
    private final List<TextView> chipViews = new ArrayList<>();
    private DownloadEngine.FormatOption selected = null;
    private ObjectAnimator shimmerAnim, scanAnim;

    private String targetUrl;
    private String resolvedTitle;
    private String resolvedThumbUrl;
    private boolean scanning = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String shared = getIntent() != null ? getIntent().getStringExtra(Intent.EXTRA_TEXT) : null;
        String url = UrlUtils.extractUrl(shared);
        if (url == null || !UrlUtils.isValidHttpUrl(url)) {
            Toast.makeText(this, "No valid video link found", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        // Pure YouTube playlist links route directly into PlaylistActivity
        if (UrlUtils.isPurePlaylistUrl(url)) {
            Intent pl = new Intent(this, PlaylistActivity.class);
            pl.putExtra(PlaylistActivity.EXTRA_URL, url);
            startActivity(pl);
            finish();
            return;
        }
        targetUrl = UrlUtils.normalizeUrl(url);

        setContentView(R.layout.activity_quick_share);
        bindViews();
        applySheetInsets();
        wireEvents();
        animateSheetIn();
        startScan();
    }

    @Override
    protected void onDestroy() {
        stopAnims();
        ioPool.shutdownNow();
        super.onDestroy();
    }

    private void bindViews() {
        sheet = findViewById(R.id.quickShareSheet);
        ivThumb = findViewById(R.id.ivQuickThumb);
        tvPlatform = findViewById(R.id.tvQuickPlatform);
        tvTitle = findViewById(R.id.tvQuickTitle);
        tvMeta = findViewById(R.id.tvQuickMeta);
        tvFormatMeta = findViewById(R.id.tvQuickFormatMeta);
        tvDownloadBtn = findViewById(R.id.tvQuickDownloadBtn);
        chipsRow = findViewById(R.id.quickChipsRow);
        btnDownload = findViewById(R.id.btnQuickDownload);

        final float rPx = 10f * getResources().getDisplayMetrics().density;
        ivThumb.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), rPx);
            }
        });
        ivThumb.setClipToOutline(true);

        tvPlatform.setText(UrlUtils.detectPlatform(targetUrl));
        tvTitle.setText("Fetching info...");
        showScanningPill();
        updateDownloadBtn();
    }

    private void applySheetInsets() {
        final int pB = sheet.getPaddingBottom();
        findViewById(R.id.quickShareBackdrop).setOnApplyWindowInsetsListener((v, insets) -> {
            int bottom = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                bottom = bars.bottom;
            } else {
                bottom = insets.getSystemWindowInsetBottom();
            }
            sheet.setPadding(sheet.getPaddingLeft(), sheet.getPaddingTop(), sheet.getPaddingRight(), pB + bottom);
            return insets;
        });
    }

    private void wireEvents() {
        findViewById(R.id.quickShareBackdrop).setOnClickListener(v -> dismissSheet());
        findViewById(R.id.btnQuickClose).setOnClickListener(v -> dismissSheet());
        findViewById(R.id.btnQuickOpenApp).setOnClickListener(v -> {
            Intent main = new Intent(this, MainActivity.class);
            main.putExtra(MainActivity.EXTRA_OPEN_URL, targetUrl);
            main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(main);
            finish();
        });
        btnDownload.setOnClickListener(v -> triggerDownload());
    }

    private void animateSheetIn() {
        sheet.setTranslationY(dp(360));
        sheet.setAlpha(0.2f);
        sheet.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(260)
                .setInterpolator(new DecelerateInterpolator(2.2f))
                .start();
    }

    private void dismissSheet() {
        if (!closing.compareAndSet(false, true)) return;
        sheet.animate()
                .translationY(dp(380))
                .alpha(0f)
                .setDuration(200)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        finish();
                        overridePendingTransition(0, 0);
                    }
                })
                .start();
    }

    private void startScan() {
        shimmerAnim = ObjectAnimator.ofFloat(ivThumb, "alpha", 0.35f, 0.9f);
        shimmerAnim.setDuration(550);
        shimmerAnim.setRepeatMode(ValueAnimator.REVERSE);
        shimmerAnim.setRepeatCount(ValueAnimator.INFINITE);
        shimmerAnim.start();

        // Fast oEmbed metadata
        ioPool.execute(() -> {
            try {
                DownloadEngine.PreviewInfo quick = DownloadEngine.fetchQuickPreview(targetUrl);
                if (quick == null) return;
                mainHandler.post(() -> {
                    if (resolvedTitle == null && quick.title != null && !quick.title.isEmpty()) {
                        resolvedTitle = quick.title;
                        tvPlatform.setText(quick.platform);
                        tvTitle.setText(quick.title);
                    }
                });
                if (quick.thumbnailUrl != null && !quick.thumbnailUrl.isEmpty()) {
                    resolvedThumbUrl = quick.thumbnailUrl;
                    Bitmap bmp = loadBitmap(quick.thumbnailUrl);
                    if (bmp != null) {
                        mainHandler.post(() -> {
                            stopShimmer();
                            ivThumb.setImageBitmap(bmp);
                        });
                    }
                }
            } catch (Throwable ignored) {
            }
        });

        // Real format list
        ioPool.execute(() -> {
            try {
                DownloadEngine.FormatScanResult scan = DownloadEngine.scanRealFormats(getApplicationContext(), targetUrl);
                mainHandler.post(() -> {
                    scanning = false;
                    stopShimmer();
                    stopScanPulse();
                    if (scan.title != null && !scan.title.isEmpty()) {
                        resolvedTitle = scan.title;
                        tvTitle.setText(scan.title);
                    }
                    if (scan.thumbnailUrl != null && !scan.thumbnailUrl.isEmpty()) {
                        resolvedThumbUrl = scan.thumbnailUrl;
                    }
                    if (scan.platform != null && !scan.platform.isEmpty()) {
                        tvPlatform.setText(scan.platform);
                    }
                    StringBuilder m = new StringBuilder();
                    if (scan.uploader != null && !scan.uploader.isEmpty() && !scan.uploader.equals(scan.platform)) {
                        m.append(scan.uploader);
                    }
                    if (scan.durationSeconds > 0) {
                        if (m.length() > 0) m.append(" · ");
                        m.append(UrlUtils.formatDuration(scan.durationSeconds));
                    }
                    if (scan.formats != null && !scan.formats.isEmpty()) {
                        if (m.length() > 0) m.append(" · ");
                        m.append(scan.formats.size()).append(scan.formats.size() == 1 ? " format" : " formats");
                    }
                    tvMeta.setText(m.length() > 0 ? m.toString() : "Ready to download");
                    populateFormats(scan.formats, scan.scannedReal);
                });
                if (ivThumb.getDrawable() == null && scan.thumbnailUrl != null && !scan.thumbnailUrl.isEmpty()) {
                    Bitmap bmp = loadBitmap(scan.thumbnailUrl);
                    if (bmp != null) {
                        mainHandler.post(() -> ivThumb.setImageBitmap(bmp));
                    }
                }
            } catch (Throwable ignored) {
                mainHandler.post(() -> {
                    scanning = false;
                    stopShimmer();
                    stopScanPulse();
                    if (resolvedTitle == null) {
                        tvTitle.setText(UrlUtils.detectPlatform(targetUrl) + " video");
                    }
                    tvMeta.setText("Tap Auto to queue download");
                    populateFormats(null, false);
                });
            }
        });
    }

    private void showScanningPill() {
        chipsRow.removeAllViews();
        TextView pill = new TextView(this);
        pill.setText("Scanning available formats…");
        pill.setTextColor(getColor(R.color.text_secondary));
        pill.setTextSize(11.5f);
        pill.setGravity(Gravity.CENTER);
        pill.setBackgroundResource(R.drawable.bg_chip_inactive);
        pill.setPadding(dp(14), 0, dp(14), 0);
        chipsRow.addView(pill, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(35)));
        scanAnim = ObjectAnimator.ofFloat(pill, "alpha", 0.4f, 1f);
        scanAnim.setDuration(550);
        scanAnim.setRepeatMode(ValueAnimator.REVERSE);
        scanAnim.setRepeatCount(ValueAnimator.INFINITE);
        scanAnim.start();
    }

    private void populateFormats(List<DownloadEngine.FormatOption> list, boolean scannedReal) {
        formats.clear();
        chipViews.clear();
        selected = null;
        chipsRow.removeAllViews();

        if (list == null || list.isEmpty()) {
            formats.add(new DownloadEngine.FormatOption(
                    "auto", "Auto", "Best available", DownloadEngine.DEFAULT_VIDEO_SPEC, false, 1, 0, 0L
            ));
        } else {
            formats.addAll(list);
        }

        for (int i = 0; i < formats.size(); i++) {
            final int idx = i;
            DownloadEngine.FormatOption opt = formats.get(i);
            TextView chip = new TextView(this);
            chip.setText(opt.chipLabel);
            chip.setTextSize(12f);
            chip.setTypeface(null, Typeface.BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setBackgroundResource(R.drawable.bg_chip_inactive);
            chip.setTextColor(getColor(R.color.text_secondary));
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setPadding(dp(13), 0, dp(13), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(35));
            if (i < formats.size() - 1) lp.setMarginEnd(dp(8));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> selectAt(idx));
            chipsRow.addView(chip);
            chipViews.add(chip);
        }
        tvFormatMeta.setText(scannedReal ? "Choose a format" : "Tap Auto");
        updateDownloadBtn();
    }

    private void selectAt(int idx) {
        if (idx < 0 || idx >= formats.size()) return;
        selected = formats.get(idx);
        for (int i = 0; i < chipViews.size(); i++) {
            boolean active = (i == idx);
            TextView c = chipViews.get(i);
            c.setBackgroundResource(active ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
            c.setTextColor(getColor(active ? R.color.chip_active_text : R.color.text_secondary));
        }
        StringBuilder sb = new StringBuilder(selected.fullLabel);
        if (selected.estSizeBytes > 0) {
            sb.append(" · ~").append(UrlUtils.formatBytes(selected.estSizeBytes));
        }
        tvFormatMeta.setText(sb.toString());
        updateDownloadBtn();
    }

    private void updateDownloadBtn() {
        boolean ready = selected != null;
        btnDownload.setAlpha(ready ? 1f : 0.42f);
        if (!ready) {
            tvDownloadBtn.setText("Select Format");
        } else if (selected.isImage) {
            tvDownloadBtn.setText("Save Thumbnail");
        } else if (selected.isAudio) {
            tvDownloadBtn.setText("Queue MP3");
        } else {
            tvDownloadBtn.setText("Download " + selected.chipLabel);
        }
    }

    private void triggerDownload() {
        if (scanning) {
            shakeRow();
            Toast.makeText(this, "Scanning formats… please wait", Toast.LENGTH_SHORT).show();
            return;
        }
        if (selected == null) {
            shakeRow();
            Toast.makeText(this, "Choose a format first", Toast.LENGTH_SHORT).show();
            return;
        }
        if (AppSettings.isWifiOnly(this) && !selected.isImage && !AppSettings.isOnWifiOrEthernet(this)) {
            new AlertDialog.Builder(this, R.style.ObsidianDialog)
                    .setTitle("On mobile data")
                    .setMessage("Wi-Fi only mode is enabled in Settings. Download anyway?")
                    .setPositiveButton("Download", (d, w) -> enqueueAndClose())
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        enqueueAndClose();
    }

    private void enqueueAndClose() {
        String thumb = selected.isImage && selected.directImageUrl != null
                ? selected.directImageUrl
                : resolvedThumbUrl;
        DownloadService.enqueue(
                getApplicationContext(),
                targetUrl,
                selected.id,
                selected.formatSpec,
                selected.fullLabel,
                selected.isAudio,
                selected.isImage,
                resolvedTitle,
                thumb
        );
        int pending = DownloadService.getPendingCount();
        String msg = pending > 1 ? ("Added to queue (" + pending + ")") : "Download started";
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        dismissSheet();
    }

    private void shakeRow() {
        ObjectAnimator.ofFloat(chipsRow, "translationX", 0f, -12f, 12f, -8f, 8f, 0f)
                .setDuration(320).start();
    }

    private void stopShimmer() {
        if (shimmerAnim != null) {
            shimmerAnim.cancel();
            shimmerAnim = null;
        }
        ivThumb.setAlpha(1f);
    }

    private void stopScanPulse() {
        if (scanAnim != null) {
            scanAnim.cancel();
            scanAnim = null;
        }
    }

    private void stopAnims() {
        stopShimmer();
        stopScanPulse();
    }

    private Bitmap loadBitmap(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(4500);
            conn.setReadTimeout(5500);
            conn.connect();
            try (InputStream in = conn.getInputStream()) {
                return BitmapFactory.decodeStream(in);
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private int dp(int val) {
        return Math.round(val * getResources().getDisplayMetrics().density);
    }
}
