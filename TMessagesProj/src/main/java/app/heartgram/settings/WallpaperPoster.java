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

/** Saved still (original + rendered) and one draft frame. UI-thread access except the loader. */
public final class WallpaperPoster {
    private static final int MAX_SIDE = 1080;
    private static final Paint FILTER = new Paint(Paint.FILTER_BITMAP_FLAG);
    // Theme.getCachedWallpaper() can wait on themeQueue from the UI thread. A gallery
    // provider must never block that queue. Serialize extraction and retire the idle worker.
    private static final ThreadPoolExecutor LOADER = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), task -> new Thread(task, "HG-wallpaper-still"));
    private static Entry saved, draft;
    // A custom drawer frame must not evict the editor cover or replace the live chat poster.
    private static Entry drawer, drawerDraft;

    static void runOnWorker(Runnable task) {
        LOADER.execute(task);
    }

    interface Listener {
        void onPosterReady(Uri uri, boolean available);
    }

    private record Frame(Bitmap bitmap, long durationMs) {}

    private static final class Entry implements Runnable {
        final Uri uri;
        final WallpaperVideoEdit edit;
        // UI-only framing can change without extracting a new bitmap.
        WallpaperVideoEdit displayEdit;
        final WeakHashMap<View, Boolean> waiting = new WeakHashMap<>();
        volatile boolean ready;
        Bitmap raw;
        Bitmap frame;
        long duration;
        final Runnable timeout = () -> complete(null, null);

        Entry(Uri uri, WallpaperVideoEdit edit, Entry previous) {
            this.uri = uri;
            this.edit = displayEdit = edit;
            if (previous != null && uri.equals(previous.uri)) {
                duration = previous.duration;
                if (previous.edit.posterMs() == edit.posterMs()) {
                    // A change of effect does not require opening the gallery again.
                    raw = previous.raw;
                    waiting.putAll(previous.waiting);
                }
            }
        }

        boolean matches(Uri uri, WallpaperVideoEdit edit) {
            return this.uri.equals(uri) && this.edit.posterMs() == edit.posterMs();
        }

        Entry watch(View target) {
            if (!ready && target != null) waiting.put(target, true);
            return this;
        }

        void load() {
            if (raw != null && (edit.effect() == 0 || edit.intensity() == 0)) {
                complete(null, raw);
                return;
            }
            AndroidUtilities.runOnUIThread(timeout, 15000);
            LOADER.execute(this);
        }

        void cancel() {
            if (ready) return;
            ready = true;
            LOADER.remove(this);
            AndroidUtilities.cancelRunOnUIThread(timeout);
            waiting.clear();
        }

        @Override public void run() {
            if (ready) return;
            Frame result = raw == null ? extract(uri, edit.posterMs()) : null;
            if (ready) return; // A seek can supersede an in-flight native extraction.
            Bitmap original = result == null ? raw : result.bitmap();
            Bitmap processed = original == null ? null : WallpaperVideoEffects.still(original, edit);
            if (ready) return;
            // Schedule the first texture upload off the chat's opening frame.
            if (processed != null) {
                try {
                    processed.prepareToDraw();
                } catch (RuntimeException | OutOfMemoryError ignored) {
                    // Upload is only a hint. Still publish a valid frame on a busy GPU.
                }
            }
            AndroidUtilities.runOnUIThread(() -> complete(result, processed));
        }

        void complete(Frame result, Bitmap processed) {
            if (ready) return;
            AndroidUtilities.cancelRunOnUIThread(timeout);
            if (result != null) {
                raw = result.bitmap();
                duration = result.durationMs();
            }
            frame = processed == null ? raw : processed;
            ready = true;
            for (View target : waiting.keySet()) {
                target.invalidate();
                if (target instanceof Listener listener) listener.onPosterReady(uri, frame != null);
            }
            waiting.clear();
        }
    }

    private static Frame extract(Uri uri, long posterMs) {
        try (AssetFileDescriptor file = ApplicationLoader.applicationContext.getContentResolver()
                .openAssetFileDescriptor(uri, "r")) {
            if (file == null) return null;
            MediaMetadataRetriever reader = new MediaMetadataRetriever();
            try {
                // Use a local descriptor only, including providers returning a range in a file.
                if (file.getDeclaredLength() < 0) reader.setDataSource(file.getFileDescriptor());
                else reader.setDataSource(file.getFileDescriptor(), file.getStartOffset(), file.getDeclaredLength());
                long duration = 0;
                try {
                    String value = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    if (value != null) duration = Math.max(0, Long.parseLong(value));
                } catch (RuntimeException ignored) {
                    // Some providers omit duration even for otherwise readable videos.
                }
                long timeUs = (duration > 0 ? Math.min(duration - 1, posterMs) : posterMs) * 1000L;
                int option = timeUs == 0 ? MediaMetadataRetriever.OPTION_CLOSEST_SYNC : MediaMetadataRetriever.OPTION_CLOSEST;
                Bitmap frame = Build.VERSION.SDK_INT >= 27
                        ? reader.getScaledFrameAtTime(timeUs, option, MAX_SIDE, MAX_SIDE)
                        : reader.getFrameAtTime(timeUs, option);
                if (frame == null) return null;
                int side = Math.max(frame.getWidth(), frame.getHeight());
                if (side <= MAX_SIDE) return new Frame(frame, duration);
                float scale = (float) MAX_SIDE / side;
                Bitmap small = Bitmap.createScaledBitmap(frame, Math.max(1, Math.round(frame.getWidth() * scale)),
                        Math.max(1, Math.round(frame.getHeight() * scale)), true);
                if (small != frame) frame.recycle();
                return new Frame(small, duration);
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
        if (saved != null && uri.equals(saved.uri)) return saved.watch(target);
        return request(target, uri, WallpaperVideoEdit.saved(uri));
    }

    private static Entry request(View target, Uri uri, WallpaperVideoEdit edit) {
        if (uri == null) return null;
        if (saved != null && saved.matches(uri, edit)) return saved.watch(target);
        if (draft != null && draft.matches(uri, edit)) return draft.watch(target);

        // Only a new frame needs a preference lookup. Drawing a cached frame does not.
        WallpaperVideoEdit current = uri.equals(VideoWallpaper.saved()) ? WallpaperVideoEdit.saved(uri) : null;
        Entry entry;
        if (current != null && current.posterMs() == edit.posterMs()) {
            if (saved != null) saved.cancel();
            entry = new Entry(uri, current, null);
            saved = entry;
        } else {
            // The editor previews effects on its own layer. Do not re-render a bitmap per slider tick.
            entry = new Entry(uri, edit.withEffect(0, 100), draft);
            if (draft != null) draft.cancel();
            draft = entry;
            if (entry.duration == 0 && saved != null && saved.uri.equals(uri)) entry.duration = saved.duration;
        }
        entry.load();
        return entry.watch(target);
    }

    private static Entry requestDrawer(View target, Uri uri, WallpaperVideoEdit edit, boolean preview) {
        if (uri == null) return null;
        if (edit.drawerMs() >= 0 && edit.drawerMs() != edit.posterMs()) {
            if (drawer != null && drawer.uri.equals(uri) && drawer.edit.posterMs() == edit.drawerMs()) return drawer.watch(target);
            if (preview && drawerDraft != null && drawerDraft.uri.equals(uri)
                    && drawerDraft.edit.posterMs() == edit.drawerMs()) return drawerDraft.watch(target);
        }
        WallpaperVideoEdit frame = edit.drawerPoster();
        if (preview && drawerDraft != null && (frame == null || frame == edit || !drawerDraft.matches(uri, frame))) {
            drawerDraft.cancel();
            drawerDraft = null;
        }
        if (frame == null) return null;
        if (frame == edit) return request(target, uri, edit);
        if (preview) {
            if (drawerDraft == null) {
                // Filters on the preview layer can change without extracting another frame.
                drawerDraft = new Entry(uri, frame.withEffect(0, 100), null);
                drawerDraft.load();
            }
            return drawerDraft.watch(target);
        }
        if (drawer != null) drawer.cancel();
        drawer = new Entry(uri, frame, null);
        drawer.load();
        return drawer.watch(target);
    }

    private static void selectDrawer(Uri uri, WallpaperVideoEdit edit) {
        WallpaperVideoEdit frame = uri == null ? null : edit.drawerPoster();
        Entry next = null;
        if (frame != null && frame != edit) {
            Entry match = drawerDraft != null && drawerDraft.matches(uri, frame) ? drawerDraft
                    : drawer != null && drawer.matches(uri, frame) ? drawer : null;
            // Do not decode a separate frame on startup or while the drawer wallpaper is disabled.
            if (match != null && (!match.ready || match.raw != null)) {
                if (match.edit.effect() == frame.effect() && match.edit.intensity() == frame.intensity()) {
                    next = match;
                } else {
                    next = new Entry(uri, frame, match);
                    next.load();
                }
            }
        }
        if (drawer != null && drawer != next) drawer.cancel();
        if (drawerDraft != null && drawerDraft != next) drawerDraft.cancel();
        drawer = next;
        drawerDraft = null;
    }

    static void selected(Uri uri) {
        WallpaperVideoEdit edit = WallpaperVideoEdit.saved(uri);
        Entry match = saved != null && saved.matches(uri, edit) ? saved
                : draft != null && draft.matches(uri, edit) ? draft : null;
        boolean reuse = match != null && (!match.ready || match.raw != null)
                && match.edit.effect() == edit.effect() && match.edit.intensity() == edit.intensity();
        Entry next = uri == null || reuse ? match : new Entry(uri, edit, match);
        if (saved != null && saved != next) saved.cancel();
        if (draft != null && draft != next) draft.cancel();
        saved = next;
        if (next != null) next.displayEdit = edit;
        draft = null;
        if (next != null && !reuse) next.load();
        selectDrawer(uri, edit);
    }

    static void discardDraft(Uri uri) {
        if (drawerDraft != null && drawerDraft.uri.equals(uri)) {
            drawerDraft.cancel();
            drawerDraft = null;
        }
        if (draft != null && draft.uri.equals(uri)) {
            draft.cancel();
            draft = null;
        }
    }

    static void retry(Uri uri) {
        if (drawer != null && drawer.ready && drawer.frame == null && drawer.uri.equals(uri)) drawer = null;
        if (drawerDraft != null && drawerDraft.ready && drawerDraft.frame == null && drawerDraft.uri.equals(uri)) drawerDraft = null;
        if (saved != null && saved.ready && saved.frame == null && saved.uri.equals(uri)) saved = null;
        if (draft != null && draft.ready && draft.frame == null && draft.uri.equals(uri)) draft = null;
    }

    static boolean pending(View target, Uri uri) {
        Entry entry = request(target, uri);
        return entry != null && !entry.ready;
    }

    static boolean pending(View target, Uri uri, WallpaperVideoEdit edit) {
        Entry entry = request(target, uri, edit);
        return entry != null && !entry.ready && entry.raw == null;
    }

    static Bitmap raw(View target, Uri uri, WallpaperVideoEdit edit) {
        Entry entry = request(target, uri, edit);
        return entry == null ? null : entry.raw;
    }

    static long duration(View target, Uri uri, WallpaperVideoEdit edit) {
        Entry entry = request(target, uri, edit);
        return entry == null ? 0 : entry.duration;
    }

    static Bitmap get(View target, Uri uri) {
        Entry entry = request(target, uri);
        return entry == null ? null : entry.frame;
    }

    public static void prefetch() {
        request(null, VideoWallpaper.saved());
    }

    static boolean draw(Canvas canvas, View target) {
        Entry entry = saved == null ? request(target, VideoWallpaper.saved()) : saved.watch(target);
        if (entry == null || entry.ready && entry.frame == null) return false;
        int w = target.getWidth(), h = target.getHeight();
        Bitmap image = entry.frame == null ? entry.raw : entry.frame;
        if (image == null) {
            canvas.drawColor(Theme.getColor(Theme.key_windowBackgroundGray));
        } else {
            drawCover(canvas, image, w, h, entry.displayEdit.crop(), FILTER);
        }
        return true;
    }

    static void drawCover(Canvas canvas, Bitmap image, int w, int h) {
        drawCover(canvas, image, w, h, WallpaperCrop.DEFAULT, FILTER);
    }

    static void drawCover(Canvas canvas, Bitmap image, int w, int h, WallpaperCrop crop, Paint paint) {
        if (w <= 0 || h <= 0) return;
        float scale = crop.scale(image.getWidth(), image.getHeight(), w, h);
        int save = canvas.save();
        canvas.clipRect(0, 0, w, h);
        if (crop.mirror()) canvas.scale(-1f, 1f, w * .5f, 0f);
        canvas.translate(WallpaperCrop.offset(w, scale * image.getWidth(), crop.x()),
                WallpaperCrop.offset(h, scale * image.getHeight(), crop.y()));
        // Draw in source pixels even if a provider attached a different bitmap density.
        if (image.getDensity() != 0 && canvas.getDensity() != 0) scale *= (float) image.getDensity() / canvas.getDensity();
        canvas.scale(scale, scale);
        canvas.drawBitmap(image, 0, 0, paint);
        canvas.restoreToCount(save);
    }

    /** The chat poster occupies exactly the same viewport as its TextureView. */
    public static final class VideoCover extends BitmapDrawable {
        private WallpaperCrop crop;

        private VideoCover(View view, Bitmap bitmap) {
            super(view.getResources(), bitmap);
            setFilterBitmap(true);
        }

        public void drawIn(Canvas canvas, int width, int height) {
            drawCover(canvas, getBitmap(), width, height, crop, getPaint());
        }
    }

    // Drawable bounds and alpha belong to a single chat. Only the bitmap is shared between views.
    private Drawable drawable;
    private Uri rawSource;

    public void clear() {
        drawable = null;
        rawSource = null;
    }

    public Drawable resolve(View target, Uri uri, int pendingColor) {
        Entry entry = request(target, uri);
        Drawable result = resolve(target, entry, pendingColor, false);
        if (result instanceof BitmapDrawable bitmap) {
            if (!(result instanceof VideoCover)) drawable = new VideoCover(target, bitmap.getBitmap());
            ((VideoCover) drawable).crop = entry.displayEdit.crop();
        }
        return drawable;
    }

    public Drawable resolveDrawer(View target, Uri uri, WallpaperVideoEdit edit, int pendingColor, boolean preview) {
        Entry entry = requestDrawer(target, uri, edit, preview);
        if (entry != null && entry.ready && entry.frame == null && edit.drawerMs() >= 0) {
            entry = request(target, uri, edit);
        }
        return resolve(target, entry, pendingColor, preview);
    }

    Drawable resolveRaw(View target, Uri uri, int pendingColor, WallpaperVideoEdit edit) {
        return resolve(target, request(target, uri, edit), pendingColor, true);
    }

    private Drawable resolve(View target, Entry entry, int pendingColor, boolean raw) {
        if (entry == null || entry.ready && entry.frame == null) return drawable = null;
        Bitmap image = raw || entry.frame == null ? entry.raw : entry.frame;
        if (image == null && raw && entry.uri.equals(rawSource) && drawable instanceof BitmapDrawable) {
            // Retain the previous frame of the same clip while the cover handle is moving.
            return drawable;
        }
        rawSource = raw ? entry.uri : null;
        if (image == null) {
            if (!(drawable instanceof ColorDrawable solid) || solid.getColor() != pendingColor) {
                drawable = new ColorDrawable(pendingColor);
            }
        } else if (!(drawable instanceof BitmapDrawable bitmap) || bitmap.getBitmap() != image) {
            drawable = new BitmapDrawable(target.getResources(), image);
        }
        return drawable;
    }
}
