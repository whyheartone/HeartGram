package app.heartgram.settings;

import android.content.SharedPreferences;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import app.heartgram.attachments.QuickAttachmentOrder;

/** Explicit wire schema shared by the HeartGram JSON/cloud and .extera settings backups. */
public final class PortablePreferences {
    public static final String SECTION = "heartgram_ui";
    private static final String ATTACHMENT_ORDER = "attachment_grid_actions";

    // Match exact keys, never prefixes: e.g. a folder-preview toggle is portable,
    // a per-folder record holding a user or filter ID is not.
    private static final Set<String> BOOLEANS = Set.of(
            "player_sleep_timer_enabled", "voice_timestamp_bookmarks_enabled",
            "hg4_chat_search_smart", "folder_rich_previews", "monet_panels", "monet_bubbles",
            "monet_accents", "revision_diff", "jump_undo", "reply_thread_highlight",
            "storyPrivacyAlways", "attachment_quick_grid", "battery_saver_effects",
            "reply_full_quote", "personal_chat_pin",
            // Current and legacy UI options (old names retained on the wire).
            "weak_device_mode", "anim_messages", "anim_typing", "side_attach", "folder_title_header",
            "am_enabled", "am_follow", "am_out_separate", "am_out_mirror", "am_dates",
            "am_replay", "am_comfort", "am_random",
            "ta_enabled", "ta_blur", "ta_delete", "media_glow", "media_glow_video",
            "tiles", "md3_menus", "md3_menu_no_backing", "status_always", "status_loop",
            // Analytics consent and diagnostic flags remain local to the device.
            "camera_ois_only"
    );

    private static final Map<String, Range> INTEGERS = Map.ofEntries(
            integer("anim_style", 0, 11), integer("anim_speed", 0, 3), integer("glow_size", 0, 4),
            integer("am_preset", 0, 3), integer("am_intensity", 0, 3),
            integer("am_style", 0, 11), integer("am_out_style", 0, 11),
            integer("am_speed", 0, 3), integer("am_out_speed", 0, 3),
            integer("am_date_style", 0, 3), integer("am_date_size", 0, 3), integer("am_date_speed", 0, 3),
            integer("am_random_mode", 0, 3),
            integer("ta_preset", 0, 2), integer("ta_character", 0, 3), integer("ta_duration", 0, 3),
            integer("media_glow_size", 0, 4), integer("folder_style", 0, 2), integer("folder_pill_h", 24, 40),
            integer("tiles_tint", 0, 1), integer("tiles_radius", 8, 28), integer("tiles_gap2", 0, 8),
            integer("tiles_bright", -30, 30), integer("recording_wave_mode", 0, 2),
            integer("chat_input_height", 44, 52),
            integer("monet_seed", Integer.MIN_VALUE, Integer.MAX_VALUE)
    );

    private PortablePreferences() {}

    private static final class Range {
        final int min, max;
        Range(int min, int max) {
            this.min = min;
            this.max = max;
        }
        boolean contains(int value) {
            return value >= min && value <= max;
        }
    }

    private static Map.Entry<String, Range> integer(String key, int min, int max) {
        return Map.entry(key, new Range(min, max));
    }

    private static String validatedOrder(String value) {
        if (value.isEmpty()) return ""; // explicit legacy-sheet fallback, not an absent preference
        if (value.length() > 128) return null;
        String[] parts = value.split(",", -1);
        if (parts.length > QuickAttachmentOrder.CAPACITY) return null;
        var parsed = QuickAttachmentOrder.parse(value);
        return parsed.size() == parts.length ? String.join(",", parsed) : null;
    }

    public static Map<String, Object> exportValues(Map<String, ?> stored) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (var entry : stored.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Boolean && BOOLEANS.contains(key)) {
                result.put(key, value);
            } else if (value instanceof Integer && INTEGERS.containsKey(key)
                    && INTEGERS.get(key).contains((Integer) value)) {
                result.put(key, value);
            } else if (ATTACHMENT_ORDER.equals(key) && value instanceof String) {
                String order = validatedOrder((String) value);
                if (order != null) result.put(key, order);
            }
        }
        return result;
    }

    public static JsonObject exportJson(SharedPreferences preferences) {
        JsonObject result = new JsonObject();
        for (var entry : exportValues(preferences.getAll()).entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Boolean) result.addProperty(entry.getKey(), (Boolean) value);
            else if (value instanceof Integer) result.addProperty(entry.getKey(), (Integer) value);
            else result.addProperty(entry.getKey(), (String) value);
        }
        return result;
    }

    public static Map<String, Object> decode(JsonElement section) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (section == null || !section.isJsonObject()) return result;
        for (var entry : section.getAsJsonObject().entrySet()) {
            String key = entry.getKey();
            JsonElement element = entry.getValue();
            if (element == null || !element.isJsonPrimitive()) continue;
            JsonPrimitive value = element.getAsJsonPrimitive();
            if (BOOLEANS.contains(key)) {
                if (value.isBoolean()) result.put(key, value.getAsBoolean());
            } else if (INTEGERS.containsKey(key)) {
                if (!value.isNumber()) continue;
                try {
                    String number = value.getAsString();
                    if (number.length() > 32) continue;
                    int integer = new BigDecimal(number).intValueExact();
                    if (INTEGERS.get(key).contains(integer)) result.put(key, integer);
                } catch (NumberFormatException | ArithmeticException invalid) {
                    // Ignore a malformed value without overwriting the user's setting.
                }
            } else if (ATTACHMENT_ORDER.equals(key) && value.isString()) {
                String order = validatedOrder(value.getAsString());
                if (order != null) result.put(key, order);
            }
        }
        return result;
    }

    public static int apply(SharedPreferences preferences, JsonElement section) {
        var values = decode(section);
        if (values.isEmpty()) return 0;
        SharedPreferences.Editor editor = preferences.edit();
        for (var entry : values.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Boolean) editor.putBoolean(entry.getKey(), (Boolean) value);
            else if (value instanceof Integer) editor.putInt(entry.getKey(), (Integer) value);
            else editor.putString(entry.getKey(), (String) value);
        }
        return editor.commit() ? values.size() : 0;
    }
}
