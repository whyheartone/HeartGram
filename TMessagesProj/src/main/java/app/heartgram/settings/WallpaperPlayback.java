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

    /** Limit presentation, never the source clock. Carry fractional frame time across samples. */
    static final class FrameGate {
        private static final long FRAME = 1_000_000L;
        private final int fps;
        private long last = Long.MIN_VALUE;
        private long credit;

        FrameGate(int fps) {
            this.fps = fps;
        }

        boolean render(long timeUs) {
            if (fps == 0) return true;
            if (last == Long.MIN_VALUE || timeUs < last) {
                last = timeUs;
                credit = 0;
                return true;
            }
            if (timeUs == last) return false;
            long elapsed = timeUs - last;
            last = timeUs;
            // Gallery clips often alternate 16 and 17 ms at 60 fps. Allow up to
            // 1 ms early, but charge it to the next frame so the cap cannot drift.
            long tolerance = 1000L * fps;
            // Start a new cadence after a gap instead of banking missed frames.
            if (elapsed >= (2 * FRAME + fps - 1) / fps) {
                credit = 0;
                return true;
            }
            credit += elapsed * fps;
            if (credit < FRAME - tolerance) return false;
            credit = Math.min(credit - FRAME, FRAME - tolerance - 1);
            return true;
        }
    }
}
