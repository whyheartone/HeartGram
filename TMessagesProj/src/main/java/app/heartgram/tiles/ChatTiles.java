package app.heartgram.tiles;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.InsetDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Adapters.DialogsAdapter;
import org.telegram.ui.Cells.DialogCell;

import app.heartgram.HeartGramPrefs;

/**
 * MD3-плитки в списке чатов (перенос из старого мода): каждая группа чатов (закреплённые, остальные)
 * лежит блоком, у блока скруглены верх и низ, между плитками небольшой зазор.
 */
public final class ChatTiles {

    public static final int[] GAPS = {0, 1, 2, 4, 6, 8};
    public static final int[] RADII = {8, 12, 16, 20, 24, 28};
    static final int SIDE_DP = 8, INNER_RADIUS_DP = 6, GROUP_GAP_DP = 3, LIST_TOP_DP = 6;

    private static final Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path path = new Path();
    // UI thread only. Path.addRoundRect copies the values synchronously.
    private static final float[] cornerRadii = new float[8];
    private static boolean baseReady;
    private static int baseSurface, baseText, baseColor;

    private ChatTiles() {
    }

    public static boolean enabled() {
        return HeartGramPrefs.prefs().getBoolean("tiles", false);
    }

    /** Меню в стиле MD3 (пункты блоками). Пока не выбрано явно, следует за плитками чатов. */
    public static boolean menus() {
        android.content.SharedPreferences p = HeartGramPrefs.prefs();
        return p.contains("md3_menus") ? p.getBoolean("md3_menus", false) : enabled();
    }

    /** Убирать общую внешнюю подложку у MD3-кнопок меню (остаются только отдельные скруглённые кнопки). */
    public static boolean menuNoBacking() {
        return HeartGramPrefs.prefs().getBoolean("md3_menu_no_backing", false);
    }

    public static int gap() {
        return HeartGramPrefs.prefs().getInt("tiles_gap2", 2);
    }

    public static int radius() {
        return HeartGramPrefs.prefs().getInt("tiles_radius", 20);
    }

    /** Яркость плиток в процентах: от -30 (темнее) до +30 (светлее), 0 - как задумано темой. */
    public static int brightness() {
        return HeartGramPrefs.prefs().getInt("tiles_bright", 0);
    }

    /** 0 - нейтральный цвет, 1 - с примесью цвета акцента темы. */
    public static int tint() {
        return HeartGramPrefs.prefs().getInt("tiles_tint", 0);
    }

    /** Цвет плитки: фон с примесью цвета текста, затем окраска и яркость из настроек MD3. */
    public static int tileColor() {
        return adjust(baseTileColor());
    }

    /** Окраска и яркость из настроек MD3: так же красятся и другие плитки (пункты меню). */
    public static int adjust(int color) {
        return adjust(color, tint() == 1 ? Theme.getColor(Theme.key_featuredStickers_addButton) : 0, brightness());
    }

    private static int adjust(int color, int accent, int b) {
        if (accent != 0) color = ColorUtils.blendARGB(color, accent, .12f);
        if (b > 0) {
            color = ColorUtils.blendARGB(color, 0xFFFFFFFF, b / 100f * 0.5f);
        } else if (b < 0) {
            color = ColorUtils.blendARGB(color, 0xFF000000, -b / 100f * 0.5f);
        }
        return color;
    }

    private static int baseTileColor() {
        int surface = Theme.getColor(Theme.key_windowBackgroundWhite);
        int text = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
        // The list decoration, pin handles and the drawer can all draw in the same frame.
        // Key by actual colors so a running theme transition still updates immediately.
        if (baseReady && surface == baseSurface && text == baseText) return baseColor;
        baseSurface = surface;
        baseText = text;
        double lum = ColorUtils.calculateLuminance(surface);
        boolean dark = lum < 0.5;
        if (dark && lum > 0.012) {
            // серая тёмная тема: плитка чуть темнее фона, а не светлее (на чёрном фоне темнить некуда, там светлее)
            baseColor = ColorUtils.blendARGB(surface, 0xFF000000, 0.10f);
        } else {
            baseColor = ColorUtils.blendARGB(surface, text, dark ? 0.06f : 0.035f);
        }
        baseReady = true;
        return baseColor;
    }

