"""Verify the Actions checkout filters against the project's real submodule paths."""
from configparser import ConfigParser
import os
from pathlib import Path
import re
import subprocess

import pytest


ROOT = Path(__file__).resolve().parents[1]
BUILD = (ROOT / ".github/workflows/build.yml").read_text("utf-8")


@pytest.mark.parametrize("job", ["static", "apk"])
def test_checkout_selects_pinned_submodules(job, tmp_path):
    steps = BUILD.split(f"  {job}:\n", 1)[1].split("      - name: Checkout\n", 1)[1]
    checkout = steps.split("      - name:", 1)[0]
    assert "submodules: recursive" in checkout and "fetch-depth: 1" in checkout
    env = {key: value for key, value in os.environ.items() if not key.startswith("GIT_")}
    env.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1", GIT_ALLOW_PROTOCOL="")
    env.update(re.findall(r'^          (GIT_\w+): "?([^"\n]+)"?$', checkout, re.M))

    def git(*args, **kwargs):
        return subprocess.check_output(["git", *args], cwd=tmp_path, env=env, **kwargs).decode()

    # Apply Git's own pathspec matcher to an empty repository with synthetic
    # gitlinks. No need to fetch dependency sources or touch the working index.
    git("init", "--quiet", "--object-format=sha1")
    assert int(git("config", "--get", "submodule.fetchJobs")) == 4
    modules = ConfigParser()
    modules.read(ROOT / ".gitmodules", encoding="utf-8")
    paths = {modules[section]["path"] for section in modules.sections()}
    links = "".join(f"160000 {'1' * 40}\t{path}\n" for path in paths)
    git("update-index", "--index-info", input=links.encode())
    config = git("config", "--list").splitlines()
    filters = [item.split("=", 1)[1] for item in config if item.startswith("submodule.active=")]
    selected = set(git("ls-files", "--", *filters).splitlines())
    if job == "static":
        assert selected == {"TMessagesProj/chaquopy", "TMessagesProj_Modules/media", "TMessagesProj_Modules/jlatexmath"}
    else:
        assert not filters and selected == paths


def test_apk_keeps_compile_and_verification_gates():
    static, apk = BUILD.split("  apk:\n")
    assert ":TMessagesProj:compileDebugKotlin :TMessagesProj:compileDebugJavaWithJavac" in static
    assert "needs: [static, workflows]" in apk
    assert apk.index("heartgram-adblock/build-android.sh") < apk.index("TMessagesProj:assembleDebug")
    assert apk.index("TMessagesProj:assembleDebug") < apk.index("verify_apk.py") < apk.index("actions/upload-artifact")
