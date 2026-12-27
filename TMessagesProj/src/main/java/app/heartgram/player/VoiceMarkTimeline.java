package app.heartgram.player;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.widget.SeekBar;
import android.view.MotionEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.telegram.messenger.AndroidUtilities;

/** Standard accessible seek slider, with the original 5-bit Telegram voice waveform drawn in its track. */
final class VoiceMarkTimeline extends SeekBar {
    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final int playedColor;
    private final int pendingColor;
    private final int labelColor;
    private final int surfaceColor;
    private final float fontBottom;
    private byte[] packed;
    private float[] bars = new float[0];
    private List<Label> labels = new ArrayList<>();
    private String selectedId;
    private int playbackMs = -1;
    private Consumer<String> labelClick;
    private Label pendingTap;
    private boolean labelGesture, cancellingTouch;
    private float downX, downY;
    private final ArrayList<Label> visibleLabels = new ArrayList<>();

    private record Label(String id, int ms, String text, float width) {}

    VoiceMarkTimeline(Context context, int played, int pending, int label, int surface) {
        super(context);
        playedColor = played;
        pendingColor = pending;
        labelColor = label;
        surfaceColor = surface;
        setPadding(dp(13), 0, dp(13), 0);
        // Keep native seeking, keyboard and TalkBack semantics. A narrow thumb exposes nearby marks.
        setProgressTintList(ColorStateList.valueOf(0));
        setProgressBackgroundTintList(ColorStateList.valueOf(0));
        setSecondaryProgressTintList(ColorStateList.valueOf(0));
        setSplitTrack(false);
        GradientDrawable cursor = new GradientDrawable();
        cursor.setSize(dp(7), dp(32));
        cursor.setColor(playedColor);
        cursor.setStroke(dp(1), surfaceColor);
        cursor.setCornerRadius(dp(4));
        setThumbTintList(null);
        setThumb(cursor);
        paint.setTypeface(org.telegram.messenger.AndroidUtilities.regular());
        paint.setTextSize(sp(12));
        fontBottom = paint.getFontMetrics().bottom;
    }

    private float sp(float size) {
        return size * getResources().getDisplayMetrics().scaledDensity;
    }

    private static int dp(float size) { return AndroidUtilities.dp(size); }

    // Keep an actual text-metrics margin above tall glyphs when the user scales system fonts.
    int preferredHeight() {
        return heightForLabels(paint.getFontMetrics().top, fontBottom);
    }

    static int heightForLabels(float fontTop, float fontBottom) {
        return Math.max(dp(74), (int) Math.ceil(2 * (dp(20) + fontBottom - fontTop)));
    }

    boolean needsWaveform() { return packed == null || packed.length == 0; }

    void setWaveform(byte[] waveform) {
        if (packed == waveform) return;
        packed = waveform;
        buildBars();
        invalidate();
    }

    void setMarks(List<VoiceBookmarkStore.Mark> marks, String selected) {
        selectedId = selected;
        ArrayList<Label> result = new ArrayList<>(marks.size());
        for (VoiceBookmarkStore.Mark mark : marks) {
            String title = TextUtils.ellipsize(mark.name(), paint, dp(96),
                    TextUtils.TruncateAt.END).toString();
            result.add(new Label(mark.id(), (int) mark.timeMs(), title, paint.measureText(title)));
        }
        labels = result;
        invalidate();
    }

    void setPlaybackPosition(int position) {
        if (playbackMs == position) return;
        playbackMs = position;
        invalidate();
    }

    void setLabelClickListener(Consumer<String> listener) { labelClick = listener; }

