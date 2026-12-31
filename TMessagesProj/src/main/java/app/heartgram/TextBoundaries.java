package app.heartgram;

import android.text.Editable;
import android.text.Spanned;
import android.text.style.ReplacementSpan;

import java.text.BreakIterator;
import java.util.Locale;

/** Telegram limits use UTF-16 offsets. Never extend the limit to finish an emoji. */
public final class TextBoundaries {
    private TextBoundaries() {}

    private static BreakIterator characters(CharSequence text) {
        BreakIterator iterator = BreakIterator.getCharacterInstance(Locale.ROOT);
        iterator.setText(text.toString());
        return iterator;
    }

    public static int firstEnd(String name) {
        if (name.isEmpty()) return 0;
        return characters(name).next();
    }

    public static int prefixEnd(CharSequence text, int limit) {
        if (limit <= 0) return 0;
        if (limit >= text.length()) return text.length();
        BreakIterator iterator = characters(text);
        int end = iterator.isBoundary(limit) ? limit : iterator.preceding(limit);
        if (text instanceof Spanned) {
            Spanned spans = (Spanned) text;
            // A custom emoji may replace several complete characters.
            while (end > 0) {
                int before = end;
                for (ReplacementSpan span : spans.getSpans(end, end, ReplacementSpan.class)) {
                    int start = spans.getSpanStart(span);
                    if (start >= 0 && start < end && spans.getSpanEnd(span) > end) {
                        end = iterator.isBoundary(start) ? start : iterator.preceding(start);
                    }
                }
                if (before == end) break;
            }
        }
        return Math.max(0, end);
    }

    public static void normalizeField(Editable text, int limit, boolean multiline) {
        if (!multiline) {
            for (int i = text.length() - 1; i >= 0; i--) {
                char c = text.charAt(i);
                if (c == '\n' || c == '\r') {
                    int start = c == '\n' && i > 0 && text.charAt(i - 1) == '\r' ? i - 1 : i;
                    text.replace(start, i + 1, " ");
                    i = start;
                }
            }
        }
        if (limit > 0 && text.length() > limit) {
            text.delete(prefixEnd(text, limit), text.length());
        }
    }

    // Animated labels normally compare UTF-16 units. Keep shaped clusters and spans in one layout.
    public static boolean needsWholeLabel(CharSequence text) {
        if (text instanceof Spanned) return true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 0x300) continue;
            int type = Character.getType(c);
            if (type == Character.SURROGATE || type == Character.NON_SPACING_MARK ||
                    type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK ||
                    c == '\u200D' || c == '\u200C') return true;
        }
        return false;
    }
}
