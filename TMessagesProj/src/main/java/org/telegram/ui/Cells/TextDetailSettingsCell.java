/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Cells;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.EmojiTextView;
import org.telegram.ui.Components.LayoutHelper;

public class TextDetailSettingsCell extends FrameLayout {

    private TextView textView;
    private TextView valueTextView;
    private ImageView imageView;
    private boolean needDivider;
    private boolean multiline;

    public TextDetailSettingsCell(Context context) {
        super(context);

        textView = new EmojiTextView(context);
        textView.setTypeface(AndroidUtilities.regular());
        textView.setIncludeFontPadding(false);
        ThemeBind.textColor(textView, Theme.key_windowBackgroundWhiteBlackText);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        textView.setLines(1);
        textView.setMaxLines(1);
        textView.setSingleLine(true);
        textView.setEllipsize(TextUtils.TruncateAt.END);
        textView.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        addView(textView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP, 21, 10, 21, 0));

        valueTextView = new EmojiTextView(context);
        valueTextView.setTypeface(AndroidUtilities.regular());
        valueTextView.setIncludeFontPadding(false);
        ThemeBind.textColor(valueTextView, Theme.key_windowBackgroundWhiteGrayText2);
        valueTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        valueTextView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        valueTextView.setLines(1);
        valueTextView.setMaxLines(1);
        valueTextView.setSingleLine(true);
        setValuePadding(0, 0, 0);
        addView(valueTextView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP, 21, 35, 21, 0));

        imageView = new ImageView(context);
        imageView.setScaleType(ImageView.ScaleType.CENTER);
        ThemeBind.colorFilter(imageView, Theme.key_windowBackgroundWhiteGrayIcon, PorterDuff.Mode.MULTIPLY);
        imageView.setVisibility(GONE);
        addView(imageView, LayoutHelper.createFrame(52, 52, (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP, 8, 6, 8, 0));

        setMultilineDetail(true);

    }

    private app.heartgram.settings.SettingsTextRhythm titleRhythm, valueRhythm;

    /** Only the mod settings adapter opts into the beta20.8 row rhythm. */
    public void useSettingsTextRhythm() {
        if (titleRhythm != null) return;
        LayoutParams iconParams = (LayoutParams) imageView.getLayoutParams();
        iconParams.gravity = (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL;
        iconParams.topMargin = 0;
        titleRhythm = new app.heartgram.settings.SettingsTextRhythm(textView);
        valueRhythm = new app.heartgram.settings.SettingsTextRhythm(valueTextView);
    }

    private void setValuePadding(int left, int right, int bottom) {
        if (valueRhythm != null) valueRhythm.setPadding(left, right, bottom);
        else valueTextView.setPadding(left, 0, right, bottom);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (titleRhythm != null && valueTextView.getVisibility() == VISIBLE) {
            // Fixed top offsets are enough for ordinary labels, but real fallback
            // glyphs can exceed them. Measure both lines before constraining the row.
            int width = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY);
            int free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            super.onMeasure(width, free);
            LayoutParams tp = (LayoutParams) textView.getLayoutParams();
            LayoutParams vp = (LayoutParams) valueTextView.getLayoutParams();
            int valueTop = Math.max(AndroidUtilities.dp(35), tp.topMargin + textView.getMeasuredHeight());
            if (vp.topMargin != valueTop) {
                vp.topMargin = valueTop;
                super.onMeasure(width, free);
            }
            float shift = multiline ? 0 : AndroidUtilities.dp(app.exteraless.appearance.M3ListItems.detailRowHeight(64) - 64) / 2f;
            textView.setTranslationY(shift);
            valueTextView.setTranslationY(shift);
            if (!multiline) {
                int natural = Math.max(AndroidUtilities.dp(64), valueTop + valueTextView.getMeasuredHeight());
                int target = natural + AndroidUtilities.dp(app.exteraless.appearance.M3ListItems.detailRowHeight(64) - 64);
                setMeasuredDimension(getMeasuredWidth(), target + (needDivider ? 1 : 0));
            }
            return;
        }
        if (!multiline) {
            final float shift = AndroidUtilities.dp(app.exteraless.appearance.M3ListItems.detailRowHeight(64) - 64) / 2f;
            textView.setTranslationY(shift);
            valueTextView.setTranslationY(shift);
            super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(app.exteraless.appearance.M3ListItems.detailRowHeight(64)) + (needDivider ? 1 : 0), MeasureSpec.EXACTLY));
        } else {
            super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }
    }

    public TextView getTextView() {
        return textView;
    }

    public TextView getValueTextView() {
        return valueTextView;
    }

    public void setMultilineDetail(boolean value) {
        multiline = value;
        if (value) {
            valueTextView.setLines(0);
            valueTextView.setMaxLines(0);
            valueTextView.setSingleLine(false);
            setValuePadding(0, 0, AndroidUtilities.dp(12));
        } else {
            valueTextView.setLines(1);
            valueTextView.setMaxLines(1);
            valueTextView.setSingleLine(true);
            setValuePadding(0, 0, 0);
        }
    }

    public void setTextAndValue(CharSequence text, CharSequence value, boolean divider) {
        textView.setText(text);
        if (TextUtils.isEmpty(value)) {
            valueTextView.setVisibility(GONE);
        } else {
            valueTextView.setVisibility(VISIBLE);
        }
        valueTextView.setText(value);
        needDivider = divider;
        imageView.setVisibility(GONE);
        setWillNotDraw(!divider);
    }

    public void setIconColorKey(int key) {
        ThemeBind.colorFilter(imageView, key, PorterDuff.Mode.SRC_IN);
    }

    public void setTextAndValueAndIcon(String text, CharSequence value, int resId, boolean divider) {
        textView.setText(text);
        valueTextView.setText(value);
        imageView.setImageResource(resId);
        imageView.setVisibility(VISIBLE);
        int left = LocaleController.isRTL ? 0 : AndroidUtilities.dp(50);
        int right = LocaleController.isRTL ? AndroidUtilities.dp(50) : 0;
        if (titleRhythm != null) titleRhythm.setPadding(left, right, 0);
        else textView.setPadding(left, 0, right, 0);
        setValuePadding(left, right, multiline ? AndroidUtilities.dp(12) : 0);
        needDivider = divider;
        setWillNotDraw(!divider);
    }

    public void setValue(CharSequence value) {
        valueTextView.setText(value);
    }

    @Override
    public void invalidate() {
        super.invalidate();
        textView.invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (needDivider && Theme.dividerPaint != null) {
            canvas.drawLine(LocaleController.isRTL ? 0 : AndroidUtilities.dp(imageView.getVisibility() == VISIBLE ? 71 : 20), getMeasuredHeight() - 1, getMeasuredWidth() - (LocaleController.isRTL ? AndroidUtilities.dp(imageView.getVisibility() == VISIBLE ? 71 : 20) : 0), getMeasuredHeight() - 1, Theme.dividerPaint);
        }
    }
}
