"""Exercise the actual tools adapter, stable search/deep-link addresses and explicit taps."""
from pathlib import Path
import re
import shutil
import subprocess
import pytest

JAVA = Path("TMessagesProj/src/main/java")
ACT = JAVA / "app/heartgram/settings/HeartGramToolsActivity.java"
LINKS = JAVA / "tw/nekomimi/nekogram/helpers/SettingsHelper.java"
PREFS = JAVA / "app/heartgram/settings/PortablePreferences.java"


def test_tools_match_portable_schema_and_search():
    tools = ACT.read_text()
    schema = PREFS.read_text().split("// Current and legacy")[0]
    bool_rows = re.findall(r'toggle\("([\w]+)", (true|false),', tools)
    assert len(bool_rows) == len(dict(bool_rows)) == 15
    assert {key for key, _ in bool_rows} == set(re.findall(r'"(\w+)"', schema.split('BOOLEANS = Set.of(')[1]))
    assert set(key for key, default in bool_rows if default == "false") == {
        "reply_full_quote", "personal_chat_pin", "storyPrivacyAlways", "attachment_quick_grid", "battery_saver_effects"
    }
    links = LINKS.read_text()
    assert 'case "tools":\n                    fragment = neko_fragment = new app.heartgram.settings.HeartGramToolsActivity();' in links
    assert "exteralessFragments.add(new app.heartgram.settings.HeartGramToolsActivity());" in links
    assert "return tools.rowTitle(key)" in links
    assert 'finalNeko_fragment.scrollToRow(rowFinal, unknown)' in links
    root = (JAVA / "app/exteraless/settings/OpenExteraSettingsActivity.java").read_text()
    assert 'toolsRow = addRow("tools")' in root and "presentFragment(new app.heartgram.settings.HeartGramToolsActivity())" in root
    assert 'blockAdsRow = addRow("blockAds"' in (JAVA / "app/exteraless/settings/OpenExteraGeneralActivity.java").read_text()


