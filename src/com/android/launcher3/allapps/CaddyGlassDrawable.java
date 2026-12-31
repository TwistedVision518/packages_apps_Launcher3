package com.android.launcher3.allapps;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

/**
 * Cohesive frosted-glass surface drawable for Caddy cards, floating search pill, overflow menu,
 * and category sheets. Avoids cross-window {@code BackgroundBlurDrawable} so elements inside
 * All Apps never punch bright raw-wallpaper holes through the All Apps scrim or stutter on scroll.
 */
final class CaddyGlassDrawable extends Drawable {
    private final View mOwner;
    private final boolean mSheet;
    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();
    private final Path mPath = new Path();

    private CaddyAppLibrary.CardShape mShape;
    private int mAlpha = 255;
    private float mHighlightProgress = 0f;

    CaddyGlassDrawable(View owner, CaddyAppLibrary.CardShape shape, boolean sheet) {
        mOwner = owner;
        mShape = shape;
        mSheet = sheet;
        mFillPaint.setStyle(Paint.Style.FILL);
        mStrokePaint.setStyle(Paint.Style.STROKE);
    }

    void setShape(CaddyAppLibrary.CardShape shape) {
        if (mShape != shape) {
            mShape = shape;
            rebuildPath(getBounds());
            mOwner.invalidateOutline();
            invalidateSelf();
        }
    }

    CaddyAppLibrary.CardShape getShape() {
        return mShape;
    }

    /** Highlight border intensity in [0, 1] during resize or drag-reorder. */
    void setHighlightProgress(float progress) {
        float clamped = Math.max(0f, Math.min(1f, progress));
        if (mHighlightProgress != clamped) {
            mHighlightProgress = clamped;
            invalidateSelf();
        }
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        rebuildPath(bounds);
    }

    private void rebuildPath(Rect bounds) {
        mPath.reset();
        if (bounds.isEmpty()) {
            return;
        }
        mRect.set(bounds);
        float w = mRect.width();
        float h = mRect.height();
        float radius = resolveCornerRadius(w, h);
        if (!mSheet && mShape == CaddyAppLibrary.CardShape.SQUIRCLE) {
            buildSquirclePath(mPath, mRect, radius);
        } else {
            mPath.addRoundRect(mRect, radius, radius, Path.Direction.CW);
        }
    }

    private float resolveCornerRadius(float width, float height) {
        if (mSheet) {
            if (mShape == CaddyAppLibrary.CardShape.PILL) {
                return Math.min(width, height) * 0.5f;
            }
            return Math.min(CaddyStyle.dp(mOwner.getContext(), 32),
                    Math.min(width, height) * 0.45f);
        }
        return CaddyStyle.cornerRadiusPx(mOwner.getContext(), mShape, width, height);
    }

    /** Smooth continuous-curvature superellipse-like path for the Squircle preset. */
    private static void buildSquirclePath(Path path, RectF r, float radius) {
        float maxR = Math.min(r.width(), r.height()) * 0.5f;
        float k = Math.min(radius, maxR);
        // Handle factor ~0.18 yields a soft iOS/OneUI superellipse corner
        float c = k * 0.18f;
        float left = r.left;
        float top = r.top;
        float right = r.right;
        float bottom = r.bottom;

        path.moveTo(left + k, top);
        path.lineTo(right - k, top);
        path.cubicTo(right - c, top, right, top + c, right, top + k);
        path.lineTo(right, bottom - k);
        path.cubicTo(right, bottom - c, right - c, bottom, right - k, bottom);
        path.lineTo(left + k, bottom);
        path.cubicTo(left + c, bottom, left, bottom - c, left, bottom - k);
        path.lineTo(left, top + k);
        path.cubicTo(left, top + c, left + c, top, left + k, top);
        path.close();
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty() || mAlpha == 0) {
            return;
        }
        Context context = mOwner.getContext();
        float density = context.getResources().getDisplayMetrics().density;

        int surfaceColor = CaddyStyle.surfaceColor(context, mSheet, false);
        mFillPaint.setColor(surfaceColor);
        mFillPaint.setAlpha((surfaceColor >>> 24) * mAlpha / 255);
        canvas.drawPath(mPath, mFillPaint);

        int baseStrokeAlpha = mSheet ? 44 : 30;
        int strokeAlpha = Math.round((baseStrokeAlpha + 130 * mHighlightProgress) * mAlpha / 255f);
        mStrokePaint.setStrokeWidth(Math.max(1f, density * (1f + 0.85f * mHighlightProgress)));
        mStrokePaint.setColor(ColorUtils.setAlphaComponent(
                CaddyStyle.textColor(context), Math.min(255, strokeAlpha)));
        canvas.drawPath(mPath, mStrokePaint);
    }

    /** No-op lifecycle hook kept for clean detach symmetry. */
    void release() {
    }

    @Override
    public void getOutline(Outline outline) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) {
            return;
        }
        float radius = resolveCornerRadius(bounds.width(), bounds.height());
        outline.setRoundRect(bounds, radius);
        outline.setAlpha(mAlpha / 255f);
    }

    @Override
    public void setAlpha(int alpha) {
        if (mAlpha == alpha) {
            return;
        }
        mAlpha = alpha;
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        mFillPaint.setColorFilter(colorFilter);
        mStrokePaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
