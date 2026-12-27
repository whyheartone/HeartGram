"""Run shipped sleep timer/controller hooks and timestamp store with deterministic host stubs."""
import os
from pathlib import Path
import shutil
import subprocess
import xml.etree.ElementTree as ET

import pytest

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "TMessagesProj/src/main"
JAVA = MAIN / "java"
PLAYER = JAVA / "app/heartgram/player"
MC = JAVA / "org/telegram/messenger/MediaController.java"
TOOLS = ROOT.parent / "verify-tools"
JDK = TOOLS / "jbr/bin"


def run_java(tmp, sources, entry, extra=()):
    javac = str(JDK / "javac") if (JDK / "javac").exists() else shutil.which("javac")
    java = str(JDK / "java") if (JDK / "java").exists() else shutil.which("java")
    if not javac or not java:
        pytest.skip("Host JDK required")
    files = []
    for path, body in sources.items():
        dest = tmp / path
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_text(body)
        files.append(str(dest))
    cp = os.pathsep.join(map(str, (tmp, *extra)))
    subprocess.run([javac, "-classpath", cp, "-d", str(tmp), *files], check=True)
    subprocess.run([java, "-ea", "-classpath", cp, entry], check=True, cwd=tmp)


def test_music_timer_deadline_and_controller_wiring(tmp_path):
    source = MC.read_text()
    hooks = source.split("    private final app.heartgram.player.MusicSleepTimer", 1)[1]
    expired = hooks.index("    private void onMusicSleepTimerExpired()")
    hooks = "    private final app.heartgram.player.MusicSleepTimer" + hooks[:hooks.index("\n    }", expired) + 6]
    for path, factory in [
        ("com/exteragram/messenger/player/MusicPlayerSheet.java", "makeMenu(moreButton"),
        ("org/telegram/ui/Components/AudioPlayerAlert.java", "showMenuOptions(View v)"),
    ]:
        menu = (JAVA / path).read_text().split(factory, 1)[1]
        assert "MusicSleepTimerDialog.show(getContext()" in menu
        assert "messageObject.isMusic() && app.heartgram.player.MusicSleepTimer.enabled()" in menu
    assert "if (stopService) musicSleepTimer.cancel();" in source
    assert "musicSleepTimer.account() != messageObject.currentAccount" in source
    assert "musicSleepTimer.checkExpired();" in source.split("AUDIOFOCUS_GAIN", 1)[1]
    run_java(tmp_path, {
        "PlaybackDeadline.java": (PLAYER / "PlaybackDeadline.java").read_text(),
        "MusicSleepTimer.java": (PLAYER / "MusicSleepTimer.java").read_text(),
        "android/os/SystemClock.java": """
package android.os;
public class SystemClock { public static long now = 100; public static long elapsedRealtime(){return now;} }
""",
        "android/os/PowerManager.java": """
package android.os;
public class PowerManager {
    public static final int PARTIAL_WAKE_LOCK = 1;
    public static WakeLock latest;
    public static class WakeLock {
        public boolean held;
        public long timeout;
        public void acquire(long timeout) { assert !held; held = true; this.timeout = timeout; }
        public boolean isHeld() { return held; }
        public void release() { assert held; held = false; }
    }
    public WakeLock newWakeLock(int kind, String label) { return latest = new WakeLock(); }
}
""",
        "android/content/Context.java": """
package android.content;
public class Context {
    public static final String POWER_SERVICE = "power";
    public Object getSystemService(String service) { return new android.os.PowerManager(); }
}
""",
        "android/content/SharedPreferences.java": """
package android.content;
public class SharedPreferences {
    public interface OnSharedPreferenceChangeListener {
        void onSharedPreferenceChanged(SharedPreferences prefs, String key);
    }
    public Boolean value;
    public OnSharedPreferenceChangeListener listener;
    public boolean getBoolean(String key, boolean def) { return value == null ? def : value; }
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { listener = l; }
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { if (listener == l) listener = null; }
    public void disable(String key) { value = false; if (listener != null) listener.onSharedPreferenceChanged(this, key); }
}
""",
        "app/heartgram/HeartGramPrefs.java": """
package app.heartgram;
public class HeartGramPrefs {
    static final android.content.SharedPreferences prefs = new android.content.SharedPreferences();
    public static android.content.SharedPreferences prefs(){return prefs;}
}
""",
        "org/telegram/messenger/ApplicationLoader.java": """
package org.telegram.messenger;
public class ApplicationLoader { public static android.content.Context applicationContext = new android.content.Context(); }
""",
        "org/telegram/messenger/FileLog.java": """
package org.telegram.messenger;
public class FileLog { public static void e(Exception e) { throw new AssertionError(e); } }
""",
        "org/telegram/messenger/AndroidUtilities.java": """
package org.telegram.messenger;
public class AndroidUtilities {
    public static Runnable pending;
    public static long delay;
    public static void runOnUIThread(Runnable r, long delay) { assert pending == null; pending = r; AndroidUtilities.delay = delay; }
    public static void cancelRunOnUIThread(Runnable r) { if (pending == r) pending = null; }
    public static void run() { Runnable tick = pending; pending = null; tick.run(); }
}
""",
        "PlayerTest.java": """
import android.os.PowerManager;
import android.os.SystemClock;
import org.telegram.messenger.AndroidUtilities;
class PlayerTest {
    static class MessageObject {
        int currentAccount = 1;
        boolean isMusic() { return true; }
    }
    static class Controller {
        MessageObject playingMessageObject = new MessageObject();
        boolean isPaused, downloadingCurrentMessage, resumeAudioOnFocusGain = true, wasPlayingAudioBeforePause = true;
        int stops, pauses;
        void cleanupPlayer(boolean a, boolean b) { stops++; }
        boolean pauseMessage(MessageObject track, boolean fade) {
            assert track == playingMessageObject && !fade;
            pauses++; isPaused = true; return true;
        }
        HOOKS
    }
    public static void main(String[] args) {
        Controller c = new Controller();
        assert app.heartgram.player.MusicSleepTimer.enabled();
        app.heartgram.HeartGramPrefs.prefs().value = false;
        assert !c.startMusicSleepTimer(1, 5) && AndroidUtilities.pending == null;
        app.heartgram.HeartGramPrefs.prefs().value = null; // use the default for playback
        assert !c.startMusicSleepTimer(2, 5) && !c.startMusicSleepTimer(1, 0);
        assert c.startMusicSleepTimer(1, 5);
        assert AndroidUtilities.delay == 300000 && PowerManager.latest.held && PowerManager.latest.timeout == 301000;
        SystemClock.now += 40000;
        c.playingMessageObject = new MessageObject(); // next music track uses same deadline
        AndroidUtilities.run();
        assert c.musicSleepTimerRemaining(1) == 260000 && c.musicSleepTimerRemaining(2) == 0;
        c.cancelMusicSleepTimer(2);
        assert PowerManager.latest.held;
        c.musicSleepTimer.releaseWhenPaused();
        assert !PowerManager.latest.held;
        c.musicSleepTimer.holdWhilePlaying();
        assert PowerManager.latest.held && PowerManager.latest.timeout == 261000;
        SystemClock.now += 260000;
        AndroidUtilities.run();
        assert c.pauses == 1 && !c.resumeAudioOnFocusGain && !c.wasPlayingAudioBeforePause;
        assert !PowerManager.latest.held && c.musicSleepTimerRemaining(1) == 0 && AndroidUtilities.pending == null;
        assert c.startMusicSleepTimer(1, 15);
        c.cancelMusicSleepTimer(1);
        assert AndroidUtilities.pending == null;
        c.downloadingCurrentMessage = true;
        assert c.startMusicSleepTimer(1, 1);
        SystemClock.now += 60000;
        AndroidUtilities.run();
        assert c.stops == 1;
        assert c.startMusicSleepTimer(1, 1);
        app.heartgram.HeartGramPrefs.prefs().disable("player_sleep_timer_enabled");
        assert AndroidUtilities.pending == null && !c.startMusicSleepTimer(1, 1);
    }
}
""".replace("HOOKS", hooks),
    }, "PlayerTest")


