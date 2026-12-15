package app.heartgram.player;

import android.util.AtomicFile;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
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
    record Mark(String id, long dialog, long channel, int message, long document, int second, String name) {
        boolean matches(Scope scope) {
            return dialog == scope.dialog && channel == scope.channel && message == scope.message && document == scope.document;
        }
    }

    private VoiceBookmarkStore() {}

    private static AtomicFile file(int account) {
        return new AtomicFile(new File(ApplicationLoader.applicationContext.getNoBackupFilesDir(), "hg_voice_marks_" + account + ".json"));
    }

    private static List<Mark> read(int account, long user) throws IOException, JSONException {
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
                    item.getInt("message"), item.getLong("document"), item.getInt("second"), item.getString("name")));
        }
        return result;
    }

    private static void write(int account, long user, List<Mark> marks) throws IOException, JSONException {
        AtomicFile file = file(account);
        if (marks.isEmpty()) {
            file.delete();
            return;
        }
        JSONArray array = new JSONArray();
        for (Mark mark : marks) {
            array.put(new JSONObject().put("id", mark.id).put("dialog", mark.dialog).put("channel", mark.channel)
                    .put("message", mark.message).put("document", mark.document).put("second", mark.second).put("name", mark.name));
        }
        byte[] bytes = new JSONObject().put("user", user).put("marks", array).toString().getBytes(StandardCharsets.UTF_8);
        FileOutputStream stream = file.startWrite();
        try {
            stream.write(bytes);
            file.finishWrite(stream);
        } catch (IOException error) {
            file.failWrite(stream);
            throw error;
        }
    }

    static synchronized List<Mark> list(Scope scope) throws IOException, JSONException {
        List<Mark> marks = read(scope.account, scope.user);
        marks.removeIf(mark -> !mark.matches(scope));
        marks.sort(Comparator.comparingInt(Mark::second));
        return marks;
    }

    /** Returns false for a full store or a stale rename/delete. */
    static synchronized boolean change(Scope scope, String id, int second, String name) throws IOException, JSONException {
        List<Mark> marks = read(scope.account, scope.user);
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
            if (name.isEmpty() || name.length() > MAX_NAME || second < 0
                    || marks.size() >= MAX_PER_ACCOUNT || count >= MAX_PER_MESSAGE) return false;
            marks.add(new Mark(id == null ? UUID.randomUUID().toString() : id, scope.dialog,
                    scope.channel, scope.message, scope.document, second, name));
        }
        write(scope.account, scope.user, marks);
        return true;
    }

    static synchronized void removeDeleted(int account, long user, long channel, List<Integer> ids, Long dialog) {
        try {
            List<Mark> marks = read(account, user);
            if (marks.removeIf(mark -> dialog != null ? mark.dialog == dialog
                    : mark.channel == channel && ids.contains(mark.message))) write(account, user, marks);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    static synchronized void eraseAccount(int account) {
        file(account).delete();
    }
}
