package app.exteraless.appearance;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import org.telegram.messenger.AndroidUtilities;

/** Condensation and gravity-driven drops. All state is sampled from view drawing time. */
final class GlassRain {
    private static final int SEGMENTS = 12;
    private static final Bitmap[] LENSES = new Bitmap[9];
    private final Paint lens = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint trail = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private final float[] beads, paths;
    private final int limit;
    private int used, pathSize;

    GlassRain(boolean wallpaper) {
        limit = wallpaper ? 240 : 72;
        beads = new float[(limit + limit / 12) * 5];
        paths = new float[limit / 12 * SEGMENTS * 4];
        trail.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < LENSES.length; i++) {
            if (LENSES[i] == null) LENSES[i] = lensBitmap(i);
        }
    }

    private static float sample(int seed) {
        return SeasonalParticles.jitter(seed) + .5f;
    }

    private static float wrap(float x, float width) {
        return x - (float) Math.floor(x / width) * width;
    }

    private void bead(float x, float y, float radius, float stretch, int alpha) {
        beads[used++] = x;
        beads[used++] = y;
        beads[used++] = radius;
        beads[used++] = radius * stretch;
        beads[used++] = alpha;
    }

    void update(int w, int h, long now, SeasonalMotion motion, boolean lite, boolean video) {
        float d = AndroidUtilities.density;
        float area = w / d * (h / d);
        float budget = motion.amount * .01f * (lite ? .4f : video ? .65f : 1f);
        int count = Math.max(4, Math.round(Math.min(limit / 2f, 10 + area / 2300f) * budget));
        float scatter = .06f + .0094f * motion.spread;
        used = pathSize = 0;
        // Neighbours share a patch of glass. Low spread concentrates them around its centre.
        for (int i = 0; i < count; i++) {
            int group = 1001 + i / 5;
            int seed = i * 31 + 79;
            float x = w * wrap(sample(group) + scatter * SeasonalParticles.jitter(seed), 1);
            float y = h * wrap(sample(group + 400) + scatter * SeasonalParticles.jitter(seed + 1), 1);
            int period = 6300 + (int) (sample(seed + 2) * 14300);
            float age = (now % period + (int) (period * sample(seed + 3))) % period / (float) period;
            float size = sample(seed + 4);
            float radius = d * (.56f + 3.9f * size * size * size) * (.66f + .58f * age);
            float fade = Math.min(1, Math.min(age * 8, (1 - age) * 14));
            float stretch = .88f + .25f * sample(seed + 5) + .42f * size * age;
            bead(x, y, radius, stretch, (int) ((115 + 118 * size) * fade));
        }
        int stationary = used;
        int streams = Math.max(1, count / 12);
        for (int i = 0; i < streams; i++) {
            int seed = 3801 + i * 37;
            float size = sample(seed);
            float length = Math.min(.78f * h, (24 + 165 * size * size) * d);
            float travel = h + length + 20 * d;
            int period = Math.max(1500, Math.round(1000 * travel / (d * (48 + 78 * size))));
            long tick = now + (int) (sample(seed + 1) * period);
            int cycle = (int) (tick / period);
            float t = (tick % period) / (float) period;
            // Each run starts almost stuck to the pane, speeds up and slows at a new pinning point.
            int runs = Math.max(1, Math.round(travel / (d * (80 + 65 * sample(seed + 2)))));
            float run = t * runs;
            float f = run - (int) run;
            float y = travel * ((int) run + f * (.12f + .88f * f * (3 - 2 * f))) / runs - 10 * d;
            float step = length / SEGMENTS;
            float slope = motion.slope;
            float margin = 8 * d + Math.abs(slope) * length;
            float lane = sample(851 + i / 3) + scatter * SeasonalParticles.jitter(seed + 3 + cycle);
            float x = wrap(lane * w + y * slope + margin, w + 2 * margin) - margin;
            // Anchor the bends to the pane so the wet track stays still as its tip moves.
            int key = seed + cycle * 101;
            float prevX = x + bend(key, y / step) * d, prevY = y;
            float speed = 4 * f * (1 - f);
            float radius = (1.7f + size * 3.7f) * d;
            // Sample the wet track analytically so reopening a chat at the same tick
            // gives the same drops. Still water adds area but no momentum.
            float initial = radius * radius, mass = initial;
            for (int j = 0; j < stationary; j += 5) {
                float dy = y - beads[j + 1], reach = radius + beads[j + 2];
                if (dy < -reach || dy > length) continue;
                float dx = x - dy * slope + bend(key, beads[j + 1] / step) * d - beads[j];
                if (Math.abs(dx) >= reach) continue;
                float overlap = (1 - Math.abs(dx) / reach) * Math.min(1, 1 + dy / reach) * Math.min(1, 2 * (1 - dy / length));
                mass += beads[j + 2] * beads[j + 3] * overlap * beads[j + 4] / 255f;
                beads[j + 4] *= 1 - overlap;
            }
            mass = Math.min(mass, 3 * initial);
            radius = (float) Math.sqrt(mass);
            speed *= initial / mass;
            bead(prevX, y, radius * (1 - .16f * speed), 1.08f + speed * (.55f + size * .5f), 235);
            for (int k = 1; k <= SEGMENTS; k++) {
                float nextY = y - k * step;
                float nextX = x - k * step * slope + bend(key, nextY / step) * d;
                paths[pathSize++] = prevX;
                paths[pathSize++] = prevY;
                paths[pathSize++] = nextX;
                paths[pathSize++] = nextY;
                prevX = nextX;
                prevY = nextY;
            }
        }
    }

    private static float bend(int seed, float position) {
        int section = (int) Math.floor(position);
        float t = position - section;
        return 2.2f * ((1 - t) * sample(seed + section) + t * sample(seed + section + 1) - .5f);
    }

    SeasonalParticles.Refraction source;

    void draw(Canvas canvas, boolean refract) {
        float d = AndroidUtilities.density;
        if (pathSize > 0) {
            trail.setStrokeWidth(1.1f * d);
            trail.setColor(0x350c1722);
            canvas.drawLines(paths, 0, pathSize, trail);
            canvas.save();
            canvas.translate(.46f * d, 0);
            trail.setStrokeWidth(.48f * d);
            trail.setColor(0x58f1faff);
            canvas.drawLines(paths, 0, pathSize, trail);
            canvas.restore();
        }
        for (int i = 0; i < used; i += 5) {
            float x = beads[i], y = beads[i + 1], rx = beads[i + 2], ry = beads[i + 3];
            bounds.set(x - rx, y - ry, x + rx, y + ry);
            if (refract && source != null && rx >= 2.6f * d) {
                source.drawLens(canvas, x, y, rx, ry, (int) beads[i + 4]);
            }
            lens.setAlpha((int) beads[i + 4]);
            canvas.drawBitmap(LENSES[i / 5 % LENSES.length], null, bounds, lens);
        }
    }

    // Cache small transparent lenses. A dark upper rim, bottom caustic and
    // off-axis specular highlight work over photos and video without a backdrop copy.
    private static Bitmap lensBitmap(int variant) {
        int side = 48;
        float tilt = (variant % 3 - 1) * .14f;
        float taper = (variant / 3) * .13f;
        float highlight = .30f + .24f * sample(variant + 56);
        int[] pixels = new int[side * side];
        for (int i = 0; i < pixels.length; i++) {
            float y = (i / side - 23.5f) / 22;
            float x = ((i % side - 23.5f) / 20 + tilt * y * y) * (1 - taper * y);
            float r = x * x + y * y;
            if (r >= 1) continue;
            float rim = Math.max(0, 1 - 4 * Math.abs(r - .74f));
            float glint = Math.max(0, 1 - (10 + variant) * ((x + highlight) * (x + highlight) + (y + .48f) * (y + .48f)));
            float light = Math.max(0, 1 - 3.2f * Math.abs(r - .52f)) * Math.max(0, y);
            float v = 420 * light + 510 * glint - rim * (135 - 86 * y) - 25;
            int alpha = (int) (Math.min(255, Math.abs(v)) * Math.min(1, 10 * (1 - r)));
            pixels[i] = (alpha << 24) | (v > 0 ? 0xf3fbff : 0x09131f);
        }
        return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888);
    }
}
