package com.videofetch.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SettingsActivity extends Activity {
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioPool = Executors.newSingleThreadExecutor();

    private SnowBackgroundView settingsSnowBg;
    private LinearLayout settingsContent;
    private boolean closing = false;
    private TextView tvSavePathPreview;
    private TextView chipDownload, chipMovies, chipMusic;
    private TextView chip128, chip192, chip320;
    private Switch swWifiOnly, swAutoPaste, swShowSplash, swSnowBg;
    private TextView tvLibraryStorage, tvCacheStorage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, R.anim.settings_enter, R.anim.main_recede_settings);
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.main_return_settings, R.anim.settings_exit);
        }
        setContentView(R.layout.activity_settings);
        applySafeInsets();
        bindViews();
        loadState();
        wireEvents();
        refreshStorage();
        playCascadeEntrance();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateSnowState(AppSettings.isSnowEnabled(this));
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (settingsSnowBg != null) settingsSnowBg.setRunning(false);
    }

    private void finishSmooth() {
        if (closing) return;
        closing = true;
        if (settingsSnowBg != null) settingsSnowBg.saveSkyState();
        finish();
        if (Build.VERSION.SDK_INT < 34) {
            overridePendingTransition(R.anim.main_return_settings, R.anim.settings_exit);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        finishSmooth();
    }

    private void updateSnowState(boolean on) {
        if (settingsSnowBg != null) {
            settingsSnowBg.setVisibility(on ? View.VISIBLE : View.GONE);
            settingsSnowBg.setRunning(on);
        }
    }

    private void playCascadeEntrance() {
        if (settingsContent == null) return;
        PathInterpolator easeOut = new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f);
        float shift = 22f * getResources().getDisplayMetrics().density;
        int count = settingsContent.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = settingsContent.getChildAt(i);
            child.setAlpha(0f);
            child.setTranslationY(shift);
            child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(45L + i * 32L)
                    .setDuration(320)
                    .setInterpolator(easeOut)
                    .start();
        }
    }

    @Override
    protected void onDestroy() {
        ioPool.shutdownNow();
        super.onDestroy();
    }

    private void applySafeInsets() {
        View root = findViewById(R.id.settingsRoot);
        if (root == null) return;
        final int pL = root.getPaddingLeft();
        final int pT = root.getPaddingTop();
        final int pR = root.getPaddingRight();
        final int pB = root.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = 0, bottom = 0, left = 0, right = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                top = bars.top;
                bottom = bars.bottom;
                left = bars.left;
                right = bars.right;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }
            v.setPadding(pL + left, pT + top, pR + right, pB + bottom);
            return insets;
        });
    }

    private void bindViews() {
        settingsSnowBg = findViewById(R.id.settingsSnowBg);
        settingsContent = findViewById(R.id.settingsContent);
        tvSavePathPreview = findViewById(R.id.tvSavePathPreview);
        chipDownload = findViewById(R.id.chipFolderDownload);
        chipMovies = findViewById(R.id.chipFolderMovies);
        chipMusic = findViewById(R.id.chipFolderMusic);
        chip128 = findViewById(R.id.chipBitrate128);
        chip192 = findViewById(R.id.chipBitrate192);
        chip320 = findViewById(R.id.chipBitrate320);
        swWifiOnly = findViewById(R.id.swWifiOnly);
        swAutoPaste = findViewById(R.id.swAutoPaste);
        swShowSplash = findViewById(R.id.swShowSplash);
        swSnowBg = findViewById(R.id.swSnowBg);
        tvLibraryStorage = findViewById(R.id.tvLibraryStorage);
        tvCacheStorage = findViewById(R.id.tvCacheStorage);

        styleMonochromeSwitch(swWifiOnly);
        styleMonochromeSwitch(swAutoPaste);
        styleMonochromeSwitch(swShowSplash);
        styleMonochromeSwitch(swSnowBg);
    }

    private void styleMonochromeSwitch(Switch sw) {
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{-android.R.attr.state_checked}
        };
        ColorStateList thumb = new ColorStateList(states, new int[]{0xFFFFFFFF, 0xFF71717A});
        ColorStateList track = new ColorStateList(states, new int[]{0xFF52525B, 0xFF232328});
        sw.setThumbTintList(thumb);
        sw.setTrackTintList(track);
    }

    private void loadState() {
        updateFolderChips(AppSettings.getSaveFolder(this));
        updateBitrateChips(AppSettings.getMp3Bitrate(this));
        swWifiOnly.setChecked(AppSettings.isWifiOnly(this));
        swAutoPaste.setChecked(AppSettings.isAutoPaste(this));
        swShowSplash.setChecked(!AppSettings.isSkipSplash(this));
        swSnowBg.setChecked(AppSettings.isSnowEnabled(this));
    }

    private void wireEvents() {
        findViewById(R.id.btnSettingsBack).setOnClickListener(v -> finishSmooth());

        chipDownload.setOnClickListener(v -> selectFolder("Download"));
        chipMovies.setOnClickListener(v -> selectFolder("Movies"));
        chipMusic.setOnClickListener(v -> selectFolder("Music"));

        chip128.setOnClickListener(v -> selectBitrate(128));
        chip192.setOnClickListener(v -> selectBitrate(192));
        chip320.setOnClickListener(v -> selectBitrate(320));

        swWifiOnly.setOnCheckedChangeListener((b, checked) -> AppSettings.setWifiOnly(this, checked));
        swAutoPaste.setOnCheckedChangeListener((b, checked) -> AppSettings.setAutoPaste(this, checked));
        swShowSplash.setOnCheckedChangeListener((b, checked) -> AppSettings.setSkipSplash(this, !checked));
        swSnowBg.setOnCheckedChangeListener((b, checked) -> {
            AppSettings.setSnowEnabled(this, checked);
            updateSnowState(checked);
        });

        findViewById(R.id.rowWifiOnly).setOnClickListener(v -> swWifiOnly.setChecked(!swWifiOnly.isChecked()));
        findViewById(R.id.rowAutoPaste).setOnClickListener(v -> swAutoPaste.setChecked(!swAutoPaste.isChecked()));
        findViewById(R.id.rowSplashAnim).setOnClickListener(v -> swShowSplash.setChecked(!swShowSplash.isChecked()));
        findViewById(R.id.rowSnowBg).setOnClickListener(v -> swSnowBg.setChecked(!swSnowBg.isChecked()));

        findViewById(R.id.btnClearCache).setOnClickListener(v -> {
            ioPool.execute(() -> {
                long freed = AppSettings.clearTempCache(getApplicationContext());
                mainHandler.post(() -> {
                    toast(freed > 0 ? ("Cleared " + UrlUtils.formatBytes(freed)) : "Cache already empty");
                    refreshStorage();
                });
            });
        });

        findViewById(R.id.btnClearHistory).setOnClickListener(v -> {
            new AlertDialog.Builder(this, R.style.ObsidianDialog)
                    .setTitle("Clear library history?")
                    .setMessage("This removes items from the Library list inside Sensei Down. Your downloaded files stay safely on your phone.")
                    .setPositiveButton("Clear", (d, w) -> {
                        HistoryStore.clearAll(this);
                        refreshStorage();
                        toast("Library history cleared");
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });

        findViewById(R.id.rowTermsOfUse).setOnClickListener(v -> showLegalDialog(
                "Terms of Use",
                "Last updated: December 2026\n\n"
                        + "1. Acceptance of Terms\n"
                        + "By installing or using Sensei Down, you agree to these Terms of Use.\n\n"
                        + "2. Personal & Lawful Use\n"
                        + "Sensei Down is provided as a local utility to download and enhance media that you own, created, or have explicit permission to save and edit. You are solely responsible for complying with copyright laws and the terms of service of any third-party platform.\n\n"
                        + "3. No Affiliation\n"
                        + "Sensei Down is independent and is not affiliated with, endorsed by, or sponsored by YouTube, Instagram, Meta, TikTok, X, Reddit, or any other service.\n\n"
                        + "4. Local Processing & Availability\n"
                        + "Video downloads, audio conversions, motion blur, and frame interpolation run directly on your device using bundled open-source engines (yt-dlp, FFmpeg, FFprobe). Third-party websites may change their formats or restrict access at any time.\n\n"
                        + "5. No Warranty\n"
                        + "The app is provided \"as is\" without warranties of any kind. Always keep backups of important files."
        ));

        findViewById(R.id.rowPrivacyPolicy).setOnClickListener(v -> showLegalDialog(
                "Privacy Policy",
                "Last updated: December 2026\n\n"
                        + "Sensei Down is built to respect your privacy.\n\n"
                        + "1. No Account or Login\n"
                        + "Sensei Down does not require accounts, sign-ins, passwords, or personal profiles.\n\n"
                        + "2. Zero Tracking or Ads\n"
                        + "The app contains no advertising SDKs, analytics trackers, crash-telemetry uploads, or third-party developer servers. We do not collect, store, sell, or share your data.\n\n"
                        + "3. Network Requests\n"
                        + "When you paste a link, fetch formats, download media, or tap Update, your device connects directly to the target platform or official yt-dlp release endpoint to fulfill your request.\n\n"
                        + "4. Local Device Storage\n"
                        + "Your downloaded media, Video Studio exports, thumbnails, Library history, and Settings are stored strictly on your device. You can delete temp cache, clear history, or remove saved files at any time.\n\n"
                        + "5. Clipboard Access\n"
                        + "The clipboard is read only locally on your device to detect pasted video links or when you tap Paste (or enable Auto-paste in Settings). Clipboard contents are never uploaded anywhere.\n\n"
                        + "6. Permissions\n"
                        + "Internet & Network State: fetch media and check Wi-Fi only mode.\n"
                        + "Notifications: show download progress and completion alerts.\n"
                        + "Wake Lock / Foreground Service: keep active downloads running reliably."
        ));
    }

    private void showLegalDialog(String title, String body) {
        new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle(title)
                .setMessage(body)
                .setPositiveButton("Close", null)
                .show();
    }

    private void selectFolder(String folder) {
        AppSettings.setSaveFolder(this, folder);
        updateFolderChips(folder);
    }

    private void updateFolderChips(String folder) {
        tvSavePathPreview.setText("Files saved to " + folder + "/SenseiDown");
        styleChip(chipDownload, "Download".equals(folder));
        styleChip(chipMovies, "Movies".equals(folder));
        styleChip(chipMusic, "Music".equals(folder));
    }

    private void selectBitrate(int kbps) {
        AppSettings.setMp3Bitrate(this, kbps);
        updateBitrateChips(kbps);
    }

    private void updateBitrateChips(int kbps) {
        styleChip(chip128, kbps == 128);
        styleChip(chip192, kbps == 192);
        styleChip(chip320, kbps == 320);
    }

    private void styleChip(TextView tv, boolean active) {
        tv.setBackgroundResource(active ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
        tv.setTextColor(getColor(active ? R.color.chip_active_text : R.color.text_secondary));
    }

    private void refreshStorage() {
        ioPool.execute(() -> {
            List<DownloadItem> items = HistoryStore.loadAll(getApplicationContext());
            long libBytes = 0L;
            for (DownloadItem it : items) {
                if (it.sizeBytes > 0) libBytes += it.sizeBytes;
            }
            long cacheBytes = AppSettings.computeTempCacheBytes(getApplicationContext());
            String libText = items.isEmpty()
                    ? "0 files"
                    : items.size() + (items.size() == 1 ? " file" : " files") + " · " + (libBytes > 0 ? UrlUtils.formatBytes(libBytes) : "0 B");
            String cacheText = cacheBytes > 0 ? UrlUtils.formatBytes(cacheBytes) : "0 B";
            mainHandler.post(() -> {
                tvLibraryStorage.setText(libText);
                tvCacheStorage.setText(cacheText);
            });
        });
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
