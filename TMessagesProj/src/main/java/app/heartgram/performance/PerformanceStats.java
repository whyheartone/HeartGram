package app.heartgram.performance;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Bounded, content-free session data. Operations and camera events can arrive on other threads. */
final class PerformanceStats {
    static final int MAX_SCREENS = 48;
    private static final int MAX_STACKS = 40;
    private static final int MAX_ROUNDS = 30;
    private static final long MS = 1_000_000L;
    private static final String[] STAGES = {
            "delay", "input", "animation", "layout", "draw", "sync", "commands", "swap", "gpu"
    };

    static final class Times {
        // Upper bounds in microseconds. Retain the exact maximum even for very long stalls.
        private static final long[] US = {
                10, 25, 50, 100, 200, 300, 500, 750, 1000, 1500, 2000, 3000, 4000, 5000,
                6000, 7000, 8000, 9000, 10000, 11000, 12000, 13000, 14000, 15000, 16000,
                17000, 18000, 20000, 22000, 25000, 28000, 32000, 34000, 40000, 50000, 67000,
                83000, 100000, 125000, 150000, 200000, 250000, 350000, 500000, 700000, 1000000,
                1500000, 2000000, 3000000, 5000000, 10000000
        };
        private final int[] buckets = new int[US.length + 1];
        long count, total, max;

        void copyFrom(Times other) {
            count = other.count;
            total = other.total;
            max = other.max;
            System.arraycopy(other.buckets, 0, buckets, 0, buckets.length);
        }

        Times snapshot() {
            Times copy = new Times();
            copy.copyFrom(this);
            return copy;
        }

        void add(long ns) {
            if (ns < 0) return;
            count++;
            total += ns;
            max = Math.max(max, ns);
            int i = Arrays.binarySearch(US, (ns + 999) / 1000);
            buckets[i < 0 ? ~i : i]++;
        }

        long percentile(int percent) {
            long left = (count * percent + 99) / 100;
            for (int i = 0; i < US.length; i++) {
                left -= buckets[i];
                if (left <= 0) return Math.min(max, US[i] * 1000);
            }
            return max;
        }

        void append(StringBuilder out) {
            out.append(" n=").append(count);
            if (count == 0) return;
            out.append(" avg=").append(ms(total / count)).append(" p50<=").append(ms(percentile(50)))
                    .append(" p95<=").append(ms(percentile(95))).append(" p99<=").append(ms(percentile(99)))
                    .append(" max=").append(ms(max));
        }
    }

    private static final class Operation {
        final Times wall = new Times();
        long cpu, pairedWall, cpuCount, over8, over16;

        synchronized void add(long elapsed, long used) {
            wall.add(elapsed);
            if (elapsed >= 8 * MS) over8++;
            if (elapsed >= 16 * MS) over16++;
            if (used >= 0) {
                cpu += used;
                pairedWall += elapsed;
                cpuCount++;
            }
        }

        void append(StringBuilder out, String thread, Perf key) {
            // Never make a rendering thread wait for string formatting or disk I/O.
            long used, paired, samples, slow, verySlow;
            Times copy;
            synchronized (this) {
                if (wall.count == 0) return;
                copy = wall.snapshot();
                used = cpu;
                paired = pairedWall;
                samples = cpuCount;
                slow = over8;
                verySlow = over16;
            }
            out.append(thread).append(' ').append(key.name());
            copy.append(out);
            out.append(" wall=").append(ms(copy.total)).append(" cpu=").append(samples == 0 ? "n/a" : ms(used));
            if (paired > 0) out.append(" cpu/wall=").append(Math.round(100.0 * used / paired)).append('%');
            out.append(" >=8=").append(slow).append(" >=16=").append(verySlow).append('\n');
        }
    }

    private static final class Frames {
        final Times total = new Times();
        final Times[] lateStages = new Times[STAGES.length];
        long late, over50, frozen, worstAt, worstDeadline;

        Frames() {
            for (int i = 0; i < lateStages.length; i++) lateStages[i] = new Times();
        }

        void add(long at, long duration, long deadline, long[] stages) {
            // Equal frame lengths can still have different impact on a variable-refresh display.
            if (duration > total.max || (duration == total.max && deadline < worstDeadline)) {
                worstAt = at;
                worstDeadline = deadline;
            }
            total.add(duration);
            if (duration >= 50 * MS) over50++;
            if (duration >= 700 * MS) frozen++;
            if (duration > deadline) {
                late++;
                for (int i = 0; i < lateStages.length; i++) lateStages[i].add(stages[i]);
            }
        }

