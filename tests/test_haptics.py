"""Exercise the actual Java profile resolver and gesture throttle against a recording Android view."""
from test_hg4_visuals import JAVA, run_fixture


def test_telegram_settings_tap_dispatch(tmp_path):
    source = (JAVA / "org/telegram/ui/Components/RecyclerListView.java").read_text()
    dispatch = source[source.index("    private static int checkState(View view)"):
                      source.index("    public boolean longClickItem(")]
    dispatch = dispatch.replace("org.telegram.ui.Cells.", "").replace("org.telegram.ui.SettingsActivity.", "")
    run_fixture(tmp_path, """
class Fixture {
    static class View {
        static int VISIBLE=0;
        boolean checked;
        int visibility;
        boolean isChecked(){return checked;}
        int getVisibility(){return visibility;}
        int getX(){return 0;}
        int getY(){return 0;}
    }
    static class TextCell extends View {View getCheckBox(){return this;}}
    static class TextCheckCell2 extends View {boolean hasCollapseArrow(){return true;}}
    static class TextCheckCell extends View {}
    static class CheckBoxCell extends View {}
    static class NotificationsCheckCell extends View {}
    static class SettingCell extends View {}
    static class AccountCell extends View {}
    static class SettingsSearchCell extends View {}
    static class TextSettingsCell extends View {}
    static class TextDetailCell extends View {}
    static class TextDetailSettingsCell extends View {}
    static class TextRightIconCell extends View {}
    static class CollapseTextCell extends View {}
    static class RadioButtonCell extends View {}
    static class DialogRadioCell extends View {}
    static class TextRadioCell extends View {}
    static class Haptics {
        enum Action {MENU_ITEM, LIST}
        static int menus,rows,switches;
        static void toggle(View v,boolean on){assert on;switches++;}
        static void tap(View v,Action a){if(a==Action.LIST) rows++; else menus++;}
    }
    Fixture onItemClickListener, onItemClickListenerExtended;
    void onItemClick(View v,int p,float... xy){if(p==1)v.checked=true;}
""" + dispatch + """
    public static void main(String[] args){
        Fixture f=new Fixture();
        f.dispatchTouchItemClick(new SettingCell(),0,0,0);
        f.onItemClickListener=f;
        f.clickItem(new SettingCell(),0);
        f.dispatchTouchItemClick(new View(),0,0,0);
        assert Haptics.rows==0 && Haptics.switches==0 && Haptics.menus==0;
        f.dispatchTouchItemClick(new SettingCell(),0,0,0);
        f.dispatchTouchItemClick(new TextCheckCell2(),0,0,0);
        TextCell row=new TextCell();
        row.visibility=8;
        f.dispatchTouchItemClick(row,0,0,0);
        f.onItemClickListener=null;
        f.onItemClickListenerExtended=f;
        f.dispatchTouchItemClick(new DialogRadioCell(),0,0,0);
        f.dispatchTouchItemClick(new NotificationsCheckCell(),1,0,0);
        f.dispatchTouchItemClick(new TextCell(),1,0,0);
        assert Haptics.rows==3 && Haptics.switches==2 && Haptics.menus==1;
    }
}
""")


