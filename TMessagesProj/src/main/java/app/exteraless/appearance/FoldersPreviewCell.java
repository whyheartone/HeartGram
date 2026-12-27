package app.exteraless.appearance;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.view.Gravity;
import android.text.TextUtils;
import android.util.TypedValue;
import android.widget.TextView;
import java.util.function.IntConsumer;
import org.telegram.messenger.AndroidUtilities;
import app.heartgram.HeartGramPrefs;
import android.widget.FrameLayout;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.FilterTabsView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.source.GlassSourceColor;

import tw.nekomimi.nekogram.NekoConfig;
import xyz.nextalone.nagram.NaConfig;

/**
 * Live preview of chat folders. It deliberately reuses the same {@link FilterTabsView}
 * as the chat list, so changes to the real component's shape, spacing and drawing are
 * reflected here without maintaining a second approximation.
 */
@SuppressLint("ViewConstructor")
public class FoldersPreviewCell extends FrameLayout {

    public static final int TAB_ALL = 0;
    public static final int TAB_GROUPS = 1;
    public static final int TAB_BOTS = 2;
    public static final int TAB_CHANNELS = 3;

    private final Theme.ResourcesProvider resourcesProvider;
    private final FilterTabsView tabsView;
    private final GlassSourceColor backgroundSource;
    private final BlurredBackgroundDrawable glass;
    private final TextView title;
    private final IntConsumer pageChanged;
    private int renderedStyle = -1;
    private int selected = TAB_ALL;

    private int renderedTitleType = Integer.MIN_VALUE;

    public FoldersPreviewCell(Context context) {
        this(context, null);
    }

