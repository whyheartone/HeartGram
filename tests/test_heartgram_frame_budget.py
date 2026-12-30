"""Check repeated drawing and playback work without requiring an attached phone."""

from test_hg4_visuals import JAVA, PREFS, run_fixture


def test_player_wave_sleeps_when_empty_frozen_paused_or_saving_power(tmp_path):
    source = (JAVA / "app/exteraless/player/WavySeekBar.java").read_text(encoding="utf-8")
    setters = source[source.index("    public void setFrozen"):source.index("    private float progressAt")]
    draw = source[source.index("    protected void onDraw"):source.index("    public void onInitializeAccessibilityNodeInfo")]
    run_fixture(tmp_path, """
class Fixture {
    static class LiteMode {
        static boolean saving;
        static boolean isPowerSaverApplied() {return saving;}
    }
    static class Path {
        void rewind() {}
        void moveTo(float x,float y) {}
        void lineTo(float x,float y) {}
    }
    static class Canvas {
        int waves;
        void drawPath(Path p,int paint) {waves++;}
        void drawCircle(float x,float y,float r,int p) {}
        void drawLine(float x,float y,float x2,float y2,int p) {}
        void drawRoundRect(Rect rect,float rx,float ry,int p) {}
    }
    static class Rect {void set(float x,float y,float r,float b){}}
    int dp(int d) {return d;}
    float dpf2(float d) {return d;}
    final float TAU = (float) Math.PI * 2;
    float amplitude, phase, progress, dragProgress, maxAmplitude = 4;
    int trackPaint, wavePaint, fillPaint, wakeups;
    long lastFrame, now = 1;
    boolean frozen, playing, dragging;
    Rect rect = new Rect();
    Path path = new Path();
    int getWidth(){return 360;}
    int getHeight(){return 40;}
    void invalidate(){}
    long getDrawingTime(){return now;}
    void postInvalidateOnAnimation(){wakeups++;}
""" + setters + draw.replace("@NonNull ", "").rstrip().removesuffix("@Override") + """
    void test() {
        Canvas canvas = new Canvas();
        setPlaying(true);
        onDraw(canvas);
        assert wakeups == 0 && canvas.waves == 0;
        setProgress(.8f);
        onDraw(canvas);
        assert wakeups == 1 && canvas.waves == 1;
        setFrozen(true);
        now += 1000;
        onDraw(canvas);
        assert wakeups == 1;
        setFrozen(false);
        for(boolean saver : new boolean[]{true,false}) {
            LiteMode.saving = false;
            setPlaying(true);
            onDraw(canvas);
            LiteMode.saving = saver;
            setPlaying(saver);
            for(int i=0;i<200;i++){now+=16; onDraw(canvas);}
            int calls = wakeups, paths = canvas.waves;
            onDraw(canvas);
            assert amplitude == 0f && calls == wakeups && paths == canvas.waves;
        }
        setProgress(Float.NaN); assert getProgress() == 0f;
        setProgress(Float.POSITIVE_INFINITY); assert getProgress() == 1f;
    }
    public static void main(String[] args) {new Fixture().test();}
}
""")


