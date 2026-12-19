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
    private float start, offset;
    private boolean ended;

    public KeyboardDrag(View list) { this.list = list; }

    public boolean begin(float y) {
        WindowInsetsController control = list.getWindowInsetsController();
        if (control == null || list.getRootWindowInsets() == null
                || !list.getRootWindowInsets().isVisible(WindowInsets.Type.ime())) return false;
        start = y;
        control.controlWindowInsetsAnimation(WindowInsets.Type.ime(), -1, null, signal, this);
        return !ended;
    }

    public void touch(MotionEvent e) {
        if (ended) return;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE) {
            offset = Math.max(0, e.getRawY() - start);
            if (animation != null) draw(progress());
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_POINTER_DOWN) {
            ended = true;
            if (animation == null) {
                signal.cancel();
                if (action == MotionEvent.ACTION_UP && offset > list.getHeight() * .2f)
                    org.telegram.messenger.AndroidUtilities.hideKeyboard(list);
                return;
            }
            float from = progress();
            boolean show = action != MotionEvent.ACTION_UP || from < .35f;
            ValueAnimator settle = ValueAnimator.ofFloat(from, show ? 0f : 1f);
            settle.setDuration(160);
            settle.addUpdateListener(a -> draw((float) a.getAnimatedValue()));
            settle.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    if (animation != null && animation.isReady()) animation.finish(show);
                }
            });
            settle.start();
        }
    }

    private float progress() {
        return Math.min(1f, offset / Math.max(1, animation.getShownStateInsets().bottom - animation.getHiddenStateInsets().bottom));
    }

    private void draw(float progress) {
        if (animation == null || !animation.isReady()) return;
        Insets full = animation.getShownStateInsets();
        int bottom = full.bottom - Math.round(progress * (full.bottom - animation.getHiddenStateInsets().bottom));
        animation.setInsetsAndAlpha(Insets.of(full.left, full.top, full.right, bottom), 1f, progress);
    }

    @Override public void onReady(WindowInsetsAnimationController controller, int types) {
        if (ended) { controller.finish(true); return; }
        animation = controller;
        draw(progress());
    }
    @Override public void onCancelled(WindowInsetsAnimationController controller) { ended = true; animation = null; }
    @Override public void onFinished(WindowInsetsAnimationController controller) { ended = true; animation = null; }
}
