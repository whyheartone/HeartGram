"""Exercise the HeartGram badge snapshot and numeric ID path without Android."""
import subprocess
from pathlib import Path

SOURCE = Path("TMessagesProj/src/main/java/app/heartgram/badges/HeartGramBadges.java")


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