def test_pill_refresh_waits_for_restored_selection_and_cannot_restart_while_hidden(tmp_path):
    pills = JAVA / "app/exteraless/pillstack"
    base = (pills / "pills/BasePill.java").read_text(encoding="utf-8")
    fields = base[base.index("    private boolean stackVisible"):base.index("    public BasePill(")]
    timers = base[base.index("    public boolean isRefreshDue()"):base.index("    public void animateSizeChange()")]
    attachment = base[base.index("    @Override\n    protected void onAttachedToWindow()"):
                      base.index("    @Override\n    protected boolean verifyDrawable(")]
    run_fixture(tmp_path, """
import java.util.*;
class Fixture {
    static class SystemClock {
        static long now = 100;
        static long elapsedRealtime() { return now; }
    }
    static class View {
        Map<Runnable, Long> tasks = new HashMap<>();
        void post(Runnable r) { postDelayed(r, 0); }
        void postDelayed(Runnable r, long delay) {
            assert tasks.put(r, SystemClock.now + delay) == null;
        }
        void removeCallbacks(Runnable r) { tasks.remove(r); }
        void flush() {
            for (var entry : new HashMap<>(tasks).entrySet()) {
                if (entry.getValue() <= SystemClock.now && tasks.remove(entry.getKey()) != null)
                    entry.getKey().run();
            }
        }
        void onAttachedToWindow() {}
        void onDetachedFromWindow() {}
    }
    static class Pill extends View {
        int calls, id;
        Pill(int id) { this.id = id; }
        static class Times extends HashMap<Integer,Long> {
            long get(int id, long def) {return getOrDefault(id, def);}
        }
        static Times globalLastUpdateTimes = new Times();
        int getPillId() { return id; }
        long getRefreshInterval() { return 2000; }
        void onUpdateData(boolean force) {calls++; markDataUpdated();}
""" + fields + timers + attachment + """
    }
    public static void main(String[] args) {
        Pill first = new Pill(1), restored = new Pill(2);
        first.onAttachedToWindow();
        restored.onStackVisibilityChanged(false);
        restored.onAttachedToWindow();
        first.onStackVisibilityChanged(false);
        restored.onStackVisibilityChanged(true);
        first.flush(); restored.flush();
        assert first.calls == 0 && first.tasks.isEmpty();
        assert restored.calls == 1 && restored.tasks.size() == 1;
        SystemClock.now = 700;
        restored.onStackVisibilityChanged(false);
        restored.markDataUpdated(); // late response from a hidden pill
        assert restored.tasks.isEmpty();
        SystemClock.now = 2000;
        restored.onStackVisibilityChanged(true);
        restored.flush();
        assert restored.calls == 1 && restored.tasks.get(restored.autoRefreshRunnable) == 2700L;
        SystemClock.now = 2700;
        restored.flush();
        assert restored.calls == 2;
        restored.onDetachedFromWindow();
        restored.markDataUpdated();
        restored.autoRefreshRunnable.run();
        assert restored.tasks.isEmpty() && restored.calls == 2;
    }
}
""")
    stack = (pills / "PillStackView.java").read_text(encoding="utf-8")
    clear = stack[stack.index("public void clearPills()"):stack.index("public void setCurrentIndex(")]
    assert clear.index("stopGesture();") < clear.index("pills.clear();")
    assert "pills.get(currentIndex).onStackVisibilityChanged(isVisible)" in stack
    for path in [pills / "pills" / name for name in ("RatePill.java", "WeatherPill.java", "CachePill.java")] + [
        JAVA / "com/exteragram/messenger/pillstack/custom/CustomPill.java"
    ]:
        source = path.read_text(encoding="utf-8")
        attach = source[source.index("protected void onAttachedToWindow()"):source.index("protected void onRefreshVisible()")]
        assert "onUpdateData(" not in attach


def test_optional_wallpaper_stats_separate_scrolling_without_counting_unlock_as_lag(tmp_path):
    source = (JAVA / "app/exteraless/debug/WallpaperFrameStats.java").read_text(encoding="utf-8")
    run_fixture(tmp_path, source[source.index("import "):] + """
class Fixture {
    public static void main(String[] args) {
        var stats = new WallpaperFrameStats();
        var report = new StringBuilder();
        stats.appendTo(report);
        assert report.length()==0;
        long ms = 1000000L;
        for(int i=0; i<=200; i++) stats.frame(1,20,false,i*50*ms);
        for(int i=0; i<=100; i++) stats.frame(1,20,true,(10100+i*50)*ms);
        stats.frame(1,20,true,15300*ms);
        // A new playback after a long pause must start its own cadence.
        stats.frame(2,20,true,90000*ms);
        stats.frame(2,20,true,90050*ms);
        stats.frame(3,0,false,90100*ms);
        stats.frame(3,0,false,90100*ms+16666667L);
        stats.appendTo(report);
        String s = report.toString();
        assert s.contains("idle, cap 20: 200 intervals, 20.0 updates/s, longest 50 ms, gaps >=150 ms: 0") : s;
        assert s.contains("scroll, cap 20: 102 intervals, 19.4 updates/s, longest 200 ms, gaps >=150 ms: 1") : s;
        assert s.contains("idle, cap source: 1 intervals, 60.0 updates/s, longest 17 ms") : s;
    }
}
""")


