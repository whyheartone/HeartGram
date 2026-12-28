package app.heartgram.settings;

import static app.heartgram.HeartGramLabels.tr;

import android.view.View;

import org.telegram.ui.Cells.TextCheckCell;

import java.util.HashMap;

import app.heartgram.HeartGramPrefs;
import tw.nekomimi.nekogram.helpers.MonetHelper;

/** Stable settings identities shared by their native categories, search and pre-migration links.
 * Labels are resolved at bind time so changing language does not require restarting the app. */
public enum HeartGramOption {
    PANEL_PINCH("panel_pinch", "chats", false,
            "Размер эмодзи, стикеров и GIF", "Emoji, sticker and GIF sizes",
            "Сведите или разведите два пальца на эмодзи, стикерах или GIF. Размер можно выбрать и кнопкой слева внизу панели.",
            "Pinch emojis, stickers or GIFs. You can also select a size at the bottom left of the panel."),
    INLINE_HIGHLIGHTS("inline_highlights", "inlineResults", false,
            "Подсветка в сообщениях", "Highlights in messages",
            "Нажмите на цену в другой валюте, единицу другой системы мер или время в другом часовом поясе для пересчёта. Используются функции, включённые выше.",
            "Tap a foreign price, a value in another measurement system or a time in another time zone to convert it. Uses the features enabled above."),
    JUMP_UNDO("jump_undo", "chats", false,
            "Вернуться после перехода", "Undo a jump",
            "После перехода к ответу или вниз можно вернуть прежнее место на экране.",
            "Return to the same spot after following a reply or jumping to the bottom."),
    PERSONAL_CHAT_PIN("personal_chat_pin", "chats", false,
            "Второе место в чате", "Second reading position",
            "Отметьте текущее место через меню сообщения. Переход к закладке запоминает место, откуда вы перешли. Работает до закрытия чата.",
            "Bookmark your current position from the message menu. Going to the bookmark saves the spot you left, until you close the chat."),
    HG4_CHAT_SEARCH_SMART("hg4_chat_search_smart", "chats", false,
            "Поиск по близким словам", "Related-word search",
            "Если обычный поиск не дал результатов, проверить похожие формы в загруженных сообщениях.",
            "When regular search is empty, check related word forms in loaded messages."),
    REPLY_FULL_QUOTE("reply_full_quote", "chats", false,
            "Цитировать весь текст", "Quote the full text",
            "Для обычных коротких текстов. Коснитесь панели ответа, чтобы изменить выделение перед отправкой.",
            "For eligible text within the quote limit. Tap the reply panel to edit the selection before sending."),
    REPLY_THREAD_HIGHLIGHT("reply_thread_highlight", "chats", false,
            "Подсветка ветки ответов", "Highlight reply threads",
            "Удерживайте цветную полоску цитаты, чтобы увидеть связанные сообщения на экране.",
            "Hold the quote stripe to see connected messages on screen."),
    REVISION_DIFF("revision_diff", "ayumoments", false,
            "Сравнение версий", "Compare revisions",
            "Удерживайте версию в истории правок, чтобы увидеть изменения. Само сравнение не включает сохранение истории.",
            "Hold a version in edit history to compare changes. This option does not enable saving history."),
    PLAYER_SLEEP_TIMER_ENABLED("player_sleep_timer_enabled", "media", true,
            "Таймер сна в плеере", "Music sleep timer",
            "Поставьте музыку на паузу через заданное время. Отключение отменит таймер.",
            "Pause music after a delay. Turning this off cancels the timer."),
    VOICE_TIMESTAMP_BOOKMARKS_ENABLED("voice_timestamp_bookmarks_enabled", "media", false,
            "Метки в голосовых", "Voice bookmarks",
            "Добавьте метку через меню голосового. Она появится на звуковой волне только на этом устройстве.",
            "Name a timestamp in the voice message menu. Marks appear on the waveform on this device only."),
    FOLDER_RICH_PREVIEWS("folder_rich_previews", "appearance", false,
            "Превью вложений по папкам", "Attachment previews by folder",
            "Удерживайте вкладку папки и выберите «Подробные превью вложений». Для файлов без подписи в списке чатов появятся формат и имя, например PDF · договор.pdf.",
            "Hold a folder tab and choose detailed previews. For files without a caption, the chat list will show the type and name, such as PDF · contract.pdf."),
    MONET_PANELS("monet_panels", "appearance", true,
            "Monet: панели и фон", "Monet: panels and background",
            "Динамические поверхности в темах Monet.",
            "Dynamic surfaces in Monet themes."),
    MONET_BUBBLES("monet_bubbles", "appearance", true,
            "Monet: исходящие сообщения", "Monet: outgoing messages",
            "Цвет ваших сообщений в темах Monet.",
            "Dynamic outgoing bubbles in Monet themes."),
    MONET_EXPRESSIVE("monet_expressive", "appearance", false,
            "Monet Expressive", "Monet Expressive",
            "Контрастные оттенки на основе выбранного цвета Monet.", "Bolder hues derived from your Monet color."),
    MD3_EXPRESSIVE("md3_expressive", "md3", false,
            "Скругление секций и цветные вкладки", "Rounded sections and colored tabs",
            "Скруглять блоки настроек и выделять цветом вкладки в меню вложений.", "Round settings groups and highlight attachment tabs with color."),
    MONET_ACCENTS("monet_accents", "appearance", true,
            "Monet: акценты", "Monet: accents",
            "Динамические акценты в темах Monet.",
            "Dynamic accents in Monet themes."),
    BATTERY_SAVER_EFFECTS("battery_saver_effects", "general", false,
            "Упростить эффекты при экономии", "Lighter effects in Battery Saver",
            "В системном энергосбережении уменьшить свечение и анимации. Звук и уведомления не меняются.",
            "Reduce glow and motion while Android saves power. Audio and notifications stay unchanged.");

    private static final HashMap<String, HeartGramOption> byKey = new HashMap<>();

    static {
        for (HeartGramOption option : values()) byKey.put(option.key, option);
    }

    private final String key;
    public final String screen;
    private final boolean fallback;
    private final String nameRu, nameEn, detailRu, detailEn;

    HeartGramOption(String key, String screen, boolean fallback, String nameRu, String nameEn,
                    String detailRu, String detailEn) {
        this.key = key;
        this.screen = screen;
        this.fallback = fallback;
        this.nameRu = nameRu;
        this.nameEn = nameEn;
        this.detailRu = detailRu;
        this.detailEn = detailEn;
    }

    public String title() {
        return tr(nameRu, nameEn);
    }

    public static HeartGramOption find(String key) {
        return byKey.get(key);
    }

    public boolean checked() {
        return HeartGramPrefs.prefs().getBoolean(key, fallback);
    }

    public String description() {
        return tr(detailRu, detailEn);
    }

    public boolean toggle() {
        boolean next = !checked();
        HeartGramPrefs.prefs().edit().putBoolean(key, next).apply();
        if (key.startsWith("monet_")) MonetHelper.refreshPalette();
        return next;
    }

    public static boolean bind(String key, TextCheckCell cell) {
        HeartGramOption option = find(key);
        if (option == null) return false;
        cell.setEnabled(true, null);
        cell.setIcon(0);
        cell.setTextAndValueAndCheck(option.title(), option.description(),
                option.checked(), true, true);
        return true;
    }

    public static boolean toggle(String key, View view) {
        HeartGramOption option = find(key);
        if (option == null || !(view instanceof TextCheckCell cell)) return false;
        cell.setChecked(option.toggle());
        return true;
    }
}
