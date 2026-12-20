"""Run production fallback/preview methods against small deterministic service doubles."""
import subprocess
from pathlib import Path
from xml.etree import ElementTree

SRC = Path("TMessagesProj/src/main/java")
HELPERS = SRC / "app/heartgram/search"
MEDIA = SRC / "org/telegram/messenger/MediaDataController.java"
UI = SRC / "org/telegram/ui"


def extract(src, start, end):
    return src[src.index(start):src.index(end, src.index(start))]


def test_search_and_preview_entry_points(tmp_path):
    media = MEDIA.read_text()
    cell = (UI / "Cells/DialogCell.java").read_text()
    production = extract(media, "    private int heartGramSearchGeneration;", "    public void removeMessageFromResults(")
    preview = extract(cell, "    private CharSequence getDetailedAttachmentPreview()", "    public SpannableStringBuilder getMessageStringFormatted(")
    runner = tmp_path / "SearchPreview.java"
    runner.write_text(r"""
import java.util.*;
import app.heartgram.search.*;
class SearchPreview {
    int currentAccount=0, lastReqId=7, lastGuid=3, messagesLocalSearchCount;
    ArrayList<MessageObject> searchResultMessages=new ArrayList<>(),searchLocalResultMessages=new ArrayList<>();
    List<Map<Integer,MessageObject>> maps=List.of(new HashMap<>());
    Map<Integer,MessageObject>[] searchServerResultMessagesMap=new Map[]{maps.get(0)};
    boolean detailedAttachmentPreview=true;
    MessageObject message, caption;
    ArrayList<MessageObject> groupMessages;
    Object encryptedChat;
    MessageObject getCaptionMessage(){return caption;}
    boolean isMessageFound(int id,boolean merged){return maps.get(0).containsKey(id);}
    int getMask(){return 0;}
    int getSearchCount(){return searchResultMessages.size();}
    static class HeartGramPrefs {
        static boolean on=true;
        static HeartGramPrefs prefs(){return new HeartGramPrefs();}
        boolean getBoolean(String key,boolean fallback){assert !fallback;return on;}
    }
    static class TLRPC {
        static class Media {int ttl_seconds;}
        static class TL_message {
            boolean noforwards;
            int ttl_period, ttl, destroyTime;
            long destroyTimeMillis;
            Media media=new Media();
            String message,restriction_reason;
            List<MessageEntity> entities=new ArrayList<>();
        }
        static class MessageEntity {}
        static class TL_messageEntitySpoiler extends MessageEntity {}
    }
    static class MessageObject {
        static final int TYPE_FILE=9;
        final int id;
        int type, currentAccount;
        boolean scheduled, deleted;
        long dialog=42, topic=5, from=6;
        boolean ephemeral, secret, unread=true, voice, outgoing, mediaSpoilers;
        String filename;
        TLRPC.TL_message messageOwner=new TLRPC.TL_message();
        MessageObject(int id,String text){this.id=id;messageOwner.message=text;}
        long getDialogId(){return dialog;}
        long getTopicId(){return topic;}
        long getFromChatId(){return from;}
        int getId(){return id;}
        boolean isEphemeral(){return ephemeral;}
        boolean isSecretMedia(){return secret;}
        boolean isAyuDeleted(){return false;}
        boolean isSponsored(){return false;}
        boolean isHiddenSensitive(){return false;}
        boolean didSpoilLoginCode(){return false;}
        boolean isVoice(){return voice;}
        boolean hasMediaSpoilers(){return mediaSpoilers;}
        boolean isContentUnread(){return unread;}
        double getDuration(){return 96;}
        String getDocumentFast(){return filename;}
    }
    static class TextUtils {
        static boolean isEmpty(String s){return s==null || s.isEmpty();}
        static boolean equals(String a,String b){return Objects.equals(a,b);}
    }
    static class UserObject {static final long VERIFY=489000;}
    static class AyuFilter {
        static boolean shouldHideSenders(){return true;}
        static boolean isBlockedChannel(long id){return id==-66;}
    }
    static class ChatObject {static boolean isMegagroup(Object chat){return true;}}
    static class MessageHelper {
        static MessageHelper getInstance(int a){return new MessageHelper();}
        boolean isBlockedUser(long id){return id==66;}
    }
    static class Account {
        long userId=1;
        long getClientUserId(){return userId;}
    }
    Account account=new Account();
    Account getUserConfig(){return account;}
    static class MessagesController {
        static boolean protectedChat;
        String getRestrictionReason(String s){return s;}
        Object getChat(long id){return null;}
        static MessagesController getInstance(int a){return new MessagesController();}
        boolean isPeerNoForwards(long id){return protectedChat;}
    }
    MessagesController getMessagesController(){return MessagesController.getInstance(0);}
    static class Utilities {
        static SearchQueue searchQueue=new SearchQueue();
        static class SearchQueue {
            Runnable next;
            void postRunnable(Runnable task){next=task;}
            void run(){Runnable r=next;next=null;r.run();}
        }
    }
    static class AndroidUtilities {
        static void runOnUIThread(Runnable task){task.run();}
        static String formatShortDuration(int duration){return "1:36";}
    }
    static class NotificationCenter {
        static final int chatSearchResultsAvailable=1;
        int calls, result;
        void postNotificationName(int code,Object... args){calls++;result=(Integer)args[1];}
    }
    final NotificationCenter notifications=new NotificationCenter();
    NotificationCenter getNotificationCenter(){return notifications;}
    static class FolderPreviewSettings {static boolean enabled(){return true;}}
    static class FileLoader {static String getDocumentFileName(String file){return file;}}
    SEARCH_PRODUCTION
    PREVIEW_PRODUCTION
    static void ensure(boolean b) {if(!b)throw new AssertionError();}
    void start(ArrayList<MessageObject> s, String query) {
        setHeartGramSearchSnapshot(3,s);
        findHeartGramLoadedMatches(heartGramSnapshot,query,42,5,3,true,heartGramSearchGeneration,lastReqId,account.userId);
    }
    static void runSearch() {Utilities.searchQueue.run();}
    public static void main(String[] args) {
        ensure(LoadedMessageMatcher.rank("ёлка",List.of("ёлками", "ЁЛКА!", "стол")).equals(List.of(1,0)));
        ensure(LoadedMessageMatcher.rank("фотография",List.of("фотографии", "фотографией")).equals(List.of(0,1)));
        ensure(LoadedMessageMatcher.rank("кружок",List.of("кружки", "кружка")).equals(List.of(0,1)));
        ensure(LoadedMessageMatcher.rank("#кот",List.of("кот")).isEmpty());
        ensure(LoadedMessageMatcher.rank("два слова",List.of("два слова")).isEmpty());
        ensure(LoadedMessageMatcher.rank("file",List.of("filename", "FILE")).equals(List.of(1,0)));
        ensure(LoadedMessageMatcher.rank("word",Collections.nCopies(250,"word")).size()==30);
        ensure(LoadedMessageMatcher.rank("word",List.of("x".repeat(2048)+" word")).isEmpty());

        SearchPreview ctl=new SearchPreview();
        var related=new MessageObject(1,"файлом");
        var exact=new MessageObject(2,"ФАЙЛ");
        var restricted=new MessageObject(3,"файл"); restricted.messageOwner.restriction_reason="blocked";
        var protectedOne=new MessageObject(4,"файл"); protectedOne.messageOwner.noforwards=true;
        var ephemeral=new MessageObject(5,"файл"); ephemeral.ephemeral=true;
        var secret=new MessageObject(6,"файл"); secret.secret=true;
        var timed=new MessageObject(7,"файл"); timed.messageOwner.media.ttl_seconds=60;
        var wrongTopic=new MessageObject(8,"файл"); wrongTopic.topic=7;
        var wrongChat=new MessageObject(9,"файл"); wrongChat.dialog=43;
        var spoiler=new MessageObject(10,"файл"); spoiler.messageOwner.entities.add(new TLRPC.TL_messageEntitySpoiler());
        var blocked=new MessageObject(11,"файл"); blocked.from=66;
        var list=new ArrayList<>(List.of(related,exact,restricted,protectedOne,ephemeral,secret,timed,wrongTopic,wrongChat,spoiler,blocked));
        var deleted=new MessageObject(21,"файл"); deleted.deleted=true;
        var ttl=new MessageObject(22,"файл"); ttl.messageOwner.ttl=10;
        var destroy=new MessageObject(23,"файл"); destroy.messageOwner.destroyTimeMillis=100L;
        list.addAll(List.of(deleted,ttl,destroy));
        ctl.start(list,"файл");
        ensure(ctl.notifications.calls==0);
        runSearch();
        ensure(ctl.hasHeartGramSearchResults(3) && ctl.notifications.result==2);
        ensure(!ctl.hasHeartGramSearchResults(9) && ctl.heartGramEmptyRequest==0);
        ensure(ctl.searchResultMessages.equals(List.of(exact,related)));
        ctl.cancelHeartGramSearch(3);
        ensure(!ctl.hasHeartGramSearchResults(3));
        int calls=ctl.notifications.calls;
        ctl.start(list,"файл");
        ctl.cancelHeartGramSearch(3);
        runSearch();
        ensure(ctl.notifications.calls==calls);
        ctl.start(list,"файл");
        ctl.account.userId=2;
        runSearch();
        ensure(ctl.notifications.calls==calls);
        ctl.start(list,"файл");
        ctl.heartGramRemovedIds.add(exact.id);
        runSearch();
        ensure(ctl.searchResultMessages.equals(List.of(related)));
        ctl.cancelHeartGramSearch(3);
        ctl.start(list,"файл");
        MessagesController.protectedChat=true;
        runSearch();
        ensure(ctl.notifications.result==0 && !ctl.hasHeartGramSearchResults(3) && ctl.heartGramEmptyRequest==0);
        MessagesController.protectedChat=false;
        ctl.start(list,"документами");
        runSearch();
        ensure(ctl.heartGramEmptyRequest==ctl.lastReqId);
        ctl.cancelHeartGramSearch(3);
        ensure(ctl.heartGramEmptyRequest==0);
        MessagesController.protectedChat=false;
        var voice=new MessageObject(12,null); voice.voice=true;
        ctl.message=voice;
        for (boolean outgoing : List.of(false, true)) {
            for (boolean unread : List.of(false, true)) {
                voice.unread=unread;
                voice.outgoing=outgoing;
                ensure(ctl.getDetailedAttachmentPreview()==null); // use the stock media preview
                ensure(voice.unread==unread);
            }
        }
        // A voice document with an unexpected file type must not fall into the filename formatter.
        voice.type=MessageObject.TYPE_FILE;
        voice.filename="voice.ogg";
        ensure(ctl.getDetailedAttachmentPreview()==null);
        ctl.message=new MessageObject(13,null);
        ctl.message.filename="Договор\u202e.pdf";
        ctl.message.type=MessageObject.TYPE_FILE;
        ensure("PDF · Договор .pdf".contentEquals(ctl.getDetailedAttachmentPreview()));
        ctl.caption=new MessageObject(14,"caption preserved");
        ensure(ctl.getDetailedAttachmentPreview()==null);
        ensure(!FolderPreview.key(42,1).equals(FolderPreview.key(43,1)));
        ensure(!FolderPreview.key(42,1).equals(FolderPreview.key(42,2)));
    }
}
""".replace("SEARCH_PRODUCTION", production).replace("PREVIEW_PRODUCTION", preview))
    sources = [HELPERS / name for name in ("LoadedMessageMatcher.java", "FolderPreview.java")]
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(tmp_path), *map(str, sources), str(runner)], check=True)
    subprocess.run(["java", "-cp", str(tmp_path), "SearchPreview"], check=True)


