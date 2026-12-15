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
    ))
    java = tmp_path / "Race.java"
    java.write_text(r'''
import java.util.*;
import java.util.concurrent.*;
class Race {
    static class Plugin {
        String id = "Demo", path = "demo.plugin", loadError, loadDebug;
        boolean loaded, hasSettings, handlesAppEvent, handlesPreRequest, handlesPostRequest,
                handlesUpdate, handlesUpdates, handlesSendMessage;
    }
    static class PluginsConstants { static final String KEY_SAFE_MODE = "safe"; }
    static class PluginSinkGate { static boolean refuseFromPlugin(String method, boolean show) { return false; } }
    static class SharedPreferences {
        volatile boolean safe;
        boolean getBoolean(String name, boolean fallback) { assert name.equals("safe"); return safe; }
        SharedPreferences edit() { return this; }
        SharedPreferences putBoolean(String key, boolean value) { safe = value; return this; }
        void apply() {}
    }
    static class FileLog { static void w(String msg) { throw new AssertionError(msg); } }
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
        void ensureStarted(Object context, Callback callback) { throw new AssertionError("unexpected restart"); }
    }
    final Object safeModeTransition = new Object();
    final SharedPreferences preferences = new SharedPreferences();
    final Map<String,String> knownPaths = Map.of("Demo","demo.plugin");
    final Map<String, String> sendMessageHooks = new HashMap<>(), requestHooks = new HashMap<>(),
        requestHooksSubstring = new HashMap<>(), updateHooks = new HashMap<>(),
        updatesContainerHooks = new HashMap<>(), hookPriorities = new HashMap<>();
    final List<String> menuItems = new ArrayList<>();
    final Object appContext = new Object();
    final Plugin plugin = new Plugin();
    int settings, removedHooks;
    List<Plugin> getPluginsSnapshot() { return List.of(plugin); }
    String checkRequiredPlugins(Plugin p) { return null; }
    void unregisterPluginHooks(String id) { removedHooks++; }
    void notifyPluginSettings(String id, boolean has) { settings++; }
    void invalidateHookTargets() {}
    void rescanAndLoadEnabled() { throw new AssertionError("unexpected rescan"); }
    boolean isEngineEnabled() { return true; }
    METHODS
    public static void main(String[] args) throws Exception {
        PythonPluginsEngine engine = PythonPluginsEngine.getInstance();
        Race cold = new Race();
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
        assert warm.loadPluginInternal(warm.plugin) && warm.plugin.loaded && warm.settings == 1;
        warm.restart(true);
        assert !warm.plugin.loaded && engine.loads == 2 && engine.unloads == 2 && warm.removedHooks == 1;
        assert !warm.loadPluginInternal(warm.plugin);
    }
}
'''.replace("METHODS", methods))
    subprocess.run(["javac", "-d", str(tmp_path), str(java)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "Race"], check=True, timeout=15)
