package app.heartgram.settings;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;

import java.io.IOException;
import java.util.Objects;

import app.heartgram.HeartGramPrefs;

/** One silent decoder per visible wallpaper. The system picker retains the original video. */
public final class VideoWallpaper extends TextureView implements TextureView.SurfaceTextureListener {
    private static final String KEY = "wallpaper_video_uri";
    private static final String OWNED = "wallpaper_video_grant";
    private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;

    public static Uri saved() {
        String stored = HeartGramPrefs.prefs().getString(KEY, null);
        return stored == null ? null : Uri.parse(stored);
    }

    static boolean save(Context context, Uri next) {
        Uri old = saved();
        if (Objects.equals(old, next)) return true;
        ContentResolver resolver = context.getContentResolver();
        boolean own = false;
        if (next != null) {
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
        boolean release = old != null && prefs.getBoolean(OWNED, false);
        prefs.edit().putString(KEY, next == null ? null : next.toString()).putBoolean(OWNED, own).apply();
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
    private Runnable onFrameChanged;
    private boolean hasFrame;
    private Uri source;
    private boolean active;
    private Playback playback;
    private int videoWidth, videoHeight;

    public VideoWallpaper(Context context, Runnable failed) {
        super(context);
        this.failed = failed;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setOpaque(false);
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

    public void show(Uri video, boolean resumed) {
        if (!Objects.equals(source, video)) {
            stop();
            source = video;
        }
        active = resumed;
        updatePlayback();
    }

    public static boolean motionAllowed() {
        return SharedConfig.animationsEnabled() && LiteMode.isEnabled(LiteMode.FLAG_CHAT_BACKGROUND)
                && !HeartGramPrefs.reduceHeavyEffects();
    }

    private void updatePlayback() {
        if (!active || !isShown() || getWindowVisibility() != VISIBLE) {
            // Keep the last texture through the navigation transition, without a running decoder.
            releasePlayer();
        } else if (source == null || !isAvailable() || !motionAllowed()) {
            stop();
        } else if (playback == null) {
            playback = new Playback();
            playback.start(source, new Surface(getSurfaceTexture()));
        }
    }

    public void pause() {
        active = false;
        releasePlayer();
    }

    private void releasePlayer() {
        if (playback == null) return;
        Playback old = playback;
        playback = null;
        old.release();
    }

    private void stop() {
        releasePlayer();
        animate().cancel();
        setAlpha(0f);
        setFrame(false);
        videoWidth = videoHeight = 0;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        LiteMode.addOnPowerSaverAppliedListener(powerChanged);
        updatePlayback();
    }

    @Override protected void onDetachedFromWindow() {
        LiteMode.removeOnPowerSaverAppliedListener(powerChanged);
        stop();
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
        stop();
        return true;
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}

    private void crop() {
        int w = getWidth(), h = getHeight();
        if (videoWidth <= 0 || videoHeight <= 0 || w <= 0 || h <= 0) return;
        float ratio = (float) videoWidth * h / ((float) videoHeight * w);
        transform.setScale(Math.max(1f, ratio), Math.max(1f, 1f / ratio), w / 2f, h / 2f);
        setTransform(transform);
    }

    // File providers can block. Open, prepare, start and release on a single non-UI looper.
    private final class Playback {
        private final Runnable timeout = this::error;
        private final HandlerThread thread = new HandlerThread("HG-wallpaper");
        private Handler worker;
        private MediaPlayer player;
        private volatile boolean closed;

        void start(Uri uri, Surface surface) {
            ContentResolver resolver = getContext().getApplicationContext().getContentResolver();
            postDelayed(timeout, 15000);
            thread.start();
            worker = new Handler(thread.getLooper());
            worker.post(() -> {
                try (AssetFileDescriptor fd = resolver.openAssetFileDescriptor(uri, "r")) {
                    if (closed) return;
                    if (fd == null) throw new IOException();
                    player = new MediaPlayer();
                    player.setOnErrorListener((mp, what, extra) -> {
                        error();
                        return true;
                    });
                    player.setOnPreparedListener(mp -> {
                        if (closed) return;
                        try {
                            if (mp.getVideoWidth() <= 0 || mp.getVideoHeight() <= 0) {
                                error();
                                return;
                            }
                            mp.setVolume(0f, 0f);
                            mp.setLooping(true);
                            mp.start();
                        } catch (RuntimeException invalid) {
                            error();
                        }
                    });
                    player.setOnInfoListener((mp, what, extra) -> {
                        if (!closed && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                            int w = mp.getVideoWidth(), h = mp.getVideoHeight();
                            AndroidUtilities.runOnUIThread(() -> {
                                if (playback != this) return;
                                removeCallbacks(timeout);
                                videoWidth = w;
                                videoHeight = h;
                                crop();
                                setFrame(true);
                                animate().alpha(1f).setDuration(180).start();
                            });
                        }
                        return false;
                    });
                    player.setSurface(surface);
                    if (fd.getDeclaredLength() < 0) player.setDataSource(fd.getFileDescriptor());
                    else player.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getDeclaredLength());
                    if (!closed) player.prepareAsync();
                } catch (IOException | RuntimeException invalid) {
                    error();
                } finally {
                    surface.release();
                }
            });
        }

        private void error() {
            AndroidUtilities.runOnUIThread(() -> {
                if (playback != this) return;
                stop();
                active = false;
                if (failed != null) failed.run();
            });
        }

        void release() {
            removeCallbacks(timeout);
            closed = true;
            worker.post(() -> {
                try {
                    if (player != null) player.release();
                } finally {
                    thread.quitSafely();
                }
            });
        }
    }
}