def test_profiles_and_touch_only_feedback(tmp_path):
    haptics = (JAVA / "app/heartgram/Haptics.java").read_text(encoding="utf-8")
    body = haptics[haptics.index("public final class Haptics"):].replace("public final class", "static final class", 1)
    body = body.replace("org.telegram.messenger.AndroidUtilities.", "AndroidUtilities.")
    activity = (JAVA / "app/heartgram/settings/HapticsActivity.java").read_text(encoding="utf-8")
    picker = activity[activity.index("    private void showPreviewChoices("):activity.index("    private void choosePower(")]
    run_fixture(tmp_path, '''
import java.util.*;
import java.util.function.IntConsumer;

class Fixture {
    static class Build { static class VERSION { static int SDK_INT; } }
    static class SystemClock { static long now; static long uptimeMillis(){return now;} }
    static class HapticFeedbackConstants {
        static final int CLOCK_TICK=1, KEYBOARD_TAP=2, LONG_PRESS=3, CONTEXT_CLICK=4,
            TEXT_HANDLE_MOVE=5, CONFIRM=6, SEGMENT_TICK=7, SEGMENT_FREQUENT_TICK=8,
            TOGGLE_ON=9, TOGGLE_OFF=10, GESTURE_THRESHOLD_ACTIVATE=11, REJECT=6;
    }
    static class View {
        boolean allowed=true, system=true;
        boolean up, down, left, right;
        boolean canScrollVertically(int direction){return direction<0?up:down;}
        boolean canScrollHorizontally(int direction){return direction<0?left:right;}
        List<Integer> events=new ArrayList<>();
        boolean isHapticFeedbackEnabled(){return allowed;}
        void setHapticFeedbackEnabled(boolean enabled){allowed=enabled;}
        boolean performHapticFeedback(int type,int flags){assert flags==0;return performHapticFeedback(type);}
        boolean performHapticFeedback(int type){
            int sdk=Build.VERSION.SDK_INT;
            int max=sdk<23?3:sdk<27?4:sdk<30?5:sdk<34?6:11;
            assert type>0 && type<=max : sdk+" received "+type;
            if(system) events.add(type);
            return system;
        }
    }
    static class SharedPreferences {
        Map<String,Object> values=new HashMap<>();
        int reads;
        boolean getBoolean(String k,boolean fallback){reads++;return (Boolean)values.getOrDefault(k,fallback);}
        int getInt(String k,int fallback){reads++;return (Integer)values.getOrDefault(k,fallback);}
        Editor edit(){return new Editor();}
        class Editor {
            Editor remove(String key){values.remove(key); return this;}
            Editor putBoolean(String key,boolean v){values.put(key,v);return this;}
            Editor putInt(String key,int v){values.put(key,v);return this;}
            void apply(){}
        }
    }
    static class HeartGramPrefs {
        static SharedPreferences p=new SharedPreferences();
        static SharedPreferences prefs(){return p;}
    }
    static class NekoConfig {
        static NekoConfig disableVibration=new NekoConfig();
        boolean muted;
        boolean Bool(){return muted;}
    }
    static class AndroidUtilities { static void vibrateCursor(View view){throw new AssertionError();} }
    static class TouchEffects {
        static boolean hardware;
        static int lastProfile, lastPower;
        static boolean hasAmplitudeControl(){return false;}
        static boolean available(){return hardware;}
        static boolean supports(int pattern){return hardware;}
        static boolean play(View view, Haptics.Kind kind, int profile, int power){
            lastProfile=profile;
            lastPower=power;
            return false;
        }
    }
    HAPTICS_SOURCE
    static class GlassMenuHelper {
        static GlassMenuHelper menu;
        List<View> rows=new ArrayList<>();
        List<Runnable> listeners=new ArrayList<>();
        static GlassMenuHelper newChoiceMenu(Fixture screen,View anchor){return menu=new GlassMenuHelper();}
        void add(CharSequence label,Runnable listener){rows.add(new View()); listeners.add(listener);}
        View getLast(){return rows.get(rows.size()-1);}
        void putCheck(){}
        void show(){}
        void click(int index) {
            View row=rows.get(index);
            // ActionBarMenuSubItem.performClick sends this tap *before* the selection callback.
            Haptics.tap(row,Haptics.Action.MENU_ITEM);
            listeners.get(index).run();
            assert row.events.isEmpty() : "generic menu pulse leaked into the preview";
        }
    }
    PICKER_SOURCE
    public static void main(String[] args) {
        for(int sdk : new int[]{21,23,26,27,29,30,31,33,34,35,36,37}) {
            SystemClock.now+=1000;
            Build.VERSION.SDK_INT=sdk;
            var prefs=HeartGramPrefs.prefs();
            prefs.values.clear();
            prefs.values.put("other",42);
            View view=new View();
            var seek=Haptics.Action.SEEK;
            var drag=new Haptics.Drag(seek);
            for (var a:Haptics.Action.values()) Haptics.tap(view,a);
            drag.start(0f,0); drag.move(view,.5f); drag.end(view,1);
            assert view.events.isEmpty();
            Haptics.replace(view,Haptics.Action.MENU,3);
            assert view.events.equals(List.of(3));
            Haptics.setEnabled(true);
            assert Haptics.profile()==Haptics.EXPRESSIVE;
            View anchor=new View();
            new Fixture().showPreviewChoices(anchor,new String[]{"Soft","Off"},0,index->{
                Haptics.select(seek,index==0?Haptics.SOFT:Haptics.OFF);
                Haptics.sample(anchor,seek);
            });
            GlassMenuHelper.menu.click(0);
            SystemClock.now+=100;
            GlassMenuHelper.menu.click(1);
            assert anchor.allowed && anchor.events.size()==1;
            Haptics.select(seek,Haptics.FOLLOW);
            TouchEffects.hardware=true;
            var edge=new Haptics.ScrollEdges();
            var list=new View();
            edge.start(1); edge.step(list,0,0,0,9); edge.finish(list);
            assert list.events.isEmpty(); // short list
            list.up=true; list.down=true;
            edge.start(2); edge.step(list,0,4,0,0); edge.finish(list);
            assert list.events.isEmpty(); // no boundary yet, including parent consumption
            list.down=false;
            edge.step(list,0,0,0,12); edge.finish(list);
            assert list.events.isEmpty(); // programmatic
            edge.start(3); edge.step(list,0,4,0,8);
            for (int i=0;i<5;i++){
                SystemClock.now+=100;
                edge.start(3); edge.step(list,0,0,0,32);
            }
            edge.finish(list);
            assert list.events.size()==1;
            list.up=false; list.down=true;
            edge.start(4); edge.step(list,0,-12,0,0); edge.finish(list);
            assert list.events.size()==2; // exact end
            SystemClock.now+=100;
            list.right=true;
            edge.start(5); edge.cancel(); edge.step(list,0,0,-33,0);
            assert list.events.size()==2;
            edge.start(6); edge.step(list,0,0,-33,0); edge.finish(list);
            assert list.events.size()==3;
            Haptics.select(Haptics.Action.BOUNDARY,Haptics.OFF);
            SystemClock.now+=100;
            edge.start(7); edge.step(list,0,0,0,-8); edge.finish(list);
            assert list.events.size()==3;
            Haptics.select(Haptics.Action.BOUNDARY,Haptics.FOLLOW);
            var play=Haptics.Action.PLAY;
            assert Haptics.patternCount()==(sdk>=31?7:0);
            Haptics.setAction(play,Haptics.SPIN,Haptics.FAINT);
            assert Haptics.strength(play)==4 && Haptics.effectivePower(play)==4;
            assert Haptics.effectivePower(seek)==2;
            Haptics.setAction(play,Haptics.FOLLOW,5);
            assert Haptics.strength(play)==4;
            Haptics.setPower(0);
            assert Haptics.effectivePower(play)==0;
            Haptics.setPower(Haptics.FAINT);
            assert Haptics.effectivePower(seek)==4;
            Haptics.setPower(2);
            Haptics.setAction(play,Haptics.FOLLOW,0);
            assert Haptics.strength(play)==0 && !prefs.values.containsKey("haptic_play_strength");
            Haptics.select(play,Haptics.SPIN);
            assert Haptics.choice(play)==Haptics.SPIN;
            assert Haptics.resolve(play,Haptics.SPIN)==(sdk>=31?Haptics.SPIN:Haptics.EXPRESSIVE);
            assert !Haptics.supportsPattern(seek,Haptics.THUD);
            assert Haptics.supportsPattern(seek,Haptics.CLICK)==(sdk>=31);
            Haptics.setPower(0);
            assert Haptics.patternCount()==0 && Haptics.resolve(play,Haptics.SPIN)==Haptics.EXPRESSIVE;
            Haptics.setPower(2);
            Haptics.setEnabled(false);
            Haptics.sampleChoice(view,play,Haptics.SPIN,Haptics.FAINT);
            Haptics.setEnabled(true);
            Haptics.setGroupEnabled(play.group,false);
            Haptics.sampleChoice(view,play,Haptics.SOFT,0);
            assert view.events.equals(List.of(3));
            Haptics.setGroupEnabled(play.group,true);
            Haptics.select(play,Haptics.FOLLOW);
            TouchEffects.hardware=false;
            SystemClock.now+=100;
            Haptics.toggle(view,true); SystemClock.now+=100; Haptics.toggle(view,false);
            if(sdk>=34) assert view.events.equals(List.of(3,9,10));
            for(var action:Haptics.Action.values()) {
                for(int profile=1;profile<=3;profile++) {
                    Haptics.select(null,profile);
                    Haptics.select(action,Haptics.FOLLOW);
                    view.events.clear();
                    SystemClock.now+=100;
                    Haptics.tap(view,action);
                    int common=view.events.get(0);
                    Haptics.select(action,profile);
                    Haptics.select(null,profile%3+1);
                    SystemClock.now+=100;
                    Haptics.tap(view,action);
                    Haptics.sample(view,action);
                    assert view.events.equals(List.of(common,common,common)) : action;
                }
                Haptics.select(action,Haptics.OFF);
                view.events.clear();
                Haptics.tap(view,action);
                Haptics.replace(view,action,3);
                Haptics.sample(view,action);
                assert view.events.isEmpty();
            }
            Haptics.toggle(view,true);
            drag.start(.5f,0); drag.move(view,.9f); drag.end(view,1f);
            assert view.events.isEmpty();
            Haptics.setPower(3);
            Haptics.setDensity(1);
            Haptics.setGroupEnabled(Haptics.Group.PLAYER,false);
            Haptics.select(Haptics.Action.PLAY,Haptics.DISTINCT);
            SystemClock.now+=100;
            Haptics.tap(view,Haptics.Action.PLAY);
            assert view.events.isEmpty();
            Haptics.setGroupEnabled(Haptics.Group.PLAYER,true);
            Haptics.tap(view,Haptics.Action.PLAY);
            Haptics.tap(view,Haptics.Action.SKIP);
            Haptics.tap(view,Haptics.Action.PLAY);
            assert view.events.equals(List.of(3));
            assert Haptics.choice(Haptics.Action.PLAY)==Haptics.DISTINCT;
            view.events.clear();
            Haptics.resetStyles();
            SystemClock.now+=100;
            assert Haptics.density()==2 && Haptics.power()==2;
            assert prefs.values.equals(Map.of("other",42,"haptic_enabled",true));
            for(int disabled=0;disabled<3;disabled++) {
                NekoConfig.disableVibration.muted=disabled==0;
                view.allowed=disabled!=1;
                view.system=disabled!=2;
                Haptics.replace(view,Haptics.Action.MENU,3);
                Haptics.tap(view,Haptics.Action.PLAY);
                Haptics.toggle(view,true);
                Haptics.reject(view);
                drag.start(.1f,0); drag.move(view,.8f); drag.end(view,0);
                assert view.events.isEmpty();
            }
            view.system=true;
            SystemClock.now+=100;
            Haptics.select(Haptics.Action.ERROR,Haptics.OFF);
            Haptics.reject(view);
            assert view.events.isEmpty();
            Haptics.select(Haptics.Action.ERROR,Haptics.FOLLOW);
            Haptics.reject(view);
            assert view.events.equals(List.of(sdk>=30?6:3));
            view.events.clear();
            SystemClock.now=0L;
            drag.start(.5f,4);
            drag.move(view,.51f); drag.move(view,.6f);
            assert view.events.isEmpty();
            drag.move(view,.8f);
            assert view.events.size()==1;
            SystemClock.now+=10;
            drag.move(view,.5f);
            assert view.events.size()==1;
            SystemClock.now+=75;
            drag.move(view,0f);
            drag.end(view,0f);
            assert view.events.size()==2;
            if(sdk>=34) assert view.events.equals(List.of(8,11));
            drag.start(.25f,0); drag.cancel(); drag.end(view,.9f);
            assert view.events.size()==2;
            SystemClock.now+=100; drag.start(.25f,0); drag.end(view,.25f);
            assert view.events.size()==3;
            drag.start(0f,4);
            SystemClock.now+=100;
            Haptics.select(seek,Haptics.OFF);
            drag.move(view,.25f);
            assert view.events.size()==3 : "muted gesture used stale profile";
            Haptics.setAction(seek,Haptics.DISTINCT,Haptics.FAINT);
            SystemClock.now+=100;
            drag.move(view,.5f);
            // The mock motor refuses the impulse. Neither dragging nor preview may fall back.
            Haptics.sample(view,seek);
            assert view.events.size()==3;
            if (sdk>=26) assert TouchEffects.lastProfile==Haptics.DISTINCT && TouchEffects.lastPower==Haptics.FAINT;
            int before=prefs.reads;
            for(int i=0;i<1000;i++) drag.move(view, .5f+i/10000f);
            assert prefs.reads==before : "motion inside one step should not query preferences";
            drag.end(view,.5f);
            Haptics.setAction(seek,Haptics.FOLLOW,0);
            for(int profile=1;profile<=3;profile++) {
                Haptics.select(seek,profile);
                Haptics.setDensity(profile);
                view.events.clear();
                drag.start(0,0);
                for(int i=1;i<=1000;i++) {
                    SystemClock.now++;
                    drag.move(view,i/1000f);
                }
                drag.end(view,1f);
                assert view.events.size()>=8 && view.events.size()<=25;
            }
        }
    }
}
'''.replace("HAPTICS_SOURCE",body).replace("PICKER_SOURCE",picker))


