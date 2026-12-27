"""Install a private snapshot and report silent activation problems without Android."""
from test_hg4_websupport import JAVA, run_java
from test_hg4_stories import body

PLUGINS = JAVA / "app/exteraless/plugins"


def test_menu_dispatch_respects_wallet_safe_mode_and_unload(tmp_path):
    source = (PLUGINS / "PluginsController.java").read_text(encoding="utf-8")
    methods = "\n".join(body(source, sig) for sig in (
        "public void dispatchMenuClick(", "public boolean dispatchMenuClick("))
    run_java(tmp_path, [PLUGINS / "MenuItemRecord.java", PLUGINS / "PluginRuntime.java"], {
        "com.chaquo.python.PyObject": """public class PyObject {
            public int calls; public String owner; public boolean fail;
            public void callAttr(String key, Object arg) {
                calls++; owner=app.exteraless.plugins.PluginRuntime.current();
                if(fail) throw new IllegalStateException("fixture");
            }
        }""",
        "org.telegram.ui.Wallet.WalletPluginFreeze": """public class WalletPluginFreeze {
            public static boolean frozen;
            public static boolean isFrozen(){return frozen;}
        }"""
    }, """
        import java.util.*;
        import com.chaquo.python.PyObject;
        import org.telegram.ui.Wallet.WalletPluginFreeze;
        public class MenuCheck {
            static class Plugin {boolean enabled=true, loaded=true;}
            static class PluginsWatchdog {
                int depth,errors;
                void notePluginEnter(String id){depth++;}
                void notePluginExit(String id){depth--;}
                void handlePluginError(String id,Throwable ex){errors++;}
            }
            final Plugin plugin=new Plugin();
            final List<MenuItemRecord> menuItems=new ArrayList<>();
            final PluginsWatchdog watchdog=new PluginsWatchdog();
            PluginsWatchdog getWatchdog(){return watchdog;}
            Plugin getPlugin(String id){return "one".equals(id) ? plugin : null;}
            boolean safe;
            boolean isSafeMode(){return safe;}
            METHODS
            static void check(boolean b){if(!b)throw new AssertionError();}
            public static void main(String[] args) {
                MenuCheck m=new MenuCheck();
                var click=new PyObject(); var hold=new PyObject();
                m.menuItems.add(new MenuItemRecord("one","item",MenuItemRecord.MenuType.MAIN_MENU,
                    "Test",null,null,null,0,click,hold));
                m.menuItems.add(new MenuItemRecord("one","old",MenuItemRecord.MenuType.MAIN_MENU,
                    "Legacy",null,null,null,0,click));
                m.dispatchMenuClick("one","item",Map.of());
                check(click.calls==1 && "one".equals(click.owner) && hold.calls==0);
                check(m.dispatchMenuClick("one","item",Map.of(),true));
                check(!m.dispatchMenuClick("one","old",Map.of(),true));
                check(click.calls==1 && hold.calls==1);
                m.plugin.loaded=false;
                check(!m.dispatchMenuClick("one","item",Map.of(),false));
                m.plugin.loaded=true; m.safe=true;
                check(!m.dispatchMenuClick("one","item",Map.of(),true));
                m.safe=false; WalletPluginFreeze.frozen=true;
                check(!m.dispatchMenuClick("one","item",Map.of(),true));
                WalletPluginFreeze.frozen=false; hold.fail=true;
                m.dispatchMenuClick("one","item",Map.of(),true);
                check(PluginRuntime.current()==null && m.watchdog.depth==0 && m.watchdog.errors==1);
                check(click.calls==1 && hold.calls==2);
            }
        }
        """.replace("METHODS",methods), "app.exteraless.plugins.MenuCheck")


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
                HGPluginHookEngine=4, HGPluginHookIssue=5, HGPluginCallbackIssue=6, HGPluginMenuIssue=7;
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
                PluginStatus.menuFailed("one"); check("7");
                PluginStatus.hookFailed("one"); check("5");
                app.exteraless.plugins.xposed.XposedHooks.broken=true; check("4");
                PluginStatus.denied("one","network"); check("3network");
                p.loadError="bad"; check(null);
                p.status.clear(); p.loadError=null; check(null);
            }
        }
        """, "app.exteraless.plugins.PluginStatusCheck")


def test_install_rejects_mismatched_backup_and_restores_working_plugin(tmp_path):
    """Drive the controller's actual install sequence with deterministic fake plugin callbacks."""
    source = (PLUGINS / "PluginsController.java").read_text(encoding="utf-8")
    methods = "\n".join(body(source, sig) for sig in (
        "private void installFile(", "private static boolean isCanonicalFile(",
        "private void registerInstall("))
    run_java(tmp_path, [PLUGINS / "PluginInstallSnapshot.java"], {}, """
        import java.util.*;
        import java.util.concurrent.Executor;
        import java.io.*;
        import java.nio.file.*;
        class UpdateStub {
            static class PluginsConstants {
                static String PLUGIN_EXT_PY=".py", PLUGIN_EXT_ELYX=".elyx", PLUGIN_EXT_EAF=".eaf",
                    KEY_PLUGIN_ENABLED_PREFIX="enabled";
            }
            static final String[] PLUGIN_FILE_EXTS={".py",".plugin",".elyx",".eaf"};
            static final java.util.regex.Pattern PLUGIN_ID=java.util.regex.Pattern.compile("[a-z]+");
            static class Plugin {
                boolean enabled,loaded;
                String id="demo",path,loadError;
            }
            static class PluginPermissions {
                static String HOOKS="hooks";
                static List<String> stored;
                static List<String> getStored(String id){return stored;}
                static void setGranted(String id,List<String> p){stored=p;}
                static void clear(String id){stored=null;}
                static boolean has(String id,String key){return false;}
                static boolean hasRecord(String id){return stored!=null;}
            }
            static class PluginTrustLevel {
                static int level, ISOLATED=0;
                static void setLevel(String id,int l){level=l;}
                static int getLevel(String id){return level;}
                static void clear(String id){level=0;}
            }
            static class PluginCapabilityScan {
                static Map<String,List<String>> saved=Map.of();
                static Map<String,List<String>> load(String id){return saved;}
                static void clear(String id){saved=Map.of();}
                static void store(String id,Map<String,List<String>> s){saved=s;}
            }
            static class PluginInstallHelper {
                record Consent(PluginInstallSnapshot snapshot, Plugin plugin) {
                    void apply() {
                        PluginPermissions.setGranted("demo", List.of("network"));
                        PluginTrustLevel.setLevel("demo",1);
                        PluginCapabilityScan.clear("demo");
                    }
                }
            }
            static class PluginsBackup {
                static class Entry {String id="demo",settings="new-settings";}
            }
            static class PluginSinkGate {static String callingPlugin(){return null;}}
            static class FileLog {static void e(String s, Throwable t){} static void w(String s){}}
            static class PythonPluginsEngine {
                static PythonPluginsEngine getInstance(){return new PythonPluginsEngine();}
                String readMetadataJson(String path)throws IOException{return Files.readString(Path.of(path));}
                void unload(Plugin plugin){plugin.loaded=false;}
            }
            static class SharedPreferences {
                boolean enabled;
                SharedPreferences edit(){return this;}
                SharedPreferences remove(String path){return this;}
                SharedPreferences putBoolean(String key,boolean e){enabled=e;return this;}
                void apply(){}
            }
            interface InstallCallback {void result(boolean ok);}
            void deliver(InstallCallback cb,boolean ok,String msg,Plugin plugin){cb.result(ok);}
            final SharedPreferences preferences=new SharedPreferences();
            SharedPreferences metadataPrefs(){return null;}
            final Map<String,String> knownPaths=new HashMap<>(),metadataJsonCache=new HashMap<>();
            final Map<String,Plugin> plugins=new HashMap<>();
            final Executor fileExecutor=Runnable::run;
            final UpdateStub appContext=this;
            File dir;
            File getCacheDir(){return dir;}
            File getPluginsDir(){return dir;}
            boolean awaitEngineStarted(){return true;}
            boolean isSafeMode(){return false;}
            void unregisterPluginHooks(String id){}
            void markUnconsented(String id){PluginTrustLevel.setLevel(id,0);}
            Plugin getPlugin(String id){return plugins.get(id);}
            String settings="old-settings";
            String exportPluginSettings(String id){return settings;}
            void replacePluginSettings(String id,String value){settings=value;}
            Plugin parsePluginMetadata(File f,String json){
                Plugin p=new Plugin();
                if(json.equals("mismatch"))p.id="someone";
                p.path=f.getAbsolutePath();
                return p;
            }
            void loadPluginInternal(Plugin p){
                try {
                    String content=Files.readString(Path.of(p.path));
                    if(content.equals("crash"))throw new IllegalStateException();
                    if(content.equals("broken")) p.loadError="bad";
                    else p.loaded=true;
                } catch(IOException ex){throw new AssertionError(ex);}
            }
            METHODS
            static void check(boolean b){if(!b)throw new AssertionError();}
            void test(Path dirPath)throws Exception{
                dir=dirPath.toFile();
                File target=new File(dir,"demo.py");
                Plugin old=new Plugin();
                Files.writeString(target.toPath(),"good");
                old.path=target.getAbsolutePath();old.enabled=old.loaded=true;
                registerInstall(old,true);
                PluginPermissions.stored=List.of("ui","network");
                PluginTrustLevel.level=2;
                var scan=Map.of("network",List.of("ok"));
                PluginCapabilityScan.saved=scan;
                var entry=new PluginsBackup.Entry();
                File source=new File(dir,"file.elyx");
                List<Boolean> results=new ArrayList<>();
                for(var mode:List.of("mismatch","broken","crash")){
                    Files.writeString(source.toPath(),mode);
                    installFile(source,true,false,null,entry,results::add);
                    check(!results.get(results.size()-1));
                    check(old==getPlugin("demo") && old.enabled && old.loaded);
                    check(preferences.enabled && PluginPermissions.stored.size()==2);
                    check(PluginTrustLevel.level==2 && PluginCapabilityScan.saved.equals(scan));
                    check("old-settings".equals(settings));
                    check(Files.readString(target.toPath()).equals("good"));
                    check(!dirPath.resolve("demo.elyx").toFile().exists() && dir.list().length==2);
                }
                var py=new File(dir,"update.plugin");
                Files.writeString(py.toPath(),"broken");
                try(var snapshot=PluginInstallSnapshot.capture(py,dir)){
                    installFile(py,true,false,new PluginInstallHelper.Consent(snapshot,new Plugin()),null,results::add);
                    check(old==getPlugin("demo") && old.loaded && old.enabled);
                    check(PluginTrustLevel.level==2 && PluginPermissions.stored.size()==2);
                    check(Files.readString(target.toPath()).equals("good"));
                }
                Files.writeString(py.toPath(),"good");
                installFile(py,true,false,null,entry,results::add);
                check(PluginTrustLevel.level==2 && getPlugin("demo").loaded);
                Files.writeString(source.toPath(),"changed");
                installFile(source,true,false,null,entry,results::add);
                check(results.equals(List.of(false,false,false,false,true,true)));
                check(!target.exists() && getPlugin("demo").loaded && preferences.enabled);
                check(PluginTrustLevel.level==0 && PluginPermissions.stored==null);
                check(settings.equals("new-settings") && PluginCapabilityScan.saved.isEmpty());
            }
        }
        public class InstallCheck {
            public static void main(String[] args)throws Exception{
                new UpdateStub().test(Files.createDirectory(Path.of(args[0],"testplugins")));
            }
        }
        """.replace("METHODS",methods), "app.exteraless.plugins.InstallCheck", (str(tmp_path),))
