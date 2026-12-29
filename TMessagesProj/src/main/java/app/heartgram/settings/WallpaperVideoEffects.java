package app.heartgram.settings;

import android.annotation.TargetApi;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ColorSpace;
import android.graphics.HardwareRenderer;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RenderNode;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.view.TextureView;
import android.view.View;

import org.telegram.messenger.R;

/** Effects affect the wallpaper layer only. Animated frames never cross the CPU/GPU boundary. */
final class WallpaperVideoEffects {
    private static final int[] LABEL = {
            R.string.HGVideoFxOriginal, R.string.HGVideoFxMono, R.string.HGVideoFxWarm, R.string.HGVideoFxCold,
            R.string.HGVideoFxFilm, R.string.HGVideoFxSepia, R.string.HGVideoFxDuo, R.string.HGVideoFxMidnight,
            R.string.HGVideoFxAscii, R.string.HGVideoFxTerminal, R.string.HGVideoFxPixel, R.string.HGVideoFxPrint,
            R.string.HGVideoFxDither, R.string.HGVideoFxCRT, R.string.HGVideoFxNeon, R.string.HGVideoFxRGB,
            R.string.HGVideoFxInk, R.string.HGVideoFxPoster,
    };
    static final int COUNT = LABEL.length;
    private static final int FIRST_SHADER = 8;

    static int count() { return Build.VERSION.SDK_INT >= 33 ? COUNT : FIRST_SHADER; }
    static int label(int id) { return LABEL[id]; }

    private static final float[][] COLORS = {
        {1,0,0,0, 0,1,0,0, 0,0,1,0},
        {.213f,.715f,.072f,0, .213f,.715f,.072f,0, .213f,.715f,.072f,0},
        {1.09f,.09f,0,7, 0,.92f,.04f,1, .06f,0,.79f,6},
        {.79f,.06f,0,1, 0,.96f,.06f,5, 0,.12f,1.04f,9},
        {.86f,.08f,0,14, .02f,.84f,.06f,12, .05f,.04f,.73f,23},
        {.393f,.769f,.189f,0, .349f,.686f,.168f,0, .272f,.534f,.131f,0},
        {.18f,.61f,.06f,33, .13f,.46f,.05f,14, .13f,.45f,.05f,75},
        {.09f,.28f,.03f,5, .15f,.52f,.05f,12, .19f,.63f,.06f,36},
    };

    private static ColorMatrixColorFilter color(int id, float amount) {
        float[] preset = COLORS[id];
        float[] values = new float[20];
        for (int i = 0; i < 12; i++) {
            float base = COLORS[0][i];
            values[i / 4 * 5 + (i % 4 == 3 ? 4 : i % 4)] = base + (preset[i] - base) * amount;
        }
        values[18] = 1;
        return new ColorMatrixColorFilter(values);
    }

    // A TextureView already has a hardware layer. Apply the matrix there instead of
    // rasterizing a second, screen-sized layer on each frame. Spatial shaders still
    // need the parent node so they see the final crop in screen coordinates.
    static void applyVideo(TextureView texture, View layer, WallpaperVideoEdit edit) {
        int id = edit.intensity() == 0 || edit.effect() >= count() ? 0 : edit.effect();
        if (id >= FIRST_SHADER) {
            texture.setLayerPaint(null);
            apply(layer, edit);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33) layer.setRenderEffect(null);
        Paint paint = null;
        if (id != 0) {
            paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            paint.setColorFilter(color(id, edit.intensity() / 100f));
        }
        texture.setLayerPaint(paint);
    }

    static void apply(View layer, WallpaperVideoEdit edit) {
        int id = edit.effect() < count() && edit.intensity() != 0 ? edit.effect() : 0;
        float amount = edit.intensity() / 100f;
        if (Build.VERSION.SDK_INT >= 31) {
            if (id >= FIRST_SHADER && Build.VERSION.SDK_INT >= 33) {
                try {
                    Effects33.apply(layer, id, amount);
                    return;
                } catch (IllegalArgumentException | IllegalStateException unsupported) {
                    id = 0;
                }
            }
            layer.setRenderEffect(id == 0 ? null : RenderEffect.createColorFilterEffect(color(id, amount)));
        } else {
            Paint paint = null;
            if (id != 0) {
                paint = new Paint();
                paint.setColorFilter(color(id, amount));
            }
            layer.setLayerType(id == 0 ? View.LAYER_TYPE_NONE : View.LAYER_TYPE_HARDWARE, paint);
        }
    }

