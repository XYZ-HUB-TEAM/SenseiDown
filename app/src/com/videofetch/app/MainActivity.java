package com.videofetch.app;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Insets;
import android.graphics.Outline;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.ViewConfiguration;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class MainActivity extends Activity implements DownloadService.Listener {
    public static final String EXTRA_OPEN_URL = "open_url";
    private static final int REQ_PERMISSIONS = 101;
    private static final int REQ_STUDIO_PICK_VIDEO = 305;
    private static final int REQ_STUDIO_PICK_IMAGE = 306;
    private static boolean splashShownThisProcess = false;
    private static boolean appOpenUpdateChecked = false;
    private AtomicBoolean activeAppUpdateCancel = null;
    private File pendingInstallApk = null;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioPool = Executors.newCachedThreadPool();

    private ViewGroup rootContent;
    private View mainShell;
    private View headerSection, inputCard, libraryHeader;
    private View headerLogoStage, headerLogoArrow, headerLogoBar;
    private ObjectAnimator headerArrowAnim, headerBarAnim;
    private VaultHoldRingView vaultHoldRing;
    private View vaultPortalOverlay, vaultDoorStage, vaultDoorLeft, vaultDoorRight, vaultDoorCore;
    private VaultPortalView vaultPortalFx;
    private TextView vaultPortalLabel;
    private ValueAnimator vaultPortalAnim;
    private boolean vaultHolding = false;
    private boolean vaultOpening = false;
    private float vaultDownRawX, vaultDownRawY;
    private long vaultHoldStartMs = 0L;
    private int vaultLastTickSec = 0;
    private int vaultTouchSlop = 24;
    private final int[] tmpLoc = new int[2];
    private final Runnable vaultHoldTicker = new Runnable() {
        @Override
        public void run() {
            if (!vaultHolding || vaultOpening) return;
            long elapsed = System.currentTimeMillis() - vaultHoldStartMs;
            if (elapsed >= 5000L) {
                vaultHolding = false;
                if (vaultHoldRing != null) {
                    vaultHoldRing.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    vaultHoldRing.hideRing();
                }
                openPrivateVaultWith3D();
                return;
            }
            if (elapsed >= 850L) {
                float p = (elapsed - 850f) / 4150f;
                if (vaultHoldRing != null) {
                    vaultHoldRing.showProgress(vaultDownRawX, vaultDownRawY, p);
                }
                int sec = (int) (elapsed / 1000L);
                if (sec > vaultLastTickSec) {
                    vaultLastTickSec = sec;
                    if (vaultHoldRing != null) {
                        vaultHoldRing.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    }
                }
            }
            mainHandler.postDelayed(this, 16);
        }
    };
    private SnowBackgroundView mainSnowBg, splashSnowBg;
    private View splashOverlay, splashLogoStage, splashArrow, splashBar, splashAura, splashTitle, splashSub;
    private TextView splashFooter;
    private ProgressBar splashProgress;
    private ObjectAnimator auraAlphaAnim, arrowFloatAnim;
    private final List<Runnable> splashTimers = new ArrayList<>();

    private View urlInputFrame, urlInputBox, urlScanBeam;
    private ObjectAnimator scanBeamAnim;
    private EditText etUrl;
    private ImageView btnClear;
    private View clipboardBanner;
    private View btnDismissClipboard;
    private TextView tvClipboardPreview;
    private String dismissedClipboardUrl = null;
    private EmptyPulseView emptyPulseRing;
    private View btnSavedLinks;
    private TextView btnBookmarkLink;
    private View btnLibrarySelectToggle, bulkActionBar, btnBulkAll, btnBulkShare, btnBulkDelete, btnBulkDone;
    private TextView tvBulkCount;
    private boolean multiSelectMode = false;
    private final java.util.Set<String> selectedItemIds = new java.util.LinkedHashSet<>();
    private List<DownloadItem> lastRenderedLibraryItems = new ArrayList<>();
    private View btnUpdateEngine;
    private View btnSettings;
    private View btnDownload;
    private View modeSwitchBar, modeActivePill, tabDownloader, tabStudio;
    private ImageView ivTabDownloader, ivTabStudio;
    private TextView tvTabDownloader, tvTabStudio;
    private View tabPagerFrame, downloaderScroll, studioPickerScroll, tabMotionStreak;
    private LinearLayout mainStudioLibraryList, mainImageStudioList;
    private TextView tvMainStudioLibEmpty, tvMainImageStudioLibEmpty, tvMainStudioCoreBadge;
    private View studioSubSwitchBar, studioSubActivePill, studioSubPagerFrame, videoStudioPickerPane, imageStudioPickerPane, studioSubMotionStreak;
    private View subTabVideo, subTabImage;
    private ImageView ivSubTabVideo, ivSubTabImage;
    private TextView tvSubTabVideo, tvSubTabImage;
    private int activeStudioSubTab = 0;
    private float subTabProgress = 0f;
    private float lastSubTabBreezeProgress = 0f;
    private int subTabSwitchDir = 1;
    private ValueAnimator subTabAnimator;
    private int activeMainTab = 0;
    private float tabProgress = 0f;
    private float lastTabBreezeProgress = 0f;
    private int tabSwitchDir = 1;
    private ValueAnimator tabAnimator;
    private final ArgbEvaluator argbEval = new ArgbEvaluator();
    private ImageView ivUpdateIcon;
    private TextView tvDownloadBtn;
    private TextView tvPreviewBtn;
    private int lastUrlInputLen = 0;

    private View playlistBanner;
    private TextView tvPlaylistBannerTitle, tvPlaylistBannerSub;
    private String detectedPlaylistUrl = null;
    private String lastAutoPastedUrl = null;

    private LinearLayout qualityChipsRow;
    private TextView tvFormatMeta;
    private final List<DownloadEngine.FormatOption> availableFormats = new ArrayList<>();
    private final List<TextView> dynamicChipViews = new ArrayList<>();
    private DownloadEngine.FormatOption selectedFormat = null;
    private final AtomicInteger scanSeq = new AtomicInteger(0);
    private Runnable pendingDebounceScan = null;
    private String lastScannedUrl = null;
    private ObjectAnimator formatScanAnim;

    private View previewCard;
    private ImageView ivPreviewThumb;
    private TextView tvPreviewPlatform, tvPreviewTitle, tvPreviewMeta;
    private ObjectAnimator shimmerAnim;
    private View trimSection, trimInputsRow;
    private TextView tvTrimReadout, btnToggleTrim, btnTrimReset;
    private EditText etTrimStart, etTrimEnd;
    private boolean trimEnabled = false;
    private long resolvedPreviewDurationSec = 0L;

    private View queueCard;
    private TextView tvQueueHeader, btnClearQueue, btnCancelAllQueue;
    private LinearLayout queueContainer;
    private String lastQueueSignature = "";
    private String activeJobViewId = null;
    private TextView activeTitleTv, activeStageTv, activeStatsTv;
    private ProgressBar activeProgressBar;
    private ObjectAnimator progressAnim;
    private ObjectAnimator updateSpinAnim;

    private View emptyDownloadsView;
    private LinearLayout downloadsContainer;
    private TextView tvDownloadCount;
    private View libraryControls, librarySearchBox;
    private EditText etLibrarySearch;
    private ImageView btnClearSearch;
    private TextView chipFilterAll, chipFilterVideo, chipFilterAudio, btnLibrarySort;
    private TextView tvEmptyTitle, tvEmptySub, tvEmptyFolderPill, btnClearFilter;
    private int libraryFilter = 0; // 0=All, 1=Videos, 2=Audio
    private int librarySort = 0;   // 0=Newest, 1=Largest, 2=A-Z
    private String libraryQuery = "";
    private final AtomicInteger libraryRenderSeq = new AtomicInteger(0);
    private boolean libraryEntranceDone = false;

    private String detectedClipboardUrl = null;
    private String lastPreviewUrl = null;
    private String resolvedPreviewTitle = null;
    private String resolvedPreviewThumbUrl = null;
    private boolean updatingEngine = false;
    private boolean fetchingPreview = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        applySafeInsets();
        bindViews();
        wireEvents();
        startEngineWarmup();
        runSplashSequence();
        requestNeededPermissions();
        refreshDownloadsList();
        handleIncomingIntent(getIntent());
        scheduleSilentUpdateCheck();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean snowOn = AppSettings.isSnowEnabled(this);
        if (mainSnowBg != null) {
            mainSnowBg.reloadPreferences();
            mainSnowBg.setVisibility(snowOn ? View.VISIBLE : View.GONE);
            mainSnowBg.setRunning(snowOn);
        }
        applyAccentTheme();
        startHeaderLogoAnim();
        boolean returningVault = PrivateVaultActivity.consumeReturningFlag();
        if (returningVault && vaultPortalOverlay != null && vaultDoorLeft != null && vaultDoorRight != null) {
            playVaultCloseAndReturn3D();
        } else if (vaultOpening || (mainShell != null && (mainShell.getRotationY() != 0f || mainShell.getRotationX() != 0f || mainShell.getAlpha() < 0.99f))) {
            vaultOpening = false;
            if (vaultPortalAnim != null) {
                vaultPortalAnim.cancel();
                vaultPortalAnim = null;
            }
            if (vaultPortalOverlay != null) {
                vaultPortalOverlay.setVisibility(View.GONE);
            }
            if (vaultDoorStage != null) vaultDoorStage.setLayerType(View.LAYER_TYPE_NONE, null);
            if (mainShell != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    mainShell.setRenderEffect(null);
                }
                mainShell.setLayerType(View.LAYER_TYPE_NONE, null);
                mainShell.animate().cancel();
                mainShell.animate()
                        .rotationX(0f).rotationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                        .setDuration(300)
                        .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f))
                        .start();
            }
        }
        DownloadService.setListener(this);
        checkClipboardForLink();
        refreshDownloadsList();
        if (pendingInstallApk != null && pendingInstallApk.exists()
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || getPackageManager().canRequestPackageInstalls())) {
            File apk = pendingInstallApk;
            pendingInstallApk = null;
            AppUpdater.launchInstallOrRequestPermission(this, apk);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (multiSelectMode) {
            exitMultiSelect();
            return;
        }
        if (activeMainTab == 1) {
            switchMainTab(0, true);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_STUDIO_PICK_VIDEO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {
            }
            Intent ed = new Intent(this, VideoEditorActivity.class);
            ed.putExtra(VideoEditorActivity.EXTRA_URI, uri.toString());
            ed.putExtra(VideoEditorActivity.EXTRA_TITLE, VideoStudioEngine.resolveDisplayName(this, uri));
            openVideoEditorModal(ed);
        } else if (requestCode == REQ_STUDIO_PICK_IMAGE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {
            }
            Intent ed = new Intent(this, ImageEditorActivity.class);
            ed.putExtra(ImageEditorActivity.EXTRA_URI, uri.toString());
            ed.putExtra(ImageEditorActivity.EXTRA_TITLE, ImageStudioEngine.resolveDisplayName(this, uri));
            openImageEditorModal(ed);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (mainSnowBg != null) mainSnowBg.saveSkyState();
        if (mainSnowBg != null) mainSnowBg.setRunning(false);
        if (splashSnowBg != null) splashSnowBg.setRunning(false);
        stopHeaderLogoAnim();
        cancelVaultHold();
        if (vaultPortalAnim != null) {
            vaultPortalAnim.cancel();
            vaultPortalAnim = null;
        }
        DownloadService.setListener(null);
    }

    @Override
    protected void onDestroy() {
        stopShimmer();
        stopPasteScanFx();
        stopFormatScanPulse();
        stopUpdateSpin();
        stopSplashPulse();
        stopHeaderLogoAnim();
        cancelVaultHold();
        if (vaultPortalAnim != null) {
            vaultPortalAnim.cancel();
            vaultPortalAnim = null;
        }
        if (pendingDebounceScan != null) mainHandler.removeCallbacks(pendingDebounceScan);
        for (Runnable r : splashTimers) mainHandler.removeCallbacks(r);
        splashTimers.clear();
        if (activeAppUpdateCancel != null) activeAppUpdateCancel.set(true);
        ioPool.shutdownNow();
        super.onDestroy();
    }

    private void applySafeInsets() {
        View shell = findViewById(R.id.mainShell);
        if (shell == null) return;
        final int basePadL = shell.getPaddingLeft();
        final int basePadT = shell.getPaddingTop();
        final int basePadR = shell.getPaddingRight();
        final int basePadB = shell.getPaddingBottom();

        shell.setOnApplyWindowInsetsListener((v, insets) -> {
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
            v.setPadding(basePadL + left, basePadT + top, basePadR + right, basePadB + bottom);
            return insets;
        });
    }

    private void bindViews() {
        rootContent = findViewById(R.id.rootContent);
        headerSection = findViewById(R.id.headerSection);
        mainShell = findViewById(R.id.mainShell);
        vaultHoldRing = findViewById(R.id.vaultHoldRing);
        vaultPortalOverlay = findViewById(R.id.vaultPortalOverlay);
        vaultPortalFx = findViewById(R.id.vaultPortalFx);
        vaultDoorStage = findViewById(R.id.vaultDoorStage);
        vaultDoorLeft = findViewById(R.id.vaultDoorLeft);
        vaultDoorRight = findViewById(R.id.vaultDoorRight);
        vaultDoorCore = findViewById(R.id.vaultDoorCore);
        vaultPortalLabel = findViewById(R.id.vaultPortalLabel);
        vaultTouchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        headerLogoStage = findViewById(R.id.headerLogoStage);
        headerLogoArrow = findViewById(R.id.headerLogoArrow);
        headerLogoBar = findViewById(R.id.headerLogoBar);
        if (headerLogoStage != null) {
            headerLogoStage.setOnClickListener(v -> {
                headerLogoStage.animate().cancel();
                headerLogoStage.animate()
                        .scaleX(0.88f).scaleY(0.88f).translationY(dp(2))
                        .setDuration(95)
                        .withEndAction(() -> headerLogoStage.animate()
                                .scaleX(1f).scaleY(1f).translationY(0f)
                                .setDuration(240)
                                .setInterpolator(new OvershootInterpolator(2.0f))
                                .start())
                        .start();
            });
        }
        inputCard = findViewById(R.id.inputCard);
        libraryHeader = findViewById(R.id.libraryHeader);

        mainSnowBg = findViewById(R.id.mainSnowBg);
        splashSnowBg = findViewById(R.id.splashSnowBg);
        boolean snowOn = AppSettings.isSnowEnabled(this);
        if (mainSnowBg != null) {
            mainSnowBg.reloadPreferences();
            mainSnowBg.setVisibility(snowOn ? View.VISIBLE : View.GONE);
            mainSnowBg.setRunning(snowOn);
        }
        applyAccentTheme();
        if (splashSnowBg != null) {
            splashSnowBg.setSplashMode(true);
            splashSnowBg.setVisibility(snowOn ? View.VISIBLE : View.GONE);
            splashSnowBg.setRunning(snowOn);
        }
        splashOverlay = findViewById(R.id.splashOverlay);
        splashLogoStage = findViewById(R.id.splashLogoStage);
        splashArrow = findViewById(R.id.splashArrow);
        splashBar = findViewById(R.id.splashBar);
        splashAura = findViewById(R.id.splashAura);
        splashTitle = findViewById(R.id.splashTitle);
        splashSub = findViewById(R.id.splashSub);
        splashFooter = findViewById(R.id.splashFooter);
        splashProgress = findViewById(R.id.splashProgress);

        urlInputFrame = findViewById(R.id.urlInputFrame);
        urlInputBox = findViewById(R.id.urlInputBox);
        urlScanBeam = findViewById(R.id.urlScanBeam);
        clipRounded(urlInputFrame, 14f);
        etUrl = findViewById(R.id.etUrl);
        btnClear = findViewById(R.id.btnClear);
        clipboardBanner = findViewById(R.id.clipboardBanner);
        btnDismissClipboard = findViewById(R.id.btnDismissClipboard);
        tvClipboardPreview = findViewById(R.id.tvClipboardPreview);
        emptyPulseRing = findViewById(R.id.emptyPulseRing);
        btnSavedLinks = findViewById(R.id.btnSavedLinks);
        btnBookmarkLink = findViewById(R.id.btnBookmarkLink);
        btnLibrarySelectToggle = findViewById(R.id.btnLibrarySelectToggle);
        bulkActionBar = findViewById(R.id.bulkActionBar);
        tvBulkCount = findViewById(R.id.tvBulkCount);
        btnBulkAll = findViewById(R.id.btnBulkAll);
        btnBulkShare = findViewById(R.id.btnBulkShare);
        btnBulkDelete = findViewById(R.id.btnBulkDelete);
        btnBulkDone = findViewById(R.id.btnBulkDone);
        btnUpdateEngine = findViewById(R.id.btnUpdateEngine);
        btnSettings = findViewById(R.id.btnSettings);
        btnDownload = findViewById(R.id.btnDownload);
        modeSwitchBar = findViewById(R.id.modeSwitchBar);
        modeActivePill = findViewById(R.id.modeActivePill);
        ivTabDownloader = findViewById(R.id.ivTabDownloader);
        ivTabStudio = findViewById(R.id.ivTabStudio);
        tvTabDownloader = findViewById(R.id.tvTabDownloader);
        tvTabStudio = findViewById(R.id.tvTabStudio);
        tabPagerFrame = findViewById(R.id.tabPagerFrame);
        tabMotionStreak = findViewById(R.id.tabMotionStreak);
        downloaderScroll = findViewById(R.id.rootScroll);
        studioPickerScroll = findViewById(R.id.studioPickerScroll);
        if (downloaderScroll != null) {
            downloaderScroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
                if (mainSnowBg != null && scrollY != oldScrollY) {
                    mainSnowBg.addBreezeImpulse(0f, -(scrollY - oldScrollY) * 1.35f);
                }
            });
        }
        if (studioPickerScroll != null) {
            studioPickerScroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
                if (mainSnowBg != null && scrollY != oldScrollY) {
                    mainSnowBg.addBreezeImpulse(0f, -(scrollY - oldScrollY) * 1.35f);
                }
            });
        }
        mainStudioLibraryList = findViewById(R.id.mainStudioLibraryList);
        tvMainStudioLibEmpty = findViewById(R.id.tvMainStudioLibEmpty);
        mainImageStudioList = findViewById(R.id.mainImageStudioList);
        tvMainImageStudioLibEmpty = findViewById(R.id.tvMainImageStudioLibEmpty);
        studioSubSwitchBar = findViewById(R.id.studioSubSwitchBar);
        studioSubActivePill = findViewById(R.id.studioSubActivePill);
        studioSubPagerFrame = findViewById(R.id.studioSubPagerFrame);
        studioSubMotionStreak = findViewById(R.id.studioSubMotionStreak);
        videoStudioPickerPane = findViewById(R.id.videoStudioPickerPane);
        imageStudioPickerPane = findViewById(R.id.imageStudioPickerPane);
        ivSubTabVideo = findViewById(R.id.ivSubTabVideo);
        ivSubTabImage = findViewById(R.id.ivSubTabImage);
        tvSubTabVideo = findViewById(R.id.tvSubTabVideo);
        tvSubTabImage = findViewById(R.id.tvSubTabImage);
        if (studioSubSwitchBar != null) {
            studioSubSwitchBar.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                if (right - left > 0 && (right - left) != (oldRight - oldLeft) && subTabAnimator == null) {
                    applyStudioSubProgress(subTabProgress, 0f);
                }
            });
            studioSubSwitchBar.post(() -> applyStudioSubProgress(subTabProgress, 0f));
        }
        tvMainStudioCoreBadge = findViewById(R.id.tvMainStudioCoreBadge);
        int cores = VideoStudioEngine.recommendedWorkers();
        if (tvMainStudioCoreBadge != null) {
            tvMainStudioCoreBadge.setText(cores > 1 ? (cores + "× TURBO") : "TURBO");
        }
        modeSwitchBar.post(() -> applyTabProgress(tabProgress));
        ivUpdateIcon = findViewById(R.id.ivUpdateIcon);
        tvDownloadBtn = findViewById(R.id.tvDownloadBtn);
        tvPreviewBtn = findViewById(R.id.tvPreviewBtn);

        playlistBanner = findViewById(R.id.playlistBanner);
        tvPlaylistBannerTitle = findViewById(R.id.tvPlaylistBannerTitle);
        tvPlaylistBannerSub = findViewById(R.id.tvPlaylistBannerSub);

        qualityChipsRow = findViewById(R.id.qualityChipsRow);
        tvFormatMeta = findViewById(R.id.tvFormatMeta);

        previewCard = findViewById(R.id.previewCard);
        ivPreviewThumb = findViewById(R.id.ivPreviewThumb);
        tvPreviewPlatform = findViewById(R.id.tvPreviewPlatform);
        tvPreviewTitle = findViewById(R.id.tvPreviewTitle);
        tvPreviewMeta = findViewById(R.id.tvPreviewMeta);
        trimSection = findViewById(R.id.trimSection);
        trimInputsRow = findViewById(R.id.trimInputsRow);
        tvTrimReadout = findViewById(R.id.tvTrimReadout);
        btnToggleTrim = findViewById(R.id.btnToggleTrim);
        btnTrimReset = findViewById(R.id.btnTrimReset);
        etTrimStart = findViewById(R.id.etTrimStart);
        etTrimEnd = findViewById(R.id.etTrimEnd);

        queueCard = findViewById(R.id.queueCard);
        tvQueueHeader = findViewById(R.id.tvQueueHeader);
        btnClearQueue = findViewById(R.id.btnClearQueue);
        btnCancelAllQueue = findViewById(R.id.btnCancelAllQueue);
        queueContainer = findViewById(R.id.queueContainer);

        emptyDownloadsView = findViewById(R.id.emptyDownloadsView);
        downloadsContainer = findViewById(R.id.downloadsContainer);
        tvDownloadCount = findViewById(R.id.tvDownloadCount);

        libraryControls = findViewById(R.id.libraryControls);
        librarySearchBox = findViewById(R.id.librarySearchBox);
        etLibrarySearch = findViewById(R.id.etLibrarySearch);
        btnClearSearch = findViewById(R.id.btnClearSearch);
        chipFilterAll = findViewById(R.id.chipFilterAll);
        chipFilterVideo = findViewById(R.id.chipFilterVideo);
        chipFilterAudio = findViewById(R.id.chipFilterAudio);
        btnLibrarySort = findViewById(R.id.btnLibrarySort);
        tvEmptyTitle = findViewById(R.id.tvEmptyTitle);
        tvEmptySub = findViewById(R.id.tvEmptySub);
        tvEmptyFolderPill = findViewById(R.id.tvEmptyFolderPill);
        btnClearFilter = findViewById(R.id.btnClearFilter);

        clipRounded(ivPreviewThumb, 12f);
        updateDownloadButtonState();
    }

    private void runSplashSequence() {
        if (splashShownThisProcess || AppSettings.isSkipSplash(this)) {
            splashShownThisProcess = true;
            splashOverlay.setVisibility(View.GONE);
            playEntranceStagger(false);
            return;
        }
        splashShownThisProcess = true;

        float d = getResources().getDisplayMetrics().density;
        splashAura.setAlpha(0f);
        splashAura.setScaleX(0.62f);
        splashAura.setScaleY(0.62f);
        if (splashBar != null) {
            splashBar.setAlpha(0f);
            splashBar.setScaleX(0f);
        }
        if (splashArrow != null) {
            splashArrow.setAlpha(0f);
            splashArrow.setTranslationY(-38f * d);
            splashArrow.setScaleX(0.92f);
            splashArrow.setScaleY(0.92f);
        }
        splashTitle.setAlpha(0f);
        splashTitle.setTranslationY(46f * d);
        splashSub.setAlpha(0f);
        splashSub.setTranslationY(22f * d);
        splashProgress.setAlpha(0f);
        splashFooter.setAlpha(0f);

        // Hide content slightly so entrance glides seamlessly as splash dissolves
        headerSection.setAlpha(0f);
        headerSection.setTranslationY(16f);
        modeSwitchBar.setAlpha(0f);
        modeSwitchBar.setTranslationY(16f);
        inputCard.setAlpha(0f);
        inputCard.setTranslationY(22f);
        libraryHeader.setAlpha(0f);
        libraryHeader.setTranslationY(18f);
        emptyDownloadsView.setAlpha(0f);
        downloadsContainer.setAlpha(0f);

        PathInterpolator easeOut = new PathInterpolator(0.16f, 1.0f, 0.3f, 1.0f);

        // 1) Soft volumetric bloom opens calmly
        splashAura.animate()
                .alpha(0.92f).scaleX(1.04f).scaleY(1.04f)
                .setDuration(900)
                .setInterpolator(easeOut)
                .start();

        // 2) Beveled titanium base bar draws outward from center
        if (splashBar != null) {
            splashBar.animate()
                    .alpha(1f).scaleX(1f)
                    .setStartDelay(140)
                    .setDuration(680)
                    .setInterpolator(easeOut)
                    .start();
        }

        // 3) Faceted titanium arrow descends gracefully onto the base bar
        if (splashArrow != null) {
            splashArrow.animate()
                    .alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay(280)
                    .setDuration(820)
                    .setInterpolator(easeOut)
                    .withEndAction(this::startSplashFloat)
                    .start();
        }

        // 4) Baseline-masked editorial typography reveal
        splashTitle.animate()
                .alpha(1f).translationY(0f)
                .setStartDelay(680)
                .setDuration(680)
                .setInterpolator(easeOut)
                .start();

        splashSub.animate()
                .alpha(1f).translationY(0f)
                .setStartDelay(860)
                .setDuration(620)
                .setInterpolator(easeOut)
                .start();

        splashProgress.animate()
                .alpha(1f)
                .setStartDelay(420)
                .setDuration(420)
                .start();

        splashFooter.animate()
                .alpha(1f)
                .setStartDelay(520)
                .setDuration(420)
                .start();

        startSplashPulse();

        ObjectAnimator bar = ObjectAnimator.ofInt(splashProgress, "progress", 0, 100);
        bar.setStartDelay(240);
        bar.setDuration(4460);
        bar.setInterpolator(new AccelerateDecelerateInterpolator());
        bar.start();

        // Minimal status captions across the 5-second pure-cinema splash
        splashFooter.setText("INITIALIZING · v10.3");
        scheduleSplashStep(1400, () -> setSplashCaption("TURBO DOWNLOADER"));
        scheduleSplashStep(2850, () -> setSplashCaption("VIDEO STUDIO"));
        scheduleSplashStep(4150, () -> setSplashCaption("READY"));
        scheduleSplashStep(5000, this::dismissSplash);
    }

    private void startSplashFloat() {
        if (splashArrow == null || arrowFloatAnim != null) return;
        float d = getResources().getDisplayMetrics().density;
        arrowFloatAnim = ObjectAnimator.ofFloat(splashArrow, "translationY", 0f, -4.5f * d);
        arrowFloatAnim.setDuration(1950);
        arrowFloatAnim.setRepeatMode(ValueAnimator.REVERSE);
        arrowFloatAnim.setRepeatCount(ValueAnimator.INFINITE);
        arrowFloatAnim.setInterpolator(new AccelerateDecelerateInterpolator());
        arrowFloatAnim.start();
    }

    private void scheduleSplashStep(long delayMs, Runnable r) {
        splashTimers.add(r);
        mainHandler.postDelayed(r, delayMs);
    }

    private void setSplashCaption(String text) {
        if (splashFooter == null) return;
        splashFooter.animate().alpha(0f).setDuration(140).withEndAction(() -> {
            if (splashFooter == null) return;
            splashFooter.setText(text);
            splashFooter.animate().alpha(1f).setDuration(220).start();
        }).start();
    }

    private void startSplashPulse() {
        auraAlphaAnim = ObjectAnimator.ofFloat(splashAura, "alpha", 0.58f, 0.96f);
        auraAlphaAnim.setDuration(2100);
        auraAlphaAnim.setRepeatMode(ValueAnimator.REVERSE);
        auraAlphaAnim.setRepeatCount(ValueAnimator.INFINITE);
        auraAlphaAnim.start();
    }

    private void stopSplashPulse() {
        if (auraAlphaAnim != null) { auraAlphaAnim.cancel(); auraAlphaAnim = null; }
        if (arrowFloatAnim != null) { arrowFloatAnim.cancel(); arrowFloatAnim = null; }
    }

    private void startHeaderLogoAnim() {
        if (headerLogoArrow == null || headerArrowAnim != null) return;
        float d = getResources().getDisplayMetrics().density;
        headerArrowAnim = ObjectAnimator.ofFloat(headerLogoArrow, "translationY", -2.8f * d, 1.2f * d);
        headerArrowAnim.setDuration(1550);
        headerArrowAnim.setRepeatMode(ValueAnimator.REVERSE);
        headerArrowAnim.setRepeatCount(ValueAnimator.INFINITE);
        headerArrowAnim.setInterpolator(new AccelerateDecelerateInterpolator());
        headerArrowAnim.start();

        if (headerLogoBar != null) {
            headerBarAnim = ObjectAnimator.ofFloat(headerLogoBar, "scaleX", 0.94f, 1.03f);
            headerBarAnim.setDuration(1550);
            headerBarAnim.setRepeatMode(ValueAnimator.REVERSE);
            headerBarAnim.setRepeatCount(ValueAnimator.INFINITE);
            headerBarAnim.setInterpolator(new AccelerateDecelerateInterpolator());
            headerBarAnim.start();
        }
    }

    private void stopHeaderLogoAnim() {
        if (headerArrowAnim != null) { headerArrowAnim.cancel(); headerArrowAnim = null; }
        if (headerBarAnim != null) { headerBarAnim.cancel(); headerBarAnim = null; }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (!vaultOpening && splashOverlay != null && splashOverlay.getVisibility() != View.VISIBLE) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN && ev.getPointerCount() == 1) {
                if (!isTouchOnInteractiveUi(ev.getRawX(), ev.getRawY())) {
                    vaultHolding = true;
                    vaultDownRawX = ev.getRawX();
                    vaultDownRawY = ev.getRawY();
                    vaultHoldStartMs = System.currentTimeMillis();
                    vaultLastTickSec = 0;
                    mainHandler.removeCallbacks(vaultHoldTicker);
                    mainHandler.postDelayed(vaultHoldTicker, 16);
                }
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                cancelVaultHold();
            } else if (action == MotionEvent.ACTION_MOVE && vaultHolding) {
                float dx = ev.getRawX() - vaultDownRawX;
                float dy = ev.getRawY() - vaultDownRawY;
                if (dx * dx + dy * dy > (vaultTouchSlop * 2.2f) * (vaultTouchSlop * 2.2f)) {
                    cancelVaultHold();
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                cancelVaultHold();
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void cancelVaultHold() {
        vaultHolding = false;
        mainHandler.removeCallbacks(vaultHoldTicker);
        if (vaultHoldRing != null) vaultHoldRing.hideRing();
    }

    private boolean isTouchOnInteractiveUi(float rawX, float rawY) {
        View[] blocked = new View[]{
                headerLogoStage, btnUpdateEngine, btnSettings, modeSwitchBar,
                inputCard, previewCard, queueCard, playlistBanner, libraryControls,
                findViewById(R.id.btnMainPickGallery),
                findViewById(R.id.btnMainPickImage),
                studioSubSwitchBar
        };
        for (View v : blocked) {
            if (hitView(v, rawX, rawY)) return true;
        }
        if (downloadsContainer != null && downloadsContainer.getChildCount() > 0 && hitView(downloadsContainer, rawX, rawY)) {
            return true;
        }
        if (mainStudioLibraryList != null && mainStudioLibraryList.getChildCount() > 0 && hitView(mainStudioLibraryList, rawX, rawY)) {
            return true;
        }
        if (mainImageStudioList != null && mainImageStudioList.getChildCount() > 0 && hitView(mainImageStudioList, rawX, rawY)) {
            return true;
        }
        return false;
    }

    private boolean hitView(View v, float rawX, float rawY) {
        if (v == null || v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.05f || v.getWidth() == 0 || v.getHeight() == 0) {
            return false;
        }
        v.getLocationOnScreen(tmpLoc);
        return rawX >= tmpLoc[0] && rawX <= tmpLoc[0] + v.getWidth()
                && rawY >= tmpLoc[1] && rawY <= tmpLoc[1] + v.getHeight();
    }

    private void openPrivateVaultWith3D() {
        if (vaultOpening || vaultPortalOverlay == null || vaultDoorLeft == null || vaultDoorRight == null) return;
        vaultOpening = true;
        hideKeyboard();
        if (mainSnowBg != null) {
            mainSnowBg.saveSkyState();
        }

        final float d = getResources().getDisplayMetrics().density;
        final float camDist = 20000f * d;

        if (mainShell != null) {
            mainShell.setCameraDistance(camDist);
            mainShell.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            mainShell.animate().cancel();
        }
        vaultDoorLeft.setCameraDistance(camDist);
        vaultDoorRight.setCameraDistance(camDist);
        if (vaultDoorStage != null) vaultDoorStage.setLayerType(View.LAYER_TYPE_HARDWARE, null);

        vaultDoorLeft.setPivotX(0f);
        vaultDoorLeft.setPivotY(vaultDoorLeft.getHeight() > 0 ? vaultDoorLeft.getHeight() * 0.5f : 144f * d);
        vaultDoorRight.setPivotX(vaultDoorRight.getWidth() > 0 ? vaultDoorRight.getWidth() : 126f * d);
        vaultDoorRight.setPivotY(vaultDoorRight.getHeight() > 0 ? vaultDoorRight.getHeight() * 0.5f : 144f * d);

        vaultPortalOverlay.setVisibility(View.VISIBLE);
        if (vaultPortalFx != null) {
            vaultPortalFx.setClosingMode(false);
            vaultPortalFx.setProgress(0f);
        }
        if (vaultDoorStage != null) {
            vaultDoorStage.setScaleX(0.76f);
            vaultDoorStage.setScaleY(0.76f);
            vaultDoorStage.setAlpha(0f);
        }
        vaultDoorLeft.setRotationY(0f);
        vaultDoorRight.setRotationY(0f);
        vaultDoorLeft.setTranslationX(0f);
        vaultDoorRight.setTranslationX(0f);
        vaultDoorLeft.setAlpha(1f);
        vaultDoorRight.setAlpha(1f);
        if (vaultDoorCore != null) {
            vaultDoorCore.setCameraDistance(camDist);
            vaultDoorCore.setRotation(0f);
            vaultDoorCore.setRotationY(0f);
            vaultDoorCore.setScaleX(1f);
            vaultDoorCore.setScaleY(1f);
            vaultDoorCore.setAlpha(1f);
        }
        if (vaultPortalLabel != null) {
            vaultPortalLabel.setText("VERIFYING");
            vaultPortalLabel.setTextColor(0xFFA1A1AA);
            vaultPortalLabel.setAlpha(0f);
            vaultPortalLabel.setTranslationY(10f * d);
        }

        if (vaultPortalAnim != null) vaultPortalAnim.cancel();
        final boolean[] scanTicked = new boolean[]{false};
        final boolean[] boltTicked = new boolean[]{false};
        final boolean[] openTicked = new boolean[]{false};
        final int[] labelStage = new int[]{0};
        final boolean[] snowPaused = new boolean[]{false};
        final float[] lastBlurQuant = new float[]{-1f};

        vaultPortalAnim = ValueAnimator.ofFloat(0f, 1f);
        vaultPortalAnim.setDuration(1420);
        vaultPortalAnim.setInterpolator(new LinearInterpolator());
        vaultPortalAnim.addUpdateListener(anim -> {
            float t = (Float) anim.getAnimatedValue();
            if (vaultPortalFx != null) vaultPortalFx.setProgress(t);

            // Save full GPU overdraw pass once obsidian backdrop covers home screen
            if (!snowPaused[0] && t >= 0.24f && mainSnowBg != null) {
                snowPaused[0] = true;
                mainSnowBg.setRunning(false);
            }

            // 1) Main UI tilts smoothly back in 3D with quantized GPU blur (zero shader spam!)
            float rec = smoothStep(0f, 0.30f, t);
            if (mainShell != null) {
                mainShell.setRotationX(rec * 6f);
                mainShell.setRotationY(-rec * 8f);
                float ms = 1f - rec * 0.18f;
                mainShell.setScaleX(ms);
                mainShell.setScaleY(ms);
                mainShell.setAlpha(1f - rec * 0.90f);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    float quantDp = Math.round(rec * 5.0f) * 2.0f; // 0, 2, 4, 6, 8, 10dp
                    if (quantDp != lastBlurQuant[0]) {
                        lastBlurQuant[0] = quantDp;
                        float br = quantDp * d;
                        mainShell.setRenderEffect((br > 0.5f && !AppSettings.isLiteMode(MainActivity.this))
                                ? RenderEffect.createBlurEffect(br, br, Shader.TileMode.CLAMP)
                                : null);
                    }
                }
            }

            // 2) Doors arrive forward cleanly, then dive past camera as hex warp tunnel opens
            float doorIn = smoothStep(0.02f, 0.22f, t);
            float dive = smoothStep(0.52f, 0.96f, t);
            float stageScale = 0.78f + doorIn * 0.22f + dive * dive * 0.56f;
            if (vaultDoorStage != null) {
                vaultDoorStage.setScaleX(stageScale);
                vaultDoorStage.setScaleY(stageScale);
                vaultDoorStage.setAlpha(doorIn);
            }

            // 3) Center titanium dial spins & flips edge-on in 3D as bolts cascade outward
            if (vaultDoorCore != null) {
                float spin = smoothStep(0.06f, 0.38f, t);
                float flip = smoothStep(0.36f, 0.50f, t);
                vaultDoorCore.setRotation(spin * 180f);
                vaultDoorCore.setRotationY(flip * 90f);
                vaultDoorCore.setScaleX(1f + flip * 0.22f);
                vaultDoorCore.setScaleY(1f + flip * 0.22f);
                vaultDoorCore.setAlpha(1f - flip);
            }

            // Triple mechanical haptic cascade: laser scan -> hydraulic bolts -> blast doors unlatch!
            if (!scanTicked[0] && t >= 0.25f) {
                scanTicked[0] = true;
                vaultPortalOverlay.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            if (!boltTicked[0] && t >= 0.36f) {
                boltTicked[0] = true;
                vaultPortalOverlay.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            if (!openTicked[0] && t >= 0.50f) {
                openTicked[0] = true;
                vaultPortalOverlay.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }

            // 4) Split Armored Blast Doors swing wide open on opposite 3D hinges!
            float openP = smoothStep(0.49f, 0.90f, t);
            float openEase = (float) Math.pow(openP, 1.30);
            float angle = openEase * 104f;
            float slide = openEase * 30f * d;
            float doorAlpha = 1f - smoothStep(0.68f, 0.92f, t);
            vaultDoorLeft.setRotationY(-angle);
            vaultDoorLeft.setTranslationX(-slide);
            vaultDoorLeft.setAlpha(doorAlpha);
            vaultDoorRight.setRotationY(angle);
            vaultDoorRight.setTranslationX(slide);
            vaultDoorRight.setAlpha(doorAlpha);

            // 5) 3-beat minimal monospace status progression
            if (vaultPortalLabel != null) {
                if (labelStage[0] == 0 && t >= 0.28f) {
                    labelStage[0] = 1;
                    vaultPortalLabel.setText("UNLATCHING SEALS");
                    vaultPortalLabel.setTextColor(0xFFD4D4D8);
                } else if (labelStage[0] == 1 && t >= 0.50f) {
                    labelStage[0] = 2;
                    vaultPortalLabel.setText("VAULT OPEN");
                    vaultPortalLabel.setTextColor(0xFFFFFFFF);
                }
                float la = smoothStep(0.08f, 0.22f, t) * (1f - smoothStep(0.76f, 0.92f, t));
                vaultPortalLabel.setAlpha(la);
                vaultPortalLabel.setTranslationY((1f - smoothStep(0.08f, 0.26f, t)) * 10f * d);
            }
        });
        vaultPortalAnim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                vaultPortalAnim = null;
                if (vaultDoorStage != null) vaultDoorStage.setLayerType(View.LAYER_TYPE_NONE, null);
                if (mainShell != null) mainShell.setLayerType(View.LAYER_TYPE_NONE, null);
                if (!cancelled && vaultOpening) {
                    Intent intent = new Intent(MainActivity.this, PrivateVaultActivity.class);
                    startActivity(intent);
                    overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                }
            }
        });
        vaultPortalAnim.start();
    }

    private void playVaultCloseAndReturn3D() {
        vaultOpening = false;
        if (vaultPortalAnim != null) {
            vaultPortalAnim.cancel();
            vaultPortalAnim = null;
        }
        hideKeyboard();

        final float d = getResources().getDisplayMetrics().density;
        final float camDist = 20000f * d;

        if (mainSnowBg != null) {
            mainSnowBg.syncFromSharedSky();
            mainSnowBg.setRunning(false);
        }

        if (mainShell != null) {
            mainShell.animate().cancel();
            mainShell.setCameraDistance(camDist);
            mainShell.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            mainShell.setRotationX(6f);
            mainShell.setRotationY(-8f);
            mainShell.setScaleX(0.84f);
            mainShell.setScaleY(0.84f);
            mainShell.setAlpha(0f);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !AppSettings.isLiteMode(this)) {
                mainShell.setRenderEffect(RenderEffect.createBlurEffect(10f * d, 10f * d, Shader.TileMode.CLAMP));
            }
        }

        vaultDoorLeft.setCameraDistance(camDist);
        vaultDoorRight.setCameraDistance(camDist);
        if (vaultDoorStage != null) {
            vaultDoorStage.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            vaultDoorStage.setScaleX(1.38f);
            vaultDoorStage.setScaleY(1.38f);
            vaultDoorStage.setAlpha(0f);
        }
        vaultDoorLeft.setPivotX(0f);
        vaultDoorLeft.setPivotY(vaultDoorLeft.getHeight() > 0 ? vaultDoorLeft.getHeight() * 0.5f : 144f * d);
        vaultDoorRight.setPivotX(vaultDoorRight.getWidth() > 0 ? vaultDoorRight.getWidth() : 126f * d);
        vaultDoorRight.setPivotY(vaultDoorRight.getHeight() > 0 ? vaultDoorRight.getHeight() * 0.5f : 144f * d);

        vaultDoorLeft.setRotationY(-104f);
        vaultDoorRight.setRotationY(104f);
        vaultDoorLeft.setTranslationX(-30f * d);
        vaultDoorRight.setTranslationX(30f * d);
        vaultDoorLeft.setAlpha(0f);
        vaultDoorRight.setAlpha(0f);

        if (vaultDoorCore != null) {
            vaultDoorCore.setCameraDistance(camDist);
            vaultDoorCore.setRotation(-180f);
            vaultDoorCore.setRotationY(90f);
            vaultDoorCore.setScaleX(1.22f);
            vaultDoorCore.setScaleY(1.22f);
            vaultDoorCore.setAlpha(0f);
        }
        if (vaultPortalLabel != null) {
            vaultPortalLabel.setText("SEALING CHAMBER");
            vaultPortalLabel.setTextColor(0xFFA1A1AA);
            vaultPortalLabel.setAlpha(0f);
            vaultPortalLabel.setTranslationY(10f * d);
        }

        vaultPortalOverlay.setVisibility(View.VISIBLE);
        if (vaultPortalFx != null) {
            vaultPortalFx.setClosingMode(true);
            vaultPortalFx.setProgress(0f);
        }

        final boolean[] slamTicked = new boolean[]{false};
        final boolean[] boltTicked = new boolean[]{false};
        final boolean[] lockedTicked = new boolean[]{false};
        final boolean[] snowResumed = new boolean[]{false};
        final int[] labelStage = new int[]{0};
        final float[] lastBlurQuant = new float[]{10f};

        vaultPortalAnim = ValueAnimator.ofFloat(0f, 1f);
        vaultPortalAnim.setDuration(1280);
        vaultPortalAnim.setInterpolator(new LinearInterpolator());
        vaultPortalAnim.addUpdateListener(anim -> {
            float t = (Float) anim.getAnimatedValue();
            if (vaultPortalFx != null) vaultPortalFx.setProgress(t);

            // 1) Armored doors swing sharply INWARD from wide open to dead-shut!
            float closeP = smoothStep(0.08f, 0.42f, t);
            float closeEase = 1f - (float) Math.pow(1f - closeP, 2.25);
            float angle = (1f - closeEase) * 104f;
            float slide = (1f - closeEase) * 30f * d;
            float doorAlpha = smoothStep(0.05f, 0.24f, t) * (1f - smoothStep(0.68f, 0.90f, t));
            vaultDoorLeft.setRotationY(-angle);
            vaultDoorLeft.setTranslationX(-slide);
            vaultDoorLeft.setAlpha(doorAlpha);
            vaultDoorRight.setRotationY(angle);
            vaultDoorRight.setTranslationX(slide);
            vaultDoorRight.setAlpha(doorAlpha);

            // 2) Stage rushes back from camera -> subtle lock thud -> recedes cleanly as Home emerges
            float pullIn = smoothStep(0.02f, 0.38f, t);
            float thud = (float) Math.sin(Math.PI * smoothStep(0.40f, 0.50f, t)) * 0.035f;
            float recedeOut = smoothStep(0.64f, 0.96f, t);
            float stageScale = 1.38f - pullIn * 0.38f + thud - recedeOut * 0.26f;
            if (vaultDoorStage != null) {
                vaultDoorStage.setScaleX(stageScale);
                vaultDoorStage.setScaleY(stageScale);
                vaultDoorStage.setAlpha(smoothStep(0.04f, 0.18f, t) * (1f - smoothStep(0.68f, 0.92f, t)));
            }

            // 3) Center titanium dial flips face-on & counter-spins tight into dead-lock
            if (vaultDoorCore != null) {
                float flipBack = smoothStep(0.36f, 0.52f, t);
                float spinLock = smoothStep(0.38f, 0.64f, t);
                vaultDoorCore.setRotation(-180f + spinLock * 180f);
                vaultDoorCore.setRotationY((1f - flipBack) * 90f);
                vaultDoorCore.setScaleX(1.22f - flipBack * 0.22f);
                vaultDoorCore.setScaleY(1.22f - flipBack * 0.22f);
                vaultDoorCore.setAlpha(flipBack * (1f - smoothStep(0.68f, 0.90f, t)));
            }

            // Triple mechanical haptic cascade: slam -> hydraulic lock -> sealed
            if (!slamTicked[0] && t >= 0.42f) {
                slamTicked[0] = true;
                vaultPortalOverlay.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }
            if (!boltTicked[0] && t >= 0.55f) {
                boltTicked[0] = true;
                vaultPortalOverlay.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            if (!lockedTicked[0] && t >= 0.70f) {
                lockedTicked[0] = true;
                vaultPortalOverlay.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }

            // 4) 3-beat minimal monospace status progression
            if (vaultPortalLabel != null) {
                if (labelStage[0] == 0 && t >= 0.40f) {
                    labelStage[0] = 1;
                    vaultPortalLabel.setText("LOCKING BOLTS");
                    vaultPortalLabel.setTextColor(0xFFD4D4D8);
                } else if (labelStage[0] == 1 && t >= 0.58f) {
                    labelStage[0] = 2;
                    vaultPortalLabel.setText("VAULT LOCKED");
                    vaultPortalLabel.setTextColor(0xFFFFFFFF);
                }
                float la = smoothStep(0.08f, 0.20f, t) * (1f - smoothStep(0.70f, 0.88f, t));
                vaultPortalLabel.setAlpha(la);
                vaultPortalLabel.setTranslationY((1f - smoothStep(0.08f, 0.24f, t)) * 10f * d);
            }

            // 5) Home re-materializes forward in 3D with quantized GPU un-blur + snow gust!
            if (t >= 0.60f) {
                if (!snowResumed[0] && mainSnowBg != null && AppSettings.isSnowEnabled(MainActivity.this)) {
                    snowResumed[0] = true;
                    mainSnowBg.setRunning(true);
                    mainSnowBg.addBreezeImpulse(0f, -210f);
                }
                float ret = smoothStep(0.60f, 0.98f, t);
                if (mainShell != null) {
                    mainShell.setRotationX((1f - ret) * 6f);
                    mainShell.setRotationY(-(1f - ret) * 8f);
                    float ms = 0.84f + ret * 0.16f;
                    mainShell.setScaleX(ms);
                    mainShell.setScaleY(ms);
                    mainShell.setAlpha(ret);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        float quantDp = Math.round((1f - ret) * 5.0f) * 2.0f;
                        if (quantDp != lastBlurQuant[0]) {
                            lastBlurQuant[0] = quantDp;
                            float br = quantDp * d;
                            mainShell.setRenderEffect(br > 0.5f
                                    ? RenderEffect.createBlurEffect(br, br, Shader.TileMode.CLAMP)
                                    : null);
                        }
                    }
                }
            }
        });
        vaultPortalAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                vaultPortalAnim = null;
                if (vaultPortalFx != null) vaultPortalFx.setClosingMode(false);
                if (vaultPortalOverlay != null) vaultPortalOverlay.setVisibility(View.GONE);
                if (vaultDoorStage != null) vaultDoorStage.setLayerType(View.LAYER_TYPE_NONE, null);
                if (mainShell != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        mainShell.setRenderEffect(null);
                    }
                    mainShell.setLayerType(View.LAYER_TYPE_NONE, null);
                    mainShell.setRotationX(0f);
                    mainShell.setRotationY(0f);
                    mainShell.setScaleX(1f);
                    mainShell.setScaleY(1f);
                    mainShell.setAlpha(1f);
                }
                if (mainSnowBg != null && AppSettings.isSnowEnabled(MainActivity.this)) {
                    mainSnowBg.setRunning(true);
                }
            }
        });
        vaultPortalAnim.start();
    }

    private static float smoothStep(float e0, float e1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - e0) / Math.max(0.0001f, e1 - e0)));
        return t * t * (3f - 2f * t);
    }

    private void dismissSplash() {
        stopSplashPulse();
        if (splashSnowBg != null) {
            splashSnowBg.saveSkyState();
        }
        if (mainSnowBg != null) {
            mainSnowBg.syncFromSharedSky();
            mainSnowBg.addBreezeImpulse(0f, -22f);
        }
        PathInterpolator easeOut = new PathInterpolator(0.16f, 1.0f, 0.3f, 1.0f);
        if (splashLogoStage != null) {
            splashLogoStage.animate().scaleX(1.08f).scaleY(1.08f).setDuration(420).setInterpolator(easeOut).start();
        }
        splashOverlay.animate()
                .alpha(0f)
                .setDuration(420)
                .setInterpolator(easeOut)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (splashSnowBg != null) splashSnowBg.setRunning(false);
                        splashOverlay.setVisibility(View.GONE);
                    }
                })
                .start();
        playEntranceStagger(true);
    }

    private void playEntranceStagger(boolean animated) {
        View[] views = new View[]{headerSection, modeSwitchBar, inputCard, libraryHeader, emptyDownloadsView, downloadsContainer};
        if (!animated) {
            for (View v : views) {
                v.setAlpha(1f);
                v.setTranslationY(0f);
            }
            return;
        }
        long delay = 40;
        for (View v : views) {
            v.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(delay)
                    .setDuration(360)
                    .setInterpolator(new DecelerateInterpolator(2.2f))
                    .start();
            delay += 55;
        }
    }

    private void startEngineWarmup() {
        DownloadEngine.warmUpAsync(getApplicationContext(), null);
    }

    private void animateLayoutChange() {
        AutoTransition t = new AutoTransition();
        t.setDuration(220);
        t.setInterpolator(new DecelerateInterpolator(2f));
        TransitionManager.beginDelayedTransition(rootContent, t);
    }

    private void applyPressSpring(View v) {
        v.setOnTouchListener((view, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90)
                        .setInterpolator(new DecelerateInterpolator()).start();
            } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(180)
                        .setInterpolator(new OvershootInterpolator(1.8f)).start();
            }
            return false;
        });
    }

    private void wireEvents() {
        etUrl.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                String text = s.toString().trim();
                int curLen = text.length();
                boolean looksLikePaste = (curLen - lastUrlInputLen) >= 8;
                lastUrlInputLen = curLen;

                boolean shouldShow = !text.isEmpty();
                if ((btnClear.getVisibility() == View.VISIBLE) != shouldShow) {
                    btnClear.setVisibility(shouldShow ? View.VISIBLE : View.GONE);
                }
                if (pendingDebounceScan != null) {
                    mainHandler.removeCallbacks(pendingDebounceScan);
                    pendingDebounceScan = null;
                }
                String extracted = UrlUtils.extractUrl(text);
                if (extracted == null) {
                    if (text.isEmpty()) {
                        resetFormatsToEmpty();
                        hidePlaylistBanner();
                        lastPreviewUrl = null;
                        lastScannedUrl = null;
                        resolvedPreviewTitle = null;
                        resolvedPreviewThumbUrl = null;
                        resetTrimState();
                    }
                    return;
                }
                updatePlaylistBanner(extracted);
                String norm = UrlUtils.normalizeUrl(extracted);
                if (!norm.equals(lastScannedUrl)) {
                    resolvedPreviewTitle = null;
                    if (UrlUtils.isPurePlaylistUrl(extracted)) {
                        // Pure playlist URLs open cleanly via PlaylistActivity banner
                        lastScannedUrl = norm;
                        stopShimmer();
                        previewCard.setVisibility(View.GONE);
                        resetFormatsToEmpty();
                        tvFormatMeta.setText("Tap Open Playlist above");
                    } else if (looksLikePaste && UrlUtils.isValidHttpUrl(extracted)) {
                        // Instant scan on paste (0ms debounce!)
                        fetchPreviewForUrl(extracted);
                    } else {
                        pendingDebounceScan = () -> {
                            if (UrlUtils.isValidHttpUrl(extracted)) {
                                fetchPreviewForUrl(extracted);
                            }
                        };
                        mainHandler.postDelayed(pendingDebounceScan, 250);
                    }
                }
            }
        });

        etUrl.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard();
                String url = cleanInputUrl();
                if (url != null && !UrlUtils.normalizeUrl(url).equals(lastScannedUrl)) {
                    fetchPreviewForUrl(url);
                } else {
                    startDownloadFromInput();
                }
                return true;
            }
            return false;
        });

        btnClear.setOnClickListener(v -> {
            if (pendingDebounceScan != null) {
                mainHandler.removeCallbacks(pendingDebounceScan);
                pendingDebounceScan = null;
            }
            scanSeq.incrementAndGet();
            etUrl.setText("");
            animateLayoutChange();
            previewCard.setVisibility(View.GONE);
            hidePlaylistBanner();
            stopShimmer();
            stopPasteScanFx();
            resetFormatsToEmpty();
            lastPreviewUrl = null;
            lastScannedUrl = null;
            resolvedPreviewTitle = null;
            resolvedPreviewThumbUrl = null;
            resetTrimState();
        });

        View btnPaste = findViewById(R.id.btnPaste);
        View btnPreview = findViewById(R.id.btnPreview);
        tabDownloader = findViewById(R.id.tabDownloader);
        tabStudio = findViewById(R.id.tabStudio);
        View btnMainPickGallery = findViewById(R.id.btnMainPickGallery);
        View btnMainPickImage = findViewById(R.id.btnMainPickImage);
        subTabVideo = findViewById(R.id.subTabVideo);
        subTabImage = findViewById(R.id.subTabImage);

        for (View b : new View[]{btnPaste, btnDownload, btnPreview, btnUpdateEngine, btnSettings,
                btnMainPickGallery, btnMainPickImage, clipboardBanner, playlistBanner, btnClearQueue, btnCancelAllQueue,
                chipFilterAll, chipFilterVideo, chipFilterAudio, btnLibrarySort, btnClearFilter, btnToggleTrim, btnTrimReset}) {
            applyPressSpring(b);
        }

        if (btnToggleTrim != null) {
            btnToggleTrim.setOnClickListener(v -> {
                trimEnabled = !trimEnabled;
                if (trimEnabled && etTrimEnd != null && etTrimEnd.getText().toString().trim().isEmpty()) {
                    long defEnd = resolvedPreviewDurationSec > 0
                            ? Math.min(resolvedPreviewDurationSec, 30L)
                            : 30L;
                    etTrimEnd.setText(formatClipTime(defEnd));
                }
                animateLayoutChange();
                updateTrimUi();
            });
        }
        if (btnTrimReset != null) {
            btnTrimReset.setOnClickListener(v -> {
                if (etTrimStart != null) etTrimStart.setText("00:00");
                if (etTrimEnd != null) {
                    etTrimEnd.setText(resolvedPreviewDurationSec > 0 ? formatClipTime(resolvedPreviewDurationSec) : "");
                }
                updateTrimUi();
            });
        }
        TextWatcher trimWatcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                updateTrimUi();
            }
        };
        if (etTrimStart != null) etTrimStart.addTextChangedListener(trimWatcher);
        if (etTrimEnd != null) etTrimEnd.addTextChangedListener(trimWatcher);

        btnSettings.setOnClickListener(v -> {
            btnSettings.animate()
                    .rotationBy(180f)
                    .scaleX(0.9f).scaleY(0.9f)
                    .setDuration(180)
                    .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f))
                    .withEndAction(() -> btnSettings.animate().scaleX(1f).scaleY(1f).setDuration(160).start())
                    .start();
            if (mainSnowBg != null) mainSnowBg.saveSkyState();
            startActivity(new Intent(this, SettingsActivity.class));
            if (Build.VERSION.SDK_INT < 34) {
                overridePendingTransition(R.anim.settings_enter, R.anim.main_recede_settings);
            }
        });
        tabDownloader.setOnClickListener(v -> {
            if (activeMainTab == 0) return;
            switchMainTab(0, true);
        });
        tabStudio.setOnClickListener(v -> {
            if (activeMainTab == 1) return;
            refreshStudioPicker();
            switchMainTab(1, true);
            if (studioSubSwitchBar != null) {
                studioSubSwitchBar.post(() -> applyStudioSubProgress(subTabProgress, 0f));
            }
        });
        btnMainPickGallery.setOnClickListener(v -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("video/*");
            pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try {
                startActivityForResult(pick, REQ_STUDIO_PICK_VIDEO);
            } catch (Throwable t) {
                Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                fallback.setType("video/*");
                startActivityForResult(Intent.createChooser(fallback, "Pick a video"), REQ_STUDIO_PICK_VIDEO);
            }
        });
        if (subTabVideo != null) {
            subTabVideo.setOnClickListener(v -> {
                if (activeStudioSubTab == 0) return;
                switchStudioSubTab(0, true);
            });
        }
        if (subTabImage != null) {
            subTabImage.setOnClickListener(v -> {
                if (activeStudioSubTab == 1) return;
                switchStudioSubTab(1, true);
            });
        }
        syncTabClickStates();
        if (btnMainPickImage != null) {
            btnMainPickImage.setOnClickListener(v -> {
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("image/*");
                pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                try {
                    startActivityForResult(pick, REQ_STUDIO_PICK_IMAGE);
                } catch (Throwable t) {
                    Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                    fallback.setType("image/*");
                    startActivityForResult(Intent.createChooser(fallback, "Pick an image"), REQ_STUDIO_PICK_IMAGE);
                }
            });
        }

        playlistBanner.setOnClickListener(v -> {
            if (detectedPlaylistUrl != null && !detectedPlaylistUrl.isEmpty()) {
                Intent pl = new Intent(this, PlaylistActivity.class);
                pl.putExtra(PlaylistActivity.EXTRA_URL, detectedPlaylistUrl);
                startActivity(pl);
            }
        });

        btnClearQueue.setOnClickListener(v -> DownloadService.clearFinished());
        btnCancelAllQueue.setOnClickListener(v -> DownloadService.cancelAll(this));

        chipFilterAll.setOnClickListener(v -> setLibraryFilter(0));
        chipFilterVideo.setOnClickListener(v -> setLibraryFilter(1));
        chipFilterAudio.setOnClickListener(v -> setLibraryFilter(2));
        btnLibrarySort.setOnClickListener(v -> cycleLibrarySort());
        btnClearFilter.setOnClickListener(v -> {
            libraryFilter = 0;
            libraryQuery = "";
            etLibrarySearch.setText("");
            animateLayoutChange();
            refreshDownloadsList(true);
        });
        btnClearSearch.setOnClickListener(v -> {
            etLibrarySearch.setText("");
            libraryQuery = "";
            refreshDownloadsList(false);
        });
        etLibrarySearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                libraryQuery = s.toString().trim();
                btnClearSearch.setVisibility(libraryQuery.isEmpty() ? View.GONE : View.VISIBLE);
                refreshDownloadsList(false);
            }
        });
        etLibrarySearch.setOnEditorActionListener((v, actionId, event) -> {
            hideKeyboard();
            return true;
        });

        btnPaste.setOnClickListener(v -> pasteFromClipboard());

        clipboardBanner.setOnClickListener(v -> {
            if (detectedClipboardUrl != null) {
                UiFeedback.tap(v);
                if (pendingDebounceScan != null) {
                    mainHandler.removeCallbacks(pendingDebounceScan);
                    pendingDebounceScan = null;
                }
                etUrl.setText(detectedClipboardUrl);
                etUrl.setSelection(etUrl.getText().length());
                animateLayoutChange();
                clipboardBanner.setVisibility(View.GONE);
                updatePlaylistBanner(detectedClipboardUrl);
                if (!UrlUtils.isPurePlaylistUrl(detectedClipboardUrl)) {
                    fetchPreviewForUrl(detectedClipboardUrl);
                }
            }
        });
        if (btnDismissClipboard != null) {
            btnDismissClipboard.setOnClickListener(v -> {
                dismissedClipboardUrl = detectedClipboardUrl;
                animateLayoutChange();
                clipboardBanner.setVisibility(View.GONE);
            });
        }
        if (btnLibrarySelectToggle != null) {
            btnLibrarySelectToggle.setOnClickListener(v -> {
                if (multiSelectMode) exitMultiSelect();
                else enterMultiSelect(null);
            });
        }
        if (btnSavedLinks != null) {
            btnSavedLinks.setOnClickListener(v -> {
                UiFeedback.tap(v);
                showSavedLinksDialog();
            });
        }
        if (btnBookmarkLink != null) {
            btnBookmarkLink.setOnClickListener(v -> toggleBookmarkCurrentUrl());
        }
        if (btnBulkDone != null) btnBulkDone.setOnClickListener(v -> exitMultiSelect());
        if (btnBulkAll != null) btnBulkAll.setOnClickListener(v -> toggleSelectAllVisible());
        if (btnBulkShare != null) btnBulkShare.setOnClickListener(v -> shareSelectedItems());
        if (btnBulkDelete != null) btnBulkDelete.setOnClickListener(v -> confirmDeleteSelected());

        btnDownload.setOnClickListener(v -> startDownloadFromInput());
        btnPreview.setOnClickListener(v -> {
            String url = cleanInputUrl();
            if (url == null) {
                toast("Paste a valid video link first");
                return;
            }
            hideKeyboard();
            updatePlaylistBanner(url);
            if (UrlUtils.isPurePlaylistUrl(url)) {
                Intent pl = new Intent(this, PlaylistActivity.class);
                pl.putExtra(PlaylistActivity.EXTRA_URL, url);
                startActivity(pl);
            } else {
                fetchPreviewForUrl(url);
            }
        });

        btnUpdateEngine.setOnClickListener(v -> runEngineUpdate());
    }

    private void updatePlaylistBanner(String url) {
        String listId = UrlUtils.extractYouTubePlaylistId(url);
        boolean isCollection = UrlUtils.isPurePlaylistUrl(url);
        if (listId == null && !isCollection) {
            hidePlaylistBanner();
            return;
        }
        if (listId != null) {
            detectedPlaylistUrl = isCollection
                    ? url
                    : "https://www.youtube.com/playlist?list=" + listId;
            tvPlaylistBannerTitle.setText(isCollection
                    ? "YouTube playlist ready"
                    : "Part of a YouTube playlist");
        } else {
            detectedPlaylistUrl = url;
            String low = url.toLowerCase(Locale.US);
            if (low.contains("soundcloud.com")) {
                tvPlaylistBannerTitle.setText("SoundCloud set ready");
            } else {
                tvPlaylistBannerTitle.setText("YouTube channel ready");
            }
        }
        tvPlaylistBannerSub.setText("Pick items & queue in one tap");
        if (playlistBanner.getVisibility() != View.VISIBLE) {
            animateLayoutChange();
            playlistBanner.setVisibility(View.VISIBLE);
        }
    }

    private void hidePlaylistBanner() {
        detectedPlaylistUrl = null;
        if (playlistBanner != null && playlistBanner.getVisibility() == View.VISIBLE) {
            playlistBanner.setVisibility(View.GONE);
        }
    }

    private void requestNeededPermissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_PERMISSIONS);
            }
        } else if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_PERMISSIONS);
            }
        }
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        String openUrl = intent.getStringExtra(EXTRA_OPEN_URL);
        if (openUrl != null && !openUrl.trim().isEmpty()) {
            intent.removeExtra(EXTRA_OPEN_URL);
            String u = openUrl.trim();
            etUrl.setText(u);
            etUrl.setSelection(u.length());
            clipboardBanner.setVisibility(View.GONE);
            updatePlaylistBanner(u);
            if (!UrlUtils.isPurePlaylistUrl(u)) {
                fetchPreviewForUrl(u);
            }
            return;
        }
        if (Intent.ACTION_SEND.equals(intent.getAction()) && "text/plain".equals(intent.getType())) {
            String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
            String url = UrlUtils.extractUrl(shared);
            if (url != null) {
                etUrl.setText(url);
                etUrl.setSelection(url.length());
                clipboardBanner.setVisibility(View.GONE);
                updatePlaylistBanner(url);
                if (!UrlUtils.isPurePlaylistUrl(url)) {
                    fetchPreviewForUrl(url);
                }
            }
        }
    }

    private void checkClipboardForLink() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) {
                clipboardBanner.setVisibility(View.GONE);
                return;
            }
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            CharSequence cs = clip.getItemAt(0).coerceToText(this);
            if (cs == null) return;
            String url = UrlUtils.extractUrl(cs.toString());
            String current = etUrl.getText().toString().trim();
            if (url != null && !url.equals(current)) {
                if (url.equals(dismissedClipboardUrl)) {
                    clipboardBanner.setVisibility(View.GONE);
                    return;
                }
                if (current.isEmpty() && AppSettings.isAutoPaste(this) && !url.equals(lastAutoPastedUrl)) {
                    lastAutoPastedUrl = url;
                    etUrl.setText(url);
                    etUrl.setSelection(url.length());
                    clipboardBanner.setVisibility(View.GONE);
                    updatePlaylistBanner(url);
                    if (!UrlUtils.isPurePlaylistUrl(url)) {
                        fetchPreviewForUrl(url);
                    }
                    return;
                }
                detectedClipboardUrl = url;
                tvClipboardPreview.setText(url);
                if (clipboardBanner.getVisibility() != View.VISIBLE) {
                    animateLayoutChange();
                    clipboardBanner.setVisibility(View.VISIBLE);
                }
            } else {
                clipboardBanner.setVisibility(View.GONE);
            }
        } catch (Exception ignored) {
            clipboardBanner.setVisibility(View.GONE);
        }
    }

    private void pasteFromClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) {
                toast("Clipboard is empty");
                return;
            }
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) {
                toast("Clipboard is empty");
                return;
            }
            CharSequence cs = clip.getItemAt(0).coerceToText(this);
            String raw = cs != null ? cs.toString().trim() : "";
            String url = UrlUtils.extractUrl(raw);
            String toUse = url != null ? url : raw;
            if (toUse.isEmpty()) {
                toast("Clipboard is empty");
                return;
            }
            etUrl.setText(toUse);
            etUrl.setSelection(toUse.length());
            animateLayoutChange();
            clipboardBanner.setVisibility(View.GONE);
            if (url != null) {
                updatePlaylistBanner(url);
                if (!UrlUtils.isPurePlaylistUrl(url)) {
                    fetchPreviewForUrl(url);
                }
            }
        } catch (Exception e) {
            toast("Unable to read clipboard");
        }
    }

    private int dp(int val) {
        return Math.round(val * getResources().getDisplayMetrics().density);
    }

    private void resetFormatsToEmpty() {
        stopFormatScanPulse();
        availableFormats.clear();
        dynamicChipViews.clear();
        selectedFormat = null;
        qualityChipsRow.removeAllViews();

        TextView ph = new TextView(this);
        ph.setText("Real formats appear after pasting a link");
        ph.setTextColor(getColor(R.color.text_muted));
        ph.setTextSize(11.5f);
        ph.setGravity(android.view.Gravity.CENTER);
        ph.setBackgroundResource(R.drawable.bg_chip_inactive);
        ph.setPadding(dp(14), 0, dp(14), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(35));
        qualityChipsRow.addView(ph, lp);

        tvFormatMeta.setText("Paste a link");
        updateDownloadButtonState();
    }

    private void showFormatsScanning() {
        stopFormatScanPulse();
        availableFormats.clear();
        dynamicChipViews.clear();
        selectedFormat = null;
        qualityChipsRow.removeAllViews();

        TextView pill = new TextView(this);
        pill.setText("Scanning available formats…");
        pill.setTextColor(getColor(R.color.text_secondary));
        pill.setTextSize(11.5f);
        pill.setGravity(android.view.Gravity.CENTER);
        pill.setBackgroundResource(R.drawable.bg_chip_inactive);
        pill.setPadding(dp(14), 0, dp(14), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(35));
        qualityChipsRow.addView(pill, lp);

        formatScanAnim = ObjectAnimator.ofFloat(pill, "alpha", 0.45f, 1f);
        formatScanAnim.setDuration(550);
        formatScanAnim.setRepeatMode(ValueAnimator.REVERSE);
        formatScanAnim.setRepeatCount(ValueAnimator.INFINITE);
        formatScanAnim.start();

        tvFormatMeta.setText("Checking video…");
        updateDownloadButtonState();
    }

    private void stopFormatScanPulse() {
        if (formatScanAnim != null) {
            formatScanAnim.cancel();
            formatScanAnim = null;
        }
    }

    private void populateRealFormats(List<DownloadEngine.FormatOption> list, boolean scannedReal) {
        stopFormatScanPulse();
        animateLayoutChange();
        availableFormats.clear();
        dynamicChipViews.clear();
        selectedFormat = null;
        qualityChipsRow.removeAllViews();

        if (list == null || list.isEmpty()) {
            DownloadEngine.FormatOption fallback = new DownloadEngine.FormatOption(
                    "auto", "Auto", "Best available", DownloadEngine.DEFAULT_VIDEO_SPEC, false, 1, 0, 0L
            );
            availableFormats.add(fallback);
        } else {
            availableFormats.addAll(list);
        }

        for (int i = 0; i < availableFormats.size(); i++) {
            final int idx = i;
            DownloadEngine.FormatOption opt = availableFormats.get(i);
            TextView chip = new TextView(this);
            chip.setText(opt.chipLabel);
            chip.setTextSize(12.5f);
            chip.setTypeface(null, android.graphics.Typeface.BOLD);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setBackgroundResource(R.drawable.bg_chip_inactive);
            chip.setTextColor(getColor(R.color.text_secondary));
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setPadding(dp(14), 0, dp(14), 0);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(35));
            if (i < availableFormats.size() - 1) lp.setMarginEnd(dp(8));
            chip.setLayoutParams(lp);
            applyPressSpring(chip);
            chip.setOnClickListener(v -> selectFormatAt(idx));

            qualityChipsRow.addView(chip);
            dynamicChipViews.add(chip);

            // Clean, subtle glide-in for each real format chip (no harsh bounce)
            chip.setAlpha(0f);
            chip.setTranslationX(dp(10));
            chip.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setStartDelay(i * 26L)
                    .setDuration(240)
                    .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f))
                    .start();
        }

        // Require the user to explicitly pick a format before downloading
        tvFormatMeta.setText(scannedReal ? "Choose a format" : "Tap Auto to enable");
        updateDownloadButtonState();
    }

    private void selectFormatAt(int index) {
        if (index < 0 || index >= availableFormats.size()) return;
        selectedFormat = availableFormats.get(index);
        for (int i = 0; i < dynamicChipViews.size(); i++) {
            boolean active = (i == index);
            TextView chip = dynamicChipViews.get(i);
            chip.setBackgroundResource(active ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
            chip.setTextColor(getColor(active ? R.color.chip_active_text : R.color.text_secondary));
        }

        StringBuilder info = new StringBuilder();
        info.append(selectedFormat.fullLabel);
        if (selectedFormat.estSizeBytes > 0) {
            info.append(" · ~").append(UrlUtils.formatBytes(selectedFormat.estSizeBytes));
        }
        tvFormatMeta.setText(info.toString());
        updateTrimUi();
        updateDownloadButtonState();
    }

    private void updateDownloadButtonState() {
        boolean ready = selectedFormat != null;
        boolean busy = DownloadService.isDownloading();
        if (btnDownload != null) {
            btnDownload.animate().alpha(ready ? 1f : 0.42f).setDuration(180).start();
        }
        if (tvDownloadBtn != null) {
            if (!ready) {
                tvDownloadBtn.setText("Select Format");
            } else if (selectedFormat.isImage) {
                tvDownloadBtn.setText(busy ? "Queue Thumbnail" : "Download Thumbnail");
            } else if (selectedFormat.isAudio) {
                String verb = trimEnabled ? (busy ? "Queue Clip MP3" : "Download Clip MP3") : (busy ? "Queue MP3" : getString(R.string.btn_download_mp3));
                tvDownloadBtn.setText(verb);
            } else {
                String prefix = trimEnabled ? (busy ? "Queue Clip " : "Clip ") : (busy ? "Queue " : "Download ");
                tvDownloadBtn.setText(prefix + selectedFormat.chipLabel);
            }
        }
    }

    private void shakeFormatRow() {
        ObjectAnimator shake = ObjectAnimator.ofFloat(qualityChipsRow, "translationX", 0f, -14f, 14f, -10f, 10f, -5f, 5f, 0f);
        shake.setDuration(380);
        shake.start();
    }

    private String cleanInputUrl() {
        String raw = etUrl.getText().toString().trim();
        if (raw.isEmpty()) return null;
        String extracted = UrlUtils.extractUrl(raw);
        if (extracted != null && UrlUtils.isValidHttpUrl(extracted)) {
            if (!extracted.equals(raw)) {
                etUrl.setText(extracted);
                etUrl.setSelection(extracted.length());
            }
            return extracted;
        }
        if (UrlUtils.isValidHttpUrl(raw)) return raw;
        if (raw.contains(".") && !raw.contains(" ")) {
            String withHttps = "https://" + raw;
            if (UrlUtils.isValidHttpUrl(withHttps)) {
                etUrl.setText(withHttps);
                etUrl.setSelection(withHttps.length());
                return withHttps;
            }
        }
        return null;
    }

    private void startDownloadFromInput() {
        String url = cleanInputUrl();
        if (url == null) {
            toast("Paste a valid video link first");
            return;
        }
        if (UrlUtils.isPurePlaylistUrl(url)) {
            Intent pl = new Intent(this, PlaylistActivity.class);
            pl.putExtra(PlaylistActivity.EXTRA_URL, url);
            startActivity(pl);
            return;
        }
        if (fetchingPreview) {
            shakeFormatRow();
            toast("Scanning formats… please wait");
            return;
        }
        if (selectedFormat == null) {
            shakeFormatRow();
            toast("Please choose a format first");
            return;
        }
        if (AppSettings.isWifiOnly(this) && !selectedFormat.isImage && !AppSettings.isOnWifiOrEthernet(this)) {
            new AlertDialog.Builder(this, R.style.ObsidianDialog)
                    .setTitle("On mobile data")
                    .setMessage("Wi-Fi only mode is enabled in Settings. Download anyway?")
                    .setPositiveButton("Download", (d, w) -> enqueueCurrentFormat(url))
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        enqueueCurrentFormat(url);
    }

    private void enqueueCurrentFormat(String url) {
        String clipRange = null;
        String formatLabel = selectedFormat.fullLabel;
        if (trimEnabled && !selectedFormat.isImage) {
            long startSec = parseTimestampSec(etTrimStart != null ? etTrimStart.getText().toString() : "0");
            long endSec = parseTimestampSec(etTrimEnd != null ? etTrimEnd.getText().toString() : "");
            if (startSec < 0 || endSec < 0) {
                toast("Enter valid times like 00:15 and 00:45");
                return;
            }
            if (endSec <= startSec) {
                toast("End time must be after Start time");
                return;
            }
            if (resolvedPreviewDurationSec > 0 && endSec > resolvedPreviewDurationSec) {
                toast("End time exceeds video length (" + formatClipTime(resolvedPreviewDurationSec) + ")");
                return;
            }
            String st = formatClipTime(startSec);
            String en = formatClipTime(endSec);
            clipRange = "*" + st + "-" + en;
            formatLabel = selectedFormat.fullLabel + " · " + st + "–" + en;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_PERMISSIONS);
        }
        hideKeyboard();
        animateLayoutChange();
        clipboardBanner.setVisibility(View.GONE);
        String title = url.equals(lastPreviewUrl) ? resolvedPreviewTitle : null;
        String thumbUrl = selectedFormat.isImage && selectedFormat.directImageUrl != null
                ? selectedFormat.directImageUrl
                : (url.equals(lastPreviewUrl) ? resolvedPreviewThumbUrl : null);
        boolean wasBusy = DownloadService.isDownloading();
        DownloadService.enqueue(this, url, selectedFormat.id, selectedFormat.formatSpec,
                formatLabel, selectedFormat.isAudio, selectedFormat.isImage, title, thumbUrl, clipRange);
        if (wasBusy) {
            toast("Added to queue (" + (DownloadService.getPendingCount() + 1) + ")");
        }
        updateDownloadButtonState();
    }

    private void resetTrimState() {
        trimEnabled = false;
        resolvedPreviewDurationSec = 0L;
        if (etTrimStart != null) etTrimStart.setText("00:00");
        if (etTrimEnd != null) etTrimEnd.setText("");
        updateTrimUi();
    }

    private void updateTrimUi() {
        if (trimSection == null) return;
        boolean hideForImage = selectedFormat != null && selectedFormat.isImage;
        trimSection.setVisibility(hideForImage ? View.GONE : View.VISIBLE);
        if (hideForImage) {
            if (trimInputsRow != null) trimInputsRow.setVisibility(View.GONE);
            return;
        }
        if (btnToggleTrim != null) {
            btnToggleTrim.setText(trimEnabled ? "On" : "Off");
            btnToggleTrim.setBackgroundResource(trimEnabled ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
            btnToggleTrim.setTextColor(getColor(trimEnabled ? R.color.chip_active_text : R.color.text_secondary));
        }
        if (trimInputsRow != null) {
            trimInputsRow.setVisibility(trimEnabled ? View.VISIBLE : View.GONE);
        }
        if (tvTrimReadout != null) {
            if (!trimEnabled) {
                tvTrimReadout.setText(resolvedPreviewDurationSec > 0
                        ? "Full · " + formatClipTime(resolvedPreviewDurationSec)
                        : "Full media");
                tvTrimReadout.setTextColor(getColor(R.color.text_muted));
            } else {
                long s = parseTimestampSec(etTrimStart != null ? etTrimStart.getText().toString() : "");
                long e = parseTimestampSec(etTrimEnd != null ? etTrimEnd.getText().toString() : "");
                if (s < 0 || e < 0) {
                    tvTrimReadout.setText("Use MM:SS format");
                    tvTrimReadout.setTextColor(getColor(R.color.status_danger));
                } else if (e <= s) {
                    tvTrimReadout.setText("End must be > Start");
                    tvTrimReadout.setTextColor(getColor(R.color.status_danger));
                } else if (resolvedPreviewDurationSec > 0 && e > resolvedPreviewDurationSec) {
                    tvTrimReadout.setText("Max " + formatClipTime(resolvedPreviewDurationSec));
                    tvTrimReadout.setTextColor(getColor(R.color.status_danger));
                } else {
                    tvTrimReadout.setText(formatClipTime(s) + "–" + formatClipTime(e) + " · " + (e - s) + "s");
                    tvTrimReadout.setTextColor(getColor(R.color.accent_silver));
                }
            }
        }
        updateDownloadButtonState();
    }

    private static long parseTimestampSec(String raw) {
        if (raw == null) return -1L;
        String s = raw.trim();
        if (s.isEmpty()) return -1L;
        String[] parts = s.split(":");
        try {
            if (parts.length == 1) {
                long v = Long.parseLong(parts[0].trim());
                return v >= 0 ? v : -1L;
            } else if (parts.length == 2) {
                long m = Long.parseLong(parts[0].trim());
                long sec = Long.parseLong(parts[1].trim());
                if (m < 0 || sec < 0 || sec >= 60) return -1L;
                return m * 60L + sec;
            } else if (parts.length == 3) {
                long h = Long.parseLong(parts[0].trim());
                long m = Long.parseLong(parts[1].trim());
                long sec = Long.parseLong(parts[2].trim());
                if (h < 0 || m < 0 || m >= 60 || sec < 0 || sec >= 60) return -1L;
                return h * 3600L + m * 60L + sec;
            }
        } catch (NumberFormatException ignored) {
        }
        return -1L;
    }

    private static String formatClipTime(long totalSec) {
        if (totalSec < 0) totalSec = 0;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0) {
            return String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(java.util.Locale.US, "%02d:%02d", m, s);
    }

    private void scheduleSilentUpdateCheck() {
        if (appOpenUpdateChecked) return;
        appOpenUpdateChecked = true;
        // Start fetching immediately in the background (often completes during splash!)
        mainHandler.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            ioPool.execute(() -> {
                try {
                    String currentVer = AppUpdater.getCurrentVersion(getApplicationContext());
                    AppUpdater.ReleaseInfo info = AppUpdater.fetchLatestRelease(getApplicationContext());
                    AppSettings.markUpdateChecked(getApplicationContext());
                    AppSettings.saveCachedChangelog(getApplicationContext(), info.tagName, info.body);
                    if (!AppUpdater.isNewerVersion(info.tagName, currentVer)) return;
                    showAppUpdateAfterSplash(info, currentVer, 0);
                } catch (Throwable ignored) {
                }
            });
        }, 700L);
    }

    private void showAppUpdateAfterSplash(AppUpdater.ReleaseInfo info, String currentVer, int attempt) {
        if (isFinishing() || isDestroyed() || attempt > 40) return;
        boolean splashVisible = splashOverlay != null && splashOverlay.getVisibility() == View.VISIBLE;
        if (splashVisible || vaultOpening) {
            mainHandler.postDelayed(() -> showAppUpdateAfterSplash(info, currentVer, attempt + 1), 280L);
            return;
        }
        mainHandler.postDelayed(() -> {
            if (isFinishing() || isDestroyed() || vaultOpening) return;
            activeAppUpdateCancel = UpdateDialogHelper.show(
                    this,
                    ioPool,
                    info,
                    currentVer,
                    new UpdateDialogHelper.Listener() {
                        @Override
                        public void onLater() {
                            // Dismissed for this app open only; reminds again next cold launch
                        }

                        @Override
                        public void onPendingInstallPermission(File apkFile) {
                            pendingInstallApk = apkFile;
                        }
                    }
            );
        }, 240L);
    }

    private void fetchPreviewForUrl(String url) {
        if (pendingDebounceScan != null) {
            mainHandler.removeCallbacks(pendingDebounceScan);
            pendingDebounceScan = null;
        }
        String normUrl = UrlUtils.normalizeUrl(url);
        final int myScan = scanSeq.incrementAndGet();
        lastPreviewUrl = url;
        lastScannedUrl = normUrl;
        resolvedPreviewTitle = null;
        resolvedPreviewThumbUrl = null;
        resetTrimState();
        fetchingPreview = true;

        animateLayoutChange();
        if (previewCard.getVisibility() != View.VISIBLE) {
            previewCard.setVisibility(View.VISIBLE);
            previewCard.setAlpha(0f);
            previewCard.setTranslationY(dp(8));
            previewCard.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(260)
                    .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f))
                    .start();
        }
        ivPreviewThumb.setImageDrawable(null);
        tvPreviewPlatform.setText(UrlUtils.detectPlatform(normUrl));
        tvPreviewTitle.setText("Fetching info...");
        tvPreviewMeta.setText("Detecting real formats…");
        tvPreviewBtn.setText("...");
        startShimmer();
        startPasteScanFx();
        showFormatsScanning();

        // Fast lane: instant oEmbed preview only (zero yt-dlp call, so no double-hit on IG/X)
        ioPool.execute(() -> {
            try {
                DownloadEngine.PreviewInfo quick = DownloadEngine.fetchQuickPreview(normUrl);
                if (quick == null || scanSeq.get() != myScan) return;
                mainHandler.post(() -> {
                    if (scanSeq.get() != myScan) return;
                    if (resolvedPreviewTitle == null && quick.title != null && !quick.title.isEmpty()) {
                        resolvedPreviewTitle = quick.title;
                        tvPreviewPlatform.setText(quick.platform);
                        tvPreviewTitle.setText(quick.title);
                        StringBuilder meta = new StringBuilder();
                        if (quick.uploader != null && !quick.uploader.isEmpty() && !quick.uploader.equals(quick.platform)) {
                            meta.append(quick.uploader);
                        }
                        if (quick.durationSeconds > 0) {
                            resolvedPreviewDurationSec = quick.durationSeconds;
                            if (meta.length() > 0) meta.append("  ·  ");
                            meta.append(UrlUtils.formatDuration(quick.durationSeconds));
                            updateTrimUi();
                        }
                        tvPreviewMeta.setText(meta.length() > 0 ? meta.toString() : "Scanning qualities…");
                    }
                });
                if (quick.thumbnailUrl != null && !quick.thumbnailUrl.isEmpty()) {
                    resolvedPreviewThumbUrl = quick.thumbnailUrl;
                    Bitmap bmp = loadBitmap(quick.thumbnailUrl);
                    if (bmp != null && scanSeq.get() == myScan) {
                        mainHandler.post(() -> {
                            if (scanSeq.get() == myScan) {
                                stopShimmer();
                                ivPreviewThumb.setAlpha(0f);
                                ivPreviewThumb.setImageBitmap(bmp);
                                ivPreviewThumb.animate().alpha(1f).setDuration(220).start();
                            }
                        });
                    }
                }
            } catch (Throwable ignored) {
            }
        });

        // Real format lane: query exact supported formats from yt-dlp / HEAD probe
        ioPool.execute(() -> {
            try {
                DownloadEngine.FormatScanResult scan = DownloadEngine.scanRealFormats(getApplicationContext(), normUrl);
                if (scanSeq.get() != myScan) return;
                mainHandler.post(() -> {
                    if (scanSeq.get() != myScan) return;
                    fetchingPreview = false;
                    tvPreviewBtn.setText(R.string.btn_preview);
                    stopShimmer();
                    stopPasteScanFx();

                    if (scan.title != null && !scan.title.isEmpty()) {
                        resolvedPreviewTitle = scan.title;
                        tvPreviewTitle.setText(scan.title);
                    }
                    if (scan.thumbnailUrl != null && !scan.thumbnailUrl.isEmpty()) {
                        resolvedPreviewThumbUrl = scan.thumbnailUrl;
                    }
                    if (scan.platform != null && !scan.platform.isEmpty()) {
                        tvPreviewPlatform.setText(scan.platform);
                    }

                    StringBuilder meta = new StringBuilder();
                    if (scan.uploader != null && !scan.uploader.isEmpty() && !scan.uploader.equals(scan.platform)) {
                        meta.append(scan.uploader);
                    }
                    if (scan.durationSeconds > 0) {
                        resolvedPreviewDurationSec = scan.durationSeconds;
                        if (meta.length() > 0) meta.append("  ·  ");
                        meta.append(UrlUtils.formatDuration(scan.durationSeconds));
                        updateTrimUi();
                    }
                    if (scan.formats != null && !scan.formats.isEmpty()) {
                        if (meta.length() > 0) meta.append("  ·  ");
                        meta.append(scan.formats.size()).append(scan.formats.size() == 1 ? " format" : " formats");
                    }
                    tvPreviewMeta.setText(meta.length() > 0 ? meta.toString() : "Ready to download");

                    populateRealFormats(scan.formats, scan.scannedReal);
                    UiFeedback.success(MainActivity.this);
                });

                if (ivPreviewThumb.getDrawable() == null && scan.thumbnailUrl != null && !scan.thumbnailUrl.isEmpty()) {
                    Bitmap bmp = loadBitmap(scan.thumbnailUrl);
                    if (bmp != null && scanSeq.get() == myScan) {
                        mainHandler.post(() -> {
                            if (scanSeq.get() == myScan) {
                                ivPreviewThumb.setAlpha(0f);
                                ivPreviewThumb.setImageBitmap(bmp);
                                ivPreviewThumb.animate().alpha(1f).setDuration(220).start();
                            }
                        });
                    }
                }
            } catch (Throwable e) {
                if (scanSeq.get() != myScan) return;
                mainHandler.post(() -> {
                    if (scanSeq.get() != myScan) return;
                    fetchingPreview = false;
                    tvPreviewBtn.setText(R.string.btn_preview);
                    stopShimmer();
                    stopPasteScanFx();
                    if (resolvedPreviewTitle == null) {
                        tvPreviewTitle.setText(UrlUtils.detectPlatform(normUrl) + " video");
                    }
                    tvPreviewMeta.setText("Tap Download to fetch");
                    populateRealFormats(null, false);
                });
            }
        });
    }

    private void startPasteScanFx() {
        stopPasteScanFx();
        // Clean hairline light glide along bottom edge — zero text overlap, zero card wobble
        if (urlScanBeam != null && urlInputFrame != null) {
            urlScanBeam.setVisibility(View.VISIBLE);
            urlScanBeam.setAlpha(0f);
            urlScanBeam.animate().alpha(1f).setDuration(180).start();
            urlInputFrame.post(() -> {
                if (!fetchingPreview || urlScanBeam == null || urlInputFrame == null) return;
                int w = urlInputFrame.getWidth();
                int bw = urlScanBeam.getWidth();
                if (w <= 0) return;
                if (scanBeamAnim != null) scanBeamAnim.cancel();
                scanBeamAnim = ObjectAnimator.ofFloat(urlScanBeam, "translationX", -bw, w);
                scanBeamAnim.setDuration(950);
                scanBeamAnim.setRepeatCount(ValueAnimator.INFINITE);
                scanBeamAnim.setInterpolator(new PathInterpolator(0.37f, 0f, 0.63f, 1f));
                scanBeamAnim.start();
            });
        }
    }

    private void stopPasteScanFx() {
        if (scanBeamAnim != null) {
            scanBeamAnim.cancel();
            scanBeamAnim = null;
        }
        if (urlScanBeam != null && urlScanBeam.getVisibility() == View.VISIBLE) {
            urlScanBeam.animate().alpha(0f).setDuration(220).withEndAction(() -> {
                if (urlScanBeam != null) {
                    urlScanBeam.setVisibility(View.GONE);
                }
            }).start();
        }
    }

    private void startShimmer() {
        stopShimmer();
        shimmerAnim = ObjectAnimator.ofFloat(ivPreviewThumb, "alpha", 0.35f, 0.9f);
        shimmerAnim.setDuration(600);
        shimmerAnim.setRepeatMode(ValueAnimator.REVERSE);
        shimmerAnim.setRepeatCount(ValueAnimator.INFINITE);
        shimmerAnim.start();
    }

    private void stopShimmer() {
        if (shimmerAnim != null) {
            shimmerAnim.cancel();
            shimmerAnim = null;
        }
        ivPreviewThumb.setAlpha(1f);
    }

    private void startUpdateSpin() {
        stopUpdateSpin();
        updateSpinAnim = ObjectAnimator.ofFloat(ivUpdateIcon, "rotation", 0f, 360f);
        updateSpinAnim.setDuration(750);
        updateSpinAnim.setRepeatCount(ValueAnimator.INFINITE);
        updateSpinAnim.setInterpolator(new LinearInterpolator());
        updateSpinAnim.start();
    }

    private void stopUpdateSpin() {
        if (updateSpinAnim != null) {
            updateSpinAnim.cancel();
            updateSpinAnim = null;
        }
        ivUpdateIcon.setRotation(0f);
    }

    private void runEngineUpdate() {
        if (updatingEngine) return;
        updatingEngine = true;
        startUpdateSpin();
        toast("Updating engine...");
        ioPool.execute(() -> {
            try {
                String msg = DownloadEngine.updateEngine(getApplicationContext());
                mainHandler.post(() -> {
                    updatingEngine = false;
                    stopUpdateSpin();
                    toast(msg);
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    updatingEngine = false;
                    stopUpdateSpin();
                    toast("Update failed: " + (e.getMessage() != null ? e.getMessage() : "No connection"));
                });
            }
        });
    }

    private Bitmap loadBitmap(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(6000);
            conn.connect();
            try (InputStream in = conn.getInputStream()) {
                return BitmapFactory.decodeStream(in);
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void clipRounded(View v, float radiusDp) {
        if (v == null) return;
        final float rPx = radiusDp * getResources().getDisplayMetrics().density;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), rPx);
            }
        });
        v.setClipToOutline(true);
    }

    private void setLibraryFilter(int filter) {
        if (libraryFilter == filter) return;
        libraryFilter = filter;
        animateLayoutChange();
        refreshDownloadsList(true);
    }

    private void cycleLibrarySort() {
        librarySort = (librarySort + 1) % 3;
        animateLayoutChange();
        refreshDownloadsList(true);
    }

    private void updateFilterChipsUi(int allCount, int vidCount, int audCount) {
        chipFilterAll.setText("All · " + allCount);
        chipFilterVideo.setText("Videos · " + vidCount);
        chipFilterAudio.setText("Audio · " + audCount);

        TextView[] chips = new TextView[]{chipFilterAll, chipFilterVideo, chipFilterAudio};
        for (int i = 0; i < chips.length; i++) {
            boolean active = (libraryFilter == i);
            chips[i].setBackgroundResource(active ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
            chips[i].setTextColor(getColor(active ? R.color.chip_active_text : R.color.text_secondary));
        }

        String sortLabel = librarySort == 0 ? "Newest ▾" : librarySort == 1 ? "Largest ▾" : "A–Z ▾";
        btnLibrarySort.setText(sortLabel);
    }

    private void refreshDownloadsList() {
        boolean animate = !libraryEntranceDone;
        libraryEntranceDone = true;
        refreshDownloadsList(animate);
    }

    private void refreshDownloadsList(boolean animateRows) {
        final int renderId = libraryRenderSeq.incrementAndGet();
        List<DownloadItem> allItems = HistoryStore.loadAll(this);
        downloadsContainer.removeAllViews();
        refreshStudioPicker(allItems);

        if (allItems.isEmpty()) {
            multiSelectMode = false;
            selectedItemIds.clear();
            lastRenderedLibraryItems.clear();
            if (btnLibrarySelectToggle != null) btnLibrarySelectToggle.setVisibility(View.GONE);
            if (bulkActionBar != null) bulkActionBar.setVisibility(View.GONE);
            libraryControls.setVisibility(View.GONE);
            emptyDownloadsView.setVisibility(View.VISIBLE);
            tvEmptyTitle.setText(R.string.empty_downloads_title);
            tvEmptySub.setText(R.string.empty_downloads_sub);
            tvEmptyFolderPill.setText("Saved in " + AppSettings.getSaveFolderDisplay(this).replace("/", " / "));
            tvEmptyFolderPill.setVisibility(View.VISIBLE);
            btnClearFilter.setVisibility(View.GONE);
            tvDownloadCount.setText(AppSettings.getSaveFolderDisplay(this));
            return;
        }
        java.util.Set<String> validIds = new java.util.HashSet<>();
        for (DownloadItem it : allItems) validIds.add(it.id);
        selectedItemIds.retainAll(validIds);
        if (btnLibrarySelectToggle != null) {
            btnLibrarySelectToggle.setVisibility(View.VISIBLE);
            if (btnLibrarySelectToggle instanceof TextView) {
                ((TextView) btnLibrarySelectToggle).setText(multiSelectMode ? "Done" : "Select");
            }
        }
        updateBulkBarUi();

        int vidCount = 0, audCount = 0;
        long totalBytes = 0L;
        for (DownloadItem it : allItems) {
            if (it.isAudio) audCount++;
            else if (!it.isImage) vidCount++;
            if (it.sizeBytes > 0) totalBytes += it.sizeBytes;
        }

        String badge = allItems.size() + (allItems.size() == 1 ? " file" : " files");
        if (totalBytes > 0) {
            badge += " · " + UrlUtils.formatBytes(totalBytes);
        }
        tvDownloadCount.setText(badge);

        libraryControls.setVisibility(View.VISIBLE);
        librarySearchBox.setVisibility(allItems.size() >= 2 || !libraryQuery.isEmpty() ? View.VISIBLE : View.GONE);
        updateFilterChipsUi(allItems.size(), vidCount, audCount);

        String q = libraryQuery.toLowerCase(Locale.US);
        List<DownloadItem> filtered = new ArrayList<>();
        for (DownloadItem it : allItems) {
            if (libraryFilter == 1 && (it.isAudio || it.isImage)) continue;
            if (libraryFilter == 2 && !it.isAudio) continue;
            if (!q.isEmpty()) {
                String hay = ((it.title != null ? it.title : "") + " "
                        + (it.platform != null ? it.platform : "") + " "
                        + (it.formatLabel != null ? it.formatLabel : "")).toLowerCase(Locale.US);
                if (!hay.contains(q)) continue;
            }
            filtered.add(it);
        }

        if (librarySort == 1) {
            Collections.sort(filtered, (a, b) -> Long.compare(b.sizeBytes, a.sizeBytes));
        } else if (librarySort == 2) {
            Collections.sort(filtered, (a, b) -> {
                String sa = a.title != null ? a.title : "";
                String sb = b.title != null ? b.title : "";
                return sa.compareToIgnoreCase(sb);
            });
        }

        if (filtered.isEmpty()) {
            lastRenderedLibraryItems.clear();
            emptyDownloadsView.setVisibility(View.VISIBLE);
            tvEmptyTitle.setText("No matches found");
            tvEmptySub.setText("Try a different filter or search keyword.");
            tvEmptyFolderPill.setVisibility(View.GONE);
            btnClearFilter.setVisibility(View.VISIBLE);
            return;
        }
        lastRenderedLibraryItems = new ArrayList<>(filtered);
        emptyDownloadsView.setVisibility(View.GONE);

        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < filtered.size(); i++) {
            final DownloadItem item = filtered.get(i);
            View row = inflater.inflate(R.layout.item_download, downloadsContainer, false);

            View thumbContainer = row.findViewById(R.id.thumbContainer);
            clipRounded(thumbContainer, 13f);
            ImageView icon = row.findViewById(R.id.ivItemIcon);
            ImageView ivThumb = row.findViewById(R.id.ivItemThumb);
            View scrim = row.findViewById(R.id.thumbScrim);
            View playOverlay = row.findViewById(R.id.playOverlay);
            TextView tvDuration = row.findViewById(R.id.tvItemDuration);
            TextView tvAudioTag = row.findViewById(R.id.tvItemAudioTag);

            TextView title = row.findViewById(R.id.tvItemTitle);
            TextView tvPlatform = row.findViewById(R.id.tvItemPlatform);
            TextView tvFormat = row.findViewById(R.id.tvItemFormat);
            TextView meta = row.findViewById(R.id.tvItemMeta);
            TextView playLabel = row.findViewById(R.id.tvItemPlayLabel);

            title.setText(item.title != null && !item.title.isEmpty() ? item.title : "Saved media");
            playLabel.setText(item.isImage ? "View" : item.isAudio ? "Listen" : "Play");

            String platformText = item.platform != null && !item.platform.isEmpty() ? item.platform : (item.isImage ? "Image" : item.isAudio ? "Audio" : "Video");
            tvPlatform.setText(platformText);

            if (item.formatLabel != null && !item.formatLabel.isEmpty()) {
                tvFormat.setText(item.formatLabel);
                tvFormat.setVisibility(View.VISIBLE);
            } else {
                tvFormat.setVisibility(View.GONE);
            }

            StringBuilder m = new StringBuilder();
            if (item.sizeBytes > 0) m.append(UrlUtils.formatBytes(item.sizeBytes));
            if (item.timestamp > 0) {
                if (m.length() > 0) m.append(" · ");
                m.append(DateUtils.getRelativeTimeSpanString(item.timestamp));
            }
            meta.setText(m.length() > 0 ? m.toString() : "Saved on phone");

            icon.setImageResource(item.isImage ? R.drawable.ic_image : item.isAudio ? R.drawable.ic_music : R.drawable.ic_video);
            if (item.isImage) {
                tvAudioTag.setText("IMG");
                tvAudioTag.setVisibility(View.VISIBLE);
            } else if (item.isAudio) {
                tvAudioTag.setText("AUDIO");
                tvAudioTag.setVisibility(View.VISIBLE);
            } else {
                tvAudioTag.setVisibility(View.GONE);
            }
            if (!item.isImage && item.durationSeconds > 0) {
                tvDuration.setText(UrlUtils.formatDuration(item.durationSeconds));
                tvDuration.setVisibility(View.VISIBLE);
            } else {
                tvDuration.setVisibility(View.GONE);
            }

            // Instant memory cache hit or async disk/frame extraction
            Bitmap memBmp = ThumbCache.getCachedMemory(item.id);
            if (!item.isAudio && memBmp != null && !memBmp.isRecycled()) {
                bindItemThumb(icon, ivThumb, scrim, playOverlay, memBmp, false, !item.isImage);
            } else if (item.thumbPath != null && !item.thumbPath.isEmpty() && !item.isAudio) {
                ioPool.execute(() -> {
                    Bitmap b = ThumbCache.loadFromDisk(item.id, item.thumbPath);
                    if (b != null) {
                        mainHandler.post(() -> {
                            if (libraryRenderSeq.get() == renderId) {
                                bindItemThumb(icon, ivThumb, scrim, playOverlay, b, true, !item.isImage);
                            }
                        });
                    } else {
                        extractAndBindThumbAsync(renderId, item, icon, ivThumb, scrim, playOverlay, tvDuration);
                    }
                });
            } else if (!item.isAudio || item.durationSeconds <= 0) {
                extractAndBindThumbAsync(renderId, item, icon, ivThumb, scrim, playOverlay, tvDuration);
            }

            View btnPlay = row.findViewById(R.id.btnItemPlay);
            View btnShare = row.findViewById(R.id.btnItemShare);
            View btnMore = row.findViewById(R.id.btnItemMore);
            View btnDelete = row.findViewById(R.id.btnItemDelete);
            ImageView ivCheck = row.findViewById(R.id.ivItemSelectCheck);

            boolean isSelected = multiSelectMode && selectedItemIds.contains(item.id);
            row.setBackgroundResource(isSelected ? R.drawable.bg_lib_card_selected : R.drawable.bg_lib_card);
            if (ivCheck != null) {
                ivCheck.setVisibility(multiSelectMode ? View.VISIBLE : View.GONE);
                ivCheck.setBackgroundResource(isSelected ? R.drawable.bg_select_check_on : R.drawable.bg_select_check_off);
                ivCheck.setColorFilter(isSelected ? 0xFF000000 : 0x00000000);
            }

            for (View b : new View[]{btnPlay, btnShare, btnMore, btnDelete, thumbContainer}) {
                applyPressSpring(b);
            }

            row.setOnClickListener(v -> {
                if (multiSelectMode) toggleSelectItem(item, row, ivCheck);
                else openItem(item, row);
            });
            thumbContainer.setOnClickListener(v -> {
                if (multiSelectMode) toggleSelectItem(item, row, ivCheck);
                else openItem(item, thumbContainer);
            });
            btnPlay.setOnClickListener(v -> {
                if (multiSelectMode) toggleSelectItem(item, row, ivCheck);
                else openItem(item, btnPlay);
            });
            btnShare.setOnClickListener(v -> shareItem(item));
            btnMore.setOnClickListener(v -> showItemOptions(item, row));
            btnDelete.setOnClickListener(v -> confirmDelete(item, row));
            row.setOnLongClickListener(v -> {
                if (!multiSelectMode) {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    enterMultiSelect(item);
                } else {
                    toggleSelectItem(item, row, ivCheck);
                }
                return true;
            });

            downloadsContainer.addView(wrapLibrarySwipeCard(row, item, animateRows && i < 6, i));
        }
    }

    private View wrapLibrarySwipeCard(View row, DownloadItem item, boolean animateIn, int idx) {
        SwipeCardHost host = new SwipeCardHost(this, row, item);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(12);
        host.setLayoutParams(hlp);
        if (animateIn) {
            host.setAlpha(0f);
            host.setTranslationY(22f);
            host.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(idx * 42L)
                    .setDuration(280)
                    .setInterpolator(new DecelerateInterpolator(2.2f))
                    .start();
        }
        return host;
    }

    private void handleSwipeRightAction(DownloadItem item) {
        if (item == null) return;
        if (item.isImage) {
            Intent ed = new Intent(this, ImageEditorActivity.class);
            ed.putExtra(ImageEditorActivity.EXTRA_URI, item.contentUri);
            ed.putExtra(ImageEditorActivity.EXTRA_TITLE, item.title);
            ed.putExtra(ImageEditorActivity.EXTRA_LOCAL_PATH, item.localPath);
            openImageEditorModal(ed);
        } else if (item.isAudio) {
            shareItem(item);
        } else {
            Intent ed = new Intent(this, VideoEditorActivity.class);
            ed.putExtra(VideoEditorActivity.EXTRA_URI, item.contentUri);
            ed.putExtra(VideoEditorActivity.EXTRA_TITLE, item.title);
            ed.putExtra(VideoEditorActivity.EXTRA_LOCAL_PATH, item.localPath);
            ed.putExtra(VideoEditorActivity.EXTRA_THUMB_PATH, item.thumbPath);
            ed.putExtra(VideoEditorActivity.EXTRA_ITEM_ID, item.id);
            openVideoEditorModal(ed);
        }
    }

    /**
     * Smooth horizontal swipe container for Library cards (#62).
     * Swipe RIGHT -> Edit in Studio (Share for Audio).
     * Swipe LEFT  -> Confirm Delete.
     */
    private final class SwipeCardHost extends FrameLayout {
        private final View card;
        private final DownloadItem item;
        private final View leftReveal;
        private final View rightReveal;
        private final int touchSlop;
        private final float thresholdPx;
        private final float maxDragPx;
        private float downX;
        private float downY;
        private boolean dragging;
        private boolean crossed;

        SwipeCardHost(MainActivity ctx, View cardView, DownloadItem item) {
            super(ctx);
            this.card = cardView;
            this.item = item;
            this.touchSlop = android.view.ViewConfiguration.get(ctx).getScaledTouchSlop();
            this.thresholdPx = ctx.dp(88);
            this.maxDragPx = ctx.dp(132);

            float radius = ctx.dp(16);
            int accent = AccentTheme.getAccent(ctx);
            int accentBg = (0x26 << 24) | (accent & 0x00FFFFFF);
            int accentStroke = (0x66 << 24) | (accent & 0x00FFFFFF);

            leftReveal = buildSwipeBadge(
                    ctx,
                    item.isAudio ? R.drawable.ic_share : (item.isImage ? R.drawable.ic_image : R.drawable.ic_video),
                    item.isAudio ? "Share" : "Studio",
                    accent,
                    accentBg,
                    accentStroke,
                    radius,
                    Gravity.START | Gravity.CENTER_VERTICAL
            );
            leftReveal.setAlpha(0f);
            addView(leftReveal, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            rightReveal = buildSwipeBadge(
                    ctx,
                    R.drawable.ic_trash,
                    "Delete",
                    0xFFFB7185,
                    0x2A7F1D1D,
                    0x66F87171,
                    radius,
                    Gravity.END | Gravity.CENTER_VERTICAL
            );
            rightReveal.setAlpha(0f);
            addView(rightReveal, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            addView(card, clp);
        }

        private View buildSwipeBadge(MainActivity ctx, int iconRes, String label, int tint,
                                     int bgColor, int strokeColor, float radius, int grav) {
            LinearLayout box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(grav);
            box.setPadding(ctx.dp(20), 0, ctx.dp(20), 0);
            android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
            gd.setCornerRadius(radius);
            gd.setColor(bgColor);
            gd.setStroke(Math.max(1, ctx.dp(1)), strokeColor);
            box.setBackground(gd);

            ImageView iv = new ImageView(ctx);
            iv.setImageResource(iconRes);
            iv.setColorFilter(tint);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ctx.dp(18), ctx.dp(18));

            TextView tv = new TextView(ctx);
            tv.setText(label);
            tv.setTextColor(tint);
            tv.setTextSize(12.5f);
            tv.setTypeface(null, android.graphics.Typeface.BOLD);

            if ((grav & Gravity.END) == Gravity.END) {
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.setMarginEnd(ctx.dp(8));
                box.addView(tv, tlp);
                box.addView(iv, ilp);
            } else {
                ilp.setMarginEnd(ctx.dp(8));
                box.addView(iv, ilp);
                box.addView(tv);
            }
            return box;
        }

        @Override
        public boolean onInterceptTouchEvent(android.view.MotionEvent ev) {
            if (multiSelectMode) return false;
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    downX = ev.getRawX();
                    downY = ev.getRawY();
                    dragging = false;
                    crossed = false;
                    card.animate().cancel();
                    break;
                case android.view.MotionEvent.ACTION_MOVE:
                    float dx = ev.getRawX() - downX;
                    float dy = ev.getRawY() - downY;
                    if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.45f) {
                        dragging = true;
                        android.view.ViewParent p = getParent();
                        if (p != null) p.requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    break;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(android.view.MotionEvent ev) {
            if (multiSelectMode) return false;
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_MOVE: {
                    float rawDx = ev.getRawX() - downX;
                    if (!dragging) {
                        float dy = ev.getRawY() - downY;
                        if (Math.abs(rawDx) > touchSlop && Math.abs(rawDx) > Math.abs(dy) * 1.45f) {
                            dragging = true;
                            android.view.ViewParent p = getParent();
                            if (p != null) p.requestDisallowInterceptTouchEvent(true);
                        } else {
                            return true;
                        }
                    }
                    float damped = Math.max(-maxDragPx, Math.min(maxDragPx, rawDx * 0.80f));
                    card.setTranslationX(damped);
                    float prog = Math.min(1f, Math.abs(damped) / thresholdPx);
                    if (damped > 0f) {
                        leftReveal.setAlpha(0.25f + 0.75f * prog);
                        rightReveal.setAlpha(0f);
                    } else if (damped < 0f) {
                        rightReveal.setAlpha(0.25f + 0.75f * prog);
                        leftReveal.setAlpha(0f);
                    } else {
                        leftReveal.setAlpha(0f);
                        rightReveal.setAlpha(0f);
                    }
                    boolean nowCrossed = Math.abs(damped) >= thresholdPx;
                    if (nowCrossed && !crossed) {
                        UiFeedback.snap(card);
                    }
                    crossed = nowCrossed;
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL: {
                    float finalDx = card.getTranslationX();
                    boolean trigger = dragging && ev.getActionMasked() == android.view.MotionEvent.ACTION_UP
                            && Math.abs(finalDx) >= thresholdPx;
                    dragging = false;
                    crossed = false;
                    long dur = AppSettings.isLiteMode(getContext()) ? 85L : 220L;
                    card.animate()
                            .translationX(0f)
                            .setDuration(dur)
                            .setInterpolator(new DecelerateInterpolator(2.2f))
                            .start();
                    leftReveal.animate().alpha(0f).setDuration(dur).start();
                    rightReveal.animate().alpha(0f).setDuration(dur).start();
                    if (trigger) {
                        if (finalDx > 0f) {
                            handleSwipeRightAction(item);
                        } else {
                            confirmDelete(item, card);
                        }
                    }
                    return true;
                }
            }
            return super.onTouchEvent(ev);
        }
    }

    private void bindItemThumb(ImageView icon, ImageView ivThumb, View scrim, View playOverlay, Bitmap bmp, boolean fade, boolean showPlayDot) {
        icon.setVisibility(View.GONE);
        ivThumb.setImageBitmap(bmp);
        ivThumb.setVisibility(View.VISIBLE);
        scrim.setVisibility(showPlayDot ? View.VISIBLE : View.GONE);
        playOverlay.setVisibility(showPlayDot ? View.VISIBLE : View.GONE);
        if (fade) {
            ivThumb.setAlpha(0f);
            ivThumb.animate().alpha(1f).setDuration(220).start();
        } else {
            ivThumb.setAlpha(1f);
        }
    }

    private void extractAndBindThumbAsync(int renderId, DownloadItem item, ImageView icon, ImageView ivThumb,
                                          View scrim, View playOverlay, TextView tvDuration) {
        ioPool.execute(() -> {
            ThumbCache.LoadedMeta loaded = ThumbCache.loadOrExtract(getApplicationContext(), item);
            if ((loaded.thumbPath != null && !loaded.thumbPath.isEmpty()) || loaded.durationSeconds > 0) {
                HistoryStore.updateMeta(getApplicationContext(), item.id, loaded.thumbPath, loaded.durationSeconds);
                if (loaded.thumbPath != null) item.thumbPath = loaded.thumbPath;
                if (loaded.durationSeconds > 0) item.durationSeconds = loaded.durationSeconds;
            }
            mainHandler.post(() -> {
                if (libraryRenderSeq.get() != renderId) return;
                if (!item.isAudio && loaded.bitmap != null && !loaded.bitmap.isRecycled()) {
                    bindItemThumb(icon, ivThumb, scrim, playOverlay, loaded.bitmap, true, !item.isImage);
                }
                if (!item.isImage && loaded.durationSeconds > 0) {
                    tvDuration.setText(UrlUtils.formatDuration(loaded.durationSeconds));
                    tvDuration.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private void showItemOptions(DownloadItem item, View row) {
        String openVerb = item.isImage ? "View" : item.isAudio ? "Listen" : "Play";
        boolean hasUrl = item.sourceUrl != null && !item.sourceUrl.trim().isEmpty();
        List<String> opts = new ArrayList<>();
        opts.add(openVerb);
        if (!item.isAudio && !item.isImage) {
            opts.add("Edit in Studio");
            opts.add("Extract MP3");
            opts.add("Compress Video");
            opts.add("Make GIF");
        }
        if (!item.isImage) {
            opts.add("Open with another app");
        }
        opts.add("Share");
        if (hasUrl) {
            opts.add("Re-grab (Pick Quality)");
            opts.add("Copy original link");
        }
        opts.add("Details");
        opts.add("Delete");
        String[] options = opts.toArray(new String[0]);

        new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle(item.title)
                .setItems(options, (d, which) -> {
                    String chosen = options[which];
                    if ("Play".equals(chosen) || "Listen".equals(chosen) || "View".equals(chosen)) {
                        openItem(item);
                    } else if ("Edit in Studio".equals(chosen)) {
                        Intent ed = new Intent(this, VideoEditorActivity.class);
                        ed.putExtra(VideoEditorActivity.EXTRA_URI, item.contentUri);
                        ed.putExtra(VideoEditorActivity.EXTRA_TITLE, item.title);
                        ed.putExtra(VideoEditorActivity.EXTRA_LOCAL_PATH, item.localPath);
                        ed.putExtra(VideoEditorActivity.EXTRA_THUMB_PATH, item.thumbPath);
                        ed.putExtra(VideoEditorActivity.EXTRA_ITEM_ID, item.id);
                        openVideoEditorModal(ed);
                    } else if ("Extract MP3".equals(chosen)) {
                        runMediaConvert(item, MediaConverter.Mode.EXTRACT_MP3);
                    } else if ("Compress Video".equals(chosen)) {
                        runMediaConvert(item, MediaConverter.Mode.COMPRESS_VIDEO);
                    } else if ("Make GIF".equals(chosen)) {
                        runMediaConvert(item, MediaConverter.Mode.MAKE_GIF);
                    } else if ("Open with another app".equals(chosen)) {
                        openExternally(item);
                    } else if ("Share".equals(chosen)) {
                        shareItem(item);
                    } else if ("Re-grab (Pick Quality)".equals(chosen)) {
                        regrabUrl(item.sourceUrl);
                    } else if ("Copy original link".equals(chosen)) {
                        copyTextToClipboard("Video link", item.sourceUrl);
                        toast("Link copied");
                    } else if ("Details".equals(chosen)) {
                        showItemDetails(item);
                    } else if ("Delete".equals(chosen)) {
                        confirmDelete(item, row);
                    }
                })
                .show();
    }

    private void runMediaConvert(DownloadItem item, MediaConverter.Mode mode) {
        String label = mode == MediaConverter.Mode.EXTRACT_MP3
                ? "Extracting MP3 (" + AppSettings.getMp3Bitrate(this) + " kbps)…"
                : mode == MediaConverter.Mode.COMPRESS_VIDEO
                ? "Compressing video to 720p…"
                : "Creating 10s GIF…";

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(22), dp(20), dp(22), dp(14));
        ProgressBar pb = new ProgressBar(this);
        pb.setIndeterminate(true);
        pb.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.accent_white)));
        box.addView(pb, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView msg = new TextView(this);
        msg.setText(label);
        msg.setTextColor(getColor(R.color.text_primary));
        msg.setTextSize(13.5f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.setMarginStart(dp(14));
        box.addView(msg, mlp);

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle("Converting offline")
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("Cancel", (d, w) -> MediaConverter.cancelActive())
                .create();
        dialog.show();

        ioPool.execute(() -> {
            try {
                DownloadItem created = MediaConverter.convert(getApplicationContext(), item, mode);
                mainHandler.post(() -> {
                    if (dialog.isShowing()) dialog.dismiss();
                    refreshDownloadsList(true);
                    toast("Saved: " + created.fileName);
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    if (dialog.isShowing()) dialog.dismiss();
                    toast(t.getMessage() != null ? t.getMessage() : "Conversion cancelled or failed");
                });
            }
        });
    }

    private void showItemDetails(DownloadItem item) {
        final boolean isVideo = !item.isAudio && !item.isImage;
        final AlertDialog dialog = new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle("Details")
                .setMessage(buildDetailsText(item, isVideo ? "Checking…" : null, null, null))
                .setPositiveButton("Close", null)
                .setNeutralButton(item.isImage ? "View" : item.isAudio ? "Listen" : "Play", (d, w) -> openItem(item))
                .create();
        dialog.show();

        if (!isVideo) return;
        ioPool.execute(() -> {
            double fps = 0.0;
            int w = 0, h = 0;
            String codec = "";
            // Fast lane: native MediaExtractor (~5ms)
            MediaExtractor ex = new MediaExtractor();
            try {
                if (item.contentUri != null && !item.contentUri.isEmpty()) {
                    ex.setDataSource(this, Uri.parse(item.contentUri), null);
                } else if (item.localPath != null && new java.io.File(item.localPath).exists()) {
                    ex.setDataSource(item.localPath);
                }
                for (int i = 0; i < ex.getTrackCount(); i++) {
                    MediaFormat mf = ex.getTrackFormat(i);
                    String mime = mf.getString(MediaFormat.KEY_MIME);
                    if (mime != null && mime.startsWith("video/")) {
                        if (mf.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            fps = mf.getInteger(MediaFormat.KEY_FRAME_RATE);
                        }
                        if (mf.containsKey(MediaFormat.KEY_WIDTH)) w = mf.getInteger(MediaFormat.KEY_WIDTH);
                        if (mf.containsKey(MediaFormat.KEY_HEIGHT)) h = mf.getInteger(MediaFormat.KEY_HEIGHT);
                        codec = mime.substring(mime.indexOf('/') + 1).toUpperCase(Locale.US);
                        if ("AVC".equals(codec)) codec = "H264";
                        else if ("HEVC".equals(codec)) codec = "H265";
                        break;
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                try {
                    ex.release();
                } catch (Throwable ignored) {
                }
            }

            // Exact fractional fallback via FFprobe (handles 29.97 / 59.94 / MKV / WebM accurately)
            if (fps <= 0.5) {
                try {
                    VideoStudioEngine.VideoSpecs base = new VideoStudioEngine.VideoSpecs();
                    base.contentUri = item.contentUri;
                    base.localPath = item.localPath;
                    base.displayName = item.title;
                    VideoStudioEngine.VideoSpecs p = VideoStudioEngine.probeVideo(getApplicationContext(), base);
                    if (p.fps > 0.5) fps = p.fps;
                    if (w <= 0 && p.width > 0) w = p.width;
                    if (h <= 0 && p.height > 0) h = p.height;
                    if (codec.isEmpty() && p.codec != null) codec = p.codec;
                } catch (Throwable ignored) {
                }
            }

            final String fpsStr = fps > 0.5 ? VideoStudioEngine.formatFps(fps) : "Unavailable";
            final String resStr = (w > 0 && h > 0) ? (w + " × " + h) : null;
            final String codecStr = !codec.isEmpty() ? codec : null;
            mainHandler.post(() -> {
                if (dialog.isShowing()) {
                    dialog.setMessage(buildDetailsText(item, fpsStr, resStr, codecStr));
                }
            });
        });
    }

    private String buildDetailsText(DownloadItem item, String fpsText, String resText, String codecText) {
        StringBuilder sb = new StringBuilder();
        sb.append("Platform: ").append(item.platform != null && !item.platform.isEmpty() ? item.platform : "Unknown").append("\n");
        sb.append("Format: ").append(item.formatLabel != null && !item.formatLabel.isEmpty() ? item.formatLabel : "MP4").append("\n");
        if (fpsText != null && !fpsText.isEmpty()) {
            sb.append("Frame rate: ").append(fpsText).append("\n");
        }
        if (resText != null && !resText.isEmpty()) {
            sb.append("Resolution: ").append(resText).append("\n");
        }
        if (codecText != null && !codecText.isEmpty()) {
            sb.append("Codec: ").append(codecText).append("\n");
        }
        if (item.sizeBytes > 0) sb.append("Size: ").append(UrlUtils.formatBytes(item.sizeBytes)).append("\n");
        if (!item.isImage && item.durationSeconds > 0) sb.append("Duration: ").append(UrlUtils.formatDuration(item.durationSeconds)).append("\n");
        if (item.fileName != null && !item.fileName.isEmpty()) sb.append("File: ").append(item.fileName).append("\n");
        if (item.localPath != null && !item.localPath.isEmpty()) {
            sb.append("Saved in: ").append(item.localPath);
        }
        return sb.toString();
    }

    private void copyTextToClipboard(String label, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(label, text));
            }
        } catch (Exception ignored) {
        }
    }

    private void openItem(DownloadItem item) {
        openItem(item, null);
    }

    private void openItem(DownloadItem item, View anchor) {
        if (item.isImage) {
            openExternally(item);
            return;
        }
        try {
            if (anchor != null) {
                anchor.animate().cancel();
                anchor.animate()
                        .scaleX(1.04f).scaleY(1.04f)
                        .setDuration(110)
                        .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f))
                        .withEndAction(() -> anchor.animate().scaleX(1f).scaleY(1f).setDuration(140).start())
                        .start();
            }
            if (mainSnowBg != null) mainSnowBg.saveSkyState();
            Intent player = new Intent(this, MediaPlayerActivity.class);
            player.putExtra(MediaPlayerActivity.EXTRA_URI, item.contentUri);
            player.putExtra(MediaPlayerActivity.EXTRA_TITLE, item.title);
            player.putExtra(MediaPlayerActivity.EXTRA_MIME, item.mimeType);
            player.putExtra(MediaPlayerActivity.EXTRA_FORMAT, item.formatLabel);
            player.putExtra(MediaPlayerActivity.EXTRA_PLATFORM, item.platform);
            player.putExtra(MediaPlayerActivity.EXTRA_IS_AUDIO, item.isAudio);
            player.putExtra(MediaPlayerActivity.EXTRA_THUMB_PATH, item.thumbPath);
            startActivity(player);
            if (Build.VERSION.SDK_INT < 34) {
                overridePendingTransition(R.anim.player_enter, R.anim.main_recede_player);
            }
        } catch (Exception e) {
            openExternally(item);
        }
    }

    private void openExternally(DownloadItem item) {
        try {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(Uri.parse(item.contentUri), item.mimeType);
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(view, item.isImage ? "Open with" : "Play with"));
        } catch (Exception e) {
            toast("No app found to open this file");
        }
    }

    private void shareItem(DownloadItem item) {
        try {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType(item.mimeType);
            share.putExtra(Intent.EXTRA_STREAM, Uri.parse(item.contentUri));
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "Share video"));
        } catch (Exception e) {
            toast("Unable to share this file");
        }
    }

    private void confirmDelete(DownloadItem item, View row) {
        new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle("Delete file?")
                .setMessage("Remove \"" + item.title + "\" from your phone?")
                .setPositiveButton("Delete", (d, w) -> {
                    View target = (row != null && row.getParent() != downloadsContainer
                            && row.getParent() instanceof View
                            && ((View) row.getParent()).getParent() == downloadsContainer)
                            ? (View) row.getParent() : row;
                    if (target != null && target.getParent() == downloadsContainer && target.getHeight() > 0) {
                        animateDeleteRow(item, target);
                    } else {
                        finishDeleteItem(item);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void animateDeleteRow(DownloadItem item, View row) {
        row.setClickable(false);
        row.setEnabled(false);
        row.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        float shiftX = Math.max(dp(56), row.getWidth() * 0.28f);
        if (mainSnowBg != null && AppSettings.isSnowEnabled(this)) {
            mainSnowBg.addBreezeImpulse(36f, 0f);
        }

        row.animate()
                .translationX(shiftX)
                .scaleX(0.94f)
                .scaleY(0.94f)
                .alpha(0f)
                .setDuration(240)
                .setInterpolator(new PathInterpolator(0.4f, 0f, 0.2f, 1f))
                .start();

        final int startH = row.getHeight();
        final ViewGroup.LayoutParams rawLp = row.getLayoutParams();
        final ViewGroup.MarginLayoutParams mlp = (rawLp instanceof ViewGroup.MarginLayoutParams)
                ? (ViewGroup.MarginLayoutParams) rawLp : null;
        final int startBottom = mlp != null ? mlp.bottomMargin : 0;

        ValueAnimator collapse = ValueAnimator.ofFloat(1f, 0f);
        collapse.setStartDelay(55);
        collapse.setDuration(235);
        collapse.setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f));
        collapse.addUpdateListener(anim -> {
            float frac = (Float) anim.getAnimatedValue();
            if (rawLp != null) {
                rawLp.height = Math.round(startH * frac);
                if (mlp != null) mlp.bottomMargin = Math.round(startBottom * frac);
                row.setLayoutParams(rawLp);
            }
        });
        collapse.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                row.setLayerType(View.LAYER_TYPE_NONE, null);
                finishDeleteItem(item);
            }
        });
        collapse.start();
    }

    private void finishDeleteItem(DownloadItem item) {
        MediaSaver.deleteSavedItem(this, item);
        ThumbCache.evict(item.id);
        HistoryStore.removeById(this, item.id);
        animateLayoutChange();
        refreshDownloadsList(false);
        toast("Deleted");
    }

    private void applyAccentTheme() {
        boolean isDef = AccentTheme.isDefault(this);
        android.content.res.ColorStateList csl = isDef ? null : android.content.res.ColorStateList.valueOf(AccentTheme.getAccent(this));
        int ink = AccentTheme.getInk(this);
        if (modeActivePill != null) modeActivePill.setBackgroundTintList(csl);
        if (studioSubActivePill != null) studioSubActivePill.setBackgroundTintList(csl);
        if (btnDownload != null) btnDownload.setBackgroundTintList(csl);
        if (tvDownloadBtn != null) tvDownloadBtn.setTextColor(ink);
        if (emptyPulseRing != null) emptyPulseRing.refreshTheme();
        refreshBookmarkPillUi();
    }

    private void refreshBookmarkPillUi() {
        if (btnBookmarkLink == null) return;
        String url = cleanInputUrl();
        boolean saved = url != null && LinkVaultStore.isBookmarked(this, url);
        btnBookmarkLink.setText(saved ? "Saved ✓" : "Save Later");
        AccentTheme.styleChip(btnBookmarkLink, saved, this);
    }

    private void toggleBookmarkCurrentUrl() {
        String url = cleanInputUrl();
        if (url == null) {
            toast("Paste a link first");
            return;
        }
        if (LinkVaultStore.isBookmarked(this, url)) {
            LinkVaultStore.removeBookmark(this, url);
            UiFeedback.tap(btnBookmarkLink);
            toast("Removed from Watch Later");
        } else {
            String title = resolvedPreviewTitle != null && !resolvedPreviewTitle.trim().isEmpty()
                    ? resolvedPreviewTitle : url;
            LinkVaultStore.addBookmark(this, url, title, UrlUtils.detectPlatform(url));
            UiFeedback.snap(btnBookmarkLink);
            toast("Saved to Watch Later");
        }
        refreshBookmarkPillUi();
    }

    private void regrabUrl(String url) {
        if (url == null || url.trim().isEmpty()) return;
        String clean = url.trim();
        switchMainTab(0, true);
        if (etUrl != null) {
            etUrl.setText(clean);
            etUrl.setSelection(clean.length());
        }
        LinkVaultStore.recordHistory(this, clean, "", UrlUtils.detectPlatform(clean));
        updatePlaylistBanner(clean);
        refreshBookmarkPillUi();
        if (UrlUtils.isPurePlaylistUrl(clean)) {
            Intent pl = new Intent(this, PlaylistActivity.class);
            pl.putExtra(PlaylistActivity.EXTRA_URL, clean);
            startActivity(pl);
        } else {
            fetchPreviewForUrl(clean);
        }
    }

    private void showSavedLinksDialog() {
        final int[] tab = new int[]{0}; // 0 = Watch Later, 1 = Link History
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_update_dialog);
        root.setPadding(dp(16), dp(16), dp(16), dp(14));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("Later & Link History");
        title.setTextColor(getColor(R.color.text_primary));
        title.setTextSize(16f);
        title.setTypeface(null, Typeface.BOLD);
        hdr.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView btnClear = new TextView(this);
        btnClear.setText("Clear");
        btnClear.setTextColor(getColor(R.color.status_danger));
        btnClear.setTextSize(12f);
        btnClear.setTypeface(null, Typeface.BOLD);
        btnClear.setPadding(dp(10), dp(4), dp(4), dp(4));
        hdr.addView(btnClear);
        root.addView(hdr);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tabLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
        tabLp.topMargin = dp(12);
        tabLp.bottomMargin = dp(10);
        tabs.setLayoutParams(tabLp);
        TextView tLater = new TextView(this);
        tLater.setText("Watch Later");
        tLater.setGravity(Gravity.CENTER);
        tLater.setTextSize(12f);
        tLater.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tlLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        tlLp.setMarginEnd(dp(6));
        tabs.addView(tLater, tlLp);
        TextView tHist = new TextView(this);
        tHist.setText("Past Links");
        tHist.setGravity(Gravity.CENTER);
        tHist.setTextSize(12f);
        tHist.setTypeface(null, Typeface.BOLD);
        tabs.addView(tHist, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        root.addView(tabs);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        int maxH = Math.min(dp(340), Math.round(getResources().getDisplayMetrics().heightPixels * 0.45f));
        LinearLayout listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));

        AlertDialog dlg = new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setView(root)
                .setNegativeButton("Close", null)
                .create();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            AccentTheme.styleChip(tLater, tab[0] == 0, this);
            AccentTheme.styleChip(tHist, tab[0] == 1, this);
            listBox.removeAllViews();
            List<LinkVaultStore.Entry> entries = tab[0] == 0
                    ? LinkVaultStore.loadBookmarks(this)
                    : LinkVaultStore.loadHistory(this);
            btnClear.setVisibility(entries.isEmpty() ? View.GONE : View.VISIBLE);
            if (entries.isEmpty()) {
                TextView empty = new TextView(this);
                empty.setText(tab[0] == 0
                        ? "No Watch-Later links saved yet.\nTap \"Save Later\" after scanning any link."
                        : "Downloaded links appear here so you can re-grab them anytime.");
                empty.setTextColor(getColor(R.color.text_muted));
                empty.setTextSize(12f);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(dp(16), dp(36), dp(16), dp(36));
                listBox.addView(empty);
                return;
            }
            for (LinkVaultStore.Entry e : entries) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundResource(R.drawable.bg_changelog_row);
                row.setPadding(dp(12), dp(9), dp(8), dp(9));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = dp(6);
                row.setLayoutParams(rlp);

                LinearLayout info = new LinearLayout(this);
                info.setOrientation(LinearLayout.VERTICAL);
                TextView tvT = new TextView(this);
                tvT.setText(e.title);
                tvT.setTextColor(getColor(R.color.text_primary));
                tvT.setTextSize(12.5f);
                tvT.setTypeface(null, Typeface.BOLD);
                tvT.setMaxLines(1);
                tvT.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(tvT);

                TextView tvM = new TextView(this);
                String rel = e.timestamp > 0 ? (" · " + DateUtils.getRelativeTimeSpanString(e.timestamp)) : "";
                tvM.setText(e.platform + rel);
                tvM.setTextColor(getColor(R.color.text_muted));
                tvM.setTextSize(10.5f);
                info.addView(tvM);
                row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                ImageView rm = new ImageView(this);
                rm.setImageResource(R.drawable.ic_close);
                rm.setColorFilter(getColor(R.color.accent_steel));
                rm.setPadding(dp(7), dp(7), dp(7), dp(7));
                rm.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
                rm.setOnClickListener(v -> {
                    if (tab[0] == 0) LinkVaultStore.removeBookmark(this, e.url);
                    else LinkVaultStore.removeHistory(this, e.url);
                    UiFeedback.tap(v);
                    renderRef[0].run();
                    refreshBookmarkPillUi();
                });
                row.addView(rm);

                row.setOnClickListener(v -> {
                    UiFeedback.snap(v);
                    dlg.dismiss();
                    regrabUrl(e.url);
                });
                listBox.addView(row);
            }
        };

        tLater.setOnClickListener(v -> { tab[0] = 0; UiFeedback.tap(v); renderRef[0].run(); });
        tHist.setOnClickListener(v -> { tab[0] = 1; UiFeedback.tap(v); renderRef[0].run(); });
        btnClear.setOnClickListener(v -> {
            if (tab[0] == 0) LinkVaultStore.clearBookmarks(this);
            else LinkVaultStore.clearHistory(this);
            renderRef[0].run();
            refreshBookmarkPillUi();
        });

        renderRef[0].run();
        dlg.show();
    }

    private void enterMultiSelect(DownloadItem firstItem) {
        UiFeedback.snap(downloadsContainer);
        multiSelectMode = true;
        selectedItemIds.clear();
        if (firstItem != null && firstItem.id != null) {
            selectedItemIds.add(firstItem.id);
        }
        animateLayoutChange();
        refreshDownloadsList(false);
    }

    private void exitMultiSelect() {
        multiSelectMode = false;
        selectedItemIds.clear();
        animateLayoutChange();
        refreshDownloadsList(false);
    }

    private void toggleSelectItem(DownloadItem item, View row, ImageView ivCheck) {
        if (item == null || item.id == null) return;
        UiFeedback.tap(row);
        boolean nowSel;
        if (selectedItemIds.contains(item.id)) {
            selectedItemIds.remove(item.id);
            nowSel = false;
        } else {
            selectedItemIds.add(item.id);
            nowSel = true;
        }
        row.setBackgroundResource(nowSel ? R.drawable.bg_lib_card_selected : R.drawable.bg_lib_card);
        if (ivCheck != null) {
            ivCheck.setBackgroundResource(nowSel ? R.drawable.bg_select_check_on : R.drawable.bg_select_check_off);
            ivCheck.setColorFilter(nowSel ? 0xFF000000 : 0x00000000);
        }
        updateBulkBarUi();
    }

    private void toggleSelectAllVisible() {
        boolean allVisibleSelected = !lastRenderedLibraryItems.isEmpty();
        for (DownloadItem it : lastRenderedLibraryItems) {
            if (!selectedItemIds.contains(it.id)) {
                allVisibleSelected = false;
                break;
            }
        }
        if (allVisibleSelected) {
            selectedItemIds.clear();
        } else {
            for (DownloadItem it : lastRenderedLibraryItems) {
                selectedItemIds.add(it.id);
            }
        }
        refreshDownloadsList(false);
    }

    private void updateBulkBarUi() {
        if (bulkActionBar == null) return;
        bulkActionBar.setVisibility(multiSelectMode ? View.VISIBLE : View.GONE);
        int n = selectedItemIds.size();
        if (tvBulkCount != null) tvBulkCount.setText(n + " selected");
        if (btnBulkShare != null) btnBulkShare.setAlpha(n > 0 ? 1f : 0.4f);
        if (btnBulkDelete != null) btnBulkDelete.setAlpha(n > 0 ? 1f : 0.4f);
        if (btnBulkAll instanceof TextView) {
            boolean allSel = !lastRenderedLibraryItems.isEmpty();
            for (DownloadItem it : lastRenderedLibraryItems) {
                if (!selectedItemIds.contains(it.id)) {
                    allSel = false;
                    break;
                }
            }
            ((TextView) btnBulkAll).setText(allSel ? "None" : "All");
        }
    }

    private List<DownloadItem> getSelectedItems() {
        List<DownloadItem> all = HistoryStore.loadAll(this);
        List<DownloadItem> out = new ArrayList<>();
        for (DownloadItem it : all) {
            if (selectedItemIds.contains(it.id)) out.add(it);
        }
        return out;
    }

    private void shareSelectedItems() {
        List<DownloadItem> sel = getSelectedItems();
        if (sel.isEmpty()) {
            toast("Select at least one file");
            return;
        }
        if (sel.size() == 1) {
            shareItem(sel.get(0));
            return;
        }
        try {
            ArrayList<Uri> uris = new ArrayList<>();
            for (DownloadItem it : sel) {
                if (it.contentUri != null) uris.add(Uri.parse(it.contentUri));
            }
            Intent share = new Intent(Intent.ACTION_SEND_MULTIPLE);
            share.setType("*/*");
            share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "Share " + uris.size() + " files"));
        } catch (Exception e) {
            toast("Unable to share selected files");
        }
    }

    private void confirmDeleteSelected() {
        List<DownloadItem> sel = getSelectedItems();
        if (sel.isEmpty()) {
            toast("Select at least one file");
            return;
        }
        new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle("Delete " + sel.size() + (sel.size() == 1 ? " file?" : " files?"))
                .setMessage("This removes the selected files permanently from your phone.")
                .setPositiveButton("Delete", (d, w) -> {
                    for (DownloadItem it : sel) {
                        MediaSaver.deleteSavedItem(this, it);
                        ThumbCache.evict(it.id);
                        HistoryStore.removeById(this, it.id);
                    }
                    multiSelectMode = false;
                    selectedItemIds.clear();
                    animateLayoutChange();
                    refreshDownloadsList(false);
                    toast("Deleted " + sel.size() + (sel.size() == 1 ? " file" : " files"));
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void animateProgressTo(int targetPct) {
        if (activeProgressBar == null) return;
        int scaled = Math.max(0, Math.min(1000, targetPct * 10));
        if (progressAnim != null) progressAnim.cancel();
        progressAnim = ObjectAnimator.ofInt(activeProgressBar, "progress", activeProgressBar.getProgress(), scaled);
        progressAnim.setDuration(240);
        progressAnim.setInterpolator(new DecelerateInterpolator());
        progressAnim.start();
    }

    @Override
    public void onQueueChanged(List<DownloadService.QueueJob> snapshot) {
        updateDownloadButtonState();
        if (snapshot == null || snapshot.isEmpty()) {
            lastQueueSignature = "";
            activeJobViewId = null;
            activeTitleTv = activeStageTv = activeStatsTv = null;
            activeProgressBar = null;
            if (queueCard.getVisibility() == View.VISIBLE) {
                animateLayoutChange();
                queueCard.setVisibility(View.GONE);
            }
            return;
        }

        if (queueCard.getVisibility() != View.VISIBLE) {
            animateLayoutChange();
            queueCard.setVisibility(View.VISIBLE);
        }

        int pendingCount = 0;
        int pausedCount = 0;
        int finishedCount = 0;
        StringBuilder sig = new StringBuilder();
        for (DownloadService.QueueJob j : snapshot) {
            sig.append(j.id).append(':').append(j.status.ordinal()).append(';');
            if (j.status == DownloadService.JobStatus.ACTIVE || j.status == DownloadService.JobStatus.QUEUED) {
                pendingCount++;
            } else if (j.status == DownloadService.JobStatus.PAUSED) {
                pausedCount++;
            } else {
                finishedCount++;
            }
        }

        tvQueueHeader.setText(pendingCount > 0
                ? ("QUEUE · " + pendingCount + " ACTIVE" + (pausedCount > 0 ? " · " + pausedCount + " PAUSED" : ""))
                : pausedCount > 0
                ? ("QUEUE · " + pausedCount + " PAUSED")
                : ("QUEUE · " + finishedCount + " ATTENTION"));
        btnCancelAllQueue.setVisibility(pendingCount > 1 ? View.VISIBLE : View.GONE);
        btnClearQueue.setVisibility(finishedCount > 0 ? View.VISIBLE : View.GONE);

        String newSig = sig.toString();
        if (newSig.equals(lastQueueSignature)) {
            // Fast in-place update for active progress bar with zero flicker
            for (DownloadService.QueueJob j : snapshot) {
                if (j.status == DownloadService.JobStatus.ACTIVE && j.id.equals(activeJobViewId) && activeProgressBar != null) {
                    activeTitleTv.setText(j.title);
                    activeStageTv.setText(j.stage);
                    activeStatsTv.setText(j.stats != null ? j.stats : "");
                    boolean ind = j.progress <= 0;
                    activeProgressBar.setIndeterminate(ind);
                    if (!ind) animateProgressTo(j.progress);
                    break;
                }
            }
            return;
        }

        lastQueueSignature = newSig;
        activeJobViewId = null;
        activeTitleTv = activeStageTv = activeStatsTv = null;
        activeProgressBar = null;
        queueContainer.removeAllViews();

        for (int i = 0; i < snapshot.size(); i++) {
            final DownloadService.QueueJob j = snapshot.get(i);
            View row = buildQueueRow(j);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i < snapshot.size() - 1) rlp.bottomMargin = dp(8);
            queueContainer.addView(row, rlp);
        }
    }

    private View buildQueueRow(DownloadService.QueueJob j) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_queue_row);
        card.setPadding(dp(13), dp(11), dp(13), dp(11));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tclp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textCol.setLayoutParams(tclp);

        TextView tvT = new TextView(this);
        tvT.setText(j.title != null && !j.title.isEmpty() ? j.title : "Download");
        tvT.setTextColor(getColor(R.color.text_primary));
        tvT.setTextSize(13f);
        tvT.setTypeface(null, Typeface.BOLD);
        tvT.setMaxLines(1);
        tvT.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(tvT);

        TextView tvSub = new TextView(this);
        tvSub.setMaxLines(j.status == DownloadService.JobStatus.FAILED ? 2 : 1);
        tvSub.setEllipsize(TextUtils.TruncateAt.END);
        tvSub.setTextSize(11f);
        if (j.status == DownloadService.JobStatus.FAILED) {
            tvSub.setText(j.error != null && !j.error.isEmpty() ? j.error : "Download failed");
            tvSub.setTextColor(getColor(R.color.status_danger));
        } else if (j.status == DownloadService.JobStatus.QUEUED) {
            tvSub.setText("Queued · " + (j.formatLabel != null ? j.formatLabel : ""));
            tvSub.setTextColor(getColor(R.color.text_muted));
        } else if (j.status == DownloadService.JobStatus.PAUSED) {
            tvSub.setText((j.stage != null && !j.stage.isEmpty() ? j.stage : "Paused") + " · " + (j.formatLabel != null ? j.formatLabel : ""));
            tvSub.setTextColor(getColor(R.color.accent_silver));
        } else if (j.status == DownloadService.JobStatus.DONE) {
            tvSub.setText("Saved · " + (j.formatLabel != null ? j.formatLabel : ""));
            tvSub.setTextColor(getColor(R.color.status_ok));
        } else if (j.status == DownloadService.JobStatus.CANCELLED) {
            tvSub.setText("Cancelled");
            tvSub.setTextColor(getColor(R.color.text_muted));
        } else {
            tvSub.setText(j.stage);
            tvSub.setTextColor(getColor(R.color.accent_silver));
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(2);
        textCol.addView(tvSub, slp);
        top.addView(textCol);

        final String jobId = j.id;
        if (j.status == DownloadService.JobStatus.ACTIVE || j.status == DownloadService.JobStatus.QUEUED) {
            TextView btnPause = makeMiniPill("Pause", R.drawable.bg_btn_secondary, R.color.text_primary);
            btnPause.setOnClickListener(v -> {
                DownloadService.pauseJob(this, jobId);
                if (j.status == DownloadService.JobStatus.ACTIVE) tvSub.setText("Pausing...");
            });
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(28));
            plp.setMarginStart(dp(8));
            top.addView(btnPause, plp);

            TextView btnCancel = makeMiniPill("Cancel", R.drawable.bg_btn_danger, R.color.status_danger);
            btnCancel.setOnClickListener(v -> {
                DownloadService.cancelJob(this, jobId);
                if (j.status == DownloadService.JobStatus.ACTIVE) tvSub.setText("Cancelling...");
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(28));
            blp.setMarginStart(dp(6));
            top.addView(btnCancel, blp);
        } else if (j.status == DownloadService.JobStatus.PAUSED) {
            TextView btnResume = makeMiniPill("Resume", R.drawable.bg_chip_active, R.color.chip_active_text);
            btnResume.setOnClickListener(v -> DownloadService.resumeJob(this, jobId));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(28));
            rlp.setMarginStart(dp(8));
            top.addView(btnResume, rlp);

            TextView btnX = makeMiniPill("×", R.drawable.bg_btn_secondary, R.color.text_secondary);
            btnX.setOnClickListener(v -> DownloadService.dismissJob(this, jobId));
            LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(dp(28), dp(28));
            xlp.setMarginStart(dp(6));
            top.addView(btnX, xlp);
        } else if (j.status == DownloadService.JobStatus.FAILED || j.status == DownloadService.JobStatus.CANCELLED) {
            TextView btnRetry = makeMiniPill("Retry", R.drawable.bg_chip_active, R.color.chip_active_text);
            btnRetry.setOnClickListener(v -> DownloadService.retryJob(this, jobId));
            LinearLayout.LayoutParams rbp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(28));
            rbp.setMarginStart(dp(8));
            top.addView(btnRetry, rbp);

            TextView btnX = makeMiniPill("×", R.drawable.bg_btn_secondary, R.color.text_secondary);
            btnX.setOnClickListener(v -> DownloadService.dismissJob(this, jobId));
            LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(dp(28), dp(28));
            xlp.setMarginStart(dp(6));
            top.addView(btnX, xlp);
        } else {
            TextView btnX = makeMiniPill("×", R.drawable.bg_btn_secondary, R.color.text_secondary);
            btnX.setOnClickListener(v -> DownloadService.dismissJob(this, jobId));
            LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(dp(28), dp(28));
            xlp.setMarginStart(dp(8));
            top.addView(btnX, xlp);
        }

        card.addView(top);

        if (j.status == DownloadService.JobStatus.ACTIVE || j.status == DownloadService.JobStatus.PAUSED) {
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(1000);
            pb.setProgress(Math.max(0, Math.min(1000, j.progress * 10)));
            pb.setIndeterminate(j.status == DownloadService.JobStatus.ACTIVE && j.progress <= 0);
            pb.setProgressDrawable(getDrawable(R.drawable.bg_progress));
            LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(5));
            pblp.topMargin = dp(10);
            card.addView(pb, pblp);

            if (j.status == DownloadService.JobStatus.ACTIVE) {
                TextView tvSt = new TextView(this);
                tvSt.setText(j.stats != null ? j.stats : "");
                tvSt.setTextColor(getColor(R.color.text_secondary));
                tvSt.setTextSize(10.5f);
                tvSt.setTypeface(Typeface.MONOSPACE);
                LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                stlp.topMargin = dp(6);
                card.addView(tvSt, stlp);

                activeJobViewId = j.id;
                activeTitleTv = tvT;
                activeStageTv = tvSub;
                activeStatsTv = tvSt;
                activeProgressBar = pb;
            }
        }

        return card;
    }

    private TextView makeMiniPill(String label, int bgRes, int textColorRes) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setBackgroundResource(bgRes);
        tv.setTextColor(getColor(textColorRes));
        tv.setTextSize(11f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setFocusable(true);
        int pad = "×".equals(label) ? 0 : dp(10);
        tv.setPadding(pad, 0, pad, 0);
        applyPressSpring(tv);
        return tv;
    }

    @Override
    public void onDownloadComplete(DownloadItem item) {
        UiFeedback.success(this);
        if (item != null && item.sourceUrl != null && !item.sourceUrl.trim().isEmpty()) {
            LinkVaultStore.recordHistory(this, item.sourceUrl, item.title, item.platform);
        }
        refreshDownloadsList(true);
        if (mainSnowBg != null && AppSettings.isSnowEnabled(this)) {
            mainSnowBg.triggerDownloadCompleteGlow();
        }
        toast("Saved: " + item.fileName);
    }

    @Override
    public void onDownloadFailed(DownloadService.QueueJob job, String error) {
        toast("Failed: " + (job != null && job.title != null ? job.title : "Download"));
    }

    @Override
    public void onDownloadCancelled(DownloadService.QueueJob job) {
        toast("Cancelled");
    }

    private void syncTabClickStates() {
        if (tabDownloader != null) {
            boolean dlActive = (activeMainTab == 0);
            tabDownloader.setClickable(!dlActive);
            tabDownloader.setEnabled(!dlActive);
            tabDownloader.setFocusable(!dlActive);
            tabDownloader.setSelected(dlActive);
        }
        if (tabStudio != null) {
            boolean stActive = (activeMainTab == 1);
            tabStudio.setClickable(!stActive);
            tabStudio.setEnabled(!stActive);
            tabStudio.setFocusable(!stActive);
            tabStudio.setSelected(stActive);
        }
        if (subTabVideo != null) {
            boolean vActive = (activeStudioSubTab == 0);
            subTabVideo.setClickable(!vActive);
            subTabVideo.setEnabled(!vActive);
            subTabVideo.setFocusable(!vActive);
            subTabVideo.setSelected(vActive);
        }
        if (subTabImage != null) {
            boolean iActive = (activeStudioSubTab == 1);
            subTabImage.setClickable(!iActive);
            subTabImage.setEnabled(!iActive);
            subTabImage.setFocusable(!iActive);
            subTabImage.setSelected(iActive);
        }
    }

    private void switchMainTab(int target, boolean animated) {
        if (target == activeMainTab) return;
        if (animated) UiFeedback.tap(modeSwitchBar);
        activeMainTab = target;
        syncTabClickStates();
        hideKeyboard();
        float end = target == 1 ? 1f : 0f;
        if (tabAnimator != null) {
            tabAnimator.cancel();
            tabAnimator = null;
        }
        if (!animated) {
            tabProgress = end;
            lastTabBreezeProgress = end;
            clearTabMotionBlur();
            applyTabProgress(end, 0f);
            return;
        }
        tabSwitchDir = end > tabProgress ? 1 : -1;
        lastTabBreezeProgress = tabProgress;
        downloaderScroll.setVisibility(View.VISIBLE);
        studioPickerScroll.setVisibility(View.VISIBLE);
        downloaderScroll.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        studioPickerScroll.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        modeActivePill.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        if (tabMotionStreak != null) tabMotionStreak.setVisibility(View.VISIBLE);

        tabAnimator = ValueAnimator.ofFloat(tabProgress, end);
        tabAnimator.setDuration(340);
        tabAnimator.setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f));
        tabAnimator.addUpdateListener(anim -> {
            tabProgress = (Float) anim.getAnimatedValue();
            float frac = anim.getAnimatedFraction();
            // Smooth velocity bell envelope: 0 at edges, peaks mid-glide for genuine directional motion blur
            float vel = (float) Math.sin(Math.PI * Math.max(0f, Math.min(1f, frac)));
            float deltaP = tabProgress - lastTabBreezeProgress;
            lastTabBreezeProgress = tabProgress;
            if (mainSnowBg != null && Math.abs(deltaP) > 0.0005f) {
                mainSnowBg.addBreezeImpulse(-deltaP * 1450f, 0f);
            }
            applyTabProgress(tabProgress, vel);
        });
        tabAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                tabAnimator = null;
                clearTabMotionBlur();
                downloaderScroll.setLayerType(View.LAYER_TYPE_NONE, null);
                studioPickerScroll.setLayerType(View.LAYER_TYPE_NONE, null);
                modeActivePill.setLayerType(View.LAYER_TYPE_NONE, null);
                tabProgress = end;
                applyTabProgress(end, 0f);
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                clearTabMotionBlur();
            }
        });
        tabAnimator.start();
    }

    private void clearTabMotionBlur() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (downloaderScroll != null) downloaderScroll.setRenderEffect(null);
            if (studioPickerScroll != null) studioPickerScroll.setRenderEffect(null);
        }
        if (tabMotionStreak != null) {
            tabMotionStreak.setAlpha(0f);
            tabMotionStreak.setVisibility(View.GONE);
        }
        if (modeActivePill != null) {
            modeActivePill.setScaleX(1f);
            modeActivePill.setScaleY(1f);
        }
    }

    private void applyTabProgress(float p) {
        applyTabProgress(p, 0f);
    }

    private void applyTabProgress(float p, float motionVel) {
        float d = getResources().getDisplayMetrics().density;
        float velClamped = Math.max(0f, Math.min(1f, motionVel));
        if (modeSwitchBar != null && modeActivePill != null) {
            int avail = modeSwitchBar.getWidth() - modeSwitchBar.getPaddingLeft() - modeSwitchBar.getPaddingRight();
            if (avail > 0) {
                int half = avail / 2;
                if (modeActivePill.getLayoutParams().width != half) {
                    ViewGroup.LayoutParams lp = modeActivePill.getLayoutParams();
                    lp.width = half;
                    modeActivePill.setLayoutParams(lp);
                }
                modeActivePill.setTranslationX(p * half);
                modeActivePill.setScaleX(1f + velClamped * 0.14f);
                modeActivePill.setScaleY(1f - velClamped * 0.04f);
            }
        }
        int ink = getColor(R.color.chip_active_text);
        int light = getColor(R.color.text_primary);
        int silver = getColor(R.color.accent_silver);
        int dlIconColor = (Integer) argbEval.evaluate(p, ink, silver);
        int dlTextColor = (Integer) argbEval.evaluate(p, ink, light);
        int stIconColor = (Integer) argbEval.evaluate(p, silver, ink);
        int stTextColor = (Integer) argbEval.evaluate(p, light, ink);
        if (ivTabDownloader != null) ivTabDownloader.setColorFilter(dlIconColor);
        if (tvTabDownloader != null) tvTabDownloader.setTextColor(dlTextColor);
        if (ivTabStudio != null) ivTabStudio.setColorFilter(stIconColor);
        if (tvTabStudio != null) tvTabStudio.setTextColor(stTextColor);

        int w = tabPagerFrame != null && tabPagerFrame.getWidth() > 0
                ? tabPagerFrame.getWidth()
                : getResources().getDisplayMetrics().widthPixels;
        float travel = w * 0.28f;

        // Real GPU Horizontal-Only Directional Motion Blur (Android 12+ RenderEffect)
        float rxPx = velClamped * 22f * d;
        boolean applyGpuBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && rxPx > 0.6f;
        RenderEffect hBlur = applyGpuBlur
                ? RenderEffect.createBlurEffect(rxPx, 0.5f, Shader.TileMode.CLAMP)
                : null;

        if (downloaderScroll != null) {
            downloaderScroll.setTranslationX(-p * travel);
            downloaderScroll.setAlpha(Math.max(0f, 1f - p * 1.15f));
            float ds = 1f - p * 0.025f;
            downloaderScroll.setScaleX(ds + velClamped * 0.03f);
            downloaderScroll.setScaleY(ds);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                downloaderScroll.setRenderEffect(p < 0.99f ? hBlur : null);
            }
            if (p >= 0.999f) downloaderScroll.setVisibility(View.GONE);
            else downloaderScroll.setVisibility(View.VISIBLE);
        }
        if (studioPickerScroll != null) {
            studioPickerScroll.setTranslationX((1f - p) * travel);
            studioPickerScroll.setAlpha(Math.max(0f, Math.min(1f, (p - 0.08f) / 0.92f)));
            float ss = 0.975f + p * 0.025f;
            studioPickerScroll.setScaleX(ss + velClamped * 0.03f);
            studioPickerScroll.setScaleY(ss);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                studioPickerScroll.setRenderEffect(p > 0.01f ? hBlur : null);
            }
            if (p <= 0.001f) studioPickerScroll.setVisibility(View.GONE);
            else studioPickerScroll.setVisibility(View.VISIBLE);
        }
        if (tabMotionStreak != null) {
            if (velClamped > 0.01f) {
                tabMotionStreak.setVisibility(View.VISIBLE);
                tabMotionStreak.setAlpha(velClamped * 0.55f);
                float streakSpan = w * 0.72f;
                float dirPos = tabSwitchDir > 0 ? (0.5f - p) : (p - 0.5f);
                tabMotionStreak.setTranslationX(dirPos * streakSpan);
                tabMotionStreak.setScaleX(1f + velClamped * 0.55f);
            } else {
                tabMotionStreak.setAlpha(0f);
                tabMotionStreak.setVisibility(View.GONE);
            }
        }
    }

    private void refreshStudioPicker() {
        refreshStudioPicker(HistoryStore.loadAll(this));
    }

    private void refreshStudioPicker(List<DownloadItem> allItems) {
        if (mainStudioLibraryList == null) return;
        mainStudioLibraryList.removeAllViews();
        List<DownloadItem> videos = new ArrayList<>();
        List<DownloadItem> images = new ArrayList<>();
        if (allItems != null) {
            for (DownloadItem it : allItems) {
                if (it.isImage) images.add(it);
                else if (!it.isAudio) videos.add(it);
            }
        }
        LayoutInflater inf = LayoutInflater.from(this);
        if (videos.isEmpty()) {
            tvMainStudioLibEmpty.setVisibility(View.VISIBLE);
        } else {
            tvMainStudioLibEmpty.setVisibility(View.GONE);
            for (DownloadItem it : videos) {
                View row = inf.inflate(R.layout.item_studio_video, mainStudioLibraryList, false);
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
                applyPressSpring(row);
                row.setOnClickListener(v -> {
                    Intent ed = new Intent(this, VideoEditorActivity.class);
                    ed.putExtra(VideoEditorActivity.EXTRA_URI, it.contentUri);
                    ed.putExtra(VideoEditorActivity.EXTRA_TITLE, it.title);
                    ed.putExtra(VideoEditorActivity.EXTRA_LOCAL_PATH, it.localPath);
                    ed.putExtra(VideoEditorActivity.EXTRA_THUMB_PATH, it.thumbPath);
                    ed.putExtra(VideoEditorActivity.EXTRA_ITEM_ID, it.id);
                    openVideoEditorModal(ed);
                });
                mainStudioLibraryList.addView(row);
            }
        }

        if (mainImageStudioList != null && tvMainImageStudioLibEmpty != null) {
            mainImageStudioList.removeAllViews();
            if (images.isEmpty()) {
                tvMainImageStudioLibEmpty.setVisibility(View.VISIBLE);
            } else {
                tvMainImageStudioLibEmpty.setVisibility(View.GONE);
                for (DownloadItem it : images) {
                    View row = inf.inflate(R.layout.item_studio_video, mainImageStudioList, false);
                    clipRounded(row.findViewById(R.id.stThumbWrap), 9f);
                    ImageView ivThumb = row.findViewById(R.id.ivStThumb);
                    ImageView ivPh = row.findViewById(R.id.ivStPlaceholder);
                    ivPh.setImageResource(R.drawable.ic_image);
                    TextView tvDur = row.findViewById(R.id.tvStDuration);
                    tvDur.setVisibility(View.GONE);
                    TextView tvT = row.findViewById(R.id.tvStTitle);
                    TextView tvM = row.findViewById(R.id.tvStMeta);

                    tvT.setText(it.title != null && !it.title.isEmpty() ? it.title : "Saved image");
                    StringBuilder m = new StringBuilder();
                    if (it.formatLabel != null && !it.formatLabel.isEmpty()) m.append(it.formatLabel);
                    if (it.sizeBytes > 0) {
                        if (m.length() > 0) m.append(" · ");
                        m.append(UrlUtils.formatBytes(it.sizeBytes));
                    }
                    tvM.setText(m.length() > 0 ? m.toString() : "Image");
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
                    applyPressSpring(row);
                    row.setOnClickListener(v -> {
                        Intent ed = new Intent(this, ImageEditorActivity.class);
                        ed.putExtra(ImageEditorActivity.EXTRA_URI, it.contentUri);
                        ed.putExtra(ImageEditorActivity.EXTRA_LOCAL_PATH, it.localPath);
                        ed.putExtra(ImageEditorActivity.EXTRA_TITLE, it.title);
                        openImageEditorModal(ed);
                    });
                    mainImageStudioList.addView(row);
                }
            }
        }
    }

    private void switchStudioSubTab(int target, boolean animated) {
        if (target == activeStudioSubTab) return;
        if (animated) UiFeedback.tap(studioSubSwitchBar);
        activeStudioSubTab = target;
        syncTabClickStates();
        float end = target == 1 ? 1f : 0f;
        if (subTabAnimator != null) {
            subTabAnimator.cancel();
            subTabAnimator = null;
        }
        if (!animated) {
            subTabProgress = end;
            lastSubTabBreezeProgress = end;
            clearSubTabMotionBlur();
            applyStudioSubProgress(end, 0f);
            return;
        }
        subTabSwitchDir = end > subTabProgress ? 1 : -1;
        lastSubTabBreezeProgress = subTabProgress;
        if (videoStudioPickerPane != null) {
            videoStudioPickerPane.setVisibility(View.VISIBLE);
            videoStudioPickerPane.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
        if (imageStudioPickerPane != null) {
            imageStudioPickerPane.setVisibility(View.VISIBLE);
            imageStudioPickerPane.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
        if (studioSubActivePill != null) {
            studioSubActivePill.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }
        if (studioSubMotionStreak != null) studioSubMotionStreak.setVisibility(View.VISIBLE);

        subTabAnimator = ValueAnimator.ofFloat(subTabProgress, end);
        subTabAnimator.setDuration(340);
        subTabAnimator.setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f));
        subTabAnimator.addUpdateListener(anim -> {
            subTabProgress = (Float) anim.getAnimatedValue();
            float frac = anim.getAnimatedFraction();
            // Same sinusoidal velocity bell envelope as Downloader <-> Studio for genuine directional motion blur
            float vel = (float) Math.sin(Math.PI * Math.max(0f, Math.min(1f, frac)));
            float deltaP = subTabProgress - lastSubTabBreezeProgress;
            lastSubTabBreezeProgress = subTabProgress;
            if (mainSnowBg != null && Math.abs(deltaP) > 0.0005f) {
                mainSnowBg.addBreezeImpulse(-deltaP * 1450f, 0f);
            }
            applyStudioSubProgress(subTabProgress, vel);
        });
        subTabAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                subTabAnimator = null;
                clearSubTabMotionBlur();
                if (videoStudioPickerPane != null) videoStudioPickerPane.setLayerType(View.LAYER_TYPE_NONE, null);
                if (imageStudioPickerPane != null) imageStudioPickerPane.setLayerType(View.LAYER_TYPE_NONE, null);
                if (studioSubActivePill != null) studioSubActivePill.setLayerType(View.LAYER_TYPE_NONE, null);
                subTabProgress = end;
                applyStudioSubProgress(end, 0f);
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                clearSubTabMotionBlur();
            }
        });
        subTabAnimator.start();
    }

    private void clearSubTabMotionBlur() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (videoStudioPickerPane != null) videoStudioPickerPane.setRenderEffect(null);
            if (imageStudioPickerPane != null) imageStudioPickerPane.setRenderEffect(null);
        }
        if (studioSubMotionStreak != null) {
            studioSubMotionStreak.setAlpha(0f);
            studioSubMotionStreak.setVisibility(View.GONE);
        }
        if (studioSubActivePill != null) {
            studioSubActivePill.setScaleX(1f);
            studioSubActivePill.setScaleY(1f);
        }
    }

    private void applyStudioSubProgress(float p, float motionVel) {
        float d = getResources().getDisplayMetrics().density;
        float velClamped = Math.max(0f, Math.min(1f, motionVel));
        boolean pillReady = false;
        if (studioSubSwitchBar != null && studioSubActivePill != null) {
            int avail = studioSubSwitchBar.getWidth() - studioSubSwitchBar.getPaddingLeft() - studioSubSwitchBar.getPaddingRight();
            int pillW = studioSubActivePill.getWidth();
            if (avail > 0) {
                int half = avail / 2;
                studioSubActivePill.setTranslationX(p * half);
                studioSubActivePill.setScaleX(1f + velClamped * 0.14f);
                studioSubActivePill.setScaleY(1f - velClamped * 0.04f);
                pillReady = (pillW > 0);
            }
        }
        int ink = pillReady ? getColor(R.color.chip_active_text) : getColor(R.color.text_primary);
        int idle = getColor(R.color.text_secondary);
        int vidColor = (Integer) argbEval.evaluate(p, ink, idle);
        int imgColor = (Integer) argbEval.evaluate(p, idle, ink);
        if (ivSubTabVideo != null) ivSubTabVideo.setColorFilter(vidColor);
        if (tvSubTabVideo != null) tvSubTabVideo.setTextColor(vidColor);
        if (ivSubTabImage != null) ivSubTabImage.setColorFilter(imgColor);
        if (tvSubTabImage != null) tvSubTabImage.setTextColor(imgColor);

        int w = studioSubPagerFrame != null && studioSubPagerFrame.getWidth() > 0
                ? studioSubPagerFrame.getWidth()
                : getResources().getDisplayMetrics().widthPixels;
        float travel = w * 0.28f;

        // Real GPU Horizontal-Only Directional Motion Blur (Android 12+ RenderEffect)
        float rxPx = velClamped * 22f * d;
        boolean applyGpuBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && rxPx > 0.6f;
        RenderEffect hBlur = applyGpuBlur
                ? RenderEffect.createBlurEffect(rxPx, 0.5f, Shader.TileMode.CLAMP)
                : null;

        if (videoStudioPickerPane != null) {
            videoStudioPickerPane.setTranslationX(-p * travel);
            videoStudioPickerPane.setAlpha(Math.max(0f, 1f - p * 1.15f));
            float vs = 1f - p * 0.025f;
            videoStudioPickerPane.setScaleX(vs + velClamped * 0.03f);
            videoStudioPickerPane.setScaleY(vs);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                videoStudioPickerPane.setRenderEffect(p < 0.99f ? hBlur : null);
            }
            if (p >= 0.999f) videoStudioPickerPane.setVisibility(View.GONE);
            else videoStudioPickerPane.setVisibility(View.VISIBLE);
        }
        if (imageStudioPickerPane != null) {
            imageStudioPickerPane.setTranslationX((1f - p) * travel);
            imageStudioPickerPane.setAlpha(Math.max(0f, Math.min(1f, (p - 0.08f) / 0.92f)));
            float is = 0.975f + p * 0.025f;
            imageStudioPickerPane.setScaleX(is + velClamped * 0.03f);
            imageStudioPickerPane.setScaleY(is);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                imageStudioPickerPane.setRenderEffect(p > 0.01f ? hBlur : null);
            }
            if (p <= 0.001f) imageStudioPickerPane.setVisibility(View.GONE);
            else imageStudioPickerPane.setVisibility(View.VISIBLE);
        }
        if (studioSubMotionStreak != null) {
            if (velClamped > 0.01f) {
                studioSubMotionStreak.setVisibility(View.VISIBLE);
                studioSubMotionStreak.setAlpha(velClamped * 0.55f);
                float streakSpan = w * 0.72f;
                float dirPos = subTabSwitchDir > 0 ? (0.5f - p) : (p - 0.5f);
                studioSubMotionStreak.setTranslationX(dirPos * streakSpan);
                studioSubMotionStreak.setScaleX(1f + velClamped * 0.55f);
            } else {
                studioSubMotionStreak.setAlpha(0f);
                studioSubMotionStreak.setVisibility(View.GONE);
            }
        }
    }

    private void openImageEditorModal(Intent intent) {
        if (mainSnowBg != null) mainSnowBg.saveSkyState();
        startActivity(intent);
        if (Build.VERSION.SDK_INT < 34) {
            overridePendingTransition(R.anim.studio_modal_in, R.anim.main_exit_to_studio);
        }
    }

    private void openVideoEditorModal(Intent intent) {
        if (mainSnowBg != null) mainSnowBg.saveSkyState();
        startActivity(intent);
        if (Build.VERSION.SDK_INT < 34) {
            overridePendingTransition(R.anim.studio_modal_in, R.anim.main_exit_to_studio);
        }
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