def test_tile_drawing_reuses_colors_and_draws_only_visible_rows(tmp_path):
    source = (JAVA / "app/heartgram/tiles/ChatTiles.java").read_text(encoding="utf-8")
    cache = source[source.index("    private static boolean baseReady"):source.index("    private ChatTiles()")]
    color = source[source.index("    private static int baseTileColor()"):source.index("    public static int rippleColor")]
    draw = source[source.index("    private static void draw(Canvas"):source.index("    public static boolean isMenuTileChild")]
    run_fixture(tmp_path, """
class Fixture {
    static class Theme {
        static int key_windowBackgroundWhite = 1, key_windowBackgroundWhiteBlackText = 2;
        static int getColor(int key) { return key; }
    }
    static class ColorUtils {
        static int calls;
        static double calculateLuminance(int value) { calls++; return value == 4 ? .08 : .8; }
        static int blendARGB(int a, int b, float f) {return a ^ b;}
    }
    static class Shape {float upper = 20, lower = 6;}
    static class View {
        static final int VISIBLE = 0;
        int visibility; float alpha = 1; Shape shape;
        int getVisibility(){return visibility;} float getAlpha(){return alpha;}
        Object getOutlineProvider(){return shape;}
        int getWidth(){return 200;} int getHeight(){return 70;}
        int getLeft(){return 7;} int getTop(){return 10;} int getTranslationY(){return 3;}
    }
    static class DialogCell extends View {float hgSwipeTranslationX(){return -4;}}
    static class RecyclerView {
        DialogCell[] cells = {new DialogCell(), new DialogCell(), new DialogCell(), new DialogCell()};
        int getChildCount(){return cells.length;} View getChildAt(int i){return cells[i];}
    }
    static class Canvas {
        int rounds, paths;
        void drawRoundRect(float l,float t,float r,float b,float rx,float ry,Paint paint){
            assert l==3 && r==203 && t==13 && b==83 && rx==20 && ry==20 && paint.alpha==128;
            rounds++;
        }
        void drawPath(Path p, Paint paint){assert paint.alpha==255; paths++;}
    }
    static class AndroidUtilities {static int dp(int d){return d;}}
    static class Paint {int alpha; void setAlpha(int a){alpha=a;} void setColor(int c){}}
    static class Path {void rewind(){}}
    static Paint card = new Paint(); static Path path = new Path();
    static void roundPath(Path p,float l,float t,float r,float b,float up,float low){assert up==20 && low==6;}
    static int radius(){return 20;} static int tileColor(){return baseTileColor();} static boolean enabled(){return true;}
    METHODS
    public static void main(String[] args) {
        Canvas canvas = new Canvas(); RecyclerView rows = new RecyclerView();
        rows.cells[0].alpha=.5f; rows.cells[1].shape=new Shape();
        rows.cells[2].visibility=4; rows.cells[3].alpha=0;
        for(int i=0;i<120;i++) draw(canvas,rows);
        assert canvas.rounds==120 && canvas.paths==120 && ColorUtils.calls==1;
        Theme.key_windowBackgroundWhiteBlackText = 3;
        assert tileColor()==(1^3) && ColorUtils.calls==2;
        Theme.key_windowBackgroundWhite = 4;
        assert tileColor()==(4^0xFF000000) && ColorUtils.calls==3;
    }
}
""".replace("METHODS", cache + color + draw))


