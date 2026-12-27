"""Exercise real plugin bridge methods with only the native calls and Android objects stubbed."""
import re
import sys
import types

import pytest

from test_hg4_websupport import JAVA, run_java
from test_sdk_nx_port import loader, sdk


def test_nested_tl_import_uses_checked_class_lookups(loader, monkeypatch):
    def missing(*_):
        raise ModuleNotFoundError("org")
    calls = []
    java = types.ModuleType("java")
    java.jclass = lambda name: calls.append(name) or name
    monkeypatch.setitem(sys.modules, "java", java)
    monkeypatch.setattr(loader, "_original_import", missing)
    monkeypatch.setattr(loader, "guard_java_class", lambda name: not name.endswith("$TL_forbidden"))
    base = "org.telegram.tgnet.TLRPC"
    result = loader._sandboxed_import(base, fromlist=("TL_inputChannel", "TL_inputUser"))
    assert result.TL_inputUser == base + "$TL_inputUser"
    assert result.TL_inputChannel == base + "$TL_inputChannel"
    with pytest.raises(PermissionError):
        loader._sandboxed_import(base, fromlist=("TL_forbidden",))
    with pytest.raises(ModuleNotFoundError):
        loader._sandboxed_import(base, fromlist=("TL_inputUser", "__dict__"))
    with pytest.raises(ModuleNotFoundError):
        loader._sandboxed_import("org.telegram.tgnet.NativeByteBuffer", fromlist=("TL_inputUser",))
    assert len(calls) == 2


def test_aliases_and_64_bit_ids(tmp_path):
    tl = (JAVA / "org/telegram/tgnet/TLRPC.java").read_text(encoding="utf-8")
    dialog = (JAVA / "org/telegram/messenger/DialogObject.java").read_text(encoding="utf-8")
    fragment = dialog[dialog.index("public static long makeUserDialogId"):dialog.index("public static long makeFolderDialogId")]
    for name in ("TL_inputChannel", "TL_inputUser"):
        start = tl.index(f"public static class {name} extends ")
        snippet = tl[start:tl.index("public void readParams", start)]
        fragment += re.sub(r" extends \w+", "", snippet) + "long user_id, channel_id, access_hash;}\n"
    run_java(tmp_path, [JAVA / "app/exteraless/plugins/ClassAliases.java"], {}, """
        import app.exteraless.plugins.ClassAliases;

        class Check {
        """ + fragment + """
            public static void main(String[] args) {
                long id = 0x170003abcL, hash = -193747411007L;
                TL_inputChannel c = new TL_inputChannel(id,hash);
                TL_inputUser u = new TL_inputUser(id,hash);
                if(c.channel_id != id || u.user_id != id || u.access_hash != hash || c.access_hash != hash)
                    throw new AssertionError();
                if(new TL_inputUser().user_id != 0 || new TL_inputChannel().channel_id != 0)
                    throw new AssertionError();
                if(makeUserDialogId(id)!=id) throw new AssertionError();
                String tl = "org.telegram.tgnet.TLRPC";
                if(!ClassAliases.resolve(tl+".TL_inputChannel").equals(tl+"$TL_inputChannel"))
                    throw new AssertionError();
                if(!ClassAliases.resolve("org.telegram.tgnet.tl.TL_account$saveMusic").equals(tl+"$TL_account_saveMusic"))
                    throw new AssertionError();
                if(!ClassAliases.resolve("com.exteragram.messenger.icons.IconManager")
                    .equals("app.exteraless.icons.BaseIconPacks")) throw new AssertionError();
            }
        }
    """, "Check")


