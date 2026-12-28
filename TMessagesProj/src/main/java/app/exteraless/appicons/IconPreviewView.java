package app.exteraless.appicons;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewOutlineProvider;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.LauncherIconController.LauncherIcon;

public class IconPreviewView extends View {

    private final int inset;
    private final Path shape = new Path();

    private LauncherIcon icon;
    private Drawable background;
    private Drawable foreground;
    private Drawable oldBackground;
    private Drawable oldForeground;
    private float progress = 1f;
    private ValueAnimator animator;

    public IconPreviewView(Context context, int insetDp) {
        super(context);
        inset = AndroidUtilities.dp(insetDp);
        // Clip the composed icon once. Clipping both layers separately leaves a
        // thin rim in the previous colour during swaps on a contrasting gradient.
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                int size = Math.min(getWidth(), getHeight()) - inset * 2;
                if (size <= 0) {
                    outline.setEmpty();
                    return;
                }
                int left = (getWidth() - size) / 2;
                int top = (getHeight() - size) / 2;
                outline.setRoundRect(left, top, left + size, top + size, size * .24f);
            }
        });
        setClipToOutline(true);
    }

    public LauncherIcon getIcon() {
        return icon;
    }

    public void setIcon(LauncherIcon icon, boolean animated) {
        if (this.icon == icon) {
            return;
        }
        boolean crossfade = animated && this.icon != null;
        this.icon = icon;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (crossfade) {
            oldBackground = background;
            oldForeground = foreground;
        }
        background = icon == null ? null : ContextCompat.getDrawable(getContext(), icon.background);
        foreground = icon == null ? null : ContextCompat.getDrawable(getContext(), icon.foreground);
        if (crossfade) {
            progress = 0f;
            animator = ValueAnimator.ofFloat(0f, 1f).setDuration(260);
            animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            animator.addUpdateListener(a -> {
                progress = (float) a.getAnimatedValue();
                if (progress >= 1f) {
                    oldBackground = oldForeground = null;
                }
                invalidate();
            });
            animator.start();
        } else {
            progress = 1f;
            oldBackground = oldForeground = null;
        }
        invalidate();
    }

    public void setPreviewScale(float scale) {
        setScaleX(scale);
        setScaleY(scale);
    }

    public void invalidateShape() {
        invalidateOutline();
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.end();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int size = Math.min(getWidth(), getHeight()) - inset * 2;
        if (size <= 0 || background == null && foreground == null) {
            return;
        }
        canvas.save();
        canvas.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
        if (!canvas.isHardwareAccelerated()) {
            shape.rewind();
            shape.addRoundRect(0, 0, size, size, size * .24f, size * .24f, Path.Direction.CW);
            canvas.clipPath(shape);
        }
        if (progress < 1f && (oldBackground != null || oldForeground != null)) {
            AppIcons.draw(canvas, oldBackground, oldForeground, size);
            canvas.saveLayerAlpha(0, 0, size, size, (int) (255 * progress));
            AppIcons.draw(canvas, background, foreground, size);
            canvas.restore();
        } else {
            AppIcons.draw(canvas, background, foreground, size);
        }
        canvas.restore();
    }
}
