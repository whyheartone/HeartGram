package app.heartgram.settings;

import java.util.ArrayList;
import java.util.List;

/** Stable family IDs in glyph lookup order. Android reserves one slot for the primary family. */
final class FontFallbacks {
    static final int LIMIT = 63;
    static final String PREFIX = "font_fallbacks_";

    private FontFallbacks() {}

    static String key(int primary) {
        return PREFIX + primary;
    }

    private static int positiveId(String token) {
        if (token.isEmpty() || token.length() > 10) return 0;
        try {
            return Math.max(0, Integer.parseInt(token));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    static ArrayList<Integer> read(int primary, String stored, int legacy) {
        ArrayList<Integer> order = new ArrayList<>();
        if (primary <= 0) return order;
        if (stored == null) {
            if (legacy > 0 && legacy != primary) order.add(legacy);
        } else if (stored.length() <= LIMIT * 11) {
            for (String token : stored.split(",")) {
                int id = positiveId(token);
                if (id > 0 && id != primary && !order.contains(id)) order.add(id);
                if (order.size() == LIMIT) break;
            }
        }
        return order;
    }

    static String encode(List<Integer> order) {
        StringBuilder ids = new StringBuilder();
        for (int id : order) {
            if (ids.length() != 0) ids.append(',');
            ids.append(id);
        }
        return ids.toString();
    }

    static int primaryOf(String key) {
        if (!key.startsWith(PREFIX)) return 0;
        int id = positiveId(key.substring(PREFIX.length()));
        return id > 0 && key(id).equals(key) ? id : 0;
    }

    static boolean valid(String key, String value) {
        int primary = primaryOf(key);
        return primary > 0 && encode(read(primary, value, 0)).equals(value);
    }
}
