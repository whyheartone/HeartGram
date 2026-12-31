package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;

public class Text {

    public final TextPaint paint;
    private StaticLayout layout;
    private CharSequence sourceText;
    private float width, left;
    private float maxWidth = 9999;
    private int maxLines = 1;
    private Layout.Alignment align = Layout.Alignment.ALIGN_NORMAL;
    private float lineSpacingAdd;

    public Text(CharSequence text, TextPaint paint) {
        this.paint = paint;
        setText(text);
    }

    public Text(CharSequence text, float textSizeDp) {
        this(text, textSizeDp, null);
    }

    public Text(CharSequence text, float textSizeDp, Typeface typeface) {
        paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(dp(textSizeDp));
        paint.setTypeface(typeface);
        setText(text);
    }

    public Text setTextSizePx(float px) {
        if (paint.getTextSize() == px) return this;
        paint.setTextSize(px);
        rebuildLayout();
        return this;
    }

    private boolean drawAnimatedEmojis;
    private View parentView;
    private AnimatedEmojiSpan.EmojiGroupedSpans animatedEmojis;
    private int animatedEmojisCacheType = AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES;
    private ColorFilter animatedEmojisColorFilter;
    private int animatedEmojisColorFilterColor;
    private View.OnAttachStateChangeListener emojiListener;

