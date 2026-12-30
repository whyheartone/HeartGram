package app.exteraless.appearance;

import android.os.SystemClock;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;

/** One outstanding vsync callback per animated view, shared by all of its draw passes. */
public final class ViewFrameClock implements Runnable {
    private View pending;
    private long next;

    public void stop() {
        if (pending != null) pending.removeCallbacks(this);
        pending = null;
        next = 0;
    }

    public boolean advance(View host, long drawingTime, int fps, boolean force) {
        boolean advance = force || drawingTime >= next;
        if (!advance && pending != null) return false;
        float rate = Math.max(30f, AndroidUtilities.screenRefreshRate);
        float frame = 1000f / rate;
        if (advance) {
            // Count whole refreshes. Leave room for millisecond rounding at e.g. 90 Hz.
            int stride = Math.max(1, Math.round(Math.round(rate) / (float) fps));
            next = drawingTime + Math.round((stride - .25f) * frame);
        }
        if (pending == null) {
            // Queue before the target vsync. An early draw must still re-arm the callback.
            pending = host;
            long delay = next - drawingTime <= frame ? 0
                    : Math.max(0L, next - SystemClock.uptimeMillis() - (long) (frame * .45f));
            host.postOnAnimationDelayed(this, delay);
        }
        return advance;
    }

    @Override public void run() {
        View host = pending;
        pending = null;
        if (host != null && host.isShown() && host.getWindowVisibility() == View.VISIBLE) host.invalidate();
    }
}
