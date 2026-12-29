"""Replay chat rendering and scheduling decisions with a deterministic clock."""
from test_hg4_visuals import JAVA, run_fixture


def test_translation_wakeups(tmp_path):
    chat = (JAVA / "org/telegram/ui/ChatActivity.java").read_text(encoding="utf-8")
    schedule = chat[chat.index("    private long lastTranslationCheck"):chat.index("    private void checkVisibleTranslations()")]
    run_fixture(tmp_path, """
class Fixture {
    static long now, due;
    static int checks, posts, cancels;
    static Runnable pending;
    static class SystemClock {static long uptimeMillis() {return now;}}
    static class AndroidUtilities {
        static void runOnUIThread(Runnable task, long delay) {
            assert pending == null && delay >= 0;
            pending = task;
            due = now + delay;
            posts++;
        }
        static void cancelRunOnUIThread(Runnable task) {
            assert pending == task;
            pending = null;
            cancels++;
        }
    }
    void checkVisibleTranslations() {checks++;}
    static void advance(long time) {
        while (pending != null && due <= time) {
            now = due;
            Runnable task = pending;
            pending = null;
            task.run();
        }
        now = time;
    }
    SCHEDULE
    public static void main(String[] args) {
        Fixture chat = new Fixture();
        for (int i=0; i<600; i++) {
            advance(i*1000L/120);
            chat.checkTranslation(false);
        }
        advance(5000);
        assert checks == 6 && posts <= 36 && cancels == 0 && pending == null;
        advance(5010);
        chat.checkTranslation(false);
        advance(5090);
        chat.checkTranslation(false);
        advance(5239);
        assert checks == 6;
        advance(5240);
        assert checks == 7;
        chat.checkTranslation(false);
        chat.checkTranslation(true);
        chat.checkTranslation(false);
        advance(5240);
        assert checks == 8 && cancels == 1 && pending == null;
    }
}
""".replace("SCHEDULE", schedule))


def test_block_visibility_matches_prefix_sums(tmp_path):
    source = (JAVA / "org/telegram/ui/Cells/ChatMessageCell.java").read_text(encoding="utf-8")
    start = source.index("            int newFirst", source.index("    public void setVisiblePart("))
    scan = source[start:source.index("            if (lastVisibleBlockNum", start)]
    start = source.index("    private boolean intersect(float left1")
    intersect = source[start:source.index("\n    }", start)+6]
    run_fixture(tmp_path, """
import java.util.*;
class Fixture {
    static int calls;
    static class MessageObject {
        ArrayList<TextLayoutBlock> textLayoutBlocks = new ArrayList<>();
        record TextLayoutBlock(int padTop, int full, int padBottom) {
            int height(boolean collapsed) {calls++; return collapsed ? full/2 : full;}
        }
    }
    MessageObject currentMessageObject = new MessageObject();
    INTERSECT
    void compare(int p, int height, boolean transitionParams) {
        calls = 0;
        SCAN
        var blocks = currentMessageObject.textLayoutBlocks;
        assert calls <= blocks.size();
        int[] prefix = new int[blocks.size()+1];
        int start = 0;
        for (int i=0; i<blocks.size(); i++) {
            if (prefix[i] <= p) start=i;
            var b=blocks.get(i);
            prefix[i+1]=prefix[i]+b.padTop+b.height(transitionParams)+b.padBottom;
        }
        int first=-1,last=-1,count=0;
        for (int i=start; i<blocks.size(); i++) {
            if (intersect(prefix[i],prefix[i+1],p,p+height)) {
                if (first==-1) first=i;
                last=i; count++;
            }
        }
        assert first==newFirst && last==newLast && count==newCount;
    }
    public static void main(String[] args) {
        Fixture f=new Fixture();
        f.compare(0,100,false);
        for (int i=0;i<256;i++) {
            f.currentMessageObject.textLayoutBlocks.add(new MessageObject.TextLayoutBlock(i%3,i%18,i%5));
        }
        for (int p=-100;p<3300;p++) {
            f.compare(p,0,false);
            f.compare(p,100,false);
            f.compare(p,250,true);
        }
    }
}
""".replace("INTERSECT", intersect).replace("SCAN", scan))


def test_filter_switches_clear_previous_layer(tmp_path):
    source = (JAVA / "app/heartgram/settings/WallpaperVideoEffects.java").read_text(encoding="utf-8")
    start = source.index("    static void applyVideo(")
    run_fixture(tmp_path, """
class Fixture {
    static class Build {static class VERSION {static int SDK_INT=33;}}
    static final int FIRST_SHADER=8;
    static int count(){return Build.VERSION.SDK_INT>=33 ? 18 : FIRST_SHADER;}
    record WallpaperVideoEdit(int effect,int intensity) {}
    static class Paint {
        static final int FILTER_BITMAP_FLAG=2;
        Paint(int flags) {}
        int id;
        void setColorFilter(int value){id=value;}
    }
    static class View {Integer shader; void setRenderEffect(Integer value){shader=value;}}
    static class TextureView {Paint paint; void setLayerPaint(Paint p){paint=p;}}
    static int color(int id,float amount){assert amount==.5f;return id;}
    static void apply(View layer,WallpaperVideoEdit edit){layer.setRenderEffect(edit.effect());}
    METHOD
    public static void main(String[] args) {
        for(int sdk : new int[]{26,31,33,36}) {
            Build.VERSION.SDK_INT=sdk;
            TextureView t=new TextureView();
            View v=new View();
            for(int id : new int[]{0,1,7,8,17,4,0,9,0,5,8,1}) {
                applyVideo(t,v,new WallpaperVideoEdit(id,50));
                assert (t.paint==null ? 0 : t.paint.id)==(id<8 ? id : 0);
                assert (v.shader==null ? 0 : v.shader)==(id>=8 && sdk>=33 ? id : 0);
            }
            applyVideo(t,v,new WallpaperVideoEdit(11,0));
            assert t.paint==null && v.shader==null;
        }
    }
}
""".replace("METHOD", source[start:source.index("\n    }",start)+6]))
