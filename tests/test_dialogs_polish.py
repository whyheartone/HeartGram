"""Exercise the Android drawing methods with deterministic view positions and frame times."""

from test_hg4_websupport import JAVA, run_java


UI = JAVA / "org/telegram/ui"


def section(path, start, end):
    source = path.read_text(encoding="utf-8")
    i = source.index(start)
    return source[i:source.index(end, i)]


def test_tab_animators_cancel_resize_and_finish_only_once(tmp_path):
    pager = UI / "Components/ViewPagerFixed.java"
    indicator = section(pager, "private final TabIndicatorAnimation indicatorAnimation", "        private Theme.ResourcesProvider")
    select = section(pager, "public void scrollToTab(int id, int position)", "        public Drawable getSelectorDrawable()")
    run_java(tmp_path, [UI / "Components/TabIndicatorAnimation.java"], {
        "org.telegram.messenger.SharedConfig": """public class SharedConfig {
            public static boolean enabled=true;
            public static boolean animationsEnabled(){return enabled;}
        }""",
        "android.os.Build": "public class Build {public static class VERSION {public static int SDK_INT=37;}}",
        "android.animation.TimeInterpolator": "public interface TimeInterpolator {float getInterpolation(float x);}",
        "android.animation.Animator": "public class Animator {}",
        "android.animation.AnimatorListenerAdapter": """public class AnimatorListenerAdapter {
            public void onAnimationEnd(Animator animation){}
        }""",
        "android.animation.ValueAnimator": """public class ValueAnimator extends Animator {
            public interface AnimatorUpdateListener {void onAnimationUpdate(ValueAnimator a);}
            public static ValueAnimator last;
            public static boolean enabled=true;
            public static boolean areAnimatorsEnabled(){return enabled;}
            public static ValueAnimator ofFloat(float a,float b){return last=new ValueAnimator();}
            public long duration; float progress; TimeInterpolator curve;
            AnimatorUpdateListener updates; AnimatorListenerAdapter listener;
            public void addListener(AnimatorListenerAdapter l){listener=l;}
            public void addUpdateListener(AnimatorUpdateListener l){updates=l;}
            public void setDuration(long ms){duration=ms;}
            public void setInterpolator(TimeInterpolator i){curve=i;}
            public void start(){frame(0);}
            public void cancel(){listener.onAnimationEnd(this);}
            public void frame(float f){progress=curve.getInterpolation(f);updates.onAnimationUpdate(this);}
            public Object getAnimatedValue(){return progress;}
        }""",
    }, """
    import android.animation.*;
    import org.telegram.messenger.SharedConfig;
    import java.util.*;
    class Tabs {
        Tabs delegate=this,listView=this;
        int currentPosition,previousPosition,previousId,selectedTabId,scrollingToChild;
        long indicatorAnimationDuration=320;
        TimeInterpolator indicatorAnimationInterpolator=t->Math.min(1,t*2);
        float animatingIndicatorProgress;
        boolean animatingIndicator,enabled=true;
        ArrayList<Float> frames=new ArrayList<>();
        void onPageScrolled(float progress){frames.add(progress);}
        void setEnabled(boolean enabled){this.enabled=enabled;}
        void onPageSelected(int i,boolean forward){frames.clear();}
        void invalidate(){} void invalidateViews(){} void scrollToChild(int i){}
        boolean needsTab(int i){return true;}
        """ + indicator + select + """
        void check(Float... expected){
            if(!frames.equals(Arrays.asList(expected)) || enabled==animatingIndicator)
                throw new AssertionError(frames.toString());
        }
        public static void main(String[] args){
            Tabs t=new Tabs();
            t.scrollToTab(1,1);
            ValueAnimator old=ValueAnimator.last;
            if(old.duration!=320)throw new AssertionError();
            old.frame(.125f);t.check(0f,.25f);
            t.scrollToTab(2,2);
            old.frame(.3f);old.cancel();t.check(0f);
            ValueAnimator current=ValueAnimator.last;
            current.frame(.25f);current.frame(.9f);current.frame(1f);current.cancel();
            t.check(0f,.5f,1f);
            t.scrollToTab(3,3);t.indicatorAnimation.finish();t.indicatorAnimation.finish();t.check(0f,1f);
            SharedConfig.enabled=false;t.scrollToTab(4,4);t.check(1f);
            SharedConfig.enabled=true;ValueAnimator.enabled=false;t.scrollToTab(5,5);t.check(1f);
            ValueAnimator.enabled=true;t.indicatorAnimationDuration=0;t.scrollToTab(6,6);t.check(1f);
            if(!t.enabled)throw new AssertionError("disabled after completion");
        }
    }
    """, "org.telegram.ui.Components.Tabs")


