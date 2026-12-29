"""Exercise the wallpaper view's source and edit transitions without an Android runtime."""
from test_hg4_visuals import JAVA, run_fixture


def test_clip_end_sentinel_and_effect_changes_reuse_the_decoder(tmp_path):
    source = (JAVA / "app/heartgram/settings/VideoWallpaper.java").read_text(encoding="utf-8")
    show = source[source.index("    public void show(Uri"):source.index("    public static boolean motionAllowed()")]
    start = source.index("    private static MediaItem mediaItem(")
    item = source[start:source.index("\n    }", start)+6]
    run_fixture(tmp_path, """
import java.util.Objects;

class Fixture {
    record Uri(int id) {}
    static class WallpaperPlayback { static WallpaperPlayback saved() { return new WallpaperPlayback(); } }
    void configure(WallpaperPlayback limits) {}
    void resetTimer() {}
    int crops;
    void crop() { crops++; }
    record WallpaperVideoEdit(long startMs, long endMs, int effect, Integer crop) {
        WallpaperVideoEdit(long startMs, long endMs, int effect) { this(startMs, endMs, effect, 100); }
        int intensity() { return 100; }
        static final WallpaperVideoEdit DEFAULT = new WallpaperVideoEdit(0,0,0);
        static WallpaperVideoEdit current = DEFAULT;
        static WallpaperVideoEdit saved(Uri uri) { return current; }
    }
    record MediaItem(Uri uri, ClippingConfiguration clip) {
        static class Builder {
            Uri uri; ClippingConfiguration clip;
            Builder setUri(Uri value) { uri=value; return this; }
            Builder setClippingConfiguration(ClippingConfiguration range) { clip=range; return this; }
            MediaItem build() { return new MediaItem(uri,clip); }
        }
        record ClippingConfiguration(long start, long end) {
            static class Builder {
                long start, end=Long.MIN_VALUE;
                Builder setStartPositionMs(long value) { start=value; return this; }
                Builder setEndPositionMs(long value) { end=value; return this; }
                ClippingConfiguration build() { return new ClippingConfiguration(start,end); }
            }
        }
    }
    static class WallpaperVideoEffects {
        static void applyVideo(Fixture view, Fixture layer, WallpaperVideoEdit edit) {
            assert layer == view.effectsTarget;
            view.applied = edit.effect(); view.calls++;
        }
    }
    Fixture effectsTarget = this;
    WallpaperVideoEdit edit = WallpaperVideoEdit.DEFAULT;
    Uri source;
    MediaItem playing;
    boolean active, preview;
    int calls, applied, starts;
    void clearFrameAndRelease() { playing=null; }
    void updatePlayback() {
        if (active && source!=null && playing==null) { playing=mediaItem(source, edit); starts++; }
        if (!active) playing=null;
    }
""" + show + item + """
    public static void main(String[] args) {
        var view = new Fixture();
        var uri = new Uri(1);
        view.show(uri,true);
        assert view.starts==1 && view.playing.clip().end()==Long.MIN_VALUE;
        var clip = new WallpaperVideoEdit(1250,8400,2);
        view.show(uri,true,clip);
        assert view.starts==2 && view.preview && view.applied==2;
        assert view.playing.clip().start()==1250 && view.playing.clip().end()==8400;
        for(int i=0;i<60;i++) view.show(uri,true,new WallpaperVideoEdit(1250,8400,3));
        assert view.calls==3 && view.applied==3 && view.starts==2;
        view.show(uri,true,new WallpaperVideoEdit(1250,8400,3,200));
        assert view.crops==1 && view.calls==3 && view.starts==2;
        WallpaperVideoEdit.current = new WallpaperVideoEdit(1250,0,4);
        view.show(uri,true);
        assert view.starts==3 && !view.preview && view.applied==4;
        assert view.playing.clip().start()==1250 && view.playing.clip().end()==Long.MIN_VALUE;
        view.show(new Uri(2),true);
        assert view.starts==4 && view.playing.uri().id()==2 && view.calls==5;
        view.show(null,false);
        assert view.playing==null && view.applied==0;
    }
}
""")


