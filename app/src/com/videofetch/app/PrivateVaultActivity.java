package com.videofetch.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Insets;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.hardware.fingerprint.FingerprintManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PrivateVaultActivity extends Activity {
    private static final int REQ_IMPORT_MEDIA = 409;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioPool = Executors.newSingleThreadExecutor();

    private SnowBackgroundView vaultSnowBg;
    private View vaultContentPane, vaultPinPane, vaultEmptyPane, btnVaultBiometric;
    private LinearLayout vaultListContainer;
    private TextView tvVaultStats, tvPinTitle, tvPinSubtitle;
    private View pinDotsRow;
    private final View[] pinDots = new View[4];

    private final StringBuilder pinBuf = new StringBuilder();
    private String pendingNewPin = null;
    private int pinMode = 0; // 0=unlock, 1=create, 2=confirm
    private boolean unlocked = false;
    private boolean biometricAutoPrompted = false;
    private CancellationSignal bioCancelSignal = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Block screenshots & hide vault contents in Android Recent Apps switcher
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_vault);
        applySafeInsets();
        bindViews();
        wireEvents();
        enterPinGate(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean snowOn = AppSettings.isSnowEnabled(this);
        if (vaultSnowBg != null) {
            vaultSnowBg.setVisibility(snowOn ? View.VISIBLE : View.GONE);
            vaultSnowBg.setRunning(snowOn);
        }
        if (unlocked) refreshVaultList();
    }

    private static volatile boolean returningFromVault = false;

    public static boolean consumeReturningFlag() {
        boolean r = returningFromVault;
        returningFromVault = false;
        return r;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (isFinishing()) {
            returningFromVault = true;
        }
        cancelBiometricPrompt();
        if (vaultSnowBg != null) {
            vaultSnowBg.saveSkyState();
            vaultSnowBg.setRunning(false);
        }
    }

    @Override
    protected void onDestroy() {
        cancelBiometricPrompt();
        ioPool.shutdownNow();
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        finishSmooth();
    }

    private void finishSmooth() {
        returningFromVault = true;
        if (vaultSnowBg != null) vaultSnowBg.saveSkyState();
        finish();
        overridePendingTransition(0, 0);
    }

    private void applySafeInsets() {
        View root = findViewById(R.id.vaultRoot);
        if (root == null) return;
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
            v.setPadding(left, top, right, bottom);
            return insets;
        });
    }

    private void bindViews() {
        vaultSnowBg = findViewById(R.id.vaultSnowBg);
        vaultContentPane = findViewById(R.id.vaultContentPane);
        vaultPinPane = findViewById(R.id.vaultPinPane);
        vaultEmptyPane = findViewById(R.id.vaultEmptyPane);
        btnVaultBiometric = findViewById(R.id.btnVaultBiometric);
        vaultListContainer = findViewById(R.id.vaultListContainer);
        tvVaultStats = findViewById(R.id.tvVaultStats);
        tvPinTitle = findViewById(R.id.tvPinTitle);
        tvPinSubtitle = findViewById(R.id.tvPinSubtitle);
        pinDotsRow = findViewById(R.id.pinDotsRow);
        pinDots[0] = findViewById(R.id.pinDot0);
        pinDots[1] = findViewById(R.id.pinDot1);
        pinDots[2] = findViewById(R.id.pinDot2);
        pinDots[3] = findViewById(R.id.pinDot3);
    }

    private void wireEvents() {
        findViewById(R.id.btnVaultBack).setOnClickListener(v -> finishSmooth());
        findViewById(R.id.btnVaultAdd).setOnClickListener(v -> showAddMenu());
        findViewById(R.id.btnVaultMenu).setOnClickListener(v -> showVaultMenu());
        if (btnVaultBiometric != null) {
            applyPress(btnVaultBiometric);
            btnVaultBiometric.setOnClickListener(v -> promptBiometrics());
        }
        findViewById(R.id.pinBtnCancel).setOnClickListener(v -> {
            if (unlocked && (pinMode == 1 || pinMode == 2)) {
                showUnlockedVault();
            } else {
                finishSmooth();
            }
        });
        findViewById(R.id.pinBtnDel).setOnClickListener(v -> {
            if (pinBuf.length() > 0) {
                pinBuf.deleteCharAt(pinBuf.length() - 1);
                renderPinDots();
            }
        });

        int[] keyIds = new int[]{
                R.id.pinKey0, R.id.pinKey1, R.id.pinKey2, R.id.pinKey3, R.id.pinKey4,
                R.id.pinKey5, R.id.pinKey6, R.id.pinKey7, R.id.pinKey8, R.id.pinKey9
        };
        for (int digit = 0; digit < keyIds.length; digit++) {
            final int d = digit;
            View key = findViewById(keyIds[digit]);
            applyPress(key);
            key.setOnClickListener(v -> onDigitPressed(d));
        }
    }

    private void enterPinGate(boolean forceCreate) {
        pinBuf.setLength(0);
        pendingNewPin = null;
        if (forceCreate || !PrivateVaultStore.hasPin(this)) {
            pinMode = 1;
            tvPinTitle.setText("SET VAULT PIN");
            tvPinSubtitle.setText("Create a 4-digit PIN to protect your vault");
        } else {
            pinMode = 0;
            tvPinTitle.setText("PRIVATE VAULT");
            tvPinSubtitle.setText("Enter your 4-digit PIN");
        }
        renderPinDots();
        updateBiometricButton();
        vaultPinPane.setVisibility(View.VISIBLE);
        if (!unlocked) {
            vaultContentPane.setVisibility(View.GONE);
            vaultPinPane.setAlpha(0f);
            vaultPinPane.setScaleX(0.88f);
            vaultPinPane.setScaleY(0.88f);
            vaultPinPane.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(340)
                    .setInterpolator(new PathInterpolator(0.16f, 1.0f, 0.3f, 1.0f))
                    .start();
            if (pinMode == 0 && !biometricAutoPrompted && shouldOfferBiometrics()) {
                biometricAutoPrompted = true;
                mainHandler.postDelayed(this::promptBiometrics, 260);
            }
        } else {
            vaultPinPane.setAlpha(1f);
            vaultPinPane.setScaleX(1f);
            vaultPinPane.setScaleY(1f);
        }
    }

    @SuppressWarnings("deprecation")
    private boolean canUseBiometrics() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                BiometricManager bm = getSystemService(BiometricManager.class);
                if (bm == null) return false;
                int res = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG
                        | BiometricManager.Authenticators.BIOMETRIC_WEAK);
                return res == BiometricManager.BIOMETRIC_SUCCESS;
            } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                BiometricManager bm = getSystemService(BiometricManager.class);
                return bm != null && bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
            } else {
                if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)) return false;
                FingerprintManager fm = getSystemService(FingerprintManager.class);
                return fm != null && fm.isHardwareDetected() && fm.hasEnrolledFingerprints();
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean shouldOfferBiometrics() {
        return PrivateVaultStore.hasPin(this)
                && PrivateVaultStore.isBiometricEnabled(this)
                && canUseBiometrics();
    }

    private void updateBiometricButton() {
        if (btnVaultBiometric == null) return;
        boolean show = (pinMode == 0 && shouldOfferBiometrics());
        btnVaultBiometric.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void promptBiometrics() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !shouldOfferBiometrics()) return;
        cancelBiometricPrompt();
        try {
            bioCancelSignal = new CancellationSignal();
            BiometricPrompt prompt = new BiometricPrompt.Builder(this)
                    .setTitle("Unlock Private Vault")
                    .setSubtitle("Touch fingerprint sensor or use biometrics")
                    .setNegativeButton("Use PIN", getMainExecutor(), (d, w) -> {})
                    .build();
            prompt.authenticate(bioCancelSignal, getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                    super.onAuthenticationSucceeded(result);
                    bioCancelSignal = null;
                    if (!unlocked && !isFinishing()) {
                        unlocked = true;
                        showUnlockedVault();
                    }
                }

                @Override
                public void onAuthenticationError(int errorCode, CharSequence errString) {
                    super.onAuthenticationError(errorCode, errString);
                    bioCancelSignal = null;
                }

                @Override
                public void onAuthenticationFailed() {
                    super.onAuthenticationFailed();
                    if (pinDotsRow != null) {
                        pinDotsRow.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    }
                }
            });
        } catch (Throwable t) {
            bioCancelSignal = null;
            toast("Fingerprint prompt unavailable — use PIN");
        }
    }

    private void cancelBiometricPrompt() {
        if (bioCancelSignal != null) {
            try {
                bioCancelSignal.cancel();
            } catch (Throwable ignored) {
            }
            bioCancelSignal = null;
        }
    }

    private void onDigitPressed(int d) {
        if (pinBuf.length() >= 4) return;
        pinBuf.append(d);
        pinDotsRow.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        renderPinDots();
        if (pinBuf.length() == 4) {
            final String entered = pinBuf.toString();
            mainHandler.postDelayed(() -> handleFullPin(entered), 120);
        }
    }

    private void handleFullPin(String entered) {
        if (pinMode == 0) {
            if (PrivateVaultStore.verifyPin(this, entered)) {
                unlocked = true;
                showUnlockedVault();
            } else {
                shakePinError("Wrong PIN — try again");
            }
        } else if (pinMode == 1) {
            pendingNewPin = entered;
            pinBuf.setLength(0);
            pinMode = 2;
            tvPinTitle.setText("CONFIRM PIN");
            tvPinSubtitle.setText("Re-enter your 4-digit PIN");
            renderPinDots();
        } else if (pinMode == 2) {
            if (entered.equals(pendingNewPin)) {
                PrivateVaultStore.setPin(this, entered);
                unlocked = true;
                toast("Vault PIN saved");
                showUnlockedVault();
            } else {
                pendingNewPin = null;
                pinMode = 1;
                tvPinTitle.setText("SET VAULT PIN");
                shakePinError("PINs didn't match — try again");
            }
        }
    }

    private void shakePinError(String msg) {
        pinBuf.setLength(0);
        renderPinDots();
        tvPinSubtitle.setText(msg);
        tvPinSubtitle.setTextColor(getColor(R.color.status_danger));
        pinDotsRow.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        float d = getResources().getDisplayMetrics().density;
        pinDotsRow.animate().translationX(-12f * d).setDuration(55)
                .withEndAction(() -> pinDotsRow.animate().translationX(12f * d).setDuration(60)
                        .withEndAction(() -> pinDotsRow.animate().translationX(-6f * d).setDuration(55)
                                .withEndAction(() -> pinDotsRow.animate().translationX(0f).setDuration(60).start())
                                .start())
                        .start())
                .start();
        mainHandler.postDelayed(() -> tvPinSubtitle.setTextColor(getColor(R.color.text_secondary)), 1400);
    }

    private void renderPinDots() {
        for (int i = 0; i < 4; i++) {
            final View dot = pinDots[i];
            boolean filled = i < pinBuf.length();
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            if (filled) {
                gd.setColor(0xFFFFFFFF);
            } else {
                gd.setColor(0x00000000);
                gd.setStroke(dp(1.5f), 0x55FFFFFF);
            }
            dot.setBackground(gd);
            if (filled) {
                dot.animate().scaleX(1.18f).scaleY(1.18f).setDuration(80)
                        .withEndAction(() -> dot.animate().scaleX(1f).scaleY(1f).setDuration(100).start())
                        .start();
            }
        }
    }

    private void showUnlockedVault() {
        cancelBiometricPrompt();
        vaultContentPane.setVisibility(View.VISIBLE);
        vaultContentPane.setAlpha(0f);
        vaultContentPane.setScaleX(0.96f);
        vaultContentPane.setScaleY(0.96f);
        vaultContentPane.animate()
                .alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(260)
                .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f))
                .start();
        vaultPinPane.animate().alpha(0f).setDuration(180)
                .withEndAction(() -> vaultPinPane.setVisibility(View.GONE))
                .start();
        refreshVaultList();
    }

    private void showVaultMenu() {
        final boolean bioSupported = canUseBiometrics();
        final boolean bioOn = PrivateVaultStore.isBiometricEnabled(this);
        List<String> list = new ArrayList<>();
        if (bioSupported) {
            list.add("Fingerprint unlock: " + (bioOn ? "ON" : "OFF"));
        }
        list.add("Change PIN");
        list.add("Lock and exit");
        String[] opts = list.toArray(new String[0]);
        new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle("Vault Options")
                .setItems(opts, (d, which) -> {
                    String picked = opts[which];
                    if (picked.startsWith("Fingerprint unlock:")) {
                        boolean next = !bioOn;
                        PrivateVaultStore.setBiometricEnabled(this, next);
                        toast("Fingerprint unlock " + (next ? "enabled" : "disabled"));
                    } else if ("Change PIN".equals(picked)) {
                        enterPinGate(true);
                    } else {
                        finishSmooth();
                    }
                })
                .show();
    }

    private void showAddMenu() {
        String[] opts = new String[]{"Move from Library (hide)", "Import from Phone"};
        new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle("Add to Private Vault")
                .setItems(opts, (d, which) -> {
                    if (which == 0) {
                        showLibraryMoveDialog();
                    } else {
                        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        pick.addCategory(Intent.CATEGORY_OPENABLE);
                        pick.setType("*/*");
                        pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "image/*", "audio/*"});
                        try {
                            startActivityForResult(pick, REQ_IMPORT_MEDIA);
                        } catch (Throwable t) {
                            toast("File picker unavailable");
                        }
                    }
                })
                .show();
    }

    private void showLibraryMoveDialog() {
        List<DownloadItem> lib = HistoryStore.loadAll(this);
        if (lib.isEmpty()) {
            toast("Library is empty");
            return;
        }
        CharSequence[] labels = new CharSequence[lib.size()];
        boolean[] checked = new boolean[lib.size()];
        for (int i = 0; i < lib.size(); i++) {
            DownloadItem it = lib.get(i);
            labels[i] = (it.title != null ? it.title : it.fileName)
                    + (it.sizeBytes > 0 ? "  (" + UrlUtils.formatBytes(it.sizeBytes) + ")" : "");
        }
        new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle("Move to Vault")
                .setMultiChoiceItems(labels, checked, (d, idx, isChecked) -> checked[idx] = isChecked)
                .setPositiveButton("Hide Selected", (d, w) -> {
                    List<DownloadItem> picked = new ArrayList<>();
                    for (int i = 0; i < lib.size(); i++) {
                        if (checked[i]) picked.add(lib.get(i));
                    }
                    if (picked.isEmpty()) return;
                    toast("Moving " + picked.size() + " item" + (picked.size() > 1 ? "s" : "") + "…");
                    ioPool.execute(() -> {
                        int ok = 0;
                        for (DownloadItem src : picked) {
                            try {
                                PrivateVaultStore.moveFromLibrary(getApplicationContext(), src);
                                ok++;
                            } catch (Throwable ignored) {
                            }
                        }
                        final int moved = ok;
                        mainHandler.post(() -> {
                            refreshVaultList();
                            toast(moved > 0 ? ("Hidden " + moved + " item" + (moved > 1 ? "s" : "") + " in Vault") : "Could not move file");
                        });
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_IMPORT_MEDIA && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            toast("Importing privately…");
            ioPool.execute(() -> {
                try {
                    PrivateVaultStore.importFromUri(getApplicationContext(), uri);
                    mainHandler.post(() -> {
                        refreshVaultList();
                        toast("Saved privately in Vault");
                    });
                } catch (Throwable t) {
                    mainHandler.post(() -> toast("Import failed"));
                }
            });
        }
    }

    private void refreshVaultList() {
        List<DownloadItem> items = PrivateVaultStore.loadAll(this);
        long totalBytes = PrivateVaultStore.getTotalSizeBytes(items);
        tvVaultStats.setText(items.size() + " file" + (items.size() == 1 ? "" : "s")
                + (totalBytes > 0 ? " · " + UrlUtils.formatBytes(totalBytes) : "")
                + " · Hidden");

        vaultListContainer.removeAllViews();
        if (items.isEmpty()) {
            vaultEmptyPane.setVisibility(View.VISIBLE);
            return;
        }
        vaultEmptyPane.setVisibility(View.GONE);
        LayoutInflater inf = LayoutInflater.from(this);
        for (DownloadItem it : items) {
            View row = inf.inflate(R.layout.item_vault_media, vaultListContainer, false);
            clipRounded(row.findViewById(R.id.vaultThumbWrap), 10f);
            ImageView ivThumb = row.findViewById(R.id.ivVaultThumb);
            ImageView ivIcon = row.findViewById(R.id.ivVaultIcon);
            TextView tvDur = row.findViewById(R.id.tvVaultDur);
            TextView tvTitle = row.findViewById(R.id.tvVaultItemTitle);
            TextView tvMeta = row.findViewById(R.id.tvVaultItemMeta);

            tvTitle.setText(it.title != null && !it.title.isEmpty() ? it.title : it.fileName);
            StringBuilder meta = new StringBuilder();
            meta.append(it.isImage ? "Image" : it.isAudio ? "Audio" : "Video");
            if (it.sizeBytes > 0) meta.append(" · ").append(UrlUtils.formatBytes(it.sizeBytes));
            tvMeta.setText(meta.toString());

            if (it.durationSeconds > 0 && !it.isImage) {
                tvDur.setText(UrlUtils.formatDuration(it.durationSeconds));
                tvDur.setVisibility(View.VISIBLE);
            }

            ivIcon.setImageResource(it.isImage ? R.drawable.ic_image : it.isAudio ? R.drawable.ic_music : R.drawable.ic_video);
            if (it.thumbPath != null && new File(it.thumbPath).exists()) {
                ioPool.execute(() -> {
                    Bitmap bmp = BitmapFactory.decodeFile(it.thumbPath);
                    if (bmp != null) {
                        mainHandler.post(() -> {
                            ivThumb.setImageBitmap(bmp);
                            ivThumb.setVisibility(View.VISIBLE);
                            ivIcon.setVisibility(View.GONE);
                        });
                    }
                });
            }

            applyPress(row);
            row.setOnClickListener(v -> openPrivateItem(it));
            row.findViewById(R.id.btnVaultItemPlay).setOnClickListener(v -> openPrivateItem(it));
            row.findViewById(R.id.btnVaultItemMore).setOnClickListener(v -> showItemMenu(it, row));
            vaultListContainer.addView(row);
        }
    }

    private void openPrivateItem(DownloadItem it) {
        if (it.isImage) {
            showPrivateImageDialog(it);
            return;
        }
        Intent player = new Intent(this, MediaPlayerActivity.class);
        player.putExtra(MediaPlayerActivity.EXTRA_URI, it.contentUri);
        player.putExtra(MediaPlayerActivity.EXTRA_TITLE, it.title);
        player.putExtra(MediaPlayerActivity.EXTRA_MIME, it.mimeType);
        player.putExtra(MediaPlayerActivity.EXTRA_FORMAT, "Private");
        player.putExtra(MediaPlayerActivity.EXTRA_PLATFORM, "Vault");
        player.putExtra(MediaPlayerActivity.EXTRA_IS_AUDIO, it.isAudio);
        player.putExtra(MediaPlayerActivity.EXTRA_THUMB_PATH, it.thumbPath);
        player.putExtra(MediaPlayerActivity.EXTRA_IS_PRIVATE, true);
        startActivity(player);
        if (Build.VERSION.SDK_INT < 34) {
            overridePendingTransition(R.anim.player_enter, R.anim.main_recede_player);
        }
    }

    private void showPrivateImageDialog(DownloadItem it) {
        Dialog dlg = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        if (dlg.getWindow() != null) {
            dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        ImageView iv = new ImageView(this);
        iv.setBackgroundColor(0xFF000000);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap bmp = BitmapFactory.decodeFile(it.localPath);
        if (bmp != null) iv.setImageBitmap(bmp);
        iv.setOnClickListener(v -> dlg.dismiss());
        dlg.setContentView(iv);
        dlg.show();
    }

    private void showItemMenu(DownloadItem it, View row) {
        String[] opts = new String[]{
                it.isImage ? "View privately" : "Play privately",
                "Restore to Gallery / Library",
                "Delete forever"
        };
        new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle(it.title)
                .setItems(opts, (d, which) -> {
                    if (which == 0) {
                        openPrivateItem(it);
                    } else if (which == 1) {
                        ioPool.execute(() -> {
                            try {
                                PrivateVaultStore.restoreToLibrary(getApplicationContext(), it);
                                mainHandler.post(() -> {
                                    animateRemoveRow(row, () -> toast("Restored to Library"));
                                });
                            } catch (Throwable t) {
                                mainHandler.post(() -> toast("Restore failed"));
                            }
                        });
                    } else {
                        new AlertDialog.Builder(this, R.style.ObsidianDialog)
                                .setTitle("Delete permanently?")
                                .setMessage("Remove \"" + it.title + "\" from your Private Vault forever?")
                                .setPositiveButton("Delete", (d2, w2) -> {
                                    animateRemoveRow(row, () -> {
                                        PrivateVaultStore.deleteForever(getApplicationContext(), it.id);
                                        toast("Deleted forever");
                                    });
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    }
                })
                .show();
    }

    private void animateRemoveRow(View row, Runnable onEnd) {
        float shiftX = Math.max(dp(56), row.getWidth() * 0.28f);
        row.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        row.animate().translationX(shiftX).scaleX(0.94f).scaleY(0.94f).alpha(0f)
                .setDuration(220)
                .setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f))
                .start();
        final int startH = row.getHeight();
        final ViewGroup.LayoutParams rawLp = row.getLayoutParams();
        final ViewGroup.MarginLayoutParams mlp = (rawLp instanceof ViewGroup.MarginLayoutParams)
                ? (ViewGroup.MarginLayoutParams) rawLp : null;
        final int startBottom = mlp != null ? mlp.bottomMargin : 0;

        ValueAnimator collapse = ValueAnimator.ofFloat(1f, 0f);
        collapse.setStartDelay(45);
        collapse.setDuration(210);
        collapse.setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f));
        collapse.addUpdateListener(anim -> {
            float f = (Float) anim.getAnimatedValue();
            if (rawLp != null) {
                rawLp.height = Math.round(startH * f);
                if (mlp != null) mlp.bottomMargin = Math.round(startBottom * f);
                row.setLayoutParams(rawLp);
            }
        });
        collapse.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                row.setLayerType(View.LAYER_TYPE_NONE, null);
                onEnd.run();
                refreshVaultList();
            }
        });
        collapse.start();
    }

    private void clipRounded(View v, float radiusDp) {
        if (v == null) return;
        final float r = radiusDp * getResources().getDisplayMetrics().density;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    private void applyPress(View v) {
        v.setOnTouchListener((view, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.92f).scaleY(0.92f).setDuration(75).start();
            } else if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(new OvershootInterpolator(1.6f)).start();
            }
            return false;
        });
    }

    private int dp(float val) {
        return Math.round(val * getResources().getDisplayMetrics().density);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
