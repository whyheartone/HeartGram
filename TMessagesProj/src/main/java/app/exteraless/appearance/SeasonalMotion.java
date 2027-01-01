package app.exteraless.appearance;

import android.content.SharedPreferences;

import app.heartgram.HeartGramPrefs;

/** UI-thread snapshots. No preference access, key building or trigonometry on a cache hit. */
public final class SeasonalMotion {
    public enum Zone {
        HEADER("headerEffect"), DRAWER("drawerEffect"), WALLPAPER("wallpaperEffect");
        final String key;
        Zone(String key) { this.key = key; }
    }

    public final int angle, amount, spread;
    final float slope;

    SeasonalMotion(int angle, int amount, int spread) {
        this.angle = Math.max(-60, Math.min(60, angle));
        this.amount = Math.max(25, Math.min(200, amount));
        this.spread = Math.max(0, Math.min(100, spread));
        slope = (float) Math.tan(Math.toRadians(this.angle));
    }

    static SeasonalMotion defaults(SeasonalEffect kind) {
        return new SeasonalMotion(kind == SeasonalEffect.RAIN ? 10 : 0, 100, 80);
    }

    private static final SeasonalMotion[][] cache = new SeasonalMotion[Zone.values().length][SeasonalEffect.values().length];
    private static final SharedPreferences.OnSharedPreferenceChangeListener listener = (store, key) -> {
        if (key == null || key.startsWith("seasonal_")) clearCache();
    };
    private static boolean listening;

    public static void clearCache() {
        for (SeasonalMotion[] zone : cache) java.util.Arrays.fill(zone, null);
    }

    private static String prefix(Zone zone, SeasonalEffect kind) {
        return "seasonal_" + zone.key + "_" + kind.name() + "_";
    }

    public static SeasonalMotion get(Zone zone, SeasonalEffect kind) {
        SeasonalMotion[] table = cache[zone.ordinal()];
        int index = kind.ordinal();
        if (table[index] != null) return table[index];
        SharedPreferences store = HeartGramPrefs.prefs();
        if (!listening) {
            store.registerOnSharedPreferenceChangeListener(listener);
            listening = true;
        }
        SeasonalMotion initial = defaults(kind);
        String key = prefix(zone, kind);
        return table[index] = new SeasonalMotion(store.getInt(key + "angle", initial.angle),
                store.getInt(key + "amount", initial.amount), store.getInt(key + "spread", initial.spread));
    }

    void write(SharedPreferences.Editor editor, Zone zone, SeasonalEffect kind) {
        String key = prefix(zone, kind);
        editor.putInt(key + "angle", angle).putInt(key + "amount", amount);
        if (kind == SeasonalEffect.RAIN || kind == SeasonalEffect.GLASS) editor.putInt(key + "spread", spread);
    }
}
