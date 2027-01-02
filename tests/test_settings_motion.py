"""Exercise the actual Java timing and adapter update paths without an Android runtime."""
from test_hg4_visuals import JAVA, run_fixture


def test_paused_voice_duration_and_transcription_controls():
    ui = JAVA / "org/telegram/ui"
    player = (ui / "Components/RecordedAudioPlayerView.java").read_text("utf8")
    assert "text.setCenterDigits(true);" in player
    assert "canvas.translate(badgeRect.left + dp(21.66f), badgeRect.centerY());" in player
    assert "canvas.translate(pillRect.left + dp(8 + 12 + 4), cy);" in player

    field = (ui / "VoiceLive/VoiceFieldOverlay.java").read_text("utf8")
    assert "if (p == 0) delegate.onSaveTextToggle();" in field
    assert "if (p == 8) delegate.onSendText();" in field


def test_cancelled_popup_does_not_flash_unrevealed_rows(tmp_path):
    source = (JAVA / "org/telegram/ui/ActionBar/ActionBarPopupWindow.java").read_text(encoding="utf-8")
    cascade = source.index("        content.clipChildren = true;", source.index("public static AnimatorSet startAnimation("))
    popup = source.index("final ActionBarPopupWindowLayout opening = content;")
    def listener(start):
        begin = source.index("new AnimatorListenerAdapter() {", start)
        return source[begin:source.index("});", begin) + 1]

    run_fixture(tmp_path, """
import java.util.*;
class Fixture {
    static class Animator {}
    static class AnimatorListenerAdapter {
        public void onAnimationCancel(Animator animation) {}
        public void onAnimationEnd(Animator animation) {}
    }
    static class View {
        float alpha, y = 6;
        boolean enabled = true;
        void setAlpha(float value) {alpha = value;}
        void setTranslationY(float value) {y = value;}
        boolean isEnabled() {return enabled;}
        void invalidate() {}
    }
    static class GapView extends View {}
    static class Panel {
        boolean startAnimationPending = true;
        View linearLayout = new View();
        Map<View, Animator> itemAnimators = new IdentityHashMap<>();
        View[] rows = {new View(), new View(), new View(), new GapView()};
        int getItemsCount() {return rows.length;}
        View getItemAt(int i) {return rows[i];}
    }
    static Animator windowAnimatorSet;
    public static void main(String[] args) {
        for (boolean cancel : new boolean[]{true, false}) {
            for (boolean independentRows : new boolean[]{true, false}) {
                Panel content = new Panel(), opening = content;
                View[] rows = content.rows;
                rows[0].alpha = .38f;
                rows[1].enabled = false;
                if (independentRows) content.itemAnimators.put(rows[0], new Animator());
                AnimatorListenerAdapter listener = independentRows ?
""" + listener(popup) + " : " + listener(cascade) + """;
                Animator animation = windowAnimatorSet = new Animator();
                if (cancel) listener.onAnimationCancel(animation);
                listener.onAnimationEnd(animation);
                assert !content.startAnimationPending;
                if (independentRows) assert windowAnimatorSet == null;
                assert rows[0].alpha == (cancel || independentRows ? .38f : 1f);
                assert rows[1].alpha == (cancel ? 0f : .5f);
                assert rows[2].alpha == (cancel ? 0f : 1f);
                assert rows[2].y == (cancel ? 6f : 0f);
                assert rows[3].alpha == 0;
            }
        }
    }
}
""")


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
    assert "popupLayout.deferPage(pluginPage)" in chat


def test_emoji_pack_details_stay_inside_the_message_menu_background():
    chat = (JAVA / "org/telegram/ui/ChatActivity.java").read_text(encoding="utf-8")
    # beginActionRow closes the list plate. A view appended after it would
    # appear unbacked over the chat, even if the footer itself looks correct.
    actions = chat.index("GroupedIconsView.appendActions(")
    end = chat.index("popupLayout.setFitItems(true)", actions)
    packs = chat.index("if (!stickerSets.isEmpty() && !getMessagesController().premiumFeaturesBlocked())")
    separator = chat.index("new ActionBarPopupWindow.GapView", packs)
    hint = chat.index("new MessageContainsEmojiButton(", packs)
    assert separator < hint < actions
    assert "popupLayout.getItemsCount() > 0" in chat[packs:separator]
    assert "new EmojiPacksAlert(" in chat[hint:actions]
    assert "popupLayout.addView(button," in chat[hint:actions]
    assert "popupLayout.addView(" not in chat[actions:end]
    assert "button.setMinimumWidth(dp(MessageMenuStyle.MIN_ROW_WIDTH_DP))" in chat[hint:actions]
    assert "MessageContainsEmojiButton.MESSAGE_MENU_TYPE" in chat[hint:actions]
    footer = chat.index("ReactionsContainerLayout finalReactionsLayout1", actions)
    assert "new MessageContainsEmojiButton(" not in chat[actions:footer]
    assert "popupLayout.precalculateHeight()" not in chat[hint:end]


def test_message_pack_loading_cannot_push_the_action_row_below_the_popup():
    source = (JAVA / "org/telegram/ui/Components/MessageContainsEmojiButton.java").read_text(encoding="utf-8")
    # The first AT_MOST pass measures against the screen. LinearLayout may narrow
    # a MATCH_PARENT child in a second pass without updating its total height.
    measure = source.split("protected void onMeasure(", 1)[1].split("setPadding(", 1)[0]
    assert "type == MESSAGE_MENU_TYPE" in measure
    assert "resolveSize(getMinimumWidth(), widthMeasureSpec)" in measure
    assert "menuName == null ? 48 : 52" in measure
    assert "MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)" in measure
    row = source.split("private void buildMenuPack(", 1)[1].split("private int lastLineMargin", 1)[0]
    assert "line.setSingleLine(true)" in row and "TextUtils.TruncateAt.END" in row
    assert 'formatPluralString("EmojiPackCount"' in row
    assert "setContentDescription(menuLabel.getText() +" in row
    assert "requestLayout()" not in row and "loadAnimator" not in row
    assert "emojiDrawable.addView(this)" in row
    assert "emojiDrawable.removeView(this)" in source
    assert "loadingDrawableBoundsSet && loadT < 1f" in source


