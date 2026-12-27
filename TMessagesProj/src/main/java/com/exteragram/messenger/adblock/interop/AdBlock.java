/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package com.exteragram.messenger.adblock.interop;

import com.exteragram.messenger.adblock.backend.SubscriptionsManager;
import com.exteragram.messenger.adblock.data.BlockResult;
import com.exteragram.messenger.adblock.data.UrlCosmeticResources;

import java.util.concurrent.locks.ReentrantReadWriteLock;

public class AdBlock {
    private static final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private static volatile long enginePtr = 0;

    private static final String[] STARTER_FILTERS = {
            "||doubleclick.net^",
            "||googlesyndication.com^",
            "||adservice.google.com^"
    };

    public static boolean isReady() {
        return BraveEngine.isReady() || enginePtr != 0;
    }

    public static synchronized void build() {
        var files = SubscriptionsManager.getInstance().getSubscriptionFilePaths();
        if (BraveEngine.install(files, STARTER_FILTERS)) {
            if (enginePtr != 0) swap(0);
            return;
        }
        var filterSet = NativeAdBlock.createFilterSet(STARTER_FILTERS);
        for (String file : files) {
            NativeAdBlock.addFilters(filterSet, file);
        }
        swap(NativeAdBlock.createEngine(filterSet));
    }

    public static synchronized void destroy() {
        BraveEngine.clear();
        swap(0);
    }

    public static boolean usesBrave() {
        return BraveEngine.isReady();
    }

    private static void swap(long engine) {
        long oldEngine;
        lock.writeLock().lock();
        try {
            oldEngine = enginePtr;
            enginePtr = engine;
        } finally {
            lock.writeLock().unlock();
        }
        if (oldEngine != 0) {
            NativeAdBlock.destroyEngine(oldEngine);
        }
    }

    public static BlockResult getBlockResult(String url, String sourceUrl, String resourceType, String method) {
        if (BraveEngine.isReady()) {
            return BraveEngine.check(url, sourceUrl, resourceType, method);
        }
        // Never stall WebView behind the fallback engine's writer.
        try {
            if (!lock.readLock().tryLock(0, java.util.concurrent.TimeUnit.NANOSECONDS)) return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        }
        try {
            return enginePtr != 0 ? NativeAdBlock.shouldBlock(enginePtr, url, sourceUrl, resourceType) : null;
        } finally {
            lock.readLock().unlock();
        }
    }

    public static UrlCosmeticResources getCosmeticResources(String url) {
        if (BraveEngine.isReady()) return BraveEngine.cosmetics(url);
        lock.writeLock().lock();
        try {
            return enginePtr != 0 ? NativeAdBlock.getCosmeticResources(enginePtr, url) : null;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public static String[] getHiddenSelectors(String[] classes, String[] ids, String[] exceptions) {
        lock.writeLock().lock();
        try {
            return enginePtr != 0 ? NativeAdBlock.getHiddenSelectors(enginePtr, classes, ids, exceptions) : null;
        } finally {
            lock.writeLock().unlock();
        }
    }
}
