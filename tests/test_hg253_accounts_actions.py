"""Offline checks for the bot TL request and read-only Actions selector."""
import os
import shutil
import subprocess
from pathlib import Path

import pytest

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


def test_actions_rejects_untrusted_runs_and_commits(tmp_path):
    json_jar = os.environ.get("HG_TEST_JSON_JAR")
    if not json_jar or not Path(json_jar).is_file() or not (shutil.which("javac") and shutil.which("java")):
        pytest.skip("JDK and HG_TEST_JSON_JAR required")
    fixture = tmp_path / "BuildCheck.java"
    fixture.write_text(r'''
        package app.exteraless.updater;
        import java.nio.file.*;
        import org.json.*;

        class BuildCheck implements ActionsArtifact.Reader {
            static final String sha = "a".repeat(40);
            static final String api = "https://api.github.com/repos/whyheartone/HeartGram/";
            JSONObject index, item, ref, run, git, signature;
            int calls;

            BuildCheck() {
                ref = new JSONObject().put("id",12).put("head_sha",sha).put("head_branch","main")
                      .put("repository_id",1456921282L).put("head_repository_id",1456921282L);
                item = new JSONObject().put("name","HeartGram-arm64-v8a-beta").put("id",9)
                      .put("expired",false).put("size_in_bytes",111).put("workflow_run",ref)
                      .put("archive_download_url","https://invalid.example/not-used");
                index = new JSONObject().put("artifacts",new JSONArray().put(item));
                JSONObject project = new JSONObject().put("id",1456921282L).put("full_name","whyheartone/HeartGram");
                run = new JSONObject().put("id",12).put("head_sha",sha).put("head_branch","main")
                    .put("run_number",5).put("workflow_id",417570512L).put("path",".github/workflows/build.yml")
                    .put("repository",project).put("head_repository",project).put("event","push")
                    .put("status","completed").put("conclusion","success");
                signature = new JSONObject().put("verified",true).put("reason","valid");
                JSONObject author = new JSONObject().put("id",193151130L).put("login","whyheartone");
                git = new JSONObject().put("sha",sha).put("author",author).put("committer",author)
                    .put("commit",new JSONObject().put("verification",signature));
            }
            public JSONObject read(String url) {
                calls++;
                if (url.equals(api+"actions/artifacts?name=HeartGram-arm64-v8a-beta&per_page=10")) return index;
                if (url.equals(api+"actions/runs/"+run.getLong("id"))) return run;
                if (url.equals(api+"commits/"+git.getString("sha")+"?per_page=1")) return git;
                throw new AssertionError(url);
            }
            void reject(JSONObject obj, String key, Object bad) throws Exception {
                Object original = obj.get(key);
                obj.put(key,bad);
                if (ActionsArtifact.find(this)!=null) throw new AssertionError(key);
                obj.put(key,original);
            }
            public static void main(String[] args) throws Exception {
                var b = new BuildCheck();
                var result = ActionsArtifact.find(b);
                if (b.calls!=3 || result.number()!=5 || !result.url().equals(
                        "https://github.com/whyheartone/HeartGram/actions/runs/12/artifacts/9")) throw new AssertionError();
                b.reject(b.item,"expired",true);
                b.reject(b.item,"name","unrelated");
                b.reject(b.item,"size_in_bytes",0);
                b.reject(b.ref,"head_repository_id",1234);
                b.reject(b.ref,"head_sha","../x");
                b.reject(b.run,"head_branch","fork");
                b.reject(b.run,"event","pull_request");
                b.reject(b.run,"status","queued");
                b.reject(b.run,"conclusion","cancelled");
                b.reject(b.run,"path","another.yml");
                b.reject(b.run,"workflow_id",123);
                b.reject(b.run,"head_sha","f".repeat(40));
                b.reject(b.git,"committer",new JSONObject().put("login","whyheartone"));
                b.reject(b.signature,"verified",false);
                b.reject(b.signature,"reason","expired_key");
                if (args.length > 0) {
                    var path = Path.of(args[0]);
                    b.index = new JSONObject(Files.readString(path.resolve("ci-artifacts.json")));
                    b.run = new JSONObject(Files.readString(path.resolve("ci-run.json")));
                    b.git = new JSONObject(Files.readString(path.resolve("ci-commit.json")));
                    var actual = ActionsArtifact.find(b);
                    if (actual == null || actual.number() != b.run.getLong("run_number")) throw new AssertionError();
                }
            }
        }
    ''', encoding="utf-8")
    source = JAVA / "app/exteraless/updater/ActionsArtifact.java"
    subprocess.run(["javac", "-encoding", "UTF-8", "-cp", json_jar, "-d", tmp_path, source, fixture],
                   check=True, timeout=30)
    path = os.environ.get("HG_TEST_ACTIONS_FIXTURES")
    subprocess.run(["java", "-cp", os.pathsep.join([str(tmp_path), json_jar]),
                    "app.exteraless.updater.BuildCheck", *([path] if path else [])], check=True, timeout=15)
