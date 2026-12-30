package app.exteraless.math;

import android.os.SystemClock;
import android.text.TextUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import app.exteraless.chats.ChatsConfig;
import app.exteraless.pillstack.ExchangeRates;
import app.heartgram.HeartGramPrefs;

/** Turns the settings into {@link InlineOptions} and feeds them cached exchange rates. */
public final class InlineResults {

    public static final int MEASURE_AUTO = 0;
    public static final int MEASURE_METRIC = 1;
    public static final int MEASURE_IMPERIAL = 2;

    private static final Set<String> IMPERIAL_REGIONS = new HashSet<>(Arrays.asList("US", "LR", "MM"));
    private static final Set<String> CYRILLIC_LANGUAGES = new HashSet<>(Arrays.asList("ru", "uk", "be"));
    private static final long RETRY_MS = 30_000;

    private static long requestedAt;
    private static boolean requesting;

    private InlineResults() {
    }

    private static String rateCode(String code) {
        return "GRAM".equals(code) ? "TON" : code;
    }

    private static final class CachedRates implements InlineOptions.Rates {
        private final Runnable onUpdated;

        private final int account;

        CachedRates(Runnable onUpdated, int account) {
            this.account = account;
            this.onUpdated = onUpdated;
        }

        @Override
        public boolean supports(String code) {
            return "XTR".equals(code) || ExchangeRates.isSupportedCurrency(rateCode(code));
        }

        @Override
        public Double rate(String from, String to) {
            Double fromUsd = usdPrice(from);
            Double toUsd = usdPrice(to);
            return fromUsd == null || toUsd == null || toUsd == 0 ? null : fromUsd / toUsd;
        }

        private Double usdPrice(String code) {
            if ("XTR".equals(code)) {
                double rate = MessagesController.getInstance(account).config.starsUsdSellRate1000.get();
                return rate > 0 ? rate / 100000d : null;
            }
            if (onUpdated != null) requestRates(onUpdated);
            ExchangeRates.State state = ExchangeRates.getCached();
            BigDecimal price = state == null ? null : state.getUsdRate(rateCode(code));
            return price == null ? null : price.doubleValue();
        }
    }

    private static void requestRates(Runnable onUpdated) {
        long now = SystemClock.elapsedRealtime();
        if (requesting || (requestedAt != 0 && now - requestedAt < RETRY_MS)) {
            return;
        }
        requesting = true;
        requestedAt = now;
        ExchangeRates.fetch(state -> {
            requesting = false;
            if (onUpdated != null) {
                onUpdated.run();
            }
        });
    }

    /** True until the first rates have arrived, a bot lookup would race them. */
    static boolean ratesPending() {
        return requesting && ExchangeRates.getCached() == null;
    }

    public static boolean isImperial() {
        int system = ChatsConfig.inlineMathMeasureSystem.Int();
        if (system == MEASURE_AUTO) {
            Locale locale = LocaleController.getInstance().getSystemDefaultLocale();
            return locale != null && IMPERIAL_REGIONS.contains(locale.getCountry());
        }
        return system == MEASURE_IMPERIAL;
    }

    public static String localCurrency(int account) {
        ChatsConfig.ensureLoaded();
        String selected = ChatsConfig.inlineMathTargetCurrency.String();
        if (!TextUtils.isEmpty(selected) && ExchangeRates.isSupportedCurrency(rateCode(selected))) {
            return selected;
        }
        return ExchangeRates.accountCurrency(account);
    }

    private static boolean cyrillicLabels() {
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        return locale != null && CYRILLIC_LANGUAGES.contains(locale.getLanguage());
    }

    public static InlineOptions options(char decimalSeparator, Runnable onRatesUpdated) {
        return options(decimalSeparator, onRatesUpdated, false);
    }

    /** {@code everything} ignores the feature switches, the settings screen uses it for its examples. */
    public static InlineOptions options(char decimalSeparator, Runnable onRatesUpdated, boolean everything) {
        return options(decimalSeparator, onRatesUpdated, everything, UserConfig.selectedAccount);
    }

    private static final String HIGHLIGHT_TYPES = "inline_highlight_types";
    public static final int CURRENCIES = 1, UNITS = 2, TIME_ZONES = 4, DISCOUNTS = 8;
    private static final int ALL = CURRENCIES | UNITS | TIME_ZONES | DISCOUNTS;

    private static int composerTypes() {
        ChatsConfig.ensureLoaded();
        return (ChatsConfig.inlineMathCurrency.Bool() ? CURRENCIES : 0)
                | (ChatsConfig.inlineMathUnits.Bool() ? UNITS : 0)
                | (ChatsConfig.inlineMathTimeZones.Bool() ? TIME_ZONES : 0)
                | (ChatsConfig.inlineMathCalculator.Bool() ? DISCOUNTS : 0);
    }

    public static int highlightTypes() {
        int saved = HeartGramPrefs.prefs().getInt(HIGHLIGHT_TYPES, -1);
        return saved < 0 ? composerTypes() : saved & ALL;
    }

    public static void setHighlightTypes(int types) {
        HeartGramPrefs.prefs().edit().putInt(HIGHLIGHT_TYPES, types & ALL).apply();
    }

    // Older versions shared the four switches. Snapshot them before the first composer change.
    public static void preserveHighlightTypes() {
        if (!HeartGramPrefs.prefs().contains(HIGHLIGHT_TYPES)) setHighlightTypes(composerTypes());
    }

    public static InlineOptions messageOptions(char decimalSeparator, int account) {
        ChatsConfig.ensureLoaded();
        int types = highlightTypes();
        InlineOptions options = options(decimalSeparator, null, types, account);
        options.highlightCurrencies = (types & CURRENCIES) != 0;
        // Validate ISO codes for discounts without fetching rates or marking the price.
        if (!options.highlightCurrencies && options.arithmetic) options.rates = new CachedRates(null, account);
        return options;
    }

    public static InlineOptions options(char decimalSeparator, Runnable onRatesUpdated, boolean everything, int account) {
        ChatsConfig.ensureLoaded();
        return options(decimalSeparator, onRatesUpdated, everything ? ALL : composerTypes(), account);
    }

    private static InlineOptions options(char decimalSeparator, Runnable onRatesUpdated, int types, int account) {
        InlineOptions options = new InlineOptions();
        int format = ChatsConfig.inlineMathNumberFormat.Int();
        options.fixedSeparator = format == 1 || format == 2;
        options.decimalSeparator = format == 1 ? ',' : format == 2 ? '.' : decimalSeparator;
        options.arithmetic = (types & DISCOUNTS) != 0;
        options.units = (types & UNITS) != 0;
        options.degrees = ChatsConfig.inlineMathDegrees.Bool();
        options.grouping = ChatsConfig.inlineMathGrouping.Bool();
        options.imperial = isImperial();
        options.cyrillicLabels = cyrillicLabels();
        if ((types & CURRENCIES) != 0) {
            options.rates = new CachedRates(onRatesUpdated, account);
            options.localCurrency = localCurrency(account);
            options.rubTarget = ChatsConfig.inlineMathRubTarget.String();
        }
        if ((types & TIME_ZONES) != 0) {
            options.localZone = ZoneId.systemDefault();
        }
        return options;
    }
}
