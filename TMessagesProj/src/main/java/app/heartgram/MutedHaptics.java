package app.heartgram;

import android.content.SharedPreferences;
import android.view.View;

import java.util.WeakHashMap;

import tw.nekomimi.nekogram.NekoConfig;

/** Restore only views silenced by the app setting, including detached, reusable list rows. */
public final class MutedHaptics {
    private MutedHaptics() {}

    private static final WeakHashMap<View, Boolean> muted = new WeakHashMap<>();
    private static final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        String setting = NekoConfig.disableVibration.key;
        if ((key == null || setting.equals(key)) && !prefs.getBoolean(setting, false)) restore();
    };

    static {
        NekoConfig.getPreferences().registerOnSharedPreferenceChangeListener(listener);
    }

    public static synchronized void mute(View view) {
        if (!view.isHapticFeedbackEnabled()) return;
        muted.put(view, Boolean.TRUE);
        view.setHapticFeedbackEnabled(false);
    }

    private static synchronized void restore() {
        for (View view : muted.keySet()) view.setHapticFeedbackEnabled(true);
        muted.clear();
    }
}
