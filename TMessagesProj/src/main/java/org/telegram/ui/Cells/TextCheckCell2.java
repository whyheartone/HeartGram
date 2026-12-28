/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Switch;

public class TextCheckCell2 extends FrameLayout {

    public int id;
    private TextView textView;
    private TextView valueTextView;
    private Switch checkBox;
    private boolean needDivider;
    private boolean isMultiline;

    private LinearLayout collapseViewContainer;
    private AnimatedTextView animatedTextView;
    private View collapsedArrow;
    private boolean arrowCollapsed;
    private boolean wrappingGroupTitle;
    private View checkBoxClickArea;

    public void setCollapseArrow(String text, boolean collapsed, Runnable onCheckClick) {
        setCollapseArrow(text, collapsed, true, onCheckClick);
    }

    public void setCollapseArrow(String text, boolean collapsed, boolean animated, Runnable onCheckClick) {
        animated &= collapseViewContainer != null && collapseViewContainer.getVisibility() == VISIBLE
                && isAttachedToWindow() && isLaidOut() && org.telegram.messenger.SharedConfig.animationsEnabled();
        if (collapseViewContainer == null) {
            collapseViewContainer = new LinearLayout(getContext());
            collapseViewContainer.setOrientation(LinearLayout.HORIZONTAL);
            animatedTextView = new AnimatedTextView(getContext(), false, true, true);
            animatedTextView.setTextSize(dp(14));
            animatedTextView.getDrawable().setAllowCancel(true);
            ThemeBind.textColor(animatedTextView, Theme.key_windowBackgroundWhiteBlackText);
            animatedTextView.setTypeface(AndroidUtilities.bold());
            animatedTextView.setAnimationProperties(.4f, 0, 160, CubicBezierInterpolator.EASE_OUT_QUINT);
            collapseViewContainer.addView(animatedTextView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT,20));

            collapsedArrow = new View(getContext());
            Drawable drawable = getContext().getResources().getDrawable(R.drawable.arrow_more).mutate();
            ThemeBind.drawableColorFilter(this, drawable, Theme.key_windowBackgroundWhiteBlackText, PorterDuff.Mode.MULTIPLY);
            collapsedArrow.setBackground(drawable);
            collapseViewContainer.addView(collapsedArrow, LayoutHelper.createLinear(16, 16, Gravity.CENTER_VERTICAL));
            collapseViewContainer.setClipChildren(false);
            setClipChildren(false);
            addView(collapseViewContainer, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL));

