"""Model native ChatActivity capture, return, bookmark swap and stale callbacks on the JVM."""
from pathlib import Path
import shutil
import subprocess
import pytest

JAVA = Path("TMessagesProj/src/main/java")
CHAT = JAVA / "org/telegram/ui/ChatActivity.java"
STATE = JAVA / "app/heartgram/chat/ReadingPositions.java"


def test_bookmark_actions_have_distinct_native_icons():
    source = CHAT.read_text()
    reading = source.split('boolean saved = readingPositions.second(readingScope()) != null;', 1)[1]
    reading = reading.split("options.add(index, OPTION_HG_SECOND_PLACE);", 1)[0]
    assert "Перейти к закладке" in reading and "Запомнить место" in reading
    assert "saved ? R.drawable.ic_round_swap_horiz_24 : R.drawable.menu_browser_bookmarks" in reading
    voice = source.split("items.add(index, app.heartgram.player.VoiceBookmarks.menuLabel());", 1)[1]
    voice = voice.split("options.add(index, OPTION_HG_VOICE_MARKS);", 1)[0]
    assert "icons.add(index, R.drawable.menu_browser_bookmarks);" in voice
    assert "msg_fave" not in reading and "msg_fave" not in voice


def test_reading_position_integration():
    source = CHAT.read_text()
    assert "startReadingJump(previousPlace, firstReadingRequest);" in source
    assert "fromMessageId != 0 || forcePinnedMessageId != 0" in source
    assert "readingPositions.retry(queryLoadIndex, lastLoadIndex)" in source
    assert "stopReadingRestore(readingPositions.deleted(" in source
    assert "readingMove.target().top() : getScrollOffsetForMessage(object)" in source
    assert "lastItemPosition >= chatAdapter.messagesStartRow" in source
    assert "canRestoreReadingMove(readingMove, did, messArr)" in source
    segment = source[source.index("private ReadingPositions.Scope readingScope()"):source.index("public void onPageDownClicked()")]
    for forbidden in ("pinMessage(", "sendRequest(", "getSharedPreferences(", ".edit()", "runOnUIThread("):
        assert forbidden not in segment
    assert all(x not in STATE.read_text() for x in ["android.", "SharedPreferences", "import org.telegram", "java.io."])


