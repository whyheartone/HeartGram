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
                    float phase = Math.max(0, Math.min(1, (ms - delay - 32) / (ROW_WAVE_MS - 32)));
                    float alpha = waveProgress(phase);
                    assert alpha >= last && alpha <= 1;
                    assert inkOffset(phase) >= -1.001f && inkOffset(phase) < .1f;
                    last = alpha;
                }
                assert last == 1;
                previous = delay;
            }
        }
        assert rowDelay(1, 4) >= 40;
        assert MENU_ENTER_MS >= 380 && MENU_ENTER_MS <= 440;
        assert inkOffset(.7f) > 0 && inkOffset(1f) == 0;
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
