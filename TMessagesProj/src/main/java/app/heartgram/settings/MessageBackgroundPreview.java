package app.heartgram.settings;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.Components.LayoutHelper.MATCH_PARENT;
import static org.telegram.ui.Components.LayoutHelper.WRAP_CONTENT;
import static org.telegram.ui.Components.LayoutHelper.createFrame;

import android.content.Context;
import android.graphics.Canvas;
import android.net.Uri;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.MessageDrawable;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ThemePreviewMessagesCell;
import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;

import java.util.Objects;

/** Render real chat cells against a private palette. The conversation behind this editor keeps its own paints. */
final class MessageBackgroundPreview extends FrameLayout {
    private final MessagePalette original;
    private MessagePalette draft;
    private final Theme.ResourcesProvider resources;
    private final ImageView wallpaper;
    private final Uri originalVideo = VideoWallpaper.saved();
    private VideoWallpaper video;
    private Uri draftVideo, validatedVideo;
    private boolean resumed;
    private final View overlay;
    private final PreviewTheme theme;
    private final ThemePreviewMessagesCell messages;
    private final TextView label;
    private final WallpaperPhoto photo = new WallpaperPhoto();
    private Drawable source;
    private boolean comparing;
    private final int account;
    private boolean hasConversation;

    MessageBackgroundPreview(Context context, Theme.ResourcesProvider resources, MessagePalette original, int account) {
        super(context);
        this.account = account;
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
        theme = new PreviewTheme();
        theme.setPalette(original);
        messages = new ThemePreviewMessagesCell(context, null, theme, account,
                getString(R.string.HGScreenSampleIn), getString(R.string.HGScreenSampleOut)) {
            @Override protected void onDraw(Canvas canvas) {
                // Wallpaper and its local effects are already drawn below this transparent stack.
            }
        };
        messages.setPadding(0, 0, 0, 0);
        messages.setPivotX(0);
        messages.setPivotY(0);
        messages.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(messages, createFrame(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP | Gravity.LEFT));
        label = text(11, 0xffffffff);
        label.setGravity(Gravity.CENTER);
        label.setBackground(Theme.createRoundRectDrawable(dp(12), 0x88000000));
        label.setPadding(dp(10), 0, dp(10), 0);
        addView(label, createFrame(WRAP_CONTENT, 23, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM, 8, 0, 8, 5));
        show(original);
    }

