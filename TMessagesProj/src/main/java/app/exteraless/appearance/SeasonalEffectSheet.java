package app.exteraless.appearance;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.FireworksEffect;
import org.telegram.ui.Components.SeekBarView;

import app.heartgram.HeartGramPrefs;
import app.heartgram.settings.ChatWallpaperPreview;
import tw.nekomimi.nekogram.config.ConfigItem;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static app.heartgram.HeartGramLabels.tr;
import static org.telegram.messenger.AndroidUtilities.dp;

public final class SeasonalEffectSheet extends LinearLayout {
    private final Theme.ResourcesProvider resources;
    private final SeasonalMotion.Zone zone;
    private final boolean header;
    private final SeasonalMotion[] edits = new SeasonalMotion[SeasonalEffect.values().length];
    private final TextView[] buttons;
    private final TextView reset, holidayHint, disabledHint, season, spreadHint;
    private final Preview preview;
    private android.app.Dialog fullPreview;
    private final Control angle, amount, spread;
    private int selected;
    private SeasonalEffect current;

    public static void show(BaseFragment owner, SeasonalMotion.Zone zone, ConfigItem setting, Runnable changed) {
        Context context = owner.getParentActivity();
        if (context == null) return;
        SeasonalEffectSheet content = new SeasonalEffectSheet(context, owner.getResourceProvider(), zone, setting.Int());
        BottomSheet sheet = new BottomSheet.Builder(context, true, owner.getResourceProvider())
                .setCustomView(content).create();
        sheet.setCanDismissWithSwipe(false);
        TextView apply = content.text(tr("Применить", "Apply"), 16, true, Theme.key_featuredStickers_buttonText);
        content.styleButton(apply, true);
        apply.setOnClickListener(v -> {
            content.save();
            setting.setConfigInt(content.selected);
            sheet.dismiss();
            changed.run();
        });
        content.addView(apply, MATCH_PARENT, WRAP_CONTENT);
        owner.showDialog(sheet);
    }

    private SeasonalEffectSheet(Context context, Theme.ResourcesProvider resources, SeasonalMotion.Zone zone, int value) {
        super(context);
        this.resources = resources;
        this.zone = zone;
        header = zone == SeasonalMotion.Zone.HEADER;
        setOrientation(VERTICAL);
        setPadding(dp(16), 0, dp(16), dp(12));
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setNestedScrollingEnabled(true);
        addView(scroll, new LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1));
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(VERTICAL);
        body.setPadding(0, 0, 0, dp(12));
        scroll.addView(body, MATCH_PARENT, WRAP_CONTENT);

