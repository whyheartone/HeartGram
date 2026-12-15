"""Host tests for the actual Story viewer report path and LaunchActivity shortcut handler."""
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "TMessagesProj"
SRC = APP / "src/main/java"


def body(source, signature):
    start = source.index(signature)
    beginning = source.index("{", start)
    # These methods do not have unbalanced braces in strings or comments.
    depth = 1
    end = beginning + 1
    while depth:
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[start:end]


def run_java(tmp_path, sources):
    paths = []
    for name, content in sources.items():
        path = tmp_path / name
        path.write_text(content)
        paths.append(path)
    subprocess.run(["javac", "-d", str(tmp_path), *paths], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "Harness"], check=True)


def test_launcher_static_shortcut_variants_and_aliases():
    template = (APP / "src/main/shortcutTemplate/shortcuts.xml").read_text()
    manifest = ET.parse(APP / "src/main/AndroidManifest.xml").getroot()
    a = "{http://schemas.android.com/apk/res/android}"
    ids = {"quick_ghost_mode": "TOGGLE_GHOST_MODE", "quick_safe_mode": "TOGGLE_SAFE_MODE"}
    for package in ["com.heartgram.messenger", "com.heartgram.sidebyside"]:
        shortcuts = ET.fromstring(template.replace("@APP_PACKAGE@", package))
        assert shortcuts.find("share-target").get(a + "targetClass") == "org.telegram.ui.LaunchActivity"
        assert len(shortcuts.findall("shortcut")) == 2
        for shortcut in shortcuts.findall("shortcut"):
            intent = shortcut.find("intent")
            assert intent.get(a + "targetPackage") == package
            assert intent.get(a + "targetClass") == "org.telegram.ui.LaunchActivity"
            assert intent.get(a + "action") == "app.exteraless.action." + ids[shortcut.get(a + "shortcutId")]
    gradle = (APP / "build.gradle").read_text()
    assert "targetPackage.set(variant.applicationId)" in gradle
    assert "variant.sources.res.addGeneratedSourceDirectory" in gradle
    icon_aliases = [alias for alias in manifest.findall("./application/activity-alias")
                    if any(c.get(a + "name") == "android.intent.category.LAUNCHER"
                           for c in alias.findall("./intent-filter/category"))]
    assert icon_aliases
    assert all(any(m.get(a + "resource") == "@xml/shortcuts" for m in alias.findall("meta-data"))
               for alias in icon_aliases)


