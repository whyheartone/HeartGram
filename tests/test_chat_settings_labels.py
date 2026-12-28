"""Chat Settings alignment and theme bindings for the rows around the wallpaper preview."""
from test_hg4_visuals import JAVA, run_fixture


UI = JAVA / "org/telegram/ui"


def test_name_color_matches_wallpaper_across_widths_and_directions(tmp_path):
    cell = (UI / "Cells/TextCell.java").read_text(encoding="utf-8")
    peer = (UI / "PeerColorActivity.java").read_text(encoding="utf-8").split("class ChangeNameColorCell ", 1)[1]
    offset = cell[cell.index("public static int iconTextStartDp("):].split("\n    }", 1)[0] + "\n}"
    measure = peer[peer.index("textStart = dp("):].split("\n        }", 1)[0]
    draw = peer[peer.index("float textX ="):].split("buttonText.draw(", 1)[0]
    assert "iconTextStartDp(offsetFromImage)" in cell
    assert "setContentDescription(buttonLabel)" in peer
    run_fixture(tmp_path, """
class Fixture {
    static class LocaleController { static boolean isRTL; }
    static class M3 { static boolean enabled; static boolean enabled() { return enabled; } }
    static class TextCell {
""" + offset.replace("app.exteraless.appearance.M3ListItems", "M3") + """
    }
    static class TextUtils {
        enum TruncateAt {END}
        static CharSequence ellipsize(CharSequence s, Object paint, int width, TruncateAt end) {
            return s.subSequence(0, Math.min(s.length(), width / 10));
        }
        static boolean equals(CharSequence a, CharSequence b) {return a.equals(b);}
    }
    static class Text {
        Object paint; CharSequence text = "";
        CharSequence getText() {return text;}
        void setText(CharSequence label) {text = label;}
        float getWidth() {return 10 * text.length();}
    }
    record Lock(int getIntrinsicWidth) {}
    Lock lock;
    boolean isChannelOrGroup;
    int textStart, lastLabelWidth = -1, width;
    int dp(int d) {return d;}
    int getMeasuredWidth() {return width;}
    final String buttonLabel = "long label ".repeat(4);
    final Text buttonText = new Text();
    float layout(int width) {
        this.width = width;
""" + measure + draw + """
        return textX;
    }
    public static void main(String[] args) {
        Fixture row = new Fixture();
        for (boolean m3 : new boolean[]{true, false}) {
            M3.enabled = m3;
            int start = m3 ? 60 : 71;
            assert TextCell.iconTextStartDp(64) == 64;
            for (int w : new int[]{320, 140, 740, 320}) {
                LocaleController.isRTL = false;
                assert row.layout(w) == start;
                float len = row.buttonText.getWidth();
                assert len <= Math.max(0, w - start - 100);
                assert (w == 740) == row.buttonLabel.equals(row.buttonText.getText());
                LocaleController.isRTL = true;
                assert row.layout(w) + len == w - start;
            }
        }
        row.isChannelOrGroup = M3.enabled = true;
        row.lock = new Lock(38);
        assert row.layout(320) >= 100 + 38 + 8 && row.textStart == 71;
    }
}
""")


def test_chat_settings_use_primary_titles_on_theme_changes():
    theme = (UI / "ThemeActivity.java").read_text(encoding="utf-8")
    preview = (UI / "DefaultThemesPreviewCell.java").read_text(encoding="utf-8")
    peer = (UI / "PeerColorActivity.java").read_text(encoding="utf-8")
    primary = "Theme.key_windowBackgroundWhiteBlackText"
    wallpaper = theme.split("cell.setSubtitle(getString(R.string.HGWallpaperTypes))", 1)[1].split("cell.setTextAndIcon", 1)[0]
    assert primary in wallpaper
    assert f"buttonText.setColor(Theme.getColor({primary}, resourcesProvider))" in peer
    assert f"dayNightCell.setColors(-1, {primary})" in preview
    assert f"browseThemesCell.setColors(Theme.key_windowBackgroundWhiteBlueText4, {primary})" in preview
    descriptions = [line for line in theme.splitlines() if 'TextCell.class}, new String[]{"textView"}' in line]
    assert any(primary in line for line in descriptions)
    assert all("FLAG_CHECKTAG" in line for line in descriptions)
