"""Host-side visual feature regressions. Device permission dialogs/rendering need Android."""
from pathlib import Path
import shutil
import subprocess

import pytest

MAIN = Path(__file__).resolve().parents[1] / "TMessagesProj/src/main"
JAVA = MAIN / "java"
PREFS = JAVA / "app/heartgram/HeartGramPrefs.java"


def run_fixture(tmp_path, text, *extra):
    if not shutil.which("javac"):
        pytest.skip("JDK required")
    fixture = tmp_path / "Fixture.java"
    fixture.write_text(text)
    subprocess.run(["javac", "-d", str(tmp_path), str(fixture), *map(str, extra)], check=True)
    subprocess.run(["java", "-ea", "-cp", str(tmp_path), "Fixture"], check=True)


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
