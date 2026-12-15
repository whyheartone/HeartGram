package app.heartgram.chat;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;

/** Policy for an opt-in, native quote. Never fabricates or persists a copy of the source. */
public final class FullReplyQuote {
    private FullReplyQuote() {}

    public static int start(MessageObject source, int account, long dialog, int maxLength) {
        if (source == null || source.currentAccount != account || dialog == 0
                || DialogObject.isEncryptedDialog(dialog) || UserObject.isService(dialog)
                || !(source.messageOwner instanceof TLRPC.TL_message)
                || source.getDialogId() != dialog || source.getId() <= 0
                || source.eventId != 0 || source.type != MessageObject.TYPE_TEXT
                || !source.isSent() || source.deleted || source.scheduled
                || source.isAyuDeleted() || source.isForwarded() || source.isSponsored()
                || source.isEphemeral() || source.isSecretMedia() || source.isVoiceOnce() || source.isRoundOnce()
                || source.isRestrictedMessage || source.isHiddenSensitive() || source.isTranslated()) return -1;
        TLRPC.Message message = source.messageOwner;
        if (message.noforwards || message.ttl != 0 || message.ttl_period != 0 || message.destroyTime != 0
                || message.rich_message != null || message.action != null || message.grouped_id != 0
                || message.media != null && (message.media.ttl_seconds != 0
                    || !(message.media instanceof TLRPC.TL_messageMediaEmpty
                        || message.media instanceof TLRPC.TL_messageMediaWebPage))) return -1;
        if (message.entities != null) {
            for (TLRPC.MessageEntity entity : message.entities) {
                if (entity instanceof TLRPC.TL_messageEntitySpoiler) return -1;
            }
        }
        // ReplyQuote.update trims whitespace. Start at the matching UTF-16 offset so
        // the quoted text and offset still agree when the original has leading spaces.
        String text = message.message;
        if (text == null || text.isEmpty() || text.length() > maxLength) return -1;
        int offset = 0;
        while (offset < text.length() && Character.isWhitespace(text.charAt(offset))) offset++;
        return offset == text.length() ? -1 : offset;
    }
}