    /** Worker-only. Called for small thumbnails and once per selected still, never per video frame. */
    static Bitmap still(Bitmap source, WallpaperVideoEdit edit) {
        int id = edit.effect();
        if (id == 0 || id >= count() || edit.intensity() == 0 || source == null) return source;
        try {
            float amount = edit.intensity() / 100f;
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            if (id >= FIRST_SHADER && Build.VERSION.SDK_INT >= 33) {
                Bitmap result = Effects33.render(source, id, 1, amount);
                return result != null ? result : source;
            }
            paint.setColorFilter(color(id, amount));
            Bitmap image = Bitmap.createBitmap(source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(image);
            canvas.drawBitmap(source, 0, 0, paint);
            return image;
        } catch (RuntimeException | OutOfMemoryError unavailable) {
            return source;
        }
    }

    static Bitmap[] samples(Bitmap tiny) {
        Bitmap[] result = new Bitmap[count()];
        for (int i = 0; i < FIRST_SHADER; i++) result[i] = still(tiny, WallpaperVideoEdit.DEFAULT.withEffect(i, 100));
        if (Build.VERSION.SDK_INT >= 33) {
            // Batch the ten shader thumbnails into one small GPU submission and readback.
            Bitmap strip = null;
            try {
                strip = Effects33.render(tiny, FIRST_SHADER, COUNT - FIRST_SHADER, 1f);
                if (strip != null) {
                    int w = tiny.getWidth();
                    for (int i = FIRST_SHADER; i < COUNT; i++) {
                        result[i] = Bitmap.createBitmap(strip, (i - FIRST_SHADER) * w, 0, w, tiny.getHeight());
                    }
                }
            } catch (RuntimeException | OutOfMemoryError unavailable) {
                // A failed readback can use the regular view effect on just those tiles.
            } finally {
                if (strip != null) strip.recycle();
            }
        }
        return result;
    }

    @TargetApi(33)
    private static class Effects33 {
        // The shader is compiled on first use. RenderEffect snapshots the uniforms for each layer.
        private static final RuntimeShader[] shaders = new RuntimeShader[COUNT];
        private static final String HEAD = """
            uniform shader img;
            uniform float amount;
            uniform float unit;
            float luma(float3 c) { return dot(c,float3(0.2126,0.7152,0.0722)); }
            float3 sampleAt(float2 q) { return float3(img.eval(q).rgb); }
            half4 main(float2 p) {
                half4 src = img.eval(p);
                float3 base = float3(src.rgb);
                float3 result;
            """;
        private static final String TAIL = """
                return half4(half3(mix(base,clamp(result,0.0,1.0)*float(src.a),amount)),src.a);
            }
            """;
        // Hand-drawn 4 x 5 bitmaps for space, point, colon, dash, plus, equals, star, hash and @.
        private static final String ASCII = """
            float2 tile = float2(5.0,7.0) * unit;
            float2 at = floor(p/tile);
            float3 c = sampleAt((at+0.5)*tile);
            float light = sqrt(luma(c));
            float bits = light < 0.1 ? 0.0 : light < 0.22 ? 131072.0 : light < 0.33 ? 8224.0
                : light < 0.43 ? 1792.0 : light < 0.52 ? 10016.0 : light < 0.63 ? 28784.0
                : light < 0.75 ? 337701.0 : light < 0.88 ? 719610.0 : 974230.0;
            float2 pos = floor((p - at*tile)/unit);
            float ink = (pos.x < 4.0 && pos.y < 5.0)
                ? mod(floor(bits / exp2(pos.x + 4.0*pos.y)),2.0) : 0.0;
            """;
        private static final String EDGES = """
            float lum = luma(base);
            float2 d = float2(unit,0.0);
            float edge = min(1.0,5.0*length(float2(luma(sampleAt(p+d))-lum,luma(sampleAt(p+d.yx))-lum)));
            """;

        private static String body(int id) {
            return switch (id) {
                case 8 -> ASCII + "result = c*0.08 + ink*(0.24+c*1.35);";
                case 9 -> ASCII + "result = float3(0.01,0.045,0.03)+ink*float3(0.25,1.0,0.54)*(0.35+light);";
                case 10 -> "float s = unit*5.0; result = sampleAt((floor(p/s)+0.5)*s);";
                case 11 -> """
                    float s = unit*4.0;
                    float3 c = sampleAt((floor(p/s)+0.5)*s);
                    float radius = 0.1+0.54*sqrt(luma(c));
                    result = 0.025 + c*1.5*(1.0-smoothstep(radius-0.045,radius+0.045,length(fract(p/s)-0.5)));
                    """;
                case 12 -> """
                    float2 xy = mod(floor(p/unit),2.0);
                    float threshold = (2.0*mod(xy.x+xy.y,2.0) + xy.y + 0.5)/4.0;
                    result = floor(base*4.0+threshold)/4.0;
                    """;
                case 13 -> """
                    float scan = 0.86 + 0.14*cos(3.14159*(p.y-0.5)/unit);
                    result = (base*1.16-0.02)*float3(0.93,1.07,1.03)*scan;
                    """;
                case 14 -> EDGES + "result = base*0.25 + edge*mix(float3(0.19,0.85,1.0),float3(1.0,0.2,0.6),base.r);";
                case 15 -> """
                    float2 d = float2(2.4*unit,0.0);
                    result = float3(sampleAt(p-d).r,base.g,sampleAt(p+d).b);
                    """;
                case 16 -> EDGES + "result = float3(0.95,0.90,0.78)*(0.5+lum*0.6)*(1.0-edge);";
                case 17 -> "result = floor(base*4.0+0.5)/4.0;";
                default -> throw new IllegalArgumentException();
            };
        }

        static void apply(View target, int id, float amount) {
            RuntimeShader shader = shaders[id];
            if (shader == null) shaders[id] = shader = new RuntimeShader(HEAD + body(id) + TAIL);
            shader.setFloatUniform("amount", amount);
            if (id != 17) shader.setFloatUniform("unit", Math.max(1f, target.getResources().getDisplayMetrics().density));
            target.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "img"));
        }