    private int color(int key) {
        return Theme.getColor(key, resources);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!hasConversation) ChatPreviewSource.load(this, account, lines -> {
            int pair = ChatPreviewSource.pair(lines);
            if (pair < 0 || hasConversation) return;
            hasConversation = true;
            for (int i = 0; i < 2; i++) {
                ChatPreviewSource.Line line = lines.get(pair + i);
                messages.getCells()[i].setMessageObject(ThemePreviewMessagesCell.createTextSample(
                        account, line.text(), line.outgoing(), line.date()), null, false, false, false);
            }
            messages.requestLayout();
        });
    }

    void updateVideo(Uri source, boolean active, Runnable failed) {
        if (!Objects.equals(source, draftVideo)) validatedVideo = null;
        draftVideo = source;
        resumed = active;
        if (!active && comparing) {
            removeCallbacks(restore);
            comparing = false;
            show(draft);
        }
        if (video == null && (source != null || originalVideo != null)) {
            video = new VideoWallpaper(getContext(), () -> {
                // A deleted original can fail during hold-to-compare. Keep the replacement.
                if (!comparing || Objects.equals(originalVideo, draftVideo)) failed.run();
            });
            video.setOnFrameChanged(() -> {
                invalidate();
                if (!comparing && video.hasFrame()) {
                    validatedVideo = draftVideo;
                    if (draft.wallpaperDim() == 100) video.pause();
                }
            });
            addView(video, 1, createFrame(MATCH_PARENT, MATCH_PARENT));
        }
        syncVideo();
    }

    private void syncVideo() {
        if (video == null) return;
        // A fully black overlay needs no decoding. A new pick still gets one
        // frame for validation before it can replace the saved wallpaper.
        boolean covered = (comparing ? original : draft).wallpaperDim() == 100;
        boolean validate = !comparing && !Objects.equals(draftVideo, originalVideo)
                && !Objects.equals(draftVideo, validatedVideo);
        video.show(comparing ? originalVideo : draftVideo, resumed && (!covered || validate));
    }

    boolean waitingForVideo() {
        return video != null && !Objects.equals(draftVideo, validatedVideo)
                && video.isShown() && VideoWallpaper.motionAllowed();
    }

    void update(MessagePalette next) {
        if (draft.equals(next)) return;
        boolean coverageChanged = (draft.wallpaperDim() == 100) != (next.wallpaperDim() == 100);
        draft = next;
        if (!comparing && coverageChanged) syncVideo();
        if (!comparing) show(next);
    }

    private void show(MessagePalette palette) {
        String caption = getString(comparing ? R.string.HGBubbleOriginal : R.string.HGBubbleCompare);
        if (!TextUtils.equals(label.getText(), caption)) label.setText(caption);
        overlay.setBackgroundColor(palette.overlay(color(Theme.key_windowBackgroundWhiteBlueText4)));
        theme.setPalette(palette);
        messages.invalidate();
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

    @Override protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        if (child == wallpaper) {
            if ((comparing ? original : draft).wallpaperDim() == 100
                    || video != null && video.hasFrame() && video.getAlpha() == 1f) return false;
            updateWallpaper();
        }
        return super.drawChild(canvas, child, drawingTime);
    }

    private void compare(boolean on) {
        if (comparing == on) return;
        comparing = on;
        syncVideo();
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

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        // The parent pins this strip to an exact height. Don't let FrameLayout first remeasure
        // both real chat cells at an unrelated width and invalidate their text layout.
        int width = MeasureSpec.getSize(widthSpec), heightLimit = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(width, heightLimit);
        wallpaper.measure(widthSpec, heightSpec);
        if (video != null) video.measure(widthSpec, heightSpec);
        overlay.measure(widthSpec, heightSpec);
        measureChildWithMargins(label, widthSpec, 0, heightSpec, 0);
        int remaining = heightLimit - label.getMeasuredHeight() - dp(12);
        if (width <= 0 || remaining <= 0) return;
        // Leave the actual message font settings untouched. Measure once more at a wider
        // logical width if a narrow screen or large type wraps a timestamp onto its own line.
        int logicalWidth = Math.round(width / .94f);
        for (int attempt = 0; attempt < 2; attempt++) {
            messages.measure(MeasureSpec.makeMeasureSpec(logicalWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int height = Math.max(1, messages.getMeasuredHeight());
            float scale = Math.min((float) width / logicalWidth, (float) remaining / height);
            if (attempt == 0 && scale < .93f) {
                logicalWidth = Math.round(width / Math.max(.69f, scale));
                continue;
            }
            messages.setScaleX(scale);
            messages.setScaleY(scale);
            break;
        }
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        wallpaper.layout(0, 0, getWidth(), getHeight());
        if (video != null) video.layout(0, 0, getWidth(), getHeight());
        overlay.layout(0, 0, getWidth(), getHeight());
        int labelLeft = (getWidth() - label.getMeasuredWidth()) / 2;
        int labelBottom = getHeight() - ((LayoutParams) label.getLayoutParams()).bottomMargin;
        label.layout(labelLeft, labelBottom - label.getMeasuredHeight(),
                labelLeft + label.getMeasuredWidth(), labelBottom);
        int w = messages.getMeasuredWidth(), h = messages.getMeasuredHeight();
        int x = Math.round((getWidth() - w * messages.getScaleX()) / 2f);
        int y = Math.max(0, Math.round((label.getTop() - h * messages.getScaleY()) / 2f));
        messages.layout(x, y, x + w, y + h);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        return true;
    }

    private final class PreviewTheme implements BubbleColors.Source {
        private final BubbleColors colors = new BubbleColors(this);
        private final MessageDrawable[] backgrounds = new MessageDrawable[8];
        private MessagePalette palette;

        @Override public BubbleColors bubbleColors() { return colors; }
        @Override public int getColor(int key) { return color(key); }
        @Override public int getCurrentColor(int key) {
            return resources == null ? Theme.getCurrentColor(key) : resources.getCurrentColor(key);
        }
        @Override public boolean isCompactMode() { return false; }
        @Override public boolean isMonet() { return Theme.isCurrentThemeMonet(resources); }

        void setPalette(MessagePalette palette) {
            this.palette = palette;
            colors.preview(palette);
            for (MessageDrawable drawable : backgrounds) {
                if (drawable != null) drawable.setEditorPreview(palette);
            }
        }

        @Override public Drawable getDrawable(String key) {
            int index = switch (key) {
                case Theme.key_drawable_msgIn -> 0;
                case Theme.key_drawable_msgInSelected -> 1;
                case Theme.key_drawable_msgInMedia -> 2;
                case Theme.key_drawable_msgInMediaSelected -> 3;
                case Theme.key_drawable_msgOut -> 4;
                case Theme.key_drawable_msgOutSelected -> 5;
                case Theme.key_drawable_msgOutMedia -> 6;
                case Theme.key_drawable_msgOutMediaSelected -> 7;
                default -> -1;
            };
            if (index < 0) return resources == null ? null : resources.getDrawable(key);
            if (backgrounds[index] == null) {
                int type = (index & 2) == 0 ? MessageDrawable.TYPE_TEXT : MessageDrawable.TYPE_MEDIA;
                MessageDrawable drawable = new MessageDrawable(type, (index & 4) != 0, (index & 1) != 0, this);
                drawable.setEditorPreview(palette);
                backgrounds[index] = drawable;
            }
            return backgrounds[index];
        }
    }
}