def test_bookmark_store_and_voice_seek_entry(tmp_path):
    source = MC.read_text()
    voice = (PLAYER / "VoiceBookmarks.java").read_text()
    assert "VoiceBookmarks.canOpen(message)" in source
    editor = (PLAYER / "VoiceBookmarkEditor.java").read_text()
    assert "new VoiceBookmarkEditor(fragment, message, binding).show();" in voice
    assert "player.playVoiceBookmark(message, cursorMs)" in editor
    assert "audioPlayer.seekTo(bookmarkMs);" in source.split("audioPlayer.setStreamType", 1)[1]
    assert "downloadingVoiceBookmarkMs = bookmarkMs;" in source
    assert "playMessage(pending, false, bookmark);" in source
    assert "app.heartgram.player.VoiceBookmarks.clearAccount(account);" in source
    for guard in ("isVoiceOnce()", "isSecretMedia()", "isEphemeral()", "messageOwner.noforwards", "isPeerNoForwards"):
        assert guard in voice
    json_jar = os.environ.get("HG_TEST_JSON_JAR")
    candidates = ([Path(json_jar)] if json_jar else
                  list(TOOLS.glob("gradle-home/caches/modules-2/files-2.1/org.json/json/*/*/json-*.jar")))
    if not candidates:
        pytest.skip("Host org.json jar required for bookmark persistence test")
    run_java(tmp_path, {
        "VoiceBookmarkStore.java": (PLAYER / "VoiceBookmarkStore.java").read_text(),
        "android/util/AtomicFile.java": """
package android.util;
import java.io.*;
import java.nio.file.*;
public class AtomicFile {
    final File file;
    public static int reads;
    public AtomicFile(File file) { this.file = file; }
    public byte[] readFully() throws IOException {
        reads++;
        try (FileInputStream in = new FileInputStream(file)) { return in.readAllBytes(); }
    }
    public FileOutputStream startWrite() throws IOException { return new FileOutputStream(file + ".tmp"); }
    public void finishWrite(FileOutputStream s) throws IOException {
        s.close(); Files.move(Path.of(file + ".tmp"), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
    public void failWrite(FileOutputStream s) throws IOException { s.close(); new File(file + ".tmp").delete(); }
    public void delete() { file.delete(); new File(file + ".tmp").delete(); }
}
""",
        "org/telegram/messenger/ApplicationLoader.java": """
package org.telegram.messenger;
public class ApplicationLoader {
    public static ApplicationLoader applicationContext = new ApplicationLoader();
    public java.io.File getNoBackupFilesDir(){return new java.io.File(".");}
}
""",
        "org/telegram/messenger/FileLog.java": """
package org.telegram.messenger;
public class FileLog { public static void e(Exception e) { throw new AssertionError(e); } }
""",
        "StoreTest.java": """
package app.heartgram.player;
import java.util.List;
import java.nio.file.*;
import static app.heartgram.player.VoiceBookmarkStore.*;
class StoreTest {
    public static void main(String[] args) throws Exception {
        Scope s = new Scope(1, 900L, -50L, 50L, 10, 333L);
        Scope other = new Scope(2, 901L, -50L, 50L, 10, 333L);
        Scope reused = new Scope(1, 902L, -50L, 50L, 10, 333L);
        Scope replacement = new Scope(1, 900L, -50L, 50L, 10, 444L);
        Scope nextDialog = new Scope(1, 900L, -55L, 55L, 10, 333L);
        assert change(s, null, 13, "Здесь");
        assert change(s, null, 0, "Start");
        assert change(other, null, 4, "Other");
        assert change(nextDialog, null, 9, "Other chat");
        int readsAtBind = android.util.AtomicFile.reads;
        assert list(s).size() == 2 && list(s).get(0).second() == 0;
        var firstBind = list(s);
        for (int i = 0; i < 1000; i++) {
            assert list(s) == firstBind && list(nextDialog).size() == 1;
            assert list(replacement).isEmpty();
        }
        try {
            firstBind.clear();
            throw new AssertionError("caller mutated the snapshot");
        } catch (UnsupportedOperationException expected) {}
        assert android.util.AtomicFile.reads == readsAtBind; // scrolling same account stays in RAM
        assert list(reused).isEmpty();
        assert !change(s, "stale", 1, "stale");
        var mark = list(s).get(1);
        assert mark.timeMs() == 13000;
        assert changeAtMs(s, mark.id(), 13250, "Renamed");
        assert list(s).get(1).timeMs() == 13250 && list(s).get(1).second() == 13
                && list(s).get(1).name().equals("Renamed");
        assert list(s) != firstBind && firstBind.get(1).name().equals("Здесь");
        assert change(s, mark.id(), mark.second(), null);
        assert list(s).size() == 1;
        for (int i = 0; i < MAX_PER_MESSAGE - 1; i++) assert change(s, null, 1, "B");
        assert !change(s, null, 1, "Too many");
        String raw = Files.readString(Path.of("hg_voice_marks_1.json"));
        assert raw.contains("document") && raw.contains("second") && !raw.contains("attachPath");
        assert list(replacement).isEmpty(); // edited voice never reuses prior marks
        assert change(replacement, null, 2, "Replacement") && list(s).isEmpty();
        removeDeleted(1, 900L, 50L, List.of(10), null);
        assert list(replacement).isEmpty() && list(nextDialog).size() == 1 && list(other).size() == 1;
        removeDeleted(1, 900L, 0L, null, -55L);
        assert !Files.exists(Path.of("hg_voice_marks_1.json"));
        eraseAccount(2);
        assert list(other).isEmpty() && !Files.exists(Path.of("hg_voice_marks_2.json"));
    }
}
""",
    }, "app.heartgram.player.StoreTest", candidates[:1])


