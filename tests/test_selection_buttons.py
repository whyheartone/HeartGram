"""Verify chat selection geometry against the same layout params used for hit testing."""
from test_hg4_visuals import JAVA, run_fixture


def test_selection_items_share_edges_and_keep_counter_space(tmp_path):
    source = (JAVA / "org/telegram/ui/ActionBar/ActionBarMenu.java").read_text("utf-8")
    start = source.index("    private void measureSelectionButtons(")
    end = source.index("    @Override", start)
    run_fixture(tmp_path, """
class Fixture {
    static final int GONE=8;
    static class MarginLayoutParams {int leftMargin, rightMargin, width;}
    static class View {
        MarginLayoutParams params = new MarginLayoutParams();
        MarginLayoutParams getLayoutParams(){return params;}
        int visibility;
        int getVisibility(){return visibility;}
    }
    static class ActionBarMenuItem extends View {}
    static class Label extends View {int width; int finalWidth(){return width;}}
    Label selectionCounter = new Label();
    View[] children = new View[10];
    int getChildCount(){return children.length;}
    View getChildAt(int i){return children[i];}
    int getPaddingLeft(){return 0;}
    int getPaddingRight(){return 0;}
    boolean glassMode;
    double density;
    int dp(int d){return (int)Math.ceil(d*density);}
""" + source[start:end] + """
    void test() {
        children[0] = selectionCounter;
        for(int i=1;i<children.length;i++)children[i]=new ActionBarMenuItem();
        for(double scale : new double[]{1,1.5,2.625,3.5}) {
            density=scale;
            for(boolean glass : new boolean[]{true,false}) {
                glassMode=glass;
                var label=selectionCounter.params;
                label.leftMargin=dp(glass?74:56);
                label.rightMargin=dp(2);
                for(int w : new int[]{280,320,360,411,600}) {
                    for(int n : new int[]{1,4,7,3,5,8,2,6,4}) {
                        for(int i=1;i<children.length;i++)
                            children[i].visibility=i<=n?0:GONE;
                        selectionCounter.width=dp(90);
                        measureSelectionButtons(dp(w));
                        int space=dp(w)-label.leftMargin-label.rightMargin;
                        for(int i=1;i<=n;i++) {
                            var item=children[i].params;
                            assert item.width>0 && item.leftMargin==0;
                            assert item.rightMargin==(i==n && glass?-dp(5):0);
                            assert item.width==children[1].params.width;
                            space-=item.width+item.rightMargin;
                        }
                        assert space>=dp(36);
                        if(w>=360 && n==4){
                            assert space>=selectionCounter.width+dp(8);
                            int button=children[1].params.width;
                            assert button>=dp(glass?36:44) && button<=dp(glass?37:44);
                        }
                    }
                }
            }
        }
    }
    public static void main(String[] args){ new Fixture().test(); }
}
""")
