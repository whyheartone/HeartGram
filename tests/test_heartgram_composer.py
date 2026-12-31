"""Run HeartGram's real typing watcher against a deterministic JVM editor/animator double."""
from pathlib import Path
import re
import subprocess

from test_hg4_visuals import JAVA, run_fixture


def test_composer_animation_lifecycle(tmp_path):
    path = Path("TMessagesProj/src/main/java/app/heartgram/animations/TextAnimation.java")
    source = path.read_text()
    source = source[source.index("public final class TextAnimation"):]
    source = source.replace("public final class TextAnimation", "static final class TextAnimation", 1)
    source = re.sub(r"android\.(?:graphics\.drawable|graphics|animation|content)\.", "", source)
    source = source.replace("PixelFormat.TRANSLUCENT", "0")
    test = tmp_path / "ComposerTest.java"
    test.write_text(r"""
import java.util.*;
import java.util.function.Consumer;
class ComposerTest {
    static class HeartGramPrefs {
        static boolean weak;
        static boolean weakDeviceMode() { return weak; }
        static SharedPreferences prefs() { return new SharedPreferences(); }
        static boolean saver;
        static boolean reduceHeavyEffects(){return saver;}
    }
    static class SharedPreferences {
        boolean getBoolean(String k, boolean d) { return k.equals("ta_enabled") || d; }
        int getInt(String k, int d) { return d; }
        Editor edit() { throw new AssertionError("Unexpected settings write"); }
        static class Editor {
            Editor putInt(String k, int v) { return this; }
            Editor putBoolean(String k, boolean v) { return this; }
            void apply() {}
        }
    }
    static class MessageAnimations { static boolean reduce; static boolean comfort() { return reduce; } }
    static class Build { static class VERSION { static int SDK_INT = 35; } }
    static class AnimatorListenerAdapter { public void onAnimationEnd(Animator a) {} }
    static class Animator {
        List<AnimatorListenerAdapter> listeners = new ArrayList<>();
        void addListener(AnimatorListenerAdapter l) { listeners.add(l); }
        void cancel() { if (ValueAnimator.active.remove(this)) listeners.forEach(l -> l.onAnimationEnd(this)); }
    }
    static class ValueAnimator extends Animator {
        static boolean enabled = true;
        static final List<ValueAnimator> active = new ArrayList<>();
        static boolean areAnimatorsEnabled() { return enabled; }
        static ValueAnimator ofFloat(float a, float b) { return new ValueAnimator(); }
        Consumer<ValueAnimator> tick;
        int duration;
        void setDuration(int d) { duration=d; }
        float getAnimatedValue() { return .25f; }
        void addUpdateListener(Consumer<ValueAnimator> c) { tick=c; }
        void start() { active.add(this); }
        static void frame() { for (var v : new ArrayList<>(active)) v.tick.accept(v); }
    }
    interface NoCopySpan {}
    interface UpdateAppearance {}
    abstract static class CharacterStyle { public abstract void updateDrawState(TextPaint p); }
    static class BlurMaskFilter {
        enum Blur { NORMAL }
        static int constructed;
        BlurMaskFilter(float r, Blur b) { constructed++; }
    }
    static class TextPaint {
        TextPaint(Object source) {}
        int baselineShift, alpha=255;
        BlurMaskFilter filter;
        void setColor(int c) {} void setAlpha(int a) {alpha=a;} int getAlpha() {return alpha;}
        void setMaskFilter(BlurMaskFilter f) {filter=f;}
    }
    static class Color {static int alpha(int c) {return 255;}}
    static class ColorFilter {}
    static abstract class Drawable {
        int left,top,right,bottom;
        void setBounds(int a,int b,int c,int d) {left=a;top=b;right=c;bottom=d;} void invalidateSelf() {}
        public abstract void draw(Canvas c);
        public abstract int getOpacity();
        public abstract void setAlpha(int alpha);
        public abstract void setColorFilter(ColorFilter f);
    }
    static class Canvas {
        float x,y; int alpha; char glyph;
        void drawText(char[] text,int i,int count,float x,float y,TextPaint paint) {
            this.x=x;this.y=y;alpha=paint.alpha;glyph=text[i];
        }
    }
    interface Spannable { int SPAN_EXCLUSIVE_EXCLUSIVE = 33; }
    static class Editable implements CharSequence, Spannable {
        String text="";
        int composition=-1;
        Map<CharacterStyle,int[]> spans=new LinkedHashMap<>();
        int getSpanStart(CharacterStyle s) {return spans.containsKey(s) ? spans.get(s)[0] : -1;}
        int getSpanEnd(CharacterStyle s) {return spans.containsKey(s) ? spans.get(s)[1] : -1;}
        void setSpan(CharacterStyle s,int a,int b,int flags) { spans.put(s,new int[]{a,b}); }
        void removeSpan(CharacterStyle s) {spans.remove(s);}
        CharacterStyle[] getSpans(int a,int b,Class<?> type) {
            return spans.keySet().stream().filter(s -> getSpanStart(s)<b && getSpanEnd(s)>a).toArray(CharacterStyle[]::new);
        }
        public int length() { return text.length(); }
        public char charAt(int i) {return text.charAt(i);}
        public CharSequence subSequence(int a,int b) {return text.substring(a,b);}
    }
    static class InputType {
        static int TYPE_MASK_CLASS=15, TYPE_CLASS_NUMBER=2, TYPE_MASK_VARIATION=4080,
                TYPE_NUMBER_VARIATION_PASSWORD=16, TYPE_TEXT_VARIATION_PASSWORD=128,
                TYPE_TEXT_VARIATION_VISIBLE_PASSWORD=144, TYPE_TEXT_VARIATION_WEB_PASSWORD=224;
    }
    static class BaseInputConnection {
        static int getComposingSpanStart(Editable e) {return e.composition;}
        static int getComposingSpanEnd(Editable e) {return e.composition<0 ? -1 : e.length();}
    }
    interface TextWatcher {
        void beforeTextChanged(CharSequence s,int start,int before,int after);
        void onTextChanged(CharSequence s,int start,int before,int after);
        void afterTextChanged(Editable s);
    }
    static class View {
        interface OnAttachStateChangeListener {void onViewAttachedToWindow(View v); void onViewDetachedFromWindow(View v);}
    }
    static class Layout {
        static int DIR_LEFT_TO_RIGHT=1; boolean rtl; Editable e;
        CharSequence getText(){return e;} boolean isRtlCharAt(int i){return rtl;}
        int getParagraphDirection(int i){return rtl?-1:1;} int getLineForOffset(int i){return i/24;}
        float getPrimaryHorizontal(int i){return i%24*5;} int getLineBaseline(int line){return 15+line*24;}
    }
    static class EditText extends View {
        TextWatcher w; OnAttachStateChangeListener attach;
        boolean focus=true, window=true, selection;
        int inputType=1; Editable e=new Editable(); Layout layout=new Layout();
        List<Drawable> overlay = new ArrayList<>();
        void addTextChangedListener(TextWatcher watcher){w=watcher;}
        void addOnAttachStateChangeListener(OnAttachStateChangeListener listener){attach=listener;}
        boolean isShown(){return true;} boolean isAttachedToWindow(){return true;}
        boolean hasWindowFocus(){return window;} boolean hasFocus(){return focus;}
        boolean hasSelection(){return selection;} int getInputType(){return inputType;}
        Editable getText(){return e;} Layout getLayout(){layout.e=e;return layout;}
        int scrollX, scrollY;
        int getTotalPaddingLeft(){return 8;} int getTotalPaddingTop(){return 4;}
        int getScrollX(){return scrollX;} int getScrollY(){return scrollY;}
        int getWidth(){return 200;} int getHeight(){return 50;} float getTextSize(){return 20f;}
        int getCurrentTextColor(){return -1;} TextPaint getPaint(){return new TextPaint(null);}
        void invalidate(){} List<Drawable> getOverlay(){return overlay;}
        void edit(int remove,String insert,boolean replaceBuffer){
            int at=e.length()-remove;
            w.beforeTextChanged(e,at,remove,insert.length());
            if (replaceBuffer) e=new Editable();
            e.text=e.text.substring(0,at)+insert;
            w.onTextChanged(e,at,remove,insert.length());
            w.afterTextChanged(e);
        }
        void type(String s){edit(0,s,false);}
        void clear(){edit(e.length(),"",true);}
        void idle(){
            assert overlay.isEmpty() && e.spans.isEmpty() && ValueAnimator.active.isEmpty() : "stale effect";
        }
    }
    PRODUCTION
    public static void main(String[] args) {
        EditText v=new EditText();TextAnimation.attach(v);
        // Backspace in the middle of a scrolled reply. Android applies scroll
        // to the overlay's canvas, so the drawable must not subtract it again.
        v.scrollX=5;v.scrollY=60;
        v.e.text="x".repeat(72)+"лимита (в чате)";
        v.w.beforeTextChanged(v.e,77,1,0);
        v.e.text=v.e.text.substring(0,77)+v.e.text.substring(78);
        v.w.onTextChanged(v.e,77,1,0);v.w.afterTextChanged(v.e);
        assert v.overlay.size()==1;
        var ghost=v.overlay.get(0);
        assert ghost.left==5 && ghost.top==60 && ghost.right==205 && ghost.bottom==110;
        var canvas=new Canvas();ghost.draw(canvas);
        assert canvas.glyph=='а' && canvas.x-v.scrollX==28 && canvas.y-v.scrollY==31;
        int initialAlpha=canvas.alpha;
        v.scrollY+=6;ValueAnimator.frame();ghost.draw(canvas);
        assert canvas.x-v.scrollX==28 && canvas.y-v.scrollY==25;
        assert canvas.alpha>0 && canvas.alpha<initialAlpha;
        v.attach.onViewDetachedFromWindow(v);v.idle();
        v.e.text="лимита(в чате)";
        v.w.beforeTextChanged(v.e,5,1,0);v.e.text="лимит(в чате)";
        v.w.onTextChanged(v.e,5,1,0);v.w.afterTextChanged(v.e);v.idle();
        v.scrollX=v.scrollY=0;v.clear();BlurMaskFilter.constructed=0;
        v.type("я");assert v.e.spans.size()==1;
        var span=v.e.spans.keySet().iterator().next();assert span instanceof NoCopySpan;
        ValueAnimator.frame();
        var paint=new TextPaint(null);
        for (int i=0;i<20;i++) span.updateDrawState(paint);
        assert BlurMaskFilter.constructed==1;
        for (int style=0;style<4;style++) {
            var letter=new TextAnimation.AppearSpan(style,null,20f,false);
            var shared=new TextPaint(null);
            letter.updateDrawState(shared);
            int initial=shared.baselineShift;
            assert Math.abs(initial)<=5;
            if (style==1) assert initial>0;
            if (style==2) assert initial<0;
            for(int i=0;i<10;i++)letter.updateDrawState(shared);
            assert shared.baselineShift==initial;
            letter.progress=1f;
            letter.updateDrawState(shared);
            assert shared.baselineShift==0;
        }
        v.window=false;ValueAnimator.frame();v.idle();
        v.window=true;v.type("е");v.type("\u0301");v.idle();
        v.type("👩‍💻");v.idle();v.edit("👩‍💻".length(),"",false);v.idle();
        v.clear();v.type("helo");v.edit(4,"hello",false);v.idle();assert v.e.text.equals("hello");
        v.clear();v.e.composition=0;v.type("test");v.idle();
        v.edit(4,"testing",false);v.idle();
        v.edit(1,"",false);v.idle();v.e.composition=-1;
        v.edit(2,"",false);assert v.overlay.size()==1;
        v.focus=false;ValueAnimator.frame();v.idle();v.focus=true;
        v.layout.rtl=true;v.edit(1,"",false);v.idle();v.layout.rtl=false;
        for(int i=0;i<40;i++)v.type("я");
        assert ValueAnimator.active.size()<=6 && !v.e.spans.isEmpty();
        var original=v.e;v.clear();v.idle();assert original.spans.isEmpty();
        v.type("abc");v.attach.onViewDetachedFromWindow(v);v.idle();
        v.edit(1,"",false);assert v.overlay.size()==1;v.attach.onViewDetachedFromWindow(v);v.idle();
        v.clear();v.e.text="abc";
        var style=new CharacterStyle(){public void updateDrawState(TextPaint paint){}};
        v.e.setSpan(style,0,3,33);v.edit(1,"",false);
        assert v.e.spans.containsKey(style) && v.overlay.isEmpty();v.e.removeSpan(style);
        v.clear();v.type("x");v.selection=true;ValueAnimator.frame();v.idle();v.selection=false;
        HeartGramPrefs.weak=true;v.type("a");v.idle();HeartGramPrefs.weak=false;
        v.type("a");assert !v.e.spans.isEmpty();
        HeartGramPrefs.saver=true;ValueAnimator.frame();v.idle();
        v.type("b");v.idle();
        HeartGramPrefs.saver=false;v.type("b");assert !v.e.spans.isEmpty();v.clear();v.idle();
        ValueAnimator.enabled=false;v.type("b");v.idle();ValueAnimator.enabled=true;
        for (int type : new int[]{129,145,225,18}) { v.inputType=type;v.type("a");v.edit(1,"",false);v.idle(); }
        v.inputType=1;MessageAnimations.reduce=true;v.type("c");
        assert ValueAnimator.active.get(0).duration==120;
        paint=new TextPaint(null);v.e.spans.keySet().iterator().next().updateDrawState(paint);
        assert paint.filter==null && paint.baselineShift==0 && paint.alpha>150;
        v.clear();v.idle();v.e.text="abc";v.edit(1,"",false);v.idle();
    }
}
""".replace("PRODUCTION", source))
    subprocess.run(["javac", "-encoding", "UTF-8", str(test)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "ComposerTest"], check=True)


