"""Decode the shipped voice waveform and exercise the editor's exact seek/transport hooks."""
from test_hg4_player import PLAYER, run_java


def method(source, signature):
    start = source.index(signature)
    return source[start:source.index("\n    }", start) + len("\n    }")]


def test_telegram_waveform_cross_byte_samples(tmp_path):
    timeline = (PLAYER / "VoiceMarkTimeline.java").read_text()
    editor = (PLAYER / "VoiceBookmarkEditor.java").read_text()
    assert "wave.setWaveform(waveformBytes());" in editor
    assert "message.getWaveform()" not in editor  # opening doesn't initiate waveform generation or download
    assert "setSecondaryProgressTintList" in timeline
    assert "setLabelClickListener" in editor
    assert "if (label == selected || start < priorRight" in timeline
    run_java(tmp_path, {"TimelineTest.java": """
class TimelineTest {
    SAMPLE
    public static void main(String[] args) {
        byte[] packed = {(byte) 0b110_10010, (byte) 0b0_11100_10, (byte) 0b00101111};
        assert sample(packed, 0) == 18;
        // The last 3 bits of byte 0 are the high 3 bits of the next 5-bit sample.
        assert sample(packed, 1) == 26;
        assert sample(packed, 2) == 28;
        assert sample(packed, 3) == 15;
    }
}
""".replace("SAMPLE", method(timeline, "    static int sample("))}, "TimelineTest")


def test_exact_transport_does_not_seek_other_voice_or_autoplay_on_open(tmp_path):
    editor = (PLAYER / "VoiceBookmarkEditor.java").read_text()
    opens = editor.split("    void show()", 1)[1].split("    private static LinearLayout.LayoutParams square()", 1)[0]
    assert "player.playVoiceBookmark(" not in opens
    assert "wave.isCancellingTouch()" in opens
    methods = "\n".join(method(editor, sig) for sig in (
        "    private boolean samePlayingVoice(", "    private void togglePlayback(",
        "    private void finishScrubbing(", "    static String time("))
    run_java(tmp_path, {"TransportTest.java": """
import java.util.Locale;
class TransportTest {
    record Scope(int account, long user, long dialog, int message, int document) {}
    record Document(int id) {}
    static class MessageObject {
        int currentAccount = 1, id = 4;
        long dialog = -5;
        Document doc = new Document(77);
        int getId() { return id; }
        long getDialogId() { return dialog; }
        Document getDocument() { return doc; }
    }
    static class UserConfig {
        static int selectedAccount = 1;
        static long client = 123;
        static UserConfig getInstance(int a) { return new UserConfig(); }
        long getClientUserId() { return client; }
    }
    record Mark(long timeMs) {}
    final class Player {
        MessageObject track;
        boolean paused, loading;
        long seek = -1, start = -1;
        int stops, resumed;
        MessageObject getPlayingMessageObject() { return track; }
        boolean isMessagePaused() { return paused; }
        boolean isDownloadingCurrentMessage() { return loading; }
        long getProgressMs(MessageObject m) { return 800; }
        void pauseMessage(MessageObject m, boolean fade) { stops++; paused = true; }
        boolean playMessage(MessageObject m) { resumed++; paused = false; return true; }
        void seekToProgressMs(MessageObject m, long ms) { seek = ms; }
        boolean playVoiceBookmark(MessageObject m, long ms) { start = ms; return true; }
    }
    static class AndroidUtilities { static void cancelRunOnUIThread(Runnable r) {} }
    final Runnable ticker = () -> {};
    final Scope binding = new Scope(1, 123, -5, 4, 77);
    final MessageObject message = new MessageObject();
    final Player player = new Player();
    int cursorMs = 1325;
    Mark selected;
    boolean authorized = true;
    boolean valid() { return authorized; }
    void showError() { throw new AssertionError(); }
    METHODS
    public static void main(String[] args) {
        var ctl = new TransportTest();
        assert time(61025).equals("1:01.025");
        ctl.finishScrubbing();
        assert ctl.player.start == -1 && ctl.player.seek == -1;
        ctl.player.track = new MessageObject();
        ctl.player.track.doc = new Document(756);
        ctl.finishScrubbing();
        assert ctl.player.seek == -1;
        ctl.togglePlayback();
        assert ctl.player.start == 1325 && ctl.player.stops == 0;
        ctl.player.track = ctl.message;
        ctl.selected = new Mark(1550);
        ctl.finishScrubbing();
        assert ctl.selected != null && ctl.selected.timeMs() == 1550 && ctl.player.seek == 1325;
        ctl.togglePlayback();
        assert ctl.player.stops == 1 && ctl.player.paused;
        ctl.player.start=-1;
        ctl.togglePlayback();
        assert ctl.player.resumed == 1 && !ctl.player.paused && ctl.player.start == -1;
        ctl.player.loading = true;
        ctl.togglePlayback();
        assert ctl.player.stops == 1 && ctl.player.start == -1;
        ctl.cursorMs = 2445;
        ctl.finishScrubbing();
        assert ctl.player.seek == 1325;
        UserConfig.client = 999;
        assert !ctl.samePlayingVoice();
        ctl.authorized = false;
        ctl.togglePlayback();
        assert ctl.player.start == -1 && ctl.player.stops == 1;
    }
}
""".replace("METHODS", methods)}, "TransportTest")


