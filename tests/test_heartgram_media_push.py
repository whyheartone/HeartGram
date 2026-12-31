"""JVM checks of the real glow renderer and push log with deterministic queues."""
from pathlib import Path
import subprocess

JAVA = Path("TMessagesProj/src/main/java")


def run_java(tmp_path, source):
    src = tmp_path / "Regression.java"
    src.write_text(source)
    subprocess.run(["javac", "-encoding", "UTF-8", str(src)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "Regression"], check=True)


def test_push_history_keeps_newest_80_lines_in_order(tmp_path):
    source = (JAVA / "org/telegram/messenger/PushDiagnostics.java").read_text()
    body = source[source.index("private static final int MAX_ENTRIES"):source.index("public static void recordPreviousExit")]
    run_java(tmp_path, r"""
import java.text.SimpleDateFormat;
import java.util.*;
class Regression {
    static class ApplicationLoader { static Context applicationContext = new Context(); }
    static class Context {
        static final int MODE_PRIVATE = 0;
        SharedPreferences prefs = new SharedPreferences();
        SharedPreferences getSharedPreferences(String name, int mode) { return prefs; }
    }
    static class SharedPreferences {
        String log = "";
        String getString(String k, String d) { return log; }
        SharedPreferences edit() { return this; }
        SharedPreferences putString(String k, String v) { log = v; return this; }
        void apply() {}
    }
    static class PushDiagnostics {
        static final String PREFERENCES = "push_diagnostics";
        BODY
    }
    static String reference(String entries, String line) {
        String[] old = entries.isEmpty() ? new String[0] : entries.split("\n");
        StringBuilder result = new StringBuilder();
        for (int i = Math.max(0, old.length - 79); i < old.length; i++) result.append(old[i]).append('\n');
        return result.append(line).toString();
    }
    public static void main(String[] args) {
        String cur = "";
        for (int i = 0; i < 500; i++) {
            String event = "Сеть " + i;
            String next = PushDiagnostics.appendEvent(cur, event);
            assert reference(cur, event).equals(next);
            cur = next;
        }
        assert cur.startsWith("Сеть 420\n") && cur.endsWith("Сеть 499");
        for (String prev : List.of("\n", "\na", "a\n\nb\n", cur + "\n\n", "a\n".repeat(900))) {
            assert reference(prev, "n").equals(PushDiagnostics.appendEvent(prev, "n"));
        }
        for (String zone : List.of("GMT+03:00", "GMT-06:00")) {
            TimeZone.setDefault(TimeZone.getTimeZone(zone));
            SimpleDateFormat expected = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
            String before = expected.format(new Date());
            PushDiagnostics.record("check");
            String after = expected.format(new Date());
            String log = ApplicationLoader.applicationContext.prefs.log;
            assert log.endsWith(before + " check") || log.endsWith(after + " check");
        }
    }
}
""".replace("BODY", body))


