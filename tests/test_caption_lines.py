from test_hg4_websupport import JAVA, run_java


def test_multiline_media_caption(tmp_path):
    source = JAVA / "org/telegram/ui/Components/CaptionLineHeight.java"
    run_java(tmp_path, [source], {
        "android.graphics.Paint": """public class Paint {
            public float getTextSize(){return 50;}
            public static class FontMetricsInt {
                public int top=-75, ascent=-51, descent=15, bottom=25;
            }
        }""",
        "android.text.style.LineHeightSpan": """public interface LineHeightSpan {
            void chooseHeight(CharSequence t,int a,int b,int y,int v,android.graphics.Paint.FontMetricsInt fm);
        }""",
        "android.text.TextUtils": """public class TextUtils {
            public static int indexOf(CharSequence s,char c){return s.toString().indexOf(c);}
        }""",
        "android.text.Spanned": """public interface Spanned extends CharSequence {
            int SPAN_EXCLUSIVE_EXCLUSIVE=33;
            int nextSpanTransition(int start,int limit,Class<?> type);
            <T> T[] getSpans(int start,int end,Class<T> type);
        }""",
        "org.telegram.ui.Components.AnimatedEmojiSpan":
            "public class AnimatedEmojiSpan { protected int measuredSize=80; }",
        "android.text.SpannableString": """import org.telegram.ui.Components.*;
        public class SpannableString implements Spanned {
            final String value;
            public CaptionLineHeight height;
            public SpannableString(CharSequence s){value=s.toString();}
            public int length(){return value.length();}
            public String toString(){return value;}
            public char charAt(int i){return value.charAt(i);}
            public CharSequence subSequence(int i,int j){return value.substring(i,j);}
            public void setSpan(Object span,int i,int j,int flags){height=(CaptionLineHeight)span;}
            public int nextSpanTransition(int start,int limit,Class<?> type){
                if(type==AnimatedEmojiSpan.class) {
                    for(int i=0;i<length();i++) if(charAt(i)=='#') {
                        if(i>start) return Math.min(i,limit);
                        if(i==start) return Math.min(i+1,limit);
                    }
                }
                return limit;
            }
            public <T> T[] getSpans(int i,int j,Class<T> type){
                return (T[])new AnimatedEmojiSpan[]{new AnimatedEmojiSpan()};
            }
        }""",
    }, r"""import android.text.SpannableString;
    import android.graphics.Paint;
    public class CaptionTest {
        static void check(boolean ok){if(!ok) throw new AssertionError();}
        public static void main(String[] args) {
            var paint=new Paint();
            var input=new SpannableString("# Год\n\n# Ритм\nСерия · 281 день\n夏");
            var layout=(SpannableString)CaptionLineHeight.apply(input,paint);
            check(input.height==null && layout.toString().equals(input.toString()));
            int pos=0;
            int[] heights={80,24,80,60,66};
            for(int expected:heights) {
                var fm=new Paint.FontMetricsInt();
                int end=input.toString().indexOf('\n',pos)+1;
                if(end==0) end=input.length();
                layout.height.chooseHeight(layout,pos,end,0,0,fm);
                check(fm.descent-fm.ascent==expected);
                if(expected==80) check((fm.descent+fm.ascent)/2==-18);
                pos=end;
            }
            for(String s:new String[]{"# Ритм","Без эмодзи\nСтрока"}) {
                var original=new SpannableString(s);
                check(CaptionLineHeight.apply(original,paint)==original);
            }
        }
    }""", "org.telegram.ui.Components.CaptionTest")


def test_quote_cursor_and_filtered_marker(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/QuoteSpan.java").read_text("utf8")
    method = source[source.index("public static int putQuoteToEditable("):source.index("public static ArrayList<Block> updateQuoteBlocks(")]
    run_java(tmp_path, [], {}, """
    public class QuoteSpan {
        int start, end;
        QuoteSpan(boolean edit,boolean collapse,QuoteStyleSpan style){}
        static class QuoteStyleSpan {QuoteSpan span;}
        static class Spanned {static final int SPAN_EXCLUSIVE_EXCLUSIVE=33;}
        static class Utilities {static int clamp(int x,int max,int min){return Math.min(max,Math.max(x,min));}}
        static class Editable {
            StringBuilder s;
            int limit;
            Editable(String value,int limit){s=new StringBuilder(value);this.limit=limit;}
            int length(){return s.length();}
            char charAt(int pos){return s.charAt(pos);}
            void insert(int pos,String text){if(length()<limit)s.insert(pos,text);}
            void delete(int a,int b){s.delete(a,b);}
            void setSpan(Object span,int a,int b,int flags){
                if(a<0 || b>length() || b<=a)throw new AssertionError();
            }
        }
    """ + method + r"""
        static void check(String original,int limit,int start,int end,String expected,int cursor){
            var value=new Editable(original,limit);
            int next=putQuoteToEditable(value,start,end,false);
            if(!value.s.toString().equals(expected) || next!=cursor || next>value.length())throw new AssertionError();
        }
        public static void main(String[] args){
            check("x".repeat(1431),1431,0,1431,"x".repeat(1431),1431);
            check("abc\nx",5,0,3,"abc\nx",4);
            check("abc",3,1,3,"abc",-1);
            check("abc",8,1,3,"a\nbc\n",5);
        }
    }""", "sample.QuoteSpan")
