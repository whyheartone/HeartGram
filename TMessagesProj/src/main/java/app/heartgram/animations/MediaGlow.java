package app.heartgram.animations;

import app.heartgram.performance.Perf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.ImageReceiver;
import org.telegram.ui.Components.AnimatedFileDrawable;
import org.telegram.ui.Components.ClippingImageView;
import org.telegram.ui.Components.RLottieDrawable;
import org.telegram.ui.PhotoViewer;

import app.heartgram.HeartGramPrefs;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;


/**
 * Свечение медиа (как в opexGram): при просмотре фото за ним мягкий ореол его же цветов.
 * Под картинкой PhotoViewer (и под её копией во время анимации открытия) рисуется
 * сильно размытая уменьшенная копия, чуть больше самой картинки.
 *
 * Фото: ореол считается сразу по тому, что уже есть (миниатюра, потом полное фото), и заранее для
 * соседних фото, чтобы при листании он был на месте с первого кадра.
 * Видео и GIF: кадр берётся несколько раз в секунду, ореол плавно перетекает за картинкой.
 */
public final class MediaGlow {
    public static final String[] SIZES = {"Маленький", "Средний", "Большой", "Огромный", "Ну ты не борщи"};
    /** Поля размытой копии в px копии: чем больше, тем дальше ореол выходит за картинку. */
    private static final int[] PADS = {12, 22, 36, 56, 76};
    private static final int CORE = 64;
    /** Как часто брать кадр видео; за сколько ореол «дотекает» до нового кадра; как часто перерисовывать, мс. */
    private static final long SAMPLE_MS = 160, FLOW_MS = 260, FRAME_MS = 33;

    private static final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private static final RectF rect = new RectF();
    private static final RectF frameRect = new RectF();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static ExecutorService worker;

    // ── статичные картинки: несколько готовых ореолов (текущее фото и соседние) ──
    private static final int CACHE = 24;
    private static final Object[] cacheKey = new Object[CACHE]; // WeakReference<Object>
    private static final Bitmap[] cacheGlow = new Bitmap[CACHE];
    private static final int[] cachePad = new int[CACHE];
    private static int cacheNext;

    // ── плавное появление свечения (0 -> 1 за FADE_IN_MS) ──
    private static final long FADE_IN_MS = 350;
    private static final int FADE_SLOTS = 12;
    private static final Object[] fadeOwner = new Object[FADE_SLOTS]; // WeakReference<Object>
    private static final long[] fadeStartMs = new long[FADE_SLOTS];
    private static final long[] fadeMissMs = new long[FADE_SLOTS];
    private static int fadeNext;
    private static final class GlowTransition {
        Bitmap current, previous;
        WeakReference<Bitmap> source;
        String imageKey;
        long start;
        int pad, previousPad;
    }
    private static final java.util.WeakHashMap<Object, GlowTransition> transitions = new java.util.WeakHashMap<>();
    private static long lastClipStartMs, lastClipGlowDrawnMs;
    private static WeakReference<Bitmap> lastClipSource;
    private static boolean fadeFramePosted;

    // ── движущаяся картинка (видео, GIF): показанный ореол плавно подтягивается к последнему кадру ──
    private static int[] dynShown, dynTarget;
    private static Bitmap dynBmp;
    private static int dynW, dynH, dynPad;
    private static long dynStepAt, dynLastSample, dynInvalidateAt;
    private static boolean dynBusy, dynSettled = true, pausedSampled;
    private static WeakReference<Object> dynOwner = new WeakReference<>(null);
    private static WeakReference<Object> motionContent = new WeakReference<>(null);
    private static int motionVersion;
    private static Bitmap copyingFrame;
    private static WeakReference<View> videoHost = new WeakReference<>(null);
    private static boolean tickerOn;

    private MediaGlow() {
    }

    private static volatile int enabledCache = -1;

    public static boolean enabled() {
        int c = enabledCache;
        if (c < 0) {
            c = HeartGramPrefs.prefs().getBoolean("media_glow", false) ? 1 : 0;
            enabledCache = c;
        }
        return c == 1 && !HeartGramPrefs.weakDeviceMode() && !HeartGramPrefs.reduceHeavyEffects();
    }

    /** Вызывается из настроек при переключении. */
    public static void refreshEnabled() {
        enabledCache = -1;
    }

    /** Свечение под видео тратит батарею (кадр берётся постоянно), поэтому отдельный переключатель. */
    static boolean videoEnabled() {
        return HeartGramPrefs.prefs().getBoolean("media_glow_video", true);
    }

    public static int size() {
        return Math.max(0, Math.min(SIZES.length - 1, HeartGramPrefs.prefs().getInt("media_glow_size", 2)));
    }

    private static PhotoViewer viewer() {
        return PhotoViewer.hasInstance() ? PhotoViewer.getInstance() : null;
    }

