package org.telegram.ui.Components;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.SparseIntArray;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.core.view.GestureDetectorCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.AnimationNotificationsLocker;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.ActionBarMenuSlider;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;

public class PopupSwipeBackLayout extends FrameLayout {
    private final static int DURATION = 210;

    SparseIntArray overrideHeightIndex = new SparseIntArray();
    public float transitionProgress;
    private float toProgress = -1;
    private GestureDetectorCompat detector;
    private boolean isProcessingSwipe;
    private ValueAnimator pageAnimator;

    private boolean isAnimating() {
        return pageAnimator != null || foregroundAnimator != null;
    }
    private boolean isSwipeDisallowed;
    private Paint overlayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Paint foregroundPaint = new Paint();
    private int foregroundColor = 0;
    private Drawable foregroundDrawable;

    private Path mPath = new Path();
    private RectF mRect = new RectF();

    private ArrayList<OnSwipeBackProgressListener> onSwipeBackProgressListeners = new ArrayList<>();
    private boolean isSwipeBackDisallowed;

    private float overrideForegroundHeight;
    private ValueAnimator foregroundAnimator;

    private int currentForegroundIndex = -1;

    private AnimationNotificationsLocker notificationsLocker = new AnimationNotificationsLocker();
    Theme.ResourcesProvider resourcesProvider;

    private int lastHeightReported = -1;
    private IntCallback onHeightUpdateListener;

    private Rect hitRect = new Rect();

