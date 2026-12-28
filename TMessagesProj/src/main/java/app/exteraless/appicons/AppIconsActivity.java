package app.exteraless.appicons;

import static org.telegram.messenger.LocaleController.getString;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AppIconBulletinLayout;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Premium.PremiumFeatureBottomSheet;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.ui.LauncherIconController.LauncherIcon;
import org.telegram.ui.PremiumPreviewFragment;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.util.ArrayList;

public class AppIconsActivity extends BaseFragment {

    private final ArrayList<LauncherIcon> icons = new ArrayList<>();
    private LauncherIcon appliedIcon;
    private LauncherIcon previewIcon;

    private ContentView contentView;
    private AppIconHeroView heroView;
    private RecyclerListView listView;
    private GridLayoutManager layoutManager;
    private FrameLayout buttonContainer;
    private ButtonWithCounterView button;

    private int tint;
    private ValueAnimator tintAnimator;
    private GlassSourceColor glassSource;
    private int heroHeight;
    private int bottomInset;
    private float topFade;

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    public View createView(Context context) {
        icons.clear();
        icons.addAll(AppIcons.available(currentAccount));
        appliedIcon = previewIcon = AppIcons.current();
        tint = previewTint(context, previewIcon);

        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(false);
        actionBar.setCastShadows(false);
        actionBar.setAddToContainer(false);
        actionBar.setItemsColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText), false);
        actionBar.setItemsBackgroundColor(getThemedColor(Theme.key_listSelector), false);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        contentView = new ContentView(context);

        glassSource = new GlassSourceColor();
        glassSource.setColor(topColor());
        actionBar.setupGlass(new BlurredBackgroundDrawableViewFactory(glassSource),
                BlurredBackgroundProviderImpl.topPanelChatActivity(getResourceProvider()));
        actionBar.setGlassOnlyBack();

        heroView = new AppIconHeroView(context, getResourceProvider());
        heroView.set(previewIcon);
        contentView.addView(heroView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));

        listView = new RecyclerListView(context, getResourceProvider());
        layoutManager = new GridLayoutManager(context, 4);
        listView.setLayoutManager(layoutManager);
        listView.setAdapter(new Adapter());
        listView.setClipToPadding(false);
        listView.setVerticalScrollBarEnabled(false);
        listView.setSelectorDrawableColor(Color.TRANSPARENT);
        listView.setOnItemClickListener((view, position) -> {
            if (position >= 0 && position < icons.size()) {
                preview(icons.get(position));
            }
        });
        listView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                updateTopFade();
            }
        });
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        button = new ButtonWithCounterView(context, true, getResourceProvider());
        button.setRoundRadius(24);
        button.setOnClickListener(v -> apply());
        updateButton(false);
        buttonContainer = new FrameLayout(context);
        buttonContainer.addView(button, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48, Gravity.BOTTOM, 16, 12, 16, 12));
        buttonContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateListPadding());
        contentView.addView(buttonContainer, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        contentView.addView(actionBar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));
        updateButtonFade();
        fragmentView = contentView;
        return contentView;
    }

    @Override
    public void onFragmentDestroy() {
        cancelTintAnimation();
        super.onFragmentDestroy();
    }

    private void cancelTintAnimation() {
        if (tintAnimator != null) {
            tintAnimator.removeAllListeners();
            tintAnimator.removeAllUpdateListeners();
            tintAnimator.cancel();
            tintAnimator = null;
        }
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        bottomInset = bottom;
        if (contentView != null) {
            contentView.requestLayout();
        }
        updateListPadding();
    }

    @Override
    public boolean isLightStatusBar() {
        return AndroidUtilities.computePerceivedBrightness(topColor()) > 0.6f;
    }

    private void preview(LauncherIcon icon) {
        if (icon == previewIcon) {
            return;
        }
        previewIcon = icon;
        heroView.set(icon);
        animateTint(previewTint(getContext(), icon));
        updateButton(true);
        for (int i = 0; i < listView.getChildCount(); i++) {
            View child = listView.getChildAt(i);
            if (child instanceof AppIconCell) {
                AppIconCell cell = (AppIconCell) child;
                cell.set(cell.getIcon(), cell.getIcon() == previewIcon, true);
            }
        }
    }

    private void apply() {
        if (previewIcon == null || button.isLoading()) {
            return;
        }
        if (previewIcon == appliedIcon) {
            finishFragment();
            return;
        }
        if (AppIcons.locked(previewIcon)) {
            showDialog(new PremiumFeatureBottomSheet(this, PremiumPreviewFragment.PREMIUM_FEATURE_APPLICATION_ICONS, true));
            return;
        }
        LauncherIcon requested = previewIcon;
        ButtonWithCounterView source = button;
        source.setLoading(true);
        AppIcons.apply(requested, success -> {
            if (source != button) return;
            source.setLoading(false);
            if (success) appliedIcon = requested;
            updateButton(true);
            if (getParentActivity() == null || fragmentView == null || !fragmentView.isAttachedToWindow()) return;
            if (success) {
                Bulletin.make(this, new AppIconBulletinLayout(getContext(), appliedIcon, getResourceProvider()),
                        Bulletin.DURATION_SHORT).show();
            } else {
                BulletinFactory.of(this).createErrorBulletin(getString(R.string.HGIconApplyError)).show();
            }
        });
    }

    private void updateButton(boolean animated) {
        if (button != null) {
            button.setText(getString(previewIcon == appliedIcon ? R.string.AppIconsKeep : R.string.AppIconsSelect), animated);
        }
    }

    private int previewTint(Context context, LauncherIcon icon) {
        int accent = AppIcons.tint(AppIcons.accent(context, icon));
        return accent == 0 ? getThemedColor(Theme.key_windowBackgroundGray) : accent;
    }

    private int baseColor() {
        int gray = getThemedColor(Theme.key_windowBackgroundGray);
        return tint == 0 ? gray : ColorUtils.blendARGB(gray, tint, 0.25f);
    }

    private int topColor() {
        return tint == 0 ? baseColor() : ColorUtils.blendARGB(baseColor(), tint, 0.7f);
    }

    private void animateTint(int to) {
        cancelTintAnimation();
        if (tint == to) {
            return;
        }
        int from = tint;
        tintAnimator = ValueAnimator.ofFloat(0f, 1f).setDuration(280);
        tintAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        tintAnimator.addUpdateListener(a -> {
            tint = ColorUtils.blendARGB(from, to, (float) a.getAnimatedValue());
            invalidateTop();
        });
        tintAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                tint = to;
                updateStatusBar();
            }
        });
        tintAnimator.start();
    }

    private void invalidateTop() {
        contentView.invalidate();
        if (glassSource != null) {
            glassSource.setColor(topColor());
            actionBar.invalidate();
        }
    }

    private void updateStatusBar() {
        if (getParentActivity() != null) {
            AndroidUtilities.setLightStatusBar(getParentActivity().getWindow(), isLightStatusBar());
        }
    }

    private void updateButtonFade() {
        int color = getThemedColor(Theme.key_windowBackgroundWhite);
        buttonContainer.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{ColorUtils.setAlphaComponent(color, 0), color, color}));
    }

    private void updateListPadding() {
        if (listView == null) {
            return;
        }
        int side = AndroidUtilities.dp(8);
        int top = AndroidUtilities.dp(10);
        int bottom = buttonContainer != null && buttonContainer.getHeight() > 0
                ? buttonContainer.getHeight() : bottomInset + AndroidUtilities.dp(72);
        if (listView.getPaddingTop() != top || listView.getPaddingBottom() != bottom || listView.getPaddingLeft() != side) {
            listView.setPadding(side, top, side, bottom);
        }
        updateTopFade();
    }

    private void updateTopFade() {
        int offset = listView.computeVerticalScrollOffset();
        float fade = Math.max(0f, Math.min(1f, offset / (float) AndroidUtilities.dp(16)));
        if (fade != topFade) {
            topFade = fade;
            contentView.invalidate();
        }
    }

    private int spanCount(int width) {
        float available = width - AndroidUtilities.dp(8) * 2;
        int count = Math.max(3, Math.min(8, Math.round(available / AndroidUtilities.dp(100))));
        return count < 8 && available / count > AndroidUtilities.dp(112) ? count + 1 : count;
    }

    private class ContentView extends FrameLayout {

        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint panelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path panelPath = new Path();
        private final float[] radii = new float[8];
        private int glowColor;
        private float glowCy;
        private int glowWidth;
        private GradientDrawable topFadeDrawable;
        private int topFadeColor;

        ContentView(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            // Reserve the preview before the grid's first layout. Scrolling and
            // changing the selection must not move the preview or jump the grid.
            int available = MeasureSpec.getSize(heightMeasureSpec) - bottomInset - AndroidUtilities.statusBarHeight;
            boolean compact = available < AndroidUtilities.dp(480);
            int pad = AndroidUtilities.dp(compact ? 8 : 28);
            int foot = AndroidUtilities.dp(compact ? 10 : 40);
            heroView.setPadding(0, AndroidUtilities.statusBarHeight + pad, 0, foot);
            int budget = Math.round(available * .42f) - pad - foot - heroView.getTextBlockHeight();
            int previewDp = Math.max(48, Math.min(AppIconHeroView.PREVIEW_DP, (int) (budget / AndroidUtilities.density)));
            heroView.setPreviewSizeDp(previewDp);
            heroHeight = AndroidUtilities.statusBarHeight + pad + AndroidUtilities.dp(previewDp)
                    + heroView.getTextBlockHeight() + foot;
            ((LayoutParams) listView.getLayoutParams()).topMargin = heroHeight;
            buttonContainer.setPadding(0, 0, 0, bottomInset);
            int span = spanCount(MeasureSpec.getSize(widthMeasureSpec));
            if (layoutManager.getSpanCount() != span) {
                layoutManager.setSpanCount(span);
            }
            updateListPadding();
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            updateTopFade();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawColor(baseColor());
            if (tint == 0 || heroHeight <= 0) {
                return;
            }
            float cy = heroView.previewCenterY();
            if (glowColor != tint || glowWidth != getWidth() || glowCy != cy) {
                glowColor = tint;
                glowWidth = getWidth();
                glowCy = cy;
                float radius = Math.max(getWidth(), heroHeight) * 0.9f;
                glowPaint.setShader(new RadialGradient(getWidth() / 2f, cy, radius,
                        new int[]{ColorUtils.setAlphaComponent(tint, 200), ColorUtils.setAlphaComponent(tint, 0)},
                        new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            }
            canvas.drawRect(0, 0, getWidth(), heroHeight + AndroidUtilities.dp(20), glowPaint);
        }

        @Override
        protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
            if (child != listView) {
                return super.drawChild(canvas, child, drawingTime);
            }
            float radius = AndroidUtilities.dp(20);
            radii[0] = radii[1] = radii[2] = radii[3] = radius;
            float top = listView.getY();
            AndroidUtilities.rectTmp.set(0, top, getWidth(), getHeight());
            panelPath.rewind();
            panelPath.addRoundRect(AndroidUtilities.rectTmp, radii, Path.Direction.CW);
            int white = getThemedColor(Theme.key_windowBackgroundWhite);
            panelPaint.setColor(white);
            canvas.drawPath(panelPath, panelPaint);
            canvas.save();
            canvas.clipPath(panelPath);
            boolean result = super.drawChild(canvas, child, drawingTime);
            if (topFade > 0f) {
                if (topFadeDrawable == null || topFadeColor != white) {
                    topFadeColor = white;
                    topFadeDrawable = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                            new int[]{white, ColorUtils.setAlphaComponent(white, 0)});
                }
                topFadeDrawable.setBounds(0, (int) top, getWidth(), (int) top + AndroidUtilities.dp(24));
                topFadeDrawable.setAlpha((int) (topFade * 255));
                topFadeDrawable.draw(canvas);
            }
            canvas.restore();
            return result;
        }
    }

    private class Adapter extends RecyclerListView.SelectionAdapter {

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @Override
        public int getItemCount() {
            return icons.size();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            AppIconCell cell = new AppIconCell(parent.getContext(), getResourceProvider());
            cell.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(cell);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            LauncherIcon icon = icons.get(position);
            ((AppIconCell) holder.itemView).set(icon, icon == previewIcon, false);
        }
    }
}
