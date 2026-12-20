package app.heartgram.search;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.UserConfig;

import app.heartgram.HeartGramPrefs;

/** Personal folder IDs never live in the exported settings file. */
public final class FolderPreviewSettings {
    private FolderPreviewSettings() {}

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("heartgram_folder_preview", Context.MODE_PRIVATE);
    }

    public static boolean enabled() {
        return HeartGramPrefs.prefs().getBoolean("folder_rich_previews", false);
    }

    public static boolean isDetailed(int account, int filterId) {
        long userId = UserConfig.getInstance(account).getClientUserId();
        return userId != 0 && enabled() && prefs().getBoolean(FolderPreview.key(userId, filterId), false);
    }

    public static void toggle(int account, int filterId) {
        long userId = UserConfig.getInstance(account).getClientUserId();
        if (userId == 0 || !enabled()) return;
        String key = FolderPreview.key(userId, filterId);
        prefs().edit().putBoolean(key, !prefs().getBoolean(key, false)).apply();
    }
}