    public FoldersPreviewCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        this(context, resourcesProvider, null);
    }

    /** The optional listener switches a local list of sample rows, never a real chat page. */
    public FoldersPreviewCell(Context context, Theme.ResourcesProvider resourcesProvider, IntConsumer pageChanged) {
        super(context);
        this.pageChanged = pageChanged;
        this.resourcesProvider = resourcesProvider;
        setWillNotDraw(false);
        setClipChildren(false);

        title = new TextView(context);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setIncludeFontPadding(false);
        addView(title, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 36, Gravity.TOP, 16, 8, 16, 0));

        tabsView = new FilterTabsView(context, resourcesProvider) {
            // The real implementation reloads the account's own filters here.
            @Override public void toggleAllTabs(boolean show) {}
        };
        tabsView.setDelegate(new FilterTabsView.FilterTabsViewDelegate() {
            @Override
            public void onPageSelected(FilterTabsView.Tab tab, boolean forward) {
            }

            @Override
            public void onTabSelected(FilterTabsView.Tab tab, boolean forward, boolean animated) {
                selected = tab.id;
                updateTitle();
                if (pageChanged != null) pageChanged.accept(selected);
            }

            @Override
            public void onPageScrolled(float progress) {
            }

            @Override
            public void onSamePageSelected() {
            }

            @Override
            public int getTabCounter(int tabId) {
                if (NaConfig.INSTANCE.getIgnoreUnreadCount().Int() == NekoConfig.DIALOG_FILTER_EXCLUDE_ALL) {
                    return 0;
                }
                return switch (tabId) {
                    case TAB_ALL -> 15;
                    case TAB_GROUPS -> 3;
                    case TAB_CHANNELS -> 12;
                    default -> 0;
                };
            }

            @Override
            public boolean didSelectTab(FilterTabsView.TabView tabView, boolean selected) {
                return false;
            }

            @Override
            public boolean isTabMenuVisible() {
                return false;
            }

            @Override
            public void onDeletePressed(int id) {
            }

            @Override
            public void onPageReorder(int fromId, int toId) {
            }

            @Override
            public boolean canPerformActions() {
                return true;
            }
        });
        tabsView.setHorizontalScrollingEnabled(true);

        // Match the component setup in DialogsActivity. Only the obsolete preview
        // frame is omitted: the cell itself remains transparent and blends into its row.
        backgroundSource = new GlassSourceColor();
        backgroundSource.setColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider));
        glass = new BlurredBackgroundDrawableViewFactory(backgroundSource)
                .create(tabsView, BlurredBackgroundProviderImpl.topPanelTabs(resourcesProvider));
        glass.setRadius(dp(18));
        glass.setPadding(dp(6.666f));
        tabsView.setPadding(0, dp(7), 0, dp(7));
        addView(tabsView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 50, Gravity.TOP));
        refresh();
    }

    public void refresh() {
        int style = HeartGramPrefs.folderStyle();
        if (style != renderedStyle) {
            renderedStyle = style;
            tabsView.setBlurredBackground(style == 0 ? glass : null);
            if (style != 0) tabsView.setBackground(null);
        }
        boolean header = pageChanged != null || AppearanceConfig.folderNameAsTitle();
        title.setVisibility(header ? VISIBLE : GONE);
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        LayoutParams params = (LayoutParams) tabsView.getLayoutParams();
        params.height = dp(style == 2 ? Math.max(50, HeartGramPrefs.folderPillHeight() + 14) : 50);
        params.topMargin = dp(header ? 42 : 10);
        params.leftMargin = params.rightMargin = dp(style == 0 ? 8 : 2);
        tabsView.setLayoutParams(params);
        if (renderedTitleType != NekoConfig.tabsTitleType.Int()
                || tabsView.showAllChatsTab == NekoConfig.hideAllTab.Bool()) {
            rebuildTabs(false);
        } else {
            tabsView.checkTabsCounter();
            updateTitle();
        }
        invalidate();
    }

    private void updateTitle() {
        int label = switch (selected) {
            case TAB_GROUPS -> R.string.FilterGroups;
            case TAB_BOTS -> R.string.FilterBots;
            case TAB_CHANNELS -> R.string.FilterChannels;
            default -> 0;
        };
        title.setText(AppearanceConfig.folderNameAsTitle() && label != 0
                ? LocaleController.getString(label) : "HeartGram");
    }

    private void rebuildTabs(boolean animated) {
        renderedTitleType = NekoConfig.tabsTitleType.Int();
        tabsView.showAllChatsTab = !NekoConfig.hideAllTab.Bool();
        // Keep the selected folder across style changes and counter updates.
        if (selected == TAB_ALL && !tabsView.showAllChatsTab) tabsView.resetTabId();
        tabsView.removeTabs();

        if (tabsView.showAllChatsTab) {
            tabsView.addTab(TAB_ALL, TAB_ALL, LocaleController.getString(R.string.FilterAllChats),
                    "\uD83D\uDCAC", null, false, true, false);
        }
        tabsView.addTab(TAB_GROUPS, TAB_GROUPS, LocaleController.getString(R.string.FilterGroups),
                "\uD83D\uDC65", null, false, false, false);
        tabsView.addTab(TAB_BOTS, TAB_BOTS, LocaleController.getString(R.string.FilterBots),
                "\uD83E\uDD16", null, false, false, false);
        tabsView.addTab(TAB_CHANNELS, TAB_CHANNELS, LocaleController.getString(R.string.FilterChannels),
                "\uD83D\uDCE2", null, false, false, false);
        tabsView.finishAddingTabs(animated);
        tabsView.requestLayout();
    }

    public void updateAllChatsTabName(boolean animate) {
        rebuildTabs(animate);
    }

    public void updateTabTitle(boolean animate) {
        if (renderedTitleType != NekoConfig.tabsTitleType.Int()) {
            rebuildTabs(animate);
        }
    }

    public void updateTabIcons(boolean animate) {
        if (renderedTitleType != NekoConfig.tabsTitleType.Int()) {
            rebuildTabs(animate);
        }
    }

    public void updateTabCounter(boolean animate) {
        tabsView.checkTabsCounter();
    }

    @Override
    public void invalidate() {
        super.invalidate();
        if (backgroundSource != null) {
            backgroundSource.setColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider));
        }
        if (tabsView != null) {
            tabsView.updateColors();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (pageChanged != null) return;
        canvas.drawLine(LocaleController.isRTL ? 0 : dp(21), getMeasuredHeight() - 1,
                getMeasuredWidth() - (LocaleController.isRTL ? dp(21) : 0), getMeasuredHeight() - 1,
                Theme.dividerPaint);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        LayoutParams params = (LayoutParams) tabsView.getLayoutParams();
        int height = params.topMargin + params.height + dp(pageChanged == null ? 10 : 2);
        super.onMeasure(
                MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }
}
