"""Host-side contract for the editor and the exact colors used by MessageDrawable."""

import re

from test_hg4_websupport import JAVA, run_java

SETTINGS = JAVA / "app/heartgram/settings"


def test_theme_defaults_direction_opacity_contrast_and_overlay(tmp_path):
    run_java(tmp_path, [SETTINGS / "MessagePalette.java"], {}, """
        import app.heartgram.settings.MessagePalette.Bubble;

        public class PaletteCheck {
            static void check(boolean ok) {
                if (!ok) throw new AssertionError();
            }
            static double component(int v) {
                double x = (v & 255) / 255.0;
                return x < 0.04045 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4);
            }
            static double luma(int v) {
                return .05 + .2126 * component(v >> 16) + .7152 * component(v >> 8) + .0722 * component(v);
            }
            static MessagePalette wallpaper(int dim, int tint) {
                return new MessagePalette(false, false, MessagePalette.DEFAULT_BUBBLE,
                        MessagePalette.DEFAULT_BUBBLE, dim, tint, false);
            }
            public static void main(String[] args) {
                var defaults = MessagePalette.DEFAULT;
                check(defaults.bubble(true, true) == null && defaults.bubble(false, false) == null);
                check(defaults.incoming().equals(new Bubble(0, 100, 0)) && defaults.overlay(-1) == 0);
                Bubble in = new Bubble(0, 65, 0), out = new Bubble(0x102030, 120, -5);
                for (boolean editOut : new boolean[]{true, false}) {
                    for (int opacity = 20; opacity <= 100; opacity += 5) {
                        var changed = new MessagePalette(!editOut, !editOut, editOut, editOut,
                                editOut ? in : in.withOpacity(opacity), editOut ? out.withOpacity(opacity) : out, 0, 0, false);
                        check(changed.enabled() && changed.bubble(editOut, false).opacity() == opacity);
                        check(changed.bubble(!editOut, false) == null && changed.bubble(!editOut, true) == null);
                        check((editOut ? changed.incoming() : changed.outgoing()) == (editOut ? in : out));
                    }
                }
                var monet = new MessagePalette(true, false, in, out, -20, 70, true);
                check(monet.wallpaperDim() == 0 && monet.wallpaperTint() == 40);
                check(monet.bubble(false, false) == null && monet.bubble(true, true) == out);
                check(monet.bubble(false, true) == in);
                check(in.fill(0x99445566, false) == 0x99445566);
                check(out.color() == 0xff102030 && out.opacity() == 100 && out.dim() == -5);
                check(new Bubble(0, 0, 150).equals(new Bubble(0, 20, 100)));
                check(new MessagePalette(true, true, in, out, 0, 0, false).bubble(false, false) == in);
                check(new Bubble(0, 85, 25).fill(0xff204060, false) == 0xff183048);
                check(in.alpha(0) == 0 && in.alpha(255) == 166 && in.alpha(128) == 83);
                check(wallpaper(100, 40).overlay(0xffcc0033) == 0xff000000);
                check(wallpaper(0, 40).overlay(0xffcc0033) == 0x66cc0033);
                check(wallpaper(50, 0).overlay(-1) == 0x80000000);
                check(wallpaper(50, 40).overlay(0xff7000e0) == 0xb3200040);
                var white = in.withColor(0xffffffff);
                // Monet dark uses gray n1_800 for the body, even darker n1_900 for the time.
                for (Bubble style : new Bubble[]{white, in}) {
                    for (int opacity = 20; opacity <= 100; ++opacity) {
                        var current = style.withOpacity(opacity);
                        check(current.foreground(0xffeeeeee, 0xff303030, false, false) == 0xff121418);
                        check(current.foreground(0xffeeeeee, 0x88303030, false, false) == 0xff121418);
                        check(current.foreground(0xffeeeeee, 0xff000000, false, false) == 0xff000000);
                        check(current.foreground(0xffeeeeee, 0x88191919, true, false) == 0xff191919);
                        check(current.foreground(0xffeeeeee, 0x88004a94, false, true) == 0xff004a94);
                        check(current.withText(MessagePalette.TEXT_THEME)
                                .foreground(0xffeeeeee, 0x88303030, false, false) == 0x88303030);
                    }
                }
                check(in.foreground(0xff121418, 0x88dddddd, false, false) == 0xffffffff);
                check(white.fill(0, false) == 0xffffffff && white.withOpacity(20).fill(0, false) == 0xffffffff);
                check(white.foreground(0, -1, false, false) != -1);
                check(white.withText(MessagePalette.TEXT_THEME).foreground(0, -1, false, false) == -1);
                check(white.withText(MessagePalette.TEXT_LIGHT).foreground(0, 0xff123456, false, false) == -1);
                check(white.withText(MessagePalette.TEXT_DARK).foreground(0, -1, false, false) == 0xff121418);
                check(white.withBrightness(150).dim() == -100 && white.withBrightness(-150).dim() == 100);
                check(white.withBrightness(-100).fill(0, false) == 0xff000000);
                check(out.withBrightness(100).fill(0, false) == 0xffffffff);
                check(out.withText(-5).text() == MessagePalette.TEXT_AUTO);
                check(out.withText(3).withOpacity(45).withBrightness(50).withColor(0x887766)
                        .equals(new Bubble(0xff887766,45,-50,MessagePalette.TEXT_DARK)));
                // A pale bio link and a light outgoing bubble from the same dark theme.
                int profile = 0xffd4e3f5, surface = 0xffdfdad9, oldTeal = 0xff235165;
                check(in.linkForeground(0xff222222, profile) == profile);
                int sky = in.linkForeground(surface, profile);
                check((sky >>> 24) == 255 && luma(sky) > luma(oldTeal));
                check((sky & 255) > ((sky >> 8) & 255) && ((sky >> 8) & 255) > ((sky >> 16) & 255));
                double ratio = luma(surface) / luma(sky);
                check(ratio >= 4.5 && ratio < 4.6);
                check(luma(white.linkForeground(0, profile)) > luma(sky));
                check(in.withText(MessagePalette.TEXT_DARK).linkForeground(surface, profile) == sky);
                check(luma(in.linkForeground(0xff222222, oldTeal)) > .65);
                var cache = new MessagePalette.FillCache();
                var random = new java.util.Random(417);
                for (int i = 0; i < 2048; ++i) {
                    int fg = random.nextInt() | 0xff000000;
                    int bg = random.nextInt() | 0xff000000;
                    var bubble = i % 2 == 0 ? new Bubble(0, 100, 20) : new Bubble(bg, 60, i % 201 - 100);
                    for (int j = 0; j < 4; ++j) {
                        int color = random.nextInt() | 0xff000000;
                        int resolved = cache.resolve(bubble, j, color, i % 3 == 0);
                        check((resolved >>> 24) == 255);
                        check(resolved == bubble.fill(color, i % 3 == 0));
                        check(resolved == cache.resolve(bubble, j, color, i % 3 == 0));
                        int ink = bubble.foreground(color, fg, j == 1, j == 2);
                        check(bubble.withOpacity(20).foreground(color, fg, j == 1, j == 2) == ink);
                        check(bubble.withOpacity(100).foreground(color, fg, j == 1, j == 2) == ink);
                        double a = luma(bubble.fill(color, false)), b = luma(ink);
                        double link = luma(bubble.linkForeground(color, fg));
                        check(Math.max(a, link) / Math.min(a, link) >= 4.5 - 1e-10);
                        check(Math.max(a, b) / Math.min(a, b) >= 4.5 - 1e-10);
                    }
                }
                check(cache.resolve(out, 1, 0xff000000, true) != cache.resolve(out, 1, 0xff000000, false));
            }
        }
    """, "app.heartgram.settings.PaletteCheck")


