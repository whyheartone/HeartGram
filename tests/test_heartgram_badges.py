"""Exercise the HeartGram badge snapshot and numeric ID path without Android."""
import subprocess
from pathlib import Path

from test_hg4_visuals import run_fixture

SOURCE = Path("TMessagesProj/src/main/java/app/heartgram/badges/HeartGramBadges.java")


def test_badges_only_poll_in_foreground_and_manual_edits_still_refresh(tmp_path):
    source = SOURCE.read_text(encoding="utf-8")

    def section(start, end):
        begin = source.index(start)
        return source[begin:source.index(end, begin)]

    run_fixture(tmp_path, """
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
class Fixture {
    static int calls;
    static long now, due;
    static boolean fail;
    static final long REFRESH_MINUTES=30;
    static String etag="test", TAG="";
    static class SystemClock {static long elapsedRealtime(){return now;}}
    static class ForegroundDetector {
        interface Listener {void onBecameForeground();void onBecameBackground();}
    }
    static class Log {static void w(String tag,String message){}}
    static class Executor extends ArrayDeque<Runnable>{void execute(Runnable r){add(r);}}
    static Executor executor=new Executor();
    static class AndroidUtilities {
        static Runnable pending;
        static void cancelRunOnUIThread(Runnable r){if(pending==r)pending=null;}
        static void runOnUIThread(Runnable r,long ms){assert pending==null;pending=r;due=now+ms;}
        static void runOnUIThread(Runnable r){runOnUIThread(r,0);}
        static void fire(){Runnable r=pending;pending=null;now=due;r.run();}
    }
    static void refresh() {calls++;if(fail)throw new RuntimeException();}
""" + section("    private static volatile long nextRefreshAt", "    private static final String CACHE_KEY")
        + section("    public static void refreshNow()", "\n    }") + "\n    }"
        + section("    private static void refreshSafely()", "    private static void refresh()") + """
    public static void main(String[] args) {
        var refresh=new PeriodicRefresh();
        refresh.onBecameForeground();refresh.onBecameForeground();
        assert due==3000;
        now=1000;
        refresh.onBecameBackground();
        assert AndroidUtilities.pending==null;
        refresh.onBecameForeground();
        assert due==3000;
        AndroidUtilities.fire();
        refresh.onBecameBackground();
        executor.remove().run();
        AndroidUtilities.fire();
        assert calls==0 && AndroidUtilities.pending==null;
        now=4000;
        refresh.onBecameForeground(); AndroidUtilities.fire();
        executor.remove().run();
        refresh.onBecameBackground(); refresh.onBecameForeground();
        AndroidUtilities.fire();
        assert calls==1 && due==1804000;
        now=8000;
        refreshNow(); executor.remove().run();
        assert calls==2 && etag.isEmpty();
        AndroidUtilities.fire(); executor.remove().run(); AndroidUtilities.fire();
        assert calls==2 && due==1808000;
        refresh.onBecameBackground();
        now=4_000_000;
        assert AndroidUtilities.pending==null && executor.isEmpty();
        refresh.onBecameForeground(); assert due==now;
        fail=true;
        AndroidUtilities.fire(); executor.remove().run(); AndroidUtilities.fire();
        assert calls==3 && due==now+1800000;
    }
}
""")


