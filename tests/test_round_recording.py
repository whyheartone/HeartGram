"""Host-side checks for the round recorder. Android hardware is not required."""
from pathlib import Path
import subprocess

JAVA = Path("TMessagesProj/src/main/java")
ROUND = JAVA / "org/telegram/utils/recorder/round/RoundVideoCodecRecorder.java"


def run_java(tmp_path, name, source, *files):
    path = tmp_path / f"{name}.java"
    path.write_text(source)
    subprocess.run(["javac", "-d", str(tmp_path), *files, str(path)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), name], check=True)


def test_mask_controls_inside_morphing_outline(tmp_path):
    shapes = JAVA / "org/telegram/utils/roundvideo/RoundVideoShapes.java"
    camera = (JAVA / "org/telegram/ui/Components/InstantCameraView2.java").read_text()
    assert "radius * .68f" not in camera
    source = shapes.read_text().replace("import android.graphics.Path;", "")
    source = source[source.index("import java.util.Arrays;"):].replace("public final class RoundVideoShapes", "final class RoundVideoShapes")
    run_java(tmp_path, "ContourTest", source + """
class Path {
    void rewind() {}
    void moveTo(float x, float y) {}
    void quadTo(float x, float y, float a, float b) {}
    void close() {}
}
class ContourTest {
    public static void main(String[] args) {
        int n = RoundVideoShapes.SAMPLES;
        float[] radii = new float[n];
        for (int shape = 0; shape < 4; shape++) for (int step = 0; step <= 10; step++) {
            for (int i = 0; i < n; i++) radii[i] = (RoundVideoShapes.profile(shape)[i] * step
                    + RoundVideoShapes.profile((shape + 1) % 4)[i] * (10-step)) / 10;
            for (float radius : new float[]{130, 168, 190}) for (int x = -72; x <= 72; x += 6) {
                float y = RoundVideoShapes.controlY(radii, radius, x, 26);
                for (int i = 0; i < n; i++) {
                    float dx = radius * radii[i] * RoundVideoShapes.cos(i) - x;
                    float dy = radius * radii[i] * RoundVideoShapes.sin(i) - y;
                    assert Math.hypot(dx, dy) >= 25.99 : shape + " at " + x + ", " + y;
                }
            }
        }
    }
}
""")


def test_face_effect_geometry_and_expiration(tmp_path):
    source = ROUND.with_name("RoundFaceTracker.java").read_text()
    target = source[source.index("record Target"):source.index("void submit")]
    locate = source[source.index("private static Target locate"):source.index("void release")]
    run_java(tmp_path, "FaceTest", """
class FaceTest {
    static final int SIZE = 160;
    boolean busy, failed;
    long nextSample;
    long lastFrame;
    float[] filtered = new float[10];
    Target latest;
    record PointF(float x, float y) {}
    record Landmark(int getType, PointF getPosition) {
        static final int RIGHT_EYE = 0, LEFT_EYE = 1, BOTTOM_MOUTH = 2;
    }
    record Face(PointF getPosition, float getWidth, float getHeight, Landmark[] getLandmarks) {}
    """ + target + locate + """
    public static void main(String[] args) {
        FaceTest t = new FaceTest();
        assert t.current(0) == null;
        t.latest = locate(new Face(new PointF(20, 40), 80, 40,
                new Landmark[]{new Landmark(1, new PointF(80, 48))}), 10);
        assert t.latest.x == .375f && t.latest.y == .625f;
        assert t.latest.rightX == .5f && t.latest.rightY == .7f;
        assert t.pose(10)[0] == .375f;
        t.latest = locate(new Face(new PointF(23, 40), 80, 40, new Landmark[0]), 11);
        float x = t.pose(16666677)[0];
        assert x > .375f && x < t.latest.x;
        assert t.pose(280000011L) == null;
        t.latest = locate(new Face(new PointF(20,40),80,40,new Landmark[0]), 1);
        t.pose(1);
        t.latest = locate(new Face(new PointF(20,40),80,40,new Landmark[]{new Landmark(1,new PointF(95,48))}),2);
        float before = t.filtered[6];
        assert t.pose(16666668)[6] > before + .5f*(t.latest.rightX-before);
        t.nextSample = 65000000;
        assert !t.canSample(64999999) && t.canSample(65000000);
        t.busy = true;
        assert !t.canSample(250000000);
    }
}
    """)


def test_exposure_steps_and_limits(tmp_path):
    source = ROUND.with_name("RoundExposure.java").read_text()
    run_java(tmp_path, "ExposureTest", source.split(";", 1)[1] + """
class ExposureTest {
    public static void main(String[] args) {
        var third = new RoundExposure(-6, 3, 1f / 3);
        assert third.supported();
        assert third.index(-1f) == -3;
        assert third.index(-4f) == -6;
        assert third.index(4f) == 3;
        assert third.index(0) == 0;
        assert new RoundExposure(-4, 4, .5f).index(-.9f) == -2;
        assert !new RoundExposure(0, 0, .5f).supported();
        assert !new RoundExposure(-2, 2, Float.NaN).supported();
        assert !RoundExposure.NONE.supported();
    }
}
""")


def test_lens_stabilization_matrix(tmp_path):
    run_java(tmp_path, "LensTest", """
import static app.exteraless.camera.RoundStabilization.*;
class LensTest {
    public static void main(String[] args) {
        for (int bits = 0; bits < 16; bits++) {
            boolean enabled = (bits & 1) != 0, opticalOnly = (bits & 2) != 0;
            boolean video = (bits & 4) != 0, optical = (bits & 8) != 0;
            var mode = select(enabled, opticalOnly, video, optical);
            assert (mode == VIDEO) == (enabled && !opticalOnly && video);
            assert (mode == OPTICAL) == (enabled && optical && (opticalOnly || !video));
            assert (mode == NONE) == (!enabled || (!optical && (opticalOnly || !video)));
        }
    }
}
""", JAVA / "app/exteraless/camera/RoundStabilization.java")


def test_round_noise_fallback_and_capture_budget(tmp_path):
    source = ROUND.read_text()
    constants = source[source.index("    private static final int AUDIO_SAMPLE_RATE"):
                       source.index("    private static final long CODEC_TIMEOUT_US")]
    methods = source[source.index("    private void configureNoiseSuppression()"):
                     source.index("    private void drainVideo()")]
    run_java(tmp_path, "NoiseTest", """
import java.nio.ByteBuffer;
class NoiseTest {
    static class AudioRecord { int getAudioSessionId() { return 7; } }
    static class NoiseSuppressor {
        static boolean supported, enabled;
        static int released;
        static boolean isAvailable() { return supported; }
        static NoiseSuppressor create(int id) { assert id == 7; return new NoiseSuppressor(); }
        boolean getEnabled() { return enabled; }
        void setEnabled(boolean on) { throw new IllegalStateException(); }
        void release() { released++; }
    }
    static class AudioNoiseSuppressor {
        static boolean available = true;
        static int created, recycled, processed;
        static AudioNoiseSuppressor create() {
            if (!available) throw new UnsatisfiedLinkError();
            created++;
            return new AudioNoiseSuppressor();
        }
        boolean process(ByteBuffer buffer, int frames) {
            assert frames == 480 || frames == 960;
            processed++;
            return true;
        }
        void recycle() { recycled++; }
    }
    static class Clock {
        static long now, step;
        static long nanoTime() { return now += step; }
    }
    void log(String s) {}
    void error(String s, Throwable t) {}
    NoiseTest diagnostics = this;
    AudioRecord audioRecord = new AudioRecord();
    NoiseSuppressor noiseSuppressor;
    AudioNoiseSuppressor softwareSuppressor;
    int slowNoiseFrames;
    CONSTANTS
    METHODS
    public static void main(String[] args) {
        NoiseTest t = new NoiseTest();
        NoiseSuppressor.supported = NoiseSuppressor.enabled = true;
        t.configureNoiseSuppression();
        assert t.audioReadSize(2048) == 2048 && AudioNoiseSuppressor.created == 0;
        t.releaseNoiseSuppressor();
        NoiseSuppressor.enabled = false;
        t.configureNoiseSuppression();
        assert NoiseSuppressor.released == 2 && AudioNoiseSuppressor.created == 1;
        assert t.audioReadSize(2048) == 1920 && t.audioReadSize(1024) == 960;
        ByteBuffer b = ByteBuffer.allocateDirect(2048);
        t.suppressNoise(b, 960);
        t.suppressNoise(b, 480);
        t.suppressNoise(b, 300);
        assert AudioNoiseSuppressor.processed == 2 && AudioNoiseSuppressor.recycled == 1;
        NoiseSuppressor.supported = false;
        t.configureNoiseSuppression();
        Clock.step = 21_000_000L;
        t.suppressNoise(b, 960);
        t.suppressNoise(b, 960);
        assert t.softwareSuppressor != null;
        t.suppressNoise(b, 960);
        assert t.softwareSuppressor == null && AudioNoiseSuppressor.recycled == 2;
        t.configureNoiseSuppression();
        assert t.audioReadSize(128) == 128 && t.softwareSuppressor == null;
        AudioNoiseSuppressor.available = false;
        t.configureNoiseSuppression();
        assert t.audioReadSize(2048) == 2048 && t.softwareSuppressor == null;
    }
}
""".replace("CONSTANTS", constants).replace("METHODS", methods.replace("System.nanoTime()", "Clock.nanoTime()")))


