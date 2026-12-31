package com.android.launcher3.allapps;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.recyclerview.widget.RecyclerView;

import com.android.launcher3.R;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.views.ActivityContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Fluid 2-column App Library (Caddy) board supporting:
 * - Resizable cards (2x2, 4x1, 4x2) via interactive bottom-right drag handle
 * - Automatic spring reflow when cards resize, reorder, add, or remove
 * - Drag-and-drop card reordering in Edit Mode
 * - Floating frosted-glass Edit Mode toolbar (+, Shape cycle, Reset, Done)
 */
public class CaddyBoardView extends ViewGroup implements CaddyCardView.Callbacks {
    private static final float REFLOW_STIFFNESS = 380f;
    private static final float REFLOW_DAMPING = 0.82f;
    private static final float DRAG_SCALE = 1.04f;

    private final ActivityContext mActivityContext;
    private final LinearLayout mEditBar;
    private final TextView mAddButton;
    private final TextView mShapeButton;
    private final TextView mResetButton;
    private final TextView mDoneButton;
    private final LinearLayout mEmptyState;
    private final TextView mRestoreButton;

    private final List<CaddyCardView> mCardViews = new ArrayList<>();
    private final Map<String, CaddyCardView> mCardsById = new HashMap<>();
    private final Map<String, Rect> mPendingSnapshot = new HashMap<>();
    private final Map<View, CardSprings> mCardSprings = new HashMap<>();

    private List<AppInfo> mAllApps = List.of();
    private List<AppInfo> mRankedFavorites = List.of();
    private List<CaddyAppLibrary.Category> mCards = List.of();
    @Nullable private OnFocusChangeListener mFocusListener;
    @Nullable private Runnable mOnDataChanged;

    private boolean mEditMode;
    private boolean mTouchActive;
    private boolean mAnimateNextLayout;

    // Layout metrics cached per measure pass
    private int mCellWidth;
    private int mSquareSurfaceHeight;
    private int mWide1RowSurfaceHeight;
    private int mWide2RowSurfaceHeight;
    private int mCardGap;
    private int mRowGap;

    // Interactive resize state
    private static final long RESIZE_SNAP_COOLDOWN_MS = 120L;
    @Nullable private CaddyCardView mResizingCard;
    private float mResizeStartRawX;
    private float mResizeStartRawY;
    private int mResizeStartWidth;
    private int mResizeStartHeight;
    private CaddyAppLibrary.CardSize mResizeCurrentSize;
    private boolean mResizeSizeChanged;
    private long mLastResizeSnapMs;

    // Interactive drag-reorder state
    private static final long DRAG_SWAP_COOLDOWN_MS = 220L;
    private static final long DRAG_SAME_TARGET_COOLDOWN_MS = 400L;
    private final int[] mScreenLoc = new int[2];
    @Nullable private CaddyCardView mDraggingCard;
    private float mDragTouchOffsetX;
    private float mDragTouchOffsetY;
    private float mDragCurRawX;
    private float mDragCurRawY;
    private boolean mDragOrderChanged;
    private long mLastDragSwapMs;
    @Nullable private String mLastSwappedTargetId;