def test_glass_skips_hidden_views_and_does_not_loop_on_legacy_canvas(tmp_path):
    base = JAVA / "org/telegram"
    engine = (base / "utils/glass/GlassEngine.java").read_text(encoding="utf-8")
    watcher = (base / "ui/Components/chat/ViewPositionWatcher.java").read_text(encoding="utf-8")
    geometry = watcher[watcher.index("    private static final float[] tmpOffset"):]
    last = geometry.index("        out.set(l, t, r, b);")
    geometry = geometry[:geometry.index("\n    }", last)+6]
    check = engine[engine.index("    private final RectF tmpPositionRect"):engine.index("    /* Colors */")]
    draw = engine[engine.index("            final boolean invalidateAll ="):engine.index("            Trace.endSection();", engine.index("            final boolean invalidateAll ="))]
    run_fixture(tmp_path, """
import java.util.ArrayList;
class Fixture {
    static class ViewParent {}
    static class View extends ViewParent {
        static int VISIBLE=0;
        int visibility, parents, redraws;
        boolean attached=true;
        float alpha=1, x, scale=1;
        View parent;
        View(View parent){this.parent=parent;}
        ViewParent getParent(){parents++; return parent;}
        void invalidate(){redraws++;}
        boolean isAttachedToWindow(){return attached;}
        int getVisibility(){return visibility;} float getAlpha(){return alpha;}
        int getWidth(){return 100;} int getHeight(){return 100;}
        int getScrollX(){return 1;} int getScrollY(){return 0;}
        float getX(){return x;} float getY(){return 0;}
        float getScaleX(){return scale;} float getScaleY(){return scale;}
    }
    static class RectF {
        float left,top,right,bottom;
        void set(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;}
        void set(RectF r){set(r.left,r.top,r.right,r.bottom);}
        boolean equals(RectF r){return left==r.left&&right==r.right&&top==r.top&&bottom==r.bottom;}
        boolean isEmpty(){return left>=right||top>=bottom;}
        boolean intersects(int l,int t,int r,int b){return right>l&&left<r&&bottom>t&&top<b;}
        void inset(float dx,float dy){assert dx==0&&dy==0;}
        void offset(float x,float y){left+=x;right+=x;top+=y;bottom+=y;}
        void union(float a,float b,float c,float d){throw new AssertionError();}
    }
    static class Rect extends RectF {}
    static class GlassDrawable {
        int reads,records;
        boolean node,recorded;
        float left;
        int getAlpha(){return 255;}
        boolean hasDisplayList(){return recorded;}
        boolean shouldHaveDisplayList(){return node;}
        void buildDisplayList(){records++;recorded=true;}
        void invalidateSelf(){}
        void setSourceOffset(float x,float y){left=x;}
        void getBoundsWithPaddingInset(Rect r){reads++;r.set(0,0,20,20);}
        float getOutsetX(){return 0;} float getOutsetY(){return 0;}
        boolean getReservedBounds(Rect r){return false;}
    }
    static class GlassPositionsArray extends ArrayList<RectF>{
        void set(GlassPositionsArray a){clear();addAll(a);}
        void merge(GlassPositionsArray a,GlassPositionsArray b){b.set(a);}
    }
    static class Trace { static void beginSection(String s){} }
    static class BitwiseUtils {static boolean hasFlag(int v,int bit){return (v&bit)!=0;}}
    static final int FLAG_INVALIDATED_POSITIONS=1, FLAG_INVALIDATED_SCROLL=2, FLAG_INVALIDATED_OTHER=4,
                     FLAG_INVALIDATED_SCROLL_EDGES=8;
    View rootView=new View(null);
    boolean externalCapturePositionInvalidated;
    RectF externalCapturePosition=new RectF();
    ArrayList<ViewPositionState> viewPositionStates=new ArrayList<>();
    GlassPositionsArray positionsMerger=new GlassPositionsArray();
    static class ViewPositionWatcher {
""" + geometry.replace("@NonNull ", "") + """
    }
""" + check.replace("@NonNull ", "") + """
    boolean frame(int flags){
        hasInvalidatedDrawables=false;
        boolean changed=checkDrawablePositionsIfNeeded();
        if(changed)flags|=FLAG_INVALIDATED_POSITIONS;
""" + draw + """
        return changed;
    }
    public static void main(String[] args) {
        var f=new Fixture();
        var root=f.rootView;
        var parent=new View(root);parent.x=5;
        var view=new View(parent);view.x=8;
        var glass=new GlassDrawable();
        f.viewPositionStates.add(new ViewPositionState(view, glass));
        assert f.frame(0) && glass.left==11 && view.parents==1 && parent.parents==1;
        assert view.redraws==1;
        for(int i=0;i<120;i++) assert !f.frame(0);
        assert view.redraws==1;
        f.frame(FLAG_INVALIDATED_OTHER);f.frame(FLAG_INVALIDATED_SCROLL);
        assert view.redraws==3;
        parent.alpha=0;
        int reads=glass.reads;
        assert f.frame(0);
        for(int i=0;i<120;i++) assert !f.frame(0);
        assert glass.reads==reads;
        assert ViewPositionWatcher.computeRectInParent(view,root,new RectF());
        parent.alpha=1;glass.node=true;
        assert f.frame(0) && glass.records==1 && f.getAllVisibleDrawablesWithDisplayListPositionsMerged().size()==1;
        assert !f.frame(0);
        glass.recorded=false;
        assert f.frame(0) && glass.records==2;
        view.parent=new View(null);
        assert f.frame(0) && f.getAllVisibleDrawablesWithDisplayListPositionsMerged().isEmpty();
        assert !f.frame(0);
        view.parent=parent;
        assert f.frame(0) && glass.records==3;
        view.attached=false;
        assert f.frame(0) && !f.frame(0);
        view.attached=true;view.scale=0;
        assert !f.frame(0);
        view.scale=1;view.x=200;
        assert !f.frame(0);
        view.x=8;
        assert f.frame(0) && glass.records==4;
    }
}
""")


