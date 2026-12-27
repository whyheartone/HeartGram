"""Exercise the actual Java timing and adapter update paths without an Android runtime."""
from test_hg4_visuals import JAVA, run_fixture


def test_message_wave(tmp_path):
    source = (JAVA / "org/telegram/ui/ActionBar/ActionBarPopupWindow.java").read_text()
    timing = source[source.index("    private static final int ROW_WAVE_MS"):source.index("    private static void revealRow")]
    run_fixture(tmp_path, "class Fixture {\n" + timing + """
    public static void main(String[] args) {
        for (int count : new int[]{1, 2, 4, 7, 12, 31}) {
            float previous = -1;
            for (int i = 0; i < count; i++) {
                float delay = rowDelay(i, count);
                assert delay > previous;
                assert delay <= WAVE_SPAN_MS + .001f;
                assert delay + ROW_WAVE_MS <= MENU_ENTER_MS;
                float last = 0;
                for (int ms = 0; ms <= MENU_ENTER_MS; ms++) {
                    float alpha = cascadeAt(ms - delay);
                    assert alpha >= last && alpha <= 1;
                    last = alpha;
                }
                assert last == 1;
                previous = delay;
            }
        }
        assert rowDelay(0, 4) == 45 && rowDelay(1, 4) == 80;
        assert iconDelay(0, 4) == 100 && iconDelay(3, 4) == 205;
        assert iconDelay(11, 12) <= WAVE_SPAN_MS + .001f;
        assert PLATE_ENTER_MS >= 380 && PLATE_ENTER_MS <= 440;
        assert cascadeAt(0) == 0 && cascadeAt(200) == .96875f && cascadeAt(400) == 1;
        // The width leads the height, followed by one small rebound. The first
        // third is gentler than the old cubic profile, especially on tall lists.
        assert messageWidthAt(0) == 0 && messageHeightAt(0) == 0;
        assert messageWidthAt(66) > .35f && messageWidthAt(66) < .45f;
        assert messageHeightAt(66) > .22f && messageHeightAt(66) < .3f;
        assert messageWidthAt(133) > .80f && messageHeightAt(133) > .65f;
        assert messageHeightAt(200) > .90f && messageHeightAt(200) < 1;
        for (boolean horizontal : new boolean[]{true, false}) {
            float peak = 0, last = 0;
            boolean returning = false;
            for (int ms = 0; ms <= MENU_ENTER_MS; ms++) {
                float value = horizontal ? messageWidthAt(ms) : messageHeightAt(ms);
                if (value < last) returning = true;
                if (returning) assert value <= last + .000001f && value >= 1;
                for (int size : new int[]{140, 400, 900, 2400}) {
                    float fitted = fitRebound(value, size, 6);
                    assert fitted >= 0 && (fitted - 1f) * size <= 6.001f;
                }
                peak = Math.max(peak, value);
                last = value;
            }
            assert returning && peak > 1.014f && peak < 1.02f;
        }
        assert messageWidthAt(PLATE_ENTER_MS) == 1 && messageHeightAt(PLATE_ENTER_MS) == 1;
    }
}
""")


def test_swipe_page_does_not_restart_the_entrance(tmp_path):
    source = (JAVA / "org/telegram/ui/ActionBar/ActionBarPopupWindow.java").read_text()
    timing = source[source.index("    private static final int ROW_WAVE_MS"):source.index("    private static void revealRow")]
    motion = source[source.index("        private ArrayList<View> messageRows"):source.index("        // A canvas transform alone")]
    motion = motion.replace("tw.nekomimi.nekogram.ui.components.GroupedIconsView.ActionBarRow", "Bar")
    run_fixture(tmp_path, """
import java.util.ArrayList;
class Fixture {
    static final int VISIBLE = 0;
    static class View {
        static final int LAYOUT_DIRECTION_RTL = 1;
        int direction;
        int getLayoutDirection() {return direction;}
        float alpha, dx, dy, transitionProgress;
        void setTranslationX(float x) {dx = x;}
        ArrayList<View> children = new ArrayList<>();
        int getChildCount() {return children.size();}
        View getChildAt(int i) {return children.get(i);}
        void setTranslationY(float y) {dy = y;}
        void setAlpha(float a) {alpha = a;}
        int getVisibility() {return VISIBLE;}
        boolean isEnabled() {return true;}
        void invalidate() {}
    }
    static class GapView extends View {}
    static class Bar extends View {}
    boolean messageGroupMotion;
    float groupX, groupY, groupPlateAlpha, groupInkAlpha;
    View linearLayout = new View(), sectionBreak = new View(), swipeBackLayout = new View();
    int getMeasuredWidth() {return 248;}
    int getVisibleHeight() {return 480;}
    int dp(int value) {return value;}
    int getTop() {return 0;}
    void setTranslationY(float y) {}
    void invalidate() {}
""" + timing + motion + """
    public static void main(String[] args) {
        Fixture p = new Fixture();
        for (int i = 0; i < 6; i++) p.linearLayout.children.add(new View());
        p.linearLayout.children.add(p.sectionBreak);
        Bar icons = new Bar();
        for (int i = 0; i < 4; i++) icons.children.add(new View());
        p.linearLayout.children.add(icons);
        View last = icons.getChildAt(3);
        for (int hz : new int[]{60, 90, 120, 144}) {
            p.prepareMessageGroupMotion();
            assert p.waveCount == 7 && p.groupY == 0 && last.alpha == 0;
            icons.direction = hz == 90 ? 1 : 0;
            p.advanceGroupEntrance(132);
            assert p.groupY > 0 && p.groupY < 1;
            assert icons.getChildAt(0).alpha > 0 && icons.getChildAt(1).alpha == 0;
            assert last.dy == 0 && last.dx == (hz == 90 ? -12 : 12);
            assert p.linearLayout.getChildAt(0).dy < 0 && p.linearLayout.getChildAt(0).dx == 0;
            p.swipeBackLayout.transitionProgress = .12f;
            p.advanceGroupEntrance(148);
            p.swipeBackLayout.transitionProgress = 0;
            for (float ms = 148 + 1000f/hz; ms < MENU_ENTER_MS; ms += 1000f/hz) {
                p.advanceGroupEntrance(ms);
                assert p.groupX == 1 && p.groupY == 1 && last.alpha == 1 && last.dy == 0 && last.dx == 0;
            }
        }
    }
}
""")


