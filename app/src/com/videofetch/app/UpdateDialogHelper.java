package com.videofetch.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shared flagship Obsidian update modal used by MainActivity and SettingsActivity.
 * Renders GitHub Release Markdown as sleek native structured cards (category headers,
 * bold feature rows, inline code pills, amber callouts) and transitions seamlessly
 * into a live hero-percentage SHA-256 verified APK downloader.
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
        return showInternal(activity, ioPool, info, currentVersion, false, listener);
    }

    public static void showChangelogViewer(
            Activity activity,
            ExecutorService ioPool,
            AppUpdater.ReleaseInfo info,
            String currentVersion
    ) {
        showInternal(activity, ioPool, info, currentVersion, true, null);
    }

    private static AtomicBoolean showInternal(
            Activity activity,
            ExecutorService ioPool,
            AppUpdater.ReleaseInfo info,
            String currentVersion,
            boolean readOnly,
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
            win.setDimAmount(0.76f);
            int width = Math.min(
                    Math.round(activity.getResources().getDisplayMetrics().widthPixels * 0.92f),
                    Math.round(430f * activity.getResources().getDisplayMetrics().density)
            );
            win.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        View card = root.findViewById(R.id.updateDlgCard);
        UpdatePulseRingView pulseRing = root.findViewById(R.id.updateDlgPulseRing);
        ImageView ivIcon = root.findViewById(R.id.ivUpdateDlgIcon);
        TextView tvBadge = root.findViewById(R.id.tvUpdateDlgBadge);
        TextView tvSize = root.findViewById(R.id.tvUpdateDlgSize);
        TextView tvTitle = root.findViewById(R.id.tvUpdateDlgTitle);
        TextView tvFromVer = root.findViewById(R.id.tvUpdateDlgFromVer);
        TextView tvToVer = root.findViewById(R.id.tvUpdateDlgToVer);
        View changelogHeaderRow = root.findViewById(R.id.tvUpdateDlgChangelogHeaderRow);
        TextView tvItemCount = root.findViewById(R.id.tvUpdateDlgItemCount);
        View changelogScroll = root.findViewById(R.id.updateDlgChangelogScroll);
        LinearLayout changelogContainer = root.findViewById(R.id.updateDlgChangelogContainer);
        View verifyRow = root.findViewById(R.id.updateDlgVerifyRow);
        TextView tvVerify = root.findViewById(R.id.tvUpdateDlgVerify);

        View progressPanel = root.findViewById(R.id.updateDlgProgressPanel);
        TextView tvHeroPct = root.findViewById(R.id.tvUpdateDlgHeroPct);
        ProgressBar pb = root.findViewById(R.id.pbUpdateDlg);
        TextView tvBytes = root.findViewById(R.id.tvUpdateDlgBytes);
        TextView tvEta = root.findViewById(R.id.tvUpdateDlgEta);
        TextView tvPctSpeed = root.findViewById(R.id.tvUpdateDlgPctSpeed);
        TextView tvError = root.findViewById(R.id.tvUpdateDlgError);

        View promptActions = root.findViewById(R.id.updateDlgPromptActions);
        TextView btnLater = root.findViewById(R.id.btnUpdateDlgLater);
        View btnDownload = root.findViewById(R.id.btnUpdateDlgDownload);
        TextView tvDownloadBtn = root.findViewById(R.id.tvUpdateDlgDownloadBtn);

        View downloadActions = root.findViewById(R.id.updateDlgDownloadActions);
        TextView btnCancel = root.findViewById(R.id.btnUpdateDlgCancel);
        TextView btnRetry = root.findViewById(R.id.btnUpdateDlgRetry);

        // Bulletproof dynamic height clamping BEFORE dlg.show() so Later / Download buttons
        // are ALWAYS pinned visible at the bottom on every phone screen height & font scale!
        float dens = activity.getResources().getDisplayMetrics().density;
        int winW = Math.min(
                Math.round(activity.getResources().getDisplayMetrics().widthPixels * 0.92f),
                Math.round(430f * dens)
        );
        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        int maxChH = Math.max(Math.round(145f * dens), Math.min(Math.round(screenH * 0.34f), Math.round(255f * dens)));
        if (win != null) {
            win.setLayout(winW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        String cleanTitle = (info.title != null && !info.title.trim().isEmpty())
                ? info.title.trim()
                : ("Sensei Down v" + info.versionName);
        if (cleanTitle.length() > 28) cleanTitle = "Sensei Down v" + info.versionName;
        tvTitle.setText(cleanTitle);
        tvFromVer.setText("v" + currentVersion);
        tvToVer.setText("v" + info.versionName);

        if (info.apkSize > 0) {
            tvSize.setText(UrlUtils.formatBytes(info.apkSize));
            tvSize.setVisibility(View.VISIBLE);
        }

        int changeCount = populateStructuredChangelog(activity, changelogContainer, info.body);
        if (changeCount > 0 && tvItemCount != null) {
            tvItemCount.setText(changeCount + (changeCount == 1 ? " update" : " updates"));
        }

        // Pre-measure changelog content and lock ScrollView height strictly <= maxChH
        // so the Download & Install button row can NEVER be pushed off-screen!
        int innerW = Math.max(100, winW - Math.round(62f * dens));
        changelogContainer.measure(
                View.MeasureSpec.makeMeasureSpec(innerW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        );
        int neededChH = changelogContainer.getMeasuredHeight() + Math.round(18f * dens);
        ViewGroup.LayoutParams chLp = changelogScroll.getLayoutParams();
        chLp.height = Math.min(neededChH, maxChH);
        changelogScroll.setLayoutParams(chLp);

        boolean hasSha = info.apkSha256 != null && info.apkSha256.length() == 64;
        if (!hasSha) {
            tvVerify.setText("Signed release from GitHub Releases");
        }
        boolean hasApk = info.apkUrl != null && !info.apkUrl.isEmpty();
        if (readOnly) {
            tvBadge.setText("WHAT'S NEW");
            tvTitle.setText("Sensei Down v" + info.versionName);
            btnLater.setText("Got it");
            btnDownload.setVisibility(View.GONE);
            ViewGroup.MarginLayoutParams llp = (ViewGroup.MarginLayoutParams) btnLater.getLayoutParams();
            llp.setMarginEnd(0);
            btnLater.setLayoutParams(llp);
        } else {
            tvDownloadBtn.setText(hasApk ? "Download & Install" : "Open Release");
        }

        if (pulseRing != null) pulseRing.setMode(UpdatePulseRingView.MODE_AVAILABLE);

        final Runnable[] startDownloadRef = new Runnable[1];
        startDownloadRef[0] = () -> {
            downloading[0] = true;
            cancelFlag.set(false);
            dlg.setCancelable(false);
            UiFeedback.snap(btnDownload);

            tvBadge.setText("DOWNLOADING");
            tvTitle.setText("Updating to v" + info.versionName);
            changelogHeaderRow.setVisibility(View.GONE);
            changelogScroll.setVisibility(View.GONE);
            verifyRow.setVisibility(View.GONE);
            promptActions.setVisibility(View.GONE);

            progressPanel.setVisibility(View.VISIBLE);
            downloadActions.setVisibility(View.VISIBLE);
            btnRetry.setVisibility(View.GONE);
            btnCancel.setEnabled(true);
            btnCancel.setText("Cancel");
            tvError.setVisibility(View.GONE);
            tvHeroPct.setText("0%");
            tvBytes.setText("Connecting to GitHub…");
            tvEta.setText("");
            tvPctSpeed.setText("Initializing…");
            pb.setIndeterminate(true);
            pb.setProgress(0);
            ivIcon.setImageResource(R.drawable.ic_download);
            if (pulseRing != null) pulseRing.setMode(UpdatePulseRingView.MODE_SCANNING);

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
                                    tvHeroPct.setText(pct + "%");
                                    tvBytes.setText(UrlUtils.formatBytes(got) + " / " + UrlUtils.formatBytes(tot));
                                    if (pct >= 100) {
                                        tvPctSpeed.setText("Verifying SHA-256…");
                                        tvEta.setText("Almost done");
                                    } else {
                                        tvPctSpeed.setText(UrlUtils.formatBytes(bps) + "/s");
                                        long remSec = bps > 0 ? Math.max(0L, (tot - got) / bps) : 0L;
                                        tvEta.setText(remSec > 0 ? ("ETA " + UrlUtils.formatEta(remSec)) : "");
                                    }
                                } else {
                                    tvHeroPct.setText("…");
                                    tvBytes.setText(UrlUtils.formatBytes(got) + " downloaded");
                                    tvPctSpeed.setText(UrlUtils.formatBytes(bps) + "/s");
                                }
                            })
                    );
                    main.post(() -> {
                        downloading[0] = false;
                        UiFeedback.success(activity);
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
                        if (pulseRing != null) pulseRing.setMode(UpdatePulseRingView.MODE_ERROR);
                        tvBadge.setText("FAILED");
                        tvTitle.setText("Download Interrupted");
                        pb.setIndeterminate(false);
                        tvPctSpeed.setText("Error");
                        tvEta.setText("");
                        tvError.setText(errMsg);
                        tvError.setVisibility(View.VISIBLE);
                        btnCancel.setText("Close");
                        btnRetry.setVisibility(View.VISIBLE);
                    });
                }
            });
        };

        btnLater.setOnClickListener(v -> {
            UiFeedback.tap(v);
            if (listener != null) listener.onLater();
            try { dlg.dismiss(); } catch (Throwable ignored) {}
        });

        btnDownload.setOnClickListener(v -> {
            if (!hasApk) {
                UiFeedback.tap(v);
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
        float d = activity.getResources().getDisplayMetrics().density;
        card.setAlpha(0f);
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.setTranslationY(18f * d);
        card.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(290)
                .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f))
                .start();

        return cancelFlag;
    }

    private static int populateStructuredChangelog(Context ctx, LinearLayout container, String raw) {
        container.removeAllViews();
        float d = ctx.getResources().getDisplayMetrics().density;
        if (raw == null || raw.trim().isEmpty()) {
            container.addView(buildBulletCard(ctx, "Performance improvements, UI polish, and stability fixes.", 0xFFFFFFFF, d));
            return 1;
        }

        String[] lines = raw.replace("\r\n", "\n").split("\n");
        int accent = 0xFFFFFFFF;
        int bulletCount = 0;
        int animIdx = 0;
        boolean skipSection = false;

        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty() || t.equals("---") || t.equals("***")) continue;
            if (t.startsWith("**Full Changelog:**") || t.startsWith("Full Changelog:")) continue;

            if (t.startsWith("# ") && !t.startsWith("## ")) {
                // Skip duplicate release title H1
                continue;
            }
            if (t.startsWith("## ") || t.startsWith("### ")) {
                String heading = t.replaceFirst("^#{2,3}\\s+", "").trim();
                String low = heading.toLowerCase(Locale.US);
                // Collapse verbose hash/verification section (shown via verified badge instead)
                if (low.contains("apk verification") || low.contains("checksums")) {
                    skipSection = true;
                    continue;
                }
                skipSection = false;
                accent = pickSectionAccent(low);
                View hdr = buildSectionHeader(ctx, heading, accent, d);
                animateRowIn(hdr, animIdx++, d);
                container.addView(hdr);
                continue;
            }
            if (skipSection) continue;

            if (t.startsWith("> ")) {
                String note = t.substring(2).trim();
                View callout = buildCalloutCard(ctx, note, d);
                animateRowIn(callout, animIdx++, d);
                container.addView(callout);
                continue;
            }

            if (t.startsWith("- ") || t.startsWith("* ")) {
                String body = t.substring(2).trim();
                View row = buildBulletCard(ctx, body, accent, d);
                animateRowIn(row, animIdx++, d);
                container.addView(row);
                bulletCount++;
                continue;
            }

            // Plain paragraph line
            TextView tv = new TextView(ctx);
            tv.setText(renderInlineMarkdown(t));
            tv.setTextColor(0xFFD4D4D8);
            tv.setTextSize(12f);
            tv.setLineSpacing(2f * d, 1f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Math.round(6f * d);
            lp.leftMargin = Math.round(4f * d);
            lp.rightMargin = Math.round(4f * d);
            tv.setLayoutParams(lp);
            animateRowIn(tv, animIdx++, d);
            container.addView(tv);
        }

        if (container.getChildCount() == 0) {
            container.addView(buildBulletCard(ctx, "Performance improvements, UI refinements, and bug fixes.", 0xFFFFFFFF, d));
            return 1;
        }
        return bulletCount;
    }

    private static int pickSectionAccent(String low) {
        if (low.contains("fix") || low.contains("bug") || low.contains("patch") || low.contains("glitch")) {
            return 0xFF34D399; // Emerald
        }
        if (low.contains("studio") || low.contains("video") || low.contains("image") || low.contains("upscal") || low.contains("ai")) {
            return 0xFF38BDF8; // Ice Cyan
        }
        if (low.contains("note") || low.contains("break") || low.contains("important") || low.contains("warn")) {
            return 0xFFFBBF24; // Amber
        }
        return 0xFFFFFFFF; // Pure OLED White
    }

    private static View buildSectionHeader(Context ctx, String title, int accent, float d) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(6f * d);
        lp.bottomMargin = Math.round(6f * d);
        row.setLayoutParams(lp);

        View dot = new View(ctx);
        int ds = Math.round(6f * d);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ds, ds);
        dlp.setMarginEnd(Math.round(7f * d));
        dot.setLayoutParams(dlp);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(accent);
        dot.setBackground(dg);
        row.addView(dot);

        TextView tv = new TextView(ctx);
        tv.setText(title.toUpperCase(Locale.US));
        tv.setTextColor(accent);
        tv.setTextSize(10f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setLetterSpacing(0.10f);
        row.addView(tv);

        View line = new View(ctx);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, Math.max(1, Math.round(0.9f * d)), 1f);
        llp.setMarginStart(Math.round(9f * d));
        line.setLayoutParams(llp);
        line.setBackgroundColor(0x1EFFFFFF);
        row.addView(line);
        return row;
    }

    private static View buildBulletCard(Context ctx, String rawText, int accent, float d) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        row.setBackgroundResource(R.drawable.bg_changelog_row);
        int padH = Math.round(10f * d);
        int padV = Math.round(8.5f * d);
        row.setPadding(padH, padV, padH, padV);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Math.round(5.5f * d);
        row.setLayoutParams(lp);

        View dot = new View(ctx);
        int ds = Math.round(5f * d);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ds, ds);
        dlp.topMargin = Math.round(6f * d);
        dlp.setMarginEnd(Math.round(8.5f * d));
        dot.setLayoutParams(dlp);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(accent);
        dot.setBackground(dg);
        row.addView(dot);

        TextView tv = new TextView(ctx);
        tv.setText(renderInlineMarkdown(rawText));
        tv.setTextColor(0xFFB4B4BC);
        tv.setTextSize(12f);
        tv.setLineSpacing(2.2f * d, 1f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tv.setLayoutParams(tlp);
        row.addView(tv);
        return row;
    }

    private static View buildCalloutCard(Context ctx, String rawText, float d) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setBackgroundResource(R.drawable.bg_changelog_callout);
        int pad = Math.round(10f * d);
        box.setPadding(pad, Math.round(8.5f * d), pad, Math.round(8.5f * d));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(3f * d);
        lp.bottomMargin = Math.round(6f * d);
        box.setLayoutParams(lp);

        View bar = new View(ctx);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                Math.round(3f * d), ViewGroup.LayoutParams.MATCH_PARENT);
        blp.setMarginEnd(Math.round(9f * d));
        bar.setLayoutParams(blp);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(2f * d);
        bg.setColor(0xFFFBBF24);
        bar.setBackground(bg);
        box.addView(bar);

        TextView tv = new TextView(ctx);
        tv.setText(renderInlineMarkdown(rawText));
        tv.setTextColor(0xFFFDE68A);
        tv.setTextSize(11.3f);
        tv.setLineSpacing(2f * d, 1f);
        box.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return box;
    }

    /**
     * Converts **bold** spans and `inline code` spans into crisp styled native spans.
     */
    private static CharSequence renderInlineMarkdown(String text) {
        SpannableStringBuilder ssb = new SpannableStringBuilder();
        int i = 0, len = text.length();
        while (i < len) {
            if (i + 1 < len && text.charAt(i) == '*' && text.charAt(i + 1) == '*') {
                int end = text.indexOf("**", i + 2);
                if (end > i + 2) {
                    int s = ssb.length();
                    ssb.append(text.substring(i + 2, end).replace("`", ""));
                    int e = ssb.length();
                    ssb.setSpan(new StyleSpan(Typeface.BOLD), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new ForegroundColorSpan(0xFFFFFFFF), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 2;
                    continue;
                }
            }
            if (text.charAt(i) == '`') {
                int end = text.indexOf('`', i + 1);
                if (end > i + 1) {
                    int s = ssb.length();
                    ssb.append(" ").append(text.substring(i + 1, end)).append(" ");
                    int e = ssb.length();
                    ssb.setSpan(new TypefaceSpan("monospace"), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new BackgroundColorSpan(0x24FFFFFF), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    ssb.setSpan(new ForegroundColorSpan(0xFFFAFAFA), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 1;
                    continue;
                }
            }
            ssb.append(text.charAt(i));
            i++;
        }
        return ssb;
    }

    private static void animateRowIn(View v, int idx, float d) {
        if (idx >= 12) return;
        v.setAlpha(0f);
        v.setTranslationY(10f * d);
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(55L + idx * 32L)
                .setDuration(240)
                .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f))
                .start();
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
