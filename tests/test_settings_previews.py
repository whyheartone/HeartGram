"""Preview data must not select a global folder or change any owner's dialog order."""
from test_hg4_visuals import JAVA, run_fixture


def test_read_only_folders(tmp_path):
    source = (JAVA / "org/telegram/messenger/MessagesController.java").read_text(encoding="utf-8")
    methods = source[source.index("    private int compareFilterDialogs("):source.index("    public void sortDialogsList(", source.index("    private int compareFilterDialogs("))]
    pages = (JAVA / "app/heartgram/tiles/PreviewFolders.java").read_text(encoding="utf-8")
    pages = pages[pages.index("public final class PreviewFolders"):].replace("public final class", "static final class", 1)
    run_fixture(tmp_path, """
import java.util.*;
class Fixture {
    static class TLGen_Dialog {long id; int date,last_message_date; boolean unread;}
    static class TLGen_Dialog_dialogFolder extends TLGen_Dialog {}
    static class TLGen_Dialog_dialog extends TLGen_Dialog { TLGen_Dialog_dialog(long id, int date) {this.id=id;this.last_message_date=this.date=date;} }
    static class TLGen_User {boolean bot;}
    static class TLGen_Chat {boolean channel;}
    static class MessageObject {TLGen_Dialog messageOwner;}
    static class R {static class string {static int FilterAllChats=0, FilterBots=2, FilterGroups=1, FilterChannels=3;}}
    static class LocaleController {static String getString(int n){return "@"+n;}}
    static class MessagesStorage {static MessagesStorage getInstance(int a){assert a==4;return new MessagesStorage();}int getMainUnreadCount(){return 9;}}
    static class DialogObject {
        static boolean isEncryptedDialog(long id){return id==88;}
        static long getLastMessageOrDraftDate(TLGen_Dialog d,Object draft){return d.date;}
    }
    static class ChatObject {
        static boolean isHiddenInCommunity(int a,long id){return id==-8;}
        static boolean isChannelAndNotMegaGroup(TLGen_Chat chat){return chat.channel;}
    }
    static class NaConfig {
        static final NaConfig INSTANCE=new NaConfig();
        NaConfig getSortByUnread(){return this;}
        boolean Bool(){return false;}
    }
    static class ChatsHelper {
        static ChatsHelper getInstance(int a){return new ChatsHelper();}
        boolean isUnreadSortPriority(TLGen_Dialog dialog){return dialog.unread;}
    }
    static class MediaDataController {Object getDraft(long id,int topic){return null;}}
    static class MessagesController {
        static final MessagesController mc=new MessagesController();
        static MessagesController getInstance(int a){assert a==4;return mc;}
        final int currentAccount=4;
        Map<Long,ArrayList<MessageObject>> dialogMessage=new HashMap<>();
        boolean botAccount;
        boolean isBotAccount(){return botAccount;}
        MessagesController getUserConfig(){return this;}
        static class Pins extends HashMap<Long,Integer>{int get(long key,int other){return getOrDefault(key,other);}}
        static class DialogFilter {
            boolean locked,unreadOnly; int unreadCount,localId;String name,emoticon;
            Pins pinnedDialogs=new Pins();
            List<TLGen_Dialog> dialogs=new ArrayList<>();
            boolean isDefault(){return localId==0;}
            boolean includesDialog(int a,long id,TLGen_Dialog d,boolean kept){return id!=7;}
        }
        List<DialogFilter> filters=new ArrayList<>();
        DialogFilter[] selectedDialogFilter=new DialogFilter[2];
        List<DialogFilter> getDialogFilters(){return filters;}
        List<TLGen_Dialog> allDialogs=new ArrayList<>(), dialogsUnreadOnly=new ArrayList<>();
        Map<Integer,List<TLGen_Dialog>> dialogsByFolder=new HashMap<>();
        boolean unreadOnly;
        boolean isAllChatsUnreadOnly(){return unreadOnly;}
        boolean isFilterUnreadOnly(DialogFilter f){return f.unreadOnly;}
        boolean filterHidesRead(DialogFilter f){return f.unreadOnly;}
        boolean isKeptInUnreadList(TLGen_Dialog d,long id){return id==5;}
        boolean isDialogUnreadForList(TLGen_Dialog d){return d.unread;}
        MediaDataController getMediaDataController(){return new MediaDataController();}
        TLGen_Chat getChat(long id){TLGen_Chat c=new TLGen_Chat();c.channel=id==3;return c;}
        TLGen_User getUser(long id){TLGen_User u=new TLGen_User();u.bot=id==4;return u;}
        int getAccountInstance(){return currentAccount;}
""" + methods + """
    }
""" + pages + """
    public static void main(String[] args) {
        var mc=MessagesController.mc;
        var a=new TLGen_Dialog_dialog(1,1);var g=new TLGen_Dialog_dialog(-2,8);
        var ch=new TLGen_Dialog_dialog(-3,4);var bot=new TLGen_Dialog_dialog(4,3);
        var saved=new TLGen_Dialog_dialog(5,1);
        g.unread=bot.unread=true;
        var hidden=new TLGen_Dialog_dialog(-8,100);var secret=new TLGen_Dialog_dialog(88,1000);
        mc.allDialogs.addAll(List.of(new TLGen_Dialog_dialogFolder(),hidden,secret,a,g,ch,bot,saved,new TLGen_Dialog_dialog(7,999)));
        var old=List.copyOf(mc.allDialogs);
        mc.dialogsByFolder.put(0,mc.allDialogs);
        var pages=new PreviewFolders(4);
        assert pages.size()==4 && pages.count(0)==9;
        assert pages.rows(0).equals(List.of(a,g,ch));
        assert pages.rows(1).equals(List.of(g)) && pages.count(1)==1;
        assert pages.rows(2).equals(List.of(bot)) && pages.count(2)==1;
        assert pages.rows(3).equals(List.of(ch)) && pages.count(3)==0;
        var filter=new MessagesController.DialogFilter();filter.localId=11;filter.name="folder";
        filter.pinnedDialogs.put(1L,1);filter.pinnedDialogs.put(4L,0);filter.unreadCount=17;
        var all=new MessagesController.DialogFilter();all.emoticon="x";
        mc.filters.addAll(List.of(filter,all));
        pages.reload();
        assert pages.size()==2 && pages.count(0)==17 && pages.stableId(0)==11;
        assert pages.name(0).equals("folder") && pages.icon(1).equals("x");
        assert pages.isAll(1) && pages.rows(1).equals(List.of(a,g,ch));
        assert pages.rows(0).equals(List.of(bot,a,g));
        assert mc.selectedDialogFilter[0]==null && filter.dialogs.isEmpty() && mc.allDialogs.equals(old);
        mc.botAccount=true;
        var newest=new MessageObject();
        newest.messageOwner=new TLGen_Dialog_dialog(-3,12);
        mc.dialogMessage.put(ch.id,new ArrayList<>(List.of(newest)));
        assert pages.rows(0).equals(List.of(bot,a,ch));
        assert mc.allDialogs.equals(old) && filter.dialogs.isEmpty();
        mc.botAccount=false;
        filter.unreadOnly=true;
        assert pages.rows(0).equals(List.of(bot,g,saved));
        filter.locked=true;
        assert pages.rows(0).isEmpty();
        filter.locked=false;
        mc.selectedDialogFilter[1]=filter;
        filter.dialogs.addAll(List.of(secret,g,bot));
        assert pages.rows(0).equals(List.of(g,bot)) && filter.dialogs.size()==3;
        assert mc.selectedDialogFilter[1]==filter && mc.allDialogs.equals(old);
        mc.unreadOnly=true;
        mc.dialogsUnreadOnly.add(g);
        assert pages.rows(1).equals(List.of(g));
        assert pages.rows(123).isEmpty() && pages.count(-1)==0;
    }
}
""")


