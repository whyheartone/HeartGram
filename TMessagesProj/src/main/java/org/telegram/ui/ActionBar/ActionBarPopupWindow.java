/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.ActionBar;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.exteragram.messenger.ExteraConfig;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.AnimationNotificationsLocker;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.utils.ViewOutlineProviderImpl;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.PopupSwipeBackLayout;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.stream.IntStream;

public class ActionBarPopupWindow extends PopupWindow {

    private static Method layoutInScreenMethod;
    private static final Field superListenerField;
    private static DecelerateInterpolator decelerateInterpolator = new DecelerateInterpolator();
    private AnimatorSet windowAnimatorSet;
    private boolean animationEnabled = true;
    private int dismissAnimationDuration = 150;
    private boolean isClosingAnimated;
    private int currentAccount = UserConfig.selectedAccount;
    private boolean pauseNotifications;
    private long outEmptyTime = -1;
    private boolean scaleOut;

    static {
        Field f = null;
        try {
            f = PopupWindow.class.getDeclaredField("mOnScrollChangedListener");
            f.setAccessible(true);
        } catch (NoSuchFieldException e) {
            /* ignored */
        }
        superListenerField = f;
    }

    private static final ViewTreeObserver.OnScrollChangedListener NOP = () -> {
        /* do nothing */
    };

    private ViewTreeObserver.OnScrollChangedListener mSuperScrollListener;
    private ViewTreeObserver mViewTreeObserver;
    private AnimationNotificationsLocker notificationsLocker = new AnimationNotificationsLocker();

    public void setScaleOut(boolean b) {
        scaleOut = b;
    }

    public interface OnDispatchKeyEventListener {
        void onDispatchKeyEvent(KeyEvent keyEvent);
    }

    public static class ActionBarPopupWindowLayout extends FrameLayout {
        public final static int FLAG_USE_SWIPEBACK = 1;
        public final static int FLAG_SHOWN_FROM_BOTTOM = 2;
        public final static int FLAG_DONT_USE_SCROLLVIEW = 4;
        public boolean updateAnimation;
        public boolean clipChildren;
        public boolean swipeBackGravityRight;
        public boolean swipeBackGravityCenterHorizontal;
        public boolean swipeBackGravityBottom;

        private OnDispatchKeyEventListener mOnDispatchKeyEventListener;
        private float backScaleX = 1;
        private float backScaleY = 1;
        private boolean startAnimationPending = false;
        private int backAlpha = 255;
        private int lastStartedChild = 0;
        public boolean shownFromBottom;
        private boolean animationEnabled = true;
        private boolean cascadeEnabled = false;
        private ArrayList<AnimatorSet> itemAnimators;
        private HashMap<View, Integer> positions = new HashMap<>();
        private View sectionBreak;
        private int gapStartY = -1000000;
        private int gapEndY = -1000000;
        private final Rect bgPaddings = new Rect();
        private onSizeChangedListener onSizeChangedListener;
        private float reactionsEnterProgress = 1f;
        private boolean messageGroupMotion, messageGroupClosing;
        private float messageGroupProgress = 1f;
        private ValueAnimator messageGroupEnter;
        private View messageGroupLeadRow;
        private final Rect messageGroupRowBounds = new Rect();
        private float messageGroupReveal = 1f;

        private PopupSwipeBackLayout swipeBackLayout;
        @Nullable
        private ScrollView scrollView;
        protected LinearLayout linearLayout;

        private int backgroundColor = Color.WHITE;
        protected Drawable backgroundDrawable;
        private BlurredBackgroundDrawableViewFactory glassBackgroundFactory;

        private boolean fitItems;
        private final Theme.ResourcesProvider resourcesProvider;
        private View topView;
        protected ActionBarPopupWindow window;

        public int subtractBackgroundHeight;
        Rect rect;

        public Rect getPadding() {
            return bgPaddings;
        }

        /** Окно меню в стиле MD3: чистая скруглённая подложка без полос и обводки, как на ПК. */
        private static Drawable hgMenuBackground(boolean noBacking) {
            if (noBacking) {
                return null;
            }
            android.graphics.drawable.GradientDrawable fill = new android.graphics.drawable.GradientDrawable();
            fill.setColor(Color.WHITE);
            fill.setCornerRadius(dp(22));
            return new android.graphics.drawable.InsetDrawable(fill, dp(6));
        }

        public ActionBarPopupWindowLayout(Context context) {
            this(context, null);
        }

        public ActionBarPopupWindowLayout(Context context, Theme.ResourcesProvider resourcesProvider) {
            this(context, R.drawable.popup_fixed_alert2, resourcesProvider);
        }

        public ActionBarPopupWindowLayout(Context context, int resId, Theme.ResourcesProvider resourcesProvider) {
            this(context, resId, resourcesProvider, 0);
        }

        private final boolean md3Menus;
        private final boolean noBacking;

        public ActionBarPopupWindowLayout(Context context, int resId, Theme.ResourcesProvider resourcesProvider, int flags) {
            this(context, resId, resourcesProvider, flags, app.heartgram.tiles.ChatTiles.menus(), app.heartgram.tiles.ChatTiles.menuNoBacking());
        }

