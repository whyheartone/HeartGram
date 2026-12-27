package app.exteraless.appearance;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.text.TextUtils;
import android.util.TypedValue;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.Gravity;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;

import app.heartgram.settings.SettingsLabel;

import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.AndroidUtilities.dp;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

/**
 * Превью закругления аватарок со слайдером «Квадрат ↔ Круг».
 * Порт AvatarCornersPreviewCell из exteraGram.
 */
@SuppressLint("ViewConstructor")
public class AvatarCornersPreviewCell extends FrameLayout {

    public interface OnChanged {
        void run();
    }

    private final FrameLayout preview;
    private final BackupImageView avatar;
    private final AvatarDrawable placeholder = new AvatarDrawable();
    private final AvatarCornersSeekBar seekBar;

    private boolean needDivider;

    public AvatarCornersPreviewCell(Context context, int account, OnChanged onChanged) {
        super(context);
        setWillNotDraw(false);
        setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));

        avatar = new BackupImageView(context);
        avatar.getImageReceiver().setCurrentAccount(account);
        avatar.getImageReceiver().setAvatarCornersApplied(true);
        TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
        if (user != null) {
            placeholder.setInfo(account, user);
            avatar.setForUserOrChat(user, placeholder);
        }
        updateCorners();
        int start = 0, end = AppearanceConfig.AVATAR_CORNERS_MAX;
        seekBar = new AvatarCornersSeekBar(context, value -> {
            AppearanceConfig.avatarCorners.setConfigInt(value);
            updateCorners();
        }, start, end,
                LocaleController.getString(R.string.OEAppearanceAvatarCorners),
                LocaleController.getString(R.string.OEAppearanceAvatarCornersLeft),
                LocaleController.getString(R.string.OEAppearanceAvatarCornersRight));
        if (onChanged != null) seekBar.setOnDragFinished(onChanged::run);
        seekBar.setValue(AppearanceConfig.avatarCorners());
        addView(seekBar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        preview = new FrameLayout(context);
        boolean rtl = LocaleController.isRTL;
        int gravity = (rtl ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL;
        preview.addView(avatar, LayoutHelper.createFrame(56, 56, gravity, 16, 0, 16, 0));
        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);
        String profile = tr("Мой профиль", "My profile");
        String name = user == null ? null : ContactsController.formatName(user.first_name, user.last_name);
        String username = user == null ? null : UserObject.getPublicUsername(user);
        labels.addView(label(TextUtils.isEmpty(name) ? profile : name, true));
        if (!TextUtils.isEmpty(username) || !TextUtils.isEmpty(name)) {
            labels.addView(label(TextUtils.isEmpty(username) ? profile : "@" + username, false),
                    LayoutHelper.createLinear(-1, -2, 0, 3, 0, 0));
        }
        preview.addView(labels, LayoutHelper.createFrame(-1, -2, gravity, rtl ? 14 : 86, 0, rtl ? 86 : 14, 0));
        preview.setBackground(new PreviewBackgroundDrawable());
        addView(preview, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP | Gravity.CENTER, 21, 112, 21, 21));
    }

    private TextView label(String name, boolean title) {
        TextView view = new TextView(getContext());
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, title ? 16 : 14);
        view.setTypeface(title ? AndroidUtilities.bold() : AndroidUtilities.regular());
        view.setTextColor(Theme.getColor(title ? Theme.key_windowBackgroundWhiteBlackText : Theme.key_windowBackgroundWhiteGrayText));
        view.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        view.setMaxLines(1);
        view.setEllipsize(TextUtils.TruncateAt.END);
        SettingsLabel.set(view, name);
        return view;
    }

    private void updateCorners() {
        int corners = AppearanceConfig.getAvatarCorners(dp(56));
        placeholder.setRoundRadius(corners);
        avatar.setRoundRadius(corners);
        avatar.invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateCorners();
        seekBar.setValue(AppearanceConfig.avatarCorners());
    }

    public void setNeedDivider(boolean needDivider) {
        this.needDivider = needDivider;
    }

    @Override
    public void invalidate() {
        super.invalidate();
        if (preview != null) {
            preview.invalidate();
        }
        if (seekBar != null) {
            seekBar.invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (needDivider) {
            canvas.drawLine(LocaleController.isRTL ? 0 : AndroidUtilities.dp(21), getMeasuredHeight() - 1,
                    getMeasuredWidth() - (LocaleController.isRTL ? AndroidUtilities.dp(21) : 0), getMeasuredHeight() - 1,
                    Theme.dividerPaint);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(
                MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(112 + 89 + 21), MeasureSpec.EXACTLY)
        );
    }
}
