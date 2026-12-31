package com.videofetch.app;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.graphics.Outline;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class VideoEditorActivity extends Activity {
    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_LOCAL_PATH = "local_path";
    public static final String EXTRA_THUMB_PATH = "thumb_path";
    public static final String EXTRA_ITEM_ID = "item_id";

    private static final int REQ_PICK_VIDEO = 301;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioPool = Executors.newCachedThreadPool();

    private SnowBackgroundView studioSnowBg;
    private ViewGroup studioRoot;
    private View studioModeSwitchBar, studioModeActivePill;
    private ImageView ivStudioTabDl, ivStudioTabSt;
    private TextView tvStudioTabDl, tvStudioTabSt;
    private boolean exitingStudio = false;
    private View pickerPane, editorPane, exportBar, renderOverlay, resultOverlay;
    private TextView tvHeaderSub, tvCoreBadge, btnChangeVideo, tvLibEmpty;
    private LinearLayout studioLibraryList;

    private VideoView videoView;
    private ImageView ivPlayBtn;
    private TextView tvSourceTitle, tvStageSpecsPill, tvStageModeBadge;
    private View compareToggle;
    private TextView btnShowOrig, btnShowPrev;

    private View[] tabViews, inspectorPanels;
    private ImageView[] tabIcons;
    private TextView[] tabLabels;
    private View dotTabBlur, dotTabFps, dotTabCrisp;
    private int activeTab = 0;

    private Switch swBlur, swInterp, swSharpen;
    private TextView tvBlurStatusSub, tvShutterReadout, tvFpsStatusSub, tvFpsBoostBadge, tvInterpNote, tvSharpenReadout, tvPipelineSummary;
    private View cardBlurHyper, cardBlurTrail, cardBlurCinema;
    private TextView chipCurveBell, chipCurveTail, chipCurveEcho;
    private SeekBar seekShutter, seekSharpen;

    private TextView chipFps30, chipFps48, chipFps60, chipFps90, chipFps120;
    private View cardFpsHyper, cardFpsTurbo, cardFpsPro;

    private TextView chipResOrig, chipRes1080, chipRes720;
    private TextView chipQualTurbo, chipQualBal, chipQualHigh;

    private View btnPreview3s, btnExportVideo;
    private TextView tvExportBtn;

    private TextView tvWorkerBadge, tvRenderStage, tvRenderStats;
    private ProgressBar renderProgressBar;
    private ObjectAnimator progressAnim;
    private TextView tvResultBefore, tvResultAfter, tvResultMeta;

    private VideoStudioEngine.VideoSpecs selectedSpecs = null;
    private VideoStudioEngine.EditResult lastResult = null;
    private File lastPreviewFile = null;
    private boolean showingPreview = false;
    private boolean videoPrepared = false;
    private boolean rendering = false;
    private boolean launchedWithVideo = false;

    // Fast real defaults (15x faster than single-threaded MCI!)
    private boolean blurEnabled = false;
    private VideoStudioEngine.BlurMode blurMode = VideoStudioEngine.BlurMode.HYPER_BLUR;
    private VideoStudioEngine.BlurCurve blurCurve = VideoStudioEngine.BlurCurve.BELL;
    private int blurAngle = 180; // 90..720

    private boolean interpEnabled = false;
    private int targetFps = 60; // 48, 60, 90, 120
    private VideoStudioEngine.InterpEngine interpEngine = VideoStudioEngine.InterpEngine.HYPER_FLOW;

    private boolean sharpenEnabled = false;
    private int sharpenPct = 45;

    private int maxHeight = 0; // 0=orig, 1080, 720
    private VideoStudioEngine.ExportQuality exportQuality = VideoStudioEngine.ExportQuality.BALANCED;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, R.anim.studio_modal_in, R.anim.main_exit_to_studio);
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.main_return_from_studio, R.anim.studio_modal_out);
        }
        setContentView(R.layout.activity_editor);
        applySafeInsets();
        bindViews();
        wireEvents();
        loadLibraryPicker();

        int cores = VideoStudioEngine.recommendedWorkers();
        tvCoreBadge.setText(cores > 1 ? (cores + "× TURBO") : "TURBO");

        Intent in = getIntent();
        String uriStr = in != null ? in.getStringExtra(EXTRA_URI) : null;
        if (uriStr != null && !uriStr.isEmpty()) {
            launchedWithVideo = true;
            VideoStudioEngine.VideoSpecs base = new VideoStudioEngine.VideoSpecs();
            base.contentUri = uriStr;
            base.displayName = in.getStringExtra(EXTRA_TITLE);
            if (base.displayName == null || base.displayName.isEmpty()) base.displayName = "Video";
            base.localPath = in.getStringExtra(EXTRA_LOCAL_PATH);
            base.sourceThumbPath = in.getStringExtra(EXTRA_THUMB_PATH);
            base.sourceItemId = in.getStringExtra(EXTRA_ITEM_ID);
            openEditorForVideo(base);
        } else {
            pickerPane.setAlpha(0f);
            pickerPane.setTranslationY(24f);
            pickerPane.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(60)
                    .setDuration(260)
                    .setInterpolator(new DecelerateInterpolator(2.2f))
                    .start();
        }
    }

    private void finishWithTransition() {
        if (exitingStudio) return;
        exitingStudio = true;
        if (studioSnowBg != null) studioSnowBg.saveSkyState();
        finish();
        if (Build.VERSION.SDK_INT < 34) {
            overridePendingTransition(R.anim.main_return_from_studio, R.anim.studio_modal_out);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (rendering) {
            toast("Cancel render first");
            return;
        }
        if (editorPane.getVisibility() == View.VISIBLE && !launchedWithVideo) {
            showPickerPane();
            return;
        }
        finishWithTransition();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean snowOn = AppSettings.isSnowEnabled(this);
        if (studioSnowBg != null) {
            studioSnowBg.setVisibility(snowOn ? View.VISIBLE : View.GONE);
            studioSnowBg.setRunning(snowOn && !rendering);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (studioSnowBg != null) studioSnowBg.setRunning(false);
        try {
            if (videoView != null && videoView.isPlaying()) {
                videoView.pause();
                ivPlayBtn.setVisibility(View.VISIBLE);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        try {
            if (videoView != null) videoView.stopPlayback();
        } catch (Throwable ignored) {
        }
        ioPool.shutdownNow();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_VIDEO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {
            }
            VideoStudioEngine.VideoSpecs base = new VideoStudioEngine.VideoSpecs();
            base.contentUri = uri.toString();
            base.displayName = VideoStudioEngine.resolveDisplayName(this, uri);
            openEditorForVideo(base);
        }
    }

    private void applySafeInsets() {
        View root = findViewById(R.id.studioRoot);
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
        studioSnowBg = findViewById(R.id.studioSnowBg);
        studioRoot = findViewById(R.id.studioRoot);
        studioModeSwitchBar = findViewById(R.id.studioModeSwitchBar);
        studioModeActivePill = findViewById(R.id.studioModeActivePill);
        ivStudioTabDl = findViewById(R.id.ivStudioTabDl);
        ivStudioTabSt = findViewById(R.id.ivStudioTabSt);
        tvStudioTabDl = findViewById(R.id.tvStudioTabDl);
        tvStudioTabSt = findViewById(R.id.tvStudioTabSt);
        studioModeSwitchBar.post(() -> {
            int half = (studioModeSwitchBar.getWidth() - studioModeSwitchBar.getPaddingLeft() - studioModeSwitchBar.getPaddingRight()) / 2;
            if (half > 0) {
                ViewGroup.LayoutParams lp = studioModeActivePill.getLayoutParams();
                lp.width = half;
                studioModeActivePill.setLayoutParams(lp);
                studioModeActivePill.setTranslationX(half);
            }
        });
        pickerPane = findViewById(R.id.pickerPane);
        editorPane = findViewById(R.id.editorPane);
        exportBar = findViewById(R.id.exportBar);
        renderOverlay = findViewById(R.id.renderOverlay);
        resultOverlay = findViewById(R.id.resultOverlay);

        tvHeaderSub = findViewById(R.id.tvStudioHeaderSub);
        tvCoreBadge = findViewById(R.id.tvCoreBadge);
        btnChangeVideo = findViewById(R.id.btnChangeVideo);
        tvLibEmpty = findViewById(R.id.tvStudioLibEmpty);
        studioLibraryList = findViewById(R.id.studioLibraryList);

        videoView = findViewById(R.id.editorVideoView);
        ivPlayBtn = findViewById(R.id.ivEditorPlayBtn);
        tvSourceTitle = findViewById(R.id.tvSourceTitle);
        tvStageSpecsPill = findViewById(R.id.tvStageSpecsPill);
        tvStageModeBadge = findViewById(R.id.tvStageModeBadge);
        compareToggle = findViewById(R.id.compareToggle);
        btnShowOrig = findViewById(R.id.btnShowOrig);
        btnShowPrev = findViewById(R.id.btnShowPrev);

        clipRounded(findViewById(R.id.previewFrame), 18f);

        tabViews = new View[]{
                findViewById(R.id.toolTabBlur),
                findViewById(R.id.toolTabFps),
                findViewById(R.id.toolTabCrisp),
                findViewById(R.id.toolTabExport)
        };
        tabIcons = new ImageView[]{
                findViewById(R.id.ivTabBlur),
                findViewById(R.id.ivTabFps),
                findViewById(R.id.ivTabCrisp),
                findViewById(R.id.ivTabExport)
        };
        tabLabels = new TextView[]{
                findViewById(R.id.tvTabBlur),
                findViewById(R.id.tvTabFps),
                findViewById(R.id.tvTabCrisp),
                findViewById(R.id.tvTabExport)
        };
        inspectorPanels = new View[]{
                findViewById(R.id.panelBlur),
                findViewById(R.id.panelFps),
                findViewById(R.id.panelCrisp),
                findViewById(R.id.panelExport)
        };
        dotTabBlur = findViewById(R.id.dotTabBlur);
        dotTabFps = findViewById(R.id.dotTabFps);
        dotTabCrisp = findViewById(R.id.dotTabCrisp);

        swBlur = findViewById(R.id.swMotionBlur);
        swInterp = findViewById(R.id.swInterp);
        swSharpen = findViewById(R.id.swSharpen);
        styleSwitch(swBlur);
        styleSwitch(swInterp);
        styleSwitch(swSharpen);

        tvBlurStatusSub = findViewById(R.id.tvBlurStatusSub);
        tvShutterReadout = findViewById(R.id.tvShutterReadout);
        tvFpsStatusSub = findViewById(R.id.tvFpsStatusSub);
        tvFpsBoostBadge = findViewById(R.id.tvFpsBoostBadge);
        tvInterpNote = findViewById(R.id.tvInterpNote);
        tvSharpenReadout = findViewById(R.id.tvSharpenReadout);
        tvPipelineSummary = findViewById(R.id.tvPipelineSummary);

        cardBlurHyper = findViewById(R.id.cardBlurHyper);
        cardBlurTrail = findViewById(R.id.cardBlurTrail);
        cardBlurCinema = findViewById(R.id.cardBlurCinema);
        chipCurveBell = findViewById(R.id.chipCurveBell);
        chipCurveTail = findViewById(R.id.chipCurveTail);
        chipCurveEcho = findViewById(R.id.chipCurveEcho);
        seekShutter = findViewById(R.id.seekShutter);
        seekSharpen = findViewById(R.id.seekSharpen);

        chipFps30 = findViewById(R.id.chipFps30);
        chipFps48 = findViewById(R.id.chipFps48);
        chipFps60 = findViewById(R.id.chipFps60);
        chipFps90 = findViewById(R.id.chipFps90);
        chipFps120 = findViewById(R.id.chipFps120);
        cardFpsHyper = findViewById(R.id.cardFpsHyper);
        cardFpsTurbo = findViewById(R.id.cardFpsTurbo);
        cardFpsPro = findViewById(R.id.cardFpsPro);

        chipResOrig = findViewById(R.id.chipResOrig);
        chipRes1080 = findViewById(R.id.chipRes1080);
        chipRes720 = findViewById(R.id.chipRes720);
        chipQualTurbo = findViewById(R.id.chipQualTurbo);
        chipQualBal = findViewById(R.id.chipQualBal);
        chipQualHigh = findViewById(R.id.chipQualHigh);

        btnPreview3s = findViewById(R.id.btnPreview3s);
        btnExportVideo = findViewById(R.id.btnExportVideo);
        tvExportBtn = findViewById(R.id.tvExportBtn);

        tvWorkerBadge = findViewById(R.id.tvWorkerBadge);
        tvRenderStage = findViewById(R.id.tvRenderStage);
        tvRenderStats = findViewById(R.id.tvRenderStats);
        renderProgressBar = findViewById(R.id.renderProgressBar);

        tvResultBefore = findViewById(R.id.tvResultBefore);
        tvResultAfter = findViewById(R.id.tvResultAfter);
        tvResultMeta = findViewById(R.id.tvResultMeta);

        updateAllUi();
    }

    private void styleSwitch(Switch sw) {
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{-android.R.attr.state_checked}
        };
        sw.setThumbTintList(new ColorStateList(states, new int[]{0xFFFFFFFF, 0xFF71717A}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{0xFF52525B, 0xFF232328}));
    }

    private void applyPress(View v) {
        v.setOnTouchListener((view, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start();
            } else if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(150).setInterpolator(new OvershootInterpolator(1.6f)).start();
            }
            return false;
        });
    }

    private void wireEvents() {
        View[] springy = new View[]{btnPreview3s, btnExportVideo, cardBlurHyper, cardBlurTrail, cardBlurCinema,
                cardFpsHyper, cardFpsTurbo, cardFpsPro, findViewById(R.id.btnPickGallery),
                findViewById(R.id.presetReels60), findViewById(R.id.presetRsmb), findViewById(R.id.presetUltra120)};
        for (View v : springy) applyPress(v);

        findViewById(R.id.presetReels60).setOnClickListener(v -> {
            blurEnabled = true;
            blurMode = VideoStudioEngine.BlurMode.HYPER_BLUR;
            blurCurve = VideoStudioEngine.BlurCurve.BELL;
            blurAngle = 180;
            interpEnabled = true;
            targetFps = 60;
            interpEngine = VideoStudioEngine.InterpEngine.HYPER_FLOW;
            sharpenEnabled = true;
            sharpenPct = 30;
            syncControlsFromState();
            toast("Preset: Reels 60 (HW Fast)");
        });
        findViewById(R.id.presetRsmb).setOnClickListener(v -> {
            blurEnabled = true;
            blurMode = VideoStudioEngine.BlurMode.HYPER_BLUR;
            blurCurve = VideoStudioEngine.BlurCurve.TAIL;
            blurAngle = 270;
            interpEnabled = true;
            targetFps = 60;
            interpEngine = VideoStudioEngine.InterpEngine.HYPER_FLOW;
            sharpenEnabled = true;
            sharpenPct = 40;
            syncControlsFromState();
            toast("Preset: RSMB Velocity");
        });
        findViewById(R.id.presetUltra120).setOnClickListener(v -> {
            blurEnabled = false;
            interpEnabled = true;
            targetFps = 120;
            interpEngine = VideoStudioEngine.InterpEngine.TURBO_MCI;
            sharpenEnabled = true;
            sharpenPct = 30;
            syncControlsFromState();
            toast("Preset: Ultra 120 MCI (Multi-Core)");
        });

        findViewById(R.id.studioTabDownloader).setOnClickListener(v -> {
            if (rendering) {
                toast("Cancel render first");
                return;
            }
            if (studioModeActivePill != null) {
                studioModeActivePill.animate()
                        .translationX(0f)
                        .setDuration(200)
                        .setInterpolator(new DecelerateInterpolator(2.4f))
                        .start();
                ivStudioTabDl.setColorFilter(getColor(R.color.chip_active_text));
                tvStudioTabDl.setTextColor(getColor(R.color.chip_active_text));
                ivStudioTabSt.setColorFilter(getColor(R.color.accent_silver));
                tvStudioTabSt.setTextColor(getColor(R.color.text_primary));
            }
            mainHandler.postDelayed(this::finishWithTransition, 80);
        });

        findViewById(R.id.btnStudioBack).setOnClickListener(v -> {
            if (rendering) {
                toast("Cancel render first");
                return;
            }
            if (editorPane.getVisibility() == View.VISIBLE && !launchedWithVideo) {
                showPickerPane();
            } else {
                finishWithTransition();
            }
        });

        btnChangeVideo.setOnClickListener(v -> showPickerPane());

        findViewById(R.id.btnPickGallery).setOnClickListener(v -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("video/*");
            pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try {
                startActivityForResult(pick, REQ_PICK_VIDEO);
            } catch (Throwable t) {
                Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                fallback.setType("video/*");
                startActivityForResult(Intent.createChooser(fallback, "Pick a video"), REQ_PICK_VIDEO);
            }
        });

        findViewById(R.id.previewFrame).setOnClickListener(v -> togglePreviewPlayback());
        View btnExtractFrame = findViewById(R.id.btnExtractFrame);
        if (btnExtractFrame != null) {
            btnExtractFrame.setOnClickListener(v -> {
                if (selectedSpecs == null) return;
                long posMs = 0L;
                try {
                    if (videoPrepared) posMs = videoView.getCurrentPosition();
                    if (videoView.isPlaying()) {
                        videoView.pause();
                        ivPlayBtn.setVisibility(View.VISIBLE);
                    }
                } catch (Throwable ignored) {}
                FrameExtractorDialog.show(this, selectedSpecs, posMs, null);
            });
        }
        btnShowOrig.setOnClickListener(v -> switchStageSource(false));
        btnShowPrev.setOnClickListener(v -> switchStageSource(true));

        for (int i = 0; i < tabViews.length; i++) {
            final int idx = i;
            tabViews[i].setOnClickListener(v -> selectTab(idx));
        }

        // Motion Blur controls
        swBlur.setOnCheckedChangeListener((b, checked) -> { blurEnabled = checked; updateAllUi(); });
        cardBlurHyper.setOnClickListener(v -> {
            blurMode = VideoStudioEngine.BlurMode.HYPER_BLUR;
            if (!blurEnabled) swBlur.setChecked(true);
            updateAllUi();
        });
        cardBlurTrail.setOnClickListener(v -> {
            blurMode = VideoStudioEngine.BlurMode.TRAIL_BLUR;
            if (!blurEnabled) swBlur.setChecked(true);
            updateAllUi();
        });
        cardBlurCinema.setOnClickListener(v -> {
            blurMode = VideoStudioEngine.BlurMode.CINEMA_MCI;
            if (!blurEnabled) swBlur.setChecked(true);
            updateAllUi();
        });
        seekShutter.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                blurAngle = 90 + prog;
                updateBlurReadout();
                if (fromUser && !blurEnabled) swBlur.setChecked(true);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) { updateAllUi(); }
        });
        chipCurveBell.setOnClickListener(v -> { blurCurve = VideoStudioEngine.BlurCurve.BELL; updateAllUi(); });
        chipCurveTail.setOnClickListener(v -> { blurCurve = VideoStudioEngine.BlurCurve.TAIL; updateAllUi(); });
        chipCurveEcho.setOnClickListener(v -> { blurCurve = VideoStudioEngine.BlurCurve.ECHO; updateAllUi(); });

        // FPS Boost controls
        swInterp.setOnCheckedChangeListener((b, checked) -> { interpEnabled = checked; updateAllUi(); });
        chipFps30.setOnClickListener(v -> { targetFps = 30; if (!interpEnabled) swInterp.setChecked(true); updateAllUi(); });
        chipFps48.setOnClickListener(v -> { targetFps = 48; if (!interpEnabled) swInterp.setChecked(true); updateAllUi(); });
        chipFps60.setOnClickListener(v -> { targetFps = 60; if (!interpEnabled) swInterp.setChecked(true); updateAllUi(); });
        chipFps90.setOnClickListener(v -> { targetFps = 90; if (!interpEnabled) swInterp.setChecked(true); updateAllUi(); });
        chipFps120.setOnClickListener(v -> { targetFps = 120; if (!interpEnabled) swInterp.setChecked(true); updateAllUi(); });
        cardFpsHyper.setOnClickListener(v -> { interpEngine = VideoStudioEngine.InterpEngine.HYPER_FLOW; if (!interpEnabled) swInterp.setChecked(true); updateAllUi(); });
        cardFpsTurbo.setOnClickListener(v -> { interpEngine = VideoStudioEngine.InterpEngine.TURBO_MCI; if (!interpEnabled) swInterp.setChecked(true); updateAllUi(); });
        cardFpsPro.setOnClickListener(v -> { interpEngine = VideoStudioEngine.InterpEngine.CINEMA_PRO; if (!interpEnabled) swInterp.setChecked(true); updateAllUi(); });

        // Sharpen controls
        swSharpen.setOnCheckedChangeListener((b, checked) -> { sharpenEnabled = checked; updateAllUi(); });
        seekSharpen.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                sharpenPct = 10 + prog;
                updateSharpenReadout();
                if (fromUser && !sharpenEnabled) swSharpen.setChecked(true);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) { updateAllUi(); }
        });

        // Export controls
        chipResOrig.setOnClickListener(v -> { maxHeight = 0; updateAllUi(); });
        chipRes1080.setOnClickListener(v -> { maxHeight = 1080; updateAllUi(); });
        chipRes720.setOnClickListener(v -> { maxHeight = 720; updateAllUi(); });
        chipQualTurbo.setOnClickListener(v -> { exportQuality = VideoStudioEngine.ExportQuality.TURBO; updateAllUi(); });
        chipQualBal.setOnClickListener(v -> { exportQuality = VideoStudioEngine.ExportQuality.BALANCED; updateAllUi(); });
        chipQualHigh.setOnClickListener(v -> { exportQuality = VideoStudioEngine.ExportQuality.STUDIO_HQ; updateAllUi(); });

        btnPreview3s.setOnClickListener(v -> startRender(true));
        btnExportVideo.setOnClickListener(v -> startRender(false));

        findViewById(R.id.btnCancelRender).setOnClickListener(v -> {
            tvRenderStage.setText("Cancelling...");
            VideoStudioEngine.cancelActive();
        });

        findViewById(R.id.btnResultWatch).setOnClickListener(v -> {
            if (lastResult != null && lastResult.savedItem != null) {
                DownloadItem it = lastResult.savedItem;
                Intent player = new Intent(this, MediaPlayerActivity.class);
                player.putExtra(MediaPlayerActivity.EXTRA_URI, it.contentUri);
                player.putExtra(MediaPlayerActivity.EXTRA_TITLE, it.title);
                player.putExtra(MediaPlayerActivity.EXTRA_MIME, it.mimeType);
                player.putExtra(MediaPlayerActivity.EXTRA_FORMAT, it.formatLabel);
                player.putExtra(MediaPlayerActivity.EXTRA_PLATFORM, it.platform);
                player.putExtra(MediaPlayerActivity.EXTRA_IS_AUDIO, false);
                player.putExtra(MediaPlayerActivity.EXTRA_THUMB_PATH, it.thumbPath);
                startActivity(player);
                if (Build.VERSION.SDK_INT < 34) {
                    overridePendingTransition(R.anim.player_enter, R.anim.main_recede_player);
                }
            }
        });
        findViewById(R.id.btnResultShare).setOnClickListener(v -> {
            if (lastResult != null && lastResult.savedItem != null) {
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("video/mp4");
                share.putExtra(Intent.EXTRA_STREAM, Uri.parse(lastResult.savedItem.contentUri));
                share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(share, "Share video"));
            }
        });
        findViewById(R.id.btnResultEditAgain).setOnClickListener(v -> {
            resultOverlay.setVisibility(View.GONE);
            loadLibraryPicker();
            showPickerPane();
        });
        findViewById(R.id.btnResultDone).setOnClickListener(v -> finishWithTransition());
    }

    private void syncControlsFromState() {
        swBlur.setChecked(blurEnabled);
        swInterp.setChecked(interpEnabled);
        swSharpen.setChecked(sharpenEnabled);
        seekShutter.setProgress(Math.max(0, Math.min(630, blurAngle - 90)));
        seekSharpen.setProgress(Math.max(0, Math.min(90, sharpenPct - 10)));
        updateAllUi();
    }

    private void selectTab(int idx) {
        if (activeTab == idx) return;
        activeTab = idx;
        animateTransition();
        for (int i = 0; i < tabViews.length; i++) {
            boolean act = (i == idx);
            tabViews[i].setBackgroundResource(act ? R.drawable.bg_studio_card_on : android.R.color.transparent);
            int c = getColor(act ? R.color.white : R.color.accent_steel);
            tabIcons[i].setColorFilter(c);
            tabLabels[i].setTextColor(c);
            inspectorPanels[i].setVisibility(act ? View.VISIBLE : View.GONE);
        }
    }

    private void loadLibraryPicker() {
        studioLibraryList.removeAllViews();
        List<DownloadItem> all = HistoryStore.loadAll(this);
        List<DownloadItem> videos = new ArrayList<>();
        for (DownloadItem it : all) {
            if (!it.isAudio && !it.isImage) videos.add(it);
        }
        if (videos.isEmpty()) {
            tvLibEmpty.setVisibility(View.VISIBLE);
            return;
        }
        tvLibEmpty.setVisibility(View.GONE);
        LayoutInflater inf = LayoutInflater.from(this);
        for (DownloadItem it : videos) {
            View row = inf.inflate(R.layout.item_studio_video, studioLibraryList, false);
            clipRounded(row.findViewById(R.id.stThumbWrap), 9f);
            ImageView ivThumb = row.findViewById(R.id.ivStThumb);
            ImageView ivPh = row.findViewById(R.id.ivStPlaceholder);
            TextView tvDur = row.findViewById(R.id.tvStDuration);
            TextView tvT = row.findViewById(R.id.tvStTitle);
            TextView tvM = row.findViewById(R.id.tvStMeta);

            tvT.setText(it.title != null && !it.title.isEmpty() ? it.title : "Saved video");
            StringBuilder m = new StringBuilder();
            if (it.formatLabel != null && !it.formatLabel.isEmpty()) m.append(it.formatLabel);
            if (it.sizeBytes > 0) {
                if (m.length() > 0) m.append(" · ");
                m.append(UrlUtils.formatBytes(it.sizeBytes));
            }
            tvM.setText(m.length() > 0 ? m.toString() : "Video");

            if (it.durationSeconds > 0) {
                tvDur.setText(UrlUtils.formatDuration(it.durationSeconds));
                tvDur.setVisibility(View.VISIBLE);
            }

            Bitmap mem = ThumbCache.getCachedMemory(it.id);
            if (mem != null && !mem.isRecycled()) {
                ivThumb.setImageBitmap(mem);
                ivPh.setVisibility(View.GONE);
            } else {
                ioPool.execute(() -> {
                    ThumbCache.LoadedMeta lm = ThumbCache.loadOrExtract(getApplicationContext(), it);
                    if (lm.bitmap != null && !lm.bitmap.isRecycled()) {
                        mainHandler.post(() -> {
                            ivThumb.setImageBitmap(lm.bitmap);
                            ivPh.setVisibility(View.GONE);
                        });
                    }
                });
            }

            applyPress(row);
            row.setOnClickListener(v -> {
                VideoStudioEngine.VideoSpecs base = new VideoStudioEngine.VideoSpecs();
                base.contentUri = it.contentUri;
                base.localPath = it.localPath;
                base.displayName = it.title;
                base.sourceThumbPath = it.thumbPath;
                base.sourceItemId = it.id;
                base.sizeBytes = it.sizeBytes;
                base.durationSec = it.durationSeconds;
                openEditorForVideo(base);
            });
            studioLibraryList.addView(row);
        }
    }

    private void showPickerPane() {
        try {
            if (videoView != null) videoView.stopPlayback();
        } catch (Throwable ignored) {
        }
        lastPreviewFile = null;
        showingPreview = false;
        compareToggle.setVisibility(View.GONE);
        animateTransition();
        studioModeSwitchBar.setVisibility(View.VISIBLE);
        pickerPane.setVisibility(View.VISIBLE);
        editorPane.setVisibility(View.GONE);
        exportBar.setVisibility(View.GONE);
        btnChangeVideo.setVisibility(View.GONE);
        tvCoreBadge.setVisibility(View.VISIBLE);
        tvHeaderSub.setText("Select a clip to edit");
    }

    private void openEditorForVideo(VideoStudioEngine.VideoSpecs base) {
        selectedSpecs = base;
        lastPreviewFile = null;
        showingPreview = false;
        compareToggle.setVisibility(View.GONE);
        videoPrepared = false;

        animateTransition();
        studioModeSwitchBar.setVisibility(View.GONE);
        pickerPane.setVisibility(View.GONE);
        editorPane.setVisibility(View.VISIBLE);
        exportBar.setVisibility(View.VISIBLE);
        btnChangeVideo.setVisibility(View.VISIBLE);
        tvCoreBadge.setVisibility(View.GONE);
        tvHeaderSub.setText("Live studio · offline FFmpeg");
        tvSourceTitle.setText(base.displayName != null ? base.displayName : "Selected video");
        tvStageSpecsPill.setText("Probing…");

        loadStageUri(Uri.parse(base.contentUri), false);

        ioPool.execute(() -> {
            try {
                VideoStudioEngine.VideoSpecs probed = VideoStudioEngine.probeVideo(getApplicationContext(), base);
                mainHandler.post(() -> {
                    selectedSpecs = probed;
                    updateStageSpecsPill();
                    updateAllUi();
                });
            } catch (Throwable t) {
                mainHandler.post(() -> tvStageSpecsPill.setText("Ready"));
            }
        });
        updateAllUi();
    }

    private void loadStageUri(Uri uri, boolean autoPlay) {
        videoPrepared = false;
        try {
            videoView.setVideoURI(uri);
            videoView.setOnPreparedListener(mp -> {
                videoPrepared = true;
                mp.setLooping(true);
                if (autoPlay) {
                    videoView.start();
                    ivPlayBtn.setVisibility(View.GONE);
                } else {
                    videoView.seekTo(80);
                    ivPlayBtn.setVisibility(View.VISIBLE);
                }
            });
            videoView.setOnErrorListener((mp, w, e) -> {
                videoPrepared = false;
                return true;
            });
        } catch (Throwable ignored) {
        }
    }

    private void switchStageSource(boolean preview) {
        if (selectedSpecs == null) return;
        if (preview && (lastPreviewFile == null || !lastPreviewFile.exists())) return;
        showingPreview = preview;
        btnShowOrig.setBackgroundResource(preview ? 0 : R.drawable.bg_studio_badge_active);
        btnShowOrig.setTextColor(getColor(preview ? R.color.text_secondary : R.color.accent_ink));
        btnShowPrev.setBackgroundResource(preview ? R.drawable.bg_studio_badge_active : 0);
        btnShowPrev.setTextColor(getColor(preview ? R.color.accent_ink : R.color.text_secondary));
        tvStageModeBadge.setText(preview ? "EDITED 3s" : "ORIG");
        loadStageUri(preview ? Uri.fromFile(lastPreviewFile) : Uri.parse(selectedSpecs.contentUri), true);
    }

    private void togglePreviewPlayback() {
        if (!videoPrepared) return;
        try {
            if (videoView.isPlaying()) {
                videoView.pause();
                ivPlayBtn.setVisibility(View.VISIBLE);
            } else {
                videoView.start();
                ivPlayBtn.setVisibility(View.GONE);
            }
        } catch (Throwable ignored) {
        }
    }

    private void updateStageSpecsPill() {
        if (selectedSpecs == null) return;
        StringBuilder sb = new StringBuilder();
        if (selectedSpecs.width > 0 && selectedSpecs.height > 0) {
            sb.append(selectedSpecs.width).append("×").append(selectedSpecs.height);
        }
        if (selectedSpecs.fps > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(VideoStudioEngine.formatFps(selectedSpecs.fps));
            if (interpEnabled && targetFps > selectedSpecs.fps + 0.5) {
                sb.append(" → ").append(targetFps);
            }
        } else if (interpEnabled) {
            sb.append("→ ").append(targetFps).append(" fps");
        }
        tvStageSpecsPill.setText(sb.length() > 0 ? sb.toString() : "Ready");
    }

    private void updateBlurReadout() {
        int frames = VideoStudioEngine.angleToFrames(blurAngle);
        String feel = blurAngle < 135 ? "Subtle" : blurAngle < 270 ? "Film" : blurAngle < 480 ? "Smooth" : "Extreme";
        tvShutterReadout.setText(blurAngle + "° " + feel + " · " + frames + "f");
    }

    private void updateSharpenReadout() {
        String feel = sharpenPct < 35 ? "Subtle" : sharpenPct < 65 ? "Crisp" : "Ultra";
        tvSharpenReadout.setText(sharpenPct + "% · " + feel);
    }

    private void updateAllUi() {
        dotTabBlur.setVisibility(blurEnabled ? View.VISIBLE : View.GONE);
        dotTabFps.setVisibility(interpEnabled ? View.VISIBLE : View.GONE);
        dotTabCrisp.setVisibility(sharpenEnabled ? View.VISIBLE : View.GONE);

        // Blur panel
        cardBlurHyper.setBackgroundResource(blurMode == VideoStudioEngine.BlurMode.HYPER_BLUR ? R.drawable.bg_studio_card_on : R.drawable.bg_studio_card_off);
        cardBlurTrail.setBackgroundResource(blurMode == VideoStudioEngine.BlurMode.TRAIL_BLUR ? R.drawable.bg_studio_card_on : R.drawable.bg_studio_card_off);
        cardBlurCinema.setBackgroundResource(blurMode == VideoStudioEngine.BlurMode.CINEMA_MCI ? R.drawable.bg_studio_card_on : R.drawable.bg_studio_card_off);
        styleChip(chipCurveBell, blurCurve == VideoStudioEngine.BlurCurve.BELL);
        styleChip(chipCurveTail, blurCurve == VideoStudioEngine.BlurCurve.TAIL);
        styleChip(chipCurveEcho, blurCurve == VideoStudioEngine.BlurCurve.ECHO);
        updateBlurReadout();
        if (blurEnabled) {
            String m = blurMode == VideoStudioEngine.BlurMode.HYPER_BLUR ? "Hyper"
                    : blurMode == VideoStudioEngine.BlurMode.TRAIL_BLUR ? "Trail" : "Cinema MCI";
            tvBlurStatusSub.setText("Active · " + m + " · " + blurAngle + "° shutter");
            tvBlurStatusSub.setTextColor(getColor(R.color.status_ok));
        } else {
            tvBlurStatusSub.setText("Tap switch to enable real shutter blur");
            tvBlurStatusSub.setTextColor(getColor(R.color.text_secondary));
        }

        // FPS panel
        double srcFps = selectedSpecs != null ? selectedSpecs.fps : 0;
        styleChip(chipFps30, targetFps == 30);
        styleChip(chipFps48, targetFps == 48);
        styleChip(chipFps60, targetFps == 60);
        styleChip(chipFps90, targetFps == 90);
        styleChip(chipFps120, targetFps == 120);
        cardFpsHyper.setBackgroundResource(interpEngine == VideoStudioEngine.InterpEngine.HYPER_FLOW ? R.drawable.bg_studio_card_on : R.drawable.bg_studio_card_off);
        cardFpsTurbo.setBackgroundResource(interpEngine == VideoStudioEngine.InterpEngine.TURBO_MCI ? R.drawable.bg_studio_card_on : R.drawable.bg_studio_card_off);
        cardFpsPro.setBackgroundResource(interpEngine == VideoStudioEngine.InterpEngine.CINEMA_PRO ? R.drawable.bg_studio_card_on : R.drawable.bg_studio_card_off);

        if (srcFps > 1.0) {
            double mult = targetFps / srcFps;
            tvFpsBoostBadge.setText(String.format(Locale.US, "%.0f → %d FPS · %.1f×", srcFps, targetFps, mult));
        } else {
            tvFpsBoostBadge.setText("→ " + targetFps + " FPS");
        }
        if (interpEnabled) {
            String e = interpEngine == VideoStudioEngine.InterpEngine.HYPER_FLOW ? "Hyper Flow"
                    : interpEngine == VideoStudioEngine.InterpEngine.TURBO_MCI ? "Turbo MCI (Multi-Core)" : "Cinema Pro";
            tvFpsStatusSub.setText("Active · " + e + " → " + targetFps + " FPS");
            tvFpsStatusSub.setTextColor(getColor(R.color.status_ok));
        } else {
            tvFpsStatusSub.setText("Real synthesized intermediate frames");
            tvFpsStatusSub.setTextColor(getColor(R.color.text_secondary));
        }
        if (interpEngine == VideoStudioEngine.InterpEngine.HYPER_FLOW) {
            tvInterpNote.setText("Hyper Flow uses cut-safe framerate interpolation (20..235, scene=8.2) + Lanczos + hardware H.264 encode.");
        } else if (interpEngine == VideoStudioEngine.InterpEngine.TURBO_MCI) {
            tvInterpNote.setText("Turbo MCI runs " + VideoStudioEngine.recommendedWorkers() + " parallel cores with AOBMC + EPZS search=20 real optical-flow motion vectors.");
        } else {
            tvInterpNote.setText("Cinema Pro uses multi-core bidirectional UMH AOBMC (search=32, adaptive 8×8 blocks, vsbmc=1, scd=10). Best real quality.");
        }

        // Sharpen
        updateSharpenReadout();

        // Export
        styleChip(chipResOrig, maxHeight == 0);
        styleChip(chipRes1080, maxHeight == 1080);
        styleChip(chipRes720, maxHeight == 720);
        styleChip(chipQualTurbo, exportQuality == VideoStudioEngine.ExportQuality.TURBO);
        styleChip(chipQualBal, exportQuality == VideoStudioEngine.ExportQuality.BALANCED);
        styleChip(chipQualHigh, exportQuality == VideoStudioEngine.ExportQuality.STUDIO_HQ);

        List<String> steps = new ArrayList<>();
        if (interpEnabled) steps.add(targetFps + "fps " + (interpEngine == VideoStudioEngine.InterpEngine.HYPER_FLOW ? "Flow" : "MCI"));
        if (blurEnabled) steps.add(blurAngle + "° Blur (" + VideoStudioEngine.angleToFrames(blurAngle) + "f)");
        if (sharpenEnabled) steps.add("Crisp " + sharpenPct + "%");
        String summary = steps.isEmpty() ? "No effects enabled yet" : android.text.TextUtils.join("  →  ", steps);
        tvPipelineSummary.setText(summary);
        if (!showingPreview) tvStageModeBadge.setText(steps.isEmpty() ? "RAW" : android.text.TextUtils.join(" · ", steps));

        updateStageSpecsPill();

        boolean ready = !steps.isEmpty();
        btnExportVideo.setAlpha(ready ? 1f : 0.42f);
        btnPreview3s.setAlpha(ready ? 1f : 0.42f);
        if (!ready) {
            tvExportBtn.setText("Enable a Feature");
        } else if (interpEnabled && blurEnabled) {
            tvExportBtn.setText("Export " + targetFps + " FPS + Blur");
        } else if (interpEnabled) {
            tvExportBtn.setText("Export " + targetFps + " FPS");
        } else if (blurEnabled) {
            tvExportBtn.setText("Export Motion Blur");
        } else {
            tvExportBtn.setText("Export Crisp Video");
        }
    }

    private void startRender(boolean previewOnly) {
        if (selectedSpecs == null) return;
        if (!blurEnabled && !interpEnabled && !sharpenEnabled) {
            toast("Turn on Motion Blur, FPS Boost, or Crisp first");
            return;
        }
        if (!previewOnly && interpEnabled && selectedSpecs.fps > 1.0 && targetFps <= selectedSpecs.fps + 0.5) {
            new AlertDialog.Builder(this, R.style.ObsidianDialog)
                    .setTitle("Already " + VideoStudioEngine.formatFps(selectedSpecs.fps))
                    .setMessage("Target " + targetFps + " FPS isn't higher than the source frame rate. Continue anyway?")
                    .setPositiveButton("Continue", (d, w) -> beginRender(false))
                    .setNegativeButton("Pick Higher", null)
                    .show();
            return;
        }
        beginRender(previewOnly);
    }

    private void beginRender(boolean previewOnly) {
        double seekSec = 0.0;
        try {
            if (previewOnly && !showingPreview && videoView != null) {
                int posMs = videoView.getCurrentPosition();
                if (posMs > 300) seekSec = posMs / 1000.0;
            }
            if (videoView != null && videoView.isPlaying()) {
                videoView.pause();
                ivPlayBtn.setVisibility(View.VISIBLE);
            }
        } catch (Throwable ignored) {
        }

        VideoStudioEngine.EditRequest req = new VideoStudioEngine.EditRequest();
        req.source = selectedSpecs;
        req.enableBlur = blurEnabled;
        req.blurMode = blurMode;
        req.blurCurve = blurCurve;
        req.blurAngle = blurAngle;
        req.enableInterp = interpEnabled;
        req.targetFps = targetFps;
        req.interpEngine = interpEngine;
        req.enableSharpen = sharpenEnabled;
        req.sharpenPercent = sharpenPct;
        req.maxHeight = maxHeight;
        req.quality = exportQuality;
        req.previewOnly = previewOnly;
        req.previewStartSec = seekSec;

        rendering = true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        renderOverlay.setVisibility(View.VISIBLE);
        renderProgressBar.setIndeterminate(true);
        renderProgressBar.setProgress(0);
        tvWorkerBadge.setText("STARTING");
        tvRenderStage.setText(previewOnly ? "Rendering 3s preview..." : "Preparing video...");
        tvRenderStats.setText("Launching FFmpeg engine…");

        ioPool.execute(() -> {
            try {
                VideoStudioEngine.EditResult res = VideoStudioEngine.processVideo(
                        getApplicationContext(),
                        req,
                        (stage, pct, stats, workers) -> mainHandler.post(() -> {
                            tvWorkerBadge.setText(workers > 1 ? (workers + " CORES TURBO") : "TURBO ENGINE");
                            tvRenderStage.setText(stage);
                            tvRenderStats.setText(stats);
                            boolean ind = pct <= 0;
                            renderProgressBar.setIndeterminate(ind);
                            if (!ind) {
                                int scaled = Math.max(0, Math.min(1000, pct * 10));
                                if (progressAnim != null) progressAnim.cancel();
                                progressAnim = ObjectAnimator.ofInt(renderProgressBar, "progress", renderProgressBar.getProgress(), scaled);
                                progressAnim.setDuration(210);
                                progressAnim.setInterpolator(new DecelerateInterpolator());
                                progressAnim.start();
                            }
                        })
                );
                mainHandler.post(() -> {
                    rendering = false;
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    renderOverlay.setVisibility(View.GONE);
                    if (res.isPreview && res.previewFile != null && res.previewFile.exists()) {
                        lastPreviewFile = res.previewFile;
                        compareToggle.setVisibility(View.VISIBLE);
                        switchStageSource(true);
                        toast(String.format(Locale.US, "3s preview ready in %.1fs (%s)",
                                res.elapsedMs / 1000.0,
                                VideoStudioEngine.formatFps(res.outSpecs.fps)));
                    } else {
                        showVerifiedResult(res);
                    }
                });
            } catch (VideoStudioEngine.CancelledException ce) {
                mainHandler.post(() -> {
                    rendering = false;
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    renderOverlay.setVisibility(View.GONE);
                    toast("Render cancelled");
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    rendering = false;
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    renderOverlay.setVisibility(View.GONE);
                    new AlertDialog.Builder(this, R.style.ObsidianDialog)
                            .setTitle("Render failed")
                            .setMessage(t.getMessage() != null ? t.getMessage() : "Unknown FFmpeg error")
                            .setPositiveButton("OK", null)
                            .show();
                });
            }
        });
    }

    private void showVerifiedResult(VideoStudioEngine.EditResult res) {
        lastResult = res;
        double inFps = selectedSpecs != null ? selectedSpecs.fps : 0;
        double outFps = res.outSpecs != null ? res.outSpecs.fps : 0;
        tvResultBefore.setText(inFps > 0 ? VideoStudioEngine.formatFps(inFps) : "Source");
        tvResultAfter.setText(outFps > 0 ? VideoStudioEngine.formatFps(outFps) : "Done");

        StringBuilder meta = new StringBuilder();
        meta.append("Pipeline: ").append(res.appliedSummary).append("\n");
        if (res.outSpecs != null && res.outSpecs.width > 0) {
            meta.append("Output: ").append(res.outSpecs.width).append("×").append(res.outSpecs.height).append(" · ");
        }
        meta.append(UrlUtils.formatBytes(res.savedItem.sizeBytes)).append("\n");
        meta.append(String.format(Locale.US, "Rendered in %.1fs · %s (%d× worker%s)\n",
                res.elapsedMs / 1000.0, res.encoderUsed, res.workersUsed, res.workersUsed > 1 ? "s" : ""));
        meta.append("Saved to: ").append(AppSettings.getSaveFolderDisplay(this));
        tvResultMeta.setText(meta.toString());
        resultOverlay.setVisibility(View.VISIBLE);
    }

    private void styleChip(TextView tv, boolean active) {
        tv.setBackgroundResource(active ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
        tv.setTextColor(getColor(active ? R.color.chip_active_text : R.color.text_secondary));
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

    private void animateTransition() {
        AutoTransition t = new AutoTransition();
        t.setDuration(190);
        t.setInterpolator(new DecelerateInterpolator(2f));
        TransitionManager.beginDelayedTransition(studioRoot, t);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