        void append(StringBuilder out, String screen) {
            out.append(screen);
            total.append(out);
            out.append(" late=").append(late);
            if (total.count > 0) out.append(String.format(Locale.US, " (%.1f%%)", 100.0 * late / total.count));
            out.append(" >=50=").append(over50).append(" >=700=").append(frozen)
                    .append(" worstAt=+").append(worstAt).append(" budget=").append(ms(worstDeadline)).append('\n');
            if (late == 0) return;
            out.append("  late avg/max");
            for (int i = 0; i < lateStages.length; i++) {
                Times t = lateStages[i];
                if (t.count > 0) out.append(' ').append(STAGES[i]).append('=')
                        .append(ms(t.total / t.count)).append('/').append(ms(t.max));
            }
            out.append('\n');
        }
    }

    // Keep streams separate: a pause or lens change is not a slow camera frame.
    private static final class Round {
        final String label;
        final Times input = new Times(), preview = new Times();
        long lastInput, lastPreview;
        int buffer, skipped;

        Round(String label) { this.label = label; }

        Round snapshot() {
            Round copy = new Round(label);
            copy.input.copyFrom(input);
            copy.preview.copyFrom(preview);
            copy.buffer = buffer;
            copy.skipped = skipped;
            return copy;
        }

        private static void rate(StringBuilder out, String name, Times intervals) {
            out.append("  ").append(name);
            if (intervals.total > 0) out.append(String.format(Locale.US, " fps=%.1f", 1e9 * intervals.count / intervals.total));
            intervals.append(out);
            out.append('\n');
        }

        void append(StringBuilder out) {
            out.append(label).append(" previewSide=").append(buffer).append(" skippedPreview=").append(skipped).append('\n');
            rate(out, "input", input);
            rate(out, "shown", preview);
        }
    }

    private final ArrayList<Round> rounds = new ArrayList<>();
    private final ArrayList<String> encodings = new ArrayList<>();
    private final ArrayList<String> roundReplies = new ArrayList<>();
    private int extraReplies;
    private final Times tapToStart = new Times(), frontReady = new Times(), backReady = new Times();
    private final Times tapToReady = new Times();
    private int switchTaps, switchPairs, switchDispatches, pipSwaps, interruptedSwitches, droppedTaps;
    private final java.util.ArrayDeque<String> roundEvents = new java.util.ArrayDeque<>();
    private long firstEventNs;

    synchronized void roundEvent(Perf.RoundEvent event) {
        long now = System.nanoTime();
        if (roundEvents.isEmpty()) firstEventNs = now;
        if (roundEvents.size() >= 48) roundEvents.removeFirst();
        roundEvents.addLast((now - firstEventNs) / 1_000_000L + "ms " + event);
    }

    private Round round;
    private int extraRounds, extraEncodings;

    synchronized void roundStart(boolean front, boolean cameraX, int width, int height, int crop, int output, int targetFps) {
        if (rounds.size() >= MAX_ROUNDS) {
            extraRounds++;
            round = null;
            return;
        }
        round = new Round((front ? "front " : "back ") + (cameraX ? "CameraX" : "Camera2")
                + " source=" + width + "x" + height + " crop=" + crop + " fileSide=" + output + " targetFps=" + targetFps);
        rounds.add(round);
    }

    synchronized void roundEnd() { round = null; }

    synchronized void roundInput(long timestamp) {
        if (round == null || timestamp <= round.lastInput) return;
        if (round.lastInput > 0) round.input.add(timestamp - round.lastInput);
        round.lastInput = timestamp;
    }

    synchronized void roundPreview(long timestamp, int size) {
        if (round == null || timestamp <= round.lastPreview) return;
        if (round.lastPreview > 0) round.preview.add(timestamp - round.lastPreview);
        round.lastPreview = timestamp;
        round.buffer = size;
    }

    synchronized void roundSkipped() {
        if (round != null) round.skipped++;
    }

    synchronized void roundSwitchEvent(Perf.SwitchEvent event) {
        switch (event) {
            case TAP: switchTaps++; break;
            case PAIR: switchPairs++; break;
            case DISPATCH: switchDispatches++; break;
            case PIP: pipSwaps++; break;
            case INTERRUPTED: interruptedSwitches++; break;
            case DROPPED: droppedTaps++; break;
        }
    }

