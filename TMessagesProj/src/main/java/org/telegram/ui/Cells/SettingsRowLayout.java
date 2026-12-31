package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.view.View;
import android.widget.FrameLayout;

/** Vertical placement of wrap-content labels in a settings row, without a nested view group. */
final class SettingsRowLayout {
    private SettingsRowLayout() {}

    // Called after measuring the children at their final widths and before FrameLayout lays them out.
    static int align(int heightSpec, int minDp, int gapDp, boolean divider, View title, View detail, View extra) {
        int gap = dp(gapDp);
        int content = title.getMeasuredHeight();
        if (detail.getVisibility() != View.GONE) content += gap + detail.getMeasuredHeight();
        if (extra != null && extra.getVisibility() != View.GONE) content += gap + extra.getMeasuredHeight();
        int line = divider ? 1 : 0;
        int height = View.resolveSize(Math.max(dp(minDp), content + 2 * dp(5)) + line, heightSpec);
        int top = Math.max(0, (height - line - content) / 2);
        ((FrameLayout.LayoutParams) title.getLayoutParams()).topMargin = top;
        top += title.getMeasuredHeight();
        if (detail.getVisibility() != View.GONE) {
            ((FrameLayout.LayoutParams) detail.getLayoutParams()).topMargin = top + gap;
            top += gap + detail.getMeasuredHeight();
        }
        if (extra != null && extra.getVisibility() != View.GONE) {
            ((FrameLayout.LayoutParams) extra.getLayoutParams()).topMargin = top + gap;
        }
        return height;
    }
}