def test_entry_wiring_and_scope():
    media = MEDIA.read_text()
    chat = (UI / "ChatActivity.java").read_text()
    dialogs = (UI / "DialogsActivity.java").read_text()
    adapter = (UI / "Adapters/DialogsAdapter.java").read_text()
    cell = (UI / "Cells/DialogCell.java").read_text()
    prefs = (HELPERS / "FolderPreviewSettings.java").read_text()
    fallback_guard = extract(media, "if (loadedSnapshot != null && !loadedSnapshot.isEmpty()\n", "findHeartGramLoadedMatches(loadedSnapshot")
    assert "res.messages.isEmpty()" in fallback_guard and "res.count == 0" in fallback_guard
    assert "setHeartGramSearchSnapshot(" in chat and "hasHeartGramSearchResults(classGuid)" in chat
    assert "NotificationCenter.messagesReadContent" in dialogs and "FolderPreviewSettings.toggle(currentAccount, previewFolder)" in dialogs
    assert "FolderPreviewSettings.isDetailed(currentAccount" in adapter
    assert "cell.setDialog(dialog, dialogsType, folderId, detailedPreview)" in adapter
    formatter = extract(cell, "    public SpannableStringBuilder getMessageStringFormatted(", "\n    }")
    assert "CharSequence msgText = message != null ? message.messageText : null;" in formatter
    assert "if (detail != null)" in formatter and "innerMessage = msgText.toString();" in formatter
    assert 'messageString.append(detail == null ? message.messageText : detail);' in cell
    assert 'if (message.isOut() && draftMessage == null && showChecks' in cell
    assert "lastPreviewContentUnread" not in cell
    assert '"heartgram_folder_preview"' in prefs and '"folder_rich_previews", false' in prefs
    res = Path("TMessagesProj/src/main/res")
    for lang in ("values", "values-ru"):
        root = ElementTree.parse(res / lang / "hg4_search_strings.xml").getroot()
        assert root.find("./string[@name='HG4SearchLoadedOnly']") is not None
        assert not any(node.attrib["name"].startswith("HG4Voice") for node in root.findall("./string"))


