package app.heartgram.player;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.List;
import app.heartgram.HeartGramPrefs;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

public final class VoiceBookmarks {
    public static final String ENABLED_KEY = "voice_timestamp_bookmarks_enabled";

    private VoiceBookmarks() {}

    public static String menuLabel() { return LocaleController.getString(R.string.HgVoiceMarks); }

    public static boolean canOpen(MessageObject message) {
        return HeartGramPrefs.prefs().getBoolean(ENABLED_KEY, true) && scope(message) != null;
    }

    private static VoiceBookmarkStore.Scope scope(MessageObject message) {
        if (message == null || message.currentAccount != UserConfig.selectedAccount
                || message.messageOwner == null || message.getId() <= 0 || !message.isSent()
                || message.deleted || message.isAyuDeleted() || message.eventId != 0 || message.scheduled
                || !message.isVoice() || message.isVoiceOnce() || message.isSecretMedia() || message.isEphemeral()
                || DialogObject.isEncryptedDialog(message.getDialogId()) || message.getDialogId() == 0
                || message.messageOwner.noforwards || message.messageOwner.ttl != 0 || message.messageOwner.ttl_period > 0
                || message.messageOwner.destroyTime != 0
                || !(message.messageOwner.media instanceof TLRPC.TL_messageMediaDocument)
                || message.messageOwner.media.ttl_seconds != 0 || message.getDuration() <= 0
                || MessagesController.getInstance(message.currentAccount).isPeerNoForwards(message.getDialogId())) return null;
        TLRPC.Document document = message.getDocument();
        long user = UserConfig.getInstance(message.currentAccount).getClientUserId();
        if (user == 0 || document == null || document.id == 0 || message.messageOwner.peer_id == null) return null;
        return new VoiceBookmarkStore.Scope(message.currentAccount, user, message.getDialogId(),
                message.messageOwner.peer_id.channel_id, message.getId(), document.id);
    }

    private static boolean valid(BaseFragment fragment, MessageObject message, VoiceBookmarkStore.Scope expected) {
        return fragment.getParentActivity() != null && fragment.getCurrentAccount() == expected.account()
                && canOpen(message) && expected.equals(scope(message));
    }

    public static void show(BaseFragment fragment, MessageObject message) {
        if (!canOpen(message)) return;
        VoiceBookmarkStore.Scope scope = scope(message);
        if (scope == null || !valid(fragment, message, scope)) return;
        try {
            List<VoiceBookmarkStore.Mark> marks = VoiceBookmarkStore.list(scope);
            CharSequence[] rows = new CharSequence[marks.size() + 1];
            rows[0] = LocaleController.getString(R.string.HgVoiceMarkAdd);
            for (int i = 0; i < marks.size(); i++) {
                VoiceBookmarkStore.Mark mark = marks.get(i);
                rows[i + 1] = time(mark.second()) + " · " + mark.name();
            }
            AlertDialog dialog = builder(fragment).setTitle(menuLabel()).setMessage(LocaleController.getString(R.string.HgVoiceMarksLocal))
                    .setItems(rows, (d, index) -> AndroidUtilities.runOnUIThread(() -> {
                        if (index == 0) edit(fragment, message, scope, null);
                        else actions(fragment, message, scope, marks.get(index - 1));
                    }))
                    .setNegativeButton(LocaleController.getString(R.string.Close), null).create();
            fragment.showDialog(dialog);
        } catch (Exception e) {
            FileLog.e(e);
            error(fragment);
        }
    }

    private static AlertDialog.Builder builder(BaseFragment fragment) {
        return new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
    }

