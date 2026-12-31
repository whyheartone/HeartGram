"""Offline checks for the bot TL request, credentials lifetime and incoming updates."""
import re

from test_hg4_websupport import JAVA, run_java


def test_bot_request_wire_and_lifetime(tmp_path):
    tl = JAVA / "org/telegram/tgnet"
    classes = ("AbstractSerializedData", "SerializedData", "InputSerializedData",
               "OutputSerializedData", "TLDataSourceType", "TLMethod", "BotAuthorization")
    run_java(tmp_path, [tl / (s + ".java") for s in classes], {
        "org.telegram.tgnet.NativeByteBuffer": "public class NativeByteBuffer {}",
        "org.telegram.messenger.BuildVars": "public class BuildVars {public static boolean LOGS_ENABLED=true;}",
        "org.telegram.messenger.FileLog": "public class FileLog {public static void e(Object v){throw new AssertionError(v);}}",
        "org.telegram.tgnet.TLObject": """public class TLObject {
            public String getName(){return "";}
            public void serializeToStream(OutputSerializedData data){}
            public TLObject deserializeResponse(InputSerializedData stream,int constructor,boolean exception){return null;}
            public void freeResources(){}
        }""",
        "org.telegram.tlgen.TLGen_auth_Authorization": """import org.telegram.tgnet.*;
        public class TLGen_auth_Authorization extends TLObject {
            public static TLGen_auth_Authorization TLdeserialize(InputSerializedData stream,int constructor,boolean exception){
                return new TLGen_auth_Authorization();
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


def test_bot_event_coverage():
    """A missing decoder aborts the entire difference, even for an event the UI ignores."""
    config = (JAVA.parent / "tlgen/classes.tlgen").read_text("utf-8")
    assert not re.findall(r"^\s*ignore updateBot\w+", config, re.M)
    generated = JAVA.parents[2] / "build/generated/java/generateTlMethods/org/telegram/tlgen"
    if not generated.is_dir():
        import pytest
        pytest.skip("Generate TL classes to check QTS routing")
    controller = (JAVA / "org/telegram/messenger/MessagesController.java").read_text("utf-8")
    routing = controller.split("private static int getUpdateQts(", 1)[1].split("public static long getUpdateChannelId(", 1)[0]
    dispatch = (generated / "TLGen_Update.java").read_text("utf-8")
    for event in re.findall(r"constructor (updateBot\w+)#", config):
        name = "TLGen_Update_" + event
        assert "return new " + name + "();" in dispatch
        if "public int qts;" in (generated / (name + ".java")).read_text("utf-8"):
            assert re.search(r"instanceof " + name + r"\b", routing), name


def test_callback_update_packet(tmp_path):
    """Parse bot updates in live packets and in both updates.getDifference variants."""
    tl = JAVA / "org/telegram/tgnet"
    generated = JAVA.parents[2] / "build/generated/java/generateTlMethods/org/telegram/tlgen"
    if not generated.is_dir():
        import pytest
        pytest.skip("Run :TMessagesProj:generateTlMethods before the packet probe")
    # Use the layer's actual readers, writers and constructor dispatch. Keep only the
    # branches exercised below to avoid depending on the entire Android classpath.
    events = {"TLGen_Update_update" + name for name in (
        "BotStopped", "BotMessageReaction", "BotMessageReactions", "ChatParticipant", "BotChatInviteRequester", "BotInlineQuery",
        "BotInlineSend", "BotCallbackQuery", "InlineBotCallbackQuery", "BusinessBotCallbackQuery",
    )}
    sources = {}
    for name in sorted(events | {"TLGen_Update", "TLGen_updates_State", "TLGen_updates_Difference",
            "TLGen_InputBotInlineMessageID", "TLGen_InputBotInlineMessageID_inputBotInlineMessageID",
            "TLGen_InputBotInlineMessageID_inputBotInlineMessageID64"} |
            {"TLGen_updates_Difference_difference" + x for x in ("", "Empty", "Slice", "TooLong")}):
        java = (generated / (name + ".java")).read_text("utf-8").split("package org.telegram.tlgen;", 1)[1]
        if name == "TLGen_Update":
            java = re.sub(r"case (\w+)\.constructor:\s*return new \w+\(\);",
                          lambda m: m[0] if m[1] in events else "", java)
        for stub in ("Chat", "User", "EncryptedMessage", "Peer", "GeoPoint", "InlineQueryPeerType", "ExportedChatInvite"):
            java = java.replace("TLGen_" + stub, "TLRPC." + stub)
        sources["org.telegram.tgnet." + name] = java
    # Unrelated vectors are empty. If a parsed update overruns its boundary, fail.
    empty_types = "".join("""
        static class TYPE extends TLObject {
            static TYPE TLdeserialize(InputSerializedData in,int k,boolean e){throw new AssertionError();}
        }
    """.replace("TYPE", name) for name in ("ForumTopic", "EncryptedMessage", "Chat", "User"))
    classes = ("AbstractSerializedData", "SerializedData", "InputSerializedData",
               "OutputSerializedData", "TLDataSourceType", "TLEnum", "TLEnumObject", "Vector")
    run_java(tmp_path, [tl / (s + ".java") for s in classes], {
        "org.telegram.tgnet.NativeByteBuffer": "public class NativeByteBuffer {}",
        "org.telegram.messenger.BuildVars": "public class BuildVars {public static boolean LOGS_ENABLED=true;}",
        "org.telegram.messenger.FileLog": "public class FileLog {public static void e(Object v){throw new AssertionError(v);}}",
        "org.telegram.messenger.Utilities": """public class Utilities {
            public interface Callback<T> { void run(T t); }
            public interface CallbackReturn<T,R> { R run(T t); }
        }""",
        "org.telegram.tgnet.TLParseException": """class TLParseException {
            static void doThrowOrLog(InputSerializedData s,String t,int k,boolean e){throw new AssertionError(t);}
        }""",
        "org.telegram.tgnet.TLObject": """public class TLObject {
            public String getName(){return "";}
            public static final int FLAG_0=1, FLAG_1=2, FLAG_2=4;
            static boolean hasFlag(int f,int b){return (f&b)!=0;}
            static int setFlag(int f,int b,boolean set){return set ? f|b : f&~b;}
            public void serializeToStream(OutputSerializedData out){}
            public void readParams(InputSerializedData in,boolean exception){}
            static <T extends TLObject> T TLdeserialize(String c,T value,InputSerializedData in,int k,boolean e){
                if(value==null) throw new AssertionError(k);
                value.readParams(in,e);
                return value;
            }
        }""",
        "org.telegram.tgnet.TLRPC": """import java.util.ArrayList;
        public class TLRPC {
            """ + empty_types + """
            static class Peer extends TLObject {
                long id;
                static Peer TLdeserialize(InputSerializedData in,int k,boolean e){
                    if(k!=0x59511722) throw new AssertionError();
                    Peer p=new Peer(); p.id=in.readInt64(e); return p;
                }
                public void serializeToStream(OutputSerializedData out){out.writeInt32(0x59511722);out.writeInt64(id);}
            }
            static class Reaction extends TLObject {
                String emoticon;
                static Reaction TLdeserialize(InputSerializedData in,int k,boolean e){
                    if(k!=0x1b2286b8) throw new AssertionError(k);
                    var result=new Reaction(); result.emoticon=in.readString(e); return result;
                }
                public void serializeToStream(OutputSerializedData out){
                    out.writeInt32(0x1b2286b8); out.writeString(emoticon);
                }
            }
            static class ReactionCount extends TLObject {
                Reaction reaction; int count;
                static ReactionCount TLdeserialize(InputSerializedData in,int k,boolean e){
                    if(k!=0xa3d1cb80 || in.readInt32(e)!=0) throw new AssertionError(k);
                    var result=new ReactionCount();
                    result.reaction=Reaction.TLdeserialize(in,in.readInt32(e),e); result.count=in.readInt32(e);
                    return result;
                }
                public void serializeToStream(OutputSerializedData out){
                    out.writeInt32(0xa3d1cb80); out.writeInt32(0); reaction.serializeToStream(out); out.writeInt32(count);
                }
            }
            static class GeoPoint extends TLObject {
                static GeoPoint TLdeserialize(InputSerializedData in,int k,boolean e) {
                    if(k!=800) throw new AssertionError(k);
                    return new GeoPoint();
                }
                public void serializeToStream(OutputSerializedData out){out.writeInt32(800);}
            }
            static class InlineQueryPeerType extends TLObject {
                static InlineQueryPeerType TLdeserialize(InputSerializedData in,int k,boolean e) {
                    if(k!=801) throw new AssertionError(k);
                    return new InlineQueryPeerType();
                }
                public void serializeToStream(OutputSerializedData out){out.writeInt32(801);}
            }
            static class ChatParticipant extends TLObject {
                static ChatParticipant TLdeserialize(InputSerializedData in,int k,boolean e) {
                    if(k!=802) throw new AssertionError(k);
                    return new ChatParticipant();
                }
                public void serializeToStream(OutputSerializedData out){out.writeInt32(802);}
            }
            static class ExportedChatInvite extends TLObject {
                static ExportedChatInvite TLdeserialize(InputSerializedData in,int k,boolean e) {
                    if(k!=803) throw new AssertionError(k);
                    return new ExportedChatInvite();
                }
                public void serializeToStream(OutputSerializedData out){out.writeInt32(803);}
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
        }""",
        **sources,
    }, """
        import java.util.Arrays;
        public class CallbackPacket {
            static void empty(SerializedData w,int id){
                w.writeInt32(0x90a6ca84); w.writeInt32(0); w.writeInt32(id);
            }
            static void stopped(SerializedData w,int bool) {
                w.writeInt32(0xc4870a49);
                w.writeInt64(8_987_654_321L);
                w.writeInt32(1_790_000_000);
                w.writeInt32(bool);
                w.writeInt32(312);
            }
            static void vector(SerializedData w,int count){
                w.writeInt32(0x1cb5c415); w.writeInt32(count);
            }
            static void checkDifference(boolean slice){
                SerializedData w=new SerializedData();
                w.writeInt32(slice ? 0x07c52f53 : 0xb78fca40);
                w.writeInt32(0);
                vector(w,0); vector(w,0); // new messages, encrypted messages
                vector(w,3); // reaction followed by aggregate and unrelated update
                w.writeInt32(0xac21d3ce); w.writeInt32(0x59511722); w.writeInt64(11);
                w.writeInt32(42); w.writeInt32(1_790_000_000);
                w.writeInt32(0x59511722); w.writeInt64(22);
                vector(w,0); vector(w,1); w.writeInt32(0x1b2286b8); w.writeString("👍"); w.writeInt32(310);
                w.writeInt32(0x09cb7759); w.writeInt32(0x59511722); w.writeInt64(11);
                w.writeInt32(42); w.writeInt32(1_790_000_000);
                vector(w,1); w.writeInt32(0xa3d1cb80); w.writeInt32(0);
                w.writeInt32(0x1b2286b8); w.writeString("👍"); w.writeInt32(3); w.writeInt32(311);
                stopped(w,0x997275b5);
                vector(w,0); vector(w,0); // chats, users
                w.writeInt32(0xa56c2a3e); // state or intermediate_state
                w.writeInt32(10); w.writeInt32(313); w.writeInt32(1_790_000_001);
                w.writeInt32(7); w.writeInt32(2);
                var in=new SerializedData(w.toByteArray());
                var diff=TLGen_updates_Difference.TLdeserialize(in,in.readInt32(true),true);
                var state=slice ? diff.intermediate_state : diff.state;
                var reaction=(TLGen_Update_updateBotMessageReaction) diff.other_updates.get(0);
                var aggregate=(TLGen_Update_updateBotMessageReactions) diff.other_updates.get(1);
                if(reaction.qts!=310 || reaction.actor.id!=22 || reaction.new_reactions.size()!=1
                        || aggregate.qts!=311 || aggregate.reactions.get(0).count!=3) throw new AssertionError();
                var stop=(TLGen_Update_updateBotStopped) diff.other_updates.get(2);
                if(diff.other_updates.size()!=3 || !stop.stopped || stop.qts!=312 || stop.user_id!=8_987_654_321L
                        || state.qts!=313 || state.unread_count!=2 || in.remaining()!=0) throw new AssertionError();
                SerializedData out=new SerializedData();
                diff.serializeToStream(out);
                if(!Arrays.equals(w.toByteArray(),out.toByteArray())) throw new AssertionError();
            }
            public static void main(String[] args) {
                checkDifference(false);
                checkDifference(true);
                for (int mask=0; mask<8; mask++) {
                    SerializedData wire=new SerializedData();
                    wire.writeInt32(0x496f379c);wire.writeInt32(mask&3);
                    wire.writeInt64(11);wire.writeInt64(12);wire.writeString("query");
                    if ((mask&1)!=0) wire.writeInt32(800);
                    if ((mask&2)!=0) wire.writeInt32(801);
                    wire.writeString("next");
                    wire.writeInt32(0x12f12a07);wire.writeInt32(mask&1);
                    wire.writeInt64(12);wire.writeString("query");
                    if ((mask&1)!=0) wire.writeInt32(800);
                    wire.writeString("result");
                    wire.writeInt32(0x7cb34d79);wire.writeInt32(mask&1);wire.writeInt32(0x59511722);wire.writeInt64(123);
                    wire.writeInt32(120);wire.writeInt64(12);wire.writeString("about");wire.writeInt32(803);wire.writeInt32(44);
                    if ((mask&1)!=0) wire.writeInt64(123456L);
                    wire.writeInt32(0xd087663a);wire.writeInt32(mask);wire.writeInt64(123);wire.writeInt32(121);
                    wire.writeInt64(10);wire.writeInt64(12);
                    if ((mask&1)!=0) wire.writeInt32(802);
                    if ((mask&2)!=0) wire.writeInt32(802);
                    if ((mask&4)!=0) wire.writeInt32(803);
                    wire.writeInt32(45);
                    SerializedData in=new SerializedData(wire.toByteArray());
                    SerializedData out=new SerializedData();
                    for(int n=0;n<4;n++){
                        var event=TLGen_Update.TLdeserialize(in,in.readInt32(true),true);
                        event.serializeToStream(out);
                    }
                    if(in.remaining()!=0 || !Arrays.equals(wire.toByteArray(),out.toByteArray())) throw new AssertionError();
                }
                for(int kind=0;kind<4;kind++) for(int opt=0;opt<4;opt++) {
                    int flags=kind==3 ? (opt&1)|((opt&2)<<1) : opt;
                    SerializedData w=new SerializedData();
                    boolean blocked=(opt&1)!=0;
                    stopped(w,blocked ? 0x997275b5 : 0xbc799737);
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
                    var stop=(TLGen_Update_updateBotStopped) TLGen_Update.TLdeserialize(in,in.readInt32(true),true);
                    if(stop.user_id!=8_987_654_321L || stop.date!=1_790_000_000 ||
                            stop.stopped!=blocked || stop.qts!=312) throw new AssertionError();
                    TLGen_Update item=TLGen_Update.TLdeserialize(in,in.readInt32(true),true);
                    if(in.readInt32(true)!=0x12345678 || in.remaining()!=0) throw new AssertionError();
                    SerializedData out=new SerializedData();
                    stop.serializeToStream(out);
                    item.serializeToStream(out); out.writeInt32(0x12345678);
                    if(!Arrays.equals(w.toByteArray(),out.toByteArray())) throw new AssertionError();
                }
                SerializedData bad=new SerializedData();
                stopped(bad,1); // TL Bool must carry an actual Bool constructor.
                SerializedData in=new SerializedData(bad.toByteArray());
                try {
                    TLGen_Update.TLdeserialize(in,in.readInt32(true),true);
                    throw new AssertionError("invalid Bool accepted");
                } catch(RuntimeException expected) {}
            }
        }""", "org.telegram.tgnet.CallbackPacket")


def test_bot_stop_qts_sequence(tmp_path):
    """Run the actual routing and batching branches with in-memory queue/storage."""
    code = (JAVA / "org/telegram/messenger/MessagesController.java").read_text("utf-8")
    classify = code[code.index("private int getUpdateType("):code.index("private static int getUpdatePts(")]
    qts = code[code.index("private static int getUpdateQts("):code.index("public static long getUpdateChannelId(")]
    route = code.split("if (updates instanceof TLGen_Updates_updateShort) {", 1)[1].split(
        "ArrayList<TLGen_Update> arr =", 1)[0]
    batch = code.split("else if (getUpdateType(update) == 1) {", 1)[1].split(
        "} else if (getUpdateType(update) == 2)", 1)[0]
    kinds = sorted(set(re.findall(r"\b(TLGen_Update_update\w+)", classify + qts)))
    types = "".join(f"static class {name} extends TLGen_Update {{int qts; Object peer;}}" for name in kinds)
    run_java(tmp_path, [], {}, """
        import java.util.ArrayList;
        public class QueueProbe {
            static class TLGen_Peer_peerChannel {}
            static class TLGen_Update {}
            static class TLGen_Updates_updates {
                int pts,date;
                Object users,chats;
                TLGen_Update update;
                ArrayList<TLGen_Update> updates=new ArrayList<>();
            }
            static class TLGen_Updates_updateShort extends TLGen_Updates_updates {}
            """ + types + """
            static class BuildVars {static final boolean LOGS_ENABLED=false;}
            static class FileLog {static void d(String s){}}
            int last=10;
            QueueProbe getMessagesStorage(){return this;}
            int getLastQtsValue(){return last;}
            void setLastQtsValue(int value){last=value;}
            boolean gettingDifference,needGetDiff,needReceivedQueue;
            long updatesStartWaitTimeQts;
            ArrayList<TLGen_Updates_updates> updatesQueueQts=new ArrayList<>();
            ArrayList<TLGen_Update> delivered=new ArrayList<>();
            void processUpdateArray(ArrayList<TLGen_Update> list,Object u,Object c,boolean diff,int date){
                delivered.addAll(list);
            }
            """ + classify + qts + """
            void processUpdatesInternal(TLGen_Updates_updates updates,boolean fromQueue){
                if(updates instanceof TLGen_Updates_updateShort){""" + route + """}
                for(int a=0;a<updates.updates.size();a++){
                    TLGen_Update update=updates.updates.get(a);
                    if(getUpdateType(update)!=1) throw new AssertionError();
                    """ + batch + """
                }
            }
            static TLGen_Update stop(int qts) {
                var s=new TLGen_Update_updateBotStopped(); s.qts=qts; return s;
            }
            static void check(boolean ok){if(!ok)throw new AssertionError();}
            public static void main(String[] args){
                QueueProbe probe=new QueueProbe();
                var shortForm=new TLGen_Updates_updateShort();
                shortForm.update=stop(11);
                probe.processUpdatesInternal(shortForm,false);
                check(probe.last==11 && probe.delivered.size()==1);
                var batch=new TLGen_Updates_updates();
                batch.updates.add(stop(11)); batch.updates.add(stop(12)); batch.updates.add(stop(13));
                probe.processUpdatesInternal(batch,false);
                check(probe.last==13 && probe.delivered.size()==3 && probe.updatesQueueQts.isEmpty());
                shortForm.update=stop(15);
                probe.processUpdatesInternal(shortForm,false);
                check(probe.last==13 && probe.updatesQueueQts.size()==1 && !probe.needReceivedQueue);
                QueueProbe mixed=new QueueProbe();
                var vote=new TLGen_Update_updateMessagePollVote(); vote.qts=11;
                var joined=new TLGen_Update_updateChannelParticipant(); joined.qts=12;
                var media=new TLGen_Update_updateBotPurchasedPaidMedia(); media.qts=13;
                var sub=new TLGen_Update_updateBotStarsSubscription(); sub.qts=14;
                var managed=new TLGen_Update_updateManagedBot(); managed.qts=15;
                shortForm.update=vote;
                mixed.processUpdatesInternal(shortForm,false);
                var events=new TLGen_Updates_updates();
                var reaction=new TLGen_Update_updateBotMessageReaction(); reaction.qts=16;
                var aggregate=new TLGen_Update_updateBotMessageReactions(); aggregate.qts=17;
                var business=new TLGen_Update_updateBotBusinessConnect(); business.qts=18;
                java.util.Collections.addAll(events.updates,joined,media,sub,managed,reaction,aggregate,business,stop(19));
                mixed.processUpdatesInternal(events,false);
                check(mixed.last==19 && mixed.delivered.size()==9 && mixed.updatesQueueQts.isEmpty() && !mixed.needReceivedQueue);
                var encrypted=new TLGen_Update_updateNewEncryptedMessage();
                encrypted.qts=14;
                var user=new TLGen_Updates_updates(); user.updates.add(encrypted);
                probe.processUpdatesInternal(user,false);
                check(probe.last==14 && probe.needReceivedQueue);
            }
        }""", "sample.QueueProbe")
