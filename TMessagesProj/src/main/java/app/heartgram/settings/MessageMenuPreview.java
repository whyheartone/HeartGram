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
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import org.telegram.messenger.MediaDataController;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.chat.ViewPositionWatcher;
import org.telegram.utils.glass.source.GlassSourceBitmap;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import app.exteraless.appearance.GlassMenuHelper;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow.ActionBarPopupWindowLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Cells.ThemePreviewMessagesCell;
import org.telegram.ui.Components.EmojiTextView;
import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;

import tw.nekomimi.nekogram.NekoConfig;
import xyz.nextalone.nagram.NaConfig;

final class MessageMenuPreview extends FrameLayout {
    private final Theme.ResourcesProvider resources;
    private final LinearLayout scene;
    private final ImageView wallpaper;
    private Bitmap source;
    private boolean blurred;
    private int panelColor;
    private int sampleAccount = -1;
    private final ChatMessageCell[] samples = new ChatMessageCell[7];
    private final FrameLayout backdrop;
    private MessageMenuStyle previewStyle;
    private final LinearLayout conversation;
    private final GlassSourceBitmap sourceGlass = new GlassSourceBitmap();
    private final BlurredBackgroundDrawableViewFactory factory;
    private boolean capture;

    MessageMenuPreview(Context context, Theme.ResourcesProvider resources) {
        super(context);
        this.resources = resources;
        setLayoutParams(new androidx.recyclerview.widget.RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        FrameLayout card = new FrameLayout(context) {
            @Override protected void onMeasure(int width, int height) {
                // The decorative conversation must not set the row height on the first
                // RecyclerView pass, then collapse when the real menu is laid out.
                measureChildWithMargins(scene, width, 0, height, 0);
                setMeasuredDimension(resolveSizeAndState(scene.getMeasuredWidth(), width, 0),
                        resolveSizeAndState(scene.getMeasuredHeight(), height, 0));
                backdrop.measure(MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY));
            }
        };
        addView(card, createFrame(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP, 12, 6, 12, 8));
        int base = color(Theme.key_windowBackgroundGray);
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TR_BL, new int[] {
                ColorUtils.blendARGB(base, color(Theme.key_chats_actionBackground), .27f), base
        });
        gradient.setCornerRadius(dp(24));
        card.setBackground(gradient);
        card.setClipToOutline(true);
        wallpaper = new ImageView(context) {
            @Override protected void onMeasure(int width, int height) {
                // Only the scene defines the card height. Ignore the wallpaper's intrinsic size.
                setMeasuredDimension(MeasureSpec.getSize(width),
                        MeasureSpec.getMode(height) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(height) : 0);
            }
        };
        wallpaper.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop = new FrameLayout(context);
        card.addView(backdrop, createFrame(MATCH_PARENT, MATCH_PARENT));
        backdrop.addView(wallpaper, createFrame(MATCH_PARENT, MATCH_PARENT));
        conversation = new LinearLayout(context);
        conversation.setOrientation(LinearLayout.VERTICAL);
        conversation.setPadding(dp(10), dp(14), dp(10), 0);
        backdrop.addView(conversation, createFrame(MATCH_PARENT, MATCH_PARENT));
        factory = new BlurredBackgroundDrawableViewFactory(new ViewPositionWatcher(card), card, sourceGlass);
        scene = new LinearLayout(context);
        scene.setOrientation(LinearLayout.VERTICAL);
        scene.setPadding(dp(10), dp(12), dp(10), dp(12));
        card.addView(scene, createFrame(MATCH_PARENT, WRAP_CONTENT));
    }

    private int color(int key) {
        return Theme.getColor(key, resources);
    }

    private void updateWallpaper(boolean blur) {
        Drawable drawable = Theme.getCachedWallpaperNonBlocking();
        Bitmap bitmap = drawable instanceof BitmapDrawable image ? image.getBitmap()
                : drawable instanceof MotionBackgroundDrawable motion ? motion.getBitmap() : null;
        if (bitmap == source && blur == blurred) return;
        source = bitmap;
        blurred = blur;
        wallpaper.setImageDrawable(null);
        if (bitmap == null || bitmap.isRecycled()) return;
        wallpaper.setAlpha(blur ? .65f : .85f);
        if (!blur || (Build.VERSION.SDK_INT >= 26 && bitmap.getConfig() == Bitmap.Config.HARDWARE)) {
            wallpaper.setImageBitmap(bitmap);
            return;
        }
        // Never mutate or blur the shared chat wallpaper.
        Bitmap thumb = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        int x = (bitmap.getWidth() - Math.min(bitmap.getWidth(), bitmap.getHeight())) / 2;
        int y = (bitmap.getHeight() - Math.min(bitmap.getWidth(), bitmap.getHeight())) / 2;
        new Canvas(thumb).drawBitmap(bitmap, new Rect(x, y, bitmap.getWidth() - x, bitmap.getHeight() - y),
                new Rect(0, 0, 96, 96), new Paint(Paint.FILTER_BITMAP_FLAG));
        Utilities.stackBlurBitmap(thumb, 8);
        wallpaper.setImageBitmap(thumb);
    }

    void refresh(int account) {
        scene.removeAllViews();
        if (sampleAccount != account) {
            java.util.Arrays.fill(samples, null);
            sampleAccount = account;
        }
        MessageMenuStyle style = previewStyle = MessageMenuStyle.current();
        boolean elevate = MessageMenuStyle.elevated();
        boolean canBlur = GlassMenuHelper.blurAvailable(account, resources);
        boolean glass = style == MessageMenuStyle.GLASS && canBlur;
        boolean group = NaConfig.INSTANCE.getGroupedMessageMenu().Bool();
        updateWallpaper(elevate && canBlur);
        capture = glass;
        sourceGlass.setBitmap(null);
        conversation.removeAllViews();
        scene.setPadding(dp(10), dp(elevate ? 12 : 102), dp(10), dp(14));
        panelColor = glass ? GlassMenuHelper.panelColor(resources, resources == null ? Theme.isCurrentThemeDark() : resources.isDark())
                : color(Theme.key_actionBarDefaultSubmenuBackground);

        if (!elevate) {
            bubble(conversation, 0, true, tr("Как новое меню?", "How is the new menu?"), 3);
            bubble(conversation, 1, false, tr("Всё в одном месте", "Everything in one place"), 3);
            bubble(conversation, 2, true, tr("А что с реакциями?", "What about reactions?"), 2);
            bubble(conversation, 3, false, tr("Можно выбрать свои", "You can choose your own"), 2);
            bubble(conversation, 4, true, tr("Удобно!", "Nice!"), 1);
            bubble(conversation, 5, false, tr("Попробуй пролистать", "Try scrolling"), 1);
            bubble(conversation, 6, true, tr("Получилось", "It works"), 0);
        }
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
            scene.addView(reactions, createLinear(MATCH_PARENT, 48, Gravity.START, 0, 0, 0, 6));
        }
        if (elevate) bubble(scene, 1, false, tr("Всё в одном месте", "Everything in one place"), 0);
        ActionBarPopupWindowLayout menu = new ActionBarPopupWindowLayout(getContext(), R.drawable.popup_fixed_alert4,
                resources, ActionBarPopupWindowLayout.FLAG_DONT_USE_SCROLLVIEW,
                style.tiles(), style == MessageMenuStyle.SEPARATE);
        // This is a RecyclerView row, not a second vertically scrollable popup:
        // measure complete rows and let the settings screen own the gesture.
        menu.setAnimationEnabled(false);
        if (glass) menu.setBackground(factory.create(menu)
                .setColorProvider(GlassMenuHelper.scrimMenuBackground(resources))
                .setRadius(dp(24)).setPadding(dp(8)).setHasPadding(true));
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
        if (group) {
            var actions = new tw.nekomimi.nekogram.ui.components.GroupedIconsView.ActionBarRow(getContext());
            if (ChatsConfig.messageMenuReply.Bool()) actions.addView(icon(R.drawable.menu_reply));
            if (ChatsConfig.messageMenuDelete.Bool()) actions.addView(icon(R.drawable.msg_delete));
            if (ChatsConfig.messageMenuCopy.Bool()) actions.addView(icon(R.drawable.msg_copy));
            if (ChatsConfig.messageMenuForward.Bool()) actions.addView(icon(R.drawable.msg_forward));
            tw.nekomimi.nekogram.ui.components.GroupedIconsView.appendActions(menu, style, actions, resources, glass);
        }
        if (menu.getItemsCount() > 0) scene.addView(menu, createLinear(WRAP_CONTENT, WRAP_CONTENT, Gravity.START));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        int width = backdrop.getWidth(), height = backdrop.getHeight();
        if (!capture || width == 0 || height == 0 || (!changed && sourceGlass.getBitmap() != null)) return;
        // Only sample the preview. Never capture the settings page or a real conversation.
        Bitmap sample = Bitmap.createBitmap(Math.max(1, width / 8), Math.max(1, height / 8), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sample);
        canvas.scale((float) sample.getWidth() / width, (float) sample.getHeight() / height);
        canvas.drawColor(color(Theme.key_windowBackgroundGray));
        if (Build.VERSION.SDK_INT < 26 || source == null || source.getConfig() != Bitmap.Config.HARDWARE) {
            backdrop.draw(canvas);
        } else {
            // Software Canvas cannot sample a HARDWARE wallpaper. Keep the synthetic
            // message bubbles as the source, not a featureless flat gray rectangle.
            conversation.draw(canvas);
        }
        Utilities.stackBlurBitmap(sample, 6);
        // setBitmap rebuilds its center-crop matrix; install our preview-space scale afterwards.
        sourceGlass.setBitmap(sample);
        sourceGlass.getMatrix().setScale((float) width / sample.getWidth(), (float) height / sample.getHeight());
        factory.invalidateAllLinkedViews();
    }

    private void addReactions(LinearLayout row, int account) {
        MediaDataController media = MediaDataController.getInstance(account);
        java.util.LinkedHashSet<Object> choices = new java.util.LinkedHashSet<>();
        for (var list : java.util.Arrays.asList(media.getTopReactions(), media.getRecentReactions())) {
            if (list == null) continue;
            for (TLRPC.Reaction reaction : list) {
                if (choices.size() >= 7) break;
                if (reaction instanceof TLRPC.TL_reactionCustomEmoji custom) choices.add(custom.document_id);
                else if (reaction instanceof TLRPC.TL_reactionEmoji emoji) choices.add(emoji.emoticon);
            }
        }
        java.util.Collections.addAll(choices, "👍", "❤️", "🔥", "🥰", "👏", "😁", "🤔");
        for (Object choice : choices) {
            if (row.getChildCount() == 7) break;
            if (choice instanceof Long id) {
                BackupImageView image = new BackupImageView(getContext());
                image.setAnimatedEmojiDrawable(new AnimatedEmojiDrawable(AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES, account, id));
                row.addView(image, createLinear(0, 34, 1f));
            } else {
                TextView text = new EmojiTextView(getContext());
                text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 25);
                text.setGravity(Gravity.CENTER);
                text.setSingleLine();
                text.setText((String) choice);
                row.addView(text, createLinear(0, MATCH_PARENT, 1f));
            }
        }
    }

    private void bubble(LinearLayout parent, int index, boolean out, String text, int minutesAgo) {
        var cell = samples[index];
        // Keep one inert local cell per line. Menu toggles must not repeatedly construct a
        // chat's image receivers or approximate its selected font, time and status glyphs.
        if (cell == null || !android.text.TextUtils.equals(cell.getMessageObject().messageText, text)) {
            var sample = ThemePreviewMessagesCell.createTextSample(sampleAccount, text, out,
                    (int) (System.currentTimeMillis() / 1000L) - minutesAgo * 60);
            cell = new ChatMessageCell(getContext(), sampleAccount, false, null, resources) {
                @Override public int getParentWidth() {
                    return parentWidth > 0 ? parentWidth : super.getParentWidth();
                }
                @Override protected void onMeasure(int w, int h) {
                    int width = MeasureSpec.getSize(w);
                    if (width > 0) {
                        sample.setEmbeddedSampleWidth(width);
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
        item.setMinimumWidth(dp(MessageMenuStyle.MIN_ROW_WIDTH_DP));
        item.setClickable(false);
        menu.addView(item, createLinear(MATCH_PARENT, WRAP_CONTENT));
    }
}
