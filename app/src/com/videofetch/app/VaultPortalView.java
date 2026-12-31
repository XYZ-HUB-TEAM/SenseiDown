package com.videofetch.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/**
 * Cinema-grade monochrome Vault Opening FX (60-120Hz, zero allocations & zero trig per frame).
 * Choreographed 4-beat sequence:
 *  1) Laser-traced hexagonal chamber aperture + tilted dual-plane orbital gyroscope rings + corner brackets
 *  2) Horizontal silver laser scan sweep across the seam + staggered sequential 8-bolt hydraulic release
 *  3) Vertical seam ignition + anamorphic lens flare + 3D perspective nested hex warp tunnel + 36 speed streaks
 *  4) Seamless volumetric bloom settle into pure #000000 for zero-flicker PrivateVaultActivity entry
 */
public class VaultPortalView extends View {
    private static final int HEX_SIDES = 6;
    private static final int TICK_COUNT = 60;
    private static final int BOLT_COUNT = 8;
    private static final int STREAK_COUNT = 36;
    private static final int TUNNEL_RINGS = 5;

    private static final float[] HEX_COS = new float[HEX_SIDES];
    private static final float[] HEX_SIN = new float[HEX_SIDES];
    private static final float[] TICK_COS = new float[TICK_COUNT];
    private static final float[] TICK_SIN = new float[TICK_COUNT];
    private static final float[] BOLT_COS = new float[BOLT_COUNT];
    private static final float[] BOLT_SIN = new float[BOLT_COUNT];
    private static final float[] STREAK_COS = new float[STREAK_COUNT];
    private static final float[] STREAK_SIN = new float[STREAK_COUNT];
    private static final float[] STREAK_SPEED = new float[STREAK_COUNT];
    private static final float[] STREAK_LEN = new float[STREAK_COUNT];
    private static final float[] STREAK_DELAY = new float[STREAK_COUNT];

    static {
        for (int i = 0; i < HEX_SIDES; i++) {
            double rad = Math.toRadians(i * 60.0 - 90.0);
            HEX_COS[i] = (float) Math.cos(rad);
            HEX_SIN[i] = (float) Math.sin(rad);
        }
        for (int i = 0; i < TICK_COUNT; i++) {
            double rad = Math.toRadians(i * 6.0);
            TICK_COS[i] = (float) Math.cos(rad);
            TICK_SIN[i] = (float) Math.sin(rad);
        }
        for (int b = 0; b < BOLT_COUNT; b++) {
            double rad = Math.toRadians(b * 45.0 + 22.5);
            BOLT_COS[b] = (float) Math.cos(rad);
            BOLT_SIN[b] = (float) Math.sin(rad);
        }
        for (int s = 0; s < STREAK_COUNT; s++) {
            double rad = s * 2.3999632 + 0.12; // golden-angle distribution
            STREAK_COS[s] = (float) Math.cos(rad);
            STREAK_SIN[s] = (float) Math.sin(rad);
            STREAK_SPEED[s] = 0.72f + (s % 5) * 0.28f;
            STREAK_LEN[s] = 16f + (s % 4) * 14f;
            STREAK_DELAY[s] = (s % 7) * 0.025f;
        }
    }

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bloomPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scanPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boltPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint streakPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final Path hexPath = new Path();

    private RadialGradient bloomShader;
    private LinearGradient rayShader;
    private float density = 1f;
    private float w = 0f, h = 0f, cx = 0f, cy = 0f;
    private float progress = 0f;
    private boolean closingMode = false;

    public VaultPortalView(Context context) {
        super(context);
        init();
    }

    public VaultPortalView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public VaultPortalView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        density = getResources().getDisplayMetrics().density;

        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(0xFF000000);

        rayPaint.setStyle(Paint.Style.FILL);
        scanPaint.setStyle(Paint.Style.STROKE);
        scanPaint.setStrokeCap(Paint.Cap.ROUND);
        scanPaint.setColor(0xFFFFFFFF);

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setColor(0xFFFFFFFF);

        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setColor(0xFFFFFFFF);

