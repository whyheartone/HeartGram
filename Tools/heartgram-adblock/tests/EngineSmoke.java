package com.exteragram.messenger.adblock.interop;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Host JNI integration check. Optional file arguments are real filter lists. */
public final class EngineSmoke {
    private static final String PAGE = "https://news.example.org/";
    private static final String[] BASE = {"||doubleclick.net^"};
    private static void require(boolean condition) {
        if (!condition) throw new AssertionError();
    }
    private static boolean blocked(String url, String source, String type) {
        var result = BraveEngine.check(url, source, type, "GET");
        return result != null && result.isMatched();
    }
    public static void main(String[] args) throws Exception {
        Path rules = Files.createTempFile("фильтр", ".txt");
        try {
            Files.writeString(rules, "||adv.example.net^$script,third-party\n"
                    + "@@||adv.example.net/keep.js$domain=news.example.org\n"
                    + "news.example.org##.ad-container\nnews.example.org##+js(no-fetch-if,ads)\n");
            require(BraveEngine.install(List.of(rules.toString()), BASE));
            require(blocked("https://adv.example.net/a.js", PAGE, "script"));
            require(!blocked("https://adv.example.net/keep.js", PAGE, "script"));
            require(!blocked("https://adv.example.net/a.js", PAGE, "image"));
            var css = BraveEngine.cosmetics(PAGE);
            require(Arrays.equals(css.getHideSelectors(), new String[]{".ad-container"}));
            require(css.getInjectedScript() == null);
            require(BraveEngine.install(List.of(rules + ".missing"), BASE));
            require(blocked("https://adv.example.net/a.js", PAGE, "script"));
            var reader = CompletableFuture.runAsync(() -> {
                for (int i = 0; i < 2000; i++) {
                    require(blocked("https://ads.doubleclick.net/img", PAGE, "image"));
                }
            });
            for (int i = 0; i < 12; i++) require(BraveEngine.install(List.of(rules.toString()), BASE));
            reader.join();
            BraveEngine.clear();
            require(!BraveEngine.isReady() && !blocked("https://adv.example.net/a.js", PAGE, "script"));
            if (args.length > 0) {
                long t = System.nanoTime();
                require(BraveEngine.install(Arrays.asList(args), BASE));
                long built = System.nanoTime();
                require(blocked("https://ads.doubleclick.net/a.js", PAGE, "script"));
                require(!blocked("https://github.githubassets.com/assets/releases.js", "https://github.com/", "script"));
                require(!blocked("https://api.github.com/repos/example/app/languages", "https://github.com/", "xhr"));
                for (int i = 0; i < 10000; i++) blocked("https://cdn.example.net/img/" + i + ".jpg", PAGE, "image");
                System.out.printf("%d lists, %.1f ms build, %.1f ms for 10k JNI requests%n",
                        args.length, (built - t) / 1e6, (System.nanoTime() - built) / 1e6);
            }
            System.out.println("JNI smoke passed");
        } finally {
            BraveEngine.clear();
            Files.deleteIfExists(rules);
        }
    }
}
