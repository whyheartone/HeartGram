"""Exercise the layout math used by gift rows and the expandable caption."""
from test_hg4_visuals import JAVA, run_fixture


def test_gift_baselines_with_different_font_metrics(tmp_path):
    ui = JAVA / "org/telegram/ui"
    unique = (ui / "Stars/StarGiftUniqueActionLayout.java").read_text(encoding="utf-8")
    row = unique[unique.index("private static final class Row {"):unique.index("public StarGiftUniqueActionLayout(")]
    action = (ui / "Cells/Messages/ButtonCardActionLayout.java").read_text(encoding="utf-8")
    caption = action.split("giftPremiumTextMoreCenterY = ", 1)[1].split(";", 1)[0]
    assert "getLineEnd(2) - 1" not in action
    geometry = action[action.index("private static float captionMoreX("):action.index("/** Measures the card under")]
    assert "giftPremiumText.y + giftPremiumText.layout.getHeight()" not in action
    assert "canvas.clipRect(AndroidUtilities.rectTmp)" in action
    run_fixture(tmp_path, """
class Fixture {
    static class AndroidUtilities {
        static int regular() { return 0; }
        static int bold() { return 1; }
    }
    record Layout(int baseline) {
        int getLineBaseline(int line) { return baseline + 21 * line; }
        float getLineLeft(int line) { assert line == 2; return 12.5f; }
        float getLineRight(int line) { assert line == 2; return 90.5f; }
        int getWidth() { return 103; }
        int getHeight() { return 146; }
    }
    static class Text {
        final int h, b;
        Text(CharSequence text, int size, int weight) {
            h = text.length();
            b = h * 2 / 3 + weight;
        }
        Layout getLayout() { return new Layout(b); }
        float getHeight() { return h; }
        float baselineAt(float centerY) { return centerY - h / 2f + b; }
    }
    static class TextLayout { Layout layout = new Layout(14); }
    TextLayout giftPremiumText;
    boolean giftPremiumTextCollapsed;
    int giftPremiumTextCollapsedHeight;
    """ + row + geometry + """
    public static void main(String[] args) {
        Fixture card = new Fixture();
        assert card.visibleCaptionHeight() == 0;
        card.giftPremiumText = new TextLayout();
        card.giftPremiumTextCollapsedHeight = 65;
        card.giftPremiumTextCollapsed = true;
        assert card.visibleCaptionHeight() == 65;
        card.giftPremiumTextCollapsed = false;
        assert card.visibleCaptionHeight() == 146;
        Layout third = card.giftPremiumText.layout;
        assert captionMoreX(third, 28, false) == 62.5f;
        assert captionMoreX(third, 28, true) == 12.5f;
        assert captionMoreX(third, 102, false) == 0;
        assert captionMoreX(third, 102, true) == 1;
        for (int w = 1; w <= third.getWidth(); w++) {
            for (boolean rtl : new boolean[]{true, false}) {
                float x = captionMoreX(third, w, rtl);
                assert x >= 0 && x + w <= third.getWidth();
            }
        }
        final float top = 33.5f;
        for (int h = 11; h <= 36; h++) for (int k = 11; k <= 36; k++) {
            Row row = new Row(top, "a".repeat(h), "b".repeat(k));
            assert row.name.baselineAt(row.nameY) == row.value.baselineAt(row.valueY);
            assert Math.min(row.nameY - h / 2f, row.valueY - k / 2f) == top;
            assert Math.max(row.nameY + h / 2f, row.valueY + k / 2f) == top + row.getHeight();
            Layout caption = row.name.getLayout();
            Text giftPremiumTextMore = row.value;
            float cy = """ + caption + """;
            assert giftPremiumTextMore.baselineAt(cy) == caption.getLineBaseline(2);
        }
    }
}
""")
