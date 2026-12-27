package tw.nekomimi.nekogram.helpers;

import static org.telegram.ui.Components.Switch.SWITCH_STYLE_MD3;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Build;
import android.os.PatternMatcher;

import androidx.core.graphics.ColorUtils;

import com.google.android.material.color.utilities.Blend;
import com.google.android.material.color.utilities.Hct;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

import java.util.HashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import xyz.nextalone.nagram.NaConfig;

public class MonetHelper {
    private static final float DARK_NAME_SOFTEN_RATIO = 0.22f;
    private static final HashMap<String, Integer> ids = new HashMap<>() {{
        put("a1_0", android.R.color.system_accent1_0);
        put("a1_10", android.R.color.system_accent1_10);
        put("a1_50", android.R.color.system_accent1_50);
        put("a1_100", android.R.color.system_accent1_100);
        put("a1_200", android.R.color.system_accent1_200);
        put("a1_300", android.R.color.system_accent1_300);
        put("a1_400", android.R.color.system_accent1_400);
        put("a1_500", android.R.color.system_accent1_500);
        put("a1_600", android.R.color.system_accent1_600);
        put("a1_700", android.R.color.system_accent1_700);
        put("a1_800", android.R.color.system_accent1_800);
        put("a1_900", android.R.color.system_accent1_900);
        put("a1_1000", android.R.color.system_accent1_1000);
        put("a2_0", android.R.color.system_accent2_0);
        put("a2_10", android.R.color.system_accent2_10);
        put("a2_50", android.R.color.system_accent2_50);
        put("a2_100", android.R.color.system_accent2_100);
        put("a2_200", android.R.color.system_accent2_200);
        put("a2_300", android.R.color.system_accent2_300);
        put("a2_400", android.R.color.system_accent2_400);
        put("a2_500", android.R.color.system_accent2_500);
        put("a2_600", android.R.color.system_accent2_600);
        put("a2_700", android.R.color.system_accent2_700);
        put("a2_800", android.R.color.system_accent2_800);
        put("a2_900", android.R.color.system_accent2_900);
        put("a2_1000", android.R.color.system_accent2_1000);
        put("a3_0", android.R.color.system_accent3_0);
        put("a3_10", android.R.color.system_accent3_10);
        put("a3_50", android.R.color.system_accent3_50);
        put("a3_100", android.R.color.system_accent3_100);
        put("a3_200", android.R.color.system_accent3_200);
        put("a3_300", android.R.color.system_accent3_300);
        put("a3_400", android.R.color.system_accent3_400);
        put("a3_500", android.R.color.system_accent3_500);
        put("a3_600", android.R.color.system_accent3_600);
        put("a3_700", android.R.color.system_accent3_700);
        put("a3_800", android.R.color.system_accent3_800);
        put("a3_900", android.R.color.system_accent3_900);
        put("a3_1000", android.R.color.system_accent3_1000);
        put("n1_0", android.R.color.system_neutral1_0);
        put("n1_10", android.R.color.system_neutral1_10);
        put("n1_50", android.R.color.system_neutral1_50);
        put("n1_100", android.R.color.system_neutral1_100);
        put("n1_200", android.R.color.system_neutral1_200);
        put("n1_300", android.R.color.system_neutral1_300);
        put("n1_400", android.R.color.system_neutral1_400);
        put("n1_500", android.R.color.system_neutral1_500);
        put("n1_600", android.R.color.system_neutral1_600);
        put("n1_700", android.R.color.system_neutral1_700);
        put("n1_800", android.R.color.system_neutral1_800);
        put("n1_900", android.R.color.system_neutral1_900);
        put("n1_1000", android.R.color.system_neutral1_1000);
        put("n2_0", android.R.color.system_neutral2_0);
        put("n2_10", android.R.color.system_neutral2_10);
        put("n2_50", android.R.color.system_neutral2_50);
        put("n2_100", android.R.color.system_neutral2_100);
        put("n2_200", android.R.color.system_neutral2_200);
        put("n2_300", android.R.color.system_neutral2_300);
        put("n2_400", android.R.color.system_neutral2_400);
        put("n2_500", android.R.color.system_neutral2_500);
        put("n2_600", android.R.color.system_neutral2_600);
        put("n2_700", android.R.color.system_neutral2_700);
        put("n2_800", android.R.color.system_neutral2_800);
        put("n2_900", android.R.color.system_neutral2_900);
        put("n2_1000", android.R.color.system_neutral2_1000);
        put("monetRedLight", R.color.monetRedLight);
        put("monetRedDark", R.color.monetRedDark);
        put("monetRedCall", R.color.monetRedCall);
        put("monetGreenCall", R.color.monetGreenCall);
    }};

