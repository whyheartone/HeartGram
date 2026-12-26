package tw.nekomimi.nekogram.ui.components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.view.Gravity;
import android.view.View;
import androidx.core.graphics.ColorUtils;
import app.heartgram.settings.MessageMenuStyle;
import app.exteraless.chats.ChatsConfig;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ScaleStateListAnimator;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import xyz.nextalone.nagram.NaConfig;

@SuppressLint("ViewConstructor")
public class GroupedIconsView extends FrameLayout {

    private final static int OPTION_DELETE = 1;
    private final static int OPTION_FORWARD = 2;
    private final static int OPTION_FORWARD_NOQUOTE = 2011;
    private final static int OPTION_COPY = 3;
    private final static int OPTION_COPY_PHOTO = 150;
    private final static int OPTION_COPY_PHOTO_AS_STICKER = 151;
    private final static int OPTION_COPY_LINK = 22;
    private final static int OPTION_COPY_LINK_PM = 2025;
    private final static int OPTION_REPLY = 8;
    private final static int OPTION_REPLY_PM = 2033;
    private final static int OPTION_EDIT = 12;

    private final Context context;
    private final ChatActivity chatActivity;
    public ActionBarRow linearLayout;

    public GroupedIconsView(Context context, ChatActivity chatActivity, MessageObject messageObject,
                            boolean allowReply, boolean allowReplyPm,
                            boolean allowEdit, boolean allowDelete, boolean allowForward,
                            boolean allowCopy, boolean allowCopyPhoto,
                            boolean allowCopyLink, boolean allowCopyLinkPm, boolean savedFileActions
    ) {
        super(context);

        linearLayout = new ActionBarRow(context);

        this.context = context;
        this.chatActivity = chatActivity;

        List<OptionConfig> options = new ArrayList<>();

        // button 1: reply
        options.add(new OptionConfig(R.drawable.menu_reply, OPTION_REPLY, OPTION_REPLY_PM, allowReply, allowReplyPm));

        if (savedFileActions) {
            if (allowDelete) options.add(new OptionConfig(R.drawable.msg_delete, OPTION_DELETE));
            options.add(new OptionConfig(R.drawable.msg_edit, OPTION_EDIT));
            options.add(new OptionConfig(R.drawable.msg_forward, OPTION_FORWARD, OPTION_FORWARD_NOQUOTE,
                    true, NaConfig.INSTANCE.getShowNoQuoteForward().Bool()));
            for (OptionConfig option : options) {
                if (option.isEnabled) addOption(option);
            }
            return;
        }

        // button 2: copy text > copy photo > copy sticker > copy link
        if (allowCopy) {
            if (!allowCopyPhoto && messageObject != null && messageObject.isPhoto() && messageObject.isWebpage()) {
                options.add(new OptionConfig(R.drawable.msg_copy, OPTION_COPY, OPTION_COPY_PHOTO));
            } else if (allowCopyLink) {
                options.add(new OptionConfig(R.drawable.msg_copy, OPTION_COPY, OPTION_COPY_LINK));
            } else if (allowCopyLinkPm) {
                options.add(new OptionConfig(R.drawable.msg_copy, OPTION_COPY, OPTION_COPY_LINK_PM));
            } else {
                options.add(new OptionConfig(R.drawable.msg_copy, OPTION_COPY));
            }
        } else if (allowCopyPhoto) {
            if (messageObject != null && !messageObject.isSticker()) {
                options.add(new OptionConfig(R.drawable.msg_copy_photo, OPTION_COPY_PHOTO, OPTION_COPY_PHOTO_AS_STICKER));
            } else {
                if (allowCopyLink) {
                    options.add(new OptionConfig(R.drawable.msg_copy_photo, OPTION_COPY_PHOTO, OPTION_COPY_LINK));
                } else if (allowCopyLinkPm) {
                    options.add(new OptionConfig(R.drawable.msg_copy_photo, OPTION_COPY_PHOTO, OPTION_COPY_LINK_PM));
                } else {
                    options.add(new OptionConfig(R.drawable.msg_copy_photo, OPTION_COPY_PHOTO));
                }
            }
        } else if (allowCopyLink && allowDelete) {
            options.add(new OptionConfig(R.drawable.msg_link, OPTION_COPY_LINK));
        } else if (allowCopyLinkPm) {
            options.add(new OptionConfig(R.drawable.msg_link, OPTION_COPY_LINK_PM));
        } else {
            options.add(new OptionConfig(R.drawable.msg_copy, OPTION_COPY, false));
        }

        // button 3: delete > copy photo > copy link
        if (allowDelete) {
            options.add(new OptionConfig(R.drawable.msg_delete, OPTION_DELETE));
        } else if (allowCopy && allowCopyPhoto) {
            options.add(new OptionConfig(R.drawable.msg_copy_photo, OPTION_COPY_PHOTO, OPTION_COPY_PHOTO_AS_STICKER));
        } else {
            options.add(new OptionConfig(R.drawable.msg_link, OPTION_COPY_LINK, allowCopyLink));
        }

        // button 4: edit > forward
        if (allowEdit) {
            options.add(new OptionConfig(R.drawable.msg_edit, OPTION_EDIT));
        } else {
            options.add(new OptionConfig(R.drawable.msg_forward_noquote, OPTION_FORWARD, OPTION_FORWARD_NOQUOTE, allowForward, allowForward && NaConfig.INSTANCE.getShowNoQuoteForward().Bool()));
        }

        if (allowDelete) java.util.Collections.swap(options, 1, 2);
        for (OptionConfig config : options) {
            if (config.isEnabled) addOption(config);
        }
    }

