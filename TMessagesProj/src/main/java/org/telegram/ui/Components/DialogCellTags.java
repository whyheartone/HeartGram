package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.SpannableStringBuilder;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.DialogsActivity;

import java.util.ArrayList;

public class DialogCellTags {

    private final View parentView;
    private final ArrayList<MessagesController.DialogFilter> filters = new ArrayList<>();
    private final ArrayList<Tag> tags = new ArrayList<>();
    private Tag moreTags = null;

    public DialogCellTags(View view) {
        parentView = view;
    }

    private static class Tag {
        private final static float padDp = 4.66f;
        private final static float heightDp = 14.66f;

        public int filterId;
        public int colorId;

        Text text;
        int color;
        private boolean hasColorKey;
        private int colorKey;
        int width;
        private String name;
        private long[] emojiKeys;

        private static long emojiKey(TLRPC.MessageEntity entity) {
            return entity instanceof TLRPC.TL_messageEntityCustomEmoji emoji ? emoji.document_id : 0L;
        }

        boolean matches(MessagesController.DialogFilter filter) {
            if (filter.color != colorId || !TextUtils.equals(filter.name, name)) return false;
            int count = filter.entities == null ? 0 : filter.entities.size();
            if (emojiKeys == null) return count == 0;
            if (emojiKeys.length != count * 2) return false;
            for (int i = 0; i < count; i++) {
                TLRPC.MessageEntity entity = filter.entities.get(i);
                if (emojiKeys[i * 2] != emojiKey(entity) || emojiKeys[i * 2 + 1] != range(entity)) return false;
            }
            return true;
        }

        private static long range(TLRPC.MessageEntity entity) {
            return ((long) entity.offset << 32) | (entity.length & 0xffffffffL);
        }

        public static Tag asMore(int n) {
            Tag tag = new Tag();
            tag.filterId = n;

            String text = "+" + n;
            tag.text = new Text(text, 10, AndroidUtilities.bold());
            tag.width = dp(2 * padDp) + (int) tag.text.getCurrentWidth();

            tag.colorKey = Theme.key_avatar_nameInMessageBlue;
            tag.hasColorKey = true;
            tag.color = Theme.getColor(tag.colorKey);

            return tag;
        }

        public static Tag fromFilter(View view, MessagesController.DialogFilter filter) {
            Tag tag = new Tag();
            tag.filterId = filter.id;
            tag.colorId = filter.color;

            tag.name = filter.name;
            String name = filter.name == null ? "" : filter.name;
            String label = name.toUpperCase();
            int count = filter.entities == null ? 0 : filter.entities.size();
            // Expanding a letter (e.g. ß) would shift the UTF-16 offsets of emoji.
            if (count > 0 && label.length() != name.length()) label = name;
            TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            paint.setTextSize(dp(10));
            paint.setTypeface(AndroidUtilities.bold());
            Paint.FontMetricsInt metrics = paint.getFontMetricsInt();
            CharSequence text = Emoji.replaceEmoji(new SpannableStringBuilder(label), metrics, false);
            if (count > 0) {
                tag.emojiKeys = new long[count * 2];
                for (int i = 0; i < count; i++) {
                    TLRPC.MessageEntity entity = filter.entities.get(i);
                    tag.emojiKeys[i * 2] = emojiKey(entity);
                    tag.emojiKeys[i * 2 + 1] = range(entity);
                }
                text = MessageObject.replaceAnimatedEmoji(text, filter.entities, metrics);
            }
            tag.text = new Text(text, paint);
            if (count > 0) {
                tag.text.setEmojiCacheType(AnimatedEmojiDrawable.CACHE_TYPE_NOANIMATE_FOLDER).supportAnimatedEmojis(view);
            }
            tag.width = dp(2 * padDp) + (int) tag.text.getCurrentWidth();

            tag.colorKey = Theme.keys_avatar_nameInMessage[filter.color % Theme.keys_avatar_nameInMessage.length];
            tag.hasColorKey = true;
            tag.color = Theme.getColor(tag.colorKey);

            return tag;
        }

        public void draw(Canvas canvas) {
            if (hasColorKey) {
                color = Theme.getColor(colorKey);
            }
            Theme.dialogs_tagPaint.setColor(Theme.multAlpha(color, Theme.isCurrentThemeDark() ? .20f : .10f));

            AndroidUtilities.rectTmp.set(0, 0, width, dp(heightDp));
            canvas.drawRoundRect(AndroidUtilities.rectTmp, dp(4), dp(4), Theme.dialogs_tagPaint);
            text.draw(canvas, dp(padDp), dp(heightDp) / 2f, color, 1.0f);
        }
    }