    private static final HashMap<String, Integer> avatarBaseColors = new HashMap<>() {{
        put("monetAvatarRed", 0xffFF845E);
        put("monetAvatarOrange", 0xffFEBB5B);
        put("monetAvatarViolet", 0xffB694F9);
        put("monetAvatarGreen", 0xff9AD164);
        put("monetAvatarCyan", 0xff5BCBE3);
        put("monetAvatarBlue", 0xff5CAFFA);
        put("monetAvatarPink", 0xffFF8AAC);
        put("monetAvatarNameRed", 0xffCC5049);
        put("monetAvatarNameOrange", 0xffD67722);
        put("monetAvatarNameViolet", 0xff955CDB);
        put("monetAvatarNameGreen", 0xff40A920);
        put("monetAvatarNameCyan", 0xff309EBA);
        put("monetAvatarNameBlue", 0xff368AD1);
        put("monetAvatarNamePink", 0xffC7508B);
        put("monetAvatarNameDarkRed", 0xffCC5049);
        put("monetAvatarNameDarkOrange", 0xffD67722);
        put("monetAvatarNameDarkViolet", 0xff955CDB);
        put("monetAvatarNameDarkGreen", 0xff40A920);
        put("monetAvatarNameDarkCyan", 0xff309EBA);
        put("monetAvatarNameDarkBlue", 0xff368AD1);
        put("monetAvatarNameDarkPink", 0xffC7508B);
    }};

    private static final HashMap<String, Integer> harmonizedColors = new HashMap<>() {{
        put("monetYellow", 0xffffb74d);
        put("monetGreen", 0xff4caf50);
        put("monetCodeKeyword", 0xffe05356);
        put("monetCodeOperator", 0xff4dbbff);
        put("monetCodeConstant", 0xff7f79f3);
        put("monetCodeString", 0xff37c123);
        put("monetCodeNumber", 0xff327fe5);
        put("monetCodeFunction", 0xfff28c39);
    }};

    private static final java.util.Set<String> LINK_TEXT_KEYS = new java.util.HashSet<>(java.util.Arrays.asList(
            "chat_messageLinkIn",
            "chat_messageLinkOut",
            "windowBackgroundWhiteLinkText",
            "dialogTextLink"
    ));
    private static final double NEUTRAL_ACCENT_CHROMA_THRESHOLD = 8.0;
    private static final double FALLBACK_LINK_HUE = 250.0;
    private static final double FALLBACK_LINK_CHROMA = 70.0;

    private static final HashMap<String, Integer> materialColors = new HashMap<>() {{
        put("mBlack", 0xff000000);
        put("mWhite", 0xffffffff);
        put("mRed200", 0xffef9a9a);
        put("mRed500", 0xfff44336);
        put("mRed800", 0xffc62828);
        put("mGreen200", 0xffa5d6a7);
        put("mGreen500", 0xff4caf50);
        put("mGreen800", 0xff2e7d32);
    }};

    private static final HashMap<String, Integer> constantColors = new HashMap<>() {{
        put("white", 0xffffffff);
        put("black", 0xff000000);
        put("transparent", 0x00000000);
        put("error_light", 0xffb3261e);
        put("on_error_light", 0xffffffff);
        put("error_container_light", 0xfff9dedc);
        put("on_error_container_light", 0xff410e0b);
        put("error_dark", 0xfff2b8b5);
        put("on_error_dark", 0xff601410);
        put("error_container_dark", 0xff8c1d18);
        put("on_error_container_dark", 0xfff9dedc);
    }};

    private static final HashMap<String, Integer> paletteSeeds = new HashMap<>() {{
        put("blue", 0xff0000ff);
        put("red", 0xffff0000);
        put("green", 0xff00ff00);
        put("orange", 0xffffaa00);
        put("violet", 0xffeb00ff);
        put("pink", 0xffff32ac);
        put("cyan", 0xff14aaac);
    }};

