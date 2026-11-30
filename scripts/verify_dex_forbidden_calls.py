#!/usr/bin/env python3
"""Reject an Android APK whose classes make a polymorphic call to a platform class that
older API levels lack.

The 0.4.0 release crashed with `java.lang.VerifyError` on Android 11 because R8 had
merged Netty's `java.lang.invoke.VarHandle` accessors into Compose call sites. An
`invoke-polymorphic` call site resolves against the declared `(Object[])Object` when the
callee class is missing, so the whole merged class fails verification on API 26-32.
Keeping VarHandle bytecode inside `io.netty` classes keeps it lazy, and this gate proves
the keep rules held. A bare type mention (a signature or `const-class`) is not a call and
does not fail verification, so only `invoke-polymorphic` lines count.

Usage:
    python scripts/verify_dex_forbidden_calls.py path/to/app.apk
    python scripts/verify_dex_forbidden_calls.py --dexdump /path/to/dexdump app.apk

Exit codes: 0 when every class that calls the forbidden type is allowed, 1 otherwise.
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

FORBIDDEN = "Ljava/lang/invoke/VarHandle;"
ALLOWED = ("Lio/netty/",)

CLASS_LINE = re.compile(r"Class descriptor  : '(L[^;]+;)'")


def find_dexdump(explicit: str | None, root: Path) -> Path:
    if explicit:
        path = Path(explicit)
        if not path.is_file():
            raise SystemExit(f"dexdump not found: {path}")
        return path
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        props = root / "local.properties"
        if props.is_file():
            for line in props.read_text(encoding="utf-8").splitlines():
                if line.startswith("sdk.dir="):
                    sdk = line.split("=", 1)[1].replace("\\:", ":").strip()
    if not sdk:
        raise SystemExit("No Android SDK: set ANDROID_HOME or pass --dexdump")
    builds = Path(sdk) / "build-tools"
    if not builds.is_dir():
        raise SystemExit(f"No build-tools under {sdk}: pass --dexdump")
    candidates = sorted((p / "dexdump.exe" for p in builds.iterdir()), reverse=True)
    candidates += sorted((p / "dexdump" for p in builds.iterdir()), reverse=True)
    for candidate in candidates:
        if candidate.is_file():
            return candidate
    raise SystemExit(f"No dexdump under {builds}: pass --dexdump")


def scan(dexdump: Path, dex: Path, forbidden: str) -> dict[str, int]:
    owners: dict[str, int] = {}
    current = None
    proc = subprocess.Popen(
        [str(dexdump), "-d", str(dex)],
        stdout=subprocess.PIPE,
        stderr=subprocess.DEVNULL,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    assert proc.stdout is not None
    for line in proc.stdout:
        match = CLASS_LINE.search(line)
        if match:
            current = match.group(1)
        elif forbidden in line and current and "invoke-polymorphic" in line:
            owners[current] = owners.get(current, 0) + 1
    proc.wait()
    if proc.returncode != 0:
        raise SystemExit(f"dexdump failed on {dex.name} with {proc.returncode}")
    return owners


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("apk", help="release APK to check")
    parser.add_argument("--forbidden", default=FORBIDDEN, help="dex type descriptor to ban")
    parser.add_argument("--dexdump", default=None, help="path to the dexdump binary")
    parser.add_argument("--root", default=".", help="repository root, for local.properties")
    args = parser.parse_args(argv)

    apk = Path(args.apk)
    if not apk.is_file():
        raise SystemExit(f"APK not found: {apk}")
    dexdump = find_dexdump(args.dexdump, Path(args.root))

    owners: dict[str, int] = {}
    with tempfile.TemporaryDirectory(prefix="nepenthe-dex-") as tmp:
        with zipfile.ZipFile(apk) as archive:
            dexes = [n for n in archive.namelist() if n.endswith(".dex") and "/" not in n]
            for name in sorted(dexes):
                archive.extract(name, tmp)
                for owner, count in scan(dexdump, Path(tmp) / name, args.forbidden).items():
                    owners[owner] = owners.get(owner, 0) + count
    if not owners:
        print(f"ok: no class mentions {args.forbidden}")
        return 0

    bad = sorted(owner for owner in owners if not owner.startswith(ALLOWED))
    kept = sorted(owner for owner in owners if owner.startswith(ALLOWED))
    print(f"{args.forbidden}: {len(owners)} class(es), {len(kept)} allowed, {len(bad)} forbidden")
    for owner in bad:
        print(f"  FORBIDDEN {owner} ({owners[owner]} references)")
    if bad:
        print(
            "\nR8 merged a class that calls this type into code the app loads at startup.\n"
            "On API 26-32 the ART verifier rejects the class. Keep the source class out of\n"
            "merging in composeApp/proguard-rules.pro and rebuild.",
            file=sys.stderr,
        )
        return 1
    print("ok: every mention lives in an allowed class")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
