"""Host-side visual feature regressions. Device permission dialogs/rendering need Android."""
from pathlib import Path
import shutil
import subprocess
from xml.etree import ElementTree

import pytest

MAIN = Path(__file__).resolve().parents[1] / "TMessagesProj/src/main"
JAVA = MAIN / "java"
QUICK = JAVA / "app/heartgram/attachments"
ALERT = JAVA / "org/telegram/ui/Components/ChatAttachAlert.java"
PREFS = JAVA / "app/heartgram/HeartGramPrefs.java"


def run_fixture(tmp_path, text, *extra):
    if not shutil.which("javac"):
        pytest.skip("JDK required")
    fixture = tmp_path / "Fixture.java"
    fixture.write_text(text)
    subprocess.run(["javac", "-d", str(tmp_path), str(fixture), *map(str, extra)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "Fixture"], check=True)


def test_attachment_grid_dispatch_reuses_native_routes(tmp_path):
    source = ALERT.read_text()
    # Execute the actual chooser entry and lifecycle logic against fake views/host.
    methods = source.split("    private Integer quickAttachmentTab;", 1)[1]
    methods = methods.split("    /** Shared route for the original strip", 1)[0]
    methods = methods.replace("app.heartgram.attachments.QuickAttachmentGrid", "QuickAttachmentGrid")
    methods = methods.replace("app.heartgram.HeartGramPrefs", "HeartGramPrefs")
    run_fixture(tmp_path, '''
import java.util.*;
import java.util.function.*;
class Fixture {
    static final int LAYOUT_TYPE_POLL = 9, LAYOUT_TYPE_MUSIC = 3, LAYOUT_TYPE_DOCUMENTS = 4;
    static class BasePermissionsActivity { static final int REQUEST_CODE_EXTERNAL_STORAGE = 42; }
    static class Activity {
        boolean finishing, destroyed;
        String[] permissions;
        boolean isFinishing() { return finishing; }
        boolean isDestroyed() { return destroyed; }
        void requestPermissions(String[] p, int code) { assert code == 42; permissions = p; }
        PackageManager getPackageManager() { return new PackageManager(); }
    }
    static class PackageManager {
        static final String FEATURE_CAMERA_ANY = "camera";
        boolean hasSystemFeature(String feature) { return cameraAvailable; }
    }
    static class ChatActivity {
        Activity activity = new Activity();
        Activity getParentActivity() { return activity; }
    }
    static class ButtonsAdapter {
        int galleryButton=0, documentButton=1, musicButton=2, locationButton=3, contactButton=4, pollButton=5;
    }
    static class HeartGramPrefs {
        static boolean enabled;
        static String value = QuickAttachmentGrid.DEFAULT_ACTIONS;
        static HeartGramPrefs prefs() { return new HeartGramPrefs(); }
        boolean getBoolean(String k, boolean def) { assert k.equals("attachment_quick_grid") && !def; return enabled; }
        String getString(String k, String def) { assert k.equals(QuickAttachmentGrid.KEY); return value; }
    }
    static class QuickAttachmentGrid {
        static final String KEY = "attachment_grid_actions";
        static final String DEFAULT_ACTIONS = app.heartgram.attachments.QuickAttachmentOrder.DEFAULT_ACTIONS;
        static List<String> actions;
        static Consumer<String> callback;
        static boolean show(ChatActivity fragment, Object colors, List<String> available, Consumer<String> onAction) {
            actions = available;
            callback = onAction;
            return !available.isEmpty();
        }
    }
    static class AndroidUtilities {
        static Runnable pending;
        static void runOnUIThread(Runnable r) { pending = r; }
    }
    ChatActivity baseFragment = new ChatActivity();
    ButtonsAdapter buttonsAdapter = new ButtonsAdapter();
    Object resourcesProvider, editingMessageObject;
    final Object photoLayout = new Object();
    Object currentAttachLayout = photoLayout;
    boolean fileGranted, musicGranted;
    boolean typeButtonsAvailable=true, isPollAttach, isStickerMode, isPhotoPicker;
    static boolean cameraAvailable=true;
    boolean photosEnabled=true, videosEnabled=true, restrictEphemeralMessageTypes;
    boolean documentsEnabled=true, musicEnabled=true, plainTextEnabled=true, pollsEnabled=true;
    boolean showing, dismissed;
    int avatarPicker, launched, showCount, cameraCount;
    boolean isShowing() { return showing; }
    boolean isDismissed() { return dismissed; }
    void performAttachmentAction(int tab, Activity activity, boolean fromQuick) { assert fromQuick; launched = tab; }
    boolean checkMusicPermission(Activity host) { return musicGranted; }
    boolean checkPhotoAndDocumentsPermission(Activity host) { return fileGranted; }
    void openAudioLayout(boolean select) { assert select; launched = LAYOUT_TYPE_MUSIC; }
    void openDocumentsLayout(boolean select) { assert select; launched = LAYOUT_TYPE_DOCUMENTS; }
    void full() { showCount++; showing = true; }
    void camera() { cameraCount++; }
    boolean start() { return showQuickAttachmentGrid(this::full, this::camera); }
    private Integer quickAttachmentTab;
    BODY
    public static void main(String[] args) {
        Fixture f = new Fixture();
        assert !f.start();
        HeartGramPrefs.enabled=true;
        f.editingMessageObject = new Object();
        assert !f.start();
        f.editingMessageObject = null;
        assert f.start();
        assert QuickAttachmentGrid.actions.equals(List.of("gallery","camera","file","music","location","contact"));
        QuickAttachmentGrid.callback.accept(null);
        assert f.showCount == 1 && f.quickAttachmentTab == null;
        f.showing = false;
        f.documentsEnabled = false;
        f.plainTextEnabled = false;
        cameraAvailable = false;
        HeartGramPrefs.value = "poll,unknown,file,poll,camera, location ,music,contact,gallery";
        assert f.start();
        assert QuickAttachmentGrid.actions.equals(List.of("poll","music"));
        QuickAttachmentGrid.callback.accept("poll");
        assert f.launched == 0 && f.quickAttachmentTab == LAYOUT_TYPE_POLL;
        f.finishQuickAttachmentSelection();
        assert f.quickAttachmentTab == null;
        AndroidUtilities.pending.run();
        assert f.launched == LAYOUT_TYPE_POLL;
        f.showing = false;
        assert f.start();
        QuickAttachmentGrid.callback.accept("music");
        f.finishQuickAttachmentSelection();
        f.dismissed = true;
        AndroidUtilities.pending.run();
        assert f.launched == LAYOUT_TYPE_POLL : "don't dispatch into a closing sheet";
        f.dismissed = false;
        f.showing = false;
        f.musicEnabled = false;
        f.pollsEnabled = false;
        assert !f.start() : "no usable shortcut falls straight through to the strip";
        cameraAvailable = true;
        HeartGramPrefs.value = "camera";
        assert f.start();
        QuickAttachmentGrid.callback.accept("camera");
        assert f.cameraCount == 1 && f.quickAttachmentTab == null;

        var activity = f.baseFragment.getParentActivity();
        f.showing = true;
        f.documentsEnabled = f.musicEnabled = true;
        f.requestAttachmentStoragePermission(activity, LAYOUT_TYPE_DOCUMENTS, true, "file");
        assert activity.permissions[0].equals("file");
        f.resumeQuickAttachmentAfterStoragePermission(); // denied
        assert f.launched == LAYOUT_TYPE_POLL;
        f.fileGranted = true;
        f.resumeQuickAttachmentAfterStoragePermission();
        assert f.launched == LAYOUT_TYPE_POLL : "denial consumes the pending action";
        f.requestAttachmentStoragePermission(activity, LAYOUT_TYPE_DOCUMENTS, false, "file");
        f.resumeQuickAttachmentAfterStoragePermission();
        assert f.launched == LAYOUT_TYPE_POLL : "native strip is unaffected";
        f.requestAttachmentStoragePermission(activity, LAYOUT_TYPE_DOCUMENTS, true, "file");
        f.resumeQuickAttachmentAfterStoragePermission();
        assert f.launched == LAYOUT_TYPE_DOCUMENTS;
        f.requestAttachmentStoragePermission(activity, LAYOUT_TYPE_MUSIC, true, "audio");
        f.musicGranted = true;
        f.dismissed = true;
        f.resumeQuickAttachmentAfterStoragePermission();
        assert f.launched == LAYOUT_TYPE_DOCUMENTS;
        f.dismissed = false;
        f.requestAttachmentStoragePermission(activity, LAYOUT_TYPE_MUSIC, true, "audio");
        f.currentAttachLayout = new Object();
        f.resumeQuickAttachmentAfterStoragePermission();
        assert f.launched == LAYOUT_TYPE_DOCUMENTS : "don't override a changed tab";
        f.currentAttachLayout = f.photoLayout;
        f.requestAttachmentStoragePermission(activity, LAYOUT_TYPE_MUSIC, true, "audio");
        f.resumeQuickAttachmentAfterStoragePermission();
        assert f.launched == LAYOUT_TYPE_MUSIC;
    }
}
'''.replace("    BODY", methods), QUICK / "QuickAttachmentOrder.java")
    assert "performAttachmentAction((Integer) view.getTag()" in source
    end = source.split("openAnimationEnd = () -> {", 1)[1].split("};", 1)[0]
    assert "finishQuickAttachmentSelection();" in end, "custom spring does not invoke onOpenAnimationEnd"
    for action in ("openDocumentsLayout(true)", "openAudioLayout(true)", "openContactsLayout()", "showPollLayout(true, null)"):
        assert action in source.split("private void performAttachmentAction", 1)[1].split("public static final int EDITMEDIA", 1)[0]