    /**
     * Из PhotoViewer прямо перед рисованием картинки (центральной или соседней при листании):
     * под ней рисуется ореол. Соседние фото готовим заранее, чтобы при листании ореол не опаздывал.
     */
    public static void beforeImageDraw(Canvas canvas, ImageReceiver self, ImageReceiver c, ImageReceiver l, ImageReceiver r) {
        if (!enabled() || self == null || (self != c && self != l && self != r)) {
            return;
        }
        try {
            RectF reg = self.getDrawRegion();
            // не getCurrentAlpha: он идёт от 0 при подмене миниатюры полным фото, и ореол «проседал»
            float a = self.getAlpha();
            Bitmap b = still(self);
            if (b != null) {
                // соседняя картинка при листании не должна заходить ореолом на центральную
                RectF cr = self != c && c != null && android.os.Build.VERSION.SDK_INT >= 26 ? c.getDrawRegion() : null;
                if (cr != null && cr.width() > 0) {
                    canvas.save();
                    try {
                        canvas.clipOutRect(cr);
                        drawStill(canvas, b, reg, a, self, null);
                    } finally {
                        canvas.restore();
                    }
                } else {
                    drawStill(canvas, b, reg, a, self, null);
                }
            } else {
                android.graphics.drawable.Drawable d = self.getDrawable(); // GIF, превью видео и т.п.
                if (d != null && self == c) {
                    drawMoving(canvas, self, d, reg, a);
                } else {
                    fadeAlpha(self, false, null);
                }
            }
            if (self == c) {
                prepare(l);
                prepare(r);
            }
        } catch (Throwable t) {
            android.util.Log.w("HeartGramGlow", "свечение медиа: " + t);
        }
    }

    /** Из ClippingImageView.onDraw: анимация открытия и закрытия, картинку рисует копия. */
    public static void beforeClippingDraw(Canvas canvas, ClippingImageView view, Bitmap b, RectF r) {
        if (!enabled() || view == null || view.getVisibility() != View.VISIBLE) {
            return;
        }
        try {
            PhotoViewer v = viewer();
            if (v == null || !v.hgIsAnimatingView(view) || b == null || b.isRecycled() || r == null) {
                return;
            }
            float clipAlpha = v.hgClipGlowAlpha(view);
            if (clipAlpha <= 0.01f) {
                return;
            }
            drawStill(canvas, b, r, clipAlpha, null, view);
        } catch (Throwable t) {
            android.util.Log.w("HeartGramGlow", "свечение при открытии: " + t);
        }
    }

    /** Из PhotoViewer для первого стоп-кадра видео (videoFrameBitmap), пока ещё не рисуется Texture/Surface. */
    public static void beforeBitmapDraw(Canvas canvas, Object owner, Bitmap b, float left, float top, float w, float h, float alpha) {
        if (!enabled() || b == null || b.isRecycled() || w <= 0 || h <= 0) {
            return;
        }
        try {
            frameRect.set(left, top, left + w, top + h);
            drawStill(canvas, b, frameRect, alpha, owner instanceof ImageReceiver ? (ImageReceiver) owner : null, null);
        } catch (Throwable t) {
            android.util.Log.w("HeartGramGlow", "свечение кадра видео: " + t);
        }
    }

    /** Готовая картинка приёмника: полное фото, а пока оно грузится — миниатюра. */
    private static Bitmap still(ImageReceiver receiver) {
        if (receiver == null) {
            return null;
        }
        // ImageReceiver.getBitmap() can be a reused decoder buffer, not a
        // still image. Never put that mutable frame into the photo cache.
        android.graphics.drawable.Drawable drawable = receiver.getDrawable();
        if (drawable instanceof AnimatedFileDrawable || drawable instanceof RLottieDrawable) return null;
        Bitmap b = receiver.getBitmap();
        if (b == null || b.isRecycled()) {
            b = receiver.getThumbBitmap();
        }
        return b == null || b.isRecycled() ? null : b;
    }

    private static void prepare(ImageReceiver receiver) {
        try {
            Bitmap b = still(receiver);
            if (b != null) {
                cachedGlow(b, PADS[size()], null);
            }
        } catch (Throwable ignored) {
        }
    }

