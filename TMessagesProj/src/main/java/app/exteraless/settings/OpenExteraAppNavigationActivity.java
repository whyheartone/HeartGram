package app.exteraless.settings;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import app.exteraless.appearance.AppearanceConfig;
import app.exteraless.appearance.AvatarCornersSeekBar;
import app.exteraless.drawer.MainMenuHelper;
import app.exteraless.drawer.MainMenuItem;
import app.exteraless.drawer.MainMenuLayout;
import app.exteraless.settings.utils.SettingsRowMenu;
import app.exteraless.utils.UtilsConfig;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import app.exteraless.drawer.DrawerIconSet;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.MainTabsLayout;

import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.helpers.SettingsHelper;
import xyz.nextalone.nagram.NaConfig;

/**
 * Экран «App Navigation».
 *
 * Собран на {@link UniversalRecyclerView}, а не на {@code BaseNekoSettingsActivity}:
 * только здесь есть перетаскивание строк, без которого редактор порядка пунктов
 * бокового меню не собрать.
 *
 * Режим нижней панели трёхпозиционный, как в exteraGram: «Показать», «Скрыть»,
 * «Плавающая». Хранит его {@link MainTabsLayout}.
 */
public class OpenExteraAppNavigationActivity extends BaseFragment implements org.telegram.ui.ActionBar.ActionBarLayout.SharedGlassBackTransition {
    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }


    // id строк-настроек. Отрицательные, чтобы не пересечься с id пунктов меню,
    // которые совпадают с id самих MainMenuItem.
    private static final int ID_WALLPAPER_PREVIEW = -119, ID_RESET_WALLPAPER = -120;
    private static final int ID_WALLPAPER = -114, ID_HEIGHT = -115, ID_ZOOM = -116, ID_X = -117, ID_Y = -118;
    private static final int ID_DRAWER_ICONS = -113;
    private static final int ID_TABLET_MODE = -101;
    private static final int ID_BACK_ANIMATION = -102;
    private static final int ID_BOTTOM_NAVIGATION_BAR = -106;
    private static final int ID_PREDICTIVE_INTENSITY = -103;
    private static final int ID_DRAWER = -104;
    private static final int ID_IMMERSIVE = -105;
    private static final int ID_HIDE_TAB_TITLES = -107;
    private static final int ID_HIDE_CONTACTS_TAB = -108;
    private static final int ID_HIDE_CALLS_TAB = -109;
    private static final int ID_HIDE_PROFILE_TAB = -110;
    private static final int ID_ALWAYS_DOWNLOADS = -111;
    private static final int ID_TELEGRAM_NEWS_TAB = -112;

    /** Кнопка «добавить разделитель». */
    private static final int ID_ADD_DIVIDER = -200;

    /**
     * Разделителей в списке может быть несколько, а id у них общий (-1), поэтому адаптеру
     * нужны различимые: раздаём стабильные id от -2000 вниз.
     */
    private static final int DIVIDER_ID_BASE = -2000;

    @Override
    protected UniversalRecyclerView getListViewForSimpleGlass() {
        return listView;
    }

    private UniversalRecyclerView listView;
    private ActionBarMenuItem resetItem;
    private UItem intensityItem;
    private final ArrayList<UItem> wallpaperItems = new ArrayList<>();

    private final ArrayList<Integer> stableDividerIds = new ArrayList<>();
    private int nextDividerId = DIVIDER_ID_BASE;

    @Override
    public View createView(Context context) {
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(getString(R.string.OEAppNavigation));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        final FrameLayout contentView = new FrameLayout(context);
        contentView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        intensityItem = null;
        wallpaperItems.clear();
        listView = new UniversalRecyclerView(this, this::fillItems, this::onItemClick, this::onItemLongClick);
        var animator = listView.getItemAnimator();
        if (!org.telegram.messenger.SharedConfig.animationsEnabled()) {
            listView.setItemAnimator(null);
        } else if (animator != null) {
            animator.setRemoveDuration(105);
            animator.setAddDuration(155);
            animator.setMoveDuration(200);
        }
        listView.setSettingsSections(false);
        listView.adapter.setApplyBackground(false);
        listView.allowReorder(true);
        // Именно на списке, а не на адаптере: ItemTouchHelper создаётся и цепляется
        // только здесь, у адаптера одноимённый метод лишь запоминает колбэк.
        listView.listenReorder(this::onReordered);
        listView.setReorderClampToSection(true);
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        // Кнопка сброса раскладки меню: появляется, только когда раскладка отличается
        // от дефолтной, и гаснет обратно после сброса.
        resetItem = simpleActionBar.createMenu().addItem(0, R.drawable.msg_reset);
        resetItem.setContentDescription(getString(R.string.Reset));
        resetItem.setOnClickListener(v -> resetMenuLayout());
        updateResetButtonVisibility(false);

        fragmentView = contentView;
        return fragmentView;
    }

    private void resetMenuLayout() {
        MainMenuLayout.reset();
        stableDividerIds.clear();
        nextDividerId = DIVIDER_ID_BASE;
        update();
    }

    private void updateResetButtonVisibility(boolean animated) {
        if (resetItem == null) {
            return;
        }
        final boolean show = !MainMenuLayout.getLayout().equals(MainMenuLayout.getDefaultLayout());
        if (show && resetItem.getVisibility() != View.VISIBLE) {
            AndroidUtilities.updateViewVisibilityAnimated(resetItem, true, 0.5f, animated);
        } else if (!show && resetItem.getVisibility() == View.VISIBLE) {
            AndroidUtilities.updateViewVisibilityAnimated(resetItem, false, 0.5f, animated);
        }
    }

    // ---- содержимое ----

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.OEGeneral)));
        items.add(UItem.asButton(ID_TABLET_MODE, getString(R.string.OETabletMode),
                tabletModes()[clamp(NekoConfig.tabletMode.Int(), 3)]));
        items.add(UItem.asCheck(ID_ALWAYS_DOWNLOADS, getString(R.string.AlwaysShowDownloadIcon))
                .setChecked(NaConfig.INSTANCE.getAlwaysShowDownloadIcon().Bool()));
        // Вместо переключателя Spring Animations здесь трёхпозиционный
        // NaConfig.backAnimationStyle: он покрывает и Spring, и Classic.
        items.add(UItem.asButton(ID_BACK_ANIMATION, getString(R.string.OEBackAnimation),
                backAnimations()[clamp(NaConfig.INSTANCE.getBackAnimationStyle().Int(), backAnimations().length)]));
        items.add(UItem.asShadow(getString(R.string.OEBackAnimationInfo)));

        if (android.os.Build.VERSION.SDK_INT >= 34) {
            if (intensityItem == null) intensityItem = UItem.asCustom(ID_PREDICTIVE_INTENSITY, createIntensitySlider());
            items.add(intensityItem);
            items.add(UItem.asShadow(getString(R.string.OEPredictiveBackInfo)));
        }

        items.add(UItem.asHeader(getString(R.string.OEBottomNavigationBar)));
        items.add(UItem.asButton(ID_BOTTOM_NAVIGATION_BAR, getString(R.string.OEBottomNavigationBarMode),
                bottomNavigationModes()[MainTabsLayout.getBottomNavigationMode()]));
        if (hasBottomTabs()) {
            items.add(UItem.asCheck(ID_HIDE_TAB_TITLES, getString(R.string.MainTabsHideTitles))
                    .setChecked(NaConfig.INSTANCE.getMainTabsHideTitles().Bool()));
            items.add(UItem.asCheck(ID_HIDE_CONTACTS_TAB, getString(R.string.MainTabsHideContacts))
                    .setChecked(NaConfig.INSTANCE.getMainTabsHideContacts().Bool()));
            items.add(UItem.asCheck(ID_HIDE_CALLS_TAB, getString(R.string.MainTabsHideCallsSettings))
                    .setChecked(NaConfig.INSTANCE.getMainTabsHideCallsSettings().Bool()));
            items.add(UItem.asCheck(ID_HIDE_PROFILE_TAB, getString(R.string.MainTabsHideProfile))
                    .setChecked(NaConfig.INSTANCE.getMainTabsHideProfile().Bool()));
            items.add(UItem.asCheck(ID_TELEGRAM_NEWS_TAB, getString(R.string.HGDrawerTelegramNews))
                    .setChecked(AppearanceConfig.showTelegramNewsTab.Bool()));
            if (!getMessagesController().newsFeedAllowed()) {
                items.add(UItem.asShadow(getString(R.string.HGDrawerTelegramNewsUnavailable)));
            }
        }
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.OEAppNavigation)));
        items.add(UItem.asCheck(ID_DRAWER, getString(R.string.OENavigationDrawer))
                .setChecked(AppearanceConfig.navigationDrawer()));
        if (AppearanceConfig.navigationDrawer()) {
            items.add(UItem.asCheck(ID_IMMERSIVE, getString(R.string.OENavigationDrawerImmersive))
                    .setChecked(AppearanceConfig.immersiveDrawerAnimation()));
            items.add(UItem.asButton(ID_DRAWER_ICONS, getString(R.string.HGDrawerIconSet),
                    getString(DrawerIconSet.label(DrawerIconSet.current()))));
            boolean wallpaper = app.heartgram.HeartGramPrefs.prefs().getBoolean("drawer_wallpaper", true);
            items.add(UItem.asCheck(ID_WALLPAPER, app.heartgram.HeartGramLabels.tr("Обои в боковом меню", "Drawer wallpaper")).setChecked(wallpaper));
            if (wallpaper) {
                if (wallpaperItems.isEmpty()) createWallpaperRows();
                items.addAll(wallpaperItems);
            }
        }
        items.add(UItem.asShadow(getString(R.string.OENavigationDrawerInfo)));

        addMenuSection(items, adapter, getString(R.string.OEMainMenuItems), MainMenuLayout.getLayout(), true);
        items.add(UItem.asShadow(getString(R.string.OEMainMenuItemsInfo)));

        final List<Integer> hidden = MainMenuLayout.getHiddenItems();
        if (!hidden.isEmpty()) {
            addMenuSection(items, adapter, getString(R.string.OEMainMenuHiddenItems), hidden, false);
            items.add(UItem.asShadow(null));
        }
    }

    /**
     * Секция пунктов меню.
     *
     * @param reorderable для видимых пунктов true — им раздаются стабильные id разделителей
     *                    и добавляется кнопка «добавить разделитель»
     */
    private void addMenuSection(ArrayList<UItem> items, UniversalAdapter adapter,
                                String title, List<Integer> ids, boolean reorderable) {
        adapter.whiteSectionStart();
        items.add(UItem.asHeader(title));
        adapter.reorderSectionStart();

        int dividerIndex = 0;
        for (int id : ids) {
            if (id == MainMenuItem.DIVIDER.getId()) {
                if (reorderable) {
                    while (stableDividerIds.size() <= dividerIndex) {
                        stableDividerIds.add(nextDividerId--);
                    }
                    items.add(createMenuItem(stableDividerIds.get(dividerIndex), null));
                } else {
                    items.add(createMenuItem(MainMenuItem.DIVIDER.getId(), null));
                }
                dividerIndex++;
                continue;
            }
            final MainMenuHelper.MenuItemInfo info = MainMenuHelper.describeItem(id);
            if (info != null) {
                items.add(createMenuItem(id, info));
            }
        }

        adapter.reorderSectionEnd();
        if (reorderable) {
            items.add(UItem.asButton(ID_ADD_DIVIDER, R.drawable.msg_add,
                    getString(R.string.OEMainMenuAddDivider)).accent());
        }
        adapter.whiteSectionEnd();
    }

    /**
     * Иконку-ремешок повесить некуда: {@code uItem.object2} у нашего UniversalAdapter
     * занят под кнопку «открыть» у ботов. Перетаскивание при этом работает — его даёт
     * allowReorder(true) по долгому нажатию, — поэтому строки оставлены без ремешка.
     */
    private UItem createMenuItem(int id, MainMenuHelper.MenuItemInfo info) {
        if (info == null) {
            return UItem.asButton(id, R.drawable.msg_block, getString(R.string.OEMainMenuDivider));
        }
        return UItem.asButton(id, DrawerIconSet.icon(id, info.iconRes()), info.text());
    }

    // A custom UItem is identified by its view instance. Keep these across drawer edits, including
    // reorder and icon changes, so DiffUtil never replaces the header or a slider under a finger.
    private void createWallpaperRows() {
        UItem preview = UItem.asCustom(ID_WALLPAPER_PREVIEW, wallpaperPreview());
        preview.intValue = LayoutHelper.WRAP_CONTENT;
        wallpaperItems.add(preview);
        wallpaperItems.add(UItem.asCustom(ID_HEIGHT, wallpaperSlider("height", 150, 280, 160, "Высота шапки", "Header height", " dp")));
        wallpaperItems.add(UItem.asCustom(ID_ZOOM, wallpaperSlider("zoom", 100, 300, 100, "Приближение", "Zoom", "%")));
        wallpaperItems.add(UItem.asCustom(ID_X, wallpaperSlider("x", 0, 100, 50, "По горизонтали", "Horizontal position", "%")));
        wallpaperItems.add(UItem.asCustom(ID_Y, wallpaperSlider("y", 0, 100, 50, "По вертикали", "Vertical position", "%")));
        wallpaperItems.add(UItem.asButton(ID_RESET_WALLPAPER, R.drawable.msg_reset,
                app.heartgram.HeartGramLabels.tr("Сбросить настройки обоев", "Reset wallpaper adjustments")));
    }

    private View wallpaperPreview() {
        // Use the drawer's actual image crop and preference listener. The preview
        // does not expose profile, proxy or theme actions to touches or accessibility.
        FrameLayout frame = new FrameLayout(getContext()) {
            @Override public boolean onInterceptTouchEvent(android.view.MotionEvent event) { return true; }
        };
        frame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        frame.setDescendantFocusability(android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        var header = app.exteraless.drawer.DrawerHeaderView.preview(getContext(), currentAccount);
        frame.addView(header, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 160, android.view.Gravity.CENTER_HORIZONTAL));
        return frame;
    }

    private View wallpaperSlider(String axis, int min, int max, int initial, String ru, String en, String suffix) {
        String key = "drawer_wallpaper_" + axis;
        var prefs = app.heartgram.HeartGramPrefs.prefs();
        AvatarCornersSeekBar slider = new AvatarCornersSeekBar(getContext(),
                value -> prefs.edit().putInt(key, value).apply(), min, max,
                app.heartgram.HeartGramLabels.tr(ru, en), min + suffix, max + suffix);
        slider.setValueSuffix(suffix);
        slider.setValue(prefs.getInt(key, initial));
        return slider;
    }

    private View createIntensitySlider() {
        final AvatarCornersSeekBar slider = new AvatarCornersSeekBar(getContext(),
                value -> UtilsConfig.predictiveBackIntensity.setConfigInt(value),
                0, 200,
                getString(R.string.OEPredictiveBackIntensity),
                getString(R.string.OEPredictiveBackOff),
                getString(R.string.OEPredictiveBackMax));
        slider.setValueSuffix("%");
        slider.setValue(UtilsConfig.predictiveBackIntensity.Int());
        return slider;
    }

    // ---- обработка ----

    private static final int[] LINK_IDS = {
            ID_TABLET_MODE, ID_BACK_ANIMATION, ID_PREDICTIVE_INTENSITY, ID_BOTTOM_NAVIGATION_BAR,
            ID_HIDE_TAB_TITLES, ID_HIDE_CONTACTS_TAB, ID_HIDE_CALLS_TAB, ID_HIDE_PROFILE_TAB,
            ID_DRAWER, ID_IMMERSIVE, ID_ALWAYS_DOWNLOADS, ID_DRAWER_ICONS,
            ID_WALLPAPER, ID_HEIGHT, ID_ZOOM, ID_X, ID_Y
    };
    private static final String[] LINK_KEYS = {
            "tabletMode", "backAnimation", "predictiveBackIntensity", "bottomNavigationBar",
            "MainTabsHideTitles", "MainTabsHideContacts", "MainTabsHideCallsSettings", "MainTabsHideProfile",
            "navigationDrawer", "immersiveDrawerAnimation", "AlwaysShowDownloadIcon", "drawerIconSet",
            "drawer_wallpaper", "drawer_wallpaper_height", "drawer_wallpaper_zoom", "drawer_wallpaper_x", "drawer_wallpaper_y"
    };

    private static String linkKey(int id) {
        for (int i = 0; i < LINK_IDS.length; i++) {
            if (LINK_IDS[i] == id) {
                return LINK_KEYS[i];
            }
        }
        return null;
    }

    private static int linkId(String key) {
        for (int i = 0; i < LINK_KEYS.length; i++) {
            if (LINK_KEYS[i].equals(key)) {
                return LINK_IDS[i];
            }
        }
        return 0;
    }

    private boolean onItemLongClick(UItem item, View view, int position, float x, float y) {
        final String key = item == null ? null : linkKey(item.id);
        if (key == null) {
            return false;
        }
        SettingsRowMenu.show(this, view, String.format(Locale.US, "https://%s/%s?r=%s",
                getMessagesController().linkPrefix, SettingsHelper.linkPathFor("exteraless_navigation"), key));
        return true;
    }

    public void scrollToRow(String key, Runnable unknown) {
        final int id = linkId(key);
        final int position = id == 0 || listView == null ? -1 : listView.findPositionByItemId(id);
        if (position < 0) {
            if (unknown != null) {
                unknown.run();
            }
            return;
        }
        listView.highlightRow(() -> {
            listView.layoutManager.scrollToPositionWithOffset(position, dp(60));
            return position;
        });
    }

    private void onItemClick(UItem item, View view, int position, float x, float y) {
        final int id = item.id;

        if (id == ID_TABLET_MODE) {
            showChoice(view, tabletModes(),
                    NekoConfig.tabletMode.Int(), which -> {
                        NekoConfig.tabletMode.setConfigInt(which);
                        setChoiceValue(item, tabletModes()[which]);
                    });
            return;
        }
        if (id == ID_BOTTOM_NAVIGATION_BAR) {
            showChoice(view, bottomNavigationModes(),
                    MainTabsLayout.getBottomNavigationMode(), which -> {
                        if (which == MainTabsLayout.getBottomNavigationMode()) return;
                        item.textValue = bottomNavigationModes()[which];
                        MainTabsLayout.setBottomNavigationMode(which);
                        if (which == MainTabsLayout.BOTTOM_NAVIGATION_MODE_FLOATING) {
                            AppearanceConfig.newNavigationBarStyle.setConfigBool(false);
                        }
                        // Со скрытой панелью «Настройки» доступны только из меню; следить за этим
                        // умеет сама раскладка (MainMenuLayout.ensureSettingsVisibility), поэтому
                        // достаточно перечитать список и пересобрать вьюхи.
                        update();
                        if (getParentLayout() != null) {
                            getParentLayout().rebuildAllFragmentViews(false, false);
                        }
                    });
            return;
        }
        if (id == ID_BACK_ANIMATION) {
            showChoice(view, backAnimations(),
                    NaConfig.INSTANCE.getBackAnimationStyle().Int(), which -> {
                        NaConfig.INSTANCE.getBackAnimationStyle().setConfigInt(which);
                        setChoiceValue(item, backAnimations()[which]);
                    });
            return;
        }
        if (id == ID_RESET_WALLPAPER) {
            app.heartgram.HeartGramPrefs.prefs().edit()
                    .remove("drawer_wallpaper_height").remove("drawer_wallpaper_zoom")
                    .remove("drawer_wallpaper_x").remove("drawer_wallpaper_y").apply();
            // The preview and the real drawer listen to these preferences. Keep the four
            // slider views attached so resetting the crop doesn't restart the whole list.
            for (int sliderId : new int[]{ID_HEIGHT, ID_ZOOM, ID_X, ID_Y}) {
                UItem slider = listView.findItemByItemId(sliderId);
                if (slider != null && slider.view instanceof AvatarCornersSeekBar bar) {
                    bar.setValue(sliderId == ID_HEIGHT ? 160 : sliderId == ID_ZOOM ? 100 : 50);
                }
            }
            return;
        }
        if (id == ID_WALLPAPER) {
            var prefs = app.heartgram.HeartGramPrefs.prefs();
            boolean show = !prefs.getBoolean("drawer_wallpaper", true);
            prefs.edit().putBoolean("drawer_wallpaper", show).apply();
            toggleDrawerRows(position, view, show);
            return;
        }
        if (id == ID_DRAWER_ICONS) {
            ItemOptions options = app.exteraless.appearance.GlassMenuHelper.newChoiceMenu(this, view);
            int selected = DrawerIconSet.current();
            for (int i = 0; i < DrawerIconSet.COUNT; i++) {
                final int choice = i;
                options.addChecked(i == selected, DrawerIconSet.menuIcon(i), getString(DrawerIconSet.label(i)), () -> {
                    if (choice == DrawerIconSet.current()) return;
                    AppearanceConfig.drawerIconSet.setConfigInt(choice);
                    refreshDrawerIcons(choice);
                });
            }
            options.show();
            return;
        }
        if (id == ID_DRAWER) {
            AppearanceConfig.navigationDrawer.setConfigBool(!AppearanceConfig.navigationDrawer());
            // Шторка создаётся один раз при старте активити, поэтому её надо пересобрать,
            // иначе флаг применится только после перезапуска приложения.
            if (getParentActivity() instanceof LaunchActivity launchActivity) {
                launchActivity.syncDrawerContainerEnabled();
            }
            toggleDrawerRows(position, view, AppearanceConfig.navigationDrawer());
            if (getParentLayout() != null) {
                getParentLayout().rebuildFragments(0);
            }
            return;
        }
        if (id == ID_IMMERSIVE) {
            AppearanceConfig.immersiveDrawerAnimation.setConfigBool(!AppearanceConfig.immersiveDrawerAnimation());
            setChecked(item, view, AppearanceConfig.immersiveDrawerAnimation());
            return;
        }
        if (id == ID_HIDE_TAB_TITLES || id == ID_HIDE_CONTACTS_TAB
                || id == ID_HIDE_CALLS_TAB || id == ID_HIDE_PROFILE_TAB) {
            ConfigItem tab = mainTabConfig(id);
            tab.setConfigBool(!tab.Bool());
            setChecked(item, view, tab.Bool());
            if (getParentLayout() != null) getParentLayout().rebuildFragments(0);
            return;
        }
        if (id == ID_TELEGRAM_NEWS_TAB) {
            ConfigItem news = AppearanceConfig.showTelegramNewsTab;
            news.setConfigBool(!news.Bool());
            setChecked(item, view, news.Bool());
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.telegramNewsTabVisibleToggled);
            return;
        }
        if (id == ID_ALWAYS_DOWNLOADS) {
            ConfigItem downloads = NaConfig.INSTANCE.getAlwaysShowDownloadIcon();
            downloads.setConfigBool(!downloads.Bool());
            setChecked(item, view, downloads.Bool());
            getNotificationCenter().postNotificationName(NotificationCenter.onDownloadingFilesChanged);
            return;
        }
        if (id == ID_ADD_DIVIDER) {
            stableDividerIds.add(nextDividerId--);
            final ArrayList<Integer> layout = MainMenuLayout.getLayoutMutable();
            layout.add(MainMenuItem.DIVIDER.getId());
            MainMenuLayout.save(layout, MainMenuLayout.getHiddenItems());
            update();
            return;
        }

        // Разделитель из видимой секции: у него стабильный отрицательный id, надо найти,
        // какой по счёту разделитель в раскладке ему соответствует.
        if (id <= DIVIDER_ID_BASE) {
            final int index = stableDividerIds.indexOf(id);
            if (index < 0) {
                return;
            }
            final ArrayList<Integer> layout = MainMenuLayout.getLayoutMutable();
            int seen = 0;
            for (int i = 0; i < layout.size(); i++) {
                if (layout.get(i) == MainMenuItem.DIVIDER.getId()) {
                    if (seen == index) {
                        stableDividerIds.remove(index);
                        layout.remove(i);
                        MainMenuLayout.save(layout, MainMenuLayout.getHiddenItems());
                        update();
                        return;
                    }
                    seen++;
                }
            }
            return;
        }

        toggleMenuItem(id);
    }

    /** Перенос пункта между «видимыми» и «скрытыми». */
    private void toggleMenuItem(int id) {
        final ArrayList<Integer> layout = MainMenuLayout.getLayoutMutable();
        final ArrayList<Integer> hidden = MainMenuLayout.getHiddenItemsMutable();

        if (id == MainMenuItem.DIVIDER.getId()) {
            hidden.remove(Integer.valueOf(id));
            MainMenuLayout.save(layout, hidden);
            update();
            return;
        }

        // «Настройки» нельзя убрать, если их неоткуда больше открыть.
        if (id == MainMenuItem.SETTINGS.getId() && layout.contains(id) && !hasBottomTabs()) {
            BulletinFactory.of(this)
                    .createErrorBulletin(getString(R.string.OEMainMenuRemoveSettingsInfo))
                    .show();
            return;
        }

        if (layout.contains(Integer.valueOf(id))) {
            layout.remove(Integer.valueOf(id));
            if (!hidden.contains(Integer.valueOf(id))) {
                hidden.add(0, id);
            }
        } else if (hidden.contains(Integer.valueOf(id))) {
            hidden.remove(Integer.valueOf(id));
            layout.add(id);
        }
        MainMenuLayout.save(layout, hidden);
        update();
    }

    /**
     * Перетаскивание. Адаптер отдаёт номер секции и её строки в новом порядке
     *. Секция 0 — видимые пункты, 1 — скрытые.
     */
    private void onReordered(int section, ArrayList<UItem> reordered) {
        final ArrayList<Integer> ids = new ArrayList<>(reordered.size());
        for (UItem item : reordered) {
            ids.add(item.id <= DIVIDER_ID_BASE ? MainMenuItem.DIVIDER.getId() : item.id);
        }
        if (section == 0) {
            // Стабильные id разделителей раздаются заново по новому порядку.
            stableDividerIds.clear();
            for (UItem item : reordered) {
                if (item.id <= DIVIDER_ID_BASE) {
                    stableDividerIds.add(item.id);
                }
            }
            MainMenuLayout.save(ids, MainMenuLayout.getHiddenItems());
        } else {
            MainMenuLayout.save(MainMenuLayout.getLayout(), ids);
        }
        updateResetButtonVisibility(true);
        getNotificationCenter().postNotificationName(NotificationCenter.mainUserInfoChanged);
    }

    // ---- мелочи ----

    private void refreshDrawerIcons(int choice) {
        // Keep the popup anchor, preview and reorder sections attached during dismissal.
        if (listView != null && listView.adapter != null) {
            for (int i = 0; i < listView.adapter.getItemCount(); i++) {
                UItem item = listView.adapter.getItem(i);
                if (item == null) continue;
                if (item.id == ID_DRAWER_ICONS) {
                    item.textValue = getString(DrawerIconSet.label(choice));
                } else {
                    if (item.id <= 0 || MainMenuItem.getById(item.id) == null) continue;
                    MainMenuHelper.MenuItemInfo info = MainMenuHelper.describeItem(item.id);
                    if (info == null) continue;
                    int icon = DrawerIconSet.icon(item.id, info.iconRes());
                    if (icon == item.iconResId) continue;
                    item.iconResId = icon;
                }
                listView.adapter.notifyItemChanged(i, Boolean.TRUE);
            }
        }
        updateResetButtonVisibility(true);
    }

    private void update() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
        updateResetButtonVisibility(true);
        getNotificationCenter().postNotificationName(NotificationCenter.mainUserInfoChanged);
    }

    private void showChoice(View anchor, CharSequence[] choices, int selected,
                            Utilities.Callback<Integer> onSelected) {
        final ItemOptions popup = app.exteraless.appearance.GlassMenuHelper.newChoiceMenu(this, anchor);
        final int current = clamp(selected, choices.length);
        for (int i = 0; i < choices.length; i++) {
            final int choice = i;
            popup.addChecked(i == current, choices[i], () -> {
                if (choice != current) onSelected.run(choice);
            });
        }
        popup.show();
    }

    private static ConfigItem mainTabConfig(int id) {
        if (id == ID_HIDE_TAB_TITLES) {
            return NaConfig.INSTANCE.getMainTabsHideTitles();
        } else if (id == ID_HIDE_CONTACTS_TAB) {
            return NaConfig.INSTANCE.getMainTabsHideContacts();
        } else if (id == ID_HIDE_CALLS_TAB) {
            return NaConfig.INSTANCE.getMainTabsHideCallsSettings();
        }
        return NaConfig.INSTANCE.getMainTabsHideProfile();
    }

    private void setChecked(UItem item, View view, boolean checked) {
        item.setChecked(checked);
        if (view instanceof org.telegram.ui.Cells.TextCheckCell cell) {
            cell.setChecked(checked);
        }
    }

    private void setChoiceValue(UItem item, CharSequence label) {
        if (listView == null || android.text.TextUtils.equals(item.textValue, label)) return;
        int position = listView.findPositionByItemId(item.id);
        if (position < 0) return;
        listView.adapter.getItem(position).textValue = label;
        listView.adapter.notifyItemChanged(position, Boolean.TRUE);
    }

    /** These two switches insert/remove a single contiguous block immediately below the switch.
     * Refresh the adapter's reorder bounds but leave all unrelated holders and their animations alone. */
    private void toggleDrawerRows(int position, View view, boolean checked) {
        UniversalAdapter adapter = listView.adapter;
        int before = adapter.getItemCount();
        adapter.updateWithoutNotify();
        int delta = adapter.getItemCount() - before;
        if (delta > 0) adapter.notifyItemRangeInserted(position + 1, delta);
        if (delta < 0) adapter.notifyItemRangeRemoved(position + 1, -delta);
        setChecked(adapter.getItem(position), view, checked);
        if (view instanceof org.telegram.ui.Cells.TextCheckCell cell) cell.setDivider(checked);
    }

    private boolean hasBottomTabs() {
        // Со скрытой нижней панелью «Настройки» — единственный вход в настройки,
        // и прятать их нельзя.
        return MainTabsLayout.isBottomNavigationVisible();
    }

    private CharSequence[] tabletModes() {
        return new CharSequence[]{
                getString(R.string.OETabletModeAuto),
                getString(R.string.OETabletModeOn),
                getString(R.string.OETabletModeOff),
        };
    }

    /**
     * Порядок совпадает с константами {@code MainTabsLayout.BOTTOM_NAVIGATION_MODE_*}:
     * индекс выбранного пункта и есть режим.
     */
    private CharSequence[] bottomNavigationModes() {
        return new CharSequence[]{
                getString(R.string.OEBottomNavigationModeShow),
                getString(R.string.OEBottomNavigationModeHide),
                getString(R.string.OEBottomNavigationModeFloating),
        };
    }

    private CharSequence[] backAnimations() {
        if (android.os.Build.VERSION.SDK_INT < 34) {
            return new CharSequence[]{
                    getString(R.string.OEBackAnimationClassic),
                    getString(R.string.OEBackAnimationSpring),
                    getString(R.string.OEBackAnimationPredictive),
            };
        }
        return new CharSequence[]{
                getString(R.string.OEBackAnimationClassic),
                getString(R.string.OEBackAnimationSpring),
                getString(R.string.OEBackAnimationPredictive),
                getString(R.string.OEBackAnimationSlide),
        };
    }

    private static int clamp(int value, int size) {
        return value < 0 || value >= size ? 0 : value;
    }
}
