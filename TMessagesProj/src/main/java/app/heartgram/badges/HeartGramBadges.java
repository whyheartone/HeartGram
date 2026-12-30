package app.heartgram.badges;

import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Log;

import com.exteragram.messenger.api.dto.BadgeDTO;
import com.exteragram.messenger.api.model.ProfileStatus;
import com.exteragram.messenger.badges.BadgesController;
import com.exteragram.messenger.badges.source.ApiBadgeSource;
import com.exteragram.messenger.badges.source.BadgeInfo;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ForegroundDetector;
import app.heartgram.HeartGramLabels;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Значки HeartGram: список приходит из нашего API (адрес и ключ закрытой части задаются при сборке,
 * в репозитории их нет) и кладётся в {@link ApiBadgeSource}, откуда значок берёт {@link BadgesController}.
 *
 * Если при сборке адрес не задан, модуль ничего не делает и клиент работает как обычно.
 */
public final class HeartGramBadges {

    private static final String TAG = "HeartGramBadges";
    private static final long REFRESH_MINUTES = 30;
    /** Эмодзи значка разработчика по умолчанию (тот же, что в моде). */
    private static final String DEV_EMOJI_ID = "5278611606756942667";
    private static final Pattern DOCUMENT_REF = Pattern.compile("\\d{5,20}");
    /** «имя_набора/номер», номер с единицы. */
    private static final Pattern PACK_REF = Pattern.compile("([A-Za-z0-9_]{3,64})/(\\d{1,4})");

