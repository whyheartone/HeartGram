"""Host tests for the actual WebAdBlocker and support-view entry points."""
import os
import shutil
import subprocess
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "TMessagesProj/src/main/java"
WEB = JAVA / "com/exteragram/messenger/adblock"
SUPPORT = JAVA / "app/heartgram/badges"


def run_java(tmp, sources, stubs, main, class_name, args=()):
    jbr = ROOT.parent / "verify-tools/jbr/bin"
    compiler = os.environ.get("JAVAC") or (jbr / "javac" if (jbr / "javac").exists() else shutil.which("javac"))
    runtime = os.environ.get("JAVA") or (jbr / "java" if (jbr / "java").exists() else shutil.which("java"))
    if compiler is None or runtime is None:
        pytest.skip("JDK is required")
    files = list(sources)
    for name, body in {**stubs, class_name: main}.items():
        package, _, cls = name.rpartition(".")
        dest = tmp / (name.replace(".", "/") + ".java")
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_text((f"package {package}; " if package else "") + body, encoding="utf-8")
        files.append(dest)
    subprocess.run([compiler, "-encoding", "UTF-8", "-d", tmp, *files], check=True, timeout=30)
    subprocess.run([runtime, "-cp", tmp, class_name, *args], check=True, timeout=10)


def test_network_filter_scope(tmp_path):
    run_java(tmp_path, [WEB/"interop/NativeAdBlock.java", *sorted((WEB/"data").glob("*.java"))], {
        "android.text.TextUtils": """public class TextUtils {
            public static boolean isEmpty(CharSequence c){return c==null||c.length()==0;}
        }""",
        "org.telegram.messenger.FileLog": "public class FileLog {public static void e(Throwable t){}}",
    }, """
        import com.exteragram.messenger.adblock.interop.NativeAdBlock;
        class FilterScope {
            static long engine = NativeAdBlock.createEngine(NativeAdBlock.createFilterSet(new String[]{
                "||cdn.example/assets/*-ads.js$script",
                "@@||cdn.example/assets/allowed*$script",
                "||img.cdn.example/assets/allowed-ads.js$script,important",
                "||ads.test^$third-party,domain=site.example",
                "/tracker/*/collect*pixel",
                "||news.example/ads/$script"
            }));
            static void expect(String path, String type, boolean expected) {
                var result = NativeAdBlock.shouldBlock(engine, "https://"+path, "https://site.example/", type);
                if(result.isMatched()!=expected) throw new AssertionError(path);
            }
            public static void main(String[] args) {
                expect("cdn.example/assets/releases.js","script",false);
                expect("cdn.example/assets/repo-ads.js","script",true);
                expect("cdn.example/assets/repo-ads.js","image",false);
                expect("cdn.example/assets/allowed-ads.js","script",false);
                expect("img.cdn.example/assets/allowed-ads.js","script",true);
                expect("cdn.example/?next=/assets/foo-ads.js","script",false);
                expect("notcdn.example/assets/foo-ads.js","script",false);
                expect("news.example/path/ads/ok.js","script",false);
                expect("sub.ads.test/file","image",true);
                expect("example.org/tracker/a/collect?pixel","image",true);
                expect("example.org/tracker/a/pixel","image",false);
            }
        }""", "FilterScope")


