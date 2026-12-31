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
        public final static int FLAG_MESSAGE_MENU = 8;

        private final boolean messageMenu;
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
        private final java.util.IdentityHashMap<View, AnimatorSet> itemAnimators = new java.util.IdentityHashMap<>();
        private HashMap<View, Integer> positions = new HashMap<>();
        private View sectionBreak;
        private boolean actionsOnly;
        private int gapStartY = -1000000;
        private int gapEndY = -1000000;
        private final Rect bgPaddings = new Rect();
        private onSizeChangedListener onSizeChangedListener;
        private float reactionsEnterProgress = 1f;
        private boolean messageGroupMotion;
        private float groupX = 1f, groupY = 1f, groupPlateAlpha = 1f, groupInkAlpha = 1f;
        private ValueAnimator messageGroupEnter;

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

        private boolean md3Menus;
        private boolean noBacking;
        private boolean inheritsMenuStyle, inheritedTiles, inheritedSeparate;

        boolean inheritsMenuStyle() { return inheritsMenuStyle; }

        // A plain header submenu can be built before its fragment installs the glass source.
        // Explicit popup styles (and non-overlay presentations) retain their own choice.
        void useHeaderMenuGlass(boolean glass) {
            if (!inheritsMenuStyle) return;
            // Header rows may have been created before the user changed the menu preferences.
            boolean tiles = !glass && app.heartgram.tiles.ChatTiles.menus();
            if (!tiles && md3Menus) restoreHeaderRowSelectors(this);
            md3Menus = tiles;
            noBacking = tiles && app.heartgram.tiles.ChatTiles.menuNoBacking();
        }

        void restoreHeaderMenuStyle() {
            if (!inheritsMenuStyle) return;
            if (!inheritedTiles && md3Menus) restoreHeaderRowSelectors(this);
            md3Menus = inheritedTiles;
            noBacking = inheritedSeparate;
        }

        private static void restoreHeaderRowSelectors(ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                final View child = group.getChildAt(i);
                if (child instanceof ActionBarMenuSubItem row) {
                    if (row.getBackground() instanceof app.heartgram.tiles.ChatTiles.MenuRipple) row.updateBackground();
                } else if (child instanceof ViewGroup children && !(child instanceof ActionBarPopupWindowLayout)) {
                    // Independent popup pages resolve their own style.
                    restoreHeaderRowSelectors(children);
                }
            }
        }

        public ActionBarPopupWindowLayout(Context context, int resId, Theme.ResourcesProvider resourcesProvider, int flags) {
            this(context, resId, resourcesProvider, flags, app.heartgram.tiles.ChatTiles.menus(), app.heartgram.tiles.ChatTiles.menuNoBacking());
            inheritsMenuStyle = true;
            inheritedTiles = md3Menus;
            inheritedSeparate = noBacking;
        }

        // A message popup can override the general menu style. Keep one style for
        // its entire lifetime, including swipe-back pages and the exit animation.
        public ActionBarPopupWindowLayout(Context context, int resId, Theme.ResourcesProvider resourcesProvider, int flags,
                                          boolean useTiles, boolean separateTiles) {
            super(context);
            this.resourcesProvider = resourcesProvider = Theme.getWindowsProvider(resourcesProvider);
            messageMenu = (flags & FLAG_MESSAGE_MENU) != 0;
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

                private int hgPaintColor;

                @Override
                protected void dispatchDraw(Canvas canvas) {
                    if (hgMd3()) {
                        hgPaintColor = app.heartgram.tiles.ChatTiles.menuPaintColor(
                                ActionBarPopupWindowLayout.this.resourcesProvider, noBacking);
                    }
                    super.dispatchDraw(canvas);
                }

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
                    final int hInset = tileRowInset();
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
                        final int hInset = tileRowInset();
                        final float ty = child.getTranslationY();
                        app.heartgram.tiles.ChatTiles.drawMenuTile(canvas, child,
                                child.getLeft() + hInset, child.getTop() + ty,
                                child.getRight() - hInset, child.getBottom() + ty,
                                first, last, hgTilePaint, hgTileRect, hgTilePath, hgPaintColor, noBacking);
                    }
                    return super.drawChild(canvas, child, drawingTime);
                }

                @Override
                public void addView(View child, int index, ViewGroup.LayoutParams params) {
                    super.addView(child, index, params);
                    applyItemsOverrides(child);
                    child.setAlpha(child.isEnabled() ? 1f : .5f);
                    child.setTranslationY(0);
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

        /** The owning popup draws the foreground plate. Only inherit its row style,
         * never open a second plate or re-read global preferences mid-navigation. */
        public static ActionBarPopupWindowLayout forSwipeBackPage(Context context,
                Theme.ResourcesProvider resources, @Nullable PopupSwipeBackLayout host) {
            if (host != null && host.getParent() instanceof ActionBarPopupWindowLayout owner) {
                return new ActionBarPopupWindowLayout(context, 0, resources, FLAG_USE_SWIPEBACK,
                        owner.md3Menus, owner.noBacking);
            }
            // These wrappers can also be constructed outside an existing popup.
            return new ActionBarPopupWindowLayout(context, 0, resources, FLAG_USE_SWIPEBACK);
        }

        public boolean usesMenuTiles() { return md3Menus; }
        public boolean isMessageMenu() { return messageMenu; }

        private int tileRowInset() {
            return !noBacking && getPaddingLeft() < dp(4) ? dp(6) : 0;
        }

        private boolean hasHeaderTileInset() {
            return getParent() instanceof SimpleActionBarMenuOverlay overlay && overlay.hasHeaderTileInset();
        }

        public int headerTileRowInset() {
            return hasHeaderTileInset() ? tileRowInset() : 0;
        }

        /** Clip the page to the same shape that owns its background. Individual tiles
         * already own their corners and must not be clipped again as a group. */
        public int pageCornerRadius() {
            if (glassBackgroundFactory != null) return dp(app.exteraless.appearance.GlassMenuHelper.PANEL_RADIUS_DP);
            if (md3Menus) return noBacking ? 0 : dp(22) - (hasHeaderTileInset() ? getPaddingLeft() : 0);
            return dp(12);
        }

        public boolean hasSeparateTiles() {
            return noBacking;
        }

        @Nullable
        public PopupSwipeBackLayout getSwipeBack() {
            return swipeBackLayout;
        }

        public boolean isStartAnimationPending() {
            return startAnimationPending;
        }

        public int addViewToSwipeBack(View v) {
            View page = !(v instanceof ActionBarPopupWindowLayout) && (md3Menus || inheritedTiles)
                    ? app.heartgram.tiles.ChatTiles.wrapSwipeBackPage(v, resourcesProvider,
                            inheritsMenuStyle ? inheritedSeparate : noBacking, this::usesMenuTiles, messageMenu)
                    : v;
            swipeBackLayout.addView(page, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, shownFromBottom ? Gravity.BOTTOM : Gravity.TOP));
            applyItemsOverrides(page);
            return swipeBackLayout.getChildCount() - 1;
        }

        /** Defer the whole subtree, including media lookups, until this popup actually
         * visits the page. A second visit reuses the measured page and its scroll position. */
        public DeferredPage deferPage(java.util.function.Supplier<? extends View> factory) {
            return new DeferredPage(factory);
        }

        public final class DeferredPage implements View.OnClickListener, View.OnLongClickListener, View.OnLayoutChangeListener {
            private java.util.function.Supplier<? extends View> factory;
            private int index = -1;

            private DeferredPage(java.util.function.Supplier<? extends View> factory) {
                this.factory = factory;
            }

            @Override public boolean onLongClick(View anchor) {
                onClick(anchor);
                return true;
            }

            @Override public void onClick(View anchor) {
                if (swipeBackLayout == null || !isAttachedToWindow() || swipeBackLayout.isForegroundOpen()) return;
                if (index >= 0) {
                    if (swipeBackLayout.getChildAt(index).isLaidOut()) swipeBackLayout.openForeground(index);
                    return;
                }
                View page = factory.get();
                if (page == null) return;
                factory = null;
                final int width = swipeBackLayout.getMeasuredWidth();
                index = addViewToSwipeBack(page);
                View child = swipeBackLayout.getChildAt(index);
                // Do not move the anchored popup when the nested label is wider than it.
                if (width > 0) child.getLayoutParams().width = width;
                child.addOnLayoutChangeListener(this);
            }

            @Override public void onLayoutChange(View page, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                page.removeOnLayoutChangeListener(this);
                if (r > l && b > t && isAttachedToWindow() && !swipeBackLayout.isForegroundOpen()) {
                    swipeBackLayout.openForeground(index);
                }
            }
        }

        public void setGlassBackgroundFactory(@Nullable BlurredBackgroundDrawableViewFactory factory) {
            glassBackgroundFactory = factory;
        }

        @Nullable
        public BlurredBackgroundDrawableViewFactory getGlassBackgroundFactory() {
            return glassBackgroundFactory;
        }

        /** A chooser first measures its labels, then expands to the anchor's minimum width. */
        public void fillChoiceWidth() {
            if (swipeBackLayout != null) swipeBackLayout.getLayoutParams().width = LayoutHelper.MATCH_PARENT;
            if (scrollView != null) scrollView.getLayoutParams().width = LayoutHelper.MATCH_PARENT;
            linearLayout.getLayoutParams().width = LayoutHelper.MATCH_PARENT;
            for (int i = 0; i < linearLayout.getChildCount(); i++) {
                View item = linearLayout.getChildAt(i);
                if (item instanceof ActionBarMenuSubItem) item.getLayoutParams().width = LayoutHelper.MATCH_PARENT;
            }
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
                        itemAnimators.remove(child);
                        linearLayout.invalidate();

                        if (child instanceof ActionBarMenuSubItem) {
                            ((ActionBarMenuSubItem) child).onItemShown();
                        }
                    }
                });
                animatorSet.setInterpolator(decelerateInterpolator);
                AnimatorSet previous = itemAnimators.put(child, animatorSet);
                if (previous != null) {
                    previous.removeAllListeners();
                    previous.cancel();
                }
                animatorSet.start();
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

        public void beginActionRow() {
            actionsOnly = getItemsCount() == 0;
            if (actionsOnly) return;
            sectionBreak = new android.widget.Space(getContext());
            linearLayout.addView(sectionBreak, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 8));
        }

        public void removeInnerViews() {
            sectionBreak = null;
            actionsOnly = false;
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

        private ArrayList<View> messageRows;
        private int waveOffset, waveCount;
        private boolean groupEntranceSettled;

        public void prepareMessageGroupMotion() {
            prepareMessageGroupMotion(0, 0);
        }

        // The settings preview lays out its footer separately to keep the list scrollable.
        public void prepareMessageGroupMotion(int precedingRows, int followingRows) {
            messageGroupMotion = true;
            groupEntranceSettled = false;
            messageRows = new ArrayList<>();
            for (int i = 0; i < linearLayout.getChildCount(); i++) {
                View row = linearLayout.getChildAt(i);
                if (row.getVisibility() == VISIBLE && row != sectionBreak && !(row instanceof GapView)) {
                    messageRows.add(row);
                }
            }
            waveOffset = precedingRows;
            waveCount = precedingRows + messageRows.size() + followingRows;
            advanceGroupEntrance(0f);
        }

        private static float unit(float value) {
            return Math.max(0f, Math.min(1f, value));
        }

        private static float ramp(float value, float low, float high) {
            float t = unit((value - low) / (high - low));
            return t * t * (3f - 2f * t);
        }

        private void advanceGroupEntrance(float ms) {
            if (groupEntranceSettled) return;
            // A swipe page takes over the transform. Returning or cancelling the swipe
            // before the original animator ends must not replay the unfinished entrance.
            if (swipeBackLayout != null && swipeBackLayout.transitionProgress != 0f) ms = MENU_ENTER_MS;
            groupEntranceSettled = ms >= MENU_ENTER_MS;
            // The popup has an 8dp inset. Keep the rebound inside it even on tall menus.
            groupX = fitRebound(messageWidthAt(ms), getMeasuredWidth(), dp(6));
            groupY = fitRebound(messageHeightAt(ms), getVisibleHeight(), dp(6));
            if (waveOffset > 0) {
                // In the preview the footer is a sibling of the scrollable list.
                setTranslationY(getTop() * (groupY - 1f));
            }
            groupPlateAlpha = ramp(ms, 20f, 85f);
            groupInkAlpha = ramp(ms, 28f, 110f);
            int count = messageRows.size();
            for (int i = 0; i < count; i++) {
                View row = messageRows.get(i);
                float elapsed = ms - rowDelay(waveOffset + i, waveCount);
                if (row instanceof tw.nekomimi.nekogram.ui.components.GroupedIconsView.ActionBarRow bar) {
                    // Its plate travels with the list. Only the individual actions trail the rows.
                    row.setAlpha(1f);
                    row.setTranslationY(0f);
                    int icons = bar.getChildCount();
                    int step = bar.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -dp(12) : dp(12);
                    for (int j = 0; j < icons; j++) {
                        View icon = bar.getChildAt(j);
                        float progress = cascadeAt(ms - iconDelay(j, icons));
                        icon.setTranslationX((1f - progress) * step);
                        icon.setAlpha(progress * (icon.isEnabled() ? 1f : .5f));
                    }
                } else {
                    float progress = cascadeAt(elapsed);
                    row.setAlpha(progress * (row.isEnabled() ? 1f : .5f));
                    row.setTranslationY((progress - 1f) * dp(12));
                }
            }
            linearLayout.invalidate();
            invalidate();
        }

        // A canvas transform alone does not move hit targets. Hold the geometry for one
        // gesture and inverse-map its coordinates; never dispatch to still-hidden rows.
        private android.graphics.Matrix groupTouchMap;
        private boolean groupTouchActive, groupTouchBlocked;

        private boolean hiddenAt(View view, float x, float y) {
            if (view.getAlpha() >= .15f || view.getVisibility() != VISIBLE) return false;
            Rect bounds = AndroidUtilities.rectTmp2;
            view.getDrawingRect(bounds);
            offsetDescendantRectToMyCoords(view, bounds);
            return bounds.contains((int) x, (int) y);
        }

        private boolean hiddenActionAt(float x, float y) {
            for (View row : messageRows) {
                if (row.getParent() != linearLayout) continue;
                if (hiddenAt(row, x, y)) return true;
                if (row instanceof tw.nekomimi.nekogram.ui.components.GroupedIconsView.ActionBarRow bar) {
                    for (int i = 0; i < bar.getChildCount(); i++) {
                        if (hiddenAt(bar.getChildAt(i), x, y)) return true;
                    }
                }
            }
            return false;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            final int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                finishGroupTouch();
                if (messageGroupMotion && messageGroupEnter != null && messageGroupEnter.isRunning()
                        && (swipeBackLayout == null || swipeBackLayout.transitionProgress == 0f)
                        && (groupX != 1f || groupY != 1f)) {
                    final int p = dp(8);
                    final int w = (int) (getMeasuredWidth() * backScaleX);
                    final int left = getSwipeBackScaledLeft(w);
                    final boolean rtl = org.telegram.messenger.LocaleController.isRTL;
                    final float anchor = rtl ? left + p : left + w - p;
                    final float edge = anchor + (rtl ? 1f : -1f) * Math.max(0, w - 2 * p) * groupX;
                    final float y = event.getY(), x = event.getX();
                    groupTouchBlocked = groupX <= 0f || groupY <= 0f || groupInkAlpha <= 0f || x < Math.min(anchor, edge) || x > Math.max(anchor, edge)
                            || y < p || y > p + Math.max(0, getVisibleHeight() - 2 * p) * groupY;
                    if (!groupTouchBlocked) {
                        groupTouchBlocked = hiddenActionAt(anchor + (x - anchor) / groupX, p + (y - p) / groupY);
                    }
                    if (!groupTouchBlocked) {
                        if (groupTouchMap == null) groupTouchMap = new android.graphics.Matrix();
                        groupTouchMap.setScale(1f / groupX, 1f / groupY, anchor, p);
                        groupTouchActive = true;
                        messageGroupEnter.pause();
                    }
                }
            }
            if (!groupTouchActive && !groupTouchBlocked) return super.dispatchTouchEvent(event);
            final boolean terminal = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
            try {
                if (groupTouchBlocked) return true;
                MotionEvent mapped = MotionEvent.obtain(event);
                try {
                    mapped.transform(groupTouchMap);
                    // Own the rest of the stream even if this point was only a gap.
                    super.dispatchTouchEvent(mapped);
                    return true;
                } finally {
                    mapped.recycle();
                }
            } finally {
                if (terminal) finishGroupTouch();
            }
        }

        private void finishGroupTouch() {
            if (groupTouchActive && messageGroupEnter != null && messageGroupEnter.isPaused()) messageGroupEnter.resume();
            groupTouchActive = groupTouchBlocked = false;
        }

        public void startMessageGroupMotion() {
            stopMessageGroupEnter();
            int duration = MENU_ENTER_MS;
            messageGroupEnter = ValueAnimator.ofFloat(0f, (float) duration);
            messageGroupEnter.setDuration(duration);
            messageGroupEnter.setInterpolator(new android.view.animation.LinearInterpolator());
            messageGroupEnter.addUpdateListener(a -> advanceGroupEntrance((float) a.getAnimatedValue()));
            messageGroupEnter.start();
        }

        private ValueAnimator contractMessageGroup() {
            // Snapshot both axes and opacities, including an early Back in the first
            // 20ms. Do not start a second row animation or jump to the full-size panel.
            final float x = groupX, y = groupY, plate = groupPlateAlpha, ink = groupInkAlpha;
            final float initial = y;
            final float plateBase = ramp(initial, .1f, .95f), inkBase = ramp(initial, .25f, .95f);
            ValueAnimator clock = ValueAnimator.ofFloat(0f, 200f);
            clock.setDuration(200L);
            clock.setInterpolator(new android.view.animation.LinearInterpolator());
            clock.addUpdateListener(a -> {
                float ms = (float) a.getAnimatedValue();
                groupX = x * (1f - ramp(ms, 0f, 170f));
                groupY = y * (1f - ramp(ms, 0f, 200f));
                float progress = groupY;
                groupPlateAlpha = plate * (plateBase > 0f ? ramp(progress, .1f, .95f) / plateBase : 1f - ms / 200f);
                groupInkAlpha = ink * (inkBase > 0f ? ramp(progress, .25f, .95f) / inkBase : 1f - ms / 200f);
                invalidate();
            });
            return clock;
        }

        private void stopMessageGroupEnter() {
            if (messageGroupEnter != null) {
                messageGroupEnter.cancel();
                messageGroupEnter = null;
            }
            groupTouchActive = groupTouchBlocked = false;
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
            final boolean split = backgroundDrawable != null && sectionBreak != null
                    && (messageMenu || swipeBackLayout == null || swipeBackLayout.transitionProgress == 0)
                    && sectionBreak.getHeight() > 0;
            if (messageGroupMotion && (swipeBackLayout == null || swipeBackLayout.transitionProgress == 0f)) {
                if (groupX <= 0f || groupY <= 0f) return;
                if (groupX == 1f && groupY == 1f) {
                    drawPopupContents(canvas, split, 1f);
                    return;
                }
                // Transform the final geometry once. Both rounded plates and the gap
                // between them follow the same leading edge, including on early dismiss.
                int save = canvas.save();
                int inset = dp(8);
                int width = (int) (getMeasuredWidth() * backScaleX);
                int left = getSwipeBackScaledLeft(width);
                float anchor = org.telegram.messenger.LocaleController.isRTL ? left + inset : left + width - inset;
                canvas.scale(groupX, groupY, anchor, inset);
                if (groupPlateAlpha < 1f) {
                    canvas.saveLayerAlpha(0, 0, getMeasuredWidth(), getMeasuredHeight(), Math.round(255f * groupPlateAlpha));
                }
                drawPopupContents(canvas, split, 1f);
                canvas.restoreToCount(save);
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

        // The main page (including its standalone pill) fades out over the first half.
        // Only then may a taller submenu expand through the old gap. Also works in reverse.
        private static int listPlateBottom(int visibleHeight, int listBottom, float progress) {
            int main = Math.max(0, Math.min(visibleHeight, listBottom));
            if (progress <= .5f) return main;
            return main + Math.round((visibleHeight - main) * Math.min(1f, 2f * progress - 1f));
        }

        private void drawPopupContents(Canvas canvas, boolean split, float reactionsEnterProgress) {
            // The action row paints its own background. Limit the list plate to its
            // real rows, including when a second, internal gap or a scroll is present.
            final int scroll = scrollView == null ? 0 : scrollView.getScrollY();
            final int limit = split ? getPaddingTop() + sectionBreak.getTop() + bgPaddings.bottom - scroll
                    : getVisibleHeight();
            final float progress = messageMenu && swipeBackLayout != null ? swipeBackLayout.transitionProgress : 0f;
            final boolean nested = progress >= .5f;
            final int plateBottom = listPlateBottom(getVisibleHeight(), limit, progress);
            if (backgroundDrawable != null && (!actionsOnly || nested) && plateBottom > bgPaddings.top) {
                int gapStartY = nested ? -1000000 : this.gapStartY;
                int start = gapStartY - scroll;
                int end = gapEndY - scroll;
                boolean hasGap = false;
                for (int i = 0; i < linearLayout.getChildCount(); i++) {
                    if (linearLayout.getChildAt(i) instanceof GapView && linearLayout.getChildAt(i).getVisibility() == View.VISIBLE) {
                        hasGap = true;
                        break;
                    }
                }
                if (nested || hasGap && gapStartY == -1000000 && md3Menus) {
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
                    if (shownFromBottom && !split) {
                        final int height = getMeasuredHeight();
                        int scaledWidth = (int) (getMeasuredWidth() * backScaleX);
                        int left = getSwipeBackScaledLeft(scaledWidth);
                        AndroidUtilities.rectTmp2.set(left, (int) (height * (1.0f - backScaleY)), left + scaledWidth, height);
                    } else {
                        if (start > -dp(16)) {
                            int h = plateBottom;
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
                            AndroidUtilities.rectTmp2.set(left, (gapStartY < 0 ? 0 : -dp(16)), left + scaledWidth, plateBottom - subtractBackgroundHeight);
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
                        int radius = pageCornerRadius();
                        path.addRoundRect(AndroidUtilities.rectTmp, radius, radius, Path.Direction.CW);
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
            if (nested && split && plateBottom < getVisibleHeight()) {
                final int save = canvas.save();
                canvas.clipRect(0, 0, getMeasuredWidth(), Math.max(0, plateBottom - bgPaddings.bottom));
                super.dispatchDraw(canvas);
                canvas.restoreToCount(save);
            } else if (backgroundDrawable != null && reactionsEnterProgress != 1f) {
                canvas.saveLayerAlpha((float) AndroidUtilities.rectTmp2.left, (float) AndroidUtilities.rectTmp2.top, AndroidUtilities.rectTmp2.right, AndroidUtilities.rectTmp2.bottom, (int) (255 * reactionsEnterProgress), Canvas.ALL_SAVE_FLAG);
                float scale = 0.5f + reactionsEnterProgress * 0.5f;
                canvas.scale(scale, scale, AndroidUtilities.rectTmp2.right, AndroidUtilities.rectTmp2.top);
                super.dispatchDraw(canvas);
                canvas.restore();
            } else if (messageGroupMotion && groupInkAlpha < 1f) {
                canvas.saveLayerAlpha(0, 0, getMeasuredWidth(), getMeasuredHeight(), Math.round(255f * groupInkAlpha));
                super.dispatchDraw(canvas);
                canvas.restore();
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

    private static final int ROW_ENTER_MS = 180;
    private static final int ROW_STEP_MS = 14;
    private static final int MAX_STEPS = 6;
    // Separate cascades, as in exteraGram's grouped menu. A long menu still
    // completes in one bounded interval, independent of the display refresh rate.
    private static final int ROW_WAVE_MS = 400;
    private static final int WAVE_SPAN_MS = 240;
    private static final int PLATE_ENTER_MS = 416;
    private static final int MENU_ENTER_MS = Math.max(PLATE_ENTER_MS, ROW_WAVE_MS + WAVE_SPAN_MS);

    private static float messageWidthAt(float ms) {
        return plateSpring(ms, 25f, 17f, 13f, 9.3f);
    }

    private static float messageHeightAt(float ms) {
        return plateSpring(ms, 30f, 13.2f, 10.2f, 6.6f);
    }

    // Damped oscillator with a nonzero launch velocity. Both plates use the same
    // animation clock, independent of frame rate. Fade out the residual displacement
    // over the final quarter so the last frame has exactly zero drift and velocity.
    private static float plateSpring(float ms, float delay, float decay, float frequency, float velocity) {
        if (ms <= delay) return 0f;
        if (ms >= PLATE_ENTER_MS) return 1f;
        double t = (ms - delay) / 1000.0;
        double phase = t * frequency;
        double delta = Math.exp(-decay * t) * (Math.cos(phase)
                + (decay - velocity) / frequency * Math.sin(phase));
        float remain = Math.min(1f, 4f * (PLATE_ENTER_MS - ms) / PLATE_ENTER_MS);
        return (float) (1.0 - delta * waveProgress(remain));
    }

    private static float fitRebound(float scale, int size, int inset) {
        if (scale <= 1f || size <= 0) return scale;
        return 1f + (scale - 1f) * Math.min(1f, inset / (.02f * size));
    }

    private static float rowDelay(int index, int count) {
        return 45f + index * Math.min(35f, (WAVE_SPAN_MS - 45f) / Math.max(1, count - 1));
    }

    private static float iconDelay(int index, int count) {
        return 100f + index * Math.min(35f, (WAVE_SPAN_MS - 100f) / Math.max(1, count - 1));
    }

    private static float cascadeAt(float elapsed) {
        if (elapsed <= 0f) return 0f;
        if (elapsed >= ROW_WAVE_MS) return 1f;
        float t = 1f - elapsed / ROW_WAVE_MS;
        return 1f - t * t * t * t * t;
    }

    private static float waveProgress(float t) {
        return t * t * (3f - 2f * t);
    }

    private static void revealRow(View child, int index, float ms, boolean fromBottom) {
        float elapsed = ms - ROW_STEP_MS * Math.min(index, MAX_STEPS);
        float t = elapsed <= 0 ? 0f : elapsed >= ROW_ENTER_MS ? 1f
                : CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(elapsed / ROW_ENTER_MS);
        child.setAlpha(t * (child.isEnabled() ? 1f : .5f));
        child.setTranslationY((1f - t) * dp(fromBottom ? 7 : -7));
        if (child instanceof tw.nekomimi.nekogram.ui.components.GroupedIconsView.ActionBarRow bar) {
            // Keep the footer surface intact and stagger its glyphs within the same time budget.
            for (int i = 0; i < bar.getChildCount(); i++) {
                float iconMs = elapsed - 10f * Math.min(i, 3);
                float progress = iconMs <= 0 ? 0f : iconMs >= 150 ? 1f
                        : CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(iconMs / 150f);
                View icon = bar.getChildAt(i);
                icon.setTranslationY((progress - 1f) * dp(5));
                icon.setAlpha(progress * (icon.isEnabled() ? 1f : .5f));
            }
        }
    }

    private static AnimatorSet createRowAnimation(ActionBarPopupWindowLayout content) {
        content.setTranslationY(0);
        content.setAlpha(1f);
        ArrayList<View> rows = new ArrayList<>();
        for (int i = 0; i < content.getItemsCount(); i++) {
            View child = content.getItemAt(i);
            if (child.getVisibility() != View.VISIBLE || child instanceof GapView || child == content.sectionBreak) continue;
            revealRow(child, rows.size(), 0, content.shownFromBottom);
            rows.add(child);
        }
        // A single frame clock keeps the MD3 tile outlines aligned with their contents.
        int duration = ROW_ENTER_MS + ROW_STEP_MS * Math.min(MAX_STEPS, Math.max(0, rows.size() - 1));
        ValueAnimator clock = ValueAnimator.ofFloat(0, duration);
        clock.setDuration(duration);
        clock.setInterpolator(new android.view.animation.LinearInterpolator());
        clock.addUpdateListener(a -> {
            float ms = (float) a.getAnimatedValue();
            for (int i = 0; i < rows.size(); i++) {
                revealRow(rows.get(i), i, ms, content.shownFromBottom);
            }
            content.linearLayout.invalidate();
        });
        AnimatorSet animation = new AnimatorSet();
        animation.play(clock);
        return animation;
    }

    public static AnimatorSet startAnimation(ActionBarPopupWindowLayout content) {
        if (content.noBacking) {
            AnimatorSet animation = createRowAnimation(content);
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
            final int steps = Math.min(10, content.positions.size());
            final float t = (float) anm.getAnimatedValue();
            for (int a = 0; a < count2; a++) {
                View child = content.getItemAt(a);
                Integer index = content.positions.get(child);
                if (index == null || child.getVisibility() != View.VISIBLE) continue;
                int order = content.shownFromBottom ? content.positions.size() - 1 - index : index;
                float at = AndroidUtilities.cascade(t, Math.min(steps - 1, order), steps, 4);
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
        windowAnimatorSet.setDuration(150 + 16 * Math.min(visibleCount, 10));
        windowAnimatorSet.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override public void onAnimationCancel(Animator animation) { cancelled = true; }

            @Override
            public void onAnimationEnd(Animator animation) {
                content.startAnimationPending = false;
                if (cancelled) return;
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
                windowAnimatorSet = createRowAnimation(layout);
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
                content.updateAnimation = true;
                content.getSwipeBack().invalidateTransforms();
                if (!fromStickersAlert) {
                    finalScaleY = content.backScaleY;
                }
            }
            windowAnimatorSet = new AnimatorSet();
            windowAnimatorSet.playTogether(
                    ObjectAnimator.ofFloat(content, "backScaleY", 0.0f, finalScaleY),
                    ObjectAnimator.ofInt(content, "backAlpha", 0, 255));
            windowAnimatorSet.setDuration(150 + 16 * Math.min(visibleCount, 10));
            final ActionBarPopupWindowLayout opening = content;
            windowAnimatorSet.addListener(new AnimatorListenerAdapter() {
                private boolean cancelled;

                @Override public void onAnimationCancel(Animator animation) { cancelled = true; }

                @Override
                public void onAnimationEnd(Animator animation) {
                    windowAnimatorSet = null;
                    opening.startAnimationPending = false;
                    if (cancelled) return;
                    // Rows enter on their own clock. Forcing the last rows opaque for
                    // one frame makes them blink when the next animation tick arrives.
                    for (int i = 0; i < opening.getItemsCount(); i++) {
                        View child = opening.getItemAt(i);
                        if (child instanceof GapView || opening.itemAnimators.containsKey(child)) continue;
                        child.setTranslationY(0);
                        child.setAlpha(child.isEnabled() ? 1f : .5f);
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
        ViewGroup viewGroup = getContentView() instanceof ViewGroup group ? group : null;
        ActionBarPopupWindowLayout content = viewGroup instanceof ActionBarPopupWindowLayout panel ? panel : null;
        if (viewGroup != null && content == null) {
            for (int i = 0; i < viewGroup.getChildCount(); i++) {
                if (viewGroup.getChildAt(i) instanceof ActionBarPopupWindowLayout panel) {
                    content = panel;
                    break;
                }
            }
        }
        if (content != null) {
            content.stopMessageGroupEnter();
            for (AnimatorSet row : content.itemAnimators.values()) {
                row.removeAllListeners();
                row.cancel();
            }
            content.itemAnimators.clear();
        }
        if (viewGroup != null && animationEnabled && animated) {
            isClosingAnimated = true;
            windowAnimatorSet = new AnimatorSet();
            if (outEmptyTime > 0) {
                windowAnimatorSet.playTogether(ValueAnimator.ofFloat(0, 1f));
                windowAnimatorSet.setDuration(outEmptyTime);
            } else if (content != null && content.messageGroupMotion &&
                    (content.swipeBackLayout == null || content.swipeBackLayout.transitionProgress == 0f)) {
                // An early Back reverses from what is on screen, not from the finished size.
                ValueAnimator contract = content.contractMessageGroup();
                windowAnimatorSet.play(contract);
                // Closing the card must not fade its text twice, nor drift its top corner.
                // Independently fade the reaction strip and any explanatory companions.
                for (int i = 0; i < viewGroup.getChildCount(); i++) {
                    View sibling = viewGroup.getChildAt(i);
                    if (sibling != content) {
                        ObjectAnimator fade = ObjectAnimator.ofFloat(sibling, View.ALPHA, 0f);
                        fade.setDuration(contract.getDuration());
                        windowAnimatorSet.play(fade).with(contract);
                    }
                }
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
