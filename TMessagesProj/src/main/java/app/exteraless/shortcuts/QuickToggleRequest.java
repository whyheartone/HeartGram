package app.exteraless.shortcuts;

import java.util.UUID;

/** Process-local launcher handoff and bounded, one-shot confirmation request. */
public final class QuickToggleRequest {

    public static final String ACTION_GHOST_MODE = "app.exteraless.action.TOGGLE_GHOST_MODE";
    public static final String ACTION_SAFE_MODE = "app.exteraless.action.TOGGLE_SAFE_MODE";
    public static final String EXTRA_TICKET = "app.exteraless.shortcuts.TICKET";
    private static final long EXPIRY_MS = 120_000L;

    public enum Mode { GHOST, SAFE }

    private static String issuedTicket;
    private static Mode issuedMode;
    private static long issuedUntil;

    private Mode pending;
    private long pendingUntil;

    public static Mode fromAction(String action) {
        if (ACTION_GHOST_MODE.equals(action)) return Mode.GHOST;
        if (ACTION_SAFE_MODE.equals(action)) return Mode.SAFE;
        return null;
    }

    public static synchronized String issue(Mode mode, long now) {
        issuedMode = mode;
        issuedUntil = now + EXPIRY_MS;
        return issuedTicket = UUID.randomUUID().toString();
    }

    public static synchronized boolean claim(String ticket, Mode mode, long now) {
        if (ticket == null || !ticket.equals(issuedTicket) || mode != issuedMode || now >= issuedUntil) return false;
        issuedTicket = null;
        issuedMode = null;
        return true;
    }

    public static boolean isWithinWindow(long started, long now) {
        return now >= started && now - started < EXPIRY_MS;
    }

    public void receive(Mode mode, boolean fresh, long now) {
        if (fresh) {
            pending = mode;
            pendingUntil = now + EXPIRY_MS;
        }
    }

    public Mode takeIfReady(boolean unlockedAndResumed, long now) {
        if (now >= pendingUntil) clear();
        if (!unlockedAndResumed) return null;
        Mode request = pending;
        clear();
        return request;
    }

    public void clear() {
        pending = null;
        pendingUntil = 0;
    }
}