def test_device_mode_draw_loop_and_restore(tmp_path):
    source = PREFS.read_text(encoding="utf-8")

    def part(start, end):
        begin = source.index(start)
        return source[begin:source.index(end, begin)]

    prefs = (part("    private static final String FILE", "    public static void removeRetiredProxy")
             + part("    public static boolean weakDeviceMode", "    public static int recordingWaveMode")
             + part("    public static void setWeakDeviceMode", "    public static boolean animMessages"))
    prefs = prefs.replace('@android.annotation.SuppressLint("ApplySharedPref")', '')
    prefs = prefs.replace("org.telegram.messenger.LiteMode.", "LiteMode.")
    run_fixture(tmp_path, """
class HeartGramPrefs {
    static class Context {
        static final int MODE_PRIVATE=0;
        int opens;
        SharedPreferences store = new SharedPreferences();
        SharedPreferences getSharedPreferences(String file, int mode) {
            assert file.equals("heartgram_ui");
            opens++;
            return store;
        }
    }
    static class ApplicationLoader { static Context applicationContext = new Context(); }
    static class SharedPreferences {
        interface OnSharedPreferenceChangeListener { void onChange(SharedPreferences prefs, String key); }
        OnSharedPreferenceChangeListener listener;
        void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {
            assert listener==null;
            listener=l;
        }
        boolean value=true;
        int reads;
        boolean getBoolean(String key, boolean fallback) {
            assert key.equals("weak_device_mode") && !fallback;
            reads++;
            return value;
        }
        SharedPreferences edit(){return this;}
        SharedPreferences putBoolean(String key,boolean next){value=next;return this;}
        SharedPreferences clear(){value=false;return this;}
        boolean commit(){return true;} // Android < 11 does not dispatch clear()
        void apply(){} // Changes made off the main thread may notify later.
    }
    static class LiteMode { static boolean state; static void getValue(){state=weakDeviceMode();} }
""" + prefs + """
}
class Fixture {
    public static void main(String[] args) throws Exception {
        var context = HeartGramPrefs.ApplicationLoader.applicationContext;
        Thread[] threads = new Thread[8];
        var failures = new java.util.concurrent.atomic.AtomicInteger();
        for(int i=0;i<threads.length;i++) {
            threads[i]=new Thread(()->{
                for(int n=0;n<25000;n++) if(!HeartGramPrefs.weakDeviceMode()) failures.incrementAndGet();
            });
            threads[i].start();
        }
        for(Thread t:threads) t.join();
        var prefs=context.store;
        assert failures.get()==0 && context.opens==1 && prefs.reads==1;
        prefs.listener.onChange(prefs,"wallpaper_fps");
        assert prefs.reads==1;
        HeartGramPrefs.setWeakDeviceMode(false);
        assert !HeartGramPrefs.weakDeviceMode() && !HeartGramPrefs.LiteMode.state;
        prefs.value=true;
        prefs.listener.onChange(prefs,"weak_device_mode");
        assert HeartGramPrefs.weakDeviceMode();
        prefs.value=false;
        prefs.listener.onChange(prefs,null);
        assert !HeartGramPrefs.weakDeviceMode();
        HeartGramPrefs.setWeakDeviceMode(true);
        assert HeartGramPrefs.LiteMode.state;
        HeartGramPrefs.resetAll();
        assert !HeartGramPrefs.weakDeviceMode() && context.opens==1;
    }
}
""")