        // A message popup can override the general menu style. Keep one style for
        // its entire lifetime, including swipe-back pages and the exit animation.
        public ActionBarPopupWindowLayout(Context context, int resId, Theme.ResourcesProvider resourcesProvider, int flags,
                                          boolean useTiles, boolean separateTiles) {
            super(context);
            this.resourcesProvider = resourcesProvider = Theme.getWindowsProvider(resourcesProvider);
            md3Menus = useTiles;
            noBacking = useTiles && separateTiles;
            if (resId != 0) {
                backgroundDrawable = md3Menus ? hgMenuBackground(noBacking) : getResources().getDrawable(resId).mutate();
                if (noBacking) {
                    setPadding(dp(2), dp(4), dp(2), dp(4));
                } else {
                    setPadding(dp(8), dp(8), dp(8), dp(8));
                }
            }
            if (backgroundDrawable != null) {
                backgroundDrawable.getPadding(bgPaddings);
                if (!noBacking) {
                    ThemeBind.backgroundColor(this, Theme.key_actionBarDefaultSubmenuBackground, resourcesProvider);
                }
            }
            if (noBacking) {
                setClipChildren(false);
                setClipToPadding(false);
            }


            setWillNotDraw(false);

            if ((flags & FLAG_SHOWN_FROM_BOTTOM) > 0) {
                shownFromBottom = true;
            }

            if ((flags & FLAG_USE_SWIPEBACK) > 0) {
                swipeBackLayout = new PopupSwipeBackLayout(context, resourcesProvider);
                addView(swipeBackLayout, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
            }

            if ((flags & FLAG_DONT_USE_SCROLLVIEW) == 0) {
                try {
                    scrollView = new ScrollView(context);
                    scrollView.getViewTreeObserver().addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener() {
                        @Override
                        public void onScrollChanged() {
                            invalidate();
                        }
                    });
                    scrollView.setVerticalScrollBarEnabled(false);
                    if (noBacking) {
                        scrollView.setClipChildren(false);
                        scrollView.setClipToPadding(false);
                    }
                    if (swipeBackLayout != null) {
                        if (noBacking) {
                            swipeBackLayout.setClipChildren(false);
                            swipeBackLayout.setClipToPadding(false);
                        }
                        swipeBackLayout.addView(scrollView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, shownFromBottom ? Gravity.BOTTOM : Gravity.TOP));
                    } else {
                        addView(scrollView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
                    }
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }

            linearLayout = new LinearLayout(context) {
                // MD3 (как на ПК): пункты меню — блоки; у первого и последнего в группе большое скругление, у средних малое
                private final Paint hgTilePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final android.graphics.RectF hgTileRect = new android.graphics.RectF();
                private final android.graphics.Path hgTilePath = new android.graphics.Path();

                private boolean hgMd3() {
                    return md3Menus;
                }

                private boolean hgIsTileChild(View v) {
                    return app.heartgram.tiles.ChatTiles.isMenuTileChild(v);
                }

                private boolean hgFirst(int index) {
                    for (int i = index - 1; i >= 0; i--) {
                        View v = getChildAt(i);
                        if (v.getVisibility() != GONE) {
                            return !hgIsTileChild(v);
                        }
                    }
                    return true;
                }

                private boolean hgLast(int index) {
                    for (int i = index + 1, n = getChildCount(); i < n; i++) {
                        View v = getChildAt(i);
                        if (v.getVisibility() != GONE) {
                            return !hgIsTileChild(v);
                        }
                    }
                    return true;
                }

                private void hgStyleItems() {
                    final int hInset = (ActionBarPopupWindowLayout.this.getPaddingLeft() < dp(4) && !noBacking) ? dp(6) : 0;
                    app.heartgram.tiles.ChatTiles.styleMenuGroup(this, hInset, ActionBarPopupWindowLayout.this.resourcesProvider, noBacking);
                }

                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    if (hgMd3()) {
                        hgStyleItems();
                    }
                    if (fitItems) {
                        int maxWidth = 0;
                        int fixWidth = 0;
                        gapStartY = -1000000;
                        gapEndY = -1000000;
                        ArrayList<View> viewsToFix = null;
                        for (int a = 0, N = getChildCount(); a < N; a++) {
                            View view = getChildAt(a);
                            if (view.getVisibility() == GONE) {
                                continue;
                            }
                            Object tag = view.getTag(R.id.width_tag);
                            Object tag2 = view.getTag(R.id.object_tag);
                            Object fitToWidth = view.getTag(R.id.fit_width_tag);
                            if (tag != null) {
                                view.getLayoutParams().width = LayoutHelper.WRAP_CONTENT;
                            }
                            measureChildWithMargins(view, widthMeasureSpec, 0, heightMeasureSpec, 0);
                            if (fitToWidth != null) {

                            } else if (!(tag instanceof Integer) && tag2 == null) {
                                maxWidth = Math.max(maxWidth, view.getMeasuredWidth());
                                continue;
                            } else if (tag instanceof Integer) {
                                fixWidth = Math.max((Integer) tag, view.getMeasuredWidth());
                                gapStartY = view.getMeasuredHeight();
                                gapEndY = gapStartY + dp(6);
                            }
                            if (viewsToFix == null) {
                                viewsToFix = new ArrayList<>();
                            }
                            viewsToFix.add(view);
                        }
                        if (viewsToFix != null) {
                            for (int a = 0, N = viewsToFix.size(); a < N; a++) {
                                viewsToFix.get(a).getLayoutParams().width = Math.max(maxWidth, fixWidth);
                            }
                        }
                    }
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                }

                @Override
                protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
                    if (child instanceof GapView && backgroundDrawable != null) {
                        return false;
                    }
                    if (hgMd3() && hgIsTileChild(child) && child.getVisibility() == VISIBLE && child.getAlpha() > 0) {
                        final int index = indexOfChild(child);
                        final boolean first = hgFirst(index), last = hgLast(index);
                        final int hInset = (!noBacking && ActionBarPopupWindowLayout.this.getPaddingLeft() < dp(4)) ? dp(6) : 0;
                        final float ty = child.getTranslationY();
                        app.heartgram.tiles.ChatTiles.drawMenuTile(canvas, child,
                                child.getLeft() + hInset, child.getTop() + ty,
                                child.getRight() - hInset, child.getBottom() + ty,
                                first, last, hgTilePaint, hgTileRect, hgTilePath, ActionBarPopupWindowLayout.this.resourcesProvider, noBacking);
                    }
                    return super.drawChild(canvas, child, drawingTime);
                }

                @Override
                public void addView(View child, int index, ViewGroup.LayoutParams params) {
                    child.setAlpha(0f);
                    child.setTranslationY(dp(shownFromBottom ? 12 : -12));

                    super.addView(child, index, params);
                    applyItemsOverrides(child);

                    if (!noBacking && cascadeEnabled && child instanceof ActionBarMenuSubItem && ExteraConfig.getGroupMessageMenu()) {
                        int itemIndex = (int) IntStream.range(0, getChildCount())
                                .mapToObj(this::getChildAt)
                                .filter(childAt -> childAt instanceof ActionBarMenuSubItem && childAt.getVisibility() == View.VISIBLE)
                                .count();
                        child.post(() -> {
                            // The grouped window owns its row reveal from before the first traversal.
                            if (messageGroupMotion) return;
                            final android.view.ViewPropertyAnimator anim = child.animate()
                                    .alpha(child.isEnabled() ? 1f : 0.5f)
                                    .translationY(0)
                                    .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT)
                                    .setStartDelay(10L + itemIndex * 35L)
                                    .setDuration(400L)
                                    .setUpdateListener(a -> invalidate())
                                    .withEndAction(this::invalidate);
                            anim.start();
                        });
                    } else {
                        child.setAlpha(child.isEnabled() ? 1f : 0.5f);
                        child.setTranslationY(0);
                        invalidate();
                    }
                }
            };
            if (noBacking) {
                linearLayout.setClipChildren(false);
                linearLayout.setClipToPadding(false);
            }
            linearLayout.setOrientation(LinearLayout.VERTICAL);
            if (scrollView != null) {
                scrollView.addView(linearLayout, new ScrollView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            } else if (swipeBackLayout != null) {
                swipeBackLayout.addView(linearLayout, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, shownFromBottom ? Gravity.BOTTOM : Gravity.TOP));
            } else {
                addView(linearLayout, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
            }
        }

        public boolean usesMenuTiles() { return md3Menus; }

        public boolean hasSeparateTiles() {
            return noBacking;
        }

        @Nullable
        public PopupSwipeBackLayout getSwipeBack() {
            return swipeBackLayout;
        }

