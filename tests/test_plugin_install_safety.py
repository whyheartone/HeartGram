"""Install a private snapshot and report silent activation problems without Android."""
from test_hg4_websupport import JAVA, run_java

PLUGINS = JAVA / "app/exteraless/plugins"


def test_snapshot_scopes_and_fails_closed(tmp_path):
    run_java(tmp_path, [PLUGINS / "PluginInstallSnapshot.java"], {}, """
        import java.io.*;
        import java.nio.file.*;
        public class SnapshotCheck {
            static void check(boolean ok) { if (!ok) throw new AssertionError(); }
            public static void main(String[] args) throws Exception {
                File dir = new File(args[0]);
                check(dir.mkdir());
                File source = new File(dir,"source.plugin");
                File dest = new File(dir,"installed.py");
                Files.writeString(source.toPath(),"original");
                try (var before = PluginInstallSnapshot.capture(source, dir)) {
                    Files.writeString(source.toPath(),"modified");
                    try (var other = PluginInstallSnapshot.capture(source,dir);
                         var zip = PluginInstallSnapshot.capture(() -> new ByteArrayInputStream(
                             new byte[]{80,75,3,4}),"example.plugin",dir)) {
                        check(!before.file.equals(other.file));
                        check(!PluginInstallSnapshot.isArchive(other.file));
                        check(PluginInstallSnapshot.isArchive(zip.file));
                        check(other.file.getName().endsWith(".plugin"));
                        PluginInstallSnapshot.publish(before.file, dest, before);
                        check(Files.readString(dest.toPath()).equals("original"));
                        Files.writeString(before.file.toPath(),"tampered");
                        try {
                            PluginInstallSnapshot.publish(before.file, dest, before);
                            throw new AssertionError("tampered source accepted");
                        } catch (IOException expected) {
                            check(expected.getMessage().contains("changed"));
                        }
                        check(Files.readString(dest.toPath()).equals("original"));
                        check(Files.readString(other.file.toPath()).equals("modified"));
                    }
                }
                try {
                    PluginInstallSnapshot.capture(() -> new ByteArrayInputStream(new byte[0]),".elyx",dir);
                    throw new AssertionError("empty source accepted");
                } catch (IOException expected) {}
                try {
                    PluginInstallSnapshot.capture(() -> null,".eaf",dir);
                    throw new AssertionError("missing source accepted");
                } catch (IOException expected) {}
                check(dir.list().length == 2);
            }
        }
        """, "app.exteraless.plugins.SnapshotCheck", (str(tmp_path / "cache"),))


def test_disabled_and_silent_plugins(tmp_path):
    run_java(tmp_path, [PLUGINS / "PluginStatus.java"], {
        "org.telegram.messenger.R": """public class R { public static class string {
            public static int PluginsSafeModeSummary=1, HGPluginNotRunning=2, HGPluginAccessIssue=3,
                HGPluginHookEngine=4, HGPluginHookIssue=5, HGPluginCallbackIssue=6;
        }}""",
        "org.telegram.messenger.LocaleController": """public class LocaleController {
            public static String getString(int n){return String.valueOf(n);}
            public static String formatString(int n,String arg){return n+arg;}
        }""",
        "app.exteraless.plugins.Plugin": """class Plugin {
            boolean enabled, loaded; String loadError; PluginStatus status = new PluginStatus();
        }""",
        "app.exteraless.plugins.PluginPermissions": """class PluginPermissions {
            static boolean isKnown(String p) {return "network".equals(p);}
        }""",
        "app.exteraless.plugins.ui.PluginPermissionsActivity": """public class PluginPermissionsActivity {
            public static String titleOf(String permission){return permission;}
        }""",
        "app.exteraless.plugins.xposed.XposedHooks": """public class XposedHooks {
            public static boolean broken; public static boolean isNativeHooksBroken(){return broken;}
        }""",
        "app.exteraless.plugins.PluginsController": """class PluginsController {
            static PluginsController instance = new PluginsController();
            static PluginsController getInstance(){return instance;}
            Plugin p=new Plugin(); boolean safe;
            Plugin getPlugin(String id){return "one".equals(id) ? p : null;}
            boolean isSafeMode(){return safe;}
        }"""
    }, """
        public class PluginStatusCheck {
            static Plugin p=PluginsController.instance.p;
            static void check(String want){
                if (!java.util.Objects.equals(want,p.status.warning(p))) throw new AssertionError(want);
            }
            public static void main(String[] args){
                check(null);
                p.enabled=true; check("2");
                PluginsController.instance.safe=true; check("1");
                PluginsController.instance.safe=false; p.loaded=true; check(null);
                PluginStatus.denied("two","network"); PluginStatus.denied("one","unknown"); check(null);
                PluginStatus.callbackFailed("one"); check("6");
                PluginStatus.hookFailed("one"); check("5");
                app.exteraless.plugins.xposed.XposedHooks.broken=true; check("4");
                PluginStatus.denied("one","network"); check("3network");
                p.loadError="bad"; check(null);
                p.status.clear(); p.loadError=null; check(null);
            }
        }
        """, "app.exteraless.plugins.PluginStatusCheck")
