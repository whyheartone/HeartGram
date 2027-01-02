"""Exercise production animation and inline keyboard logic on a small JVM UI harness."""
from pathlib import Path
import subprocess


JAVA = Path("TMessagesProj/src/main/java")


def run_java(tmp_path, source):
    path = tmp_path / "Regression.java"
    path.write_text(source)
    subprocess.run(["javac", str(path)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "Regression"], check=True)


def test_attachment_ownership_recycling_and_controls(tmp_path):
    source = (JAVA / "app/heartgram/animations/MessageAnimations.java").read_text()
    body = source[source.index("public final class MessageAnimations"):]
    body = body.replace("public final class", "static final class", 1)
    body = body.replace("android.util.Log.w", "fail").replace("android.os.SystemClock.uptimeMillis()", "1000L")
    body = body.replace("org.telegram.messenger.AndroidUtilities.dp", "dp")
    run_java(tmp_path, """
import java.util.*;
class Regression {
    static void fail(String tag, String message) { throw new AssertionError(message); }
    static int dp(int value) { return value; }
    static class HeartGramPrefs {
        static SharedPreferences prefs() { return new SharedPreferences(); }
        static boolean weakDeviceMode() { return false; }
        static boolean saver;
        static boolean reduceHeavyEffects() { return saver; }
    }
    static class SharedPreferences {
        static boolean replay;
        boolean getBoolean(String key, boolean fallback) {
            return key.equals("am_replay") ? replay : key.equals("am_enabled") || fallback;
        }
        int getInt(String key, int fallback) { return fallback; }
    }
    static class MessageObject {
        int currentAccount;
        long dialog;
        int id = 7;
        int getId() { return id; }
        long getDialogId() { return dialog; }
        boolean isOutOwner() { return false; }
    }
    static class ThemePreviewMessagesCell {}
    static class OneShotPreDrawListener {
        View view;
        static OneShotPreDrawListener add(View v, Runnable r) {
            assert v.pending == null : "Duplicate pre-draw";
            var listener = new OneShotPreDrawListener();
            listener.view = v;
            v.pending = r;
            return listener;
        }
        void removeListener() { view.pending = null; }
    }
    static class View {
        Runnable pending;
        Object parent;
        boolean attached = true;
        int width = 500;
        Object getParent() { return parent; }
        void tick() { Runnable r = pending; pending = null; r.run(); }
        boolean isAttachedToWindow() { return attached; }
        int getWidth() { return width; }
        int getHeight() { return 400; }
        float alpha = 1, x, y;
        float getAlpha() { return alpha; }
        float getTranslationX() { return x; }
        float getTranslationY() { return y; }
        float getScaleX() { return 1; }
        float getScaleY() { return 1; }
        float getRotation() { return 0; }
        float getRotationX() { return 0; }
        float getRotationY() { return 0; }
        void setAlpha(float a) { alpha = a; }
        void setTranslationX(float a) { x = a; }
        void setTranslationY(float a) { y = a; }
        void setScaleX(float a) {}
        void setScaleY(float a) {}
        void setRotation(float a) {}
        void setRotationX(float a) {}
        void setRotationY(float a) {}
    }
    static class ChatMessageCell extends View {
        MessageObject m = new MessageObject();
        boolean nativeTransition;
        MessageObject getMessageObject() { return m; }
        boolean controls = true;
        boolean hasMessageControls() { return controls; }
        boolean hasNativeMessageTransition() { return nativeTransition; }
        void invalidateOutbounds() {}
    }
    interface TimeInterpolator {}
    static class DecelerateInterpolator implements TimeInterpolator {}
    static class AccelerateDecelerateInterpolator implements TimeInterpolator {}
    static class OvershootInterpolator implements TimeInterpolator { OvershootInterpolator(float f) {} }
    static class AnimatorListenerAdapter { public void onAnimationEnd(Animator animator) {} }
    static class Animator {
        static Animator last;
        AnimatorListenerAdapter listener;
        boolean ended;
        void addListener(AnimatorListenerAdapter l) { listener = l; }
        void start() { last = this; }
        void end() { ended = true; listener.onAnimationEnd(this); }
        TimeInterpolator interpolator;
        void setInterpolator(TimeInterpolator t) { interpolator = t; }
        void setDuration(int d) {}
    }
    static class ObjectAnimator extends Animator {
        String property;
        static ObjectAnimator ofFloat(View v, String prop, float... values) {
            ObjectAnimator a = new ObjectAnimator();
            a.property = prop;
            return a;
        }
        void addUpdateListener(java.util.function.Consumer<Animator> cb) {}
    }
    static class AnimatorSet extends Animator {
        List<Animator> nodes;
        void playTogether(List<Animator> anims) { nodes = anims; }
        void playTogether(Animator... anims) { nodes = Arrays.asList(anims); }
        void playSequentially(Animator... anims) { nodes = Arrays.asList(anims); }
        void verifyAlpha(boolean spring) {
            spring |= interpolator instanceof OvershootInterpolator;
            for (Animator node : nodes) {
                if (node instanceof AnimatorSet group) group.verifyAlpha(spring);
                else if (((ObjectAnimator)node).property.equals("alpha")) {
                    assert !spring && !(node.interpolator instanceof OvershootInterpolator);
                }
            }
        }
    }
    BODY
    public static void main(String[] args) {
        ChatMessageCell v = new ChatMessageCell();
        HeartGramPrefs.saver = true;
        MessageAnimations.onAttachMessage(v);
        assert v.pending == null : "Battery saver must skip new attachment effects";
        HeartGramPrefs.saver = false;
        MessageAnimations.onAttachMessage(v);
        HeartGramPrefs.saver = true;
        v.tick();
        assert Animator.last == null : "Savings activated before delayed effect";
        HeartGramPrefs.saver = false;
        MessageAnimations.onAttachMessage(v);
        MessageAnimations.onDetach(v);
        assert v.pending == null;
        MessageAnimations.onAttachMessage(v);
        v.m = new MessageObject();
        v.tick();
        assert Animator.last == null : "Delayed animation survived rebind";
        v.nativeTransition = true;
        MessageAnimations.onAttachMessage(v);
        v.tick();
        assert Animator.last == null : "Interrupted native transition";
        v.nativeTransition = false;
        v.x = 53; v.alpha = .6f;
        MessageAnimations.onAttachMessage(v);
        v.tick();
        MessageAnimations.onDetach(v);
        assert Animator.last == null && v.x == 53 && v.alpha == .6f : "Reset an unrelated swipe or fade";
        v.x = 0; v.alpha = 1;
        MessageAnimations.onAttachMessage(v);
        v.tick();
        assert ((ObjectAnimator) Animator.last).property.equals("translationY") : "Keyboard should never fade";
        MessageAnimations.onDetach(v);
        assert Animator.last.ended;
        v.y = 0; // the animator stub doesn't apply the final translation
        Animator.last = null;
        for (int i=0; i<1000; i++) {
            MessageAnimations.onAttachMessage(v);
            assert v.pending == null : "An already seen message scheduled pre-draw";
        }
        assert Animator.last == null : "Duplicate animation";
        v.m.dialog++;
        MessageAnimations.onAttachMessage(v);
        v.tick();
        assert Animator.last != null : "Same id in a different chat";
        MessageAnimations.onDetach(v);
        Animator.last = null;
        v.y = 0;
        v.m.currentAccount++;
        MessageAnimations.onAttachMessage(v);
        v.tick();
        assert Animator.last != null : "Same id in a different account";
        MessageAnimations.onDetach(v);
        Animator.last = null;
        ChatMessageCell msg = new ChatMessageCell();
        msg.m.dialog = 123;
        msg.controls = false;
        msg.parent = new ThemePreviewMessagesCell();
        MessageAnimations.onAttachMessage(msg);
        assert msg.pending == null : "Settings preview replayed the entry effect";
        msg.parent = null;
        msg.width = 0;
        MessageAnimations.onAttachMessage(msg);
        msg.tick();
        assert msg.pending == null && Animator.last == null && msg.alpha == 1;
        MessageAnimations.onAttachMessage(msg);
        MessageAnimations.onAttachMessage(msg);
        msg.width = 100;
        msg.tick();
        assert msg.alpha == .05f && Animator.last instanceof AnimatorSet : "Opaque first frame";
        ((AnimatorSet) Animator.last).verifyAlpha(false);
        MessageAnimations.onDetach(msg);
        View service = new View();
        MessageObject pin = new MessageObject();
        pin.dialog = 123456;
        MessageAnimations.onAttachPin(service, pin);
        service.tick();
        assert service.alpha < 1 && ((ObjectAnimator) Animator.last).property.equals("alpha");
        MessageAnimations.onDetach(service);
        Animator previous = Animator.last;
        View second = new View();
        MessageAnimations.onAttachPin(second, pin);
        assert second.pending == null;
        assert Animator.last == previous && second.alpha == 1 : "Replayed pin on chat re-entry";
        SharedPreferences.replay = true;
        MessageAnimations.onAttachPin(second, pin);
        second.tick();
        assert Animator.last != previous;
        MessageAnimations.onDetach(second);
        SharedPreferences.replay = false;
        ChatMessageCell sent = new ChatMessageCell();
        sent.m.id = -1;
        MessageAnimations.onAttachMessage(sent);
        sent.m.id = 99;
        sent.tick();
        MessageAnimations.onDetach(sent);
        MessageAnimations.onAttachMessage(sent);
        assert sent.pending == null : "Lost the ID assigned while laying out the message";
        sent.m.id = -1;
        MessageAnimations.onAttachMessage(sent);
        assert sent.pending != null : "Stored a stale local ID";
        MessageAnimations.onDetach(sent);
        View date = new View();
        MessageAnimations.onAttachDate(date);
        date.tick();
        assert date.alpha < 1 && Animator.last instanceof AnimatorSet && !Animator.last.ended;
        ((AnimatorSet) Animator.last).verifyAlpha(false);
        MessageAnimations.onDetach(date);
        assert Animator.last.ended : "Detached service cell kept animating";
    }
}
""".replace("BODY", body))