def test_webview_intercept_and_cosmetics(tmp_path):
    native = "com.exteragram.messenger.adblock.interop.NativeAdBlock"
    stubs = {
        "android.net.Uri": """public record Uri(String url) {
            public static Uri parse(String url){return new Uri(url);}
            public String getHost(){ return java.net.URI.create(url).getHost(); }
            public String getPath(){ return java.net.URI.create(url).getPath(); }
            public String toString(){ return url; }
        }""",
        "android.text.TextUtils": """public class TextUtils {
            public static boolean isEmpty(CharSequence c){return c==null||c.length()==0;}
        }""",
        "android.util.Base64": """public class Base64 {
            public static final int DEFAULT=0;
            public static byte[] decode(String s,int mode){return java.util.Base64.getDecoder().decode(s);}
        }""",
        "android.webkit.WebResourceRequest": """public record WebResourceRequest(android.net.Uri getUrl,
            boolean isForMainFrame, String getMethod, java.util.Map<String,String> getRequestHeaders) {}""",
        "android.webkit.WebResourceResponse": """public record WebResourceResponse(String mime, String encoding,
            int status, String reason, java.util.Map<String,String> headers, java.io.InputStream body) {}""",
        "android.webkit.MimeTypeMap": """public class MimeTypeMap {
            public static MimeTypeMap getSingleton(){return new MimeTypeMap();}
            public String getMimeTypeFromExtension(String e){return "svg".equals(e) ? "image/svg+xml":null;}
        }""",
        "android.webkit.WebView": """public class WebView {
            public final java.util.concurrent.BlockingQueue<Runnable> posted = new java.util.concurrent.LinkedBlockingQueue<>();
            public final java.util.List<String> evaluated = new java.util.ArrayList<>();
            public boolean post(Runnable r){ return posted.add(r); }
            public void reload(){ throw new AssertionError("request must not replay"); }
            public void evaluateJavascript(String script,Object c){ evaluated.add(script); }
        }""",
        "org.json.JSONObject": 'public class JSONObject { public static String quote(String s){ return "\\\"" + s + "\\\""; } }',
        "org.telegram.messenger.Utilities": """public class Utilities {
            public static final java.util.Random fastRandom = new java.util.Random(1);
        }""",
        "com.exteragram.messenger.adblock.backend.AdBlockManager": """public class AdBlockManager {
            public static volatile boolean active = true;
            public static boolean isActive(){return active;}
            public static void initialize(){}
        }""",
        "com.exteragram.messenger.adblock.backend.ScriptletsManager": """public class ScriptletsManager {
            public static class Scriptlet {public String filename,content; public java.util.List<String> aliases;}
            public static ScriptletsManager getInstance(){return new ScriptletsManager();}
            public java.util.Collection<Scriptlet> iterScriptlets(){return java.util.List.of();}
            public static String getExtension(String s){return "";}
        }""",
        "com.exteragram.messenger.adblock.backend.SubscriptionsManager": """public class SubscriptionsManager {
            public static SubscriptionsManager getInstance(){return new SubscriptionsManager();}
            public java.util.List<String> getSubscriptionFilePaths(){return java.util.List.of();}
        }""",
        native: """
            import java.util.concurrent.*;
            import com.exteragram.messenger.adblock.data.*;
            public class NativeAdBlock {
                public static volatile String type, source;
                public static volatile int hits, cosmeticHits;
                public static volatile CountDownLatch entered, release;
                public static long createFilterSet(String[] rule){return 1;}
                public static void addFilters(long p,String file){}
                public static long createEngine(long p){return 2;}
                public static void destroyEngine(long p){}
                public static void useResources(long p,String[] a,String[][] b,String[] c,String[] d){}
                public static BlockResult shouldBlock(long p,String url,String src,String t){
                    hits++; type=t; source=src;
                    if(url.contains("broken")) throw new IllegalStateException();
                    return new BlockResult(!url.contains("allow"), url.contains("important"),
                      null,null,null,null);
                }
                public static UrlCosmeticResources getCosmeticResources(long p,String url){
                    cosmeticHits++;
                    if(entered != null) {
                        entered.countDown();
                        try { if(!release.await(4,TimeUnit.SECONDS)) throw new AssertionError("test lock wait"); }
                        catch(InterruptedException e){ throw new AssertionError(e); }
                    }
                    return new UrlCosmeticResources(new String[]{".ads"},null,null,"void 0;",false);
                }
                public static String[] getHiddenSelectors(long p,String[] a,String[] b,String[] c){return null;}
            }""",
    }
    run_java(tmp_path, [WEB/"WebAdBlocker.java", WEB/"AdBlockClient.java", WEB/"interop/AdBlock.java", WEB/"interop/BraveEngine.java",
                        *sorted((WEB/"data").glob("*.java"))], stubs, """
        import android.net.Uri;
        import android.webkit.*;
        import java.util.Map;
        import java.util.concurrent.*;
        import com.exteragram.messenger.adblock.WebAdBlocker;
        import com.exteragram.messenger.adblock.interop.*;
        import com.exteragram.messenger.adblock.backend.AdBlockManager;
        class BrowserEntry {
            static String home="https://legit.example/";
            static WebResourceRequest req(String url, boolean main, String method, Map<String,String> h){
                return new WebResourceRequest(new Uri(url), main, method, h);
            }
            static void check(boolean c,String message){ if(!c) throw new AssertionError(message); }
            static void type(String t){ check(t.equals(NativeAdBlock.type),"expected "+t+" got "+NativeAdBlock.type); }
            public static void main(String[] args) throws Exception {
                AdBlock.build();
                WebView web=new WebView();
                WebAdBlocker ad=new WebAdBlocker(web);
                String ads="https://ads.doubleclick.net/";
                var script=req(ads+"bundle.js",false,"GET", Map.of());
                check(ad.interceptRequest(script)==null && NativeAdBlock.hits==0,"no speculative source");
                check(ad.interceptRequest(req(home,true,"GET",Map.of()))==null,"main document");
                ad.onPageStarted(home);
                check(ad.interceptRequest(req(home+"signed",false,"POST",Map.of()))==null
                    && NativeAdBlock.hits==0, "signed non-GET excluded");
                check(ad.interceptRequest(req(home+"data",false,"GET",Map.of("accept","text/html")))==null,
                    "ambiguous text/html not a subdocument");
                check(ad.interceptRequest(req(home+"bundle.js",false,"GET", Map.of()))==null,"site script survives");
                check(ad.interceptRequest(req(home+"payload.json",false,"GET",Map.of()))==null,
                    "JSON extension cannot imply script");
                check(ad.interceptRequest(req(ads+"apis",false,"GET",Map.of("aCCepT","application/json; q=1"))).status()==204,
                    "XHR JSON accept");
                type("xhr");
                check(ad.interceptRequest(req(ads+"docs.js",false,"GET",Map.of("sec-fetch-dest","iframe"))).mime().equals("text/html"),
                    "fetch dest wins over extension");
                type("sub_frame");
                check(ad.interceptRequest(script).mime().equals("application/javascript"),"typed script stays protected");
                type("script");
                check(NativeAdBlock.source.equals(home),"top-level rule context");
                check(ad.interceptRequest(req("https://ads.doubleclick.net/a",false,"GET",Map.of()))!=null, "starter ad host");
                check(ad.interceptRequest(req("https://notdoubleclick.net/a",false,"GET",Map.of()))==null, "domain boundary");
                check(ad.interceptRequest(req(ads+"important",false,"GET",Map.of()))!=null, "important ambiguous");
                check(ad.interceptRequest(req(ads+"allow.js",false,"GET",Map.of()))==null, "engine exception honored");
                check(ad.interceptRequest(req(ads+"broken.js",false,"GET",Map.of()))==null, "optional failure open");
                check(ad.interceptRequest(req("https://api.example/data",false,"GET",Map.of("accept","application/json")))==null,"third-party API");
                check(ad.interceptRequest(req("https://id.example/login",false,"GET",Map.of("sec-fetch-dest","iframe")))==null,"embedded login");
                check(ad.getBlockedCount()==5, "blocked count matches actual decisions");
                var github = new WebAdBlocker(web);
                int[] reloads={0};
                WebAdBlocker paused=new WebAdBlocker(new WebView(){
                    public void reload(){ reloads[0]++; }
                });
                paused.onPageStarted(home);
                paused.toggleSite("different.example");
                paused.toggleSite("legit.example");
                check(paused.interceptRequest(script)==null && reloads[0]==1, "paused for exact site");
                check(!ad.pausedFor("legit.example"), "other tab still active");
                paused.toggleSite("legit.example");
                check(!paused.pausedFor("legit.example") && reloads[0]==2, "resume");
                int before = NativeAdBlock.hits;
                github.onPageStarted("https://github.com/user/repo");
                var bundle = req("https://github.githubassets.com/assets/releases.js",false,"GET",Map.of());
                check(github.interceptRequest(bundle)==null && NativeAdBlock.hits==before,"GitHub bundle");
                check(github.interceptRequest(req("https://api.github.com/repos/u/r/languages",false,"GET",Map.of()))==null
                    && NativeAdBlock.hits==before,"repository languages");
                check(github.interceptRequest(script)!=null,"third-party ads still filtered");
                check(github.interceptRequest(req("https://github.githubassets.com.test/a.js",false,"GET",Map.of()))!=null,
                    "unrelated CDN");
                github.onPageStarted("https://notgithub.com/");
                check(github.interceptRequest(bundle)!=null,"unrelated page");
                AdBlockManager.active=false;
                check(ad.interceptRequest(script)==null,"disabled");
                AdBlockManager.active=true;
                NativeAdBlock.entered=new CountDownLatch(1);
                NativeAdBlock.release=new CountDownLatch(1);
                ad.injectCosmetics(home);
                check(NativeAdBlock.entered.await(2,TimeUnit.SECONDS),"cosmetics runs on another thread");
                check(ad.interceptRequest(script)==null,"loader must not wait for locked native engine");
                ad.onPageStarted(home+"next");
                NativeAdBlock.release.countDown();
                Runnable stale=web.posted.poll(2,TimeUnit.SECONDS);
                check(stale!=null,"cosmetic callback");
                stale.run();
                check(web.evaluated.isEmpty(),"obsolete navigation payload dropped");
                NativeAdBlock.entered=null;
                ad.injectCosmetics(home+"next");
                ad.injectCosmetics(home+"next");
                Runnable fresh=web.posted.poll(2,TimeUnit.SECONDS);
                check(fresh!=null,"next cosmetics");
                fresh.run();
                check(NativeAdBlock.cosmeticHits==2 && web.evaluated.size()==1
                    && web.evaluated.get(0).contains("target.href !== current.href")
                    && !web.evaluated.get(0).contains("void 0;") && web.evaluated.get(0).contains(".ads"),"guarded cosmetic dedup");
                System.exit(0);
            }
        }
        """, "BrowserEntry")


