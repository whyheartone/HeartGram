"""Run the actual DAO queries on a disposable two-account SQLite database."""
import ast
import re
import sqlite3

from test_hg4_websupport import JAVA, run_java

AYU = JAVA / "com/radolyn/ayugram"


def query(dao, method):
    java = (AYU / ("database/dao/" + dao + "MessageDao.java")).read_text(encoding="utf-8")
    match = re.search(r'@Query\(((?:"[^"]*"|\s|\+)+)\)\s+[\w<>]+ ' + method + r'\(', java)
    assert match, method
    return "".join(ast.literal_eval(s) for s in re.findall(r'"[^"]*"', match.group(1)))


def test_user_scoped_history_clear():
    db = sqlite3.connect(":memory:")
    db.execute("CREATE TABLE deletedmessagereaction (deletedMessageId INTEGER)")
    db.executemany("INSERT INTO deletedmessagereaction VALUES (?)", [(1,), (3,), (4,), (5,)])
    for table in ("deletedmessage", "editedmessage"):
        db.execute(f"CREATE TABLE {table} (fakeId INTEGER PRIMARY KEY, userId INTEGER, dialogId INTEGER, messageId INTEGER, mediaPath TEXT, hqThumbPath TEXT)")
        db.executemany(f"INSERT INTO {table} (userId, dialogId, messageId, mediaPath) VALUES (?,?,?,?)", [
            (1, -999, 44, "shared"), (1, -999, 45, "private"), (2, -999, 44, "shared"),
            (1, -888, 44, "migrated"), (2, -888, 44, "second"), (1, -777, 45, "unrelated")])
    args = dict(userId=1, dialogId=-999, messageIds=44)
    db.execute("UPDATE editedmessage SET hqThumbPath = 'preview' WHERE fakeId IN (1, 3)")
    assert set(db.execute(query("Deleted", "mediaPathsForDialog"), args)) == {
        (None,), ("private",), ("shared",), ("preview",)}
    with db:
        db.execute(query("Edited", "deleteByDialogIdAndMessageIds"), args)
        assert list(db.execute("SELECT userId FROM editedmessage WHERE dialogId=-999 AND messageId=44")) == [(2,)]
        for dialog in [-999, -888]:
            db.execute(query("Deleted", "deleteDialogReactions"), dict(userId=1, dialogId=dialog))
            for dao in ("Deleted", "Edited"):
                db.execute(query(dao, "deleteDialog"), dict(userId=1, dialogId=dialog))
    for table in ("deletedmessage", "editedmessage"):
        assert set(db.execute(f"SELECT userId,mediaPath FROM {table}")) == {
            (2, "shared"), (2, "second"), (1, "unrelated")}
    assert set(db.execute("SELECT * FROM deletedmessagereaction")) == {(3,), (5,)}
    references = query("Deleted", "referencedMediaPaths")
    assert list(db.execute(references, {"paths": "preview"})) == [("preview",)]
    db.execute("DELETE FROM deletedmessage WHERE mediaPath='shared'")
    assert list(db.execute(references, {"paths": "shared"})) == [("shared",)]
    assert not list(db.execute(references, {"paths": "private"}))
    assert not list(db.execute(references, {"paths": "migrated"}))
    db.close()


def test_shared_and_non_history_media_survive(tmp_path):
    run_java(tmp_path, [AYU / "messages/HistoryAttachments.java"], {
        "com.radolyn.ayugram.database.dao.DeletedMessageDao": """
            import java.util.*;
            public interface DeletedMessageDao { List<String> referencedMediaPaths(List<String> batch); }
        """,
    }, """
        import java.io.*;
        import java.nio.file.*;
        import java.util.*;
        public class MediaCheck {
            static void check(boolean b){ if(!b) throw new AssertionError(); }
            public static void main(String[] args) throws Exception {
                var root = Files.createDirectory(Path.of(args[0], "saved"));
                var nested = Files.createDirectory(root.resolve("nested"));
                var retained = Files.createFile(root.resolve("retained"));
                var hidden = Files.createFile(root.resolve(".nomedia"));
                var privateFile = Files.createFile(root.resolve("private"));
                var outside = Files.createFile(root.getParent().resolve("outside"));
                var nestedFile = Files.createFile(nested.resolve("nested-file"));
                var names = new ArrayList<String>(Arrays.asList(null, "", retained.toString(),
                    privateFile.toString(), hidden.toString(), outside.toString(), nestedFile.toString(),
                    privateFile.toString(), root.resolve("../outside").toString()));
                for(int i=0;i<805;i++) names.add("absent"+i);
                int[] batches = {0};
                HistoryAttachments.removeUnused(batch -> {
                    check(batch.size() <= 200); batches[0]++;
                    return batch.contains(retained.toString()) ? List.of(retained.toString()) : List.of();
                }, names, root.toFile());
                check(batches[0]==5);
                check(Files.exists(retained) && Files.exists(hidden) && Files.exists(outside));
                check(Files.exists(nestedFile) && !Files.exists(privateFile));
            }
        }
        """, "com.radolyn.ayugram.messages.MediaCheck", (str(tmp_path),))


def test_history_io_order_failure_isolated_and_nonblocking(tmp_path):
    run_java(tmp_path, [AYU / "messages/AyuHistoryIo.java"], {
        "org.telegram.messenger.FileLog": """public class FileLog {
            public static int errors;
            public static void e(String message,Throwable t){errors++;}
        }"""
    }, """
        import java.util.*;
        import java.util.concurrent.*;
        import org.telegram.messenger.FileLog;
        public class IoCheck {
            public static void main(String[] args) throws Exception {
                var f = AyuHistoryIo.class.getDeclaredField("WORKER");
                f.setAccessible(true);
                var worker = (ExecutorService)f.get(null);
                var log = new ArrayList<Integer>();
                var start = new CountDownLatch(1);
                var end = new CountDownLatch(1);
                try {
                    AyuHistoryIo.post(() -> {
                        try { if(!start.await(1,TimeUnit.SECONDS)) throw new IllegalStateException(); }
                        catch(InterruptedException ex){throw new RuntimeException(ex);}
                        log.add(1);
                    });
                    AyuHistoryIo.post(() -> {throw new IllegalStateException("fixture");});
                    AyuHistoryIo.post(() -> {log.add(2); end.countDown();});
                    start.countDown();
                    if(!end.await(3,TimeUnit.SECONDS) || !List.of(1,2).equals(log) || FileLog.errors!=1)
                        throw new AssertionError(log);
                } finally {
                    worker.shutdownNow();
                }
            }
        }
        """, "com.radolyn.ayugram.messages.IoCheck")
