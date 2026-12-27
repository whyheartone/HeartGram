package app.heartgram.wsproxy;

import android.content.SharedPreferences;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.messenger.UserConfig;
import static app.heartgram.HeartGramLabels.tr;
import android.util.Log;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.SharedConfig;

import java.security.SecureRandom;
import java.util.ArrayList;

import app.heartgram.HeartGramPrefs;

/**
 * Включение и настройки обхода блокировок: локальный WebSocket-прокси (см. {@link WsProxy}) и запись о нём
 * в списке прокси клиента (127.0.0.1, свой секрет). Выключено, пока человек сам не включит.
 */
public final class WsProxyManager {

    private static final String TAG = "HeartGramWsProxy";
    private static final String K_PORT="hgws_port", K_SECRET="hgws_secret", K_REGISTERED="hgws_registered";
    private static SharedPreferences p() { return HeartGramPrefs.prefs(); }
    static int port() { return p().getInt(K_PORT, 14430); }
    static boolean fronting() { return false; }
    static boolean tcpFallback() { return false; }
    static String dcOverride(int dc) { return null; }
    static String relay() { return p().getString("hgws_relay", ""); }
    static boolean cloudflare() { return !relay().isEmpty(); }

    /** Секрет прокси: 16 случайных байт, создаются один раз на установку. */
    public static String secretHex() {
        String s = p().getString(K_SECRET, null);
        if (s == null || s.length() != 32) {
            byte[] b = new byte[16];
            new SecureRandom().nextBytes(b);
            s = toHex(b);
            p().edit().putString(K_SECRET, s).apply();
        }
        return s;
    }

