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


def test_live_label_metrics_and_contact_dates(tmp_path):
    ui = JAVA / "org/telegram/ui"
    simple = (ui / "ActionBar/SimpleTextView.java").read_text("utf8")
    metrics = simple[simple.index("    private int drawableTop("):simple.index("    private boolean recreateLayoutMaybe(")]
    info = (ui / "Cells/UserInfoCell.java").read_text("utf8")
    date = info[info.index("    public static String displayDate("):info.index("    public UserInfoCell(")]
    animated = (ui / "Components/AnimatedTextView.java").read_text("utf8")
    resize = animated[animated.index("        public void setTextSize(float textSizePx)"):
                      animated.index("        public float getTextSize()")]
    run_java(tmp_path, [], {}, """
    import java.util.Calendar;
    class LiveMetrics {
        static class Gravity { static int CENTER_VERTICAL=16, VERTICAL_GRAVITY_MASK=112; }
        static class LocaleController { static String formatYearMont(long t,boolean b){return "formatted";} }
        static class Icon { int getIntrinsicWidth(){return 17;} }
        int gravity=16,textHeight=18,minusWidth=4,drawablePadding=3;
        boolean leftDrawableOutside=true,rightDrawableOutside=true;
        Icon leftDrawable=new Icon(),rightDrawable=new Icon(),rightDrawable2=new Icon();
        int getPaddingTop(){return 15;} int getPaddingBottom(){return 3;}
        int getPaddingLeft(){return 10;} int getPaddingRight(){return 6;}
        int getMeasuredHeight(){return 60;}
        static class Paint {
            float size=12; float getTextSize(){return size;} void setTextSize(float v){size=v;}
        }
        Paint textPaint=new Paint();
        int rebuilds;
        void rebuildMetricLayouts(){rebuilds++;}
    """ + metrics + date + resize + """
        public static void main(String[] args) {
            var v=new LiveMetrics();
            if(v.drawableTop(20,0)!=26 || v.drawableTop(10,2)!=33) throw new AssertionError("center");
            v.gravity=0;
            if(v.drawableTop(12,0)!=18) throw new AssertionError("top");
            if(v.layoutWidth(130)!=50 || v.layoutWidth(15)!=0) throw new AssertionError("outside");
            v.leftDrawableOutside=false;
            if(v.layoutWidth(130)!=70) throw new AssertionError("inside");
            v.setTextSize(12); v.setTextSize(12.25f); v.setTextSize(12.25f);
            if(v.rebuilds!=1) throw new AssertionError("fractional resize");
            for(String raw:new String[]{"0.2025","13.2026","xx.2025","11.","2.99999999999"})
                if(!raw.equals(displayDate(raw))) throw new AssertionError(raw);
            if(!"formatted".equals(displayDate("01.2025"))) throw new AssertionError("valid date");
        }
    }
    """, "LiveMetrics")


