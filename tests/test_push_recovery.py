"""Run HeartGram push policy and Android callback branches without a device."""
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET

MAIN = Path("TMessagesProj/src/main")
JAVA = MAIN / "java"
MESSENGER = JAVA / "org/telegram/messenger"


def run(tmp_path, source, *files):
    path = tmp_path / "Regression.java"
    path.write_text("package org.telegram.messenger;\n" + source)
    subprocess.run(["javac", "-d", str(tmp_path), str(path), *files], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "org.telegram.messenger.Regression"], check=True)


def test_push_recipient_and_per_account_retry(tmp_path):
    run(tmp_path, """
class Regression {
    public static void main(String[] args) {
        long[] active = {0, 7, 9_000_000_001L};
        assert PushRecoveryPolicy.recipient(7, active) == 1;
        assert PushRecoveryPolicy.recipient("9000000001", active) == 2;
        assert PushRecoveryPolicy.recipient(9_000_000_001L, active) == 2;
        for (Object invalid : new Object[] {null, -1, 0, true, "bad", 7.0, "987654321012345678901", 3}) {
            assert PushRecoveryPolicy.recipient(invalid, active) == -1;
        }
        active[1] = 0;
        assert PushRecoveryPolicy.recipient(null, active) == 2;
        assert PushRecoveryPolicy.recipient(7, active) == -1;
        PushRecoveryPolicy policy = new PushRecoveryPolicy(3);
        assert !policy.begin(0, 0, 10, "job", -1, -1);
        assert policy.begin(1, 7, 10, "service", -1, -1);
        assert !policy.begin(1, 7, 15, "alarm", -1, -1);
        assert policy.begin(2, 8, 15, "job", -1, -1);
        assert !policy.begin(2, 8, 10015, "job-retry", 15, 123);
        assert policy.begin(1, 7, 10015, "job-retry", 15, 14);
        assert !policy.begin(1, 7, 11000, "network", -1, -1);
        assert policy.begin(1, 7, 12015, "network", -1, -1);
        assert policy.begin(1, 9, 12016, "network", -1, -1);
        assert policy.begin(1, 9, 132016, "alarm", -1, -1);
    }
}
""", MESSENGER / "PushRecoveryPolicy.java")


def test_account_opt_out_wins_even_with_service(tmp_path):
    source = (JAVA / "org/telegram/tgnet/ConnectionsManager.java").read_text()
    block = source[source.index("public boolean isPushConnectionEnabled()"):source.index("public long getCurrentTimeMillis()")]
    run(tmp_path, """
import java.util.*;
class Regression {
    static class SharedPreferences extends HashMap<String, Boolean> {
        boolean contains(String key) { return containsKey(key); }
        boolean getBoolean(String key, boolean def) { return getOrDefault(key, def); }
    }
    static SharedPreferences account = new SharedPreferences(), global = new SharedPreferences(), main = new SharedPreferences();
    static class MessagesController {
        static SharedPreferences getNotificationsSettings(int slot) { return account; }
        static SharedPreferences getGlobalNotificationsSettings() { return global; }
        static SharedPreferences getMainSettings(int slot) { return main; }
    }
    static class Config {
        static Config INSTANCE = new Config();
        Config getHybridPush() { return this; }
        Config getPushServiceType() { return this; }
        int Int() { return 1; }
        boolean Bool() { return false; }
    }
    int currentAccount = 1;
    BLOCK
    public static void main(String[] args) {
        Regression manager = new Regression();
        assert !manager.isPushConnectionEnabled();
        assert manager.isPushConnectionEnabled(true);
        global.put("pushConnection", true);
        assert manager.isPushConnectionEnabled(false);
        account.put("pushConnection", false);
        assert !manager.isPushConnectionEnabled(true);
        global.put("pushConnection", false);
        account.put("pushConnection", true);
        assert manager.isPushConnectionEnabled(false);
    }
}
""".replace("BLOCK", block.replace("xyz.nextalone.nagram.NaConfig", "Config")))


