package app.heartgram.player;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import org.telegram.ui.ActionBar.ActionBarMenuSlider;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.NumberPicker;
import java.util.Locale;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

public final class MusicSleepTimerDialog {
    private static final int[] MINUTES = {5, 15, 30, 45, 60, 120};

    private MusicSleepTimerDialog() {}

    public static String label(int account) {
        String title = LocaleController.getString(R.string.HgMusicSleepTimer);
        long left = MediaController.getInstance().musicSleepTimerRemaining(account);
        return left > 0 ? title + " В· " + format(left) : title;
    }

    static String format(long ms) {
        long seconds = Math.max(0, (ms + 999) / 1000);
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static String duration(int minutes) {
        return LocaleController.formatString(R.string.HgTimerMinutes, minutes);
    }

    private static int minutes(float progress) {
        return Math.max(1, Math.min(120, 1 + Math.round(progress * 119)));
    }

    public static void show(Context context, Theme.ResourcesProvider provider, int account,
                            ViewGroup container, View anchor) {
        if (!MusicSleepTimer.enabled() || !anchor.isAttachedToWindow()) return;
        MediaController player = MediaController.getInstance();
        long left = player.musicSleepTimerRemaining(account);
        int initial = left > 0 ? (int) ((left + 59999) / 60000) : 30;
        ItemOptions menu = ItemOptions.makeOptions(container, provider, anchor, false, false, true)
                .setMinWidth(244).setDimAlpha(0x66);
        ActionBarMenuSlider slider = new ActionBarMenuSlider(context, provider) {
            @Override
            protected String getLeftStringValue(float value) {
                return duration(minutes(value));
            }

            @Override
            protected int getColorValue(float value) {
                return Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, provider);
            }
        };
        slider.setDrawShadow(false);
        slider.setRoundRadiusDp(16);
        slider.setValue((initial - 1) / 119f, false);
        menu.addView(slider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        menu.add(R.drawable.photo_timer, LocaleController.formatString(R.string.HgTimerStart, duration(initial)),
                () -> player.startMusicSleepTimer(account, minutes(slider.getValue())));
        ActionBarMenuSubItem start = menu.getLast();
        slider.setOnValueChange((value, finished) -> {
            int selected = minutes(value);
            slider.setValue((selected - 1) / 119f, false);
            start.setText(LocaleController.formatString(R.string.HgTimerStart, duration(selected)));
        });
        menu.addGap();
        for (int preset : MINUTES) {
            menu.add(0, duration(preset), () -> player.startMusicSleepTimer(account, preset));
        }
        menu.add(R.drawable.msg_edit, LocaleController.getString(R.string.HgTimerCustom),
                () -> pick(context, provider, account, minutes(slider.getValue())));
        if (left > 0) {
            menu.addGap();
            String cancel = LocaleController.getString(R.string.HgTimerCancel);
            menu.add(0, cancel, true, () -> player.cancelMusicSleepTimer(account));
            ActionBarMenuSubItem stop = menu.getLast();
            Runnable countdown = new Runnable() {
                @Override
                public void run() {
                    long remaining = player.musicSleepTimerRemaining(account);
                    if (remaining <= 0) {
                        stop.setVisibility(View.GONE);
                        return;
                    }
                    stop.setText(cancel + " · " + format(remaining));
                    AndroidUtilities.runOnUIThread(this, (remaining - 1) % 1000 + 1);
                }
            };
            menu.setOnDismiss(() -> AndroidUtilities.cancelRunOnUIThread(countdown));
            menu.show();
            if (menu.isShown()) countdown.run();
        } else {
            menu.show();
        }
    }

    private static void pick(Context context, Theme.ResourcesProvider provider, int account, int initial) {
        NumberPicker picker = new NumberPicker(context, provider);
        picker.setMinValue(1);
        picker.setMaxValue(120);
        picker.setWrapSelectorWheel(false);
        picker.setFormatter(MusicSleepTimerDialog::duration);
        picker.setValue(initial);
        new AlertDialog.Builder(context, provider)
                .setTitle(LocaleController.getString(R.string.HgMusicSleepTimer))
                .setView(picker, 180)
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .setPositiveButton(LocaleController.getString(R.string.Set), (dialog, which) -> {
                    picker.finishScroll();
                    MediaController.getInstance().startMusicSleepTimer(account, picker.getValue());
                }).show();
    }
}
