package org.telegram.ui.Components;

import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.LineHeightSpan;

/** Keeps ordinary header labels on their reference baseline without resizing or reshaping glyphs. */
public final class ReferenceHeaderMetrics {
    private ReferenceHeaderMetrics() {}

    public static boolean plainLabel(CharSequence text) {
        if (text == null || text.length() == 0 || text.length() > 256) return false;
        if (text instanceof Spanned spans && spans.nextSpanTransition(-1, text.length(), Object.class) < text.length()) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            // These are short, unstyled UI labels. Leave shaping, spans, emoji and rare marks
            // to Android; their bounds need not match a simple per-run Paint measurement.
            if (!(c >= ' ' && c <= '~' || c >= 'А' && c <= 'я' || c == 'Ё' || c == 'ё'
                    || c == '«' || c == '»' || c == '“' || c == '”' || c == '·' || c == '…' || c == '–' || c == '—' || c == '\u00a0')) return false;
        }
        return true;
    }

    // Fixed slots use their minimum visible height. A wrapping TextView may request extra space.
    public static CharSequence plain(CharSequence text, Paint paint, int slot, int visible) {
        if (!plainLabel(text) || app.heartgram.settings.FontLibrary.face(400, false) == null) return text;
        final Paint.FontMetricsInt actual = paint.getFontMetricsInt();
        final Paint reference = new Paint(paint);
        reference.setTypeface(Typeface.DEFAULT);
        final Paint.FontMetricsInt ref = reference.getFontMetricsInt();
        if (actual.ascent - actual.top + actual.bottom - actual.descent
                <= ref.ascent - ref.top + ref.bottom - ref.descent) return text;
        final Rect ink = new Rect();
        paint.getTextBounds(text.toString(), 0, text.length(), ink);
        if (ink.top < actual.ascent || ink.bottom > actual.descent) return text;

        final SpannableString display = new SpannableString(text);
        display.setSpan(new Padding(slot, visible), 0, display.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return display;
    }

    private static final class Padding implements LineHeightSpan.WithDensity {
        private final int slot, visible;
        Padding(int slot, int visible) { this.slot = slot; this.visible = visible; }

        @Override public void chooseHeight(CharSequence t, int s, int e, int sy, int y, Paint.FontMetricsInt fm) {}

        @Override public void chooseHeight(CharSequence t, int s, int e, int sy, int y,
                                           Paint.FontMetricsInt fm, TextPaint paint) {
            final Paint reference = new Paint(paint);
            reference.setTypeface(Typeface.DEFAULT);
            final Paint.FontMetricsInt ref = reference.getFontMetricsInt();
            final Rect ink = new Rect();
            final String run = t.toString();
            paint.getTextBounds(run, s, e, ink);
            int top = Math.min(fm.ascent, Math.min(ref.top, ink.top - 1));
            int bottom = Math.max(fm.descent, Math.max(ref.bottom, ink.bottom + 1));
            if (slot > 0) {
                if (ink.height() + 2 > visible) return; // Cannot make this line fit by shifting it.
                final float baseline = (slot - top - bottom) / 2f;
                final int above = (int) Math.ceil(1 - baseline - ink.top);
                final int below = (int) Math.ceil(baseline + ink.bottom + 1 - visible);
                if (above > 0) top -= 2 * above;
                else if (below > 0) bottom += 2 * below;
            }
            fm.top = top;
            fm.bottom = bottom;
        }
    }
}
