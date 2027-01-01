"""JVM probes for the actual client methods, without an Android build."""
from test_hg4_websupport import JAVA, run_java

AYU = JAVA / "com/radolyn/ayugram/utils"
UI = JAVA / "org/telegram/ui"


def method(code, signature):
    start = code.index(signature)
    end = code.index("\n    }", start)
    return code[start:end + 6]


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
    run_java(tmp_path, [], {"org.telegram.messenger.FileLog":
        "public class FileLog {public static void e(Throwable error) {}}"}, """
    import java.io.*;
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
        }
        PREVIEW
        public static void main(String[] args) {
            for(int extra : new int[]{0, 1, 3, 4})
                if(!preview(1,extra).styles().equals("family1"))throw new AssertionError(extra);
            if(!preview(1,2).styles().equals("family1+family2"))throw new AssertionError();
            Build.VERSION.SDK_INT=28;
            if(!preview(1,2).styles().equals("regular"))throw new AssertionError();
        }
    }
    """.replace("PREVIEW", method(src, "    static Typeface preview(")), "FontStackProbe")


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
