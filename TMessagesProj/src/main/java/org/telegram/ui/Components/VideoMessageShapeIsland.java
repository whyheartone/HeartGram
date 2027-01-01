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
    private int selected, pickerWidth, downTarget = OUTSIDE;
    private boolean open;
    private float openK, startK;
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

    public void setPickerWidth(int available) {
        final int width = Math.min(AndroidUtilities.dp(OPEN_DP), Math.max(AndroidUtilities.dp(CLOSED_DP), available));
        if (width != pickerWidth) {
            pickerWidth = width;
            invalidate();
        }
    }

    public boolean isOpen() {
        return open;
    }

    public void resetOpen() {
        removeCallbacks(closeRunnable);
        open = false;
        openK = startK = 0;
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
        if (openK != target) {
            final float t = Math.min(1f, (SystemClock.uptimeMillis() - started) / (open ? 250f : 170f));
            final float left = 1f - t;
            openK = t == 1f ? target : target + (startK - target) * left * left * left;
            if (t < 1f) postInvalidateOnAnimation();
        }
        final int inset = AndroidUtilities.dp(3), size = AndroidUtilities.dp(CLOSED_DP);
        final int rise = AndroidUtilities.dp(RISE_DP);
        final float cx = inset + size / 2f, cy = inset + size / 2f;
        if (glass != null) {
            glass.setRadius(size / 2f);
            glass.setBounds(inset, inset + rise, inset + size, inset + rise + size);
            glass.draw(canvas);
        }
        glyph(canvas, selected, cx, cy + rise, 1f, open);
        if (openK <= 0f || pickerWidth <= 0) return;
        canvas.save();
        canvas.translate(0, (1f - openK) * rise);
        canvas.scale(.4f + .6f * openK, .65f + .35f * openK, cx, cy);
        if (pickerGlass != null) {
            pickerGlass.setRadius(size / 2f);
            pickerGlass.setBounds(inset, inset, inset + pickerWidth, inset + size);
            pickerGlass.setAlpha((int) (255 * openK));
            pickerGlass.draw(canvas);
        }
        float step = pickerWidth / (float) RoundVideoShapes.COUNT;
        for (int i = 0; i < RoundVideoShapes.COUNT; i++) {
            glyph(canvas, i, inset + (i + .5f) * step, cy, openK, i == selected);
        }
        canvas.restore();
    }

    // Leave the transparent part of the view to the other buttons underneath.
    private int targetAt(float x, float y) {
        if (getAlpha() < .1f || !isEnabled()) return OUTSIDE;
        int inset = AndroidUtilities.dp(3), size = AndroidUtilities.dp(CLOSED_DP);
        int rise = AndroidUtilities.dp(RISE_DP);
        if (x >= 0 && x < size + 2 * inset && y >= rise && y < getHeight()) return TRIGGER;
        if (open && openK >= .8f && x >= inset && x < inset + pickerWidth && y >= 0 && y < size + 2 * inset) {
            return (int) ((x - inset) * RoundVideoShapes.COUNT / pickerWidth);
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
