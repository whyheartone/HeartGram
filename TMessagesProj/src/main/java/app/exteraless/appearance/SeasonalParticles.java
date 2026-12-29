package app.exteraless.appearance;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;
import org.telegram.ui.Components.SnowflakesEffect;

import app.heartgram.HeartGramPrefs;

/** UI-thread renderer. Sprite shapes and drift follow HeartGram Desktop's WallpaperSnow. */
public final class SeasonalParticles {
    private static final int[] PINK = {0xffffb2cc, 0xffffd5e0, 0xfff98fab};
    private static final int[] AMBER = {0xffed8044, 0xffffbe43, 0xffd95338};
    private static final int[] MAPLE = {5,-12, 10,-15, 8,-3, 17,-10, 17,-4, 23,-4,
            18,3, 21,5, 10,11, 12,16, 0,13};
    private static final Bitmap[] PETALS = new Bitmap[3], LEAVES = new Bitmap[3], LIGHTS = new Bitmap[1];

    private final SeasonalEffect kind;
    private final SnowflakesEffect snow;
    private final Paint paint;
    private final Bitmap[] images;
    private final Matrix[] poses;
    private final float[] distance;
    private final int[] opacity;
    private final float[] transform;
    private long last = -1, next;
    private long checkPowerAt;
    private boolean lite;
    private View pending;
    private final Runnable tick = () -> {
        View host = pending;
        pending = null;
        if (host != null && host.isShown() && host.getWindowVisibility() == View.VISIBLE) host.invalidate();
    };
    private int width, height, count;
    private float time;

    public static SeasonalParticles obtain(SeasonalParticles current, SeasonalEffect kind,
                                            boolean wallpaper, boolean whiteSnow) {
        if (kind == SeasonalEffect.OFF) return null;
        if (current != null && current.kind == kind) return current;
        return new SeasonalParticles(kind, wallpaper, whiteSnow);
    }

    private SeasonalParticles(SeasonalEffect kind, boolean wallpaper, boolean whiteSnow) {
        this.kind = kind;
        if (kind == SeasonalEffect.SNOW) {
            snow = new SnowflakesEffect(wallpaper ? 1 : 0);
            if (whiteSnow) snow.setForcedColor(0xffffffff);
            paint = null;
            images = null;
            poses = null;
            transform = null;
            distance = null;
            opacity = null;
            return;
        }
        snow = null;
        images = kind == SeasonalEffect.SAKURA ? PETALS : kind == SeasonalEffect.LEAVES ? LEAVES : LIGHTS;
        for (int i = 0; i < images.length; i++) {
            if (images[i] == null) images[i] = sprite(kind, i);
        }
        paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        int limit = wallpaper ? 36 : 12;
        poses = new Matrix[limit];
        transform = new float[9];
        transform[8] = 1;
        distance = new float[limit];
        opacity = new int[limit];
    }

    public void draw(View host, Canvas canvas, boolean explicit, boolean video) {
        if (!host.isShown() || host.getWindowVisibility() != View.VISIBLE) return;
        if (snow != null) {
            snow.onDraw(host, canvas, explicit, video);
            return;
        }
        int w = host.getWidth(), h = host.getHeight();
        if (w <= 0 || h <= 0) return;
        // Use the display frame clock, shared by normal, blur and transition passes.
        // An integer number of vsyncs avoids alternating short and long steps at 90 Hz.
        long now = host.getDrawingTime();
        float rate = Math.max(30f, AndroidUtilities.screenRefreshRate);
        float frame = 1000f / rate;
        if (now >= next || now < last || w != width || h != height) {
            if (now >= checkPowerAt || now < last) {
                lite = !LiteMode.isEnabled(LiteMode.FLAG_CHAT_BACKGROUND)
                        || HeartGramPrefs.weakDeviceMode() || HeartGramPrefs.reduceHeavyEffects();
                checkPowerAt = now + 1000;
            }
            int frames = Math.max(1, Math.round(Math.round(rate) / (lite ? 15f : 60f)));
            float dt = last >= 0 && now > last && now - last < 250 ? Math.min(64, now - last) * .001f : 0f;
            last = now;
            next = now + Math.round((frames - .25f) * frame);
            time += dt;
            width = w;
            height = h;
            float unit = AndroidUtilities.density;
            float area = w * (float) h / (unit * unit);
            int base = Math.max(8, Math.round(area / 16000f));
            float density = kind == SeasonalEffect.LEAVES ? .6f : .8f;
            count = Math.min(poses.length, Math.max(2, Math.round(base * density * (lite ? .4f : video ? .65f : 1f))));
            for (int i = 0; i < count; i++) layout(i, unit, dt);
        }
        if (pending == null) {
            // Queue before the target vsync. Re-arm even if an early frame reused the poses.
            pending = host;
            long delay = next - now <= frame ? 0 : Math.max(0L, next - SystemClock.uptimeMillis() - (long) (frame * .45f));
            host.postOnAnimationDelayed(tick, delay);
        }
        for (int i = 0; i < count; i++) {
            paint.setAlpha(opacity[i]);
            canvas.drawBitmap(images[i % images.length], poses[i], paint);
        }
    }

