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
    placeholder = re.search(r'drawDrawable\(canvas, staticThumbDrawable, (\(int\) \([^)]*\)), null, thumbOrientation, thumbInvert, backgroundThreadDrawHolder\);', receiver).group(1)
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
    void checkReceiver(float overrideAlpha, int expected) { check(PLACEHOLDER, expected); }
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
}'''.replace('SETTER', setter).replace('COLOR', color).replace('PLACEHOLDER', placeholder)
    java = tmp_path / 'AvatarRenderCheck.java'
    java.write_text(case)
    subprocess.run(['javac', str(java)], check=True)
    subprocess.run(['java', '-cp', str(tmp_path), 'AvatarRenderCheck'], check=True)
