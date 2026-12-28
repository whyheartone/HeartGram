"""Host-side visual feature regressions. Device permission dialogs/rendering need Android."""
from pathlib import Path
import re
import shutil
import subprocess

import pytest

MAIN = Path(__file__).resolve().parents[1] / "TMessagesProj/src/main"
JAVA = MAIN / "java"
PREFS = JAVA / "app/heartgram/HeartGramPrefs.java"


def run_fixture(tmp_path, text, *extra):
    if not shutil.which("javac"):
        pytest.skip("JDK required")
    fixture = tmp_path / "Fixture.java"
    fixture.write_text(text)
    subprocess.run(["javac", "-d", str(tmp_path), str(fixture), *map(str, extra)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "Fixture"], check=True)


def test_battery_saver_policy_reads_effective_state_only(tmp_path):
    method = PREFS.read_text().split("    public static boolean reduceHeavyEffects()", 1)[1]
    method = method.split("    public static boolean weakDeviceMode()", 1)[0]
    run_fixture(tmp_path, '''
class Fixture {
    static class Context {
        static final String POWER_SERVICE = "power";
        PowerManager manager;
        Object getSystemService(String key) { assert key.equals(POWER_SERVICE); return manager; }
    }
    static class PowerManager {
        boolean on;
        boolean isPowerSaveMode() { return on; }
    }
    static class ApplicationLoader {
        static Context applicationContext;
    }
    static boolean optIn;
    static Fixture prefs() { return new Fixture(); }
    boolean getBoolean(String name, boolean def) {
        assert name.equals("battery_saver_effects") && !def;
        return optIn;
    }
    public static boolean reduceHeavyEffects() METHOD
    public static void main(String[] args) {
        assert !reduceHeavyEffects();
        Context c = ApplicationLoader.applicationContext = new Context();
        c.manager = new PowerManager();
        c.manager.on = true;
        assert !reduceHeavyEffects();
        optIn = true;
        assert reduceHeavyEffects();
        c.manager.on = false;
        assert !reduceHeavyEffects();
        c.manager.on = true;
        assert reduceHeavyEffects();
        c.manager = null;
        assert !reduceHeavyEffects();
        assert optIn : "never change stored settings";
    }
}
'''.replace("METHOD", method))


def test_dialogs_keep_decorated_anchor_on_idle_updates(tmp_path):
    source = (JAVA / "org/telegram/ui/DialogsActivity.java").read_text(encoding="utf8")

    def method(name):
        start = source.index("    private " + name)
        return source[start:source.index("\n    }", start)+6]

    save = source[source.index("        Runnable saveScrollPositionRunnable ="):
                  source.index("        Runnable updateListRunnable =")]
    run_fixture(tmp_path, """
class Fixture {
    static final int DIALOGS_TYPE_DEFAULT=0, ARCHIVE_ITEM_STATE_HIDDEN=0;
    int dialogsType, archivePullViewState, pageAdditionalOffset, search, state;
    boolean hidden, pending, running, hasStories, invalidateScrollY;
    float scrollYOffset, scrollAdditionalOffset;
    static class RecyclerView {static final int NO_POSITION=-1, SCROLL_STATE_IDLE=0;}
    static class DialogStoriesCell {static final int HEIGHT_IN_DP=84;}
    record View(int pos,int top,int inset) {}
    static int dp(int value){return value;}
    int getIdleSearchFieldHeight(){return search;}
    void setScrollY(float y){scrollYOffset=y;}
    boolean hasHiddenArchive(){return hidden;}
    Fixture scroller=this,listView=this,layoutManager=this;
    boolean hasPendingScrollPosition(){return pending;}
    boolean isRunning(){return running;}
    int getScrollState(){return state;}
    int getPaddingTop(){return 64+getMaxScrollYOffset();}
    int getDecoratedTop(View view){return view.top-view.inset;}
    int getChildAdapterPosition(View view){return view.pos;}
    View[] children;
    int getChildCount(){return children.length;}
    View getChildAt(int i){return children[i];}
    int saved, offset;
    void scrollToPositionWithOffset(int pos,int value){saved=pos; offset=value;}
    """ + save + method("void updateStoriesPadding") + method("int getMaxScrollYOffsetWithoutSearch") + method("int getMaxScrollYOffset()") + """
    void exercise(){
        int first = hidden ? 1 : 0;
        int inset = 9;
        scrollYOffset = -getMaxScrollYOffset();
        int anchor = getPaddingTop() + (int) scrollYOffset - 13;
        for(int i=0;i<200;i++){
            children=new View[]{new View(-1,-30,0), new View(first,anchor+inset,inset),
                new View(first+1,anchor+80,0), new View(first-1,anchor-69,0)};
            saved=-1;
            saveScrollPositionRunnable.run();
            assert saved==first;
            anchor=getPaddingTop()+offset;
            assert anchor==64-13: "List drifted after update "+i;
        }
        for(int mode=0;mode<3;mode++){
            saved=-1; state=mode==0?1:0; pending=mode==1; running=mode==2;
            saveScrollPositionRunnable.run();
            assert saved==-1 : "Overrode an active scroll";
        }
        boolean initial=hasStories;
        updateStoriesPadding(!initial);
        assert scrollYOffset==-getMaxScrollYOffset();
        assert invalidateScrollY;
        updateStoriesPadding(initial);
        assert scrollAdditionalOffset==0;
        assert scrollYOffset==-getMaxScrollYOffset();
    }
    public static void main(String[] args) {
        for(int i=0;i<8;i++){
            Fixture t=new Fixture();
            t.hidden=(i&1)!=0; t.hasStories=(i&2)!=0; t.search=(i&4)!=0?52:0;
            t.exercise();
        }
        Fixture open=new Fixture(); open.search=52;
        open.updateStoriesPadding(true);
        assert open.scrollYOffset==-84;
        open.updateStoriesPadding(false);
        assert open.scrollYOffset==0;
    }
}
""")


