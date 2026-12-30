package app.heartgram.chat;

import android.animation.ValueAnimator;
import android.graphics.Insets;
import android.os.CancellationSignal;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimationControlListener;
import android.view.WindowInsetsAnimationController;
import android.view.WindowInsetsController;

@android.annotation.TargetApi(30)
public final class KeyboardDrag implements WindowInsetsAnimationControlListener {
    private WindowInsetsAnimationController animation;
    private final CancellationSignal signal = new CancellationSignal();
    private final View list;
    private float start, offset, travel, lastY, velocity;
    private long lastTime;
    private ValueAnimator settle;
    private boolean ended;

    public KeyboardDrag(View list) { this.list = list; }

    public boolean begin(float y, long time) {
        WindowInsetsController control = list.getWindowInsetsController();
        WindowInsets insets = list.getRootWindowInsets();
        if (control == null || insets == null || !insets.isVisible(WindowInsets.Type.ime())) return false;
        travel = insets.getInsets(WindowInsets.Type.ime()).bottom - insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
        if (travel <= 0) return false;
        start = lastY = y;
        lastTime = time;
        try {
            control.controlWindowInsetsAnimation(WindowInsets.Type.ime(), -1, null, signal, this);
        } catch (IllegalStateException | IllegalArgumentException unavailable) {
            cancel();
            return false;
        }
        return !ended;
    }

    public void touch(MotionEvent e) {
        if (ended) return;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            float y = e.getRawY();
            long dt = e.getEventTime() - lastTime;
            if (dt > 90) velocity = 0;
            else if (dt > 0 && y != lastY) velocity = (y - lastY) / dt;
            if (y != lastY) {
                lastTime = e.getEventTime();
                lastY = y;
            }
            offset = Math.max(0, y - start);
            draw(progress());
        }
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_POINTER_DOWN) {
            ended = true;
            float from = progress();
            boolean show = action != MotionEvent.ACTION_UP || !shouldHide(from, velocity / travel);
            if (animation == null) {
                signal.cancel();
                if (!show) org.telegram.messenger.AndroidUtilities.hideKeyboard(list);
                return;
            }
            float distance = show ? from : 1f - from;
            if (distance == 0) {
                finish(show);
                return;
            }
            settle = ValueAnimator.ofFloat(from, show ? 0f : 1f);
            settle.setDuration(80 + Math.round(130 * distance));
            settle.setInterpolator(new android.view.animation.DecelerateInterpolator());
            settle.addUpdateListener(a -> draw((float) a.getAnimatedValue()));
            settle.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    settle = null;
                    finish(show);
                }
            });
            settle.start();
        }
    }

    static boolean shouldHide(float fraction, float speed) {
        // Project a short downward flick, while allowing a reverse swipe to reopen the IME.
        return fraction >= .08f && fraction + Math.max(-.35f, Math.min(.35f, speed * 110)) >= .35f;
    }

    public void cancel() {
        ended = true;
        stopSettling();
        if (animation == null) signal.cancel();
        else finish(true);
    }

    private void stopSettling() {
        if (settle == null) return;
        settle.removeAllListeners();
        settle.cancel();
        settle = null;
    }

    private void finish(boolean show) {
        if (animation != null && animation.isReady()) animation.finish(show);
        animation = null;
    }

    private float progress() {
        return Math.min(1f, offset / travel);
    }

    private void draw(float progress) {
        if (animation == null || !animation.isReady()) return;
        Insets full = animation.getShownStateInsets();
        int bottom = full.bottom - Math.round(progress * (full.bottom - animation.getHiddenStateInsets().bottom));
        animation.setInsetsAndAlpha(Insets.of(full.left, full.top, full.right, bottom), 1f, progress);
    }

    @Override public void onReady(WindowInsetsAnimationController controller, int types) {
        if (ended) { if (controller.isReady()) controller.finish(true); return; }
        animation = controller;
        travel = Math.max(1, controller.getShownStateInsets().bottom - controller.getHiddenStateInsets().bottom);
        draw(progress());
    }
    @Override public void onCancelled(WindowInsetsAnimationController controller) { ended = true; animation = null; stopSettling(); }
    @Override public void onFinished(WindowInsetsAnimationController controller) { ended = true; animation = null; stopSettling(); }
}