def test_channel_block_uses_current_hashed_key_and_exact_topic(tmp_path):
    source = (MESSENGER / "NotificationsDisabledReceiver.java").read_text()
    receiver = source[source.index("public class NotificationsDisabledReceiver"):].replace("public class", "static class", 1)
    source = (MESSENGER / "NotificationsController.java").read_text()
    keys = source[source.index("public static String getSharedPrefKey("):source.index("public void muteUntil(")]
    run(tmp_path, """
import java.util.*;
class Regression {
    static class TextUtils { static boolean isEmpty(String s) { return s == null || s.isEmpty(); } }
    static class SystemClock { static long elapsedRealtime() { return 2000; } }
    static class Looper { static int myLooper() { return 1; } static int getMainLooper() { return 1; } }
    static class UserConfig {
        static int MAX_ACCOUNT_COUNT = 10;
        static boolean isValidAccount(int account) { return account == 1; }
    }
    static class Context {}
    static abstract class BroadcastReceiver { public abstract void onReceive(Context c, Intent i); }
    static final String EXTRA_BLOCKED_STATE = "blocked", EXTRA_NOTIFICATION_CHANNEL_ID = "id";
    static class Intent {
        String id;
        boolean state;
        Intent(String id, boolean state) { this.id = id; this.state = state; }
        String getAction() { return "android.app.action.NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED"; }
        boolean hasExtra(String k) { return true; }
        String getStringExtra(String k) { return id; }
        boolean getBooleanExtra(String k, boolean d) { return state; }
    }
    static class ApplicationLoader { static void postInitApplication() {} }
    static class SharedPreferences extends HashMap<String, Object> {
        class Editor {
            Editor putBoolean(String key, boolean value) { put(key, value); return this; }
            Editor putInt(String key, int value) { put(key, value); return this; }
            Editor remove(String key) { SharedPreferences.this.remove(key); return this; }
            void apply() {}
        }
        Editor edit() { return new Editor(); }
        String getString(String key, String d) { return (String) getOrDefault(key, d); }
        Map<String, ?> getAll() { return this; }
    }
    static class NotificationsController {
        static final int TYPE_CHANNEL = 2, TYPE_GROUP = 0, TYPE_PRIVATE = 1, TYPE_STORIES = 3;
        static Map<Long, String> sharedPrefCachedKeys = new HashMap<>();
        long lastNotificationChannelCreateTime;
        long dialog, topic;
        int type = -1;
        static String getGlobalNotificationsKey(int t) { return "type" + t; }
        void updateServerNotificationsSettings(int t) { type = t; }
        void updateServerNotificationsSettings(long d, long t, boolean post) { dialog = d; topic = t; }
        KEYS
    }
    static class AccountInstance {
        static AccountInstance instance = new AccountInstance();
        static AccountInstance getInstance(int account) { assert account == 1; return instance; }
        NotificationsController controller = new NotificationsController();
        SharedPreferences prefs = new SharedPreferences();
        NotificationsController getNotificationsController() { return controller; }
        SharedPreferences getNotificationsSettings() { return prefs; }
        AccountInstance getConnectionsManager() { return this; }
        void resumeNetworkMaybe() {}
    }
    RECEIVER
    public static void main(String[] args) {
        NotificationsDisabledReceiver receiver = new NotificationsDisabledReceiver();
        SharedPreferences p = AccountInstance.instance.prefs;
        NotificationsController c = AccountInstance.instance.controller;
        p.put("stories_abcdef", "1channel_stories_abcdef_100");
        receiver.onReceive(null, new Intent("1channel_stories_abcdef_99", true));
        assert c.type == -1;
        receiver.onReceive(null, new Intent("1channel_stories_abcdef_100", true));
        assert c.type == 3 && p.get("EnableAllStories").equals(false) && !p.containsKey("type2");
        p.put("groups", "1channel_groups_100");
        receiver.onReceive(null, new Intent("1channel_groups_100", true));
        assert c.type == 0 && p.get("type0").equals(Integer.MAX_VALUE);
        p.put("org.telegram.key-4097_1_abcde", "1channel_-4097_100");
        p.put("org.telegram.keyia-4097_1_abcde", "1channel_-4097_101");
        p.put("org.telegram.key-40970_1_abcde", "1channel_-4097_102");
        for (String id : new String[] {"1channel_-4097_101", "1channel_-4097_102",
                "1channel_-4097_103", "0channel_-4097_100", "wallet_tonconnect_1", "push_service_channel"}) {
            receiver.onReceive(null, new Intent(id, true));
            assert c.dialog == 0;
        }
        assert NotificationsController.getSharedPrefKey(-1, 0).equals("-1");
        receiver.onReceive(null, new Intent("1channel_-4097_100", true));
        assert c.dialog == -4097 && c.topic == 1 && p.get("notify2_-4097_1").equals(2);
        assert !p.containsKey("notify2_-1") && !p.containsKey("notify2_-4097");
        p.put("notifyuntil_-4097_1", 100);
        receiver.onReceive(null, new Intent("1channel_-4097_100", false));
        assert p.get("notify2_-4097_1").equals(0) && !p.containsKey("notifyuntil_-4097_1");
    }
}
""".replace("KEYS", keys.replace("android.os.Looper", "Looper")).replace("RECEIVER", receiver))


