"""Exercise secondary chat backgrounds with a delayed cover, a cold theme cache and Plain mode."""
from test_hg4_websupport import JAVA, run_java


def test_history_wallpaper(tmp_path):
    history = JAVA / "org/telegram/ui/Components/chat/ChatHistoryFrameLayout.java"
    palette = JAVA / "app/heartgram/settings/MessagePalette.java"
    run_java(tmp_path, [history, palette], {
        "android.content.Context": "public class Context {}",
        "android.net.Uri": "public class Uri {}",
        "android.graphics.drawable.Drawable": "public class Drawable {}",
        "android.graphics.drawable.ColorDrawable": """public class ColorDrawable extends Drawable {
            public ColorDrawable(){} public ColorDrawable(int c){setColor(c);}
            int color; public void setColor(int c){color=c;} public int getColor(){return color;}
        }""",
        "org.telegram.ui.ActionBar.Theme": """public class Theme {
            public static final int key_windowBackgroundGray=1, key_windowBackgroundWhiteBlueText4=2, key_chat_compact_background=3;
            public static boolean plain;
            public static int surface=0xffeeeeee;
            public static boolean isCompactMode(Object resources){return plain;}
            public static int getColor(int key){return key==key_chat_compact_background ? surface : key;}
        }""",
        "org.telegram.ui.Components.SizeNotifierFrameLayout": """
            import android.graphics.drawable.Drawable;
            public class SizeNotifierFrameLayout {
                public Object backgroundView;
                public Drawable theme, shown;
                public int invalidations;
                public SizeNotifierFrameLayout(android.content.Context c){}
                protected void onAttachedToWindow(){}
                protected void onDetachedFromWindow(){}
                protected boolean getNewDrawableMotion(){return true;}
                protected Drawable getNewDrawable(){return theme;}
                protected boolean isWallpaperFullyDimmed(){return false;}
                public int wallpaperOverlayColor(){return 0;}
                public void setBackgroundImage(Drawable d, boolean motion){
                    shown=d;
                    if(backgroundView==null) backgroundView=new Object();
                }
                public void invalidateBackground(){invalidations++;}
            }""",
        "org.telegram.messenger.NotificationCenter": """public class NotificationCenter {
            public interface NotificationCenterDelegate {void didReceivedNotification(int id,int a,Object... args);}
            public static final int didSetNewWallpapper=0, chatAppearanceChanged=1;
            static final NotificationCenter center=new NotificationCenter();
            public static NotificationCenter getGlobalInstance(){return center;}
            public NotificationCenterDelegate[] observers=new NotificationCenterDelegate[2];
            public void addObserver(NotificationCenterDelegate d,int id){observers[id]=d;}
            public void removeObserver(NotificationCenterDelegate d,int id){if(observers[id]==d) observers[id]=null;}
        }""",
        "app.heartgram.settings.VideoWallpaper": """public class VideoWallpaper {
            public static android.net.Uri current;
            public static android.net.Uri saved(){return current;}
        }""",
        "app.heartgram.settings.ChatAppearance": """public class ChatAppearance {
            public static int dim=25;
            public static MessagePalette get(){return new MessagePalette(false,false,null,null,dim,10,false);}
        }""",
        "app.heartgram.settings.WallpaperPoster": """public class WallpaperPoster {
            public static android.graphics.drawable.Drawable cover;
            public static Object target;
            public void clear(){}
            public android.graphics.drawable.Drawable resolve(Object v,android.net.Uri uri,int color){
                if(uri!=VideoWallpaper.current)throw new AssertionError();
                target=v;return cover;
            }
        }""",
    }, """
        import android.graphics.drawable.*;
        import app.heartgram.settings.*;
        import org.telegram.ui.ActionBar.Theme;
        import static org.telegram.messenger.NotificationCenter.*;
        class Check {
            static void check(boolean ok){if(!ok)throw new AssertionError();}
            public static void main(String[] args){
                var view=new ChatHistoryFrameLayout(null);
                var observers=getGlobalInstance().observers;
                view.updateChatWallpaper();
                check(view.shown instanceof ColorDrawable);
                view.onAttachedToWindow();
                view.theme=new Drawable();
                observers[didSetNewWallpapper].didReceivedNotification(didSetNewWallpapper,0);
                check(view.shown==view.theme && view.getNewDrawableMotion() && view.wallpaperOverlayColor()==0);
                VideoWallpaper.current=new android.net.Uri();
                WallpaperPoster.cover=new ColorDrawable();
                observers[chatAppearanceChanged].didReceivedNotification(chatAppearanceChanged,0);
                check(view.shown==WallpaperPoster.cover && WallpaperPoster.target==view.backgroundView);
                WallpaperPoster.cover=new Drawable();
                check(view.getNewDrawable()==WallpaperPoster.cover && !view.getNewDrawableMotion());
                check(view.wallpaperOverlayColor()==ChatAppearance.get().overlay(2));
                observers[didSetNewWallpapper].didReceivedNotification(didSetNewWallpapper,0);
                check(view.shown==WallpaperPoster.cover);
                int n=view.invalidations;
                ChatAppearance.dim=60;
                observers[chatAppearanceChanged].didReceivedNotification(chatAppearanceChanged,0);
                check(view.invalidations>n && view.wallpaperOverlayColor()==ChatAppearance.get().overlay(2));
                Theme.plain=true;
                WallpaperPoster.target=null;
                observers[didSetNewWallpapper].didReceivedNotification(didSetNewWallpapper,0);
                check(((ColorDrawable)view.shown).getColor()==Theme.surface && view.shown==view.getNewDrawable());
                check(!view.getNewDrawableMotion() && view.wallpaperOverlayColor()==0 && WallpaperPoster.target==null);
                Theme.surface=0xff181818;
                ChatAppearance.dim=100;
                observers[chatAppearanceChanged].didReceivedNotification(chatAppearanceChanged,0);
                check(((ColorDrawable)view.shown).getColor()==Theme.surface && !view.isWallpaperFullyDimmed());
                check(view.wallpaperOverlayColor()==0 && WallpaperPoster.target==null);
                Theme.plain=false;
                ChatAppearance.dim=60;
                observers[didSetNewWallpapper].didReceivedNotification(didSetNewWallpapper,0);
                check(view.shown==WallpaperPoster.cover && view.wallpaperOverlayColor()==ChatAppearance.get().overlay(2));
                WallpaperPoster.cover=null;
                check(view.getNewDrawable()==view.theme && view.getNewDrawableMotion() && view.wallpaperOverlayColor()==0);
                ChatAppearance.dim=100;
                WallpaperPoster.target=null;
                observers[chatAppearanceChanged].didReceivedNotification(chatAppearanceChanged,0);
                check(view.isWallpaperFullyDimmed() && WallpaperPoster.target==null);
                view.onDetachedFromWindow();
                check(observers[0]==null && observers[1]==null);
                VideoWallpaper.current=null;
                view.onAttachedToWindow();
                check(view.shown==view.theme && view.getNewDrawableMotion() && !view.isWallpaperFullyDimmed());
            }
        }
    """, "org.telegram.ui.Components.chat.Check")


