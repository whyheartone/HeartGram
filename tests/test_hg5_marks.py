"""Waveform chapter rendering, live entry wiring, and scoped recycled-cell guards."""
from test_hg4_player import JAVA, PLAYER, run_java


def test_waveform_chapters_draw_at_native_waveform_coordinates(tmp_path):
    waveform = (JAVA / "org/telegram/ui/Components/SeekBarWaveform.java").read_text()
    cell = (JAVA / "org/telegram/ui/Cells/ChatMessageCell.java").read_text()
    assert "seekBarWaveform.drawChapterMarks(canvas, voiceChapterMarks.positions, bubbleColor)" in cell
    assert "voiceChapterMarks.matches(currentMessageObject)" in cell
    assert "seekBarWaveform.drawChapterLabel(canvas, voiceChapterMarks.positions, voiceChapterMarks.names, bubbleColor)" in cell
    assert "observeWaveform(voiceChapterListener)" in cell
    assert "forgetVoiceChapters();\n        detachHeartGramReplyThread();" in cell
    assert "refreshVoiceChapters();\n        useTranscribeButton" in cell
    assert "Chapter" not in waveform.split("public boolean onTouch(", 1)[1].split("public float getProgress", 1)[0]
    paint = waveform[waveform.index("    private Paint chapterPaint;"):waveform.index("    private void drawFill(")]
    run_java(tmp_path, {"WaveformTest.java": """
import java.util.ArrayList;
class WaveformTest {
    static int dp(float d) { return Math.round(d); }
    static class AndroidUtilities { static float dpf2(float d) { return d; } }
    static class ColorUtils {
        static double calculateLuminance(int color) {
            return (color & 0x00ffffff) < 0x777777 ? 0 : 1;
        }
        static int compositeColors(int foreground, int background) { return foreground; }
    }
    static class Paint {
        static final int ANTI_ALIAS_FLAG = 1;
        int color;
        Paint(int flags) {}
        void setColor(int color) { this.color = color; }
    }
    static class TextPaint extends Paint {
        TextPaint(int flags) { super(flags); }
        void setTextSize(int size) {}
        float measureText(String text) { return text.length() * 5; }
    }
    static class TextUtils {
        enum TruncateAt { END }
        static CharSequence ellipsize(String s, TextPaint p, int width, TruncateAt where) {
            return p.measureText(s) <= width ? s : s.substring(0, width / 5 - 1) + "…";
        }
    }
    record Rect(float left, float top, float right, float bottom, int color) {}
    static class Canvas {
        final ArrayList<Rect> rects = new ArrayList<>();
        String text;
        void drawText(String value, float x, float y, TextPaint paint) { text = value; }
        void drawRoundRect(float l, float t, float r, float b, float rx, float ry, Paint paint) {
            rects.add(new Rect(l, t, r, b, paint.color));
        }
    }
    byte[] waveformBytes = {1};
    int width = 100, height = 30;
    boolean exploding, isUnread, selected;
    int outerColor = 0xff222222, innerColor = 0xff555555, selectedColor = 0xffbbbbbb;
    float alpha = 1, explosionRate, progress;
    PAINT
    public static void main(String[] args) {
        WaveformTest waveform = new WaveformTest();
        Canvas canvas = new Canvas();
        waveform.drawChapterMarks(canvas, new float[] {Float.NaN, 0, .001f, .5f, .99f, 1}, 0xffffffff);
        assert canvas.rects.size() == 6;
        Rect midpoint = canvas.rects.get(3);
        assert (midpoint.left + midpoint.right) / 2 == 50 && midpoint.color == 0xffffffff;
        assert canvas.rects.get(2).color == 0xff101722;
        waveform.drawChapterLabel(canvas, new float[] { .1f, .5f }, new String[] {"Intro", "Very long selected bookmark title"}, 0xffffffff);
        assert canvas.text.equals("Intro");
        waveform.progress = .7f;
        waveform.drawChapterLabel(canvas, new float[] { .1f, .5f }, new String[] {"Intro", "Very long selected bookmark title"}, 0xffffffff);
        assert canvas.text.startsWith("Very long") && canvas.text.endsWith("…");
        assert canvas.rects.get(0).left >= 0 && canvas.rects.get(4).right <= 100;
        assert midpoint.top < 10 && midpoint.bottom > 20;
        canvas.rects.clear();
        waveform.width = 10;
        waveform.alpha = .5f;
        waveform.drawChapterMarks(canvas, new float[] {0, .48f, .50f, .99f}, 0xff000000);
        assert canvas.rects.size() == 4 && canvas.rects.get(1).color == 0x7fffffff;
        canvas.rects.clear();
        waveform.exploding = true;
        waveform.drawChapterMarks(canvas, new float[] {.5f}, 0xff000000);
        assert canvas.rects.isEmpty();
        waveform.exploding = false;
        waveform.waveformBytes = null;
        waveform.drawChapterMarks(canvas, new float[] {.5f}, 0xff000000);
        assert canvas.rects.isEmpty();
    }
}
""".replace("PAINT", paint)}, "WaveformTest")


