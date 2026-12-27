"""Launcher resources and commit order, with a stateful fake Android package manager."""
import re
import xml.etree.ElementTree as ET

from test_hg4_websupport import JAVA, run_java


SOURCE = JAVA / "org/telegram/ui/LauncherIconController.java"
ANDROID = "{http://schemas.android.com/apk/res/android}"


def test_launcher_resources():
    resources = JAVA.parent / "res"
    aliases = ET.parse(JAVA.parent / "AndroidManifest.xml").findall("application/activity-alias")
    launcher = {item.attrib[ANDROID+"name"].split(".")[-1]: item for item in aliases
                if any(c.get(ANDROID+"name") == "android.intent.category.LAUNCHER"
                       for c in item.findall("intent-filter/category"))}
    assert [key for key, entry in launcher.items() if entry.get(ANDROID+"enabled") != "false"] == ["ExteralessIcon"]
    source = SOURCE.read_text("utf-8")
    assert set(launcher) == set(re.findall(r'"(\w+Icon)"', source))
    for title in ("Ruby", "Letter", "Orbit"):
        alias = launcher["Hg"+title+"Icon"]
        assert alias.get(ANDROID+"targetActivity") == "org.telegram.ui.LaunchActivity"
        assert alias.get(ANDROID+"exported") == "true"
        assert any(tag.get(ANDROID+"resource") == "@xml/shortcuts" for tag in alias.findall("meta-data"))
        for values in ("values", "values-ru-rRU"):
            labels = ET.parse(resources / values / "strings_hg.xml")
            assert labels.find(f"string[@name='HGIcon{title}']").text
        for key in ("icon", "roundIcon"):
            name = alias.get(ANDROID+key).split("/")[-1]+".xml"
            fallback = ET.parse(resources / "mipmap" / name)
            adaptive = ET.parse(resources / "mipmap-anydpi-v26" / name)
            assert adaptive.find("monochrome").get(ANDROID+"drawable") == "@drawable/exteraless_icon_monochrome"
            for pos, part in enumerate(("background", "foreground")):
                layer = adaptive.find(part).get(ANDROID+"drawable")
                assert layer == fallback.findall("item")[pos].get(ANDROID+"drawable")
                art = ET.parse(resources / (layer[1:]+".xml")).getroot()
                assert art.tag == "vector" and art.get(ANDROID+"viewportWidth") == "108"
                assert art.findall(".//path")


def test_launcher_switch(tmp_path):
    source = SOURCE.read_text("utf-8")
    fields = re.findall(r'R\.(string|mipmap|drawable)\.(\w+)', source)
    resources = "".join("public static class "+kind+" { public static int "+
                        ",".join(sorted(set(name for k, name in fields if k == kind)))+"; }"
                        for kind in ("string", "mipmap", "drawable"))
    run_java(tmp_path, [SOURCE], {
        "org.telegram.messenger.R": "public class R {"+resources+"}",
        "org.telegram.messenger.ApplicationLoader": """public class ApplicationLoader {
            public static android.content.Context applicationContext = new android.content.Context();
        }""",
        "org.telegram.messenger.FileLog": "public class FileLog {public static void e(Throwable t){}}",
        "androidx.annotation.RequiresApi": "public @interface RequiresApi {int value();}",
        "android.os.Build": "public class Build {public static class VERSION {public static int SDK_INT;}}",
        "android.content.ComponentName": "public record ComponentName(String pkg, String cls) {}",
        "android.content.Context": """public class Context {
            public String getPackageName(){return "sample.android";}
            public android.content.pm.PackageManager pm = new android.content.pm.PackageManager();
            public android.content.pm.PackageManager getPackageManager(){return pm;}
        }""",
        "android.content.pm.PackageManager": """
        import android.content.ComponentName;
        import java.util.*;
        public class PackageManager {
            public static final int COMPONENT_ENABLED_STATE_DEFAULT=0, COMPONENT_ENABLED_STATE_ENABLED=1,
                COMPONENT_ENABLED_STATE_DISABLED=2, DONT_KILL_APP=1;
            public record ComponentEnabledSetting(ComponentName key, int state, int flags){}
            public Map<ComponentName,Integer> states = new HashMap<>();
            public boolean unsupported, denyBatch;
            public int failAt, writes, batches;
            public int getComponentEnabledSetting(ComponentName name){return states.getOrDefault(name,0);}
            public int active(){
                int n=1;
                for(var entry:states.entrySet()){
                    if(entry.getValue()==0)continue;
                    if(entry.getKey().cls().endsWith(".ExteralessIcon"))n--;
                    if(entry.getValue()==1)n++;
                }
                return n;
            }
            public void setComponentEnabledSetting(ComponentName key,int state,int flags){
                if(flags!=DONT_KILL_APP)throw new AssertionError();
                if(++writes==failAt) throw new SecurityException();
                states.put(key,state);
                if(active()<1)throw new AssertionError("Lost launcher");
            }
            public void setComponentEnabledSettings(List<ComponentEnabledSetting> list){
                if(unsupported)throw new UnsupportedOperationException();
                if(denyBatch)throw new SecurityException();
                if(list.isEmpty())throw new AssertionError();
                batches++;
                for(var item:list){
                    if(item.flags()!=DONT_KILL_APP)throw new AssertionError();
                    states.put(item.key(),item.state());
                }
                if(active()!=1)throw new AssertionError("Batch not atomic");
            }
        }"""
    }, """import static org.telegram.ui.LauncherIconController.*;
        import static org.telegram.messenger.ApplicationLoader.applicationContext;
        import android.content.ComponentName;
        import android.content.pm.PackageManager;
        public class LauncherSwitch {
            static void check(boolean ok){if(!ok)throw new AssertionError();}
            public static void main(String[] args){
                var ctx=applicationContext;
                for(int api:new int[]{24,31,33,36,37}) {
                    android.os.Build.VERSION.SDK_INT=api;
                    for(var a:LauncherIcon.values()) for(var b:LauncherIcon.values()){
                        var pm=ctx.pm=new PackageManager();
                        pm.unsupported=api==37;
                        check(isEnabled(LauncherIcon.EXTERALESS));
                        check(trySetIcon(a));
                        pm.batches=pm.writes=0;
                        check(trySetIcon(b));
                        check(trySetIcon(b));
                        check(pm.active()==1 && isEnabled(b));
                        boolean batch=api>=33 && !pm.unsupported;
                        check(pm.writes==(batch || a==b ? 0 : 2));
                        check(pm.batches==(batch && a!=b ? 1 : 0));
                    }
                    var pm=ctx.pm=new PackageManager();
                    pm.states.put(LauncherIcon.EXTERALESS.getComponentName(ctx),2);
                    pm.states.put(new ComponentName(ctx.getPackageName(),"org.telegram.messenger.AyuIcon"),1);
                    tryFixLauncherIconIfNeeded();
                    check(isEnabled(LauncherIcon.EXTERALESS) && pm.active()==1);
                    for(int fail:new int[]{1,2}) {
                        pm=ctx.pm=new PackageManager();
                        pm.failAt=fail;
                        pm.denyBatch=true;
                        check(!trySetIcon(LauncherIcon.HG_RUBY));
                        check(isEnabled(LauncherIcon.EXTERALESS) && pm.active()==1);
                    }
                }
            }
        }""", "org.telegram.ui.LauncherSwitch")
