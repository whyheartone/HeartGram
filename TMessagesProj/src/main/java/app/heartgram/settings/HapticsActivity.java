package app.heartgram.settings;

import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Color;
import android.view.View;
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
import org.telegram.ui.Cells.TextCheckCell2;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import app.exteraless.appearance.GlassMenuHelper;
import app.heartgram.Haptics;
import app.heartgram.Haptics.Action;
import app.heartgram.Haptics.Group;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;

public final class HapticsActivity extends BaseNekoSettingsActivity {
    private static final int TYPE_PREVIEW = 100;
    private static final String MASTER = "expressiveHaptics", PROFILE = "hapticProfile";
    private static final String POWER = "hapticPower", DENSITY = "hapticDensity";
    private static final Group[] GROUPS = Group.values();
    private static final Action[] ACTIONS = Action.values();
    private final EnumSet<Group> expanded = EnumSet.noneOf(Group.class);
    private final HashMap<Integer, Group> sections = new HashMap<>();
    private final HashMap<Integer, Action> actions = new HashMap<>();
    private int enabled, profile, power, density, info, preview, reset, hint;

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

    private static String style(int value) {
        return switch (value) {
            case Haptics.SOFT -> tr("Мягкий", "Soft");
            case Haptics.EXPRESSIVE -> tr("Выразительный", "Expressive");
            case Haptics.DISTINCT -> tr("Чёткий", "Distinct");
            case Haptics.OFF -> tr("Выкл.", "Off");
            default -> tr("Общий", "Default");
        };
    }

    @Override protected boolean useSimpleActionBar() { return true; }
    @Override protected String getKey() { return "haptics"; }
    @Override protected String getActionBarTitle() { return title(); }
    @Override public int getSearchGuid() { return 29600; }
    @Override public int getSearchIcon() { return R.drawable.msg_media; }

    @Override
    protected void updateRows() {
        super.updateRows();
        enabled = addRow(MASTER);
        profile = addRow(PROFILE);
        power = addRow(POWER);
        density = addRow(DENSITY);
        info = addRow();
        preview = addRow();
        sections.clear();
        actions.clear();
        for (Group group : GROUPS) {
            sections.put(addRow(group.key), group);
            if (expanded.contains(group)) {
                for (Action action : ACTIONS) {
                    if (action.group == group) actions.put(addRow(action.key), action);
                }
            }
        }
        hint = addRow();
        reset = addRow();
    }

    @Override
    protected List<CollapsibleGroup> collapsibleGroups() {
        List<CollapsibleGroup> result = new ArrayList<>();
        for (Group group : GROUPS) result.add(new CollapsibleGroup(() -> expanded.contains(group), open -> {
            if (open) expanded.add(group);
            else expanded.remove(group);
        }));
        return result;
    }

    private static CharSequence[] strengths() {
        return new CharSequence[]{tr("Системная", "System"), tr("Слабая", "Low"),
                tr("Средняя", "Medium"), tr("Высокая", "High")};
    }

    private static CharSequence[] frequencies() {
        return new CharSequence[]{tr("Редко", "Sparse"), tr("Обычно", "Normal"), tr("Часто", "Frequent")};
    }

    private static String count(Group group) {
        int count = 0, total = 0;
        for (Action action : ACTIONS) {
            if (action.group != group) continue;
            total++;
            if (Haptics.choice(action) != Haptics.OFF) count++;
        }
        return count + "/" + total;
    }

    private void updateSection(Group group) {
        Integer position = rowMap.get(group.key);
        if (position == null || listAdapter == null) return;
        listAdapter.notifyItemChanged(position, PARTIAL);
        if (expanded.contains(group)) {
            int length = 0;
            while (actions.containsKey(position + 1 + length)) length++;
            listAdapter.notifyItemRangeChanged(position + 1, length, PARTIAL);
        }
    }

