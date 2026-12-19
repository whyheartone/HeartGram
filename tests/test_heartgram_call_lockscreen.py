"""Lockscreen policy tests using the real Java methods and fake Android state."""
from pathlib import Path
import subprocess

JAVA = Path("TMessagesProj/src/main/java")
VOIP = JAVA / "org/telegram/messenger/voip"


def test_calls_use_normal_notification_when_fullscreen_is_denied(tmp_path):
    source = (VOIP / "VoIPPreNotificationService.java").read_text()
    policy = source[source.index("    private static boolean isMiuiLockscreenAllowed"):source.index("    public static final class State")]
    check = tmp_path / "LockscreenPolicyCheck.java"
    check.write_text(r"""public class LockscreenPolicyCheck {
    static final class XiaomiUtilities {
        static boolean miui, allowed;
        static int OP_SHOW_WHEN_LOCKED = 10020;
        static boolean isMIUI() { return miui; }
        static boolean isCustomPermissionGranted(int ignored) { return allowed; }
    }
    static final class Build {
        static final class VERSION { static int SDK_INT; }
        static final class VERSION_CODES { static final int S = 31, UPSIDE_DOWN_CAKE = 34; }
    }
    static final class KeyguardManager {
        boolean locked;
        boolean inKeyguardRestrictedInputMode() { return locked; }
    }
    static final class Context {
        static final String KEYGUARD_SERVICE = "keyguard";
        KeyguardManager keyguard;
        Object getSystemService(String service) { return keyguard; }
    }
    static final class NotificationManager {
        boolean allowed;
        int reads;
        boolean canUseFullScreenIntent() { reads++; return allowed; }
    }
POLICY
    public static void main(String[] args) {
        int cases = 0;
        for (int api : new int[]{24,25,26,30,31,32,33,34,35,36,37}) {
            for (int bits=0;bits<64;bits++) {
                 Build.VERSION.SDK_INT = api;
                 XiaomiUtilities.miui = (bits & 1)!=0;
                 XiaomiUtilities.allowed = (bits & 2)!=0;
                 Context context = new Context();
                 NotificationManager nm = new NotificationManager();
                 nm.allowed = (bits & 4)!=0;
                 boolean locked = (bits & 8)!=0;
                 if ((bits & 16)==0) {
                     context.keyguard = new KeyguardManager();
                     context.keyguard.locked = locked;
                 }
                 NotificationManager service = (bits & 32)==0 ? nm : null;
                 boolean miuiDenied = XiaomiUtilities.miui && !XiaomiUtilities.allowed;
                 boolean expectedFsi = !miuiDenied && (api<34 || service!=null && nm.allowed);
                 boolean attached = canUseFullScreenIntent(service);
                 if (attached != expectedFsi) throw new AssertionError(api+":"+bits+" FSI");
                 // Permission may flip after FSI setup. CallStyle uses the same decision.
                 nm.allowed = !nm.allowed;
                 if (canUseCallStyle(attached) != (api>=31 && expectedFsi)) throw new AssertionError(api+":"+bits+" CallStyle");
                 if (nm.reads != (api>=34 && service!=null ? 1 : 0)) throw new AssertionError(api+":"+bits+" reads");
                 if (isMiuiLockscreenBlocked(context) != (context.keyguard!=null && locked && miuiDenied)) throw new AssertionError(api+":"+bits+" keyguard");
                 cases++;
            }
        }
        System.out.println(cases+" Java cases passed");
    }
}
""".replace("POLICY", policy), encoding="utf-8")
    subprocess.run(["javac", "-encoding", "UTF-8", str(check)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "LockscreenPolicyCheck"], check=True)

    for name in ("VoIPPreNotificationService.java", "VoIPService.java"):
        service = (VOIP / name).read_text()
        assert "if (notificationsDisabled && " in service
        assert "isMiuiLockscreenBlocked(" in service
    assert "canUseCallStyle(canUseFullScreenIntent)" in source
    assert "canUseCallStyle(canUseFullScreenIntent)" in (VOIP / "VoIPGroupNotification.java").read_text()


def test_opening_lockscreen_settings_counts_as_prompt_without_granting():
    source = (JAVA / "org/telegram/ui/DialogsActivity.java").read_text()
    for setting, string in (("askedAboutMiuiLockscreen", "PermissionXiaomiLockscreen"),
                            ("askedAboutFSILockscreen", "PermissionFSILockscreen")):
        message = source.index(f".setMessage(getString(R.string.{string}))")
        positive, negative = (
            source.index(f".set{name}Button", message) for name in ("Positive", "Negative")
        )
        system_handoff = source[positive:negative]
        noted = system_handoff.index(f'putBoolean("{setting}", true).apply()')
        assert noted < system_handoff.index("startActivity")
