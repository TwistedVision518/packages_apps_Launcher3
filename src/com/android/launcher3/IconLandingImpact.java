/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3;

import static com.android.app.animation.Interpolators.LINEAR;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.view.View;

/** One clock for the landing icon and its immediate ring of neighbors. */
final class IconLandingImpact extends AnimatorListenerAdapter {
    private static final int PULSE_MS = 365;
    private static final int LAST_DELAY_MS = 35;
    private static final int MAX_NEIGHBORS = 8;

    private final ValueAnimator mClock = ValueAnimator.ofFloat(0f, 1f);
    private final Matrix mMatrix = new Matrix();
    private final Rect mBounds = new Rect();
    private final View[] mNeighbors = new View[MAX_NEIGHBORS];
    private final float[] mOffsetX = new float[MAX_NEIGHBORS];
    private final float[] mOffsetY = new float[MAX_NEIGHBORS];
    private final int[] mDelay = new int[MAX_NEIGHBORS];
    private int mCount;
    private BubbleTextView mTarget;
    private float mPivotX;
    private float mPivotY;
    private float mAngle;
    private float mCompression;

    IconLandingImpact() {
        mClock.setDuration(PULSE_MS + LAST_DELAY_MS);
        mClock.setInterpolator(LINEAR);
        mClock.addUpdateListener(a -> apply(a.getAnimatedFraction() * a.getDuration()));
        mClock.addListener(this);
    }

    void start(ShortcutAndWidgetContainer parent, BubbleTextView target, int pitchX, int pitchY,
            float dx, float dy, float speedPxPerMs) {
        cancel();
        if (target.getAnimationMatrix() != null || target.getAnimation() != null) return;

        float density = target.getResources().getDisplayMetrics().density;
        // A button close has zero velocity. Saturate at a brisk 2 dp/ms swipe.
        float strength = Math.min(1f, speedPxPerMs / (2f * density));
        mCompression = 0.08f + 0.04f * strength;
        mAngle = dx == 0f && dy == 0f ? 90f : (float) Math.toDegrees(Math.atan2(dy, dx));
        mTarget = target;
        target.getIconBounds(mBounds);
        mPivotX = mBounds.exactCenterX();
        mPivotY = mBounds.exactCenterY();
        float centerX = target.getLeft() + mPivotX;
        float centerY = target.getTop() + mPivotY;

        // Measure once in physical coordinates so the wave also works in RTL and the dock.
        for (int i = 0; i < parent.getChildCount() && mCount < MAX_NEIGHBORS; i++) {
            View child = parent.getChildAt(i);
            if (!(child instanceof BubbleTextView icon) || child == target || icon.isMultiSpan()
                    || child.getVisibility() != View.VISIBLE || child.isPressed()) continue;
            icon.getIconBounds(mBounds);
            float x = child.getLeft() + mBounds.exactCenterX() - centerX;
            float y = child.getTop() + mBounds.exactCenterY() - centerY;
            float distance = (float) Math.hypot(x / pitchX, y / pitchY);
            if (distance < 0.5f || distance > 1.55f || child.getAnimation() != null
                    || child.getAnimationMatrix() != null) continue;
            boolean diagonal = distance > 1.2f;
            float dp = diagonal ? 1f + 2f * strength : 3f + 3f * strength;
            float scale = dp * density / (float) Math.hypot(x, y);
            mNeighbors[mCount] = child;
            mOffsetX[mCount] = x * scale;
            mOffsetY[mCount] = y * scale;
            mDelay[mCount++] = diagonal ? LAST_DELAY_MS : 15;
        }
        mClock.start();
    }

    // Normalized damped pulse. Peak at 14%, one smaller rebound, zero terminal velocity.
    private static float pulse(float ms) {
        if (ms <= 0f || ms >= PULSE_MS) return 0f;
        float t = ms / PULSE_MS;
        float rest = 1f - t;
        return 16.91f * t * rest * rest * rest * (1f - 2.4f * t);
    }

    private void apply(float ms) {
        // Keep the ordinary view transforms available for workspace reveal and reordering.
        float squash = mCompression * pulse(ms);
        mMatrix.setScale(1f - squash, 1f + 0.4f * squash, mPivotX, mPivotY);
        mMatrix.preRotate(-mAngle, mPivotX, mPivotY);
        mMatrix.postRotate(mAngle, mPivotX, mPivotY);
        mTarget.setAnimationMatrix(mMatrix);
        for (int i = 0; i < mCount; i++) {
            if (ms < mDelay[i]) continue;
            float wave = pulse(ms - mDelay[i]);
            mMatrix.setTranslate(mOffsetX[i] * wave, mOffsetY[i] * wave);
            mNeighbors[i].setAnimationMatrix(mMatrix);
        }
    }

    void cancel() {
        mClock.cancel();
    }

    @Override
    public void onAnimationEnd(Animator animation) {
        mTarget.setAnimationMatrix(null);
        mTarget = null;
        for (int i = 0; i < mCount; i++) {
            mNeighbors[i].setAnimationMatrix(null);
            mNeighbors[i] = null;
        }
        mCount = 0;
    }
}