def test_bot_button_press_cancel_rebind_and_pinned_hit_bounds(tmp_path):
    source = (JAVA / "org/telegram/ui/Cells/ChatMessageBotButtons.java").read_text()
    body = source[source.index("private Runnable pendingLongPress;"):source.index("void drawButtons(")]
    body = body.replace("app.heartgram.tiles.ChatTiles", "ChatTiles")
    run_java(tmp_path, """
import java.util.*;
class Regression {
    static int dp(int n) { return n; }
    static int getString(int n) { return n; }
    static class R { static class string { static int MessageScheduledBotAction; } }
    static class Toast {
        static int LENGTH_LONG;
        static Toast makeText(int a, int b, int c) { return new Toast(); }
        void show() {}
    }
    static class ViewConfiguration { static int getLongPressTimeout() { return 500; } }
    static class StateSet { static int NOTHING = 0; }
    static class SoundEffectConstants { static int CLICK; }
    static class ChatTiles {
        static boolean menus() { return true; }
        static int rippleColor(int text, int color) { return 42; }
    }
    static class Theme {
        static int key_chat_serviceBackgroundSelector, key_chat_compact_botButtonText, key_chat_serviceText;
        static Selector createRadSelectorDrawable(int color, int a, int b) {
            assert color == 42;
            return new Selector();
        }
    }
    static class Selector {
        int state;
        void setCallback(Cell cell) {}
        void setBounds(int l, int t, int r, int b) { assert l == 3 && t == 108; }
        void setHotspot(float x, float y) {}
        void setState(int state) { this.state = state; }
    }
    static class MotionEvent {
        static int ACTION_DOWN = 0, ACTION_UP = 1, ACTION_CANCEL = 3;
        int action;
        MotionEvent(int action) { this.action = action; }
        int getAction() { return action; }
    }
    static class BotButton {
        float x, width = 1;
        int y, height = 40;
        boolean isLocked, isSeparator, pressed;
        Object button = new Object(), buttonCustom;
        Selector selectorDrawable;
        void setPressed(boolean value) { pressed = value; }
    }
    static class Cell {
        ArrayList<BotButton> botButtons = new ArrayList<>();
        int pressedBotButton = -1, layoutHeight = 100, pressedState = 1, backgroundDrawableLeft;
        int deltaLeft = 2, deltaBottom = 10, clicks, holds;
        boolean drawPinnedBottom = true, mediaBackground, animateBackgroundBoundsInner = true, scheduled;
        Cell currentMessageObject = this, transitionParams = this, delegate = this;
        Runnable pending;
        boolean isOutOwner() { return false; }
        boolean isCompactLayout() { return false; }
        boolean isAttachedToWindow() { return true; }
        int getContext() { return 0; }
        int getMeasuredWidth() { return 100; }
        int getWidthForButtons() { return 100; }
        int getCompactLeft() { return 0; }
        int getEventX(MotionEvent e) { return 4; }
        int getEventY(MotionEvent e) { return 145; }
        int getThemedColor(int c) { return c; }
        void invalidateOutbounds() {}
        void cancelCheckLongPress() {}
        void playSoundEffect(int i) {}
        void postDelayed(Runnable r, int d) { assert pending == null; pending = r; }
        void removeCallbacks(Runnable r) { assert r == pending; pending = null; }
        void didLongPressCustomBotButton(Cell c, Object b) { holds++; }
        void didLongPressBotButton(Cell c, Object b) { holds++; }
        void didPressCustomBotButton(Cell c, Object b) { clicks++; }
        void didPressBotButton(Cell c, Object b) { clicks++; }
    }
    final Cell cell = new Cell();
    BODY
    public static void main(String[] args) {
        Regression keyboard = new Regression();
        Cell c = keyboard.cell;
        BotButton b = new BotButton();
        c.botButtons.add(b);
        MotionEvent down = new MotionEvent(0);
        assert keyboard.checkMotionEvent(down) && b.pressed && b.selectorDrawable.state == 1;
        keyboard.checkMotionEvent(new MotionEvent(3));
        assert c.pending == null && !b.pressed && c.clicks == 0;
        assert keyboard.checkMotionEvent(down);
        keyboard.checkMotionEvent(new MotionEvent(1));
        assert c.pending == null && c.clicks == 1 && !b.pressed && b.selectorDrawable.state == 0;
        assert keyboard.checkMotionEvent(down);
        c.pending.run();
        keyboard.checkMotionEvent(new MotionEvent(1));
        assert c.holds == 1 && c.clicks == 1;
        c.pending = null;
        assert keyboard.checkMotionEvent(down);
        c.botButtons.set(0, new BotButton());
        c.pending.run();
        assert c.holds == 1 : "Fired a long press on a rebound button";
    }
}
""".replace("BODY", body))