def test_translucent_selection_preserves_alpha_on_press_release_and_reversal(tmp_path):
    ui = JAVA / "org/telegram/ui"
    animator = (ui / "Components/AnimatedFloat.java").read_text()
    animator = animator[animator.index("public class AnimatedFloat"):]
    cell = (ui / "Cells/ChatMessageCell.java").read_text()
    start = cell.index("    private void drawTranslucentSelection(")
    draw = cell[start:cell.index("\n    }", start)+6]
    run_java(tmp_path, [SETTINGS / "MessagePalette.java"], {}, """
    class View { void invalidate() {} }
    public class SelectionCheck extends View {
        interface TimeInterpolator { float getInterpolation(float f); }
        static class CubicBezierInterpolator {
            static TimeInterpolator DEFAULT = f -> f, EASE_OUT_QUINT = f -> 1-(float)Math.pow(1-f,5);
        }
        static class SystemClock { static long now; static long elapsedRealtime(){return now;} }
        static class MathUtils { static float clamp(float x,float a,float b){return Math.min(b,Math.max(a,x));} }
        static class AndroidUtilities { static float lerp(float a,float b,float t){return a+(b-a)*t;} }
        static ANIMATOR
        AnimatedFloat bubblePress;
        int MORPH_BUBBLE;
        boolean morphDraws(int flags) {return true;}
        boolean isHighlightedAnimated;
        float selectedBackgroundProgress, currentSelectedBackgroundAlpha;
        float getHighlightAlpha(){return .4f;}
        Object backgroundCacheParams;
        static class Canvas {}
        static class Layer {
            int drawn, alpha;
            void setAlpha(int a){alpha=a;}
            void drawCached(Canvas c,Object p){drawn=alpha;}
        }
        Layer currentBackgroundDrawable=new Layer(), currentBackgroundSelectedDrawable=new Layer();
        DRAW
        static void check(boolean ok){if(!ok)throw new AssertionError();}
        int sample(int ms,boolean pressed) {
            SystemClock.now=ms;
            currentBackgroundDrawable.drawn=currentBackgroundSelectedDrawable.drawn=0;
            drawTranslucentSelection(new Canvas(),new MessagePalette.Bubble(0,55,0),1f,pressed);
            return currentBackgroundSelectedDrawable.drawn;
        }
        void run() {
            for(int opacity=20;opacity<100;opacity++) {
                var style=new MessagePalette.Bubble(0,opacity,0);
                for(int total=0;total<=255;total+=5) for(int top=0;top<=total;top++){
                    int base=style.baseAlphaUnderSelection(total,top);
                    check(base>=0 && base<=total);
                    double visible=style.alpha(top)+style.alpha(base)*(1-style.alpha(top)/255.0);
                    check(Math.abs(visible-style.alpha(total))<=1.01);
                }
            }
            check(sample(0,true)==0);
            int mid=sample(40,true);
            check(mid>0 && mid<255 && sample(40,false)==mid);
            check(sample(90,false)<mid && sample(230,false)==0);
            sample(250,true);
            check(sample(450,true)==255 && currentBackgroundDrawable.drawn==0);
            check(sample(460,false)==255 && sample(670,false)==0);
            selectedBackgroundProgress=.2f;
            check(sample(700,false)==51);
            isHighlightedAnimated=true;
            check(sample(710,false)==102);
        }
        public static void main(String[] args){new SelectionCheck().run();}
    }
    """.replace("ANIMATOR", animator).replace("DRAW", draw), "app.heartgram.settings.SelectionCheck")


