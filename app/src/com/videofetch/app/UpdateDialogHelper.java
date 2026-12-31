package com.videofetch.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shared custom Obsidian update modal used by both MainActivity (on app open)
 * and SettingsActivity (manual check). Shows formatted changelog, Later/Download
 * actions, and transitions seamlessly into a live in-dialog SHA-256 downloader.
 */
public class UpdateDialogHelper {
    public interface Listener {
        void onLater();
        void onPendingInstallPermission(File apkFile);
    }

    public static AtomicBoolean show(
            Activity activity,
            ExecutorService ioPool,
            AppUpdater.ReleaseInfo info,
            String currentVersion,
            Listener listener
    ) {
        final Handler main = new Handler(Looper.getMainLooper());
        final AtomicBoolean cancelFlag = new AtomicBoolean(false);
        final boolean[] downloading = new boolean[]{false};

        Dialog dlg = new Dialog(activity);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View root = LayoutInflater.from(activity).inflate(R.layout.dialog_app_update, null);
        dlg.setContentView(root);
        dlg.setCanceledOnTouchOutside(false);

        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.72f);
            int width = Math.min(
                    Math.round(activity.getResources().getDisplayMetrics().widthPixels * 0.91f),
                    Math.round(420f * activity.getResources().getDisplayMetrics().density)
            );
            win.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        View card = root.findViewById(R.id.updateDlgCard);
        ImageView ivIcon = root.findViewById(R.id.ivUpdateDlgIcon);
        TextView tvBadge = root.findViewById(R.id.tvUpdateDlgBadge);
        TextView tvSize = root.findViewById(R.id.tvUpdateDlgSize);
        TextView tvTitle = root.findViewById(R.id.tvUpdateDlgTitle);
        TextView tvFromVer = root.findViewById(R.id.tvUpdateDlgFromVer);
        TextView tvToVer = root.findViewById(R.id.tvUpdateDlgToVer);
        TextView tvChangelogLabel = root.findViewById(R.id.tvUpdateDlgChangelogLabel);
        View changelogScroll = root.findViewById(R.id.updateDlgChangelogScroll);
        TextView tvChangelog = root.findViewById(R.id.tvUpdateDlgChangelog);
        View verifyRow = root.findViewById(R.id.updateDlgVerifyRow);
        TextView tvVerify = root.findViewById(R.id.tvUpdateDlgVerify);

        View progressPanel = root.findViewById(R.id.updateDlgProgressPanel);
        ProgressBar pb = root.findViewById(R.id.pbUpdateDlg);
        TextView tvBytes = root.findViewById(R.id.tvUpdateDlgBytes);
        TextView tvPctSpeed = root.findViewById(R.id.tvUpdateDlgPctSpeed);
        TextView tvError = root.findViewById(R.id.tvUpdateDlgError);

        View promptActions = root.findViewById(R.id.updateDlgPromptActions);
        TextView btnLater = root.findViewById(R.id.btnUpdateDlgLater);
        View btnDownload = root.findViewById(R.id.btnUpdateDlgDownload);
        TextView tvDownloadBtn = root.findViewById(R.id.tvUpdateDlgDownloadBtn);

        View downloadActions = root.findViewById(R.id.updateDlgDownloadActions);
        TextView btnCancel = root.findViewById(R.id.btnUpdateDlgCancel);
        TextView btnRetry = root.findViewById(R.id.btnUpdateDlgRetry);