def test_md3_inset_ripple_follows_press_and_restores_grouped_corners(tmp_path):
    tiles = (JAVA / "app/heartgram/tiles/ChatTiles.java").read_text()
    ripple = tiles[tiles.index("public static final class MenuRipple"):tiles.index("private static final class Shape")]
    ui = (JAVA / "app/exteraless/utils/UIUtil.java").read_text()
    update = ui[ui.index("final Consumer<Float> updateRipple"):ui.index("ScaleStateListAnimator.apply(")]
    run_java(tmp_path, """
import java.util.function.Consumer;
class Regression {
    static class Drawable {}
    static class InsetDrawable extends Drawable {
        Drawable child;
        InsetDrawable(Drawable d, int l, int t, int r, int b) { child = d; }
        Drawable getDrawable() { return child; }
    }
    static class AndroidUtilities {
        static float density = 1;
        static int dp(float value) { return Math.round(value); }
    }
    static class Theme {
        static class RippleRadMaskDrawable extends Drawable {
            float upper, lower, pad;
            void setRadius(float a, float b) { upper = a; lower = b; }
            void setPadding(float l, float t, float r, float b) { pad = t; }
        }
        static Drawable createRadSelectorDrawable(int c, int t, int b) { return new RippleDrawableSafe(); }
    }
    static class RippleDrawableSafe extends Drawable { Drawable mask = new Theme.RippleRadMaskDrawable(); }
    static class View {
        Drawable bg;
        Drawable getBackground() { return bg; }
        int getWidth() { return 200; }
        int getHeight() { return 40; }
    }
    RIPPLE
    public static void main(String[] args) {
        final View view = new View();
        final float effectiveScale = .04f, selectorRad = 12f, RIPPLE_PRESS_GAP = 4;
        final boolean top = true, bottom = false;
        final int basePadding = 3;
        UPDATE
        for (int i = 0; i < 4; i++) {
            MenuRipple tile = new MenuRipple(0, 6, (i & 1) != 0, (i & 2) != 0);
            view.bg = tile;
            Theme.RippleRadMaskDrawable m = (Theme.RippleRadMaskDrawable)
                    ((RippleDrawableSafe) tile.getDrawable()).mask;
            updateRipple.accept(1f);
            assert m.upper == m.lower && m.upper > 16 && m.pad > 0;
            updateRipple.accept(0f);
            assert m.upper == ((i & 1) == 0 ? 6 : 16);
            assert m.lower == ((i & 2) == 0 ? 6 : 16) && m.pad == 0;
        }
        view.bg = new RippleDrawableSafe();
        updateRipple.accept(0f);
        assert ((Theme.RippleRadMaskDrawable) ((RippleDrawableSafe) view.bg).mask).upper == 12;
    }
}
""".replace("RIPPLE\n", ripple + "\n").replace("UPDATE", update.replace("app.heartgram.tiles.ChatTiles.", "")
        .replace("org.telegram.ui.Cells.", "")))


def particle_clock():
    source = (JAVA / "app/exteraless/appearance/ViewFrameClock.java").read_text(encoding="utf-8")
    return "static " + source[source.index("public final class ViewFrameClock"):]


