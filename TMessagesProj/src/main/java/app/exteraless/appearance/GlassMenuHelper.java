package app.exteraless.appearance;

import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.ReactionsContainerLayout;
import org.telegram.ui.Components.ScrimOptions;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProvider;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProviderBuilder;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.source.GlassSourceBitmap;
import org.telegram.ui.Components.blur3.utils.Blur3Utils;

/** Матовое стекло под меню сообщения и панелью реакций. */
public abstract class GlassMenuHelper {
    public static final int PANEL_RADIUS_DP = 24;

    private GlassMenuHelper() {
    }

    public static org.telegram.ui.Components.ItemOptions newChoiceMenu(org.telegram.ui.ActionBar.BaseFragment fragment, View row) {
        View anchor = row;
        if (row instanceof org.telegram.ui.Cells.TextSettingsCell cell) {
            View value = cell.getValueTextView();
            if (value != null && value.isShown() && value.getWidth() > 0) anchor = value;
        }
        var style = app.heartgram.settings.MessageMenuStyle.GLASS;
        var options = new SettingsChoiceOptions(fragment, row, anchor, style);
        if (style == app.heartgram.settings.MessageMenuStyle.GLASS && blurAvailable(fragment.getCurrentAccount(), fragment.getResourceProvider())) {
            // Keep the detached fallback styled too; the inline chooser draws its own live glass.
            options.setMenuGlassLook(defaultMenuBackground(fragment.getResourceProvider()));
        }
        // ItemOptions.setMinWidth also makes every row exactly that wide; let long localized labels measure.
        // The value remains drawn in its row. Do not replay it at the old width/position when it changes.
        return options.setDrawScrim(false).setDimAlpha(0)
                .setGravity(org.telegram.messenger.LocaleController.isRTL ? android.view.Gravity.LEFT : android.view.Gravity.RIGHT);
    }

    public static void showChoices(org.telegram.ui.ActionBar.BaseFragment fragment, View row,
                                   BlurredBackgroundDrawableViewFactory factory, CharSequence[] labels,
                                   int selected, java.util.function.IntConsumer select) {
        showChoices(fragment, row, labels, selected, select, false);
    }