def test_badge_snapshot_reload_and_invalid_document(tmp_path):
    source = SOURCE.read_text()

    def section(start, end):
        offset = source.index(start)
        return source[offset:source.index(end, offset)]

    java = """
import java.util.*;
import java.util.regex.Pattern;

class BadgeSnapshotTest {
    """ + section("private static final Pattern DOCUMENT_REF", "private static final Pattern PACK_REF") + """
    """ + section("private static final class Snapshot", "public static boolean isCustomEmoji") + """
    private static volatile Snapshot snapshot = Snapshot.EMPTY;

    private static void publish(Snapshot s) {
        """ + section("s.badgeEmojiRefs.addAll", "JSONObject secret =") + """
        snapshot = s;
    }

    """ + section("private static String kindOf", "private static String emojiRef") + """
    """ + section("static long numericDocument", "Long cached = packDocuments") + """
        throw new AssertionError("Unexpected pack lookup");
    }

    public static void main(String[] args) {
        Snapshot first = new Snapshot();
        first.emoji.put("supporter", "10001");
        first.customEmoji.put(2L, "10002");
        first.customEmoji.put(3L, "10002");
        first.supporters.addAll(Arrays.asList(1L, 2L, 3L, 1L));
        first.official.addAll(Arrays.asList(2L, 3L));
        first.owners.add(3L);
        publish(first);
        if (first.supporters.size() != 3 || !kindOf(first, 1).equals("supporter")
                || !kindOf(first, 2).equals("official") || !kindOf(first, 3).equals("developer")
                || !kindOf(first, 4).equals("client")) throw new AssertionError("Role priority");
        if (!isBadgeDocument(10001) || !isBadgeDocument(10002)
                || isBadgeDocument(10003) || isBadgeDocument(0)) throw new AssertionError("Lookup");
        publish(new Snapshot());
        if (isBadgeDocument(10001) || isBadgeDocument(10002)) throw new AssertionError("Stale badge");
        if (numericDocument(null) != 0 || numericDocument("name/2") != 0 || numericDocument("10001") != 10001
                || numericDocument("9223372036854775808") != 0) throw new AssertionError("Editor range");
        if (documentId("9223372036854775808") != 0 || documentId("99999999999999999999") != 0
                || documentId("9223372036854775807") != Long.MAX_VALUE
                || documentId("10001") != 10001) throw new AssertionError("Document range");
    }
}
"""
    path = tmp_path / "BadgeSnapshotTest.java"
    path.write_text(java)
    subprocess.run(["javac", "-encoding", "UTF-8", str(path)], check=True)
    subprocess.run(["java", "-cp", str(tmp_path), "BadgeSnapshotTest"], check=True)


def test_badge_pack_debounce_timeout_and_account_changes(tmp_path):
    badges = SOURCE.read_text()
    api = SOURCE.with_name("HeartGramApi.java").read_text()
    assert api.count("UserConfig.selectedAccount") == 1
    assert "if (retryMissingPacks) rebuild();" in badges
    java = """
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BiConsumer;
import java.util.regex.*;

class BadgeLifecycle {
    static class UserConfig {
        static int selectedAccount;
        static UserConfig[] users = {new UserConfig(101), new UserConfig(202)};
        long id;
        UserConfig(long uid) { id = uid; }
        static UserConfig getInstance(int index) { return users[index]; }
        long getClientUserId() { return id; }
    }
    static class Context {
        static final int MODE_PRIVATE = 0;
        SharedPreferences store = new SharedPreferences();
        Context getApplicationContext() { return this; }
        SharedPreferences getSharedPreferences(String name, int flag) { return store; }
    }
    static class SharedPreferences {
        Map<String, String> data = new HashMap<>();
        SharedPreferences edit() { return this; }
        String getString(String key, String def) { return data.getOrDefault(key, def); }
        SharedPreferences putString(String key, String s) { data.put(key, s); return this; }
        SharedPreferences remove(String key) { data.remove(key); return this; }
        void apply() {}
    }
    static class HeartGramApi {
        static String PREFS = "test";
        """ + api[api.index("final int account;"):api.index("static boolean configured()")] + """
        """ + api[api.index("private static SharedPreferences prefs"):api.index("static String hwid")] + """
    }
    static class TLRPC {
        static class TL_messages_getStickerSet { Object stickerset; int hash; }
        static class TL_inputStickerSetShortName { String short_name; }
        static class Document { long id; Document(long x) { id=x; } }
        static class messages_StickerSet {
            List<Document> documents;
            messages_StickerSet(long value) { documents=List.of(new Document(value)); }
        }
    }
    static List<BiConsumer<Object, Object>> callbacks = new ArrayList<>();
    static class ConnectionsManager {
        static ConnectionsManager getInstance(int account) { return new ConnectionsManager(); }
        void sendRequest(Object req, BiConsumer<Object, Object> cb) { callbacks.add(cb); }
    }
    static ArrayDeque<Runnable> batches = new ArrayDeque<>(), timeouts = new ArrayDeque<>();
    static class Timers {
        void schedule(Runnable r, int delay, TimeUnit unit) {
            if (unit == TimeUnit.MILLISECONDS && delay == 100) batches.add(r);
            else { assert unit == TimeUnit.SECONDS && delay == 90; timeouts.add(r); }
        }
    }
    static Timers executor = new Timers();
    static int rebuilds;
    static void rebuild() { rebuilds++; unresolvedPacks.clear(); }
    """ + badges[badges.index("private static final Pattern DOCUMENT_REF"):badges.index("private static final ScheduledExecutorService executor")] + """
    """ + badges[badges.index("private static final Map<String, Long> packDocuments"):badges.index("private HeartGramBadges()")] + """
    """ + badges[badges.index("static long numericDocument"):badges.index("private static void redraw()")] + """

    public static void main(String[] args) {
        unresolvedPacks.addAll(List.of("one/1", "two/1"));
        for (int i=0; i<100; i++) assert documentId("one/1")==0;
        assert documentId("two/1")==0 && callbacks.size()==2;
        callbacks.get(0).accept(new TLRPC.messages_StickerSet(12345), null);
        callbacks.get(1).accept(new TLRPC.messages_StickerSet(56789), null);
        assert batches.size()==1;
        batches.remove().run();
        assert rebuilds==1 && documentId("one/1")==12345 && documentId("two/1")==56789;
        unresolvedPacks.add("old/1");
        assert documentId("old/1")==0;
        callbacks.get(2).accept(new TLRPC.messages_StickerSet(76543), null);
        unresolvedPacks.clear(); // a new snapshot no longer needs it
        batches.remove().run();
        assert rebuilds==1;
        unresolvedPacks.add("slow/1");
        assert documentId("slow/1")==0;
        callbacks.get(3).accept(null, new Object());
        while (!timeouts.isEmpty()) timeouts.remove().run();
        assert batches.isEmpty() && rebuilds==1 && retryMissingPacks;
        assert documentId("slow/1")==0 && callbacks.size()==5;
        callbacks.get(3).accept(new TLRPC.messages_StickerSet(99999), null);
        assert documentId("slow/1")==0 && batches.isEmpty();
        callbacks.get(4).accept(new TLRPC.messages_StickerSet(66666), null);
        batches.remove().run();
        assert rebuilds==2 && documentId("slow/1")==66666;

        Context app=new Context();
        HeartGramApi first=new HeartGramApi(app, 0);
        first.saveToken("old");
        UserConfig.selectedAccount=1;
        HeartGramApi other=new HeartGramApi(app, 1);
        other.saveToken("new");
        first.saveToken("stale");
        first.clearToken("old");
        assert first.token()==null && other.token().equals("new");
        UserConfig.selectedAccount=0;
        assert first.token().equals("old");
        first.saveToken("latest");
        first.clearToken("old");
        assert first.token().equals("latest");
        UserConfig.users[0].id=303;
        assert !first.isCurrent() && first.token()==null;
        first.saveToken("wrong");
        HeartGramApi replacement=new HeartGramApi(app, 0);
        assert replacement.isCurrent() && replacement.token()==null;
        replacement.saveToken("fresh");
        replacement.clearToken("fresh");
        assert replacement.token()==null && app.store.data.size()==2;
    }
}
"""
    path = tmp_path / "BadgeLifecycle.java"
    path.write_text(java)
    subprocess.run(["javac", "-encoding", "UTF-8", str(path)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "BadgeLifecycle"], check=True)


