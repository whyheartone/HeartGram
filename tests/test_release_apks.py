"""OTA choice and actual ABI payload checks. Does not publish or install anything."""
import hashlib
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
            static String prefix;
            static void expect(JSONArray a,String want,String... abis){
                var result=ReleaseApks.select(a,abis);
                String actual=result==null ? null : result.optString("name");
                String required=want==null ? null : prefix+want+".apk";
                if(!Objects.equals(actual,required))throw new AssertionError(Arrays.toString(abis)+" "+actual+" != "+required);
            }
            public static void main(String[] args) {
                checkAssets("HeartGram-v13.4.6-beta20.8");
                checkAssets("HeartGram-v13.4.6-beta.21");
                checkAssets("HeartGram-v13.4.6-beta.22");
            }
            static void checkAssets(String name) {
                prefix=name;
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
                JSONArray three=new JSONArray();
                three.add(new JSONObject(prefix+"-arm64-v8a.apk","uploaded"));
                three.add(new JSONObject(prefix+"-armeabi-v7a.apk","uploaded"));
                expect(three,"-arm64-v8a","x86_64","x86","arm64-v8a");
                three.add(new JSONObject(prefix+"-universal.apk","uploaded"));
                a.add(new JSONObject(prefix+"-x86.apk","uploaded"));
                Random random=new Random(4711);
                for(int i=0;i<200;i++){
                    Collections.shuffle(three,random);
                    expect(three,"-arm64-v8a","arm64-v8a","armeabi-v7a");
                    expect(three,"-armeabi-v7a","armeabi-v7a");
                    expect(three,"-universal","x86");
                    expect(three,"-universal","x86_64","x86");
                    expect(three,"-universal","x86_64","x86","arm64-v8a","armeabi-v7a");
                    expect(three,"-universal","x86","armeabi-v7a");
                    Collections.shuffle(a,random);
                    expect(a,"-armeabi-v7a","armeabi-v7a");
                    expect(a,"-arm64-v8a","arm64-v8a","armeabi-v7a");
                    expect(a,"-x86","x86","armeabi-v7a");
                    expect(a,"-x86_64","x86_64","x86","arm64-v8a","armeabi-v7a");
                    expect(a,"-universal","riscv64");
                }
            }
        }""", "app.exteraless.updater.Pick")


def test_release_channel_and_version(tmp_path):
    source = (JAVA / "app/exteraless/updater/GitHubUpdater.java").read_text("utf-8")

    def part(start, end):
        i = source.index(start)
        return source[i:source.index(end, i)]

    code = "\n".join([
        part("private static final Pattern VERSION", ";") + ";",
        part("private static final Pattern BETA", ";") + ";",
        part("public static boolean matchesCurrentChannel", "public static boolean isBannerHidden"),
        part("private static int[] betaParts", "private static volatile OkHttpClient"),
        part("private static int comparePublishedReleases", "private static Boolean isNewer"),
    ])
    main = """
        import java.util.regex.*;
        public class Channel {
            static class Release {String tag, name, apkName; boolean prerelease; long published;}
            static class BuildConfig {static String BUILD_BETA_LABEL="beta20.8", VERSION_NAME="13.4.6-beta20.8";}
            static class BuildVars {static String BUILD_VERSION_STRING="13.4.6";}
            static class UpdateHelper {static final int UPDATE_OFF=0, UPDATE_CHANNEL_BETA=2;}
            static class NaConfig {
                static NaConfig INSTANCE = new NaConfig();
                int channel;
                NaConfig getAutoUpdateChannel(){return this;}
                int Int(){return channel;}
            }
    """ + code + """
            public static void main(String[] args) {
                Release old=new Release();
                old.tag="v13.4.6-beta20.8";
                old.prerelease=true;
                for(String label : new String[]{"beta21", "beta.21", "Beta 21"}) {
                    Release next=new Release();
                    next.tag="v13.4.6-"+label;
                    if(comparePublishedReleases(old,next)>=0 || !Boolean.TRUE.equals(compareReleasesLocal(next)))
                        throw new AssertionError(label);
                    for(int i=0; i<=2; i++){
                        NaConfig.INSTANCE.channel=i;
                        if(matchesCurrentChannel(next)!=(i!=0) || matchesCurrentChannel(old)!=(i==2))
                            throw new AssertionError(label+" channel "+i);
                    }
                    next.prerelease=true;
                    NaConfig.INSTANCE.channel=1;
                    if(matchesCurrentChannel(next))throw new AssertionError("preview leaked");
                }
                BuildConfig.BUILD_BETA_LABEL="beta21";
                old.tag="v13.4.6-beta.21";
                if(!Boolean.FALSE.equals(compareReleasesLocal(old)))throw new AssertionError("self update");
                Release stable=new Release();
                stable.tag="v13.4.6-beta.22";
                stable.name="HeartGram v13.4.6 Beta 22";
                NaConfig.INSTANCE.channel=1;
                if(!matchesCurrentChannel(stable) || comparePublishedReleases(old,stable)>=0
                        || !Boolean.TRUE.equals(compareReleasesLocal(stable)))throw new AssertionError("stable from beta21");
                BuildConfig.BUILD_BETA_LABEL="beta22";
                if(!Boolean.FALSE.equals(compareReleasesLocal(stable)))throw new AssertionError("beta22 self update");
                BuildConfig.BUILD_BETA_LABEL="beta21";
                old.tag="v13.4.6-beta21.1";
                if(!Boolean.TRUE.equals(compareReleasesLocal(old)))throw new AssertionError("patch");
            }
        }"""
    run_java(tmp_path, [], {}, main, "Channel")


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
    files = ["arm64-v8a", "armeabi-v7a", "universal"]
    assert re.search(r"target: \[(.*?)\]", release)[1].split(", ") == files
    verify = runpy.run_path(str(ROOT / ".github/scripts/verify_release.py"))
    assert list(verify["TARGETS"]) == files
    assert "verify_release.py" in release and '--target "$RELEASE_SHA"' in release
    assert "skip-decompress: true" in release
    draft = release[release.index('if [[ -n "$DRAFT_ID"'):release.index('title="HeartGram $TAG"')]
    assert ".draft and .tag_name == $tag and .target_commitish == $sha" in draft
    assert ".object.sha == $sha" in draft and ".assets | length == 0" in draft
    assert 'gh release upload "$TAG"' in draft and "--clobber" not in draft and "exit 0" in draft
    assert "github.event.inputs.build_only == 'false'" in release
    regular = (ROOT / ".github/workflows/build.yml").read_text("utf-8")
    assert 'NATIVE_TARGET: "arm64-v8a"' in regular and "native_target:" not in regular
    for workflow in (release, regular):
        assert "archive: false" in workflow
        assert "verify_apk.py" in workflow


def test_recheck_uses_only_exact_release_artifacts(tmp_path):
    checker = runpy.run_path(str(ROOT / ".github/scripts/verify_release.py"))
    files = checker["files_for_release"]
    tag, sha = "v13.4.6-beta.21", "a" * 40
    artifacts = []
    data = {"artifacts": artifacts}
    for abi in checker["LEGACY_TARGETS"]:
        file = tmp_path / f"HeartGram-{tag}-{abi}.apk"
        file.write_bytes(abi.encode())
        artifacts.append(dict(name=file.name, workflow_run={"head_sha": sha}, expired=False,
                              size_in_bytes=file.stat().st_size, digest="sha256:" + hashlib.sha256(abi.encode()).hexdigest()))
        if len(artifacts) == 3:
            assert len(list(files(tmp_path, data, tag, sha, False))) == 3
    assert len(list(files(tmp_path, data, tag, sha, True))) == 5
    with pytest.raises(ValueError):
        list(files(tmp_path, data, tag, sha, False))
    with pytest.raises(ValueError):
        list(files(tmp_path, data, "v13.4.6-beta.22", sha, True))
    with pytest.raises(ValueError, match="source commit"):
        list(files(tmp_path, data, tag, "b" * 40, True))
    file.write_bytes(b"?" * file.stat().st_size)
    with pytest.raises(ValueError, match="SHA-256"):
        list(files(tmp_path, data, tag, sha, True))


def test_signer_and_manifest_identity():
    checker = runpy.run_path(str(ROOT / ".github/scripts/verify_release.py"))
    import ssl

    signer = hashlib.sha256(b"test-certificate").hexdigest()
    cert = "Number of signers: 1\n" + ssl.DER_cert_to_PEM_cert(b"test-certificate")
    info = "package: name='com.heartgram.messenger' versionCode='520802' versionName='13.4.6-beta21' sdkVersion='24'\n"
    assert checker["identity"](cert, info) == ("com.heartgram.messenger", 520802, "13.4.6-beta21", signer)
    label = "Signer (minSdkVersion=28, maxSdkVersion=2147483647) certificate SHA-256 digest: "
    assert checker["identity"](label + "0"*64 + "\n" + cert, info)[3] == signer
    for extra in (cert + cert, cert.replace("signers: 1", "signers: 2"), cert.split("\n", 1)[1],
                  label + signer, cert.replace("BEGIN", "BROKEN"), ""):
        with pytest.raises(ValueError):
            checker["identity"](extra, info)
    with pytest.raises(ValueError):
        checker["identity"](cert, "")
