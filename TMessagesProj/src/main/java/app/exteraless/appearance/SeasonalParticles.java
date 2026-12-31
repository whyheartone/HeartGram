package app.exteraless.appearance;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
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
    private final boolean wallpaper;
    private final SnowflakesEffect snow;
    private final Paint paint;
    private final Bitmap[] images;
    private final Matrix[] poses;
    private final float[] lanePhase;
    private final int[] opacity;
    private final float[] transform;
    private final ViewFrameClock clock;
    private long last = -1;
    private long checkPowerAt;
    private boolean lite;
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
        this.wallpaper = wallpaper;
        if (kind == SeasonalEffect.SNOW) {
            clock = null;
            snow = new SnowflakesEffect(wallpaper ? 1 : 0);
            if (whiteSnow) snow.setForcedColor(0xffffffff);
            paint = null;
            images = null;
            poses = null;
            transform = null;
            lanePhase = null;
            opacity = null;
            return;
        }
        snow = null;
        clock = new ViewFrameClock();
        images = kind == SeasonalEffect.SAKURA ? PETALS : kind == SeasonalEffect.LEAVES ? LEAVES : LIGHTS;
        for (int i = 0; i < images.length; i++) {
            if (images[i] == null) images[i] = sprite(kind, i);
        }
        paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        int limit = wallpaper ? 36 : 12;
        poses = new Matrix[limit];
        transform = new float[9];
        transform[8] = 1;
        lanePhase = new float[wallpaper ? 4 : 6];
        opacity = new int[limit];
    }

    public void draw(View host, Canvas canvas, boolean explicit, boolean video) {
        if (snow != null) {
            snow.onDraw(host, canvas, explicit, video);
            return;
        }
        if (!host.isShown() || host.getWindowVisibility() != View.VISIBLE) return;
        int w = host.getWidth(), h = host.getHeight();
        if (w <= 0 || h <= 0) return;
        long now = host.getDrawingTime();
        if (now >= checkPowerAt || now < last) {
            lite = !LiteMode.isEnabled(LiteMode.FLAG_CHAT_BACKGROUND)
                    || HeartGramPrefs.weakDeviceMode() || HeartGramPrefs.reduceHeavyEffects();
            checkPowerAt = now + 1000;
        }
        if (clock.advance(host, now, lite ? 15 : 60, now < last || w != width || h != height)) {
            float dt = last >= 0 && now > last && now - last < 250 ? Math.min(64, now - last) * .001f : 0f;
            last = now;
            time += dt;
            width = w;
            height = h;
            float unit = AndroidUtilities.density;
            float area = w * (float) h / (unit * unit);
            // Keep each lane populated even after a long run. Independent per-sprite
            // velocities used to bunch up, especially with just a handful over video.
            final int lanes = lanePhase.length;
            final float budget = lite ? .52f : video ? .86f : 1f;
            final float perSprite = kind == SeasonalEffect.LEAVES ? 11400f : 9900f;
            final int minRows = wallpaper ? (lite ? 3 : 5) : 1;
            final int rows = Math.min(poses.length / lanes,
                    Math.max(minRows, Math.round(area * budget / (perSprite * lanes))));
            count = rows * lanes;
            float span = height + 40 * unit;
            for (int lane = 0; lane < lanes; lane++) {
                float depth = ((lane * 7 + 3) % 11) * .1f;
                float speed = kind == SeasonalEffect.FIREFLIES ? 6 + depth * 6 : 27 + depth * 24;
                lanePhase[lane] = (lanePhase[lane] + dt * unit * speed / span) % 1f;
            }
            for (int i = 0; i < count; i++) layout(i, unit, span, rows);
        }
        for (int i = 0; i < count; i++) {
            paint.setAlpha(opacity[i]);
            canvas.drawBitmap(images[i % images.length], poses[i], paint);
        }
    }

    private void layout(int i, float unit, float span, int rows) {
        final int lanes = lanePhase.length, lane = i % lanes;
        final int seed = (i + 71) * 0x9e3779b1;
        float depth = ((seed >>> 8) & 255) / 255f;
        float phase = (seed & 255) / 256f;
        float sway = time * (.65f + .52f * depth) + i * 2.4f;
        boolean light = kind == SeasonalEffect.FIREFLIES;
        float side = unit * ((kind == SeasonalEffect.SAKURA ? 11 : 14) + depth * 8);
        if (poses[i] == null) poses[i] = new Matrix();
        float wave = (float) Math.sin(sway);
        float laneWidth = width / (float) lanes;
        float drift = Math.min(unit * 19, laneWidth * .19f);
        float x = laneWidth * (lane + .5f + ((seed >>> 16) / 65536f - .5f) * .48f)
                + drift * (wave + .75f * (float) Math.sin(.31f * time + phase * 4));
        float stagger = .15f + .7f * ((lane * .618034f + .25f) % 1f);
        float progress = (lanePhase[lane] + (i / lanes + stagger + .3f * (phase - .5f)) / rows) % 1f;
        float y = (light ? 1f - progress : progress) * span - 20 * unit
                + unit * (light ? 8 : 3) * (float) Math.cos(sway * 1.7);
        float tilt = light ? 1f : 1f - .52f * wave * wave;
        opacity[i] = (int) (light ? 170 + 72 * wave : 155 + 75 * depth);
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