@pytest.fixture(scope="module")
def support_palettes(tmp_path_factory):
    tmp_path = tmp_path_factory.mktemp("heart-theme")
    gl = "org.telegram.ui.Components.Premium.GLIcon."
    android = {
        "app.heartgram.HeartGramPrefs": """public class HeartGramPrefs {
            public static boolean reduce;
            public static final android.content.SharedPreferences store=new android.content.SharedPreferences();
            public static android.content.SharedPreferences prefs(){return store;}
            public static boolean reduceHeavyEffects(){return reduce;}
            public static boolean weakDeviceMode(){return false;}
        }""",
        "android.content.SharedPreferences": """public class SharedPreferences {
            public interface OnSharedPreferenceChangeListener {void onSharedPreferenceChanged(SharedPreferences prefs,String key);}
            public OnSharedPreferenceChangeListener listener;
            public boolean weak;
            public boolean getBoolean(String key,boolean fallback){return "weak_device_mode".equals(key)?weak:fallback;}
            public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){listener=l;}
            public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){if (l==listener) listener=null;}
            public void changed(String key){listener.onSharedPreferenceChanged(this,key);}
        }""",
        "android.content.Context": """public class Context {
            public static final int RECEIVER_NOT_EXPORTED=4;
            public final ContentResolver resolver=new ContentResolver();
            public BroadcastReceiver receiver;
            public ContentResolver getContentResolver(){return resolver;}
            public Intent registerReceiver(BroadcastReceiver r,IntentFilter f){receiver=r;return null;}
            public Intent registerReceiver(BroadcastReceiver r,IntentFilter f,int flags){return registerReceiver(r,f);}
            public void unregisterReceiver(BroadcastReceiver r){if (r==receiver) receiver=null;}
        }""",
        "android.content.ContentResolver": """public class ContentResolver {
            public android.database.ContentObserver observer;
            public void registerContentObserver(android.net.Uri u,boolean descendants,android.database.ContentObserver o){observer=o;}
            public void unregisterContentObserver(android.database.ContentObserver o){if (o==observer) observer=null;}
        }""",
        "android.content.BroadcastReceiver": """public abstract class BroadcastReceiver {
            public abstract void onReceive(Context c,Intent i);
        }""",
        "android.content.Intent": "public class Intent {}",
        "android.content.IntentFilter": "public class IntentFilter {public IntentFilter(String action){}}",
        "android.net.Uri": "public class Uri {}",
        "android.database.ContentObserver": """public class ContentObserver {
            public ContentObserver(android.os.Handler h){}
            public void onChange(boolean self){}
        }""",
        "android.animation.ValueAnimator": "public class ValueAnimator { public static boolean areAnimatorsEnabled(){return true;} }",
        "android.view.animation.OvershootInterpolator": """public class OvershootInterpolator {
            public float getInterpolation(float f){float x=f-1; return x*x*(3*x+2)+1;}
        }""",
        "org.telegram.ui.Components.CubicBezierInterpolator": """public class CubicBezierInterpolator {
            public static final CubicBezierInterpolator DEFAULT=new CubicBezierInterpolator(0.25f,0.1f,0.25f,1);
            public static final CubicBezierInterpolator EASE_OUT_QUINT=new CubicBezierInterpolator(.23f,1,.32f,1);
            final float x1,y1,x2,y2;
            private CubicBezierInterpolator(float x1,float y1,float x2,float y2){this.x1=x1;this.y1=y1;this.x2=x2;this.y2=y2;}
            private float value(float t,float a,float b){return t*(3*a*(1-t)*(1-t)+3*b*(1-t)*t+t*t);}
            public float getInterpolation(float t){
                float lo=0,hi=1;
                for(int i=0;i<20;i++){float mid=(lo+hi)/2;if(value(mid,x1,x2)<t)lo=mid;else hi=mid;}
                return value((lo+hi)/2,y1,y2);
            }
        }""",
        "android.os.Build": "public class Build {public static class VERSION {public static final int SDK_INT=28;} }",
        "android.os.Handler": "public class Handler {public Handler(Looper l){}}",
        "android.os.Looper": "public class Looper {public static Looper getMainLooper(){return new Looper();}}",
        "android.os.PowerManager": """public class PowerManager {public static final String ACTION_POWER_SAVE_MODE_CHANGED="powersave";}""",
        "android.os.SystemClock": "public class SystemClock {public static long now=100;public static long uptimeMillis(){return now;}}",
        "android.provider.Settings": """public class Settings {
            public static class Global {
                public static float SCALE=1;
                public static final String ANIMATOR_DURATION_SCALE="scale";
                public static float getFloat(android.content.ContentResolver c,String key,float def){return SCALE;}
                public static android.net.Uri getUriFor(String k){return new android.net.Uri();}
            }
        }""",
        "android.graphics.Rect": """public class Rect {
            public int right=110,bottom=110;
            public int width(){return right;} public int height(){return bottom;}
        }""",
        "android.view.ViewConfiguration": """public class ViewConfiguration {
            public static ViewConfiguration get(android.content.Context c){return new ViewConfiguration();}
            public int getScaledTouchSlop(){return 8;}
        }""",
        "android.view.ViewTreeObserver": """public class ViewTreeObserver {
            public interface OnScrollChangedListener {void onScrollChanged();}
            public interface OnPreDrawListener {boolean onPreDraw();}
            public OnScrollChangedListener scroll; public OnPreDrawListener draw;
            public boolean isAlive(){return true;}
            public void addOnScrollChangedListener(OnScrollChangedListener listener){scroll=listener;}
            public void removeOnScrollChangedListener(OnScrollChangedListener listener){scroll=null;}
            public void addOnPreDrawListener(OnPreDrawListener listener){draw=listener;}
            public void removeOnPreDrawListener(OnPreDrawListener listener){draw=null;}
        }""",
        "android.view.ViewParent": """public interface ViewParent {
            ViewParent getParent();
            void requestDisallowInterceptTouchEvent(boolean disallow);
        }""",
        "android.view.MotionEvent": """public record MotionEvent(int action,float x,float y,int count) {
            public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5,ACTION_POINTER_UP=6;
            public int getActionMasked(){return action;}
            public int getPointerId(int index){return 9;}
            public int findPointerIndex(int id){return id==9?0:-1;}
            public int getPointerCount(){return count;}
            public float getX(int index){return x;} public float getY(int index){return y;}
            public float getX(){return x;} public float getY(){return y;}
        }""",
        "android.graphics.SurfaceTexture": "public class SurfaceTexture {}",
        "android.graphics.Color": "public class Color {public static final int WHITE=-1,BLACK=0xff000000;}",
        "android.graphics.Shader": "public class Shader {public enum TileMode { CLAMP }}",
        "android.graphics.LinearGradient": """public class LinearGradient extends Shader {
            public final int light, shade;
            public LinearGradient(float a,float b,float c,float d,int x,int y,TileMode mode) {light=x; shade=y;}
        }""",
        "android.graphics.Canvas": """public class Canvas {
            public boolean painted; public int light, shade, stars, starColor;
            public int save(){return 1;} public void translate(float x,float y){}
            public void scale(float x,float y){} public void restore(){}
            public void drawPath(Path p, Paint f){painted = p.closed && f.shader != null;
                if (painted) {light=f.shader.light; shade=f.shader.shade;}
                else if (p.closed && f.alpha>0) {stars++; starColor=f.color;}}
        }""",
        "android.graphics.Path": """public class Path {
            boolean closed; public void moveTo(float x,float y){} public void lineTo(float x,float y){}
            public void cubicTo(float a,float b,float c,float d,float e,float f){}
            public void close(){closed=true;}
        }""",
        "android.graphics.Paint": """public class Paint {
            public static final int ANTI_ALIAS_FLAG=1; LinearGradient shader; int color,alpha;
            public Paint(int f){} public void setShader(Shader s){shader=(LinearGradient)s;}
            public void setColor(int value){color=value;} public void setAlpha(int value){alpha=value;}
        }""",
        "androidx.core.graphics.ColorUtils": """public class ColorUtils {
            static int channel(int x, int n) {return (x>>>n)&255;}
            static double srgb(int v) {double x=v/255.; return x<.04045?x/12.92:Math.pow((x+.055)/1.055,2.4);}
            public static double calculateLuminance(int c) {
                return .2126*srgb(channel(c,16)) + .7152*srgb(channel(c,8)) + .0722*srgb(channel(c,0));
            }
            public static double calculateContrast(int a,int b) {
                double x=calculateLuminance(a)+.05,y=calculateLuminance(b)+.05;
                return Math.max(x,y)/Math.min(x,y);
            }
            public static int blendARGB(int a,int b,float f){
                int c=0; for(int n=0;n<32;n+=8)c|=((int)(channel(a,n)*(1-f)+channel(b,n)*f))<<n; return c;
            }
            public static int compositeColors(int a,int b) {
                int alpha=a>>>24, c=0xff000000;
                for(int n=0;n<24;n+=8)c|=((channel(a,n)*alpha+channel(b,n)*(255-alpha))/255)<<n;
                return c;
            }
        }""",
        "android.view.View": """public class View implements ViewParent {
            public static final int VISIBLE=0, INVISIBLE=4, GONE=8, IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS=4;
            int visibility; public float alpha=1; boolean attached;
            public int redraws,winy; public boolean disallowed;
            public ViewParent parent;
            public final ViewTreeObserver tree = new ViewTreeObserver();
            public final android.content.Context context;
            public Runnable pending; public long delay;
            public void invalidate(){redraws++;}
            public View(android.content.Context c){context=c;}
            public android.content.Context getContext(){return context;}
            public void setImportantForAccessibility(int v){}
            public void setClickable(boolean v){}
            public boolean performClick(){return false;}
            public boolean onTouchEvent(MotionEvent event){return false;}
            public ViewParent getParent(){return parent;}
            public void requestDisallowInterceptTouchEvent(boolean value) {
                disallowed=value;
                if(parent!=null)parent.requestDisallowInterceptTouchEvent(value);
            }
            public ViewTreeObserver getViewTreeObserver(){return tree;}
            public boolean getGlobalVisibleRect(android.graphics.Rect r){return isShown();}
            public void getLocationInWindow(int[] xy){xy[1]=winy;}
            public int vsync=16;
            public void postOnAnimation(Runnable r){pending=r;delay=vsync;}
            public boolean postDelayed(Runnable r,long d){pending=r;delay=d;return true;}
            public boolean removeCallbacks(Runnable r){if(pending==r)pending=null;return true;}
            public void runDelayed(){Runnable r=pending;pending=null;r.run();}
            public void setVisibility(int v){visibility=v;}
            public int getVisibility(){return visibility;}
            public void setAlpha(float a){alpha=a;}
            public boolean isShown(){return visibility==VISIBLE;}
            public int getWindowVisibility(){return VISIBLE;}
            public boolean isAttachedToWindow(){return attached;}
            public void onVisibilityAggregated(boolean b){}
            protected void onAttachedToWindow(){attached=true;}
            protected void onDetachedFromWindow(){attached=false;}
            public void attach(){onAttachedToWindow();}
            public void detach(){onDetachedFromWindow();}
            protected void onDraw(android.graphics.Canvas c){}
            public void draw(android.graphics.Canvas c){onDraw(c);}
            public int getWidth(){return 110;} public int getHeight(){return 110;}
        }""",
        "android.view.Gravity": "public class Gravity {public static final int CENTER=17;}",
        "android.widget.FrameLayout": """public class FrameLayout extends android.view.View {
            public static class LayoutParams {
                public static final int MATCH_PARENT=-1; public LayoutParams(int w,int h){} public LayoutParams(int w,int h,int g){}
            }
            public java.util.List<android.view.View> children=new java.util.ArrayList<>();
            public FrameLayout(android.content.Context c){super(c);}
            public void addView(android.view.View v,LayoutParams l){children.add(v);v.parent=this;}
        }""",
        "org.telegram.ui.ActionBar.Theme": """public class Theme {
            public static final int key_dialogBackground=0,key_featuredStickers_addButton=1;
            public interface Colorable {
                void updateColors();
                default void addColorKeys(java.util.HashSet<Integer> set){}
            }
            public interface ResourcesProvider{int color(int key);}
            public static int getColor(int i,ResourcesProvider r){
                return r!=null?r.color(i):i==key_dialogBackground?0xff141922:0xff3277ad;
            }
        }""",
        gl+"Icon3D": "public class Icon3D { public static final int TYPE_SUPPORT_HEART=6; }",
        "android.view.animation.AnimationUtils": """public class AnimationUtils {
            public static long currentAnimationTimeMillis(){return android.os.SystemClock.now;}
        }""",
        gl+"GLIconRenderer": """public class GLIconRenderer {
            public static final int DIALOG_STYLE=1;
            public float angleX,angleY;
            public void setSupportPose(float x,float y){angleX=x;angleY=y;}
            public int colorsSet,light,shade;
            public void setSupportMaterial(int a,int b){light=a; shade=b; colorsSet++;}
        }""",
        gl+"GLIconTextureView": """public class GLIconTextureView extends android.view.View {
            public final GLIconRenderer mRenderer=new GLIconRenderer();
            public final int kind; public int stops, frames; public boolean idle=true, paused=true;
            public GLIconTextureView(android.content.Context c,int s,int t){super(c);kind=t;}
            public void setIdleAnimationEnabled(boolean v){idle=v;}
            protected final void requestSupportFrame(){frames++;}
            public void updateColors(){throw new AssertionError("child overrides the parent palette");}
            public void startBackAnimation(){}
            public void setPaused(boolean p){paused=p;}
            public void stopThread(){stops++;}
            protected int getMaxFrameRate(){return 60;}
            protected int getMaxRenderSize(){return Integer.MAX_VALUE;}
            protected int getMsaaSamples(){return 4;}
            public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture s,int w,int h){}
            public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture s){}
            public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture s){return true;}
            protected void onRenderError(){}
            public void fail(){onRenderError();}
        }""",
    }
    run_java(tmp_path, [SUPPORT/"HeartGramSupportHeartView.java"], android, """
        import android.content.Context;
        import android.graphics.*;
        import android.view.View;
        import android.view.MotionEvent;
        import android.os.SystemClock;
        import android.provider.Settings;
        import org.telegram.ui.Components.Premium.GLIcon.*;
        import org.telegram.ui.ActionBar.Theme;
        import androidx.core.graphics.ColorUtils;
        class HeartEntry {
            static void yes(boolean c){if(!c)throw new AssertionError();}
            static final class LiveTheme implements Theme.ResourcesProvider {
                int accent=0xffd14f56, surface=0xff21161b;
                int accentReads, backgroundReads;
                public int color(int key) {
                    if(key==Theme.key_featuredStickers_addButton){accentReads++; return accent;}
                    if(key==Theme.key_dialogBackground){backgroundReads++; return surface;}
                    throw new AssertionError("wrong theme token");
                }
            }
            static void touch(View v,int action,float x,float y,int n){
                SystemClock.now+=40;
                yes(v.onTouchEvent(new MotionEvent(action,x,y,n)));
            }
            static int channel(int c,int shift){return (c>>>shift)&255;}
            static void snapshot(StringBuilder output,String name,LiveTheme theme,View fallback,GLIconTextureView mesh,int dominant){
                Canvas drawn=new Canvas();
                fallback.draw(drawn);
                yes(drawn.painted && drawn.light==mesh.mRenderer.light && drawn.shade==mesh.mRenderer.shade);
                yes(ColorUtils.calculateLuminance(drawn.light)>ColorUtils.calculateLuminance(drawn.shade));
                for(int n=0;n<=16;n+=8){
                    if (n!=dominant) yes(channel(drawn.light,dominant)>channel(drawn.light,n));
                }
                output.append(String.format("%s %08x %08x %08x%n", name,theme.surface,drawn.light,drawn.shade));
            }
            public static void main(String[] args) throws Exception {
                var theme=new LiveTheme();
                var heart=new HeartGramSupportHeartView(new Context(),theme,110);
                var fallback=heart.children.get(1);
                var mesh=(GLIconTextureView)heart.children.get(2);
                var stars=heart.children.get(0);
                yes(mesh.kind==Icon3D.TYPE_SUPPORT_HEART && !mesh.idle);
                yes(fallback.getVisibility()==View.VISIBLE);
                var keys=new java.util.HashSet<Integer>();
                heart.addColorKeys(keys);
                yes(keys.equals(java.util.Set.of(Theme.key_dialogBackground,Theme.key_featuredStickers_addButton)));
                var output=new StringBuilder();
                snapshot(output,"dark-red",theme,fallback,mesh,16);
                yes(mesh.frames==1 && mesh.mRenderer.colorsSet==1 && fallback.redraws==1);
                heart.attach();
                heart.updateColors();
                mesh.updateColors();
                yes(mesh.frames==1 && fallback.redraws==1);
                theme.accent=0xffa7c7ff; // representative resolved primary_dark/Monet role
                theme.surface=0xff151c29;
                heart.updateColors();
                snapshot(output,"monet-blue",theme,fallback,mesh,0);
                yes(mesh.frames==2 && mesh.mRenderer.colorsSet==2 && fallback.redraws==2);
                heart.updateColors();
                yes(mesh.frames==2 && fallback.redraws==2);
                theme.accent=0xffac5b76;
                theme.surface=0xfffff0f4;
                heart.updateColors();
                snapshot(output,"light-rose",theme,fallback,mesh,16);
                yes(mesh.frames==3 && mesh.mRenderer.colorsSet==3 && fallback.redraws==3);
                theme.surface=0xff251a21; // same accent, new background still needs one refresh
                heart.updateColors();
                snapshot(output,"dark-rose",theme,fallback,mesh,16);
                yes(mesh.frames==4 && mesh.mRenderer.colorsSet==4 && fallback.redraws==4);
                theme.accent=0x40b48597; // low-contrast transparent accent; preserve hue and lift it
                heart.updateColors();
                snapshot(output,"transparent-rose",theme,fallback,mesh,16);
                yes(mesh.frames==5 && fallback.redraws==5 && theme.accentReads==theme.backgroundReads);
                java.nio.file.Files.writeString(java.nio.file.Path.of(args[0]), output.toString());
                Canvas c=new Canvas();
                fallback.draw(c);
                yes(c.painted);
                mesh.attach();
                SurfaceTexture a=new SurfaceTexture(), b=new SurfaceTexture();
                mesh.onSurfaceTextureAvailable(a,110,110);
                mesh.onSurfaceTextureUpdated(b);
                yes(fallback.getVisibility()==View.VISIBLE && !mesh.paused);
                mesh.onSurfaceTextureUpdated(a);
                yes(fallback.getVisibility()==View.INVISIBLE);
                mesh.tree.draw.onPreDraw();
                // Match the native pattern: repeat a full turn, and go idle between turns.
                yes(mesh.pending!=null && mesh.delay==2000);
                int initialFrames=mesh.frames;
                SystemClock.now+=mesh.delay; mesh.runDelayed();
                yes(mesh.frames==initialFrames && mesh.delay==mesh.vsync);
                float travelled=0;
                long roundStart=SystemClock.now;
                float fastest=0, latest=0;
                int steps=0;
                while(mesh.delay==mesh.vsync && steps++<510){
                    float before=mesh.mRenderer.angleX;
                    SystemClock.now+=mesh.delay; mesh.runDelayed();
                    latest=(mesh.mRenderer.angleX-before+360f)%360f;
                    yes(latest>=0 && latest<3f);
                    fastest=Math.max(latest,fastest);
                    travelled+=latest;
                }
                yes(Math.abs(travelled-360)<.02 && fastest>1f && latest<.1f);
                yes(mesh.pending!=null && mesh.delay==2000 && SystemClock.now-roundStart==8000);
                SystemClock.now+=mesh.delay; mesh.runDelayed();
                SystemClock.now+=mesh.delay; mesh.runDelayed();
                for(int frame=0; frame<10 && mesh.mRenderer.angleX==0; frame++){
                    SystemClock.now+=mesh.delay; mesh.runDelayed();
                }
                float frozen=mesh.mRenderer.angleX;
                yes(frozen>0 && frozen<3); // the second turn started too
                mesh.tree.scroll.onScrollChanged();
                yes(mesh.mRenderer.angleX==frozen && mesh.pending!=null && mesh.delay>2000);
                var idleDuringFling=mesh.pending;
                mesh.winy+=7; mesh.tree.draw.onPreDraw();
                yes(mesh.pending==idleDuringFling);
                int oldFrames=mesh.frames;
                SystemClock.now+=33; mesh.runDelayed();
                yes(mesh.pending!=null && mesh.frames==oldFrames); // quiet period, no GL draw

                // Empty corners remain owned by the host ScrollView/BottomSheet.
                yes(!mesh.onTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN,4,4,1)));
                yes(!heart.disallowed && mesh.mRenderer.angleX==frozen);
                yes(HeartGramSupportHeartView.hitsHeart(55,55,110,110,90,0));
                yes(!HeartGramSupportHeartView.hitsHeart(87,55,110,110,90,0));
                yes(HeartGramSupportHeartView.dragGain(8f,8f)==0f);
                yes(HeartGramSupportHeartView.dragGain(8.001f,8f)<.001f);

                touch(mesh,MotionEvent.ACTION_DOWN,55,55,1);
                yes(heart.disallowed && mesh.pending==null);
                touch(mesh,MotionEvent.ACTION_MOVE,55,62,1);
                yes(mesh.mRenderer.angleY==0 && mesh.mRenderer.angleX==frozen);
                touch(mesh,MotionEvent.ACTION_MOVE,55,64,1);
                yes(mesh.mRenderer.angleY<0 && mesh.mRenderer.angleY>-1f);
                touch(mesh,MotionEvent.ACTION_MOVE,55,102,1);
                yes(mesh.mRenderer.angleY<-35f && mesh.mRenderer.angleX==frozen);
                yes(heart.disallowed && stars.pending!=null);
                var roseStars=new Canvas();
                stars.draw(roseStars);
                yes(roseStars.stars>10 && roseStars.stars<=28);
                theme.accent=0xff4b87e2;
                heart.updateColors();
                var blueStars=new Canvas();
                stars.draw(blueStars);
                yes(blueStars.stars==roseStars.stars && blueStars.starColor!=roseStars.starColor);
                touch(mesh,MotionEvent.ACTION_UP,55,102,1);
                yes(!heart.disallowed && mesh.delay==mesh.vsync);
                while(mesh.delay==mesh.vsync){SystemClock.now+=mesh.delay;mesh.runDelayed();}
                yes(mesh.mRenderer.angleY==0 && mesh.mRenderer.angleX==0 && mesh.delay==2000);
                // Multiple complete cycles while the GL scene rests have no blank
                // frames and request no additional GL draws.
                int drawsBefore = mesh.frames;
                for (int frame=0;frame<540;frame++) {
                    SystemClock.now+=16;
                    stars.runDelayed();
                    var ambient=new Canvas();
                    stars.draw(ambient);
                    yes(ambient.stars>10 && stars.pending!=null && mesh.frames==drawsBefore);
                }

                touch(mesh,MotionEvent.ACTION_DOWN,55,55,1);
                touch(mesh,MotionEvent.ACTION_MOVE,55,-80,1);
                yes(mesh.mRenderer.angleY==62);
                touch(mesh,MotionEvent.ACTION_CANCEL,55,-80,1);
                yes(!heart.disallowed && stars.pending!=null);
                while(mesh.delay==mesh.vsync){SystemClock.now+=mesh.delay;mesh.runDelayed();}
                yes(mesh.mRenderer.angleY==0);

                touch(mesh,MotionEvent.ACTION_DOWN,52,54,1);
                touch(mesh,MotionEvent.ACTION_MOVE,94,58,1);
                float grabbed=mesh.mRenderer.angleX;
                yes(grabbed<-24 && grabbed>-26 && mesh.mRenderer.angleY<0);
                touch(mesh,MotionEvent.ACTION_POINTER_DOWN,97,60,2);
                yes(!heart.disallowed && mesh.delay==mesh.vsync);
                touch(mesh,MotionEvent.ACTION_MOVE,100,60,1);
                yes(mesh.mRenderer.angleX==grabbed);
                touch(mesh,MotionEvent.ACTION_UP,100,60,1);
                while(mesh.delay==mesh.vsync){SystemClock.now+=mesh.delay;mesh.runDelayed();}
                yes(mesh.mRenderer.angleX==0 && mesh.mRenderer.angleY==0);

                touch(mesh,MotionEvent.ACTION_DOWN,52,54,1);
                yes(mesh.mRenderer.angleX==0 && mesh.pending==null);
                touch(mesh,MotionEvent.ACTION_MOVE,121,54,1);
                float released=mesh.mRenderer.angleX;
                // Horizontal travel still follows the finger through the renderer's negative yaw.
                yes(Math.abs(released+61f*80f/110f)<.01 && Math.sin(Math.toRadians(-released))>0);
                touch(mesh,MotionEvent.ACTION_UP,121,54,1);
                yes(mesh.mRenderer.angleX==released && !heart.disallowed && mesh.delay==mesh.vsync);
                SystemClock.now+=mesh.delay; mesh.runDelayed();
                yes(mesh.mRenderer.angleX>released && mesh.mRenderer.angleX<0);
                boolean overshot=false;
                long springStart=SystemClock.now-mesh.vsync;
                while(mesh.delay==mesh.vsync && SystemClock.now-springStart<600){
                    SystemClock.now+=mesh.delay; mesh.runDelayed();
                    overshot|=mesh.mRenderer.angleX>0;
                }
                yes(overshot && SystemClock.now-springStart>=600 && SystemClock.now-springStart<600+mesh.vsync);
                yes(mesh.mRenderer.angleX==0 && mesh.mRenderer.angleY==0 && mesh.delay==2000);

                touch(mesh,MotionEvent.ACTION_DOWN,67,55,1);
                touch(mesh,MotionEvent.ACTION_MOVE,1,55,1);
                yes(Math.abs(mesh.mRenderer.angleX-58f*80f/110f)<.01);
                // An unrelated scroll callback leaves the captured drag alone, moving the
                // actual view ends it and releases its parent.
                mesh.tree.scroll.onScrollChanged();
                yes(heart.disallowed);
                mesh.winy+=5; mesh.tree.draw.onPreDraw();
                yes(!heart.disallowed && stars.pending!=null);
                touch(mesh,MotionEvent.ACTION_UP,1,55,1);

                touch(mesh,MotionEvent.ACTION_DOWN,55,55,1);
                touch(mesh,MotionEvent.ACTION_UP,55,55,1);
                // At a displaced pose a tap springs straight back.
                while(mesh.delay==mesh.vsync){SystemClock.now+=mesh.delay;mesh.runDelayed();}
                yes(mesh.mRenderer.angleX==0);

                mesh.vsync=8; // high-refresh panel
                touch(mesh,MotionEvent.ACTION_DOWN,77,29,1);
                touch(mesh,MotionEvent.ACTION_UP,77,29,1);
                yes(mesh.mRenderer.angleX==0 && mesh.pending!=null && mesh.delay==mesh.vsync);
                long tapStart=SystemClock.now;
                SystemClock.now+=mesh.delay; mesh.runDelayed();
                yes(mesh.mRenderer.angleX<0 && mesh.mRenderer.angleY>0);
                int count=0;
                while(mesh.delay==mesh.vsync && count++<110){SystemClock.now+=mesh.delay;mesh.runDelayed();}
                yes(SystemClock.now-tapStart>=820 && SystemClock.now-tapStart<820+2*mesh.vsync && mesh.delay==2000);
                yes(mesh.mRenderer.angleX==0 && mesh.mRenderer.angleY==0);

                // An in-flight render cannot skip a whole turn if the UI thread stalls.
                SystemClock.now+=mesh.delay; mesh.runDelayed();
                SystemClock.now+=1900; mesh.runDelayed();
                yes(mesh.mRenderer.angleX>0 && mesh.mRenderer.angleX<4);

                Settings.Global.SCALE=0;
                heart.context.resolver.observer.onChange(false);
                yes(mesh.pending==null && stars.pending==null && !heart.disallowed);
                yes(!mesh.onTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN,55,55,1)));
                mesh.performClick();
                yes(mesh.mRenderer.angleX==0 && mesh.pending==null);
                Settings.Global.SCALE=1;
                heart.context.resolver.observer.onChange(false);
                yes(mesh.pending!=null);
                app.heartgram.HeartGramPrefs.reduce=true;
                heart.context.receiver.onReceive(heart.context,new android.content.Intent());
                yes(mesh.paused && mesh.pending==null && mesh.getVisibility()==View.GONE &&
                    fallback.getVisibility()==View.VISIBLE);
                app.heartgram.HeartGramPrefs.reduce=false;
                app.heartgram.HeartGramPrefs.store.changed("battery_saver_effects");
                yes(mesh.getVisibility()==View.VISIBLE && !mesh.paused);
                app.heartgram.HeartGramPrefs.store.weak=true;
                app.heartgram.HeartGramPrefs.store.changed("weak_device_mode");
                yes(mesh.paused && mesh.pending==null);
                app.heartgram.HeartGramPrefs.store.weak=false;
                app.heartgram.HeartGramPrefs.store.changed(null);
                yes(mesh.getVisibility()==View.VISIBLE && !mesh.paused);
                mesh.onVisibilityAggregated(false);
                yes(mesh.paused && stars.pending==null);
                mesh.fail();
                mesh.onSurfaceTextureUpdated(a);
                yes(fallback.getVisibility()==View.VISIBLE && mesh.alpha==0);
                mesh.onVisibilityAggregated(true);
                mesh.onSurfaceTextureAvailable(b,110,110);
                mesh.onSurfaceTextureUpdated(b);
                yes(fallback.getVisibility()==View.INVISIBLE && mesh.alpha==1);
                mesh.onSurfaceTextureDestroyed(b);
                yes(fallback.getVisibility()==View.VISIBLE);
                mesh.detach();
                yes(mesh.paused && mesh.stops==1 && mesh.pending==null &&
                    mesh.tree.scroll==null && mesh.tree.draw==null);
                heart.detach();
                yes(heart.context.resolver.observer==null && heart.context.receiver==null &&
                    app.heartgram.HeartGramPrefs.store.listener==null);
                app.heartgram.HeartGramPrefs.reduce=true;
                var light=new HeartGramSupportHeartView(new Context(),theme,110);
                var staticFallback=light.children.get(1);
                yes(light.children.size()==3 && light.children.get(2).getVisibility()==View.GONE &&
                    staticFallback.getVisibility()==View.VISIBLE && light.children.get(0).pending==null);
                staticFallback.draw(c);
                int initial=c.light;
                theme.accent=0xff344cef;
                light.updateColors();
                staticFallback.draw(c);
                yes(staticFallback.redraws==2 && c.light!=initial && channel(c.light,0)>channel(c.light,16));
            }
        }
        """, "app.heartgram.badges.HeartEntry", (tmp_path / "palette.txt",))
    return {name: tuple(int(c, 16) for c in colors) for name, *colors in
            (line.split() for line in (tmp_path / "palette.txt").read_text().splitlines())}


