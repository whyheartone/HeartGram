package app.exteraless.appearance;

import static org.telegram.messenger.AndroidUtilities.dp;

import app.heartgram.Haptics;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.HapticFeedbackConstants;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.SeekBarView;

/**
 * Слайдер с заголовком и подписями по краям — как в exteraGram (AltSeekbar).
 * Используется для закругления аватарок: слева «Квадрат», справа «Круг».
 */
@SuppressLint("ViewConstructor")
public class AvatarCornersSeekBar extends FrameLayout {

    public interface OnDrag {
        void run(int value);
    }

    private Runnable onDragFinished;
    private boolean valueChanged;

    public void setOnDragFinished(Runnable listener) {
        onDragFinished = listener;
    }

    private void finishDrag() {
        if (!valueChanged) return;
        valueChanged = false;
        if (onDragFinished != null) onDragFinished.run();
    }

    private final AnimatedTextView headerValue;
    private final TextView leftTextView;
    private final TextView rightTextView;
    public final SeekBarView seekBarView;

    private final int min, max;
    private float currentValue;
    private int roundedValue;
    private int vibro = -1;

    public AvatarCornersSeekBar(Context context, OnDrag onDrag, int min, int max,
                                String title, String left, String right) {
        super(context);

        this.max = max;
        this.min = min;

        LinearLayout headerLayout = new LinearLayout(context);
        headerLayout.setBaselineAligned(false);
        headerLayout.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);

