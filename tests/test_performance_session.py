"""Host-side tests for the shipped report and the foreground recording lifecycle."""
from test_hg4_websupport import JAVA, run_java

PERF = JAVA / "app/heartgram/performance"


def test_performance_is_in_version_debug_menu_only():
    settings = (JAVA / "app/exteraless/settings/OpenExteraSettingsActivity.java").read_text("utf-8")
    assert "performanceRow" not in settings and "PerformancePanel" not in settings
    ui = JAVA / "org/telegram/ui"
    main = (ui / "SettingsActivity.java").read_text("utf-8")
    debug = (ui / "DebugSettingsActivity.java").read_text("utf-8")
    legacy = (ui / "ProfileActivity.java").read_text("utf-8")
    assert main.index("versionView.setOnLongClickListener") < main.index("new DebugSettingsActivity()")
    section = debug.split('items.add(UItem.asHeader("App"));', 1)[1].split('if (!BuildVars.DEBUG_VERSION)', 1)[0]
    assert "UItem.asButton(ID_HEARTGRAM_PERFORMANCE," in section
    assert "PerformancePanel.show(this)" in debug.split("case ID_HEARTGRAM_PERFORMANCE:", 1)[1].split("break;", 1)[0]
    menu = legacy.split("getString(R.string.DebugMenu));", 1)[1].split("items = new CharSequence[]{", 1)[1].split("};", 1)[0]
    index = next(i for i, line in enumerate(menu.strip().splitlines()) if "PerformancePanel.title()" in line)
    assert "PerformancePanel.show(ProfileActivity.this)" in legacy.split(f"else if (which == {index}) {{", 1)[1].split("}", 1)[0]


CORE = [PERF / "Perf.java", PERF / "PerformanceStats.java"]
DEBUG = "public class Debug { public static long cpu; public static long threadCpuTimeNanos() {return cpu;} }"


