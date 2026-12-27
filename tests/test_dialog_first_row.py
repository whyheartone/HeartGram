"""Run the actual dialog list scroll and settle methods against measured tile edges."""
from test_hg4_visuals import JAVA, run_fixture


def test_return_to_first_row_respects_gutters_without_a_second_pull(tmp_path):
    source = (JAVA / "org/telegram/ui/DialogsActivity.java").read_text("utf8")

    def method(name):
        start = source.index(name)
        opening = source.index("{", start)
        level = 1
        for index in range(opening+1, len(source)):
            level += int(source[index] == "{") - int(source[index] == "}")
            if not level:
                return source[start:index+1]
        raise AssertionError(name)

    dispatch = method("public int scrollVerticallyBy(")
    assert dispatch.index("return scrollBackToFirst(") < dispatch.index("measuredDy *= 0.3f")
    idle = method("private boolean checkAutoscrollToStories(")
    assert idle.index("return finishReturnToTop(") < idle.index("scrollY = (int) -scrollYOffset")
    run_fixture(tmp_path, """
class Fixture {
    static final int DIALOGS_TYPE_DEFAULT=0, ARCHIVE_ITEM_STATE_HIDDEN=1, ARCHIVE_ITEM_STATE_SHOWED=2;
    static class RecyclerView {
        static class Recycler {}
        static class State {}
        static final int SCROLL_STATE_IDLE=0;
        int state, padding;
        boolean fastScrollAnimationRunning;
        int getScrollState(){ return state; }
        int getPaddingTop(){ return padding; }
    }
    static class CubicBezierInterpolator { static final int EASE_OUT=1; }
    static class View {
        int edge, decoration, height;
        int getTop(){ return edge+decoration; }
        int getMeasuredHeight(){ return height; }
    }
    static class Layout {
        View first=new View();
        boolean attached=true, pending;
        int anchor;
        View findViewByPosition(int p){ return attached && p==anchor ? first : null; }
        int getDecoratedTop(View row){ return row.getTop()-row.decoration; }
        boolean hasPendingScrollPosition(){return pending;}
        int scrollVerticallyBy(int dy, RecyclerView.Recycler r, RecyclerView.State s){
            first.edge -= dy;
            attached=true;
            return dy;
        }
    }
    static class ActionBar {boolean isActionModeShowed(){return true;}}
    ActionBar actionBar;
    boolean hidden, fixScrollYAfterArchiveOpened;
    boolean hasHiddenArchive(){return hidden;}
    int offset, scale;
    int dp(int d){return d*scale;}
    int getMaxScrollYOffset(){return offset;}
    class Manager extends Layout {
        int firstPosition(){return anchor;}
        SCROLL_METHOD
    }
    class ViewPage {
        Manager layoutManager = new Manager();
        RecyclerView listView = new RecyclerView();
        ViewPage scroller = this;
        boolean movingTowardsTop=true;
        int dialogsType, archivePullViewState, snaps;
        void smoothScrollBy(int dy, int duration, int curve){
            assert dy<0 && duration<=200;
            snaps++;
            layoutManager.scrollBackToFirst(dy,null,null);
        }
    }
    ViewPage viewPage = new ViewPage();
    SETTLE_METHOD
    void check(int density, int header, boolean archive, int gutter, int rowHeight){
        scale=density;
        offset=header;
        hidden=archive;
        ViewPage p=viewPage;
        p.listView.padding=dp(114)+header;
        p.archivePullViewState=hidden?ARCHIVE_ITEM_STATE_HIDDEN:0;
        Manager layout=p.layoutManager;
        layout.anchor=hidden?1:0;
        View first=layout.first;
        first.height=dp(rowHeight);
        first.decoration=dp(gutter);
        int target=dp(114);
        first.edge=target-dp(18);
        assert layout.scrollBackToFirst(-dp(55),null,null)==-dp(18);
        assert first.getTop()==target+dp(gutter);
        assert layout.scrollBackToFirst(-dp(1),null,null)==0;
        assert !finishReturnToTop(p);
        // Fling brings the archive or the first regular chat into the layout mid-frame.
        layout.attached=false;
        first.edge=target-dp(157);
        assert layout.scrollBackToFirst(-dp(237),null,null)==-dp(157);
        assert first.edge==target;
        first.edge=target-dp(16);
        p.listView.state=2;
        assert !finishReturnToTop(p);
        p.listView.state=0;
        p.movingTowardsTop=false;
        assert !finishReturnToTop(p);
        p.movingTowardsTop=true;
        assert finishReturnToTop(p) && first.edge==target && p.snaps==1;
        assert !finishReturnToTop(p);
        first.edge=target-dp(36);
        assert !finishReturnToTop(p) && p.snaps==1;
        first.edge=target-dp(12);
        p.archivePullViewState=ARCHIVE_ITEM_STATE_SHOWED;
        assert !finishReturnToTop(p);
    }
    public static void main(String[] args) {
        for(int density : new int[]{1,2,3,4}) for(int header : new int[]{0,48,88,136})
        for(boolean hidden : new boolean[]{true,false}) for(int gutter : new int[]{0,10,13})
        for(int height : new int[]{70,76,91,112}) {
            new Fixture().check(density, density*header, hidden, gutter, height);
        }
    }
}
""".replace("SCROLL_METHOD", method("private int scrollBackToFirst("))
       .replace("SETTLE_METHOD", method("private boolean finishReturnToTop(")))
