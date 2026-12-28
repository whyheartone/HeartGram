package app.heartgram.settings;

import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.ui.ActionBar.Theme;

import java.io.IOException;
import java.util.WeakHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One still for the saved clip and, while editing, one for the candidate. UI-thread access only. */
public final class WallpaperPoster {
    private static final int MAX_SIDE = 1080;
    private static final Paint FILTER = new Paint(Paint.FILTER_BITMAP_FLAG);
    // Theme.getCachedWallpaper() can wait on themeQueue from the UI thread. A gallery
    // provider must never block that queue. Serialize extraction and retire the idle worker.
    private static final ThreadPoolExecutor LOADER = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> new Thread(task, "HG-wallpaper-still"));
    private static volatile Entry saved, draft;

    interface Listener {
        void onPosterReady(Uri uri, boolean available);
    }

    private static final class Entry {
        final Uri uri;
        final WeakHashMap<View, Boolean> waiting = new WeakHashMap<>();
        volatile boolean ready;
        Bitmap frame;
        final Runnable timeout = () -> complete(null);

        Entry(Uri uri) {
            this.uri = uri;
        }

        void load() {
            AndroidUtilities.runOnUIThread(timeout, 15000);
            LOADER.execute(() -> {
                if (ready || this != saved && this != draft) return;
                Bitmap result = extract(uri);
                AndroidUtilities.runOnUIThread(() -> complete(result));
            });
        }

        void complete(Bitmap result) {
            AndroidUtilities.cancelRunOnUIThread(timeout);
            if (ready || this != saved && this != draft) return;
            frame = result;
            ready = true;
            for (View target : waiting.keySet()) {
                target.invalidate();
                if (target instanceof Listener listener) listener.onPosterReady(uri, result != null);
            }
            waiting.clear();
        }
    }

    private static Bitmap extract(Uri uri) {
        try (AssetFileDescriptor file = ApplicationLoader.applicationContext.getContentResolver()
                .openAssetFileDescriptor(uri, "r")) {
            if (file == null) return null;
            MediaMetadataRetriever reader = new MediaMetadataRetriever();
            try {
                // Use a local descriptor only, including providers returning a range in a file.
                if (file.getDeclaredLength() < 0) reader.setDataSource(file.getFileDescriptor());
                else reader.setDataSource(file.getFileDescriptor(), file.getStartOffset(), file.getDeclaredLength());
                Bitmap frame = Build.VERSION.SDK_INT >= 27
                        ? reader.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, MAX_SIDE, MAX_SIDE)
                        : reader.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (frame == null) return null;
                int side = Math.max(frame.getWidth(), frame.getHeight());
                if (side <= MAX_SIDE) return frame;
                float scale = (float) MAX_SIDE / side;
                Bitmap small = Bitmap.createScaledBitmap(frame, Math.max(1, Math.round(frame.getWidth() * scale)),
                        Math.max(1, Math.round(frame.getHeight() * scale)), true);
                if (small != frame) frame.recycle();
                return small;
            } finally {
                reader.release();
            }
        } catch (IOException | RuntimeException | OutOfMemoryError unavailable) {
            // A picker grant can expire, or its document can disappear. Keep the regular wallpaper.
            return null;
        }
    }

    private static Entry request(View target, Uri uri) {
        if (uri == null) return null;
        Entry entry;
        if (saved != null && uri.equals(saved.uri)) entry = saved;
        else if (draft != null && uri.equals(draft.uri)) entry = draft;
        else {
            entry = new Entry(uri);
            if (uri.equals(VideoWallpaper.saved())) saved = entry;
            else draft = entry;
            entry.load();
        }
        if (!entry.ready && target != null) entry.waiting.put(target, true);
        return entry;
    }

    static void selected(Uri uri) {
        // Promote the exact frame the user saw. Dropping stale entries also ignores late results.
        saved = uri == null ? null : request(null, uri);
        draft = null;
    }

    static void discardDraft(Uri uri) {
        if (draft != null && draft.uri.equals(uri)) draft = null;
    }

    static void retry(Uri uri) {
        if (saved != null && saved.ready && saved.frame == null && saved.uri.equals(uri)) saved = null;
        if (draft != null && draft.ready && draft.frame == null && draft.uri.equals(uri)) draft = null;
    }

    static boolean pending(View target, Uri uri) {
        Entry entry = request(target, uri);
        return entry != null && !entry.ready;
    }

    static Bitmap get(View target, Uri uri) {
        Entry entry = request(target, uri);
        return entry == null ? null : entry.frame;
    }

    public static void prefetch() {
        request(null, VideoWallpaper.saved());
    }

    static boolean draw(Canvas canvas, View target) {
        Entry entry = request(target, VideoWallpaper.saved());
        if (entry == null || entry.ready && entry.frame == null) return false;
        int w = target.getWidth(), h = target.getHeight();
        if (entry.frame == null) {
            canvas.drawColor(Theme.getColor(Theme.key_windowBackgroundGray));
        } else {
            drawCover(canvas, entry.frame, w, h);
        }
        return true;
    }

    static void drawCover(Canvas canvas, Bitmap image, int w, int h) {
        float scale = Math.max((float) w / image.getWidth(), (float) h / image.getHeight());
        int save = canvas.save();
        canvas.clipRect(0, 0, w, h);
        canvas.translate((w - scale * image.getWidth()) / 2f, (h - scale * image.getHeight()) / 2f);
        canvas.scale(scale, scale);
        canvas.drawBitmap(image, 0, 0, FILTER);
        canvas.restoreToCount(save);
    }

    // Drawable bounds and alpha belong to a single chat. Only the bitmap is shared between views.
    private Drawable drawable;

    public void clear() {
        drawable = null;
    }

    public Drawable resolve(View target, Uri uri, int pendingColor) {
        Entry entry = request(target, uri);
        if (entry == null || entry.ready && entry.frame == null) return drawable = null;
        if (entry.frame == null) {
            if (!(drawable instanceof ColorDrawable solid) || solid.getColor() != pendingColor) {
                drawable = new ColorDrawable(pendingColor);
            }
        } else if (!(drawable instanceof BitmapDrawable bitmap) || bitmap.getBitmap() != entry.frame) {
            drawable = new BitmapDrawable(target.getResources(), entry.frame);
        }
        return drawable;
    }
}