def test_footer_gap_and_lazy_pages(tmp_path):
    source = (JAVA / "org/telegram/ui/ActionBar/ActionBarPopupWindow.java").read_text(encoding="utf-8")
    page = source[source.index("        public DeferredPage deferPage"):source.index("        public void setGlassBackgroundFactory")]
    geometry = source[source.index("        private static int listPlateBottom"):source.index("        private void drawPopupContents")]
    run_fixture(tmp_path, """
class Fixture {
    static class View {
        interface OnLayoutChangeListener {void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob);}
        interface OnClickListener {void onClick(View v);}
        interface OnLongClickListener {boolean onLongClick(View v);}
        static class Params {int width;}
        Params params = new Params();
        OnLayoutChangeListener listener;
        boolean laidOut;
        boolean isLaidOut(){return laidOut;}
        void addOnLayoutChangeListener(OnLayoutChangeListener l){listener=l;}
        void removeOnLayoutChangeListener(OnLayoutChangeListener l){assert l==listener;listener=null;}
        Params getLayoutParams(){return params;}
        void layout(){laidOut=true; if(listener != null)listener.onLayoutChange(this,0,0,320,450,0,0,0,0);}
    }
    static class Host {
        View child;
        boolean shown;
        int visits;
        int getMeasuredWidth(){return 320;}
        boolean isForegroundOpen(){return shown;}
        void openForeground(int index){assert index==1 && child.laidOut;shown=true; visits++;}
        View getChildAt(int index){assert index==1;return child;}
    }
    Host swipeBackLayout=new Host();
    int addViewToSwipeBack(View page){assert swipeBackLayout.child==null;swipeBackLayout.child=page;return 1;}
    boolean attached=true;
    boolean isAttachedToWindow(){return attached;}
""" + page + geometry + """
    public static void main(String[] args) {
        Fixture f=new Fixture();
        int[] constructions={0};
        var page=f.deferPage(()->{constructions[0]++;return new View();});
        var host=f.swipeBackLayout;
        assert constructions[0]==0;
        f.attached=false;
        page.onClick(null);
        assert constructions[0]==0;
        f.attached=true;
        page.onClick(null);page.onClick(null);
        assert constructions[0]==1 && host.child.params.width==320 && !host.shown;
        host.child.layout();
        assert host.shown && host.visits==1 && host.child.listener==null;
        page.onClick(null);
        assert host.visits==1;
        host.shown=false;
        assert page.onLongClick(null);
        assert host.visits==2 && constructions[0]==1;

        Fixture closing=new Fixture();
        var delayed=closing.deferPage(View::new);
        delayed.onClick(null);
        closing.attached=false;
        closing.swipeBackLayout.child.layout();
        assert closing.swipeBackLayout.visits==0;
        for(int main:new int[]{50,150,480,813}) for(int nested:new int[]{80,110,325,900}) {
            for(int i=0;i<=100;i++) {
                float t=i/100f;
                int visible=Math.round((main+64)*(1-t)+nested*t);
                int h=listPlateBottom(visible,main,t);
                assert h<=visible && h>=0;
                if(t<=.5f) assert h<=main;
                if(t==0) assert h==main;
                if(t==1) assert h==nested;
                assert listPlateBottom(visible,visible,t)==visible;
            }
        }
    }
}
""")


def test_camera_group_motion(tmp_path):
    source = (JAVA / "app/exteraless/settings/OpenExteraChatsActivity.java").read_text()
    configure = source[source.index("    private void configureCameraExpansion"):
                       source.index("    private void updateMediaRows")]
    run_fixture(tmp_path, """
class Fixture {
    static class SharedConfig {
        static boolean enabled;
        static boolean animationsEnabled(){return enabled;}
    }
    static class CubicBezierInterpolator {static int EASE_OUT=1,EASE_OUT_QUINT=2;}
    static class DefaultItemAnimator {
        long moveDelay,moveDuration,removeDuration,addDelay,stagger,addDuration;
        void setInterpolator(int i){}
        void setMoveInterpolator(int i){}
        void setMoveDelay(long v){moveDelay=v;}
        void setMoveDuration(long v){moveDuration=v;}
        void setRemoveDuration(long v){removeDuration=v;}
        void setAddDelay(long v){addDelay=v;}
        void setDelayIncrement(long v){stagger=v;}
        void setAddDuration(long v){addDuration=v;}
    }
    DefaultItemAnimator animator=new DefaultItemAnimator();
    Fixture listView=this;
    Object getItemAnimator(){return animator;}
""" + configure + """
    public static void main(String[] args) {
        Fixture f=new Fixture();
        var a=f.animator;
        for(boolean enabled:new boolean[]{true,false,true}){
            SharedConfig.enabled=enabled;
            for(boolean opening:new boolean[]{true,false,true,false}){
                f.configureCameraExpansion(opening);
                if(!enabled){
                    assert a.moveDelay+a.moveDuration+a.removeDuration+a.addDelay+a.stagger+a.addDuration==0;
                } else if(opening){
                    assert a.moveDelay==0 && a.addDelay>0 && a.stagger>0;
                    long last=a.addDelay+5*a.stagger+a.addDuration;
                    assert Math.abs(last-a.moveDuration)<50;
                } else {
                    assert a.stagger==0 && a.moveDelay>0 && a.moveDelay<=a.removeDuration;
                }
            }
        }
    }
}
""")


