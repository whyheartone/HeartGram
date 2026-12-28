"""Bot command sheet sizing before and after the first list layout."""
from test_hg4_visuals import JAVA, run_fixture


def test_bot_sheet_fits_rows_and_leaves_scroll_hint(tmp_path):
    ui = JAVA / "org/telegram/ui"
    source = (ui / "Components/ChatActivityEnterView.java").read_text(encoding="utf8")
    start = source.index("        final int count =", source.index("private void updateBotCommandsMenuContainerTopPadding()"))
    sizing = source[start:source.index("        if (botCommandsMenuContainer.listView.getPaddingTop()", start)]
    row = (ui / "bots/BotCommandsMenuView.java").read_text(encoding="utf8")
    start = row.index("public static final int MIN_HEIGHT_DP", row.index("class BotCommandView"))
    minimum = row[start:row.index(";", start) + 1]
    run_fixture(tmp_path, """
class Fixture {
    static class BotCommandsMenuView { static class BotCommandView { MINIMUM } }
    record View(int getMeasuredHeight) {}
    record Adapter(int getItemCount) {}
    static int dp(int value) { return value * 2; }
    Fixture listView = this;
    View[] children;
    View getChildAt(int i) { return i < children.length ? children[i] : null; }
    int measure(int items, int viewport, View... children) {
        this.children = children;
        Fixture botCommandsMenuContainer = this;
        Adapter botCommandsAdapter = new Adapter(items);
        View sizeNotifierLayout = new View(dp(viewport));
        SIZING
        assert bottom == dp(4);
        return sizeNotifierLayout.getMeasuredHeight() - padding - bottom;
    }
    public static void main(String[] args) {
        var fixture = new Fixture();
        View normal = new View(dp(48)), wrapped = new View(dp(60));
        assert fixture.measure(1, 600) == dp(48);
        assert fixture.measure(4, 600, normal, wrapped) == dp(48 * 3 + 60);
        assert fixture.measure(5, 600) == dp(48 * 5);
        assert fixture.measure(5, 600, normal, normal, normal, normal, wrapped) == dp(48 * 4 + 60);
        int first = fixture.measure(50, 600);
        assert first == dp(48 * 5 + 12);
        assert fixture.measure(50, 600, normal, normal, normal, normal, normal, wrapped) == first;
        assert fixture.measure(50, 600, wrapped, normal, normal, normal) == first + dp(12);
        assert fixture.measure(50, 140, wrapped, wrapped) == dp(136);
    }
}
""".replace("MINIMUM", minimum).replace("SIZING", sizing))
