package app.heartgram;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import com.radolyn.ayugram.utils.AyuGhostPreferences;

import tw.nekomimi.nekogram.NekoConfig;

/** Local suppression of automatic view/read updates, not Telegram Stealth Mode. */
public final class StoryPrivacy {

    public static final String ALWAYS_KEY = "storyPrivacyAlways";

    private StoryPrivacy() {
    }

    public static boolean isAlwaysEnabled() {
        return HeartGramPrefs.prefs().getBoolean(ALWAYS_KEY, false);
    }

    public static void setAlwaysEnabled(boolean value) {
        HeartGramPrefs.prefs().edit().putBoolean(ALWAYS_KEY, value).apply();
    }

    public static boolean isGhostEnabledFor(long dialogId) {
        return !NekoConfig.sendReadStoriesPackets.Bool()
                && !AyuGhostPreferences.getGhostModeReadExclusion(dialogId);
    }

    public static final class Session {
        private boolean oneTime;
        private boolean always;
        private final Map<Long, Set<Integer>> protectedStories = new HashMap<>();

        public void choosePrivate() {
            oneTime = true;
        }

        public void observeAlwaysSetting() {
            // Keep protecting this open viewer if the global setting is turned off mid-view.
            always |= isAlwaysEnabled();
        }

        public boolean suppresses(long dialogId, int storyId) {
            observeAlwaysSetting();
            if (oneTime || always) return true;
            Set<Integer> ids = protectedStories.get(dialogId);
            if (ids != null && ids.contains(storyId)) return true;
            if (!isGhostEnabledFor(dialogId)) return false;
            // Do not retroactively report a displayed private story when Ghost is disabled.
            protectedStories.computeIfAbsent(dialogId, ignored -> new HashSet<>()).add(storyId);
            return true;
        }

        public void reset() {
            oneTime = false;
            always = false;
            protectedStories.clear();
        }
    }
}