def test_chat_header_wallpaper_and_md3_with_and_without_top_panels(tmp_path):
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
        boolean classic;
        void setClassicChatHeader(boolean enabled){classic=enabled;}
        void clearTopFadeColor(){color=0;}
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
                assert f.classic && f.zone==visible && f.height==AndroidUtilities.dp(48) && f.alpha==255;
                md3=true;
                setupChatTopFade(f,bar,99,visible);
                assert f.zone==bar.height+AndroidUtilities.dp(42)+Math.round(.5f*(visible-bar.height));
                assert f.color==99 && f.height==AndroidUtilities.dp(78) && !f.classic;
                md3=false;
                setupChatTopFade(f,bar,99,visible);
                assert f.color==0 && f.classic && f.height==AndroidUtilities.dp(48);
                assert f.zone==visible;
                bar.visibility=8;
                setupChatTopFade(f,bar,99,visible);
                assert f.alpha==0;
            }
        }
    }
}
""")


def test_haptic_layout_guard(tmp_path):
    base = (JAVA / "tw/nekomimi/nekogram/settings/BaseNekoSettingsActivity.java").read_text()
    haptics = (JAVA / "app/heartgram/settings/HapticsActivity.java").read_text()
    # These two unrelated HeaderCell classes have the same simple name.
    header = "import tw.nekomimi.nekogram.ui.cells.HeaderCell;"
    assert header in base and header in haptics
    assert "fullWidthHolder(new HapticProfileSelector" in haptics
    selector = (JAVA / "app/heartgram/settings/HapticProfileSelector.java").read_text()
    pad = selector[selector.index("        Pad(Context context"):selector.index("        @Override protected void onDraw")]
    # InsetDrawable supplies its own padding and would reset the space above the caption.
    assert pad.index("setBackground(") < pad.index("setPadding(")
    guard = base[base.index("    protected final void runWhenListReady"):base.index("    protected abstract void onItemClick")]
    run_fixture(tmp_path, """class Fixture {
        boolean isFinished, paused;
        boolean isFinishing() { return false; }
        boolean isPaused() { return paused; }
        static class BaseListAdapter {}
        BaseListAdapter listAdapter = new BaseListAdapter();
        class RecyclerListView {
            boolean busy, attached = true;
            Runnable pending;
            BaseListAdapter getAdapter() { return listAdapter; }
            boolean isComputingLayout() { return busy; }
            boolean isAttachedToWindow() { return attached; }
            void postOnAnimation(Runnable task) { pending = task; }
            void frame() { Runnable task = pending; pending = null; task.run(); }
        }
        RecyclerListView listView = new RecyclerListView();
    """ + guard + """
        int count;
        void check() {
            Runnable update = () -> { assert !listView.busy; count++; };
            runWhenListReady(update);
            assert count == 1;
            listView.busy = true;
            runWhenListReady(update);
            assert count == 1;
            listView.busy = false;
            listView.frame();
            assert count == 2;
            for (int i = 0; i < 5; i++) {
                listView.busy = true;
                runWhenListReady(update);
                listView.busy = i == 0;
                paused = i == 1;
                listView.attached = i != 2;
                if (i == 3) listAdapter = new BaseListAdapter();
                isFinished = i == 4;
                listView.frame();
                assert count == 2 && listView.pending == null;
                paused = false;
                listView.attached = true;
            }
        }
        public static void main(String[] args) { new Fixture().check(); }
    }""")


def test_spoiler_mask_bounds(tmp_path):
    components = JAVA / "org/telegram/ui/Components"
    source = (components / "spoilers/SpoilerEffect.java").read_text()
    start = source.index("spoilerEffect.setBounds(", source.index("private static void addSpoilerRangeInternal"))
    bounds = source[start:source.index(";", start) + 1]
    editor = (components / "EditTextEffects.java").read_text()
    mask = editor[editor.index("canvas.getClipBounds(rect)"):editor.index("eff.draw(canvas)")]
    assert "Rect.intersects(rect, b)" in mask
    assert "getScrollY()" not in mask
    run_fixture(tmp_path, """class Fixture {
        static void apply(float left, float top, float right, float bottom, int mostleft, int mostright) {
            Fixture spoilerEffect = new Fixture();
            """ + bounds + """
        }
        static int l, t, r, b;
        void setBounds(int left, int top, int right, int bottom) {
            l = left; t = top; r = right; b = bottom;
        }
        public static void main(String[] args) {
            // Last Cyrillic glyph at a fractional advance must stay inside the mask.
            apply(102.828125f, 4, 215.64453f, 38, 0, 550);
            assert l == 102 && r == 216 && t == 4 && b == 38;
            apply(0, 4, 216, 38, 0, 550);
            assert l == 0 && r == 216;
            apply(3.9f, 4, 260.5f, 38, 10, 250);
            assert l == 10 && r == 250;
            apply(-.1f, 4, 260.5f, 38, -2, -2);
            assert l == -1 && r == 261;
        }
    }""")


def test_video_wallpaper_visibility_and_parallax(tmp_path):
    chat = (JAVA / "org/telegram/ui/ChatActivity.java").read_text(encoding="utf-8")
    frame = (JAVA / "org/telegram/ui/Components/SizeNotifierFrameLayout.java").read_text(encoding="utf-8")
    start = chat.index("private final Runnable syncVideoWallpaper =")
    sync = chat[start:chat.index("};", start)+2]
    pause = frame[frame.index("    public void pauseVideoWallpaper()"):frame.index("    public boolean hasVideoWallpaper()")]
    lifecycle = frame[frame.index("    private void updateParallax()"):frame.index("    @Override", frame.index("    private void updateParallax()"))]
    run_fixture(tmp_path, """
class Fixture {
    static class ChatActivity {
        boolean top, finishing, removing, inPreviewMode, isInsideContainer, paused;
        Object parentThemeDelegate, backgroundDrawable;
        ChatActivity themeDelegate = this;
        boolean isPaused() {return paused;}
        boolean isLastFragment() {return top;}
        boolean isFinishing() {return finishing;}
        boolean isRemovingFromStack() {return removing;}
        Host contentView = new Host();

        class Host {
            static final int VISIBLE = 0;
            boolean compact, dim, skipBackgroundDrawing, paused = true, attached = true, shown = true;
            boolean playing, frame, sensor;
            int starts, visibility, redraws;
            void invalidate() { redraws++; }
            class BackgroundView extends Host {
                final Host overlay = new Host();
            }
            Host backgroundView = this, parallaxEffect = this, videoWallpaper;
            boolean isCompactMode() {return compact;}
            boolean isWallpaperFullyDimmed() {return dim;}
            boolean hasVideoWallpaper() {return frame;}
            boolean isShown() {return shown;}
            int getWindowVisibility() {return visibility;}
            void setEnabled(boolean on) {sensor = on;}
            void pause() {playing = false;}
            String defaultVideo = "clip";
            void showVideoWallpaper(String uri) {
                if (uri != null && !playing) starts++;
                playing = uri != null;
                videoWallpaper = playing ? this : null;
                if (!playing) frame = false;
                updateParallax();
            }
""" + sync + pause + lifecycle + """
        }
    }
    public static void main(String[] args) {
        var chat = new ChatActivity();
        var v = chat.contentView;
        var background = v.new BackgroundView();
        v.backgroundView = background;
        v.onResume();
        assert background.redraws == 1 && background.overlay.redraws == 1;
        v.syncVideoWallpaper.run(); // resumed behind a partial swipe
        assert v.sensor && v.starts == 0;
        chat.top = true;
        for (int i = 0; i < 8; i++) {
            chat.finishing = i == 0;
            chat.removing = i == 1;
            chat.parentThemeDelegate = i == 2 ? chat : null;
            chat.backgroundDrawable = i == 3 ? chat : null;
            chat.inPreviewMode = i == 4;
            chat.isInsideContainer = i == 5;
            v.compact = i == 6;
            v.dim = i == 7;
            v.syncVideoWallpaper.run();
            assert v.starts == 0;
        }
        assert !v.sensor;
        v.dim = false;
        v.syncVideoWallpaper.run(); // new chat on top before open animation completion
        v.syncVideoWallpaper.run(); // fully-visible callback must reuse the player
        assert v.playing && v.starts == 1;
        v.frame = true;
        v.updateParallax();
        assert !v.sensor;
        chat.paused = true;
        v.onPause();
        v.syncVideoWallpaper.run(); // callback queued during the last draw
        assert !v.playing && !v.sensor && v.starts == 1;
        chat.paused = false;
        v.onResume();
        v.syncVideoWallpaper.run();
        assert v.playing && !v.sensor && v.starts == 2;
        chat.top = false;
        v.syncVideoWallpaper.run();
        assert !v.playing && v.starts == 2;
        v.frame = true;
        v.compact = true;
        v.syncVideoWallpaper.run(); // style changed while a different screen is on top
        assert !v.frame && v.videoWallpaper == null && v.starts == 2;
        v.compact = false;
        v.updateParallax();
        assert v.sensor;
        for (int i = 0; i < 4; i++) {
            v.attached = i != 0;
            background.shown = i != 1;
            v.visibility = i == 2 ? 8 : 0;
            v.skipBackgroundDrawing = i == 3;
            v.updateParallax();
            assert !v.sensor;
        }
    }
}
""")


def test_wallpaper_still_is_shared_and_rejects_late_frames(tmp_path):
    source = (JAVA / "app/heartgram/settings/WallpaperPoster.java").read_text(encoding="utf-8")
    entries = source[source.index("    private static Entry saved"):source.index("    private static Frame extract(")]
    access = source[source.index("    private static Entry request("):source.index("    static boolean draw(")]
    run_fixture(tmp_path, """
