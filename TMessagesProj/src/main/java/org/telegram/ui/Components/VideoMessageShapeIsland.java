package org.telegram.ui.Components;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.utils.roundvideo.RoundVideoShapes;

/** The trigger stays next to the camera controls. Only the upper strip animates. */
public class VideoMessageShapeIsland extends View {

    public interface Listener {
        void onShapeSelected(int shape);

        default void onOpenChanged(float openWidthPx, boolean open) {}
    }

    public static final int CLOSED_DP = ChatActivityEnterView.VM_ISLAND, OPEN_DP = 176;
    public static final int RISE_DP = CLOSED_DP + ChatActivityEnterView.VM_ROW_GAP;
    private static final int OUTSIDE = -2, TRIGGER = -1;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path[] glyphs = new Path[RoundVideoShapes.COUNT];
    private BlurredBackgroundDrawable glass, pickerGlass;
    private Listener listener;
    private int selected, pickerWidth, triggerOffset, downTarget = OUTSIDE;
    private boolean open;
    private float openK, startK, velocity, startVelocity;
    private long started;
    private int idle = 0xFF404040, accent = 0xFF2C9BF0;
    private final Runnable closeRunnable = () -> setOpen(false);

    public VideoMessageShapeIsland(Context context) {
        super(context);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(AndroidUtilities.dpf2(1.6f));
        stroke.setStrokeJoin(Paint.Join.ROUND);
        setContentDescription(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.HGRoundShape));
        setClickable(true);
    }

    public void setGlass(BlurredBackgroundDrawable glass, BlurredBackgroundDrawable pickerGlass) {
        this.glass = glass;
        this.pickerGlass = pickerGlass;
        invalidate();
    }

    public void setGlass(BlurredBackgroundDrawable glass) {
        setGlass(glass, pickerGlass);
    }

    public void setColors(int idle, int accent) {
        this.idle = idle;
        this.accent = accent;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setSelected(int shape) {
        selected = shape >= 0 && shape < RoundVideoShapes.COUNT ? shape : RoundVideoShapes.CIRCLE;
        invalidate();
    }

    public int getSelectedShape() {
        return selected;
    }

    public float currentWidth() {
        return AndroidUtilities.dp(CLOSED_DP); // the trigger no longer expands into the bottom row
    }

    public void setPickerWidth(int available, int triggerX) {
        final int width = Math.min(AndroidUtilities.dp(OPEN_DP), Math.max(AndroidUtilities.dp(CLOSED_DP), available));
        final int offset = Math.max(0, Math.min(triggerX, width - AndroidUtilities.dp(CLOSED_DP)));
        if (width != pickerWidth || offset != triggerOffset) {
            pickerWidth = width;
            triggerOffset = offset;
            setPivotX(offset + AndroidUtilities.dp(3 + CLOSED_DP / 2));
            setPivotY(AndroidUtilities.dp(RISE_DP + 3 + CLOSED_DP / 2));
            invalidate();
        }
    }

    public boolean isOpen() {
        return open;
    }

    public void resetOpen() {
        removeCallbacks(closeRunnable);
        open = false;
        openK = startK = velocity = startVelocity = 0;
        downTarget = OUTSIDE;
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        resetOpen();
        super.onDetachedFromWindow();
    }

    public void setOpen(boolean open) {
        if (this.open == open) return;
        this.open = open;
        removeCallbacks(closeRunnable);
        if (open) postDelayed(closeRunnable, 4000);
        startK = openK;
        startVelocity = velocity;
        started = SystemClock.uptimeMillis();
        if (listener != null) listener.onOpenChanged(pickerWidth, open);
        invalidate();
    }

    private void glyph(Canvas canvas, int shape, float x, float y, float amount, boolean chosen) {
        Path path = glyphs[shape];
        if (path == null) {
            glyphs[shape] = path = new Path();
            final float r = AndroidUtilities.dpf2(shape == RoundVideoShapes.HEXAGON ? 7.9f : 8.7f);
            RoundVideoShapes.outline(path, RoundVideoShapes.profile(shape), 0f, 0f, r);
        }
        canvas.save();
        canvas.translate(x, y);
        if (chosen) {
            fill.setColor(accent);
            fill.setAlpha((int) (255 * amount));
            canvas.drawPath(path, fill);
        }
        stroke.setColor(chosen ? accent : idle);
        stroke.setAlpha((int) (255 * amount));
        canvas.drawPath(path, stroke);
        canvas.restore();
    }

    @Override protected void onDraw(Canvas canvas) {
        final float target = open ? 1f : 0f;
        if (openK != target || velocity != 0f) {
            // Analytic damped spring. Retain velocity when a tap reverses the motion.
            final float t = (SystemClock.uptimeMillis() - started) / 1000f;
            // Telegram's 380 ms spring with 0.8 damping, evaluated at frame time.
            final float w0 = (float) (2 * Math.PI / .38);
            final float decay = .8f * w0, omega = .6f * w0;
            final float a = startK - target, b = (startVelocity + decay * a) / omega;
            final float cos = (float) Math.cos(omega * t), sin = (float) Math.sin(omega * t);
            final float envelope = (float) Math.exp(-decay * t);
            final float distance = envelope * (a * cos + b * sin);
            velocity = envelope * omega * (b * cos - a * sin) - decay * distance;
            openK = target + distance;
            if (Math.abs(distance) < .001f && Math.abs(velocity) < .01f || t >= .6f) {
                openK = target;
                velocity = 0f;
            } else {
                postInvalidateOnAnimation();
            }
        }
        final int inset = AndroidUtilities.dp(3), size = AndroidUtilities.dp(CLOSED_DP);
        final int rise = AndroidUtilities.dp(RISE_DP);
        final float cx = inset + triggerOffset + size / 2f, cy = inset + size / 2f;
        if (glass != null) {
            glass.setRadius(size / 2f);
            glass.setBounds(inset + triggerOffset, inset + rise, inset + triggerOffset + size, inset + rise + size);
            glass.draw(canvas);
        }
        glyph(canvas, selected, cx, cy + rise, 1f, open);
        if (openK <= 0f || pickerWidth <= 0) return;
        canvas.save();
        // Lift a round bead first. Extend the glass only after it clears the
        // trigger. Each glyph scales uniformly in its final slot.
        final float lift = Math.min(1f, openK);
        final float expand = ease((openK - .32f) / .68f);
        final int left = inset + Math.round(triggerOffset * (1f - expand));
        final int width = size + Math.round((pickerWidth - size) * expand);
        canvas.translate(0, (1f - openK) * rise);
        final float scale = .76f + .24f * openK;
        canvas.scale(scale, scale, cx, cy);
        if (pickerGlass != null) {
            pickerGlass.setRadius(size / 2f);
            pickerGlass.setBounds(left, inset, left + width, inset + size);
            pickerGlass.setAlpha(Math.round(255 * lift));
            pickerGlass.draw(canvas);
        }
        if (expand < 1f) glyph(canvas, selected, cx, cy, lift * (1f - expand), true);
        float step = pickerWidth / (float) RoundVideoShapes.COUNT;
        for (int i = 0; i < RoundVideoShapes.COUNT; i++) {
            final float x = inset + (i + .5f) * step;
            final float appear = expand * ease(Math.min(x - left, left + width - x) / (step * .48f));
            if (appear <= 0f) continue;
            canvas.save();
            canvas.scale(appear, appear, x, cy);
            glyph(canvas, i, x, cy, appear, i == selected);
            canvas.restore();
        }
        canvas.restore();
    }

    private static float ease(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3f - 2f * t);
    }

    // Leave the transparent part of the view to the other buttons underneath.
    private int targetAt(float x, float y) {
        if (getAlpha() < .1f || !isEnabled()) return OUTSIDE;
        int inset = AndroidUtilities.dp(3), size = AndroidUtilities.dp(CLOSED_DP);
        int rise = AndroidUtilities.dp(RISE_DP);
        if (x >= triggerOffset && x < triggerOffset + size + 2 * inset && y >= rise && y < getHeight()) return TRIGGER;
        if (open && openK >= .68f && x >= inset && x < inset + pickerWidth && y >= 0 && y < size + 2 * inset) {
            final float expand = ease((openK - .32f) / .68f);
            final float left = inset + Math.round(triggerOffset * (1f - expand));
            final float right = left + size + Math.round((pickerWidth - size) * expand);
            final float step = pickerWidth / (float) RoundVideoShapes.COUNT;
            final int slot = (int) ((x - inset) / step);
            final float center = inset + (slot + .5f) * step;
            if (x < left || x >= right || Math.min(center - left, right - center) < step * .2f) return OUTSIDE;
            return slot;
        }
        return OUTSIDE;
    }

    boolean hitsControl(float x, float y) {
        return targetAt(x, y) != OUTSIDE;
    }

    @Override public boolean performClick() {
        super.performClick();
        setOpen(!open);
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downTarget = targetAt(event.getX(), event.getY());
            return downTarget != OUTSIDE;
        }
        if (action == MotionEvent.ACTION_CANCEL) downTarget = OUTSIDE;
        if (action == MotionEvent.ACTION_UP) {
            final int item = downTarget;
            downTarget = OUTSIDE;
            if (item == OUTSIDE || item != targetAt(event.getX(), event.getY())) return true;
            if (item == TRIGGER) {
                performClick();
            } else if (item == selected) {
                setOpen(false);
            } else {
                setSelected(item);
                if (listener != null) listener.onShapeSelected(item);
                app.heartgram.Haptics.replace(this, app.heartgram.Haptics.Action.CAMERA, HapticFeedbackConstants.KEYBOARD_TAP);
                removeCallbacks(closeRunnable);
                postDelayed(closeRunnable, 2800);
            }
        }
        return true;
    }
}
