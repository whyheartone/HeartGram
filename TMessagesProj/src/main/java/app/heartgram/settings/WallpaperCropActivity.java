package app.heartgram.settings;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.SeekBarView;

import java.util.function.Consumer;

import app.heartgram.Haptics;

/** A full-window, poster-only edit. Back discards this step, Done updates the outer draft. */
final class WallpaperCropActivity extends BaseFragment {
    private final Bitmap frame;
    private final WallpaperVideoEdit edit;
    private final Consumer<WallpaperCrop> done;
    private final int overlay;
    private WallpaperCrop crop;
    private CropView image;
    private SeekBarView slider;
    private TextView zoom, flip;
    private LinearLayout controls;

    WallpaperCropActivity(Bitmap frame, WallpaperVideoEdit edit, int overlay, Consumer<WallpaperCrop> done) {
        this.frame = frame;
        this.edit = edit;
        this.overlay = overlay;
        this.done = done;
        crop = edit.crop();
    }

    @Override protected boolean useSimpleActionBar() { return true; }
    @Override public boolean isSupportEdgeToEdge() { return true; }
    @Override public boolean isSwipeBackEnabled(MotionEvent event) { return false; }

    @Override public View createView(Context context) {
        setHasOwnBackground(true);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(getString(R.string.HGVideoCrop));
        simpleActionBar.createMenu().addItem(1, R.drawable.ic_ab_done).setContentDescription(getString(R.string.Done));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) {
                if (isFinishing()) return;
                if (id == 1) done.accept(crop);
                if (id == 1 || id == -1) finishFragment();
            }
        });
        FrameLayout root = new FrameLayout(context);
        root.setMotionEventSplittingEnabled(false);
        root.setBackgroundColor(0xff000000);
        image = new CropView(context);
        root.addView(image, MATCH_PARENT, MATCH_PARENT);
        WallpaperVideoEffects.apply(image, edit);
        // Keep the frame visible enough to position it even if the chat is fully dimmed.
        View tint = new View(context);
        tint.setBackgroundColor((overlay & 0x00ffffff) | (Math.min(150, overlay >>> 24) << 24));
        root.addView(tint, MATCH_PARENT, MATCH_PARENT);
        View shade = new View(context);
        int color = getThemedColor(Theme.key_windowBackgroundGray);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{color, color & 0x00ffffff}));
        root.addView(shade, MATCH_PARENT, AndroidUtilities.statusBarHeight + dp(90));

        controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(8), dp(10), dp(8), dp(2));
        controls.setBackground(Theme.createRoundRectDrawable(dp(24), getThemedColor(Theme.key_windowBackgroundWhite)));
        controls.setClickable(true);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM);
        root.addView(controls, lp);
        onInsets(0, 0, 0, AndroidUtilities.navigationBarHeight);

        TextView hint = label(context, R.string.HGVideoCropHint, 13, Theme.key_windowBackgroundWhiteGrayText);
        hint.setPadding(dp(4), 0, dp(4), 0);
        controls.addView(hint, MATCH_PARENT, WRAP_CONTENT);
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        controls.addView(row, MATCH_PARENT, dp(46));
        zoom = label(context, R.string.HGVideoZoom, 15, Theme.key_windowBackgroundWhiteBlackText);
        zoom.setText("");
        zoom.setTextDirection(View.TEXT_DIRECTION_LTR);
        row.addView(zoom, dp(60), MATCH_PARENT);
        slider = new SeekBarView(context, false, getResourceProvider());
        slider.setReportChanges(true);
        slider.setDelegate(new SeekBarView.SeekBarViewDelegate() {
            @Override public void onSeekBarDrag(boolean stop, float progress) {
                setCrop(new WallpaperCrop(100 + Math.round(200 * progress), crop.x(), crop.y(), crop.mirror()), stop);
            }
            @Override public int getStepsCount() { return 41; }
            @Override public CharSequence getContentDescription() {
                return getString(R.string.HGVideoZoom) + " " + zoom.getText();
            }
        });
        slider.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) slider.setProgress((crop.zoom() - 100) / 200f);
        });
        row.addView(slider, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        LinearLayout buttons = new LinearLayout(context);
        buttons.setBaselineAligned(false);
        controls.addView(buttons, MATCH_PARENT, WRAP_CONTENT);
        flip = button(buttons, R.string.HGVideoMirror, () ->
                setCrop(new WallpaperCrop(crop.zoom(), crop.x(), crop.y(), !crop.mirror()), true));
        button(buttons, R.string.HGVideoCropReset, () -> setCrop(WallpaperCrop.DEFAULT, true));
        setCrop(crop, true);
        // BaseFragment only mounts this header automatically for a list or scroll view.
        var glass = getBaseSimpleGlass();
        glass.setViews(root, simpleActionBar, getResourceProvider());
        glass.setCapture((canvas, position) -> canvas.drawColor(color));
        return fragmentView = root;
    }

    @Override public void onInsets(int left, int top, int right, int bottom) {
        if (controls == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) controls.getLayoutParams();
        lp.setMargins(left + dp(12), 0, right + dp(12), bottom + dp(12));
        controls.setLayoutParams(lp);
    }

    private TextView label(Context context, int label, int size, int color) {
        TextView text = new TextView(context);
        text.setText(getString(label));
        text.setTextColor(getThemedColor(color));
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        text.setGravity(Gravity.CENTER);
        text.setTypeface(AndroidUtilities.regular());
        text.setIncludeFontPadding(false);
        return text;
    }

    private TextView button(LinearLayout parent, int label, Runnable action) {
        TextView text = label(parent.getContext(), label, 15, Theme.key_windowBackgroundWhiteBlueText4);
        text.setMinimumHeight(dp(44));
        text.setBackground(Theme.createRadSelectorDrawable(getThemedColor(Theme.key_listSelector), 22, 22));
        text.setOnClickListener(v -> {
            Haptics.tap(v, Haptics.Action.PICKER);
            action.run();
        });
        parent.addView(text, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        return text;
    }

    private void setCrop(WallpaperCrop next, boolean syncSlider) {
        if (next.zoom() != crop.zoom() || zoom.getText().length() == 0) {
            zoom.setText(next.zoom() + "%");
        }
        if (flip.isSelected() != next.mirror()) {
            flip.setSelected(next.mirror());
            flip.setText(getString(next.mirror() ? R.string.HGVideoUnmirror : R.string.HGVideoMirror));
        }
        crop = next;
        if (syncSlider) slider.setProgress((crop.zoom() - 100) / 200f);
        image.invalidate();
    }

    private final class CropView extends View {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private WallpaperCrop start;
        private float startX, startY, span;

        CropView(Context context) {
            super(context);
            setContentDescription(getString(R.string.HGVideoCropHint));
        }

        @Override protected void onDraw(Canvas canvas) {
            WallpaperPoster.drawCover(canvas, frame, getWidth(), getHeight(), crop, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
                start = null;
                getParent().requestDisallowInterceptTouchEvent(false);
                controls.animate().alpha(1f).setDuration(120).start();
                return true;
            }
            if (action == MotionEvent.ACTION_DOWN) {
                getParent().requestDisallowInterceptTouchEvent(true);
                controls.animate().alpha(.2f).setDuration(100).start();
            }
            // Rebase on every pointer change, including lifting the first finger.
            int skip = action == MotionEvent.ACTION_POINTER_UP ? event.getActionIndex() : -1;
            int first = skip == 0 ? 1 : 0;
            int second = skip == first + 1 ? first + 2 : first + 1;
            float x = event.getX(first), y = event.getY(first), distance = 0f;
            if (second < event.getPointerCount()) {
                float dx = event.getX(second) - x, dy = event.getY(second) - y;
                x += dx * .5f;
                y += dy * .5f;
                distance = Math.max(dp(8), (float) Math.hypot(dx, dy));
            }
            if (action != MotionEvent.ACTION_MOVE || start == null) {
                start = crop;
                startX = x;
                startY = y;
                span = distance;
            } else {
                int target = span == 0f ? start.zoom() : Math.round(start.zoom() * distance / span);
                WallpaperCrop next = start.transform(frame.getWidth(), frame.getHeight(), getWidth(), getHeight(),
                        target, startX, startY, x, y);
                if (!crop.equals(next)) setCrop(next, next.zoom() != crop.zoom());
            }
            return true;
        }
    }
}
