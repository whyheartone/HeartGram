"""Check the legacy settings transition and every message/composer combination."""
from test_hg4_visuals import JAVA, run_fixture


def test_highlight_categories_are_independent(tmp_path):
    math = JAVA / "app/exteraless/math"
    source = (math / "InlineResults.java").read_text(encoding="utf-8")
    methods = source[source.index("    private static final String HIGHLIGHT_TYPES"):]
    run_fixture(tmp_path, """
import java.time.ZoneId;
import app.exteraless.math.InlineOptions;
class Fixture {
    static class HeartGramPrefs {
        static int value = -1;
        static HeartGramPrefs prefs() { return new HeartGramPrefs(); }
        boolean contains(String k) { return value != -1; }
        int getInt(String k, int fallback) { return contains(k) ? value : fallback; }
        HeartGramPrefs edit() { return this; }
        HeartGramPrefs putInt(String k, int v) { value = v; return this; }
        void apply() {}
    }
    static class ChatsConfig {
        static int state;
        record Setting(int bit) {
            boolean Bool() { return (state & bit) != 0; }
            int Int() { return 0; }
            String String() { return ""; }
        }
        static Setting inlineMathCurrency = new Setting(1), inlineMathUnits = new Setting(2),
            inlineMathTimeZones = new Setting(4), inlineMathCalculator = new Setting(8),
            inlineMathGrouping = new Setting(0), inlineMathDegrees = new Setting(0),
            inlineMathNumberFormat = new Setting(0), inlineMathRubTarget = new Setting(0);
        static void ensureLoaded() {}
    }
    record CachedRates(Runnable callback, int account) implements InlineOptions.Rates {
        public boolean supports(String code) { return true; }
        public Double rate(String from, String to) { throw new AssertionError(); }
    }
    static boolean isImperial() { return false; }
    static boolean cyrillicLabels() { return false; }
    static String localCurrency(int account) { return "RUB"; }
    static int flags(InlineOptions o) {
        return (o.highlightCurrencies && o.rates != null ? 1 : 0) | (o.units ? 2 : 0)
                | (o.localZone != null ? 4 : 0) | (o.arithmetic ? 8 : 0);
    }
    public static void main(String[] args) {
        ChatsConfig.state = 5;
        assert highlightTypes() == 5;
        preserveHighlightTypes();
        ChatsConfig.state = 15;
        assert highlightTypes() == 5;
        for (int message = 0; message < 16; message++) {
            setHighlightTypes(message);
            for (int composer = 0; composer < 16; composer++) {
                ChatsConfig.state = composer;
                preserveHighlightTypes();
                assert flags(messageOptions('.', 0)) == message;
                assert flags(options('.', null, false, 0)) == composer;
            }
        }
    }
""" + methods, math / "InlineOptions.java")
