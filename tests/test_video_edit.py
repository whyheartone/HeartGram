"""Verify the non-destructive clip editor against the Java code used by the player."""

from test_hg4_websupport import JAVA, run_java


def run_edit_case(tmp_path, class_name, main):
    package = "app.heartgram.settings."
    run_java(tmp_path, [JAVA / "app/heartgram/settings/WallpaperVideoEdit.java"], {
        "android.net.Uri": "public record Uri(String value) {}",
        "android.content.SharedPreferences": """
            public class SharedPreferences {
                public String value;
                public String getString(String k, String fallback) {return value;}
                public class Editor {
                    public Editor putString(String k,String s) {value=s;return this;}
                    public Editor remove(String k) {value=null;return this;}
                }
            }
        """,
        "app.heartgram.HeartGramPrefs": """
            import android.content.SharedPreferences;
            public class HeartGramPrefs {
                static final SharedPreferences store=new SharedPreferences();
                public static SharedPreferences prefs() {return store;}
            }
        """,
        package+"VideoWallpaper": """
            class VideoWallpaper {
                static android.net.Uri saved() { return new android.net.Uri("first"); }
            }
        """,
        package+"WallpaperVideoEffects": "class WallpaperVideoEffects {static final int COUNT = 18;}",
    }, main, package+class_name)


def test_clip_bounds_cover_strength_and_local_draft(tmp_path):
    run_edit_case(tmp_path, "ClipTest", """
        import android.net.Uri;
        import app.heartgram.HeartGramPrefs;
        public class ClipTest {
            static void check(boolean value) {if(!value) throw new AssertionError();}
            public static void main(String[] args) {
                var defaults=WallpaperVideoEdit.DEFAULT;
                check(defaults.move(0,100,0).equals(defaults));
                for (long len : new long[]{1,875,1000,1300,12300,600000,86400000}) {
                    var draft=defaults;
                    var rnd=new java.util.Random(len);
                    for (int i=0;i<5000;i++) {
                        draft=draft.move(rnd.nextInt(3),rnd.nextInt((int)len+200)-100,len);
                        check(draft.startMs()>=0 && draft.end(len)<=len);
                        check(draft.end(len)-draft.startMs()>=Math.min(len,1000));
                        check(draft.posterMs()>=0 && draft.posterMs()<len);
                        check((draft.end(len)==len)==(draft.endMs()==0));
                    }
                }
                var uri=VideoWallpaper.saved();
                var prefs=HeartGramPrefs.prefs();
                var edit=defaults.move(0,1900,9000).move(2,4500,9000)
                    .move(1,8700,9000).withEffect(8,65);
                check(edit.equals(new WallpaperVideoEdit(1900,4500,8700,8,65)));
                check(edit.withEffect(20,50).effect()==0);
                check(edit.withEffect(8,105).intensity()==100 && edit.withEffect(8,-5).intensity()==0);
                check(WallpaperVideoEdit.saved(uri).equals(defaults));
                WallpaperVideoEdit.store(prefs.new Editor(),uri,edit);
                check(WallpaperVideoEdit.saved(uri).equals(edit));
                check(WallpaperVideoEdit.saved(new Uri("other")).equals(defaults));
                check(WallpaperVideoEdit.saved(null).equals(defaults));
                for(String bad:new String[]{"partial", "3000:1000:0:1:100", "3:6:9:12:15:18",
                        "x:0:0:1:0","9223372036854775807:0:0:1:100"}) {
                    prefs.value=bad;
                    check(WallpaperVideoEdit.saved(uri).equals(defaults));
                }
                WallpaperVideoEdit.store(prefs.new Editor(),uri,defaults);
                check(prefs.value==null);
                WallpaperVideoEdit.store(prefs.new Editor(),uri,edit);
                WallpaperVideoEdit.store(prefs.new Editor(),null,edit);
                check(prefs.value==null);
            }
        }
    """)


