"""Offline filter startup, recovery, cache and preference transitions."""
from test_hg4_stories import body
from test_hg4_websupport import JAVA, run_java

BACKEND = JAVA / "com/exteragram/messenger/adblock/backend"


def test_reopen_after_offline_start_without_recompiling_unchanged_lists(tmp_path):
    run_java(tmp_path, [BACKEND / "AdBlockManager.java"], {
        "androidx.annotation.Nullable": "public @interface Nullable {}",
        "android.os.SystemClock": """public class SystemClock {
            public static long now; public static long elapsedRealtime(){return now;}
        }""",
        "org.telegram.messenger.DispatchQueue": """public class DispatchQueue {
            public DispatchQueue(String name){}
            public void postRunnable(Runnable r){r.run();}
            public void postRunnable(Runnable r,long delay){r.run();}
        }""",
        "org.telegram.messenger.AndroidUtilities": """public class AndroidUtilities {
            public static void runOnUIThread(Runnable task){task.run();}
        }""",
        "com.exteragram.messenger.ExteraConfig": """public class ExteraConfig {
            private static boolean enabled;
            public static boolean getEnableAdBlock(){return enabled;}
            public static void setEnableAdBlock(boolean newValue){enabled=newValue;}
        }""",
        "com.exteragram.messenger.utils.network.RemoteUtils": """public class RemoteUtils {
            public static String USE_ADBLOCK="";
            public static boolean getBooleanConfigValue(String k,boolean fallback){return true;}
        }""",
        "com.exteragram.messenger.adblock.interop.NativeAdBlock": """public class NativeAdBlock {
            public static boolean isLoadFailed(){return false;}
            public static boolean loadLibraries(){return true;}
        }""",
        "com.exteragram.messenger.adblock.interop.AdBlock": """public class AdBlock {
            public static int builds;
            private static boolean ready;
            public static void build(){builds++;ready=true;}
            public static boolean isReady(){return ready;}
            public static void destroy(){ready=false;}
        }""",
        "com.exteragram.messenger.adblock.backend.SubscriptionsManager": """class SubscriptionsManager {
            static int calls;
            static Runnable changed;
            static SubscriptionsManager getInstance(){return new SubscriptionsManager();}
            void update(String[] urls,Runnable callback){calls++;changed=callback;}
        }""",
    }, """
        import android.os.SystemClock;
        import com.exteragram.messenger.adblock.interop.AdBlock;
        public class FilterCheck {
            static int ready;
            static void check(int builds,int refreshes,int callbacks) {
                if(AdBlock.builds!=builds || SubscriptionsManager.calls!=refreshes || ready!=callbacks)
                    throw new AssertionError();
            }
            public static void main(String[] args) {
                AdBlockManager.preload(); check(0,0,0);
                AdBlockManager.setEnabled(true, ()->ready++); check(1,1,1);
                for(int i=0;i<100;i++) AdBlockManager.initialize();
                check(1,1,1);
                SystemClock.now=900000;
                AdBlockManager.initialize(); check(1,2,1);
                SubscriptionsManager.changed.run(); check(2,2,1);
                SystemClock.now+=900000;
                AdBlockManager.initialize(); check(2,3,1);
                AdBlockManager.setEnabled(false,null);
                SubscriptionsManager.changed.run(); check(2,3,1);
                if(AdBlockManager.isActive()) throw new AssertionError();
                AdBlockManager.setEnabled(true,()->ready++); check(3,4,2);
            }
        }
        """, "com.exteragram.messenger.adblock.backend.FilterCheck")


def test_exact_utf8_list_content(tmp_path):
    source = (BACKEND / "SubscriptionsManager.java").read_text(encoding="utf-8")
    main = """
        import java.io.*;
        import java.nio.file.*;
        import java.util.Arrays;
        public class CacheCheck {
            COMPARE
            public static void main(String[] args) throws Exception {
                File file = new File(args[0]);
                byte[] bytes = "#фильтр\\n".repeat(9000).getBytes("UTF-8");
                if(sameContent(file,bytes)) throw new AssertionError();
                Files.write(file.toPath(),bytes);
                if(!sameContent(file,bytes)) throw new AssertionError();
                if(sameContent(file,Arrays.copyOf(bytes,100))) throw new AssertionError();
                bytes[bytes.length-1] ^= 1;
                if(sameContent(file,bytes)) throw new AssertionError();
            }
        }
        """.replace("COMPARE", body(source, "private static boolean sameContent("))
    run_java(tmp_path, [], {}, main, "CacheCheck", (str(tmp_path / "list.txt"),))