def test_badge_caption_round_trip_and_tier_default(tmp_path):
    from test_hg4_visuals import run_fixture

    source = SOURCE.with_name("HeartGramMarkup.java").read_text(encoding="utf-8")
    pattern = source[source.index("    private static final Pattern TOKEN"):source.index("    private HeartGramMarkup()")]
    codec = source[source.index("    static String encodeCaption"):source.index("    public static CharSequence render")]
    run_fixture(tmp_path, r"""
import java.util.regex.*;
class Fixture {
    static class JSONObject {
        String value;
        JSONObject(String value) { this.value = value; }
        boolean isNull(String key) { return value == null; }
        String optString(String key) { return String.valueOf(value); }
    }
    PATTERN
    CODEC
    public static void main(String[] args) {
        String raw="**Первая\nвторая**\n\n[Проект](https://example.org)\n@user1";
        String payload=encodeCaption(raw.replace("\n", "\r\n"));
        assert payload.length()==raw.length();
        // Existing API turns CR/LF into spaces before returning the saved caption.
        String stored=payload.replaceAll("\\r?\\n"," ");
        String caption=readCaption(new JSONObject(stored));
        assert raw.equals(caption);
        assert decodeCaption(stored).equals(caption);
        assert decodeCaption("a\u2029b\u2028\u2028c").equals("a\nb\n\nc");
        assert encodeCaption("a\u2029b").equals("a\u2028b");
        Matcher matcher=TOKEN.matcher(caption);
        assert matcher.find() && matcher.group(1).equals("Первая\nвторая");
        assert matcher.find() && matcher.group(2).equals("Проект");
        assert matcher.find() && matcher.group(4).equals("user1");
        assert encodeCaption(" \n \n ").isEmpty();
        assert readCaption(null).isEmpty();
        assert readCaption(new JSONObject(null)).isEmpty();
        assert readCaption(new JSONObject("null")).equals("null");
        assert readCaption(new JSONObject("a\\nb")).equals("a\\nb");
    }
}
""".replace("PATTERN", pattern).replace("CODEC", codec))