def test_support_view_fallback_lifecycle(support_palettes):
    assert set(support_palettes) == {"dark-red", "monet-blue", "light-rose", "dark-rose", "transparent-rose"}
    sheet = (SUPPORT/"HeartGramSupportSheet.java").read_text()
    assert "new HeartGramSupportHeartView(context, fragment.getResourceProvider(), dp(SUPPORT_HEART_DP))" in sheet
    assert "SUPPORT_HEART_DP = 160" in sheet and "SUPPORT_HEADER_DP = 128" in sheet
    assert "dp(customBadge ? 106 : SUPPORT_HEADER_DP)" in sheet
    assert "HeartGramBadgeSheet.createEmojiView" in sheet
    assert "ThemeBind.backgroundColor(root, Theme.key_dialogBackground, fragment.getResourceProvider())" in sheet
    ui = JAVA / "org/telegram/ui"
    assert "((Theme.Colorable) view).updateColors();" in (ui / "ActionBar/ThemeBind.java").read_text()
    assert "id == NotificationCenter.didSetNewTheme" in (ui / "LaunchActivity.java").read_text()
    render = (ui / "Components/Premium/GLIcon/GLIconRenderer.java").read_text()
    assert "Matrix.rotateM(mRotationMatrix, 0, -angleX - angleX3, 0, 1.0f, 0)" in render
    assert "private volatile SupportMaterial supportMaterial;" in render
    assert render.count("final SupportMaterial material = supportMaterial;") == 1
    assert "material.light()" in render and "material.shade()" in render
    for theme in ("monet_dark", "monet_light", "monet_dark_gram"):
        text = (ROOT / f"TMessagesProj/src/main/assets/{theme}.attheme").read_text()
        assert "featuredStickers_addButton=" in text and "dialogBackground=" in text
    assert "TYPE_SUPPORT_HEART" not in (SUPPORT/"HeartGramBadgeSheet.java").read_text()


