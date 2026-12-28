"""Real preference binding and Android-independent exercise of old/new deep-link dispatcher."""
from pathlib import Path
import re
import shutil
import subprocess
import pytest

JAVA = Path("TMessagesProj/src/main/java")
OPT = JAVA / "app/heartgram/settings/HeartGramOption.java"
LINKS = JAVA / "tw/nekomimi/nekogram/helpers/SettingsHelper.java"
PREFS = JAVA / "app/heartgram/settings/PortablePreferences.java"
HOST = JAVA / "app/exteraless/settings"
GHOST = JAVA / "tw/nekomimi/nekogram/settings/GhostModeActivity.java"


def options():
    return re.findall(r'^\s+[A-Z0-9_]+\("(\w+)", "(\w+)", (true|false),', OPT.read_text(), re.M)


def test_tools_match_portable_schema_and_search():
    rows = options()
    keys = {key for key, _, _ in rows}
    schema = PREFS.read_text().split("// Current and legacy")[0]
    assert len(keys) == len(rows) == 17
    switches = {"storyPrivacyAlways", "message_menu_elevated", "drawer_wallpaper",
                "bubble_enabled", "bubble_other_themes", "bubble_out_enabled", "bubble_out_other_themes",
                "wallpaper_blur", "haptic_enabled",
                "haptic_group_navigation", "haptic_group_chat", "haptic_group_media", "haptic_group_player", "haptic_group_controls"}
    assert keys | switches == set(re.findall(r'"(\w+)"', schema.split('BOOLEANS = Set.of(')[1]))
    for direction in ("in", "out"):
        for suffix, bounds in {"opacity": (20, 100), "dim": (-100, 100), "text": (0, 3), "color": (-16777216, 0)}.items():
            assert f'integer("bubble_{direction}_{suffix}", {bounds[0]}, {bounds[1]})' in PREFS.read_text()
    assert 'integer("wallpaper_dim", 0, 100)' in PREFS.read_text()
    assert 'integer("wallpaper_tint", 0, 40)' in PREFS.read_text()
    for entry in ("HGMessageBackgrounds", "HGMessageColorsSearch", "HGChatWallpaperEffects"):
        assert f'getString(R.string.{entry})' in LINKS.read_text()
    for suffix, bounds in {"height": (150, 280), "zoom": (100, 300), "x": (0, 100), "y": (0, 100)}.items():
        assert f'integer("drawer_wallpaper_{suffix}", {bounds[0]}, {bounds[1]})' in PREFS.read_text()
    # The player exposes its timer by default. Monet scopes apply only to Monet themes.
    assert {key for key, _, default in rows if default == "true"} == {
        "player_sleep_timer_enabled", "monet_panels", "monet_accents", "monet_bubbles"
    }
    assert not OPT.with_name("HeartGramToolsActivity.java").exists()
    root = (HOST / "OpenExteraSettingsActivity.java").read_text()
    assert "toolsRow" not in root and "HeartGramToolsActivity" not in root
    other = (HOST / "OpenExteraOtherActivity.java").read_text()
    assert "supportCallToAction()" in other and "HeartGramSupportSheet.show" in other
    mapping = {"general": "General", "appearance": "Appearance", "chats": "Chats",
               "media": "Chats", "ayumoments": "AyuMoments"}
    hosts = {screen: (HOST / f"OpenExtera{suffix}Activity.java").read_text()
             for screen, suffix in mapping.items()}
    hosts["md3"] = OPT.with_name("HeartGramMd3Activity.java").read_text()
    links = LINKS.read_text()
    for key, screen, _ in rows:
        if screen == "inlineResults":
            target = (HOST / "InlineResultsActivity.java").read_text()
            assert key == "inline_highlights" and f'"{key}"' in target
            assert "HeartGramOption.INLINE_HIGHLIGHTS.toggle()" in target
            assert "HeartGramOption.INLINE_HIGHLIGHTS.checked()" in target
            assert "SettingsRowMenu.show" in target and "InlineResultsActivity.linkKey(id)" in links
            assert f'addRow("{key}")' not in hosts["chats"]
            continue
        host = hosts[screen]
        assert host.count(f'addRow("{key}")') == 1
        if screen == "md3":
            assert "String key = rowMapReverse.get(position);" in host and "HeartGramOption.toggle(key, view)" in host
        else:
            assert 'HeartGramOption.toggle(rowMapReverse.get(position), view)' in host
        assert 'HeartGramOption.bind(rowMapReverse.get(position), cell)' in host
        assert f'return "exteraless_{screen}"' in host
        if screen in {"media", "chats"}:
            method = "updateMediaRows" if screen == "media" else "updateChatRows"
            assert f'addRow("{key}")' in host.split(f"private void {method}()")[1].split("\n    }")[0]
    appearance_rows = hosts["appearance"].split("protected void updateRows()", 1)[1].split("\n    }", 1)[0]
    assert "SDK_INT" not in appearance_rows[:appearance_rows.index('addRow("monet_panels");')]
    assert 'blockAdsRow = addRow("blockAds"' in hosts["general"]
    ghost = GHOST.read_text()
    assert 'storyPrivacyAlwaysRow = addRow("storyPrivacyAlways")' in ghost
    assert 'app.heartgram.StoryPrivacy.setAlwaysEnabled(enabled)' in ghost
    assert 'return "exteraless_ghost";' in ghost
    assert 'exteralessFragments.add(new GhostModeActivity());' in links
    assert 'if (option != null) return option.title();' in links
    assert 'finalNeko_fragment.scrollToRow(rowFinal, unknown)' in links
    assert 'HeartGramToolsActivity' not in links