import java.util.*;
class Fixture {
    record Uri(String name) {}
    static int uploads;
    record Bitmap(Uri uri, long time, int effect) {
        void prepareToDraw() {
            if (++uploads == 1) throw new IllegalStateException("upload unavailable");
        }
    }
    record WallpaperVideoEdit(long posterMs, int effect, int intensity, long drawerMs) {
        WallpaperVideoEdit(long posterMs,int effect,int intensity) {this(posterMs,effect,intensity,-1);}
        WallpaperVideoEdit drawerPoster() {
            if (drawerMs == -2) return null;
            return drawerMs == -1 || drawerMs == posterMs ? this : new WallpaperVideoEdit(drawerMs,effect,intensity);
        }
        static final WallpaperVideoEdit DEFAULT = new WallpaperVideoEdit(0,0,100);
        static WallpaperVideoEdit current = DEFAULT;
        static WallpaperVideoEdit saved(Uri uri) { return Objects.equals(uri,VideoWallpaper.saved()) ? current : DEFAULT; }
        WallpaperVideoEdit withEffect(int id,int amount) { return new WallpaperVideoEdit(posterMs,id,amount); }
    }
    static class WallpaperVideoEffects {
        static Bitmap still(Bitmap image,WallpaperVideoEdit edit) {
            return image==null || edit.effect()==0 ? image : new Bitmap(image.uri(),image.time(),edit.effect());
        }
    }
    static class VideoWallpaper {
        static Uri selected;
        static Uri saved() { return selected; }
    }
    static class View {
        int draws;
        void invalidate() { draws++; }
    }
    static class Editor extends View implements Listener {
        int success, failure;
        public void onPosterReady(Uri uri, boolean available) {
            if (available) success++; else failure++;
        }
    }
    static Deque<Runnable> jobs = new ArrayDeque<>(), events = new ArrayDeque<>(), timers = new ArrayDeque<>();
    static class Worker {
        void execute(Runnable job) { jobs.add(job); }
        void remove(Runnable job) { jobs.remove(job); }
    }
    static Worker LOADER = new Worker();
    static class AndroidUtilities {
        static void runOnUIThread(Runnable task) { events.add(task); }
        static void runOnUIThread(Runnable task, long delay) { timers.add(task); }
        static void cancelRunOnUIThread(Runnable task) { timers.remove(task); }
    }
    static int decodes;
    static Frame extract(Uri uri, long time) { decodes++; return new Frame(new Bitmap(uri,time,0),8000); }
""" + entries + access + """
    public static void main(String[] args) {
        var chat = new View();
        var preview = new Editor();
        var original = VideoWallpaper.selected = new Uri("original");
        prefetch();
        for (int i = 0; i < 120; i++) {
            assert get(chat, VideoWallpaper.saved()) == null && pending(preview, original);
        }
        assert jobs.size() == 1;
        jobs.remove().run();
        assert uploads == 1 && chat.draws == 0;
        events.remove().run();
        var first = get(chat, VideoWallpaper.saved());
        assert first != null && first == get(preview, VideoWallpaper.saved()) && chat.draws == 1 && preview.success == 1;
        var a = new Uri("a");
        var b = new Uri("b");
        assert pending(preview, a);
        jobs.remove().run();
        assert pending(preview, b);
        events.remove().run(); // a finished after the user chose b
        assert preview.success == 1 && get(chat, VideoWallpaper.saved()) == first && pending(preview, b);
        jobs.remove().run();
        events.remove().run();
        var frame = get(preview, b);
        assert frame.uri() == b && preview.success == 2 && timers.isEmpty();
        selected(VideoWallpaper.selected = b);
        discardDraft(b);
        assert get(chat, VideoWallpaper.saved()) == frame && jobs.isEmpty() && decodes == 3;
        assert pending(preview, a);
        jobs.remove().run();
        timers.remove().run();
        events.remove().run(); // timeout wins over late result
        assert !pending(preview, a) && get(preview, a) == null && preview.failure == 1;
        assert get(chat, VideoWallpaper.saved()) == frame && jobs.isEmpty();
        retry(a);
        assert pending(preview, a);
        discardDraft(a);
        assert decodes == 4 && events.isEmpty() && jobs.isEmpty() && timers.isEmpty();

        // The editor seeks within the saved video, while a chat still needs the old poster.
        var old = new WallpaperVideoEdit(123,1,75);
        assert pending(preview,b,old) && duration(preview,b,old)==8000;
        jobs.remove().run();
        for (int i=0;i<80;i++) {
            assert pending(preview,b,new WallpaperVideoEdit(1000+i,1,75));
            assert get(chat,b)==frame && jobs.size()==1 && timers.size()==1;
        }
        var selected = new WallpaperVideoEdit(1079,1,75);
        events.remove().run(); // this result belongs to 123 ms, not 1079 ms
        assert pending(preview,b,selected) && raw(preview,b,selected)==null;
        jobs.remove().run(); events.remove().run();
        var cover = raw(preview,b,selected);
        assert cover.time()==1079 && cover.effect()==0 && decodes==6;
        assert raw(preview,b,selected.withEffect(2,10))==cover && jobs.isEmpty();
        WallpaperVideoEdit.current=selected;
        selected(b);
        assert pending(chat,b) && !pending(preview,b,selected) && raw(preview,b,selected)==cover;
        jobs.remove().run(); events.remove().run();
        assert get(chat,b).effect()==1 && get(chat,b).time()==1079;
        WallpaperVideoEdit.current=selected.withEffect(3,50);
        selected(b);
        jobs.remove().run();
        WallpaperVideoEdit.current=selected.withEffect(4,100);
        selected(b);
        events.remove().run(); // the previous effect cannot win
        assert pending(chat,b);
        jobs.remove().run(); events.remove().run();
        assert get(chat,b).effect()==4 && duration(chat,b,selected)==8000;
        WallpaperVideoEdit.current=selected.withEffect(0,100);
        selected(b);
        assert get(chat,b)==cover && decodes==6 && jobs.isEmpty() && timers.isEmpty();
        // Following the cover does not start a second decode.
        var header = new View();
        assert requestDrawer(header,b,WallpaperVideoEdit.current,false).frame==cover;
        var plain = new WallpaperVideoEdit(1079,0,100,-2);
        assert requestDrawer(header,b,plain,true)==null && jobs.isEmpty();
        var custom = new WallpaperVideoEdit(1079,0,100,3000);
        requestDrawer(header,b,custom,true);
        jobs.remove().run();
        for (int i=0;i<80;i++) {
            custom = new WallpaperVideoEdit(1079,4,50,4000+i);
            assert !requestDrawer(header,b,custom,true).ready;
            assert get(chat,b)==cover && jobs.size()==1 && timers.size()==1;
        }
        events.remove().run();
        assert !requestDrawer(header,b,custom,true).ready && header.draws==0;
        jobs.remove().run(); events.remove().run();
        var own = requestDrawer(header,b,custom,true).raw;
        assert own.time()==4079 && own.effect()==0 && header.draws==1;
        assert requestDrawer(header,b,WallpaperVideoEdit.current,false).frame==cover;
        assert raw(preview,b,custom)==cover;
        int reads=decodes;
        WallpaperVideoEdit.current=custom;
        selected(b);
        discardDraft(b);
        while(!jobs.isEmpty()) {jobs.remove().run();events.remove().run();}
        for(int i=0;i<120;i++) {
            var stored=requestDrawer(header,b,custom,false);
            assert stored.raw==own && stored.frame.effect()==4 && stored.frame.time()==4079;
            assert get(chat,b).time()==1079 && get(chat,b).effect()==4;
        }
        assert jobs.isEmpty() && timers.isEmpty() && reads==decodes;
        var cancelled=new WallpaperVideoEdit(1079,0,100,7900);
        requestDrawer(preview,b,cancelled,true);
        discardDraft(b);
        assert jobs.isEmpty() && requestDrawer(header,b,custom,false).raw==own;
        WallpaperVideoEdit.current=plain;
        selected(b);
        assert requestDrawer(header,b,plain,false)==null && drawer==null && drawerDraft==null;
        selected(VideoWallpaper.selected = null);
        assert get(chat, VideoWallpaper.saved()) == null && jobs.isEmpty();
    }
}
""")


def test_reactions_follow_interrupted_menu_swipes(tmp_path):
    source = (JAVA / "org/telegram/ui/ChatActivity.java").read_text(encoding="utf-8")
    start = source.index("popupLayout.getSwipeBack().addOnSwipeBackProgressListener(", source.index("reactionsLayout.setMessage(messageWithReactions"))
    listener = source[start:source.index(";", start) + 1]
    run_fixture(tmp_path, """
