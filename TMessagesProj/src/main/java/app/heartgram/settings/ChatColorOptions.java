package app.heartgram.settings;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.palette.graphics.Palette;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BackgroundGradientDrawable;
import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntConsumer;

import app.heartgram.Haptics;
import app.heartgram.HeartGramPrefs;

/** Shared between the message background editor and the Monet color dialog. */
public final class ChatColorOptions extends LinearLayout implements NotificationCenter.NotificationCenterDelegate, WallpaperPoster.Listener {
    private static final String HISTORY = "recent_chat_colors";
    private static final int COLUMNS = 5;
    private static final int[] PRESETS = {
            0xffffffff, 0xffc7e4ff, 0xffb7ead2, 0xffffdda8, 0xffffc5ce,
            0xff17191f, 0xff285583, 0xff216359, 0xff6655a7, 0xff923955
    };

    private final Theme.ResourcesProvider resources;
    private final IntConsumer choose;
    private final LinearLayout wallpaper;
    private final ArrayList<Swatch> swatches = new ArrayList<>();
    private int selected, generation;
    private android.net.Uri video = VideoWallpaper.saved();

    private WallpaperVideoEdit videoEdit = WallpaperVideoEdit.saved(video);

    void setVideo(android.net.Uri source, WallpaperVideoEdit edit) {
        if (java.util.Objects.equals(video, source) && videoEdit.equals(edit)) return;
        video = source;
        videoEdit = edit;
        if (isAttachedToWindow()) readWallpaper();
    }

    @Override public void onPosterReady(android.net.Uri uri, boolean available) {
        if (uri.equals(video) && isAttachedToWindow()) readWallpaper();
    }

    public ChatColorOptions(Context context, Theme.ResourcesProvider resources, IntConsumer choose) {
        super(context);
        this.resources = resources;
        this.choose = choose;
        setOrientation(VERTICAL);
        setPadding(dp(8), 0, dp(8), dp(8));
        int[] recent = history(HeartGramPrefs.prefs().getString(HISTORY, ""));
        if (recent.length > 0) rows(this, R.string.HGColorRecent, recent);
        wallpaper = new LinearLayout(context);
        wallpaper.setOrientation(VERTICAL);
        addView(wallpaper, MATCH_PARENT, WRAP_CONTENT);
        rows(this, R.string.HGColorPresets, PRESETS);
    }

    public static String hex(int color) {
        return String.format(Locale.US, "#%06X", color & 0xffffff);
    }