def test_background_job_scheduler_and_stale_callbacks(tmp_path):
    source = (MESSENGER / "PushNetworkRecoveryJob.java").read_text()
    job = source[source.index("public class PushNetworkRecoveryJob"):].replace("public class", "static class", 1)
    run(tmp_path, """
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
class Regression {
    static class JobInfo {
        static int NETWORK_TYPE_ANY = 1;
        int id; boolean persisted; long latency, periodic;
        static class Builder {
            JobInfo job = new JobInfo();
            Builder(int id, ComponentName component) { job.id = id; }
            Builder setRequiredNetworkType(int type) { assert type == 1; return this; }
            Builder setPersisted(boolean value) { job.persisted = value; return this; }
            Builder setPeriodic(long time) { job.periodic = time; return this; }
            Builder setMinimumLatency(long time) { job.latency = time; return this; }
            JobInfo build() { return job; }
        }
    }
    static class JobParameters { int getJobId() { return 1019; } }
    static class JobScheduler {
        static int RESULT_SUCCESS = 1;
        Map<Integer, JobInfo> pending = new HashMap<>();
        boolean fail;
        JobInfo getPendingJob(int id) { return pending.get(id); }
        int schedule(JobInfo job) {
            if (fail) throw new IllegalStateException();
            assert pending.put(job.id, job) == null;
            return RESULT_SUCCESS;
        }
        void cancel(int id) { pending.remove(id); }
    }
    static class Context {
        JobScheduler scheduler = new JobScheduler();
        JobScheduler getSystemService(Class<?> type) { return scheduler; }
    }
    static class ComponentName { ComponentName(Context c, Class<?> type) {} }
    static abstract class JobService extends Context {
        abstract boolean onStartJob(JobParameters p);
        abstract boolean onStopJob(JobParameters p);
        int finished;
        boolean retry;
        void jobFinished(JobParameters p, boolean retry) { this.retry = retry; finished++; }
    }
    static class SystemClock { static long elapsedRealtime() { return 10; } }
    static class PushDiagnostics { static void record(String event) {} }
    static class MessagesController {
        static MessagesController getGlobalNotificationsSettings() { return new MessagesController(); }
        MessagesController edit() { return this; }
        MessagesController putLong(String key, long time) { return this; }
        void apply() {}
    }
    static class ApplicationLoader {
        static boolean active = true, network = true, mainInterfacePaused = true, isScreenOn;
        static int calls;
        static boolean shouldRunPushService() { return false; }
        static boolean hasBackgroundPushAccount() { return active; }
        static boolean hasDefaultNetwork() { return network; }
        static void postInitApplication() {}
        static void syncBackgroundPush(String source) { calls++; }
        static void syncBackgroundPush(String source, long started) { assert started == 10; calls++; }
    }
    static class Utilities {
        static Utilities stageQueue = new Utilities();
        List<Runnable> queue = new ArrayList<>();
        void postRunnable(Runnable r) { queue.add(r); }
        void postRunnable(Runnable r, long delay) { assert delay == 10000; queue.add(r); }
        void drain() { queue.forEach(Runnable::run); queue.clear(); }
    }
    static class AndroidUtilities {
        static Runnable finish;
        static void runOnUIThread(Runnable r, long delay) { assert delay == 30000; finish = r; }
    }
    JOB
    public static void main(String[] args) {
        PushNetworkRecoveryJob service = new PushNetworkRecoveryJob();
        JobScheduler scheduler = service.scheduler;
        PushNetworkRecoveryJob.schedulePeriodic(service);
        PushNetworkRecoveryJob.schedulePeriodic(service);
        assert scheduler.pending.get(1020).periodic == 900000 && scheduler.pending.get(1020).persisted;
        PushNetworkRecoveryJob.armOnPause(service);
        assert scheduler.pending.get(1021).latency == 600000;
        ApplicationLoader.network = false;
        PushNetworkRecoveryJob.armOnPause(service);
        assert scheduler.pending.containsKey(1019);
        JobParameters p = new JobParameters();
        assert service.onStartJob(p);
        assert service.onStopJob(new JobParameters());  // Binder can parcel the same job twice.
        Runnable staleFinish = AndroidUtilities.finish;
        assert service.onStartJob(new JobParameters());
        staleFinish.run();
        assert ApplicationLoader.calls == 0 && service.finished == 0;
        Utilities.stageQueue.drain();
        AndroidUtilities.finish.run();
        assert ApplicationLoader.calls == 2 && service.finished == 1 && service.retry;
        ApplicationLoader.active = false;
        assert !service.onStartJob(p) && scheduler.pending.isEmpty();
        scheduler.fail = true;
        PushNetworkRecoveryJob.schedule(service);
        assert scheduler.pending.isEmpty();
    }
}
""".replace("JOB", job))


