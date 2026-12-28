"""Exercise the Android callbacks on a deterministic host clock."""
from test_hg4_visuals import JAVA, run_fixture

UI = JAVA / "org/telegram/ui"


def test_invite_updates_only_at_visible_seconds(tmp_path):
    source = (UI / "Components/InviteLinkBottomSheet.java").read_text()
    timer = source[source.index("private class TimerPrivacyCell"):source.index("private class EmptyHintRow")]
    run_fixture(tmp_path, """
import java.util.Locale;
class Fixture {
    static long now, timeDif = 10;
    static class Context {}
    static class R {static class string {static int LinkExpiresIn, LinkIsExpired, LinkExpiresInTime;}}
    static class LocaleController {
        static String getString(int key) {return "expired";}
        static String formatString(String key, int res, String value) {return value;}
        static String formatDateAudio(int date, boolean b) {return "date";}
    }
    static class TextInfoPrivacyCell {
        Runnable pending;
        long delay;
        String text;
        boolean attached;
        TextInfoPrivacyCell(Context context) {}
        void setText(String s) {text=s;}
        boolean isAttachedToWindow() {return attached;}
        protected void onAttachedToWindow() {attached=true;}
        protected void onDetachedFromWindow() {attached=false;}
        void removeCallbacks(Runnable r) {if (pending==r) pending=null;}
        void postDelayed(Runnable r, long delay) {
            assert attached && pending==null && delay>0 && delay<=1000;
            pending=r;this.delay=delay;
        }
        void advance() {
            Runnable r=pending;
            pending=null;
            now+=delay;
            r.run();
        }
    }
    TIMER
    public static void main(String[] args) {
        TimerPrivacyCell cell=new Fixture().new TimerPrivacyCell(new Context());
        now=250;
        cell.setExpiration(13);
        assert cell.pending==null && cell.text.equals("00:00:03");
        cell.onAttachedToWindow();
        assert cell.delay==750;
        cell.advance();
        assert cell.text.equals("00:00:02") && cell.delay==1000;
        cell.onDetachedFromWindow();
        assert cell.pending==null;
        now+=900;
        cell.onAttachedToWindow();
        assert cell.delay==100;
        cell.advance();
        cell.advance();
        assert cell.text.equals("expired") && cell.pending==null;
        cell.setExpiration(600);
        cell.clearExpiration();
        assert cell.pending==null;
        cell.setExpiration(100000);
        assert cell.pending==null && cell.text.equals("date");
    }
}
""".replace("TIMER", timer.replace("System.currentTimeMillis()", "now")))