    static byte[] secretBytes() {
        String h = secretHex();
        byte[] b = new byte[16];
        for (int i = 0; i < 16; i++) {
            b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }

    private static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            sb.append(String.format("%02x", x & 0xFF));
        }
        return sb.toString();
    }

    /** Строка секрета для клиента: «dd» + секрет, режим с добавлением случайных байт. */
    private static String clientSecret() {
        return "dd" + secretHex();
    }

    /** При запуске приложения: если обход был включён, поднимаем прокси раньше, чем клиент начнёт подключаться. */
    private static int mode() { return p().getInt("ws_mode",0); }
    private static String[] labels() {
        return new String[]{tr("Выключен","Off"),tr("Авто","Auto"),tr("Всегда","Always"),tr("Свой ретранслятор","Custom relay")};
    }
    public static String label() {
        if (mode()==0) return labels()[0];
        if (SharedConfig.isProxyEnabled()) return tr("Ручной прокси","Manual proxy");
        if (error!=null) return error;
        if (bound==0) return labels()[mode()] + tr(" · ожидание"," · waiting");
        return labels()[mode()] + (WsProxy.active.get()>0 ? tr(" · подключён"," · connected") : tr(" · подключение"," · connecting"));
    }
    public static void show(BaseFragment host, Runnable update) {
        show(host, null, update);
    }

    public static void show(BaseFragment host, android.view.View row, Runnable update) {
        if (host.getParentActivity() == null) return;
        java.util.function.IntConsumer select = i -> {
            if (i < 3) {
                p().edit().putInt("ws_mode",i).apply();
                apply();
                update.run();
                return;
            }
            android.widget.EditText field = new android.widget.EditText(host.getParentActivity());
            field.setTypeface(org.telegram.messenger.AndroidUtilities.regular());
            field.setText(relay());
            field.setHint("wss://{kws}.example.org/apiws");
            field.setSingleLine(true);
            AndroidUtilities.runOnUIThread(() -> host.showDialog(new AlertDialog.Builder(host.getParentActivity(),host.getResourceProvider())
                .setTitle(labels()[3]).setMessage(tr("Домен или wss://host:443/path с {dc} и {kws}. Пусто — без ретранслятора.","Domain or wss://host:443/path with {dc} and {kws}. Clear to disable."))
                .setView(field).setPositiveButton("OK",(dialog,which)->{
                    String domain = field.getText().toString().trim();
                    if (!domain.isEmpty() && Relay.parse(domain,2,false)==null) {
                        android.widget.Toast.makeText(field.getContext(),tr("Проверьте домен","Invalid domain"),0).show();
                        return;
                    }
                    p().edit().putString("hgws_relay",domain).apply();
                    apply();
                    update.run();
                }).create()));
        };
        if (row != null && row.isAttachedToWindow()) {
            app.exteraless.appearance.GlassMenuHelper.showChoices(host, row, labels(), mode(), select, false);
        } else {
            host.showDialog(new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                    .setTitle("WebSocket · " + label()).setItems(labels(), (d, i) -> select.accept(i)).create());
        }
    }
    private static boolean owned() {
        SharedConfig.ProxyInfo c = SharedConfig.currentProxy;
        return c != null && (c.address+":"+c.port+":"+c.secret).equals(p().getString(K_REGISTERED,null));
    }

    private static volatile int bound;
    private static boolean scheduled;
    private static long retryAt;
    private static String error;
    private static final Runnable connect = () -> {
        scheduled = false;
        if (mode()==1 && !SharedConfig.isProxyEnabled() && connecting()) startProxy();
    };
    private static final Runnable release = () -> {
        if (mode()==1 && bound!=0 && connecting()) {
            retryAt = android.os.SystemClock.elapsedRealtime()+30000;
            stopProxy();
            evaluate();
        }
    };
    private static boolean connecting() {
        int state = ConnectionsManager.getInstance(UserConfig.selectedAccount).getConnectionState();
        return state == ConnectionsManager.ConnectionStateConnecting || state == ConnectionsManager.ConnectionStateConnectingToProxy;
    }
    private static void route(int port) {
        bound = port;
        String secret = port>0 ? clientSecret() : "";
        for (int i=0;i<UserConfig.MAX_ACCOUNT_COUNT;i++) {
            if (i==UserConfig.selectedAccount || UserConfig.getInstance(i).isClientActivated()) {
                ConnectionsManager.native_setProxySettings(i,port>0?"127.0.0.1":"",port>0?port:1080,"","",secret);
            }
        }
    }
    private static void startProxy() {
        if (bound!=0 || mode()==0 || SharedConfig.isProxyEnabled()) return;
        int local = WsProxy.start(port());
        if (local <= 0) {
            error = tr("Не удалось открыть локальный порт","Cannot open local port");
            return;
        }
        error = null;
        p().edit().putInt(K_PORT,local).apply();
        route(local);
        if (mode()==1) AndroidUtilities.runOnUIThread(release,25000);
    }
    private static void stopProxy() {
        AndroidUtilities.cancelRunOnUIThread(connect);
        AndroidUtilities.cancelRunOnUIThread(release);
        scheduled = false;
        if (bound==0) return;
        if (!SharedConfig.isProxyEnabled()) route(0);
        bound = 0;
        WsProxy.stop();
    }
    private static void evaluate() {
        if (SharedConfig.isProxyEnabled() || mode()==0) { stopProxy(); return; }
        if (mode()==2) { startProxy(); return; }
        if (!connecting()) {
            AndroidUtilities.cancelRunOnUIThread(connect);
            AndroidUtilities.cancelRunOnUIThread(release);
            scheduled = false;
        } else if (bound==0 && !scheduled) {
            scheduled = true;
            AndroidUtilities.runOnUIThread(connect,Math.max(5000, retryAt-android.os.SystemClock.elapsedRealtime()));
        } else if (bound!=0) {
            AndroidUtilities.cancelRunOnUIThread(release);
            AndroidUtilities.runOnUIThread(release,25000);
        }
    }
    public static void connectionChanged(int account,int state) {
        if (account==UserConfig.selectedAccount && mode()==1) evaluate();
    }
    public static void networkChanged() {
        if (mode()!=0) AndroidUtilities.runOnUIThread(WsProxyManager::apply);
    }
    public static void onAppStart() {
        HeartGramPrefs.removeRetiredProxy();
        AndroidUtilities.runOnUIThread(() -> {
            if (p().contains(K_REGISTERED)) {
                SharedConfig.loadProxyList();
                String key = p().getString(K_REGISTERED,"");
                for (SharedConfig.ProxyInfo info : new ArrayList<>(SharedConfig.proxyList)) {
                    if (key.equals(info.address+":"+info.port+":"+info.secret)) {
                        if (owned()) SharedConfig.setProxyEnable(false);
                        SharedConfig.deleteProxy(info);
                    }
                }
                p().edit().remove(K_REGISTERED).apply();
            }
            if (mode()!=0) evaluate();
        });
    }
    private static void apply() {
        retryAt = 0;
        stopProxy();
        evaluate();
    }
}
