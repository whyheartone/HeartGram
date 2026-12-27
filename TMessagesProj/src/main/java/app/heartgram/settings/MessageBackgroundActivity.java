package app.heartgram.settings;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Rect;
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
    private int tab;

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
    @Override protected SectionsScrollView getScrollViewForSimpleGlass() { return scroll; }

    @Override public View createView(Context context) {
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
        scroll = new SectionsScrollView(context, body, getResourceProvider());
        body.setPadding(dp(12), dp(6), dp(12), dp(20));
        scroll.setDrawBackground(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(true);
        scroll.addView(body);

        LinearLayout panel = column(context);
        panel.setPadding(dp(12), dp(4), dp(12), dp(6));
        preview = new MessageBackgroundPreview(context, getResourceProvider(), original);
        panel.addView(preview, MATCH_PARENT, dp(144));
        LinearLayout strip = new LinearLayout(context);
        strip.setPadding(dp(3), dp(3), dp(3), dp(3));
        strip.setBackground(Theme.createRoundRectDrawable(dp(22), getThemedColor(Theme.key_windowBackgroundWhite)));
        LinearLayout.LayoutParams stripParams = new LinearLayout.LayoutParams(MATCH_PARENT, dp(46));
        stripParams.topMargin = dp(8);
        panel.addView(strip, stripParams);
        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            TextView label = tabs[i] = text(LABELS[i], 14, Theme.key_windowBackgroundWhiteBlackText);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setOnClickListener(v -> {
                if (tab == index) return;
                tab = index;
                rebuild();
            });
            strip.addView(label, new LinearLayout.LayoutParams(0, MATCH_PARENT, i == WALLPAPER ? 0.74f : 1f));
        }

        // Let simple glass own the safe insets. Moving the viewport preserves the ScrollView's
        // actual scroll range and prevents controls from receiving touches through the sample.
        FrameLayout viewport = new FrameLayout(context);
        viewport.addView(scroll, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        FrameLayout root = new FrameLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int w = MeasureSpec.getSize(widthSpec), h = MeasureSpec.getSize(heightSpec);
                int top = scroll.getPaddingTop() + ((LayoutParams) scroll.getLayoutParams()).topMargin;
                boolean side = w >= dp(560) && w > h && h >= top + dp(218);
                int panelWidth = side ? Math.max(dp(262), w * 43 / 100) : w;
                boolean compact = !side && h - top < dp(392);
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
        if (!value.equals(original)) ChatAppearance.save(value);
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
        slider(sliders, R.string.HGBubbleOpacity, initial.opacity(), 20, 100, value -> {
            Bubble old = bubbles[direction];
            change(direction, new Bubble(old.color(), value, old.dim()));
        });
        slider(sliders, R.string.HGBubbleDim, initial.dim(), 0, 100, value -> {
            Bubble old = bubbles[direction];
            change(direction, new Bubble(old.color(), old.opacity(), value));
        });

        LinearLayout colors = card();
        int themeColor = getThemedColor(direction == 1 ? Theme.key_chat_outBubble : Theme.key_chat_inBubble);
        LinearLayout title = row(colors);
        title.addView(text(R.string.HGBubbleColor, 16, Theme.key_windowBackgroundWhiteBlackText),
                new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView useTheme = text(R.string.HGBubbleTheme, 15, Theme.key_windowBackgroundWhiteBlueText4);
        useTheme.setGravity(Gravity.CENTER);
        useTheme.setMinHeight(dp(46));
        title.addView(useTheme);
        ColorPicker picker = new ColorPicker(body.getContext(), false, (color, index, applyNow) -> {
            if (index != 0) return;
            Bubble old = bubbles[direction];
            change(direction, new Bubble(color | 0xff000000, old.opacity(), old.dim()));
        });
        picker.setColor(initial.color() == 0 ? themeColor : initial.color(), 0);
        picker.setType(-1, true, 1, 1, false, 0, false);
        colors.addView(picker, MATCH_PARENT, dp(298));
        dragControls.add(picker);
        useTheme.setOnClickListener(v -> {
            Bubble old = bubbles[direction];
            picker.setColor(themeColor, 0);
            change(direction, new Bubble(0, old.opacity(), old.dim()));
        });
        hint(R.string.HGBubbleHint);
        reset(R.string.HGBubbleReset, () -> {
            enabled = allThemes = false;
            bubbles[0] = bubbles[1] = MessagePalette.DEFAULT_BUBBLE;
        });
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
        amount.setText(current + "%");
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
                amount.setText(value + "%");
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
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        parent.addView(row, MATCH_PARENT, WRAP_CONTENT);
        return row;
    }
}
