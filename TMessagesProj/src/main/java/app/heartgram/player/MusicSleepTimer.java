package app.heartgram.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.os.SystemClock;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import app.heartgram.HeartGramPrefs;

/** Main-thread timer owned by MediaController, independent of either player UI. */
public final class MusicSleepTimer {
    public static final String ENABLED_KEY = "player_sleep_timer_enabled";
    private final PlaybackDeadline deadline = new PlaybackDeadline();
    private final Runnable expire;
    private final Runnable check = this::checkExpired;
    private PowerManager.WakeLock wakeLock;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = (p, key) -> {
        if (ENABLED_KEY.equals(key) && !enabled()) cancel();
    };

    public MusicSleepTimer(Runnable expire) {
        this.expire = expire;
    }

    public static boolean enabled() {
        return HeartGramPrefs.prefs().getBoolean(ENABLED_KEY, false);
    }

    public boolean start(int account, int minutes, boolean playing) {
        if (!enabled() || minutes < 1 || minutes > 120) return false;
        cancel();
        if (!deadline.start(account, minutes, SystemClock.elapsedRealtime())) return false;
        HeartGramPrefs.prefs().registerOnSharedPreferenceChangeListener(preferenceListener);
        if (playing) holdWhilePlaying();
        AndroidUtilities.runOnUIThread(check, remaining());
        return true;
    }

    public int account() { return deadline.account(); }

    public long remaining() { return deadline.remaining(SystemClock.elapsedRealtime()); }

    public boolean checkExpired() {
        if (account() < 0) return false;
        if (!enabled()) {
            cancel();
            return false;
        }
        if (!deadline.expired(SystemClock.elapsedRealtime())) {
            // Handler measures uptime; the actual deadline measures elapsed time, including sleep.
            AndroidUtilities.cancelRunOnUIThread(check);
            AndroidUtilities.runOnUIThread(check, remaining());
            return false;
        }
        cancel();
        expire.run();
        return true;
    }

    public void holdWhilePlaying() {
        if (account() < 0 || wakeLock != null || remaining() == 0) return;
        try {
            PowerManager power = (PowerManager) ApplicationLoader.applicationContext.getSystemService(Context.POWER_SERVICE);
            if (power == null) return;
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HeartGram:MusicSleepTimer");
            wakeLock.acquire(remaining() + 1_000L);
        } catch (RuntimeException e) {
            wakeLock = null;
            FileLog.e(e);
        }
    }

    public void releaseWhenPaused() {
        PowerManager.WakeLock lock = wakeLock;
        wakeLock = null;
        if (lock != null) {
            try {
                if (lock.isHeld()) lock.release();
            } catch (RuntimeException e) {
                FileLog.e(e);
            }
        }
    }

    public void cancel() {
        if (account() >= 0) HeartGramPrefs.prefs().unregisterOnSharedPreferenceChangeListener(preferenceListener);
        deadline.clear();
        AndroidUtilities.cancelRunOnUIThread(check);
        releaseWhenPaused();
    }
}