def test_translated_resources_match():
    names = []
    for locale in ("values", "values-ru"):
        root = ET.parse(MAIN / "res" / locale / "hg4_player_strings.xml").getroot()
        names.append({node.attrib["name"] for node in root})
    assert names[0] == names[1]


def test_voice_entry_guards_and_exact_seek(tmp_path):
    voice = (PLAYER / "VoiceBookmarks.java").read_text()
    scope = voice[voice.index("    public static boolean canOpen"):voice.index("    private static boolean valid")]
    media = MC.read_text()
    playback = media[media.index("    public boolean playVoiceBookmark"):media.index("    private boolean playMessage(final MessageObject", media.index("    public boolean playVoiceBookmark"))]
    run_java(tmp_path, {"VoiceEntryTest.java": """
class VoiceEntryTest {
    static class HeartGramPrefs {
        static HeartGramPrefs prefs() { return new HeartGramPrefs(); }
        static Boolean enabled;
        boolean getBoolean(String key, boolean def) { return enabled == null ? def : enabled; }
    }
    static class VoiceBookmarkStore {
        record Scope(int account, long user, long dialog, long channel, int message, long document) {}
    }
    static class TLRPC {
        static class TL_messageMediaDocument { int ttl_seconds; }
        static class Document { long id = 332; }
    }
    static class Peer { long channel_id; }
    static class Message {
        int ttl, ttl_period, destroyTime;
        boolean noforwards;
        TLRPC.TL_messageMediaDocument media = new TLRPC.TL_messageMediaDocument();
        Peer peer_id = new Peer();
    }
    static class MessageObject {
        int currentAccount = 1, eventId, id = 17;
        long dialog = 5;
        boolean deleted, scheduled, once, secret, ephemeral, retainedDeleted;
        Message messageOwner = new Message();
        TLRPC.Document document = new TLRPC.Document();
        int getId() { return id; }
        boolean isSent() { return true; }
        boolean isAyuDeleted() { return retainedDeleted; }
        boolean isVoice() { return true; }
        boolean isVoiceOnce() { return once; }
        boolean isSecretMedia() { return secret; }
        boolean isEphemeral() { return ephemeral; }
        long getDialogId() { return dialog; }
        double getDuration() { return 12.5; }
        TLRPC.Document getDocument() { return document; }
    }
    static class MessagesController {
        static boolean protectedChat;
        static MessagesController getInstance(int a) { return new MessagesController(); }
        boolean isPeerNoForwards(long dialog) { return protectedChat; }
    }
    static class DialogObject { static boolean isEncryptedDialog(long d) { return d == 99; } }
    static class UserConfig {
        static int selectedAccount = 1;
        static long client = 123;
        static UserConfig getInstance(int index) { return new UserConfig(); }
        long getClientUserId() { return client; }
    }
    static class VoiceBookmarks {
        static final String ENABLED_KEY = "voice_timestamp_bookmarks_enabled";
        SCOPE
    }
    static class Player {
        Object audioPlayer;
        MessageObject playingMessageObject;
        boolean isPaused;
        float seekToProgressPending = .7f;
        long seek = -1, start = -1;
        int resumes;
        boolean isSamePlayingMessage(MessageObject m) { return playingMessageObject.getId() == m.getId(); }
        boolean seekToProgressMs(MessageObject m, long ms) { seek = ms; return true; }
        boolean resumeAudio(MessageObject m) { resumes++; return true; }
        boolean playMessage(MessageObject m, boolean silent, long ms) { start = ms; return true; }
        PLAYBACK
    }
    public static void main(String[] args) {
        MessageObject voice = new MessageObject();
        assert !VoiceBookmarks.canOpen(voice);
        HeartGramPrefs.enabled = true;
        assert VoiceBookmarks.canOpen(voice);
        UserConfig.selectedAccount = 2;
        assert !VoiceBookmarks.canOpen(voice);
        UserConfig.selectedAccount = 1;
        voice.messageOwner.ttl_period = 86400;
        assert !VoiceBookmarks.canOpen(voice);
        voice.messageOwner.ttl_period = 0;
        voice.messageOwner.noforwards = true;
        assert !VoiceBookmarks.canOpen(voice);
        voice.messageOwner.noforwards = false;
        MessagesController.protectedChat = true;
        assert !VoiceBookmarks.canOpen(voice);
        MessagesController.protectedChat = false;
        voice.dialog = 99;
        assert !VoiceBookmarks.canOpen(voice);
        voice.dialog = 5;
        voice.messageOwner.media.ttl_seconds = Integer.MAX_VALUE;
        assert !VoiceBookmarks.canOpen(voice);
        voice.messageOwner.media.ttl_seconds = 0;
        voice.once = true;
        assert !VoiceBookmarks.canOpen(voice);
        voice.once = false;
        voice.ephemeral = true;
        assert !VoiceBookmarks.canOpen(voice);
        voice.ephemeral = false;
        voice.retainedDeleted = true;
        assert !VoiceBookmarks.canOpen(voice);
        voice.retainedDeleted = false;
        assert VoiceBookmarks.canOpen(voice);
        Player p = new Player();
        assert !p.playVoiceBookmark(voice, -1) && !p.playVoiceBookmark(voice, 12500);
        assert p.playVoiceBookmark(voice, 0) && p.start == 0;
        assert p.playVoiceBookmark(voice, 12000) && p.start == 12000;
        p.audioPlayer = new Object();
        p.playingMessageObject = voice;
        p.isPaused = true;
        assert p.playVoiceBookmark(voice, 3210) && p.seek == 3210 && p.resumes == 1 && p.seekToProgressPending == 0;
        p.playingMessageObject = new MessageObject();
        p.playingMessageObject.document.id = 555;
        assert p.playVoiceBookmark(voice, 8500) && p.start == 8500 && p.resumes == 1;
        UserConfig.client = 0;
        assert !p.playVoiceBookmark(voice, 200);
    }
}
""".replace("SCOPE", scope).replace("PLAYBACK", playback.replace("app.heartgram.player.VoiceBookmarks", "VoiceBookmarks"))}, "VoiceEntryTest")