def test_native_capture_restore_and_swap(tmp_path):
    if not shutil.which("javac") or not shutil.which("java"):
        pytest.skip("JDK unavailable")
    source = CHAT.read_text()
    methods = source[source.index("    private ReadingPositions.Scope readingScope()"):source.index("    public void onPageDownClicked()")]
    native = source[source.index("            public void scrollToPositionWithOffset(int position, int offset, boolean bottom)"):]
    native = native[:native.index("\n            }")+14]
    prefs = tmp_path / "HeartGramPrefs.java"
    prefs.write_text("""package app.heartgram;
        public class HeartGramPrefs {
          public static boolean personal=false, undo=true;
          public static HeartGramPrefs prefs(){return new HeartGramPrefs();}
          public static boolean reduceHeavyEffects(){return false;}
          public boolean getBoolean(String key,boolean def){
            assert !def;
            return key.equals("personal_chat_pin")?personal:undo;
          }
        }""")
    labels = tmp_path / "HeartGramLabels.java"
    labels.write_text("""package app.heartgram;
        public class HeartGramLabels {public static String tr(String ru,String en){return ru;}}""")
    test = tmp_path / "PositionTest.java"
    test.write_text(r"""
import java.util.*;
import app.heartgram.chat.ReadingPositions;
import app.heartgram.HeartGramPrefs;

class PositionTest {
    static void yes(boolean value){if(!value)throw new AssertionError();}
    int currentAccount=1, chatMode=0, MODE_DEFAULT=0, classGuid=71, lastLoadIndex=6;
    int postponedScrollToLastMessageQueryIndex,postponedScrollMessageId,startLoadFromMessageId;
    int returnToMessageId=99, returnToLoadIndex=1;
    long dialog_id=-42, mergeDialogId=-12, threadMessageId=0;
    int chatListViewPaddingTop=70;
    boolean paused,waitingForGetDifference,postponedScrollIsCanceled,scrollByTouch,wasManualScroll,secret,protectedChat;
    ArrayList<Integer> waitingForLoad=new ArrayList<>();
    Object themeDelegate;
    class UserConfig {static int selectedAccount=1; long user=777; long getClientUserId(){return user;}}
    UserConfig user=new UserConfig();
    UserConfig getUserConfig(){return user;}
    static class R {static class raw {static int info;} static class string {static int MessageNotFound;}}
    static class LocaleController {static String getString(int n){return "not found";}}
    static class RecyclerView {static int NO_POSITION=-1;}
    static class ViewGroup {static class MarginLayoutParams {int topMargin=3;}}
    static class View {
        int top,bottom;
        int getTop(){return top;} int getBottom(){return bottom;}
        Object getLayoutParams(){return new ViewGroup.MarginLayoutParams();}
    }
    static class MessageObject {
        int currentAccount=1,id; long did=-42;
        boolean isDateObject,deleted,scheduled;
        static class Owner {boolean noforwards;int ttl,ttl_period,destroyTime;Owner media;int ttl_seconds;}
        Owner messageOwner=new Owner();
        static class GroupedMessages {MessageObject findPrimaryMessageObject(){return null;}}
        boolean isSponsored(){return false;} boolean isAyuDeleted(){return false;}
        boolean isEphemeral(){return false;} boolean isSecretMedia(){return false;}
        boolean isVoiceOnce(){return false;} boolean isRoundOnce(){return false;}
        int getId(){return id;} long getDialogId(){return did;} long getGroupId(){return 0;}
    }
    static class ChatMessageCell extends View {
        MessageObject m=new MessageObject();
        ChatMessageCell(int id,int t,int b) {m.id=id; top=t; bottom=b;}
        MessageObject getMessageObject(){return m;}
    }
    static class ListView {
        List<View> children=new ArrayList<>();
        boolean busy;
        int getHeight(){return 1000;} int getPaddingBottom(){return 80;}
        int getChildCount(){return children.size();} View getChildAt(int i){return children.get(i);}
        int getChildAdapterPosition(View v){return children.indexOf(v);}
        boolean isFastScrollAnimationRunning(){return busy;} void stopScroll(){}
    }
    class NativeManager {
        int lastPosition=-1, decoratedY;
        int getDecoratedTop(View view){return view.top-2;}
        int getPaddingTop(){return 25;}
        boolean hasPendingScrollPosition(){return false;}
        void scrollToPositionWithOffset(int pos,int off,boolean bottom){
            yes(!bottom);lastPosition=pos;decoratedY=getPaddingTop()+off;
        }
    }
    class Manager extends NativeManager {
        NATIVE_OFFSET
    }
    class Adapter {
        boolean isFiltered;
        int messagesStartRow=3;
        ArrayList<MessageObject> list=new ArrayList<>();
        ArrayList<MessageObject> getMessages(){return list;}
        void updateRowsSafe(){}
    }
    ListView chatListView=new ListView();Manager chatLayoutManager=new Manager(); Adapter chatAdapter=new Adapter();
    Map<Integer,MessageObject>[] messagesDict=new Map[]{new HashMap<>(),new HashMap<>()};
    Map<Long,MessageObject.GroupedMessages> groupedMessagesMap=new HashMap<>();
    boolean isRemovingFromStack(){return false;} boolean isInPreviewMode(){return false;}
    boolean isSecretChat(){return secret;} boolean isFeedSearch(){return false;}
    boolean isThreadChat(){return threadMessageId!=0;} boolean isPeerNoForwards(){return protectedChat;}
    Object getParentActivity(){return this;}
    PositionTest getMessagesController(){return this;} boolean isPeerNoForwards(long id){return protectedChat;}
    void resetProgressDialogLoading(){} void showPinnedProgress(boolean v){} void removeSelectedMessageHighlight(){}
    class Progress {void dismiss(){}}
    Progress progressDialog;
    class Notifications {
        boolean busy; Runnable waiting;
        boolean isAnimationInProgress(){return busy;}
        void doOnIdle(Runnable r){if(busy)waiting=r;else r.run();}
    }
    Notifications nc=new Notifications();
    Notifications getNotificationCenter(){return nc;}
    class Bulletin {
        static int DURATION_PROLONG;
        static Bulletin getVisibleBulletin(){return null;}
        boolean isShowing(){return false;}
        Runnable click,hide;
        Bulletin setOnHideListener(Runnable r){hide=r;return this;}
        void hide(){if(hide!=null)hide.run();}
        void show(){}
    }
    static class BulletinFactory {
        static PositionTest of(PositionTest p){return p;}
    }
    Bulletin createSimpleBulletin(int icon,String title,String action,int duration,Runnable onClick){
        Bulletin b=new Bulletin();b.click=onClick;return b;
    }
    Bulletin createErrorBulletin(String s,Object theme){return new Bulletin();}
    void scrollToMessageId(int id,int from,boolean select,int source,boolean force,int pinned){
        yes(!select && from==0 && pinned==0);
        postponedScrollToLastMessageQueryIndex=lastLoadIndex++;
        waitingForLoad.add(postponedScrollToLastMessageQueryIndex);
        postponedScrollMessageId=id;startLoadFromMessageId=id;returnToMessageId=0;returnToLoadIndex=source;
    }
    final ReadingPositions readingPositions=new ReadingPositions();
    Bulletin readingBulletin;
    PRODUCTION_METHODS
    void exercise(){
        ChatMessageCell m=new ChatMessageCell(120,-240,1220);
        chatListView.children.add(new ChatMessageCell(121,1300,1450));
        chatListView.children.add(m);
        messagesDict[0].put(120,m.m);chatAdapter.list.add(m.m);
        var original=captureReadingPosition(false);
        yes(original.message()==120 && original.top()==-315); // -240 − decoration 2 − margin 3 − inset 70
        yes(captureReadingPosition(true)==null);
        startReadingJump(original,lastLoadIndex);
        var firstUndo=readingBulletin;
        chatAdapter.list.add(0,new MessageObject());
        firstUndo.click.run();
        yes(chatLayoutManager.lastPosition==4 && chatLayoutManager.decoratedY==-245);
        chatLayoutManager.lastPosition=-1;firstUndo.click.run();yes(chatLayoutManager.lastPosition==-1);
        // Accidental second jump and out-of-order callback do not consume the latest undo.
        var obsolete=readingPositions.begin(6,original,null);
        var fresh=readingPositions.begin(7,original,null);
        finishReadingMove(obsolete,-42,5);yes(readingPositions.request(7)==fresh);
        readingPositions.retry(7,8);yes(readingPositions.request(7)==null);
        finishReadingMove(readingPositions.request(8),-42,6);yes(readingPositions.canUndo(original));
        threadMessageId=4;restoreReadingPosition(original,null);yes(chatLayoutManager.lastPosition==-1);
        threadMessageId=0;user.user=123;restoreReadingPosition(original,null);yes(chatLayoutManager.lastPosition==-1);
        user.user=777;classGuid++;restoreReadingPosition(original,null);yes(chatLayoutManager.lastPosition==-1);
        classGuid--;secret=true;yes(captureReadingPosition(false)==null);
        secret=false;protectedChat=true;yes(captureReadingPosition(false)==null);
        protectedChat=false; m.m.messageOwner.ttl_period=1;yes(captureReadingPosition(false)==null);m.m.messageOwner.ttl_period=0;
        HeartGramPrefs.undo=false;yes(captureReadingPosition(false)==null);HeartGramPrefs.undo=true;
        HeartGramPrefs.personal=true;
        useSecondReadingPosition();
        var pin=readingPositions.second(readingScope());
        yes(pin.message()==120);
        var next=new ChatMessageCell(16,310,650);
        chatListView.children.clear();chatListView.children.add(next);
        chatAdapter.list.clear();messagesDict[0].clear();
        useSecondReadingPosition();
        var pending=readingPositions.request(6);
        yes(pending.swaps() && readingPositions.second(readingScope())==pin);
        yes(returnToMessageId==99 && returnToLoadIndex==1);
        yes(!canRestoreReadingMove(pending,-12,new ArrayList<>(List.of(m.m))));
        yes(!canRestoreReadingMove(pending,-42,new ArrayList<>(List.of(next.m))));
        yes(canRestoreReadingMove(pending,-42,new ArrayList<>(List.of(m.m))));
        cancelReadingMove();yes(waitingForLoad.isEmpty() && postponedScrollIsCanceled);
        finishReadingMove(pending,-42,120);yes(readingPositions.second(readingScope())==pin);
        useSecondReadingPosition();pending=readingPositions.request(7);
        finishReadingMove(pending,-42,120);
        var second=readingPositions.second(readingScope());
        yes(second.message()==16 && second.top()==235);
        readingPositions.forget(pin);yes(readingPositions.second(readingScope())==second);
        readingPositions.deleted(-12,List.of(16));yes(readingPositions.second(readingScope())==second);
        readingPositions.deleted(-42,List.of(16));yes(readingPositions.second(readingScope())==null);
        // Cancellation while the messenger animation lock is held cannot publish a stale notice.
        readingBulletin=null;nc.busy=true;
        startReadingJump(original,100);
        readingPositions.clear();nc.busy=false;nc.waiting.run();yes(readingBulletin==null);
    }
    public static void main(String[] args){new PositionTest().exercise();}
}
""".replace("PRODUCTION_METHODS", methods).replace("NATIVE_OFFSET", native))
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", tmp_path, STATE, prefs, labels, test], check=True, timeout=30)
    subprocess.run(["java", "-cp", tmp_path, "PositionTest"], check=True, timeout=10)
