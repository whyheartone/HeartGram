package app.exteraless.debug;

import java.util.LinkedHashMap;
import java.util.Map;

/** Texture updates observed by the UI, not decoded frames or display refreshes. */
final class WallpaperFrameStats {
    private static final long MS = 1_000_000L;

    private static final class Sample {
        int intervals, stalls;
        long total, longest;
    }

    private final Map<Integer, Sample> samples = new LinkedHashMap<>();
    private int lastPlayer, lastKey = -1;
    private long lastTime;

    // Called on the UI thread only during a profiling session. The report runs on a worker.
    synchronized void frame(int player, int fpsLimit, boolean scrolling, long now) {
        int key = fpsLimit * 2 + (scrolling ? 1 : 0);
        // Opening another chat, unlocking or changing scroll state starts a new interval.
        // Never keep a reference to the player, chat, video URI or texture.
        if (lastPlayer == player && lastKey == key && now > lastTime) {
            Sample sample = samples.get(key);
            if (sample == null) samples.put(key, sample = new Sample());
            long delta = now - lastTime;
            sample.intervals++;
            sample.total += delta;
            sample.longest = Math.max(sample.longest, delta);
            if (delta >= 150 * MS) sample.stalls++;
        }
        lastPlayer = player;
        lastKey = key;
        lastTime = now;
    }

    synchronized void appendTo(StringBuilder out) {
        if (samples.isEmpty()) return;
        out.append("\n== video wallpaper (TextureView update intervals) ==\n");
        for (var entry : samples.entrySet()) {
            int key = entry.getKey();
            Sample sample = entry.getValue();
            long tenths = Math.round(sample.intervals * 1e10 / sample.total);
            out.append((key & 1) == 1 ? "scroll" : "idle").append(", cap ");
            if (key / 2 == 0) out.append("source");
            else out.append(key / 2);
            out.append(": ").append(sample.intervals).append(" intervals, ")
                    .append(tenths / 10).append('.').append(tenths % 10).append(" updates/s, longest ")
                    .append(Math.round(sample.longest / 1e6)).append(" ms, gaps >=150 ms: ")
                    .append(sample.stalls).append('\n');
        }
    }
}
