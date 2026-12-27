"""Run real controller methods with an in-flight deterministic fake Python call."""
from pathlib import Path
import subprocess

from test_hg4_stories import body


def test_safe_mode_blocks_new_loads_and_unloads_inflight_completion(tmp_path):
    source = (Path(__file__).resolve().parents[1] /
              "TMessagesProj/src/main/java/app/exteraless/plugins/PluginsController.java").read_text()
    methods = "\n".join(body(source, signature) for signature in (
        "public boolean isSafeMode()", "public void setSafeMode(boolean",
        "private boolean loadPluginInternal(", "private boolean publishPluginLoad(",
        "private void unloadAll()", "public void restart(boolean",
        "public void enterSafeModeFromLauncher()", "public void init(Context context)",
    ))
    java = tmp_path / "Race.java"
    java.write_text(r'''
import java.util.*;
import java.util.concurrent.*;
class Race {
    static class Plugin {
        final List<String> status = new ArrayList<>();
        String id = "Demo", path = "demo.plugin", loadError, loadDebug;
        boolean loaded, hasSettings, handlesAppEvent, handlesPreRequest, handlesPostRequest,
                handlesUpdate, handlesUpdates, handlesSendMessage;
    }
    static class PluginsConstants { static final String KEY_SAFE_MODE = "safe", KEY_SAFE_MODE_AUTO = "safe_auto",
        PREFS_NAME = "plugins", EVENT_APP_START = "start"; }
    static class PluginSinkGate { static boolean refuseFromPlugin(String method, boolean show) { return false; } }
    static class Context {
        static final int MODE_PRIVATE = 0;
        final SharedPreferences storage = new SharedPreferences();
        Context getApplicationContext() { return this; }
        SharedPreferences getSharedPreferences(String name, int access) { return storage; }
    }
    static class PluginGrantStore {
        static void get() {}
        static void warmUp() {}
    }
    static class PluginsWatchdog {
        PluginsWatchdog(SharedPreferences preferences) {}
        String recoverAfterCrash() { return null; }
        boolean consumeEarlyCrashLoop() { return false; }
        void scheduleEarlyCrashReset() {}
        void start() {}
    }
    static class XposedHooks {
        static void ensureReady() { throw new AssertionError("no enabled plugin in fixture"); }
    }
    static class SharedPreferences {
        volatile boolean safe;
        boolean getBoolean(String name, boolean fallback) { assert name.equals("safe"); return safe; }
        SharedPreferences edit() { return this; }
        SharedPreferences putBoolean(String key, boolean value) { safe = value; return this; }
        void apply() {}
    }
    static class FileLog {
        static void w(String msg) { throw new AssertionError(msg); }
        static void d(String msg) {}
        static void e(String msg) { throw new AssertionError(msg); }
    }
    static class JSONObject {
        JSONObject(String payload) { assert payload.equals("ok"); }
        boolean optBoolean(String attribute) { return attribute.equals("ok"); }
        boolean optBoolean(String attribute, boolean def) { return def; }
        JSONObject optJSONObject(String key) { return null; }
        String optString(String key, String fallback) { return fallback; }
    }
    static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("timed out");
        } catch (InterruptedException e) { throw new AssertionError(e); }
    }
    static class PythonPluginsEngine {
        interface Callback { void started(boolean ok); }
        static final PythonPluginsEngine singleton = new PythonPluginsEngine();
        static PythonPluginsEngine getInstance() { return singleton; }
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch complete = new CountDownLatch(1);
        boolean waitForCompletion = true;
        int loads, unloads;
        String loadPlugin(Plugin p) {
            loads++;
            entered.countDown();
            if (waitForCompletion) await(complete);
            return "ok";
        }
        void unload(Plugin p) { unloads++; p.loaded = false; }
        int starts;
        Boolean expectedSafeAtInit;
        void ensureStarted(Context context, Callback callback) {
            assert expectedSafeAtInit != null && context.storage.safe == expectedSafeAtInit;
            starts++;
            callback.started(true);
        }
    }
    final Object safeModeTransition = new Object();
    SharedPreferences preferences;
    boolean launcherSafeModeOnInit, initialized;
    PluginsWatchdog watchdog;
    final Map<String,String> knownPaths = Map.of("Demo","demo.plugin");
    final Map<String, String> sendMessageHooks = new HashMap<>(), requestHooks = new HashMap<>(),
        requestHooksSubstring = new HashMap<>(), updateHooks = new HashMap<>(),
        updatesContainerHooks = new HashMap<>(), hookPriorities = new HashMap<>();
    final List<String> menuItems = new ArrayList<>();
    Context appContext;
    java.io.File getPluginsDir() { return new java.io.File("does-not-exist/../."); }
    boolean hasEnabledPlugin() { return false; }
    void executeOnAppEvent(String event) { assert event.equals("start"); }
    final Plugin plugin = new Plugin();
    int settings, removedHooks;
    List<Plugin> getPluginsSnapshot() { return List.of(plugin); }
    String checkRequiredPlugins(Plugin p) { return null; }
    void unregisterPluginHooks(String id) { removedHooks++; }
    void notifyPluginSettings(String id, boolean has) { settings++; }
    void invalidateHookTargets() {}
    void rescanAndLoadEnabled() {
        assert PythonPluginsEngine.singleton.expectedSafeAtInit != null;
        assert isSafeMode() == PythonPluginsEngine.singleton.expectedSafeAtInit;
    }
    boolean isEngineEnabled() { return true; }
    METHODS
    public static void main(String[] args) throws Exception {
        PythonPluginsEngine engine = PythonPluginsEngine.getInstance();
        Race cold = new Race();
        cold.preferences = new SharedPreferences();
        var inflight = new FutureTask<Boolean>(() -> cold.loadPluginInternal(cold.plugin));
        new Thread(inflight).start();
        await(engine.entered);
        cold.restart(true);
        assert cold.isSafeMode() && !cold.plugin.loaded && engine.unloads == 0;
        assert !cold.loadPluginInternal(cold.plugin) && engine.loads == 1;
        engine.complete.countDown();
        assert !inflight.get(5, TimeUnit.SECONDS);
        assert !cold.plugin.loaded && engine.unloads == 1 && cold.settings == 0 && cold.removedHooks == 1;

        engine.waitForCompletion = false;
        Race warm = new Race();
        warm.preferences = new SharedPreferences();
        assert warm.loadPluginInternal(warm.plugin) && warm.plugin.loaded && warm.settings == 1;
        warm.restart(true);
        assert !warm.plugin.loaded && engine.loads == 2 && engine.unloads == 2 && warm.removedHooks == 1;
        assert !warm.loadPluginInternal(warm.plugin);

        Race boot = new Race();
        boot.enterSafeModeFromLauncher();
        assert boot.preferences == null && boot.launcherSafeModeOnInit && !boot.isSafeMode();
        engine.expectedSafeAtInit = true;
        boot.init(new Context());
        assert boot.isSafeMode() && !boot.launcherSafeModeOnInit && engine.starts == 0;
        boot.init(new Context());
        assert engine.starts == 0;
        engine.expectedSafeAtInit = false;
        boot.restart(false);
        assert !boot.isSafeMode() && engine.starts == 1;
        Race normal = new Race();
        normal.init(new Context());
        assert !normal.isSafeMode() && engine.starts == 2;
    }
}
'''.replace("METHODS", methods.replace("app.exteraless.plugins.xposed.XposedHooks", "XposedHooks")))
    subprocess.run(["javac", "-d", str(tmp_path), str(java)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "Race"], check=True, timeout=15)
