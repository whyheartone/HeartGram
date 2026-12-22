package org.telegram.ui.Cells;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Rect;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.DynamicDrawableSpan;
import android.text.style.LineHeightSpan;
import android.text.style.MetricAffectingSpan;
import android.text.style.ParagraphStyle;
import android.widget.TextView;
import org.telegram.messenger.Emoji;

/** A single pack title; keep Android shaping, spans, font size, weight and measured width. */
class StickerPackTitleView extends TextView {
    // When nonzero the panel header may spend its top inset (then grow) to fit genuine tall marks.
    int compactLineHeight;
    private final int maxCompactHeight;

    StickerPackTitleView(Context context, int maxCompactHeight) {
        super(context);
        this.maxCompactHeight = maxCompactHeight;
    }

    @Override public void setText(CharSequence text, BufferType type) {
        compactLineHeight = 0;
        if (text != null && text.length() != 0 && text.length() <= 256 && getPaint() != null) {
            text = fit(text);
        }
        super.setText(text, type);
    }

    private CharSequence fit(CharSequence text) {
        // A TextView can rebind its own buffer when a typeface or transformation changes.
        if (text instanceof Spanned) {
            Spanned sp = (Spanned) text;
            TitleLine[] previous = sp.getSpans(0, text.length(), TitleLine.class);
            if (previous.length != 0) {
                SpannableString copy = new SpannableString(text);
                for (TitleLine line : previous) copy.removeSpan(line);
                text = copy;
            }
        }
        Paint paint = getPaint();
        Paint.FontMetricsInt face = paint.getFontMetricsInt();
        Paint ref = new Paint(paint);
        ref.setTypeface(null);
        Paint.FontMetricsInt standard = ref.getFontMetricsInt();
        if (face.ascent - face.top + face.bottom - face.descent <=
                standard.ascent - standard.top + standard.bottom - standard.descent + Math.round(paint.getTextSize() / 4f)) {
            return text;
        }
        final String value = text.toString();
        if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) return text;
        int emojiHeight = 0;
        if (text instanceof Spanned) {
            Spanned sp = (Spanned) text;
            if (sp.getSpans(0, text.length(), ParagraphStyle.class).length != 0) return text;
            for (MetricAffectingSpan span : sp.getSpans(0, text.length(), MetricAffectingSpan.class)) {
                if (!(span instanceof Emoji.EmojiSpan)) return text;
                Emoji.EmojiSpan emoji = (Emoji.EmojiSpan) span;
                // The pack bind creates ordinary baseline-independent, bottom-aligned emoji. Leave
                // animated, transformed and third-party replacements to native layout.
                if (emoji.getVerticalAlignment() != DynamicDrawableSpan.ALIGN_BOTTOM || emoji.scale != 1f) return text;
                emojiHeight = Math.max(emojiHeight, emoji.size);
            }
        }
        Rect ink = new Rect();
        paint.getTextBounds(value, 0, value.length(), ink);
        final int ascent = Math.min(standard.ascent, ink.top - 2);
        final int descent = Math.max(standard.descent, ink.bottom + 2);
        final int bottom = Math.max(standard.bottom, descent);
        final int top = Math.min(Math.min(standard.top, ascent), bottom - emojiHeight);
        if (maxCompactHeight > 0 && bottom - top > maxCompactHeight) return text;
        compactLineHeight = bottom - top;
        SpannableString result = new SpannableString(text);
        result.setSpan(new TitleLine(ascent, descent, top, bottom), 0, result.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return result;
    }

    private static final class TitleLine implements LineHeightSpan {
        final int ascent, descent, top, bottom;
        TitleLine(int a, int d, int t, int b) { ascent = a; descent = d; top = t; bottom = b; }
        @Override public void chooseHeight(CharSequence s, int start, int end, int spanY, int y, Paint.FontMetricsInt fm) {
            fm.ascent = Math.max(fm.ascent, ascent);
            fm.descent = Math.min(fm.descent, descent);
            fm.top = Math.min(fm.ascent, top);
            fm.bottom = Math.max(fm.descent, bottom);
        }
    }
}
