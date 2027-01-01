package app.heartgram.performance;

import android.app.Activity;
import android.app.Application;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.view.FrameMetrics;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.BuildVars;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.function.Consumer;

/** Opt-in, foreground-only diagnostics for ordinary builds. Entry points run on the main thread. */
final class PerformanceSession implements Application.ActivityLifecycleCallbacks {
    private static final long LIMIT_MS = 10 * 60_000L;
    private static final long SAVE_MS = 60_000L;
    private static final String PREFIX = "HeartGram-performance-";
    private static PerformanceSession current;
    private static boolean saving;

    static boolean running() { return current != null; }
    static boolean saving() { return saving; }
    static long seconds() { return current == null ? 0 : current.elapsed() / 1000; }

    static void start(Activity activity) {
        if (current != null || saving) return;
        current = new PerformanceSession(activity);
    }

    static void stop(Consumer<File> ready) {
        PerformanceSession session = current;
        if (session == null) {
            // The time limit may have expired while the stop dialog was visible.
            if (ready != null) ready.accept(saving ? null : lastReport());
            return;
        }
        current = null;
        saving = true;
        session.app.unregisterActivityLifecycleCallbacks(session);
        for (Activity activity : new ArrayList<>(session.windows.keySet())) {
            session.onActivityPaused(activity);
        }
        session.ui.removeCallbacksAndMessages(null);
        session.worker.post(() -> {
            File result = session.save(true);
            session.thread.quitSafely();
            session.ui.post(() -> {
                saving = false;
                if (ready != null) ready.accept(result);
            });
        });
    }

    private static File directory() {
        return new File(ApplicationLoader.applicationContext.getCacheDir(), "performance");
    }

    // Only report files from this feature. A new URI prevents an old share from exposing later runs.
    private static File[] reports() {
        File[] files = directory().listFiles((dir, name) -> name.startsWith(PREFIX) && name.endsWith(".txt"));
        return files == null ? new File[0] : files;
    }

    static File lastReport() {
        File last = null;
        for (File f : reports()) {
            if (f.length() > 0 && (last == null || last.lastModified() < f.lastModified())) last = f;
        }
        return last;
    }

    static void deleteReports() {
        if (current == null && !saving) {
            for (File f : reports()) new AtomicFile(f).delete();
        }
    }

    private final Application app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Thread main = Looper.getMainLooper().getThread();
    private final HandlerThread thread = new HandlerThread("HeartGramPerformance");
    private final Handler worker;
    private final PerformanceStats stats = new PerformanceStats();
    private final HashMap<Activity, TrackedWindow> windows = new HashMap<>();
    private final File report = new File(directory(), PREFIX + System.currentTimeMillis() + ".txt");
    private final Runnable timeout = this::stopIfCurrent;
    private final Runnable checkpoint = this::checkpoint;
    private final Runnable probe = this::probe;
    private final Runnable inspect = this::inspect;
    private final Runnable acknowledge = () -> waiting = false;
    private volatile String screen = "Activity";
    private volatile boolean waiting;
    private long foreground, resumedAt, cpuStart, cpuMs;
    private volatile int missingWindows;
    private int probes, samples;
    private int thermalStart = -1, thermalPeak = -1, thermalLast = -1;

    private PerformanceSession(Activity activity) {
        app = activity.getApplication();
        thread.start();
        worker = new Handler(thread.getLooper());
        app.registerActivityLifecycleCallbacks(this);
        onActivityResumed(activity);
    }

    private synchronized long elapsed() {
        return foreground + (resumedAt == 0 ? 0 : SystemClock.uptimeMillis() - resumedAt);
    }

    private synchronized long cpuTime() {
        return cpuMs + (resumedAt == 0 ? 0 : Process.getElapsedCpuTime() - cpuStart);
    }

    private void stopIfCurrent() {
        if (current == this) stop(null);
    }

    @Override public void onActivityResumed(Activity activity) {
        if (windows.containsKey(activity)) return;
        TrackedWindow window = new TrackedWindow(activity);
        windows.put(activity, window);
        if (windows.size() != 1) return;
        synchronized (this) {
            resumedAt = SystemClock.uptimeMillis();
            cpuStart = Process.getElapsedCpuTime();
        }
        stats.generation++;
        Perf.active = stats;
        ui.removeCallbacks(timeout);
        ui.postDelayed(timeout, Math.max(0, LIMIT_MS - foreground));
        worker.post(() -> {
            worker.removeCallbacks(probe);
            worker.removeCallbacks(inspect);
            worker.removeCallbacks(checkpoint);
            if (Perf.active != stats) return;
            worker.postDelayed(checkpoint, SAVE_MS);
            worker.postDelayed(probe, 200);
        });
    }

