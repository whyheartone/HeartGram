"""Host tests for the real palette/cache code; Android resources and ColorUtils are fakes."""
from pathlib import Path
import re
import shutil
import subprocess

import pytest

MAIN = Path(__file__).resolve().parents[1] / 'TMessagesProj/src/main'
SOURCE = MAIN / 'java'
HELPER = SOURCE / 'tw/nekomimi/nekogram/helpers/MonetHelper.java'
SWITCH = SOURCE / 'app/exteraless/appearance/Material3SwitchHelper.java'
THEME = SOURCE / 'org/telegram/ui/ActionBar/Theme.java'


def test_monet_previews_match_both_asset_sets():
    calls = re.findall(r'updateMonetPreview\("Monet (\w+)", (.*?)\);', THEME.read_text(), re.S)
    assert len(calls) == 3
    for name, args in calls:
        tokens = re.findall(r'"([^"]+)"', args)
        for offset, suffix in enumerate(('_gram', '')):
            asset = MAIN / f'assets/monet_{name.lower()}{suffix}.attheme'
            roles = dict(line.split('=', 1) for line in asset.read_text().splitlines() if '=' in line)
            assert tokens[offset::2] == [roles[k] for k in ('chat_wallpaper', 'chat_inBubble', 'chat_outBubble')]


