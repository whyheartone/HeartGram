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
