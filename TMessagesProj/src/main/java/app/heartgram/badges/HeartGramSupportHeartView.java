package app.heartgram.badges;

import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.AnimationUtils;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import androidx.core.graphics.ColorUtils;

import java.util.HashSet;

import app.heartgram.HeartGramPrefs;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.Premium.GLIcon.GLIconRenderer;
import org.telegram.ui.Components.Premium.GLIcon.GLIconTextureView;
import org.telegram.ui.Components.Premium.GLIcon.Icon3D;

/** Decorative support heading, independent of supporter badges and custom emoji. */
final class HeartGramSupportHeartView extends FrameLayout implements Theme.Colorable {
    private final Theme.ResourcesProvider resourcesProvider;
    private final HeartSilhouette fallback;
    private final MeshView mesh;
    private final HeartStars stars;
    private int previousAccent;
    private int previousSurface;
    private boolean hasPalette;
    private SharedPreferences observedPrefs;
    private boolean observingScale;
    private boolean observingPower;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = (prefs, key) -> {
        if (key == null || "battery_saver_effects".equals(key) || "weak_device_mode".equals(key)) {
            if (isAttachedToWindow()) refreshMotionSettings();
        }
    };
    private final ContentObserver scaleObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) { refreshMotionSettings(); }
    };
    private final BroadcastReceiver powerObserver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { refreshMotionSettings(); }
    };

    HeartGramSupportHeartView(Context context, Theme.ResourcesProvider resourcesProvider, int iconSize) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        stars = new HeartStars(context);
        addView(stars, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        fallback = new HeartSilhouette(context);
        addView(fallback, new LayoutParams(iconSize, iconSize, Gravity.CENTER));
        mesh = new MeshView(context, fallback, stars);
        refreshMotionSettings();
        addView(mesh, new LayoutParams(iconSize, iconSize, Gravity.CENTER));
        updateColors();
    }

    @Override
    public void addColorKeys(HashSet<Integer> colors) {
        colors.add(Theme.key_featuredStickers_addButton);
        colors.add(Theme.key_dialogBackground);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateColors();
        observedPrefs = HeartGramPrefs.prefs();
        observedPrefs.registerOnSharedPreferenceChangeListener(preferenceListener);
        try {
            getContext().getContentResolver().registerContentObserver(
                    Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, scaleObserver);
            observingScale = true;
        } catch (SecurityException ignored) {
            // The setting can still be read when the view is next attached.
        }
        try {
            IntentFilter filter = new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) getContext().registerReceiver(powerObserver, filter, Context.RECEIVER_NOT_EXPORTED);
            else getContext().registerReceiver(powerObserver, filter);
            observingPower = true;
        } catch (SecurityException ignored) {
            // A restricted profile may prohibit this receiver.
        }
        refreshMotionSettings();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (observedPrefs != null) {
            observedPrefs.unregisterOnSharedPreferenceChangeListener(preferenceListener);
            observedPrefs = null;
        }
        if (observingScale) {
            getContext().getContentResolver().unregisterContentObserver(scaleObserver);
            observingScale = false;
        }
        if (observingPower) {
            getContext().unregisterReceiver(powerObserver);
            observingPower = false;
        }
        super.onDetachedFromWindow();
    }

    private void refreshMotionSettings() {
        // A restore can notify the view before the shared device-mode cache.
        boolean reduced = HeartGramPrefs.reduceHeavyEffects() || (observedPrefs == null
                ? HeartGramPrefs.weakDeviceMode() : observedPrefs.getBoolean("weak_device_mode", false));
        boolean animatorEnabled;
        try {
            animatorEnabled = Settings.Global.getFloat(getContext().getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0;
        } catch (SecurityException ignored) {
            animatorEnabled = Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
        }
        mesh.setMotionPolicy(reduced, animatorEnabled);
    }

    @Override
    public void updateColors() {
        // Use the real Support action color (including custom accents and Monet), not
        // a generic Telegram palette and not a hardcoded tint. Same provider as the sheet.
        int source = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider);
        int surface = Theme.getColor(Theme.key_dialogBackground, resourcesProvider) | 0xFF000000;
        if (hasPalette && source == previousAccent && surface == previousSurface) return;
        hasPalette = true;
        previousAccent = source;
        previousSurface = surface;
        int accent = ColorUtils.compositeColors(source, surface);
        int base = ensureContrast(accent, surface);
        boolean darkSurface = ColorUtils.calculateLuminance(surface) < .35;
        int light = ColorUtils.blendARGB(base, Color.WHITE, darkSurface ? .19f : .15f);
        int shade = ColorUtils.blendARGB(base, Color.BLACK, darkSurface ? .19f : .27f);
        fallback.setPalette(light, shade);
        mesh.setPalette(light, shade);
        stars.setPalette(base, light);
    }

    private static int ensureContrast(int accent, int surface) {
        // For an accent almost identical to its background, adjust lightness only.
        // Gray accents remain gray and all chromatic accents retain their hue.
        final double minimum = 3.0;
        if (ColorUtils.calculateContrast(accent, surface) >= minimum) return accent;
        int pole = ColorUtils.calculateLuminance(surface) > .179 ? Color.BLACK : Color.WHITE;
        float lo = 0f, hi = 1f;
        for (int i = 0; i < 8; ++i) {
            float mid = (lo + hi) * .5f;
            if (ColorUtils.calculateContrast(ColorUtils.blendARGB(accent, pole, mid), surface) >= minimum) {
                hi = mid;
            } else {
                lo = mid;
            }
        }
        return ColorUtils.blendARGB(accent, pole, hi);
    }

    private static final class MeshView extends GLIconTextureView {
        // Match exteraGram's SupporterArrowView/GLIconTextureView (13.2.2):
        // small tilt on tap, 600ms spring back, and an eased full turn after a 2s rest.
        private static final long IDLE_DELAY_MS = 2000;
        private static final long SCROLL_QUIET_MS = 380;
        private static final long TAP_MS = 220;
        private static final long RETURN_MS = 600;
        private static final long TURN_MS = 8000;
        private static final float YAW_PER_WIDTH = 80f;
        private static final float PITCH_PER_HEIGHT = 105f;
        private static final float MAX_PITCH = 62f;
        private enum Phase { REST, TURN, NUDGE, RETURN }

        private static final int NO_POINTER = -1;
        private final View fallback;
        private final HeartStars stars;
        private final int slop;
        private final int[] location = new int[2];
        private final Rect visibleRect = new Rect();
        private final ViewTreeObserver.OnScrollChangedListener scrollListener = this::onHostMotion;
        private final ViewTreeObserver.OnPreDrawListener preDrawListener = this::onHostPreDraw;
        private final Runnable idle = this::advanceRotation;
        private final OvershootInterpolator spring = new OvershootInterpolator();
        private ViewTreeObserver observer;
        private SurfaceTexture currentSurface;
        private boolean failed, reduced, animatorEnabled, hasLocation, enoughVisible, aggregatelyVisible;
        private int lastX, lastY;
        private int pointer = NO_POINTER;
        private float startX, startY, startYaw, startPitch, yaw, pitch;
        private boolean dragging, idlePending;
        private Phase phase = Phase.REST;
        private float fromYaw, fromPitch, toYaw, toPitch;
        private long duration, elapsed, lastFrameAt, hostQuietAt;

        MeshView(Context context, View fallback, HeartStars stars) {
            super(context, GLIconRenderer.DIALOG_STYLE, Icon3D.TYPE_SUPPORT_HEART);
            this.fallback = fallback;
            this.stars = stars;
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
            setIdleAnimationEnabled(false);
            setClickable(true);
        }

        void setPalette(int light, int shade) {
            mRenderer.setSupportMaterial(light, shade);
            requestSupportFrame();
        }

        void setMotionPolicy(boolean reduced, boolean animatorEnabled) {
            if (this.reduced == reduced && this.animatorEnabled == animatorEnabled) return;
            this.reduced = reduced;
            this.animatorEnabled = animatorEnabled;
            if (reduced) fallback.setVisibility(VISIBLE);
            if (reduced || !animatorEnabled) stopMotion(true);
            // Policy changes are rare. Scrolling and idle intervals never recreate EGL.
            setVisibility(reduced ? GONE : VISIBLE);
            refreshRenderState();
            scheduleIdle(IDLE_DELAY_MS);
        }

        // ThemeBind walks both the wrapper and this child. The wrapper owns the colors and
        // resolves the same palette for the mesh and Canvas fallback.
        @Override public void updateColors() {}
        // Native pixels up to xxxhdpi. Use the GL view's 4x MSAA with its
        // existing device fallback, without upscaling a small square buffer.
        @Override protected int getMaxRenderSize() { return 640; }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            aggregatelyVisible = isShown() && getWindowVisibility() == VISIBLE;
            observer = getViewTreeObserver();
            observer.addOnScrollChangedListener(scrollListener);
            observer.addOnPreDrawListener(preDrawListener);
            refreshRenderState();
        }

        @Override
        public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            aggregatelyVisible = visible;
            if (!visible) stopMotion(false);
            refreshRenderState();
            if (visible) scheduleIdle(IDLE_DELAY_MS);
        }

        @Override
        protected void onDetachedFromWindow() {
            if (observer != null && observer.isAlive()) {
                observer.removeOnScrollChangedListener(scrollListener);
                observer.removeOnPreDrawListener(preDrawListener);
            }
            observer = null;
            aggregatelyVisible = false;
            enoughVisible = false;
            stars.stop();
            hasLocation = false;
            stopMotion(true);
            setPaused(true);
            stopThread();
            currentSurface = null;
            fallback.setVisibility(VISIBLE);
            super.onDetachedFromWindow();
        }

        @Override
        public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
            currentSurface = surface;
            failed = false;
            fallback.setVisibility(VISIBLE);
            setAlpha(1f);
            refreshRenderState();
            super.onSurfaceTextureAvailable(surface, width, height);
            scheduleIdle(IDLE_DELAY_MS);
        }

        @Override
        public void onSurfaceTextureUpdated(SurfaceTexture surface) {
            // Only hide the fallback after a real buffer arrives. A late old frame cannot
            // undo a transition to reduced effects or a restored fallback.
            if (currentSurface == surface && !reduced && !failed && isAttachedToWindow()
                    && fallback.getVisibility() != INVISIBLE) {
                fallback.setVisibility(INVISIBLE);
                refreshStars();
            }
        }

        @Override
        public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
            if (currentSurface == surface) {
                currentSurface = null;
                stars.stop();
                stopMotion(true);
                fallback.setVisibility(VISIBLE);
            }
            return super.onSurfaceTextureDestroyed(surface);
        }

        @Override
        protected void onRenderError() {
            failed = true;
            stars.stop();
            stopMotion(true);
            setPaused(true);
            setAlpha(0f);
            fallback.setVisibility(VISIBLE);
        }

        private void refreshRenderState() {
            setPaused(!aggregatelyVisible || !isAttachedToWindow() || getWindowVisibility() != VISIBLE
                    || reduced || failed);
            refreshStars();
        }

        private void refreshStars() {
            if (animatorEnabled && !reduced && !failed && aggregatelyVisible && enoughVisible
                    && isAttachedToWindow() && getWindowVisibility() == VISIBLE && currentSurface != null
                    && fallback.getVisibility() == INVISIBLE) {
                stars.start();
            } else {
                stars.stop();
            }
        }

        private boolean onHostPreDraw() {
            if (!aggregatelyVisible || reduced) return true;
            boolean visible = getGlobalVisibleRect(visibleRect) && getWidth() > 0 && getHeight() > 0
                    && visibleRect.width() * 4 >= getWidth() * 3 && visibleRect.height() * 4 >= getHeight() * 3;
            if (enoughVisible != visible) {
                enoughVisible = visible;
                refreshStars();
                if (!visible) stopMotion(false);
                else scheduleIdle(IDLE_DELAY_MS);
            }
            getLocationInWindow(location);
            if (hasLocation && (lastX != location[0] || lastY != location[1])) {
                if (pointer != NO_POINTER) stopMotion(false);
                onHostMotion();
            }
            lastX = location[0];
            lastY = location[1];
            hasLocation = true;
            return true;
        }

        private void onHostMotion() {
            if (pointer != NO_POINTER) return; // A scroll elsewhere needn't interrupt a held heart.
            hostQuietAt = SystemClock.uptimeMillis() + SCROLL_QUIET_MS;
            // Keep the actual pose, not a snap to the front. During a fling the outstanding
            // callback only checks the deadline; it never redraws or recreates the surface.
            if (phase != Phase.REST) stopMotion(false);
            if (!idlePending && enoughVisible) scheduleIdle(SCROLL_QUIET_MS + IDLE_DELAY_MS);
        }

        private boolean idleAllowed() {
            return qualifiesForIdle(aggregatelyVisible && isAttachedToWindow() && getWindowVisibility() == VISIBLE,
                    enoughVisible, currentSurface != null && !failed, reduced, animatorEnabled, pointer != NO_POINTER);
        }

        private void scheduleIdle(long delay) {
            cancelIdle();
            if (idleAllowed()) idlePending = postDelayed(idle, delay);
        }

        // Animation callbacks use the display clock. Only the long rest between turns
        // uses a timer, so a hidden or stationary heart generates no repeating wakeups.
        private void scheduleFrame() {
            if (idlePending || !idleAllowed()) return;
            idlePending = true;
            postOnAnimation(idle);
        }

        private void cancelIdle() {
            if (!idlePending) return;
            idlePending = false;
            removeCallbacks(idle);
        }

        private void advanceRotation() {
            idlePending = false;
            if (!idleAllowed()) return;
            long now = AnimationUtils.currentAnimationTimeMillis();
            if (phase == Phase.REST && hostQuietAt > now) {
                scheduleIdle(hostQuietAt - now + IDLE_DELAY_MS);
                return;
            }
            if (phase == Phase.REST) {
                // Begin at the actual visible angle. A scroll can interrupt the last turn.
                animate(Phase.TURN, yaw + 360f, 0, TURN_MS);
                return;
            }
            elapsed = Math.min(duration, elapsed + Math.min(64, Math.max(0L, now - lastFrameAt)));
            lastFrameAt = now;
            if (elapsed < duration) {
                float t = elapsed / (float) duration;
                float eased = switch (phase) {
                    case NUDGE -> CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(t);
                    case RETURN -> spring.getInterpolation(t);
                    default -> CubicBezierInterpolator.DEFAULT.getInterpolation(t);
                };
                float nextYaw = fromYaw + (toYaw - fromYaw) * eased;
                float nextPitch = fromPitch + (toPitch - fromPitch) * eased;
                // Avoid a GL submission for subpixel changes in the long tails of the idle ease.
                if (phase != Phase.TURN || Math.abs(nextYaw % 360f - yaw) >= .08f
                        || Math.abs(nextPitch - pitch) >= .08f) {
                    applyPose(nextYaw, nextPitch);
                }
                scheduleFrame();
            } else {
                applyPose(toYaw, toPitch);
                if (phase == Phase.NUDGE) {
                    settle();
                } else {
                    phase = Phase.REST;
                    scheduleIdle(IDLE_DELAY_MS);
                }
            }
        }

        private void animate(Phase next, float targetYaw, float targetPitch, long millis) {
            if (!idleAllowed()) return;
            phase = next;
            fromYaw = yaw;
            fromPitch = pitch;
            toYaw = targetYaw;
            toPitch = targetPitch;
            duration = millis;
            elapsed = 0;
            lastFrameAt = AnimationUtils.currentAnimationTimeMillis();
            scheduleFrame();
        }

        private float frontYaw() {
            return Math.round(yaw / 360f) * 360f;
        }

        private void settle() {
            animate(Phase.RETURN, frontYaw(), 0, RETURN_MS);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    if (!idleAllowed() || fallback.getVisibility() != INVISIBLE
                            || !hitsHeart(event.getX(), event.getY(), getWidth(), getHeight(), yaw, pitch)) {
                        return false;
                    }
                    stopMotion(false);
                    pointer = event.getPointerId(0);
                    startX = event.getX();
                    startY = event.getY();
                    startYaw = yaw;
                    startPitch = pitch;
                    // ScrollView and BottomSheet inspect a MOVE before this view does. Claim
                    // on DOWN, but only on the small hit area around the visible heart.
                    ViewParent parent = getParent();
                    if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP:
                    endGesture(false);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (pointer == NO_POINTER) return true;
                    int index = event.findPointerIndex(pointer);
                    if (index < 0 || event.getPointerCount() != 1) {
                        endGesture(false);
                        return true;
                    }
                    float dx = event.getX(index) - startX;
                    float dy = event.getY(index) - startY;
                    float distance = (float) Math.hypot(dx, dy);
                    float gain = dragGain(distance, slop);
                    if (!dragging && gain <= 0f) return true;
                    dragging = true;
                    // Both render rotations negate their angles. Removing the radial slop
                    // keeps the first visible move continuous in either direction.
                    applyPose(startYaw - dx * gain * YAW_PER_WIDTH / Math.max(1, getWidth()),
                            clamp(startPitch - dy * gain * PITCH_PER_HEIGHT / Math.max(1, getHeight()),
                                    -MAX_PITCH, MAX_PITCH));
                    return true;
                case MotionEvent.ACTION_UP:
                    boolean tapped = pointer != NO_POINTER && !dragging
                            && Math.hypot(event.getX() - startX, event.getY() - startY) <= slop;
                    endGesture(tapped);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    endGesture(false);
                    return true;
                default:
                    return pointer != NO_POINTER;
            }
        }

        private void releasePointer() {
            if (pointer == NO_POINTER) return;
            pointer = NO_POINTER;
            ViewParent parent = getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
        }

        private void endGesture(boolean tapped) {
            if (pointer == NO_POINTER) return;
            releasePointer();
            boolean wasDragging = dragging;
            dragging = false;
            if (tapped) performClick();
            else if (wasDragging) settle();
            else scheduleIdle(IDLE_DELAY_MS);
        }

        @Override
        public boolean performClick() {
            super.performClick();
            if (!idleAllowed()) return true;
            float front = frontYaw();
            if (Math.abs(yaw - front) > 10 || Math.abs(pitch) > 10) {
                settle();
            } else {
                // A tap on an edge pulls that edge toward the user, not a full forced flip.
                float dx = clamp(1f - 2f * startX / Math.max(1, getWidth()), -1f, 1f);
                float dy = clamp(1f - 2f * startY / Math.max(1, getHeight()), -1f, 1f);
                // Give a centred tap a small tilt, even when both offsets are zero.
                float center = Math.max(0f, 1f - 5f * (dx * dx + dy * dy));
                animate(Phase.NUDGE, front + dx * 50f, dy * 42f + center * 11f, TAP_MS);
            }
            return true;
        }

        private void stopMotion(boolean resetPose) {
            cancelIdle();
            phase = Phase.REST;
            releasePointer();
            dragging = false;
            if (resetPose) applyPose(0, 0);
        }

        private void applyPose(float newYaw, float newPitch) {
            newYaw %= 360f;
            if (yaw == newYaw && pitch == newPitch) return;
            yaw = newYaw;
            pitch = newPitch;
            mRenderer.setSupportPose(yaw, pitch);
            requestSupportFrame();
        }
    }

    // Package-visible, hardware-independent boundaries exercised by the host tests.
    static float dragGain(float distance, float slop) {
        return distance > slop ? (distance - slop) / distance : 0f;
    }

    static boolean hitsHeart(float x, float y, int width, int height, float yaw, float pitch) {
        float side = Math.min(width, height);
        if (side <= 0) return false;
        // The GL projection fills roughly 62% × 53% at rest. Leave a small touch
        // halo and narrow it as the heart turns edge-on, without querying the GL thread.
        float facing = (float) Math.abs(Math.cos(Math.toRadians(yaw)));
        float vertical = (float) Math.abs(Math.cos(Math.toRadians(pitch)));
        float u = (x - width * .5f) / (side * (.18f + .17f * facing));
        float v = (y - height * .48f) / (side * (.33f - .09f * facing * (1f - vertical)));
        return u * u + v * v <= 1f;
    }

    static boolean qualifiesForIdle(boolean visible, boolean enoughVisible, boolean surfaceReady,
                                    boolean reduced, boolean animatorEnabled, boolean touching) {
        return visible && enoughVisible && surfaceReady && !reduced && animatorEnabled && !touching;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Continuous, independently phased particles behind the mesh. No GL wakeups. */
    private static final class HeartStars extends View {
        private static final int COUNT = 28;
        private static final float[] DX = new float[COUNT], DY = new float[COUNT];
        static {
            for (int i = 0; i < COUNT; i++) {
                double angle = i * 2.399963229728653; // golden angle
                DX[i] = (float) Math.cos(angle);
                DY[i] = (float) Math.sin(angle);
            }
        }
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path star = new Path();
        private final Runnable tick = this::advance;
        private int base, light;
        private long startedAt = -1;

        HeartStars(Context context) {
            super(context);
            star.moveTo(0f, -1f);
            star.lineTo(.24f, -.24f);
            star.lineTo(.87f, 0f);
            star.lineTo(.24f, .24f);
            star.lineTo(0f, 1f);
            star.lineTo(-.24f, .24f);
            star.lineTo(-.87f, 0f);
            star.lineTo(-.24f, -.24f);
            star.close();
        }

        void setPalette(int base, int light) {
            this.base = base;
            this.light = light;
            if (startedAt >= 0) invalidate();
        }

        void start() {
            if (startedAt >= 0) return;
            startedAt = SystemClock.uptimeMillis();
            advance();
        }

        void stop() {
            if (startedAt < 0) return;
            startedAt = -1;
            removeCallbacks(tick);
            invalidate();
        }

        private void advance() {
            if (startedAt < 0) return;
            invalidate();
            postOnAnimation(tick);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (startedAt < 0) return;
            long age = SystemClock.uptimeMillis() - startedAt;
            float cx = getWidth() * .5f, cy = getHeight() * .5f;
            float side = Math.min(getWidth(), getHeight());
            float reachX = Math.min(cx - .03f * side, side * 1.07f);
            float reachY = side * .37f;
            for (int i = 0; i < COUNT; i++) {
                int lifetime = 2200 + (i * 593 % 1700);
                float t = ((age + lifetime * ((i * 11) % COUNT) / COUNT) % lifetime) / (float) lifetime;
                float envelope = 4f * t * (1f - t);
                float r = side * (.011f + (i % 4) * .004f) * (.5f + .5f * envelope);
                float distance = .29f + .71f * t * (2f - t);
                paint.setColor((i & 1) == 0 ? base : light);
                paint.setAlpha(Math.round((132 + i % 3 * 30) * envelope * envelope));
                canvas.save();
                canvas.translate(cx + reachX * DX[i] * distance, cy + reachY * DY[i] * distance);
                canvas.scale(r, r);
                canvas.drawPath(star, paint);
                canvas.restore();
            }
        }
    }

    static class HeartSilhouette extends View {
        private final Path shape = new Path();
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);

        HeartSilhouette(Context context) {
            super(context);
            shape.moveTo(50, 24);
            shape.cubicTo(32, 1, 0, 15, 4, 41);
            shape.cubicTo(7, 61, 31, 78, 50, 93);
            shape.cubicTo(69, 78, 93, 61, 96, 41);
            shape.cubicTo(100, 15, 68, 1, 50, 24);
            shape.close();
        }

        void setPalette(int light, int shade) {
            fill.setShader(new LinearGradient(22, 16, 75, 92, light, shade, Shader.TileMode.CLAMP));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float side = Math.min(getWidth(), getHeight()) * 0.67f;
            canvas.save();
            canvas.translate((getWidth() - side) / 2f, (getHeight() - side) / 2f);
            canvas.scale(side / 100f, side / 100f);
            canvas.drawPath(shape, fill);
            canvas.restore();
        }
    }
}
