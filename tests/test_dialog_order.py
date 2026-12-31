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
    rebuild = source[source.index("    public void updateFilterDialogs("):
                     source.index("    private void maybeSaveFilterCache(")]
    active = source[source.index("        Comparator<TLGen_Dialog> previousOrder = null;"):
                    source.index("        isLeftPromoChannel = true;", source.index("    public void sortDialogs("))]
    run_java(tmp_path, [], {}, """
    import java.util.*;
    class DialogOrder {
        static class TLGen_Dialog {
            long id;
            boolean pinned, unread;
            int pinnedNum, last_message_date, draft;
            TLGen_Dialog(long id, int date) { this.id=id; last_message_date=date; }
        }
        static class TLGen_Dialog_dialogFolder extends TLGen_Dialog {
            TLGen_Dialog_dialogFolder() { super(0,0); }
        }
        static class TLGen_Dialog_dialog extends TLGen_Dialog {
            TLGen_Dialog_dialog(long id, int date) { super(id,date); }
        }
        static class TLGen_Dialog_dialogCommunity extends TLGen_Dialog {
            TLGen_Dialog_dialogCommunity(long id) { super(id,4); }
        }
        static class TLGen_Chat { boolean collapsed_in_dialogs; }
        static class FileLog {static void e(Exception e){throw new AssertionError(e);}}
        static class DialogFilter {
            static class Pins extends HashMap<Long,Integer> {
                int reads;
                int get(long id, int fallback) { reads++; return getOrDefault(id, fallback); }
            }
            Pins pinnedDialogs = new Pins();
            ArrayList<TLGen_Dialog> dialogs = new ArrayList<>(), dialogsForward = new ArrayList<>();
            List<TLGen_Dialog> saved;
            boolean hidesRead;
            boolean includesDialog(int account, long id, TLGen_Dialog d, boolean kept) {
                return id%3!=0 && (!hidesRead || d.unread || kept);
            }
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
        ArrayList<TLGen_Dialog> allDialogs = new ArrayList<>();
        DialogFilter[] selectedDialogFilter = new DialogFilter[2];
        int getAccountInstance(){return currentAccount;}
        long getUnreadListDialogId(TLGen_Dialog d){return d.id==3?5:d.id;}
        TLGen_Chat getChat(long id){return id==1?new TLGen_Chat():null;}
        boolean filterHidesRead(DialogFilter f){return f.hidesRead;}
        boolean isKeptInUnreadList(TLGen_Dialog d,long id){return id==5;}
        boolean canAddToForward(TLGen_Dialog d){return d.id%4!=0;}
        void maybeSaveFilterCache(DialogFilter f,ArrayList<TLGen_Dialog> items){f.saved=List.copyOf(items);}
    """ + methods + comparator + rebuild + """
        void refresh() {
    """ + active + """
        }
        // Compare with the previous sequence of stable sorts, including duplicate
        // timestamps, global and per-folder pins, secret peers and communities.
        void verifyFolders() {
            Random rng=new Random(896);
            for(int trial=0;trial<80;trial++) {
                bot=(trial&1)!=0;
                allDialogs.clear();
                allDialogs.add(new TLGen_Dialog_dialogFolder());
                allDialogs.add(new TLGen_Dialog_dialogCommunity(-1));
                allDialogs.add(new TLGen_Dialog_dialogCommunity(-2));
                for(int i=1;i<=60;i++) {
                    var d=new TLGen_Dialog_dialog(i,rng.nextInt(5));
                    d.pinned=rng.nextInt(8)==0;
                    d.pinnedNum=rng.nextInt(3);
                    d.unread=rng.nextBoolean();
                    allDialogs.add(d);
                }
                Collections.shuffle(allDialogs,rng);
                var legacy=new ArrayList<>(allDialogs);
                for(int i=0;i<2;i++){
                    DialogFilter f=new DialogFilter();
                    selectedDialogFilter[i]=f;
                    f.hidesRead=i==1;
                    for(int j=0;j<12;j++)f.pinnedDialogs.put((long)rng.nextInt(60),rng.nextInt(6));
                }
                refresh();
                for(DialogFilter f:selectedDialogFilter){
                    legacy.sort((x,y)->compareFilterDialogs(f,x,y));
                    var expected=new ArrayList<TLGen_Dialog>();
                    var forward=new ArrayList<TLGen_Dialog>();
                    for(var d:legacy){
                        if(d.id==-1 || d.id==0)continue;
                        long id=d.id==3?5:d.id;
                        if(!f.includesDialog(0,id,d,f.hidesRead && id==5))continue;
                        expected.add(d);
                        if(canAddToForward(d))forward.add(d);
                    }
                    if(!expected.equals(f.dialogs)||!forward.equals(f.dialogsForward)||!expected.equals(f.saved))
                        throw new AssertionError("folder, cache or forwarding order");
                }
                legacy.sort(dialogComparator);
                if(!legacy.equals(allDialogs))throw new AssertionError("main tie order");
            }
            allDialogs.clear();
            for(int i=1;i<=500;i++)allDialogs.add(new TLGen_Dialog_dialog(i,i));
            var empty=new DialogFilter();
            empty.hidesRead=true;
            updateFilterDialogs(empty);
            if(!empty.dialogs.isEmpty()||empty.pinnedDialogs.reads!=0||allDialogs.get(0).id!=500)
                throw new AssertionError("excluded dialogs reached the folder comparator");
        }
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
        public static void main(String[] args) {
            new DialogOrder().verify();
            new DialogOrder().verifyFolders();
        }
    }
    """, "DialogOrder")