def test_preview_and_chat_use_the_same_visible_direction_ink(tmp_path):
    source = (SETTINGS / "BubbleColors.java").read_text(encoding="utf-8")
    keys = sorted(set(re.findall(r"\bkey_chat_\w+", source)) | {"key_windowBackgroundWhiteLinkText"})
    drawables = sorted(set(re.findall(r"\bkey_drawable_\w+", source)))
    constants = "".join(f"public static final int {key}={i};" for i, key in enumerate(keys))
    constants += "".join(f'public static final String {key}="{key}";' for key in drawables)
    run_java(tmp_path, [SETTINGS / "MessagePalette.java", SETTINGS / "BubbleColors.java"], {
        "org.telegram.ui.ActionBar.Theme": "public class Theme {" + constants + """
            public static int colorsCount = 256, gradient;
            public static int profile = 0xffd4e3f5, outgoingFill = 0xffdfdad9;
            public static boolean compact, monet = true;
            public interface ResourcesProvider {
                int getColor(int key);
                int getCurrentColor(int key);
                boolean hasGradientService();
                default boolean isCompactMode() { return compact; }
                default boolean isMonet() { return monet; }
            }
            public static int getColor(int key) {
                if (key == key_chat_messageLinkIn) return profile;
                if (key == key_windowBackgroundWhiteLinkText) return 0xffcc88aa;
                return key == key_chat_outBubble ? outgoingFill : 0xff171717;
            }
            public static int getCurrentColor(int key) { return key == key_chat_outBubbleGradient1 ? gradient : 0; }
            public static boolean hasGradientService() { return true; }
        }""",
        "app.heartgram.settings.ChatAppearance": """class ChatAppearance {
            static MessagePalette saved = MessagePalette.DEFAULT;
            static MessagePalette get() { return saved; }
        }""",
        "android.graphics.PorterDuff": "public class PorterDuff { public enum Mode { SRC_IN } }",
        "android.graphics.PorterDuffColorFilter": "public record PorterDuffColorFilter(int color, PorterDuff.Mode mode) {}",
        "android.graphics.drawable.Drawable": """public abstract class Drawable {
            public static abstract class ConstantState { public abstract Drawable newDrawable(); }
            public abstract ConstantState getConstantState();
            public abstract Drawable mutate();
            public abstract void setColorFilter(android.graphics.PorterDuffColorFilter color);
        }""",
    }, """
        import static org.telegram.ui.ActionBar.Theme.*;
        public class Ink {
            static void check(boolean ok) { if (!ok) throw new AssertionError(); }
            public static void main(String[] args) {
                var provider = (BubbleColors.Source) BubbleColors.themePreview(null);
                check(BubbleColors.themePreview(provider) == provider);
                var preview = provider.bubbleColors();
                var chat = new BubbleColors(provider);
                int out = key_chat_messageTextOut, in = key_chat_messageTextIn;
                int gray = 0xff303030;
                check(preview.color(out, gray) == gray);
                var bubble = MessagePalette.DEFAULT_BUBBLE.withOpacity(65);
                int urlOut = key_chat_messageLinkOut, teal = 0xff235165;
                int sky = bubble.linkForeground(outgoingFill, profile);
                check(preview.color(urlOut, teal) == sky && chat.color(urlOut, teal) == sky);
                outgoingFill = 0xff222222;
                check(chat.color(urlOut, teal) == profile);
                profile = 0xfffdd4eb;
                check(chat.color(urlOut, teal) == profile);
                profile = 0xffd4e3f5;
                outgoingFill = 0xffdfdad9;
                check(chat.color(urlOut, teal) == sky);
                var peer = new BubbleColors.Source() {
                    public BubbleColors bubbleColors() { return new BubbleColors(this); }
                    public boolean useAppLinkPalette() { return false; }
                    public int getColor(int key) { return provider.getColor(key); }
                    public int getCurrentColor(int key) { return provider.getCurrentColor(key); }
                    public boolean hasGradientService() { return false; }
                };
                check(peer.bubbleColors().color(urlOut, teal) == teal);
                var draft = new MessagePalette(false, false, true, false, bubble, bubble, 0, 0, false);
                preview.preview(draft);
                check(preview.color(out, gray) == 0xff121418 && preview.color(in, gray) == gray);
                check(chat.color(out, gray) == gray);
                ChatAppearance.saved = draft;
                check(chat.color(out, gray) == preview.color(out, gray));
                check(chat.color(urlOut, teal) == sky && preview.color(urlOut, teal) == sky);
                compact = true;
                check(preview.color(out, gray) == gray);
                check(preview.color(urlOut, teal) == teal);
                compact = false;
                monet = false;
                check(chat.color(out, gray) == gray);
                check(chat.color(urlOut, teal) == teal);
                monet = true;
                gradient = 0xff111111;
                check(chat.color(out, 0x88eeeeee) == 0xffeeeeee);
                check(chat.color(urlOut, teal) == teal);
                preview.preview(new MessagePalette(true, true, bubble, bubble.withColor(0xffffffff), 0, 0, false));
                check(preview.color(out, gray) == 0xff121418 && preview.color(in, gray) == -1);
                check(preview.color(key_chat_messageLinkIn, profile) == profile);
                check(preview.color(urlOut, teal) == bubble.linkForeground(0xffffffff, profile));
                gradient = 0;
                preview.preview(new MessagePalette(true, true, bubble,
                        bubble.withText(MessagePalette.TEXT_THEME), 0, 0, false));
                check(preview.color(urlOut, teal) == teal);
            }
        }
    """, "app.heartgram.settings.Ink")


