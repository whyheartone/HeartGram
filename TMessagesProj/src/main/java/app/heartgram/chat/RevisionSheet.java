package app.heartgram.chat;

import static app.heartgram.HeartGramLabels.tr;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.lang.ref.WeakReference;
import java.util.List;

import app.heartgram.HeartGramPrefs;

/** A read-only view over the revisions already present in AyuMessageHistory. */
public final class RevisionSheet {
    private RevisionSheet() {}

    public static boolean canCompare(MessageObject current) {
        if (current == null || current.messageOwner == null || current.currentAccount != UserConfig.selectedAccount
                || DialogObject.isEncryptedDialog(current.getDialogId()) || current.messageOwner.noforwards
                || current.isSecretMedia() || current.isEphemeral() || current.isVoiceOnce() || current.isRoundOnce()
                || current.messageOwner.ttl != 0 || current.messageOwner.ttl_period != 0 || current.messageOwner.destroyTime != 0
                || current.messageOwner.media != null && current.messageOwner.media.ttl_seconds != 0
                || current.deleted || current.isRestrictedMessage || current.isHiddenSensitive() || current.isSponsored()
                || current.isAyuDeleted() || MessagesController.getInstance(current.currentAccount).isPeerNoForwards(current.getDialogId())) {
            return false;
        }
        return HeartGramPrefs.prefs().getBoolean("revision_diff", false);
    }

    public static String label() {
        return tr("Сравнить со следующей версией", "Compare with next version");
    }

    private static boolean hidden(TLRPC.Message message) {
        // AyuMessageUtils.map clears noforwards and has no separate TTL field
        // on historical rows. Retain the native TL_message flags as a fail-closed guard.
        if (message == null || (message.flags & (TLObject.FLAG_22 | TLObject.FLAG_25 | TLObject.FLAG_26)) != 0
                || message.noforwards || message.ttl != 0 || message.ttl_period != 0
                || message.destroyTime != 0 || message.media != null && message.media.ttl_seconds != 0) return true;
        if (message.entities != null) {
            for (TLRPC.MessageEntity entity : message.entities) {
                if (entity instanceof TLRPC.TL_messageEntitySpoiler) return true;
            }
        }
        return false;
    }

    public static void show(BaseFragment owner, MessageObject current, TLRPC.Message old, TLRPC.Message next, boolean latest) {
        if (owner.getParentActivity() == null || !canCompare(current)) return;
        String title = latest ? tr("Сравнение с текущей версией", "Comparison with current version") : label();
        if (hidden(old) || hidden(next)) {
            dialog(owner, title, tr("Скрытый текст не показывается в сравнении.", "Hidden content is not shown in comparisons."));
            return;
        }
        String from = old.message, to = next.message;
        WeakReference<BaseFragment> parent = new WeakReference<>(owner);
        WeakReference<MessageObject> source = new WeakReference<>(current);
        long userId = UserConfig.getInstance(current.currentAccount).getClientUserId();
        Utilities.globalQueue.postRunnable(() -> {
            List<RevisionDiff.Part> parts = RevisionDiff.compare(from, to);
            AndroidUtilities.runOnUIThread(() -> {
                BaseFragment visible = parent.get();
                MessageObject message = source.get();
                if (visible == null || visible.isRemovingFromStack() || visible.getParentActivity() == null
                        || visible.getParentActivity().isFinishing() || !canCompare(message)
                        || visible.getCurrentAccount() != message.currentAccount || userId == 0
                        || userId != UserConfig.getInstance(message.currentAccount).getClientUserId()) return;
                boolean dark = Theme.isCurrentThemeDark();
                SpannableStringBuilder text = new SpannableStringBuilder();
                boolean changed = false;
                for (RevisionDiff.Part part : parts) {
                    if (part.kind == RevisionDiff.SAME) {
                        text.append(part.text);
                        continue;
                    }
                    changed = true;
                    boolean removed = part.kind == RevisionDiff.REMOVE;
                    int start = text.length();
                    text.append(removed ? " [− " : " [+ ");
                    int word = text.length();
                    text.append(part.text);
                    if (removed) text.setSpan(new StrikethroughSpan(), word, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    text.append("] ");
                    int color = removed ? (dark ? 0xFFFF999B : 0xFFAA1E32) : (dark ? 0xFF83E6AE : 0xFF126634);
                    text.setSpan(new ForegroundColorSpan(color), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (changed) {
                    text.insert(0, tr("− Удалено   + Добавлено\n\n", "− Removed   + Added\n\n"));
                } else {
                    text.clear();
                    text.append(tr("Текст не изменился. Могло измениться вложение или оформление.",
                            "Text unchanged. The attachment or formatting may have changed."));
                }
                dialog(visible, title, text);
            });
        });
    }

    private static void dialog(BaseFragment owner, String title, CharSequence content) {
        owner.showDialog(new AlertDialog.Builder(owner.getParentActivity(), owner.getResourceProvider())
                .setTitle(title).setMessage(content).setPositiveButton(tr("Закрыть", "Close"), null).create());
    }
}