def test_drawer_cover_static_and_separate_frame(tmp_path):
    run_edit_case(tmp_path, "DrawerTest", """
        import static app.heartgram.settings.WallpaperVideoEdit.*;
        public class DrawerTest {
            static void check(boolean value) {if(!value) throw new AssertionError();}
            public static void main(String[] args) {
                var clip=new WallpaperVideoEdit(1900,4500,8700,8,65);
                check(DRAWER_COVER==-1 && DRAWER_STATIC==-2);
                check(DEFAULT.drawerMs()==DRAWER_COVER && clip.drawerMs()==DRAWER_COVER);
                check(clip.drawerPoster()==clip);
                var same=clip.withDrawer(clip.posterMs());
                check(same.drawerPoster()==same);
                check(same.move(1,500,9000).drawerPoster().posterMs()==8700);
                check(clip.withDrawer(Long.MIN_VALUE).equals(clip));
                check(clip.withDrawer(Long.MAX_VALUE).equals(clip));

                // Independent frames can lie outside the loop, including the first frame.
                for(long ms:new long[]{0,1200,3500,8999}) {
                    var draft=clip.withDrawer(ms);
                    var poster=draft.drawerPoster();
                    check(draft.drawerMs()==ms && draft.posterMs()==8700);
                    check(poster.posterMs()==ms && poster.startMs()==1900 && poster.endMs()==4500);
                    check(poster.effect()==8 && poster.intensity()==65);
                    var moved=draft.move(0,2000,9000).move(2,6100,9000).move(1,500,9000).withEffect(5,37);
                    check(moved.drawerMs()==ms && moved.posterMs()==500);
                    check(moved.drawerPoster().posterMs()==ms && moved.drawerPoster().effect()==5);
                    check(draft.withDrawer(DRAWER_COVER).equals(clip));
                }
                var off=clip.withDrawer(DRAWER_STATIC).move(1,1500,9000).withEffect(3,25);
                check(off.drawerPoster()==null && off.posterMs()==1500);
                var follow=off.withDrawer(DRAWER_COVER).move(1,1750,9000);
                check(follow.drawerPoster()==follow && follow.drawerPoster().posterMs()==1750);
                check(follow.withDrawer(0).drawerPoster().posterMs()==0);
                check(clip.drawerPoster()==clip && clip.posterMs()==8700);
            }
        }
    """)


def test_drawer_persistence_legacy_settings_and_damaged_suffix(tmp_path):
    run_edit_case(tmp_path, "DrawerStoreTest", """
        import android.net.Uri;
        import app.heartgram.HeartGramPrefs;
        import static app.heartgram.settings.WallpaperVideoEdit.*;
        public class DrawerStoreTest {
            static void check(boolean value) {if(!value) throw new AssertionError();}
            public static void main(String[] args) {
                var uri=VideoWallpaper.saved();
                var prefs=HeartGramPrefs.prefs();
                String legacy="1900:4500:8700:8:65";
                var clip=new WallpaperVideoEdit(1900,4500,8700,8,65);
                prefs.value=legacy;
                check(saved(uri).equals(clip));
                for(long ms:new long[]{DRAWER_STATIC,0,500,8700,8999,Integer.MAX_VALUE,DRAWER_COVER}) {
                    var edit=clip.withDrawer(ms);
                    prefs.value=legacy+":"+ms;
                    check(saved(uri).equals(edit));
                    check(saved(new Uri("other")).equals(DEFAULT));
                    check(saved(null).equals(DEFAULT));
                    store(prefs.new Editor(),uri,DEFAULT);
                    check(prefs.value==null && saved(uri).equals(DEFAULT));
                    // Invalidate the cached parse before testing a round trip.
                    prefs.value=legacy+":42";
                    check(saved(uri).drawerMs()==42);
                    store(prefs.new Editor(),uri,edit);
                    check(saved(uri).equals(edit));
                    check(prefs.value.equals(ms==DRAWER_COVER ? legacy : legacy+":"+ms));
                }
                for(String suffix:new String[]{"","bad","-3","42:extra","2147483648","9223372036854775808"}) {
                    prefs.value=legacy+":100";
                    check(saved(uri).drawerMs()==100);
                    prefs.value=legacy+":"+suffix;
                    check(saved(uri).equals(clip));
                }
                prefs.value="1900:4500:8700:x:65:100";
                check(saved(uri).equals(DEFAULT));

                // Changing just the drawer must survive even with otherwise default edits.
                var off=DEFAULT.withDrawer(DRAWER_STATIC);
                store(prefs.new Editor(),uri,off);
                check(saved(uri).equals(off) && saved(uri).drawerPoster()==null);
                store(prefs.new Editor(),uri,off.withDrawer(DRAWER_COVER));
                check(prefs.value==null && saved(uri).equals(DEFAULT));
                store(prefs.new Editor(),uri,DEFAULT.withDrawer(500));
                check(saved(uri).drawerPoster().posterMs()==500);
                store(prefs.new Editor(),null,off);
                check(prefs.value==null && saved(uri).equals(DEFAULT));
            }
        }
    """)