def test_outgoing_media_preview(tmp_path):
    source = (JAVA / "org/telegram/messenger/MessagesController.java").read_text("utf8")
    methods = source[source.index("    private static boolean isPreviewMedia("):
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
            static class TL_messageMediaPhoto extends Media {}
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
            long localSentGroupId;
            long getGroupIdForUse(){return localSentGroupId!=0 ? localSentGroupId : messageOwner.grouped_id;}
            static boolean isVideoMessage(TLRPC.Message m){return m.kind==3;}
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
        void repairMediaPreview(long did,int prev,int mid,int date){writes++;}
        void sortDialogs(Object arg){}
        void postNotificationName(int id){reloads++;}
    """ + methods + """
        void check(int kind) {
            final int earlier=17*3600+48*60, later=earlier+120;
            var d=new TLGen_Dialog_dialog();dialogs_dict.put(42L,d);
            var text=new TLRPC.Message();text.id=10;text.date=earlier;
            var old=new MessageObject(0,text,false,false);
            var recording=new TLRPC.Message();recording.out=true;recording.kind=kind;
            if(kind==4)recording.media=new TLRPC.TL_messageMediaPhoto();
            recording.id=-9;recording.date=later;recording.send_state=1;
            var local=new MessageObject(0,recording,false,false);
            setDialogPreview(d,local,new ArrayList<>(List.of(local)));
            if(!keepMediaPreview(d,dialogMessage.get(42L),10,earlier,false))throw new AssertionError("upload lost");
            if(keepMediaPreview(d,dialogMessage.get(42L),12,later+1,false))throw new AssertionError("newer reply blocked");
            setDialogPreview(d,old,new ArrayList<>(List.of(old)));
            recording.id=11;recording.send_state=0;
            restoreMediaPreview(42,recording,null);
            restoreMediaPreview(42,recording,null);
            if(d.top_message!=11 || d.last_message_date!=later || dialogMessage.get(42L).get(0).messageOwner!=recording
                || writes!=1 || reloads!=1 || dialogMessagesByIds.containsKey(10))throw new AssertionError("ack");
            var mixed=new ArrayList<>(List.of(old,local));
            if(!keepMediaPreview(d,mixed,10,later,false))throw new AssertionError("older same-second text");
            if(keepMediaPreview(d,mixed,12,later,false))throw new AssertionError("newer reply blocked");
            if(!keepMediaPreview(d,mixed,11,later,true))throw new AssertionError("blank snapshot");
            isolateTopMedia(d,mixed);
            if(!mixed.equals(List.of(local)))throw new AssertionError("previous caption");
            text.id=12;text.date=later;
            setDialogPreview(d,old,new ArrayList<>(List.of(old)));
            restoreMediaPreview(42,recording,null);
            if(d.top_message!=12 || reloads!=1)throw new AssertionError("late ack displaced newer reply");
            recording.id=13;recording.ayuDeleted=true;
            restoreMediaPreview(42,recording,null);
            recording.ayuDeleted=false;recording.media.ttl_seconds=1;
            restoreMediaPreview(42,recording,null);
            if(d.top_message!=12 || writes!=1)throw new AssertionError("deleted or expiring recording");
        }
        void album(){
            var d=new TLGen_Dialog_dialog();dialogs_dict.put(42L,d);
            var text=new TLRPC.Message();text.id=10;text.date=100;
            var old=new MessageObject(0,text,false,false);
            var photo=new TLRPC.Message();photo.out=true;photo.kind=4;photo.media=new TLRPC.TL_messageMediaPhoto();
            photo.grouped_id=77;photo.id=-10;photo.date=200;photo.send_state=1;
            var video=new TLRPC.Message();video.out=true;video.kind=3;
            video.grouped_id=77;video.id=-11;video.date=200;video.send_state=1;
            var caption=new MessageObject(0,photo,false,false);
            var last=new MessageObject(0,video,false,false);
            if(!laterInBatch(last,caption,false) || laterInBatch(caption,last,false))
                throw new AssertionError("pending album order");
            var batch=new ArrayList<>(List.of(old,caption,last));
            setDialogPreview(d,last,batch);
            if(!batch.equals(List.of(last,caption)))throw new AssertionError("wrong album or caption");
            if(!keepMediaPreview(d,batch,10,100,false))throw new AssertionError("album upload");
            setDialogPreview(d,old,new ArrayList<>(List.of(old)));
            photo.id=11;photo.send_state=0;video.id=12;video.send_state=0;
            if(!laterInBatch(last,caption,false) || laterInBatch(caption,last,false))
                throw new AssertionError("confirmed album order");
            restoreMediaPreview(42,photo,null);
            restoreMediaPreview(42,video,null);
            restoreMediaPreview(42,video,null);
            var shown=dialogMessage.get(42L);
            if(d.top_message!=12 || shown.size()!=2 || shown.get(0).messageOwner!=video ||
               shown.get(1).messageOwner!=photo || writes!=2)throw new AssertionError("album ack");
            if(!keepMediaPreview(d,shown,10,100,false))throw new AssertionError("stale single displaced album");
            shown.get(0).deleted=true;
            if(keepMediaPreview(d,shown,10,100,false))throw new AssertionError("deletion blocked");
            setDialogPreview(d,old,new ArrayList<>(List.of(old)));
            var page=new ArrayList<>(List.of(last,caption,old));
            restoreMediaPreview(42,video,page);
            shown=dialogMessage.get(42L);
            if(shown.size()!=2 || shown.get(1)!=caption || page.size()!=3)throw new AssertionError("history repair");
            shown.remove(1);
            shown.get(0).localSentGroupId=33;
            restoreMediaPreview(42,video,page);
            if(dialogMessage.get(42L).size()!=2 || writes!=3)throw new AssertionError("partial album");
        }
        public static void main(String[] args){
            for(int kind=1;kind<=4;kind++)new Preview().check(kind);
            new Preview().album();
        }
    }
    """, "Preview")


def test_media_cache_repair(tmp_path):
    source = (JAVA / "org/telegram/messenger/MessagesStorage.java").read_text("utf8")
    query = source.split("String REPAIR_MEDIA_PREVIEW =", 1)[1].split(";", 1)[0]
    query = "".join(re.findall(r'"([^"]+)"', query))
    path = tmp_path / "dialogs.db"
    db = sqlite3.connect(path)
    db.executescript("""
        CREATE TABLE dialogs(did INTEGER PRIMARY KEY,last_mid INTEGER,date INTEGER,last_mid_group INTEGER);
        CREATE TABLE messages_v2(uid INTEGER,mid INTEGER,out INTEGER,send_state INTEGER,group_id INTEGER,PRIMARY KEY(mid,uid));
        INSERT INTO dialogs VALUES(42,10,100,77),(43,10,100,NULL);
        INSERT INTO messages_v2 VALUES(43,11,1,0,85),(42,11,1,1,NULL);
    """)
    args = (11, 220, 42, 10)
    assert db.execute(query, args).rowcount == 0
    db.execute("UPDATE messages_v2 SET send_state=0 WHERE uid=42")
    assert db.execute(query, args).rowcount == 1
    db.commit()
    db.close()
    db = sqlite3.connect(path)
    assert db.execute("SELECT * FROM dialogs ORDER BY did").fetchall() == [(42,11,220,None),(43,10,100,None)]
    assert db.execute(query, (11, 221, 43, 10)).rowcount == 1
    assert db.execute("SELECT last_mid_group FROM dialogs WHERE did=43").fetchone() == (85,)
    db.execute("UPDATE dialogs SET last_mid=12 WHERE did=42")
    assert db.execute(query, args).rowcount == 0
    db.close()


def test_media_album_cache_on_restart():
    source = (JAVA / "org/telegram/messenger/MessagesStorage.java").read_text("utf8")
    page = source.split("public void getDialogs(int folderId, int offset", 1)[1]
    sql = re.search(r'"(SELECT d.did, d.last_mid, [^"]+ LIMIT %d,%d)"', page).group(1)
    db = sqlite3.connect(":memory:")
    db.executescript("""
        CREATE TABLE dialogs(did INTEGER PRIMARY KEY,last_mid,unread_count,date,pts,inbox_max,outbox_max,
            pinned,unread_count_i,flags,folder_id,data,unread_reactions,last_mid_group,ttl_period,unread_poll_votes);
        CREATE TABLE messages_v2(uid,mid,read_state,send_state,date,data,replydata,group_id,PRIMARY KEY(mid,uid));
        CREATE TABLE dialog_settings(did,flags);
        INSERT INTO dialogs(did,last_mid,last_mid_group,folder_id) VALUES(42,11,88,0),(43,11,77,0);
        INSERT INTO messages_v2(uid,mid,data,group_id) VALUES(42,11,'photo',NULL),(43,11,'video',99);
    """)
    rows = {r[0]:r for r in db.execute(sql % (0,0,10))}
    assert rows[42][4] == 'photo' and rows[42][20] is None
    assert rows[43][20] == 99
    db.close()
