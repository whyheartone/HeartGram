"""JVM probes for the actual client methods, without an Android build."""
from test_hg4_websupport import JAVA, run_java

AYU = JAVA / "com/radolyn/ayugram/utils"
UI = JAVA / "org/telegram/ui"


def method(code, signature):
    start = code.index(signature)
    end = code.index("\n    }", start)
    return code[start:end + 6]


def test_settings_refresh_scope(tmp_path):
    settings = (UI / "SettingsActivity.java").read_text()
    run_java(tmp_path, [], {}, """
    class Settings {
        static class NotificationCenter {
            static int updateInterfaces=1, starBalanceUpdated=2, newSuggestionsAvailable=3,
                walletUpdate=4, walletStakingUpdate=5, appConfigUpdated=6;
        }
        static class MessagesController {
            static int UPDATE_MASK_NAME=1, UPDATE_MASK_AVATAR=2, UPDATE_MASK_PHONE=4,
                UPDATE_MASK_USER_PHONE=8, UPDATE_MASK_EMOJI_STATUS=16;
        }
        static class GramWalletStaking {
            static int loads;
            static GramWalletStaking getInstance(int id){return new GramWalletStaking();}
            void load(boolean force){loads++;}
        }
        int currentAccount, headers, lists;
        boolean paused, pendingInfoUpdate, pendingItemsUpdateAnimated;
        Settings listView=this, adapter=this;
        boolean isPaused(){return paused;}
        void setInfo(){headers++;}
        void update(boolean animated){lists++;}
        NOTIFY
        SCHEDULE
        public static void main(String[] args) {
            Settings s=new Settings();
            s.didReceivedNotification(1,0,2);
            s.didReceivedNotification(1,0,32);
            if(s.headers!=1 || s.lists!=0) throw new AssertionError("avatar rebuilt settings");
            for(int i=2;i<=6;i++) s.didReceivedNotification(i,0);
            if(s.lists!=5 || s.headers!=1 || GramWalletStaking.loads!=1) throw new AssertionError();
            s.didReceivedNotification(1,0,4);
            if(s.headers!=2 || s.lists!=6) throw new AssertionError("phone suggestion");
            s.paused=true;
            s.didReceivedNotification(4,0);
            s.didReceivedNotification(1,0,1);
            if(s.headers!=2 || s.lists!=6 || GramWalletStaking.loads!=1 || !s.pendingInfoUpdate)
                throw new AssertionError("hidden settings");
        }
    }
    """.replace("NOTIFY", method(settings, "public void didReceivedNotification("))
       .replace("SCHEDULE", method(settings, "private void scheduleItemsUpdate(")), "Settings")
    fill = method(settings, "private void fillItems(")
    assert "accountNumbers" not in fill
    assert "wallet.getBalance()" not in fill and "getTotalBalance()" in fill


def test_fade_resize_keeps_color_and_reuses_mask(tmp_path):
    fade = (UI / "Components/blur3/BlurredBackgroundWithFadeDrawable.java").read_text()
    run_java(tmp_path, [], {}, """
    class Fade {
        static class Color {static int BLACK=0;}
        int fadeHeight, builds;
        boolean opacity;
        static class Paint {Fade attached; void setShader(Fade value){attached=value;}}
        Paint maskFadeGradientPaint=new Paint(), colorStaticPaint=new Paint();
        Fade shader, gradientShader, composeShader, matrix=this;
        Fade createGradient(int color,boolean opaque){builds++;return this;}
        void reset(){} void setScale(int x,int y){} void postTranslate(int x,int y){} void setLocalMatrix(Fade m){}
        METHOD
        public static void main(String[] args) {
            Fade f=new Fade();
            f.setFadeHeight(-48,true);
            f.colorStaticPaint.attached=f.gradientShader=f;
            f.setFadeHeight(-56,true);
            if(f.colorStaticPaint.attached==null || f.builds!=1) throw new AssertionError("resize");
            f.setFadeHeight(-56,false);
            if(f.builds!=2 || f.gradientShader!=null) throw new AssertionError("opacity");
        }
    }
    """.replace("METHOD",method(fade,"public void setFadeHeight(")), "Fade")


def test_moved_haptic_calls_respect_client_settings():
    for path, action in [
        ("ChannelCreateActivity.java", "Haptics.reject(nameTextView)"),
        ("ChannelCreateActivity.java", "Haptics.reject(checkTextView)"),
        ("GroupCreateFinalActivity.java", "Haptics.reject(editText)"),
        ("Cells/Messages/GiftCardActionLayout.java", "Haptics.Action.CONTEXT"),
        ("Components/VideoMessageViewOnce.java", "Haptics.Action.CAMERA"),
    ]:
        source = (UI / path).read_text()
        assert action in source and ".vibrate(200)" not in source and ".performHapticFeedback(" not in source


def test_chat_resources_keep_initialized_message_paints():
    theme = (UI / "ActionBar/Theme.java").read_text()
    common = method(theme, "public static void createCommonMessageResources()")
    chat = method(theme, "public static void createCommonChatResources()")
    assert chat.split("{", 1)[1].strip().startswith("createCommonMessageResources();")
    for line in common.splitlines():
        if " = new TextPaint(" in line:
            assert line.strip().split(" = ")[0] + " = new " not in chat


def test_deleted_message_draw_state():
    cell = (UI / "Cells/ChatMessageCell.java").read_text()
    draw = method(cell, "private void drawChatContent(Canvas canvas)")
    # All early exits must precede the layer covered by Telegram's restore.
    assert draw.rindex("return;") < draw.index("canvas.getSaveCount()") < draw.index("canvas.saveLayerAlpha(null")
    assert draw.index("canvas.restoreToCount(restore);") < draw.index("drawGroupItemDeletedBadge")
    assert "canvas.restore();" not in draw.split("canvas.restoreToCount(restore);")[-1]


def test_deleted_text_restores_shared_paint():
    cell = (UI / "Cells/ChatMessageCell.java").read_text()
    for signature in ("public void drawMessageText(Canvas canvas) {", "boolean caption, boolean"):
        draw = method(cell, signature)
        assert draw.index("Theme.chat_msgTextPaint.getAlpha()") < draw.index("Theme.chat_msgTextPaint.setAlpha(")
        assert draw.rstrip().endswith("Theme.chat_msgTextPaint.setAlpha(previousAlpha);\n    }")