def test_plain_samples_and_pairs(tmp_path):
    source = (JAVA / "app/heartgram/settings/ChatPreviewSource.java").read_text(encoding="utf-8")
    plain = source[source.index("    public record Line"):source.index("    private static boolean eligible")]
    pairs = source[source.index("    static int pair"):source.index("    /** Reuse a cached post")]
    run_fixture(tmp_path, """
import java.util.*;
import java.util.regex.Pattern;
class Fixture {
    static class TLRPC {
        static class Message {
            String message; int ttl,ttl_period,expire_date,via_bot_id;
            Object action,fwd_from,reply_markup,media;
            List<Object> entities,restriction_reason;
            boolean noforwards;
        }
        static class TL_message extends Message {}
        static class TL_messageMediaEmpty {}
    }
""" + plain + pairs + """
    public static void main(String[] args) {
        var msg=new TLRPC.TL_message();
        for(String text:new String[]{null,"","  ","код входа","PASSWORD","abc@example.org","x/y","PIN",
                "пин","Новый ПАРОЛЬ","введите Токен","ваши коды","запрос пароля","token","https://example.org","дата 12","abc٣","１","x".repeat(22),"a\\nb"}) {
            msg.message=text;
            assert !plain(msg,54) : text;
        }
        msg.message="Обычный текст";
        assert plain(msg,54) && !plain(msg,4);
        msg.media=new Object();assert !plain(msg,54);
        msg.media=new TLRPC.TL_messageMediaEmpty();assert plain(msg,54);
        msg.noforwards=true;assert !plain(msg,54);msg.noforwards=false;
        msg.ttl_period=1;assert !plain(msg,54);msg.ttl_period=0;
        msg.fwd_from=new Object();assert !plain(msg,54);msg.fwd_from=null;
        msg.entities=List.of(new Object());assert !plain(msg,54);
        var a=new Line("One", 1, false);var b=new Line("Two",2,true);
        assert pair(List.of())==-1 && pair(List.of(a,a))==-1;
        assert pair(List.of(a,b,b,a,a))==2;
    }
}
""")
