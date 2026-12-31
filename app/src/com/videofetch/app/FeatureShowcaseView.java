package com.videofetch.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.Random;

/**
 * High-precision native 3D cinema engine for Sensei Down's Features Tour.
 *
 * Includes:
 * - True (x, y, z) perspective-projected 3D wireframe icosahedron + orbital particle sphere
 * - Animated 3D wave terrain mesh along the OLED horizon floor
 * - Extruded thick-bezel titanium glass slabs with tilt-tracking specular glare & anamorphic lens flare
 * - Momentum-inertia camera orbit + pinch-to-zoom (0.78x - 1.45x) + auto-breathing dolly
 * - Warp-speed hyperspace transition streaks + subtle RGB chromatic split flash
 * - Live FPS counter & cinema camera telemetry HUD
 * - 8 deeply choreographed chapters using real bitmaps, real computed histograms, and real benchmarks
 */
public class FeatureShowcaseView extends View {
    public static final int CHAPTER_COUNT = 8;
    public static final String[] CHAPTER_LABELS = {
            "INTRO",
            "DOWNLOADER",
            "CLIP TRIM",
            "VIDEO STUDIO",
            "IMAGE STUDIO",
            "VULKAN AI",
            "PLAYER",
            "UPDATER"
    };
    public static final long[] CHAPTER_DURATIONS_MS = {
            4600L, // 01 3D Monolith Logo + Geodesic Core
            6500L, // 02 Turbo Downloader + Packet Streams + Area Sparkline
            5800L, // 03 Filmstrip Deck w/ Real Frames + Levitating Cut
            6600L, // 04 Optical Flow + 18-Tap Chromatic Blur + Shutter Gauge
            7000L, // 05 5-Card 3D Filter Cylinder + Real RGB/Luma Histogram
            8600L, // 06 Vulkan AI Hero + Leader-Line Loupes + Cache Bars
            6000L, // 07 Cylindrical 3D Cover-Flow + Stereo EQ + PiP
            6000L  // 08 Armored Modal + Spark Burst + Emerald Shockwave Check
    };
    private static final long TRANSITION_MS = 680L;

    // Real icosahedron vertices & exact 30 edges (golden ratio)
    private static final float[][] ICO_VERTS = buildIcoVerts();
    private static final int[][] TRUE_ICO_EDGES = buildTrueIcoEdges();

    private static float[][] buildIcoVerts() {
        float phi = (1f + (float) Math.sqrt(5.0)) * 0.5f;
        float inv = 1f / (float) Math.sqrt(1f + phi * phi);
        float a = inv, b = phi * inv;
        return new float[][]{
                {-a,  b,  0}, { a,  b,  0}, {-a, -b,  0}, { a, -b,  0},
                { 0, -a,  b}, { 0,  a,  b}, { 0, -a, -b}, { 0,  a, -b},
                { b,  0, -a}, { b,  0,  a}, {-b,  0, -a}, {-b,  0,  a}
        };
    }

    // Properly derived exact 30 icosahedron edges (distance ~= 2a)
    private static int[][] buildTrueIcoEdges() {
        int[][] tmp = new int[32][2];
        int k = 0;
        for (int i = 0; i < ICO_VERTS.length; i++) {
            for (int j = i + 1; j < ICO_VERTS.length; j++) {
                float dx = ICO_VERTS[i][0] - ICO_VERTS[j][0];
                float dy = ICO_VERTS[i][1] - ICO_VERTS[j][1];
                float dz = ICO_VERTS[i][2] - ICO_VERTS[j][2];
                float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (dist > 0.9f && dist < 1.18f && k < tmp.length) {
                    tmp[k][0] = i;
                    tmp[k][1] = j;
                    k++;
                }
            }
        }
        int[][] out = new int[k][2];
        System.arraycopy(tmp, 0, out, 0, k);
        return out;
    }

    public interface Callback {
        void onStateChanged(int chapter, float chapterProgress, boolean playing, float speed);
        void onGlUpdate(float rotX, float rotY, int chapter, float transT, float zoom);
        void onTouchRipple(float normX, float normY);
        void onSfx(int sfxKind);
        void onToggleCleanHud();
    }

    private Callback callback;
    private float d = 2.6f;

    // Playback state
    private int chapter = 0;
    private int prevChapter = -1;
    private long chapterElapsedMs = 0L;
    private long transElapsedMs = TRANSITION_MS;
    private long globalTimeMs = 0L;
    private long lastFrameNs = 0L;
    private boolean playing = true;
    private float speed = 1.0f;
    private boolean running = false;
    private float fpsSmoothed = 60f;
    private int lastBeatMask = 0;

    // Momentum-inertia 3D orbit camera + phone gyro tilt + pinch-zoom + wipe scrub
    private float tiltX = 0f, tiltY = 0f;
    private float sensorX = 0f, sensorY = 0f;
    private float velX = 0f, velY = 0f;
    private float zoom = 1.0f, targetZoom = 1.0f;
    private float manualWipe = 0.5f;
    private boolean userScrubbingWipe = false;
    private float downX = 0f, downY = 0f, lastMoveX = 0f, lastMoveY = 0f;
    private long lastTapMs = 0L;
    private long lastRippleEmitMs = 0L;
    private boolean dragging = false;
    private boolean scaling = false;
    private ScaleGestureDetector scaleDetector;

    // Real images & real per-channel R/G/B pixel histograms
    private Bitmap bmpLogoArrow, bmpLogoBar;
    private Bitmap bmpOrig, bmpEnh;
    private Bitmap bmpNoir, bmpAmber, bmpSharp, bmpManga;
    private float[][][] realRgbHists; // [5][3][32] normalized R/G/B histograms

    // Exact 20 triangular faces of the regular icosahedron (for solid Lambert lighting!)
    private static final int[][] ICO_FACES = buildIcoFaces();

    private static int[][] buildIcoFaces() {
        int[][] tmp = new int[20][3];
        int k = 0;
        for (int i = 0; i < ICO_VERTS.length; i++) {
            for (int j = i + 1; j < ICO_VERTS.length; j++) {
                if (!isIcoEdge(i, j)) continue;
                for (int m = j + 1; m < ICO_VERTS.length; m++) {
                    if (isIcoEdge(i, m) && isIcoEdge(j, m) && k < 20) {
                        tmp[k][0] = i;
                        tmp[k][1] = j;
                        tmp[k][2] = m;
                        k++;
                    }
                }
            }
        }
        int[][] out = new int[k][3];
        System.arraycopy(tmp, 0, out, 0, k);
        return out;
    }

    private static boolean isIcoEdge(int a, int b) {
        float dx = ICO_VERTS[a][0] - ICO_VERTS[b][0];
        float dy = ICO_VERTS[a][1] - ICO_VERTS[b][1];
        float dz = ICO_VERTS[a][2] - ICO_VERTS[b][2];
        float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        return dist > 0.9f && dist < 1.18f;
    }

    // Reused rendering tools (zero GC churn inside onDraw!)
    private final Camera cam = new Camera();
    private final Matrix mat = new Matrix();
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pMono = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rf = new RectF();
    private final Rect srcRect = new Rect();
    private final Path clipPath = new Path();
    private final Path linePath = new Path();
    private final Path checkPath = new Path();
    private final Path checkSubPath = new Path();
    private final PathMeasure pathMeasure = new PathMeasure();
    private final Path triPath = new Path();
    private final int[] faceOrder = new int[20];
    private final float[] faceZ = new float[20];
    private final float[][] projIco = new float[12][3];
    private final float[] tmpPt = new float[3];

    // Lean particle counts for locked 60 FPS on low-end GPUs
    private static final int STAR_COUNT = 34;
    private final float[] sx = new float[STAR_COUNT];
    private final float[] sy = new float[STAR_COUNT];
    private final float[] sz = new float[STAR_COUNT];
    private final float[] sr = new float[STAR_COUNT];

    private static final int STREAK_COUNT = 18;
    private final float[] stAng = new float[STREAK_COUNT];
    private final float[] stRad = new float[STREAK_COUNT];
    private final float[] stLen = new float[STREAK_COUNT];

    private static final int ORB_COUNT = 14;
    private final float[] orbLat = new float[ORB_COUNT];
    private final float[] orbLon = new float[ORB_COUNT];
    private final float[] orbSpd = new float[ORB_COUNT];
    private final float[] orbRad = new float[ORB_COUNT];

    private static final int SPARK_COUNT = 18;
    private final float[] spkVx = new float[SPARK_COUNT];
    private final float[] spkVy = new float[SPARK_COUNT];
    private final float[] spkLife = new float[SPARK_COUNT];

    public FeatureShowcaseView(Context ctx) {
        super(ctx);
        init(ctx);
    }