    // UI thread only. Hold at most the visible picture, its two neighbours and
    // an opening frame until the result is actually published, not just computed.
    private static final int MAX_PENDING = 4;
    private static int generation;
    private static boolean retryViewer;
    private static WeakReference<View> retryClip;
    private static final java.util.Set<Bitmap> pending = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    /**
     * Full-size images are blurred off the UI thread. Cache only by source bitmap:
     * PhotoViewer reuses each ImageReceiver for different photos during a swipe.
     */
    @SuppressWarnings("unchecked")
    private static Bitmap cachedGlow(final Bitmap b, final int pad, final View invalidateView) {
        for (int i = 0; i < CACHE; i++) {
            WeakReference<Object> k = (WeakReference<Object>) cacheKey[i];
            if (cacheGlow[i] == null) {
                continue;
            }
            if (k != null && k.get() == b && cachePad[i] == pad) {
                return cacheGlow[i];
            }
        }
        // A thumbnail should still be available in the first frame when all
        // full-resolution slots are occupied by previous swipes.
        if ((long) b.getWidth() * b.getHeight() <= 150_000L) {
            Bitmap glow = blurred(b, pad);
            if (glow == null) return null;
            cache(b, pad, glow);
            return glow;
        }
        if (pending.size() >= MAX_PENDING || !pending.add(b)) {
            retryViewer = true;
            if (invalidateView != null && (retryClip == null || retryClip.get() != invalidateView)) {
                retryClip = new WeakReference<>(invalidateView);
            }
            return null;
        }
        final int requestGeneration = generation;
        final WeakReference<View> viewRef = new WeakReference<>(invalidateView);
        try {
            ensureWorker();
            worker.execute(() -> {
                // Both the scale and the final allocation happen off the UI thread.
                final Bitmap glow = blurred(b, pad);
                main.post(() -> {
                    boolean publish = requestGeneration == generation && !b.isRecycled() && glow != null;
                    try {
                        if (publish) cache(b, pad, glow);
                    } finally {
                        pending.remove(b);
                    }
                    // Dropped requests retry via the current UI, never by queuing
                    // stale image references. This also covers a failed old job.
                    boolean redraw = retryViewer || publish;
                    retryViewer = false;
                    View retry = retryClip == null ? null : retryClip.get();
                    retryClip = null;
                    View iv = publish ? viewRef.get() : null;
                    if (iv != null) iv.invalidate();
                    if (retry != null && retry != iv) retry.invalidate();
                    PhotoViewer v = redraw ? viewer() : null;
                    if (v != null) v.hgInvalidate();
                });
            });
        } catch (RuntimeException e) {
            pending.remove(b);
            throw e;
        }
        return null;
    }

    private static void cache(Bitmap source, int pad, Bitmap glow) {
        int i = cacheNext;
        cacheNext = (cacheNext + 1) % CACHE;
        cacheKey[i] = new WeakReference<>(source);
        cacheGlow[i] = glow;
        cachePad[i] = pad;
    }

    // Drop references, never recycle bitmaps owned by a receiver or a display
    // list. Pending slots drain normally, even through a fast close/reopen.
    public static void onViewerClosed() {
        generation++;
        Arrays.fill(cacheKey, null);
        Arrays.fill(cacheGlow, null);
        Arrays.fill(fadeOwner, null);
        transitions.clear();
        retryViewer = false;
        retryClip = null;
        lastClipStartMs = lastClipGlowDrawnMs = 0;
        lastClipSource = null;
        onMotionMediaChanged();
    }

    /** The same video surface can be rebound without ever leaving the window. */
    public static void onMotionMediaChanged() {
        Object old = dynOwner.get();
        if (old != null) forgetFade(old);
        videoHost.clear();
        motionContent.clear();
        motionVersion++;
        copyingFrame = null; // PixelCopy owns it until its callback
        dynOwner.clear();
        dynBmp = null;
        dynShown = dynTarget = null;
        dynSettled = true;
        pausedSampled = false;
        main.removeCallbacks(ticker);
        tickerOn = false;
    }

    private static void forgetFade(Object owner) {
        for (int i = 0; i < FADE_SLOTS; i++) {
            WeakReference<?> ref = (WeakReference<?>) fadeOwner[i];
            if (ref != null && ref.get() == owner) {
                fadeOwner[i] = null;
                fadeStartMs[i] = fadeMissMs[i] = 0L;
                return;
            }
        }
    }

    private static float fadeAlpha(Object owner, boolean ready, View host) {
        return fadeAlpha(owner, ready, host, false);
    }

    @SuppressWarnings("unchecked")
    private static float fadeAlpha(Object owner, boolean ready, View host, boolean inheritClip) {
        long now = SystemClock.uptimeMillis();
        // A settled viewer need not draw every frame. Inactivity alone is not
        // a content change: keep fade state until a miss, eviction or viewer close.
        if (owner == null) {
            return ready ? 1f : 0f;
        }
        int found = -1;
        for (int i = 0; i < FADE_SLOTS; i++) {
            WeakReference<Object> ref = (WeakReference<Object>) fadeOwner[i];
            if (ref != null && ref.get() == owner) {
                found = i;
                break;
            }
        }
        if (!ready) {
            if (found >= 0) {
                if (fadeMissMs[found] == 0L) {
                    fadeMissMs[found] = now;
                } else if (now - fadeMissMs[found] > 180L) {
                    fadeOwner[found] = null;
                    fadeStartMs[found] = 0L;
                    fadeMissMs[found] = 0L;
                }
            }
            return 0f;
        }
        if (found >= 0) {
            if (fadeMissMs[found] != 0L && now - fadeMissMs[found] > 180L) {
                fadeStartMs[found] = now;
            }
            fadeMissMs[found] = 0L;
        }
        long start;
        if (found >= 0 && fadeStartMs[found] > 0L) {
            start = fadeStartMs[found];
        } else {
            // Наследуем момент старта только если ореол уже рисовался при открытии; иначе плавно появляемся с нуля.
            if (inheritClip && !(owner instanceof ClippingImageView) && lastClipGlowDrawnMs > 0L
                    && now - lastClipGlowDrawnMs <= 160L && lastClipStartMs > 0L) {
                start = lastClipStartMs;
            } else {
                start = now;
            }
            int slot = found >= 0 ? found : fadeNext;
            if (found < 0) {
                fadeNext = (fadeNext + 1) % FADE_SLOTS;
            }
            fadeOwner[slot] = new WeakReference<>(owner);
            fadeStartMs[slot] = start;
            fadeMissMs[slot] = 0L;
            if (owner instanceof ClippingImageView) {
                lastClipStartMs = start;
            }
        }
        float p = Math.max(0f, Math.min(1f, (now - start) / (float) FADE_IN_MS));
        if (p < 1f) {
            requestFadeFrame(host);
            return p * p * (3f - 2f * p);
        }
        return 1f;
    }

