package app.heartgram.settings;

import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Color;
import android.view.View;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

import com.exteragram.messenger.player.ui.PlayerControlsView;
import com.exteragram.messenger.player.ui.WavySeekBar;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import app.exteraless.appearance.GlassMenuHelper;
import app.heartgram.Haptics;
import app.heartgram.Haptics.Action;
import app.heartgram.Haptics.Group;

import java.util.HashMap;
import java.util.function.IntConsumer;
import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;

public final class HapticsActivity extends BaseNekoSettingsActivity {
    private static final int TYPE_PREVIEW = 100, TYPE_PROFILES = 101, TYPE_GROUP = 102;
    private static final String MASTER = "expressiveHaptics", PROFILE = "hapticProfile";
    private static final String POWER = "hapticPower", DENSITY = "hapticDensity";
    private static final Group[] GROUPS = Group.values();
    private static final Action[] ACTIONS = Action.values();
    private final Group section;
    private final HashMap<Integer, Group> sections = new HashMap<>();
    private final HashMap<Integer, Action> actions = new HashMap<>();
    private int enabled, profile, power, density, info, preview, reset, header;

    public HapticsActivity() { this(null); }

    private HapticsActivity(Group section) {
        this.section = section;
    }

    /** Search and shared settings links open the right page before its first frame. */
    public static HapticsActivity forRow(String key) {
        for (Action action : ACTIONS) {
            if (action.key.equals(key)) return new HapticsActivity(action.group);
        }
        return new HapticsActivity();
    }

    private static String label(Group group) {
        return switch (group) {
            case NAVIGATION -> tr("Навигация", "Navigation");
            case CHAT -> tr("Чаты", "Chats");
            case MEDIA -> tr("Медиа", "Media");
            case PLAYER -> tr("Плеер", "Player");
            case CONTROLS -> tr("Управление", "Controls");
        };
    }

    public static String title() {
        return tr("Тактильный отклик", "Haptic feedback");
    }

    private static String label(Action action) {
        return switch (action) {
            case TAB -> tr("Вкладки", "Tabs");
            case FOLDER -> tr("Папки чатов", "Chat folders");
            case OPEN -> tr("Открытие чата", "Opening chats");
            case BACK -> tr("Назад", "Back");
            case BOUNDARY -> tr("Края списка", "List boundaries");
            case LIST -> tr("Пункты настроек", "Settings rows");
            case CONTEXT -> tr("Долгое нажатие", "Long press");
            case MENU_ITEM -> tr("Пункты меню", "Menu items");
            case MENU -> tr("Меню сообщения", "Message menu");
            case REACTION -> tr("Реакции", "Reactions");
            case REPLY -> tr("Свайп для ответа", "Swipe to reply");
            case SELECT -> tr("Выделение сообщений", "Message selection");
            case SEND -> tr("Отправка", "Sending");
            case RECORD -> tr("Запись голоса и видео", "Voice and video recording");
            case EMOJI -> tr("Эмодзи и стикеры", "Emoji and stickers");
            case TEXT -> tr("Выделение текста", "Text selection");
            case GALLERY -> tr("Выбор вложений", "Selecting attachments");
            case VIEWER -> tr("Просмотр медиа", "Media viewer");
            case CAMERA -> tr("Камера и масштаб", "Camera and zoom");
            case EDITOR -> tr("Редактор медиа", "Media editor");
            case STORY -> tr("Истории", "Stories");
            case CALL -> tr("Кнопки звонка", "Call controls");
            case PLAY -> tr("Пуск и пауза", "Play and pause");
            case SKIP -> tr("Смена трека", "Track changes");
            case SEEK -> tr("Перемотка", "Seeking");
            case OPTIONS -> tr("Режимы плеера", "Player options");
            case SWITCH -> tr("Переключатели", "Switches");
            case SLIDER -> tr("Ползунки", "Sliders");
            case PICKER -> tr("Колёса выбора", "Pickers");
            case DRAG -> tr("Перетаскивание", "Dragging");
            case DIALOG -> tr("Кнопки диалогов", "Dialog buttons");
            case KEY -> tr("Клавиши клиента", "In-app keys");
            case ERROR -> tr("Ошибки", "Errors");
            case WEB -> tr("Мини-приложения", "Mini apps");
            case EFFECT -> tr("Эффекты интерфейса", "Interface effects");
        };
    }

