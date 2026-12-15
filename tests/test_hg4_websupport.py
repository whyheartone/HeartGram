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


def run_java(tmp, sources, stubs, main, class_name):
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
    subprocess.run([runtime, "-cp", tmp, class_name], check=True, timeout=10)


def test_webview_intercept_and_cosmetics(tmp_path):
    native = "com.exteragram.messenger.adblock.interop.NativeAdBlock"
    stubs = {
        "android.net.Uri": """public record Uri(String url) {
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
    run_java(tmp_path, [WEB/"WebAdBlocker.java", WEB/"AdBlockClient.java", WEB/"interop/AdBlock.java",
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
                var script=req(home+"bundle.js",false,"GET", Map.of());
                check(ad.interceptRequest(script)==null && NativeAdBlock.hits==0,"no speculative source");
                check(ad.interceptRequest(req(home,true,"GET",Map.of()))==null,"main document");
                ad.onPageStarted(home);
                check(ad.interceptRequest(req(home+"signed",false,"POST",Map.of()))==null
                    && NativeAdBlock.hits==0, "signed non-GET excluded");
                check(ad.interceptRequest(req(home+"data",false,"GET",Map.of("accept","text/html")))==null,
                    "ambiguous text/html not a subdocument");
                type("other");
                check(ad.interceptRequest(req(home+"payload.json",false,"GET",Map.of()))==null,
                    "JSON extension cannot imply script");
                check(ad.interceptRequest(req(home+"apis",false,"GET",Map.of("aCCepT","application/json; q=1"))).status()==204,
                    "XHR JSON accept");
                type("xhr");
                check(ad.interceptRequest(req(home+"docs.js",false,"GET",Map.of("sec-fetch-dest","iframe"))).mime().equals("text/html"),
                    "fetch dest wins over extension");
                type("sub_frame");
                check(ad.interceptRequest(script).mime().equals("application/javascript"),"typed script stays protected");
                type("script");
                check(NativeAdBlock.source.equals(home),"top-level rule context");
                check(ad.interceptRequest(req("https://ads.doubleclick.net/a",false,"GET",Map.of()))!=null, "starter ad host");
                check(ad.interceptRequest(req("https://notdoubleclick.net/a",false,"GET",Map.of()))==null, "domain boundary");
                check(ad.interceptRequest(req(home+"important",false,"GET",Map.of()))!=null, "important ambiguous");
                check(ad.interceptRequest(req(home+"allow.js",false,"GET",Map.of()))==null, "engine exception honored");
                check(ad.interceptRequest(req(home+"broken.js",false,"GET",Map.of()))==null, "optional failure open");
                check(ad.getBlockedCount()==5, "blocked count matches actual decisions");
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
                    && web.evaluated.get(0).contains(".ads"),"guarded cosmetic dedup");
                System.exit(0);
            }
        }
        """, "BrowserEntry")


