"""Offline checks for the bot TL request and credentials lifetime."""
from test_hg4_websupport import JAVA, run_java


def test_bot_request_wire_and_lifetime(tmp_path):
    tl = JAVA / "org/telegram/tgnet"
    classes = ("AbstractSerializedData", "SerializedData", "InputSerializedData",
               "OutputSerializedData", "TLDataSourceType", "BotAuthorization")
    run_java(tmp_path, [tl / (s + ".java") for s in classes], {
        "org.telegram.tgnet.NativeByteBuffer": "public class NativeByteBuffer {}",
        "org.telegram.messenger.BuildVars": "public class BuildVars {public static boolean LOGS_ENABLED=true;}",
        "org.telegram.messenger.FileLog": "public class FileLog {public static void e(Object v){throw new AssertionError(v);}}",
        "org.telegram.tgnet.TLObject": """public class TLObject {
            public void serializeToStream(OutputSerializedData data){}
            public TLObject deserializeResponse(InputSerializedData stream,int constructor,boolean exception){return null;}
            public void freeResources(){}
        }""",
        "org.telegram.tgnet.TLRPC": """public class TLRPC {
            static class auth_Authorization extends TLObject {
                static TLObject TLdeserialize(InputSerializedData stream,int constructor,boolean exception){
                    return new auth_Authorization();
                }
            }
        }""",
    }, r"""
        import java.util.Arrays;
        import org.telegram.tgnet.*;

        class BotLoginWire {
            static void check(boolean value){ if(!value) throw new AssertionError(); }
            public static void main(String[] args) {
                String secret = "EXAMPLE_" + "abcd-0123".repeat(3);
                String fake = "7000000007:" + secret;
                for (String bad : new String[]{null, "", "x", "0:"+secret, "01:"+secret, "1:tiny", "1: "+secret,
                        "1:"+secret+":", "7:"+secret+"@", "9223372036854775808:"+secret, "1:"+secret.repeat(5)}) {
                    check(BotAuthorization.parse(bad, 1, "api") == null);
                }
                check(BotAuthorization.parse(fake,0,"api")==null);
                check(BotAuthorization.parse(fake,1,null)==null);
                StringBuilder editor = new StringBuilder("  "+fake+"\n");
                BotAuthorization request = BotAuthorization.parse(editor, 33, "example");
                editor.setLength(0);
                check(request != null && request.botId == 7000000007L);
                check(!request.toString().contains(secret));
                SerializedData size = new SerializedData(true);
                request.serializeToStream(size);
                SerializedData payload = new SerializedData();
                request.serializeToStream(payload);
                SerializedData expected = new SerializedData();
                expected.writeInt32(0x67a3ff2c);
                expected.writeInt32(0);
                expected.writeInt32(33);
                expected.writeString("example");
                expected.writeString(fake);
                check(size.length() == expected.length());
                check(Arrays.equals(payload.toByteArray(), expected.toByteArray()));
                request.freeResources();
                request.freeResources();
                SerializedData after = new SerializedData();
                request.serializeToStream(after);
                SerializedData cleared = new SerializedData(after.toByteArray());
                cleared.readInt32(true);
                cleared.readInt32(true);
                cleared.readInt32(true);
                cleared.readString(true);
                check(Arrays.equals(cleared.readByteArray(true), new byte[fake.length()]));
            }
        }""", "BotLoginWire")


def test_bot_does_not_use_plugin_request_hooks_or_persist_credentials():
    transport = (JAVA / "org/telegram/tgnet/ConnectionsManager.java").read_text("utf-8")
    dispatch = transport[transport.index("final boolean botLogin = object instanceof BotAuthorization;"):]
    assert dispatch.count("!botLogin && app.exteraless.plugins.PluginsController") >= 2
    assert "if (!botLogin && BuildVars.LOGS_ENABLED)" in dispatch.split("FileLog.dumpResponseAndRequest")[0]
    form = (JAVA / "app/heartgram/accounts/BotTokenLogin.java").read_text("utf-8")
    for guard in ("!auth.user.bot", "auth.user.id != expectedId", "FLAG_SECURE", "setSaveEnabled(false)",
                  "generation != attempt", "alreadyActive(expectedId)", "if (emptySlot()) connections.cleanup(true)"):
        assert guard in form
    for secret_sink in ("input.getText().toString()", "SharedPreferences", "putString(", "FileLog.", "Clipboard"):
        assert secret_sink not in form