def test_push_manifest_and_platform_gates():
    android = "{http://schemas.android.com/apk/res/android}"
    manifest = ET.parse(MAIN / "AndroidManifest.xml")
    permissions = {item.attrib[android + "name"] for item in manifest.findall("uses-permission")}
    for name in ("RECEIVE_BOOT_COMPLETED", "POST_NOTIFICATIONS", "FOREGROUND_SERVICE_REMOTE_MESSAGING"):
        assert "android.permission." + name in permissions
    services = {item.attrib[android + "name"]: item for item in manifest.findall("application/service")}
    assert services[".NotificationsService"].get(android + "exported") == "false"
    assert services[".NotificationsService"].get(android + "foregroundServiceType") == "remoteMessaging"
    assert services[".PushNetworkRecoveryJob"].get(android + "permission") == "android.permission.BIND_JOB_SERVICE"
    service = (MESSENGER / "NotificationsService.java").read_text()
    assert service.index("Build.VERSION_CODES.O") < service.index("new NotificationChannel(")
    assert service.index("Build.VERSION_CODES.UPSIDE_DOWN_CAKE") < service.index("FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING")
    assert "if (!foregroundFailed && ApplicationLoader.shouldRunPushService())" in service
    assert "setPushConnectionEnabled(true)" not in service
    push = (MESSENGER / "PushListenerController.java").read_text()
    assert "Utilities.bytesToHex(SharedConfig.pushAuthKey)" not in push
    assert "if (buffer != null) buffer.reuse();" in push
    revoke = push.split('case "SESSION_REVOKE":', 1)[1].split('case "GEO_LIVE_PENDING":', 1)[0]
    assert revoke.index("getClientUserId() == recipientId") < revoke.index("clearConfig()")
    startup = (MESSENGER / "ApplicationLoader.java").read_text()
    failure = startup.split("Failed to start push service", 1)[1].split("schedulePushServiceAlarm();", 1)[0]
    assert "PushNetworkRecoveryJob.schedule(applicationContext);" in failure