    public static int rippleColor(int foreground, int selector) {
        // A state layer over a tinted tile needs contrast even with a transparent list selector.
        return ColorUtils.setAlphaComponent(foreground, Math.max(0x28, Math.min(0x44, Color.alpha(selector))));
    }

    /** Identifies only our inset ripple, not other custom menu backgrounds. */
    public static final class MenuRipple extends InsetDrawable {
        private final float topRadius, bottomRadius;

        private MenuRipple(int color, int inset, boolean first, boolean last) {
            super(Theme.createRadSelectorDrawable(color, first ? 16 : 6, last ? 16 : 6),
                    inset, AndroidUtilities.dp(first ? 2.5f : 2f), inset, AndroidUtilities.dp(last ? 2.5f : 2f));
            topRadius = first ? 16f : 6f;
            bottomRadius = last ? 16f : 6f;
        }

        public void updateCorners(Theme.RippleRadMaskDrawable mask, float progress, float scale) {
            // Morph to a single pill on press, then restore the exact grouped corners.
            float t = Math.max(0f, Math.min(1f, progress));
            mask.setRadius((topRadius + (16f - topRadius) * t) / scale,
                    (bottomRadius + (16f - bottomRadius) * t) / scale);
        }
    }

    private static final class Shape extends ViewOutlineProvider {
        private Path outlinePath;
        float upper, lower;

