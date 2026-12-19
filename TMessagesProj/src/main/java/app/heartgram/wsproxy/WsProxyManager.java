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
    public static String label() { return labels()[mode()]; }
    public static void show(BaseFragment host, Runnable update) {
        host.showDialog(new AlertDialog.Builder(host.getParentActivity(),host.getResourceProvider())
            .setTitle("WebSocket").setItems(labels(), (d,i) -> {
                if (i < 3) {
                    p().edit().putInt("ws_mode",i).apply();
                    apply();
                    update.run();
                    return;
                }
                android.widget.EditText field = new android.widget.EditText(host.getParentActivity());
                field.setText(relay());
                field.setHint("example.org");
                field.setSingleLine(true);
                AndroidUtilities.runOnUIThread(() -> host.showDialog(new AlertDialog.Builder(host.getParentActivity(),host.getResourceProvider())
                    .setTitle(labels()[3]).setMessage(tr("Домен для kws2.example.org — example.org. Очистите поле для отключения.","For kws2.example.org enter example.org. Clear to disable."))
                    .setView(field).setPositiveButton("OK",(dialog,which)->{
                        String domain = field.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
                        if (!domain.isEmpty() && (!android.util.Patterns.DOMAIN_NAME.matcher(domain).matches() || android.util.Patterns.IP_ADDRESS.matcher(domain).matches())) {
                            android.widget.Toast.makeText(field.getContext(),tr("Проверьте домен","Invalid domain"),0).show();
                            return;
                        }
                        p().edit().putString("hgws_relay",domain).apply();
                        apply();
                    }).create()));
            }).create());
    }
    private static boolean owned() {
        SharedConfig.ProxyInfo c = SharedConfig.currentProxy;
        return c != null && (c.address+":"+c.port+":"+c.secret).equals(p().getString(K_REGISTERED,null));
    }
    private static boolean running;
    private static void startProxy() {
        if (running || mode()==0 || SharedConfig.isProxyEnabled() && !owned()) return;
        int local = WsProxy.start(port());
        if (local <= 0) return;
        running = true;
        p().edit().putInt(K_PORT,local).apply();
        register(local,true);
        if (mode()==1) AndroidUtilities.runOnUIThread(timeout,25000);
    }
    private static void stopProxy() {
        AndroidUtilities.cancelRunOnUIThread(timeout);
        running = false;
        if (owned() && SharedConfig.isProxyEnabled()) register(port(),false);
        WsProxy.stop();
    }
    private static final Runnable timeout = () -> {
        if (running && mode()==1 && ConnectionsManager.getInstance(UserConfig.selectedAccount).getConnectionState()!=ConnectionsManager.ConnectionStateConnected) stopProxy();
    };
    private static final Runnable connect = () -> {
        if (mode()==1 && ConnectionsManager.getInstance(UserConfig.selectedAccount).getConnectionState()==ConnectionsManager.ConnectionStateConnecting) startProxy();
    };
    public static void connectionChanged(int account,int state) {
        if (account!=UserConfig.selectedAccount || mode()!=1) return;
        AndroidUtilities.cancelRunOnUIThread(connect);
        if (running && (state==ConnectionsManager.ConnectionStateConnectingToProxy || state==ConnectionsManager.ConnectionStateConnected)) {
            AndroidUtilities.cancelRunOnUIThread(timeout);
            if (state!=ConnectionsManager.ConnectionStateConnected) AndroidUtilities.runOnUIThread(timeout,25000);
        }
        if (!running && state==ConnectionsManager.ConnectionStateConnecting) AndroidUtilities.runOnUIThread(connect,12000);
    }
    public static void onAppStart() {
        HeartGramPrefs.removeRetiredProxy();
        if (mode()!=0 || p().contains(K_REGISTERED)) AndroidUtilities.runOnUIThread(WsProxyManager::apply);
    }
    private static void apply() {
        SharedConfig.loadProxyList();
        AndroidUtilities.cancelRunOnUIThread(connect);
        stopProxy();
        if (mode()==2) startProxy();
        else if (mode()==1) connectionChanged(UserConfig.selectedAccount,ConnectionsManager.getInstance(UserConfig.selectedAccount).getConnectionState());
    }

    private static String entryKey(int port) {
        return "127.0.0.1:" + port + ":" + clientSecret();
    }

    /** Добавляет (и включает) или выключает наш прокси в списке прокси клиента. */
    private static void register(final int port, final boolean on) {
        try {
                SharedConfig.loadProxyList();
                String previous = p().getString(K_REGISTERED, null);
                String current = entryKey(port);
                // убираем старые записи (другой порт или секрет)
                for (SharedConfig.ProxyInfo info : new ArrayList<>(SharedConfig.proxyList)) {
                    String key = info.address + ":" + info.port + ":" + info.secret;
                    if (previous != null && key.equals(previous) && !key.equals(current)) {
                        if (SharedConfig.currentProxy == info) {
                            SharedConfig.setProxyEnable(false);
                        }
                        SharedConfig.deleteProxy(info);
                    }
                }
                if (on) {
                    SharedConfig.ProxyInfo info = SharedConfig.addProxy(new SharedConfig.ProxyInfo("127.0.0.1", port, "", "", clientSecret()));
                    SharedConfig.setCurrentProxy(info);
                    p().edit().putString(K_REGISTERED, current).apply();
                } else {
                    SharedConfig.ProxyInfo cur = SharedConfig.currentProxy;
                    if (cur != null && current.equals(cur.address + ":" + cur.port + ":" + cur.secret)) {
                        SharedConfig.setProxyEnable(false);
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "запись о прокси: " + t);
            }
    }
}