    public static String rowTitle(String key) {
        if (MASTER.equals(key)) return tr("Отклик MD3 Expressive", "MD3 Expressive feedback");
        if (PROFILE.equals(key)) return tr("Общий профиль", "Default profile");
        if (POWER.equals(key)) return tr("Сила отклика", "Strength");
        if (DENSITY.equals(key)) return tr("Частота шагов", "Tick frequency");
        for (Group group : GROUPS) if (group.key.equals(key)) return label(group);
        for (Action action : ACTIONS) if (action.key.equals(key)) return label(action);
        return null;
    }

    static String style(int value) {
        return switch (value) {
            case Haptics.SOFT -> tr("Мягкий", "Soft");
            case Haptics.EXPRESSIVE -> tr("Выразительный", "Expressive");
            case Haptics.DISTINCT -> tr("Чёткий", "Distinct");
            case Haptics.OFF -> tr("Выкл.", "Off");
            case Haptics.LIGHT_TICK -> tr("Лёгкий тик", "Light tick");
            case Haptics.DEEP_TICK -> tr("Низкий тик", "Low tick");
            case Haptics.CLICK -> tr("Щелчок", "Click");
            case Haptics.THUD -> tr("Глухой удар", "Thud");
            case Haptics.RISE -> tr("Нарастание", "Rise");
            case Haptics.FALL -> tr("Затухание", "Fall");
            case Haptics.SPIN -> tr("Вращение", "Spin");
            default -> tr("Общий", "Default");
        };
    }

    @Override protected boolean useSimpleActionBar() { return true; }
    @Override protected String getKey() { return "haptics"; }
    @Override protected String getActionBarTitle() { return section == null ? title() : label(section); }
    @Override public int getSearchGuid() { return 29600; }
    @Override public int getSearchIcon() { return R.drawable.msg_media; }

    @Override
    protected void updateRows() {
        super.updateRows();
        sections.clear();
        actions.clear();
        profile = power = density = preview = header = reset = -1;
        if (section == null) {
            enabled = addRow(MASTER);
            profile = addRow(PROFILE);
            power = addRow(POWER);
            density = addRow(DENSITY);
            info = addRow();
            header = addRow();
            for (Group group : GROUPS) sections.put(addRow(group.key), group);
            addRow();
            reset = addRow();
        } else {
            enabled = addRow(section.key);
            info = addRow();
            if (section == Group.PLAYER) preview = addRow();
            header = addRow();
            for (Action action : ACTIONS) {
                if (action.group == section) actions.put(addRow(action.key), action);
            }
        }
    }

    @Override public void buildRowsForSearch() {
        super.buildRowsForSearch();
        int index = rowCount;
        if (section == null) {
            for (Action action : ACTIONS) getSearchRows().put(index++, action.key);
        }
    }

    // Display in ascending order while keeping existing preference and backup IDs.
    static final int[] POWERS = {0, Haptics.FAINT, 1, 2, 3};

    static String strengthTitle(int value, boolean perAction) {
        return switch (value) {
            case Haptics.FAINT -> tr("Едва заметная", "Barely there");
            case 1 -> tr("Слабая", "Low");
            case 2 -> tr("Средняя", "Medium");
            case 3 -> tr("Высокая", "High");
            default -> perAction ? tr("Общая", "Default") : tr("Системная", "System");
        };
    }

