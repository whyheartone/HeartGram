package com.exteragram.messenger;

/** Public version metadata for plugin imports. Keep private build fields out of this API. */
public final class BuildConfig {
    private BuildConfig() {}

    public static final String VERSION_NAME = org.telegram.messenger.BuildConfig.VERSION_NAME;
    public static final int VERSION_CODE = org.telegram.messenger.BuildConfig.VERSION_CODE;
    public static final String APPLICATION_ID = org.telegram.messenger.BuildConfig.APPLICATION_ID;
    public static final boolean DEBUG = org.telegram.messenger.BuildConfig.DEBUG;
}
