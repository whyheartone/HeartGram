"""Run production bounded diff and quote eligibility against ordinary/forbidden sources."""
from pathlib import Path
import subprocess
import shutil
import pytest

JAVA = Path("TMessagesProj/src/main/java")
HELPERS = JAVA / "app/heartgram/chat"
CHAT = JAVA / "org/telegram/ui/ChatActivity.java"


def run(tmp, name, source, extras):
    if not shutil.which("javac") or not shutil.which("java"):
        pytest.skip("JDK unavailable")
    entry = tmp / f"{name}.java"
    entry.write_text(source)
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", tmp, *extras, entry], check=True, timeout=30)
    subprocess.run(["java", "-Xmx48m", "-cp", tmp, name], check=True, timeout=20)


def test_change_sets_are_lossless_and_bounded(tmp_path):
    run(tmp_path, "DiffTest", r"""
import app.heartgram.chat.RevisionDiff;
import java.util.Random;
public class DiffTest {
    static void yes(boolean value) { if (!value) throw new AssertionError(); }
    static void check(String a, String b) {
        StringBuilder old = new StringBuilder(), next = new StringBuilder();
        int last = -3;
        for (var part : RevisionDiff.compare(a,b)) {
            yes(!part.text.isEmpty() && part.kind != last);
            last = part.kind;
            if (part.kind != RevisionDiff.ADD) old.append(part.text);
            if (part.kind != RevisionDiff.REMOVE) next.append(part.text);
        }
        yes((a == null ? "" : a).contentEquals(old));
        yes((b == null ? "" : b).contentEquals(next));
    }
    public static void main(String[] args) {
        check(null, null); check(null, "привет"); check("Ночь", "");
        check("Привет, 👨‍👩‍👧‍👦!\nПоехали?", "Привет, 👩‍💻!\nПоедем?");
        var changes=RevisionDiff.compare("жду в семь", "жду в восемь");
        yes(changes.size()==3 && changes.get(0).kind==0 && changes.get(0).text.equals("жду в "));
        yes(changes.get(1).kind==-1 && changes.get(1).text.equals("семь"));
        yes(changes.get(2).kind==1 && changes.get(2).text.equals("восемь"));
        String huge = "изменение ".repeat(10000);
        check(huge, huge+"!");
        yes(RevisionDiff.compare(huge,huge+"!").size()==2);
        String[] parts={"", "  ", "\n", "абв", "ёж", "𐐷", "໑", "🐱", "é", ",", "Я", "Ц2"};
        Random gen=new Random(731);
        for(int i=0;i<500;i++){
            String a="",b="";
            for(int j=0;j<20;j++){a+=parts[gen.nextInt(parts.length)]; b+=parts[gen.nextInt(parts.length)];}
            check(a,b);
        }
    }
}
""", [HELPERS / "RevisionDiff.java"])