    private static void requestFadeFrame(View host) {
        if (host != null) {
            host.postInvalidateOnAnimation();
            return;
        }
        requestViewerFrame(16L);
    }

    private static void requestViewerFrame(long delay) {
        if (!fadeFramePosted) {
            fadeFramePosted = true;
            main.postDelayed(() -> {
                fadeFramePosted = false;
                PhotoViewer v = viewer();
                if (v != null) {
                    v.hgInvalidate();
                }
            }, delay);
        }
    }

    private static void drawStill(Canvas canvas, Bitmap b, RectF r, float alpha, ImageReceiver receiver, View host) {
        // Neighbours may be prefetched or drawn fully transparent during page changes.
        // Prepare the cached bitmap elsewhere, but start its fade only once visible.
        if (alpha <= 0f || r == null || r.width() <= 0 || r.height() <= 0) return;
        int pad = PADS[size()];
        Bitmap glowSource = b;
        Bitmap glow = cachedGlow(b, pad, host);
        Bitmap thumb = receiver == null ? null : receiver.getThumbBitmap();
        if (glow == null && thumb != null && thumb != b && !thumb.isRecycled()) {
            // Only reuse the thumbnail of the currently bound photo.
            glow = cachedGlow(thumb, pad, host);
            glowSource = thumb;
        }
        Object fadeKey = host != null ? host : receiver != null ? receiver : b;
        String imageKey = receiver == null ? null : receiver.getImageKey();
        GlowTransition transition = transitions.get(fadeKey);
        Bitmap previousSource = transition == null || transition.source == null ? null : transition.source.get();
        if (transition != null) {
            // The original image key is already set while its thumbnail is
            // displayed. For keyless media, require actual bitmap identity.
            boolean samePhoto = transition.imageKey != null && imageKey != null
                    ? transition.imageKey.equals(imageKey)
                    : previousSource != null && (previousSource == b || previousSource == thumb);
            if (!samePhoto) {
                forgetFade(fadeKey);
                transitions.remove(fadeKey);
                transition = null;
            }
        }
        // A receiver may already have discarded its thumbnail before the larger
        // image's worker result arrives. Keep the last published glow for this key.
        if (glow == null && transition != null && transition.current != null && !transition.current.isRecycled()) {
            glow = transition.current;
            pad = transition.pad;
        }
        Bitmap clipSource = lastClipSource == null ? null : lastClipSource.get();
        boolean sameClip = clipSource != null && (clipSource == b || clipSource == thumb);
        float fade = fadeAlpha(fadeKey, glow != null, host, sameClip);
        if (glow == null) {
            return;
        }
        // The thumbnail can already be fully visible when the full-size blur arrives.
        if (transition == null) {
            transition = new GlowTransition();
            transitions.put(fadeKey, transition);
        }
        transition.imageKey = imageKey;
        if (transition.current != glow) {
            // The media identity was already checked above. This also covers a
            // thumbnail which is no longer retained and a live change of radius.
            transition.previous = transition.current;
            transition.previousPad = transition.pad;
            transition.source = new WeakReference<>(glowSource);
            transition.current = glow;
            transition.pad = pad;
            transition.start = SystemClock.uptimeMillis();
        }
        if (transition.previous != null) {
            float t = Math.min(1f, (SystemClock.uptimeMillis() - transition.start) / 220f);
            if (t < 1f && !transition.previous.isRecycled()) {
                t = t * t * (3f - 2f * t);
                blit(canvas, transition.previous, transition.previousPad, r, alpha * fade * (1f - t));
                fade *= t;
                requestFadeFrame(host);
            } else {
                transition.previous = null;
            }
        }
        if (glow != null && host instanceof ClippingImageView && fade > 0.01f && alpha > 0.01f) {
            lastClipGlowDrawnMs = SystemClock.uptimeMillis();
            if (clipSource != glowSource) lastClipSource = new WeakReference<>(glowSource);
        }
        blit(canvas, glow, pad, r, alpha * fade);
    }

    private static android.graphics.ColorMatrixColorFilter boostFilter;

    /** Тёмные фото давали еле заметный ореол: слегка поднимаем яркость и насыщенность. */
    private static android.graphics.ColorMatrixColorFilter boost() {
        if (boostFilter == null) {
            android.graphics.ColorMatrix m = new android.graphics.ColorMatrix();
            m.setSaturation(1.5f);
            android.graphics.ColorMatrix b = new android.graphics.ColorMatrix(new float[]{
                    1.45f, 0, 0, 0, 16, 0, 1.45f, 0, 0, 16, 0, 0, 1.45f, 0, 16, 0, 0, 0, 1, 0});
            m.postConcat(b);
            boostFilter = new android.graphics.ColorMatrixColorFilter(m);
        }
        return boostFilter;
    }

