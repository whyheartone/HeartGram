package app.heartgram.chat;

import android.text.Spannable;
import android.text.style.ClickableSpan;
import android.text.style.ReplacementSpan;
import android.view.View;
import android.widget.Toast;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import app.exteraless.pillstack.ExchangeRates;
import app.heartgram.HeartGramPrefs;
import static app.heartgram.HeartGramLabels.tr;

public final class InlineValue extends ClickableSpan {
    private static final String AMOUNT = "[-+−]?(?:\\d{1,3}(?:,\\d{3}){1,3}\\.\\d{1,8}|\\d{1,12}(?:[ \\u00a0\\u202f]\\d{3}){0,3}(?:[.,]\\d{1,8})?)";
    private static final Pattern VALUE = Pattern.compile(
        "(?<![\\p{L}\\d_./,:])(?:([01]?\\d|2[0-3]):([0-5]\\d)\\h?(UTC|GMT|MSK|МСК)(?:([+-])([0-9]|1[0-4]))?(?![+-])"
        + "|([$€₽£])\\h?(" + AMOUNT + ")(?![.,]\\d)|(" + AMOUNT + ")\\h?([$€₽£]|USD|EUR|RUB|GBP|KZT|TRY|UAH|PLN|AED|CNY|JPY|BYN|ILS|CZK|INR|BTC|ETH|TON|руб|км|km|mi|миль|мили|кг|kg|lbs?|см|cm|in|°[CFС]))(?![\\p{L}\\d_])",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private final String raw;
    private InlineValue(String raw) { this.raw = raw; }

    public static boolean mark(Spannable text) {
        for (InlineValue old : text.getSpans(0, text.length(), InlineValue.class)) text.removeSpan(old);
        if (!HeartGramPrefs.prefs().getBoolean("inline_highlights", true)) return false;
        int count = 0;
        Matcher matcher = VALUE.matcher(text);
        while (count < 32 && matcher.find()) {
            int a = matcher.start(), b = matcher.end();
            if (text.getSpans(a,b,ClickableSpan.class).length != 0 || text.getSpans(a,b,ReplacementSpan.class).length != 0
                    || text.getSpans(a,b,org.telegram.ui.Components.URLSpanMono.class).length != 0) continue;
            text.setSpan(new InlineValue(matcher.group()), a,b, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            count++;
        }
        return count != 0;
    }

    private void show(View view, String result) {
        if (!view.isAttachedToWindow()) return;
        if (!(view instanceof org.telegram.ui.Cells.ChatMessageCell cell)) {
            Toast.makeText(view.getContext(), raw + " ≈ " + result, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!(view.getRootView() instanceof android.view.ViewGroup root)) return;
        int pad = org.telegram.messenger.AndroidUtilities.dp(12);
        android.widget.TextView tip = new android.widget.TextView(view.getContext());
        tip.setText(result);
        tip.setTextColor(android.graphics.Color.WHITE);
        tip.setTextSize(15);
        tip.setPadding(pad, pad/2, pad, pad/2);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xF0222222);
        bg.setCornerRadius(pad);
        tip.setBackground(bg);
        tip.measure(View.MeasureSpec.makeMeasureSpec(Math.max(0,root.getWidth()-2*pad), View.MeasureSpec.AT_MOST), 0);
        int[] pos = new int[2];
        view.getLocationInWindow(pos);
        int width = tip.getMeasuredWidth(), height = tip.getMeasuredHeight();
        int x = Math.max(pad, Math.min(root.getWidth()-width-pad, pos[0]+(int)cell.getLastTouchX()-width/2));
        int y = pos[1]+(int)cell.getLastTouchY()-height-pad*2;
        if (y < 3*pad) y += height + pad*4;
        tip.layout(x,y,x+width,y+height);
        root.getOverlay().add(tip);
        root.postDelayed(() -> root.getOverlay().remove(tip), 2400);
    }

    @Override public void onClick(View view) {
        if (!HeartGramPrefs.prefs().getBoolean("inline_highlights", true)) return;
        Matcher m = VALUE.matcher(raw);
        if (!m.matches()) return;
        if (m.group(1) != null) {
            String zone = m.group(3).toUpperCase(Locale.ROOT);
            int offset = zone.equals("MSK") || zone.equals("МСК") ? 3 : 0;
            if (m.group(4) != null) offset += Integer.parseInt(m.group(4) + m.group(5));
            Calendar clock = Calendar.getInstance(new java.util.SimpleTimeZone(offset * 3600000, "source"));
            int day = clock.get(Calendar.DAY_OF_YEAR);
            clock.set(Calendar.HOUR_OF_DAY, Integer.parseInt(m.group(1)));
            clock.set(Calendar.MINUTE, Integer.parseInt(m.group(2)));
            clock.getTimeInMillis();
            clock.setTimeZone(TimeZone.getDefault());
            int delta = clock.get(Calendar.DAY_OF_YEAR) - day;
            show(view, String.format(Locale.getDefault(), "%tR %tz", clock, clock)
                    + (delta == 0 ? "" : delta == 1 || delta < -1 ? " (+1)" : " (−1)"));
            return;
        }
        String unit = (m.group(6) == null ? m.group(9) : m.group(6)).toUpperCase(Locale.ROOT);
        String number = (m.group(7) == null ? m.group(8) : m.group(7))
                .replaceAll("\\h","").replace('−','-');
        BigDecimal amount = new BigDecimal(number.contains(".") ? number.replace(",","") : number.replace(',', '.'));
        double n = amount.doubleValue();
        NumberFormat fmt = NumberFormat.getNumberInstance();
        fmt.setMaximumFractionDigits(3);
        String result = switch (unit) {
            case "КМ","KM" -> fmt.format(n / 1.609344) + " mi";
            case "MI","МИЛЬ","МИЛИ" -> fmt.format(n * 1.609344) + " km";
            case "КГ","KG" -> fmt.format(n / .45359237) + " lb";
            case "LB","LBS" -> fmt.format(n * .45359237) + " kg";
            case "CM","СМ" -> fmt.format(n / 2.54) + " in";
            case "IN" -> fmt.format(n * 2.54) + " cm";
            case "°C","°С" -> fmt.format(n * 1.8 + 32) + " °F";
            case "°F" -> fmt.format((n - 32) / 1.8) + " °C";
            default -> null;
        };
        if (result != null) { show(view,result); return; }
        String base = switch (unit) {
            case "$" -> "USD";
            case "₽","РУБ" -> "RUB";
            case "£" -> "GBP";
            case "€" -> "EUR";
            default -> unit;
        };
        String target = base.equals("RUB") ? "USD" : "RUB";
        Object message = view instanceof org.telegram.ui.Cells.ChatMessageCell cell ? cell.getMessageObject() : null;
        ExchangeRates.fetch(state -> {
            if (view instanceof org.telegram.ui.Cells.ChatMessageCell cell && cell.getMessageObject() != message) return;
            BigDecimal rate = state == null ? null : state.getRate(base, target);
            if (rate == null) {
                if (view.isAttachedToWindow()) Toast.makeText(view.getContext(), tr("Курс недоступен","Rate unavailable"), Toast.LENGTH_SHORT).show();
            } else show(view, fmt.format(amount.multiply(rate)) + " " + target);
        });
    }
}
