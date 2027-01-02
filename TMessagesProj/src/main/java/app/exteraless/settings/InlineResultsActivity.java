package app.exteraless.settings;

import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.animation.ValueAnimator;
import org.telegram.ui.Cells.CheckBoxCell;
import android.view.Gravity;
import android.widget.ImageView;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.text.Spanned;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.text.Collator;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Currency;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.function.IntConsumer;

import app.exteraless.chats.ChatsConfig;
import app.exteraless.math.InlineOptions;
import app.exteraless.math.InlineResults;
import app.exteraless.math.MathExpression;
import app.exteraless.pillstack.ExchangeRates;
import app.exteraless.settings.utils.SettingsRowMenu;
import app.heartgram.chat.InlineValue;
import app.heartgram.settings.HeartGramOption;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.helpers.SettingsHelper;

/** Settings and a live cheat sheet for the results shown after "=" in the message field. */
public class InlineResultsActivity extends BaseFragment implements org.telegram.ui.ActionBar.ActionBarLayout.SharedGlassBackTransition {
    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }


    private static final int ID_MASTER = 1;
    private static final int ID_CALCULATOR = 2;
    private static final int ID_CURRENCIES = 3;
    private static final int ID_UNITS = 4;
    private static final int ID_TIME_ZONES = 5;
    private static final int ID_GROUPING = 6;
    private static final int ID_ANGLE = 7;
    private static final int ID_TARGET_CURRENCY = 8;
    private static final int ID_MEASURE = 9;
    private static final int ID_BOT = 10;
    private static final int ID_HIGHLIGHTS = 11;
    private static final int ID_FORMAT = 12;
    private static final int ID_RUB_TARGET = 13;
    private static final int ID_MARK_CURRENCY = 14, ID_MARK_UNITS = 15, ID_MARK_TIME = 16, ID_MARK_DISCOUNTS = 17;
    private static final int ID_GROUP_BASE = 50;
    private ExampleGroup[] exampleGroups;
    private Disclosure typing, highlights;

    private final class Disclosure {
        private final CheckBoxCell[] rows = new CheckBoxCell[4];
        private float fraction;
        private boolean open;
        private ValueAnimator animator;

        void toggle() {
            if (animator != null) animator.cancel();
            open = !open;
            listView.adapter.update(false);
            animator = animateReveal(fraction, open, this::reveal);
        }

        void reveal(float value) {
            fraction = value;
            for (CheckBoxCell row : rows) {
                if (row == null) continue;
                row.setAlpha(value);
                row.setEnabled(value == 1f);
                row.setImportantForAccessibility(value == 1f ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                        : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                row.requestLayout();
            }
            if (!open && value == 0f && listView != null) listView.adapter.update(false);
        }

        UItem row(int id, CharSequence label, boolean checked) {
            int index = id - (this == typing ? ID_CALCULATOR : ID_MARK_CURRENCY);
            boolean existing = rows[index] != null;
            if (!existing) {
                CheckBoxCell cell = new CheckBoxCell(getContext(), CheckBoxCell.TYPE_CHECK_BOX_ROUND, 21, true, getResourceProvider()) {
                    @Override protected void onMeasure(int width, int height) {
                        super.onMeasure(width, height);
                        setMeasuredDimension(getMeasuredWidth(), Math.round(getMeasuredHeight() * fraction));
                    }
                };
                cell.getCheckBoxRound().setColor(Theme.key_switch2TrackChecked, Theme.key_radioBackground, Theme.key_checkboxCheck);
                cell.setBackground(Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), 2));
                rows[index] = cell;
                UItem action = UItem.asRoundCheckbox(id, label);
                cell.setOnClickListener(v -> onClick(action, v, -1, 0, 0));
                cell.setOnLongClickListener(v -> onLongClick(action, v, -1, 0, 0));
            }
            rows[index].setText(label, "", checked, index < 3, existing);
            UItem item = UItem.asCustom(rows[index], LayoutHelper.WRAP_CONTENT);
            item.id = id;
            return item;
        }
    }
    private boolean ratesPending, examplesDirty;
    private long shownRatesAt;

    private static final String[] KEYS = {null, "inlineMathResult", "inlineCalculator", "inlineCurrencyRates",
            "inlineUnitConversion", "inlineTimeZones", "inlineDigitGrouping", "inlineDegrees", "inlineTargetCurrency",
            "inlineMeasureSystem", "inlineCurrencyBot", "inline_highlights", "inlineNumberFormat", "inlineRubTarget"};

    public static String linkKey(int id) {
        return id > 0 && id < KEYS.length ? KEYS[id] : null;
    }

    public static String title(int id) {
        return switch (id) {
            case ID_MASTER -> getString(R.string.OEInlineShow);
            case ID_CALCULATOR -> getString(R.string.OEInlineCalculator);
            case ID_CURRENCIES -> getString(R.string.OEInlineCurrencies);
            case ID_UNITS -> getString(R.string.OEInlineUnits);
            case ID_TIME_ZONES -> getString(R.string.OEInlineTimeZones);
            case ID_GROUPING -> getString(R.string.OEInlineGrouping);
            case ID_ANGLE -> getString(R.string.OEInlineAngle);
            case ID_TARGET_CURRENCY -> getString(R.string.OEInlineTargetCurrency);
            case ID_MEASURE -> getString(R.string.OEInlineMeasure);
            case ID_BOT -> getString(R.string.OEChatsInlineMathCurrency);
            case ID_HIGHLIGHTS -> HeartGramOption.INLINE_HIGHLIGHTS.title();
            case ID_RUB_TARGET -> tr("Переводить рубли в", "Convert rubles to");
            case ID_FORMAT -> tr("Формат чисел", "Number format");
            default -> null;
        };
    }

    private static final String[][] EXAMPLES = {
            {"(120 + 80) / 4 =", "√144 + 2^3 =", "max(12, 40, 7) =", "sin(30) =", "hex(255) =", "dec(ff, 16) =", "0xff + 1 ="},
            {"2300 - 15% =", "12% of 1200 =", "300k / 12 ="},
            {"138 SGD =", "100€ =", "500 stars =", "100 dollars to euros =", "5k ₽ to $ ="},
            {"72°F =", "10 miles =", "5 kg to lb =", "100 km/h to mph =", "90 min =", "2 h + 45 min ="},
            {"6pm est =", "12:00 in tokyo =", "now in new york ="},
    };
    private static final String[][] EXAMPLES_CYRILLIC = {
            {"(120 + 80) / 4 =", "√144 + 2^3 =", "max(12, 40, 7) =", "sin(30) =", "hex(255) =", "dec(ff, 16) =", "0xff + 1 ="},
            {"2300 - 15% =", "12% от 1200 =", "300к / 12 ="},
            {"138 SGD =", "100€ =", "500 звёзд =", "100 долларов в евро =", "5к ₽ в $ ="},
            {"72°F =", "10 миль =", "5 кг в фунтах =", "100 км/ч в mph =", "90 мин =", "2 ч + 45 мин ="},
            {"18:00 utc =", "12:00 в токио =", "сейчас в нью-йорке ="},
    };
    private static final int[] GROUP_TITLES = {
            R.string.OEInlineDocArithmetic,
            R.string.OEInlineDocPercent,
            R.string.OEInlineCurrencies,
            R.string.OEInlineUnits,
            R.string.OEInlineTimeZones,
    };

    private static final int[] ICONS = {R.drawable.msg_calculator, R.drawable.hg_percent,
            R.drawable.hg_currency, R.drawable.hg_ruler, R.drawable.msg_language};
    private final boolean[] expanded = new boolean[GROUP_TITLES.length];
    private UniversalRecyclerView listView;

    private static String description(int index) {
        return switch (index) {
            case 0 -> tr("Скобки, степени и системы счисления", "Brackets, powers and number bases");
            case 1 -> tr("Скидки, наценки, тысячи и миллионы", "Discounts, markups, thousands and millions");
            case 2 -> tr("Валюты, криптовалюты и звёзды", "Money, cryptocurrency and Stars");
            case 3 -> tr("Длина, вес, температура и скорость", "Length, weight, temperature and speed");
            default -> tr("Города, сокращения и смещения", "Cities, abbreviations and offsets");
        };
    }

    public void scrollToRow(String key, Runnable unknown) {
        int id = Arrays.asList(KEYS).indexOf(key);
        if (listView != null && id >= ID_CALCULATOR && id <= ID_TIME_ZONES && !typing.open) {
            if (typing.animator != null) typing.animator.cancel();
            typing.open = true;
            typing.reveal(1f);
            listView.adapter.update(false);
        }
        int position = id <= 0 || listView == null ? -1 : listView.findPositionByItemId(id);
        if (position < 0) {
            if (unknown != null) unknown.run();
            return;
        }
        listView.highlightRow(() -> {
            listView.layoutManager.scrollToPositionWithOffset(position, dp(60));
            return position;
        });
    }

    private boolean onLongClick(UItem item, View view, int position, float x, float y) {
        String key = item == null ? null : linkKey(item.id);
        if (key == null) return false;
        SettingsRowMenu.show(this, view, "https://" + getMessagesController().linkPrefix + "/"
                + SettingsHelper.linkPathFor("inlineResults") + "?r=" + key);
        return true;
    }

    @Override
    public View createView(Context context) {
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(getString(R.string.OEInlineTitle));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout contentView = new FrameLayout(context);
        contentView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        typing = new Disclosure();
        highlights = new Disclosure();
        exampleGroups = new ExampleGroup[GROUP_TITLES.length];
        examplesDirty = true;
        listView = new UniversalRecyclerView(this, this::fillItems, this::onClick, this::onLongClick);
        listView.setSettingsSections(true);
        listView.adapter.setApplyBackground(false);
        listView.setClipToPadding(false);
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        fragmentView = contentView;
        refreshRates();
        return fragmentView;
    }

    private void refreshRates() {
        if ((ChatsConfig.inlineMathCurrency.Bool() && ChatsConfig.inlineMathResult.Bool())
                || (HeartGramOption.INLINE_HIGHLIGHTS.checked() && (InlineResults.highlightTypes() & InlineResults.CURRENCIES) != 0)) {
            if (ratesPending) return;
            ratesPending = true;
            ExchangeRates.fetch(state -> {
                ratesPending = false;
                onRatesUpdated();
            });
        }
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    protected UniversalRecyclerView getListViewForSimpleGlass() {
        return listView;
    }

    private void onRatesUpdated() {
        // fetch also posts a callback for the very same cached rates.
        if (getParentActivity() != null && listView != null && ExchangeRates.updatedAt() != shownRatesAt) {
            examplesDirty = true;
            listView.adapter.update(true);
        }
    }

    private void update() {
        if (listView != null) {
            listView.adapter.update(true);
        }
    }

    private static UItem check(int id, ConfigItem item, int icon) {
        return UItem.asCheck(id, title(id), icon).accentIcon().setChecked(item.Bool());
    }

    private String[] choices(int id) {
        String auto = getString(R.string.OEInlineAuto);
        return switch (id) {
            case ID_FORMAT -> new String[]{auto, "1 234,56", "1 234.56"};
            case ID_ANGLE -> new String[]{getString(R.string.OEInlineAngleDegrees), getString(R.string.OEInlineAngleRadians)};
            case ID_MEASURE -> new String[]{auto, getString(R.string.OEInlineMeasureMetric), getString(R.string.OEInlineMeasureImperial)};
            default -> throw new IllegalArgumentException();
        };
    }

    private int selection(int id) {
        int value = switch (id) {
            case ID_ANGLE -> ChatsConfig.inlineMathDegrees.Bool() ? 0 : 1;
            case ID_MEASURE -> ChatsConfig.inlineMathMeasureSystem.Int();
            default -> ChatsConfig.inlineMathNumberFormat.Int();
        };
        return value >= 0 && value <= 2 ? value : 0;
    }

    private String currencyValue(String currency) {
        return ChatsConfig.inlineMathTargetCurrency.String().isEmpty()
                ? getString(R.string.OEInlineAuto) + " · " + currency : currency;
    }

    private String currencyInfo(String currency) {
        String info = tr("В режиме «Авто» валюта определяется по номеру телефона, затем по региону устройства.",
                "Auto uses the account phone number, then the device region.");
        if ("RUB".equals(currency)) {
            info += tr("\nДругие валюты переводятся в рубли.", "\nOther currencies convert to rubles.");
        }
        long updated = ExchangeRates.updatedAt();
        if (updated > 0) {
            info += tr("\nКурсы Coinbase обновлены ", "\nCoinbase rates updated ")
                    + LocaleController.getInstance().getFormatterDay().format(new Date(updated)) + ".";
        }
        return info;
    }

    private String[][] examples() {
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        String language = locale == null ? "" : locale.getLanguage();
        return language.equals("ru") || language.equals("uk") || language.equals("be") ? EXAMPLES_CYRILLIC : EXAMPLES;
    }

    private char decimalSeparator() {
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        return DecimalFormatSymbols.getInstance(locale == null ? Locale.US : locale).getDecimalSeparator();
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        ChatsConfig.ensureLoaded();
        int typingCount = (ChatsConfig.inlineMathCalculator.Bool() ? 1 : 0)
                + (ChatsConfig.inlineMathCurrency.Bool() ? 1 : 0)
                + (ChatsConfig.inlineMathUnits.Bool() ? 1 : 0)
                + (ChatsConfig.inlineMathTimeZones.Bool() ? 1 : 0);
        items.add(UItem.asExteraExpandableSwitch(ID_MASTER, tr("При наборе текста", "While typing"),
                typingCount + "/4", v -> toggle(ChatsConfig.inlineMathResult))
                .setChecked(ChatsConfig.inlineMathResult.Bool()).setCollapsed(!typing.open));
        if (typing.open || typing.fraction > 0) {
            items.add(typing.row(ID_CALCULATOR, title(ID_CALCULATOR), ChatsConfig.inlineMathCalculator.Bool()));
            items.add(typing.row(ID_CURRENCIES, title(ID_CURRENCIES), ChatsConfig.inlineMathCurrency.Bool()));
            items.add(typing.row(ID_UNITS, title(ID_UNITS), ChatsConfig.inlineMathUnits.Bool()));
            items.add(typing.row(ID_TIME_ZONES, title(ID_TIME_ZONES), ChatsConfig.inlineMathTimeZones.Bool()));
        }
        items.add(UItem.asShadow(getString(R.string.OEChatsInlineMathInfo)));
        int types = InlineResults.highlightTypes();
        items.add(UItem.asExteraExpandableSwitch(ID_HIGHLIGHTS, title(ID_HIGHLIGHTS),
                Integer.bitCount(types) + "/4", v -> {
                    boolean enabled = HeartGramOption.INLINE_HIGHLIGHTS.toggle();
                    highlightsChanged();
                    if (enabled) refreshRates();
                }).setChecked(HeartGramOption.INLINE_HIGHLIGHTS.checked()).setCollapsed(!highlights.open));
        if (highlights.open || highlights.fraction > 0) {
            items.add(highlights.row(ID_MARK_CURRENCY, title(ID_CURRENCIES), (types & InlineResults.CURRENCIES) != 0));
            items.add(highlights.row(ID_MARK_UNITS, title(ID_UNITS), (types & InlineResults.UNITS) != 0));
            items.add(highlights.row(ID_MARK_TIME, title(ID_TIME_ZONES), (types & InlineResults.TIME_ZONES) != 0));
            items.add(highlights.row(ID_MARK_DISCOUNTS, tr("Скидки", "Discounts"), (types & InlineResults.DISCOUNTS) != 0));
        }
        items.add(UItem.asShadow(HeartGramOption.INLINE_HIGHLIGHTS.description()));

        items.add(UItem.asHeader(getString(R.string.Settings)));
        items.add(check(ID_GROUPING, ChatsConfig.inlineMathGrouping, 0));
        items.add(choice(ID_FORMAT));
        items.add(choice(ID_ANGLE));
        String currency = InlineResults.localCurrency(currentAccount);
        items.add(UItem.asButton(ID_TARGET_CURRENCY, title(ID_TARGET_CURRENCY), currencyValue(currency)));
        if ("RUB".equals(currency)) {
            String target = ChatsConfig.inlineMathRubTarget.String();
            items.add(UItem.asButton(ID_RUB_TARGET, title(ID_RUB_TARGET), target.isEmpty() ? tr("Не переводить", "Off") : target));
        }
        items.add(choice(ID_MEASURE));
        shownRatesAt = ExchangeRates.updatedAt();
        items.add(UItem.asShadow(currencyInfo(currency)));

        items.add(UItem.asHeader(tr("Возможности", "Examples")));
        String[][] examples = examples();
        InlineOptions options = null;
        for (int group = 0; group < examples.length; group++) {
            if (exampleGroups[group] == null) exampleGroups[group] = new ExampleGroup(group);
            if (expanded[group] && examplesDirty) {
                if (options == null) options = InlineResults.options(decimalSeparator(), this::onRatesUpdated, true, currentAccount);
                exampleGroups[group].setExamples(exampleBlock(group, examples[group], options));
            }
            UItem row = UItem.asCustom(exampleGroups[group], LayoutHelper.WRAP_CONTENT);
            row.id = ID_GROUP_BASE + group;
            items.add(row);
        }
        examplesDirty = false;
        items.add(UItem.asShadow(getString(R.string.OEInlineTapToCopy)));
        items.add(check(ID_BOT, ChatsConfig.inlineMathCalcmula, 0));
        items.add(UItem.asShadow(tr("Если курс недоступен, выражение из поля ввода будет отправлено @calcmulabot. Подсветка сообщений работает без бота.",
                "If a rate is unavailable, the expression you typed will be sent to @calcmulabot. Highlights never use the bot.")));
    }

    private View exampleBlock(int group, String[] expressions, InlineOptions options) {
        LinearLayout block = new LinearLayout(getContext());
        block.setOrientation(LinearLayout.VERTICAL);
        block.setPaddingRelative(dp(16), dp(4), dp(16), dp(10));
        int muted = getThemedColor(Theme.key_windowBackgroundWhiteGrayText);
        for (int i = 0; i < expressions.length; i++) {
            if (group == 0 && (i == 2 || i == 4)) {
                TextView note = new TextView(getContext());
                note.setTypeface(AndroidUtilities.regular());
                note.setIncludeFontPadding(false);
                note.setTextColor(muted);
                note.setTextSize(13);
                note.setPadding(0, dp(6), 0, dp(6));
                note.setText(i == 2 ? tr("Аргументы функций разделяйте запятой с пробелом или точкой с запятой.",
                        "Separate function arguments with a comma and space or a semicolon.")
                        : tr("bin, oct и hex меняют систему счисления. dec переводит число в десятичную.",
                        "bin, oct and hex change the number base. dec converts back to decimal."));
                block.addView(note);
            }
            String expression = expressions[i];
            MathExpression.Suggestion result = MathExpression.suggestionAt(expression, expression.length(), options);
            String input = expression.substring(0, expression.length() - 1);
            SpannableString line = new SpannableString(expression + (result == null ? "" : " " + result.value));
            line.setSpan(new ForegroundColorSpan(muted), input.length(), line.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            TextView chip = new TextView(getContext());
            chip.setTypeface(AndroidUtilities.regular());
            chip.setIncludeFontPadding(false);
            chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 14);
            chip.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
            chip.setText(line);
            chip.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            chip.setMinHeight(dp(44));
            chip.setPaddingRelative(dp(12), dp(8), dp(12), dp(8));
            chip.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(12),
                    Theme.multAlpha(chip.getCurrentTextColor(), .06f), getThemedColor(Theme.key_listSelector)));
            chip.setOnClickListener(v -> {
                AndroidUtilities.addToClipboard(expression);
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            block.addView(chip, lp);
        }
        return block;
    }

    private UItem choice(int id) {
        return UItem.asButton(id, title(id), choices(id)[selection(id)]);
    }

    private void changed() {
        examplesDirty = true;
        highlightsChanged();
    }

    private void highlightsChanged() {
        InlineValue.settingsChanged();
        update();
    }

    private void toggle(ConfigItem item) {
        InlineResults.preserveHighlightTypes();
        item.setConfigBool(!item.Bool());
        // The examples always use all four categories. Only formatting affects their values.
        if (item == ChatsConfig.inlineMathGrouping) changed();
        else update();
        if (item.Bool() && (item == ChatsConfig.inlineMathResult || item == ChatsConfig.inlineMathCurrency)) refreshRates();
    }

    private void pick(View view, int id, IntConsumer onPick) {
        app.exteraless.appearance.GlassMenuHelper.showChoices(this, view, getBaseSimpleGlass().menuFactory,
                choices(id), selection(id), index -> {
            onPick.accept(index);
            changed();
        });
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        int category = switch (item.id) {
            case ID_MARK_CURRENCY -> InlineResults.CURRENCIES;
            case ID_MARK_UNITS -> InlineResults.UNITS;
            case ID_MARK_TIME -> InlineResults.TIME_ZONES;
            case ID_MARK_DISCOUNTS -> InlineResults.DISCOUNTS;
            default -> 0;
        };
        if (category != 0) {
            int types = InlineResults.highlightTypes() ^ category;
            InlineResults.setHighlightTypes(types);
            highlightsChanged();
            if (category == InlineResults.CURRENCIES && (types & category) != 0) refreshRates();
            return;
        }
        switch (item.id) {
            case ID_MASTER:
                typing.toggle();
                return;
            case ID_CALCULATOR:
                toggle(ChatsConfig.inlineMathCalculator);
                return;
            case ID_CURRENCIES:
                toggle(ChatsConfig.inlineMathCurrency);
                return;
            case ID_UNITS:
                toggle(ChatsConfig.inlineMathUnits);
                return;
            case ID_TIME_ZONES:
                toggle(ChatsConfig.inlineMathTimeZones);
                return;
            case ID_GROUPING:
                toggle(ChatsConfig.inlineMathGrouping);
                return;
            case ID_BOT:
                toggle(ChatsConfig.inlineMathCalcmula);
                return;
            case ID_HIGHLIGHTS:
                highlights.toggle();
                return;
            case ID_FORMAT:
                pick(view, item.id, which -> ChatsConfig.inlineMathNumberFormat.setConfigInt(which));
                return;
            case ID_ANGLE:
                pick(view, item.id, which -> ChatsConfig.inlineMathDegrees.setConfigBool(which == 0));
                return;
            case ID_MEASURE:
                pick(view, item.id, which -> ChatsConfig.inlineMathMeasureSystem.setConfigInt(which));
                return;
            case ID_TARGET_CURRENCY:
            case ID_RUB_TARGET:
                pickCurrency(item.id == ID_RUB_TARGET);
                return;
            default:
                break;
        }
    }

    private static ValueAnimator animateReveal(float fraction, boolean open, java.util.function.Consumer<Float> reveal) {
        float target = open ? 1f : 0f;
        if (!org.telegram.messenger.SharedConfig.animationsEnabled()
                || android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            reveal.accept(target);
            return null;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(fraction, target);
        animator.setDuration(Math.max(80, Math.round(220 * Math.abs(target - fraction))));
        animator.setInterpolator(CubicBezierInterpolator.DEFAULT);
        animator.addUpdateListener(a -> reveal.accept((float) a.getAnimatedValue()));
        animator.start();
        return animator;
    }

    /** One section row owns both the disclosure and the examples, including its rounded outline. */
    private final class ExampleGroup extends LinearLayout {
        private final int group;
        private final ImageView arrow;
        private final FrameLayout body;
        private ValueAnimator animator;
        private float fraction;

        ExampleGroup(int group) {
            super(InlineResultsActivity.this.getContext());
            this.group = group;
            setOrientation(VERTICAL);
            LinearLayout header = new LinearLayout(getContext());
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setMinimumHeight(dp(60));
            header.setPaddingRelative(dp(20), dp(10), dp(14), dp(10));
            header.setBackground(Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), 2));
            ImageView icon = new ImageView(getContext());
            icon.setImageResource(ICONS[group]);
            icon.setColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteGrayIcon));
            header.addView(icon, LayoutHelper.createLinear(24, 24));
            LinearLayout labels = new LinearLayout(getContext());
            labels.setOrientation(VERTICAL);
            labels.setPaddingRelative(dp(16), 0, dp(8), 0);
            labels.addView(label(getString(GROUP_TITLES[group]), 16, Theme.key_windowBackgroundWhiteBlackText));
            TextView subtitle = label(description(group), 13, Theme.key_windowBackgroundWhiteGrayText);
            subtitle.setPadding(0, dp(3), 0, 0);
            labels.addView(subtitle);
            header.addView(labels, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
            arrow = new ImageView(getContext());
            arrow.setImageResource(R.drawable.baseline_keyboard_arrow_down_24);
            arrow.setColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteGrayIcon));
            header.addView(arrow, LayoutHelper.createLinear(24, 24));
            addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            body = new FrameLayout(getContext()) {
                @Override public boolean onInterceptTouchEvent(android.view.MotionEvent event) {
                    return fraction < 1f || super.onInterceptTouchEvent(event);
                }

                @Override protected void onMeasure(int width, int height) {
                    super.onMeasure(width, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                    setMeasuredDimension(getMeasuredWidth(), Math.round(getMeasuredHeight() * fraction));
                }
            };
            addView(body, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            header.setOnClickListener(v -> toggle());
            reveal(expanded[group] ? 1f : 0f);
        }

        private TextView label(CharSequence text, int size, int key) {
            TextView label = new TextView(getContext());
            label.setTypeface(AndroidUtilities.regular());
            label.setIncludeFontPadding(false);
            label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, size);
            label.setTextColor(getThemedColor(key));
            label.setText(text);
            return label;
        }

        void setExamples(View content) {
            body.removeAllViews();
            body.addView(content, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }

        private void reveal(float value) {
            fraction = value;
            arrow.setRotation(180f * value);
            body.setImportantForAccessibility(value == 1f ? IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            body.setVisibility(value == 0f ? GONE : VISIBLE);
            body.setAlpha(value);
            body.requestLayout();
        }

        private void toggle() {
            if (animator != null) animator.cancel();
            expanded[group] = !expanded[group];
            if (expanded[group] && fraction == 0f) {
                InlineOptions options = InlineResults.options(decimalSeparator(), InlineResultsActivity.this::onRatesUpdated, true, currentAccount);
                setExamples(exampleBlock(group, examples()[group], options));
            }
            animator = animateReveal(fraction, expanded[group], this::reveal);
        }

        @Override protected void onDetachedFromWindow() {
            if (animator != null) {
                animator.cancel();
                animator = null;
                reveal(expanded[group] ? 1f : 0f);
            }
            super.onDetachedFromWindow();
        }
    }

    private void pickCurrency(boolean rubles) {
        if (getParentActivity() == null) return;
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        if (locale == null) locale = Locale.getDefault();
        ArrayList<String> codes = new ArrayList<>(ExchangeRates.currencyCodes());
        codes.remove("TON");
        codes.add("GRAM");
        HashMap<String, String> labels = new HashMap<>();
        for (String code : codes) {
            String name;
            try {
                name = Currency.getInstance(code).getDisplayName(locale);
            } catch (IllegalArgumentException ignored) {
                name = code;
            }
            labels.put(code, name);
        }
        Collator collator = Collator.getInstance(locale);
        codes.sort((a, b) -> collator.compare(labels.get(a), labels.get(b)));
        if (rubles) codes.remove("RUB");
        var setting = rubles ? ChatsConfig.inlineMathRubTarget : ChatsConfig.inlineMathTargetCurrency;
        String selected = setting.String();
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        UniversalRecyclerView choices = new UniversalRecyclerView(getContext(), currentAccount, classGuid, true,
                (items, adapter) -> {
                    items.add(UItem.asRadio(0, rubles ? tr("Не переводить", "Off") : getString(R.string.OEInlineAuto), rubles ? null : ExchangeRates.accountCurrency(currentAccount))
                            .setChecked(selected.isEmpty()));
                    for (int i = 0; i < codes.size(); i++) {
                        String code = codes.get(i);
                        String name = labels.get(code);
                        items.add(UItem.asRadio(i + 1, name, name.equals(code) ? null : code).setChecked(code.equals(selected)));
                    }
                }, (item, cell, position, x, y) -> {
                    setting.setConfigString(item.id == 0 ? "" : codes.get(item.id - 1));
                    builder.getDismissRunnable().run();
                    changed();
                }, null, getResourceProvider());
        int height = Math.min(420, (int) (AndroidUtilities.displaySize.y * .55f / AndroidUtilities.density));
        showDialog(builder.setTitle(title(rubles ? ID_RUB_TARGET : ID_TARGET_CURRENCY)).setView(choices, height)
                .setNegativeButton(getString(R.string.Cancel), null).create());
        if (!selected.isEmpty()) choices.layoutManager.scrollToPositionWithOffset(codes.indexOf(selected) + 1, dp(54));
    }
}
