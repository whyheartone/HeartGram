package app.exteraless.appearance;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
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
    private final TextView reset, hint, spreadHint;
    private final Preview preview;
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
        LayoutParams previewParams = new LayoutParams(MATCH_PARENT, dp(110));
        previewParams.setMargins(0, dp(6), 0, dp(10));
        body.addView(preview, previewParams);

        String[] labels = SeasonalEffect.labels(header);
        buttons = new TextView[labels.length];
        int columns = context.getResources().getConfiguration().screenWidthDp < 340 ? 2 : 3;
        LinearLayout row = null;
        SeasonalEffect initial = SeasonalEffect.choice(header, value);
        int cell = 0;
        for (SeasonalEffect effect : new SeasonalEffect[]{SeasonalEffect.OFF, SeasonalEffect.AUTO,
                SeasonalEffect.HOLIDAYS, SeasonalEffect.SNOW, SeasonalEffect.RAIN, SeasonalEffect.SAKURA,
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
        hint = text("", 14, false, Theme.key_windowBackgroundWhiteGrayText);
        hint.setPadding(dp(4), dp(10), dp(4), 0);
        body.addView(hint, MATCH_PARENT, WRAP_CONTENT);
        body.addView(angle = new Control(tr("Угол", "Angle"), -60, 60, "°"));
        body.addView(amount = new Control(tr("Количество", "Amount"), 25, 200, "%"));
        body.addView(spread = new Control(tr("Разброс капель", "Drop spread"), 0, 100, "%"));
        spreadHint = text(tr("Чем меньше разброс, тем ближе капли друг к другу.",
                "Lower the spread to bring drops closer together."), 14, false, Theme.key_windowBackgroundWhiteGrayText);
        spreadHint.setPadding(dp(4), 0, dp(4), dp(4));
        body.addView(spreadHint, MATCH_PARENT, WRAP_CONTENT);
        select(selected);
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
        angle.setVisibility(adjustable ? VISIBLE : GONE);
        amount.setVisibility(adjustable ? VISIBLE : GONE);
        spread.setVisibility(current == SeasonalEffect.RAIN ? VISIBLE : GONE);
        spreadHint.setVisibility(spread.getVisibility());
        hint.setVisibility(holiday || choice == SeasonalEffect.AUTO ? VISIBLE : GONE);
        if (holiday) {
            hint.setText(tr("В праздники анимация включается автоматически. Настроить её можно в самом эффекте.",
                    "Holiday animations use the settings of the corresponding effect."));
            current = choice.backgroundEffect();
        } else if (choice == SeasonalEffect.AUTO) {
            hint.setText(tr("Сейчас", "Current season") + " · " + current.label());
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

        @Override public int getStepsCount() { return (max - min) / 5 + 1; }
        @Override public CharSequence getContentDescription() { return label + " " + value.getText(); }
        @Override public void onSeekBarDrag(boolean stop, float progress) {
            int number = min + 5 * Math.round(Math.max(0, Math.min(1, progress)) * (max - min) / 5);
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

    private final class Preview extends View {
        final Path hills = new Path();
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        SeasonalParticles particles;
        FireworksEffect fireworks;
        SeasonalMotion motion;

        Preview(Context context) {
            super(context);
            GradientDrawable sky = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xff111931, 0xff324566, 0xff786684});
            sky.setCornerRadius(dp(18));
            setBackground(sky);
            setClipToOutline(true);
            paint.setColor(0x8009142d);
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            hills.rewind();
            hills.moveTo(0, h * .7f);
            hills.cubicTo(.26f * w, .46f * h, .55f * w, 1.17f * h, w, .63f * h);
            hills.lineTo(w, h);
            hills.lineTo(0, h);
            hills.close();
        }

        void bind(SeasonalEffect effect, SeasonalMotion next) {
            motion = next;
            if (effect == SeasonalEffect.FIREWORKS) {
                particles = null;
                if (fireworks == null) fireworks = new FireworksEffect();
                fireworks.setMotion(next.angle, next.amount);
            } else {
                fireworks = null;
                particles = SeasonalParticles.obtain(particles, effect, zone == SeasonalMotion.Zone.WALLPAPER, true);
            }
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawPath(hills, paint);
            if (particles != null) particles.draw(this, canvas, true, false, motion);
            if (fireworks != null) fireworks.onDraw(this, canvas);
        }
    }
}
