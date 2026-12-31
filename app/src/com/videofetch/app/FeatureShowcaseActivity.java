package com.videofetch.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Insets;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Flagship interactive 3D Feature Showcase launched from Settings.
 * Pairs a real-time OpenGL ES 2.0 volumetric raymarched GPU shader backdrop with a
 * transparent multi-plane 3D Canvas, gyroscope tilt tracking, procedural synth audio,
 * real photos, and real computed RGB pixel histograms.
 */
public class FeatureShowcaseActivity extends Activity implements SensorEventListener {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ShowcaseAudio audio = new ShowcaseAudio();

    private ShowcaseGlView glBg;
    private FeatureShowcaseView showcaseCanvas;
    private View topBar, bottomDock;
    private TextView tvStep, btnSfx;
    private ImageView ivPlayPause;
    private View chapterDrawer;
    private boolean cleanHud = false;
    private SensorManager sensorMgr;
    private Sensor rotSensor, accelSensor;
    private final float[] rotMat = new float[9];
    private final float[] orient = new float[3];
    private final TextView[] chipViews = new TextView[FeatureShowcaseView.CHAPTER_COUNT];
    private final ProgressBar[] segBars = new ProgressBar[FeatureShowcaseView.CHAPTER_COUNT];
    private int lastChapter = -1;

