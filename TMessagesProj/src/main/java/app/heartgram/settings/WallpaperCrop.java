package app.heartgram.settings;

/** The focus is a point in the original frame, in ten-thousandths. A short
 * preview may clamp it, but never changes the focus saved for full-screen chat. */
record WallpaperCrop(int zoom, int x, int y, boolean mirror) {
    static final WallpaperCrop DEFAULT = new WallpaperCrop(100, 5000, 5000, false);

    WallpaperCrop {
        zoom = Math.max(100, Math.min(300, zoom));
        x = Math.max(0, Math.min(10000, x));
        y = Math.max(0, Math.min(10000, y));
    }

    float scale(int imageWidth, int imageHeight, int width, int height) {
        return Math.max((float) width / imageWidth, (float) height / imageHeight) * (zoom / 100f);
    }

    static float offset(float viewport, float image, int focus) {
        return Math.min(0f, Math.max(viewport - image, viewport * .5f - image * (focus / 10000f)));
    }

    // Recompute from the start of each gesture, not the last rounded focus. This
    // also lets sub-pixel movements accumulate while the user is zoomed in.
    WallpaperCrop transform(int iw, int ih, int w, int h, int target,
                            float fromX, float fromY, float toX, float toY) {
        if (w <= 0 || h <= 0 || iw <= 0 || ih <= 0) return this;
        target = Math.max(100, Math.min(300, target));
        float oldScale = scale(iw, ih, w, h);
        float ratio = target / (float) zoom;
        return new WallpaperCrop(target,
                focus(w, iw * oldScale, x, ratio, mirror ? w - fromX : fromX, mirror ? w - toX : toX),
                focus(h, ih * oldScale, y, ratio, fromY, toY), mirror);
    }

    private static int focus(int size, float oldSize, int focus, float ratio, float from, float to) {
        float next = oldSize * ratio;
        if (next <= size + .001f) return 5000;
        float origin = to - (from - offset(size, oldSize, focus)) * ratio;
        float clamped = Math.max(size - next, Math.min(0f, origin));
        return Math.round((size * .5f - clamped) * 10000f / next);
    }
}
