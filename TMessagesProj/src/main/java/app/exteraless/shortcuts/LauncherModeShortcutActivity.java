package app.exteraless.shortcuts;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;

import org.telegram.messenger.FileLog;
import org.telegram.ui.LaunchActivity;

/**
 * Non-exported. Android LauncherApps launches the registry's shortcut intents as the publisher
 * UID for this profile. Ordinary external Intents cannot access this component.
 */
public final class LauncherModeShortcutActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            final Intent source = getIntent();
            if (savedInstanceState != null || source == null
                    || (source.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
            final String action = source.getAction();
            final QuickToggleRequest.Mode mode = QuickToggleRequest.fromAction(action);
            if (mode == null) return;
            final Intent launch = new Intent(this, LaunchActivity.class).setAction(action)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(QuickToggleRequest.EXTRA_TICKET,
                            QuickToggleRequest.issueForLauncher(mode, SystemClock.elapsedRealtime()));
            startActivity(launch);
        } catch (RuntimeException e) {
            FileLog.e(e);
        } finally {
            finish();
        }
    }
}