        TextView headerTextView = new TextView(context);
        headerTextView.setIncludeFontPadding(false);
        headerTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        headerTextView.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
        headerTextView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        headerTextView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        headerTextView.setSingleLine(true);
        headerTextView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        headerTextView.setText(title);
        headerLayout.addView(headerTextView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL));

        headerValue = new AnimatedTextView(context, false, true, true) {
            final Drawable backgroundDrawable = Theme.createRoundRectDrawable(dp(4),
                    Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader), 0.15f));

            @Override
            protected void onDraw(Canvas canvas) {
                backgroundDrawable.setBounds(0, 0,
                        (int) (getPaddingLeft() + getDrawable().getCurrentWidth() + getPaddingRight()),
                        getMeasuredHeight());
                backgroundDrawable.draw(canvas);
                super.onDraw(canvas);
            }
        };
        headerValue.setAnimationProperties(.45f, 0, 240, CubicBezierInterpolator.EASE_OUT_QUINT);
        headerValue.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
        headerValue.setPadding(dp(5.33f), dp(2), dp(5.33f), dp(2));
        headerValue.setTextSize(dp(12));
        headerValue.setIncludeFontPadding(false);
        int badgeHeight = Math.max(17, (int) Math.ceil((headerValue.getTextHeight() + dp(4)) / AndroidUtilities.density));
        headerValue.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        headerLayout.addView(headerValue, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, badgeHeight, Gravity.CENTER_VERTICAL, 6, 0, 0, 0));

        addView(headerLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.FILL_HORIZONTAL, 21, 14, 21, 0));

        seekBarView = new SeekBarView(context, true, null);
        seekBarView.setReportChanges(true);
        seekBarView.setDelegate(new SeekBarView.SeekBarViewDelegate() {
            @Override
            public void onSeekBarDrag(boolean stop, float progress) {
                float newValue = min + (max - min) * progress;
                if (Math.round(newValue) != roundedValue) {
                    setProgress(progress);
                    onDrag.run(roundedValue);
                    valueChanged = true;
                }
                if (stop) finishDrag();
            }

            @Override
            public void onSeekBarPressed(boolean pressed) {
                if (!pressed) finishDrag();
            }
        });
        addView(seekBarView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 56, Gravity.TOP, 6, 56, 6, 0));

        FrameLayout valuesView = new FrameLayout(context);

        leftTextView = new TextView(context);
        leftTextView.setTypeface(org.telegram.messenger.AndroidUtilities.regular());
        leftTextView.setIncludeFontPadding(false);
        leftTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        leftTextView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        leftTextView.setGravity(Gravity.LEFT);
        leftTextView.setText(left);
        valuesView.addView(leftTextView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.CENTER_VERTICAL));

        rightTextView = new TextView(context);
        rightTextView.setTypeface(org.telegram.messenger.AndroidUtilities.regular());
        rightTextView.setIncludeFontPadding(false);
        rightTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        rightTextView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        rightTextView.setGravity(Gravity.RIGHT);
        rightTextView.setText(right);
        valuesView.addView(rightTextView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.RIGHT | Gravity.CENTER_VERTICAL));

        addView(valuesView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.FILL_HORIZONTAL, 21, 44, 21, 0));
    }

    // ActionBarLayout probes the touched subtree before starting a back swipe.
    // Include the labels and end caps even when the thumb is already at its limit.
    @Override
    public boolean canScrollHorizontally(int direction) {
        return isEnabled();
    }

    private final int touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
    private float downX, downY;
    private boolean forwarded, dragging;

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            dragging = false;
            forwarded = isEnabled() && downY >= seekBarView.getTop() - dp(14);
            if (forwarded) requestDisallowInterceptTouchEvent(true);
        }
        if (!forwarded) return super.dispatchTouchEvent(event);
        final float dx = Math.abs(event.getX() - downX);
        final float dy = Math.abs(event.getY() - downY);
        boolean vertical = action == MotionEvent.ACTION_MOVE && !dragging && dy > dx && dy > touchSlop;
        if (!vertical && dx > touchSlop) dragging = true;
        // Project touches on the end labels onto the rail, but hand vertical scrolling back to the list.
        MotionEvent mapped = MotionEvent.obtain(event);
        try {
            mapped.setLocation(event.getX() - seekBarView.getLeft(), seekBarView.getHeight() / 2f);
            if (vertical) mapped.setAction(MotionEvent.ACTION_CANCEL);
            seekBarView.dispatchTouchEvent(mapped);
        } finally {
            mapped.recycle();
        }
        if (vertical || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            forwarded = dragging = false;
            requestDisallowInterceptTouchEvent(false);
        }
        return true;
    }

    private void updateValues() {
        int middle = (max - min) / 2 + min;
        if (currentValue >= middle * 1.5f - min * 0.5f) {
            rightTextView.setTextColor(ColorUtils.blendARGB(
                    Theme.getColor(Theme.key_windowBackgroundWhiteGrayText),
                    Theme.getColor(Theme.key_windowBackgroundWhiteBlueText),
                    (currentValue - (middle * 1.5f - min * 0.5f)) / (max - (middle * 1.5f - min * 0.5f))
            ));
            leftTextView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        } else if (currentValue <= (middle + min) * 0.5f) {
            leftTextView.setTextColor(ColorUtils.blendARGB(
                    Theme.getColor(Theme.key_windowBackgroundWhiteGrayText),
                    Theme.getColor(Theme.key_windowBackgroundWhiteBlueText),
                    (currentValue - (middle + min) * 0.5f) / (min - (middle + min) * 0.5f)
            ));
            rightTextView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        } else {
            leftTextView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            rightTextView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        }
    }

    public void setValue(int value) {
        setProgress(max == min ? 0f : (value - min) / (float) (max - min));
    }

    public void setProgress(float progress) {
        progress = Math.max(0f, Math.min(1f, progress));
        currentValue = min + (max - min) * progress;
        roundedValue = Math.round(currentValue);
        seekBarView.setProgress(progress);
        headerValue.cancelAnimation();
        CharSequence label = getTextForHeader();
        headerValue.getDrawable().setCenterDigits(label.length() > 0 && Character.isDigit(label.charAt(0)));
        headerValue.setText(label, isLaidOut() && org.telegram.messenger.SharedConfig.animationsEnabled());
        if (dragging && (roundedValue == min || roundedValue == max) && roundedValue != vibro) {
            vibro = roundedValue;
            Haptics.replace(this, Haptics.Action.SLIDER, HapticFeedbackConstants.CLOCK_TICK, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        } else if (roundedValue > min && roundedValue < max) {
            vibro = -1;
        }
        updateValues();
    }

    /**
     * Единица измерения для промежуточных значений, например «dp» у радиуса секций
     * (exteraGram: formatSectionRadius — 0 «Off», 28 «Max», иначе «N dp»).
     * Пусто у закругления аватарок, где число выводится без единиц.
     */
    private String valueSuffix = "";

    public void setValueSuffix(String suffix) {
        valueSuffix = suffix == null ? "" : suffix.trim();
    }

    public CharSequence getTextForHeader() {
        CharSequence text;
        if (roundedValue == min) {
            text = leftTextView.getText();
        } else if (roundedValue == max) {
            text = rightTextView.getText();
        } else {
            text = valueSuffix.isEmpty() ? String.valueOf(roundedValue) : roundedValue + ("%".equals(valueSuffix) ? "" : " ") + valueSuffix;
        }
        // Верхний регистр нужен закруглению аватарок («CIRCLE»), но не радиусу секций:
        // у экстеры там «20 dp», «Off», «Max» как есть.
        return valueSuffix.isEmpty() ? text.toString().toUpperCase() : text;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(
                MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(112), MeasureSpec.EXACTLY)
        );
    }
}
