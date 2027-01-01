package app.heartgram.settings;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;

import java.util.function.Consumer;

/** Draw local wallpaper effects below the sample messages, never over their text. */
public final class ChatWallpaperPreview {
    /** A center-cropped copy for settings screens. Never change the live wallpaper's bounds. */
    public static class Surface extends ImageView {
        private final Theme.ResourcesProvider provider;
        private final ChatWallpaperPreview preview = new ChatWallpaperPreview(this::drawTheme);
        private Drawable original;
        private Bitmap source;

        public Surface(Context context, Theme.ResourcesProvider provider) {
            super(context);
            this.provider = provider;
            setScaleType(ScaleType.CENTER_CROP);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            refreshWallpaper();
        }

        public final void refreshWallpaper() {
            Drawable drawable = Theme.getCachedWallpaperNonBlocking();
            Bitmap bitmap = drawable instanceof BitmapDrawable image ? image.getBitmap()
                    : drawable instanceof MotionBackgroundDrawable motion ? motion.getBitmap() : null;
            if (drawable == original && bitmap == source) return;
            original = drawable;
            source = bitmap;
            if (bitmap != null && !bitmap.isRecycled()) {
                setImageBitmap(bitmap);
            } else {
                var state = drawable == null || bitmap != null ? null : drawable.getConstantState();
                setImageDrawable(state == null ? null : state.newDrawable(getResources()).mutate());
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            preview.draw(canvas, this, provider);
        }

        private void drawTheme(Canvas canvas) {
            if (source != null && (source.isRecycled() || (!canvas.isHardwareAccelerated()
                    && android.os.Build.VERSION.SDK_INT >= 26 && source.getConfig() == Bitmap.Config.HARDWARE))) return;
            super.onDraw(canvas);
        }
    }

    private final Consumer<Canvas> drawTheme;
    private final WallpaperPhoto photo = new WallpaperPhoto();

    public ChatWallpaperPreview(Consumer<Canvas> drawTheme) {
        this.drawTheme = drawTheme;
    }

    public void draw(Canvas canvas, View target, Theme.ResourcesProvider resources) {
        int save = canvas.save();
        canvas.clipRect(0, 0, target.getWidth(), target.getHeight());
        if (Theme.isCompactMode(resources)) {
            canvas.drawColor(Theme.getColor(Theme.key_chat_compact_background, resources));
            canvas.restoreToCount(save);
            return;
        }
        MessagePalette palette = ChatAppearance.get();
        if (palette.wallpaperDim() != 100 && !WallpaperPoster.draw(canvas, target)) {
            Drawable original = Theme.getCachedWallpaperNonBlocking();
            Drawable background = photo.resolve(target, original, palette.wallpaperBlur());
            if (background != original && background instanceof BitmapDrawable blurred) {
                WallpaperPoster.drawCover(canvas, blurred.getBitmap(), target.getWidth(), target.getHeight());
            } else {
                drawTheme.accept(canvas);
            }
        }
        int overlay = palette.overlay(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4, resources));
        if (overlay != 0) canvas.drawColor(overlay);
        canvas.restoreToCount(save);
    }
}