def test_explicit_search_alternatives(tmp_path):
    runner = tmp_path / "SearchAlternatives.java"
    runner.write_text(r"""
import java.util.Objects;
import app.heartgram.search.LoadedMessageMatcher;
class SearchAlternatives {
    static void expect(String input, String expected) {
        String actual = LoadedMessageMatcher.alternative(input);
        if (!Objects.equals(actual, expected)) throw new AssertionError(input + ": " + actual);
    }
    public static void main(String[] args) {
        expect("партнёрами", "партнерами");
        expect("партнерами", "партнер");
        expect("документами", "документ");
        expect("прогулками", "прогулка");
        expect("файлами", "файл");
        expect("ёлками", "елками");
        expect("ёлка", "елка");
        expect("отчётами", "отчетами");
        for (String query : new String[]{null, "", "кот", "документ", "Прогулками", "паролями",
                "токенами", "документами ", "документами!", "@документами", "#документами",
                "к документами", "https://документами", "документами22", "дoкументами",
                "документами\u200b", "123456", "ёлочкин", "неизвестно"}) {
            expect(query, null);
        }
    }
}
""")
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(tmp_path),
                    str(HELPERS / "LoadedMessageMatcher.java"), str(runner)], check=True)
    subprocess.run(["java", "-cp", str(tmp_path), "SearchAlternatives"], check=True)


