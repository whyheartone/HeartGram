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
        static void apply(Fixture view, WallpaperVideoEdit edit) {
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