def test_draft_wrap_offsets_and_send_baseline(tmp_path):
    chat = (JAVA / "org/telegram/ui/ChatActivity.java").read_text(encoding="utf8")
    send = (JAVA / "org/telegram/ui/TextMessageEnterTransition.java").read_text(encoding="utf8")
    start = chat.index("private void stopTextOffset()")
    methods = chat[start:chat.index("@Override", start)]
    start = chat.index("if (chatActivityEnterViewAnimateBeforeSending ||", start)
    decision = chat[start:chat.index("lastContentViewHeight = contentView", start)]
    start = send.index("fromStartY = textViewY")
    baseline = send[start:send.index(";", start) + 1]
    run_fixture(tmp_path, """
class Fixture {
    static class Field {
        float offset;
        int height, scroll, length = 1;
        int getMeasuredHeight(){return height;}
        int getScrollY(){return scroll;}
        int getTotalPaddingTop(){return 18;}
        int getLineHeight(){return 42;}
        int length(){return length;}
        float getOffsetY(){return offset;}
        void setOffsetY(float f){offset=f;}
    }
    record Layout(int baseline) {
        int getLineBaseline(int line){return baseline+42*line;}
    }
    static class ChatListItemAnimator {static int DEFAULT_DURATION=250, DEFAULT_INTERPOLATOR=1;}
    int getLineAnimationDelay(){return 0;}
    int getLineAnimationDuration(int i){return i;}
    int getLineAnimationInterpolator(int i){return i;}
    static class ValueAnimator {
        boolean canceled;
        static ValueAnimator ofFloat(float a,float b){return new ValueAnimator();}
        void cancel(){canceled=true;}
        void addUpdateListener(java.util.function.Consumer<ValueAnimator> c){}
        float getAnimatedValue(){return 0;}
        void setDuration(int i){} void setInterpolator(int i){} void setStartDelay(int i){} void start(){}
    }
    ValueAnimator messageEditTextAnimator;
    Field messageEditText=new Field();
    int messageEditTextPredrawHeight, messageEditTextPredrawScrollY;
    boolean shouldAnimateEditTextWithBounds, chatActivityEnterViewAnimateBeforeSending;
    METHODS
    void resize(int height, int scroll, boolean sending){
        messageEditTextPredrawHeight=messageEditText.height;
        messageEditTextPredrawScrollY=messageEditText.scroll;
        messageEditText.height=height;
        messageEditText.scroll=scroll;
        shouldAnimateEditTextWithBounds=true;
        chatActivityEnterViewAnimateBeforeSending=sending;
        DECISION
    }
    public static void main(String[] args) {
        Fixture f=new Fixture();
        Field field=f.messageEditText;
        field.height=80;
        f.resize(122,0,false);
        assert field.offset==42;
        var old=f.messageEditTextAnimator;
        f.resize(164,0,false);
        assert old.canceled && field.offset==42 : "rapid wraps accumulated";
        f.resize(290,84,false);
        assert field.offset==0 : "large paste";
        f.resize(290,126,false);
        assert field.offset==42 : "normal scroll by one line";
        int firstLine=1;
        Layout inputLayout=new Layout(36), layout=new Layout(32);
        float textViewY=400f, fromStartY, scaleFrom=18f/16f;
        BASELINE
        assert fromStartY+layout.getLineBaseline(0)*scaleFrom==400+18+42-126+36+42;
        f.resize(80,0,true);
        assert field.offset==0 && f.messageEditTextAnimator==null : "next draft inherits sent scroll";
        f.resize(122,0,false);
        field.length=0;
        f.resize(80,0,false);
        assert field.offset==0 && f.messageEditTextAnimator==null : "empty composer hint jumped";
    }
}
""".replace("METHODS", methods).replace("DECISION", decision).replace("BASELINE", baseline))


