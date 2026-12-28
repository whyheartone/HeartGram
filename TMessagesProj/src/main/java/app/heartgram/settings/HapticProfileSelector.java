package app.heartgram.settings;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;

import app.heartgram.Haptics;

/** One moving selection, independent of list rebinds. Repeating a tap replays the sample. */
final class HapticProfileSelector extends LinearLayout {
    private static final int[][] WAVES = {
            {3, 5, 8, 11, 8, 5, 3},
            {4, 9, 17, 8, 20, 12, 4},
            {3, 4, 6, 23, 6, 4, 3}
    };
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.text.TextPaint measure = new android.text.TextPaint();
    private final Theme.ResourcesProvider provider;
    private final Pad[] pads = new Pad[WAVES.length];
    private int accent, ink, onAccent, surface;
    private int selected = -1;
    private float position, pulse;
    private ValueAnimator animator;

    HapticProfileSelector(Context context, Theme.ResourcesProvider provider) {
        super(context);
        this.provider = provider;
        setOrientation(HORIZONTAL);
        setLayoutDirection(LocaleController.isRTL ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
        setPadding(dp(13), dp(6), dp(13), dp(12));
        setBaselineAligned(false);
        for (int i = 0; i < pads.length; i++) {
            pads[i] = new Pad(context, i);
            addView(pads[i], new LayoutParams(0, dp(72), i == 1 ? 4f : 3f));
        }
        refresh();
    }

    void refresh() {
        int base = Theme.getColor(Theme.key_windowBackgroundWhite, provider);
        accent = Theme.getColor(Theme.key_featuredStickers_addButton, provider);
        ink = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, provider);
        onAccent = ColorUtils.calculateLuminance(accent) > 0.18 ? Color.BLACK : Color.WHITE;
        surface = ColorUtils.blendARGB(base, accent, .10f);
        int target = Haptics.profile() - Haptics.SOFT;
        if (target != selected || animator == null) settle(target);
        else render();
    }

    private void choose(Pad pad) {
        Haptics.select(null, pad.index + Haptics.SOFT);
        Haptics.sample(pad, null);
        if (!SharedConfig.animationsEnabled() || !isLaidOut()) {
            settle(pad.index);
            return;
        }
        if (animator != null) animator.cancel();
        float from = position;
        selected = pad.index;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(235);
        animator.setInterpolator(null);
        animator.addUpdateListener(value -> {
            float t = (float) value.getAnimatedValue();
            position = from + (selected - from) * CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(t);
            pulse = t == 1f ? 0f : (float) Math.sin(Math.PI * t);
            if (t == 1f) animator = null;
            render();
        });
        animator.start();
    }

    private void settle(int index) {
        if (animator != null) animator.cancel();
        animator = null;
        selected = index;
        position = index;
        pulse = 0;
        render();
    }

    private void render() {
        for (Pad pad : pads) {
            pad.setSelected(pad.index == selected);
            int color = Math.abs(position - pad.index) < .5f ? onAccent : ink;
            if (pad.getCurrentTextColor() != color) pad.setTextColor(color);
            pad.invalidate();
        }
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        settle(selected);
        super.onDetachedFromWindow();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        float width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        float size = dp(13);
        measure.set(pads[0].getPaint());
        measure.setTextSize(size);
        for (Pad pad : pads) {
            float room = width * (pad.index == 1 ? .4f : .3f) - dp(18);
            float natural = measure.measureText(pad.getText().toString());
            if (natural > 0) size = Math.min(size, measure.getTextSize() * room / natural);
        }
        size = Math.max(dp(10), (float) Math.floor(size));
        for (Pad pad : pads) {
            if (pad.getTextSize() != size) pad.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        float top = getPaddingTop(), bottom = getHeight() - getPaddingBottom();
        float radius = dp(21);
        paint.setColor(surface);
        canvas.drawRoundRect(getPaddingLeft(), top, getWidth() - getPaddingRight(), bottom, radius, radius, paint);
        int start = (int) position;
        int end = Math.min(start + 1, pads.length - 1);
        float left = pads[start].getLeft() + (pads[end].getLeft() - pads[start].getLeft()) * (position - start);
        float right = pads[start].getRight() + (pads[end].getRight() - pads[start].getRight()) * (position - start);
        float inset = dp(3);
        paint.setColor(accent);
        canvas.drawRoundRect(left + inset, top + inset, right - inset, bottom - inset,
                radius - inset, radius - inset, paint);
        super.dispatchDraw(canvas);
    }

    private final class Pad extends TextView {
        final int index;

        Pad(Context context, int index) {
            super(context);
            this.index = index;
            setText(HapticsActivity.style(index + Haptics.SOFT));
            setTypeface(AndroidUtilities.bold());
            setMaxLines(1);
            setEllipsize(android.text.TextUtils.TruncateAt.END);
            setIncludeFontPadding(false);
            setGravity(Gravity.CENTER);
            setOnClickListener(v -> choose(this));
            android.graphics.drawable.GradientDrawable mask = new android.graphics.drawable.GradientDrawable();
            mask.setColor(android.graphics.Color.WHITE);
            mask.setCornerRadius(dp(21) - dp(3));
            setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(Theme.getColor(Theme.key_listSelector, provider)), null,
                    new android.graphics.drawable.InsetDrawable(mask, dp(3), dp(3), dp(3), dp(3))));
            // Installing the inset ripple replaces TextView padding. Reserve the wave band last.
            setPadding(0, dp(31), 0, 0);
        }

        @Override protected void onDraw(Canvas canvas) {
            paint.setColor(getCurrentTextColor());
            int[] heights = WAVES[index];
            float mid = getWidth() * .5f, cy = dp(23);
            float maxHalfHeight = Math.max(0, Math.min(cy - dp(6),
                    getBaseline() + getPaint().ascent() - dp(4) - cy));
            float half = dp(3) / 2f;
            for (int i = 0; i < heights.length; i++) {
                float x = mid + (i - 3) * dp(5);
                float y = dp(heights[i]) / 2f;
                if (selected == index) y *= 1f + pulse * .36f;
                y = Math.min(y, maxHalfHeight);
                canvas.drawRoundRect(x - half, cy - y, x + half, cy + y, half, half, paint);
            }
            super.onDraw(canvas);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(RadioButton.class.getName());
            info.setCheckable(true);
            info.setChecked(isSelected());
        }
    }
}