    private static final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "HeartGramBadges");
        t.setDaemon(true);
        return t;
    });

    private static volatile boolean started;
    private static volatile String etag = "";
    private static volatile Snapshot snapshot = Snapshot.EMPTY;
    private static volatile Set<Long> lastIds = new HashSet<>();
    /** «набор/номер» -> id документа; 0 — не нашли, отрицательный номер — запрос в полёте. */
    private static final Map<String, Long> packDocuments = new ConcurrentHashMap<>();
    private static final AtomicLong packRequest = new AtomicLong();
    private static final AtomicBoolean rebuildQueued = new AtomicBoolean();
    private static boolean retryMissingPacks; // executor only
    private static final Set<String> unresolvedPacks = new HashSet<>(); // current snapshot, executor only

    private HeartGramBadges() {
    }

    /** Разобранный список. */
    private static final class Snapshot {
        static final Snapshot EMPTY = new Snapshot();

        final Set<Long> clients = new HashSet<>();
        final Set<Long> developers = new HashSet<>();
        final Set<Long> owners = new HashSet<>();
        final Set<Long> official = new HashSet<>();
        final Set<Long> supporters = new HashSet<>();
        final Map<Long, Boolean> supporterEditing = new HashMap<>();
        final Map<Long, Integer> supporterNo = new HashMap<>();
        final Map<Long, String> customEmoji = new HashMap<>();
        final Map<Long, String> customText = new HashMap<>();
        final Map<String, String> emoji = new HashMap<>();
        // Для updateAutoRepeat: проверяем статус без обхода значков всех пользователей.
        final Set<String> badgeEmojiRefs = new HashSet<>();
        String project = "HeartGram";
        /** Способы поддержать проект: {название, подробности, ссылка или адрес}. */
        final List<String[]> support = new ArrayList<>();
        String supportNote = "";
        /** Сумма поддержки (текстом) и в рублях, кому слать чек: из support.amount, amountRub, contact. */
        String supportAmount = "";
        double supportAmountRub = 0;
        String supportContact = "";
        double priceSupporter = 300, priceCool = 3000, tonRub = 0;
        String currency = "₽";
        /** Кнопки конкретного человека или канала: {текст, ссылка}. */
        final Map<Long, List<String[]>> personButtons = new HashMap<>();
        final Set<Long> hideDefaultButton = new HashSet<>();
        /** Своё название проекта у человека (extras[id].project). */
        final Map<Long, String> personProject = new HashMap<>();
        /** Общая кнопка уровня (owner, developer, official, supporter, client): {текст, ссылка}. */
        final Map<String, String[]> levelButtons = new HashMap<>();
        /** Источники плагинов, которым доверяем: каналы, люди, разработчики HeartGram. */
        final Set<Long> trusted = new HashSet<>();
    }

    /** Эмодзи значка HeartGram? Такие крутятся без остановки, обычные статусы Telegram — два раза. */
    public static boolean isBadgeDocument(long documentId) {
        if (documentId == 0) {
            return false;
        }
        return snapshot.badgeEmojiRefs.contains(String.valueOf(documentId));
    }

    /** true, если для этого человека/канала задано своё кастомное эмодзи (отличное от стандартного значка). */
    public static boolean isCustomEmoji(TLObject object) {
        long id = 0;
        if (object instanceof TLGen_User) {
            id = ((TLGen_User) object).id;
        } else if (object instanceof TLGen_Chat) {
            id = ((TLGen_Chat) object).id;
        }
        if (id == 0) {
            return false;
        }
        String own = snapshot.customEmoji.get(normalize(id));
        return own != null && !own.isEmpty();
    }

    /** true, если документ — стандартный значок сердца поддержавшего (не разработчика и не пользовательское эмодзи). */
    public static boolean isDefaultHeartDocument(long documentId) {
        if (documentId == 0) {
            return true;
        }
        String id = String.valueOf(documentId);
        Snapshot s = snapshot;
        String sup = s.emoji.get("supporter");
        if (sup != null && !sup.isEmpty()) {
            if (sup.equals(id)) {
                return true;
            }
            Long cached = packDocuments.get(sup);
            if (cached != null && cached == documentId) {
                return true;
            }
        }
        return false;
    }

    /** Способы поддержки из API: {название, подробности, ссылка}. */
    public static List<String[]> supportItems() {
        return new ArrayList<>(snapshot.support);
    }

    public static String supportNote() {
        return snapshot.supportNote;
    }

    /** Сумма поддержки для показа: «300 ₽», или текст из админки; пусто, если не задана. */
    public static String supportAmountText() {
        Snapshot s = snapshot;
        if (!TextUtils.isEmpty(s.supportAmount)) {
            return s.supportAmount;
        }
        if (s.supportAmountRub > 0) {
            double v = s.supportAmountRub;
            return (v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v)) + " ₽";
        }
        return "";
    }

    public static String projectName() {
        String p = snapshot.project;
        return p == null || p.isEmpty() ? "HeartGram" : p;
    }

    public static String supportContactOrDefault() {
        String c = snapshot.supportContact;
        return c == null || c.isEmpty() ? "@whyheartone" : c;
    }

    /** Цена значка: «300 ₽ (≈ 3.68 TON)», курс TON приходит из API. */
    public static String priceText(boolean cool) {
        Snapshot s = snapshot;
        double v = cool ? s.priceCool : s.priceSupporter;
        String base = (v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v)) + " " + s.currency;
        if (s.tonRub > 0 && "₽".equals(s.currency)) {
            base += " (≈ " + String.format(java.util.Locale.US, "%.2f", v / s.tonRub) + " TON)";
        }
        return base;
    }

    /** «Что получите» для окна поддержки и окна значка поддержавшего. */
    public static String supportWhatText() {
        return HeartGramLabels.tr(
                "Значок с эмодзи рядом с вашим именем: в списке чатов, в шапке, в профиле и в сообщениях у всех, кто пользуется HeartGram. Эмодзи можно выбрать любое.",
                "A badge with an emoji next to your name: in the chat list, header, profile and messages for everyone using HeartGram. You can pick any emoji.");
    }

    /** «Как получить»: сумма и адресат чека из API, плюс заметка. */
    public static String supportHowText() {
        String amount = supportAmountText();
        String contact = supportContact();
        if (contact.isEmpty()) {
            contact = "@whyheartone";
        }
        String how = HeartGramLabels.tr(
                "Отправьте " + (amount.isEmpty() ? "любую сумму" : amount) + " любым способом из раздела «Поддержка» (или эквивалент в TON). "
                        + "Затем пришлите чек, на котором видны сумма и время, на " + contact + ". Значок добавят после проверки.",
                "Send " + (amount.isEmpty() ? "any amount" : amount) + " by any option in the Support section (or the TON equivalent). "
                        + "Then send a receipt showing the amount and time to " + contact + ". The badge is added after a check.");
        String note = supportNote();
        if (note != null && !note.trim().isEmpty()) {
            how = how + "\n\n" + note.trim();
        }
        return how;
    }

    /** Кому слать чек (@имя) или пусто. */
    public static String supportContact() {
        return snapshot.supportContact;
    }

    public static synchronized void start() {
        if (started || TextUtils.isEmpty(BuildConfig.HG_LIST_URL)) {
            return;
        }
        started = true;
        executor.execute(HeartGramBadges::loadCache); // значки видны сразу, ещё до первой загрузки и без сети
        ForegroundDetector detector = ForegroundDetector.getInstance();
        PeriodicRefresh refresh = new PeriodicRefresh();
        if (detector != null) detector.addListener(refresh);
        if (detector == null || detector.isForeground()) refresh.onBecameForeground();
    }

    // Keep the cache available to all callers, but do not poll from a push-only process.
    // All scheduling is on the UI thread. The existing serial worker owns the HTTP calls.
    private static volatile long nextRefreshAt;

    private static final class PeriodicRefresh implements ForegroundDetector.Listener, Runnable {
        private volatile boolean visible;
        private boolean running;

        @Override public void onBecameForeground() {
            visible = true;
            if (nextRefreshAt == 0) nextRefreshAt = SystemClock.elapsedRealtime() + 3000;
            schedule();
        }

        @Override public void onBecameBackground() {
            visible = false;
            AndroidUtilities.cancelRunOnUIThread(this);
        }

        private void schedule() {
            if (!visible || running) return;
            AndroidUtilities.cancelRunOnUIThread(this);
            AndroidUtilities.runOnUIThread(this, Math.max(0, nextRefreshAt - SystemClock.elapsedRealtime()));
        }

        @Override public void run() {
            if (!visible || running) return;
            running = true;
            executor.execute(() -> {
                // A manual refresh after editing a badge may have just completed.
                if (visible && SystemClock.elapsedRealtime() >= nextRefreshAt) refreshSafely();
                AndroidUtilities.runOnUIThread(() -> {
                    running = false;
                    schedule();
                });
            });
        }
    }

    private static final String CACHE_KEY = "badge_list_cache", CACHE_ETAG = "badge_list_etag";

    private static void saveCache(String body, String tag) {
        try {
            app.heartgram.HeartGramPrefs.prefs().edit().putString(CACHE_KEY, body).putString(CACHE_ETAG, tag == null ? "" : tag).apply();
        } catch (Throwable t) {
            Log.w(TAG, "кеш списка: " + t);
        }
    }

    private static void loadCache() {
        try {
            String body = app.heartgram.HeartGramPrefs.prefs().getString(CACHE_KEY, null);
            if (TextUtils.isEmpty(body) || snapshot != Snapshot.EMPTY) {
                return;
            }
            snapshot = parse(new JSONObject(body));
            etag = app.heartgram.HeartGramPrefs.prefs().getString(CACHE_ETAG, "");
            rebuild();
            Log.d(TAG, "список значков из кеша");
        } catch (Throwable t) {
            Log.w(TAG, "кеш списка не прочитан: " + t);
        }
    }

    /** Значок для человека или канала; проверенным (галочка), мошенникам и поддельным второй значок не рисуем. */
    public static BadgeDTO badgeFor(TLObject object) {
        if (object instanceof TLGen_User) {
            TLGen_User user = (TLGen_User) object;
            if (user.verified || user.scam || user.fake) {
                return null;
            }
        } else if (object instanceof TLGen_Chat) {
            TLGen_Chat chat = (TLGen_Chat) object;
            if (chat.verified || chat.scam || chat.fake) {
                return null;
            }
        } else {
            return null;
        }
        return BadgesController.INSTANCE.getBadge(object);
    }

    /** Id документа эмодзи значка или 0. */
    public static long documentFor(TLObject object) {
        BadgeDTO badge = badgeFor(object);
        return badge == null ? 0 : badge.getDocumentId();
    }

    /** Эмодзи значка по умолчанию для человека (без его личного выбора). */
    public static long defaultDocument(long id) {
        Snapshot s = snapshot;
        long nid = normalize(id);
        String kind = kindOf(s, nid);
        String ref = s.emoji.get(kind);
        if (ref == null && "developer".equals(kind)) {
            ref = DEV_EMOJI_ID;
        }
        return ref == null || ref.isEmpty() ? 0 : documentId(ref);
    }

    /** Перечитать список сразу (после правки своего значка). */
    public static void refreshNow() {
        executor.execute(() -> {
            etag = "";
            refreshSafely();
        });
    }

    /** Источник плагина проверен: канал, человек или разработчик из списка. */
    public static boolean isTrustedSource(long id) {
        return id != 0 && snapshot.trusted.contains(normalize(id));
    }

    /**
     * Сообщение с плагином пришло из проверенного источника: пересланное (автор пересылки), пост канала
     * или личное и групповое сообщение от проверенного человека. Скрытый автор пересылки не доверяется.
     */
    public static boolean isTrustedMessage(MessageObject message) {
        if (message == null) {
            return false;
        }
        try {
            if (message.isForwarded()) {
                Long from = message.getForwardedFromId();
                return from != null && isTrustedSource(from);
            }
            if (message.isFromChannel() && !message.isFromChat()) {
                return isTrustedSource(message.getDialogId());
            }
            return isTrustedSource(message.getFromChatId());
        } catch (Throwable t) {
            return false;
        }
    }

    /** Сведения для окна значка. */
    public static final class Info {
        public String kind;
        // Absent in older cached registries. A missing flag must not disable editing.
        public Boolean selfEdit;

        boolean fixedSupporter() {
            return "supporter".equals(kind) && Boolean.FALSE.equals(selfEdit);
        }

        boolean canOfferEdit() {
            return !"client".equals(kind) && !fixedSupporter();
        }
        public boolean owner;
        public int number;
        public String text;
        public String project;
    }

    /** {name}, {project} и {number} в тексте из API заменяются на имя владельца значка, проект и номер. */
    static String substitute(String text, TLObject object, Info info) {
        if (text == null) {
            return null;
        }
        String name = "";
        if (object instanceof TLGen_User) {
            name = org.telegram.messenger.UserObject.getUserName((TLGen_User) object);
        } else if (object instanceof TLGen_Chat) {
            name = ((TLGen_Chat) object).title;
        }
        return HeartGramMarkup.decodeCaption(text).replace("{name}", name == null ? "" : name)
                .replace("{project}", info.project == null ? "" : info.project)
                .replace("{number}", info.number > 0 ? String.valueOf(info.number) : "")
                .replace("{no}", info.number > 0 ? String.valueOf(info.number) : "");
    }

    /**
     * Кнопки окна значка из API: кнопки самого человека (extras[id].buttons или старые buttonText/buttonUrl),
     * затем общая кнопка его уровня (buttons[уровень]). Скрытые флагом show:false и без ссылки не берутся.
     */
    public static List<String[]> buttonsFor(TLObject object, Info info) {
        List<String[]> out = new ArrayList<>();
        Snapshot s = snapshot;
        long id = 0;
        if (object instanceof TLGen_User) {
            id = ((TLGen_User) object).id;
        } else if (object instanceof TLGen_Chat) {
            id = ((TLGen_Chat) object).id;
        }
        id = normalize(id);
        List<String[]> own = id == 0 ? null : s.personButtons.get(id);
        if (own != null) {
            out.addAll(own);
        }
        if (info != null && !s.hideDefaultButton.contains(id)) {
            String level = info.owner ? "owner" : info.kind;
            String[] b = level == null ? null : s.levelButtons.get(level);
            if (b != null && !b[0].isEmpty() && !b[1].isEmpty()) {
                out.add(b);
            }
        }
        return out;
    }

    private static String[] readButton(JSONObject b, String defaultText) {
        if (b == null || !b.optBoolean("show", true)) {
            return null; // кнопку можно скрыть в кабинете флагом show:false
        }
        String text = b.isNull("text") ? b.optString("title", b.optString("name", "")) : b.optString("text");
        text = text.trim();
        String url = b.isNull("url") ? b.optString("link", "") : b.optString("url");
        return button(text, url, defaultText);
    }

    private static String[] button(String text, String url, String defaultText) {
        url = url.trim();
        if (url.isEmpty()) return null;
        if (url.startsWith("@") && url.matches("@[a-zA-Z][a-zA-Z0-9_]{3,31}")) url = "https://t.me/" + url.substring(1);
        if (url.startsWith("t.me/") || url.startsWith("telegram.me/")) url = "https://" + url;
        try {
            java.net.URI uri = java.net.URI.create(url);
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "tg".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null) return null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        if (text.isEmpty()) {
            text = defaultText;
        }
        return new String[]{text, url};
    }

    public static Info infoFor(TLObject object) {
        long id;
        if (object instanceof TLGen_User) {
            id = ((TLGen_User) object).id;
        } else if (object instanceof TLGen_Chat) {
            id = ((TLGen_Chat) object).id;
        } else {
            return null;
        }
        Snapshot s = snapshot;
        id = normalize(id);
        Info info = new Info();
        info.kind = kindOf(s, id);
        info.selfEdit = s.supporterEditing.get(id);
        info.owner = s.owners.contains(id);
        Integer n = s.supporterNo.get(id);
        info.number = n == null ? 0 : n;
        BadgeDTO badge = badgeFor(object);
        Long selfId = object instanceof TLGen_User ? (Long) ((TLGen_User) object).id : object instanceof TLGen_Chat ? (Long) ((TLGen_Chat) object).id : null;
        String own = selfId == null ? null : s.personProject.get(normalize(selfId));
        info.project = own != null ? own : s.project;
        info.text = badge == null ? null : substitute(badge.getText(), object, info);
        return info;
    }

    /**
     * Нажатие на значок: всплывающая подпись с кнопкой «Подробнее», она открывает окно значка.
     * true, если обработали (значок наш).
     */
    public static boolean openBadge(final BaseFragment fragment, final TLObject object) {
        BadgeDTO badge = badgeFor(object);
        Info info = infoFor(object);
        Log.d(TAG, "нажатие на значок: badge=" + (badge != null) + " kind=" + (info == null ? "-" : info.kind));
        if (badge == null || info == null || fragment == null || fragment.getParentActivity() == null) {
            return false;
        }
        if (info.fixedSupporter()) {
            raise(HeartGramSupportBulletin.create(fragment, HeartGramBadgeSheet.title(info),
                    () -> HeartGramBadgeSheet.show(fragment, object)).show());
            return true;
        }
        // The official bulletin has no Details action and bulletins truncate at three lines.
        // Route interactive and multiline badges consistently even on a warm emoji cache.
        if (HeartGramBadgeSheet.opensSupport(fragment, object, info)
                || info.text != null && info.text.indexOf('\n') >= 0
                || !buttonsFor(object, info).isEmpty()) {
            return HeartGramBadgeSheet.show(fragment, object);
        }
        TLRPC.Document document = AnimatedEmojiDrawable.findDocument(UserConfig.selectedAccount, badge.getDocumentId());
        if (document == null) {
            HeartGramBadgeSheet.show(fragment, object);
            return true;
        }
        CharSequence text = TextUtils.isEmpty(info.text)
                ? HeartGramBadgeSheet.title(info)
                : HeartGramMarkup.render(fragment.getParentActivity(), info.text);
        if ("official".equals(info.kind)) {
            // официальный ресурс: только подпись, без «Подробнее»
            org.telegram.ui.Components.Bulletin bulletin = BulletinFactory.of(fragment).createOfficialBadgeBulletin(document, text);
            if (bulletin.getLayout() instanceof org.telegram.ui.Components.Bulletin.LottieLayout layout) {
                alignInlineBadgeEmoji(layout.textView);
            }
            raise(bulletin.show());
            return true;
        }
        raise(BulletinFactory.of(fragment)
                .createEmojiBulletin(document, text,
                        HeartGramLabels.tr("Подробнее", "Details"), () -> HeartGramBadgeSheet.show(fragment, object))
                .show());
        return true;
    }

    private static void alignInlineBadgeEmoji(android.widget.TextView view) {
        CharSequence label = view.getText();
        if (!(label instanceof android.text.Spanned spans) || label.length() > 256
                || spans.nextSpanTransition(-1, label.length(), org.telegram.messenger.Emoji.EmojiSpan.class) == label.length()) return;

        android.graphics.Paint.FontMetricsInt fm = view.getPaint().getFontMetricsInt();
        if (fm.bottom - fm.top <= (fm.descent - fm.ascent) * 1.5f) return;
        // A bottom-aligned ordinary emoji should share the text line, not the font's optional extra padding.
        // Leave styled or replacement runs which may provide their own extents untouched.
        for (android.text.style.MetricAffectingSpan span : spans.getSpans(0, label.length(), android.text.style.MetricAffectingSpan.class)) {
            if (!(span instanceof org.telegram.messenger.Emoji.EmojiSpan)) return;
        }
        android.graphics.Rect ink = new android.graphics.Rect();
        view.getPaint().getTextBounds(label.toString(), 0, label.length(), ink);
        if (ink.top >= fm.ascent && ink.bottom <= fm.descent) {
            view.setIncludeFontPadding(false);
        }
    }

    /** Подпись значка выезжает чуть выше, чтобы пилюля была видна целиком (внизу её закрывает край экрана). */
    private static void raise(org.telegram.ui.Components.Bulletin bulletin) {
        try {
            if (bulletin == null || bulletin.getLayout() == null) {
                return;
            }
            final android.view.View parent = (android.view.View) bulletin.getLayout().getParent();
            if (parent != null && parent.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams) {
                android.view.ViewGroup.MarginLayoutParams lp = (android.view.ViewGroup.MarginLayoutParams) parent.getLayoutParams();
                lp.bottomMargin += AndroidUtilities.dp(12);
                parent.setLayoutParams(lp);
            }
        } catch (Throwable t) {
            Log.w(TAG, "подпись значка: " + t);
        }
    }

    /** Старый вызов: открыть окно значка сразу. */
    public static void openSheet(BaseFragment fragment, TLObject object) {
        BadgeDTO badge = badgeFor(object);
        if (badge == null || fragment == null) {
            return;
        }
        if (HeartGramBadgeSheet.show(fragment, object)) {
            return;
        }
        int account = UserConfig.selectedAccount;
        if (object instanceof TLGen_User) {
            BadgesController.INSTANCE.showBadgeBulletin(fragment, badge, (TLGen_User) object, fragment.getResourceProvider(), account);
        } else if (object instanceof TLGen_Chat) {
            BadgesController.INSTANCE.showBadgeBulletin(fragment, badge, (TLGen_Chat) object, fragment.getResourceProvider(), account);
        }
    }

    /** Номер значка поддержавшего (1, 2, …) или 0, если номера нет. */
    public static int numberOf(long id) {
        Integer n = snapshot.supporterNo.get(normalize(id));
        return n == null ? 0 : n;
    }

    private static void refreshSafely() {
        try {
            refresh();
        } catch (Throwable t) {
            Log.w(TAG, "список не обновился: " + t.getClass().getSimpleName());
        } finally {
            nextRefreshAt = SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(REFRESH_MINUTES);
        }
    }

    private static void refresh() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(BuildConfig.HG_LIST_URL).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "HeartGram/" + BuildConfig.VERSION_NAME + " (Android)");
            if (!etag.isEmpty()) {
                c.setRequestProperty("If-None-Match", etag);
            }
            int code = c.getResponseCode();
            if (code == 304) {
                // A failed Telegram pack request is independent of the HTTP ETag.
                if (retryMissingPacks) rebuild();
                return;
            }
            if (code != 200) {
                Log.w(TAG, "список: ответ " + code);
                return;
            }
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] chunk = new byte[8192];
                for (int n; (n = in.read(chunk)) > 0; ) {
                    buf.write(chunk, 0, n);
                }
            }
            String tag = c.getHeaderField("ETag");
            String body = buf.toString("UTF-8");
            snapshot = parse(new JSONObject(body));
            etag = tag == null ? "" : tag;
            saveCache(body, etag);
        } finally {
            c.disconnect();
        }
        rebuild();
    }

    // ── разбор ──────────────────────────────────────────────────────────────────

    private static Snapshot parse(JSONObject data) {
        Snapshot s = new Snapshot();
        fill(s.clients, data.optJSONArray("clients"));
        fill(s.developers, data.optJSONArray("developers"));
        fill(s.owners, data.optJSONArray("owners"));
        fill(s.official, data.optJSONArray("official"));
        fill(s.supporters, data.optJSONArray("supporters"));
        JSONObject no = data.optJSONObject("supporterNo");
        if (no != null) {
            for (Iterator<String> it = no.keys(); it.hasNext(); ) {
                String k = it.next();
                Long id = idOf(k);
                if (id != null) {
                    s.supporterNo.put(id, no.optInt(k, 0));
                }
            }
        }
        readStrings(s.emoji, data.optJSONObject("emoji"));
        String project = data.optString("project", "").trim();
        if (!project.isEmpty()) {
            s.project = project;
        }
        readPeerStrings(s.customEmoji, data.optJSONObject("customEmoji"));
        s.badgeEmojiRefs.addAll(s.emoji.values());
        s.badgeEmojiRefs.addAll(s.customEmoji.values());
        JSONObject secret = unseal(data.optString("sealed", ""));
        // кнопки уровня: buttons[уровень] = {text, url, show?}
        String open = HeartGramLabels.tr("Открыть", "Open");
        JSONObject levels = secret.optJSONObject("buttons");
        if (levels != null) {
            for (Iterator<String> it = levels.keys(); it.hasNext(); ) {
                String level = it.next();
                String[] b = readButton(levels.optJSONObject(level), open);
                if (b != null) {
                    s.levelButtons.put(level, b);
                }
            }
        }
        // свои данные человека: extras[id] = {project?, buttons?: [{text,url,show?}], buttonText?, buttonUrl?}
        JSONObject extras = secret.optJSONObject("extras");
        if (extras != null) {
            for (Iterator<String> it = extras.keys(); it.hasNext(); ) {
                String k = it.next();
                Long id = idOf(k);
                JSONObject e = extras.optJSONObject(k);
                if (id == null || e == null) {
                    continue;
                }
                String personName = e.optString("project", "").trim();
                if (e.opt("selfEdit") instanceof Boolean editable) {
                    s.supporterEditing.put(id, editable);
                }
                if (e.optBoolean("hideDefaultButton", false)) s.hideDefaultButton.add(id);
                if (!personName.isEmpty()) {
                    s.personProject.put(id, personName);
                }
                List<String[]> list = new ArrayList<>();
                String fallback = personName.isEmpty() ? open : personName;
                JSONArray arr = e.optJSONArray("buttons");
                for (int i = 0; arr != null && i < arr.length(); i++) {
                    String[] b = readButton(arr.optJSONObject(i), fallback);
                    if (b != null) {
                        list.add(b);
                    }
                }
                if (list.isEmpty() && arr == null) { // старый формат: одна кнопка
                    String[] legacy = button(e.optString("buttonText", "").trim(), e.optString("buttonUrl", ""), fallback);
                    if (legacy != null) list.add(legacy);
                }
                if (!list.isEmpty()) {
                    s.personButtons.put(id, list);
                }
            }
        }
        JSONObject support = secret.optJSONObject("support");
        if (support != null) {
            s.supportNote = support.optString("note", "");
            s.supportAmount = support.optString("amount", "").trim();
            s.supportAmountRub = support.optDouble("amountRub", 0);
            s.supportContact = support.optString("contact", "").trim();
            JSONObject prices = support.optJSONObject("prices");
            if (prices != null) {
                s.priceSupporter = prices.optDouble("supporter", 300);
                s.priceCool = prices.optDouble("cool", 3000);
                String cur = prices.optString("currency", "").trim();
                if (!cur.isEmpty()) {
                    s.currency = cur;
                }
            }
            s.tonRub = support.optDouble("tonRub", 0);
            JSONArray items = support.optJSONArray("items");
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it == null) {
                    continue;
                }
                String name = it.optString("name", it.optString("title", ""));
                String details = it.optString("details", it.optString("value", it.optString("address", "")));
                String url = it.optString("url", it.optString("link", ""));
                String emoji = it.optString("emoji", it.optString("emojiId", it.optString("icon", "")));
                if (!name.isEmpty()) {
                    s.support.add(new String[]{name, details, url, emoji});
                }
            }
        }
        JSONObject trust = secret.optJSONObject("trust");
        JSONArray sources = trust == null ? null : trust.optJSONArray("sources");
        if (sources != null) {
            for (int i = 0; i < sources.length(); i++) {
                Object o = sources.opt(i);
                Long id = idOf(o instanceof JSONObject ? ((JSONObject) o).opt("id") : o);
                if (id != null) {
                    s.trusted.add(id);
                }
            }
        }
        s.trusted.addAll(s.official);
        s.trusted.addAll(s.developers);
        s.trusted.addAll(s.owners);
        JSONObject custom = secret.has("custom") ? secret.optJSONObject("custom") : data.optJSONObject("custom");
        readPeerStrings(s.customText, custom);
        return s;
    }

    private static void fill(Set<Long> out, JSONArray arr) {
        if (arr == null) {
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            Long id = idOf(arr.opt(i));
            if (id != null) {
                out.add(id);
            }
        }
    }

    private static void readStrings(Map<String, String> out, JSONObject obj) {
        if (obj == null) {
            return;
        }
        for (Iterator<String> it = obj.keys(); it.hasNext(); ) {
            String k = it.next();
            String v = obj.optString(k, "").trim();
            if (!v.isEmpty()) {
                out.put(k, v);
            }
        }
    }

    private static void readPeerStrings(Map<Long, String> out, JSONObject obj) {
        if (obj == null) {
            return;
        }
        for (Iterator<String> it = obj.keys(); it.hasNext(); ) {
            String k = it.next();
            Long id = idOf(k);
            String v = obj.optString(k, "").trim();
            if (id != null && !v.isEmpty()) {
                out.put(id, v);
            }
        }
    }

    /** Id из списка: у людей положительный, у каналов и чатов отрицательный (иногда с префиксом -100). */
    private static Long idOf(Object o) {
        if (o == null) {
            return null;
        }
        try {
            return normalize(Long.parseLong(String.valueOf(o).trim()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Один и тот же канал: -100123… и -123… и 123…; ключ — положительный id объекта в Telegram. */
    private static long normalize(long id) {
        long abs = Math.abs(id);
        if (abs > 1_000_000_000_000L) {
            abs -= 1_000_000_000_000L;
        }
        return abs;
    }

    /** AES-256-GCM: base64(iv 12 байт | шифртекст | тег 16 байт); ключ 32 байта в hex задаётся при сборке. */
    private static JSONObject unseal(String sealed) {
        String hex = BuildConfig.HG_SEAL_KEY;
        if (TextUtils.isEmpty(sealed) || TextUtils.isEmpty(hex) || hex.length() != 64) {
            return new JSONObject();
        }
        byte[] key = new byte[32];
        try {
            byte[] raw = Base64.decode(sealed, Base64.DEFAULT);
            if (raw.length < 12 + 16) {
                return new JSONObject();
            }
            for (int i = 0; i < 32; i++) {
                key[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, raw, 0, 12));
            byte[] plain = cipher.doFinal(raw, 12, raw.length - 12);
            return new JSONObject(new String(plain, StandardCharsets.UTF_8));
        } catch (Throwable t) {
            Log.w(TAG, "закрытая часть не расшифровалась: " + t.getClass().getSimpleName());
            return new JSONObject();
        } finally {
            java.util.Arrays.fill(key, (byte) 0);
        }
    }

    // ── сборка значков ──────────────────────────────────────────────────────────

    /** Кладёт значки в {@link ApiBadgeSource}. Значки, чьё эмодзи ещё грузится, появятся после загрузки. */
    private static void rebuild() {
        Snapshot s = snapshot;
        ApiBadgeSource source = BadgesController.INSTANCE.getApiBadgeSource();
        Map<Long, BadgeInfo> next = new HashMap<>();
        retryMissingPacks = false;
        unresolvedPacks.clear();

        Set<Long> all = new HashSet<>();
        all.addAll(s.clients);
        all.addAll(s.supporters);
        all.addAll(s.official);
        all.addAll(s.developers);
        all.addAll(s.owners);
        for (Long id : all) {
            String kind = kindOf(s, id);
            String ref = emojiRef(s, kind, id);
            if (ref.isEmpty()) {
                continue;
            }
            long doc = documentId(ref);
            if (doc == 0) {
                if (ref.indexOf('/') >= 0) unresolvedPacks.add(ref);
                continue;
            }
            String text = s.customText.get(id);
            ProfileStatus status = "developer".equals(kind) ? ProfileStatus.DEVELOPER
                    : "supporter".equals(kind) ? ProfileStatus.SUPPORTER : ProfileStatus.DEFAULT;
            next.put(id, new BadgeInfo(new BadgeDTO(doc, TextUtils.isEmpty(text) ? null : text), status, false));
        }

        // сначала новые значки, потом убираем пропавшие: список не мигает пустым
        for (Map.Entry<Long, BadgeInfo> e : next.entrySet()) {
            source.put(e.getKey(), e.getValue());
        }
        for (Long old : lastIds) {
            if (!next.containsKey(old)) {
                source.put(old, null);
            }
        }
        lastIds = new HashSet<>(next.keySet());
        redraw();
    }

    /** Старший значок важнее: создатель и разработчик, затем официальный ресурс, поддержавший, клиент. */
    private static String kindOf(Snapshot s, long id) {
        if (s.developers.contains(id) || s.owners.contains(id)) {
            return "developer";
        }
        if (s.official.contains(id)) {
            return "official";
        }
        if (s.supporters.contains(id)) {
            return "supporter";
        }
        return "client";
    }

    private static String emojiRef(Snapshot s, String kind, long id) {
        String own = s.customEmoji.get(id);
        if (own != null && !own.isEmpty()) {
            return own;
        }
        String owner = s.emoji.get("owner");
        if (owner != null && "developer".equals(kind) && s.owners.contains(id)) {
            return owner;
        }
        String v = s.emoji.get(kind);
        if (v == null && "developer".equals(kind)) {
            v = DEV_EMOJI_ID;
        }
        return v == null ? "" : v.trim();
    }

    static long numericDocument(String ref) {
        return ref != null && DOCUMENT_REF.matcher(ref).matches() ? parseNumericDocument(ref) : 0;
    }

    private static long parseNumericDocument(String ref) {
        try {
            return Long.parseLong(ref);
        } catch (NumberFormatException ignored) {
            return 0; // A document id outside long must not abort the sheet or a list refresh.
        }
    }

    /** Цифры — id документа, «набор/номер» — документ из набора (грузится один раз). 0 — пока неизвестно. */
    private static long documentId(String ref) {
        if (DOCUMENT_REF.matcher(ref).matches()) return parseNumericDocument(ref);
        Long cached = packDocuments.get(ref);
        if (cached != null) {
            return Math.max(cached, 0L);
        }
        Matcher m = PACK_REF.matcher(ref);
        if (!m.matches()) {
            packDocuments.put(ref, 0L);
            return 0;
        }
        final long ticket = packRequest.decrementAndGet();
        Long existing = packDocuments.putIfAbsent(ref, ticket);
        if (existing != null) return Math.max(existing, 0L);
        // Never poll/reload the entire dialog list while offline. A missing
        // reply becomes eligible for retry at the next normal refresh.
        executor.schedule(() -> {
            if (packDocuments.remove(ref, ticket) && unresolvedPacks.contains(ref)) retryMissingPacks = true;
        }, 90, TimeUnit.SECONDS);
        final int number = Integer.parseInt(m.group(2));
        TLMethod_messages_getStickerSet req = new TLMethod_messages_getStickerSet();
        TLGen_InputStickerSet_inputStickerSetShortName shortName = new TLGen_InputStickerSet_inputStickerSetShortName();
        shortName.short_name = m.group(1);
        req.stickerset = shortName;
        req.hash = 0;
        final int account = UserConfig.selectedAccount;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (!(response instanceof TLRPC.messages_StickerSet)) return;
            List<TLRPC.Document> docs = ((TLRPC.messages_StickerSet) response).documents;
            long found = docs != null && number >= 1 && number <= docs.size() ? docs.get(number - 1).id : 0L;
            if (packDocuments.replace(ref, ticket, found) && found > 0 && rebuildQueued.compareAndSet(false, true)) {
                // Pack documents are public and shared by all accounts. Combine a
                // burst of replies into one list rebuild on the existing worker.
                executor.schedule(() -> {
                    rebuildQueued.set(false);
                    for (String needed : unresolvedPacks) {
                        Long ready = packDocuments.get(needed);
                        if (ready != null && ready > 0) {
                            rebuild();
                            break;
                        }
                    }
                }, 100, TimeUnit.MILLISECONDS);
            }
        });
        return 0;
    }

    private static void redraw() {
        AndroidUtilities.runOnUIThread(() -> {
            try {
                NotificationCenter center = NotificationCenter.getInstance(UserConfig.selectedAccount);
                center.postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL);
                // список чатов пересобирает ячейки только по этому событию: без него значок появлялся после входа в чат
                center.postNotificationName(NotificationCenter.dialogsNeedReload, true);
                Log.d(TAG, "перерисовка: clients=" + snapshot.clients.size() + " dev=" + snapshot.developers.size()
                        + " official=" + snapshot.official.size() + " supporters=" + snapshot.supporters.size());
            } catch (Throwable t) {
                Log.w(TAG, "перерисовка: " + t.getClass().getSimpleName());
            }
        });
    }
}