def test_consecutive_send_does_not_hide_the_new_transition(tmp_path):
    source = (JAVA / "org/telegram/ui/MessageEnterTransitionContainer.java").read_text(encoding="utf8")
    container = source[source.index("public class MessageEnterTransitionContainer"):]
    run_fixture(tmp_path, """
import java.util.ArrayList;
class Fixture {
    static class Canvas {}
    static class ViewGroup { Object getContext(){return this;} void invalidate(){} }
    static class View {
        static final int VISIBLE=0, GONE=8;
        int visible=GONE;
        View(Object context){}
        void setVisibility(int value){visible=value;}
        int getVisibility(){return visible;}
        protected void onDraw(Canvas c){}
    }
    static class NotificationCenter {
        static final NotificationCenter instance=new NotificationCenter();
        static NotificationCenter getInstance(int account){return instance;}
        Runnable pending;
        void removeDelayed(Runnable r){if(pending==r)pending=null;}
        void doOnIdle(Runnable r){pending=r;}
    }
    static CONTAINER
    public static void main(String[] args) {
        var c=new MessageEnterTransitionContainer(new ViewGroup(),0);
        MessageEnterTransitionContainer.Transition a=v->{}, b=v->{};
        c.addTextTransition(a);
        assert c.ownsEditor(a);
        c.removeTransition(a);
        var hide=NotificationCenter.instance.pending;
        c.addTextTransition(b);
        assert NotificationCenter.instance.pending==null;
        hide.run(); // Already dispatched on the UI thread.
        assert c.getVisibility()==View.VISIBLE && c.isRunning();
        c.addTextTransition(a);
        assert c.ownsEditor(a) && !c.ownsEditor(b);
        c.removeTransition(b);
        assert c.ownsEditor(a) && c.getVisibility()==View.VISIBLE;
        c.removeTransition(a);
        NotificationCenter.instance.pending.run();
        assert c.getVisibility()==View.GONE;
    }
}
""".replace("CONTAINER", container))
