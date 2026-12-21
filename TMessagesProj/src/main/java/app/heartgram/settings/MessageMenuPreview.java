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

    MessageMenuPreview(Context context, Theme.ResourcesProvider resources) {
        super(context);
        this.resources = resources;
        setLayoutParams(new androidx.recyclerview.widget.RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        FrameLayout card = new FrameLayout(context);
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
        card.addView(wallpaper, createFrame(MATCH_PARENT, MATCH_PARENT));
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
        MessageMenuStyle style = MessageMenuStyle.current();
        boolean elevate = MessageMenuStyle.elevated();
        boolean canBlur = GlassMenuHelper.blurAvailable(account, resources);
        boolean glass = style == MessageMenuStyle.GLASS && canBlur;
        boolean group = NaConfig.INSTANCE.getGroupedMessageMenu().Bool();
        updateWallpaper((elevate || glass) && canBlur);
        panelColor = glass ? GlassMenuHelper.panelColor(resources, resources == null ? Theme.isCurrentThemeDark() : resources.isDark())
                : color(Theme.key_actionBarDefaultSubmenuBackground);

        if (!elevate) addMessage(false);
        if (NaConfig.INSTANCE.getShowReactions().Bool()) {
            LinearLayout reactions = row(panelColor, 24);
            reactions.setPadding(dp(6), 0, dp(6), 0);
            for (String emoji : new String[]{"👍", "💯", "🏆", "😭", "💋", "👌", "❤️"}) {
                TextView text = new EmojiTextView(getContext());
                text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 21);
                text.setGravity(Gravity.CENTER);
                text.setSingleLine();
                text.setText(emoji);
                reactions.addView(text, createLinear(0, MATCH_PARENT, 1f));
            }
            ImageView more = icon(R.drawable.msg_reactions_expand);
            more.setBackground(Theme.createCircleDrawable(dp(26), Theme.multAlpha(color(Theme.key_actionBarDefaultSubmenuItem), .1f)));
            reactions.addView(more, createLinear(26, 26));
            scene.addView(reactions, createLinear(272, 44, Gravity.START, 0, 0, 0, 6));
        }
        if (elevate) addMessage(true);
        ActionBarPopupWindowLayout menu = new ActionBarPopupWindowLayout(getContext(), R.drawable.popup_fixed_alert4,
                resources, ActionBarPopupWindowLayout.FLAG_DONT_USE_SCROLLVIEW, style.tiles(), style == MessageMenuStyle.SEPARATE);
        menu.setAnimationEnabled(false);
        if (glass) menu.setBackground(Theme.createRoundRectDrawable(dp(20), panelColor));
        if (NaConfig.INSTANCE.getShowCopyLink().Bool()) item(menu, R.string.CopyLink, R.drawable.msg_link);
        if (NekoConfig.showDeleteDownloadedFile.Bool()) item(menu, R.string.OEChatsMenuClear, R.drawable.msg_clear);
        if (NaConfig.INSTANCE.getShowCopyPhoto().Bool()) item(menu, R.string.OEChatsMenuCopyPhoto, R.drawable.msg_copy_photo);
        if (NekoConfig.showAddToSavedMessages.Bool()) item(menu, R.string.OEChatsMenuSave, R.drawable.msg_saved);
        if (!group) {
            if (ChatsConfig.messageMenuReply.Bool()) item(menu, R.string.Reply, R.drawable.menu_reply);
            if (ChatsConfig.messageMenuCopy.Bool()) item(menu, R.string.Copy, R.drawable.msg_copy);
            if (ChatsConfig.messageMenuForward.Bool()) item(menu, R.string.Forward, R.drawable.msg_forward);
            if (ChatsConfig.messageMenuDelete.Bool()) item(menu, R.string.Delete, R.drawable.msg_delete);
        }
        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        if (menu.getItemsCount() > 0) panel.addView(menu, createLinear(WRAP_CONTENT, WRAP_CONTENT, Gravity.START));
        if (group) {
            LinearLayout actions = row(panelColor, 24);
            if (ChatsConfig.messageMenuReply.Bool()) actions.addView(icon(R.drawable.menu_reply));
            if (ChatsConfig.messageMenuCopy.Bool()) actions.addView(icon(R.drawable.msg_copy));
            if (ChatsConfig.messageMenuDelete.Bool()) actions.addView(icon(R.drawable.msg_delete));
            if (ChatsConfig.messageMenuForward.Bool()) actions.addView(icon(R.drawable.msg_forward));
            tw.nekomimi.nekogram.ui.components.GroupedIconsView.styleActions(style, actions, resources);
            if (actions.getChildCount() > 0) panel.addView(actions, createLinear(MATCH_PARENT, 48, Gravity.START, 0, menu.getItemsCount() > 0 ? 6 : 0, 0, 0));
        }
        if (panel.getChildCount() > 0) scene.addView(panel, createLinear(WRAP_CONTENT, WRAP_CONTENT, Gravity.START));
    }

    private void addMessage(boolean raised) {
        LinearLayout bubble = row(color(Theme.key_chat_inBubble), 16);
        bubble.setPadding(dp(10), dp(6), dp(10), dp(6));
        bubble.setAlpha(raised ? 1f : .65f);
        bubble.addView(label(tr("Всё под рукой", "Everything in one place"), 14, Theme.key_chat_messageTextIn));
        bubble.addView(label("00:00", 11, Theme.key_chat_inTimeText), createLinear(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM, 6, 0, 0, 0));
        scene.addView(bubble, createLinear(WRAP_CONTENT, WRAP_CONTENT, Gravity.START, 0, 0, 0, 6));
    }

    private TextView label(String text, int size, int key) {
        TextView view = new TextView(getContext());
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setTextColor(color(key));
        SettingsLabel.set(view, text);
        return view;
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
        item.setItemHeight(42);
        item.setMinimumWidth(dp(224));
        item.setClickable(false);
        menu.addView(item, createLinear(MATCH_PARENT, WRAP_CONTENT));
    }
}