        // RuntimeShader requires a hardware canvas. Record the still once, then return a normal
        // bitmap so the wallpaper can also be drawn by software previews and color sampling.
        static Bitmap render(Bitmap source, int first, int count, float amount) {
            int w = source.getWidth(), width = w * count, h = source.getHeight();
            RenderNode node = new RenderNode("HeartGram wallpaper");
            node.setPosition(0, 0, width, h);
            Canvas canvas = node.beginRecording(width, h);
            try {
                for (int i = 0; i < count; ++i) {
                    Paint paint = new Paint();
                    configure(paint, source, first + i, amount);
                    canvas.drawRect(0, 0, w, h, paint);
                    canvas.translate(w, 0);
                }
            } finally {
                node.endRecording();
            }
            try (ImageReader reader = ImageReader.newInstance(width, h, PixelFormat.RGBA_8888, 1,
                    HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)) {
                HardwareRenderer renderer = new HardwareRenderer();
                try {
                    renderer.setOpaque(false);
                    renderer.setSurface(reader.getSurface());
                    renderer.setContentRoot(node);
                    renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
                    try (Image image = reader.acquireNextImage()) {
                        if (image == null) return null;
                        try (HardwareBuffer buffer = image.getHardwareBuffer()) {
                            if (buffer == null) return null;
                            Bitmap hardware = Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB));
                            if (hardware == null) return null;
                            try {
                                return hardware.copy(Bitmap.Config.ARGB_8888, false);
                            } finally {
                                hardware.recycle();
                            }
                        }
                    }
                } finally {
                    renderer.destroy();
                }
            } finally {
                node.discardDisplayList();
            }
        }

        static void configure(Paint paint, Bitmap source, int id, float amount) {
            RuntimeShader shader = new RuntimeShader(HEAD + body(id) + TAIL);
            shader.setFloatUniform("amount", amount);
            if (id != 17) shader.setFloatUniform("unit", Math.max(1f, Math.max(source.getHeight(), source.getWidth()) / 750f));
            shader.setInputShader("img", new BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            paint.setShader(shader);
        }
    }
}
