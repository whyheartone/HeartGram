package org.telegram.ui.Components;

import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.Layout;

/** Keep a numeric badge centred on the visible digits as its value and typeface change. */
public final class DigitMetrics {
    private final Rect bounds = new Rect();
    private Typeface face;
    private float size = -1;
    private float offset;

    public float baseline(Paint paint, float centerY) {
        if (face != paint.getTypeface() || size != paint.getTextSize()) {
            face = paint.getTypeface();
            size = paint.getTextSize();
            // The same reference for every value prevents bouncing between "1" and "09".
            paint.getTextBounds("0123456789", 0, 10, bounds);
            offset = bounds.isEmpty() ? -(paint.ascent() + paint.descent()) * .5f : -bounds.exactCenterY();
        }
        return centerY + offset;
    }

    public float layoutTop(Layout layout, float centerY) {
        return baseline(layout.getPaint(), centerY) - layout.getLineBaseline(0);
    }
}
