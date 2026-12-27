package app.heartgram.settings;

import android.graphics.Paint;
import android.graphics.Typeface;
import android.widget.TextView;

/** The native settings row's outer leading, without reserving a downloaded font's entire glyph atlas. */
public final class SettingsTextRhythm {
    private final TextView label;
    private final int before, after;

    static boolean hasExcessFontPadding(Paint.FontMetricsInt fm) {
        return fm.bottom - fm.top > 1.5f * (fm.descent - fm.ascent);
    }

    public SettingsTextRhythm(TextView label) {
        this.label = label;
        Paint.FontMetricsInt fm = label.getPaint().getFontMetricsInt();
        // Keep ordinary and fallback families on Android's padded layout, as in beta20.8.
        if (!hasExcessFontPadding(fm)) {
            label.setIncludeFontPadding(true);
            before = after = 0;
        } else {
            // Natural ascent/descent still belong to the selected font. Recreate only the
            // reference row's outer space not already covered by its natural line.
            Paint ref = new Paint(label.getPaint());
            ref.setTypeface(Typeface.DEFAULT);
            Paint.FontMetricsInt normal = ref.getFontMetricsInt();
            label.setIncludeFontPadding(false);
            before = Math.max(0, fm.ascent - normal.top);
            after = Math.max(0, normal.bottom - fm.descent);
        }
        setPadding(label.getPaddingLeft(), label.getPaddingTop(), label.getPaddingRight(), label.getPaddingBottom());
    }

    public void setPadding(int left, int right, int contentBottom) {
        setPadding(left, 0, right, contentBottom);
    }

    public void setPadding(int left, int contentTop, int right, int contentBottom) {
        label.setPadding(left, contentTop + before, right, contentBottom + after);
    }
}