def test_eos_switches_to_output_only(tmp_path):
    source = ROUND.read_text()
    start = source.index("            while (!outputEnded && !workersAbandoned)")
    loop = source[start:source.index("                ByteBuffer buffer = audioCodec.getInputBuffer", start)]
    run_java(tmp_path, "EndTest", """
class EndTest {
    static class MediaCodec {
        static final int BUFFER_FLAG_END_OF_STREAM = 4;
        int dequeued, queued;
        int dequeueInputBuffer(long timeout) { assert ++dequeued == 1; return 0; }
        void queueInputBuffer(int i, int offset, int n, long pts, int flags) {
            assert flags == BUFFER_FLAG_END_OF_STREAM && ++queued == 1;
        }
    }
    static int drained;
    static boolean drainAudioOutput(Object info, long timeout) {
        assert timeout == (drained == 0 ? 0 : 10000);
        return ++drained == 4;
    }
    static long framesToDurationUs(long frames) { return 0; }
    public static void main(String[] args) {
        boolean inputEnded = false, outputEnded = false, workersAbandoned = false, stopping = true;
        MediaCodec audioCodec = new MediaCodec();
        Object info = new Object();
        long audioBasePtsUs = 0, submittedFrames = 0, CODEC_TIMEOUT_US = 10000;
        LOOP
            throw new AssertionError();
        }
        assert audioCodec.queued == 1 && drained == 4;
    }
}
""".replace("LOOP", loop))