    // Asynchronous intervals are not time spent blocking the main thread.
    synchronized void roundSwitch(boolean front, long waitMs, long readyMs) {
        tapToStart.add(waitMs * MS);
        tapToReady.add((waitMs + readyMs) * MS);
        (front ? frontReady : backReady).add(readyMs * MS);
    }

    private void appendSwitches(StringBuilder out) {
        Times waiting, front, back, total;
        synchronized (this) {
            if (tapToStart.count == 0 && switchTaps == 0 && switchDispatches == 0 && pipSwaps == 0
                    && interruptedSwitches == 0 && droppedTaps == 0) return;
            // Report observed counts independently. A capture can start/end mid-switch.
            out.append("\n[round video camera switches, ms] Events during capture.\n")
                    .append("  taps=").append(switchTaps).append(" cancelledPairs=").append(switchPairs)
                    .append(" dispatched=").append(switchDispatches).append(" completed=").append(tapToStart.count)
                    .append(" interrupted=").append(interruptedSwitches).append(" droppedQueued=").append(droppedTaps)
                    .append(" pipSwaps=").append(pipSwaps).append('\n');
            if (tapToStart.count == 0) return;
            waiting = tapToStart.snapshot();
            total = tapToReady.snapshot();
            front = frontReady.snapshot();
            back = backReady.snapshot();
        }
        out.append("  Completed timings only. Ready = session and first frame.\n");
        waiting.append(out.append("  tapToStart"));
        total.append(out.append("\n  tapToReady"));
        front.append(out.append("\n  startToFrontReady"));
        back.append(out.append("\n  startToBackReady"));
        out.append('\n');
    }

    // One encoder segment can cover several lenses. The timestamps span n-1 intervals.
    void roundEncoded(int width, int height, int targetFps, int targetBitrate,
                      int frames, long bytes, long spanUs, long maxGapUs) {
        StringBuilder row = new StringBuilder(128);
        row.append(width).append('x').append(height).append(" targetFps=").append(targetFps)
                .append(" targetKbps=").append(targetBitrate / 1000).append(" frames=").append(frames);
        if (frames > 1 && spanUs > 0) {
            double fps = (frames - 1) * 1_000_000.0 / spanUs;
            row.append(String.format(Locale.US, " fps=%.1f", fps))
                    .append(" approxKbps=").append(Math.round(bytes * 8.0 * fps / frames / 1000))
                    .append(" maxGapMs=").append(ms(maxGapUs * 1000));
        }
        synchronized (this) {
            if (encodings.size() < MAX_ROUNDS) encodings.add(row.toString());
            else extraEncodings++;
        }
    }

    synchronized void roundReply(long bytes, long durationMs, int width, int height, boolean round) {
        if (roundReplies.size() >= MAX_ROUNDS) {
            extraReplies++;
            return;
        }
        roundReplies.add(width + "x" + height + " durationMs=" + durationMs
                + " bytes=" + bytes + " serverRound=" + round);
    }

    private final Thread main = Thread.currentThread();
    private final Operation[] operations = new Operation[Perf.values().length * 2];
    private final Frames all = new Frames();
    private final Times budgets = new Times();
    private final HashMap<String, Frames> screens = new HashMap<>();
    private final HashMap<String, Integer> stacks = new HashMap<>();
    final long[] stages = new long[STAGES.length];
    volatile int generation;
    long droppedReports, firstDraws, unavailable, estimated, overflow;
    long rejectedDeadlines, maxRejectedDeadline, repeatedVsync;
    private int stackOverflow;

    PerformanceStats() {
        for (int i = 0; i < operations.length; i++) operations[i] = new Operation();
    }

    void operation(Perf op, long elapsed, long cpu) {
        if (elapsed < 0) return;
        int offset = Thread.currentThread() == main ? 0 : operations.length / 2;
        operations[offset + op.ordinal()].add(elapsed, cpu);
    }

    void frame(String screen, long at, long duration, long deadline) {
        if (duration <= 0 || deadline <= 0) {
            unavailable++;
            return;
        }
        budgets.add(deadline);
        all.add(at, duration, deadline, stages);
        Frames bucket = screens.get(screen);
        if (bucket == null) {
            if (screens.size() >= MAX_SCREENS) {
                overflow++;
                return;
            }
            screens.put(screen, bucket = new Frames());
        }
        bucket.add(at, duration, deadline, stages);
    }