    public boolean update(int currentAccount, int dialogsType, long dialogId) {
        return update(currentAccount, dialogsType, dialogId, null);
    }

    public boolean update(int currentAccount, int dialogsType, long dialogId, MessagesController.DialogFilter previewFilter) {
        final AccountInstance account = AccountInstance.getInstance(currentAccount);
        final MessagesController controller = MessagesController.getInstance(currentAccount);

        if (!(controller.folderTags && account.getUserConfig().isPremiumOrLocal())) {
            final boolean wasEmpty = tags.isEmpty();
            clear();
            return !wasEmpty;
        }

        ArrayList<MessagesController.DialogFilter> allFilters = controller.dialogFilters;
        MessagesController.DialogFilter currentFilter = previewFilter;
        if (dialogsType == DialogsActivity.DIALOGS_TYPE_FOLDER1) {
            currentFilter = controller.selectedDialogFilter[0];
        } else if (dialogsType == DialogsActivity.DIALOGS_TYPE_FOLDER2) {
            currentFilter = controller.selectedDialogFilter[1];
        }
        filters.clear();
        if (
            dialogsType == DialogsActivity.DIALOGS_TYPE_DEFAULT ||
            dialogsType == DialogsActivity.DIALOGS_TYPE_FOLDER1 ||
            dialogsType == DialogsActivity.DIALOGS_TYPE_FOLDER2
        ) {
            for (int i = 0; i < allFilters.size(); ++i) {
                MessagesController.DialogFilter filter = allFilters.get(i);
                if (filter == null || filter == currentFilter || filter.color < 0)
                    continue;
                if (filter.includesDialog(account, dialogId)) {
                    filters.add(filter);
                }
            }
        }

        boolean changed = false;

        // A recycled row may have the same IDs in a different order. Reuse
        // layouts where possible and unregister every label that leaves the row.
        for (int i = 0; i < filters.size(); i++) {
            MessagesController.DialogFilter filter = filters.get(i);
            int index = i;
            while (index < tags.size() && tags.get(index).filterId != filter.id) index++;
            if (index == tags.size()) {
                tags.add(i, Tag.fromFilter(parentView, filter));
                changed = true;
                continue;
            }
            if (index != i) {
                java.util.Collections.swap(tags, i, index);
                changed = true;
            }
            Tag tag = tags.get(i);
            if (!tag.matches(filter)) {
                tag.text.detach();
                tags.set(i, Tag.fromFilter(parentView, filter));
                changed = true;
            }
        }
        while (tags.size() > filters.size()) {
            tags.remove(tags.size() - 1).text.detach();
            changed = true;
        }

        filters.clear();

        return changed;
    }

    public boolean isEmpty() {
        return tags.isEmpty();
    }

    public void clear() {
        for (int i = 0; i < tags.size(); i++) tags.get(i).text.detach();
        tags.clear();
        moreTags = null;
    }

    public void draw(Canvas canvas, int width) {
        if (width <= 0 || tags.isEmpty()) return;
        canvas.save();
        canvas.clipRect(0, 0, width, dp(Tag.heightDp));
        if (LocaleController.isRTL) {
            canvas.translate(width, 0);
        }
        int leftwidth = width - dp(25);
        int i = 0;
        for (; i < tags.size(); ++i) {
            Tag tag = tags.get(i);
            leftwidth -= tag.width + dp(4);
            if (leftwidth < 0) break;
            if (LocaleController.isRTL) {
                canvas.translate(-tag.width, 0);
                tag.draw(canvas);
                canvas.translate(-dp(4), 0);
            } else {
                tag.draw(canvas);
                canvas.translate(tag.width + dp(4), 0);
            }
        }
        if (i < tags.size()) {
            final int count = tags.size() - i;
            if (moreTags == null || moreTags.filterId != count) {
                moreTags = Tag.asMore(count);
            }
            if (LocaleController.isRTL) {
                canvas.translate(-moreTags.width, 0);
                moreTags.draw(canvas);
                canvas.translate(-dp(4), 0);
            } else {
                moreTags.draw(canvas);
                canvas.translate(moreTags.width + dp(4), 0);
            }
        }
        canvas.restore();
    }
}