def test_snow_reuses_one_batch_and_one_wakeup_for_duplicate_draws(tmp_path):
    source=(JAVA / "org/telegram/ui/Components/SnowflakesEffect.java").read_text()
    draw=source[source.index("    public void onDraw(View parent, Canvas canvas, boolean explicitlyEnabled, boolean overVideo)"):
                source.index("    private void updateBatch()")]
    snow = "static " + source[source.index("public class SnowflakesEffect"):source.index("    private static Bitmap createParticlesBitmap")]
    fireworks = (JAVA / "org/telegram/ui/Components/FireworksEffect.java").read_text()
    fireworks = "static " + fireworks[fireworks.index("public class FireworksEffect"):]
    run_java(tmp_path, """
import java.util.Arrays;
import java.util.Random;
class Regression {
    static long now;
    static class SystemClock { static long uptimeMillis(){return now+3;} }
    static int dp(float v){return Math.round(v);}
    static class Interpolator {float getInterpolation(float f){return f;}}
    static class AndroidUtilities {
        static float screenRefreshRate;
        static int statusBarHeight=24;
        static int dp(float v){return Math.round(v);}
        static Interpolator accelerateInterpolator=new Interpolator(),decelerateInterpolator=new Interpolator();
    }
    CLOCK
    static class LiteMode {
        static int FLAG_CHAT_BACKGROUND;
        static boolean full=true;
        static boolean isEnabled(int key) {return full;}
    }
    static class View {
        static int VISIBLE=0;
        int wakeups;
        boolean shown=true;
        Runnable task;
        long due;
        boolean isShown(){return shown;}
        int getWindowVisibility(){return VISIBLE;}
        int getMeasuredWidth(){return 400;}
        int getMeasuredHeight(){return 96;}
        long getDrawingTime(){return now;}
        void invalidate(){wakeups++;}
        void removeCallbacks(Runnable r){if(task == r)task=null;}
        void postOnAnimationDelayed(Runnable r,long delay){
            assert task==null && delay>=0;
            task=r;
            due=SystemClock.uptimeMillis()+delay;
        }
        void vsync(long t){
            now=t;
            if(task != null && due<=now){
                Runnable r=task;
                task=null;
                r.run();
            }
        }
    }
    static class Bitmap {
        static class Config {static int ARGB_8888;}
        static Bitmap createBitmap(int w,int h,int config){return new Bitmap();}
    }
    static class Paint {
        static int ANTI_ALIAS_FLAG;
        static class Cap {static int ROUND;}
        static class Style {static int STROKE;}
        Paint(){} Paint(int flags){}
        void setStrokeWidth(float w){} void setStrokeCap(int c){} void setStyle(int s){}
        void setAlpha(int a){} void setColor(int c){}
    }
    static class Canvas {
        Canvas(){} Canvas(Bitmap b){}
        void save(){} void restore(){} void scale(float a,float b,float x,float y){}
        void drawPoint(float x,float y,Paint p){}
        void drawCircle(float x,float y,float r,Paint p){}
        void drawBitmap(Bitmap b,float x,float y,Paint p){}
    }
    static class Theme {static int key_actionBarDefaultTitle; static int getColor(int k){return -1;}}
    static class ColorUtils {static int setAlphaComponent(int c,int a){return c;}}
    static class Utilities {static float clamp01(float a){return Math.min(1,Math.max(0,a));}}
    static class BatchParticlesDrawHelper {
        static int draws;
        static boolean enabled;
        static boolean isAvailable(){return enabled;}
        static Paint createBatchParticlesPaint(Bitmap b){return new Paint();}
        static class BatchParticlesBuffer {
            final int size;
            BatchParticlesBuffer(int n){size=n;}
            void fillParticleTextureCords(float a,float b,float c,float d){}
            void setParticleColor(int i,int color){assert i<size;}
            void setParticleVertexCords(int i,float a,float b,float c,float d){assert i<size;}
            void setParticleTextureCords(int i,float a,float b,float c,float d){assert i<size;}
        }
        static void draw(Canvas c, Object b, int n, Object p) {draws++;}
    }
    SNOW_BODY
        private static Bitmap createParticlesBitmap(boolean full){return new Bitmap();}
    }
    FIREWORKS_BODY
    static class Particle {void draw(Canvas c){}}
    Particle[] particles=new Particle[0];
    int amount=100,appliedAmount=100,count;
    Object batchParticlesBuffer=new Object(),batchParticlesPaint;
    ViewFrameClock clock=new ViewFrameClock();
    long lastAnimationTime=-1;
    int batchColor,color=1,batchCount=1,updates,packed;
    long lastDelta;
    void updateParticles(long dt){assert dt>=0 && dt<=64;lastDelta=dt;updates++;}
    void emit(View v,boolean full,boolean video,int fps,long dt){}
    void updateColors(){}
    void updateBatch(){batchColor=color; packed++;}
    DRAW
    public static void main(String[] args) {
        Canvas canvas=new Canvas();
        for (int hz : new int[]{60,90,120}) for(int fps : new int[]{20,30,60}) {
            LiteMode.full=fps!=20;
            AndroidUtilities.screenRefreshRate=hz;
            int stride=Math.round(hz/(float)fps);
            var snow=new Regression();
            View parent=new View();
            BatchParticlesDrawHelper.draws=0;
            for(int i=0;i<10*hz;i++) {
                parent.vsync(i*1000L/hz);
                snow.onDraw(parent,canvas,true,fps!=60);
                snow.onDraw(parent,canvas,true,fps!=60);
                assert snow.updates==i/stride+1 && snow.packed==snow.updates;
            }
            assert BatchParticlesDrawHelper.draws==20*hz;
            assert parent.wakeups==snow.updates-1;
            snow.color++;
            snow.onDraw(parent,canvas,true,fps!=60);
            assert snow.packed==snow.updates+1;
            int updated=snow.updates;
            parent.shown=false;
            parent.vsync(12000);
            snow.onDraw(parent,canvas,true,true);
            assert parent.task==null && snow.updates==updated && parent.wakeups==updated-1;
            parent.shown=true;
            LiteMode.full=false;
            snow.onDraw(parent,canvas,false,false);
            assert parent.task==null && snow.updates==updated;
            snow.onDraw(parent,canvas,true,true);
            assert snow.updates==updated+1 && snow.lastDelta==0;
            snow.clock.stop();
            assert parent.task == null;
            snow.onDraw(parent,canvas,true,true);
            assert snow.updates==updated+2 && parent.task != null;
        }
        AndroidUtilities.screenRefreshRate=120;
        LiteMode.full=true;
        for(boolean batch : new boolean[]{true,false}){
            BatchParticlesDrawHelper.enabled=batch;
            View wall=new View(),bar=new View();
            var snow=new SnowflakesEffect(1);
            var sparks=new FireworksEffect();
            snow.random.setSeed(7);
            sparks.random.setSeed(19);
            now=0;
            snow.setMotion(80,250);
            snow.onDraw(wall,canvas,true,false);
            assert snow.count==600 && snow.angle==60 && snow.amount==200;
            for(int i=0;i<snow.count;i++)assert snow.particles[i].vx>0 && snow.particles[i].vy>0;
            snow.setMotion(-60,25);
            for(int i=0;i<snow.count;i++)assert snow.particles[i].vx<0 && snow.particles[i].vy>0;
            snow.onDraw(wall,canvas,true,false);
            assert snow.count==75;
            sparks.setMotion(60,200);
            for(int i=1;i<=360;i++){
                wall.vsync(i*1000L/120);
                bar.vsync(i*1000L/120);
                snow.onDraw(wall,canvas,true,false);
                sparks.onDraw(bar,canvas);
                int n=sparks.count;
                float age=n==0?0:sparks.sparks[0].age;
                sparks.onDraw(bar,canvas);
                assert n==sparks.count && (n==0||age==sparks.sparks[0].age);
                assert snow.count<=75 && sparks.count<=300;
            }
            assert sparks.count>150 && sparks.windX>0;
            sparks.setMotion(-60,25);
            sparks.onDraw(bar,canvas);
            assert sparks.count<=37 && sparks.windX<0;
        }
    }
}
""".replace("CLOCK",particle_clock()).replace("DRAW",draw)
       .replace("SNOW_BODY",snow).replace("FIREWORKS_BODY",fireworks))


def test_seasonal_sliders_allow_every_integer(tmp_path):
    sheet = (JAVA / "app/exteraless/appearance/SeasonalEffectSheet.java").read_text()
    drag = next(line for line in sheet.splitlines() if "int number = min" in line)
    run_java(tmp_path, """
class Regression {
    static int value(int min, int max, float progress) {
        DRAG
        return number;
    }
    public static void main(String[] args) {
        for (int[] range : new int[][]{{-60,60},{25,200},{0,100}}) {
            int min = range[0], max = range[1];
            for (int n = min; n <= max; n++)
                assert value(min,max,(float)(n-min)/(max-min)) == n;
            assert value(min,max,-1f) == min && value(min,max,2f) == max;
        }
    }
}
""".replace("DRAG", drag))


def test_raindrop_fx_conserves_momentum_and_bounds_pool(tmp_path):
    source = Path("TMessagesProj/src/main/java/app/exteraless/appearance/RaindropSimulation.java").read_text()
    run_java(tmp_path, source[source.index("import java.util.Random;"):] + """
class Regression {
    public static void main(String[] args) {
        RaindropSimulation sim = new RaindropSimulation();
        var a = sim.drops[0];
        var b = sim.drops[1];
        a.mass = 3; b.mass = 1;
        a.vy = 120; b.vx = 40;
        a.merge(b);
        assert a.mass == 4 && b.mass == 0 && a.vy == 90 && a.vx == 10;
        boolean trail = false;
        for (int i = 1; i < 1000; i++) {
            sim.update(33L * i, 2400, 5200, -1.7f, 200, 80);
            assert sim.count() <= 360;
            for (int j = 0; j < sim.count(); j++) {
                var drop = sim.drops[j];
                assert drop.mass >= 0 && Float.isFinite(drop.width() + drop.x + drop.y);
                trail |= drop.parent != 0;
            }
        }
        assert trail;
        float y = a.y;
        sim.update(33L * 999, 2400, 5200, -1.7f, 200, 80);
        assert a.y == y;
    }
}
""")


