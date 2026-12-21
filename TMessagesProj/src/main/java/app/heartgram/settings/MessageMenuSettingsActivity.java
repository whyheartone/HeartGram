package app.heartgram.settings;

import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.LocaleController.getString;

import app.exteraless.chats.ChatsConfig;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.LiteMode;
import org.telegram.messenger.R;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;

import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;
import xyz.nextalone.nagram.NaConfig;

public final class MessageMenuSettingsActivity extends BaseNekoSettingsActivity {
    private static final int TYPE_PREVIEW = 100;
    private record Action(String key, int label, ConfigItem option) {}

    // Use the very same switches as ChatActivity.fillMessageMenu, including existing backups.
    private static final Action[] ACTIONS = {
            new Action("menuReactions", R.string.Reactions, NaConfig.INSTANCE.getShowReactions()),
            new Action("messageMenuReply", R.string.Reply, ChatsConfig.messageMenuReply),
            new Action("messageMenuCopy", R.string.Copy, ChatsConfig.messageMenuCopy),
            new Action("messageMenuForward", R.string.Forward, ChatsConfig.messageMenuForward),
            new Action("messageMenuDelete", R.string.Delete, ChatsConfig.messageMenuDelete),
            new Action("messageMenuEdit", R.string.Edit, ChatsConfig.messageMenuEdit),
            new Action("messageMenuPin", R.string.PinMessage, ChatsConfig.messageMenuPin),
            new Action("messageMenuPlugins", R.string.OpenExteraPlugins, ChatsConfig.messageMenuPlugins),
            new Action("messageMenuAskAi", R.string.OEAiAsk, ChatsConfig.messageMenuAskAi),
            new Action("menuReplyInPrivate", R.string.ReplyInPrivate, NaConfig.INSTANCE.getShowReplyInPrivate()),
            new Action("menuCopyLink", R.string.CopyLink, NaConfig.INSTANCE.getShowCopyLink()),
            new Action("menuCopyFrame", R.string.CopyVideoFrame, NaConfig.INSTANCE.getShowCopyFrame()),
            new Action("menuCopyPhoto", R.string.OEChatsMenuCopyPhoto, NaConfig.INSTANCE.getShowCopyPhoto()),
            new Action("menuCopyAsSticker", R.string.CopyPhotoAsSticker, NaConfig.INSTANCE.getShowCopyAsSticker()),
            new Action("menuAddToStickers", R.string.AddToStickers, NaConfig.INSTANCE.getShowAddToStickers()),
            new Action("menuAddToFavorites", R.string.AddToFavorites, NaConfig.INSTANCE.getShowAddToFavorites()),
            new Action("menuNoQuoteForward", R.string.NoQuoteForward, NaConfig.INSTANCE.getShowNoQuoteForward()),
            new Action("menuSetReminder", R.string.SetReminder, NaConfig.INSTANCE.getShowSetReminder()),
            new Action("menuSave", R.string.OEChatsMenuSave, NekoConfig.showAddToSavedMessages),
            new Action("menuBookmark", R.string.AddBookmark, NaConfig.INSTANCE.getShowAddToBookmark()),
            new Action("menuRepeat", R.string.OEChatsMenuRepeat, NekoConfig.showRepeat),
            new Action("menuRepeatAsCopy", R.string.RepeatAsCopy, NaConfig.INSTANCE.getShowRepeatAsCopy()),
            new Action("menuClear", R.string.OEChatsMenuClear, NekoConfig.showDeleteDownloadedFile),
            new Action("menuHistory", R.string.OEChatsMenuHistory, NekoConfig.showViewHistory),
            new Action("menuTranslate", R.string.Translate, NekoConfig.showTranslate),
            new Action("menuTranslateLlm", R.string.TranslateMessageLLM, NaConfig.INSTANCE.getShowTranslateMessageLLM()),
            new Action("menuShare", R.string.ShareMessages, NekoConfig.showShareMessages),
            new Action("menuHide", R.string.Hide, NekoConfig.showMessageHide),
            new Action("menuReport", R.string.OEChatsMenuReport, NekoConfig.showReport),
            new Action("menuAdminActions", R.string.EditAdminRights, NekoConfig.showAdminActions),
            new Action("menuPermissions", R.string.ChangePermissions, NekoConfig.showChangePermissions),
            new Action("menuDetails", R.string.OEChatsMenuDetails, NekoConfig.showMessageDetails)
    };

    private int preview, appearance, style, elevated, grouped, roundBar, items, start, all;

    public static String title() {
        return tr("Меню сообщения", "Message Menu");
    }

    private static int count() {
        int count = 0;
        for (Action action : ACTIONS) if (action.option.Bool()) count++;
        return count;
    }

    public static String summary() {
        return MessageMenuStyle.current().shortLabel() + " · " + count() + "/" + ACTIONS.length;
    }

    public static String rowTitle(String key) {
        return switch (key) {
            case "messageMenuStyle" -> tr("Стиль меню", "Menu style");
            case "elevatedMessageMenu" -> tr("Приподнимать сообщение", "Elevate message");
            case "messageMenuRoundBar" -> tr("Скруглять панель действий", "Round the action bar");
            case "groupedMessageMenu" -> getString(R.string.GroupedMessageMenu);
            default -> {
                for (Action action : ACTIONS) if (action.key.equals(key)) yield getString(action.label);
                yield null;
            }
        };
    }