def test_save_and_backup_restore_refresh_the_cached_palette(tmp_path):
    run_java(tmp_path, [SETTINGS / "MessagePalette.java", SETTINGS / "ChatAppearance.java"], {
        "org.telegram.messenger.AndroidUtilities": """public class AndroidUtilities {
            public static Runnable pending;
            public static void runOnUIThread(Runnable r){
                if (pending != null) throw new AssertionError("unnecessary redraw");
                pending = r;
            }
            public static void flush(){Runnable r = pending; pending = null; r.run();}
        }""",
        "org.telegram.messenger.NotificationCenter": """public class NotificationCenter {
            public static int chatAppearanceChanged = 9, events;
            public static NotificationCenter getGlobalInstance(){return new NotificationCenter();}
            public void postNotificationName(int id){
                if(id != chatAppearanceChanged) throw new AssertionError();
                events++;
            }
        }""",
        "org.telegram.messenger.ApplicationLoader": """public class ApplicationLoader {
            public static Object applicationContext;
        }""",
        "app.heartgram.HeartGramPrefs": """import android.content.SharedPreferences;
            public class HeartGramPrefs {
                static SharedPreferences p = new SharedPreferences();
                public static SharedPreferences prefs(){return p;}
            }""",
        "android.content.SharedPreferences": """import java.util.*;
            public class SharedPreferences {
                Map<String,Object> map = new HashMap<>();
                public interface OnSharedPreferenceChangeListener {
                    void onChanged(SharedPreferences prefs, String key);
                }
                OnSharedPreferenceChangeListener listener;
                public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {
                    if (listener != null) throw new AssertionError();
                    listener = l;
                }
                public int getInt(String k, int v){return (Integer)map.getOrDefault(k, v);}
                public boolean getBoolean(String k, boolean v){return (Boolean)map.getOrDefault(k, v);}
                public Editor edit(){return new Editor();}
                public class Editor {
                    Map<String,Object> changes = new HashMap<>();
                    public Editor putInt(String k,int v){changes.put(k,v);return this;}
                    public Editor putBoolean(String k,boolean v){changes.put(k,v);return this;}
                    public void apply(){
                        map.putAll(changes);
                        if (listener != null) changes.keySet().forEach(k -> listener.onChanged(SharedPreferences.this,k));
                    }
                }
            }""",
    }, """
        import org.telegram.messenger.AndroidUtilities;
        import org.telegram.messenger.NotificationCenter;
        import org.telegram.messenger.ApplicationLoader;
        import app.heartgram.HeartGramPrefs;
        import app.heartgram.settings.MessagePalette.Bubble;

        public class PrefsCheck {
            public static void main(String[] args) {
                if (ChatAppearance.get() != MessagePalette.DEFAULT) throw new AssertionError();
                ApplicationLoader.applicationContext = new Object();
                var value = new MessagePalette(true,true,new Bubble(-1,40,65).withBrightness(45).withText(2),
                        new Bubble(0xffe05566,75,15,3),20,25,true);
                ChatAppearance.save(value);
                if (!ChatAppearance.get().equals(value)) throw new AssertionError();
                var cached = ChatAppearance.get();
                HeartGramPrefs.prefs().edit().putBoolean("drawer_wallpaper", true).apply();
                if (ChatAppearance.get() != cached || AndroidUtilities.pending != null) throw new AssertionError();
                HeartGramPrefs.prefs().edit().putInt("bubble_in_opacity", 80).putInt("wallpaper_tint", 35).apply();
                AndroidUtilities.flush();
                if (NotificationCenter.events != 1) throw new AssertionError();
                var restored = ChatAppearance.get();
                if (!restored.incoming().equals(value.incoming().withOpacity(80)) || restored.wallpaperTint() != 35 ||
                        !restored.outgoing().equals(value.outgoing())) throw new AssertionError();
                ChatAppearance.save(MessagePalette.DEFAULT);
                AndroidUtilities.flush();
                if (NotificationCenter.events != 2) throw new AssertionError();
                if (!ChatAppearance.get().equals(MessagePalette.DEFAULT)) throw new AssertionError();
                var split = new MessagePalette(false, false, true, true, value.incoming(), value.outgoing(), 0, 0, false);
                ChatAppearance.save(split);
                AndroidUtilities.flush();
                HeartGramPrefs.prefs().edit().putInt("wallpaper_tint", 9).apply();
                AndroidUtilities.flush();
                var reloaded = ChatAppearance.get();
                if (reloaded.bubble(false, true) != null || !value.outgoing().equals(reloaded.bubble(true, false)))
                    throw new AssertionError("independent directions lost after reload");
            }
        }
    """, "app.heartgram.settings.PrefsCheck")