def test_bulk_dialog_cleanup_ignores_topic_events_and_other_accounts(tmp_path):
    source = MC.read_text()
    assert "addObserver(MediaController.this, NotificationCenter.dialogDeleted)" in source
    block = source.split("} else if (id == NotificationCenter.dialogDeleted) {", 1)[1]
    block = block.split("} else if (id == NotificationCenter.fileLoaded", 1)[0]
    run_java(tmp_path, {"BulkDeleteTest.java": """
class BulkDeleteTest {
    static class VoiceBookmarks {
        static int erased, erasedAccount;
        static long erasedDialog;
        static void clearDialog(int account, long id) {
            erased++; erasedAccount = account; erasedDialog = id;
        }
    }
    static class Message {
        int currentAccount = 1;
        long dialog = -900L;
        long getDialogId() { return dialog; }
    }
    static int stops;
    static long downloadingVoiceBookmarkMs = 8000;
    static Message playingMessageObject = new Message();
    static void cleanupPlayer(boolean notify, boolean stopService) { stops++; }
    static void dialogDeleted(int account, Object... args) {
        HANDLER
    }
    public static void main(String[] args) {
        dialogDeleted(1, -900L, 7L); // topic on same chat, not a bulk deletion
        dialogDeleted(1, -900L); // malformed event remains harmless
        dialogDeleted(1, -900L, "0");
        assert VoiceBookmarks.erased == 0 && stops == 0;
        dialogDeleted(2, -900L, 0); // deletion in another account
        assert VoiceBookmarks.erased == 1 && VoiceBookmarks.erasedAccount == 2 && stops == 0;
        dialogDeleted(1, -900L, 0L);
        assert VoiceBookmarks.erased == 2 && VoiceBookmarks.erasedDialog == -900L && stops == 1;
        downloadingVoiceBookmarkMs = -1;
        dialogDeleted(1, -900L, 0L);
        assert VoiceBookmarks.erased == 3 && stops == 1;
    }
}
""".replace("HANDLER", block.replace("app.heartgram.player.VoiceBookmarks", "VoiceBookmarks"))}, "BulkDeleteTest")


