package org.telegram.ui.Components;

import android.view.MotionEvent;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;

import androidx.recyclerview.widget.RecyclerView;

public class RecyclerViewItemRangeSelector implements RecyclerView.OnItemTouchListener {

    private RecyclerView recyclerView;

    private int lastDraggedIndex = -1;
    private boolean dragSelectActive;

    private int hotspotTopBoundStart;
    private int hotspotTopBoundEnd;
    private int hotspotBottomBoundStart;
    private int hotspotBottomBoundEnd;
    private boolean inTopHotspot;
    private boolean inBottomHotspot;

    private int autoScrollVelocity;
    private boolean isAutoScrolling;

    private int hotspotHeight = AndroidUtilities.dp(80);
    private int hotspotOffsetTop;
    private int hotspotOffsetBottom;

    private RecyclerViewItemRangeSelectorDelegate delegate;

    public interface RecyclerViewItemRangeSelectorDelegate {
        int getItemCount();
        void setSelected(View view, int index, boolean selected);
        boolean isSelected(int index);
        boolean isIndexSelectable(int index);
        void onStartStopSelection(boolean start);
    }

    private final Runnable autoScrollRunnable = new Runnable() {
        @Override
        public void run() {
            isAutoScrolling = false;
            if (!dragSelectActive || recyclerView == null || !recyclerView.isAttachedToWindow()) {
                onDragSelectionStop();
                return;
            }
            int direction = inTopHotspot ? -1 : inBottomHotspot ? 1 : 0;
            if (direction == 0 || autoScrollVelocity == 0 || !recyclerView.canScrollVertically(direction)) return;
            int dy = Math.max(1, Math.round(autoScrollVelocity * Math.min(2f, AndroidUtilities.screenRefreshTime * .06f)));
            recyclerView.scrollBy(0, direction * dy);
            if (dragSelectActive) scheduleAutoScroll();
        }
    };

    private void scheduleAutoScroll() {
        if (isAutoScrolling) return;
        isAutoScrolling = true;
        recyclerView.postOnAnimation(autoScrollRunnable);
    }

    private void cancelAutoScroll() {
        if (isAutoScrolling) recyclerView.removeCallbacks(autoScrollRunnable);
        isAutoScrolling = inTopHotspot = inBottomHotspot = false;
    }

    public RecyclerViewItemRangeSelector(RecyclerViewItemRangeSelectorDelegate recyclerViewItemRangeSelectorDelegate) {
        delegate = recyclerViewItemRangeSelectorDelegate;
    }

    private void disableAutoScroll() {
        hotspotHeight = -1;
        hotspotOffsetTop = -1;
        hotspotOffsetBottom = -1;
    }

    @Override
    public boolean onInterceptTouchEvent(RecyclerView rv, MotionEvent e) {
        boolean adapterIsEmpty = rv.getAdapter() == null || rv.getAdapter().getItemCount() == 0;
        boolean result = dragSelectActive && !adapterIsEmpty;

        if (result) {
            recyclerView = rv;

            if (hotspotHeight > -1) {
                hotspotTopBoundStart = hotspotOffsetTop;
                hotspotTopBoundEnd = hotspotOffsetTop + hotspotHeight;
                hotspotBottomBoundStart = rv.getMeasuredHeight() - hotspotHeight - hotspotOffsetBottom;
                hotspotBottomBoundEnd = rv.getMeasuredHeight() - hotspotOffsetBottom;
            }
        }

        if (dragSelectActive && (adapterIsEmpty || e.getActionMasked() == MotionEvent.ACTION_UP
                || e.getActionMasked() == MotionEvent.ACTION_CANCEL)) {
            onDragSelectionStop();
        }
        return result;
    }

    @Override
    public void onTouchEvent(RecyclerView rv, MotionEvent e) {
        if (!dragSelectActive) return;
        View v = rv.findChildViewUnder(e.getX(), e.getY());
        int itemPosition;
        if (v != null) {
            itemPosition = rv.getChildAdapterPosition(v);
        } else {
            itemPosition = RecyclerView.NO_POSITION;
        }
        float y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP: {
                onDragSelectionStop();
                return;
            }
            case MotionEvent.ACTION_MOVE: {
                if (hotspotHeight > -1) {
                    if (y >= hotspotTopBoundStart && y <= hotspotTopBoundEnd) {
                        inTopHotspot = true;
                        inBottomHotspot = false;
                        autoScrollVelocity = (int) (hotspotTopBoundEnd - y) / 2;
                        scheduleAutoScroll();
                    } else if (y >= hotspotBottomBoundStart && y <= hotspotBottomBoundEnd) {
                        inTopHotspot = false;
                        inBottomHotspot = true;
                        autoScrollVelocity = (int) (y - hotspotBottomBoundStart) / 2;
                        scheduleAutoScroll();
                    } else if (inTopHotspot || inBottomHotspot) {
                        cancelAutoScroll();
                    }
                }

                if (itemPosition >= 0 && itemPosition < delegate.getItemCount() && delegate.isIndexSelectable(itemPosition)) {
                    if (lastDraggedIndex == itemPosition) {
                        return;
                    }
                    lastDraggedIndex = itemPosition;
                    delegate.setSelected(v, lastDraggedIndex, !delegate.isSelected(lastDraggedIndex));
                    return;
                }
                break;
            }
        }
    }

    @Override
    public void onRequestDisallowInterceptTouchEvent(boolean disallowIntercept) {

    }

    public boolean setIsActive(View view, boolean active, int selection, boolean select) {
        if (active && dragSelectActive) {
            return false;
        }

        if (!active) {
            onDragSelectionStop();
            return false;
        }
        if (selection < 0 || selection >= delegate.getItemCount() || !delegate.isIndexSelectable(selection)) {
            return false;
        }
        dragSelectActive = true;
        lastDraggedIndex = selection;
        delegate.onStartStopSelection(true);
        delegate.setSelected(view, selection, select);
        return true;
    }

    private void onDragSelectionStop() {
        if (!dragSelectActive) return;
        dragSelectActive = false;
        cancelAutoScroll();
        recyclerView = null;
        lastDraggedIndex = -1;
        delegate.onStartStopSelection(false);
    }
}
