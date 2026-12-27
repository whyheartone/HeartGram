package app.heartgram.settings;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarLayout;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.ColorPicker;
import org.telegram.ui.Components.SectionsScrollView;
import org.telegram.ui.Components.SeekBarView;

import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import app.exteraless.appearance.GlassMenuHelper;
import app.heartgram.Haptics;
import app.heartgram.settings.MessagePalette.Bubble;

/** Local draft only. Neither dragging a slider nor comparing the samples changes an open chat. */
public final class MessageBackgroundActivity extends BaseFragment implements ActionBarLayout.SharedGlassBackTransition {
    private static final int WALLPAPER = 2;
    private static final int[] LABELS = { R.string.HGBubbleIncoming, R.string.HGBubbleOutgoing, R.string.HGBubbleWallpaper };

    private final MessagePalette original = ChatAppearance.get();
    private final Bubble[] bubbles = {original.incoming(), original.outgoing()};
    private boolean enabled = original.enabled(), allThemes = original.otherThemes();
    private int dim = original.wallpaperDim(), tint = original.wallpaperTint();
    private boolean blur = original.wallpaperBlur();
    private int tab, lastColorDirection;

    private SectionsScrollView scroll;
    private LinearLayout body;
    private MessageBackgroundPreview preview;
    private final TextView[] tabs = new TextView[LABELS.length];
    private final ArrayList<View> dragControls = new ArrayList<>();
    private TextCheckCell master, all;
    private TextView monetHint;

    public static MessageBackgroundActivity wallpaper() {
        MessageBackgroundActivity fragment = new MessageBackgroundActivity();
        fragment.tab = WALLPAPER;
        return fragment;
    }

    private MessagePalette draft() {
        return new MessagePalette(enabled, allThemes, bubbles[0], bubbles[1], dim, tint, blur);
    }

    @Override protected boolean useSimpleActionBar() { return true; }
    @Override public boolean isSupportEdgeToEdge() { return true; }
    @Override protected SectionsScrollView getScrollViewForSimpleGlass() { return scroll; }

    @Override protected void onViewCreated(View view) {
        super.onViewCreated(view);
        // Shared glass normally draws the list under the toolbar. Here the preview is pinned.
        scroll.setClipToPadding(true);
    }

