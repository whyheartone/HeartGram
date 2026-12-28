package org.telegram.ui.Components;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.os.Build;

import org.telegram.messenger.SharedConfig;

/** Drive the tab highlight and its two pages from one display-synchronized value. */
final class TabIndicatorAnimation extends AnimatorListenerAdapter implements ValueAnimator.AnimatorUpdateListener {
    interface Listener {
        void onProgress(float progress);
    }

    private final Listener listener;
    private ValueAnimator animator;

    TabIndicatorAnimation(Listener listener) {
        this.listener = listener;
    }

    static boolean enabled(long duration) {
        return duration > 0 && SharedConfig.animationsEnabled()
                && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled());
    }

    void start(long duration, TimeInterpolator interpolator) {
        cancel();
        if (!enabled(duration)) {
            listener.onProgress(1f);
            return;
        }
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(duration);
        animator.setInterpolator(interpolator);
        animator.addUpdateListener(this);
        animator.addListener(this);
        animator.start();
    }

    void cancel() {
        if (animator == null) return;
        ValueAnimator old = animator;
        animator = null;
        old.cancel(); // cancel() also dispatches onAnimationEnd.
    }

    void finish() {
        if (animator == null) return;
        cancel();
        listener.onProgress(1f);
    }

    @Override public void onAnimationUpdate(ValueAnimator animation) {
        if (animation != animator) return;
        float progress = (float) animation.getAnimatedValue();
        // A value of exactly 1 swaps the pages. Deliver it only once, even if easing rounds up early.
        if (progress < 1f) listener.onProgress(progress);
    }

    @Override public void onAnimationEnd(Animator animation) {
        if (animation != animator) return;
        animator = null;
        listener.onProgress(1f);
    }
}
