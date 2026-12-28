"""Exercise the layout math used by gift rows and the expandable caption."""
from test_hg4_visuals import JAVA, run_fixture


def test_gift_baselines_with_different_font_metrics(tmp_path):
    ui = JAVA / "org/telegram/ui"
    unique = (ui / "Stars/StarGiftUniqueActionLayout.java").read_text(encoding="utf-8")
    row = unique[unique.index("private static final class Row {"):unique.index("public StarGiftUniqueActionLayout(")]
    action = (ui / "Cells/ChatActionCell.java").read_text(encoding="utf-8")
    caption = action.split("giftPremiumTextMoreCenterY = ", 1)[1].split(";", 1)[0]
    assert "giftPremiumText.layout.getLineEnd(2) - 1" not in action
    run_fixture(tmp_path, """
class Fixture {
    static class AndroidUtilities {
        static int regular() { return 0; }
        static int bold() { return 1; }
    }
    record Layout(int baseline) {
        int getLineBaseline(int line) { return baseline + 21 * line; }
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
    """ + row + """
    public static void main(String[] args) {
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