class Fixture {
    interface Swipe { void move(Object page, float target, float position); }
    Swipe swipe;
    Fixture getSwipeBack() {return this;}
    void addOnSwipeBackProgressListener(Swipe listener) {swipe=listener;}
    float alpha;
    void setAlpha(float a) {alpha=a;}
    public static void main(String[] args) {
        Fixture popupLayout=new Fixture(), finalReactionsLayout=new Fixture();
        LISTENER
        for (float[] state : new float[][] {
            {1, 0}, {1, .6f}, {0, .35f}, {0, 0}, // interrupted opening
            {1, 1}, {-1, .7f}, {1, 1},            // cancelled back gesture
            {-1, .5f}, {0, .2f}, {0, 0}
        }) {
            popupLayout.swipe.move(null, state[0], state[1]);
            assert finalReactionsLayout.alpha == 1 - state[1];
        }
    }
}
""".replace("LISTENER", listener))


def test_attachment_grid_rebinds_only_on_geometry_changes(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/ChatAttachAlertPhotoLayout.java").read_text(encoding="utf-8")
    start = source.index("public void onPreMeasure(")
    measure = source[start:source.index("int paddingTop;", start)]
    spacing = source[source.index("private int gapAt(", start):source.index("private boolean isZooming(", start)]
    run_fixture(tmp_path, """
import org.telegram.utils.grid.GridSpacing;
class Fixture {
    static int dp(int d) {return d;}
    static class FrameLayout {
        static class LayoutParams {int topMargin;}
    }
    Fixture adapter=this, parentAlert=this, gridView=this, layoutManager=this, gridZoom=this;
    GridSpacing gridSpacing=new GridSpacing();
    int lastAvailableWidth, lastAvailableHeight, listPaddingBottom, photosEndRow;
    boolean occupyStatusBar, hasCamera, noCameraPermissions, mediaEnabled=true, zoom;
    int getSafeInsetTop(){return 0;}
    boolean isZooming(){return zoom;}
    void cancel(){zoom=false;}
    int restingColumns(){return landscape ? 4 : 3;}
    static final float GAP_SHARE=1f/56f;
    SPACING
    Object getLayoutParams() {return new FrameLayout.LayoutParams();}
    int getSafeInsetBottom() {return 12;}
    int getHeaderRowHeight() {return 20;}
    void setSpanCount(int spans) {assert spans > 0;}
    int getItemCount() {return count;}
    void notifyDataSetChanged() {full++;}
    void notifyItemChanged(int position) {assert position==count-1; partial++;}
    int count=6, itemsPerRow=3, itemSize=80, gridExtraSpace, listAdditionalH;
    int full, partial;
    static final int PADDING=2,GAP=2;
    boolean landscape, noGalleryPermissions, ignoreLayout;
    MEASURE }
    public static void main(String[] args) {
        Fixture f=new Fixture();
        f.onPreMeasure(308, 700);
        assert f.full==1 && f.partial==0 && f.itemSize==100 && f.gridExtraSpace>0;
        f.onPreMeasure(308, 700);
        assert f.full==1 && f.partial==0;
        f.onPreMeasure(308, 400);
        assert f.full==1 && f.partial==1;
        f.landscape=true;
        f.onPreMeasure(410, 400);
        assert f.itemSize==100 && f.full==2 && f.partial==1;
        f.onPreMeasure(600, 400);
        assert f.full==3 && f.partial==1;
        f.count=2; f.noGalleryPermissions=true;
        f.onPreMeasure(600, 680);
        assert f.full==3 && f.partial==2;
        f.count=1; f.noGalleryPermissions=false;
        f.onPreMeasure(600, 500);
        assert f.full==3 && f.partial==3;
        f.zoom=true;
        f.onPreMeasure(600, 500);
        assert f.zoom && f.full==3 && f.partial==3;
        f.onPreMeasure(600, 650);
        assert !f.zoom && f.full==3 && f.partial==4;
    }
}
""".replace("MEASURE", measure).replace("SPACING", spacing), JAVA / "org/telegram/utils/grid/GridSpacing.java")


def test_tiled_header_submenus_share_the_outer_inset(tmp_path):
    bars = JAVA / "org/telegram/ui/ActionBar"
    overlay = (bars / "SimpleActionBarMenuOverlay.java").read_text(encoding="utf-8")
    popup = (bars / "ActionBarPopupWindow.java").read_text(encoding="utf-8")
    tiles = (JAVA / "app/heartgram/tiles/ChatTiles.java").read_text(encoding="utf-8")
    header = overlay[overlay.index("boolean hasHeaderTileInset()"):overlay.index("/** Takes the popup look")]
    padding = overlay[overlay.index("final int padding = layout.usesMenuTiles()"):overlay.index("layout.setPadding(padding,")]
    geometry = popup[popup.index("private int tileRowInset()"):popup.index("public boolean hasSeparateTiles()")]
    geometry = geometry.replace("app.exteraless.appearance.GlassMenuHelper.PANEL_RADIUS_DP", "24")
    wrapper = tiles[tiles.index("var owner = getParent() instanceof View swipe"):tiles.index("if (getPaddingLeft() != dx")]
    run_fixture(tmp_path, """