    private static final HashMap<String, String> tonalPalettes = new HashMap<>() {{
        put("primary", "a1");
        put("secondary", "a2");
        put("tertiary", "a3");
        put("neutral", "n1");
        put("neutral_variant", "n2");
    }};

    private static final HashMap<Integer, Integer> toneToShade = new HashMap<>() {{
        put(100, 0);
        put(99, 10);
        put(95, 50);
        put(90, 100);
        put(80, 200);
        put(70, 300);
        put(60, 400);
        put(50, 500);
        put(40, 600);
        put(30, 700);
        put(20, 800);
        put(10, 900);
        put(0, 1000);
    }};

    private static final HashMap<String, String> lightRoles = new HashMap<>() {{
        put("primary", "a1:40");
        put("on_primary", "a1:100");
        put("primary_container", "a1:90");
        put("on_primary_container", "a1:10");
        put("inverse_primary", "a1:80");
        put("surface_tint", "a1:40");
        put("secondary", "a2:40");
        put("on_secondary", "a2:100");
        put("secondary_container", "a2:90");
        put("on_secondary_container", "a2:10");
        put("tertiary", "a3:40");
        put("on_tertiary", "a3:100");
        put("tertiary_container", "a3:90");
        put("on_tertiary_container", "a3:10");
        put("background", "n2:98");
        put("on_background", "n2:10");
        put("surface", "n2:98");
        put("on_surface", "n2:10");
        put("surface_variant", "n2:90");
        put("on_surface_variant", "n2:30");
        put("inverse_surface", "n2:20");
        put("inverse_on_surface", "n2:95");
        put("outline", "n2:50");
        put("outline_variant", "n2:80");
        put("scrim", "n2:0");
        put("shadow", "n2:0");
        put("surface_bright", "n2:98");
        put("surface_dim", "n2:87");
        put("surface_container", "n2:94");
        put("surface_container_high", "n2:92");
        put("surface_container_highest", "n2:90");
        put("surface_container_low", "n2:96");
        put("surface_container_lowest", "n2:100");
    }};

    private static final HashMap<String, String> darkRoles = new HashMap<>() {{
        put("primary", "a1:80");
        put("on_primary", "a1:20");
        put("primary_container", "a1:30");
        put("on_primary_container", "a1:90");
        put("inverse_primary", "a1:40");
        put("surface_tint", "a1:80");
        put("secondary", "a2:80");
        put("on_secondary", "a2:20");
        put("secondary_container", "a2:30");
        put("on_secondary_container", "a2:90");
        put("tertiary", "a3:80");
        put("on_tertiary", "a3:20");
        put("tertiary_container", "a3:30");
        put("on_tertiary_container", "a3:90");
        put("background", "n2:6");
        put("on_background", "n2:90");
        put("surface", "n2:6");
        put("on_surface", "n2:90");
        put("surface_variant", "n2:30");
        put("on_surface_variant", "n2:80");
        put("inverse_surface", "n2:90");
        put("inverse_on_surface", "n2:20");
        put("outline", "n2:60");
        put("outline_variant", "n2:30");
        put("scrim", "n2:0");
        put("shadow", "n2:0");
        put("surface_bright", "n2:24");
        put("surface_dim", "n2:6");
        put("surface_container", "n2:12");
        put("surface_container_high", "n2:17");
        put("surface_container_highest", "n2:22");
        put("surface_container_low", "n2:10");
        put("surface_container_lowest", "n2:4");
    }};

    private static final HashMap<String, String> fixedRoles = new HashMap<>() {{
        put("primary_fixed", "a1:90");
        put("primary_fixed_dim", "a1:80");
        put("on_primary_fixed_dim", "a1:80");
        put("on_primary_fixed", "a1:10");
        put("on_primary_fixed_variant", "a1:30");
        put("secondary_fixed", "a2:90");
        put("secondary_fixed_dim", "a2:80");
        put("on_secondary_fixed_dim", "a2:80");
        put("on_secondary_fixed", "a2:10");
        put("on_secondary_fixed_variant", "a2:30");
        put("tertiary_fixed", "a3:90");
        put("tertiary_fixed_dim", "a3:80");
        put("on_tertiary_fixed_dim", "a3:80");
        put("on_tertiary_fixed", "a3:10");
        put("on_tertiary_fixed_variant", "a3:30");
    }};

