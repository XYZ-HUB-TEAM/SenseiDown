package com.videofetch.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pure OLED offline Image Studio editor:
 * Adjust · Filters · Manga (#27) · Blur · Crop · Enhance (FFmpeg CAS/hqdn3d/deband/Lanczos 2x) · Export (JPG/PNG/WEBP).
 */
public class ImageEditorActivity extends Activity {
    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_LOCAL_PATH = "local_path";
    public static final String EXTRA_TITLE = "title";

    private static final String[] ADJUST_NAMES = {
            "Brightness", "Contrast", "Saturation", "Warmth",
            "Fade", "Shadows", "Highlights", "Sharpness", "Grain"
    };

    private SnowBackgroundView imageSnowBg;
    private ImageView ivPreview, btnUndo;
    private CompareWipeView compareWipeView;
    private TextView tvSub, tvDimBadge, tvStageHint, btnWipe, btnCompare, btnReset, btnExport;
    private TextView tvAdjustName, tvAdjustVal, tvFilterStrengthVal, tvBlurVal, tvVignetteVal;
    private TextView tvSharpenVal, tvDenoiseVal, tvExportQualityVal, tvExportEstimate;
    private TextView btnMangaOff, btnMangaHalftone, btnMangaInk, btnMangaPrint;
    private TextView chipMangaDot, chipMangaEdge, chipMangaThresh;
    private TextView btnPaperWhite, btnPaperCream, btnPaperNoir, tvMangaParamVal;
    private TextView btnBlurOff, btnBlurFull, btnBlurPortrait;
    private TextView btnToggleDeband;
    private TextView btnUpscaleOff, btnUpscaleFast, btnUpscaleNormal, btnUpscaleAnime;
    private TextView btnAnimeTierFast, btnAnimeTierPro;
    private TextView btnAiScale2x, btnAiScale4x;
    private TextView btnFmtJpg, btnFmtPng, btnFmtWebp;
    private View imgStage, imgExportOverlay, cropFlipH, cropFlipV;
    private ProgressBar imgLoadSpinner, imgExportBar;
    private TextView tvExportStage, tvExportPct;
    private SeekBar seekAdjust, seekFilterStrength, seekMangaParam, seekBlurAmount, seekVignette;
    private SeekBar seekSharpen, seekDenoise, seekExportQuality;
    private LinearLayout adjustChipRow, filterCardRow, cropRatioRow;

    private TextView[] toolTabs;
    private View[] toolPanels;
    private TextView[] adjustChips;
    private View[] filterCards;
    private ImageView[] filterThumbViews;
    private TextView[] cropChips;

    private String contentUriStr, localPath, displayTitle;
    private ImageStudioEngine.LoadedSource source;
    private ImageStudioEngine.EditParams params = new ImageStudioEngine.EditParams();
    private final Deque<ImageStudioEngine.EditParams> undoStack = new ArrayDeque<>();
    private ImageStudioEngine.EditParams preDragSnapshot = null;

    private Bitmap currentRendered;
    private Bitmap beforeBaseline;
    private String lastGeomKey = "";
    private boolean wipeMode = false;
    private int activeTab = 0;
    private int activeAdjustIdx = 0;
    private int activeMangaParam = 0; // 0=Dot Size, 1=Ink Weight, 2=Threshold
    private boolean comparingOriginal = false;
    private boolean syncingUi = false;
    private boolean exporting = false;
    private java.util.concurrent.atomic.AtomicBoolean activeDownloadCancel = null;
    private boolean suppressPreviewDebounce = false;

    private final ExecutorService renderPool = Executors.newSingleThreadExecutor();
    private final ExecutorService exportPool = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicInteger renderGen = new AtomicInteger(0);
    private Runnable pendingRender;

    // Pinch-to-zoom & pan state
    private float zoomScale = 1f;
    private float panX = 0f, panY = 0f;
    private float lastTouchX = 0f, lastTouchY = 0f;
    private boolean draggingPan = false;
    private ScaleGestureDetector scaleDetector;
    private GestureDetector gestureDetector;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_image_editor);

        Intent in = getIntent();
        contentUriStr = in != null ? in.getStringExtra(EXTRA_URI) : null;
        localPath = in != null ? in.getStringExtra(EXTRA_LOCAL_PATH) : null;
        displayTitle = in != null ? in.getStringExtra(EXTRA_TITLE) : null;

        bindViews();
        initSnow();
        buildDynamicChips();
        wireEvents();
        setupZoomGestures();
        syncAllControls();
        loadImageAsync();
    }

    private void bindViews() {
        imageSnowBg = findViewById(R.id.imageSnowBg);
        imgStage = findViewById(R.id.imgStage);
        ivPreview = findViewById(R.id.ivImgPreview);
        compareWipeView = findViewById(R.id.imgCompareWipe);
        btnUndo = findViewById(R.id.btnImgUndo);
        btnReset = findViewById(R.id.btnImgReset);
        btnWipe = findViewById(R.id.btnImgWipe);
        btnCompare = findViewById(R.id.btnImgCompare);
        btnExport = findViewById(R.id.btnImgExport);
        tvSub = findViewById(R.id.tvImgSub);
        tvDimBadge = findViewById(R.id.tvImgDimBadge);
        tvStageHint = findViewById(R.id.tvImgStageHint);
        imgLoadSpinner = findViewById(R.id.imgLoadSpinner);

        toolTabs = new TextView[]{
                findViewById(R.id.tabImgAdjust),
                findViewById(R.id.tabImgFilters),
                findViewById(R.id.tabImgManga),
                findViewById(R.id.tabImgBlur),
                findViewById(R.id.tabImgCrop),
                findViewById(R.id.tabImgEnhance),
                findViewById(R.id.tabImgExport)
        };
        toolPanels = new View[]{
                findViewById(R.id.panelImgAdjust),
                findViewById(R.id.panelImgFilters),
                findViewById(R.id.panelImgManga),
                findViewById(R.id.panelImgBlur),
                findViewById(R.id.panelImgCrop),
                findViewById(R.id.panelImgEnhance),
                findViewById(R.id.panelImgExport)
        };

        adjustChipRow = findViewById(R.id.adjustChipRow);
        tvAdjustName = findViewById(R.id.tvAdjustParamName);
        tvAdjustVal = findViewById(R.id.tvAdjustParamVal);
        seekAdjust = findViewById(R.id.seekAdjust);

        filterCardRow = findViewById(R.id.filterCardRow);
        seekFilterStrength = findViewById(R.id.seekFilterStrength);
        tvFilterStrengthVal = findViewById(R.id.tvFilterStrengthVal);

        btnMangaOff = findViewById(R.id.btnMangaOff);
        btnMangaHalftone = findViewById(R.id.btnMangaHalftone);
        btnMangaInk = findViewById(R.id.btnMangaInk);
        btnMangaPrint = findViewById(R.id.btnMangaPrint);
        chipMangaDot = findViewById(R.id.chipMangaDot);
        chipMangaEdge = findViewById(R.id.chipMangaEdge);
        chipMangaThresh = findViewById(R.id.chipMangaThresh);
        seekMangaParam = findViewById(R.id.seekMangaParam);
        tvMangaParamVal = findViewById(R.id.tvMangaParamVal);
        btnPaperWhite = findViewById(R.id.btnPaperWhite);
        btnPaperCream = findViewById(R.id.btnPaperCream);
        btnPaperNoir = findViewById(R.id.btnPaperNoir);

        btnBlurOff = findViewById(R.id.btnBlurOff);
        btnBlurFull = findViewById(R.id.btnBlurFull);
        btnBlurPortrait = findViewById(R.id.btnBlurPortrait);
        seekBlurAmount = findViewById(R.id.seekBlurAmount);
        tvBlurVal = findViewById(R.id.tvBlurVal);
        seekVignette = findViewById(R.id.seekVignette);
        tvVignetteVal = findViewById(R.id.tvVignetteVal);

        cropRatioRow = findViewById(R.id.cropRatioRow);
        cropFlipH = findViewById(R.id.btnCropFlipH);
        cropFlipV = findViewById(R.id.btnCropFlipV);

        seekSharpen = findViewById(R.id.seekEnhanceSharpen);
        tvSharpenVal = findViewById(R.id.tvSharpenVal);
        seekDenoise = findViewById(R.id.seekEnhanceDenoise);
        tvDenoiseVal = findViewById(R.id.tvDenoiseVal);
        btnToggleDeband = findViewById(R.id.btnToggleDeband);
        btnUpscaleOff = findViewById(R.id.btnUpscaleOff);
        btnUpscaleFast = findViewById(R.id.btnUpscaleFast);
        btnUpscaleNormal = findViewById(R.id.btnUpscaleNormal);
        btnUpscaleAnime = findViewById(R.id.btnUpscaleAnime);
        btnAnimeTierFast = findViewById(R.id.btnAnimeTierFast);
        btnAnimeTierPro = findViewById(R.id.btnAnimeTierPro);
        btnAiScale2x = findViewById(R.id.btnAiScale2x);
        btnAiScale4x = findViewById(R.id.btnAiScale4x);

        btnFmtJpg = findViewById(R.id.btnFmtJpg);
        btnFmtPng = findViewById(R.id.btnFmtPng);
        btnFmtWebp = findViewById(R.id.btnFmtWebp);
        seekExportQuality = findViewById(R.id.seekExportQuality);
        tvExportQualityVal = findViewById(R.id.tvExportQualityVal);
        tvExportEstimate = findViewById(R.id.tvExportEstimate);

        imgExportOverlay = findViewById(R.id.imgExportOverlay);
        imgExportBar = findViewById(R.id.imgExportBar);
        tvExportStage = findViewById(R.id.tvImgExportStage);
        tvExportPct = findViewById(R.id.tvImgExportPct);
    }

    private void initSnow() {
        boolean snowOn = AppSettings.isSnowEnabled(this);
        if (imageSnowBg != null) {
            imageSnowBg.syncFromSharedSky();
            imageSnowBg.setVisibility(snowOn ? View.VISIBLE : View.GONE);
            imageSnowBg.setRunning(snowOn);
        }
    }

    private void buildDynamicChips() {
        // Adjust parameter chips
        adjustChips = new TextView[ADJUST_NAMES.length];
        for (int i = 0; i < ADJUST_NAMES.length; i++) {
            final int idx = i;
            TextView tv = makePill(ADJUST_NAMES[i], 12, 11.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            lp.setMarginEnd(dp(6));
            tv.setLayoutParams(lp);
            tv.setOnClickListener(v -> {
                activeAdjustIdx = idx;
                syncAdjustControls();
            });
            adjustChipRow.addView(tv);
            adjustChips[i] = tv;
        }

        // Filter preset thumbnail cards
        ImageStudioEngine.FilterPreset[] presets = ImageStudioEngine.FilterPreset.values();
        filterCards = new View[presets.length];
        filterThumbViews = new ImageView[presets.length];
        for (int i = 0; i < presets.length; i++) {
            final ImageStudioEngine.FilterPreset preset = presets[i];
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setPadding(dp(3), dp(3), dp(3), dp(4));
            card.setBackgroundResource(R.drawable.bg_studio_card_off);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(60), dp(78));
            clp.setMarginEnd(dp(7));
            card.setLayoutParams(clp);
            card.setClickable(true);
            card.setFocusable(true);

            ImageView iv = new ImageView(this);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
            iv.setLayoutParams(ilp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackgroundResource(R.drawable.bg_input);
            iv.setClipToOutline(true);
            iv.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
            card.addView(iv);

            TextView label = new TextView(this);
            label.setText(preset.label);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
            label.setTextColor(getColor(R.color.text_secondary));
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(4);
            label.setLayoutParams(tlp);
            card.addView(label);

            card.setOnClickListener(v -> {
                if (params.filterPreset == preset) return;
                pushUndo();
                params.filterPreset = preset;
                syncFilterCards();
                scheduleRender(false);
            });
            filterCardRow.addView(card);
            filterCards[i] = card;
            filterThumbViews[i] = iv;
        }

        // Crop ratio chips
        ImageStudioEngine.AspectRatio[] ratios = ImageStudioEngine.AspectRatio.values();
        cropChips = new TextView[ratios.length];
        for (int i = 0; i < ratios.length; i++) {
            final ImageStudioEngine.AspectRatio ar = ratios[i];
            TextView tv = makePill(ar.label, 6, 11f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) lp.setMarginStart(dp(3));
            if (i < ratios.length - 1) lp.setMarginEnd(dp(3));
            tv.setLayoutParams(lp);
            tv.setOnClickListener(v -> {
                if (params.aspectRatio == ar) return;
                pushUndo();
                params.aspectRatio = ar;
                syncCropControls();
                updateReadouts();
                scheduleRender(true);
            });
            cropRatioRow.addView(tv);
            cropChips[i] = tv;
        }
    }

    private TextView makePill(String text, int padHDp, float sp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(padHDp), 0, dp(padHDp), 0);
        tv.setBackgroundResource(R.drawable.bg_chip_inactive);
        tv.setTextColor(getColor(R.color.text_secondary));
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private void wireEvents() {
        findViewById(R.id.btnImgBack).setOnClickListener(v -> onBackPressed());
        btnUndo.setOnClickListener(v -> performUndo());
        btnReset.setOnClickListener(v -> {
            if (!params.hasVisualEdits()) return;
            pushUndo();
            params.resetVisuals();
            syncAllControls();
            scheduleRender(true);
            toast("Edits reset");
        });

        for (int i = 0; i < toolTabs.length; i++) {
            final int idx = i;
            toolTabs[i].setOnClickListener(v -> selectToolTab(idx));
        }
        syncToolTabStates();

        // Toggle live interactive Before / After wipe slider
        if (btnWipe != null) {
            btnWipe.setOnClickListener(v -> {
                if (source == null || source.preview == null) return;
                wipeMode = !wipeMode;
                if (wipeMode) {
                    comparingOriginal = false;
                    btnWipe.setBackgroundResource(R.drawable.bg_chip_active);
                    btnWipe.setTextColor(getColor(R.color.chip_active_text));
                    btnWipe.setText("⇄ Wipe On");
                    ivPreview.setVisibility(View.INVISIBLE);
                    if (compareWipeView != null) {
                        compareWipeView.resetSplit();
                        compareWipeView.setTransform(zoomScale, panX, panY);
                        compareWipeView.setVisibility(View.VISIBLE);
                    }
                    if (tvStageHint != null) {
                        tvStageHint.setText("Drag divider to compare Before / After");
                        tvStageHint.setVisibility(View.VISIBLE);
                    }
                    scheduleRender(true);
                } else {
                    btnWipe.setBackgroundResource(R.drawable.bg_duration_pill);
                    btnWipe.setTextColor(getColor(R.color.text_primary));
                    btnWipe.setText("⇄ Wipe");
                    if (compareWipeView != null) compareWipeView.setVisibility(View.GONE);
                    ivPreview.setVisibility(View.VISIBLE);
                    if (currentRendered != null && !currentRendered.isRecycled()) {
                        ivPreview.setImageBitmap(currentRendered);
                    }
                    updateReadouts();
                }
            });
        }

        // Hold to compare original vs edited
        btnCompare.setOnTouchListener((v, ev) -> {
            if (source == null || source.preview == null) return true;
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                comparingOriginal = true;
                if (wipeMode && compareWipeView != null) compareWipeView.setVisibility(View.GONE);
                ivPreview.setVisibility(View.VISIBLE);
                ivPreview.setImageBitmap(source.preview);
                btnCompare.setText("Original");
                btnCompare.setTextColor(getColor(R.color.accent_white));
                return true;
            } else if (ev.getActionMasked() == MotionEvent.ACTION_UP || ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                comparingOriginal = false;
                if (wipeMode && compareWipeView != null) {
                    ivPreview.setVisibility(View.INVISIBLE);
                    compareWipeView.setVisibility(View.VISIBLE);
                } else if (currentRendered != null && !currentRendered.isRecycled()) {
                    ivPreview.setImageBitmap(currentRendered);
                }
                btnCompare.setText("Hold");
                btnCompare.setTextColor(getColor(R.color.text_primary));
                return true;
            }
            return false;
        });

        // Adjust seekbar
        tvAdjustVal.setOnClickListener(v -> {
            if (getAdjustValue(activeAdjustIdx) == 0) return;
            pushUndo();
            setAdjustValue(activeAdjustIdx, 0);
            syncAdjustControls();
            if (activeAdjustIdx == 7) {
                syncEnhanceControls();
                updateReadouts();
            }
            scheduleRender(false);
        });
        seekAdjust.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser || syncingUi) return;
                int v = progressToAdjust(activeAdjustIdx, progress);
                setAdjustValue(activeAdjustIdx, v);
                tvAdjustVal.setText(formatSigned(activeAdjustIdx, v));
                refreshAdjustChipMarkers();
                if (activeAdjustIdx == 7) {
                    syncEnhanceControls();
                    updateReadouts();
                } else {
                    updateActionState();
                }
                scheduleRender(false);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                preDragSnapshot = params.copy();
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                commitDragUndo();
            }
        });

        // Filter strength
        seekFilterStrength.setOnSeekBarChangeListener(new SimpleSeekListener(
                () -> preDragSnapshot = params.copy(),
                p -> {
                    params.filterStrength = p;
                    tvFilterStrengthVal.setText(p + "%");
                    updateActionState();
                    scheduleRender(false);
                },
                this::commitDragUndo
        ));

        // Manga / Halftone Comic controls (#27)
        btnMangaOff.setOnClickListener(v -> setMangaMode(ImageStudioEngine.MangaMode.NONE));
        btnMangaHalftone.setOnClickListener(v -> setMangaMode(ImageStudioEngine.MangaMode.SCREENTONE));
        btnMangaInk.setOnClickListener(v -> setMangaMode(ImageStudioEngine.MangaMode.INK_LINE));
        btnMangaPrint.setOnClickListener(v -> setMangaMode(ImageStudioEngine.MangaMode.CLASSIC_PRINT));
        chipMangaDot.setOnClickListener(v -> { activeMangaParam = 0; syncMangaControls(); });
        chipMangaEdge.setOnClickListener(v -> { activeMangaParam = 1; syncMangaControls(); });
        chipMangaThresh.setOnClickListener(v -> { activeMangaParam = 2; syncMangaControls(); });
        btnPaperWhite.setOnClickListener(v -> setMangaPaper(ImageStudioEngine.MangaPaper.WHITE));
        btnPaperCream.setOnClickListener(v -> setMangaPaper(ImageStudioEngine.MangaPaper.CREAM));
        btnPaperNoir.setOnClickListener(v -> setMangaPaper(ImageStudioEngine.MangaPaper.NOIR_INK));
        seekMangaParam.setOnSeekBarChangeListener(new SimpleSeekListener(
                () -> preDragSnapshot = params.copy(),
                p -> {
                    if (activeMangaParam == 0) {
                        params.mangaDotSize = Math.max(1, p);
                        tvMangaParamVal.setText(params.mangaDotSize + "%");
                    } else if (activeMangaParam == 1) {
                        params.mangaEdge = p;
                        tvMangaParamVal.setText(p + "%");
                    } else {
                        params.mangaThreshold = p - 50;
                        tvMangaParamVal.setText(params.mangaThreshold > 0 ? ("+" + params.mangaThreshold) : String.valueOf(params.mangaThreshold));
                    }
                    if (params.mangaMode == ImageStudioEngine.MangaMode.NONE) {
                        params.mangaMode = ImageStudioEngine.MangaMode.SCREENTONE;
                        syncMangaControls();
                    }
                    updateActionState();
                    scheduleRender(false);
                },
                this::commitDragUndo
        ));

        // Blur controls
        btnBlurOff.setOnClickListener(v -> setBlurMode(ImageStudioEngine.BlurMode.NONE));
        btnBlurFull.setOnClickListener(v -> setBlurMode(ImageStudioEngine.BlurMode.FULL));
        btnBlurPortrait.setOnClickListener(v -> setBlurMode(ImageStudioEngine.BlurMode.RADIAL_PORTRAIT));
        seekBlurAmount.setOnSeekBarChangeListener(new SimpleSeekListener(
                () -> preDragSnapshot = params.copy(),
                p -> {
                    params.blurAmount = p;
                    tvBlurVal.setText(p + "%");
                    if (p > 0 && params.blurMode == ImageStudioEngine.BlurMode.NONE) {
                        params.blurMode = ImageStudioEngine.BlurMode.FULL;
                        syncBlurControls();
                    }
                    updateActionState();
                    scheduleRender(false);
                },
                this::commitDragUndo
        ));
        seekVignette.setOnSeekBarChangeListener(new SimpleSeekListener(
                () -> preDragSnapshot = params.copy(),
                p -> {
                    params.vignette = p;
                    tvVignetteVal.setText(p + "%");
                    updateActionState();
                    scheduleRender(false);
                },
                this::commitDragUndo
        ));

        // Crop / Transform
        findViewById(R.id.btnCropRotate).setOnClickListener(v -> {
            pushUndo();
            params.rotationDeg = (params.rotationDeg + 90) % 360;
            resetZoom(true);
            syncCropControls();
            updateReadouts();
            scheduleRender(true);
        });
        cropFlipH.setOnClickListener(v -> {
            pushUndo();
            params.flipH = !params.flipH;
            syncCropControls();
            scheduleRender(true);
        });
        cropFlipV.setOnClickListener(v -> {
            pushUndo();
            params.flipV = !params.flipV;
            syncCropControls();
            scheduleRender(true);
        });
        findViewById(R.id.btnCropReset).setOnClickListener(v -> {
            if (!params.hasTransform()) return;
            pushUndo();
            params.rotationDeg = 0;
            params.flipH = false;
            params.flipV = false;
            params.aspectRatio = ImageStudioEngine.AspectRatio.FREE;
            resetZoom(true);
            syncCropControls();
            updateReadouts();
            scheduleRender(true);
        });

        // Enhance (FFmpeg) — unified with Adjust -> Sharpness
        seekSharpen.setOnSeekBarChangeListener(new SimpleSeekListener(
                () -> preDragSnapshot = params.copy(),
                p -> {
                    params.sharpenPct = p;
                    tvSharpenVal.setText(p + "%");
                    if (activeAdjustIdx == 7) syncAdjustControls();
                    else refreshAdjustChipMarkers();
                    updateReadouts();
                    scheduleRender(false);
                },
                this::commitDragUndo
        ));
        seekDenoise.setOnSeekBarChangeListener(new SimpleSeekListener(
                () -> preDragSnapshot = params.copy(),
                p -> {
                    params.denoisePct = p;
                    tvDenoiseVal.setText(p + "%");
                    updateReadouts();
                },
                this::commitDragUndo
        ));
        btnToggleDeband.setOnClickListener(v -> {
            pushUndo();
            params.deband = !params.deband;
            syncEnhanceControls();
            updateReadouts();
        });
        btnUpscaleOff.setOnClickListener(v -> setUpscaleMode(ImageStudioEngine.UpscaleMode.OFF));
        btnUpscaleFast.setOnClickListener(v -> setUpscaleMode(ImageStudioEngine.UpscaleMode.FAST_2X));
        btnUpscaleNormal.setOnClickListener(v -> setUpscaleMode(ImageStudioEngine.UpscaleMode.AI_NORMAL));
        btnUpscaleAnime.setOnClickListener(v -> setUpscaleMode(ImageStudioEngine.UpscaleMode.AI_ANIME));
        btnAnimeTierFast.setOnClickListener(v -> setAiTier(false));
        btnAnimeTierPro.setOnClickListener(v -> setAiTier(true));
        btnAiScale2x.setOnClickListener(v -> setAiScale(2));
        btnAiScale4x.setOnClickListener(v -> setAiScale(4));

        // Export controls
        btnFmtJpg.setOnClickListener(v -> setExportFormat(ImageStudioEngine.ExportFormat.JPG));
        btnFmtPng.setOnClickListener(v -> setExportFormat(ImageStudioEngine.ExportFormat.PNG));
        btnFmtWebp.setOnClickListener(v -> setExportFormat(ImageStudioEngine.ExportFormat.WEBP));
        seekExportQuality.setOnSeekBarChangeListener(new SimpleSeekListener(
                () -> {},
                p -> {
                    params.quality = 50 + p;
                    syncExportControls();
                    updateReadouts();
                },
                () -> {}
        ));

        btnExport.setOnClickListener(v -> startExport());
        findViewById(R.id.btnImgExportCancel).setOnClickListener(v -> ImageStudioEngine.cancelActive());
    }

    private void setupZoomGestures() {
        scaleDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                zoomScale = Math.max(1f, Math.min(4.5f, zoomScale * d.getScaleFactor()));
                if (zoomScale <= 1.02f) {
                    panX = 0f;
                    panY = 0f;
                }
                applyZoomTransform();
                return true;
            }
        });
        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (zoomScale > 1.15f) resetZoom(true);
                else {
                    zoomScale = 2.25f;
                    applyZoomTransformAnimated();
                }
                return true;
            }
        });
        ivPreview.setOnTouchListener((v, ev) -> {
            scaleDetector.onTouchEvent(ev);
            gestureDetector.onTouchEvent(ev);
            if (scaleDetector.isInProgress()) {
                draggingPan = false;
                return true;
            }
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastTouchX = ev.getX();
                    lastTouchY = ev.getY();
                    draggingPan = zoomScale > 1.05f;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (draggingPan && zoomScale > 1.05f) {
                        float dx = ev.getX() - lastTouchX;
                        float dy = ev.getY() - lastTouchY;
                        lastTouchX = ev.getX();
                        lastTouchY = ev.getY();
                        float maxPanX = (ivPreview.getWidth() * (zoomScale - 1f)) * 0.5f;
                        float maxPanY = (ivPreview.getHeight() * (zoomScale - 1f)) * 0.5f;
                        panX = Math.max(-maxPanX, Math.min(maxPanX, panX + dx));
                        panY = Math.max(-maxPanY, Math.min(maxPanY, panY + dy));
                        applyZoomTransform();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    draggingPan = false;
                    return true;
            }
            return false;
        });
    }

    private void applyZoomTransform() {
        ivPreview.setScaleX(zoomScale);
        ivPreview.setScaleY(zoomScale);
        ivPreview.setTranslationX(panX);
        ivPreview.setTranslationY(panY);
        if (compareWipeView != null) {
            compareWipeView.setTransform(zoomScale, panX, panY);
        }
    }

    private void applyZoomTransformAnimated() {
        ivPreview.animate()
                .scaleX(zoomScale).scaleY(zoomScale)
                .translationX(panX).translationY(panY)
                .setDuration(220)
                .setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f))
                .start();
    }

    private void resetZoom(boolean animate) {
        zoomScale = 1f;
        panX = 0f;
        panY = 0f;
        if (animate) applyZoomTransformAnimated();
        else applyZoomTransform();
    }

    private void loadImageAsync() {
        imgLoadSpinner.setVisibility(View.VISIBLE);
        renderPool.execute(() -> {
            try {
                ImageStudioEngine.LoadedSource loaded = ImageStudioEngine.loadSource(
                        getApplicationContext(), contentUriStr, localPath, displayTitle
                );
                ImageStudioEngine.FilterPreset[] presets = ImageStudioEngine.FilterPreset.values();
                Bitmap[] chips = new Bitmap[presets.length];
                for (int i = 0; i < presets.length; i++) {
                    chips[i] = ImageStudioEngine.renderFilterChip(loaded.filterThumb, presets[i]);
                }
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    source = loaded;
                    imgLoadSpinner.setVisibility(View.GONE);
                    String info = loaded.displayName + " · " + loaded.origWidth + "×" + loaded.origHeight;
                    if (loaded.fileSizeBytes > 0) info += " · " + UrlUtils.formatBytes(loaded.fileSizeBytes);
                    tvSub.setText(info);
                    for (int i = 0; i < chips.length && i < filterThumbViews.length; i++) {
                        if (chips[i] != null) filterThumbViews[i].setImageBitmap(chips[i]);
                    }
                    updateReadouts();
                    scheduleRender(true);
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    imgLoadSpinner.setVisibility(View.GONE);
                    toast("Cannot open image: " + (t.getMessage() != null ? t.getMessage() : "Error"));
                    finish();
                });
            }
        });
    }

    private void scheduleRender(boolean immediate) {
        if (source == null || source.preview == null || suppressPreviewDebounce) return;
        if (pendingRender != null) mainHandler.removeCallbacks(pendingRender);
        final int gen = renderGen.incrementAndGet();
        final ImageStudioEngine.EditParams snap = params.copy();
        pendingRender = () -> renderPool.execute(() -> {
            if (gen != renderGen.get()) return;
            Bitmap rendered = ImageStudioEngine.renderPreview(source.preview, snap);
            Bitmap baseForWipe = null;
            Bitmap oldBaseToRecycle = null;
            if (wipeMode) {
                String geomKey = snap.rotationDeg + "_" + snap.flipH + "_" + snap.flipV + "_" + snap.aspectRatio.name();
                if (beforeBaseline != null && !beforeBaseline.isRecycled() && geomKey.equals(lastGeomKey)) {
                    baseForWipe = beforeBaseline;
                } else {
                    boolean identity = (snap.rotationDeg == 0 && !snap.flipH && !snap.flipV
                            && snap.aspectRatio == ImageStudioEngine.AspectRatio.FREE);
                    Bitmap fresh = source.preview;
                    if (!identity) {
                        ImageStudioEngine.EditParams g = new ImageStudioEngine.EditParams();
                        g.rotationDeg = snap.rotationDeg;
                        g.flipH = snap.flipH;
                        g.flipV = snap.flipV;
                        g.aspectRatio = snap.aspectRatio;
                        fresh = ImageStudioEngine.renderPreview(source.preview, g);
                    }
                    oldBaseToRecycle = beforeBaseline;
                    baseForWipe = fresh;
                    lastGeomKey = geomKey;
                }
            }
            final Bitmap finalBase = baseForWipe;
            final Bitmap finalOldBase = oldBaseToRecycle;
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed() || gen != renderGen.get()) {
                    if (rendered != null && rendered != source.preview && !rendered.isRecycled()) {
                        rendered.recycle();
                    }
                    if (finalBase != null && finalBase != beforeBaseline && finalBase != source.preview && !finalBase.isRecycled()) {
                        finalBase.recycle();
                    }
                    return;
                }
                Bitmap old = currentRendered;
                currentRendered = rendered;
                if (wipeMode && finalBase != null) {
                    beforeBaseline = finalBase;
                }
                if (!comparingOriginal && rendered != null) {
                    ivPreview.setImageBitmap(rendered);
                    if (wipeMode && compareWipeView != null) {
                        compareWipeView.setBitmaps(finalBase != null ? finalBase : source.preview, rendered);
                    }
                }
                if (finalOldBase != null && finalOldBase != finalBase && finalOldBase != source.preview && !finalOldBase.isRecycled()) {
                    finalOldBase.recycle();
                }
                if (old != null && old != rendered && old != source.preview && !old.isRecycled()) {
                    old.recycle();
                }
            });
        });
        mainHandler.postDelayed(pendingRender, immediate ? 0 : 28);
    }

    private void selectToolTab(int idx) {
        if (idx == activeTab) return;
        activeTab = idx;
        syncToolTabStates();
        for (int i = 0; i < toolPanels.length; i++) {
            boolean on = (i == idx);
            if (on) {
                View p = toolPanels[i];
                p.setVisibility(View.VISIBLE);
                p.setAlpha(0f);
                p.setTranslationY(dp(6));
                p.animate().alpha(1f).translationY(0f).setDuration(190)
                        .setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f)).start();
            } else {
                toolPanels[i].setVisibility(View.GONE);
            }
        }
        updateReadouts();
    }

    private void syncToolTabStates() {
        for (int i = 0; i < toolTabs.length; i++) {
            boolean on = (i == activeTab);
            toolTabs[i].setBackgroundResource(on ? R.drawable.bg_chip_active : 0);
            toolTabs[i].setTextColor(getColor(on ? R.color.chip_active_text : R.color.text_secondary));
            toolTabs[i].setClickable(!on);
            toolTabs[i].setEnabled(!on);
            toolTabs[i].setFocusable(!on);
            toolTabs[i].setSelected(on);
        }
    }

    private void setMangaMode(ImageStudioEngine.MangaMode mode) {
        if (params.mangaMode == mode) return;
        pushUndo();
        params.mangaMode = mode;
        syncMangaControls();
        updateReadouts();
        scheduleRender(true);
    }

    private void setMangaPaper(ImageStudioEngine.MangaPaper paper) {
        if (params.mangaPaper == paper) return;
        pushUndo();
        params.mangaPaper = paper;
        if (params.mangaMode == ImageStudioEngine.MangaMode.NONE) {
            params.mangaMode = ImageStudioEngine.MangaMode.SCREENTONE;
        }
        syncMangaControls();
        updateReadouts();
        scheduleRender(true);
    }

    private void setBlurMode(ImageStudioEngine.BlurMode mode) {
        if (params.blurMode == mode) return;
        pushUndo();
        params.blurMode = mode;
        if (mode != ImageStudioEngine.BlurMode.NONE && params.blurAmount == 0) {
            params.blurAmount = 35;
        }
        syncBlurControls();
        scheduleRender(true);
    }

    private void setExportFormat(ImageStudioEngine.ExportFormat fmt) {
        if (params.exportFormat == fmt) return;
        params.exportFormat = fmt;
        syncExportControls();
        updateReadouts();
    }

    private void pushUndo() {
        undoStack.push(params.copy());
        if (undoStack.size() > 25) undoStack.removeLast();
        updateActionState();
    }

    private void commitDragUndo() {
        if (preDragSnapshot != null && !sameVisuals(preDragSnapshot, params)) {
            undoStack.push(preDragSnapshot);
            if (undoStack.size() > 25) undoStack.removeLast();
        }
        preDragSnapshot = null;
        updateActionState();
    }

    private void performUndo() {
        if (undoStack.isEmpty()) return;
        params = undoStack.pop();
        syncAllControls();
        scheduleRender(true);
    }

    private void syncAllControls() {
        syncingUi = true;
        suppressPreviewDebounce = true;
        try {
            syncAdjustControls();
            syncFilterCards();
            syncMangaControls();
            syncBlurControls();
            syncCropControls();
            syncEnhanceControls();
            syncExportControls();
            updateReadouts();
            updateActionState();
        } finally {
            syncingUi = false;
            suppressPreviewDebounce = false;
        }
    }

    private void syncAdjustControls() {
        boolean prevSync = syncingUi;
        syncingUi = true;
        try {
            tvAdjustName.setText(ADJUST_NAMES[activeAdjustIdx]);
            int min = adjustMin(activeAdjustIdx);
            int max = adjustMax(activeAdjustIdx);
            int cur = getAdjustValue(activeAdjustIdx);
            seekAdjust.setMax(max - min);
            seekAdjust.setProgress(cur - min);
            tvAdjustVal.setText(formatSigned(activeAdjustIdx, cur));
            refreshAdjustChipMarkers();
        } finally {
            syncingUi = prevSync;
        }
    }

    private void refreshAdjustChipMarkers() {
        for (int i = 0; i < adjustChips.length; i++) {
            boolean active = (i == activeAdjustIdx);
            boolean edited = getAdjustValue(i) != 0;
            adjustChips[i].setBackgroundResource(active ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
            adjustChips[i].setTextColor(getColor(active ? R.color.chip_active_text
                    : edited ? R.color.accent_white : R.color.text_secondary));
            adjustChips[i].setText(edited && !active ? ADJUST_NAMES[i] + " •" : ADJUST_NAMES[i]);
        }
    }

    private void syncFilterCards() {
        ImageStudioEngine.FilterPreset[] presets = ImageStudioEngine.FilterPreset.values();
        for (int i = 0; i < filterCards.length; i++) {
            boolean on = params.filterPreset == presets[i];
            filterCards[i].setBackgroundResource(on ? R.drawable.bg_studio_card_on : R.drawable.bg_studio_card_off);
            TextView lbl = (TextView) ((ViewGroup) filterCards[i]).getChildAt(1);
            lbl.setTextColor(getColor(on ? R.color.accent_white : R.color.text_secondary));
        }
        boolean prev = syncingUi;
        syncingUi = true;
        seekFilterStrength.setProgress(params.filterStrength);
        seekFilterStrength.setEnabled(params.filterPreset != ImageStudioEngine.FilterPreset.NONE);
        seekFilterStrength.setAlpha(params.filterPreset != ImageStudioEngine.FilterPreset.NONE ? 1f : 0.4f);
        tvFilterStrengthVal.setText(params.filterStrength + "%");
        syncingUi = prev;
    }

    private void syncMangaControls() {
        styleTogglePill(btnMangaOff, params.mangaMode == ImageStudioEngine.MangaMode.NONE);
        styleTogglePill(btnMangaHalftone, params.mangaMode == ImageStudioEngine.MangaMode.SCREENTONE);
        styleTogglePill(btnMangaInk, params.mangaMode == ImageStudioEngine.MangaMode.INK_LINE);
        styleTogglePill(btnMangaPrint, params.mangaMode == ImageStudioEngine.MangaMode.CLASSIC_PRINT);
        styleTogglePill(chipMangaDot, activeMangaParam == 0);
        styleTogglePill(chipMangaEdge, activeMangaParam == 1);
        styleTogglePill(chipMangaThresh, activeMangaParam == 2);
        styleTogglePill(btnPaperWhite, params.mangaPaper == ImageStudioEngine.MangaPaper.WHITE);
        styleTogglePill(btnPaperCream, params.mangaPaper == ImageStudioEngine.MangaPaper.CREAM);
        styleTogglePill(btnPaperNoir, params.mangaPaper == ImageStudioEngine.MangaPaper.NOIR_INK);
        boolean prev = syncingUi;
        syncingUi = true;
        if (activeMangaParam == 0) {
            seekMangaParam.setMax(100);
            seekMangaParam.setProgress(params.mangaDotSize);
            tvMangaParamVal.setText(params.mangaDotSize + "%");
        } else if (activeMangaParam == 1) {
            seekMangaParam.setMax(100);
            seekMangaParam.setProgress(params.mangaEdge);
            tvMangaParamVal.setText(params.mangaEdge + "%");
        } else {
            seekMangaParam.setMax(100);
            seekMangaParam.setProgress(params.mangaThreshold + 50);
            tvMangaParamVal.setText(params.mangaThreshold > 0 ? ("+" + params.mangaThreshold) : String.valueOf(params.mangaThreshold));
        }
        boolean dotEnabled = (params.mangaMode != ImageStudioEngine.MangaMode.INK_LINE) || activeMangaParam != 0;
        seekMangaParam.setEnabled(dotEnabled);
        seekMangaParam.setAlpha(dotEnabled ? 1f : 0.35f);
        syncingUi = prev;
    }

    private void syncBlurControls() {
        styleTogglePill(btnBlurOff, params.blurMode == ImageStudioEngine.BlurMode.NONE);
        styleTogglePill(btnBlurFull, params.blurMode == ImageStudioEngine.BlurMode.FULL);
        styleTogglePill(btnBlurPortrait, params.blurMode == ImageStudioEngine.BlurMode.RADIAL_PORTRAIT);
        boolean prev = syncingUi;
        syncingUi = true;
        seekBlurAmount.setProgress(params.blurAmount);
        tvBlurVal.setText(params.blurAmount + "%");
        seekVignette.setProgress(params.vignette);
        tvVignetteVal.setText(params.vignette + "%");
        syncingUi = prev;
    }

    private void syncCropControls() {
        ImageStudioEngine.AspectRatio[] ratios = ImageStudioEngine.AspectRatio.values();
        for (int i = 0; i < cropChips.length; i++) {
            styleTogglePill(cropChips[i], params.aspectRatio == ratios[i]);
        }
        cropFlipH.setBackgroundResource(params.flipH ? R.drawable.bg_studio_card_on : R.drawable.bg_studio_card_off);
        cropFlipV.setBackgroundResource(params.flipV ? R.drawable.bg_studio_card_on : R.drawable.bg_studio_card_off);
    }

    private void setUpscaleMode(ImageStudioEngine.UpscaleMode mode) {
        if (params.upscaleMode == mode) return;
        pushUndo();
        params.upscaleMode = mode;
        if (mode == ImageStudioEngine.UpscaleMode.AI_NORMAL && params.normalPro && !AiUpscalerEngine.isNormalProInstalled(this)) {
            params.normalPro = false;
        }
        syncEnhanceControls();
        updateReadouts();
    }

    private void setAiScale(int scale) {
        if (params.aiScale == scale) return;
        pushUndo();
        params.aiScale = scale;
        if (!params.isAiUpscale()) params.upscaleMode = ImageStudioEngine.UpscaleMode.AI_NORMAL;
        syncEnhanceControls();
        updateReadouts();
    }

    private void setAiTier(boolean pro) {
        if (params.upscaleMode == ImageStudioEngine.UpscaleMode.AI_NORMAL) {
            if (pro && !AiUpscalerEngine.isNormalProInstalled(this)) {
                confirmDownloadUltraSharp();
                return;
            }
            if (params.normalPro == pro) return;
            pushUndo();
            params.normalPro = pro;
        } else {
            if (params.upscaleMode == ImageStudioEngine.UpscaleMode.AI_ANIME && params.animePro == pro) return;
            pushUndo();
            params.animePro = pro;
            params.upscaleMode = ImageStudioEngine.UpscaleMode.AI_ANIME;
        }
        syncEnhanceControls();
        updateReadouts();
    }

    private void confirmDownloadUltraSharp() {
        new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle("Download 4x-UltraSharp?")
                .setMessage("Download the 4x-UltraSharp FP16 photo model (31.9 MB) once?\n\n"
                        + "Verified with SHA-256 and saved permanently on your phone for 100% offline use.")
                .setPositiveButton("Download", (d, w) -> startDownloadUltraSharp())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void startDownloadUltraSharp() {
        if (exporting) return;
        exporting = true;
        final java.util.concurrent.atomic.AtomicBoolean cancelDl = new java.util.concurrent.atomic.AtomicBoolean(false);
        activeDownloadCancel = cancelDl;
        if (imageSnowBg != null) imageSnowBg.setRunning(false);
        imgExportOverlay.setVisibility(View.VISIBLE);
        imgExportBar.setProgress(2);
        tvExportStage.setText("Connecting to model host...");
        tvExportPct.setText("0%");
        View cancelBtn = findViewById(R.id.btnImgExportCancel);
        cancelBtn.setOnClickListener(v -> cancelDl.set(true));

        exportPool.execute(() -> {
            try {
                AiUpscalerEngine.downloadNormalPro(getApplicationContext(), cancelDl, (got, tot, status) -> {
                    int pct = tot > 0 ? (int) Math.min(100, Math.round(got * 100.0 / tot)) : 0;
                    mainHandler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        imgExportBar.setProgress(pct);
                        tvExportStage.setText(status);
                        tvExportPct.setText(tot > 0
                                ? (UrlUtils.formatBytes(got) + " / " + UrlUtils.formatBytes(tot))
                                : (pct + "%"));
                    });
                });
                mainHandler.post(() -> {
                    exporting = false;
                    activeDownloadCancel = null;
                    imgExportOverlay.setVisibility(View.GONE);
                    cancelBtn.setOnClickListener(v -> ImageStudioEngine.cancelActive());
                    if (imageSnowBg != null && AppSettings.isSnowEnabled(this)) imageSnowBg.setRunning(true);
                    pushUndo();
                    params.upscaleMode = ImageStudioEngine.UpscaleMode.AI_NORMAL;
                    params.normalPro = true;
                    syncEnhanceControls();
                    updateReadouts();
                    toast("4x-UltraSharp ready offline!");
                });
            } catch (ImageStudioEngine.CancelledException ce) {
                mainHandler.post(() -> {
                    exporting = false;
                    activeDownloadCancel = null;
                    imgExportOverlay.setVisibility(View.GONE);
                    cancelBtn.setOnClickListener(v -> ImageStudioEngine.cancelActive());
                    if (imageSnowBg != null && AppSettings.isSnowEnabled(this)) imageSnowBg.setRunning(true);
                    toast("Download cancelled");
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    exporting = false;
                    activeDownloadCancel = null;
                    imgExportOverlay.setVisibility(View.GONE);
                    cancelBtn.setOnClickListener(v -> ImageStudioEngine.cancelActive());
                    if (imageSnowBg != null && AppSettings.isSnowEnabled(this)) imageSnowBg.setRunning(true);
                    new AlertDialog.Builder(this, R.style.ObsidianDialog)
                            .setTitle("Download failed")
                            .setMessage(t.getMessage() != null ? t.getMessage() : "Unable to download 4x-UltraSharp.")
                            .setPositiveButton("OK", null)
                            .show();
                });
            }
        });
    }

    private void syncEnhanceControls() {
        boolean prev = syncingUi;
        syncingUi = true;
        seekSharpen.setProgress(params.sharpenPct);
        tvSharpenVal.setText(params.sharpenPct + "%");
        seekDenoise.setProgress(params.denoisePct);
        tvDenoiseVal.setText(params.denoisePct + "%");
        btnToggleDeband.setText("Deband");
        styleTogglePill(btnToggleDeband, params.deband);
        styleTogglePill(btnUpscaleOff, params.upscaleMode == ImageStudioEngine.UpscaleMode.OFF);
        styleTogglePill(btnUpscaleFast, params.upscaleMode == ImageStudioEngine.UpscaleMode.FAST_2X);
        styleTogglePill(btnUpscaleNormal, params.upscaleMode == ImageStudioEngine.UpscaleMode.AI_NORMAL);
        styleTogglePill(btnUpscaleAnime, params.upscaleMode == ImageStudioEngine.UpscaleMode.AI_ANIME);
        boolean isAnime = (params.upscaleMode == ImageStudioEngine.UpscaleMode.AI_ANIME);
        boolean isNormal = (params.upscaleMode == ImageStudioEngine.UpscaleMode.AI_NORMAL);
        boolean showTier = isAnime || isNormal;
        btnAnimeTierFast.setVisibility(showTier ? View.VISIBLE : View.GONE);
        btnAnimeTierPro.setVisibility(showTier ? View.VISIBLE : View.GONE);
        if (isAnime) {
            btnAnimeTierPro.setText("Pro 6B");
            styleTogglePill(btnAnimeTierFast, !params.animePro);
            styleTogglePill(btnAnimeTierPro, params.animePro);
        } else if (isNormal) {
            boolean usReady = AiUpscalerEngine.isNormalProInstalled(this);
            btnAnimeTierPro.setText(usReady ? "Pro US" : "Get Pro");
            styleTogglePill(btnAnimeTierFast, !params.normalPro);
            styleTogglePill(btnAnimeTierPro, usReady && params.normalPro);
        }
        boolean ai = params.isAiUpscale();
        btnAiScale2x.setEnabled(ai);
        btnAiScale4x.setEnabled(ai);
        btnAiScale2x.setAlpha(ai ? 1f : 0.35f);
        btnAiScale4x.setAlpha(ai ? 1f : 0.35f);
        styleTogglePill(btnAiScale2x, ai && params.aiScale == 2);
        styleTogglePill(btnAiScale4x, ai && params.aiScale == 4);
        syncingUi = prev;
    }

    private void syncExportControls() {
        styleTogglePill(btnFmtJpg, params.exportFormat == ImageStudioEngine.ExportFormat.JPG);
        styleTogglePill(btnFmtPng, params.exportFormat == ImageStudioEngine.ExportFormat.PNG);
        styleTogglePill(btnFmtWebp, params.exportFormat == ImageStudioEngine.ExportFormat.WEBP);
        boolean isPng = params.exportFormat == ImageStudioEngine.ExportFormat.PNG;
        boolean prev = syncingUi;
        syncingUi = true;
        seekExportQuality.setProgress(Math.max(0, Math.min(50, params.quality - 50)));
        seekExportQuality.setEnabled(!isPng);
        seekExportQuality.setAlpha(isPng ? 0.35f : 1f);
        tvExportQualityVal.setText(isPng ? "Lossless" : (params.quality + "%"));
        syncingUi = prev;
    }

    private void styleTogglePill(TextView tv, boolean on) {
        tv.setBackgroundResource(on ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
        tv.setTextColor(getColor(on ? R.color.chip_active_text : R.color.text_secondary));
    }

    private void updateReadouts() {
        updateActionState();
        if (source == null) {
            btnExport.setText("Export " + params.exportFormat.label);
            return;
        }
        int[] outDim = ImageStudioEngine.computeOutputDimensions(source.origWidth, source.origHeight, params);
        String dimStr = outDim[0] + "×" + outDim[1];
        int mult = params.outputMultiplier();
        if (mult > 1) {
            tvDimBadge.setText(source.origWidth + "×" + source.origHeight + " → " + dimStr + " (" + mult + "×)");
        } else if (outDim[0] != source.origWidth || outDim[1] != source.origHeight) {
            tvDimBadge.setText(source.origWidth + "×" + source.origHeight + " → " + dimStr);
        } else {
            tvDimBadge.setText(dimStr);
        }
        long est = ImageStudioEngine.estimateOutputBytes(outDim[0], outDim[1], params);
        String fmtLabel = params.exportFormat.label + (mult > 1 ? (" " + mult + "×") : "");
        tvExportEstimate.setText("Output: " + dimStr + " · " + fmtLabel + " · ~" + UrlUtils.formatBytes(est));
        btnExport.setText("Export " + fmtLabel + " · " + dimStr);

        boolean hasExportFx = params.hasEnhanceEdits();
        if (hasExportFx) {
            StringBuilder sb = new StringBuilder();
            if (params.isAiUpscale()) {
                if (params.upscaleMode == ImageStudioEngine.UpscaleMode.AI_ANIME) {
                    sb.append(params.animePro ? "Anime Pro 6B " : "Anime Fast ");
                } else {
                    sb.append(params.normalPro ? "UltraSharp " : "AI Normal ");
                }
                sb.append(params.aiScale).append("× ");
            } else if (params.upscaleMode == ImageStudioEngine.UpscaleMode.FAST_2X) {
                sb.append("Lanczos 2× ");
            }
            if (params.sharpenPct > 0) sb.append("CAS ");
            if (params.denoisePct > 0) sb.append("Denoise ");
            if (params.deband) sb.append("Deband");
            tvStageHint.setText("On export: " + sb.toString().trim());
            tvStageHint.setVisibility(View.VISIBLE);
        } else {
            tvStageHint.setVisibility(View.GONE);
        }
    }

    private void updateActionState() {
        boolean canUndo = !undoStack.isEmpty();
        btnUndo.setAlpha(canUndo ? 1f : 0.35f);
        btnUndo.setEnabled(canUndo);
        boolean edited = params.hasVisualEdits();
        btnReset.setAlpha(edited ? 1f : 0.4f);
        btnReset.setEnabled(edited);
    }

    private void startExport() {
        if (exporting || source == null) return;
        exporting = true;
        if (imageSnowBg != null) imageSnowBg.setRunning(false);
        imgExportOverlay.setVisibility(View.VISIBLE);
        imgExportBar.setProgress(5);
        tvExportStage.setText("Starting export...");
        tvExportPct.setText("5%");
        final ImageStudioEngine.EditParams snap = params.copy();
        final String name = source.displayName;

        exportPool.execute(() -> {
            try {
                ImageStudioEngine.ExportResult res = ImageStudioEngine.exportImage(
                        getApplicationContext(),
                        contentUriStr,
                        localPath,
                        name,
                        snap,
                        (stage, pct) -> mainHandler.post(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            imgExportBar.setProgress(pct);
                            tvExportStage.setText(stage);
                            tvExportPct.setText(pct + "%");
                        })
                );
                mainHandler.post(() -> {
                    exporting = false;
                    activeDownloadCancel = null;
                    imgExportOverlay.setVisibility(View.GONE);
                    if (imageSnowBg != null && AppSettings.isSnowEnabled(this)) {
                        imageSnowBg.setRunning(true);
                        imageSnowBg.triggerDownloadCompleteGlow();
                    }
                    showExportDoneDialog(res);
                });
            } catch (ImageStudioEngine.CancelledException ce) {
                mainHandler.post(() -> {
                    exporting = false;
                    activeDownloadCancel = null;
                    imgExportOverlay.setVisibility(View.GONE);
                    if (imageSnowBg != null && AppSettings.isSnowEnabled(this)) imageSnowBg.setRunning(true);
                    toast("Export cancelled");
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    exporting = false;
                    activeDownloadCancel = null;
                    imgExportOverlay.setVisibility(View.GONE);
                    if (imageSnowBg != null && AppSettings.isSnowEnabled(this)) imageSnowBg.setRunning(true);
                    new AlertDialog.Builder(this, R.style.ObsidianDialog)
                            .setTitle("Export failed")
                            .setMessage(t.getMessage() != null ? t.getMessage() : "Unable to export image.")
                            .setPositiveButton("OK", null)
                            .show();
                });
            }
        });
    }

    private void showExportDoneDialog(ImageStudioEngine.ExportResult res) {
        String msg = res.saved.displayName + "\n"
                + res.width + "×" + res.height + " · " + res.formatLabel
                + " · " + UrlUtils.formatBytes(res.saved.sizeBytes)
                + "\n\nSaved to your Downloads / SenseiDown folder and Library.";
        new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle("Saved to Library")
                .setMessage(msg)
                .setPositiveButton("View", (d, w) -> {
                    try {
                        Intent view = new Intent(Intent.ACTION_VIEW);
                        view.setDataAndType(Uri.parse(res.saved.contentUri), res.saved.mimeType);
                        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(view);
                    } catch (Throwable t) {
                        toast("No image viewer found");
                    }
                })
                .setNeutralButton("Share", (d, w) -> {
                    try {
                        Intent sh = new Intent(Intent.ACTION_SEND);
                        sh.setType(res.saved.mimeType);
                        sh.putExtra(Intent.EXTRA_STREAM, Uri.parse(res.saved.contentUri));
                        sh.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(sh, "Share image"));
                    } catch (Throwable t) {
                        toast("Unable to share image");
                    }
                })
                .setNegativeButton("Done", (d, w) -> finishWithTransition())
                .show();
    }

    private int adjustMin(int idx) {
        if (idx == 1) return -50;
        if (idx == 4 || idx == 7 || idx == 8) return 0;
        return -100;
    }

    private int adjustMax(int idx) {
        return 100;
    }

    private int progressToAdjust(int idx, int progress) {
        return adjustMin(idx) + progress;
    }

    private int getAdjustValue(int idx) {
        switch (idx) {
            case 0: return params.brightness;
            case 1: return params.contrast;
            case 2: return params.saturation;
            case 3: return params.warmth;
            case 4: return params.fade;
            case 5: return params.shadows;
            case 6: return params.highlights;
            case 7: return params.sharpenPct;
            case 8: return params.grain;
            default: return 0;
        }
    }

    private void setAdjustValue(int idx, int val) {
        switch (idx) {
            case 0: params.brightness = val; break;
            case 1: params.contrast = val; break;
            case 2: params.saturation = val; break;
            case 3: params.warmth = val; break;
            case 4: params.fade = val; break;
            case 5: params.shadows = val; break;
            case 6: params.highlights = val; break;
            case 7: params.sharpenPct = val; break;
            case 8: params.grain = val; break;
        }
    }

    private String formatSigned(int idx, int v) {
        if (idx == 4 || idx == 7 || idx == 8) return v + "%";
        return v > 0 ? ("+" + v) : String.valueOf(v);
    }

    private boolean sameVisuals(ImageStudioEngine.EditParams a, ImageStudioEngine.EditParams b) {
        return a.brightness == b.brightness && a.contrast == b.contrast
                && a.saturation == b.saturation && a.warmth == b.warmth
                && a.fade == b.fade && a.shadows == b.shadows
                && a.highlights == b.highlights && a.grain == b.grain
                && a.filterPreset == b.filterPreset && a.filterStrength == b.filterStrength
                && a.mangaMode == b.mangaMode && a.mangaPaper == b.mangaPaper
                && a.mangaDotSize == b.mangaDotSize && a.mangaEdge == b.mangaEdge
                && a.mangaThreshold == b.mangaThreshold
                && a.blurMode == b.blurMode && a.blurAmount == b.blurAmount
                && a.vignette == b.vignette && a.rotationDeg == b.rotationDeg
                && a.flipH == b.flipH && a.flipV == b.flipV
                && a.aspectRatio == b.aspectRatio
                && a.sharpenPct == b.sharpenPct && a.denoisePct == b.denoisePct
                && a.deband == b.deband && a.upscaleMode == b.upscaleMode
                && a.animePro == b.animePro && a.normalPro == b.normalPro && a.aiScale == b.aiScale;
    }

    private void finishWithTransition() {
        if (imageSnowBg != null) imageSnowBg.saveSkyState();
        finish();
        if (Build.VERSION.SDK_INT < 34) {
            overridePendingTransition(R.anim.main_return_from_studio, R.anim.studio_modal_out);
        }
    }

    @Override
    public void onBackPressed() {
        if (exporting) {
            if (activeDownloadCancel != null) activeDownloadCancel.set(true);
            else ImageStudioEngine.cancelActive();
            return;
        }
        if (params.hasVisualEdits()) {
            new AlertDialog.Builder(this, R.style.ObsidianDialog)
                    .setTitle("Discard edits?")
                    .setMessage("Your unsaved changes will be lost.")
                    .setPositiveButton("Discard", (d, w) -> finishWithTransition())
                    .setNegativeButton("Keep editing", null)
                    .show();
            return;
        }
        finishWithTransition();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (imageSnowBg != null && AppSettings.isSnowEnabled(this) && !exporting) {
            imageSnowBg.syncFromSharedSky();
            imageSnowBg.setRunning(true);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (imageSnowBg != null) {
            imageSnowBg.saveSkyState();
            imageSnowBg.setRunning(false);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (pendingRender != null) mainHandler.removeCallbacks(pendingRender);
        renderPool.shutdownNow();
        exportPool.shutdownNow();
        if (currentRendered != null && (source == null || currentRendered != source.preview) && !currentRendered.isRecycled()) {
            currentRendered.recycle();
        }
        if (beforeBaseline != null && (source == null || beforeBaseline != source.preview) && !beforeBaseline.isRecycled()) {
            beforeBaseline.recycle();
        }
        if (source != null) {
            if (source.preview != null && !source.preview.isRecycled()) source.preview.recycle();
            if (source.filterThumb != null && !source.filterThumb.isRecycled()) source.filterThumb.recycle();
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private static class SimpleSeekListener implements SeekBar.OnSeekBarChangeListener {
        private final Runnable onStart, onStop;
        private final IntConsumer onChange;

        interface IntConsumer {
            void accept(int val);
        }

        SimpleSeekListener(Runnable onStart, IntConsumer onChange, Runnable onStop) {
            this.onStart = onStart;
            this.onChange = onChange;
            this.onStop = onStop;
        }

        @Override
        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
            if (fromUser) onChange.accept(progress);
        }

        @Override
        public void onStartTrackingTouch(SeekBar seekBar) {
            onStart.run();
        }

        @Override
        public void onStopTrackingTouch(SeekBar seekBar) {
            onStop.run();
        }
    }
}
