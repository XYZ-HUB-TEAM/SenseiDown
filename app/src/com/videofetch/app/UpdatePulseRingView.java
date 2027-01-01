package com.videofetch.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Lightweight animated radar / breathing halo / shockwave ring view
 * used behind the icon tile in Settings' Software Update card and Update dialog.
 */
public class UpdatePulseRingView extends View {
    public static final int MODE_IDLE = 0;
    public static final int MODE_SCANNING = 1;
    public static final int MODE_AVAILABLE = 2;
    public static final int MODE_LATEST = 3;
    public static final int MODE_ERROR = 4;

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();

    private int mode = MODE_IDLE;
    private float phase = 0f;
    private ValueAnimator animator;

    public UpdatePulseRingView(Context ctx) {
        this(ctx, null);
    }

    public UpdatePulseRingView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        float d = ctx.getResources().getDisplayMetrics().density;
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(1.5f * d);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeWidth(2.0f * d);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStyle(Paint.Style.FILL);
    }

    public void setMode(int newMode) {
        this.mode = newMode;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (newMode == MODE_SCANNING || newMode == MODE_AVAILABLE) {
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(newMode == MODE_SCANNING ? 1350L : 1900L);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(a -> {
                phase = (Float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        } else if (newMode == MODE_LATEST) {
            // Single crisp expanding emerald shockwave
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(900L);
            animator.addUpdateListener(a -> {
                phase = (Float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        } else {
            phase = 0f;
            invalidate();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float maxR = Math.min(cx, cy) - 2f;
        float innerR = maxR * 0.58f;

        if (mode == MODE_SCANNING) {
            // Soft dual sonar pulse rings
            for (int i = 0; i < 2; i++) {
                float p = (phase + i * 0.5f) % 1f;
                float r = innerR + (maxR - innerR) * p;
                int a = Math.round((1f - p) * 140f);
                ringPaint.setColor((a << 24) | 0xFFFFFF);
                canvas.drawCircle(cx, cy, r, ringPaint);
            }
            // Crisp orbiting radar sweep arc
            float sweepR = maxR * 0.88f;
            arcRect.set(cx - sweepR, cy - sweepR, cx + sweepR, cy + sweepR);
            arcPaint.setColor(0xE8FFFFFF);
            canvas.drawArc(arcRect, phase * 360f, 68f, false, arcPaint);
            arcPaint.setColor(0x55FFFFFF);
            canvas.drawArc(arcRect, phase * 360f + 180f, 40f, false, arcPaint);
        } else if (mode == MODE_AVAILABLE) {
            // Luminous breathing halo + dual pulse
            float breathe = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 2.0);
            int ga = Math.round(28 + breathe * 44);
            glowPaint.setColor((ga << 24) | 0xFFFFFF);
            canvas.drawCircle(cx, cy, maxR * (0.76f + breathe * 0.14f), glowPaint);

            float p1 = phase;
            float r1 = innerR + (maxR - innerR) * p1;
            int a1 = Math.round((1f - p1) * 165f);
            ringPaint.setColor((a1 << 24) | 0xFFFFFF);
            canvas.drawCircle(cx, cy, r1, ringPaint);
        } else if (mode == MODE_LATEST) {
            // Calm emerald aura + expanding shockwave once
            glowPaint.setColor(0x2034D399);
            canvas.drawCircle(cx, cy, maxR * 0.82f, glowPaint);
            if (phase > 0f && phase < 1f) {
                float r = innerR + (maxR - innerR) * phase;
                int a = Math.round((1f - phase) * 180f);
                ringPaint.setColor((a << 24) | 0x34D399);
                canvas.drawCircle(cx, cy, r, ringPaint);
            }
        } else if (mode == MODE_ERROR) {
            glowPaint.setColor(0x22EF4444);
            canvas.drawCircle(cx, cy, maxR * 0.80f, glowPaint);
        } else {
            glowPaint.setColor(0x14FFFFFF);
            canvas.drawCircle(cx, cy, maxR * 0.78f, glowPaint);
        }
    }
}