def test_shortcuts_route_cold_warm_unlock_and_never_replay(tmp_path):
    launch = (SRC / "org/telegram/ui/LaunchActivity.java").read_text()
    create = body(launch, "protected void onCreate(Bundle savedInstanceState)")
    assert "setSafeMode" not in create
    assert "handleIntent(getIntent(), false, savedInstanceState != null, false," in create
    new_intent = body(launch, "public void onNewIntent(Intent intent)")
    assert "handleIntent(intent, true, false, false," in new_intent
    passcode = body(launch, "public void showPasscodeActivity(boolean")
    assert passcode.index("SharedConfig.isWaitingForPasscodeEnter = false;") < passcode.index("post(this::showPendingQuickToggle)")
    assert "showPendingQuickToggle();" in body(launch, "protected void onPostResume()")
    wrap = body(launch, "private boolean handleIntent(Intent intent, boolean isNew, boolean restore, boolean fromPassword, Browser.Progress")
    assert wrap.index("QuickToggleRequest.fromAction") < wrap.index("dispatchBefore")
    route = wrap[:wrap.index("        if (intent != null && app.exteraless.plugins.")]
    route = route.replace("Browser.Progress", "Object") + "\nreturn false;\n}"
    methods = body(launch, "private boolean quickToggleUnlocked()") + body(launch, "private void showPendingQuickToggle()")
    methods = methods.replace("app.exteraless.plugins.", "").replace("tw.nekomimi.nekogram.", "")
    pause = body(launch, "protected void onPause()")
    reset = pause[pause.index("isResumed = false;"):pause.index("app.exteraless.plugins.PluginsController")]
    src = r'''
import app.exteraless.shortcuts.QuickToggleRequest;
import java.util.ArrayDeque;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
class Harness {
    static class Intent {
        static final String ACTION_MAIN = "main";
        static final int FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY = 0x100000;
        String action;
        int flags;
        Intent(String action) { this.action = action; }
        String getAction() { return action; }
        int getFlags() { return flags; }
        void setAction(String next) { action = next; }
    }
    static class AlertDialog {
        BiConsumer<AlertDialog,Integer> positive;
        Consumer<AlertDialog> dismissed;
        void show() {}
        void dismiss() { dismissed.accept(this); }
        void confirm() { positive.accept(this, 0); dismiss(); }
        static class Builder {
            final AlertDialog result = new AlertDialog();
            Builder(Harness h) {}
            Builder setTitle(String s) { return this; }
            Builder setMessage(String s) { return this; }
            Builder setPositiveButton(String s, BiConsumer<AlertDialog,Integer> fn) { result.positive = fn; return this; }
            Builder setNegativeButton(String s, BiConsumer<AlertDialog,Integer> fn) { return this; }
            Builder setOnDismissListener(Consumer<AlertDialog> fn) { result.dismissed = fn; return this; }
            AlertDialog create() { return result; }
        }
    }
    static class LocaleController { static String getString(int n) { return "" + n; } }
    static class Toast {
        static final int LENGTH_SHORT = 0;
        static Toast makeText(Harness h, String s, int t) { return new Toast(); }
        void show() {}
    }
    static class R {
        static class string {
            static final int GhostModeEnabled = 1, PluginsSafeModeEnabledNow = 2,
                GhostMode = 3, PluginsSafeMode = 4, HgShortcutGhostConfirm = 5,
                HgShortcutSafeConfirm = 6, Enable = 7, Cancel = 8;
        }
    }
    static class NotificationCenter {
        static final int mainUserInfoChanged = 1;
        static NotificationCenter getInstance(int a) { return new NotificationCenter(); }
        static NotificationCenter getGlobalInstance() { return new NotificationCenter(); }
        void postNotificationName(int id) {}
    }
    static class FileLog { static void e(Exception e) { throw new AssertionError(e); } }
    static class KeyguardManager {
        boolean locked;
        boolean isKeyguardLocked() { return locked; }
    }
    static class SharedConfig { static boolean appLocked, isWaitingForPasscodeEnter; }
    static class AndroidUtilities { static boolean needShowPasscode() { return false; } }
    static class NekoConfig {
        static boolean ghost;
        static void init() {}
        static boolean isGhostModeActive() { return ghost; }
        static void toggleGhostMode() { ghost = !ghost; }
    }
    static class PluginsController {
        static final PluginsController instance = new PluginsController();
        boolean safe;
        static PluginsController getInstance() { return instance; }
        boolean isSafeMode() { return safe; }
        void restart(boolean state) { safe = state; }
    }
    final ArrayDeque<Runnable> posts = new ArrayDeque<>();
    final KeyguardManager keyguard = new KeyguardManager();
    final QuickToggleRequest quickToggleRequest = new QuickToggleRequest();
    AlertDialog quickToggleDialog;
    boolean isResumed;
    final String KEYGUARD_SERVICE = "keyguard";
    final int currentAccount = 0;
    int normalRoutes;
    Intent intent;
    Intent getIntent() { return intent; }
    void setIntent(Intent value) { intent = value; }
    KeyguardManager getSystemService(String key) { return keyguard; }
    boolean isFinishing() { return false; }
    boolean isDestroyed() { return false; }
    Harness getWindow() { return this; }
    Harness getDecorView() { return this; }
    void post(Runnable r) { posts.add(r); }
    void flush() { while (!posts.isEmpty()) posts.remove().run(); }
    void handleIntentInternal(Intent i, boolean n, boolean r, boolean p, Object o, boolean b, boolean t) {
        assert Intent.ACTION_MAIN.equals(i.getAction());
        normalRoutes++;
    }
    void start(Intent value, boolean warm, boolean restore) {
        if (!warm) setIntent(value);
        assert handleIntent(value, warm, restore, false, null, true, true);
        assert Intent.ACTION_MAIN.equals(value.getAction());
        flush();
    }
    void pause() { PAUSE }
    void resume() { isResumed = true; showPendingQuickToggle(); }
    ROUTE
    METHODS
    public static void main(String[] args) {
        Harness cold = new Harness();
        cold.start(new Intent(QuickToggleRequest.ACTION_SAFE_MODE), false, false);
        assert cold.normalRoutes == 1 && cold.quickToggleDialog == null;
        assert !PluginsController.instance.safe;
        SharedConfig.appLocked = SharedConfig.isWaitingForPasscodeEnter = true;
        cold.resume();
        assert cold.quickToggleDialog == null && !PluginsController.instance.safe;
        SharedConfig.appLocked = SharedConfig.isWaitingForPasscodeEnter = false;
        cold.showPendingQuickToggle();
        assert cold.quickToggleDialog != null && !PluginsController.instance.safe;
        cold.quickToggleDialog.confirm();
        assert PluginsController.instance.safe && cold.quickToggleDialog == null;
        cold.showPendingQuickToggle();
        assert cold.quickToggleDialog == null;

        cold.start(new Intent(QuickToggleRequest.ACTION_GHOST_MODE), true, false);
        assert cold.normalRoutes == 1 && !NekoConfig.ghost;
        AlertDialog first = cold.quickToggleDialog;
        cold.start(new Intent(QuickToggleRequest.ACTION_GHOST_MODE), true, false);
        assert first != null && first == cold.quickToggleDialog;
        first.dismiss();
        cold.showPendingQuickToggle();
        assert cold.quickToggleDialog == null && !NekoConfig.ghost;
        cold.start(new Intent(QuickToggleRequest.ACTION_GHOST_MODE), true, false);
        cold.keyguard.locked = true;
        cold.quickToggleDialog.confirm();
        assert !NekoConfig.ghost;
        cold.keyguard.locked = false;
        cold.start(new Intent(QuickToggleRequest.ACTION_GHOST_MODE), true, false);
        cold.quickToggleDialog.confirm();
        assert NekoConfig.ghost;
        cold.start(new Intent(QuickToggleRequest.ACTION_GHOST_MODE), true, false);
        assert NekoConfig.ghost && cold.quickToggleDialog == null;

        NekoConfig.ghost = false;
        Harness warm = new Harness();
        warm.start(new Intent(QuickToggleRequest.ACTION_GHOST_MODE), true, false);
        warm.pause();
        warm.resume();
        assert warm.quickToggleDialog == null;
        Intent history = new Intent(QuickToggleRequest.ACTION_GHOST_MODE);
        history.flags = Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY;
        warm.start(history, true, false);
        warm.start(new Intent(QuickToggleRequest.ACTION_GHOST_MODE), false, true);
        assert warm.quickToggleDialog == null && !NekoConfig.ghost;
    }
}
'''
    run_java(tmp_path, {
        "Harness.java": src.replace("ROUTE", route).replace("METHODS", methods).replace("PAUSE", reset),
        "QuickToggleRequest.java": (SRC / "app/exteraless/shortcuts/QuickToggleRequest.java").read_text(),
    })