    public FeatureShowcaseView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        init(ctx);
    }

    private void init(Context ctx) {
        d = getResources().getDisplayMetrics().density;
        cam.setLocation(0f, 0f, -20f * d);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        pDash.setStyle(Paint.Style.STROKE);
        pDash.setStrokeWidth(1.1f * d);
        pDash.setPathEffect(new DashPathEffect(new float[]{4f * d, 4f * d}, 0f));
        pText.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        pMono.setTypeface(Typeface.MONOSPACE);

        Random rng = new Random(9801L);
        for (int i = 0; i < STAR_COUNT; i++) {
            sx[i] = rng.nextFloat();
            sy[i] = rng.nextFloat();
            sz[i] = 0.2f + rng.nextFloat() * 1.0f;
            sr[i] = (0.6f + rng.nextFloat() * 1.5f) * d;
        }
        for (int i = 0; i < STREAK_COUNT; i++) {
            stAng[i] = rng.nextFloat() * (float) (Math.PI * 2.0);
            stRad[i] = 0.12f + rng.nextFloat() * 0.45f;
            stLen[i] = 0.09f + rng.nextFloat() * 0.26f;
        }
        for (int i = 0; i < ORB_COUNT; i++) {
            orbLat[i] = (rng.nextFloat() - 0.5f) * 2.1f;
            orbLon[i] = rng.nextFloat() * (float) (Math.PI * 2.0);
            orbSpd[i] = (0.35f + rng.nextFloat() * 0.65f) * (rng.nextBoolean() ? 1f : -1f);
            orbRad[i] = 0.85f + rng.nextFloat() * 0.52f;
        }
        for (int i = 0; i < SPARK_COUNT; i++) {
            double ang = rng.nextDouble() * Math.PI * 2.0;
            float mag = 0.35f + rng.nextFloat() * 0.9f;
            spkVx[i] = (float) Math.cos(ang) * mag;
            spkVy[i] = (float) Math.sin(ang) * mag;
            spkLife[i] = 0.4f + rng.nextFloat() * 0.6f;
        }

        scaleDetector = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                scaling = true;
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                targetZoom = clamp(targetZoom * detector.getScaleFactor(), 0.78f, 1.45f);
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector detector) {
                scaling = false;
            }
        });
    }

    public void setCallback(Callback cb) {
        this.callback = cb;
    }

    public void setLogoBitmaps(Bitmap arrow, Bitmap bar) {
        this.bmpLogoArrow = arrow;
        this.bmpLogoBar = bar;
        postInvalidate();
    }

    public void setBaseBitmaps(Bitmap orig, Bitmap enh) {
        this.bmpOrig = orig;
        this.bmpEnh = enh;
        postInvalidate();
    }

    public void setSensorTilt(float pitchDeg, float rollDeg) {
        this.sensorX = clamp(pitchDeg, -14f, 14f);
        this.sensorY = clamp(rollDeg, -18f, 18f);
    }

    public void setFilterBitmaps(Bitmap noir, Bitmap amber, Bitmap sharp, Bitmap manga, float[][][] rgbHists) {
        this.bmpNoir = noir;
        this.bmpAmber = amber;
        this.bmpSharp = sharp;
        this.bmpManga = manga;
        this.realRgbHists = rgbHists;
        postInvalidate();
    }

    public void startLoop() {
        running = true;
        lastFrameNs = 0L;
        invalidate();
    }

    public void stopLoop() {
        running = false;
    }

    public void togglePlayPause() {
        playing = !playing;
        emitState();
        invalidate();
    }

    public void cycleSpeed() {
        if (speed < 0.9f) speed = 1.0f;
        else if (speed < 1.25f) speed = 1.5f;
        else speed = 0.7f;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        emitState();
    }

    public void resetCamera() {
        targetZoom = 1f;
        velX = 0f;
        velY = 0f;
        tiltX = 0f;
        tiltY = 0f;
    }

    public void goToChapter(int idx, boolean withHaptic) {
        int next = ((idx % CHAPTER_COUNT) + CHAPTER_COUNT) % CHAPTER_COUNT;
        if (next == chapter && chapterElapsedMs < 200L) return;
        prevChapter = chapter;
        chapter = next;
        chapterElapsedMs = 0L;
        transElapsedMs = 0L;
        lastBeatMask = 0;
        userScrubbingWipe = false;
        targetZoom = 1.0f;
        if (withHaptic) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (callback != null) callback.onSfx(ShowcaseAudio.SFX_WHOOSH);
        }
        emitState();
        invalidate();
    }

    public void nextChapter() {
        goToChapter(chapter + 1, true);
    }

    public void prevChapter() {
        goToChapter(chapter - 1, true);
    }

    private void emitState() {
        if (callback != null) {
            float prog = Math.min(1f, (float) chapterElapsedMs / (float) CHAPTER_DURATIONS_MS[chapter]);
            callback.onStateChanged(chapter, prog, playing, speed);
        }
    }

    private void fireBeat(int bit) {
        if ((lastBeatMask & bit) != 0) return;
        lastBeatMask |= bit;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        if (callback != null) {
            if (bit == 1) callback.onSfx(ShowcaseAudio.SFX_LOCK);
            else if (bit == 16) callback.onSfx(ShowcaseAudio.SFX_VERIFY);
            else callback.onSfx(ShowcaseAudio.SFX_SNAP);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        scaleDetector.onTouchEvent(ev);
        if (scaling || ev.getPointerCount() > 1) return true;

        int action = ev.getActionMasked();
        float x = ev.getX();
        float y = ev.getY();
        float w = Math.max(1f, getWidth());
        float h = Math.max(1f, getHeight());

        if (action == MotionEvent.ACTION_DOWN) {
            downX = x;
            downY = y;
            lastMoveX = x;
            lastMoveY = y;
            dragging = false;
            if (callback != null) {
                callback.onTouchRipple(x / w, y / h);
                callback.onSfx(ShowcaseAudio.SFX_RIPPLE);
            }
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            float dx = x - downX;
            float dy = y - downY;
            if (!dragging && (dx * dx + dy * dy) > (8f * d) * (8f * d)) {
                dragging = true;
            }
            if (dragging) {
                long nowMs = System.currentTimeMillis();
                if (callback != null && nowMs - lastRippleEmitMs > 180L) {
                    lastRippleEmitMs = nowMs;
                    callback.onTouchRipple(x / w, y / h);
                }
                float sdx = x - lastMoveX;
                float sdy = y - lastMoveY;
                if (chapter == 5) {
                    // Chapter 06 (Vulkan AI): drag horizontally to scrub wipe!
                    userScrubbingWipe = true;
                    float plateW = Math.min(w - 56f * d, 286f * d) * zoom;
                    float left = (w - plateW) * 0.5f;
                    manualWipe = clamp((x - left) / plateW, 0.04f, 0.96f);
                    tiltY = clamp(tiltY + sdx * 0.045f, -14f, 14f);
                    tiltX = clamp(tiltX - sdy * 0.035f, -10f, 10f);
                    velY = sdx * 0.14f;
                    velX = -sdy * 0.10f;
                } else {
                    tiltY = clamp(tiltY + sdx * 0.095f, -28f, 28f);
                    tiltX = clamp(tiltX - sdy * 0.075f, -18f, 18f);
                    velY = sdx * 0.38f;
                    velX = -sdy * 0.28f;
                }
                lastMoveX = x;
                lastMoveY = y;
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (!dragging && action == MotionEvent.ACTION_UP) {
                long now = System.currentTimeMillis();
                if (now - lastTapMs < 260L && x >= w * 0.22f && x <= w * 0.78f) {
                    if (Math.abs(targetZoom - 1f) > 0.05f) targetZoom = 1f;
                    else togglePlayPause();
                    lastTapMs = 0L;
                } else {
                    lastTapMs = now;
                    if (x < w * 0.21f) prevChapter();
                    else if (x > w * 0.79f) nextChapter();
                    else if (callback != null) callback.onToggleCleanHud();
                }
            }
            dragging = false;
            return true;
        }
        return super.onTouchEvent(ev);
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long nowNs = System.nanoTime();
        long rawDt = (lastFrameNs == 0L) ? 16L : Math.min(48L, Math.max(1L, (nowNs - lastFrameNs) / 1_000_000L));
        lastFrameNs = nowNs;
        float instFps = 1000f / Math.max(1f, rawDt);
        fpsSmoothed += (instFps - fpsSmoothed) * 0.08f;

        // Momentum-inertia physics + gentle spring return when released
        float dtSec = rawDt * 0.001f;
        if (!dragging) {
            tiltY += velY * dtSec * 8f;
            tiltX += velX * dtSec * 8f;
            float damp = (float) Math.exp(-rawDt * 0.0055);
            velY *= damp;
            velX *= damp;
            float ret = (float) Math.exp(-rawDt * 0.0032);
            tiltY *= ret;
            tiltX *= ret;
        }
        zoom += (targetZoom - zoom) * (1f - (float) Math.exp(-rawDt * 0.01));

        // Cinematic auto-breathing dolly orbit + phone gyro sensor + inertia drag!
        double tSec = globalTimeMs * 0.001;
        float camRotY = clamp(tiltY + sensorY + (float) Math.sin(tSec * 0.70) * 6.0f, -34f, 34f);
        float camRotX = clamp(tiltX + sensorX + (float) Math.cos(tSec * 0.54) * 2.8f, -22f, 22f);

        globalTimeMs += Math.round(rawDt * (playing ? speed : 0.42f));
        if (transElapsedMs < TRANSITION_MS) {
            transElapsedMs = Math.min(TRANSITION_MS, transElapsedMs + rawDt);
        }
        if (playing) {
            chapterElapsedMs += Math.round(rawDt * speed);
            if (chapterElapsedMs >= CHAPTER_DURATIONS_MS[chapter]) {
                prevChapter = chapter;
                chapter = (chapter + 1) % CHAPTER_COUNT;
                chapterElapsedMs = 0L;
                transElapsedMs = 0L;
                lastBeatMask = 0;
                userScrubbingWipe = false;
                targetZoom = 1f;
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                if (callback != null) callback.onSfx(ShowcaseAudio.SFX_WHOOSH);
            }
        }
        emitState();

        float transT = easeOutCubic(clamp((float) transElapsedMs / (float) TRANSITION_MS, 0f, 1f));
        if (callback != null) {
            callback.onGlUpdate(camRotX, camRotY, chapter, (prevChapter >= 0 ? transT : 0f), zoom);
        }
        float cx = w * 0.5f;
        float cy = h * 0.50f;

        // 1. Transparent foreground 3D stage over living hardware GLSL shader!
        drawEnvironment(c, w, h, cx, cy, camRotX, camRotY, transT);

        // 1b. Giant subtle watermark numeral zooming in during chapter opening
        if (transT < 0.92f) {
            float wa = (1f - transT) * 0.16f;
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setColor(Color.argb(Math.round(wa * 255), 255, 255, 255));
            pText.setTextSize(lerp(220f, 140f, transT) * d);
            pText.setLetterSpacing(-0.04f);
            c.drawText(String.format("%02d", chapter + 1), cx, cy + 56f * d, pText);
            pText.setLetterSpacing(0f);
        }

        // 2. Whip-depth Multi-Plane 3D Chapters (with pinch-zoom!)
        if (prevChapter >= 0 && transT < 1f) {
            float outAlpha = 1f - transT;
            float outScale = (1f - 0.22f * transT) * zoom;
            float outRotY = -38f * transT + camRotY * 0.28f;
            drawChapterTransformed(c, w, h, cx, cy, prevChapter,
                    1f, outAlpha, outScale, outRotY, camRotX * 0.25f, 110f * d * transT);
        }

        float inP = clamp((float) chapterElapsedMs / (float) CHAPTER_DURATIONS_MS[chapter], 0f, 1f);
        float inAlpha = (prevChapter >= 0 && transT < 1f) ? transT : 1f;
        float inScale = ((prevChapter >= 0 && transT < 1f) ? (0.78f + 0.22f * transT) : 1f) * zoom;
        float inRotY = (prevChapter >= 0 && transT < 1f) ? (38f * (1f - transT) + camRotY) : camRotY;
        float inZ = (prevChapter >= 0 && transT < 1f) ? (-150f * d * (1f - transT)) : 0f;
        drawChapterTransformed(c, w, h, cx, cy, chapter,
                inP, inAlpha, inScale, inRotY, camRotX, inZ);

        // 2b. Front pass of real 3D orbital particle cloud passing IN FRONT of hero cards!
        float cloudR = Math.min(w, h) * 0.38f;
        for (int i = 0; i < ORB_COUNT; i++) {
            float lon = orbLon[i] + globalTimeMs * 0.00045f * orbSpd[i];
            float lat = orbLat[i];
            float ox = (float) (Math.cos(lat) * Math.cos(lon)) * orbRad[i];
            float oy = (float) Math.sin(lat) * 0.65f;
            float oz = (float) (Math.cos(lat) * Math.sin(lon)) * orbRad[i];
            project3D(ox, oy, oz, cx, h * 0.46f, cloudR, camRotX * 0.8f, camRotY * 1.0f, tmpPt);
            if (tmpPt[2] >= -0.2f) continue; // back half already rendered behind card
            float depthA = clamp(0.65f - tmpPt[2] * 0.35f, 0.35f, 1f);
            pFill.setColor(Color.argb(Math.round(depthA * 195), 240, 248, 255));
            c.drawCircle(tmpPt[0], tmpPt[1], (1.3f + depthA * 2.1f) * d, pFill);
        }

        // 3. Hyperspace warp streaks + chromatic iris flash on transition
        if (prevChapter >= 0 && transT > 0.01f && transT < 0.94f) {
            drawTransitionWarp(c, w, h, cx, cy, transT);
        }

        // Clean minimal edge vignette already rendered on GPU shader (zero full-screen overdraw!)
        drawCameraTelemetryHud(c, w, h, camRotX, camRotY);

        if (running) {
            postInvalidateOnAnimation();
        }
    }

    private void drawCameraTelemetryHud(Canvas c, int w, int h, float rx, float ry) {
        pMono.setTextSize(8.5f * d);
        pMono.setFakeBoldText(false);
        pMono.setLetterSpacing(0.08f);
        pMono.setColor(0x55FFFFFF);
        pMono.setTextAlign(Paint.Align.RIGHT);
        c.drawText(String.format("%d FPS", Math.round(clamp(fpsSmoothed, 1f, 144f))), w - 18f * d, h - 14f * d, pMono);
    }

    private void project3D(float x, float y, float z, float cx, float cy, float scale,
                           float rotXDeg, float rotYDeg, float[] out) {
        float rx = (float) Math.toRadians(rotXDeg);
        float ry = (float) Math.toRadians(rotYDeg);
        float cosY = (float) Math.cos(ry), sinY = (float) Math.sin(ry);
        float cosX = (float) Math.cos(rx), sinX = (float) Math.sin(rx);

        float x1 = x * cosY + z * sinY;
        float z1 = -x * sinY + z * cosY;
        float y2 = y * cosX - z1 * sinX;
        float z2 = y * sinX + z1 * cosX;

        float fov = 4.2f;
        float persp = fov / (fov + z2);
        out[0] = cx + x1 * scale * persp;
        out[1] = cy + y2 * scale * persp;
        out[2] = z2; // depth: negative=front, positive=back
    }

    private void drawEnvironment(Canvas c, int w, int h, float cx, float cy,
                                 float rotX, float rotY, float transT) {
        // Transparent layer — live GLSL raymarched GPU shader shines directly behind!
        // Full solid crystal icosahedron on hero chapters (0 & 5) only for lag-free 60 FPS everywhere
        if (chapter == 0 || chapter == 5) {
            float icoScale = Math.min(w, h) * 0.36f;
            float spin = globalTimeMs * 0.022f;
            drawIcosahedron3D(c, cx, h * 0.46f, icoScale,
                    22f + spin * 0.55f + rotX * 0.9f, spin + rotY * 1.1f,
                    54, chapter == 5 ? 0xFF67E8F9 : 0xFFFFFFFF);
        }
        float spin = globalTimeMs * 0.022f;

        // Clean single orbital ring
        float ringR = Math.min(w, h) * 0.39f;
        draw3DRing(c, cx, h * 0.46f, ringR, 64f + rotX * 0.7f, spin * 0.75f + rotY * 0.8f, 22, 1f * d);

        // Animated 3D wave horizon terrain mesh
        drawWaveTerrain(c, w, h, cx, rotY);

        // Real 3D orbiting particle cloud (back-half dim)
        float cloudR = Math.min(w, h) * 0.38f;
        for (int i = 0; i < ORB_COUNT; i++) {
            float lon = orbLon[i] + globalTimeMs * 0.00045f * orbSpd[i];
            float lat = orbLat[i];
            float ox = (float) (Math.cos(lat) * Math.cos(lon)) * orbRad[i];
            float oy = (float) Math.sin(lat) * 0.65f;
            float oz = (float) (Math.cos(lat) * Math.sin(lon)) * orbRad[i];
            project3D(ox, oy, oz, cx, h * 0.46f, cloudR, rotX * 0.8f, rotY * 1.0f, tmpPt);
            if (tmpPt[2] < -0.2f) continue; // draw front pass cleanly over card below!
            float depthA = clamp(1f - (tmpPt[2] + 1f) * 0.4f, 0.14f, 0.6f);
            pFill.setColor(Color.argb(Math.round(depthA * 170), 235, 242, 255));
            c.drawCircle(tmpPt[0], tmpPt[1], (1.0f + depthA * 1.6f) * d, pFill);
        }

        // Far parallax starlight dust
        for (int i = 0; i < STAR_COUNT; i++) {
            float py = ((sy[i] - (globalTimeMs * 0.000024f * sz[i])) % 1f + 1f) % 1f;
            float px = ((sx[i] * w + rotY * (2.8f * sz[i]) * d) % w + w) % w;
            float yPos = ((py * h - rotX * (2.1f * sz[i]) * d) % h + h) % h;
            float tw = 0.68f + 0.32f * (float) Math.sin(globalTimeMs * 0.0032 + i * 2.1);
            int a = Math.round((32 + 122 * sz[i]) * tw);
            pFill.setColor(Color.argb(a, 245, 248, 255));
            c.drawCircle(px, yPos, sr[i], pFill);
        }
    }

    private void drawIcosahedron3D(Canvas c, float cx, float cy, float scale,
                                   float rotX, float rotY, int baseAlpha, int rgb) {
        for (int i = 0; i < ICO_VERTS.length; i++) {
            project3D(ICO_VERTS[i][0], ICO_VERTS[i][1], ICO_VERTS[i][2],
                    cx, cy, scale, rotX, rotY, projIco[i]);
        }
        int rr = Color.red(rgb), gg = Color.green(rgb), bb = Color.blue(rgb);

        // Painter-sorted translucent solid faces with real Lambert shading!
        for (int f = 0; f < ICO_FACES.length; f++) {
            int[] tri = ICO_FACES[f];
            faceOrder[f] = f;
            faceZ[f] = (projIco[tri[0]][2] + projIco[tri[1]][2] + projIco[tri[2]][2]) / 3f;
        }
        for (int i = 1; i < ICO_FACES.length; i++) {
            int key = faceOrder[i];
            float kz = faceZ[key];
            int j = i - 1;
            while (j >= 0 && faceZ[faceOrder[j]] < kz) {
                faceOrder[j + 1] = faceOrder[j];
                j--;
            }
            faceOrder[j + 1] = key;
        }
        for (int idx = 0; idx < ICO_FACES.length; idx++) {
            int[] tri = ICO_FACES[faceOrder[idx]];
            float[] a = projIco[tri[0]], b = projIco[tri[1]], m = projIco[tri[2]];
            float avgZ = (a[2] + b[2] + m[2]) / 3f;
            float lit = clamp(0.22f + (0.95f - avgZ) * 0.36f, 0.08f, 0.85f);
            triPath.reset();
            triPath.moveTo(a[0], a[1]);
            triPath.lineTo(b[0], b[1]);
            triPath.lineTo(m[0], m[1]);
            triPath.close();
            pFill.setColor(Color.argb(Math.round((baseAlpha * 0.28f) * lit), rr, gg, bb));
            c.drawPath(triPath, pFill);
        }

        // Crisp depth-faded edges + glowing vertex nodes
        for (int[] e : TRUE_ICO_EDGES) {
            float[] p0 = projIco[e[0]], p1 = projIco[e[1]];
            float avgZ = (p0[2] + p1[2]) * 0.5f;
            float depth = clamp(0.65f - avgZ * 0.45f, 0.16f, 1.0f);
            pStroke.setColor(Color.argb(Math.round(baseAlpha * depth), rr, gg, bb));
            pStroke.setStrokeWidth((0.8f + 0.95f * depth) * d);
            c.drawLine(p0[0], p0[1], p1[0], p1[1], pStroke);
        }
        for (float[] v : projIco) {
            float depth = clamp(0.68f - v[2] * 0.48f, 0.15f, 1.0f);
            pFill.setColor(Color.argb(Math.round((baseAlpha + 42) * depth), rr, gg, bb));
            c.drawCircle(v[0], v[1], (1.3f + 2.2f * depth) * d, pFill);
        }
    }

    private void drawWaveTerrain(Canvas c, int w, int h, float cx, float rotY) {
        float horizonY = h * 0.69f;
        float vanishX = cx + rotY * 5.0f * d;
        int cols = 10, rows = 4;
        float phase = globalTimeMs * 0.0020f;
        pStroke.setStrokeWidth(0.75f * d);

        for (int i = -cols / 2; i <= cols / 2; i++) {
            float bx = cx + i * (w * 0.19f) + rotY * 1.6f * d;
            pStroke.setColor(Color.argb(Math.max(4, 24 - Math.abs(i) * 3), 255, 255, 255));
            c.drawLine(vanishX, horizonY, bx, h, pStroke);
        }
        float drift = (globalTimeMs % 2200L) / 2200f;
        for (int r = 0; r < rows; r++) {
            float t = (r + drift) / rows;
            float baseY = horizonY + (t * t) * (h - horizonY);
            linePath.reset();
            for (int i = 0; i <= 10; i++) {
                float fx = i / 10f;
                float x = fx * w;
                float wave = (float) Math.sin(fx * 6.0f + phase + r * 0.7f) * (5f * d * t);
                if (i == 0) linePath.moveTo(x, baseY + wave);
                else linePath.lineTo(x, baseY + wave);
            }
            pStroke.setColor(Color.argb(Math.round(t * 28), 255, 255, 255));
            c.drawPath(linePath, pStroke);
        }
    }

    private void draw3DRing(Canvas c, float cx, float cy, float r, float rotX, float rotY, int alpha, float strokeW) {
        c.save();
        cam.save();
        cam.rotateX(rotX);
        cam.rotateY(rotY);
        cam.getMatrix(mat);
        cam.restore();
        mat.preTranslate(-cx, -cy);
        mat.postTranslate(cx, cy);
        c.concat(mat);
        pStroke.setColor(Color.argb(alpha, 255, 255, 255));
        pStroke.setStrokeWidth(strokeW);
        c.drawCircle(cx, cy, r, pStroke);
        for (int i = 0; i < 4; i++) {
            double ang = i * Math.PI * 0.5;
            c.drawLine(cx + (float) Math.cos(ang) * (r - 6f * d), cy + (float) Math.sin(ang) * (r - 6f * d),
                    cx + (float) Math.cos(ang) * (r + 6f * d), cy + (float) Math.sin(ang) * (r + 6f * d), pStroke);
        }
        c.restore();
    }

    private void drawTransitionWarp(Canvas c, int w, int h, float cx, float cy, float transT) {
        float intensity = (float) Math.sin(transT * Math.PI);
        float maxR = (float) Math.hypot(w, h) * 0.56f;
        pStroke.setStrokeWidth(1.5f * d);
        for (int i = 0; i < STREAK_COUNT; i++) {
            float r0 = (stRad[i] + transT * 0.48f) * maxR;
            float r1 = r0 + stLen[i] * maxR * intensity;
            float cos = (float) Math.cos(stAng[i]);
            float sin = (float) Math.sin(stAng[i]);
            int a = Math.round(intensity * 125f);
            // Subtle cyan/white chromatic split streak!
            pStroke.setColor(Color.argb(a / 2, 110, 231, 255));
            c.drawLine(cx + cos * r0 - 3f * d, cy + sin * r0, cx + cos * r1 - 3f * d, cy + sin * r1, pStroke);
            pStroke.setColor(Color.argb(a, 250, 250, 255));
            c.drawLine(cx + cos * r0, cy + sin * r0, cx + cos * r1, cy + sin * r1, pStroke);
        }
        // Horizontal anamorphic flash right across the midpoint
        if (intensity > 0.25f) {
            float fh = 3.5f * d * intensity;
            pFill.setShader(new LinearGradient(0, cy, w, cy,
                    new int[]{0x00FFFFFF, Color.argb(Math.round(intensity * 140), 255, 255, 255), 0x00FFFFFF},
                    null, Shader.TileMode.CLAMP));
            c.drawRect(0, cy - fh, w, cy + fh, pFill);
            pFill.setShader(null);
        }
    }

    private void push3D(Canvas c, float cx, float cy, float rotX, float rotY, float rotZ, float zPx) {
        c.save();
        cam.save();
        cam.translate(0f, 0f, zPx);
        cam.rotateX(rotX);
        cam.rotateY(rotY);
        cam.rotateZ(rotZ);
        cam.getMatrix(mat);
        cam.restore();
        mat.preTranslate(-cx, -cy);
        mat.postTranslate(cx, cy);
        c.concat(mat);
    }

    private void drawChapterTransformed(Canvas c, int w, int h, float cx, float cy,
                                        int ch, float prog, float alpha,
                                        float scale, float rotY, float rotX, float zShift) {
        if (alpha <= 0.01f) return;
        c.save();
        cam.save();
        cam.translate(0f, 0f, zShift);
        cam.rotateX(rotX * 0.62f);
        cam.rotateY(rotY * 0.62f);
        cam.getMatrix(mat);
        cam.restore();
        mat.preScale(scale, scale);
        mat.preTranslate(-cx, -cy);
        mat.postTranslate(cx, cy);
        c.concat(mat);

        boolean useLayer = alpha < 0.99f;
        int sc = useLayer ? c.saveLayerAlpha(0, 0, w, h, Math.round(clamp(alpha, 0f, 1f) * 255)) : -1;
        switch (ch) {
            case 0: drawChIntro(c, w, h, prog, rotX, rotY); break;
            case 1: drawChDownloader(c, w, h, prog, rotX, rotY); break;
            case 2: drawChClipTrim(c, w, h, prog, rotX, rotY); break;
            case 3: drawChVideoStudio(c, w, h, prog, rotX, rotY); break;
            case 4: drawChImageStudio(c, w, h, prog, rotX, rotY); break;
            case 5: drawChAiUpscaler(c, w, h, prog, rotX, rotY); break;
            case 6: drawChLibraryPlayer(c, w, h, prog, rotX, rotY); break;
            case 7: drawChUpdater(c, w, h, prog, rotX, rotY); break;
        }
        if (useLayer) c.restoreToCount(sc);
        c.restore();
    }

    private void drawTitleBlock(Canvas c, float w, float topY, String eyebrow, String title, String sub, float rotY) {
        float cx = w * 0.5f;
        c.save();
        c.translate(-rotY * 1.1f * d, 0f);
        pMono.setTextSize(9.2f * d);
        pMono.setFakeBoldText(true);
        pMono.setLetterSpacing(0.18f);
        float ew = pMono.measureText(eyebrow) + 22f * d;
        rf.set(cx - ew * 0.5f, topY, cx + ew * 0.5f, topY + 21f * d);
        pFill.setColor(0xFF1A1A23);
        c.drawRoundRect(rf, 11f * d, 11f * d, pFill);
        pStroke.setColor(0xFF474759);
        pStroke.setStrokeWidth(1f * d);
        c.drawRoundRect(rf, 11f * d, 11f * d, pStroke);
        pMono.setColor(0xFFF0F0F5);
        pMono.setTextAlign(Paint.Align.CENTER);
        c.drawText(eyebrow, cx, topY + 14f * d, pMono);

        pText.setTextSize(24.5f * d);
        pText.setLetterSpacing(-0.025f);
        pText.setColor(0xFFFFFFFF);
        pText.setTextAlign(Paint.Align.CENTER);
        c.drawText(title, cx, topY + 51f * d, pText);

        pText.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
        pText.setTextSize(11.8f * d);
        pText.setLetterSpacing(0f);
        pText.setColor(0xFFA1A1AA);
        c.drawText(sub, cx, topY + 71f * d, pText);
        pText.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        c.restore();
    }

    /**
     * Renders a machined thick-bezel 3D obsidian slab (extruded side edges, floor reflection,
     * dynamic specular sheen, and anamorphic rim flare when facing camera).
     */
    private void drawGlassCard(Canvas c, float l, float t, float r, float b,
                               float radius, boolean hiBorder, float tiltY) {
        // Fast machined 2-slice 3D titanium extrusion (zero per-frame gradient thrashing!)
        float exShift = -clamp(tiltY * 0.34f, -8f, 8f) * d;
        rf.set(l + exShift, t + 2.8f * d, r + exShift, b + 3.6f * d);
        pFill.setColor(0xFF0A0A0F);
        c.drawRoundRect(rf, radius, radius, pFill);

        rf.set(l + exShift * 0.5f, t + 1.4f * d, r + exShift * 0.5f, b + 1.8f * d);
        pFill.setColor(0xFF1F1F29);
        c.drawRoundRect(rf, radius, radius, pFill);

        // Front dark obsidian glass face (clean solid + subtle inner top highlight)
        rf.set(l, t, r, b);
        pFill.setColor(0xEB121218);
        c.drawRoundRect(rf, radius, radius, pFill);

        // Subtle crisp bevel rim
        pStroke.setStrokeWidth(hiBorder ? 1.25f * d : 1f * d);
        pStroke.setColor(hiBorder ? 0x66FFFFFF : 0x33606070);
        c.drawRoundRect(rf, radius, radius, pStroke);

        // Clean anamorphic top highlight sliding subtly with tilt
        if (hiBorder) {
            float fx = (l + r) * 0.5f + tiltY * 5f * d;
            float hw = Math.min((r - l) * 0.32f, 52f * d);
            pFill.setColor(Math.abs(tiltY) < 10f ? 0x88FFFFFF : 0x33FFFFFF);
            c.drawRect(fx - hw, t - 0.8f * d, fx + hw, t + 1.1f * d, pFill);
        }
    }

    private void drawSatelliteChip(Canvas c, float cx, float cy, String txt, boolean bright, float zRot) {
        pMono.setTextSize(9.2f * d);
        pMono.setFakeBoldText(true);
        pMono.setLetterSpacing(0.06f);
        float tw = pMono.measureText(txt) + 20f * d;
        float th = 23f * d;
        c.save();
        c.rotate(zRot, cx, cy);
        // Subtle shadow
        pFill.setColor(0x55000000);
        c.drawRoundRect(cx - tw * 0.5f, cy - th * 0.5f + 4f * d, cx + tw * 0.5f, cy + th * 0.5f + 4f * d, 12f * d, 12f * d, pFill);
        rf.set(cx - tw * 0.5f, cy - th * 0.5f, cx + tw * 0.5f, cy + th * 0.5f);
        pFill.setColor(bright ? 0xF5FFFFFF : 0xE6171720);
        c.drawRoundRect(rf, 12f * d, 12f * d, pFill);
        if (!bright) {
            pStroke.setColor(0xFF525268);
            pStroke.setStrokeWidth(1f * d);
            c.drawRoundRect(rf, 12f * d, 12f * d, pStroke);
        }
        pMono.setColor(bright ? 0xFF09090B : 0xFFECECF2);
        pMono.setTextAlign(Paint.Align.CENTER);
        c.drawText(txt, cx, cy + 3.2f * d, pMono);
        c.restore();
    }

    // ---------------------------------------------------------
    // 01: 3D MONOLITH INTRO (Thick Stacked Logo + Shockwave + Flare)
    // ---------------------------------------------------------
    private void drawChIntro(Canvas c, int w, int h, float p, float rx, float ry) {
        float cx = w * 0.5f;
        float cy = h * 0.44f;

        float spin = globalTimeMs * 0.048f;
        draw3DRing(c, cx, cy, 114f * d, 68f + rx, spin + ry, 105, 1.5f * d);
        draw3DRing(c, cx, cy, 90f * d, -55f + rx, -spin * 1.35f + ry, 78, 1.1f * d);

        float pulse = 0.86f + 0.14f * (float) Math.sin(globalTimeMs * 0.005);
        pFill.setShader(new RadialGradient(cx, cy, 102f * d * pulse,
                new int[]{0x4EFFFFFF, 0x16FFFFFF, 0x00000000}, null, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, 102f * d * pulse, pFill);
        pFill.setShader(null);

        // Impact shockwave when arrow locks onto bar
        float lockT = clamp((p - 0.28f) / 0.30f, 0f, 1f);
        if (lockT > 0.01f && lockT < 1f) {
            fireBeat(1);
            float sr = (36f + lockT * 110f) * d;
            pStroke.setColor(Color.argb(Math.round((1f - lockT) * 185), 255, 255, 255));
            pStroke.setStrokeWidth(2f * d * (1f - lockT));
            c.drawCircle(cx, cy, sr, pStroke);
            // Horizontal anamorphic flare
            float fh = (1f - lockT) * 3f * d;
            pFill.setShader(new LinearGradient(cx - 170f * d, cy, cx + 170f * d, cy,
                    new int[]{0x00FFFFFF, Color.argb(Math.round((1f - lockT) * 200), 255, 255, 255), 0x00FFFFFF},
                    null, Shader.TileMode.CLAMP));
            c.drawRect(cx - 170f * d, cy - fh, cx + 170f * d, cy + fh, pFill);
            pFill.setShader(null);
        }

        // Stacked 3D metallic thickness layers of the Sensei Down logo!
        float logoAppear = easeOutBack(clamp(p / 0.32f, 0f, 1f));
        float arrowDrop = (1f - easeOutCubic(clamp((p - 0.05f) / 0.26f, 0f, 1f))) * -34f * d;
        float bob = (float) Math.sin(globalTimeMs * 0.0038) * 5f * d;
        float ls = 114f * d;
        push3D(c, cx, cy, rx * 0.6f, ry * 0.6f, 0f, -45f * d);
        c.scale(logoAppear, logoAppear, cx, cy);
        for (int z = 2; z >= 0; z--) {
            int alpha = z == 0 ? 255 : (z == 1 ? 85 : 35);
            pBmp.setAlpha(alpha);
            float ox = -ry * z * 0.25f * d;
            float oy = z * 2.2f * d;
            rf.set(cx - ls * 0.5f + ox, cy - ls * 0.5f + oy, cx + ls * 0.5f + ox, cy + ls * 0.5f + oy);
            if (bmpLogoBar != null) c.drawBitmap(bmpLogoBar, null, rf, pBmp);
            rf.offset(0f, arrowDrop + bob);
            if (bmpLogoArrow != null) c.drawBitmap(bmpLogoArrow, null, rf, pBmp);
        }
        pBmp.setAlpha(255);
        c.restore();

        float txtA = easeOutCubic(clamp((p - 0.22f) / 0.24f, 0f, 1f));
        push3D(c, cx, cy + 122f * d, rx * 0.3f, ry * 0.3f, 0f, -80f * d);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setColor(Color.argb(Math.round(txtA * 255), 255, 255, 255));
        pText.setTextSize(34f * d);
        pText.setLetterSpacing(lerp(0.52f, 0.20f, txtA));
        c.drawText("SENSEI", cx, cy + 120f * d, pText);

        pMono.setTextAlign(Paint.Align.CENTER);
        pMono.setTextSize(11f * d);
        pMono.setFakeBoldText(true);
        pMono.setLetterSpacing(0.52f);
        pMono.setColor(Color.argb(Math.round(txtA * 195), 212, 212, 224));
        c.drawText("DOWN · 3D SHOWCASE", cx, cy + 143f * d, pMono);
        c.restore();

        String[] tags = {"4K TURBO", "OPTICAL FLOW", "VULKAN AI", "MANGA FX"};
        float[] ox = {-108f, 108f, -96f, 96f};
        float[] oy = {-86f, -72f, 70f, 80f};
        for (int i = 0; i < 4; i++) {
            float sa = easeOutBack(clamp((p - 0.30f - i * 0.075f) / 0.20f, 0f, 1f));
            if (sa <= 0.02f) continue;
            float sxp = cx + ox[i] * d - ry * (1.25f + (i % 2) * 0.45f) * d;
            float syp = cy + oy[i] * d + (float) Math.sin(globalTimeMs * 0.0029 + i * 1.55) * 5.5f * d;
            c.save();
            c.scale(sa, sa, sxp, syp);
            drawSatelliteChip(c, sxp, syp, tags[i], i == 2, (i % 2 == 0 ? -4.5f : 4.5f));
            c.restore();
        }
    }

    // ---------------------------------------------------------
    // 02: TURBO DOWNLOADER (Packet Stream + Area Sparkline + Pause/Resume Beat)
    // ---------------------------------------------------------
    private void drawChDownloader(Canvas c, int w, int h, float p, float rx, float ry) {
        float topY = h * 0.13f;
        drawTitleBlock(c, w, topY, "01 · DOWNLOADER", "Turbo Engine",
                "Real formats · Multi-lane speed · Pause & Resume", ry);

        float cw = Math.min(w - 48f * d, 322f * d);
        float l = (w - cw) * 0.5f;
        float t = topY + 108f * d;
        float ch = 336f * d;
        float cx = w * 0.5f, cy = t + ch * 0.5f;
        float floatY = (float) Math.sin(globalTimeMs * 0.0022) * 3.5f * d;

        // Stacked back 3D depth cards
        for (int b = 2; b >= 1; b--) {
            c.save();
            c.translate(-ry * (1.1f * b) * d - b * 9f * d, floatY + b * 10f * d);
            c.scale(1f - b * 0.06f, 1f - b * 0.06f, cx, cy);
            drawGlassCard(c, l, t, l + cw, t + ch, 22f * d, false, ry);
            c.restore();
        }

        c.save();
        c.translate(0, floatY);
        drawGlassCard(c, l, t, l + cw, t + ch, 22f * d, true, ry);

        float ul = l + 16f * d, ur = l + cw - 16f * d, ut = t + 18f * d, ub = ut + 46f * d;
        rf.set(ul, ut, ur, ub);
        pFill.setColor(0xFF09090D);
        c.drawRoundRect(rf, 13f * d, 13f * d, pFill);
        pStroke.setColor(0xFF3E3E4E);
        pStroke.setStrokeWidth(1f * d);
        c.drawRoundRect(rf, 13f * d, 13f * d, pStroke);

        pMono.setTextAlign(Paint.Align.LEFT);
        pMono.setTextSize(11.2f * d);
        pMono.setLetterSpacing(0f);
        pMono.setColor(0xFFECECF2);
        String urlTxt = "https://youtu.be/sensei-4k";
        int shown = Math.min(urlTxt.length(), (int) (clamp(p * 4.5f, 0f, 1f) * urlTxt.length()));
        String cur = (shown < urlTxt.length() && (globalTimeMs / 260) % 2 == 0) ? "│" : "";
        c.drawText(urlTxt.substring(0, shown) + cur, ul + 12f * d, ut + 27f * d, pMono);

        if (p > 0.14f && p < 0.52f) {
            if ((lastBeatMask & 32) == 0) {
                lastBeatMask |= 32;
                if (callback != null) callback.onSfx(ShowcaseAudio.SFX_SCAN);
            }
            float bt = ((p - 0.14f) / 0.38f) * 2.5f;
            float bp = ((int) bt) % 2 == 0 ? (bt % 1f) : 1f - (bt % 1f);
            float bx = ul + (ur - ul - 96f * d) * bp;
            pFill.setShader(new LinearGradient(bx, 0, bx + 96f * d, 0,
                    new int[]{0x00FFFFFF, 0xFFFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            c.drawRect(bx, ub - 2.6f * d, bx + 96f * d, ub, pFill);
            pFill.setShader(null);
        }

        // Format chips physically popping FORWARD in Z-depth!
        String[] chips = {"4K HDR", "2K QHD", "1080p", "MP3 320k"};
        float chipY = ub + 18f * d;
        float gap = 7f * d;
        float chipW = (cw - 32f * d - gap * 3f) / 4f;
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(10.5f * d);
        for (int i = 0; i < chips.length; i++) {
            float appear = easeOutBack(clamp((p - 0.20f - i * 0.05f) / 0.14f, 0f, 1f));
            if (appear > 0.02f) {
                float cxPos = ul + i * (chipW + gap) + chipW * 0.5f - ry * 0.85f * d;
                boolean active = (i == 0 && p > 0.40f);
                c.save();
                c.translate(cxPos, chipY + 16f * d + (active ? -5f * d : 0f));
                c.scale(appear * (active ? 1.08f : 1f), appear * (active ? 1.08f : 1f));
                rf.set(-chipW * 0.5f, -16f * d, chipW * 0.5f, 16f * d);
                pFill.setColor(active ? 0xFFFFFFFF : 0xFF1A1A23);
                c.drawRoundRect(rf, 10f * d, 10f * d, pFill);
                if (!active) {
                    pStroke.setColor(0xFF3E3E4E);
                    c.drawRoundRect(rf, 10f * d, 10f * d, pStroke);
                }
                pText.setColor(active ? 0xFF09090B : 0xFFD4D4D8);
                c.drawText(chips[i], 0, 3.8f * d, pText);
                c.restore();
            }
        }

        // 5 parallel byte-range lanes with flying comet packet beads
        float laneTop = chipY + 52f * d;
        float dlT = clamp((p - 0.40f) / 0.50f, 0f, 1f);
        boolean pausedDemo = p > 0.62f && p < 0.70f;
        float effDl = pausedDemo ? (0.62f - 0.40f) / 0.50f : (p >= 0.70f ? clamp(dlT, 0f, 1f) : dlT);

        pMono.setTextAlign(Paint.Align.LEFT);
        pMono.setTextSize(9.5f * d);
        pMono.setColor(pausedDemo ? 0xFFFCD34D : 0xFF71717A);
        c.drawText(pausedDemo ? "⏸ PAUSED · CHUNKS PRESERVED" : "5× PARALLEL RANGE LANES · RESUMABLE", ul, laneTop - 9f * d, pMono);

        float[] rates = {1.08f, 0.94f, 1.15f, 0.89f, 1.03f};
        for (int i = 0; i < 5; i++) {
            float y = laneTop + i * 19f * d;
            rf.set(ul, y, ur, y + 7f * d);
            pFill.setColor(0xFF1A1A23);
            c.drawRoundRect(rf, 3.5f * d, 3.5f * d, pFill);
            float fill = clamp(effDl * rates[i], 0f, 1f);
            if (fill > 0.01f) {
                float endX = ul + Math.max(7f * d, (ur - ul) * fill);
                rf.set(ul, y, endX, y + 7f * d);
                pFill.setShader(new LinearGradient(ul, y, endX, y,
                        pausedDemo ? 0xFF78350F : 0xFF52525E,
                        pausedDemo ? 0xFFFCD34D : 0xFFFFFFFF, Shader.TileMode.CLAMP));
                c.drawRoundRect(rf, 3.5f * d, 3.5f * d, pFill);
                pFill.setShader(null);
                if (!pausedDemo && fill < 0.99f) {
                    pFill.setColor(0xFFFFFFFF);
                    c.drawCircle(endX, y + 3.5f * d, 4.8f * d, pFill);
                    // Flying packet dot racing up the lane
                    float pk = ((globalTimeMs * 0.0022f + i * 0.27f) % 1f) * (endX - ul);
                    pFill.setColor(0xAA93C5FD);
                    c.drawCircle(ul + pk, y + 3.5f * d, 2.6f * d, pFill);
                }
            }
        }

        // Gradient area-filled live speed sparkline graph
        float spTop = laneTop + 106f * d, spH = 44f * d;
        linePath.reset();
        clipPath.reset();
        int pts = 28;
        clipPath.moveTo(ul, spTop + spH);
        for (int i = 0; i < pts; i++) {
            float fx = i / (float) (pts - 1);
            float px = lerp(ul, ur, fx);
            float wave = (effDl > fx * 0.8f)
                    ? (pausedDemo ? 0.05f : (0.38f + 0.52f * (0.5f + 0.5f * (float) Math.sin(i * 0.82 + globalTimeMs * 0.009))))
                    : 0.05f;
            float py = spTop + spH - wave * spH;
            if (i == 0) linePath.moveTo(px, py);
            else linePath.lineTo(px, py);
            clipPath.lineTo(px, py);
        }
        clipPath.lineTo(ur, spTop + spH);
        clipPath.close();
        pFill.setShader(new LinearGradient(0, spTop, 0, spTop + spH, 0x3A93C5FD, 0x00000000, Shader.TileMode.CLAMP));
        c.drawPath(clipPath, pFill);
        pFill.setShader(null);
        pStroke.setColor(pausedDemo ? 0xCCFCD34D : 0xEEB4DCFF);
        pStroke.setStrokeWidth(1.8f * d);
        c.drawPath(linePath, pStroke);

        int pct = Math.round(clamp(effDl * 1.02f, 0f, 1f) * 100);
        if (pct >= 100) fireBeat(2);
        float mbps = (effDl > 0f && effDl < 0.99f && !pausedDemo) ? (18.4f + (float) Math.sin(globalTimeMs * 0.009) * 3.2f) : 0f;
        pText.setTextAlign(Paint.Align.LEFT);
        pText.setTextSize(23f * d);
        pText.setColor(0xFFFFFFFF);
        c.drawText(pct + "%", ul, spTop + spH + 31f * d, pText);

        pMono.setTextAlign(Paint.Align.RIGHT);
        pMono.setTextSize(10.8f * d);
        pMono.setColor(pct >= 100 ? 0xFF4ADE80 : (pausedDemo ? 0xFFFCD34D : 0xFFA1A1AA));
        String st = pct >= 100 ? "✓ SAVED · 4K MP4" : (pausedDemo ? "RESUMING NEXT…" : (effDl <= 0f ? "SCANNING…" : String.format("%.1f MB/s · LIVE", mbps)));
        c.drawText(st, ur, spTop + spH + 29f * d, pMono);
        c.restore();
    }

    // ---------------------------------------------------------
    // 03: CLIP-BEFORE-DOWNLOAD (Real Frame Strip + Levitating 3D Cut)
    // ---------------------------------------------------------
    private void drawChClipTrim(Canvas c, int w, int h, float p, float rx, float ry) {
        float topY = h * 0.14f;
        drawTitleBlock(c, w, topY, "02 · TIME TRIM", "Clip Before Download",
                "Frame-accurate cuts before saving storage", ry);

        float cw = Math.min(w - 48f * d, 322f * d);
        float l = (w - cw) * 0.5f;
        float t = topY + 116f * d;
        float ch = 296f * d;
        drawGlassCard(c, l, t, l + cw, t + ch, 22f * d, true, ry);

        float tl = l + 18f * d, tr = l + cw - 18f * d, tt = t + 62f * d, tb = tt + 86f * d;
        rf.set(tl, tt, tr, tb);
        pFill.setColor(0xFF09090D);
        c.drawRoundRect(rf, 12f * d, 12f * d, pFill);

        // Real thumbnail frame tiles sliced inside the filmstrip!
        c.save();
        clipPath.reset();
        clipPath.addRoundRect(rf, 12f * d, 12f * d, Path.Direction.CW);
        c.clipPath(clipPath);
        int frames = 6;
        float fw = (tr - tl) / frames;
        if (bmpEnh != null) {
            for (int i = 0; i < frames; i++) {
                float fx = tl + i * fw;
                int sy = Math.round(bmpEnh.getHeight() * (0.05f + i * 0.08f));
                srcRect.set(0, sy, bmpEnh.getWidth(), Math.min(bmpEnh.getHeight(), sy + Math.round(bmpEnh.getWidth() * 0.65f)));
                rf.set(fx, tt + 12f * d, fx + fw - 1f * d, tb - 12f * d);
                pBmp.setAlpha(185);
                c.drawBitmap(bmpEnh, srcRect, rf, pBmp);
            }
            pBmp.setAlpha(255);
        }
        // Subtle audio waveform overlay
        pFill.setColor(0xAAFFFFFF);
        for (float px = tl + 6f * d; px < tr - 6f * d; px += 6f * d) {
            float bh = (4f + 10f * Math.abs((float) Math.sin(px * 0.09 + globalTimeMs * 0.002))) * d;
            c.drawRect(px, tb - 12f * d - bh, px + 2.5f * d, tb - 12f * d, pFill);
        }
        // Film sprocket holes top & bottom
        pFill.setColor(0xFF282834);
        for (float px = tl + 8f * d; px < tr - 8f * d; px += 15f * d) {
            c.drawRoundRect(px, tt + 3.5f * d, px + 7.5f * d, tt + 8.5f * d, 2f * d, 2f * d, pFill);
            c.drawRoundRect(px, tb - 8.5f * d, px + 7.5f * d, tb - 3.5f * d, 2f * d, 2f * d, pFill);
        }
        c.restore();

        float slide = easeOutCubic(clamp((p - 0.10f) / 0.44f, 0f, 1f));
        float selL = lerp(tl, tl + (tr - tl) * 0.24f, slide);
        float selR = lerp(tr, tl + (tr - tl) * 0.68f, slide);
        float pop = easeOutBack(clamp((p - 0.56f) / 0.22f, 0f, 1f));
        if (pop > 0.3f) fireBeat(4);

        // Dim outside + empty cut slot outline underneath levitating clip
        pFill.setColor(0xBA000000);
        c.drawRect(tl, tt, selL, tb, pFill);
        c.drawRect(selR, tt, tr, tb, pFill);
        if (pop > 0.08f) {
            pDash.setColor(Color.argb(Math.round(pop * 120), 255, 255, 255));
            c.drawRoundRect(selL, tt + 2f * d, selR, tb - 2f * d, 8f * d, 8f * d, pDash);
        }

        // Levitating 3D extracted clip floating UP & forward!
        c.save();
        c.translate(-ry * 1.1f * d, -28f * d * pop);
        c.scale(1f + 0.08f * pop, 1f + 0.08f * pop, (selL + selR) * 0.5f, (tt + tb) * 0.5f);
        rf.set(selL, tt, selR, tb);
        if (bmpEnh != null) {
            c.save();
            clipPath.reset();
            clipPath.addRoundRect(rf, 9f * d, 9f * d, Path.Direction.CW);
            c.clipPath(clipPath);
            for (int i = 0; i < frames; i++) {
                float fx = tl + i * fw;
                int sy = Math.round(bmpEnh.getHeight() * (0.05f + i * 0.08f));
                srcRect.set(0, sy, bmpEnh.getWidth(), Math.min(bmpEnh.getHeight(), sy + Math.round(bmpEnh.getWidth() * 0.65f)));
                rf.set(fx, tt + 10f * d, fx + fw - 1f * d, tb - 10f * d);
                c.drawBitmap(bmpEnh, srcRect, rf, pBmp);
            }
            c.restore();
        }
        rf.set(selL, tt, selR, tb);
        pStroke.setColor(0xFFFFFFFF);
        pStroke.setStrokeWidth(2.4f * d);
        c.drawRoundRect(rf, 9f * d, 9f * d, pStroke);
        pFill.setColor(0xFFFFFFFF);
        c.drawRoundRect(selL - 4.5f * d, tt - 7f * d, selL + 4.5f * d, tb + 7f * d, 4f * d, 4f * d, pFill);
        c.drawRoundRect(selR - 4.5f * d, tt - 7f * d, selR + 4.5f * d, tb + 7f * d, 4f * d, 4f * d, pFill);
        c.restore();

        int sSec = Math.round(lerp(0f, 15f, slide));
        int eSec = Math.round(lerp(105f, 35f, slide));
        int mb = Math.round(lerp(142f, 18f, slide));
        pMono.setTextAlign(Paint.Align.CENTER);
        pMono.setTextSize(15f * d);
        pMono.setColor(0xFFFFFFFF);
        c.drawText(String.format("00:%02d   →   %02d:%02d", sSec, eSec / 60, eSec % 60),
                w * 0.5f, tb + 52f * d, pMono);

        drawSatelliteChip(c, w * 0.5f - 66f * d, tb + 92f * d,
                Math.max(1, eSec - sSec) + "s EXACT CUT", pop > 0.2f, 0f);
        drawSatelliteChip(c, w * 0.5f + 72f * d, tb + 92f * d,
                "142 → " + mb + " MB", false, 0f);

        pMono.setTextSize(9f * d);
        pMono.setColor(0xFF71717A);
        c.drawText("--download-sections · --force-keyframes-at-cuts", w * 0.5f, t + ch - 18f * d, pMono);
    }

    // ---------------------------------------------------------
    // 04: VIDEO STUDIO (Optical Flow Grid + 18-Tap Chromatic Blur + Shutter Gauge)
    // ---------------------------------------------------------
    private void drawChVideoStudio(Canvas c, int w, int h, float p, float rx, float ry) {
        float topY = h * 0.13f;
        drawTitleBlock(c, w, topY, "03 · VIDEO STUDIO", "Blur & FPS Boost",
                "Real optical-flow interpolation & shutter blur", ry);

        float cw = Math.min(w - 48f * d, 322f * d);
        float l = (w - cw) * 0.5f;
        float t1 = topY + 108f * d;
        float boxH = 122f * d;
        float t2 = t1 + boxH + 16f * d;

        float phase = (globalTimeMs % 1700L) / 1700f;
        float ping = phase <= 0.5f ? phase * 2f : (1f - phase) * 2f;
        float easedPing = 0.5f - 0.5f * (float) Math.cos(ping * Math.PI);
        float dir = phase <= 0.5f ? 1f : -1f;

        // Top: 30 FPS RAW stepped
        drawGlassCard(c, l, t1, l + cw, t1 + boxH, 20f * d, false, ry);
        pMono.setTextAlign(Paint.Align.LEFT);
        pMono.setTextSize(10f * d);
        pMono.setColor(0xFF71717A);
        c.drawText("30 FPS · RAW (STEPPED)", l + 18f * d, t1 + 24f * d, pMono);
        pMono.setTextAlign(Paint.Align.RIGHT);
        c.drawText(String.format("%02d / 30", (int) (ping * 30) % 30 + 1), l + cw - 18f * d, t1 + 24f * d, pMono);

        float trL = l + 36f * d, trR = l + cw - 36f * d;
        float ty1 = t1 + 74f * d;
        pStroke.setColor(0xFF262632);
        pStroke.setStrokeWidth(2f * d);
        c.drawLine(trL, ty1, trR, ty1, pStroke);
        float stepped = Math.round(easedPing * 7f) / 7f;
        pFill.setColor(0xFF383848);
        for (int i = 0; i <= 7; i++) c.drawCircle(lerp(trL, trR, i / 7f), ty1, 3f * d, pFill);
        pFill.setColor(0xFFA1A1AA);
        c.drawCircle(lerp(trL, trR, stepped), ty1, 14.5f * d, pFill);

        // Bottom: 120 FPS HYPER FLOW + optical-flow vector field + 18-tap chromatic shutter trail
        drawGlassCard(c, l, t2, l + cw, t2 + boxH, 20f * d, true, ry);
        pMono.setTextAlign(Paint.Align.LEFT);
        pMono.setTextSize(10f * d);
        pMono.setColor(0xFFECECF2);
        c.drawText("120 FPS · HYPER FLOW + MOTION BLUR", l + 18f * d, t2 + 24f * d, pMono);
        pMono.setTextAlign(Paint.Align.RIGHT);
        pMono.setColor(0xFF7DD3FC);
        c.drawText(String.format("%03d / 120", (int) (ping * 120) % 120 + 1), l + cw - 18f * d, t2 + 24f * d, pMono);

        float smoothX = lerp(trL, trR, easedPing);
        float ty2 = t2 + 74f * d;
        // Reactive optical-flow motion vector grid!
        for (int gy = 0; gy < 2; gy++) {
            float ay = t2 + 48f * d + gy * 52f * d;
            for (int gx = 0; gx < 7; gx++) {
                float ax = trL + gx * ((trR - trL) / 6f);
                float prox = 1f - clamp(Math.abs(ax - smoothX) / (110f * d), 0f, 1f);
                float len = (6f + 12f * prox) * d * dir;
                pStroke.setColor(Color.argb(Math.round(35 + 115 * prox), 125, 211, 252));
                pStroke.setStrokeWidth(1.25f * d);
                c.drawLine(ax, ay, ax + len, ay, pStroke);
                c.drawCircle(ax + len, ay, 1.5f * d, pStroke);
            }
        }

        pStroke.setColor(0xFF2D2D3D);
        pStroke.setStrokeWidth(2f * d);
        c.drawLine(trL, ty2, trR, ty2, pStroke);

        // Smooth 10-tap shutter trail (no per-frame RadialGradient allocation)
        int taps = 10;
        for (int i = taps; i >= 1; i--) {
            float frac = (float) i / taps;
            float tp = ((globalTimeMs - Math.round(frac * 170f)) % 1700L) / 1700f;
            float pg = tp <= 0.5f ? tp * 2f : (1f - tp) * 2f;
            float ex = lerp(trL, trR, 0.5f - 0.5f * (float) Math.cos(pg * Math.PI));
            int a = Math.round((1f - frac) * 145f);
            pFill.setColor(Color.argb(a, Math.round(125 + 120 * (1f - frac)), Math.round(205 + 45 * (1f - frac)), 255));
            c.drawCircle(ex, ty2, 14.5f * d * (1f - frac * 0.22f), pFill);
        }
        pFill.setColor(0x38FFFFFF);
        c.drawCircle(smoothX, ty2, 23f * d, pFill);
        pFill.setColor(0xFFFFFFFF);
        c.drawCircle(smoothX, ty2, 14.5f * d, pFill);

        // Live Shutter-Angle Arc Gauge (0° -> 360°)
        float gx = w * 0.5f, gy = t2 + boxH + 46f * d, gr = 24f * d;
        float sweep = 90f + 270f * (0.5f + 0.5f * (float) Math.sin(p * Math.PI * 2.0 - 1.2));
        pStroke.setColor(0xFF232330);
        pStroke.setStrokeWidth(3.5f * d);
        c.drawCircle(gx, gy, gr, pStroke);
        rf.set(gx - gr, gy - gr, gx + gr, gy + gr);
        pStroke.setColor(0xFF7DD3FC);
        c.drawArc(rf, -90f, sweep, false, pStroke);
        pMono.setTextAlign(Paint.Align.CENTER);
        pMono.setTextSize(9.5f * d);
        pMono.setColor(0xFFFFFFFF);
        c.drawText(Math.round(sweep) + "°", gx, gy + 3.5f * d, pMono);

        drawSatelliteChip(c, gx - 98f * d - ry * 0.5f * d, gy, "HYPER FLOW", true, -2f);
        drawSatelliteChip(c, gx + 96f * d - ry * 0.5f * d, gy, "AMD CAS", false, 2f);
    }

    // ---------------------------------------------------------
    // 05: IMAGE STUDIO (5-Card 3D Cylinder + Real Computed Histograms!)
    // ---------------------------------------------------------
    private void drawChImageStudio(Canvas c, int w, int h, float p, float rx, float ry) {
        float topY = h * 0.12f;
        drawTitleBlock(c, w, topY, "04 · IMAGE STUDIO", "Filters & Manga",
                "3D gallery · Sharpness · Real Ben-Day Halftone", ry);

        float plate = Math.min(w - 92f * d, 250f * d);
        float l = (w - plate) * 0.5f;
        float t = topY + 100f * d;

        String[] names = {"ORIGINAL", "NOIR", "AMBER", "SHARP", "MANGA"};
        Bitmap[] bmps = {
                bmpEnh,
                bmpNoir != null ? bmpNoir : bmpEnh,
                bmpAmber != null ? bmpAmber : bmpEnh,
                bmpSharp != null ? bmpSharp : bmpEnh,
                bmpManga != null ? bmpManga : bmpEnh
        };

        float segF = p * names.length;
        int idx = Math.min(names.length - 1, (int) segF);
        int nextIdx = (idx + 1) % names.length;
        int prevIdx = (idx + names.length - 1) % names.length;
        int farL = (idx + names.length - 2) % names.length;
        int farR = (idx + 2) % names.length;
        float localT = segF - idx;
        float wipe = localT > 0.62f ? easeOutCubic((localT - 0.62f) / 0.38f) : 0f;
        int active = wipe > 0.5f ? nextIdx : idx;
        if (active == 4) fireBeat(8);

        // Far depth pair + near flanking pair curving around a 3D cylinder!
        drawSideFilterCard(c, l - 92f * d - ry * 1.4f * d, t + 46f * d, plate * 0.54f, bmps[farL], -32f, 0.28f);
        drawSideFilterCard(c, l + plate - plate * 0.54f + 92f * d - ry * 1.4f * d, t + 46f * d, plate * 0.54f, bmps[farR], 32f, 0.28f);
        drawSideFilterCard(c, l - 56f * d - ry * 1.0f * d, t + 26f * d, plate * 0.68f, bmps[prevIdx], -19f, 0.56f);
        drawSideFilterCard(c, l + plate - plate * 0.68f + 56f * d - ry * 1.0f * d, t + 26f * d, plate * 0.68f, bmps[nextIdx], 19f, 0.56f);

        // Hero photo slab with live wipe
        drawGlassCard(c, l - 5f * d, t - 5f * d, l + plate + 5f * d, t + plate + 5f * d, 22f * d, true, ry);
        c.save();
        clipPath.reset();
        rf.set(l, t, l + plate, t + plate);
        clipPath.addRoundRect(rf, 17f * d, 17f * d, Path.Direction.CW);
        c.clipPath(clipPath);
        if (bmps[idx] != null) c.drawBitmap(bmps[idx], null, rf, pBmp);
        if (wipe > 0.01f && bmps[nextIdx] != null) {
            float wx = l + plate * (1f - wipe);
            c.save();
            c.clipRect(wx, t, l + plate, t + plate);
            c.drawBitmap(bmps[nextIdx], null, rf, pBmp);
            c.restore();
            pFill.setShader(new LinearGradient(wx - 18f * d, 0, wx + 18f * d, 0,
                    new int[]{0x00FFFFFF, 0xCCFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            c.drawRect(wx - 18f * d, t, wx + 18f * d, t + plate, pFill);
            pFill.setShader(null);
            pFill.setColor(0xFFFFFFFF);
            c.drawRect(wx - 1.5f * d, t, wx + 1.5f * d, t + plate, pFill);
        }
        c.restore();

        // Filter pills
        float py = t + plate + 22f * d;
        float gap = 5f * d;
        float totalW = plate + 30f * d;
        float pw = (totalW - gap * (names.length - 1)) / names.length;
        float pl0 = w * 0.5f - totalW * 0.5f;
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(8.8f * d);
        for (int i = 0; i < names.length; i++) {
            float bx = pl0 + i * (pw + gap);
            boolean sel = (i == active);
            rf.set(bx, py, bx + pw, py + 27f * d);
            pFill.setColor(sel ? 0xFFFFFFFF : 0xFF181820);
            c.drawRoundRect(rf, 9f * d, 9f * d, pFill);
            if (!sel) {
                pStroke.setColor(0xFF343444);
                pStroke.setStrokeWidth(1f * d);
                c.drawRoundRect(rf, 9f * d, 9f * d, pStroke);
            }
            pText.setColor(sel ? 0xFF09090B : 0xFFA1A1AA);
            c.drawText(names[i], bx + pw * 0.5f, py + 17f * d, pText);
        }

        // REAL overlaid R / G / B pixel histogram curves from the actual active Bitmap!
        float hy = py + 39f * d, hh = 42f * d;
        int bins = 32;
        float totalHw = totalW - 6f * d;
        float hx0 = w * 0.5f - totalHw * 0.5f;
        rf.set(hx0 - 4f * d, hy - 3f * d, hx0 + totalHw + 4f * d, hy + hh + 3f * d);
        pFill.setColor(0x6609090D);
        c.drawRoundRect(rf, 8f * d, 8f * d, pFill);
        if (realRgbHists != null && active < realRgbHists.length) {
            int[] chCols = {0xCCF87171, 0xCC4ADE80, 0xCC60A5FA};
            int[] fillCols = {0x22F87171, 0x224ADE80, 0x2260A5FA};
            for (int chIdx = 0; chIdx < 3; chIdx++) {
                float[] hist = realRgbHists[active][chIdx];
                linePath.reset();
                clipPath.reset();
                clipPath.moveTo(hx0, hy + hh);
                for (int i = 0; i < bins; i++) {
                    float px = hx0 + (i / (float) (bins - 1)) * totalHw;
                    float pyPt = hy + hh - clamp(hist[i], 0.02f, 1f) * hh;
                    if (i == 0) linePath.moveTo(px, pyPt);
                    else linePath.lineTo(px, pyPt);
                    clipPath.lineTo(px, pyPt);
                }
                clipPath.lineTo(hx0 + totalHw, hy + hh);
                clipPath.close();
                pFill.setColor(fillCols[chIdx]);
                c.drawPath(clipPath, pFill);
                pStroke.setColor(chCols[chIdx]);
                pStroke.setStrokeWidth(1.4f * d);
                c.drawPath(linePath, pStroke);
            }
        }
        pMono.setTextAlign(Paint.Align.CENTER);
        pMono.setTextSize(8.2f * d);
        pMono.setColor(0xFFA1A1AA);
        c.drawText("REAL RGB PIXEL HISTOGRAM · " + names[active], w * 0.5f, hy + hh + 15f * d, pMono);
    }

    private void drawSideFilterCard(Canvas c, float x, float y, float size, Bitmap bmp, float angleY, float alpha) {
        if (bmp == null) return;
        float cx = x + size * 0.5f, cy = y + size * 0.5f;
        int a = Math.round(alpha * 255);
        push3D(c, cx, cy, 4f, angleY, 0f, 100f * d);
        rf.set(x, y, x + size, y + size);
        pFill.setColor(Color.argb(a, 20, 20, 27));
        c.drawRoundRect(rf, 16f * d, 16f * d, pFill);
        c.save();
        clipPath.reset();
        clipPath.addRoundRect(rf, 14f * d, 14f * d, Path.Direction.CW);
        c.clipPath(clipPath);
        pBmp.setAlpha(a);
        c.drawBitmap(bmp, null, rf, pBmp);
        pBmp.setAlpha(255);
        c.restore();
        pStroke.setColor(Color.argb(Math.round(alpha * 130), 90, 90, 110));
        pStroke.setStrokeWidth(1f * d);
        c.drawRoundRect(rf, 16f * d, 16f * d, pStroke);
        c.restore();
    }

    // ---------------------------------------------------------
    // 06: VULKAN AI UPSCALER (Flagship Stage + Leader Loupes + Cache Benchmark!)
    // ---------------------------------------------------------
    private void drawChAiUpscaler(Canvas c, int w, int h, float p, float rx, float ry) {
        float topY = h * 0.11f;
        drawTitleBlock(c, w, topY, "05 · VULKAN AI", "4× Super-Resolution",
                "Drag to wipe · Pinch to zoom real 341px → 1364px", ry);

        float plate = Math.min(w - 64f * d, 266f * d);
        float l = (w - plate) * 0.5f;
        float t = topY + 90f * d;

        float wipe = userScrubbingWipe
                ? manualWipe
                : (0.5f + 0.37f * (float) Math.sin((p - 0.08f) * Math.PI * 2.2));

        drawCornerBrackets(c, l - 11f * d, t - 11f * d, l + plate + 11f * d, t + plate + 11f * d, 15f * d, 0xAA67E8F9);
        drawGlassCard(c, l - 4f * d, t - 4f * d, l + plate + 4f * d, t + plate + 4f * d, 22f * d, true, ry);

        c.save();
        clipPath.reset();
        rf.set(l, t, l + plate, t + plate);
        clipPath.addRoundRect(rf, 18f * d, 18f * d, Path.Direction.CW);
        c.clipPath(clipPath);

        float divX = l + plate * wipe;
        if (bmpOrig != null) {
            c.save();
            c.clipRect(l, t, divX, t + plate);
            c.drawBitmap(bmpOrig, null, rf, pBmp);
            c.restore();
        }
        if (bmpEnh != null) {
            c.save();
            c.clipRect(divX, t, l + plate, t + plate);
            c.drawBitmap(bmpEnh, null, rf, pBmp);
            c.restore();
        }

        // Reticle box showing zoom crop source
        float rx0 = l + plate * 0.36f, ry0 = t + plate * 0.12f;
        float rw = plate * 0.34f, rh = plate * 0.24f;
        pStroke.setColor(0xAA67E8F9);
        pStroke.setStrokeWidth(1.2f * d);
        c.drawRoundRect(rx0, ry0, rx0 + rw, ry0 + rh, 6f * d, 6f * d, pStroke);

        // Cyan-white optical laser wipe
        pFill.setShader(new LinearGradient(divX - 22f * d, 0, divX + 22f * d, 0,
                new int[]{0x0067E8F9, 0x55FFFFFF, 0x0067E8F9}, null, Shader.TileMode.CLAMP));
        c.drawRect(divX - 22f * d, t, divX + 22f * d, t + plate, pFill);
        pFill.setShader(null);
        pFill.setColor(0xFFFFFFFF);
        c.drawRect(divX - 1.5f * d, t, divX + 1.5f * d, t + plate, pFill);
        c.drawCircle(divX, t + plate * 0.5f, 13.5f * d, pFill);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(9.5f * d);
        pText.setColor(0xFF09090B);
        c.drawText("⇄", divX, t + plate * 0.5f + 3.2f * d, pText);

        drawCornerChip(c, l + 9f * d, t + 9f * d, "341px", false);
        drawCornerChip(c, l + plate - 62f * d, t + 9f * d, "1364px", true);
        c.restore();

        // Animated dashed optical callout leader lines -> magnified 3× loupes!
        float zy = t + plate + 20f * d;
        float zh = 78f * d;
        float halfW = (plate - 12f * d) * 0.5f;
        float lxShift = -ry * 0.9f * d;
        pDash.setColor(0x8867E8F9);
        c.drawLine(rx0 + rw * 0.25f, ry0 + rh, l + halfW * 0.5f + lxShift, zy, pDash);
        c.drawLine(rx0 + rw * 0.75f, ry0 + rh, l + halfW * 1.5f + 12f * d + lxShift, zy, pDash);

        c.save();
        c.translate(lxShift, 0f);
        if (bmpOrig != null && bmpEnh != null) {
            drawZoomCrop(c, bmpOrig, l, zy, halfW, zh, "ORIGINAL 3×", false, ry);
            drawZoomCrop(c, bmpEnh, l + halfW + 12f * d, zy, halfW, zh, "AI 4× ZOOM", true, ry);
        }
        c.restore();

        // Dual REAL measured Mali-G57 MC2 shader-cache benchmark bars!
        float by = zy + zh + 15f * d;
        float barFill = easeOutCubic(clamp((p - 0.14f) / 0.34f, 0f, 1f));
        float barLeft = l + 80f * d;
        float barMaxW = plate - 80f * d;
        pMono.setTextAlign(Paint.Align.LEFT);
        pMono.setTextSize(8.1f * d);
        pMono.setColor(0xFFA1A1AA);
        c.drawText("FAST  2.3→0.9s", l, by + 7.5f * d, pMono);
        rf.set(barLeft, by + 1f * d, barLeft + barMaxW * barFill, by + 7f * d);
        pFill.setColor(0x553E3E4E);
        c.drawRoundRect(rf, 3.5f * d, 3.5f * d, pFill);
        rf.set(barLeft, by + 1f * d, barLeft + barMaxW * (894f / 2339f) * barFill, by + 7f * d);
        pFill.setShader(new LinearGradient(rf.left, 0, rf.right, 0, 0xFF06B6D4, 0xFFFFFFFF, Shader.TileMode.CLAMP));
        c.drawRoundRect(rf, 3.5f * d, 3.5f * d, pFill);
        pFill.setShader(null);
        pMono.setTextAlign(Paint.Align.RIGHT);
        pMono.setColor(0xFF67E8F9);
        c.drawText("2.62×", l + plate, by + 7.5f * d, pMono);

        float by2 = by + 14f * d;
        pMono.setTextAlign(Paint.Align.LEFT);
        pMono.setColor(0xFFA1A1AA);
        c.drawText("PRO   5.8→3.2s", l, by2 + 7.5f * d, pMono);
        rf.set(barLeft, by2 + 1f * d, barLeft + barMaxW * barFill, by2 + 7f * d);
        pFill.setColor(0x553E3E4E);
        c.drawRoundRect(rf, 3.5f * d, 3.5f * d, pFill);
        rf.set(barLeft, by2 + 1f * d, barLeft + barMaxW * (3155f / 5796f) * barFill, by2 + 7f * d);
        pFill.setShader(new LinearGradient(rf.left, 0, rf.right, 0, 0xFF38BDF8, 0xFFFFFFFF, Shader.TileMode.CLAMP));
        c.drawRoundRect(rf, 3.5f * d, 3.5f * d, pFill);
        pFill.setShader(null);
        pMono.setTextAlign(Paint.Align.RIGHT);
        pMono.setColor(0xFFFFFFFF);
        c.drawText("1.84×", l + plate, by2 + 7.5f * d, pMono);
    }

    private void drawCornerBrackets(Canvas c, float l, float t, float r, float b, float len, int col) {
        pStroke.setColor(col);
        pStroke.setStrokeWidth(1.8f * d);
        c.drawLine(l, t + len, l, t, pStroke); c.drawLine(l, t, l + len, t, pStroke);
        c.drawLine(r - len, t, r, t, pStroke); c.drawLine(r, t, r, t + len, pStroke);
        c.drawLine(l, b - len, l, b, pStroke); c.drawLine(l, b, l + len, b, pStroke);
        c.drawLine(r - len, b, r, b, pStroke); c.drawLine(r, b, r, b - len, pStroke);
    }

    private void drawZoomCrop(Canvas c, Bitmap src, float l, float t, float w, float h, String label, boolean hi, float ry) {
        drawGlassCard(c, l, t, l + w, t + h, 14f * d, hi, ry);
        int sw = src.getWidth(), sh = src.getHeight();
        int cw = Math.round(sw * 0.34f);
        int ch = Math.round(cw * (h / w));
        int sx0 = Math.round(sw * 0.36f);
        int sy0 = Math.round(sh * 0.12f);
        srcRect.set(sx0, sy0, Math.min(sw, sx0 + cw), Math.min(sh, sy0 + ch));
        c.save();
        clipPath.reset();
        rf.set(l + 2f * d, t + 2f * d, l + w - 2f * d, t + h - 2f * d);
        clipPath.addRoundRect(rf, 12f * d, 12f * d, Path.Direction.CW);
        c.clipPath(clipPath);
        c.drawBitmap(src, srcRect, rf, pBmp);
        c.restore();
        drawCornerChip(c, l + 6f * d, t + h - 21f * d, label, hi);
    }

    private void drawCornerChip(Canvas c, float x, float y, String txt, boolean bright) {
        pMono.setTextAlign(Paint.Align.LEFT);
        pMono.setTextSize(8.2f * d);
        float tw = pMono.measureText(txt) + 12f * d;
        rf.set(x, y, x + tw, y + 16f * d);
        pFill.setColor(bright ? 0xF2FFFFFF : 0xCC121216);
        c.drawRoundRect(rf, 8f * d, 8f * d, pFill);
        pMono.setColor(bright ? 0xFF09090B : 0xFFE4E4E7);
        c.drawText(txt, x + 6f * d, y + 11f * d, pMono);
    }

    // ---------------------------------------------------------
    // 07: CYLINDRICAL COVER-FLOW + SYMMETRIC EQ + PiP
    // ---------------------------------------------------------
    private void drawChLibraryPlayer(Canvas c, int w, int h, float p, float rx, float ry) {
        float topY = h * 0.135f;
        drawTitleBlock(c, w, topY, "06 · LIBRARY & PLAYER", "Smooth Playback",
                "3D carousel · Gestures · Symmetric EQ · PiP", ry);

        float cw = Math.min(w - 72f * d, 276f * d);
        float l = (w - cw) * 0.5f;
        float t = topY + 126f * d;
        float ch = 208f * d;
        float cx = w * 0.5f, cy = t + ch * 0.5f;

        float sweep = (float) Math.sin(p * Math.PI) * 1.18f;
        for (int i = -2; i <= 2; i++) {
            if (i == 0) continue;
            float offset = i * (62f * d * sweep);
            c.save();
            c.translate(offset - ry * (0.45f * Math.abs(i)) * d, Math.abs(i) * -10f * d);
            push3D(c, cx, cy, 2f, -i * 25f, 0f, Math.abs(i) * 70f * d);
            c.scale(1f - Math.abs(i) * 0.14f, 1f - Math.abs(i) * 0.14f, cx, cy);
            drawGlassCard(c, l, t, l + cw, t + ch, 20f * d, false, ry);
            c.restore();
        }

        float pipT = easeOutCubic(clamp((p - 0.62f) / 0.25f, 0f, 1f));
        float sc = lerp(1f, 0.56f, pipT);
        float tx = lerp(0f, 64f * d, pipT);
        float ty = lerp(0f, 52f * d, pipT);

        if (pipT > 0.08f) {
            pStroke.setColor(Color.argb(Math.round(pipT * 115), 255, 255, 255));
            pStroke.setStrokeWidth(1.2f * d);
            c.drawRoundRect(l - 12f * d, t - 26f * d, l + cw + 12f * d, t + ch + 46f * d, 24f * d, 24f * d, pStroke);
            pFill.setColor(Color.argb(Math.round(pipT * 30), 255, 255, 255));
            for (int row = 0; row < 3; row++) {
                float ryRow = t + row * 38f * d;
                c.drawRoundRect(l + 6f * d, ryRow, l + 132f * d, ryRow + 22f * d, 6f * d, 6f * d, pFill);
            }
        }

        c.save();
        c.translate(tx, ty);
        c.scale(sc, sc, cx, cy);
        drawGlassCard(c, l, t, l + cw, t + ch, 22f * d, true, ry);

        if (bmpEnh != null) {
            c.save();
            clipPath.reset();
            rf.set(l + 9f * d, t + 9f * d, l + cw - 9f * d, t + ch - 46f * d);
            clipPath.addRoundRect(rf, 14f * d, 14f * d, Path.Direction.CW);
            c.clipPath(clipPath);
            c.drawBitmap(bmpEnh, null, rf, pBmp);
            pFill.setColor(0x6E000000);
            c.drawRect(rf, pFill);
            c.restore();
        }

        // Mirrored 22-bar stereo audio equalizer
        int eqCount = 22;
        float eqW = (cw - 84f * d) / eqCount;
        float eqMid = t + ch - 62f * d;
        for (int i = 0; i < eqCount; i++) {
            float bh = (4f + 16f * Math.abs((float) Math.sin(globalTimeMs * 0.009 + i * 0.6))) * d;
            pFill.setColor(0xDDFFFFFF);
            c.drawRoundRect(l + 42f * d + i * eqW, eqMid - bh, l + 42f * d + (i + 1) * eqW - 2.6f * d, eqMid + bh * 0.45f, 2f * d, 2f * d, pFill);
        }

        float rail = 0.35f + 0.55f * (0.5f + 0.5f * (float) Math.sin(globalTimeMs * 0.004));
        drawMiniRail(c, l + 22f * d, t + 38f * d, t + ch - 78f * d, rail);
        drawMiniRail(c, l + cw - 22f * d, t + 38f * d, t + ch - 78f * d, 1f - rail * 0.55f);

        float pcy = t + (ch - 48f * d) * 0.5f;
        pFill.setColor(0xF0FFFFFF);
        c.drawCircle(cx, pcy, 22f * d, pFill);
        pFill.setColor(0xFF09090B);
        clipPath.reset();
        clipPath.moveTo(cx - 5f * d, pcy - 9f * d);
        clipPath.lineTo(cx + 10f * d, pcy);
        clipPath.lineTo(cx - 5f * d, pcy + 9f * d);
        clipPath.close();
        c.drawPath(clipPath, pFill);

        float sl = l + 16f * d, sr = l + cw - 16f * d, sy = t + ch - 22f * d;
        pFill.setColor(0xFF2B2B36);
        c.drawRoundRect(sl, sy - 2.5f * d, sr, sy + 2.5f * d, 3f * d, 3f * d, pFill);
        float sp = lerp(sl, sr, p);
        pFill.setColor(0xFFFFFFFF);
        c.drawRoundRect(sl, sy - 2.5f * d, sp, sy + 2.5f * d, 3f * d, 3f * d, pFill);
        c.drawCircle(sp, sy, 5.5f * d, pFill);
        c.restore();

        if (pipT > 0.2f) {
            drawSatelliteChip(c, cx - 22f * d, t + ch + 38f * d, "PiP WINDOW ACTIVE", true, 0f);
        }
    }

    private void drawMiniRail(Canvas c, float x, float top, float bot, float fill) {
        pFill.setColor(0x77000000);
        c.drawRoundRect(x - 3f * d, top, x + 3f * d, bot, 3f * d, 3f * d, pFill);
        pFill.setColor(0xFFFFFFFF);
        c.drawRoundRect(x - 3f * d, lerp(bot, top, clamp(fill, 0.1f, 1f)), x + 3f * d, bot, 3f * d, 3f * d, pFill);
    }

    // ---------------------------------------------------------
    // 08: AUTO-UPDATER (Spark Burst + Double Emerald Shockwave + Checkmark)
    // ---------------------------------------------------------
    private void drawChUpdater(Canvas c, int w, int h, float p, float rx, float ry) {
        float topY = h * 0.135f;
        drawTitleBlock(c, w, topY, "07 · AUTO-UPDATER", "Instant Updates",
                "In-app changelog · SHA-256 verified install", ry);

        float cw = Math.min(w - 56f * d, 312f * d);
        float l = (w - cw) * 0.5f;
        float t = topY + 112f * d;
        float ch = 310f * d;
        float cx = w * 0.5f, cy = t + ch * 0.5f;

        draw3DRing(c, cx, cy, cw * 0.58f, 18f + rx, globalTimeMs * 0.032f + ry, 36, 1.1f * d);
        drawGlassCard(c, l, t, l + cw, t + ch, 24f * d, true, ry);

        pFill.setColor(0xFFFFFFFF);
        rf.set(l + 20f * d, t + 22f * d, l + 108f * d, t + 44f * d);
        c.drawRoundRect(rf, 11f * d, 11f * d, pFill);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(9.5f * d);
        pText.setColor(0xFF09090B);
        c.drawText("NEW UPDATE", l + 64f * d, t + 36.5f * d, pText);

        pMono.setTextAlign(Paint.Align.LEFT);
        pMono.setTextSize(12.5f * d);
        pMono.setColor(0xFFFFFFFF);
        c.drawText("v9.9.0   →   v9.9.1", l + 20f * d, t + 74f * d, pMono);

        float shim = (globalTimeMs % 1400L) / 1400f;
        for (int i = 0; i < 4; i++) {
            float appear = easeOutCubic(clamp((p - i * 0.05f) / 0.16f, 0f, 1f));
            float ly = t + 98f * d + i * 20f * d;
            float lw = (cw - (i == 3 ? 112f : 54f) * d) * appear;
            pFill.setColor(0xFF282834);
            c.drawRoundRect(l + 20f * d, ly, l + 20f * d + lw, ly + 8.5f * d, 4f * d, 4f * d, pFill);
            if (appear > 0.8f) {
                pFill.setColor(0x30FFFFFF);
                c.drawCircle(l + 20f * d + shim * lw, ly + 4f * d, 16f * d, pFill);
            }
        }

        float dl = clamp((p - 0.22f) / 0.42f, 0f, 1f);
        float py = t + 194f * d;
        float pl = l + 20f * d, pr = l + cw - 20f * d;
        pFill.setColor(0xFF20202A);
        c.drawRoundRect(pl, py, pr, py + 9f * d, 5f * d, 5f * d, pFill);
        if (dl > 0.01f) {
            float ex = lerp(pl, pr, dl);
            pFill.setShader(new LinearGradient(pl, py, ex, py,
                    dl >= 1f ? 0xFF10B981 : 0xFF71717A,
                    dl >= 1f ? 0xFF4ADE80 : 0xFFFFFFFF, Shader.TileMode.CLAMP));
            c.drawRoundRect(pl, py, ex, py + 9f * d, 5f * d, 5f * d, pFill);
            pFill.setShader(null);
            if (dl < 1f) {
                pFill.setColor(0xFFFFFFFF);
                c.drawCircle(ex, py + 4.5f * d, 6.2f * d, pFill);
            }
        }

        pMono.setTextAlign(Paint.Align.LEFT);
        pMono.setTextSize(10.5f * d);
        pMono.setColor(dl >= 1f ? 0xFF4ADE80 : 0xFFA1A1AA);
        c.drawText(dl >= 1f ? "READY TO INSTALL" : (dl <= 0f ? "CONNECTING TO GITHUB…" : String.format("DOWNLOADING · %d%%", Math.round(dl * 100))),
                pl, py + 28f * d, pMono);

        // Double emerald shockwave + radial spark burst + animated path checkmark!
        float okT = clamp((p - 0.64f) / 0.28f, 0f, 1f);
        if (okT > 0.01f) {
            fireBeat(16);
            float ky = t + ch - 46f * d;
            pStroke.setColor(Color.argb(Math.round((1f - okT) * 230), 74, 222, 128));
            pStroke.setStrokeWidth(2.4f * d);
            c.drawCircle(cx, ky, (14f + okT * 42f) * d, pStroke);
            pStroke.setColor(Color.argb(Math.round((1f - okT) * 140), 94, 234, 212));
            pStroke.setStrokeWidth(1.5f * d);
            c.drawCircle(cx, ky, (10f + okT * 64f) * d, pStroke);

            // Particle spark burst
            for (int i = 0; i < SPARK_COUNT; i++) {
                float dist = okT * 56f * d * spkLife[i];
                float sx = cx + spkVx[i] * dist;
                float sy = ky + spkVy[i] * dist;
                pFill.setColor(Color.argb(Math.round((1f - okT) * 220), 110, 231, 183));
                c.drawCircle(sx, sy, (2.4f * (1f - okT * 0.5f)) * d, pFill);
            }

            pFill.setColor(0xFF142A1E);
            c.drawCircle(cx, ky, 20f * d, pFill);
            pStroke.setColor(0xFF4ADE80);
            pStroke.setStrokeWidth(1.7f * d);
            c.drawCircle(cx, ky, 20f * d, pStroke);

            checkPath.reset();
            checkPath.moveTo(cx - 8f * d, ky + 1f * d);
            checkPath.lineTo(cx - 2f * d, ky + 7f * d);
            checkPath.lineTo(cx + 9f * d, ky - 6f * d);
            pathMeasure.setPath(checkPath, false);
            checkSubPath.reset();
            pathMeasure.getSegment(0f, pathMeasure.getLength() * easeOutCubic(okT), checkSubPath, true);
            pStroke.setStrokeWidth(2.8f * d);
            c.drawPath(checkSubPath, pStroke);

            pMono.setTextAlign(Paint.Align.CENTER);
            pMono.setTextSize(9.5f * d);
            pMono.setColor(0xFF4ADE80);
            c.drawText("SHA-256 VERIFIED · SIGNED v2+v3", cx, t + ch - 13f * d, pMono);
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float easeOutCubic(float t) {
        float u = 1f - t;
        return 1f - u * u * u;
    }

    private static float easeOutBack(float t) {
        float c1 = 1.70158f;
        float c3 = c1 + 1f;
        float x = t - 1f;
        return 1f + c3 * x * x * x + c1 * x * x;
    }
}
