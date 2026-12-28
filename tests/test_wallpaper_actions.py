"""Video selection should open a draft only for a valid result from our own picker."""
from test_hg4_visuals import JAVA, run_fixture


def test_wallpaper_picker_result_routes_only_valid_selections(tmp_path):
    editor = (JAVA / "app/heartgram/settings/MessageBackgroundActivity.java").read_text(encoding="utf-8")
    theme = (JAVA / "org/telegram/ui/ThemeActivity.java").read_text(encoding="utf-8")
    parse = editor[editor.index("public static Uri videoResult("):editor.index("@Override public void onActivityResultFragment(")]
    result = theme[theme.index("public void onActivityResultFragment("):].split("\n    }", 1)[0]
    assert "MessageBackgroundActivity.pickVideo(this, PICK_WALLPAPER_VIDEO)" in theme
    assert "VideoWallpaper.save" not in editor.split("private void setPickedVideo(", 1)[1].split("\n    }", 1)[0]
    run_fixture(tmp_path, """
class Parent { public void onActivityResultFragment(int request, int result, Fixture.Intent data) {} }
class Fixture extends Parent {
    static final int PICK_WALLPAPER_VIDEO = 29426;
    record Uri(String getScheme) {}
    record Intent(Uri getData) {}
    static class MessageBackgroundActivity {
        static Uri wallpaper(Uri picked) { return picked; }
        """ + parse.replace("android.app.Activity.RESULT_OK", "(-1)") + """
    }
    boolean closing, attached = true;
    boolean isFinishing() { return closing; }
    Object getParentActivity() { return attached ? this : null; }
    Uri draft;
    void presentFragment(Uri picked) { assert draft == null; draft = picked; }
    """ + result + """
    }
    public static void main(String[] args) {
        var host = new Fixture();
        var valid = new Intent(new Uri("content"));
        int id = PICK_WALLPAPER_VIDEO;
        host.onActivityResultFragment(id - 1, -1, valid);
        host.onActivityResultFragment(id, 0, valid);
        host.onActivityResultFragment(id, -1, null);
        host.onActivityResultFragment(id, -1, new Intent(null));
        host.onActivityResultFragment(id, -1, new Intent(new Uri("file")));
        host.closing = true;
        host.onActivityResultFragment(id, -1, valid);
        host.closing = false;
        host.attached = false;
        host.onActivityResultFragment(id, -1, valid);
        assert host.draft == null;
        host.attached = true;
        host.onActivityResultFragment(id, -1, valid);
        assert host.draft == valid.getData();
    }
}
""")
