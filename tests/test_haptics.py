"""Exercise the actual Java profile resolver and gesture throttle against a recording Android view."""
from test_hg4_visuals import JAVA, run_fixture


def test_profiles_and_touch_only_feedback(tmp_path):
    haptics = (JAVA / "app/heartgram/Haptics.java").read_text(encoding="utf-8")
    body = haptics[haptics.index("public final class Haptics"):].replace("public final class", "static final class", 1)
    body = body.replace("org.telegram.messenger.AndroidUtilities.", "AndroidUtilities.")
    run_fixture(tmp_path, '''
import java.util.*;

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
        List<Integer> events=new ArrayList<>();
        boolean isHapticFeedbackEnabled(){return allowed;}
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
        boolean getBoolean(String k,boolean fallback){return (Boolean)values.getOrDefault(k,fallback);}
        int getInt(String k,int fallback){return (Integer)values.getOrDefault(k,fallback);}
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
        static boolean available(){return false;}
        static boolean play(View view, Haptics.Kind kind, int profile, int power){return false;}
    }
    HAPTICS_SOURCE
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
'''.replace("HAPTICS_SOURCE",body))


def test_compositions_support_power_and_system_policy(tmp_path):
    root = JAVA / "app/heartgram"
    effects = (root / "TouchEffects.java").read_text(encoding="utf-8")
    effects = effects[effects.index("final class TouchEffects"):].replace("final class TouchEffects", "static final class TouchEffects", 1)
    effects = effects.replace("@RequiresApi(33)", "")
    haptics = (root / "Haptics.java").read_text(encoding="utf-8")
    kind = next(line for line in haptics.splitlines() if "enum Kind" in line)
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
        static Composition startComposition(){return new Composition();}
        final List<Float> scales=new ArrayList<>();
        final List<Integer> atoms=new ArrayList<>();
        static class Composition {
            static final int PRIMITIVE_TICK=4, PRIMITIVE_CLICK=5;
            final VibrationEffect result=new VibrationEffect();
            Composition addPrimitive(int p,float scale){return addPrimitive(p,scale,0);}
            Composition addPrimitive(int p,float scale,int delay){
                assert p==4||p==5;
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
        boolean both, denied;
        int checks, calls;
        VibrationEffect last;
        boolean hasVibrator(){return true;}
        boolean areAllPrimitivesSupported(int... p) {
            assert Arrays.equals(p,new int[]{4,5});
            checks++;
            return both;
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
        assert !TouchEffects.play(v,tap,1,1) && m.calls==0;
        m.both=true;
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
                for(int power=1;power<=3;power++){
                    assert TouchEffects.play(v,k,style,power);
                    assert m.last.scales.get(0)>prev;
                    prev=m.last.scales.get(0);
                    cache.add(m.last);
                }
            }
            assert cache.size()==9*Haptics.Kind.values().length;
        }
        assert m.checks==2;
        assert TouchEffects.play(v,Haptics.Kind.TOGGLE,2,2);
        assert m.last.atoms.equals(List.of(4,5));
        assert TouchEffects.play(v,Haptics.Kind.RELEASE,2,2);
        assert m.last.atoms.equals(List.of(5,4));
        m.denied=true;
        assert !TouchEffects.play(v,tap,1,1) && !TouchEffects.available();
    }
}
'''.replace("EFFECTS_SOURCE",effects).replace("KIND_ENUM",kind))
