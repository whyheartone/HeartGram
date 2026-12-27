"""Verify actual support geometry upload, budget and GLES2 indexed draw path."""
from pathlib import Path
import struct

from test_hg4_websupport import JAVA, ROOT, SUPPORT, run_java


def test_support_gpu_budget_and_closed_depth():
    mesh = ROOT / "TMessagesProj/src/main/assets/models/support_heart.binobj"
    binary = mesh.read_bytes()
    floats, = struct.unpack_from(">i", binary)
    vertices = floats // 3
    coords = struct.unpack_from(f">{floats}f", binary, 4)
    indices, = struct.unpack_from(">i", binary, 20 + 8*floats)
    assert indices // 3 == 6912  # 128 samples around 27 non-polar rings
    assert 24*vertices + 2*indices < 128_000  # old expanded position/normal/UV: 663,552 bytes
    assert max(coords[2::3])-min(coords[2::3]) > 27  # thicker than the prior 20.2-unit relief
    assert len(binary) < 335_000
    view = (SUPPORT/"HeartGramSupportHeartView.java").read_text()
    assert "getMaxRenderSize() { return 640; }" in view
    assert "getMsaaSamples()" not in view
    gl_view = (JAVA/"org/telegram/ui/Components/Premium/GLIcon/GLIconTextureView.java").read_text()
    assert "protected int getMsaaSamples() {\n        return 4;" in gl_view
    assert "EGL10.EGL_SAMPLE_BUFFERS, getMsaaSamples() > 0 ? 1 : 0" in gl_view
    assert "(float) getMaxRenderSize() / Math.max(1, Math.max(width, height))" in gl_view
    assert gl_view.index("if (support && !awaitSupportFrame()) return;") < gl_view.index("            initGL();")


def test_support_actual_java_gpu_upload_binds_once_and_draws_indexed(tmp_path):
    pkg = "org.telegram.ui.Components.Premium.GLIcon"
    source = JAVA / pkg.replace(".", "/") / "SupportHeartMesh.java"
    model = ROOT / "TMessagesProj/src/main/assets/models/support_heart.binobj"
    stubs = {
        "android.content.Context": """public class Context {
            public final android.content.res.AssetManager assets=new android.content.res.AssetManager();
            public android.content.res.AssetManager getAssets(){return assets;}
        }""",
        "android.content.res.AssetManager": """public class AssetManager {
            public byte[] resource;
            public java.io.InputStream open(String name){return new java.io.ByteArrayInputStream(resource);}
        }""",
        "android.opengl.GLES20": """public class GLES20 {
            public static final int GL_ARRAY_BUFFER=0x8892, GL_ELEMENT_ARRAY_BUFFER=0x8893,
                GL_STATIC_DRAW=0x88E4, GL_TRIANGLES=4, GL_FLOAT=0x1406, GL_UNSIGNED_SHORT=0x1403;
            public static int binds, uploads, draws, deletes, count, arrayBytes, indexBytes;
            public static void glGenBuffers(int n,int[] ids,int off){
                if(n!=2)throw new AssertionError(); ids[0]=1;ids[1]=2;
            }
            public static void glBindBuffer(int target,int id){binds++;}
            public static void glBufferData(int target,int size,java.nio.Buffer bytes,int usage){
                if (size!=bytes.remaining() || usage!=GL_STATIC_DRAW) throw new AssertionError();
                if (target==GL_ARRAY_BUFFER) arrayBytes=size;
                if (target==GL_ELEMENT_ARRAY_BUFFER) indexBytes=size;
                uploads++;
            }
            public static void glEnableVertexAttribArray(int attr){}
            public static void glVertexAttribPointer(int attr,int n,int type,boolean norm,int stride,int offset){
                if (type!=GL_FLOAT || n!=3 || stride!=24 || (offset!=0 && offset!=12)) throw new AssertionError();
            }
            public static void glDrawElements(int mode,int elements,int type,int offset){
                if (mode!=GL_TRIANGLES || type!=GL_UNSIGNED_SHORT || offset!=0) throw new AssertionError();
                count=elements;
                draws++;
            }
            public static void glDeleteBuffers(int n,int[] ids,int off){deletes+=n;}
        }""",
    }
    run_java(tmp_path, [source], stubs, """
        import android.content.Context;
        import android.opengl.GLES20;
        import java.nio.file.*;
        class PerfEntry {
            static void yes(boolean value){if(!value)throw new AssertionError();}
            public static void main(String[] args) throws Exception {
                Context ctx=new Context();
                ctx.assets.resource=Files.readAllBytes(Path.of(args[0]));
                SupportHeartMesh mesh=new SupportHeartMesh(ctx,"support_heart.binobj",5,8);
                yes(GLES20.uploads==2 && GLES20.binds==2);
                for (int i=0;i<60;i++) mesh.draw();
                yes(GLES20.uploads==2 && GLES20.binds==2 && GLES20.draws==60 && GLES20.count==20736);
                yes(GLES20.arrayBytes==82992 && GLES20.indexBytes==41472);
                mesh.destroy();
                yes(GLES20.deletes==2);
                ctx.assets.resource[ctx.assets.resource.length-1]^=1; // make final normal not match its vertex
                try { new SupportHeartMesh(ctx,"broken",5,8); throw new AssertionError("corrupt mesh accepted"); }
                catch (IllegalArgumentException expected) { yes(GLES20.uploads==2); }
            }
        }
        """,pkg+".PerfEntry",(model,))