    static int[] history(String stored, int... newest) {
        int[] colors = new int[COLUMNS];
        int n = 0;
        for (int color : newest) {
            n = add(colors, n, color);
        }
        if (stored != null && stored.length() <= COLUMNS * 7) {
            for (String value : stored.split(",")) {
                if (value.length() != 6) continue;
                try {
                    int rgb = Integer.parseInt(value, 16);
                    if (rgb >= 0 && value.charAt(0) != '+') n = add(colors, n, rgb | 0xff000000);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return Arrays.copyOf(colors, n);
    }

    /** Called only on Done. Neither a draft, a discarded color nor every wheel position is saved. */
    public static void remember(int... newest) {
        SharedPreferences prefs = HeartGramPrefs.prefs();
        String stored = prefs.getString(HISTORY, "");
        StringBuilder next = new StringBuilder();
        for (int color : history(stored, newest)) {
            if (next.length() != 0) next.append(',');
            next.append(hex(color), 1, 7);
        }
        if (!stored.contentEquals(next)) prefs.edit().putString(HISTORY, next.toString()).apply();
    }

    public void setSelectedColor(int color) {
        if (selected == color) return;
        selected = color;
        for (int i = 0; i < swatches.size(); i++) {
            Swatch swatch = swatches.get(i);
            swatch.setSelected(color == swatch.color);
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.didSetNewWallpapper);
        readWallpaper();
    }

    @Override protected void onDetachedFromWindow() {
        generation++;
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewWallpapper);
        super.onDetachedFromWindow();
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        readWallpaper();
    }

    private void readWallpaper() {
        int version = ++generation;
        int fallback = Theme.getColor(Theme.key_chat_wallpaper, resources);
        if (WallpaperPoster.pending(this, video, videoEdit)) {
            setWallpaperColors(null, fallback);
            return;
        }
        Bitmap still = WallpaperPoster.raw(this, video, videoEdit);
        Drawable source = still != null ? new BitmapDrawable(getResources(), still) : Theme.getCachedWallpaperNonBlocking();
        if (source instanceof MotionBackgroundDrawable motion) {
            setWallpaperColors(motion.getColors(), fallback);
        } else if (source instanceof BackgroundGradientDrawable gradient) {
            setWallpaperColors(gradient.getColorsList(), fallback);
        } else if (source instanceof ColorDrawable solid) {
            setWallpaperColors(new int[] {solid.getColor()}, fallback);
        } else if (Build.VERSION.SDK_INT >= 24 && source instanceof GradientDrawable gradient) {
            setWallpaperColors(gradient.getColors(), fallback);
        } else if (source instanceof BitmapDrawable photo && photo.getBitmap() != null) {
            Bitmap bitmap = photo.getBitmap();
            WallpaperVideoEdit edit = still == null ? WallpaperVideoEdit.DEFAULT : videoEdit;
            Runnable sample = () -> {
                int[] rgb = extract(bitmap, edit);
                AndroidUtilities.runOnUIThread(() -> {
                    if (generation == version && isAttachedToWindow()) setWallpaperColors(rgb, fallback);
                });
            };
            if (still != null) WallpaperPoster.runOnWorker(sample);
            else Utilities.themeQueue.postRunnable(sample);
        } else {
            setWallpaperColors(null, fallback);
        }
    }

    // Sample a small image on the theme queue. Never recycle, change or persist the user's wallpaper.
    static int[] extract(Bitmap source) {
        return extract(source, WallpaperVideoEdit.DEFAULT);
    }

    private static int[] extract(Bitmap source, WallpaperVideoEdit edit) {
        if (source == null || source.isRecycled()) return null;
        Bitmap tiny = null;
        try {
            tiny = Bitmap.createScaledBitmap(source, 48, 48, true);
            if (Build.VERSION.SDK_INT >= 26 && tiny.getConfig() == Bitmap.Config.HARDWARE) {
                Bitmap copy = tiny.copy(Bitmap.Config.ARGB_8888, false);
                if (tiny != source) tiny.recycle();
                tiny = copy;
            }
            if (tiny == null) return null;
            Bitmap styled = WallpaperVideoEffects.still(tiny, edit);
            if (styled != tiny && tiny != source) tiny.recycle();
            tiny = styled;
            Palette p = Palette.from(tiny).maximumColorCount(12).clearFilters().generate();
            return new int[] {p.getDominantColor(0), p.getVibrantColor(0), p.getMutedColor(0),
                    p.getLightVibrantColor(0), p.getDarkVibrantColor(0), p.getLightMutedColor(0),
                    p.getDarkMutedColor(0)};
        } catch (RuntimeException ignored) {
            return null;
        } finally {
            if (tiny != null && tiny != source) tiny.recycle();
        }
    }

    private static int add(int[] colors, int size, int color) {
        if (color == 0 || size == colors.length) return size;
        color |= 0xff000000;
        for (int i = 0; i < size; i++) if (colors[i] == color) return size;
        colors[size] = color;
        return size + 1;
    }

    static int[] tones(int[] source, int fallback) {
        int[] colors = new int[COLUMNS];
        int n = 0;
        if (source != null) for (int rgb : source) n = add(colors, n, rgb);
        if (n == 0) n = add(colors, 0, fallback | 0xff000000);
        // Keep all original gradient stops. Fill an incomplete row with nearby tints or shades.
        for (int i = 1; i <= COLUMNS && n < COLUMNS; i++) {
            n = add(colors, n, ColorUtils.blendARGB(colors[0], 0xffffffff, i * .17f));
            n = add(colors, n, ColorUtils.blendARGB(colors[0], 0xff000000, i * .17f));
        }
        return Arrays.copyOf(colors, n);
    }

    private void setWallpaperColors(int[] source, int fallback) {
        swatches.removeIf(swatch -> swatch.wallpaperColor);
        wallpaper.removeAllViews();
        rows(wallpaper, R.string.HGColorWallpaper, tones(source, fallback));
    }

    private void rows(LinearLayout parent, int title, int[] colors) {
        TextView heading = new TextView(getContext());
        heading.setPadding(dp(8), dp(6), dp(8), dp(2));
        heading.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        heading.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resources));
        heading.setTypeface(AndroidUtilities.regular());
        heading.setText(getString(title));
        parent.addView(heading, MATCH_PARENT, WRAP_CONTENT);
        for (int i = 0; i < colors.length; i += COLUMNS) {
            LinearLayout row = new LinearLayout(getContext());
            row.setBaselineAligned(false);
            row.setWeightSum(COLUMNS);
            for (int j = i; j < Math.min(i + COLUMNS, colors.length); j++) {
                Swatch swatch = new Swatch(colors[j], parent == wallpaper);
                swatches.add(swatch);
                row.addView(swatch, new LayoutParams(0, MATCH_PARENT, 1));
            }
            parent.addView(row, MATCH_PARENT, dp(48));
        }
    }

    private final class Swatch extends View {
        final boolean wallpaperColor;
        final int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Swatch(int rgb, boolean wall) {
            super(ChatColorOptions.this.getContext());
            color = rgb;
            wallpaperColor = wall;
            setFocusable(true);
            setContentDescription(hex(rgb));
            setSelected(selected == rgb);
            paint.setStrokeCap(Paint.Cap.ROUND);
            setOnClickListener(v -> {
                Haptics.tap(v, Haptics.Action.PICKER);
                setSelectedColor(rgb);
                choose.accept(rgb);
            });
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float x = getWidth() / 2f, y = getHeight() / 2f;
            float radius = Math.max(0, Math.min(dp(isPressed() ? 14 : 16), Math.min(x, y) - dp(5)));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            canvas.drawCircle(x, y, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1, dp(1)));
            paint.setColor(ColorUtils.calculateLuminance(color) > .18 ? 0x35000000 : 0x45ffffff);
            canvas.drawCircle(x, y, radius, paint);
            if (isSelected() || isFocused()) {
                paint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4, resources));
                paint.setStrokeWidth(dp(2));
                canvas.drawCircle(x, y, radius + dp(3), paint);
                if (isSelected()) {
                    paint.setColor(ColorUtils.calculateLuminance(color) > .18 ? 0xff101218 : 0xffffffff);
                    canvas.drawLine(x - dp(6), y, x - dp(2), y + dp(4), paint);
                    canvas.drawLine(x - dp(2), y + dp(4), x + dp(6), y - dp(4), paint);
                }
            }
        }
    }
}
