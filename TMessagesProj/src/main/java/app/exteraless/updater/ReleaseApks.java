package app.exteraless.updater;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only rank APKs within one release. Device preference order, not asset upload order, wins. */
final class ReleaseApks {
    private static final Pattern FILE = Pattern.compile(
            "^HeartGram(?:-v[0-9][a-z0-9._+\\-]*)?-(arm64-v8a|armeabi-v7a|x86_64|x86|universal)\\.apk$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LEGACY = Pattern.compile(
            "^HeartGram(?:-v\\d+\\.\\d+\\.\\d+(?:-(?:beta\\.?|hg)\\d+(?:\\.\\d+)*)?)?\\.apk$",
            Pattern.CASE_INSENSITIVE);

    private ReleaseApks() {}

    static JSONObject select(JSONArray assets, String[] supported) {
        if (assets == null) return null;
        int best = Integer.MAX_VALUE;
        JSONObject selected = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null || !"uploaded".equals(asset.optString("state", "uploaded"))
                    || asset.optString("browser_download_url").isEmpty() || asset.optLong("size") <= 0) {
                continue;
            }
            int rank = rank(asset.optString("name"), supported);
            if (rank < best) {
                selected = asset;
                best = rank;
            }
        }
        return selected;
    }

    static int rank(String name, String[] supported) {
        if (name == null) return Integer.MAX_VALUE;
        Matcher file = FILE.matcher(name);
        if (!file.matches()) {
            return LEGACY.matcher(name).matches() ? supported.length + 1 : Integer.MAX_VALUE;
        }
        String abi = file.group(1);
        if ("universal".equalsIgnoreCase(abi)) return supported.length;
        for (int i = 0; i < supported.length; i++) {
            if (!abi.equalsIgnoreCase(supported[i])) continue;
            // Some x86 devices also advertise ARM via a translation layer. The
            // universal APK contains native x86 code, so prefer it to emulation.
            if (i > 0 && isX86(supported[0]) && !isX86(abi)) return supported.length + 2 + i;
            return i;
        }
        return Integer.MAX_VALUE;
    }

    private static boolean isX86(String abi) {
        return "x86".equalsIgnoreCase(abi) || "x86_64".equalsIgnoreCase(abi);
    }

    static String label(String name) {
        if (name == null) return "";
        Matcher file = FILE.matcher(name);
        if (!file.matches()) return "";
        String abi = file.group(1);
        if ("arm64-v8a".equalsIgnoreCase(abi)) return "ARM64";
        if ("armeabi-v7a".equalsIgnoreCase(abi)) return "ARMv7";
        if ("universal".equalsIgnoreCase(abi)) return "Universal";
        return abi;
    }
}
