package app.heartgram.player;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import org.telegram.messenger.AndroidUtilities;

/** Wraps real measured controls, so font scales and translations don't depend on fixed columns. */
final class VoiceControlFlow extends ViewGroup {
    private final int gap = AndroidUtilities.dp(4);

    VoiceControlFlow(Context context) {
        super(context);
    }


    static boolean wraps(int x, int childWidth, int available) {
        return x > 0 && childWidth > available - x;
    }

    private int arrange(int width, boolean measuring) {
        int x = 0, y = 0, rowHeight = 0;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        int available = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        for (int i = 0; i < getChildCount(); i++) {
            View view = getChildAt(i);
            if (view.getVisibility() == GONE) continue;
            if (measuring) {
                view.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            }
            int measuredWidth = Math.min(available, view.getMeasuredWidth());
            int measuredHeight = view.getMeasuredHeight();
            if (wraps(x, measuredWidth, available)) {
                y += rowHeight + gap;
                x = 0;
                rowHeight = 0;
            }
            if (!measuring) {
                int left = getPaddingLeft() + (rtl ? available - x - measuredWidth : x);
                int top = getPaddingTop() + y;
                view.layout(left, top, left + measuredWidth, top + measuredHeight);
            }
            x += measuredWidth + gap;
            rowHeight = Math.max(rowHeight, measuredHeight);
        }
        return getPaddingTop() + getPaddingBottom() + y + rowHeight;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(width, resolveSize(arrange(width, true), heightSpec));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        arrange(right - left, false);
    }

    @Override protected LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }
}
