"""Exercise the player's actual animation cancellation and video-page selection on the host."""
from test_hg4_stories import body
from test_hg4_visuals import JAVA, run_fixture

PLAYER = JAVA / "com/exteragram/messenger/player"


def test_interrupted_cover_tint_keeps_displayed_color(tmp_path):
    sheet = (PLAYER / "MusicPlayerSheet.java").read_text("utf8")
    mini = (PLAYER / "mini/MiniPlayerUiHelper.java").read_text("utf8")
    run_fixture(tmp_path, """
class Fixture {
    static class ValueAnimator {
        Runnable end;
        boolean canceled;
        void cancel() { canceled = true; end.run(); }
    }
    ValueAnimator colorAnimator, surfaceAnimator;
    int displayed = 47;
    """ + body(sheet, "private void cancelColorAnimation(") + body(mini, "private void cancelSurfaceAnimation(") + """
    void test() {
        ValueAnimator full = colorAnimator = new ValueAnimator();
        ValueAnimator mini = surfaceAnimator = new ValueAnimator();
        full.end = () -> { if (colorAnimator == full) displayed = 100; };
        mini.end = () -> { if (surfaceAnimator == mini) displayed = 200; };
        cancelColorAnimation();
        cancelSurfaceAnimation();
        assert displayed == 47 && full.canceled && mini.canceled;
        assert colorAnimator == null && surfaceAnimator == null;
        cancelColorAnimation();
        cancelSurfaceAnimation();
    }
    public static void main(String[] args) { new Fixture().test(); }
}
""")


def test_canvas_only_plays_visible_pages(tmp_path):
    src = (PLAYER / "ui/CanvasBackground.java").read_text("utf8")
    selection = body(src, "public boolean draw(")
    selection = selection[selection.index("final int side ="):selection.index("if (rect.isEmpty() || alpha")]
    run_fixture(tmp_path, """
class Fixture {
    static class Receiver {
        boolean running, allow; int starts;
        boolean getAllowStartAnimation() { return allow; }
        void setAllowStartAnimation(boolean allow) { this.allow = allow; }
        void startAnimation() { running = true; starts++; }
        void stopAnimation() { running = false; }
    }
    static class Slot {
        String path = "video";
        Receiver receiver = new Receiver();
        """ + body(src, "void setPlaying(") + """
    }
    final int PREVIOUS = 0, CURRENT = 1, NEXT = 2;
    final Slot[] pool = {new Slot(), new Slot(), new Slot(), new Slot()}, slots = pool;
    Slot outgoing; int outgoingDirection; boolean playing;
    boolean isEmpty() { return false; }
    float width() { return 100; }
    """ + body(src, "public void setPlaying(") + body(src, "private void updatePlayback(") + """
    int draw(float offset, float alpha, float currentAlpha) {
        Fixture rect = this;
        float pageWidth = width(), previousAlpha = 1, nextAlpha = 1;
        """ + selection + """
        int mask = 0;
        for (int i = 0; i < pool.length; i++) if (pool[i].receiver.running) mask |= 1 << i;
        return mask;
    }
    void test() {
        setPlaying(true);
        assert draw(0, 1, 1) == 2 && draw(0, 1, 1) == 2;
        assert slots[CURRENT].receiver.starts == 1;
        assert draw(-30, 1, 1) == 6 && draw(-100, 1, 1) == 4;
        assert draw(30, 1, 1) == 3;
        outgoing = pool[3]; outgoingDirection = 1;
        assert draw(30, 1, 1) == 10;
        setPlaying(false);
        assert draw(30, 1, 1) == 0;
        setPlaying(true);
        assert draw(0, 1, 1) == 2 && draw(0, 0, 1) == 0;
        assert draw(0, 1, 0) == 0;
        slots[CURRENT].path = null;
        assert draw(0, 1, 1) == 0;
    }
    public static void main(String[] args) { new Fixture().test(); }
}
""")