def test_monet_color_moves_next_to_native_theme_picker_without_moving_preferences():
    appearance = (HOST / "OpenExteraAppearanceActivity.java").read_text()
    theme = (JAVA / "org/telegram/ui/ThemeActivity.java").read_text()
    native_entry = (JAVA / "org/telegram/ui/SettingsActivity.java").read_text()
    assert "presentSettingFragment(new ThemeActivity(ThemeActivity.THEME_TYPE_BASIC))" in native_entry
    assert "showMonetPicker" not in appearance and "monetSeed" not in appearance
    assert theme.count("monetSeedRow = rowCount++;") == 1
    section = theme.split("} else if (currentType == THEME_TYPE_BASIC) {", 1)[1]
    assert section.index("themeListRow2 = rowCount++;") < section.index("monetSeedRow = rowCount++;") < section.index("themeInfoRow = rowCount++;")
    assert "SDK_INT" not in section[section.index("themeListRow2 = rowCount++;"):section.index("monetSeedRow = rowCount++;")]
    assert "SettingsHelper.linkPathFor(\"chatstyle\") + \"?r=monetSeed\"" in theme
    assert "builder.setNeutralButton" in theme and "(d, w) -> setMonetSeed(0)" in theme
    assert theme.count("MonetHelper.applyCustomSeed(color);") == 1
    assert "listAdapter.notifyItemChanged(themeListRow2);" in theme[theme.index("private void setMonetSeed"):][:550]
    assert "layoutManager.scrollToPositionWithOffset(monetSeedRow, dp(60));" in theme
    assert '"monet_seed"' in PREFS.read_text()
    assert "callback.presentFragment(ThemeActivity.forMonetColors())" in LINKS.read_text()


