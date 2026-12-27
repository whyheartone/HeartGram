"""OTA choice and actual ABI payload checks. Does not publish or install anything."""
import re
import runpy
import struct
import zipfile

import pytest

from test_hg4_websupport import JAVA, ROOT, run_java


def test_apk_choice(tmp_path):
    run_java(tmp_path, [JAVA / "app/exteraless/updater/ReleaseApks.java"], {
        "org.json.JSONObject": """
            public class JSONObject {
                private final String name, state;
                public JSONObject(String n, String s) { name=n; state=s; }
                public String optString(String k, String fallback) {return k.equals("state") ? state : fallback;}
                public String optString(String k) {return k.equals("name") ? name : "https://example.test/a.apk";}
                public long optLong(String k) {return name.endsWith("empty.apk") ? 0 : 240;}
            }""",
        "org.json.JSONArray": """
            public class JSONArray extends java.util.ArrayList<JSONObject> {
                public JSONObject optJSONObject(int i){return get(i);}
                public int length(){return size();}
            }""",
    }, """
        import java.util.*;
        import org.json.*;
        public class Pick {
            static String prefix="HeartGram-v13.4.6-beta20.8";
            static void expect(JSONArray a,String want,String... abis){
                var result=ReleaseApks.select(a,abis);
                String actual=result==null ? null : result.optString("name");
                String required=want==null ? null : prefix+want+".apk";
                if(!Objects.equals(actual,required))throw new AssertionError(Arrays.toString(abis)+" "+actual+" != "+required);
            }
            public static void main(String[] args) {
                JSONArray a=new JSONArray();
                a.add(null);
                a.add(new JSONObject(prefix+"-x86_64.apk","uploaded"));
                a.add(new JSONObject(prefix+"-x86.apk","starter"));
                a.add(new JSONObject(prefix+"-arm64-v8a.apk.sha256","uploaded"));
                a.add(new JSONObject("helper.apk","uploaded"));
                a.add(new JSONObject(prefix+"-riscv64.apk","uploaded"));
                expect(a,null,"x86");
                expect(a,null,"arm64-v8a");
                expect(a,"-x86_64","x86_64","x86");
                a.add(new JSONObject(prefix+".apk","uploaded"));
                expect(a,"","arm64-v8a");
                a.add(new JSONObject(prefix+"-universal.apk","uploaded"));
                expect(a,"-universal","armeabi-v7a");
                expect(a,"-universal");
                a.add(new JSONObject(prefix+"-armeabi-v7a.apk","uploaded"));
                expect(a,"-armeabi-v7a","arm64-v8a","armeabi-v7a");
                expect(a,"-universal","arm64-v8a");
                a.add(new JSONObject(prefix+"-arm64-v8a.apk","uploaded"));
                a.add(new JSONObject(prefix+"-x86.apk","uploaded"));
                Random random=new Random(4711);
                for(int i=0;i<200;i++){
                    Collections.shuffle(a,random);
                    expect(a,"-armeabi-v7a","armeabi-v7a");
                    expect(a,"-arm64-v8a","arm64-v8a","armeabi-v7a");
                    expect(a,"-x86","x86","armeabi-v7a");
                    expect(a,"-x86_64","x86_64","x86","arm64-v8a","armeabi-v7a");
                    expect(a,"-universal","riscv64");
                }
            }
        }""", "app.exteraless.updater.Pick")


def test_apk_libraries(tmp_path):
    module = runpy.run_path(str(ROOT / ".github/scripts/verify_apk.py"))
    verify, abis = module["verify"], module["ELF"]
    assert set(abis) == {"arm64-v8a", "armeabi-v7a", "x86_64", "x86"}
    apk = tmp_path / "test.apk"

    def write(architectures, wrong=False):
        with zipfile.ZipFile(apk, "w") as archive:
            for abi in architectures:
                cls, machine = abis[abi]
                header = b"\x7fELF" + bytes((cls, 1)) + bytes(12) + struct.pack("<H", machine if not wrong else 0)
                for lib in module["REQUIRED"] | {"libtmessages.49.so"}:
                    archive.writestr(f"lib/{abi}/{lib}", header)
                for asset in (f"bootstrap-native/{abi}/java/chaquopy.so", f"stdlib-{abi}.imy", f"requirements-{abi}.imy"):
                    archive.writestr("assets/chaquopy/" + asset, header)

    for abi in abis:
        write([abi])
        verify(apk, abi)
        with pytest.raises(ValueError, match="missing"):
            verify(apk, "universal")
    write(abis)
    verify(apk, "universal")
    with pytest.raises(ValueError, match="unexpected"):
        verify(apk, "x86")
    write(["arm64-v8a"], wrong=True)
    with pytest.raises(ValueError, match="architecture"):
        verify(apk, "arm64-v8a")


def test_release_targets_match():
    abis = set(runpy.run_path(str(ROOT / ".github/scripts/verify_apk.py"))["ELF"])
    rust = (ROOT / "Tools/heartgram-adblock/build-android.sh").read_text("utf-8")
    gradle = (ROOT / "TMessagesProj/build.gradle").read_text("utf-8")
    assert set(re.search(r"universal\) abis=\((.*?)\)", rust)[1].split()) == abis
    universal = re.search(r"if \(nativeTarget == 'universal'\) \{\s*targetAbis = \[(.*?)\]", gradle)[1]
    assert set(re.findall(r"'([^']+)'", universal)) == abis
    release = (ROOT / ".github/workflows/release.yml").read_text("utf-8")
    assert set(re.search(r"target: \[(.*?)\]", release)[1].split(", ")) == abis | {"universal"}
    assert set(re.search(r"for abi in (.*?); do", release)[1].split()) == abis | {"universal"}
    assert "skip-decompress: true" in release
    assert "github.event.inputs.build_only == 'false'" in release
    for workflow in (release, (ROOT / ".github/workflows/build.yml").read_text("utf-8")):
        assert "archive: false" in workflow
        assert "verify_apk.py" in workflow