    @Override public View createView(Context context) {
        setHasOwnBackground(true);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(getString(R.string.HGMessageBackgrounds));
        simpleActionBar.createMenu().addItem(1, R.drawable.ic_ab_done).setContentDescription(getString(R.string.Done));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) {
                if (id == 1) save();
                else if (id == -1 && onBackPressed(true)) finishFragment();
            }
        });

        body = column(context);
        scroll = new SectionsScrollView(context, body, getResourceProvider()) {
            @Override public void capture(Canvas canvas, RectF position) {
                if (position.bottom <= getPaddingTop()) return;
                int save = canvas.save();
                canvas.clipRect(0, getPaddingTop(), getWidth(), getHeight());
                super.capture(canvas, position);
                canvas.restoreToCount(save);
            }
        };
        body.setPadding(dp(12), dp(6), dp(12), dp(20));
        scroll.setDrawBackground(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(true);
        scroll.addView(body);

        LinearLayout panel = column(context);
        panel.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundGray));
        panel.setPadding(dp(12), dp(4), dp(12), dp(6));
        preview = new MessageBackgroundPreview(context, getResourceProvider(), original, currentAccount);
        panel.addView(preview, MATCH_PARENT, dp(120));
        LinearLayout strip = new LinearLayout(context);
        strip.setBaselineAligned(false);
        strip.setPadding(dp(3), dp(3), dp(3), dp(3));
        strip.setBackground(Theme.createRoundRectDrawable(dp(22), getThemedColor(Theme.key_windowBackgroundWhite)));
        LinearLayout.LayoutParams stripParams = new LinearLayout.LayoutParams(MATCH_PARENT, dp(46));
        stripParams.topMargin = dp(8);
        panel.addView(strip, stripParams);
        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            TextView label = tabs[i] = text(LABELS[i], 14, Theme.key_windowBackgroundWhiteBlackText);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setOnClickListener(v -> {
                if (tab == index) return;
                Haptics.tap(v, Haptics.Action.TAB);
                tab = index;
                rebuild();
            });
            strip.addView(label, new LinearLayout.LayoutParams(0, MATCH_PARENT, i == WALLPAPER ? 0.82f : 1f));
        }

        // Let simple glass own the safe insets. Moving the viewport preserves the ScrollView's
        // actual scroll range and prevents controls from receiving touches through the sample.
        FrameLayout viewport = new FrameLayout(context);
        viewport.addView(scroll, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        FrameLayout root = new FrameLayout(context) {
            private final Rect visibleControls = new Rect();
            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                // Also clip stretching overscroll, which can run outside the ScrollView's own canvas.
                int top = Math.max(0, scroll.getTop() + scroll.getPaddingTop());
                visibleControls.set(0, top, viewport.getWidth(), Math.max(top, viewport.getHeight()));
                viewport.setClipBounds(visibleControls);
            }

            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int w = MeasureSpec.getSize(widthSpec), h = MeasureSpec.getSize(heightSpec);
                int top = scroll.getPaddingTop() + ((LayoutParams) scroll.getLayoutParams()).topMargin;
                boolean side = w >= dp(560) && w > h && h >= top + dp(218);
                int panelWidth = side ? Math.max(dp(262), w * 43 / 100) : w;
                boolean compact = !side && h - top < dp(360);
                preview.setVisibility(compact ? GONE : VISIBLE);
                LayoutParams header = (LayoutParams) panel.getLayoutParams();
                header.topMargin = top;
                header.width = panelWidth;
                panel.measure(MeasureSpec.makeMeasureSpec(panelWidth, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(Math.max(0, h - top), MeasureSpec.AT_MOST));
                LayoutParams content = (LayoutParams) viewport.getLayoutParams();
                content.topMargin = side ? 0 : panel.getMeasuredHeight();
                content.leftMargin = side ? panelWidth : 0;
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        root.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundGray));
        root.addView(viewport, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        root.addView(panel, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        rebuild();
        return fragmentView = root;
    }

    private void save() {
        MessagePalette value = draft();
        if (!value.equals(original)) {
            ChatAppearance.save(value);
            int in = bubbles[0].color() == original.incoming().color() ? 0 : bubbles[0].color();
            int out = bubbles[1].color() == original.outgoing().color() ? 0 : bubbles[1].color();
            if (in != 0 || out != 0) {
                if (lastColorDirection == 1) ChatColorOptions.remember(out, in);
                else ChatColorOptions.remember(in, out);
            }
        }
        finishFragment();
    }

    @Override public boolean onBackPressed(boolean invoked) {
        if (!super.onBackPressed(invoked)) return false;
        if (draft().equals(original)) return true;
        if (invoked && getParentActivity() != null) {
            showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                    .setTitle(getString(R.string.HGBubbleSave))
                    .setPositiveButton(getString(R.string.Save), (dialog, which) -> save())
                    .setNegativeButton(getString(R.string.HGBubbleDiscard), (dialog, which) -> finishFragment())
                    .setNeutralButton(getString(R.string.Cancel), null).create());
        }
        return false;
    }

    @Override public boolean isSwipeBackEnabled(MotionEvent event) {
        if (!draft().equals(original)) return false;
        if (event != null) {
            Rect bounds = new Rect();
            for (View control : dragControls) {
                if (control.getGlobalVisibleRect(bounds) && bounds.contains((int) event.getRawX(), (int) event.getRawY())) {
                    return false;
                }
            }
        }
        return super.isSwipeBackEnabled(event);
    }

    private void rebuild() {
        if (body.getChildCount() != 0) AndroidUtilities.hideKeyboard(body);
        body.removeAllViews();
        dragControls.clear();
        scroll.scrollTo(0, 0);
        for (int i = 0; i < tabs.length; i++) {
            boolean active = i == tab;
            tabs[i].setSelected(active);
            tabs[i].setTypeface(active ? AndroidUtilities.bold() : AndroidUtilities.regular());
            int accent = getThemedColor(Theme.key_windowBackgroundWhiteBlueText4);
            tabs[i].setBackground(active ? Theme.createRoundRectDrawable(dp(20),
                    androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 38)) : null);
            tabs[i].setTextColor(active ? accent : getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        }
        if (tab == WALLPAPER) buildWallpaper();
        else buildBubbles();
        refresh();
    }

    private void refresh() {
        if (tab != WALLPAPER) {
            if (master.isChecked() != enabled) master.setChecked(enabled);
            if (all.isChecked() != allThemes) all.setChecked(allThemes);
            monetHint.setVisibility(enabled && !allThemes && !Theme.isCurrentThemeMonet() ? View.VISIBLE : View.GONE);
        }
        preview.update(draft());
    }

    private void enableBubbles() {
        if (!enabled && !Theme.isCurrentThemeMonet()) allThemes = true;
        enabled = true;
    }

    private void change(int direction, Bubble value) {
        if (value.equals(bubbles[direction])) return;
        if (value.color() != bubbles[direction].color()) lastColorDirection = direction;
        bubbles[direction] = value;
        enableBubbles();
        refresh();
    }

    private void buildBubbles() {
        final int direction = tab;
        LinearLayout switches = card();
        master = check(switches, R.string.HGBubbleUse, enabled, true, checked -> {
            if (checked) enableBubbles();
            else enabled = false;
        });
        all = check(switches, R.string.HGBubbleAllThemes, allThemes, false, checked -> allThemes = checked);
        monetHint = hint(R.string.HGBubbleMonetOnly);
        if (Theme.isCompactMode(getResourceProvider())) hint(R.string.HGBubbleCompact);

        Bubble initial = bubbles[direction];
        LinearLayout sliders = card();
        slider(sliders, R.string.HGBubbleOpacity, initial.opacity(), 20, 100,
                value -> change(direction, bubbles[direction].withOpacity(value)));
        slider(sliders, R.string.HGBubbleDim, -initial.dim(), -100, 100,
                value -> change(direction, bubbles[direction].withBrightness(value)));

        String[] inks = {getString(R.string.HGColorAuto), getString(R.string.HGBubbleTheme),
                getString(R.string.HGColorLight), getString(R.string.HGColorDark)};
        TextView ink = valueRow(sliders, R.string.HGColorText);
        ink.setText(inks[initial.text()]);
        View foreground = (View) ink.getParent();
        foreground.setOnClickListener(v -> GlassMenuHelper.showChoices(this, v, getBaseSimpleGlass().menuFactory,
                inks, bubbles[direction].text(), index -> {
                    ink.setText(inks[index]);
                    change(direction, bubbles[direction].withText(index));
                }));

        LinearLayout colors = card();
        int themeColor = getThemedColor(direction == 1 ? Theme.key_chat_outBubble : Theme.key_chat_inBubble);
        TextView useTheme = valueRow(colors, R.string.HGBubbleColor);
        useTheme.setText(getString(R.string.HGBubbleTheme));
        TextView hex = text(R.string.HGColorCustom, 15, Theme.key_windowBackgroundWhiteBlueText4);
        hex.setText(ChatColorOptions.hex(initial.color() == 0 ? themeColor : initial.color()));
        hex.setTextDirection(View.TEXT_DIRECTION_LTR);

        ColorPicker[] custom = new ColorPicker[1];
        ChatColorOptions swatches = new ChatColorOptions(body.getContext(), getResourceProvider(), color -> {
            hex.setText(ChatColorOptions.hex(color));
            if (custom[0] != null) {
                custom[0].hideKeyboard();
                custom[0].setColor(color, 0);
            }
            change(direction, bubbles[direction].withColor(color));
        });
        swatches.setSelectedColor(initial.color());
        colors.addView(swatches, MATCH_PARENT, WRAP_CONTENT);
        ((View) useTheme.getParent()).setOnClickListener(v -> {
            Haptics.tap(v, Haptics.Action.PICKER);
            if (custom[0] != null) {
                custom[0].hideKeyboard();
                custom[0].setColor(themeColor, 0);
            }
            hex.setText(ChatColorOptions.hex(themeColor));
            swatches.setSelectedColor(0);
            change(direction, bubbles[direction].withColor(0));
        });
        LinearLayout button = row(colors);
        button.setMinimumHeight(dp(48));
        button.addView(text(R.string.HGColorCustom, 16, Theme.key_windowBackgroundWhiteBlackText),
                new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        button.addView(hex);
        button.setOnClickListener(v -> {
            Haptics.tap(v, Haptics.Action.PICKER);
            if (custom[0] == null) {
                custom[0] = new ColorPicker(body.getContext(), false, (color, index, applyNow) -> {
                    if (index != 0) return;
                    int rgb = color | 0xff000000;
                    hex.setText(ChatColorOptions.hex(rgb));
                    swatches.setSelectedColor(rgb);
                    change(direction, bubbles[direction].withColor(rgb));
                });
                int rgb = bubbles[direction].color();
                custom[0].setColor(rgb == 0 ? themeColor : rgb, 0);
                custom[0].setType(-1, true, 1, 1, false, 0, false);
                colors.addView(custom[0], MATCH_PARENT, dp(298));
                dragControls.add(custom[0]);
            } else if (custom[0].getVisibility() == View.VISIBLE) {
                custom[0].hideKeyboard();
                custom[0].setVisibility(View.GONE);
                return;
            } else {
                custom[0].setVisibility(View.VISIBLE);
            }
            colors.post(() -> {
                if (colors.getParent() == body) scroll.smoothScrollTo(0, colors.getTop() + button.getTop());
            });
        });
        hint(R.string.HGBubbleHint);
        reset(R.string.HGBubbleReset, () -> {
            enabled = allThemes = false;
            bubbles[0] = bubbles[1] = MessagePalette.DEFAULT_BUBBLE;
        });
    }

    private TextView valueRow(LinearLayout parent, int label) {
        LinearLayout row = row(parent);
        row.setMinimumHeight(dp(48));
        row.addView(text(label, 16, Theme.key_windowBackgroundWhiteBlackText),
                new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView value = text(label, 15, Theme.key_windowBackgroundWhiteBlueText4);
        value.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        value.setPaddingRelative(dp(8), 0, 0, 0);
        row.addView(value);
        return value;
    }

    private void buildWallpaper() {
        LinearLayout effects = card();
        slider(effects, R.string.HGWallpaperDim, dim, 0, 100, value -> dim = value);
        slider(effects, R.string.HGWallpaperTint, tint, 0, 40, value -> tint = value);
        TextCheckCell photo = check(effects, R.string.HGWallpaperBlur, blur, false, value -> blur = value);
        if (!blur && !WallpaperPhoto.canBlur(Theme.getCachedWallpaperNonBlocking())) {
            photo.setEnabled(false);
            photo.setAlpha(0.55f);
        }
        hint(R.string.HGWallpaperHint);
        if (Theme.isCompactMode(getResourceProvider())) hint(R.string.HGBubbleCompact);
        reset(R.string.HGWallpaperReset, () -> {
            dim = tint = 0;
            blur = false;
        });
    }

    private TextCheckCell check(LinearLayout parent, int label, boolean value, boolean divider, Consumer<Boolean> change) {
        TextCheckCell cell = new TextCheckCell(body.getContext(), 16, false, getResourceProvider());
        cell.setTextAndCheck(getString(label), value, divider);
        cell.setOnClickListener(v -> {
            cell.setChecked(!cell.isChecked());
            Haptics.toggle(cell, cell.isChecked());
            change.accept(cell.isChecked());
            refresh();
        });
        parent.addView(cell, MATCH_PARENT, WRAP_CONTENT);
        return cell;
    }

    private void slider(LinearLayout parent, int label, int current, int min, int max, IntConsumer change) {
        LinearLayout title = row(parent);
        title.setPadding(dp(16), dp(14), dp(16), 0);
        title.addView(text(label, 16, Theme.key_windowBackgroundWhiteBlackText),
                new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView amount = text(label, 15, Theme.key_windowBackgroundWhiteBlueText4);
        amount.setTextDirection(View.TEXT_DIRECTION_LTR);
        amount.setText((min < 0 && current > 0 ? "+" : "") + current + "%");
        amount.setPadding(dp(10), 0, 0, 0);
        title.addView(amount);

        SeekBarView slider = new SeekBarView(parent.getContext(), false, getResourceProvider());
        slider.setReportChanges(true);
        slider.setProgress((float) (current - min) / (max - min));
        slider.setDelegate(new SeekBarView.SeekBarViewDelegate() {
            int last = current;
            @Override public int getStepsCount() { return (max - min) / 5 + 1; }
            @Override public CharSequence getContentDescription() {
                return getString(label) + " " + amount.getText();
            }
            @Override public void onSeekBarDrag(boolean stop, float progress) {
                int value = min + 5 * Math.round(Math.max(0, Math.min(1, progress)) * (max - min) / 5);
                if (stop) slider.setProgress((float) (value - min) / (max - min));
                if (last == value) return;
                last = value;
                amount.setText((min < 0 && value > 0 ? "+" : "") + value + "%");
                change.accept(value);
                if (tab == WALLPAPER) refresh();
            }
        });
        parent.addView(slider, MATCH_PARENT, dp(48));
        dragControls.add(slider);
    }

    private void reset(int label, Runnable action) {
        TextView button = text(label, 16, Theme.key_text_RedRegular);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(12), dp(14), dp(12), dp(14));
        button.setOnClickListener(v -> {
            action.run();
            rebuild();
        });
        card().addView(button, MATCH_PARENT, WRAP_CONTENT);
    }

    private TextView hint(int label) {
        TextView text = text(label, 14, Theme.key_windowBackgroundWhiteGrayText);
        text.setPadding(dp(12), dp(8), dp(12), dp(4));
        body.addView(text, MATCH_PARENT, WRAP_CONTENT);
        return text;
    }

    private TextView text(int res, int size, int key) {
        TextView text = new TextView(body.getContext());
        text.setTypeface(AndroidUtilities.regular());
        text.setIncludeFontPadding(false);
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        text.setTextColor(getThemedColor(key));
        text.setText(getString(res));
        return text;
    }

    private LinearLayout card() {
        LinearLayout card = column(body.getContext());
        card.setBackground(Theme.createRoundRectDrawable(dp(app.exteraless.appearance.AppearanceConfig.sectionRadius()),
                getThemedColor(Theme.key_windowBackgroundWhite)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        if (body.getChildCount() != 0) lp.topMargin = dp(10);
        body.addView(card, lp);
        return card;
    }

    private static LinearLayout column(Context context) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private static LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(parent.getContext());
        row.setBaselineAligned(false);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        parent.addView(row, MATCH_PARENT, WRAP_CONTENT);
        return row;
    }
}