class Fixture {
    static int dp(int d) {return d;}
    static class View {Object parent; Object getParent(){return parent;}}
    static class ActionBar {}
    static class SimpleActionBar {}
    static class SimpleActionBarMenuOverlay {
        Object bar=new ActionBar();
        Fixture content;
        HEADER
        int inset(Fixture layout) {PADDING return padding;}
    }
    Object parent, glassBackgroundFactory;
    int pad;
    boolean md3Menus=true, noBacking, message;
    Object getParent(){return parent;}
    int getPaddingTop(){return pad;}
    int getPaddingLeft(){return pad;}
    boolean isMessageMenu(){return message;}
    boolean usesMenuTiles(){return md3Menus;}
    boolean hasSeparateTiles(){return noBacking;}
    GEOMETRY
    static class Page extends View {
        boolean separate, clipChildren, clipPadding;
        void setClipChildren(boolean clip) { clipChildren=clip; }
        void setClipToPadding(boolean clip) { clipPadding=clip; }
        void check(boolean enabled,boolean parentPadded,int rows,int x,int y) {
            int rowInset;
            boolean noBacking=false;
            WRAPPER
            assert rowInset==rows && dx==x && dy==y;
            assert clipChildren==clipPadding && clipChildren!=separate;
        }
    }
    public static void main(String[] args) {
        var host=new SimpleActionBarMenuOverlay();
        var root=host.content=new Fixture();
        root.parent=host;
        var swipe=new View(); swipe.parent=root;
        var page=new Page(); page.parent=swipe;
        root.pad=host.inset(root);
        assert root.pad==3 && root.pageCornerRadius()==19;
        assert host.inset(new Fixture())==0; // Notifications
        page.check(true,false,6,0,0); // HeartGram and Plugins
        root.parent=null; root.pad=8; // same menu in a standalone popup
        assert root.pageCornerRadius()==22;
        page.check(true,false,0,6,6);
        root.noBacking=true; // reuse a nested page after changing the parent preference
        page.check(true,false,0,2,4);
        assert !page.clipChildren;
        page.check(false,false,0,0,0);
        assert page.clipChildren;
        root.noBacking=false;
        root.message=true;
        page.check(true,true,0,0,0);
        root.md3Menus=false;
        assert root.pageCornerRadius()==12;
        page.check(false,false,0,0,0);
    }
}
""".replace("HEADER", header).replace("PADDING", padding).replace("GEOMETRY", geometry)
       .replace("WRAPPER", wrapper.replace("ActionBarPopupWindow.ActionBarPopupWindowLayout", "Fixture")
                .replace("AndroidUtilities.dp", "dp")))


def test_speech_labels_center_on_font_metrics_and_keep_room_for_download(tmp_path):
    source = (JAVA / "org/telegram/ui/Dictation/SpeechSettingsActivity.java").read_text(encoding="utf-8")
    methods = source[source.index("        private int lead()"):source.index("        /** The name and its arrow")]
    state = source[source.index("// [LANG-TWO-LINE] the second line:"):source.index("final float done = downloadedT.set")]
    run_fixture(tmp_path, """
class Fixture {
    static int dp(int d) {return d;}
    static class TextPaint {
        float size;
        int measures;
        float ascent(){return -.9f*size;}
        float descent(){return .3f*size;}
        void setTextSize(float s){size=s;}
        float measureText(String value){measures++; return value.length()*size*.5f;}
    }
    static class TextUtils {
        enum TruncateAt {END}
        static String ellipsize(String s, TextPaint p, float available, TruncateAt at) {
            return s.substring(0, Math.min(s.length(), (int)(available / (.5f*p.size))));
        }
    }
    static class Theme {
        static int key_windowBackgroundWhiteGrayText2;
        static int getColor(int key){return 0;}
    }
    static class Canvas {
        int depth, draws;
        void save(){depth++;}
        void restore(){if (--depth<0) throw new AssertionError("unbalanced restore");}
    }
    static class Subtitle {
        TextPaint paint=new TextPaint();
        TextPaint getPaint(){return paint;}
        void setTextColor(int color){}
        void setBounds(float l,float t,float r,float b){assert l<r && t>0 && b<=64;}
        void draw(Canvas c){c.draws++;}
    }
    int width=300, fittedWidth=-1, subTop;
    float fittedNameWidth, nameCy, pillRoom;
    Object anchor, model, flagDrawable;
    String fittedName, visibleName, name="Auto detection test";
    String SELECT="Select", DOWNLOAD="Download", UPDATE="Update";
    TextPaint namePaint=new TextPaint(), pillTextPaint=new TextPaint();
    Subtitle subText=new Subtitle();
    boolean pill(){return true;}
    int getWidth(){return width;}
    METHODS
    void drawState(boolean rtl) {
        Canvas canvas=new Canvas();
        STATE
        assert canvas.depth==0 && canvas.draws==(model==null?0:1);
    }
    public static void main(String[] args) {
        Fixture row=new Fixture();
        row.namePaint.size=16;
        row.pillTextPaint.size=row.subText.getPaint().size=14;
        row.measureLines();
        row.drawState(false);
        assert row.nameCy==25;
        float normal=row.fitName();
        assert row.namePaint.size==16;
        row.model=new Object();
        row.name="Long language name (variant)";
        row.anchor=new Object();
        row.flagDrawable=new Object();
        row.measureLines();
        row.drawState(false);
        row.drawState(true);
        assert row.nameCy+10<=row.subTop+12-14*.6f;
        assert row.fitName()<normal && row.namePaint.size<16;
        assert 21+row.lead()+row.fitName()+18+row.pillRoom<=row.width;
        assert !row.visibleName.equals(row.name);
        int count=row.namePaint.measures;
        for(int i=0;i<60;i++) row.fitName();
        assert row.namePaint.measures==count;
        row.width=480;
        row.fitName();
        assert row.namePaint.size==16 && row.visibleName.equals(row.name);
        for(TextPaint paint : new TextPaint[]{row.namePaint,row.pillTextPaint}) {
            float y=centeredBaseline(paint,32);
            assert Math.abs(y+(paint.ascent()+paint.descent())*.5f-32)<.001f;
        }
    }
}
""".replace("METHODS",methods).replace("STATE",state))


def test_gift_actions_fit_long_labels_without_squeezing_ordinary_text(tmp_path):
    source = (JAVA / "org/telegram/ui/Stars/StarGiftSheet.java").read_text(encoding="utf-8")
    start = source.index("            private static float labelSize(")
    method = source[start:source.index("\n        }", start)]
    layout = source[source.rindex("            protected void onLayout(", 0, start):start]
    run_fixture(tmp_path, r"""
