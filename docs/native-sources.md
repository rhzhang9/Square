# Debian sources for the bundled arm64 libraries

This inventory covers the eight Debian-derived shared libraries in
[`app/src/soloist/jniLibs/arm64-v8a`](../app/src/soloist/jniLibs/arm64-v8a).
The four other files in that directory have project sources under
[`soloist/`](../soloist/). The external Soloist executable is outside this inventory.

## Provenance

The [manifest](../scripts/native-sources.json) pins the Debian files and records
both the Debian and repository SHA-256 digests for each library. All Debian
library names below are relative to `/usr/lib/aarch64-linux-gnu/`.

| Repository file | Debian library | Debian arm64 package | SHA-256 comparison |
| --- | --- | --- | --- |
| `libsqdl.so` | `libdl.so.2` | libc6 2.41-12+deb13u5 | Identical |
| `libsqm.so` | `libm.so.6` | libc6 2.41-12+deb13u5 | Identical |
| `libsqpthread.so` | `libpthread.so.0` | libc6 2.41-12+deb13u5 | Identical |
| `libsqrt.so` | `librt.so.1` | libc6 2.41-12+deb13u5 | Identical |
| `libsqld.so` | `ld-linux-aarch64.so.1` | libc6 2.41-12+deb13u5 | Different |
| `libsqc.so` | `libc.so.6` | libc6 2.41-12+deb13u5 | Different |
| `libsqgcc.so` | `libgcc_s.so.1` | libgcc-s1 14.2.0-19 | Identical |
| `libsqatomic.so` | `libatomic.so.1.2.0` | libatomic1 14.2.0-19 | Identical |

[Square's upstream notes](../soloist/README.md#licences) identify the two
different files as modified versions of the Debian loader and libc. A
read-only comparison of the pinned files against Debian's arm64 package
found equal lengths for each pair. All 32 differing bytes fall within the
six regions described in the [upstream change record](../soloist/README.md#glibc-patches).

| File | Size of each copy (bytes) | Differing bytes | Documented regions with differences | Differing bytes outside those regions |
| --- | ---: | ---: | ---: | ---: |
| `libsqld.so` | 201,344 | 4 | 1 | 0 |
| `libsqc.so` | 1,716,616 | 28 | 5 | 0 |

This comparison establishes the extent of the binary differences. Neither
file was rebuilt from source. The archive below contains Debian's source
inputs only. Before describing a release as having
complete corresponding source, obtain and verify the complete changes and
build instructions for both modified files and provide them with the sources
for the specific Square revision being distributed.

## Download and verify

Run from the repository root with Python 3.9 or newer. The command downloads
missing files, checks their SHA-256 digests and compares all eight libraries
without installing packages or running binaries.

```sh
python3 scripts/verify-native-sources.py ../debian-inputs --fetch --compare-debs --bundle ../debian-sources.zip
```

Omit `--compare-debs` for a source-only download. Omit `--fetch` for an offline
check of an existing directory. The ZIP contains six source files and the
manifest. Use a fresh ZIP path for each run. A successful comparison means
both sets of files match the recorded digests, including the two known
differences. An unexpected digest stops the check.

The source archives were checked against the `Checksums-Sha256` sections of
the Debian source descriptions. The manifest pins the descriptions and
binary packages as downloaded via HTTPS. The script does not check OpenPGP
signatures. To authenticate the descriptions separately, use `dscverify`
from Debian's `devscripts` with an appropriate Debian developer keyring.

| Debian source package | Source description | Upstream archive | Debian packaging |
| --- | --- | --- | --- |
| glibc 2.41-12+deb13u5 | [dsc](https://deb.debian.org/debian/pool/main/g/glibc/glibc_2.41-12+deb13u5.dsc) | [orig.tar.xz](https://deb.debian.org/debian/pool/main/g/glibc/glibc_2.41.orig.tar.xz) | [debian.tar.xz](https://deb.debian.org/debian/pool/main/g/glibc/glibc_2.41-12+deb13u5.debian.tar.xz) |
| gcc-14 14.2.0-19 | [dsc](https://deb.debian.org/debian/pool/main/g/gcc-14/gcc-14_14.2.0-19.dsc) | [orig.tar.gz](https://deb.debian.org/debian/pool/main/g/gcc-14/gcc-14_14.2.0.orig.tar.gz) | [debian.tar.xz](https://deb.debian.org/debian/pool/main/g/gcc-14/gcc-14_14.2.0-19.debian.tar.xz) |

If a mirror retires a version, obtain the same filenames from Debian Snapshot
for [glibc](https://snapshot.debian.org/package/glibc/2.41-12%2Bdeb13u5/)
or [gcc-14](https://snapshot.debian.org/package/gcc-14/14.2.0-19/), place
them in the input directory and rerun the check offline. On Debian,
run the following from the directory containing the verified files.

```sh
dpkg-source -x glibc_2.41-12+deb13u5.dsc
dpkg-source -x gcc-14_14.2.0-19.dsc
```

## License texts and attribution

* GNU C Library, copyright 1991–2025 Free Software Foundation, Inc.
  The [Debian libc6 notice](../app/src/main/assets/licenses/Debian-libc6.txt)
  lists the file-specific credits and terms. The general license is
  [LGPL-2.1-or-later](../app/src/main/assets/licenses/LGPL-2.1.txt).
* GCC, copyright 1986–2024 Free Software Foundation, Inc. Both runtime
  packages refer to [gcc-14-base's copyright file](../app/src/main/assets/licenses/Debian-gcc-14-base.txt).
  It lists libgcc and libatomic under
  [GPL-3.0-or-later](../app/src/main/assets/licenses/GPL-3.0.txt) with the
  [GCC Runtime Library Exception 3.1](../app/src/main/assets/licenses/GCC-exception-3.1.txt).

The notices come from the matching `libc6` and
[`gcc-14-base`](https://deb.debian.org/debian/pool/main/g/gcc-14/gcc-14-base_14.2.0-19_arm64.deb)
arm64 packages. The license texts come from glibc's `COPYING.LIB` and GCC's
`COPYING.RUNTIME`. Trailing whitespace is normalized in the bundled texts.
