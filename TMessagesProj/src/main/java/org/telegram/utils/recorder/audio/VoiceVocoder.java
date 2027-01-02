package org.telegram.utils.recorder.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Mono PCM16 at 48 kHz. Only slow band envelopes modulate the synthetic carrier. */
public final class VoiceVocoder {
    private static final int[] EDGES = {140, 240, 340, 450, 580, 730, 900, 1100, 1340,
            1630, 1980, 2400, 2910, 3530, 4280, 5200, 6350, 7800};
    private final Band[] bands = new Band[EDGES.length - 1];
    private int seed = (int) System.nanoTime();
    private float oldVoice, olderVoice, oldNoise, olderNoise, phase;

    public VoiceVocoder() {
        for (int i = 0; i < bands.length; i++) bands[i] = new Band(EDGES[i], EDGES[i + 1]);
    }

    public void process(ByteBuffer pcm, int bytes, int mode) {
        if (mode == 0) return;
        float frequency = mode == 1 ? 103f : mode == 2 ? 218f : 0f;
        float pulse = frequency == 0 ? 0 : (float) Math.sqrt(48000 / frequency);
        ByteOrder order = pcm.order();
        pcm.order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i + 1 < bytes; i += 2) {
            float voice = pcm.getShort(i);
            seed = 1664525 * seed + 1013904223;
            float noise = seed * 8.06549e-10f; // unit RMS
            if (frequency != 0) {
                phase += frequency / 48000;
                noise *= .47f;
                if (phase >= 1) {
                    phase -= 1;
                    noise += .87f * pulse;
                }
            }
            float out = 0;
            for (Band band : bands) out += band.sample(voice - olderVoice, noise - olderNoise);
            olderVoice = oldVoice;
            oldVoice = voice;
            olderNoise = oldNoise;
            oldNoise = noise;
            // Periodic excitation can align peaks across bands. Compress only the top 6 dB.
            float peak = Math.abs(out) - 16384f;
            if (peak > 0) out = Math.copySign(16384f + 16383f * peak / (16383f + peak), out);
            pcm.putShort(i, (short) out);
        }
        pcm.order(order);
    }

    private static final class Band {
        final float gain, a, b, level;
        float v1, v2, n1, n2, envelope;

        Band(int low, int high) {
            double omega = 2 * Math.PI * Math.sqrt(low * high) / 48000;
            double alpha = Math.PI * (high - low) / 48000;
            gain = (float) (alpha / (1 + alpha));
            a = (float) (2 * Math.cos(omega) / (1 + alpha));
            b = 2 * gain - 1;
            level = .65f / (float) Math.sqrt(gain);
        }

        float sample(float voiceDiff, float noiseDiff) {
            float v = gain * voiceDiff + a * v1 + b * v2;
            float n = gain * noiseDiff + a * n1 + b * n2;
            v2 = v1;
            v1 = v;
            n2 = n1;
            n1 = n;
            float delta = Math.abs(v) - envelope;
            envelope += delta * (delta > 0 ? .003f : .001f);
            return envelope * n * level;
        }
    }
}
