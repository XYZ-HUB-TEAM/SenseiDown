package com.videofetch.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import java.util.Random;

/**
 * Lightweight, allocation-free drifting white snow particles for OLED obsidian backgrounds.
 * - Delta-time physics (consistent silky speed across 60Hz / 90Hz / 120Hz displays).
 * - 3-layer parallax depth (far faint micro-flakes, mid drifting flakes, near flakes with soft halo).
 * - Unified global wind gusts (dual slow wave, stronger on near parallax layers).
 * - Tab-switch & scroll breeze impulses with framerate-independent exponential damping.
 * - Shared sky state so Splash, Main, Settings, and Video Studio share one continuous snowfall.
 * - Reactive Splash boost (denser 82-flake sky) and subtle download-complete silver sparkle pulse.
 * - Automatically pauses when hidden or detached (0% CPU/battery in background).
 */
public class SnowBackgroundView extends View {
    private static final int CALM_COUNT = 74;
    private static final int SPLASH_COUNT = 112;
    private static final int MAX_COUNT = 128;

    private static final int STYLE_SNOW = 0;
    private static final int STYLE_EMBERS = 1;
    private static final int STYLE_STARS = 2;
    private static final int STYLE_RAIN = 3;

    private static final float[] LAYER_DEPTH = new float[]{0.35f, 0.70f, 1.20f};

    // Process-wide shared sky so navigating between screens continues the exact same snowfall
    private static final Object SKY_LOCK = new Object();
    private static boolean skyReady = false;
    private static long skyVersion = 0L;
    private static long skySavedAtNs = 0L;
    private static float skyWindTime = 0f;
    private static final float[] skyNx = new float[MAX_COUNT];
    private static final float[] skyNy = new float[MAX_COUNT];
    private static final int[] skyLayer = new int[MAX_COUNT];
    private static final float[] skyRDp = new float[MAX_COUNT];
    private static final float[] skySpeedYDp = new float[MAX_COUNT];
    private static final float[] skyDriftAmpDp = new float[MAX_COUNT];
    private static final float[] skyDriftSpeed = new float[MAX_COUNT];
    private static final float[] skyDriftPhase = new float[MAX_COUNT];
    private static final int[] skyBaseAlpha = new int[MAX_COUNT];
    private static final boolean[] skyHasHalo = new boolean[MAX_COUNT];
    private static final float[] skyShimmerPhase = new float[MAX_COUNT];
    private static final float[] skyShimmerSpeed = new float[MAX_COUNT];

    private final Paint flakePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rng = new Random();

    private final float[] x = new float[MAX_COUNT];
    private final float[] y = new float[MAX_COUNT];
    private final int[] layer = new int[MAX_COUNT];
    private final float[] rDp = new float[MAX_COUNT];
    private final float[] speedYDp = new float[MAX_COUNT];
    private final float[] driftAmpDp = new float[MAX_COUNT];
    private final float[] driftSpeed = new float[MAX_COUNT];
    private final float[] driftPhase = new float[MAX_COUNT];
    private final int[] baseAlpha = new int[MAX_COUNT];
    private final boolean[] hasHalo = new boolean[MAX_COUNT];
    private final float[] shimmerPhase = new float[MAX_COUNT];
    private final float[] shimmerSpeed = new float[MAX_COUNT];

    private float density = 1f;
    private int viewW = 0;
    private int viewH = 0;
    private boolean initialized = false;
    private boolean running = true;
    private boolean splashMode = false;
    private long lastNs = 0L;
    private long localAppliedVersion = -1L;

    private float windTime = 0f;
    private float impulseX = 0f; // px/s
    private float impulseY = 0f; // px/s
    private float glowEnergy = 0f; // 1.0 -> 0.0 after download completion
    private int styleMode = STYLE_SNOW;
    private int densityPct = 100;
    private long lastPrefCheckMs = 0L;

    public SnowBackgroundView(Context context) {
        super(context);
        init();
    }

