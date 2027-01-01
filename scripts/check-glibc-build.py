#!/usr/bin/env python3
"""Check a native build against Debian, then verify Square's recorded post-link changes."""

import argparse
import hashlib
import json
from pathlib import Path

HERE = Path(__file__).resolve().parent
LIBS = HERE.parent / "app/src/soloist/jniLibs/arm64-v8a"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def check(directory):
    packages = json.loads((HERE / "native-sources.json").read_text("utf-8"))
    libraries = packages["libc6_2.41-12+deb13u5_arm64.deb"]["libraries"]
    changes = json.loads((HERE / "glibc-changes.json").read_text("utf-8"))
    report = {}
    for name in ("libsqld.so", "libsqc.so"):
        record = libraries[name]
        source = directory / Path(record["path"]).name
        original = source.read_bytes()
        if sha(original) != record["debian_sha256"]:
            raise SystemExit(f"{source.name} does not match Debian: {sha(original)}")
        # Use only the pristine build and the fixed, reviewed delta as inputs.
        # The APK's binary is read separately at the end for comparison.
        result = bytearray(original)
        end = 0
        for change in changes[name]:
            offset = change["offset"]
            before = bytes.fromhex(change["original"])
            after = bytes.fromhex(change["packaged"])
            if offset < end or len(before) != len(after) or not before:
                raise SystemExit(f"Invalid recorded range in {name}")
            end = offset + len(before)
            if original[offset:end] != before:
                raise SystemExit(f"Unexpected input for {name}")
            result[offset:end] = after
        if sha(result) != record["repository_sha256"] or result != (LIBS / name).read_bytes():
            raise SystemExit(f"{name} does not match the repository")
        report[name] = dict(input=source.name, debian_sha256=sha(original), square_sha256=sha(result),
                            size=len(result), ranges=len(changes[name]), identical=True)
        print(f"{source.name} matches Debian. {name} matches all {len(result)} bytes after recorded changes.")
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    args = parser.parse_args()
    report = check(args.directory)
    (args.directory / "comparison.json").write_text(json.dumps(report, indent=2) + "\n", "utf-8")