def test_zoom_layers_only_blend_during_transition(tmp_path):
    slider = (JAVA / "app/exteraless/camera/CameraZoomSliderView.java").read_text()
    draw = method(slider, "protected void onDraw(Canvas canvas)").replace("super.onDraw(canvas);", "")
    run_java(tmp_path, [], {}, """
    class Canvas {
        int depth, layers, rows, rulers, bubbles;
        int saveLayer(float l,float t,float r,float b,Object p){++layers;return depth++;}
        int saveLayerAlpha(float l,float t,float r,float b,int alpha){return saveLayer(l,t,r,b,null);}
        int getSaveCount(){return depth;}
        void restoreToCount(int count){depth=count;}
        float expandedProgress;
        Canvas controlBounds=this;
        static class AndroidUtilities { static float dp(float v){return v;} }
        float clamp(float v,float lo,float hi){return Math.max(lo,Math.min(v,hi));}
        int getWidth(){return 360;} int getHeight(){return 120;}
        boolean isEmpty(){return false;}
        void updateLayoutBounds(){}
        boolean drawPillBackground(Canvas c,Canvas bounds,float r){return false;}
        void drawProtectionBackground(Canvas c){}
        void drawToggleRow(Canvas c,float a){rows++;}
        void drawRuler(Canvas c,float a){rulers++;}
        void drawBubble(Canvas c){bubbles++;}
        DRAW
        public static void main(String[] args) {
            for(float progress:new float[]{0f,.5f,1f}){
                Canvas c=new Canvas();
                c.expandedProgress=progress;
                c.onDraw(c);
                if(c.depth!=0 || c.layers!=(progress==.5f?3:1) || c.rows!=(progress<1?1:0)
                    || c.rulers!=(progress>0?1:0) || c.bubbles!=c.rulers) throw new AssertionError();
            }
        }
    }
    """.replace("DRAW",draw), "Canvas")


def test_round_video_labels_and_send_icon(tmp_path):
    cell = (UI / "Cells/ChatMessageCell.java").read_text()
    view = (UI / "Components/ChatActivityEnterView.java").read_text()
    run_java(tmp_path, [], {}, """
    class RoundUi {
        static int dp(int n) { return n * 3; }
        SHIFT
        static class R { static class drawable {
            static int send_extera_24=1, ic_send_heart=2, send_plane_24=0;
        }}
        static int setting;
        ICON
        public static void main(String[] args) {
            if (roundLabelShift(dp(180),dp(40)) != 0 || roundLabelShift(dp(220),dp(40)) <= 0
                    || roundLabelShift(dp(310),dp(40)) != dp(20)
                    || roundLabelShift(dp(320),dp(3)) != dp(3)
                    || roundLabelShift(dp(300),-1) != 0) throw new AssertionError();
            for (setting=0; setting<3; setting++) {
                if (getSendButtonDrawableRes()!=setting) throw new AssertionError();
            }
        }
    }
    """.replace("SHIFT", method(cell, "    private static float roundLabelShift("))
       .replace("ICON", method(view, "    public static int getSendButtonDrawableRes(")
                .replace("app.exteraless.appearance.AppearanceConfig.sendButtonIcon()", "setting")), "RoundUi")
    capsule = method(view, "    private void vmDrawCapsuleAt(")
    assert "getSendButtonDrawableRes()" in capsule and "vmSendIconRes != wanted" in capsule
    assert "send_plane_24" not in capsule


def test_profile_action_ink_center_and_caption_threshold(tmp_path):
    profile = (JAVA / "com/exteragram/messenger/utils/ui/ProfileUiHelper.java").read_text()
    caption = (UI / "Components/EditTextCaption.java").read_text()
    run_java(tmp_path, [], {}, """
    class LabelProbe {
        static final float MATERIAL3_LABEL_MARGIN_TOP_DP=6, MATERIAL3_LABEL_HEIGHT_DP=20;
        static float dpf2(float n) {return n * 3.125f;}
        static class Rect {
            int t,b;
            void offset(int x,int y){t+=y; b+=y;}
            void set(int l,int top,int r,int bottom){t=top; b=bottom;}
            void union(Rect r){
                if(r.isEmpty())return;
                if(isEmpty()){t=r.t; b=r.b;}
                else {t=Math.min(t,r.t); b=Math.max(b,r.b);}
            }
            boolean isEmpty(){return b<=t;}
            float exactCenterY(){return (t+b)*.5f;}
        }
        static class Text {
            Text paint=this;
            String s; int top,bottom,baseline,lines=1;
            Text getLayout(){return this;}
            String getText(){return s;}
            int getLineCount(){return lines;}
            int getLineStart(int line){return line*s.length()/lines;}
            int getLineVisibleEnd(int line){return getLineStart(line+1);}
            int getLineBaseline(int line){return baseline+line*46;}
            int getHeight(){return 60;}
            void getTextBounds(String value,int start,int end,Rect r){
                if(!value.equals(s) || end-start!=s.length()/lines) throw new AssertionError();
                r.t=top; r.b=bottom;
            }
        }
        MEASURE
        OFFSET
        void check(String title,int top,int bottom,int baseline,float center) {
            Text text=new Text(); text.s=title; text.top=top; text.bottom=bottom; text.baseline=baseline;
            for(float scale:new float[]{1f,.91f,.8f}){
                float y=getLabelTopOffset(text,scale)+center*scale;
                if(Math.abs(y-50f)>.001f)throw new AssertionError(title);
            }
        }
        static class Layout {
            int lines=1; int right;
            int getLineCount(){return lines;}
            int getLineRight(int i){return right;}
        }
        Layout layout;
        Layout getLayout(){return layout;}
        int getWidth(){return 400;}
        int getPaddingLeft(){return 15;}
        int getPaddingRight(){return 25;}
        NEAR
        public static void main(String[] args) {
            LabelProbe p=new LabelProbe();
            p.check("Настройки",-32,6,47,34);
            p.check("選擇照片",-40,4,50,32);
            p.check("Измен…",-32,0,45,29);
            p.check("",0,0,50,30);
            Text wrapped=new Text(); wrapped.s="選擇照片"; wrapped.lines=2;
            wrapped.top=-40; wrapped.bottom=4; wrapped.baseline=50;
            Rect ink=measureLabelInk(wrapped);
            if(ink.t!=10 || ink.b!=100) throw new AssertionError("multiline ink");
            if(p.isNearRightCaption(48))throw new AssertionError();
            p.layout=new Layout();
            for(int x:new int[]{0,311,312,358,300}) {
                p.layout.right=x;
                if(p.isNearRightCaption(48)!=(x>=312))throw new AssertionError();
            }
            p.layout.lines=2;
            if(!p.isNearRightCaption(48))throw new AssertionError();
        }
    }
    """.replace("MEASURE",method(profile,"    public static Rect measureLabelInk("))
       .replace("OFFSET",method(profile,"    public static float getLabelTopOffset("))
       .replace("NEAR",method(caption,"    public boolean isNearRightCaption(")), "LabelProbe")


def test_leak_check_uses_natural_collection(tmp_path):
    source = (JAVA / "org/telegram/messenger/utils/LeakDetector.java").read_text()
    assert "System.gc(" not in source
    run_java(tmp_path, [], {}, """
    import java.util.*;
    class LeakProbe {
        final int LEAK_THRESHOLD=5;
        int live=5;
        LeakProbe registry=this;
        Set<Class<?>> reportedLeaks=new HashSet<>();
        Map<Class<?>,java.lang.ref.WeakReference<Object>> pendingRecheck=new HashMap<>();
        Set<Class<?>> keySetUnchecked(){return Set.of(String.class);}
        int countLiveInstances(Class<?> kind){return live;}
        CHECK
        CONFIRM
        public static void main(String[] args) {
            LeakProbe p=new LeakProbe();
            p.check();
            if(p.pendingRecheck.size()!=1 || !p.reportedLeaks.isEmpty())throw new AssertionError();
            p.live=4; p.check();
            if(!p.pendingRecheck.isEmpty() || !p.reportedLeaks.isEmpty())throw new AssertionError();
            p.live=7; p.check();
            p.pendingRecheck.get(String.class).clear(); p.check(); p.check();
            if(!p.pendingRecheck.isEmpty() || p.reportedLeaks.size()!=1)throw new AssertionError();
        }
    }
    """.replace("CHECK",method(source,"    private void check()"))
       .replace("CONFIRM",method(source,"    private void confirmLeak(")),"LeakProbe")


