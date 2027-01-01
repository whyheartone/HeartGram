package app.heartgram.settings;

import android.content.SharedPreferences;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Explicit wire schema shared by the HeartGram JSON/cloud and .extera settings backups. */
public final class PortablePreferences {
    public static final String SECTION = "heartgram_ui";

    // Match exact keys, never prefixes: e.g. a folder-preview toggle is portable,
    // a per-folder record holding a user or filter ID is not.
    private static final Set<String> BOOLEANS = Set.of(
            "haptic_enabled", "haptic_group_navigation", "haptic_group_chat",
            "haptic_group_media", "haptic_group_player", "haptic_group_controls",
            "bubble_enabled", "bubble_other_themes", "bubble_out_enabled", "bubble_out_other_themes", "wallpaper_blur",
            "drawer_wallpaper", "player_sleep_timer_enabled", "voice_timestamp_bookmarks_enabled",
            "hg4_chat_search_smart", "folder_rich_previews", "monet_panels", "monet_bubbles",
            "monet_accents", "monet_expressive", "md3_expressive", "revision_diff", "jump_undo", "inline_highlights", "panel_pinch", "reply_thread_highlight",
            "storyPrivacyAlways", "battery_saver_effects", "message_menu_elevated",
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

    private static final Range HAPTIC_ACTION = new Range(0, 11);
    private static final Range ACTION_STRENGTH = new Range(1, 4);
    private static final Map<String, Range> INTEGERS = Map.ofEntries(
            integer("inline_highlight_types", 0, 15),
            integer("haptic_profile", 1, 3), integer("haptic_power", 0, 4), integer("haptic_density", 1, 3),
            Map.entry("haptic_tab", HAPTIC_ACTION), Map.entry("haptic_folder", HAPTIC_ACTION), Map.entry("haptic_open", HAPTIC_ACTION),
            Map.entry("haptic_back", HAPTIC_ACTION), Map.entry("haptic_list", HAPTIC_ACTION), Map.entry("haptic_context", HAPTIC_ACTION),
            Map.entry("haptic_menu_item", HAPTIC_ACTION), Map.entry("haptic_menu", HAPTIC_ACTION), Map.entry("haptic_reaction", HAPTIC_ACTION),
            Map.entry("haptic_reply", HAPTIC_ACTION), Map.entry("haptic_select", HAPTIC_ACTION), Map.entry("haptic_send", HAPTIC_ACTION),
            Map.entry("haptic_record", HAPTIC_ACTION), Map.entry("haptic_emoji", HAPTIC_ACTION), Map.entry("haptic_text", HAPTIC_ACTION),
            Map.entry("haptic_gallery", HAPTIC_ACTION), Map.entry("haptic_viewer", HAPTIC_ACTION), Map.entry("haptic_camera", HAPTIC_ACTION),
            Map.entry("haptic_editor", HAPTIC_ACTION), Map.entry("haptic_story", HAPTIC_ACTION), Map.entry("haptic_call", HAPTIC_ACTION),
            Map.entry("haptic_play", HAPTIC_ACTION), Map.entry("haptic_skip", HAPTIC_ACTION), Map.entry("haptic_seek", HAPTIC_ACTION),
            Map.entry("haptic_options", HAPTIC_ACTION), Map.entry("haptic_switch", HAPTIC_ACTION), Map.entry("haptic_slider", HAPTIC_ACTION),
            Map.entry("haptic_picker", HAPTIC_ACTION), Map.entry("haptic_drag", HAPTIC_ACTION), Map.entry("haptic_dialog", HAPTIC_ACTION),
            Map.entry("haptic_key", HAPTIC_ACTION), Map.entry("haptic_error", HAPTIC_ACTION), Map.entry("haptic_web", HAPTIC_ACTION),
            Map.entry("haptic_effect", HAPTIC_ACTION), Map.entry("haptic_boundary", HAPTIC_ACTION),
            integer("bubble_in_color", -16777216, 0), integer("bubble_out_color", -16777216, 0),
            integer("bubble_in_opacity", 20, 100), integer("bubble_out_opacity", 20, 100),
            integer("bubble_in_dim", -100, 100), integer("bubble_out_dim", -100, 100),
            integer("bubble_in_text", 0, 3), integer("bubble_out_text", 0, 3),
            integer("wallpaper_dim", 0, 100), integer("wallpaper_tint", 0, 40),
            integer("wallpaper_fps", 0, 60), integer("wallpaper_stop_minutes", 0, 60),
            integer("message_menu_style", 0, 3), integer("message_menu_opacity", 0, 100), integer("md3_menu_darkness", 0, 50),
            integer("emoji_grid", -1, 1), integer("gif_grid", -1, 1), integer("sticker_grid", -1, 1),
            integer("ws_mode", 0, 2), integer("font_choice", 0, Integer.MAX_VALUE), integer("font_fallback", 0, Integer.MAX_VALUE), integer("font_weight", 100, 900),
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
            integer("drawer_wallpaper_height", 150, 280), integer("drawer_wallpaper_zoom", 100, 300),
            integer("drawer_wallpaper_x", 0, 100), integer("drawer_wallpaper_y", 0, 100),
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

    private static final java.util.regex.Pattern SEASONAL = java.util.regex.Pattern.compile(
            "seasonal_(?:headerEffect_(?:FIREWORKS|SNOW|RAIN|GLASS|LEAVES|SAKURA|FIREFLIES)"
                    + "|(?:drawerEffect|wallpaperEffect)_(?:SNOW|RAIN|GLASS|LEAVES|SAKURA|FIREFLIES))_(?:angle|amount|spread)");

    private static Range rangeFor(String key) {
        if (key.startsWith("seasonal_") && SEASONAL.matcher(key).matches()) {
            if (key.endsWith("_angle")) return new Range(-60, 60);
            if (key.endsWith("_amount")) return new Range(25, 200);
            return key.endsWith("_RAIN_spread") || key.endsWith("_GLASS_spread") ? new Range(0, 100) : null;
        }
        if (key.startsWith("haptic_") && key.endsWith("_strength")) {
            Range action = INTEGERS.get(key.substring(0, key.length() - "_strength".length()));
            return action == HAPTIC_ACTION ? ACTION_STRENGTH : null;
        }
        return INTEGERS.get(key);
    }

    public static Map<String, Object> exportValues(Map<String, ?> stored) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (var entry : stored.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Boolean && BOOLEANS.contains(key)) {
                result.put(key, value);
            } else if (value instanceof String order && FontFallbacks.valid(key, order)) {
                result.put(key, order);
            } else if (value instanceof Integer number) {
                Range range = rangeFor(key);
                if (range != null && range.contains(number)) result.put(key, value);
            }
        }
        return result;
    }