class ButtonFrame {
    static class LayoutParams { int topMargin=34, bottomMargin=8; }
    static class Label {
        LayoutParams params = new LayoutParams();
        int top, height;
        LayoutParams getLayoutParams(){ return params; }
        void offsetTopAndBottom(int dy){ top += dy; }
        int getHeight(){ return height; }
    }
    Label textView = new Label();
    int height;
    int getHeight(){ return height; }
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        height=b-t;
        textView.top=textView.params.topMargin;
    }
}
class Fixture extends ButtonFrame {
    LAYOUT
    static int dp(float d) {return (int)Math.ceil(d);}
    static class TextPaint {
        float size;
        TextPaint(TextPaint src) {size=src==null?12:src.size;}
        void setTextSize(float value) {size=value;}
    }
    static class Layout {
        static float getDesiredWidth(CharSequence text, TextPaint p) {
            return getDesiredWidth(text,0,text.length(),p);
        }
        static float getDesiredWidth(CharSequence text,int from,int end,TextPaint p) {
            return (end-from)*p.size*.5f;
        }
    }
    METHOD
    public static void main(String[] args) {
        TextPaint paint = new TextPaint(null);
        assert labelSize("Носить",paint,80,12)==12;
        assert labelSize("Снять с карты",paint,60,12)==11;
        assert labelSize("Поделиться",paint,50,12)==10;
        assert labelSize("L\u00a0Передать",paint,50,12)==10;
        assert labelSize("Непомещающееся",paint,40,12)==9;
        assert labelSize("Передать",paint,80,11)==11;
        assert paint.size==12;
        Fixture button = new Fixture();
        button.textView.height=18;
        button.onLayout(true,0,0,100,60);
        assert button.textView.top==34;
        button.onLayout(true,0,0,100,74);
        assert button.textView.top==41;
        button.onLayout(false,0,0,100,74);
        assert button.textView.top==41;
        button.textView.height=32;
        button.onLayout(true,0,0,100,74);
        assert button.textView.top+button.textView.height==66;
    }
}
""".replace("METHOD",method).replace("LAYOUT",layout))


def test_settings_sections_keep_their_radius_during_glass_capture(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/RecyclerListView.java").read_text(encoding="utf-8")
    renderer = source[source.index("    private boolean shouldUseBitmapSections()"):
                      source.index("    private void refreshSectionDecorationKind()")]
    drawer = source[source.index("    public static class SectionsDrawer {"):source.rindex("}")]

    run_fixture(tmp_path, """
import java.util.*;
class Fixture {
    static class Utilities {
        interface Callback5<A,B,C,D,E> { void run(A a, B b, C c, D d, E e); }
    }
    static int dp(int value) {return 3 * value;}
    static float lerp(float a, float b, float t) {return a + (b-a)*t;}
    boolean legacySections, settingsSections, canCaptureSectionsDecorator, bitmapSectionsDrawBackground;
    boolean settingsSegments;
    boolean segmentedStyle() { return settingsSegments; }
""" + renderer + drawer + """
    public static void main(String[] args) {
        Fixture list = new Fixture();
        list.canCaptureSectionsDecorator = true;
        assert list.shouldUseBitmapSections();
        list.settingsSections = true;
        for (boolean segmented : new boolean[]{false, true}) {
            list.settingsSegments = segmented;
            list.bitmapSectionsDrawBackground = false;
            assert !list.shouldUseBitmapSections();
            for (int radius : new int[]{0, dp(20), dp(28)}) {
                int gap = segmented ? dp(2) : 0;
                List<SectionsDrawer.Section> rows = Arrays.asList(
                    new SectionsDrawer.Section(0, 144, 1),
                    new SectionsDrawer.Section(144+gap, 288+gap, 1),
                    new SectionsDrawer.Section(408, 552, 1));
                List<Float> corners = new ArrayList<>();
                SectionsDrawer.draw(rows, radius, (y, end, top, bottom, alpha) -> {
                    corners.add(top);
                    corners.add(bottom);
                }, segmented);
                float r = radius, inner = Math.min(r, dp(4));
                assert corners.equals(segmented ? Arrays.asList(r, inner, inner, r, r, r)
                                                : Arrays.asList(r, r, r, r));
            }
            list.bitmapSectionsDrawBackground = true;
            assert list.shouldUseBitmapSections();
        }
        list.legacySections = true;
        assert !list.shouldUseBitmapSections();
    }
}
""")


def test_segment_corners_share_one_neighbor_lookup_per_side(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/RecyclerListView.java").read_text(encoding="utf-8")
    start = source.index("    private void setSegmentRadii(")
    run_fixture(tmp_path, """