def test_story_privacy_regular_profile_archive_and_lifecycle(tmp_path):
    peer = (SRC / "org/telegram/ui/Stories/PeerStoriesView.java").read_text()
    viewer = (SRC / "org/telegram/ui/Stories/StoryViewer.java").read_text()
    controller = (SRC / "org/telegram/ui/Stories/StoriesController.java").read_text()
    assert "checkSendView(privateFrame)" in peer
    assert "!currentStory.isLive && storyViewer.suppressesStoryFrame" in peer
    assert "storyPrivacy.reset();" in body(viewer, "public void release()")
    assert "TL_stories_readStories" in body(controller, "public boolean markStoryAsRead(TL_stories.PeerStories")
    assert "TL_stories_incrementStoryViews" in body(controller[controller.index("public static class StoriesList {"):], "protected boolean markAsRead(int storyId)")
    guard = body(viewer, "boolean canReportStoryFrame()")
    report = body(peer, "public void checkSendView(boolean privateFrame)")
    src = r'''
import app.heartgram.*;
import com.radolyn.ayugram.utils.AyuGhostPreferences;
import tw.nekomimi.nekogram.NekoConfig;
class Harness {
    static class TL_stories {
        static class PeerStories { int max_read_id; }
        static class StoryItem { int id = 6; }
    }
    static class TLRPC { static class UserFull { TL_stories.PeerStories stories; } }
    static class MessagesController {
        static MessagesController getInstance(int x) { return new MessagesController(); }
        TLRPC.UserFull getUserFull(long x) { return null; }
    }
    static class SharedConfig { static boolean appLocked, isWaitingForPasscodeEnter; }
    static class StoriesUtilities { static boolean hasExpiredViews(TL_stories.StoryItem item) { return false; } }
    static class StoriesController {
        static class SparseReads { int get(long key, int fallback) { return fallback; } }
        SparseReads dialogIdToMaxReadId = new SparseReads();
        int direct, profile;
        TL_stories.PeerStories getStories(long x) { return null; }
        boolean markStoryAsRead(long peer, TL_stories.StoryItem story) { direct++; return true; }
        boolean markStoryAsRead(TL_stories.PeerStories peer, TL_stories.StoryItem story, boolean profileView) {
            assert profileView; profile++; return true;
        }
    }
    static class StoryViewer {
        boolean isShowing = true, isClosed, paused, unreadStateChanged;
        TL_stories.PeerStories overrideUserStories;
        StoriesList storiesList = new StoriesList();
        GUARD
    }
    static class StoriesList {
        int count;
        boolean markAsRead(int id) { count++; return true; }
    }
    class PeerStoriesView {
        boolean isActive = true, isSelf;
        TL_stories.PeerStories userStories;
        StoryViewer storyViewer = new StoryViewer();
        StoriesController storiesController = new StoriesController();
        long dialogId = 100;
        int currentAccount = 0;
        class Item {
            TL_stories.StoryItem storyItem = new TL_stories.StoryItem();
            REPORT
        }
        void frame(boolean privateView) { new Item().checkSendView(privateView); }
    }
    public static void main(String[] args) {
        StoryPrivacy.Session one = new StoryPrivacy.Session(), two = new StoryPrivacy.Session();
        assert !StoryPrivacy.isAlwaysEnabled() && !one.suppresses(100, 6);
        one.choosePrivate();
        assert one.suppresses(100, 6) && !two.suppresses(100, 6);
        one.reset();
        NekoConfig.sendReadStoriesPackets.value = false;
        AyuGhostPreferences.excluded = 200;
        assert one.suppresses(100, 6) && !one.suppresses(200, 6);
        NekoConfig.sendReadStoriesPackets.value = true;
        assert one.suppresses(100, 6) && !one.suppresses(100, 7) && !one.suppresses(300, 6);
        StoryPrivacy.setAlwaysEnabled(true);
        assert one.suppresses(200, 6);
        StoryPrivacy.setAlwaysEnabled(false);
        assert one.suppresses(300, 6) && !two.suppresses(100, 6);
        one.reset();
        assert !one.suppresses(100, 6);
        PeerStoriesView view = new Harness().new PeerStoriesView();
        view.userStories = new TL_stories.PeerStories();
        view.frame(true);
        assert view.storiesController.direct == 0 && !view.storyViewer.unreadStateChanged;
        view.frame(false);
        assert view.storiesController.direct == 1 && view.storyViewer.unreadStateChanged;
        view.storyViewer.overrideUserStories = new TL_stories.PeerStories();
        view.frame(true);
        assert view.storiesController.profile == 0;
        view.frame(false);
        assert view.storiesController.profile == 1;
        view.userStories = null;
        view.frame(true);
        assert view.storyViewer.storiesList.count == 0;
        view.storyViewer.paused = true;
        view.frame(false);
        view.storyViewer.paused = false;
        view.storyViewer.isClosed = true;
        view.frame(false);
        view.storyViewer.isClosed = false;
        SharedConfig.isWaitingForPasscodeEnter = true;
        view.frame(false);
        assert view.storyViewer.storiesList.count == 0;
        SharedConfig.isWaitingForPasscodeEnter = false;
        view.frame(false);
        assert view.storyViewer.storiesList.count == 1;
    }
}
'''
    run_java(tmp_path, {
        "Harness.java": src.replace("GUARD", guard).replace("REPORT", report),
        "StoryPrivacy.java": (SRC / "app/heartgram/StoryPrivacy.java").read_text(),
        "HeartGramPrefs.java": """
package app.heartgram;
public class HeartGramPrefs {
    static boolean always;
    public static HeartGramPrefs prefs() { return new HeartGramPrefs(); }
    public boolean getBoolean(String k, boolean d) {
        assert "storyPrivacyAlways".equals(k) && !d; return always;
    }
    public HeartGramPrefs edit() { return this; }
    public HeartGramPrefs putBoolean(String k, boolean v) { assert "storyPrivacyAlways".equals(k); always=v; return this; }
    public void apply() {}
}
""",
        "NekoConfig.java": """
package tw.nekomimi.nekogram;
public class NekoConfig {
    public static final NekoConfig sendReadStoriesPackets = new NekoConfig();
    public boolean value = true;
    public boolean Bool() { return value; }
}
""",
        "AyuGhostPreferences.java": """
package com.radolyn.ayugram.utils;
public class AyuGhostPreferences {
    public static long excluded;
    public static boolean getGhostModeReadExclusion(long id) { return id == excluded; }
}
""",
    })
