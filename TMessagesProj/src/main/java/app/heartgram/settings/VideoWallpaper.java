package app.heartgram.settings;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.ContentDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;

import java.util.Objects;

import app.exteraless.debug.JankProfiler;
import app.heartgram.HeartGramPrefs;

/** One silent decoder per visible wallpaper. The system picker retains the original video. */
public final class VideoWallpaper extends TextureView implements TextureView.SurfaceTextureListener {
    private static final String KEY = "wallpaper_video_uri";
    private static final String OWNED = "wallpaper_video_grant";
    private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;

    private static volatile Uri cachedUri;
    private static Uri failedUri;
    private static long retryAt;

    private static final String PAUSED = "wallpaper_video_paused";

    public static Uri saved() {
        return HeartGramPrefs.prefs().getBoolean(PAUSED, false) ? null : lastVideo();
    }

    public static Uri lastVideo() {
        String stored = HeartGramPrefs.prefs().getString(KEY, null);
        if (stored == null) return cachedUri = null;
        Uri uri = cachedUri;
        if (uri != null && stored.equals(uri.toString())) return uri;
        uri = Uri.parse(stored);
        return cachedUri = ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) ? uri : null;
    }

    public static void clear(Context context) {
        // The static wallpaper is still owned by Theme. Retain one local document and its edit.
        if (saved() == null) return;
        HeartGramPrefs.prefs().edit().putBoolean(PAUSED, true).apply();
        WallpaperPoster.selected(null);
    }

    public static void forgetInactive(Context context) {
        if (saved() == null) save(context, null);
    }

    static boolean save(Context context, Uri next) {
        return save(context, next, WallpaperVideoEdit.DEFAULT);
    }

    static boolean save(Context context, Uri next, WallpaperVideoEdit edit) {
        Uri old = lastVideo();
        boolean same = Objects.equals(old, next);
        ContentResolver resolver = context.getContentResolver();
        boolean own = false;
        if (next != null && !WallpaperCompression.managed(next)) {
            if (!ContentResolver.SCHEME_CONTENT.equals(next.getScheme())) return false;
            try {
                own = true;
                for (var permission : resolver.getPersistedUriPermissions()) {
                    if (next.equals(permission.getUri()) && permission.isReadPermission()) {
                        own = false;
                        break;
                    }
                }
                if (own) resolver.takePersistableUriPermission(next, READ);
            } catch (RuntimeException denied) {
                return false;
            }
        }
        var prefs = HeartGramPrefs.prefs();
        // Re-selecting the same document can repair a revoked grant. Preserve ownership
        // of an existing grant, and never release the document we just selected.
        boolean owned = old != null && prefs.getBoolean(OWNED, false);
        boolean release = !same && owned;
        if (same && owned) own = true;
        failedUri = null;
        WallpaperVideoEdit.store(prefs.edit().putBoolean(PAUSED, false).putString(KEY, next == null ? null : next.toString())
                .putBoolean(OWNED, own), next, next == null ? WallpaperVideoEdit.DEFAULT : edit).apply();
        WallpaperPoster.selected(next);
        if (!same) WallpaperCompression.discard(old);
        if (release) {
            try {
                resolver.releasePersistableUriPermission(old, READ);
            } catch (RuntimeException alreadyRevoked) {
                // A deleted document can lose its grant before the user resets the wallpaper.
            }
        }
        return true;
    }

    private final Matrix transform = new Matrix();
    private final Utilities.Callback<Boolean> powerChanged = ignored -> updatePlayback();
    private final Runnable failed;
    private final View effectsTarget;
    private Runnable onFrameChanged;
    private boolean hasFrame;
    private Uri source;
    private WallpaperVideoEdit edit = WallpaperVideoEdit.DEFAULT;
    private boolean preview;
    private boolean active;
    private Playback playback;
    private boolean releasing;
    private int videoWidth, videoHeight;
    private boolean observingPower;
    private boolean interactive;
    private final BroadcastReceiver powerReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) interactive = false;
            else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) interactive = true;
            updatePlayback();
        }
    };

    public VideoWallpaper(Context context, Runnable failed) {
        this(context, failed, null);
    }

    public VideoWallpaper(Context context, Runnable failed, View effectsTarget) {
        super(context);
        this.failed = failed;
        this.effectsTarget = effectsTarget == null ? this : effectsTarget;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        // The cropped frame always covers the entire surface.
        setOpaque(true);
        setAlpha(0f);
        setSurfaceTextureListener(this);
    }

    public void setOnFrameChanged(Runnable callback) {
        onFrameChanged = callback;
    }

    public boolean hasFrame() {
        return hasFrame;
    }

    private void setFrame(boolean visible) {
        if (hasFrame == visible) return;
        hasFrame = visible;
        if (onFrameChanged != null) onFrameChanged.run();
    }

    private WallpaperPlayback limits = WallpaperPlayback.DEFAULT;
    private boolean timerStarted, expired;
    private final Runnable autoStop = () -> {
        if (!timerStarted || !active) return;
        expired = true;
        releasePlayer();
        // The host skips its poster while the video is opaque. Restore it before fading.
        animate().cancel();
        setFrame(false);
        animate().alpha(0f).setDuration(180).start();
    };

    private void resetTimer() {
        removeCallbacks(autoStop);
        if (expired) clearFrameAndRelease();
        timerStarted = expired = false;
    }

    void configure(WallpaperPlayback next) {
        if (limits.equals(next)) return;
        resetTimer();
        clearFrameAndRelease();
        limits = next;
    }

    public void show(Uri video, boolean resumed) {
        if (video != null && resumed) configure(WallpaperPlayback.saved());
        show(video, resumed, video == null ? WallpaperVideoEdit.DEFAULT : WallpaperVideoEdit.saved(video), false);
    }

    /** A draft preview can retry a repaired clip without changing the saved wallpaper's error state. */
    public void show(Uri video, boolean resumed, WallpaperVideoEdit draft) {
        show(video, resumed, video == null ? WallpaperVideoEdit.DEFAULT : draft, true);
    }

    private void show(Uri video, boolean resumed, WallpaperVideoEdit next, boolean preview) {
        boolean changed = !Objects.equals(source, video);
        if (changed || !edit.equals(next)) {
            if (changed || edit.startMs() != next.startMs() || edit.endMs() != next.endMs()) {
                resetTimer();
                clearFrameAndRelease();
            }
            boolean filterChanged = changed || edit.effect() != next.effect() || edit.intensity() != next.intensity();
            boolean cropChanged = !edit.crop().equals(next.crop());
            source = video;
            edit = next;
            if (filterChanged) WallpaperVideoEffects.applyVideo(this, effectsTarget, edit);
            if (cropChanged) crop();
        }
        this.preview = preview;
        active = resumed;
        updatePlayback();
    }

    public static boolean motionAllowed() {
        return SharedConfig.animationsEnabled() && LiteMode.isEnabled(LiteMode.FLAG_CHAT_BACKGROUND)
                && !HeartGramPrefs.reduceHeavyEffects();
    }

    private void updatePlayback() {
        if (!interactive || getWindowVisibility() != VISIBLE || !isShown()) {
            // Android can discard the buffers without destroying the SurfaceTexture.
            // Invalidate the host's opaque-frame shortcut before the first unlock draw.
            clearFrameAndRelease();
            return;
        }
        if (expired) return;
        if (!active) {
            // A visible chat can still be sliding offscreen. Keep its last frame for the swipe.
            releasePlayer();
        } else if (source == null || !motionAllowed()) {
            clearFrameAndRelease();
        } else if (!preview && source.equals(failedUri) && android.os.SystemClock.elapsedRealtime() < retryAt) {
            // Avoid re-opening an unreadable document on every chat transition.
            clearFrameAndRelease();
        } else if (playback == null && !releasing) {
            // Keep TextureView consuming buffers even when reusing an existing surface.
            // A zero-alpha layer can be skipped entirely by the hardware renderer.
            if (!hasFrame) setAlpha(1f / 255f);
            if (!isAvailable()) return;
            playback = new Playback();
            postDelayed(playback.timeout, 15000);
            playback.start();
        }
    }

    public void pause() {
        active = false;
        resetTimer();
        releasePlayer();
    }

    private void releasePlayer() {
        if (playback == null) return;
        Playback old = playback;
        playback = null;
        releasing = true;
        old.release();
    }

    private void clearFrameAndRelease() {
        releasePlayer();
        animate().cancel();
        setAlpha(0f);
        setFrame(false);
        videoWidth = videoHeight = 0;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        PowerManager power = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
        interactive = power == null || power.isInteractive();
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        try {
            if (Build.VERSION.SDK_INT >= 33) getContext().registerReceiver(powerReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            else getContext().registerReceiver(powerReceiver, filter);
            observingPower = true;
        } catch (SecurityException ignored) {
            // Keep the current interactive state. Never wake a decoder on a locked screen.
        }
        LiteMode.addOnPowerSaverAppliedListener(powerChanged);
        updatePlayback();
    }

    @Override protected void onDetachedFromWindow() {
        interactive = false;
        if (observingPower) {
            getContext().unregisterReceiver(powerReceiver);
            observingPower = false;
        }
        LiteMode.removeOnPowerSaverAppliedListener(powerChanged);
        resetTimer();
        clearFrameAndRelease();
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        updatePlayback();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updatePlayback();
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        updatePlayback();
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
        crop();
    }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        clearFrameAndRelease();
        return true;
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {
        Playback current = playback;
        if (current == null) return;
        boolean profile = BuildConfig.DEBUG_TOOLS && !preview && JankProfiler.isRunning();
        if ((current.textureUpdated && !profile) || texture != getSurfaceTexture()) return;
        if (profile) JankProfiler.onWallpaperFrame(current, current.fps);
        if (current.textureUpdated) return;
        current.textureUpdated = true;
        current.revealIfReady();
    }

    private void crop() {
        int w = getWidth(), h = getHeight();
        if (videoWidth <= 0 || videoHeight <= 0 || w <= 0 || h <= 0) return;
        WallpaperCrop crop = edit.crop();
        float scale = crop.scale(videoWidth, videoHeight, w, h);
        float width = videoWidth * scale, height = videoHeight * scale;
        float left = WallpaperCrop.offset(w, width, crop.x());
        transform.setScale((crop.mirror() ? -width : width) / w, height / h);
        transform.postTranslate(crop.mirror() ? w - left : left, WallpaperCrop.offset(h, height, crop.y()));
        setTransform(transform);
    }

    private static MediaItem mediaItem(Uri uri, WallpaperVideoEdit clip) {
        MediaItem.ClippingConfiguration.Builder range = new MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(clip.startMs());
        if (clip.endMs() > 0) range.setEndPositionMs(clip.endMs());
        return new MediaItem.Builder().setUri(uri).setClippingConfiguration(range.build()).build();
    }

    // The local source can only open a gallery/document URI. No HTTP,
    // audio track decoding, audio focus, wake locks or Telegram player side effects.
    private final class Playback extends HandlerThread implements Player.Listener {
        private final Runnable timeout = this::error;
        private final Context context = getContext().getApplicationContext();
        private final Uri uri = source;
        private final WallpaperVideoEdit clip = edit;
        private final int fps = limits.fps();
        private final Surface surface = new Surface(getSurfaceTexture());
        private volatile Handler worker;
        private volatile boolean closed;
        private ExoPlayer player;
        // UI thread only. The decoder and TextureView may report the first frame in either order.
        private boolean rendered, textureUpdated;

        Playback() {
            super("HG-wallpaper");
        }

        @Override protected void onLooperPrepared() {
            // Publish the handler before checking closed. A fast Back can arrive
            // before the thread has a looper, without blocking the UI on getLooper().
            worker = new Handler(Looper.myLooper());
            if (closed) {
                finish();
                return;
            }
            try {
                DefaultLoadControl buffers = new DefaultLoadControl.Builder()
                        .setBufferDurationsMs(1000, 3000, 0, 300)
                        .setTargetBufferBytes(6 * 1024 * 1024)
                        .setPrioritizeTimeOverSizeThresholds(false)
                        .build();
                // Keep clipping support and restrict all reads to the picked document.
                var sources = new DefaultMediaSourceFactory(() -> new ContentDataSource(context));
                player = new ExoPlayer.Builder(context, new WallpaperRenderers(context, fps), sources)
                        .setLooper(Looper.myLooper())
                        // A background video must not set the refresh rate of the scrolling chat.
                        .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
                        .setLoadControl(buffers)
                        .setUsePlatformDiagnostics(false)
                        .build();
                if (closed) return;
                player.setVolume(0f);
                player.setRepeatMode(Player.REPEAT_MODE_ONE);
                player.setVideoSurface(surface);
                player.addListener(this);
                player.setMediaItem(mediaItem(uri, clip));
                if (closed) return;
                player.prepare();
                if (!closed) player.play();
            } catch (RuntimeException invalid) {
                error();
            }
        }

        @Override public void onPlayerError(PlaybackException exception) {
            error();
        }

        @Override public void onPlaybackStateChanged(int state) {
            if (!closed && state == Player.STATE_READY && !player.getCurrentTracks().isTypeSelected(C.TRACK_TYPE_VIDEO)) {
                error();
            }
        }

        @Override public void onRenderedFirstFrame() {
            if (closed) return;
            VideoSize size = player.getVideoSize();
            if (size.width <= 0 || size.height <= 0) {
                error();
                return;
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (playback != this) return;
                videoWidth = Math.max(1, Math.round(size.width * size.pixelWidthHeightRatio));
                videoHeight = size.height;
                crop();
                if (rendered) return;
                rendered = true;
                revealIfReady();
            });
        }

        private void revealIfReady() {
            if (playback != this || !rendered || !textureUpdated) return;
            removeCallbacks(timeout);
            if (!timerStarted && !preview && limits.minutes() != 0) {
                timerStarted = true;
                postDelayed(autoStop, limits.minutes() * 60_000L);
            }
            if (!hasFrame) {
                animate().alpha(1f).setDuration(110).withEndAction(() -> {
                    if (onFrameChanged != null) onFrameChanged.run();
                }).start();
                setFrame(true);
            }
        }

        private void error() {
            if (closed) return;
            AndroidUtilities.runOnUIThread(() -> {
                if (playback != this) return;
                if (!preview) {
                    failedUri = uri;
                    retryAt = android.os.SystemClock.elapsedRealtime() + 30000;
                }
                clearFrameAndRelease();
                active = false;
                if (failed != null) failed.run();
            });
        }

        void release() {
            removeCallbacks(timeout);
            closed = true;
            Handler handler = worker;
            if (handler != null) handler.post(this::finish);
        }

        private void finish() {
            if (worker == null) return;
            worker = null;
            try {
                if (player != null) player.release();
            } finally {
                surface.release();
                quitSafely();
                // A quick resume may reuse the same SurfaceTexture. Hand it off only after
                // the previous decoder has detached, without blocking the main thread.
                AndroidUtilities.runOnUIThread(() -> {
                    releasing = false;
                    if (active) updatePlayback();
                });
            }
        }
    }
}