def test_actual_timeline_renderer_keeps_selected_label_and_avoids_collisions(tmp_path):
    timeline = (PLAYER / "VoiceMarkTimeline.java").read_text()
    methods = "\n".join(method(timeline, sig) for sig in (
        "    private float x(", "    @Override protected synchronized void onDraw(", "    private float labelLeft("))
    methods = methods.replace("@Override ", "").replace("        super.onDraw(canvas);", "")
    run_java(tmp_path, {"TimelineRenderTest.java": """
import java.nio.file.*;
import java.util.*;
class TimelineRenderTest {
    static int dp(float x) { return Math.round(x); }
    static int LAYOUT_DIRECTION_RTL = 1;
    int width = 342, height = 94, direction;
    int getLayoutDirection(){return direction;}
    int getWidth(){return width;}
    int getHeight(){return height;}
    int getPaddingLeft(){return 13;}
    int getPaddingRight(){return 13;}
    int getMax(){return 10000;}
    int cursorMs = 3400;
    int getProgress(){return cursorMs;}
    int surfaceColor = 0xfff1f3f6;
    float fontBottom = 3;
    int playedColor = 0xff275bb0, pendingColor = 0xffa4afbd, labelColor = 0xff142236;
    int playbackMs = 4100;
    float[] bars = new float[106];
    String selectedId = "two";
    record Label(String id,int ms,String text,float width) {}
    List<Label> labels = List.of(new Label("one",800,"Intro",28),new Label("two",3400,"Selected cue",67),
        new Label("three",3800,"Crowded cue",70),new Label("four",6400,"Key point",48),
        new Label("five",9900,"The end",43));
    List<Label> visibleLabels = new ArrayList<>();
    static class Paint {
        int color;
        void setColor(int c){color=c;}
        String fill(){return String.format("#%06x",color & 0x00ffffff);}
    }
    Paint paint = new Paint();
    static class Canvas {
        int rects, pins;
        final List<Float> pinPositions = new ArrayList<>();
        final List<String> texts = new ArrayList<>();
        final StringBuilder svg = new StringBuilder();
        void drawRoundRect(float l,float t,float r,float b,float rx,float ry,Paint p){
            rects++;
            if (r-l==6 && b-t==6) {pins++;pinPositions.add((r+l)/2);}
            svg.append("<rect x='"+l+"' y='"+t+"' width='"+(r-l)+"' height='"+(b-t)+"' rx='"+rx+"' fill='"+p.fill()+"'/>");
        }
        void drawRect(float l,float t,float r,float b,Paint p){drawRoundRect(l,t,r,b,0,0,p);}
        void drawLine(float a,float b,float c,float d,Paint p){drawRect(a,b,c,d+1,p);}
        void drawText(String s,float x,float y,Paint p){
            texts.add(s);
            svg.append("<text x='"+x+"' y='"+y+"' font-family='sans-serif' font-size='12' fill='"+p.fill()+"'>"+s+"</text>");
        }
    }
    METHODS
    public static void main(String[] args) throws Exception {
        var wave = new TimelineRenderTest();
        for (int i=0;i<wave.bars.length;i++) wave.bars[i]=(float)Math.abs(Math.sin(i*.48)*Math.cos(i*.11))*.87f;
        Canvas light = new Canvas(); wave.onDraw(light);
        assert light.texts.contains("Selected cue") && light.texts.contains("Intro") && light.texts.contains("The end");
        assert !light.texts.contains("Crowded cue");
        assert light.rects == wave.bars.length + 3*wave.labels.size() + 1;
        assert light.pins == wave.labels.size() && light.pinPositions.get(1) == wave.x(3400);
        wave.cursorMs = 8700;
        Canvas moved = new Canvas(); wave.onDraw(moved);
        assert moved.pinPositions.get(1) == wave.x(8700) && moved.texts.contains("Selected cue");
        assert moved.texts.contains("Crowded cue");
        wave.cursorMs = 3400;
        wave.selectedId = null;
        Canvas following = new Canvas(); wave.onDraw(following);
        assert following.texts.contains("Crowded cue") && !following.texts.contains("Selected cue");
        wave.selectedId = "two";
        wave.onDraw(new Canvas());
        assert wave.visibleLabels.size() == light.texts.size();
        wave.direction = LAYOUT_DIRECTION_RTL;
        Canvas rtl = new Canvas(); wave.onDraw(rtl);
        assert rtl.texts.contains("Selected cue") && !rtl.texts.contains("Crowded cue");
        wave.direction = 0;
        wave.playedColor=0xff87aefa; wave.pendingColor=0xff627087; wave.labelColor=0xffd6e2fc;
        Canvas dark = new Canvas(); wave.onDraw(dark);
        wave.bars = new float[0];
        Canvas noWaveform = new Canvas(); wave.onDraw(noWaveform);
        assert noWaveform.rects == wave.labels.size()*3 + 3; // flat track + playback progress + playhead
        assert noWaveform.pins == wave.labels.size();
        wave.playbackMs = -1;
        Canvas stopped = new Canvas(); wave.onDraw(stopped);
        assert stopped.rects == wave.labels.size()*3 + 1; // no signal: don't invent any bars
        assert noWaveform.texts.contains("Selected cue");
        Files.writeString(Path.of("voice-timeline-host.svg"),
            "<svg xmlns='http://www.w3.org/2000/svg' width='390' height='255' viewBox='0 0 390 255'>"
            +"<rect width='390' height='255' fill='#e9edf4'/><text x='18' y='22' font-family='sans-serif' font-size='12' fill='#202935'>Host render · synthetic waveform · not Android UI</text>"
            +"<rect x='14' y='32' width='362' height='101' rx='14' fill='#fff'/><g transform='translate(24,36)'>"+light.svg+"</g>"
            +"<rect x='14' y='142' width='362' height='101' rx='14' fill='#1d2534'/><g transform='translate(24,146)'>"+dark.svg+"</g></svg>");
    }
}
""".replace("METHODS", methods)}, "TimelineRenderTest")


