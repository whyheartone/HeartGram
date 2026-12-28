package app.heartgram.settings;

import android.content.SharedPreferences;
import android.net.Uri;

import java.util.Objects;

import app.heartgram.HeartGramPrefs;

/** Local, non-destructive edits. A zero end means the end of the source. */
public record WallpaperVideoEdit(long startMs, long endMs, long posterMs, int effect, int intensity, long drawerMs) {
    public static final long DRAWER_COVER = -1;
    public static final long DRAWER_STATIC = -2;
    public static final WallpaperVideoEdit DEFAULT = new WallpaperVideoEdit(0, 0, 0, 0, 100);
    private static final String KEY = "wallpaper_video_edit";
    private static final long MIN_LOOP_MS = 1000;
    private static String cachedKey;
    private static WallpaperVideoEdit cached;

    public WallpaperVideoEdit(long startMs, long endMs, long posterMs, int effect, int intensity) {
        this(startMs, endMs, posterMs, effect, intensity, DRAWER_COVER);
    }

    public WallpaperVideoEdit {
        if (drawerMs < DRAWER_STATIC || drawerMs > Integer.MAX_VALUE) drawerMs = DRAWER_COVER;
        startMs = Math.max(0, startMs);
        endMs = Math.max(0, endMs);
        posterMs = Math.max(0, posterMs);
        if (effect < 0 || effect >= WallpaperVideoEffects.COUNT) effect = 0;
        intensity = effect == 0 ? 100 : Math.max(0, Math.min(100, intensity));
    }

    public WallpaperVideoEdit withEffect(int preset, int strength) {
        return new WallpaperVideoEdit(startMs, endMs, posterMs, preset, strength, drawerMs);
    }

    public WallpaperVideoEdit withDrawer(long millis) {
        return new WallpaperVideoEdit(startMs, endMs, posterMs, effect, intensity, millis);
    }

    public WallpaperVideoEdit drawerPoster() {
        if (drawerMs == DRAWER_STATIC) return null;
        if (drawerMs == DRAWER_COVER || drawerMs == posterMs) return this;
        return new WallpaperVideoEdit(startMs, endMs, drawerMs, effect, intensity);
    }

    public long end(long duration) {
        return endMs == 0 ? duration : Math.min(duration, endMs);
    }

    // Constrain the moved handle only. The cover can come from outside the loop.
    public WallpaperVideoEdit move(int handle, long position, long duration) {
        if (duration <= 0) return this;
        long min = Math.min(MIN_LOOP_MS, duration);
        long end = Math.max(min, end(duration));
        long start = Math.min(startMs, end - min);
        long cover = Math.min(posterMs, duration - 1);
        long time = Math.max(0, Math.min(duration, position));
        if (handle == 0) start = Math.min(time, end - min);
        if (handle == 1) cover = Math.min(time, duration - 1);
        if (handle == 2) end = Math.max(time, start + min);
        return new WallpaperVideoEdit(start, end == duration ? 0 : end, cover, effect, intensity, drawerMs);
    }

    static SharedPreferences.Editor store(SharedPreferences.Editor prefs, Uri uri, WallpaperVideoEdit edit) {
        if (uri == null || DEFAULT.equals(edit)) return prefs.remove(KEY);
        return prefs.putString(KEY, edit.startMs + ":" + edit.endMs + ":" + edit.posterMs + ":"
                + edit.effect + ":" + edit.intensity + (edit.drawerMs == DRAWER_COVER ? "" : ":" + edit.drawerMs));
    }

    public static synchronized WallpaperVideoEdit saved(Uri uri) {
        if (uri == null || !uri.equals(VideoWallpaper.saved())) return DEFAULT;
        String value = HeartGramPrefs.prefs().getString(KEY, null);
        if (value == null) return DEFAULT;
        if (Objects.equals(value, cachedKey)) return cached;
        WallpaperVideoEdit result = DEFAULT;
        try {
            String[] parts = value.split(":", 6);
            if (parts.length >= 5) {
                WallpaperVideoEdit loaded = new WallpaperVideoEdit(Long.parseLong(parts[0]), Long.parseLong(parts[1]),
                        Long.parseLong(parts[2]), Integer.parseInt(parts[3]), Integer.parseInt(parts[4]));
                if (loaded.startMs <= Integer.MAX_VALUE && loaded.endMs <= Integer.MAX_VALUE
                        && loaded.posterMs <= Integer.MAX_VALUE
                        && (loaded.endMs == 0 || loaded.endMs - loaded.startMs >= MIN_LOOP_MS)) {
                    result = loaded;
                    // Keep the main edit if only the optional drawer timestamp is invalid.
                    if (parts.length == 6) result = loaded.withDrawer(Long.parseLong(parts[5]));
                }
            }
        } catch (NumberFormatException ignored) {
            // Keep the readable video usable if persisted settings are incomplete.
        }
        cached = result;
        cachedKey = value;
        return result;
    }
}