    static boolean appCode(String name) {
        return name.startsWith("org.telegram.") || name.startsWith("app.heartgram.")
                || name.startsWith("app.exteraless.") || name.startsWith("tw.nekomimi.")
                || name.startsWith("com.exteragram.") || name.startsWith("com.radolyn.");
    }

    void stall(String screen, StackTraceElement[] trace) {
        StringBuilder key = new StringBuilder(screen);
        int included = 0;
        for (StackTraceElement frame : trace) {
            String name = frame.getClassName();
            if (!appCode(name) && !(included == 0 &&
                    (name.startsWith("android.") || name.startsWith("java.") || name.startsWith("dalvik.")))) continue;
            // Do not stringify dispatch targets, thread names, exception messages or filenames.
            String method = frame.getMethodName();
            if (name.length() > 160 || method.length() > 120) continue;
            key.append(" <- ").append(name).append('.').append(method);
            if (++included == 5) break;
        }
        if (included == 0) return;
        String id = key.toString();
        Integer seen = stacks.get(id);
        if (seen != null) stacks.put(id, seen + 1);
        else if (stacks.size() < MAX_STACKS) stacks.put(id, 1);
        else stackOverflow++;
    }

    private static String ms(long ns) {
        long hundredths = ns / 10000 + (ns % 10000 >= 5000 ? 1 : 0);
        long fraction = hundredths % 100;
        return (hundredths / 100) + (fraction < 10 ? ".0" : ".") + fraction;
    }

    void appendTo(StringBuilder out) {
        out.append("\n[window frames, ms] First draws excluded=").append(firstDraws)
                .append(" missedReports=").append(droppedReports).append(" unavailable=").append(unavailable)
                .append(" overflowFrames=").append(overflow).append('\n');
        out.append("deadline (estimated=").append(estimated).append(')');
        budgets.append(out);
        out.append("\nrejectedDeadlines=").append(rejectedDeadlines)
                .append(" maxRejectedMs=").append(ms(maxRejectedDeadline))
                .append(" repeatedVsync=").append(repeatedVsync);
        if (estimated > 0) out.append("\nEstimated budgets use the display refresh period. Late counts are approximate.");
        out.append("\nStages can overlap. worstAt is elapsed foreground time.\n");
        all.append(out, "ALL");
        ArrayList<Map.Entry<String, Frames>> rows = new ArrayList<>(screens.entrySet());
        rows.sort((a, b) -> Long.compare(b.getValue().late, a.getValue().late));
        for (Map.Entry<String, Frames> row : rows) row.getValue().append(out, row.getKey());

        out.append("\n[operations, ms] Inclusive, nested. CPU is measured on the calling thread.\n");
        for (Perf key : Perf.values()) {
            operations[key.ordinal()].append(out, "main", key);
            operations[key.ordinal() + operations.length / 2].append(out, "worker", key);
        }
        ArrayList<Round> completed;
        int extra;
        synchronized (this) {
            completed = new ArrayList<>(rounds);
            // Only the last stream can still receive callbacks while saving a checkpoint.
            if (round != null) completed.set(completed.size() - 1, round.snapshot());
            extra = extraRounds;
        }
        if (!completed.isEmpty()) {
            out.append("\n[round video frame intervals, ms] extraStreams=").append(extra).append('\n');
            for (Round segment : completed) segment.append(out);
        }
        appendSwitches(out);
        synchronized (this) {
            if (!roundEvents.isEmpty()) {
                out.append("\n[round recording events, relative to first event]\n");
                for (String line : roundEvents) out.append("  ").append(line).append('\n');
            }
        }
        synchronized (this) {
            if (!encodings.isEmpty()) {
                out.append("\n[round video encoder output per segment] extraSegments=").append(extraEncodings).append('\n');
                for (String line : encodings) out.append(line).append('\n');
            }
            if (!roundReplies.isEmpty()) {
                out.append("\n[round video send replies] extraReplies=").append(extraReplies).append('\n');
                for (String line : roundReplies) out.append(line).append('\n');
            }
        }

        out.append("\n[main thread samples during delayed probes] overflow=").append(stackOverflow).append('\n');
        ArrayList<Map.Entry<String, Integer>> top = new ArrayList<>(stacks.entrySet());
        top.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        for (Map.Entry<String, Integer> entry : top) out.append(entry.getValue()).append("x ").append(entry.getKey()).append('\n');
    }
}