def test_official_chat_buttons_and_hidden_defaults(tmp_path):
    import os
    import pytest

    jar = os.environ.get("HG_TEST_JSON_JAR")
    if not jar:
        pytest.skip("Host org.json jar required")
    source = SOURCE.read_text(encoding="utf-8")

    def part(start, end):
        i = source.index(start)
        return source[i:source.index(end, i)]

    code = """
import java.util.*;
import org.json.*;
class Fixture {
    static class HeartGramLabels {static String tr(String ru, String en) {return ru;}}
    static class TLObject {}
    static class TLRPC {
        static class User extends TLObject {long id;}
        static class Chat extends TLObject {long id;}
    }
    static class Info {boolean owner; String kind, text;}
    static class HeartGramBadgeSheet {
        static boolean opensSupport(Object f, TLObject peer, Info info) {return false;}
        static boolean show(Object f, TLObject peer) {return true;}
    }
    static Snapshot snapshot = new Snapshot();
    SNAPSHOT
    BUTTONS
    IDS
    static void parse(JSONObject secret) {
        Snapshot s = snapshot;
        PARSE
    }
    static boolean opensCard(Object fragment, TLObject object, Info info) {
        ROUTE
        return false;
    }
    public static void main(String[] args) {
        JSONObject channel = new JSONObject().put("text","Канал").put("url","t.me/example");
        JSONObject skip = new JSONObject().put("url","https://example.org").put("show",false);
        JSONObject extras = new JSONObject()
            .put("45",new JSONObject().put("selfEdit",false))
            .put("46",new JSONObject().put("selfEdit",true))
            .put("47",new JSONObject().put("selfEdit","false"))
            .put("-1000000000042",new JSONObject().put("buttons",new JSONArray().put(channel).put(skip))
                .put("buttonUrl","t.me/example").put("hideDefaultButton",true))
            .put("-43",new JSONObject().put("buttonUrl","@example").put("project","Фото"))
            .put("-44",new JSONObject().put("buttons",new JSONArray().put(skip))
                .put("buttonUrl","@example").put("hideDefaultButton",true));
        parse(new JSONObject().put("extras",extras).put("buttons",new JSONObject()
            .put("official",new JSONObject().put("url","tg://resolve?domain=example"))));
        assert Boolean.FALSE.equals(snapshot.supporterEditing.get(45L));
        assert Boolean.TRUE.equals(snapshot.supporterEditing.get(46L));
        assert !snapshot.supporterEditing.containsKey(47L);
        TLRPC.Chat chat = new TLRPC.Chat();
        Info info = new Info();
        info.kind = "official";
        chat.id = 42;
        var actions = buttonsFor(chat,info);
        assert actions.size()==1 && actions.get(0)[0].equals("Канал");
        assert actions.get(0)[1].equals("https://t.me/example");
        assert opensCard(null,chat,info);
        chat.id = 43;
        actions = buttonsFor(chat,info);
        assert actions.size()==2 && actions.get(0)[0].equals("Фото") && actions.get(1)[0].equals("Открыть");
        chat.id = 44;
        assert buttonsFor(chat,info).isEmpty() && !opensCard(null,chat,info);
        info.text = "A" + (char)10 + "B";
        assert opensCard(null,chat,info);
        assert button("Bad","file:///tmp/x","Open")==null;
        assert button("Bad","https://x@example.com","Open")==null;
    }
}
"""
    code = code.replace("SNAPSHOT",part("private static final class Snapshot","public static boolean isBadgeDocument"))
    code = code.replace("BUTTONS",part("public static List<String[]> buttonsFor","public static Info infoFor"))
    code = code.replace("IDS",part("private static Long idOf","private static JSONObject unseal"))
    code = code.replace("PARSE",part("String open = HeartGramLabels.tr","JSONObject support ="))
    code = code.replace("ROUTE",part("if (HeartGramBadgeSheet.opensSupport", "TLRPC.Document document ="))
    fixture = tmp_path / "Fixture.java"
    fixture.write_text(code, encoding="utf-8")
    subprocess.run(["javac", "-encoding", "UTF-8", "-cp", jar, str(fixture)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path)+os.pathsep+jar, "Fixture"], check=True)


