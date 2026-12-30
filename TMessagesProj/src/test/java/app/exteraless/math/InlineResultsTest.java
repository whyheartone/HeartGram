package app.exteraless.math;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;

public class InlineResultsTest {

    private static final Map<String, Double> USD = new HashMap<>();

    static {
        USD.put("USD", 1d);
        USD.put("SGD", .75d);
        USD.put("BHD", 2.65d);
        USD.put("EUR", 1.1);
        USD.put("UAH", 0.025);
        USD.put("RUB", 0.0125);
        USD.put("GBP", 1.25);
        USD.put("GRAM", 5d);
        USD.put("XTR", 0.013);
    }

    private static InlineOptions options() {
        InlineOptions options = new InlineOptions();
        options.units = true;
        options.degrees = true;
        options.localCurrency = "UAH";
        options.localZone = ZoneId.of("Europe/Kiev");
        options.now = ZonedDateTime.of(2026, 11, 4, 12, 0, 0, 0, ZoneId.of("UTC"));
        options.rates = new InlineOptions.Rates() {
            @Override
            public boolean supports(String code) {
                return USD.containsKey(code);
            }

            @Override
            public Double rate(String from, String to) {
                return USD.get(from) / USD.get(to);
            }
        };
        return options;
    }

    private static String run(String text, InlineOptions options) {
        MathExpression.Suggestion suggestion = MathExpression.suggestionAt(text, text.length(), options);
        return suggestion == null ? null : suggestion.value.replace(' ', ' ');
    }

    private static String run(String text) {
        return run(text, options());
    }

    private static String highlighted(String text, InlineOptions options) {
        var hits = InlineHighlights.find(text, options);
        assertEquals(text, 1, hits.size());
        var hit = hits.get(0);
        assertEquals(text.substring(hit.start(), hit.end()), hit.raw());
        String result = hit.result(options);
        return result == null ? null : result.replace('\u00a0', ' ');
    }

    @Test
    public void shortLocalTimesAndNetworkRates() {
        var o = options();
        o.localZone = ZoneId.of("Europe/Moscow");
        assertEquals("15:00", highlighted("в 4 pst", o));
        assertEquals("3:00 am (+1)", highlighted("4 PM PST", o));
        o.now = o.now.withMonth(7);
        assertEquals("15:00", highlighted("4 PST", o));
        assertEquals("14:00", highlighted("4 PDT", o));
        assertEquals("31.25 MB/s", highlighted("250 Мбит/с", o));
        assertEquals("250 Mbps", highlighted("31.25 MB/s", o));
        assertEquals("22.22 °C", highlighted("72 ° F", o));
        assertEquals(0, InlineHighlights.find("25 pst, 13pm pst, 23:99 GMT", o).size());
    }

    @Test
    public void highlightOnlyCurrencyOrOnlyDiscounts() {
        var o = options();
        String text = "100 USD (−20%), 4 PST, 72°F, 250 Mbps";
        o.units = false;
        o.localZone = null;
        o.arithmetic = false;
        var hits = InlineHighlights.find(text, o);
        assertEquals(1, hits.size());
        assertEquals("100 USD", hits.get(0).raw());
        o.highlightCurrencies = false;
        assertEquals(0, InlineHighlights.find(text, o).size());
        o.arithmetic = true;
        assertEquals("80 $", highlighted(text, o));
    }

    @Test
    public void explicitDiscountsStaySeparateFromCurrencyConversion() {
        var o = options();
        var hits = InlineHighlights.find("Цена 4 990 ₽ (−20%)", o);
        assertEquals(2, hits.size());
        assertEquals("4 990 ₽", hits.get(0).raw());
        assertEquals("−20%", hits.get(1).raw());
        assertEquals("3992 ₽", hits.get(1).result(o));
        assertEquals("−998 ₽ · 20%", hits.get(1).detail());
        o.rates = null;
        assertEquals("3992 ₽", highlighted("Скидка 20% от 4990 ₽", o));
        assertEquals("800 ₽", highlighted("Цена: 1000 ₽\nСкидка: 20%", o));
        assertEquals("8.75 $", highlighted("$10, discount 12.5%", o));
        assertEquals(0, InlineHighlights.find("Со скидкой 3992 ₽ (−20%), 20% кешбэк, скидка 20%", o).size());
        o.arithmetic = false;
        assertEquals(0, InlineHighlights.find("4990 ₽ −20%", o).size());
    }

