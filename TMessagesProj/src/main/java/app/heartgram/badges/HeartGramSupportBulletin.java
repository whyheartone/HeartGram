package app.heartgram.badges;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.util.TypedValue;
import android.view.animation.LinearInterpolator;

import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.Bulletin;

import app.heartgram.HeartGramLabels;
import app.heartgram.HeartGramPrefs;

/** Reuse the model's silhouette for a single heartbeat, without a second GL surface. */
final class HeartGramSupportBulletin extends HeartGramSupportHeartView.HeartSilhouette {
    private final Paint sparkle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator pulse;
    private float progress = 1f;

    static Bulletin create(BaseFragment fragment, CharSequence label, Runnable details) {
        Context context = fragment.getParentActivity();
        var provider = fragment.getResourceProvider();
        Bulletin.LottieLayout layout = new Bulletin.LottieLayout(context, provider);
        layout.removeView(layout.imageView);
        layout.addView(new HeartGramSupportBulletin(context), layout.imageView.getLayoutParams());
        layout.textView.setSingleLine(false);
        layout.textView.setMaxLines(3);
        layout.textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        layout.textView.setText(label);
        layout.setButton(new Bulletin.UndoButton(context, true, provider)
                .setText(HeartGramLabels.tr("Подробнее", "Details")).setUndoAction(details));
        return Bulletin.make(fragment, layout, Bulletin.DURATION_LONG);
    }

    private HeartGramSupportBulletin(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setPalette(0xFFFF98B9, 0xFFE62454);
        sparkle.setColor(0xFFFFD1DA);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (HeartGramPrefs.reduceHeavyEffects() || HeartGramPrefs.weakDeviceMode()
                || Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return;
        progress = 0f;
        pulse = ValueAnimator.ofFloat(0f, 1f);
        pulse.setInterpolator(new LinearInterpolator());
        pulse.setDuration(1050);
        pulse.addUpdateListener(animation -> {
            progress = animation.getAnimatedFraction();
            invalidate();
        });
        pulse.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (pulse != null) {
            pulse.cancel();
            pulse = null;
        }
        progress = 1f;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() * .5f, cy = getHeight() * .5f;
        float t = progress;
        float enter = Math.max(0f, 1f - t * 4f);
        float beat = (float) Math.sin(Math.PI * Math.min(2f, Math.max(0f, (t - .12f) * 3f)));
        float scale = 1f - .55f * enter * enter + .17f * beat * beat * (1f - t);
        canvas.save();
        canvas.scale(scale, scale, cx, cy);
        super.onDraw(canvas);
        canvas.restore();
        if (t <= .18f || t >= 1f) return;
        float burst = (t - .18f) / .82f;
        float radius = cy * .16f * (float) Math.sin(Math.PI * burst);
        float dx = cx * (.48f + burst * .44f);
        float dy = cy * (.25f + burst * .52f);
        HeartGramBadgeSheet.drawStar(canvas, cx - dx, cy - dy, radius, sparkle);
        HeartGramBadgeSheet.drawStar(canvas, cx + dx, cy + dy * .6f, radius * .85f, sparkle);
        HeartGramBadgeSheet.drawStar(canvas, cx + dx * .8f, cy - dy * 1.15f, radius * .7f, sparkle);
    }
}