def test_runtime_rows_routes_and_round_trip(tmp_path):
    if not shutil.which("javac") or not shutil.which("java"):
        pytest.skip("JDK unavailable")
    links = LINKS.read_text()
    route = links[links.index("    private static final String HOST_NAGRAM"):links.index("    private static String rowTitle(")]
    route = route.replace("app.heartgram.settings.HeartGramMd3Activity", "HeartGramMd3Activity")
    emoji = (JAVA / "org/telegram/ui/Components/EmojiView.java").read_text()
    panel = (emoji[emoji.index("    private static boolean panelResizeEnabled"):emoji.index("    private ItemOptions panelSizeMenu")] +
             emoji[emoji.index("    private static int panelLevel"):emoji.index("    @Override", emoji.index("    public static int panelDp"))])
    stubs = {
        "android.view.View": "public class View {}",
        "android.os.Build": "public class Build {public static class VERSION {public static int SDK_INT=35;}}",
        "org.telegram.ui.Cells.TextCheckCell": """
          public class TextCheckCell extends android.view.View {
            public String title,detail; public boolean checked,enabled; public int icon=-1;
            public void setEnabled(boolean v,Object a){enabled=v;}
            public void setIcon(int i){icon=i;}
            public void setTextAndValueAndCheck(String name,String hint,boolean state,boolean m,boolean d){
              title=name; detail=hint; checked=state;
            }
            public void setChecked(boolean value){checked=value;}
          }""",
        "app.heartgram.HeartGramLabels": """
          public class HeartGramLabels {public static boolean ru;
            public static String tr(String a,String b){return ru?a:b;}
          }""",
        "app.heartgram.HeartGramPrefs": """
          public class HeartGramPrefs {
            public static final HeartGramPrefs INSTANCE=new HeartGramPrefs();
            public final java.util.Map<String,Boolean> values=new java.util.HashMap<>();
            public static HeartGramPrefs prefs(){return INSTANCE;}
            public HeartGramPrefs edit(){return this;}
            public int getInt(String k,int d){return k.equals("gif_grid")?-1:k.equals("emoji_grid")?1:d;}
            public void apply(){}
            public HeartGramPrefs putBoolean(String key,boolean flag){values.put(key,flag);return this;}
            public boolean getBoolean(String key,boolean fallback){return values.getOrDefault(key,fallback);}
          }""",
        "tw.nekomimi.nekogram.helpers.MonetHelper": """
          public class MonetHelper {public static int refreshed;
            public static void refreshPalette(){refreshed++;}
          }"""
    }
    files = [OPT]
    for key, body in stubs.items():
        dest = tmp_path / (key.replace(".", "/") + ".java")
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_text(f"package {key.rpartition('.')[0]};\n" + body)
        files.append(dest)
    classes = sorted(set(re.findall(r'new (\w+Activity)\(', route)) - {"OpenExteraChatsActivity", "NekoTranslatorSettingsActivity", "ThemeActivity", "HapticsActivity"})
    fragments = "\n".join(f"static class {name} extends BaseNekoSettingsActivity {{}}" for name in classes)
    destinations = {"inlineResults": "InlineResultsActivity", "media": "OpenExteraChatsActivity:media", "chats": "OpenExteraChatsActivity:chats",
                    "appearance": "OpenExteraAppearanceActivity", "general": "OpenExteraGeneralActivity",
                    "ayumoments": "OpenExteraAyuMomentsActivity", "md3": "HeartGramMd3Activity"}
    cases = "\n".join(f'check("{key}", "{screen}", "{destinations[screen]}", {default});'
                      for key, screen, default in options())
    test = tmp_path / "SettingsTest.java"
    test.write_text("""
        import app.heartgram.settings.HeartGramOption;
        import app.heartgram.HeartGramPrefs;
        import app.heartgram.HeartGramLabels;
        import org.telegram.ui.Cells.TextCheckCell;
        import java.util.*;
        public class SettingsTest {
          static class Activity {}
          static class TextUtils {static boolean isEmpty(String s){return s==null || s.isEmpty();}}
          static class AndroidUtilities {static void runOnUIThread(Runnable r){r.run();} static int dp(float v){return Math.round(v);}}
          static final int TAB_EMOJI=1,TAB_GIFS=2,TAB_STICKERS=3;
          PANEL_CODE
          static class PasscodeHelper {static String getSettingsKey(){return "key";}}
          static void sendLogs(Activity a,boolean v){throw new AssertionError();}
          static class Uri {
            String path,row; Uri(String p,String r){path=p;row=r;}
            List<String> getPathSegments(){return Arrays.asList(path.split("/"));}
            String getQueryParameter(String k){return k.equals("r")?row:k.equals("v")?"true":null;}
          }
          static class BaseFragment {}
          static class BaseNekoSettingsActivity extends BaseFragment {
            void scrollToRow(String k,Runnable unknown){focused=k;}
          }
          static class BaseNekoXSettingsActivity extends BaseNekoSettingsActivity {
            void importToRow(String k,String v,Runnable r){throw new AssertionError();}
          }
          static class HapticsActivity extends BaseNekoSettingsActivity {
              static HapticsActivity forRow(String key) {return new HapticsActivity();}
          }
          static class NekoTranslatorSettingsActivity extends BaseNekoXSettingsActivity {}
          static class OpenExteraChatsActivity extends BaseNekoSettingsActivity {
            static final int SCREEN_MEDIA=1, SCREEN_MENUS=2, SCREEN_HIDING=3;
            int mode; OpenExteraChatsActivity(){} OpenExteraChatsActivity(int n){mode=n;}
          }
          static class ThemeActivity extends BaseFragment {
            static final int THEME_TYPE_BASIC=0, THEME_TYPE_THEMES_BROWSER=1;
            final String highlight;
            ThemeActivity(int type){
              assert type==THEME_TYPE_BASIC || type==THEME_TYPE_THEMES_BROWSER;
              highlight=type==THEME_TYPE_THEMES_BROWSER ? "themes" : null;
            }
            private ThemeActivity(){highlight="monetSeed";}
            static ThemeActivity forMonetColors(){return new ThemeActivity();}
          }
          FRAGMENTS
          interface Callback {void presentFragment(BaseFragment f);}
          static String focused,opened;
          ROUTE_CODE
          static void open(String path,String key,String expected,String focus){
            focused=opened=null;
            processDeepLink(null,new Uri(path,key), f->{
              opened=f.getClass().getSimpleName();
              if(f instanceof OpenExteraChatsActivity c)opened+=":"+(c.mode==1?"media":"chats");
              if(f instanceof ThemeActivity a)focused=a.highlight;
            },()->{throw new AssertionError(path+"?r="+key);});
            assert expected.equals(opened)&&Objects.equals(focus,focused):path+"?r="+key+" => "+opened+" / "+focused;
          }
          static void check(String key,String screen,String dest,boolean fallback){
            var cell=new TextCheckCell();
            var values=HeartGramPrefs.prefs().values;
            String path=linkPathFor("exteraless_"+screen);
            assert path.equals("HeartGramSettings/"+screen)&&isDeepLink(path)&&!isDeepLink(path+"wrong");
            open(path,key,dest,key);
            for(String legacy:List.of("HeartGramSettings/tools","exteraless/tools","nasettings/exteraless_tools"))
              open(legacy,key,dest,key);
            assert !values.containsKey(key);
            HeartGramLabels.ru=false;
            assert HeartGramOption.bind(key,cell)&&cell.checked==fallback&&cell.enabled&&cell.icon==0;
            assert !cell.title.isEmpty()&&!cell.detail.isEmpty()&&HeartGramOption.find(key).checked()==fallback;
            String english=cell.title, englishDetail=cell.detail;
            HeartGramLabels.ru=true;
            assert HeartGramOption.bind(key,cell)&&(!english.equals(cell.title) || key.endsWith("_expressive") && !englishDetail.equals(cell.detail));
            assert !HeartGramOption.toggle(key,new android.view.View())&&!values.containsKey(key);
            assert HeartGramOption.toggle(key,cell)&&cell.checked!=fallback&&values.get(key)!=fallback;
            var recycled=new TextCheckCell();
            assert HeartGramOption.bind(key,recycled)&&recycled.checked!=fallback;
            assert HeartGramOption.toggle(key,recycled)&&recycled.checked==fallback&&values.get(key)==fallback;
          }
          public static void main(String[] args) {
            var values=HeartGramPrefs.prefs().values;
            String legacy="HeartGramSettings/tools";
            assert isDeepLink(legacy);
            open(legacy,"storyPrivacyAlways","GhostModeActivity","storyPrivacyAlways");
            open(linkPathFor("exteraless_ghost"),"storyPrivacyAlways","GhostModeActivity","storyPrivacyAlways");
            open(legacy,"shortcut_ghost","GhostModeActivity","ghostMode");
            open(legacy,"shortcut_safe","PluginsInfoActivity",null);
            open(legacy,"support_heart","OpenExteraOtherActivity",null);
            open(legacy,"browser_adblock","OpenExteraGeneralActivity","blockAds");
            open(legacy,"attachment_quick_grid","OpenExteraSettingsActivity",null);
            open(legacy,null,"OpenExteraSettingsActivity",null);
            open("HeartGramSettings/settings","tools","OpenExteraSettingsActivity",null);
            assert !HeartGramOption.bind(null,new TextCheckCell());
            assert !HeartGramOption.toggle("unknown",new TextCheckCell())&&values.isEmpty();
            String newMonet=linkPathFor("chatstyle");
            assert newMonet.equals("HeartGramSettings/chatstyle")&&isDeepLink(newMonet);
            for(String path: List.of(newMonet,"HeartGramSettings/appearance","exteraless/appearance","nasettings/exteraless_appearance"))
                open(path,"monetSeed","ThemeActivity","monetSeed");
            open(newMonet,null,"ThemeActivity",null);
            String settings = "HeartGramSettings/settings";
            for(String prefix: List.of("", "heartgram/", "extera/")) {
              open(settings,prefix+"monet_seed","ThemeActivity","monetSeed");
              open(settings,prefix+"monet_mode","ThemeActivity","themes");
              open(settings,prefix+"monet","ThemeActivity","themes");
            }
            // Our Uri stub returns the already decoded parameter, just like Android.
            String copied = "https://t.me/HeartGramSettings/settings?r=extera%2Fmonet_mode";
            var uri = java.net.URI.create(copied);
            open(uri.getPath().substring(1),uri.getQuery().substring(2),"ThemeActivity","themes");
            for (String other:List.of("extera%2Fmonet_mode","extra/monet_mode","heartgram/extera/monet_mode",
                    "extera/monet_reset","monet_apply","other")) {
              open(settings,other,"OpenExteraSettingsActivity",other);
            }
            for(String key:List.of("inline_highlights","inlineMathResult"))
              open("HeartGramSettings/chats",key,"InlineResultsActivity",key);
            for(String key:List.of("inlineNumberFormat","inlineTargetCurrency","inlineUnitConversion","inlineTimeZones"))
              open("HeartGramSettings/inlineResults",key,"InlineResultsActivity",key);
            String haptics=linkPathFor("haptics");
            assert haptics.equals("HeartGramSettings/haptics")&&isDeepLink(haptics);
            for(String key:List.of("expressiveHaptics","hapticProfile","haptic_seek","haptic_reply"))
              open(haptics,key,"HapticsActivity",key);
            String menu=linkPathFor("messageMenu");
            assert menu.equals("HeartGramSettings/messageMenu")&&isDeepLink(menu);
            String menuScreen="MessageMenuSettingsActivity";
            open(menu,null,menuScreen,null);
            for(String key:List.of("messageMenuStyle","elevatedMessageMenu","groupedMessageMenu","menuCopyPhoto"))
              open(menu,key,menuScreen,key);
            for(String path:List.of("HeartGramSettings/chats","HeartGramSettings/menus","exteraless/menus"))
              for(String key:List.of("messageMenu","groupedMessageMenu")) open(path,key,menuScreen,key);
            open("HeartGramSettings/appearance","glassMessageMenu",menuScreen,"glassMessageMenu");
            assert values.isEmpty();
            CASES
            assert !panelResizeEnabled() && panelDp(panelKey(TAB_EMOJI),100)==100;
            values.put("panel_pinch",true);
            assert panelResizeEnabled() && panelDp(panelKey(TAB_EMOJI),100)==122;
            assert panelDp(panelKey(TAB_GIFS),100)==78 && panelDp(panelKey(TAB_STICKERS),100)==100;
            values.put("panel_pinch",false);
            assert panelDp(panelKey(TAB_GIFS),100)==100 && panelDp(panelKey(TAB_EMOJI),100)==100;
            assert values.size()==17&&tw.nekomimi.nekogram.helpers.MonetHelper.refreshed==8;
            android.os.Build.VERSION.SDK_INT=24;
            open(settings,"extera/monet_mode","ThemeActivity","themes");
            open(settings,"monet_seed","ThemeActivity","monetSeed");
            open(newMonet,"monetSeed","ThemeActivity","monetSeed");
            open("HeartGramSettings/appearance","monetSeed","ThemeActivity","monetSeed");
            open(legacy,"monet_panels","OpenExteraAppearanceActivity","monet_panels");
            open("HeartGramSettings/appearance","monet_bubbles","OpenExteraAppearanceActivity","monet_bubbles");
          }
        }
        """.replace("FRAGMENTS", fragments).replace("ROUTE_CODE", route).replace("PANEL_CODE", panel).replace("CASES", cases))
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", tmp_path, *files, test], check=True, timeout=30)
    subprocess.run(["java", "-ea", "-cp", tmp_path, "SettingsTest"], check=True, timeout=10)