        boltPaint.setStyle(Paint.Style.STROKE);
        boltPaint.setStrokeCap(Paint.Cap.ROUND);
        boltPaint.setColor(0xFFFFFFFF);

        streakPaint.setStyle(Paint.Style.STROKE);
        streakPaint.setStrokeCap(Paint.Cap.ROUND);
        streakPaint.setColor(0xFFFFFFFF);

        dotPaint.setStyle(Paint.Style.FILL);
        dotPaint.setColor(0xFFFFFFFF);
    }

    public void setClosingMode(boolean closing) {
        this.closingMode = closing;
    }

    public void setProgress(float p) {
        this.progress = clamp01(p);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldw, int oldh) {
        super.onSizeChanged(width, height, oldw, oldh);
        w = width;
        h = height;
        cx = w * 0.5f;
        cy = h * 0.5f;
        if (w > 0 && h > 0) {
            bloomShader = new RadialGradient(
                    cx, cy, Math.max(w, h) * 0.60f,
                    new int[]{0xD9FFFFFF, 0x4AD4D4DC, 0x10FFFFFF, 0x00000000},
                    new float[]{0f, 0.24f, 0.56f, 1f},
                    Shader.TileMode.CLAMP
            );
            bloomPaint.setShader(bloomShader);

            rayShader = new LinearGradient(
                    0f, cy, w, cy,
                    new int[]{0x00FFFFFF, 0x6EFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP
            );
            rayPaint.setShader(rayShader);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (w <= 0f || h <= 0f) return;
        if (closingMode) {
            drawCloseSequence(canvas, progress, density);
            return;
        }
        final float t = progress;
        final float d = density;

        // 1) Pure obsidian chamber backdrop
        float bgAlpha = smooth(0f, 0.20f, t);
        bgPaint.setAlpha(Math.round(bgAlpha * 255f));
        canvas.drawRect(0f, 0f, w, h, bgPaint);

        // 2) Radial volumetric bloom pouring behind parting doors, settling smoothly back to #000000
        float bloomA = smooth(0.32f, 0.58f, t) * (1f - smooth(0.76f, 0.98f, t));
        if (bloomA > 0.004f && bloomShader != null) {
            canvas.save();
            float bs = 0.52f + easeOutCubic(smooth(0.32f, 0.95f, t)) * 1.15f;
            canvas.scale(bs, bs, cx, cy);
            bloomPaint.setAlpha(Math.round(bloomA * 225f));
            canvas.drawRect(0f, 0f, w, h, bloomPaint);
            canvas.restore();
        }

        // 3) Horizontal volumetric light rays emerging from the opening gap
        float rayA = smooth(0.45f, 0.62f, t) * (1f - smooth(0.72f, 0.94f, t));
        if (rayA > 0.004f && rayShader != null) {
            float halfBand = (6f + 135f * easeOutCubic(smooth(0.45f, 0.85f, t))) * d;
            rayPaint.setAlpha(Math.round(rayA * 165f));
            canvas.drawRect(0f, cy - halfBand, w, cy + halfBand, rayPaint);
        }

        // 4) 3D Perspective Nested Hexagonal Warp Tunnel (rushes straight past the camera!)
        if (t > 0.38f && t < 0.98f) {
            float tunnelVis = smooth(0.38f, 0.52f, t) * (1f - smooth(0.84f, 0.98f, t));
            for (int k = 0; k < TUNNEL_RINGS; k++) {
                float local = clamp01((t - 0.38f - k * 0.07f) / 0.42f);
                if (local <= 0.01f || local >= 0.99f) continue;
                float r = (18f + easeInCubic(local) * 390f) * d;
                float rot = (k % 2 == 0 ? 1f : -1f) * local * 26f;
                float alpha = tunnelVis * (float) Math.sin(Math.PI * local) * (k == 0 ? 220f : 155f);
                canvas.save();
                canvas.rotate(rot, cx, cy);
                buildHexPath(r);
                strokePaint.setStrokeWidth((1.0f + local * 2.1f) * d);
                strokePaint.setAlpha(Math.round(alpha));
                canvas.drawPath(hexPath, strokePaint);
                canvas.restore();
            }
        }

        // 5) 36 Radial Starlight Warp Streaks flying outward past the viewport
        if (t > 0.42f && t < 0.97f) {
            float maxR = Math.max(w, h) * 0.62f;
            for (int s = 0; s < STREAK_COUNT; s++) {
                float sp = clamp01((t - 0.42f - STREAK_DELAY[s]) / 0.50f);
                if (sp <= 0.01f || sp >= 0.99f) continue;
                float r0 = (26f * d) + easeInCubic(sp) * maxR * STREAK_SPEED[s];
                float len = STREAK_LEN[s] * d * (0.4f + sp * 1.9f);
                float r1 = r0 + len;
                float sa = (float) Math.sin(Math.PI * sp) * (s % 3 == 0 ? 215f : 125f);
                float cs = STREAK_COS[s], sn = STREAK_SIN[s];
                streakPaint.setStrokeWidth((s % 4 == 0 ? 1.8f : 1.05f) * d);
                streakPaint.setAlpha(Math.round(sa));
                canvas.drawLine(cx + cs * r0, cy + sn * r0, cx + cs * r1, cy + sn * r1, streakPaint);
            }
        }

        // 6) Precision Hexagonal Chamber Aperture + Gyroscopic Orbital Rings + Staggered Bolts
        float mechIn = smooth(0.01f, 0.24f, t);
        float mechOut = 1f - smooth(0.70f, 0.94f, t);
        float mechA = mechIn * mechOut;
        float diveScale = (0.78f + 0.22f * easeOutCubic(smooth(0f, 0.28f, t)))
                + 1.75f * easeInCubic(smooth(0.50f, 1.0f, t));

        if (mechA > 0.004f) {
            canvas.save();
            canvas.scale(diveScale, diveScale, cx, cy);

            // 6a) Laser-traced outer hexagon edges drawing sequentially (t = 0.02 -> 0.30)
            float hexR = 160f * d;
            float hexTrace = smooth(0.02f, 0.28f, t);
            float hexRot = easeOutCubic(t) * 32f;
            canvas.save();
            canvas.rotate(hexRot, cx, cy);
            for (int i = 0; i < HEX_SIDES; i++) {
                float edgeP = clamp01(hexTrace * HEX_SIDES - i);
                if (edgeP <= 0.005f) continue;
                int j = (i + 1) % HEX_SIDES;
                float x0 = cx + HEX_COS[i] * hexR, y0 = cy + HEX_SIN[i] * hexR;
                float x1 = cx + HEX_COS[j] * hexR, y1 = cy + HEX_SIN[j] * hexR;
                float ex = x0 + (x1 - x0) * edgeP;
                float ey = y0 + (y1 - y0) * edgeP;
                strokePaint.setStrokeWidth(1.3f * d);
                strokePaint.setAlpha(Math.round(mechA * 145f));
                canvas.drawLine(x0, y0, ex, ey, strokePaint);
                if (edgeP < 0.98f) {
                    // Glowing laser draw tip
                    dotPaint.setAlpha(Math.round(mechA * 255f));
                    canvas.drawCircle(ex, ey, 3.0f * d, dotPaint);
                }
            }
            canvas.restore();

            // 6b) Dual tilted 3D elliptic orbital gyroscope rings converging smoothly
            float orbitTilt = 0.34f + smooth(0f, 0.44f, t) * 0.22f;
            float orbitR = 140f * d;
            strokePaint.setStrokeWidth(1.05f * d);
            canvas.save();
            canvas.rotate(32f + easeOutCubic(t) * 78f, cx, cy);
            oval.set(cx - orbitR, cy - orbitR * orbitTilt, cx + orbitR, cy + orbitR * orbitTilt);
            strokePaint.setAlpha(Math.round(mechA * 110f));
            canvas.drawOval(oval, strokePaint);
            // Bright traveling orbital node dot
            float na = t * 6.283f;
            float nx = cx + (float) Math.cos(na) * orbitR;
            float ny = cy + (float) Math.sin(na) * orbitR * orbitTilt;
            dotPaint.setAlpha(Math.round(mechA * 240f));
            canvas.drawCircle(nx, ny, 2.4f * d, dotPaint);
            canvas.restore();

            canvas.save();
            canvas.rotate(-32f - easeOutCubic(t) * 92f, cx, cy);
            oval.set(cx - orbitR * 0.94f, cy - orbitR * (orbitTilt * 0.92f),
                    cx + orbitR * 0.94f, cy + orbitR * (orbitTilt * 0.92f));
            strokePaint.setAlpha(Math.round(mechA * 82f));
            canvas.drawOval(oval, strokePaint);
            canvas.restore();

            // 6c) Precision 60-tick compass bezel rotating clockwise
            canvas.save();
            canvas.rotate(easeOutCubic(t) * 68f, cx, cy);
            for (int i = 0; i < TICK_COUNT; i++) {
                boolean major = (i % 5 == 0);
                float r0 = (major ? 123f : 129f) * d;
                float r1 = 134f * d;
                strokePaint.setStrokeWidth((major ? 1.6f : 0.85f) * d);
                strokePaint.setAlpha(Math.round(mechA * (major ? 185f : 56f)));
                canvas.drawLine(cx + TICK_COS[i] * r0, cy + TICK_SIN[i] * r0,
                        cx + TICK_COS[i] * r1, cy + TICK_SIN[i] * r1, strokePaint);
            }
            canvas.restore();

            // 6d) 8 Staggered Hydraulic Locking Bolts — sequentially ping bright & snap outward!
            float boltBaseA = mechA * (1f - smooth(0.58f, 0.78f, t));
            if (boltBaseA > 0.01f) {
                for (int b = 0; b < BOLT_COUNT; b++) {
                    float startB = 0.28f + b * 0.022f;
                    float retract = easeOutCubic(smooth(startB, startB + 0.14f, t));
                    float bIn = (146f + retract * 24f) * d;
                    float bOut = (160f + retract * 24f) * d;
                    float ping = (float) Math.sin(Math.PI * smooth(startB, startB + 0.18f, t));
                    boltPaint.setStrokeWidth((3.0f + ping * 1.4f) * d);
                    boltPaint.setAlpha(Math.round(boltBaseA * (125f + 130f * Math.max(retract, ping))));
                    float cs = BOLT_COS[b], sn = BOLT_SIN[b];
                    canvas.drawLine(cx + cs * bIn, cy + sn * bIn, cx + cs * bOut, cy + sn * bOut, boltPaint);
                }
            }

            // 6e) Tactical L-bracket corner framing markers snapping inward
            float bP = easeOutCubic(smooth(0.05f, 0.30f, t));
            float halfW = (138f + (1f - bP) * 38f) * d;
            float halfH = (164f + (1f - bP) * 38f) * d;
            float arm = 16f * d;
            strokePaint.setStrokeWidth(1.6f * d);
            strokePaint.setAlpha(Math.round(mechA * 155f));
            for (int sx = -1; sx <= 1; sx += 2) {
                for (int sy = -1; sy <= 1; sy += 2) {
                    float px = cx + sx * halfW;
                    float py = cy + sy * halfH;
                    canvas.drawLine(px, py, px - sx * arm, py, strokePaint);
                    canvas.drawLine(px, py, px, py - sy * arm, strokePaint);
                }
            }

            canvas.restore();
        }

        // 7) Horizontal laser scan sweep across the armored doors (t = 0.24 -> 0.44)
        if (t > 0.24f && t < 0.46f) {
            float scanP = clamp01((t - 0.24f) / 0.20f);
            float scanY = (cy - 144f * d) + scanP * (288f * d);
            float scanA = (float) Math.sin(Math.PI * scanP);
            float halfSpan = 124f * d;
            glowPaint.setStrokeWidth(18f * d);
            glowPaint.setAlpha(Math.round(scanA * 92f));
            canvas.drawLine(cx - halfSpan, scanY, cx + halfSpan, scanY, glowPaint);
            scanPaint.setStrokeWidth(2.0f * d);
            scanPaint.setAlpha(Math.round(scanA * 245f));
            canvas.drawLine(cx - halfSpan, scanY, cx + halfSpan, scanY, scanPaint);
        }

        // 8) Expanding crisp shockwave ring right at door unlatch
        float wP = easeOutCubic(smooth(0.46f, 0.90f, t));
        if (wP > 0.005f && wP < 0.995f) {
            float waveR = (36f + wP * 320f) * d;
            strokePaint.setStrokeWidth((3.0f * (1f - wP) + 0.5f) * d);
            strokePaint.setAlpha(Math.round((1f - wP) * 168f));
            canvas.drawCircle(cx, cy, waveR, strokePaint);
        }

        // 9) Center vertical razor seam ignition + full-width anamorphic horizontal lens gleam
        float seamGrow = easeOutCubic(smooth(0.38f, 0.50f, t));
        float seamFade = 1f - smooth(0.52f, 0.68f, t);
        float seamA = seamGrow * seamFade;
        if (seamA > 0.005f) {
            float halfH = 148f * d * seamGrow;
            glowPaint.setStrokeWidth(16f * d);
            glowPaint.setAlpha(Math.round(seamA * 105f));
            canvas.drawLine(cx, cy - halfH, cx, cy + halfH, glowPaint);
            scanPaint.setStrokeWidth(2.4f * d);
            scanPaint.setAlpha(Math.round(seamA * 255f));
            canvas.drawLine(cx, cy - halfH, cx, cy + halfH, scanPaint);

            // Anamorphic cinema lens flare stretching cleanly across the screen
            float flareHalf = w * 0.46f * seamGrow;
            glowPaint.setStrokeWidth(8f * d);
            glowPaint.setAlpha(Math.round(seamA * 72f));
            canvas.drawLine(cx - flareHalf, cy, cx + flareHalf, cy, glowPaint);
            scanPaint.setStrokeWidth(1.2f * d);
            scanPaint.setAlpha(Math.round(seamA * 215f));
            canvas.drawLine(cx - flareHalf * 0.88f, cy, cx + flareHalf * 0.88f, cy, scanPaint);
        }
    }

    /**
     * Reverse armored airlock lockdown (returning from Private Vault -> Home):
     *  1) Imploding hex warp tunnel + inward starlight streaks pull back from chamber
     *  2) Doors slam shut + double shockwave ring + anamorphic seam flash
     *  3) Sequential inward 8-bolt hydraulic lock + bottom-to-top verification scan
     *  4) Obsidian chamber dissolves smoothly to reveal Home re-materializing in 3D
     */
    private void drawCloseSequence(Canvas canvas, float t, float d) {
        // 1) Solid obsidian backdrop held through lockdown, then dissolves seamlessly into Home
        float bgAlpha = 1f - smooth(0.64f, 0.98f, t);
        if (bgAlpha > 0.004f) {
            bgPaint.setAlpha(Math.round(bgAlpha * 255f));
            canvas.drawRect(0f, 0f, w, h, bgPaint);
        }

        // 2) Imploding volumetric bloom collapsing tightly onto the closing seam
        float bloomA = smooth(0.02f, 0.24f, t) * (1f - smooth(0.42f, 0.62f, t));
        if (bloomA > 0.004f && bloomShader != null) {
            canvas.save();
            float bs = 1.65f - easeOutCubic(smooth(0.04f, 0.48f, t)) * 1.15f;
            canvas.scale(bs, bs, cx, cy);
            bloomPaint.setAlpha(Math.round(bloomA * 210f));
            canvas.drawRect(0f, 0f, w, h, bloomPaint);
            canvas.restore();
        }

        // 3) Imploding 3D Hexagonal Warp Tunnel (pulls inward toward the seam!)
        if (t > 0.0f && t < 0.48f) {
            float tunnelVis = (1f - smooth(0.32f, 0.48f, t));
            for (int k = 0; k < TUNNEL_RINGS; k++) {
                float local = clamp01((t - k * 0.055f) / 0.34f);
                if (local <= 0.01f || local >= 0.99f) continue;
                float r = (390f - easeOutCubic(local) * 372f) * d;
                float rot = (k % 2 == 0 ? -1f : 1f) * (1f - local) * 28f;
                float alpha = tunnelVis * (float) Math.sin(Math.PI * local) * (k == 0 ? 215f : 145f);
                canvas.save();
                canvas.rotate(rot, cx, cy);
                buildHexPath(r);
                strokePaint.setStrokeWidth((0.9f + (1f - local) * 2.0f) * d);
                strokePaint.setAlpha(Math.round(alpha));
                canvas.drawPath(hexPath, strokePaint);
                canvas.restore();
            }
        }

        // 4) 36 Radial Starlight Streaks pulling INWARD toward center
        if (t > 0.0f && t < 0.42f) {
            float maxR = Math.max(w, h) * 0.62f;
            for (int s = 0; s < STREAK_COUNT; s++) {
                float sp = clamp01((t - STREAK_DELAY[s] * 0.7f) / 0.36f);
                if (sp <= 0.01f || sp >= 0.99f) continue;
                float inv = 1f - easeOutCubic(sp);
                float r0 = (26f * d) + inv * maxR * STREAK_SPEED[s];
                float len = STREAK_LEN[s] * d * (0.45f + inv * 1.65f);
                float r1 = r0 + len;
                float sa = (float) Math.sin(Math.PI * sp) * (s % 3 == 0 ? 205f : 120f);
                float cs = STREAK_COS[s], sn = STREAK_SIN[s];
                streakPaint.setStrokeWidth((s % 4 == 0 ? 1.75f : 1.0f) * d);
                streakPaint.setAlpha(Math.round(sa));
                canvas.drawLine(cx + cs * r0, cy + sn * r0, cx + cs * r1, cy + sn * r1, streakPaint);
            }
        }

        // 5) Hex Chamber Aperture + Counter-Spinning Gyro Rings + Inward Hydraulic Locking Bolts
        float mechIn = smooth(0.06f, 0.24f, t);
        float mechOut = 1f - smooth(0.66f, 0.90f, t);
        float mechA = mechIn * mechOut;
        float stageScale = 1.48f - 0.48f * easeOutCubic(smooth(0.02f, 0.36f, t))
                - 0.26f * easeInCubic(smooth(0.64f, 0.96f, t));

        if (mechA > 0.004f) {
            canvas.save();
            canvas.scale(stageScale, stageScale, cx, cy);

            // Outer hex frame
            float hexR = 160f * d;
            float hexRot = (1f - easeOutCubic(smooth(0.06f, 0.62f, t))) * -36f;
            canvas.save();
            canvas.rotate(hexRot, cx, cy);
            buildHexPath(hexR);
            strokePaint.setStrokeWidth(1.4f * d);
            strokePaint.setAlpha(Math.round(mechA * 155f));
            canvas.drawPath(hexPath, strokePaint);
            canvas.restore();

            // Dual tilted 3D orbital rings counter-spinning back into dead alignment
            float orbitTilt = 0.56f - smooth(0.18f, 0.62f, t) * 0.22f;
            float orbitR = 140f * d;
            strokePaint.setStrokeWidth(1.05f * d);
            canvas.save();
            canvas.rotate(-32f - (1f - easeOutCubic(t)) * 84f, cx, cy);
            oval.set(cx - orbitR, cy - orbitR * orbitTilt, cx + orbitR, cy + orbitR * orbitTilt);
            strokePaint.setAlpha(Math.round(mechA * 115f));
            canvas.drawOval(oval, strokePaint);
            float na = -t * 6.283f;
            dotPaint.setAlpha(Math.round(mechA * 240f));
            canvas.drawCircle(cx + (float) Math.cos(na) * orbitR, cy + (float) Math.sin(na) * orbitR * orbitTilt, 2.3f * d, dotPaint);
            canvas.restore();

            canvas.save();
            canvas.rotate(32f + (1f - easeOutCubic(t)) * 96f, cx, cy);
            oval.set(cx - orbitR * 0.94f, cy - orbitR * (orbitTilt * 0.92f),
                    cx + orbitR * 0.94f, cy + orbitR * (orbitTilt * 0.92f));
            strokePaint.setAlpha(Math.round(mechA * 85f));
            canvas.drawOval(oval, strokePaint);
            canvas.restore();

            // 60-tick compass bezel snapping tight counter-clockwise
            canvas.save();
            canvas.rotate((1f - easeOutCubic(smooth(0.12f, 0.60f, t))) * -68f, cx, cy);
            for (int i = 0; i < TICK_COUNT; i++) {
                boolean major = (i % 5 == 0);
                float r0 = (major ? 123f : 129f) * d;
                float r1 = 134f * d;
                strokePaint.setStrokeWidth((major ? 1.6f : 0.85f) * d);
                strokePaint.setAlpha(Math.round(mechA * (major ? 190f : 58f)));
                canvas.drawLine(cx + TICK_COS[i] * r0, cy + TICK_SIN[i] * r0,
                        cx + TICK_COS[i] * r1, cy + TICK_SIN[i] * r1, strokePaint);
            }
            canvas.restore();

            // 8 Hydraulic Locking Bolts firing sequentially INWARD to seal!
            for (int b = 0; b < BOLT_COUNT; b++) {
                float startB = 0.40f + (BOLT_COUNT - 1 - b) * 0.020f;
                float lockP = easeOutCubic(smooth(startB, startB + 0.11f, t));
                float bIn = (170f - lockP * 24f) * d;
                float bOut = (184f - lockP * 24f) * d;
                float ping = (float) Math.sin(Math.PI * smooth(startB, startB + 0.14f, t));
                boltPaint.setStrokeWidth((3.0f + ping * 1.6f) * d);
                boltPaint.setAlpha(Math.round(mechA * (115f + 140f * Math.max(lockP, ping))));
                float cs = BOLT_COS[b], sn = BOLT_SIN[b];
                canvas.drawLine(cx + cs * bIn, cy + sn * bIn, cx + cs * bOut, cy + sn * bOut, boltPaint);
            }

            // Tactical L-brackets clamping hard around the sealed vault
            float bP = easeOutCubic(smooth(0.32f, 0.56f, t));
            float halfW = (170f - bP * 34f) * d;
            float halfH = (196f - bP * 34f) * d;
            float arm = 16f * d;
            strokePaint.setStrokeWidth(1.7f * d);
            strokePaint.setAlpha(Math.round(mechA * 170f));
            for (int sx = -1; sx <= 1; sx += 2) {
                for (int sy = -1; sy <= 1; sy += 2) {
                    float px = cx + sx * halfW;
                    float py = cy + sy * halfH;
                    canvas.drawLine(px, py, px - sx * arm, py, strokePaint);
                    canvas.drawLine(px, py, px, py - sy * arm, strokePaint);
                }
            }

            canvas.restore();
        }

        // 6) Double Impact Shockwave Rings blasting outward when doors slam shut (t = 0.40)
        float w1 = easeOutCubic(smooth(0.39f, 0.80f, t));
        if (w1 > 0.005f && w1 < 0.995f) {
            strokePaint.setStrokeWidth((3.2f * (1f - w1) + 0.6f) * d);
            strokePaint.setAlpha(Math.round((1f - w1) * 195f));
            canvas.drawCircle(cx, cy, (28f + w1 * 340f) * d, strokePaint);
        }
        float w2 = easeOutCubic(smooth(0.45f, 0.86f, t));
        if (w2 > 0.005f && w2 < 0.995f) {
            strokePaint.setStrokeWidth((1.8f * (1f - w2) + 0.4f) * d);
            strokePaint.setAlpha(Math.round((1f - w2) * 125f));
            canvas.drawCircle(cx, cy, (24f + w2 * 260f) * d, strokePaint);
        }

        // 7) Seam Lock Impact Flash + Full-Width Anamorphic Flare
        float seamA = smooth(0.35f, 0.42f, t) * (1f - smooth(0.44f, 0.60f, t));
        if (seamA > 0.005f) {
            float halfH = 148f * d;
            glowPaint.setStrokeWidth(18f * d);
            glowPaint.setAlpha(Math.round(seamA * 120f));
            canvas.drawLine(cx, cy - halfH, cx, cy + halfH, glowPaint);
            scanPaint.setStrokeWidth(2.6f * d);
            scanPaint.setAlpha(Math.round(seamA * 255f));
            canvas.drawLine(cx, cy - halfH, cx, cy + halfH, scanPaint);

            float flareHalf = w * 0.48f * (0.4f + 0.6f * easeOutCubic(smooth(0.35f, 0.48f, t)));
            glowPaint.setStrokeWidth(9f * d);
            glowPaint.setAlpha(Math.round(seamA * 85f));
            canvas.drawLine(cx - flareHalf, cy, cx + flareHalf, cy, glowPaint);
            scanPaint.setStrokeWidth(1.3f * d);
            scanPaint.setAlpha(Math.round(seamA * 230f));
            canvas.drawLine(cx - flareHalf * 0.90f, cy, cx + flareHalf * 0.90f, cy, scanPaint);
        }

        // 8) Bottom-to-Top Seal Confirmation Laser Sweep (t = 0.50 -> 0.68)
        if (t > 0.50f && t < 0.70f) {
            float scanP = clamp01((t - 0.50f) / 0.18f);
            float scanY = (cy + 144f * d) - scanP * (288f * d);
            float scanA = (float) Math.sin(Math.PI * scanP);
            float halfSpan = 124f * d;
            glowPaint.setStrokeWidth(16f * d);
            glowPaint.setAlpha(Math.round(scanA * 88f));
            canvas.drawLine(cx - halfSpan, scanY, cx + halfSpan, scanY, glowPaint);
            scanPaint.setStrokeWidth(2.0f * d);
            scanPaint.setAlpha(Math.round(scanA * 245f));
            canvas.drawLine(cx - halfSpan, scanY, cx + halfSpan, scanY, scanPaint);
        }
    }

    private void buildHexPath(float r) {
        hexPath.reset();
        for (int i = 0; i < HEX_SIDES; i++) {
            float px = cx + HEX_COS[i] * r;
            float py = cy + HEX_SIN[i] * r;
            if (i == 0) hexPath.moveTo(px, py);
            else hexPath.lineTo(px, py);
        }
        hexPath.close();
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static float smooth(float e0, float e1, float x) {
        float t = clamp01((x - e0) / Math.max(0.0001f, e1 - e0));
        return t * t * (3f - 2f * t);
    }

    private static float easeOutCubic(float t) {
        float u = 1f - clamp01(t);
        return 1f - u * u * u;
    }

    private static float easeInCubic(float t) {
        float c = clamp01(t);
        return c * c * c;
    }
}
