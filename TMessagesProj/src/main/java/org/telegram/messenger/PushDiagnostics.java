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

    public static synchronized String getEvents() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString("events", "");
    }
}
