package app.heartgram.settings;

import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;

import java.lang.ref.WeakReference;

/** The shared wallpaper stays untouched. Only a chat or its settings preview sees the blurred copy. */
public final class WallpaperPhoto {
    private static WeakReference<Bitmap> cachedSource = new WeakReference<>(null);
    private static WeakReference<Bitmap> cachedResult = new WeakReference<>(null);
    private static int cachedGeneration;

    private Bitmap source;
    private int generation;
    private BitmapDrawable copy;

    public static boolean canBlur(Drawable wallpaper) {
        return wallpaper instanceof BitmapDrawable photo && photo.getTileModeX() == null
                && photo.getTileModeY() == null && !Theme.isPatternWallpaper()
                && photo.getBitmap() != null && !photo.getBitmap().isRecycled()
                && wallpaper == Theme.getCachedWallpaperNonBlocking();
    }

    /** Called on the UI thread, with the original photo even after the blurred copy is installed. */
    public Drawable resolve(View target, Drawable original, boolean blur) {
        if (!blur || target == null || !canBlur(original)) {
            source = null;
            copy = null;
            return original;
        }
        Bitmap input = ((BitmapDrawable) original).getBitmap();
        int id = input.getGenerationId();
        if (input != source || generation != id) {
            source = input;
            generation = id;
            copy = null;
            Bitmap cached = cachedResult.get();
            if (input == cachedSource.get() && id == cachedGeneration && cached != null && !cached.isRecycled()) {
                copy = new BitmapDrawable(target.getResources(), cached);
            } else {
                WeakReference<View> weakTarget = new WeakReference<>(target);
                Utilities.themeQueue.postRunnable(() -> {
                    Bitmap result;
                    try {
                        result = Utilities.blurWallpaper(input);
                    } catch (RuntimeException | OutOfMemoryError error) {
                        FileLog.e(error);
                        return;
                    }
                    AndroidUtilities.runOnUIThread(() -> {
                        View v = weakTarget.get();
                        if (v == null || result == null || source != input || id != generation
                                || input.isRecycled() || input.getGenerationId() != id) return;
                        cachedSource = new WeakReference<>(input);
                        cachedGeneration = id;
                        cachedResult = new WeakReference<>(result);
                        copy = new BitmapDrawable(v.getResources(), result);
                        v.invalidate();
                    });
                });
            }
        }
        return copy == null ? original : copy;
    }
}