    private static final HashMap<Integer, Integer> fixedTones = new HashMap<>();
    static {
        // Legacy Android palette shade IDs encode a tone, not the current wallpaper color.
        for (String palette : tonalPalettes.values()) {
            for (Integer tone : toneToShade.keySet()) {
                Integer id = ids.get(palette + "_" + toneToShade.get(tone));
                if (id != null) fixedTones.put(id, tone);
            }
        }
    }

    private static String themeScope(String key, String token) {
        if (key.startsWith("chat_out") || key.equals("chat_messageTextOut") || key.equals("chat_messageLinkOut")) {
            return "monet_bubbles";
        }
        if (key.startsWith("chat_wallpaper") || key.startsWith("chat_inBubble")
                || key.equals("dialogBackground") || key.equals("dialogBackgroundGray")
                || key.equals("windowBackgroundWhite") || key.equals("windowBackgroundGray")
                || key.equals("actionBarDefault") || key.equals("actionBarDefaultSubmenuBackground")
                || token.startsWith("n1_") || token.startsWith("n2_") || token.startsWith("neutral")
                || token.startsWith("surface_") || token.startsWith("on_surface_")
                || token.startsWith("background_") || token.startsWith("on_background_")
                || token.startsWith("outline")) {
            return "monet_panels";
        }
        return "monet_accents";
    }

    public static boolean isBuiltInAsset(String assetName) {
        return "monet_light.attheme".equals(assetName) || "monet_dark.attheme".equals(assetName)
                || "monet_amoled.attheme".equals(assetName) || "monet_light_gram.attheme".equals(assetName)
                || "monet_dark_gram.attheme".equals(assetName) || "monet_amoled_gram.attheme".equals(assetName);
    }

    private static boolean scopeEnabled(String scope) {
        return ApplicationLoader.applicationContext == null
                || app.heartgram.HeartGramPrefs.prefs().getBoolean(scope, true);
    }

    public static Integer getThemeColorOrNull(String token, String key) {
        return getColorOrNull(token, key, scopeEnabled(themeScope(key, token)));
    }

    public static int getThemePreviewColor(String token, String key) {
        Integer value = getThemeColorOrNull(token, key);
        return value != null ? value : 0;
    }

    public static int getUiAccentColor(String token) {
        Integer value = getUiAccentColorOrNull(token);
        return value != null ? value : 0;
    }

    public static Integer getUiAccentColorOrNull(String token) {
        Theme.ThemeInfo active = Theme.getActiveTheme();
        return getColorOrNull(token, null,
                active == null || !active.isMonet() || scopeEnabled("monet_accents"));
    }

    private static final Pattern MODIFIER_PATTERN = Pattern.compile("^([^(]+)\\(([^)]+)\\)?$");
    private static final String ACTION_OVERLAY_CHANGED = "android.intent.action.OVERLAY_CHANGED";
    private static final HashMap<String, Integer> tokenCache = new HashMap<>();
    private static final OverlayChangeReceiver overlayChangeReceiver = new OverlayChangeReceiver();
    private static int cacheGeneration;
    // Keep a raw system snapshot separate from the resolved (possibly custom) palette.
    private static int[] lastSystemPalette;

    public static int getColor(String color) {
        Integer resolved = getColorOrNull(color);
        if (resolved == null) {
            FileLog.e("Error loading color " + color);
            return 0;
        }
        return resolved;
    }

    public static Integer getColorOrNull(String color) {
        return getColorOrNull(color, null);
    }

    public static Integer getColorOrNull(String color, String key) {
        return getColorOrNull(color, key, true);
    }

