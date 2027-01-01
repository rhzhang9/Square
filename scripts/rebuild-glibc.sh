#!/usr/bin/env bash
# Run on native arm64 Linux. The build container sees Debian sources only.
set -euo pipefail
cd "$(dirname "$0")/.."
root=$(realpath -m "${1:?pass an empty work directory}")
test "$(uname -m)" = aarch64
mkdir -p "$root/inputs"
mkdir "$root/output"
python3 - "$root/inputs" <<'PY'
from pathlib import Path
import json, runpy, sys
verify = runpy.run_path("scripts/verify-native-sources.py")
for filename, record in json.loads(verify["MANIFEST"].read_text()).items():
    if filename.startswith("glibc_"):
        verify["obtain"](Path(sys.argv[1]) / filename, record, True)
PY
cp scripts/glibc-build-deps.txt "$root/inputs/deps.txt"
image=debian:trixie-slim@sha256:faa19aad47c2bab02ff384beff2e98af8a452d6a089015a639b502e123d48979
docker pull "$image"
docker image inspect --format '{{index .RepoDigests 0}}' "$image" > "$root/output/image.txt"
docker run --rm -i -v "$root/inputs:/inputs:ro" -v "$root/output:/output" "$image" bash -seu <<'SH'
export DEBIAN_FRONTEND=noninteractive LANG=C.UTF-8 LC_COLLATE=C.UTF-8 LC_CTYPE=C.UTF-8 TZ=UTC
test "$(dpkg --print-architecture)" = arm64
apt-get -qq update
apt-get -y --no-install-recommends install ca-certificates >/dev/null
for suite in trixie trixie-proposed-updates; do
  echo "deb [check-valid-until=no] https://snapshot.debian.org/archive/debian/20261114T000000Z/ $suite main"
done > /tmp/snapshot.list
opts=(-o Dir::Etc::sourcelist=/tmp/snapshot.list -o Dir::Etc::sourceparts=- -o Acquire::Retries=3)
apt-get "${opts[@]}" update --error-on=any
mapfile -t packages < /inputs/deps.txt
apt-get "${opts[@]}" -y --allow-downgrades --no-install-recommends install "${packages[@]}" > /tmp/deps.log || { tail -n 60 /tmp/deps.log; exit 1; }
dpkg-query -W > /output/packages.txt
while IFS='=' read -r name version; do
  test "$(dpkg-query -W -f='${Version}' "$name")" = "$version" || { echo "Unexpected $name version"; exit 1; }
done < /inputs/deps.txt
mkdir -p /build/reproducible-path
cd /build/reproducible-path
dpkg-source -x /inputs/glibc_2.41-12+deb13u5.dsc glibc-2.41 > /tmp/extract.log
cd glibc-2.41
export SOURCE_DATE_EPOCH=1791654999 DEB_BUILD_OPTIONS=parallel=8
dpkg-checkbuilddeps -B
debian/rules binaryinst_libc6 > /tmp/build.log 2>&1 || { tail -n 80 /tmp/build.log; exit 1; }
for lib in libc.so.6 ld-linux-aarch64.so.1; do
  file="debian/libc6/usr/lib/aarch64-linux-gnu/$lib"
  cp "$file" /output/
  readelf -n -S "$file" > "/output/$lib.txt"
  sha256sum "$file"
done
SH
