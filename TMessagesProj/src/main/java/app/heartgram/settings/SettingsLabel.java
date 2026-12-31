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

    /** Adjacent wrap-content labels need only one line box per label, not two extra font bounds. */
    public static void setStacked(TextView view, CharSequence text) {
        TextPaint paint = view.getPaint();
        if (SettingsTextRhythm.hasExcessFontPadding(paint.getFontMetricsInt())
                || paint.getFontMetricsInt(null) > paint.getTextSize() * 1.45f) {
            set(view, text);
        } else {
            // Keep the platform's outer leading for normal fonts, including after a font change.
            view.setIncludeFontPadding(true);
            view.setText(text);
        }
    }

    /** Hold the title still as a settings counter changes, including proportional or localized digits. */
    public static int fractionWidth(TextPaint paint, String label) {
        int slash = label == null ? -1 : label.indexOf('/');
        if (slash < 1 || slash == label.length() - 1) return -1;
        int digit = Character.digit(label.charAt(slash + 1), 10);
        if (digit < 0) return -1;
        char zero = (char) (label.charAt(slash + 1) - digit);
        char[] digits = new char[10];
        for (int i = 0; i < digits.length; i++) digits[i] = (char) (zero + i);
        float[] widths = new float[digits.length];
        paint.getTextWidths(digits, 0, digits.length, widths);
        float widest = 0;
        for (float width : widths) widest = Math.max(widest, width);
        float reserved = widest * (label.length() - slash - 1) + paint.measureText(label, slash, label.length());
        return (int) Math.ceil(Math.max(paint.measureText(label), reserved));
    }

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
        android.graphics.Paint.FontMetricsInt base = paint.getFontMetricsInt();
        SpannableString label = new SpannableString(text);
        LineHeightSpan height = (value, start, end, spanY, lineY, fm) -> {
            // A replacement span or fallback script can need more space than the base face.
            if (fm.ascent < base.ascent || fm.descent > base.descent) return;
            fm.top = fm.ascent = Math.max(fm.ascent, ascent);
            fm.bottom = fm.descent = Math.min(fm.descent, descent);
        };
        label.setSpan(height, 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(label);
    }
}