    @Override public void onActivityPaused(Activity activity) {
        TrackedWindow window = windows.remove(activity);
        if (window == null) return;
        window.detach();
        if (!windows.isEmpty()) return;
        Perf.active = null;
        stats.roundEnd();
        synchronized (this) {
            foreground = elapsed();
            cpuMs = cpuTime();
            resumedAt = 0;
        }
        ui.removeCallbacks(acknowledge);
        ui.removeCallbacks(timeout);
        waiting = false;
        worker.removeCallbacks(probe);
        worker.removeCallbacks(inspect);
        worker.removeCallbacks(checkpoint);
        if (current == this) {
            worker.post(() -> save(false));
            // No polling while backgrounded. Also release a forgotten session.
            ui.postDelayed(timeout, LIMIT_MS);
        }
    }

    @Override public void onActivityDestroyed(Activity activity) { onActivityPaused(activity); }
    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivityStarted(Activity activity) {}
    @Override public void onActivityStopped(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}

    private final class TrackedWindow implements Window.OnFrameMetricsAvailableListener, ViewTreeObserver.OnPreDrawListener {
        private final Window window;
        private final View root;
        private final String fallback;
        private final Activity activity;
        private volatile long interval;
        private long nextRateCheck;
        private long lastVsync;
        private volatile String name;
        private Class<?> lastScreen;
        private volatile boolean attached;

        TrackedWindow(Activity activity) {
            this.activity = activity;
            window = activity.getWindow();
            root = window.peekDecorView();
            fallback = screenName(activity.getClass());
            name = fallback;
            onPreDraw();
            try {
                window.addOnFrameMetricsAvailableListener(this, worker);
                attached = true;
                if (root != null) root.getViewTreeObserver().addOnPreDrawListener(this);
            } catch (RuntimeException ignored) {
                missingWindows++;
            }
        }

        void detach() {
            if (!attached) return;
            attached = false;
            if (root != null && root.getViewTreeObserver().isAlive()) {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
            }
            try {
                window.removeOnFrameMetricsAvailableListener(this);
            } catch (RuntimeException ignored) {
                // Some window implementations already removed listeners at teardown.
            }
        }

        @Override public boolean onPreDraw() {
            long now = SystemClock.uptimeMillis();
            if (now >= nextRateCheck) {
                float rate = activity.getWindowManager().getDefaultDisplay().getRefreshRate();
                interval = Math.round(1e9 / (rate > 1 && rate <= 1000 ? rate : 60));
                nextRateCheck = now + 1000;
            }
            BaseFragment top = LaunchActivity.getLastFragmentIncludeMainTabs();
            Class<?> type = top != null ? top.getClass() : null;
            if (type != lastScreen) {
                lastScreen = type;
                name = type == null ? fallback : screenName(type);
            }
            screen = name;
            return true;
        }

