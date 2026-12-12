package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class PushDiagnostics {
    private static final String PREFERENCES = "push_diagnostics";
    private static final int MAX_ENTRIES = 80;

    private PushDiagnostics() {}

    public static synchronized void record(String event) {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        String entries = prefs.getString("events", "");
        String line = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + " " + event;
        String[] old = entries.isEmpty() ? new String[0] : entries.split("\n");
        StringBuilder result = new StringBuilder();
        for (int i = Math.max(0, old.length - MAX_ENTRIES + 1); i < old.length; i++) {
            result.append(old[i]).append('\n');
        }
        result.append(line);
        prefs.edit().putString("events", result.toString()).apply();
    }

    public static void recordPreviousExit() {
        if (android.os.Build.VERSION.SDK_INT < 30) return;
        Utilities.globalQueue.postRunnable(() -> {
            try {
                Context context = ApplicationLoader.applicationContext;
                android.app.ActivityManager am = context.getSystemService(android.app.ActivityManager.class);
                for (android.app.ApplicationExitInfo exit : am.getHistoricalProcessExitReasons(context.getPackageName(), 0, 16)) {
                    if (!android.app.Application.getProcessName().equals(exit.getProcessName())) continue;
                    String reason = switch (exit.getReason()) {
                        case android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory";
                        case android.app.ApplicationExitInfo.REASON_CRASH -> "crash";
                        case android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash";
                        case android.app.ApplicationExitInfo.REASON_ANR -> "ANR";
                        case android.app.ApplicationExitInfo.REASON_SIGNALED -> "signal";
                        case android.app.ApplicationExitInfo.REASON_USER_REQUESTED -> "user requested";
                        case android.app.ApplicationExitInfo.REASON_USER_STOPPED -> "user stopped";
                        case android.app.ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "app updated";
                        default -> "other";
                    };
                    String time = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(exit.getTimestamp()));
                    record("Last recorded process exit " + time + ": " + reason + " (" + exit.getReason()
                            + "), status=" + exit.getStatus() + ", importance=" + exit.getImportance()
                            + ", rssKB=" + exit.getRss());
                    return;
                }
                record("No process exit in system history");
            } catch (RuntimeException e) {
                record("Process history unavailable: " + e.getClass().getSimpleName());
            }
        });
    }

    public static synchronized String getEvents() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString("events", "");
    }
}
