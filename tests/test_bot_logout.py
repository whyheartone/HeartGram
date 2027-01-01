"""Exercise the Android logout handlers against fake accounts, timers and transport."""

import xml.etree.ElementTree as ET

from test_hg4_websupport import JAVA, run_java


UI = JAVA / "org/telegram/ui"


def test_bot_logout_entries():
    for screen in ("SettingsActivity", "ProfileActivity", "UserInfoActivity"):
        source = (UI / f"{screen}.java").read_text("utf-8")
        route = source.index("if (!LogoutActivity.showBotLogoutDialog(")
        assert "new LogoutActivity()" in source[route:route + 200]
    profile = (UI / "ProfileActivity.java").read_text("utf-8")
    menu = profile.split("private void createActionBarMenu(boolean animated)", 1)[1]
    assert menu.index("otherItem.removeAllSubItems()") < menu.index("final boolean ownBot = isOwnBotProfile()")
    assert menu.index("otherItem.addSubItem(reconnect_bot,") < menu.index("otherItem.addSubItem(logout,")
    assert "if (ownBot || (selfUser && !myProfile))" in menu
    for line in profile.splitlines():
        if "otherItem.hideSubItem(logout)" in line:
            assert "!isOwnBotProfile()" in line
    logout = (UI / "LogoutActivity.java").read_text("utf-8")
    assert logout.index("if (showBotLogoutDialog(this)) return;") < logout.index("GramWallet.ensureLocalWalletBalances")
    for locale in ("values", "values-ru-rRU"):
        strings = ET.parse(JAVA.parent / f"res/{locale}/strings_heartgram_bot.xml")
        assert strings.find("string[@name='HGBotLogoutConfirm']").text.count("%1$s") == 1


