package app.heartgram.settings;

import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.R;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Cells.TextDetailSettingsCell;

import java.util.ArrayList;

import app.heartgram.HeartGramPrefs;
import app.heartgram.StoryPrivacy;
import app.heartgram.attachments.QuickAttachmentGrid;
import app.heartgram.attachments.QuickAttachmentOrder;
import tw.nekomimi.nekogram.helpers.MonetHelper;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;

/**
 * One native section-list for HeartGram controls. addRow keys are stable addresses
 * for search, long-press links and (for portable options) the backup allowlist.
 * Opening a link scrolls to the row; only a deliberate tap can change a setting.
 */
public final class HeartGramToolsActivity extends BaseNekoSettingsActivity {
    private record Row(int type, String key, String title, String detail, boolean defaultValue) {}
    private final ArrayList<Row> rows = new ArrayList<>();

    public static String title() {
        return tr("Инструменты HeartGram", "HeartGram tools");
    }

    @Override protected String getActionBarTitle() { return title(); }
    @Override protected String getKey() { return "exteraless_tools"; }
    @Override public int getSearchGuid() { return 29400; }
    @Override public int getSearchIcon() { return R.drawable.msg_settings_old; }

    public String rowTitle(String key) {
        Integer position = rowMap.get(key);
        return position == null ? null : rows.get(position).title();
    }

    private void section(String title) {
        if (!rows.isEmpty()) {
            addRow();
            rows.add(new Row(TYPE_SHADOW, null, null, null, false));
        }
        addRow();
        rows.add(new Row(TYPE_HEADER, null, title, null, false));
    }

    private void toggle(String key, boolean def, String title, String detail) {
        addRow(key);
        rows.add(new Row(TYPE_CHECK, key, title, detail, def));
    }

    private void action(String key, String title, String detail) {
        addRow(key);
        rows.add(new Row(detail == null ? TYPE_SETTINGS : TYPE_DETAIL_SETTINGS, key, title, detail, false));
    }

    @Override
    protected void updateRows() {
        super.updateRows();
        rows.clear();
        section(tr("Навигация и поиск", "Navigation and search"));
        toggle("jump_undo", true, tr("Вернуться после перехода", "Undo a jump"),
                tr("После перехода к ответу или вниз можно вернуть прежнее место на экране.",
                        "Return to the same spot after following a reply or jumping to the bottom."));
        toggle("personal_chat_pin", false, tr("Второе место в чате", "Second reading position"),
                tr("Запомните место через меню сообщения. Только до закрытия чата, без общего закрепления.",
                        "Remember a position from the message menu until this chat closes. Nothing is pinned for others."));
        toggle("hg4_chat_search_smart", true, tr("Поиск по близким словам", "Related-word search"),
                tr("Если обычный поиск не дал результатов, проверить похожие формы в загруженных сообщениях.",
                        "When regular search is empty, check related word forms in loaded messages."));
        toggle("folder_rich_previews", true, tr("Превью вложений по папкам", "Attachment previews by folder"),
                tr("Удерживайте вкладку папки, чтобы включить имена файлов и длительность голосовых.",
                        "Hold a folder tab to turn on file names and voice message durations."));

        section(tr("Ответы и правки", "Replies and edits"));
        toggle("reply_thread_highlight", true, tr("Подсветка ветки ответов", "Highlight reply threads"),
                tr("Удерживайте цветную полоску цитаты, чтобы увидеть связанные сообщения на экране.",
                        "Hold the quote stripe to see connected messages on screen."));
        toggle("reply_full_quote", false, tr("Цитировать весь текст", "Quote the full text"),
                tr("Для обычных коротких текстов. Коснитесь панели ответа, чтобы изменить выделение перед отправкой.",
                        "For eligible text within the quote limit. Tap the reply panel to edit the selection before sending."));
        toggle("revision_diff", true, tr("Сравнение версий", "Compare revisions"),
                tr("В истории правок удерживайте версию, чтобы увидеть добавленный и удалённый текст.",
                        "Hold a version in edit history to see added and removed text."));

        section(tr("Музыка и голосовые", "Music and voice"));
        toggle("player_sleep_timer_enabled", true, tr("Таймер сна в плеере", "Music sleep timer"),
                tr("Поставьте музыку на паузу через заданное время. Отключение отменит таймер.",
                        "Pause music after a delay. Turning this off cancels the timer."));
        toggle("voice_timestamp_bookmarks_enabled", true, tr("Метки в голосовых", "Voice bookmarks"),
                tr("Откройте меню голосового и назовите нужный момент. Метки хранятся только на устройстве.",
                        "Name a timestamp in a voice message menu. Bookmarks stay on this device."));

        section(tr("Вложения", "Attachments"));
        toggle("attachment_quick_grid", false, tr("Сетка быстрых действий", "Quick attachment grid"),
                tr("До шести кнопок при нажатии на скрепку. Полное меню остаётся доступным.",
                        "Up to six buttons on the paperclip. The full sheet stays available."));
        action("attachment_grid_actions", tr("Порядок кнопок", "Button order"), null);

        section(tr("Оформление и батарея", "Appearance and battery"));
        toggle("battery_saver_effects", false, tr("Упростить эффекты при экономии", "Lighter effects in Battery Saver"),
                tr("В системном энергосбережении уменьшить свечение и анимации. Звук и уведомления не меняются.",
                        "Reduce glow and motion while Android saves power. Audio and notifications stay unchanged."));
        toggle("monet_panels", true, tr("Monet: панели и фон", "Monet: panels and background"),
                tr("Динамические поверхности в темах Monet на Android 12+.", "Dynamic surfaces in Monet themes on Android 12+."));
        toggle("monet_bubbles", true, tr("Monet: исходящие сообщения", "Monet: outgoing messages"),
                tr("Цвет ваших сообщений в темах Monet на Android 12+.", "Dynamic outgoing bubbles in Monet themes on Android 12+."));
        toggle("monet_accents", true, tr("Monet: акценты", "Monet: accents"),
                tr("Динамические акценты в темах Monet на Android 12+.", "Dynamic accents in Monet themes on Android 12+."));

        section(tr("Приватность и запуск", "Privacy and startup"));
        toggle("storyPrivacyAlways", false, getString(R.string.HgStoryPrivacyAlways), getString(R.string.HgStoryPrivacyNotice));
        action("browser_adblock", tr("Блокировка рекламы в браузере", "Browser ad blocker"), null);
        action("shortcut_ghost", tr("Ярлык «Призрак»", "Ghost Mode shortcut"),
                tr("Удерживайте значок приложения и подтвердите включение. Здесь открываются настройки призрака.",
                        "Hold the app icon and confirm activation. Tap here for Ghost Mode settings."));
        action("shortcut_safe", tr("Ярлык безопасного режима", "Safe Mode shortcut"),
                tr("Удерживайте значок приложения и подтвердите отключение плагинов. Здесь открываются настройки плагинов.",
                        "Hold the app icon and confirm disabling plugins. Tap here for plugin settings."));
        section(tr("Проект", "Project"));
        action("support_heart", tr("Поддержать HeartGram", "Support HeartGram"), null);
        addRow();
        rows.add(new Row(TYPE_SHADOW, null, null, null, false));
    }