    @Test
    public void optionsAreOnlyResolvedOnceForMessagesWithCandidates() {
        int[] reads = {0};
        java.util.function.Supplier<InlineOptions> factory = () -> {
            reads[0]++;
            return options();
        };
        assertEquals(0, InlineHighlights.findLazy("№1234, 17:20, 01.04.2026", factory).size());
        assertEquals(0, reads[0]);
        String text = "🙂 pay 138 SGD, 12 USD, 22:00 МСК";
        var hits = InlineHighlights.findLazy(new StringBuilder(text), factory);
        assertEquals(1, reads[0]);
        assertEquals(3, hits.size());
        for (var hit : hits) assertEquals(hit.raw(), text.substring(hit.start(), hit.end()));
        assertEquals("138 SGD", hits.get(0).raw());
        assertEquals(32, InlineHighlights.findLazy("12 USD, ".repeat(100), factory).size());
        assertEquals(2, reads[0]);
    }

    @Test
    public void highlightedPriceUsesSameTargetAsInput() {
        InlineOptions o = options();
        o.localCurrency = "RUB";
        o.grouping = true;
        String text = "🙂 Так 138 SGD поймёт или нет";
        assertEquals("138 SGD", InlineHighlights.find(text, o).get(0).raw());
        assertEquals("8 280 ₽", highlighted(text, o));
        assertEquals(run("138 SGD =", o), highlighted(text, o));
        assertEquals(run("138 SGD =", o), highlighted("SGD 138", o));
        assertEquals(run("138 SGD =", o), highlighted("S$138", o));
        assertEquals(run("138 SGD =", o), highlighted("pay 138 sgd", o));
        assertEquals(run("50 BHD =", o), highlighted("всего 50 BHD", o));
        o.localCurrency = "EUR";
        assertEquals(run("138 SGD =", o), highlighted(text, o));
        o.localCurrency = "SGD";
        assertEquals(0, InlineHighlights.find(text, o).size());
        assertNull(run("138 SGD =", o));
    }

    @Test
    public void botFallbackHonorsExplicitAndDefaultTargets() {
        assertEquals("100 RUB to USD", InlineCurrencies.botQuery("100 RUB", "RUB", "USD"));
        assertEquals("100₽ to USD", InlineCurrencies.botQuery("100₽", "RUB", "USD"));
        assertEquals("120 рублей to USD", InlineCurrencies.botQuery("120 рублей", "RUB", "USD"));
        assertEquals("100 RUB to USD", InlineCurrencies.botQuery("100 RUB to USD", "RUB", "USD"));
        assertEquals("138 SGD to RUB", InlineCurrencies.botQuery("138 SGD", "RUB", "USD"));
        assertEquals("138 SGD в EUR", InlineCurrencies.botQuery("138 SGD в EUR", "RUB", "USD"));
    }

    @Test
    public void formattingAndPunctuation() {
        InlineOptions o = options();
        o.localCurrency = "RUB";
        o.grouping = true;
        o.fixedSeparator = true;
        o.decimalSeparator = ',';
        assertEquals("74 073,6 ₽", highlighted("1\u202f234.56 SGD!", o));
        assertEquals("74 073,6 ₽", run("1234.56 SGD =", o));
        o.decimalSeparator = '.';
        assertEquals("74 073.6 ₽", highlighted("1 234,56 SGD!", o));
        assertEquals("74 073.6 ₽", run("1234,56 SGD =", o));
        assertEquals("74 073.6 ₽", highlighted("Price: 1,234.56 SGD.", o));
        assertEquals(3, InlineHighlights.find("138 SGD, 120 € и 100 ₽", o).size());
        assertEquals("1 $", highlighted("80 ₽", o));
        assertEquals(run("80 RUB =", o), highlighted("80 рублей", o));
        assertEquals("80 ₽", highlighted("$1", o));
        assertEquals("80 ₽", run("40 RUB + 40 RUB =", o));
        o.rubTarget = "";
        assertEquals(0, InlineHighlights.find("80 ₽", o).size());
        assertNull(InlineCurrencies.botQuery("80 ₽", "RUB", ""));
        assertEquals("138 SGD to RUB", InlineCurrencies.botQuery("138 SGD", "RUB", ""));
        o.rubTarget = "EUR";
        assertEquals("80 RUB to EUR", InlineCurrencies.botQuery("80 RUB", "RUB", "EUR"));
        assertEquals(run("80 RUB to EUR =", o), highlighted("80 ₽", o));
    }

