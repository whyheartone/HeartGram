package app.heartgram.settings;

/** Local paint values, independent of the installed theme and the server's chat theme. */
public record MessagePalette(boolean incomingEnabled, boolean incomingOtherThemes,
                             boolean outgoingEnabled, boolean outgoingOtherThemes,
                             Bubble incoming, Bubble outgoing, int wallpaperDim, int wallpaperTint, boolean wallpaperBlur) {
    public static final Bubble DEFAULT_BUBBLE = new Bubble(0, 100, 0);
    public static final MessagePalette DEFAULT = new MessagePalette(
            false, false, DEFAULT_BUBBLE, DEFAULT_BUBBLE, 0, 0, false);

    public MessagePalette(boolean enabled, boolean otherThemes, Bubble incoming, Bubble outgoing,
                          int dim, int tint, boolean blur) {
        this(enabled, otherThemes, enabled, otherThemes, incoming, outgoing, dim, tint, blur);
    }

    public boolean enabled() {
        return incomingEnabled || outgoingEnabled;
    }

    public MessagePalette {
        wallpaperDim = clamp(wallpaperDim, 0, 100);
        wallpaperTint = clamp(wallpaperTint, 0, 40);
    }

    public Bubble bubble(boolean out, boolean monet) {
        if (out) return outgoingEnabled && (outgoingOtherThemes || monet) ? outgoing : null;
        return incomingEnabled && (incomingOtherThemes || monet) ? incoming : null;
    }

    public static final int TEXT_AUTO = 0, TEXT_THEME = 1, TEXT_LIGHT = 2, TEXT_DARK = 3;

    // Positive dim values are the original desktop setting. Negative values brighten towards white.
    public record Bubble(int color, int opacity, int dim, int text) {
        public Bubble(int color, int opacity, int dim) {
            this(color, opacity, dim, TEXT_AUTO);
        }

        public Bubble {
            if (color != 0) color |= 0xff000000;
            opacity = clamp(opacity, 20, 100);
            dim = clamp(dim, -100, 100);
            if (text < TEXT_AUTO || text > TEXT_DARK) text = TEXT_AUTO;
        }

        public int alpha(int original) {
            return (original * opacity + 50) / 100;
        }

        public Bubble withColor(int rgb) { return new Bubble(rgb, opacity, dim, text); }
        public Bubble withOpacity(int value) { return new Bubble(color, value, dim, text); }
        public Bubble withBrightness(int value) { return new Bubble(color, opacity, -value, text); }
        public Bubble withText(int mode) { return new Bubble(color, opacity, dim, mode); }

        /** Never move the user's chosen RGB to compensate for the current text color. */
        public int fill(int base, boolean selected) {
            int rgb = color == 0 ? base : color;
            if (dim == 0 && (!selected || color == 0)) return rgb;
            int bg = mix(rgb, dim < 0 ? 0xffffff : 0, Math.abs(dim), 100);
            if (selected && color != 0) bg = mix(bg, luminance(bg) > 0.179 ? 0 : 0xffffff, 12, 100);
            return (rgb & 0xff000000) | bg;
        }

        public boolean usesThemeText() {
            return text == TEXT_THEME;
        }

        /** Prefer the profile accent when it remains legible on this bubble. */
        public int linkForeground(int base, int profileLink) {
            double fill = luminance(fill(base, false)) + .05;
            boolean light = fill < .22913;
            if (readable(profileLink, fill, light)) return profileLink | 0xff000000;
            if (light) return readable(0xffbbdfff, fill, true) ? 0xffbbdfff : 0xffffffff;
            if (readable(0xff086d94, fill, false)) return 0xff086d94;
            if (readable(0xff005373, fill, false)) return 0xff005373;
            return readable(0xff003248, fill, false) ? 0xff003248 : 0xff000000;
        }

        /** Opacity affects only the bubble. Even at 20%, text, links and timestamps keep their ink. */
        public int foreground(int base, int original, boolean secondary, boolean link) {
            if (usesThemeText()) return original;
            int bg = fill(base, false);
            double fill = luminance(bg) + .05;
            boolean light = text == TEXT_LIGHT || (text == TEXT_AUTO && fill < .22913);
            int ink = light ? 0xffffffff : 0xff121418;
            // A theme's gray body text may pass contrast against the solid fill but look
            // washed out over a photo. Keep stronger ink and distinct link/detail hues.
            if (text == TEXT_AUTO && readable(original, fill, light)
                    && (secondary || link || (!light && luminance(original) < luminance(ink)))) {
                return original | 0xff000000;
            }
            if (link) {
                int accent = light ? 0xffa7d9ff : 0xff004a94;
                if (text != TEXT_AUTO || readable(accent, fill, light)) return accent;
            } else if (secondary) {
                int muted = 0xff000000 | mix(ink, bg, 24, 100);
                if (text != TEXT_AUTO || readable(muted, fill, light)) return muted;
            }
            if (text == TEXT_AUTO && !readable(ink, fill, light)) {
                return light ? 0xffffffff : 0xff000000;
            }
            return ink;
        }
    }

    /** The same source-over operation as tinting the wallpaper, then dimming it. */
    public int overlay(int accent) {
        int tint = wallpaperTint * (100 - wallpaperDim);
        int alpha = 100 * wallpaperDim + tint;
        return alpha == 0 ? 0 : ((255 * alpha + 5000) / 10000 << 24) | mix(0, accent, tint, alpha);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int mix(int from, int to, int n, int d) {
        int result = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int channel = ((from >>> shift & 255) * (d - n) + (to >>> shift & 255) * n + d / 2) / d;
            result |= channel << shift;
        }
        return result;
    }

    private static boolean readable(int color, double fill, boolean light) {
        double text = luminance(color) + 0.05;
        return light ? text >= 4.5 * fill : fill >= 4.5 * text;
    }

    private static final double[] LINEAR = new double[256];
    static {
        for (int i = 0; i < LINEAR.length; i++) {
            double channel = i / 255.0;
            LINEAR[i] = channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
        }
    }

    private static double luminance(int color) {
        return 0.2126 * LINEAR[color >>> 16 & 255] + 0.7152 * LINEAR[color >>> 8 & 255]
                + 0.0722 * LINEAR[color & 255];
    }

    /** Per-drawable memoization. Theme transitions can change individual gradient stops. */
    public static final class FillCache {
        private Bubble style;
        private boolean selected;
        private int valid;
        private final int[] inputs = new int[4];
        private final int[] outputs = new int[4];

        public int resolve(Bubble bubble, int index, int color, boolean highlight) {
            if (style != bubble || selected != highlight) {
                style = bubble;
                selected = highlight;
                valid = 0;
            }
            int flag = 1 << index;
            if ((valid & flag) == 0 || inputs[index] != color) {
                inputs[index] = color;
                outputs[index] = bubble.fill(color, highlight);
                valid |= flag;
            }
            return outputs[index];
        }
    }
}
