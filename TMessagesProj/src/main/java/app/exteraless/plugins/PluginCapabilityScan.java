package app.exteraless.plugins;

import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Что плагин может делать по его исходнику — и хранение этого разбора.
 *
 * Разбор делает Python-сторона ({@code extera_utils/capability_scan.py}): AST
 * и поиск по тексту, без запуска кода. Здесь только вызов, разбор JSON и
 * запись рядом с разрешениями.
 *
 * Хранить обязательно: разбор нужен не только в момент установки, но и потом
 * на экране разрешений — там человек спрашивает «почему приложение решило, что
 * плагину нужна сеть», и ответ должен быть под рукой, а не после переустановки.
 * Перечитывать файл заново каждый раз нельзя: это чтение с диска и запуск
 * Python на открытии экрана.
 */
public final class PluginCapabilityScan {

    private static final String PREFIX = "plugin_scan_";
    private static final String ANALYZER_VERSION_KEY = "plugin_analyzer_version";
    private static final String BUNDLED_ANALYZER_VERSION = "1.1.0";
    private static final String ANALYZER_UPDATE_URL = "https://raw.githubusercontent.com/whyheartone/HeartGram/main/TMessagesProj/src/main/python/extera_utils/capability_scan.py";

    /** Ключ разбора, который не является разрешением: код плагина нечитаем. */
    public static final String KEY_OBFUSCATION = "obfuscation";
    public static final String KEY_DEX = "dex";

    private PluginCapabilityScan() {
    }

    public static String getAnalyzerVersionLabel() {
        SharedPreferences prefs = PluginsController.getInstance().getPreferences();
        String custom = prefs != null ? prefs.getString(ANALYZER_VERSION_KEY, null) : null;
        return TextUtils.isEmpty(custom) ? BUNDLED_ANALYZER_VERSION : custom;
    }

    public static File getExternalAnalyzerFile() {
        if (org.telegram.messenger.ApplicationLoader.applicationContext == null) {
            return null;
        }
        return new File(new File(org.telegram.messenger.ApplicationLoader.applicationContext.getFilesDir(), "plugins_analyzer"), "capability_scan.py");
    }

    /** Downloads latest capability_scan.py independently from app releases. */
    public static void checkAnalyzerUpdateAsync(org.telegram.messenger.Utilities.Callback<Boolean> callback) {
        org.telegram.messenger.Utilities.globalQueue.postRunnable(() -> {
            boolean updated = false;
            try {
                File target = getExternalAnalyzerFile();
                if (target != null) {
                    okhttp3.Request req = new okhttp3.Request.Builder().url(ANALYZER_UPDATE_URL).build();
                    try (okhttp3.Response resp = com.exteragram.messenger.utils.network.ExteraHttpClient.INSTANCE.getClient().newCall(req).execute()) {
                        if (resp.isSuccessful() && resp.body() != null) {
                            String body = resp.body().string();
                            if (body.contains("def scan_json(") && body.contains("_MARKERS")) {
                                File parent = target.getParentFile();
                                if (parent != null && !parent.exists()) {
                                    parent.mkdirs();
                                }
                                String old = target.isFile() ? readText(target) : null;
                                if (!body.equals(old)) {
                                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(target)) {
                                        out.write(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                                    }
                                    updated = true;
                                }
                                SharedPreferences prefs = PluginsController.getInstance().getPreferences();
                                if (prefs != null) {
                                    prefs.edit().putString(ANALYZER_VERSION_KEY, BUNDLED_ANALYZER_VERSION + "+ota").apply();
                                }
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                FileLog.e("PluginCapabilityScan: analyzer update failed", t);
            }
            final boolean result = updated;
            if (callback != null) {
                org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> callback.run(result));
            }
        });
    }

    private static String readText(File file) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
            byte[] buf = new byte[(int) Math.min(file.length(), 1024 * 1024)];
            int read = in.read(buf);
            return read > 0 ? new String(buf, 0, read, java.nio.charset.StandardCharsets.UTF_8) : "";
        } catch (Throwable ignore) {
            return "";
        }
    }

    /** Статический разбор исходника; пустая карта, если движок молчит. */
    public static Map<String, List<String>> scan(File file) {
        return scanResult(file).capabilities();
    }

    public record ScanResult(Map<String, List<String>> capabilities, boolean completed) {}

    public static ScanResult scanResult(File file) {
        if (file == null) return new ScanResult(new LinkedHashMap<>(), false);
        try {
            String json = PythonPluginsEngine.getInstance()
                    .scanCapabilitiesJson(file.getAbsolutePath());
            return parse(json);
        } catch (Throwable t) {
            FileLog.e("PluginCapabilityScan: scan failed", t);
            return new ScanResult(new LinkedHashMap<>(), false);
        }
    }

    private static ScanResult parse(String json) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        if (TextUtils.isEmpty(json)) {
            return new ScanResult(result, false);
        }
        try {
            JSONObject parsed = new JSONObject(json);
            if (parsed.has("error")) return new ScanResult(result, false);
            for (Iterator<String> keys = parsed.keys(); keys.hasNext(); ) {
                String key = keys.next();
                if (!PluginPermissions.isKnown(key) && !KEY_OBFUSCATION.equals(key) && !KEY_DEX.equals(key)) {
                    continue;  // "error" и всё незнакомое
                }
                JSONArray array = parsed.optJSONArray(key);
                List<String> evidence = new ArrayList<>();
                for (int i = 0; array != null && i < array.length(); i++) {
                    String item = JsonUtils.optStringOrNull(array, i);
                    if (item != null && !evidence.contains(item)) {
                        evidence.add(item);
                    }
                }
                result.put(key, evidence);
            }
            return new ScanResult(result, true);
        } catch (Throwable t) {
            FileLog.e("PluginCapabilityScan: bad json", t);
            return new ScanResult(new LinkedHashMap<>(), false);
        }
    }