def test_battery_saver_policy_reads_effective_state_only(tmp_path):
    method = PREFS.read_text().split("    public static boolean reduceHeavyEffects()", 1)[1]
    method = method.split("    public static boolean weakDeviceMode()", 1)[0]
    run_fixture(tmp_path, '''
class Fixture {
    static class Context {
        static final String POWER_SERVICE = "power";
        PowerManager manager;
        Object getSystemService(String key) { assert key.equals(POWER_SERVICE); return manager; }
    }
    static class PowerManager {
        boolean on;
        boolean isPowerSaveMode() { return on; }
    }
    static class ApplicationLoader {
        static Context applicationContext;
    }
    static boolean optIn;
    static Fixture prefs() { return new Fixture(); }
    boolean getBoolean(String name, boolean def) {
        assert name.equals("battery_saver_effects") && !def;
        return optIn;
    }
    public static boolean reduceHeavyEffects() METHOD
    public static void main(String[] args) {
        assert !reduceHeavyEffects();
        Context c = ApplicationLoader.applicationContext = new Context();
        c.manager = new PowerManager();
        c.manager.on = true;
        assert !reduceHeavyEffects();
        optIn = true;
        assert reduceHeavyEffects();
        c.manager.on = false;
        assert !reduceHeavyEffects();
        c.manager.on = true;
        assert reduceHeavyEffects();
        c.manager = null;
        assert !reduceHeavyEffects();
        assert optIn : "never change stored settings";
    }
}
'''.replace("METHOD", method))


def test_grid_strings_have_matching_localized_labels():
    en = ElementTree.parse(MAIN / "res/values/hg4_visuals_strings.xml").getroot()
    ru = ElementTree.parse(MAIN / "res/values-ru/hg4_visuals_strings.xml").getroot()
    assert [s.attrib["name"] for s in en] == [s.attrib["name"] for s in ru]
    assert [s.text.count("%1$s") for s in en] == [s.text.count("%1$s") for s in ru]
