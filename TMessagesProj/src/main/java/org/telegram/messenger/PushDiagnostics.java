package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public final class PushDiagnostics {
    private static final String PREFERENCES = "push_diagnostics";
    private static final int MAX_ENTRIES = 80;
    // Keep exits separate so routine sync traffic cannot evict them overnight.
    private static volatile String exitHistory = "";

    // Owned by synchronized record(). Respect timezone changes without rebuilding
    // locale symbols, calendar and formatter for every network/account event.
    private static SimpleDateFormat eventTime;

    private PushDiagnostics() {}

    public static synchronized void record(String event) {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        String entries = prefs.getString("events", "");
        if (eventTime == null) eventTime = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
        eventTime.setTimeZone(TimeZone.getDefault());
        String line = eventTime.format(new Date()) + " " + event;
        prefs.edit().putString("events", appendEvent(entries, line)).apply();
    }

    // Retain the newest 79 rows as a single slice, not 80 short-lived Strings.
    // Ignore trailing delimiters just like the original String.split("\n").
    static String appendEvent(String entries, String line) {
        int end = entries.length();
        while (end > 0 && entries.charAt(end - 1) == '\n') end--;
        if (end == 0) return line;
        int boundary = end;
        for (int i = 1; i < MAX_ENTRIES && boundary >= 0; i++) {
            boundary = entries.lastIndexOf('\n', boundary - 1);
        }
        return new StringBuilder(end - boundary + line.length())
                .append(entries, boundary + 1, end).append('\n').append(line).toString();
    }

    public static void recordPreviousExit() {
        if (android.os.Build.VERSION.SDK_INT < 30) return;
        Utilities.globalQueue.postRunnable(() -> {
            try {
                Context context = ApplicationLoader.applicationContext;
                android.app.ActivityManager am = context.getSystemService(android.app.ActivityManager.class);
                StringBuilder history = new StringBuilder();
                SimpleDateFormat exitTime = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
                int count = 0;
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
                    String time = exitTime.format(new Date(exit.getTimestamp()));
                    history.append(count == 0 ? "Last recorded process exit " : "Earlier process exit ")
                            .append(time).append(": ").append(reason).append(" (").append(exit.getReason())
                            .append("), status=").append(exit.getStatus()).append(", importance=").append(exit.getImportance())
                            .append(", rssKB=").append(exit.getRss()).append('\n');
                    if (++count == 5) break;
                }
                exitHistory = count == 0 ? "No process exit in system history\n" : history.toString();
            } catch (RuntimeException e) {
                record("Process history unavailable: " + e.getClass().getSimpleName());
            }
        });
    }

    public static synchronized String getEvents() {
        return exitHistory + ApplicationLoader.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString("events", "");
    }
}