        LinearLayout title = new LinearLayout(context);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.addView(text(SeasonalEffect.title(zone.key), 20, true, Theme.key_windowBackgroundWhiteBlackText),
                new LayoutParams(0, WRAP_CONTENT, 1));
        reset = text(tr("Сбросить", "Reset"), 15, true, Theme.key_windowBackgroundWhiteBlueText4);
        reset.setGravity(Gravity.CENTER);
        reset.setMinHeight(dp(48));
        reset.setPadding(dp(8), 0, dp(8), 0);
        reset.setBackground(Theme.createRadSelectorDrawable(color(Theme.key_listSelector), 14, 14));
        reset.setOnClickListener(v -> {
            edits[current.ordinal()] = SeasonalMotion.defaults(current);
            bindMotion();
        });
        title.addView(reset, WRAP_CONTENT, WRAP_CONTENT);
        body.addView(title, MATCH_PARENT, WRAP_CONTENT);
        preview = new Preview(context);
        FrameLayout sample = new FrameLayout(context);
        sample.addView(preview, MATCH_PARENT, MATCH_PARENT);
        TextView expand = overlayLabel(tr("На весь экран", "Full screen"));
        FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        badge.setMargins(dp(10), 0, dp(10), dp(10));
        sample.addView(expand, badge);
        season = overlayLabel("");
        FrameLayout.LayoutParams seasonParams = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP | Gravity.START);
        seasonParams.setMargins(dp(10), dp(10), dp(10), 0);
        sample.addView(season, seasonParams);
        sample.setContentDescription(expand.getText());
        sample.setOnClickListener(v -> showFullPreview());
        LayoutParams previewParams = new LayoutParams(MATCH_PARENT, dp(144));
        previewParams.setMargins(0, dp(6), 0, dp(10));
        body.addView(sample, previewParams);

        String[] labels = SeasonalEffect.labels(header);
        buttons = new TextView[labels.length];
        int columns = context.getResources().getConfiguration().screenWidthDp < 340 ? 2 : 3;
        LinearLayout row = null;
        SeasonalEffect initial = SeasonalEffect.choice(header, value);
        int cell = 0;
        for (SeasonalEffect effect : new SeasonalEffect[]{SeasonalEffect.OFF, SeasonalEffect.AUTO,
                SeasonalEffect.HOLIDAYS, SeasonalEffect.SNOW, SeasonalEffect.RAIN, SeasonalEffect.GLASS, SeasonalEffect.SAKURA,
                SeasonalEffect.LEAVES, SeasonalEffect.FIREFLIES, SeasonalEffect.FIREWORKS}) {
            int index = effect.index(header);
            if (index < 0) continue;
            if (cell++ % columns == 0) {
                row = new LinearLayout(context);
                body.addView(row, MATCH_PARENT, WRAP_CONTENT);
            }
            if (effect == initial) selected = index;
            TextView button = buttons[index] = text(labels[index], 14, false, Theme.key_windowBackgroundWhiteBlackText);
            button.setOnClickListener(v -> select(index));
            LayoutParams params = new LayoutParams(0, MATCH_PARENT, 1);
            params.setMargins(dp(2), dp(2), dp(2), dp(2));
            row.addView(button, params);
        }
        // Measure the largest set of controls at the user's actual font and screen width.
        // INVISIBLE preserves that measurement without exposing inactive sliders to input.
        FrameLayout panel = new FrameLayout(context);
        body.addView(panel, MATCH_PARENT, WRAP_CONTENT);
        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(VERTICAL);
        panel.addView(controls, MATCH_PARENT, WRAP_CONTENT);
        holidayHint = panelHint(panel, tr("В праздники анимация включается автоматически. Настроить её можно в самом эффекте.",
                "Holiday animations use the settings of the corresponding effect."));
        disabledHint = panelHint(panel, tr("Эффект выключен", "Effect disabled"));
        controls.addView(angle = new Control(tr("Угол", "Angle"), -60, 60, "°"));
        controls.addView(amount = new Control(tr("Количество", "Amount"), 25, 200, "%"));
        controls.addView(spread = new Control(tr("Разброс капель", "Drop spread"), 0, 100, "%"));
        spreadHint = text(tr("Чем меньше разброс, тем ближе капли друг к другу.",
                "Lower the spread to bring drops closer together."), 14, false, Theme.key_windowBackgroundWhiteGrayText);
        spreadHint.setPadding(dp(4), 0, dp(4), dp(4));
        controls.addView(spreadHint, MATCH_PARENT, WRAP_CONTENT);
        select(selected);
    }

    private TextView panelHint(FrameLayout panel, String message) {
        TextView label = text(message, 14, false, Theme.key_windowBackgroundWhiteGrayText);
        label.setGravity(Gravity.CENTER);
        label.setPadding(dp(12), dp(10), dp(12), dp(10));
        panel.addView(label, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER));
        return label;
    }

    private int color(int key) {
        return Theme.getColor(key, resources);
    }

    private TextView text(String title, int size, boolean bold, int key) {
        TextView view = new TextView(getContext());
        view.setText(title);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setTypeface(bold ? AndroidUtilities.bold() : AndroidUtilities.regular());
        view.setIncludeFontPadding(false);
        view.setTextColor(color(key));
        return view;
    }

    private void styleButton(TextView button, boolean active) {
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setPadding(dp(4), dp(6), dp(4), dp(6));
        button.setTextColor(color(active ? Theme.key_featuredStickers_buttonText : Theme.key_windowBackgroundWhiteBlackText));
        button.setBackground(Theme.createRadSelectorDrawable(
                color(active ? Theme.key_featuredStickers_addButton : Theme.key_windowBackgroundGray),
                color(Theme.key_listSelector), 16, 16));
    }

    private void select(int index) {
        selected = index;
        for (int i = 0; i < buttons.length; i++) {
            styleButton(buttons[i], i == index);
            buttons[i].setSelected(i == index);
        }
        SeasonalEffect choice = SeasonalEffect.choice(header, index);
        current = choice.resolve();
        boolean holiday = choice == SeasonalEffect.HOLIDAYS;
        boolean adjustable = !holiday && current != SeasonalEffect.OFF;
        reset.setVisibility(adjustable ? VISIBLE : INVISIBLE);
        angle.setVisibility(adjustable ? VISIBLE : INVISIBLE);
        amount.setVisibility(adjustable ? VISIBLE : INVISIBLE);
        spread.setVisibility(adjustable && (current == SeasonalEffect.RAIN || current == SeasonalEffect.GLASS) ? VISIBLE : INVISIBLE);
        spreadHint.setVisibility(spread.getVisibility());
        holidayHint.setVisibility(holiday ? VISIBLE : INVISIBLE);
        disabledHint.setVisibility(choice == SeasonalEffect.OFF ? VISIBLE : INVISIBLE);
        season.setVisibility(choice == SeasonalEffect.AUTO ? VISIBLE : INVISIBLE);
        if (holiday) {
            current = choice.backgroundEffect();
        } else if (choice == SeasonalEffect.AUTO) {
            season.setText(tr("Сейчас", "Current season") + " · " + current.label());
        }
        bindMotion();
    }

    private void bindMotion() {
        SeasonalMotion motion = edits[current.ordinal()];
        if (motion == null) motion = SeasonalMotion.get(zone, current);
        angle.bind(motion.angle);
        amount.bind(motion.amount);
        spread.bind(motion.spread);
        preview.bind(current, motion);
    }

    private void save() {
        SharedPreferences.Editor editor = HeartGramPrefs.prefs().edit();
        for (SeasonalEffect effect : SeasonalEffect.values()) {
            SeasonalMotion motion = edits[effect.ordinal()];
            if (motion != null) motion.write(editor, zone, effect);
        }
        editor.apply();
    }

    private final class Control extends LinearLayout implements SeekBarView.SeekBarViewDelegate {
        final SeekBarView slider;
        final TextView value;
        final String label, unit;
        final int min, max;
        int last;

        Control(String label, int min, int max, String unit) {
            super(SeasonalEffectSheet.this.getContext());
            this.label = label;
            this.unit = unit;
            this.min = min;
            this.max = max;
            setOrientation(VERTICAL);
            LinearLayout row = new LinearLayout(getContext());
            row.setPadding(dp(4), dp(10), dp(4), 0);
            row.addView(text(label, 16, false, Theme.key_windowBackgroundWhiteBlackText), new LayoutParams(0, WRAP_CONTENT, 1));
            value = text("", 15, true, Theme.key_windowBackgroundWhiteBlueText4);
            value.setGravity(Gravity.END);
            float widest = 0;
            for (int n = min; n <= max; n += 5) widest = Math.max(widest, value.getPaint().measureText(n + unit));
            value.setMinWidth((int) Math.ceil(widest));
            row.addView(value, WRAP_CONTENT, WRAP_CONTENT);
            addView(row, MATCH_PARENT, WRAP_CONTENT);
            slider = new SeekBarView(getContext(), false, resources);
            slider.setReportChanges(true);
            slider.setDelegate(this);
            slider.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
                if (r - l != oldR - oldL) positionThumb();
            });
            addView(slider, MATCH_PARENT, dp(48));
        }

        void bind(int number) {
            last = number;
            value.setText(number + unit);
            positionThumb();
        }

        private void positionThumb() {
            slider.setProgress((float) (last - min) / (max - min));
        }

        @Override public int getStepsCount() { return max - min + 1; }
        @Override public CharSequence getContentDescription() { return label + " " + value.getText(); }
        @Override public void onSeekBarDrag(boolean stop, float progress) {
            int number = min + Math.round(Math.max(0, Math.min(1, progress)) * (max - min));
            if (last != number) {
                last = number;
                value.setText(number + unit);
                SeasonalMotion motion = new SeasonalMotion(angle.last, amount.last, spread.last);
                edits[current.ordinal()] = motion;
                preview.bind(current, motion);
            }
            if (stop) positionThumb();
        }
    }

    private TextView overlayLabel(String label) {
        TextView button = text(label, 14, true, Theme.key_windowBackgroundWhiteBlackText);
        button.setGravity(Gravity.CENTER);
        button.setTextColor(0xffffffff);
        button.setPadding(dp(16), dp(8), dp(16), dp(8));
        button.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(24), 0x99000000, 0x33ffffff));
        return button;
    }

    private void showFullPreview() {
        if (fullPreview != null || !isAttachedToWindow()) return;
        android.app.Dialog dialog = new android.app.Dialog(getContext(), android.R.style.Theme_Material_NoActionBar);
        FrameLayout root = new FrameLayout(getContext());
        Preview full = new Preview(getContext());
        full.setClipToOutline(false);
        full.bind(current, preview.motion);
        root.addView(full, MATCH_PARENT, MATCH_PARENT);
        TextView close = overlayLabel(tr("Свернуть", "Close preview"));
        close.setMinHeight(dp(48));
        close.setOnClickListener(v -> dialog.dismiss());
        root.addView(close, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            close.setTranslationY(-dp(16) - insets.getSystemWindowInsetBottom());
            return insets;
        });
        dialog.setContentView(root);
        dialog.setOnDismissListener(d -> {
            if (fullPreview != dialog) return;
            fullPreview = null;
            preview.invalidate();
        });
        dialog.show();
        fullPreview = dialog;
    }

    @Override protected void onDetachedFromWindow() {
        if (fullPreview != null) fullPreview.dismiss();
        super.onDetachedFromWindow();
    }

    private final class Preview extends ChatWallpaperPreview.Surface {
        SeasonalParticles particles;
        FireworksEffect fireworks;
        SeasonalMotion motion;

        Preview(Context context) {
            super(context, SeasonalEffectSheet.this.resources);
            setBackground(Theme.createRoundRectDrawable(dp(18), color(Theme.key_chat_wallpaper)));
            setClipToOutline(true);
        }

        void bind(SeasonalEffect effect, SeasonalMotion next) {
            motion = next;
            if (particles != null && effect != SeasonalEffect.GLASS) particles.setGlassRenderer(null);
            if (effect == SeasonalEffect.FIREWORKS) {
                particles = null;
                if (fireworks == null) fireworks = new FireworksEffect();
                fireworks.setMotion(next.angle, next.amount);
            } else {
                fireworks = null;
                SeasonalParticles old = particles;
                particles = SeasonalParticles.obtain(particles, effect, zone == SeasonalMotion.Zone.WALLPAPER, true);
                if (old != particles && effect == SeasonalEffect.GLASS && android.os.Build.VERSION.SDK_INT >= 33) {
                    particles.setGlassRenderer(new RaindropFx(this, true));
                }
            }
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (this == preview && fullPreview != null) return;
            super.onDraw(canvas);
            if (particles != null) particles.draw(this, canvas, true, false, motion);
            if (fireworks != null) fireworks.onDraw(this, canvas);
        }
    }
}