def test_folder_button_follows_both_edges_of_different_width_tabs(tmp_path):
    buttons = section(UI / "Components/FilterTabsView.java", "private static float hgButtonWidth",
                      "    private void hgDrawUnderline")
    run_java(tmp_path, [], {
        "app.heartgram.HeartGramPrefs": "public class HeartGramPrefs {public static int folderPillHeight(){return 32;}}",
    }, """
    class Buttons {
        static class View {
            int x, w;
            int getWidth(){return w;} float getX(){return x;}
        }
        class TabView extends View {
            boolean animateTabWidth;
            float animateFromWidth, changeProgress;
            TabView(int l,int width){x=l;w=width;}
        }
        TabView a = new TabView(-12,44), b = new TabView(32,124);
        boolean hideA;
        class List {
            int getChildCount(){return hideA ? 1 : 2;}
            View getChildAt(int i){return i==0 && !hideA ? a : b;}
            int getLeft(){return 0;} int getTop(){return 0;}
            float getTranslationX(){return 0;} float getScaleX(){return 1;}
            float getPivotX(){return 0;} float getPivotY(){return 0;}
            int findFirstVisibleItemPosition(){return hideA ? 1 : 0;}
            View findViewByPosition(int i){return i==0 ? hideA ? null : a : b;}
        }
        List listView = new List(), layoutManager = listView;
        static class Rect {
            float left,right;
            void set(float l,float t,float r,float b){left=l;right=r;}
            float width(){return right-left;}
        }
        static class Canvas {
            float l,r;
            void drawRoundRect(Rect v,float x,float y,Paint p){l=v.left;r=v.right;}
            void save(){} void restore(){} void translate(float x,float y){} void scale(float a,float b,float c,float d){}
        }
        static class Theme {static int key_windowBackgroundWhiteBlackText;static int getColor(int i,int p){return 0;}}
        static class ColorUtils {static int setAlphaComponent(int x,int a){return a;}}
        static class Paint {enum Style {FILL} void setStyle(Style s){} void setColor(int i){}}
        static class FolderIconHelper {static int getTabPadding(){return 24;}}
        record Positions(int a,int b){int get(int i){return i==0 ? a : b;}}
        Positions positionToX = new Positions(12,56), positionToWidth = new Positions(17,98);
        int additionalTabWidthFor(int i){return i==0 ? 3 : 2;}
        int resourcesProvider, previousPosition, currentPosition, manualScrollingToPosition=1;
        float animatingIndicatorProgress;
        boolean animatingIndicator;
        Rect hgRect=new Rect(); Paint hgPaint=new Paint();
        int dp(float f){return Math.round(f);} int hgAccent(){return 1;}
        static float lerp(float a,float b,float p){return a+(b-a)*p;}
        void hgDrawPressed(Canvas c,int h){}
        """ + buttons + """
        void test(){
            Canvas c=new Canvas();
            for(int mode=0;mode<3;mode++) {
                animatingIndicator = mode==1;
                currentPosition = animatingIndicator ? 1 : 0;
                hideA = mode==2;
                for(int i=0;i<=100;i++) {
                    float t = animatingIndicatorProgress = i/100f;
                    hgDrawButtons(c,36);
                    if(Math.abs(c.l-(-9+44*t))>.001 || Math.abs(c.r-(29+124*t))>.001)
                        throw new AssertionError(mode+" "+t+" "+c.l+" "+c.r);
                }
            }
            manualScrollingToPosition=-1; currentPosition=1;
            b.animateTabWidth=true; b.animateFromWidth=64; b.changeProgress=.5f;
            hgDrawButtons(c,36);
            if(c.l!=35 || c.r!=123) throw new AssertionError("counter width");
        }
        public static void main(String[] args){new Buttons().test();}
    }
    """, "Buttons")