    private void showPreviewChoices(View anchor, CharSequence[] labels, int checked, IntConsumer select) {
        var options = GlassMenuHelper.newChoiceMenu(this, anchor);
        for (int i = 0; i < labels.length; i++) {
            int index = i;
            options.add(labels[i], () -> select.accept(index));
            if (i == checked) options.putCheck();
            // The callback plays the selected sample on the anchor. A generic menu tap
            // first would obscure faint samples and even vibrate when choosing Off.
            var item = options.getLast();
            if (item != null) item.setHapticFeedbackEnabled(false);
        }
        options.show();
    }

    private void choosePower(View view) {
        CharSequence[] titles = new CharSequence[POWERS.length];
        int current = Haptics.power(), checked = 0;
        for (int i = 0; i < POWERS.length; i++) {
            titles[i] = strengthTitle(POWERS[i], false);
            if (POWERS[i] == current) checked = i;
        }
        showPreviewChoices(view, titles, checked, index -> {
            Haptics.setPower(POWERS[index]);
            Haptics.sample(view, null);
            runWhenListReady(() -> {
                listAdapter.notifyItemChanged(power, PARTIAL);
                listAdapter.notifyItemChanged(info, PARTIAL);
                listAdapter.notifyItemRangeChanged(header + 1, GROUPS.length, PARTIAL);
            });
        });
    }

    private static String actionValue(Action action) {
        int value = displayChoice(action);
        int level = Haptics.strength(action);
        if (value == Haptics.OFF || level == 0 || android.os.Build.VERSION.SDK_INT < 26 || Haptics.power() == 0) return style(value);
        return style(value) + " · " + (level == Haptics.FAINT ? tr("Мин.", "Min") : strengthTitle(level, true));
    }

    private static CharSequence[] frequencies() {
        return new CharSequence[]{tr("Редко", "Sparse"), tr("Обычно", "Normal"), tr("Часто", "Frequent")};
    }

    private static String summary(Group group) {
        if (!Haptics.groupEnabled(group)) return tr("Отклик выключен", "Feedback off");
        int custom = 0, on = 0, total = 0;
        for (Action action : ACTIONS) {
            if (action.group != group) continue;
            total++;
            int value = displayChoice(action);
            if (value != Haptics.OFF) on++;
            if (value != Haptics.FOLLOW || Haptics.strength(action) != 0) custom++;
        }
        if (custom > 0) return tr("Включено " + on + " из " + total, on + " of " + total + " enabled");
        return switch (group) {
            case NAVIGATION -> tr("Вкладки, переходы и края списка", "Tabs, transitions and list edges");
            case CHAT -> tr("Ответы, реакции и отправка", "Replies, reactions and sending");
            case MEDIA -> tr("Камера, вложения и истории", "Camera, attachments and stories");
            case PLAYER -> tr("Пауза, смена трека и перемотка", "Pause, skip and seek");
            case CONTROLS -> tr("Кнопки, ползунки и жесты", "Buttons, sliders and gestures");
        };
    }