def test_only_current_music_player_error_cancels_timer(tmp_path):
    source = MC.read_text()
    marker = 'app.exteraless.crash.CrashLog.reportFailure("audio_playback", e);'
    block = source[:source.index(marker)].rsplit("public void onError(VideoPlayer player, Exception e) {", 1)[1]
    assert "} catch (Exception e) {\n                if (messageObject.isMusic()) cancelMusicSleepTimer(messageObject.currentAccount);" in source
    run_java(tmp_path, {"TimerErrorTest.java": """
class TimerErrorTest {
    static class AndroidUtilities {
        static Runnable pending;
        static void runOnUIThread(Runnable r) { pending = r; }
    }
    static class VideoPlayer {}
    static class MessageObject {
        int currentAccount = 1;
        boolean music = true;
        boolean isMusic() { return music; }
    }
    static int cancelled = -1;
    static int playerNum = 4;
    static VideoPlayer audioPlayer = new VideoPlayer();
    static void cancelMusicSleepTimer(int account) { cancelled = account; }
    static void onError(int tag, VideoPlayer player, MessageObject messageObject) {
        HANDLER
    }
    public static void main(String[] args) {
        MessageObject track = new MessageObject();
        onError(3, audioPlayer, track);
        AndroidUtilities.pending.run();
        assert cancelled == -1;
        onError(4, new VideoPlayer(), track);
        AndroidUtilities.pending.run();
        assert cancelled == -1;
        onError(4, audioPlayer, track);
        AndroidUtilities.pending.run();
        assert cancelled == 1;
        track.music = false;
        AndroidUtilities.pending = null;
        onError(4, audioPlayer, track);
        assert AndroidUtilities.pending == null;
    }
}
""".replace("HANDLER", block)}, "TimerErrorTest")
