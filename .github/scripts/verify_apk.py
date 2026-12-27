"""Verify the actual ABI payload before uploading one standalone APK to Actions."""

import argparse
import re
import struct
from pathlib import Path
from zipfile import ZipFile


# ELF class and e_machine (ARM, AArch64, i386, x86-64).
ELF = {"armeabi-v7a": (1, 40), "arm64-v8a": (2, 183), "x86": (1, 3), "x86_64": (2, 62)}
REQUIRED = {"libhg_adblock.so", "libpython3.11.so", "libchaquopy_java.so", "libtwidget.so"}


def verify(apk: Path, target: str) -> None:
    expected = set(ELF) if target == "universal" else {target}
    with ZipFile(apk) as archive:
        names = set(archive.namelist())
        libs = {}
        for entry in archive.infolist():
            match = re.fullmatch(r"lib/([^/]+)/([^/]+\.so)", entry.filename)
            if not match:
                continue
            abi, lib = match.groups()
            if abi not in expected:
                raise ValueError(f"{entry.filename}: unexpected ABI for {target}")
            with archive.open(entry) as stream:
                header = stream.read(20)
            if len(header) != 20 or header[:4] != b"\x7fELF" or header[5] != 1:
                raise ValueError(f"{entry.filename}: invalid ELF header")
            if (header[4], struct.unpack_from("<H", header, 18)[0]) != ELF[abi]:
                raise ValueError(f"{entry.filename}: wrong architecture")
            libs.setdefault(abi, set()).add(lib)

        for abi in sorted(expected):
            present = libs.get(abi, set())
            missing = REQUIRED - present
            if not any(re.fullmatch(r"libtmessages(?:\.\d+)?\.so", name) for name in present):
                missing.add("libtmessages")
            for asset in (f"bootstrap-native/{abi}/java/chaquopy.so", f"stdlib-{abi}.imy", f"requirements-{abi}.imy"):
                if "assets/chaquopy/" + asset not in names:
                    missing.add(asset)
            if missing:
                raise ValueError(f"{abi}: missing {', '.join(sorted(missing))}")
            print(f"{apk.name} / {abi}: {len(present)} native libraries, Python and plugin runtime OK")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", choices=[*ELF, "universal"])
    parser.add_argument("apk", type=Path)
    args = parser.parse_args()
    verify(args.apk, args.target)