    private Bitmap bmpLogoArrow, bmpLogoBar, bmpOrig, bmpEnh, bmpNoir, bmpAmber, bmpSharp, bmpManga;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, R.anim.settings_enter, R.anim.main_recede_settings);
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.main_return_settings, R.anim.settings_exit);
        }
        setContentView(R.layout.activity_feature_showcase);
        applySafeInsets();

        glBg = findViewById(R.id.showcaseGlBg);
        showcaseCanvas = findViewById(R.id.showcaseCanvas);
        topBar = findViewById(R.id.showcaseTopBar);
        bottomDock = findViewById(R.id.showcaseBottomDock);
        tvStep = findViewById(R.id.tvShowcaseStep);
        btnSfx = findViewById(R.id.btnShowcaseSfx);
        ivPlayPause = findViewById(R.id.ivShowcasePlayPause);
        chapterDrawer = findViewById(R.id.showcaseChapterDrawer);
        buildProgressSegments();
        buildChapterChips();

        sensorMgr = (SensorManager) getSystemService(SENSOR_SERVICE);
        if (sensorMgr != null) {
            rotSensor = sensorMgr.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
            if (rotSensor == null) accelSensor = sensorMgr.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        }

        btnSfx.setOnClickListener(v -> {
            boolean next = !audio.isEnabled();
            audio.setEnabled(next);
            btnSfx.setText(next ? "♪ ON" : "♪ OFF");
            btnSfx.setTextColor(next ? 0xFFFFFFFF : 0xFF71717A);
            if (next) audio.play(ShowcaseAudio.SFX_SNAP);
        });

        tvStep.setOnClickListener(v -> {
            if (chapterDrawer == null) return;
            audio.play(ShowcaseAudio.SFX_TICK);
            boolean open = chapterDrawer.getVisibility() == View.VISIBLE;
            chapterDrawer.setVisibility(open ? View.GONE : View.VISIBLE);
        });

        TextView btnSpeed = findViewById(R.id.btnShowcaseSpeed);
        findViewById(R.id.btnShowcaseClose).setOnClickListener(v -> {
            audio.play(ShowcaseAudio.SFX_TICK);
            finish();
        });
        findViewById(R.id.btnShowcasePrev).setOnClickListener(v -> showcaseCanvas.prevChapter());
        findViewById(R.id.btnShowcaseNext).setOnClickListener(v -> showcaseCanvas.nextChapter());
        findViewById(R.id.btnShowcasePlayPause).setOnClickListener(v -> {
            audio.play(ShowcaseAudio.SFX_TICK);
            showcaseCanvas.togglePlayPause();
        });
        btnSpeed.setOnClickListener(v -> {
            audio.play(ShowcaseAudio.SFX_TICK);
            showcaseCanvas.cycleSpeed();
        });

        showcaseCanvas.setCallback(new FeatureShowcaseView.Callback() {
            @Override
            public void onStateChanged(int chapter, float prog, boolean playing, float spd) {
                if (chapter != lastChapter) {
                    lastChapter = chapter;
                    tvStep.setText(String.format("%02d / %02d · %s ▾",
                            chapter + 1, FeatureShowcaseView.CHAPTER_COUNT, FeatureShowcaseView.CHAPTER_LABELS[chapter]));
                    syncChapterChipHighlight(chapter);
                }
                ivPlayPause.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
                btnSpeed.setText(spd > 1.25f ? "1.5×" : (spd < 0.9f ? "0.7×" : "1×"));
                for (int i = 0; i < segBars.length; i++) {
                    int p = (i < chapter) ? 1000 : (i == chapter ? Math.round(prog * 1000f) : 0);
                    segBars[i].setProgress(p);
                }
            }

            @Override
            public void onGlUpdate(float rotX, float rotY, int chapter, float transT, float zoom) {
                if (glBg != null) glBg.updateState(rotX, rotY, chapter, transT, zoom);
            }

            @Override
            public void onTouchRipple(float normX, float normY) {
                if (glBg != null) glBg.triggerRipple(normX, normY);
            }

            @Override
            public void onSfx(int sfxKind) {
                audio.play(sfxKind);
            }

            @Override
            public void onToggleCleanHud() {
                cleanHud = !cleanHud;
                float a = cleanHud ? 0f : 1f;
                if (topBar != null) topBar.animate().alpha(a).setDuration(240).start();
                if (bottomDock != null) bottomDock.animate().alpha(a).setDuration(240).start();
                if (cleanHud && chapterDrawer != null) chapterDrawer.setVisibility(View.GONE);
            }
        });

        loadShowcaseBitmaps();
    }

    private void buildProgressSegments() {
        LinearLayout row = findViewById(R.id.showcaseProgressRow);
        row.removeAllViews();
        int gap = Math.round(4f * getResources().getDisplayMetrics().density);
        for (int i = 0; i < FeatureShowcaseView.CHAPTER_COUNT; i++) {
            final int idx = i;
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(1000);
            pb.setProgress(0);
            pb.setProgressDrawable(getDrawable(R.drawable.bg_update_progress));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (i < FeatureShowcaseView.CHAPTER_COUNT - 1) lp.setMarginEnd(gap);
            pb.setOnClickListener(v -> showcaseCanvas.goToChapter(idx, true));
            row.addView(pb, lp);
            segBars[i] = pb;
        }
    }

    private void buildChapterChips() {
        LinearLayout row = findViewById(R.id.showcaseChapterChips);
        if (row == null) return;
        row.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        int padH = Math.round(12f * d);
        int gap = Math.round(6f * d);
        int h = Math.round(30f * d);
        for (int i = 0; i < FeatureShowcaseView.CHAPTER_COUNT; i++) {
            final int idx = i;
            TextView tv = new TextView(this);
            tv.setText(String.format("%02d %s", i + 1, FeatureShowcaseView.CHAPTER_LABELS[i]));
            tv.setTextSize(10f);
            tv.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
            tv.setGravity(android.view.Gravity.CENTER);
            tv.setPadding(padH, 0, padH, 0);
            tv.setBackgroundResource(i == 0 ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
            tv.setTextColor(getColor(i == 0 ? R.color.chip_active_text : R.color.text_secondary));
            tv.setOnClickListener(v -> {
                showcaseCanvas.goToChapter(idx, true);
                if (chapterDrawer != null) chapterDrawer.setVisibility(View.GONE);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, h);
            if (i < FeatureShowcaseView.CHAPTER_COUNT - 1) lp.setMarginEnd(gap);
            row.addView(tv, lp);
            chipViews[i] = tv;
        }
    }

    private void syncChapterChipHighlight(int active) {
        for (int i = 0; i < chipViews.length; i++) {
            TextView tv = chipViews[i];
            if (tv == null) continue;
            boolean sel = (i == active);
            tv.setBackgroundResource(sel ? R.drawable.bg_chip_active : R.drawable.bg_chip_inactive);
            tv.setTextColor(getColor(sel ? R.color.chip_active_text : R.color.text_secondary));
        }
    }

    private void loadShowcaseBitmaps() {
        worker.execute(() -> {
            try {
                Bitmap arrow = BitmapFactory.decodeResource(getResources(), R.drawable.ic_splash_arrow_top);
                Bitmap bar = BitmapFactory.decodeResource(getResources(), R.drawable.ic_splash_bar);
                bmpLogoArrow = arrow;
                bmpLogoBar = bar;
                main.post(() -> {
                    if (!isDestroyed() && showcaseCanvas != null) {
                        showcaseCanvas.setLogoBitmaps(bmpLogoArrow, bmpLogoBar);
                    }
                });

                Bitmap orig = BitmapFactory.decodeResource(getResources(), R.drawable.showcase_orig);
                Bitmap enhRaw = BitmapFactory.decodeResource(getResources(), R.drawable.showcase_enh);
                Bitmap enh = enhRaw;
                if (enhRaw != null && enhRaw.getWidth() > 720) {
                    enh = Bitmap.createScaledBitmap(enhRaw, 720, 720, true);
                    if (enh != enhRaw) enhRaw.recycle();
                }
                bmpOrig = orig;
                bmpEnh = enh;
                main.post(() -> {
                    if (!isDestroyed() && showcaseCanvas != null) {
                        showcaseCanvas.setBaseBitmaps(bmpOrig, bmpEnh);
                    }
                });

                if (enh != null) {
                    Bitmap work = Bitmap.createScaledBitmap(enh, 420, 420, true);
                    Bitmap noir = makeNoir(work);
                    Bitmap amber = makeAmber(work);
                    Bitmap sharp = makeSharp(work);
                    Bitmap manga = makeMangaHalftone(work);
                    if (work != enh) work.recycle();
                    bmpNoir = noir;
                    bmpAmber = amber;
                    bmpSharp = sharp;
                    bmpManga = manga;
                    float[][][] rgbHists = new float[][][]{
                            computeRgbHist(work),
                            computeRgbHist(noir),
                            computeRgbHist(amber),
                            computeRgbHist(sharp),
                            computeRgbHist(manga)
                    };
                    main.post(() -> {
                        if (!isDestroyed() && showcaseCanvas != null) {
                            showcaseCanvas.setFilterBitmaps(bmpNoir, bmpAmber, bmpSharp, bmpManga, rgbHists);
                        }
                    });
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static float[][] computeRgbHist(Bitmap bmp) {
        final int bins = 32;
        int[][] counts = new int[3][bins];
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] row = new int[w];
        for (int y = 0; y < h; y += 2) {
            bmp.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x += 2) {
                int c = row[x];
                counts[0][Math.min(bins - 1, (((c >> 16) & 0xFF) * bins) / 256)]++;
                counts[1][Math.min(bins - 1, (((c >> 8) & 0xFF) * bins) / 256)]++;
                counts[2][Math.min(bins - 1, ((c & 0xFF) * bins) / 256)]++;
            }
        }
        int max = 1;
        for (int ch = 0; ch < 3; ch++) {
            for (int v : counts[ch]) if (v > max) max = v;
        }
        float[][] out = new float[3][bins];
        for (int ch = 0; ch < 3; ch++) {
            for (int i = 0; i < bins; i++) {
                out[ch][i] = (float) Math.sqrt((double) counts[ch][i] / (double) max);
            }
        }
        return out;
    }

    private static Bitmap makeNoir(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
            float l = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f;
            float sc = Math.max(0f, Math.min(1f, (l - 0.5f) * 1.38f + 0.5f));
            int v = Math.round(sc * 255f);
            px[i] = Color.rgb(v, v, v);
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    private static Bitmap makeAmber(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int r = Math.min(255, Math.round(((c >> 16) & 0xFF) * 1.15f + 14f));
            int g = Math.min(255, Math.round(((c >> 8) & 0xFF) * 1.02f + 4f));
            int b = Math.max(0, Math.round((c & 0xFF) * 0.76f));
            px[i] = Color.rgb(r, g, b);
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    private static Bitmap makeSharp(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] sp = new int[w * h];
        int[] dp = new int[w * h];
        src.getPixels(sp, 0, w, 0, 0, w, h);
        System.arraycopy(sp, 0, dp, 0, sp.length);
        for (int y = 1; y < h - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                int idx = y * w + x;
                int c = sp[idx];
                int n = sp[idx - w], s = sp[idx + w], l = sp[idx - 1], r = sp[idx + 1];
                int cr = clamp255(((c >> 16) & 0xFF) * 2 - (((n >> 16) & 0xFF) + ((s >> 16) & 0xFF) + ((l >> 16) & 0xFF) + ((r >> 16) & 0xFF)) / 4);
                int cg = clamp255(((c >> 8) & 0xFF) * 2 - (((n >> 8) & 0xFF) + ((s >> 8) & 0xFF) + ((l >> 8) & 0xFF) + ((r >> 8) & 0xFF)) / 4);
                int cb = clamp255((c & 0xFF) * 2 - ((n & 0xFF) + (s & 0xFF) + (l & 0xFF) + (r & 0xFF)) / 4);
                dp[idx] = Color.rgb(cr, cg, cb);
            }
        }
        return Bitmap.createBitmap(dp, w, h, Bitmap.Config.ARGB_8888);
    }

    private static Bitmap makeMangaHalftone(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] sp = new int[w * h];
        int[] dp = new int[w * h];
        src.getPixels(sp, 0, w, 0, 0, w, h);
        float[] lum = new float[w * h];
        for (int i = 0; i < sp.length; i++) {
            int c = sp[i];
            lum[i] = (0.2126f * ((c >> 16) & 0xFF) + 0.7152f * ((c >> 8) & 0xFF) + 0.0722f * (c & 0xFF)) / 255f;
        }
        final float cell = 6.0f;
        final float cos45 = 0.70710678f;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int idx = y * w + x;
                float edge = 0f;
                if (x > 0 && x < w - 1 && y > 0 && y < h - 1) {
                    float gx = -lum[idx - w - 1] + lum[idx - w + 1] - 2f * lum[idx - 1] + 2f * lum[idx + 1] - lum[idx + w - 1] + lum[idx + w + 1];
                    float gy = -lum[idx - w - 1] - 2f * lum[idx - w] - lum[idx - w + 1] + lum[idx + w - 1] + 2f * lum[idx + w] + lum[idx + w + 1];
                    edge = (float) Math.sqrt(gx * gx + gy * gy);
                }
                if (edge > 0.36f) {
                    dp[idx] = 0xFF101014;
                    continue;
                }
                float rx = (x * cos45 - y * cos45) / cell;
                float ry = (x * cos45 + y * cos45) / cell;
                float fx = rx - (float) Math.floor(rx) - 0.5f;
                float fy = ry - (float) Math.floor(ry) - 0.5f;
                float dist = (float) Math.sqrt(fx * fx + fy * fy);
                float darkness = Math.max(0f, Math.min(1f, 1f - lum[idx]));
                float rad = 0.48f * (float) Math.sqrt(darkness);
                dp[idx] = dist < rad ? 0xFF111115 : 0xFFF4F1EA; // crisp cream manga paper + ink
            }
        }
        return Bitmap.createBitmap(dp, w, h, Bitmap.Config.ARGB_8888);
    }

    private static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private void applySafeInsets() {
        View topBar = findViewById(R.id.showcaseTopBar);
        View dock = findViewById(R.id.showcaseBottomDock);
        final int tPad = topBar.getPaddingTop();
        final int bMargin = ((android.widget.FrameLayout.LayoutParams) dock.getLayoutParams()).bottomMargin;
        findViewById(R.id.showcaseRoot).setOnApplyWindowInsetsListener((v, insets) -> {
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
            android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) dock.getLayoutParams();
            lp.bottomMargin = bMargin + bottom;
            dock.setLayoutParams(lp);
            return insets;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (glBg != null) glBg.onResume();
        if (showcaseCanvas != null) showcaseCanvas.startLoop();
        if (sensorMgr != null) {
            if (rotSensor != null) sensorMgr.registerListener(this, rotSensor, SensorManager.SENSOR_DELAY_GAME);
            else if (accelSensor != null) sensorMgr.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_GAME);
        }
    }

    @Override
    protected void onPause() {
        if (sensorMgr != null) sensorMgr.unregisterListener(this);
        if (showcaseCanvas != null) showcaseCanvas.stopLoop();
        if (glBg != null) glBg.onPause();
        super.onPause();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (showcaseCanvas == null) return;
        if (event.sensor.getType() == Sensor.TYPE_GAME_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotMat, event.values);
            SensorManager.getOrientation(rotMat, orient);
            float pitch = (float) Math.toDegrees(orient[1]) * 0.28f;
            float roll = (float) Math.toDegrees(orient[2]) * 0.34f;
            showcaseCanvas.setSensorTilt(pitch, roll);
        } else if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            float roll = -event.values[0] * 1.4f;
            float pitch = (event.values[1] - 4.5f) * 1.1f;
            showcaseCanvas.setSensorTilt(pitch, roll);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override
    protected void onDestroy() {
        audio.release();
        if (sensorMgr != null) sensorMgr.unregisterListener(this);
        if (showcaseCanvas != null) showcaseCanvas.stopLoop();
        worker.shutdownNow();
        recycleQuiet(bmpLogoArrow);
        recycleQuiet(bmpLogoBar);
        recycleQuiet(bmpOrig);
        recycleQuiet(bmpEnh);
        recycleQuiet(bmpNoir);
        recycleQuiet(bmpAmber);
        recycleQuiet(bmpSharp);
        recycleQuiet(bmpManga);
        super.onDestroy();
    }

    private static void recycleQuiet(Bitmap b) {
        if (b != null && !b.isRecycled()) b.recycle();
    }
}