def test_menu_placement_and_independent_styles(tmp_path):
    chat = (JAVA / "org/telegram/ui/ChatActivity.java").read_text(encoding="utf8")
    lift = chat[chat.index("    private static int messageLiftHeight"):chat.index("    private void dimBehindView(View view, boolean enable)")]
    enum = (JAVA / "app/heartgram/settings/MessageMenuStyle.java").read_text(encoding="utf8")
    run_fixture(tmp_path, """
class Fixture {
    static int dp(int v) {return v;}
    static String tr(String ru,String en){return en;}
    static class ChatTiles {
        static boolean menus, separate;
        static boolean menus(){return menus;}
        static boolean menuNoBacking(){return separate;}
    }
    static class AppearanceConfig {static boolean glass; static boolean glassMessageMenu(){return glass;}}
    static class HeartGramPrefs {
        static SharedPreferences p=new SharedPreferences();
        static SharedPreferences prefs(){return p;}
    }
    static class SharedPreferences {
        java.util.Map<String,Object> data=new java.util.HashMap<>();
        boolean contains(String k){return data.containsKey(k);}
        int getInt(String k,int d){return (int)data.getOrDefault(k,d);}
        boolean getBoolean(String k,boolean d){return (boolean)data.getOrDefault(k,d);}
        SharedPreferences edit(){return this;}
        SharedPreferences putInt(String k,int v){data.put(k,v);return this;}
        SharedPreferences putBoolean(String k,boolean v){data.put(k,v);return this;}
        void apply(){}
    }
""" + lift + enum[enum.index("public enum MessageMenuStyle"):] + """
    public static void main(String[] args) {
        assert messageLiftHeight(55,800)==55;
        assert messageLiftHeight(450,800)==320;
        assert messageLiftHeight(641,800)==0;
        assert messageLiftHeight(55,270)==0;
        assert !MessageMenuStyle.elevated();
        assert MessageMenuStyle.current()==MessageMenuStyle.STANDARD;
        AppearanceConfig.glass=true;
        assert MessageMenuStyle.current()==MessageMenuStyle.GLASS;
        ChatTiles.menus=true;
        assert MessageMenuStyle.current()==MessageMenuStyle.GLASS;
        AppearanceConfig.glass=false;
        assert MessageMenuStyle.current()==MessageMenuStyle.MATERIAL;
        ChatTiles.separate=true;
        assert MessageMenuStyle.current()==MessageMenuStyle.SEPARATE;
        for(MessageMenuStyle style: MessageMenuStyle.values()){
            style.select();
            assert MessageMenuStyle.current()==style;
            assert ChatTiles.menus()&&ChatTiles.menuNoBacking();
            assert !MessageMenuStyle.elevated();
        }
        MessageMenuStyle.setElevated(true);
        assert MessageMenuStyle.elevated()&&MessageMenuStyle.current()==MessageMenuStyle.SEPARATE;
        HeartGramPrefs.prefs().putInt("message_menu_style",99);
        assert MessageMenuStyle.current()==MessageMenuStyle.STANDARD;
    }
}
""")