def test_lottie_legacy_call_shape_uses_a_managed_object(tmp_path):
    code = (JAVA / "org/telegram/ui/Components/RLottieNative.java").read_text(encoding="utf-8")
    drawable = (JAVA / "org/telegram/ui/Components/RLottieDrawable.java").read_text(encoding="utf-8")
    legacy = drawable[drawable.index("public RLottieDrawable(File file, int w, int h,"):
                      drawable.index("private void parseLottieMetadata(")]
    args = drawable[drawable.index("private static class NativePtrArgs"):
                    drawable.index("public final void setAllowDrawFramesWhileCacheGenerating")]
    # Keep the entire Java lifetime and validation path, replacing only the JNI boundary.
    java = tmp_path / "RLottieNative.java"
    java.write_text(code[:code.index("private static native long nCreate(")] + """
        public static int deleted, rendered;
        public static boolean fail;
        private static long nCreate(String src, String json, int[] params, int[] colors,
                 int fitz, String[] names, int[] values) {
            params[0]=42; params[1]=30; return 73L;
        }
        private static long nCreateWithJson(String json,int[] params,int[] colors,String[] names,int[] values) {
            params[0]=30; params[1]=60; return 74L;
        }
        private static int nGetFrame(long ptr, int frame, Bitmap bitmap, boolean clear) {
            if((ptr!=73L && ptr!=74L) || !clear) throw new AssertionError();
            ++rendered; return fail ? -5 : frame;
        }
        private static void nDestroy(long ptr){++deleted;}
    }""", encoding="utf-8")
    run_java(tmp_path, [java], {
        "android.graphics.Bitmap": """public class Bitmap {
            public enum Config { ARGB_8888, ALPHA_8, RGB_565 }
            public Config config=Config.ARGB_8888;
            public boolean mutable=true, recycled;
            public boolean isMutable() {return mutable;}
            public boolean isRecycled() {return recycled;}
            public Config getConfig() {return config;}
            public int getWidth() {return 64;}
            public int getHeight() {return 64;}
        }""",
        "org.telegram.ui.Components.RLottieDrawable": """
        import android.graphics.Bitmap;
        import java.io.File;
        public class RLottieDrawable {
            public @interface RawRes {}
            static class BitmapsCache { public static class CacheOptions {} }
            private NativePtrArgs args=new NativePtrArgs();
            public boolean isRecycled;
            private String readRes(int id){return "{}";}
            public RLottieDrawable(File file, String json, int w, int h, BitmapsCache.CacheOptions options,
                    boolean limitFps, int[] colors, int fitz, boolean singleChannel) {
                args.file=file; args.json=json; args.fitzModifier=fitz; args.colorReplacement=colors;
            }
            """ + args + legacy + """
        }""",
        "android.os.Trace": """public class Trace {
            public static void beginSection(String name){}
            public static void endSection(){}
        }""",
        "androidx.annotation.Nullable": "public @interface Nullable {}",
    }, """
        import android.graphics.Bitmap;
        import org.telegram.ui.Components.RLottieNative;
        import org.telegram.ui.Components.RLottieDrawable;

        class Check {
            public static void main(String[] args) {
                int[] meta = new int[3];
                var anim = RLottieNative.create("sticker.tgs", null, 64, 64, meta, false, null, false, 0);
                if (meta[0]!=42 || meta[1]!=30) throw new AssertionError();
                Bitmap bmp=new Bitmap();
                if(RLottieNative.getFrame(anim,14,bmp,true)!=14) throw new AssertionError();
                if(RLottieNative.getFrame(anim,42,bmp,true)!=-1) throw new AssertionError();
                if(RLottieNative.getFrame(anim,-1,bmp,true)!=-1) throw new AssertionError();
                RLottieNative.destroy(anim);
                RLottieNative.destroy(anim);
                if(RLottieNative.getFrame(anim,14,bmp,true)!=-1) throw new AssertionError();
                if(RLottieNative.deleted!=1 || RLottieNative.rendered!=1) throw new AssertionError();
                var thumb=new RLottieDrawable(new java.io.File("sticker.tgs"),64,64,null,false);
                if(thumb.getFirstFrame(bmp)!=bmp) throw new AssertionError();
                bmp.config=Bitmap.Config.ALPHA_8;
                var raw=new RLottieDrawable(null,"{}",64,64,null,false,null,0);
                if(raw.getFirstFrame(bmp)!=bmp) throw new AssertionError();
                RLottieNative.fail=true;
                if(thumb.getFirstFrame(bmp)!=null) throw new AssertionError();
                RLottieNative.fail=false;
                bmp.config=Bitmap.Config.RGB_565;
                if(thumb.getFirstFrame(bmp)!=null || thumb.getFirstFrame(null)!=null) throw new AssertionError();
                bmp.config=Bitmap.Config.ARGB_8888;
                bmp.mutable=false;
                if(thumb.getFirstFrame(bmp)!=null) throw new AssertionError();
                bmp.mutable=true; bmp.recycled=true;
                if(thumb.getFirstFrame(bmp)!=null) throw new AssertionError();
                bmp.recycled=false; thumb.isRecycled=true;
                if(thumb.getFirstFrame(bmp)!=null) throw new AssertionError();
                if(RLottieNative.deleted!=4 || RLottieNative.rendered!=4) throw new AssertionError();
            }
        }
    """, "Check")


def test_legacy_gift_preview_preserves_button_order(tmp_path):
    source = (JAVA / "org/telegram/ui/Stars/StarGiftSheet.java").read_text(encoding="utf-8")
    start = source.index("public TopView(Context context")
    constructors = source[start:source.index("super(context);", start)]
    run_java(tmp_path, [], {}, """
    class TopView {
        static class Context {}
        static class Theme { static class ResourcesProvider {} }
        interface OnClickListener { void onClick(); }
        OnClickListener[] actions;
        """ + constructors + """
            actions = new OnClickListener[]{onMenuClick, onCraftClick, onTransferClick, onWearClick,
                                            onShareClick, onResellClick, onUpdatePriceClick};
        }
        public static void main(String[] args) {
            var all = new OnClickListener[7];
            for(int i=0;i<all.length;i++) if(i!=1) all[i]=new OnClickListener(){ public void onClick(){} };
            var view=new TopView(null,null,null,all[0],all[2],all[3],all[4],all[5],all[6]);
            if(!java.util.Arrays.equals(view.actions,all)) throw new AssertionError();
        }
    }""", "TopView")