        @Override
        public void getOutline(View view, Outline outline) {
            outline.setAlpha(0f);
            float w = view.getWidth(), h = view.getHeight();
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                if (outlinePath == null) {
                    outlinePath = new Path();
                }
                outlinePath.rewind();
                roundPath(outlinePath, 0, 0, w, h, upper, lower);
                outline.setPath(outlinePath);
            } else {
                outline.setRoundRect(0, 0, (int) w, (int) h, Math.min(upper, lower));
            }
        }
    }

    static void roundPath(Path p, float l, float t, float r, float b, float upper, float lower) {
        float h = b - t;
        upper = Math.min(upper, h / 2f);
        lower = Math.min(lower, h / 2f);
        cornerRadii[0] = cornerRadii[1] = cornerRadii[2] = cornerRadii[3] = upper;
        cornerRadii[4] = cornerRadii[5] = cornerRadii[6] = cornerRadii[7] = lower;
        p.addRoundRect(l, t, r, b, cornerRadii, Path.Direction.CW);
    }

    /** 1 закреплённый чат, 0 обычный, -1 не чат (заголовок, подсказка): разрывает блок. */
    private static int group(RecyclerView parent, int position) {
        return parent.getAdapter() instanceof DialogsAdapter adapter ? adapter.getChatTileGroup(position) : -1;
    }

    /** Пункты бокового меню плитками (те же цвет, скругление и зазор, что у чатов). */
    public static void styleDrawer(android.view.ViewGroup container) {
        if (!enabled()) {
            return;
        }
        int n = container.getChildCount();
        int tile = tileColor();
        int selector = rippleColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText), Theme.getColor(Theme.key_listSelector));
        float big = AndroidUtilities.dp(radius()), small = AndroidUtilities.dp(Math.min(INNER_RADIUS_DP, radius()));
        for (int i = 0; i < n; i++) {
            View v = container.getChildAt(i);
            if (!(v instanceof app.exteraless.drawer.DrawerMenuItemView)) {
                v.setBackgroundColor(0); // разделитель групп: пустой зазор вместо линии
                continue;
            }
            boolean first = i == 0 || !(container.getChildAt(i - 1) instanceof app.exteraless.drawer.DrawerMenuItemView);
            boolean last = i == n - 1 || !(container.getChildAt(i + 1) instanceof app.exteraless.drawer.DrawerMenuItemView);
            float up = first ? big : small, low = last ? big : small;
            float[] radii = {up, up, up, up, low, low, low, low};
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(tile);
            bg.setCornerRadii(radii);
            android.graphics.drawable.ShapeDrawable mask = new android.graphics.drawable.ShapeDrawable(
                    new android.graphics.drawable.shapes.RoundRectShape(radii, null, null));
            v.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(selector), bg, mask));
            android.view.ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp instanceof android.view.ViewGroup.MarginLayoutParams) {
                android.view.ViewGroup.MarginLayoutParams m = (android.view.ViewGroup.MarginLayoutParams) lp;
                m.leftMargin = AndroidUtilities.dp(10);
                m.rightMargin = AndroidUtilities.dp(10);
                m.topMargin = first ? AndroidUtilities.dp(2) : AndroidUtilities.dp(1);
                m.bottomMargin = last ? AndroidUtilities.dp(2) : AndroidUtilities.dp(1);
                v.setLayoutParams(m);
            }
        }
    }

    /** Подключается к списку чатов при его создании. */
    public static void attach(RecyclerView list) {
        list.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(Rect out, View view, RecyclerView parent, RecyclerView.State state) {
                offsets(out, view, parent);
            }

            @Override
            public void onDraw(Canvas c, RecyclerView parent, RecyclerView.State state) {
                draw(c, parent);
            }
        });
    }

    private static void offsets(Rect out, View view, RecyclerView parent) {
        if (!(view instanceof DialogCell)) {
            return;
        }
        if (!enabled()) {
            out.set(0, 0, 0, 0);
            if (view.getOutlineProvider() instanceof Shape) {
                view.setClipToOutline(false);
                view.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            }
            return;
        }
        int pos = parent.getChildAdapterPosition(view);
        int g = group(parent, pos);
        boolean first = g < 0 || group(parent, pos - 1) != g;
        boolean last = g < 0 || group(parent, pos + 1) != g;
        float inner = gap() / 2f;
        float top = first ? GROUP_GAP_DP + inner : inner;
        if (first) {
            boolean topmost = true;
            for (int i = pos - 1; i >= 0 && topmost; i--) {
                topmost = group(parent, i) < 0;
            }
            if (topmost) {
                top += LIST_TOP_DP;
            }
        }
        out.set(AndroidUtilities.dp(SIDE_DP), AndroidUtilities.dp(top), AndroidUtilities.dp(SIDE_DP),
                AndroidUtilities.dp(last ? GROUP_GAP_DP + inner : inner));
        int radius = radius();
        float big = AndroidUtilities.dp(radius), small = AndroidUtilities.dp(Math.min(INNER_RADIUS_DP, radius));
        float upper = first ? big : small, lower = last ? big : small;
        if (view.getOutlineProvider() instanceof Shape shape) {
            if (shape.upper != upper || shape.lower != lower) {
                shape.upper = upper;
                shape.lower = lower;
                view.invalidateOutline();
            }
        } else {
            Shape shape = new Shape();
            shape.upper = upper;
            shape.lower = lower;
            view.setOutlineProvider(shape);
            view.setClipToOutline(true);
        }
    }

    private static void draw(Canvas c, RecyclerView parent) {
        if (!enabled()) {
            return;
        }
        card.setColor(tileColor());
        for (int i = 0; i < parent.getChildCount(); i++) {
            View v = parent.getChildAt(i);
            if (!(v instanceof DialogCell) || v.getVisibility() != View.VISIBLE || v.getAlpha() <= 0f) {
                continue;
            }
            Shape shape = v.getOutlineProvider() instanceof Shape current ? current : null;
            float upper = shape != null ? shape.upper : AndroidUtilities.dp(radius());
            float lower = shape != null ? shape.lower : upper;
            // при свайпе («прочитать», «закрепить») содержимое строки уезжает влево: плитка уезжает вместе с ним,
            // а справа остаётся цвет действия, который рисует сама строка
            float swipe = Math.min(0f, ((DialogCell) v).hgSwipeTranslationX());
            float x = v.getLeft() + swipe, y = v.getTop() + v.getTranslationY();
            card.setAlpha(Math.round(255 * v.getAlpha()));
            if (upper == lower) {
                c.drawRoundRect(x, y, x + v.getWidth(), y + v.getHeight(), upper, upper, card);
            } else {
                path.rewind();
                roundPath(path, x, y, x + v.getWidth(), y + v.getHeight(), upper, lower);
                c.drawPath(path, card);
            }
        }
    }

    public static boolean isMenuTileChild(View v) {
        if (v instanceof tw.nekomimi.nekogram.ui.components.GroupedIconsView.ActionBarRow) return false;
        if (v == null || v.getVisibility() == View.GONE || v instanceof ActionBarPopupWindow.GapView) {
            return false;
        }
        if (v instanceof ActionBarMenuSubItem) {
            return true;
        }
        if (v instanceof ScrollView) {
            return false;
        }
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null && lp.height > 0 && lp.height <= AndroidUtilities.dp(8) && !(v instanceof ViewGroup)) {
            return false;
        }
        return true;
    }

    private static boolean containsSubItemChildren(View v) {
        if (!(v instanceof ViewGroup) || v instanceof ActionBarMenuSubItem) {
            return false;
        }
        ViewGroup vg = (ViewGroup) v;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View ch = vg.getChildAt(i);
            if (ch instanceof ActionBarMenuSubItem || ch instanceof ScrollView || ch instanceof ActionBarPopupWindow.GapView) {
                return true;
            }
        }
        return false;
    }

    private static boolean menuFirst(ViewGroup group, int index) {
        for (int i = index - 1; i >= 0; i--) {
            View v = group.getChildAt(i);
            if (v.getVisibility() != View.GONE) {
                return !isMenuTileChild(v);
            }
        }
        return true;
    }

    private static boolean menuLast(ViewGroup group, int index) {
        for (int i = index + 1, n = group.getChildCount(); i < n; i++) {
            View v = group.getChildAt(i);
            if (v.getVisibility() != View.GONE) {
                return !isMenuTileChild(v);
            }
        }
        return true;
    }

    public static void styleMenuGroup(ViewGroup group, int hInset, Theme.ResourcesProvider rp, boolean noBacking) {
        if (group == null) {
            return;
        }
        int selector = rippleColor(Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, rp), Theme.getColor(Theme.key_listSelector, rp));
        for (int a = 0, n = group.getChildCount(); a < n; a++) {
            View child = group.getChildAt(a);
            if (child instanceof ActionBarPopupWindow.GapView) {
                if (noBacking) {
                    ((ActionBarPopupWindow.GapView) child).setDividerVisible(false);
                    child.setBackgroundColor(Color.TRANSPARENT);
                }
                continue;
            }
            if (child instanceof ScrollView && ((ScrollView) child).getChildCount() > 0 && ((ScrollView) child).getChildAt(0) instanceof ViewGroup) {
                styleMenuGroup((ViewGroup) ((ScrollView) child).getChildAt(0), hInset, rp, noBacking);
                continue;
            }
            if (containsSubItemChildren(child)) {
                styleMenuGroup((ViewGroup) child, hInset, rp, noBacking);
                continue;
            }
            if (!isMenuTileChild(child)) {
                continue;
            }
            if (child instanceof ViewGroup && !(child instanceof ActionBarMenuSubItem) && !child.isClickable()) {
                // e.g. reaction/icon horizontal bar whose individual buttons handle their own ripples, or non-clickable row
                boolean hasClickableChild = false;
                ViewGroup vg = (ViewGroup) child;
                for (int k = 0; k < vg.getChildCount(); k++) {
                    if (vg.getChildAt(k).isClickable()) {
                        hasClickableChild = true;
                        break;
                    }
                }
                if (hasClickableChild) {
                    continue;
                }
            }
            final boolean first = menuFirst(group, a), last = menuLast(group, a);
            final int effectiveInset = noBacking ? 0 : hInset;
            final int state = 31 * (31 * selector + effectiveInset) + (first ? 1 : 0) + (last ? 2 : 0);
            Object tag = child.getTag(R.id.parent_tag);
            if (tag instanceof Integer && (Integer) tag == state && child.getBackground() instanceof MenuRipple) {
                continue;
            }
            child.setTag(R.id.parent_tag, state);
            final int pl = child.getPaddingLeft(), pt = child.getPaddingTop(), pr = child.getPaddingRight(), pb = child.getPaddingBottom();
            child.setBackground(new MenuRipple(selector, effectiveInset, first, last));
            child.setPadding(pl, pt, pr, pb);
        }
    }

    public static int menuDarkness() {
        return Math.max(0, Math.min(50, HeartGramPrefs.prefs().getInt("md3_menu_darkness", 0)));
    }

    // Cache only resolved colours. A theme transition can change them without
    // changing the identity of the provider, and chat palettes can differ.
    private record MenuTone(int bg, int fg, int accent, int brightness, int depth, boolean separate, int color) {}
    private static MenuTone lastTone;

    public static int menuTileColor(Theme.ResourcesProvider rp, boolean noBacking) {
        int bg = ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, rp), 255);
        int fg = Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, rp);
        int accent = tint() == 1 ? Theme.getColor(Theme.key_featuredStickers_addButton, rp) : 0;
        int brightness = brightness(), depth = menuDarkness();
        MenuTone old = lastTone;
        if (old != null && old.bg == bg && old.fg == fg && old.accent == accent && old.brightness == brightness
                && old.depth == depth && old.separate == noBacking) return old.color;

        boolean dark = ColorUtils.calculateLuminance(bg) < ColorUtils.calculateLuminance(fg);
        float lift = noBacking ? (dark ? .11f : .04f) : (dark ? .14f : .09f);
        // Dark palettes approach their own surface. Light ones pick up more of
        // their themed ink. Keep a little separation even on pure black.
        float amount = depth / 50f;
        lift = dark ? lift * (1f - .85f * amount) : lift + .18f * amount;
        int tile = adjust(ColorUtils.blendARGB(bg, fg, lift), accent, brightness);
        tile = ColorUtils.setAlphaComponent(tile, 255);
        // Recover contrast on low-contrast custom palettes without recolouring labels.
        double contrast = ColorUtils.calculateContrast(fg, tile);
        if (contrast < 4.5 && ColorUtils.calculateContrast(fg, bg) > contrast) {
            int original = tile;
            for (int step = 1; step <= 8; step++) {
                tile = ColorUtils.blendARGB(original, bg, step / 8f);
                if (ColorUtils.calculateContrast(fg, tile) >= 4.5) break;
            }
        }
        lastTone = new MenuTone(bg, fg, accent, brightness, depth, noBacking, tile);
        return tile;
    }

    /** Resolve once per drawing pass, including nested pages and animated rows. */
    public static int menuPaintColor(Theme.ResourcesProvider rp, boolean noBacking) {
        int color = menuTileColor(rp, noBacking);
        if (noBacking) return color;
        boolean dark = rp != null ? rp.isDark() : Theme.isCurrentThemeDark();
        return ColorUtils.setAlphaComponent(color, dark ? 225 : 245);
    }

    public static void drawMenuTile(Canvas canvas, View child, float left, float top, float right, float bottom, boolean first, boolean last, Paint paint, RectF rect, Path p, int color, boolean noBacking) {
        if (child == null || child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0f) {
            return;
        }
        paint.setColor(color);
        paint.setAlpha(Math.round(Color.alpha(color) * child.getAlpha()));
        if (noBacking) {
            paint.setShadowLayer(AndroidUtilities.dp(2), 0, AndroidUtilities.dp(1), Color.argb(Math.round(40 * child.getAlpha()), 0, 0, 0));
        } else {
            paint.clearShadowLayer();
        }
        rect.set(left, top + AndroidUtilities.dp(first ? 1.5f : 1f), right, bottom - AndroidUtilities.dp(last ? 1.5f : 1f));
        final float big = Math.min(AndroidUtilities.dp(16), rect.height() * 0.36f), small = AndroidUtilities.dp(6);
        final float up = first ? big : small, low = last ? big : small;
        p.reset();
        roundPath(p, rect.left, rect.top, rect.right, rect.bottom, up, low);
        canvas.drawPath(p, paint);
    }

    private static void drawMenuGroupTiles(Canvas canvas, ViewGroup group, int offsetX, int offsetY, int hInset, Paint paint, RectF rect, Path p, int color, boolean noBacking) {
        if (group == null) {
            return;
        }
        for (int i = 0, n = group.getChildCount(); i < n; i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0f) continue;
            if (child instanceof ScrollView) {
                ScrollView sv = (ScrollView) child;
                if (sv.getChildCount() > 0 && sv.getChildAt(0) instanceof ViewGroup) {
                    canvas.save();
                    canvas.clipRect(offsetX + sv.getLeft(), offsetY + sv.getTop(), offsetX + sv.getRight(), offsetY + sv.getBottom());
                    ViewGroup inner = (ViewGroup) sv.getChildAt(0);
                    drawMenuGroupTiles(canvas, inner, offsetX + sv.getLeft() + inner.getLeft(), offsetY + sv.getTop() + inner.getTop() - sv.getScrollY(), hInset, paint, rect, p, color, noBacking);
                    canvas.restore();
                }
                continue;
            }
            if (containsSubItemChildren(child)) {
                drawMenuGroupTiles(canvas, (ViewGroup) child, offsetX + child.getLeft(), offsetY + child.getTop() + Math.round(child.getTranslationY()), hInset, paint, rect, p, color, noBacking);
                continue;
            }
            if (!isMenuTileChild(child)) {
                continue;
            }
            final boolean first = menuFirst(group, i), last = menuLast(group, i);
            float ty = child.getTranslationY();
            drawMenuTile(canvas, child, offsetX + child.getLeft() + hInset, offsetY + child.getTop() + ty, offsetX + child.getRight() - hInset, offsetY + child.getBottom() + ty, first, last, paint, rect, p, color, noBacking);
        }
    }

    public static View wrapSwipeBackPage(View page, Theme.ResourcesProvider rp, boolean noBacking) {
        return wrapSwipeBackPage(page, rp, noBacking, () -> true);
    }

    public static View wrapSwipeBackPage(View page, Theme.ResourcesProvider rp, boolean noBacking,
                                        java.util.function.BooleanSupplier tiles) {
        return wrapSwipeBackPage(page, rp, noBacking, tiles, false);
    }

    /** Message popups already inset both pages. Insetting the submenu again gives it
     * narrower rows and different corners than the page the user just left. */
    public static View wrapSwipeBackPage(View page, Theme.ResourcesProvider rp, boolean noBacking,
                                        java.util.function.BooleanSupplier tiles, boolean parentPadded) {
        if (page == null) {
            return page;
        }
        FrameLayout wrapper = new FrameLayout(page.getContext()) {
            private final Paint tilePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF tileRect = new RectF();
            private final Path tilePath = new Path();
            private int rowInset;
            private boolean separate = noBacking;

            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                final boolean enabled = tiles.getAsBoolean();
                // The same submenu can reopen in a popup or in the padded header overlay.
                // In the latter, inset only the tile and its ripple, just like the main page.
                var owner = getParent() instanceof View swipe
                        && swipe.getParent() instanceof ActionBarPopupWindow.ActionBarPopupWindowLayout popup
                        ? popup : null;
                separate = enabled && (owner == null ? noBacking : owner.hasSeparateTiles());
                setClipChildren(!separate);
                setClipToPadding(!separate);
                rowInset = enabled && !parentPadded && owner != null ? owner.headerTileRowInset() : 0;
                final boolean padPage = enabled && !parentPadded && rowInset == 0;
                final int dx = padPage ? AndroidUtilities.dp(separate ? 2 : 6) : 0;
                final int dy = padPage ? AndroidUtilities.dp(separate ? 4 : 6) : 0;
                if (getPaddingLeft() != dx || getPaddingTop() != dy) setPadding(dx, dy, dx, dy);
                if (enabled && page instanceof ViewGroup) {
                    styleMenuGroup((ViewGroup) page, rowInset, rp, separate);
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }

            @Override
            protected void dispatchDraw(Canvas canvas) {
                if (tiles.getAsBoolean() && page instanceof ViewGroup) {
                    drawMenuGroupTiles(canvas, (ViewGroup) page, page.getLeft(), page.getTop(), rowInset, tilePaint, tileRect, tilePath, menuPaintColor(rp, separate), separate);
                }
                super.dispatchDraw(canvas);
            }
        };
        wrapper.setClipChildren(!noBacking);
        wrapper.setClipToPadding(!noBacking);
        wrapper.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        return wrapper;
    }
}
