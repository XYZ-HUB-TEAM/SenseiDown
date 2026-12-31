package com.videofetch.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/**
 * Ultra-subtle stealth progress ring drawn around the user's touch point
 * during the 5-second black-space secret hold that unlocks the Private Vault.
 */
public class VaultHoldRingView extends View {
    private final Paint discPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    private float cx = 0f, cy = 0f;
    private float progress = 0f; // 0..1
    private float density = 1f;
    private boolean active = false;

    public VaultHoldRingView(Context context) {
        super(context);
        init();
    }

    public VaultHoldRingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public VaultHoldRingView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        density = getResources().getDisplayMetrics().density;

        discPaint.setStyle(Paint.Style.FILL);
        discPaint.setColor(0x990A0A0E);

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(2.2f * density);
        trackPaint.setColor(0x33FFFFFF);

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeWidth(2.6f * density);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setColor(0xFFFFFFFF);

        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeWidth(8f * density);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setColor(0x2EFFFFFF);

        textPaint.setColor(0xE6FFFFFF);
        textPaint.setTextSize(13f * density);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
    }

    public void showProgress(float x, float y, float p) {
        this.cx = x;
        this.cy = y;
        this.progress = Math.max(0f, Math.min(1f, p));
        this.active = true;
        setVisibility(VISIBLE);
        invalidate();
    }

    public void hideRing() {
        this.active = false;
        this.progress = 0f;
        setVisibility(GONE);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!active || progress <= 0.001f) return;

        float r = 36f * density * (0.86f + 0.14f * Math.min(1f, progress * 3f));
        float fade = Math.min(1f, progress * 4.5f);
        float sweep = 360f * progress;

        discPaint.setAlpha(Math.round(150f * fade));
        canvas.drawCircle(cx, cy, r + 6f * density, discPaint);

        trackPaint.setAlpha(Math.round(52f * fade));
        canvas.drawCircle(cx, cy, r, trackPaint);

        oval.set(cx - r, cy - r, cx + r, cy + r);
        glowPaint.setAlpha(Math.round(48f * fade));
        canvas.drawArc(oval, -90f, sweep, false, glowPaint);

        arcPaint.setAlpha(Math.round(245f * fade));
        canvas.drawArc(oval, -90f, sweep, false, arcPaint);

        int secsLeft = Math.max(1, (int) Math.ceil((1f - progress) * 4.15f));
        textPaint.setAlpha(Math.round(220f * fade));
        float textY = cy - (textPaint.descent() + textPaint.ascent()) * 0.5f;
        canvas.drawText(progress >= 0.98f ? "•••" : String.valueOf(secsLeft), cx, textY, textPaint);
    }
}
