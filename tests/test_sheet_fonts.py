"""Framework labels in plugin sheets, using the client's actual font pass."""
from test_hg4_websupport import JAVA, run_java


def test_plugin_card_font_padding(tmp_path):
    settings = JAVA / "app/heartgram/settings"
    lib = (settings / "FontLibrary.java").read_text(encoding="utf-8")
    sheet = lib[lib.index("    public static void styleSheet("):lib.index("    public static Typeface face(")]
    run_java(tmp_path, [settings / "SettingsTextRhythm.java"], {
        "android.os.Build": "public class Build { public static class VERSION { public static int SDK_INT=31; } }",
        "android.view.Gravity": "public class Gravity { public static final int CENTER_VERTICAL=16, VERTICAL_GRAVITY_MASK=112; }",
        "android.view.View": """public class View {
            public ViewGroup.LayoutParams lp = new ViewGroup.LayoutParams();
            public ViewGroup.LayoutParams getLayoutParams(){return lp;}
        }""",
        "android.view.ViewGroup": """public class ViewGroup extends View {
            public static class LayoutParams { public static final int WRAP_CONTENT=-2; public int height=-2; }
            final View[] children;
            public ViewGroup(View... views){children=views;}
            public int getChildCount(){return children.length;}
            public View getChildAt(int i){return children[i];}
        }""",
        "android.graphics.Typeface": """public record Typeface(String family, int weight, boolean italic) {
            public static final int NORMAL=0,BOLD=1,ITALIC=2;
            public static final Typeface DEFAULT=defaultFromStyle(0), SANS_SERIF=DEFAULT;
            public int getStyle(){return (weight>=700?BOLD:0)|(italic?ITALIC:0);}
            public boolean isItalic(){return italic;}
            public int getWeight(){return weight;}
            public static Typeface defaultFromStyle(int s){return create("sans-serif",s);}
            public static Typeface create(String name,int s){return new Typeface(name,(s&BOLD)!=0?700:400,(s&ITALIC)!=0);}
            public static Typeface create(Typeface t,int s){return create(t.family,s);}
            public static Typeface create(Typeface t,int w,boolean i){return new Typeface(t.family,w,i);}
        }""",
        "android.graphics.Paint": """public class Paint {
            public static class FontMetricsInt { public int ascent=-16,descent=4,top=-28,bottom=11; }
            public FontMetricsInt fm=new FontMetricsInt();
            public Paint(){} public Paint(Paint other){}
            public void setTypeface(Typeface t){}
            public FontMetricsInt getFontMetricsInt(){return fm;}
        }""",
        "android.text.method.PasswordTransformationMethod": "public class PasswordTransformationMethod {}",
        "android.widget.EditText": "public class EditText extends TextView {}",
        "android.widget.TextView": """import android.graphics.*;
        public class TextView extends android.view.View {
            public Typeface face; public Object transform; public Paint paint=new Paint();
            public int min,lines=-1; public boolean clickable,padded=true;
            public void setTypeface(Typeface t){face=t;}
            public Typeface getTypeface(){return face;}
            public Object getTransformationMethod(){return transform;}
            public boolean getIncludeFontPadding(){return padded;}
            public void setIncludeFontPadding(boolean p){padded=p;}
            public int getGravity(){return clickable?17:48;}
            public boolean isClickable(){return clickable;}
            public Paint getPaint(){return paint;}
            public int getMaxLines(){return lines;}
            public int getMinimumHeight(){return min;}
            public void setMinimumHeight(int m){min=m;}
            public void setPadding(int l,int t,int r,int b){throw new AssertionError();}
            public int getPaddingTop(){return 4;} public int getPaddingBottom(){return 6;}
            public int getPaddingLeft(){return 0;} public int getPaddingRight(){return 0;}
        }""",
    }, """
    import android.os.Build;
    import android.graphics.Typeface;
    import android.widget.*;
    import android.view.ViewGroup;
    public class FontLibrary {
        static class AndroidUtilities { static int dp(int d){return d*2;} }
        static Typeface active;
        static java.util.Map<Integer,Typeface> legacyFaces=new java.util.HashMap<>();
        static Typeface face(int w,boolean italic){return active==null?null:Typeface.create(active,w,italic);}
        """ + sheet + """
        static void check(boolean ok){if(!ok)throw new AssertionError();}
        public static void main(String[] args) {
            TextView label=new TextView();
            styleSheet(label);
            check(label.padded && label.face==null);
            active=Typeface.create("chosen",0);
            TextView title=new TextView(), button=new TextView(), normal=new TextView(), fixed=new TextView();
            title.face=face(500,false); button.clickable=true; fixed.lp.height=80;
            normal.paint.fm.top=-22; normal.paint.fm.bottom=8; // Exactly 1.5 times the natural height.
            TextView icon=new TextView(), pass=new TextView(), edit=new EditText(), keep=new TextView();
            icon.face=Typeface.create("icons",0);pass.transform=new android.text.method.PasswordTransformationMethod();
            keep.clickable=true; keep.min=130; keep.lines=1;
            ViewGroup root=new ViewGroup(title,new ViewGroup(label,button,normal,fixed),icon,pass,edit,keep);
            for(int i=0;i<2;i++){
                styleSheet(root);
                check(label.face.equals(active) && !label.padded && label.min==0);
                check(title.face.equals(face(500,false)) && !title.padded);
                check(!button.padded && button.min==96 && keep.min==130);
                check(normal.padded && fixed.padded && icon.padded && icon.face.family().equals("icons"));
                check(edit.face==null && pass.face==null && edit.padded && pass.padded);
            }
            Build.VERSION.SDK_INT=24;
            title.padded=true;legacyFaces.put(1000,title.face);
            styleSheet(root);
            check(!title.padded && icon.padded && button.min==96);
        }
    }
    """, "app.heartgram.settings.FontLibrary")
