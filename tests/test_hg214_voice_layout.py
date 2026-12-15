"""Measure the shipped editor flow in narrow layouts without Android or user screenshots."""
from test_hg4_player import JAVA, PLAYER, run_java
from test_hg213_voice_editor import method


def test_native_editor_uses_icon_short_action_and_vertical_marks():
    editor = (PLAYER / "VoiceBookmarkEditor.java").read_text()
    assert "new BottomSheet.Builder(context, true, resources)" in editor
    assert "playing ? R.drawable.ic_pause : R.drawable.ic_play" in editor
    assert "R.drawable.msg_retry" in editor and "R.drawable.msg_cancel" in editor
    assert "R.drawable.msg_add" in editor and "R.drawable.msg_delete" in editor
    assert "R.drawable.msg_select" in editor
    assert "PlayPauseDrawable" not in editor and "android.R.drawable" not in editor
    assert "HorizontalScrollView" not in editor
    assert "HgVoiceEditorNow" in editor and "setContentDescription(label(R.string.HgVoiceEditorAtPlayback))" in editor
    assert "wave.preferredHeight()" in editor
    assert "chips.addView(chip, fullWidth())" in editor
    assert "name.setMinHeight" in editor and "input.addView(name, field)" in editor
    assert "setOnEditorActionListener" in editor and "EditorInfo.IME_ACTION_DONE" in editor
    assert "HgVoiceEditorForwardShort" in editor and "HgVoiceEditorBackShort" in editor
    assert "name.requestRectangleOnScreen" in editor and "chip.addView(detail, flex())" in editor
    assert "playFrom(mark)" in editor



