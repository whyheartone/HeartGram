package app.heartgram.badges;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.view.View;
import android.widget.FrameLayout;
import androidx.core.graphics.ColorUtils;

import java.util.HashSet;

import app.heartgram.HeartGramPrefs;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.Premium.GLIcon.GLIconRenderer;
import org.telegram.ui.Components.Premium.GLIcon.GLIconTextureView;
import org.telegram.ui.Components.Premium.GLIcon.Icon3D;

/** Decorative support heading, independent of supporter badges and custom emoji. */
final class HeartGramSupportHeartView extends FrameLayout implements Theme.Colorable {
    private final Theme.ResourcesProvider resourcesProvider;
    private final HeartSilhouette fallback;
    private final MeshView mesh;
    private int previousAccent;
    private int previousSurface;
    private boolean hasPalette;

    HeartGramSupportHeartView(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        fallback = new HeartSilhouette(context);
        addView(fallback, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (HeartGramPrefs.reduceHeavyEffects()) {
            mesh = null;
        } else {
            mesh = new MeshView(context, fallback);
            addView(mesh, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
        updateColors();
    }

    @Override
    public void addColorKeys(HashSet<Integer> colors) {
        colors.add(Theme.key_featuredStickers_addButton);
        colors.add(Theme.key_dialogBackground);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateColors();
    }

    @Override
    public void updateColors() {
        // Use the real Support action color (including custom accents and Monet), not
        // a generic Telegram palette and not a hardcoded tint. Same provider as the sheet.
        int source = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider);
        int surface = Theme.getColor(Theme.key_dialogBackground, resourcesProvider) | 0xFF000000;
        if (hasPalette && source == previousAccent && surface == previousSurface) return;
        hasPalette = true;
        previousAccent = source;
        previousSurface = surface;
        int accent = ColorUtils.compositeColors(source, surface);
        int base = ensureContrast(accent, surface);
        boolean darkSurface = ColorUtils.calculateLuminance(surface) < .35;
        int light = ColorUtils.blendARGB(base, Color.WHITE, darkSurface ? .19f : .15f);
        int shade = ColorUtils.blendARGB(base, Color.BLACK, darkSurface ? .19f : .27f);
        fallback.setPalette(light, shade);
        if (mesh != null) mesh.setPalette(light, shade);
    }

    private static int ensureContrast(int accent, int surface) {
        // For an accent almost identical to its background, adjust lightness only.
        // Gray accents remain gray and all chromatic accents retain their hue.
        final double minimum = 3.0;
        if (ColorUtils.calculateContrast(accent, surface) >= minimum) return accent;
        int pole = ColorUtils.calculateLuminance(surface) > .179 ? Color.BLACK : Color.WHITE;
        float lo = 0f, hi = 1f;
        for (int i = 0; i < 8; ++i) {
            float mid = (lo + hi) * .5f;
            if (ColorUtils.calculateContrast(ColorUtils.blendARGB(accent, pole, mid), surface) >= minimum) {
                hi = mid;
            } else {
                lo = mid;
            }
        }
        return ColorUtils.blendARGB(accent, pole, hi);
    }

    private static final class MeshView extends GLIconTextureView {
        private final View fallback;
        private SurfaceTexture currentSurface;
        private boolean failed;

        MeshView(Context context, View fallback) {
            super(context, GLIconRenderer.DIALOG_STYLE, Icon3D.TYPE_SUPPORT_HEART);
            this.fallback = fallback;
            setIdleAnimationEnabled(false);
            setOnClickListener(view -> {
                if (failed || (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())) return;
                mRenderer.angleX = -28f;
                mRenderer.angleY = 9f;
                requestSupportFrame();
                startBackAnimation();
            });
        }

        void setPalette(int light, int shade) {
            mRenderer.setSupportMaterial(light, shade);
            requestSupportFrame();
        }

        // ThemeBind walks both the wrapper and this child. The wrapper owns the colors and
        // resolves the same palette for the mesh and Canvas fallback.
        @Override
        public void updateColors() {}

        @Override
        protected int getMaxFrameRate() {
            return 30;
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            setPaused(!isShown() || getWindowVisibility() != VISIBLE);
        }

        @Override
        public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            setPaused(!visible || failed);
        }

        @Override
        protected void onDetachedFromWindow() {
            setPaused(true);
            stopThread();
            currentSurface = null;
            fallback.setVisibility(VISIBLE);
            super.onDetachedFromWindow();
        }

        @Override
        public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
            currentSurface = surface;
            failed = false;
            fallback.setVisibility(VISIBLE);
            setAlpha(1f);
            setPaused(!isShown() || getWindowVisibility() != VISIBLE);
            super.onSurfaceTextureAvailable(surface, width, height);
        }

        @Override
        public void onSurfaceTextureUpdated(SurfaceTexture surface) {
            // TextureView received a buffer, not merely an EGL init or a draw attempt.
            if (currentSurface == surface && !failed && isAttachedToWindow()
                    && fallback.getVisibility() != INVISIBLE) {
                fallback.setVisibility(INVISIBLE);
            }
        }

        @Override
        public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
            if (currentSurface == surface) {
                currentSurface = null;
                fallback.setVisibility(VISIBLE);
            }
            return super.onSurfaceTextureDestroyed(surface);
        }

        @Override
        protected void onRenderError() {
            failed = true;
            setPaused(true);
            setAlpha(0f);
            fallback.setVisibility(VISIBLE);
        }
    }

    private static final class HeartSilhouette extends View {
        private final Path shape = new Path();
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);

        HeartSilhouette(Context context) {
            super(context);
            shape.moveTo(50, 24);
            shape.cubicTo(32, 1, 0, 15, 4, 41);
            shape.cubicTo(7, 61, 31, 78, 50, 93);
            shape.cubicTo(69, 78, 93, 61, 96, 41);
            shape.cubicTo(100, 15, 68, 1, 50, 24);
            shape.close();
        }

        void setPalette(int light, int shade) {
            fill.setShader(new LinearGradient(22, 16, 75, 92, light, shade, Shader.TileMode.CLAMP));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float side = Math.min(getWidth(), getHeight()) * 0.67f;
            canvas.save();
            canvas.translate((getWidth() - side) / 2f, (getHeight() - side) / 2f);
            canvas.scale(side / 100f, side / 100f);
            canvas.drawPath(shape, fill);
            canvas.restore();
        }
    }
}
