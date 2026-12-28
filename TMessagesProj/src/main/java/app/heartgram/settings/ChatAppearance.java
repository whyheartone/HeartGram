package app.heartgram.settings;

import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.NotificationCenter;

import app.heartgram.HeartGramPrefs;
import app.heartgram.settings.MessagePalette.Bubble;

/** Shared by the renderer, local editor and both backup formats. No preferences lookup per frame. */
public final class ChatAppearance {
    private ChatAppearance() {}

    private static volatile MessagePalette current;
    private static SharedPreferences observed;
    private static boolean refreshPending;
    private static final Runnable REFRESH = () -> {
        synchronized (ChatAppearance.class) {
            refreshPending = false;
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.chatAppearanceChanged);
    };
    private static final SharedPreferences.OnSharedPreferenceChangeListener LISTENER = (prefs, key) -> {
        if (key == null || key.startsWith("bubble_") || key.startsWith("wallpaper_")) {
            synchronized (ChatAppearance.class) {
                current = null;
                // An editor commit or a backup restore sends one callback per changed key.
                if (!refreshPending) {
                    refreshPending = true;
                    AndroidUtilities.runOnUIThread(REFRESH);
                }
            }
        }
    };

    public static MessagePalette get() {
        MessagePalette value = current;
        return value != null ? value : load();
    }

    private static synchronized MessagePalette load() {
        if (current != null) return current;
        if (ApplicationLoader.applicationContext == null) return MessagePalette.DEFAULT;
        if (observed == null) {
            observed = HeartGramPrefs.prefs();
            observed.registerOnSharedPreferenceChangeListener(LISTENER);
        }
        SharedPreferences p = observed;
        // Old backups and installations used the incoming flags for both sides.
        boolean enabled = p.getBoolean("bubble_enabled", false);
        boolean other = p.getBoolean("bubble_other_themes", false);
        return current = new MessagePalette(enabled, other,
                p.getBoolean("bubble_out_enabled", enabled), p.getBoolean("bubble_out_other_themes", other),
                read(p, "bubble_in_"), read(p, "bubble_out_"),
                p.getInt("wallpaper_dim", 0), p.getInt("wallpaper_tint", 0), p.getBoolean("wallpaper_blur", false));
    }

    private static Bubble read(SharedPreferences p, String prefix) {
        Bubble base = MessagePalette.DEFAULT_BUBBLE;
        return new Bubble(p.getInt(prefix + "color", 0), p.getInt(prefix + "opacity", base.opacity()),
                p.getInt(prefix + "dim", base.dim()), p.getInt(prefix + "text", base.text()));
    }

    public static synchronized void save(MessagePalette value) {
        SharedPreferences.Editor e = HeartGramPrefs.prefs().edit();
        write(e, "bubble_in_", value.incoming());
        write(e, "bubble_out_", value.outgoing());
        e.putBoolean("bubble_enabled", value.incomingEnabled()).putBoolean("bubble_other_themes", value.incomingOtherThemes())
                .putBoolean("bubble_out_enabled", value.outgoingEnabled()).putBoolean("bubble_out_other_themes", value.outgoingOtherThemes())
                .putInt("wallpaper_dim", value.wallpaperDim()).putInt("wallpaper_tint", value.wallpaperTint())
                .putBoolean("wallpaper_blur", value.wallpaperBlur()).apply();
        // If the renderer has not started yet, load() will subscribe on first use.
        if (observed != null) current = value;
    }

    private static void write(SharedPreferences.Editor editor, String prefix, Bubble value) {
        editor.putInt(prefix + "color", value.color()).putInt(prefix + "opacity", value.opacity())
                .putInt(prefix + "dim", value.dim()).putInt(prefix + "text", value.text());
    }
}