    private static void actions(BaseFragment fragment, MessageObject message, VoiceBookmarkStore.Scope scope,
                                VoiceBookmarkStore.Mark mark) {
        if (!valid(fragment, message, scope)) return;
        fragment.showDialog(builder(fragment).setTitle(time(mark.second()) + " · " + mark.name())
                .setItems(new CharSequence[] {LocaleController.getString(R.string.HgVoiceMarkPlay),
                        LocaleController.getString(R.string.HgVoiceMarkRename), LocaleController.getString(R.string.Delete)},
                        (d, index) -> AndroidUtilities.runOnUIThread(() -> {
                            if (!valid(fragment, message, scope)) return;
                            if (index == 0) {
                                if (!MediaController.getInstance().playVoiceBookmark(message, mark.second() * 1000L)) error(fragment);
                            } else if (index == 1) {
                                edit(fragment, message, scope, mark);
                            } else if (change(fragment, scope, mark.id(), mark.second(), null)) {
                                show(fragment, message);
                            }
                        }))
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null).create());
    }

    private static void edit(BaseFragment fragment, MessageObject message, VoiceBookmarkStore.Scope scope,
                             VoiceBookmarkStore.Mark mark) {
        if (!valid(fragment, message, scope)) return;
        Context context = fragment.getParentActivity();
        Theme.ResourcesProvider provider = fragment.getResourceProvider();
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(AndroidUtilities.dp(24), AndroidUtilities.dp(12), AndroidUtilities.dp(24), 0);
        EditText name = new EditText(context);
        int color = Theme.getColor(Theme.key_dialogTextBlack, provider);
        name.setTextColor(color);
        name.setHintTextColor(Theme.getColor(Theme.key_dialogTextGray2, provider));
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setFilters(new InputFilter[] { new InputFilter.LengthFilter(VoiceBookmarkStore.MAX_NAME) });
        name.setHint(LocaleController.getString(R.string.HgVoiceMarkName));
        if (mark != null) name.setText(mark.name());
        view.addView(name);

        TextView position = new TextView(context);
        position.setTextColor(color);
        view.addView(position);
        SeekBar seek = new SeekBar(context);
        seek.setMax(Math.max(0, ((int) Math.ceil(message.getDuration())) - 1));
        seek.setContentDescription(LocaleController.getString(R.string.HgVoiceMarkPosition));
        int accent = Theme.getColor(Theme.key_dialogTextBlue2, provider);
        seek.setProgressTintList(ColorStateList.valueOf(accent));
        seek.setThumbTintList(ColorStateList.valueOf(accent));
        long current = MediaController.getInstance().getProgressMs(message);
        seek.setProgress(mark != null ? mark.second() : (int) Math.max(0, current / 1000));
        position.setText(time(seek.getProgress()));
        if (mark == null) {
            view.addView(seek);
            seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                    position.setText(time(value));
                }
                @Override public void onStartTrackingTouch(SeekBar bar) {}
                @Override public void onStopTrackingTouch(SeekBar bar) {}
            });
        }
        fragment.showDialog(builder(fragment)
                .setTitle(LocaleController.getString(mark == null ? R.string.HgVoiceMarkAdd : R.string.HgVoiceMarkRename))
                .setView(view)
                .setPositiveButton(LocaleController.getString(R.string.Save), (d, which) -> {
                    if (!valid(fragment, message, scope)) return;
                    String title = name.getText().toString().trim();
                    int second = mark == null ? seek.getProgress() : mark.second();
                    final String label = title.isEmpty() ? time(second) : title;
                    AndroidUtilities.runOnUIThread(() -> {
                        if (valid(fragment, message, scope) && change(fragment, scope,
                                mark == null ? null : mark.id(), second, label)) show(fragment, message);
                    });
                })
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null).create());
    }

    private static String time(int second) { return MusicSleepTimerDialog.format(second * 1000L); }

    private static boolean change(BaseFragment fragment, VoiceBookmarkStore.Scope scope, String id, int second, String title) {
        try {
            if (VoiceBookmarkStore.change(scope, id, second, title)) return true;
        } catch (Exception e) {
            FileLog.e(e);
        }
        error(fragment);
        return false;
    }

    private static void error(BaseFragment fragment) {
        if (fragment.getParentActivity() != null) fragment.showDialog(builder(fragment)
                .setTitle(menuLabel()).setMessage(LocaleController.getString(R.string.HgVoiceMarkFailed))
                .setPositiveButton(LocaleController.getString(R.string.OK), null).create());
    }

    public static void clearDeleted(int account, long channel, List<Integer> ids) {
        VoiceBookmarkStore.removeDeleted(account, UserConfig.getInstance(account).getClientUserId(), channel, ids, null);
    }

    public static void clearDialog(int account, long dialog) {
        VoiceBookmarkStore.removeDeleted(account, UserConfig.getInstance(account).getClientUserId(), 0, null, dialog);
    }

    public static void clearAccount(int account) {
        VoiceBookmarkStore.eraseAccount(account);
    }
}
