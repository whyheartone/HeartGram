package app.heartgram.animations;

import app.heartgram.performance.Perf;

import android.os.Looper;
import android.util.Log;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/** Optional debug kernel. Never wait for library loading on a draw call. */
final class GlowNative {
    private static final int COLD = 0, WARMING = 1, READY = 2, OFF = 3;
    private static final AtomicInteger state = new AtomicInteger(COLD);

    private GlowNative() {}

    // Input is read-only. A true return requires a fully written padded output.
    private static native boolean tryBlur(int[] in, int[] px, int w, int h, int pad);

    static boolean process(int[] in, int[] px, int w, int h, int pad) {
        int current = state.get();
        boolean warmup = current == COLD;
        if (current != READY && (!warmup || Looper.myLooper() == Looper.getMainLooper()
                || !state.compareAndSet(COLD, WARMING))) {
            return false;
        }
        try {
            if (warmup) System.loadLibrary("hg_glow");
            boolean success;
            try (var timing = Perf.GLOW_NATIVE.start()) {
                success = tryBlur(in, px, w, h, pad);
            }
            if (success) {
                if (warmup) {
                    state.set(READY);
                    Log.i("HeartGramGlow", "Rust blur completed first frame");
                }
                return true;
            }
        } catch (LinkageError | SecurityException unavailable) {
            // Missing ABI, symbol, or rejected load: keep the original Java path.
            state.set(OFF);
        }
        if (warmup) state.set(OFF);
        Arrays.fill(px, 0);
        return false;
    }
}
