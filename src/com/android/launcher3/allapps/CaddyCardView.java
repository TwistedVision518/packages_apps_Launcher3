package com.android.launcher3.allapps;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.Space;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import com.android.launcher3.BubbleTextView;
import com.android.launcher3.R;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.views.ActivityContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A single customizable Caddy folder card with:
 * - Frosted glass background ({@link CaddyGlassDrawable}) supporting selectable folder shapes
 * - Adaptive 2x2, 4x1, or 4x2 icon grid with 2x2 mini-cluster overflow
 * - Centered category label below the card
 * - Edit-mode top-left remove badge and bottom-right curved resize handle
 */
public class CaddyCardView extends LinearLayout {
    interface Callbacks {
        void onOpenCategory(CaddyCardView card, CaddyAppLibrary.Category category);
        void onEditCategory(CaddyCardView card, CaddyAppLibrary.Category category);
        void onRequestEditMode();
        void onRemoveCategory(CaddyCardView card, CaddyAppLibrary.Category category);
        void onResizeStart(CaddyCardView card, float rawX, float rawY);
        void onResizeMove(CaddyCardView card, float rawX, float rawY);
        void onResizeEnd(CaddyCardView card);
        void onDragStart(CaddyCardView card, float rawX, float rawY);
        void onDragMove(CaddyCardView card, float rawX, float rawY);
        void onDragEnd(CaddyCardView card);
    }

    private final ActivityContext mActivityContext;
    private final FrameLayout mSurfaceWrapper;
    private final FrameLayout mCardSurface;
    private final GridLayout mIconGrid;
    private final CaddyGlassDrawable mGlassDrawable;
    private final RemoveBadgeView mRemoveBadge;
    private final ResizeHandleView mResizeHandle;
    private final TextView mLabel;
    private final int mTouchSlop;

    private CaddyAppLibrary.Category mCategory;
    @Nullable private CaddyAppLibrary.CardSize mBoundSize;
    @Nullable private List<AppInfo> mBoundApps;
    private boolean mBoundIsFavorites;
    @Nullable private OnFocusChangeListener mFocusListener;
    @Nullable private Callbacks mCallbacks;
    private boolean mEditMode;
    private int mSurfaceHeightPx;
    private boolean mResizingCard;

    // Edit-mode drag-to-reorder tracking
    private float mDownRawX;
    private float mDownRawY;
    private boolean mDraggingCard;
    private boolean mPotentialDrag;

    // Seamless surface bounds morph state (avoids squishing icons/badges/label)
    private static final float MORPH_STIFFNESS = 380f;
    private static final float MORPH_DAMPING = 0.84f;
    @Nullable private SpringAnimation mMorphWidthAnim;
    @Nullable private SpringAnimation mMorphHeightAnim;
    @Nullable private OneShotPreDrawListener mPendingMorphListener;
    private float mCurrentMorphWidth = -1f;
    private float mCurrentMorphHeight = -1f;
    private boolean mMorphingBounds;

    public CaddyCardView(Context context) {
        super(context);
        mActivityContext = ActivityContext.lookupContext(context);
        mTouchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);

        mSurfaceWrapper = new FrameLayout(context);
        mSurfaceWrapper.setClipChildren(false);
        mSurfaceWrapper.setClipToPadding(false);

        mCardSurface = new FrameLayout(context) {
            @Nullable private SpringAnimation mPressX;
            @Nullable private SpringAnimation mPressY;

            @Override
            public void setPressed(boolean pressed) {
                super.setPressed(pressed);
                if (mEditMode || mMorphingBounds) return;
                float target = pressed ? 0.965f : 1f;
                if (mPressX == null) {
                    mPressX = new SpringAnimation(this, DynamicAnimation.SCALE_X, 1f)
                            .setSpring(new SpringForce(1f).setStiffness(600f).setDampingRatio(0.76f));
                    mPressY = new SpringAnimation(this, DynamicAnimation.SCALE_Y, 1f)
                            .setSpring(new SpringForce(1f).setStiffness(600f).setDampingRatio(0.76f));
                }
                mPressX.animateToFinalPosition(target);
                mPressY.animateToFinalPosition(target);
            }
        };
        mCardSurface.setClipToOutline(true);
        mGlassDrawable = new CaddyGlassDrawable(mCardSurface, CaddyAppLibrary.CardShape.ROUNDED, false);
        mCardSurface.setBackground(mGlassDrawable);