def test_gift_and_profile_pack_fallbacks(tmp_path):
    import re
    packs = (JAVA / "app/exteraless/icons/BaseIconPacks.java").read_text()
    aliases = dict(re.findall(r"ids.put\(R.drawable\.(\w+), R.drawable\.(\w+)\);", packs))
    assert {"filled_gift_send","filled_crown_on","filled_crown_off","filled_share","outline_profile_photo"} <= aliases.keys()
    assert not aliases.keys() & set(aliases.values())
    for theme in ("Solar","Remix"):
        entries = method(packs,"    private static SparseIntArray build" + theme + "(")
        assert set(aliases.values()) <= set(re.findall(r"map.put\(R.drawable\.(\w+),",entries))
    ids = ", ".join(f"{name}={i}" for i,name in enumerate(sorted(set(aliases) | set(aliases.values())),1))
    run_java(tmp_path, [], {}, """
    class PackProbe {
        static class R {static class drawable {static int IDS;}}
        static class SparseIntArray {
            java.util.Map<Integer,Integer> map=new java.util.HashMap<>();
            SparseIntArray(int n){}
            void put(int k,int v){map.put(k,v);}
            int get(int k){return get(k,0);}
            int get(int k,int d){return map.getOrDefault(k,d);}
        }
        static SparseIntArray active=new SparseIntArray(1);
        static SparseIntArray getMap(int n){return active;}
        static int getSelected(){return 1;}
        ALIASES
        FALLBACK
        ICON
        public static void main(String[] args) {
            int id=R.drawable.filled_gift_send;
            if(getIcon(id)!=id)throw new AssertionError();
            active.put(R.drawable.gift,111);
            if(getIcon(id)!=111)throw new AssertionError();
            active.put(id,222);
            if(getIcon(id)!=222 || getIcon(500)!=500)throw new AssertionError();
        }
    }
    """.replace("IDS", ids).replace("ALIASES",method(packs,"    private static final class Aliases {"))
       .replace("FALLBACK",method(packs,"    static int fallbackIcon("))
       .replace("ICON",method(packs,"    public static int getIcon(")), "PackProbe")


def test_font_line_metrics(tmp_path):
    fonts = JAVA.parent / "assets/fonts"
    run_java(tmp_path, [JAVA / "app/heartgram/settings/FontLineMetrics.java"], {}, """
    import java.nio.*;
    import java.nio.file.*;
    import java.util.*;
    class MetricsProbe {
        static void check(boolean ok) { if (!ok) throw new AssertionError(); }
        static int table(ByteBuffer f, int tag) {
            for (int p = 12; p < 12 + f.getShort(4)*16; p += 16) if (f.getInt(p)==tag) return p;
            throw new AssertionError();
        }
        static int sum(byte[] b, int p, int n) {
            int s = 0;
            for (int i=0; i<n; i++) s += (b[p+i]&255) << (24-(i%4)*8);
            return s;
        }
        public static void main(String[] args) throws Exception {
            for (String path : args) {
                byte[] original = Files.readAllBytes(Path.of(path));
                byte[] b = original.clone();
                ByteBuffer f = ByteBuffer.wrap(b);
                int head = table(f,0x68656164), hhea = table(f,0x68686561), os = table(f,0x4f532f32);
                int header = f.getInt(head+8);
                int em = f.getShort(header+18);
                check(FontLineMetrics.normalize(b));
                check(sum(b,0,b.length)==0xb1b0afba);
                for (int line : new int[]{f.getInt(hhea+8)+4,f.getInt(os+8)+68}) {
                    check(f.getShort(line)==Math.round(1900f*em/2048));
                    check(f.getShort(line+2)==-Math.round(500f*em/2048));
                    check(f.getShort(line+4)==0);
                }
                check(!FontLineMetrics.normalize(b));
                f.putInt(header+8,0);
                for (int entry : new int[]{head,hhea,os}) {
                    check(sum(b,f.getInt(entry+8),f.getInt(entry+12))==f.getInt(entry+4));
                }
                check(Arrays.equals(original,header+36,header+44,b,header+36,header+44));
                int win = f.getInt(os+8)+74;
                check(Arrays.equals(original,win,win+4,b,win,win+4));
                for (int broken : new int[]{0,header,0x7ffffffc,-4}) {
                    byte[] copy = original.clone();
                    ByteBuffer.wrap(copy).putInt(hhea+8, broken);
                    byte[] snapshot = copy.clone();
                    check(!FontLineMetrics.normalize(copy) && Arrays.equals(snapshot,copy));
                }
                for (int n : new int[]{0,1,11,12,120,header+10})
                    check(!FontLineMetrics.normalize(Arrays.copyOf(original,n)));
                byte[] signed = original.clone();
                ByteBuffer.wrap(signed).putInt(os,0x44534947);
                check(!FontLineMetrics.normalize(signed));
            }
        }
    }
    """, "app.heartgram.settings.MetricsProbe",
        [fonts / name for name in ("oswald_bold.ttf", "nunito_extrabold.ttf", "rregular.ttf", "num.otf")])


def test_delete_selections_are_scoped(tmp_path):
    run_java(tmp_path, [AYU / "AyuState.java", AYU / "AyuStateVariable.java"], {}, """
    import com.radolyn.ayugram.utils.AyuState;
    import java.util.*;
    class DeleteProbe {
        static void check(boolean b) { if (!b) throw new AssertionError(); }
        public static void main(String[] args) throws Exception {
            var a = AyuState.forAccount(0);
            var b = AyuState.forAccount(1);
            a.permitDeleteMessage(-7,42);
            a.permitDeleteMessage(-7,42);
            check(!b.isDeletePermitted(-7,42) && !a.isDeletePermitted(-8,42));
            a.messageDeleted(-7,42);
            check(!a.isDeletePermitted(-7,42));
            a.keepDeletedMessages(-7,new ArrayList<>(List.of(42,43)));
            check(!a.registerLocalDeletion(-7,42) && b.registerLocalDeletion(-7,42));
            a.releaseKeptMessages(-7);
            check(a.registerLocalDeletion(-7,43));
            a.setHideSelection(true,1);
            check(!b.getHideSelection() && a.getHideSelection() && !a.getHideSelection());
            Thread[] threads = new Thread[4];
            for (int i=0;i<4;i++) {
                int n=i;
                threads[i]=new Thread(()->{
                    for(int j=n;j<1000;j+=4) a.permitDeleteMessage(-42,j);
                });
                threads[i].start();
            }
            for (var t:threads) t.join();
            for(int j=0;j<1000;j++) check(a.isDeletePermitted(-42,j));
            AyuState.clearAccount(0);
            check(!AyuState.forAccount(0).isDeletePermitted(-7,43) && b.isDeletePermitted(-7,42));
        }
    }
    """, "DeleteProbe")


