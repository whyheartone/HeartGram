package app.heartgram.settings;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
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
import org.telegram.messenger.NotificationCenter;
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
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import app.exteraless.appearance.GlassMenuHelper;
import app.exteraless.drawer.DrawerHeaderView;
import app.heartgram.Haptics;
import app.heartgram.settings.MessagePalette.Bubble;

/** Local draft only. Neither dragging a slider nor comparing the samples changes an open chat. */
public final class MessageBackgroundActivity extends BaseFragment implements ActionBarLayout.SharedGlassBackTransition, NotificationCenter.NotificationCenterDelegate {
    private static final int WALLPAPER = 2;
    private static final int PICK_VIDEO = 29425;
    private final Uri originalVideo = VideoWallpaper.saved();
    private Uri video = originalVideo;
    private final WallpaperVideoEdit originalEdit = WallpaperVideoEdit.saved(originalVideo);
    private WallpaperVideoEdit videoEdit = originalEdit;
    private final WallpaperPlayback originalPlayback = WallpaperPlayback.saved();
    private WallpaperPlayback playback = originalPlayback;
    private WallpaperFilterStrip filters;
    private LinearLayout editHost, filterCard, loopCard, strengthControl;
    private TextView playVideo, cropVideo, resetEdit, loopHint;
    private IntConsumer bindStrength;
    private boolean playing;
    private final TextView[] handles = new TextView[3];
    private int handle;
    private DrawerHeaderView drawerPreview;
    private View drawerBackground;
    private SeekBarView drawerTimeline;
    private final TextView[] drawerModes = new TextView[3];
    private WallpaperVideoEdit drawerFilter;
    private long lastDrawerFrame = -1;
    private long duration;
    private SeekBarView timeline;
    private boolean pickedVideo;
    private boolean visibleForOffer, checkCompression;
    private WallpaperCompression compression;
    private Uri compressedDraft;
    private TextView chooseVideo, removeVideo, videoHint, effectsHint;
    private ChatColorOptions paletteOptions;
    private TextCheckCell blurPhoto;
    private static final int[] LABELS = { R.string.HGBubbleIncoming, R.string.HGBubbleOutgoing, R.string.HGBubbleWallpaper };

