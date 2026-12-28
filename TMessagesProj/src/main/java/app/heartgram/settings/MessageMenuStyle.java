package app.heartgram.settings;

import static app.heartgram.HeartGramLabels.tr;

import android.content.SharedPreferences;

import app.exteraless.appearance.AppearanceConfig;
import app.heartgram.HeartGramPrefs;
import app.heartgram.tiles.ChatTiles;

public enum MessageMenuStyle {
    STANDARD(0, "Обычное", "Standard"),
    GLASS(1, "Стекло", "Glass"),
    MATERIAL(2, "Material 3", "Material 3"),
    SEPARATE(3, "Material 3 без подложки", "Material 3 without background");

    private final int id;
    private final String ru, en;

    MessageMenuStyle(int id, String ru, String en) {
        this.id = id;
        this.ru = ru;
        this.en = en;
    }

    public String label() {
        return tr(ru, en);
    }

    public String shortLabel() {
        return this == SEPARATE ? tr("M3 без фона", "M3 · no fill") : label();
    }

    public int rowHeightDp() {
        // Preserve the text size. Glass/Material rows have a roomier touch target.
        return this == STANDARD ? 48 : 52;
    }

    public static final int MIN_ROW_WIDTH_DP = 200;

    public boolean tiles() {
        return this == MATERIAL || this == SEPARATE;
    }

    public static MessageMenuStyle current() {
        SharedPreferences prefs = HeartGramPrefs.prefs();
        if (prefs.contains("message_menu_style")) {
            int id = prefs.getInt("message_menu_style", 0);
            for (MessageMenuStyle style : values()) if (style.id == id) return style;
            return STANDARD;
        }
        // An explicitly saved legacy glass choice also belongs to this menu, not to the global grid.
        if (AppearanceConfig.glassMessageMenu()) return GLASS;
        if (ChatTiles.menus()) return ChatTiles.menuNoBacking() ? SEPARATE : MATERIAL;
        return STANDARD;
    }

    public void select() {
        HeartGramPrefs.prefs().edit().putInt("message_menu_style", id).apply();
    }

    public static int opacity() {
        return Math.max(0, Math.min(100, HeartGramPrefs.prefs().getInt("message_menu_opacity", 0)));
    }

    static void setOpacity(int value) {
        HeartGramPrefs.prefs().edit().putInt("message_menu_opacity", value).apply();
    }

    public static float tint(boolean dark) {
        int value = opacity();
        return value == 0 ? (dark ? .80f : .76f) : value / 100f;
    }

    public static boolean elevated() {
        return HeartGramPrefs.prefs().getBoolean("message_menu_elevated", false);
    }

    static void setElevated(boolean enabled) {
        HeartGramPrefs.prefs().edit().putBoolean("message_menu_elevated", enabled).apply();
    }
}