def test_badge_auto_login_distinguishes_network_from_device_binding(tmp_path):
    from test_hg4_visuals import run_fixture

    api = SOURCE.with_name("HeartGramApi.java").read_text(encoding="utf-8")
    editor = SOURCE.with_name("HeartGramEditor.java").read_text(encoding="utf-8")
    response = api[api.index("    static final class Response"):api.index("    // Bind every stage")]
    read = api[api.index("    void read("):api.index("    Response call(")]
    login = editor[editor.index("    private void authenticate("):editor.index("    private static EditText codeField")]
    run_fixture(tmp_path, """
import java.util.*;
import java.util.function.Consumer;
import java.util.concurrent.TimeUnit;

class Fixture {
    static class JSONObject {
        String body="";
        JSONObject() {}
        JSONObject(String s){body=s;}
        void put(String key,Object value) throws org.json.JSONException {}
        Object opt(String key){return body.equals("valid")?"token":null;}
        String optString(String key){return body;}
    }
    static class org {static class json {static class JSONException extends Exception {}}}
    static class Activity {}
    static class BaseFragment {Activity getParentActivity(){return new Activity();}}
    static class Build {static String MODEL="test";}
    static class R {static class raw {static int chats_infotip;}}
    static class TextUtils {static boolean isEmpty(String s){return s==null||s.isEmpty();}}
    static class Queue {
        Runnable pending;
        void execute(Runnable job){job.run();}
        void schedule(Runnable job,long ms,TimeUnit unit){assert pending==null; pending=job;}
        void flush(){Runnable job=pending; pending=null; if(job!=null)job.run();}
    }
    static class HeartGramApi {
        static Queue io=new Queue();
        long userId=1;
        boolean current=true;
        boolean isCurrent(){return current;}
        static String hwid(Activity a){return "stub";}
        String initData(JSONObject cfg){return "telegram";}
        String token;
        void saveToken(String s){token=s;}
        List<String> calls=new ArrayList<>();
        Deque<Response> replies=new ArrayDeque<>();
        Response call(String method,String path,String t,JSONObject body){
            calls.add(method+" "+path);return replies.remove();
        }
""" + response + read + """
    }
    HeartGramApi api=new HeartGramApi();
    String state="idle";
    void ui(Consumer<BaseFragment> action){action.accept(new BaseFragment());}
    void start(BaseFragment f){authenticate(f);}
    void load(BaseFragment f,String token){state="loaded";}
    void codeDialog(BaseFragment f,JSONObject d){state="code";}
    void keyDialog(BaseFragment f){throw new AssertionError("Unexpected key dialog");}
    static String tr(String ru,String en){return en;}
    void toast(String message){state=message;}
    static class BulletinFactory {
        static String button;
        static BulletinFactory of(BaseFragment f){return new BulletinFactory();}
        BulletinFactory createSimpleBulletin(int id,String text,String label,Runnable retry){button=label;return this;}
        BulletinFactory createErrorBulletin(String text){button=text;return this;}
        void show(){}
    }
""" + login + """
    Fixture reply(int code,String value){api.replies.add(new HeartGramApi.Response(code,value));return this;}
    void run(){BulletinFactory.button=null;start(new BaseFragment());HeartGramApi.io.flush();}
    public static void main(String[] args) {
        Fixture offline=new Fixture().reply(0,"").reply(0,"");
        offline.run();
        assert offline.api.calls.equals(Collections.nCopies(2,"GET /api/ext/auth/config"));
        assert "Retry".equals(BulletinFactory.button);
        Fixture recovered=new Fixture().reply(502,"").reply(200,"config").reply(200,"valid");
        recovered.run();
        assert "loaded".equals(recovered.state) && "token".equals(recovered.api.token);
        Fixture paused=new Fixture().reply(0,"");
        paused.start(new BaseFragment());
        paused.api.current=false;
        HeartGramApi.io.flush();
        assert paused.api.calls.size()==1 && paused.state.equals("idle");
        Fixture expired=new Fixture().reply(200,"config").reply(401,"").reply(200,"valid");
        expired.run();
        assert expired.state.equals("loaded") && expired.api.calls.get(2).endsWith("/device");
        Fixture linked=new Fixture().reply(503,"not_configured").reply(403,"not_bound");
        linked.run();
        assert linked.state.equals("code");
        Fixture limit=new Fixture().reply(429,"rate_limited");
        limit.run();
        assert BulletinFactory.button.contains("Too many");
        for (int code : new int[]{0,200,500}) {
            Fixture f=new Fixture().reply(200,"config").reply(401,"").reply(code,"");
            f.run();
            assert "Retry".equals(BulletinFactory.button) && f.api.calls.size()==3;
        }
    }
}
""")