    public SnowBackgroundView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public SnowBackgroundView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        density = getResources().getDisplayMetrics().density;
        flakePaint.setStyle(Paint.Style.FILL);
        flakePaint.setColor(0xFFFFFFFF);
        flakePaint.setStrokeCap(Paint.Cap.ROUND);
        haloPaint.setStyle(Paint.Style.FILL);
        haloPaint.setColor(0xFFFFFFFF);
        reloadPreferences();
    }

    public void reloadPreferences() {
        Context ctx = getContext();
        if (ctx == null) return;
        String s = AppSettings.getParticleStyle(ctx);
        int next = "embers".equals(s) ? STYLE_EMBERS
                : "stars".equals(s) ? STYLE_STARS
                : "rain".equals(s) ? STYLE_RAIN : STYLE_SNOW;
        this.styleMode = next;
        this.densityPct = AppSettings.getParticleDensity(ctx);
        this.lastPrefCheckMs = System.currentTimeMillis();
        if (getVisibility() == VISIBLE && getWindowVisibility() == VISIBLE) {
            postInvalidateOnAnimation();
        }
    }

    public void setSplashMode(boolean enabled) {
        this.splashMode = enabled;
        if (initialized && running && getVisibility() == VISIBLE) {
            postInvalidateOnAnimation();
        }
    }

    public void setRunning(boolean active) {
        if (this.running == active) return;
        if (!active && initialized) {
            saveSkyState();
        }
        this.running = active;
        this.lastNs = 0L;
        if (active) {
            syncFromSharedSky();
            if (getVisibility() == VISIBLE && getWindowVisibility() == VISIBLE) {
                postInvalidateOnAnimation();
            }
        }
    }

    /**
     * Adds a horizontal/vertical breeze push (in dp/s), scaled by parallax depth and smoothly damped.
     * Used for tab-switch glide and subtle scroll parallax.
     */
    public void addBreezeImpulse(float vxDpPerSec, float vyDpPerSec) {
        if (!running || viewW <= 0) return;
        float maxVx = 320f * density;
        float maxVy = 140f * density;
        impulseX = clamp(impulseX + vxDpPerSec * density, -maxVx, maxVx);
        impulseY = clamp(impulseY + vyDpPerSec * density, -maxVy, maxVy);
    }

    /**
     * Subtle celebratory silver shimmer & gentle speed-up when a download completes (~2.4s smooth ease).
     */
    public void triggerDownloadCompleteGlow() {
        glowEnergy = 1.0f;
        addBreezeImpulse(28f, -18f);
        if (running && getVisibility() == VISIBLE && getWindowVisibility() == VISIBLE) {
            postInvalidateOnAnimation();
        }
    }

    /**
     * Saves this view's flake positions & wind phase so the next screen continues the same sky seamlessly.
     */
    public void saveSkyState() {
        if (!initialized || viewW <= 0 || viewH <= 0) return;
        float invW = 1f / viewW;
        float invH = 1f / viewH;
        synchronized (SKY_LOCK) {
            for (int i = 0; i < MAX_COUNT; i++) {
                skyNx[i] = x[i] * invW;
                skyNy[i] = y[i] * invH;
                skyLayer[i] = layer[i];
                skyRDp[i] = rDp[i];
                skySpeedYDp[i] = speedYDp[i];
                skyDriftAmpDp[i] = driftAmpDp[i];
                skyDriftSpeed[i] = driftSpeed[i];
                skyDriftPhase[i] = driftPhase[i];
                skyBaseAlpha[i] = baseAlpha[i];
                skyHasHalo[i] = hasHalo[i];
                skyShimmerPhase[i] = shimmerPhase[i];
                skyShimmerSpeed[i] = shimmerSpeed[i];
            }
            skyWindTime = windTime;
            skySavedAtNs = System.nanoTime();
            skyVersion++;
            localAppliedVersion = skyVersion;
            skyReady = true;
        }
    }

    /**
     * Restores flake positions from the shared sky if another screen saved a newer snapshot,
     * advancing smoothly by elapsed wall time (clamped to <= 1.8s).
     */
    public void syncFromSharedSky() {
        if (viewW <= 0 || viewH <= 0) return;
        synchronized (SKY_LOCK) {
            if (!skyReady || skyVersion == localAppliedVersion) return;
            long nowNs = System.nanoTime();
            float elapsed = skySavedAtNs > 0L ? (nowNs - skySavedAtNs) / 1_000_000_000f : 0f;
            if (elapsed < 0f) elapsed = 0f;
            if (elapsed > 1.8f) elapsed = 1.8f;

            windTime = skyWindTime + elapsed;
            float gust = computeWindGust(windTime);
            float pad = 16f * density;

            for (int i = 0; i < MAX_COUNT; i++) {
                layer[i] = skyLayer[i];
                rDp[i] = skyRDp[i];
                speedYDp[i] = skySpeedYDp[i];
                driftAmpDp[i] = skyDriftAmpDp[i];
                driftSpeed[i] = skyDriftSpeed[i];
                driftPhase[i] = skyDriftPhase[i] + driftSpeed[i] * elapsed;
                baseAlpha[i] = skyBaseAlpha[i];
                hasHalo[i] = skyHasHalo[i];
                shimmerPhase[i] = skyShimmerPhase[i] + skyShimmerSpeed[i] * elapsed;
                shimmerSpeed[i] = skyShimmerSpeed[i];

                float depth = LAYER_DEPTH[layer[i]];
                float px = skyNx[i] * viewW + gust * 22f * density * depth * elapsed;
                float py = skyNy[i] * viewH + speedYDp[i] * density * elapsed;

                float spanW = viewW + pad * 2f;
                if (spanW > 0f) {
                    px = ((px + pad) % spanW + spanW) % spanW - pad;
                }
                float spanH = viewH + pad * 2f;
                if (spanH > 0f) {
                    py = ((py + pad) % spanH + spanH) % spanH - pad;
                }
                x[i] = px;
                y[i] = py;
            }
            localAppliedVersion = skyVersion;
            initialized = true;
        }
    }

    private void seedAllOrSync() {
        density = getResources().getDisplayMetrics().density;
        synchronized (SKY_LOCK) {
            if (skyReady) {
                syncFromSharedSky();
                return;
            }
        }
        for (int i = 0; i < MAX_COUNT; i++) {
            seedFlake(i, true);
        }
        initialized = true;
        saveSkyState();
    }

    private void seedFlake(int i, boolean randomY) {
        // 3 depth buckets: 0 = far (45%), 1 = mid (35%), 2 = near (20%)
        float roll = rng.nextFloat();
        int lyr = roll < 0.45f ? 0 : (roll < 0.80f ? 1 : 2);
        layer[i] = lyr;

        x[i] = rng.nextFloat() * viewW;
        y[i] = randomY ? (rng.nextFloat() * viewH) : (-rng.nextFloat() * 40f * density - 6f * density);
        driftPhase[i] = rng.nextFloat() * (float) (Math.PI * 2.0);
        shimmerPhase[i] = rng.nextFloat() * (float) (Math.PI * 2.0);
        shimmerSpeed[i] = 1.2f + rng.nextFloat() * 1.4f;

        if (lyr == 0) {
            rDp[i] = 0.7f + rng.nextFloat() * 0.6f;
            speedYDp[i] = 14f + rng.nextFloat() * 14f;
            driftAmpDp[i] = 6f + rng.nextFloat() * 8f;
            driftSpeed[i] = 0.55f + rng.nextFloat() * 0.45f;
            baseAlpha[i] = 36 + rng.nextInt(44); // ~14% - 31%
            hasHalo[i] = false;
        } else if (lyr == 1) {
            rDp[i] = 1.25f + rng.nextFloat() * 0.85f;
            speedYDp[i] = 24f + rng.nextFloat() * 20f;
            driftAmpDp[i] = 10f + rng.nextFloat() * 12f;
            driftSpeed[i] = 0.70f + rng.nextFloat() * 0.60f;
            baseAlpha[i] = 74 + rng.nextInt(60); // ~29% - 52%
            hasHalo[i] = false;
        } else {
            rDp[i] = 2.1f + rng.nextFloat() * 1.15f;
            speedYDp[i] = 38f + rng.nextFloat() * 26f;
            driftAmpDp[i] = 14f + rng.nextFloat() * 16f;
            driftSpeed[i] = 0.85f + rng.nextFloat() * 0.75f;
            baseAlpha[i] = 115 + rng.nextInt(70); // ~45% - 72%
            hasHalo[i] = true;
        }
    }

    private static float computeWindGust(float t) {
        // Two slow incommensurate waves create organic builds, calm pauses, and gentle direction shifts
        return (float) (Math.sin(t * 0.34) * 0.62 + Math.sin(t * 0.17 + 1.35) * 0.38);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        viewW = w;
        viewH = h;
        if (w > 0 && h > 0) {
            if (!initialized) {
                seedAllOrSync();
            } else if (oldw > 0 && oldh > 0) {
                float sx = (float) w / oldw;
                float sy = (float) h / oldh;
                for (int i = 0; i < MAX_COUNT; i++) {
                    x[i] *= sx;
                    y[i] *= sy;
                }
            }
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && running) {
            lastNs = 0L;
            syncFromSharedSky();
            postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && running) {
            lastNs = 0L;
            syncFromSharedSky();
            postInvalidateOnAnimation();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (initialized) {
            saveSkyState();
        }
        lastNs = 0L;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!initialized || viewW <= 0 || viewH <= 0) return;

        long now = System.nanoTime();
        float dt = lastNs == 0L ? 0.016f : (now - lastNs) / 1_000_000_000f;
        if (dt > 0.05f) dt = 0.05f;
        if (dt < 0f) dt = 0.016f;
        lastNs = now;

        float d = density;
        float pad = 16f * d;
        // Pick up Settings changes smoothly when returning to any screen
        long nowMs = System.currentTimeMillis();
        if (nowMs - lastPrefCheckMs > 1200L) {
            lastPrefCheckMs = nowMs;
            String s = AppSettings.getParticleStyle(getContext());
            styleMode = "embers".equals(s) ? STYLE_EMBERS
                    : "stars".equals(s) ? STYLE_STARS
                    : "rain".equals(s) ? STYLE_RAIN : STYLE_SNOW;
            densityPct = AppSettings.getParticleDensity(getContext());
        }
        int baseCnt = splashMode ? SPLASH_COUNT : CALM_COUNT;
        boolean lite = AppSettings.isLiteMode(getContext());
        int activeCount = Math.max(12, Math.min(lite ? 28 : MAX_COUNT, Math.round(baseCnt * (densityPct / 100f))));
        final int curStyle = styleMode;

        // Smoothstep envelope for download-complete sparkle glow
        float g = glowEnergy;
        float glow = g * g * (3f - 2f * g);

        float speedMult = (splashMode ? 1.18f : 1.0f) + glow * 0.65f;
        float globalWindPx = computeWindGust(windTime) * 23f * d;
        float curImpX = impulseX;
        float curImpY = impulseY;

        for (int i = 0; i < activeCount; i++) {
            float fx = x[i];
            float fy = y[i];
            float r = rDp[i] * d;
            int lyr = layer[i];
            float depth = LAYER_DEPTH[lyr];

            int a = baseAlpha[i];
            if (curStyle == STYLE_STARS) {
                float tw = 0.28f + 0.72f * (0.5f + 0.5f * (float) Math.sin(shimmerPhase[i] * 1.15f));
                a = Math.min(240, Math.round((a + 28) * tw));
            } else if (curStyle == STYLE_EMBERS) {
                float fl = 0.72f + 0.28f * (float) Math.sin(shimmerPhase[i] * 2.2f);
                a = Math.min(245, Math.round((a + 32) * fl));
            } else if (curStyle == STYLE_RAIN) {
                a = Math.min(215, Math.round(a * 0.88f + 22f));
            } else if (splashMode) {
                float breathe = 0.90f + 0.14f * (float) Math.sin(shimmerPhase[i]);
                a = Math.min(230, Math.round(a * breathe * (i >= CALM_COUNT ? 0.88f : 1.08f)));
            }
            if (glow > 0.005f) {
                float glint = 0.55f + 0.45f * (float) Math.sin(shimmerPhase[i] * 2.4f);
                a = Math.min(248, a + Math.round(glow * glint * (lyr == 2 ? 78f : 56f)));
            }

            if (curStyle == STYLE_EMBERS) {
                int emberRgb = (lyr == 2) ? 0xFFFDE68A : (lyr == 1 ? 0xFFFB923C : 0xFFEA580C);
                if (!lite) {
                    int haloRgb = (lyr == 2) ? 0xFFFF7A18 : 0xFFDC2626;
                    haloPaint.setColor(haloRgb);
                    haloPaint.setAlpha(Math.min(110, (a / 3) + Math.round(glow * 30f)));
                    canvas.drawCircle(fx, fy, r * (lyr == 2 ? 2.9f : 2.1f), haloPaint);
                }
                flakePaint.setColor(emberRgb);
                flakePaint.setAlpha(a);
                canvas.drawCircle(fx, fy, r * 0.92f, flakePaint);
            } else if (curStyle == STYLE_RAIN) {
                int rainRgb = (lyr == 2) ? 0xFFE0F2FE : (lyr == 1 ? 0xFFBAE6FD : 0xFF93C5FD);
                float len = (10f + lyr * 8.5f) * d;
                float slant = len * 0.24f;
                flakePaint.setColor(rainRgb);
                flakePaint.setAlpha(a);
                flakePaint.setStrokeWidth((0.75f + lyr * 0.42f) * d);
                canvas.drawLine(fx, fy, fx - slant, fy + len, flakePaint);
            } else if (curStyle == STYLE_STARS) {
                int starRgb = (i % 5 == 0) ? 0xFFBAE6FD : 0xFFFFFFFF;
                if (lyr == 2 && a > 120) {
                    haloPaint.setColor(starRgb);
                    haloPaint.setAlpha(Math.min(90, a / 3));
                    canvas.drawCircle(fx, fy, r * 2.5f, haloPaint);
                    // Crisp subtle 4-point star glint on brightest near stars
                    float arm = r * 3.1f;
                    flakePaint.setColor(starRgb);
                    flakePaint.setAlpha(Math.round(a * 0.65f));
                    flakePaint.setStrokeWidth(0.75f * d);
                    canvas.drawLine(fx - arm, fy, fx + arm, fy, flakePaint);
                    canvas.drawLine(fx, fy - arm, fx, fy + arm, flakePaint);
                }
                flakePaint.setColor(starRgb);
                flakePaint.setAlpha(a);
                canvas.drawCircle(fx, fy, r * 0.85f, flakePaint);
            } else {
                haloPaint.setColor(0xFFFFFFFF);
                flakePaint.setColor(0xFFFFFFFF);
                if (!lite && hasHalo[i]) {
                    float haloScale = 2.35f + glow * 0.85f;
                    int haloAlpha = Math.min(95, (a / 5) + Math.round(glow * 34f));
                    haloPaint.setAlpha(haloAlpha);
                    canvas.drawCircle(fx, fy, r * haloScale, haloPaint);
                } else if (!lite && glow > 0.08f && lyr == 1) {
                    haloPaint.setAlpha(Math.round(glow * 26f));
                    canvas.drawCircle(fx, fy, r * 2.3f, haloPaint);
                }
                flakePaint.setAlpha(a);
                canvas.drawCircle(fx, fy, r, flakePaint);
            }

            if (running) {
                driftPhase[i] += driftSpeed[i] * dt;
                shimmerPhase[i] += shimmerSpeed[i] * dt * (1f + glow * 1.4f);

                float localSway = (float) Math.sin(driftPhase[i]) * driftAmpDp[i] * d;
                float vx, vy;
                if (curStyle == STYLE_EMBERS) {
                    // Rising turbulent warm embers
                    vx = localSway * 1.45f + globalWindPx * 0.7f * depth + curImpX * depth;
                    vy = -speedYDp[i] * d * 1.25f * speedMult + curImpY * depth;
                } else if (curStyle == STYLE_RAIN) {
                    // Fast crisp diagonal cyber-rain
                    vx = -48f * d * depth + curImpX * depth;
                    vy = (210f + lyr * 115f) * d * speedMult + curImpY * depth;
                } else if (curStyle == STYLE_STARS) {
                    // Ultra-calm deep-space orbital drift
                    vx = (globalWindPx * 0.16f + localSway * 0.15f) * depth + curImpX * 0.35f * depth;
                    vy = speedYDp[i] * 0.14f * d * speedMult + curImpY * 0.35f * depth;
                } else {
                    vx = localSway + globalWindPx * depth + curImpX * depth;
                    vy = speedYDp[i] * d * speedMult + curImpY * depth;
                }

                fx += vx * dt;
                fy += vy * dt;

                if (fx < -pad) fx = viewW + pad;
                else if (fx > viewW + pad) fx = -pad;

                if (curStyle == STYLE_EMBERS && fy < -pad) {
                    x[i] = fx;
                    seedFlake(i, false);
                    y[i] = viewH + pad + rng.nextFloat() * 20f * d;
                } else if (curStyle != STYLE_EMBERS && fy > viewH + pad) {
                    x[i] = fx;
                    seedFlake(i, false);
                } else {
                    if (fy < -pad * 2f) fy = viewH + pad;
                    else if (fy > viewH + pad * 2f) fy = -pad;
                    x[i] = fx;
                    y[i] = fy;
                }
            }
        }

        if (running) {
            windTime += dt * (splashMode ? 1.25f : 1.0f);
            float damp = (float) Math.exp(-5.2 * dt);
            impulseX *= damp;
            impulseY *= damp;
            if (Math.abs(impulseX) < 0.5f) impulseX = 0f;
            if (Math.abs(impulseY) < 0.5f) impulseY = 0f;
            if (glowEnergy > 0f) {
                glowEnergy -= dt * 0.42f;
                if (glowEnergy < 0f) glowEnergy = 0f;
            }
        }

        if (running && getVisibility() == VISIBLE && getWindowVisibility() == VISIBLE) {
            postInvalidateOnAnimation();
        }
    }
}
