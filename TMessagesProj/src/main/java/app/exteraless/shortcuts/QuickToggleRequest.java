package app.exteraless.shortcuts;

import java.util.UUID;

/** Process-local launcher handoff and bounded, one-shot confirmation request. */
public final class QuickToggleRequest {

    public static final String ACTION_GHOST_MODE = "app.exteraless.action.TOGGLE_GHOST_MODE";
    public static final String ACTION_SAFE_MODE = "app.exteraless.action.TOGGLE_SAFE_MODE";
    public static final String EXTRA_TICKET = "app.exteraless.shortcuts.TICKET";
    private static final long EXPIRY_MS = 120_000L;

    public enum Mode { GHOST, SAFE }

    public enum Origin { LEGACY, LAUNCHER }
    public record Pending(Mode mode, Origin origin) {}
    private record Claim(String ticket, Mode mode, long until) {}

    private static Claim legacyClaim;
    private static Claim launcherClaim;

    private Pending pending;
    private long pendingUntil;

    public static Mode fromAction(String action) {
        if (ACTION_GHOST_MODE.equals(action)) return Mode.GHOST;
        if (ACTION_SAFE_MODE.equals(action)) return Mode.SAFE;
        return null;
    }

    public static synchronized String issue(Mode mode, long now) {
        legacyClaim = new Claim(UUID.randomUUID().toString(), mode, now + EXPIRY_MS);
        return legacyClaim.ticket();
    }

    // Only the non-exported trampoline calls this. Never accept an Intent extra as the origin.
    static synchronized String issueForLauncher(Mode mode, long now) {
        launcherClaim = new Claim(UUID.randomUUID().toString(), mode, now + EXPIRY_MS);
        return launcherClaim.ticket();
    }

    private static boolean matches(Claim claim, String ticket, Mode mode, long now) {
        return claim != null && claim.ticket().equals(ticket) && mode == claim.mode() && now < claim.until();
    }

    public static synchronized boolean claim(String ticket, Mode mode, long now) {
        if (!matches(legacyClaim, ticket, mode, now)) return false;
        legacyClaim = null;
        return true;
    }

    public static synchronized boolean claimLauncher(String ticket, Mode mode, long now) {
        if (!matches(launcherClaim, ticket, mode, now)) return false;
        launcherClaim = null;
        return true;
    }

    public static boolean isWithinWindow(long started, long now) {
        return now >= started && now - started < EXPIRY_MS;
    }

    public void receive(Mode mode, boolean fresh, long now) {
        receive(mode, fresh ? Origin.LEGACY : null, now);
    }

    public void receive(Mode mode, Origin origin, long now) {
        if (origin != null && (pending == null || origin == Origin.LAUNCHER
                || pending.origin() != Origin.LAUNCHER || now >= pendingUntil)) {
            pending = new Pending(mode, origin);
            pendingUntil = now + EXPIRY_MS;
        }
    }

    public Pending takeIfReady(boolean unlockedAndResumed, long now) {
        if (now >= pendingUntil) clear();
        if (!unlockedAndResumed) return null;
        Pending request = pending;
        clear();
        return request;
    }

    public Pending takeLauncherIfReady(boolean unlocked, long now) {
        if (pending == null || pending.origin() != Origin.LAUNCHER) return null;
        return takeIfReady(unlocked, now);
    }

    public void clearForStop(boolean appUnlockInProgress) {
        if (appUnlockInProgress && pending != null && pending.origin() == Origin.LAUNCHER) return;
        clear();
    }

    public void clear() {
        pending = null;
        pendingUntil = 0;
    }
}