    public static void store(String pluginId, Map<String, List<String>> capabilities) {
        if (TextUtils.isEmpty(pluginId) || capabilities == null) {
            return;
        }
        SharedPreferences prefs = PluginsController.getInstance().getPreferences();
        if (prefs == null) {
            return;
        }
        try {
            JSONObject object = new JSONObject();
            for (Map.Entry<String, List<String>> entry : capabilities.entrySet()) {
                object.put(entry.getKey(), new JSONArray(entry.getValue()));
            }
            prefs.edit().putString(PREFIX + pluginId, object.toString()).apply();
        } catch (Throwable t) {
            FileLog.e("PluginCapabilityScan: store failed", t);
        }
    }

    /** Что нашлось при установке; пустая карта для плагинов, поставленных раньше. */
    public static Map<String, List<String>> load(String pluginId) {
        if (TextUtils.isEmpty(pluginId)) {
            return new LinkedHashMap<>();
        }
        SharedPreferences prefs = PluginsController.getInstance().getPreferences();
        if (prefs == null) {
            return new LinkedHashMap<>();
        }
        return parse(prefs.getString(PREFIX + pluginId, null)).capabilities();
    }

    /**
     * Разобрать плагин, если разбора ещё нет.
     *
     * Плагины, поставленные до появления разбора (и все, что стояли раньше
     * этой версии), записи не имеют — и раскрывать на экране разрешений было
     * бы нечего. Разбор идёт на фоновом потоке: это чтение файла и Python.
     *
     * @param onReady выполнится на UI-потоке, только если что-то нашлось.
     */
    public static void ensureScanned(Plugin plugin, Runnable onReady) {
        if (plugin == null || TextUtils.isEmpty(plugin.id) || TextUtils.isEmpty(plugin.path)) {
            return;
        }
        SharedPreferences prefs = PluginsController.getInstance().getPreferences();
        if (prefs != null && prefs.contains(PREFIX + plugin.id)) {
            return;
        }
        final String id = plugin.id;
        final File file = new File(plugin.path);
        org.telegram.messenger.Utilities.globalQueue.postRunnable(() -> {
            Map<String, List<String>> capabilities = scan(file);
            store(id, capabilities);
            if (!capabilities.isEmpty() && onReady != null) {
                org.telegram.messenger.AndroidUtilities.runOnUIThread(onReady);
            }
        });
    }

    /** Улики нечитаемости кода; пустой список, если разбор ничего не нашёл. */
    public static List<String> obfuscationEvidence(Map<String, List<String>> capabilities) {
        return evidenceOf(capabilities, KEY_OBFUSCATION);
    }

    public static boolean isObfuscated(Map<String, List<String>> capabilities) {
        return !obfuscationEvidence(capabilities).isEmpty();
    }

    public static final class DexInfo {
        public long size;
        public boolean loaded;
        public final List<String> classes = new ArrayList<>();
        public int moreClasses;
    }

    public static DexInfo dexInfo(Map<String, List<String>> capabilities) {
        List<String> items = evidenceOf(capabilities, KEY_DEX);
        if (items.isEmpty()) {
            return null;
        }
        DexInfo info = new DexInfo();
        for (String item : items) {
            int colon = item.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String key = item.substring(0, colon);
            String value = item.substring(colon + 1);
            try {
                switch (key) {
                    case "size":
                        info.size = Long.parseLong(value);
                        break;
                    case "loaded":
                        info.loaded = "yes".equals(value);
                        break;
                    case "class":
                        info.classes.add(value);
                        break;
                    case "more":
                        info.moreClasses = Integer.parseInt(value);
                        break;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return info;
    }

    /** Улики одного разрешения; пустой список, если разбора нет. */
    public static List<String> evidenceOf(Map<String, List<String>> capabilities, String permission) {
        List<String> evidence = capabilities == null ? null : capabilities.get(permission);
        return evidence == null ? new ArrayList<>() : evidence;
    }

    public static void clear(String pluginId) {
        if (TextUtils.isEmpty(pluginId)) {
            return;
        }
        SharedPreferences prefs = PluginsController.getInstance().getPreferences();
        if (prefs != null) {
            prefs.edit().remove(PREFIX + pluginId).apply();
        }
    }

    /** Разрешения из разбора в порядке экрана плагина. */
    public static List<String> ordered(Map<String, List<String>> capabilities) {
        List<String> out = new ArrayList<>();
        if (capabilities == null) {
            return out;
        }
        for (String permission : PluginPermissions.REQUESTABLE) {
            if (capabilities.containsKey(permission)) {
                out.add(permission);
            }
        }
        return out;
    }
}
