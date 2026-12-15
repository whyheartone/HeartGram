package app.exteraless.shortcuts;

/** In-memory, single-use launcher request. It is never kept in saved activity state. */
public final class QuickToggleRequest {

    public static final String ACTION_GHOST_MODE = "app.exteraless.action.TOGGLE_GHOST_MODE";
    public static final String ACTION_SAFE_MODE = "app.exteraless.action.TOGGLE_SAFE_MODE";

    public enum Mode { GHOST, SAFE }

    private Mode pending;

    public static Mode fromAction(String action) {
        if (ACTION_GHOST_MODE.equals(action)) return Mode.GHOST;
        if (ACTION_SAFE_MODE.equals(action)) return Mode.SAFE;
        return null;
    }

    public void receive(Mode mode, boolean restored, boolean fromHistory) {
        if (!restored && !fromHistory) {
            pending = mode;
        }
    }

    public Mode takeIfReady(boolean unlockedAndResumed) {
        if (!unlockedAndResumed) return null;
        Mode request = pending;
        pending = null;
        return request;
    }

    public void clear() {
        pending = null;
    }
}
