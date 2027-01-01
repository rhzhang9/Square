#!/usr/bin/env python3
"""Collect the committed tree and pinned external source inputs for a release draft."""

import argparse
import concurrent.futures
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import tempfile
import urllib.request
import zipfile


ROOT = Path(__file__).resolve().parents[1]
HASHES = json.loads(Path(__file__).with_name("release-sources.sha256.json").read_text("utf-8"))
# Include submodule sources separately. GitHub archives omit gitlinks.
PROJECTS = {
    "bungee-audio-stretch/bungee": "746833f68a574d997ec50443e7cfd2d37b026302",
    "libeigen/eigen": "c29c800126982c561e8d0b9255dc65474cd98de3",
    "TeamNewPipe/NewPipeExtractor": "43f8e6ebeef469db7c5328714bc5f33c9f06f092",
    "jellyfin/jellyfin-androidx-media": "af9ee4e26b2045e3ea6f2ebf4a18ac8ebfeae396",
    "androidx/media": "7cc1056f840ce226598d3b990d4a6f7cd17e2831",
    "FFmpeg/FFmpeg": "37c90f55d8b6c3948c79449b04755527b4ae1351",
    "dokar3/quickjs-kt": "4a302175b64cbf5c636572d885e726ab3d367e18",
    "bellard/quickjs": "25197744030a9659b5a6e6f861ae78981b5fce07",
    "eteran/c-vector": "774773d4cb1e66dd736e90e7f482d4f22af464c6",
}


def archive_url(repo, rev):
    if repo == "libeigen/eigen":
        return f"https://gitlab.com/{repo}/-/archive/{rev}/eigen-{rev}.tar.gz"
    return f"https://codeload.github.com/{repo}/tar.gz/{rev}"


def collect_project(repo, cache):
    rev = PROJECTS[repo]
    url = archive_url(repo, rev)
    name = repo.split("/")[-1]
    dest = cache / f"{name}-{rev}.tar.gz"
    with tempfile.TemporaryDirectory(dir=cache) as work:
        archive = dest
        if not dest.exists():
            archive = Path(work) / dest.name
            with urllib.request.urlopen(url, timeout=300) as src, archive.open("wb") as out:
                shutil.copyfileobj(src, out)
        digest = hashlib.sha256()
        with archive.open("rb") as data:
            for chunk in iter(lambda: data.read(1024 * 1024), b""):
                digest.update(chunk)
        if digest.hexdigest() != HASHES[dest.name]:
            raise ValueError(f"Source archive changed for {repo}. Review the revision and checksum.")
        with tarfile.open(archive, "r:gz") as tar:
            first = tar.next()
            if first is None or not first.isdir() or first.name != f"{name}-{rev}":
                raise ValueError(f"Unexpected archive root for {repo}")
        if archive != dest:
            archive.replace(dest)
    print("Source", dest.name, flush=True)
    return dest


def omit_test_data(archive, directory):
    # Media3 contains hundreds of MB of sample audio and video. Keep the code,
    # build scripts, licences and project structure. Never extract to disk.
    if not archive.name.startswith(("media-", "NewPipeExtractor-")):
        return archive
    filtered = directory / archive.name
    with tarfile.open(archive, "r|gz") as source, tarfile.open(filtered, "w:gz") as out:
        for member in source:
            relative = Path(member.name).parts[1:]
            if any(part in {"test_data", "testdata", "testassets", "androidTest", "test", "demos"}
                   for part in relative):
                continue
            if Path(member.name).suffix.lower() in {
                ".aac", ".ac3", ".flac", ".m4a", ".mkv", ".mp3", ".mp4", ".ogg", ".opus",
                ".ts", ".wav", ".webm", ".webp", ".jpg", ".jpeg", ".gif", ".png",
            }:
                continue
            if member.isfile():
                with source.extractfile(member) as data:
                    out.addfile(member, data)
            else:
                out.addfile(member)
    return filtered


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT, text=True).strip()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="external input cache outside the checkout")
    parser.add_argument("--bundle", type=Path, help="new ZIP to create from a clean checkout")
    args = parser.parse_args()
    cache = args.directory.resolve()
    if cache.is_relative_to(ROOT):
        parser.error("use an input cache outside the checkout")
    cache.mkdir(parents=True, exist_ok=True)
    if args.bundle and (args.bundle.exists() or git("status", "--porcelain", "--untracked-files=no")):
        parser.error("use a new output path and commit all tracked changes first")
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
        inputs = list(pool.map(lambda repo: collect_project(repo, cache), PROJECTS))
    if not args.bundle:
        return
    commit = git("rev-parse", "HEAD")
    with tempfile.TemporaryDirectory(dir=cache) as work:
        project = Path(work) / f"square-hw-{commit}.tar.gz"
        git("archive", "--format=tar.gz", "--prefix=square-hw/", f"--output={project}", commit)
        debian = Path(work) / "debian-sources.zip"
        subprocess.run([sys.executable, str(ROOT / "scripts/verify-native-sources.py"),
                        str(cache), "--fetch", "--compare-debs", "--bundle", str(debian)], check=True)
        records = {"commit": commit, "projects": PROJECTS, "sha256": {}}
        with zipfile.ZipFile(args.bundle, "x") as output:
            for original in [project, debian, *inputs]:
                item = omit_test_data(original, Path(work))
                digest = hashlib.sha256()
                with item.open("rb") as source, output.open(item.name, "w") as target:
                    for chunk in iter(lambda: source.read(1024 * 1024), b""):
                        digest.update(chunk)
                        target.write(chunk)
                records["sha256"][item.name] = digest.hexdigest()
            output.writestr("sources.json", json.dumps(records, indent=2) + "\n")
    print("Created", args.bundle)


if __name__ == "__main__":
    main()
