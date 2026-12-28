package org.telegram.ui.Components.chat.layouts;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

import androidx.core.graphics.ColorUtils;

import org.telegram.ui.ChatBackgroundDrawable;

/** Classic chat fade. The low-resolution glass texture belongs to the buttons only. */
final class ChatHeaderWallpaper {
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final Rect crop = new Rect();
    private Bitmap bitmap;
    private BitmapShader photo;
    private int tint;
    private final Matrix fadeMatrix = new Matrix();
    private final LinearGradient mask = new LinearGradient(0, -1, 0, 0,
            new int[]{0xcf000000, 0x9d000000, 0x55000000, Color.TRANSPARENT}, null, Shader.TileMode.CLAMP);
    private int bottom, fade;

    boolean draw(Canvas canvas, Drawable wallpaper, Rect bounds, int alpha, int overlay, boolean lightIcons) {
        if (alpha == 0 || bounds.isEmpty()) return true;
        // Match the glass renderer’s hardware guard for composed bitmap shaders.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P && canvas.isHardwareAccelerated()) return clear();
        Drawable image = wallpaper;
        if (wallpaper instanceof ChatBackgroundDrawable chat) {
            int dim = Math.round(255 * Math.max(0, Math.min(1, chat.getDimAmount())));
            overlay = ColorUtils.compositeColors(overlay, ColorUtils.setAlphaComponent(Color.BLACK, dim));
            image = chat.getHeaderPhoto();
        }
        if (!(image instanceof BitmapDrawable drawable) || drawable.getTileModeX() != null
                || drawable.getTileModeY() != null || wallpaper.getBounds().isEmpty()) return clear();
        Bitmap source = drawable.getBitmap();
        if (source == null || source.isRecycled() || source.getWidth() > canvas.getMaximumBitmapWidth()
                || source.getHeight() > canvas.getMaximumBitmapHeight()
                || (Build.VERSION.SDK_INT >= 26 && !canvas.isHardwareAccelerated()
                && source.getConfig() == Bitmap.Config.HARDWARE)) return clear();

        // Use the bounds already laid out by the wallpaper, including parallax and keyboard offsets.
        if (source != bitmap) {
            bitmap = source;
            photo = new BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            crop.setEmpty();
            paint.setShader(new ComposeShader(photo, mask, PorterDuff.Mode.DST_IN));
        }
        Rect frame = wallpaper.getBounds();
        if (!crop.equals(frame)) {
            crop.set(frame);
            float scale = Math.max(frame.width() / (float) source.getWidth(), frame.height() / (float) source.getHeight());
            matrix.setScale(scale, scale);
            matrix.postTranslate(frame.exactCenterX() - source.getWidth() * scale / 2f,
                    frame.exactCenterY() - source.getHeight() * scale / 2f);
            photo.setLocalMatrix(matrix);
        }

        // Match Telegram's translucent 48dp top fade, including when a pin expands the panel.
        if (bottom != bounds.bottom || fade != dp(48)) {
            bottom = bounds.bottom;
            fade = dp(48);
            fadeMatrix.setScale(1, fade);
            fadeMatrix.postTranslate(0, bottom);
            mask.setLocalMatrix(fadeMatrix);
        }
        int color = ColorUtils.compositeColors(lightIcons ? 0x58000000 : 0x48ffffff, overlay);
        if (tint != color) {
            tint = color;
            paint.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_ATOP));
        }
        paint.setAlpha(alpha * wallpaper.getAlpha() / 255);
        canvas.drawRect(bounds, paint);
        return true;
    }

    boolean clear() {
        bitmap = null;
        photo = null;
        paint.setShader(null);
        return false;
    }
}
