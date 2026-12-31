package com.android.launcher3.allapps;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.graphics.ColorUtils;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.R;
import com.android.launcher3.Utilities;
import com.android.launcher3.lineage.trust.TrustAppsActivity;
import com.android.launcher3.views.ActivityContext;
import com.android.launcher3.views.BaseDragLayer;

/**
 * Floating frosted-glass bottom search pill exclusive to the Caddy App Library view,
 * matching the compact centered pill + overflow menu from idea.mp4.
 */
public class CaddySearchPillView extends LinearLayout {
    interface Callbacks {
        void onSearchClicked();
        void onEditLibraryClicked();
    }

    private final ActivityContext mActivityContext;
    private final CaddyGlassDrawable mGlassDrawable;
    private final ImageView mSearchIcon;
    private final TextView mHintText;
    private final ImageView mMoreButton;
    @Nullable private Callbacks mCallbacks;
    private final SpringAnimation mScaleXSpring;
    private final SpringAnimation mScaleYSpring;
    private final SpringAnimation mTransYSpring;
    private boolean mTargetVisible;

    public CaddySearchPillView(Context context) {
        super(context);
        mActivityContext = ActivityContext.lookupContext(context);

        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setClipToOutline(true);
        setClickable(true);
        setFocusable(true);
        setPadding(dp(18), 0, dp(6), 0);

        mGlassDrawable = new CaddyGlassDrawable(this, CaddyAppLibrary.CardShape.PILL, true);
        setBackground(mGlassDrawable);

        mSearchIcon = new ImageView(context);
        mSearchIcon.setImageResource(R.drawable.ic_allapps_search);
        mSearchIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        LayoutParams iconLp = new LayoutParams(dp(22), dp(22));
        iconLp.setMarginEnd(dp(12));
        addView(mSearchIcon, iconLp);

        mHintText = new TextView(context);
        mHintText.setText(R.string.all_apps_search_bar_hint);
        mHintText.setTextSize(16f);
        mHintText.setSingleLine(true);
        mHintText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        addView(mHintText, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        mMoreButton = new ImageView(context);
        mMoreButton.setImageResource(R.drawable.ic_more_vert_dots);
        mMoreButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        mMoreButton.setPadding(dp(10), dp(10), dp(10), dp(10));
        mMoreButton.setContentDescription(context.getString(R.string.caddy_more_options));
        mMoreButton.setClickable(true);
        mMoreButton.setFocusable(true);
        mMoreButton.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            showOverflowMenu();
        });
        addView(mMoreButton, new LayoutParams(dp(42), dp(42)));

        setOnClickListener(v -> {
            if (mCallbacks != null) {
                mCallbacks.onSearchClicked();
            }
        });

        mScaleXSpring = new SpringAnimation(this, DynamicAnimation.SCALE_X, 1f)
                .setSpring(new SpringForce(1f).setStiffness(520f).setDampingRatio(0.76f));
        mScaleYSpring = new SpringAnimation(this, DynamicAnimation.SCALE_Y, 1f)
                .setSpring(new SpringForce(1f).setStiffness(520f).setDampingRatio(0.76f));
        mTransYSpring = new SpringAnimation(this, DynamicAnimation.TRANSLATION_Y, 0f)
                .setSpring(new SpringForce(0f).setStiffness(460f).setDampingRatio(0.82f));