def test_bot_history_checks_both_sender_and_dialog_without_waiting_on_ui(tmp_path):
    source = (AYU.parent / "messages/AyuSavePreferences.java").read_text("utf-8")
    run_java(tmp_path, [], {"android.os.Looper": """
        public class Looper {
            public static Thread ui;
            public static Looper getMainLooper(){return new Looper();}
            public Thread getThread(){return ui;}
        }"""}, """
    import java.util.concurrent.*;
    class HistoryProbe {
        static class TLGen_User {boolean bot; TLGen_User(boolean b){bot=b;}}
        static class MessagesController {
            static MessagesController getInstance(int a){return new MessagesController();}
            TLGen_User getUser(long id){return id==91 ? null : new TLGen_User(id==42);}
        }
        static class MessagesStorage extends Thread {
            static int lookups;
            static MessagesStorage getInstance(int a){lookups++;return new MessagesStorage();}
            MessagesStorage getStorageQueue(){return this;}
            boolean postRunnable(Runnable r){r.run();return true;}
            TLGen_User getUser(long id){return new TLGen_User(false);}
        }
        static class DialogObject {static boolean isUserDialog(long id){return id>0;}}
        static class NaConfig {
            static final NaConfig INSTANCE = new NaConfig();
            record Flag(boolean Bool){}
            boolean bots, chats;
            Flag getEnableSaveDeletedMessages(){return new Flag(true);}
            Flag getSaveDeletedMessageForBotUser(){return new Flag(bots);}
            Flag getSaveDeletedMessageForBot(){return new Flag(chats);}
        }
        static boolean saveDeletedForDialogKind(int a,long d){return true;}
        static boolean saveInDialogFolder(int a,long d){return true;}
        static boolean isSaveDeletedSkipped(long d,long u){return false;}
        RULE
        LOOKUP
        static void check(boolean ok){if(!ok)throw new AssertionError();}
        public static void main(String[] args) {
            android.os.Looper.ui=Thread.currentThread();
            check(!saveDeletedMessageFor(0,42,7));
            check(saveDeletedMessageFor(0,-42,0));
            check(saveDeletedMessageFor(0,-42,7));
            check(!saveDeletedMessageFor(0,-42,42));
            check(!saveDeletedMessageFor(0,-42,91) && MessagesStorage.lookups==0);
            android.os.Looper.ui=null;
            check(saveDeletedMessageFor(0,-42,91) && MessagesStorage.lookups==1);
            NaConfig.INSTANCE.bots=true;
            check(saveDeletedMessageFor(0,-42,42));
            check(!saveDeletedMessageFor(0,42,42));
            NaConfig.INSTANCE.chats=true;
            check(saveDeletedMessageFor(0,42,42));
        }
    }
    """.replace("RULE", method(source, "public static boolean saveDeletedMessageFor(int accountId, long dialogId, long userId)"))
        .replace("LOOKUP", method(source, "private static boolean knownNonBot(")), "HistoryProbe")


def test_forward_without_comment_and_split_comment(tmp_path):
    editor = (UI / "Components/ChatActivityEnterView.java").read_text("utf-8")
    chat = (UI / "ChatActivity.java").read_text("utf-8")
    process = method(editor, "public boolean processSendingText(")
    assert "forceShowSendButton && (replyingQuote == null || !replyingQuote.outdated)" in editor
    assert process.index("internalParams == null") < process.index("internalParams.withMarkdown")
    assert process.index("replyingQuote.outdated") < process.index("delegate.beforeMessageSend") < process.index("do {")
    before = process[process.index("if (delegate != null && delegate.hasForwardingMessages()"):process.index("if (text.length() != 0)")]
    after = chat[chat.index("if (!cancel) {\n                beforeMessageSend"):chat.index("if (forwardingPreviewView == null)", chat.index("if (!cancel) {\n                beforeMessageSend"))]
    run_java(tmp_path, [], {}, """
    import java.util.*;
    class ForwardProbe {
        static class NekoConfig {
            static NekoConfig sendCommentAfterForward = new NekoConfig();
            boolean value;
            boolean Bool(){return value;}
        }
        static class MessageObject {}
        static class Params {
            boolean hideForwardSendersName=true, hideCaption=true;
            Params forwardMessages=this;
            void getSelectedMessages(ArrayList<MessageObject> list){list.add(new MessageObject());}
        }
        Params messagePreviewParams;
        ForwardProbe delegate=this;
        boolean forbidForwardingWithDismiss, forceShowSendButton=true;
        boolean hasForwardingMessages(){return messagePreviewParams!=null;}
        int scheduledMessagesCount = -1;
        String log="";
        void beforeMessageSend(CharSequence s,boolean n,int d,long p){beforeMessageSend(n,d,true,p);}
        void forwardMessages(ArrayList<MessageObject> l,boolean hideName,boolean hideCaption,boolean n,int d,long p){
            if(l.size()!=1 || !hideName || !hideCaption || n || p!=5)throw new AssertionError();
            log+="F";
        }
        HOOK
        void send(String text,boolean cancel){
            boolean notify=false;
            int scheduleDate=0;
            long payStars=5;
            if (!cancel) {
                BEFORE
                for(int i=0;i<text.length();i++) log+="T";
            }
            AFTER
        }
        public static void main(String[] args){
            for(boolean first:new boolean[]{false,true}){
                NekoConfig.sendCommentAfterForward.value=first;
                for(String text:new String[]{"","ab"}){
                    for(boolean cancel:new boolean[]{true,false}){
                        var t=new ForwardProbe();
                        t.messagePreviewParams=new Params();
                        t.send(text,cancel);
                        String parts=text.isEmpty()?"":"TT";
                        if(!t.log.equals(cancel?"":first?"F"+parts:parts+"F")) throw new AssertionError(t.log);
                    }
                }
            }
        }
    }
    """.replace("HOOK",method(chat,"public void beforeMessageSend(boolean notify,"))
        .replace("BEFORE",before).replace("AFTER",after), "ForwardProbe")


def test_caption_control_and_preview_lifecycle(tmp_path):
    sheet = (UI / "Components/ChatAttachAlert.java").read_text("utf-8")
    preview = (UI / "MessageSendPreview.java").read_text("utf-8")
    editor = (UI / "Components/ChatActivityEnterView.java").read_text("utf-8")
    assert preview.index("setSourceHidden(true);") < preview.index("prepareBlur(null);")
    assert "setSourceHidden(false)" in method(preview, "public void dismissInstant()")
    assert "setSourceHidden(false)" in method(preview, "public void onDetachedFromWindow()")
    assert "if (draftPreview != null) return true;" in editor
    assert "if (!hidden && draftPreview != this)" in editor
    run_java(tmp_path, [], {}, """
    class LayoutProbe {
        static int dp(int d){return d*3;}
        static class ViewGroup {static class MarginLayoutParams{int width=120,rightMargin=36;}}
        static class View {
            int updates; ViewGroup.MarginLayoutParams lp=new ViewGroup.MarginLayoutParams();
            ViewGroup.MarginLayoutParams getLayoutParams(){return lp;}
            View getEditText(){return this;}
            void setLayoutParams(ViewGroup.MarginLayoutParams p){updates++;}
        }
        static class FragmentFloatingButton {static void setAnimatedVisibility(View v,float f){}}
        static class FBool {static float not(float f){return 1-f;}}
        static class Factor {float value; float getFloatValue(){return value;}}
        Factor animatorCaptionNotEmpty=new Factor(), animatorToggleCaptionSupported=new Factor(),
            animatorEphemeralMessageVisibility=new Factor();
        View moveCaptionButton=new View(), commentTextView=new View();
        boolean restrictEphemeralMessageTypes;
        boolean sourceHidden;
        Object editText=new Object();
        LayoutProbe textSource;
        int hide,show;
        void onEditorHidden(boolean h){if(h) hide++;else show++;}
        void setTextHidden(boolean h){onEditorHidden(h);}
        VISIBILITY
        SOURCE
        public static void main(String[] args){
            var t=new LayoutProbe();
            t.animatorToggleCaptionSupported.value=1;
            for(float f:new float[]{0f,.3f,1f,.2f,0f}){
                t.animatorCaptionNotEmpty.value=f;
                t.checkUi_moveCaptionButtonVisibility();
                if(t.commentTextView.lp.rightMargin!=(f>0?144:36)) throw new AssertionError();
            }
            if(t.commentTextView.updates!=2) throw new AssertionError();
            for(boolean h:new boolean[]{true,true,false,false}) t.setSourceHidden(h);
            if(t.hide!=1||t.show!=1) throw new AssertionError();
        }
    }
    """.replace("VISIBILITY",method(sheet,"public void checkUi_moveCaptionButtonVisibility()"))
        .replace("SOURCE",method(preview,"private void setSourceHidden(")), "LayoutProbe")