def test_session_aggregates_and_bounded_output(tmp_path):
    run_java(tmp_path, CORE, {"android.os.Debug": DEBUG}, """
    import java.util.Arrays;
    import android.os.Debug;
    public class StatsTest {
        static void check(boolean ok) { if (!ok) throw new AssertionError(); }
        static void contains(String text, String word) {
            if (!text.contains(word)) throw new AssertionError(word + " missing in " + text);
        }
        static String report(PerformanceStats stats) {
            StringBuilder out = new StringBuilder();
            stats.appendTo(out);
            return out.toString();
        }
        static StackTraceElement frame(String name, String method) {
            return new StackTraceElement(name, method, "private-filename", 41);
        }
        public static void main(String[] args) throws Exception {
            check(Perf.CHAT_DRAW.start() == null);
            Perf.roundStart(true, true, 0, 0, 0, 0, 0);
            Perf.roundEnd();
            var stats = new PerformanceStats();
            Perf.active = stats;
            var outer = Perf.CHAT_DRAW.start();
            var inner = Perf.INLINE_VALUES.start();
            check(inner != outer);
            Debug.cpu = 100000;
            inner.close();
            outer.close();
            outer.close();
            var stale = Perf.DIALOG_SORT.start();
            check(stale == outer);
            stats.generation++;
            stale.close();
            var stopped = Perf.DIALOG_SORT.start();
            Perf.active = new PerformanceStats();
            stopped.close();
            Perf.active = stats;
            stats.operation(Perf.DIALOG_SORT, -1, 0);
            var worker = new Thread(() -> {
                stats.operation(Perf.GLOW_JAVA, 8000000, 4000000);
                stats.operation(Perf.GLOW_JAVA, 16000000, 8000000);
                Perf.ROUND_ENCODER_SWAP.recordWall(2000000);
            });
            worker.start();
            worker.join();
            var times = new PerformanceStats.Times();
            times.add(-1);
            check(times.count == 0 && times.percentile(95) == 0);
            for (int i=0; i<95; i++) times.add(1201000);
            for (int i=0; i<4; i++) times.add(9000000);
            times.add(12000000000L);
            check(times.percentile(95)==1500000 && times.percentile(99)==9000000);
            check(times.percentile(100)==12000000000L);
            Arrays.fill(stats.stages, -1);
            stats.stages[4]=5000000;
            stats.frame("ChatActivity", 10, 0, 8333333);
            stats.frame("ChatActivity", 11, 12000000, 16666666);
            stats.frame("ChatActivity", 12, 12000000, 8333333);
            stats.frame("DialogsActivity", 13, 710000000, 16666666);
            stats.frame("DialogsActivity", 14, 16666666, 16666666);
            for (int i=0; i<2; i++) stats.stall("ChatActivity", new StackTraceElement[]{
                frame("unknown.package.Private", "secret"), frame("android.view.View", "draw"),
                frame("org.telegram.ui.ChatActivity", "onDraw")
            });
            Perf.roundStart(true, true, 1280, 720, 720, 576, 60);
            Perf.roundInput(10000000); Perf.roundInput(10000000); Perf.roundInput(26666667);
            Perf.roundPreview(1000000, 720); Perf.roundPreview(34333333, 720);
            Perf.roundSkipped();
            String text = report(stats);
            contains(text, "main CHAT_DRAW n=1");
            contains(text, "main INLINE_VALUES n=1");
            check(!text.contains("DIALOG_SORT"));
            contains(text, "worker GLOW_JAVA n=2");
            contains(text, "wall=24.00 cpu=12.00 cpu/wall=50% >=8=2 >=16=1");
            contains(text, "wall=2.00 cpu=n/a");
            contains(text, "unavailable=1");
            contains(text, "ALL n=4");
            contains(text, "late=2 (50.0%) >=50=1 >=700=1 worstAt=+13");
            contains(text, "ChatActivity n=2");
            contains(text, "late=1 (50.0%) >=50=0 >=700=0 worstAt=+12 budget=8.33");
            contains(text, "late avg/max draw=5.00/5.00");
            check(!text.contains("gpu=") && !text.contains("secret") && !text.contains("private-filename"));
            contains(text, "2x ChatActivity <- android.view.View.draw <- org.telegram.ui.ChatActivity.onDraw");
            contains(text, "front CameraX source=1280x720 crop=720 fileSide=576 targetFps=60 previewSide=720 skippedPreview=1");
            contains(text, "input fps=60.0 n=1");
            contains(text, "shown fps=30.0 n=1");
            Perf.roundEnd();
            Perf.roundInput(20000000000L);
            Perf.roundSkipped();
            Perf.roundStart(false, false, 1920, 1080, 1080, 480, 30);
            Perf.roundInput(21000000000L);
            Perf.roundEncoded(576, 576, 60, 3000000, 60, 300000, 983333, 33333);
            Perf.roundEncoded(480, 480, 30, 1800000, 1, 2000, 0, 0);
            Perf.roundEncoded(321, 321, 30, 1800000, 0, 0, 0, 0);
            Perf.roundReply(9480000, 60000, 480, 480, true);
            Perf.roundReply(22310000, 59800, 576, 576, false);
            for (int i=0; i<5; i++) Perf.roundSwitchEvent(Perf.SwitchEvent.TAP);
            for (Perf.SwitchEvent e: Perf.SwitchEvent.values()) if(e != Perf.SwitchEvent.TAP) Perf.roundSwitchEvent(e);
            Perf.roundEvent(Perf.RoundEvent.RETURN_TO_1X);
            Perf.roundEvent(Perf.RoundEvent.RETRY_CAMERA);
            String interrupted = report(stats);
            contains(interrupted,"0ms RETURN_TO_1X");
            contains(interrupted,"ms RETRY_CAMERA");
            contains(interrupted,"taps=5 cancelledPairs=1 dispatched=1 completed=0 interrupted=1 droppedQueued=1 pipSwaps=1");
            check(!interrupted.contains("tapToReady"));
            Perf.roundSwitch(true, 0, 23);
            Perf.roundSwitch(false, 80, 175);
            Perf.roundSwitch(false, -1, 9);
            String next = report(stats);
            contains(next, "tapToStart n=2 avg=40.00");
            contains(next, "tapToReady n=2 avg=139.00");
            contains(next, "startToFrontReady n=1 avg=23.00");
            contains(next, "startToBackReady n=1 avg=175.00");
            contains(next, "input fps=60.0 n=1");
            contains(next, "back Camera2 source=1920x1080");
            contains(next, "  input n=0");
            contains(next, "576x576 targetFps=60 targetKbps=3000 frames=60 fps=60.0 approxKbps=2400 maxGapMs=33.33");
            contains(next, "480x480 targetFps=30 targetKbps=1800 frames=1");
            contains(next, "480x480 durationMs=60000 bytes=9480000 serverRound=true");
            contains(next, "576x576 durationMs=59800 bytes=22310000 serverRound=false");
            check(!next.contains("frames=1 fps") && !next.contains("321x321"));
            for(int i=0; i<100; i++) {
                stats.frame("Screen"+i, i, 1000000, 2000000);
                stats.stall("Screen"+i, new StackTraceElement[]{frame("app.heartgram.Settings","show")});
                Perf.roundStart(false, false, 1, 1, 1, 1, 1);
                Perf.roundEncoded(1, 1, 30, 1, 10, 100, 300000, 33333);
            }
            String full = report(stats);
            contains(full, "overflowFrames=54");
            contains(full, "extraStreams=72");
            contains(full, "extraSegments=72");
            contains(full, "delayed probes] overflow=61");
            check(!full.contains("Screen99"));
            Perf.active = null;
            check(Perf.DIALOG_SORT.start() == null);
        }
    }
    """, "app.heartgram.performance.StatsTest")


