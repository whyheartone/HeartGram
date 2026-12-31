package app.heartgram.settings;

import static org.telegram.ui.ActionBar.Theme.*;

import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;

import org.telegram.ui.ActionBar.Theme;

import app.heartgram.settings.MessagePalette.Bubble;

/** Adjust only the contents of a chat bubble. No mutation of the global theme or shared checkmarks. */
public final class BubbleColors {
    public interface Source extends Theme.ResourcesProvider {
        BubbleColors bubbleColors();
        default boolean useAppLinkPalette() { return isMonet(); }
    }

    /** Match the global chat drawables in settings samples, leaving scoped chat themes alone. */
    public static Theme.ResourcesProvider themePreview(Theme.ResourcesProvider provider) {
        if (provider != null) return provider;
        return new Source() {
            private final BubbleColors colors = new BubbleColors(this);
            @Override public BubbleColors bubbleColors() { return colors; }
            @Override public int getColor(int key) { return Theme.getColor(key); }
            @Override public int getCurrentColor(int key) { return Theme.getCurrentColor(key); }
            @Override public boolean hasGradientService() { return Theme.hasGradientService(); }
        };
    }

    private static final int BODY = 1, DETAIL = 2, LINK = 3;
    private static final byte[] roles = new byte[Theme.colorsCount];

    static {
        role(BODY, key_chat_messageTextIn, key_chat_messageTextOut);
        role(BODY, key_chat_inReplyMessageText, key_chat_outReplyMessageText);
        role(BODY, key_chat_inFileNameText, key_chat_outFileNameText);
        role(BODY, key_chat_inAudioTitleText, key_chat_outAudioTitleText);
        role(BODY, key_chat_inContactNameText, key_chat_outContactNameText);
        role(LINK, key_chat_messageLinkIn, key_chat_messageLinkOut);
        role(LINK, key_chat_inReplyNameText, key_chat_outReplyNameText);
        role(LINK, key_chat_inForwardedNameText, key_chat_outForwardedNameText);
        role(LINK, key_chat_inViaBotNameText, key_chat_outViaBotNameText);
        role(LINK, key_chat_inSiteNameText, key_chat_outSiteNameText);
        role(DETAIL, key_chat_inTimeText, key_chat_outTimeText);
        role(DETAIL, key_chat_inTimeSelectedText, key_chat_outTimeSelectedText);
        role(DETAIL, key_chat_inReplyMediaMessageText, key_chat_outReplyMediaMessageText);
        role(DETAIL, key_chat_inReplyMediaMessageSelectedText, key_chat_outReplyMediaMessageSelectedText);
        role(DETAIL, key_chat_inAudioPerformerText, key_chat_outAudioPerformerText);
        role(DETAIL, key_chat_inAudioPerformerSelectedText, key_chat_outAudioPerformerSelectedText);
        role(DETAIL, key_chat_inAudioDurationText, key_chat_outAudioDurationText);
        role(DETAIL, key_chat_inAudioDurationSelectedText, key_chat_outAudioDurationSelectedText);
        role(DETAIL, key_chat_inFileInfoText, key_chat_outFileInfoText);
        role(DETAIL, key_chat_inFileInfoSelectedText, key_chat_outFileInfoSelectedText);
        role(DETAIL, key_chat_inContactPhoneText, key_chat_outContactPhoneText);
        role(DETAIL, key_chat_inContactPhoneSelectedText, key_chat_outContactPhoneSelectedText);
        roles[key_chat_outSentCheck] = roles[key_chat_outSentCheckSelected] =
                roles[key_chat_outSentCheckRead] = roles[key_chat_outSentCheckReadSelected] = -DETAIL;
    }

    private static void role(int type, int incoming, int outgoing) {
        roles[incoming] = (byte) type;
        roles[outgoing] = (byte) -type;
    }

    private final Theme.ResourcesProvider provider;
    private MessagePalette draft;
    private final LinkInk incomingLink = new LinkInk(), outgoingLink = new LinkInk();

