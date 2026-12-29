package app.heartgram.badges;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Log;

import org.json.JSONObject;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Клиент HeartGram API для правки своего значка: HTTP, токены (по одному на аккаунт) и вход.
 * Адрес берётся из адреса списка значков, заданного при сборке, в коде его нет.
 */
final class HeartGramApi {

    private static final String TAG = "HeartGramApi";
    private static final String PREFS = "heartgram_badge_auth";

    /** Все сетевые вызовы идут сюда, не в поток интерфейса. */
    static final ScheduledExecutorService io = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "HeartGramApi");
        t.setDaemon(true);
        return t;
    });

    /** Ответ сервера: код (0 — нет связи) и тело. */
    static final class Response {
        final int code;
        final String body;

        Response(int code, String body) {
            this.code = code;
            this.body = body;
        }

        JSONObject json() {
            try {
                return new JSONObject(body);
            } catch (Throwable t) {
                return new JSONObject();
            }
        }

        boolean ok() {
            return code == 200;
        }

        boolean temporary() {
            return code <= 0 || code == 408 || code >= 500 && code < 600;
        }

        String token() {
            if (!ok()) return "";
            Object token = json().opt("token");
            return token instanceof String value ? value.trim() : "";
        }
    }

    // Bind every stage of one editor session to the same slot AND Telegram
    // user. The selected tab can change, or a slot can be reused after logout.
    final int account;
    final long userId;
    private final Context app;

    HeartGramApi(Context context, int account) {
        this.app = context.getApplicationContext();
        this.account = account;
        this.userId = UserConfig.getInstance(account).getClientUserId();
    }

    boolean isCurrent() {
        return userId > 0 && UserConfig.selectedAccount == account
                && UserConfig.getInstance(account).getClientUserId() == userId;
    }

    static boolean configured() {
        return !TextUtils.isEmpty(base());
    }

    private static String base() {
        try {
            URL u = new URL(BuildConfig.HG_LIST_URL);
            return u.getProtocol() + "://" + u.getAuthority();
        } catch (Throwable t) {
            return "";
        }
    }

    // Only retry reads. A lost POST response may have already consumed a link code.
    void read(String path, String token, Consumer<Response> done) {
        io.execute(() -> {
            Response first = call("GET", path, token, null);
            if (!isCurrent()) return;
            if (first.temporary() && !"not_configured".equals(first.json().optString("error"))) {
                io.schedule(() -> {
                    if (!isCurrent()) return;
                    Response second = call("GET", path, token, null);
                    if (isCurrent()) done.accept(second);
                }, 600, TimeUnit.MILLISECONDS);
            } else {
                done.accept(first);
            }
        });
    }

    Response call(String method, String path, String token, JSONObject body) {
        if (!isCurrent()) return new Response(0, "");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base() + path).openConnection();
            c.setRequestMethod(method);
            boolean read = "GET".equals(method);
            c.setConnectTimeout(read ? 5000 : 10000);
            c.setReadTimeout(read ? 8000 : 15000);
            c.setRequestProperty("Accept", "application/json");
            if (token != null) {
                c.setRequestProperty("Authorization", "Bearer " + token);
            }
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream o = c.getOutputStream()) {
                    o.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
            } else if ("POST".equals(method)) {
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(0);
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            if (in != null) {
                try (InputStream i = in) {
                    byte[] chunk = new byte[4096];
                    for (int n; (n = i.read(chunk)) > 0; ) {
                        buf.write(chunk, 0, n);
                    }
                }
            }
            if (!isCurrent()) return new Response(0, "");
            android.util.Log.d("HeartGramApi", method + " " + path + " -> " + code + " (" + buf.size() + " байт)");
            return new Response(code, buf.toString("UTF-8"));
        } catch (Throwable t) {
            android.util.Log.w("HeartGramApi", method + " " + path + " не удалось: " + t);
            return new Response(0, t.getClass().getSimpleName());
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    // ── токены: по одному на аккаунт Telegram ───────────────────────────────────

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    String token() {
        return isCurrent() ? prefs(app).getString("token_" + userId, null) : null;
    }

    void saveToken(String token) {
        if (isCurrent()) prefs(app).edit().putString("token_" + userId, token).apply();
    }

    void clearToken(String expected) {
        // A late 401 must not remove a newer session for this user.
        if (expected != null && expected.equals(token())) prefs(app).edit().remove("token_" + userId).apply();
    }

    /** Случайный секрет устройства: по нему сервер привязывает телефон. */
    static String hwid(Context c) {
        SharedPreferences p = prefs(c);
        String v = p.getString("hwid", null);
        if (v == null) {
            byte[] raw = new byte[24];
            new SecureRandom().nextBytes(raw);
            v = Base64.encodeToString(raw, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            p.edit().putString("hwid", v).apply();
        }
        return v;
    }

    // ── вход по подписи Telegram (мини-приложение бота без показа окна) ─────────

    private TLObject ask(TLObject request) throws Exception {
        if (!isCurrent()) return null;
        final TLObject[] out = new TLObject[1];
        final CountDownLatch latch = new CountDownLatch(1);
        ConnectionsManager manager = ConnectionsManager.getInstance(account);
        int requestId = manager.sendRequest(request, (response, error) -> {
            out[0] = error == null ? response : null;
            latch.countDown();
        });
        if (!latch.await(20, TimeUnit.SECONDS)) {
            manager.cancelRequest(requestId, true);
            throw new RuntimeException("Telegram не ответил");
        }
        return isCurrent() ? out[0] : null;
    }

    /** initData мини-приложения бота или null. */
    String initData(JSONObject config) {
        try {
            if (config.isNull("botUsername") || config.isNull("webAppUrl")) return null;
            String bot = config.optString("botUsername"), url = config.optString("webAppUrl");
            if (bot.isEmpty() || url.isEmpty()) return null;
            TLRPC.TL_contacts_resolveUsername resolve = new TLRPC.TL_contacts_resolveUsername();
            resolve.username = bot;
            TLObject peer = ask(resolve);
            if (!(peer instanceof TLRPC.TL_contacts_resolvedPeer)) {
                return null;
            }
            TLRPC.TL_contacts_resolvedPeer resolved = (TLRPC.TL_contacts_resolvedPeer) peer;
            if (resolved.users == null || resolved.users.isEmpty()) {
                return null;
            }
            TLRPC.InputUser botUser = MessagesController.getInstance(account).getInputUser(resolved.users.get(0));
            // 1) главное мини-приложение бота (BotFather: Configure Mini App): адрес задаётся у бота
            TLRPC.TL_messages_requestMainWebView main = new TLRPC.TL_messages_requestMainWebView();
            main.peer = MessagesController.getInstance(account).getInputPeer(resolved.users.get(0).id);
            main.bot = botUser;
            main.platform = "android";
            TLObject res = ask(main);
            if (!(res instanceof TLRPC.TL_webViewResultUrl) && !(res instanceof TLRPC.TL_simpleWebViewResultUrl)) {
                // 2) кнопка меню бота с тем же адресом
                TLRPC.TL_messages_requestSimpleWebView web = new TLRPC.TL_messages_requestSimpleWebView();
                web.bot = botUser;
                web.url = url;
                web.platform = "android";
                web.flags |= 8;
                res = ask(web);
                if (!(res instanceof TLRPC.TL_webViewResultUrl) && !(res instanceof TLRPC.TL_simpleWebViewResultUrl)) {
                    return null;
                }
            }
            String link = res instanceof TLRPC.TL_simpleWebViewResultUrl
                    ? ((TLRPC.TL_simpleWebViewResultUrl) res).url : ((TLRPC.TL_webViewResultUrl) res).url;
            int i = link == null ? -1 : link.indexOf("tgWebAppData=");
            if (i < 0) {
                return null;
            }
            String d = link.substring(i + "tgWebAppData=".length());
            int amp = d.indexOf("&tgWebApp");
            if (amp > 0) {
                d = d.substring(0, amp);
            }
            return URLDecoder.decode(d, "UTF-8");
        } catch (Throwable t) {
            Log.w(TAG, "initData: " + t.getClass().getSimpleName());
            return null;
        }
    }
}