    @Test
    public void skipAmbiguousThousandsInBothPlaces() {
        InlineOptions o = options();
        o.localCurrency = "RUB";
        assertNull(run("1,234 SGD =", o));
        assertEquals(0, InlineHighlights.find("1,234 SGD, -12,345 SGD, SGD 123,456", o).size());
        assertEquals(run("0,125 SGD =", o), highlighted("0,125 SGD", o));
        assertEquals(run("1234.56 SGD =", o), highlighted("1,234.56 SGD", o));
    }

    @Test
    public void unsupportedUnitDoesNotAbortMessageLayout() {
        InlineOptions o = options();
        for (boolean imperial : new boolean[]{true, false}) {
            o.imperial = imperial;
            for (String unit : new String[]{"мин", "часов", "дней", "ms", "sec", "weeks", "months", "years", "м/с", "knots", "kelvin"}) {
                assertEquals(unit, "138 SGD", InlineHighlights.find("12 " + unit + " и 138 SGD", o).get(0).raw());
            }
        }
    }

    @Test
    public void highlightOnlyMeasuresAndTimesThatNeedConversion() {
        InlineOptions o = options();
        o.localZone = ZoneId.of("Europe/Moscow");
        assertEquals("16.09 km", highlighted("ещё 10 миль, затем 15 км", o));
        assertEquals("22.22 °C", highlighted("72°F и 18°C", o));
        assertEquals("160.93 km/h", highlighted("100 MPH", o));
        assertEquals("01:00 (+1)", highlighted("Завтра в 22:00 UTC", o));
        assertEquals(0, InlineHighlights.find("22:00 МСК, 20 кг и 45 км/ч", o).size());
        o.imperial = true;
        assertEquals("6.21 mi", highlighted("10 km", o));
        assertEquals("62.14 mph", highlighted("100 км/ч", o));
    }

    @Test
    public void highlightBoundariesAndDisabledOptions() {
        InlineOptions o = options();
        assertEquals(0, InlineHighlights.find("3SGDollars, a100 USD, 22:83 UTC, 1.2.3 USD, 33 XXX", o).size());
        assertEquals(0, InlineHighlights.find("тут 100 гривен и 30 ₴", o).size());
        o.rates = null;
        o.localZone = null;
        o.units = false;
        assertEquals(0, InlineHighlights.find("100 USD, 60 миль, 72°F, 5:45 UTC", o).size());
    }

    @Test
    public void arithmetic() {
        assertEquals("50", run("(120 + 80) / 4 ="));
        assertEquals("20", run("√144 + 2^3 ="));
        assertEquals("40", run("max(12, 40, 7) ="));
        assertEquals("40", run("max(12; 40; 7) ="));
        assertEquals("0.5", run("sin(30) ="));
        assertEquals("0", run("cos(90) ="));
        assertEquals("30", run("asin(0.5) ="));
    }

    @Test
    public void radians() {
        InlineOptions options = options();
        options.degrees = false;
        assertEquals("1", run("sin(pi / 2) =", options));
    }

    @Test
    public void bases() {
        assertEquals("0xFF", run("hex(255) ="));
        assertEquals("0b101", run("bin(5) ="));
        assertEquals("255", run("dec(ff, 16) ="));
        assertEquals("255", run("dec(0xff) ="));
        assertEquals("256", run("0xff + 1 ="));
    }