    /** The title picker has a compact glass variant; other setting pickers keep their normal row height. */
    public static void showChoices(org.telegram.ui.ActionBar.BaseFragment fragment, View row,
                                   CharSequence[] labels, int selected, java.util.function.IntConsumer select,
                                   boolean compactGlassTitle) {
        var accessibility = compactGlassTitle ? (android.view.accessibility.AccessibilityManager)
                row.getContext().getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) : null;
        final boolean compact = compactGlassTitle
                && row.getResources().getConfiguration().fontScale <= 1f
                && accessibility != null && !accessibility.isEnabled();
        var options = newChoiceMenu(fragment, row);
        for (int i = 0; i < labels.length; i++) {
            int index = i;
            options.add(labels[i], () -> select.accept(index));
            if (i == selected) options.putCheck();
            if (compact) {
                var item = options.getLast();
                if (item != null && item.getTextView().getLineHeight() <= AndroidUtilities.dp(36)) {
                    item.setItemHeight(44);
                }
            }
        }
        options.show();
    }

    public static boolean blurAvailable(int currentAccount, Theme.ResourcesProvider resourcesProvider) {
        return BlurredBackgroundProviderImpl.checkBlurEnabled(currentAccount, resourcesProvider);
    }

    public static int panelColor(Theme.ResourcesProvider resources, boolean dark) {
        int base = Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, resources);
        int opacity = app.heartgram.settings.MessageMenuStyle.opacity();
        return opacity == 0 ? Theme.multAlpha(base, dark ? .80f : .76f)
                : androidx.core.graphics.ColorUtils.setAlphaComponent(base, Math.round(255f * opacity / 100f));
    }

    private static BlurredBackgroundProviderBuilder scrimMenuGlass(Theme.ResourcesProvider resourcesProvider) {
        return new BlurredBackgroundProviderBuilder(resourcesProvider)
            .setBackgroundColor(GlassMenuHelper::panelColor)
            // The same subtle rim as the chat's glass controls (the engine suppresses
            // highlights when glare is disabled); the inside still samples the conversation.
            .setStrokeColorTop(0x28FFFFFF, 0x28FFFFFF)
            .setStrokeColorBottom(0x14FFFFFF, 0x14FFFFFF)
            .setStrokeColorFull(0, 0)
            .setStrokeWidth(AndroidUtilities.dpf2(.55f), AndroidUtilities.dpf2(.55f));
    }

    public static BlurredBackgroundProvider defaultMenuBackground(Theme.ResourcesProvider resourcesProvider) {
        return scrimMenuGlass(resourcesProvider)
            .setBackgroundColor((r, dark) -> Theme.multAlpha(Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, r), dark ? .80f : .76f))
            .setShadowColor(0x26000000, 0)
            .setShadowLayer(AndroidUtilities.dpf2(4.0f), 0.0f, 0.0f)
            .build();
    }

    public static BlurredBackgroundProvider scrimMenuBackground(Theme.ResourcesProvider resourcesProvider) {
        return scrimMenuGlass(resourcesProvider)
            .setShadowColor(0x26000000, 0)
            .setShadowLayer(AndroidUtilities.dpf2(4.0f), 0.0f, 0.0f)
            .build();
    }

    public static BlurredBackgroundProvider scrimMenuBackgroundFill(Theme.ResourcesProvider resourcesProvider) {
        return scrimMenuGlass(resourcesProvider)
            .setShadowColor(0, 0)
            .build();
    }

    public static BlurredBackgroundDrawable createPanelBackground(BlurredBackgroundDrawableViewFactory factory,
                                                                  Theme.ResourcesProvider resourcesProvider,
                                                                  View view) {
        return factory.create(view, true)
            .setColorProvider(scrimMenuBackground(resourcesProvider))
            .setRadius(AndroidUtilities.dp(PANEL_RADIUS_DP))
            .setPadding(AndroidUtilities.dp(8.0f))
            .setHasPadding(true);
    }

    public static BlurredBackgroundDrawable createFill(BlurredBackgroundDrawableViewFactory factory,
                                                       Theme.ResourcesProvider resourcesProvider,
                                                       View view) {
        return factory.create(view, true).setColorProvider(scrimMenuBackgroundFill(resourcesProvider));
    }

    public static void draw(BlurredBackgroundDrawable drawable, Canvas canvas, RectF rect, float radius, int alpha) {
        draw(drawable, canvas, rect, radius, alpha, 0.0f, 0.0f);
    }

    /**
     * Смещение компенсируется сдвигом холста: сам drawable рисуется по целым
     * координатам, поэтому его двигают вместе с канвасом.
     */
    public static void draw(BlurredBackgroundDrawable drawable, Canvas canvas, RectF rect,
                            float radius, int alpha, float offsetX, float offsetY) {
        final boolean translate = offsetX != 0.0f || offsetY != 0.0f;
        if (translate) {
            canvas.save();
            canvas.translate(-offsetX, -offsetY);
        }
        drawable.setRadius(radius);
        drawable.setAlpha(alpha);
        drawable.setBounds(
            Math.round(rect.left + offsetX),
            Math.round(rect.top + offsetY),
            Math.round(rect.right + offsetX),
            Math.round(rect.bottom + offsetY));
        drawable.draw(canvas);
        if (translate) {
            canvas.restore();
        }
    }

    public static void applyToGaps(View view, int color) {
        applyToGaps(view, color, false);
    }

    /** Рекурсивно по всем {@code GapView} внутри меню. */
    public static void applyToGaps(View view, int color, boolean dividerVisible) {
        if (view instanceof ActionBarPopupWindow.GapView) {
            final ActionBarPopupWindow.GapView gapView = (ActionBarPopupWindow.GapView) view;
            gapView.setColor(color);
            gapView.setDividerVisible(dividerVisible);
        } else if (view instanceof ViewGroup) {
            final ViewGroup viewGroup = (ViewGroup) view;
            for (int i = 0; i < viewGroup.getChildCount(); i++) {
                applyToGaps(viewGroup.getChildAt(i), color, dividerVisible);
            }
        }
    }

    public static void applyToPopup(BlurredBackgroundDrawableViewFactory factory,
                                    Theme.ResourcesProvider resourcesProvider,
                                    ActionBarPopupWindow.ActionBarPopupWindowLayout popupLayout) {
        popupLayout.setBackground(createPanelBackground(factory, resourcesProvider, popupLayout));
        popupLayout.setGlassBackgroundFactory(factory);
        if (popupLayout.getSwipeBack() != null && !popupLayout.isMessageMenu()) {
            popupLayout.getSwipeBack().setForegroundDrawable(createFill(factory, resourcesProvider, popupLayout.getSwipeBack()));
        }
    }

    public static void applyToReactions(BlurredBackgroundDrawableViewFactory factory,
                                        Theme.ResourcesProvider resourcesProvider,
                                        ReactionsContainerLayout reactionsContainerLayout) {
        reactionsContainerLayout.setGlassBackground(factory, scrimMenuBackgroundFill(resourcesProvider));
    }

    /**
     * Переиспользуемое меню переключают между стеклом
     * и обычным popup'ом на лету.
     */
    public static void applyToReusedMenu(BlurredBackgroundDrawableViewFactory factory,
                                         GlassSourceBitmap sourceBitmap,
                                         Theme.ResourcesProvider resourcesProvider,
                                         ActionBarPopupWindow.ActionBarPopupWindowLayout popupLayout,
                                         View rootView,
                                         boolean glass) {
        if (popupLayout == null) {
            return;
        }
        if (glass) {
            applyToPopup(factory, resourcesProvider, popupLayout);
            applyToGaps(popupLayout, separatorColor(true, resourcesProvider));
            captureBlur(sourceBitmap, factory, rootView);
        } else {
            final Drawable background = popupLayout.getResources().getDrawable(R.drawable.popup_fixed_alert4).mutate();
            popupLayout.setBackgroundDrawable(background);
            popupLayout.setBackgroundColor(Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, resourcesProvider));
            popupLayout.setGlassBackgroundFactory(null);
            if (popupLayout.getSwipeBack() != null) {
                popupLayout.getSwipeBack().setForegroundDrawable(null);
            }
            applyToGaps(popupLayout, separatorColor(false, resourcesProvider), true);
        }
    }

    /** Снимок экрана под меню для источника блюра. */
    public static void captureBlur(final GlassSourceBitmap sourceBitmap,
                                   final BlurredBackgroundDrawableViewFactory factory,
                                   final View view) {
        ScrimOptions.makeMenuBlurBitmap(null, bitmapOptions -> {
            sourceBitmap.setBitmap(bitmapOptions);
            Blur3Utils.checkBitmapSourceMatrixScale(sourceBitmap, view);
            factory.invalidateAllLinkedViews();
        });
    }

    /**
     * Цвет «зазора» между группами пунктов.
     * На стекле сплошной разделитель заменяется еле заметной подложкой цвета текста.
     */
    public static int separatorColor(boolean glass, Theme.ResourcesProvider resourcesProvider) {
        if (!glass) {
            return Theme.getColor(Theme.key_actionBarDefaultSubmenuSeparator, resourcesProvider);
        }
        final boolean isDark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
        return Theme.multAlpha(Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, resourcesProvider),
            isDark ? 0.03f : 0.06f);
    }
}