def test_quote_eligibility_and_real_reply_entry_points(tmp_path):
    # Compile the actual policy class, replacing only the Android/Telegram model dependencies.
    files = []
    for package, typename, code in [
        ("org.telegram.tgnet", "TLRPC", """
        public class TLRPC {
            public static class Message {
                public boolean noforwards;
                public int ttl,ttl_period,destroyTime;
                public long grouped_id;
                public String message="text";
                public Object rich_message, action;
                public MessageMedia media;
                public java.util.List<MessageEntity> entities = new java.util.ArrayList<>();
            }
            public static class TL_message extends Message {}
            public static class MessageMedia {public int ttl_seconds;}
            public static class TL_messageMediaEmpty extends MessageMedia {}
            public static class TL_messageMediaWebPage extends MessageMedia {}
            public static class MessageEntity {}
            public static class TL_messageEntitySpoiler extends MessageEntity {}
        }"""),
        ("org.telegram.messenger", "MessageObject", """
        import org.telegram.tgnet.TLRPC;
        public class MessageObject {
            public static final int TYPE_TEXT=0;
            public int type,currentAccount=1,id=123,flag;
            public long eventId,dialog=81;
            public boolean deleted,scheduled,isRestrictedMessage;
            public TLRPC.Message messageOwner=new TLRPC.TL_message();
            public int getId(){return id;}
            public long getDialogId(){return dialog;}
            public boolean isSent(){return flag!=1;}
            public boolean isForwarded(){return flag==2;}
            public boolean isSponsored(){return flag==3;}
            public boolean isAyuDeleted(){return flag==4;}
            public boolean isEphemeral(){return flag==5;}
            public boolean isSecretMedia(){return flag==6;}
            public boolean isVoiceOnce(){return flag==7;}
            public boolean isRoundOnce(){return flag==8;}
            public boolean isHiddenSensitive(){return flag==9;}
            public boolean isTranslated(){return flag==10;}
        }"""),
        ("org.telegram.messenger", "DialogObject",
         "public class DialogObject {public static boolean isEncryptedDialog(long d){return d==15;}}"),
        ("org.telegram.messenger", "UserObject",
         "public class UserObject {public static boolean isService(long d){return d==16;}}"),
    ]:
        p = tmp_path / (typename + ".java")
        p.write_text("package " + package + ";\n" + code)
        files.append(p)
    run(tmp_path, "QuoteTest", """
import app.heartgram.chat.FullReplyQuote;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;
public class QuoteTest {
    static void yes(boolean ok){if(!ok)throw new AssertionError();}
    static void reject(MessageObject m){yes(FullReplyQuote.start(m,1,81,8)<0);}
    public static void main(String[] args){
        MessageObject m=new MessageObject();
        yes(FullReplyQuote.start(m,1,81,4)==0);
        yes(FullReplyQuote.start(m,2,81,4)<0 && FullReplyQuote.start(m,1,84,5)<0);
        m.messageOwner.message="  💡";
        yes(FullReplyQuote.start(m,1,81,4)==2 && FullReplyQuote.start(m,1,81,3)<0);
        m.messageOwner.message="  "; reject(m);
        m.messageOwner.message="text";
        for(int i=1;i<=10;i++){m.flag=i;reject(m);}
        m.flag=0;
        for(long d: new long[]{0,15,16}){m.dialog=d;yes(FullReplyQuote.start(m,1,d,8)<0);}
        m.dialog=81;
        m.messageOwner.noforwards=true; reject(m);
        m.messageOwner.noforwards=false; m.messageOwner.ttl=1; reject(m);
        m.messageOwner.ttl=0; m.messageOwner.ttl_period=3600; reject(m);
        m.messageOwner.ttl_period=0; m.messageOwner.destroyTime=1; reject(m);
        m.messageOwner.destroyTime=0; m.messageOwner.media=new TLRPC.MessageMedia();reject(m);
        m.messageOwner.media=new TLRPC.TL_messageMediaWebPage();
        yes(FullReplyQuote.start(m,1,81,8)==0);
        m.messageOwner.media.ttl_seconds=2;reject(m);
        m.messageOwner.media=null;m.messageOwner.entities.add(new TLRPC.TL_messageEntitySpoiler());reject(m);
        m.messageOwner.entities.clear();m.isRestrictedMessage=true;reject(m);
        m.isRestrictedMessage=false;m.deleted=true;reject(m);
        m.deleted=false;m.scheduled=true;reject(m);
        m.scheduled=false;m.type=2;reject(m);
        m.type=0;m.id=-1;reject(m);
        m.id=1;m.messageOwner=new TLRPC.Message();reject(m);reject(null);
    }
}
""", [HELPERS / "FullReplyQuote.java", *files])
    chat = CHAT.read_text()
    assert chat.count("showHeartGramReply(") == 3  # method, explicit swipe, explicit menu
    policy = chat[chat.index("private void showHeartGramReply("):chat.index("public void showFieldPanelForReply(")]
    for condition in ['"reply_full_quote", false', '!isSecretChat()', 'isPeerNoForwards(dialog_id)',
                      'config.quoteLengthMax.get()', 'showFieldPanel(true, original, null, null, null, true, 0, quote, false, 0, null, true, true)',
                      'showFieldPanelForReply(original)', '!quote.limited()']:
        assert condition in policy
    assert "sendMessage(" not in policy and "openForwardingPreview(MessagePreviewView.TAB_REPLY)" in chat


def test_history_and_chat_bindings():
    chat = CHAT.read_text()
    history = (JAVA / "com/radolyn/ayugram/ui/AyuMessageHistory.java").read_text()
    compare = (HELPERS / "RevisionSheet.java").read_text()
    assert "messages.indexOf(revision)" in history and "messages.get(index + 1)" in history
    assert "getCurrentAccount()" in history and "RevisionSheet.show(this" in history
    assert all(x in compare for x in ["StrikethroughSpan", "ForegroundColorSpan", "− Removed", "+ Added",
                                      "isEncryptedDialog", "FLAG_26", "FLAG_25", "TL_messageEntitySpoiler",
                                      "Utilities.globalQueue", "WeakReference", "isPeerNoForwards"])
    assert "VoiceBookmarks.canOpen(message)" in chat and "VoiceBookmarks.show(this, selectedObject)" in chat
    assert "chatAttachAlert.showQuickAttachmentGrid" not in chat
    assert "chatAttachAlert.resumeQuickAttachmentAfterStoragePermission" not in chat
    assert chat.count("ChatMessageCell.drawHeartGramReplyThread(this, canvas);") == 2