def test_voice_action_hit_target_and_glyph_bounds_are_independent(tmp_path):
    import re

    editor = (PLAYER / "VoiceBookmarkEditor.java").read_text()
    icons = (JAVA / "tw/nekomimi/nekogram/ui/icons/IconsResources.java").read_text()
    manager = (JAVA / "app/exteraless/icons/IconPackManager.java").read_text()
    assert icons.index("IconPackManager.getInstance().getDrawable(this") < icons.index(
        "return getOriginalDrawableForDensity(id")
    resolve = method(manager, "    public Drawable getDrawable(IconsResources")
    assert resolve.index("getUserPackDrawable(") < resolve.index("getBasePackDrawable(")
    assert 'this.context = fragment.getParentActivity();' in editor

    constants = "\n".join(re.findall(r"^    private static final int \w+_DP = \d+;$", editor, re.M))
    methods = "\n".join(method(editor, sig) for sig in (
        "    private static LinearLayout.LayoutParams square(",
        "    private ImageButton icon(int drawable, String description, int color, Runnable listener)",
        "    private ImageButton icon(int drawable, String description, int color, int glyphDp,",
        "    private static int iconInset(", "    private void setGlyph("))
    run_java(tmp_path, {"IconTest.java": r"""
class IconTest {
    static final class android {
        static final class R { static final class attr { static int borderlessButtonStyle=1; } }
        static final class os { static final class Build { static final class VERSION { static int SDK_INT=28; } } }
    }
    static class ColorUtils { static int setAlphaComponent(int c,int a){return (c&0xffffff)|(a<<24);} }
    static class ColorStateList { static int valueOf(int c){return c;} }
    static class ImageView { enum ScaleType { FIT_CENTER } }
    static class Drawable {
        final String key;
        boolean mutable;
        // Oversized landscape bitmaps mimic imported user icons, not just 24dp stock vectors.
        final int nativeWidth=700, nativeHeight=350;
        Drawable(String key){this.key=key;}
        Drawable mutate(){mutable=true;return this;}
    }
    static class InsetDrawable extends Drawable {
        final Drawable target; final int inset;
        InsetDrawable(Drawable d,int p){super("inset");target=d;inset=p;}
    }
    static class Theme {
        static Drawable createSimpleSelectorCircleDrawable(int s,int b,int p){return new Drawable("circle-"+s);}
    }
    static class LinearLayout {
        record LayoutParams(int w,int h) {}
    }
    static class Context {
        boolean user, base;
        int reads;
        Drawable getDrawable(int id) {
            reads++;
            return new Drawable((user ? "user-" : base ? "base-" : "stock-")+id);
        }
    }
    static class ImageButton {
        Drawable glyph;
        InsetDrawable background;
        int l,t,r,b,tint;
        ImageView.ScaleType scale;
        String description;
        Runnable activate;
        ImageButton(Context c,Object a,int style){}
        void setImageDrawable(Drawable d){glyph=d;}
        void setImageTintList(int tint){this.tint=tint;}
        void setBackground(InsetDrawable d){background=d;}
        void setPadding(int l,int t,int r,int b){this.l=l;this.t=t;this.r=r;this.b=b;}
        void setContentDescription(String d){description=d;}
        void setTooltipText(String d){assert description.equals(d);}
        void setScaleType(ImageView.ScaleType s){scale=s;}
        void setOnClickListener(java.util.function.Consumer<ImageButton> r){activate=()->r.accept(this);}
    }
    static float density=1;
    static int dp(float d){return (int)Math.ceil(d*density);}
    final Context context=new Context();
    CONSTANTS
    METHODS
    public static void main(String[] args) {
        for(float dpi:new float[]{.75f,1f,1.3f,2.5f,4f}) {
            density=dpi;
            IconTest test=new IconTest();
            var hit=square();
            assert hit.w()==dp(48) && hit.h()==dp(48);
            // Transport, close, add, remove, confirm, row, pause and loading.
            int[] sizes={24,22,22,22,24,20,24,24};
            int[] tint={0xffeeeeee,0xff444444,0xffaaeeee,0xffff8888};
            for(int state=0;state<3;state++){
                test.context.user=state==0;
                test.context.base=state!=2;
                String source=state==0 ? "user-" : state==1 ? "base-" : "stock-";
                for(int i=0;i<sizes.length;i++) {
                    int[] called={0};
                    int c=tint[i%tint.length];
                    int id=i+1;
                    ImageButton v=test.icon(id,"action "+id,c,sizes[i],0xff333333,0xff444444,()->called[0]++);
                    assert v.scale==ImageView.ScaleType.FIT_CENTER;
                    assert v.glyph.key.equals(source+id) && v.glyph.mutable;
                    assert v.tint==c && v.description.equals("action "+id);
                    assert v.background.inset==(dp(48)-dp(36))/2;
                    assert hit.w()-v.l-v.r==dp(sizes[i]) && hit.h()-v.t-v.b==dp(sizes[i]);
                    assert Math.abs(v.l-v.r)<=1 && Math.abs(v.t-v.b)<=1;
                    v.activate.run(); assert called[0]==1;
                    test.setGlyph(v, 99);
                    assert v.glyph.key.equals(source+99) && v.tint==c && v.scale==ImageView.ScaleType.FIT_CENTER;
                }
            }
            assert test.context.reads==48;
        }
    }
}
""".replace("CONSTANTS", constants).replace("METHODS", methods)}, "IconTest")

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
        void measure(int ws,int hs){w=ws<0?-ws:Math.min(desired,ws);h=desired>w?64:44;}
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
            static final int AT_MOST=1,UNSPECIFIED=0,EXACTLY=2;
            static int makeMeasureSpec(int size,int type){return type==EXACTLY?-size:size;}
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
        for (int width: new int[]{252, 278, 288, 352}) {
            for (int direction: new int[]{0, 1}) {
                VoiceControlFlow standard = new VoiceControlFlow(new Context());
                standard.dir = direction;
                for (int size : new int[]{65,72,48}) standard.addView(new View(size));
                standard.onMeasure(width,0);
                standard.onLayout(true,0,0,width,standard.h);
                int cell = (width-8)/3;
                for(View v:standard.children) assert v.w==cell && v.t==0 && v.r<=width;
                assert standard.h==44;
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
        assert heightForLabels(-12, 3) == 74;
        for (float top : new float[]{-12, -16, -24, -31.5f}) {
            float bottom = -top * .3f;
            float baseline = heightForLabels(top, bottom) / 2f - 16 - bottom;
            assert baseline + top >= 4 : "tall chapter name clips";
            assert baseline + bottom <= heightForLabels(top, bottom) / 2f - 16;
        }
    }
}
""".replace("HEIGHT_RULE", height_rule)}, "HeightTest")
