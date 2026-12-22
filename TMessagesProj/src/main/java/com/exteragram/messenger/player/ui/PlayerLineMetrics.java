package com.exteragram.messenger.player.ui;

import android.graphics.Rect;
import android.os.Build;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextUtils;
import android.widget.TextView;

/** Vertical space for an actual single-line label, not the extrema of every glyph in its font. */
public final class PlayerLineMetrics {
    private PlayerLineMetrics() {}

    public static void configure(TextView label) {
        label.setIncludeFontPadding(false);
        if (Build.VERSION.SDK_INT >= 28) label.setFallbackLineSpacing(true);
    }

    /** Called on metadata change, not per progress tick or animation frame. */
    public static int heightFor(TextView label, CharSequence content) {
        final String text = TextUtils.isEmpty(content) ? " " : content.toString().replace('\n', ' ');
        final android.text.TextPaint paint = label.getPaint();
        final StaticLayout layout;
        if (Build.VERSION.SDK_INT >= 23) {
            StaticLayout.Builder builder = StaticLayout.Builder.obtain(text, 0, text.length(), paint, 1 << 20)
                    .setIncludePad(false).setMaxLines(1);
            if (Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(true);
            layout = builder.build();
        } else {
            layout = new StaticLayout(text, paint, 1 << 20, Layout.Alignment.ALIGN_NORMAL, 1f, 0, false);
        }
        final int h = layout.getLineBottom(0), baseline = layout.getLineBaseline(0);
        final Rect ink = new Rect();
        paint.getTextBounds(text, 0, text.length(), ink);
        // CENTER_VERTICAL: reserve matching room on both sides when stacked accents
        // or a fallback script extends past normal ascent/descent.
        int overshoot = Math.max(-ink.top - baseline, baseline + ink.bottom - h);
        return Math.max(label.getLineHeight(), h + 2 * Math.max(0, overshoot + 1))
                + label.getCompoundPaddingTop() + label.getCompoundPaddingBottom();
    }
}
