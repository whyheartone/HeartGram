package org.telegram.ui.Components;

import android.graphics.Paint;
import android.graphics.Rect;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.text.style.ParagraphStyle;
import android.text.style.RelativeSizeSpan;
import android.widget.TextView;

/** Keep a short title aligned with its native text neighbour without changing its typeface or glyph width. */
public final class GiftLabelMetrics {
    private GiftLabelMetrics() {}

    // Called at bind, never during scrolling or animation. A tall script, replacement span or unknown
    // metrics keeps the full native envelope. verticalPadding is the unmodified design padding.
    public static void bind(TextView label, int verticalPadding) {
        final CharSequence text = label.getText();
        int top = verticalPadding, bottom = verticalPadding;
        boolean useFullPadding = true;
        if (safeToMeasure(text)) {
            final TextPaint paint = label.getPaint();
            final Paint.FontMetricsInt face = paint.getFontMetricsInt();
            final Paint reference = new Paint(paint);
            reference.setTypeface(null);
            final Paint.FontMetricsInt normal = reference.getFontMetricsInt();
            final int faceExtra = face.ascent - face.top + face.bottom - face.descent;
            final int normalExtra = normal.ascent - normal.top + normal.bottom - normal.descent;
            if (faceExtra > normalExtra + Math.max(1, Math.round(paint.getTextSize() / 4f))) {
                final Rect ink = new Rect();
                final String value = text.toString();
                paint.getTextBounds(value, 0, value.length(), ink);
                if (ink.top >= face.ascent && ink.bottom <= face.descent) {
                    // Preserve the neighbour's baseline and outer line box, not the extrema of unrelated glyphs.
                    top += Math.max(0, face.ascent - normal.top);
                    bottom += Math.max(0, normal.bottom - face.descent);
                    useFullPadding = false;
                }
            }
        }
        if (label.getIncludeFontPadding() != useFullPadding) label.setIncludeFontPadding(useFullPadding);
        if (label.getPaddingTop() != top || label.getPaddingBottom() != bottom) {
            label.setPadding(label.getPaddingLeft(), top, label.getPaddingRight(), bottom);
        }
    }

    private static boolean safeToMeasure(CharSequence text) {
        if (text == null || text.length() == 0 || text.length() > 256) return false;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n' || text.charAt(i) == '\r') return false;
        }
        if (text instanceof Spanned) {
            final Spanned spans = (Spanned) text;
            if (spans.getSpans(0, text.length(), ParagraphStyle.class).length != 0) return false;
            for (MetricAffectingSpan span : spans.getSpans(0, text.length(), MetricAffectingSpan.class)) {
                if (!(span instanceof RelativeSizeSpan)) return false;
                // The collectible number uses a smaller suffix. A larger run needs native metrics.
                final float scale = ((RelativeSizeSpan) span).getSizeChange();
                if (!(scale > 0 && scale <= 1)) return false;
            }
        }
        return true;
    }
}