def test_editor_loads_immutable_existing_marks_and_filters_outdated_positions(tmp_path):
    editor = (PLAYER / "VoiceBookmarkEditor.java").read_text()
    run_java(tmp_path, {"EditorReloadTest.java": """
import java.util.*;
class EditorReloadTest {
    record Mark(long timeMs) {}
    static class VoiceBookmarkStore {
        static List<Mark> list(Object binding) { return List.of(new Mark(1551),new Mark(28001),new Mark(-1)); }
    }
    static class FileLog {static void e(Throwable t){throw new AssertionError(t);}}
    final Object binding = new Object();
    final int endMs = 23000;
    List<Mark> marks = new ArrayList<>();
    void updateMarks() {}
    void showError() {throw new AssertionError("Unexpected editor error");}
    RELOAD
    public static void main(String[] args) {
        var ctl=new EditorReloadTest();
        ctl.reload();
        assert ctl.marks.size()==1 && ctl.marks.get(0).timeMs()==1551;
    }
}
""".replace("RELOAD", method(editor, "    private void reload("))}, "EditorReloadTest")


def test_editor_drafts_survive_choosing_listening_and_retiming(tmp_path):
    editor = (PLAYER / "VoiceBookmarkEditor.java").read_text()
    draft = next(line for line in editor.splitlines() if "private record Draft(" in line)
    choose = editor[editor.index("    private String draftKey()"):editor.index("    private void updateTime()")]
    hooks = "\n".join(method(editor, sig) for sig in (
        "    private void usePlaybackPosition(", "    private void finishScrubbing(", "    private void playFrom(",
        "    private void save(", "    private void remove(", "    static String time("))
    run_java(tmp_path, {
        "android/graphics/Rect.java": "package android.graphics; public record Rect(int l,int t,int r,int b) {}",
        "DraftTest.java": """
import java.util.*;
class DraftTest {
    static class VoiceBookmarkStore { record Mark(String id,long timeMs,String name) {} }
    record Binding() {}
    final Binding binding = new Binding();
    static class AndroidUtilities {
        static void hideKeyboard(Object v) {}
        static void cancelRunOnUIThread(Runnable r) {}
    }
    static class View { static int GONE=8; void setVisibility(int n){} }
    static class Name {
        String text = "";
        String getText(){return text;}
        void setText(String title){text=title;}
        int length(){return text.length();}
        void setSelection(int i){assert i==length();}
        void post(Runnable r){r.run();}
        boolean isAttachedToWindow(){return true;}
        int getWidth(){return 200;}
        int getHeight(){return 48;}
        void requestRectangleOnScreen(android.graphics.Rect r){assert r.t()<0 && r.b()>=48;}
        void clearFocus(){}
    }
    static class Wave { int ms; void setProgress(int n){ms=n;} }
    static class Player {
        long progress=8941, listened=-1, sought=-1;
        boolean isDownloadingCurrentMessage(){return false;}
        long getProgressMs(Object v){return progress;}
        boolean playVoiceBookmark(Object v,long ms){listened=ms;return true;}
        void seekToProgressMs(Object v,long ms){sought=ms;}
    }
    static class VoiceBookmarks {
        static List<VoiceBookmarkStore.Mark> data = new ArrayList<>();
        static boolean fail;
        static boolean changeAtMs(Binding b,String id,long ms,String title) {
            if(fail)return false;
            if(id!=null) assert data.removeIf(m->m.id().equals(id));
            if(title!=null)data.add(new VoiceBookmarkStore.Mark(id==null?"new":id,ms,title));
            return true;
        }
    }
    final Name name = new Name();
    final Wave wave = new Wave();
    final View error = new View();
    final Object message = new Object();
    final Player player = new Player();
    final Runnable ticker = ()->{};
    int cursorMs=500;
    boolean authorized=true, same=false, failed=false;
    List<VoiceBookmarkStore.Mark> marks;
    VoiceBookmarkStore.Mark selected;
    DRAFT
    final HashMap<String,Draft> drafts = new HashMap<>();
    static int dp(int d){return d;}
    boolean samePlayingVoice(){return same;}
    boolean valid(){return authorized;}
    int clamp(long ms){return (int)Math.max(0,Math.min(ms,14000));}
    void reload(){marks=List.copyOf(VoiceBookmarks.data);}
    void updateMarks(){}
    void updateTime(){}
    void showError(){failed=true;}
    CHOOSE
    HOOKS
    public static void main(String[] args) {
        var ctl=new DraftTest();
        var a=new VoiceBookmarkStore.Mark("a",1275,"A");
        var b=new VoiceBookmarkStore.Mark("b",8900,"B");
        VoiceBookmarks.data.addAll(List.of(a,b));
        ctl.reload();
        ctl.name.text="draft"; ctl.choose(a);
        assert ctl.name.text.equals("A") && ctl.wave.ms==1275 && ctl.player.sought==-1;
        ctl.cursorMs=1912; ctl.name.text="moved";
        ctl.choose(b); ctl.choose(a);
        assert ctl.wave.ms==1912 && ctl.name.text.equals("moved");
        ctl.playFrom(b);
        assert ctl.player.listened==8900 && ctl.cursorMs==1912 && ctl.name.text.equals("moved");
        VoiceBookmarks.fail=true; ctl.save();
        assert ctl.failed && ctl.selected==a && ctl.cursorMs==1912 && ctl.name.text.equals("moved");
        VoiceBookmarks.fail=false; ctl.save();
        assert ctl.marks.size()==2 && ctl.selected.id().equals("a") && ctl.selected.timeMs()==1912;
        ctl.choose(null);
        assert ctl.cursorMs==500 && ctl.name.text.equals("draft");
        ctl.usePlaybackPosition(); assert ctl.cursorMs==500;
        ctl.same=true; ctl.usePlaybackPosition();
        assert ctl.cursorMs==8941 && ctl.wave.ms==8941 && ctl.player.sought==-1;
        ctl.choose(b); ctl.remove();
        assert ctl.marks.size()==1 && ctl.selected==null && ctl.name.text.equals("draft") && ctl.cursorMs==8941;
        ctl.save(); assert ctl.selected.id().equals("new") && ctl.marks.size()==2;
        ctl.authorized=false; ctl.remove(); ctl.playFrom(a);
        assert ctl.marks.size()==2 && ctl.player.listened==8900;
    }
}
""".replace("DRAFT", draft).replace("CHOOSE", choose).replace("HOOKS", hooks)},
        "DraftTest")
