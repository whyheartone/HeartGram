package app.heartgram.accounts;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.DialogInterface;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.BotAuthorization;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import tw.nekomimi.nekogram.NekoXConfig;

/** Only for the empty slot selected by Add Account. No token in a Bundle or preference. */
public final class BotTokenLogin {
    private final int account;
    private final ConnectionsManager connections;
    private final EditText input;
    private final AlertDialog dialog;
    private final Utilities.Callback<TLGen_auth_Authorization_authorization> success;
    private final Runnable timeout = () -> fail(true);
    private int generation;
    private int pending;
    private boolean closed;

    public BotTokenLogin(BaseFragment owner, Utilities.Callback<TLGen_auth_Authorization_authorization> onSuccess) {
        Activity activity = owner.getParentActivity();
        account = owner.getCurrentAccount();
        connections = ConnectionsManager.getInstance(account);
        success = onSuccess;
        FrameLayout body = new FrameLayout(activity);
        input = new EditText(activity);
        input.setHint(getString(R.string.HGBotTokenHint));
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(192)});
        input.setSaveEnabled(false);
        input.setSaveFromParentEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (Build.VERSION.SDK_INT >= 29) input.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        input.setTextDirection(View.TEXT_DIRECTION_LTR);
        input.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        input.setTypeface(AndroidUtilities.regular());
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        input.setBackground(Theme.createRoundRectDrawable(dp(12), Theme.getColor(Theme.key_dialogBackgroundGray)));
        input.setPadding(dp(14), dp(12), dp(14), dp(12));
        input.setMinHeight(dp(52));
        body.addView(input, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT,
                Gravity.CENTER, 22, 0, 22, 4));
        dialog = new AlertDialog.Builder(activity)
                .setTitle(getString(R.string.HGBotLogin))
                .setMessage(getString(R.string.HGBotLoginInfo))
                .setView(body)
                .setNegativeButton(getString(R.string.Cancel), (d, which) -> d.dismiss())
                .setPositiveButton(getString(R.string.HGBotConnect), (d, which) -> submit())
                .create();
        dialog.setDismissDialogByButtons(false);
        dialog.setFocusable(true);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            submit();
            return true;
        });
    }

    public boolean show(BaseFragment owner, Runnable onClose) {
        if (!emptySlot() || owner.showDialog(dialog, d -> {
            cancel();
            onClose.run();
        }) == null) return false;
        input.requestFocus();
        input.post(() -> {
            if (!closed && dialog.isShowing()) AndroidUtilities.showKeyboard(input);
        });
        return true;
    }

    private boolean emptySlot() {
        return !UserConfig.getInstance(account).isClientActivated() && !connections.isTestBackend();
    }

    private boolean alreadyActive(long id) {
        for (int i = 0; i < UserConfig.MAX_ACCOUNT_COUNT; i++) {
            if (UserConfig.getInstance(i).getClientUserId() == id) return true;
        }
        return false;
    }

    private void submit() {
        if (closed || pending != 0 || !dialog.isShowing() || !emptySlot()) return;
        BotAuthorization request = BotAuthorization.parse(input.getText(),
                NekoXConfig.currentAppId(), NekoXConfig.currentAppHash());
        input.getText().clear();
        if (request == null) {
            input.setError(getString(R.string.HGBotTokenInvalid));
            return;
        }
        long expectedId = request.botId;
        if (alreadyActive(expectedId)) {
            request.freeResources();
            input.setError(getString(R.string.HGBotAlreadyActive));
            return;
        }
        AndroidUtilities.hideKeyboard(input);
        input.setError(null);
        busy(true);
        int attempt = ++generation;
        pending = connections.sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (closed || generation != attempt || !dialog.isShowing()) return;
            if (error != null || !(response instanceof TLGen_auth_Authorization_authorization auth) || auth.user == null
                    || !auth.user.bot || auth.user.id != expectedId || !emptySlot() || alreadyActive(expectedId)) {
                fail(false);
                return;
            }
            pending = 0;
            AndroidUtilities.cancelRunOnUIThread(timeout);
            closed = true;
            dialog.dismiss();
            success.run(auth);
        }), ConnectionsManager.RequestFlagWithoutLogin | ConnectionsManager.RequestFlagFailOnServerErrors);
        AndroidUtilities.runOnUIThread(timeout, 45000);
    }

    private void busy(boolean busy) {
        input.setEnabled(!busy);
        View button = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        if (button != null) {
            button.setEnabled(!busy);
            if (button instanceof TextView text) {
                text.setText(getString(busy ? R.string.Loading : R.string.HGBotConnect));
            }
        }
    }

    private void abortPending() {
        ++generation;
        AndroidUtilities.cancelRunOnUIThread(timeout);
        if (pending == 0) return;
        connections.cancelRequest(pending, true);
        pending = 0;
        // A cancelled authorization can have reached the server already. Never
        // reuse that session for the next attempt or clean up an active account.
        // Both sendRequest and cancelRequest enter stageQueue before calling native code.
        // Keep cleanup behind them so an immediately dismissed request cannot escape it.
        Utilities.stageQueue.postRunnable(() -> {
            if (emptySlot()) connections.cleanup(true);
        });
    }

    private void fail(boolean timedOut) {
        if (closed) return;
        abortPending();
        busy(false);
        input.requestFocus();
        input.setError(getString(timedOut ? R.string.HGBotTimeout : R.string.HGBotLoginFailed));
    }

    public void cancel() {
        if (closed) return;
        closed = true;
        input.getText().clear();
        abortPending();
        if (dialog.isShowing()) dialog.dismiss();
    }
}
