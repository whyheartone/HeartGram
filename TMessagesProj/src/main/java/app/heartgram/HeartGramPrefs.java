package app.heartgram;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.PowerManager;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.SharedConfig;

import java.util.ArrayList;
import java.util.Map;

/**
 * Настройки HeartGram: анимации и свечение медиа. Всё выключено, пока человек сам не включит.
 */
public final class HeartGramPrefs {

    private static final String FILE = "heartgram_ui";
    private static final String WEAK_DEVICE = "weak_device_mode";
    private static volatile SharedPreferences store;
    private static volatile boolean weakDevice;

    // LiteMode consults this flag throughout drawing, including for each animated emoji.
    // Keep a strong reference to the listener so restoration from either backup format works too.
    private static final SharedPreferences.OnSharedPreferenceChangeListener DEVICE_LISTENER = (prefs, key) -> {
        if (key == null || WEAK_DEVICE.equals(key)) readDeviceMode(prefs);
    };

    private static synchronized void readDeviceMode(SharedPreferences prefs) {
        weakDevice = prefs.getBoolean(WEAK_DEVICE, false);
    }

    private HeartGramPrefs() {
    }

    public static SharedPreferences prefs() {
        SharedPreferences current = store;
        if (current != null) return current;
        synchronized (HeartGramPrefs.class) {
            if (store == null) {
                current = ApplicationLoader.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE);
                current.registerOnSharedPreferenceChangeListener(DEVICE_LISTENER);
                readDeviceMode(current);
                store = current;
            }
            return store;
        }
    }

    @android.annotation.SuppressLint("ApplySharedPref")
    public static void resetAll() {
        SharedPreferences current = prefs();
        current.edit().clear().commit();
        // Android versions before R do not notify preference listeners for clear().
        readDeviceMode(current);
    }

    public static void removeRetiredProxy() {
        SharedPreferences preferences = prefs();
        Map<String, ?> stored = preferences.getAll();
        SharedPreferences.Editor cleanup = null;
        Object registered = stored.get("wsproxy_registered");
        Object secret = stored.get("wsproxy_secret");
        for (String key : stored.keySet()) {
            if (key.startsWith("wsproxy_")) {
                if (cleanup == null) cleanup = preferences.edit();
                cleanup.remove(key);
            }
        }
        if (cleanup == null) return;
        if (registered instanceof String || secret instanceof String) {
            SharedConfig.loadProxyList();
            for (SharedConfig.ProxyInfo info : new ArrayList<>(SharedConfig.proxyList)) {
                if (!"127.0.0.1".equals(info.address)) continue;
                String fingerprint = info.address + ":" + info.port + ":" + info.secret;
                if (fingerprint.equals(registered) || secret instanceof String key
                        && key.matches("[0-9a-f]{32}") && ("dd" + key).equals(info.secret)) {
                    SharedConfig.deleteProxy(info);
                }
            }
        }
        cleanup.apply();
    }

    /** Effective gate only: never change the user's individual effect preferences. */
    public static boolean reduceHeavyEffects() {
        Context context = ApplicationLoader.applicationContext;
        if (context == null || !prefs().getBoolean("battery_saver_effects", false)) return false;
        PowerManager manager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        return manager != null && manager.isPowerSaveMode();
    }

    public static boolean weakDeviceMode() {
        if (store == null) prefs();
        return weakDevice;
    }

    public static int recordingWaveMode() {
        int value = prefs().getInt("recording_wave_mode", 1);
        return value >= 0 && value <= 2 ? value : 1;
    }

    public static int chatInputHeight() {
        int value = prefs().getInt("chat_input_height", 48);
        return value == 44 || value == 48 || value == 52 ? value : 48;
    }

    public static void setWeakDeviceMode(boolean enabled) {
        SharedPreferences current = prefs();
        current.edit().putBoolean(WEAK_DEVICE, enabled).apply();
        readDeviceMode(current);
        org.telegram.messenger.LiteMode.getValue();
    }

    public static boolean animMessages() {
        return prefs().getBoolean("anim_messages", false);
    }

    public static void setAnimMessages(boolean value) {
        prefs().edit().putBoolean("anim_messages", value).apply();
    }

    /** Номер стиля анимации появления сообщения, см. MessageAnimations.STYLES. */
    public static int animStyle() {
        return prefs().getInt("anim_style", 0);
    }

    public static void setAnimStyle(int value) {
        prefs().edit().putInt("anim_style", value).apply();
    }

    /** 0..3: медленно, обычно, быстро, очень быстро. */
    public static int animSpeed() {
        return prefs().getInt("anim_speed", 1);
    }

    public static void setAnimSpeed(int value) {
        prefs().edit().putInt("anim_speed", value).apply();
    }

    public static boolean animTyping() {
        return prefs().getBoolean("anim_typing", false);
    }

    public static void setAnimTyping(boolean value) {
        prefs().edit().putBoolean("anim_typing", value).apply();
    }

    public static boolean mediaGlow() {
        return prefs().getBoolean("media_glow", false);
    }

    public static void setMediaGlow(boolean value) {
        prefs().edit().putBoolean("media_glow", value).apply();
    }

    /** 0..3: маленькое, среднее, большое, огромное. */
    public static int glowSize() {
        return prefs().getInt("glow_size", 1);
    }

    public static void setGlowSize(int value) {
        prefs().edit().putInt("glow_size", value).apply();
    }

    /** Скрепка отдельной кнопкой над чатом при наборе текста (как в Telegram 13). По умолчанию выключена: скрепка остаётся в поле ввода. */
    public static boolean sideAttach() {
        return prefs().getBoolean("side_attach", false);
    }

    /** Вид папок: 0 как в Telegram, 1 вкладки с индикатором, 2 отдельные кнопки. */
    public static int folderStyle() {
        return Math.max(0, Math.min(2, prefs().getInt("folder_style", 0)));
    }

    public static void setFolderStyle(int value) {
        prefs().edit().putInt("folder_style", value).apply();
    }

    /** Высота кнопки папки в виде «Кнопки», dp. */
    public static int folderPillHeight() {
        return prefs().getInt("folder_pill_h", 32);
    }

    /** В режиме «только иконки» показывать название папки в заголовке. */
    public static boolean folderTitleInHeader() {
        return prefs().getBoolean("folder_title_header", false);
    }
}
