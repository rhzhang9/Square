#!/usr/bin/env python3
"""Verify the Debian inputs for Square's vendored arm64 libraries (Python 3.9+)."""

import argparse
import hashlib
import io
import json
from pathlib import Path
import shutil
import tarfile
import tempfile
import urllib.request
import zipfile


MANIFEST = Path(__file__).with_name("native-sources.json")
LIBS = MANIFEST.resolve().parents[1] / "app/src/soloist/jniLibs/arm64-v8a"
# Size of each file and number of differing bytes in the two known pairs.
DIFFERENCES = {"libsqld.so": (201344, 4), "libsqc.so": (1716616, 28)}


def check(stream, expected, name):
    digest = hashlib.sha256()
    for chunk in iter(lambda: stream.read(1024 * 1024), b""):
        digest.update(chunk)
    if digest.hexdigest() != expected:
        raise SystemExit(f"SHA-256 mismatch: {name}")


def obtain(path, record, fetch):
    if not path.exists():
        if not fetch:
            raise SystemExit(f"Missing {path}. Supply the file or pass --fetch.")
        path.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=path.parent) as directory:
            temp = Path(directory) / path.name
            with urllib.request.urlopen(record["url"], timeout=120) as src, temp.open("wb") as dst:
                shutil.copyfileobj(src, dst)
            with temp.open("rb") as stream:
                check(stream, record["sha256"], path.name)
            temp.rename(path)
    else:
        with path.open("rb") as stream:
            check(stream, record["sha256"], path.name)
    print("Verified", path.name)


def deb_data(path):
    # Read the data member of these pinned Debian ar archives without installing them.
    with path.open("rb") as archive:
        if archive.read(8) != b"!<arch>\n":
            raise SystemExit(f"Invalid ar archive: {path}")
        while header := archive.read(60):
            size = int(header[48:58])
            if header[:16].rstrip(b" /") == b"data.tar.xz":
                return io.BytesIO(archive.read(size))
            archive.seek(size + size % 2, 1)
    raise SystemExit(f"No data.tar.xz in {path}")


def compare(path, libraries):
    with tarfile.open(fileobj=deb_data(path), mode="r:xz") as data:
        for name, item in libraries.items():
            with data.extractfile(item["path"]) as stream:
                check(stream, item["debian_sha256"], item["path"])
            with (LIBS / name).open("rb") as stream:
                check(stream, item["repository_sha256"], name)
            if name in DIFFERENCES:
                size, expected = DIFFERENCES[name]
                with data.extractfile(item["path"]) as stream:
                    original = stream.read()
                bundled = (LIBS / name).read_bytes()
                if len(original) != size or len(bundled) != size:
                    raise SystemExit(f"Unexpected length: {name}")
                count = sum(a != b for a, b in zip(original, bundled))
                if count != expected:
                    raise SystemExit(f"Unexpected difference count: {name}")
                print(f"   {name} DIFFERS from Debian in {count} of {size} bytes as recorded")
            elif item["repository_sha256"] != item["debian_sha256"]:
                raise SystemExit(f"Unexpected difference: {name}")
            else:
                print("  ", name, "matches Debian")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="directory for the Debian files")
    parser.add_argument("--fetch", action="store_true", help="download missing files")
    parser.add_argument("--compare-debs", action="store_true", help="also check the arm64 binaries")
    parser.add_argument("--bundle", type=Path, help="create a new ZIP of the Debian source inputs")
    args = parser.parse_args()
    sources = []
    for name, record in json.loads(MANIFEST.read_text(encoding="utf-8")).items():
        path = args.directory / name
        if name.endswith(".deb"):
            if args.compare_debs:
                obtain(path, record, args.fetch)
                compare(path, record["libraries"])
        else:
            obtain(path, record, args.fetch)
            sources.append(path)
    if args.bundle:
        with zipfile.ZipFile(args.bundle, mode="x") as bundle:
            for path in sources + [MANIFEST]:
                bundle.write(path, path.name)
        print("Created Debian source bundle", args.bundle)


if __name__ == "__main__":
    main()