    @Override protected String getKey() { return "messageMenu"; }
    @Override protected String getActionBarTitle() { return title(); }
    @Override public int getSearchGuid() { return 29400; }
    @Override public int getSearchIcon() { return R.drawable.msg_list; }

    @Override
    protected void updateRows() {
        super.updateRows();
        ChatsConfig.ensureLoaded();
        preview = addRow();
        appearance = addRow();
        style = addRow("messageMenuStyle", "glassMessageMenu", "messageMenu");
        elevated = addRow("elevatedMessageMenu");
        grouped = addRow("groupedMessageMenu");
        roundBar = addRow("messageMenuRoundBar");
        items = addRow();
        start = rowCount;
        for (Action action : ACTIONS) addRow(action.key);
        all = addRow();
    }

    private void offerBlur() {
        if (LiteMode.isEnabledSetting(LiteMode.FLAG_CHAT_BLUR) || getParentActivity() == null) return;
        BulletinFactory.of(this).createSimpleBulletin(R.raw.info,
                getString(R.string.OEAppearanceGlassMessageMenuBlurOff), getString(R.string.Enable),
                () -> {
                    LiteMode.toggleFlag(LiteMode.FLAG_CHAT_BLUR, true);
                    if (listAdapter != null) listAdapter.notifyItemChanged(preview);
                }).show();
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == style) {
            MessageMenuStyle[] styles = MessageMenuStyle.values();
            CharSequence[] labels = new CharSequence[styles.length];
            for (int i = 0; i < styles.length; i++) labels[i] = styles[i].label();
            app.exteraless.appearance.GlassMenuHelper.showChoices(this, view, getBaseSimpleGlass().menuFactory,
                    labels, MessageMenuStyle.current().ordinal(), index -> {
                MessageMenuStyle option = styles[index];
                option.select();
                listAdapter.notifyItemChanged(style);
                listAdapter.notifyItemChanged(preview);
                if (option == MessageMenuStyle.GLASS) offerBlur();
            });
            return;
        }
        if (position == all) {
            boolean enable = count() == 0;
            for (Action action : ACTIONS) action.option.setConfigBool(enable);
            listAdapter.notifyItemRangeChanged(start, ACTIONS.length);
        } else if (view instanceof TextCheckCell cell) {
            boolean on;
            if (position == elevated) {
                on = !MessageMenuStyle.elevated();
                MessageMenuStyle.setElevated(on);
                if (on) offerBlur();
            } else if (position == grouped) {
                on = NaConfig.INSTANCE.getGroupedMessageMenu().toggleConfigBool();
            } else if (position == roundBar) {
                on = ChatsConfig.messageMenuRoundBar.toggleConfigBool();
            } else if (position >= start && position < all) {
                on = ACTIONS[position - start].option.toggleConfigBool();
            } else {
                return;
            }
            cell.setChecked(on);
        } else {
            return;
        }
        listAdapter.notifyItemChanged(preview);
        listAdapter.notifyItemChanged(all);
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new BaseListAdapter(context) {
            @Override
            public int getItemViewType(int position) {
                if (position == preview) return TYPE_PREVIEW;
                if (position == appearance || position == items) return TYPE_HEADER;
                if (position == style || position == all) return TYPE_SETTINGS;
                return TYPE_CHECK;
            }

            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                if (type == TYPE_PREVIEW) {
                    return new RecyclerListView.Holder(new MessageMenuPreview(mContext, getResourceProvider()));
                }
                return super.onCreateViewHolder(parent, type);
            }

            @Override
            public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
                View view = holder.itemView;
                if (position == preview) {
                    ((MessageMenuPreview) view).refresh(currentAccount);
                } else if (position == appearance || position == items) {
                    ((HeaderCell) view).setText(position == appearance ? tr("Оформление", "Appearance") : tr("Пункты меню", "Menu items"));
                } else if (position == style) {
                    ((TextSettingsCell) view).setTextAndValue(rowTitle("messageMenuStyle"), MessageMenuStyle.current().shortLabel(), false, true, true);
                } else if (position == elevated) {
                    ((TextCheckCell) view).setTextAndValueAndCheck(rowTitle("elevatedMessageMenu"),
                            tr("Показывать сообщение над меню и размывать фон чата.", "Show the message above the menu and blur the chat behind it."),
                            MessageMenuStyle.elevated(), true, true);
                } else if (position == grouped) {
                    ((TextCheckCell) view).setTextAndValueAndCheck(rowTitle("groupedMessageMenu"),
                            getString(R.string.OEChatsGlassMessageMenuInfo), NaConfig.INSTANCE.getGroupedMessageMenu().Bool(), true, true);
                } else if (position == roundBar) {
                    ((TextCheckCell) view).setTextAndCheck(rowTitle("messageMenuRoundBar"), ChatsConfig.messageMenuRoundBar.Bool(), true, false);
                } else if (position == all) {
                    ((TextSettingsCell) view).setTextAndValue(count() == 0 ? tr("Включить все", "Enable all") : tr("Выключить все", "Disable all"),
                            count() + "/" + ACTIONS.length, false);
                } else {
                    Action action = ACTIONS[position - start];
                    ((TextCheckCell) view).setTextAndCheck(getString(action.label), action.option.Bool(), true, true);
                }
            }
        };
    }
}