    public static JsonObject exportJson(SharedPreferences preferences) {
        JsonObject result = new JsonObject();
        for (var entry : exportValues(preferences.getAll()).entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Boolean) result.addProperty(entry.getKey(), (Boolean) value);
            else if (value instanceof String order) result.addProperty(entry.getKey(), order);
            else if (value instanceof Integer) result.addProperty(entry.getKey(), (Integer) value);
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
            } else if (value.isString() && FontFallbacks.valid(key, value.getAsString())) {
                result.put(key, value.getAsString());
            } else if (value.isNumber()) {
                Range range = rangeFor(key);
                if (range == null) continue;
                try {
                    String number = value.getAsString();
                    if (number.length() > 32) continue;
                    int integer = new BigDecimal(number).intValueExact();
                    if (range.contains(integer)) result.put(key, integer);
                } catch (NumberFormatException | ArithmeticException invalid) {
                    // Ignore a malformed value without overwriting the user's setting.
                }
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
            else if (value instanceof String order) editor.putString(entry.getKey(), order);
            else if (value instanceof Integer) editor.putInt(entry.getKey(), (Integer) value);
        }
        if (values.get("font_choice") instanceof Integer primary && primary > 0
                && values.get("font_fallback") instanceof Integer backup
                && !values.containsKey(FontFallbacks.key(primary))) {
            editor.putString(FontFallbacks.key(primary), FontFallbacks.encode(FontFallbacks.read(primary, null, backup)));
        }
        // Importing an old backup over a split palette must replace both flags.
        for (String flag : new String[]{"enabled", "other_themes"}) {
            String out = "bubble_out_" + flag;
            if (values.get("bubble_" + flag) instanceof Boolean v && !section.getAsJsonObject().has(out)
                    && preferences.getAll().containsKey(out)) {
                editor.putBoolean(out, v);
            }
        }
        return editor.commit() ? values.size() : 0;
    }
}
