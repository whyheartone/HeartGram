"""MediaController's real UI clock on a deterministic handler and fake ExoPlayer."""
from pathlib import Path
import subprocess


def test_progress_lifecycle_and_track_ownership(tmp_path):
    root = Path("TMessagesProj/src/main/java/org/telegram")
    source = (root / "messenger/MediaController.java").read_text()
    clock = source[source.index("private void startProgressTimer("):source.index("public void cleanup()", source.index("private void startProgressTimer("))]
    speed = source[source.index("public void setPlaybackSpeed(boolean music"):source.index("public float getPlaybackSpeed(boolean music")]
    speed = speed.replace("com.exteragram.messenger.ExteraConfig", "ExteraConfig")
    for activity in ("LaunchActivity", "ExternalActionActivity"):
        assert "MediaController.resumeProgressUpdates();" in (root / ("ui/" + activity + ".java")).read_text()
    runner = tmp_path / "Regression.java"
    runner.write_text("""
import java.util.*;
class Regression {
    static class SystemClock { static long now = 2200; static long elapsedRealtime() { return now; } }
    static class SharedPreferences {
        static class Editor {
            Editor putFloat(String s, float f) { assert Float.isFinite(f); return this; }
            void commit() { saves++; }
            void apply() {}
        }
        Editor edit() { return new Editor(); }
    }
    static int saves, updates;
    static class Activity { static final int MODE_PRIVATE = 0; }
    static class ApplicationLoader {
        static boolean mainInterfacePaused, externalInterfacePaused;
        static ApplicationLoader applicationContext = new ApplicationLoader();
        SharedPreferences getSharedPreferences(String k, int mode) { return new SharedPreferences(); }
    }
    static class Utilities {
        static final Utilities globalQueue = new Utilities();
        static float clamp01(float f) { return Math.min(1f,Math.max(0f,f)); }
        void postRunnable(Runnable r) { r.run(); }
    }
    static class FileLog { static void e(Exception e) { throw new AssertionError(e); } }
    static class MessageObject {
        int currentAccount, audioPlayerDuration, audioProgressSec;
        long audioPositionMs, audioDurationMs;
        float audioProgress, bufferedProgress;
        int getId() { return 100; }
    }
    static class AndroidUtilities {
        static final Map<Runnable,Long> pending = new LinkedHashMap<>();
        static void runOnUIThread(Runnable r) { runOnUIThread(r,0); }
        static void runOnUIThread(Runnable r, long delay) { assert pending.put(r,delay)==null; }
        static void cancelRunOnUIThread(Runnable r) { pending.remove(r); }
        static void run(long delay) {
            assert pending.size()==1;
            Runnable r=pending.keySet().iterator().next();
            assert pending.remove(r)==delay;
            SystemClock.now+=delay;
            r.run();
        }
    }
    static class NotificationCenter {
        static int messagePlayingSpeedChanged=1, messagePlayingProgressDidChanged=2;
        static Runnable observer;
        static NotificationCenter getInstance(int a) { return new NotificationCenter(); }
        static NotificationCenter getGlobalInstance() { return new NotificationCenter(); }
        void postNotificationName(int id, Object... args) {
            if (id!=messagePlayingProgressDidChanged) return;
            assert Float.isFinite((float)args[1]);
            updates++;
            if (observer!=null) observer.run();
        }
    }
    static class VideoPlayer {
        long duration=60000, pos=12000, buffer=30000;
        int plays, pauses;
        long getDuration() { return duration; }
        long getCurrentPosition() { return pos; }
        long getBufferedPosition() { return buffer; }
        void setPlaybackSpeed(float f, boolean... pitch) {}
        void play() { plays++; }
        void pause() { pauses++; }
    }
    static class CastSync { static void setSpeed(float f) {} }
    static class ExteraConfig { static boolean getNewPlayerStyle(){return true;} static boolean getPlayerSpeedPitch(){return true;} }
    static class MessagesController { static SharedPreferences getGlobalMainSettings(){return new SharedPreferences();} }
    static class MediaController {
        static MediaController Instance;
        static class InactiveSleepTimer {
            int account() { return -1; }
            long remaining() { return 0; }
            boolean checkExpired() { return false; }
        }
        final InactiveSleepTimer musicSleepTimer = new InactiveSleepTimer();
        VideoPlayer audioPlayer, videoPlayer;
        Runnable progressTimer;
        final Object progressTimerSync = new Object();
        MessageObject playingMessageObject;
        boolean isPaused,ignorePlayerUpdate;
        long lastSaveTime, lastProgress;
        float seekToProgressPending,currentMusicPlaybackSpeed,currentPlaybackSpeed,fastMusicPlaybackSpeed,fastPlaybackSpeed;
        String shouldSavePositionForCurrentAudio = "playing";
        int seeks;
        void seekToProgress(MessageObject m, float f) { seeks++; }
        CLOCK
        SPEED
    }
    public static void main(String[] args) {
        MediaController.resumeProgressUpdates(); // startup, no player
        MediaController p = MediaController.Instance = new MediaController();
        p.audioPlayer=new VideoPlayer();
        p.playingMessageObject=new MessageObject();
        MessageObject first=p.playingMessageObject;
        p.startProgressTimer(first);
        AndroidUtilities.run(0);
        assert updates==1 && saves==1 && first.audioProgress==.2f && first.bufferedProgress==.5f;
        p.audioPlayer.duration=0;
        AndroidUtilities.run(17);
        p.audioPlayer.duration=Long.MIN_VALUE+1;
        AndroidUtilities.run(17);
        p.audioPlayer.duration=24000;
        p.seekToProgressPending=.5f;
        AndroidUtilities.run(17);
        assert updates==1;
        p.seekToProgressPending=0;
        p.audioPlayer.buffer=-1;
        ApplicationLoader.mainInterfacePaused=true;
        AndroidUtilities.run(17);
        assert updates==2 && first.bufferedProgress==0;
        ApplicationLoader.externalInterfacePaused=true;
        AndroidUtilities.run(17);
        for (int i=0;i<60;i++) AndroidUtilities.run(1000);
        assert updates==63 && saves==61;
        ApplicationLoader.mainInterfacePaused=false;
        MediaController.resumeProgressUpdates();
        MediaController.resumeProgressUpdates();
        AndroidUtilities.run(0);
        Runnable stale=p.progressTimer;
        p.playingMessageObject=new MessageObject();
        p.audioPlayer.pos=6000;
        p.startProgressTimer(p.playingMessageObject);
        stale.run();
        assert first.audioPositionMs==12000;
        AndroidUtilities.run(0);
        assert p.playingMessageObject.audioPositionMs==6000;
        p.videoPlayer=new VideoPlayer();
        ApplicationLoader.mainInterfacePaused=true; // PiP/video stay at foreground cadence
        AndroidUtilities.run(17);
        AndroidUtilities.run(17);
        NotificationCenter.observer=p::stopProgressTimer;
        stale=p.progressTimer;
        AndroidUtilities.run(17);
        stale.run();
        assert AndroidUtilities.pending.isEmpty();
        p.videoPlayer=null;
        p.currentMusicPlaybackSpeed=6;
        VideoPlayer prior=p.audioPlayer;
        p.setPlaybackSpeed(true,1);
        assert prior.pauses==1;
        p.audioPlayer=new VideoPlayer();
        AndroidUtilities.run(50);
        assert prior.plays==0 && p.audioPlayer.plays==0 && p.seeks==0;
        p.currentMusicPlaybackSpeed=6;
        p.setPlaybackSpeed(true,1);
        AndroidUtilities.run(50);
        assert p.audioPlayer.plays==1 && p.seeks==1;
        p.currentMusicPlaybackSpeed=6;
        p.audioPlayer=null;
        p.setPlaybackSpeed(true,1);
        assert AndroidUtilities.pending.isEmpty();
    }
}
""".replace("CLOCK", clock).replace("SPEED", speed))
    subprocess.run(["javac", "-encoding", "UTF-8", str(runner)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "Regression"], check=True)
