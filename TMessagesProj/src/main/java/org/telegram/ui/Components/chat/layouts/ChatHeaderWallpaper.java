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

/** Draw the existing photo over scrolling messages. The glass controls keep their own blurred source. */
final class ChatHeaderWallpaper {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final Rect crop = new Rect();
    private Bitmap bitmap;
    private BitmapShader photo;
    private int height, tint, background;
    private final Paint underlay = new Paint();

    boolean draw(Canvas canvas, Drawable wallpaper, Rect bounds, int alpha, int surface, boolean md3) {
        if (alpha == 0 || bounds.isEmpty()) return true;
        float dim = 0;
        Drawable image = wallpaper;
        if (wallpaper instanceof ChatBackgroundDrawable chat) {
            dim = chat.getDimAmount();
            image = chat.getHeaderPhoto();
        }
        if (!(image instanceof BitmapDrawable drawable) || drawable.getTileModeX() != null || drawable.getTileModeY() != null) {
            return clear();
        }
        Bitmap source = drawable.getBitmap();
        if (source == null || source.isRecycled() || source.getWidth() > canvas.getMaximumBitmapWidth()
                || source.getHeight() > canvas.getMaximumBitmapHeight()
                || (Build.VERSION.SDK_INT >= 26 && !canvas.isHardwareAccelerated() && source.getConfig() == Bitmap.Config.HARDWARE)) {
            return clear();
        }
        Rect frame = wallpaper.getBounds();
        if (frame.isEmpty()) return clear();

        boolean imageChanged = source != bitmap;
        if (imageChanged) {
            bitmap = source;
            photo = new BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            crop.setEmpty();
        }
        if (imageChanged || bounds.height() != height) {
            height = bounds.height();
            // The mask stays opaque under the title. Only its lower edge may reveal chat text.
            LinearGradient mask = new LinearGradient(0, Math.max(0, height - dp(18)), 0, height,
                    new int[]{Color.BLACK, 0xE6000000, 0x80000000, 0x19000000, Color.TRANSPARENT},
                    new float[]{0f, .20f, .5f, .80f, 1f}, Shader.TileMode.CLAMP);
            paint.setShader(new ComposeShader(photo, mask, PorterDuff.Mode.DST_IN));
            underlay.setShader(mask);
        }
        if (!frame.equals(crop)) {
            crop.set(frame);
            float scale = Math.max(frame.width() / (float) source.getWidth(), frame.height() / (float) source.getHeight());
            matrix.setScale(scale, scale);
            matrix.postTranslate(frame.exactCenterX() - source.getWidth() * scale / 2f,
                    frame.exactCenterY() - source.getHeight() * scale / 2f);
            photo.setLocalMatrix(matrix);
        }

        // Combine the user's wallpaper dimming and the toolbar tint in a single paint filter.
        int overlay = ColorUtils.compositeColors(ColorUtils.setAlphaComponent(surface, md3 ? 142 : 58),
                ColorUtils.setAlphaComponent(Color.BLACK, Math.round(255 * Math.max(0, Math.min(1, dim)))));
        if (tint != overlay) {
            tint = overlay;
            paint.setColorFilter(new PorterDuffColorFilter(overlay, PorterDuff.Mode.SRC_ATOP));
        }
        // PNGs and partially loaded photo layers can have holes. Never show a moving
        // message through one of them where the header is meant to be opaque.
        if (source.hasAlpha()) {
            int color = ColorUtils.setAlphaComponent(surface, 255);
            if (background != color) {
                background = color;
                underlay.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
            }
            underlay.setAlpha(alpha);
            canvas.drawRect(bounds, underlay);
        }
        paint.setAlpha(alpha);
        canvas.drawRect(bounds, paint);
        return true;
    }

    boolean clear() {
        if (bitmap == null) return false;
        bitmap = null;
        photo = null;
        paint.setShader(null);
        underlay.setShader(null);
        return false;
    }
}