def test_history_is_local_bounded_and_keeps_real_wallpaper_colors(tmp_path):
    options = (SETTINGS / "ChatColorOptions.java").read_text(encoding="utf-8")
    assert '"recent_chat_colors"' not in (SETTINGS / "PortablePreferences.java").read_text(encoding="utf-8")

    def part(start, end):
        a = options.index(start)
        return options[a:options.index(end, a)]

    run_java(tmp_path, [], {}, """
        import java.util.Arrays;

        class Recents {
            static class ColorUtils {
                static int blendARGB(int from, int to, float t) {
                    int color = 0xff000000;
                    for (int i = 0; i <= 16; i += 8)
                        color |= (int)((from >>> i & 255)*(1-t)+(to >>> i & 255)*t) << i;
                    return color;
                }
            }
        """ + part("private static final int COLUMNS", "private static final int[] PRESETS")
          + part("static int[] history(", "/** Called only")
          + part("private static int add(", "private void setWallpaperColors(") + """
            public static void main(String[] args) {
                int[] actual = history("FFFFFF,BA55AA,123456,BADHEX,234567", 0xff123456, 0, 0xff101010);
                int[] expected = {0xff123456,0xff101010,0xffffffff,0xffba55aa,0xff234567};
                if (!Arrays.equals(actual,expected)) throw new AssertionError(Arrays.toString(actual));
                if (history(null).length != 0 || history("zzzzzz,abcdef0,").length != 0) throw new AssertionError();
                for(int seed=0; seed<256; seed++) {
                    int rgb = 0xff000000 | seed * 0x10101;
                    int[] shades = tones(new int[]{rgb,0,rgb,0},-1);
                    if (shades[0] != rgb || Arrays.stream(shades).distinct().count()!=5)
                        throw new AssertionError("flat wallpaper "+seed);
                }
                int[] stops={0xff442233,0xffbbbbbb,0xff223344,0xffaabbcc};
                if (!Arrays.equals(stops, Arrays.copyOf(tones(stops,0),4))) throw new AssertionError();
            }
        }
    """, "app.heartgram.settings.Recents")


