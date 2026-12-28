"""Run the popup lifecycle and plugin filtering code without a device."""
from test_hg4_visuals import JAVA, run_fixture


def method(source, name):
    start = source.index(name)
    indent = source[source.rfind("\n", 0, start) + 1:start]
    return source[start:source.index("\n" + indent + "}", start)] + "\n}"


def test_glass_capture_restores_anchor_even_if_no_frame_is_available(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/ItemOptions.java").read_text(encoding="utf-8")
    run_fixture(tmp_path, """
import java.util.function.*;
class Fixture {
    static class View {
        float alpha = .35f;
        void setAlpha(float a) {alpha = a;}
        float getAlpha() {return alpha;}
    }
    static class Paint {static int ANTI_ALIAS_FLAG, FILTER_BITMAP_FLAG; Paint(int flags) {}}
    static class Glass {Object bitmap; void setBitmap(Object b) {bitmap = b;}}
    static class ScrimOptions {
        static int single, both, failure;
        static void makeMenuBlurBitmap(Object v, Consumer<Object> ready) {
            single++;
            if (failure == 2) throw new IllegalStateException();
            if (failure == 0) ready.accept("menu");
        }
        static void makeGlobalBlurBitmaps(Object v, BiConsumer<Object, Object> ready) {
            both++;
            ready.accept("back", "menu");
        }
    }
    boolean blur;
    View scrimView = new View();
    Object pointContainer, blurBitmap;
    Paint blurPaint;
    Glass scrimBlur3SourceBitmap = new Glass();
    void setMenuBitmap(Object b) {
        assert scrimView == null || scrimView.alpha == 0;
        scrimBlur3SourceBitmap.setBitmap(b);
    }
""" + method(source, "private void captureBlur()") + """
    public static void main(String[] args) {
        Fixture f = new Fixture();
        for (int i = 0; i < 3; i++) {
            ScrimOptions.failure = i;
            f.scrimBlur3SourceBitmap.bitmap = "previous";
            try {f.captureBlur(); assert i != 2;} catch (IllegalStateException e) {assert i == 2;}
            assert f.scrimView.alpha == .35f;
            assert f.scrimBlur3SourceBitmap.bitmap == (i == 0 ? "menu" : null);
            assert f.blurBitmap == null && f.blurPaint == null;
        }
        assert ScrimOptions.single == 3 && ScrimOptions.both == 0;
        f.scrimView = null;
        f.blur = true;
        f.captureBlur();
        assert ScrimOptions.both == 1 && f.blurBitmap == "back";
    }
}
""")


def test_popup_relayout_preserves_entrance_height_and_row_clock(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/PopupSwipeBackLayout.java").read_text(encoding="utf-8")
    transform = method(source, "public void invalidateTransforms(boolean applyBackScaleY)")
    scales = transform[transform.index("if (!(getParent()"):transform.index("for (int i = 0; i < getChildCount()")]
    run_fixture(tmp_path, """
class Fixture {
    static class ActionBarPopupWindow {
        static class ActionBarPopupWindowLayout {
            boolean updateAnimation, pending;
            float scale;
            boolean isStartAnimationPending() {return pending;}
            int getMeasuredWidth() {return 100;}
            int getMeasuredHeight() {return 200;}
            int getPaddingTop() {return 0;}
            int getPaddingBottom() {return 0;}
            int getPaddingLeft() {return 0;}
            int getPaddingRight() {return 0;}
            void setBackScaleX(float v) {assert !updateAnimation;}
            void setBackScaleY(float v) {assert !updateAnimation; scale = v;}
        }
    }
    ActionBarPopupWindow.ActionBarPopupWindowLayout host = new ActionBarPopupWindow.ActionBarPopupWindowLayout();
    Object getParent() {return host;}
    void invalidateTransforms(boolean applyBackScaleY) {
        float fH = 100, fW = 100, tH = 200, tW = 100, transitionProgress = 0;
""" + scales + "\n}\n" + method(source, "private void syncLayoutTransforms()") + """
    public static void main(String[] args) {
        Fixture f = new Fixture();
        for (boolean animate : new boolean[]{true, false}) {
            f.host.updateAnimation = animate;
            f.host.scale = .16f;
            f.host.pending = true;
            f.syncLayoutTransforms();
            assert f.host.scale == .16f && f.host.updateAnimation == animate;
            f.host.pending = false;
            f.syncLayoutTransforms();
            assert f.host.scale == .5f && f.host.updateAnimation == animate;
        }
    }
}
""")


def test_plugin_menu_rebinds_only_when_visible_actions_change(tmp_path):
    source = (JAVA / "app/exteraless/plugins/menus/PluginsMenuWrapper.java").read_text(encoding="utf-8")
    rebuild = method(source, "public void rebuildMenu(List<MenuItemRecord> items)")
    run_fixture(tmp_path, """
import java.util.*;
class Fixture {
    record MenuItemRecord(String text) {}
    static class TextUtils {static boolean isEmpty(String s) {return s == null || s.isEmpty();}}
    static class MenuInjector {
        static boolean isVisible(MenuItemRecord item, Map<String, Object> data) {return data.containsKey(item.text);}
    }
    static class Container {int removals; void removeAllViews() {removals++;}}
    Container menuItemsContainer = new Container();
    Map<String, Object> contextData = new HashMap<>();
    ArrayList<MenuItemRecord> visibleItems = new ArrayList<>();
    List<MenuItemRecord> records = List.of(new MenuItemRecord(""), new MenuItemRecord("A"), new MenuItemRecord("B"));
    List<MenuItemRecord> currentItems() {return records;}
""" + method(source, "public boolean hasItems()") + method(source, "void updateContext(")
        + rebuild[:rebuild.index("Context context")] + """
    }
    public static void main(String[] args) {
        Fixture f = new Fixture();
        f.rebuildMenu(null);
        assert !f.hasItems();
        f.updateContext(Map.of("B", true));
        assert f.hasItems() && f.visibleItems.equals(List.of(f.records.get(2)));
        f.rebuildMenu(null);
        f.rebuildMenu(List.of(f.records.get(2)));
        assert f.menuItemsContainer.removals == 1;
        f.updateContext(Map.of("A", true));
        assert f.visibleItems.equals(List.of(f.records.get(1)));
        f.rebuildMenu(List.of());
        assert !f.hasItems() && f.menuItemsContainer.removals == 3;
    }
}
""")


def test_header_tile_preference_and_explicit_glass_are_independent(tmp_path):
    source = (JAVA / "org/telegram/ui/ActionBar/ActionBarPopupWindow.java").read_text(encoding="utf-8")
    methods = method(source, "void useHeaderMenuGlass") + method(source, "void restoreHeaderMenuStyle")
    run_fixture(tmp_path, """
class Fixture {
    boolean inheritsMenuStyle = true, inheritedTiles, inheritedSeparate, md3Menus, noBacking;
    static boolean tiles, separate;
    static boolean menus() {return tiles;}
    static boolean menuNoBacking() {return separate;}
    void restoreHeaderRowSelectors(Fixture f) {}
    METHODS
    public static void main(String[] args) {
        Fixture f = new Fixture();
        for (int mask=0; mask<8; mask++) {
            tiles = (mask & 1) != 0;
            separate = (mask & 2) != 0;
            boolean glass = (mask & 4) != 0;
            f.useHeaderMenuGlass(glass);
            assert f.md3Menus == (tiles && !glass);
            assert f.noBacking == (tiles && separate && !glass);
            f.restoreHeaderMenuStyle();
            assert !f.md3Menus && !f.noBacking;
        }
        f.inheritsMenuStyle = false;
        f.md3Menus = f.noBacking = true;
        f.useHeaderMenuGlass(true);
        assert f.md3Menus && f.noBacking;
    }
}
""".replace("METHODS", methods.replace("app.heartgram.tiles.ChatTiles.", "")))