def test_callback_update_packet(tmp_path):
    """A bot callback must not desynchronise the next entry in TL_updates."""
    tl = JAVA / "org/telegram/tgnet"
    rpc = (tl / "TLRPC.java").read_text(encoding="utf-8")
    updates = (tl / "tl/TL_update.java").read_text(encoding="utf-8")
    handlers = updates[updates.index("public static class TL_updateBotCallbackQuery "):
                       updates.index("public static class TL_updateEphemeralBotCallbackQuery ")]
    cases = rpc[rpc.index("case TL_update.TL_updateBotCallbackQuery.constructor:"):
                rpc.index("case TL_update.TL_updateEphemeralBotCallbackQuery.constructor:")]
    ids = rpc[rpc.index("public static class TL_inputBotInlineMessageID "):
              rpc.index("public static abstract class SecurePlainData ")]
    classes = ("AbstractSerializedData", "SerializedData", "InputSerializedData",
               "OutputSerializedData", "TLDataSourceType")
    run_java(tmp_path, [tl / (s + ".java") for s in classes], {
        "org.telegram.tgnet.NativeByteBuffer": "public class NativeByteBuffer {}",
        "org.telegram.messenger.BuildVars": "public class BuildVars {public static boolean LOGS_ENABLED=true;}",
        "org.telegram.messenger.FileLog": "public class FileLog {public static void e(Object v){throw new AssertionError(v);}}",
        "org.telegram.tgnet.TLObject": """public class TLObject {
            public static final int FLAG_0=1, FLAG_1=2, FLAG_2=4;
            static boolean hasFlag(int f,int b){return (f&b)!=0;}
            static int setFlag(int f,int b,boolean set){return set ? f|b : f&~b;}
            public void serializeToStream(OutputSerializedData out){}
            public void readParams(InputSerializedData in,boolean exception){}
            static <T extends TLObject> T TLdeserialize(Class<T> c,T value,InputSerializedData in,int k,boolean e){
                if(value==null) throw new AssertionError(k);
                value.readParams(in,e);
                return value;
            }
        }""",
        "org.telegram.tgnet.TLRPC": """public class TLRPC {
            static class Update extends TLObject {
                static Update fromConstructor(int constructor){
                    switch(constructor){""" + cases + """default: throw new AssertionError(constructor);}
                }
            }
            static class Peer extends TLObject {
                long id;
                static Peer TLdeserialize(InputSerializedData in,int k,boolean e){
                    if(k!=0x59511722) throw new AssertionError();
                    Peer p=new Peer(); p.id=in.readInt64(e); return p;
                }
                public void serializeToStream(OutputSerializedData out){out.writeInt32(0x59511722);out.writeInt64(id);}
            }
            static class Message extends TLObject {
                int id;
                static Message TLdeserialize(InputSerializedData in,int k,boolean e){
                    if(k!=0x90a6ca84 || in.readInt32(e)!=0) throw new AssertionError();
                    Message m=new Message(); m.id=in.readInt32(e); return m;
                }
                public void serializeToStream(OutputSerializedData out){
                    out.writeInt32(0x90a6ca84);out.writeInt32(0);out.writeInt32(id);
                }
            }
        """ + ids + "}",
        "org.telegram.tgnet.TL_update": "public class TL_update {" + handlers + "}",
    }, """
        import java.util.Arrays;
        public class CallbackPacket {
            static void empty(SerializedData w,int id){
                w.writeInt32(0x90a6ca84); w.writeInt32(0); w.writeInt32(id);
            }
            public static void main(String[] args) {
                for(int kind=0;kind<4;kind++) for(int opt=0;opt<4;opt++) {
                    int flags=kind==3 ? (opt&1)|((opt&2)<<1) : opt;
                    SerializedData w=new SerializedData();
                    w.writeInt32(kind==0 ? 0xb9cfc48d : kind==3 ? 0x1ea2fda7 : 0x691e9052);
                    w.writeInt32(flags); w.writeInt64(Long.MIN_VALUE+4); w.writeInt64(9000000000L);
                    if(kind==0){
                        w.writeInt32(0x59511722); w.writeInt64(7800000000L); w.writeInt32(123);
                    } else if(kind==3){
                        w.writeString("test"); empty(w,18); if((flags&4)!=0) empty(w,17);
                    } else {
                        w.writeInt32(kind==1 ? 0x890c3d89 : 0xb6d915d7); w.writeInt32(4);
                        w.writeInt64(8900000000L); if(kind==2) w.writeInt32(41); w.writeInt64(-42);
                    }
                    w.writeInt64(6000000001L);
                    if((flags&1)!=0) w.writeByteArray(new byte[]{0,-1,9,0,3});
                    if((flags&2)!=0) w.writeString("game");
                    w.writeInt32(0x12345678);
                    SerializedData in=new SerializedData(w.toByteArray());
                    TLRPC.Update item=TLRPC.Update.fromConstructor(in.readInt32(true));
                    item.readParams(in,true);
                    if(in.readInt32(true)!=0x12345678 || in.remaining()!=0) throw new AssertionError();
                    SerializedData out=new SerializedData();
                    item.serializeToStream(out); out.writeInt32(0x12345678);
                    if(!Arrays.equals(w.toByteArray(),out.toByteArray())) throw new AssertionError();
                }
            }
        }""", "org.telegram.tgnet.CallbackPacket")