def test_explicit_quoted_reply_uses_native_focus_and_ime(tmp_path):
    chat = CHAT.read_text()
    enter = (JAVA / "org/telegram/ui/Components/ChatActivityEnterView.java").read_text()
    entry = chat.index("boolean requestReplyKeyboard) {")
    call = chat.index("            if (requestReplyKeyboard && messageObjectToReply != null", entry)
    dispatch = chat[call:chat.index("\n        } else {", call)]
    assert "showHeartGramReply(getSlidingMessageObject())" in chat
    assert "showHeartGramReply(selectedObject)" in chat
    assert "payStars, suggestionParams, animated, false);" in chat
    assert chat.count("chatActivityEnterView.showTopViewForExplicitReply();") == 1
    assert chat.index("requestReplyKeyboard = false;", entry) < call
    assert chat.index("chatActivityEnterView.setReplyingMessageObject(messageObjectToReply, quote", entry) < call
    panel = enter[enter.index("    public void showTopViewForExplicitReply()"):
                  enter.index("    public void onEditTimeExpired()")]
    run(tmp_path, "ReplyInput", r"""
public class ReplyInput {
    static final int VISIBLE=0;
    Object replyingQuote=new Object(), replyingMessageObject=new Object(), topView=new Object();
    Object botReplyMarkup, parentFragment, editingMessageObject;
    boolean forceShowSendButton, recording, botMenu, paused, detached, topViewShowed, needShowTopView, keyboardVisible;
    boolean allowShowTopView=true;
    int visibility=VISIBLE;
    ReplyInput chatActivityEnterView=this;
    Runnable showTopViewRunnable;
    String calls="";
    static class AndroidUtilities {
        static void runOnUIThread(Runnable task,int timeout){if(timeout!=200)throw new AssertionError();}
        static void cancelRunOnUIThread(Runnable task){}
    }
    static class BaseFragment {static boolean hasSheets(Object parent){return parent!=null;}}
    class Stub {
        void requestFocus(){calls+="f";}
        int getVisibility(){return VISIBLE;}
        void setValue(boolean v, boolean animate){calls+="p";}
    }
    Stub messageEditText=new Stub(), recordedAudioPanel, animatorTopViewVisibility=new Stub();
    int getVisibility(){return visibility;}
    boolean isRecordingAudioVideo(){return recording;}
    boolean hasBotWebView(){return botMenu;}
    boolean botCommandsMenuIsShowing(){return botMenu;}
    boolean isPopupShowing(){return false;}
    boolean isRemovingFromStack(){return detached;}
    void openKeyboard(){calls+="k";}
    void setFieldFocused(){messageEditText.requestFocus();}
    PANEL
    void show(boolean requestReplyKeyboard, Object quote, Object messageObjectToReply){
        DISPATCH
    }
    void check(boolean ok){if(!ok) throw new AssertionError(calls);}
    public static void main(String[] args) {
        ReplyInput swipe=new ReplyInput();
        swipe.show(true, swipe.replyingQuote, swipe.replyingMessageObject);
        swipe.check(swipe.calls.equals("fk") && swipe.showTopViewRunnable!=null);
        swipe.showTopViewRunnable.run();
        swipe.check(swipe.calls.equals("fkp") && swipe.showTopViewRunnable==null);
        swipe.show(true, swipe.replyingQuote, swipe.replyingMessageObject);
        swipe.check(swipe.calls.equals("fkpfk")); // native top panel already visible
        for (int i=0;i<11;i++) {
            ReplyInput c=new ReplyInput();
            switch (i) {
                case 0 -> c.paused=true;
                case 1 -> c.detached=true;
                case 2 -> c.recording=true;
                case 3 -> c.recordedAudioPanel=c.new Stub();
                case 4 -> c.forceShowSendButton=true;
                case 5 -> c.botReplyMarkup=new Object();
                case 6 -> c.botMenu=true;
                case 7 -> c.parentFragment=new Object();
                case 8 -> c.visibility=8;
            }
            c.show(i!=9, i==10 ? new Object() : c.replyingQuote, c.replyingMessageObject);
            c.check(!c.calls.contains("f") && !c.calls.contains("k") && c.showTopViewRunnable==null);
        }
        ReplyInput normal=new ReplyInput();
        normal.replyingQuote=null;
        normal.show(false, null, normal.replyingMessageObject);
        normal.check(normal.calls.equals("k")); // unchanged ordinary native reply
    }
}
""".replace("PANEL",panel).replace("DISPATCH",dispatch), [])
