package app.heartgram.badges;

import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.ColoredImageSpan;
import org.telegram.ui.Components.EmojiTextView;
import org.telegram.ui.Components.Premium.GLIcon.GLIconRenderer;
import org.telegram.ui.Components.Premium.GLIcon.GLIconTextureView;
import org.telegram.ui.Components.Premium.GLIcon.Icon3D;
import org.telegram.ui.Components.Premium.StarParticlesView;

import java.util.List;

/**
 * Окно значка: сердце на фоне мерцающих звёзд, номер, кто это, подпись владельца значка и кнопка.
 */
public final class HeartGramBadgeSheet {

    private HeartGramBadgeSheet() {
    }

    static boolean opensSupport(BaseFragment fragment, TLObject peer, HeartGramBadges.Info info) {
        return "supporter".equals(info.kind) && TextUtils.isEmpty(info.text)
                && !(peer instanceof TLRPC.User user && user.id == fragment.getUserConfig().getClientUserId());
    }

    public static boolean show(final BaseFragment fragment, TLObject peer) {
        Activity activity = fragment == null ? null : fragment.getParentActivity();
        HeartGramBadges.Info info = HeartGramBadges.infoFor(peer);
        long document = HeartGramBadges.documentFor(peer);
        if (activity == null || info == null || document == 0) {
            return false;
        }
        boolean isSelf = peer instanceof TLRPC.User user && user.id == fragment.getUserConfig().getClientUserId();
        boolean supporter = "supporter".equals(info.kind);
        List<String[]> buttons = HeartGramBadges.buttonsFor(peer, info);
        if (opensSupport(fragment, peer, info)) {
            HeartGramSupportSheet.show(fragment, false, document, false, info.number, buttons, info.fixedSupporter());
            return true;
        }
        Theme.ResourcesProvider provider = fragment.getResourceProvider();
        int background = Theme.getColor(Theme.key_dialogBackground, provider);
        int accent = Theme.getColor(Theme.key_featuredStickers_addButton, provider);
        int ink = Theme.getColor(Theme.key_dialogTextBlack, provider);
        final Context context = activity;
        final BottomSheet sheet = new BottomSheet(context, false, fragment.getResourceProvider());

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(4), dp(16), dp(12));
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(background);

        FrameLayout art = new FrameLayout(context);
        boolean showHeart3d = supporter && (info.fixedSupporter() || !HeartGramBadges.isCustomEmoji(peer));
        if (showHeart3d) {
            art.addView(new HeartGramSupportHeartView(context, provider, dp(118)),
                    new FrameLayout.LayoutParams(-1, dp(118), Gravity.CENTER));
        } else {
            final StarsView stars = new StarsView(context, 39, 105);
            // звёзды появляются, когда цвет эмодзи уже известен (иначе они сначала в цвете темы, потом перекрашиваются)
            stars.setAlpha(0f);
            final Integer knownColor = EmojiColor.cachedFor(document);
            if (knownColor != null) {
                // цвет этого эмодзи уже считали (в списке чатов, профиле): звёзды сразу нужного цвета и без задержки
                stars.setColor(knownColor);
            } else {
                stars.postDelayed(stars::showNow, 900);
            }
            art.addView(stars, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            art.addView(new EmojiView(context, document, stars::setColor), new FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER));
        }
        root.addView(art, new LinearLayout.LayoutParams(-1, dp(showHeart3d ? 118 : 108)));

        // Only a role from the badge registry gets the seal. A caption cannot opt in.
        boolean developer = "developer".equals(info.kind);
        if (developer || supporter || TextUtils.isEmpty(info.text)) {
            CharSequence heading = supporter && TextUtils.isEmpty(info.text)
                    ? tr("За поддержку " + info.project, "Supporting " + info.project) : title(info);
            addHeading(root, heading, developer, ink, provider);
        }
        if (info.number > 0) addNumber(root, info.number, provider);