def test_waveform_snapshot_cannot_follow_recycled_or_protected_message(tmp_path):
    voice = (PLAYER / "VoiceBookmarks.java").read_text()
    marks = voice[voice.index("    public static final class WaveformMarks"):voice.index("    public static WaveformMarks waveformMarks(")]
    for marker in ('if (VoiceBookmarkStore.change', 'public static void clearDeleted', 'public static void clearDialog', 'public static void clearAccount'):
        assert "refreshWaveforms()" in voice.split(marker, 1)[1].split("\n    }", 1)[0]
    run_java(tmp_path, {"BindingTest.java": """
class BindingTest {
    static class VoiceBookmarkStore {
        record Scope(int account, long user, long dialog, long channel, int message, long document) {}
    }
    static class MessagesController {
        static boolean protectedChat;
        static MessagesController getInstance(int a) { return new MessagesController(); }
        boolean isPeerNoForwards(long dialog) { return protectedChat; }
    }
    static class UserConfig {
        static int selectedAccount = 1;
        static long client = 123;
        static UserConfig getInstance(int a) { return new UserConfig(); }
        long getClientUserId() { return client; }
    }
    static class TLRPC { static class Document { long id = 332; } }
    static class Peer { long channel_id = 5; }
    static class Media { int ttl_seconds; }
    static class Message {
        int ttl, ttl_period, destroyTime;
        boolean noforwards;
        Media media = new Media();
        Peer peer_id = new Peer();
    }
    static class MessageObject {
        int currentAccount = 1, id = 17;
        long dialog = -5;
        boolean deleted, scheduled, retainedDeleted;
        int eventId;
        boolean isAyuDeleted() { return retainedDeleted; }
        Message messageOwner = new Message();
        TLRPC.Document document = new TLRPC.Document();
        int getId() { return id; }
        long getDialogId() { return dialog; }
        TLRPC.Document getDocument() { return document; }
    }
    MARKS
    public static void main(String[] args) {
        var marks = new WaveformMarks(new VoiceBookmarkStore.Scope(1, 123, -5, 5, 17, 332), new float[]{.5f}, new String[]{"Cue"});
        var voice = new MessageObject();
        assert marks.matches(voice) && marks.positions[0] == .5f;
        voice.id++;
        assert !marks.matches(voice);
        voice.id--;
        voice.document.id++;
        assert !marks.matches(voice);
        voice.document.id--;
        voice.dialog--;
        assert !marks.matches(voice);
        voice.dialog++;
        voice.messageOwner.peer_id.channel_id++;
        assert !marks.matches(voice);
        voice.messageOwner.peer_id.channel_id--;
        UserConfig.selectedAccount++;
        assert !marks.matches(voice);
        UserConfig.selectedAccount--;
        UserConfig.client++;
        assert !marks.matches(voice);
        UserConfig.client--;
        voice.messageOwner.ttl_period = 1;
        assert !marks.matches(voice);
        voice.messageOwner.ttl_period = 0;
        voice.messageOwner.media.ttl_seconds = 0x7fffffff;
        assert !marks.matches(voice);
        voice.messageOwner.media.ttl_seconds = 0;
        voice.messageOwner.noforwards = true;
        assert !marks.matches(voice);
        voice.messageOwner.noforwards = false;
        MessagesController.protectedChat = true;
        assert !marks.matches(voice);
        MessagesController.protectedChat = false;
        voice.retainedDeleted = true;
        assert !marks.matches(voice);
        voice.retainedDeleted = false;
        voice.eventId = 12;
        assert !marks.matches(voice);
        voice.eventId = 0;
        voice.deleted = true;
        assert !marks.matches(voice);
    }
}
""".replace("MARKS", marks)}, "BindingTest")
