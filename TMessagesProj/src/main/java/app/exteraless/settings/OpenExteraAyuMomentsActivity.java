package app.exteraless.settings;

import app.heartgram.settings.HeartGramOption;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.messages.AyuMessagesController;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextCheckCell2;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ColorPicker;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.Locale;

import app.exteraless.backup.AyuDatabaseImport;
import app.exteraless.drawer.MainMenuItem;
import app.exteraless.drawer.MainMenuLayout;
import app.exteraless.pillstack.PillStackConfig;
import app.exteraless.pillstack.PillType;
import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.filters.RegexFiltersSettingActivity;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.settings.GhostModeActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;
import xyz.nextalone.nagram.NaConfig;

public class OpenExteraAyuMomentsActivity extends BaseNekoSettingsActivity {
    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }


    private static final int TYPE_EXPANDABLE_SWITCH = 104;
    private static final int TYPE_ROUND_CHECK = 105;
    private static final int SAVE_MEDIA_TOTAL = 5;
    private static final int DATABASE_IMPORT_REQUEST_CODE = 41;

    /** Булевы функции секции; режим призрака гасится отдельно — он не один ConfigItem. */
    private static final ConfigItem[] AYU_FEATURE_CONFIGS = {
            NaConfig.INSTANCE.getRegexFiltersEnabled(),
            NaConfig.INSTANCE.getSaveLocalLastSeen(),
            NaConfig.INSTANCE.getSaveReadDate(),
            NaConfig.INSTANCE.getEnableSaveDeletedMessages(),
            NaConfig.INSTANCE.getEnableSaveEditsHistory(),
            NaConfig.INSTANCE.getMessageSavingSaveMedia(),
            NaConfig.INSTANCE.getSaveDeletedMessageForBotUser(),
            NaConfig.INSTANCE.getSaveDeletedMessageForBot(),
            NaConfig.INSTANCE.getTranslucentDeletedMessages(),
            NaConfig.INSTANCE.getUseDeletedIcon(),
            NaConfig.INSTANCE.getForwardProtectedAsCopy(),
            NaConfig.INSTANCE.getAskBeforeOpeningStory(),
    };

    private int headerRow;
    private int ghostRow;
    private int askStoryRow;
    private int ghostDividerRow;
    private int savingHeaderRow;
    private int savingDividerRow;
    private int deletedHeaderRow;
    private int deletedDividerRow;
    private int otherHeaderRow;
    private int otherDividerRow;
    private int dangerHeaderRow;
    private int regexRow;
    private int saveLastSeenRow;
    private int saveReadDateRow;
    private int saveDeletedRow;
    private int saveEditsRow;
    private int saveFormattingRow;
    private int saveReactionsRow;
    private int deletedExceptionsModeRow;
    private int deletedExceptionsListRow;
    private int editedExceptionsModeRow;
    private int editedExceptionsListRow;
    private int saveInArchivedRow;
    private int saveMediaRow;
    private int saveMediaPrivateChatsRow;
    private int saveMediaPublicChannelsRow;
    private int saveMediaPrivateChannelsRow;
    private int saveMediaPublicGroupsRow;
    private int saveMediaPrivateGroupsRow;
    private boolean saveMediaExpanded;
    private int botUserRow;
    private int botChatRow;
    private int saveDeletedPrivateRow;
    private int saveDeletedGroupsRow;
    private int saveDeletedChannelsRow;
    private int replyToDeletedRow;
    private int translucentRow;
    private int deletedIconRow;
    private int deletedMarkRow;
    private int deletedMarkColorRow;
    private int forwardProtectedRow;
    private int localPremiumRow = -1;
    private int sensitiveContentRow = -1;
    private boolean sensitiveEnabled;
    private boolean sensitiveCanChange;
    private int exportDbRow;
    private int importDbRow;
    private int disableAllRow;
    private int clearDbRow;
    private int dividerRow;

    public OpenExteraAyuMomentsActivity() {
        super();
    }

    @Override
    public boolean onFragmentCreate() {
        AyuData.loadSizes(this::refreshAyuDataSize);
        return super.onFragmentCreate();
    }

    @Override
    protected void updateRows() {
        super.updateRows();

        headerRow = addRow("ayuHeader");
        ghostRow = addRow("ayuGhost");
        askStoryRow = addRow(NaConfig.INSTANCE.getAskBeforeOpeningStory().getKey());
        ghostDividerRow = addRow();

        boolean saveDeleted = NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool();
        boolean saveEdits = NaConfig.INSTANCE.getEnableSaveEditsHistory().Bool();
        saveMediaRow = botUserRow = botChatRow = translucentRow = saveFormattingRow = saveReactionsRow = -1;
        deletedExceptionsModeRow = deletedExceptionsListRow = editedExceptionsModeRow = editedExceptionsListRow = -1;
        saveDeletedPrivateRow = saveDeletedGroupsRow = saveDeletedChannelsRow = -1;
        replyToDeletedRow = deletedIconRow = deletedMarkRow = deletedMarkColorRow = -1;
        saveMediaPrivateChatsRow = saveMediaPublicChannelsRow = saveMediaPrivateChannelsRow = -1;
        saveMediaPublicGroupsRow = saveMediaPrivateGroupsRow = -1;
        deletedHeaderRow = deletedDividerRow = -1;

        savingHeaderRow = addRow("ayuSavingHeader");
        saveDeletedRow = addRow(NaConfig.INSTANCE.getEnableSaveDeletedMessages().getKey());
        if (saveDeleted) {
            deletedExceptionsModeRow = addRow(NaConfig.INSTANCE.getSaveDeletedExceptionsMode().getKey());
            deletedExceptionsListRow = addRow("deletedExceptionsList");
        }
        saveEditsRow = addRow(NaConfig.INSTANCE.getEnableSaveEditsHistory().getKey());
        if (saveEdits) {
            editedExceptionsModeRow = addRow(NaConfig.INSTANCE.getSaveEditedExceptionsMode().getKey());
            editedExceptionsListRow = addRow("editedExceptionsList");
        }
        addRow("revision_diff");
        if (saveDeleted || saveEdits) {
            saveFormattingRow = addRow(NaConfig.INSTANCE.getAyuSaveFormatting().getKey());
        }
        if (saveDeleted) {
            saveReactionsRow = addRow(NaConfig.INSTANCE.getAyuSaveReactions().getKey());
        }
        saveInArchivedRow = addRow("saveInArchived");
        if (saveDeleted) {
            saveMediaRow = addRow(NaConfig.INSTANCE.getMessageSavingSaveMedia().getKey());
            if (saveMediaExpanded) {
                saveMediaPrivateChatsRow = addRow();
                saveMediaPublicChannelsRow = addRow();
                saveMediaPrivateChannelsRow = addRow();
                saveMediaPublicGroupsRow = addRow();
                saveMediaPrivateGroupsRow = addRow();
            }
            saveDeletedPrivateRow = addRow(NaConfig.INSTANCE.getSaveDeletedInPrivateChats().getKey());
            saveDeletedGroupsRow = addRow(NaConfig.INSTANCE.getSaveDeletedInGroups().getKey());
            saveDeletedChannelsRow = addRow(NaConfig.INSTANCE.getSaveDeletedInChannels().getKey());
            botUserRow = addRow(NaConfig.INSTANCE.getSaveDeletedMessageForBotUser().getKey());
            if (NaConfig.INSTANCE.getSaveDeletedMessageForBotUser().Bool()) {
                botChatRow = addRow(NaConfig.INSTANCE.getSaveDeletedMessageForBot().getKey());
            }
        }
        saveLastSeenRow = addRow(NaConfig.INSTANCE.getSaveLocalLastSeen().getKey());
        saveReadDateRow = addRow(NaConfig.INSTANCE.getSaveReadDate().getKey());
        savingDividerRow = addRow();

        if (saveDeleted) {
            deletedHeaderRow = addRow("ayuDeletedHeader");
            replyToDeletedRow = addRow(NaConfig.INSTANCE.getReplyToDeletedAsQuote().getKey());
            translucentRow = addRow(NaConfig.INSTANCE.getTranslucentDeletedMessages().getKey());
            deletedIconRow = addRow(NaConfig.INSTANCE.getUseDeletedIcon().getKey());
            if (!NaConfig.INSTANCE.getUseDeletedIcon().Bool()) {
                deletedMarkRow = addRow(NaConfig.INSTANCE.getCustomDeletedMark().getKey());
            }
            deletedMarkColorRow = addRow(NaConfig.INSTANCE.getDeletedMarkColor().getKey());
            deletedDividerRow = addRow();
        }

        otherHeaderRow = addRow("ayuOtherHeader");
        regexRow = addRow(NaConfig.INSTANCE.getRegexFiltersEnabled().getKey());
        forwardProtectedRow = addRow(NaConfig.INSTANCE.getForwardProtectedAsCopy().getKey());
        localPremiumRow = addRow("localPremium");
        sensitiveContentRow = addRow("sensitiveDisableFiltering", "SensitiveDisableFiltering");
        exportDbRow = addRow("databaseExport");
        importDbRow = addRow("databaseImport");
        otherDividerRow = addRow();

        dangerHeaderRow = addRow("ayuDangerHeader");
        disableAllRow = addRow("ayuDisableAll");
        clearDbRow = addRow("ayuClearDatabase");
        dividerRow = addRow();
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.OEGeneralAyuMoments);
    }

    @Override
    public int getSearchGuid() {
        return 27000;
    }

    @Override
    public int getSearchIcon() {
        return R.drawable.ayu_ghost;
    }

    @Override
    public String getSearchPrefix() {
        return "OEAyu";
    }

    @Override
    protected String getKey() {
        return "exteraless_ayumoments";
    }

    @Override
    public void onResume() {
        super.onResume();
        org.telegram.tgnet.tl.TL_account.contentSettings cached = getMessagesController().getContentSettings();
        if (cached != null) {
            sensitiveEnabled = cached.sensitive_enabled;
            sensitiveCanChange = cached.sensitive_can_change;
        } else {
            sensitiveEnabled = getMessagesController().showSensitiveContent();
        }
        getMessagesController().getContentSettings(settings -> {
            if (settings != null) {
                sensitiveEnabled = settings.sensitive_enabled;
                sensitiveCanChange = settings.sensitive_can_change;
                if (listAdapter != null) {
                    listAdapter.notifyDataSetChanged();
                }
            }
        });
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (HeartGramOption.toggle(rowMapReverse.get(position), view)) return;
        if (position == ghostRow) {
            presentFragment(new GhostModeActivity());
        } else if (position == askStoryRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getAskBeforeOpeningStory(), false);
        } else if (position == regexRow) {
            // Как в эталоне: тап по тексту ведёт в список фильтров, тап по переключателю — включает.
            boolean onSwitch = LocaleController.isRTL
                    ? x <= AndroidUtilities.dp(76)
                    : x >= view.getMeasuredWidth() - AndroidUtilities.dp(76);
            if (onSwitch) {
                toggleAyuConfig(view, NaConfig.INSTANCE.getRegexFiltersEnabled(), false);
            } else {
                presentFragment(new RegexFiltersSettingActivity());
            }
        } else if (position == saveLastSeenRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getSaveLocalLastSeen(), false);
        } else if (position == saveReadDateRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getSaveReadDate(), false);
        } else if (position == saveDeletedRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getEnableSaveDeletedMessages(), true);
        } else if (position == deletedExceptionsModeRow) {
            showSaveExceptionsModeDialog(view, NaConfig.INSTANCE.getSaveDeletedExceptionsMode(), deletedExceptionsModeRow);
        } else if (position == deletedExceptionsListRow) {
            showSaveExclusionsSheet(false);
        } else if (position == saveEditsRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getEnableSaveEditsHistory(), true);
        } else if (position == editedExceptionsModeRow) {
            showSaveExceptionsModeDialog(view, NaConfig.INSTANCE.getSaveEditedExceptionsMode(), editedExceptionsModeRow);
        } else if (position == editedExceptionsListRow) {
            showSaveExclusionsSheet(true);
        } else if (position == saveFormattingRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getAyuSaveFormatting(), false);
        } else if (position == saveReactionsRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getAyuSaveReactions(), false);
        } else if (position == saveInArchivedRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getSaveInArchivedChats(), false);
        } else if (position == saveMediaRow) {
            saveMediaExpanded = !saveMediaExpanded;
            updateGroupRows(position);
        } else if (position == saveMediaPrivateChatsRow) {
            toggleSaveMediaKind(view, NaConfig.INSTANCE.getSaveMediaInPrivateChats());
        } else if (position == saveMediaPublicChannelsRow) {
            toggleSaveMediaKind(view, NaConfig.INSTANCE.getSaveMediaInPublicChannels());
        } else if (position == saveMediaPrivateChannelsRow) {
            toggleSaveMediaKind(view, NaConfig.INSTANCE.getSaveMediaInPrivateChannels());
        } else if (position == saveMediaPublicGroupsRow) {
            toggleSaveMediaKind(view, NaConfig.INSTANCE.getSaveMediaInPublicGroups());
        } else if (position == saveMediaPrivateGroupsRow) {
            toggleSaveMediaKind(view, NaConfig.INSTANCE.getSaveMediaInPrivateGroups());
        } else if (position == botUserRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getSaveDeletedMessageForBotUser(), true);
        } else if (position == botChatRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getSaveDeletedMessageForBot(), false);
        } else if (position == saveDeletedPrivateRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getSaveDeletedInPrivateChats(), false);
        } else if (position == saveDeletedGroupsRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getSaveDeletedInGroups(), false);
        } else if (position == saveDeletedChannelsRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getSaveDeletedInChannels(), false);
        } else if (position == replyToDeletedRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getReplyToDeletedAsQuote(), false);
        } else if (position == translucentRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getTranslucentDeletedMessages(), false);
        } else if (position == deletedIconRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getUseDeletedIcon(), true);
        } else if (position == deletedMarkRow) {
            showDeletedMarkDialog();
        } else if (position == deletedMarkColorRow) {
            showDeletedMarkColorPicker();
        } else if (position == forwardProtectedRow) {
            toggleAyuConfig(view, NaConfig.INSTANCE.getForwardProtectedAsCopy(), false);
        } else if (position == localPremiumRow) {
            boolean on = NekoConfig.localPremium.toggleConfigBool();
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(on);
            }
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.mainUserInfoChanged);
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.reloadInterface);
        } else if (position == sensitiveContentRow) {
            if (sensitiveCanChange && getParentActivity() != null) {
                sensitiveEnabled = !sensitiveEnabled;
                getMessagesController().setContentSettings(sensitiveEnabled);
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setChecked(sensitiveEnabled);
                }
            }
        } else if (position == exportDbRow) {
            AyuData.exportAyuDatabase(this);
        } else if (position == importDbRow) {
            openDatabasePicker();
        } else if (position == disableAllRow) {
            showDisableAllDialog();
        } else if (position == clearDbRow) {
            showClearAyuDatabaseDialog();
        }
    }

    /**
     * Убирает быстрые переключатели призрака. Раскладку меню трогаем только если она
     * уже своя: пункта нет в раскладке по умолчанию, а запись без нужды сделала бы
     * её кастомной и заморозила текущий состав.
     */
    private void removeGhostShortcuts() {
        PillStackConfig.setPillActive(PillType.GHOST.id, false);
        PillStackConfig.savePillsLayout();

        final int ghostId = MainMenuItem.GHOST_MODE.getId();
        final ArrayList<Integer> layout = MainMenuLayout.getLayoutMutable();
        if (layout.remove((Integer) ghostId)) {
            final ArrayList<Integer> hidden = MainMenuLayout.getHiddenItemsMutable();
            if (!hidden.contains(ghostId)) {
                hidden.add(ghostId);
            }
            MainMenuLayout.save(layout, hidden);
        }
    }

    private void openDatabasePicker() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(intent, DATABASE_IMPORT_REQUEST_CODE);
        } catch (Exception e) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, getString(R.string.ErrorOccurred)).show();
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != DATABASE_IMPORT_REQUEST_CODE) {
            super.onActivityResultFragment(requestCode, resultCode, data);
            return;
        }
        if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            AyuDatabaseImport.importFromUri(this, data.getData());
        }
    }

    private void showDisableAllDialog() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        new AlertDialog.Builder(context, getResourceProvider())
                .setTitle(getString(R.string.OEGeneralAyuMomentsDisableAll))
                .setMessage(getString(R.string.AreYouSure))
                .setPositiveButton(getString(R.string.OK), (dialog, which) -> disableAllFeatures())
                .setNegativeButton(getString(R.string.Cancel), (d, w) -> d.dismiss())
                .makeRed(AlertDialog.BUTTON_POSITIVE)
                .show();
    }

    private void disableAllFeatures() {
        for (ConfigItem config : AYU_FEATURE_CONFIGS) {
            if (config.Bool()) {
                config.setConfigBool(false);
            }
        }
        // Через toggle, а не setGhostMode: он же отправляет пакет онлайна,
        // без которого мы останемся невидимыми уже без своего ведома.
        if (NekoConfig.isGhostModeActive()) {
            NekoConfig.toggleGhostMode();
            NotificationCenter.getInstance(currentAccount)
                    .postNotificationName(NotificationCenter.mainUserInfoChanged);
        }
        removeGhostShortcuts();
        rebuildRowsAndNotify();
    }

    private void rebuildRowsAndNotify() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    /** Заголовок берётся из ключа настройки — так же, как это делают ячейки NagramX. */
    private void bindAyuCheck(TextCheckCell cell, int titleRes, ConfigItem config, boolean divider) {
        cell.setTextAndCheck(getString(titleRes), config.Bool(), divider);
    }

    /** Переключает пункт AyuMoments; rebuild нужен там, где от него зависит состав строк. */
    private void toggleAyuConfig(View view, ConfigItem config, boolean affectsRows) {
        boolean enabled = config.toggleConfigBool();
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(enabled);
        }
        if (affectsRows) {
            rebuildRowsAndNotify();
        }
    }

    private void toggleSaveMediaKind(View view, ConfigItem config) {
        boolean enabled = config.toggleConfigBool();
        if (view instanceof CheckBoxCell) {
            ((CheckBoxCell) view).setChecked(enabled, true);
        }
        if (listAdapter != null && saveMediaRow >= 0) {
            listAdapter.notifyItemChanged(saveMediaRow, PARTIAL);
        }
    }

    private ConfigItem[] saveMediaKinds() {
        return new ConfigItem[]{
                NaConfig.INSTANCE.getSaveMediaInPrivateChats(),
                NaConfig.INSTANCE.getSaveMediaInPublicChannels(),
                NaConfig.INSTANCE.getSaveMediaInPrivateChannels(),
                NaConfig.INSTANCE.getSaveMediaInPublicGroups(),
                NaConfig.INSTANCE.getSaveMediaInPrivateGroups(),
        };
    }

    private int saveMediaSelectedCount() {
        int selected = 0;
        for (ConfigItem config : saveMediaKinds()) {
            if (config.Bool()) {
                selected++;
            }
        }
        return selected;
    }

    private void toggleSaveMedia() {
        ConfigItem master = NaConfig.INSTANCE.getMessageSavingSaveMedia();
        boolean enable = !master.Bool();
        master.setConfigBool(enable);
        if (enable && saveMediaSelectedCount() == 0) {
            for (ConfigItem config : saveMediaKinds()) {
                config.setConfigBool(true);
            }
        }
        if (listAdapter != null && saveMediaRow >= 0) {
            int last = saveMediaExpanded ? saveMediaPrivateGroupsRow : saveMediaRow;
            listAdapter.notifyItemRangeChanged(saveMediaRow, last - saveMediaRow + 1, PARTIAL);
        }
    }

    private static String ratio(int selected, int total) {
        return String.format(Locale.getDefault(), "%d/%d", selected, total);
    }

    private void refreshAyuDataSize() {
        if (clearDbRow >= 0 && listAdapter != null) {
            listAdapter.notifyItemChanged(clearDbRow);
        }
    }

    /** Долгое нажатие на «Исключения»: режим выбирается сразу в меню у строки, без отдельного окна. */
    @Override
    protected boolean onItemLongClick(View view, int position, float x, float y) {
        if (position == deletedExceptionsListRow || position == editedExceptionsListRow) {
            showSaveExclusionsSheet(position == editedExceptionsListRow);
            return true;
        }
        if (position != deletedExceptionsModeRow && position != editedExceptionsModeRow) {
            return super.onItemLongClick(view, position, x, y);
        }
        final boolean edits = position == editedExceptionsModeRow;
        final ConfigItem config = edits
                ? NaConfig.INSTANCE.getSaveEditedExceptionsMode()
                : NaConfig.INSTANCE.getSaveDeletedExceptionsMode();
        final int row = position;
        org.telegram.ui.Components.ItemOptions options = app.exteraless.appearance.GlassMenuHelper.newChoiceMenu(this, view);
        options.addChecked(config.Int() != 1, getString(R.string.SaveExceptionsAllExceptSelected), () -> {
            config.setConfigInt(0);
            if (listAdapter != null) {
                listAdapter.notifyItemChanged(row);
            }
        });
        options.addChecked(config.Int() == 1, getString(R.string.SaveExceptionsOnlySelected), () -> {
            config.setConfigInt(1);
            if (listAdapter != null) {
                listAdapter.notifyItemChanged(row);
            }
        });
        options.addGap();
        options.add(R.drawable.msg_list, app.heartgram.HeartGramLabels.tr("Список исключений...", "Exceptions list..."),
                () -> showSaveExclusionsSheet(edits));
        options.show();
        return true;
    }

    private void showSaveExceptionsModeDialog(View anchor, ConfigItem config, int row) {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        String[] modes = {
                getString(R.string.SaveExceptionsAllExceptSelected),
                getString(R.string.SaveExceptionsOnlySelected)
        };
        app.exteraless.appearance.GlassMenuHelper.showChoices(this, anchor, modes, config.Int() == 1 ? 1 : 0, which -> {
            config.setConfigInt(which);
            if (listAdapter != null) listAdapter.notifyItemChanged(row);
        }, false);
    }

    private int saveExceptionsTitle(ConfigItem config) {
        return config == NaConfig.INSTANCE.getSaveEditedExceptionsMode()
                ? R.string.SaveEditedExceptionsMode : R.string.SaveDeletedExceptionsMode;
    }

    private String getSaveExceptionsModeValue(ConfigItem config) {
        return getString(config.Int() == 1 ? R.string.SaveExceptionsOnlySelected : R.string.SaveExceptionsAllExceptSelected);
    }

    private String getSaveExclusionsCountValue(boolean edits) {
        int count = com.radolyn.ayugram.messages.AyuSavePreferences.getSaveExclusionIds(edits).size();
        if (count == 0) {
            return app.heartgram.HeartGramLabels.tr("Пусто", "Empty");
        }
        return app.heartgram.HeartGramLabels.tr("Выбрано: ", "Selected: ") + count;
    }

    private void showSaveExclusionsSheet(boolean edits) {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        BottomSheet sheet = new BottomSheet(activity, false, getResourceProvider());
        sheet.setApplyTopPadding(false);
        sheet.setApplyBottomPadding(false);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(14), AndroidUtilities.dp(16), AndroidUtilities.dp(16) + AndroidUtilities.navigationBarHeight);

        TextView title = new TextView(activity);
        title.setText(app.heartgram.HeartGramLabels.tr(
                edits ? "Исключения (изменённые)" : "Исключения (удалённые)",
                edits ? "Exceptions (edited)" : "Exceptions (deleted)"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        root.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4, 0, 4, 4));

        ConfigItem modeConfig = edits ? NaConfig.INSTANCE.getSaveEditedExceptionsMode() : NaConfig.INSTANCE.getSaveDeletedExceptionsMode();
        TextView subtitle = new TextView(activity);
        subtitle.setTypeface(org.telegram.messenger.AndroidUtilities.regular());
        subtitle.setText(getSaveExceptionsModeValue(modeConfig));
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        subtitle.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        root.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4, 0, 4, 12));

        TextView addBtn = new TextView(activity);
        addBtn.setText(app.heartgram.HeartGramLabels.tr("+ Добавить чат или пользователя", "+ Add chat or user"));
        addBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14.5f);
        addBtn.setTypeface(AndroidUtilities.bold());
        addBtn.setGravity(Gravity.CENTER);
        addBtn.setTextColor(getThemedColor(Theme.key_featuredStickers_buttonText));
        int accent = getThemedColor(Theme.key_featuredStickers_addButton);
        addBtn.setBackground(Theme.createSimpleSelectorRoundRectDrawable(AndroidUtilities.dp(12), accent, Theme.blendOver(accent, 0x22FFFFFF)));
        addBtn.setOnClickListener(v -> {
            sheet.dismiss();
            android.os.Bundle args = new android.os.Bundle();
            args.putBoolean("onlySelect", true);
            args.putInt("dialogsType", 0);
            org.telegram.ui.DialogsActivity dialogsActivity = new org.telegram.ui.DialogsActivity(args);
            dialogsActivity.setDelegate((fragment, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
                if (dids != null) {
                    for (int i = 0; i < dids.size(); i++) {
                        long did = dids.get(i).dialogId;
                        if (edits) {
                            com.radolyn.ayugram.messages.AyuSavePreferences.setSaveEditedExclusion(did, true);
                        } else {
                            com.radolyn.ayugram.messages.AyuSavePreferences.setSaveDeletedExclusion(did, true);
                        }
                    }
                    if (listAdapter != null) {
                        int row = edits ? editedExceptionsListRow : deletedExceptionsListRow;
                        if (row >= 0) {
                            listAdapter.notifyItemChanged(row);
                        }
                    }
                }
                dialogsActivity.finishFragment();
                AndroidUtilities.runOnUIThread(() -> showSaveExclusionsSheet(edits), 160);
                return true;
            });
            presentFragment(dialogsActivity);
        });
        root.addView(addBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46, 0, 0, 0, 12));

        LinearLayout listContainer = new LinearLayout(activity);
        listContainer.setOrientation(LinearLayout.VERTICAL);

        final Runnable[] rebuildList = new Runnable[1];
        rebuildList[0] = () -> {
            listContainer.removeAllViews();
            ArrayList<Long> ids = com.radolyn.ayugram.messages.AyuSavePreferences.getSaveExclusionIds(edits);
            if (listAdapter != null) {
                int row = edits ? editedExceptionsListRow : deletedExceptionsListRow;
                if (row >= 0) {
                    listAdapter.notifyItemChanged(row);
                }
            }
            if (ids.isEmpty()) {
                TextView empty = new TextView(activity);
                empty.setTypeface(org.telegram.messenger.AndroidUtilities.regular());
                empty.setText(app.heartgram.HeartGramLabels.tr(
                        "Список пуст. Нажмите кнопку выше, чтобы добавить чат, группу, канал или пользователя.",
                        "List is empty. Tap above to add a chat, group, channel or user."));
                empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13.5f);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(20), AndroidUtilities.dp(12), AndroidUtilities.dp(20));
                empty.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
                listContainer.addView(empty, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
                return;
            }
            org.telegram.messenger.MessagesController mc = getMessagesController();
            for (Long absId : ids) {
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));
                row.setBackground(Theme.createRadSelectorDrawable(getThemedColor(Theme.key_listSelector), 12, 12));

                org.telegram.tgnet.TLRPC.User user = mc.getUser(absId);
                org.telegram.tgnet.TLRPC.Chat chat = user == null ? mc.getChat(absId) : null;

                org.telegram.ui.Components.BackupImageView avatar = new org.telegram.ui.Components.BackupImageView(activity);
                avatar.setRoundRadius(AndroidUtilities.dp(20));
                org.telegram.ui.Components.AvatarDrawable ad = new org.telegram.ui.Components.AvatarDrawable();
                if (user != null) {
                    ad.setInfo(currentAccount, user);
                    avatar.setForUserOrChat(user, ad);
                } else if (chat != null) {
                    ad.setInfo(currentAccount, chat);
                    avatar.setForUserOrChat(chat, ad);
                } else {
                    ad.setInfo(absId, "?", "");
                    avatar.setImageDrawable(ad);
                }
                row.addView(avatar, LayoutHelper.createLinear(40, 40, 0, 0, 12, 0));

                LinearLayout col = new LinearLayout(activity);
                col.setOrientation(LinearLayout.VERTICAL);
                TextView name = new TextView(activity);
                String displayName = user != null ? org.telegram.messenger.UserObject.getUserName(user)
                        : (chat != null && chat.title != null ? chat.title : "ID: " + absId);
                name.setText(displayName);
                name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
                name.setTypeface(AndroidUtilities.bold());
                name.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(name);

                TextView sub = new TextView(activity);
                sub.setTypeface(org.telegram.messenger.AndroidUtilities.regular());
                sub.setText(app.heartgram.HeartGramLabels.tr("Нажмите или зажмите, чтобы убрать • ", "Tap or hold to remove • ") + "ID " + absId);
                sub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
                sub.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
                col.addView(sub);
                row.addView(col, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

                android.widget.ImageView del = new android.widget.ImageView(activity);
                del.setImageResource(R.drawable.msg_delete);
                del.setColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteGrayIcon));
                del.setScaleType(android.widget.ImageView.ScaleType.CENTER);
                row.addView(del, LayoutHelper.createLinear(36, 36));

                View.OnClickListener removeAction = v -> {
                    if (edits) {
                        com.radolyn.ayugram.messages.AyuSavePreferences.setSaveEditedExclusion(absId, false);
                    } else {
                        com.radolyn.ayugram.messages.AyuSavePreferences.setSaveDeletedExclusion(absId, false);
                    }
                    rebuildList[0].run();
                };
                row.setOnClickListener(removeAction);
                row.setOnLongClickListener(v -> {
                    removeAction.onClick(v);
                    return true;
                });
                listContainer.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 2));
            }
        };
        rebuildList[0].run();

        android.widget.ScrollView scroll = new android.widget.ScrollView(activity);
        scroll.addView(listContainer, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        root.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        sheet.setCustomView(root);
        showDialog(sheet);
    }

    private void showDeletedMarkDialog() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        ConfigItem config = NaConfig.INSTANCE.getCustomDeletedMark();

        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(getString(R.string.CustomDeletedMark));

        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(LinearLayout.VERTICAL);

        EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        editText.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        editText.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        editText.setHandlesColor(Theme.getColor(Theme.key_chat_TextSelectionCursor));
        editText.setFocusable(true);
        editText.setBackground(null);
        editText.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField),
                Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated),
                Theme.getColor(Theme.key_text_RedRegular));
        editText.setPadding(0, 0, 0, AndroidUtilities.dp(6));
        editText.setText(config.String());
        editText.requestFocus();
        linearLayout.addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT,
                LayoutHelper.WRAP_CONTENT, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(10), 0));

        builder.setPositiveButton(getString(R.string.OK), null);
        builder.setView(linearLayout);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            config.setConfigString(editText.getText().toString());
            dialog.dismiss();
            if (listAdapter != null && deletedMarkRow >= 0) {
                listAdapter.notifyItemChanged(deletedMarkRow);
            }
        }));
        showDialog(dialog);
    }

    private void showDeletedMarkColorPicker() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        ColorPicker colorPicker = new ColorPicker(context, false, (color, num, applyNow) ->
                NaConfig.INSTANCE.getDeletedMarkColor().setConfigInt(color)) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(300), MeasureSpec.EXACTLY));
            }
        };
        int color = NaConfig.INSTANCE.getDeletedMarkColor().Int();
        colorPicker.setColor(color == 0 ? getThemedColor(Theme.key_chat_messageTextIn) : color, 0);
        colorPicker.setType(-1, true, 1, 1, false, 0, false);
        BottomSheet bottomSheet = new BottomSheet(context, false);
        LinearLayout sheetLayout = new LinearLayout(context);
        sheetLayout.setOrientation(LinearLayout.VERTICAL);
        sheetLayout.addView(colorPicker, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        TextView resetButton = new TextView(context);
        resetButton.setText(getString(R.string.DeletedMarkColorDefault));
        resetButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        resetButton.setTypeface(AndroidUtilities.bold());
        resetButton.setGravity(Gravity.CENTER);
        resetButton.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlueText4));
        resetButton.setBackground(Theme.createSelectorDrawable(Theme.multAlpha(getThemedColor(Theme.key_windowBackgroundWhiteBlueText4), 0.12f), Theme.RIPPLE_MASK_ROUNDRECT_6DP));
        resetButton.setOnClickListener(v -> {
            NaConfig.INSTANCE.getDeletedMarkColor().setConfigInt(0);
            bottomSheet.dismiss();
        });
        sheetLayout.addView(resetButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 8, 16, 8));
        bottomSheet.setCustomView(sheetLayout);
        bottomSheet.setOnDismissListener(dialog -> {
            if (listAdapter != null && deletedMarkColorRow >= 0) {
                listAdapter.notifyItemChanged(deletedMarkColorRow);
            }
        });
        bottomSheet.show();
    }

    private String getDeletedMarkColorValue() {
        int color = NaConfig.INSTANCE.getDeletedMarkColor().Int();
        return color == 0
                ? getString(R.string.DeletedMarkColorDefault)
                : String.format(Locale.US, "#%08X", color);
    }

    private void showClearAyuDatabaseDialog() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        new AlertDialog.Builder(context, getResourceProvider())
                .setTitle(getString(R.string.ClearMessageDatabase))
                .setMessage(getString(R.string.AreYouSure))
                .setPositiveButton(getString(R.string.Clear), (dialog, which) -> {
                    AlertDialog progressDialog = new AlertDialog(context, AlertDialog.ALERT_TYPE_SPINNER);
                    progressDialog.setCanCancel(false);
                    progressDialog.show();
                    Utilities.globalQueue.postRunnable(() -> {
                        AyuMessagesController.getInstance().clean();
                        AndroidUtilities.runOnUIThread(() -> {
                            progressDialog.dismiss();
                            BulletinFactory.of(this)
                                    .createSimpleBulletin(R.raw.done, getString(R.string.ClearMessageDatabaseNotification))
                                    .show();
                        });
                        AyuData.loadSizes(this::refreshAyuDataSize);
                    });
                })
                .setNegativeButton(getString(R.string.Cancel), (d, w) -> d.dismiss())
                .makeRed(AlertDialog.BUTTON_POSITIVE)
                .show();
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view;
            switch (viewType) {
                case TYPE_EXPANDABLE_SWITCH:
                    view = new TextCheckCell2(mContext);
                    view.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    break;
                case TYPE_ROUND_CHECK: {
                    CheckBoxCell checkBoxCell = new CheckBoxCell(mContext, 4, 21, resourcesProvider);
                    checkBoxCell.getCheckBoxRound().setColor(Theme.key_switch2TrackChecked,
                            Theme.key_radioBackground, Theme.key_checkboxCheck);
                    checkBoxCell.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    view = checkBoxCell;
                    break;
                }
                default:
                    return super.onCreateViewHolder(parent, viewType);
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int type = holder.getItemViewType();
            if (type == TYPE_EXPANDABLE_SWITCH || type == TYPE_ROUND_CHECK) {
                return true;
            }
            return super.isEnabled(holder);
        }

        @Override
        protected boolean isSectionContent(int viewType) {
            if (viewType == TYPE_EXPANDABLE_SWITCH || viewType == TYPE_ROUND_CHECK) {
                return true;
            }
            return super.isSectionContent(viewType);
        }

        private void bindSaveMediaGroup(TextCheckCell2 cell, boolean partial) {
            cell.useStandardSwitchColors();
            int selected = saveMediaSelectedCount();
            cell.setTextAndCheck(getString(R.string.MessageSavingSaveMedia),
                    NaConfig.INSTANCE.getMessageSavingSaveMedia().Bool(), saveMediaExpanded, partial);
            cell.setCollapseArrow(ratio(selected, SAVE_MEDIA_TOTAL), !saveMediaExpanded, partial,
                    OpenExteraAyuMomentsActivity.this::toggleSaveMedia);
        }

        private void bindSaveMediaKind(CheckBoxCell cell, int position, boolean partial) {
            if (position == saveMediaPrivateChatsRow) {
                cell.setText(getString(R.string.MessageSavingSaveMediaInPrivateChats), "",
                        NaConfig.INSTANCE.getSaveMediaInPrivateChats().Bool(), true, partial);
            } else if (position == saveMediaPublicChannelsRow) {
                cell.setText(getString(R.string.MessageSavingSaveMediaInPublicChannels), "",
                        NaConfig.INSTANCE.getSaveMediaInPublicChannels().Bool(), true, partial);
            } else if (position == saveMediaPrivateChannelsRow) {
                cell.setText(getString(R.string.MessageSavingSaveMediaInPrivateChannels), "",
                        NaConfig.INSTANCE.getSaveMediaInPrivateChannels().Bool(), true, partial);
            } else if (position == saveMediaPublicGroupsRow) {
                cell.setText(getString(R.string.MessageSavingSaveMediaInPublicGroups), "",
                        NaConfig.INSTANCE.getSaveMediaInPublicGroups().Bool(), true, partial);
            } else if (position == saveMediaPrivateGroupsRow) {
                cell.setText(getString(R.string.MessageSavingSaveMediaInPrivateGroups), "",
                        NaConfig.INSTANCE.getSaveMediaInPrivateGroups().Bool(), true, partial);
            }
            cell.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial) {
            switch (holder.getItemViewType()) {
                case TYPE_EXPANDABLE_SWITCH:
                    bindSaveMediaGroup((TextCheckCell2) holder.itemView, partial);
                    break;
                case TYPE_ROUND_CHECK:
                    bindSaveMediaKind((CheckBoxCell) holder.itemView, position, partial);
                    break;
                case TYPE_HEADER: {
                    HeaderCell cell = (HeaderCell) holder.itemView;
                    if (position == headerRow) {
                        cell.setText(getString(R.string.OEAyuGhostHeader));
                    } else if (position == savingHeaderRow) {
                        cell.setText(getString(R.string.OEAyuSavingHeader));
                    } else if (position == deletedHeaderRow) {
                        cell.setText(getString(R.string.OEAyuDeletedHeader));
                    } else if (position == otherHeaderRow) {
                        cell.setText(getString(R.string.OEAyuOtherHeader));
                    } else if (position == dangerHeaderRow) {
                        cell.setText(getString(R.string.OEAyuDangerHeader));
                    }
                    break;
                }
                case TYPE_CHECK: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    if (HeartGramOption.bind(rowMapReverse.get(position), cell)) break;
                    cell.setEnabled(true, null);
                    cell.setIcon(0);
                    if (position == askStoryRow) {
                        cell.setTextAndValueAndCheck(
                                getString(R.string.AskBeforeOpeningStory),
                                getString(R.string.AskBeforeOpeningStoryInfo),
                                NaConfig.INSTANCE.getAskBeforeOpeningStory().Bool(), true, false);
                    } else if (position == regexRow) {
                        cell.setTextAndValueAndCheck(
                                getString(R.string.RegexFilters),
                                getString(R.string.RegexFiltersNotice),
                                NaConfig.INSTANCE.getRegexFiltersEnabled().Bool(), true, true);
                    } else if (position == saveLastSeenRow) {
                        bindAyuCheck(cell, R.string.SaveLocalLastSeen, NaConfig.INSTANCE.getSaveLocalLastSeen(), true);
                    } else if (position == saveReadDateRow) {
                        cell.setTextAndValueAndCheck(
                                getString(R.string.OEAyuSaveReadDate),
                                getString(R.string.OEAyuSaveReadDateInfo),
                                NaConfig.INSTANCE.getSaveReadDate().Bool(), true, false);
                    } else if (position == saveDeletedRow) {
                        bindAyuCheck(cell, R.string.EnableSaveDeletedMessages, NaConfig.INSTANCE.getEnableSaveDeletedMessages(), true);
                    } else if (position == saveEditsRow) {
                        bindAyuCheck(cell, R.string.EnableSaveEditsHistory, NaConfig.INSTANCE.getEnableSaveEditsHistory(), true);
                    } else if (position == saveFormattingRow) {
                        bindAyuCheck(cell, R.string.HGAyuSaveFormatting, NaConfig.INSTANCE.getAyuSaveFormatting(), true);
                    } else if (position == saveReactionsRow) {
                        bindAyuCheck(cell, R.string.HGAyuSaveReactions, NaConfig.INSTANCE.getAyuSaveReactions(), true);
                    } else if (position == saveInArchivedRow) {
                        cell.setTextAndValueAndCheck(
                                getString(R.string.OEAyuSaveInArchived),
                                getString(R.string.OEAyuSaveInArchivedInfo),
                                NaConfig.INSTANCE.getSaveInArchivedChats().Bool(), true, true);
                    } else if (position == botUserRow) {
                        bindAyuCheck(cell, R.string.SaveDeletedMessageForBotUser, NaConfig.INSTANCE.getSaveDeletedMessageForBotUser(), true);
                    } else if (position == botChatRow) {
                        bindAyuCheck(cell, R.string.SaveDeletedMessageForBot, NaConfig.INSTANCE.getSaveDeletedMessageForBot(), true);
                    } else if (position == saveDeletedPrivateRow) {
                        bindAyuCheck(cell, R.string.SaveDeletedInPrivateChats, NaConfig.INSTANCE.getSaveDeletedInPrivateChats(), true);
                    } else if (position == saveDeletedGroupsRow) {
                        bindAyuCheck(cell, R.string.SaveDeletedInGroups, NaConfig.INSTANCE.getSaveDeletedInGroups(), true);
                    } else if (position == saveDeletedChannelsRow) {
                        bindAyuCheck(cell, R.string.SaveDeletedInChannels, NaConfig.INSTANCE.getSaveDeletedInChannels(), true);
                    } else if (position == replyToDeletedRow) {
                        cell.setTextAndValueAndCheck(
                                getString(R.string.ReplyToDeletedAsQuote),
                                getString(R.string.ReplyToDeletedAsQuoteInfo),
                                NaConfig.INSTANCE.getReplyToDeletedAsQuote().Bool(), true, true);
                    } else if (position == translucentRow) {
                        bindAyuCheck(cell, R.string.TranslucentDeletedMessages, NaConfig.INSTANCE.getTranslucentDeletedMessages(), true);
                    } else if (position == deletedIconRow) {
                        bindAyuCheck(cell, R.string.UseDeletedIcon, NaConfig.INSTANCE.getUseDeletedIcon(), deletedMarkColorRow != -1);
                    } else if (position == localPremiumRow) {
                        cell.setTextAndValueAndCheck(getString(R.string.localPremium),
                                getString(R.string.OELocalPremiumInfo), NekoConfig.localPremium.Bool(), true, true);
                    } else if (position == sensitiveContentRow) {
                        cell.setTextAndValueAndCheck(getString(R.string.SensitiveDisableFiltering),
                                getString(R.string.SensitiveAbout), sensitiveEnabled, true, false);
                        cell.setEnabled(sensitiveCanChange, null);
                    } else if (position == forwardProtectedRow) {
                        cell.setTextAndValueAndCheck(
                                getString(R.string.ForwardProtectedAsCopy),
                                getString(R.string.ForwardProtectedAsCopyInfo),
                                NaConfig.INSTANCE.getForwardProtectedAsCopy().Bool(), true, true);
                    }
                    break;
                }
                case TYPE_TEXT: {
                    TextCell cell = (TextCell) holder.itemView;
                    if (position == ghostRow) {
                        cell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText);
                        cell.setTextAndIcon(getString(R.string.GhostMode), R.drawable.ayu_ghost, true);
                    } else if (position == exportDbRow) {
                        cell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText);
                        cell.setTextAndIcon(getString(R.string.OEAyuDatabaseExport), R.drawable.msg_share, true);
                    } else if (position == importDbRow) {
                        cell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText);
                        cell.setTextAndIcon(getString(R.string.OEAyuDatabaseImport), R.drawable.msg_download, false);
                    } else if (position == disableAllRow) {
                        cell.setColors(Theme.key_text_RedRegular, Theme.key_text_RedBold);
                        cell.setTextAndIcon(getString(R.string.OEGeneralAyuMomentsDisableAll), R.drawable.msg_block, true);
                    }
                    break;
                }
                case TYPE_SETTINGS: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    if (position == deletedExceptionsModeRow || position == editedExceptionsModeRow) {
                        ConfigItem config = position == deletedExceptionsModeRow
                                ? NaConfig.INSTANCE.getSaveDeletedExceptionsMode()
                                : NaConfig.INSTANCE.getSaveEditedExceptionsMode();
                        cell.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
                        cell.setTextAndValue(getString(saveExceptionsTitle(config)), getSaveExceptionsModeValue(config), true);
                    } else if (position == deletedExceptionsListRow || position == editedExceptionsListRow) {
                        boolean edits = position == editedExceptionsListRow;
                        cell.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
                        cell.setTextAndValue(app.heartgram.HeartGramLabels.tr("Список исключений", "Exceptions list"),
                                getSaveExclusionsCountValue(edits), true);
                    } else if (position == deletedMarkRow) {
                        cell.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
                        cell.setTextAndValue(getString(R.string.CustomDeletedMark),
                                NaConfig.INSTANCE.getCustomDeletedMark().String(), true);
                    } else if (position == deletedMarkColorRow) {
                        cell.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
                        cell.setTextAndValue(getString(R.string.DeletedMarkColor),
                                getDeletedMarkColorValue(), false);
                    } else if (position == clearDbRow) {
                        cell.setTextColor(getThemedColor(Theme.key_text_RedRegular));
                        cell.setTextAndValue(getString(R.string.ClearMessageDatabase),
                                AyuData.totalSize > 0 ? AndroidUtilities.formatFileSize(AyuData.totalSize) : "...", false);
                    }
                    break;
                }
                case TYPE_INFO_PRIVACY: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == dividerRow) {
                        cell.setText(getString(R.string.OEGeneralAyuMomentsInfo));
                        cell.setBackground(Theme.getThemedDrawable(mContext,
                                R.drawable.greydivider_bottom, Theme.key_windowBackgroundGrayShadow));
                    }
                    break;
                }
            }
        }

        @Override
        public int getItemViewType(int position) {
            if (position == headerRow || position == savingHeaderRow || position == deletedHeaderRow
                    || position == otherHeaderRow || position == dangerHeaderRow) {
                return TYPE_HEADER;
            } else if (position == ghostDividerRow || position == savingDividerRow
                    || position == deletedDividerRow || position == otherDividerRow) {
                return TYPE_SHADOW;
            } else if (position == dividerRow) {
                return TYPE_INFO_PRIVACY;
            } else if (position == ghostRow || position == disableAllRow
                    || position == exportDbRow || position == importDbRow) {
                return TYPE_TEXT;
            } else if (position == deletedExceptionsModeRow || position == editedExceptionsModeRow
                    || position == deletedExceptionsListRow || position == editedExceptionsListRow
                    || position == deletedMarkRow || position == deletedMarkColorRow || position == clearDbRow) {
                return TYPE_SETTINGS;
            } else if (position == saveMediaRow) {
                return TYPE_EXPANDABLE_SWITCH;
            } else if (position == saveMediaPrivateChatsRow || position == saveMediaPublicChannelsRow
                    || position == saveMediaPrivateChannelsRow || position == saveMediaPublicGroupsRow
                    || position == saveMediaPrivateGroupsRow) {
                return TYPE_ROUND_CHECK;
            }
            return TYPE_CHECK;
        }
    }
}