        @Override public void onFrameMetricsAvailable(Window w, FrameMetrics frame, int dropped) {
            if (!attached || Perf.active != stats) return;
            stats.droppedReports += dropped;
            if (frame.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1) {
                stats.firstDraws++;
                return;
            }
            // Count callbacks separately from distinct vsyncs. A device can
            // report more window samples than physical refreshes.
            if (Build.VERSION.SDK_INT >= 26) {
                long vsync = frame.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP);
                if (vsync > 0) {
                    if (vsync == lastVsync) stats.repeatedVsync++;
                    lastVsync = vsync;
                }
            }
            long period = interval;
            long deadline = Build.VERSION.SDK_INT >= 31 ? frame.getMetric(FrameMetrics.DEADLINE) : 0;
            // DEADLINE is a duration in ns. Some devices report tens of seconds
            // per frame. Don't let those values hide slow frames in the report.
            if (deadline > Math.max(100_000_000L, 6 * period)) {
                stats.rejectedDeadlines++;
                stats.maxRejectedDeadline = Math.max(stats.maxRejectedDeadline, deadline);
                deadline = 0;
            }
            if (deadline <= 0) {
                deadline = period;
                stats.estimated++;
            }
            long[] phase = stats.stages;
            phase[0] = frame.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION);
            phase[1] = frame.getMetric(FrameMetrics.INPUT_HANDLING_DURATION);
            phase[2] = frame.getMetric(FrameMetrics.ANIMATION_DURATION);
            phase[3] = frame.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION);
            phase[4] = frame.getMetric(FrameMetrics.DRAW_DURATION);
            phase[5] = frame.getMetric(FrameMetrics.SYNC_DURATION);
            phase[6] = frame.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION);
            phase[7] = frame.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION);
            phase[8] = Build.VERSION.SDK_INT >= 31 ? frame.getMetric(FrameMetrics.GPU_DURATION) : -1;
            stats.frame(name, elapsed(), frame.getMetric(FrameMetrics.TOTAL_DURATION), deadline);
        }
    }

    private static String screenName(Class<?> cls) {
        return PerformanceStats.appCode(cls.getName()) ? cls.getSimpleName() : "Other";
    }

    // A single outstanding ping, without replacing Looper logging or requesting extra display frames.
    private void probe() {
        if (Perf.active != stats) return;
        // Sample on the diagnostics worker about every five seconds, outside the UI ping.
        if (Build.VERSION.SDK_INT >= 29 && probes % 25 == 0) {
            try {
                PowerManager power = app.getSystemService(PowerManager.class);
                if (power != null) {
                    thermalLast = power.getCurrentThermalStatus();
                    if (thermalStart < 0) thermalStart = thermalLast;
                    thermalPeak = Math.max(thermalPeak, thermalLast);
                }
            } catch (RuntimeException ignored) {
                // Vendor thermal service unavailable.
            }
        }
        probes++;
        samples = 0;
        waiting = true;
        ui.post(acknowledge);
        worker.postDelayed(inspect, 50);
    }

    private void inspect() {
        if (Perf.active != stats) return;
        if (!waiting) {
            worker.postDelayed(probe, 150);
        } else {
            if (samples++ < 3) {
                try {
                    StackTraceElement[] frames = main.getStackTrace();
                    if (waiting && Perf.active == stats) stats.stall(screen, frames);
                } catch (SecurityException ignored) {
                    // Frame and operation counters are still available.
                }
            }
            worker.postDelayed(inspect, 150);
        }
    }

    private void checkpoint() {
        if (Perf.active != stats) return;
        save(false);
        if (Perf.active == stats) worker.postDelayed(checkpoint, SAVE_MS);
    }

    private File save(boolean finished) {
        try {
            return writeReport(finished);
        } catch (RuntimeException ignored) {
            // A failed checkpoint must not terminate the metrics thread or the application.
            return null;
        }
    }

    private File writeReport(boolean finished) {
        StringBuilder out = new StringBuilder(8192);
        out.append("HeartGram performance v1 ").append(finished ? "final" : "checkpoint").append('\n')
                .append("version=").append(BuildVars.BUILD_VERSION_STRING).append(" build=").append(BuildConfig.VERSION_CODE)
                .append(" commit=").append(BuildVars.BUILD_COMMIT_ID).append(" api=").append(Build.VERSION.SDK_INT)
                .append(" model=").append(Build.MODEL).append(" abi=")
                .append(Build.SUPPORTED_ABIS.length == 0 ? "unknown" : Build.SUPPORTED_ABIS[0]).append('\n')
                .append("foregroundMs=").append(elapsed()).append(" processCpuMs=").append(cpuTime())
                .append(" missingWindows=").append(missingWindows).append(" probes=").append(probes)
                .append(" probeThresholdMs=50\n");
        if (thermalStart >= 0) {
            out.append("thermalStatus start=").append(thermalStart).append(" peak=").append(thermalPeak)
                    .append(" last=").append(thermalLast).append('\n');
        }
        stats.appendTo(out);
        AtomicFile file = new AtomicFile(report);
        FileOutputStream stream = null;
        try {
            stream = file.startWrite();
            stream.write(out.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(stream);
            if (report.length() == 0) return null;
            for (File old : reports()) if (!old.equals(report)) new AtomicFile(old).delete();
            return report;
        } catch (Exception ignored) {
            if (stream != null) file.failWrite(stream);
            return null;
        }
    }
}
