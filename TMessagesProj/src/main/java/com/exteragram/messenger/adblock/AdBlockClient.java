/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package com.exteragram.messenger.adblock;

import android.text.TextUtils;
import android.util.Base64;
import android.webkit.MimeTypeMap;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import com.exteragram.messenger.adblock.data.BlockResult;
import com.exteragram.messenger.adblock.interop.AdBlock;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Locale;

public class AdBlockClient {
    private static final byte[] EMPTY_BYTES = new byte[0];

    public static CosmeticHide getCosmeticHide(String url) {
        var result = AdBlock.getCosmeticResources(url);
        if (result == null) {
            return null;
        }
        return new CosmeticHide(url, createHideCss(result.getHideSelectors()), result.getInjectedScript(), result.getExceptions(), result.isGenericHide());
    }

    public static String getHiddenSelectorsCss(CosmeticHide cosmeticHide, String[] classes, String[] ids) {
        if (classes.length == 0 && ids.length == 0) {
            return null;
        }
        return createHideCss(AdBlock.getHiddenSelectors(classes, ids, cosmeticHide.getExceptions()));
    }

    public static WebResourceResponse createBlockedResponse(String requestType, BlockResult blockResult) {
        var redirect = blockResult.getRedirect();
        if (redirect != null && redirect.startsWith("data:")) {
            int mimeEnd = redirect.indexOf(';');
            int dataStart = redirect.indexOf(',');
            if (mimeEnd > 5 && dataStart > mimeEnd) {
                try {
                    var mime = redirect.substring(5, mimeEnd);
                    var data = Base64.decode(redirect.substring(dataStart + 1), Base64.DEFAULT);

                    var headers = new HashMap<String, String>();
                    headers.put("Content-Type", mime);
                    headers.put("Access-Control-Allow-Credentials", "true");
                    headers.put("Access-Control-Allow-Headers", "Cache-Control");
                    headers.put("Access-Control-Allow-Origin", "*");

                    return new WebResourceResponse(mime, null, 200, "OK", headers, new ByteArrayInputStream(data));
                } catch (IllegalArgumentException ignore) {
                }
            }
        }
        var headers = new HashMap<String, String>();
        headers.put("Access-Control-Allow-Origin", "*");
        headers.put("Access-Control-Allow-Credentials", "true");
        if ("sub_frame".equals(requestType)) {
            return new WebResourceResponse("text/html", "utf-8", 200, "OK", headers, new ByteArrayInputStream(EMPTY_BYTES));
        }
        if ("script".equals(requestType)) {
            return new WebResourceResponse("application/javascript", "utf-8", 200, "OK", headers, new ByteArrayInputStream(EMPTY_BYTES));
        }
        if ("stylesheet".equals(requestType)) {
            return new WebResourceResponse("text/css", "utf-8", 200, "OK", headers, new ByteArrayInputStream(EMPTY_BYTES));
        }
        return new WebResourceResponse("text/plain", "utf-8", 204, "No Content", headers, new ByteArrayInputStream(EMPTY_BYTES));
    }

