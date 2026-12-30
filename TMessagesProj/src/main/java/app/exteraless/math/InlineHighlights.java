package app.exteraless.math;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds isolated amounts in prose. Scanning never requests exchange rates. */
public final class InlineHighlights {
    private static final String AMOUNT = "[-+−]?(?:\\d{1,3}(?:,\\d{3}){1,3}\\.\\d{1,8}|\\d{1,12}(?:[ \\u00a0\\u202f]\\d{3}){0,3}(?:[.,]\\d{1,8})?)";
    private static final String SYMBOL = "S\\$|[$€₽£¥₸₴₺₹₪₩₾₼֏₫฿₱₦₿]";
    private static final Pattern VALUE = Pattern.compile(
            "(?<![\\p{L}\\d_./,:])(?:"
            + "((?:[01]?\\d|2[0-3])(?::[0-5]\\d)?(?:\\h?[ap]m)?)\\h?((?:UTC|GMT|MSK|МСК)(?:[+−-](?:1[0-4]|\\d)(?::[0-5]\\d)?)?|PST|PDT|MST|MDT|EST|EDT|CST|CDT|CET|CEST|EET|EEST|JST|IST|BST)(?![+−-]|:\\d)"
            + "|(" + SYMBOL + "|[A-Z]{3,4})\\h?(" + AMOUNT + ")(?![.,:]\\d)"
            + "|(" + AMOUNT + ")\\h?(" + SYMBOL + "|[℃℉]|°\\h?[CFСФ]|[\\p{L}]{1,18}(?:²|/[\\p{L}]{1,3})?))"
            + "(?![\\p{L}\\d_])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern ISO = Pattern.compile("[A-Z]{3}");
    private static final String PERCENT = "(?:[-−–]\\h*|(?:скидка|discount)\\h*[:−–-]?\\h*)(\\d{1,2}(?:[.,]\\d{1,2})?|100)\\h*%";
    private static final Pattern AFTER = Pattern.compile("[\\h,·:(|]*(?:\\r?\\n\\h*)?(" + PERCENT + ")", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern BEFORE = Pattern.compile("(?<![\\p{L}\\d.,])(" + PERCENT + ")\\h*(?:от|на|off|from|of)\\h*$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern ALREADY = Pattern.compile("(?:со скидкой|после скидки|с учётом скидки|с учетом скидки|новая цена|уже со скидкой|итого|вместо|экономия|after discount|discounted|save)[:\\h]*$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    public record Hit(int start, int end, String raw, String currency, double amount, String converted, String detail) {
        Hit(int start, int end, String raw, String currency, double amount, String converted) {
            this(start, end, raw, currency, amount, converted, raw);
        }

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
        return findLazy(text, () -> options);
    }

    /** A phone number, date or counter should not require looking up currency, region or zone. */
    public static List<Hit> findLazy(CharSequence text, Supplier<InlineOptions> optionsFactory) {
        if (text == null || text.length() < 2) return Collections.emptyList();
        ArrayList<Hit> hits = null;
        InlineOptions options = null;
        // Matcher groups only need characters. Do not copy spans for every matched amount.
        String input = text.toString();
        boolean discounts = input.indexOf('%') >= 0;
        Matcher m = VALUE.matcher(input);
        int retry = -1;
        while (retry < 0 ? m.find() : m.find(retry)) {
            retry = -1;
            if (options == null) options = optionsFactory.get();
            Hit hit = match(m, options);
            Hit discount = discounts && options.arithmetic && m.start(1) < 0 && (hit == null || hit.currency != null)
                    ? discount(input, m, options) : null;
            if (hit == null && discount == null) {
                // In "pay 138 SGD", "pay" is prose, not a currency prefix.
                retry = m.start(4);
                continue;
            }
            if (hits == null) hits = new ArrayList<>();
            if (discount != null && discount.start < m.start()) hits.add(discount);
            if (hit != null && hits.size() < 32) hits.add(hit);
            if (discount != null && discount.start >= m.end() && hits.size() < 32) hits.add(discount);
            if (hits.size() == 32) break;
        }
        return hits == null ? Collections.emptyList() : hits;
    }

    private static Hit discount(String input, Matcher price, InlineOptions options) {
        boolean prefix = price.start(3) >= 0;
        String unit = price.group(prefix ? 3 : 6);
        String code = currency(unit);
        if (code == null || (ISO.matcher(unit).matches() && (options.rates == null || !options.rates.supports(code)))) return null;
        int left = Math.max(0, price.start() - 40);
        Matcher tag = AFTER.matcher(input).region(price.end(), Math.min(input.length(), price.end() + 40));
        if (!tag.lookingAt()) {
            tag = BEFORE.matcher(input).region(left, price.start());
            if (!tag.find()) return null;
        }
        if (ALREADY.matcher(input).region(left, price.start()).find()) return null;
        String number = number(price.group(prefix ? 4 : 5));
        if (number == null || !Character.isDigit(number.charAt(0))) return null;
        var amount = new java.math.BigDecimal(number);
        var percent = new java.math.BigDecimal(tag.group(2).replace(',', '.'));
        if (amount.signum() <= 0 || percent.signum() <= 0) return null;
        int digits = InlineCurrencies.fractionDigits(code);
        if (digits < 0) return null;
        var saving = amount.multiply(percent).movePointLeft(2).setScale(digits, java.math.RoundingMode.HALF_UP);
        if (saving.signum() == 0) return null;
        char separator = displaySeparator(price.group(), options);
        String payable = MathExpression.formatMoney(amount.subtract(saving).doubleValue(), digits, separator, options.grouping);
        String saved = MathExpression.formatMoney(saving.doubleValue(), digits, separator, options.grouping);
        if (saved == null || payable == null) return null;
        String label = " " + InlineCurrencies.label(code);
        return new Hit(tag.start(1), tag.end(1), tag.group(1), null, 0, payable + label,
                "−" + saved + label + " · " + tag.group(2) + "%");
    }

    private static String currency(String unit) {
        return unit.equalsIgnoreCase("S$") ? "SGD" : unit.length() == 1
                ? InlineCurrencies.symbol(unit.charAt(0)) : InlineCurrencies.word(unit);
    }

    private static String number(String raw) {
        String number = raw.replace(" ", "").replace("\u00a0", "").replace("\u202f", "").replace('−', '-');
        int comma = number.indexOf(',');
        int sign = number.startsWith("-") || number.startsWith("+") ? 1 : 0;
        if (comma >= 0 && MathExpression.ambiguousComma(number, sign, comma, number.length())) return null;
        return number.contains(".") ? number.replace(",", "") : number.replace(',', '.');
    }

    private static Hit dataRate(Matcher m, String unit, InlineOptions options) {
        double factor;
        String label;
        switch (unit) {
            case "Mbps", "mbps", "Mbit/s", "Мбит/с", "мбит/с" -> {
                factor = 0.125;
                label = options.cyrillicLabels ? "МБ/с" : "MB/s";
            }
            case "Gbps", "gbps", "Gbit/s", "Гбит/с", "гбит/с" -> {
                factor = 125;
                label = options.cyrillicLabels ? "МБ/с" : "MB/s";
            }
            case "MB/s", "MBps", "МБ/с" -> {
                factor = 8;
                label = options.cyrillicLabels ? "Мбит/с" : "Mbps";
            }
            default -> { return null; }
        }
        String raw = number(m.group(5));
        if (raw == null) return null;
        String result = MathExpression.formatMeasure(Double.parseDouble(raw) * factor,
                displaySeparator(m.group(), options), options.grouping);
        return result == null ? null : new Hit(m.start(), m.end(), m.group(), null, 0, result + " " + label);
    }

    private static Hit match(Matcher m, InlineOptions options) {
        if (m.start(1) >= 0) {
            if (options.localZone == null) return null;
            String clock = m.group(1).replace(" ", "").replace("\u00a0", "").replace("\u202f", "");
            String zone = switch (m.group(2).toUpperCase(java.util.Locale.ROOT)) {
                case "PST" -> "UTC-8";
                case "PDT", "MST" -> "UTC-7";
                case "MDT", "CST" -> "UTC-6";
                case "CDT", "EST" -> "UTC-5";
                case "EDT" -> "UTC-4";
                case "CET", "BST" -> "UTC+1";
                case "CEST", "EET" -> "UTC+2";
                case "EEST" -> "UTC+3";
                default -> m.group(2);
            };
            String time = clock + " " + zone;
            String result = InlineTime.valueAt(time, time.length(), options);
            return result == null ? null : new Hit(m.start(), m.end(), m.group(), null, 0, result);
        }
        boolean prefix = m.start(3) >= 0;
        String unit = m.group(prefix ? 3 : 6);
        String code = currency(unit);
        InlineUnits.Unit from = null, to = null;
        // An uppercase unit like MPH can also look like a three-letter currency.
        if (code != null && (options.rates == null || !options.rates.supports(code))) code = null;
        if (code != null) {
            if (!options.highlightCurrencies) return null;
            if (code.equals(InlineCurrencies.targetFor(code, options.localCurrency, options.rubTarget))) return null;
        } else {
            if (prefix || !options.units) return null;
            Hit speed = dataRate(m, unit, options);
            if (speed != null) return speed;
            int slash = unit.indexOf('/');
            if (slash > 0) from = InlineUnits.compound(unit.substring(0, slash), '/', unit.substring(slash + 1));
            else if (unit.startsWith("°")) from = InlineUnits.temperature(unit.charAt(unit.length() - 1));
            else if (unit.equals("℃") || unit.equals("℉")) from = InlineUnits.symbol(unit.charAt(0));
            else from = InlineUnits.word(unit);
            if (from == null || (to = InlineUnits.foreignTarget(from, options.imperial)) == null) return null;
        }
        String number = number(m.group(prefix ? 4 : 5));
        if (number == null) return null;
        double amount;
        try {
            amount = Double.parseDouble(number);
        } catch (NumberFormatException ignored) {
            return null;
        }
        String converted = null;
        if (to != null) {
            String result = MathExpression.formatMeasure(to.fromBase(from.toBase(amount)), displaySeparator(m.group(), options), options.grouping);
            if (result == null) return null;
            converted = result + " " + to.label(options.cyrillicLabels);
        }
        return new Hit(m.start(), m.end(), m.group(), code, amount, converted);
    }
}
