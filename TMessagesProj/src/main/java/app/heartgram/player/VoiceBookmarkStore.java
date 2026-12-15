package app.heartgram.player;

import android.util.AtomicFile;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

/** Only local timestamps, identifiers and titles. No audio, cache copies, or backups. */
final class VoiceBookmarkStore {
    static final int MAX_PER_MESSAGE = 12;
    static final int MAX_PER_ACCOUNT = 256;
    static final int MAX_NAME = 80;

    record Scope(int account, long user, long dialog, long channel, int message, long document) {}
    record Mark(String id, long dialog, long channel, int message, long document, long timeMs, String name) {
        int second() { return (int) (timeMs / 1000); }
        boolean matches(Scope scope) {
            return dialog == scope.dialog && channel == scope.channel && message == scope.message && document == scope.document;
        }
    }

    private VoiceBookmarkStore() {}

    private static AtomicFile file(int account) {
        return new AtomicFile(new File(ApplicationLoader.applicationContext.getNoBackupFilesDir(), "hg_voice_marks_" + account + ".json"));
    }

    // Build the per-message index on load/change, not every time RecyclerView binds a voice.
    private static final class AccountMarks {
        final long user;
        final List<Mark> marks;
        final Map<Scope, List<Mark>> byVoice = new HashMap<>();

        AccountMarks(int account, long user, List<Mark> marks) {
            this.user = user;
            this.marks = marks;
            for (Mark m : marks) {
                Scope key = new Scope(account, user, m.dialog, m.channel, m.message, m.document);
                byVoice.computeIfAbsent(key, ignored -> new ArrayList<>()).add(m);
            }
            for (var entry : byVoice.entrySet()) {
                entry.getValue().sort(Comparator.comparingLong(Mark::timeMs));
                entry.setValue(Collections.unmodifiableList(entry.getValue()));
            }
        }
    }
    private static final Map<Integer, AccountMarks> CACHE = new HashMap<>();

    // All callers are synchronized; cache only one login identity per account slot.
    private static AccountMarks snapshot(int account, long user) throws IOException, JSONException {
        AccountMarks cached = CACHE.get(account);
        if (cached == null || cached.user != user) {
            cached = new AccountMarks(account, user, readDisk(account, user));
            CACHE.put(account, cached);
        }
        return cached;
    }

    private static List<Mark> readDisk(int account, long user) throws IOException, JSONException {
        List<Mark> result = new ArrayList<>();
        byte[] raw;
        try {
            raw = file(account).readFully();
        } catch (FileNotFoundException ignored) {
            return result;
        }
        JSONObject root = new JSONObject(new String(raw, StandardCharsets.UTF_8));
        if (root.getLong("user") != user) return result;
        JSONArray array = root.getJSONArray("marks");
        for (int i = 0; i < Math.min(array.length(), MAX_PER_ACCOUNT); i++) {
            JSONObject item = array.getJSONObject(i);
            result.add(new Mark(item.getString("id"), item.getLong("dialog"), item.getLong("channel"),
                    item.getInt("message"), item.getLong("document"), item.optLong("ms", item.optLong("second", 0) * 1000L), item.getString("name")));
        }
        return result;
    }

    private static void write(int account, long user, List<Mark> marks) throws IOException, JSONException {
        AtomicFile file = file(account);
        if (marks.isEmpty()) {
            file.delete();
            CACHE.put(account, new AccountMarks(account, user, Collections.emptyList()));
            return;
        }
        JSONArray array = new JSONArray();
        for (Mark mark : marks) {
            array.put(new JSONObject().put("id", mark.id).put("dialog", mark.dialog).put("channel", mark.channel)
                    .put("message", mark.message).put("document", mark.document).put("second", mark.second()).put("ms", mark.timeMs).put("name", mark.name));
        }
        byte[] bytes = new JSONObject().put("user", user).put("marks", array).toString().getBytes(StandardCharsets.UTF_8);
        FileOutputStream stream = file.startWrite();
        try {
            stream.write(bytes);
            file.finishWrite(stream);
            CACHE.put(account, new AccountMarks(account, user, marks));
        } catch (IOException error) {
            file.failWrite(stream);
            throw error;
        }
    }

    static synchronized List<Mark> list(Scope scope) throws IOException, JSONException {
        return snapshot(scope.account, scope.user).byVoice.getOrDefault(scope, Collections.emptyList());
    }

    /** Returns false for a full store or a stale rename/delete. */
    static synchronized boolean change(Scope scope, String id, int second, String name) throws IOException, JSONException {
        return changeAtMs(scope, id, second * 1000L, name);
    }

    static synchronized boolean changeAtMs(Scope scope, String id, long timeMs, String name) throws IOException, JSONException {
        List<Mark> marks = new ArrayList<>(snapshot(scope.account, scope.user).marks);
        boolean found = false;
        int count = 0;
        for (Iterator<Mark> it = marks.iterator(); it.hasNext();) {
            Mark mark = it.next();
            if (mark.dialog == scope.dialog && mark.message == scope.message && mark.document != scope.document) {
                it.remove(); // Media was replaced at this message ID.
            } else if (mark.matches(scope)) {
                if (mark.id.equals(id)) {
                    it.remove();
                    found = true;
                } else {
                    count++;
                }
            }
        }
        if (id != null && !found) return false;
        if (name != null) {
            name = name.trim();
            if (name.isEmpty() || name.length() > MAX_NAME || timeMs < 0
                    || marks.size() >= MAX_PER_ACCOUNT || count >= MAX_PER_MESSAGE) return false;
            marks.add(new Mark(id == null ? UUID.randomUUID().toString() : id, scope.dialog,
                    scope.channel, scope.message, scope.document, timeMs, name));
        }
        write(scope.account, scope.user, marks);
        return true;
    }

    static synchronized boolean removeDeleted(int account, long user, long channel, List<Integer> ids, Long dialog) {
        try {
            List<Mark> marks = new ArrayList<>(snapshot(account, user).marks);
            if (marks.removeIf(mark -> dialog != null ? mark.dialog == dialog
                    : mark.channel == channel && ids.contains(mark.message))) {
                write(account, user, marks);
                return true;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return false;
    }

    static synchronized void eraseAccount(int account) {
        CACHE.remove(account);
        file(account).delete();
    }
}
