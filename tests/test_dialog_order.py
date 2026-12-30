"""Use the two production comparators with synthetic bot and personal dialogs."""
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
