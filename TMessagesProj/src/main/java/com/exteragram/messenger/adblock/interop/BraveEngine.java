package com.exteragram.messenger.adblock.interop;

import com.exteragram.messenger.adblock.data.BlockResult;
import com.exteragram.messenger.adblock.data.UrlCosmeticResources;

import java.util.List;

/** Optional on local builds. Only the background loader initializes the library. */
final class BraveEngine {
    private static final BlockResult BLOCK = new BlockResult(true, false, null, null, null, null);
    private static final BlockResult IMPORTANT = new BlockResult(true, true, null, null, null, null);
    private static Boolean loaded;
    private static volatile boolean ready;

    static boolean install(List<String> files, String[] starter) {
        try {
            if (loaded == null) {
                System.loadLibrary("hg_adblock");
                loaded = true;
            }
            if (!loaded) return ready;
            StringBuilder initial = new StringBuilder();
            for (String rule : starter) initial.append(rule).append('\n');
            if (nativeInstall(files.toArray(new String[0]), initial.toString())) {
                ready = true;
            }
        } catch (LinkageError | SecurityException unavailable) {
            loaded = false;
        }
        // On failed refresh keep serving the previous complete rule set.
        return ready;
    }

    static boolean isReady() {
        return ready;
    }

    static void clear() {
        if (ready) {
            ready = false;
            nativeClear();
        }
    }

    static BlockResult check(String url, String source, String type, String method) {
        return switch (nativeCheck(url, source, type, method)) {
            case 1 -> BLOCK;
            case 2 -> IMPORTANT;
            default -> null;
        };
    }

    static UrlCosmeticResources cosmetics(String url) {
        String selectors = nativeSelectors(url);
        return new UrlCosmeticResources(selectors == null ? null : selectors.split("\n"), null, null, null, true);
    }

    private static native boolean nativeInstall(String[] paths, String starter);
    private static native void nativeClear();
    private static native int nativeCheck(String url, String source, String type, String method);
    private static native String nativeSelectors(String url);
}