def test_standard_round_starts_upload_immediately(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/TelegramRoundVideoUpload.java").read_text()
    bridge = "class TelegramRoundVideoUpload {" + source.split("NotificationCenterDelegate {", 1)[1]
    bridge = bridge.replace("@Override", "").replace("@NonNull", "").replace("@Nullable", "")
    run_java(tmp_path, "UploadTest", """
import java.util.*;
import java.io.File;
class TLGen_InputFile {}
class TLGen_InputEncryptedFile {}
class ConnectionsManager { static int FileTypeVideo; }
class RoundVideoSession { enum OutputInvalidationReason { ERROR } }
class NotificationCenter {
    static int fileUploaded;
    static NotificationCenter getInstance(int id) { return new NotificationCenter(); }
    void addObserver(Object o, int id) {}
    void removeObserver(Object o, int id) {}
}
class FileLoader {
    static List<Long> estimates = new ArrayList<>();
    static FileLoader getInstance(int id) { return new FileLoader(); }
    void uploadFile(String path, boolean enc, boolean small, long size, int type, boolean force) {
        estimates.add(size);
    }
    void checkUploadNewDataAvailable(String path, boolean enc, long bytes, long size) {}
    void cancelFileUpload(String path, boolean enc) {}
}
class UploadTest {
    public static void main(String[] args) {
        var f = new File("clip");
        var standard = new TelegramRoundVideoUpload(0, false);
        standard.onOutputStarted(3, f);
        standard.onBytesAvailable(3, f, 0, 100);
        assert FileLoader.estimates.equals(List.of(1L));
        standard.onBytesAvailable(3, f, 100, 8000000);
        standard.onOutputCompleted(3, f, 9480000, 60000, true);
        assert FileLoader.estimates.size() == 1;
        assert standard.getUploadInfo(3, f).size == 9480000;
    }
}
""" + bridge)


def test_minute_recording_budget_and_legacy_settings(tmp_path):
    settings = (JAVA / "org/telegram/utils/settings/SharedSettings.java").read_text()
    start = settings.index("    public static int roundRecordingBitrate()")
    method = settings[start:settings.index("\n    }", start)+6]
    run_java(tmp_path, "Budget", """
class Budget {
    static java.util.concurrent.atomic.AtomicInteger roundVideoVideoBitrate = new java.util.concurrent.atomic.AtomicInteger();
    METHOD
    public static void main(String[] args) {
        for (int saved : new int[]{-1, 750000, 1000000, 1200000, 2000000, 4500000}) {
            roundVideoVideoBitrate.set(saved);
            int bps = roundRecordingBitrate();
            assert bps == Math.max(750000, Math.min(1200000, saved));
            assert (bps + 64000L) * 60 / 8 + 512 * 1024 < 10 * 1024 * 1024;
        }
    }
}
""".replace("METHOD", method))
    camera = (JAVA / "org/telegram/ui/Components/InstantCameraView2.java").read_text()
    assert "OUTPUT_RESOLUTION = RoundVideoSession.OutputResolution.P480;" in camera
    assert "setVideoBitrate(SharedSettings.roundRecordingBitrate())" in camera
    assert "info.roundVideo = true;" in camera
    assert "roundVideoQuality" not in camera
    for name in ("RoundVideoCameraController.java", "RoundVideoSession.java"):
        assert "videoBitrate * 3 / 2" not in ROUND.with_name(name).read_text()


def test_round_remux_reserves_last_sample_at_limit(tmp_path):
    session = ROUND.with_name("RoundVideoSession.java").read_text()
    start = session.index("    private static long finalRangeEndMs(")
    method = session[start:session.index("\n    }", start)+6]
    run_java(tmp_path, "FinalRange", """
class FinalRange {
    METHOD
    public static void main(String[] args) {
        for (int fps : new int[]{0, 30, 60}) {
            long start = 850;
            long end = finalRangeEndMs(start, start + 60000, 60000, fps);
            assert end - start + (fps == 60 ? 22 : 34) == 60000;
            assert finalRangeEndMs(start, start + 33000, 60000, fps) == start + 33000;
            assert finalRangeEndMs(start, start + 61000, 60000, fps) == end;
        }
    }
}
""".replace("METHOD", method))


def test_stable_camera_ranges_and_stream_cost(tmp_path):
    camera = ROUND.with_name("RoundVideoCameraController.java").read_text()
    selector = camera[camera.index("    private static Range<Integer> findBestFpsRange"):]
    selector = selector[:selector.index("    @NonNull")].replace("@Nullable", "")
    camerax = (JAVA / "app/exteraless/camera/CameraXSession.java").read_text()
    compare = camerax[camerax.index("    private static int compareRoundPreviewSizes"):]
    compare = compare[:compare.index("    @OptIn")]
    run_java(tmp_path, "FpsTest", """
import java.util.Set;
class FpsTest {
    record Range<T extends Comparable<T>>(T getLower, T getUpper) {
        boolean contains(T fps) { return getLower.compareTo(fps) <= 0 && getUpper.compareTo(fps) >= 0; }
    }
    record Size(int getWidth, int getHeight) {}
    SELECTOR
    COMPARE
    public static void main(String[] args) {
        var low = new Range<>(8, 30);
        var normal = new Range<>(30, 30);
        var fast = new Range<>(60, 60);
        var variable = new Range<>(30, 60);
        assert findBestFpsRange(new Range[]{low, normal, variable}, 30) == normal;
        assert findBestFpsRange(new Range[]{variable, fast}, 60) == fast;
        assert findBestFpsRange(new Range[]{low, variable}, 60) == variable;
        assert findBestFpsRange(new Range[]{low}, 60) == null;
        var hd = new Size(1280, 720);
        var full = new Size(1440, 1080);
        var medium = new Size(1280, 800);
        var dual = new Size(1280, 960);
        assert compareRoundPreviewSizes(hd, dual, 480, 720, 3, 4, Set.of()) < 0;
        assert compareRoundPreviewSizes(hd, dual, 480, 960, 3, 4, Set.of()) > 0;
        assert compareRoundPreviewSizes(medium, full, 480, 720, 3, 4, Set.of(medium, full)) < 0;
        assert compareRoundPreviewSizes(medium, full, 480, 720, 3, 4, Set.of(full)) > 0;
        var huge = new Size(3840, 2160);
        assert compareRoundPreviewSizes(hd, full, 576, 720, 3, 4, Set.of(hd)) < 0;
        assert compareRoundPreviewSizes(hd, full, 576, 720, 3, 4, Set.of(hd, full)) < 0;
        assert compareRoundPreviewSizes(full, huge, 720, 1080, 9, 16, Set.of()) < 0;
        assert compareRoundPreviewSizes(hd, new Size(640, 480), 576, 720, 3, 4, Set.of()) < 0;
    }
}
""".replace("SELECTOR", selector).replace("COMPARE", compare))


def test_round_frame_deadlines_and_preview_backpressure(tmp_path):
    camera = ROUND.with_name("RoundVideoCameraController.java").read_text()
    gl = ROUND.with_name("RoundVideoGlProcessor.java").read_text()
    duration = camera[camera.index("    private static boolean supportsFrameDuration("):]
    duration = duration[:duration.index("    private static long getMinimumFrameDurationNs")]
    pending = gl[gl.index("    static boolean previewBacklogged("):]
    pending = pending[:pending.index("\n    }") + 6]
    run_java(tmp_path, "TimingTest", """
class TimingTest {
    static class Size {}
    static class SurfaceTexture {}
    record StreamConfigurationMap(long duration) {
        long getOutputMinFrameDuration(Class<?> c, Size size) { return duration; }
    }
    DURATION
    PENDING
    public static void main(String[] args) {
        assert supportsFrameDuration(new StreamConfigurationMap(16666667), new Size(), 60);
        assert !supportsFrameDuration(new StreamConfigurationMap(33333333), new Size(), 60);
        assert supportsFrameDuration(new StreamConfigurationMap(33333334), new Size(), 30);
        assert !previewBacklogged(0, 0, 1);
        assert previewBacklogged(1, 0, 33333334);
        assert !previewBacklogged(1, 2, 33333334);
        assert !previewBacklogged(1, 0, 66666668);
    }
}
""".replace("DURATION", duration.replace("@NonNull ", "")).replace("PENDING", pending))


def test_zoom_presets_cross_lenses_and_follow_recording_rate(tmp_path):
    source = (JAVA / "app/exteraless/camera/InstantCameraZoomSlider.java").read_text()
    policy = source[source.index("    public void setRecordingFrameRate("):
                    source.index("    private void flushPendingZoom()")]
    dial = (JAVA / "org/telegram/ui/Components/VideoMessageZoomDial.java").read_text()
    labels = dial[dial.index("    private final android.util.SparseArray<String> ticks"):
                  dial.index("    /** The circle's touches")].replace("android.util.SparseArray","java.util.HashMap")
    labels = labels.replace("HashMap<String>", "HashMap<Integer,String>")
    stops = dial[dial.index("    public void setRatioRange("):dial.index("    public void setRatio(")]
    run_java(tmp_path, "ZoomMode", """
class ZoomMode {
    enum Backend { ROUND_VIDEO, CAMERA_X }
    Backend backend = Backend.ROUND_VIDEO;
    boolean rvFrontFace;
    int rvFrameRate;
    ZoomMode cameraXSession;
    int getRecordingFrameRate() { return 30; }
    float minRatio, maxRatio;
    java.util.List<Float> lenses = new java.util.ArrayList<>();
    void invalidate() {}
    POLICY
    STOPS
    LABELS
    void verify() {
        assert plain(.5f).equals(".5") && plain(1.5f).equals("1.5");
        assert plain(1.99f).equals("2") && plain(2f)==plain(2.01f);
        assert format(.5f).equals("0.5×") && format(2f).equals("2×");
        assert format(9.98f)==format(10f) && format(10f).equals("10×");
        setRecordingFrameRate(60);
        assert getZoomUpdateIntervalMs() == 16;
        setRecordingFrameRate(30);
        assert getZoomUpdateIntervalMs() == 33;
        assert !animateLensChange(1f, 0.5f);
        assert !animateLensChange(0.6f, 1f);
        assert animateLensChange(1f, 2f);
        rvFrontFace = true;
        assert animateLensChange(0.9f, 1f);
        backend = Backend.CAMERA_X;
        assert animateLensChange(1f, 2f);
        setRatioRange(0.6f, 10f);
        assert lenses.equals(java.util.Arrays.asList(0.6f, 1f, 2f, 4f, 8f));
        setRatioRange(1f, 3f);
        assert lenses.equals(java.util.Arrays.asList(1f, 2f));
    }
    public static void main(String[] args) { new ZoomMode().verify(); }
}
""".replace("POLICY", policy.replace("@Override", "")).replace("STOPS", stops).replace("LABELS",labels))


def test_camera_choice_owns_release_and_dismiss_cancel(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/ChatActivityEnterView.java").read_text()
    start = source.index("                if (motionEvent.getActionMasked() == MotionEvent.ACTION_DOWN) {\n                    cameraChoiceGesture = false;")
    routing = source[start:source.index("                if (dictGestureCommitted)",start)]
    pick = source[source.index("    private void proceedWithVideoRecording()"):source.index("    private boolean cameraChoiceGesture;")]
    assert "recordAudioVideoRunnable.run();" in pick and "startLockTransition();" in pick
    run_java(tmp_path,"MotionEvent","""
class MotionEvent {
    static int ACTION_DOWN=0, ACTION_UP=1, ACTION_CANCEL=3;
    boolean cameraChoiceGesture, showing=true;
    int action, starts;
    int getActionMasked(){return action;}
    boolean hgCameraPopupDrag(MotionEvent event){
        if(!showing) return false;
        if(action==ACTION_UP){ starts++; showing=false; }
        return true;
    }
    boolean touch(int what){
        action=what;
        MotionEvent motionEvent=this;
        ROUTING
        return false;
    }
    public static void main(String[] args){
        MotionEvent event=new MotionEvent();
        assert !event.touch(ACTION_DOWN);
        event.cameraChoiceGesture=true;
        assert event.touch(ACTION_UP) && event.starts==1;
        assert event.touch(ACTION_CANCEL) && event.starts==1;
        assert !event.touch(ACTION_DOWN) && !event.touch(ACTION_UP);
    }
}
""".replace("ROUTING",routing))


def test_round_zoom_immediate_first_request_and_latest_frame(tmp_path):
    slider = (JAVA / "app/exteraless/camera/InstantCameraZoomSlider.java").read_text()
    controller = ROUND.with_name("RoundVideoCameraController.java").read_text()
    dispatch = slider[slider.index("    private void applyZoom(float value)"):
                      slider.index("    private void sendZoomToCamera(")]
    queue = controller[controller.index("    boolean setZoom(float progress)"):
                       controller.index("    boolean setTorchEnabled(")]
    run_java(tmp_path, "ZoomDispatch", """
class ZoomDispatch {
    enum Backend { ROUND_VIDEO, CAMERA_X, NONE }
    Backend backend = Backend.ROUND_VIDEO;
    static class SystemClock {static long now; static long uptimeMillis(){return now;}}
    static class Build {static class VERSION {static int SDK_INT;}
                        static class VERSION_CODES {static final int Q=29;}}
    static class Handler {
        Runnable task; int posts;
        boolean hasCallbacks(Runnable r){return task==r;}
        void removeCallbacks(Runnable r){if(task==r)task=null;}
        boolean post(Runnable r){assert task==null;task=r;posts++;return true;}
        void run(){Runnable r=task;task=null;r.run();}
    }
    Handler frame=new Handler(), cameraHandler=new Handler();
    int rvFrameRate=30;
    ZoomDispatch cameraXSession;
    int getRecordingFrameRate(){return 30;}
    boolean active=true, zoomFlushScheduled, rvFrontFace;
    float pendingZoom, lastAppliedZoom=Float.NaN, zoomProgress, captured;
    long lastZoomAppliedAt;
    Runnable zoomFlushRunnable=this::flushPendingZoom, applyZoomRunnable=()->captured=zoomProgress;
    void postOnAnimation(Runnable r){frame.post(r);}
    void removeCallbacks(Runnable r){frame.removeCallbacks(r);}
    float clamp(float p,float min,float max){return Math.max(min, Math.min(max,p));}
    void sendZoomToCamera(float value){assert setZoom(value);}
    DISPATCH
    QUEUE
    void check(int api){
        Build.VERSION.SDK_INT=api;
        SystemClock.now=0;
        applyZoom(.1f);
        assert frame.task==null && cameraHandler.posts==1 && zoomProgress==.1f;
        SystemClock.now=8;
        applyZoom(.2f);applyZoom(.3f);
        assert frame.posts==1 && zoomProgress==.1f;
        SystemClock.now=34;
        frame.run();
        assert frame.task==null && zoomProgress==.3f;
        assert cameraHandler.posts==(api>=29?1:2);
        cameraHandler.run();
        assert captured==.3f;
        applyZoom(.3f);
        assert cameraHandler.task==null;
        applyZoom(.5f);
        resetZoomThrottle();
        assert frame.task==null && cameraHandler.task==null;
    }
    public static void main(String[] args){new ZoomDispatch().check(25);new ZoomDispatch().check(37);}
}
""".replace("DISPATCH",dispatch.replace("@Override","")).replace("QUEUE",queue))


def test_shape_row_above_controls_and_feature_flags(tmp_path):
    ui = JAVA / "org/telegram/ui/Components"
    view = (ui / "InstantCameraView2.java").read_text()
    shape = (ui / "VideoMessageShapeIsland.java").read_text()
    def body(src, start):
        i = src.index(start)
        return src[i:src.index("\n    }", i)+6]
    draw = body(shape, "    @Override protected void onDraw(")
    animation = draw[draw.index("final float target"):draw.index("final int inset")]
    assert ".setDisplayMetadataEnabled(shapesEnabled || dualAllowed)" in view
    assert view.index("buttonsLayout.addView(flashButton") < view.index("buttonsLayout.addView(switchCameraButton")
    assert "buttonsLayout.addView(dualButton, 0," in view
    run_java(tmp_path,"ShapeTest","""
class ShapeTest {
    boolean secretChat, shapesEnabled, dualAllowed, anchored, effects;
    int currentAccount; int[] anchorLoc = new int[2];
    ShapeTest delegate=this, config=this, roundVideoEffectsEnabled=this;
    static ShapeTest MessagesController=new ShapeTest();
    ShapeTest getInstance(int id){return this;}
    boolean get(){return effects;}
    boolean getRecordControlsAnchor(int[] xy){return anchored;}
    FEATURES
    static class AndroidUtilities {static int dp(int d){return d;}}
    static class RoundVideoShapes {static int COUNT=4;}
    static class ChatActivityEnterView {static final int VM_ISLAND=44, VM_ROW_GAP=16;}
    ShapeTest listener;
    void onOpenChanged(float width, boolean open){}
    static class SystemClock {static long now; static long uptimeMillis(){return now;}}
    CONSTANTS
    boolean open,enabled=true; float openK,startK,velocity,startVelocity,alpha=1f; long started; int pickerWidth,triggerOffset,downTarget;
    void setPivotX(float x){}
    void setPivotY(float y){}
    void invalidate(){}
    void postInvalidateOnAnimation(){}
    void removeCallbacks(Object o){}
    void postDelayed(Object o,int ms){}
    Object closeRunnable;
    int getHeight(){return CLOSED_DP+6+RISE_DP;}
    float getAlpha(){return alpha;}
    boolean isEnabled(){return enabled;}
    WIDTH
    EASE
    HIT
    OPEN_METHOD
    RESET
    void draw(){ANIMATION}
    void test(){
        anchored=true;
        updateRecordingFeatures();
        assert shapesEnabled && !dualAllowed;
        MessagesController.effects=true;
        updateRecordingFeatures();
        assert shapesEnabled && dualAllowed;
        secretChat=true;
        updateRecordingFeatures();
        assert !shapesEnabled && !dualAllowed;
        for(int w:new int[]{160,174,240}){
            setPickerWidth(w,0);
            assert pickerWidth==Math.min(w,176);
            assert targetAt(25,85)==TRIGGER && targetAt(25,25)==OUTSIDE;
            setOpen(true);
            draw();
            assert openK==0 && targetAt(25,25)==OUTSIDE;
            SystemClock.now+=40; draw();
            assert openK>0 && openK<1;
            assert ease(openK)>0 && ease(openK)<.1f;
            assert targetAt(145,25)==OUTSIDE;
            SystemClock.now+=90; draw();
            assert targetAt(25,25)==0 && targetAt(145,25)==OUTSIDE;
            float width=44+(pickerWidth-44)*ease(openK);
            for(int j=0;j<4;j++)assert targetAt(3+(j+.5f)*width/4,38)==j;
            SystemClock.now+=196; draw();
            assert openK>1.014f && openK<1.016f;
            SystemClock.now+=330; draw();
            for(int i=0;i<4;i++)assert targetAt(3+(i+.5f)*pickerWidth/4,25)==i;
            assert targetAt(25,85)==TRIGGER;
            assert targetAt(83,85)==OUTSIDE && targetAt(141,85)==OUTSIDE;
            assert targetAt(3+pickerWidth,25)==OUTSIDE;
            setOpen(false);
            SystemClock.now+=50; draw();
            float closing=openK;
            assert closing>0 && closing<1 && targetAt(25,25)==OUTSIDE;
            setOpen(true); draw();
            assert Math.abs(openK-closing)<.001f;
            SystemClock.now+=610; draw();
            assert openK==1;
            resetOpen(); draw();
            assert !open && openK==0;
        }
        setPickerWidth(176,82);
        assert targetAt(107,85)==TRIGGER;
        assert targetAt(49,85)==OUTSIDE && targetAt(165,85)==OUTSIDE;
        setOpen(true);
        SystemClock.now+=130; draw();
        assert targetAt(25,25)==OUTSIDE && targetAt(113,25)==2;
        SystemClock.now+=400; draw();
        for(int i=0;i<4;i++)assert targetAt(25+44*i,25)==i;
        alpha=0;
        assert targetAt(107,81)==OUTSIDE;
    }
    public static void main(String[] args){new ShapeTest().test();}
}
""".replace("FEATURES",body(view,"    private void updateRecordingFeatures()"))
   .replace("CONSTANTS",shape[shape.index("    public static final int CLOSED_DP"):shape.index("    private final Paint stroke")])
   .replace("WIDTH",body(shape,"    public void setPickerWidth("))
   .replace("EASE",body(shape,"    private static float ease("))
   .replace("HIT",body(shape,"    private int targetAt("))
   .replace("OPEN_METHOD",body(shape,"    public void setOpen("))
   .replace("RESET",body(shape,"    public void resetOpen("))
   .replace("ANIMATION",animation))


def test_video_controls_follow_preview_and_visible_buttons(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/InstantCameraView2.java").read_text()
    fire = (JAVA / "org/telegram/ui/Components/VideoMessageViewOnce.java").read_text()
    composer = (JAVA / "org/telegram/ui/Components/ChatActivityEnterView.java").read_text()
    metrics = next(line for line in composer.splitlines() if "static final int VM_ISLAND =" in line)
    assert "lockCy - anchorLoc[1] + dp(ChatActivityEnterView.VM_LOCK_ABOVE_BUTTON)" in source
    assert "AIR_T = 2.4f" in fire and "uRiseScale" not in fire and "FIRE_SCALE" not in fire
    rise = source[source.index("    private static final int FLASH_RISE"):source.index(";",source.index("private static final int FLASH_RISE"))+1]
    place = source[source.index("    private void placeRow()"):source.index("    private boolean isRecordingState()")]
    layout = source[source.index("    private static int cameraControlGap("):
                    source.index("    /** Align the visible controls")]
    finish = source[source.index("    private boolean isSendFinishing()"):
                    source.index("    /** Finishes a requested send")]
    run_java(tmp_path, "ControlTest", """
class ControlTest {
    static final int ISLAND = 44;
    static class ChatActivityEnterView {METRICS}
    static class VideoMessageShapeIsland {static final int RISE_DP=60, OPEN_DP=176;}
    RISE_CONSTANTS
    static int dp(float size) { return (int)Math.ceil(size); }
    static final int GONE=8,VISIBLE=0,CONTAINER_INSET=0;
    static class Box {
        int x,y,bottom,visibility,offset,width,padding,leftPadding,lift;
        void setCompactLift(int value){lift=value;}
        int getPaddingRight(){return padding;}
        int getPaddingLeft(){return leftPadding;}
        void setPadding(int l,int t,int r,int b){leftPadding=l;padding=r;}
        void setTranslationX(int v){x=v;}
        void setTranslationY(int v){y=v;}
        void setPickerWidth(int w,int t){width=w;offset=t;}
        int getVisibility(){return visibility;}
        int getBottom(){return bottom;}
        void offsetTopAndBottom(int d){bottom+=d;}
    }
    Box buttonsLayout=new Box(),flashButton=new Box(),switchCameraButton=new Box(),dualButton=new Box(),
        shapeIsland=new Box(),zoomSlider=new Box(),cameraContainer=new Box();
    boolean useHeartZoom=true,shapesEnabled=true;
    int[] anchorLoc=new int[2];
    int stopY;
    int screenWidth=360;
    int getMeasuredWidth(){return screenWidth;}
    int getMeasuredHeight(){return 800;}
    int getPaddingBottom(){return 0;}
    ControlTest delegate=this;
    boolean getRecordControlsAnchor(int[] a){a[0]=screenWidth-38;a[1]=stopY;return true;}
    void getLocationInWindow(int[] a){a[0]=a[1]=0;}
    PLACE_ROW
    void verifyRow(){
        cameraContainer.bottom=495;
        stopY=710;
        for(int width:new int[]{320,368}){
            screenWidth=width;
            placeRow();
            assert zoomSlider.padding>0;
            assert width-zoomSlider.padding-zoomSlider.leftPadding>=208;
            if(width==368)assert zoomSlider.leftPadding==zoomSlider.padding;
            assert zoomSlider.bottom-zoomSlider.lift==cameraContainer.bottom+100;
            assert zoomSlider.bottom-64-8-32>=cameraContainer.bottom+28;
        }
        screenWidth=360;
        cameraContainer.bottom=395;
        for(int y:new int[]{660,405}){
            stopY=y;
            for(int visibility:new int[]{GONE,VISIBLE}){
                dualButton.visibility=visibility;
                placeRow();
                assert flashButton.x+25==322 && switchCameraButton.x+58==flashButton.x;
                assert shapeIsland.x+shapeIsland.offset+58==switchCameraButton.x;
                assert shapeIsland.width==176 && shapeIsland.x+shapeIsland.width+6<flashButton.x;
                assert buttonsLayout.y+FLASH_RISE+25==stopY;
                assert zoomSlider.bottom<=buttonsLayout.y+3 || zoomSlider.bottom-64>=buttonsLayout.y+50
                    || 360-zoomSlider.padding<=flashButton.x;
                assert zoomSlider.leftPadding==zoomSlider.padding;
                if(y==660)assert zoomSlider.bottom==531;
                if(y==405)assert zoomSlider.bottom<=395;
                assert FLASH_RISE==2*(ISLAND+ChatActivityEnterView.VM_ROW_GAP);
                assert ChatActivityEnterView.VM_LOCK_ABOVE_BUTTON >= 45 + ISLAND/2 + 6;
                assert ChatActivityEnterView.VM_LOCK_ABOVE_BUTTON <= 78;
                float onceCenter=stopY-ISLAND-ChatActivityEnterView.VM_ROW_GAP;
                assert stopY-onceCenter==flashButton.x-switchCameraButton.x;
                assert onceCenter-(buttonsLayout.y+25)==stopY-onceCenter;
            }
        }
    }
    enum State { RECORDING, FINISHING, COMPLETED }
    ControlTest session = this, pendingSend = this;
    ControlTest getStateInfo() { return this; }
    State state = State.FINISHING;
    State getState() { return state; }
    boolean finishRequested = true;
    LAYOUT
    GUARD
    public static void main(String[] args) {
        // A right-aligned group keeps the flip target next to stop even without dual.
        for (int count = 2; count <= 4; count++) {
            int gap = cameraControlGap(284, count);
            assert gap == 14;
            int start = 300 - count * (ISLAND + gap);
            assert start >= 16 && start + (count - 1) * (ISLAND + gap) == 242;
            assert cameraControlGap(count * (ISLAND + 5), count) == 5;
        }
        assert zoomPanelBottom(495, 640) == 631;
        assert zoomPanelBottom(495, 628) == 628;
        assert zoomPanelBottom(410, 450) < 410;
        assert zoomPanelBottom(440, 350) <= 350;
        ControlTest t = new ControlTest();
        t.verifyRow();
        assert t.isSendFinishing();
        t.state = State.RECORDING;
        assert !t.isSendFinishing();
        t.state = State.FINISHING;
        t.pendingSend = null;
        assert !t.isSendFinishing();
    }
}
""".replace("LAYOUT", layout).replace("GUARD", finish.replace("RoundVideoSession.", ""))
   .replace("METRICS",metrics).replace("RISE_CONSTANTS",rise).replace("PLACE_ROW",place))


def test_pinch_continuity_and_ultrawide_range(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/InstantCameraView2.java").read_text()
    helpers = source[source.index("    private static float cameraZoomProgress("):
                     source.index("    private void syncZoomDial(")]
    effort = next(line for line in source.splitlines() if "float ZOOM_GESTURE_EFFORT =" in line)
    sync = source[source.index("    private void syncZoomDial("):source.index("    private float clampDialRatio(")]
    run_java(tmp_path, "ZoomTest", "class ZoomTest {" + effort + helpers + sync + """
    boolean dualOn, held;
    float zoomRatioShown=1f, displayed;
    ZoomTest zoomDial=this;
    float clampDialRatio(float r) { return Math.min(10f, Math.max(.5f, r)); }
    void holdDial(float r) { held=true; displayed=r; }
    void setRatio(float r) { held=false; displayed=r; }
    public static void main(String[] args) {
        ZoomTest ui = new ZoomTest();
        ui.syncZoomDial(.5f, true);
        assert ui.held && ui.displayed == .5f && ui.zoomRatioShown == .5f;
        ui.syncZoomDial(2f, false);
        assert !ui.held && ui.displayed == 2f && ui.zoomRatioShown == 2f;
        assert pinchRatio(3f, 1f) == 3f;
        assert pinchRatio(1f, .8f) < 1f && pinchRatio(1f, 1.2f) > 1f;
        assert cameraZoomProgress(.25f, .5f, 10f) == 0f;
        assert cameraZoomProgress(1f, .5f, 10f) == .5f / 9.5f;
        assert cameraZoomProgress(10f, .5f, 30f) == 9.5f / 29.5f;
        assert cameraZoomProgress(12f, .5f, 10f) == 1f;
        assert cameraZoomProgress(1f, 1f, 1f) == 0f;
    }
}
""")


def test_zoom_lens_selection_and_pause(tmp_path):
    session = ROUND.with_name("RoundVideoSession.java").read_text()
    camera = ROUND.with_name("RoundVideoCameraController.java").read_text()
    defaults = session[session.index("    public static float defaultZoomRatio("):
                       session.index("    private void setScreenFlashEnabled(")]
    pause = session[session.index("        if (!app.exteraless.chats.ChatsConfig.staticZoom.Bool())"):
                    session.index("        createPreviewSnapshot();", session.index("    private void handleRecordingStopped("))]
    wide = camera[camera.index("    private boolean wantsCameraXUltrawide("):
                  camera.index("    private void openCameraXIfReady(")]
    run_java(tmp_path, "RoundVideoSession", """
class RoundVideoSession {
    enum CameraFacing { FRONT, BACK }
    static class ChatsConfig {
        static ChatsConfig startWithWideAngleCamera = new ChatsConfig(), staticZoom = new ChatsConfig();
        boolean enabled;
        boolean Bool() { return enabled; }
    }
    boolean cameraXSeparateUltrawideUnavailable, flashEnabled, flashRestoreAfterSwitch;
    CameraFacing zoomFacing, activeFacing = CameraFacing.BACK;
    float cameraXPendingZoomRatio = Float.NaN, minimumZoomRatio = .5f, maximumZoomRatio = 10f;
    float zoomProgress;
    RoundVideoSession cameraController = this;
    void setTorchEnabled(boolean b) {}
    void setStandbyTorchEnabled(boolean b) {}
    void setScreenFlashEnabled(boolean b) {}
    void setZoom(float p) { zoomProgress = p; }
    static float clamp(float x, float a, float b) { return Math.min(b, Math.max(a, x)); }
    DEFAULTS
    WIDE
    void pause() {
        disableFlash();
        PAUSE
    }
    void verify() {
        assert defaultZoomRatio(CameraFacing.FRONT, .9f, 8f) == .9f;
        assert defaultZoomRatio(CameraFacing.BACK, .5f, 10f) == 1f;
        assert !wantsCameraXUltrawide(CameraFacing.BACK);
        ChatsConfig.startWithWideAngleCamera.enabled = true;
        assert wantsCameraXUltrawide(CameraFacing.BACK);
        assert !wantsCameraXUltrawide(CameraFacing.FRONT);
        zoomFacing = CameraFacing.BACK;
        zoomProgress = .25f;
        ChatsConfig.staticZoom.enabled = true;
        pause();
        assert zoomProgress == .25f && !wantsCameraXUltrawide(CameraFacing.BACK);
        ChatsConfig.staticZoom.enabled = false;
        pause();
        assert zoomProgress == 0f && wantsCameraXUltrawide(CameraFacing.BACK);
        ChatsConfig.startWithWideAngleCamera.enabled = false;
        pause();
        assert zoomProgress == .5f / 9.5f && !wantsCameraXUltrawide(CameraFacing.BACK);
        cameraXPendingZoomRatio = .5f;
        assert wantsCameraXUltrawide(CameraFacing.BACK);
        cameraXSeparateUltrawideUnavailable = true;
        assert !wantsCameraXUltrawide(CameraFacing.BACK);
    }
    public static void main(String[] args) { new RoundVideoSession().verify(); }
}
""".replace("DEFAULTS", defaults).replace("WIDE", wide).replace("PAUSE", pause)
        .replace("app.exteraless.chats.", ""))


def test_main_lens_recovery_is_bounded_and_excludes_explicit_stop(tmp_path):
    source = ROUND.with_name("RoundVideoCameraController.java").read_text()
    retry = source[source.index("    private boolean canRetryMainLens("):source.index("    private void handleActiveCameraXError(")]
    retry = retry.replace("androidx.camera.core.CameraSelector.", "CameraSelector.")
    run_java(tmp_path, "RoundVideoSession", """
class RoundVideoSession {
    enum CameraFacing { BACK, FRONT }
    CameraFacing activeFacing=CameraFacing.BACK, requestedFacing=activeFacing;
    boolean active=true, cameraXConfigured=true, stopping, switchingCamera, cameraXOpening, retriedMainLens, pip;
    long returnedToMainAt=100;
    static class CameraSelector { static final int LENS_FACING_FRONT=0,LENS_FACING_BACK=1; }
    static class CameraXSession {
        static class CameraStateFailure extends Exception { int facing; }
    }
    static class Perf {
        enum RoundEvent { STANDBY_LOSS }
        static void roundEvent(RoundEvent event) {}
    }
    static class SystemClock { static long elapsedRealtimeNanos(){return 900_000_000L;} }
    static class Handler {
        Runnable task;
        boolean postDelayed(Runnable action,long ms){task=action;return true;}
    }
    Handler cameraHandler=new Handler();
    int cameraXGeneration, losses;
    long frame;
    long lastFrameTimeNs(){return frame;}
    void handleActiveCameraXError(Exception error){losses++;}
    record Input(CameraFacing facing){}
    Input cameraXActiveInput=new Input(CameraFacing.BACK), cameraXStandbyInput=new Input(CameraFacing.FRONT);
    RoundVideoSession recorder=this,glProcessor=this;
    boolean isStarted(){return true;}
    boolean isDualPipActive(){return pip;}
    RETRY
    void verify(){
        assert canRetryMainLens(200);
        var error=new CameraXSession.CameraStateFailure();
        assert lostOnlyStandby(error);
        pip=true; assert !lostOnlyStandby(error); pip=false;
        error.facing=1; assert !lostOnlyStandby(error); error.facing=0;
        onCameraXError(error);
        assert cameraXStandbyInput==null && losses==0;
        frame=850_000_000L; cameraHandler.task.run(); assert losses==0;
        frame=100_000_000L; cameraHandler.task.run(); assert losses==1;
        cameraXGeneration++; cameraHandler.task.run(); assert losses==1;
        assert !canRetryMainLens(1101);
        stopping=true; assert !canRetryMainLens(200); stopping=false;
        pip=true; assert !canRetryMainLens(200); pip=false;
        switchingCamera=true; assert !canRetryMainLens(200); switchingCamera=false;
        requestedFacing=CameraFacing.FRONT; assert !canRetryMainLens(200); requestedFacing=activeFacing;
        retriedMainLens=true; assert !canRetryMainLens(200);
    }
    public static void main(String[] args){new RoundVideoSession().verify();}
}
""".replace("RETRY",retry))


def test_camerax_pause_releases_the_segment(tmp_path):
    camera = ROUND.with_name("RoundVideoCameraController.java").read_text()
    stop = camera[camera.index("    boolean stopSegment()"):camera.index("    void release()")]
    teardown = camera[camera.index("    private ArrayList<CameraDevice> releaseSessionsAndSurfaces()"):
                      camera.index("    private void closeCaptureSession()")]
    assert "releaseSessionsAndSurfaces();" in stop and "releaseCameraXSegment();" in teardown
    release = camera[camera.index("    private void releaseCameraXSegment()"):
                     camera.index("    private void closeDevices(")]
    run_java(tmp_path, "Handler", """
class Handler {
    boolean useCameraX = true, cameraXOpening = true, cameraXConfigured = true;
    int cameraXGeneration, rejected, removed, closed;
    float cameraXPendingZoomRatio = .5f;
    Handler cameraHandler = this, mainHandler = this, cameraXPendingStandby = this;
    Handler cameraXActiveInput = this, cameraXStandbyInput = this;
    Runnable cameraXStartTimeout;
    void post(Runnable action) { action.run(); }
    void removeCallbacks(Runnable action) { removed++; }
    void willNotProvideSurface() { rejected++; }
    void closeCameraXOnMainThread() { closed++; }
    RELEASE
    void verify() {
        releaseCameraXSegment();
        assert !cameraXOpening && !cameraXConfigured && cameraXGeneration == 1;
        assert cameraXActiveInput == null && cameraXStandbyInput == null && cameraXPendingStandby == null;
        assert Float.isNaN(cameraXPendingZoomRatio);
        assert rejected == 1 && removed == 1 && closed == 1;
        useCameraX = false;
        releaseCameraXSegment();
        assert rejected == 1 && removed == 1 && closed == 1;
    }
    public static void main(String[] args) { new Handler().verify(); }
}
""".replace("RELEASE", release))


def test_round_preview_resolution_and_delivery(tmp_path):
    controller = ROUND.with_name("RoundVideoCameraController.java").read_text()
    gl = ROUND.with_name("RoundVideoGlProcessor.java").read_text()
    filters = gl[gl.index("    private void setInputTextureFilter(int "):gl.index("    private void drawFrame(boolean ")]
    side = controller[controller.index("    static int previewSide("):controller.index("    private void createRecordingPipeline(")]
    limit = next(line for line in controller.splitlines() if "static final int PREVIEW_SHORT_SIDE =" in line)
    run_java(tmp_path, "PreviewSizeTest", """
class PreviewSizeTest {
    static final int outputSize = 480;
    static class GLES11Ext {static final int GL_TEXTURE_EXTERNAL_OES = 1;}
    static class GLES20 {
        static final int GL_TEXTURE_MIN_FILTER = 1, GL_TEXTURE_MAG_FILTER = 2, GL_LINEAR = 3, GL_NEAREST = 4;
        static int min, mag;
        static void glBindTexture(int type, int id) {min = mag = 0;}
        static void glTexParameteri(int type, int key, int value) {
            if (key == GL_TEXTURE_MIN_FILTER) min = value;
            if (key == GL_TEXTURE_MAG_FILTER) mag = value;
        }
    }
""" + limit + side + filters + """
    public static void main(String[] args) {
        assert previewSide(1050, 1050, true) == 720;
        assert previewSide(1180, 1440, false) == 1080;
        assert previewSide(1050, 1050, false) == 1050;
        assert previewSide(360, 800, true) == 360;
        assert previewSide(780, 500, true) == 500;
        assert previewSide(0, 0, true) == 1;
        var renderer = new PreviewSizeTest();
        renderer.setInputTextureFilter(1, 480);
        assert GLES20.min == GLES20.GL_NEAREST && GLES20.mag == GLES20.GL_LINEAR;
        renderer.setInputTextureFilter(2, 720);
        assert GLES20.min == GLES20.GL_LINEAR && GLES20.mag == GLES20.GL_LINEAR;
    }
}
""")
    preview = gl[gl.index("    private void renderPreview(int "):]
    assert preview.index("previewBacklogged(") < preview.index("drawPreview(")
    assert "previewConsumedNs =" in gl[gl.index("void onPreviewShown("):].split("}", 1)[0]
    new_frame = gl[gl.index("if (!newCameraSessionReady)"):]
    assert new_frame.index("probeCameraFrameMax(") < new_frame.index("captureSwitchFrame(") < new_frame.index("notifySelectedFrame()")
    assert "onCameraSessionConfigured(wasSwitch ? callback::onCameraSwitchFirstFrame : null)" in controller


def test_round_flips_coalesce_taps_until_camera_is_ready(tmp_path):
    src = (JAVA / "org/telegram/ui/Components/InstantCameraView2.java").read_text()
    switch = src[src.index("    private void switchCamera()"):src.index("    private void toggleFlash()")]
    flip = src[src.index("    private void beginCameraFlip("):src.index("    private long getCameraFlipElapsedMs()")]
    assert "resetCameraFlip();" in src[src.index("public void onStateChanged("):src.index("public void onCameraCapabilitiesChanged(")]
    run_java(tmp_path, "FlipTest", """
class FlipTest {
    class RoundVideoSession {
        enum State { RECORDING, PAUSING }
        enum CameraFacing { FRONT, BACK }
        void armFlip() { armed++; }
        void setCameraFacing(CameraFacing target) {
            assert !busy && target != facing;
            busy = true;
            facing = target;
            opens++;
            applyPendingCameraFlip(); // setCameraFacing synchronously publishes the requested side
        }
    }
    static long now = 100;
    static class SystemClock { static long elapsedRealtime() {return now;} }
    static class Perf {
        enum SwitchEvent { TAP, PAIR, DISPATCH, PIP, INTERRUPTED, DROPPED }
        static int[] events = new int[SwitchEvent.values().length];
        static void roundSwitchEvent(SwitchEvent event) { events[event.ordinal()]++; }
        static int completed;
        static void roundSwitch(boolean front, long waitMs, long readyMs) {
            if (completed == 0) assert !front && waitMs == 20 && readyMs == 50;
            if (completed == 1) assert front && waitMs == 60;
            completed++;
        }
    }
    static class FileLog {static void d(String s) {}}
    class Glyph {void spin() {spins++;}}
    Glyph flipGlyph = new Glyph();
    RoundVideoSession session = new RoundVideoSession();
    RoundVideoSession.State state = RoundVideoSession.State.RECORDING;
    RoundVideoSession.CameraFacing facing = RoundVideoSession.CameraFacing.FRONT;
    FlipTest stateInfo = this, capabilities = this;
    RoundVideoSession.State getState() {return state;}
    RoundVideoSession.CameraFacing getRequestedFacing() {return facing;}
    boolean canControlCamera() {return state == RoundVideoSession.State.RECORDING && !busy;}
    boolean cameraFlipQueued, cameraFlipInProgress, cameraFlipSessionReady, cameraFlipFirstFrameReady, busy, dualOn;
    int opens, spins, armed, swaps;
    float pipK;
    long cameraFlipStartedRealtimeMs, queuedFlipTapMs, activeFlipTapMs;
    long getCameraFlipElapsedMs() {return now - cameraFlipStartedRealtimeMs;}
    void updateButtons() {}
    void updateRoundVideoZoomSlider(boolean v) {}
    void startSwap() {swaps++;}
""" + switch + flip.replace("@NonNull ", "") + """
    void configured() {
        cameraFlipSessionReady = true;
        maybeFinishCameraFlip();
        busy = false;
        applyPendingCameraFlip();
    }
    void frame() {
        cameraFlipFirstFrameReady = true;
        maybeFinishCameraFlip();
    }
    void check() {
        switchCamera();
        now = 110;
        switchCamera(); // even a second tap before onCameraSwitchStarted counts
        assert opens == 1 && cameraFlipQueued && spins == 2;
        now = 120;
        beginCameraFlip(facing);
        configured();
        assert opens == 1;
        now = 170;
        frame();
        assert opens == 2 && facing == RoundVideoSession.CameraFacing.FRONT;
        beginCameraFlip(facing);
        switchCamera();
        switchCamera(); // even number of extra taps
        frame();
        configured();
        assert !cameraFlipQueued && opens == 2 && !cameraFlipInProgress;
        switchCamera();
        beginCameraFlip(facing);
        switchCamera();
        frame(); // the other order, no timer needed
        assert opens == 3;
        configured();
        assert opens == 4 && armed == 0 && busy;
        beginCameraFlip(facing);
        switchCamera();
        state = RoundVideoSession.State.PAUSING;
        resetCameraFlip();
        configured();
        frame();
        switchCamera();
        assert !cameraFlipQueued && opens == 4;
        state = RoundVideoSession.State.RECORDING;
        dualOn = true;
        pipK = 1;
        switchCamera();
        assert swaps == 1 && opens == 4;
        assert Perf.completed == 3;
        assert java.util.Arrays.equals(Perf.events, new int[]{8,1,4,1,1,1});
    }
    public static void main(String[] args) {new FlipTest().check();}
}
""")


def test_physical_switch_uses_first_valid_frame_for_both_sinks(tmp_path):
    gl = ROUND.with_name("RoundVideoGlProcessor.java").read_text()
    start = gl.index("            if (switchState != SWITCH_NONE) {", gl.index("drawLiveFlip(cameraTexture, matrix, timestamp);"))
    end = gl.index("            hasCameraFrame = true;",start)
    sinks = gl[gl.index("            if (presentationTime < presentationTimeLimitNs)",end):
               gl.index("        } catch (RuntimeException e)",end)]
    notify = gl[gl.index("    private void renderPreviewAndNotify("):gl.index("    private void renderPreview(int")]
    run_java(tmp_path,"CutTest","""
class CutTest {
    static final int SWITCH_NONE=0, SWITCH_CROSSFADE=2, STARTUP_BLACK_MAX_CHANNEL=3;
    static final long STARTUP_BLACK_TIMEOUT_NS=100000000;
    static class SystemClock {static long elapsedRealtimeNanos(){return 10000;}}
    static class RoundVideoSwitchTimingStore {
        static int recordAndGetAverageMs(int from,int to,int wait){return wait;}
    }
    static class Handler {boolean cancelled; void removeCallbacks(Object task){cancelled=true;}}
    Handler handler=new Handler();
    int switchState=1, switchFromFacing,switchToFacing, encoded,preview,notified;
    boolean switchPreview=true, newCameraSessionReady, hasNewCameraFrame, switchFlips;
    long switchBlackSinceNs,cameraSwitchStartNs,switchStageStartNs,presentationTimeLimitNs=99;
    Object switchFrameRunnable;
    CutTest overlayRenderer=this, diagnostics=this;
    Runnable dualSwitchFrameListener=()->{
        assert preview==7 && encoded==7;
        notified++;
    };
    void log(String s){}
    int probeCameraFrameMax(int texture,float[] m){return texture;}
    void captureSwitchFrame(int texture,float[] m,boolean b){assert texture==7;}
    void finishCameraSwitch(long t){assert handler.cancelled;}
    void submitFrame(long time){encoded=(int)time;}
    void renderPreview(int texture,float[] m){preview=texture;}
    void frame(int cameraTexture){
        float[] matrix=null;
        long presentationTime=cameraTexture;
        SWITCH_BODY
        SINKS
    }
    NOTIFY
    public static void main(String[] args) {
        CutTest c = new CutTest();
        c.frame(5);
        c.newCameraSessionReady=true;
        c.frame(0);
        assert !c.handler.cancelled && c.encoded==0 && c.preview==0 && c.notified==0;
        c.frame(7);
        assert c.switchState==SWITCH_NONE && !c.switchPreview && c.notified==1;
        c.frame(8);
        assert c.encoded==8 && c.preview==8 && c.notified==1;
    }
}
""".replace("SWITCH_BODY",gl[start:end]).replace("SINKS",sinks).replace("NOTIFY",notify.replace("@NonNull ","")))


def test_codec_gap_ignores_first_frame_and_out_of_order_samples(tmp_path):
    codec = ROUND.read_text()
    sample = codec[codec.index("    private void recordSampleStats("):codec.index("    private void logSummary(")]
    run_java(tmp_path, "CodecTiming", """
class CodecTiming {
    static class MediaCodec {
        static final int BUFFER_FLAG_KEY_FRAME=1;
        static class BufferInfo {
            long presentationTimeUs;
            int flags;
            BufferInfo(long pts, int flags) { this.presentationTimeUs=pts; this.flags=flags; }
        }
    }
    long firstVideoPtsUs=Long.MIN_VALUE, lastVideoPtsUs=Long.MIN_VALUE, lastKeyframePtsUs=Long.MIN_VALUE;
    long firstAudioPtsUs=Long.MIN_VALUE, lastAudioPtsUs=Long.MIN_VALUE;
    long maximumVideoGapUs, maximumKeyframeIntervalUs;
    int nonMonotonicVideoPts, nonMonotonicAudioPts, videoKeyframes;
""" + sample.replace("@NonNull ", "") + """
    public static void main(String[] args) {
        var c = new CodecTiming();
        c.recordSampleStats(true, new MediaCodec.BufferInfo(700000,1));
        assert c.maximumVideoGapUs==0;
        c.recordSampleStats(true, new MediaCodec.BufferInfo(716667,0));
        c.recordSampleStats(false, new MediaCodec.BufferInfo(900000,0));
        c.recordSampleStats(true, new MediaCodec.BufferInfo(700000,0));
        assert c.maximumVideoGapUs==16667 && c.nonMonotonicVideoPts==1;
        c.recordSampleStats(true, new MediaCodec.BufferInfo(750000,1));
        assert c.maximumVideoGapUs==33333;
        assert c.maximumKeyframeIntervalUs==50000 && c.videoKeyframes==2;
    }
}
""")


def test_live_flip_reuses_camera_coordinates_and_honors_rotation(tmp_path):
    renderer = ROUND.with_name("RoundVideoOverlayRenderer.java").read_text()
    buffers = renderer[renderer.index("    private static FloatBuffer createBuffer("):renderer.index("    private int getCropSize()")]
    run_java(tmp_path, "Quads", """
import java.nio.*;
class Quads {
    record Size(int getWidth, int getHeight) {}
    CameraQuad cameraQuad, previousQuad;
    Size inputSize;
    int sourceCropSize, displayRotation;
""" + buffers + """
    CameraQuad select(Size size, int crop) {
        inputSize=size;
        sourceCropSize=crop;
        updateCameraTextureBuffers();
        return cameraQuad;
    }
    void check() {
        var front = new Size(1280,720);
        var rear = new Size(1440,1080);
        var a = select(front,720);
        var b = select(rear,960);
        assert a != b && a.normal.isDirect() && b.rotated.isDirect();
        for (int i=0; i<120; i++) {
            assert select(front,720)==a;
            assert select(rear,960)==b;
        }
        assert select(new Size(1440,1080),960)==b;
        var cropped = select(rear,720);
        assert cropped!=b && cropped.normal.get(0)!=b.normal.get(0);
        setDisplayRotation(90);
        var turned = cameraQuad;
        assert turned!=cropped && turned.normal.get(1)!=cropped.normal.get(1);
        assert turned.rotated.get(0)!=turned.normal.get(0);
        setDisplayRotation(450);
        assert cameraQuad==turned;
        setDisplayRotation(0);
        assert cameraQuad==cropped;
    }
    public static void main(String[] args) {new Quads().check();}
}
""")