def test_bot_logout_account_and_response_guards(tmp_path):
    ui = (UI / "LogoutActivity.java").read_text("utf-8")
    dialog = ui[ui.index("public static boolean showBotLogoutDialog("):ui.index("public void showLogOutDialog()")]
    profile = (UI / "ProfileActivity.java").read_text("utf-8")
    own = profile[profile.index("private boolean isOwnBotProfile()"):profile.index("private void createActionBarMenu(")]
    source = (JAVA / "org/telegram/messenger/MessagesController.java").read_text("utf-8")
    request = source[source.index("private volatile BotLogout pendingBotLogout;"):source.index("public void performLogout(")]
    reset = source[source.index("public void cleanup() {"):source.index("getContactsController().cleanup();")]
    assert "getConnectionsManager().cleanup(type == 2);" in source.split("public void performLogout(", 1)[1]
    ayu = JAVA / "com/radolyn/ayugram/utils"
    run_java(tmp_path, [ayu / "AyuState.java", ayu / "AyuStateVariable.java"], {
        "app.heartgram.accounts.BotReconnect": """
            public class BotReconnect { public static void cancel(int account) {} }
        """
    }, """
    import java.util.function.BiConsumer;
    import com.radolyn.ayugram.utils.AyuState;

    class LogoutProbe {
        static void check(boolean ok) { if (!ok) throw new AssertionError(); }
        static class TLGen_User { boolean bot; long id; }
        static class TLMethod_auth_logOut {}
        static class TLGen_auth_LoggedOut {}
        static class UserConfig {
            static int selectedAccount = 1;
            TLGen_User user;
            void login(long id, boolean bot) {
                user = new TLGen_User(); user.id = id; user.bot = bot;
            }
            TLGen_User getCurrentUser() { return user; }
            long getClientUserId() { return user == null ? 0 : user.id; }
            boolean isBotAccount() { return user != null && user.bot; }
        }
        static class ApplicationLoader {
            static boolean online = true;
            static boolean isNetworkOnline() { return online; }
        }
        static class Utilities {
            static Utilities stageQueue = new Utilities();
            static Runnable next;
            void postRunnable(Runnable r) { next = r; }
        }
        static class AndroidUtilities {
            static Runnable timer;
            static void runOnUIThread(Runnable r, int delay) { check(delay > 0 && delay < 10000); timer = r; }
            static void runOnUIThread(Runnable r) { r.run(); }
            static void cancelRunOnUIThread(Runnable r) { if (timer == r) timer = null; }
        }
        static class ConnectionsManager {
            static final int ConnectionStateWaitingForNetwork = 2, RequestFlagFailOnServerErrors = 1,
                    DEFAULT_DATACENTER_ID = 0, ConnectionTypeGeneric = 1;
            int calls;
            BiConsumer<Object,Object> reply;
            int getConnectionState() { return 3; }
            void sendRequestSync(TLMethod_auth_logOut req, BiConsumer<Object,Object> cb,
                    Object a, Object b, int flags, int dc, int type, boolean now) { calls++; reply = cb; }
        }
        static class MessagesController {
            static MessagesController[] accounts = {new MessagesController(0), new MessagesController(1)};
            static MessagesController getInstance(int id) { return accounts[id]; }
            final int currentAccount;
            final ConnectionsManager connections = new ConnectionsManager();
            final UserConfig config = new UserConfig();
            int removed, mode;
            MessagesController(int id) { currentAccount = id; }
            UserConfig getUserConfig() { return config; }
            ConnectionsManager getConnectionsManager() { return connections; }
            void performLogout(int type) { removed++; mode = type; config.user = null; cleanup(); }
            """ + request + reset + """}
        }
        static class UserObject { static String getPublicUsername(TLGen_User u) { return "demo_bot"; } }
        static class R { static class string { static int LogOut, HGBotLogoutConfirm, Cancel; } }
        static String getString(int resource) { return ""; }
        static String formatString(int resource,String arg) { return arg; }
        static class DialogInterface { static final int BUTTON_NEGATIVE=-2, BUTTON_POSITIVE=-1; }
        static class AlertDialog extends DialogInterface {
            BiConsumer<DialogInterface,Integer> positive;
            boolean ended;
            void setCancelable(boolean v) {}
            AlertDialog getButton(int i) { return this; }
            void setEnabled(boolean v) {}
            AlertDialog makeButtonLoading(int i) { return this; }
            void init() {}
            void end() { ended = true; }
            void makeRed(int i) {}
            void confirm() { positive.accept(this, BUTTON_POSITIVE); }
            static class Builder {
                AlertDialog dialog = new AlertDialog();
                Builder(Object a,Object b) {}
                Builder setTitle(String s) { return this; }
                Builder setMessage(String s) { check("@demo_bot".equals(s)); return this; }
                Builder setPositiveButton(String label,BiConsumer<DialogInterface,Integer> cb) {
                    dialog.positive = cb; return this;
                }
                Builder setNegativeButton(String label, Object cancel) { return this; }
                AlertDialog create() { return dialog; }
            }
        }
        static class BaseFragment {
            AlertDialog confirm;
            boolean isFinished;
            long userId;
            """ + own + """
            int getCurrentAccount() { return 1; }
            UserConfig getUserConfig() { return MessagesController.getInstance(1).config; }
            Object getParentActivity() { return this; }
            Object getResourceProvider() { return null; }
            Object showDialog(AlertDialog d) { return confirm = d; }
        }
        """ + dialog + """
        public static void main(String[] args) {
            var other = MessagesController.getInstance(0);
            var account = MessagesController.getInstance(1);
            var network = account.connections;
            BaseFragment ui = new BaseFragment();
            other.config.login(123, false);
            account.config.login(321, false);
            ui.userId = 321;
            check(!ui.isOwnBotProfile());
            check(!showBotLogoutDialog(ui) && ui.confirm == null);
            long botId = 8_510_432_100L;
            account.config.login(botId, true);
            check(!ui.isOwnBotProfile());
            ui.userId = botId;
            check(ui.isOwnBotProfile());
            check(showBotLogoutDialog(ui) && ui.confirm != null);
            check(account.removed == 0 && network.calls == 0);
            UserConfig.selectedAccount = 0;
            ui.confirm.confirm(); // account switched before confirmation
            UserConfig.selectedAccount = 1;
            showBotLogoutDialog(ui);
            account.config.login(825, false);
            ui.confirm.confirm(); // stale confirmation, replaced slot
            check(account.removed == 0 && Utilities.next == null);

            account.config.login(botId, true);
            showBotLogoutDialog(ui); ui.confirm.confirm();
            check(account.removed == 0 && AndroidUtilities.timer != null);
            Utilities.next.run();
            var late = network.reply;
            UserConfig.selectedAccount = 0; // confirmed bot only, even after switching
            late.accept(new TLGen_auth_LoggedOut(), null);
            check(account.removed == 1 && account.mode == 0 && AndroidUtilities.timer == null && ui.confirm.ended);
            UserConfig.selectedAccount = 1;
            account.config.login(botId, true);
            late.accept(null, "old error");
            check(account.removed == 1);

            ApplicationLoader.online = false;
            showBotLogoutDialog(ui); ui.confirm.confirm();
            check(account.removed == 2 && account.mode == 2 && network.calls == 1 && ui.confirm.ended);
            ApplicationLoader.online = true;
            account.config.login(botId, true);
            showBotLogoutDialog(ui); ui.confirm.confirm();
            Utilities.next.run();
            network.reply.accept(null, "network error");
            check(account.removed == 3 && account.mode == 2);

            account.config.login(botId, true);
            showBotLogoutDialog(ui); ui.confirm.confirm();
            Utilities.next.run();
            AndroidUtilities.timer.run();
            check(account.removed == 4 && account.mode == 2);
            account.config.login(botId, true);
            network.reply.accept(new TLGen_auth_LoggedOut(), null);
            check(account.removed == 4);
            showBotLogoutDialog(ui); ui.confirm.confirm();
            AyuState.forAccount(account.currentAccount).permitDeleteMessage(-42, 17);
            account.cleanup(); // slot reset before the queued send
            check(!AyuState.forAccount(account.currentAccount).isDeletePermitted(-42, 17));
            account.config.login(botId, true);
            Utilities.next.run();
            check(network.calls == 3 && account.removed == 4 && AndroidUtilities.timer == null);
            check(other.removed == 0 && other.config.getClientUserId() == 123 && other.connections.calls == 0);
        }
    }""", "LogoutProbe")