def test_bot_channels_skip_user_only_boosts(tmp_path):
    chat = (UI / "ChatActivity.java").read_text("utf-8")
    gate = chat[:chat.index("getBoostsController().getBoostsStats(dialog_id")].rsplit("if (", 1)[1].split(") {", 1)[0]
    controller = (JAVA / "org/telegram/messenger/ChannelBoostsController.java").read_text("utf-8")
    assert "BoostRepository.getMyBoosts(currentAccount," in controller
    repo = (UI / "Components/Premium/boosts/BoostRepository.java").read_text("utf-8")
    assert "selectedAccount" not in method(repo, "public static void getMyBoosts(int account,")
    run_java(tmp_path, [], {}, """
    class BoostProbe {
        static boolean bot;
        static boolean currentChat;
        static BoostProbe getUserConfig(){return new BoostProbe();}
        boolean isBotAccount(){return bot;}
        static class ChatObject {static boolean isBoostSupported(boolean c){return c;}}
        static boolean query(){return GATE;}
        public static void main(String[] args) {
            currentChat=true;
            if(!query())throw new AssertionError();
            bot=true;
            if(query())throw new AssertionError();
            bot=false;
            currentChat=false;
            if(query())throw new AssertionError();
        }
    }
    """.replace("GATE",gate),"BoostProbe")


def test_poll_and_reaction_acknowledgements(tmp_path):
    helper = (UI.parent / "messenger/SendMessagesHelper.java").read_text("utf-8")
    chat = (UI / "ChatActivity.java").read_text("utf-8")
    assert "cancelVote(pollId, requestId)" in chat
    methods = helper[helper.index("    private PendingVote pendingVote("):helper.index("    private final HashMap<Integer, Boolean> waitingForTodoUpdate")]
    reaction = method(helper, "public void sendReaction(")
    reaction = reaction[reaction.index("final long owner ="):]
    run_java(tmp_path, [], {}, """
    import java.util.*;
    import java.util.function.*;
    class PollProbe {
        static class SystemClock {static long now; static long elapsedRealtime(){return now;}}
        static class AndroidUtilities {static void runOnUIThread(Runnable r){r.run();}}
        static class TLGen_InputPeer {}
        static class TLGen_Updates {}
        static class TLRPC {static class PollAnswer{byte[] option;}}
        static class TLMethod_messages_sendVote {
            int msg_id;
            TLGen_InputPeer peer;
            List<byte[]> options=new ArrayList<>();
        }
        static class MessageObject {
            long getPollId(){return 15;}
            long getDialogId(){return -9;}
            int getId(){return 7;}
        }
        static class NekoConfig {
            static NekoConfig markReadAfterSend=new NekoConfig(true), sendReadMessagePackets=new NekoConfig(false);
            boolean value;
            NekoConfig(boolean value){this.value=value;}
            boolean Bool(){return value;}
        }
        static class AyuGhostPreferences {static boolean getGhostModeReadExclusion(long id){return false;}}
        static class AyuGhostUtils {
            static int reads;
            static long getDialogId(TLGen_InputPeer p){return -9;}
            static void markReadOnServer(int a,int id,TLGen_InputPeer p,boolean b){
                if(a!=4 || id!=7)throw new AssertionError();
                reads++;
            }
        }
        int currentAccount=4;
        long ownerId=10;
        int cancelled,finished;
        List<BiConsumer<Object,Object>> calls=new ArrayList<>();
        PollProbe getConnectionsManager(){return this;}
        PollProbe getMessagesController(){return this;}
        PollProbe getUserConfig(){return this;}
        long getClientUserId(){return ownerId;}
        TLGen_InputPeer getInputPeer(long id){return new TLGen_InputPeer();}
        void cancelRequest(int id,boolean notify){cancelled=id;}
        int sendRequest(Object req,BiConsumer<Object,Object> callback){calls.add(callback);return calls.size();}
        void processUpdates(TLGen_Updates u,boolean b){}
        Map<Long,Long> voteSendTime=new HashMap<>();
        Map<Long,PendingVote> waitingForVote=new HashMap<>();
        PENDING_CLASS
        POLL_METHODS
        void react() {
            Runnable callback=null;
            TLMethod_messages_sendVote req=new TLMethod_messages_sendVote();
            req.peer=new TLGen_InputPeer(); req.msg_id=7;
            REACTION_BODY
        static void check(boolean ok){if(!ok)throw new AssertionError();}
        void run() {
            MessageObject m=new MessageObject();
            Runnable finish=()->finished++;
            var answer=new TLRPC.PollAnswer();
            var choices=new ArrayList<>(List.of(answer));
            answer.option=new byte[0];
            check(sendVote(m,choices,finish)==0 && calls.isEmpty());
            answer.option=new byte[]{4};
            check(sendVote(m,choices,finish)==1 && isSendingVote(m)[0]==4);
            check(sendVote(m,choices,finish)==0 && calls.size()==1 && AyuGhostUtils.reads==0);
            calls.get(0).accept(null,"error");
            check(isSendingVote(m)==null && finished==1 && AyuGhostUtils.reads==0);
            check(sendVote(m,null,finish)==2 && isSendingVote(m).length==0);
            cancelVote(15,2);
            check(cancelled==2 && isSendingVote(m)==null);
            check(sendVote(m,choices,finish)==3);
            calls.get(1).accept(new TLGen_Updates(),null);
            check(isSendingVote(m)!=null && finished==1 && AyuGhostUtils.reads==0);
            calls.get(2).accept(new TLGen_Updates(),null);
            check(finished==2 && AyuGhostUtils.reads==1 && isSendingVote(m)==null);
            check(sendVote(m,choices,finish)==4);
            SystemClock.now+=120001;
            check(isSendingVote(m)==null && cancelled==4 && calls.size()==4);
            react();
            calls.get(4).accept(null,"error");
            react();
            check(AyuGhostUtils.reads==1);
            calls.get(5).accept(new TLGen_Updates(),null);
            check(AyuGhostUtils.reads==2);
            react();
            ownerId++;
            calls.get(6).accept(new TLGen_Updates(),null);
            check(AyuGhostUtils.reads==2);
            react();
            NekoConfig.markReadAfterSend.value=false;
            calls.get(7).accept(new TLGen_Updates(),null);
            check(AyuGhostUtils.reads==2);
        }
        public static void main(String[] args){new PollProbe().run();}
    }
    """.replace("PENDING_CLASS", method(helper, "private static final class PendingVote {"))
        .replace("POLL_METHODS", methods).replace("REACTION_BODY", reaction), "PollProbe")


