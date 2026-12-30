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