    private final MessagePalette original = ChatAppearance.get();
    private final Bubble[] bubbles = {original.incoming(), original.outgoing()};
    private final boolean[] enabled = {original.incomingEnabled(), original.outgoingEnabled()};
    private final boolean[] allThemes = {original.incomingOtherThemes(), original.outgoingOtherThemes()};
    private Runnable bindBubbles;
    private LinearLayout pages, bubblePage, wallpaperPage;
    private int bubbleScroll, wallpaperScroll;
    private final android.animation.ObjectAnimator[] tabFades = new android.animation.ObjectAnimator[LABELS.length];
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
        return wallpaper(null);
    }

    public static MessageBackgroundActivity wallpaper(Uri picked) {
        MessageBackgroundActivity fragment = new MessageBackgroundActivity();
        fragment.tab = WALLPAPER;
        if (picked != null) fragment.setPickedVideo(picked);
        return fragment;
    }

    private MessagePalette draft() {
        return new MessagePalette(enabled[0], allThemes[0], enabled[1], allThemes[1], bubbles[0], bubbles[1], dim, tint, blur);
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
        simpleActionBar.createMenu().addItem(1, R.drawable.ic_ab_done).setContentDescription(getString(R.string.Done));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) {
                if (id == 1) save();
                else if (id == -1 && onBackPressed(true)) finishFragment();
            }
        });

        playing = false;
        pages = column(context);
        pages.setTag(org.telegram.ui.Components.RecyclerListView.TAG_NOT_SECTION);
        bubblePage = wallpaperPage = null;
        paletteOptions = null;
        bindBubbles = null;
        dragControls.clear();
        scroll = new SectionsScrollView(context, pages, getResourceProvider()) {
            @Override public void capture(Canvas canvas, RectF position) {
                if (position.bottom <= getPaddingTop()) return;
                int save = canvas.save();
                canvas.clipRect(0, getPaddingTop(), getWidth(), getHeight());
                super.capture(canvas, position);
                canvas.restoreToCount(save);
            }
        };
        pages.setPadding(dp(12), dp(6), dp(12), dp(20));
        scroll.setDrawBackground(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(true);
        scroll.addView(pages);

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
                if (tab != WALLPAPER) bubbleScroll = scroll.getScrollY();
                else wallpaperScroll = scroll.getScrollY();
                AndroidUtilities.hideKeyboard(v);
                tab = index;
                showTab(true);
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
        // A second finger switching tabs mid-drag must not retarget the original touch.
        root.setMotionEventSplittingEnabled(false);
        root.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundGray));
        root.addView(viewport, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        root.addView(panel, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        showTab(false);
        if (tab != WALLPAPER) updateVideo();
        return fragmentView = root;
    }

    private boolean changed() {
        return videoChanged() || !playback.equals(originalPlayback) || !draft().equals(original);
    }

    private boolean videoChanged() {
        return pickedVideo || !Objects.equals(video, originalVideo) || !videoEdit.equals(originalEdit);
    }

    private void save() {
        cancelCompression();
        if (videoChanged() && video == null) {
            VideoWallpaper.clear(preview.getContext());
        } else if (videoChanged()) {
            if (preview.waitingForVideo()) {
                Toast.makeText(preview.getContext(), getString(R.string.HGVideoLoading), Toast.LENGTH_SHORT).show();
                return;
            }
            if ((video != null && WallpaperPoster.raw(preview, video, videoEdit) == null)
                    || !VideoWallpaper.save(preview.getContext(), video, videoEdit)) {
                videoError();
                return;
            }
        }
        compressedDraft = null;
        if (!originalPlayback.equals(playback)) playback.save();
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
        if (!changed()) return true;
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
        if (changed()) return false;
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

    private void showTab(boolean animate) {
        int title = tab == WALLPAPER ? R.string.HGVideoWallpaper : R.string.HGMessageBackgrounds;
        simpleActionBar.setTitle(getString(title));
        int accent = getThemedColor(Theme.key_windowBackgroundWhiteBlueText4);
        for (int i = 0; i < tabs.length; i++) {
            boolean active = i == tab;
            TextView label = tabs[i];
            label.setSelected(active);
            if (label.getBackground() == null) {
                label.setBackground(Theme.createRoundRectDrawable(dp(20),
                        androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 38)));
            }
            int target = active ? 255 : 0;
            if (tabFades[i] != null) {
                tabFades[i].cancel();
                tabFades[i] = null;
            }
            if (animate && org.telegram.messenger.SharedConfig.animationsEnabled()) {
                var fade = android.animation.ObjectAnimator.ofInt(label.getBackground(), "alpha", target);
                tabFades[i] = fade;
                fade.setDuration(155).start();
            } else {
                label.getBackground().setAlpha(target);
            }
            label.setTextColor(active ? accent : getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        }

        // Keep the swatches attached. Switching direction does not sample the photo or
        // change the height of the palette while the user is looking at it.
        if (tab == WALLPAPER) {
            if (bubblePage != null) bubblePage.setVisibility(View.GONE);
            if (wallpaperPage == null) {
                body = wallpaperPage = column(pages.getContext());
                pages.addView(body, MATCH_PARENT, WRAP_CONTENT);
                buildWallpaper();
            }
            wallpaperPage.setVisibility(View.VISIBLE);
        } else {
            if (wallpaperPage != null) {
                wallpaperPage.setVisibility(View.GONE);
                if (playing) {
                    playing = false;
                    updateVideo();
                }
            }
            if (bubblePage == null) {
                body = bubblePage = column(pages.getContext());
                pages.addView(body, MATCH_PARENT, WRAP_CONTENT);
                buildBubbles();
            }
            paletteOptions.setVideo(video, videoEdit);
            bubblePage.setVisibility(View.VISIBLE);
            bindBubbles.run();
        }
        int expected = tab;
        SectionsScrollView current = scroll;
        pages.post(() -> {
            if (scroll == current && expected == tab) scroll.scrollTo(0, tab == WALLPAPER ? wallpaperScroll : bubbleScroll);
        });
        refresh();
    }

    private void refresh() {
        if (tab != WALLPAPER) {
            if (master.isChecked() != enabled[tab]) master.setChecked(enabled[tab]);
            if (all.isChecked() != allThemes[tab]) all.setChecked(allThemes[tab]);
            monetHint.setVisibility(enabled[tab] && !allThemes[tab] && !Theme.isCurrentThemeMonet() ? View.VISIBLE : View.GONE);
        }
        preview.update(draft());
    }

    private void enableBubbles(int direction) {
        if (!enabled[direction] && !Theme.isCurrentThemeMonet()) allThemes[direction] = true;
        enabled[direction] = true;
    }

    private void change(int direction, Bubble value) {
        if (value.equals(bubbles[direction])) return;
        if (value.color() != bubbles[direction].color()) lastColorDirection = direction;
        bubbles[direction] = value;
        enableBubbles(direction);
        refresh();
    }

    private void buildBubbles() {
        LinearLayout switches = card();
        master = check(switches, R.string.HGBubbleUseIn, enabled[tab], true, checked -> {
            if (checked) enableBubbles(tab);
            else enabled[tab] = false;
        });
        all = check(switches, R.string.HGBubbleAllThemes, allThemes[tab], false, checked -> allThemes[tab] = checked);
        monetHint = hint(R.string.HGBubbleMonetOnly);
        if (Theme.isCompactMode(getResourceProvider())) hint(R.string.HGBubbleCompact);

        LinearLayout sliders = card();
        IntConsumer opacity = slider(sliders, R.string.HGBubbleOpacity, bubbles[tab].opacity(), 20, 100,
                value -> change(tab, bubbles[tab].withOpacity(value)));
        IntConsumer brightness = slider(sliders, R.string.HGBubbleDim, -bubbles[tab].dim(), -100, 100,
                value -> change(tab, bubbles[tab].withBrightness(value)));

        String[] inks = {getString(R.string.HGColorAuto), getString(R.string.HGBubbleTheme),
                getString(R.string.HGColorLight), getString(R.string.HGColorDark)};
        TextView ink = valueRow(sliders, R.string.HGColorText);
        View foreground = (View) ink.getParent();
        foreground.setOnClickListener(v -> {
            final int direction = tab;
            GlassMenuHelper.showChoices(this, v, getBaseSimpleGlass().menuFactory,
                    inks, bubbles[direction].text(), index -> {
                        if (tab == direction) ink.setText(inks[index]);
                        change(direction, bubbles[direction].withText(index));
                    });
        });

        LinearLayout colors = card();
        TextView useTheme = valueRow(colors, R.string.HGBubbleColor);
        useTheme.setText(getString(R.string.HGBubbleTheme));
        TextView hex = text(R.string.HGColorCustom, 15, Theme.key_windowBackgroundWhiteBlueText4);
        hex.setTextDirection(View.TEXT_DIRECTION_LTR);

        ColorPicker[] custom = new ColorPicker[1];
        ChatColorOptions swatches = new ChatColorOptions(body.getContext(), getResourceProvider(), color -> {
            hex.setText(ChatColorOptions.hex(color));
            if (custom[0] != null) {
                custom[0].hideKeyboard();
                custom[0].setColor(color, 0);
            }
            change(tab, bubbles[tab].withColor(color));
        });
        paletteOptions = swatches;
        swatches.setVideo(video, videoEdit);
        colors.addView(swatches, MATCH_PARENT, WRAP_CONTENT);
        ((View) useTheme.getParent()).setOnClickListener(v -> {
            Haptics.tap(v, Haptics.Action.PICKER);
            int themeColor = themeColor();
            if (custom[0] != null) {
                custom[0].hideKeyboard();
                custom[0].setColor(themeColor, 0);
            }
            hex.setText(ChatColorOptions.hex(themeColor));
            swatches.setSelectedColor(0);
            change(tab, bubbles[tab].withColor(0));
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
                    if (index != 0 || tab == WALLPAPER) return;
                    int rgb = color | 0xff000000;
                    hex.setText(ChatColorOptions.hex(rgb));
                    swatches.setSelectedColor(rgb);
                    change(tab, bubbles[tab].withColor(rgb));
                });
                int rgb = bubbles[tab].color();
                custom[0].setColor(rgb == 0 ? themeColor() : rgb, 0);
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
                if (tab != WALLPAPER && colors.getParent() == bubblePage) scroll.smoothScrollTo(0, colors.getTop() + button.getTop());
            });
        });
        hint(R.string.HGBubbleHint);
        TextView reset = reset(R.string.HGBubbleResetIn, () -> {
            enabled[tab] = allThemes[tab] = false;
            bubbles[tab] = MessagePalette.DEFAULT_BUBBLE;
        });
        bindBubbles = () -> {
            Bubble current = bubbles[tab];
            master.setTextAndCheck(getString(tab == 0 ? R.string.HGBubbleUseIn : R.string.HGBubbleUseOut),
                    enabled[tab], true);
            all.setTextAndCheck(getString(R.string.HGBubbleAllThemes), allThemes[tab], false);
            opacity.accept(current.opacity());
            brightness.accept(-current.dim());
            ink.setText(inks[current.text()]);
            int rgb = current.color() == 0 ? themeColor() : current.color();
            hex.setText(ChatColorOptions.hex(rgb));
            swatches.setSelectedColor(current.color());
            if (custom[0] != null) {
                custom[0].hideKeyboard();
                custom[0].setColor(rgb, 0);
            }
            reset.setText(getString(tab == 0 ? R.string.HGBubbleResetIn : R.string.HGBubbleResetOut));
        };
    }

    private int themeColor() {
        return getThemedColor(tab == 1 ? Theme.key_chat_outBubble : Theme.key_chat_inBubble);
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

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.didSetNewWallpapper && preview != null) {
            if (wallpaperPage != null) updateBlurAvailability();
            preview.invalidate();
        }
    }

    @Override public void onResume() {
        super.onResume();
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.didSetNewWallpapper);
        updateVideo();
        checkVideoSize();
    }

    @Override public void onBecomeFullyVisible() {
        super.onBecomeFullyVisible();
        visibleForOffer = true;
        checkVideoSize();
    }

    @Override public void onBecomeFullyHidden() {
        visibleForOffer = false;
        super.onBecomeFullyHidden();
    }

    @Override public void onPause() {
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewWallpapper);
        super.onPause();
        stopVideo();
    }

    @Override public void onFragmentDestroy() {
        discardCompression();
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewWallpapper);
        stopVideo();
        if (filters != null) filters.setFrame(null);
        WallpaperPoster.discardDraft(video);
        super.onFragmentDestroy();
    }

    private void stopVideo() {
        playing = false;
        if (preview != null) preview.updateVideo(video, videoEdit, false, false, null, null, null);
    }

    private void videoError() {
        if (preview == null || isFinishing()) return;
        Toast.makeText(preview.getContext(), getString(R.string.HGVideoError), Toast.LENGTH_LONG).show();
        if (videoChanged()) {
            discardCompression();
            WallpaperPoster.discardDraft(video);
            pickedVideo = false;
            playing = false;
            video = originalVideo;
            videoEdit = originalEdit;
            lastDrawerFrame = -1;
            updateVideo();
        }
    }

    private void playbackFailed() {
        playing = false;
        updateVideo();
        Toast.makeText(preview.getContext(), getString(R.string.HGVideoPreviewFailed), Toast.LENGTH_SHORT).show();
    }

    private void updateVideo() {
        if (preview == null) return;
        if (video == null || tab != WALLPAPER || !VideoWallpaper.motionAllowed()) playing = false;
        preview.setPlaybackLimits(playback);
        preview.updateVideo(video, videoEdit, !isPaused(), playing, this::videoError, this::bindVideoControls, this::playbackFailed);
        if (tab != WALLPAPER && paletteOptions != null) paletteOptions.setVideo(video, videoEdit);
        if (wallpaperPage == null) return;
        chooseVideo.setText(getString(video == null ? R.string.HGVideoChoose : R.string.HGVideoReplace));
        removeVideo.setVisibility(video == null ? View.GONE : View.VISIBLE);
        if (video == null) videoHint.setText(getString(R.string.HGVideoHint));
        updateBlurAvailability();
        bindVideoControls();
    }

    private void updateBlurAvailability() {
        boolean available = video == null && (blur || WallpaperPhoto.canBlur(Theme.getCachedWallpaperNonBlocking()));
        blurPhoto.setVisibility(available ? View.VISIBLE : View.GONE);
        effectsHint.setText(getString(available ? R.string.HGWallpaperHint : R.string.HGWallpaperLocalEffects));
    }

    public static void pickVideo(BaseFragment owner, int request) {
        if (owner.getParentActivity() == null) return;
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            try {
                owner.startActivityForResult(new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES)
                        .setType("video/*"), request);
                return;
            } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
                // Some ROMs omit the platform photo picker. Use the document picker below.
            }
        }
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            owner.startActivityForResult(picker, request);
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            Toast.makeText(owner.getParentActivity(), getString(R.string.HGVideoError), Toast.LENGTH_LONG).show();
        }
    }

    public static Uri videoResult(int result, Intent data) {
        if (result != android.app.Activity.RESULT_OK || data == null) return null;
        Uri uri = data.getData();
        return uri != null && "content".equals(uri.getScheme()) ? uri : null;
    }

    @Override public void onActivityResultFragment(int request, int result, Intent data) {
        super.onActivityResultFragment(request, result, data);
        if (request != PICK_VIDEO || isFinishing()) return;
        Uri picked = videoResult(result, data);
        if (picked != null) setPickedVideo(picked);
    }

    private void setPickedVideo(Uri uri) {
        discardCompression();
        checkCompression = !uri.equals(VideoWallpaper.lastVideo()) && !WallpaperCompression.managed(uri);
        WallpaperPoster.retry(uri);
        playing = false;
        if (!uri.equals(video)) {
            WallpaperPoster.discardDraft(video);
            videoEdit = uri.equals(VideoWallpaper.lastVideo()) ? WallpaperVideoEdit.readEdit() : WallpaperVideoEdit.DEFAULT;
            handle = 0;
            lastDrawerFrame = -1;
            if (filters != null) filters.setFrame(null);
        }
        pickedVideo = true;
        video = uri;
        updateVideo();
        checkVideoSize();
    }

    private void cancelCompression() {
        checkCompression = false;
        if (compression != null) compression.cancel();
        compression = null;
    }

    private void discardCompression() {
        cancelCompression();
        WallpaperCompression.discard(compressedDraft);
        compressedDraft = null;
    }

    private void checkVideoSize() {
        if (!checkCompression || !visibleForOffer || isPaused() || video == null) return;
        checkCompression = false;
        WallpaperCompression job = compression = new WallpaperCompression(video);
        job.probe(plan -> {
            if (isPaused() || isFinishing() || getParentActivity() == null || tab != WALLPAPER || getVisibleDialog() != null) return;
            showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                    .setTitle(getString(R.string.HGVideoCompressTitle))
                    .setMessage(org.telegram.messenger.LocaleController.formatString(R.string.HGVideoCompressInfo,
                            plan.width(), plan.height(), plan.fps()))
                    .setNegativeButton(getString(R.string.HGVideoOriginal), null)
                    .setPositiveButton(getString(R.string.HGVideoCompress), (dialog, which) -> compress(job))
                    .create());
        });
    }

    private void compress(WallpaperCompression job) {
        if (job != compression || isFinishing() || getParentActivity() == null) return;
        AlertDialog loading = new AlertDialog(getParentActivity(), AlertDialog.ALERT_TYPE_LOADING, getResourceProvider());
        loading.setMessage(getString(R.string.HGVideoCompressing));
        loading.setButton(AlertDialog.BUTTON_NEGATIVE, getString(R.string.Cancel), (dialog, which) -> job.cancel());
        if (showDialog(loading, dialog -> job.cancel()) == null) return;
        loading.setCanceledOnTouchOutside(false);
        stopVideo();
        job.start(loading::setProgress, result -> {
            loading.dismiss();
            compression = null;
            if (isFinishing() || getParentActivity() == null) {
                WallpaperCompression.discard(result);
                return;
            }
            if (result == null) {
                Toast.makeText(getParentActivity(), getString(R.string.HGVideoCompressFailed), Toast.LENGTH_LONG).show();
            } else {
                WallpaperPoster.discardDraft(video);
                compressedDraft = video = result;
                lastDrawerFrame = -1;
                if (filters != null) filters.setFrame(null);
            }
            updateVideo();
        });
    }

    private TextView videoButton(LinearLayout card, int label, int key, Runnable action) {
        TextView button = text(label, 16, key);
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setMinimumHeight(dp(50));
        button.setCompoundDrawablePadding(dp(16));
        button.setPadding(dp(16), dp(8), dp(16), dp(8));
        button.setBackground(Theme.createRadSelectorDrawable(getThemedColor(Theme.key_listSelector), 14, 14));
        button.setOnClickListener(v -> {
            Haptics.tap(v, Haptics.Action.PICKER);
            action.run();
        });
        card.addView(button, MATCH_PARENT, WRAP_CONTENT);
        return button;
    }

    private void videoIcon(TextView button, int id) {
        if (Objects.equals(button.getTag(), id)) return;
        android.graphics.drawable.Drawable icon = button.getContext().getDrawable(id).mutate();
        icon.setBounds(0, 0, dp(24), dp(24));
        icon.setTint(button.getCurrentTextColor());
        button.setCompoundDrawablesRelative(icon, null, null, null);
        button.setTag(id);
    }

    private void buildWallpaper() {
        LinearLayout videoCard = card();
        playVideo = videoButton(videoCard, R.string.HGVideoPlay, Theme.key_windowBackgroundWhiteBlueText4, () -> {
            playing = !playing;
            updateVideo();
        });
        cropVideo = videoButton(videoCard, R.string.HGVideoCrop, Theme.key_windowBackgroundWhiteBlackText, () -> {
            android.graphics.Bitmap frame = WallpaperPoster.raw(preview, video, videoEdit);
            if (frame == null) return;
            Uri source = video;
            int overlay = draft().overlay(getThemedColor(Theme.key_windowBackgroundWhiteBlueText4));
            presentFragment(new WallpaperCropActivity(frame, videoEdit, overlay, crop -> {
                if (isFinishing() || !Objects.equals(video, source)) return;
                videoEdit = videoEdit.withCrop(crop);
                updateVideo();
            }));
        });
        videoIcon(cropVideo, R.drawable.msg_photo_crop);
        chooseVideo = videoButton(videoCard, R.string.HGVideoChoose, Theme.key_windowBackgroundWhiteBlueText4, () -> pickVideo(this, PICK_VIDEO));
        removeVideo = videoButton(videoCard, R.string.HGVideoRemove, Theme.key_text_RedRegular, () -> {
            discardCompression();
            WallpaperPoster.discardDraft(video);
            pickedVideo = false;
            video = null;
            videoEdit = WallpaperVideoEdit.DEFAULT;
            updateVideo();
        });
        videoIcon(chooseVideo, R.drawable.msg_gallery);
        videoIcon(removeVideo, R.drawable.msg_reset);
        videoHint = hint(R.string.HGVideoHint);
        filters = null;
        duration = 0;
        editHost = column(body.getContext());
        body.addView(editHost, MATCH_PARENT, WRAP_CONTENT);
        LinearLayout effects = card();
        IntConsumer dimControl = slider(effects, R.string.HGWallpaperDim, dim, 0, 100, value -> dim = value);
        IntConsumer tintControl = slider(effects, R.string.HGWallpaperTint, tint, 0, 40, value -> tint = value);
        blurPhoto = check(effects, R.string.HGWallpaperBlur, blur, false, value -> {
            blur = value;
            updateBlurAvailability();
        });
        effectsHint = hint(R.string.HGWallpaperHint);
        updateVideo();
        if (Theme.isCompactMode(getResourceProvider())) hint(R.string.HGBubbleCompact);
        reset(R.string.HGWallpaperReset, () -> {
            // Only "Return to regular wallpaper" should remove the selected video.
            dim = tint = 0;
            blur = false;
            dimControl.accept(dim);
            tintControl.accept(tint);
            blurPhoto.setChecked(false);
            updateBlurAvailability();
        });
    }

    private void buildVideoControls() {
        Context context = editHost.getContext();
        filterCard = card(editHost);
        videoHeading(filterCard, R.string.HGVideoFilters);
        filters = new WallpaperFilterStrip(context, getResourceProvider(), effect -> {
            videoEdit = videoEdit.withEffect(effect, videoEdit.intensity() == 0 ? 100 : videoEdit.intensity());
            updateVideo();
        });
        filterCard.addView(filters, MATCH_PARENT, WRAP_CONTENT);
        dragControls.add(filters);
        strengthControl = column(context);
        filterCard.addView(strengthControl, MATCH_PARENT, WRAP_CONTENT);
        bindStrength = slider(strengthControl, R.string.HGVideoStrength, videoEdit.intensity(), 0, 100, strength -> {
            videoEdit = videoEdit.withEffect(videoEdit.effect(), strength);
            preview.updateVideo(video, videoEdit, !isPaused(), playing, this::videoError,
                    this::bindVideoControls, this::playbackFailed);
            bindDrawerPreview();
        });
        if (WallpaperVideoEffects.count() < WallpaperVideoEffects.COUNT) {
            TextView note = text(R.string.HGVideoFilterLimit, 13, Theme.key_windowBackgroundWhiteGrayText);
            note.setPadding(dp(16), 0, dp(16), dp(12));
            filterCard.addView(note, MATCH_PARENT, WRAP_CONTENT);
        }
        loopCard = card(editHost);
        videoHeading(loopCard, R.string.HGVideoRange);
        LinearLayout row = row(loopCard);
        row.setPadding(dp(8), dp(8), dp(8), 0);
        int[] labels = {R.string.HGVideoStart, R.string.HGVideoCover, R.string.HGVideoEnd};
        for (int i = 0; i < handles.length; i++) {
            int id = i;
            TextView button = handles[i] = text(labels[i], 14, Theme.key_windowBackgroundWhiteBlackText);
            button.setGravity(Gravity.CENTER);
            button.setPadding(dp(2), dp(8), dp(2), dp(8));
            button.setMinimumHeight(dp(52));
            button.setOnClickListener(v -> {
                if (handle == id) return;
                handle = id;
                Haptics.tap(v, Haptics.Action.TAB);
                if (handle == 1 && playing) {
                    playing = false;
                    updateVideo();
                } else {
                    bindHandles();
                }
            });
            row.addView(button, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        }
        timeline = new SeekBarView(context, false, getResourceProvider());
        timeline.setReportChanges(true);
        timeline.setDelegate(new SeekBarView.SeekBarViewDelegate() {
            @Override public CharSequence getContentDescription() { return handles[handle].getText(); }
            @Override public int getStepsCount() { return (int) Math.min(1000, duration / 100) + 1; }
            @Override public void onSeekBarDrag(boolean stop, float progress) {
                if (tab != WALLPAPER || video == null || duration <= 0) return;
                WallpaperVideoEdit next = videoEdit.move(handle, Math.round(progress * (double) duration), duration);
                // Only commit on release. Seeking or restarting the decoder on every touch stalls scrolling.
                if (stop) {
                    videoEdit = next;
                    if (handle == 1) playing = false;
                    updateVideo();
                } else {
                    showTimes(next);
                }
            }
            @Override public void onSeekBarPressed(boolean pressed) {
                if (!pressed && duration > 0) showTimes(videoEdit);
            }
        });
        timeline.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL && duration > 0) showTimes(videoEdit);
        });
        loopCard.addView(timeline, MATCH_PARENT, dp(48));
        dragControls.add(timeline);
        loopHint = hint(editHost, R.string.HGVideoTimeHint);
        LinearLayout motion = card(editHost);
        playbackChoice(motion, R.string.HGVideoRate, true);
        playbackChoice(motion, R.string.HGVideoTimer, false);
        hint(editHost, R.string.HGVideoTimerHint);
        buildDrawerControls(context);
        resetEdit = videoButton(editHost, R.string.HGVideoResetEdit, Theme.key_windowBackgroundWhiteBlueText4, () -> {
            videoEdit = WallpaperVideoEdit.DEFAULT;
            handle = 0;
            lastDrawerFrame = -1;
            updateVideo();
        });
    }

    private void playbackChoice(LinearLayout card, int label, boolean rate) {
        int[] options = rate ? WallpaperPlayback.RATES : WallpaperPlayback.TIMERS;
        String[] names = new String[options.length];
        names[0] = getString(rate ? R.string.HGVideoOriginalRate : R.string.HGVideoNever);
        for (int i = 1; i < options.length; i++) {
            names[i] = rate ? options[i] + " FPS" : options[i] + " " + getString(R.string.HGVideoMinutes);
        }
        TextView value = valueRow(card, label);
        value.setText(names[WallpaperPlayback.index(options, rate ? playback.fps() : playback.minutes())]);
        View button = (View) value.getParent();
        button.setBackground(Theme.createRadSelectorDrawable(getThemedColor(Theme.key_listSelector), 14, 14));
        button.setOnClickListener(v -> GlassMenuHelper.showChoices(this, v, getBaseSimpleGlass().menuFactory,
                names, WallpaperPlayback.index(options, rate ? playback.fps() : playback.minutes()), i -> {
                    value.setText(names[i]);
                    playback = rate ? new WallpaperPlayback(options[i], playback.minutes())
                            : new WallpaperPlayback(playback.fps(), options[i]);
                    updateVideo();
                }));
    }

    private void buildDrawerControls(Context context) {
        LinearLayout card = card(editHost);
        videoHeading(card, R.string.HGVideoDrawer);
        FrameLayout sample = new FrameLayout(context) {
            @Override public boolean onInterceptTouchEvent(MotionEvent event) { return true; }
        };
        sample.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        sample.setDescendantFocusability(FrameLayout.FOCUS_BLOCK_DESCENDANTS);
        drawerPreview = DrawerHeaderView.preview(context, currentAccount);
        drawerFilter = null;
        drawerBackground = drawerPreview.createDraftBackground();
        sample.addView(drawerBackground, MATCH_PARENT, MATCH_PARENT);
        sample.addView(drawerPreview, MATCH_PARENT, dp(160));
        card.addView(sample, MATCH_PARENT, WRAP_CONTENT);

        LinearLayout modes = row(card);
        modes.setPadding(dp(8), dp(8), dp(8), dp(8));
        int[] labels = {R.string.HGVideoCover, R.string.HGVideoDrawerFrame, R.string.HGVideoDrawerStatic};
        for (int i = 0; i < labels.length; ++i) {
            int id = i;
            TextView button = drawerModes[i] = text(labels[i], 14, Theme.key_windowBackgroundWhiteBlackText);
            button.setGravity(Gravity.CENTER);
            button.setPadding(dp(2), dp(4), dp(2), dp(4));
            button.setMinimumHeight(dp(52));
            button.setOnClickListener(v -> {
                if (button.isSelected()) return;
                Haptics.tap(v, Haptics.Action.TAB);
                long frame = lastDrawerFrame < 0 ? videoEdit.posterMs() : lastDrawerFrame;
                setDrawerFrame(id == 0 ? WallpaperVideoEdit.DRAWER_COVER : id == 2
                        ? WallpaperVideoEdit.DRAWER_STATIC : Math.min(duration - 1, frame));
            });
            modes.addView(button, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        }
        drawerTimeline = new SeekBarView(context, false, getResourceProvider());
        drawerTimeline.setReportChanges(true);
        drawerTimeline.setDelegate(new SeekBarView.SeekBarViewDelegate() {
            @Override public CharSequence getContentDescription() { return drawerModes[1].getText(); }
            @Override public int getStepsCount() { return (int) Math.min(1000, duration / 100) + 1; }
            @Override public void onSeekBarDrag(boolean stop, float progress) {
                if (tab != WALLPAPER || video == null || duration <= 0 || videoEdit.drawerMs() < 0) return;
                long frame = Math.max(0, Math.min(duration - 1, Math.round(progress * (double) duration)));
                if (stop) setDrawerFrame(frame);
                else showDrawerTime(frame);
            }
            @Override public void onSeekBarPressed(boolean pressed) {
                if (!pressed) showDrawerTime(videoEdit.drawerMs());
            }
        });
        drawerTimeline.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL && duration > 0) showDrawerTime(videoEdit.drawerMs());
        });
        card.addView(drawerTimeline, MATCH_PARENT, dp(48));
        dragControls.add(drawerTimeline);
        if (!app.heartgram.HeartGramPrefs.prefs().getBoolean("drawer_wallpaper", true)) {
            hint(editHost, R.string.HGVideoDrawerDisabled);
        }
    }

    private void setDrawerFrame(long frame) {
        videoEdit = videoEdit.withDrawer(frame);
        bindVideoControls();
    }

    private void showDrawerTime(long frame) {
        String label = getString(R.string.HGVideoDrawerFrame);
        if (frame >= 0 && duration > 0) {
            label += "\n" + time(frame);
            drawerTimeline.setProgress((float) frame / duration);
        }
        drawerModes[1].setText(label);
    }

    private void bindDrawerPreview() {
        drawerPreview.setDraftWallpaper(video, videoEdit);
        WallpaperVideoEdit next = videoEdit.drawerMs() == WallpaperVideoEdit.DRAWER_STATIC
                ? WallpaperVideoEdit.DEFAULT : videoEdit;
        if (drawerFilter == null || next.effect() != drawerFilter.effect() || next.intensity() != drawerFilter.intensity()) {
            WallpaperVideoEffects.apply(drawerBackground, next);
            drawerFilter = next;
        }
    }

    private void bindDrawerControls() {
        bindDrawerPreview();
        long frame = videoEdit.drawerMs();
        if (frame >= 0) lastDrawerFrame = frame;
        int selected = frame == WallpaperVideoEdit.DRAWER_COVER ? 0 : frame == WallpaperVideoEdit.DRAWER_STATIC ? 2 : 1;
        drawerModes[1].setVisibility(duration > 0 ? View.VISIBLE : View.GONE);
        drawerTimeline.setVisibility(selected == 1 && duration > 0 ? View.VISIBLE : View.GONE);
        bindSelection(drawerModes, selected);
        showDrawerTime(frame);
    }

    private void videoHeading(LinearLayout card, int label) {
        TextView heading = text(label, 16, Theme.key_windowBackgroundWhiteBlackText);
        heading.setPadding(dp(16), dp(14), dp(16), dp(4));
        card.addView(heading, MATCH_PARENT, WRAP_CONTENT);
    }

    private void bindVideoControls() {
        if (wallpaperPage == null || preview == null) return;
        boolean pending = preview.waitingForVideo();
        android.graphics.Bitmap frame = WallpaperPoster.raw(preview, video, videoEdit);
        duration = WallpaperPoster.duration(preview, video, videoEdit);
        boolean available = frame != null || pending && duration > 0;
        if (filters == null && available) buildVideoControls();
        if (filters != null && !pending) filters.setFrame(frame, videoEdit.crop());
        cropVideo.setVisibility(available ? View.VISIBLE : View.GONE);
        cropVideo.setEnabled(frame != null);
        cropVideo.setAlpha(frame == null ? .5f : 1f);
        cropVideo.setText(getString(R.string.HGVideoCrop) + "  ·  " + videoEdit.crop().zoom() + "%");
        playVideo.setVisibility(available && VideoWallpaper.motionAllowed() ? View.VISIBLE : View.GONE);
        if (!available) {
            editHost.setVisibility(View.GONE);
            if (video != null) videoHint.setText(getString(pending ? R.string.HGVideoLoading : R.string.HGVideoError));
            return;
        }
        editHost.setVisibility(View.VISIBLE);
        videoHint.setText(getString(!VideoWallpaper.motionAllowed() ? R.string.HGVideoPaused :
                WallpaperCompression.managed(video) ? R.string.HGVideoCopy : R.string.HGVideoHint));
        videoIcon(playVideo, playing ? R.drawable.ic_action_pause : R.drawable.ic_action_play);
        playVideo.setText(getString(playing ? R.string.HGVideoStop : R.string.HGVideoPlay));
        loopCard.setVisibility(duration > 0 ? View.VISIBLE : View.GONE);
        loopHint.setText(getString(duration > 0 ? R.string.HGVideoTimeHint : R.string.HGVideoNoDuration));
        filters.select(videoEdit.effect());
        strengthControl.setVisibility(videoEdit.effect() == 0 ? View.GONE : View.VISIBLE);
        bindStrength.accept(videoEdit.intensity());
        boolean changed = !WallpaperVideoEdit.DEFAULT.equals(videoEdit);
        resetEdit.setEnabled(changed);
        resetEdit.setAlpha(changed ? 1f : .5f);
        if (duration > 0) bindHandles();
        bindDrawerControls();
    }

    private void bindHandles() {
        bindSelection(handles, handle);
        showTimes(videoEdit);
    }

    private void bindSelection(TextView[] buttons, int selected) {
        int accent = getThemedColor(Theme.key_windowBackgroundWhiteBlueText4);
        for (int i = 0; i < buttons.length; ++i) {
            boolean chosen = i == selected;
            TextView button = buttons[i];
            button.setSelected(chosen);
            button.setBackground(chosen ? Theme.createRoundRectDrawable(dp(16),
                    androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 38)) : null);
            button.setTextColor(chosen ? accent : getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        }
    }

    private void showTimes(WallpaperVideoEdit edit) {
        long end = edit.end(duration);
        handles[0].setText(getString(R.string.HGVideoStart) + "\n" + time(edit.startMs()));
        handles[1].setText(getString(R.string.HGVideoCover) + "\n" + time(edit.posterMs()));
        handles[2].setText(getString(R.string.HGVideoEnd) + "\n" + time(end));
        timeline.setProgress((float) (handle == 0 ? edit.startMs() : handle == 1 ? edit.posterMs() : end) / duration);
    }

    private static String time(long millis) {
        long seconds = millis / 1000;
        return seconds / 60 + (seconds % 60 < 10 ? ":0" : ":") + seconds % 60 + "." + millis / 100 % 10;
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

    private IntConsumer slider(LinearLayout parent, int label, int current, int min, int max, IntConsumer change) {
        LinearLayout title = row(parent);
        title.setPadding(dp(16), dp(14), dp(16), 0);
        title.addView(text(label, 16, Theme.key_windowBackgroundWhiteBlackText),
                new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView amount = text(label, 15, Theme.key_windowBackgroundWhiteBlueText4);
        amount.setTextDirection(View.TEXT_DIRECTION_LTR);
        amount.setPadding(dp(10), 0, 0, 0);
        title.addView(amount);

        SeekBarView slider = new SeekBarView(parent.getContext(), false, getResourceProvider());
        slider.setReportChanges(true);
        class Binding implements SeekBarView.SeekBarViewDelegate, IntConsumer {
            int last, direction;
            @Override public void accept(int value) {
                direction = tab;
                last = value;
                slider.setProgress((float) (value - min) / (max - min));
                amount.setText((min < 0 && value > 0 ? "+" : "") + value + "%");
            }
            @Override public int getStepsCount() { return (max - min) / 5 + 1; }
            @Override public CharSequence getContentDescription() {
                return getString(label) + " " + amount.getText();
            }
            @Override public void onSeekBarDrag(boolean stop, float progress) {
                if (direction != tab) return;
                int value = min + 5 * Math.round(Math.max(0, Math.min(1, progress)) * (max - min) / 5);
                if (stop) slider.setProgress((float) (value - min) / (max - min));
                if (last == value) return;
                last = value;
                amount.setText((min < 0 && value > 0 ? "+" : "") + value + "%");
                change.accept(value);
                if (tab == WALLPAPER) refresh();
            }
        }
        Binding binding = new Binding();
        slider.setDelegate(binding);
        binding.accept(current);
        // SeekBarView stores pixels. Reproject the current value when the
        // editor moves between stacked and side-by-side layouts.
        slider.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL) slider.setProgress((float) (binding.last - min) / (max - min));
        });
        parent.addView(slider, MATCH_PARENT, dp(48));
        dragControls.add(slider);
        return binding;
    }

    private TextView reset(int label, Runnable action) {
        TextView button = text(label, 16, Theme.key_text_RedRegular);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(12), dp(14), dp(12), dp(14));
        button.setOnClickListener(v -> {
            action.run();
            if (tab != WALLPAPER) bindBubbles.run();
            refresh();
        });
        card().addView(button, MATCH_PARENT, WRAP_CONTENT);
        return button;
    }

    private TextView hint(int label) {
        return hint(body, label);
    }

    private TextView hint(LinearLayout parent, int label) {
        TextView text = text(label, 14, Theme.key_windowBackgroundWhiteGrayText);
        text.setPadding(dp(12), dp(8), dp(12), dp(4));
        parent.addView(text, MATCH_PARENT, WRAP_CONTENT);
        return text;
    }

    private TextView text(int res, int size, int key) {
        TextView text = new TextView(pages.getContext());
        text.setTypeface(AndroidUtilities.regular());
        text.setIncludeFontPadding(false);
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        text.setTextColor(getThemedColor(key));
        text.setText(getString(res));
        return text;
    }

    private LinearLayout card() {
        return card(body);
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = column(parent.getContext());
        card.setClipToOutline(true);
        card.setBackground(Theme.createRoundRectDrawable(dp(app.exteraless.appearance.AppearanceConfig.sectionRadius()),
                getThemedColor(Theme.key_windowBackgroundWhite)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        if (parent.getChildCount() != 0 || parent == editHost) lp.topMargin = dp(10);
        parent.addView(card, lp);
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
