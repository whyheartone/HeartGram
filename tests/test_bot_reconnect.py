from test_hg4_websupport import JAVA, run_java


def test_bot_reconnect_is_scoped_and_reuses_the_session(tmp_path):
    source = JAVA / "app/heartgram/accounts/BotReconnect.java"
    run_java(tmp_path, [source], {
        "android.widget.Toast": """public class Toast {
            public static final int LENGTH_SHORT = 0;
            public static String last;
            public static Toast makeText(Object context, String text, int length) {
                last = text; return new Toast();
            }
            public void show() {}
        }""",
        "org.telegram.messenger.ApplicationLoader": "public class ApplicationLoader { public static Object applicationContext; }",
        "org.telegram.messenger.LocaleController": "public class LocaleController { public static String getString(int n) { return String.valueOf(n); } }",
        "org.telegram.messenger.R": """public class R { public static class string {
            public static final int HGBotReconnecting=1, HGBotSyncing=2, HGBotTimeout=3,
                HGBotSessionExpired=4, HGBotReconnectFailed=5;
        }}""",
        "org.telegram.messenger.AndroidUtilities": "public class AndroidUtilities { public static void runOnUIThread(Runnable r) { r.run(); } }",
        "org.telegram.messenger.Utilities": """import java.util.*;
        public class Utilities {
            public static final Utilities stageQueue = new Utilities();
            public static final List<Runnable> timers = new ArrayList<>();
            public void postRunnable(Runnable r) { r.run(); }
            public void postRunnable(Runnable r, int delay) { if (delay!=15000) throw new AssertionError(); timers.add(r); }
            public void cancelRunnable(Runnable r) { timers.remove(r); }
        }""",
        "org.telegram.messenger.UserConfig": """public class UserConfig {
            public static final int MAX_ACCOUNT_COUNT=3;
            public static int selectedAccount;
            static UserConfig[] users={new UserConfig(0),new UserConfig(11),new UserConfig(22)};
            public long id;
            UserConfig(long id){this.id=id;}
            public boolean isBotAccount(){return id!=0;}
            public long getClientUserId(){return id;}
            public static UserConfig getInstance(int a){return users[a];}
        }""",
        "org.telegram.messenger.MessagesController": """public class MessagesController {
            public int restarts;
            public static MessagesController[] all={null,new MessagesController(),new MessagesController()};
            public static MessagesController getInstance(int a){return all[a];}
            public void restartBotDifference(){restarts++;}
        }""",
        "org.telegram.tlgen.TLMethod_updates_getState": "public class TLMethod_updates_getState {}",
        "org.telegram.tlgen.TLGen_updates_State": "public class TLGen_updates_State {}",
        "org.telegram.tgnet.TLRPC": """public class TLRPC {
            public static class TL_error { public int code; public TL_error(int n){code=n;} }
        }""",
        "org.telegram.tgnet.ConnectionsManager": """public class ConnectionsManager {
            public static final int RequestFlagFailOnServerErrors = 2, ConnectionTypeGeneric = 1;
            static ConnectionsManager[] all={null,new ConnectionsManager(),new ConnectionsManager()};
            public static ConnectionsManager getInstance(int a){return all[a];}
            public interface Callback {void run(Object res, TLRPC.TL_error err);}
            public Callback cb;
            public int count, cancels, resets, checks, resumes;
            public void checkConnection(){ checks++; }
            public void resumeNetworkMaybe(){ resumes++; }
            public int getCurrentDatacenterId(){ return 4; }
            public void reconnectMainSession(){ resets++; }
            public int sendRequest(org.telegram.tlgen.TLMethod_updates_getState probe,Callback c,int flags){cb=c;return ++count;}
            public void cancelRequest(int token,boolean notify){ if(token!=count || notify) throw new AssertionError(); cancels++; }
        }""",
    }, """
        import app.heartgram.accounts.BotReconnect;
        import android.widget.Toast;
        import org.telegram.messenger.*;
        import org.telegram.tgnet.*;
        public class ReconnectTest {
            static void check(boolean ok){ if (!ok) throw new AssertionError(); }
            public static void main(String[] args) {
                var a = ConnectionsManager.getInstance(1);
                var b = ConnectionsManager.getInstance(2);
                var first = MessagesController.getInstance(1);
                var second = MessagesController.getInstance(2);
                var state = new org.telegram.tlgen.TLGen_updates_State();
                BotReconnect.start(0); BotReconnect.start(1);
                check(a.count==0 && Toast.last==null);
                UserConfig.selectedAccount=1;
                BotReconnect.start(1); BotReconnect.start(1);
                check(a.count==1 && a.resets==1 && a.checks==1 && a.resumes==1 && b.count==0);
                Runnable lateTimer=Utilities.timers.get(0);
                UserConfig.selectedAccount=2;
                BotReconnect.start(2);
                a.cb.run(state,null);
                check(first.restarts==1 && second.restarts==0 && Toast.last.equals("1"));
                b.cb.run(state,null);
                check(second.restarts==1 && Toast.last.equals("2") && Utilities.timers.isEmpty());
                UserConfig.selectedAccount=1;
                BotReconnect.start(1);
                var stale=a.cb;
                lateTimer.run();
                check(a.cancels==0);
                Utilities.timers.get(0).run();
                check(a.cancels==1 && b.cancels==0 && Toast.last.equals("3"));
                BotReconnect.start(1);
                stale.run(state,null);
                check(first.restarts==1 && Utilities.timers.size()==1);
                a.cb.run(null,new TLRPC.TL_error(401));
                check(first.restarts==1 && Toast.last.equals("4"));
                BotReconnect.start(1);
                a.cb.run(null,new TLRPC.TL_error(-1000));
                check(first.restarts==1 && Toast.last.equals("5"));
                BotReconnect.start(1);
                UserConfig.getInstance(1).id=33;
                a.cb.run(state,null);
                check(first.restarts==1 && Utilities.timers.isEmpty());
                BotReconnect.start(1);
                BotReconnect.cancel(1);
                a.cb.run(state,null);
                check(first.restarts==1 && a.cancels==2 && Utilities.timers.isEmpty());
            }
        }
    """, "ReconnectTest")


def test_parse_failure_completes_bot_sync_without_applying_partial_updates():
    source = (JAVA / "org/telegram/tgnet/ConnectionsManager.java").read_text(encoding="utf-8")
    catch = source.split("resp = normalizedObject.deserializeResponse", 1)[1].split("FileLog.fatal(e2)", 1)[0]
    assert "isBotAccount()" not in catch  # Any session must release its sync lock.
    assert "TLMethod_updates_getDifference" in catch and "TLMethod_updates_getState" in catch
    assert "LOCAL_UPDATE_PARSE_FAILED" in catch
    assert "Utilities.stageQueue.postRunnable(() -> onComplete.run(null, failure))" in catch


def test_bot_sessions_do_not_register_for_user_push():
    source = (JAVA / "org/telegram/messenger/MessagesController.java").read_text(encoding="utf-8")
    for method in ("private void registerForPush(", "private void registerSimplePush(", "public void unregisterPush("):
        body = source.split(method, 1)[1].split("\n    }", 1)[0]
        assert "getUserConfig().isBotAccount()" in body.split("TL_account.", 1)[0]
        assert "!userConfig.isBotAccount()" in body.split("req.other_uids.add", 1)[0]
