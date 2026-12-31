package com.videofetch.app;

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
import android.util.LruCache;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PlaylistActivity extends Activity {
    public static final String EXTRA_URL = "playlist_url";

    private static final DownloadEngine.QualityPreset[] PRESETS = new DownloadEngine.QualityPreset[]{
            DownloadEngine.QualityPreset.BEST,
            DownloadEngine.QualityPreset.P1080,
            DownloadEngine.QualityPreset.P720,
            DownloadEngine.QualityPreset.P480,
            DownloadEngine.QualityPreset.MP3
    };
    private static final String[] PRESET_LABELS = new String[]{"Best", "1080p", "720p", "480p", "MP3"};

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioPool = Executors.newFixedThreadPool(4);
    private final LruCache<String, Bitmap> thumbMem = new LruCache<String, Bitmap>(3 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value != null ? value.getByteCount() : 0;
        }
    };

    private TextView tvTitle, tvSubtitle, btnSelectAll, tvError, tvDownloadBtn;
    private View loadingPane, errorPane, scrollPane, bottomBar, btnDownload;
    private LinearLayout container, qualityRow;

    private String playlistUrl;
    private final List<DownloadEngine.PlaylistEntry> entries = new ArrayList<>();
    private final Set<Integer> selected = new HashSet<>();
    private final List<View> checkBoxes = new ArrayList<>();
    private final List<ImageView> checkIcons = new ArrayList<>();
    private final List<TextView> presetChips = new ArrayList<>();
    private int selectedPresetIdx = 1; // Default 1080p

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        playlistUrl = getIntent() != null ? getIntent().getStringExtra(EXTRA_URL) : null;
        if (playlistUrl == null || playlistUrl.trim().isEmpty()) {
            finish();
            return;
        }
        setContentView(R.layout.activity_playlist);
        applySafeInsets();
        bindViews();
        buildQualityChips();
        wireEvents();
        loadPlaylist();
    }

    @Override
    protected void onDestroy() {
        ioPool.shutdownNow();
        super.onDestroy();
    }

    private void applySafeInsets() {
        View root = findViewById(R.id.playlistRoot);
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
        tvTitle = findViewById(R.id.tvPlaylistTitle);
        tvSubtitle = findViewById(R.id.tvPlaylistSubtitle);
        btnSelectAll = findViewById(R.id.btnSelectAll);
        loadingPane = findViewById(R.id.playlistLoading);
        errorPane = findViewById(R.id.playlistError);
        tvError = findViewById(R.id.tvPlaylistError);
        scrollPane = findViewById(R.id.playlistScroll);
        container = findViewById(R.id.playlistContainer);
        bottomBar = findViewById(R.id.playlistBottomBar);
        qualityRow = findViewById(R.id.playlistQualityRow);
        btnDownload = findViewById(R.id.btnPlaylistDownload);
        tvDownloadBtn = findViewById(R.id.tvPlaylistDownloadBtn);
    }

    private void buildQualityChips() {
        qualityRow.removeAllViews();
        presetChips.clear();
        for (int i = 0; i < PRESET_LABELS.length; i++) {
            final int idx = i;
            TextView chip = new TextView(this);
            chip.setText(PRESET_LABELS[i]);
            chip.setTextSize(12f);
            chip.setTypeface(null, Typeface.BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setPadding(dp(15), 0, dp(15), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(34));
            if (i < PRESET_LABELS.length - 1) lp.setMarginEnd(dp(8));
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                selectedPresetIdx = idx;
                updateQualityChipStyles();
            });
            qualityRow.addView(chip);
            presetChips.add(chip);
        }
        updateQualityChipStyles();
    }

    private void updateQualityChipStyles() {
        for (int i = 0; i < presetChips.size(); i++) {
            boolean active = (i == selectedPresetIdx);
            TextView c = presetChips.get(i);
            c.setBackgroundResource(active ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
            c.setTextColor(getColor(active ? R.color.chip_active_text : R.color.text_secondary));
        }
    }

    private void wireEvents() {
        findViewById(R.id.btnPlaylistBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnPlaylistRetry).setOnClickListener(v -> loadPlaylist());
        btnSelectAll.setOnClickListener(v -> {
            if (selected.size() == entries.size()) {
                selected.clear();
            } else {
                for (int i = 0; i < entries.size(); i++) selected.add(i);
            }
            updateCheckStates();
        });
        btnDownload.setOnClickListener(v -> onDownloadClicked());
    }

    private void loadPlaylist() {
        loadingPane.setVisibility(View.VISIBLE);
        errorPane.setVisibility(View.GONE);
        scrollPane.setVisibility(View.GONE);
        bottomBar.setVisibility(View.GONE);
        btnSelectAll.setVisibility(View.GONE);
        tvSubtitle.setText("Loading videos...");

        ioPool.execute(() -> {
            try {
                DownloadEngine.PlaylistResult res = DownloadEngine.fetchPlaylist(getApplicationContext(), playlistUrl);
                mainHandler.post(() -> renderPlaylist(res));
            } catch (Throwable t) {
                String msg = t.getMessage() != null && !t.getMessage().isEmpty() ? t.getMessage() : "Could not load playlist.";
                mainHandler.post(() -> {
                    loadingPane.setVisibility(View.GONE);
                    errorPane.setVisibility(View.VISIBLE);
                    tvError.setText(msg);
                    tvSubtitle.setText("Load failed");
                });
            }
        });
    }

    private void renderPlaylist(DownloadEngine.PlaylistResult res) {
        entries.clear();
        selected.clear();
        checkBoxes.clear();
        checkIcons.clear();
        container.removeAllViews();

        if (res.entries != null) entries.addAll(res.entries);
        tvTitle.setText(res.title != null && !res.title.isEmpty() ? res.title : "Playlist");
        String sub = (res.author != null && !res.author.isEmpty() ? res.author + " · " : "")
                + entries.size() + (entries.size() == 1 ? " video" : " videos");
        tvSubtitle.setText(sub);

        if (entries.isEmpty()) {
            loadingPane.setVisibility(View.GONE);
            errorPane.setVisibility(View.VISIBLE);
            tvError.setText("No playable videos found in this playlist.");
            return;
        }

        // Pre-select all videos for convenience when <= 30 items
        int preselect = entries.size() <= 30 ? entries.size() : 0;
        for (int i = 0; i < preselect; i++) selected.add(i);

        LayoutInflater inflater = LayoutInflater.from(this);
        final float rPx = 8f * getResources().getDisplayMetrics().density;
        for (int i = 0; i < entries.size(); i++) {
            final int idx = i;
            DownloadEngine.PlaylistEntry e = entries.get(i);
            View row = inflater.inflate(R.layout.item_playlist, container, false);
            View thumbWrap = row.findViewById(R.id.plThumbWrap);
            thumbWrap.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), rPx);
                }
            });
            thumbWrap.setClipToOutline(true);

            ImageView ivThumb = row.findViewById(R.id.ivPlThumb);
            TextView tvDur = row.findViewById(R.id.tvPlDuration);
            TextView tvItemTitle = row.findViewById(R.id.tvPlItemTitle);
            TextView tvMeta = row.findViewById(R.id.tvPlItemMeta);
            View box = row.findViewById(R.id.plCheckBox);
            ImageView icon = row.findViewById(R.id.ivPlCheck);

            tvItemTitle.setText(e.title);
            tvMeta.setText(e.author != null && !e.author.isEmpty() ? e.author : ("#" + (i + 1)));
            if (e.durationText != null && !e.durationText.isEmpty()) {
                tvDur.setText(e.durationText);
                tvDur.setVisibility(View.VISIBLE);
            } else {
                tvDur.setVisibility(View.GONE);
            }

            checkBoxes.add(box);
            checkIcons.add(icon);

            if (e.thumbnailUrl != null && !e.thumbnailUrl.isEmpty()) {
                Bitmap cached = thumbMem.get(e.thumbnailUrl);
                if (cached != null) {
                    ivThumb.setImageBitmap(cached);
                } else {
                    final String tUrl = e.thumbnailUrl;
                    ioPool.execute(() -> {
                        Bitmap bmp = loadBitmap(tUrl);
                        if (bmp != null) {
                            thumbMem.put(tUrl, bmp);
                            mainHandler.post(() -> ivThumb.setImageBitmap(bmp));
                        }
                    });
                }
            }

            row.setOnClickListener(v -> {
                if (selected.contains(idx)) selected.remove(idx);
                else selected.add(idx);
                updateCheckStates();
            });
            container.addView(row);
        }

        loadingPane.setVisibility(View.GONE);
        scrollPane.setVisibility(View.VISIBLE);
        bottomBar.setVisibility(View.VISIBLE);
        btnSelectAll.setVisibility(View.VISIBLE);
        updateCheckStates();
    }

    private void updateCheckStates() {
        for (int i = 0; i < checkBoxes.size(); i++) {
            boolean checked = selected.contains(i);
            checkBoxes.get(i).setBackgroundResource(checked ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
            checkIcons.get(i).setVisibility(checked ? View.VISIBLE : View.GONE);
        }
        int n = selected.size();
        btnSelectAll.setText(n == entries.size() ? "Clear" : "Select All");
        btnDownload.setAlpha(n > 0 ? 1f : 0.4f);
        tvDownloadBtn.setText(n > 0 ? ("Queue " + n + (n == 1 ? " Video" : " Videos")) : "Select Videos");
    }

    private void onDownloadClicked() {
        if (selected.isEmpty()) {
            Toast.makeText(this, "Pick at least one video", Toast.LENGTH_SHORT).show();
            return;
        }
        if (AppSettings.isWifiOnly(this) && !AppSettings.isOnWifiOrEthernet(this)) {
            new AlertDialog.Builder(this, R.style.ObsidianDialog)
                    .setTitle("On mobile data")
                    .setMessage("Wi-Fi only mode is enabled. Queue " + selected.size() + " downloads anyway?")
                    .setPositiveButton("Queue", (d, w) -> enqueueSelected())
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        enqueueSelected();
    }

    private void enqueueSelected() {
        DownloadEngine.QualityPreset preset = PRESETS[selectedPresetIdx];
        int mp3Kbps = AppSettings.getMp3Bitrate(this);
        List<DownloadService.QueueJob> jobs = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            if (!selected.contains(i)) continue;
            DownloadEngine.PlaylistEntry e = entries.get(i);
            DownloadService.QueueJob j = new DownloadService.QueueJob();
            j.url = e.url;
            j.formatSpec = preset.formatSpec;
            j.formatLabel = preset.isAudio ? ("MP3 " + mp3Kbps + "k") : preset.label;
            j.isAudio = preset.isAudio;
            j.isImage = false;
            j.title = e.title;
            j.thumbUrl = e.thumbnailUrl;
            j.mp3Bitrate = mp3Kbps;
            jobs.add(j);
        }
        DownloadService.enqueueBatch(getApplicationContext(), jobs);
        Toast.makeText(this, "Queued " + jobs.size() + (jobs.size() == 1 ? " item" : " items"), Toast.LENGTH_SHORT).show();
        Intent main = new Intent(this, MainActivity.class);
        main.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(main);
        finish();
    }

    private Bitmap loadBitmap(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(4500);
            conn.setReadTimeout(6000);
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