def test_miss_action_requires_confirmation_and_fresh_scope(tmp_path):
    chat = (UI / "ChatActivity.java").read_text()
    media = MEDIA.read_text()
    offer = extract(chat, "    private int heartGramSearchAlternativeRequest()", "    private void updateSearchCountText()")
    request = extract(media, "    public int heartGramAlternativeRequest(", "    public String getLastSearchQuery()")
    assert "else if (showingSearchAlternative) offerHeartGramSearchAlternative()" in chat
    assert "searchLastCount > 0 || alternate" in chat
    assert "if (showingSearchAlternative && !TextUtils.equals(searchingQuery, editText.getText()))" in chat
    assert "sendRequest(" not in offer and "searchMessagesInChat(" not in offer
    # Compile the actual confirmation path with only the native search field/dialog replaced.
    runner = tmp_path / "SearchMiss.java"
    runner.write_text(r"""
import java.util.*;
import app.heartgram.search.LoadedMessageMatcher;
class SearchMiss {
    int currentAccount=1, classGuid=3, chatMode=0, MODE_DEFAULT=0, searchLastCount;
    boolean searching=true, paused, searchingForUser, searchingFiltered, protectedChat, secret, feed, preview;
    Object searchingUserMessages, searchingChatMessages, searchingReaction, searchingType, searchingHashtag;
    Object themeDelegate, parent=this;
    String searchingQuery="документами";
    long dialog_id=42, threadMessageId=5, user=11;
    int heartGramEmptyRequest=7, lastReqId=7, lastGuid=3, sends;
    long lastDialogId=42, lastReplyMessageId=5;
    String lastSearchQuery=searchingQuery;
    ArrayList<Object> searchResultMessages=new ArrayList<>();
    static class UserConfig { static int selectedAccount=1; }
    static class HeartGramPrefs {
        static boolean on=true;
        static HeartGramPrefs prefs(){return new HeartGramPrefs();}
        boolean getBoolean(String key,boolean fallback){assert !fallback;return on;}
    }
    static class TextUtils {static boolean equals(CharSequence a,CharSequence b) {return Objects.equals(a,b);}}
    static class HeartGramLabels {static String tr(String ru,String en){return ru;}}
    static class R {static class string {static int Cancel=1, Search=2;}}
    String getString(int n){return String.valueOf(n);}
    Object getParentActivity(){return parent;}
    SearchMiss getMediaDataController(){return this;}
    SearchMiss getUserConfig(){return this;}
    long getClientUserId(){return user;}
    boolean isInPreviewMode(){return preview;}
    boolean isSecretChat(){return secret;}
    boolean isPeerNoForwards(){return protectedChat;}
    boolean isFeedSearch(){return feed;}
    class Item {
        String field=searchingQuery;
        Item getSearchField(){return this;}
        String getText(){return field;}
        void setSearchFieldText(String s,boolean b){field=s;}
        void onSearchPressed(){sends++;searchingQuery=field;}
    }
    Item searchItem=new Item();
    interface Click { void run(Object d,int w); }
    static class AlertDialog {
        static class Builder {
            Click positive;
            String message;
            Builder(Object p,Object t){}
            Builder setTitle(String s){return this;}
            Builder setMessage(String s){message=s;return this;}
            Builder setNegativeButton(String s,Click c){return this;}
            Builder setPositiveButton(String s,Click c){positive=c;return this;}
            Builder create(){return this;}
        }
    }
    AlertDialog.Builder active;
    void showDialog(AlertDialog.Builder b){active=b;}
    OFFER
    REQUEST
    static void ensure(boolean b){if(!b)throw new AssertionError();}
    void confirm(){active.positive.run(null,1);}
    public static void main(String[] args) {
        var ctl=new SearchMiss();
        ctl.offerHeartGramSearchAlternative();
        ensure(ctl.active.message.contains("«документ»") && ctl.active.message.contains("Telegram"));
        ensure(ctl.sends==0 && ctl.searchItem.field.equals("документами"));
        ctl.confirm();
        ctl.confirm();
        ensure(ctl.sends==1 && ctl.searchingQuery.equals("документ"));
        for(int i=0;i<20;i++) {
            var c=new SearchMiss();
            c.offerHeartGramSearchAlternative();
            ensure(c.active!=null && c.sends==0);
            switch(i){
                case 0 -> c.classGuid++;
                case 1 -> c.dialog_id++;
                case 2 -> c.threadMessageId++;
                case 3 -> c.user++;
                case 4 -> c.lastReqId++;
                case 5 -> c.searchItem.field="новый";
                case 6 -> c.paused=true;
                case 7 -> c.protectedChat=true;
                case 8 -> c.secret=true;
                case 9 -> c.heartGramEmptyRequest=0;
                case 10 -> c.searchingType=new Object();
                case 11 -> c.searchResultMessages.add(new Object());
                case 12 -> c.searchingUserMessages=new Object();
                case 13 -> UserConfig.selectedAccount=2;
                case 14 -> c.searching=false;
                case 15 -> c.searchLastCount=1;
                case 16 -> c.parent=null;
                case 17 -> c.heartGramEmptyRequest=++c.lastReqId;
                case 18 -> HeartGramPrefs.on=false;
                case 19 -> c.lastSearchQuery="прогулками";
            }
            String before=c.searchItem.field;
            c.confirm();
            if(c.sends!=0 || !c.searchItem.field.equals(before))throw new AssertionError("case: "+i);
            HeartGramPrefs.on=true;
            UserConfig.selectedAccount=1;
        }
        var unknown=new SearchMiss();
        unknown.searchingQuery=unknown.lastSearchQuery=unknown.searchItem.field="паролями";
        unknown.offerHeartGramSearchAlternative();
        ensure(unknown.active==null && unknown.sends==0);
    }
}
""".replace("OFFER", offer.replace("app.heartgram.search.", "").replace("app.heartgram.", ""))
    .replace("REQUEST", request))
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(tmp_path),
                    str(HELPERS / "LoadedMessageMatcher.java"), str(runner)], check=True, timeout=30)
    subprocess.run(["java", "-cp", str(tmp_path), "SearchMiss"], check=True, timeout=15)