def test_menu_adapter_binds_every_created_row(tmp_path):
    """Run the actual row selection and casts, preserving the factory's package names."""
    source = (JAVA / "app/heartgram/settings/MessageMenuSettingsActivity.java").read_text(encoding="utf8")
    base = (JAVA / "tw/nekomimi/nekogram/settings/BaseNekoSettingsActivity.java").read_text(encoding="utf8")
    factory = base.split("onCreateViewHolder(@NonNull ViewGroup parent, int viewType)", 1)[1]
    fixtures = {}
    create = ["case TYPE_PREVIEW: return new MessageMenuPreview();"]
    for kind in ("HEADER", "CHECK", "SETTINGS"):
        name = re.search(r"new (\w+)\(", factory.split("case TYPE_" + kind + ":", 1)[1]).group(1)
        for owner in (base, source):
            qualified = re.search(r"import ([\w.]+\." + name + ");", owner).group(1)
            if qualified not in fixtures:
                stub = tmp_path / (qualified.replace(".", "/") + ".java")
                stub.parent.mkdir(exist_ok=True, parents=True)
                body = "public int icon; public void setIcon(int id) {icon=id;}" if kind == "CHECK" else ""
                stub.write_text("package " + qualified.rsplit(".", 1)[0] + "; public class " + name + " {" + body + "}")
                fixtures[qualified] = stub
            if owner is base:
                create.append("case TYPE_" + kind + ": return new " + qualified + "();")
            else:
                source = source.replace("(" + name + ") view", "(" + qualified + ") view")
                source = source.replace("instanceof " + name + " ", "instanceof " + qualified + " ")
                if kind == "CHECK":
                    check = qualified
    rows = source.split("super.updateRows();", 1)[1].split("\n    }", 1)[0]
    types = source.split("int getItemViewType(int position) {", 1)[1].split("\n            }", 1)[0]
    loader = source.split("View view = holder.itemView;", 1)[1].split("\n            }", 1)[0]
    # Replace UI calls with the cast alone, so a wrong import reproduces ClassCastException.
    loader = re.sub(r"\(\(([\w.]+)\) view\)\.\w+\(.*?;", r"Object cell = (\1) view;", loader, flags=re.S)
    run_fixture(tmp_path, """
class Fixture {
    static final int TYPE_PREVIEW=100, TYPE_CHECK=3, TYPE_SETTINGS=2, TYPE_HEADER=4;
    static class ChatsConfig { static void ensureLoaded() {} }
    static class MessageMenuPreview {}
    static class MessageMenuStyle {
        static final MessageMenuStyle GLASS=new MessageMenuStyle();
        static MessageMenuStyle current() {return glassEnabled?GLASS:new MessageMenuStyle();}
        static int opacity(){return 85;}
        boolean tiles(){return tilesEnabled;}
    }
    static class NaConfig {
        static NaConfig INSTANCE = new NaConfig();
        NaConfig getGroupedMessageMenu(){return this;}
        boolean Bool(){return groupEnabled;}
    }
    static boolean tilesEnabled, groupEnabled, glassEnabled;
    record Action(String key, int icon) {}
    Action[] ACTIONS = new Action[SIZE];
    int rowCount, preview, appearance, style, opacity, darkness, elevated, grouped, roundBar, items, start, all;
    void bindDarkness(org.telegram.ui.Cells.TextSettingsCell cell) {assert tilesEnabled;}
    int addRow(String... keys) { return rowCount++; }
    void updateRows() {
        rowCount = 0;
        for(int i=0; i<ACTIONS.length; i++) ACTIONS[i] = new Action("key"+i, i+1);
        ROWS
    }
    int type(int position) { TYPES }
    Object create(int kind) { switch(kind) { CREATE default: throw new AssertionError(); } }
    void bind(int position, Object view) { BIND }
    public static void main(String[] args) {
        Fixture f = new Fixture();
        java.util.Map<Integer, Object> pool = new java.util.HashMap<>();
        for (int mask : new int[]{0, 1, 3, 4, 6, 3, 2, 0}) {
            tilesEnabled = (mask & 1) != 0;
            groupEnabled = (mask & 2) != 0;
            glassEnabled = (mask & 4) != 0;
            f.updateRows();
            assert f.ACTIONS.length > 0;
            assert f.rowCount == f.ACTIONS.length + (mask==3 || glassEnabled ? 8 : 7) + (tilesEnabled ? 1 : 0);
            assert f.darkness == (tilesEnabled ? f.style+1 : -1);
            assert f.opacity == (glassEnabled ? f.style+1 : -1);
            assert f.roundBar == (mask==3 ? f.grouped+1 : -1);
            for (int p=0; p<f.rowCount; ++p) {
                Object view = pool.computeIfAbsent(f.type(p), f::create);
                f.bind(p, view);
                if (view instanceof CHECK_CLASS cell)
                    assert cell.icon == (p>=f.start && p<f.all ? p-f.start+1 : 0);
            }
            assert pool.size() == 4;
        }
    }
}
""".replace("CHECK_CLASS", check).replace("SIZE", str(source.count("new Action("))).replace("ROWS", rows)
        .replace("TYPES", types).replace("CREATE", "\n".join(create)).replace("BIND", loader),
        *fixtures.values())