            checkBoxClickArea = new View(getContext()) {
                @Override
                protected void onDraw(Canvas canvas) {
                    super.onDraw(canvas);
                    int x = LocaleController.isRTL ? getWidth() - 1 : 0;
                    canvas.drawLine(x, dp(14), x, getHeight() - dp(14), Theme.dividerPaint);
                }
            };
            checkBoxClickArea.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2));
            addView(checkBoxClickArea, LayoutHelper.createFrame(76, LayoutHelper.MATCH_PARENT, LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT));
        }
        collapseViewContainer.setVisibility(View.VISIBLE);
        checkBoxClickArea.setVisibility(View.VISIBLE);
        if (!animated) animatedTextView.cancelAnimation();
        animatedTextView.setText(text, animated);
        // Keep the title width stable while e.g. 9/13 changes to 10/13.
        int slash = text == null ? -1 : text.indexOf('/');
        int counterWidth = LayoutParams.WRAP_CONTENT;
        if (slash > 0 && slash < text.length() - 1) {
            String total = text.substring(slash + 1);
            counterWidth = (int) Math.ceil(Math.max(animatedTextView.getPaint().measureText(text),
                    animatedTextView.getPaint().measureText(total + "/" + total))) + dp(1);
        }
        if (animatedTextView.getLayoutParams().width != counterWidth) {
            animatedTextView.getLayoutParams().width = counterWidth;
            collapseViewContainer.requestLayout();
        }
        updateArrow(collapsed, animated);
        checkBoxClickArea.setOnClickListener(v -> {
            boolean before = isChecked();
            onCheckClick.run();
            // The new state is bound on the next RecyclerView layout.
            app.heartgram.Haptics.toggle(v, !before);
        });
    }

    public boolean hasCollapseArrow() {
        return collapseViewContainer != null && collapseViewContainer.getVisibility() == VISIBLE;
    }

    private void updateArrow(boolean collapsed, boolean animated) {
        if (animated && arrowCollapsed == collapsed) return;
        arrowCollapsed = collapsed;
        collapsedArrow.animate().cancel();
        float angle = collapsed ? 0f : 180f;
        if (animated && collapsedArrow.getRotation() != angle) {
            collapsedArrow.animate().rotation(angle).setDuration(165)
                    .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
        } else {
            collapsedArrow.setRotation(angle);
        }
    }

    public void setCollapsed(boolean collapsed) {
        if (collapsedArrow != null) {
            updateArrow(collapsed, isAttachedToWindow() && isLaidOut()
                    && collapseViewContainer.getVisibility() == VISIBLE
                    && org.telegram.messenger.SharedConfig.animationsEnabled());
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (collapsedArrow != null) {
            updateArrow(arrowCollapsed, false);
            animatedTextView.cancelAnimation();
        }
        super.onDetachedFromWindow();
    }

    public View getCollapseContainer() {
        return collapseViewContainer;
    }

    public void hideCollapseArrow() {
        if (collapseViewContainer != null) {
            updateArrow(true, false);
            animatedTextView.cancelAnimation();
            collapseViewContainer.setVisibility(View.GONE);
        }
        if (checkBoxClickArea != null) {
            checkBoxClickArea.setOnClickListener(null);
            checkBoxClickArea.setVisibility(View.GONE);
        }
    }

    public TextCheckCell2(Context context) {
        this(context, null);
    }

    public TextCheckCell2(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);

        textView = new TextView(context);
        textView.setTypeface(AndroidUtilities.regular());
        ThemeBind.textColor(textView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        textView.setLines(1);
        textView.setMaxLines(1);
        textView.setSingleLine(true);
        textView.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        textView.setEllipsize(TextUtils.TruncateAt.END);
        addView(textView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP, LocaleController.isRTL ? 64 : 21, 0, LocaleController.isRTL ? 21 : 64, 0));

        valueTextView = new TextView(context);
        valueTextView.setTypeface(AndroidUtilities.regular());
        ThemeBind.textColor(valueTextView, Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
        valueTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        valueTextView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        valueTextView.setLines(1);
        valueTextView.setMaxLines(1);
        valueTextView.setSingleLine(true);
        valueTextView.setPadding(0, 0, 0, 0);
        valueTextView.setEllipsize(TextUtils.TruncateAt.END);
        addView(valueTextView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP, LocaleController.isRTL ? 64 : 21, 35, LocaleController.isRTL ? 21 : 64, 0));

        checkBox = new Switch(context);
        checkBox.setDrawIconType(1);
        addView(checkBox, LayoutHelper.createFrame(37, 40, (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL, 22, 0, 22, 0));
    }

    /**
     * Обычные цвета переключателя вместо «разрешительных».
     *
     * Switch по умолчанию красит выключенное состояние в key_fill_RedNormal и
     * рисует иконку замка (drawIconType 1) — это стиль экрана прав участника,
     * где красный означает «запрещено». В обычных настройках он читается как
     * ошибка: у сворачиваемых групп заголовок горел красным просто потому, что
     * внутри ничего не выбрано.
     */
    public void useStandardSwitchColors() {
        checkBox.setDrawIconType(0);
        checkBox.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked,
                Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (collapseViewContainer != null) {
            boolean visible = collapseViewContainer.getVisibility() == VISIBLE;
            int width = MeasureSpec.getSize(widthMeasureSpec);
            if (visible) collapseViewContainer.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int end = visible ? dp(88) + collapseViewContainer.getMeasuredWidth() : dp(64);
            LayoutParams lp = (LayoutParams) textView.getLayoutParams();
            lp.leftMargin = LocaleController.isRTL ? end : dp(21);
            lp.rightMargin = LocaleController.isRTL ? dp(21) : end;
            boolean wrap = visible && !isMultiline && valueTextView.getVisibility() != VISIBLE;
            if (wrappingGroupTitle != wrap) {
                wrappingGroupTitle = wrap;
                textView.setSingleLine(!wrap);
                textView.setMaxLines(wrap ? Integer.MAX_VALUE : 1);
            }
            if (wrap) {
                textView.measure(MeasureSpec.makeMeasureSpec(Math.max(1, width - end - dp(21)
                        - getPaddingLeft() - getPaddingRight()), MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int height = Math.max(dp(app.exteraless.appearance.M3ListItems.rowHeight(50)),
                        textView.getMeasuredHeight() + dp(16));
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height + (needDivider ? 1 : 0), MeasureSpec.EXACTLY));
                return;
            }
        }
        if (isMultiline) {
            super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        } else {
            super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(valueTextView.getVisibility() == VISIBLE ? 64 : 50) + (needDivider ? 1 : 0), MeasureSpec.EXACTLY));
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (collapseViewContainer != null && collapseViewContainer.getVisibility() == VISIBLE) {
            int x = LocaleController.isRTL
                    ? Math.max(checkBoxClickArea.getRight() + dp(4),
                            textView.getLeft() - dp(8) - collapseViewContainer.getMeasuredWidth())
                    : Math.min(checkBoxClickArea.getLeft() - dp(4) - collapseViewContainer.getMeasuredWidth(),
                            textView.getRight() + dp(8));
            collapseViewContainer.setTranslationX(x - collapseViewContainer.getLeft());
        }
    }

    public void setTextAndCheck(String text, boolean checked, boolean divider) {
        setTextAndCheck(text, checked, divider, false);
    }

    public void setTextAndCheck(String text, boolean checked, boolean divider, boolean animated) {
        textView.setText(text);
        isMultiline = false;
        checkBox.setChecked(checked, animated);
        needDivider = divider;
        valueTextView.setVisibility(GONE);
        LayoutParams layoutParams = (LayoutParams) textView.getLayoutParams();
        layoutParams.height = LayoutParams.MATCH_PARENT;
        layoutParams.topMargin = 0;
        textView.setLayoutParams(layoutParams);
        setWillNotDraw(!divider);
    }

    public void setTextAndValueAndCheck(CharSequence text, CharSequence value, boolean checked, boolean multiline, boolean divider) {
        textView.setText(text);
        valueTextView.setText(value);
        checkBox.setChecked(checked, false);
        needDivider = divider;
        valueTextView.setVisibility(VISIBLE);
        isMultiline = multiline;
        if (multiline) {
            valueTextView.setLines(0);
            valueTextView.setMaxLines(0);
            valueTextView.setSingleLine(false);
            valueTextView.setEllipsize(null);
            valueTextView.setPadding(0, 0, 0, dp(11));
        } else {
            valueTextView.setLines(1);
            valueTextView.setMaxLines(1);
            valueTextView.setSingleLine(true);
            valueTextView.setEllipsize(TextUtils.TruncateAt.END);
            valueTextView.setPadding(0, 0, 0, 0);
        }
        LayoutParams layoutParams = (LayoutParams) textView.getLayoutParams();
        layoutParams.height = LayoutParams.WRAP_CONTENT;
        layoutParams.topMargin = dp(10);
        textView.setLayoutParams(layoutParams);
        setWillNotDraw(!divider);
    }

    @Override
    public void setEnabled(boolean value) {
        super.setEnabled(value);
        textView.clearAnimation();
        valueTextView.clearAnimation();
        checkBox.clearAnimation();
        if (value) {
            textView.setAlpha(1.0f);
            valueTextView.setAlpha(1.0f);
            checkBox.setAlpha(1.0f);
            if (animatedTextView != null) {
                animatedTextView.setAlpha(1.0f);
            }
            if (collapsedArrow != null) {
                collapsedArrow.setAlpha(1.0f);
            }
        } else {
            checkBox.setAlpha(0.5f);
            textView.setAlpha(0.5f);
            valueTextView.setAlpha(0.5f);
            if (animatedTextView != null) {
                animatedTextView.setAlpha(0.6f);
            }
            if (collapsedArrow != null) {
                collapsedArrow.setAlpha(0.6f);
            }
        }
    }

    public void setEnabled(boolean value, boolean animated) {
        super.setEnabled(value);
        if (animated) {
            textView.clearAnimation();
            valueTextView.clearAnimation();
            checkBox.clearAnimation();
            textView.animate().alpha(value ? 1 : .5f).start();
            valueTextView.animate().alpha(value ? 1 : .5f).start();
            checkBox.animate().alpha(value ? 1 : .5f).start();
        } else {
            if (value) {
                textView.setAlpha(1.0f);
                valueTextView.setAlpha(1.0f);
                checkBox.setAlpha(1.0f);
            } else {
                checkBox.setAlpha(0.5f);
                textView.setAlpha(0.5f);
                valueTextView.setAlpha(0.5f);
            }
        }
    }

    public void setChecked(boolean checked) {
        checkBox.setChecked(checked, true);
    }

    public void setIcon(int icon) {
        checkBox.setIcon(icon);
    }

    public boolean hasIcon() {
        return checkBox.hasIcon();
    }

    public boolean isChecked() {
        return checkBox.isChecked();
    }

    public Switch getCheckBox() {
        return checkBox;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (needDivider) {
            canvas.drawLine(LocaleController.isRTL ? 0 : dp(20), getMeasuredHeight() - 1, getMeasuredWidth() - (LocaleController.isRTL ? dp(20) : 0), getMeasuredHeight() - 1, Theme.dividerPaint);
        }
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(checkBox.isChecked());
    }
}
