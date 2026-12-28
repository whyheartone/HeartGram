package app.heartgram.settings;

import app.heartgram.HeartGramPrefs;

/** Playback preferences follow the user, not the gallery document. Zero disables a limit. */
record WallpaperPlayback(int fps, int minutes) {
    static final int[] RATES = {0, 10, 15, 20, 24, 30, 45, 60};
    static final int[] TIMERS = {0, 1, 2, 3, 5, 10, 15, 30, 60};
    static final WallpaperPlayback DEFAULT = new WallpaperPlayback(0, 0);

    WallpaperPlayback {
        fps = RATES[index(RATES, fps)];
        minutes = TIMERS[index(TIMERS, minutes)];
    }

    static int index(int[] options, int value) {
        for (int i = 0; i < options.length; i++) if (options[i] == value) return i;
        return 0;
    }

    static WallpaperPlayback saved() {
        var prefs = HeartGramPrefs.prefs();
        return new WallpaperPlayback(prefs.getInt("wallpaper_fps", 0), prefs.getInt("wallpaper_stop_minutes", 0));
    }

    void save() {
        HeartGramPrefs.prefs().edit().putInt("wallpaper_fps", fps).putInt("wallpaper_stop_minutes", minutes).apply();
    }

    /** At most one surface update per presentation-time slot. Never slow the source clock. */
    static final class FrameGate {
        private final int fps;
        private long origin, last, slot = -1;

        FrameGate(int fps) {
            this.fps = fps;
        }

        boolean render(long timeUs) {
            if (fps == 0) return true;
            if (slot < 0 || timeUs < last) {
                origin = timeUs;
                slot = -1;
            }
            last = timeUs;
            // Small tolerance for a 30 fps frame timestamped 33333 instead of 33333.333 us.
            long next = ((timeUs - origin) * fps + 500) / 1_000_000;
            if (next == slot) return false;
            slot = next;
            return true;
        }
    }
}
