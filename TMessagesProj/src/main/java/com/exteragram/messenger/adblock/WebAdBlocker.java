/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package com.exteragram.messenger.adblock;

import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;

import com.exteragram.messenger.adblock.backend.AdBlockManager;
import com.exteragram.messenger.adblock.interop.AdBlock;

import org.json.JSONObject;
import org.telegram.messenger.Utilities;

import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class WebAdBlocker {
    public static final int PAGE_BLOCKED_STATUS = 590;

    // Cosmetic lookup can parse scriptlets and compete for the native engine. Never
    // do it on the WebView UI thread or let a burst of navigations queue unbounded work.
    private static final ThreadPoolExecutor COSMETICS = new ThreadPoolExecutor(
            0, 1, 15, TimeUnit.SECONDS, new ArrayBlockingQueue<>(8),
            task -> new Thread(task, "WebAdBlockCosmetics"), new ThreadPoolExecutor.AbortPolicy());

    private final WebView webView;
    private final String bridgeName;
    private final AtomicInteger blockedCount = new AtomicInteger();
    private volatile String pageUrl;
    private volatile String pausedHost;
    private volatile String previousPageUrl;
    private volatile int previousBlockedCount;
    private volatile boolean navigationPending;
    private volatile boolean allowBlockedPage;
    private volatile boolean pageBlocked;
    private final AtomicLong navigation = new AtomicLong();
    private long cosmeticNavigation = -1;
    private String cosmeticUrl;

    public WebAdBlocker(WebView webView) {
        this.webView = webView;
        this.bridgeName = "_" + Long.toHexString(Utilities.fastRandom.nextLong());
        AdBlockManager.initialize();
    }

    public int getBlockedCount() {
        return blockedCount.get();
    }

    public void allowBlockedPage() {
        allowBlockedPage = true;
    }

    public boolean consumePageBlocked() {
        var blocked = pageBlocked;
        pageBlocked = false;
        return blocked;
    }

    /** Local to this tab. The domain is never persisted in preferences or history. */
    public String currentHost() {
        String url = pageUrl;
        return isWebUrl(url) ? android.net.Uri.parse(url).getHost() : null;
    }

    public boolean pausedFor(String host) {
        return host != null && host.equalsIgnoreCase(pausedHost);
    }

    public void toggleSite(String host) {
        if (host == null || !host.equalsIgnoreCase(currentHost())) return;
        pausedHost = pausedFor(host) ? null : host;
        navigation.incrementAndGet();
        reload();
    }

    public void reload() {
        webView.reload();
    }

    public WebResourceResponse interceptRequest(WebResourceRequest request) {
        var url = request.getUrl().toString();
        if (request.isForMainFrame()) {
            navigation.incrementAndGet();
            if (!navigationPending) {
                navigationPending = true;
                previousPageUrl = pageUrl;
                previousBlockedCount = blockedCount.getAndSet(0);
            }
            pageUrl = url;
            allowBlockedPage = false;
            return null;
        }
        if (!AdBlockManager.isActive() || !isWebUrl(url)
                || (!"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod()))) {
            return null;
        }
        var sourceUrl = pageUrl;
        if (!isWebUrl(sourceUrl)) {
            return null; // No trustworthy document context yet.
        }
        try {
            // Check document dependencies before parsing headers or entering the engine.
            String host = request.getUrl().getHost();
            String sourceHost = android.net.Uri.parse(sourceUrl).getHost();
            if (host == null || sourceHost == null || pausedFor(sourceHost) || host.equalsIgnoreCase(sourceHost)) return null;
            if (isGitHubPage(sourceHost) && (isGitHubPage(host)
                    || "github.githubassets.com".equalsIgnoreCase(host)
                    || "release-assets.githubusercontent.com".equalsIgnoreCase(host)
                    || "objects.githubusercontent.com".equalsIgnoreCase(host))) return null;
            var requestType = AdBlockClient.getRequestType(request);
            boolean adHost = AdBlockClient.isStarterAdHost(host);
            var blockResult = AdBlock.getBlockResult(url, sourceUrl, requestType == null ? "other" : requestType, request.getMethod());
            if (blockResult == null || !blockResult.isMatched()
                    || (!adHost && !blockResult.isImportant() && (requestType == null
                        || "xhr".equals(requestType) || "stylesheet".equals(requestType)
                        || "font".equals(requestType) || ("sub_frame".equals(requestType) && !AdBlock.usesBrave())))) {
                return null;
            }
            var response = AdBlockClient.createBlockedResponse(requestType, blockResult);
            blockedCount.incrementAndGet();
            return response;
        } catch (RuntimeException | LinkageError unavailable) {
            // Let WebView perform its original request when optional filtering fails.
            return null;
        }
    }

    private static boolean isGitHubPage(String host) {
        return "github.com".equalsIgnoreCase(host) || "www.github.com".equalsIgnoreCase(host)
                || "api.github.com".equalsIgnoreCase(host);
    }

    private static boolean isWebUrl(String url) {
        return url != null && (url.startsWith("http://") || url.startsWith("https://"));
    }

    public void onPageStarted(String url) {
        navigationPending = false;
        previousPageUrl = null;
        pageUrl = url;
        navigation.incrementAndGet();
    }

    public void onDownloadStart() {
        if (navigationPending) {
            navigationPending = false;
            pageUrl = previousPageUrl;
            navigation.incrementAndGet();
            previousPageUrl = null;
            blockedCount.addAndGet(previousBlockedCount);
        }
    }

    public void injectCosmetics(String url) {
        if (!isWebUrl(url) || !AdBlockManager.isActive()) return;
        String host = android.net.Uri.parse(url).getHost();
        if (host == null || pausedFor(host) || isGitHubPage(host)) return;
        final long generation = navigation.get();
        if (generation == cosmeticNavigation && Objects.equals(url, cosmeticUrl)) return;
        cosmeticNavigation = generation;
        cosmeticUrl = url;
        try {
            COSMETICS.execute(() -> {
                if (navigation.get() != generation || !AdBlockManager.isActive()) return;
                try {
                    var hide = AdBlockClient.getCosmeticHide(url);
                    if (hide == null) {
                        clearCosmeticAttempt(generation, url);
                        return;
                    }
                    String css = hide.getHideCss();
                    // Scriptlets can alter fetch and break the page's own navigation.
                    if (css == null || css.isEmpty()) return;
                    // Recheck the document inside WebView too: navigation can happen
                    // after the UI callback but before this JS is evaluated.
                    String flag = JSONObject.quote(bridgeName + "_cosmetics");
                    String js = "(function(){ var target = new URL(" + JSONObject.quote(url) + ");"
                            + "var current = new URL(location.href); target.hash = current.hash = '';"
                            + "if(target.href !== current.href || window[" + flag + "]) return;"
                            + "Object.defineProperty(window," + flag + ",{value:true});"
                            + "var style=document.createElement('style'); style.textContent="
                            + JSONObject.quote(css) + "; (document.head||document.documentElement).appendChild(style);})();";
                    webView.post(() -> {
                        if (navigation.get() == generation && AdBlockManager.isActive()) {
                            webView.evaluateJavascript(js, null);
                        }
                    });
                } catch (RuntimeException | LinkageError unavailable) {
                    clearCosmeticAttempt(generation, url);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            // A normal page-finished callback may retry; don't hold up the tab.
            cosmeticNavigation = -1;
        }
    }

    private void clearCosmeticAttempt(long generation, String url) {
        webView.post(() -> {
            if (cosmeticNavigation == generation && Objects.equals(cosmeticUrl, url)) {
                cosmeticNavigation = -1;
            }
        });
    }
}
