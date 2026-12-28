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


def test_md3_menu_colors_track_local_palette_and_keep_labels_legible(tmp_path):
    source = (JAVA / "app/heartgram/tiles/ChatTiles.java").read_text()
    tone = source[source.index("    private record MenuTone"):source.index("    public static int menuPaintColor")]
    run_fixture(tmp_path, """
class Fixture {
    static int amount, tint, brightness;
    static int tint() { return tint; }
    static int brightness() { return brightness; }
    static int menuDarkness() { return amount; }
    static class Theme {
        static int key_actionBarDefaultSubmenuBackground=0, key_actionBarDefaultSubmenuItem=1,
            key_featuredStickers_addButton=2;
        record ResourcesProvider(int[] colors) {}
        static int getColor(int key, ResourcesProvider rp) { return rp.colors[key]; }
    }
    static class ColorUtils {
        static int setAlphaComponent(int c,int a) { return (c & 0xffffff) | (a << 24); }
        static int blendARGB(int a,int b,float f) {
            int color=0;
            for (int i=0;i<32;i+=8)
                color |= (int)(((a>>>i)&255)*(1-f) + ((b>>>i)&255)*f) << i;
            return color;
        }
        static double channel(int c) {
            double v=(c&255)/255.;
            return v<=.04045 ? v/12.92 : Math.pow((v+.055)/1.055,2.4);
        }
        static double calculateLuminance(int c) {
            return .2126*channel(c>>16)+.7152*channel(c>>8)+.0722*channel(c);
        }
        static double calculateContrast(int a,int b) {
            double x=calculateLuminance(a)+.05,y=calculateLuminance(b)+.05;
            return Math.max(x,y)/Math.min(x,y);
        }
    }
    METHODS
    public static void main(String[] args) {
        int[] colors = {0,0,0xff38aeff};
        var rp = new Theme.ResourcesProvider(colors);
        for (boolean separate : new boolean[]{true,false}) {
            for (int bg : new int[]{0xff000000,0xff222222,0xff213451,0xffffffff,0xffffebcc}) {
                colors[0] = bg;
                colors[1] = ColorUtils.calculateLuminance(bg)<.5 ? -1 : 0xff222222;
                double last = 2;
                for (amount=0;amount<=50;amount+=10) {
                    int c = menuTileColor(rp,separate);
                    assert ColorUtils.calculateContrast(c,colors[1])>=4.5;
                    assert ColorUtils.calculateLuminance(c)<last;
                    last=ColorUtils.calculateLuminance(c);
                    if (bg==0xff213451) assert (c&255)>((c>>16)&255);
                    if (bg==0xffffebcc) assert (c&255)<((c>>16)&255);
                    assert c==menuTileColor(rp,separate);
                }
            }
        }
        amount=50;
        tint=1;
        int blue=menuTileColor(rp,false);
        colors[2]=0xffff3030;
        assert blue!=menuTileColor(rp,false);
        colors[0]=0xffffffff; colors[1]=0xff666666;
        brightness=-30;
        assert ColorUtils.calculateContrast(colors[1],menuTileColor(rp,true))>=4.5;
    }
}
""".replace("METHODS", method(source,"private static int adjust(int color, int accent") + tone))


def test_menu_swipe_observer_is_released_on_change_and_close(tmp_path):
    overlay = (JAVA / "org/telegram/ui/ActionBar/SimpleActionBarMenuOverlay.java").read_text()
    sub = (JAVA / "org/telegram/ui/Components/PopupSwipeBackLayout.java").read_text()
    fields = overlay[overlay.index("    private PopupSwipeBackLayout swipeBackListening;"):
                     overlay.index("    private final BlurredBackgroundColorProvider glassColors")]
    run_fixture(tmp_path, """
class Fixture {
    void invalidate() {}
    static class PopupSwipeBackLayout {
        interface OnSwipeBackProgressListener { void onSwipeBackProgress(PopupSwipeBackLayout v,float to,float f); }
        java.util.ArrayList<OnSwipeBackProgressListener> onSwipeBackProgressListeners = new java.util.ArrayList<>();
        LISTENERS
    }
    FIELDS
    public static void main(String[] args) {
        Fixture top = new Fixture();
        var a = new PopupSwipeBackLayout();
        var b = new PopupSwipeBackLayout();
        for(int i=0;i<100;i++) {
            top.listenToSwipe(a);
            top.listenToSwipe(a);
            assert a.onSwipeBackProgressListeners.size()==1;
            top.listenToSwipe(b);
            assert a.onSwipeBackProgressListeners.isEmpty();
            top.listenToSwipe(null);
            assert b.onSwipeBackProgressListeners.isEmpty();
        }
    }
}
""".replace("FIELDS",fields).replace("LISTENERS",method(sub,"public void addOnSwipeBackProgressListener")+
                                    method(sub,"public void removeOnSwipeBackProgressListener")))