def test_seasonal_decorations_and_legacy_choices(tmp_path):
    appearance = JAVA / "app/exteraless/appearance"
    modes = (appearance / "SeasonalEffect.java").read_text(encoding="utf-8")
    modes = modes[modes.index("public enum SeasonalEffect"):]
    motion = (appearance / "SeasonalMotion.java").read_text(encoding="utf-8")
    motion = motion[motion.index("public final class SeasonalMotion"):]
    glass = (appearance / "GlassRain.java").read_text(encoding="utf-8")
    glass = glass[glass.index("final class GlassRain"):]
    renderer = (appearance / "SeasonalParticles.java").read_text(encoding="utf-8")
    renderer = renderer[renderer.index("public final class SeasonalParticles"):renderer.index("    private static Bitmap sprite")]
    run_java(tmp_path, """
import java.util.Calendar;
class Regression {
    static String tr(String ru, String en) { return en; }
    enum Perf {
        SEASONAL_WALLPAPER, SEASONAL_HEADER;
        Sample start() { return null; }
        static class Sample implements AutoCloseable { public void close() {} }
    }
    static class SystemClock {
        static long now;
        static long uptimeMillis() { return now; }
        static long elapsedRealtime() { return now; }
    }
    static class LiteMode {
        static int FLAG_CHAT_BACKGROUND;
        static boolean full = true;
        static boolean isEnabled(int flag) { return full; }
    }
    static class Theme { static boolean canStartHolidayAnimation() { return true; } }
    static class AndroidUtilities { static float density = 3, screenRefreshRate = 120; }
    static class SharedPreferences {
        interface OnSharedPreferenceChangeListener {
            void onSharedPreferenceChanged(SharedPreferences prefs, String key);
        }
        OnSharedPreferenceChangeListener listener;
        void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {
            assert listener == null;
            listener = l;
        }
        final java.util.Map<String, Integer> data = new java.util.HashMap<>();
        int reads;
        int getInt(String key, int fallback) { reads++; return data.getOrDefault(key, fallback); }
        Editor edit() { return new Editor(); }
        class Editor {
            final java.util.Map<String, Integer> changes = new java.util.HashMap<>();
            Editor putInt(String key, int value) { changes.put(key, value); return this; }
            void apply() {
                data.putAll(changes);
                if (listener != null) for (String key : changes.keySet())
                    listener.onSharedPreferenceChanged(SharedPreferences.this, key);
            }
        }
    }
    static class HeartGramPrefs {
        static final SharedPreferences store = new SharedPreferences();
        static SharedPreferences prefs() { return store; }
        static boolean weakDeviceMode() { return false; }
        static boolean reduceHeavyEffects() { return false; }
    }
    static class Bitmap {
        static int built;
        enum Config { ARGB_8888 }
        static Bitmap createBitmap(int[] pixels, int width, int height, Config config) {
            assert pixels.length == width * height && pixels[0] == 0;
            boolean bright = false, dark = false;
            for (int p : pixels) {
                bright |= (p >>> 24) > 200 && (p & 255) > 240;
                dark |= (p >>> 24) > 160 && (p & 255) < 60;
            }
            assert bright && dark;
            built++;
            return new Bitmap();
        }
    }
    static class RectF {
        float left, top;
        void set(float l, float t, float r, float b) {
            assert l < r && t < b && Float.isFinite(l+t+r+b);
            left = l; top = t;
        }
    }
    static class Paint {
        static int ANTI_ALIAS_FLAG, FILTER_BITMAP_FLAG;
        enum Cap { ROUND }
        Paint(int flags) {}
        void setAlpha(int a) { assert a > 0 && a <= 255; }
        void setColor(int color) {}
        void setStrokeCap(Cap cap) {}
        void setStrokeWidth(float width) { assert width > 0; }
    }
    static class Matrix {
        float x, y;
        void setValues(float[] m) {
            x = m[2] + 24 * (m[0] + m[1]);
            y = m[5] + 24 * (m[3] + m[4]);
            assert m.length == 9 && m[8] == 1;
            for (float x : m) assert Float.isFinite(x);
            assert m[0]*m[4] - m[1]*m[3] > 0;
        }
    }
    static class Canvas {
        int draws;
        void drawBitmap(Bitmap b, Matrix m, Paint p) { assert b != null && m != null; draws++; }
        float firstX;
        void drawBitmap(Bitmap b, Object src, RectF bounds, Paint p) {
            assert b != null;
            if (draws++ == 0) firstX = bounds.left;
        }
        void save() {}
        void translate(float x, float y) {}
        void restore() {}
        int batches, drops;
        float[] firstLayer;
        float[][] planes = new float[5][];
        int[] counts = new int[5];
        void nextFrame() { batches = drops = 0; }
        void drawLines(float[] lines, int offset, int used, Paint stroke) {
            assert offset == 0 && used > 0 && used <= lines.length && used % 4 == 0;
            for (int i = 0; i < used; i++) assert Float.isFinite(lines[i]);
            if (batches == 0) firstLayer = lines;
            if (batches < 3) drops += used / 4;
            planes[batches] = lines;
            counts[batches++] = used;
        }
    }
    static class View {
        static final int VISIBLE = 0;
        int wakeups;
        boolean shown = true;
        boolean isShown() {return shown;}
        int getWindowVisibility() {return VISIBLE;}
        int getWidth() {return 1080;}
        int getHeight() {return 2400;}
        Runnable pending;
        long due;
        long getDrawingTime() {return SystemClock.now;}
        void invalidate() {wakeups++;}
        void removeCallbacks(Runnable r) {if (pending == r) pending = null;}
        void postOnAnimationDelayed(Runnable task, long delay) {
            assert pending == null && delay >= 0;
            pending = task;
            due = SystemClock.now + delay;
        }
        void vsync(long now) {
            SystemClock.now = now;
            if (pending != null && due <= now) {
                Runnable task = pending;
                pending = null;
                task.run();
            }
        }
    }
    static class SnowflakesEffect {
        SnowflakesEffect(int type) {}
        void setForcedColor(int color) {}
        void setMotion(int angle, int amount) {}
        void onDraw(View v, Canvas c, boolean explicit, boolean video) {}
    }
    MODES
    static MOTION
    CLOCK
    static GLASS_BODY
    static RENDERER
        static int built;
        private static Bitmap sprite(SeasonalEffect kind, int variant) { built++; return new Bitmap(); }
    }
    static void checkMotionSettings() {
        SharedPreferences store = HeartGramPrefs.prefs();
        SharedPreferences.Editor editor = store.edit();
        for (SeasonalMotion.Zone zone : SeasonalMotion.Zone.values()) {
            SeasonalMotion initial = SeasonalMotion.get(zone, SeasonalEffect.RAIN);
            assert initial.angle == 10 && initial.amount == 100 && initial.spread == 80;
            int i = zone.ordinal();
            new SeasonalMotion(-45 + 45*i, 50 + 50*i, 50*i).write(editor, zone, SeasonalEffect.RAIN);
            new SeasonalMotion(12, 125, 23).write(editor, zone, SeasonalEffect.GLASS);
            new SeasonalMotion(90, 300, 10).write(editor, zone, SeasonalEffect.LEAVES);
        }
        editor.apply();
        for (SeasonalMotion.Zone zone : SeasonalMotion.Zone.values()) {
            int i = zone.ordinal();
            SeasonalMotion rain = SeasonalMotion.get(zone, SeasonalEffect.RAIN);
            assert rain.angle == -45 + 45*i && rain.amount == 50 + 50*i && rain.spread == 50*i;
            SeasonalMotion glass = SeasonalMotion.get(zone, SeasonalEffect.GLASS);
            assert glass.angle == 12 && glass.amount == 125 && glass.spread == 23;
            SeasonalMotion leaves = SeasonalMotion.get(zone, SeasonalEffect.LEAVES);
            assert leaves.angle == 60 && leaves.amount == 200 && leaves.spread == 80;
            int reads = store.reads;
            SeasonalParticles effect = SeasonalParticles.obtain(null, SeasonalEffect.RAIN,
                    zone == SeasonalMotion.Zone.WALLPAPER, zone != SeasonalMotion.Zone.HEADER);
            effect.draw(new View(), new Canvas(), true, false);
            assert effect.motion == rain && store.reads == reads;
        }
    }
    static Canvas window(boolean full, boolean video, boolean wallpaper, int amount, int angle, int spread, long now) {
        LiteMode.full = full;
        View v = new View();
        Canvas c = new Canvas();
        v.vsync(now);
        SeasonalParticles effect = SeasonalParticles.obtain(null, SeasonalEffect.GLASS, wallpaper, true);
        int[] lenses = {0};
        effect.setRefraction((canvas, x, y, rx, ry, alpha) -> {
            assert rx > 0 && ry > 0 && alpha >= 0 && alpha <= 255;
            lenses[0]++;
        });
        effect.draw(v, c, true, video, new SeasonalMotion(angle, amount, spread));
        if (video || !full) assert lenses[0] == 0;
        else if (wallpaper && amount >= 100) assert lenses[0] > 0;
        assert c.draws > 0 && c.batches == 2;
        return c;
    }
    static void checkGlass() {
        long now = 90L * 24 * 3600 * 1000;
        LiteMode.full = true;
        SeasonalParticles fx = SeasonalParticles.obtain(null, SeasonalEffect.GLASS, true, true);
        int[] calls = {0};
        fx.setGlassRenderer((host, canvas, time, motion, advance) -> { calls[0]++; return true; });
        View host = new View();
        host.vsync(now);
        Canvas live = new Canvas();
        fx.draw(host, live, true, true, new SeasonalMotion(0,100,80));
        assert calls[0] == 1 && live.draws == 0;
        Canvas a = window(true,false,true,100,0,80,now);
        Canvas b = window(true,false,true,100,0,80,now);
        assert a.draws == b.draws && a.firstX == b.firstX;
        assert java.util.Arrays.equals(a.firstLayer, b.firstLayer);
        assert a.firstLayer[1] != window(true,false,true,100,0,80,now+60).firstLayer[1];
        assert a.firstX != window(true,false,true,100,0,0,now).firstX;
        assert a.draws > window(false,false,true,100,0,80,now).draws;
        assert a.draws > window(true,true,true,100,0,80,now).draws;
        assert a.draws > window(true,false,true,25,0,80,now).draws;
        for (int sign : new int[]{-1,1}) {
            Canvas peak = window(true,false,true,200,sign*60,100,now);
            assert peak.draws > a.draws && peak.draws <= 260;
            assert (peak.firstLayer[0] - peak.firstLayer[2]) * sign > 0;
            assert window(true,false,false,200,sign*60,100,now).draws <= 78;
        }
        assert Bitmap.built == 9;
        window(true,false,true,100,0,80,now+120);
        assert Bitmap.built == 9;
    }
    static void checkRainContinuity() {
        AndroidUtilities.screenRefreshRate = 120;
        LiteMode.full = true;
        View v = new View();
        Canvas a = new Canvas(), b = new Canvas();
        SeasonalMotion m = new SeasonalMotion(25, 100, 80);
        SeasonalParticles oldChat = SeasonalParticles.obtain(null, SeasonalEffect.RAIN, true, true);
        long now = 90L * 24 * 3600 * 1000;
        v.vsync(now);
        oldChat.draw(v, a, true, false, m);
        float[][] first = new float[5][];
        for (int i=0; i<5; ++i) first[i] = a.planes[i].clone();
        v.vsync(now + 17);
        a.nextFrame();
        oldChat.draw(v, a, true, false, m);
        View other = new View();
        SeasonalParticles newChat = SeasonalParticles.obtain(null, SeasonalEffect.RAIN, true, true);
        newChat.draw(other, b, true, false, m);
        assert a.batches == 5 && b.batches == 5;
        float lastSpeed = 0, lastLength = 0;
        for (int l=0; l<5; ++l) {
            assert java.util.Arrays.equals(a.planes[l], b.planes[l]) && a.counts[l] == b.counts[l];
            if (l >= 3) {
                int parent = l - 2;
                assert a.counts[l] == a.counts[parent];
                for (int i=0; i<a.counts[l]; i+=4) {
                    assert a.planes[l][i+2] == a.planes[parent][i+2] && a.planes[l][i+3] == a.planes[parent][i+3];
                    assert a.planes[l][i+1] > a.planes[parent][i+1] && a.planes[l][i+1] < a.planes[l][i+3];
                }
                continue;
            }
            int measured = 0;
            float totalSpeed = 0, length = 0;
            for (int i=0; i<a.counts[l]; i+=4) {
                float[] line = a.planes[l];
                float dx = line[i] - first[l][i], dy = line[i+1] - first[l][i+1];
                float streak = line[i+3] - line[i+1];
                length += streak;
                if (dy < 0 || Math.abs(dx) > 500) continue; // wrapped offscreen
                assert dy > 0 && Math.abs(dx/dy - (line[i+2]-line[i])/streak) < .003f;
                totalSpeed += dy / (.017f * AndroidUtilities.density);
                measured++;
            }
            assert measured >= a.counts[l] / 8;
            float speed = totalSpeed / measured;
            length /= a.counts[l] / 4;
            assert speed > lastSpeed && speed < 810 && length > lastLength;
            lastLength = length;
            lastSpeed = speed;
        }
        // A 1px height change must not pick unrelated trajectories.
        Canvas resized = new Canvas();
        SeasonalParticles.obtain(null, SeasonalEffect.RAIN, true, true)
            .draw(new View(){ int getHeight(){return 2399;} }, resized, true, false, m);
        for (int i=0; i<a.counts[0]; i+=4) {
            assert Math.abs(resized.firstLayer[i+1] - a.firstLayer[i+1]) < 2;
        }
        // Long absence, overlapping windows, no warm-up frames or backlog.
        v.vsync(now + 900000);
        a.nextFrame();
        oldChat.draw(v, a, true, false, m);
        b.nextFrame();
        SeasonalParticles.obtain(null, SeasonalEffect.RAIN, true, true).draw(new View(), b, true, false, m);
        assert java.util.Arrays.equals(a.firstLayer, b.firstLayer);
        for (boolean video : new boolean[]{true,false}) {
            LiteMode.full = video;
            Canvas reduced = new Canvas();
            SeasonalParticles.obtain(null, SeasonalEffect.RAIN, true, true).draw(new View(), reduced, true, video, m);
            assert reduced.batches == 3 && reduced.drops == (video ? 60 : 36);
        }
        LiteMode.full = true;
        for (int sign : new int[]{-1, 0, 1}) {
            SeasonalMotion extreme = new SeasonalMotion(60*sign, 200, 100);
            Canvas sample = new Canvas();
            SeasonalParticles rain = SeasonalParticles.obtain(null, SeasonalEffect.RAIN, true, true);
            View tablet = new View() { int getWidth(){return 2400;} int getHeight(){return 3200;} };
            float min = 5, max = -5;
            for (int tick=0; tick<300; ++tick) {
                tablet.vsync(now + 1000000 + tick * 20);
                sample.nextFrame();
                rain.draw(tablet, sample, true, false, extreme);
                assert sample.drops == 192 && sample.batches == 5;
                float[] line = sample.firstLayer;
                float slope = (line[2]-line[0])/(line[3]-line[1]);
                assert Math.signum(slope) == sign && Math.abs(slope-extreme.slope) < .12f;
                min = Math.min(min, slope);
                max = Math.max(max, slope);
            }
            if (sign != 0) assert max-min > .05f;
        }
    }
    static void checkRain() {
        LiteMode.full = true;
        View v = new View();
        Canvas c = new Canvas();
        SeasonalParticles rain = SeasonalParticles.obtain(null, SeasonalEffect.RAIN, true, true);
        SeasonalMotion clustered = new SeasonalMotion(0, 100, 0);
        v.vsync(0);
        rain.draw(v, c, true, false, clustered);
        int base = c.drops;
        float[] points = c.firstLayer;
        assert c.batches == 5 && base == 72 && Math.abs(points[0] - points[4]) <= 12 * AndroidUtilities.density;
        float[] first = points.clone();
        c.nextFrame();
        rain.draw(v, c, true, false, clustered);
        assert c.batches == 5 && c.firstLayer == points && java.util.Arrays.equals(first, points);
        v.vsync(40);
        c.nextFrame();
        rain.draw(v, c, true, false, clustered);
        assert v.wakeups == 1 && !java.util.Arrays.equals(first, points);
        // A live adjustment must take effect even if the frame time hasn't changed.
        c.nextFrame();
        rain.draw(v, c, true, false, new SeasonalMotion(0, 100, 100));
        float widestGap = 0;
        for (int i=0; i+4<c.counts[0]; i+=12)
            widestGap = Math.max(widestGap, Math.abs(c.firstLayer[i] - c.firstLayer[i+4]));
        assert c.drops == base && widestGap > v.getWidth() / 4;
        for (int sign : new int[]{-1, 1}) {
            int amount = sign < 0 ? 200 : 25;
            c.nextFrame();
            rain.draw(v, c, true, false, new SeasonalMotion(sign * 45, amount, 100));
            assert c.drops == Math.round(base * amount / 100f);
            float[] line = c.firstLayer;
            float dy = line[3] - line[1];
            assert dy > 0 && Math.abs((line[2] - line[0]) / dy - sign) < .01f;
        }
    }
    public static void main(String[] args) {
        assert SeasonalEffect.choice(true, 2) == SeasonalEffect.FIREWORKS;
        assert SeasonalEffect.choice(true, 3) == SeasonalEffect.OFF;
        assert SeasonalEffect.choice(false, 2) == SeasonalEffect.OFF;
        for (boolean header : new boolean[]{true, false}) {
            assert SeasonalEffect.choice(header, 0) == SeasonalEffect.HOLIDAYS;
            assert SeasonalEffect.choice(header, 1) == SeasonalEffect.SNOW;
            assert SeasonalEffect.choice(header, 999) == SeasonalEffect.OFF;
            String[] labels = SeasonalEffect.labels(header);
            for (int i = 0; i < labels.length; ++i) assert SeasonalEffect.choice(header, i).index(header) == i;
            int auto = header ? 7 : 6;
            assert SeasonalEffect.choice(header, auto) == SeasonalEffect.AUTO;
            assert labels.length == auto + 3 && labels[auto + 1].equals("Rain");
            assert SeasonalEffect.choice(header, auto + 2) == SeasonalEffect.GLASS;
            assert SeasonalEffect.choice(header, auto + 1) == SeasonalEffect.RAIN;
        }
        SeasonalEffect[] seasons = {SeasonalEffect.SNOW, SeasonalEffect.SAKURA,
                SeasonalEffect.FIREFLIES, SeasonalEffect.LEAVES};
        for (int i=0; i<12; ++i) assert SeasonalEffect.forMonth(i) == seasons[((i+1)%12)/3];
        assert SeasonalEffect.HOLIDAYS.backgroundEffect() == SeasonalEffect.SNOW;
        assert SeasonalEffect.AUTO.resolve() == SeasonalEffect.forMonth(Calendar.getInstance().get(Calendar.MONTH));
        LiteMode.full = false;
        assert SeasonalEffect.HOLIDAYS.backgroundEffect() == SeasonalEffect.OFF;
        assert SeasonalEffect.LEAVES.resolve() == SeasonalEffect.LEAVES;
        LiteMode.full = true;
        for (SeasonalEffect mode : seasons) {
            if (mode == SeasonalEffect.SNOW) continue;
            for (int hz : new int[]{60, 90, 120}) for (boolean full : new boolean[]{true, false}) {
                AndroidUtilities.screenRefreshRate = hz;
                LiteMode.full = full;
                View v = new View();
                Canvas c = new Canvas();
                SeasonalParticles effect = SeasonalParticles.obtain(null, mode, true, true);
                assert SeasonalParticles.obtain(effect, mode, true, true) == effect;
                int stride = Math.round(hz / (full ? 60f : 15f));
                for (int i=0; i<hz; ++i) {
                    v.vsync(i*1000L/hz);
                    // Video (20 fps), blur and scrolling can cause extra draws.
                    effect.draw(v, c, true, true);
                    effect.draw(v, c, true, true);
                    assert effect.last == (i / stride * stride)*1000L/hz;
                }
                assert v.wakeups == hz / stride - 1 && c.draws > 0;
                v.shown = false;
                v.vsync(5000);
                effect.draw(v, c, true, true);
                assert v.pending == null && v.wakeups == hz / stride - 1;
                v.shown = true;
                float before = effect.time;
                effect.draw(v, c, true, false);
                assert effect.time == before && v.pending != null;
                assert effect.count >= (full ? 20 : 12);
                // Across two minutes, no empty horizontal band or lane on video wallpaper.
                for (int tick=1;tick<=2000;tick++) {
                    v.vsync(5000 + tick * 60L);
                    effect.draw(v, c, true, true);
                    int columns=0, bands=0;
                    for (int k=0;k<effect.count;k++) {
                        Matrix m=effect.poses[k];
                        if(m.x>=0 && m.x<v.getWidth() && m.y>=0 && m.y<v.getHeight()){
                            columns |= 1 << (int)(m.x*4/v.getWidth());
                            bands |= 1 << (int)(m.y*2/v.getHeight());
                        }
                    }
                    assert columns==15 && bands==3 : mode+" tick="+tick;
                }
                SeasonalParticles.obtain(null, mode, false, false);
                assert SeasonalParticles.obtain(effect, SeasonalEffect.OFF, true, true) == null;
            }
        }
        checkMotionSettings();
        checkRain();
        checkRainContinuity();
        checkGlass();
        assert SeasonalParticles.built == 7;
    }
}
""".replace("MODES", modes).replace("MOTION", motion)
       .replace("CLOCK", particle_clock()).replace("GLASS_BODY", glass).replace("RENDERER", renderer))


