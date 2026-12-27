"""Host checks for settings, badges and drawer presentation. Rendering still needs Android."""
import re
import xml.etree.ElementTree as ET

from test_hg4_visuals import JAVA, MAIN, run_fixture


def test_badges_use_digit_bounds_and_refresh_on_font_change(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/DigitMetrics.java").read_text()
    run_fixture(tmp_path, source[source.index("final class DigitMetrics"):] + """
class Typeface {}
class Rect {
    int top, bottom;
    boolean isEmpty() { return top >= bottom; }
    float exactCenterY() { return (top + bottom) / 2f; }
}
class Paint {
    Typeface face;
    int calls, top = -11, bottom = 2;
    float size = 14;
    Typeface getTypeface() { return face; }
    float getTextSize() { return size; }
    float ascent() { return -15; }
    float descent() { return 5; }
    void getTextBounds(String text, int from, int to, Rect out) {
        assert text.substring(from, to).equals("0123456789");
        calls++;
        out.top = top;
        out.bottom = bottom;
    }
}
class Layout {
    Paint paint = new Paint();
    Paint getPaint() { return paint; }
    int getLineBaseline(int line) { assert line == 0; return 13; }
}
class Fixture {
    public static void main(String[] args) {
        DigitMetrics metrics = new DigitMetrics();
        Layout layout = new Layout();
        Paint p = layout.paint;
        assert metrics.baseline(p, 12) == 16.5f;
        assert metrics.layoutTop(layout, 12) == 3.5f;
        assert metrics.baseline(p, 30) == 34.5f && p.calls == 1;
        p.face = new Typeface();
        p.top = -16;
        assert metrics.baseline(p, 12) == 19 && p.calls == 2;
        p.size = 10;
        p.top = p.bottom = 0;
        assert metrics.baseline(p, 12) == 17 && p.calls == 3;
    }
}
""")


def test_drawer_icon_choices_and_resources(tmp_path):
    folder = JAVA / "app/exteraless/drawer"
    icons = (folder / "DrawerIconSet.java").read_text()
    entries = (folder / "MainMenuItem.java").read_text()
    strings = set(re.findall(r"R\.string\.(\w+)", icons))
    for locale in ("values", "values-ru"):
        root = ET.parse(MAIN / "res" / locale / "hg_drawer_icon_strings.xml")
        assert strings <= {item.get("name") for item in root.findall("string")}
    drawables = set(re.findall(r"R\.drawable\.(\w+)", icons))
    assert drawables <= {p.stem for p in (MAIN / "res").glob("drawable*/*")}

    def resources(kind, names):
        fields = "".join(f"static final int {name}={i};" for i, name in enumerate(sorted(names), 1))
        return "static class " + kind + " {" + fields + "}"

    run_fixture(tmp_path, "class R {" + resources("string", strings) + resources("drawable", drawables)
                + "}" + entries[entries.index("public enum"):].replace("public enum", "enum")
                + icons[icons.index("public final class"):].replace("public final class", "final class")
                + """
class Theme {
    static int event;
    static int getEventType() { return event; }
}
class AppearanceConfig {
    static AppearanceConfig drawerIconSet = new AppearanceConfig();
    int value;
    int Int() { return value; }
}
class Fixture {
    public static void main(String[] args) {
        for (int i = 0; i < 3; i++) {
            Theme.event = i;
            assert DrawerIconSet.season() == i + 2;
        }
        for (int i = 1; i < DrawerIconSet.COUNT; i++) {
            AppearanceConfig.drawerIconSet.value = i;
            assert DrawerIconSet.season() == i;
            assert DrawerIconSet.icon(9999, -1) == -1;
            assert (DrawerIconSet.icon(MainMenuItem.SETTINGS.getId(), -1) == -1) == (i == 1);
        }
        assert DrawerIconSet.icon(MainMenuItem.PROFILE.getId(), -1) == R.drawable.baseline_person_24;
        AppearanceConfig.drawerIconSet.value = DrawerIconSet.COUNT;
        assert DrawerIconSet.current() == 1;
    }
}
""")


def test_wallpaper_reset_is_local_to_crop():
    nav = (JAVA / "app/exteraless/settings/OpenExteraAppNavigationActivity.java").read_text()
    reset = nav.split("if (id == ID_RESET_WALLPAPER)", 1)[1].split("return;", 1)[0]
    assert set(re.findall(r'\.remove\("([^"]+)"\)', reset)) == {
        "drawer_wallpaper_" + key for key in ("height", "x", "y", "zoom")
    }
    assert ".clear()" not in reset and ".setValue(" in reset
    preview = nav.split("private View wallpaperPreview()", 1)[1].split("return frame;", 1)[0]
    assert "DrawerHeaderView" in preview and "setClipToOutline(true)" not in preview