        if (!TextUtils.isEmpty(info.text)) {
            TextView caption = text(context, HeartGramMarkup.render(context, info.text), 15, false, ink);
            org.telegram.messenger.NotificationCenter.listenEmojiLoading(caption);
            preloadCaptionEmoji(caption);
            caption.setSingleLine(false);
            caption.setMovementMethod(LinkMovementMethod.getInstance());
            caption.setLinkTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteLinkText, provider));
            caption.setPadding(dp(10), dp(3), dp(10), dp(3));
            caption.setLineSpacing(dp(2), 1f);
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                caption.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.topMargin = dp(8);
            root.addView(caption, params);
        }

        addButtons(root, sheet, buttons);
        TextView button = text(context, LocaleController.getString(R.string.HGBadgeOk),
                16, true, Theme.getColor(Theme.key_featuredStickers_buttonText, provider));
        button.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(24), accent,
                Theme.blendOver(accent, 0x33FFFFFF)));
        button.setOnClickListener(v -> sheet.dismiss());
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, dp(48));
        ll.topMargin = dp(16);
        root.addView(button, ll);

        if (isSelf && info.canOfferEdit()) {
            TextView edit = text(context, LocaleController.getString(R.string.HGBadgeEdit), 15, true,
                    Theme.getColor(Theme.key_featuredStickers_addButton));
            edit.setMinHeight(dp(48));
            edit.setOnClickListener(v -> {
                sheet.dismiss();
                HeartGramEditor.open(fragment);
            });
            root.addView(edit, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }

        app.heartgram.HapticScrollView scroll = new app.heartgram.HapticScrollView(context);
        scroll.addView(root);
        sheet.setCustomView(scroll);
        fragment.showDialog(sheet);
        return true;
    }

    static void addButtons(LinearLayout root, BottomSheet sheet, List<String[]> buttons) {
        Context context = root.getContext();
        for (final String[] extra : buttons) {
            TextView eb = text(context, extra[0], 16, true, Theme.getColor(Theme.key_featuredStickers_buttonText));
            eb.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(24), Theme.getColor(Theme.key_featuredStickers_addButton),
                    Theme.blendOver(Theme.getColor(Theme.key_featuredStickers_addButton), 0x33FFFFFF)));
            eb.setOnClickListener(v -> {
                sheet.dismiss();
                org.telegram.messenger.browser.Browser.openUrl(context, extra[1]);
            });
            eb.setMinHeight(dp(48));
            eb.setPadding(dp(16), dp(10), dp(16), dp(10));
            LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            el.topMargin = dp(12);
            root.addView(eb, el);
        }
    }

    static void addNumber(LinearLayout root, int number, Theme.ResourcesProvider provider) {
        int base = Theme.getColor(Theme.key_dialogBackground, provider);
        int accent = Theme.getColor(Theme.key_featuredStickers_addButton, provider);
        int label = Theme.getColor(Theme.key_dialogTextBlack, provider);
        TextView chip = text(root.getContext(), LocaleController.formatString(R.string.HGBadgeNumber, number),
                13, true, ColorUtils.blendARGB(label, accent, .35f));
        chip.setPadding(dp(10), dp(4), dp(10), dp(4));
        chip.setBackground(Theme.createRoundRectDrawable(dp(16), ColorUtils.blendARGB(base, accent, .13f)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(7);
        root.addView(chip, lp);
    }

    private static void addHeading(LinearLayout root, CharSequence label, boolean developer,
                                   int ink, Theme.ResourcesProvider provider) {
        Context context = root.getContext();
        TextView title = text(context, label, 20, true, ink);
        if (developer) {
            // The span uses square bounds. The legacy verified pair can be replaced
            // by a 15 × 16 icon pack, which flattens both the seal and the tick.
            Drawable badge = context.getDrawable(R.drawable.verified2_bg).mutate();
            Drawable check = context.getDrawable(R.drawable.verified2_fg).mutate();
            badge.setTint(Theme.getColor(Theme.key_featuredStickers_addButton, provider));
            check.setTint(Theme.getColor(Theme.key_featuredStickers_buttonText, provider));
            LayerDrawable seal = new LayerDrawable(new Drawable[]{badge, check});
            ColoredImageSpan span = new ColoredImageSpan(seal, ColoredImageSpan.ALIGN_CENTER);
            span.recolorDrawable = false;
            Paint.FontMetricsInt metrics = title.getPaint().getFontMetricsInt();
            span.setSize(Math.max(1, Math.min(Math.round(title.getTextSize()), metrics.descent - metrics.ascent)));
            SpannableStringBuilder heading = new SpannableStringBuilder(label).append("\u00a0\ufffc");
            heading.setSpan(span, heading.length() - 1, heading.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            title.setText(heading);
            title.setContentDescription(label);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(5);
        root.addView(title, lp);
    }

    static CharSequence title(HeartGramBadges.Info info) {
        String project = info.project;
        switch (info.kind) {
            case "developer":
                return LocaleController.formatString(info.owner ? R.string.HGBadgeCreator : R.string.HGBadgeDeveloper, project);
            case "official":
                return LocaleController.formatString(R.string.HGBadgeOfficial, project);
            case "supporter":
                return LocaleController.formatString(R.string.HGBadgeSupporter, project);
            default:
                return LocaleController.formatString(R.string.HGBadgeClient, project);
        }
    }

    private static final android.graphics.Path starPath = new android.graphics.Path();

    /** Четырёхлучевая искорка (✦). */
    static void drawStar(Canvas canvas, float cx, float cy, float r, Paint paint) {
        android.graphics.Path p = starPath;
        p.reset();
        float k = r * 0.18f;
        p.moveTo(cx, cy - r);
        p.quadTo(cx + k, cy - k, cx + r, cy);
        p.quadTo(cx + k, cy + k, cx, cy + r);
        p.quadTo(cx - k, cy + k, cx - r, cy);
        p.quadTo(cx - k, cy - k, cx, cy - r);
        p.close();
        canvas.drawPath(p, paint);
    }

    // Warm only the emoji in the visible caption, before its first draw.
    static void preloadCaptionEmoji(TextView caption) {
        if (!(caption.getText() instanceof android.text.Spanned text)) return;
        for (org.telegram.messenger.Emoji.EmojiSpan span : text.getSpans(0, text.length(), org.telegram.messenger.Emoji.EmojiSpan.class)) {
            if (span.getDrawable() instanceof org.telegram.messenger.Emoji.EmojiDrawable emoji) emoji.preload();
        }
    }

    private static TextView text(Context context, CharSequence value, int sp, boolean bold, int color) {
        TextView tv = new EmojiTextView(context);
        tv.setTypeface(bold ? org.telegram.messenger.AndroidUtilities.bold() : org.telegram.messenger.AndroidUtilities.regular());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setIncludeFontPadding(false);
        tv.setTextColor(color);
        tv.setGravity(Gravity.CENTER);
        // Emoji spans use the final font metrics, including the active custom typeface.
        tv.setText(value);
        return tv;
    }

    /** Анимированный эмодзи значка для других окон (например, «Поддержите разработку»). */
    public static android.view.View createEmojiView(Context context, long documentId) {
        return new EmojiView(context, documentId, color -> {
        });
    }

    public static android.view.View createEmojiView(Context context, long documentId, java.util.function.IntConsumer onColor) {
        return new EmojiView(context, documentId, onColor != null ? onColor : color -> {
        });
    }

    /** Интерактивная 3D-модель сердца HeartGram (адаптивная под тему пользователя). */
    public static GLIconTextureView createHeart3DView(Context context, StarParticlesView stars) {
        return createHeart3DView(context, stars, null);
    }

    public static GLIconTextureView createHeart3DView(Context context, StarParticlesView stars, Theme.ResourcesProvider resourcesProvider) {
        GLIconTextureView view = new GLIconTextureView(context, GLIconRenderer.DIALOG_STYLE, Icon3D.TYPE_HEART) {
            @Override
            protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                setPaused(false);
            }

            @Override
            protected void onDetachedFromWindow() {
                super.onDetachedFromWindow();
                setPaused(true);
            }
        };
        int accent = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider);
        Bitmap bg = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bg);
        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setShader(new android.graphics.LinearGradient(
                0f, 0f, 64f, 64f,
                ColorUtils.blendARGB(accent, 0xFFFFFFFF, 0.30f),
                ColorUtils.blendARGB(accent, 0xFF000000, 0.25f),
                android.graphics.Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, 64, 64, bgPaint);
        view.setBackgroundBitmap(bg);
        view.mRenderer.customColor1 = ColorUtils.blendARGB(accent, 0xFFFFFFFF, 0.22f);
        view.mRenderer.customColor2 = ColorUtils.blendARGB(accent, 0xFF000000, 0.26f);
        view.mRenderer.updateColors();
        if (stars != null) {
            view.setStarParticlesView(stars);
        }
        view.startEnterAnimation(0, 120);
        return view;
    }

    /** Эмодзи значка крупно, анимированное. */
    private static final class EmojiView extends View {
        private final AnimatedEmojiDrawable drawable;
        private final java.util.function.IntConsumer onColor;
        private boolean attached, tinted, sampling;
        private int frames;

        EmojiView(Context context, long documentId, java.util.function.IntConsumer onColor) {
            super(context);
            this.onColor = onColor;
            drawable = AnimatedEmojiDrawable.make(UserConfig.selectedAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_LARGE_140, documentId);
        }

        /** Цвет звёзд по эмодзи (общий расчёт с кешем); false, пока кадр не загрузился. */
        private boolean computeColor() {
            Integer color = EmojiColor.of(drawable);
            if (color == null) {
                return false;
            }
            onColor.accept(color);
            return true;
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attached = true;
            drawable.addView(this);
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            attached = false;
            drawable.removeView(this);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            drawable.setBounds(0, 0, getWidth(), getHeight());
            if (sampling) {
                drawable.draw(canvas);
                return;
            }
            // силуэт цвета фона под эмодзи: звёзды уходят за значок и не просвечивают сквозь прозрачные места
            int bg = Theme.getColor(Theme.key_dialogBackground);
            float[] m = {
                    0, 0, 0, 0, android.graphics.Color.red(bg),
                    0, 0, 0, 0, android.graphics.Color.green(bg),
                    0, 0, 0, 0, android.graphics.Color.blue(bg),
                    0, 0, 0, 12, 0};
            drawable.setColorFilter(new android.graphics.ColorMatrixColorFilter(m));
            drawable.draw(canvas);
            drawable.setColorFilter(null);
            boolean colorable = drawable.canOverrideColor();
            if (colorable) {
                drawable.setColorFilter(new android.graphics.PorterDuffColorFilter(
                        Theme.getColor(Theme.key_featuredStickers_addButton), android.graphics.PorterDuff.Mode.SRC_IN));
                // эмодзи подстраивается под тему телефона, звёзды берут тот же цвет
                if (!tinted) {
                    tinted = true;
                    onColor.accept(Theme.getColor(Theme.key_featuredStickers_addButton));
                }
            }
            drawable.draw(canvas);
            if (colorable) {
                drawable.setColorFilter(null);
            }
            if (!tinted && ++frames % 2 == 0 && frames < 2 * 400) {
                tinted = computeColor();
            }
        }
    }

    /** Создаёт слой мерцающих звёзд вокруг центрального значка/сердца. */
    static StarsView createStarsView(Context context, int color, int excludeDp, int rectDp) {
        StarsView view = new StarsView(context, excludeDp, rectDp);
        view.setColor(color);
        return view;
    }

    /** Звёзды Telegram позади значка: летают строго снаружи; цвет подстраивается под эмодзи или тему. */
    static final class StarsView extends org.telegram.ui.Components.Premium.StarParticlesView {
        private final Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int excludeDp;
        private final int rectDp;

        StarsView(Context context) {
            this(context, 48, 126);
        }

        StarsView(Context context, int excludeDp, int rectDp) {
            super(context, 46);
            this.excludeDp = excludeDp;
            this.rectDp = rectDp;
            tint.setColorFilter(new android.graphics.PorterDuffColorFilter(
                    Theme.getColor(Theme.key_featuredStickers_addButton), android.graphics.PorterDuff.Mode.SRC_IN));
            drawable.overridePaint = tint;
            drawable.speedScale = 1.15f;
            drawable.isCircle = true;
            drawable.startFromCenter = true;
            drawable.excludeRadius = dp(excludeDp);
        }

        private boolean shown;

        void setColor(int color) {
            tint.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
            invalidate();
            showNow();
        }

        /** Плавно показывает звёзды (один раз). */
        void showNow() {
            if (shown) {
                return;
            }
            shown = true;
            animate().alpha(1f).setDuration(350).start();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            final float ex = dp(Math.max(20, excludeDp - 6));
            drawable.excludeRect.set(w / 2f - ex, h / 2f - ex, w / 2f + ex, h / 2f + ex);
        }

        @Override
        protected int getStarsRectWidth() {
            return dp(rectDp);
        }
    }
}