    private static boolean checked(Row row) {
        return HeartGramPrefs.prefs().getBoolean(row.key(), row.defaultValue());
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position < 0 || position >= rows.size()) return;
        Row row = rows.get(position);
        if (row.type() == TYPE_CHECK) {
            boolean next = !checked(row);
            if (StoryPrivacy.ALWAYS_KEY.equals(row.key())) {
                StoryPrivacy.setAlwaysEnabled(next);
            } else {
                HeartGramPrefs.prefs().edit().putBoolean(row.key(), next).apply();
            }
            if (view instanceof TextCheckCell cell) cell.setChecked(next);
            if (row.key().startsWith("monet_")) MonetHelper.refreshPalette();
        } else if (row.type() == TYPE_SETTINGS || row.type() == TYPE_DETAIL_SETTINGS) {
            switch (row.key()) {
                case "attachment_grid_actions" -> QuickAttachmentGrid.showSettings(this, () -> {
                    if (listAdapter != null) listAdapter.notifyItemChanged(position);
                });
                case "browser_adblock" -> {
                    var settings = new app.exteraless.settings.OpenExteraGeneralActivity();
                    if (presentFragment(settings)) {
                        org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> settings.scrollToRow("blockAds", null));
                    }
                }
                case "shortcut_ghost" -> presentFragment(new tw.nekomimi.nekogram.settings.GhostModeActivity());
                case "shortcut_safe" -> presentFragment(new app.exteraless.plugins.ui.PluginsActivity());
                case "support_heart" -> app.heartgram.badges.HeartGramSupportSheet.show(this, false);
            }
        }
    }

    @Override protected BaseListAdapter createAdapter(Context context) { return new Adapter(context); }

    private final class Adapter extends BaseListAdapter {
        Adapter(Context context) { super(context); }

        @Override public int getItemViewType(int position) { return rows.get(position).type(); }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            Row row = rows.get(position);
            boolean divider = position + 1 < rows.size() && rows.get(position + 1).type() != TYPE_SHADOW;
            switch (row.type()) {
                case TYPE_HEADER -> ((HeaderCell) holder.itemView).setText(row.title());
                case TYPE_CHECK -> ((TextCheckCell) holder.itemView)
                        .setTextAndValueAndCheck(row.title(), row.detail(), checked(row), true, divider);
                case TYPE_DETAIL_SETTINGS -> ((TextDetailSettingsCell) holder.itemView)
                        .setTextAndValue(row.title(), row.detail(), divider);
                case TYPE_SETTINGS -> {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    if (QuickAttachmentGrid.KEY.equals(row.key())) {
                        int count = QuickAttachmentOrder.parse(HeartGramPrefs.prefs()
                                .getString(QuickAttachmentGrid.KEY, QuickAttachmentGrid.DEFAULT_ACTIONS)).size();
                        cell.setTextAndValue(row.title(), count + " / " + QuickAttachmentOrder.CAPACITY, divider);
                    } else {
                        cell.setText(row.title(), divider);
                    }
                }
            }
        }
    }
}
