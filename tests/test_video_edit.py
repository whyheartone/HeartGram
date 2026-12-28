"""Verify the non-destructive clip editor against the Java code used by the player."""

from test_hg4_websupport import JAVA, run_java


def test_clip_bounds_cover_strength_and_local_draft(tmp_path):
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
    }, """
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
    """, package+"ClipTest")