def test_silent_video_only_original_and_capped_renderers(tmp_path):
    folder = JAVA / "app/heartgram/settings"
    factory = (folder / "WallpaperRenderers.java").read_text(encoding="utf-8")
    gate = (folder / "WallpaperPlayback.java").read_text(encoding="utf-8")
    run_fixture(tmp_path, """
class Context {}
class Handler {}
interface VideoRendererEventListener {}
interface AudioRendererEventListener {}
interface TextOutput {}
interface MetadataOutput {}
interface MediaCodecAdapter {}
interface Renderer {}
interface RenderersFactory {
    Renderer[] createRenderers(Handler h, VideoRendererEventListener v, AudioRendererEventListener a,
                               TextOutput t, MetadataOutput m);
}
class DefaultRenderersFactory {
    static int DEFAULT_ALLOWED_VIDEO_JOINING_TIME_MS=5000, MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY=50;
}
class MediaCodecVideoRenderer implements Renderer {
    static class Builder {
        Builder(Context c){}
        Builder setAllowedJoiningTimeMs(long ms){return this;}
        Builder setEventHandler(Handler h){return this;}
        Builder setEventListener(VideoRendererEventListener l){return this;}
        Builder setMaxDroppedFramesToNotify(int count){return this;}
        Builder setEnableDurationToProgressUs(boolean enabled){return this;}
        MediaCodecVideoRenderer build(){return new MediaCodecVideoRenderer(this);}
    }
    int displayed, skipped;
    MediaCodecVideoRenderer(Builder b){}
    protected void renderOutputBufferV21(MediaCodecAdapter c,int i,long us,long ns){displayed++;}
    protected void skipOutputBuffer(MediaCodecAdapter c,int i,long us){skipped++;}
}
class WallpaperPlayback {
""" + gate[gate.index("    static final class FrameGate"):] + factory[factory.index("final class WallpaperRenderers"):] + """
class Fixture {
    public static void main(String[] args) {
        for(int fps : new int[]{0,10,15,20,24,30,45,60}) {
            var renderers = new WallpaperRenderers(new Context(),fps).createRenderers(new Handler(),null,null,null,null);
            assert renderers.length==1;
            var video=(MediaCodecVideoRenderer)renderers[0];
            for(int loop=0;loop<2;loop++) {
                for(int f=0;f<600;f++) video.renderOutputBufferV21(null, f, f*1000000L/60, 0);
                assert video.displayed==(loop+1)*10*(fps==0 ? 60 : fps) : fps+" -> "+video.displayed;
                assert video.displayed+video.skipped==(loop+1)*600;
            }
        }
    }
}
""")
