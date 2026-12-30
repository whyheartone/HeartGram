package org.telegram.ui.Components;

import android.graphics.Paint;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.LineHeightSpan;

/** Layout-only metrics for multiline media captions with inline custom emoji. */
public final class CaptionLineHeight implements LineHeightSpan {
    private final int ascent, descent, center, gap;

    private CaptionLineHeight(Paint paint) {
        float em = paint.getTextSize();
        ascent = Math.round(em * .94f);
        descent = Math.round(em * .25f);
        center = Math.round(em * .35f);
        gap = Math.round(em * .48f);
    }

    public static CharSequence apply(CharSequence text, Paint paint) {
        if (!(text instanceof Spanned spans) || text.length() == 0
                || android.text.TextUtils.indexOf(text, '\n') < 0
                || spans.nextSpanTransition(-1, text.length(), AnimatedEmojiSpan.class) == text.length()
                || spans.nextSpanTransition(-1, text.length(), LineHeightSpan.class) != text.length()) {
            return text;
        }
        SpannableString copy = new SpannableString(text);
        copy.setSpan(new CaptionLineHeight(paint), 0, copy.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return copy;
    }

    @Override
    public void chooseHeight(CharSequence text, int start, int end, int spanY, int lineY, Paint.FontMetricsInt fm) {
        if (end <= start || !(text instanceof Spanned spans)) return;
        if (end == start + 1 && text.charAt(start) == '\n' && start > 0
                && text.charAt(start - 1) == '\n' && end < text.length()
                && spans.nextSpanTransition(start, end + 1, AnimatedEmojiSpan.class) == end) {
            // Keep the separator, but account for the next icon's own vertical padding.
            fm.top = fm.ascent = -gap;
            fm.bottom = fm.descent = 0;
            return;
        }
        if (spans.nextSpanTransition(start - 1, end, AnimatedEmojiSpan.class) < end) {
            int side = 0;
            for (AnimatedEmojiSpan emoji : spans.getSpans(start, end, AnimatedEmojiSpan.class)) {
                side = Math.max(side, emoji.measuredSize);
            }
            if (side > 0) {
                // AnimatedEmojiSpan draws at the line midpoint. Center it on the text ink.
                int half = Math.max((side + 1) / 2, Math.max(-fm.ascent - center, fm.descent + center));
                fm.top = fm.ascent = -half - center;
                fm.bottom = fm.descent = half - center;
                return;
            }
        }
        // Keep native metrics for tall scripts, combining marks and embedded objects.
        if (-fm.ascent > ascent * 1.25f || fm.descent > descent * 1.5f) return;
        for (int i = start; i < end; i++) {
            char ch = text.charAt(i);
            if (ch >= 0x2000 && ch <= 0x206f) continue; // spaces, dashes and punctuation
            if (ch > 0x052f || (ch >= 0x0300 && ch <= 0x036f)) return;
        }
        fm.top = fm.ascent = Math.max(fm.ascent, -ascent);
        fm.bottom = fm.descent = Math.min(fm.descent, descent);
    }
}
