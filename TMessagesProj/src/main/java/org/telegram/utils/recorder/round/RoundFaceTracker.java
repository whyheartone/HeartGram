package org.telegram.utils.recorder.round;

import android.graphics.Bitmap;
import android.graphics.PointF;

import com.google.android.gms.vision.Frame;
import com.google.android.gms.vision.face.Face;
import com.google.android.gms.vision.face.FaceDetector;
import com.google.android.gms.vision.face.Landmark;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.DispatchQueue2;

import java.nio.ByteBuffer;

/** One small, upright sample at a time. Detection never blocks the camera or GL threads. */
final class RoundFaceTracker {
    static final int SIZE = 160;
    private final DispatchQueue2 queue = new DispatchQueue2("RoundFaceTracker");
    final ByteBuffer pixels = ByteBuffer.allocateDirect(SIZE * SIZE * 4);
    private final int[] argb = new int[SIZE * SIZE];
    private Bitmap bitmap;
    private FaceDetector detector;
    private volatile boolean busy, failed;
    private volatile Target latest;
    private long lastFrame;
    private final float[] filtered = new float[10];
    private long nextSample;
    private int trackedId = -1;

    record Target(float x, float y, float width, float height, float leftX, float leftY,
                  float rightX, float rightY, float mouthX, float mouthY, long time) {}

    boolean canSample(long now) {
        return !busy && !failed && now >= nextSample;
    }

    Target current(long now) {
        Target result = latest;
        return result != null && now - result.time < 280_000_000L ? result : null;
    }

    // Sample one pose per frame for both surfaces. Suppress jitter without dragging a mask
    // across the picture when the tracked subject changes.
    float[] pose(long now) {
        Target t = current(now);
        if (t == null) {
            lastFrame = 0;
            return null;
        }
        float delta = Math.max(Math.abs(t.x - filtered[0]), Math.abs(t.y - filtered[1]));
        float motion = Math.max(delta, Math.max(Math.abs(t.width - filtered[2]), Math.abs(t.height - filtered[3])));
        motion = Math.max(motion, Math.max(Math.abs(t.leftX - filtered[4]), Math.abs(t.rightX - filtered[6])));
        motion = Math.max(motion, Math.max(Math.abs(t.leftY - filtered[5]), Math.abs(t.rightY - filtered[7])));
        motion = Math.max(motion, Math.max(Math.abs(t.mouthX - filtered[8]), Math.abs(t.mouthY - filtered[9])));
        float mix = lastFrame == 0 || delta > t.width * .35f ? 1f
                : 1f - (float) Math.exp(-(now - lastFrame) / (motion > .025f ? 18_000_000.0 : 42_000_000.0));
        lastFrame = now;
        smoothPair(0, t.x, t.y, mix);
        smoothPair(2, t.width, t.height, mix);
        smoothPair(4, t.leftX, t.leftY, mix);
        smoothPair(6, t.rightX, t.rightY, mix);
        smoothPair(8, t.mouthX, t.mouthY, mix);
        return filtered;
    }

    private void smoothPair(int i, float x, float y, float mix) {
        filtered[i] += (x - filtered[i]) * mix;
        filtered[i + 1] += (y - filtered[i + 1]) * mix;
    }

    void submit(long now) {
        nextSample = now + 65_000_000L;
        busy = true;
        queue.postRunnable(() -> {
            try {
                if (detector == null) {
                    detector = new FaceDetector.Builder(ApplicationLoader.applicationContext)
                            .setMode(FaceDetector.FAST_MODE).setLandmarkType(FaceDetector.ALL_LANDMARKS)
                            .setTrackingEnabled(true).build();
                    bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
                }
                if (!detector.isOperational()) {
                    failed = true;
                    return;
                }
                // OpenGL rows start at the bottom, Android bitmaps at the top.
                pixels.rewind();
                for (int y = SIZE - 1; y >= 0; y--) {
                    for (int x = 0; x < SIZE; x++) {
                        argb[y * SIZE + x] = 0xff000000 | (pixels.get() & 255) << 16
                                | (pixels.get() & 255) << 8 | (pixels.get() & 255);
                        pixels.get();
                    }
                }
                bitmap.setPixels(argb, 0, SIZE, 0, 0, SIZE, SIZE);
                var faces = detector.detect(new Frame.Builder().setBitmap(bitmap).build());
                Face face = null;
                for (int i = 0; i < faces.size(); i++) {
                    Face candidate = faces.valueAt(i);
                    if (trackedId >= 0 && candidate.getId() == trackedId) {
                        face = candidate;
                        break;
                    }
                    if (face == null || candidate.getWidth() > face.getWidth()) face = candidate;
                }
                if (face != null) trackedId = face.getId();
                latest = face == null ? null : locate(face, now);
            } catch (RuntimeException error) {
                failed = true;
                FileLog.e(error);
            } finally {
                busy = false;
            }
        });
    }

    private static Target locate(Face face, long now) {
        PointF p = face.getPosition();
        float w = face.getWidth() / SIZE, h = face.getHeight() / SIZE;
        float x = p.x / SIZE + w / 2, y = 1 - p.y / SIZE - h / 2;
        float lx = x - .19f * w, rx = x + .19f * w, ly = y + .09f * h, ry = ly;
        float mx = x, my = y - .22f * h;
        for (Landmark mark : face.getLandmarks()) {
            float u = mark.getPosition().x / SIZE, v = 1 - mark.getPosition().y / SIZE;
            switch (mark.getType()) {
                case Landmark.RIGHT_EYE -> { lx = u; ly = v; }
                case Landmark.LEFT_EYE -> { rx = u; ry = v; }
                case Landmark.BOTTOM_MOUTH -> { mx = u; my = v + .04f * h; }
            }
        }
        return new Target(x, y, w, h, lx, ly, rx, ry, mx, my, now);
    }

    void release() {
        queue.postRunnable(() -> {
            try {
                if (detector != null) detector.release();
                if (bitmap != null) bitmap.recycle();
            } finally {
                queue.recycle();
            }
        });
    }
}