def test_compact_theme_change_and_comment_layout_cache(tmp_path):
    source = (JAVA / "org/telegram/ui/Cells/ChatMessageCell.java").read_text(encoding="utf-8")
    paints = source[source.index("    private static TextPaint compactHeaderBoldPaint;"):
                    source.index("    private class CompactHeaderRow")]
    fields = source[source.index("    private StaticLayout compactCommentLayout;"):
                    source.index("    private Typeface compactCommentTypeface;") + len("    private Typeface compactCommentTypeface;")]
    start = source.index("final int maxWidth = getCompactContentWidth();", source.index("private String compactCommentText;"))
    cache = source[start:source.index("\n        }", start)+len("\n        }")]
    run_java(tmp_path, """
class Regression {
    static class Typeface {}
    static class Paint {static int ANTI_ALIAS_FLAG=1;}
    static class TextPaint {
        Typeface face;
        float size=16;
        TextPaint(int flags){}
        void setTypeface(Typeface next){face=next;}
        Typeface getTypeface(){return face;}
        void setTextSize(float next){size=next;}
        float getTextSize(){return size;}
    }
    static class Theme {
        static TextPaint chat_msgTextPaint=new TextPaint(1);
        static TextPaint chat_replyTextPaint=new TextPaint(1);
        static TextPaint chat_replyNamePaint=new TextPaint(1);
    }
    static final float COMPACT_REPLY_TEXT_SCALE=.75f;
    static int getCompactHeaderTextShrink(){return 1;}
    PAINTS
    record StaticLayout(int width, Typeface face, float size){}
    int width=320;
    int getCompactContentWidth(){return width;}
    StaticLayout makeCompactHeaderLine(String text, TextPaint p, int max){
        return new StaticLayout(max, p.face, p.size);
    }
    FIELDS
    StaticLayout measure(String text){
        updateCompactHeaderPaints();
        CACHE
        return compactCommentLayout;
    }
    public static void main(String[] args) {
        Regression row=new Regression();
        for(int i=0;i<2;++i){
            Typeface regular=new Typeface(), bold=new Typeface();
            Theme.chat_replyNamePaint.setTypeface(bold);
            Theme.chat_replyTextPaint.setTypeface(regular);
            StaticLayout layout=row.measure("Comments");
            assert layout.face()==regular && row.measure("Comments")==layout;
            assert compactHeaderTextPaint.face==regular && compactForwardTextPaint.face==regular;
            assert compactHeaderBoldPaint.face==bold && compactForwardBoldPaint.face==bold;
        }
        row.width=160;
        assert row.measure("Comments").width()==160;
        Theme.chat_replyTextPaint.setTextSize(21);
        StaticLayout larger=row.measure("Comments");
        assert larger.size()==20 && larger==row.measure("Comments");
        assert row.measure("Comment")!=larger;
    }
}
""".replace("PAINTS",paints).replace("FIELDS",fields).replace("CACHE",cache))


