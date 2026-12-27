"""Verify uploaded release APKs, including retries of completed Release runs."""
import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path


TARGETS = ("arm64-v8a", "armeabi-v7a", "universal")
LEGACY_TARGETS = (*TARGETS, "x86", "x86_64")
APP_ID = "com.heartgram.messenger"
SIGNER = "609ca18b155fb21dc656669e606b29524b0ee51086fe84ab4236b866839644c4"


def files_for_release(directory, data, tag, sha, retry):
    artifacts = [a for a in data["artifacts"] if a["name"].endswith(".apk")]
    targets = LEGACY_TARGETS if retry and len(artifacts) == len(LEGACY_TARGETS) else TARGETS
    expected = {f"HeartGram-{tag}-{abi}.apk": abi for abi in targets}
    indexed = {a["name"]: a for a in artifacts}
    actual = {f.name for f in directory.glob("*.apk")}
    if len(artifacts) != len(expected) or indexed.keys() != expected.keys() or actual != expected.keys():
        raise ValueError(f"{tag}: expected {sorted(expected)}, got {sorted(actual)}")
    for name, abi in expected.items():
        apk = directory / name
        info = indexed[name]
        if (info["expired"] or info["workflow_run"]["head_sha"] != sha or apk.is_symlink()
                or not apk.is_file() or apk.stat().st_size != info["size_in_bytes"]):
            raise ValueError(f"{name}: wrong source commit, expired or incomplete file")
        with apk.open("rb") as f:
            digest = hashlib.file_digest(f, "sha256").hexdigest()
        if info["digest"] != f"sha256:{digest}":
            raise ValueError(f"{name}: SHA-256 differs from Actions")
        print(f"{digest}  {apk}", flush=True)
        yield apk, abi


def identity(certificates, badging):
    # apksigner labels v3 signers by their SDK range instead of their index.
    # Reject extra or unknown signer formats instead of silently ignoring them.
    cert_lines = [s.strip() for s in certificates.splitlines()
                  if s.startswith("Signer ") and " certificate SHA-256 digest:" in s]
    counts = re.findall(r"^Number of signers:\s*(\d+)\s*$", certificates, re.MULTILINE)
    if len(cert_lines) != 1 or (counts and counts != ["1"]):
        raise ValueError(f"Expected a single signing certificate, got {len(cert_lines)} records, counts={counts}")
    signer = re.fullmatch(r"Signer (?:#1|\(minSdkVersion=\d+, maxSdkVersion=\d+\))"
                          r" certificate SHA-256 digest:\s*([0-9a-fA-F]{64})", cert_lines[0])
    if not signer:
        raise ValueError(f"Unknown apksigner label: {cert_lines[0].partition(' certificate')[0][:95]!r}")
    packages = [line for line in badging.splitlines() if line.startswith("package: ")]
    if len(packages) != 1:
        raise ValueError(f"Expected one manifest, got {len(packages)}")
    fields = dict(re.findall(r"\b(name|versionCode|versionName)='([^']+)'", packages[0]))
    return fields["name"], int(fields["versionCode"]), fields["versionName"], signer.group(1).lower()


def main(sdk):
    # Import from this checkout, never from a downloaded artifact.
    from verify_apk import verify

    env = os.environ
    tag = env["TAG"]
    retry = bool(env.get("SOURCE_RUN"))
    data = json.loads(Path("artifacts.json").read_text(encoding="utf-8"))
    identities = set()
    for apk, abi in files_for_release(Path("apks"), data, tag, env["RELEASE_SHA"], retry):
        verify(apk, abi)
        certs = subprocess.check_output([sdk / "apksigner", "verify", "--verbose", "--print-certs", apk], text=True)
        badging = subprocess.check_output([sdk / "aapt", "dump", "badging", apk], text=True)
        record = identity(certs, badging)
        package, code, version, signer = record
        print(f"{abi} package: name='{package}' versionCode='{code}' versionName='{version}'")
        print(f"Signer #1 certificate SHA-256 digest: {signer}", flush=True)
        identities.add(record)
    if len(identities) != 1:
        raise ValueError("The APKs have different package names, versions or signing certificates")
    package, code, version, signer = identities.pop()
    if env["GITHUB_REPOSITORY"] == "whyheartone/HeartGram":
        if package != APP_ID:
            raise ValueError(f"Application ID must be {APP_ID}, got {package}")
        if signer != SIGNER:
            raise ValueError(f"Signing certificate must match {SIGNER}, got {signer}")
    if env["GITHUB_REF_TYPE"] != "tag" and (retry or env["CHECK_ONLY"] != "true"):
        expected = tag.split("-", 1)[0].removeprefix("v") + "-beta" + env["BETA"]
        if version != expected:
            raise ValueError(f"{tag}: expected version {expected}, got {version}")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