def test_read_requests_cannot_consume_each_others_permission(tmp_path):
    ghost = (AYU / "AyuGhostUtils.java").read_text("utf-8")
    network = (JAVA / "org/telegram/tgnet/ConnectionsManager.java").read_text("utf-8")
    assert "afterSend != null && finalError == null && finalResponse != null" in network
    assert "getAllowReadPacket" not in ghost
    prepare = method(ghost, "public static Runnable prepareAfterSend(")
    assert "selectedAccount" not in prepare
    one_shot = ghost[ghost.index("private static final Set<TLObject> bypassed"):ghost.index("public static Long getDialogId")]
    intercept = method(ghost, "public static InterceptResult interceptRequest(")
    consume = intercept[intercept.index("if (bypassed.remove"):intercept.index("Long dialogId =")]
    run_java(tmp_path, [], {"org.telegram.messenger.AndroidUtilities":
        "public class AndroidUtilities {public static void runOnUIThread(Runnable r){r.run();}}"}, """
    import java.util.*;
    import java.util.function.IntConsumer;
    class GhostProbe {
        static class TLObject { TLGen_InputPeer peer = new TLGen_InputPeer(); }
        static class TLGen_InputPeer {}
        static class InterceptResult { static boolean Proceed(Object cb){return true;} }
        ONE_SHOT
        boolean allowed(TLObject object) {
            Object onCompleteOrig=null;
            CONSUME
            return false;
        }
        static class NekoConfig {
            static NekoConfig markReadAfterSend=new NekoConfig(true), sendReadMessagePackets=new NekoConfig(false),
                sendOfflinePacketAfterOnline=new NekoConfig(false);
            boolean value;
            NekoConfig(boolean value){this.value=value;}
            boolean Bool(){return value;}
        }
        static class UserConfig {
            static int selectedAccount=9;
            static long owner=100;
            static UserConfig getInstance(int a){if(a!=3)throw new AssertionError();return new UserConfig();}
            long getClientUserId(){return owner;}
        }
        static class MessagesStorage {
            static IntConsumer callback;
            static MessagesStorage getInstance(int a){if(a!=3)throw new AssertionError();return new MessagesStorage();}
            void getDialogMaxMessageId(long did, IntConsumer cb){callback=cb;}
        }
        static class AyuGhostPreferences {
            static boolean getGhostModeReadExclusion(long id){return false;}
            static boolean getGhostModeTypingExclusion(long id){return false;}
        }
        static boolean isOnlineRequest(TLObject r){return true;}
        static boolean isMessageSendRequest(TLObject r){return true;}
        static TLGen_InputPeer extractPeerFromSendObject(TLObject r){return r.peer;}
        static Long getDialogId(TLGen_InputPeer p){return 12L;}
        static int reads;
        static void scheduleOffline(int a,long o){throw new AssertionError();}
        static void markReadOnServer(int a,int mid,TLGen_InputPeer p,boolean internal){
            if(a!=3 || mid!=7 || !internal)throw new AssertionError();
            reads++;
        }
        PREPARE
        public static void main(String[] args) {
            var probe=new GhostProbe();
            var explicit=bypass(new TLObject());
            if(probe.allowed(new TLObject()) || !probe.allowed(explicit) || probe.allowed(explicit))throw new AssertionError();
            var sent=prepareAfterSend(3,new TLObject());
            MessagesStorage.callback.accept(7);
            if(reads!=0)throw new AssertionError();
            sent.run();
            if(reads!=1)throw new AssertionError();
            prepareAfterSend(3,new TLObject()).run();
            MessagesStorage.callback.accept(7);
            if(reads!=2)throw new AssertionError();
            var stale=prepareAfterSend(3,new TLObject());
            MessagesStorage.callback.accept(7);
            UserConfig.owner++;
            stale.run();
            if(reads!=2)throw new AssertionError();
        }
    }
    """.replace("ONE_SHOT",one_shot).replace("CONSUME",consume)
        .replace("PREPARE",prepare), "GhostProbe")


def test_menu_lift_and_voice_navigation(tmp_path):
    chat = (UI / "ChatActivity.java").read_text(encoding="utf-8")
    voice = (JAVA / "app/heartgram/player/VoiceBookmarkEditor.java").read_text(encoding="utf-8")
    run_java(tmp_path, [], {}, """
    import java.util.*;
    class NavigationProbe {
        record Mark(String id, long timeMs) {}
        List<Mark> marks = new ArrayList<>();
        Mark selected;
        int cursorMs;
        LIFT
        STEP
        static void check(boolean ok) { if (!ok) throw new AssertionError(); }
        public static void main(String[] args) {
            check(messageLiftScroll(100, 200, 80) == 0);
            check(messageLiftScroll(450, 320, 3) == 0);
            check(messageLiftScroll(450, 320, 219) == 59);
            check(messageLiftScroll(450, 320, 440) == 130);
            var n = new NavigationProbe();
            check(n.adjacentIndex(1) == -1);
            n.marks.addAll(List.of(new Mark("a", 100), new Mark("b", 100), new Mark("c", 300)));
            n.cursorMs = 180;
            check(n.adjacentIndex(1) == 2 && n.adjacentIndex(-1) == 1);
            n.selected = n.marks.get(0);
            check(n.adjacentIndex(1) == 1 && n.adjacentIndex(-1) == 2);
            n.selected = n.marks.get(2);
            check(n.adjacentIndex(1) == 0);
        }
    }
    """.replace("LIFT", method(chat, "    private static int messageLiftScroll("))
       .replace("STEP", method(voice, "    private int adjacentIndex(")), "NavigationProbe")