        // Constrain changelog height dynamically so dialog fits every screen cleanly
        int maxChH = Math.round(215f * activity.getResources().getDisplayMetrics().density);
        changelogScroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t > maxChH) {
                ViewGroup.LayoutParams lp = v.getLayoutParams();
                if (lp.height != maxChH) {
                    lp.height = maxChH;
                    v.setLayoutParams(lp);
                }
            }
        });

        String cleanTitle = (info.title != null && !info.title.trim().isEmpty())
                ? info.title.trim()
                : ("Sensei Down v" + info.versionName);
        if (cleanTitle.length() > 30) cleanTitle = "Sensei Down v" + info.versionName;
        tvTitle.setText(cleanTitle);
        tvFromVer.setText("v" + currentVersion);
        tvToVer.setText("v" + info.versionName);

        if (info.apkSize > 0) {
            tvSize.setText(UrlUtils.formatBytes(info.apkSize));
            tvSize.setVisibility(View.VISIBLE);
        }

        tvChangelog.setText(formatChangelog(info.body));
        boolean hasSha = info.apkSha256 != null && info.apkSha256.length() == 64;
        if (!hasSha) {
            tvVerify.setText("Signed release from GitHub Releases");
        }
        boolean hasApk = info.apkUrl != null && !info.apkUrl.isEmpty();
        tvDownloadBtn.setText(hasApk ? "Download" : "Open Release");

        final Runnable[] startDownloadRef = new Runnable[1];
        startDownloadRef[0] = () -> {
            downloading[0] = true;
            cancelFlag.set(false);
            dlg.setCancelable(false);

            tvBadge.setText("DOWNLOADING");
            tvTitle.setText("Updating to v" + info.versionName);
            tvChangelogLabel.setVisibility(View.GONE);
            changelogScroll.setVisibility(View.GONE);
            verifyRow.setVisibility(View.GONE);
            promptActions.setVisibility(View.GONE);

            progressPanel.setVisibility(View.VISIBLE);
            downloadActions.setVisibility(View.VISIBLE);
            btnRetry.setVisibility(View.GONE);
            btnCancel.setText("Cancel");
            tvError.setVisibility(View.GONE);
            tvBytes.setText("Connecting to GitHub…");
            tvPctSpeed.setText("");
            pb.setIndeterminate(true);
            pb.setProgress(0);
            ivIcon.setImageResource(R.drawable.ic_download);

            final long startMs = System.currentTimeMillis();
            ioPool.execute(() -> {
                try {
                    File apk = AppUpdater.downloadAndVerifyApk(
                            activity.getApplicationContext(),
                            info,
                            cancelFlag,
                            (got, tot) -> main.post(() -> {
                                if (activity.isFinishing() || activity.isDestroyed()) return;
                                double sec = Math.max(0.15, (System.currentTimeMillis() - startMs) / 1000.0);
                                long bps = Math.round(got / sec);
                                if (tot > 0) {
                                    int pct = (int) Math.min(100, (got * 100L) / tot);
                                    pb.setIndeterminate(false);
                                    pb.setProgress(pct);
                                    tvBytes.setText(UrlUtils.formatBytes(got) + " / " + UrlUtils.formatBytes(tot));
                                    tvPctSpeed.setText(pct >= 100
                                            ? "Verifying…"
                                            : pct + "% · " + UrlUtils.formatBytes(bps) + "/s");
                                } else {
                                    tvBytes.setText(UrlUtils.formatBytes(got) + " downloaded");
                                    tvPctSpeed.setText(UrlUtils.formatBytes(bps) + "/s");
                                }
                            })
                    );
                    main.post(() -> {
                        downloading[0] = false;
                        try { dlg.dismiss(); } catch (Throwable ignored) {}
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        boolean launched = AppUpdater.launchInstallOrRequestPermission(activity, apk);
                        if (!launched) {
                            if (listener != null) listener.onPendingInstallPermission(apk);
                            Toast.makeText(activity,
                                    "Allow \"Install unknown apps\" for Sensei Down to finish updating",
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (AppUpdater.CancelledException ce) {
                    main.post(() -> {
                        downloading[0] = false;
                        try { dlg.dismiss(); } catch (Throwable ignored) {}
                        Toast.makeText(activity, "Update download cancelled", Toast.LENGTH_SHORT).show();
                    });
                } catch (Exception e) {
                    String errMsg = e.getMessage() != null ? e.getMessage() : "Download failed. Check your connection.";
                    main.post(() -> {
                        downloading[0] = false;
                        dlg.setCancelable(true);
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        tvBadge.setText("FAILED");
                        tvTitle.setText("Download Interrupted");
                        pb.setIndeterminate(false);
                        tvPctSpeed.setText("Error");
                        tvError.setText(errMsg);
                        tvError.setVisibility(View.VISIBLE);
                        btnCancel.setText("Close");
                        btnRetry.setVisibility(View.VISIBLE);
                    });
                }
            });
        };

        btnLater.setOnClickListener(v -> {
            if (listener != null) listener.onLater();
            try { dlg.dismiss(); } catch (Throwable ignored) {}
        });

        btnDownload.setOnClickListener(v -> {
            if (!hasApk) {
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(info.htmlUrl)));
                } catch (Throwable ignored) {
                }
                try { dlg.dismiss(); } catch (Throwable ignored) {}
                return;
            }
            startDownloadRef[0].run();
        });

        btnCancel.setOnClickListener(v -> {
            if (downloading[0]) {
                cancelFlag.set(true);
                btnCancel.setText("Stopping…");
                btnCancel.setEnabled(false);
            } else {
                try { dlg.dismiss(); } catch (Throwable ignored) {}
            }
        });

        btnRetry.setOnClickListener(v -> startDownloadRef[0].run());

        dlg.setOnCancelListener(d -> {
            if (!downloading[0] && listener != null) listener.onLater();
        });

        dlg.show();

        // Crisp Obsidian entrance animation
        card.setAlpha(0f);
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.setTranslationY(14f * activity.getResources().getDisplayMetrics().density);
        card.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(260)
                .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f))
                .start();

        return cancelFlag;
    }

    public static String formatChangelog(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "• Performance improvements, UI refinements, and bug fixes.";
        }
        String[] lines = raw.replace("\r\n", "\n").split("\n");
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                    sb.append("\n");
                }
                continue;
            }
            if (t.startsWith("### ")) {
                t = t.substring(4).trim().toUpperCase();
            } else if (t.startsWith("## ")) {
                t = t.substring(3).trim().toUpperCase();
            } else if (t.startsWith("# ")) {
                t = t.substring(2).trim();
            } else if (t.startsWith("- ") || t.startsWith("* ")) {
                t = "•  " + t.substring(2).trim();
            }
            t = t.replace("**", "").replace("`", "");
            if (sb.length() > 0) sb.append("\n");
            sb.append(t);
        }
        String out = sb.toString().trim();
        if (out.length() > 1800) out = out.substring(0, 1797) + "…";
        return out;
    }
}
