package app.heartgram.tiles;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.DialogCell;
import org.telegram.ui.Components.CubicBezierInterpolator;

import java.util.List;

import app.exteraless.appearance.AppearanceConfig;
import app.exteraless.appearance.FoldersPreviewCell;

/** The real folder strip and bounded, non-interactive rows of this account. */
public final class TilesPreviewView extends LinearLayout {
    private final FoldersPreviewCell folders;
    private final Rows rows;

    public TilesPreviewView(Context context, Theme.ResourcesProvider provider, int account) {
        super(context);
        setOrientation(VERTICAL);
        PreviewFolders pages = new PreviewFolders(account);
        rows = new Rows(context, provider, account, pages);
        folders = new FoldersPreviewCell(context, provider, account, pages, rows::showPage);
        addView(folders, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(rows, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    public void refresh() {
        folders.refresh();
        rows.refresh();
    }

    public void refreshTiles() {
        rows.refresh();
    }

    private static final class Rows extends LinearLayout {
        private final PreviewFolders pages;
        private final DialogCell[] cells = new DialogCell[PreviewFolders.LIMIT];
        private final TextView empty;
        private final Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int currentPage = -1;
        private int count;
        private boolean tiled;
        private float radius, innerRadius;

        Rows(Context context, Theme.ResourcesProvider provider, int account, PreviewFolders pages) {
            super(context);
            this.pages = pages;
            setOrientation(VERTICAL);
            setPadding(0, 0, 0, dp(8));
            // Neither a story gesture nor a TalkBack action should navigate away from settings.
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            for (int i = 0; i < cells.length; i++) {
                DialogCell cell = new DialogCell(null, context, false, false, account, provider);
                cell.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                cells[i] = cell;
                addView(cell, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            }
            empty = new TextView(context);
            empty.setText(LocaleController.getString(R.string.FilterNoChatsToDisplay));
            empty.setGravity(Gravity.CENTER);
            empty.setTypeface(AndroidUtilities.regular());
            empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, provider));
            addView(empty, new LayoutParams(LayoutParams.MATCH_PARENT, dp(rowsHeightDp())));
            if (AppearanceConfig.sectionRadius() <= 0) {
                setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, provider));
            }
        }

        private int rowsHeightDp() {
            return PreviewFolders.LIMIT * (SharedConfig.useThreeLinesLayout ? 78 : 72);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            return false;
        }

        private void showPage(int page) {
            boolean change = page != currentPage && currentPage >= 0;
            boolean forward = page > currentPage;
            currentPage = page;
            MessagesController.DialogFilter filter = pages.filter(page);
            List<TLRPC.Dialog> items = pages.rows(page);
            count = Math.min(items.size(), cells.length);
            // Keep the real order and text. Show both tile groups even if every sampled chat is pinned.
            boolean pinAvailable = true;
            for (int i = 0; i < cells.length; i++) {
                DialogCell cell = cells[i];
                cell.setVisibility(i < count ? VISIBLE : GONE);
                if (i < count) {
                    cell.setDialogPreview(items.get(i), filter, pinAvailable);
                    if (cell.getIsPinned()) pinAvailable = false;
                    cell.checkHeight();
                }
            }
            empty.setVisibility(count == 0 ? VISIBLE : GONE);
            refresh();
            if (change && isShown() && isLaidOut() && SharedConfig.animationsEnabled()) {
                animate().cancel();
                setTranslationX(dp(10) * (forward != LocaleController.isRTL ? 1 : -1));
                animate().translationX(0).setDuration(180)
                        .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
            }
        }

        @Override protected void onDetachedFromWindow() {
            animate().cancel();
            setTranslationX(0);
            super.onDetachedFromWindow();
        }

        private boolean first(int i) {
            return i == 0 || cells[i - 1].getIsPinned() != cells[i].getIsPinned();
        }

        private boolean last(int i) {
            return i == count - 1 || first(i + 1);
        }

        void refresh() {
            tiled = ChatTiles.enabled();
            card.setColor(ChatTiles.tileColor());
            radius = dp(ChatTiles.radius());
            innerRadius = dp(Math.min(ChatTiles.INNER_RADIUS_DP, ChatTiles.radius()));
            int side = tiled ? dp(ChatTiles.SIDE_DP) : 0;
            float halfGap = ChatTiles.gap() / 2f;
            int extra = 0;
            for (int i = 0; i < count; i++) {
                DialogCell cell = cells[i];
                LayoutParams params = (LayoutParams) cell.getLayoutParams();
                int top = tiled ? dp(halfGap + (first(i) ? ChatTiles.GROUP_GAP_DP : 0)
                        + (i == 0 ? ChatTiles.LIST_TOP_DP : 0)) : 0;
                int bottom = tiled ? dp(halfGap + (last(i) ? ChatTiles.GROUP_GAP_DP : 0)) : 0;
                if (params.leftMargin != side || params.topMargin != top || params.bottomMargin != bottom) {
                    params.setMargins(side, top, side, bottom);
                    cell.setLayoutParams(params);
                }
                extra += top + bottom;
                cell.invalidate();
            }
            int minimum = dp(rowsHeightDp() + 8) + extra;
            if (getMinimumHeight() != minimum) setMinimumHeight(minimum);
            invalidate();
        }

        @Override protected boolean drawChild(Canvas canvas, View child, long time) {
            if (!tiled || !(child instanceof DialogCell)) return super.drawChild(canvas, child, time);
            int i = indexOfChild(child);
            path.rewind();
            ChatTiles.roundPath(path, child.getLeft(), child.getTop(), child.getRight(), child.getBottom(),
                    first(i) ? radius : innerRadius, last(i) ? radius : innerRadius);
            canvas.drawPath(path, card);
            int save = canvas.save();
            canvas.clipPath(path);
            boolean more = super.drawChild(canvas, child, time);
            canvas.restoreToCount(save);
            return more;
        }
    }
}
