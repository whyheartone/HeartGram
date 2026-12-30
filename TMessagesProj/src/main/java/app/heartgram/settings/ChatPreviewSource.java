package app.heartgram.settings;

import android.view.View;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import tw.nekomimi.nekogram.filters.AyuFilter;

/** Short read-only samples. Never opens a conversation, fetches history or reuses a live message in a cell. */
public final class ChatPreviewSource {
    private ChatPreviewSource() {}

    public record Line(String text, int date, boolean outgoing) {}

    private static final Pattern SENSITIVE = Pattern.compile(
            "[\\p{Nd}@/#]|(?:https?|tg):|\\S{22}|(?:^|[^\\p{L}])"
                    + "(?:otp|pin|code|password|token|парол[ьяеи]|код[аы]?|пин|токен[аы]?)(?!\\p{L})",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    static boolean plain(TLRPC.Message message, int maxLength) {
        if (!(message instanceof TLRPC.TL_message) || message.action != null || message.noforwards
                || message.ttl != 0 || message.ttl_period != 0 || message.expire_date != 0
                || message.fwd_from != null || message.reply_markup != null || message.via_bot_id != 0
                || message.media != null && !(message.media instanceof TLRPC.TL_messageMediaEmpty)
                || message.entities != null && !message.entities.isEmpty()
                || message.restriction_reason != null && !message.restriction_reason.isEmpty()) return false;
        String text = message.message;
        return text != null && text.length() <= maxLength && !text.trim().isEmpty()
                && text.indexOf('\n') < 0 && text.indexOf('\r') < 0 && !SENSITIVE.matcher(text).find();
    }

    private static boolean eligible(MessagesController mc, int account, TLGen_Dialog d) {
        if (!(d instanceof TLGen_Dialog_dialog) || !DialogObject.isUserDialog(d.id) || d.folder_id != 0
                || d.top_message <= 0 || d.ttl_period != 0 || mc.isDialogUnreadForList(d)
                || UserObject.isService(d.id) || UserObject.isReplyUser(d.id) || d.id == UserObject.VERIFY
                || mc.isPeerNoForwards(d.id) || mc.isClearingDialog(d.id)
                || ChatObject.isHiddenInCommunity(account, d.id) || mc.blockePeers.indexOfKey(d.id) >= 0
                || AyuFilter.isCustomFilteredPeer(d.id)) return false;
        TLGen_User user = mc.getUser(d.id);
        return user != null && !user.self && !user.bot && !user.deleted && !(user instanceof TLGen_User_user full && full.restricted);
    }

    /** At most one ordinary, visible, fully read conversation. Only the local cache is queried. */
    public static void load(View target, int account, Consumer<List<Line>> receive) {
        if (!target.isAttachedToWindow() || SharedConfig.appLocked || account != UserConfig.selectedAccount) return;
        long self = UserConfig.getInstance(account).getClientUserId();
        if (self == 0) return;
        MessagesController mc = MessagesController.getInstance(account);
        List<TLGen_Dialog> visible = mc.mainDialogsForPreview();
        for (int i = 0; i < Math.min(visible.size(), 32); i++) {
            TLGen_Dialog dialog = visible.get(i);
            if (!eligible(mc, account, dialog)) continue;
            List<MessageObject> last = mc.dialogMessage.get(dialog.id);
            if (last == null || last.isEmpty()) continue;
            MessageObject top = last.get(0);
            if (top == null || top.deleted || top.isRestrictedMessage || top.getId() != dialog.top_message
                    || !plain(top.messageOwner, 54) || AyuFilter.isFiltered(top, null)) continue;
            final long id = dialog.id;
            final int latest = dialog.top_message;
            MessagesStorage storage = MessagesStorage.getInstance(account);
            storage.getStorageQueue().postRunnable(() -> {
                List<Line> lines = cached(storage, id, latest);
                if (lines.size() < 2) return;
                AndroidUtilities.runOnUIThread(() -> {
                    if (!target.isAttachedToWindow() || SharedConfig.appLocked || account != UserConfig.selectedAccount
                            || self != UserConfig.getInstance(account).getClientUserId()) return;
                    TLGen_Dialog active = mc.dialogs_dict.get(id);
                    if (active == null || active.top_message != latest || !eligible(mc, account, active)
                            || !mc.mainDialogsForPreview().contains(active)) return;
                    lines.removeIf(line -> !line.outgoing && AyuFilter.isFilteredPreviewText(line.text, id));
                    if (lines.size() >= 2) receive.accept(lines);
                });
            });
            return;
        }
    }

    private static List<Line> cached(MessagesStorage storage, long id, int latest) {
        ArrayList<Line> lines = new ArrayList<>(7);
        SQLiteCursor cursor = null;
        try {
            // LIMIT is applied before filtering. Do not scan older history in search of a match.
            cursor = storage.getDatabase().queryFinalized(
                    "SELECT CASE WHEN length(data) <= 8192 THEN data END, read_state, ttl, send_state "
                            + "FROM messages_v2 WHERE uid = ? AND mid > 0 AND mid <= ? ORDER BY mid DESC LIMIT 16",
                    id, latest);
            while (lines.size() < 7 && cursor.next()) {
                if (cursor.isNull(0) || (cursor.intValue(1) & 1) == 0 || cursor.intValue(2) != 0 || cursor.intValue(3) != 0) continue;
                NativeByteBuffer data = cursor.byteBufferValue(0);
                if (data == null) continue;
                try {
                    TLRPC.Message message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                    if (plain(message, 54)) lines.add(new Line(message.message, message.date, message.out));
                } finally {
                    data.reuse();
                }
            }
        } catch (Exception unavailable) {
            // Optional sample. Neither the query nor the message body belongs in a settings log.
            return Collections.emptyList();
        } finally {
            if (cursor != null) cursor.dispose();
        }
        Collections.reverse(lines);
        return lines;
    }

    /** Last adjacent pair with one message in each direction, in the order they were written. */
    static int pair(List<Line> lines) {
        for (int i = lines.size() - 2; i >= 0; i--) {
            if (lines.get(i).outgoing != lines.get(i + 1).outgoing) return i;
        }
        return -1;
    }

    /** Reuse a cached post only if its channel is public and the text needs no special handling. */
    public static TLRPC.Message channelPost(int account) {
        if (SharedConfig.appLocked || account != UserConfig.selectedAccount) return null;
        MessagesController mc = MessagesController.getInstance(account);
        List<TLGen_Dialog> visible = mc.mainDialogsForPreview();
        for (int i = 0; i < Math.min(visible.size(), 48); i++) {
            TLGen_Dialog d = visible.get(i);
            if (!(d instanceof TLGen_Dialog_dialog) || d.id >= 0 || d.folder_id != 0 || d.ttl_period != 0
                    || ChatObject.isHiddenInCommunity(account, d.id) || mc.isDialogUnreadForList(d)
                    || mc.isPeerNoForwards(d.id) || AyuFilter.isBlockedChannel(d.id)) continue;
            TLGen_Chat chat = mc.getChat(-d.id);
            if (chat == null || !ChatObject.isChannelAndNotMegaGroup(chat) || chat.username == null || chat.username.isEmpty()
                    || chat.restricted || chat.left || chat.kicked) continue;
            List<MessageObject> last = mc.dialogMessage.get(d.id);
            if (last == null || last.isEmpty()) continue;
            MessageObject message = last.get(0);
            if (message != null && !message.deleted && !message.isRestrictedMessage && message.getId() == d.top_message
                    && plain(message.messageOwner, 210) && !AyuFilter.isFiltered(message, null)) return message.messageOwner;
        }
        return null;
    }
}
