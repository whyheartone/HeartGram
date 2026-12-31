package org.telegram.ui.Components;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public class EmptyStubSpan extends ReplacementSpan {

    // A stationary digit can only be shared by two layouts if its neighbours occupy the same space.
    public static boolean canSplitDigits(Paint paint, CharSequence from, CharSequence to) {
        if (from == null || to == null || from.length() == 0 || from.length() != to.length()) {
            return false;
        }
        boolean shared = false;
        for (int i = 0; i < from.length(); i++) {
            if (!Character.isDigit(from.charAt(i)) || !Character.isDigit(to.charAt(i))) {
                return false;
            }
            if (from.charAt(i) == to.charAt(i)) {
                shared = true;
            } else if (paint.measureText(from, i, i + 1) != paint.measureText(to, i, i + 1)) {
                return false;
            }
        }
        return shared;
    }

    public static int layoutWidth(TextPaint paint, CharSequence from, CharSequence to, CharSequence stable) {
        float width = Math.max(Layout.getDesiredWidth(from, paint), Layout.getDesiredWidth(to, paint));
        return Math.max(1, (int) Math.ceil(Math.max(width, Layout.getDesiredWidth(stable, paint))));
    }

    @Override
    public int getSize(@NonNull Paint paint, CharSequence text, int start, int end, @Nullable Paint.FontMetricsInt fm) {
        return Math.round(paint.measureText(text, start, end));
    }

    @Override
    public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, @NonNull Paint paint) {

    }
}
