package app.exteraless.appearance;

import java.util.Random;

// Android port of SardineFish/raindrop-fx (MIT, see assets/licenses/raindrop-fx.txt).
// Simulation units match the original 60..100 spawn size. Screen Y grows downwards.
final class RaindropSimulation {
    static final class Drop {
        float x, y, mass, density, vx, vy, spreadX, spreadY, resistance, shift, hold, trail;
        int id, parent;

        float width() { return (1 + spreadX) * (float) Math.sqrt(mass) / density; }
        float reach() { return width() * (1 + spreadX) * .16f; }

        void merge(Drop other) {
            float total = mass + other.mass;
            vx = (vx * mass + other.vx * other.mass) / total;
            vy = (vy * mass + other.vy * other.mass) / total;
            mass = total;
            other.mass = 0;
        }
    }

    private final Random random = new Random(7331);
    final Drop[] drops = new Drop[360];
    private int serial, cursor, count;
    private long last;
    private float width, height;

    RaindropSimulation() {
        for (int i = 0; i < drops.length; i++) drops[i] = new Drop();
    }

    private float range(float min, float max) { return min + random.nextFloat() * (max - min); }

    private void spawn(Drop d, float x, float y, float size, float density, int parent) {
        d.x = x;
        d.y = y;
        d.id = ++serial;
        d.parent = parent;
        d.density = density;
        d.mass = size * size * density * density;
        d.vx = d.vy = d.hold = 0;
        d.spreadX = d.spreadY = .5f;
        d.trail = range(20, 30);
    }

    private void seed(Drop d, int spread) {
        float x = random.nextFloat();
        // Keep clusters in fixed lanes when spread is low.
        x = ((int) (x * 9) + .5f + ((x * 9) % 1 - .5f) * (.06f + .0094f * spread)) / 9;
        float size = random.nextFloat();
        spawn(d, x * width, height * random.nextFloat(), 12 + 88 * size * size, 1, 0);
        d.spreadX = d.spreadY = 0;
    }

    void update(long now, float w, float h, float slope, int amount, int spread) {
        int target = Math.min(drops.length, Math.max(12, Math.round(w * h * amount / 7400000f)));
        boolean reset = last == 0 || now < last || width != w || height != h;
        if (!reset && last == now && target == count) return;
        float dt = reset ? 0 : Math.min(64, now - last) * .001f;
        last = now;
        width = w;
        height = h;
        for (int i = reset ? 0 : count; i < target; i++) seed(drops[i], spread);
        count = target;
        float shrink = (float) Math.pow(.01, dt);
        for (int i = 0; i < count; i++) {
            Drop d = drops[i];
            if (d.mass <= 10 * dt || d.y > h + 150) {
                seed(d, spread);
                continue;
            }
            d.mass -= 10 * dt;
            if ((d.hold -= dt) <= 0) {
                d.hold = range(.1f, .4f);
                d.resistance = range(0, 40000);
                d.shift = range(-.1f, .1f);
            }
            d.vy = Math.min(3200, Math.max(0, d.vy + 2400 * (1 - d.resistance / d.mass) * dt));
            d.vx = d.vy * (slope + d.shift);
            d.x = (d.x + d.vx * dt + w) % w;
            d.y += d.vy * dt;
            d.spreadX *= shrink;
            d.spreadY = Math.max(d.spreadY, .3f * (float) Math.atan(d.vy * .005) * 2 / (float) Math.PI) * shrink;
            d.trail -= d.vy * dt;
            if (d.mass > 1000 && d.trail <= 0) {
                d.trail = range(20, 30);
                // Replace a small bead in the fixed pool instead of growing the list.
                cursor = (cursor + 1) % count;
                Drop trail = drops[cursor];
                if (trail == d || trail.mass > 750 || trail.vy > 0) continue;
                float size = d.width() * range(.3f, .5f);
                spawn(trail, d.x + range(-5, 5), d.y - d.width() * .25f, size, .2f, d.id);
                trail.spreadX = .1f;
                trail.spreadY = Math.min(6, d.vy * .006f);
                d.mass -= trail.mass;
            }
        }
        // Bounded pool. Only moving drops need a collision scan.
        for (int i = 0; i < count; i++) {
            Drop d = drops[i];
            if (d.vy == 0 || d.mass <= 0) continue;
            float reach = d.reach();
            for (int j = 0; j < count; j++) {
                Drop other = drops[j];
                if (d == other || other.mass <= 0 || d.parent == other.id || other.parent == d.id
                        || d.parent != 0 && d.parent == other.parent) continue;
                float dx = other.x - d.x, dy = other.y - d.y;
                float distance = reach + other.reach();
                if (dx * dx + dy * dy >= distance * distance) continue;
                if (d.mass < other.mass) {
                    other.merge(d);
                    break;
                }
                d.merge(other);
                reach = d.reach();
            }
        }
    }

    int count() { return count; }
}
