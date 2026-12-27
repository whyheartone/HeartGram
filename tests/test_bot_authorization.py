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