def test_compositions_support_power_and_system_policy(tmp_path):
    root = JAVA / "app/heartgram"
    effects = (root / "TouchEffects.java").read_text(encoding="utf-8")
    effects = effects[effects.index("final class TouchEffects"):].replace("final class TouchEffects", "static final class TouchEffects", 1)
    effects = effects.replace("@RequiresApi(33)", "").replace("@RequiresApi(31)", "")
    haptics = (root / "Haptics.java").read_text(encoding="utf-8")
    kind = "\n".join(line for line in haptics.splitlines() if "enum Kind" in line or "static final int LIGHT_TICK" in line or "static final int FAINT" in line)
    run_fixture(tmp_path, '''
import java.util.*;
class Fixture {
    static class Build { static class VERSION { static int SDK_INT; } }
    static class Haptics {
        KIND_ENUM
        static final int SOFT=1, EXPRESSIVE=2, DISTINCT=3;
    }
    static class View {
        boolean shown=true, attached=true;
        boolean isShown(){return shown;}
        boolean isAttachedToWindow(){return attached;}
        View getContext(){return this;}
        View getContentResolver(){return this;}
    }
    static class Settings {
        static class System {
            static boolean on=true;
            static int HAPTIC_FEEDBACK_ENABLED=2;
            static int getInt(View view,int setting,int fallback) {
                assert Build.VERSION.SDK_INT < 33 && setting==2;
                return on ? 1 : 0;
            }
        }
    }
    static class AudioAttributes {
        static int USAGE_ASSISTANCE_SONIFICATION=1,CONTENT_TYPE_SONIFICATION=2;
        static class Builder {
            Builder setUsage(int usage){assert usage==1;return this;}
            Builder setContentType(int type){assert type==2;return this;}
            AudioAttributes build(){return new AudioAttributes();}
        }
    }
    static class VibrationAttributes {
        static int USAGE_TOUCH=3;
        static VibrationAttributes createForUsage(int usage){
            assert Build.VERSION.SDK_INT>=33 && usage==3;
            return new VibrationAttributes();
        }
    }
    static class VibrationEffect {
        static final int DEFAULT_AMPLITUDE=-1;
        long[] times;
        int[] amps;
        static VibrationEffect createOneShot(long time,int amp) {
            return createWaveform(new long[]{time},new int[]{amp},-1);
        }
        static VibrationEffect createWaveform(long[] times,int[] amps,int repeat) {
            assert times.length==amps.length && repeat==-1;
            var e=new VibrationEffect();
            e.times=times;
            e.amps=amps;
            return e;
        }
        static Composition startComposition(){return new Composition();}
        final List<Float> scales=new ArrayList<>();
        final List<Integer> atoms=new ArrayList<>();
        static class Composition {
            static final int PRIMITIVE_TICK=4, PRIMITIVE_CLICK=5, PRIMITIVE_LOW_TICK=6, PRIMITIVE_THUD=7,
                    PRIMITIVE_QUICK_RISE=8, PRIMITIVE_QUICK_FALL=9, PRIMITIVE_SPIN=10;
            final VibrationEffect result=new VibrationEffect();
            Composition addPrimitive(int p,float scale){return addPrimitive(p,scale,0);}
            Composition addPrimitive(int p,float scale,int delay){
                assert AndroidUtilities.motor.allowed.contains(p): "unsupported primitive "+p;
                assert scale>0 && scale<=1 && delay>=0 && delay<=60;
                result.atoms.add(p);
                result.scales.add(scale);
                return this;
            }
            VibrationEffect compose(){
                assert !result.atoms.isEmpty() && result.atoms.size()<=2;
                return result;
            }
        }
    }
    static class AndroidUtilities {
        static final Vibrator motor=new Vibrator();
        static Vibrator getVibrator(){return motor;}
    }
    static class Vibrator {
        final Set<Integer> allowed=new HashSet<>();
        boolean denied, amplitude;
        boolean hasAmplitudeControl(){return amplitude;}
        int checks, calls;
        VibrationEffect last;
        boolean hasVibrator(){return true;}
        boolean[] arePrimitivesSupported(int... p) {
            assert Arrays.equals(p,new int[]{4,6,5,7,8,9,10});
            checks++;
            boolean[] out=new boolean[p.length];
            for (int i=0;i<p.length;i++) out[i]=allowed.contains(p[i]);
            return out;
        }
        void vibrate(VibrationEffect e,Object attr) {
            assert (Build.VERSION.SDK_INT>=33 ? attr instanceof VibrationAttributes : attr instanceof AudioAttributes);
            if(denied) throw new SecurityException();
            last=e;
            calls++;
        }
    }
    EFFECTS_SOURCE
    public static void main(String[] args) {
        var m=AndroidUtilities.motor;
        var v=new View();
        var tap=Haptics.Kind.TOUCH;
        Build.VERSION.SDK_INT=31;
        for(int sdk:new int[]{26,30,31,37}) for(boolean amp:new boolean[]{false,true}){
            Build.VERSION.SDK_INT=sdk;
            TouchEffects.amplitudeControl=null;
            m.amplitude=amp;
            Arrays.fill(TouchEffects.CACHE,null);
            for(int style=1;style<=3;style++){
                int previous=0;
                long lastDuration=0;
                for(int power:new int[]{4,1,2,3}){
                    if (power==Haptics.FAINT && !amp) {
                        assert !TouchEffects.play(v,Haptics.Kind.CONFIRM,style,power);
                        continue;
                    }
                    assert TouchEffects.play(v,Haptics.Kind.CONFIRM,style,power);
                    var e=m.last;
                    if (power==Haptics.FAINT) assert e.times[0]==3 && e.amps[0]==14;
                    int last=e.times.length-1;
                    assert last==(style==2 && power!=4?2:0);
                    if(last==2) assert e.amps[1]==0 && e.times[1]>=20;
                    assert e.times[last]>lastDuration && e.times[last]<=20;
                    assert amp ? e.amps[last]>previous && e.amps[last]<=255 : e.amps[last]==-1;
                    previous=e.amps[last];
                    lastDuration=e.times[last];
                    assert TouchEffects.play(v,Haptics.Kind.TICK,style,power);
                    if (power==Haptics.FAINT) assert m.last.times[0]==2 && m.last.amps[0]==9;
                    assert m.last.times.length==1 && m.last.times[0]<=9;
                }
            }
        }
        assert m.checks==1;
        Build.VERSION.SDK_INT=31;
        m.calls=0;
        Arrays.fill(TouchEffects.CACHE,null);
        m.allowed.addAll(List.of(4,5));
        m.amplitude=false;
        TouchEffects.amplitudeControl=null;
        TouchEffects.supported=null;
        v.shown=false;
        assert !TouchEffects.play(v,tap,1,1);
        v.shown=true; v.attached=false;
        assert !TouchEffects.play(v,tap,1,1);
        v.attached=true; Settings.System.on=false;
        assert !TouchEffects.play(v,tap,1,1) && m.calls==0;
        Settings.System.on=true;
        Set<VibrationEffect> cache=new HashSet<>();
        for(int sdk : new int[]{31,32,33,34,35,36,37}) {
            Build.VERSION.SDK_INT=sdk;
            for(var k:Haptics.Kind.values()) for(int style=1;style<=3;style++){
                float prev=0;
                for(int power:new int[]{Haptics.FAINT,1,2,3}){
                    assert TouchEffects.play(v,k,style,power);
                    if(power==Haptics.FAINT) assert m.last.atoms.equals(List.of(4)) && m.last.scales.get(0)<=.012f;
                    else if(power!=1) assert m.last.scales.get(0)>prev;
                    prev=m.last.scales.get(0);
                    cache.add(m.last);
                }
            }
            assert cache.size()==12*Haptics.Kind.values().length;
        }
        assert m.checks==2;
        assert TouchEffects.play(v,Haptics.Kind.EDGE,2,1);
        assert m.last.atoms.equals(List.of(5));
        assert TouchEffects.play(v,Haptics.Kind.EDGE,2,2);
        assert m.last.atoms.equals(List.of(5,4)) && m.last.scales.get(0)>m.last.scales.get(1);
        assert TouchEffects.play(v,Haptics.Kind.CONFIRM,2,2);
        assert m.last.atoms.equals(List.of(4,5)) && m.last.scales.get(0)<m.last.scales.get(1);
        assert TouchEffects.play(v,Haptics.Kind.TOGGLE,2,2);
        assert m.last.atoms.equals(List.of(4,5));
        assert TouchEffects.play(v,Haptics.Kind.RELEASE,2,2);
        assert m.last.atoms.equals(List.of(5,4));
        for(int mask=0;mask<128;mask++){
            m.allowed.clear();
            TouchEffects.supported=null;
            Arrays.fill(TouchEffects.CACHE,null);
            for (int i=0;i<7;i++) if ((mask&(1<<i))!=0) m.allowed.add(i+4);
            boolean usable=(mask&7)!=0;
            assert TouchEffects.available()==usable;
            for(var k:Haptics.Kind.values()) for(int style=1;style<=3;style++) {
                assert TouchEffects.play(v,k,style,2);
                assert usable == (m.last.times == null);
                if (usable) assert m.allowed.containsAll(m.last.atoms);
                boolean light = m.allowed.contains(4);
                assert TouchEffects.play(v,k,style,Haptics.FAINT)==light;
                if (light) assert m.last.atoms.equals(List.of(4));
            }
            int[] primitives={4,6,5,7,8,9,10};
            for(int i=0;i<primitives.length;i++){
                boolean can=usable && m.allowed.contains(primitives[i]);
                assert TouchEffects.play(v,tap,5+i,3)==can;
                if (can) assert m.last.atoms.equals(List.of(primitives[i]));
                boolean faint = can && m.allowed.contains(4);
                assert TouchEffects.play(v,tap,5+i,Haptics.FAINT)==faint;
                if (faint) assert m.last.atoms.equals(List.of(4)) && m.last.scales.get(0)<=.012f;
            }
        }
        assert m.checks==130;
        assert TouchEffects.play(v,Haptics.Kind.TOGGLE,2,2) && m.last.atoms.equals(List.of(8));
        assert TouchEffects.play(v,Haptics.Kind.RELEASE,2,2) && m.last.atoms.equals(List.of(9));
        assert TouchEffects.play(v,Haptics.Kind.HOLD,2,2) && m.last.atoms.equals(List.of(7));
        assert !TouchEffects.play(v,tap,4,3);
        assert !TouchEffects.play(v,tap,12,3);
        assert !TouchEffects.play(v,tap,1,0);
        m.denied=true;
        assert !TouchEffects.play(v,tap,1,1) && TouchEffects.available();
    }
}
'''.replace("EFFECTS_SOURCE",effects).replace("KIND_ENUM",kind))


