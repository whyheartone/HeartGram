"""Exercise the actual bounds used by the Wallet action buttons."""
from test_hg4_visuals import JAVA, run_fixture


def test_wallet_button_line_centers(tmp_path):
    ui = JAVA / "org/telegram/ui"
    wallet = (ui / "Wallet/WalletActivity.java").read_text(encoding="utf-8")
    for action in ("addFundsButton", "sendButton"):
        assert f"{action} = new ButtonWithCounterView(" in wallet
    for label in ("text", "copyButton", "copiedView", "showQrButton"):
        assert f"centerActionLabel({label});" in wallet

    button = (ui / "Stories/recorder/ButtonWithCounterView.java").read_text(encoding="utf-8")
    for label in ("text", "subText"):
        assert f"{label}.setIncludeFontPadding(false);" in button
    draw = button.split("float textWidth = text.getCurrentWidth();", 1)[1]
    primary = draw[draw.index("AndroidUtilities.rectTmp2.set("):draw.index("text.setAlpha(")]
    secondary = draw.split("if (subTextVisible) {", 1)[1].split("canvas.save();", 1)[0]
    run_fixture(tmp_path, """
class Fixture {
    static class Rect {
        int top, bottom;
        void set(int l, int t, int r, int b) {top=t; bottom=b;}
        void offset(int x, int y) {top+=y; bottom+=y;}
        float center() {return (top + bottom) / 2f;}
    }
    static class AndroidUtilities {static Rect rectTmp2 = new Rect();}
    int dp(int d) {return d * 3;}
    int height;
    int getMeasuredHeight() {return height;}
    int getMeasuredWidth() {return 450;}
    int getWidth() {return getMeasuredWidth();}
    record Label(int getHeight, float getCurrentWidth) {}
    void check(int height, int line, float subTextT) {
        this.height = height;
        Label text = new Label(line, 240), subText = new Label(41, 96);
        float textWidth = text.getCurrentWidth(), width = textWidth + 36;
""" + primary + """
        float center = AndroidUtilities.rectTmp2.center();
        assert center == height / 2f - (int)(dp(7) * subTextT);
        // A 24 dp inline drawable fits, including on an odd pixel button height.
        assert center >= dp(12) && center + dp(12) <= height;
""" + secondary + """
        assert AndroidUtilities.rectTmp2.center() == height / 2f + dp(11);
        assert width == textWidth + 36 : "subtitle moved the main counter";
    }
    public static void main(String[] args) {
        Fixture f = new Fixture();
        for (int h : new int[]{144,145}) for (int line : new int[]{47,48,71,72})
            for (float t : new float[]{0f,.5f,1f}) f.check(h, line, t);
    }
}
""")
