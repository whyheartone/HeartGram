"""Exercise production dialog ordering and preview updates with synthetic messages."""
import re
import sqlite3

from test_hg4_websupport import JAVA, run_java


def test_bot_chronology(tmp_path):
    source = (JAVA / "org/telegram/messenger/MessagesController.java").read_text("utf8")
    methods = source[source.index("    private int compareFilterDialogs("):
                     source.index("    /** Read-only view for settings.")]
    comparator = source[source.index("    private Comparator<TLGen_Dialog> dialogComparator"):
                        source.index("    private Comparator<CommunityPeerDialog>")]
    run_java(tmp_path, [], {}, """
    import java.util.*;
    class DialogOrder {
        static class TLGen_Dialog {
            long id;
            boolean pinned, unread;
            int pinnedNum, last_message_date, draft;
            TLGen_Dialog(long id, int date) { this.id=id; last_message_date=date; }
        }
        abstract static class TLGen_Dialog_dialogFolder extends TLGen_Dialog {
            TLGen_Dialog_dialogFolder() { super(0,0); }
        }
        static class DialogFilter {
            static class Pins extends HashMap<Long,Integer> {
                int get(long id, int fallback) { return getOrDefault(id, fallback); }
            }
            Pins pinnedDialogs = new Pins();
        }
        static class MessageObject {
            MessageObject messageOwner = this;
            int date;
            MessageObject(int date) { this.date = date; }
        }
        static class NaConfig {
            static NaConfig INSTANCE = new NaConfig();
            NaConfig getSortByUnread() { return this; }
            boolean Bool() { return true; }
        }
        static class ChatsHelper {
            static ChatsHelper getInstance(int id) { return new ChatsHelper(); }
            boolean isUnreadSortPriority(TLGen_Dialog d) { return d.unread; }
        }
        static class DialogObject {
            static int getLastMessageOrDraftDate(TLGen_Dialog d, int draft) {
                return Math.max(d.last_message_date, d.draft);
            }
        }
        static class MediaDataController { int getDraft(long id,int topic) { return 0; } }
        MediaDataController getMediaDataController() { return new MediaDataController(); }
        Map<Long,ArrayList<MessageObject>> dialogMessage = new HashMap<>();
        int currentAccount;
        boolean bot = true;
        DialogOrder getUserConfig() { return this; }
        boolean isBotAccount() { return bot; }
    """ + methods + comparator + """
        void verify() {
            var old = new TLGen_Dialog(1,17*3600);
            var recent = new TLGen_Dialog(2,18*3600);
            old.unread = true;
            old.draft = 19*3600;
            var folder = new DialogFilter();
            if (dialogComparator.compare(old,recent)<=0 || compareFilterDialogs(folder,old,recent)<=0)
                throw new AssertionError("unread/draft displaced reply");
            dialogMessage.put(old.id,new ArrayList<>(List.of(new MessageObject(86400+60))));
            if (dialogComparator.compare(old,recent)>=0 || compareFilterDialogs(folder,old,recent)>=0)
                throw new AssertionError("new preview after midnight");
            recent.pinned = true;
            folder.pinnedDialogs.put(recent.id,0);
            if (dialogComparator.compare(old,recent)<=0 || compareFilterDialogs(folder,old,recent)<=0)
                throw new AssertionError("pins");
            bot = recent.pinned = false;
            if (dialogComparator.compare(old,recent)>=0) throw new AssertionError("personal priority");
            old.unread = false;
            if (dialogComparator.compare(old,recent)>=0) throw new AssertionError("personal draft");
        }
        public static void main(String[] args) { new DialogOrder().verify(); }
    }
    """, "DialogOrder")