    public PopupSwipeBackLayout(@NonNull Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;

        int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        detector = new GestureDetectorCompat(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                if (e1 == null || getWidth() == 0) return false;
                if (!isProcessingSwipe && !isSwipeDisallowed) {
                    if (!isSwipeBackDisallowed && transitionProgress == 1 && distanceX <= -touchSlop && Math.abs(distanceX) >= Math.abs(distanceY * 1.5f) && !isDisallowedView(e2, getChildAt(currentForegroundIndex))) {
                        isProcessingSwipe = true;
                        cancelPageTouch(e2);
                    } else isSwipeDisallowed = true;
                }

                if (isProcessingSwipe) {
                    toProgress = -1;
                    transitionProgress = 1f - Math.max(0, Math.min(1, (e2.getX() - e1.getX()) / getWidth()));
                    invalidateTransforms();
                }

                return isProcessingSwipe;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (!isProcessingSwipe || isAnimating() || isSwipeDisallowed)
                    return false;

                if (velocityX >= 600) {
                    clearFlags();
                    animateToState(0, velocityX / 6000f);
                }
                return false;
            }
        });
        overlayPaint.setColor(Color.BLACK);
    }

    /**
     * Sets if swipeback action should be disallowed
     *
     * @param swipeBackDisallowed If swipe should be disallowed
     */
    public void setSwipeBackDisallowed(boolean swipeBackDisallowed) {
        isSwipeBackDisallowed = swipeBackDisallowed;
    }

    /**
     * add new swipeback listener
     *
     * @param onSwipeBackProgressListener New progress listener
     */
    public void addOnSwipeBackProgressListener(OnSwipeBackProgressListener onSwipeBackProgressListener) {
        onSwipeBackProgressListeners.add(onSwipeBackProgressListener);
    }

    public void removeOnSwipeBackProgressListener(OnSwipeBackProgressListener listener) {
        onSwipeBackProgressListeners.remove(listener);
    }

    /**
     * On glass (a menu bubble) the pages have no background: the main page fades out and the nested one fades
     * in instead of covering it with the menu's color.
     */
    private boolean foregroundOnGlass;

    public void setForegroundOnGlass(boolean onGlass) {
        if (foregroundOnGlass != onGlass) {
            foregroundOnGlass = onGlass;
            invalidate();
        }
    }

    public void setForegroundDrawable(Drawable drawable) {
        foregroundDrawable = drawable;
        invalidate();
    }

    @Override
    protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        int i = indexOfChild(child);
        // The parent draws the single moving plate for a message menu. Painting a
        // second rectangle here fills the gap over the action bar and squares off its corners.
        final boolean fadeNoBacking = foregroundOnGlass
                || getParent() instanceof ActionBarPopupWindow.ActionBarPopupWindowLayout popup
                && (popup.isMessageMenu() || popup.usesMenuTiles());
        if (fadeNoBacking) {
            // the main page is gone by the middle of the slide, so the two never read over each other
            final float alpha = i == 0 ? 1f - Math.min(1f, transitionProgress * 2f) : Math.max(0f, transitionProgress * 2f - 1f);
            if (alpha <= 0) {
                return false;
            }
            if (alpha >= 1) {
                return super.drawChild(canvas, child, drawingTime);
            }
            final int s = canvas.saveLayerAlpha(child.getX(), child.getY(), child.getX() + child.getWidth(), child.getY() + child.getHeight(), (int) (0xFF * alpha));
            final boolean b = super.drawChild(canvas, child, drawingTime);
            canvas.restoreToCount(s);
            return b;
        }
        int s = canvas.save();
        if (i != 0) {
            if (foregroundDrawable != null) {
                foregroundDrawable.setBounds((int) child.getX(), 0, (int) (child.getX() + child.getMeasuredWidth()), getMeasuredHeight());
                foregroundDrawable.draw(canvas);
            } else {
                if (foregroundColor == 0) {
                    foregroundPaint.setColor(Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, resourcesProvider));
                } else {
                    foregroundPaint.setColor(foregroundColor);
                }
                canvas.drawRect(child.getX(), 0, child.getX() + child.getMeasuredWidth(), getMeasuredHeight(), foregroundPaint);
            }
        }
        boolean b = super.drawChild(canvas, child, drawingTime);
        if (i == 0) {
            overlayPaint.setAlpha((int) (transitionProgress * 0x40));
            canvas.drawRect(0, 0, getWidth(), getHeight(), overlayPaint);
        }
        canvas.restoreToCount(s);
        return b;
    }

    public void invalidateTransforms() {
        invalidateTransforms(true);
    }


    float lastToProgress;
    float lastTransitionProgress;

    public void invalidateTransforms(boolean applyBackScaleY) {
        if (lastToProgress != toProgress || lastTransitionProgress != transitionProgress) {
            if (!onSwipeBackProgressListeners.isEmpty()) {
                for (int i = 0; i < onSwipeBackProgressListeners.size(); i++) {
                    onSwipeBackProgressListeners.get(i).onSwipeBackProgress(this, toProgress, transitionProgress);
                }
            }
            lastToProgress = toProgress;
            lastTransitionProgress = transitionProgress;
        }

        View backgroundView = getChildAt(0);
        if (backgroundView == null) return;
        View foregroundView = null;
        if (currentForegroundIndex >= 0 && currentForegroundIndex < getChildCount()) {
            foregroundView = getChildAt(currentForegroundIndex);
        }
        backgroundView.setTranslationX(-transitionProgress * getWidth() * 0.5f);
        float bSc = 0.95f + (1f - transitionProgress) * 0.05f;
        backgroundView.setScaleX(bSc);
        // The footer is a child of the sliding list, but the plate is drawn by its
        // parent. Scaling the list around y=0 moves the footer up through the gap.
        boolean messageMenu = getParent() instanceof ActionBarPopupWindow.ActionBarPopupWindowLayout owner
                && owner.isMessageMenu();
        backgroundView.setScaleY(messageMenu ? 1f : bSc);
        if (foregroundView != null) {
            foregroundView.setTranslationX((1f - transitionProgress) * getWidth());
        }
        invalidateVisibility();

        float fW = backgroundView.getMeasuredWidth(), fH = backgroundView.getMeasuredHeight();
        float tW = 0;
        float tH = 0;
        if (foregroundView != null) {
            tW = foregroundView.getMeasuredWidth();
            tH = overrideForegroundHeight != 0 ? overrideForegroundHeight : foregroundView.getMeasuredHeight();
        }
        if (backgroundView.getMeasuredWidth() == 0 || backgroundView.getMeasuredHeight() == 0) {
            return;
        }

        if (!(getParent() instanceof ActionBarPopupWindow.ActionBarPopupWindowLayout p)
                || p.getMeasuredWidth() == 0 || p.getMeasuredHeight() == 0) return;
        float w = fW + (tW - fW) * transitionProgress;
        float h = fH + (tH - fH) * transitionProgress;
        w += p.getPaddingLeft() + p.getPaddingRight();
        h += p.getPaddingTop() + p.getPaddingBottom();
        // A remeasure during a cascade must not turn on a second set of row animators.
        boolean animateRows = p.updateAnimation;
        p.updateAnimation = false;
        try {
            p.setBackScaleX(w / p.getMeasuredWidth());
            if (applyBackScaleY) {
                p.setBackScaleY(Math.min(1, h / p.getMeasuredHeight()));
            }
        } finally {
            p.updateAnimation = animateRows;
        }

        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            ch.setPivotX(0);
            ch.setPivotY(0);
        }

        invalidate();
    }

    public boolean isForegroundOpen() {
        return transitionProgress > 0;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (processTouchEvent(ev)) {
            return true;
        }
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && !mRect.contains(ev.getX(), ev.getY())) {
            callOnClick();
            return true;
        }
        // Only the active page is visible while idle. Let FrameLayout map the pointer
        // into its local coordinates, including bottom, right and centered submenus.
        return super.dispatchTouchEvent(ev)
                || currentForegroundIndex >= 0 && ev.getActionMasked() == MotionEvent.ACTION_DOWN;
    }

    private void cancelPageTouch(MotionEvent event) {
        MotionEvent cancel = MotionEvent.obtain(event);
        try {
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
        } finally {
            cancel.recycle();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        syncLayoutTransforms();
    }

    /**
     * Processes touch event and return true if processed
     *
     * @param ev Event to process
     * @return If event is processed
     */
    private boolean processTouchEvent(MotionEvent ev) {
        int act = ev.getAction() & MotionEvent.ACTION_MASK;
        if (isAnimating())
            return true;

        if (act == MotionEvent.ACTION_DOWN) clearFlags();
        final boolean wasSwiping = isProcessingSwipe;
        if (!detector.onTouchEvent(ev)) {
            switch (act) {
                case MotionEvent.ACTION_DOWN:
                    break;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_UP:
                    if (isProcessingSwipe) {
                        clearFlags();
                        animateToState(transitionProgress >= 0.5f ? 1 : 0, 0);
                    } else if (isSwipeDisallowed) {
                        clearFlags();
                    }
                    return wasSwiping;
            }
        }
        return isProcessingSwipe;
    }

    /**
     * Animates transition value
     *
     * @param f        End value
     * @param flingVal Fling value(If from fling, zero otherwise)
     */
    private void animateToState(float f, float flingVal) {
        ValueAnimator val = ValueAnimator.ofFloat(transitionProgress, f).setDuration((long) (DURATION * Math.max(0.5f, Math.abs(transitionProgress - f) - Math.min(0.2f, flingVal))));
        val.setInterpolator(CubicBezierInterpolator.DEFAULT);
        if (!SharedConfig.animationsEnabled()) val.setDuration(0);
        pageAnimator = val;
        toProgress = f;
        notificationsLocker.lock();
        val.addUpdateListener(animation -> {
            transitionProgress = (float) animation.getAnimatedValue();
            invalidateTransforms();
        });
        val.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                notificationsLocker.unlock();
                if (pageAnimator != animation) return;
                pageAnimator = null;
                transitionProgress = f;
                if (f <= 0) {
                    currentForegroundIndex = -1;
                }
                invalidateTransforms();

                if (onForegroundOpen != null && Math.abs(f - 1f) < .01f) {
                    onForegroundOpen.run();
                }
            }
        });
        val.start();
    }

    private Runnable onForegroundOpen;
    public void setOnForegroundOpenFinished(Runnable listener) {
        onForegroundOpen = listener;
    }

    /**
     * Clears touch flags
     */
    private void clearFlags() {
        isProcessingSwipe = false;
        isSwipeDisallowed = false;
    }

    /**
     * Opens up foreground
     */
    public void openForeground(int viewIndex) {
        if (isAnimating() || viewIndex < 0 || viewIndex >= getChildCount()) return;
        currentForegroundIndex = viewIndex;
        overrideForegroundHeight = overrideHeightIndex.get(viewIndex);
        animateToState(1, 0);
    }

    public void closeForeground() {
        closeForeground(true);
    }

    public void closeForeground(boolean animated) {
        if (animated && pageAnimator != null && toProgress == 0) return;
        cancelAnimations();
        if (!animated || !SharedConfig.animationsEnabled()) {
            toProgress = 0;
            currentForegroundIndex = -1;
            transitionProgress = 0;
            invalidateTransforms();
            return;
        } else {
            animateToState(0, 0);
        }
    }

    private void cancelAnimations() {
        ValueAnimator page = pageAnimator;
        pageAnimator = null;
        if (page != null) page.cancel();
        if (foregroundAnimator != null) foregroundAnimator.cancel();
    }

    @Override protected void onDetachedFromWindow() {
        cancelAnimations();
        clearFlags();
        transitionProgress = toProgress = overrideForegroundHeight = 0;
        currentForegroundIndex = -1;
        super.onDetachedFromWindow();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncLayoutTransforms();
    }

    private void syncLayoutTransforms() {
        // The popup may already be unfolding when its first layout reaches the window.
        invalidateTransforms(!(getParent() instanceof ActionBarPopupWindow.ActionBarPopupWindowLayout host)
                || !host.isStartAnimationPending());
    }

    public boolean stickToRight;
    public boolean stickToCenterHorizontal;

    public void setStickToRight(boolean right) {
        stickToRight = right;
        if (right) {
            stickToCenterHorizontal = false;
        }
    }

    public void setStickToCenterHorizontal(boolean center) {
        stickToCenterHorizontal = center;
        if (center) {
            stickToRight = false;
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            boolean shownFromBottom = ch.getLayoutParams() instanceof FrameLayout.LayoutParams && ((LayoutParams) ch.getLayoutParams()).gravity == Gravity.BOTTOM;
            int childLeft;
            if (stickToRight) {
                childLeft = (right - left) - ch.getMeasuredWidth();
            } else if (stickToCenterHorizontal) {
                childLeft = ((right - left) - ch.getMeasuredWidth()) / 2;
            } else {
                childLeft = 0;
            }
            if (shownFromBottom) {
                ch.layout(childLeft, bottom - top - ch.getMeasuredHeight(), childLeft + ch.getMeasuredWidth(), bottom - top);
            } else {
                ch.layout(childLeft, 0, childLeft + ch.getMeasuredWidth(), ch.getMeasuredHeight());
            }
        }
    }

    @Override
    public void addView(View child, int index, ViewGroup.LayoutParams params) {
        super.addView(child, index, params);
        invalidateTransforms();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (getChildCount() == 0) {
            return;
        }
        View backgroundView = getChildAt(0);
        float fY = backgroundView.getTop(), fW = backgroundView.getMeasuredWidth(), fH = backgroundView.getMeasuredHeight();
        float y, w, h;
        if (currentForegroundIndex == -1 || currentForegroundIndex >= getChildCount()) {
            y = fY;
            w = fW;
            h = fH;
        } else {
            View foregroundView = getChildAt(currentForegroundIndex);
            float tY = foregroundView.getTop();
            float tW = foregroundView.getMeasuredWidth();
            float tH = overrideForegroundHeight != 0 ? overrideForegroundHeight : foregroundView.getMeasuredHeight();
            if (backgroundView.getMeasuredWidth() == 0 || backgroundView.getMeasuredHeight() == 0 || foregroundView.getMeasuredWidth() == 0 || foregroundView.getMeasuredHeight() == 0) {
                y = fY;
                w = fW;
                h = fH;
            } else {
                y = AndroidUtilities.lerp(fY, tY, transitionProgress);
                w = AndroidUtilities.lerp(fW, tW, transitionProgress);
                h = AndroidUtilities.lerp(fH, tH, transitionProgress);
            }
        }

        int s = canvas.save();
        mPath.rewind();
        int rad = getParent() instanceof ActionBarPopupWindow.ActionBarPopupWindowLayout popup
                ? popup.pageCornerRadius() : AndroidUtilities.dp(12);
        if (stickToRight) {
            mRect.set(getWidth() - w, y, getWidth(), y + h);
        } else if (stickToCenterHorizontal) {
            float left = (getWidth() - w) / 2f;
            mRect.set(left, y, left + w, y + h);
        } else {
            mRect.set(0, y, w, y + h);
        }
        mPath.addRoundRect(mRect, rad, rad, Path.Direction.CW);
        canvas.clipPath(mPath);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(s);

        int height = (int) mRect.height();
        if (onHeightUpdateListener != null && lastHeightReported != height) {
            onHeightUpdateListener.run(lastHeightReported = height);
        }
    }

    public interface IntCallback {
        public void run(int height);
    }

    public void setOnHeightUpdateListener(IntCallback onHeightUpdateListener) {
        this.onHeightUpdateListener = onHeightUpdateListener;
    }

    /**
     * @param e Motion event to check
     * @param v View to check
     * @return If we should ignore view
     */
    private boolean isDisallowedView(MotionEvent e, View v) {
        if (v == null) return false;
        v.getHitRect(hitRect);
        if (hitRect.contains((int) e.getX(), (int) e.getY()) && (v.canScrollHorizontally(-1) || v instanceof ActionBarMenuSlider))
            return true;
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++)
                if (isDisallowedView(e, vg.getChildAt(i)))
                    return true;
        }

        return false;
    }

    /**
     * Invalidates view transforms
     */
    private void invalidateVisibility() {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);

            if (i == 0) {
                if (transitionProgress == 1 && child.getVisibility() != INVISIBLE)
                    child.setVisibility(INVISIBLE);
                if (transitionProgress != 1 && child.getVisibility() != VISIBLE)
                    child.setVisibility(VISIBLE);
            } else if (i == currentForegroundIndex) {
                if (transitionProgress == 0 && child.getVisibility() != INVISIBLE)
                    child.setVisibility(INVISIBLE);
                if (transitionProgress != 0 && child.getVisibility() != VISIBLE)
                    child.setVisibility(VISIBLE);
            } else {
                child.setVisibility(INVISIBLE);
            }
        }
    }

    public void setNewForegroundHeight(int index, int height, boolean animated) {
        // Repeated layout callbacks must not restart the same 180 ms touch lock.
        if (animated && index == currentForegroundIndex && height == overrideHeightIndex.get(index)
                && (foregroundAnimator != null || overrideForegroundHeight == height)) return;
        overrideHeightIndex.put(index, height);
        if (index != currentForegroundIndex) {
            return;
        }
        if (currentForegroundIndex < 0 || currentForegroundIndex >= getChildCount()) {
            return;
        }
        if (foregroundAnimator != null) {
            foregroundAnimator.cancel();
            foregroundAnimator = null;
        }
        if (animated && SharedConfig.animationsEnabled()) {
            View fg = getChildAt(currentForegroundIndex);
            float fromH = overrideForegroundHeight != 0 ? overrideForegroundHeight : fg.getMeasuredHeight();
            float toH = height;

            ValueAnimator animator = ValueAnimator.ofFloat(fromH, toH).setDuration(180);
            animator.setInterpolator(Easings.easeInOutQuad);
            animator.addUpdateListener(animation -> {
                overrideForegroundHeight = (float) animation.getAnimatedValue();
                invalidateTransforms();
            });
            foregroundAnimator = animator;
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (foregroundAnimator == animation) foregroundAnimator = null;
                }
            });
            animator.start();
        } else {
            overrideForegroundHeight = height;
            invalidateTransforms();
        }
    }

    public void setForegroundColor(int color) {
        foregroundColor = color;
    }

    public interface OnSwipeBackProgressListener {
        void onSwipeBackProgress(PopupSwipeBackLayout layout, float toProgress, float progress);
    }
}