def test_emoji_label_ownership_and_folder_changes(tmp_path):
    ui = JAVA / "org/telegram/ui/Components"
    source = (ui / "Text.java").read_text("utf8")
    life = source[source.index("    private View.OnAttachStateChangeListener emojiListener;"):
                  source.index("    public void setText(CharSequence text)")]
    tags = (ui / "DialogCellTags.java").read_text("utf8")
    match = tags[tags.index("        private String name;"):tags.index("        public static Tag asMore(")]
    reconcile = tags[tags.index("        boolean changed = false;"):tags.index("    public boolean isEmpty()")]
    run_java(tmp_path, [], {}, """
    import java.util.*;
    class Labels {
        @interface NonNull {}
        static class View {
            interface OnAttachStateChangeListener {
                void onViewAttachedToWindow(View v); void onViewDetachedFromWindow(View v);
            }
            boolean on=true;
            List<OnAttachStateChangeListener> listeners=new ArrayList<>();
            void addOnAttachStateChangeListener(OnAttachStateChangeListener l){listeners.add(l);}
            void removeOnAttachStateChangeListener(OnAttachStateChangeListener l){listeners.remove(l);}
            boolean isAttachedToWindow(){return on;}
        }
        static class AnimatedEmojiSpan {
            static int active;
            static Object update(int type,View v,Object prev,Object layout){
                if(!v.on)throw new AssertionError("attached off screen");
                if(prev==null)active++;
                return new Object();
            }
            static void release(View v,Object o){active--;}
        }
        static class Text {
            View parentView; boolean drawAnimatedEmojis; int animatedEmojisCacheType;
            Object layout,animatedEmojis;
    """ + life + """
        }
        static class TextUtils {static boolean equals(String a,String b){return Objects.equals(a,b);}}
        static class TLRPC {
            static class MessageEntity {int offset,length;}
            static class TL_messageEntityCustomEmoji extends MessageEntity {long document_id;}
        }
        static class MessagesController {
            static class DialogFilter {
                int id,color; String name;
                ArrayList<TLRPC.MessageEntity> entities=new ArrayList<>();
                DialogFilter(int id,String name){this.id=id;this.name=name;}
            }
        }
        static class Tag {
            int colorId,filterId;
            Text text=new Text();
    """ + match + """
            static Tag fromFilter(View parent,MessagesController.DialogFilter f) {
                Tag t=new Tag();t.name=f.name;t.filterId=f.id;t.colorId=f.color;
                t.text.supportAnimatedEmojis(parent);
                return t;
            }
        }
        View parentView=new View();
        ArrayList<Tag> tags=new ArrayList<>();
        boolean sync(MessagesController.DialogFilter... fs) {
            var filters=new ArrayList<>(List.of(fs));
    """ + reconcile + """
        public static void main(String[] args) {
            var a=new MessagesController.DialogFilter(1,"Work");
            var b=new MessagesController.DialogFilter(2,"Home");
            var list=new Labels();
            list.sync(a,b);
            var first=list.tags.get(0);
            if(!list.sync(b,a)||list.tags.get(1)!=first||list.sync(b,a))throw new AssertionError("order");
            for(int i=0;i<100;i++){
                a.name=i%2==0?"Play":"Work";
                if(!list.sync(b,a)||list.parentView.listeners.size()!=2||AnimatedEmojiSpan.active!=2)
                    throw new AssertionError("stale tag or listener");
            }
            var v=list.parentView;
            list.tags.get(1).text.supportAnimatedEmojis(v);
            v.on=false;
            for(var l:v.listeners)l.onViewDetachedFromWindow(v);
            list.tags.get(1).text.setEmojiCacheType(4);
            list.sync(a);
            if(v.listeners.size()!=1||AnimatedEmojiSpan.active!=0)throw new AssertionError("detached");
            v.on=true;v.listeners.get(0).onViewAttachedToWindow(v);
            if(AnimatedEmojiSpan.active!=1)throw new AssertionError("reattach");
            var emoji=new TLRPC.TL_messageEntityCustomEmoji();emoji.document_id=20;emoji.length=2;
            a.entities.add(emoji);
            Tag current=list.tags.get(0);current.emojiKeys=new long[]{20,2};
            if(!current.matches(a))throw new AssertionError("emoji equality");
            emoji.document_id=21;
            if(current.matches(a))throw new AssertionError("emoji replacement");
            list.sync();
            if(!v.listeners.isEmpty()||AnimatedEmojiSpan.active!=0)throw new AssertionError("release");
        }
    }
    """, "Labels")