def test_emoji_row_press_during_expansion(tmp_path):
    # 13.5 renders animated emoji directly from each cell. There are no
    # DrawingInBackgroundLine holders to release when a row is rebound.
    source = (JAVA / "org/telegram/ui/Components/EmojiView.java").read_text(encoding="utf-8")
    grid = source.index("class EmojiGridView extends")
    start = source.index("private final OvershootInterpolator appearScaleInterpolator", grid)
    row = source[start:source.index("        @Override\n        public boolean dispatchTouchEvent", start)]
    run_java(tmp_path, """
class Regression {
    static class Canvas {
        int depth; float lastScale = 1;
        void save(){depth++;}
        void restore(){depth--;}
        void scale(float x,float y,int cx,int cy){assert x==y;lastScale=x;}
    }
    static class Rect {
        void set(int l,int t,int r,int b){}
        int centerX(){return 0;} int centerY(){return 0;}
    }
    static class AndroidUtilities {
        static Rect rectTmp2 = new Rect();
        static float cascade(float t,int p,int count,float stagger){return .5f;}
    }
    static class SystemClock {static long elapsedRealtime(){return 50;}}
    static class OvershootInterpolator {
        OvershootInterpolator(float f){} float getInterpolation(float x){return x;}
    }
    static class CubicBezierInterpolator {static OvershootInterpolator EASE_OUT = new OvershootInterpolator(0);}
    static class MathUtils {static float clamp(float x,int a,int b){return x;}}
    static class ImageReceiver {
        float alpha=.9f;
        float getAlpha(){return alpha;} void setAlpha(float a){alpha=a;}
    }
    static class AnimatedEmojiDrawable {
        ImageReceiver receiver=new ImageReceiver();
        float alpha=.6f, last;
        Object color;
        boolean fail;
        ImageReceiver getImageReceiver(){return receiver;}
        void setAlpha(int a){alpha=a/255f; if(receiver!=null)receiver.setAlpha(alpha);}
        void setBounds(Rect r){}
        Object getColorFilter(){return color;}
        void setColorFilter(Object c){color=c;}
        void draw(Canvas c){draw(c,AndroidUtilities.rectTmp2,alpha);}
        void draw(Canvas c,Rect r,float a){
            if(receiver==null)return;
            receiver.setAlpha(a);
            last=a;
            if(fail)throw new IllegalStateException();
        }
    }
    static class ImageViewEmoji {
        float pressedProgress;
        int position;
        int getWidth(){return 40;} int getHeight(){return 40;} int getMeasuredHeight(){return 40;}
        int getPaddingTop(){return 2;} int getPaddingLeft(){return 2;}
        int getPaddingRight(){return 2;} int getPaddingBottom(){return 2;}
    }
    long animateExpandStartTime=1;
    int animateExpandFromPosition=0, animateExpandToPosition=2;
    long animateExpandDuration(){return 100;} long animateExpandAppearDuration(){return 80;}
    int getChildAdapterPosition(ImageViewEmoji v){return v.position;}
    Object animatedEmojiTextColorFilter = new Object();
    ROW
    void test(){
        Canvas canvas=new Canvas();
        var d=new AnimatedEmojiDrawable();
        var cell=new ImageViewEmoji();
        cell.pressedProgress=.5f;
        drawAnimatedEmoji(canvas,cell,d);
        assert Math.abs(canvas.lastScale - .675f)<.001f && Math.abs(d.last-.5f)<.005f;
        assert canvas.depth==0 && d.alpha==.6f && d.receiver.alpha==.9f && d.color==null : "shared state leaked";
        cell.position=4;
        cell.pressedProgress=0;
        drawAnimatedEmoji(canvas,cell,d);
        assert d.last==1f && d.receiver.alpha==.9f && d.alpha==.6f;
        cell.pressedProgress=1;
        d.fail=true;
        try { drawAnimatedEmoji(canvas,cell,d); throw new AssertionError(); }
        catch(IllegalStateException expected){}
        assert canvas.depth==0 && d.alpha==.6f && d.receiver.alpha==.9f && d.color==null;
        d.receiver=null;
        drawAnimatedEmoji(canvas,cell,d);
        assert canvas.depth==0;
    }
    public static void main(String[] args){new Regression().test();}
}
""".replace("ROW", row))
