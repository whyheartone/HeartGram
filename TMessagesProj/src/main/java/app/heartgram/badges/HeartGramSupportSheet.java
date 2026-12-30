package app.heartgram.badges;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.CubicBezierInterpolator;

import java.util.Collections;
import java.util.List;

import app.heartgram.HeartGramLabels;
import org.telegram.tlgen.*;

/**
 * Окно «Поддержать HeartGram» (как на ПК): сердце, подпись, три шага (донат, чек, значок) и выбор уровня:
 * обычный значок или крутой (своё эмодзи и подпись). Суммы, курс TON и адресат чека берутся из API.
 */
public final class HeartGramSupportSheet {
    // At 160dp the HeartGram mesh has the same ~98dp visible width as the
    // exteraGram support model. No extra headroom for its surrounding particles.
    private static final int SUPPORT_HEART_DP = 160;
    private static final int SUPPORT_HEADER_DP = 128;

    private HeartGramSupportSheet() {
    }

    private static String tr(String ru, String en) {
        return HeartGramLabels.tr(ru, en);
    }

    public static void show(final BaseFragment fragment, boolean startCool) {
        show(fragment, startCool, 0, false);
    }

    /** previewDocument: эмодзи того, чей значок нажали; 0 - свой значок или сердце. */
    public static void show(final BaseFragment fragment, boolean startCool, long previewDocument) {
        show(fragment, startCool, previewDocument, false);
    }

    /** canEdit: true, когда пользователь открыл свой собственный значок из профиля и может его изменить. */
    public static void show(final BaseFragment fragment, boolean startCool, long previewDocument, boolean canEdit) {
        show(fragment, startCool, previewDocument, canEdit, 0);
    }

    public static void show(final BaseFragment fragment, boolean startCool, long previewDocument, boolean canEdit, int badgeNumber) {
        show(fragment, startCool, previewDocument, canEdit, badgeNumber, Collections.emptyList(), false);
    }

    static void show(final BaseFragment fragment, boolean startCool, long previewDocument, boolean canEdit, int badgeNumber,
                     List<String[]> badgeButtons, boolean fixedSupporter) {
        Activity activity = fragment == null ? null : fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final Context context = activity;
        final BottomSheet sheet = new BottomSheet(context, true, fragment.getResourceProvider());

        final LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(6), dp(20), dp(16));
        ThemeBind.backgroundColor(root, Theme.key_dialogBackground, fragment.getResourceProvider());

