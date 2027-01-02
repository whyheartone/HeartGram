package app.exteraless.appearance;

import app.heartgram.performance.Perf;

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
    private final SeasonalMotion.Zone zone;
    private SeasonalMotion motion;
    private final Rain rain;
    private final GlassRain glass;
    private GlassRenderer glassRenderer;

    public interface GlassRenderer {
        boolean draw(View host, Canvas canvas, long now, SeasonalMotion motion, boolean advance);
        default void clear() {}
    }

    public void setGlassRenderer(GlassRenderer renderer) {
        if (glassRenderer != null) glassRenderer.clear();
        glassRenderer = renderer;
    }

    public interface Refraction {
        void drawLens(Canvas canvas, float x, float y, float rx, float ry, int alpha);
    }

    public void setRefraction(Refraction source) {
        if (glass != null) glass.source = source;
    }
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
        SeasonalMotion.Zone zone = wallpaper ? SeasonalMotion.Zone.WALLPAPER
                : whiteSnow ? SeasonalMotion.Zone.DRAWER : SeasonalMotion.Zone.HEADER;
        if (current != null && current.kind == kind && current.zone == zone) return current;
        return new SeasonalParticles(kind, zone, whiteSnow);
    }

    private SeasonalParticles(SeasonalEffect kind, SeasonalMotion.Zone zone, boolean whiteSnow) {
        this.kind = kind;
        this.zone = zone;
        wallpaper = zone == SeasonalMotion.Zone.WALLPAPER;
        clock = kind == SeasonalEffect.SNOW ? null : new ViewFrameClock();
        snow = kind == SeasonalEffect.SNOW ? new SnowflakesEffect(wallpaper ? 1 : 0) : null;
        rain = kind == SeasonalEffect.RAIN ? new Rain(wallpaper) : null;
        glass = kind == SeasonalEffect.GLASS ? new GlassRain(wallpaper) : null;
        if (snow != null || rain != null || glass != null) {
            if (snow != null && whiteSnow) snow.setForcedColor(0xffffffff);
            paint = null;
            images = null;
            poses = null;
            transform = null;
            lanePhase = null;
            opacity = null;
            return;
        }
        images = kind == SeasonalEffect.SAKURA ? PETALS : kind == SeasonalEffect.LEAVES ? LEAVES : LIGHTS;
        for (int i = 0; i < images.length; i++) {
            if (images[i] == null) images[i] = sprite(kind, i);
        }
        paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        int limit = wallpaper ? 72 : 24;
        poses = new Matrix[limit];
        transform = new float[9];
        transform[8] = 1;
        lanePhase = new float[wallpaper ? 4 : 6];
        opacity = new int[limit];
    }

    public void draw(View host, Canvas canvas, boolean explicit, boolean video) {
        try (var timing = (wallpaper ? Perf.SEASONAL_WALLPAPER : Perf.SEASONAL_HEADER).start()) {
            draw(host, canvas, explicit, video, SeasonalMotion.get(zone, kind));
        }
    }

    void draw(View host, Canvas canvas, boolean explicit, boolean video, SeasonalMotion settings) {
        boolean changed = motion != settings;
        motion = settings;
        if (snow != null) {
            if (changed) snow.setMotion(motion.angle, motion.amount);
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
        boolean advance = clock.advance(host, now, lite ? 15 : glass != null ? 30 : 60, changed || now < last || w != width || h != height);
        if (advance) {
            float dt = last >= 0 && now > last && now - last < 250 ? Math.min(64, now - last) * .001f : 0f;
            last = now;
            time += dt;
            width = w;
            height = h;
            if (rain != null) rain.update(width, height, now, motion, lite, video);
            else if (glass == null) updateSprites(dt, video);
        }
        if (glass != null) {
            if (glassRenderer != null) {
                if (!lite && glassRenderer.draw(host, canvas, now, motion, advance)) return;
                glassRenderer.clear();
            }
            if (advance) glass.update(width, height, now, motion, lite, video);
            glass.draw(canvas, !lite && !video);
            return;
        }
        if (rain != null) {
            rain.draw(canvas);
            return;
        }
        for (int i = 0; i < count; i++) {
            paint.setAlpha(opacity[i]);
            canvas.drawBitmap(images[i % images.length], poses[i], paint);
        }
    }

    private void updateSprites(float dt, boolean video) {
        float unit = AndroidUtilities.density;
        float area = width * (float) height / (unit * unit);
        // Keep each lane populated even after a long run. Independent per-sprite
        // velocities used to bunch up, especially with just a handful over video.
        final int lanes = lanePhase.length;
        final float budget = lite ? .52f : video ? .86f : 1f;
        final float perSprite = kind == SeasonalEffect.LEAVES ? 11400f : 9900f;
        final int minRows = wallpaper ? (lite ? 3 : 5) : 1;
        final int base = lanes * Math.min(poses.length / (2 * lanes),
                Math.max(minRows, Math.round(area * budget / (perSprite * lanes))));
        count = Math.max(1, Math.round(base * motion.amount / 100f));
        float span = height + 40 * unit;
        for (int lane = 0; lane < lanes; lane++) {
            float depth = ((lane * 7 + 3) % 11) * .1f;
            float speed = kind == SeasonalEffect.FIREFLIES ? 6 + depth * 6 : 27 + depth * 24;
            lanePhase[lane] = (lanePhase[lane] + dt * unit * speed / span) % 1f;
        }
        for (int i = 0; i < count; i++) {
            int rows = (count + lanes - 1 - i % lanes) / lanes;
            layout(i, unit, span, rows);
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
        float laneWidth = width / (float) Math.min(lanes, count);
        float drift = Math.min(unit * 19, laneWidth * .19f);
        float x = laneWidth * (lane + .5f + ((seed >>> 16) / 65536f - .5f) * .48f)
                + drift * (wave + .75f * (float) Math.sin(.31f * time + phase * 4));
        float stagger = .15f + .7f * ((lane * .618034f + .25f) % 1f);
        float progress = (lanePhase[lane] + (i / lanes + stagger + .3f * (phase - .5f)) / rows) % 1f;
        float y = (light ? 1f - progress : progress) * span - 20 * unit
                + unit * (light ? 8 : 3) * (float) Math.cos(sway * 1.7);
        if (motion.angle != 0) {
            // Shear the lanes by distance travelled. Wrap beyond the visible edge.
            x = wrap(x + (progress - .5f) * span * motion.slope + side, width + 2 * side) - side;
        }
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

    private static float wrap(float value, float period) {
        return value - (float) Math.floor(value / period) * period;
    }

    // Both rain styles sample stable offsets in [-.5, .5).
    static float jitter(int seed) {
        seed = (seed ^ (seed >>> 16)) * 0x7feb352d;
        seed = (seed ^ (seed >>> 15)) * 0x846ca68b;
        return ((seed ^ (seed >>> 16)) >>> 8) * (1f / 16777216f) - .5f;
    }

    // A view owns its buffers, but all chats sample the same field at a given
    // drawing time. No retained views, generator state or per-drop frame objects.
    private static final class Rain {
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[][] lines;
        private final float[][] glints;
        private final int[] used = new int[3];
        private boolean highlights;

        Rain(boolean wallpaper) {
            // At 200% split 192 drops (72 in small surfaces) between depth planes.
            int middle = wallpaper ? 64 : 24;
            lines = new float[][] {new float[middle * 6], new float[middle * 4], new float[middle * 2]};
            glints = wallpaper ? new float[][] {new float[lines[1].length], new float[lines[2].length]} : null;
            stroke.setStrokeCap(Paint.Cap.ROUND);
        }

        void update(int w, int h, long drawingTime, SeasonalMotion motion, boolean lite, boolean video) {
            float unit = AndroidUtilities.density;
            float budget = lite ? .52f : video ? .82f : 1f;
            int base = Math.min(lines[1].length / 8, Math.max(lite ? 2 : 4,
                    Math.round(w * (float) h * budget / (unit * unit * 12000f))));
            int middle = Math.max(1, Math.round(base * motion.amount / 100f));
            float spread = motion.spread * .01f;
            float margin = 30 * unit, span = h + margin * 2;
            float side = unit * (2f + 31f * Math.abs(motion.slope)), across = w + side * 2;
            float reference = glints != null ? 860f : 220f;
            float streakSpan = Math.max(.60f * unit * reference, Math.min(1.25f * unit * reference, span));
            highlights = glints != null && !lite && !video;
            // Keep the user's angle as the prevailing wind. The tangent of
            // the lateral displacement sets the streak direction, even at 0°.
            double t = drawingTime * .001;
            float wind = motion.slope / (1f + Math.abs(motion.slope));
            float gust = wind * (float) (.14 * Math.cos(.8 * t) + .032 * Math.cos(1.9 * t));
            float slope = motion.slope - wind * (float) (.112 * Math.sin(.8 * t) + .0608 * Math.sin(1.9 * t));
            for (int layer = 0; layer < lines.length; layer++) {
                float[] batch = lines[layer];
                float[] heads = highlights && layer > 0 ? glints[layer - 1] : null;
                int count = layer == 0 ? middle + middle / 2 : layer == 1 ? middle : (middle + 1) / 2;
                // A fixed traversal period prevents a one-pixel resize (IME,
                // insets) multiplying into a different cycle at high uptime.
                double rate = (layer == 0 ? 265 : layer == 1 ? 455 : 690) / (double) reference;
                int at = 0;
                for (int start = 0; start < count; start += 3) {
                    int group = start / 3 + layer * 97 + 1;
                    double frequency = rate * (1f + .32f * jitter(group));
                    float velocity = span * (float) frequency;
                    // Use doubles for uptime so long-running phones don't lose
                    // sub-frame motion. No integration step or catch-up loop.
                    double fall = t * frequency + group * .41421356237;
                    int end = Math.min(start + 3, count);
                    for (int i = start; i < end; i++) {
                        int seed = group * 31 + i;
                        float dx = jitter(seed);
                        float dy = jitter(seed + 1009);
                        double progress = fall + dy * (18 * unit + spread * h) / span;
                        int cycle = (int) Math.floor(progress);
                        float y = (float) (progress - cycle) * span - margin;
                        float lane = .5f + jitter(group + cycle * 0x9e3779b9);
                        float x = wrap(across * lane + dx * (12 * unit + spread * w)
                                + (y - h * .5f) * motion.slope + velocity * gust, across) - side;
                        float length = streakSpan * (float) frequency * (.021f + .012f * jitter(seed + 2053));
                        float endX = x + length * slope;
                        float endY = y + length;
                        if (heads != null) {
                            heads[at] = x + .72f * length * slope;
                            heads[at + 1] = y + .72f * length;
                            heads[at + 2] = endX;
                            heads[at + 3] = endY;
                        }
                        batch[at++] = x;
                        batch[at++] = y;
                        batch[at++] = endX;
                        batch[at++] = endY;
                    }
                }
                used[layer] = at;
            }
        }

        void draw(Canvas canvas) {
            stroke.setColor(0xffafcfe6);
            for (int layer = 0; layer < lines.length; layer++) {
                stroke.setStrokeWidth(AndroidUtilities.density * (.50f + .29f * layer));
                stroke.setAlpha(58 + layer * 26);
                canvas.drawLines(lines[layer], 0, used[layer], stroke);
            }
            if (highlights) {
                stroke.setColor(0xfff1faff);
                for (int layer = 1; layer < lines.length; layer++) {
                    stroke.setStrokeWidth(AndroidUtilities.density * (layer == 1 ? .85f : 1.24f));
                    stroke.setAlpha(layer == 1 ? 75 : 125);
                    canvas.drawLines(glints[layer - 1], 0, used[layer], stroke);
                }
            }
        }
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
