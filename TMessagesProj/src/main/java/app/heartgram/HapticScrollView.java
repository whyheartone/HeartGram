package app.heartgram;

import android.content.Context;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.widget.ScrollView;

/** Vertical ScrollView counterpart of the gesture edge feedback in RecyclerView. */
public class HapticScrollView extends ScrollView {
    private final Haptics.ScrollEdges edges = new Haptics.ScrollEdges();
    private boolean releasing, touchFling, scrolled;
    private long flingStart;

    public HapticScrollView(Context context) {
        super(context);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_CANCEL) {
            edges.cancel();
            touchFling = false;
        }
        // A child can own DOWN before ScrollView intercepts the drag.
        if (action == MotionEvent.ACTION_MOVE && !event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            edges.start(event.getDownTime());
        }
        releasing = action == MotionEvent.ACTION_UP;
        try {
            return super.onTouchEvent(event);
        } finally {
            if (releasing && !touchFling) edges.cancel();
            releasing = false;
        }
    }

    @Override public void fling(int velocityY) {
        touchFling = releasing;
        if (touchFling) flingStart = android.os.SystemClock.uptimeMillis();
        else edges.cancel();
        super.fling(velocityY);
    }

    @Override public void computeScroll() {
        scrolled = false;
        super.computeScroll();
        // The first OverScroller frame can still be at the release position.
        if (touchFling && !scrolled && android.os.SystemClock.uptimeMillis() - flingStart >= 64) {
            touchFling = false;
            edges.cancel();
        }
    }

    @Override protected boolean overScrollBy(int dx, int dy, int x, int y, int rangeX, int rangeY,
                                             int overX, int overY, boolean touch) {
        scrolled = true;
        if ((touch || touchFling) && rangeY > 0 && ((dy < 0 && y + (long) dy <= 0)
                || (dy > 0 && y + (long) dy >= rangeY))) {
            edges.pulse(this);
        }
        return super.overScrollBy(dx, dy, x, y, rangeX, rangeY, overX, overY, touch);
    }
}