def test_clip_updates_immediately_but_posts_one_settle_check(tmp_path):
    path = UI / "DialogsActivity.java"
    fields = section(path, "private final int[] hgClipLocation", "    private app.exteraless.updater.UpdatePillView")
    methods = section(path, "private void hgClipListsUnderTabs()", "    private void updateTitleText()")
    run_java(tmp_path, [], {
        "android.os.SystemClock": "public class SystemClock {public static long now; public static long uptimeMillis(){return now;}}",
        "app.heartgram.HeartGramPrefs": "public class HeartGramPrefs {public static int style; public static int folderStyle(){return style;}}",
    }, """
    import android.os.SystemClock;
    import app.heartgram.HeartGramPrefs;
    class Clip {
        static class AndroidUtilities {
            static Runnable next; static long at; static int posts;
            static void runOnUIThread(Runnable r,long delay){
                if(next!=null) throw new AssertionError("duplicate task");
                next=r;at=SystemClock.now+delay;posts++;
            }
            static void fire(){SystemClock.now=at;Runnable r=next;next=null;r.run();}
        }
        static class Rect {
            int top,bottom,right;
            void set(int l,int t,int r,int b){top=t;bottom=b;right=r;}
        }
        static class View {
            static int VISIBLE=0;
            int y,reads,writes,clip=-1;
            boolean glass;
            boolean hasFolderGlass(){return glass;}
            int getVisibility(){return VISIBLE;} float getAlpha(){return 1;}
            int getHeight(){return 60;} int getWidth(){return 100;}
            void getLocationOnScreen(int[] xy){reads++;xy[1]=y;}
            boolean getClipBounds(Rect r){r.set(0,clip,100,60); return clip>=0;}
            void setClipBounds(Rect r){clip=r==null ? -1:r.top;writes++;}
        }
        static class ViewPage {View listView=new View();}
        View filterTabsView=new View();
        ViewPage[] viewPages={new ViewPage(),new ViewPage()};
        """ + fields + methods + """
        void test(){
            View a=viewPages[0].listView,b=viewPages[1].listView;
            hgClipListsUnderTabs();
            if(AndroidUtilities.posts!=0 || filterTabsView.reads!=0) throw new AssertionError("stock tabs");
            HeartGramPrefs.style=2;a.y=15;b.y=45;
            for(int i=0;i<120;i++){SystemClock.now=i*3;hgClipListsUnderTabs();}
            if(AndroidUtilities.posts!=1||a.writes!=1||a.clip!=45||b.clip!=15)throw new AssertionError();
            AndroidUtilities.fire();
            if(AndroidUtilities.at!=119*3+450)throw new AssertionError("lost last frame");
            a.y=60;AndroidUtilities.fire();
            if(a.clip!=0||AndroidUtilities.next!=null)throw new AssertionError();
            filterTabsView.glass=true;hgClipListsUnderTabs();
            if(a.clip!=-1 || b.clip!=-1)throw new AssertionError("glass samples an empty strip");
            filterTabsView.glass=false;
            HeartGramPrefs.style=0;hgClipListsUnderTabs();
            if(a.clip!=-1 || b.clip!=-1)throw new AssertionError("stale clip");
        }
        public static void main(String[] args){new Clip().test();}
    }
    """, "Clip")


