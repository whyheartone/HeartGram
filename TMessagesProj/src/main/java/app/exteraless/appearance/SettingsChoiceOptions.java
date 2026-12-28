package app.exteraless.appearance;

import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.ActionBarPopupWindow.ActionBarPopupWindowLayout;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Gifts.GiftMarketMorphMenu;

import app.heartgram.settings.MessageMenuStyle;

import static org.telegram.messenger.AndroidUtilities.dp;

/** A single-choice setting unfolds from its visible value. Message menus use their own presenter. */
public final class SettingsChoiceOptions extends ItemOptions {
    private final BaseFragment screen;
    private final View row;
    private final MessageMenuStyle style;
    private Overlay overlay;
    private boolean inlineSelection, consumed;
    private Runnable dismissCallback;

    SettingsChoiceOptions(BaseFragment screen, View row, View anchor, MessageMenuStyle style) {
        super(screen, anchor, false, true, false, style.tiles(), style == MessageMenuStyle.SEPARATE, false);
        this.screen = screen;
        this.row = row;
        this.style = style;
    }

    @Override public ItemOptions show() {
        if (overlay != null || getItemsCount() == 0) return this;
        // Match the whole plate, including the space next to a short option in the fallback popup.
        if (getLayout() instanceof ActionBarPopupWindowLayout rows) rows.fillChoiceWidth();
        if (!(screen.getFragmentView() instanceof FrameLayout root) || !row.isAttachedToWindow()
                || !(getLayout() instanceof ActionBarPopupWindowLayout panel)) return fallback();
        View list = null;
        ViewParent parent = row.getParent();
        while (parent instanceof View v && parent != root) {
            if (isScrollHost(v)) list = v;
            parent = v.getParent();
        }
        if (list == null && root.getChildCount() == 1 && isScrollHost(root.getChildAt(0))
                && row.getWindowToken() == root.getWindowToken()) {
            // The font catalogue's filter button lives in the header above its ListView.
            list = root.getChildAt(0);
        }
        if (list == null) return fallback();
        // Another tap during a close must not stack two overlays over the same list.
        if (closeOpen(root, false)) return this;
        if (panel.getParent() instanceof Overlay previous && !previous.isAttachedToWindow()) previous.removeView(panel);
        if (panel.getParent() != null) return this;
        setupSelectors();
        final View previousFocus = root.findFocus();
        final View owner = list;
        final boolean glass = style == MessageMenuStyle.GLASS;
        final boolean blur = glass && GlassMenuHelper.blurAvailable(screen.getCurrentAccount(), screen.getResourceProvider());
        final int[] loc = new int[2], origin = new int[2];
        Overlay menu = new Overlay(screen, row, blur ? c -> {
            // The list paints glyphs and cards, but section headers/gaps need not paint their background.
            // Blur the same opaque scene the eye sees; otherwise the unblurred letters underneath survive
            // source-over compositing. Do not invent a fill on deliberately translucent fragment surfaces.
            if (root.getBackground() instanceof android.graphics.drawable.ColorDrawable background
                    && android.graphics.Color.alpha(background.getColor()) == 255) {
                c.drawColor(background.getColor());
            }
            owner.getLocationInWindow(loc);
            root.getLocationInWindow(origin);
            final int save = c.save();
            c.translate(loc[0] - origin[0], loc[1] - origin[1]);
            owner.draw(c);
            c.restoreToCount(save);
        } : null);
        overlay = menu;
        inlineSelection = true;
        consumed = false;
        final Runnable restoreFocus = () -> {
            View focus = root.getRootView().findFocus();
            if (previousFocus != null && previousFocus.isAttachedToWindow() && root.isAttachedToWindow() && root.isShown()
                    && (!menu.sourceLost || !within(previousFocus, row))
                    && (focus == null || focus == root) && !closeOpen(root, false)) previousFocus.requestFocus();
        };
        final int oldA11y = owner.getImportantForAccessibility();
        owner.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        menu.cleanup = () -> {
            owner.setImportantForAccessibility(oldA11y);
            overlay = null;
            root.post(restoreFocus); // removeView hasn't relinquished the overlay's keyboard focus yet.
            final Runnable listener = dismissCallback;
            dismissCallback = null;
            if (listener != null) listener.run();
        };
        menu.setOnClosed(restoreFocus);
        menu.setMinWidth(220).setKeepAnchorBackground(true).setAnchorFill(0);
        menu.setChoiceRows(panel, glass, motionEnabled(row), () -> menu.updateGeometry(row, owner));
        menu.setFocusableInTouchMode(true);
        menu.setOnKeyListener((v, code, event) -> {
            if (code != KeyEvent.KEYCODE_BACK && code != KeyEvent.KEYCODE_ESCAPE) return false;
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) menu.close(null);
            return true;
        });
        root.addView(menu, new FrameLayout.LayoutParams(-1, -1));
        menu.requestFocus();
        menu.open();
        menu.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
        return this;
    }

    private ItemOptions fallback() {
        inlineSelection = false;
        consumed = false;
        return super.show();
    }

    private Runnable once(Runnable action) {
        if (action == null) return null;
        return () -> {
            if (inlineSelection) {
                if (consumed || overlay == null || overlay.isClosing()) return;
                consumed = true;
            }
            action.run();
        };
    }

    @Override public ItemOptions add(int icon, android.graphics.drawable.Drawable drawable, CharSequence label,
                                    CharSequence subtitle, int iconColor, int textColor, Runnable longClick,
                                    Runnable click) {
        return super.add(icon, drawable, label, subtitle, iconColor, textColor, longClick, once(click));
    }

    @Override public ItemOptions addChecked(boolean checked, int icon, android.graphics.drawable.Drawable drawable,
                                            CharSequence label, Runnable click, Runnable longClick) {
        return super.addChecked(checked, icon, drawable, label, once(click), longClick);
    }

    @Override public boolean isShown() { return overlay != null || super.isShown(); }

    @Override public ItemOptions setOnDismiss(Runnable listener) {
        dismissCallback = listener;
        return super.setOnDismiss(() -> {
            final Runnable callback = dismissCallback;
            dismissCallback = null;
            if (callback != null) callback.run();
        });
    }

    @Override public void dismiss() {
        if (overlay != null) overlay.close(null);
        else if (!inlineSelection) super.dismiss();
    }

    public static boolean closeOpen(View root, boolean invoked) {
        if (!(root instanceof FrameLayout frame)) return false;
        for (int i = frame.getChildCount() - 1; i >= 0; i--) {
            if (frame.getChildAt(i) instanceof Overlay o) {
                if (invoked) o.close(null);
                return true;
            }
        }
        return false;
    }

    private static boolean within(View child, View ancestor) {
        while (child != null) {
            if (child == ancestor) return true;
            child = child.getParent() instanceof View v ? v : null;
        }
        return false;
    }

    private static boolean isScrollHost(View view) {
        return view instanceof RecyclerListView || view instanceof android.widget.ScrollView || view instanceof android.widget.ListView;
    }

    private static boolean motionEnabled(View row) {
        if (!org.telegram.messenger.SharedConfig.animationsEnabled()) return false;
        if (Build.VERSION.SDK_INT >= 26) return ValueAnimator.areAnimatorsEnabled();
        return Settings.Global.getFloat(row.getContext().getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f;
    }

    private static final class Overlay extends GiftMarketMorphMenu implements View.OnAttachStateChangeListener {
        final View source;
        boolean sourceLost;
        final int[] at = new int[2], here = new int[2];
        final Rect visible = new Rect();
        final RectF start = new RectF(), room = new RectF();
        Overlay(BaseFragment screen, View row, Backdrop backdrop) {
            super(row.getContext(), row, screen.getResourceProvider(), backdrop);
            source = row;
            source.addOnAttachStateChangeListener(this);
        }

        @Override public void onViewAttachedToWindow(View ignored) {}

        @Override public void onViewDetachedFromWindow(View ignored) {
            // RecyclerView can immediately reuse the same View for a *different* value.
            sourceLost = true;
            post(() -> { if (isAttachedToWindow() && !isClosing()) close(null); });
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            return isClosing() || super.onInterceptTouchEvent(event);
        }

        Runnable cleanup;
        @Override protected void onDetachedFromWindow() {
            source.removeOnAttachStateChangeListener(this);
            setVisibility(GONE); // a cached fragment may reattach before the posted removal.
            super.onDetachedFromWindow();
            if (cleanup != null) {
                final Runnable restore = cleanup;
                cleanup = null;
                restore.run();
                // A fragment may detach the entire root while the chooser is open.
                final ViewParent parent = getParent();
                if (parent instanceof ViewGroup frame) {
                    android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
                    handler.post(() -> { if (getParent() == frame) frame.removeView(this); });
                }
            }
        }

        void updateGeometry(View row, View list) {
            getLocationOnScreen(here);
            getWindowVisibleDisplayFrame(visible);
            list.getLocationOnScreen(at);
            room.set(Math.max(dp(8), visible.left - here[0] + dp(8)),
                    Math.max(dp(8), Math.max(visible.top, at[1] + list.getPaddingTop()) - here[1] + dp(8)),
                    Math.min(getWidth() - dp(8), visible.right - here[0] - dp(8)),
                    Math.min(getHeight() - dp(8), Math.min(visible.bottom, at[1] + list.getHeight() - list.getPaddingBottom()) - here[1] - dp(8)));
            if (!sourceLost && row.isAttachedToWindow()) {
                View value = row instanceof TextSettingsCell s ? s.getValueTextView()
                        : row instanceof TextCell c ? c.getValueTextView()
                        : row instanceof TextDetailSettingsCell d ? d.getValueTextView() : row instanceof TextView ? row : null;
                if (value != null && !(value.isShown() && value.getWidth() > 0)) value = null;
                final boolean animated = value instanceof AnimatedTextView;
                final View anchor = value != null ? value : row;
                anchor.getLocationOnScreen(at);
                float left = at[0] - here[0], top = at[1] - here[1];
                final int edge = dp(6);
                float w = animated ? ((AnimatedTextView) value).finalWidth() :
                        value instanceof TextView text ? Math.min(value.getWidth(), text.getPaint().measureText(text.getText().toString())) : 0f;
                final float h = Math.min(row.getHeight(), dp(animated || value == null ? 34 : 26));
                final float right = left + anchor.getWidth();
                if (value == null || w <= 0) {
                    // A row without a visible value has no text to grow from: use a small trailing point, not its whole width.
                    left += LocaleController.isRTL ? dp(18) : Math.max(0, anchor.getWidth() - dp(52));
                    w = dp(34);
                } else {
                    w = Math.min(w, value.getWidth()) + 2 * edge;
                    // In a two-line cell the subtitle is start-aligned; a trailing setting value is end-aligned.
                    boolean alignLeft = animated ? LocaleController.isRTL : !LocaleController.isRTL;
                    left = alignLeft ? left - edge : right - w + edge;
                }
                top += (anchor.getHeight() - h) / 2f;
                start.set(left, top, left + w, top + h);
            }
            setChoiceGeometry(start, room);
        }
    }
}