def test_local_video_grants_preserve_existing_access_and_last_good_choice(tmp_path):
    source = (SETTINGS / "VideoWallpaper.java").read_text(encoding="utf-8")
    storage = source[source.index("    private static final String KEY"):source.index("    private final Matrix")]
    run_java(tmp_path, [], {}, """
        import java.util.*;
        class VideoCheck {
            static class WallpaperCompression {
                static boolean managed(Uri uri) { return uri != null && uri.value.equals("content:copy"); }
                static void discard(Uri uri) {}
            }
            record WallpaperVideoEdit(int startMs) {
                static final WallpaperVideoEdit DEFAULT = new WallpaperVideoEdit(0);
                static HeartGramPrefs store(HeartGramPrefs editor, Uri uri, WallpaperVideoEdit edit) {
                    if (!Objects.equals(editor.getString(KEY, null), uri == null ? null : uri.toString())) throw new AssertionError();
                    return editor.putString("clip", Integer.toString(edit.startMs()));
                }
            }
            static class WallpaperPoster {
                static Uri current;
                static void selected(Uri value) { current = value; }
            }
            static class Intent { static int FLAG_GRANT_READ_URI_PERMISSION = 1; }
            record Uri(String value) {
                static Uri parse(String value) { return new Uri(value); }
                String getScheme() { return value.split(":")[0]; }
                public String toString() { return value; }
                Uri getUri() { return this; }
                boolean isReadPermission() { return true; }
            }
            static class ContentResolver {
                static String SCHEME_CONTENT = "content";
                Set<Uri> grants = new HashSet<>();
                boolean deny;
                Set<Uri> getPersistedUriPermissions() { return grants; }
                void takePersistableUriPermission(Uri x, int flags) {
                    if (deny) throw new SecurityException();
                    if (flags != 1 || !grants.add(x)) throw new AssertionError();
                }
                void releasePersistableUriPermission(Uri x, int flags) {
                    if (flags != 1 || !grants.remove(x)) throw new AssertionError();
                }
            }
            record Context(ContentResolver resolver) {
                ContentResolver getContentResolver() { return resolver; }
            }
            static class HeartGramPrefs {
                static Map<String,Object> data = new HashMap<>();
                static HeartGramPrefs prefs() { return new HeartGramPrefs(); }
                String getString(String k, String d) { return (String)data.getOrDefault(k,d); }
                boolean getBoolean(String k, boolean d) { return (boolean)data.getOrDefault(k,d); }
                HeartGramPrefs edit(){return this;}
                HeartGramPrefs putBoolean(String k,boolean v){data.put(k,v);return this;}
                HeartGramPrefs putString(String k,String v){data.put(k,v);return this;}
                void apply(){}
            }
        """ + storage + """
            public static void main(String[] args) {
                var r = new ContentResolver();
                var c = new Context(r);
                var existing = Uri.parse("content://gallery/old");
                var next = Uri.parse("content://gallery/new");
                r.grants.add(existing);
                if (saved() != null || save(c,Uri.parse("file:///private"))) throw new AssertionError();
                if (!save(c,existing,new WallpaperVideoEdit(500)) || !save(c,next)) throw new AssertionError();
                if (!"0".equals(HeartGramPrefs.data.get("clip"))) throw new AssertionError("previous clip leaked");
                if (!save(c,next,new WallpaperVideoEdit(2000))) throw new AssertionError();
                if (!"2000".equals(HeartGramPrefs.data.get("clip"))) throw new AssertionError("same URI edit lost");
                r.grants.remove(next);
                if (!save(c,next,new WallpaperVideoEdit(3000)) || !r.grants.contains(next)) throw new AssertionError("grant not repaired");
                r.deny = true;
                if (save(c,Uri.parse("content://gallery/revoked")) || !next.equals(saved())) throw new AssertionError();
                if (!"3000".equals(HeartGramPrefs.data.get("clip"))) throw new AssertionError("failed edit changed clip");
                if (!r.grants.equals(Set.of(existing,next)) || !next.equals(WallpaperPoster.current)) throw new AssertionError();
                clear(c);
                if (saved()!=null || !next.equals(lastVideo()) || WallpaperPoster.current!=null
                        || !r.grants.contains(next) || !"3000".equals(HeartGramPrefs.data.get("clip")))
                    throw new AssertionError("switching to static discarded the last video");
                if (!save(c,lastVideo(),new WallpaperVideoEdit(3000)) || !next.equals(saved())) throw new AssertionError();
                forgetInactive(c);
                if (!next.equals(saved())) throw new AssertionError("active grant removed");
                clear(c);
                forgetInactive(c);
                if (lastVideo()!=null) throw new AssertionError("forgotten video retained");
                if (!"0".equals(HeartGramPrefs.data.get("clip"))) throw new AssertionError("clip not cleared");
                if (saved()!=null || WallpaperPoster.current!=null || !r.grants.equals(Set.of(existing))) throw new AssertionError();
                var copy = Uri.parse("content:copy");
                if (!save(c,copy) || !copy.equals(saved())) throw new AssertionError("private copy required a grant");
                clear(c);
                if (!copy.equals(lastVideo()) || !save(c,lastVideo())) throw new AssertionError("copy not restored");
                if (!r.grants.equals(Set.of(existing))) throw new AssertionError("unrelated grant changed");
            }
        }
    """, "app.heartgram.settings.VideoCheck")
