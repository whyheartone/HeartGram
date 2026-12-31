package app.heartgram.chat;

import app.heartgram.performance.Perf;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.ReplacementSpan;
import android.view.View;
import android.widget.Toast;

import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Locale;

import app.exteraless.math.InlineHighlights;
import app.exteraless.math.InlineOptions;
import app.exteraless.math.InlineResults;
import app.exteraless.pillstack.ExchangeRates;
import app.heartgram.settings.HeartGramOption;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.Utilities;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Components.TextStyleSpan;
import org.telegram.ui.Components.URLSpanMono;

import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.AndroidUtilities.dp;

public final class InlineValue extends ClickableSpan {
    private static volatile int revision;
    private record Decimal(Locale locale, char separator) {}
    private static volatile Decimal cachedDecimal;
    private final InlineHighlights.Hit hit;
    private final int account;

    private InlineValue(InlineHighlights.Hit hit, int account) {
        this.hit = hit;
        this.account = account;
    }

    public static void settingsChanged() { revision++; }
    public static int revision() { return revision; }

    private static InlineOptions options(int account) {
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        if (locale == null) locale = Locale.US;
        Decimal decimal = cachedDecimal;
        if (decimal == null || !decimal.locale().equals(locale)) {
            decimal = new Decimal(locale, DecimalFormatSymbols.getInstance(locale).getDecimalSeparator());
            cachedDecimal = decimal;
        }
        return InlineResults.messageOptions(decimal.separator(), account);
    }

    public static boolean enabled() {
        return HeartGramOption.INLINE_HIGHLIGHTS.checked();
    }

    public static boolean mark(Spannable text, int account) {
        boolean enabled = HeartGramOption.INLINE_HIGHLIGHTS.checked();
        if (!enabled && revision == 0) return false;
        for (InlineValue old : text.getSpans(0, text.length(), InlineValue.class)) text.removeSpan(old);
        if (!enabled) return false;
        int i = 0;
        while (i < text.length() && !Character.isDigit(text.charAt(i))) i++;
        if (i == text.length()) return false;
        try (var timing = Perf.INLINE_VALUES.start()) {
            return markValues(text, account);
        }
    }

    private static boolean markValues(Spannable text, int account) {
        boolean marked = false;
        for (InlineHighlights.Hit hit : InlineHighlights.findLazy(text, () -> options(account))) {
            int a = hit.start(), b = hit.end();
            if (text.getSpans(a, b, ClickableSpan.class).length > 0 || text.getSpans(a, b, ReplacementSpan.class).length > 0
                    || text.getSpans(a, b, URLSpanMono.class).length > 0) continue;
            boolean skip = false;
            for (TextStyleSpan style : text.getSpans(a, b, TextStyleSpan.class)) {
                if (style.isMono() || style.isSpoiler()) {
                    skip = true;
                    break;
                }
            }
            if (skip) continue;
            text.setSpan(new InlineValue(hit, account), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            marked = true;
        }
        return marked;
    }

    @Override public void updateDrawState(TextPaint ds) {
        // Leave the message's own foreground and underline intact.
    }

    public record Highlight(InlineValue span, RectF bounds) {
        private static final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public void draw(Canvas canvas, int color, float alpha) {
            paint.setColor(color);
            paint.setAlpha(Math.round(34 * alpha));
            canvas.drawRoundRect(bounds, dp(5), dp(5), paint);
        }
    }

    /** Work out the exact run bounds when text is laid out, never during scrolling. */
    public static Highlight[] layout(Layout layout) {
        if (!(layout.getText() instanceof Spanned text)) return null;
        InlineValue[] spans = text.getSpans(0, text.length(), InlineValue.class);
        if (spans.length == 0) return null;
        ArrayList<Highlight> result = new ArrayList<>(spans.length);
        for (InlineValue span : spans) {
            int start = text.getSpanStart(span), end = text.getSpanEnd(span);
            if (start < 0 || end <= start) continue;
            int first = layout.getLineForOffset(start), last = layout.getLineForOffset(end - 1);
            for (int line = first; line <= last; line++) {
                int a = Math.max(start, layout.getLineStart(line));
                int b = Math.min(end, layout.getLineVisibleEnd(line));
                if (a >= b) continue;
                float left = layout.getPrimaryHorizontal(a);
                float right = b == layout.getLineEnd(line) && line < layout.getLineCount() - 1
                        ? layout.getLineRight(line) : layout.getPrimaryHorizontal(b);
                float top = layout.getLineTop(line) - (line == 0 ? layout.getTopPadding() : 0);
                float bottom = layout.getLineBottom(line) - (line == layout.getLineCount() - 1 ? layout.getBottomPadding() : 0);
                result.add(new Highlight(span, new RectF(Math.min(left, right) - dp(2), top,
                        Math.max(left, right) + dp(2), bottom)));
            }
        }
        return result.toArray(new Highlight[0]);
    }

    public void convert(View view, Utilities.Callback<CharSequence> callback) {
        if (!HeartGramOption.INLINE_HIGHLIGHTS.checked()) return;
        MessageObject message = view instanceof ChatMessageCell cell ? cell.getMessageObject() : null;
        int version = revision;
        Runnable deliver = () -> {
            if (version != revision || !view.isAttachedToWindow()
                    || view instanceof ChatMessageCell cell && cell.getMessageObject() != message) return;
            String value = hit.result(options(account));
            if (value == null) {
                Toast.makeText(view.getContext(), tr("Курс недоступен", "Rate unavailable"), Toast.LENGTH_SHORT).show();
                return;
            }
            SpannableString tip = new SpannableString((hit.currency() == null ? "" : "≈ ") + value + "\n" + hit.detail());
            int second = tip.toString().indexOf('\n') + 1;
            tip.setSpan(new RelativeSizeSpan(.78f), second, tip.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            tip.setSpan(new ForegroundColorSpan(0xAAFFFFFF), second, tip.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            callback.run(tip);
        };
        if (hit.currency() == null) deliver.run();
        else ExchangeRates.fetch(state -> deliver.run());
    }

    @Override public void onClick(View view) {
        convert(view, result -> Toast.makeText(view.getContext(), result, Toast.LENGTH_SHORT).show());
    }
}