def test_unlock_keeps_poster_until_new_decoder_and_texture_are_ready(tmp_path):
    source = (JAVA / "app/heartgram/settings/VideoWallpaper.java").read_text(encoding="utf-8")

    def section(start, end):
        offset = source.index(start)
        return source[offset:source.index(end, offset)].replace("@Override ", "")

    run_fixture(tmp_path, """
class Fixture {
    static final int VISIBLE=0;
    boolean active=true, interactive=true, shown=true, available=true, releasing, expired;
    boolean hasFrame, preview, timerStarted;
    int visibility, starts, reveals, timers, videoWidth, videoHeight;
    float alpha;
    Object source=new Object(), failedUri;
    long retryAt;
    Playback playback;
    Runnable onFrameChanged, autoStop=()->{};
    static class SurfaceTexture {}
    SurfaceTexture texture=new SurfaceTexture();
    SurfaceTexture getSurfaceTexture(){return texture;}
    static class android {static class os {static class SystemClock {static long elapsedRealtime(){return 0;}}}}
    static class AndroidUtilities {static void runOnUIThread(Runnable task){task.run();}}
    static class VideoSize {int width=100,height=100; float pixelWidthHeightRatio=1;}
    boolean motionAllowed(){return true;}
    int getWindowVisibility(){return visibility;}
    boolean isShown(){return shown;}
    boolean isAvailable(){return available;}
    void crop(){}
    void resetTimer(){timerStarted=expired=false;}
    void setFrame(boolean frame){hasFrame=frame;}
    void setAlpha(float value){alpha=value;}
    void removeCallbacks(Runnable callback){}
    void postDelayed(Runnable task,long ms){if(task==autoStop){assert ms==600000; timers++;}}
    Fixture limits=this;
    int minutes(){return 10;}
    Fixture animate(){return this;}
    Fixture alpha(float a){alpha=a;return this;}
    Fixture setDuration(int ms){return this;}
    Fixture withEndAction(Runnable task){return this;}
    void start(){reveals++;}
    void cancel(){}
    class Playback {
        boolean closed, rendered, textureUpdated;
        Runnable timeout;
        Playback player=this;
        VideoSize getVideoSize(){return new VideoSize();}
        void start(){starts++;}
        void release(){closed=true;}
        void error(){throw new AssertionError();}
""" + section("        @Override public void onRenderedFirstFrame()", "        private void error()") + """
    }
""" + section("    private void updatePlayback()", "    @Override protected void onAttachedToWindow()") + section(
        "    @Override public boolean onSurfaceTextureDestroyed(", "    private void crop()") + """
    public static void main(String[] args) {
        Fixture v=new Fixture();
        v.updatePlayback();
        Playback first=v.playback;
        v.onSurfaceTextureUpdated(v.texture);
        assert !v.hasFrame && v.alpha<.01f;
        first.onRenderedFirstFrame();
        assert v.hasFrame && v.reveals==1 && v.timers==1;
        v.pause(); // a swipe alone keeps the outgoing image
        assert v.hasFrame && first.closed;
        v.interactive=false;
        v.updatePlayback();
        assert !v.hasFrame && v.alpha==0 && v.playback==null;
        v.active=v.interactive=true;
        v.updatePlayback(); // release of the original player is still pending
        assert v.playback==null;
        v.releasing=false;
        v.updatePlayback();
        assert v.starts==2 && !v.hasFrame && v.alpha>0 && v.alpha<.01f;
        first.revealIfReady(); // obsolete decoder
        v.playback.onRenderedFirstFrame();
        v.onSurfaceTextureUpdated(new SurfaceTexture());
        assert !v.hasFrame && v.reveals==1 && v.timers==1;
        for(int i=0;i<30;i++) v.onSurfaceTextureUpdated(v.texture);
        assert v.hasFrame && v.reveals==2 && v.timers==2;
        v.visibility=4;
        v.updatePlayback();
        assert !v.hasFrame && v.alpha==0 && v.playback==null;
        v.visibility=VISIBLE;
        v.releasing=v.available=false;
        v.updatePlayback();
        assert v.playback==null && v.alpha>0 && v.alpha<.01f;
        v.available=true;
        v.updatePlayback();
        v.playback.onRenderedFirstFrame();
        v.onSurfaceTextureDestroyed(v.texture);
        v.onSurfaceTextureUpdated(v.texture);
        assert !v.hasFrame && v.reveals==2;
    }
}
""")
