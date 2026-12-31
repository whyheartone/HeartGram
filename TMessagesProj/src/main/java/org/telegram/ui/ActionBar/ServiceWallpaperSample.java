package org.telegram.ui.ActionBar;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Utilities;

import java.lang.ref.WeakReference;

/** One small, blurred sample per wallpaper owner. Never retain a full-size wallpaper here. */
public final class ServiceWallpaperSample {
    private WeakReference<Drawable> last;
    private Bitmap sample;
    private int generation, dim;
    private boolean tinted;

    public Bitmap forTheme(Drawable drawable) {
        return get(drawable, true, 0);
    }

    public Bitmap forChat(BitmapDrawable drawable, float dimAmount) {
        return get(drawable, false, Math.min(255, Math.max(0, (int) (255 * dimAmount))));
    }

    private Bitmap get(Drawable drawable, boolean tint, int alpha) {
        Bitmap picture = drawable instanceof BitmapDrawable bitmap ? bitmap.getBitmap() : null;
        if (drawable == null || (drawable instanceof BitmapDrawable && (picture == null || picture.isRecycled()))) {
            last = null;
            return sample = null;
        }
        int id = picture != null ? picture.getGenerationId() : 0;
        if (last != null && last.get() == drawable && generation == id && dim == alpha && tinted == tint
                && sample != null && !sample.isRecycled()) {
            return sample;
        }
        int width = picture != null ? picture.getWidth() : drawable.getIntrinsicWidth();
        int height = picture != null ? picture.getHeight() : drawable.getIntrinsicHeight();
        if (width <= 0 || height <= 0) return null;
        // Bound both sides, even for panoramic and nearly one-dimensional pictures.
        int w = tint ? Math.min(120, (int) (24f * width / height)) : (int) (40f * width / Math.max(width, height));
        int h = tint ? 24 : (int) (40f * height / Math.max(width, height));
        w = Math.max(1, w);
        h = Math.max(1, h);
        Bitmap result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        ColorFilter filter = null;
        if (tint) {
            ColorMatrix matrix = new ColorMatrix();
            matrix.setSaturation(1.3f);
            AndroidUtilities.multiplyBrightnessColorMatrix(matrix, .94f);
            filter = new ColorMatrixColorFilter(matrix);
        }
        if (picture != null && (!tint || hardware(picture))) {
            // Software Canvas cannot draw a hardware bitmap. Scale before copying.
            if (hardware(picture)) {
                picture = Bitmap.createScaledBitmap(picture, w, h, true);
                if (hardware(picture)) picture = picture.copy(Bitmap.Config.ARGB_8888, false);
                if (picture == null) return null;
            }
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            paint.setColorFilter(filter);
            canvas.drawBitmap(picture, null, new Rect(0, 0, w, h), paint);
        } else {
            Rect bounds = drawable.copyBounds();
            ColorFilter previous = drawable.getColorFilter();
            try {
                drawable.setBounds(0, 0, w, h);
                drawable.setColorFilter(filter);
                drawable.draw(canvas);
            } finally {
                drawable.setColorFilter(previous);
                drawable.setBounds(bounds);
            }
        }
        Utilities.blurBitmap(result, 3);
        if (alpha > 0) canvas.drawColor(alpha << 24);
        last = new WeakReference<>(drawable);
        generation = id;
        dim = alpha;
        tinted = tint;
        return sample = result;
    }

    private static boolean hardware(Bitmap bitmap) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.getConfig() == Bitmap.Config.HARDWARE;
    }
}