    public Text supportAnimatedEmojis(View view) {
        if (parentView == view) return this;
        detach();
        drawAnimatedEmojis = true;
        parentView = view;
        emojiListener = new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(@NonNull View v) {
                if (parentView == v) updateEmojis();
            }
            @Override
            public void onViewDetachedFromWindow(@NonNull View v) {
                if (parentView == v) releaseEmojis();
            }
        };
        view.addOnAttachStateChangeListener(emojiListener);
        updateEmojis();
        return this;
    }

    private void updateEmojis() {
        if (parentView != null && parentView.isAttachedToWindow()) {
            animatedEmojis = AnimatedEmojiSpan.update(animatedEmojisCacheType, parentView, animatedEmojis, layout);
        }
    }

    private void releaseEmojis() {
        if (animatedEmojis != null) {
            AnimatedEmojiSpan.release(parentView, animatedEmojis);
            animatedEmojis = null;
        }
    }

    // Permanent replacement, unlike a temporary window detach during scrolling.
    public void detach() {
        if (parentView == null) return;
        parentView.removeOnAttachStateChangeListener(emojiListener);
        releaseEmojis();
        parentView = null;
        emojiListener = null;
        drawAnimatedEmojis = false;
    }

    public Text setEmojiCacheType(int cacheType) {
        if (animatedEmojisCacheType != cacheType) {
            animatedEmojisCacheType = cacheType;
            releaseEmojis();
            updateEmojis();
        }
        return this;
    }

    public void setText(CharSequence text) {
        sourceText = text == null ? "" : text;
        rebuildLayout();
    }

    private void rebuildLayout() {
        CharSequence text = sourceText;
        if (maxLines > 1 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            layout = StaticLayout.Builder.obtain(text, 0, text.length(), paint, (int) Math.max(maxWidth, 1)).setAlignment(align).setMaxLines(maxLines).setLineSpacing(lineSpacingAdd, 1.0f).build();
        } else {
            // The one-line preview must not consume the original line breaks or
            // mutate the caller's spans before multiline() is applied.
            if (TextUtils.indexOf(text, '\n') >= 0) {
                text = text instanceof Spanned
                        ? AndroidUtilities.replaceNewLines(new SpannableStringBuilder(text))
                        : text.toString().replace('\n', ' ');
            }
            layout = new StaticLayout(text, paint, (int) Math.max(maxWidth, 1), align, 1f, lineSpacingAdd, false);
        }
        if (align == Layout.Alignment.ALIGN_CENTER) {
            width = layout.getWidth();
            left = 0;
        } else {
            width = 0;
            left = layout.getWidth();
            for (int i = 0; i < layout.getLineCount(); ++i) {
                width = Math.max(width, layout.getLineWidth(i));
                left = Math.min(left, layout.getLineLeft(i));
            }
        }
        updateEmojis();
    }

    public float calculateRealWidth() {
        float width = 0;
        for (int i = 0; i < layout.getLineCount(); ++i) {
            width = Math.max(width, layout.getLineWidth(i));
        }
        return width;
    }

    public Text multiline(int maxLines) {
        if (this.maxLines == maxLines) return this;
        this.maxLines = maxLines;
        rebuildLayout();
        return this;
    }

    public boolean isMultiline() {
        return this.maxLines > 1;
    }

    public Text align(Layout.Alignment align) {
        if (this.align != align) {
            this.align = align;
            rebuildLayout();
        }
        return this;
    }

    public Text lineSpacing(float addPx) {
        if (this.lineSpacingAdd != addPx) {
            this.lineSpacingAdd = addPx;
            rebuildLayout();
        }
        return this;
    }

    public Text setMaxWidth(float maxWidth) {
        if (this.maxWidth == maxWidth) return this;
        this.maxWidth = maxWidth;
        rebuildLayout();
        return this;
    }

    public int getLineCount() {
        return layout.getLineCount();
    }

    public Layout getLayout() {
        return layout;
    }

    private boolean hackClipBounds;
    public Text hackClipBounds() {
        this.hackClipBounds = true;
        return this;
    }

    private boolean doNotSave;
    public Text doNotSave() {
        this.doNotSave = true;
        return this;
    }

    public float getTextSize() {
        return paint.getTextSize();
    }

    public boolean isEmpty() {
        return layout == null || TextUtils.isEmpty(layout.getText());
    }

    public Text setColor(int color) {
        paint.setColor(color);
        return this;
    }

    public Text setAlpha(int alpha) {
        paint.setAlpha(alpha);
        return this;
    }

    private float ellipsizeWidth = -1;
    public Text ellipsize(float width) {
        ellipsizeWidth = width;
        return this;
    }

    public void draw(Canvas canvas, int color) {
        if (layout == null) {
            return;
        }
        draw(canvas, 0, maxLines > 1 ? 0 : layout.getHeight() / 2f, color, 1f);
    }

    public void draw(Canvas canvas, float x, float cy, int color, float alpha) {
        if (layout == null) {
            return;
        }
        paint.setColor(color);
        paint.linkColor = color;
        final int wasAlpha = paint.getAlpha();
        if (alpha != 1f) {
            paint.setAlpha((int) (wasAlpha * alpha));
        }
        if (!doNotSave) {
            canvas.save();
        }
        canvas.translate(x, cy - (isMultiline() ? 0 : layout.getHeight() / 2f));
        draw(canvas);
        if (!doNotSave) {
            canvas.restore();
        }
        paint.setAlpha(wasAlpha);
    }

    public void draw(Canvas canvas, float x, float cy) {
        draw(canvas, x, cy, 1f);
    }

    public void draw(Canvas canvas, float x, float cy, float alpha) {
        if (layout == null) {
            return;
        }
        if (!doNotSave) {
            canvas.save();
        }
        canvas.translate(x, cy - (maxLines > 1 ? 0 : layout.getHeight() / 2f));

        final int savedAlpha = paint.getAlpha();
        paint.setAlpha((int) (savedAlpha * alpha));
        draw(canvas);
        paint.setAlpha(savedAlpha);
        if (!doNotSave) {
            canvas.restore();
        }
    }

    private LinearGradient ellipsizeGradient;
    private Matrix ellipsizeMatrix;
    private Paint ellipsizePaint;
    private int vertPad;

    public Text setVerticalClipPadding(int pad) {
        vertPad = pad;
        return this;
    }

    public Text setShadow(float shadowAlpha) {
        paint.setShadowLayer(dp(1), 0, dp(.66f), Theme.multAlpha(0xFF000000, shadowAlpha));
        return this;
    }


    public void draw(Canvas canvas) {
        if (layout == null || (!doNotSave && ellipsizeWidth >= 0 && ellipsizeWidth <= 1 && width > ellipsizeWidth)) {
            return;
        }
        if (!doNotSave && ellipsizeWidth >= 0 && width > ellipsizeWidth) {
            canvas.saveLayerAlpha(0, -vertPad, ellipsizeWidth - 1, layout.getHeight() + vertPad, 0xFF, Canvas.ALL_SAVE_FLAG);
        }
        canvas.save();
        canvas.translate(-left, 0);
        if (hackClipBounds) {
            canvas.drawText(layout.getText().toString(), 0, -paint.getFontMetricsInt().ascent, paint);
        } else {
            layout.draw(canvas);
        }
        if (drawAnimatedEmojis && animatedEmojis != null) {
            if (animatedEmojisColorFilter == null || paint.getColor() != animatedEmojisColorFilterColor) {
                animatedEmojisColorFilter = new PorterDuffColorFilter(animatedEmojisColorFilterColor = paint.getColor(), PorterDuff.Mode.SRC_IN);
            }
            AnimatedEmojiSpan.drawAnimatedEmojis(canvas, layout, animatedEmojis, 0, null, 0, 0, 0, 1.0f, animatedEmojisColorFilter);
        }
        canvas.restore();
        if (!doNotSave && ellipsizeWidth >= 0 && width > ellipsizeWidth) {
            if (ellipsizeGradient == null) {
                ellipsizeGradient = new LinearGradient(0, 0, dp(8), 0, new int[] { 0x00ffffff, 0xffffffff }, new float[] {0, 1}, Shader.TileMode.CLAMP);
                ellipsizeMatrix = new Matrix();
                ellipsizePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                ellipsizePaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
                ellipsizePaint.setShader(ellipsizeGradient);
            }
            canvas.save();
            ellipsizeMatrix.reset();
            ellipsizeMatrix.postTranslate(ellipsizeWidth - dp(8), 0);
            ellipsizeGradient.setLocalMatrix(ellipsizeMatrix);
            canvas.drawRect(ellipsizeWidth - dp(8), 0, ellipsizeWidth, layout.getHeight(), ellipsizePaint);
            canvas.restore();
            canvas.restore();
        }
    }

    public Paint.FontMetricsInt getFontMetricsInt() {
        return paint.getFontMetricsInt();
    }

    public float getWidth() {
        return ellipsizeWidth >= 0 ? Math.min(ellipsizeWidth, width) : width;
    }

    public float getCurrentWidth() {
        return width;
    }

    public float getHeight() {
        return layout.getHeight();
    }

    @NonNull
    public CharSequence getText() {
        if (layout == null || layout.getText() == null) {
            return "";
        }
        return layout.getText();
    }
}