    private static Integer getColorOrNull(String color, String key, boolean dynamic) {
        try {
            String rawColor = color == null ? "" : color.trim();
            if (rawColor.isEmpty()) {
                return null;
            }

            int saturation = 100;
            int lightness = 100;
            int alpha = 100;
            int tone = -1;
            int chroma = 100;

            Matcher matcher = rawColor.indexOf('(') < 0 ? null : MODIFIER_PATTERN.matcher(rawColor);
            if (matcher != null && matcher.find()) {
                String base = matcher.group(1);
                String params = matcher.group(2);
                if (base == null || params == null) {
                    return null;
                }
                rawColor = base.trim();
                for (String param : params.split(",")) {
                    String[] parts = param.split("=");
                    if (parts.length != 2) {
                        continue;
                    }
                    int parsed;
                    try {
                        parsed = Integer.parseInt(parts[1].trim());
                    } catch (NumberFormatException ignore) {
                        continue;
                    }
                    switch (parts[0].trim()) {
                        case "s":
                            saturation = parsed;
                            break;
                        case "l":
                            lightness = parsed;
                            break;
                        case "a":
                            alpha = parsed;
                            break;
                        case "t":
                            tone = Math.max(0, Math.min(100, parsed));
                            break;
                        case "c":
                            chroma = Math.max(0, Math.min(400, parsed));
                            break;
                    }
                }
            }

            Integer resolved = resolveToken(rawColor, dynamic);
            if (resolved == null) {
                return null;
            }

            int value = resolved;
            if (tone >= 0 || chroma != 100) {
                Hct hct = Hct.fromInt(value);
                value = Hct.from(hct.getHue(), hct.getChroma() * chroma / 100.0, tone >= 0 ? tone : hct.getTone()).toInt();
            }
            if (saturation != 100) {
                value = ColorUtils.blendARGB(0xffffffff, value, saturation / 100f);
            }
            if (lightness != 100) {
                value = ColorUtils.blendARGB(0xff000000, value, lightness / 100f);
            }
            if (alpha != 100) {
                value = ColorUtils.setAlphaComponent(value, (int) (alpha * 2.55f));
            }
            if (dynamic && key != null && LINK_TEXT_KEYS.contains(key) && isAccentToken(rawColor) && isAccentPaletteNeutral()) {
                return makeChromaticLink(value);
            }
            return value;
        } catch (Exception e) {
            FileLog.e("Error loading color " + color, e);
            return null;
        }
    }

    public static void invalidateCache() {
        synchronized (tokenCache) {
            tokenCache.clear();
            cacheGeneration++;
            frameworkRolesTrusted = null;
        }
    }

    private static Integer resolveToken(String token, boolean dynamic) {
        String cacheKey = dynamic ? token : "fixed:" + token;
        final int generation;
        synchronized (tokenCache) {
            generation = cacheGeneration;
            Integer cached = tokenCache.get(cacheKey);
            if (cached != null) {
                return cached;
            }
        }
        Integer resolved = computeToken(token, dynamic);
        if (resolved != null) {
            synchronized (tokenCache) {
                // A background .attheme parse can finish after a seed or overlay change.
                if (generation == cacheGeneration) {
                    tokenCache.put(cacheKey, resolved);
                }
            }
        }
        return resolved;
    }

    private static boolean isAccentToken(String token) {
        if (token.startsWith("monet_")) {
            token = token.substring(6);
        }
        if (token.startsWith("on_")) {
            token = token.substring(3);
        }
        return token.startsWith("a1_") || token.startsWith("a2_") || token.startsWith("a3_")
                || token.startsWith("primary") || token.startsWith("secondary")
                || token.startsWith("tertiary") || token.startsWith("inverse_primary")
                || token.startsWith("surface_tint");
    }

    private static boolean isAccentPaletteNeutral() {
        try {
            return Hct.fromInt(paletteColor("a1", android.R.color.system_accent1_500)).getChroma()
                    < NEUTRAL_ACCENT_CHROMA_THRESHOLD;
        } catch (Exception e) {
            return false;
        }
    }

    private static int makeChromaticLink(int original) {
        double tone = Hct.fromInt(original).getTone();
        int argb = Hct.from(FALLBACK_LINK_HUE, FALLBACK_LINK_CHROMA, tone).toInt();
        return ColorUtils.setAlphaComponent(argb, Color.alpha(original));
    }

    private static boolean expressivePalette() {
        return app.heartgram.HeartGramPrefs.prefs().getBoolean("monet_expressive", false);
    }

    public static int customSeed() {
        return app.heartgram.HeartGramPrefs.prefs().getInt("monet_seed", 0);
    }

    public static void applyCustomSeed(int seed) {
        app.heartgram.HeartGramPrefs.prefs().edit().putInt("monet_seed", seed).apply();
        lastSystemPalette = readSystemPalette();
        refreshPalette();
    }

    public static void refreshPalette() {
        invalidateCache();
        Theme.refreshMonetPreviews();
        Theme.ThemeInfo active = Theme.getActiveTheme();
        if (active == null || !active.isMonet()) return;
        boolean night = Theme.isCurrentThemeNight();
        Theme.refreshActiveMonetColors();
        // Rebind existing fragments; null means do not re-save/reselect the theme.
        NotificationCenter.getGlobalInstance().postNotificationName(
                NotificationCenter.needSetDayNightTheme, null, night, null, -1);
    }