def test_optional_broken_font_does_not_remove_primary_styles(tmp_path):
    src = (JAVA / "app/heartgram/settings/FontLibrary.java").read_text(encoding="utf-8")
    run_java(tmp_path, [JAVA / "app/heartgram/settings/FontFallbacks.java"], {"org.telegram.messenger.FileLog":
        "public class FileLog {public static void e(Throwable error) {}}"}, """
    import java.io.*;
    import java.util.*;
    class FontStackProbe {
        static class Build { static class VERSION {static int SDK_INT = 35;} }
        static class FileStub {
            boolean exists(){return true;}
            boolean isFile(){return true;}
        }
        static FileStub file(int id, int style){return new FileStub();}
        static FileStub uiFile(FileStub file){return file;}
        static String family(int id) throws IOException {
            if(id == 3) throw new IOException("broken secondary file");
            if(id == 4) throw new IllegalArgumentException("bad font style");
            return "family" + id;
        }
        record Typeface(String styles) {
            static class CustomFallbackBuilder {
                String styles;
                CustomFallbackBuilder(String family){styles=family;}
                void addCustomFallback(String extra){styles+="+"+extra;}
                Typeface build(){return new Typeface(styles);}
            }
            static Typeface createFromFile(FileStub file){return new Typeface("regular");}
            static Typeface create(Typeface face,int weight,boolean italic){
                return new Typeface(face.styles()+"@"+weight+(italic?"i":""));
            }
        }
        static class HeartGramPrefs {
            static HeartGramPrefs prefs(){return new HeartGramPrefs();}
            int getInt(String key,int fallback){return "font_weight".equals(key) ? 700 : fallback;}
        }
        static Typeface legacyFace(Typeface face,int weight,boolean italic){return face;}
        PREVIEW
        STYLED
        public static void main(String[] args) {
            Typeface stack=preview(1,List.of(2));
            if(!styled(stack,400,false).styles().equals("family1+family2@700")
                || !styled(stack,700,true).styles().equals("family1+family2@900i")
                || styled(null,400,false)!=null)throw new AssertionError("preview weight");
            for(int extra : new int[]{0, 1, 3, 4})
                if(!preview(1,List.of(extra)).styles().equals("family1"))throw new AssertionError(extra);
            if(!preview(1,List.of(2)).styles().equals("family1+family2"))throw new AssertionError();
            var order = FontFallbacks.read(1,"2,0,3,4,2,bad,2147483648,1,7,-9,6",0);
            if (!FontFallbacks.encode(order).equals("2,3,4,7,6")) throw new AssertionError(order);
            if (!preview(1,order).styles().equals("family1+family2+family7+family6")) throw new AssertionError();
            Collections.swap(order,0,4);
            if (!preview(1,order).styles().equals("family1+family6+family7+family2")) throw new AssertionError();
            if (!FontFallbacks.read(1,null,9).equals(List.of(9)) || !FontFallbacks.read(1,"",9).isEmpty()
                    || !FontFallbacks.read(9,null,9).isEmpty()) throw new AssertionError("migration");
            StringBuilder many = new StringBuilder();
            for (int i=1;i<=100;i++) many.append(i).append(',');
            if (FontFallbacks.read(101,many.toString(),0).size()!=63) throw new AssertionError("limit");
            Build.VERSION.SDK_INT=28;
            if(!preview(1,order).styles().equals("regular"))throw new AssertionError();
        }
    }
""".replace("PREVIEW", method(src, "    static Typeface preview("))
       .replace("STYLED", method(src, "    static Typeface styled(")), "app.heartgram.settings.FontStackProbe")


def test_saved_attachment_and_other_side_composers(tmp_path):
    chat = (UI / "ChatActivity.java").read_text(encoding="utf-8")
    enter = (UI / "Components/ChatActivityEnterView.java").read_text(encoding="utf-8")
    run_java(tmp_path, [], {"app.exteraless.chats.ChatsConfig": """
        public class ChatsConfig {
            public static ChatsConfig keepAttachButton = new ChatsConfig();
            public boolean value;
            public boolean Bool(){return value;}
        }
    """}, """
    import app.exteraless.chats.ChatsConfig;
    class AttachProbe {
        static class UserConfig {
            static UserConfig getInstance(int n){return new UserConfig();}
            long getClientUserId(){return 18;}
        }
        static class NekoConfig { static ChatsConfig useChatAttachMediaMenu = new ChatsConfig(); }
        static class ChatActivitySideControlsButtonsLayout {
            static final int BUTTON_ATTACH=0;
            boolean showing;
            void showButton(int which,boolean show,boolean animated){showing=show;}
        }
        static final int MODE_SAVED=5, MODE_SCHEDULED=6;
        int threadMessageId, currentAccount, chatMode, recordInterfaceState;
        long dialog_id=18;
        UserConfig getUserConfig(){return UserConfig.getInstance(currentAccount);}
        boolean isReport(){return false;}
        boolean isTopicsSidebarEnabled(){return false;}
        float dictationButtonsHidden;
        boolean isStories, recordingAudioVideo, near, isComments, voice;
        Object topicsPanelItem, audioToSend, videoToSendMessageObject, editingMessageObject;
        boolean voiceLiveClipActive(){return voice;}
        boolean isCaptionNearAttach(){return near;}
        boolean attachHiddenBySend(boolean above){return above;}
        Object attachButton = new Object();
        boolean isInInput;
        void checkAttachButton(boolean menu,int duration) {isInInput=menu;}
        ChatActivitySideControlsButtonsLayout sideButtons = new ChatActivitySideControlsButtonsLayout();
        IN_SAVED
        SAVED
        SIDEBAR
        SIDE
        UPDATE
        void expect(boolean sending,boolean inline,boolean above) {
            for (boolean animated : new boolean[]{true,false})
                if (updateSideAttachment(sending,animated)!=inline || sideButtons.showing!=above)
                    throw new AssertionError("inline="+inline+" above="+above);
        }
        void run() {
            if (!isAttachInSideButtons()) throw new AssertionError("empty saved list");
            expect(true,true,false);
            near=true;
            expect(true,false,true);
            near=false;
            expect(true,true,false);
            expect(false,false,false);
            chatMode=MODE_SAVED;
            threadMessageId=33;
            if (!isAttachInSideButtons()) throw new AssertionError("saved thread");
            for (int i=0;i<7;i++) {
                recordInterfaceState=i==0 ? 1 : 0;
                audioToSend=i==1 ? this : null;
                videoToSendMessageObject=i==2 ? this : null;
                editingMessageObject=i==3 ? this : null;
                voice=i==4;
                recordingAudioVideo=i==5;
                dictationButtonsHidden=i==6 ? 1f : 0f;
                expect(true,false,false);
            }
            dictationButtonsHidden=0;
            NekoConfig.useChatAttachMediaMenu.value=true;
            expect(true,false,false);
            if(isInInput) throw new AssertionError("short saved draft needs clip");
            near=true;
            expect(true,false,true);
            if(!isInInput) throw new AssertionError("long saved draft needs menu");
            near=false;
            expect(true,false,false);
            if(isInInput) throw new AssertionError("clip after deleting");
            near=true;
            ChatsConfig.keepAttachButton.value=true;
            expect(true,false,false);
            NekoConfig.useChatAttachMediaMenu.value=false;
            chatMode=0;
            dialog_id=19;
            if (isAttachInSideButtons()) throw new AssertionError("ordinary chat");
            isComments=true;
            near=true;
            if (!isAttachInSideButtons()) throw new AssertionError("comments");
            expect(true,false,true);
            near=false;
            expect(true,true,false);
            sideButtons=null;
            if(updateSideAttachment(true,false))throw new AssertionError();
        }
        public static void main(String[] args) { new AttachProbe().run(); }
    }
    """.replace("        IN_SAVED\n", method(enter,"    private boolean isSavedSideAttachment(") + "\n")
       .replace("        SAVED\n", method(chat,"    private boolean isSavedMessagesSidebar(") + "\n")
       .replace("        SIDEBAR\n", method(chat,"    private boolean isSidebarAttach(") + "\n")
       .replace("        SIDE\n", method(chat,"    private boolean isAttachInSideButtons(") + "\n")
       .replace("        UPDATE\n", method(enter,"    private boolean updateSideAttachment(") + "\n"), "AttachProbe")


