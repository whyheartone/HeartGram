package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getCountryWithFlag;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.ServiceType;
import org.telegram.ui.ActionBar.ServiceFill;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AnimatedEmojiSpan;
import org.telegram.ui.Components.AvatarsDrawable;
import org.telegram.ui.Components.ButtonBounce;
import org.telegram.ui.Components.ColoredImageSpan;
import org.telegram.ui.Components.Text;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.ProfileActivity;

import java.util.ArrayList;
import java.util.Calendar;

public class UserInfoCell extends View implements NotificationCenter.NotificationCenterDelegate {

    private final int currentAccount;
    private final Theme.ResourcesProvider resourcesProvider;
    private final ServiceFill serviceFill;
    private long dialogId;

    private Text title;
    private Text subtitle;
    private Text footer;
    private final ArrayList<Row> rows = new ArrayList<>();
    private Row groupsRow;
    private float rowsKeysWidth;
    private float keyWidth;

    private final RectF fullBounds = new RectF();
    private final ButtonBounce fullBounce = new ButtonBounce(this);

    private final RectF groupsBounds = new RectF();
    private final Drawable groupsRipple;
    private final ButtonBounce groupsBounce = new ButtonBounce(this);
    private final AvatarsDrawable groupsAvatars = new AvatarsDrawable(this, false);
    private final Drawable groupsArrow;
    private int groupsArrowColor = Color.WHITE;
    private MessagesController.CommonChatsList commonChats;

    private float height;
    private float width;

    private class Row {
        public Text key;
        public Text value;
        public boolean avatars;

        public final RectF bounds = new RectF();

        public Row(CharSequence key, CharSequence value, boolean avatars) {
            this.key = new Text(key, 12);
            this.value = new Text(value, 12, AndroidUtilities.bold());
            this.avatars = avatars;
        }

        float height() {
            return Math.max(dp(14), Math.max(key.getHeight(), value.getHeight()));
        }
    }
    private Row addRow(CharSequence key, CharSequence value, boolean withAvatars) {
        if (!rows.isEmpty()) {
            height += dp(7);
        }
        final Row row = new Row(key, value, withAvatars);
        rows.add(row);
        height += row.height();
        rowsKeysWidth = Math.max(rowsKeysWidth, row.key.getCurrentWidth());
        return row;
    }

    public static String displayDate(String date) {
        if (date == null) return "";
        final String[] parts = date.split("\\.", -1);
        if (parts.length != 2) return date;
        final int month, year;
        try {
            month = Integer.parseInt(parts[0]);
            year = Integer.parseInt(parts[1]);
        } catch (NumberFormatException ignored) {
            return date;
        }
        if (month < 1 || month > 12 || year < 1 || year > 9999) return date;

        final Calendar calendar = Calendar.getInstance();
        calendar.set(year, month - 1, 1, 0, 0, 0);
        calendar.set(Calendar.MILLISECOND, 0);

        return LocaleController.formatYearMont(calendar.getTimeInMillis() / 1000L, true);
    }