def test_outgoing_recording_preview(tmp_path):
    source = (JAVA / "org/telegram/messenger/MessagesController.java").read_text("utf8")
    methods = source[source.index("    private static void isolateTopRecording("):
                     source.index("    public boolean updateInterfaceWithMessages(")]
    run_java(tmp_path, [], {}, """
    import java.util.*;
    class Preview {
        static class TLGen_Dialog {long id=42; int top_message, last_message_date;}
        static class TLGen_Dialog_dialog extends TLGen_Dialog {}
        static class DialogObject {static boolean isEncryptedDialog(long did){return false;}}
        static class TLRPC {
            static class Peer {long channel_id;}
            static class Media {int ttl_seconds;}
            static class TL_messageMediaDocument extends Media {}
            static class Message {
                int id,date,send_state,quick_reply_shortcut_id,kind;
                long grouped_id,random_id;
                boolean out,ayuDeleted;
                String quick_reply_shortcut;
                Peer peer_id=new Peer();
                Media media=new TL_messageMediaDocument();
            }
        }
        static class MessageObject {
            static final int MESSAGE_SEND_STATE_SENT=0;
            TLRPC.Message messageOwner;
            boolean deleted;
            MessageObject(int account,TLRPC.Message m,boolean layout,boolean files){messageOwner=m;}
            int getId(){return messageOwner.id;}
            long getDialogId(){return 42;}
            boolean isSending(){return messageOwner.send_state==1;}
            boolean isOut(){return messageOwner.out;}
            boolean isVoice(){return isVoiceMessage(messageOwner);}
            boolean isRoundVideo(){return isRoundVideoMessage(messageOwner);}
            static boolean isVoiceMessage(TLRPC.Message m){return m.kind==1;}
            static boolean isRoundVideoMessage(TLRPC.Message m){return m.kind==2;}
            static long getDialogId(TLRPC.Message m){return 42;}
            static boolean isEphemeral(TLRPC.Message m){return false;}
        }
        static class NotificationCenter {static int dialogsNeedReload=1;}
        int currentAccount, reloads, writes;
        Map<Long,TLGen_Dialog> dialogs_dict=new HashMap<>();
        Map<Long,ArrayList<MessageObject>> dialogMessage=new HashMap<>();
        Map<Integer,MessageObject> dialogMessagesByIds=new HashMap<>();
        Map<Long,MessageObject> dialogMessagesByRandomIds=new HashMap<>();
        Preview deletingDialogs=this,clearingHistoryDialogs=this;
        int indexOfKey(long id){return -1;}
        Preview getTranslateController(){return this;}
        Preview getMessagesStorage(){return this;}
        Preview getNotificationCenter(){return this;}
        void checkDialogMessage(long did){}
        void repairRecordingPreview(long did,int prev,int mid,int date){writes++;}
        void sortDialogs(Object arg){}
        void postNotificationName(int id){reloads++;}
    """ + methods + """
        void check(int kind) {
            final int earlier=17*3600+48*60, later=earlier+120;
            var d=new TLGen_Dialog_dialog();dialogs_dict.put(42L,d);
            var text=new TLRPC.Message();text.id=10;text.date=earlier;
            var old=new MessageObject(0,text,false,false);
            var recording=new TLRPC.Message();recording.out=true;recording.kind=kind;
            recording.id=-9;recording.date=later;recording.send_state=1;
            var local=new MessageObject(0,recording,false,false);
            setDialogPreview(d,local,new ArrayList<>(List.of(local)));
            if(!keepUploadingRecording(d,dialogMessage.get(42L),10,earlier))throw new AssertionError("upload lost");
            if(keepUploadingRecording(d,dialogMessage.get(42L),12,later+1))throw new AssertionError("newer reply blocked");
            setDialogPreview(d,old,new ArrayList<>(List.of(old)));
            recording.id=11;recording.send_state=0;
            restoreRecordingPreview(42,recording);
            restoreRecordingPreview(42,recording);
            if(d.top_message!=11 || d.last_message_date!=later || dialogMessage.get(42L).get(0).messageOwner!=recording
                || writes!=1 || reloads!=1 || dialogMessagesByIds.containsKey(10))throw new AssertionError("ack");
            var mixed=new ArrayList<>(List.of(old,local));
            recording.grouped_id=77;isolateTopRecording(d,mixed);
            if(mixed.size()!=2)throw new AssertionError("album");
            recording.grouped_id=0;isolateTopRecording(d,mixed);
            if(!mixed.equals(List.of(local)))throw new AssertionError("previous caption");
            text.id=12;text.date=later;
            setDialogPreview(d,old,new ArrayList<>(List.of(old)));
            restoreRecordingPreview(42,recording);
            if(d.top_message!=12 || reloads!=1)throw new AssertionError("late ack displaced newer reply");
            recording.id=13;recording.ayuDeleted=true;
            restoreRecordingPreview(42,recording);
            recording.ayuDeleted=false;recording.media.ttl_seconds=1;
            restoreRecordingPreview(42,recording);
            if(d.top_message!=12 || writes!=1)throw new AssertionError("deleted or expiring recording");
        }
        public static void main(String[] args){new Preview().check(1);new Preview().check(2);}
    }
    """, "Preview")


def test_recording_cache_repair(tmp_path):
    source = (JAVA / "org/telegram/messenger/MessagesStorage.java").read_text("utf8")
    query = source.split("String REPAIR_RECORDING_PREVIEW =", 1)[1].split(";", 1)[0]
    query = "".join(re.findall(r'"([^"]+)"', query))
    path = tmp_path / "dialogs.db"
    db = sqlite3.connect(path)
    db.executescript("""
        CREATE TABLE dialogs(did INTEGER PRIMARY KEY,last_mid INTEGER,date INTEGER,last_mid_group INTEGER);
        CREATE TABLE messages_v2(uid INTEGER,mid INTEGER,out INTEGER,send_state INTEGER,PRIMARY KEY(mid,uid));
        INSERT INTO dialogs VALUES(42,10,100,77),(43,10,100,NULL);
        INSERT INTO messages_v2 VALUES(43,11,1,0),(42,11,1,1);
    """)
    args = (11, 220, 42, 10, 220, 11)
    assert db.execute(query, args).rowcount == 0
    db.execute("UPDATE messages_v2 SET send_state=0 WHERE uid=42")
    assert db.execute(query, args).rowcount == 1
    db.commit()
    db.close()
    db = sqlite3.connect(path)
    assert db.execute("SELECT * FROM dialogs ORDER BY did").fetchall() == [(42,11,220,None),(43,10,100,None)]
    db.execute("UPDATE dialogs SET last_mid=12 WHERE did=42")
    assert db.execute(query, args).rowcount == 0
    db.close()
