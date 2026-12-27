package app.heartgram.settings;

/** Local paint values, independent of the installed theme and the server's chat theme. */
public record MessagePalette(boolean enabled, boolean otherThemes, Bubble incoming, Bubble outgoing,
                             int wallpaperDim, int wallpaperTint, boolean wallpaperBlur) {
    public static final Bubble DEFAULT_BUBBLE = new Bubble(0, 85, 25);
    public static final MessagePalette DEFAULT = new MessagePalette(
            false, false, DEFAULT_BUBBLE, DEFAULT_BUBBLE, 0, 0, false);

    public MessagePalette {
        wallpaperDim = clamp(wallpaperDim, 0, 100);
        wallpaperTint = clamp(wallpaperTint, 0, 40);
    }

    public Bubble bubble(boolean out, boolean monet) {
        return enabled && (otherThemes || monet) ? (out ? outgoing : incoming) : null;
    }

    public record Bubble(int color, int opacity, int dim) {
        public Bubble {
            // Zero means "use the theme". A selected color is always opaque RGB.
            if (color != 0) color |= 0xff000000;
            opacity = clamp(opacity, 20, 100);
            dim = clamp(dim, 0, 100);
        }

        public int alpha(int original) {
            return (original * opacity + 50) / 100;
        }

        public int fill(int base, int foreground, boolean selected) {
            if (color == 0 && dim == 0) return base;
            int rgb = color == 0 ? base : color;
            int bg = mix(rgb, 0, dim, 100);
            if (selected && color != 0) bg = mix(bg, foreground, 14, 100);
            double text = luminance(foreground) + 0.05;
            boolean light = text > 0.225;
            if (!readable(bg, text, light)) {
                int end = light ? 0 : 0xffffff;
                int low = 0, high = 255;
                while (low < high) {
                    int mid = (low + high) >>> 1;
                    if (readable(mix(bg, end, mid, 255), text, light)) high = mid;
                    else low = mid + 1;
                }
                bg = mix(bg, end, low, 255);
            }
            return (rgb & 0xff000000) | bg;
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

    private static boolean readable(int bg, double text, boolean light) {
        double fill = luminance(bg) + 0.05;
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
        private int foreground;
        private boolean selected;
        private int valid;
        private final int[] inputs = new int[4];
        private final int[] outputs = new int[4];

        public int resolve(Bubble bubble, int index, int color, int text, boolean highlight) {
            if (style != bubble || foreground != text || selected != highlight) {
                style = bubble;
                foreground = text;
                selected = highlight;
                valid = 0;
            }
            int flag = 1 << index;
            if ((valid & flag) == 0 || inputs[index] != color) {
                inputs[index] = color;
                outputs[index] = bubble.fill(color, text, highlight);
                valid |= flag;
            }
            return outputs[index];
        }
    }
}
