package app.heartgram.settings;

import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.function.BiConsumer;

import app.heartgram.Haptics;

/** Only the Apply button in the enclosing sheet persists these choices. */
final class HapticStrengthSelector extends LinearLayout {
    private final TextView label;
    private final LinearLayout levels;
    private final int foreground, accent;
    private int selected;

    HapticStrengthSelector(Context context, Theme.ResourcesProvider provider, int initial,
                           BiConsumer<View, Integer> preview) {
        super(context);
        selected = initial;
        setOrientation(VERTICAL);
        foreground = Theme.getColor(Theme.key_dialogTextBlack, provider);
        accent = Theme.getColor(Theme.key_dialogTextBlue, provider);
        label = new TextView(context);
        label.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        label.setTypeface(AndroidUtilities.bold());
        label.setTextSize(14);
        label.setTextColor(foreground);
        addView(label, LayoutHelper.createLinear(-1, -2, 4, 4, 4, 6));

        levels = new LinearLayout(context);
        levels.setLayoutDirection(LocaleController.isRTL ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
        levels.setBackground(Theme.createRoundRectDrawable(dp(16), ColorUtils.setAlphaComponent(foreground, 13)));
        addView(levels, LayoutHelper.createLinear(-1, 48));
        for (int i = 0; i < HapticsActivity.POWERS.length; i++) {
            int value = HapticsActivity.POWERS[i];
            Level button = new Level(context, i);
            button.setContentDescription(HapticsActivity.strengthTitle(value, true));
            button.setOnClickListener(v -> {
                selected = value;
                refresh();
                preview.accept(v, value);
            });
            levels.addView(button, LayoutHelper.createLinear(0, -1, 1f));
        }
        refresh();
    }

    int value() {
        return selected;
    }

    void setAvailable(boolean available) {
        for (int i = 0; i < levels.getChildCount(); i++) levels.getChildAt(i).setEnabled(available);
        setAlpha(available ? 1f : .45f);
    }

    private void refresh() {
        String title = HapticsActivity.strengthTitle(selected, true);
        if (selected == 0) title += " (" + HapticsActivity.strengthTitle(Haptics.power(), false) + ")";
        label.setText(tr("Сила", "Strength") + " · " + title);
        for (int i = 0; i < levels.getChildCount(); i++) {
            levels.getChildAt(i).setSelected(HapticsActivity.POWERS[i] == selected);
        }
    }

    private final class Level extends TextView {
        private final int bars;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Level(Context context, int bars) {
            super(context);
            this.bars = bars;
            paint.setStrokeWidth(dp(3));
            paint.setStrokeCap(Paint.Cap.ROUND);
            setGravity(Gravity.CENTER);
            setTypeface(AndroidUtilities.bold());
            setTextSize(13);
            setTextColor(foreground);
            if (bars == 0) setText(tr("Авто", "Auto"));
            android.graphics.drawable.GradientDrawable mask = new android.graphics.drawable.GradientDrawable();
            mask.setColor(android.graphics.Color.WHITE);
            mask.setCornerRadius(dp(14));
            setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(ColorUtils.setAlphaComponent(foreground, 22)), null,
                    new android.graphics.drawable.InsetDrawable(mask, dp(2), dp(3), dp(2), dp(3))));
            setFocusable(true);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (isSelected()) {
                paint.setColor(ColorUtils.setAlphaComponent(accent, 46));
                canvas.drawRoundRect(dp(2), dp(3), getWidth() - dp(2), getHeight() - dp(3), dp(14), dp(14), paint);
            }
            if (bars == 0) {
                super.onDraw(canvas);
                return;
            }
            paint.setColor(foreground);
            float cy = getHeight() / 2f;
            for (int i = 0; i < bars; i++) {
                float x = getWidth() / 2f + (i - (bars - 1) / 2f) * dp(6);
                float half = dp(2 + 2 * i);
                canvas.drawLine(x, cy - half, x, cy + half, paint);
            }
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName("android.widget.RadioButton");
            info.setCheckable(true);
            info.setChecked(isSelected());
        }
    }
}
