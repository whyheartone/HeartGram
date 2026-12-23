package app.exteraless.settings;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;


import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.RecyclerListView;

import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;

/**
 * Корневой экран раздела exteraless.
 * Структура повторяет настройки exteraGram: About-шапка + категории с иконками.
 * Открывается из главных настроек (SettingsActivity, id 102).
 */
public class OpenExteraSettingsActivity extends BaseNekoSettingsActivity {

    private static final int MENU_CLOUD = 1;
    private static final int MENU_SEARCH = 2;

    private static final int TYPE_ABOUT = 100;

    private int aboutRow;

    private int categoriesHeaderRow;
    private int generalRow;
    private int appearanceRow;
    private int chatsRow;
    private int pluginsRow;
    private int otherRow;
    private int privacyHeaderRow;
    private int ayuRow;
    private int privacyDividerRow;
    private int categoriesDividerRow;

    private int linksHeaderRow;
    private int channelRow;
    private int sourceRow;
    private int linksDividerRow;

    private int designHeaderRow;
    private int designerRow;
    private int designStudioRow;
    private int designDividerRow;

    @Override
    protected void updateRows() {
        super.updateRows();

        aboutRow = addRow("about");

        privacyHeaderRow = privacyDividerRow = -1;

        categoriesHeaderRow = addRow("categoriesHeader");
        ayuRow = addRow("ayu");
        generalRow = addRow("general");
        appearanceRow = addRow("appearance");
        chatsRow = addRow("chats");
        pluginsRow = addRow("plugins");
        otherRow = addRow("other");
        categoriesDividerRow = addRow();

        linksHeaderRow = addRow("linksHeader");
        channelRow = addRow("channel");
        sourceRow = addRow("source");
        linksDividerRow = addRow();

        designHeaderRow = addRow("designHeader");
        designerRow = addRow("designer");
        designStudioRow = addRow("designStudio");
        designDividerRow = addRow();
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    protected int getSimpleGlassContentTopPadding() {
        // The centered 72dp logo already has 40dp of headroom inside the hero.
        // Keep the system/cutout inset, without reserving the toolbar row a second time.
        return 0;
    }

    @Override
    protected void onViewCreated(View view) {
        super.onViewCreated(view);
        // BaseFragment has now attached the glass toolbar and its fade drawable.
        setHeroHeaderAlpha(0f);
    }

    private void setHeroHeaderAlpha(float alpha) {
        simpleActionBar.getTitleTextView().setAlpha(alpha);
        // Keep the side buttons active. The exposed logo still handles taps and long presses.
        simpleActionBar.setForceSkipTouches(alpha < 1f);
        android.graphics.drawable.Drawable fade = simpleActionBar.getBackground();
        int opacity = Math.round(255 * alpha);
        if (fade != null && fade.getAlpha() != opacity) {
            fade.setAlpha(opacity);
            simpleActionBar.invalidate();
        }
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);
        getMessagesController().getContentSettings(null);
        // Let the fragment install the same back/search pills and system insets as the other glass screens.
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(getActionBarTitle());
        simpleActionBar.getTitleTextView().setAlpha(0f);
        simpleActionBar.createMenu().addItem(MENU_SEARCH, R.drawable.outline_header_search, getResourceProvider())
                .setContentDescription(getString(R.string.Search));
        simpleActionBar.setActionBarMenuOnItemClick(new org.telegram.ui.ActionBar.ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_CLOUD) {
                    presentFragment(new OpenExteraCloudActivity());
                } else if (id == MENU_SEARCH) {
                    showSettingsSearchDialog();
                }
            }
        });
        listView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                View hero = layoutManager.findViewByPosition(aboutRow);
                float alpha = hero == null ? 1f : Math.max(0f, Math.min(1f,
                        (simpleActionBar.getBottom() - (recyclerView.getTop() + hero.getBottom()))
                        / (float) org.telegram.messenger.AndroidUtilities.dp(18)));
                setHeroHeaderAlpha(alpha);
            }
        });
        return view;
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.OpenExtera);
    }

    @Override
    public int getSearchGuid() {
        return 24000;
    }

    @Override
    public int getSearchIcon() {
        return R.drawable.msg_settings_old;
    }

    @Override
    public String getSearchPrefix() {
        return "OpenExtera";
    }

    @Override
    protected String getKey() {
        return "exteraless";
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    @Override
    public void scrollToRow(String key, Runnable unknown) {
        if (key.equals("updater:channel") || key.equals("updater:banner")) {
            showDialog(new app.exteraless.updater.UpdaterSheet(this, key));
            return;
        }
        super.scrollToRow(key, unknown);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == generalRow) {
            presentFragment(new OpenExteraGeneralActivity());
        } else if (position == appearanceRow) {
            presentFragment(new OpenExteraAppearanceActivity());
        } else if (position == chatsRow) {
            presentFragment(new OpenExteraChatsActivity());
        } else if (position == pluginsRow) {
            presentFragment(new app.exteraless.plugins.ui.PluginsActivity());
        } else if (position == otherRow) {
            presentFragment(new OpenExteraOtherActivity());
        } else if (position == ayuRow) {
            presentFragment(new OpenExteraAyuMomentsActivity());
        } else if (position == channelRow) {
            getMessagesController().openByUserName("heartgramclient", this, 1);
        } else if (position == sourceRow) {
            org.telegram.messenger.browser.Browser.openUrl(getParentActivity(),
                    "https://github.com/whyheartone/HeartGram");
        } else if (position == designerRow) {
            org.telegram.messenger.browser.Browser.openUrl(getParentActivity(), "https://github.com/exteraless/exteraless");
        } else if (position == designStudioRow) {
            org.telegram.messenger.browser.Browser.openUrl(getParentActivity(), "https://github.com/risin42/NagramX");
        }
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            if (viewType == TYPE_SETTINGS) {
                // Both text columns occupy the same vertical band. Cap the end column against
                // the measured row, not the physical display (split screen and large text).
                TextSettingsCell cell = new TextSettingsCell(mContext, getResourceProvider()) {
                    @Override
                    protected void onMeasure(int widthSpec, int heightSpec) {
                        int available = MeasureSpec.getSize(widthSpec) - org.telegram.messenger.AndroidUtilities.dp(74);
                        getValueTextView().setMaxWidth(Math.max(1, available * 3 / 5));
                        super.onMeasure(widthSpec, heightSpec);
                    }
                };
                cell.setBetterLayout(true);
                cell.getTextView().setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
                cell.getValueTextView().setTextSize(cell.getTextView().getTextSize());
                cell.setLayoutParams(new RecyclerView.LayoutParams(
                        RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
                return new RecyclerListView.Holder(cell);
            }
            if (viewType == TYPE_ABOUT) {
                AboutHeaderCell view = new AboutHeaderCell(mContext);
                view.setOnLogoClickListener(v -> showDialog(new app.exteraless.updater.UpdaterSheet(OpenExteraSettingsActivity.this)));
                // У экстеры шапка лежит на фоне окна, а не в карточке-секции.
                view.setTag(RecyclerListView.TAG_NOT_SECTION);
                view.setLayoutParams(new RecyclerView.LayoutParams(
                        RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
                return new RecyclerListView.Holder(view);
            }
            return super.onCreateViewHolder(parent, viewType);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, boolean partial) {
            switch (holder.getItemViewType()) {
                case TYPE_HEADER: {
                    HeaderCell cell = (HeaderCell) holder.itemView;
                    if (position == designHeaderRow) {
                        cell.setText(getString(R.string.OpenExteraDesignSection));
                    } else if (position == privacyHeaderRow) {
                        cell.setText(app.heartgram.HeartGramLabels.privacy());
                    } else if (position == categoriesHeaderRow) {
                        cell.setText(getString(R.string.OpenExteraCategories));
                    } else if (position == linksHeaderRow) {
                        cell.setText(getString(R.string.OpenExteraLinks));
                    }
                    var label = cell.getTextView();
                    if (label != null) {
                        label.setText(org.telegram.ui.Components.ReferenceHeaderMetrics.plain(label.getText(), label.getPaint(), 0, 0));
                    }
                    break;
                }
                case TYPE_TEXT: {
                    TextCell cell = (TextCell) holder.itemView;
                    if (position == generalRow) {
                        cell.setTextAndIcon(getString(R.string.OpenExteraGeneral), R.drawable.msg_media, true);
                    } else if (position == appearanceRow) {
                        cell.setTextAndIcon(getString(R.string.OpenExteraAppearance), R.drawable.msg_theme, true);
                    } else if (position == chatsRow) {
                        cell.setTextAndIcon(getString(R.string.OpenExteraChats), R.drawable.msg_discussion, true);
                    } else if (position == pluginsRow) {
                        cell.setTextAndIcon(getString(R.string.OpenExteraPlugins), R.drawable.msg_plugins, true);
                    } else if (position == ayuRow) {
                        cell.setTextAndIcon("AyuMoments", R.drawable.ayu_ghost, true);
                        cell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText);
                    } else if (position == otherRow) {
                        cell.setTextAndIcon(getString(R.string.OpenExteraOther), R.drawable.msg_fave, false);
                    }
                    // ВАЖНО: только после setTextAndIcon* — они сбрасывают imageLeft в 16dp.
                    // Метрики сняты с 12.9.0 (420 dpi): иконка 88px от края экрана, текст 219px,
                    // то есть 21dp и 71dp вместо дефолтных 16dp и 58dp.
                    cell.setImageLeft(21);
                    cell.setOffsetFromImage(71);
                    break;
                }
                case TYPE_SETTINGS: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    final boolean channel = position == channelRow;
                    final int title = channel ? R.string.ProfileChannel : position == sourceRow ? R.string.OpenExteraSource
                            : position == designerRow ? R.string.OpenExteraDesigner : R.string.OpenExteraDesignStudio;
                    cell.setTextAndValue(getString(title), channel ? "@heartgramclient" : "GitHub",
                            false, channel || position == designerRow, true);
                    cell.setIcon(channel ? R.drawable.msg_channel : R.drawable.msg_language);
                    break;
                }
                case TYPE_INFO_PRIVACY: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == designDividerRow) {
                        cell.setText(null);
                        cell.setBackground(Theme.getThemedDrawable(mContext,
                                R.drawable.greydivider_bottom, Theme.key_windowBackgroundGrayShadow));
                    }
                    break;
                }
            }
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() == TYPE_TEXT || holder.getItemViewType() == TYPE_SETTINGS;
        }

        @Override
        public int getItemViewType(int position) {
            if (position == aboutRow) {
                return TYPE_ABOUT;
            } else if (position == categoriesHeaderRow || position == privacyHeaderRow || position == linksHeaderRow
                    || position == designHeaderRow) {
                return TYPE_HEADER;
            } else if (position == categoriesDividerRow || position == privacyDividerRow || position == linksDividerRow) {
                // Промежуток между секциями — тень фиксированной высоты. TextInfoPrivacyCell
                // здесь держал высоту под подпись, которой нет, и оставлял пустое поле.
                return TYPE_SHADOW;
            } else if (position == designDividerRow) {
                return TYPE_INFO_PRIVACY;
            }
            if (position == channelRow || position == sourceRow || position == designerRow || position == designStudioRow) {
                return TYPE_SETTINGS;
            }
            return TYPE_TEXT;
        }
    }
}