def test_glow_queue_ownership_blur_convergence_and_legacy_api(tmp_path):
    source = (JAVA / "app/heartgram/animations/MediaGlow.java").read_text()
    body = source[source.index("public final class MediaGlow"):].replace("public final class", "static final class", 1)
    for prefix in ("android.graphics.drawable.", "android.graphics.", "android.os.", "android.view.", "android.util."):
        body = body.replace(prefix, "")
    run_java(tmp_path, r"""
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.*;
class Regression {
    static class SystemClock { static long now = 1000; static long uptimeMillis() { return now; } }
    static class Build { static class VERSION { static int SDK_INT = 24; } }
    static class BuildConfig { static final boolean HEARTGRAM_NATIVE_GLOW = false; }
    enum Perf {
        GLOW_JAVA, GLOW_READBACK;
        Sample start() { return null; }
        static class Sample implements AutoCloseable { public void close() {} }
    }
    static class GlowNative { static boolean process(int[] in, int[] px, int w, int h, int pad) { throw new AssertionError("native disabled in Java fallback test"); } }
    static class Log { static void w(String tag, String msg) {} }
    static class Looper { static int getMainLooper() { return 1; } }
    static class Handler extends ArrayDeque<Runnable> {
        Handler(int l) {}
        void post(Runnable r) { add(r); }
        void postDelayed(Runnable r, long delay) { add(r); }
        void removeCallbacks(Runnable r) { remove(r); }
    }
    static class Queue extends ThreadPoolExecutor {
        ArrayDeque<Runnable> jobs = new ArrayDeque<>();
        Queue() { super(1, 1, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>()); }
        public void execute(Runnable r) { jobs.add(r); }
    }
    static class RectF {
        float left, top, right, bottom;
        void set(float l, float t, float r, float b) { left=l; top=t; right=r; bottom=b; }
        float width() { return right-left; }
        float height() { return bottom-top; }
    }
    static class Rect { Rect(Rect r) {} int width() { return 1; } int height() { return 1; } }
    static class ColorMatrix { ColorMatrix() {} ColorMatrix(float[] f) {} void postConcat(ColorMatrix m) {} void setSaturation(float f) {} }
    static class ColorMatrixColorFilter { ColorMatrixColorFilter(ColorMatrix m) {} }
    static class Paint {
        static final int FILTER_BITMAP_FLAG=1, ANTI_ALIAS_FLAG=2, DITHER_FLAG=4;
        int alpha; Paint(int f) {} void setColorFilter(Object o) {} void setAlpha(int a) { alpha = a; }
    }
    static class Canvas {
        Canvas(Bitmap b) {} void save() {} void restore() {} void clipOutRect(RectF r) {}
        final List<Bitmap> drawn = new ArrayList<>();
        final List<Integer> alphas = new ArrayList<>();
        void drawBitmap(Bitmap b, Object src, RectF dst, Paint p) { drawn.add(b); alphas.add(p.alpha); }
    }
    static class Bitmap {
        enum Config { ARGB_8888, HARDWARE }
        int w,h,uploads; boolean dead;
        Bitmap(int w, int h) { this.w=w; this.h=h; }
        int getWidth() { return w; } int getHeight() { return h; }
        Config getConfig() { assert Build.VERSION.SDK_INT >= 26; return Config.ARGB_8888; }
        boolean isRecycled() { return dead; }
        void recycle() { assert !dead; dead=true; }
        static Bitmap createBitmap(int w, int h, Config c) { return new Bitmap(w,h); }
        static Bitmap createBitmap(int[] a, int w, int h, Config c) { return new Bitmap(w,h); }
        static Bitmap createScaledBitmap(Bitmap b, int w, int h, boolean f) { return b.w==w && b.h==h ? b : new Bitmap(w,h); }
        Bitmap copy(Config c, boolean m) { return new Bitmap(w,h); }
        void setPixels(int[] p, int o, int s, int x, int y, int w, int h) {uploads++;}
        void getPixels(int[] p, int o, int s, int x, int y, int w, int h) {
            for (int i=0; i<p.length; i++) p[i]=i*12347;
        }
    }
    static class Drawable {
        boolean restored;
        int getIntrinsicWidth() { return 1; } int getIntrinsicHeight() { return 1000000; }
        Rect getBounds() { return new Rect(null); }
        void setBounds(int l, int t, int w, int h) { assert h<=192; }
        void draw(Canvas canvas) { throw new IllegalStateException(); }
        void setBounds(Rect r) { restored=true; }
    }
    static class AnimatedFileDrawable extends Drawable {}
    static class RLottieDrawable extends Drawable {}
    static class View {
        static int VISIBLE=0;
        int invalidations, delayed, windowVisibility;
        int getWindowVisibility() { return windowVisibility; }
        int getWidth() { return 200; } int getHeight() { return 100; } int getVisibility() { return VISIBLE; }
        void invalidate() { invalidations++; }
        View getParent() { return null; } boolean isShown() { return true; } boolean isAttachedToWindow() { return true; }
        void postInvalidateDelayed(long ms) {delayed++;} void postInvalidateOnAnimation() {}
    }
    static class ClippingImageView extends View {}
    static class ViewGroup extends View { int getChildCount() { return 0; } View getChildAt(int i) { return null; } }
    static class TextureView extends View { boolean isAvailable() { return true; } Bitmap getBitmap(Bitmap b) { return b; } }
    static class Surface { boolean isValid() { return true; } Surface getSurface() { return this; } }
    static class SurfaceView extends View { Surface getHolder() { return new Surface(); } }
    static class PixelCopy {
        static int SUCCESS=0, calls;
        static java.util.function.IntConsumer pending;
        static void request(SurfaceView v, Bitmap b, java.util.function.IntConsumer listener, Handler h) { calls++; pending=listener; }
    }
    static class ImageReceiver {
        Drawable drawable; Bitmap src, thumb; String imageKey;
        String getImageKey() { return imageKey; }
        Bitmap getBitmap() { return src; } Bitmap getThumbBitmap() { return thumb; }
        RectF getDrawRegion() { return new RectF(); } float getAlpha() { return 1f; } Drawable getDrawable() { return drawable; }
    }
    static class PhotoViewer {
        static PhotoViewer v = new PhotoViewer();
        int retries;
        static boolean hasInstance() { return true; } static PhotoViewer getInstance() { return v; }
        boolean playing=true;
        boolean hgIsPlaying() { return playing; } boolean hgIsAnimatingView(View view) { return true; }
        float hgClipGlowAlpha(View v) { return 1f; } void hgInvalidate() { retries++; }
    }
    static class HeartGramPrefs {
        static HeartGramPrefs prefs() { return new HeartGramPrefs(); }
        static boolean weakDeviceMode() { return false; }
        static boolean saver;
        static boolean reduceHeavyEffects() { return saver; }
        boolean getBoolean(String k, boolean d) { return true; } int getInt(String k, int d) { return d; }
    }
    BODY
    public static void main(String[] args) {
        Queue q = new Queue();
        MediaGlow.worker = q;
        assert MediaGlow.enabled();
        HeartGramPrefs.saver = true;
        assert !MediaGlow.enabled();
        HeartGramPrefs.saver = false;
        assert MediaGlow.enabled() : "Battery savings must not modify the stored glow preference";
        // API 24/25 must not touch the hardware bitmap enum.
        assert MediaGlow.shrink(new Bitmap(512,512)) != null;
        Drawable bad = new Drawable();
        assert MediaGlow.frameOf(bad) == null && bad.restored;
        Bitmap first = new Bitmap(500,500);
        MediaGlow.cachedGlow(first,12,null);
        q.jobs.remove().run();
        assert MediaGlow.pending.contains(first);
        MediaGlow.cachedGlow(first,12,null);
        assert q.jobs.isEmpty();
        MediaGlow.main.remove().run();
        assert !MediaGlow.pending.contains(first);
        assert MediaGlow.cachedGlow(first,12,null) != null;
        View clip = new View();
        for (int i=0; i<80; i++) MediaGlow.cachedGlow(new Bitmap(600,600),12,null);
        assert q.jobs.size()==4 && MediaGlow.pending.size()==4;
        Bitmap newest = new Bitmap(800,800);
        MediaGlow.cachedGlow(newest,12,clip);
        assert !MediaGlow.pending.contains(newest);
        assert MediaGlow.cachedGlow(new Bitmap(30,30),12,null)!=null;
        int redraws=PhotoViewer.v.retries;
        q.jobs.remove().run(); MediaGlow.main.remove().run();
        assert clip.invalidations==1 && PhotoViewer.v.retries>redraws;
        MediaGlow.cachedGlow(newest,12,clip);
        assert MediaGlow.pending.contains(newest);
        MediaGlow.onViewerClosed();
        while (!q.jobs.isEmpty()) q.jobs.remove().run();
        while (!MediaGlow.main.isEmpty()) MediaGlow.main.remove().run();
        assert MediaGlow.pending.isEmpty() && !newest.dead && !first.dead;
        for (Bitmap b: MediaGlow.cacheGlow) assert b==null;
        ImageReceiver gif = new ImageReceiver();
        gif.drawable=new AnimatedFileDrawable();
        gif.src=new Bitmap(64,64);
        assert MediaGlow.still(gif)==null;
        MediaGlow.selectMotion(gif.drawable);
        Bitmap snapshot=new Bitmap(64,64);
        MediaGlow.push(gif,snapshot,null);
        q.jobs.remove().run();
        gif.drawable=new AnimatedFileDrawable();
        MediaGlow.selectMotion(gif.drawable);
        MediaGlow.main.remove().run();
        assert snapshot.dead && !gif.src.dead && MediaGlow.dynOwner.get()==null;
        MediaGlow.drawMoving(new Canvas(null),gif,gif.drawable,new RectF(),1f);
        assert !gif.src.dead && MediaGlow.dynOwner.get()==gif;
        while(!MediaGlow.main.isEmpty()) MediaGlow.main.remove().run();
        // A paused GIF may no longer post its own draws when the worker finishes.
        int beforePause=PhotoViewer.v.retries;
        MediaGlow.push(gif,new Bitmap(64,64),null);
        q.jobs.remove().run(); MediaGlow.main.remove().run();
        assert !MediaGlow.main.isEmpty();
        MediaGlow.main.remove().run();
        assert PhotoViewer.v.retries==beforePause+1;
        SurfaceView surface=new SurfaceView();
        MediaGlow.videoHost = new WeakReference<>(surface);
        MediaGlow.selectMotion(surface);
        MediaGlow.sample(surface);
        MediaGlow.sample(surface);
        assert PixelCopy.calls==1;
        Bitmap staleFrame=MediaGlow.copyingFrame;
        MediaGlow.onViewerClosed();
        PixelCopy.pending.accept(0);
        assert staleFrame.dead && q.jobs.isEmpty();
        MediaGlow.videoHost = new WeakReference<>(surface);
        MediaGlow.selectMotion(gif.drawable);
        MediaGlow.startTicker();
        MediaGlow.main.remove().run();
        assert !MediaGlow.tickerOn && PixelCopy.calls==1;
        MediaGlow.selectMotion(surface);
        PhotoViewer.v.playing=false;
        MediaGlow.startTicker();
        MediaGlow.main.remove().run();
        assert PixelCopy.calls==2 && !MediaGlow.tickerOn && MediaGlow.main.isEmpty();
        for(int i=0;i<120;i++) MediaGlow.startTicker();
        assert MediaGlow.main.isEmpty();
        surface.windowVisibility=4;
        Bitmap hiddenFrame=MediaGlow.copyingFrame;
        PixelCopy.pending.accept(0);
        assert hiddenFrame.dead && q.jobs.isEmpty();
        surface.windowVisibility=0;
        // A paused seek wakes a single capture even if the SurfaceView does not redraw its parent.
        MediaGlow.onVideoFrameChanged();
        MediaGlow.onVideoFrameChanged();
        MediaGlow.main.remove().run();
        assert PixelCopy.calls==3 && !MediaGlow.tickerOn && MediaGlow.main.isEmpty();
        surface.windowVisibility=4;
        PixelCopy.pending.accept(0);
        assert q.jobs.isEmpty();
        PhotoViewer.v.playing=true;
        MediaGlow.onVideoFrameChanged();
        MediaGlow.main.remove().run();
        assert !MediaGlow.tickerOn && PixelCopy.calls==3;
        surface.windowVisibility=0;
        MediaGlow.onVideoFrameChanged();
        MediaGlow.onVideoFrameChanged();
        assert MediaGlow.main.size()==1;
        MediaGlow.main.remove().run();
        assert PixelCopy.calls==4 && MediaGlow.tickerOn;
        MediaGlow.onViewerClosed();
        PixelCopy.pending.accept(0);
        MediaGlow.onVideoFrameChanged();
        assert MediaGlow.main.isEmpty() && q.jobs.isEmpty();
        for (int from=0; from<=255; from++) for (int to=0; to<=255; to++) {
            for (int k: new int[]{1,8,16,30,82,256}) {
                int next=MediaGlow.toward(from,to-from,k);
                assert next>=Math.min(from,to) && next<=Math.max(from,to);
                assert from==to || next!=from;
            }
        }
        // Positive channel deltas of 3..8 once kept invalidating a paused frame indefinitely.
        MediaGlow.accept(clip,new int[]{0xff111111,0xffeeeeee},2,1,12);
        MediaGlow.accept(clip,new int[]{0xff151617,0xff111111},2,1,12);
        for (int i=0; i<256 && !MediaGlow.dynSettled; i++) {
            SystemClock.now+=16; MediaGlow.step();
        }
        assert MediaGlow.dynSettled && Arrays.equals(MediaGlow.dynShown,MediaGlow.dynTarget);
        assert !MediaGlow.step();
        // Simulate one second of external video draws with six changing samples.
        // Updating the glow must not throttle presentation of the video or the fade.
        View host = new View();
        Canvas videoCanvas = new Canvas(null);
        RectF frame = new RectF(); frame.set(0, 0, 200, 300);
        int[] dark = {0xff000000}, light = {0xffffffff};
        MediaGlow.accept(host,dark,1,1,12);
        MediaGlow.fadeAlpha(host,true,host);
        SystemClock.now+=400;
        long start=SystemClock.now;
        for (int i=0; i<120; ++i) {
            SystemClock.now=start + i*1000/120;
            if (i%20==0) MediaGlow.accept(host,i%40==0 ? light : dark,1,1,12);
            MediaGlow.drawDynamic(videoCanvas,host,frame,1f,host);
        }
        assert videoCanvas.drawn.size()==120;
        assert MediaGlow.dynBmp.uploads==30 : "one initial image and 29 steps";
        assert host.delayed==30 : "duplicate redraws queued for a single glow step";
        // A new sample inside the throttled interval must not reset elapsed time.
        MediaGlow.accept(host,light,1,1,12);
        int before=MediaGlow.dynShown[0];
        long lastStep=MediaGlow.dynStepAt;
        assert MediaGlow.step() && before==MediaGlow.dynShown[0] && lastStep==MediaGlow.dynStepAt;
        SystemClock.now=lastStep+33;
        assert MediaGlow.step() && (MediaGlow.dynShown[0]&255)>(before&255);
        for (int i=0; i<100 && !MediaGlow.dynSettled; ++i) {
            SystemClock.now+=33; MediaGlow.step();
        }
        assert MediaGlow.dynSettled && Arrays.equals(MediaGlow.dynShown,light);
        int uploads=MediaGlow.dynBmp.uploads;
        MediaGlow.accept(host,light,1,1,12);
        SystemClock.now+=33;
        assert !MediaGlow.step() && MediaGlow.dynBmp.uploads==uploads;
        int[] oracle={-497866853,-1607739954,572174708,-1533953710,1141946639};
        int index=0;
        // An already visible photo must not restart its fade after a quiet frame.
        MediaGlow.onViewerClosed();
        Canvas composition = new Canvas(null);
        RectF rect = new RectF(); rect.set(0, 0, 200, 300);
        ImageReceiver still = new ImageReceiver();
        still.imageKey = "original";
        still.src = still.thumb = new Bitmap(60, 60);
        SystemClock.now = 2000;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        SystemClock.now = 2150;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        SystemClock.now = 2275;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        SystemClock.now = 2410;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        assert composition.alphas.get(composition.alphas.size()-1) == 255;
        Bitmap originalGlow = composition.drawn.get(composition.drawn.size()-1);
        composition.drawn.clear(); composition.alphas.clear();
        SystemClock.now = 6000;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        assert composition.drawn.equals(Arrays.asList(originalGlow)) && composition.alphas.equals(Arrays.asList(255))
                : "quiet viewer lost a fully visible glow";
        // Complete the current photo: still draw its already available thumbnail
        // until async publication, then transition to full-size glow.
        still.src = new Bitmap(600, 600);
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        assert composition.drawn.get(composition.drawn.size()-1) == originalGlow;
        q.jobs.remove().run();
        while (!MediaGlow.main.isEmpty()) MediaGlow.main.remove().run();
        SystemClock.now = 6016;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        assert MediaGlow.transitions.get(still).previous == originalGlow : "thumb-to-full transition lost";
        // Rebind the very same receiver while its old render is still active.
        still.imageKey = "rebound";
        still.src = new Bitmap(501, 301);
        still.thumb = null;
        composition.drawn.clear(); composition.alphas.clear();
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        assert composition.drawn.isEmpty() : "previous photo's glow leaked into the new one";
        q.jobs.remove().run();
        while (!MediaGlow.main.isEmpty()) MediaGlow.main.remove().run();
        SystemClock.now = 6032;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        assert MediaGlow.transitions.get(still).previous == null;
        assert composition.drawn.isEmpty() : "short unrelated cache miss preserved old fade";
        SystemClock.now = 6500;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        assert composition.alphas.equals(Arrays.asList(255));
        // A warmed cache also must not jump to full opacity on a reused receiver.
        // Set up an active opening-view fade for an unrelated bitmap.
        ClippingImageView lastClip = new ClippingImageView();
        Bitmap clipPhoto = new Bitmap(90, 90);
        MediaGlow.drawStill(composition, clipPhoto, rect, 1f, null, lastClip);
        SystemClock.now = 6580;
        MediaGlow.drawStill(composition, clipPhoto, rect, 1f, null, lastClip);
        assert MediaGlow.lastClipGlowDrawnMs == 6580;
        still.imageKey = null; // bitmap identity also distinguishes keyless media
        still.src = new Bitmap(50, 50);
        assert MediaGlow.cachedGlow(still.src, 36, null) != null;
        composition.drawn.clear(); composition.alphas.clear();
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        assert composition.drawn.isEmpty() : "cached unrelated image inherited an old/clip fade";
        SystemClock.now = 6930;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        assert composition.alphas.equals(Arrays.asList(255));
        MediaGlow.onViewerClosed();
        // When the real opening bitmap matches (or is the current thumbnail),
        // preserve its progress as PhotoViewer hands off to the real receiver.
        SystemClock.now = 7000;
        MediaGlow.drawStill(composition, clipPhoto, rect, 1f, null, lastClip);
        SystemClock.now = 7175;
        MediaGlow.drawStill(composition, clipPhoto, rect, 1f, null, lastClip);
        ImageReceiver opened = new ImageReceiver();
        opened.src = opened.thumb = clipPhoto;
        composition.alphas.clear();
        MediaGlow.drawStill(composition, clipPhoto, rect, 1f, opened, null);
        assert composition.alphas.equals(Arrays.asList(127)) : "real clip starting point was lost";
        MediaGlow.onViewerClosed();
        assert MediaGlow.transitions.isEmpty() && MediaGlow.fadeAlpha(still, true, null) == 0f;

        // ImageReceiver releases the small bitmap as soon as the full one is
        // installed, before our background blur has been published.
        MediaGlow.onViewerClosed();
        still.imageKey = "same-after-release";
        still.src = still.thumb = new Bitmap(62, 62);
        SystemClock.now = 8000;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        SystemClock.now = 8500;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        Bitmap smallGlow = MediaGlow.transitions.get(still).current;
        still.src = new Bitmap(650, 645);
        still.thumb = null;
        composition.drawn.clear(); composition.alphas.clear();
        SystemClock.now = 8516;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        assert composition.drawn.equals(Arrays.asList(smallGlow)) && composition.alphas.equals(Arrays.asList(255))
                : "the glow vanished while the full photo was pending";
        q.jobs.remove().run();
        while (!MediaGlow.main.isEmpty()) MediaGlow.main.remove().run();
        SystemClock.now = 8532;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        assert MediaGlow.transitions.get(still).previous == smallGlow;
        composition.drawn.clear(); composition.alphas.clear();
        SystemClock.now = 8642;
        MediaGlow.drawStill(composition, still.src, rect, 1f, still, null);
        assert composition.alphas.equals(Arrays.asList(127, 127));
        // A new animated image may reuse the same receiver on the very next frame.
        MediaGlow.onViewerClosed();
        gif.drawable=new AnimatedFileDrawable();
        SystemClock.now = 9000;
        MediaGlow.drawMoving(composition,gif,gif.drawable,rect,1f);
        SystemClock.now += 400;
        MediaGlow.drawMoving(composition,gif,gif.drawable,rect,1f);
        assert composition.alphas.get(composition.alphas.size()-1)==255;
        gif.drawable=new AnimatedFileDrawable();
        SystemClock.now += 16;
        composition.alphas.clear();
        MediaGlow.drawMoving(composition,gif,gif.drawable,rect,1f);
        assert composition.alphas.isEmpty() : "new GIF inherited opacity of a previous frame";
        MediaGlow.onViewerClosed();
        while (!q.jobs.isEmpty()) q.jobs.remove().run();
        while (!MediaGlow.main.isEmpty()) MediaGlow.main.remove().run();
        // Reusing the same video surface invalidates both its pixels and pending copies.
        MediaGlow.videoHost = new WeakReference<>(surface);
        MediaGlow.selectMotion(surface);
        MediaGlow.accept(surface, new int[]{0xff111111,0xffeeeeee},2,1,12);
        MediaGlow.drawDynamic(composition,surface,rect,1f,null);
        MediaGlow.sample(surface);
        staleFrame = MediaGlow.copyingFrame;
        assert staleFrame != null && !staleFrame.dead;
        int pendingJobs = q.jobs.size();
        MediaGlow.onMotionMediaChanged();
        PixelCopy.pending.accept(0);
        assert staleFrame.dead && q.jobs.size()==pendingJobs && MediaGlow.dynOwner.get()==null;
        assert MediaGlow.dynBmp==null && MediaGlow.videoHost.get()==null;
        // Preloaded, fully transparent receivers should not consume the fade while hidden.
        SystemClock.now = 10000;
        MediaGlow.drawStill(composition, clipPhoto, rect, 0f, opened, null);
        SystemClock.now += 400;
        composition.alphas.clear();
        MediaGlow.drawStill(composition, clipPhoto, rect, 1f, opened, null);
        assert composition.alphas.isEmpty() : "prefetched photo used the entire fade off screen";
        MediaGlow.onViewerClosed();

        for (int pad: MediaGlow.PADS) {
            int[] dimensions=new int[2];
            int[] out=MediaGlow.blurSmall(new Bitmap(64,128),pad,dimensions);
            assert dimensions[0]==64+2*pad && dimensions[1]==128+2*pad;
            assert Arrays.hashCode(out)==oracle[index++];
        }
    }
}
""".replace("BODY", body))
