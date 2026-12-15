package app.heartgram.badges;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.view.View;
import android.widget.FrameLayout;
import androidx.core.graphics.ColorUtils;

import app.heartgram.HeartGramPrefs;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.Premium.GLIcon.GLIconRenderer;
import org.telegram.ui.Components.Premium.GLIcon.GLIconTextureView;
import org.telegram.ui.Components.Premium.GLIcon.Icon3D;

/** Decorative support heading, independent of supporter badges and custom emoji. */
final class HeartGramSupportHeartView extends FrameLayout {
    HeartGramSupportHeartView(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        int background = Theme.getColor(Theme.key_dialogBackground);
        int accent = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider) | 0xFF000000;
        int contrasting = ColorUtils.calculateLuminance(background) > 0.45 ? Color.BLACK : Color.WHITE;
        for (int i = 0; i < 6 && ColorUtils.calculateContrast(accent, background | 0xFF000000) < 3.5; i++) {
            accent = ColorUtils.blendARGB(accent, contrasting, 0.20f);
        }
        int light = ColorUtils.blendARGB(accent, Color.WHITE, 0.23f);
        int dark = ColorUtils.blendARGB(accent, Color.BLACK, 0.18f);
        View fallback = new HeartSilhouette(context, light, dark);
        addView(fallback, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (!HeartGramPrefs.reduceHeavyEffects()) {
            addView(new MeshView(context, fallback, light, dark),
                    new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
    }

    private static final class MeshView extends GLIconTextureView {
        private final View fallback;
        private SurfaceTexture currentSurface;
        private boolean failed;

        MeshView(Context context, View fallback, int light, int dark) {
            super(context, GLIconRenderer.DIALOG_STYLE, Icon3D.TYPE_SUPPORT_HEART);
            this.fallback = fallback;
            mRenderer.customColor1 = light;
            mRenderer.customColor2 = dark;
            mRenderer.updateColors();
            setIdleAnimationEnabled(false);
        }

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

        HeartSilhouette(Context context, int light, int dark) {
            super(context);
            shape.moveTo(50, 24);
            shape.cubicTo(32, 1, 0, 15, 4, 41);
            shape.cubicTo(7, 61, 31, 78, 50, 93);
            shape.cubicTo(69, 78, 93, 61, 96, 41);
            shape.cubicTo(100, 15, 68, 1, 50, 24);
            shape.close();
            fill.setShader(new LinearGradient(11, 12, 72, 90, light, dark, Shader.TileMode.CLAMP));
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
