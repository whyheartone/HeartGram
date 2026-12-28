package app.heartgram.settings;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;

import java.util.function.IntConsumer;

import app.heartgram.Haptics;

/** One row of static samples. Changing intensity or loop bounds never decodes another frame. */
final class WallpaperFilterStrip extends HorizontalScrollView {
    private final ImageView[] samples = new ImageView[WallpaperVideoEffects.count()];
    private final TextView[] titles = new TextView[samples.length];
    private final LinearLayout row;
    private final int accent, foreground;
    private int selected = -1;
    private volatile Bitmap frame;
    private volatile WallpaperCrop crop = WallpaperCrop.DEFAULT;

    WallpaperFilterStrip(Context context, Theme.ResourcesProvider resources, IntConsumer pick) {
        super(context);
        setHorizontalScrollBarEnabled(false);
        accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4, resources);
        foreground = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resources);
        row = new LinearLayout(context);
        row.setPadding(dp(8), dp(6), dp(8), dp(8));
        addView(row, WRAP_CONTENT, WRAP_CONTENT);
        for (int i = 0; i < samples.length; ++i) {
            int id = i;
            LinearLayout tile = new LinearLayout(context);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER_HORIZONTAL);
            tile.setFocusable(true);
            tile.setPadding(dp(4), dp(4), dp(4), dp(4));
            tile.setBackground(Theme.createRadSelectorDrawable(Theme.getColor(Theme.key_listSelector, resources), 14, 14));
            tile.setOnClickListener(v -> {
                if (selected == id) return;
                Haptics.tap(v, Haptics.Action.PICKER);
                pick.accept(id);
            });
            ImageView image = samples[i] = new ImageView(context);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setClipToOutline(true);
            image.setBackground(Theme.createRoundRectDrawable(dp(11), Theme.getColor(Theme.key_windowBackgroundGray, resources)));
            tile.addView(image, dp(72), dp(58));
            TextView title = titles[i] = new TextView(context);
            title.setText(getString(WallpaperVideoEffects.label(i)));
            title.setGravity(Gravity.CENTER);
            title.setTypeface(AndroidUtilities.regular());
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            title.setTextColor(foreground);
            title.setPadding(0, dp(5), 0, 0);
            tile.addView(title, MATCH_PARENT, WRAP_CONTENT);
            // Surface ASCII next to Original on Android 13+, without renumbering persisted presets.
            int index = i == 8 ? 1 : i == 9 ? 2 : row.getChildCount();
            row.addView(tile, index, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        }
    }

    void select(int id) {
        if (id >= samples.length) id = 0;
        if (selected == id) return;
        if (selected >= 0) {
            samples[selected].setForeground(null);
            titles[selected].setTextColor(foreground);
            ((View) samples[selected].getParent()).setSelected(false);
        }
        selected = id;
        GradientDrawable border = new GradientDrawable();
        border.setCornerRadius(dp(11));
        border.setStroke(dp(2), accent);
        samples[id].setForeground(border);
        titles[id].setTextColor(accent);
        View tile = (View) samples[id].getParent();
        tile.setSelected(true);
        post(() -> {
            if (!tile.isSelected()) return;
            int x = tile.getLeft() - (getWidth() - tile.getWidth()) / 2;
            if (isShown() && org.telegram.messenger.SharedConfig.animationsEnabled()) smoothScrollTo(x, 0);
            else scrollTo(x, 0);
        });
    }

    void setFrame(Bitmap source) {
        setFrame(source, WallpaperCrop.DEFAULT);
    }

    void setFrame(Bitmap source, WallpaperCrop next) {
        if (source == frame && next.equals(crop)) return;
        frame = source;
        crop = next;
        if (source == null) {
            for (ImageView sample : samples) sample.setImageDrawable(null);
            return;
        }
        WallpaperPoster.runOnWorker(() -> {
            if (source != frame || !next.equals(crop)) return;
            Bitmap tiny;
            try {
                tiny = Bitmap.createBitmap(180, 145, Bitmap.Config.ARGB_8888);
                WallpaperPoster.drawCover(new Canvas(tiny), source, 180, 145, next, new Paint(Paint.FILTER_BITMAP_FLAG));
            } catch (RuntimeException | OutOfMemoryError unavailable) {
                return;
            }
            if (tiny == null) return;
            Bitmap[] results = WallpaperVideoEffects.samples(tiny);
            AndroidUtilities.runOnUIThread(() -> {
                if (source != frame || !next.equals(crop)) return;
                for (int i = 0; i < samples.length; ++i) {
                    boolean fallback = results[i] == null;
                    samples[i].setImageBitmap(fallback ? tiny : results[i]);
                    if (fallback || samples[i].getTag() != null) {
                        WallpaperVideoEffects.apply(samples[i], WallpaperVideoEdit.DEFAULT.withEffect(fallback ? i : 0, 100));
                        samples[i].setTag(fallback ? Boolean.TRUE : null);
                    }
                }
            });
        });
    }
}
