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
    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    private static final int TYPE_PREVIEW = 100;
    private record Action(String key, int label, int icon, ConfigItem option) {}

    // Use the very same switches as ChatActivity.fillMessageMenu, including existing backups.
    private static final Action[] ACTIONS = {
            new Action("menuReactions", R.string.Reactions, R.drawable.msg_reactions, NaConfig.INSTANCE.getShowReactions()),
            new Action("messageMenuReply", R.string.Reply, R.drawable.menu_reply, ChatsConfig.messageMenuReply),
            new Action("messageMenuCopy", R.string.Copy, R.drawable.msg_copy, ChatsConfig.messageMenuCopy),
            new Action("messageMenuForward", R.string.Forward, R.drawable.msg_forward, ChatsConfig.messageMenuForward),
            new Action("messageMenuDelete", R.string.Delete, R.drawable.msg_delete, ChatsConfig.messageMenuDelete),
            new Action("messageMenuEdit", R.string.Edit, R.drawable.msg_edit, ChatsConfig.messageMenuEdit),
            new Action("messageMenuPin", R.string.PinMessage, R.drawable.msg_pin, ChatsConfig.messageMenuPin),
            new Action("messageMenuPlugins", R.string.OpenExteraPlugins, R.drawable.msg_plugins, ChatsConfig.messageMenuPlugins),
            new Action("messageMenuAskAi", R.string.OEAiAsk, R.drawable.ai_chat, ChatsConfig.messageMenuAskAi),
            new Action("menuReplyInPrivate", R.string.ReplyInPrivate, R.drawable.msg_message, NaConfig.INSTANCE.getShowReplyInPrivate()),
            new Action("menuCopyLink", R.string.CopyLink, R.drawable.msg_link, NaConfig.INSTANCE.getShowCopyLink()),
            new Action("menuCopyFrame", R.string.CopyVideoFrame, R.drawable.msg_video, NaConfig.INSTANCE.getShowCopyFrame()),
            new Action("menuCopyPhoto", R.string.OEChatsMenuCopyPhoto, R.drawable.msg_copy_photo, NaConfig.INSTANCE.getShowCopyPhoto()),
            new Action("menuCopyAsSticker", R.string.CopyPhotoAsSticker, R.drawable.msg_sticker, NaConfig.INSTANCE.getShowCopyAsSticker()),
            new Action("menuAddToStickers", R.string.AddToStickers, R.drawable.msg_add, NaConfig.INSTANCE.getShowAddToStickers()),
            new Action("menuAddToFavorites", R.string.AddToFavorites, R.drawable.stickers_favorites, NaConfig.INSTANCE.getShowAddToFavorites()),
            new Action("menuNoQuoteForward", R.string.NoQuoteForward, R.drawable.msg_forward_noquote, NaConfig.INSTANCE.getShowNoQuoteForward()),
            new Action("menuSetReminder", R.string.SetReminder, R.drawable.msg_recent, NaConfig.INSTANCE.getShowSetReminder()),
            new Action("menuSave", R.string.OEChatsMenuSave, R.drawable.msg_saved, NekoConfig.showAddToSavedMessages),
            new Action("menuBookmark", R.string.AddBookmark, R.drawable.baseline_bookmark_24, NaConfig.INSTANCE.getShowAddToBookmark()),
            new Action("menuRepeat", R.string.OEChatsMenuRepeat, R.drawable.msg_repeat, NekoConfig.showRepeat),
            new Action("menuRepeatAsCopy", R.string.RepeatAsCopy, R.drawable.msg_copy, NaConfig.INSTANCE.getShowRepeatAsCopy()),
            new Action("menuClear", R.string.OEChatsMenuClear, R.drawable.msg_clear, NekoConfig.showDeleteDownloadedFile),
            new Action("menuHistory", R.string.OEChatsMenuHistory, R.drawable.msg_recent, NekoConfig.showViewHistory),
            new Action("menuTranslate", R.string.Translate, R.drawable.msg_translate, NekoConfig.showTranslate),
            new Action("menuTranslateLlm", R.string.TranslateMessageLLM, R.drawable.ai_chat, NaConfig.INSTANCE.getShowTranslateMessageLLM()),
            new Action("menuShare", R.string.ShareMessages, R.drawable.msg_share, NekoConfig.showShareMessages),
            new Action("menuHide", R.string.Hide, R.drawable.msg_archive_hide, NekoConfig.showMessageHide),
            new Action("menuReport", R.string.OEChatsMenuReport, R.drawable.msg_report, NekoConfig.showReport),
            new Action("menuAdminActions", R.string.EditAdminRights, R.drawable.msg_admins, NekoConfig.showAdminActions),
            new Action("menuPermissions", R.string.ChangePermissions, R.drawable.msg_permissions, NekoConfig.showChangePermissions),
            new Action("menuDetails", R.string.OEChatsMenuDetails, R.drawable.msg_info, NekoConfig.showMessageDetails)
    };

    private int preview, appearance, style, opacity, darkness, elevated, grouped, roundBar, items, start, all;

    static void bindDarkness(TextSettingsCell cell) {
        cell.setTextAndValue(tr("Затемнение меню MD3", "MD3 menu darkening"),
                app.heartgram.tiles.ChatTiles.menuDarkness() + "%", false, true, true);
    }

    static void chooseDarkness(BaseNekoSettingsActivity screen, View row, Runnable refresh) {
        String[] labels = {"0%", "10%", "20%", "30%", "40%", "50%"};
        app.exteraless.appearance.GlassMenuHelper.showChoices(screen, row, labels,
                Math.round(app.heartgram.tiles.ChatTiles.menuDarkness() / 10f), index -> {
                    app.heartgram.HeartGramPrefs.prefs().edit().putInt("md3_menu_darkness", index * 10).apply();
                    refresh.run();
                }, false);
    }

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

    private static final int[] OPACITY = {0, 55, 65, 75, 85, 95, 100};

    private static String[] opacityLabels() {
        return new String[]{tr("Авто", "Auto"), "55%", "65%", "75%", "85%", "95%", "100%"};
    }

    @Override
    protected void updateRows() {
        super.updateRows();
        ChatsConfig.ensureLoaded();
        preview = addRow();
        appearance = addRow();
        style = addRow("messageMenuStyle", "glassMessageMenu", "messageMenu");
        opacity = MessageMenuStyle.current() == MessageMenuStyle.GLASS ? addRow() : -1;
        darkness = MessageMenuStyle.current().tiles() ? addRow() : -1;
        elevated = addRow("elevatedMessageMenu");
        grouped = addRow("groupedMessageMenu");
        roundBar = MessageMenuStyle.current().tiles() && NaConfig.INSTANCE.getGroupedMessageMenu().Bool()
                ? addRow("messageMenuRoundBar") : -1;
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
        if (position == darkness) {
            chooseDarkness(this, view, () -> {
                listAdapter.notifyItemChanged(darkness, PARTIAL);
                listAdapter.notifyItemChanged(preview, PARTIAL);
            });
            return;
        }
        if (position == opacity) {
            var choices = opacityLabels();
            int selected = 0;
            for (int i = 0; i < OPACITY.length; i++) if (OPACITY[i] == MessageMenuStyle.opacity()) selected = i;
            app.exteraless.appearance.GlassMenuHelper.showChoices(this, view, getBaseSimpleGlass().menuFactory,
                    choices, selected, index -> {
                MessageMenuStyle.setOpacity(OPACITY[index]);
                listAdapter.notifyItemChanged(opacity, PARTIAL);
                listAdapter.notifyItemChanged(preview, PARTIAL);
            });
            return;
        }
        if (position == style) {
            MessageMenuStyle[] styles = MessageMenuStyle.values();
            CharSequence[] labels = new CharSequence[styles.length];
            for (int i = 0; i < styles.length; i++) labels[i] = styles[i].label();
            app.exteraless.appearance.GlassMenuHelper.showChoices(this, view, getBaseSimpleGlass().menuFactory,
                    labels, MessageMenuStyle.current().ordinal(), index -> {
                MessageMenuStyle option = styles[index];
                option.select();
                // Opacity and the Material action bar occupy different positions even when counts match.
                updateRows();
                listAdapter.notifyDataSetChanged();
                if (option == MessageMenuStyle.GLASS) offerBlur();
            });
            return;
        }
        if (position == all) {
            boolean enable = count() == 0;
            for (Action action : ACTIONS) action.option.setConfigBool(enable);
            listAdapter.notifyItemRangeChanged(start, ACTIONS.length, PARTIAL);
        } else if (view instanceof TextCheckCell cell) {
            boolean on;
            if (position == elevated) {
                on = !MessageMenuStyle.elevated();
                MessageMenuStyle.setElevated(on);
                if (on) offerBlur();
            } else if (position == grouped) {
                on = NaConfig.INSTANCE.getGroupedMessageMenu().toggleConfigBool();
                updateGroupRows(grouped);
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
                if (position == style || position == opacity || position == darkness || position == all) return TYPE_SETTINGS;
                return TYPE_CHECK;
            }

            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                if (type == TYPE_PREVIEW) {
                    return fullWidthHolder(new MessageMenuPreview(mContext, getResourceProvider()));
                }
                return super.onCreateViewHolder(parent, type);
            }

            @Override
            public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
                View view = holder.itemView;
                if (view instanceof TextCheckCell check) {
                    check.setIcon(position >= start && position < all ? ACTIONS[position - start].icon : 0);
                }
                if (position == preview) {
                    ((MessageMenuPreview) view).refresh(currentAccount);
                } else if (position == appearance || position == items) {
                    ((HeaderCell) view).setText(position == appearance ? tr("Внешний вид", "Appearance") : tr("Пункты меню", "Menu items"));
                } else if (position == darkness) {
                    bindDarkness((TextSettingsCell) view);
                } else if (position == opacity) {
                    int value = MessageMenuStyle.opacity();
                    ((TextSettingsCell) view).setTextAndValue(tr("Непрозрачность стекла", "Glass opacity"),
                            value == 0 ? opacityLabels()[0] : value + "%", false, true, true);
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
