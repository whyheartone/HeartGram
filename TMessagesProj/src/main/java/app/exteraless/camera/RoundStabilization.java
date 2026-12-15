package app.exteraless.camera;

/** Select exactly one stabilization strategy for each lens, not for the device as a whole. */
public enum RoundStabilization {
    NONE, VIDEO, OPTICAL;

    public static RoundStabilization select(boolean enabled, boolean opticalOnly,
                                            boolean videoSupported, boolean opticalSupported) {
        if (!enabled) return NONE;
        if (!opticalOnly && videoSupported) return VIDEO;
        return opticalSupported ? OPTICAL : NONE;
    }
}