    private void toggleSection(View view, Group group) {
        boolean on = !Haptics.groupEnabled(group);
        Haptics.setGroupEnabled(group, on);
        Haptics.toggle(view, on);
        updateSection(group);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == enabled) {
            boolean on = !Haptics.enabled();
            Haptics.setEnabled(on);
            ((TextCheckCell) view).setChecked(on);
            listAdapter.notifyItemChanged(info, PARTIAL);
            return;
        }
        if (sections.containsKey(position)) {
            Group group = sections.get(position);
            if (!expanded.remove(group)) expanded.add(group);
            updateGroupRows(position);
            return;
        }
        if (position == power || position == density) {
            boolean adjustPower = position == power;
            if (adjustPower && !Haptics.canScale()) {
                showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                        .setTitle(rowTitle(POWER))
                        .setMessage(tr("Телефон использует системную вибрацию. Менять характер отклика можно в общем профиле и для каждого действия.",
                                "This device uses system vibration. Choose a feedback style in the default profile or for each action."))
                        .setPositiveButton(getString(R.string.OK), null).create());
                return;
            }
            GlassMenuHelper.showChoices(this, view, getBaseSimpleGlass().menuFactory,
                    adjustPower ? strengths() : frequencies(), adjustPower ? Haptics.power() : Haptics.density() - 1, index -> {
                if (adjustPower) {
                    Haptics.setPower(index);
                    Haptics.sample(view, null);
                } else {
                    Haptics.setDensity(index + 1);
                }
                listAdapter.notifyItemChanged(position, PARTIAL);
            });
            return;
        }
        if (position == reset) {
            showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                    .setTitle(tr("Сбросить профили?", "Reset profiles?"))
                    .setMessage(tr("Все действия будут использовать общий выразительный отклик.",
                            "All actions will use the default Expressive profile."))
                    .setPositiveButton(getString(R.string.Reset), (d, which) -> {
                        Haptics.resetStyles();
                        listAdapter.notifyItemRangeChanged(profile, 3, PARTIAL);
                        for (Group group : GROUPS) updateSection(group);
                    })
                    .setNegativeButton(getString(R.string.Cancel), null).create());
            return;
        }
        Action action = actions.get(position);
        if (position != profile && action == null) return;
        int first = action == null ? Haptics.SOFT : Haptics.FOLLOW;
        int last = action == null ? Haptics.DISTINCT : Haptics.OFF;
        CharSequence[] choices = new CharSequence[last - first + 1];
        for (int i = first; i <= last; i++) choices[i - first] = style(i);
        int selected = action == null ? Haptics.profile() : Haptics.choice(action);
        GlassMenuHelper.showChoices(this, view, getBaseSimpleGlass().menuFactory, choices, selected - first, index -> {
            Haptics.select(action, first + index);
            if (Haptics.enabled()) Haptics.sample(view, action);
            listAdapter.notifyItemChanged(position, PARTIAL);
            if (action != null) {
                Integer header = rowMap.get(action.group.key);
                if (header != null) listAdapter.notifyItemChanged(header, PARTIAL);
            }
        });
    }

    private String instruction() {
        if (NekoConfig.disableVibration.Bool()) {
            return tr("Вибрация отключена. Включите «Вибрация в приложении» в разделе «Основные».",
                    "Turn on In-App Vibration in General settings to feel feedback.");
        }
        if (!Haptics.enabled()) {
            return tr("Сейчас действует стандартный отклик. Включите свой профиль, чтобы проверить кнопки и перемотку ниже.",
                    "Standard feedback is active. Enable your profile to try the controls and seek bar below.");
        }
        return tr("Попробуйте кнопки и перемотку. Этот плеер не включает музыку.",
                "Try the buttons and seek bar. This preview plays no audio.");
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new BaseListAdapter(context) {
            @Override
            public int getItemViewType(int position) {
                if (position == preview) return TYPE_PREVIEW;
                if (position == enabled) return TYPE_CHECK;
                if (sections.containsKey(position)) return TYPE_CHECK2;
                if (position == info || position == hint) return TYPE_INFO_PRIVACY;
                return TYPE_SETTINGS;
            }

            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                if (type == TYPE_PREVIEW) return new RecyclerListView.Holder(new Preview(mContext));
                return super.onCreateViewHolder(parent, type);
            }

            @Override
            public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
                View view = holder.itemView;
                view.setAlpha(1f);
                if (position == preview) {
                    ((Preview) view).refresh(getResourceProvider());
                } else if (position == enabled) {
                    ((TextCheckCell) view).setTextAndCheck(rowTitle(MASTER), Haptics.enabled(), true, true);
                } else if (position == info) {
                    ((TextInfoPrivacyCell) view).setText(instruction());
                } else if (position == hint) {
                    ((TextInfoPrivacyCell) view).setText(tr(
                            "Нажмите на раздел, чтобы выбрать отклик для каждого действия. Переключатель отключает весь раздел, сохраняя выбор. Частота шагов влияет на ползунки и перемотку.",
                            "Tap a section to customize actions. Its switch mutes the section without changing your choices. Tick frequency controls sliders and seeking."));
                } else if (sections.containsKey(position)) {
                    Group group = sections.get(position);
                    TextCheckCell2 cell = (TextCheckCell2) view;
                    cell.useStandardSwitchColors();
                    cell.setTextAndCheck(label(group), Haptics.groupEnabled(group), position + 1 != hint, partial);
                    cell.setCollapseArrow(count(group), !expanded.contains(group), partial, () -> toggleSection(cell, group));
                } else if (position == power) {
                    ((TextSettingsCell) view).setTextAndValue(rowTitle(POWER), strengths()[Haptics.canScale() ? Haptics.power() : 0],
                            partial, true, true);
                } else if (position == density) {
                    ((TextSettingsCell) view).setTextAndValue(rowTitle(DENSITY), frequencies()[Haptics.density() - 1],
                            partial, false, true);
                } else if (position == reset) {
                    ((TextSettingsCell) view).setText(tr("Сбросить профили", "Reset profiles"), false);
                } else if (position == profile) {
                    ((TextSettingsCell) view).setTextAndValue(rowTitle(PROFILE), style(Haptics.profile()), partial, true, true);
                } else {
                    Action action = actions.get(position);
                    if (!Haptics.groupEnabled(action.group)) view.setAlpha(.62f);
                    ((TextSettingsCell) view).setTextAndValue(label(action), style(Haptics.choice(action)), partial,
                            position + 1 != hint, true);
                }
            }
        };
    }

    /** Actual transport controls with local state. No MediaController, current account or song. */
    private static final class Preview extends LinearLayout implements PlayerControlsView.Delegate {
        private final PlayerControlsView controls;
        private final WavySeekBar seek;
        private boolean playing;

        Preview(Context context) {
            super(context);
            setOrientation(VERTICAL);
            setPadding(dp(16), 0, dp(16), dp(18));
            seek = new WavySeekBar(context);
            seek.setDelegate(new WavySeekBar.Delegate() {
                @Override public void onSeek(float value) {}
                @Override public CharSequence getTimeLabel(float value) {
                    return org.telegram.messenger.AndroidUtilities.formatShortDuration(Math.round(180 * value));
                }
            });
            seek.setProgress(0.42f, false);
            addView(seek, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 60));
            controls = new PlayerControlsView(context);
            controls.setDelegate(this);
            addView(controls, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, PlayerControlsView.getHeightDp(), 0, 12, 0, 0));
        }

        void refresh(Theme.ResourcesProvider provider) {
            int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, provider);
            int background = Theme.getColor(Theme.key_windowBackgroundGray, provider);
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
