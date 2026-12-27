package app.heartgram.settings;

import static app.heartgram.HeartGramLabels.tr;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextRadioCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.util.function.BiConsumer;

import app.heartgram.Haptics;
import app.heartgram.Haptics.Action;
import tw.nekomimi.nekogram.NekoConfig;

/** Tap to audition locally. Dismissing the sheet never changes the saved action. */
final class HapticPatternSheet extends BottomSheet {
    private final TextRadioCell[] choices = new TextRadioCell[Haptics.SPIN + 1];
    private int selected;

    HapticPatternSheet(Context context, Theme.ResourcesProvider provider, Action action,
                       String title, int current, BiConsumer<Integer, Integer> commit) {
        super(context, false, provider);
        selected = current;
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView heading = new TextView(context);
        heading.setText(title);
        heading.setTextSize(20);
        heading.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        heading.setTypeface(AndroidUtilities.bold());
        heading.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, provider));
        body.addView(heading, LayoutHelper.createLinear(-1, -2, 20, 12, 20, 4));
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        // Keep Apply reachable even in split-screen and in landscape with a large font.
        android.content.res.Configuration config = context.getResources().getConfiguration();
        LinearLayout controls = config.screenHeightDp < 480 * Math.max(1f, config.fontScale) ? list : body;
        TextView info = new TextView(context);
        info.setTypeface(AndroidUtilities.regular());
        info.setTextSize(14);
        info.setGravity(heading.getGravity());
        info.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, provider));
        boolean canPreview = Haptics.enabled() && Haptics.groupEnabled(action.group) && !NekoConfig.disableVibration.Bool();
        info.setText(canPreview
                ? tr("Нажмите на вариант, чтобы попробовать отклик.", "Tap an option to feel the feedback.")
                : tr("Отклик выключен. Выбор можно сохранить без вибрации.", "Feedback is off. You can save a choice silently."));
        controls.addView(info, LayoutHelper.createLinear(-1, -2, 20, 0, 20, 8));

        int initialStrength = Haptics.strength(action);
        HapticStrengthSelector levels = new HapticStrengthSelector(context, provider, initialStrength,
                (v, strength) -> Haptics.sampleChoice(v, action, selected, strength));
        levels.setAvailable(selected != Haptics.OFF);
        controls.addView(levels, LayoutHelper.createLinear(-1, -2, 16, 0, 16, 4));
        ScrollView scroll = new ScrollView(context);
        scroll.addView(list);
        body.addView(scroll, LayoutHelper.createLinear(-1, -2, 1f));
        boolean addedHeader = false;
        for (int i = Haptics.FOLLOW; i <= Haptics.SPIN; i++) {
            if (i > Haptics.OFF && !Haptics.supportsPattern(action, i)) continue;
            if (i >= Haptics.LIGHT_TICK && !addedHeader) {
                addedHeader = true;
                HeaderCell header = new HeaderCell(context, 20, provider);
                header.setText(tr("Импульсы телефона", "Device patterns"));
                list.addView(header);
            }
            final int choice = i;
            TextRadioCell row = choices[i] = new TextRadioCell(context, 20, true);
            row.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, provider)));
            String text = HapticsActivity.style(i);
            if (i == Haptics.FOLLOW) text += " · " + HapticsActivity.style(Haptics.profile());
            row.setTextAndCheck(text, i == selected, false);
            row.setOnClickListener(v -> {
                if (selected != choice) {
                    if (choices[selected] != null) choices[selected].setChecked(false);
                    selected = choice;
                    row.setChecked(true);
                    levels.setAvailable(selected != Haptics.OFF);
                }
                Haptics.sampleChoice(v, action, choice, levels.value());
            });
            list.addView(row);
        }
        if (selected > Haptics.OFF) {
            scroll.post(() -> {
                View row = choices[selected];
                if (row != null) scroll.scrollTo(0, Math.max(0, row.getTop() - (scroll.getHeight() - row.getHeight()) / 2));
            });
        }
        ButtonWithCounterView apply = new ButtonWithCounterView(context, provider);
        apply.setText(tr("Применить", "Apply"));
        apply.setOnClickListener(v -> {
            if (selected != current || levels.value() != initialStrength) commit.accept(selected, levels.value());
            dismiss();
        });
        body.addView(apply, LayoutHelper.createLinear(-1, 48, 16, 8, 16, 10));
        setCustomView(body);
    }
}