        public int addViewToSwipeBack(View v) {
            View page = !(v instanceof ActionBarPopupWindowLayout) && md3Menus
                    ? app.heartgram.tiles.ChatTiles.wrapSwipeBackPage(v, resourcesProvider, noBacking)
                    : v;
            swipeBackLayout.addView(page, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, shownFromBottom ? Gravity.BOTTOM : Gravity.TOP));
            applyItemsOverrides(page);
            return swipeBackLayout.getChildCount() - 1;
        }

        public void setGlassBackgroundFactory(@Nullable BlurredBackgroundDrawableViewFactory factory) {
            glassBackgroundFactory = factory;
        }

        @Nullable
        public BlurredBackgroundDrawableViewFactory getGlassBackgroundFactory() {
            return glassBackgroundFactory;
        }

        public void setCascadeEnabled(boolean value) {
            cascadeEnabled = value;
        }

        public void setFitItems(boolean value) {
            fitItems = value;
        }

        public void setShownFromBottom(boolean value) {
            shownFromBottom = value;
        }

        public void setDispatchKeyEventListener(OnDispatchKeyEventListener listener) {
            mOnDispatchKeyEventListener = listener;
        }

        public int getBackgroundColor() {
            return backgroundColor;
        }

        public void setBackgroundColor(int color) {
            if (backgroundColor != color && backgroundDrawable != null) {
                backgroundDrawable.setColorFilter(new PorterDuffColorFilter(backgroundColor = color, PorterDuff.Mode.MULTIPLY));
            }
        }

        @Keep
        public void setBackAlpha(int value) {
            if (backAlpha != value) {
                invalidate();
            }
            backAlpha = value;
        }

        @Keep
        public int getBackAlpha() {
            return backAlpha;
        }

        @Keep
        public void setBackScaleX(float value) {
            if (backScaleX != value) {
                backScaleX = value;
                invalidate();
                if (onSizeChangedListener != null) {
                    onSizeChangedListener.onSizeChanged();
                }
            }
        }

        @Keep
        public void setBackScaleY(float value) {
            if (backScaleY != value) {
                backScaleY = value;
                if (animationEnabled && updateAnimation) {
                    int height = getMeasuredHeight() - dp(16);
                    if (shownFromBottom) {
                        for (int a = lastStartedChild; a >= 0; a--) {
                            View child = getItemAt(a);
                            if (child == null || child.getVisibility() != VISIBLE || child instanceof GapView) {
                                continue;
                            }
                            Integer position = positions.get(child);
                            if (position != null && height - (position * dp(48) + dp(32)) > value * height) {
                                break;
                            }
                            lastStartedChild = a - 1;
                            startChildAnimation(child);
                        }
                    } else {
                        int count = getItemsCount();
                        int h = 0;
                        for (int a = 0; a < count; a++) {
                            View child = getItemAt(a);
                            if (child.getVisibility() != VISIBLE) {
                                continue;
                            }
                            h += child.getMeasuredHeight();
                            if (a < lastStartedChild) {
                                continue;
                            }
                            Integer position = positions.get(child);
                            if (position != null && h - dp(24) > value * height) {
                                break;
                            }
                            lastStartedChild = a + 1;
                            startChildAnimation(child);
                        }
                    }
                }
                invalidate();
                if (onSizeChangedListener != null) {
                    onSizeChangedListener.onSizeChanged();
                }
            }
        }

        @Override
        public void setBackground(Drawable background) {
            if (background != null && noBacking) {
                super.setBackground(null);
                return;
            }
            super.setBackground(background);
            if (background != null && md3Menus && !noBacking) {
                setPadding(
                        Math.max(getPaddingLeft(), dp(8)),
                        Math.max(getPaddingTop(), dp(8)),
                        Math.max(getPaddingRight(), dp(8)),
                        Math.max(getPaddingBottom(), dp(8))
                );
            }
        }

        @Override
        public void setBackgroundDrawable(Drawable drawable) {
            backgroundColor = Color.WHITE;
            backgroundDrawable = drawable;
            if (backgroundDrawable != null) {
                backgroundDrawable.getPadding(bgPaddings);
            } else {
                bgPaddings.setEmpty();
            }
        }

        private void startChildAnimation(View child) {
            if (animationEnabled) {
                ValueAnimator alphaAnim = ObjectAnimator.ofFloat(child, View.ALPHA, 0f, child.isEnabled() ? 1f : 0.5f);
                alphaAnim.addUpdateListener(a -> linearLayout.invalidate());
                AnimatorSet animatorSet = new AnimatorSet();
                animatorSet.playTogether(
                        alphaAnim,
                        ObjectAnimator.ofFloat(child, View.TRANSLATION_Y, dp(shownFromBottom ? 6 : -6), 0));
                animatorSet.setDuration(180);
                animatorSet.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        itemAnimators.remove(animatorSet);
                        linearLayout.invalidate();

                        if (child instanceof ActionBarMenuSubItem) {
                            ((ActionBarMenuSubItem) child).onItemShown();
                        }
                    }
                });
                animatorSet.setInterpolator(decelerateInterpolator);
                animatorSet.start();
                if (itemAnimators == null) {
                    itemAnimators = new ArrayList<>();
                }
                itemAnimators.add(animatorSet);
            }
        }

        public void setAnimationEnabled(boolean value) {
            animationEnabled = value;
        }

        @Override
        public void addView(View child) {
            linearLayout.addView(child);
        }

        public void addView(View child, LinearLayout.LayoutParams layoutParams) {
            linearLayout.addView(child, layoutParams);
        }

        public int getViewsCount() {
            return linearLayout.getChildCount();
        }

        public int precalculateHeight() {
            int MOST_SPEC = View.MeasureSpec.makeMeasureSpec(dp(1000), View.MeasureSpec.AT_MOST);
            linearLayout.measure(MOST_SPEC, MOST_SPEC);
            return linearLayout.getMeasuredHeight();
        }

        public void addSectionBreak() {
            sectionBreak = new android.widget.Space(getContext());
            linearLayout.addView(sectionBreak, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 8));
        }

        public void removeInnerViews() {
            sectionBreak = null;
            linearLayout.removeAllViews();
        }

        public float getBackScaleX() {
            return backScaleX;
        }

        public float getBackScaleY() {
            return backScaleY;
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            if (mOnDispatchKeyEventListener != null) {
                mOnDispatchKeyEventListener.onDispatchKeyEvent(event);
            }
            return super.dispatchKeyEvent(event);
        }

        Path path;

        // A grouped chat menu has its own motion. The reaction strip, dimmed chat and
        // submenu pages are not part of this transform. Keep the two original glass surfaces.
        public boolean prepareMessageGroupMotion() {
            if (sectionBreak == null || gapStartY != -1000000) return false;
            int bar = linearLayout.indexOfChild(sectionBreak) + 1;
            if (bar <= 0 || bar >= linearLayout.getChildCount()) return false;
            int leadRows = 0;
            for (int i = 0; i < bar - 1; i++) {
                View row = linearLayout.getChildAt(i);
                if (!(row instanceof ActionBarMenuSubItem)) continue;
                // addView primes the independent posted cascade before we know the final groups.
                row.setAlpha(row.isEnabled() ? 1f : 0.5f);
                row.setTranslationY(0f);
                if (row.getVisibility() == VISIBLE && leadRows++ < 2) messageGroupLeadRow = row;
            }
            messageGroupMotion = true;
            messageGroupClosing = false;
            setMessageGroupProgress(0f);
            return true;
        }

        private void setMessageGroupProgress(float p) {
            messageGroupProgress = p;
            // Back contracts exactly the content already on screen, even during a partial open.
            if (!messageGroupClosing) {
                messageGroupReveal = p;
                updateRevealedRowInk(p);
            }
            invalidate();
        }

        // Leading labels are legible from the first visible surface. Each later label gains
        // contrast across its own remaining reveal distance, not on another delayed clock.
        private void updateRevealedRowInk(float p) {
            if (messageGroupLeadRow == null) return;
            final int first = linearLayout.indexOfChild(messageGroupLeadRow) + 1;
            final int endRow = linearLayout.indexOfChild(sectionBreak);
            if (first <= 0 || first >= endRow) return;

            final boolean complete = p >= 1f || (swipeBackLayout != null && swipeBackLayout.transitionProgress != 0f);
            int end = getVisibleHeight();
            messageGroupRowBounds.set(0, end, 0, end);
            offsetRectIntoDescendantCoords(linearLayout, messageGroupRowBounds);
            end = messageGroupRowBounds.bottom;
            int lead = messageGroupLeadRow.getBottom();
            float edge = lead + (end - lead) * p;
            for (int i = first; i < endRow; i++) {
                View row = linearLayout.getChildAt(i);
                if (!(row instanceof ActionBarMenuSubItem)) continue;
                float ink = complete ? 1f : Math.max(0f, Math.min(1f,
                        (edge - row.getTop()) / Math.max(1, end - row.getTop())));
                float alpha = ink * (row.isEnabled() ? 1f : 0.5f);
                if (row.getAlpha() != alpha) row.setAlpha(alpha);
            }
        }

        private int messageGroupRevealBottom(boolean split) {
            if (!split || !messageGroupMotion || messageGroupLeadRow == null || messageGroupReveal >= 1f) {
                return Integer.MAX_VALUE;
            }
            final int height = getVisibleHeight();
            messageGroupLeadRow.getDrawingRect(messageGroupRowBounds);
            offsetDescendantRectToMyCoords(messageGroupLeadRow, messageGroupRowBounds);
            int start = Math.max(0, Math.min(height, messageGroupRowBounds.bottom));
            return start + Math.round((height - start) * messageGroupReveal);
        }

        private ValueAnimator messageGroupAnimation(float target) {
            // Keep the already revealed row brightness while the group contracts and fades.
            messageGroupClosing = target == 0f;
            ValueAnimator a = ValueAnimator.ofFloat(messageGroupProgress, target);
            a.addUpdateListener(v -> setMessageGroupProgress((float) v.getAnimatedValue()));
            return a;
        }

        public void startMessageGroupMotion() {
            messageGroupEnter = messageGroupAnimation(1f);
            messageGroupEnter.setDuration(270L);
            messageGroupEnter.setInterpolator(CubicBezierInterpolator.EASE_OUT);
            messageGroupEnter.start();
        }

        private void stopMessageGroupEnter() {
            if (messageGroupEnter != null) {
                messageGroupEnter.cancel();
                messageGroupEnter = null;
            }
        }

        private int getSwipeBackScaledLeft(int scaledWidth) {
            if (swipeBackLayout != null && swipeBackLayout.stickToRight) {
                return getMeasuredWidth() - scaledWidth;
            } else if (swipeBackLayout != null && swipeBackLayout.stickToCenterHorizontal) {
                return (getMeasuredWidth() - scaledWidth) / 2;
            }
            return 0;
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            if (swipeBackGravityRight) {
                setTranslationX(getMeasuredWidth() * (1f - backScaleX));
                if (topView != null) {
                    topView.setTranslationX(getMeasuredWidth() * (1f - backScaleX));
                    topView.setAlpha(1f - swipeBackLayout.transitionProgress);
                    float h = topView.getMeasuredHeight() - dp(16);
                    float yOffset = -h * swipeBackLayout.transitionProgress;
                    topView.setTranslationY(yOffset);
                    setTranslationY(yOffset);
                }
            }
            if (swipeBackGravityBottom) {
                setTranslationY(getMeasuredHeight() * (1f - backScaleY));
            }
            final boolean split = backgroundDrawable != null && sectionBreak != null && gapStartY == -1000000
                    && (swipeBackLayout == null || swipeBackLayout.transitionProgress == 0)
                    && sectionBreak.getHeight() > 0;
            if (split && messageGroupMotion) {
                // Both the text and the two plates share one stationary upper corner.
                // Draw the existing split even on the first frame; never resize actual rows.
                float p = messageGroupProgress;
                if (p <= 0f) return;
                if (p < 1f) {
                    int alpha = Math.min(255, Math.round(255f * p * 3f));
                    int save = alpha == 255 ? canvas.save() :
                            canvas.saveLayerAlpha(0f, 0f, getWidth(), getHeight(), alpha);
                    int width = (int) (getMeasuredWidth() * backScaleX);
                    int left = getSwipeBackScaledLeft(width);
                    canvas.scale(0.44f + 0.56f * p, 0.40f + 0.60f * p,
                            org.telegram.messenger.LocaleController.isRTL ? left : left + width, 0f);
                    drawPopupContents(canvas, true, 1f);
                    canvas.restoreToCount(save);
                    return;
                }
                drawPopupContents(canvas, true, 1f);
                return;
            }
            if (split && reactionsEnterProgress != 1f) {
                // Keep the two final shapes for EVERY frame. Scale/fade both surfaces and their
                // children around one anchor, rather than building one long panel then cutting it.
                final float t = Math.max(0f, Math.min(1f, reactionsEnterProgress));
                if (t <= 0f) return;
                if (t < 1f) {
                    int save = canvas.saveLayerAlpha(0f, 0f, getWidth(), getHeight(), Math.round(255 * t));
                    float scale = 0.5f + 0.5f * t;
                    int width = (int) (getMeasuredWidth() * backScaleX);
                    canvas.scale(scale, scale, getSwipeBackScaledLeft(width) + width, 0);
                    drawPopupContents(canvas, true, 1f);
                    canvas.restoreToCount(save);
                    return;
                }
            }
            drawPopupContents(canvas, split, split ? 1f : reactionsEnterProgress);
        }

        private void drawPopupContents(Canvas canvas, boolean split, float reactionsEnterProgress) {
            final int revealBottom = messageGroupRevealBottom(split);
            if (backgroundDrawable != null) {
                int gapStartY = split ? sectionBreak.getTop() : this.gapStartY;
                int start = gapStartY - (scrollView == null ? 0 : scrollView.getScrollY());
                int end = (split ? sectionBreak.getBottom() : gapEndY) - (scrollView == null ? 0 : scrollView.getScrollY());
                boolean hasGap = false;
                for (int i = 0; i < linearLayout.getChildCount(); i++) {
                    if (linearLayout.getChildAt(i) instanceof GapView && linearLayout.getChildAt(i).getVisibility() == View.VISIBLE) {
                        hasGap = true;
                        break;
                    }
                }
                if (hasGap && gapStartY == -1000000 && md3Menus) {
                    // у MD3-меню группы разделены просто зазором, без полосы-разделителя
                    hasGap = false;
                }
                for (int a = 0; a < 2; a++) {
                    if (a == 1 && start < -dp(16)) {
                        break;
                    }
                    int saveCount = canvas.getSaveCount();
                    boolean applyAlpha = true;
                    if (hasGap && backAlpha != 255) {
                        canvas.saveLayerAlpha(0, bgPaddings.top, getMeasuredWidth(), getMeasuredHeight(), backAlpha, Canvas.ALL_SAVE_FLAG);
                        applyAlpha = false;
                    }  else if (gapStartY != -1000000) {
                        canvas.save();
                        canvas.clipRect(0, bgPaddings.top, getMeasuredWidth(), getMeasuredHeight());
                    }
                    backgroundDrawable.setAlpha(applyAlpha ? backAlpha : 255);
                    if (shownFromBottom) {
                        final int height = getMeasuredHeight();
                        int scaledWidth = (int) (getMeasuredWidth() * backScaleX);
                        int left = getSwipeBackScaledLeft(scaledWidth);
                        AndroidUtilities.rectTmp2.set(left, (int) (height * (1.0f - backScaleY)), left + scaledWidth, height);
                    } else {
                        if (start > -dp(16)) {
                            int h = Math.min(getVisibleHeight(), revealBottom);
                            if (a == 0) {
                                int scaledWidth = (int) (getMeasuredWidth() * backScaleX);
                                int left = getSwipeBackScaledLeft(scaledWidth);
                                AndroidUtilities.rectTmp2.set(left, (scrollView == null ? 0 : -scrollView.getScrollY()) + (gapStartY != -1000000 ? dp(1) : 0), left + scaledWidth, (gapStartY != -1000000 ? Math.min(h, start + dp(16)) : h) - subtractBackgroundHeight);
                            } else {
                                if (h < end) {
                                    if (gapStartY != -1000000) {
                                        canvas.restore();
                                    }
                                    continue;
                                }
                                int scaledWidth = (int) (getMeasuredWidth() * backScaleX);
                                int left = getSwipeBackScaledLeft(scaledWidth);
                                AndroidUtilities.rectTmp2.set(left, end, left + scaledWidth, h - subtractBackgroundHeight);
                            }
                        } else {
                            int scaledWidth = (int) (getMeasuredWidth() * backScaleX);
                            int left = getSwipeBackScaledLeft(scaledWidth);
                            AndroidUtilities.rectTmp2.set(left, (gapStartY < 0 ? 0 : -dp(16)), left + scaledWidth, (int) (getMeasuredHeight() * backScaleY) - subtractBackgroundHeight);
                        }
                    }
                    if (reactionsEnterProgress != 1f) {
                        if (rect == null) {
                            rect = new Rect();
                        }
                        rect.set(AndroidUtilities.rectTmp2.right, AndroidUtilities.rectTmp2.top, AndroidUtilities.rectTmp2.right, AndroidUtilities.rectTmp2.top);
                        AndroidUtilities.lerp(rect, AndroidUtilities.rectTmp2, reactionsEnterProgress, AndroidUtilities.rectTmp2);
                    }
                    backgroundDrawable.setBounds(AndroidUtilities.rectTmp2);
                    backgroundDrawable.draw(canvas);
                    if (clipChildren) {
                        AndroidUtilities.rectTmp2.left += bgPaddings.left;
                        AndroidUtilities.rectTmp2.top += bgPaddings.top;
                        AndroidUtilities.rectTmp2.right -= bgPaddings.right;
                        AndroidUtilities.rectTmp2.bottom -= bgPaddings.bottom;
                        canvas.clipRect(AndroidUtilities.rectTmp2);
                    }
                    if (hasGap) {
                        canvas.save();
                        AndroidUtilities.rectTmp.set(backgroundDrawable.getBounds());
                        AndroidUtilities.rectTmp.inset(dp(8), dp(8));
                        if (path == null) {
                            path = new Path();
                        } else {
                            path.rewind();
                        }
                        path.addRoundRect(AndroidUtilities.rectTmp, dp(12), dp(12), Path.Direction.CW);
                        canvas.clipPath(path);
                        for (int i = 0; i < linearLayout.getChildCount(); i++) {
                            if (linearLayout.getChildAt(i) instanceof GapView && linearLayout.getChildAt(i).getVisibility() == View.VISIBLE) {
                                canvas.save();
                                float x = 0, y = 0;
                                GapView child = (GapView) linearLayout.getChildAt(i);
                                View view = child;
                                while (view != this) {
                                    x += view.getX();
                                    y += view.getY();
                                    view = (View) view.getParent();
                                    if (view == null) {
                                        break;
                                    }
                                }
                                canvas.translate(x, y * (scrollView == null ? 1f : scrollView.getScaleY()) - (scrollView == null ? 0 : scrollView.getScrollY()));
                                child.draw(canvas);
                                canvas.restore();
                            }
                        }
                        canvas.restore();
                    }
                    canvas.restoreToCount(saveCount);
                }
            }
            if (backgroundDrawable != null && reactionsEnterProgress != 1f) {
                canvas.saveLayerAlpha((float) AndroidUtilities.rectTmp2.left, (float) AndroidUtilities.rectTmp2.top, AndroidUtilities.rectTmp2.right, AndroidUtilities.rectTmp2.bottom, (int) (255 * reactionsEnterProgress), Canvas.ALL_SAVE_FLAG);
                float scale = 0.5f + reactionsEnterProgress * 0.5f;
                canvas.scale(scale, scale, AndroidUtilities.rectTmp2.right, AndroidUtilities.rectTmp2.top);
                super.dispatchDraw(canvas);
                canvas.restore();
            } else if (revealBottom != Integer.MAX_VALUE) {
                int save = canvas.save();
                canvas.clipRect(0, 0, getWidth(), revealBottom);
                super.dispatchDraw(canvas);
                canvas.restoreToCount(save);
            } else {
                super.dispatchDraw(canvas);
            }
        }

        public Drawable getBackgroundDrawable() {
            return backgroundDrawable;
        }

        public int getItemsCount() {
            return linearLayout.getChildCount();
        }

        /**
         * The rows of a glass menu go to the top and bottom edges of its shape with an inset there: the first and last
         * rows grow by it (padded by it, their content stays), so their ripples reach the edges; an edge that is not a
         * row is padded instead. The same on the nested pages; 0 takes it off.
         */
        public void setEdgeRowsInset(int inset) {
            View first = null, last = null;
            for (int a = 0, N = linearLayout.getChildCount(); a < N; a++) {
                final View child = linearLayout.getChildAt(a);
                if (child instanceof ActionBarMenuSubItem) {
                    ((ActionBarMenuSubItem) child).setEdgeInsets(0, 0);
                }
                if (child.getVisibility() != GONE) {
                    if (first == null) {
                        first = child;
                    }
                    last = child;
                }
            }
            int paddingTop = 0, paddingBottom = 0;
            if (inset > 0 && first != null) {
                final int top = first instanceof ActionBarMenuSubItem ? inset : 0;
                final int bottom = last instanceof ActionBarMenuSubItem ? inset : 0;
                paddingTop = inset - top;
                paddingBottom = inset - bottom;
                if (first == last) {
                    if (top > 0 || bottom > 0) {
                        ((ActionBarMenuSubItem) first).setEdgeInsets(top, bottom);
                    }
                } else {
                    if (top > 0) {
                        ((ActionBarMenuSubItem) first).setEdgeInsets(top, 0);
                    }
                    if (bottom > 0) {
                        ((ActionBarMenuSubItem) last).setEdgeInsets(0, bottom);
                    }
                }
            }
            linearLayout.setPadding(linearLayout.getPaddingLeft(), paddingTop, linearLayout.getPaddingRight(), paddingBottom);
            if (swipeBackLayout != null) {
                for (int i = 1; i < swipeBackLayout.getChildCount(); i++) {
                    if (swipeBackLayout.getChildAt(i) instanceof ActionBarPopupWindowLayout) {
                        ((ActionBarPopupWindowLayout) swipeBackLayout.getChildAt(i)).setEdgeRowsInset(inset);
                    }
                }
            }
        }

        public View getItemAt(int index) {
            return linearLayout.getChildAt(index);
        }

        public void scrollToTop() {
            if (scrollView != null) {
                scrollView.scrollTo(0, 0);
            }
        }

        public void setupRadialSelectors(int color) {
            int count = linearLayout.getChildCount();
            for (int a = 0; a < count; a++) {
                View child = linearLayout.getChildAt(a);
                child.setBackground(Theme.createRadSelectorDrawable(color, a == 0 ? 6 : 0, a == count - 1 ? 6 : 0));
            }
        }

        private int itemsSelectorRadOverride = -1, itemsSelectorPaddingOverride = -1, itemsExtraHeightOverride;

        public void setItemsSelectorOverride(int selectorRad, int basePadding, int extraHeight) {
            itemsSelectorRadOverride = selectorRad;
            itemsSelectorPaddingOverride = basePadding;
            itemsExtraHeightOverride = extraHeight;
            applyItemsSelectorOverride(this);
        }

        private Integer gapColorOverride;

        public void setGapColorOverride(Integer color) {
            gapColorOverride = color;
            if (color != null) {
                applyGapColorOverride(this);
            }
        }

        private void applyItemsOverrides(View view) {
            if (itemsSelectorRadOverride >= 0) {
                applyItemsSelectorOverride(view);
            }
            if (gapColorOverride != null) {
                applyGapColorOverride(view);
            }
        }

        private void applyGapColorOverride(View view) {
            if (view instanceof GapView) {
                ((GapView) view).setColor(gapColorOverride);
            } else if (view instanceof ViewGroup && !(view instanceof ActionBarMenuSubItem)) {
                final ViewGroup group = (ViewGroup) view;
                for (int a = 0, count = group.getChildCount(); a < count; a++) {
                    applyGapColorOverride(group.getChildAt(a));
                }
            }
        }

        private void applyItemsSelectorOverride(View view) {
            if (view instanceof ActionBarMenuSubItem) {
                ((ActionBarMenuSubItem) view).setSelectorOverride(itemsSelectorRadOverride, itemsSelectorPaddingOverride, itemsExtraHeightOverride);
            } else if (view instanceof ViewGroup) {
                final ViewGroup group = (ViewGroup) view;
                for (int a = 0, count = group.getChildCount(); a < count; a++) {
                    applyItemsSelectorOverride(group.getChildAt(a));
                }
            }
        }

        public void updateRadialSelectors() {
            int count = linearLayout.getChildCount();
            View firstVisible = null;
            View lastVisible = null;
            for (int a = 0; a < count; a++) {
                View child = linearLayout.getChildAt(a);
                if (child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                if (firstVisible == null) {
                    firstVisible = child;
                }
                lastVisible = child;
            }

            boolean prevGap = false;
            for (int a = 0; a < count; a++) {
                View child = linearLayout.getChildAt(a);
                if (child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                Object tag = child.getTag(R.id.object_tag);
                if (child instanceof ActionBarMenuSubItem) {
                    ((ActionBarMenuSubItem) child).updateSelectorBackground(child == firstVisible || prevGap, child == lastVisible);
                }
                if (tag != null) {
                    prevGap = true;
                } else {
                    prevGap = false;
                }
            }
        }

        protected int getThemedColor(int key) {
            return Theme.getColor(key, resourcesProvider);
        }

        public void setOnSizeChangedListener(ActionBarPopupWindow.onSizeChangedListener onSizeChangedListener) {
            this.onSizeChangedListener = onSizeChangedListener;
        }

        public int getVisibleHeight() {
            return (int) (getMeasuredHeight() * backScaleY);
        }

        public void setTopView(View topView) {
            this.topView = topView;
        }

        public void setSwipeBackForegroundColor(int color) {
            getSwipeBack().setForegroundColor(color);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            if (swipeBackLayout != null) {
                swipeBackLayout.invalidateTransforms(!startAnimationPending);
            }
        }

        public void setParentWindow(ActionBarPopupWindow popupWindow) {
            window = popupWindow;
        }

        @Override
        protected void onDetachedFromWindow() {
            stopMessageGroupEnter();
            super.onDetachedFromWindow();
        }

        public void setReactionsTransitionProgress(float transitionEnterProgress) {
            this.reactionsEnterProgress = transitionEnterProgress;
            invalidate();
        }
    }

    public ActionBarPopupWindow() {
        super();
        init();
    }

    public ActionBarPopupWindow(Context context) {
        super(context);
        init();
    }

    public ActionBarPopupWindow(int width, int height) {
        super(width, height);
        init();
    }

    public ActionBarPopupWindow(View contentView) {
        super(contentView);
        init();
    }

    public ActionBarPopupWindow(View contentView, int width, int height, boolean focusable) {
        super(contentView, width, height, focusable);
        init();
    }

    public ActionBarPopupWindow(View contentView, int width, int height) {
        super(contentView, width, height);
        init();
    }

    public void setAnimationEnabled(boolean value) {
        animationEnabled = value;
    }

    // [NEWS-PREVIEW] kept, so another interceptor can run before it (PopupWindow has no getter)
    private View.OnTouchListener touchInterceptor;

    @Override
    public void setTouchInterceptor(View.OnTouchListener l) {
        touchInterceptor = l;
        super.setTouchInterceptor(l);
    }

    public View.OnTouchListener getTouchInterceptor() {
        return touchInterceptor;
    }

    @SuppressWarnings("PrivateAPI")
    public void setLayoutInScreen(boolean value) {
        try {
            if (layoutInScreenMethod == null) {
                layoutInScreenMethod = PopupWindow.class.getDeclaredMethod("setLayoutInScreenEnabled", boolean.class);
                layoutInScreenMethod.setAccessible(true);
            }
            layoutInScreenMethod.invoke(this, true);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private void init() {
        View contentView = getContentView();
        if (contentView instanceof ActionBarPopupWindowLayout && ((ActionBarPopupWindowLayout) contentView).getSwipeBack() != null) {
            setTouchInterceptor((v, e) -> {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    Drawable backgroundDrawable = ((ActionBarPopupWindowLayout) contentView).getBackgroundDrawable();
                    if (backgroundDrawable != null && !backgroundDrawable.getBounds().isEmpty()) {
                        AndroidUtilities.rectTmp.set(backgroundDrawable.getBounds());
                    } else {
                        AndroidUtilities.rectTmp.set(0, 0, contentView.getWidth(), contentView.getHeight());
                    }
                    AndroidUtilities.rectTmp.offset(contentView.getX(), contentView.getY());
                    if (!AndroidUtilities.rectTmp.contains(e.getX(), e.getY())) {
                        dismiss();
                        return true;
                    }
                }
                return false;
            });
        }
        if (superListenerField != null) {
            try {
                mSuperScrollListener = (ViewTreeObserver.OnScrollChangedListener) superListenerField.get(this);
                superListenerField.set(this, NOP);
            } catch (Exception e) {
                mSuperScrollListener = null;
            }
        }
    }

    public void setDismissAnimationDuration(int value) {
        dismissAnimationDuration = value;
    }

    private void unregisterListener() {
        if (mSuperScrollListener != null && mViewTreeObserver != null) {
            if (mViewTreeObserver.isAlive()) {
                mViewTreeObserver.removeOnScrollChangedListener(mSuperScrollListener);
            }
            mViewTreeObserver = null;
        }
    }

    private void registerListener(View anchor) {
        if (mSuperScrollListener != null) {
            ViewTreeObserver vto = (anchor.getWindowToken() != null) ? anchor.getViewTreeObserver() : null;
            if (vto != mViewTreeObserver) {
                if (mViewTreeObserver != null && mViewTreeObserver.isAlive()) {
                    mViewTreeObserver.removeOnScrollChangedListener(mSuperScrollListener);
                }
                if ((mViewTreeObserver = vto) != null) {
                    vto.addOnScrollChangedListener(mSuperScrollListener);
                }
            }
        }
    }

    public void dimBehind() {
        dimBehind(0.2f);
    }

    public void dimBehind(float amount) {
        View container = getContentView().getRootView();
        Context context = getContentView().getContext();
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) container.getLayoutParams();
        p.flags |= WindowManager.LayoutParams.FLAG_DIM_BEHIND;
        p.dimAmount = amount;
        wm.updateViewLayout(container, p);
    }

    public void setFocusableFlag(boolean enable) {
        View container = getContentView().getRootView();
        Context context = getContentView().getContext();
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) container.getLayoutParams();

        if (p != null) {
            if (enable) {
                p.flags |= WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
            } else {
                p.flags &= ~WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
            }
            wm.updateViewLayout(container, p);
        }
    }

    private void dismissDim() {
        View container = getContentView().getRootView();
        Context context = getContentView().getContext();
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);

        if (container.getLayoutParams() == null || !(container.getLayoutParams() instanceof WindowManager.LayoutParams)) {
            return;
        }
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) container.getLayoutParams();
        try {
            if ((p.flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0) {
                p.flags &= ~WindowManager.LayoutParams.FLAG_DIM_BEHIND;
                p.dimAmount = 0.0f;
                wm.updateViewLayout(container, p);
            }
        } catch (Exception e) {

        }
    }

    @Override
    public void showAsDropDown(View anchor, int xoff, int yoff) {
        try {
            super.showAsDropDown(anchor, xoff, yoff);
            registerListener(anchor);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static AnimatorSet createNoBackingAnimation(ActionBarPopupWindowLayout content) {
        content.setTranslationY(0);
        content.setPivotX(content.getMeasuredWidth());
        content.setPivotY(content.shownFromBottom ? content.getMeasuredHeight() : 0);
        content.setAlpha(1f);
        ArrayList<Animator> transitions = new ArrayList<>();
        ObjectAnimator scaleX = ObjectAnimator.ofFloat(content, View.SCALE_X, 0.96f, 1f);
        ObjectAnimator scaleY = ObjectAnimator.ofFloat(content, View.SCALE_Y, 0.96f, 1f);
        scaleX.setDuration(190);
        scaleY.setDuration(190);
        transitions.add(scaleX);
        transitions.add(scaleY);
        int row = 0;
        int count = content.getItemsCount();
        for (int i = 0; i < count; i++) {
            View child = content.getItemAt(content.shownFromBottom ? count - 1 - i : i);
            if (child.getVisibility() != View.VISIBLE || child instanceof GapView) continue;
            child.setAlpha(0f);
            child.setTranslationY(dp(content.shownFromBottom ? 4 : -4));
            ObjectAnimator appear = ObjectAnimator.ofFloat(child, View.ALPHA, child.isEnabled() ? 1f : 0.5f);
            ObjectAnimator slide = ObjectAnimator.ofFloat(child, View.TRANSLATION_Y, 0f);
            long delay = Math.min(row++, 8) * 9L;
            appear.setStartDelay(delay);
            slide.setStartDelay(delay);
            appear.setDuration(150);
            appear.addUpdateListener(animator -> content.linearLayout.invalidate());
            slide.setDuration(150);
            transitions.add(appear);
            transitions.add(slide);
        }
        if (row == 0) {
            transitions.add(ObjectAnimator.ofFloat(content, View.ALPHA, 0f, 1f).setDuration(190));
        }
        AnimatorSet animation = new AnimatorSet();
        animation.playTogether(transitions);
        animation.setInterpolator(CubicBezierInterpolator.EASE_OUT);
        return animation;
    }

    public static AnimatorSet startAnimation(ActionBarPopupWindowLayout content) {
        if (content.noBacking) {
            AnimatorSet animation = createNoBackingAnimation(content);
            animation.start();
            return animation;
        }
        content.startAnimationPending = true;
        content.setTranslationY(0);
        content.setAlpha(1.0f);
        content.setPivotX(content.getMeasuredWidth());
        content.setPivotY(0);
        final int count = content.getItemsCount();
        content.positions.clear();
        int visibleCount = 0;
        for (int a = 0; a < count; a++) {
            View child = content.getItemAt(a);
            if (child instanceof GapView) {
                continue;
            }
            child.setAlpha(0.0f);
            if (child.getVisibility() != View.VISIBLE) {
                continue;
            }
            content.positions.put(child, visibleCount);
            visibleCount++;
        }
        if (content.shownFromBottom) {
            content.lastStartedChild = count - 1;
        } else {
            content.lastStartedChild = 0;
        }
        float finalScaleY = 1f;
        if (content.getSwipeBack() != null) {
            content.getSwipeBack().invalidateTransforms();
            finalScaleY = content.backScaleY;
        }
        AnimatorSet windowAnimatorSet = new AnimatorSet();
        ValueAnimator childtranslations = ValueAnimator.ofFloat(0, 1);
        childtranslations.addUpdateListener(anm -> {
            final int count2 = content.getItemsCount();
            final float t = (float) anm.getAnimatedValue();
            for (int a = 0; a < count2; a++) {
                View child = content.getItemAt(a);
                if (child instanceof GapView) {
                    continue;
                }
                float at = AndroidUtilities.cascade(t, content.shownFromBottom ? count2 - 1 - a : a, count2, 4);
                child.setTranslationY((1f - at) * dp(-6));
                child.setAlpha(at * (child.isEnabled() ? 1f : 0.5f));
            }
            content.linearLayout.invalidate();
        });
        content.updateAnimation = false;
        content.clipChildren = true;
        windowAnimatorSet.playTogether(
                ObjectAnimator.ofFloat(content, "backScaleY", 0.0f, finalScaleY),
                ObjectAnimator.ofInt(content, "backAlpha", 0, 255),
                childtranslations
        );
        windowAnimatorSet.setDuration(150 + 16 * visibleCount);
        windowAnimatorSet.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                content.startAnimationPending = false;
                int count = content.getItemsCount();
                for (int a = 0; a < count; a++) {
                    View child = content.getItemAt(a);
                    if (child instanceof GapView) {
                        continue;
                    }
                    child.setTranslationY(0);
                    child.setAlpha(child.isEnabled() ? 1f : 0.5f);
                }
                content.linearLayout.invalidate();
            }
        });
        windowAnimatorSet.start();
        return windowAnimatorSet;
    }

    public void startAnimation() {
        startAnimation(false);
    }

    public void startAnimation(boolean fromStickersAlert) {
        if (animationEnabled) {
            if (windowAnimatorSet != null) {
                return;
            }

            ViewGroup viewGroup = (ViewGroup) getContentView();
            ActionBarPopupWindowLayout content = null;
            if (viewGroup instanceof ActionBarPopupWindowLayout) {
                content = (ActionBarPopupWindowLayout) viewGroup;
                content.startAnimationPending = true;
            } else {
                for (int i = 0; i < viewGroup.getChildCount(); i++) {
                    if (viewGroup.getChildAt(i) instanceof ActionBarPopupWindowLayout) {
                        content = (ActionBarPopupWindowLayout) viewGroup.getChildAt(i);
                        content.startAnimationPending = true;
                    }
                }
            }
            if (content == null) {
                return;
            }
            if (content.noBacking) {
                final ActionBarPopupWindowLayout layout = content;
                windowAnimatorSet = createNoBackingAnimation(layout);
                windowAnimatorSet.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        windowAnimatorSet = null;
                        layout.startAnimationPending = false;
                    }
                });
                windowAnimatorSet.start();
                return;
            }
            content.setTranslationY(0);
            content.setAlpha(1.0f);
            content.setPivotX(content.getMeasuredWidth());
            content.setPivotY(0);
            int count = content.getItemsCount();
            if (count > 100) {
                int height = AndroidUtilities.displayMetrics.heightPixels;
                int item = content.getItemAt(0).getMeasuredHeight();
                if (item > 0) {
                    int maxItems = height / item;
                    if (count > maxItems) {
                        count = maxItems;
                    }
                }
            }
            content.positions.clear();
            int visibleCount = 0;
            for (int a = 0; a < count; a++) {
                View child = content.getItemAt(a);
                child.setAlpha(0.0f);
                if (child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                content.positions.put(child, visibleCount);
                visibleCount++;
            }
            if (content.shownFromBottom) {
                content.lastStartedChild = count - 1;
            } else {
                content.lastStartedChild = 0;
            }
            float finalScaleY = 1f;
            if (content.getSwipeBack() != null) {
                content.getSwipeBack().invalidateTransforms();
                if (!fromStickersAlert) {
                    finalScaleY = content.backScaleY;
                }
            }
            windowAnimatorSet = new AnimatorSet();
            windowAnimatorSet.playTogether(
                    ObjectAnimator.ofFloat(content, "backScaleY", 0.0f, finalScaleY),
                    ObjectAnimator.ofInt(content, "backAlpha", 0, 255));
            windowAnimatorSet.setDuration(150 + 16 * visibleCount);
            windowAnimatorSet.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    windowAnimatorSet = null;
                    ViewGroup viewGroup = (ViewGroup) getContentView();
                    ActionBarPopupWindowLayout content = null;
                    if (viewGroup instanceof ActionBarPopupWindowLayout) {
                        content = (ActionBarPopupWindowLayout) viewGroup;
                        content.startAnimationPending = false;
                    } else {
                        for (int i = 0; i < viewGroup.getChildCount(); i++) {
                            if (viewGroup.getChildAt(i) instanceof ActionBarPopupWindowLayout) {
                                content = (ActionBarPopupWindowLayout) viewGroup.getChildAt(i);
                                content.startAnimationPending = false;
                            }
                        }
                    }
                    int count = content.getItemsCount();
                    for (int a = 0; a < count; a++) {
                        View child = content.getItemAt(a);
                        if (child instanceof GapView) {
                            continue;
                        }
                        child.setAlpha(child.isEnabled() ? 1f : 0.5f);
                    }
                }
            });
            windowAnimatorSet.start();
        }
    }

    @Override
    public void update(View anchor, int xoff, int yoff, int width, int height) {
        super.update(anchor, xoff, yoff, width, height);
        registerListener(anchor);
    }

    @Override
    public void update(View anchor, int width, int height) {
        super.update(anchor, width, height);
        registerListener(anchor);
    }

    @Override
    public void showAtLocation(View parent, int gravity, int x, int y) {
        super.showAtLocation(parent, gravity, x, y);
        unregisterListener();
    }

    @Override
    public void dismiss() {
        dismiss(true);
    }

    public void setPauseNotifications(boolean value) {
        pauseNotifications = value;
    }

    public void dismiss(boolean animated) {
        setFocusable(false);
        dismissDim();
        if (windowAnimatorSet != null) {
            if (animated && isClosingAnimated) {
                return;
            }
            windowAnimatorSet.cancel();
            windowAnimatorSet = null;
        }
        isClosingAnimated = false;
        if (animationEnabled && animated) {
            isClosingAnimated = true;
            ViewGroup viewGroup = (ViewGroup) getContentView();
            ActionBarPopupWindowLayout content = null;
            for (int i = 0; i < viewGroup.getChildCount(); i++) {
                if (viewGroup.getChildAt(i) instanceof ActionBarPopupWindowLayout) {
                    content = (ActionBarPopupWindowLayout) viewGroup.getChildAt(i);
                }
            }
            if (content != null) {
                content.stopMessageGroupEnter();
                if (content.itemAnimators != null && !content.itemAnimators.isEmpty()) {
                    for (int a = 0, N = content.itemAnimators.size(); a < N; a++) {
                        AnimatorSet animatorSet = content.itemAnimators.get(a);
                        animatorSet.removeAllListeners();
                        animatorSet.cancel();
                    }
                    content.itemAnimators.clear();
                }
            }
            windowAnimatorSet = new AnimatorSet();
            if (outEmptyTime > 0) {
                windowAnimatorSet.playTogether(ValueAnimator.ofFloat(0, 1f));
                windowAnimatorSet.setDuration(outEmptyTime);
            } else if (content != null && content.messageGroupMotion &&
                    (content.swipeBackLayout == null || content.swipeBackLayout.transitionProgress == 0f)) {
                // An early Back reverses from what is on screen, not from the finished size.
                ValueAnimator contract = content.messageGroupAnimation(0f);
                // Move the labels and footer toward the anchor while the window is still opaque.
                // Keep the independent reaction strip's existing parent fade unchanged.
                contract.setInterpolator(CubicBezierInterpolator.EASE_OUT);
                windowAnimatorSet.playTogether(contract,
                        ObjectAnimator.ofFloat(viewGroup, View.TRANSLATION_Y, viewGroup.getTranslationY() - dp(5)));
                // A bare host contains nothing else to fade. The panel already fades with its
                // contraction. Keep the existing outer fade for reactions, hints and other layers.
                if (viewGroup.getChildCount() != 1 || viewGroup.getBackground() != null
                        || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && viewGroup.getForeground() != null)) {
                    windowAnimatorSet.play(ObjectAnimator.ofFloat(viewGroup, View.ALPHA, 0f)).with(contract);
                }
                windowAnimatorSet.setDuration(dismissAnimationDuration);
            } else if (scaleOut) {
                windowAnimatorSet.playTogether(
                        ObjectAnimator.ofFloat(viewGroup, View.SCALE_Y, 0.8f),
                        ObjectAnimator.ofFloat(viewGroup, View.SCALE_X, 0.8f),
                        ObjectAnimator.ofFloat(viewGroup, View.ALPHA, 0.0f));
                windowAnimatorSet.setDuration(dismissAnimationDuration);
            } else {
                windowAnimatorSet.playTogether(
                        ObjectAnimator.ofFloat(viewGroup, View.TRANSLATION_Y, viewGroup.getTranslationY() + dp((content != null && content.shownFromBottom) ? 5 : -5)),
                        ObjectAnimator.ofFloat(viewGroup, View.ALPHA, 0.0f));
                windowAnimatorSet.setDuration(dismissAnimationDuration);
            }

            windowAnimatorSet.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    windowAnimatorSet = null;
                    isClosingAnimated = false;
                    setFocusable(false);
                    try {
                        ActionBarPopupWindow.super.dismiss();
                    } catch (Exception ignore) {

                    }
                    unregisterListener();
                    if (pauseNotifications) {
                        notificationsLocker.unlock();
                    }
                }
            });
            if (pauseNotifications) {
                notificationsLocker.lock();
            }
            windowAnimatorSet.start();
        } else {
            try {
                super.dismiss();
            } catch (Exception ignore) {

            }
            unregisterListener();
        }
    }

    public void setEmptyOutAnimation(long time) {
        outEmptyTime = time;
    }

    public interface onSizeChangedListener {
        void onSizeChanged();
    }

    public static class GapView extends FrameLayout {

        Drawable shadowDrawable;
        // По умолчанию true, т.е. как было
        boolean dividerVisible = true;

        public GapView(Context context, Theme.ResourcesProvider resourcesProvider) {
            this(context, resourcesProvider, Theme.key_actionBarDefaultSubmenuSeparator);
        }

        public GapView(Context context, int color, int shadowColor) {
            super(context);
            this.shadowDrawable = Theme.getThemedDrawable(getContext(), R.drawable.greydivider, shadowColor);
            setBackgroundColor(color);
        }

        public GapView(Context context, Theme.ResourcesProvider resourcesProvider, int colorKey) {
            this(context, Theme.getColor(colorKey, resourcesProvider), Theme.getColor(Theme.key_windowBackgroundGrayShadow, resourcesProvider));
        }

        public void setColor(int color) {
            setBackgroundColor(color);
        }

        /** На стекле разделитель гасится. */
        public void setDividerVisible(boolean dividerVisible) {
            this.dividerVisible = dividerVisible;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (dividerVisible && shadowDrawable != null) {
                shadowDrawable.setBounds(0, 0, getWidth(), getHeight());
                shadowDrawable.draw(canvas);
            }
        }
    }
}
