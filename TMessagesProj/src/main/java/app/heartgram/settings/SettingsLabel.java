package app.heartgram.settings;

import android.graphics.Rect;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.LineHeightSpan;
import android.widget.TextView;

/** Keep compact labels readable when a custom font reserves space far outside its glyphs. */
public final class SettingsLabel {
    private SettingsLabel() {}

    public static void set(TextView view, CharSequence text) {
        view.setIncludeFontPadding(false);
        TextPaint paint = view.getPaint();
        float size = paint.getTextSize();
        if (TextUtils.isEmpty(text) || paint.getFontMetricsInt(null) <= size * 1.45f) {
            view.setText(text);
            return;
        }

        // Some fonts also inflate ascent/descent, which includeFontPadding does not change.
        Rect ink = new Rect();
        paint.getTextBounds(text.toString(), 0, text.length(), ink);
        int ascent = Math.min(-Math.round(size), ink.top - 1);
        int descent = Math.max(Math.round(size * .25f), ink.bottom + 1);
        SpannableString label = new SpannableString(text);
        LineHeightSpan height = (value, start, end, spanY, lineY, fm) -> {
            fm.top = fm.ascent = Math.max(fm.ascent, ascent);
            fm.bottom = fm.descent = Math.min(fm.descent, descent);
        };
        label.setSpan(height, 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(label);
    }
}
