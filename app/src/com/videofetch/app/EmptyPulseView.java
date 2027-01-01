package com.videofetch.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Interactive minimalist OLED empty-state orbital animation (#78).
 * Automatically tints to the user's active AccentTheme and pauses cleanly in Lite Mode or offscreen.
 */
public class EmptyPulseView extends View {
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator anim;
    private float phase = 0f;
    private int accentRgb = 0xFFFFFF;
    private boolean liteMode = false;

    public EmptyPulseView(Context ctx) {
        this(ctx, null);
    }

    public EmptyPulseView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        float d = ctx.getResources().getDisplayMetrics().density;
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(1.2f * d);
        dotPaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.FILL);
        refreshTheme();
    }

    public void refreshTheme() {
        Context ctx = getContext();
        if (ctx != null) {
            accentRgb = AccentTheme.getAccent(ctx) & 0x00FFFFFF;
            liteMode = AppSettings.isLiteMode(ctx);
        }
        if (liteMode) {
            stopAnim();
        } else if (getVisibility() == VISIBLE && isAttachedToWindow()) {
            startAnim();
        }
        invalidate();
    }

    private void startAnim() {
        if (liteMode || anim != null) return;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(4200L);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> {
            phase = (Float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    private void stopAnim() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshTheme();
        if (getVisibility() == VISIBLE && !liteMode) startAnim();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnim();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && !liteMode && isAttachedToWindow()) {
            startAnim();
        } else {
            stopAnim();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cx = w * 0.5f, cy = h * 0.5f;
        float maxR = Math.min(cx, cy) - 3f;
        float d = getResources().getDisplayMetrics().density;

        // Soft inner ambient breathing disc
        float breathe = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 2.0);
        glowPaint.setColor(((Math.round(14 + breathe * 18)) << 24) | accentRgb);
        canvas.drawCircle(cx, cy, maxR * (0.64f + breathe * 0.08f), glowPaint);

        // Inner static hairline orbit
        ringPaint.setColor((0x28 << 24) | accentRgb);
        canvas.drawCircle(cx, cy, maxR * 0.72f, ringPaint);

        // Expanding ripple pulse
        if (!liteMode) {
            float p = phase;
            float rp = maxR * (0.62f + 0.38f * p);
            int pa = Math.round((1f - p) * 90f);
            ringPaint.setColor((pa << 24) | accentRgb);
            canvas.drawCircle(cx, cy, rp, ringPaint);

            // Two orbiting micro-sparks
            double a1 = phase * Math.PI * 2.0;
            double a2 = a1 + Math.PI;
            float ox1 = cx + (float) Math.cos(a1) * maxR * 0.72f;
            float oy1 = cy + (float) Math.sin(a1) * maxR * 0.72f;
            float ox2 = cx + (float) Math.cos(a2) * maxR * 0.72f;
            float oy2 = cy + (float) Math.sin(a2) * maxR * 0.72f;
            dotPaint.setColor((0xDD << 24) | accentRgb);
            canvas.drawCircle(ox1, oy1, 2.3f * d, dotPaint);
            dotPaint.setColor((0x66 << 24) | accentRgb);
            canvas.drawCircle(ox2, oy2, 1.7f * d, dotPaint);
        }
    }
}