        mIconGrid = new GridLayout(context);
        mIconGrid.setClipChildren(false);
        mIconGrid.setClipToPadding(false);
        int pad = dp(10);
        mIconGrid.setPadding(pad, pad, pad, pad);
        mCardSurface.addView(mIconGrid, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        mSurfaceWrapper.addView(mCardSurface, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // Top-left circular white '-' badge (overlaps corner slightly like idea.mp4)
        mRemoveBadge = new RemoveBadgeView(context);
        int badgeTouch = dp(40);
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(badgeTouch, badgeTouch);
        badgeLp.gravity = Gravity.TOP | Gravity.START;
        badgeLp.setMarginStart(-dp(8));
        badgeLp.topMargin = -dp(8);
        mRemoveBadge.setScaleX(0f);
        mRemoveBadge.setScaleY(0f);
        mRemoveBadge.setAlpha(0f);
        mRemoveBadge.setVisibility(GONE);
        mRemoveBadge.setOnClickListener(v -> {
            if (mEditMode && mCallbacks != null && mCategory != null) {
                v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
                mCallbacks.onRemoveCategory(this, mCategory);
            }
        });
        mSurfaceWrapper.addView(mRemoveBadge, badgeLp);

        // Bottom-right curved white resize arc handle (generous 56dp touch target)
        mResizeHandle = new ResizeHandleView(context);
        int handleTouch = dp(56);
        FrameLayout.LayoutParams handleLp = new FrameLayout.LayoutParams(handleTouch, handleTouch);
        handleLp.gravity = Gravity.BOTTOM | Gravity.END;
        handleLp.setMarginEnd(-dp(8));
        handleLp.bottomMargin = -dp(8);
        mResizeHandle.setScaleX(0.5f);
        mResizeHandle.setScaleY(0.5f);
        mResizeHandle.setAlpha(0f);
        mResizeHandle.setVisibility(GONE);
        mSurfaceWrapper.addView(mResizeHandle, handleLp);

        addView(mSurfaceWrapper, new LayoutParams(LayoutParams.MATCH_PARENT, 0));

        // Centered label below the glass card (matching idea.mp4)
        mLabel = new TextView(context);
        mLabel.setGravity(Gravity.CENTER);
        mLabel.setSingleLine(true);
        mLabel.setEllipsize(TextUtils.TruncateAt.END);
        mLabel.setTextSize(13f);
        mLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        mLabel.setShadowLayer(dp(2), 0f, dp(1), 0x66000000);
        mLabel.setPadding(dp(4), dp(6), dp(4), 0);
        addView(mLabel, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    public CaddyAppLibrary.Category getCategory() {
        return mCategory;
    }

    public View getCardSurface() {
        return mCardSurface;
    }

    public GridLayout getIconGrid() {
        return mIconGrid;
    }

    public CaddyGlassDrawable getGlassDrawable() {
        return mGlassDrawable;
    }

    void setSurfaceHeightPx(int heightPx) {
        if (mSurfaceHeightPx != heightPx) {
            mSurfaceHeightPx = heightPx;
            LayoutParams lp = (LayoutParams) mSurfaceWrapper.getLayoutParams();
            lp.height = heightPx;
            mSurfaceWrapper.setLayoutParams(lp);
        }
    }

    void bind(CaddyAppLibrary.Category category, boolean editMode,
            @Nullable OnFocusChangeListener focusListener, @Nullable Callbacks callbacks) {
        mCategory = category;
        mFocusListener = focusListener;
        mCallbacks = callbacks;

        mGlassDrawable.setShape(category.resolvedShape);
        applyGridPadding(category.size, category.resolvedShape);
        mLabel.setText(category.title);
        mLabel.setTextColor(CaddyStyle.textColor(getContext()));
        mRemoveBadge.setContentDescription(getContext().getString(
                R.string.caddy_remove_category, category.title));
        mResizeHandle.setContentDescription(getContext().getString(
                R.string.caddy_resize_category, category.title));

        String openDesc = getContext().getString(
                R.string.caddy_open_category, category.title, category.apps.size());
        mCardSurface.setContentDescription(openDesc);
        mLabel.setContentDescription(openDesc);

        OnClickListener tapListener = v -> {
            if (mCallbacks == null || mCategory == null) return;
            if (mEditMode) {
                mCallbacks.onEditCategory(this, mCategory);
            } else {
                mCallbacks.onOpenCategory(this, mCategory);
            }
        };
        OnLongClickListener enterEdit = v -> {
            if (!mEditMode && mCallbacks != null) {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                mCallbacks.onRequestEditMode();
                return true;
            }
            return false;
        };

        mCardSurface.setOnClickListener(tapListener);
        mCardSurface.setOnLongClickListener(enterEdit);
        mLabel.setOnClickListener(tapListener);
        mLabel.setOnLongClickListener(enterEdit);

        if (mBoundSize != category.size || mBoundIsFavorites != category.isFavorites
                || !category.apps.equals(mBoundApps)) {
            rebuildIcons(category);
            mBoundSize = category.size;
            mBoundIsFavorites = category.isFavorites;
            mBoundApps = category.apps;
        }
        setEditMode(editMode, false);
    }

    void updateSizeAndIcons(CaddyAppLibrary.Category updated) {
        updateSizeAndIcons(updated, false);
    }

    void updateSizeAndIcons(CaddyAppLibrary.Category updated, boolean animateMorph) {
        float prevW = mCurrentMorphWidth > 0f ? mCurrentMorphWidth : mCardSurface.getWidth();
        float prevH = mCurrentMorphHeight > 0f ? mCurrentMorphHeight : mCardSurface.getHeight();
        Map<AppInfo, float[]> prevIconCenters = animateMorph && prevW > 0f && prevH > 0f
                ? captureIconCenters() : null;

        mCategory = updated;
        mGlassDrawable.setShape(updated.resolvedShape);
        mLabel.setText(updated.title);
        boolean rebuilt = false;
        if (mBoundSize != updated.size || mBoundIsFavorites != updated.isFavorites
                || !updated.apps.equals(mBoundApps)) {
            rebuildIcons(updated);
            mBoundSize = updated.size;
            mBoundIsFavorites = updated.isFavorites;
            mBoundApps = updated.apps;
            rebuilt = true;
        }
        if (animateMorph && prevW > 0f && prevH > 0f) {
            scheduleMorphAnimation(prevW, prevH, rebuilt ? prevIconCenters : null);
        }
    }

    /** Captures each visible icon's center relative to mCardSurface before a resize. */
    private Map<AppInfo, float[]> captureIconCenters() {
        Map<AppInfo, float[]> centers = new HashMap<>();
        for (int i = 0; i < mIconGrid.getChildCount(); i++) {
            View child = mIconGrid.getChildAt(i);
            if (child instanceof BubbleTextView btv && btv.getTag() instanceof AppInfo app) {
                float cx = mIconGrid.getLeft() + child.getLeft()
                        + child.getTranslationX() + child.getWidth() * 0.5f;
                float cy = mIconGrid.getTop() + child.getTop()
                        + child.getTranslationY() + child.getHeight() * 0.5f;
                centers.put(app, new float[]{cx, cy});
            } else if (child instanceof GridLayout mini) {
                for (int j = 0; j < mini.getChildCount(); j++) {
                    View sub = mini.getChildAt(j);
                    if (sub instanceof BubbleTextView btv && btv.getTag() instanceof AppInfo app) {
                        float cx = mIconGrid.getLeft() + mini.getLeft() + sub.getLeft()
                                + sub.getWidth() * 0.5f;
                        float cy = mIconGrid.getTop() + mini.getTop() + sub.getTop()
                                + sub.getHeight() * 0.5f;
                        centers.put(app, new float[]{cx, cy});
                    }
                }
            }
        }
        return centers;
    }

    private void scheduleMorphAnimation(float fromW, float fromH,
            @Nullable Map<AppInfo, float[]> prevIconCenters) {
        cancelMorphAnimation();
        mPendingMorphListener = OneShotPreDrawListener.add(this, () -> {
            mPendingMorphListener = null;
            float toW = mCardSurface.getWidth();
            float toH = mCardSurface.getHeight();
            if (toW <= 0f || toH <= 0f) {
                return;
            }
            // 1. Smoothly morph glass surface bounds, resize handle, and label without scaling
            if (Math.abs(fromW - toW) > 2f || Math.abs(fromH - toH) > 2f) {
                startBoundsMorph(fromW, fromH, toW, toH);
            }
            // 2. Smoothly glide icons from their previous slot to their new slot at crisp 1:1 scale
            if (prevIconCenters != null && !prevIconCenters.isEmpty()) {
                animateIconsFromCenters(prevIconCenters);
            }
        });
    }

    private void startBoundsMorph(float fromW, float fromH, float toW, float toH) {
        mMorphingBounds = true;
        mCurrentMorphWidth = fromW;
        mCurrentMorphHeight = fromH;
        applyMorphBounds(toW, toH);

        FloatValueHolder wHolder = new FloatValueHolder(fromW);
        mMorphWidthAnim = new SpringAnimation(wHolder)
                .setSpring(new SpringForce(toW)
                        .setStiffness(MORPH_STIFFNESS)
                        .setDampingRatio(MORPH_DAMPING));
        mMorphWidthAnim.addUpdateListener((anim, value, velocity) -> {
            mCurrentMorphWidth = value;
            applyMorphBounds(toW, toH);
        });
        mMorphWidthAnim.addEndListener((anim, canceled, value, velocity) -> {
            mMorphWidthAnim = null;
            checkMorphFinished(toW, toH);
        });

        FloatValueHolder hHolder = new FloatValueHolder(fromH);
        mMorphHeightAnim = new SpringAnimation(hHolder)
                .setSpring(new SpringForce(toH)
                        .setStiffness(MORPH_STIFFNESS)
                        .setDampingRatio(MORPH_DAMPING));
        mMorphHeightAnim.addUpdateListener((anim, value, velocity) -> {
            mCurrentMorphHeight = value;
            applyMorphBounds(toW, toH);
        });
        mMorphHeightAnim.addEndListener((anim, canceled, value, velocity) -> {
            mMorphHeightAnim = null;
            checkMorphFinished(toW, toH);
        });

        mMorphWidthAnim.start();
        mMorphHeightAnim.start();
    }

    private void applyMorphBounds(float targetW, float targetH) {
        if (!mMorphingBounds) return;
        int curW = Math.max(1, Math.round(mCurrentMorphWidth));
        int curH = Math.max(1, Math.round(mCurrentMorphHeight));
        mCardSurface.setRight(mCardSurface.getLeft() + curW);
        mCardSurface.setBottom(mCardSurface.getTop() + curH);
        mCardSurface.invalidateOutline();
        mCardSurface.invalidate();

        float dw = curW - targetW;
        float dh = curH - targetH;
        mResizeHandle.setTranslationX(dw);
        mResizeHandle.setTranslationY(dh);
        mLabel.setTranslationX(dw * 0.5f);
        mLabel.setTranslationY(dh);
    }

    private void checkMorphFinished(float targetW, float targetH) {
        if (mMorphWidthAnim == null && mMorphHeightAnim == null) {
            mMorphingBounds = false;
            mCurrentMorphWidth = -1f;
            mCurrentMorphHeight = -1f;
            mCardSurface.setRight(mCardSurface.getLeft() + Math.round(targetW));
            mCardSurface.setBottom(mCardSurface.getTop() + Math.round(targetH));
            mCardSurface.invalidateOutline();
            mResizeHandle.setTranslationX(0f);
            mResizeHandle.setTranslationY(0f);
            mLabel.setTranslationX(0f);
            mLabel.setTranslationY(0f);
        }
    }

    private void animateIconsFromCenters(Map<AppInfo, float[]> prevIconCenters) {
        for (int i = 0; i < mIconGrid.getChildCount(); i++) {
            View child = mIconGrid.getChildAt(i);
            if (child instanceof BubbleTextView btv && btv.getTag() instanceof AppInfo app) {
                float[] prev = prevIconCenters.get(app);
                if (prev != null) {
                    float newCx = mIconGrid.getLeft() + child.getLeft() + child.getWidth() * 0.5f;
                    float newCy = mIconGrid.getTop() + child.getTop() + child.getHeight() * 0.5f;
                    float dx = prev[0] - newCx;
                    float dy = prev[1] - newCy;
                    if (Math.abs(dx) > 1f) {
                        child.setTranslationX(dx);
                        springIcon(child, DynamicAnimation.TRANSLATION_X, 0f);
                    }
                    if (Math.abs(dy) > 1f) {
                        child.setTranslationY(dy);
                        springIcon(child, DynamicAnimation.TRANSLATION_Y, 0f);
                    }
                } else {
                    // Newly revealed icon fades and pops in gently
                    child.setScaleX(0.68f);
                    child.setScaleY(0.68f);
                    child.setAlpha(0f);
                    springIcon(child, DynamicAnimation.SCALE_X, 1f);
                    springIcon(child, DynamicAnimation.SCALE_Y, 1f);
                    child.animate().alpha(1f).setDuration(180).start();
                }
            } else if (child instanceof GridLayout) {
                child.setScaleX(0.75f);
                child.setScaleY(0.75f);
                child.setAlpha(0f);
                springIcon(child, DynamicAnimation.SCALE_X, 1f);
                springIcon(child, DynamicAnimation.SCALE_Y, 1f);
                child.animate().alpha(1f).setDuration(180).start();
            }
        }
    }

    private static void springIcon(View view, DynamicAnimation.ViewProperty prop, float target) {
        SpringAnimation anim = new SpringAnimation(view, prop, target);
        anim.setSpring(new SpringForce(target)
                .setStiffness(MORPH_STIFFNESS)
                .setDampingRatio(MORPH_DAMPING));
        anim.start();
    }

    private void cancelMorphAnimation() {
        if (mPendingMorphListener != null) {
            mPendingMorphListener.removeListener();
            mPendingMorphListener = null;
        }
        if (mMorphWidthAnim != null) {
            mMorphWidthAnim.cancel();
            mMorphWidthAnim = null;
        }
        if (mMorphHeightAnim != null) {
            mMorphHeightAnim.cancel();
            mMorphHeightAnim = null;
        }
        mMorphingBounds = false;
    }

    void setShape(CaddyAppLibrary.CardShape shape) {
        mGlassDrawable.setShape(shape);
        if (mCategory != null) {
            applyGridPadding(mCategory.size, shape);
        }
    }

    private void applyGridPadding(CaddyAppLibrary.CardSize size, CaddyAppLibrary.CardShape shape) {
        int padH;
        int padV;
        if (shape == CaddyAppLibrary.CardShape.ROUNDED) {
            if (size == CaddyAppLibrary.CardSize.COMPACT_2X2) {
                padH = dp(18);
                padV = dp(18);
            } else if (size == CaddyAppLibrary.CardSize.WIDE_4X1) {
                padH = dp(16);
                padV = dp(8);
            } else {
                padH = dp(18);
                padV = dp(12);
            }
        } else {
            padH = dp(10);
            padV = dp(size == CaddyAppLibrary.CardSize.WIDE_4X1 ? 8 : 10);
        }
        if (mIconGrid.getPaddingLeft() != padH || mIconGrid.getPaddingTop() != padV) {
            mIconGrid.setPadding(padH, padV, padH, padV);
        }
    }

    void setEditMode(boolean editMode, boolean animate) {
        boolean changed = mEditMode != editMode;
        mEditMode = editMode;
        if (!changed && animate) {
            return;
        }
        if (editMode) {
            mRemoveBadge.setVisibility(VISIBLE);
            mResizeHandle.setVisibility(VISIBLE);
            if (animate) {
                springBadge(mRemoveBadge, 1f, 1f);
                springBadge(mResizeHandle, 1f, 1f);
            } else {
                mRemoveBadge.setScaleX(1f);
                mRemoveBadge.setScaleY(1f);
                mRemoveBadge.setAlpha(1f);
                mResizeHandle.setScaleX(1f);
                mResizeHandle.setScaleY(1f);
                mResizeHandle.setAlpha(1f);
            }
        } else {
            if (animate && mRemoveBadge.getVisibility() == VISIBLE) {
                springBadge(mRemoveBadge, 0f, 0f);
                springBadge(mResizeHandle, 0.5f, 0f);
            } else {
                mRemoveBadge.setScaleX(0f);
                mRemoveBadge.setScaleY(0f);
                mRemoveBadge.setAlpha(0f);
                mRemoveBadge.setVisibility(GONE);
                mResizeHandle.setScaleX(0.5f);
                mResizeHandle.setScaleY(0.5f);
                mResizeHandle.setAlpha(0f);
                mResizeHandle.setVisibility(GONE);
            }
        }
        // In edit mode, intercept touches on inner icons so tapping/dragging edits or reorders
        updateIconInteractivity();
    }

    private void springBadge(View view, float targetScale, float targetAlpha) {
        view.animate().cancel();
        SpringAnimation sx = new SpringAnimation(view, DynamicAnimation.SCALE_X, targetScale);
        SpringAnimation sy = new SpringAnimation(view, DynamicAnimation.SCALE_Y, targetScale);
        SpringForce fx = new SpringForce(targetScale).setStiffness(420f).setDampingRatio(0.72f);
        SpringForce fy = new SpringForce(targetScale).setStiffness(420f).setDampingRatio(0.72f);
        sx.setSpring(fx);
        sy.setSpring(fy);
        sx.start();
        sy.start();
        view.animate()
                .alpha(targetAlpha)
                .setDuration(160)
                .withEndAction(() -> {
                    if (targetAlpha == 0f && !mEditMode) {
                        view.setVisibility(GONE);
                    }
                })
                .start();
    }

    private void rebuildIcons(CaddyAppLibrary.Category category) {
        mIconGrid.removeAllViews();
        CaddyAppLibrary.CardSize size = category.size;
        int cols = size.iconCols;
        int rows = size.iconRows;
        mIconGrid.setColumnCount(cols);
        mIconGrid.setRowCount(rows);

        applyGridPadding(size, category.resolvedShape);

        List<AppInfo> apps = category.apps;
        int totalSlots = cols * rows;
        boolean hasOverflow = !category.isFavorites && apps.size() > totalSlots;
        int directSlots = hasOverflow ? totalSlots - 1 : totalSlots;

        for (int i = 0; i < directSlots; i++) {
            View child = i < apps.size()
                    ? createIcon(apps.get(i), false, category.isFavorites)
                    : new Space(getContext());
            mIconGrid.addView(child, gridCell(i, cols));
        }

        if (hasOverflow) {
            GridLayout mini = new GridLayout(getContext()) {
                @Override
                public boolean onInterceptTouchEvent(MotionEvent event) {
                    return true;
                }
            };
            mini.setColumnCount(2);
            mini.setRowCount(2);
            int miniPad = dp(4);
            mini.setPadding(miniPad, miniPad, miniPad, miniPad);
            mini.setOnClickListener(v -> {
                if (mCallbacks != null && mCategory != null) {
                    if (mEditMode) {
                        mCallbacks.onEditCategory(this, mCategory);
                    } else {
                        mCallbacks.onOpenCategory(this, mCategory);
                    }
                }
            });
            mini.setOnLongClickListener(v -> {
                if (!mEditMode && mCallbacks != null) {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    mCallbacks.onRequestEditMode();
                    return true;
                }
                return false;
            });
            for (int j = 0; j < 4; j++) {
                int appIdx = directSlots + j;
                View cell = appIdx < apps.size()
                        ? createIcon(apps.get(appIdx), true, false)
                        : new Space(getContext());
                mini.addView(cell, gridCell(j, 2));
            }
            mIconGrid.addView(mini, gridCell(totalSlots - 1, cols));
        }

        updateIconInteractivity();
    }

    private void updateIconInteractivity() {
        for (int i = 0; i < mIconGrid.getChildCount(); i++) {
            View child = mIconGrid.getChildAt(i);
            if (child instanceof BubbleTextView) {
                child.setClickable(!mEditMode);
                child.setLongClickable(!mEditMode);
            }
        }
    }

    private BubbleTextView createIcon(AppInfo app, boolean preview, boolean isFavorites) {
        BubbleTextView icon = (BubbleTextView) mActivityContext.getLayoutInflater().inflate(
                preview ? R.layout.caddy_preview_icon : R.layout.caddy_app_icon, this, false);
        icon.applyFromApplicationInfo(app);
        if (preview) {
            icon.setClickable(false);
            icon.setLongClickable(false);
            icon.setFocusable(false);
        } else {
            icon.setOnClickListener(mActivityContext.getItemOnClickListener());
            icon.setOnLongClickListener(isFavorites
                    ? v -> {
                        if (mCallbacks != null) {
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                            mCallbacks.onRequestEditMode();
                            return true;
                        }
                        return false;
                    }
                    : mActivityContext.getAllAppsItemLongClickListener());
            icon.setOnFocusChangeListener(mFocusListener);
            icon.setLongPressTimeoutFactor(1f);
        }
        return icon;
    }

    private static GridLayout.LayoutParams gridCell(int index, int cols) {
        GridLayout.LayoutParams params = new GridLayout.LayoutParams(
                GridLayout.spec(index / cols, GridLayout.FILL, 1f),
                GridLayout.spec(index % cols, GridLayout.FILL, 1f));
        params.width = 0;
        params.height = 0;
        return params;
    }

    /** Locate a source icon view for {@link CaddyLibrarySheet} shared-element transitions. */
    @Nullable
    public View findPreviewIcon(int appIndex) {
        if (mCategory == null || appIndex < 0) {
            return null;
        }
        int totalSlots = mCategory.size.maxDirectIcons();
        boolean hasOverflow = !mCategory.isFavorites && mCategory.apps.size() > totalSlots;
        int directSlots = hasOverflow ? totalSlots - 1 : totalSlots;

        if (appIndex < directSlots) {
            if (appIndex < mIconGrid.getChildCount()) {
                View child = mIconGrid.getChildAt(appIndex);
                return child instanceof BubbleTextView ? child : null;
            }
            return null;
        }
        if (hasOverflow && appIndex < directSlots + 4 && mIconGrid.getChildCount() > directSlots) {
            View miniView = mIconGrid.getChildAt(directSlots);
            if (miniView instanceof GridLayout miniGrid) {
                int miniIndex = appIndex - directSlots;
                if (miniIndex >= 0 && miniIndex < miniGrid.getChildCount()) {
                    View child = miniGrid.getChildAt(miniIndex);
                    return child instanceof BubbleTextView ? child : null;
                }
            }
        }
        return null;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!mEditMode) {
            return super.onInterceptTouchEvent(ev);
        }
        // Let remove badge process its own tap directly
        if (isPointInsideView(mRemoveBadge, ev.getX(), ev.getY())) {
            return false;
        }
        // Capture any touch in the generous bottom-right corner directly for resize
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN
                && isInResizeCorner(ev.getX(), ev.getY())) {
            mResizingCard = true;
            mPotentialDrag = false;
            mDraggingCard = false;
            disallowParentIntercept(true);
            if (mCallbacks != null) {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                mCallbacks.onResizeStart(this, ev.getRawX(), ev.getRawY());
            }
            return true;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                mDownRawX = ev.getRawX();
                mDownRawY = ev.getRawY();
                mPotentialDrag = true;
                mDraggingCard = false;
                mResizingCard = false;
            }
            case MotionEvent.ACTION_MOVE -> {
                if (mPotentialDrag) {
                    float dx = Math.abs(ev.getRawX() - mDownRawX);
                    float dy = Math.abs(ev.getRawY() - mDownRawY);
                    if (dx > mTouchSlop || dy > mTouchSlop) {
                        mDraggingCard = true;
                        mPotentialDrag = false;
                        disallowParentIntercept(true);
                        if (mCallbacks != null) {
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                            mCallbacks.onDragStart(this, ev.getRawX(), ev.getRawY());
                        }
                        return true;
                    }
                }
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mPotentialDrag = false;
                mDraggingCard = false;
                mResizingCard = false;
            }
        }
        return super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (mResizingCard) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_MOVE -> {
                    if (mCallbacks != null) {
                        mCallbacks.onResizeMove(this, ev.getRawX(), ev.getRawY());
                    }
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mResizingCard = false;
                    disallowParentIntercept(false);
                    if (mCallbacks != null) {
                        mCallbacks.onResizeEnd(this);
                    }
                }
            }
            return true;
        }
        if (mDraggingCard) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_MOVE -> {
                    if (mCallbacks != null) {
                        mCallbacks.onDragMove(this, ev.getRawX(), ev.getRawY());
                    }
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mDraggingCard = false;
                    mPotentialDrag = false;
                    disallowParentIntercept(false);
                    if (mCallbacks != null) {
                        mCallbacks.onDragEnd(this);
                    }
                }
            }
            return true;
        }
        return super.onTouchEvent(ev);
    }

    private void disallowParentIntercept(boolean disallow) {
        android.view.ViewParent p = getParent();
        while (p != null) {
            p.requestDisallowInterceptTouchEvent(disallow);
            p = p.getParent();
        }
    }

    private boolean isInResizeCorner(float x, float y) {
        if (mResizeHandle.getVisibility() != VISIBLE) {
            return false;
        }
        float cornerZone = dp(60);
        float right = mSurfaceWrapper.getRight();
        float bottom = mSurfaceWrapper.getBottom();
        return x >= right - cornerZone && x <= right + dp(16)
                && y >= bottom - cornerZone && y <= bottom + dp(16);
    }

    private boolean isPointInsideView(View child, float x, float y) {
        if (child.getVisibility() != VISIBLE) {
            return false;
        }
        // child is inside mSurfaceWrapper (which is at (0,0) in CaddyCardView)
        return x >= child.getLeft() && x <= child.getRight()
                && y >= child.getTop() && y <= child.getBottom();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelMorphAnimation();
        mGlassDrawable.release();
        super.onDetachedFromWindow();
    }

    private int dp(float value) {
        return CaddyStyle.dp(getContext(), value);
    }

    /** Crisp white circular remove badge with centered minus stroke (like idea.mp4). */
    private final class RemoveBadgeView extends View {
        private final Paint mCirclePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mMinusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        RemoveBadgeView(Context context) {
            super(context);
            setClickable(true);
            setFocusable(true);
            mCirclePaint.setColor(0xF2FFFFFF);
            mCirclePaint.setShadowLayer(dp(3), 0f, dp(1.5f), 0x44000000);
            mMinusPaint.setColor(0xFF1F1F1F);
            mMinusPaint.setStrokeWidth(dp(2.4f));
            mMinusPaint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float r = dp(12);
            canvas.drawCircle(cx, cy, r, mCirclePaint);
            float halfBar = dp(5);
            canvas.drawLine(cx - halfBar, cy, cx + halfBar, cy, mMinusPaint);
        }
    }

    /** Curved white bottom-right corner resize handle (matching One UI / idea.mp4). */
    private final class ResizeHandleView extends View {
        private final Paint mArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mArcRect = new RectF();
        private boolean mResizing;

        ResizeHandleView(Context context) {
            super(context);
            setClickable(true);
            setFocusable(true);
            mArcPaint.setStyle(Paint.Style.STROKE);
            mArcPaint.setStrokeCap(Paint.Cap.ROUND);
            mArcPaint.setStrokeWidth(dp(4.2f));
            mArcPaint.setColor(0xF2FFFFFF);
            mArcPaint.setShadowLayer(dp(3), 0f, dp(1.5f), 0x55000000);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float inset = dp(14);
            float arcSize = dp(28);
            float right = getWidth() - inset;
            float bottom = getHeight() - inset;
            mArcRect.set(right - arcSize, bottom - arcSize, right, bottom);
            canvas.drawArc(mArcRect, 12f, 66f, false, mArcPaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (!mEditMode || mCallbacks == null) {
                return false;
            }
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    mResizing = true;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    mCallbacks.onResizeStart(CaddyCardView.this, ev.getRawX(), ev.getRawY());
                    return true;
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (mResizing) {
                        mCallbacks.onResizeMove(CaddyCardView.this, ev.getRawX(), ev.getRawY());
                        return true;
                    }
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (mResizing) {
                        mResizing = false;
                        if (getParent() != null) {
                            getParent().requestDisallowInterceptTouchEvent(false);
                        }
                        mCallbacks.onResizeEnd(CaddyCardView.this);
                        return true;
                    }
                }
            }
            return super.onTouchEvent(ev);
        }
    }
}