def test_interrupt_and_reopen_settings_group(tmp_path):
    source = (JAVA / "tw/nekomimi/nekogram/settings/BaseNekoSettingsActivity.java").read_text()
    update = source.split("    protected final void updateGroupRows", 1)[1].split("\n    }", 1)[0]
    run_fixture(tmp_path, """
import java.util.HashMap;
class Fixture {
    final Object PARTIAL = new Object();
    int rowCount = 8, next = 11, changes, resets, ends, updated;
    boolean moving;
    HashMap<Integer, String> rowMapReverse = new HashMap<>();
    Fixture listAdapter = this, listView = this;
    boolean isAnimating() { return moving; }
    Fixture getItemAnimator() { return this; }
    void endAnimations() { moving = false; ends++; }
    void updateRows() { assert !moving; rowCount = next; }
    void notifyDataSetChanged() { resets++; }
    void notifyItemRangeInserted(int p, int n) { assert p == 4 && n == 3; changes++; moving = true; }
    void notifyItemRangeRemoved(int p, int n) { assert p == 4 && n == 3; changes--; moving = true; }
    void notifyItemChanged(int p, Object payload) { assert p == 3 && payload == PARTIAL; updated++; }
    protected final void updateGroupRows""" + update + """
    }
    public static void main(String[] args) {
        Fixture f = new Fixture();
        f.rowMapReverse.put(3, "group");
        f.updateGroupRows(3);
        f.next = 8;
        f.updateGroupRows(3);
        f.next = 11;
        f.updateGroupRows(3);
        assert f.ends == 2 && f.changes == 1 && f.updated == 3 && f.resets == 0;
        f.updateGroupRows(-1);
        assert f.resets == 1 && f.updated == 3;
    }
}
""")


def test_plugin_page_does_not_duplicate_message_controls():
    chat = (JAVA / "org/telegram/ui/ChatActivity.java").read_text()
    assert chat.count("GroupedIconsView.appendActions(") == 1
    assert "appendPluginActions(" not in chat
    assert "addViewToSwipeBack(pluginPage)" in chat


def test_chat_header_fade_stays_inside_toolbar_and_visible_panels(tmp_path):
    source = (JAVA / "app/exteraless/appearance/ChatHeaderUiHelper.java").read_text()
    fade = source[source.index("    public static int getChatTopFadeHeight()"):
                  source.index("    public static float getTopPanelActionBarGapOffset")]
    run_fixture(tmp_path, """
class Fixture {
    static boolean md3;
    static boolean isMaterial3ChatHeaderStyle() {return md3;}
    static class AndroidUtilities {
        static float density;
        static int dp(float d) {return (int)Math.ceil(density*d);}
    }
    static class Theme {static int key_windowBackgroundGray = 42;}
    static class ActionBar {
        static final int VISIBLE=0;
        int height, visibility;
        int getMeasuredHeight(){return height;}
        int getVisibility(){return visibility;}
    }
    static class ChatActivityFadeView {
        int alpha, zone, height, color;
        void setFadeTopAlpha(int a){alpha=a;}
        void setFadeZoneTop(int z){zone=z;}
        void setTopFadeColor(int c){color=c;}
        void setFadeHeightTop(int h){height=h;}
    }
""" + fade + """
    public static void main(String[] args) {
        for(float density: new float[]{1, 1.5f, 2.75f, 3.125f, 4}) {
            AndroidUtilities.density=density;
            ActionBar bar=new ActionBar();
            bar.height=AndroidUtilities.dp(84);
            for (int extra: new int[]{0,1,7,48,95,154}) {
                int visible=bar.height+AndroidUtilities.dp(extra);
                ChatActivityFadeView f=new ChatActivityFadeView();
                md3=false;
                bar.visibility=ActionBar.VISIBLE;
                setupChatTopFade(f,bar,99,visible);
                assert f.zone==visible && f.height==AndroidUtilities.dp(48) && f.alpha==255;
                md3=true;
                setupChatTopFade(f,bar,99,visible);
                assert f.zone==bar.height+AndroidUtilities.dp(42)+Math.round(.5f*(visible-bar.height));
                assert f.color==99 && f.height==AndroidUtilities.dp(78);
                bar.visibility=8;
                setupChatTopFade(f,bar,99,visible);
                assert f.alpha==0;
            }
        }
    }
}
""")
