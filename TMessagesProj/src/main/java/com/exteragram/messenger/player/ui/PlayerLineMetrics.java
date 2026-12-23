package com.exteragram.messenger.player.ui;

import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.LineHeightSpan;
import android.text.StaticLayout;
import android.text.TextUtils;
import android.widget.TextView;

/** Vertical space for an actual single-line label, not the extrema of every glyph in its font. */
public final class PlayerLineMetrics {
    private PlayerLineMetrics() {}

    public static void configure(TextView label) {
        label.setIncludeFontPadding(false);
        if (Build.VERSION.SDK_INT >= 28) label.setFallbackLineSpacing(true);
    }

    /** Keep the normal single-line reference baseline when a substituted prefix reserves
     * unrelated glyph extrema. Do not cap the shaped ascent/descent or change the glyphs. */
    public static CharSequence playerLabel(CharSequence content, int prefixLength, Paint base, Typeface face) {
        if (face == null || prefixLength <= 0 || prefixLength > content.length()
                || app.heartgram.settings.FontLibrary.face(400, false) == null) return content;
        final Paint styled = new Paint(base);
        styled.setTypeface(face);
        final Paint.FontMetricsInt actual = styled.getFontMetricsInt();
        final Paint reference = new Paint(base);
        reference.setTypeface(Typeface.DEFAULT);
        final Paint.FontMetricsInt ref = reference.getFontMetricsInt();
        if (actual.ascent - actual.top + actual.bottom - actual.descent
                <= ref.ascent - ref.top + ref.bottom - ref.descent) return content;

        // Test the two runs with their real faces; unusual marks and tall fallback keep full padding.
        final String text = content.toString();
        final Rect ink = new Rect();
        styled.getTextBounds(text, 0, prefixLength, ink);
        if (ink.top < actual.ascent || ink.bottom > actual.descent) return content;
        if (prefixLength < text.length()) {
            reference.getTextBounds(text, prefixLength, text.length(), ink);
            if (ink.top < ref.ascent || ink.bottom > ref.descent) return content;
        }
        final Spannable result = content instanceof Spannable ? (Spannable) content : new SpannableString(content);
        result.setSpan((LineHeightSpan) (value, start, end, startY, v, fm) -> {
            fm.top = Math.min(fm.ascent, ref.top);
            fm.bottom = Math.max(fm.descent, ref.bottom);
        }, 0, content.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return result;
    }

    /** Called on metadata change, not per progress tick or animation frame. */
    public static int heightFor(TextView label, CharSequence content) {
        final String text = TextUtils.isEmpty(content) ? " " : content.toString().replace('\n', ' ');
        final android.text.TextPaint paint = label.getPaint();
        final StaticLayout layout;
        if (Build.VERSION.SDK_INT >= 23) {
            StaticLayout.Builder builder = StaticLayout.Builder.obtain(text, 0, text.length(), paint, 1 << 20)
                    .setIncludePad(false).setMaxLines(1);
            if (Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(true);
            layout = builder.build();
        } else {
            layout = new StaticLayout(text, paint, 1 << 20, Layout.Alignment.ALIGN_NORMAL, 1f, 0, false);
        }
        final int h = layout.getLineBottom(0), baseline = layout.getLineBaseline(0);
        final Rect ink = new Rect();
        paint.getTextBounds(text, 0, text.length(), ink);
        // CENTER_VERTICAL: reserve matching room on both sides when stacked accents
        // or a fallback script extends past normal ascent/descent.
        int overshoot = Math.max(-ink.top - baseline, baseline + ink.bottom - h);
        return Math.max(label.getLineHeight(), h + 2 * Math.max(0, overshoot + 1))
                + label.getCompoundPaddingTop() + label.getCompoundPaddingBottom();
    }
}