    private static int icon(Group group) {
        return switch (group) {
            case NAVIGATION -> R.drawable.msg_newphone;
            case CHAT -> R.drawable.msg_message;
            case MEDIA -> R.drawable.msg_gallery;
            case PLAYER -> R.drawable.hg_appearance_headphones;
            case CONTROLS -> R.drawable.msg_settings;
        };
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == enabled) {
            boolean on;
            if (section == null) {
                on = !Haptics.enabled();
                Haptics.setEnabled(on);
            } else {
                on = !Haptics.groupEnabled(section);
                Haptics.setGroupEnabled(section, on);
            }
            ((TextCheckCell) view).setChecked(on);
            // The first impulse must use the new profile even when the ordinary switch
            // action is disabled. RecyclerListView deduplicates the same physical tap.
            if (on && section == null) Haptics.sample(view, null);
            refreshRow(info);
            return;
        }
        if (sections.containsKey(position)) {
            presentFragment(new HapticsActivity(sections.get(position)));
            return;
        }
        if (position == power || position == density) {
            if (position == power && android.os.Build.VERSION.SDK_INT < 26) {
                showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                        .setTitle(rowTitle(POWER)).setMessage(deviceInfo())
                        .setPositiveButton(getString(R.string.OK), null).create());
            } else if (position == power) {
                choosePower(view);
            } else {
                GlassMenuHelper.showChoices(this, view, getBaseSimpleGlass().menuFactory,
                        frequencies(), Haptics.density() - 1, index -> {
                    Haptics.setDensity(index + 1);
                    refreshRow(density);
                });
            }
            return;
        }
        if (position == reset) {
            showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                    .setTitle(tr("Сбросить профили?", "Reset profiles?"))
                    .setMessage(tr("Все действия будут использовать общий выразительный отклик.",
                            "All actions will use the default Expressive profile."))
                    .setPositiveButton(getString(R.string.Reset), (d, which) -> {
                        Haptics.resetStyles();
                        runWhenListReady(() -> {
                            listAdapter.notifyItemRangeChanged(profile, info - profile + 1, PARTIAL);
                            listAdapter.notifyItemRangeChanged(header + 1, GROUPS.length, PARTIAL);
                        });
                    })
                    .setNegativeButton(getString(R.string.Cancel), null).create());
            return;
        }
        Action action = actions.get(position);
        if (action == null) return;
        int current = displayChoice(action);
        if (Haptics.power() != 0 && android.os.Build.VERSION.SDK_INT >= 26) {
            showDialog(new HapticPatternSheet(getParentActivity(), getResourceProvider(), action, label(action),
                    current, (index, strength) -> {
                Haptics.setAction(action, index, strength);
                refreshRow(position);
            }));
            return;
        }
        CharSequence[] choices = new CharSequence[Haptics.OFF + 1];
        for (int i = Haptics.FOLLOW; i <= Haptics.OFF; i++) choices[i] = style(i);
        choices[Haptics.FOLLOW] = style(Haptics.FOLLOW) + " · " + style(Haptics.profile());
        showPreviewChoices(view, choices, current, index -> {
            Haptics.select(action, index);
            Haptics.sample(view, action);
            refreshRow(position);
        });
    }

    private void refreshRow(int position) {
        runWhenListReady(() -> listAdapter.notifyItemChanged(position, PARTIAL));
    }

    private static int displayChoice(Action action) {
        int value = Haptics.choice(action);
        return value > Haptics.OFF && !Haptics.supportsPattern(action, value) ? Haptics.FOLLOW : value;
    }

    private String deviceInfo() {
        if (Haptics.power() == 0 || android.os.Build.VERSION.SDK_INT < 26) {
            return tr("Силой отклика управляет Android.", "Android controls feedback strength.");
        }
        if (!Haptics.canAdjustAmplitude()) {
            return tr("Телефон не сообщает о регулировке амплитуды. Уровни меняют длительность импульсов.",
                    "The phone reports no amplitude control. Strength changes pulse duration.");
        }
        int count = Haptics.patternCount();
        if (count == 0) return tr("Сила меняет амплитуду импульсов.", "Strength adjusts pulse amplitude.");
        return tr("Импульсы телефона для отдельных действий · " + count, "Device patterns for individual actions · " + count);
    }

    private String instruction() {
        if (NekoConfig.disableVibration.Bool()) {
            return tr("Включите «Вибрация в приложении» в разделе «Основные», чтобы почувствовать отклик.",
                    "Turn on In-App Vibration in General to feel feedback.");
        }
        if (!Haptics.enabled()) {
            return (section == null ? deviceInfo() + "\n" : "") + tr(
                    "Включите отклик MD3 Expressive, чтобы попробовать свой профиль.",
                    "Enable MD3 Expressive feedback to try your profile.");
        }
        if (section == null) {
            return deviceInfo() + "\n" + tr(
                    "Нажмите на профиль, чтобы сравнить ритм. Мощность задаётся в «Силе отклика», частота шагов — для перемотки и ползунков.",
                    "Tap a profile to compare rhythms. Adjust intensity under Strength. Tick frequency affects seeking and sliders.");
        }
        if (!Haptics.groupEnabled(section)) {
            return tr("Отклик для этого раздела выключен. Настройки действий сохранены.",
                    "Feedback for this section is off. Your choices are saved.");
        }
        if (section == Group.PLAYER) {
            return tr("Попробуйте кнопки и перемотку. Воспроизведение музыки не изменится.",
                    "Try the controls and seek bar without affecting playback.");
        }
        return tr("Для действий с пометкой «Общий» выбран профиль «" + style(Haptics.profile()) + "».",
                "Actions set to Default use the " + style(Haptics.profile()) + " profile.");
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new BaseListAdapter(context) {
            @Override public int getItemViewType(int position) {
                if (position == preview) return TYPE_PREVIEW;
                if (position == profile) return TYPE_PROFILES;
                if (position == enabled) return TYPE_CHECK;
                if (position == header) return TYPE_HEADER;
                if (sections.containsKey(position)) return TYPE_GROUP;
                if (position == info) return TYPE_INFO_PRIVACY;
                if (position == reset || position == power || position == density || actions.containsKey(position)) return TYPE_SETTINGS;
                return TYPE_SHADOW;
            }

            @Override protected boolean isSectionContent(int type) {
                return type == TYPE_PROFILES || type == TYPE_GROUP || type == TYPE_PREVIEW || super.isSectionContent(type);
            }

            @Override public boolean isEnabled(RecyclerView.ViewHolder holder) {
                return holder.getItemViewType() == TYPE_GROUP || super.isEnabled(holder);
            }

            @Override public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                if (type == TYPE_PREVIEW) return fullWidthHolder(new Preview(mContext, currentAccount));
                if (type == TYPE_PROFILES) return fullWidthHolder(new HapticProfileSelector(mContext, getResourceProvider()));
                if (type == TYPE_GROUP) return fullWidthHolder(new GroupRow(mContext));
                return super.onCreateViewHolder(parent, type);
            }

            @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
                View view = holder.itemView;
                if (position == preview) {
                    ((Preview) view).refresh(getResourceProvider());
                } else if (position == enabled) {
                    ((TextCheckCell) view).setTextAndCheck(section == null ? rowTitle(MASTER)
                                    : tr("Отклик в этом разделе", "Feedback in this section"),
                            section == null ? Haptics.enabled() : Haptics.groupEnabled(section), false, true);
                } else if (position == info) {
                    ((TextInfoPrivacyCell) view).setText(instruction());
                } else if (position == header) {
                    ((HeaderCell) view).setText(section == null ? tr("По разделам", "By section") : tr("Действия", "Actions"));
                } else if (sections.containsKey(position)) {
                    Group group = sections.get(position);
                    ((GroupRow) view).bind(group, sections.containsKey(position + 1));
                } else if (position == power) {
                    ((TextSettingsCell) view).setTextAndValue(rowTitle(POWER), strengthTitle(android.os.Build.VERSION.SDK_INT >= 26 ? Haptics.power() : 0, false),
                            partial, true, true);
                } else if (position == density) {
                    ((TextSettingsCell) view).setTextAndValue(rowTitle(DENSITY), frequencies()[Haptics.density() - 1],
                            partial, false, true);
                } else if (position == reset) {
                    ((TextSettingsCell) view).setText(tr("Сбросить профили", "Reset profiles"), false);
                } else if (position == profile) {
                    ((HapticProfileSelector) view).refresh();
                } else if (actions.containsKey(position)) {
                    Action action = actions.get(position);
                    ((TextSettingsCell) view).setTextAndValue(label(action), actionValue(action), partial,
                            position + 1 < rowCount, true);
                }
            }
        };
    }

    private static final class GroupRow extends FrameLayout {
        private final TextDetailSettingsCell text;

        GroupRow(Context context) {
            super(context);
            boolean rtl = LocaleController.isRTL;
            text = new TextDetailSettingsCell(context);
            text.useSettingsTextRhythm();
            addView(text, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP,
                    rtl ? 28 : 0, 0, rtl ? 0 : 28, 0));
            ImageView arrow = new ImageView(context);
            arrow.setImageResource(R.drawable.msg_arrowright);
            arrow.setScaleX(rtl ? -1 : 1);
            arrow.setScaleType(ImageView.ScaleType.CENTER);
            arrow.setColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon));
            arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(arrow, LayoutHelper.createFrame(28, 32, Gravity.CENTER_VERTICAL | (rtl ? Gravity.LEFT : Gravity.RIGHT), 9, 0, 9, 0));
        }

        void bind(Group group, boolean divider) {
            text.setTextAndValueAndIcon(label(group), summary(group), icon(group), divider);
        }
    }

    /** Snapshot of this account's track. Buttons and seeking only touch this card. */
    private static final class Preview extends LinearLayout implements PlayerControlsView.Delegate {
        private final PlayerControlsView controls;
        private final WavySeekBar seek;
        private boolean playing;
        private final TextView track;
        private final int duration;

        Preview(Context context, int account) {
            super(context);
            setOrientation(VERTICAL);
            setPadding(dp(16), dp(16), dp(16), dp(18));
            MessageObject current = MediaController.getInstance().getPlayingMessageObject();
            boolean live = current != null && current.currentAccount == account && current.isMusic();
            duration = live && current.getDuration() > 0 ? (int) current.getDuration() : 180;
            track = new TextView(context);
            track.setText(live ? current.getMusicTitle() : tr("Проверка отклика", "Try feedback"));
            track.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 15);
            track.setTypeface(AndroidUtilities.bold());
            track.setMaxLines(1);
            track.setEllipsize(android.text.TextUtils.TruncateAt.END);
            track.setGravity(Gravity.CENTER);
            track.setIncludeFontPadding(false);
            addView(track, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            seek = new WavySeekBar(context);
            seek.setDelegate(new WavySeekBar.Delegate() {
                @Override public void onSeek(float value) {}
                @Override public CharSequence getTimeLabel(float value) {
                    return org.telegram.messenger.AndroidUtilities.formatShortDuration(Math.round(duration * value));
                }
            });
            seek.setProgress(live ? Math.min(1f, Math.max(0, current.audioProgressSec) / (float) duration) : .42f, false);
            addView(seek, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 60));
            controls = new PlayerControlsView(context);
            controls.setDelegate(this);
            addView(controls, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, PlayerControlsView.getHeightDp(), 0, 12, 0, 0));
        }

        void refresh(Theme.ResourcesProvider provider) {
            int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, provider);
            int background = Theme.getColor(Theme.key_windowBackgroundWhite, provider);
            track.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, provider));
            int onAccent = ColorUtils.calculateLuminance(accent) > 0.18 ? Color.BLACK : Color.WHITE;
            controls.setColors(ColorUtils.blendARGB(background, accent, 0.16f), accent, accent, onAccent);
            seek.setColors(accent, ColorUtils.blendARGB(background, accent, 0.18f), accent, accent, onAccent);
        }

        @Override public void onPrevious() { seek.setProgress(0.16f, true); }
        @Override public void onNext() { seek.setProgress(0.78f, true); }
        @Override public void onPlayPause() {
            playing = !playing;
            controls.setPlaying(playing, true);
            seek.setPlaying(playing, 1f, true);
        }
        @Override public void onHold(int direction, boolean start) {
            if (start) seek.setProgress(direction < 0 ? 0f : 1f, true);
        }
        @Override protected void onDetachedFromWindow() {
            playing = false;
            controls.setPlaying(false, false);
            seek.setPlaying(false, 1f, false);
            super.onDetachedFromWindow();
        }
    }
}