def test_service_wallpaper_sampling(tmp_path):
    source = JAVA / "org/telegram/ui/ActionBar/ServiceWallpaperSample.java"
    run_java(tmp_path, [source], {
        "android.os.Build": """public class Build {
            public static class VERSION { public static int SDK_INT=31; }
            public static class VERSION_CODES { public static final int O=26; }
        }""",
        "android.graphics.Bitmap": """public class Bitmap {
            public enum Config {HARDWARE,ARGB_8888}
            public int w,h,id=1; public boolean recycled; public Config config;
            public Bitmap(int w,int h,Config config){this.w=w;this.h=h;this.config=config;}
            public static Bitmap createBitmap(int w,int h,Config c){
                if(w<1||h<1||w>120||h>120)throw new AssertionError("size");
                return new Bitmap(w,h,c);
            }
            public static Bitmap createScaledBitmap(Bitmap b,int w,int h,boolean f){return createBitmap(w,h,b.config);}
            public Bitmap copy(Config c,boolean b){return createBitmap(w,h,c);}
            public int getWidth(){return w;} public int getHeight(){return h;}
            public Config getConfig(){return config;} public int getGenerationId(){return id;}
            public boolean isRecycled(){return recycled;}
        }""",
        "android.graphics.Rect": "public record Rect(int l,int t,int r,int b) {}",
        "android.graphics.Canvas": """public class Canvas {
            public Canvas(Bitmap b){} public void drawColor(int c){}
            public void drawBitmap(Bitmap b,Rect src,Rect dst,Paint paint){
                if(b.config==Bitmap.Config.HARDWARE)throw new AssertionError("hardware on software canvas");
            }
        }""",
        "android.graphics.Paint": """public class Paint {
            public static final int FILTER_BITMAP_FLAG=2;
            public Paint(int flags){} public void setColorFilter(ColorFilter f){}
        }""",
        "android.graphics.ColorFilter": "public class ColorFilter {}",
        "android.graphics.ColorMatrix": "public class ColorMatrix {public void setSaturation(float f){}}",
        "android.graphics.ColorMatrixColorFilter":
            "public class ColorMatrixColorFilter extends ColorFilter {public ColorMatrixColorFilter(ColorMatrix m){}}",
        "android.graphics.drawable.Drawable": """import android.graphics.*;
        public class Drawable {
            public Rect bounds=new Rect(5,6,100,200);public ColorFilter filter=new ColorFilter();
            public int getIntrinsicWidth(){return 100;}public int getIntrinsicHeight(){return 200;}
            public Rect copyBounds(){return bounds;} public ColorFilter getColorFilter(){return filter;}
            public void setColorFilter(ColorFilter f){filter=f;}
            public void setBounds(int l,int t,int r,int b){bounds=new Rect(l,t,r,b);}
            public void setBounds(Rect r){bounds=r;} public void draw(Canvas c){}
        }""",
        "android.graphics.drawable.BitmapDrawable": """import android.graphics.Bitmap;
        public class BitmapDrawable extends Drawable {
            Bitmap b;public BitmapDrawable(Bitmap b){this.b=b;}public Bitmap getBitmap(){return b;}
        }""",
        "org.telegram.messenger.AndroidUtilities":
            "public class AndroidUtilities {public static void multiplyBrightnessColorMatrix(Object m,float f){}}",
        "org.telegram.messenger.Utilities":
            "public class Utilities {public static int count; public static void blurBitmap(Object b,int n){count++;}}",
    }, """
    import org.telegram.ui.ActionBar.ServiceWallpaperSample;
    import org.telegram.messenger.Utilities;
    import android.graphics.*;
    import android.graphics.drawable.*;
    class WallpaperSample {
        public static void main(String[] args) {
            var cache=new ServiceWallpaperSample();
            var b=new Bitmap(1080,2400,Bitmap.Config.ARGB_8888);var d=new BitmapDrawable(b);
            var first=cache.forChat(d,.5f);
            for(int i=0;i<100;i++)if(cache.forChat(d,.5f)!=first)throw new AssertionError("cache");
            if(Utilities.count!=1||first.w!=18||first.h!=40)throw new AssertionError("scale");
            b.id++;
            var changed=cache.forChat(d,.5f);
            if(first==changed||changed==cache.forChat(d,.2f))throw new AssertionError("stale");
            var bounds=d.bounds;var filter=d.filter;
            cache.forTheme(d);
            if(!bounds.equals(d.bounds)||filter!=d.filter)throw new AssertionError("mutated drawable");
            b.recycled=true;
            if(cache.forTheme(d)!=null)throw new AssertionError("recycled");
            var wide=new BitmapDrawable(new Bitmap(8192,1,Bitmap.Config.HARDWARE));
            var tall=new BitmapDrawable(new Bitmap(1,8192,Bitmap.Config.HARDWARE));
            if(cache.forChat(wide,1).h!=1||cache.forTheme(tall).w!=1)throw new AssertionError("thin wallpaper");
            if(cache.forTheme(wide).w!=120||cache.forTheme(null)!=null)throw new AssertionError("bound or reset");
        }
    }
    """, "WallpaperSample")