def test_seasonal_choice_keeps_same_measured_slots(tmp_path):
    source = (JAVA / "app/exteraless/appearance/SeasonalEffectSheet.java").read_text(encoding="utf-8")
    run_java(tmp_path, [], {}, """
    class SeasonProbe {
        enum SeasonalEffect {
            OFF, AUTO, HOLIDAYS, RAIN, GLASS, SNOW, LEAVES, FIREFLIES, SAKURA, FIREWORKS;
            static SeasonalEffect choice(boolean header,int i){return values()[i];}
            SeasonalEffect resolve(){return this==AUTO ? SNOW : this;}
            SeasonalEffect backgroundEffect(){return OFF;}
            String label(){return name();}
        }
        static final int VISIBLE=0, INVISIBLE=4, GONE=8;
        static class TextView {
            int state;
            int getVisibility(){return state;}
            void setVisibility(int state){this.state=state;}
            void setText(String s){}
            void setSelected(boolean b){}
        }
        boolean header;
        int selected;
        SeasonalEffect current;
        TextView[] buttons = {};
        TextView reset=new TextView(), angle=new TextView(), amount=new TextView(), spread=new TextView(),
            spreadHint=new TextView(), holidayHint=new TextView(), disabledHint=new TextView(),
            hint=new TextView(), season=new TextView();
        String tr(String a,String b){return a;}
        void styleButton(TextView button,boolean active){}
        void bindMotion(){}
        SELECT
        void run() {
            for(boolean zone : new boolean[]{false,true}) {
                header=zone;
                for (SeasonalEffect choice : SeasonalEffect.values()) {
                    select(choice.ordinal());
                    for (TextView slot : new TextView[]{angle,amount,spread,spreadHint,reset,holidayHint,disabledHint})
                        if (slot.state==GONE) throw new AssertionError("sheet resized for "+choice);
                    boolean enabled = choice!=SeasonalEffect.OFF && choice!=SeasonalEffect.HOLIDAYS;
                    if ((angle.state==VISIBLE)!=enabled || angle.state!=amount.state || amount.state!=reset.state
                            || (spread.state==VISIBLE)!=(choice==SeasonalEffect.RAIN || choice==SeasonalEffect.GLASS) || spread.state!=spreadHint.state
                            || (holidayHint.state==VISIBLE)!=(choice==SeasonalEffect.HOLIDAYS)
                            || (disabledHint.state==VISIBLE)!=(choice==SeasonalEffect.OFF)
                            || (season.state==VISIBLE)!=(choice==SeasonalEffect.AUTO)) throw new AssertionError(choice);
                }
            }
        }
        public static void main(String[] args){new SeasonProbe().run();}
    }
    """.replace("SELECT",method(source,"    private void select(")), "SeasonProbe")


def test_fallbacks_belong_to_primary_and_survive_switching(tmp_path):
    settings = JAVA / "app/heartgram/settings"
    lib = (settings / "FontLibrary.java").read_text(encoding="utf-8")
    run_java(tmp_path, [settings / "FontFallbacks.java"], {"android.content.SharedPreferences": """
        public interface SharedPreferences {
            interface Editor {
                Editor putString(String key,String value);
                Editor remove(String key);
            }
        }
    """}, """
    import java.util.*;
    class FontPrefsProbe implements android.content.SharedPreferences.Editor {
        static class Build { static class VERSION {static int SDK_INT=29;} }
        static class HeartGramPrefs {
            static final FontPrefsProbe state=new FontPrefsProbe();
            static FontPrefsProbe prefs(){return state;}
        }
        static int selected=1;
        static int choice(){return selected;}
        final Map<String,Object> entries=new HashMap<>();
        Map<String,Object> getAll(){return new HashMap<>(entries);}
        public FontPrefsProbe putString(String k,String v){entries.put(k,v);return this;}
        public FontPrefsProbe remove(String k){entries.remove(k);return this;}
        int getInt(String k,int d){return (Integer) entries.getOrDefault(k,d);}
        String getString(String k,String d){return (String) entries.getOrDefault(k,d);}
        METHODS
        public static void main(String[] args) {
            var p=HeartGramPrefs.prefs();
            p.entries.put("font_fallback", 3);
            if(!fallbacks(1).equals(List.of(3)) || !fallbacks(2).isEmpty())throw new AssertionError();
            rememberFallbacks(p,1,fallbacks(1));
            selected=2;
            if(!fallbacks(2).isEmpty())throw new AssertionError();
            rememberFallbacks(p,2,List.of(4,3,5));
            selected=1;
            if(!fallbacks(1).equals(List.of(3)))throw new AssertionError();
            forgetFamily(p,3);
            if(!fallbacks(1).isEmpty() || !fallbacks(2).equals(List.of(4,5)))throw new AssertionError();
            forgetFamily(p,2);
            if(!fallbacks(2).isEmpty())throw new AssertionError();
        }
    }
    """.replace("METHODS","\n".join(method(lib,"    static "+signature) for signature in (
        "ArrayList<Integer> fallbacks(", "void rememberFallbacks(", "void forgetFamily("))),
        "app.heartgram.settings.FontPrefsProbe")


def test_inline_settings_coalesce_and_ignore_unchanged_rates(tmp_path):
    src = (JAVA / "app/exteraless/settings/InlineResultsActivity.java").read_text(encoding="utf-8")
    run_java(tmp_path, [], {}, """
    import java.util.function.Consumer;
    class RatesProbe {
        boolean ratesPending, examplesDirty;
        long shownRatesAt = 42;
        int updates;
        RatesProbe listView=this, adapter=this;
        void update(boolean animated){updates++;}
        Object getParentActivity(){return this;}
        static class Flag {boolean Bool(){return true;} boolean checked(){return false;}}
        static class ChatsConfig {static Flag inlineMathCurrency=new Flag(),inlineMathResult=new Flag();}
        static class HeartGramOption {static Flag INLINE_HIGHLIGHTS=new Flag();}
        static class InlineResults {static int CURRENCIES=1;static int highlightTypes(){return 1;}}
        static class ExchangeRates {
            static int calls;
            static long timestamp=42;
            static Consumer<Object> reply;
            static long updatedAt(){return timestamp;}
            static void fetch(Consumer<Object> callback){calls++;reply=callback;}
        }
        FETCH
        REPLY
        public static void main(String[] args) {
            var screen=new RatesProbe();
            screen.refreshRates();
            screen.refreshRates();
            if(ExchangeRates.calls!=1)throw new AssertionError();
            ExchangeRates.reply.accept(null);
            if(screen.updates!=0 || screen.examplesDirty || screen.ratesPending)throw new AssertionError();
            screen.refreshRates();
            ExchangeRates.timestamp++;
            ExchangeRates.reply.accept(null);
            if(screen.updates!=1 || !screen.examplesDirty || ExchangeRates.calls!=2)throw new AssertionError();
            screen.listView=null;
            screen.onRatesUpdated();
            if(screen.updates!=1)throw new AssertionError();
        }
    }
    """.replace("FETCH", method(src, "    private void refreshRates()"))
       .replace("REPLY", method(src, "    private void onRatesUpdated()")), "RatesProbe")
