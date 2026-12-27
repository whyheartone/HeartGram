package app.heartgram.tiles;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Account-local tabs. Selecting one never switches either page of the real dialogs list. */
public final class PreviewFolders {
    public static final int LIMIT = 3;
    private static final int ALL = 0, GROUPS = 1, BOTS = 2, CHANNELS = 3;
    private final int account;
    private String allIcon;
    private final MessagesController controller;
    private final ArrayList<MessagesController.DialogFilter> filters = new ArrayList<>();
    private final ArrayList<List<TLRPC.Dialog>> categories = new ArrayList<>();
    private final int[] counts = new int[4];

    public PreviewFolders(int account) {
        this.account = account;
        controller = MessagesController.getInstance(account);
        reload();
    }

    public void reload() {
        filters.clear();
        allIcon = null;
        for (MessagesController.DialogFilter filter : controller.getDialogFilters()) {
            if (filter == null) continue;
            if (filter.isDefault()) {
                allIcon = filter.emoticon;
                filters.add(null);
            } else {
                filters.add(filter);
            }
        }
        if (!filters.contains(null)) filters.add(0, null);
        categories.clear();
        if (filters.size() == 1) {
            // An account without configured folders can still try folder styles on its own chats.
            for (int i = ALL; i <= CHANNELS; i++) categories.add(new ArrayList<>(LIMIT));
        }
        refreshCategories();
    }

    public void refreshCategories() {
        if (categories.isEmpty()) return;
        for (int i = ALL; i <= CHANNELS; i++) {
            counts[i] = 0;
            categories.get(i).clear();
        }
        List<TLRPC.Dialog> source = controller.mainDialogsForPreview();
        for (int i = 0; i < source.size(); i++) {
            TLRPC.Dialog dialog = source.get(i);
            if (!(dialog instanceof TLRPC.TL_dialog) || DialogObject.isEncryptedDialog(dialog.id)
                    || ChatObject.isHiddenInCommunity(account, dialog.id)) continue;
            if (categories.get(ALL).size() < LIMIT) categories.get(ALL).add(dialog);
            int kind;
            if (dialog.id > 0) {
                TLRPC.User user = controller.getUser(dialog.id);
                if (user == null || !user.bot) continue;
                kind = BOTS;
            } else {
                TLRPC.Chat chat = controller.getChat(-dialog.id);
                if (chat == null) continue;
                kind = ChatObject.isChannelAndNotMegaGroup(chat) ? CHANNELS : GROUPS;
            }
            if (categories.get(kind).size() < LIMIT) categories.get(kind).add(dialog);
            if (controller.isDialogUnreadForList(dialog)) counts[kind]++;
        }
    }

    public int size() {
        return categories.isEmpty() ? filters.size() : categories.size();
    }

    public MessagesController.DialogFilter filter(int index) {
        return categories.isEmpty() && index >= 0 && index < filters.size() ? filters.get(index) : null;
    }

    public boolean isAll(int index) {
        return categories.isEmpty() ? filter(index) == null : index == ALL;
    }

    public int stableId(int index) {
        MessagesController.DialogFilter filter = filter(index);
        return filter != null ? filter.localId : isAll(index) ? 0 : -10 - index;
    }

    public String name(int index) {
        if (isAll(index)) return LocaleController.getString(R.string.FilterAllChats);
        if (filter(index) != null) return filter(index).name;
        return LocaleController.getString(switch (index) {
            case BOTS -> R.string.FilterBots;
            case CHANNELS -> R.string.FilterChannels;
            default -> R.string.FilterGroups;
        });
    }

    public String icon(int index) {
        if (isAll(index)) return allIcon == null && !categories.isEmpty() ? "\uD83D\uDCAC" : allIcon;
        if (filter(index) != null) return filter(index).emoticon;
        return switch (index) {
            case BOTS -> "\uD83E\uDD16";
            case CHANNELS -> "\uD83D\uDCE2";
            default -> "\uD83D\uDC65";
        };
    }

    public int count(int index) {
        if (index < 0 || index >= size()) return 0;
        if (isAll(index)) return MessagesStorage.getInstance(account).getMainUnreadCount();
        return filter(index) != null ? Math.max(0, filter(index).unreadCount) : counts[index];
    }

    public List<TLRPC.Dialog> rows(int index) {
        if (index < 0 || index >= size()) return Collections.emptyList();
        return categories.isEmpty() ? controller.topDialogsForPreview(filter(index), LIMIT) : categories.get(index);
    }
}