    // Text, caption, URL preview and code paints can all ask for the same link on each draw.
    private static final class LinkInk {
        private Bubble style;
        private int background, profile, ink;

        int resolve(Bubble bubble, int base, int link) {
            if (style != bubble || background != base || profile != link) {
                style = bubble;
                background = base;
                profile = link;
                ink = bubble.linkForeground(base, link);
            }
            return ink;
        }
    }

    public BubbleColors(Theme.ResourcesProvider provider) {
        this.provider = provider;
    }

    void preview(MessagePalette value) {
        draft = value;
    }

    private Bubble style(boolean out) {
        MessagePalette value = draft != null ? draft : ChatAppearance.get();
        if (!value.enabled() || provider.isCompactMode()) return null;
        return value.bubble(out, provider.isMonet());
    }

    public int color(int key, int original) {
        if (key < 0 || key >= roles.length || roles[key] == 0) return original;
        boolean out = roles[key] < 0;
        Bubble bubble = style(out);
        // Stock Monet also uses light outgoing bubbles in dark mode. Leave peer themes,
        // compact chats and an explicit "theme text" selection under their own control.
        if (bubble == null && key == key_chat_messageLinkOut && !provider.isCompactMode()
                && provider instanceof Source source && source.useAppLinkPalette()) {
            bubble = MessagePalette.DEFAULT_BUBBLE;
        }
        if (bubble == null || bubble.usesThemeText()) return original;
        // The first stop alone cannot tell us which ink is readable across a theme gradient.
        if (out && bubble.text() == MessagePalette.TEXT_AUTO && bubble.color() == 0 && bubble.dim() == 0
                && provider.getCurrentColor(key_chat_outBubbleGradient1) != 0) {
            return original | 0xff000000;
        }
        int role = Math.abs(roles[key]);
        int base = bubble.color() != 0 ? bubble.color() : provider.getColor(out ? key_chat_outBubble : key_chat_inBubble);
        if (key == key_chat_messageLinkIn || key == key_chat_messageLinkOut) {
            // AboutLinkCell draws profile URLs with the incoming chat link, not the settings link.
            int profile = out ? provider.getColor(key_chat_messageLinkIn) : original;
            return (out ? outgoingLink : incomingLink).resolve(bubble, base, profile);
        }
        return bubble.foreground(base, original, role == DETAIL, role == LINK);
    }

    private static final class Check {
        Drawable original, tinted;
        int color;
    }
    private final Check[] checks = new Check[6];

    public Drawable check(String key, Drawable original) {
        if (original == null) return null;
        int index = switch (key) {
            case key_drawable_msgOutCheck -> 0;
            case key_drawable_msgOutCheckSelected -> 1;
            case key_drawable_msgOutCheckRead -> 2;
            case key_drawable_msgOutCheckReadSelected -> 3;
            case key_drawable_msgOutHalfCheck -> 4;
            case key_drawable_msgOutHalfCheckSelected -> 5;
            default -> -1;
        };
        if (index < 0) return original;
        Bubble bubble = style(true);
        if (bubble == null || bubble.usesThemeText()) return original;
        int colorKey = index == 0 ? key_chat_outSentCheck : index == 1 ? key_chat_outSentCheckSelected
                : index % 2 == 0 ? key_chat_outSentCheckRead : key_chat_outSentCheckReadSelected;
        int before = provider.getColor(colorKey);
        int color = color(colorKey, before);
        if (color == before) return original;
        Check check = checks[index];
        if (check == null) checks[index] = check = new Check();
        if (check.original != original) {
            Drawable.ConstantState state = original.getConstantState();
            if (state == null) return original;
            check.original = original;
            check.tinted = state.newDrawable().mutate();
            check.color = 0;
        }
        if (check.color != color) {
            check.tinted.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
            check.color = color;
        }
        return check.tinted;
    }
}