    public UserInfoCell(Context context, int currentAccount, Theme.ResourcesProvider resourcesProvider) {
        super(context);

        this.currentAccount = currentAccount;
        this.resourcesProvider = resourcesProvider;
        this.serviceFill = new ServiceFill(resourcesProvider);

        groupsRipple = Theme.createRadSelectorDrawable(0x30FFFFFF, 8, 8);
        groupsRipple.setCallback(this);

        groupsAvatars.width = dp(50);
        groupsAvatars.height = dp(13);
        groupsAvatars.drawStoriesCircle = false;
        groupsAvatars.setSize(dp(13));
        groupsAvatars.setAvatarsTextSize(dp(18));

        groupsArrow = context.getResources().getDrawable(R.drawable.msg_mini_forumarrow).mutate();
        groupsArrow.setColorFilter(new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN));
    }

    @Override
    protected boolean verifyDrawable(@NonNull Drawable who) {
        return who == groupsRipple ||  super.verifyDrawable(who);
    }

    public void set(long dialogId, TLGen_PeerSettings settings) {
        this.dialogId = dialogId;

        width = 0;
        height = 0;
        rowsKeysWidth = 0;
        rows.clear();

        height += dp(14);
        title = new Text(DialogObject.getName(dialogId), 14, AndroidUtilities.bold());
        height += title.getHeight() + dp(3);
        subtitle = new Text(getString(ContactsController.getInstance(currentAccount).isContact(dialogId) ? R.string.ContactInfoIsContact : R.string.ContactInfoIsNotContact), 14);
        height += subtitle.getHeight() + dp(11);

        if (settings != null && settings.phone_country != null) {
            addRow(getString(R.string.ContactInfoPhone), getCountryWithFlag(settings.phone_country, 12, R.string.ContactInfoPhoneFragment), false);
        }
        if (settings != null && settings.registration_month != null) {
            addRow(getString(R.string.ContactInfoRegistration), displayDate(settings.registration_month), false);
        }
//        if (settings != null && settings.location_country != null) {
//            addRow(LocaleController.getString(R.string.ContactInfoLocation), countryText(settings.location_country));
//        }

        final TLGen_User user = dialogId < 0 ? null : MessagesController.getInstance(currentAccount).getUser(dialogId);
        final TLGen_UserFull userFull = dialogId < 0 ? null : MessagesController.getInstance(currentAccount).getUserFull(dialogId);
        if (userFull == null && dialogId > 0) {
            MessagesController.getInstance(currentAccount).loadUserInfo(MessagesController.getInstance(currentAccount).getUser(dialogId), true, 0);
        }

        if (userFull != null) {
            commonChats = MessagesController.getInstance(currentAccount).getCommonChats(dialogId);
            final int count = Math.max(userFull.common_chats_count, commonChats.getCount());
            if (count > 0) {
                groupsRow = addRow(getString(R.string.ContactInfoCommonGroups), LocaleController.formatPluralString("Groups", count), true);
                groupsAvatars.setCount(Math.min(3, commonChats.chats.size()));
                for (int i = 0; i < Math.min(3, commonChats.chats.size()); ++i) {
                    groupsAvatars.setObject(i, currentAccount, commonChats.chats.get(i));
                }
                groupsAvatars.commitTransition(true);
            } else {
                commonChats = null;
                groupsRow = null;
            }
        } else {
            commonChats = null;
            groupsRow = null;
        }

        if (footer != null) footer.detach();
        if (user != null && !user.verified && !UserObject.isService(user.id)) {
            if (user.bot_verification_icon != 0) {
                if (userFull != null && userFull.bot_verification != null) {
                    final TLGen_BotVerification verification = userFull.bot_verification;
                    final SpannableStringBuilder sb = new SpannableStringBuilder("i  ");
                    footer = new Text(sb, 12);
                    sb.setSpan(new AnimatedEmojiSpan(verification.icon, footer.getFontMetricsInt()), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.append(MessageObject.formatTextWithEntities(verification.description));
                    footer = new Text(sb, 12).align(Layout.Alignment.ALIGN_CENTER).multiline(5).setMaxWidth(Math.min(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y) * .5f).supportAnimatedEmojis(this);
                    height += dp(12) + footer.getHeight() + dp(15.33f);
                } else {
                    footer = null;
                    height += dp(14);
                }
            } else {
                final SpannableStringBuilder sb = new SpannableStringBuilder("i  ");
                final ColoredImageSpan span = new ColoredImageSpan(R.drawable.filled_info);
                span.setScale(0.55f, -0.55f);
                span.translate(dp(1), dp(-1));
                sb.setSpan(span, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.append(getString(R.string.ContactInfoNotVerified));
                footer = new Text(sb, 12);
                height += dp(12) + footer.getHeight() + dp(15.33f);
            }
        } else {
            footer = null;
            height += dp(14);
        }

        requestLayout();
        invalidate();
    }

    private float groupIconsWidth() {
        int count = commonChats == null ? 0 : Math.min(3, commonChats.chats.size());
        return dp(5) + groupsArrow.getIntrinsicWidth() * .8f + dp(count * 13);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.userInfoDidLoad) {
            if ((long) args[0] == dialogId) {
                set(dialogId, MessagesController.getInstance(currentAccount).getPeerSettings(dialogId));
            }
        } else if (id == NotificationCenter.commonChatsLoaded) {
            if ((long) args[0] == dialogId) {
                commonChats = MessagesController.getInstance(currentAccount).getCommonChats(dialogId);
                final int count = commonChats.getCount();
                if (groupsRow == null || count <= 0) {
                    set(dialogId, MessagesController.getInstance(currentAccount).getPeerSettings(dialogId));
                } else {
                    float previous = groupsRow.height();
                    groupsRow.value.setText(LocaleController.formatPluralString("Groups", count));
                    height += groupsRow.height() - previous;
                    requestLayout();
                    groupsAvatars.setCount(Math.min(3, commonChats.chats.size()));
                    for (int i = 0; i < Math.min(3, commonChats.chats.size()); ++i) {
                        groupsAvatars.setObject(i, currentAccount, commonChats.chats.get(i));
                    }
                    groupsAvatars.commitTransition(true);
                }
                invalidate();
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        NotificationCenter.getInstance(currentAccount).addWeakObserver(this, NotificationCenter.userInfoDidLoad);
        NotificationCenter.getInstance(currentAccount).addWeakObserver(this, NotificationCenter.commonChatsLoaded);
        groupsAvatars.onAttachedToWindow();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.userInfoDidLoad);
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.commonChatsLoaded);
        groupsAvatars.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int available = MeasureSpec.getSize(widthMeasureSpec);
        final int maxWidth = (int) (available * .95f);
        if (title == null || subtitle == null) {
            setMeasuredDimension(available, 0);
            return;
        }
        float valuesWidth = 0;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            valuesWidth = Math.max(valuesWidth, row.value.getCurrentWidth() + (row.avatars ? groupIconsWidth() : 0));
        }
        width = Math.max(Math.max(title.getCurrentWidth(), subtitle.getCurrentWidth()), rowsKeysWidth + dp(7.66f) + valuesWidth);
        if (footer != null && footer.isMultiline()) {
            float previous = footer.getHeight();
            footer.setMaxWidth(Math.max(1, Math.min(available * .5f, maxWidth - dp(32))));
            height += footer.getHeight() - previous;
            width = Math.max(width, footer.getCurrentWidth());
        }
        width = Math.min(width + dp(32), maxWidth);
        float contentWidth = Math.max(0, width - dp(32) - dp(7.66f));
        keyWidth = Math.min(rowsKeysWidth, Math.max(contentWidth * .6f, contentWidth - valuesWidth));
        setMeasuredDimension(available, Math.max(0, (int) Math.ceil(height) + dp(16)));
    }

    public static boolean isEmpty(TLGen_PeerSettings settings) {
        return settings == null || settings.phone_country == null && settings.registration_month == null;
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (title == null || subtitle == null) return;

        final int textColor = Theme.isCompactMode(resourcesProvider) ? Theme.getColor(Theme.key_chat_compact_actionText, resourcesProvider) : Color.WHITE;
        if (groupsArrowColor != textColor) {
            groupsArrow.setColorFilter(new PorterDuffColorFilter(groupsArrowColor = textColor, PorterDuff.Mode.SRC_IN));
        }

        canvas.save();

        float Y = 0;
        final float cx = getWidth() / 2.0f;
        final float l = cx - width / 2.0f;
        fullBounds.set((getWidth() - width) / 2.0f, (getHeight() - height) / 2.0f, (getWidth() + width) / 2.0f, (getHeight() + height) / 2.0f);

        final float s2 = fullBounce.getScale(0.025f);
        canvas.scale(s2, s2, fullBounds.centerX(), fullBounds.centerY());
        setServicePosition();
        canvas.drawRoundRect(fullBounds, dp(16), dp(16), serviceFill.getPaint(ServiceType.ACTION, 1f));

        canvas.translate(0, (getHeight() - height) / 2.0f);
        Y += (getHeight() - height) / 2.0f;
        canvas.translate(0, dp(14));
        Y += dp(14);
        title
            .ellipsize(width - dp(32))
            .draw(canvas, cx - title.getWidth() / 2.0f, title.getHeight() / 2.0f, textColor, 1.0f);
        canvas.translate(0, title.getHeight() + dp(3));
        Y += title.getHeight() + dp(3);
        subtitle
            .ellipsize(width - dp(32))
            .draw(canvas, cx - subtitle.getWidth() / 2.0f, subtitle.getHeight() / 2.0f, textColor, 0.7f);
        canvas.translate(0, subtitle.getHeight() + dp(11));
        Y += subtitle.getHeight() + dp(11);

        for (int i = 0; i < rows.size(); ++i) {
            if (i > 0) {
                canvas.translate(0, dp(7));
                Y += dp(7);
            }
            canvas.save();
            final Row row = rows.get(i);
            final float rowHeight = row.height();
            final float contentWidth = Math.max(0, width - dp(32) - dp(7.66f));
            final float valueX = l + dp(16) + keyWidth + dp(7.66f);
            final float available = contentWidth - keyWidth;
            final float groupWidth = row.avatars ? groupIconsWidth() : 0;
            final float icons = available >= groupWidth + dp(16) ? groupWidth : 0;
            row.key.ellipsize(keyWidth);
            row.key.draw(canvas, l + dp(16) + keyWidth - row.key.getWidth(), rowHeight / 2f, textColor, 0.7f);
            row.value.ellipsize(available - icons);
            row.bounds.set(valueX, Y, valueX + row.value.getWidth() + icons, Y + rowHeight);
            if (groupsRow == row) {
                groupsBounds.set(row.bounds);
                groupsBounds.inset(-dp(4), -dp(2));
                final float s = groupsBounce.getScale(0.025f);
                canvas.scale(s, s, groupsBounds.centerX(), rowHeight / 2f);
                if (groupsRipple != null) {
                    groupsRipple.setBounds((int) groupsBounds.left, (int) (groupsBounds.top - Y), (int) groupsBounds.right, (int) (groupsBounds.bottom - Y));
                    groupsRipple.draw(canvas);
                }
            }
            row.value.draw(canvas, valueX, rowHeight / 2f, textColor, 1.0f);
            if (icons > 0) {
                canvas.save();
                canvas.translate(valueX + row.value.getWidth() + dp(4), (rowHeight - dp(13)) / 2f);
                groupsAvatars.onDraw(canvas);
                canvas.translate(groupsAvatars.getMaxX() + dp(1), dp(13) / 2.0f);
                final float s = 0.8f;
                groupsArrow.setBounds(0, (int) (-groupsArrow.getIntrinsicHeight() * s / 2), (int) (groupsArrow.getIntrinsicWidth() * s), (int) (groupsArrow.getIntrinsicHeight() * s / 2));
                groupsArrow.draw(canvas);
                canvas.restore();
            }
            canvas.restore();
            canvas.translate(0, rowHeight);
            Y += rowHeight;
        }

        if (footer != null) {
            canvas.translate(0, dp(12));
            if (footer.isMultiline()) {
                footer.draw(canvas, cx - footer.getWidth() / 2.0f, 0, textColor, 0.7f);
            } else {
                footer
                    .ellipsize(width - dp(32))
                    .draw(canvas, cx - footer.getWidth() / 2.0f, footer.getHeight() / 2.0f, textColor, 0.7f);
            }
        }

        canvas.restore();
    }

    private float viewTop;
    private int backgroundHeight;

    public void setVisiblePart(float visibleTop, int parentH) {
        if (Math.abs(viewTop - visibleTop) > 0.01f || parentH != backgroundHeight) {
            invalidate();
        }
        backgroundHeight = parentH;
        viewTop = visibleTop;
    }

    public void setServicePosition() {
        setServicePosition(getMeasuredWidth(), backgroundHeight, getX(), viewTop);
    }

    public void setServicePosition(int measuredWidth, int backgroundHeight, float x, float viewTop) {
        serviceFill.setPosition(measuredWidth, backgroundHeight, x, viewTop);
    }

    public boolean hasGradientService() {
        return resourcesProvider != null ? resourcesProvider.hasGradientService() : Theme.hasGradientService();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final boolean groupsHit = groupsRow != null && groupsBounds.contains(event.getX(), event.getY());
        final boolean fullHit = !groupsHit && fullBounds.contains(event.getX(), event.getY());
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            fullBounce.setPressed(fullHit);
            groupsBounce.setPressed(groupsHit);
            groupsRipple.setState(groupsHit ? new int[] { android.R.attr.state_pressed, android.R.attr.state_enabled } : new int[] {});
        } else if (event.getAction() == MotionEvent.ACTION_UP) {
            if (fullBounce.isPressed()) {
                final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
                if (fragment instanceof ChatActivity) {
                    ((ChatActivity) fragment).openThisProfile();
                }
            } else if (groupsBounce.isPressed()) {
                final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
                if (fragment != null) {
                    Bundle args = new Bundle();
                    if (dialogId >= 0) {
                        args.putLong("user_id", dialogId);
                    } else {
                        args.putLong("chat_id", -dialogId);
                    }
                    args.putBoolean("open_common", true);
                    fragment.presentFragment(new ProfileActivity(args));
                }
                invalidate();
            }
            groupsBounce.setPressed(false);
            fullBounce.setPressed(false);
            groupsRipple.setState(new int[] {});
        } else if (event.getAction() == MotionEvent.ACTION_CANCEL) {
            groupsBounce.setPressed(false);
            fullBounce.setPressed(false);
            groupsRipple.setState(new int[] {});
        }
        return groupsBounce.isPressed() || fullBounce.isPressed();
    }

    private boolean animating;

    public boolean animating() {
        return animating;
    }

    public void setAnimating(boolean animating) {
        this.animating = animating;
    }
}