@pytest.mark.parametrize("samples,size", [(0, 220), (4, 512)])
def test_support_shader_draws_real_mesh_on_host_gles(support_palettes, samples, size):
    import ctypes as c
    import math
    import struct
    import zlib
    from ctypes.util import find_library

    angle = os.environ.get("HG_ANGLE_DIR") if os.name == "nt" else None

    def library(name):
        if angle:
            return c.WinDLL(str(Path(angle).resolve() / ("lib" + name + ".dll")))
        path = find_library(name)
        if path is None:
            pytest.skip(f"{name} is unavailable")
        return c.CDLL(path)

    def bind(lib, name, result, *arguments):
        method = getattr(lib, name)
        method.restype = result
        method.argtypes = arguments
        return method

    egl, gl = library("EGL"), library("GLESv2")
    ptr, integer, uint, floating = c.c_void_p, c.c_int, c.c_uint, c.c_float
    intptr = c.POINTER(integer)
    try:
        if angle:
            display = bind(egl, "eglGetDisplay", ptr, ptr)(None)
        else:
            display = bind(egl, "eglGetPlatformDisplay", ptr, uint, ptr, ptr)(0x31DD, None, None)
    except AttributeError:
        pytest.skip("No EGL surfaceless platform API")
    init = bind(egl, "eglInitialize", uint, ptr, intptr, intptr)
    if not display or not init(display, None, None):
        pytest.skip("No surfaceless EGL driver")
    terminate = bind(egl, "eglTerminate", uint, ptr)
    destroy_context = bind(egl, "eglDestroyContext", uint, ptr, ptr)
    destroy_surface = bind(egl, "eglDestroySurface", uint, ptr, ptr)
    make_current = bind(egl, "eglMakeCurrent", uint, ptr, ptr, ptr, ptr)
    attrs = (integer * 19)(0x3033, 1, 0x3040, 4, 0x3024, 8, 0x3023, 8, 0x3022, 8,
                           0x3021, 8, 0x3025, 16, 0x3032, int(samples > 0), 0x3031, samples, 0x3038)
    config, count, context, surface = ptr(), integer(), None, None
    try:
        assert bind(egl, "eglBindAPI", uint, uint)(0x30A0)
        assert bind(egl, "eglChooseConfig", uint, ptr, intptr, c.POINTER(ptr), integer, intptr)(
            display, attrs, c.byref(config), 1, c.byref(count))
        if not count.value:
            pytest.skip("No RGBA GLES2 pbuffer configuration")
        context = bind(egl, "eglCreateContext", ptr, ptr, ptr, ptr, intptr)(
            display, config, None, (integer*3)(0x3098, 2, 0x3038))
        surface = bind(egl, "eglCreatePbufferSurface", ptr, ptr, ptr, intptr)(
            display, config, (integer*5)(0x3057, size, 0x3056, size, 0x3038))
        assert context and surface and make_current(display, surface, surface, context)

        assets = ROOT / "TMessagesProj/src/main/assets"
        shaders = assets / "shaders"
        program = bind(gl, "glCreateProgram", uint)()
        for shader_type, file in [(0x8B31, "support_heart.vert.glsl"), (0x8B30, "support_heart.frag.glsl")]:
            shader = bind(gl, "glCreateShader", uint, uint)(shader_type)
            source = c.c_char_p((shaders/file).read_bytes())
            bind(gl, "glShaderSource", None, uint, integer, c.POINTER(c.c_char_p), intptr)(
                shader, 1, c.byref(source), None)
            bind(gl, "glCompileShader", None, uint)(shader)
            status = integer()
            bind(gl, "glGetShaderiv", None, uint, uint, intptr)(shader, 0x8B81, c.byref(status))
            log = c.create_string_buffer(1024)
            bind(gl, "glGetShaderInfoLog", None, uint, integer, intptr, ptr)(shader, len(log), None, log)
            assert status.value, log.value.decode()
            bind(gl, "glAttachShader", None, uint, uint)(program, shader)
        bind(gl, "glLinkProgram", None, uint)(program)
        status = integer()
        bind(gl, "glGetProgramiv", None, uint, uint, intptr)(program, 0x8B82, c.byref(status))
        assert status.value
        bind(gl, "glUseProgram", None, uint)(program)

        # Check the combined Android path selects the same mesh being drawn here.
        icon = (JAVA/"org/telegram/ui/Components/Premium/GLIcon/Icon3D.java").read_text()
        assert "new SupportHeartMesh(context, SUPPORT_HEART_ASSET, mVerticesHandle, mNormalCoordinateHandle)" in icon
        assert "supportHeartMesh.draw()" in icon
        assert '"models/support_heart.binobj"' in icon
        buffers = (uint * 2)()
        bind(gl, "glGenBuffers", None, integer, c.POINTER(uint))(2, buffers)

        def upload(asset, welded):
            with asset.open("rb") as model:
                def read_int():
                    return struct.unpack(">i", model.read(4))[0]

                def read_floats():
                    n = read_int()
                    return struct.unpack(f">{n}f", model.read(n * 4))

                positions, _, normals, faces = read_floats(), read_floats(), read_floats(), read_int()
                assert faces > 0 and faces % 3 == 0
                refs = list(struct.iter_unpack(">iii", model.read()))
                gl_bind = bind(gl, "glBindBuffer", None, uint, uint)
                gl_data = bind(gl, "glBufferData", None, uint, c.c_ssize_t, ptr, uint)
                location = bind(gl, "glGetAttribLocation", integer, uint, c.c_char_p)
                gl_enable = bind(gl, "glEnableVertexAttribArray", None, uint)
                gl_attrib = bind(gl, "glVertexAttribPointer", None, uint, integer, uint, c.c_ubyte, integer, ptr)
                if welded:
                    assert len(positions) == len(normals)
                    assert all(p == n and uv == 0 for p, uv, n in refs)
                    interleaved = (floating * (len(positions)*2))(
                        *(v for i in range(0,len(positions),3) for v in positions[i:i+3]+normals[i:i+3]))
                    indices = (c.c_uint16 * faces)(*(p for p, _, _ in refs))
                    gl_bind(0x8892, buffers[0])
                    gl_data(0x8892, c.sizeof(interleaved), interleaved, 0x88E4)
                    gl_bind(0x8893, buffers[1])
                    gl_data(0x8893, c.sizeof(indices), indices, 0x88E4)
                    for field, offset in ((b"vPosition",0),(b"a_Normal",12)):
                        loc = location(program, field)
                        assert loc >= 0
                        gl_enable(loc)
                        gl_attrib(loc, 3, 0x1406, 0, 24, offset)
                else:
                    values = [[], []]
                    for i, _, n in refs:
                        assert 0 <= i < len(positions) // 3 and 0 <= n < len(normals) // 3
                        values[0].extend(positions[i*3:i*3+3])
                        values[1].extend(normals[n*3:n*3+3])
                    for field, data, buffer in zip((b"vPosition", b"a_Normal"), values, buffers):
                        points = (floating * len(data))(*data)
                        gl_bind(0x8892, buffer)
                        gl_data(0x8892, c.sizeof(points), points, 0x88E4)
                        loc = location(program, field)
                        assert loc >= 0
                        gl_enable(loc)
                        gl_attrib(loc, 3, 0x1406, 0, 0, None)
            return faces

        uniform = bind(gl, "glGetUniformLocation", integer, uint, c.c_char_p)
        matrix = bind(gl, "glUniformMatrix4fv", None, integer, integer, c.c_ubyte, c.POINTER(floating))
        mvp, world = (uniform(program, name) for name in (b"uMVPMatrix", b"world"))
        uplight, downlight = (uniform(program, name) for name in (b"gradientColor1", b"gradientColor2"))
        color = bind(gl, "glUniform3f", None, integer, floating, floating, floating)
        draw = bind(gl, "glDrawArrays", None, uint, integer, integer)
        indexed_draw = bind(gl, "glDrawElements", None, uint, integer, uint, ptr)
        clear = bind(gl, "glClear", None, uint)
        read = bind(gl, "glReadPixels", None, integer, integer, integer, integer, uint, uint, ptr)
        bind(gl, "glViewport", None, integer, integer, integer, integer)(0, 0, size, size)
        bind(gl, "glEnable", None, uint)(0x0B71)
        bind(gl, "glClearColor", None, floating, floating, floating, floating)(0, 0, 0, 0)

        def render(faces, yaw, theme, indexed=False):
            # Real Android GLIconRenderer: 53.13° vertical FOV, eye at z=100, near/far=1/200.
            angle = math.radians(yaw)
            sn, cs = math.sin(angle), math.cos(angle)
            d = 201 / 199
            transform = (floating * 16)(2*cs, 0, d*sn, sn, 0, 2, 0, 0, 2*sn, 0, -d*cs, -cs, 0, 0, 100*d-400/199, 100)
            rotation = (floating * 16)(cs,0,-sn,0,0,1,0,0,sn,0,cs,0,0,0,0,1)
            matrix(mvp, 1, 0, transform)
            matrix(world, 1, 0, rotation)
            _, light, shade = theme

            def rgb(argb):
                return [((argb >> shift) & 255) / 255. for shift in (16,8,0)]

            color(uplight, *rgb(light))
            color(downlight, *rgb(shade))
            clear(0x4000 | 0x0100)
            if indexed:
                indexed_draw(4, faces, 0x1403, None)
            else:
                draw(4, 0, faces)
            pixels = (c.c_uint8 * (size * size * 4))()
            read(0, 0, size, size, 0x1908, 0x1401, pixels)
            assert bind(gl, "glGetError", uint)() == 0
            return bytes(pixels)

        def mask(pixels):
            return {i for i, a in enumerate(pixels[3::4]) if a == 255}

        def jumps(pixels):
            # Ignore contour transitions; compare max-channel jumps *inside* the mesh.
            diffs = []
            for y in range(size//3, 2*size//3):
                for x in range(size//3 + 1, 2*size//3):
                    i = 4*(y*size+x)
                    if pixels[i+3] == pixels[i-1] == 255:
                        diffs.append(max(abs(pixels[i+k]-pixels[i-4+k]) for k in range(3)))
            assert len(diffs) > 400
            return sum(d > 10 for d in diffs)/len(diffs)

        previews = os.environ.get("HG_HEART_PREVIEW_DIR")

        def preview(pixels, label, yaw):
            if not previews:
                return
            # Export original RGBA pixels for a labeled proof sheet, never recolor a render.
            path = Path(previews)
            path.mkdir(parents=True, exist_ok=True)
            def chunk(tag, payload):
                return struct.pack('>I',len(payload))+tag+payload+struct.pack('>I',zlib.crc32(tag+payload))
            scan = b''.join(b'\0'+pixels[y*size*4:(y+1)*size*4] for y in range(size-1,-1,-1))
            (path/f"{label}-{yaw:+}.png").write_bytes(
                b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>2I5B',size,size,8,6,0,0,0))
                +chunk(b'IDAT',zlib.compress(scan))+chunk(b'IEND',b''))

        angles = (0, 25, -25)
        original = upload(assets/"models/heart.binobj", False)
        legacy = {yaw: render(original, yaw, support_palettes["dark-red"]) for yaw in angles}
        bind(gl, "glEnable", None, uint)(0x0B44)  # GL_CULL_FACE on the closed support mesh
        replacement = upload(assets/"models/support_heart.binobj", True)
        for yaw, before in legacy.items():
            if not samples:
                assert jumps(before) > .10  # Reproduce the old fan at the original resolution.
            preview(before, "legacy", yaw)
            for theme, pair in support_palettes.items():
                pixels = render(replacement, yaw, pair, indexed=True)
                old_mask, new_mask = mask(before), mask(pixels)
                assert len(old_mask & new_mask) / len(old_mask | new_mask) > .97
                assert pixels[3] == 0
                pixel = pixels[4*(size*(size//2)+size//2):][:4]
                assert pixel[3] == 255
                assert pixel[2] > pixel[0] if theme == "monet-blue" else pixel[0] > pixel[1]
                assert jumps(pixels) < .02, (theme, yaw, jumps(pixels))
                if samples:
                    # Count resolved antialiased edge pixels, not just EGL capability flags.
                    assert sum(0 < a < 255 for a in pixels[3::4]) > size * .7
                preview(pixels, theme + ("-msaa" if samples else ""), yaw)

        # The idle animation now visits the back and both sides of the actual indexed mesh.
        # A flat billboard would vanish edge-on, a one-sided shell would vanish on the back.
        areas = {}
        for yaw in range(0, 360, 15):
            frame = render(replacement, yaw, support_palettes["monet-blue"], indexed=True)
            assert frame[3] == 0 and frame[4 * (size * (size // 2) + size // 2) + 3] == 255, yaw
            areas[yaw] = len(mask(frame))
            assert areas[yaw] > size * size * .04, yaw
        assert .98 < areas[180] / areas[0] < 1.02
        assert .2 < areas[90] / areas[0] < .8
        assert .98 < areas[270] / areas[90] < 1.02
    finally:
        make_current(display, None, None, None)
        if context:
            destroy_context(display, context)
        if surface:
            destroy_surface(display, surface)
        terminate(display)


def test_support_gpu_waits_without_swapping_and_coalesces_wakes(tmp_path):
    file = JAVA / "org/telegram/ui/Components/Premium/GLIcon/GLIconTextureView.java"
    source = file.read_text()
    start = source.index("        private boolean frameRequested = true;")
    end = source.index("        RenderThread(SurfaceTexture surface)", start)
    assert source.index("if (support) continue;") < source.index("Thread.sleep(100);")
    assert "if (support && !awaitSupportFrame()) return;" in source
    assert "if (!firstFrame && support && !awaitSupportFrame()) return;" in source
    assert "if (type == Icon3D.TYPE_SUPPORT_HEART) return super.onTouchEvent(event);" in source
    run_java(tmp_path, [], {}, """
        import java.util.concurrent.*;
        class HeartSchedule {
            static volatile boolean paused, cancelled;
            static boolean isPaused(){return paused;}
            static class Worker {
                SCHEDULER
            }
            static void yes(boolean value) {
                if (!value) throw new AssertionError("incorrect frame wake");
            }
            static void waitForBlock(Thread worker) throws Exception {
                long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                while (worker.getState() != Thread.State.WAITING) {
                    if (System.nanoTime() > end) throw new AssertionError("idle renderer did not block");
                    Thread.sleep(1);
                }
            }
            public static void main(String[] args) throws Exception {
                Worker worker = new Worker();
                yes(worker.awaitSupportFrame()); // new surface renders immediately
                var swaps = new LinkedBlockingQueue<Boolean>();
                Thread gl = new Thread(() -> {
                    while (worker.awaitSupportFrame()) swaps.add(true);
                });
                gl.start();
                waitForBlock(gl);
                yes(swaps.isEmpty());
                paused = true;
                synchronized(worker) {
                    worker.requestFrame();
                    worker.requestFrame();
                }
                waitForBlock(gl);
                yes(swaps.isEmpty()); // pending requests cannot swap while hidden
                synchronized(worker) {
                    paused = false;
                    worker.requestFrame();
                }
                yes(swaps.poll(2, TimeUnit.SECONDS) == Boolean.TRUE);
                waitForBlock(gl);
                yes(swaps.isEmpty()); // the resize/tap burst produced exactly one frame
                cancelled = true;
                gl.interrupt();
                gl.join(2000);
                yes(!gl.isAlive() && swaps.isEmpty());
            }
        }
        """.replace("SCHEDULER", source[start:end]), "HeartSchedule")


def test_support_model_rebuilds_from_source(tmp_path):
    import sys

    generated = tmp_path / "support_heart.binobj"
    subprocess.run([sys.executable, ROOT / "Tools/GenerateSupportHeart.py", generated],
                   check=True, timeout=15, cwd=tmp_path)
    assert generated.read_bytes() == (ROOT / "TMessagesProj/src/main/assets/models/support_heart.binobj").read_bytes()