def test_palette_resume_and_switch_cache(tmp_path):
    if not shutil.which('javac'):
        pytest.skip('JDK required')

    def stub(name, body):
        package, cls = name.rsplit('.', 1)
        path = tmp_path / (name.replace('.', '/') + '.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(f'package {package}; public class {cls} {{ {body} }}')

    def resources(names):
        ids = ''.join(f'public static final int {key}={i};' for i, key in enumerate(sorted(set(names)), 1))
        return f'public static class color {{ {ids} }}'

    stub('android.R', resources(re.findall(r'android\.R\.color\.(\w+)', HELPER.read_text())))
    stub('org.telegram.messenger.R', resources(re.findall(r'R\.color\.(monet\w+)', HELPER.read_text())))
    stub('android.os.Build', '''
        public static class VERSION { public static int SDK_INT=31; }
        public static class VERSION_CODES { public static final int S=31, UPSIDE_DOWN_CAKE=34; }''')
    stub('android.os.PatternMatcher', 'public static final int PATTERN_LITERAL=0;')
    stub('android.content.Intent', 'public String getAction(){return "android.intent.action.OVERLAY_CHANGED";}')
    stub('android.content.IntentFilter', '''
        public IntentFilter(String s){} public void addDataScheme(String s){}
        public void addDataSchemeSpecificPart(String s,int i){}''')
    stub('android.content.BroadcastReceiver', 'public void onReceive(Context c,Intent i){}')
    stub('android.content.res.Resources', 'public static class NotFoundException extends RuntimeException {}')
    stub('android.content.Context', '''
        public int[] colors = new int[128];
        public Runnable duringRead;
        public boolean missing;
        public int getColor(int i){
            if (android.os.Build.VERSION.SDK_INT < 31) throw new AssertionError("system palette unavailable");
            if (missing) throw new android.content.res.Resources.NotFoundException();
            int color = colors[i];
            if (duringRead != null) { Runnable r=duringRead; duringRead=null; r.run(); }
            return color;
        }
        public Context getResources(){return this;}
        public int getIdentifier(String s,String t,String p){return 0;}
        public BroadcastReceiver receiver;
        public void registerReceiver(BroadcastReceiver r,IntentFilter f){receiver=r;}''')
    stub('android.graphics.Color', '''
        public static int alpha(int c){return c>>>24;} public static int red(int c){return c>>16&255;}
        public static int green(int c){return c>>8&255;} public static int blue(int c){return c&255;}''')
    stub('android.graphics.RectF', 'public void set(float a,float b,float c,float d){}')
    stub('android.view.animation.Interpolator', 'public float getInterpolation(float f){return f;}')
    (tmp_path / 'android/view/animation/AccelerateDecelerateInterpolator.java').write_text(
        'package android.view.animation; public class AccelerateDecelerateInterpolator extends Interpolator {}')
    stub('androidx.core.graphics.ColorUtils', '''
        public static int labCalls;
        public static void colorToLAB(int c,double[] d){labCalls++; d[0]=c; d[1]=0; d[2]=0;}
        public static int LABToColor(double l,double a,double b){return (int)l;}
        public static int blendARGB(int a,int b,float f){throw new AssertionError();}
        public static int setAlphaComponent(int c,int a){return (c&0xffffff)|(a<<24);}
        public static void colorToHSL(int c,float[] f){f[2]=1;}
        public static int HSLToColor(float[] f){return Math.round(f[2]*100);}''')
    (tmp_path / 'androidx/annotation').mkdir()
    (tmp_path / 'androidx/annotation/RequiresApi.java').write_text(
        'package androidx.annotation; public @interface RequiresApi {int api();}')
    stub('com.google.android.material.color.utilities.Hct', '''
        private int c;
        public static Hct fromInt(int c){Hct h=new Hct();h.c=c;return h;}
        public static Hct from(double h,double c,double t){return fromInt((int)h);}
        public double getHue(){return c;} public double getTone(){return 50;}
        public double getChroma(){return 20;} public int toInt(){return c;}''')
    stub('com.google.android.material.color.utilities.ColorUtils', 'public static int argbFromLstar(double d){return 0;}')
    stub('com.google.android.material.color.utilities.Blend', 'public static int harmonize(int a,int b){return a;}')
    stub('org.telegram.messenger.FileLog', 'public static void e(Object... o){throw new AssertionError();}')
    stub('org.telegram.messenger.ApplicationLoader', 'public static android.content.Context applicationContext = new android.content.Context();')
    stub('org.telegram.messenger.AndroidUtilities', '''
        public static float dpf2(float x){return x;} public static float lerp(float a,float b,float f){return a+(b-a)*f;}''')
    stub('org.telegram.messenger.Utilities', 'public static float clamp01(float x){return Math.min(1,Math.max(0,x));}')
    stub('org.telegram.messenger.NotificationCenter', '''
        public static int needSetDayNightTheme; public static NotificationCenter getGlobalInstance(){return new NotificationCenter();}
        public void postNotificationName(Object... args){}''')
    stub('org.telegram.ui.Components.Switch', 'public static final int SWITCH_STYLE_MD3=2;')
    stub('org.telegram.ui.ActionBar.Theme', '''
        public static int applies, previews, key_windowBackgroundWhite=1, key_switchTrackBlueThumbChecked=2, surface=90;
        public interface ResourcesProvider {}
        public static boolean monet=true;
        public static class ThemeInfo { public boolean isMonet(){return monet;} }
        public static ThemeInfo getActiveTheme(){return new ThemeInfo();}
        public static boolean isCurrentThemeNight(){return false;}
        public static void refreshActiveMonetColors(){applies++;}
        public static void refreshMonetPreviews(){previews++;}
        public static int getColor(int k, ResourcesProvider p){return k==1?surface:k;}
        public static boolean isCurrentThemeMonet(ResourcesProvider p){return monet;}''')
    stub('xyz.nextalone.nagram.NaConfig', '''
        public static NaConfig INSTANCE = new NaConfig(); public NaConfig getSwitchStyle(){return this;} public int Int(){return 2;}''')
    stub('app.heartgram.HeartGramPrefs', '''
        static int value;
        public static HeartGramPrefs prefs(){return new HeartGramPrefs();}
        public int getInt(String k,int d){return value;}
        public static final java.util.Map<String, Boolean> scopes = new java.util.HashMap<>();
        public boolean getBoolean(String k,boolean d){return scopes.getOrDefault(k,d);}
        public HeartGramPrefs edit(){return this;}
        public HeartGramPrefs putInt(String k,int v){value=v;return this;} public void apply(){}''')
    (tmp_path / 'PaletteCheck.java').write_text('''
        import static tw.nekomimi.nekogram.helpers.MonetHelper.*;
        import static app.exteraless.appearance.Material3SwitchHelper.*;
        import org.telegram.ui.ActionBar.Theme;
        import androidx.core.graphics.ColorUtils;
        public class PaletteCheck {
          public static void main(String[] args) {
            var ctx=org.telegram.messenger.ApplicationLoader.applicationContext;
            int id=android.R.color.system_accent2_700;
            ctx.colors[id]=10;
            assert getColor("secondary_container_dark")==10;
            refreshMonetThemeIfChanged();
            assert Theme.applies==0;
            ctx.colors[id]=20;
            refreshMonetThemeIfChanged();
            assert getColor("secondary_container_dark")==20;
            refreshMonetThemeIfChanged();
            assert Theme.applies==1;
            Theme.monet=false;
            ctx.colors[id]=30;
            refreshMonetThemeIfChanged();
            assert Theme.applies==1 && Theme.previews==2;
            assert getColor("secondary_container_dark")==30;
            Theme.monet=true;
            applyCustomSeed(45);
            assert getColor("secondary_container_dark")==45;
            applyCustomSeed(0);
            assert getColor("secondary_container_dark")==30;
            registerOverlayReceiver();
            ctx.colors[id]=60;
            ctx.receiver.onReceive(ctx,new android.content.Intent());
            assert getColor("secondary_container_dark")==60;
            assert Theme.applies==4;
            refreshMonetThemeIfChanged();
            assert Theme.applies==4;
            invalidateCache();
            ctx.duringRead=()->{ctx.colors[id]=80; invalidateCache();};
            getColor("secondary_container_dark");
            assert getColor("secondary_container_dark")==80 : "old cache write after invalidation";
            assert (getColor("n1_800_75")&255)==75;
            assert (getColor("a2_700(a=60)")>>>24)==153;
            var scopes=app.heartgram.HeartGramPrefs.scopes;
            String token="secondary_container_dark";
            assert getThemeColorOrNull(token, "dialogBackground")==80;
            assert getThemeColorOrNull(token, "chat_outBubble")==80;
            assert getThemeColorOrNull(token, "actionBarTabActiveText")==80;
            assert getThemeColorOrNull(token, "chat_messageTextOut")==80;
            scopes.put("monet_bubbles",false);
            refreshPalette();
            int fixed=getThemeColorOrNull(token, "chat_outBubble");
            assert fixed!=80;
            assert getThemeColorOrNull(token, "chat_messageTextOut")==fixed;
            assert getThemeColorOrNull(token, "dialogBackground")==80;
            assert getThemeColorOrNull(token, "actionBarTabActiveText")==80;
            assert getColorOrNull(token,"chat_outBubble")==80 : "external themes are unaffected";
            scopes.put("monet_panels",false);
            refreshPalette();
            assert getThemeColorOrNull(token, "dialogBackground")==fixed;
            assert getThemeColorOrNull(token, "chat_inBubble")==fixed;
            assert getThemeColorOrNull(token, "actionBarTabActiveText")==80;
            scopes.put("monet_accents",false);
            refreshPalette();
            assert getThemeColorOrNull(token, "actionBarTabActiveText")==fixed;
            assert getUiAccentColor(token)==fixed;
            ctx.colors[id]=25;
            refreshMonetThemeIfChanged();
            assert getThemeColorOrNull(token, "chat_outBubble")==fixed;
            assert getColorOrNull(token,"chat_outBubble")==25;
            scopes.clear();
            refreshPalette();
            assert getThemeColorOrNull(token, "chat_outBubble")==25;
            ctx.missing=true;
            refreshPalette();
            int fallback=getColor(token);
            assert fallback!=0 && fallback!=25 : "missing system palette returned " + fallback;
            applyCustomSeed(45);
            assert getColor(token)==45;
            ctx.missing=false;
            int applied = Theme.applies;
            android.os.Build.VERSION.SDK_INT=24;
            refreshPalette();
            assert Theme.applies == applied+1 && getColor(token)==45;
            applyCustomSeed(0);
            assert getColor(token)==fallback;
            assert selectedThumbColor(3,null)==Theme.key_switchTrackBlueThumbChecked;
            Theme.monet=false;
            assert selectedThumbColor(3,null)==3;
            for(int i=0;i<100;i++){
                assert unselectedTrackColor(4,null)==90;
                assert unselectedThumbColor(4,null)==50;
            }
            assert ColorUtils.labCalls==2;
            Theme.surface=10;
            assert unselectedThumbColor(4,null)==60 && unselectedTrackColor(4,null)==22;
            assert ColorUtils.labCalls==4;
            unselectedThumbColor(5,null);
            assert ColorUtils.labCalls==6;
          }
        }''')
    subprocess.run(['javac', '--release', '17', '-d', tmp_path, HELPER, SWITCH, *tmp_path.rglob('*.java')], check=True)
    subprocess.run(['java', '-ea', '-cp', tmp_path, 'PaletteCheck'], check=True)
