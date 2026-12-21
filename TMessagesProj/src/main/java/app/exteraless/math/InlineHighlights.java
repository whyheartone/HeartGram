package app.exteraless.math;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds isolated amounts in prose. Scanning never requests exchange rates. */
public final class InlineHighlights {
    private static final String AMOUNT = "[-+−]?(?:\\d{1,3}(?:,\\d{3}){1,3}\\.\\d{1,8}|\\d{1,12}(?:[ \\u00a0\\u202f]\\d{3}){0,3}(?:[.,]\\d{1,8})?)";
    private static final String SYMBOL = "S\\$|[$€₽£¥₸₴₺₹₪₩₾₼֏₫฿₱₦₿]";
    private static final Pattern VALUE = Pattern.compile(
            "(?<![\\p{L}\\d_./,:])(?:"
            + "((?:[01]?\\d|2[0-3]):[0-5]\\d)\\h?((?:UTC|GMT|MSK|МСК)(?:[+−-](?:1[0-4]|\\d)(?::[0-5]\\d)?)?|PST|PDT|EST|EDT|CST|CDT|CET|CEST|EET|EEST|JST|IST|BST)(?![+−-]|:\\d)"
            + "|(" + SYMBOL + "|[A-Z]{3,4})\\h?(" + AMOUNT + ")(?![.,:]\\d)"
            + "|(" + AMOUNT + ")\\h?(" + SYMBOL + "|[℃℉]|°[CFСФ]|[\\p{L}]{1,18}(?:²|/[\\p{L}]{1,3})?))"
            + "(?![\\p{L}\\d_])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    public record Hit(int start, int end, String raw, String currency, double amount, String converted) {
        /** Resolved on tap, using the same display currency and formatter as the composer. */
        public String result(InlineOptions options) {
            if (currency == null) return converted;
            String target = InlineCurrencies.targetFor(currency, options.localCurrency, options.rubTarget);
            if (options.rates == null || target == null || currency.equals(target)) return null;
            Double rate = options.rates.rate(currency, target);
            if (rate == null || !Double.isFinite(rate) || rate <= 0) return null;
            String value = MathExpression.formatMoney(amount * rate, InlineCurrencies.fractionDigits(target),
                    displaySeparator(raw, options), options.grouping);
            return value == null ? null : value + " " + InlineCurrencies.label(target);
        }
    }

    private InlineHighlights() {}

    private static char displaySeparator(String text, InlineOptions options) {
        if (options.fixedSeparator) return options.decimalSeparator;
        if (text.indexOf('.') >= 0) return '.';
        return text.indexOf(',') >= 0 ? ',' : options.decimalSeparator;
    }

    public static List<Hit> find(CharSequence text, InlineOptions options) {
        if (text == null || text.length() < 2) return Collections.emptyList();
        ArrayList<Hit> hits = null;
        Matcher m = VALUE.matcher(text);
        int start = 0;
        while (m.find(start)) {
            start = m.end();
            Hit hit = match(m, options);
            if (hit == null) {
                // In "pay 138 SGD", "pay" is prose, not a currency prefix.
                if (m.start(4) >= 0) start = m.start(4);
                continue;
            }
            if (hits == null) hits = new ArrayList<>();
            hits.add(hit);
            if (hits.size() == 32) break;
        }
        return hits == null ? Collections.emptyList() : hits;
    }

    private static Hit match(Matcher m, InlineOptions options) {
        if (m.start(1) >= 0) {
            if (options.localZone == null) return null;
            String time = m.group(1) + " " + m.group(2);
            String result = InlineTime.valueAt(time, time.length(), options);
            return result == null ? null : new Hit(m.start(), m.end(), m.group(), null, 0, result);
        }
        boolean prefix = m.start(3) >= 0;
        String unit = m.group(prefix ? 3 : 6);
        String code = unit.equalsIgnoreCase("S$") ? "SGD" : unit.length() == 1
                ? InlineCurrencies.symbol(unit.charAt(0)) : InlineCurrencies.word(unit);
        InlineUnits.Unit from = null, to = null;
        // An uppercase unit like MPH can also look like a three-letter currency.
        if (code != null && (options.rates == null || !options.rates.supports(code))) code = null;
        if (code != null) {
            if (code.equals(InlineCurrencies.targetFor(code, options.localCurrency, options.rubTarget))) return null;
        } else {
            if (prefix || !options.units) return null;
            int slash = unit.indexOf('/');
            if (slash > 0) from = InlineUnits.compound(unit.substring(0, slash), '/', unit.substring(slash + 1));
            else if (unit.startsWith("°")) from = InlineUnits.temperature(unit.charAt(1));
            else if (unit.equals("℃") || unit.equals("℉")) from = InlineUnits.symbol(unit.charAt(0));
            else from = InlineUnits.word(unit);
            if (from == null || (to = InlineUnits.foreignTarget(from, options.imperial)) == null) return null;
        }
        String number = m.group(prefix ? 4 : 5).replace(" ", "").replace("\u00a0", "").replace("\u202f", "").replace('−', '-');
        int comma = number.indexOf(',');
        int sign = number.startsWith("-") || number.startsWith("+") ? 1 : 0;
        if (comma >= 0 && MathExpression.ambiguousComma(number, sign, comma, number.length())) return null;
        double amount;
        try {
            amount = Double.parseDouble(number.contains(".") ? number.replace(",", "") : number.replace(',', '.'));
        } catch (NumberFormatException ignored) {
            return null;
        }
        String converted = null;
        if (to != null) {
            String result = MathExpression.formatMeasure(to.fromBase(from.toBase(amount)), displaySeparator(number, options), options.grouping);
            if (result == null) return null;
            converted = result + " " + to.label(options.cyrillicLabels);
        }
        return new Hit(m.start(), m.end(), m.group(), code, amount, converted);
    }
}
