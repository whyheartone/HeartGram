package app.heartgram.settings;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.Components.LayoutHelper.MATCH_PARENT;
import static org.telegram.ui.Components.LayoutHelper.WRAP_CONTENT;
import static org.telegram.ui.Components.LayoutHelper.createFrame;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.MessageDrawable;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;

/** Local samples use the same path, opacity and theme gradients as chat backgrounds. */
final class MessageBackgroundPreview extends FrameLayout {
    private final MessagePalette original;
    private MessagePalette draft;
    private final Theme.ResourcesProvider resources;
    private final ImageView wallpaper;
    private final View overlay;
    private final Sample first, second;
    private final TextView label;
    private final WallpaperPhoto photo = new WallpaperPhoto();
    private Drawable source;
    private boolean comparing;

    MessageBackgroundPreview(Context context, Theme.ResourcesProvider resources, MessagePalette original) {
        super(context);
        this.resources = resources;
        this.original = draft = original;
        setBackgroundColor(color(Theme.key_chat_wallpaper));
        setContentDescription(getString(R.string.HGBubbleCompare));
        setClickable(true);
        setFocusable(true);
        wallpaper = new ImageView(context);
        wallpaper.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(wallpaper, createFrame(MATCH_PARENT, MATCH_PARENT));
        addView(overlay = new View(context), createFrame(MATCH_PARENT, MATCH_PARENT));
        addView(first = new Sample(context, false), createFrame(WRAP_CONTENT, 44,
                Gravity.LEFT | Gravity.TOP, 6, 8, 24, 0));
        addView(second = new Sample(context, true), createFrame(WRAP_CONTENT, 44,
                Gravity.RIGHT | Gravity.TOP, 24, 54, 6, 0));
        label = text(12, 0xffffffff);
        label.setGravity(Gravity.CENTER);
        label.setBackground(Theme.createRoundRectDrawable(dp(13), 0x88000000));
        label.setPadding(dp(12), 0, dp(12), 0);
        addView(label, createFrame(WRAP_CONTENT, 26, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM, 8, 0, 8, 8));
        show(original);
    }

    private int color(int key) {
        return Theme.getColor(key, resources);
    }

    void update(MessagePalette next) {
        draft = next;
        if (!comparing) show(next);
    }

    private void show(MessagePalette palette) {
        String caption = getString(comparing ? R.string.HGBubbleOriginal : R.string.HGBubbleCompare);
        if (!TextUtils.equals(label.getText(), caption)) label.setText(caption);
        overlay.setBackgroundColor(palette.overlay(color(Theme.key_windowBackgroundWhiteBlueText4)));
        first.setPalette(palette);
        second.setPalette(palette);
        invalidate();
    }

    private void updateWallpaper() {
        Drawable next = photo.resolve(this, Theme.getCachedWallpaperNonBlocking(),
                (comparing ? original : draft).wallpaperBlur());
        if (next == source) return;
        source = next;
        if (next instanceof MotionBackgroundDrawable motion) {
            int[] c = motion.getColors();
            MotionBackgroundDrawable pattern = new MotionBackgroundDrawable(c[0], c[1], c[2], c[3], true);
            pattern.setPhase(motion.getPhase());
            if (motion.getPatternBitmap() != null) pattern.setPatternBitmap(motion.getIntensity(), motion.getPatternBitmap());
            wallpaper.setScaleType(ImageView.ScaleType.FIT_XY);
            wallpaper.setImageDrawable(pattern);
        } else if (next instanceof BitmapDrawable bitmap && !bitmap.getBitmap().isRecycled()) {
            wallpaper.setScaleType(ImageView.ScaleType.CENTER_CROP);
            wallpaper.setImageBitmap(bitmap.getBitmap());
        } else {
            Drawable.ConstantState state = next == null ? null : next.getConstantState();
            wallpaper.setScaleType(ImageView.ScaleType.FIT_XY);
            wallpaper.setImageDrawable(state == null ? null : state.newDrawable(getResources()).mutate());
        }
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        updateWallpaper();
        super.dispatchDraw(canvas);
    }

    private void compare(boolean on) {
        if (comparing == on) return;
        comparing = on;
        show(on ? original : draft);
    }

    private final Runnable restore = () -> compare(false);

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                removeCallbacks(restore);
                compare(true);
            }
            case MotionEvent.ACTION_UP -> {
                performClick();
                compare(false);
            }
            case MotionEvent.ACTION_CANCEL -> compare(false);
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        if (!comparing) {
            compare(true);
            postDelayed(restore, 1200);
        }
        return true;
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(restore);
        compare(false);
        super.onDetachedFromWindow();
    }

    private TextView text(int size, int color) {
        TextView v = new TextView(getContext());
        v.setTextColor(color);
        v.setTypeface(AndroidUtilities.regular());
        v.setIncludeFontPadding(false);
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        v.setMaxLines(1);
        v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }

    private final class Sample extends LinearLayout {
        final MessageDrawable bubble;

        Sample(Context context, boolean out) {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setWillNotDraw(false);
            setPadding(dp(out ? 13 : 17), 0, dp(out ? 17 : 13), 0);
            bubble = new MessageDrawable(MessageDrawable.TYPE_TEXT, out, false, resources);
            TextView message = text(16, color(out ? Theme.key_chat_messageTextOut : Theme.key_chat_messageTextIn));
            message.setText(getString(out ? R.string.HGScreenSampleOut : R.string.HGScreenSampleIn));
            addView(message, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, 1));
            TextView time = text(12, color(out ? Theme.key_chat_outTimeText : Theme.key_chat_inTimeText));
            time.setText(out ? "18:36" : "18:35");
            time.setPadding(dp(8), dp(6), 0, 0);
            addView(time);
        }

        void setPalette(MessagePalette palette) {
            bubble.setEditorPreview(palette);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            bubble.setBounds(0, 0, getWidth(), getHeight());
            bubble.setTop(getTop(), MessageBackgroundPreview.this.getWidth(), MessageBackgroundPreview.this.getHeight(),
                    0, 0, 0, false, false);
            bubble.draw(canvas);
        }
    }
}