    private static int paletteColor(String palette, int id) {
        return paletteColor(palette, id, true);
    }

    private static int systemColor(int id) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                return ApplicationLoader.applicationContext.getColor(id);
            } catch (android.content.res.Resources.NotFoundException ignored) {
                // Some ROMs omit the wallpaper palette.
            }
        }
        return 0;
    }

    private static int paletteColor(String palette, int id, boolean dynamic) {
        if (!dynamic) {
            Integer tone = fixedTones.get(id);
            if (tone != null) {
                // Wallpaper-independent, muted blue reference. Keep each role's tone to
                // preserve the contrast pairs and the classic/dark/AMOLED distinctions.
                double chroma = switch (palette) {
                    case "a1" -> 45;
                    case "a2" -> 14;
                    case "a3" -> 26;
                    case "n1", "n2" -> 0;
                    default -> 0;
                };
                return Hct.from("a3".equals(palette) ? 312 : 252, chroma, tone).toInt();
            }
        }
        int system = systemColor(id);
        int seed = customSeed();
        boolean expressive = expressivePalette();
        if (seed == 0 && !expressive && system != 0) return system;
        if (seed == 0) seed = systemColor(android.R.color.system_accent1_600);
        if (seed == 0) seed = 0xff4285f4;
        Hct source = Hct.fromInt(seed);
        double chroma = switch (palette) {
            case "a1" -> source.getChroma();
            case "a2" -> Math.min(20, source.getChroma());
            case "a3" -> Math.min(32, source.getChroma());
            case "n1" -> Math.min(5, source.getChroma());
            case "n2" -> Math.min(9, source.getChroma());
            default -> -1;
        };
        if (chroma < 0) return system;
        double hue = source.getHue() + ("a3".equals(palette) ? 60 : 0);
        if (expressive) {
            hue = source.getHue() + switch (palette) {
                case "a1" -> 240;
                case "a2" -> 45;
                case "a3" -> 120;
                default -> 15;
            };
            chroma = switch (palette) {
                case "a1" -> 40;
                case "a2" -> 24;
                case "a3" -> 32;
                case "n1" -> 8;
                default -> 12;
            };
        }
        return Hct.from(hue, chroma, system == 0 ? fixedTones.getOrDefault(id, 50) : Hct.fromInt(system).getTone()).toInt();
    }

    private static Integer computeToken(String token, boolean dynamic) {
        if (token.startsWith("monet_")) {
            return resolveToken(token.substring(6), dynamic);
        }
        Integer harmonized = harmonizedColors.get(token);
        if (harmonized != null) {
            return harmonizeColor(harmonized, dynamic);
        }
        Integer constant = constantColors.get(token);
        if (constant != null) {
            return constant;
        }

        Integer id = ids.get(token);
        if (id != null) {
            return paletteColor(token.split("_", 2)[0], id, dynamic);
        }

        Integer avatarBaseColor = avatarBaseColors.get(token);
        if (avatarBaseColor != null) {
            int harmonizedColor = harmonizeColor(avatarBaseColor, dynamic);
            if (token.startsWith("monetAvatarNameDark")) {
                return softenColorForDarkText(harmonizedColor, dynamic);
            }
            return harmonizedColor;
        }

        Integer materialColor = materialColors.get(token);
        if (materialColor != null) {
            if (token.startsWith("mRed") || token.startsWith("mGreen")) {
                return harmonizeColor(materialColor, dynamic);
            }
            return materialColor;
        }

        Integer role = resolveRole(token, dynamic);
        if (role != null) {
            return role;
        }

        int lastUnderscore = token.lastIndexOf('_');
        if (lastUnderscore <= 0 || lastUnderscore >= token.length() - 1) {
            return null;
        }
        String prefix = token.substring(0, lastUnderscore);
        String suffix = token.substring(lastUnderscore + 1);
        if (!isDigitsOnly(suffix)) {
            return null;
        }
        int number = Integer.parseInt(suffix);

        String tonalPalette = tonalPalettes.get(prefix);
        if (tonalPalette != null) {
            Integer shade = toneToShade.get(number);
            if (shade == null) {
                return null;
            }
            Integer shadeId = ids.get(tonalPalette + "_" + shade);
            if (shadeId == null) {
                return null;
            }
            return paletteColor(tonalPalette, shadeId, dynamic);
        }

        Integer seed = paletteSeeds.get(prefix);
        if (seed != null && number >= 0 && number <= 100) {
            return getCustomPaletteColor(seed, number, dynamic);
        }

        Integer base = resolveToken(prefix, dynamic);
        if (base != null) {
            return darkenByPercent(base, number);
        }
        return null;
    }

    private static Integer resolveRole(String token, boolean dynamic) {
        String mode;
        if (token.endsWith("_light")) {
            mode = "light";
        } else if (token.endsWith("_dark")) {
            mode = "dark";
        } else {
            String fixed = fixedRoles.get(token);
            return fixed == null ? null : resolveRoleTone(fixed, dynamic);
        }

        String role = token.substring(0, token.length() - mode.length() - 1);
        String tone = "light".equals(mode) ? lightRoles.get(role) : darkRoles.get(role);
        if (tone == null) {
            return null;
        }

        Integer framework = dynamic && customSeed() == 0 && !expressivePalette() ? resolveFrameworkRole(role, mode) : null;
        if (framework != null) {
            return framework;
        }
        return resolveRoleTone(tone, dynamic);
    }

    private static Boolean frameworkRolesTrusted;

    private static final String[][] ROLE_PROBES = {
            {"primary", "dark"},
            {"surface", "dark"},
            {"primary", "light"},
            {"surface", "light"},
    };

    private static final int ROLE_PROBE_TOLERANCE = 24;

    private static boolean frameworkRolesMatchPalettes() {
        final int generation;
        synchronized (tokenCache) {
            if (frameworkRolesTrusted != null) {
                return frameworkRolesTrusted;
            }
            generation = cacheGeneration;
        }
        boolean trusted = true;
        int checked = 0;
        for (String[] probe : ROLE_PROBES) {
            String descriptor = "light".equals(probe[1])
                    ? lightRoles.get(probe[0]) : darkRoles.get(probe[0]);
            if (descriptor == null) {
                continue;
            }
            Integer framework = readFrameworkRole(probe[0], probe[1]);
            Integer computed = resolveRoleTone(descriptor, true);
            if (framework == null || computed == null) {
                continue;
            }
            checked++;
            if (channelDistance(framework, computed) > ROLE_PROBE_TOLERANCE) {
                trusted = false;
                break;
            }
        }
        if (checked == 0) {
            trusted = false;
        }
        synchronized (tokenCache) {
            if (generation == cacheGeneration) {
                frameworkRolesTrusted = trusted;
            }
        }
        return trusted;
    }

    private static int channelDistance(int a, int b) {
        return Math.max(Math.max(
                Math.abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)),
                Math.abs(android.graphics.Color.green(a) - android.graphics.Color.green(b))),
                Math.abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b)));
    }

    private static Integer resolveFrameworkRole(String role, String mode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return null;
        }
        if (!frameworkRolesMatchPalettes()) {
            return null;
        }
        return readFrameworkRole(role, mode);
    }

    private static Integer readFrameworkRole(String role, String mode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return null;
        }
        try {
            Context context = ApplicationLoader.applicationContext;
            if (context == null) {
                return null;
            }
            int id = context.getResources().getIdentifier(
                    "system_" + role + "_" + mode, "color", "android");
            if (id == 0) {
                return null;
            }
            return context.getColor(id);
        } catch (Exception ignore) {
            return null;
        }
    }

    private static Integer resolveRoleTone(String descriptor, boolean dynamic) {
        int separator = descriptor.indexOf(':');
        String palette = descriptor.substring(0, separator);
        int tone = Integer.parseInt(descriptor.substring(separator + 1));

        Integer shade = toneToShade.get(tone);
        if (shade != null) {
            Integer shadeId = ids.get(palette + "_" + shade);
            if (shadeId == null) {
                return null;
            }
            return paletteColor(palette, shadeId, dynamic);
        }

        Integer keyId = ids.get(palette + "_600");
        if (keyId == null) {
            return null;
        }
        return setLuminance(paletteColor(palette, keyId, dynamic), tone);
    }

    private static int setLuminance(int color, double luminance) {
        if (luminance < 0.0001d || luminance > 99.9999d) {
            return com.google.android.material.color.utilities.ColorUtils.argbFromLstar(luminance);
        }
        Hct source = Hct.fromInt(color);
        return Hct.from(source.getHue(), source.getChroma(), luminance).toInt();
    }

    private static int getCustomPaletteColor(int seed, int tone, boolean dynamic) {
        int accentColor = paletteColor("a1", android.R.color.system_accent1_500, dynamic);
        Hct source = Hct.fromInt(Blend.harmonize(seed, accentColor));
        Hct target = Hct.fromInt(accentColor);
        Hct matched = Hct.fromInt(
                Hct.from(source.getHue(), target.getChroma() * 0.9d, source.getTone()).toInt());
        return Hct.from(matched.getHue(), matched.getChroma(), tone).toInt();
    }

    public static int harmonizeColor(int baseColor) {
        Theme.ThemeInfo active = Theme.getActiveTheme();
        boolean dynamic = active == null || !active.isMonet() || scopeEnabled("monet_accents");
        return harmonizeColor(baseColor, dynamic);
    }

    private static int harmonizeColor(int baseColor, boolean dynamic) {
        int accentColor = paletteColor("a1", android.R.color.system_accent1_600, dynamic);
        return Blend.harmonize(baseColor, accentColor);
    }

    private static int softenColorForDarkText(int color, boolean dynamic) {
        int neutralTextColor = paletteColor("n1", android.R.color.system_neutral1_50, dynamic);
        return ColorUtils.blendARGB(color, neutralTextColor, DARK_NAME_SOFTEN_RATIO);
    }

    private static int darkenByPercent(int color, int percent) {
        int normalizedPercent = Math.max(1, Math.min(100, percent));
        if (normalizedPercent == 100) {
            return color;
        }

        float[] hsl = new float[3];
        ColorUtils.colorToHSL(color, hsl);
        hsl[2] = Math.max(0f, Math.min(1f, hsl[2] * normalizedPercent / 100f));

        return ColorUtils.setAlphaComponent(ColorUtils.HSLToColor(hsl), Color.alpha(color));
    }

    private static boolean isDigitsOnly(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        return !value.isEmpty();
    }

    public static boolean useMonetMd3Colors() {
        return NaConfig.INSTANCE.getSwitchStyle().Int() == SWITCH_STYLE_MD3
            && Theme.getActiveTheme() != null
            && Theme.getActiveTheme().isMonet();
    }

    public static void registerOverlayReceiver() {
        try {
            Context context = ApplicationLoader.applicationContext;
            if (context != null) {
                overlayChangeReceiver.register(context);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static class OverlayChangeReceiver extends BroadcastReceiver {
        private boolean registered;

        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !ACTION_OVERLAY_CHANGED.equals(intent.getAction())) {
                return;
            }
            lastSystemPalette = readSystemPalette();
            refreshPalette();
        }

        void register(Context context) {
            if (registered) {
                return;
            }
            IntentFilter filter = new IntentFilter(ACTION_OVERLAY_CHANGED);
            filter.addDataScheme("package");
            filter.addDataSchemeSpecificPart("android", PatternMatcher.PATTERN_LITERAL);
            context.registerReceiver(this, filter);
            registered = true;
        }
    }

    /**
     * Refresh Monet theme if the system color has changed.
     * Called in LaunchActivity.onResume()
     */
    public static void refreshMonetThemeIfChanged() {
        int[] current = readSystemPalette();
        if (current == null) return;
        boolean changed = lastSystemPalette != null && !java.util.Arrays.equals(lastSystemPalette, current);
        lastSystemPalette = current;
        if (changed) {
            refreshPalette();
        }
    }

    private static int[] readSystemPalette() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return new int[] { customSeed() };
        if (ApplicationLoader.applicationContext == null) return null;
        // Never probe via getColor(): that would compare the cached color to itself
        // whenever an OEM missed the overlay broadcast. Check inactive previews too.
        // An unavailable tone is a valid snapshot value on ROMs with a partial palette.
        try {
            return new int[] {
                    systemColor(android.R.color.system_accent1_600),
                    systemColor(android.R.color.system_accent2_700),
                    systemColor(android.R.color.system_accent3_600),
                    systemColor(android.R.color.system_neutral1_900),
                    systemColor(android.R.color.system_neutral2_800),
                    customSeed()
            };
        } catch (RuntimeException e) {
            FileLog.e(e);
            return null;
        }
    }
}
