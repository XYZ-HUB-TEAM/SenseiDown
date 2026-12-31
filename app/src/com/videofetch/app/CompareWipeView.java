package com.videofetch.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * Interactive pixel-aligned Before / After comparison wipe slider for Image Studio.
 * Draws the original (left) and edited (right) bitmaps inside the exact same fitCenter rect
 * with a glowing vertical laser divider, circular grab handle, and auto-hiding corner pills.
 */
public class CompareWipeView extends View {
    private Bitmap beforeBmp;
    private Bitmap afterBmp;
    private float split = 0.5f;
    private float zoomScale = 1f;
    private float panX = 0f, panY = 0f;
    private boolean crossedCenter = true;
    private float d = 2.6f;

    private final Paint pBmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dstRect = new RectF();
    private final RectF chipRect = new RectF();

    public CompareWipeView(Context ctx) {
        super(ctx);
        init();
    }

    public CompareWipeView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        init();
    }

    private void init() {
        d = getResources().getDisplayMetrics().density;
        pText.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        pText.setTextSize(9.5f * d);
    }

    public void setBitmaps(Bitmap before, Bitmap after) {
        this.beforeBmp = before;
        this.afterBmp = after;
        invalidate();
    }

    public void setTransform(float scale, float tx, float ty) {
        this.zoomScale = scale;
        this.panX = tx;
        this.panY = ty;
        invalidate();
    }

    public void resetSplit() {
        this.split = 0.5f;
        this.crossedCenter = true;
        invalidate();
    }

    public float getSplit() {
        return split;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            float w = Math.max(1f, getWidth());
            float left = dstRect.width() > 20f ? dstRect.left : 0f;
            float span = dstRect.width() > 20f ? dstRect.width() : w;
            float next = Math.max(0.03f, Math.min(0.97f, (ev.getX() - left) / span));
            boolean nearMid = Math.abs(next - 0.5f) < 0.015f;
            if (nearMid && !crossedCenter) {
                next = 0.5f; // gentle magnetic snap to center!
                UiFeedback.snap(this);
                crossedCenter = true;
            } else if (Math.abs(next - 0.5f) > 0.04f) {
                crossedCenter = false;
            }
            split = next;
            invalidate();
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            return true;
        }
        return super.onTouchEvent(ev);
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int vw = getWidth(), vh = getHeight();
        if (vw <= 0 || vh <= 0) return;

        Bitmap ref = (afterBmp != null && !afterBmp.isRecycled()) ? afterBmp
                : ((beforeBmp != null && !beforeBmp.isRecycled()) ? beforeBmp : null);
        if (ref == null) return;

        float bw = ref.getWidth(), bh = ref.getHeight();
        if (bw <= 0 || bh <= 0) return;

        float scale = Math.min(vw / bw, vh / bh);
        float dw = bw * scale;
        float dh = bh * scale;
        float left = (vw - dw) * 0.5f;
        float top = (vh - dh) * 0.5f;
        dstRect.set(left, top, left + dw, top + dh);

        float divX = left + dw * split;

        c.save();
        if (zoomScale > 1.001f || Math.abs(panX) > 0.5f || Math.abs(panY) > 0.5f) {
            c.translate(panX, panY);
            c.scale(zoomScale, zoomScale, vw * 0.5f, vh * 0.5f);
        }

        // Left side: BEFORE (original)
        if (beforeBmp != null && !beforeBmp.isRecycled()) {
            c.save();
            c.clipRect(dstRect.left, dstRect.top, divX, dstRect.bottom);
            c.drawBitmap(beforeBmp, null, dstRect, pBmp);
            c.restore();
        }

        // Right side: AFTER (edited)
        if (afterBmp != null && !afterBmp.isRecycled()) {
            c.save();
            c.clipRect(divX, dstRect.top, dstRect.right, dstRect.bottom);
            c.drawBitmap(afterBmp, null, dstRect, pBmp);
            c.restore();
        }

        c.restore();

        // Soft ambient laser glow flanking divider
        float drawX = (zoomScale > 1.001f) ? (vw * 0.5f + (divX - vw * 0.5f) * zoomScale + panX) : divX;
        drawX = Math.max(8f * d, Math.min(vw - 8f * d, drawX));
        pFill.setShader(new LinearGradient(drawX - 16f * d, 0, drawX + 16f * d, 0,
                new int[]{0x00000000, 0x38FFFFFF, 0x00000000}, null, Shader.TileMode.CLAMP));
        c.drawRect(drawX - 16f * d, dstRect.top, drawX + 16f * d, dstRect.bottom, pFill);
        pFill.setShader(null);

        // Dark contrast outline behind pure white divider (visible on white skies!)
        pFill.setColor(0x66000000);
        c.drawRect(drawX - 2.2f * d, dstRect.top, drawX + 2.2f * d, dstRect.bottom, pFill);
        pFill.setColor(0xFFFFFFFF);
        c.drawRect(drawX - 1.1f * d, dstRect.top, drawX + 1.1f * d, dstRect.bottom, pFill);

        // Centered grab handle knob
        float ky = dstRect.top + dstRect.height() * 0.5f;
        pFill.setColor(0x55000000);
        c.drawCircle(drawX, ky + 1.5f * d, 18f * d, pFill);
        pFill.setColor(0xF5FFFFFF);
        c.drawCircle(drawX, ky, 16.5f * d, pFill);
        pText.setColor(0xFF09090B);
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(12f * d);
        c.drawText("⇄", drawX, ky + 4.2f * d, pText);

        // Subtle BEFORE / AFTER corner badges (auto-hide if divider crosses under them)
        pText.setTextSize(9.2f * d);
        float pillY = dstRect.bottom - 29f * d;
        if (drawX > dstRect.left + 66f * d) {
            drawPill(c, dstRect.left + 10f * d, pillY, "BEFORE", false);
        }
        if (drawX < dstRect.right - 66f * d) {
            float tw = pText.measureText("AFTER") + 16f * d;
            drawPill(c, dstRect.right - 10f * d - tw, pillY, "AFTER", true);
        }
    }

    private void drawPill(Canvas c, float x, float y, String label, boolean bright) {
        float tw = pText.measureText(label) + 16f * d;
        float th = 20f * d;
        chipRect.set(x, y, x + tw, y + th);
        pFill.setColor(bright ? 0xEEFFFFFF : 0xCC111116);
        c.drawRoundRect(chipRect, 10f * d, 10f * d, pFill);
        pText.setColor(bright ? 0xFF09090B : 0xFFE4E4E7);
        pText.setTextAlign(Paint.Align.CENTER);
        c.drawText(label, x + tw * 0.5f, y + 13.5f * d, pText);
    }
}
