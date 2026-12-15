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
    """ + section("private static long documentId", "Long cached = packDocuments") + """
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