    /** Ядро копии совпадает с картинкой, поля уходят наружу. */
    private static void blit(Canvas canvas, Bitmap glow, int pad, RectF r, float alpha) {
        if (glow == null || r == null || r.width() <= 0 || r.height() <= 0 || alpha <= 0f) {
            return;
        }
        float gx = r.width() * pad / Math.max(1, glow.getWidth() - 2 * pad);
        float gy = r.height() * pad / Math.max(1, glow.getHeight() - 2 * pad);
        rect.set(r.left - gx, r.top - gy, r.right + gx, r.bottom + gy);
        paint.setColorFilter(boost());
        paint.setAlpha((int) (255 * Math.max(0f, Math.min(1f, alpha))));
        canvas.drawBitmap(glow, null, rect, paint);
    }

    // ── движущаяся картинка ─────────────────────────────────────────────

    private static void ensureWorker() {
        if (worker == null) {
            worker = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "hg-glow");
                t.setPriority(Thread.NORM_PRIORITY - 1);
                return t;
            });
        }
    }

    private static void selectMotion(Object content) {
        if (motionContent.get() == content) return;
        motionContent = new WeakReference<>(content);
        motionVersion++;
        pausedSampled = false;
        dynOwner.clear();
    }

    /** Новый кадр: размываем в фоне, результат становится целью, к которой плавно идёт показанный ореол. */
    private static void push(final Object owner, final Bitmap frame, final View toInvalidate) {
        // Callers pass a private snapshot, never the source/decoder bitmap.
        if (frame == null) return;
        if (dynBusy) {
            frame.recycle();
            return;
        }
        dynBusy = true;
        final int pad = PADS[size()];
        final int requestVersion = motionVersion;
        ensureWorker();
        worker.execute(() -> {
            final int[] dims = new int[2];
            final int[] px;
            try {
                px = blurredPixels(frame, pad, dims);
            } finally {
                frame.recycle();
            }
            main.post(() -> {
                dynBusy = false;
                if (px != null && requestVersion == motionVersion
                        && (!(owner instanceof ImageReceiver)
                        || ((ImageReceiver) owner).getDrawable() == motionContent.get())) {
                    accept(owner, px, dims[0], dims[1], pad);
                    if (toInvalidate != null) {
                        toInvalidate.invalidate();
                    } else {
                        // The GIF may have paused while its last sample was processed.
                        requestViewerFrame(FRAME_MS);
                    }
                }
            });
        });
    }

    private static void accept(Object owner, int[] px, int w, int h, int pad) {
        boolean same = dynOwner.get() == owner && dynBmp != null && dynW == w && dynH == h && dynPad == pad;
        // A newer target must not restart an in-flight interpolation clock.
        if (!same || dynSettled) {
            dynStepAt = SystemClock.uptimeMillis();
            dynInvalidateAt = 0;
        }
        dynTarget = px;
        if (!same) {
            if (dynOwner.get() != owner) {
                // A fresh drawable may have the same ImageReceiver as the last GIF.
                // Its first frame must never inherit an unrelated full-opacity glow.
                forgetFade(owner);
                transitions.remove(owner);
            }
            dynShown = px.clone();
            dynW = w;
            dynH = h;
            dynPad = pad;
            dynBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            dynBmp.setPixels(dynShown, 0, w, 0, 0, w, h);
            dynOwner = new WeakReference<>(owner);
            dynSettled = true;
        } else {
            dynSettled = false;
        }
    }

    /** Шаг перетекания: показанные цвета идут к цели по экспоненте. true — ещё не дошли. */
    private static boolean step() {
        if (dynSettled || dynShown == null || dynTarget == null || dynShown.length != dynTarget.length) {
            return false;
        }
        long now = SystemClock.uptimeMillis();
        // The player can redraw at 120 Hz or more. Reuse the bitmap between glow
        // frames, keeping the full elapsed time for the next interpolation step.
        long elapsed = now - dynStepAt;
        if (elapsed < FRAME_MS) return true;
        float dt = Math.min(100, elapsed);
        dynStepAt = now;
        int k = Math.max(1, Math.min(256, Math.round(256f * (1f - (float) Math.exp(-dt / FLOW_MS)))));
        boolean moving = false, changed = false;
        for (int i = 0; i < dynShown.length; i++) {
            int s = dynShown[i], t = dynTarget[i];
            if (s == t) {
                continue;
            }
            changed = true;
            int sa = s >>> 24, sr = (s >> 16) & 255, sg = (s >> 8) & 255, sb = s & 255;
            int ta = t >>> 24, tr = (t >> 16) & 255, tg = (t >> 8) & 255, tb = t & 255;
            int da = ta - sa, dr = tr - sr, dg = tg - sg, db = tb - sb;
            int m = Math.max(Math.max(Math.abs(da), Math.abs(dr)), Math.max(Math.abs(dg), Math.abs(db)));
            if (m <= 2) {
                dynShown[i] = t;
                continue;
            }
            // Signed >> rounds negative velocities down but used to truncate
            // small positive velocities to zero forever on a paused frame.
            int next = (toward(sa, da, k) << 24) | (toward(sr, dr, k) << 16)
                    | (toward(sg, dg, k) << 8) | toward(sb, db, k);
            dynShown[i] = next;
            moving |= next != t;
        }
        if (changed) dynBmp.setPixels(dynShown, 0, dynW, 0, 0, dynW, dynH);
        dynSettled = !moving;
        return !dynSettled;
    }

    private static int toward(int from, int delta, int k) {
        return from + ((delta * k + (delta > 0 ? 255 : 0)) >> 8);
    }

    private static boolean hasVisiblePixels(int[] px) {
        if (px == null) {
            return false;
        }
        for (int i = 0; i < px.length; i += 7) {
            if ((px[i] >>> 24) > 8) {
                return true;
            }
        }
        return false;
    }

    private static void drawDynamic(Canvas canvas, Object owner, RectF r, float alpha, View host) {
        if (alpha <= 0f) return;
        boolean ready = dynOwner.get() == owner && dynBmp != null;
        float fade = fadeAlpha(owner, ready, host);
        if (!ready) {
            return;
        }
        boolean more = step();
        blit(canvas, dynBmp, dynPad, r, alpha * fade);
        if (more && fade >= 1f) { // A running fade already requested the next display frame.
            long now = SystemClock.uptimeMillis();
            long due = dynStepAt + FRAME_MS;
            if (host == null) {
                requestViewerFrame(Math.max(0, due - now));
            } else if (now >= dynInvalidateAt) {
                dynInvalidateAt = due;
                host.postInvalidateDelayed(Math.max(0, due - now));
            }
        }
    }

    /** GIF и видео, которые рисует сам ImageReceiver. */
    private static void drawMoving(Canvas canvas, ImageReceiver owner, android.graphics.drawable.Drawable d, RectF r, float alpha) {
        long now = SystemClock.uptimeMillis();
        // A different GIF invalidates in-flight work, even if the receiver is reused.
        selectMotion(d);
        boolean first = dynOwner.get() != owner || dynBmp == null;
        if (first || (!dynBusy && videoEnabled() && now - dynLastSample >= SAMPLE_MS)) {
            dynLastSample = now;
            Bitmap source = owner.getBitmap();
            Bitmap frame = source == null || source.isRecycled() ? frameOf(d) : shrink(source);
            // createScaledBitmap may return an input of exactly the desired size.
            if (frame != null && frame == source) frame = source.copy(Bitmap.Config.ARGB_8888, false);
            if (first && frame != null) {
                try {
                    int pad = PADS[size()];
                    int[] dims = new int[2];
                    int[] px = blurredPixels(frame, pad, dims);
                    if (hasVisiblePixels(px)) accept(owner, px, dims[0], dims[1], pad);
                } finally {
                    frame.recycle();
                }
            } else {
                push(owner, frame, null);
            }
        }
        drawDynamic(canvas, owner, r, alpha, null);
    }

    /**
     * Видео в просмотрщике: PhotoViewer.onDraw рисует слой с видео сам, конвейер вставляет этот вызов
     * прямо перед ним (холст уже сдвинут и растянут так, что слой занимает 0,0 – ширина,высота).
     */
    public static void video(View host, Canvas canvas) {
        if (host == null || canvas == null || !enabled() || !videoEnabled()) {
            return;
        }
        if (videoHost.get() != host) {
            videoHost = new WeakReference<>(host);
            copyingFrame = null;
        }
        selectMotion(host);
        startTicker();
        frameRect.set(0, 0, host.getWidth(), host.getHeight());
        View parent = host.getParent() instanceof View ? (View) host.getParent() : null;
        drawDynamic(canvas, host, frameRect, 1f, parent);
    }

    private static final Runnable ticker = MediaGlow::tick;

    /** A SurfaceView can resume or show a new paused frame after seeking without redrawing its parent. */
    public static void onVideoFrameChanged() {
        View host = videoHost.get();
        if (host == null || motionContent.get() != host) return;
        pausedSampled = false;
        startTicker();
    }

    private static void startTicker() {
        if (tickerOn || pausedSampled) {
            return;
        }
        tickerOn = true;
        main.post(ticker);
    }

    private static boolean visibleVideo(View host) {
        return host != null && motionContent.get() == host && host.isAttachedToWindow()
                && host.getWindowVisibility() == View.VISIBLE && host.isShown();
    }

    private static void tick() {
        View host = videoHost.get();
        if (!visibleVideo(host) || !enabled() || !videoEnabled()) {
            tickerOn = false;
            return;
        }
        PhotoViewer v = viewer();
        boolean playing = v != null && v.hgIsPlaying();
        try {
            if (playing) {
                pausedSampled = false;
                sample(host);
            } else if (!pausedSampled && !dynBusy && copyingFrame == null) {
                pausedSampled = true;
                sample(host);
            }
        } catch (Throwable t) {
            android.util.Log.w("HeartGramGlow", "свечение видео: " + t);
        }
        // After the final sample the player callback restarts us. No polling at rest.
        if (pausedSampled) tickerOn = false;
        else main.postDelayed(ticker, SAMPLE_MS);
    }

    private static View find(View v, Class<?> type) {
        if (type.isInstance(v) && v.getVisibility() == View.VISIBLE && v.getWidth() > 0) {
            return v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = find(g.getChildAt(i), type);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    /** Маленький кадр видео: TextureView отдаёт его сразу, SurfaceView — через PixelCopy. */
    private static void sample(final View host) {
        if (dynBusy || copyingFrame != null || host.getWidth() <= 0 || host.getHeight() <= 0) {
            return;
        }
        int w = 64, h = Math.max(8, Math.min(128, Math.round(64f * host.getHeight() / host.getWidth())));
        final View invalidate = host.getParent() instanceof View ? (View) host.getParent() : host;
        View tv = find(host, TextureView.class);
        if (tv != null) {
            if (!((TextureView) tv).isAvailable()) {
                return;
            }
            Bitmap frame;
            try (var timing = Perf.GLOW_READBACK.start()) {
                frame = ((TextureView) tv).getBitmap(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888));
            }
            push(host, frame, invalidate);
            return;
        }
        View sv = find(host, SurfaceView.class);
        if (sv == null || android.os.Build.VERSION.SDK_INT < 24) {
            return;
        }
        android.view.Surface surface = ((SurfaceView) sv).getHolder().getSurface();
        if (surface == null || !surface.isValid()) {
            return;
        }
        final Bitmap frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        copyingFrame = frame;
        final int requestVersion = motionVersion;
        try {
            android.view.PixelCopy.request((SurfaceView) sv, frame, result -> {
                if (copyingFrame == frame) copyingFrame = null;
                if (result == android.view.PixelCopy.SUCCESS && requestVersion == motionVersion
                        && videoHost.get() == host && visibleVideo(host)) {
                    push(host, frame, invalidate);
                } else {
                    frame.recycle();
                }
            }, main);
        } catch (RuntimeException error) {
            copyingFrame = null;
            frame.recycle();
            throw error;
        }
    }

    /** Текущий кадр Drawable в маленький битмап (границы Drawable возвращаются как были). */
    private static Bitmap frameOf(android.graphics.drawable.Drawable d) {
        try {
            int iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
            if (iw <= 0 || ih <= 0) {
                iw = d.getBounds().width();
                ih = d.getBounds().height();
            }
            if (iw <= 0 || ih <= 0) {
                return null;
            }
            int w = 96, h = Math.max(8, Math.round(96f * ih / iw));
            if (h > 192) {
                w = Math.max(8, Math.round(192f * iw / ih));
                h = 192;
            }
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            android.graphics.Rect old = new android.graphics.Rect(d.getBounds());
            try {
                d.setBounds(0, 0, w, h);
                d.draw(new Canvas(out));
            } finally {
                d.setBounds(old);
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Маленькая сильно размытая копия с прозрачными полями pad по краям. */
    private static Bitmap blurred(Bitmap src, int pad) {
        try {
            int[] dims = new int[2];
            int[] px = blurredPixels(src, pad, dims);
            return px == null ? null : Bitmap.createBitmap(px, dims[0], dims[1], Bitmap.Config.ARGB_8888);
        } catch (RuntimeException | OutOfMemoryError error) {
            android.util.Log.w("HeartGramGlow", "bitmap allocation: " + error);
            return null;
        }
    }

    /** Уменьшенная копия исходной картинки (быстро, на главном потоке): дальше размытие считается в фоне. */
    private static Bitmap shrink(Bitmap src) {
        try {
            int w = CORE, h = Math.max(8, Math.round((float) CORE * src.getHeight() / Math.max(1, src.getWidth())));
            if (h > CORE * 2) {
                h = CORE * 2;
                w = Math.max(8, Math.round(CORE * 2f * src.getWidth() / Math.max(1, src.getHeight())));
            }
            Bitmap s = android.os.Build.VERSION.SDK_INT >= 26 && src.getConfig() == Bitmap.Config.HARDWARE ? src.copy(Bitmap.Config.ARGB_8888, false) : src;
            if (s == null || s.isRecycled()) {
                return null;
            }
            Bitmap scaled = null;
            try {
                scaled = Bitmap.createScaledBitmap(s, w, h, true);
                return scaled;
            } finally {
                if (s != src && s != scaled) s.recycle();
            }
        } catch (Throwable t) {
            android.util.Log.w("HeartGramGlow", "уменьшение для свечения: " + t);
            return null;
        }
    }

    private static int[] blurredPixels(Bitmap src, int pad, int[] dims) {
        Bitmap small = shrink(src);
        if (small == null) return null;
        try {
            return blurSmall(small, pad, dims);
        } finally {
            if (small != src) small.recycle();
        }
    }

    /**
     * Пиксели размытой копии; dims получает {ширина, высота}. Три прохода box blur радиусом pad/3 дают
     * мягкий (почти гауссов) спад, который доходит ровно до края копии. Прозрачность сглаживается, а к цвету
     * добавляется лёгкий шум (дизеринг): без него плавные градиенты в 8 битах давали заметные полосы.
     */
    private static int[] blurSmall(Bitmap small, int pad, int[] dims) {
        Perf.Sample javaTiming = null;
        try {
            int w = small.getWidth(), h = small.getHeight();
            int W = w + pad * 2, H = h + pad * 2;
            int[] px = new int[W * H];
            int[] in = new int[w * h];
            small.getPixels(in, 0, w, 0, 0, w, h);
            if (BuildConfig.HEARTGRAM_NATIVE_GLOW && GlowNative.process(in, px, w, h, pad)) {
                dims[0] = W;
                dims[1] = H;
                return px;
            }
            javaTiming = Perf.GLOW_JAVA.start();
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    px[(y + pad) * W + x + pad] = in[y * w + x] | 0xFF000000;
                }
            }
            int radius = Math.max(2, pad / 3);
            // Horizontal and vertical passes alternate between the same two
            // arrays. No shared scratch state between workers and thumbnails.
            int[] tmp = new int[px.length];
            for (int pass = 0; pass < 3; pass++) {
                // Both buffers start zeroed. Each pass expands the nonzero region by
                // one radius per axis at most; untouched outer rows/columns stay zero.
                int first = pad - (pass + 1) * radius;
                blurLine(px, tmp, W, H, radius, true, first);
                blurLine(tmp, px, W, H, radius, false, first);
            }
            int seed = 0x2545F491;
            for (int i = 0; i < px.length; i++) {
                int c = px[i], a = c >>> 24;
                if (a == 0) {
                    continue;
                }
                if (a != 255) { // smoothstep по прозрачности: мягче у самого края
                    float t = a / 255f;
                    a = Math.round(255f * t * t * (3f - 2f * t));
                }
                seed = seed * 1664525 + 1013904223;
                int n = ((seed >>> 24) % 5) - 2; // шум -2..2
                int rr = Math.max(0, Math.min(255, ((c >> 16) & 255) + n));
                int gg = Math.max(0, Math.min(255, ((c >> 8) & 255) + n));
                int bb = Math.max(0, Math.min(255, (c & 255) + n));
                px[i] = (a << 24) | (rr << 16) | (gg << 8) | bb;
            }
            dims[0] = W;
            dims[1] = H;
            return px;
        } catch (Throwable t) {
            android.util.Log.w("HeartGramGlow", "размытие для свечения: " + t);
            return null;
        } finally {
            if (javaTiming != null) javaTiming.close();
        }
    }

    // Load only on first blur. PADS = 12..76, r <= 25, n <= 51.
    // For d = n or summed alpha, x <= 255*d and d <= 51*255, hence x*d < 2^36.
    // Rounding up adds less than 1/d to x/d, so (x * reciprocal[d]) >>> 36
    // returns floor(x/d) exactly. No floating-point approximation or pixel changes.
    private static final class BlurReciprocal {
        static final long[] values = new long[51 * 255 + 1];

        static {
            for (int d = 1; d < values.length; d++) {
                values[d] = ((1L << 36) + d - 1) / d;
            }
        }
    }

    /** Размытие скользящим окном: время не зависит от радиуса. За краем картинки прозрачно. */
    private static void blurLine(int[] in, int[] out, int w, int h, int r, boolean horizontal, int first) {
        final int lines = horizontal ? h : w, len = horizontal ? w : h, n = 2 * r + 1;
        final long[] reciprocal = BlurReciprocal.values;
        final long nMul = reciprocal[n];
        final int empty = horizontal ? first + r : first;
        for (int l = empty; l < lines - empty; l++) {
            // At the first output sample, only the rightmost input can be nonzero.
            // Even before removing the outgoing pixel, each sum <= 52 * 255 * 255.
            int color = horizontal ? in[l * w + first + r] : in[(first + r) * w + l];
            int a = color >>> 24;
            int rr = ((color >> 16) & 255) * a;
            int g = ((color >> 8) & 255) * a;
            int b = (color & 255) * a;
            for (int i = first; i < len - first; i++) {
                int idx = horizontal ? l * w + i : i * w + l;
                if (a == 0) {
                    out[idx] = 0;
                } else {
                    final long mul = reciprocal[a];
                    out[idx] = ((int) ((a * nMul) >>> 36) << 24)
                            | ((int) ((rr * mul) >>> 36) << 16)
                            | ((int) ((g * mul) >>> 36) << 8)
                            | (int) ((b * mul) >>> 36);
                }
                int add = i + 1 + r;
                if (add < len) {
                    int c = horizontal ? in[l * w + add] : in[add * w + l];
                    int ca = c >>> 24;
                    a += ca;
                    rr += ((c >> 16) & 255) * ca;
                    g += ((c >> 8) & 255) * ca;
                    b += (c & 255) * ca;
                }
                int rem = i - r;
                if (rem >= 0) {
                    int c = horizontal ? in[l * w + rem] : in[rem * w + l];
                    int ca = c >>> 24;
                    a -= ca;
                    rr -= ((c >> 16) & 255) * ca;
                    g -= ((c >> 8) & 255) * ca;
                    b -= (c & 255) * ca;
                }
            }
        }
    }
}
