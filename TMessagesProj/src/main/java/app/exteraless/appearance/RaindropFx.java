package app.exteraless.appearance;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;

/** SardineFish/raindrop-fx, compose.glsl port to AGSL. MIT notice in assets/licenses. */
@androidx.annotation.RequiresApi(33)
public final class RaindropFx implements SeasonalParticles.GlassRenderer {
    private static final String COMPOSE = """
        uniform shader drops;
        uniform shader wallpaper;
        uniform float2 size;
        half4 main(float2 p) {
            float4 drop = drops.eval(p);
            float mask = smoothstep(0.40, 0.92, drop.a);
            half4 base = wallpaper.eval(p);
            if (mask == 0.0) return base;
            float3 field = drop.rgb / max(drop.a, 0.001);
            float2 slope = field.xy - float2(0.5);
            float2 uv = p - float2(slope.x, -slope.y) * size * (0.4 + field.z * 0.6);
            float3 normal = normalize(float3(slope * 2.0, 1.0));
            float3 light = normalize(float3(-1.0, 1.0, 2.0));
            float3 halfway = normalize(light + float3(0.0, 0.0, 1.0));
            float diffuse = clamp(dot(light, normal), 0.0, 1.0);
            float specular = pow(max(dot(normal, halfway), 0.0), 256.0);
            float3 rgb = wallpaper.eval(clamp(uv, float2(0.5), size - 0.5)).rgb;
            // Preserve a soft reflection on dark frames instead of crushing shadows.
            float shade = (diffuse - 0.78) * 0.38;
            rgb += max(shade, 0.0) + min(shade, 0.0) * rgb + specular * 0.85;
            return mix(base, half4(clamp(rgb, 0.0, 1.0), 1.0), half(mask));
        }
        """;

    // Only the water is shared between chats. Never share wallpaper pixels or drawables.
    private static final RaindropSimulation PANE = new RaindropSimulation();
    private final RaindropSimulation simulation;
    private final View background;
    private final RectF rect = new RectF();
    private final Matrix matrix = new Matrix();
    private final Paint[] inks = new Paint[8];
    private final Paint condensation = new Paint(Paint.FILTER_BITMAP_FLAG);
    private int amount, spread;
    private RuntimeShader shader;
    private Canvas layer;
    private Bitmap map, normals;
    private int width, height;
    private boolean applied;
    private boolean disabled;

    public RaindropFx(View background, boolean preview) {
        this.background = background;
        simulation = preview ? new RaindropSimulation() : PANE;
    }

    private void init(View host) {
        shader = new RuntimeShader(COMPOSE);
        map = BitmapFactory.decodeResource(host.getResources(), R.raw.hg_raindrop_fx);
        // Original raindrop-frag.glsl packs the bump map in RG and drop size in B.
        for (int i = 0; i < inks.length; i++) {
            inks[i] = new Paint(Paint.FILTER_BITMAP_FLAG);
            inks[i].setColorFilter(new ColorMatrixColorFilter(new float[]{
                    1,0,0,0,0, 0,1,0,0,0, 0,0,0,0,255f*i/7, 0,0,0,1,0}));
        }
    }

    // The small stationary droplets use the same normal map as the sliding drops.
    // Cache one repeating tile instead of issuing thousands of draw calls every tick.
    private void updateCondensation(SeasonalMotion motion) {
        if (amount == motion.amount && spread == motion.spread) return;
        amount = motion.amount;
        spread = motion.spread;
        int side = 512;
        Bitmap tile = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(tile);
        java.util.Random random = new java.util.Random(3301);
        for (int i = 0; i < amount * 4; i++) {
            float x = random.nextFloat() * side;
            x += (Math.round(x / 64) * 64 - x) * .74f * (1 - spread * .01f);
            float y = random.nextFloat() * side;
            float f = random.nextFloat(), r = 2.5f + 4.5f * f * f;
            rect.set(x - r, y - r, x + r, y + r);
            canvas.drawBitmap(map, null, rect, inks[1]);
        }
        BitmapShader film = new BitmapShader(tile, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR);
        float scale = AndroidUtilities.density * .5f;
        Matrix tileMatrix = new Matrix();
        tileMatrix.setScale(scale, scale);
        film.setLocalMatrix(tileMatrix);
        condensation.setShader(film);
    }

    @Override public void clear() {
        if (applied) background.setRenderEffect(null);
        applied = false;
    }

    @Override public boolean draw(View host, Canvas canvas, long now, SeasonalMotion motion, boolean advance) {
        if (disabled || !canvas.isHardwareAccelerated()) return false;
        int w = host.getWidth(), h = host.getHeight();
        if (applied && !advance && width == w && height == h) return true;
        try {
            if (shader == null) init(host);
            updateCondensation(motion);
            // Only the normal map is rasterized. The GPU samples the actual wallpaper
            // layer, including the video and its filters, without reading TextureView pixels.
            if (w != width || h != height) {
                width = w;
                height = h;
                float scale = Math.min(1f, 1080f / Math.max(w, h));
                normals = Bitmap.createBitmap(Math.round(w * scale), Math.round(h * scale), Bitmap.Config.ARGB_8888);
                layer = new Canvas(normals);
                layer.scale(scale, scale);
                matrix.setScale(1f / scale, 1f / scale);
                shader.setFloatUniform("size", w, h);
            }
            normals.eraseColor(0);
            drawDrops(now, motion);
            BitmapShader drops = new BitmapShader(normals, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            drops.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            drops.setLocalMatrix(matrix);
            shader.setInputBuffer("drops", drops);
            background.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "wallpaper"));
            applied = true;
            return true;
        } catch (RuntimeException error) {
            FileLog.e(error);
            disabled = true;
            return false;
        }
    }

    private void drawDrops(long now, SeasonalMotion motion) {
        float unit = AndroidUtilities.density * .15f;
        simulation.update(now, width / unit, height / unit, motion.slope, motion.amount, motion.spread);
        layer.drawPaint(condensation);
        float angle = (float) -Math.toDegrees(Math.atan(motion.slope));
        for (int i = 0; i < simulation.count(); i++) {
            RaindropSimulation.Drop d = simulation.drops[i];
            if (d.mass <= 0) continue;
            float width = d.width(), rx = width * .64f;
            float ry = rx * (1 + d.spreadY) / (1 + d.spreadX);
            rect.set((d.x - rx) * unit, (d.y - ry) * unit, (d.x + rx) * unit, (d.y + ry) * unit);
            boolean tilt = angle != 0 && ry > rx * 1.04f;
            if (tilt) {
                layer.save();
                layer.rotate(angle, d.x * unit, d.y * unit);
            }
            layer.drawBitmap(map, null, rect, inks[Math.min(7, (int) (width * .07f))]);
            if (tilt) layer.restore();
        }
    }
}