def test_animated_labels_keep_the_last_requested_state_and_parent_width(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/AnimatedTextView.java").read_text("utf8")
    sizing = source[source.index("        private int layoutWidth()"):source.index("        private float rightPadding;")]
    measure = source[source.index("    private void onLabelAnimationEnd()"):source.index("    @Override\n    protected void onDraw(Canvas canvas)", source.index("    private void onLabelAnimationEnd()"))]
    submit = source[source.index("    private boolean first = true;"):source.index("    public void setSizeableBackground(")]
    run_java(tmp_path, [], {}, """
    class LabelView {
        int width, pad, layouts;
        static class MeasureSpec {
            static final int AT_MOST = 1;
            static int getMode(int value) {return AT_MOST;}
            static int getSize(int value) {return value;}
        }
        protected void onMeasure(int w, int h) {}
        void setMeasuredDimension(int w, int h) {width = w;}
        int getMeasuredWidth() {return width;}
        int getMeasuredHeight() {return 40;}
        int getPaddingTop() {return 0;}
        int getPaddingBottom() {return 0;}
        int getPaddingLeft() {return pad;}
        int getPaddingRight() {return pad;}
        void requestLayout() {layouts++;}
    }
    class Labels extends LabelView {
        static class TextUtils {static boolean equals(CharSequence a, CharSequence b){return java.util.Objects.equals(a,b);}}
        static class Looper {static int myLooper(){return 0;} static int getMainLooper(){return 0;}}
        static class AndroidUtilities {static void runOnUIThread(Runnable r){r.run();}}
        int maxWidth, lastMaxWidth;
        boolean wrapsWidth, adaptWidth = true, toSetMoveDown;
        CharSequence toSetText;
        class Render {
            int viewContentWidth, overrideFullWidth, drawn, previous, rebuilds;
            boolean allowCancel, down;
            Render bounds = this, animator;
            CharSequence text;
            int width() {return drawn;}
            void setBounds(int l,int t,int r,int b){drawn=r-l;}
            void rebuildMetricLayouts(){rebuilds++;}
            int getWidth(){return Math.max(previous,text == null ? 0 : text.length() * 10);}
            CharSequence getText(){return text;}
            boolean isAnimating(){return animator != null;}
            void cancel(){previous=0; animator=null; onLabelAnimationEnd();}
            void setText(CharSequence value, boolean animate, boolean moveDown){
                if (animate && TextUtils.equals(text, value)) return;
                if (isAnimating()) cancel();
                if (animate) {previous=getWidth(); animator=this;}
                text=value; down=moveDown;
            }
    """ + sizing + """
        }
        Render drawable = new Render();
        static void check(boolean ok){if(!ok) throw new AssertionError();}
    """ + measure + submit + """
        void verify() {
            setText("123456", false, false);
            onMeasure(120,40);
            check(width==60);
            drawable.setBounds(0,0,width,40);
            check(drawable.layoutWidth()==120);
            setText("123",true,true);
            setText("12",true,false);
            onMeasure(0,40);
            check(drawable.rebuilds==1 && drawable.isAnimating());
            pad=6;
            onMeasure(120,40);
            check(drawable.layoutWidth()==108 && drawable.rebuilds==2 && drawable.isAnimating());
            drawable.cancel();
            check(drawable.isAnimating() && !drawable.down && "12".equals(drawable.text));
            int before=layouts;
            drawable.cancel();
            check(layouts>before);
            onMeasure(120,40);
            check(width==32);
            setText("13",true,false);
            setText("14",true,true);
            setText("13",true,true);
            drawable.cancel();
            check(!drawable.isAnimating() && "13".equals(drawable.text));
            setText("15",true,true);
            setText("16",true,true);
            setText("17",false,true);
            check(!drawable.isAnimating() && "17".equals(drawable.text));
            before=layouts;
            setMaxWidth(90);
            setMaxWidth(90);
            check(layouts==before+1);
            onMeasure(120,40);
            check(drawable.layoutWidth()==78);
            drawable.overrideFullWidth=200;
            check(drawable.layoutWidth()==200);
        }
        public static void main(String[] args) {new Labels().verify();}
    }
    """, "Labels")


def test_search_selection_uses_one_line_without_font_padding(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/EditTextBoldCursor.java").read_text("utf8")
    methods = source[source.index("    private boolean restoreSearchFontPadding;"):
                     source.index("    @Override\n    protected void onScrollChanged(")]
    run_java(tmp_path, [], {}, """
    class Field {
        int options, lines = 6;
        boolean padded = true;
        public void setImeOptions(int value) { options=value; }
        public void setSingleLine(boolean single) { lines=single?1:6; }
        public void setLines(int value) { lines=value; }
        public void setMaxLines(int value) { lines=value; }
        int getImeOptions() { return options; }
        int getMaxLines() { return lines; }
        boolean getIncludeFontPadding() { return padded; }
        void setIncludeFontPadding(boolean value) { padded=value; }
    }
    class SearchSelection extends Field {
        static class EditorInfo { static final int IME_MASK_ACTION=255, IME_ACTION_SEARCH=3; }
    """ + methods + """
        public static void main(String[] args) {
            int search=0x10000003;
            SearchSelection stickers=new SearchSelection();
            stickers.setSingleLine(true);
            if(!stickers.padded) throw new AssertionError("not a search");
            stickers.setImeOptions(search);
            if(stickers.padded) throw new AssertionError("sticker search");
            stickers.setImeOptions(6);
            if(!stickers.padded) throw new AssertionError("normal IME restored");

            SearchSelection emoji=new SearchSelection();
            emoji.setImeOptions(search);
            if(!emoji.padded) throw new AssertionError("multiline");
            emoji.setSingleLine(true);
            emoji.setImeOptions(search);
            if(emoji.padded) throw new AssertionError("IME first");
            emoji.setSingleLine(false);
            if(!emoji.padded) throw new AssertionError("multiline restored");

            emoji.setMaxLines(1);
            if(emoji.padded) throw new AssertionError("only setMaxLines");
            emoji.setLines(3);
            if(!emoji.padded) throw new AssertionError("setLines restores padding");
            emoji.setLines(1);
            if(emoji.padded) throw new AssertionError("only setLines");
            emoji.setMaxLines(2);
            if(!emoji.padded) throw new AssertionError("setMaxLines restores padding");

            SearchSelection compact=new SearchSelection();
            compact.setIncludeFontPadding(false);
            compact.setSingleLine(true);
            compact.setImeOptions(search);
            compact.setSingleLine(false);
            if(compact.padded) throw new AssertionError("explicit existing padding changed");
        }
    }
    """, "SearchSelection")


def test_hint_remeasures_on_font_and_padding_changes(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/EditTextBoldCursor.java").read_text("utf8")
    methods = source[source.index("    private int hintLeft()"):source.index("    public Layout getHintLayoutEx()")]
    run_java(tmp_path, [], {"android.text.Spanned": "public interface Spanned extends CharSequence {}"}, """
    class HintTest {
        static class TextPaint {
            float size=16, spacing, scale=1;
            Object face = new Object();
            float getTextSize(){return size;}
            float getTextScaleX(){return scale;}
            float getLetterSpacing(){return spacing;}
            Object getTypeface(){return face;}
        }
        static class Layout {enum Alignment {ALIGN_NORMAL}}
        static class StaticLayout {
            final CharSequence text;
            final TextPaint paint;
            StaticLayout(CharSequence t, TextPaint p, int w, Layout.Alignment a, float m, float d, boolean pad) {
                if (pad) throw new AssertionError("extra font padding");
                text=t; paint=p;
            }
            TextPaint getPaint() {return paint;}
            CharSequence getText(){return text;}
        }
        static class LocaleController {static boolean isRTL;}
        static class SubstringLayoutAnimator {
            boolean animating;
            SubstringLayoutAnimator(HintTest view){}
            void create(StaticLayout l,CharSequence h,CharSequence t, TextPaint p){}
            void cancel(){}
            void setText(CharSequence t, boolean a){animating=a;}
        }
        static class TextUtils {
            enum TruncateAt {END}
            static CharSequence ellipsize(CharSequence s, TextPaint p, int w, TruncateAt e) {
                return s.subSequence(0, Math.min(w, s.length()));
            }
            static boolean equals(CharSequence a, CharSequence b){return a.toString().contentEquals(b);}
        }
        TextPaint paint=new TextPaint();
        StaticLayout hintLayout;
        CharSequence hint;
        static class Styled implements android.text.Spanned {
            public int length(){return 4;}
            public String toString(){return "link";}
            public char charAt(int i){return toString().charAt(i);}
            public CharSequence subSequence(int a, int b){return a==0 && b==4 ? this : toString().substring(a,b);}
        }
        Object lastHintTypeface;
        SubstringLayoutAnimator hintAnimator, hintAnimatedDrawable;
        float lastHintSize, lastHintSpacing, lastHintScale;
        int hintLayoutOffset, lastHintWidth, width=20, l=3, r=4, draws;
        TextPaint getPaint(){return paint;}
        int getMeasuredWidth(){return width;}
        int getCompoundPaddingLeft(){return l;}
        int getCompoundPaddingRight(){return r;}
        int dp(int d){return d;}
        void invalidate(){draws++;}
    """ + methods + """
        void check(){
            hintLayoutOffset = 3;
            setHintText("1234567890123456789");
            if (lastHintWidth != 13 || hintLayout.getText().length() != 13) throw new AssertionError("double inset");
            setHintText(hint);
            if (draws != 1) throw new AssertionError("cache miss");
            paint.size++;
            setHintText(hint);
            paint.face = new Object();
            setHintText(hint);
            paint.spacing = .1f;
            setHintText(hint);
            paint.scale = 1.2f;
            setHintText(hint);
            if (draws != 5) throw new AssertionError("stale mutable paint");
            hintLayoutOffset=6;
            setHintText(hint);
            if (lastHintWidth!=10 || hintLayout.getText().length()!=10) throw new AssertionError("icon");
            width=5;
            setHintText(hint);
            if (lastHintWidth!=0) throw new AssertionError("negative width");
            width=40;
            setHintText(hint);
            if (hintLayout.getText().length()!=19) throw new AssertionError("lost full hint");
            setHintText(new Styled());
            if (!(hintLayout.getText() instanceof Styled)) throw new AssertionError("formatting lost");
            setHintText("link");
            if (hintLayout.getText() instanceof Styled) throw new AssertionError("old formatting retained");
            hintAnimatedDrawable = new SubstringLayoutAnimator(this);
            setHintText("first", false);
            if (hintAnimatedDrawable.animating) throw new AssertionError("unexpected animation");
            setHintText("second", true);
            if (!hintAnimatedDrawable.animating) throw new AssertionError("animation suppressed");
        }
        public static void main(String[] args) {new HintTest().check();}
    }
    """, "HintTest")


def test_alert_button_layout_counts_padding_and_minimum_width(tmp_path):
    dialog = (JAVA / "org/telegram/ui/ActionBar/AlertDialog.java").read_text("utf8")
    choose = dialog[dialog.index("    private void chooseButtonLayout("):dialog.index("    private int getDialogWidth()")]
    run_java(tmp_path, [], {"android.text.Layout": """
        public class Layout {
            public static float getDesiredWidth(CharSequence text, Object paint){return Float.parseFloat(text.toString());}
        }"""}, """
    class Buttons {
        class TextPaint { void setTextSize(int n){} void setTypeface(Object face){} }
        static class AndroidUtilities { static Object bold(){return null;} }
        CharSequence positiveButtonText, negativeButtonText, negative2ButtonText, neutralButtonText;
        boolean buttonsInTwoRows, twoRowsButtonsWhenNeeded, verticalButtons;
        int dp(int d) {return 3*d;}
    """ + choose + """
        public static void main(String[] args) {
            var buttons = new Buttons();
            buttons.positiveButtonText = "1";
            buttons.negativeButtonText = "2";
            buttons.chooseButtonLayout(408);
            if(buttons.verticalButtons)throw new AssertionError("fits exactly");
            buttons.chooseButtonLayout(407);
            if(!buttons.verticalButtons)throw new AssertionError("minimums and gap");
            buttons = new Buttons();
            buttons.twoRowsButtonsWhenNeeded = true;
            buttons.positiveButtonText=buttons.negativeButtonText=buttons.neutralButtonText=buttons.negative2ButtonText="125";
            buttons.chooseButtonLayout(418);
            if(!buttons.buttonsInTwoRows || buttons.verticalButtons)throw new AssertionError("two rows");
            buttons.positiveButtonText="125.1";
            buttons.chooseButtonLayout(418);
            if(buttons.buttonsInTwoRows || !buttons.verticalButtons)throw new AssertionError("long label");
        }
    }
    """, "Buttons")


def test_field_limits_and_animation_keep_whole_characters(tmp_path):
    run_java(tmp_path, [JAVA / "app/heartgram/TextBoundaries.java"], {
        "android.text.Spanned": """public interface Spanned extends CharSequence {
            <T> T[] getSpans(int from, int to, Class<T> type);
            int getSpanStart(Object span);
            int getSpanEnd(Object span);
        }""",
        "android.text.Editable": """public interface Editable extends Spanned {
            Editable replace(int from, int to, CharSequence content);
            Editable delete(int from, int to);
        }""",
        "android.text.style.ReplacementSpan": "public class ReplacementSpan {}",
    }, r"""
        import android.text.style.ReplacementSpan;
        import app.heartgram.TextBoundaries;

        class Field implements android.text.Editable {
            final StringBuilder value;
            int start = -1, end = -1;
            Field(String s) {value = new StringBuilder(s);}
            public Field replace(int i, int j, CharSequence s) {value.replace(i, j, s.toString()); return this;}
            public Field delete(int i, int j) {value.delete(i, j); return this;}
            public int length() {return value.length();}
            public char charAt(int i) {return value.charAt(i);}
            public CharSequence subSequence(int i, int j) {return value.subSequence(i, j);}
            public String toString() {return value.toString();}
            public <T> T[] getSpans(int a, int b, Class<T> t) {
                return (T[]) (a >= start && b <= end ? new ReplacementSpan[]{new ReplacementSpan()} : new ReplacementSpan[0]);
            }
            public int getSpanStart(Object span) {return start;}
            public int getSpanEnd(Object span) {return end;}
            static void check(boolean ok) {if (!ok) throw new AssertionError();}
            public static void main(String[] args) {
                for (String glyph : new String[]{"🎂", "𠮷", "е\u0301", "👩‍👩‍👦", "🇦🇲", "👍🏾", "1️⃣"}) {
                    check(TextBoundaries.needsWholeLabel("A" + glyph));
                    check(TextBoundaries.firstEnd(glyph + "name") == glyph.length());
                    String base = "а".repeat(11);
                    for (int i = 1; i < glyph.length(); i++) {
                        Field field = new Field(base + glyph + "!");
                        TextBoundaries.normalizeField(field, base.length() + i, false);
                        check(field.toString().equals(base));
                    }
                    check(TextBoundaries.prefixEnd(base + glyph + "!", base.length() + glyph.length()) == base.length() + glyph.length());
                }
                check(!TextBoundaries.needsWholeLabel("Привет 42"));
                Field custom = new Field("1234abc5");
                custom.start = 4;
                custom.end = 7;
                check(TextBoundaries.prefixEnd(custom, 5) == 4 && TextBoundaries.prefixEnd(custom, 7) == 7);
                check(TextBoundaries.needsWholeLabel(custom));
                Field field = new Field("a\r\nb\nc");
                TextBoundaries.normalizeField(field, 0, true);
                check(field.toString().equals("a\r\nb\nc"));
                TextBoundaries.normalizeField(field, 3, false);
                check(field.toString().equals("a b"));
                check(TextBoundaries.firstEnd("") == 0 && TextBoundaries.prefixEnd("🧑", 0) == 0);
            }
        }
    """, "Field")


def test_badges_reserve_rendered_width_and_avoid_splitting_proportional_digits(tmp_path):
    components = JAVA / "org/telegram/ui/Components"
    source = (components / "EmptyStubSpan.java").read_text("utf8")
    helpers = source[source.index("    public static boolean canSplitDigits"):source.index("    @Override")]
    run_java(tmp_path, [], {}, """
        class Badge {
            static class Paint {
                float measureText(CharSequence text, int start, int end) {
                    return text.charAt(start) == '1' ? 3.2f : 7.7f;
                }
            }
            static class TextPaint extends Paint {}
            static class Layout {
                static float getDesiredWidth(CharSequence text, TextPaint p) {return Float.parseFloat(text.toString());}
            }
    """ + helpers + """
            public static void main(String[] args) {
                TextPaint p = new TextPaint();
                if (canSplitDigits(p, "11", "18") || canSplitDigits(p, "19", "100")
                     || canSplitDigits(p, "2K", "3K") || !canSplitDigits(p, "12", "13"))
                    throw new AssertionError("incompatible columns");
                if (layoutWidth(p, "11.1", "18.6", "14") != 19 || layoutWidth(p, "5", "8", "10.1") != 11)
                    throw new AssertionError("narrow badge");
            }
        }
    """, "Badge")
    for path in (components / "FilterTabsView.java", components / "CounterView.java", components.parent / "Cells/DialogCell.java"):
        code = path.read_text("utf8")
        assert "EmptyStubSpan.canSplitDigits(" in code and "EmptyStubSpan.layoutWidth(" in code
    tabs = (components / "FilterTabsView.java").read_text("utf8")
    assert "counterDigits.baseline(textCounterPaint, rect.centerY())" in tabs
    assert "Theme.dialogs_countTextPaint.measureText(oldStr)" not in tabs


def test_import_reads_weight_axis_from_font_data_not_from_filename(tmp_path):
    run_java(tmp_path, [JAVA / "app/heartgram/settings/FontAxes.java"], {}, """
        import java.nio.file.*;
        import java.nio.ByteBuffer;
        import java.util.Arrays;

        class AxisCheck {
            static void check(boolean ok) {if (!ok) throw new AssertionError();}
            public static void main(String[] args) throws Exception {
                Path p = Paths.get(args[0]);
                ByteBuffer b = ByteBuffer.allocate(96);
                b.putInt(0x00010000).putShort((short)1);
                b.position(12);
                b.putInt(0x66766172).putInt(0).putInt(32).putInt(64);
                b.position(32);
                b.putInt(0x00010000).putShort((short)16).putShort((short)2);
                b.putShort((short)2).putShort((short)24);
                b.position(48);
                b.putInt(0x77647468);
                b.position(72);
                b.putInt(0x77676874).putInt(100 << 16).putInt(400 << 16).putInt(800 << 16);
                Files.write(p,b.array());
                check(FontAxes.hasWeight(p.toFile()));
                b.putInt(0,0x4f54544f);
                Files.write(p,b.array());
                check(FontAxes.hasWeight(p.toFile()));
                for (int i = 0; i < b.capacity(); i++) {
                    Files.write(p, Arrays.copyOf(b.array(), i));
                    check(!FontAxes.hasWeight(p.toFile()));
                }
                for (int offset : new int[]{0, 4, 12, 20, 24, 32, 36, 40, 72, 80}) {
                    int old = b.getInt(offset);
                    b.putInt(offset, -1);
                    Files.write(p, b.array());
                    check(!FontAxes.hasWeight(p.toFile()));
                    b.putInt(offset, old);
                }
            }
        }
    """, "app.heartgram.settings.AxisCheck", [tmp_path / "imported.tmp"])


def test_dialog_hints_keep_normal_fonts_and_trim_excess_leading(tmp_path):
    settings = JAVA / "app/heartgram/settings"
    run_java(tmp_path, [settings / "SettingsLabel.java", settings / "SettingsTextRhythm.java"], {
        "android.graphics.Typeface": "public class Typeface {public static Typeface DEFAULT;}",
        "android.graphics.Rect": "public class Rect {public int top, bottom;}",
        "android.graphics.Paint": """public class Paint {
            public static class FontMetricsInt {
                public int top=-17, ascent=-13, descent=4, bottom=5;
            }
            public FontMetricsInt fm = new FontMetricsInt();
            public Paint() {}
            public Paint(Paint other) {}
            public void setTypeface(Typeface face) {}
            public FontMetricsInt getFontMetricsInt(){return fm;}
            public int getFontMetricsInt(FontMetricsInt out){return fm.descent-fm.ascent;}
            public float getTextSize(){return 14;}
            public void getTextBounds(String s,int start,int end,Rect ink){ink.top=-12; ink.bottom=3;}
        }""",
        "android.text.TextPaint": """public class TextPaint extends android.graphics.Paint {
            public int getTextWidths(char[] s, int start, int count, float[] out) {
                for (int i=0;i<count;i++) out[i]=i==1?3:8;
                return count;
            }
            public float measureText(String s,int start,int end) {
                float width=0;
                for(int i=start;i<end;i++) width+=Character.digit(s.charAt(i),10)==1?3:8;
                return width;
            }
            public float measureText(String s){return measureText(s,0,s.length());}
        }""",
        "android.text.TextUtils": """public class TextUtils {
            public static boolean isEmpty(CharSequence c){return c==null || c.length()==0;}
        }""",
        "android.text.Spanned": "public interface Spanned extends CharSequence {int SPAN_EXCLUSIVE_EXCLUSIVE = 33;}",
        "android.text.style.LineHeightSpan": """public interface LineHeightSpan {
            void chooseHeight(CharSequence t,int a,int b,int y,int z,android.graphics.Paint.FontMetricsInt fm);
        }""",
        "android.text.SpannableString": """public class SpannableString implements Spanned {
            final CharSequence text;
            public android.text.style.LineHeightSpan height;
            public SpannableString(CharSequence t){text=t;}
            public void setSpan(Object s, int start,int end,int flags){height=(android.text.style.LineHeightSpan)s;}
            public int length(){return text.length();}
            public CharSequence subSequence(int s,int e){return text.subSequence(s,e);}
            public char charAt(int i){return text.charAt(i);}
        }""",
        "android.widget.TextView": """public class TextView {
            public android.text.TextPaint paint = new android.text.TextPaint();
            public android.text.TextPaint getPaint(){return paint;}
            public boolean pad;
            public CharSequence text;
            public void setText(CharSequence t){text=t;}
            public void setIncludeFontPadding(boolean b){pad=b;}
            public int getPaddingLeft(){return 0;}
            public int getPaddingRight(){return 0;}
            public int getPaddingTop(){return 0;}
            public int getPaddingBottom(){return 0;}
            public void setPadding(int l,int t,int r,int b){}
        }""",
    }, """
        import android.widget.TextView;
        import android.graphics.Paint.FontMetricsInt;
        import android.text.SpannableString;
        import app.heartgram.settings.SettingsLabel;
        class StackedLabels {
            static void check(boolean ok) {if (!ok) throw new AssertionError();}
            public static void main(String[] args) {
                TextView view = new TextView();
                check(SettingsLabel.fractionWidth(view.paint, "1/13") == SettingsLabel.fractionWidth(view.paint, "10/13"));
                check(SettingsLabel.fractionWidth(view.paint, "١/١٣") == SettingsLabel.fractionWidth(view.paint, "١٠/١٣"));
                String title = "Аня празднует день рождения! 🎂";
                SettingsLabel.setStacked(view, title);
                check(view.pad && view.text == title);
                view.paint.fm.top = -38;
                view.paint.fm.bottom = 20;
                SettingsLabel.setStacked(view, title);
                check(!view.pad && view.text == title);
                view.paint.fm.ascent = -25;
                view.paint.fm.descent = 10;
                SettingsLabel.setStacked(view, title);
                check(!view.pad);
                SpannableString label = (SpannableString)view.text;
                FontMetricsInt line = new FontMetricsInt();
                line.ascent = -25; line.descent = 10;
                label.height.chooseHeight(title,0,title.length(),0,0,line);
                check(line.ascent == -14 && line.descent == 4);
                line.ascent = -32; line.descent = 13;
                label.height.chooseHeight(title,0,title.length(),0,0,line);
                check(line.ascent == -32 && line.descent == 13);
                view.paint.fm = new FontMetricsInt();
                SettingsLabel.setStacked(view, "Отправить подарок");
                check(view.pad);
            }
        }
    """, "StackedLabels")
    hint = (JAVA / "org/telegram/ui/Cells/DialogsHintCell.java").read_text("utf8")
    assert "SettingsLabel.setStacked(titleView, title)" in hint
    assert "SettingsLabel.setStacked(messageView, subtitle)" in hint
    assert "Math.max(dp(36), contentView.getMeasuredHeight())" in hint


def test_stacked_settings_rows_fit_loaded_fonts_and_recycled_labels(tmp_path):
    cells = JAVA / "org/telegram/ui/Cells"
    run_java(tmp_path, [cells / "SettingsRowLayout.java"], {
        "org.telegram.messenger.AndroidUtilities": """public class AndroidUtilities {
            public static int dp(int value) {return value * 3;}
        }""",
        "android.widget.FrameLayout": """public class FrameLayout {
            public static class LayoutParams { public int topMargin; }
        }""",
        "android.view.View": """public class View {
            public static final int GONE=8;
            public final android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams();
            public int h, visibility;
            public View(int height){h=height;}
            public int getMeasuredHeight(){return h;}
            public int getVisibility(){return visibility;}
            public android.widget.FrameLayout.LayoutParams getLayoutParams(){return lp;}
            public static int resolveSize(int target,int spec){return spec==0 ? target : spec;}
        }""",
    }, """
        import android.view.View;
        class StackedRows {
            static void check(boolean ok) { if (!ok) throw new AssertionError(); }
            public static void main(String[] args) {
                View title=new View(62), detail=new View(51), extra=new View(52);
                int h=SettingsRowLayout.align(0,70,0,true,title,detail,extra);
                check(h==211 && title.lp.topMargin==22);
                check(detail.lp.topMargin==84 && extra.lp.topMargin==135);
                for (int size=32; size<=135; ++size) {
                    title.h=size;
                    detail.h=size+9;
                    extra.h=size-10;
                    h=SettingsRowLayout.align(0,90,2,true,title,detail,extra);
                    check(h>=271 && title.lp.topMargin>=15);
                    check(detail.lp.topMargin==title.lp.topMargin+title.h+6);
                    check(extra.lp.topMargin==detail.lp.topMargin+detail.h+6);
                    int bottom=h-1-extra.lp.topMargin-extra.h;
                    check(bottom>=15 && Math.abs(bottom-title.lp.topMargin)<=1);
                }
                // A missing connection date and a search result without a path must reclaim the space.
                title.h=63;
                detail.h=52;
                extra.visibility=View.GONE;
                check(SettingsRowLayout.align(0,70,0,false,title,detail,extra)==210);
                detail.visibility=View.GONE;
                check(SettingsRowLayout.align(0,64,1,false,title,detail,null)==192);
                check(title.lp.topMargin==64);
                detail.visibility=0;
                check(SettingsRowLayout.align(0,60,0,false,title,detail,null)==180);
                check(detail.lp.topMargin==title.lp.topMargin+63);
                check(SettingsRowLayout.align(246,60,0,false,title,detail,null)==246);
                check(title.lp.topMargin==65);
            }
        }
    """, "org.telegram.ui.Cells.StackedRows")
    for cell in ("SessionCell", "LanguageCell", "SettingsSearchCell"):
        source = (cells / (cell + ".java")).read_text("utf8")
        assert "SettingsRowLayout.align(" in source and "SettingsLabel.setStacked(" in source