    private void layout(int i, float unit, float dt) {
        int seed = (i + 71) * 0x9e3779b1;
        float depth = ((seed >>> 8) & 255) / 255f;
        float phase = (seed & 255) / 256f;
        float sway = time * (.65f + .52f * depth) + i * 2.4f;
        boolean light = kind == SeasonalEffect.FIREFLIES;
        float side = unit * ((kind == SeasonalEffect.SAKURA ? 10 : 14) + depth * 8);
        float span = height + 2 * side;
        if (poses[i] == null) {
            poses[i] = new Matrix();
            distance[i] = span * phase;
        }
        distance[i] = (distance[i] + dt * unit * (light ? 5 + depth * 6 : 24 + depth * 34)) % span;
        float wave = (float) Math.sin(sway);
        float x = width * ((seed >>> 16) / 65536f)
                + unit * (19 * wave + 21 * (float) Math.sin(.31f * time + phase * 4));
        float y = (light ? span - distance[i] : distance[i]) - side
                + unit * (light ? 10 : 3) * (float) Math.cos(sway * 1.7);
        float tilt = light ? 1f : 1f - .64f * wave * wave;
        opacity[i] = (int) (light ? 150 + 95 * wave : 140 + 82 * depth);
        // Combine scale, rotation about the sprite centre and translation in one matrix write.
        double angle = Math.toRadians(78 * wave + i * 47);
        float c = (light ? 1f : (float) Math.cos(angle)) * side / 48;
        float s = (light ? 0f : (float) Math.sin(angle)) * side / 48;
        transform[0] = c * tilt;
        transform[1] = -s;
        transform[2] = x - 24 * (transform[0] - s);
        transform[3] = s * tilt;
        transform[4] = c;
        transform[5] = y - 24 * (transform[3] + c);
        poses[i].setValues(transform);
    }

    private static Bitmap sprite(SeasonalEffect kind, int variant) {
        Bitmap image = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.translate(24, 24);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path path = new Path();
        if (kind == SeasonalEffect.SAKURA) {
            path.moveTo(0, 21);
            path.cubicTo(-18, 11, -20, -14, -4, -21);
            path.lineTo(0, -14);
            path.lineTo(5, -21);
            path.cubicTo(21, -13, 15, 12, 0, 21);
            paint.setShader(new LinearGradient(0, -20, 0, 20, 0xffffe8f0, PINK[variant], Shader.TileMode.CLAMP));
            canvas.drawPath(path, paint);
        } else if (kind == SeasonalEffect.LEAVES) {
            path.moveTo(0, -22);
            for (int i = 0; i < MAPLE.length; i += 2) path.lineTo(MAPLE[i], MAPLE[i+1]);
            for (int i = MAPLE.length - 4; i >= 0; i -= 2) path.lineTo(-MAPLE[i], MAPLE[i+1]);
            path.close();
            paint.setColor(AMBER[variant]);
            canvas.drawPath(path, paint);
            paint.setColor(0xb4843b1c);
            paint.setStrokeWidth(2);
            paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(1, 21, 0, -11, paint);
            canvas.drawLine(0, 8, 12, 0, paint);
            canvas.drawLine(0, 8, -12, 0, paint);
        } else {
            paint.setShader(new RadialGradient(0, 0, 24, 0xffffda45, 0x00ffca28, Shader.TileMode.CLAMP));
            canvas.drawCircle(0, 0, 24, paint);
            paint.setShader(null);
            paint.setColor(0xfffffbc1);
            canvas.drawCircle(0, 0, 4, paint);
        }
        return image;
    }
}