    public CaddyBoardView(Context context) {
        super(context);
        mActivityContext = ActivityContext.lookupContext(context);
        setClipChildren(false);
        setClipToPadding(false);
        setLayoutParams(new RecyclerView.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        mCardGap = dp(12);
        mRowGap = dp(16);

        // Edit Mode top bar (+, Shape, Reset, Done) inspired by idea.mp4
        mEditBar = new LinearLayout(context);
        mEditBar.setOrientation(LinearLayout.HORIZONTAL);
        mEditBar.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        mEditBar.setPadding(dp(2), dp(4), dp(2), dp(12));
        mEditBar.setVisibility(GONE);

        mShapeButton = createToolbarPill(context, false);
        mShapeButton.setOnClickListener(v -> cycleDefaultShape());
        LinearLayout.LayoutParams shapeLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, dp(38));
        shapeLp.setMarginEnd(dp(8));
        mEditBar.addView(mShapeButton, shapeLp);

        mResetButton = createToolbarPill(context, false);
        mResetButton.setText(R.string.caddy_reset_layout);
        mResetButton.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            captureSnapshot();
            CaddyAppLibrary.resetLayout(getContext(), mAllApps);
            notifyDataChanged(true);
        });
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, dp(38));
        resetLp.setMarginEnd(dp(8));
        mEditBar.addView(mResetButton, resetLp);

        mAddButton = createToolbarPill(context, false);
        mAddButton.setText("+");
        mAddButton.setTextSize(20f);
        mAddButton.setPadding(0, 0, 0, dp(1));
        mAddButton.setContentDescription(context.getString(R.string.caddy_add_category));
        mAddButton.setOnClickListener(v -> openCreateCategorySheet());
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        addLp.setMarginEnd(dp(8));
        mEditBar.addView(mAddButton, addLp);

        mDoneButton = createToolbarPill(context, true);
        mDoneButton.setText(R.string.caddy_done);
        mDoneButton.setOnClickListener(v -> setEditMode(false, true));
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, dp(38));
        mEditBar.addView(mDoneButton, doneLp);

        addView(mEditBar);

        // Empty state fallback if user hides every category
        mEmptyState = new LinearLayout(context);
        mEmptyState.setOrientation(LinearLayout.VERTICAL);
        mEmptyState.setGravity(Gravity.CENTER);
        mEmptyState.setPadding(dp(24), dp(48), dp(24), dp(48));
        mEmptyState.setVisibility(GONE);

        TextView emptyLabel = new TextView(context);
        emptyLabel.setText(R.string.caddy_empty_library_hint);
        emptyLabel.setTextSize(15f);
        emptyLabel.setTextColor(ColorUtils.setAlphaComponent(CaddyStyle.textColor(context), 180));
        mEmptyState.addView(emptyLabel, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        mRestoreButton = createToolbarPill(context, true);
        mRestoreButton.setText(R.string.caddy_restore_defaults);
        mRestoreButton.setOnClickListener(v -> {
            CaddyAppLibrary.resetLayout(getContext(), mAllApps);
            notifyDataChanged(true);
        });
        LinearLayout.LayoutParams restoreLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, dp(42));
        restoreLp.topMargin = dp(14);
        mEmptyState.addView(mRestoreButton, restoreLp);
        addView(mEmptyState);
    }

    private TextView createToolbarPill(Context context, boolean primary) {
        TextView btn = new TextView(context);
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(13.5f);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btn.setPadding(dp(14), 0, dp(14), 0);
        btn.setClickable(true);
        btn.setFocusable(true);
        styleToolbarPill(btn, primary);
        return btn;
    }

    private void styleToolbarPill(TextView btn, boolean primary) {
        int fg = CaddyStyle.textColor(getContext());
        if (primary) {
            btn.setTextColor(ColorUtils.calculateLuminance(fg) > 0.5 ? 0xFF141414 : 0xFFFFFFFF);
            btn.setBackground(CaddyStyle.pillBackground(getContext(), true));
        } else {
            btn.setTextColor(fg);
            btn.setBackground(CaddyStyle.pillBackground(getContext(), false));
        }
    }

    public boolean isEditMode() {
        return mEditMode;
    }

    public boolean exitEditModeIfActive() {
        if (mEditMode) {
            setEditMode(false, true);
            return true;
        }
        return false;
    }

    public boolean isInteracting() {
        return mTouchActive || mResizingCard != null || mDraggingCard != null
                || (getParent() instanceof RecyclerView recyclerView
                && (recyclerView.isComputingLayout()
                || recyclerView.getScrollState() != RecyclerView.SCROLL_STATE_IDLE));
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            mTouchActive = true;
        }
        try {
            return super.dispatchTouchEvent(event);
        } finally {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                mTouchActive = false;
            }
        }
    }

    public void bind(BaseAllAppsAdapter.AdapterItem item,
            @Nullable OnFocusChangeListener focusListener,
            @Nullable Runnable onDataChanged) {
        mFocusListener = focusListener;
        mOnDataChanged = onDataChanged;
        mAllApps = item.caddyApps;
        mRankedFavorites = item.caddySuggestions;
        mCards = new ArrayList<>(item.caddyCategories);

        updateShapeButtonLabel();
        styleToolbarPill(mShapeButton, false);
        styleToolbarPill(mResetButton, false);
        styleToolbarPill(mAddButton, false);
        styleToolbarPill(mDoneButton, true);
        styleToolbarPill(mRestoreButton, true);

        syncCardViews();
        mEmptyState.setVisibility(mCards.isEmpty() ? VISIBLE : GONE);
        requestLayout();
    }

    private void syncCardViews() {
        Map<String, CaddyCardView> reused = new HashMap<>();
        List<CaddyCardView> orderedViews = new ArrayList<>(mCards.size());
        for (CaddyAppLibrary.Category cat : mCards) {
            CaddyCardView existing = mCardsById.remove(cat.id);
            CaddyCardView card = existing != null ? existing : new CaddyCardView(getContext());
            card.bind(cat, mEditMode, mFocusListener, this);
            if (card.getParent() == null) {
                addView(card);
            }
            reused.put(cat.id, card);
            orderedViews.add(card);
        }
        // Remove stale cards no longer in list
        for (CaddyCardView stale : mCardsById.values()) {
            CardSprings springs = mCardSprings.remove(stale);
            if (springs != null) springs.cancelAll();
            removeView(stale);
        }
        mCardsById.clear();
        mCardsById.putAll(reused);
        mCardViews.clear();
        mCardViews.addAll(orderedViews);
    }

    private void updateShapeButtonLabel() {
        CaddyAppLibrary.CardShape shape = CaddyAppLibrary.getDefaultShape(getContext(), mAllApps);
        mShapeButton.setText(getContext().getString(shape.labelRes));
    }

    private void cycleDefaultShape() {
        if (mAllApps.isEmpty()) return;
        mShapeButton.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        CaddyAppLibrary.CardShape next = CaddyAppLibrary.getDefaultShape(getContext(), mAllApps).next();
        CaddyAppLibrary.setDefaultShape(getContext(), mAllApps, next);
        updateShapeButtonLabel();
        for (CaddyCardView card : mCardViews) {
            if (card.getCategory() != null && card.getCategory().customShape == null) {
                card.setShape(next);
            }
        }
        notifyDataChanged(false);
    }

    public void setEditMode(boolean editMode, boolean animate) {
        if (mEditMode == editMode) {
            return;
        }
        captureSnapshot();
        mEditMode = editMode;
        if (editMode) {
            updateShapeButtonLabel();
            mEditBar.setVisibility(VISIBLE);
            if (animate) {
                mEditBar.setAlpha(0f);
                mEditBar.setTranslationY(-dp(12));
                mEditBar.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(220)
                        .start();
            } else {
                mEditBar.setAlpha(1f);
                mEditBar.setTranslationY(0f);
            }
        } else {
            mEditBar.animate().cancel();
            mEditBar.setVisibility(GONE);
        }
        for (CaddyCardView card : mCardViews) {
            card.setEditMode(editMode, animate);
        }
        mAnimateNextLayout = animate;
        requestLayout();
    }

    private void openCreateCategorySheet() {
        if (mAllApps.isEmpty()) return;
        CaddyLibrarySheet.createCategory(mActivityContext, mAllApps, () -> {
            captureSnapshot();
            notifyDataChanged(true);
        });
    }

    private void captureSnapshot() {
        mPendingSnapshot.clear();
        for (CaddyCardView card : mCardViews) {
            if (card.getCategory() != null && card.getWidth() > 0 && card.getHeight() > 0) {
                mPendingSnapshot.put(card.getCategory().id, new Rect(
                        Math.round(card.getLeft() + card.getTranslationX()),
                        Math.round(card.getTop() + card.getTranslationY()),
                        Math.round(card.getRight() + card.getTranslationX()),
                        Math.round(card.getBottom() + card.getTranslationY())));
            }
        }
    }

    private void notifyDataChanged(boolean animateReflow) {
        mAnimateNextLayout = animateReflow;
        if (mOnDataChanged != null) {
            mOnDataChanged.run();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int totalWidth = MeasureSpec.getSize(widthMeasureSpec);
        int padL = getPaddingLeft();
        int padR = getPaddingRight();
        int padT = getPaddingTop();
        int padB = getPaddingBottom();
        int availWidth = Math.max(0, totalWidth - padL - padR);

        mCellWidth = Math.max(1, (availWidth - mCardGap) / 2);
        mSquareSurfaceHeight = Math.max(dp(132), Math.min(dp(196), mCellWidth));
        mWide1RowSurfaceHeight = Math.max(dp(84), Math.min(dp(112),
                Math.round(mSquareSurfaceHeight * 0.56f)));
        mWide2RowSurfaceHeight = mSquareSurfaceHeight;

        int y = padT;
        if (mEditBar.getVisibility() != GONE) {
            mEditBar.measure(
                    MeasureSpec.makeMeasureSpec(availWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            y += mEditBar.getMeasuredHeight();
        }

        if (mEmptyState.getVisibility() != GONE) {
            mEmptyState.measure(
                    MeasureSpec.makeMeasureSpec(availWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            y += mEmptyState.getMeasuredHeight();
            setMeasuredDimension(totalWidth, y + padB);
            return;
        }

        int col = 0;
        int currentRowHeight = 0;
        for (CaddyCardView card : mCardViews) {
            CaddyAppLibrary.Category cat = card.getCategory();
            CaddyAppLibrary.CardSize size = cat != null ? cat.size : CaddyAppLibrary.CardSize.COMPACT_2X2;
            int cardWidth = size.isWide() ? availWidth : mCellWidth;
            int surfaceH = surfaceHeightFor(size);
            card.setSurfaceHeightPx(surfaceH);
            card.measure(
                    MeasureSpec.makeMeasureSpec(cardWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int cardH = card.getMeasuredHeight();

            if (size.isWide()) {
                if (col != 0) {
                    y += currentRowHeight + mRowGap;
                    col = 0;
                    currentRowHeight = 0;
                }
                y += cardH + mRowGap;
            } else {
                currentRowHeight = Math.max(currentRowHeight, cardH);
                col++;
                if (col == 2) {
                    y += currentRowHeight + mRowGap;
                    col = 0;
                    currentRowHeight = 0;
                }
            }
        }
        if (col != 0) {
            y += currentRowHeight + mRowGap;
        }

        // Extra breathing room at bottom so last row clears the floating Caddy search pill
        int totalHeight = Math.max(y + padB + dp(88), dp(120));
        setMeasuredDimension(totalWidth, totalHeight);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int padL = getPaddingLeft();
        int y = getPaddingTop();

        if (mEditBar.getVisibility() != GONE) {
            int barH = mEditBar.getMeasuredHeight();
            mEditBar.layout(padL, y, padL + mEditBar.getMeasuredWidth(), y + barH);
            y += barH;
        }

        if (mEmptyState.getVisibility() != GONE) {
            int emptyH = mEmptyState.getMeasuredHeight();
            mEmptyState.layout(padL, y, padL + mEmptyState.getMeasuredWidth(), y + emptyH);
            return;
        }

        int col = 0;
        int currentRowHeight = 0;
        for (CaddyCardView card : mCardViews) {
            CaddyAppLibrary.Category cat = card.getCategory();
            CaddyAppLibrary.CardSize size = cat != null ? cat.size : CaddyAppLibrary.CardSize.COMPACT_2X2;
            int cardW = card.getMeasuredWidth();
            int cardH = card.getMeasuredHeight();

            int left;
            int top;
            if (size.isWide()) {
                if (col != 0) {
                    y += currentRowHeight + mRowGap;
                    col = 0;
                    currentRowHeight = 0;
                }
                left = padL;
                top = y;
                y += cardH + mRowGap;
            } else {
                left = padL + (col == 1 ? mCellWidth + mCardGap : 0);
                top = y;
                currentRowHeight = Math.max(currentRowHeight, cardH);
                col++;
                if (col == 2) {
                    y += currentRowHeight + mRowGap;
                    col = 0;
                    currentRowHeight = 0;
                }
            }
            card.layout(left, top, left + cardW, top + cardH);
        }

        // Keep actively dragged card locked to finger synchronously (zero 1-frame teleport)
        if (mDraggingCard != null) {
            updateDraggedCardPosition();
        }

        if (mAnimateNextLayout && !mPendingSnapshot.isEmpty()) {
            mAnimateNextLayout = false;
            runSpringReflowAnimations();
        } else {
            mPendingSnapshot.clear();
        }
    }

    private void runSpringReflowAnimations() {
        for (CaddyCardView card : mCardViews) {
            if (card == mDraggingCard || card.getCategory() == null) {
                continue;
            }
            Rect oldRect = mPendingSnapshot.get(card.getCategory().id);
            if (oldRect == null) {
                // Newly inserted card pops in softly
                card.setScaleX(0.86f);
                card.setScaleY(0.86f);
                card.setAlpha(0f);
                animateSpring(card, DynamicAnimation.SCALE_X, 1f);
                animateSpring(card, DynamicAnimation.SCALE_Y, 1f);
                card.animate().alpha(1f).setDuration(180).start();
                continue;
            }
            float dx = oldRect.left - card.getLeft();
            float dy = oldRect.top - card.getTop();
            if (Math.abs(dx) > 1f) {
                card.setTranslationX(dx);
                animateSpring(card, DynamicAnimation.TRANSLATION_X, 0f);
            }
            if (Math.abs(dy) > 1f) {
                card.setTranslationY(dy);
                animateSpring(card, DynamicAnimation.TRANSLATION_Y, 0f);
            }
        }
        mPendingSnapshot.clear();
    }

    private void animateSpring(View view, DynamicAnimation.ViewProperty property, float target) {
        CardSprings springs = mCardSprings.computeIfAbsent(view, CardSprings::new);
        springs.animateTo(property, target);
    }

    private static final class CardSprings {
        private final View mView;
        @Nullable private SpringAnimation mTx;
        @Nullable private SpringAnimation mTy;
        @Nullable private SpringAnimation mSx;
        @Nullable private SpringAnimation mSy;

        CardSprings(View view) {
            mView = view;
        }

        void animateTo(DynamicAnimation.ViewProperty property, float target) {
            SpringAnimation anim;
            if (property == DynamicAnimation.TRANSLATION_X) {
                if (mTx == null) mTx = create(property, target);
                anim = mTx;
            } else if (property == DynamicAnimation.TRANSLATION_Y) {
                if (mTy == null) mTy = create(property, target);
                anim = mTy;
            } else if (property == DynamicAnimation.SCALE_X) {
                if (mSx == null) mSx = create(property, target);
                anim = mSx;
            } else {
                if (mSy == null) mSy = create(property, target);
                anim = mSy;
            }
            anim.animateToFinalPosition(target);
        }

        private SpringAnimation create(DynamicAnimation.ViewProperty property, float target) {
            SpringAnimation anim = new SpringAnimation(mView, property, target);
            anim.setSpring(new SpringForce(target)
                    .setStiffness(REFLOW_STIFFNESS)
                    .setDampingRatio(REFLOW_DAMPING));
            return anim;
        }

        void cancelTranslations() {
            if (mTx != null) mTx.cancel();
            if (mTy != null) mTy.cancel();
        }

        void cancelAll() {
            if (mTx != null) mTx.cancel();
            if (mTy != null) mTy.cancel();
            if (mSx != null) mSx.cancel();
            if (mSy != null) mSy.cancel();
        }
    }

    private int surfaceWidthFor(CaddyAppLibrary.CardSize size) {
        return size.isWide() ? (mCellWidth * 2 + mCardGap) : mCellWidth;
    }

    private int surfaceHeightFor(CaddyAppLibrary.CardSize size) {
        return switch (size) {
            case WIDE_4X1 -> mWide1RowSurfaceHeight;
            case WIDE_4X2 -> mWide2RowSurfaceHeight;
            case COMPACT_2X2 -> mSquareSurfaceHeight;
        };
    }

    // --- CaddyCardView.Callbacks ---

    @Override
    public void onOpenCategory(CaddyCardView card, CaddyAppLibrary.Category category) {
        if (category.isFavorites) {
            CaddyLibrarySheet.editFavorites(mActivityContext, mAllApps, card,
                    () -> notifyDataChanged(false));
        } else {
            CaddyLibrarySheet.showCategory(mActivityContext, category, card, mAllApps,
                    () -> {
                        captureSnapshot();
                        notifyDataChanged(true);
                    });
        }
    }

    @Override
    public void onEditCategory(CaddyCardView card, CaddyAppLibrary.Category category) {
        if (category.isFavorites) {
            CaddyLibrarySheet.editFavorites(mActivityContext, mAllApps, card,
                    () -> notifyDataChanged(false));
        } else {
            CaddyLibrarySheet.editCategory(mActivityContext, category, mAllApps, card,
                    () -> {
                        captureSnapshot();
                        notifyDataChanged(true);
                    });
        }
    }

    @Override
    public void onRequestEditMode() {
        setEditMode(true, true);
    }

    @Override
    public void onRemoveCategory(CaddyCardView card, CaddyAppLibrary.Category category) {
        captureSnapshot();
        CaddyAppLibrary.removeCard(getContext(), mAllApps, category.id);
        notifyDataChanged(true);
    }

    @Override
    public void onResizeStart(CaddyCardView card, float rawX, float rawY) {
        mResizingCard = card;
        mResizeStartRawX = rawX;
        mResizeStartRawY = rawY;
        mResizeCurrentSize = card.getCategory() != null
                ? card.getCategory().size : CaddyAppLibrary.CardSize.COMPACT_2X2;
        // Anchor from logical card size so mid-animation bounds never skew thresholds
        mResizeStartWidth = surfaceWidthFor(mResizeCurrentSize);
        mResizeStartHeight = surfaceHeightFor(mResizeCurrentSize);
        mResizeSizeChanged = false;
        mLastResizeSnapMs = 0L;
        card.getGlassDrawable().setHighlightProgress(1f);
        card.setPivotX(card.getWidth() * 0.5f);
        card.setPivotY(card.getHeight() * 0.5f);
        animateSpring(card, DynamicAnimation.SCALE_X, 1.02f);
        animateSpring(card, DynamicAnimation.SCALE_Y, 1.02f);
    }

    @Override
    public void onResizeMove(CaddyCardView card, float rawX, float rawY) {
        if (mResizingCard != card || card.getCategory() == null) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - mLastResizeSnapMs < RESIZE_SNAP_COOLDOWN_MS) {
            return;
        }
        float draggedW = mResizeStartWidth + (rawX - mResizeStartRawX);
        float draggedH = mResizeStartHeight + (rawY - mResizeStartRawY);
        float heightMid = (mWide1RowSurfaceHeight + mWide2RowSurfaceHeight) * 0.5f;

        CaddyAppLibrary.CardSize targetSize = mResizeCurrentSize;
        if (mResizeCurrentSize.isWide()) {
            // Effortless shrink from wide (4x1 or 4x2) to 2x2 on ~50dp leftward drag
            if (draggedW < mCellWidth * 1.56f) {
                targetSize = CaddyAppLibrary.CardSize.COMPACT_2X2;
            } else if (mResizeCurrentSize == CaddyAppLibrary.CardSize.WIDE_4X2
                    && draggedH < heightMid * 1.04f) {
                targetSize = CaddyAppLibrary.CardSize.WIDE_4X1;
            } else if (mResizeCurrentSize == CaddyAppLibrary.CardSize.WIDE_4X1
                    && draggedH > heightMid * 0.96f) {
                targetSize = CaddyAppLibrary.CardSize.WIDE_4X2;
            }
        } else {
            // Effortless expand from 2x2 to 4x1 or 4x2 on ~50dp rightward drag
            if (draggedW > mCellWidth * 1.34f) {
                targetSize = draggedH < heightMid
                        ? CaddyAppLibrary.CardSize.WIDE_4X1
                        : CaddyAppLibrary.CardSize.WIDE_4X2;
            }
        }

        if (targetSize != mResizeCurrentSize) {
            mResizeCurrentSize = targetSize;
            mResizeSizeChanged = true;
            mLastResizeSnapMs = now;
            card.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);

            // Live snap with crisp bounds morph + per-icon glide + neighbor spring reflow
            captureSnapshot();
            CaddyAppLibrary.Category oldCat = card.getCategory();
            List<AppInfo> updatedApps = oldCat.apps;
            if (oldCat.isFavorites && !mRankedFavorites.isEmpty()) {
                int count = targetSize == CaddyAppLibrary.CardSize.WIDE_4X2
                        ? CaddyAppLibrary.FAVORITE_MAX_COUNT : CaddyAppLibrary.FAVORITE_COUNT;
                updatedApps = mRankedFavorites.subList(0, Math.min(count, mRankedFavorites.size()));
            }
            CaddyAppLibrary.Category updatedCat = new CaddyAppLibrary.Category(
                    oldCat.id, oldCat.title, updatedApps, targetSize,
                    oldCat.resolvedShape, oldCat.customShape,
                    oldCat.custom, oldCat.isFavorites, oldCat.hasCustomApps);
            int idx = mCardViews.indexOf(card);
            if (idx >= 0 && idx < mCards.size()) {
                mCards.set(idx, updatedCat);
            }
            card.updateSizeAndIcons(updatedCat, true);
            mAnimateNextLayout = true;
            requestLayout();
        }
    }

    @Override
    public void onResizeEnd(CaddyCardView card) {
        if (mResizingCard != card) {
            return;
        }
        mResizingCard = null;
        card.getGlassDrawable().setHighlightProgress(0f);
        animateSpring(card, DynamicAnimation.SCALE_X, 1f);
        animateSpring(card, DynamicAnimation.SCALE_Y, 1f);
        if (mResizeSizeChanged && card.getCategory() != null) {
            CaddyAppLibrary.setCardSize(getContext(), mAllApps,
                    card.getCategory().id, mResizeCurrentSize);
            // Reload silently so Favorites usage scores / adapter stay in sync
            notifyDataChanged(false);
        }
    }

    @Override
    public void onDragStart(CaddyCardView card, float rawX, float rawY) {
        mDraggingCard = card;
        CardSprings springs = mCardSprings.get(card);
        if (springs != null) {
            springs.cancelTranslations();
        }
        card.getLocationOnScreen(mScreenLoc);
        mDragTouchOffsetX = rawX - mScreenLoc[0];
        mDragTouchOffsetY = rawY - mScreenLoc[1];
        mDragCurRawX = rawX;
        mDragCurRawY = rawY;
        mDragOrderChanged = false;
        mLastDragSwapMs = 0L;
        mLastSwappedTargetId = null;

        card.bringToFront();
        card.setElevation(dp(12));
        card.getGlassDrawable().setHighlightProgress(1f);
        card.setPivotX(card.getWidth() * 0.5f);
        card.setPivotY(card.getHeight() * 0.5f);
        animateSpring(card, DynamicAnimation.SCALE_X, DRAG_SCALE);
        animateSpring(card, DynamicAnimation.SCALE_Y, DRAG_SCALE);
    }

    private void updateDraggedCardPosition() {
        if (mDraggingCard == null) {
            return;
        }
        getLocationOnScreen(mScreenLoc);
        float desiredLocalLeft = (mDragCurRawX - mDragTouchOffsetX) - mScreenLoc[0];
        float desiredLocalTop = (mDragCurRawY - mDragTouchOffsetY) - mScreenLoc[1];
        mDraggingCard.setTranslationX(desiredLocalLeft - mDraggingCard.getLeft());
        mDraggingCard.setTranslationY(desiredLocalTop - mDraggingCard.getTop());
    }

    @Override
    public void onDragMove(CaddyCardView card, float rawX, float rawY) {
        if (mDraggingCard != card) {
            return;
        }
        mDragCurRawX = rawX;
        mDragCurRawY = rawY;
        updateDraggedCardPosition();

        long now = SystemClock.uptimeMillis();
        if (now - mLastDragSwapMs < DRAG_SWAP_COOLDOWN_MS) {
            return;
        }

        float centerX = card.getLeft() + card.getTranslationX() + card.getWidth() * 0.5f;
        float centerY = card.getTop() + card.getTranslationY() + card.getHeight() * 0.5f;

        int fromIndex = mCardViews.indexOf(card);
        if (fromIndex < 0) return;

        // 1. Support dropping a 2x2 card directly into an empty right-half slot next to a solo 2x2
        boolean draggingCompact = card.getCategory() != null && !card.getCategory().size.isWide();
        if (draggingCompact) {
            int emptyLeft = getPaddingLeft() + mCellWidth + mCardGap;
            int emptyRight = emptyLeft + mCellWidth;
            for (int i = 0; i < mCardViews.size(); i++) {
                if (i == fromIndex) continue;
                CaddyCardView solo = mCardViews.get(i);
                if (solo.getCategory() == null || solo.getCategory().size.isWide()) continue;
                if (solo.getLeft() != getPaddingLeft()) continue;
                boolean rightSlotEmpty = (i + 1 >= mCardViews.size())
                        || (mCardViews.get(i + 1) == card)
                        || (mCardViews.get(i + 1).getTop() > solo.getTop() + dp(4));
                if (!rightSlotEmpty) continue;

                if (centerX >= emptyLeft && centerX <= emptyRight
                        && centerY >= solo.getTop() && centerY <= solo.getBottom()) {
                    int insertIndex = fromIndex > i ? i + 1 : i;
                    if (insertIndex != fromIndex) {
                        performReorderSwap(card, fromIndex, insertIndex, solo.getCategory().id, now);
                    }
                    return;
                }
            }
        }

        // 2. Swap when dragged center enters the inner core of another card
        boolean stillOverLastTarget = false;
        for (int i = 0; i < mCardViews.size(); i++) {
            if (i == fromIndex) continue;
            CaddyCardView target = mCardViews.get(i);
            float insetX = target.getWidth() * 0.14f;
            float insetY = target.getHeight() * 0.14f;
            boolean insideCore = centerX >= target.getLeft() + insetX
                    && centerX <= target.getRight() - insetX
                    && centerY >= target.getTop() + insetY
                    && centerY <= target.getBottom() - insetY;
            if (!insideCore) continue;

            String targetId = target.getCategory() != null ? target.getCategory().id : null;
            if (targetId != null && targetId.equals(mLastSwappedTargetId)) {
                stillOverLastTarget = true;
                if (now - mLastDragSwapMs < DRAG_SAME_TARGET_COOLDOWN_MS) {
                    break;
                }
            }
            performReorderSwap(card, fromIndex, i, targetId, now);
            return;
        }
        if (!stillOverLastTarget) {
            mLastSwappedTargetId = null;
        }
    }

    private void performReorderSwap(CaddyCardView card, int fromIndex, int toIndex,
            @Nullable String targetId, long now) {
        captureSnapshot();
        CaddyCardView movedView = mCardViews.remove(fromIndex);
        mCardViews.add(toIndex, movedView);
        CaddyAppLibrary.Category movedCat = mCards.remove(fromIndex);
        mCards.add(toIndex, movedCat);
        mDragOrderChanged = true;
        mLastDragSwapMs = now;
        mLastSwappedTargetId = targetId;

        card.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        mAnimateNextLayout = true;
        requestLayout();
    }

    @Override
    public void onDragEnd(CaddyCardView card) {
        if (mDraggingCard != card) {
            return;
        }
        mDraggingCard = null;
        mLastSwappedTargetId = null;
        card.setElevation(0f);
        card.getGlassDrawable().setHighlightProgress(0f);
        animateSpring(card, DynamicAnimation.SCALE_X, 1f);
        animateSpring(card, DynamicAnimation.SCALE_Y, 1f);
        animateSpring(card, DynamicAnimation.TRANSLATION_X, 0f);
        animateSpring(card, DynamicAnimation.TRANSLATION_Y, 0f);

        if (mDragOrderChanged) {
            List<String> orderedIds = new ArrayList<>(mCards.size());
            for (CaddyAppLibrary.Category c : mCards) {
                orderedIds.add(c.id);
            }
            CaddyAppLibrary.setCardOrder(getContext(), mAllApps, orderedIds);
            notifyDataChanged(false);
        }
    }

    private int dp(float value) {
        return CaddyStyle.dp(getContext(), value);
    }
}
