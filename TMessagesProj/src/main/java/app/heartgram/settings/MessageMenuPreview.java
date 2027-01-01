package app.heartgram.settings;

import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.Components.LayoutHelper.MATCH_PARENT;
import static org.telegram.ui.Components.LayoutHelper.WRAP_CONTENT;
import static org.telegram.ui.Components.LayoutHelper.createFrame;
import static org.telegram.ui.Components.LayoutHelper.createLinear;

import app.exteraless.chats.ChatsConfig;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.ScrollView;
import org.telegram.messenger.MediaDataController;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.chat.ViewPositionWatcher;
import org.telegram.utils.glass.source.GlassSourceBitmap;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.core.graphics.ColorUtils;

import app.exteraless.appearance.GlassMenuHelper;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow.ActionBarPopupWindowLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Cells.ThemePreviewMessagesCell;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.ImageLocation;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble;
import org.telegram.ui.Components.ReactionsContainerLayout;

import tw.nekomimi.nekogram.NekoConfig;
import xyz.nextalone.nagram.NaConfig;

final class MessageMenuPreview extends FrameLayout {
    private final Theme.ResourcesProvider resources;
    private final LinearLayout scene;
    private final PreviewWallpaper wallpaper;
    private int panelColor;
    private int sampleAccount = -1;
    private final ChatMessageCell[] samples = new ChatMessageCell[7];
    private final FrameLayout backdrop;
    private MessageMenuStyle previewStyle;
    private final LinearLayout conversation;
    private final GlassSourceBitmap sourceGlass = new GlassSourceBitmap();
    private final BlurredBackgroundDrawableViewFactory factory;
    private boolean capture, liftBlur, lifted;
    private final Paint samplePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect sampleBounds = new Rect(), plateBounds = new Rect();
    private final Path plateClip = new Path();
    private final RectF plateRect = new RectF();
    private View reactionsPlate, itemsPlate, actionsPlate;

    // The sample is a small chat viewport, not a document whose length changes with
    // the configured actions. Reserve four standard rows and the grouped action strip.
    private int viewportHeight() {
        int wanted = 102 + 48 + 6 + 4 * 52 + 8 + 60 + 14;
        int screen = getResources().getConfiguration().screenHeightDp;
        // Even in landscape leave a full press target below the lifted sample and
        // above the footer. The outer settings list is still free to scroll outside it.
        int compact = 12 + 48 + 6 + Math.round(60 * Math.max(1f, getResources().getConfiguration().fontScale))
                + 52 + 16 + 60 + 16 + 4 + 14;
        return dp(screen > 0 ? Math.min(wanted, Math.max(compact, screen - 112)) : wanted);
    }

    @Override protected void dispatchSetPressed(boolean pressed) {
        // RecyclerListView may press its complete row. Only the touched sample control owns that feedback.
    }

