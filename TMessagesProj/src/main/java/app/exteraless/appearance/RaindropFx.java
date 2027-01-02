package app.exteraless.appearance;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.ui.ChatBackgroundDrawable;
import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;

import java.util.function.Supplier;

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
            if (mask == 0.0) return half4(0.0);
            float3 field = drop.rgb / max(drop.a, 0.001);
            float2 slope = field.xy - float2(0.5);
            float2 uv = p - float2(slope.x, -slope.y) * size * (0.4 + field.z * 0.6);
            float3 normal = normalize(float3(slope * 2.0, 1.0));
            float3 light = normalize(float3(-1.0, 1.0, 2.0));
            float3 halfway = normalize(light + float3(0.0, 0.0, 1.0));
            float diffuse = clamp(dot(light, normal), 0.0, 1.0);
            float specular = pow(max(dot(normal, halfway), 0.0), 256.0);
            float3 rgb = wallpaper.eval(uv).rgb + (diffuse - 0.82) * 0.38 + specular * 0.85;
            return half4(clamp(rgb, 0.0, 1.0) * mask, mask);
        }
        """;

    // Only the water is shared between chats. Never share wallpaper pixels or drawables.
    private static final RaindropSimulation PANE = new RaindropSimulation();
    private final RaindropSimulation simulation;
    private final Supplier<Drawable> source;
    private final RectF rect = new RectF();
    private final Matrix matrix = new Matrix();
    private final Paint[] inks = new Paint[8];
    private final Paint condensation = new Paint(Paint.FILTER_BITMAP_FLAG);
    private int amount, spread;
    private RuntimeShader shader;
    private RenderNode node;
    private Bitmap map, photo;
    private boolean disabled;

    public RaindropFx(Supplier<Drawable> source, boolean preview) {
        this.source = source;
        simulation = preview ? new RaindropSimulation() : PANE;
    }

    private void init(View host) {
        shader = new RuntimeShader(COMPOSE);
        node = new RenderNode("Raindrop FX");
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
        matrix.setScale(scale, scale);
        film.setLocalMatrix(matrix);
        condensation.setShader(film);
    }

    @Override public boolean draw(View host, Canvas canvas, long now, SeasonalMotion motion, boolean advance) {
        if (disabled || !canvas.isHardwareAccelerated()) return false;
        Drawable drawable = source.get();
        if (drawable instanceof ChatBackgroundDrawable chat) drawable = chat.getDrawable(false);
        Bitmap bitmap = drawable instanceof BitmapDrawable image ? image.getBitmap()
                : drawable instanceof MotionBackgroundDrawable moving ? moving.getBitmap() : null;
        if (bitmap == null || bitmap.isRecycled()) return false;
        int w = host.getWidth(), h = host.getHeight();
        try {
            if (node == null) init(host);
            updateCondensation(motion);
            boolean resized = node.setPosition(0, 0, w, h);
            if (advance || resized || bitmap != photo || !node.hasDisplayList()) {
                Rect bounds = drawable.getBounds();
                float scale = Math.max((float) w / bitmap.getWidth(), (float) h / bitmap.getHeight());
                float left = (w - scale * bitmap.getWidth()) * .5f, top = (h - scale * bitmap.getHeight()) * .5f;
                if (drawable instanceof BitmapDrawable && bounds.width() >= w && bounds.height() >= h
                        && simulation == PANE) {
                    scale = (float) bounds.width() / bitmap.getWidth();
                    left = bounds.left;
                    top = bounds.top;
                }
                matrix.setScale(scale, scale);
                matrix.postTranslate(left, top);
                if (resized || bitmap != photo || !matrix.equals(previous)) {
                    BitmapShader background = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    background.setLocalMatrix(matrix);
                    shader.setInputShader("wallpaper", background);
                    shader.setFloatUniform("size", w, h);
                    node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "drops"));
                    previous.set(matrix);
                    photo = bitmap;
                }
                float unit = AndroidUtilities.density * .15f;
                simulation.update(now, w / unit, h / unit, motion.slope, motion.amount, motion.spread);
                Canvas layer = node.beginRecording();
                try {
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
                } finally {
                    node.endRecording();
                }
            }
            canvas.drawRenderNode(node);
            return true;
        } catch (RuntimeException error) {
            FileLog.e(error);
            disabled = true;
            return false;
        }
    }

    private final Matrix previous = new Matrix();
}
