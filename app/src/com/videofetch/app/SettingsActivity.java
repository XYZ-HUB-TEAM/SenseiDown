package com.videofetch.app;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class SettingsActivity extends Activity {
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioPool = Executors.newSingleThreadExecutor();

    private SnowBackgroundView settingsSnowBg;
    private LinearLayout settingsContent;
    private boolean closing = false;
    private TextView tvSavePathPreview;
    private TextView chipDownload, chipMovies, chipMusic;
    private TextView chip128, chip192, chip320;
    private Switch swWifiOnly, swAutoPaste, swShowSplash, swSnowBg, swHaptics, swUiSounds, swLiteMode;
    private LinearLayout accentSwatchesRow;
    private TextView tvAccentThemeLabel;
    private View particlePickerPanel;
    private TextView chipParticleSnow, chipParticleEmbers, chipParticleStars, chipParticleRain, tvParticleDensity;
    private SeekBar seekParticleDensity;
    private TextView tvLibraryStorage, tvCacheStorage;
    private View iconSlotDefault, iconSlotSilver, iconSlotCrimson, iconSlotCyan;
    private TextView tvIconDefault, tvIconSilver, tvIconCrimson, tvIconCyan;
    private View updateCardFrame, updateScanBeam, updateStatusDot, updateIconGlow, rowCheckAppUpdate;
    private UpdatePulseRingView updateCardPulseRing;
    private ImageView ivAppUpdateIcon;
    private TextView tvAboutVersion, tvAppUpdateSub, tvAppUpdateBadge, tvAppUpdateMeta, btnCheckUpdatePill;
    private ObjectAnimator updateSpinAnim, updateBeamAnim, updatePulseAnim;
    private AppUpdater.ReleaseInfo cachedAvailableRelease = null;
    private boolean checkingUpdate = false;
    private AtomicBoolean activeUpdateCancel = null;
    private File pendingInstallApk = null;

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
        if (pendingInstallApk != null && pendingInstallApk.exists()
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || getPackageManager().canRequestPackageInstalls())) {
            File apk = pendingInstallApk;
            pendingInstallApk = null;
            AppUpdater.launchInstallOrRequestPermission(this, apk);
        }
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
        stopUpdateCardAnimations();
        if (activeUpdateCancel != null) activeUpdateCancel.set(true);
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
        particlePickerPanel = findViewById(R.id.particlePickerPanel);
        chipParticleSnow = findViewById(R.id.chipParticleSnow);
        chipParticleEmbers = findViewById(R.id.chipParticleEmbers);
        chipParticleStars = findViewById(R.id.chipParticleStars);
        chipParticleRain = findViewById(R.id.chipParticleRain);
        seekParticleDensity = findViewById(R.id.seekParticleDensity);
        tvParticleDensity = findViewById(R.id.tvParticleDensity);
        swHaptics = findViewById(R.id.swHaptics);
        swUiSounds = findViewById(R.id.swUiSounds);
        swLiteMode = findViewById(R.id.swLiteMode);
        accentSwatchesRow = findViewById(R.id.accentSwatchesRow);
        tvAccentThemeLabel = findViewById(R.id.tvAccentThemeLabel);
        tvLibraryStorage = findViewById(R.id.tvLibraryStorage);
        tvCacheStorage = findViewById(R.id.tvCacheStorage);
        iconSlotDefault = findViewById(R.id.iconSlotDefault);
        iconSlotSilver = findViewById(R.id.iconSlotSilver);
        iconSlotCrimson = findViewById(R.id.iconSlotCrimson);
        iconSlotCyan = findViewById(R.id.iconSlotCyan);
        tvIconDefault = findViewById(R.id.tvIconDefault);
        tvIconSilver = findViewById(R.id.tvIconSilver);
        tvIconCrimson = findViewById(R.id.tvIconCrimson);
        tvIconCyan = findViewById(R.id.tvIconCyan);
        tvAboutVersion = findViewById(R.id.tvAboutVersion);
        updateCardFrame = findViewById(R.id.updateCardFrame);
        rowCheckAppUpdate = findViewById(R.id.rowCheckAppUpdate);
        updateCardPulseRing = findViewById(R.id.updateCardPulseRing);
        updateScanBeam = findViewById(R.id.updateScanBeam);
        updateStatusDot = findViewById(R.id.updateStatusDot);
        updateIconGlow = findViewById(R.id.updateIconGlow);
        ivAppUpdateIcon = findViewById(R.id.ivAppUpdateIcon);
        tvAppUpdateSub = findViewById(R.id.tvAppUpdateSub);
        tvAppUpdateBadge = findViewById(R.id.tvAppUpdateBadge);
        tvAppUpdateMeta = findViewById(R.id.tvAppUpdateMeta);
        btnCheckUpdatePill = findViewById(R.id.btnCheckUpdatePill);
        String curVer = AppUpdater.getCurrentVersion(this);
        if (tvAboutVersion != null) {
            tvAboutVersion.setText("Sensei Down v" + curVer);
        }
        if (tvAppUpdateBadge != null) {
            tvAppUpdateBadge.setText("v" + curVer);
        }
        refreshUpdateMetaLabel();

        styleMonochromeSwitch(swWifiOnly);
        styleMonochromeSwitch(swAutoPaste);
        styleMonochromeSwitch(swShowSplash);
        styleMonochromeSwitch(swSnowBg);
        styleMonochromeSwitch(swHaptics);
        styleMonochromeSwitch(swUiSounds);
        styleMonochromeSwitch(swLiteMode);
        buildAccentSwatches();
    }

    private void styleMonochromeSwitch(Switch sw) {
        AccentTheme.tintSwitch(sw, this);
    }

    private void buildAccentSwatches() {
        if (accentSwatchesRow == null) return;
        accentSwatchesRow.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        String activeKey = AppSettings.getAccentTheme(this);
        if (tvAccentThemeLabel != null) {
            tvAccentThemeLabel.setText("Active accent: " + AccentTheme.LABELS[AccentTheme.indexOf(activeKey)]);
        }
        for (int i = 0; i < AccentTheme.KEYS.length; i++) {
            final String key = AccentTheme.KEYS[i];
            final int col = AccentTheme.COLORS[i];
            final boolean act = key.equals(activeKey);

            android.widget.FrameLayout slot = new android.widget.FrameLayout(this);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, Math.round(44f * d), 1f);
            slot.setLayoutParams(slp);
            slot.setClickable(true);
            slot.setFocusable(true);

            View circle = new View(this);
            int sz = Math.round((act ? 34f : 28f) * d);
            android.widget.FrameLayout.LayoutParams clp = new android.widget.FrameLayout.LayoutParams(
                    sz, sz, android.view.Gravity.CENTER);
            circle.setLayoutParams(clp);
            android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
            gd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            gd.setColor(col);
            if (act) {
                gd.setStroke(Math.round(2.5f * d), 0xFFFFFFFF);
            } else {
                gd.setStroke(Math.round(1f * d), 0x44FFFFFF);
            }
            circle.setBackground(gd);
            slot.addView(circle);

            if (act) {
                ImageView ck = new ImageView(this);
                int csz = Math.round(15f * d);
                ck.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                        csz, csz, android.view.Gravity.CENTER));
                ck.setImageResource(R.drawable.ic_check);
                ck.setColorFilter(AccentTheme.INKS[i]);
                slot.addView(ck);
            }

            slot.setOnClickListener(v -> {
                AppSettings.setAccentTheme(this, key);
                UiFeedback.snap(v);
                applyAccentToSettings();
            });
            accentSwatchesRow.addView(slot);
        }
    }

    private void applyAccentToSettings() {
        buildAccentSwatches();
        AccentTheme.tintSwitch(swWifiOnly, this);
        AccentTheme.tintSwitch(swAutoPaste, this);
        AccentTheme.tintSwitch(swShowSplash, this);
        AccentTheme.tintSwitch(swSnowBg, this);
        AccentTheme.tintSwitch(swHaptics, this);
        AccentTheme.tintSwitch(swUiSounds, this);
        AccentTheme.tintSwitch(swLiteMode, this);
        AccentTheme.tintSeekBar(seekParticleDensity, this);
        updateFolderChips(AppSettings.getSaveFolder(this));
        updateBitrateChips(AppSettings.getMp3Bitrate(this));
        updateParticleUi();
    }

    private void loadState() {
        updateFolderChips(AppSettings.getSaveFolder(this));
        updateBitrateChips(AppSettings.getMp3Bitrate(this));
        updateAppIconUI(AppSettings.getAppIcon(this));
        swWifiOnly.setChecked(AppSettings.isWifiOnly(this));
        swAutoPaste.setChecked(AppSettings.isAutoPaste(this));
        swShowSplash.setChecked(!AppSettings.isSkipSplash(this));
        swSnowBg.setChecked(AppSettings.isSnowEnabled(this));
        updateParticleUi();
        swHaptics.setChecked(AppSettings.isHapticsEnabled(this));
        swUiSounds.setChecked(AppSettings.isUiSoundsEnabled(this));
        if (swLiteMode != null) swLiteMode.setChecked(AppSettings.isLiteMode(this));
        AccentTheme.tintSeekBar(seekParticleDensity, this);
    }

    private void wireEvents() {
        findViewById(R.id.btnSettingsBack).setOnClickListener(v -> finishSmooth());

        chipDownload.setOnClickListener(v -> selectFolder("Download"));
        chipMovies.setOnClickListener(v -> selectFolder("Movies"));
        chipMusic.setOnClickListener(v -> selectFolder("Music"));

        chip128.setOnClickListener(v -> selectBitrate(128));
        chip192.setOnClickListener(v -> selectBitrate(192));
        chip320.setOnClickListener(v -> selectBitrate(320));

        if (iconSlotDefault != null) {
            iconSlotDefault.setOnClickListener(v -> selectAppIcon("default"));
            iconSlotSilver.setOnClickListener(v -> selectAppIcon("silver"));
            iconSlotCrimson.setOnClickListener(v -> selectAppIcon("crimson"));
            iconSlotCyan.setOnClickListener(v -> selectAppIcon("cyan"));
        }

        swWifiOnly.setOnCheckedChangeListener((b, checked) -> AppSettings.setWifiOnly(this, checked));
        swAutoPaste.setOnCheckedChangeListener((b, checked) -> AppSettings.setAutoPaste(this, checked));
        swShowSplash.setOnCheckedChangeListener((b, checked) -> AppSettings.setSkipSplash(this, !checked));
        swSnowBg.setOnCheckedChangeListener((b, checked) -> {
            AppSettings.setSnowEnabled(this, checked);
            updateSnowState(checked);
            if (particlePickerPanel != null) {
                particlePickerPanel.setVisibility(checked ? View.VISIBLE : View.GONE);
            }
        });
        if (chipParticleSnow != null) {
            chipParticleSnow.setOnClickListener(v -> selectParticleStyle("snow", v));
            chipParticleEmbers.setOnClickListener(v -> selectParticleStyle("embers", v));
            chipParticleStars.setOnClickListener(v -> selectParticleStyle("stars", v));
            chipParticleRain.setOnClickListener(v -> selectParticleStyle("rain", v));
            seekParticleDensity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    int pct = 25 + progress;
                    if (tvParticleDensity != null) tvParticleDensity.setText(pct + "%");
                    if (fromUser) {
                        AppSettings.setParticleDensity(SettingsActivity.this, pct);
                        if (settingsSnowBg != null) settingsSnowBg.reloadPreferences();
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar sb) {}
                @Override public void onStopTrackingTouch(SeekBar sb) { UiFeedback.tap(sb); }
            });
        }
        swHaptics.setOnCheckedChangeListener((b, checked) -> {
            AppSettings.setHapticsEnabled(this, checked);
            if (checked) UiFeedback.snap(b);
        });
        swUiSounds.setOnCheckedChangeListener((b, checked) -> {
            AppSettings.setUiSoundsEnabled(this, checked);
            if (checked) UiFeedback.success(this);
        });
        if (swLiteMode != null) {
            swLiteMode.setOnCheckedChangeListener((b, checked) -> {
                AppSettings.setLiteMode(this, checked);
                if (settingsSnowBg != null) settingsSnowBg.reloadPreferences();
                UiFeedback.tap(b);
                toast(checked ? "Lite mode ON — lighter particles & AI caps" : "Lite mode OFF — full visual fidelity");
            });
            View rowLite = findViewById(R.id.rowLiteMode);
            if (rowLite != null) rowLite.setOnClickListener(v -> swLiteMode.setChecked(!swLiteMode.isChecked()));
        }
        View aboutCard = findViewById(R.id.aboutVersionCard);
        if (aboutCard != null) {
            aboutCard.setOnClickListener(v -> openWhatsNewViewer());
        }

        findViewById(R.id.rowWifiOnly).setOnClickListener(v -> swWifiOnly.setChecked(!swWifiOnly.isChecked()));
        findViewById(R.id.rowAutoPaste).setOnClickListener(v -> swAutoPaste.setChecked(!swAutoPaste.isChecked()));
        findViewById(R.id.rowSplashAnim).setOnClickListener(v -> swShowSplash.setChecked(!swShowSplash.isChecked()));
        findViewById(R.id.rowSnowBg).setOnClickListener(v -> swSnowBg.setChecked(!swSnowBg.isChecked()));
        findViewById(R.id.rowHaptics).setOnClickListener(v -> swHaptics.setChecked(!swHaptics.isChecked()));
        findViewById(R.id.rowUiSounds).setOnClickListener(v -> swUiSounds.setChecked(!swUiSounds.isChecked()));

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

        View rowFeatures = findViewById(R.id.rowFeatureShowcase);
        if (rowFeatures != null) {
            rowFeatures.setOnTouchListener((v, ev) -> {
                if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(0.98f).scaleY(0.98f).setDuration(90).start();
                } else if (ev.getActionMasked() == MotionEvent.ACTION_UP || ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(180)
                            .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f)).start();
                }
                return false;
            });
            rowFeatures.setOnClickListener(v -> startActivity(new android.content.Intent(this, FeatureShowcaseActivity.class)));
        }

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

        View rowUpdate = findViewById(R.id.rowCheckAppUpdate);
        if (rowUpdate != null) {
            rowUpdate.setOnTouchListener((v, ev) -> {
                if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(0.98f).scaleY(0.98f).setDuration(90).start();
                } else if (ev.getActionMasked() == MotionEvent.ACTION_UP || ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(180)
                            .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f)).start();
                }
                return false;
            });
            rowUpdate.setOnClickListener(v -> {
                if (cachedAvailableRelease != null && !checkingUpdate) {
                    openUpdateDialog(cachedAvailableRelease, AppUpdater.getCurrentVersion(this));
                } else {
                    checkForAppUpdate();
                }
            });
        }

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

    private void refreshUpdateMetaLabel() {
        if (tvAppUpdateMeta == null) return;
        long last = AppSettings.getLastUpdateCheckMs(this);
        if (last <= 0L) {
            tvAppUpdateMeta.setText("GitHub · XYZ-HUB-TEAM");
            return;
        }
        long diffMin = Math.max(0L, (System.currentTimeMillis() - last) / 60000L);
        String ago;
        if (diffMin < 1L) ago = "Just now";
        else if (diffMin < 60L) ago = diffMin + "m ago";
        else if (diffMin < 1440L) ago = (diffMin / 60L) + "h ago";
        else ago = (diffMin / 1440L) + "d ago";
        tvAppUpdateMeta.setText("Checked " + ago + " · GitHub");
    }

    private void startUpdateCardAnimations() {
        stopUpdateCardAnimations();
        if (updateCardPulseRing != null) updateCardPulseRing.setMode(UpdatePulseRingView.MODE_SCANNING);
        if (rowCheckAppUpdate != null) rowCheckAppUpdate.setBackgroundResource(R.drawable.bg_update_card_glow);
        if (ivAppUpdateIcon != null) {
            ivAppUpdateIcon.setImageResource(R.drawable.ic_refresh);
            ivAppUpdateIcon.setColorFilter(0xFFFFFFFF);
            updateSpinAnim = ObjectAnimator.ofFloat(ivAppUpdateIcon, "rotation", 0f, 360f);
            updateSpinAnim.setDuration(900);
            updateSpinAnim.setRepeatCount(ValueAnimator.INFINITE);
            updateSpinAnim.setInterpolator(new LinearInterpolator());
            updateSpinAnim.start();
        }
        if (updateScanBeam != null && updateCardFrame != null) {
            updateScanBeam.setVisibility(View.VISIBLE);
            updateScanBeam.setAlpha(0f);
            updateScanBeam.animate().alpha(1f).setDuration(180).start();
            updateCardFrame.post(() -> {
                if (!checkingUpdate || updateScanBeam == null || updateCardFrame == null) return;
                int w = updateCardFrame.getWidth();
                int bw = updateScanBeam.getWidth();
                if (w <= 0) return;
                float inset = 18f * getResources().getDisplayMetrics().density;
                float endX = Math.max(0f, w - bw - inset * 2f);
                if (updateBeamAnim != null) updateBeamAnim.cancel();
                updateBeamAnim = ObjectAnimator.ofFloat(updateScanBeam, "translationX", 0f, endX);
                updateBeamAnim.setDuration(980);
                updateBeamAnim.setRepeatMode(ValueAnimator.REVERSE);
                updateBeamAnim.setRepeatCount(ValueAnimator.INFINITE);
                updateBeamAnim.setInterpolator(new PathInterpolator(0.37f, 0f, 0.63f, 1f));
                updateBeamAnim.start();
            });
        }
        if (updateStatusDot != null) {
            updateStatusDot.setBackgroundTintList(ColorStateList.valueOf(0xFFFFFFFF));
            updatePulseAnim = ObjectAnimator.ofFloat(updateStatusDot, "alpha", 0.35f, 1f);
            updatePulseAnim.setDuration(480);
            updatePulseAnim.setRepeatMode(ValueAnimator.REVERSE);
            updatePulseAnim.setRepeatCount(ValueAnimator.INFINITE);
            updatePulseAnim.start();
        }
    }

    private void stopUpdateCardAnimations() {
        if (updateSpinAnim != null) {
            updateSpinAnim.cancel();
            updateSpinAnim = null;
        }
        if (ivAppUpdateIcon != null) ivAppUpdateIcon.setRotation(0f);
        if (updateBeamAnim != null) {
            updateBeamAnim.cancel();
            updateBeamAnim = null;
        }
        if (updatePulseAnim != null) {
            updatePulseAnim.cancel();
            updatePulseAnim = null;
        }
        if (updateStatusDot != null) updateStatusDot.setAlpha(1f);
        if (updateScanBeam != null && updateScanBeam.getVisibility() == View.VISIBLE) {
            updateScanBeam.animate().alpha(0f).setDuration(200).withEndAction(() -> {
                if (updateScanBeam != null) updateScanBeam.setVisibility(View.GONE);
            }).start();
        }
    }

    private void pulseReadyHalo() {
        if (updateIconGlow == null) return;
        updateIconGlow.animate().cancel();
        updateIconGlow.setAlpha(0.75f);
        updateIconGlow.setScaleX(0.9f);
        updateIconGlow.setScaleY(0.9f);
        updateIconGlow.animate().alpha(0.22f).scaleX(1.18f).scaleY(1.18f).setDuration(900)
                .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f)).start();
    }

    private void checkForAppUpdate() {
        if (checkingUpdate) return;
        UiFeedback.snap(updateCardFrame);
        checkingUpdate = true;
        cachedAvailableRelease = null;
        if (tvAppUpdateSub != null) tvAppUpdateSub.setText("Checking GitHub Releases…");
        if (tvAppUpdateBadge != null) {
            tvAppUpdateBadge.setText("Scanning");
            tvAppUpdateBadge.setBackgroundResource(R.drawable.bg_badge);
            tvAppUpdateBadge.setTextColor(getColor(R.color.accent_silver));
        }
        if (btnCheckUpdatePill != null) {
            btnCheckUpdatePill.setText("Checking…");
            btnCheckUpdatePill.setBackgroundResource(R.drawable.bg_btn_secondary);
            btnCheckUpdatePill.setTextColor(getColor(R.color.text_secondary));
        }
        startUpdateCardAnimations();

        ioPool.execute(() -> {
            try {
                String currentVer = AppUpdater.getCurrentVersion(getApplicationContext());
                AppUpdater.ReleaseInfo info = AppUpdater.fetchLatestRelease(getApplicationContext());
                AppSettings.markUpdateChecked(getApplicationContext());
                AppSettings.saveCachedChangelog(getApplicationContext(), info.tagName, info.body);
                boolean newer = AppUpdater.isNewerVersion(info.tagName, currentVer);
                mainHandler.post(() -> {
                    checkingUpdate = false;
                    stopUpdateCardAnimations();
                    refreshUpdateMetaLabel();
                    if (isFinishing() || isDestroyed()) return;
                    if (newer) {
                        cachedAvailableRelease = info;
                        UiFeedback.success(this);
                        if (updateCardPulseRing != null) updateCardPulseRing.setMode(UpdatePulseRingView.MODE_AVAILABLE);
                        if (rowCheckAppUpdate != null) rowCheckAppUpdate.setBackgroundResource(R.drawable.bg_update_card_glow);
                        if (ivAppUpdateIcon != null) {
                            ivAppUpdateIcon.setImageResource(R.drawable.ic_download);
                            ivAppUpdateIcon.setColorFilter(0xFFFFFFFF);
                        }
                        if (updateStatusDot != null) {
                            updateStatusDot.setBackgroundTintList(ColorStateList.valueOf(0xFFFFFFFF));
                        }
                        if (tvAppUpdateSub != null) {
                            tvAppUpdateSub.setText("v" + info.versionName + " ready to download");
                        }
                        if (tvAppUpdateBadge != null) {
                            tvAppUpdateBadge.setText("NEW");
                            tvAppUpdateBadge.setBackgroundResource(R.drawable.bg_chip_active);
                            tvAppUpdateBadge.setTextColor(getColor(R.color.chip_active_text));
                        }
                        if (btnCheckUpdatePill != null) {
                            btnCheckUpdatePill.setText("Update");
                            btnCheckUpdatePill.setBackgroundResource(R.drawable.bg_btn_primary);
                            btnCheckUpdatePill.setTextColor(getColor(R.color.accent_ink));
                        }
                        pulseReadyHalo();
                        openUpdateDialog(info, currentVer);
                    } else {
                        UiFeedback.success(this);
                        if (updateCardPulseRing != null) updateCardPulseRing.setMode(UpdatePulseRingView.MODE_LATEST);
                        if (rowCheckAppUpdate != null) rowCheckAppUpdate.setBackgroundResource(R.drawable.bg_update_card);
                        if (ivAppUpdateIcon != null) {
                            ivAppUpdateIcon.setImageResource(R.drawable.ic_check);
                            ivAppUpdateIcon.setColorFilter(getColor(R.color.status_ok));
                        }
                        if (updateStatusDot != null) {
                            updateStatusDot.setBackgroundTintList(ColorStateList.valueOf(getColor(R.color.status_ok)));
                        }
                        if (tvAppUpdateSub != null) {
                            tvAppUpdateSub.setText("You're on the latest release");
                        }
                        if (tvAppUpdateBadge != null) {
                            tvAppUpdateBadge.setText("Latest");
                            tvAppUpdateBadge.setBackgroundResource(R.drawable.bg_badge);
                            tvAppUpdateBadge.setTextColor(getColor(R.color.status_ok));
                        }
                        if (btnCheckUpdatePill != null) {
                            btnCheckUpdatePill.setText("Recheck");
                            btnCheckUpdatePill.setBackgroundResource(R.drawable.bg_btn_secondary);
                            btnCheckUpdatePill.setTextColor(getColor(R.color.text_primary));
                        }
                        if (updateIconGlow != null) {
                            updateIconGlow.setAlpha(0f);
                        }
                        toast("Sensei Down v" + currentVer + " is up to date");
                    }
                });
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : "Unable to reach GitHub.";
                mainHandler.post(() -> {
                    checkingUpdate = false;
                    stopUpdateCardAnimations();
                    if (isFinishing() || isDestroyed()) return;
                    if (updateCardPulseRing != null) updateCardPulseRing.setMode(UpdatePulseRingView.MODE_ERROR);
                    if (rowCheckAppUpdate != null) rowCheckAppUpdate.setBackgroundResource(R.drawable.bg_update_card);
                    if (ivAppUpdateIcon != null) {
                        ivAppUpdateIcon.setImageResource(R.drawable.ic_refresh);
                        ivAppUpdateIcon.setColorFilter(getColor(R.color.accent_silver));
                    }
                    if (updateStatusDot != null) {
                        updateStatusDot.setBackgroundTintList(ColorStateList.valueOf(getColor(R.color.status_danger)));
                    }
                    if (tvAppUpdateSub != null) tvAppUpdateSub.setText("Check failed — tap to retry");
                    if (tvAppUpdateBadge != null) {
                        tvAppUpdateBadge.setText("Offline");
                        tvAppUpdateBadge.setBackgroundResource(R.drawable.bg_badge);
                        tvAppUpdateBadge.setTextColor(getColor(R.color.status_danger));
                    }
                    if (btnCheckUpdatePill != null) {
                        btnCheckUpdatePill.setText("Retry");
                        btnCheckUpdatePill.setBackgroundResource(R.drawable.bg_btn_secondary);
                        btnCheckUpdatePill.setTextColor(getColor(R.color.text_primary));
                    }
                    toast(msg);
                });
            }
        });
    }

    private void openUpdateDialog(AppUpdater.ReleaseInfo info, String currentVer) {
        activeUpdateCancel = UpdateDialogHelper.show(this, ioPool, info, currentVer, new UpdateDialogHelper.Listener() {
            @Override
            public void onLater() {
                // Keep the card glowing with the Update pill so user can install anytime
            }

            @Override
            public void onPendingInstallPermission(File apkFile) {
                pendingInstallApk = apkFile;
            }
        });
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
        UiFeedback.tap(tvSavePathPreview);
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
        UiFeedback.tap(chip192);
    }

    private void selectParticleStyle(String style, View v) {
        AppSettings.setParticleStyle(this, style);
        if (!AppSettings.isSnowEnabled(this)) {
            AppSettings.setSnowEnabled(this, true);
            swSnowBg.setChecked(true);
            updateSnowState(true);
        }
        updateParticleUi();
        if (settingsSnowBg != null) {
            settingsSnowBg.reloadPreferences();
            settingsSnowBg.addBreezeImpulse(48f, -12f);
        }
        UiFeedback.snap(v);
    }

    private void updateParticleUi() {
        boolean on = AppSettings.isSnowEnabled(this);
        if (particlePickerPanel != null) {
            particlePickerPanel.setVisibility(on ? View.VISIBLE : View.GONE);
        }
        String st = AppSettings.getParticleStyle(this);
        if (chipParticleSnow != null) {
            styleChip(chipParticleSnow, "snow".equals(st));
            styleChip(chipParticleEmbers, "embers".equals(st));
            styleChip(chipParticleStars, "stars".equals(st));
            styleChip(chipParticleRain, "rain".equals(st));
        }
        int pct = AppSettings.getParticleDensity(this);
        if (seekParticleDensity != null) seekParticleDensity.setProgress(Math.max(0, Math.min(125, pct - 25)));
        if (tvParticleDensity != null) tvParticleDensity.setText(pct + "%");
    }

    private void selectAppIcon(String key) {
        String current = AppSettings.getAppIcon(this);
        if (key.equals(current)) return;
        UiFeedback.snap(iconSlotDefault);
        AppSettings.setAppIcon(this, key);
        updateAppIconUI(key);

        String pkg = getPackageName();
        String[] keys = {"default", "silver", "crimson", "cyan"};
        String[] aliases = {".LauncherDefault", ".LauncherSilver", ".LauncherCrimson", ".LauncherCyan"};
        PackageManager pm = getPackageManager();
        // Enable the new launcher alias FIRST, then disable all others cleanly
        for (int i = 0; i < keys.length; i++) {
            if (keys[i].equals(key)) {
                pm.setComponentEnabledSetting(
                        new ComponentName(pkg, pkg + aliases[i]),
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP
                );
            }
        }
        for (int i = 0; i < keys.length; i++) {
            if (!keys[i].equals(key)) {
                pm.setComponentEnabledSetting(
                        new ComponentName(pkg, pkg + aliases[i]),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                );
            }
        }
        String label = "default".equals(key) ? "Obsidian"
                : "silver".equals(key) ? "Silver"
                : "crimson".equals(key) ? "Crimson" : "Cyan";
        toast("App icon set to " + label + " (launcher updates shortly)");
    }

    private void updateAppIconUI(String activeKey) {
        if (iconSlotDefault == null) return;
        styleIconSlot(iconSlotDefault, tvIconDefault, "default".equals(activeKey));
        styleIconSlot(iconSlotSilver, tvIconSilver, "silver".equals(activeKey));
        styleIconSlot(iconSlotCrimson, tvIconCrimson, "crimson".equals(activeKey));
        styleIconSlot(iconSlotCyan, tvIconCyan, "cyan".equals(activeKey));
    }

    private void styleIconSlot(View slot, TextView label, boolean active) {
        slot.setBackgroundResource(active ? R.drawable.bg_icon_slot_active : R.drawable.bg_icon_slot_idle);
        label.setTextColor(getColor(active ? R.color.text_primary : R.color.text_secondary));
    }

    private void updateBitrateChips(int kbps) {
        styleChip(chip128, kbps == 128);
        styleChip(chip192, kbps == 192);
        styleChip(chip320, kbps == 320);
    }

    private void styleChip(TextView tv, boolean active) {
        AccentTheme.styleChip(tv, active, this);
    }

    private void openWhatsNewViewer() {
        String curVer = AppUpdater.getCurrentVersion(this);
        String cachedTag = AppSettings.getCachedChangelogTag(this);
        String cachedBody = AppSettings.getCachedChangelogBody(this);
        if (cachedBody != null && !cachedBody.trim().isEmpty()) {
            AppUpdater.ReleaseInfo localInfo = new AppUpdater.ReleaseInfo();
            localInfo.tagName = !cachedTag.isEmpty() ? cachedTag : ("v" + curVer);
            localInfo.versionName = localInfo.tagName.replaceFirst("^[vV]", "");
            localInfo.title = "Sensei Down " + localInfo.tagName;
            localInfo.body = cachedBody;
            UpdateDialogHelper.showChangelogViewer(this, ioPool, localInfo, curVer);
            return;
        }
        toast("Fetching release notes…");
        ioPool.execute(() -> {
            try {
                AppUpdater.ReleaseInfo info = AppUpdater.fetchLatestRelease(getApplicationContext());
                AppSettings.saveCachedChangelog(getApplicationContext(), info.tagName, info.body);
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (AppUpdater.isNewerVersion(info.tagName, curVer)) {
                        openUpdateDialog(info, curVer);
                    } else {
                        UpdateDialogHelper.showChangelogViewer(this, ioPool, info, curVer);
                    }
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    AppUpdater.ReleaseInfo fallback = new AppUpdater.ReleaseInfo();
                    fallback.tagName = "v" + curVer;
                    fallback.versionName = curVer;
                    fallback.title = "Sensei Down v" + curVer;
                    fallback.body = "### What's New\n"
                            + "- **Watch-Later Bookmarks & Link History:** Save links without downloading and re-grab any past download.\n"
                            + "- **OLED Accent Theme Picker:** 6 accent tints including Silver, Cyan, Emerald, Crimson, Amber & Sakura.\n"
                            + "- **Interactive Empty-State Orbits:** Subtle pulsing ring animation inside Library.\n"
                            + "- **Lite Mode:** Smooth low-end phone optimization toggle.\n"
                            + "- **Auto-Updater Fix:** Pinned Download & Install buttons across all screen sizes.";
                    UpdateDialogHelper.showChangelogViewer(this, ioPool, fallback, curVer);
                });
            }
        });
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
