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
        private long presented;
        private long credit;

        FrameGate(int fps) {
            this.fps = fps;
        }

        boolean render(long timeUs) {
            if (fps == 0) return true;
            // Restart the cadence on a loop/seek or large gap. Never bank missed frames.
            if (last == Long.MIN_VALUE || timeUs < last || timeUs - last >= (2 * FRAME + fps - 1) / fps) {
                last = presented = timeUs;
                credit = 0;
                return true;
            }
            if (timeUs == last) return false;
            long elapsed = timeUs - last;
            last = timeUs;
            // A recording can jitter +/-2 ms around each nominal timestamp. Charge
            // early presentation to the next frame instead of alternating 2/4 ticks at 60 -> 20.
            long tolerance = Math.min(4000L * fps, FRAME / 4);
            credit += elapsed * fps;
            // After a late buffer, avoid presenting a second frame back to back.
            if (credit < FRAME - tolerance || (timeUs - presented) * fps < FRAME / 2) return false;
            presented = timeUs;
            // A buffer held back by the spacing guard may already have crossed
            // the next deadline. Preserve that small overshoot (e.g. 90 -> 60).
            credit = Math.min(credit - FRAME, FRAME + tolerance);
            return true;
        }
    }
}
