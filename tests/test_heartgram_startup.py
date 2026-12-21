"""Cold startup and network-change routing with ten slots and a simulated Android 7 manager."""
from pathlib import Path
import subprocess

ROOT = Path("TMessagesProj/src/main/java/org/telegram")
BASE = ROOT / "messenger"


def part(src, start, end):
    return src[src.index(start):src.index(end, src.index(start))]


def test_network_fanout_and_account_reuse(tmp_path):
    app = (BASE / "ApplicationLoader.java").read_text()
    downloads = (BASE / "DownloadController.java").read_text()
    files = (BASE / "FileLoader.java").read_text()
    login = (ROOT / "ui/LoginActivity.java").read_text()
    code = "\n".join((
        part(app, "private static void initAccountServices()", "public ApplicationLoader()"),
        part(app, "private static final Runnable refreshNetwork", "private static final PushRecoveryPolicy"),
        part(app, "private static void scheduleNetworkRefresh()", "private static long lastNetworkCheck"),
        part(app, "private static void ensureCurrentNetworkGet(boolean force)", "public static boolean isRoaming()"),
        part(app, "public static int getAutodownloadNetworkType()", "public static int getCurrentNetworkType()"),
    )).replace("@NonNull ", "")
    change = part(files, "static void onNetworkChangedIfLoaded(", "public void onNetworkChanged(")
    config = part(downloads, "public void loadAutoDownloadConfig(", "public Preset getCurrentMobilePreset(")
    cleanup = part(downloads, "static void onAccountCleanup(", "public void cleanup()")
    assert "registerReceiver(networkStateReceiver" not in downloads
    assert login.index("final DownloadController downloads =") < login.index("setCurrentUser(res.user)") < login.index("downloads.loadAutoDownloadConfig(true);")
    runner = tmp_path / "Regression.java"
    runner.write_text("""
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
class Regression {
    static class WsProxyManager { static void networkChanged() {} }
    static class Build { static class VERSION { static int SDK_INT=24; } static class VERSION_CODES { static int N=24; } }
    static class SystemClock { static long now = 10000; static long elapsedRealtime(){return now;} }
    static class Network {}
    static class NetworkInfo { int getType(){return 1;} boolean isRoaming(){return false;} }
    static class NetworkCapabilities {
        static int NET_CAPABILITY_NOT_METERED=1,NET_CAPABILITY_VALIDATED=2,TRANSPORT_VPN=3;
        boolean free;
        boolean hasCapability(int id){return id==2 || free;}
        boolean hasTransport(int id){return false;}
    }
    static class ConnectivityManager {
        static int TYPE_WIFI=1,TYPE_ETHERNET=9;
        boolean metered;
        int listeners, reads;
        static class NetworkCallback {
            public void onAvailable(Network n) {}
            public void onLost(Network n) {}
            public void onCapabilitiesChanged(Network n,NetworkCapabilities c){}
        }
        NetworkInfo getActiveNetworkInfo(){return new NetworkInfo();}
        boolean isActiveNetworkMetered(){reads++;return metered;}
        void registerDefaultNetworkCallback(NetworkCallback c){listeners++;}
    }
    static class StatsController { static int TYPE_MOBILE=0, TYPE_WIFI=1, TYPE_ROAMING=2; }
    static class Context { static final String CONNECTIVITY_SERVICE="network"; Object getSystemService(String key){return connectivityManager;} }
    static class PushDiagnostics { static void record(String event){} }
    static class FileLog { static void e(Exception e){throw new AssertionError(e);} }
    static class PushNetworkRecoveryJob { static int scheduled; static void schedule(Context c){scheduled++;} }
    static class ConnectionsManager {
        static int checks;
        static ConnectionsManager getInstance(int a){return new ConnectionsManager();}
        void checkConnection(){checks++;}
        List<BiConsumer<Object,Object>> pending=new ArrayList<>();
        void sendRequest(Object req,BiConsumer<Object,Object> cb){pending.add(cb);}
    }
    static class FileLoader {
        static FileLoader[] Instance = new FileLoader[10];
        int calls;
        void onNetworkChanged(boolean slow){calls++;}
        CHANGE
    }
    static class SharedPreferences {
        static class Editor { void putString(String k,String v){} void apply(){} }
        Editor edit(){return new Editor();}
    }
    static class TL_account {
        static class getAutoDownloadSettings {}
        static class autoDownloadSettings { Object low,medium,high; }
    }
    static class Preset { boolean preloadStories; void set(Object v){} }
    static class MessagesController { static SharedPreferences getMainSettings(int a){return new SharedPreferences();} }
    static class UserConfig {
        static final int MAX_ACCOUNT_COUNT=10;
        static UserConfig[] users = new UserConfig[10];
        static UserConfig getInstance(int n){return users[n];}
        long uid,autoDownloadConfigLoadTime; int saves;
        boolean isClientActivated(){return uid!=0;}
        long getClientUserId(){return uid;}
        void saveConfig(boolean f){saves++;}
    }
    static class DownloadController {
        static DownloadController[] Instance = new DownloadController[10];
        static int initialized;
        static DownloadController getInstance(int a){
            if (Instance[a]==null) {
                initialized++;
                Instance[a]=new DownloadController();Instance[a].currentAccount=a;
            }
            return Instance[a];
        }
        Preset mobilePreset=new Preset(),wifiPreset=new Preset(),roamingPreset=new Preset();
        Preset lowPreset=new Preset(),mediumPreset=new Preset(),highPreset=new Preset();
        int currentAccount,changes,cleanups;
        long loadingAutoDownloadFor;
        int lastCheckMask;
        TL_account.getAutoDownloadSettings loadingAutoDownloadRequest;
        ConnectionsManager network=new ConnectionsManager();
        UserConfig getUserConfig(){return UserConfig.users[currentAccount];}
        ConnectionsManager getConnectionsManager(){return network;}
        void checkAutodownloadSettings(){changes++;}
        void cleanup(){cleanups++;}
        CONFIG
        CLEANUP
    }
    static class ContactsController {
        static List<Integer> checked=new ArrayList<>();
        int slot;
        static ContactsController getInstance(int a){ContactsController c=new ContactsController();c.slot=a;return c;}
        void checkAppAccount(){checked.add(slot);}
    }
    static class AndroidUtilities {
        static List<Runnable> posted = new ArrayList<>();
        static void runOnUIThread(Runnable r){r.run();}
        static void runOnUIThread(Runnable r,int delay){assert delay==250;posted.add(r);}
        static void cancelRunOnUIThread(Runnable r){posted.remove(r);}
    }
    static class ApplicationLoader {static Context applicationContext=new Context();}
    static Context applicationContext=ApplicationLoader.applicationContext;
    static ConnectivityManager connectivityManager=new ConnectivityManager();
    static volatile ConnectivityManager.NetworkCallback networkCallback;
    static final Object networkCallbackLock=new Object();
    static volatile NetworkInfo currentNetworkInfo;
    static int lastKnownNetworkType=-1, syncs;
    static long lastNetworkCheckTypeTime;
    static boolean network=true;
    static boolean hasDefaultNetwork(){return network;}
    static boolean hasBackgroundPushAccount(){return true;}
    static boolean shouldRunPushService(){return false;}
    static boolean isConnectionSlow(){return false;}
    static void catchUpBackgroundPush(String src){syncs++;}
    METHOD
    public static void main(String[] args) throws Exception {
        Arrays.setAll(UserConfig.users, i->new UserConfig());
        initAccountServices();
        assert ContactsController.checked.equals(List.of(0));
        assert DownloadController.initialized==0;
        ContactsController.checked.clear();
        UserConfig.users[0].uid=1; UserConfig.users[6].uid=17;
        initAccountServices();
        assert ContactsController.checked.equals(List.of(0,6)) && DownloadController.initialized==2;
        FileLoader uploads=FileLoader.Instance[8]=new FileLoader();
        List<Thread> threads=new ArrayList<>();
        for(int i=0;i<32;i++) threads.add(new Thread(()->{ensureCurrentNetworkGet(true);scheduleNetworkRefresh();}));
        for(Thread t: threads)t.start();
        for(Thread t: threads)t.join();
        assert connectivityManager.listeners==1 && AndroidUtilities.posted.size()==1;
        Network n=new Network();
        NetworkCapabilities caps=new NetworkCapabilities();
        networkCallback.onAvailable(n); networkCallback.onCapabilitiesChanged(n,caps);
        assert AndroidUtilities.posted.size()==1;
        AndroidUtilities.posted.remove(0).run();
        assert syncs==1 && ConnectionsManager.checks==10 && uploads.calls==1;
        assert DownloadController.initialized==2 && DownloadController.getInstance(6).changes==1;
        assert getAutodownloadNetworkType()==1 && getAutodownloadNetworkType()==1 && connectivityManager.reads==1;
        networkCallback.onCapabilitiesChanged(n,caps);
        assert AndroidUtilities.posted.isEmpty();
        caps.free=true; connectivityManager.metered=true;
        networkCallback.onCapabilitiesChanged(n,caps);
        AndroidUtilities.posted.remove(0).run();
        assert getAutodownloadNetworkType()==0 && connectivityManager.reads==2;
        network=false;
        networkCallback.onLost(n);
        AndroidUtilities.posted.remove(0).run();
        assert PushNetworkRecoveryJob.scheduled==1;
        for(int i=0;i<10;i++) DownloadController.cleanupIfLoaded(i);
        assert DownloadController.initialized==2 && DownloadController.getInstance(0).cleanups==1;
        DownloadController d=DownloadController.getInstance(4);
        d.loadAutoDownloadConfig(true);
        assert d.network.pending.isEmpty();
        UserConfig u=UserConfig.getInstance(4);u.uid=232;
        d.loadAutoDownloadConfig(true);d.loadAutoDownloadConfig(true);
        assert d.network.pending.size()==1;
        u.uid=234;
        d.loadAutoDownloadConfig(true);
        assert d.network.pending.size()==2;
        d.network.pending.get(0).accept(new TL_account.autoDownloadSettings(),null);
        assert d.changes==0 && u.saves==0 && d.loadingAutoDownloadFor==234;
        d.network.pending.get(1).accept(new TL_account.autoDownloadSettings(),null);
        assert d.changes==1 && u.saves==1 && d.loadingAutoDownloadFor==0;
        d.loadAutoDownloadConfig(false);
        assert d.network.pending.size()==2;
        d.loadAutoDownloadConfig(true);
        DownloadController.onAccountCleanup(4);
        d.loadAutoDownloadConfig(true); // logout and re-login with the identical user
        assert d.network.pending.size()==4;
        d.network.pending.get(2).accept(new TL_account.autoDownloadSettings(),null);
        assert d.changes==1 && u.saves==1 && d.loadingAutoDownloadFor==234;
        d.network.pending.get(3).accept(new TL_account.autoDownloadSettings(),null);
        assert d.changes==2 && u.saves==2;
    }
}
""".replace("METHOD",code).replace("CHANGE\n",change+"\n").replace("CONFIG\n",config+"\n").replace("CLEANUP\n",cleanup+"\n").replace("app.heartgram.wsproxy.WsProxyManager", "WsProxyManager"))
    subprocess.run(["javac", "-encoding", "UTF-8", str(runner)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "Regression"], check=True)