class Fixture {
    static class View {}
    static class RectF {}
    int position, reads, checks, NO_POSITION = -1;
    float sectionRadius = 16;
    float[] segmentRadii = new float[8];
    int getChildAdapterPosition(View v) {reads++; return position;}
    boolean isSectionPosition(int p) {checks++; return p >= 0 && p <= 2;}
    boolean isRoundSectionView(View v) {return true;}
    float getSingleSectionRadius(RectF r) {return 24;}
    float segmentInnerRadius() {return 4;}
    RADII
    void check(int p, int top, int bottom) {
        position = p;
        reads = checks = 0;
        setSegmentRadii(new View(), new RectF());
        assert reads == 1 && checks == (p == NO_POSITION ? 0 : 2);
        for (int i=0; i<8; i++) assert segmentRadii[i] == (i<4 ? top : bottom);
    }
    public static void main(String[] args) {
        Fixture f = new Fixture();
        f.check(0,16,4);
        f.check(1,4,4);
        f.check(2,4,16);
        f.check(4,24,24);
        f.check(-1,24,24);
    }
}
""".replace("RADII", source[start:source.index("\n    }", start) + 6]))


def test_scroll_capture_pacing_and_idle_hints(tmp_path):
    settings = (JAVA / "tw/nekomimi/nekogram/settings/BaseNekoSettingsActivity.java").read_text(encoding="utf-8")
    start = settings.index("    private long lastSettingsCapture")
    settings_pace = settings[start:settings.index("\n    }", start) + 6]
    chat = (JAVA / "org/telegram/ui/ChatActivity.java").read_text(encoding="utf-8")
    engine = (JAVA / "org/telegram/utils/glass/GlassEngine.java").read_text(encoding="utf-8")
    pace = chat[chat.index("    private long lastVideoScrollCapture"):chat.index("    private void invalidateBlurCaptures")]
    hints = chat[chat.index("    private long scrollHintsDue"):chat.index("    private boolean savedMessagesTagHintShown")]
    rows = engine[engine.index("    private void onRowsChanged("):
                  engine.index("    public void addScrolledView(RecyclerListView")]
    update = engine[engine.index("        if (lastOtherGenerationId != otherGenerationId"):
                    engine.index("        if (flags != 0 || hasInvalidatedDrawables)")]
    run_fixture(tmp_path, """
class Fixture {
    static long now, due;
    static Runnable pending;
    static class SystemClock {static long uptimeMillis() {return now;}}
    static class AndroidUtilities {
        static float screenRefreshTime, screenRefreshRate;
        static void runOnUIThread(Runnable r, long delay) {
            assert pending == null;
            pending = r;
            due = now + delay;
        }
        static void cancelRunOnUIThread(Runnable r) {if (pending == r) pending = null;}
    }
    static class RecyclerView {
        static final int SCROLL_STATE_IDLE = 0;
        int state = 1;
        boolean edge, video = true;
        boolean data;
        boolean isAnimating() {return false;}
        boolean hasPendingAdapterUpdates() {return data;}
        boolean hasVideoWallpaper() {return video;}
        boolean hasActiveEdgeEffects() {return edge;}
        int getScrollState() {return state;}
        long getDrawingTime() {return now;}
    }
    static class RecyclerListView extends RecyclerView {}
    RecyclerListView chatListView = new RecyclerListView(), contentView = chatListView;
    RecyclerListView listView = chatListView;
    SETTINGS_PACE
    int botChecks, tagChecks, scrollGenerationId, lastScrollGenerationId;
    int lastOtherGenerationId, otherGenerationId, lastScrollEdgesGenerationId, scrollEdgesGenerationId;
    boolean paused, bizbothint;
    Object botMessageHint;
    boolean isPaused() {return paused;}
    void checkBotMessageHint() {botChecks++;}
    void checkSavedMessagesTagHint() {tagChecks++;}
    static final int FLAG_INVALIDATED_SCROLL = 1, FLAG_INVALIDATED_SCROLL_EDGES = 2, FLAG_INVALIDATED_OTHER = 8;
    java.util.function.BooleanSupplier deferScrollCapture = this::deferVideoScrollCapture;
    ROWS
    HINTS
    PACE
    int update(int flags) {
        UPDATE
        return flags;
    }
    static void fire() {
        Runnable r = pending;
        pending = null;
        r.run();
    }
    public static void main(String[] args) {
        for (int hz : new int[]{60,90,120,144}) {
            Fixture f = new Fixture();
            f.deferScrollCapture = f::deferSettingsCapture;
            AndroidUtilities.screenRefreshRate = hz;
            AndroidUtilities.screenRefreshTime = 1000f/hz;
            for (int frame = 0; frame < hz; frame++) {
                now = 1000L*frame/hz;
                f.scrollGenerationId++;
                assert f.update(0) == (hz >= 120 && frame % 2 == 1 ? 0 : 1);
            }
            now += 25;
            f.scrollGenerationId++;
            assert f.update(0) == 1;
            now += 8;
            f.scrollGenerationId++;
            f.listView.edge = true;
            assert f.update(0) == 1;
            f.listView.edge = false;
            f.scrollGenerationId++;
            assert f.update(0) == 1;
            now += 8;
            f.scrollGenerationId++;
            assert f.update(0) == (hz >= 120 ? 0 : 1);
            f.deferScrollCapture = null;
            assert f.update(0) == (hz >= 120 ? 1 : 0);
        }
        for (int hz : new int[]{60,90,120}) {
            Fixture f = new Fixture();
            AndroidUtilities.screenRefreshTime = 1000f/hz;
            int captures = 0;
            for (int frame = 0; frame < hz*5; frame++) {
                now = 1000L*frame/hz;
                if (pending != null && now >= due) fire();
                f.scheduleScrollHints();
                f.onRowsChanged(f.chatListView);
                f.onRowsChanged(f.chatListView);
                f.scrollGenerationId++;
                if (f.update(0) != 0) captures++;
            }
            assert captures == hz*5/2;
            assert f.botChecks == 0 && f.tagChecks == 0;
            assert f.lastScrollGenerationId != f.scrollGenerationId;
            f.chatListView.state = 0;
            assert f.update(0) == 1 && f.update(0) == 0;
            f.onRowsChanged(f.chatListView);
            assert f.update(0) == 8;
            now += 2000;
            fire();
            assert f.botChecks == 1 && f.tagChecks == 1 && pending == null;
            f.scheduleScrollHints();
            f.cancelScrollHints();
            assert pending == null;
            f.chatListView.state = 1;
            f.scrollGenerationId++;
            assert f.update(0) == 1;
            f.scrollGenerationId++;
            assert f.update(4) == 5;
            f.chatListView.data = true;
            f.onRowsChanged(f.chatListView);
            f.scrollGenerationId++;
            assert f.update(0) == 9;
            f.chatListView.data = false;
            f.chatListView.edge = true;
            f.scrollGenerationId++;
            assert f.update(0) == 1;
            f.chatListView.edge = false;
            f.contentView.video = false;
            for (int i=0; i<hz; ++i) {
                f.scrollGenerationId++;
                assert f.update(0) == 1;
            }
            f.deferScrollCapture = null;
            f.onRowsChanged(f.chatListView);
            assert f.update(0) == 8;
        }
    }
}
""".replace("SETTINGS_PACE", settings_pace).replace("HINTS", hints).replace("PACE", pace).replace("ROWS", rows).replace("UPDATE", update))
