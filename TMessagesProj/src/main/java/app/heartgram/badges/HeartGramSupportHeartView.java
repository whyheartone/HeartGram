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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import androidx.core.graphics.ColorUtils;

import java.util.HashSet;

import app.heartgram.HeartGramPrefs;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.Premium.GLIcon.GLIconRenderer;
import org.telegram.ui.Components.Premium.GLIcon.GLIconTextureView;
import org.telegram.ui.Components.Premium.GLIcon.Icon3D;

/** Decorative support heading, independent of supporter badges and custom emoji. */
final class HeartGramSupportHeartView extends FrameLayout implements Theme.Colorable {
    private final Theme.ResourcesProvider resourcesProvider;
    private final HeartSilhouette fallback;
    private final MeshView mesh;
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

    HeartGramSupportHeartView(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        fallback = new HeartSilhouette(context);
        addView(fallback, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        mesh = new MeshView(context, fallback);
        refreshMotionSettings();
        addView(mesh, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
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
        boolean reduced = HeartGramPrefs.reduceHeavyEffects() || HeartGramPrefs.weakDeviceMode();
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
        private static final long FIRST_IDLE_MS = 380;
        private static final long SCROLL_QUIET_MS = 380;
        private static final long FRAME_MS = 33;
        private static final float CRUISE_SPEED = 32f; // degrees/second, ~11s per turn
        private static final float DRAG_ARC = 175f;
        private static final int NO_POINTER = -1;
        private final View fallback;
        private final int slop;
        private final int[] location = new int[2];
        private final Rect visibleRect = new Rect();
        private final ViewTreeObserver.OnScrollChangedListener scrollListener = this::onHostMotion;
        private final ViewTreeObserver.OnPreDrawListener preDrawListener = this::onHostPreDraw;
        private final Runnable idle = this::advanceRotation;
        private ViewTreeObserver observer;
        private SurfaceTexture currentSurface;
        private ValueAnimator animation;
        private boolean failed, reduced, animatorEnabled, hasLocation, enoughVisible, aggregatelyVisible;
        private int lastX, lastY;
        private int pointer = NO_POINTER;
        private float startX, startY, startYaw, startPitch, yaw, pitch;
        private float lastDragX, velocity, cruiseDirection = -1;
        private boolean dragging, yielded, idlePending;
        private long lastDragAt, lastFrameAt, hostQuietAt;

        MeshView(Context context, View fallback) {
            super(context, GLIconRenderer.DIALOG_STYLE, Icon3D.TYPE_SUPPORT_HEART);
            this.fallback = fallback;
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
            scheduleIdle(FIRST_IDLE_MS);
        }

        // ThemeBind walks both the wrapper and this child. The wrapper owns the colors and
        // resolves the same palette for the mesh and Canvas fallback.
        @Override public void updateColors() {}
        @Override protected int getMaxFrameRate() { return 30; }
        @Override protected int getMaxRenderSize() { return 224; }
        @Override protected int getMsaaSamples() { return 2; }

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
            if (visible) scheduleIdle(FIRST_IDLE_MS);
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
            scheduleIdle(FIRST_IDLE_MS);
        }

        @Override
        public void onSurfaceTextureUpdated(SurfaceTexture surface) {
            // Only hide the fallback after a real buffer arrives. A late old frame cannot
            // undo a transition to reduced effects or a restored fallback.
            if (currentSurface == surface && !reduced && !failed && isAttachedToWindow()
                    && fallback.getVisibility() != INVISIBLE) {
                fallback.setVisibility(INVISIBLE);
            }
        }

        @Override
        public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
            if (currentSurface == surface) {
                currentSurface = null;
                stopMotion(true);
                fallback.setVisibility(VISIBLE);
            }
            return super.onSurfaceTextureDestroyed(surface);
        }

        @Override
        protected void onRenderError() {
            failed = true;
            stopMotion(true);
            setPaused(true);
            setAlpha(0f);
            fallback.setVisibility(VISIBLE);
        }

        private void refreshRenderState() {
            setPaused(!aggregatelyVisible || !isAttachedToWindow() || getWindowVisibility() != VISIBLE
                    || reduced || failed);
        }

        private boolean onHostPreDraw() {
            if (!aggregatelyVisible || reduced) return true;
            boolean visible = getGlobalVisibleRect(visibleRect) && getWidth() > 0 && getHeight() > 0
                    && visibleRect.width() * 4 >= getWidth() * 3 && visibleRect.height() * 4 >= getHeight() * 3;
            if (enoughVisible != visible) {
                enoughVisible = visible;
                if (!visible) stopMotion(false);
                else scheduleIdle(FIRST_IDLE_MS);
            }
            getLocationInWindow(location);
            if (hasLocation && (lastX != location[0] || lastY != location[1])) onHostMotion();
            lastX = location[0];
            lastY = location[1];
            hasLocation = true;
            return true;
        }

        private void onHostMotion() {
            hostQuietAt = SystemClock.uptimeMillis() + SCROLL_QUIET_MS;
            // Keep the actual pose, not a snap to the front. During a fling the outstanding
            // callback only checks the deadline; it never redraws or recreates the surface.
            if (pointer != NO_POINTER || animation != null) stopMotion(false);
            velocity = 0;
            lastFrameAt = 0;
            if (!idlePending && enoughVisible) scheduleIdle(SCROLL_QUIET_MS);
        }

        private boolean idleAllowed() {
            return qualifiesForIdle(aggregatelyVisible && isAttachedToWindow() && getWindowVisibility() == VISIBLE,
                    enoughVisible, currentSurface != null && !failed, reduced, animatorEnabled, pointer != NO_POINTER);
        }

        private void scheduleIdle(long delay) {
            cancelIdle();
            if (idleAllowed() && animation == null) idlePending = postDelayed(idle, delay);
        }

        private void cancelIdle() {
            if (!idlePending) return;
            idlePending = false;
            removeCallbacks(idle);
        }

        private void advanceRotation() {
            idlePending = false;
            if (!idleAllowed() || animation != null) return;
            long now = SystemClock.uptimeMillis();
            if (hostQuietAt > now) {
                scheduleIdle(hostQuietAt - now);
                return;
            }
            // Advance in real time (not by a fixed angle per callback). Bound stalls so a
            // delayed UI thread cannot teleport the model through the next half-turn.
            float dt = lastFrameAt == 0 ? FRAME_MS : clamp(now - lastFrameAt, 0, 64);
            lastFrameAt = now;
            float approach = 1f - (float) Math.exp(-dt / 175f);
            velocity += (cruiseDirection * CRUISE_SPEED - velocity) * approach;
            float level = pitch * (1f - approach);
            applyPose(yaw + velocity * dt / 1000f, Math.abs(level) < .02f ? 0f : level);
            scheduleIdle(FRAME_MS);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            // No requestDisallowInterceptTouchEvent, even after slop. Ancestors always
            // inspect moves first and can cancel us at any point in the gesture.
            int action = event.getActionMasked();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    if (reduced || failed || currentSurface == null) return false;
                    stopMotion(false);
                    pointer = event.getPointerId(0);
                    startX = lastDragX = event.getX();
                    startY = event.getY();
                    startYaw = yaw;
                    startPitch = pitch;
                    lastDragAt = SystemClock.uptimeMillis();
                    yielded = dragging = false;
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP:
                    abandonDrag();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (pointer == NO_POINTER || yielded) return true;
                    int index = event.findPointerIndex(pointer);
                    if (index < 0 || event.getPointerCount() != 1) {
                        abandonDrag();
                        return true;
                    }
                    float x = event.getX(index), dx = x - startX, dy = event.getY(index) - startY;
                    int direction = dx > 0 ? -1 : 1;
                    int choice = classifyDrag(dx, dy, slop, ancestorCanScroll(direction), dragging);
                    if (choice < 0) {
                        abandonDrag();
                    } else if (choice > 0) {
                        // GLIconRenderer applies -angleX. Subtract the finger displacement
                        // here, as GestureDetector.distanceX does in the normal GL heart, so
                        // a point on the front of the solid moves WITH the finger.
                        float scale = DRAG_ARC / Math.max(1, getWidth());
                        long now = SystemClock.uptimeMillis();
                        float step = (lastDragX - x) * scale;
                        if (Math.abs(step) > .25f) {
                            float speed = step * 1000f / Math.max(8, now - lastDragAt);
                            velocity = clamp(speed, -230f, 230f);
                            cruiseDirection = Math.signum(step);
                            lastDragAt = now;
                            lastDragX = x;
                        }
                        dragging = true;
                        applyPose(startYaw - dx * scale,
                                clamp(startPitch - dy * 45f / Math.max(1, getWidth()), -16, 16));
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    boolean tapped = pointer != NO_POINTER && !dragging && !yielded
                            && Math.hypot(event.getX() - startX, event.getY() - startY) < slop;
                    pointer = NO_POINTER;
                    yielded = dragging = false;
                    if (tapped) {
                        performClick();
                    } else {
                        // A held still finger should not fling on release.
                        if (SystemClock.uptimeMillis() - lastDragAt > 100) velocity = 0;
                        scheduleIdle(FRAME_MS);
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    stopMotion(false);
                    scheduleIdle(FIRST_IDLE_MS);
                    return true;
                default:
                    return true;
            }
        }

        @Override
        public boolean performClick() {
            super.performClick();
            if (!idleAllowed()) return true;
            cancelIdle();
            cancelAnimation();
            // The same mesh responds to a tap with a turn; never restart from zero.
            float from = yaw, tilt = pitch;
            ValueAnimator flip = ValueAnimator.ofFloat(0f, 1f);
            flip.setDuration(1050);
            flip.addUpdateListener(value -> {
                if (!idleAllowed()) {
                    stopMotion(false);
                    return;
                }
                float t = (float) value.getAnimatedValue();
                applyPose(from + cruiseDirection * 360f * t, tilt * (1f - t));
                if (t >= 1f) {
                    animation = null;
                    lastFrameAt = 0;
                    velocity = 0;
                    scheduleIdle(FRAME_MS);
                }
            });
            animation = flip;
            flip.start();
            return true;
        }

        private boolean ancestorCanScroll(int direction) {
            for (ViewParent p = getParent(); p instanceof View; p = p.getParent()) {
                if (((View) p).canScrollHorizontally(direction)) return true;
            }
            return false;
        }

        private void abandonDrag() {
            yielded = true;
            dragging = false;
            velocity = 0;
            cancelAnimation();
        }

        private void cancelAnimation() {
            if (animation != null) {
                ValueAnimator previous = animation;
                animation = null;
                previous.removeAllUpdateListeners();
                previous.cancel();
            }
        }

        private void stopMotion(boolean resetPose) {
            cancelIdle();
            cancelAnimation();
            pointer = NO_POINTER;
            dragging = false;
            yielded = true;
            velocity = 0;
            lastFrameAt = 0;
            if (resetPose) applyPose(0, 0);
        }

        private void applyPose(float newYaw, float newPitch) {
            newYaw %= 360f;
            if (yaw == newYaw && pitch == newPitch) return;
            yaw = mRenderer.angleX = newYaw;
            pitch = mRenderer.angleY = newPitch;
            requestSupportFrame();
        }
    }

    // Package-visible, hardware-independent boundaries exercised by the host tests.
    static int classifyDrag(float dx, float dy, float slop, boolean ancestorOwnsHorizontal, boolean rotating) {
        float x = Math.abs(dx), y = Math.abs(dy);
        if (y >= slop && (y >= x * .80f || !rotating && x < 1.65f * y)) return -1;
        if (x >= slop && ancestorOwnsHorizontal) return -1;
        if (rotating || x >= slop && x >= 1.65f * y) return 1;
        return 0;
    }

    static boolean qualifiesForIdle(boolean visible, boolean enoughVisible, boolean surfaceReady,
                                    boolean reduced, boolean animatorEnabled, boolean touching) {
        return visible && enoughVisible && surfaceReady && !reduced && animatorEnabled && !touching;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static final class HeartSilhouette extends View {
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