    /** One shared surface. The popup must not decorate its children as separate tiles. */
    public static final class ActionBarRow extends LinearLayout {
        public ActionBarRow(Context context) {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER);
        }
    }

    /** The preview uses the same scrollable menu surface, section break and action-row sizing as chat. */
    public static void appendActions(org.telegram.ui.ActionBar.ActionBarPopupWindow.ActionBarPopupWindowLayout popup,
                                     MessageMenuStyle style, ActionBarRow bar, Theme.ResourcesProvider resources,
                                     boolean glassAvailable) {
        if (bar.getChildCount() == 0) return;
        if (popup.getItemsCount() > 0) {
            if (glassAvailable || style == MessageMenuStyle.MATERIAL) popup.addSectionBreak();
            else popup.addView(new org.telegram.ui.ActionBar.ActionBarPopupWindow.GapView(bar.getContext(), resources),
                    org.telegram.ui.Components.LayoutHelper.createLinear(-1, 8));
        }
        styleActions(style, bar, resources, glassAvailable);
        popup.addView(bar, org.telegram.ui.Components.LayoutHelper.createLinear(-1, -2));
    }

    public static void appendPluginActions(org.telegram.ui.ActionBar.ActionBarPopupWindow.ActionBarPopupWindowLayout popup,
                                           LinearLayout page, MessageMenuStyle style, ActionBarRow bar,
                                           Theme.ResourcesProvider resources, boolean glassAvailable) {
        if (bar.getChildCount() == 0) return;
        styleActions(style, bar, resources, glassAvailable);
        // Only the plugin list should shrink when the page reaches the window limit.
        android.view.View list = page.getChildAt(page.getChildCount() - 1);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) list.getLayoutParams();
        params.weight = 1f;
        page.addView(bar, org.telegram.ui.Components.LayoutHelper.createLinear(-1, -2, 0, 8, 0, 0));
        if (glassAvailable || style == MessageMenuStyle.MATERIAL) popup.setPluginFooter(bar);
    }

    private static void styleActions(MessageMenuStyle style, LinearLayout bar, Theme.ResourcesProvider resources, boolean glassAvailable) {
        boolean round = !style.tiles() || ChatsConfig.messageMenuRoundBar.Bool();
        int fill = Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, resources);
        bar.setMinimumWidth(dp(48 * bar.getChildCount()));
        int outer = dp(round ? 24 : 12);
        if (style.tiles()) {
            fill = ColorUtils.blendARGB(fill, Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, resources), .10f);
        }
        // The live glass popup already draws a separate blurred section for this row.
        if (!glassAvailable) {
            bar.setBackground(Theme.createRoundRectDrawable(outer, fill));
        }
        bar.setClipToOutline(true);
        for (int i = 0; i < bar.getChildCount(); i++) {
            bar.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(0, dp(glassAvailable ? 60 : style.rowHeightDp()), 1f));
        }
    }

    public static boolean useGroupedIcons() {
        return NaConfig.INSTANCE.getGroupedMessageMenu().Bool();
    }

    private void addOption(OptionConfig config) {
        var imageView = new ImageView(context);
        imageView.setPadding(dp(8), dp(8), dp(8), dp(8));
        imageView.setScaleType(ImageView.ScaleType.CENTER);
        imageView.setImageDrawable(Objects.requireNonNull(ContextCompat.getDrawable(context, config.iconResId)).mutate());
        imageView.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        imageView.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_actionBarDefaultSubmenuItemIcon), PorterDuff.Mode.MULTIPLY));
        ScaleStateListAnimator.apply(imageView, .1f, 1.5f);

        int label = switch (config.shortPressOptionId) {
            case OPTION_REPLY -> R.string.Reply;
            case OPTION_DELETE -> R.string.Delete;
            case OPTION_EDIT -> R.string.Edit;
            case OPTION_FORWARD -> R.string.Forward;
            case OPTION_COPY_LINK, OPTION_COPY_LINK_PM -> R.string.CopyLink;
            case OPTION_COPY_PHOTO -> R.string.OEChatsMenuCopyPhoto;
            default -> R.string.Copy;
        };
        imageView.setContentDescription(org.telegram.messenger.LocaleController.getString(label));

        linearLayout.addView(imageView);
        imageView.setOnClickListener(v -> chatActivity.processSelectedOption(config.shortPressOptionId));
        if (config.longPressOptionId != null && config.isLongClickEnabled
                && (config.longPressOptionId != OPTION_COPY_PHOTO_AS_STICKER || NaConfig.INSTANCE.getShowCopyAsSticker().Bool())
                && (config.longPressOptionId != OPTION_COPY_PHOTO || NaConfig.INSTANCE.getShowCopyPhoto().Bool())) {
            imageView.setOnLongClickListener(v -> {
                chatActivity.processSelectedOption(config.longPressOptionId);
                return true;
            });
        }
    }

    private record OptionConfig(int iconResId, int shortPressOptionId, Integer longPressOptionId, boolean isEnabled, boolean isLongClickEnabled) {
        private OptionConfig(int iconResId, int shortPressOptionId) {
            this(iconResId, shortPressOptionId, null, true, false);
        }

        private OptionConfig(int iconResId, int shortPressOptionId, boolean isEnabled) {
            this(iconResId, shortPressOptionId, null, isEnabled, false);
        }

        private OptionConfig(int iconResId, int shortPressOptionId, int longPressOptionId) {
            this(iconResId, shortPressOptionId, longPressOptionId, true, true);
        }
    }
}