    @Test
    public void percentAndShorthands() {
        assertEquals("1955", run("2300 - 15% ="));
        assertEquals("144", run("12% of 1200 ="));
        assertEquals("144", run("12% от 1200 ="));
        assertEquals("25000", run("300k / 12 ="));
        assertEquals("25000", run("300к / 12 ="));
        assertEquals("3000000", run("3 млн ="));
        assertEquals("2000000", run("2кк ="));
    }

    @Test
    public void grouping() {
        InlineOptions options = options();
        options.grouping = true;
        assertEquals("1 234 567", run("1234000 + 567 =", options));
        assertEquals("-1 234.5", run("0 - 1234.5 =", options));
    }

    @Test
    public void unitsWithTarget() {
        assertEquals("11.02 lb", run("5 kg to lb ="));
        assertEquals("11.02 lb", run("5 кг в фунтах ="));
        assertEquals("62.14 mph", run("100 km/h to mph ="));
        assertEquals("62.14 mph", run("100 км/ч в mph ="));
        assertEquals("212 °F", run("100 °C to °F ="));
    }

    @Test
    public void unitsImplicit() {
        assertEquals("22.22 °C", run("72°F ="));
        assertEquals("16.09 km", run("10 miles ="));
        assertEquals("16.09 km", run("10 миль ="));
        assertEquals("500 cm", run("5 m ="));
    }

    @Test
    public void imperialUser() {
        InlineOptions options = options();
        options.imperial = true;
        assertEquals("6.21 mi", run("10 km =", options));
    }

    @Test
    public void durations() {
        assertEquals("1 h 30 min", run("90 min ="));
        assertEquals("2 h 45 min", run("2 h + 45 min ="));
        InlineOptions options = options();
        options.cyrillicLabels = true;
        assertEquals("2 ч 45 мин", run("2 ч + 45 мин =", options));
        assertNull(run("5 min ="));
    }

    @Test
    public void unitErrors() {
        assertNull(run("5 kg + 3 km ="));
        assertNull(run("5 kg to km ="));
        assertNull(run("2 km + 3 ="));
        InlineOptions options = options();
        options.units = false;
        assertNull(run("5 kg to lb =", options));
    }

    @Test
    public void currencies() {
        assertEquals("4400 ₴", run("100€ ="));
        assertEquals("4400 ₴", run("€100 ="));
        assertEquals("110 $", run("100 euro to $ ="));
        assertEquals("110 $", run("100 евро в долларах ="));
        assertEquals("90.91 €", run("100 dollars to euros ="));
        assertEquals("62.5 $", run("5k ₽ to $ ="));
        assertEquals("10 GRAM", run("50$ to GRAM ="));
        assertEquals("125 $", run("100£ to $ ="));
        assertEquals("80 £", run("100 $ to pounds ="));
        assertEquals("150 $", run("100$ + 50$ to $ ="));
        assertEquals("85 $", run("100$ - 15% to $ ="));
        assertNull(run("100 грн ="));
    }

    @Test
    public void currenciesWithoutRates() {
        InlineOptions options = options();
        options.rates = null;
        assertNull(run("100€ =", options));
    }

    @Test
    public void currencyRatePending() {
        InlineOptions options = options();
        InlineOptions.Rates real = options.rates;
        options.rates = new InlineOptions.Rates() {
            @Override
            public boolean supports(String code) {
                return real.supports(code);
            }

            @Override
            public Double rate(String from, String to) {
                return null;
            }
        };
        assertNull(run("100€ =", options));
    }

    @Test
    public void times() {
        // 4 Nov 2026: Kyiv is UTC+2, Tokyo +9, New York -5
        assertEquals("20:00", run("18:00 utc ="));
        assertEquals("1:00 am (+1)", run("6pm est ="));
        assertEquals("19:00", run("12:00 in tokyo ="));
        assertEquals("19:00", run("12:00 в токио ="));
        assertEquals("07:00", run("now in new york ="));
        assertEquals("07:00", run("сейчас в нью-йорке ="));
        assertEquals("18:00", run("6pm ="));
        assertNull(run("18:00 ="));
        assertNull(run("12:00 in kyiv ="));
    }

    @Test
    public void textAround() {
        assertEquals("4", run("ну типа 2+2 ="));
        assertNull(run("просто текст ="));
        assertNull(run("01.02.2026 ="));
    }
}