        applyThemeColors();
    }

    @Override
    public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        if (!mTargetVisible) return;
        float target = pressed ? 0.955f : 1f;
        mScaleXSpring.animateToFinalPosition(target);
        mScaleYSpring.animateToFinalPosition(target);
    }

    void setVisibleAnimated(boolean visible) {
        if (mTargetVisible == visible && (visible ? getVisibility() == VISIBLE : getVisibility() == GONE)) {
            return;
        }
        mTargetVisible = visible;
        animate().cancel();
        if (visible) {
            boolean wasHidden = getVisibility() != VISIBLE;
            setVisibility(VISIBLE);
            if (wasHidden) {
                setAlpha(0f);
                setScaleX(0.92f);
                setScaleY(0.92f);
                setTranslationY(dp(18));
            }
            mScaleXSpring.animateToFinalPosition(1f);
            mScaleYSpring.animateToFinalPosition(1f);
            mTransYSpring.animateToFinalPosition(0f);
            animate().alpha(1f).setDuration(180).start();
        } else {
            if (getVisibility() != VISIBLE) {
                setVisibility(GONE);
                return;
            }
            mScaleXSpring.animateToFinalPosition(0.93f);
            mScaleYSpring.animateToFinalPosition(0.93f);
            mTransYSpring.animateToFinalPosition(dp(14));
            animate().alpha(0f).setDuration(140).withEndAction(() -> {
                if (!mTargetVisible) {
                    setVisibility(GONE);
                }
            }).start();
        }
    }

    void setCallbacks(@Nullable Callbacks callbacks) {
        mCallbacks = callbacks;
    }

    void applyThemeColors() {
        int fg = CaddyStyle.textColor(getContext());
        mSearchIcon.setImageTintList(ColorStateList.valueOf(ColorUtils.setAlphaComponent(fg, 220)));
        mHintText.setTextColor(ColorUtils.setAlphaComponent(fg, 215));
        mMoreButton.setImageTintList(ColorStateList.valueOf(ColorUtils.setAlphaComponent(fg, 220)));

        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.WHITE);
        mMoreButton.setBackground(new RippleDrawable(
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(fg, 44)), null, mask));
        mGlassDrawable.invalidateSelf();
    }

    private void showOverflowMenu() {
        new OverflowMenuPopup(mActivityContext, this,
                () -> {
                    if (mCallbacks != null) {
                        mCallbacks.onEditLibraryClicked();
                    }
                },
                this::openHiddenApps).show();
    }

    private void openHiddenApps() {
        Context ctx = mActivityContext.asContext();
        Utilities.showLockScreen(ctx, ctx.getString(R.string.trust_apps_manager_name), () -> {
            Intent intent = new Intent(ctx, TrustAppsActivity.class);
            ctx.startActivity(intent);
        });
    }

    @Override
    protected void onDetachedFromWindow() {
        mGlassDrawable.release();
        super.onDetachedFromWindow();
    }

    private int dp(float value) {
        return CaddyStyle.dp(getContext(), value);
    }

    /**
     * Frosted-glass floating popup menu anchored directly above {@link CaddySearchPillView},
     * matching the two-action menu ("Edit App Library", "Hide apps") in idea.mp4.
     */
    private static final class OverflowMenuPopup extends AbstractFloatingView {
        private final ActivityContext mActivityContext;
        private final View mAnchor;
        private final LinearLayout mCard;
        private final CaddyGlassDrawable mGlass;
        private final Rect mAnchorRect = new Rect();

        OverflowMenuPopup(ActivityContext activityContext, View anchor,
                Runnable onEditLibrary, Runnable onHideApps) {
            super(activityContext.asContext(), null);
            mActivityContext = activityContext;
            mAnchor = anchor;
            setClipChildren(false);
            setClipToPadding(false);

            mCard = new LinearLayout(getContext());
            mCard.setOrientation(VERTICAL);
            mCard.setClipToOutline(true);
            mCard.setPadding(dp(8), dp(8), dp(8), dp(8));
            mGlass = new CaddyGlassDrawable(mCard, CaddyAppLibrary.CardShape.ROUNDED, true);
            mCard.setBackground(mGlass);
            mCard.setClickable(true);

            mCard.addView(createMenuItem(R.drawable.ic_edit, R.string.caddy_edit_library, () -> {
                close(true);
                onEditLibrary.run();
            }));
            mCard.addView(createMenuItem(R.drawable.ic_visibility, R.string.caddy_hide_apps, () -> {
                close(true);
                onHideApps.run();
            }));

            addView(mCard, new LayoutParams(dp(236), LayoutParams.WRAP_CONTENT));
        }

        private View createMenuItem(@DrawableRes int iconRes, @StringRes int labelRes,
                Runnable action) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            row.setClickable(true);
            row.setFocusable(true);

            int fg = CaddyStyle.textColor(getContext());
            GradientDrawable mask = new GradientDrawable();
            mask.setCornerRadius(dp(16));
            mask.setColor(Color.WHITE);
            row.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(ColorUtils.setAlphaComponent(fg, 36)), null, mask));

            ImageView icon = new ImageView(getContext());
            icon.setImageResource(iconRes);
            icon.setImageTintList(ColorStateList.valueOf(fg));
            LayoutParams iconLp = new LayoutParams(dp(20), dp(20));
            iconLp.setMarginEnd(dp(14));
            row.addView(icon, iconLp);

            TextView label = new TextView(getContext());
            label.setText(labelRes);
            label.setTextSize(15f);
            label.setTextColor(fg);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            row.addView(label, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

            row.setOnClickListener(v -> action.run());
            return row;
        }

        void show() {
            AbstractFloatingView.closeOpenViews(mActivityContext, false, TYPE_ACTION_POPUP);
            BaseDragLayer dragLayer = mActivityContext.getDragLayer();
            if (dragLayer == null) return;
            dragLayer.getDescendantRectRelativeToSelf(mAnchor, mAnchorRect);
            mIsOpen = true;
            dragLayer.addView(this, new BaseDragLayer.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            mCard.setAlpha(0f);
            mCard.setScaleX(0.88f);
            mCard.setScaleY(0.88f);
            mCard.setTranslationY(dp(10));
            mCard.post(() -> {
                mCard.setPivotX(mCard.getWidth() * 0.5f);
                mCard.setPivotY(mCard.getHeight());
                SpringAnimation sx = new SpringAnimation(mCard, DynamicAnimation.SCALE_X, 1f);
                SpringAnimation sy = new SpringAnimation(mCard, DynamicAnimation.SCALE_Y, 1f);
                SpringAnimation ty = new SpringAnimation(mCard, DynamicAnimation.TRANSLATION_Y, 0f);
                sx.setSpring(new SpringForce(1f).setStiffness(480f).setDampingRatio(0.76f));
                sy.setSpring(new SpringForce(1f).setStiffness(480f).setDampingRatio(0.76f));
                ty.setSpring(new SpringForce(0f).setStiffness(480f).setDampingRatio(0.80f));
                sx.start();
                sy.start();
                ty.start();
                mCard.animate().alpha(1f).setDuration(140).start();

                for (int i = 0; i < mCard.getChildCount(); i++) {
                    View row = mCard.getChildAt(i);
                    row.setAlpha(0f);
                    row.setTranslationY(dp(8));
                    row.animate()
                            .alpha(1f)
                            .translationY(0f)
                            .setStartDelay(i * 25L)
                            .setDuration(170)
                            .start();
                }
            });
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int cardW = mCard.getMeasuredWidth();
            int cardH = mCard.getMeasuredHeight();
            int left = Math.max(dp(16), Math.min(getWidth() - cardW - dp(16),
                    mAnchorRect.centerX() - cardW / 2));
            int top = Math.max(dp(24), mAnchorRect.top - cardH - dp(12));
            mCard.layout(left, top, left + cardW, top + cardH);
        }

        @Override
        public boolean onControllerInterceptTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN
                    && !mActivityContext.getDragLayer().isEventOverView(mCard, ev)) {
                close(true);
                return true;
            }
            return false;
        }

        @Override
        protected void handleClose(boolean animate) {
            if (!mIsOpen) return;
            mIsOpen = false;
            if (animate) {
                mCard.animate()
                        .alpha(0f)
                        .scaleX(0.9f)
                        .scaleY(0.9f)
                        .translationY(dp(8))
                        .setDuration(130)
                        .withEndAction(this::removeFromParent)
                        .start();
            } else {
                removeFromParent();
            }
        }

        private void removeFromParent() {
            mGlass.release();
            if (getParent() instanceof ViewGroup parent) {
                parent.removeView(this);
            }
        }

        @Override
        protected boolean isOfType(int type) {
            return (type & TYPE_ACTION_POPUP) != 0;
        }

        @Override
        protected void onDetachedFromWindow() {
            mGlass.release();
            super.onDetachedFromWindow();
        }

        private int dp(float value) {
            return CaddyStyle.dp(getContext(), value);
        }
    }
}