def test_muted_views_resume_without_recreating_screen(tmp_path):
    source = (JAVA / "app/heartgram/MutedHaptics.java").read_text(encoding="utf8")
    gate = source[source.index("public final class MutedHaptics"):].replace(
        "public final class MutedHaptics", "static final class MutedHaptics")
    run_fixture(tmp_path, """
import java.util.WeakHashMap;
class Fixture {
    static class View {
        boolean enabled = true;
        boolean isHapticFeedbackEnabled() { return enabled; }
        void setHapticFeedbackEnabled(boolean enabled) { this.enabled = enabled; }
    }
    static class SharedPreferences {
        interface OnSharedPreferenceChangeListener { void changed(SharedPreferences p, String key); }
        OnSharedPreferenceChangeListener listener;
        boolean disabled = true;
        void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { listener = l; }
        boolean getBoolean(String k, boolean def) { return disabled; }
    }
    static class NekoConfig {
        static NekoConfig disableVibration = new NekoConfig();
        String key = "DisableVibration";
        static SharedPreferences p = new SharedPreferences();
        static SharedPreferences getPreferences() { return p; }
    }
""" + gate + """
    public static void main(String[] args) {
        var p = NekoConfig.p;
        View row = new View(), cached = new View(), silent = new View();
        silent.enabled = false;
        for(int i = 0; i < 10; ++i) {
            p.disabled = true;
            MutedHaptics.mute(row);
            MutedHaptics.mute(cached);
            MutedHaptics.mute(row);
            MutedHaptics.mute(silent);
            p.listener.changed(p, "DisableVibration");
            assert !row.enabled && !cached.enabled;
            p.disabled = false;
            p.listener.changed(p, "DifferentSetting");
            assert !row.enabled;
            p.listener.changed(p, "DisableVibration");
            assert row.enabled && cached.enabled && !silent.enabled;
        }
    }
}
""")