def test_support_view_fallback_lifecycle(tmp_path):
    gl = "org.telegram.ui.Components.Premium.GLIcon."
    android = {
        "app.heartgram.HeartGramPrefs": """public class HeartGramPrefs {
            public static boolean reduce;
            public static boolean reduceHeavyEffects(){return reduce;}
        }""",
        "android.content.Context": "public class Context {}",
        "android.graphics.SurfaceTexture": "public class SurfaceTexture {}",
        "android.graphics.Color": "public class Color {public static final int WHITE=-1,BLACK=0xff000000;}",
        "android.graphics.Shader": "public class Shader {public enum TileMode { CLAMP }}",
        "android.graphics.LinearGradient": """public class LinearGradient extends Shader {
            public LinearGradient(float a,float b,float c,float d,int x,int y,TileMode mode) { }
        }""",
        "android.graphics.Canvas": """public class Canvas {
            public boolean painted; public int save(){return 1;} public void translate(float x,float y){}
            public void scale(float x,float y){} public void restore(){}
            public void drawPath(Path p, Paint f){painted = p.closed && f.shaded;}
        }""",
        "android.graphics.Path": """public class Path {
            boolean closed; public void moveTo(float x,float y){}
            public void cubicTo(float a,float b,float c,float d,float e,float f){}
            public void close(){closed=true;}
        }""",
        "android.graphics.Paint": """public class Paint {
            public static final int ANTI_ALIAS_FLAG=1; boolean shaded;
            public Paint(int f){} public void setShader(Shader s){shaded=true;}
        }""",
        "androidx.core.graphics.ColorUtils": """public class ColorUtils {
            public static double calculateLuminance(int a){return 0;}
            public static double calculateContrast(int a,int b){return 4;}
            public static int blendARGB(int a,int b,float f){return a;}
        }""",
        "android.view.View": """public class View {
            public static final int VISIBLE=0, INVISIBLE=4, IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS=4;
            int visibility; public float alpha=1; boolean attached;
            public View(android.content.Context c){}
            public void setImportantForAccessibility(int v){}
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
        "android.widget.FrameLayout": """public class FrameLayout extends android.view.View {
            public static class LayoutParams {
                public static final int MATCH_PARENT=-1; public LayoutParams(int w,int h){}
            }
            public java.util.List<android.view.View> children=new java.util.ArrayList<>();
            public FrameLayout(android.content.Context c){super(c);}
            public void addView(android.view.View v,LayoutParams l){children.add(v);}
        }""",
        "org.telegram.ui.ActionBar.Theme": """public class Theme {
            public static final int key_dialogBackground=0,key_featuredStickers_addButton=1;
            public interface ResourcesProvider{}
            public static int getColor(int i){return 0xff111111;}
            public static int getColor(int i,ResourcesProvider r){return 0xffb03a81;}
        }""",
        gl+"Icon3D": "public class Icon3D { public static final int TYPE_SUPPORT_HEART=6; }",
        gl+"GLIconRenderer": """public class GLIconRenderer {
            public static final int DIALOG_STYLE=1; public int customColor1,customColor2;
            public void updateColors(){}
        }""",
        gl+"GLIconTextureView": """public class GLIconTextureView extends android.view.View {
            public final GLIconRenderer mRenderer=new GLIconRenderer();
            public final int kind; public int stops; public boolean idle=true, paused=true;
            public GLIconTextureView(android.content.Context c,int s,int t){super(c);kind=t;}
            public void setIdleAnimationEnabled(boolean v){idle=v;}
            public void setPaused(boolean p){paused=p;}
            public void stopThread(){stops++;}
            protected int getMaxFrameRate(){return 60;}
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
        import org.telegram.ui.Components.Premium.GLIcon.*;
        class HeartEntry {
            static void yes(boolean c){if(!c)throw new AssertionError();}
            public static void main(String[] args) {
                var heart=new HeartGramSupportHeartView(new Context(),null);
                var fallback=heart.children.get(0);
                var mesh=(GLIconTextureView)heart.children.get(1);
                yes(mesh.kind==Icon3D.TYPE_SUPPORT_HEART && !mesh.idle);
                yes(fallback.getVisibility()==View.VISIBLE);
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
                mesh.onVisibilityAggregated(false);
                yes(mesh.paused);
                mesh.fail();
                mesh.onSurfaceTextureUpdated(a);
                yes(fallback.getVisibility()==View.VISIBLE && mesh.alpha==0);
                mesh.onSurfaceTextureAvailable(b,110,110);
                mesh.onSurfaceTextureUpdated(b);
                yes(fallback.getVisibility()==View.INVISIBLE && mesh.alpha==1);
                mesh.onSurfaceTextureDestroyed(b);
                yes(fallback.getVisibility()==View.VISIBLE);
                mesh.detach();
                yes(mesh.paused && mesh.stops==1);
                app.heartgram.HeartGramPrefs.reduce=true;
                var light=new HeartGramSupportHeartView(new Context(),null);
                yes(light.children.size()==1 && light.children.get(0).getVisibility()==View.VISIBLE);
            }
        }
        """, "app.heartgram.badges.HeartEntry")
    sheet = (SUPPORT/"HeartGramSupportSheet.java").read_text()
    assert "new HeartGramSupportHeartView(context, fragment.getResourceProvider())" in sheet
    assert "HeartGramBadgeSheet.createEmojiView" in sheet
    assert "TYPE_SUPPORT_HEART" not in (SUPPORT/"HeartGramBadgeSheet.java").read_text()


def test_support_shader_draws_real_mesh_on_host_gles():
    import ctypes as c
    import struct
    from ctypes.util import find_library

    def library(name):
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
    attrs = (integer * 15)(0x3033, 1, 0x3040, 4, 0x3024, 8, 0x3023, 8, 0x3022, 8,
                           0x3021, 8, 0x3025, 16, 0x3038)
    config, count, context, surface = ptr(), integer(), None, None
    size = 96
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

        with (assets/"models/heart.binobj").open("rb") as model:
            def read_int():
                return struct.unpack(">i", model.read(4))[0]

            def read_floats():
                n = read_int()
                return struct.unpack(f">{n}f", model.read(n * 4))

            positions, _, normals, faces = read_floats(), read_floats(), read_floats(), read_int()
            assert faces and faces % 3 == 0
            values = [[], []]
            for i, _, n in struct.iter_unpack(">iii", model.read()):
                values[0].extend(positions[i*3:i*3+3])
                values[1].extend(normals[n*3:n*3+3])
            assert len(values[0]) == len(values[1]) == faces * 3

        buffers = (uint * 2)()
        bind(gl, "glGenBuffers", None, integer, c.POINTER(uint))(2, buffers)
        for field, data, buffer in zip((b"vPosition", b"a_Normal"), values, buffers):
            points = (floating * len(data))(*data)
            bind(gl, "glBindBuffer", None, uint, uint)(0x8892, buffer)
            bind(gl, "glBufferData", None, uint, c.c_ssize_t, ptr, uint)(0x8892, c.sizeof(points), points, 0x88E4)
            loc = bind(gl, "glGetAttribLocation", integer, uint, c.c_char_p)(program, field)
            assert loc >= 0
            bind(gl, "glEnableVertexAttribArray", None, uint)(loc)
            bind(gl, "glVertexAttribPointer", None, uint, integer, uint, c.c_ubyte, integer, ptr)(
                loc, 3, 0x1406, 0, 0, None)

        uniform = bind(gl, "glGetUniformLocation", integer, uint, c.c_char_p)
        matrix = bind(gl, "glUniformMatrix4fv", None, integer, integer, c.c_ubyte, c.POINTER(floating))
        # Same camera distance (100) and FOV (53.13°) as GLIconRenderer.
        view_proj = (floating * 16)(2, 0, 0, 0, 0, 2, 0, 0, 0, 0, -1.02, -1, 0, 0, 100, 100)
        identity = (floating * 16)(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1)
        matrix(uniform(program, b"uMVPMatrix"), 1, 0, view_proj)
        matrix(uniform(program, b"world"), 1, 0, identity)
        color = bind(gl, "glUniform3f", None, integer, floating, floating, floating)
        color(uniform(program, b"gradientColor1"), .95, .25, .6)
        color(uniform(program, b"gradientColor2"), .55, .08, .3)
        bind(gl, "glViewport", None, integer, integer, integer, integer)(0, 0, size, size)
        bind(gl, "glEnable", None, uint)(0x0B71)
        bind(gl, "glClearColor", None, floating, floating, floating, floating)(0, 0, 0, 0)
        bind(gl, "glClear", None, uint)(0x4000 | 0x0100)
        bind(gl, "glDrawArrays", None, uint, integer, integer)(4, 0, faces)
        pixels = (c.c_uint8 * (size * size * 4))()
        bind(gl, "glReadPixels", None, integer, integer, integer, integer, uint, uint, ptr)(
            0, 0, size, size, 0x1908, 0x1401, pixels)
        assert bind(gl, "glGetError", uint)() == 0
        assert pixels[3] == 0  # Transparent corners.
        center = (size * (size//2) + size//2) * 4
        assert pixels[center+3] == 255 and pixels[center] > pixels[center+1]
        assert 800 < sum(alpha == 255 for alpha in pixels[3::4]) < 4500
    finally:
        make_current(display, None, None, None)
        if context:
            destroy_context(display, context)
        if surface:
            destroy_surface(display, surface)
        terminate(display)