        // 3D-сердце HeartGram или кастомный эмодзи поддержавшего.
        final FrameLayout art = new FrameLayout(context);
        final int accentColor = Theme.getColor(Theme.key_featuredStickers_addButton, fragment.getResourceProvider());
        long shown = previewDocument;
        boolean customBadge = !fixedSupporter && shown != 0 && !HeartGramBadges.isDefaultHeartDocument(shown);
        if (customBadge) {
            final HeartGramBadgeSheet.StarsView stars = HeartGramBadgeSheet.createStarsView(context, accentColor, 44, 108);
            art.addView(stars, new FrameLayout.LayoutParams(-1, -1));
            art.addView(HeartGramBadgeSheet.createEmojiView(context, shown, stars::setColor), new FrameLayout.LayoutParams(dp(84), dp(84), Gravity.CENTER));
        } else {
            art.addView(new HeartGramSupportHeartView(context, fragment.getResourceProvider(), dp(SUPPORT_HEART_DP)),
                    new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(SUPPORT_HEART_DP), Gravity.CENTER));
        }
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(
                customBadge ? dp(230) : LinearLayout.LayoutParams.MATCH_PARENT,
                dp(customBadge ? 106 : SUPPORT_HEADER_DP));
        art.setClipChildren(false);
        artLp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(art, artLp);
        root.setClipChildren(false);

        TextView title = text(context, tr("Поддержать ", "Support ") + HeartGramBadges.projectName(), 20, true,
                Theme.getColor(Theme.key_dialogTextBlack), Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-1, -2);
        titleLp.topMargin = dp(2);
        root.addView(title, titleLp);

        if (badgeNumber > 0) HeartGramBadgeSheet.addNumber(root, badgeNumber, fragment.getResourceProvider());

        TextView about = text(context, tr("Донат идёт на развитие клиента. Тем, кто поддержал, выдаётся уникальный значок рядом с именем.",
                "Donations go to the client's development. Supporters get a unique badge next to your name."),
                14, false, Theme.getColor(Theme.key_dialogTextGray2), Gravity.CENTER);
        LinearLayout.LayoutParams aboutLp = new LinearLayout.LayoutParams(-1, -2);
        aboutLp.topMargin = dp(4);
        root.addView(about, aboutLp);

        // переключатель уровня со скользящей пилюлей и плавной сменой текстов на месте
        final boolean[] cool = {startCool};
        final FrameLayout tiersTrack = new FrameLayout(context);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setCornerRadius(dp(20));
        trackBg.setColor(Color.argb(34, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)));
        tiersTrack.setBackground(trackBg);
        tiersTrack.setPadding(dp(3), dp(3), dp(3), dp(3));

        final View tierIndicator = new View(context);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dp(17));
        pillBg.setColor(accentColor);
        tierIndicator.setBackground(pillBg);
        tiersTrack.addView(tierIndicator, new FrameLayout.LayoutParams(0, dp(34), Gravity.START | Gravity.CENTER_VERTICAL));

        final LinearLayout tiers = new LinearLayout(context);
        tiers.setOrientation(LinearLayout.HORIZONTAL);
        final TextView tierBasic = chip(context, tr("Значок", "Badge"));
        final TextView tierCool = chip(context, tr("Изменяемый значок", "Editable badge"));
        tiers.addView(tierBasic, new LinearLayout.LayoutParams(0, dp(34), 1f));
        tiers.addView(tierCool, new LinearLayout.LayoutParams(0, dp(34), 1f));
        tiersTrack.addView(tiers, new FrameLayout.LayoutParams(-1, dp(34)));

        LinearLayout.LayoutParams tiersLp = new LinearLayout.LayoutParams(-1, dp(40));
        tiersLp.topMargin = dp(12);
        root.addView(tiersTrack, tiersLp);

        final LinearLayout steps = new LinearLayout(context);
        steps.setOrientation(LinearLayout.VERTICAL);
        root.addView(steps, new LinearLayout.LayoutParams(-1, -2));

        final String contact = HeartGramBadges.supportContactOrDefault();
        final String step1Basic = tr("Переведите " + HeartGramBadges.priceText(false) + " на любой из реквизитов: они в настройках HeartGram, раздел «Другое».",
                "Send " + HeartGramBadges.priceText(false) + " to any of the options: they are in HeartGram settings, section “Other”.");
        final String step1Cool = tr("Переведите " + HeartGramBadges.priceText(true) + " на любой из реквизитов: они в настройках HeartGram, раздел «Другое».",
                "Send " + HeartGramBadges.priceText(true) + " to any of the options: they are in HeartGram settings, section “Other”.");
        final String step3Basic = tr("Когда платёж проверен, значок появится в вашем профиле и у имени в чатах. Его увидят другие пользователи HeartGram.",
                "Once the payment is checked the badge appears in your profile and next to your name in chats. Other HeartGram users will see it.");
        final String step3Cool = tr("Когда платёж проверен, появится изменяемый значок. Его можно менять: выберите любое эмодзи и свою подпись (жирный текст, ссылки, @username). Другие пользователи HeartGram увидят его у вашего имени.",
                "Once the payment is checked you get an editable badge. You can change it any time: pick any emoji and your own caption (bold text, links, @username). Other HeartGram users see it next to your name.");

        final StepHolder step1 = createStepHolder(context, R.drawable.filter_money, tr("Сделать донат", "Make a donation"), step1Basic, step1Cool, null, true);
        final StepHolder step2 = createStepHolder(context, R.drawable.msg_photos, tr("Отправить чек", "Send the receipt"),
                tr("Пришлите скриншот перевода в личные сообщения %s. Должны быть видны сумма, дата и время.",
                        "Send a screenshot of the transfer in a private message to %s. The amount, date and time must be visible."),
                null, contact, false);
        final StepHolder step3 = createStepHolder(context, R.drawable.msg_reactions2, tr("Получить значок", "Get the badge"), step3Basic, step3Cool, null, false);
        steps.addView(step1.row);
        steps.addView(step2.row);
        steps.addView(step3.row);

        final float[] indicatorPos = {startCool ? 1f : 0f};
        final android.animation.ValueAnimator[] chipAnim = {null};
        final Runnable updateIndicatorGeometry = () -> {
            final float t = indicatorPos[0];
            final int innerW = tiersTrack.getWidth() - tiersTrack.getPaddingLeft() - tiersTrack.getPaddingRight();
            if (innerW > 0) {
                final int halfW = innerW / 2;
                FrameLayout.LayoutParams ilp = (FrameLayout.LayoutParams) tierIndicator.getLayoutParams();
                if (ilp.width != halfW) {
                    ilp.width = halfW;
                    tierIndicator.setLayoutParams(ilp);
                }
                float direction = tiersTrack.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -1f : 1f;
                tierIndicator.setTranslationX(direction * t * halfW);
            }
            final int activeText = Theme.getColor(Theme.key_featuredStickers_buttonText);
            final int inactiveText = Theme.getColor(Theme.key_dialogTextBlack);
            tierBasic.setTextColor(androidx.core.graphics.ColorUtils.blendARGB(activeText, inactiveText, t));
            tierCool.setTextColor(androidx.core.graphics.ColorUtils.blendARGB(inactiveText, activeText, t));
            step1.setMorphProgress(t);
            step3.setMorphProgress(t);
        };
        tiersTrack.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or_, ob) -> updateIndicatorGeometry.run());
        updateIndicatorGeometry.run();

        final ObjectAnimator heartbeat = ObjectAnimator.ofFloat(art, View.SCALE_X, 1f, 1.10f, 1f, 1.05f, 1f);
        heartbeat.setDuration(480);
        heartbeat.setInterpolator(CubicBezierInterpolator.DEFAULT);
        heartbeat.addUpdateListener(a -> art.setScaleY((float) a.getAnimatedValue()));
        art.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                heartbeat.start();
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
                heartbeat.cancel();
            }
        });

        final Runnable animateSwitch = () -> {
            if (chipAnim[0] != null) {
                chipAnim[0].cancel();
            }
            chipAnim[0] = android.animation.ValueAnimator.ofFloat(indicatorPos[0], cool[0] ? 1f : 0f);
            chipAnim[0].setDuration(280);
            chipAnim[0].setInterpolator(org.telegram.ui.Components.CubicBezierInterpolator.EASE_OUT_QUINT);
            chipAnim[0].addUpdateListener(a -> {
                indicatorPos[0] = (float) a.getAnimatedValue();
                updateIndicatorGeometry.run();
            });
            chipAnim[0].start();

            heartbeat.cancel();
            heartbeat.start();
        };
        tierBasic.setOnClickListener(v -> {
            if (cool[0]) {
                cool[0] = false;
                animateSwitch.run();
            }
        });
        tierCool.setOnClickListener(v -> {
            if (!cool[0]) {
                cool[0] = true;
                animateSwitch.run();
            }
        });

        int buttonHeight = dp(50);
        TextView close = text(context, tr("Поддержать", "Support"), 16, true,
                Theme.getColor(Theme.key_featuredStickers_buttonText, fragment.getResourceProvider()), Gravity.CENTER);
        close.setBackground(Theme.createSimpleSelectorRoundRectDrawable((buttonHeight + 1) / 2, accentColor,
                Theme.blendOver(accentColor, 0x33FFFFFF)));
        close.setOnClickListener(v -> {
            sheet.dismiss();
            // способы поддержки лежат в «Другом»: открываем этот экран (если мы уже на нём, просто закрываем окно)
            if (!(fragment instanceof app.exteraless.settings.OpenExteraOtherActivity)) {
                fragment.presentFragment(new app.exteraless.settings.OpenExteraOtherActivity());
            }
        });
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(-1, buttonHeight);
        closeLp.topMargin = dp(12);
        root.addView(close, closeLp);
        HeartGramBadgeSheet.addButtons(root, sheet, badgeButtons);

        TLGen_User selfUser = UserConfig.getInstance(UserConfig.selectedAccount).getCurrentUser();
        HeartGramBadges.Info selfInfo = HeartGramBadges.infoFor(selfUser);
        if ((canEdit || previewDocument == 0) && selfInfo != null && selfInfo.canOfferEdit()) {
            TextView edit = text(context, org.telegram.messenger.LocaleController.getString(R.string.HGBadgeEdit), 15, true,
                    Theme.getColor(Theme.key_featuredStickers_addButton), Gravity.CENTER);
            edit.setPadding(dp(12), dp(12), dp(12), dp(4));
            edit.setOnClickListener(v -> {
                sheet.dismiss();
                HeartGramEditor.open(fragment);
            });
            root.addView(edit, new LinearLayout.LayoutParams(-1, -2));
        }

        app.heartgram.HapticScrollView scroll = new app.heartgram.HapticScrollView(context);
        scroll.addView(root);
        sheet.setCustomView(scroll);
        fragment.showDialog(sheet);
    }

    private static final class StepHolder {
        final LinearLayout row;
        TextView basicBody;
        TextView coolBody;
        final FrameLayout bodyStack;
        float progress;

        StepHolder(LinearLayout row) {
            this.row = row;
            bodyStack = new FrameLayout(row.getContext()) {
                @Override
                protected void onMeasure(int widthSpec, int heightSpec) {
                    super.onMeasure(widthSpec, heightSpec);
                    if (coolBody == null) return;
                    int first = basicBody.getMeasuredHeight();
                    int second = coolBody.getMeasuredHeight();
                    setMeasuredDimension(getMeasuredWidth(), Math.round(first + (second - first) * progress));
                }
            };
        }

        void setMorphProgress(float t) {
            if (coolBody == null || progress == t) return;
            progress = t;
            basicBody.setAlpha(1f - t);
            coolBody.setAlpha(t);
            basicBody.setImportantForAccessibility(t < 0.5f ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            coolBody.setImportantForAccessibility(t >= 0.5f ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            bodyStack.requestLayout();
        }
    }

    private static StepHolder createStepHolder(Context context, int iconRes, String title, String basicText, String coolText, String contact, boolean ton) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(10), 0, 0);
        ImageView icon = new ImageView(context);
        icon.setImageResource(iconRes);
        icon.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_dialogTextBlack), PorterDuff.Mode.SRC_IN));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(28), dp(28));
        iconLp.topMargin = dp(2);
        iconLp.rightMargin = dp(14);
        row.addView(icon, iconLp);

        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(context, title, 16, true, Theme.getColor(Theme.key_dialogTextBlack), Gravity.START));

        StepHolder step = new StepHolder(row);
        TextView basicTv = text(context, "", 14, false, Theme.getColor(Theme.key_dialogTextGray2), Gravity.START);
        basicTv.setPadding(0, dp(2), 0, 0);
        applyBodyText(context, basicTv, basicText, contact, ton);
        step.basicBody = basicTv;
        step.bodyStack.addView(basicTv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        TextView coolTv = null;
        if (coolText != null) {
            coolTv = text(context, "", 14, false, Theme.getColor(Theme.key_dialogTextGray2), Gravity.START);
            coolTv.setPadding(0, dp(2), 0, 0);
            applyBodyText(context, coolTv, coolText, contact, ton);
            coolTv.setAlpha(0f);
            coolTv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            step.coolBody = coolTv;
            step.bodyStack.addView(coolTv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        }
        col.addView(step.bodyStack, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        return step;
    }

    private static void applyBodyText(Context context, TextView text, String body, final String contact, boolean ton) {
        if (!TextUtils.isEmpty(contact)) {
            int at = body.indexOf("%s");
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(body.replace("%s", contact));
            if (at >= 0) {
                sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), at, at + contact.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new android.text.style.ForegroundColorSpan(Theme.getColor(Theme.key_dialogTextBlack)), at, at + contact.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new android.text.style.ClickableSpan() {
                    @Override
                    public void onClick(View widget) {
                        org.telegram.messenger.browser.Browser.openUrl(context, "https://t.me/" + contact.replace("@", ""));
                    }

                    @Override
                    public void updateDrawState(android.text.TextPaint ds) {
                        ds.setUnderlineText(false);
                    }
                }, at, at + contact.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            text.setText(sb);
            text.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        } else if (ton) {
            text.setText(org.telegram.ui.ChannelMonetizationLayout.replaceTON(body, text.getPaint(), 1f, false));
            text.setMovementMethod(null);
        } else {
            text.setText(body);
            text.setMovementMethod(null);
        }
    }

    private static TextView text(Context context, CharSequence value, int sp, boolean bold, int color, int gravity) {
        TextView tv = new org.telegram.ui.Components.EmojiTextView(context);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        tv.setIncludeFontPadding(false);
        tv.setTypeface(AndroidUtilities.regular());
        tv.setGravity(gravity);
        if (bold) {
            tv.setTypeface(AndroidUtilities.bold());
        }
        tv.setText(value);
        return tv;
    }

    private static TextView chip(Context context, String label) {
        return text(context, label, 14, true, Theme.getColor(Theme.key_dialogTextBlack), Gravity.CENTER);
    }
}
