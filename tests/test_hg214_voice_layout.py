"""Measure the shipped editor flow in narrow layouts without Android or user screenshots."""
from test_hg4_player import PLAYER, run_java


def test_native_editor_uses_icon_short_action_and_vertical_marks():
    editor = (PLAYER / "VoiceBookmarkEditor.java").read_text()
    assert "new BottomSheet.Builder(context, true, resources)" in editor
    assert "R.drawable.ic_media_play" in editor and "R.drawable.ic_media_pause" in editor
    assert "HorizontalScrollView" not in editor
    assert "HgVoiceEditorNow" in editor and "setContentDescription(label(R.string.HgVoiceEditorAtPlayback))" in editor
    assert "wave.preferredHeight()" in editor
    assert "chips.addView(chip, fullWidth())" in editor
    assert "name.setMinHeight" in editor and "content.addView(name, fullWidth())" in editor


def test_wrapping_measurements_narrow_large_font_and_rtl(tmp_path):
    renderer = (PLAYER / "VoiceControlFlow.java").read_text().split("final class ", 1)[1]
    run_java(tmp_path, {"FlowTest.java": """
import java.util.ArrayList;
class FlowTest {
    static class Context {}
    static class AndroidUtilities { static int dp(float d){return Math.round(d);} }
    static class View {
        static final int GONE=8, LAYOUT_DIRECTION_RTL=1;
        int w,h,l,t,r,b,vis,dir,desired;
        View(int desire){desired=desire;}
        void measure(int ws,int hs){w=Math.min(desired,ws);h=desired>ws?64:44;}
        int getVisibility(){return vis;}
        int getMeasuredWidth(){return w;}
        int getMeasuredHeight(){return h;}
        void layout(int l,int t,int r,int b){this.l=l;this.t=t;this.r=r;this.b=b;}
        int getLayoutDirection(){return dir;}
    }
    static class ViewGroup extends View {
        ViewGroup(Context c){super(0);}
        ArrayList<View> children=new ArrayList<>();
        void addView(View v){children.add(v);}
        int getChildCount(){return children.size();}
        View getChildAt(int i){return children.get(i);}
        int getPaddingTop(){return 0;}
        int getPaddingBottom(){return 0;}
        int getPaddingLeft(){return 0;}
        int getPaddingRight(){return 0;}
        static class MeasureSpec {
            static final int AT_MOST=1,UNSPECIFIED=0;
            static int makeMeasureSpec(int size,int type){return size;}
            static int getSize(int spec){return spec;}
        }
        static class LayoutParams {
            static final int WRAP_CONTENT=-2;
            LayoutParams(int w,int h){}
        }
        void setMeasuredDimension(int w,int h){this.w=w;this.h=h;}
        int resolveSize(int size,int spec){return size;}
        protected void onMeasure(int w,int h){}
        protected void onLayout(boolean changed,int l,int t,int r,int b){}
        protected LayoutParams generateDefaultLayoutParams(){return null;}
    }
    static final class RENDERER
    public static void main(String[] args) {
        for (int width: new int[]{252, 278, 352}) {
            for (int direction: new int[]{0, 1}) {
                VoiceControlFlow flow = new VoiceControlFlow(new Context());
                flow.dir = direction;
                View first=new View(104), second=new View(130), longLabel=new View(380), last=new View(81);
                View[] controls = {first,second,longLabel,last};
                for (View v:controls) flow.addView(v);
                flow.onMeasure(width,0);
                assert flow.h==44+4+64+4+44;
                flow.onLayout(true,0,0,width,flow.h);
                for (View v:controls) assert v.l>=0 && v.r<=width && v.t>=0 && v.b<=flow.h;
                assert first.t==second.t && second.b<longLabel.t && longLabel.b<last.t;
                assert longLabel.r-longLabel.l==width && longLabel.b-longLabel.t==64;
                assert direction==0 ? first.l==0 && first.r<second.l : first.r==width && second.r<first.l;
            }
        }
    }
}
""".replace("RENDERER", renderer)}, "FlowTest")


def test_timeline_reserves_headroom_for_scaled_labels(tmp_path):
    renderer = (PLAYER / "VoiceMarkTimeline.java").read_text()
    height_rule = renderer.split("    static int heightForLabels(", 1)[1].split("\n    }", 1)[0]
    run_java(tmp_path, {"HeightTest.java": """
class HeightTest {
    static int dp(float d){return Math.round(d);}
    static int heightForLabels(HEIGHT_RULE
    }
    public static void main(String[] args) {
        assert heightForLabels(-12) == 60;
        for (float top : new float[]{-12, -16, -24, -31.5f}) {
            float baseline = heightForLabels(top) / 2f - 14;
            assert baseline + top >= 3 : "tall chapter name clips";
        }
    }
}
""".replace("HEIGHT_RULE", height_rule)}, "HeightTest")