    boolean isCancellingTouch() { return cancellingTouch; }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            labelGesture = false;
            pendingTap = null;
            if (labelClick != null && event.getY() < getHeight() / 2f - dp(11)) {
                float left = getPaddingLeft(), right = getWidth() - getPaddingRight();
                for (Label label : visibleLabels) {
                    float lx = labelLeft(label, left, right);
                    if (event.getX() >= lx - dp(4) && event.getX() <= lx + label.width + dp(4)) {
                        labelGesture = true;
                        pendingTap = label;
                        downX = event.getX();
                        downY = event.getY();
                        break;
                    }
                }
            }
        }
        if (labelGesture) {
            if (action == MotionEvent.ACTION_MOVE && (Math.abs(event.getX() - downX) > dp(9)
                    || Math.abs(event.getY() - downY) > dp(9))) pendingTap = null;
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                Label target = pendingTap;
                pendingTap = null;
                labelGesture = false;
                if (action == MotionEvent.ACTION_UP && target != null) {
                    performClick();
                    labelClick.accept(target.id);
                }
            }
            return true;
        }
        cancellingTouch = action == MotionEvent.ACTION_CANCEL;
        boolean handled = super.onTouchEvent(event);
        cancellingTouch = false;
        return handled;
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        buildBars();
    }

    static int sample(byte[] bytes, int index) {
        int bit = index * 5;
        int offset = bit / 8;
        int currentBits = Math.min(5, 8 - bit % 8);
        int remaining = 5 - currentBits;
        int value = ((bytes[offset] & 255) >>> (bit % 8)) & ((1 << currentBits) - 1);
        if (remaining > 0 && offset + 1 < bytes.length) {
            value = (value << remaining) | (bytes[offset + 1] & ((1 << remaining) - 1));
        }
        return value;
    }

    private void buildBars() {
        int samples = packed == null ? 0 : packed.length * 8 / 5;
        if (samples == 0) {
            bars = new float[0];
            return;
        }
        int count = Math.max(1, (getWidth() - getPaddingLeft() - getPaddingRight()) / dp(3));
        bars = new float[count];
        for (int i = 0; i < count; i++) {
            int from = i * samples / count;
            int to = Math.max(from + 1, (i + 1) * samples / count);
            int peak = 0;
            for (int j = from; j < to; j++) peak = Math.max(peak, sample(packed, j));
            bars[i] = peak / 31f;
        }
    }

    private float x(int ms) {
        float from = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? getWidth() - getPaddingRight() : getPaddingLeft();
        float to = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? getPaddingLeft() : getWidth() - getPaddingRight();
        return from + (to - from) * Math.max(0, Math.min(1, ms / (float) Math.max(1, getMax())));
    }

    @Override protected synchronized void onDraw(Canvas canvas) {
        float left = getPaddingLeft(), right = getWidth() - getPaddingRight();
        float center = getHeight() / 2f, playX = x(playbackMs);
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        paint.setColor(pendingColor);
        if (bars.length == 0) {
            // Metadata can omit amplitude bytes; keep a truthful seek track, not invented audio.
            canvas.drawRoundRect(left, center - dp(1), right, center + dp(1), dp(1), dp(1), paint);
            if (playbackMs >= 0) {
                paint.setColor(playedColor);
                canvas.drawRect(rtl ? playX : left, center - dp(1), rtl ? right : playX, center + dp(1), paint);
            }
        } else {
            for (int i = 0; i < bars.length; i++) {
                float offset = (i + .5f) * (right - left) / bars.length;
                float px = rtl ? right - offset : left + offset;
                float half = dp(1) + bars[i] * dp(9);
                paint.setColor(playbackMs >= 0 && (rtl ? px >= playX : px <= playX) ? playedColor : pendingColor);
                canvas.drawRoundRect(px - dp(1), center - half, px + dp(1), center + half, dp(1), dp(1), paint);
            }
        }
        if (playbackMs >= 0) {
            paint.setColor(playedColor);
            canvas.drawRoundRect(playX - dp(1), center - dp(12), playX + dp(1), center + dp(12), dp(1), dp(1), paint);
        }
        float labelY = center - dp(16) - fontBottom;
        visibleLabels.clear();
        // Keep the selected draft legible while it moves. Otherwise, follow the chapter being heard.
        Label selected = null;
        for (Label label : labels) {
            if (label.id.equals(selectedId) || selectedId == null && label.ms <= playbackMs) selected = label;
        }
        for (Label label : labels) {
            float px = x(label.id.equals(selectedId) ? getProgress() : label.ms);
            // Knock out the waveform under each pin so even a short chapter survives a bright waveform.
            paint.setColor(surfaceColor);
            canvas.drawRoundRect(px - dp(2), center - dp(13), px + dp(2), center + dp(16), dp(2), dp(2), paint);
            paint.setColor(label == selected ? playedColor : labelColor);
            canvas.drawRect(px - dp(1), center - dp(12), px + dp(1), center + dp(16), paint);
            canvas.drawRoundRect(px - dp(3), center + dp(14), px + dp(3), center + dp(20), dp(3), dp(3), paint);
        }
        super.onDraw(canvas);
        float activeLeft = selected == null ? -10000 : labelLeft(selected, left, right);
        float activeRight = activeLeft + (selected == null ? 0 : selected.width);
        float priorRight = -10000;
        paint.setColor(labelColor);
        for (int i = 0; i < labels.size(); i++) {
            Label label = labels.get(rtl ? labels.size() - i - 1 : i);
            float start = labelLeft(label, left, right), end = start + label.width;
            if (label == selected || start < priorRight + dp(7)
                    || start < activeRight + dp(7) && end > activeLeft - dp(7)) continue;
            canvas.drawText(label.text, start, labelY, paint);
            visibleLabels.add(label);
            priorRight = end;
        }
        if (selected != null) {
            paint.setColor(playedColor);
            canvas.drawText(selected.text, activeLeft, labelY, paint);
            visibleLabels.add(selected);
        }
    }

    private float labelLeft(Label label, float left, float right) {
        int position = label.id.equals(selectedId) ? getProgress() : label.ms;
        return Math.max(left, Math.min(right - label.width, x(position) - label.width / 2));
    }
}
