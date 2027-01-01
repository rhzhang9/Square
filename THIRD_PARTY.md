# Square HW licences and sources

On 2027-01-02 [rhzhang9](https://github.com/rhzhang9) modified
[Square 2.14.1](https://github.com/Lelonio/Square/tree/d4a624329d7c83d0f444a03d1c2f678595d9e5d8)
by Lelonio and contributors. The [modification notice](app/src/main/assets/licenses/NOTICE-Square-HW.txt)
ships in the APK. Go to **Settings → About → Licences** to read the
[bundled texts](app/src/main/assets/licenses/) offline.

## Project and vendored code

| Component | Terms and source |
| --- | --- |
| Square HW | [GPL-3.0-or-later](LICENSE), including the modifications described in the [README](README.md). |
| Spicy Lyrics | [LyricsView.kt](app/src/main/java/dev/lelonio/square/ui/player/LyricsView.kt) retains [AGPL-3.0](app/src/main/assets/licenses/AGPL-3.0.txt). Credit goes to Spikerko and port author @donutnotnut. Section 13 of each licence covers the combination and the remote network interaction provision. |
| Metrolist InnerTube | [Vendored source](innertube/) under GPL-3.0. The original project is [Metrolist](https://github.com/mostafaalagamy/Metrolist). |
| librespot and ebur128 | See the [modified librespot crates](native/vendor/), [librespot notice](app/src/main/assets/licenses/LICENSE-librespot.txt), [ebur128 notice](app/src/main/assets/licenses/LICENSE-ebur128.txt) and [Cargo.lock](native/Cargo.lock). Both use MIT. |
| Script assets | [yt-dlp/ejs](https://github.com/yt-dlp/ejs) uses the [Unlicense](app/src/main/assets/licenses/UNLICENSE.txt). The [bundled dependency headers](app/src/main/assets/licenses/EJS-dependencies.txt) cover meriyah 6.1.4 (ISC) and astring 1.9.0 (MIT). |
| PFFFT | [Local sources](app/src/main/cpp/pffft/) and the [UCAR / FFTPACK notice](app/src/main/assets/licenses/PFFFT.txt). |
| Fonts, icons, glass effects and Rive | [Versions, credits and licence texts](docs/asset-credits.md). |
| Arm64 runtime | [Debian provenance, differences and source packages](docs/native-sources.md). The four project-built helpers have [source and build instructions](soloist/README.md#building). |

## External build inputs

The [source collector](scripts/collect-release-sources.py) pins the revisions below
and checks [archive SHA-256 values](scripts/release-sources.sha256.json) before use.
Review the revision and archive content before updating a checksum, including when
a hosting service changes its archive format.

| Dependency | Source and terms |
| --- | --- |
| QuickJS Kotlin 1.1.5 | [Kotlin binding](https://github.com/dokar3/quickjs-kt/tree/4a302175b64cbf5c636572d885e726ab3d367e18) ([Apache-2.0](app/src/main/assets/licenses/LICENSE-quickjs-kt.txt)), with [QuickJS](https://github.com/bellard/quickjs/tree/25197744030a9659b5a6e6f861ae78981b5fce07) ([MIT](app/src/main/assets/licenses/LICENSE-quickjs.txt)) and [c-vector](https://github.com/eteran/c-vector/tree/774773d4cb1e66dd736e90e7f482d4f22af464c6) ([MIT](app/src/main/assets/licenses/LICENSE-c-vector.txt)). |
| NewPipeExtractor v0.26.4 | [TeamNewPipe source](https://github.com/TeamNewPipe/NewPipeExtractor/tree/43f8e6ebeef469db7c5328714bc5f33c9f06f092), GPL-3.0. |
| Bungee v2.4.24 | [Bungee source](https://github.com/bungee-audio-stretch/bungee/tree/746833f68a574d997ec50443e7cfd2d37b026302) under [MPL-2.0](app/src/main/assets/licenses/MPL-2.0.txt). See the [Eigen submodule](https://gitlab.com/libeigen/eigen/-/tree/c29c800126982c561e8d0b9255dc65474cd98de3) for its per-file notices. |
| Jellyfin Media3 FFmpeg decoder 1.9.0+1 | [GPL-3.0 wrapper and build script](https://github.com/jellyfin/jellyfin-androidx-media/tree/af9ee4e26b2045e3ea6f2ebf4a18ac8ebfeae396) with its pinned [AndroidX Media](https://github.com/androidx/media/tree/7cc1056f840ce226598d3b990d4a6f7cd17e2831) and [FFmpeg](https://github.com/FFmpeg/FFmpeg/tree/37c90f55d8b6c3948c79449b04755527b4ae1351) sources. Each submodule retains its own licensing terms. |

Review [Gradle versions](gradle/libs.versions.toml), the [app dependencies](app/build.gradle.kts),
[InnerTube dependencies](innertube/build.gradle.kts) and the Rust lockfile for the
full dependency graph. The table highlights selected source and notice obligations.

## Release checklist

1. Build the intended revision from a clean checkout using the [full toolchain](docs/DEVELOPMENT.md#building).
   Keep the optional prebuilt-native debug variant for local testing. Compare the
   resolved dependencies with the versions and notices above.
2. Run the commands below with Python 3.9 or later. Use a new output path. The first
   download includes a large AndroidX Media archive. The collector caches inputs
   outside the repository, excludes test and demo media from the Media3 and
   NewPipe source copies, and creates an archive of the exact Git commit.

   ```sh
   python3 scripts/check-notices.py app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk
   python3 scripts/collect-release-sources.py ../source-cache --bundle ../square-hw-sources.zip
   ```

3. Inspect `sources.json`, the project archive, the nine external archives and
   `debian-sources.zip`. Keep [the upstream change notes](soloist/README.md#glibc-patches)
   with the Debian originals. The [native rebuild](docs/native-sources.md#rebuild-the-two-modified-libraries)
   reproduced both shipped libraries byte for byte. Recheck after changing either
   library, its sources or its build inputs.
   Before publishing binaries, verify that recipients can rebuild the shipped
   versions using the supplied sources, changes, scripts and build instructions.
   Supply any missing materials first.
4. The [release workflow](.github/workflows/release.yml) uses the
   [protected signing environment](docs/DEVELOPMENT.md#signing-a-release-build)
   and the repository variable `SQUARE_HW_CERT_SHA256`. It checks every APK
   and attaches the source bundle to the draft or manual build artifact.
   Keep the sources available alongside every published APK at no additional
   charge. Confirm the download link works without a maintainer account.

Spotify Soloist, the Web Playback SDK and optional model downloads have
separate distribution terms. Service accounts, music and artwork remain subject
to their owners' terms. Review artwork rights before using upstream screenshots
in a listing.