def test_session_foreground_timeout_persistence_and_cleanup(tmp_path):
    """Use a virtual handler queue so ten minutes of foreground activity take no wall-clock wait."""
    stubs = {
        "android.os.Debug": DEBUG,
        "android.os.Bundle": "public class Bundle {}",
        "android.os.Build": """
            public class Build {
                public static String MODEL = "test";
                public static String[] SUPPORTED_ABIS = {};
                public static class VERSION { public static int SDK_INT = 37; }
            }""",
        "android.os.SystemClock": "public class SystemClock {static long now=1; public static long uptimeMillis(){return now;}}",
        "android.os.Process": "public class Process {public static long getElapsedCpuTime(){return SystemClock.now;}}",
        "android.os.Looper": """
            public class Looper {
                static Looper main = new Looper();
                public static Looper getMainLooper(){return main;}
                public Thread getThread(){return Thread.currentThread();}
            }""",
        "android.os.HandlerThread": """
            public class HandlerThread {
                public static int live;
                public HandlerThread(String s){}
                public void start(){live++;}
                public Looper getLooper(){return new Looper();}
                public void quitSafely(){live--;}
            }""",
        "android.os.Handler": """
            import java.util.*;
            public class Handler {
                record Entry(Handler target, Runnable callback, long when, int order) {}
                static int seq;
                static PriorityQueue<Entry> q = new PriorityQueue<>(Comparator.comparingLong(Entry::when).thenComparingInt(Entry::order));
                public Handler(Looper l){}
                public void post(Runnable r){postDelayed(r,0);}
                public void postDelayed(Runnable r, long delay){q.add(new Entry(this,r,SystemClock.now+delay,seq++));}
                public void removeCallbacks(Runnable f){q.removeIf(e -> e.target==this && e.callback==f);}
                public void removeCallbacksAndMessages(Object unused){q.removeIf(e -> e.target==this);}
                public static void advance(long ms){
                    long end = SystemClock.now+ms;
                    while (!q.isEmpty() && q.peek().when<=end) {
                        Entry e=q.remove(); SystemClock.now=e.when; e.callback.run();
                    }
                    SystemClock.now=end;
                }
                public static int pending(){return q.size();}
            }""",
        "android.util.AtomicFile": """
            import java.io.*;
            public class AtomicFile {
                final File f;
                public static boolean fail;
                public AtomicFile(File file){f=file;}
                public FileOutputStream startWrite() throws IOException {
                    if(fail) throw new IOException("full");
                    f.getParentFile().mkdirs();
                    return new FileOutputStream(f);
                }
                public void finishWrite(FileOutputStream s) throws IOException {s.close();}
                public void failWrite(FileOutputStream s){f.delete();}
                public void delete(){f.delete();}
            }""",
        "android.os.PowerManager": """
            public class PowerManager {
                public static int status;
                public int getCurrentThermalStatus() {return status;}
            }""",
        "android.app.Application": """
            import android.os.Bundle;
            public class Application {
                public <T> T getSystemService(Class<T> type) {return type.cast(new android.os.PowerManager());}
                public interface ActivityLifecycleCallbacks {
                    void onActivityResumed(Activity a);
                    void onActivityPaused(Activity a);
                    void onActivityDestroyed(Activity a);
                    void onActivityCreated(Activity a, Bundle b);
                    void onActivityStarted(Activity a);
                    void onActivityStopped(Activity a);
                    void onActivitySaveInstanceState(Activity a, Bundle b);
                }
                public ActivityLifecycleCallbacks watcher;
                public void registerActivityLifecycleCallbacks(ActivityLifecycleCallbacks x){watcher=x;}
                public void unregisterActivityLifecycleCallbacks(ActivityLifecycleCallbacks x){if(watcher==x)watcher=null;}
                public java.io.File cache;
                public java.io.File getCacheDir(){return cache;}
            }""",
        "android.app.Activity": """
            import android.view.*;
            public class Activity {
                public final Window window = new Window();
                public Application getApplication(){return org.telegram.messenger.ApplicationLoader.applicationContext;}
                public Window getWindow(){return window;}
                public Activity getWindowManager(){return this;}
                public Activity getDefaultDisplay(){return this;}
                public float rate=120;
                public float getRefreshRate(){return rate;}
            }""",
        "android.view.View": """
            public class View {
                final ViewTreeObserver observer = new ViewTreeObserver();
                public ViewTreeObserver getViewTreeObserver(){return observer;}
            }""",
        "android.view.ViewTreeObserver": """
            public class ViewTreeObserver {
                public interface OnPreDrawListener {boolean onPreDraw();}
                public OnPreDrawListener listener;
                public void addOnPreDrawListener(OnPreDrawListener l){listener=l;}
                public void removeOnPreDrawListener(OnPreDrawListener l){if(listener==l)listener=null;}
                public boolean isAlive(){return true;}
            }""",
        "android.view.Window": """
            public class Window {
                public interface OnFrameMetricsAvailableListener {void onFrameMetricsAvailable(Window w, FrameMetrics f,int dropped);}
                public OnFrameMetricsAvailableListener listener;
                public View root = new View();
                public View peekDecorView(){return root;}
                public void addOnFrameMetricsAvailableListener(OnFrameMetricsAvailableListener l, android.os.Handler h){listener=l;}
                public void removeOnFrameMetricsAvailableListener(OnFrameMetricsAvailableListener l){if(listener==l)listener=null;}
            }""",
        "android.view.FrameMetrics": """
            public class FrameMetrics {
                public static final int UNKNOWN_DELAY_DURATION=0, INPUT_HANDLING_DURATION=1, ANIMATION_DURATION=2,
                    LAYOUT_MEASURE_DURATION=3,DRAW_DURATION=4,SYNC_DURATION=5,COMMAND_ISSUE_DURATION=6,
                    SWAP_BUFFERS_DURATION=7,GPU_DURATION=8,TOTAL_DURATION=9,DEADLINE=10,FIRST_DRAW_FRAME=11;
                public static final int INTENDED_VSYNC_TIMESTAMP=12;
                public long[] data = new long[13];
                public long getMetric(int i){return data[i];}
            }""",
        "org.telegram.messenger.ApplicationLoader": "public class ApplicationLoader {public static android.app.Application applicationContext = new android.app.Application();}",
        "org.telegram.messenger.BuildConfig": "public class BuildConfig {public static int VERSION_CODE=1;}",
        "org.telegram.messenger.BuildVars": 'public class BuildVars {public static String BUILD_VERSION_STRING="test", BUILD_COMMIT_ID="abc";}',
        "org.telegram.ui.ActionBar.BaseFragment": "public class BaseFragment {}",
        "org.telegram.ui.LaunchActivity": """
            import org.telegram.ui.ActionBar.BaseFragment;
            public class LaunchActivity {
                static class ChatActivity extends BaseFragment {}
                public static BaseFragment getLastFragmentIncludeMainTabs(){return new ChatActivity();}
            }""",
    }
    run_java(tmp_path, [*CORE, PERF / "PerformanceSession.java"], stubs, """
    import android.app.*;
    import android.view.*;
    import android.os.*;
    import java.io.*;
    import java.nio.file.Files;
    public class SessionTest {
        static void check(boolean ok) {if(!ok)throw new AssertionError();}
        static String read() throws IOException {return Files.readString(PerformanceSession.lastReport().toPath());}
        public static void main(String[] args) throws Exception {
            Activity a = new Activity(), b = new Activity();
            Application app = a.getApplication();
            app.cache = new File(args[0]);
            PerformanceSession.start(a);
            PerformanceSession.start(a);
            check(HandlerThread.live==1 && Perf.active!=null);
            var first = a.window.listener;
            var frame = new FrameMetrics();
            frame.data[FrameMetrics.FIRST_DRAW_FRAME]=1;
            first.onFrameMetricsAvailable(a.window,frame,2);
            frame.data[FrameMetrics.FIRST_DRAW_FRAME]=0;
            frame.data[FrameMetrics.DEADLINE]=16666666;
            frame.data[FrameMetrics.TOTAL_DURATION]=11000000;
            frame.data[FrameMetrics.INTENDED_VSYNC_TIMESTAMP]=12345678;
            first.onFrameMetricsAvailable(a.window,frame,0);
            frame.data[FrameMetrics.DEADLINE]=45124530000L;
            first.onFrameMetricsAvailable(a.window,frame,0);
            Build.VERSION.SDK_INT=24;
            first.onFrameMetricsAvailable(a.window,frame,0);
            Handler.advance(1000);
            a.rate=60;
            a.window.root.getViewTreeObserver().listener.onPreDraw();
            first.onFrameMetricsAvailable(a.window,frame,0);
            Build.VERSION.SDK_INT=37;
            Handler.advance(9000);
            PowerManager.status=3;
            Handler.advance(10000);
            PowerManager.status=1;
            Handler.advance(40000);
            check(read().contains("thermalStatus start=0 peak=3 last=1"));
            Build.VERSION.SDK_INT=24;
            check(read().contains("checkpoint") && read().contains("estimated=3"));
            check(read().contains("rejectedDeadlines=1 maxRejectedMs=45124.53 repeatedVsync=1"));
            check(read().contains("Late counts are approximate"));
            check(read().contains("excluded=1 missedReports=2") && read().contains("late=2 (50.0%)"));
            app.watcher.onActivityResumed(b);
            app.watcher.onActivityPaused(a);
            check(Perf.active!=null && a.window.listener==null);
            check(a.window.root.getViewTreeObserver().listener==null);
            first.onFrameMetricsAvailable(a.window,frame,1); // stale callback
            app.watcher.onActivityDestroyed(b);
            check(Perf.active==null && PerformanceSession.running());
            Handler.advance(10000);
            check(PerformanceSession.seconds()==60 && Handler.pending()==1);
            app.watcher.onActivityResumed(a);
            Handler.advance(539999);
            check(PerformanceSession.running());
            Handler.advance(1);
            check(!PerformanceSession.running() && !PerformanceSession.saving());
            check(app.watcher==null && Handler.pending()==0 && HandlerThread.live==0);
            String report = read();
            check(report.contains("final") && report.contains("foregroundMs=600000 processCpuMs=600000"));
            check(report.contains("ChatActivity n=4") && report.contains("missedReports=2"));
            File previous = PerformanceSession.lastReport();
            File untouched = new File(previous.getParentFile(), "keep.txt");
            check(untouched.createNewFile());
            android.util.AtomicFile.fail = true;
            PerformanceSession.start(a);
            PerformanceSession.stop(file -> check(file==null));
            check(PerformanceSession.saving());
            Handler.advance(0);
            check(!PerformanceSession.saving() && previous.exists() && HandlerThread.live==0);
            android.util.AtomicFile.fail = false;
            PerformanceSession.start(a);
            Handler.advance(1300);
            PerformanceSession.stop(file -> check(file!=null && file.equals(PerformanceSession.lastReport())));
            Handler.advance(0);
            check(read().contains("foregroundMs=1300") && !PerformanceSession.running());
            PerformanceSession.start(a);
            app.watcher.onActivityPaused(a);
            Handler.advance(600000);
            check(!PerformanceSession.running() && HandlerThread.live==0 && Handler.pending()==0);
            PerformanceSession.deleteReports();
            check(PerformanceSession.lastReport()==null && untouched.exists());
        }
    }
    """, "app.heartgram.performance.SessionTest", [str(tmp_path / "cache")])
