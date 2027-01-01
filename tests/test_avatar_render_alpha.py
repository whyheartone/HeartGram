"""Exercise the placeholder opacity path on the JVM without an Android graphics runtime."""
from pathlib import Path
import re
import subprocess


SRC = Path('TMessagesProj/src/main/java/org/telegram')


def test_placeholder_render_alpha(tmp_path):
    avatar = (SRC / 'ui/Components/AvatarDrawable.java').read_text()
    receiver = (SRC / 'messenger/ImageReceiver.java').read_text()
    setter = re.search(r'public void setAlpha\(int alpha\) \{[^{}]+\}', avatar).group()
    color = re.search(r'namePaint\.setColor\((ColorUtils\.setAlphaComponent\(getThemedColor\(Theme\.key_avatar_text\), alpha\))\);', avatar).group(1)
    # Telegram 13.5 no longer passes a background draw holder. Extract the alpha
    # argument from both placeholder paths without depending on trailing parameters.
    placeholders = re.findall(r'drawDrawable\(canvas,\s*staticThumbDrawable,\s*([^,]+),', receiver)
    assert len(placeholders) == 2, "expected both the shader and plain placeholder paths"
    case = '''class AvatarRenderCheck {
    int alpha = 255;
    static class Theme { static int key_avatar_text; }
    int getThemedColor(int key) { return 0xff654321; }
    // AndroidX ColorUtils' public 8-bit alpha contract; not an Android draw test.
    static class ColorUtils {
        static int setAlphaComponent(int color, int a) {
            if (a < 0 || a > 255) throw new IllegalArgumentException("alpha must be between 0 and 255");
            return (color & 0x00ffffff) | (a << 24);
        }
    }
    SETTER
    void check(int supplied, int expected) {
        setAlpha(supplied);
        if (COLOR != ((expected << 24) | 0x654321)) throw new AssertionError(supplied);
    }
    void checkReceiver(float overrideAlpha, int expected) { CHECKS }
    public static void main(String[] args) {
        AvatarRenderCheck c = new AvatarRenderCheck();
        for (int i = 0; i <= 255; ++i) c.check(i, i);
        c.checkReceiver(1.05f, 255); c.checkReceiver(-.05f, 0);
        c.checkReceiver(0.5f, 127); c.checkReceiver(1f, 255);
        c.checkReceiver(Float.POSITIVE_INFINITY, 255); c.checkReceiver(Float.NEGATIVE_INFINITY, 0);
        c.checkReceiver(Float.NaN, 0); c.checkReceiver(.75f, 191);
        c.check(Integer.MAX_VALUE, 255); c.check(Integer.MIN_VALUE, 0);
        c.check(256, 255); c.check(-1, 0); c.check(197, 197);
    }
}'''.replace('SETTER', setter).replace('COLOR', color).replace('CHECKS', '\n'.join(
        f'check({alpha}, expected);' for alpha in placeholders
    ))
    java = tmp_path / 'AvatarRenderCheck.java'
    java.write_text(case)
    subprocess.run(['javac', str(java)], check=True)
    subprocess.run(['java', '-cp', str(tmp_path), 'AvatarRenderCheck'], check=True)


def test_next_channel_avatar_scales_with_user_corners(tmp_path):
    from test_hg4_websupport import run_java

    source = (SRC / 'ui/ChatPullingDownDrawable.java').read_text(encoding="utf-8")
    start = source.index('    private int avatarRadius(')
    method = source[start:source.index('\n    }', start) + 6]
    run_java(tmp_path, [], {"app.exteraless.appearance.AppearanceConfig": """
        public class AppearanceConfig {
            public static int getAvatarCorners(float size) {return (int)(size / 4f);}
        }
    """}, """
        class ChannelAvatar {
            boolean isTopic, drawFolderBackground, emptyStub;
            METHOD
            public static void main(String[] args) {
                ChannelAvatar preview = new ChannelAvatar();
                for (int mode = 0; mode < 4; mode++) {
                    preview.isTopic = mode == 1;
                    preview.drawFolderBackground = mode == 2;
                    preview.emptyStub = mode == 3;
                    for (int size : new int[]{8, 40, 56, 120}) {
                        if (preview.avatarRadius(size) != size / (mode == 0 ? 4 : 2))
                            throw new AssertionError(mode + "/" + size);
                    }
                }
            }
        }
    """.replace("METHOD", method), "ChannelAvatar")
