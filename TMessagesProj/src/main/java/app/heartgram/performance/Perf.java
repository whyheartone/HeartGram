package app.heartgram.performance;

import android.os.Debug;

/** Fixed labels only. No chat data or arbitrary tags can enter a timing. */
public enum Perf {
    DIALOG_SORT, DIALOG_LAYOUT, CHAT_DRAW, MESSAGE_LAYOUT, INLINE_VALUES, SHEET_FONTS,
    SEASONAL_HEADER, SEASONAL_WALLPAPER, GLOW_READBACK, GLOW_NATIVE, GLOW_JAVA,
    ROUND_GL, ROUND_PREVIEW_SWAP, ROUND_ENCODER_SWAP, ROUND_CODEC_LATENCY;

    // Published only while the user is recording and an activity is resumed.
    static volatile PerformanceStats active;
    private static final ThreadLocal<Sample> spare = new ThreadLocal<>();

    public static void roundStart(boolean front, boolean cameraX, int width, int height,
                                  int crop, int output, int targetFps) {
        PerformanceStats stats = active;
        if (stats != null) stats.roundStart(front, cameraX, width, height, crop, output, targetFps);
    }

    public static void roundEnd() {
        PerformanceStats stats = active;
        if (stats != null) stats.roundEnd();
    }

    public static void roundInput(long timestamp) {
        PerformanceStats stats = active;
        if (stats != null) stats.roundInput(timestamp);
    }

    public static void roundPreview(long timestamp, int size) {
        PerformanceStats stats = active;
        if (stats != null) stats.roundPreview(timestamp, size);
    }

    public static void roundSkipped() {
        PerformanceStats stats = active;
        if (stats != null) stats.roundSkipped();
    }

    public enum RoundEvent { PICK_FRONT, PICK_BACK, RETURN_TO_1X, RETRY_CAMERA, STANDBY_LOSS, CAMERA_LOSS, INTERRUPTED, ERROR, STOP, HIDDEN, PREVIEW, LIMIT }

    public static void roundEvent(RoundEvent event) {
        PerformanceStats stats = active;
        if (stats != null) stats.roundEvent(event);
    }

    public enum SwitchEvent { TAP, PAIR, DISPATCH, PIP, INTERRUPTED, DROPPED }

    public static void roundSwitchEvent(SwitchEvent event) {
        PerformanceStats stats = active;
        if (stats != null) stats.roundSwitchEvent(event);
    }

    public static void roundSwitch(boolean front, long waitMs, long readyMs) {
        PerformanceStats stats = active;
        if (stats != null && waitMs >= 0 && readyMs >= 0) stats.roundSwitch(front, waitMs, readyMs);
    }

    public static void roundEncoded(int width, int height, int targetFps, int targetBitrate,
                                    int frames, long bytes, long spanUs, long maxGapUs) {
        PerformanceStats stats = active;
        if (stats != null && frames > 0) {
            stats.roundEncoded(width, height, targetFps, targetBitrate, frames, bytes, spanUs, maxGapUs);
        }
    }

    public static boolean trackingRoundReplies() {
        return active != null;
    }

    public static void roundReply(long bytes, long durationMs, int width, int height, boolean round) {
        PerformanceStats stats = active;
        if (stats != null) stats.roundReply(bytes, durationMs, width, height, round);
    }

    public void recordWall(long nanos) {
        PerformanceStats stats = active;
        if (stats != null) stats.operation(this, nanos, -1);
    }

    public Sample start() {
        PerformanceStats stats = active;
        if (stats == null) return null;
        // Reuse scopes at the thread's current nesting depth, even when drawing many cells.
        Sample sample = spare.get();
        if (sample == null) sample = new Sample();
        else spare.set(sample.next);
        sample.stats = stats;
        sample.operation = this;
        sample.generation = stats.generation;
        sample.wall = System.nanoTime();
        sample.cpu = Debug.threadCpuTimeNanos();
        return sample;
    }

    /** try-with-resources skips null when disabled and pairs nested timings on every exit. */
    public static final class Sample implements AutoCloseable {
        private PerformanceStats stats;
        private Perf operation;
        private Sample next;
        private int generation;
        private long wall, cpu;

        private Sample() {}

        @Override
        public void close() {
            if (stats == null) return;
            long end = Debug.threadCpuTimeNanos();
            long elapsed = System.nanoTime() - wall;
            if (active == stats && generation == stats.generation) {
                stats.operation(operation, elapsed, cpu < 0 || end < cpu ? -1 : end - cpu);
            }
            stats = null;
            next = spare.get();
            spare.set(this);
        }
    }
}