def test_dialog_motion_uses_frame_time_and_pins_come_from_folder_snapshot(tmp_path):
    cell = UI / "Cells/DialogCell.java"
    clock = section(cell, "private float animationStepMs()", '    @SuppressLint("DrawAllocation")')
    reorder = section(cell, "if (drawReorder || reorderIconProgress != 0.0f) {\n            if (drawReorder)", "        if (archiveHidden)")
    pin = section(UI / "Adapters/DialogsAdapter.java", "public int getChatTileGroup", "    public int findDialogPosition")
    run_java(tmp_path, [], {
        "android.view.animation.AnimationUtils": """public class AnimationUtils {
            public static long now; public static long currentAnimationTimeMillis(){return now;}
        }""",
    }, """
    import android.view.animation.AnimationUtils;
    class Row {
        record ItemInternal(Object dialog,boolean pinned){}
        java.util.List<ItemInternal> itemInternals=java.util.List.of(new ItemInternal(null,false),
                new ItemInternal("folder pin",true),new ItemInternal("regular",false));
        static class AndroidUtilities {static float screenRefreshTime;}
        long lastUpdateTime; float reorderIconProgress;
        """ + clock + pin + """
        void frame(){
            boolean drawReorder=true, needInvalidate=false;
            float stepMs=animationStepMs();
            """ + reorder + """
        }
        public static void main(String[] args){
            for(int hz:new int[]{60,90,120,144}) {
                Row row=new Row();
                AndroidUtilities.screenRefreshTime=1000f/hz;
                for(int i=0;i<hz/10;i++){
                    AnimationUtils.now=5000+Math.round(i*1000f/hz);
                    row.frame();row.frame();
                }
                if(Math.abs(row.reorderIconProgress-100f/170f)>.025f)throw new AssertionError("refresh "+hz);
                AnimationUtils.now+=5000;row.frame();
                if(row.reorderIconProgress>=.75f)throw new AssertionError("offscreen jump");
                if(row.getChatTileGroup(-1)!=-1 || row.getChatTileGroup(0)!=-1 || row.getChatTileGroup(1)!=1
                        || row.getChatTileGroup(2)!=0 || row.getChatTileGroup(3)!=-1)throw new AssertionError();
            }
        }
    }
    """, "Row")


def test_closed_drawer_skips_row_updates_and_badges_skip_identical_counts(tmp_path):
    drawer = JAVA / "app/exteraless/drawer"
    events = section(drawer / "DrawerContainer.java", "public void didReceivedNotification(", "\n    }")
    bind = section(drawer / "DrawerUnreadBadge.java", "boolean bind(", "\n    }")
    run_java(tmp_path, [], {}, """
    class Drawer {
        static class NotificationCenter {
            static int mainUserInfoChanged=1, userEmojiStatusUpdated=2, currentUserPremiumStatusChanged=3,
                    updateInterfaces=4, notificationsCountUpdated=5, proxySettingsChanged=6, proxyPingUpdated=7,
                    didUpdateConnectionState=8, didSetNewTheme=9, themeAccentListUpdated=10, reloadInterface=11,
                    attachMenuBotsDidLoad=12, appDidLogout=13;
        }
        static class UserConfig {static int selectedAccount=2;}
        static class AndroidUtilities {static void runOnUIThread(Runnable r){r.run();}}
        static class View {static int VISIBLE=0;}
        static class TextView{}
        Drawer headerView=this,menuView=this,accountPickerView=this;
        int visibility=8,refreshes,themes,badges,measures,counter;
        boolean isOpen;
        int getVisibility(){return visibility;}
        void refreshAccountViews(int account,Object flag){refreshes++;}
        void updateColors(){themes++;} void updateUserInfo(){refreshes++;}
        void refreshContents(){refreshes++;} void updateProxyStatus(){refreshes++;}
        void updateUnreadCounters(int... ignored){badges++;} void closeDrawer(boolean b){isOpen=false;}
        void update(TextView view){measures++;}
        """ + events + "\n    }\n" + bind + """
        }
        public static void main(String[] args) {
            Drawer d=new Drawer();
            for(int id=1; id<=8; id++) d.didReceivedNotification(id,2,123);
            if(d.refreshes!=0 || d.badges!=0) throw new AssertionError("hidden drawer work");
            d.didReceivedNotification(NotificationCenter.didSetNewTheme,2);
            d.didReceivedNotification(NotificationCenter.appDidLogout,2);
            if(d.refreshes!=1 || d.themes!=1) throw new AssertionError("lifecycle ignored");
            d.visibility=View.VISIBLE;
            d.didReceivedNotification(NotificationCenter.updateInterfaces,1,123);
            d.didReceivedNotification(NotificationCenter.updateInterfaces,2,123);
            if(d.refreshes!=3 || d.badges!=1) throw new AssertionError("wrong account");
            for(int count:new int[]{0,0,1,1,1,5,5,0}) d.bind(count,null);
            if(d.measures!=3) throw new AssertionError("uncached counter");
        }
    }
    """, "Drawer")
