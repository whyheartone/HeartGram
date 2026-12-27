package app.exteraless.settings;

import app.heartgram.settings.HeartGramOption;

import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.messenger.LocaleController.formatString;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.LiteMode;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LiteModeSettingsActivity;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.MainTabsLayout;

import app.exteraless.appearance.AppearanceConfig;
import app.exteraless.appearance.AvatarCornersPreviewCell;
import app.exteraless.appearance.AvatarCornersSeekBar;
import app.exteraless.appearance.ChatListPreviewCell;
import app.exteraless.appearance.FabShapeCell;
import app.exteraless.appearance.FoldersPreviewCell;
import app.exteraless.icons.IconPacksActivity;
import app.exteraless.pillstack.PillStackSettingsActivity;
import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.helpers.AppRestartHelper;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.settings.NekoEmojiSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;
import xyz.nextalone.nagram.NaConfig;

import app.exteraless.chats.StartupFolder;
import tw.nekomimi.nekogram.folder.FolderIconHelper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Экран «Оформление» раздела openExtera — визуальный порт AppearancePreferencesActivity
 * из exteraGram. Живые превью (аватарки, список чатов, папки) портированы 1:1 из
 * exteraGram 10.10.1 в пакет {@link app.exteraless.appearance}.
 *
 * Настройки, у которых в NagramX уже есть аналог, привязаны к существующим ConfigItem
 * (NaConfig / NekoConfig). Чисто визуальные настройки, которых в NagramX нет,
 * хранятся в {@link AppearanceConfig} и помечены в отчёте как «только UI».
 */