def test_runtime_rows_routes_and_round_trip(tmp_path):
    if not shutil.which("javac") or not shutil.which("java"):
        pytest.skip("JDK unavailable")
    links = LINKS.read_text()
    route = links[links.index("    private static final String HOST_NAGRAM"):links.index("    private static final Map<String, String> SEARCH_TITLE_ALIASES")]
    route += links[links.index("    private static final Set<String> EXTERALESS_SCREENS"):links.index("    public static void processDeepLink(")]
    base = (JAVA / "tw/nekomimi/nekogram/settings/BaseNekoSettingsActivity.java").read_text()
    row_impl = base[base.index("    protected int addRow()"):base.index("    public void scrollToRow(")]
    row_impl += base[base.index("    protected void updateRows()"):base.index("    protected static final class CollapsibleGroup")]
    stubs = {
        "org.telegram.messenger.AndroidUtilities":"public class AndroidUtilities {public static void runOnUIThread(Runnable r){r.run();}}",
        "app.exteraless.settings.OpenExteraGeneralActivity":"""public class OpenExteraGeneralActivity {
            public static int focused;
            public void scrollToRow(String key,Runnable fallback){if(!"blockAds".equals(key))throw new AssertionError(); focused++;}
        }""",
        "android.content.Context":"public class Context {}",
        "android.view.View":"public class View {}",
        "androidx.annotation.NonNull":"public @interface NonNull {}",
        "androidx.recyclerview.widget.RecyclerView":"""
          public class RecyclerView {public static class ViewHolder {public android.view.View itemView;}}
        """,
        "org.telegram.messenger.R":"""
          public final class R {
            public static class string {public static int HgStoryPrivacyAlways=1,HgStoryPrivacyNotice=2;}
            public static class drawable {public static int msg_settings_old=1;}
          }
        """,
        "org.telegram.messenger.LocaleController":"""public class LocaleController {public static String getString(int n){return "str"+n;}}""",
        "app.heartgram.HeartGramLabels":"""public class HeartGramLabels {public static String tr(String ru,String en){return ru;}}""",
        "app.heartgram.HeartGramPrefs":"""
          public class HeartGramPrefs {
            public static final HeartGramPrefs INSTANCE=new HeartGramPrefs();
            public final java.util.Map<String,Boolean> values=new java.util.HashMap<>();
            public static HeartGramPrefs prefs(){return INSTANCE;}
            public HeartGramPrefs edit(){return this;}
            public void apply(){}
            public HeartGramPrefs putBoolean(String key,boolean flag){values.put(key,flag);return this;}
            public boolean getBoolean(String key,boolean fallback){return values.getOrDefault(key,fallback);}
            public String getString(String key,String fallback){return fallback;}
          }
        """,
        "app.heartgram.StoryPrivacy":"""
          public class StoryPrivacy {
            public static final String ALWAYS_KEY="storyPrivacyAlways";
            public static void setAlwaysEnabled(boolean value){HeartGramPrefs.prefs().putBoolean(ALWAYS_KEY, value);}
          }
        """,
        "app.heartgram.attachments.QuickAttachmentGrid":"""
          public class QuickAttachmentGrid {
            public static final String KEY="attachment_grid_actions", DEFAULT_ACTIONS="gallery,camera";
            public static int opened;
            public static void showSettings(Object ignored, Runnable callback){opened++;callback.run();}
          }
        """,
        "app.heartgram.badges.HeartGramSupportSheet":"""public class HeartGramSupportSheet {
          public static int opened;public static void show(Object ignored, boolean flag){opened++;}}""",
        "tw.nekomimi.nekogram.helpers.MonetHelper":"""public class MonetHelper {
          public static int refreshed;public static void refreshPalette(){refreshed++;}}""",
        "tw.nekomimi.nekogram.settings.GhostModeActivity":"public class GhostModeActivity {}",
        "app.exteraless.plugins.ui.PluginsActivity":"public class PluginsActivity {}",
        "org.telegram.ui.Cells.TextSettingsCell":"""
          public class TextSettingsCell extends android.view.View {
            public void setText(String title,boolean d){}
            public void setTextAndValue(String title,String value,boolean d){}
          }
        """,
        "org.telegram.ui.Cells.TextDetailSettingsCell":"public class TextDetailSettingsCell extends TextSettingsCell {}",
        "org.telegram.ui.Cells.TextCheckCell":"""
          public class TextCheckCell extends android.view.View {
            public boolean checked;
            public void setTextAndValueAndCheck(String t,String v,boolean c,boolean m,boolean d){checked=c;}
            public void setChecked(boolean value){checked=value;}
          }
        """,
        "tw.nekomimi.nekogram.ui.cells.HeaderCell":"public class HeaderCell extends android.view.View {public void setText(String t){}}",
        "tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity":"""
          import java.util.*;
          import android.content.Context;
          import android.view.View;
          import androidx.recyclerview.widget.RecyclerView;
          public abstract class BaseNekoSettingsActivity {
            public static final int TYPE_SHADOW=1,TYPE_SETTINGS=2,TYPE_CHECK=3,TYPE_HEADER=4,TYPE_DETAIL_SETTINGS=6;
            protected HashMap<String,Integer> rowMap=new HashMap<>();
            protected HashMap<Integer,String> rowMapReverse=new HashMap<>();
            protected int rowCount;
            protected BaseListAdapter listAdapter;
            public int opened;
            public boolean presentFragment(Object value){opened++;return true;}
            protected abstract String getKey();
            protected abstract String getActionBarTitle();
            public abstract int getSearchGuid();
            public abstract int getSearchIcon();
            protected abstract void onItemClick(View view, int position, float x, float y);
            protected abstract BaseListAdapter createAdapter(Context context);
            protected abstract class BaseListAdapter {
              public BaseListAdapter(Context context){}
              public abstract int getItemViewType(int position);
              public abstract void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial);
              public void notifyItemChanged(int position){}
            }
            public Map<String,Integer> build(){updateRows(); listAdapter=createAdapter(null); return new HashMap<>(rowMap);}
            public String routeKey(){return getKey();}
            public void tap(int pos){
              var h = new RecyclerView.ViewHolder();
              h.itemView=switch(listAdapter.getItemViewType(pos)){
                case TYPE_CHECK -> new org.telegram.ui.Cells.TextCheckCell();
                case TYPE_SETTINGS -> new org.telegram.ui.Cells.TextSettingsCell();
                case TYPE_DETAIL_SETTINGS -> new org.telegram.ui.Cells.TextDetailSettingsCell();
                default -> throw new AssertionError();
              };
              listAdapter.onBindViewHolder(h,pos,false);
              onItemClick(h.itemView,pos,0,0);
              if(h.itemView instanceof org.telegram.ui.Cells.TextCheckCell c &&
                  c.checked!=app.heartgram.HeartGramPrefs.prefs().values.get(rowMapReverse.get(pos))) throw new AssertionError();
            }
            ROW_IMPL
          }
        """.replace("ROW_IMPL", row_impl),
    }
    files = [ACT, JAVA / "app/heartgram/attachments/QuickAttachmentOrder.java"]
    for key, body in stubs.items():
        name, _, cls = key.rpartition(".")
        dest = tmp_path / (key.replace(".", "/")+".java")
        dest.parent.mkdir(parents=True,exist_ok=True)
        dest.write_text(f"package {name};\n"+body)
        files.append(dest)
    test = tmp_path/"ToolsTest.java"
    test.write_text("""
        import app.heartgram.settings.HeartGramToolsActivity;
        import app.heartgram.HeartGramPrefs;
        import java.util.*;
        public class ToolsTest {
          ROUTE_CODE
          static void ok(boolean v){if(!v)throw new AssertionError();}
          public static void main(String[] args) {
            var tools=new HeartGramToolsActivity();
            var addresses=tools.build();
            ok(addresses.size()==20 && addresses.equals(tools.build()));
            ok(new HashSet<>(addresses.values()).size()==20);
            String path=linkPathFor(tools.routeKey());
            ok(path.equals("HeartGramSettings/tools") && isDeepLink(path) && !isDeepLink(path+"wrong"));
            var values=HeartGramPrefs.prefs().values;
            ok(values.isEmpty());
            for(var key:addresses.keySet()) ok(tools.rowTitle(key)!=null && !tools.rowTitle(key).isEmpty());
            ok(tools.rowTitle("unknown")==null && values.isEmpty());
            for(var e:addresses.entrySet()){
              String key=e.getKey();
              tools.tap(e.getValue());
              if(!values.containsKey(key)) continue;
              boolean on=values.get(key);
              tools.tap(e.getValue());
              ok(values.get(key)!=on);
            }
            ok(tools.opened==3 && values.size()==15);
            ok(app.exteraless.settings.OpenExteraGeneralActivity.focused==1);
            ok(!values.get("storyPrivacyAlways") && !values.get("personal_chat_pin") && !values.get("reply_full_quote"));
            ok(values.get("jump_undo") && values.get("monet_panels"));
            ok(tw.nekomimi.nekogram.helpers.MonetHelper.refreshed==6);
            ok(app.heartgram.attachments.QuickAttachmentGrid.opened==1 && app.heartgram.badges.HeartGramSupportSheet.opened==1);
          }
        }
        """.replace("ROUTE_CODE",route))
    subprocess.run(["javac","-encoding","UTF-8","-d", tmp_path,*files,test],check=True,timeout=30)
    subprocess.run(["java","-cp",tmp_path,"ToolsTest"],check=True,timeout=10)
