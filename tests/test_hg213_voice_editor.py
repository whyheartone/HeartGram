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
    opens = editor.split("    void show()", 1)[1].split("    private static int assignId", 1)[0]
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
        int stops;
        MessageObject getPlayingMessageObject() { return track; }
        boolean isMessagePaused() { return paused; }
        boolean isDownloadingCurrentMessage() { return loading; }
        long getProgressMs(MessageObject m) { return 800; }
        void pauseMessage(MessageObject m, boolean fade) { stops++; }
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
    void choose(Mark mark, boolean moveCursor) { selected = mark; }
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
        assert ctl.selected == null && ctl.player.seek == 1325;
        ctl.togglePlayback();
        assert ctl.player.stops == 1;
        ctl.player.loading = true;
        ctl.cursorMs = 2445;
        ctl.finishScrubbing();
        assert ctl.player.seek == 1325;
        UserConfig.client = 999;
        assert !ctl.samePlayingVoice();
        ctl.authorized = false;
        ctl.togglePlayback();
        assert ctl.player.start == 1325 && ctl.player.stops == 1;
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
        int rects;
        final List<String> texts = new ArrayList<>();
        final StringBuilder svg = new StringBuilder();
        void drawRoundRect(float l,float t,float r,float b,float rx,float ry,Paint p){
            rects++;
            svg.append("<rect x='"+l+"' y='"+t+"' width='"+(r-l)+"' height='"+(b-t)+"' rx='"+rx+"' fill='"+p.fill()+"'/>");
        }
        void drawRect(float l,float t,float r,float b,Paint p){drawRoundRect(l,t,r,b,0,0,p);}
        void drawLine(float a,float b,float c,float d,Paint p){drawRect(a,b,c,d+1,p);}
        void drawText(String s,float x,float y,Paint p){
            texts.add(s);
            svg.append("<text x='"+x+"' y='"+y+"' font-family='sans-serif' font-size='11' fill='"+p.fill()+"'>"+s+"</text>");
        }
    }
    METHODS
    public static void main(String[] args) throws Exception {
        var wave = new TimelineRenderTest();
        for (int i=0;i<wave.bars.length;i++) wave.bars[i]=(float)Math.abs(Math.sin(i*.48)*Math.cos(i*.11))*.87f;
        Canvas light = new Canvas(); wave.onDraw(light);
        assert light.texts.contains("Selected cue") && light.texts.contains("Intro") && light.texts.contains("The end");
        assert !light.texts.contains("Crowded cue");
        assert light.rects == wave.bars.length + wave.labels.size();
        assert wave.visibleLabels.size() == light.texts.size();
        wave.direction = LAYOUT_DIRECTION_RTL;
        Canvas rtl = new Canvas(); wave.onDraw(rtl);
        assert rtl.texts.contains("Selected cue") && !rtl.texts.contains("Crowded cue");
        wave.direction = 0;
        wave.playedColor=0xff87aefa; wave.pendingColor=0xff627087; wave.labelColor=0xffd6e2fc;
        Canvas dark = new Canvas(); wave.onDraw(dark);
        wave.bars = new float[0];
        Canvas noWaveform = new Canvas(); wave.onDraw(noWaveform);
        assert noWaveform.rects == wave.labels.size() + 1; // one honest flat track, never fake bars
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