public class OpenExteraAppearanceActivity extends BaseNekoSettingsActivity {
    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }


    private static final int TYPE_AVATAR_CORNERS = 100;
    private static final int TYPE_CHAT_LIST = 101;
    private static final int TYPE_FOLDERS = 102;
    private static final int TYPE_SECTION_SLIDER = 103;
    /** Сворачиваемая группа со счётчиком и шевроном. */
    private static final int TYPE_EXPANDABLE_SWITCH = 104;
    /** Круглая галочка внутри группы. */
    private static final int TYPE_ROUND_CHECK = 105;
    /** Две карточки-превью формы плавающей кнопки. */
    private static final int TYPE_FAB_SHAPE = 106;
    private static final int TYPE_FOLDER_STYLE = 107;
    private static final int TYPE_PILL_SLIDER = 108;

    // Appearance
    private int appearanceHeaderRow;
    private int fabShapeRow;
    private int fontsRow;
    private int useSystemFontsRow;
    private int gooeyAvatarRow;
    private int customThemesRow;
    private int appearanceDividerRow;

    // Sections (UI only)
    private int sectionsHeaderRow;
    private int sectionRadiusRow;
    private int separateHeadersRow;
    private int dividerStyleRow;
    private int sectionsDividerRow;

    // Blur
    private int blurHeaderRow;
    private int glassOutlineRow;
    private int headerBlurStyleRow;
    private int forceBlurRow;
    private int disableAvatarBlurRow;
    private int blurDividerRow;

    // Avatar corners
    private int avatarCornersPreviewRow;
    private int singleCornerRadiusRow;
    private int avatarsDividerRow;

    // Chat list
    private int chatListHeaderRow;
    private int chatListPreviewRow;
    private int forceSnowRow;
    private int centerTitleRow;
    private int statusAlwaysRow;
    // Material Design 3: сворачиваемая группа и пять вложенных стилей.
    private int md3GroupRow;
    private int md3LoadingRow;
    private int md3SliderRow;
    private int md3SwitchRow;
    private int md3ChatHeaderRow;
    private int md3NavBarRow;
    private int md3ListItemsRow;
    private int md3PlayerRow;
    private int md3MiniPlayerRow;
    private int md3ProfileActionsRow;
    private int md3TilesRow;
    private boolean md3Expanded;
    private int iosGroupRow;
    private int iosNavBarRow;
    private int iosChatHeaderRow;
    private boolean iosExpanded;
    private int senderMiniAvatarsRow;
    private int tilesRow = -1;
    private int tilesRadiusRow = -1;
    private int tilesGapRow = -1;
    private int tilesBrightRow = -1;
    private int tilesTintRow = -1;
    private int titleTextRow;
    private int chatListDividerRow;

    // Folders
    private int foldersHeaderRow;
    private int foldersPreviewRow;
    private int folderStyleRow;
    private int folderTitleRow = -1;
    private int folderPillHeightRow = -1;
    private int tabTitleStyleRow;
    private int startupFolderRow;
    private int tabCounterRow;
    private int foldersDividerRow;

    // Links
    private int linksHeaderRow;
    private int appNavigationRow;
    private int iconPacksRow;
    private int emojiSetsRow;
    private int pillStackRow;
    private int playerStyleRow;
    private int md3EditorRow;
    private int hidingRow;
    private int linksDividerRow;

    private AvatarCornersPreviewCell avatarCornersPreviewCell;
    private ChatListPreviewCell chatListPreviewCell;
    private FoldersPreviewCell foldersPreviewCell;
    private static final Runnable reloadFolders = () -> org.telegram.messenger.NotificationCenter
            .getGlobalInstance().postNotificationName(org.telegram.messenger.NotificationCenter.reloadInterface);
    private FabShapeCell fabShapeCell;

    /**
     * Отложенный rebuild после слайдера радиуса секций. exteraGram
     * (handleSectionRadiusChange :335-343) зовёт rebuildFragments на каждое изменение,
     * но у него слайдер — Material-виджет с редкими колбэками; наш SeekBarView отдаёт
     * значение на каждый dp, и пересборка всех фрагментов на каждом шаге даёт рывки.
     */
    private final Runnable sectionRadiusRebuild = this::rebuildAll;

    public OpenExteraAppearanceActivity() {
        super();
        AppearanceConfig.init();
    }

    @Override
    protected List<CollapsibleGroup> collapsibleGroups() {
        return Arrays.asList(
                new CollapsibleGroup(() -> iosExpanded, expanded -> iosExpanded = expanded));
    }

    @Override
    protected void updateRows() {
        super.updateRows();

        avatarCornersPreviewRow = addRow("avatarCorners");
        singleCornerRadiusRow = addRow("singleCornerRadius");
        avatarsDividerRow = addRow();

        sectionsHeaderRow = addRow("sectionsHeader");
        sectionRadiusRow = addRow("sectionRadius");
        separateHeadersRow = addRow("separateHeaders");
        dividerStyleRow = addRow("dividerStyle");
        sectionsDividerRow = addRow();

        chatListHeaderRow = addRow("chatListHeader");
        chatListPreviewRow = addRow("chatListPreview");
        forceSnowRow = addRow("forceSnow");
        centerTitleRow = addRow("centerTitle");
        statusAlwaysRow = addRow("hgStatusAlways");
        senderMiniAvatarsRow = addRow("senderMiniAvatars");
        tilesRow = -1;
        // плитки настраиваются на экране «Material Design 3» (с живым предпросмотром), отдельных строк здесь нет
        tilesRadiusRow = tilesGapRow = tilesBrightRow = tilesTintRow = -1;
        addRow("monet_panels");
        addRow("monet_bubbles");
        addRow("monet_accents");
        addRow("monet_expressive");
        titleTextRow = addRow("titleText");
        chatListDividerRow = addRow();

        foldersHeaderRow = addRow("foldersHeader");
        foldersPreviewRow = addRow("foldersPreview");
        folderStyleRow = addRow("folderStyle");
        folderTitleRow = addRow("folderTitle");
        addRow("folder_rich_previews");
        folderPillHeightRow = app.heartgram.HeartGramPrefs.folderStyle() == 2 ? addRow("folderPillHeight") : -1;
        tabTitleStyleRow = addRow("tabTitleStyle");
        startupFolderRow = getMessagesController().getDialogFilters().size() > 1 ? addRow("startupFolder") : -1;
        tabCounterRow = addRow("tabCounter");
        foldersDividerRow = addRow();

        // Порядок как в 12.9.0: строки-переходы идут сразу после «Chat Folders»,
        // до секции общего вида.
        linksHeaderRow = addRow("linksHeader");
        appNavigationRow = addRow("appNavigation");
        iconPacksRow = addRow("iconPacks");
        emojiSetsRow = addRow("emojiSets", "EmojiSets");
        fontsRow = addRow("fonts");
        pillStackRow = addRow("pillStack");
        playerStyleRow = addRow("playerStyle");
        md3EditorRow = addRow("hgMd3Editor");
        hidingRow = addRow("hiding");
        linksDividerRow = addRow();

        appearanceHeaderRow = addRow("appearanceHeader");
        fabShapeRow = addRow("fabShape");
        useSystemFontsRow = -1;
        // All of these controls live in the dedicated MD3 screen with its preview.
        md3GroupRow = md3LoadingRow = md3SliderRow = md3SwitchRow = md3ChatHeaderRow = md3NavBarRow = md3ListItemsRow = -1;
        md3PlayerRow = md3MiniPlayerRow = md3ProfileActionsRow = md3TilesRow = -1;
        iosGroupRow = addRow("iosStyles");
        if (iosExpanded) {
            iosNavBarRow = addRow("iosNavBar");
            iosChatHeaderRow = addRow("iosChatHeader");
        } else {
            iosNavBarRow = iosChatHeaderRow = -1;
        }
        gooeyAvatarRow = addRow("gooeyAvatar");
        customThemesRow = addRow("customThemes");
        appearanceDividerRow = addRow();

        blurHeaderRow = addRow("blurHeader");
        glassOutlineRow = addRow("glassOutline");
        headerBlurStyleRow = addRow("headerBlurStyle");
        forceBlurRow = addRow("forceBlur");
        disableAvatarBlurRow = addRow("disableAvatarBlur");
        blurDividerRow = addRow();

    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.OEAppearanceTitle);
    }

    @Override
    public int getSearchGuid() {
        return 21000;
    }

    @Override
    public int getSearchIcon() {
        return R.drawable.msg_theme;
    }

    @Override
    public String getSearchPrefix() {
        return "OEAppearance";
    }

    @Override
    protected String getKey() {
        return "exteraless_appearance";
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    /**
     * Пересобрать список строк. Нужен там, где меняется их состав: базовый класс
     * зовёт updateRows() только в onFragmentCreate, поэтому одного
     * notifyDataSetChanged недостаточно.
     */
    private void rebuildRowsAndNotify() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private void rebuildAll() {
        if (parentLayout != null) {
            parentLayout.rebuildAllFragmentViews(false, false);
        }
    }

    private void showPowerSaverNotice() {
        if (!LiteMode.isPowerSaverApplied() || getParentActivity() == null) {
            return;
        }
        BulletinFactory.of(this)
                .createSimpleBulletin(R.raw.info,
                        formatString(R.string.OEAppearancePowerSaverActive, LiteMode.getPowerSaverLevel()),
                        getString(R.string.OEAppearancePowerSaverSettings),
                        () -> presentFragment(new LiteModeSettingsActivity()))
                .show();
    }

    /**
     * Пересобрать чужие экраны и обновить этот.
     *
     * rebuildAllFragmentViews(false, ...) намеренно пропускает последний фрагмент
     * стека — то есть ровно тот, который открыт. Свои строки поэтому обновляем
     * сами: галочки внутри группы и счётчик «N/8» ставятся при привязке, а стиль
     * переключателей и слайдеров читается при отрисовке.
     */
    private void notifyRow(int row) {
        if (listAdapter != null && row >= 0) {
            listAdapter.notifyItemChanged(row);
        }
    }

    private void rebuildAllAndSelf(View clicked, boolean checked) {
        if (clicked instanceof org.telegram.ui.Cells.CheckBoxCell) {
            ((org.telegram.ui.Cells.CheckBoxCell) clicked).setChecked(checked, true);
        }
        if (listAdapter != null && md3GroupRow >= 0) {
            listAdapter.notifyItemChanged(md3GroupRow);
        }
        if (listAdapter != null && iosGroupRow >= 0) {
            listAdapter.notifyItemChanged(iosGroupRow, PARTIAL);
        }
        if (listView != null) {
            for (int i = 0; i < listView.getChildCount(); i++) {
                listView.getChildAt(i).invalidate();
            }
        }
        rebuildAll();
    }

    private void showRestartHint() {
        if (getParentActivity() == null) {
            return;
        }
        BulletinFactory.of(this)
                .createSimpleBulletin(R.raw.info, getString(R.string.OEAppearanceNeedRestart),
                        getString(R.string.OEAppearanceRestartNow),
                        () -> {
                            Activity activity = getParentActivity();
                            if (activity != null) {
                                AppRestartHelper.triggerRebirth(activity,
                                        new Intent(activity, LaunchActivity.class));
                            }
                        })
                .show();
    }

    private void showChoices(int position, String title, CharSequence[] items, int selected, java.util.function.IntConsumer select) {
        if (getParentActivity() == null) return;
        View row = layoutManager.findViewByPosition(position);
        if (row == null) {
            showDialog(new AlertDialog.Builder(getParentActivity()).setTitle(title)
                    .setItems(items, (dialog, which) -> select.accept(which))
                    .setNegativeButton(getString(R.string.Cancel), null).create());
            return;
        }
        app.exteraless.appearance.GlassMenuHelper.showChoices(this, row, items, selected, select, position == titleTextRow);
    }

    private void showSelector(int position, String title, CharSequence[] items, ConfigItem item, Runnable after) {
        showChoices(position, title, items, item.Int(), which -> {
            item.setConfigInt(which);
            if (listAdapter != null) {
                listAdapter.notifyItemChanged(position);
            }
            if (after != null) {
                after.run();
            }
        });
    }

    /** Плитки изменились: список чатов пересчитывает отступы, при включении/выключении пересобираем строки. */
    private void hgRefreshTiles(boolean rebuildRows) {
        org.telegram.messenger.NotificationCenter.getGlobalInstance().postNotificationName(org.telegram.messenger.NotificationCenter.reloadInterface);
        if (rebuildRows) {
            updateRows();
        }
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private CharSequence[] titleTextOptions() {
        return new CharSequence[]{
                getString(R.string.OEAppearanceTitleTextApp),
                getString(R.string.OEAppearanceTitleTextUsername),
                getString(R.string.OEAppearanceTitleTextName),
                getString(R.string.FilterChats),
                getString(R.string.OEAppearanceTitleTextCustom)
        };
    }

    private void showTitleTextSelector(Runnable onChanged) {
        CharSequence[] labels = titleTextOptions();
        showChoices(titleTextRow, getString(R.string.OEAppearanceTitleText), labels,
                clamp(AppearanceConfig.titleText.Int(), labels.length), which -> {
            if (which == AppearanceConfig.TITLE_TEXT_CUSTOM) {
                showCustomTitleDialog(onChanged);
            } else {
                setTitleText(which, onChanged);
            }
        });
    }

    private void setTitleText(int value, Runnable onChanged) {
        AppearanceConfig.titleText.setConfigInt(value);
        if (listAdapter != null) {
            listAdapter.notifyItemChanged(titleTextRow);
        }
        onChanged.run();
    }

    private void showCustomTitleDialog(Runnable onChanged) {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        ConfigItem customTitle = NaConfig.INSTANCE.getCustomTitle();

        EditTextBoldCursor editText = new EditTextBoldCursor(context);
        editText.lineYFix = true;
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        if (!customTitle.defaultValue.equals(customTitle.String())) {
            editText.setText(customTitle.String());
        }
        editText.setTextColor(getThemedColor(Theme.key_dialogTextBlack));
        editText.setHintColor(getThemedColor(Theme.key_groupcreate_hintText));
        editText.setHintText(getString(R.string.OEAppearanceTitleTextApp));
        editText.setFocusable(true);
        editText.setSingleLine(true);
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        editText.setBackground(null);
        editText.setLineColors(getThemedColor(Theme.key_windowBackgroundWhiteInputField),
                getThemedColor(Theme.key_windowBackgroundWhiteInputFieldActivated),
                getThemedColor(Theme.key_text_RedRegular));
        editText.setCursorColor(getThemedColor(Theme.key_windowBackgroundWhiteInputFieldActivated));
        editText.setPadding(0, AndroidUtilities.dp(6), 0, AndroidUtilities.dp(6));

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.addView(editText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT,
                LayoutHelper.WRAP_CONTENT, 24f, 0f, 24f, 10f));

        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(getString(R.string.OEAppearanceTitleText));
        builder.makeCustomMaxHeight();
        builder.setView(container);
        builder.setWidth(AndroidUtilities.dp(292));
        builder.setPositiveButton(getString(R.string.Done), (dialog, which) -> {
            String value = editText.getText() == null ? "" : editText.getText().toString().trim();
            if (TextUtils.isEmpty(value)) {
                customTitle.setConfigString((String) customTitle.defaultValue);
                setTitleText(0, onChanged);
            } else {
                customTitle.setConfigString(value);
                setTitleText(AppearanceConfig.TITLE_TEXT_CUSTOM, onChanged);
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);

        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            editText.requestFocus();
            editText.setSelection(editText.length());
            AndroidUtilities.showKeyboard(editText);
        });
        showDialog(dialog, d -> AndroidUtilities.hideKeyboard(editText));
    }

    /**
     * Порядок пунктов «Folder Title» — «Names with Icons», «Names only», «Icons only»;
     * у NekoConfig.tabsTitleType значения 0 TEXT, 1 ICON, 2 MIX.
     * Массив переводит индекс диалога в значение конфига.
     */
    private static final int[] TAB_TITLE_ORDER = {2, 0, 1};

    private CharSequence startupFolderName(MessagesController.DialogFilter filter) {
        return filter.isDefault() ? getString(R.string.FilterAllChats) : filter.name;
    }

    private CharSequence startupFolderValue() {
        int mode = StartupFolder.getMode(currentAccount);
        if (mode == StartupFolder.MODE_LAST) {
            return getString(R.string.OEStartupFolderLast);
        }
        ArrayList<MessagesController.DialogFilter> filters = getMessagesController().getDialogFilters();
        int index = StartupFolder.targetIndex(currentAccount, filters);
        return index >= 0 ? startupFolderName(filters.get(index)) : getString(R.string.OEStartupFolderFirst);
    }

    private void showStartupFolderChooser(View anchor, int position) {
        if (getParentActivity() == null) {
            return;
        }
        ArrayList<Integer> modes = new ArrayList<>();
        ArrayList<CharSequence> titles = new ArrayList<>();
        ArrayList<Integer> icons = new ArrayList<>();
        modes.add(StartupFolder.MODE_FIRST);
        titles.add(getString(R.string.OEStartupFolderFirst));
        icons.add(R.drawable.msg_folders);
        modes.add(StartupFolder.MODE_LAST);
        titles.add(getString(R.string.OEStartupFolderLast));
        icons.add(R.drawable.msg_recent);
        for (MessagesController.DialogFilter filter : getMessagesController().getDialogFilters()) {
            if (filter.isDefault() && NekoConfig.hideAllTab.Bool()) {
                continue;
            }
            modes.add(filter.id);
            titles.add(startupFolderName(filter));
            icons.add(filter.isDefault() ? R.drawable.filter_all : FolderIconHelper.getTabIcon(filter.emoticon));
        }
        final int selected = modes.indexOf(StartupFolder.getMode(currentAccount));
        java.util.function.IntConsumer select = which -> {
            StartupFolder.setMode(currentAccount, modes.get(which));
            if (listAdapter != null) {
                listAdapter.notifyItemChanged(position);
            }
        };
        if (anchor != null && anchor.isAttachedToWindow()) {
            var menu = app.exteraless.appearance.GlassMenuHelper.newChoiceMenu(this, anchor);
            for (int i = 0; i < titles.size(); i++) {
                final int index = i;
                menu.addChecked(i == selected, icons.get(i), titles.get(i), () -> select.accept(index));
            }
            menu.show();
            return;
        }

        // Without a visible row, keep the same accessible list and folder icons.
        int[] iconIds = new int[icons.size()];
        for (int i = 0; i < iconIds.length; i++) {
            iconIds[i] = icons.get(i);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(getString(R.string.OEStartupFolder));
        builder.setItems(titles.toArray(new CharSequence[0]), iconIds, (dialog, which) -> select.accept(which));
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        showDialog(dialog);
        if (selected >= 0) {
            int accent = getThemedColor(Theme.key_windowBackgroundWhiteBlueText);
            dialog.setItemColor(selected, accent, accent);
        }
    }

    private CharSequence[] tabTitleOptions() {
        return new CharSequence[]{
                getString(R.string.OEAppearanceTabTitleStyleTextWithIcons),
                getString(R.string.OEAppearanceTabTitleStyleTextOnly),
                getString(R.string.OEAppearanceTabTitleStyleIconsOnly)
        };
    }

    /** Значение конфига -> индекс в {@link #tabTitleOptions()}. */
    private static int tabTitleIndex(int configValue) {
        for (int i = 0; i < TAB_TITLE_ORDER.length; i++) {
            if (TAB_TITLE_ORDER[i] == configValue) {
                return i;
            }
        }
        return 0;
    }

    private void onDividerStyleChanged() {
        // 0 — скрыт, 1 — линия, 2 — сегменты. Скрытый привязываем к реальному NaConfig.hideDividers,
        // чтобы не разъезжался экран NekoGeneralSettingsActivity.
        NaConfig.INSTANCE.getHideDividers().setConfigBool(AppearanceConfig.dividerStyle.Int() == 0);
        // Theme.getColor читает закешированное значение — сбросить кэш обязательно.
        AppearanceConfig.invalidateDividerStyle();
        // «Сегменты» рисуются раздельными карточками, и заголовок обязан быть своей карточкой,
        // иначе секция склеивается — настройка дожимается принудительно.
        if (AppearanceConfig.dividerStyle.Int() == AppearanceConfig.DIVIDER_SEGMENTS
                && !AppearanceConfig.separateHeaders.Bool()) {
            AppearanceConfig.separateHeaders.setConfigBool(true);
        }
        if (listAdapter != null) {
            listAdapter.notifyItemChanged(separateHeadersRow);
        }
        // Цвет разделителя лежит в общей теме,
        // без applyCommonTheme новые значения не подхватят уже созданные ячейки.
        Theme.applyCommonTheme();
        if (listView != null) {
            listView.setSettingsSections(true);
            listView.invalidate();
            listView.invalidateItemDecorations();
        }
        invalidatePreviews();
        rebuildAll();
    }

    /**
     * Новый радиус надо занести в декоратор
     * списка и перерисовать его, иначе на текущем экране ничего не меняется.
     */
    private void onSectionRadiusChanged(int value) {
        if (value > 0 && !AppearanceConfig.m3SettingsSections.Bool()) {
            AppearanceConfig.m3SettingsSections.setConfigBool(true);
        }
        AppearanceConfig.sectionRadius.setConfigInt(value);
        if (listView != null) {
            listView.setSettingsSections(true);
            listView.invalidate();
            listView.invalidateItemDecorations();
        }
        AndroidUtilities.cancelRunOnUIThread(sectionRadiusRebuild);
        AndroidUtilities.runOnUIThread(sectionRadiusRebuild, 350);
    }

    /** Все живые превью экрана — их надо дёргать на смене темы и стиля разделителя. */
    private void invalidatePreviews() {
        if (avatarCornersPreviewCell != null) avatarCornersPreviewCell.invalidate();
        if (chatListPreviewCell != null) chatListPreviewCell.invalidate();
        if (foldersPreviewCell != null) foldersPreviewCell.refresh();
        if (fabShapeCell != null) fabShapeCell.invalidate();
    }

    @Override
    public void scrollToRow(String key, Runnable unknown) {
        if (key.startsWith("player:")) {
            com.exteragram.messenger.player.PlayerLauncher.openSettings(this, key.substring("player:".length()));
            return;
        }
        super.scrollToRow(key, unknown);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == fontsRow) { presentFragment(new app.heartgram.settings.FontsActivity()); return; }
        if (HeartGramOption.toggle(rowMapReverse.get(position), view)) return;
        if (position == folderPillHeightRow) {
            final int[] heights = {24, 28, 32, 36, 40};
            CharSequence[] names = new CharSequence[heights.length];
            for (int i = 0; i < heights.length; i++) {
                names[i] = heights[i] + " dp";
            }
            showChoices(position, app.heartgram.HeartGramLabels.tr("Высота кнопки", "Button height"), names,
                    java.util.Arrays.binarySearch(heights, app.heartgram.HeartGramPrefs.folderPillHeight()), which -> {
                        app.heartgram.HeartGramPrefs.prefs().edit().putInt("folder_pill_h", heights[which]).apply();
                        if (listAdapter != null) {
                            listAdapter.notifyDataSetChanged();
                        }
                        org.telegram.messenger.NotificationCenter.getGlobalInstance().postNotificationName(org.telegram.messenger.NotificationCenter.reloadInterface);
                    });
            return;
        }
        if (position == folderTitleRow) {
            boolean on = !app.heartgram.HeartGramPrefs.folderTitleInHeader();
            app.heartgram.HeartGramPrefs.prefs().edit().putBoolean("folder_title_header", on).apply();
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(on);
            }
            if (foldersPreviewCell != null) foldersPreviewCell.refresh();
            org.telegram.messenger.NotificationCenter.getGlobalInstance().postNotificationName(org.telegram.messenger.NotificationCenter.reloadInterface);
            return;
        }
        if (position == tilesRow) {
            boolean on = !app.heartgram.tiles.ChatTiles.enabled();
            app.heartgram.HeartGramPrefs.prefs().edit().putBoolean("tiles", on).apply();
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(on);
            }
            hgRefreshTiles(true);
            return;
        } else if (position == tilesBrightRow || position == tilesTintRow) {
            if (getParentActivity() == null) {
                return;
            }
            AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
            if (position == tilesBrightRow) {
                final int[] levels = {-30, -20, -10, 0, 10, 20, 30};
                CharSequence[] names = new CharSequence[levels.length];
                for (int i = 0; i < levels.length; i++) {
                    names[i] = levels[i] == 0 ? app.heartgram.HeartGramLabels.tr("Как в теме", "Theme default")
                            : (levels[i] > 0 ? "+" : "") + levels[i] + "%";
                }
                b.setTitle(app.heartgram.HeartGramLabels.tr("Яркость плиток", "Tile brightness"));
                b.setItems(names, (d, which) -> {
                    app.heartgram.HeartGramPrefs.prefs().edit().putInt("tiles_bright", levels[which]).apply();
                    hgRefreshTiles(false);
                });
            } else {
                b.setTitle(app.heartgram.HeartGramLabels.tr("Цвет плиток", "Tile color"));
                b.setItems(new CharSequence[]{app.heartgram.HeartGramLabels.tr("Нейтральный", "Neutral"),
                        app.heartgram.HeartGramLabels.tr("С оттенком акцента темы", "Tinted with the theme accent")}, (d, which) -> {
                    app.heartgram.HeartGramPrefs.prefs().edit().putInt("tiles_tint", which).apply();
                    hgRefreshTiles(false);
                });
            }
            b.setNegativeButton(getString(R.string.Cancel), null);
            showDialog(b.create());
            return;
        } else if (position == tilesRadiusRow || position == tilesGapRow) {
            final boolean radius = position == tilesRadiusRow;
            final int[] values = radius ? app.heartgram.tiles.ChatTiles.RADII : app.heartgram.tiles.ChatTiles.GAPS;
            CharSequence[] names = new CharSequence[values.length];
            for (int i = 0; i < values.length; i++) {
                names[i] = values[i] + " dp";
            }
            if (getParentActivity() != null) {
                AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
                b.setTitle(app.heartgram.HeartGramLabels.tr(radius ? "Скругление плиток" : "Зазор между плитками", radius ? "Tile corner radius" : "Gap between tiles"));
                b.setItems(names, (d, which) -> {
                    app.heartgram.HeartGramPrefs.prefs().edit().putInt(radius ? "tiles_radius" : "tiles_gap2", values[which]).apply();
                    hgRefreshTiles(false);
                });
                b.setNegativeButton(getString(R.string.Cancel), null);
                showDialog(b.create());
            }
            return;
        }
        if (position == iconPacksRow) {
            presentFragment(new IconPacksActivity());
            return;
        } else if (position == pillStackRow) {
            presentFragment(new PillStackSettingsActivity());
            return;
        } else if (position == playerStyleRow) {
            com.exteragram.messenger.player.PlayerLauncher.openSettings(this);
            return;
        } else if (position == md3EditorRow) {
            presentFragment(new app.heartgram.settings.HeartGramMd3Activity());
            return;
        } else if (position == appNavigationRow) {
            presentFragment(new OpenExteraAppNavigationActivity());
            return;
        } else if (position == emojiSetsRow) {
            presentFragment(new NekoEmojiSettingsActivity());
            return;
        } else if (position == hidingRow) {
            presentFragment(new OpenExteraChatsActivity(OpenExteraChatsActivity.SCREEN_HIDING));
            return;
        } else if (position == md3GroupRow) {
            md3Expanded = !md3Expanded;
            rebuildRowsAndNotify();
            return;
        } else if (position == md3LoadingRow) {
            AppearanceConfig.newLoadingStyle.setConfigBool(!AppearanceConfig.newLoadingStyle.Bool());
            rebuildAllAndSelf(view, AppearanceConfig.newLoadingStyle.Bool());
            return;
        } else if (position == md3SliderRow) {
            // Стиль слайдера читается в SeekBarView.getEffectiveSliderStyle() на каждой отрисовке,
            // стиль переключателя — в Switch на каждой; перезапуск не нужен, хватает пересборки
            // вьюх — так же делает NekoGeneralSettingsActivity.
            NaConfig.INSTANCE.getSliderStyle().setConfigInt(
                    isMd3(NaConfig.INSTANCE.getSliderStyle().Int()) ? 0 : STYLE_MD3);
            if (avatarCornersPreviewCell != null) {
                avatarCornersPreviewCell.invalidate();
            }
            rebuildAllAndSelf(view, isMd3(NaConfig.INSTANCE.getSliderStyle().Int()));
            return;
        } else if (position == md3SwitchRow) {
            NaConfig.INSTANCE.getSwitchStyle().setConfigInt(
                    isMd3Switch(NaConfig.INSTANCE.getSwitchStyle().Int()) ? 0 : SWITCH_STYLE_M3);
            rebuildAllAndSelf(view, isMd3Switch(NaConfig.INSTANCE.getSwitchStyle().Int()));
            return;
        } else if (position == md3ChatHeaderRow) {
            AppearanceConfig.newChatHeaderStyle.setConfigBool(!AppearanceConfig.newChatHeaderStyle.Bool());
            rebuildAllAndSelf(view, AppearanceConfig.newChatHeaderStyle.Bool());
            return;
        } else if (position == md3NavBarRow) {
            boolean enable = !AppearanceConfig.newNavigationBarStyle.Bool();
            AppearanceConfig.newNavigationBarStyle.setConfigBool(enable);
            if (enable) {
                AppearanceConfig.iosNavigationBarStyle.setConfigBool(false);
                notifyRow(iosNavBarRow);
                leaveFloatingBottomNavigation();
            }
            rebuildAllAndSelf(view, enable);
            return;
        } else if (position == md3ListItemsRow) {
            AppearanceConfig.m3ListItems.setConfigBool(!AppearanceConfig.m3ListItems.Bool());
            onM3ListItemsChanged();
            rebuildAllAndSelf(view, AppearanceConfig.m3ListItems.Bool());
            return;
        } else if (position == md3PlayerRow) {
            AppearanceConfig.md3Player.setConfigBool(!AppearanceConfig.md3Player.Bool());
            rebuildAllAndSelf(view, AppearanceConfig.md3Player.Bool());
            return;
        } else if (position == md3MiniPlayerRow) {
            AppearanceConfig.md3MiniPlayer.setConfigBool(!AppearanceConfig.md3MiniPlayer.Bool());
            rebuildAllAndSelf(view, AppearanceConfig.md3MiniPlayer.Bool());
            return;
        } else if (position == md3ProfileActionsRow) {
            AppearanceConfig.newProfileActionsStyle.setConfigBool(!AppearanceConfig.newProfileActionsStyle.Bool());
            rebuildAllAndSelf(view, AppearanceConfig.newProfileActionsStyle.Bool());
            return;
        } else if (position == md3TilesRow) {
            boolean on = !app.heartgram.tiles.ChatTiles.enabled();
            app.heartgram.HeartGramPrefs.prefs().edit().putBoolean("tiles", on).apply();
            hgRefreshTiles(true);
            rebuildAllAndSelf(view, on);
            rebuildRowsAndNotify();
            return;
        } else if (position == iosGroupRow) {
            iosExpanded = !iosExpanded;
            updateGroupRows(position);
            return;
        } else if (position == iosNavBarRow) {
            boolean enable = !AppearanceConfig.iosNavigationBarStyle.Bool();
            AppearanceConfig.iosNavigationBarStyle.setConfigBool(enable);
            if (enable) {
                AppearanceConfig.newNavigationBarStyle.setConfigBool(false);
                notifyRow(md3NavBarRow);
            }
            rebuildAllAndSelf(view, enable);
            return;
        } else if (position == iosChatHeaderRow) {
            AppearanceConfig.iosChatHeader.setConfigBool(!AppearanceConfig.iosChatHeader.Bool());
            rebuildAllAndSelf(view, AppearanceConfig.iosChatHeader.Bool());
            return;
        } else if (position == dividerStyleRow) {
            showSelector(position, getString(R.string.OEAppearanceDividerStyle), new CharSequence[]{
                    getString(R.string.OEAppearanceDividerHidden),
                    getString(R.string.OEAppearanceDividerLine),
                    getString(R.string.OEAppearanceDividerSegments)
            }, AppearanceConfig.dividerStyle, this::onDividerStyleChanged);
            return;
        } else if (position == glassOutlineRow) {
            showSelector(position, getString(R.string.OEAppearanceGlassOutline), new CharSequence[]{
                    getString(R.string.OEAppearanceGlassOutlineGlare),
                    getString(R.string.OEAppearanceGlassOutlineSolid),
                    getString(R.string.OEAppearanceGlassOutlineHidden)
            }, AppearanceConfig.glassOutlineStyle, null);
            return;
        } else if (position == headerBlurStyleRow) {
            showHeaderBlurSelector(position);
            return;
        } else if (position == startupFolderRow) {
            showStartupFolderChooser(view, position);
            return;
        } else if (position == tabTitleStyleRow) {
            showChoices(position, getString(R.string.OEAppearanceTabTitleStyle), tabTitleOptions(),
                    tabTitleIndex(NekoConfig.tabsTitleType.Int()), which -> {
                NekoConfig.tabsTitleType.setConfigInt(TAB_TITLE_ORDER[clamp(which, TAB_TITLE_ORDER.length)]);
                if (listAdapter != null) {
                    listAdapter.notifyItemChanged(position);
                }
                if (foldersPreviewCell != null) {
                    foldersPreviewCell.refresh();
                }
                getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
            });
            return;
        } else if (position == tabCounterRow) {
            showSelector(position, getString(R.string.OEAppearanceTabCounter), new CharSequence[]{
                    getString(R.string.OEAppearanceTabCounterAll),
                    getString(R.string.OEAppearanceTabCounterUnmuted),
                    getString(R.string.OEAppearanceTabCounterOff)
            }, NaConfig.INSTANCE.getIgnoreUnreadCount(), () -> {
                if (foldersPreviewCell != null) {
                    foldersPreviewCell.updateTabCounter(true);
                }
                showRestartHint();
            });
            return;
        } else if (position == statusAlwaysRow) {
            boolean on = !app.heartgram.HeartGramPrefs.prefs().getBoolean("status_always", false);
            app.heartgram.HeartGramPrefs.prefs().edit().putBoolean("status_always", on).apply();
            if (view instanceof org.telegram.ui.Cells.TextCheckCell) {
                ((org.telegram.ui.Cells.TextCheckCell) view).setChecked(on);
            }
            return;
        } else if (position == centerTitleRow) {
            // Обычный переключатель, а не селектор из четырёх пунктов:
            // центровка либо есть, либо нет.
            AppearanceConfig.setCenterTitle(!AppearanceConfig.centerTitle());
            if (view instanceof org.telegram.ui.Cells.TextCheckCell) {
                ((org.telegram.ui.Cells.TextCheckCell) view)
                        .setChecked(AppearanceConfig.INSTANCE.centerTitle());
            }
            if (chatListPreviewCell != null) {
                chatListPreviewCell.updateCentered(true);
            }
            rebuildAll();
            return;
        } else if (position == titleTextRow) {
            Runnable onTitleTextChanged = () -> {
                if (chatListPreviewCell != null) {
                    chatListPreviewCell.updateTitle(true);
                    // Эмодзи-статус стоит вплотную к заголовку, и его позиция зависит от длины
                    // текста.
                    chatListPreviewCell.updateStatus(true);
                }
                getNotificationCenter().postNotificationName(
                        NotificationCenter.currentUserPremiumStatusChanged);
                // Сам заголовок списка чатов ставится один раз в DialogsActivity.createView
                // (:3645), по уведомлению он не переустанавливается — нужна пересборка вьюх.
                rebuildAll();
            };
            showTitleTextSelector(onTitleTextChanged);
            return;
        } else if (position == forceSnowRow) {
            boolean enabled = NekoConfig.actionBarDecoration.Int() != 1;
            NekoConfig.actionBarDecoration.setConfigInt(enabled ? 1 : 0);
            NaConfig.INSTANCE.getChatDecoration().setConfigInt(enabled ? 1 : 0);
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(enabled);
            }
            rebuildAll();
            if (enabled) {
                showPowerSaverNotice();
            }
            return;
        } else if (position == forceBlurRow) {
            boolean enabled = !LiteMode.isEnabledSetting(LiteMode.FLAG_CHAT_BLUR);
            LiteMode.toggleFlag(LiteMode.FLAG_CHAT_BLUR, enabled);
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(enabled);
            }
            rebuildAll();
            if (enabled) {
                showPowerSaverNotice();
            }
            return;
        } else if (position == separateHeadersRow
                && AppearanceConfig.sectionsSeparatedHeadersForced()) {
            // При «Сегментах» строка нарисована выключенной,
            // клик по ней ничего не меняет.
            return;
        }

        ConfigItem item = null;
        boolean rebuild = false;
        boolean restart = false;
        boolean clearTypefaces = false;

        if (position == useSystemFontsRow) {
            item = NekoConfig.typeface;
            restart = true;
            clearTypefaces = true;
        } else if (position == gooeyAvatarRow) {
            item = AppearanceConfig.gooeyAvatarAnimation;
        } else if (position == customThemesRow) {
            item = AppearanceConfig.customThemes;
        } else if (position == separateHeadersRow) {
            item = AppearanceConfig.separateHeaders;
        } else if (position == disableAvatarBlurRow) {
            item = NaConfig.INSTANCE.getDisableAvatarBlur();
            rebuild = true;
        } else if (position == singleCornerRadiusRow) {
            item = AppearanceConfig.singleCornerRadius;
            rebuild = true;
        } else if (position == senderMiniAvatarsRow) {
            item = AppearanceConfig.senderMiniAvatars;
        }

        if (item == null) {
            return;
        }

        boolean value = item.toggleConfigBool();
        if (clearTypefaces) {
            AndroidUtilities.clearTypefaceCache();
        }
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(value);
        }
        if (rebuild) {
            rebuildAll();
        }
        if (restart) {
            showRestartHint();
        }
    }

    /** Preserve the normal detail-row height; grow only when its subtitle or font needs it. */
    private static final class AppearanceLinkCell extends TextDetailSettingsCell {
        AppearanceLinkCell(Context context) {
            super(context);
            useSettingsTextRhythm();
            setMultilineDetail(true);
            getValueTextView().setMaxLines(3);
            getValueTextView().setEllipsize(TextUtils.TruncateAt.END);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            int titleTop = ((LayoutParams) getTextView().getLayoutParams()).topMargin;
            int valueTop = ((LayoutParams) getValueTextView().getLayoutParams()).topMargin;
            int extra = Math.max(0, titleTop + getTextView().getMeasuredHeight()
                    + AndroidUtilities.dp(2) - valueTop);
            // On a single-line link the beta row had a fixed content slot. The 12dp
            // trailing padding is for wrapped descriptions and must not grow that slot.
            int regular = AndroidUtilities.dp(64);
            int contentEnd = valueTop + extra + getValueTextView().getMeasuredHeight()
                    - getValueTextView().getPaddingBottom();
            if (getTextView().getLineCount() == 1 && getValueTextView().getLineCount() == 1
                    && contentEnd <= regular) {
                int target = AndroidUtilities.dp(app.exteraless.appearance.M3ListItems.detailRowHeight(64));
                float inset = (target - regular) * .5f;
                getTextView().setTranslationY(inset);
                getValueTextView().setTranslationY(inset + extra);
                setMeasuredDimension(getMeasuredWidth(), target);
                return;
            }
            int natural = Math.max(getMeasuredHeight(), valueTop + extra + getValueTextView().getMeasuredHeight());
            int target = Math.max(natural, AndroidUtilities.dp(app.exteraless.appearance.M3ListItems.detailRowHeight(64)));
            float inset = (target - natural) * .5f;
            getTextView().setTranslationY(inset);
            getValueTextView().setTranslationY(inset + extra);
            setMeasuredDimension(getMeasuredWidth(), target);
        }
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
                    view = new org.telegram.ui.Cells.TextCheckCell2(mContext);
                    view.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    break;
                case TYPE_ROUND_CHECK: {
                    // Тип 4 — круглая галочка с отступом под вложенный пункт,
                    // ровно как у exteraGram в UniversalAdapter (view type 35).
                    org.telegram.ui.Cells.CheckBoxCell checkBoxCell =
                            new org.telegram.ui.Cells.CheckBoxCell(mContext, 4, 21, resourcesProvider);
                    checkBoxCell.getCheckBoxRound().setColor(Theme.key_switch2TrackChecked,
                            Theme.key_radioBackground, Theme.key_checkboxCheck);
                    checkBoxCell.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    view = checkBoxCell;
                    break;
                }
                case TYPE_AVATAR_CORNERS:
                    avatarCornersPreviewCell = new AvatarCornersPreviewCell(mContext,
                            OpenExteraAppearanceActivity.this::rebuildAll);
                    avatarCornersPreviewCell.setNeedDivider(true);
                    view = avatarCornersPreviewCell;
                    break;
                case TYPE_CHAT_LIST:
                    chatListPreviewCell = new ChatListPreviewCell(mContext);
                    view = chatListPreviewCell;
                    break;
                case TYPE_PILL_SLIDER: {
                    AvatarCornersSeekBar pill = new AvatarCornersSeekBar(mContext, value -> {
                        app.heartgram.HeartGramPrefs.prefs().edit().putInt("folder_pill_h", value).apply();
                        if (foldersPreviewCell != null) foldersPreviewCell.refresh();
                        AndroidUtilities.cancelRunOnUIThread(reloadFolders);
                        AndroidUtilities.runOnUIThread(reloadFolders, 150);
                    }, 24, 40, app.heartgram.HeartGramLabels.tr("Высота кнопки", "Button height"), "24", "40");
                    pill.setValueSuffix("dp");
                    pill.setValue(app.heartgram.HeartGramPrefs.folderPillHeight());
                    pill.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    view = pill;
                    break;
                }
                case TYPE_FOLDER_STYLE:
                    view = new app.heartgram.folders.FolderStyleView(mContext, () -> {
                        if (foldersPreviewCell != null) foldersPreviewCell.refresh();
                        // The height row is the only structural change. Keep the preview and scroll state.
                        int oldHeightRow = folderPillHeightRow;
                        if (listView != null && listView.isAnimating()) listView.getItemAnimator().endAnimations();
                        updateRows();
                        if (listAdapter != null) {
                            if (oldHeightRow < 0 && folderPillHeightRow >= 0) listAdapter.notifyItemInserted(folderPillHeightRow);
                            if (oldHeightRow >= 0 && folderPillHeightRow < 0) listAdapter.notifyItemRemoved(oldHeightRow);
                        }
                        AndroidUtilities.cancelRunOnUIThread(reloadFolders);
                        AndroidUtilities.runOnUIThread(reloadFolders, 150);
                    });
                    break;
                case TYPE_FOLDERS:
                    foldersPreviewCell = new FoldersPreviewCell(mContext, resourcesProvider);
                    view = foldersPreviewCell;
                    break;
                case TYPE_FAB_SHAPE:
                    fabShapeCell = new FabShapeCell(mContext,
                            OpenExteraAppearanceActivity.this::rebuildAll);
                    fabShapeCell.setNeedDivider(true);
                    view = fabShapeCell;
                    break;
                case TYPE_DETAIL_SETTINGS: {
                    TextDetailSettingsCell detailCell = new AppearanceLinkCell(mContext);
                    detailCell.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    view = detailCell;
                    break;
                }
                case TYPE_SECTION_SLIDER:
                    AvatarCornersSeekBar slider = new AvatarCornersSeekBar(mContext,
                            OpenExteraAppearanceActivity.this::onSectionRadiusChanged,
                            0, AppearanceConfig.AVATAR_CORNERS_MAX,
                            getString(R.string.OEAppearanceSectionRadius),
                            getString(R.string.OEAppearanceSectionRadiusOff),
                            getString(R.string.OEAppearanceSectionRadiusMax));
                    slider.setValueSuffix("dp");
                    slider.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
                    view = slider;
                    break;
                default:
                    return super.onCreateViewHolder(parent, viewType);
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial) {
            switch (holder.getItemViewType()) {
                case TYPE_FOLDERS:
                    foldersPreviewCell = (FoldersPreviewCell) holder.itemView;
                    foldersPreviewCell.refresh();
                    break;
                case TYPE_PILL_SLIDER:
                    ((AvatarCornersSeekBar) holder.itemView).setValue(app.heartgram.HeartGramPrefs.folderPillHeight());
                    break;
                case TYPE_SECTION_SLIDER:
                    ((AvatarCornersSeekBar) holder.itemView).setValue(AppearanceConfig.settingsSectionRadius());
                    break;
                case TYPE_HEADER: {
                    HeaderCell cell = (HeaderCell) holder.itemView;
                    if (position == appearanceHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceGeneral));
                    } else if (position == sectionsHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceSections));
                    } else if (position == blurHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceBlur));
                    } else if (position == chatListHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceChatList));
                    } else if (position == foldersHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceFolders));
                    } else if (position == linksHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceInterface));
                    }
                    break;
                }
                case TYPE_CHECK: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    if (HeartGramOption.bind(rowMapReverse.get(position), cell)) break;
                    // Ячейки переиспользуются, поэтому «включённость» надо возвращать явно:
                    // иначе строка, побывавшая заблокированной, останется полупрозрачной.
                    cell.setEnabled(position != separateHeadersRow
                            || !AppearanceConfig.sectionsSeparatedHeadersForced(), null);
                    if (position == statusAlwaysRow) {
                        cell.setTextAndCheck(app.heartgram.HeartGramLabels.tr("Всегда анимировать статус", "Always animate the status"),
                                app.heartgram.HeartGramPrefs.prefs().getBoolean("status_always", false), true);
                    } else if (position == centerTitleRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceCenterTitle),
                                AppearanceConfig.INSTANCE.centerTitle(), true);
                    } else if (position == useSystemFontsRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceUseSystemFonts), NekoConfig.typeface.Bool(), true);
                    } else if (position == gooeyAvatarRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceGooeyAvatar), AppearanceConfig.gooeyAvatarAnimation.Bool(), true);
                    } else if (position == customThemesRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceCustomThemes), AppearanceConfig.customThemes.Bool(), false);
                    } else if (position == separateHeadersRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceSeparateHeaders), AppearanceConfig.sectionsSeparatedHeaders(), true);
                    } else if (position == forceBlurRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceForceBlur), LiteMode.isEnabledSetting(LiteMode.FLAG_CHAT_BLUR), true);
                    } else if (position == disableAvatarBlurRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceDisableAvatarBlur), NaConfig.INSTANCE.getDisableAvatarBlur().Bool(), false);
                    } else if (position == singleCornerRadiusRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceSingleCornerRadius), AppearanceConfig.singleCornerRadius.Bool(), false);
                    } else if (position == forceSnowRow) {
                        cell.setTextAndValueAndCheck(getString(R.string.OEAppearanceForceSnow), getString(R.string.OEAppearanceForceSnowInfo), NekoConfig.actionBarDecoration.Int() == 1, true, true);
                    } else if (position == senderMiniAvatarsRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceSenderMiniAvatars), AppearanceConfig.senderMiniAvatars.Bool(), true);
                    } else if (position == folderTitleRow) {
                        cell.setTextAndValueAndCheck(app.heartgram.HeartGramLabels.tr("Папка в заголовке", "Folder in the title"),
                                app.heartgram.HeartGramLabels.tr("В режиме «Только иконки». Если выключено, в заголовке остаётся имя или название клиента.",
                                        "In the icons-only mode. If off, the title keeps the username or the app name."),
                                app.heartgram.HeartGramPrefs.folderTitleInHeader(), true, true);
                    } else if (position == tilesRow) {
                        cell.setTextAndValueAndCheck(app.heartgram.HeartGramLabels.tr("Чаты плитками", "Chats as tiles"),
                                app.heartgram.HeartGramLabels.tr("Карточки с зазором вместо сплошного списка", "Cards with gaps instead of a flat list"),
                                app.heartgram.tiles.ChatTiles.enabled(), true, true);
                    }
                    break;
                }
                case TYPE_EXPANDABLE_SWITCH: {
                    org.telegram.ui.Cells.TextCheckCell2 cell =
                            (org.telegram.ui.Cells.TextCheckCell2) holder.itemView;
                    // Иначе выключенная группа горит красным: Switch по умолчанию
                    // идёт в «разрешительных» цветах экрана прав участника.
                    cell.useStandardSwitchColors();
                    if (position == iosGroupRow) {
                        cell.setTextAndCheck(getString(R.string.OEAppearanceIosDesign),
                                iosSelectedCount() > 0, true, partial);
                        cell.setCollapseArrow(iosSelectedCount() + "/" + IOS_STYLE_COUNT, !iosExpanded, partial,
                                OpenExteraAppearanceActivity.this::toggleAllIosStyles);
                        break;
                    }
                    cell.setTextAndCheck(getString(R.string.OEAppearanceMaterialDesign3),
                            md3SelectedCount() > 0, true);
                    // Правая зона (76 dp за разделителем) — сам переключатель, как у exteraGram:
                    // туда уходит клик по мастер-тумблеру. Тело строки сворачивает группу.
                    cell.setCollapseArrow(md3SelectedCount() + "/" + MD3_STYLE_COUNT, !md3Expanded, partial,
                            OpenExteraAppearanceActivity.this::toggleAllMd3StylesFromCell);
                    break;
                }
                case TYPE_ROUND_CHECK: {
                    org.telegram.ui.Cells.CheckBoxCell cell =
                            (org.telegram.ui.Cells.CheckBoxCell) holder.itemView;
                    if (position == md3LoadingRow) {
                        cell.setText(getString(R.string.OEAppearanceNewLoadingStyle), "",
                                AppearanceConfig.newLoadingStyle.Bool(), true, partial);
                    } else if (position == md3SliderRow) {
                        cell.setText(getString(R.string.OEAppearanceSliderStyle), "",
                                isMd3(NaConfig.INSTANCE.getSliderStyle().Int()), true, partial);
                    } else if (position == md3SwitchRow) {
                        cell.setText(getString(R.string.OEAppearanceSwitchStyle), "",
                                isMd3Switch(NaConfig.INSTANCE.getSwitchStyle().Int()), true, partial);
                    } else if (position == md3ChatHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceNewChatHeaderStyle), "",
                                AppearanceConfig.newChatHeaderStyle.Bool(), true, partial);
                    } else if (position == md3NavBarRow) {
                        cell.setText(getString(R.string.OEAppearanceNewNavigationBarStyle), "",
                                AppearanceConfig.newNavigationBarStyle.Bool(), true, partial);
                    } else if (position == md3ListItemsRow) {
                        cell.setText(getString(R.string.OEAppearanceM3ListItems), "",
                                AppearanceConfig.m3ListItems.Bool(), true, partial);
                    } else if (position == md3PlayerRow) {
                        cell.setText(getString(R.string.OEAppearanceMd3Player), "",
                                AppearanceConfig.md3Player.Bool(), true, partial);
                    } else if (position == md3MiniPlayerRow) {
                        cell.setText(getString(R.string.OEAppearanceMd3MiniPlayer), "",
                                AppearanceConfig.md3MiniPlayer.Bool(), true, partial);
                    } else if (position == md3ProfileActionsRow) {
                        cell.setText(getString(R.string.NewProfileActionsStyle), "",
                                AppearanceConfig.newProfileActionsStyle.Bool(), true, partial);
                    } else if (position == md3TilesRow) {
                        cell.setText(getString(R.string.HGMd3Tiles), "",
                                app.heartgram.tiles.ChatTiles.enabled(), false, partial);
                    } else if (position == iosNavBarRow) {
                        cell.setText(getString(R.string.OEAppearanceIosNavigationBarStyle), "",
                                AppearanceConfig.iosNavigationBarStyle.Bool(), true, partial);
                    } else if (position == iosChatHeaderRow) {
                        cell.setText(getString(R.string.OEAppearanceIosChatHeader), "",
                                AppearanceConfig.iosChatHeader.Bool(), false, partial);
                    }
                    cell.setPad(1);
                    // По умолчанию ячейка этого типа красит текст серым; у exteraGram
                    // вложенные пункты того же цвета, что и обычные строки.
                    cell.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
                    break;
                }
                case TYPE_SETTINGS: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    if (position == folderPillHeightRow) {
                        cell.setTextAndValue(app.heartgram.HeartGramLabels.tr("Высота кнопки", "Button height"),
                                app.heartgram.HeartGramPrefs.folderPillHeight() + " dp", true);
                    } else if (position == tilesRadiusRow) {
                        cell.setTextAndValue(app.heartgram.HeartGramLabels.tr("Скругление плиток", "Tile corner radius"),
                                app.heartgram.tiles.ChatTiles.radius() + " dp", true);
                    } else if (position == tilesGapRow) {
                        cell.setTextAndValue(app.heartgram.HeartGramLabels.tr("Зазор между плитками", "Gap between tiles"),
                                app.heartgram.tiles.ChatTiles.gap() + " dp", true);
                    } else if (position == tilesBrightRow) {
                        int br = app.heartgram.tiles.ChatTiles.brightness();
                        cell.setTextAndValue(app.heartgram.HeartGramLabels.tr("Яркость плиток", "Tile brightness"),
                                br == 0 ? app.heartgram.HeartGramLabels.tr("Как в теме", "Theme default") : (br > 0 ? "+" : "") + br + "%", true);
                    } else if (position == tilesTintRow) {
                        cell.setTextAndValue(app.heartgram.HeartGramLabels.tr("Цвет плиток", "Tile color"),
                                app.heartgram.tiles.ChatTiles.tint() == 1 ? app.heartgram.HeartGramLabels.tr("С оттенком акцента", "Accent tint")
                                        : app.heartgram.HeartGramLabels.tr("Нейтральный", "Neutral"), true);
                    } else if (position == dividerStyleRow) {
                        String[] v = {getString(R.string.OEAppearanceDividerHidden), getString(R.string.OEAppearanceDividerLine), getString(R.string.OEAppearanceDividerSegments)};
                        cell.setTextAndValue(getString(R.string.OEAppearanceDividerStyle), v[clamp(AppearanceConfig.dividerStyle.Int(), v.length)], false);
                    } else if (position == glassOutlineRow) {
                        String[] v = {getString(R.string.OEAppearanceGlassOutlineGlare), getString(R.string.OEAppearanceGlassOutlineSolid), getString(R.string.OEAppearanceGlassOutlineHidden)};
                        cell.setTextAndValue(getString(R.string.OEAppearanceGlassOutline), v[clamp(AppearanceConfig.glassOutlineStyle.Int(), v.length)], true);
                    } else if (position == headerBlurStyleRow) {
                        cell.setTextAndValue(getString(R.string.HeaderBlurStyle), headerBlurLabel(AppearanceConfig.headerBlurStyle.Int()), true);
                    } else if (position == startupFolderRow) {
                        cell.setTextAndValue(getString(R.string.OEStartupFolder), startupFolderValue(), true);
                    } else if (position == tabTitleStyleRow) {
                        CharSequence[] v = tabTitleOptions();
                        cell.setTextAndValue(getString(R.string.OEAppearanceTabTitleStyle), v[tabTitleIndex(NekoConfig.tabsTitleType.Int())], true);
                    } else if (position == tabCounterRow) {
                        String[] v = {getString(R.string.OEAppearanceTabCounterAll),
                                getString(R.string.OEAppearanceTabCounterUnmuted),
                                getString(R.string.OEAppearanceTabCounterOff)};
                        cell.setTextAndValue(getString(R.string.OEAppearanceTabCounter), v[clamp(NaConfig.INSTANCE.getIgnoreUnreadCount().Int(), v.length)], false);
                    } else if (position == titleTextRow) {
                        CharSequence[] v = titleTextOptions();
                        int titleText = clamp(AppearanceConfig.titleText.Int(), v.length);
                        cell.setTextAndValue(getString(R.string.OEAppearanceTitleText),
                                titleText == AppearanceConfig.TITLE_TEXT_CUSTOM ? NaConfig.INSTANCE.getCustomTitle().String() : v[titleText], false);
                    }
                    break;
                }
                case TYPE_DETAIL_SETTINGS: {
                    // Иконка слева, подпись под заголовком.
                    TextDetailSettingsCell cell = (TextDetailSettingsCell) holder.itemView;
                    cell.setIconColorKey(Theme.key_windowBackgroundWhiteBlueText4);
                    if (position == appNavigationRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.OEAppearanceNavigation), getString(R.string.OEAppearanceNavigationSub), R.drawable.msg_newphone, true);
                    } else if (position == iconPacksRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.OEAppearanceIconPacks), getString(R.string.OEAppearanceIconPacksInfo), R.drawable.msg_sticker, true);
                    } else if (position == emojiSetsRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.EmojiSets), getString(NekoConfig.useSystemEmoji.Bool()
                                ? R.string.OEAppearanceUseSystemEmoji : R.string.OEAppearanceEmojiSetsInfo), R.drawable.msg_emoji_smiles, true);
                    } else if (position == pillStackRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.OEAppearancePillStack), getString(R.string.OEAppearancePillStackInfo), R.drawable.outline_header_search, true);
                    } else if (position == fontsRow) {
                        cell.setTextAndValueAndIcon(app.heartgram.HeartGramLabels.tr("Шрифты", "Fonts"), app.heartgram.settings.FontsActivity.activeFontName(), R.drawable.hg_fonts, true);
                    } else if (position == playerStyleRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.PlayerSettings), getString(R.string.OEPlayerStyleInfo), R.drawable.msg_filled_data_music, true);
                    } else if (position == md3EditorRow) {
                        cell.setTextAndValueAndIcon("Material Design 3", getString(R.string.HGMd3EditorInfo), R.drawable.msg_theme, true);
                    } else if (position == hidingRow) {
                        cell.setTextAndValueAndIcon(getString(R.string.OEAppearanceHiding), getString(R.string.OEAppearanceHidingInfo), R.drawable.msg_archive_hide, false);
                    }
                    break;
                }
                case TYPE_INFO_PRIVACY: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    // Скруглённый «хвост» списка положен последней тени, а она у нас после блока
                    // Blur, а не после строк-переходов.
                    boolean bottom = position == blurDividerRow;
                    if (position == appearanceDividerRow) {
                        cell.setText(getString(R.string.OEAppearanceCustomThemesInfo));
                    } else if (position == blurDividerRow) {
                        cell.setText(getString(R.string.OEAppearanceBlurInfo));
                    } else if (position == avatarsDividerRow) {
                        cell.setText(getString(R.string.OEAppearanceSingleCornerRadiusInfo));
                    } else if (position == chatListDividerRow) {
                        cell.setText(getString(R.string.OEAppearanceChatListInfo));
                    } else if (position == foldersDividerRow) {
                        cell.setText(getString(R.string.OEAppearanceFoldersInfo));
                    } else {
                        cell.setText(null);
                    }
                    cell.setBackground(Theme.getThemedDrawable(mContext,
                            bottom ? R.drawable.greydivider_bottom : R.drawable.greydivider,
                            Theme.key_windowBackgroundGrayShadow));
                    break;
                }
            }
        }

        /**
         * Свои типы ячеек базовый адаптер считает некликабельными.
         *
         * Для превью это верно, а группа Material Design 3 и галочки внутри неё
         * обработчики имеют: RecyclerListView не только не доводил до них клик,
         * но и звал setEnabled(false) на строке (onChildAttachedToWindow) — из-за
         * чего вся группа выглядела погашенной.
         */
        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            final int type = holder.getItemViewType();
            if (type == TYPE_EXPANDABLE_SWITCH || type == TYPE_ROUND_CHECK) {
                return true;
            }
            return super.isEnabled(holder);
        }

        @Override
        public int getItemViewType(int position) {
            if (position == avatarCornersPreviewRow) {
                return TYPE_AVATAR_CORNERS;
            } else if (position == chatListPreviewRow) {
                return TYPE_CHAT_LIST;
            } else if (position == foldersPreviewRow) {
                return TYPE_FOLDERS;
            } else if (position == folderStyleRow) {
                return TYPE_FOLDER_STYLE;
            } else if (position == folderPillHeightRow) {
                return TYPE_PILL_SLIDER;
            } else if (position == sectionRadiusRow) {
                return TYPE_SECTION_SLIDER;
            } else if (position == appearanceHeaderRow || position == sectionsHeaderRow
                    || position == blurHeaderRow || position == chatListHeaderRow
                    || position == foldersHeaderRow || position == linksHeaderRow) {
                return TYPE_HEADER;
            } else if (position == appearanceDividerRow || position == sectionsDividerRow
                    || position == blurDividerRow || position == avatarsDividerRow
                    || position == chatListDividerRow || position == foldersDividerRow
                    || position == linksDividerRow) {
                return TYPE_INFO_PRIVACY;
            } else if (position == fabShapeRow) {
                return TYPE_FAB_SHAPE;
            } else if (position == appNavigationRow || position == iconPacksRow
                    || position == fontsRow || position == emojiSetsRow || position == pillStackRow || position == playerStyleRow || position == md3EditorRow || position == hidingRow) {
                return TYPE_DETAIL_SETTINGS;
            } else if (position == md3GroupRow || position == iosGroupRow) {
                return TYPE_EXPANDABLE_SWITCH;
            } else if (position == md3LoadingRow || position == md3SliderRow
                    || position == md3SwitchRow || position == md3ChatHeaderRow
                    || position == md3NavBarRow || position == md3ListItemsRow
                    || position == md3PlayerRow || position == md3MiniPlayerRow || position == md3ProfileActionsRow || position == md3TilesRow
                    || position == iosNavBarRow || position == iosChatHeaderRow) {
                return TYPE_ROUND_CHECK;
            } else if (position == folderPillHeightRow || position == tilesRadiusRow || position == tilesGapRow || position == tilesBrightRow || position == tilesTintRow || position == dividerStyleRow || position == glassOutlineRow || position == headerBlurStyleRow
                    || position == tabTitleStyleRow
                    || position == startupFolderRow
                    || position == tabCounterRow || position == titleTextRow) {
                return TYPE_SETTINGS;
            }
            return TYPE_CHECK;
        }
    }

    /** Сколько стилей MD3 включено. Счётчик рядом с шевроном. */
    private static final int MD3_STYLE_COUNT = 10;
    /** Значение селектора NagramX, соответствующее Material Design 3. */
    private static final int STYLE_MD3 = 2;

    private static final int SWITCH_STYLE_M3 = org.telegram.ui.Components.Switch.SWITCH_STYLE_M3;

    private static boolean isMd3(int styleValue) {
        return styleValue == STYLE_MD3;
    }

    private static boolean isMd3Switch(int styleValue) {
        return styleValue == STYLE_MD3 || styleValue == SWITCH_STYLE_M3;
    }

    private int md3SelectedCount() {
        int n = 0;
        if (AppearanceConfig.newLoadingStyle.Bool()) n++;
        if (isMd3(NaConfig.INSTANCE.getSliderStyle().Int())) n++;
        if (isMd3Switch(NaConfig.INSTANCE.getSwitchStyle().Int())) n++;
        if (AppearanceConfig.newChatHeaderStyle.Bool()) n++;
        if (AppearanceConfig.newNavigationBarStyle.Bool()) n++;
        if (AppearanceConfig.m3ListItems.Bool()) n++;
        if (AppearanceConfig.md3Player.Bool()) n++;
        if (AppearanceConfig.md3MiniPlayer.Bool()) n++;
        if (AppearanceConfig.newProfileActionsStyle.Bool()) n++;
        if (app.heartgram.tiles.ChatTiles.enabled()) n++;
        return n;
    }

    private String headerBlurLabel(int style) {
        if (style == 1 && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            return getString(R.string.HeaderBlurProgressive);
        }
        if (style == 2) {
            return getString(R.string.HeaderBlurFade);
        }
        return getString(R.string.HeaderBlurDefault);
    }

    private void showHeaderBlurSelector(int position) {
        if (getParentActivity() == null) {
            return;
        }
        boolean hasProgressive = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU;
        final int[] values = hasProgressive ? new int[]{0, 1, 2} : new int[]{0, 2};
        final CharSequence[] labels = hasProgressive
                ? new CharSequence[]{getString(R.string.HeaderBlurDefault), getString(R.string.HeaderBlurProgressive), getString(R.string.HeaderBlurFade)}
                : new CharSequence[]{getString(R.string.HeaderBlurDefault), getString(R.string.HeaderBlurFade)};
        int selected = java.util.Arrays.binarySearch(values, AppearanceConfig.headerBlurStyle.Int());
        showChoices(position, getString(R.string.HeaderBlurStyle), labels, Math.max(0, selected), which -> {
            AppearanceConfig.headerBlurStyle.setConfigInt(values[clamp(which, values.length)]);
            if (listAdapter != null) {
                listAdapter.notifyItemChanged(position);
            }
            rebuildAll();
        });
    }

    private void onM3ListItemsChanged() {
        AppearanceConfig.invalidateDividerStyle();
        Theme.applyCommonTheme();
        if (listView != null) {
            listView.setSettingsSections(true);
            if (layoutManager != null && listAdapter != null) {
                int first = layoutManager.findFirstVisibleItemPosition();
                View topChild = first != RecyclerView.NO_POSITION ? layoutManager.findViewByPosition(first) : null;
                int topOffset = topChild != null ? topChild.getTop() - listView.getPaddingTop() : 0;
                listView.setAdapter(listAdapter);
                if (first != RecyclerView.NO_POSITION) {
                    layoutManager.scrollToPositionWithOffset(first, topOffset);
                }
            }
            listView.invalidateItemDecorations();
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.reloadInterface);
    }

    /**
     * Клик по мастер-переключателю группы: если включено хоть что-то — гасим всё,
     * иначе включаем всё. Так же ведёт себя handleMD3StylesSwitchClick exteraGram.
     */
    private void toggleAllMd3StylesFromCell() {
        toggleAllMd3Styles();
    }

    private static void leaveFloatingBottomNavigation() {
        if (MainTabsLayout.isBottomNavigationFloating()) {
            MainTabsLayout.setBottomNavigationMode(MainTabsLayout.BOTTOM_NAVIGATION_MODE_SHOW);
        }
    }

    private static final int IOS_STYLE_COUNT = 2;

    private int iosSelectedCount() {
        int n = 0;
        if (AppearanceConfig.iosNavigationBarStyle.Bool()) n++;
        if (AppearanceConfig.iosChatHeader.Bool()) n++;
        return n;
    }

    private void toggleAllIosStyles() {
        boolean enable = iosSelectedCount() == 0;
        AppearanceConfig.iosNavigationBarStyle.setConfigBool(enable);
        AppearanceConfig.iosChatHeader.setConfigBool(enable);
        if (enable) {
            AppearanceConfig.newNavigationBarStyle.setConfigBool(false);
        }
        rebuildAll();
        if (listAdapter != null && iosGroupRow >= 0) {
            listAdapter.notifyItemRangeChanged(iosGroupRow, iosExpanded ? iosChatHeaderRow - iosGroupRow + 1 : 1, PARTIAL);
        }
    }

    private void toggleAllMd3Styles() {
        boolean enable = md3SelectedCount() == 0;
        AppearanceConfig.newLoadingStyle.setConfigBool(enable);
        AppearanceConfig.newChatHeaderStyle.setConfigBool(enable);
        AppearanceConfig.newNavigationBarStyle.setConfigBool(enable);
        AppearanceConfig.m3ListItems.setConfigBool(enable);
        AppearanceConfig.md3Player.setConfigBool(enable);
        AppearanceConfig.md3MiniPlayer.setConfigBool(enable);
        AppearanceConfig.newProfileActionsStyle.setConfigBool(enable);
        app.heartgram.HeartGramPrefs.prefs().edit().putBoolean("tiles", enable).apply();
        hgRefreshTiles(true);
        onM3ListItemsChanged();
        if (enable) {
            AppearanceConfig.iosNavigationBarStyle.setConfigBool(false);
            leaveFloatingBottomNavigation();
        }
        NaConfig.INSTANCE.getSliderStyle().setConfigInt(enable ? STYLE_MD3 : 0);
        NaConfig.INSTANCE.getSwitchStyle().setConfigInt(enable ? SWITCH_STYLE_M3 : 0);
        if (avatarCornersPreviewCell != null) {
            avatarCornersPreviewCell.invalidate();
        }
        // Перезапуск не нужен: все восемь стилей читаются при отрисовке или при создании вьюх.
        rebuildAll();
        rebuildRowsAndNotify();
    }

    private static int clamp(int value, int size) {
        if (value < 0) return 0;
        if (value >= size) return size - 1;
        return value;
    }

    @Override
    public void onResume() {
        super.onResume();
        AndroidUtilities.runOnUIThread(this::invalidatePreviews);
        if (foldersPreviewCell != null) {
            foldersPreviewCell.updateAllChatsTabName(false);
        }
        if (listAdapter != null && emojiSetsRow >= 0) {
            listAdapter.notifyItemChanged(emojiSetsRow);
        }
    }

    @Override
    public void onFragmentDestroy() {
        // Отложенная пересборка после слайдера радиуса переживёт закрытие экрана, если её не снять.
        AndroidUtilities.cancelRunOnUIThread(sectionRadiusRebuild);
        super.onFragmentDestroy();
    }
}