    MessageMenuPreview(Context context, Theme.ResourcesProvider resources) {
        super(context);
        this.resources = BubbleColors.themePreview(resources);
        setLayoutParams(new androidx.recyclerview.widget.RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        setTag(org.telegram.ui.Components.RecyclerListView.TAG_NOT_SECTION);
        FrameLayout card = new FrameLayout(context) {
            @Override protected void onMeasure(int width, int height) {
                int w = MeasureSpec.getSize(width), h = resolveSize(viewportHeight(), height);
                setMeasuredDimension(w, h);
                int exactW = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY);
                int exactH = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY);
                scene.measure(exactW, exactH);
                backdrop.measure(exactW, exactH);
            }
            @Override protected boolean drawChild(Canvas canvas, View child, long time) {
                if (child == scene) drawSampleBacking(canvas);
                return super.drawChild(canvas, child, time);
            }
        };
        addView(card, createFrame(MATCH_PARENT, WRAP_CONTENT));
        card.setBackgroundColor(color(Theme.key_chat_wallpaper));
        wallpaper = new PreviewWallpaper(context);
        backdrop = new FrameLayout(context);
        card.addView(backdrop, createFrame(MATCH_PARENT, MATCH_PARENT));
        backdrop.addView(wallpaper, createFrame(MATCH_PARENT, MATCH_PARENT));
        conversation = new LinearLayout(context);
        conversation.setOrientation(LinearLayout.VERTICAL);
        conversation.setPadding(0, dp(14), 0, 0);
        backdrop.addView(conversation, createFrame(MATCH_PARENT, MATCH_PARENT));
        factory = new BlurredBackgroundDrawableViewFactory(new ViewPositionWatcher(card), card, sourceGlass);
        scene = new LinearLayout(context);
        scene.setOrientation(LinearLayout.VERTICAL);
        scene.setPadding(dp(10), dp(12), dp(10), dp(12));
        card.addView(scene, createFrame(MATCH_PARENT, MATCH_PARENT));
    }

    private int color(int key) {
        return Theme.getColor(key, resources);
    }

    private final class PreviewWallpaper extends ChatWallpaperPreview.Surface implements WallpaperPoster.Listener {
        PreviewWallpaper(Context context) {
            super(context, MessageMenuPreview.this.resources);
        }

        @Override public void onPosterReady(Uri uri, boolean available) {
            // Recapture the glass once, without rebuilding the popup or replaying its animation.
            if (capture && sourceGlass.getBitmap() != null) {
                sourceGlass.setBitmap(null);
                MessageMenuPreview.this.requestLayout();
            }
        }
    }

    void refresh(int account) {
        scene.removeAllViews();
        if (sampleAccount != account) {
            java.util.Arrays.fill(samples, null);
            sampleAccount = account;
        }
        MessageMenuStyle style = previewStyle = MessageMenuStyle.current();
        boolean elevate = MessageMenuStyle.elevated();
        if (lifted != elevate && isLaidOut() && isAttachedToWindow()
                && org.telegram.messenger.SharedConfig.animationsEnabled()) {
            scene.animate().cancel();
            scene.setTranslationY(dp(elevate ? 12 : -12));
            scene.setAlpha(.75f);
            scene.animate().translationY(0f).alpha(1f).setDuration(210)
                    .setInterpolator(org.telegram.ui.Components.CubicBezierInterpolator.EASE_OUT_QUINT)
                    .setUpdateListener(animation -> invalidate()).start();
        }
        lifted = elevate;
        boolean canBlur = GlassMenuHelper.blurAvailable(account, resources);
        boolean glass = style == MessageMenuStyle.GLASS && canBlur;
        boolean group = NaConfig.INSTANCE.getGroupedMessageMenu().Bool();
        wallpaper.refreshWallpaper();
        liftBlur = elevate && canBlur;
        capture = glass || liftBlur;
        reactionsPlate = itemsPlate = actionsPlate = null;
        sourceGlass.setBitmap(null);
        conversation.removeAllViews();
        int height = viewportHeight();
        // Keep useful space for scrolling in landscape and on split-screen.
        int top = elevate ? dp(12) : Math.min(dp(102), Math.max(dp(8), height / 5));
        scene.setPadding(dp(10), top, dp(10), dp(14));
        panelColor = glass ? GlassMenuHelper.panelColor(resources, resources == null ? Theme.isCurrentThemeDark() : resources.isDark())
                : color(Theme.key_actionBarDefaultSubmenuBackground);

        // A fixed conversation keeps private messages out of settings and the blur capture.
        String selectedText = tr("Давай в семь у метро", "Meet at the station at seven");
        bubble(conversation, 0, true, tr("Сегодня в кино?", "Movie tonight?"), 4);
        if (!elevate) {
            bubble(conversation, 1, false, selectedText, 3);
        } else {
            // Keep the lifted message's old line empty. It is the same cell, not a second impression on the wallpaper.
            conversation.addView(new View(getContext()) {
                @Override protected void onMeasure(int w, int h) {
                    setMeasuredDimension(MeasureSpec.getSize(w), samples[1].getMeasuredHeight());
                }
            }, createLinear(MATCH_PARENT, WRAP_CONTENT));
        }
        bubble(conversation, 2, true, tr("Беру билеты. Где сядем?", "Getting tickets. Where shall we sit?"), 2);
        bubble(conversation, 3, false, tr("В середине, у прохода", "In the middle, near the aisle"), 2);
        bubble(conversation, 4, true, tr("Готово, шестой ряд", "Booked row six"), 1);
        bubble(conversation, 5, false, tr("За мной попкорн 🍿", "I’ll get the popcorn 🍿"), 1);
        bubble(conversation, 6, true, tr("До встречи!", "See you there!"), 0);
        if (NaConfig.INSTANCE.getShowReactions().Bool()) {
            LinearLayout reactions = row(style.tiles() ? app.heartgram.tiles.ChatTiles.menuTileColor(
                    resources, style == MessageMenuStyle.SEPARATE) : panelColor, style.tiles() ? 16 : 24);
            reactions.setPadding(dp(6), 0, dp(6), 0);
            if (glass) reactions.setBackground(factory.create(reactions)
                    .setColorProvider(GlassMenuHelper.scrimMenuBackground(resources)).setRadius(dp(24)));
            addReactions(reactions, account);
            ImageView more = icon(R.drawable.msg_reactions_expand);
            more.setBackground(Theme.createCircleDrawable(dp(26), Theme.multAlpha(color(Theme.key_actionBarDefaultSubmenuItem), .1f)));
            reactions.addView(more, createLinear(26, 26));
            for (int i = 0; i < reactions.getChildCount(); i++) pressOnly(reactions.getChildAt(i), true);
            if (glass) reactionsPlate = reactions;
            scene.addView(reactions, createLinear(WRAP_CONTENT, 48, Gravity.START, 0, 0, 0, 6));
        }
        if (elevate) bubble(scene, 1, false, selectedText, 3);
        PreviewList menu = new PreviewList(style);
        menu.setAnimationEnabled(false);
        if (glass) {
            itemsPlate = menu;
            menu.setBackground(factory.create(menu).setColorProvider(GlassMenuHelper.scrimMenuBackground(resources))
                    .setRadius(dp(24)).setPadding(dp(8)).setHasPadding(true));
        }
        if (!group && ChatsConfig.messageMenuEdit.Bool()) item(menu, R.string.Edit, R.drawable.msg_edit);
        if (NaConfig.INSTANCE.getShowCopyLink().Bool()) item(menu, R.string.CopyLink, R.drawable.msg_link);
        if (NekoConfig.showDeleteDownloadedFile.Bool()) item(menu, R.string.OEChatsMenuClear, R.drawable.msg_clear);
        if (NaConfig.INSTANCE.getShowCopyPhoto().Bool()) item(menu, R.string.OEChatsMenuCopyPhoto, R.drawable.msg_copy_photo);
        if (NekoConfig.showAddToSavedMessages.Bool()) item(menu, R.string.OEChatsMenuSave, R.drawable.msg_saved);
        if (NekoConfig.showTranslate.Bool()) item(menu, R.string.Translate, R.drawable.msg_translate);
        if (ChatsConfig.messageMenuPin.Bool()) item(menu, R.string.PinMessage, R.drawable.msg_pin);
        if (NekoConfig.showMessageDetails.Bool()) item(menu, R.string.OEChatsMenuDetails, R.drawable.msg_info);
        if (!group) {
            if (ChatsConfig.messageMenuReply.Bool()) item(menu, R.string.Reply, R.drawable.menu_reply);
            if (ChatsConfig.messageMenuCopy.Bool()) item(menu, R.string.Copy, R.drawable.msg_copy);
            if (ChatsConfig.messageMenuForward.Bool()) item(menu, R.string.Forward, R.drawable.msg_forward);
            if (ChatsConfig.messageMenuDelete.Bool()) item(menu, R.string.Delete, R.drawable.msg_delete);
        }
        if (!style.tiles()) {
            if (glass) menu.setEdgeRowsInset(dp(5));
            // A rounded mask must already exist on DOWN, even with system animations off.
            for (int i = 0; i < menu.getItemsCount(); i++) {
                View row = menu.getItemAt(i);
                row.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16), 0,
                        Theme.multAlpha(color(Theme.key_actionBarDefaultSubmenuItem), .12f)));
            }
        }
        ActionBarPopupWindowLayout footer = null;
        if (group) {
            var actions = new tw.nekomimi.nekogram.ui.components.GroupedIconsView.ActionBarRow(getContext());
            if (ChatsConfig.messageMenuReply.Bool()) actions.addView(icon(R.drawable.menu_reply));
            if (ChatsConfig.messageMenuDelete.Bool()) actions.addView(icon(R.drawable.msg_delete));
            if (ChatsConfig.messageMenuCopy.Bool()) actions.addView(icon(R.drawable.msg_copy));
            if (ChatsConfig.messageMenuEdit.Bool()) actions.addView(icon(R.drawable.msg_edit));
            else if (ChatsConfig.messageMenuForward.Bool()) actions.addView(icon(R.drawable.msg_forward));
            if (actions.getChildCount() != 0) {
                for (int i = 0; i < actions.getChildCount(); i++) pressOnly(actions.getChildAt(i), true);
                footer = new ActionBarPopupWindowLayout(getContext(), R.drawable.popup_fixed_alert4, resources,
                        ActionBarPopupWindowLayout.FLAG_DONT_USE_SCROLLVIEW, style.tiles(), style == MessageMenuStyle.SEPARATE);
                footer.setAnimationEnabled(false);
                if (glass) {
                    actionsPlate = actions;
                    footer.setGlassBackgroundFactory(factory);
                }
                tw.nekomimi.nekogram.ui.components.GroupedIconsView.appendActions(footer, style, actions, resources, glass);
            }
        }
        if (menu.getItemsCount() != 0 || footer != null) {
            scene.addView(new MenuColumn(menu, footer), createLinear(WRAP_CONTENT, WRAP_CONTENT, Gravity.START));
            if (isAttachedToWindow() && isLaidOut() && org.telegram.messenger.SharedConfig.animationsEnabled()
                    && (android.os.Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled())) {
                if (menu.getItemsCount() > 0) {
                    menu.prepareMessageGroupMotion(0, footer == null ? 0 : 1);
                    menu.startMessageGroupMotion();
                }
                if (footer != null) {
                    footer.prepareMessageGroupMotion(menu.getItemsCount(), 0);
                    footer.startMessageGroupMotion();
                }
            }
        }
    }

    private final class MenuColumn extends LinearLayout {
        final PreviewList list;
        final View footer;
        MenuColumn(PreviewList list, View footer) {
            super(MessageMenuPreview.this.getContext());
            this.list = list;
            this.footer = footer;
            setOrientation(VERTICAL);
            if (list.getItemsCount() > 0) addView(list, createLinear(WRAP_CONTENT, WRAP_CONTENT));
            if (footer != null) {
                LayoutParams params = createLinear(MATCH_PARENT, WRAP_CONTENT);
                if (list.getItemsCount() > 0) {
                    params.topMargin = dp(8) - footer.getPaddingTop() - list.getPaddingBottom();
                }
                addView(footer, params);
            }
        }

        @Override protected void onMeasure(int w, int h) {
            int room = MeasureSpec.getSize(h);
            if (footer != null) {
                footer.measure(w, MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST));
                room -= footer.getMeasuredHeight() + ((LayoutParams) footer.getLayoutParams()).topMargin;
            }
            if (list.getParent() == this) {
                list.measure(w, MeasureSpec.makeMeasureSpec(Math.max(0, room), MeasureSpec.AT_MOST));
                list.getLayoutParams().height = list.getMeasuredHeight();
            }
            super.onMeasure(w, h);
        }
    }

    private final class PreviewList extends ActionBarPopupWindowLayout {
        private float startY;
        private boolean tracking, decided;
        PreviewList(MessageMenuStyle style) {
            super(MessageMenuPreview.this.getContext(), R.drawable.popup_fixed_alert4, MessageMenuPreview.this.resources,
                    0, style.tiles(), style == MessageMenuStyle.SEPARATE);
            if (getChildCount() > 0 && getChildAt(0) instanceof ScrollView inner) inner.setNestedScrollingEnabled(false);
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            ScrollView inner = getChildCount() > 0 && getChildAt(0) instanceof ScrollView s ? s : null;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                startY = event.getY();
                decided = false;
                tracking = inner != null && (inner.canScrollVertically(-1) || inner.canScrollVertically(1));
                if (tracking) getParent().requestDisallowInterceptTouchEvent(true);
            } else if (tracking && !decided && action == MotionEvent.ACTION_MOVE) {
                float dy = event.getY() - startY;
                if (Math.abs(dy) > ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                    decided = true;
                    if (!inner.canScrollVertically(dy < 0 ? 1 : -1)) {
                        tracking = false;
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                }
            }
            boolean handled = super.dispatchTouchEvent(event);
            if (tracking && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                getParent().requestDisallowInterceptTouchEvent(false);
                tracking = false;
            }
            return handled;
        }
    }

    private void pressOnly(View v, boolean icon) {
        if (icon) {
            var ripple = Theme.createSelectorDrawable(Theme.multAlpha(color(Theme.key_actionBarDefaultSubmenuItem), .14f),
                    Theme.RIPPLE_MASK_CIRCLE_20DP);
            Drawable existing = v.getBackground();
            v.setBackground(existing == null ? ripple : new android.graphics.drawable.LayerDrawable(new Drawable[]{existing, ripple}));
        }
        if (icon) org.telegram.ui.Components.ScaleStateListAnimator.apply(v, .08f, 1.5f);
        v.setClickable(true); // The preview has no action or long-press callbacks.
        v.setSoundEffectsEnabled(false);
        v.setFocusable(false);
    }

    private void drawSampleBacking(Canvas canvas) {
        Bitmap sample = sourceGlass.getBitmap();
        if (!capture || sample == null) return;
        sampleBounds.set(0, 0, getWidth(), getHeight());
        if (liftBlur) {
            samplePaint.setAlpha(Math.round(scene.getAlpha() * 255));
            canvas.drawBitmap(sample, null, sampleBounds, samplePaint);
            samplePaint.setAlpha(255);
        } else {
            coverPlate(canvas, sample, reactionsPlate, 0);
            coverPlate(canvas, sample, itemsPlate, dp(8));
            coverPlate(canvas, sample, actionsPlate, 0);
        }
    }

    private void coverPlate(Canvas canvas, Bitmap sample, View plate, int inset) {
        if (plate == null || plate.getParent() == null) return;
        plate.getDrawingRect(plateBounds);
        offsetDescendantRectToMyCoords(plate, plateBounds);
        plateBounds.inset(inset, inset);
        if (plateBounds.isEmpty()) return;
        plateRect.set(plateBounds);
        plateClip.rewind();
        float radius = plate == actionsPlate ? plateRect.height() / 2f : dp(24);
        plateClip.addRoundRect(plateRect, radius, radius, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(plateClip);
        // Composite the same blurred chat opaquely before the translucent glass. No unfiltered
        // text or prior foreground/ripple is visible through this plate, while its tint stays live.
        canvas.drawBitmap(sample, null, sampleBounds, samplePaint);
        canvas.restoreToCount(save);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        int width = backdrop.getWidth(), height = backdrop.getHeight();
        if (!capture || width == 0 || height == 0 || (!changed && sourceGlass.getBitmap() != null)) return;
        // Only sample this local stack. Never capture a chat window or the settings page.
        Bitmap sample = Bitmap.createBitmap(Math.max(1, width / 8), Math.max(1, height / 8), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sample);
        canvas.scale((float) sample.getWidth() / width, (float) sample.getHeight() / height);
        canvas.drawColor(color(Theme.key_chat_wallpaper));
        backdrop.draw(canvas);
        Utilities.stackBlurBitmap(sample, liftBlur ? 9 : 6);
        // setBitmap rebuilds its center-crop matrix; install our preview-space scale afterwards.
        sourceGlass.setBitmap(sample);
        sourceGlass.getMatrix().setScale((float) width / sample.getWidth(), (float) height / sample.getHeight());
        factory.invalidateAllLinkedViews();
    }

    private void addReactions(LinearLayout row, int account) {
        MediaDataController media = MediaDataController.getInstance(account);
        var choices = ReactionsContainerLayout.getPreviewReactions(account);
        if (choices.isEmpty()) {
            // The account cache may still be cold on first launch.
            for (String emoji : new String[]{"👍", "❤️", "🔥", "🥰", "👏", "😁", "🤔"}) {
                choices.add(ReactionsLayoutInBubble.VisibleReaction.fromEmojicon(emoji));
            }
        }
        for (var choice : choices) {
            if (row.getChildCount() == 7) break;
            BackupImageView image = new BackupImageView(getContext());
            image.setSize(dp(30), dp(30));
            if (choice.documentId != 0) {
                image.setAnimatedEmojiDrawable(new AnimatedEmojiDrawable(AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES, account, choice.documentId));
            } else if (choice.emojicon != null) {
                var reaction = media.getReactionsMap().get(choice.emojicon);
                Drawable fallback = Emoji.getEmojiDrawable(choice.emojicon);
                if (reaction != null && reaction.select_animation != null) {
                    image.getImageReceiver().setImage(ImageLocation.getForDocument(reaction.select_animation),
                            "60_60_firstframe", null, null, fallback, 0, "tgs", choice, 0);
                } else {
                    image.setImageDrawable(fallback);
                }
            } else {
                continue;
            }
            row.addView(image, createLinear(34, 34, 1f));
        }
    }

    private void bubble(LinearLayout parent, int index, boolean out, String text, int minutesAgo) {
        var cell = samples[index];
        // Keep one inert local cell per line. Menu toggles must not repeatedly construct a
        // chat's image receivers or approximate its selected font, time and status glyphs.
        if (cell == null) {
            var sample = ThemePreviewMessagesCell.createTextSample(sampleAccount, text, out,
                    (int) (System.currentTimeMillis() / 1000L) - minutesAgo * 60);
            cell = new ChatMessageCell(getContext(), sampleAccount, false, null, resources) {
                @Override public int getParentWidth() {
                    return parentWidth > 0 ? parentWidth : super.getParentWidth();
                }
                @Override protected void onMeasure(int w, int h) {
                    int width = MeasureSpec.getSize(w);
                    if (width > 0) {
                        getMessageObject().setEmbeddedSampleWidth(width);
                        setParentViewSize(width, getParent() instanceof android.view.View v ? v.getHeight() : 0);
                    }
                    super.onMeasure(w, h);
                }
                @Override public boolean onTouchEvent(android.view.MotionEvent e) { return false; }
            };
            cell.setFullyDraw(true);
            cell.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            cell.setMessageObject(sample, null, false, false, false);
            samples[index] = cell;
        }
        parent.addView(cell, createLinear(MATCH_PARENT, WRAP_CONTENT));
    }

    private LinearLayout row(int color, int radius) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Theme.createRoundRectDrawable(dp(radius), color));
        return row;
    }

    private ImageView icon(int id) {
        ImageView icon = new ImageView(getContext());
        icon.setScaleType(ImageView.ScaleType.CENTER);
        icon.setImageResource(id);
        icon.setColorFilter(color(Theme.key_actionBarDefaultSubmenuItemIcon));
        return icon;
    }

    private void item(ActionBarPopupWindowLayout menu, int label, int icon) {
        ActionBarMenuSubItem item = new ActionBarMenuSubItem(getContext(), false, false, resources);
        item.setTextAndIcon(getString(label), icon);
        item.setItemHeight(previewStyle.rowHeightDp());
        item.setSelectorColor(Theme.multAlpha(color(Theme.key_actionBarDefaultSubmenuItem), .10f));
        item.setMinimumWidth(dp(MessageMenuStyle.MIN_ROW_WIDTH_DP));
        pressOnly(item, false);
        menu.addView(item, createLinear(MATCH_PARENT, WRAP_CONTENT));
    }
}
