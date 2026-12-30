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


def test_hd_upload_waits_for_known_file_class(tmp_path):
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
        long limit = 10L * 1024 * 1024;
        var hd = new TelegramRoundVideoUpload(0, false, true);
        hd.onOutputStarted(1, f);
        hd.onBytesAvailable(1, f, 0, limit);
        assert FileLoader.estimates.isEmpty();
        hd.onOutputCompleted(1, f, limit, 20000, true);
        assert FileLoader.estimates.equals(List.of(limit));
        hd.onOutputStarted(2, f);
        hd.onBytesAvailable(2, f, limit, 1);
        assert FileLoader.estimates.equals(List.of(limit, limit + 1));
        hd.onOutputCompleted(2, f, limit + 500, 22000, true);
        assert FileLoader.estimates.size() == 2;
        var standard = new TelegramRoundVideoUpload(0, false, false);
        standard.onOutputStarted(3, f);
        standard.onBytesAvailable(3, f, 0, 100);
        assert FileLoader.estimates.equals(List.of(limit, limit + 1, 1L));
    }
}
""" + bridge)


def test_hd_profile_falls_back_on_unsupported_encoders(tmp_path):
    source = ROUND.with_name("RoundVideoSession.java").read_text()
    profile = source[source.index("    public enum OutputResolution"):source.index("    /** Preferred Camera2")]
    profile += source[source.index("    public static int profileBitrate"):source.index("    /** High-level lifecycle")]
    run_java(tmp_path, "ProfileTest", """
class ProfileTest {
    static class MediaFormat { static String MIMETYPE_VIDEO_AVC = "video/avc"; }
    static class MediaCodecList {
        static int REGULAR_CODECS;
        MediaCodecList(int mode) {}
        MediaCodecInfo[] getCodecInfos() { return new MediaCodecInfo[]{new MediaCodecInfo()}; }
    }
    static class MediaCodecInfo {
        static boolean software, failure;
        boolean isEncoder() { return true; }
        String[] getSupportedTypes() { return new String[]{"video/avc"}; }
        boolean isSoftwareOnly() { return software; }
        MediaCodecInfo getCapabilitiesForType(String mime) {
            if (failure) throw new IllegalArgumentException();
            return this;
        }
        VideoCapabilities getVideoCapabilities() { return new VideoCapabilities(); }
        static class VideoCapabilities {
            boolean areSizeAndRateSupported(int w, int h, int fps) {
                return w == 576 && h == w && fps <= 60;
            }
            VideoCapabilities getBitrateRange() { return this; }
            boolean contains(int rate) { return rate <= 6000000; }
        }
    }
    PROFILE
    public static void main(String[] args) {
        assert OutputResolution.P480.ordinal() == 0 && OutputResolution.P360.ordinal() == 1;
        assert profileBitrate(0, true) == 0;
        assert profileBitrate(1, false) == 2000000 && profileBitrate(1, true) == 3000000;
        assert profileBitrate(2, false) == 3000000 && profileBitrate(2, true) == 4500000;
        for (var output : OutputResolution.values()) assert output.getSize() <= 576;
        assert HdEncoder.probe(90, 6000000) == 0;
        assert HdEncoder.probe(30, 7000000) == 0;
        MediaCodecInfo.software = true;
        assert HdEncoder.probe(30, 4000000) == 0;
        MediaCodecInfo.software = false;
        MediaCodecInfo.failure = true;
        assert HdEncoder.probe(30, 4000000) == 0;
    }
}
""".replace("PROFILE", profile.replace("android.media.", "").replace("android.os.Build.VERSION.SDK_INT", "34")))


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


def test_pinch_continuity_and_ultrawide_range(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/InstantCameraView2.java").read_text()
    helpers = source[source.index("    private static float cameraZoomProgress("):
                     source.index("    private void syncZoomDial(")]
    effort = next(line for line in source.splitlines() if "float ZOOM_GESTURE_EFFORT =" in line)
    run_java(tmp_path, "ZoomTest", "class ZoomTest {" + effort + helpers + """
    public static void main(String[] args) {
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
