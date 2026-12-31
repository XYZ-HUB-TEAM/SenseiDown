package com.videofetch.app;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Insets;
import android.graphics.Outline;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Rational;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;

public class MediaPlayerActivity extends Activity {
    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_MIME = "mime";
    public static final String EXTRA_FORMAT = "format";
    public static final String EXTRA_PLATFORM = "platform";
    public static final String EXTRA_IS_AUDIO = "is_audio";
    public static final String EXTRA_THUMB_PATH = "thumb_path";
    public static final String EXTRA_IS_PRIVATE = "is_private";

    private static final float[] SPEEDS = new float[]{0.5f, 1.0f, 1.25f, 1.5f, 2.0f};
    private static final String[] SPEED_LABELS = new String[]{"0.5×", "1×", "1.25×", "1.5×", "2×"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private VideoView videoView;
    private MediaPlayer activeMp;
    private AudioManager audioManager;
    private View playerRoot, topBar, bottomBar, overlay, spinner, audioPane, audioPulseRing, btnPip;
    private ImageView ivAudioArt, ivAudioIcon, btnPlayPause;
    private TextView tvTitle, tvMeta, tvAudioTitle, tvAudioSub, tvPos, tvDur, btnSpeed;
    private SeekBar seekBar;

    // Gesture feedback HUDs
    private TextView tvTapSeekLeft, tvTapSeekRight, tvScrubHud, tvSideHudLabel, tvSideHudPct;
    private View sideHudBox;
    private ProgressBar sideHudProgress;
    private GestureDetector gestureDetector;

    private int touchSlop;
    private float downX, downY;
    private int gestureMode = 0; // 0=none, 1=horiz scrub, 2=brightness, 3=volume
    private int scrubStartMs = 0;
    private int scrubTargetMs = 0;
    private float startBrightness = 0.5f;
    private int startVolume = 0;
    private int maxVolume = 15;
    private boolean inPipMode = false;
    private int videoWidth = 16, videoHeight = 9;

    private String mediaUriStr, title, mimeType, formatLabel, platform, thumbPath;
    private boolean isAudio;
    private boolean prepared = false;
    private boolean seekingByUser = false;
    private boolean controlsVisible = true;
    private int speedIdx = 1; // 1×
    private int savedVideoPosMs = 0;
    private boolean resumeVideoOnReturn = false;

    private ObjectAnimator pulseX, pulseY, pulseA;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            updateProgressUi();
            handler.postDelayed(this, 250);
        }
    };

    private final Runnable autoHideRunnable = () -> {
        if (!isAudio && !inPipMode && isCurrentlyPlaying() && controlsVisible) {
            setControlsVisible(false);
        }
    };

    private final Runnable hideSideHudRunnable = () -> {
        if (sideHudBox != null) {
            sideHudBox.animate().alpha(0f).setDuration(180).withEndAction(() -> sideHudBox.setVisibility(View.GONE)).start();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, R.anim.player_enter, R.anim.main_recede_player);
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.main_return_player, R.anim.player_exit);
        }
        Intent in = getIntent();
        mediaUriStr = in != null ? in.getStringExtra(EXTRA_URI) : null;
        title = in != null ? in.getStringExtra(EXTRA_TITLE) : "Media";
        mimeType = in != null ? in.getStringExtra(EXTRA_MIME) : null;
        formatLabel = in != null ? in.getStringExtra(EXTRA_FORMAT) : "";
        platform = in != null ? in.getStringExtra(EXTRA_PLATFORM) : "";
        isAudio = in != null && in.getBooleanExtra(EXTRA_IS_AUDIO, false);
        thumbPath = in != null ? in.getStringExtra(EXTRA_THUMB_PATH) : null;
        boolean isPrivate = in != null && in.getBooleanExtra(EXTRA_IS_PRIVATE, false);
        if (isPrivate) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }

        if (mediaUriStr == null || mediaUriStr.isEmpty()) {
            finish();
            return;
        }
        if (mimeType == null || mimeType.isEmpty()) {
            mimeType = isAudio ? "audio/mpeg" : "video/mp4";
        }
        if (!isAudio) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (audioManager != null) {
            maxVolume = Math.max(1, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        }
        touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();

        setContentView(R.layout.activity_player);
        bindViews();
        applySafeInsets();
        wireEvents();
        setupVideoGestures();

        if (isAudio) {
            setupAudioPlayer();
        } else {
            setupVideoPlayer();
        }
        playEntranceReveal();
    }

    private void playEntranceReveal() {
        float d = getResources().getDisplayMetrics().density;
        if (topBar != null) {
            topBar.setAlpha(0f);
            topBar.setTranslationY(-10f * d);
            topBar.animate().alpha(1f).translationY(0f).setStartDelay(90).setDuration(260)
                    .setInterpolator(new DecelerateInterpolator(2.2f)).start();
        }
        if (bottomBar != null) {
            bottomBar.setAlpha(0f);
            bottomBar.setTranslationY(14f * d);
            bottomBar.animate().alpha(1f).translationY(0f).setStartDelay(110).setDuration(280)
                    .setInterpolator(new DecelerateInterpolator(2.2f)).start();
        }
        if (isAudio && audioPane != null) {
            audioPane.setAlpha(0f);
            audioPane.setScaleX(0.94f);
            audioPane.setScaleY(0.94f);
            audioPane.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(60).setDuration(300)
                    .setInterpolator(new DecelerateInterpolator(2.2f)).start();
        }
    }

    private void finishSmooth() {
        finish();
        if (Build.VERSION.SDK_INT < 34) {
            overridePendingTransition(R.anim.main_return_player, R.anim.player_exit);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        finishSmooth();
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        // Auto-enter Picture-in-Picture when leaving an actively playing video!
        if (!isAudio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && prepared && isCurrentlyPlaying()) {
            enterPip();
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        inPipMode = isInPictureInPictureMode;
        if (overlay != null) {
            overlay.setVisibility(isInPictureInPictureMode ? View.GONE : View.VISIBLE);
        }
        if (isInPictureInPictureMode) {
            handler.removeCallbacks(autoHideRunnable);
        } else if (!isAudio) {
            setControlsVisible(true);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        boolean enteringPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
        if (!isAudio && !enteringPip && videoView != null && prepared) {
            savedVideoPosMs = videoView.getCurrentPosition();
            resumeVideoOnReturn = videoView.isPlaying();
            videoView.pause();
            updatePlayIcon();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!isAudio && !inPipMode && videoView != null && prepared && resumeVideoOnReturn) {
            videoView.seekTo(savedVideoPosMs);
            videoView.start();
            updatePlayIcon();
            scheduleAutoHide();
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        stopAudioPulse();
        try {
            if (isAudio && activeMp != null) {
                activeMp.stop();
                activeMp.release();
                activeMp = null;
            }
            if (videoView != null) {
                videoView.stopPlayback();
            }
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    private void bindViews() {
        playerRoot = findViewById(R.id.playerRoot);
        videoView = findViewById(R.id.videoView);
        overlay = findViewById(R.id.playerOverlay);
        topBar = findViewById(R.id.playerTopBar);
        bottomBar = findViewById(R.id.playerBottomBar);
        spinner = findViewById(R.id.playerSpinner);
        audioPane = findViewById(R.id.audioArtworkPane);
        audioPulseRing = findViewById(R.id.audioPulseRing);
        ivAudioArt = findViewById(R.id.ivAudioArt);
        ivAudioIcon = findViewById(R.id.ivAudioIcon);
        tvAudioTitle = findViewById(R.id.tvAudioTitle);
        tvAudioSub = findViewById(R.id.tvAudioSubtitle);
        tvTitle = findViewById(R.id.tvPlayerTitle);
        tvMeta = findViewById(R.id.tvPlayerMeta);
        tvPos = findViewById(R.id.tvPlayerPos);
        tvDur = findViewById(R.id.tvPlayerDur);
        seekBar = findViewById(R.id.playerSeek);
        btnSpeed = findViewById(R.id.btnPlayerSpeed);
        btnPlayPause = findViewById(R.id.btnPlayPause);
        btnPip = findViewById(R.id.btnPlayerPip);

        tvTapSeekLeft = findViewById(R.id.tvTapSeekLeft);
        tvTapSeekRight = findViewById(R.id.tvTapSeekRight);
        tvScrubHud = findViewById(R.id.tvScrubHud);
        sideHudBox = findViewById(R.id.sideHudBox);
        tvSideHudLabel = findViewById(R.id.tvSideHudLabel);
        tvSideHudPct = findViewById(R.id.tvSideHudPct);
        sideHudProgress = findViewById(R.id.sideHudProgress);

        if (!isAudio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            btnPip.setVisibility(View.VISIBLE);
        }

        String sub = "";
        if (platform != null && !platform.isEmpty()) sub += platform;
        if (formatLabel != null && !formatLabel.isEmpty()) {
            sub += (sub.isEmpty() ? "" : " · ") + formatLabel;
        }
        tvTitle.setText(title != null && !title.isEmpty() ? title : "Saved media");
        tvMeta.setText(sub.isEmpty() ? (isAudio ? "Audio" : "Video") : sub);
        tvAudioTitle.setText(tvTitle.getText());
        tvAudioSub.setText(tvMeta.getText());
    }

    private void applySafeInsets() {
        final int tPad = topBar.getPaddingTop();
        final int bPad = bottomBar.getPaddingBottom();
        playerRoot.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = 0, bottom = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                top = bars.top;
                bottom = bars.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            topBar.setPadding(topBar.getPaddingLeft(), tPad + top, topBar.getPaddingRight(), topBar.getPaddingBottom());
            bottomBar.setPadding(bottomBar.getPaddingLeft(), bottomBar.getPaddingTop(), bottomBar.getPaddingRight(), bPad + bottom);
            return insets;
        });
    }

    private void wireEvents() {
        findViewById(R.id.btnPlayerBack).setOnClickListener(v -> finishSmooth());
        findViewById(R.id.btnPlayerShare).setOnClickListener(v -> shareExternally());
        findViewById(R.id.btnPlayerOpenExt).setOnClickListener(v -> openExternally());
        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_IS_PRIVATE, false)) {
            findViewById(R.id.btnPlayerShare).setVisibility(View.GONE);
            findViewById(R.id.btnPlayerOpenExt).setVisibility(View.GONE);
        }
        btnPip.setOnClickListener(v -> enterPip());

        btnPlayPause.setOnClickListener(v -> togglePlayPause());
        findViewById(R.id.btnReplay10).setOnClickListener(v -> seekRelative(-10000));
        findViewById(R.id.btnForward10).setOnClickListener(v -> seekRelative(10000));
        btnSpeed.setOnClickListener(v -> cycleSpeed());

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && prepared) {
                    int dur = getDurationMs();
                    tvPos.setText(UrlUtils.formatDuration(((long) dur * progress / 1000L) / 1000L));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                seekingByUser = true;
                handler.removeCallbacks(autoHideRunnable);
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                seekingByUser = false;
                if (prepared) {
                    int target = (int) ((long) getDurationMs() * sb.getProgress() / 1000L);
                    seekToMs(target);
                }
                scheduleAutoHide();
            }
        });
    }

    private void setupVideoGestures() {
        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (!isAudio && !inPipMode) {
                    setControlsVisible(!controlsVisible);
                }
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (isAudio || !prepared || inPipMode) return false;
                int w = playerRoot.getWidth();
                if (e.getX() < w * 0.45f) {
                    seekRelative(-10000);
                    flashTapSeek(tvTapSeekLeft);
                } else if (e.getX() > w * 0.55f) {
                    seekRelative(10000);
                    flashTapSeek(tvTapSeekRight);
                } else {
                    togglePlayPause();
                }
                return true;
            }
        });

        playerRoot.setOnTouchListener((v, ev) -> {
            if (isAudio || inPipMode) return false;
            gestureDetector.onTouchEvent(ev);

            int w = Math.max(1, v.getWidth());
            int h = Math.max(1, v.getHeight());

            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    gestureMode = 0;
                    scrubStartMs = getCurrentPosMs();
                    scrubTargetMs = scrubStartMs;
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    startBrightness = lp.screenBrightness >= 0 ? lp.screenBrightness : 0.5f;
                    startVolume = audioManager != null ? audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) : 0;
                    return true;

                case MotionEvent.ACTION_MOVE:
                    if (!prepared) return true;
                    float dx = ev.getX() - downX;
                    float dy = ev.getY() - downY;
                    if (gestureMode == 0) {
                        if (Math.abs(dx) > touchSlop * 1.5f && Math.abs(dx) > Math.abs(dy) * 1.2f) {
                            gestureMode = 1; // horizontal scrub
                            handler.removeCallbacks(autoHideRunnable);
                        } else if (Math.abs(dy) > touchSlop * 1.5f && Math.abs(dy) > Math.abs(dx) * 1.2f) {
                            gestureMode = downX < w * 0.5f ? 2 : 3; // left=brightness, right=volume
                        }
                    }

                    if (gestureMode == 1) {
                        int dur = getDurationMs();
                        // Full screen width drag = up to 90s (or full duration if shorter)
                        long spanMs = Math.min(Math.max(15000L, dur), 90000L);
                        long deltaMs = Math.round((dx / w) * spanMs);
                        scrubTargetMs = (int) Math.max(0, Math.min(dur, scrubStartMs + deltaMs));
                        long relSec = (scrubTargetMs - scrubStartMs) / 1000L;
                        String sign = relSec >= 0 ? "+" : "";
                        tvScrubHud.setText(UrlUtils.formatDuration(scrubTargetMs / 1000L)
                                + " / " + UrlUtils.formatDuration(dur / 1000L)
                                + "  (" + sign + relSec + "s)");
                        tvScrubHud.setVisibility(View.VISIBLE);
                        tvScrubHud.setAlpha(1f);
                    } else if (gestureMode == 2) {
                        float delta = -dy / (h * 0.65f);
                        float next = Math.max(0.02f, Math.min(1.0f, startBrightness + delta));
                        WindowManager.LayoutParams wlp = getWindow().getAttributes();
                        wlp.screenBrightness = next;
                        getWindow().setAttributes(wlp);
                        showSideHud("BRIGHT", Math.round(next * 100f));
                    } else if (gestureMode == 3 && audioManager != null) {
                        float delta = -dy / (h * 0.65f);
                        int next = Math.max(0, Math.min(maxVolume, Math.round(startVolume + delta * maxVolume)));
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0);
                        showSideHud("VOL", Math.round((next * 100f) / maxVolume));
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (gestureMode == 1) {
                        seekToMs(scrubTargetMs);
                        updateProgressUi();
                        tvScrubHud.animate().alpha(0f).setDuration(180).withEndAction(() -> tvScrubHud.setVisibility(View.GONE)).start();
                        scheduleAutoHide();
                    } else if (gestureMode == 2 || gestureMode == 3) {
                        handler.removeCallbacks(hideSideHudRunnable);
                        handler.postDelayed(hideSideHudRunnable, 650);
                    }
                    gestureMode = 0;
                    return true;
            }
            return true;
        });
    }

    private void flashTapSeek(TextView badge) {
        badge.animate().cancel();
        badge.setVisibility(View.VISIBLE);
        badge.setAlpha(0f);
        badge.setScaleX(0.88f);
        badge.setScaleY(0.88f);
        badge.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(120).withEndAction(() ->
                badge.animate().alpha(0f).setStartDelay(320).setDuration(240)
                        .withEndAction(() -> badge.setVisibility(View.GONE)).start()
        ).start();
    }

    private void showSideHud(String label, int pct) {
        handler.removeCallbacks(hideSideHudRunnable);
        sideHudBox.animate().cancel();
        sideHudBox.setVisibility(View.VISIBLE);
        sideHudBox.setAlpha(1f);
        tvSideHudLabel.setText(label);
        sideHudProgress.setProgress(Math.max(0, Math.min(100, pct)));
        tvSideHudPct.setText(pct + "%");
    }

    private void enterPip() {
        if (isAudio || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            int rw = videoWidth > 0 ? videoWidth : 16;
            int rh = videoHeight > 0 ? videoHeight : 9;
            // Android PiP requires ratio strictly between 1:2.39 and 2.39:1
            double ratio = (double) rw / rh;
            if (ratio < 0.45) { rw = 9; rh = 19; }
            else if (ratio > 2.3) { rw = 21; rh = 9; }
            PictureInPictureParams params = new PictureInPictureParams.Builder()
                    .setAspectRatio(new Rational(rw, rh))
                    .build();
            enterPictureInPictureMode(params);
        } catch (Throwable t) {
            Toast.makeText(this, "PiP unavailable on this device", Toast.LENGTH_SHORT).show();
        }
    }

    private void setupVideoPlayer() {
        videoView.setVisibility(View.VISIBLE);
        audioPane.setVisibility(View.GONE);
        videoView.setVideoURI(Uri.parse(mediaUriStr));

        videoView.setOnPreparedListener(mp -> {
            activeMp = mp;
            prepared = true;
            videoWidth = mp.getVideoWidth() > 0 ? mp.getVideoWidth() : 16;
            videoHeight = mp.getVideoHeight() > 0 ? mp.getVideoHeight() : 9;
            spinner.setVisibility(View.GONE);
            applySpeed();
            tvDur.setText(UrlUtils.formatDuration(mp.getDuration() / 1000L));
            videoView.start();
            updatePlayIcon();
            handler.post(tickRunnable);
            scheduleAutoHide();
        });

        videoView.setOnCompletionListener(mp -> {
            updatePlayIcon();
            setControlsVisible(true);
        });

        videoView.setOnErrorListener((mp, what, extra) -> {
            spinner.setVisibility(View.GONE);
            showErrorFallback();
            return true;
        });
    }

    private void setupAudioPlayer() {
        videoView.setVisibility(View.GONE);
        audioPane.setVisibility(View.VISIBLE);
        setControlsVisible(true);

        if (thumbPath != null && new File(thumbPath).exists()) {
            Bitmap bmp = BitmapFactory.decodeFile(thumbPath);
            if (bmp != null) {
                ivAudioArt.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setOval(0, 0, view.getWidth(), view.getHeight());
                    }
                });
                ivAudioArt.setClipToOutline(true);
                ivAudioArt.setImageBitmap(bmp);
                ivAudioArt.setVisibility(View.VISIBLE);
                ivAudioIcon.setVisibility(View.GONE);
            }
        }

        try {
            activeMp = new MediaPlayer();
            activeMp.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
            activeMp.setAudioAttributes(new AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build());
            activeMp.setDataSource(this, Uri.parse(mediaUriStr));
            activeMp.setOnPreparedListener(mp -> {
                prepared = true;
                spinner.setVisibility(View.GONE);
                applySpeed();
                tvDur.setText(UrlUtils.formatDuration(mp.getDuration() / 1000L));
                mp.start();
                updatePlayIcon();
                startAudioPulse();
                handler.post(tickRunnable);
            });
            activeMp.setOnCompletionListener(mp -> {
                updatePlayIcon();
                stopAudioPulse();
            });
            activeMp.setOnErrorListener((mp, what, extra) -> {
                spinner.setVisibility(View.GONE);
                showErrorFallback();
                return true;
            });
            activeMp.prepareAsync();
        } catch (Throwable t) {
            spinner.setVisibility(View.GONE);
            showErrorFallback();
        }
    }

    private void togglePlayPause() {
        if (!prepared) return;
        if (isCurrentlyPlaying()) {
            if (isAudio) activeMp.pause();
            else videoView.pause();
            stopAudioPulse();
            handler.removeCallbacks(autoHideRunnable);
        } else {
            if (isAudio) {
                activeMp.start();
                startAudioPulse();
            } else {
                videoView.start();
                scheduleAutoHide();
            }
        }
        updatePlayIcon();
    }

    private void seekRelative(int deltaMs) {
        if (!prepared) return;
        int target = Math.max(0, Math.min(getDurationMs(), getCurrentPosMs() + deltaMs));
        seekToMs(target);
        updateProgressUi();
        scheduleAutoHide();
    }

    private void cycleSpeed() {
        speedIdx = (speedIdx + 1) % SPEEDS.length;
        btnSpeed.setText(SPEED_LABELS[speedIdx]);
        applySpeed();
        scheduleAutoHide();
    }

    private void applySpeed() {
        if (activeMp == null || !prepared) return;
        try {
            PlaybackParams params = activeMp.getPlaybackParams();
            params.setSpeed(SPEEDS[speedIdx]);
            activeMp.setPlaybackParams(params);
            if (!isCurrentlyPlaying()) {
                updatePlayIcon();
            }
        } catch (Throwable ignored) {
        }
    }

    private boolean isCurrentlyPlaying() {
        try {
            return isAudio ? (activeMp != null && activeMp.isPlaying()) : (videoView != null && videoView.isPlaying());
        } catch (Throwable e) {
            return false;
        }
    }

    private int getCurrentPosMs() {
        try {
            return isAudio ? (activeMp != null ? activeMp.getCurrentPosition() : 0) : (videoView != null ? videoView.getCurrentPosition() : 0);
        } catch (Throwable e) {
            return 0;
        }
    }

    private int getDurationMs() {
        try {
            int d = isAudio ? (activeMp != null ? activeMp.getDuration() : 0) : (videoView != null ? videoView.getDuration() : 0);
            return Math.max(1, d);
        } catch (Throwable e) {
            return 1;
        }
    }

    private void seekToMs(int ms) {
        try {
            if (isAudio && activeMp != null) activeMp.seekTo(ms);
            else if (videoView != null) videoView.seekTo(ms);
        } catch (Throwable ignored) {
        }
    }

    private void updateProgressUi() {
        if (!prepared || seekingByUser) return;
        int pos = getCurrentPosMs();
        int dur = getDurationMs();
        tvPos.setText(UrlUtils.formatDuration(pos / 1000L));
        tvDur.setText(UrlUtils.formatDuration(dur / 1000L));
        seekBar.setProgress((int) Math.min(1000L, ((long) pos * 1000L) / dur));
    }

    private void updatePlayIcon() {
        btnPlayPause.setImageResource(isCurrentlyPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
    }

    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        topBar.animate().cancel();
        bottomBar.animate().cancel();
        if (visible) {
            topBar.setVisibility(View.VISIBLE);
            bottomBar.setVisibility(View.VISIBLE);
            topBar.animate().alpha(1f).setDuration(180).start();
            bottomBar.animate().alpha(1f).setDuration(180).start();
            scheduleAutoHide();
        } else {
            handler.removeCallbacks(autoHideRunnable);
            topBar.animate().alpha(0f).setDuration(180)
                    .withEndAction(() -> {
                        if (!controlsVisible) topBar.setVisibility(View.INVISIBLE);
                    }).start();
            bottomBar.animate().alpha(0f).setDuration(180)
                    .withEndAction(() -> {
                        if (!controlsVisible) bottomBar.setVisibility(View.INVISIBLE);
                    }).start();
        }
    }

    private void scheduleAutoHide() {
        handler.removeCallbacks(autoHideRunnable);
        if (!isAudio && !inPipMode && isCurrentlyPlaying()) {
            handler.postDelayed(autoHideRunnable, 3200);
        }
    }

    private void startAudioPulse() {
        if (!isAudio || pulseX != null) return;
        pulseX = ObjectAnimator.ofFloat(audioPulseRing, "scaleX", 0.88f, 1.15f);
        pulseY = ObjectAnimator.ofFloat(audioPulseRing, "scaleY", 0.88f, 1.15f);
        pulseA = ObjectAnimator.ofFloat(audioPulseRing, "alpha", 0.55f, 0f);
        for (ObjectAnimator a : new ObjectAnimator[]{pulseX, pulseY, pulseA}) {
            a.setDuration(1400);
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.setInterpolator(new DecelerateInterpolator());
            a.start();
        }
    }

    private void stopAudioPulse() {
        for (ObjectAnimator a : new ObjectAnimator[]{pulseX, pulseY, pulseA}) {
            if (a != null) a.cancel();
        }
        pulseX = pulseY = pulseA = null;
        if (audioPulseRing != null) audioPulseRing.setAlpha(0.15f);
    }

    private void shareExternally() {
        try {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType(mimeType);
            share.putExtra(Intent.EXTRA_STREAM, Uri.parse(mediaUriStr));
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "Share media"));
        } catch (Throwable ignored) {
            Toast.makeText(this, "Unable to share this file", Toast.LENGTH_SHORT).show();
        }
    }

    private void openExternally() {
        try {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(Uri.parse(mediaUriStr), mimeType);
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(view, "Open with"));
        } catch (Throwable ignored) {
            Toast.makeText(this, "No external app found", Toast.LENGTH_SHORT).show();
        }
    }

    private void showErrorFallback() {
        new AlertDialog.Builder(this, R.style.ObsidianDialog)
                .setTitle("Cannot play in app")
                .setMessage("This codec or file couldn't be played here. Open it in another player app?")
                .setPositiveButton("Open Externally", (d, w) -> {
                    openExternally();
                    finish();
                })
                .setNegativeButton("Close", (d, w) -> finish())
                .show();
    }
}
