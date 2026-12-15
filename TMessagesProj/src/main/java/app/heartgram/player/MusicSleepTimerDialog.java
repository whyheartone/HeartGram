package app.heartgram.player;

import android.content.Context;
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
        return left > 0 ? title + " · " + format(left) : title;
    }

    static String format(long ms) {
        long seconds = Math.max(0, (ms + 999) / 1000);
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    public static void show(Context context, Theme.ResourcesProvider resourcesProvider, int account) {
        if (!MusicSleepTimer.enabled()) return;
        MediaController player = MediaController.getInstance();
        CharSequence[] choices = new CharSequence[MINUTES.length];
        for (int i = 0; i < MINUTES.length; i++) {
            choices[i] = LocaleController.formatString(R.string.HgTimerMinutes, MINUTES[i]);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider)
                .setTitle(LocaleController.getString(R.string.HgMusicSleepTimer))
                .setMessage(status(player, account))
                .setItems(choices, (dialog, index) -> player.startMusicSleepTimer(account, MINUTES[index]))
                .setNegativeButton(LocaleController.getString(R.string.Close), null);
        if (player.musicSleepTimerRemaining(account) > 0) {
            builder.setNeutralButton(LocaleController.getString(R.string.HgTimerCancel), (dialog, ignored) -> player.cancelMusicSleepTimer(account));
        }
        AlertDialog dialog = builder.create();
        Runnable countdown = new Runnable() {
            @Override
            public void run() {
                if (!dialog.isShowing()) return;
                dialog.setMessage(status(player, account));
                if (player.musicSleepTimerRemaining(account) > 0) AndroidUtilities.runOnUIThread(this, 250);
            }
        };
        dialog.setOnDismissListener(ignored -> AndroidUtilities.cancelRunOnUIThread(countdown));
        dialog.show();
        countdown.run();
    }

    private static String status(MediaController player, int account) {
        long left = player.musicSleepTimerRemaining(account);
        return left == 0 ? LocaleController.getString(R.string.HgTimerChoose)
                : LocaleController.formatString(R.string.HgTimerRemaining, format(left));
    }
}