def test_gallery_drag_stops_on_cancel_and_skips_footer(tmp_path):
    source = (UI / "Components/RecyclerViewItemRangeSelector.java").read_text()
    selector = source[source.index("public class RecyclerViewItemRangeSelector"):].replace("public class", "static class", 1)
    run_fixture(tmp_path, """
class Fixture {
    static class AndroidUtilities {
        static int dp(int d) {return d;}
        static float screenRefreshTime=1000f/60;
    }
    static class View {}
    record MotionEvent(int getActionMasked, float getY) {
        static final int ACTION_MOVE=2, ACTION_UP=1, ACTION_CANCEL=3;
        float getX(){return 0;}
    }
    static class RecyclerView {
        interface OnItemTouchListener {
            boolean onInterceptTouchEvent(RecyclerView v,MotionEvent e);
            void onTouchEvent(RecyclerView v,MotionEvent e);
            void onRequestDisallowInterceptTouchEvent(boolean disallow);
        }
        static final int NO_POSITION=-1;
        Runnable pending;
        boolean attached=true, canScroll=true;
        int pos=2, distance;
        boolean isAttachedToWindow(){return attached;}
        void removeCallbacks(Runnable r){if (pending==r) pending=null;}
        void postOnAnimation(Runnable r){assert pending==null;pending=r;}
        void frame(){Runnable r=pending;pending=null;r.run();}
        boolean canScrollVertically(int direction){return canScroll;}
        void scrollBy(int x,int y){distance+=y;}
        int getMeasuredHeight(){return 600;}
        RecyclerView getAdapter(){return this;}
        int getItemCount(){return 5;}
        int getChildAdapterPosition(View v){return pos;}
        View findChildViewUnder(float x,float y){return new View();}
    }
    SELECTOR
    static class Delegate implements RecyclerViewItemRangeSelector.RecyclerViewItemRangeSelectorDelegate {
        int calls, ends;
        public int getItemCount(){return 5;}
        public boolean isSelected(int i){assert i<4;return false;}
        public void setSelected(View v,int i,boolean selected){assert i==2;calls++;}
        public boolean isIndexSelectable(int i){return i<4;}
        public void onStartStopSelection(boolean start){if (!start) ends++;}
    }
    public static void main(String[] args) {
        var grid=new RecyclerView();
        var delegate=new Delegate();
        var selector=new RecyclerViewItemRangeSelector(delegate);
        var bottom=new MotionEvent(MotionEvent.ACTION_MOVE,580);
        var cancel=new MotionEvent(MotionEvent.ACTION_CANCEL,0);
        assert selector.setIsActive(new View(),true,2,true);
        assert selector.onInterceptTouchEvent(grid,bottom);
        grid.pos=4;
        for(int i=0;i<20;i++) selector.onTouchEvent(grid,bottom);
        grid.frame();
        assert grid.distance==30;
        AndroidUtilities.screenRefreshTime=1000f/120;
        grid.frame();grid.frame();
        assert grid.distance==60;
        grid.canScroll=false;
        grid.frame();
        assert grid.pending==null;
        grid.canScroll=true;
        selector.onTouchEvent(grid,bottom);
        selector.onTouchEvent(grid,cancel);
        assert grid.pending==null && delegate.calls==1 && delegate.ends==1;
        assert selector.setIsActive(new View(),true,2,true);
        selector.onInterceptTouchEvent(grid,bottom);
        selector.onTouchEvent(grid,bottom);
        grid.attached=false;
        grid.frame();
        assert grid.pending==null && delegate.ends==2;
    }
}
""".replace("SELECTOR", selector))


def test_selection_reaches_edge_without_scrolling_backwards(tmp_path):
    source = (UI / "Cells/TextSelectionHelper.java").read_text()
    scroll = source[source.index("private void stopSelectionScroll()"):source.index("final Runnable startSelectionRunnable")]
    run_fixture(tmp_path, """
class Fixture {
    static class AndroidUtilities {static float screenRefreshTime=1000f/120;}
    static class View {
        Runnable pending;
        int bottom=810, distance;
        boolean attached=true;
        boolean isAttachedToWindow(){return attached;}
        int getMeasuredHeight(){return 800;}
        int getBottom(){return bottom;}
        int getTop(){return 0;}
        void removeCallbacks(Runnable r){if(pending==r) pending=null;}
        void postOnAnimation(Runnable r){assert pending==null;pending=r;}
        void scrollBy(int x,int y){distance+=y;bottom-=y;}
        int getScrollY(){return 0;}
        void setScrollY(int y){}
        void frame(){Runnable r=pending;pending=null;r.run();}
    }
    int getLineHeight(){return 32;}
    int getParentBottomPadding(){return 0;}
    int getParentTopPadding(){return 0;}
    int dp(int d){return d;}
    View parentView=new View(), selectedView=parentView, parentRecyclerView=parentView, parentNestedScrollView;
    boolean multiselect, allowScrollPrentRelative, scrolling=true, scrollDown=true;
    SCROLL
    public static void main(String[] args) {
        Fixture f=new Fixture();
        View parent=f.parentView;
        f.scrollRunnable.run();
        assert parent.distance==8;
        parent.frame();
        parent.frame();
        assert parent.distance==10 && !f.scrolling && parent.pending==null;
        f.scrolling=true;parent.bottom=795;
        f.scrollRunnable.run();
        assert parent.distance==10 && !f.scrolling;
        f.scrolling=true;parent.bottom=890;
        f.scrollRunnable.run();
        f.stopSelectionScroll();
        assert parent.pending==null;
        f.scrolling=true;parent.attached=false;
        f.scrollRunnable.run();
        assert !f.scrolling && parent.pending==null;
    }
}
""".replace("SCROLL", scroll))
