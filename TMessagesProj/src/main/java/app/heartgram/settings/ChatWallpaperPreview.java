package app.heartgram.settings;

import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;

import org.telegram.ui.ActionBar.Theme;

import java.util.function.Consumer;

/** Draw local wallpaper effects below the sample messages, never over their text. */
public final class ChatWallpaperPreview {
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