    public static String getRequestType(WebResourceRequest request) {
        if (request.isForMainFrame()) return "main_frame";

        var headers = request.getRequestHeaders();
        String destination = header(headers, "Sec-Fetch-Dest");
        if (destination != null) {
            switch (destination.toLowerCase(Locale.ROOT)) {
                case "iframe": case "frame": return "sub_frame";
                case "script": case "worker": case "sharedworker": case "serviceworker": return "script";
                case "style": return "stylesheet";
                case "image": return "image";
                case "font": return "font";
                case "audio": case "video": case "track": return "media";
                case "object": case "embed": return "object";
                case "empty":
                    String mode = header(headers, "Sec-Fetch-Mode");
                    if ("cors".equalsIgnoreCase(mode) || "same-origin".equalsIgnoreCase(mode)) {
                        return "xhr";
                    }
                    break;
                default: return null;
            }
        }
        if ("XMLHttpRequest".equalsIgnoreCase(header(headers, "X-Requested-With"))) return "xhr";

        // A meaningful Accept can disambiguate URLs without file extensions, but
        // text/html is also used by ordinary data fetches; it is not proof of a frame.
        String accept = header(headers, "Accept");
        if (accept != null) {
            int end = accept.indexOf(',');
            int parameter = accept.indexOf(';');
            if (parameter >= 0 && (end < 0 || parameter < end)) end = parameter;
            String primary = (end < 0 ? accept : accept.substring(0, end)).trim().toLowerCase(Locale.ROOT);
            if ("application/json".equals(primary) || primary.endsWith("+json")) return "xhr";
            String type = getRequestTypeFromMime(primary);
            if (type != null) return type;
            if ("text/html".equals(primary)) return null;
        }
        String path = request.getUrl().getPath();
        String ext = getRequestExtension(path);
        if (ext == null) return null;
        if ("js".equals(ext) || "mjs".equals(ext)) return "script";
        if ("css".equals(ext)) return "stylesheet";
        if ("otf".equals(ext) || "ttf".equals(ext) || "ttc".equals(ext)
                || "woff".equals(ext) || "woff2".equals(ext)) return "font";
        return getRequestTypeFromMime(MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext));
    }

    private static String header(java.util.Map<String, String> headers, String name) {
        if (headers == null) return null;
        String direct = headers.get(name);
        if (direct != null) return direct;
        for (var entry : headers.entrySet()) {
            if (name.equalsIgnoreCase(entry.getKey())) return entry.getValue();
        }
        return null;
    }

    private static String getRequestExtension(String path) {
        if (path == null) return null;
        int dot = path.lastIndexOf('.');
        if (dot <= path.lastIndexOf('/') + 1 || dot == path.length() - 1
                || path.length() - dot > 9) return null;
        return path.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static boolean isStarterAdHost(String host) {
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        for (String domain : STARTER_AD_DOMAINS) {
            if (host.equals(domain) || host.endsWith("." + domain)) return true;
        }
        return false;
    }

    private static final String[] STARTER_AD_DOMAINS = {
            "doubleclick.net", "googlesyndication.com", "adservice.google.com"
    };

    /*

        "beacon" => RequestType::Ping,
        "csp_report" => RequestType::Csp,
        "document" | "main_frame" => RequestType::Document,
        "font" => RequestType::Font,
        "image" | "imageset" => RequestType::Image,
        "media" => RequestType::Media,
        "object" | "object_subrequest" => RequestType::Object,
        "ping" => RequestType::Ping,
        "script" => RequestType::Script,
        "stylesheet" => RequestType::Stylesheet,
        "sub_frame" | "subdocument" => RequestType::Subdocument,
        "websocket" => RequestType::Websocket,
        "xhr" | "xmlhttprequest" => RequestType::Xmlhttprequest,
        "other" => RequestType::Other,
        "speculative" => RequestType::Other,
        "web_manifest" => RequestType::Other,
        "xbl" => RequestType::Other,
        "xml_dtd" => RequestType::Other,
        "xslt" => RequestType::Other,
        _ => RequestType::Other,

     */

    private static String getRequestTypeFromMime(String mime) {
        if (TextUtils.isEmpty(mime)) return null;
        if ("application/javascript".equals(mime) || "application/x-javascript".equals(mime)
                || "text/javascript".equals(mime)) return "script";
        if ("text/css".equals(mime)) return "stylesheet";
        if (mime.startsWith("image/")) return "image";
        if (mime.startsWith("video/") || mime.startsWith("audio/")) return "media";
        if (mime.startsWith("font/")) return "font";
        return null;
    }

    private static String createHideCss(String[] selectors) {
        if (selectors == null || selectors.length == 0) {
            return null;
        }

        var css = new StringBuilder();
        for (var selector : selectors) {
            if (!TextUtils.isEmpty(selector) && selector.indexOf('{') < 0 && selector.indexOf('}') < 0) {
                css.append(selector).append("{display:none!important}\n");
            }
        }
        return css.length() > 0 ? css.toString() : null;
    }

    public static class CosmeticHide {
        private final String url;
        private final String hideCss;
        private final String injectedScript;
        private final String[] exceptions;
        private final boolean genericHide;

        public CosmeticHide(String url, String hideCss, String injectedScript, String[] exceptions, boolean genericHide) {
            this.url = url;
            this.hideCss = hideCss;
            this.injectedScript = injectedScript;
            this.exceptions = exceptions;
            this.genericHide = genericHide;
        }

        public String getUrl() {
            return url;
        }

        public String getHideCss() {
            return hideCss;
        }

        public String getInjectedScript() {
            return injectedScript;
        }

        public String[] getExceptions() {
            return exceptions;
        }

        public boolean isGenericHide() {
            return genericHide;
        }
    }
}
