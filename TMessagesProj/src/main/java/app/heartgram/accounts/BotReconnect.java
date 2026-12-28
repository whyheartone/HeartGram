package app.heartgram.accounts;

import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

/** Reconnect the bot's existing MTProto session without touching its authorization or history. */
public final class BotReconnect {
    // All mutable state, including timeout and RPC completion, belongs to stageQueue.
    private static final BotReconnect[] pending = new BotReconnect[UserConfig.MAX_ACCOUNT_COUNT];
    private final int account;
    private final long botId;
    private final Runnable timeout = this::onTimeout;
    private int probe;

    private BotReconnect(int account, long botId) {
        this.account = account;
        this.botId = botId;
    }

    public static void start(int account) {
        UserConfig config = UserConfig.getInstance(account);
        if (account != UserConfig.selectedAccount || !config.isBotAccount()) return;
        BotReconnect attempt = new BotReconnect(account, config.getClientUserId());
        Utilities.stageQueue.postRunnable(attempt::connect);
    }

    public static void cancel(int account) {
        Utilities.stageQueue.postRunnable(() -> {
            BotReconnect attempt = pending[account];
            if (attempt != null) attempt.stop();
        });
    }

    private boolean sameBot() {
        UserConfig config = UserConfig.getInstance(account);
        return botId != 0 && config.isBotAccount() && config.getClientUserId() == botId;
    }

    private void connect() {
        if (account != UserConfig.selectedAccount || !sameBot()) return;
        BotReconnect old = pending[account];
        if (old != null) {
            if (old.botId == botId) return;
            old.stop();
        }
        pending[account] = this;
        show(R.string.HGBotReconnecting);
        ConnectionsManager network = ConnectionsManager.getInstance(account);
        network.checkConnection();
        network.resumeNetworkMaybe();
        network.discardConnection(network.getCurrentDatacenterId(), ConnectionsManager.ConnectionTypeGeneric);
        Utilities.stageQueue.postRunnable(timeout, 15000);
        probe = network.sendRequest(new TLRPC.TL_updates_getState(), (response, error) -> {
            if (pending[account] != this) return;
            pending[account] = null;
            Utilities.stageQueue.cancelRunnable(timeout);
            if (!sameBot()) return;
            if (error == null && response instanceof TLRPC.TL_updates_state) {
                // This was only a connectivity probe. Applying the remote pts here would skip missed events.
                MessagesController.getInstance(account).restartBotDifference();
                show(R.string.HGBotSyncing);
            } else {
                show(error != null && error.code == 401 ? R.string.HGBotSessionExpired : R.string.HGBotReconnectFailed);
            }
        }, ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    private void stop() {
        pending[account] = null;
        Utilities.stageQueue.cancelRunnable(timeout);
        ConnectionsManager.getInstance(account).cancelRequest(probe, false);
    }

    private void onTimeout() {
        if (pending[account] != this) return;
        stop();
        show(R.string.HGBotTimeout);
    }

    private void show(int text) {
        AndroidUtilities.runOnUIThread(() -> {
            if (UserConfig.selectedAccount == account && sameBot()) {
                Toast.makeText(ApplicationLoader.applicationContext, LocaleController.getString(text), Toast.LENGTH_SHORT).show();
            }
        });
    }
}
