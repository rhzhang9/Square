# Developing Square HW

Everything about building Square and finding your way around its code. For
what the app does and how to install it, see the [README](../README.md).

- [Architecture](#architecture)
- [Building](#building)
- [Signing a release build](#signing-a-release-build)
- [Notes for anyone reading the code](#notes-for-anyone-reading-the-code)

## Architecture

```
┌───────────────────────────────────────────────────────────┐
│ Compose UI                                                │
├───────────────────────────────────────────────────────────┤
│ MediaController ──► MediaSession                          │  notification, lock screen, Bluetooth
├───────────────────────────────────────────────────────────┤
│ PlaybackService                                           │  foreground service, owns the player
├───────────────────────────────────────────────────────────┤
│ MusicBackend            selected once, swapped on change  │
├──────────────────────────┬────────────────────────────────┤
│ SpotifyBackend           │ YouTubeBackend                 │
│   LibrespotPlayer        │   ExoPlayer                    │
│     : SimpleBasePlayer   │     + YouTubeStreamResolver    │
├─────────────────┬────────┼──────────────────┬─────────────┤
│ Web API (HTTPS) │ JNI ──►│ NewPipeExtractor │ innertube   │
│ search, top     │ libsq… │ search, streams  │ the account │
│ tracks, devices │ libre… │ anonymous        │ library     │
└─────────────────┴────────┴──────────────────┴─────────────┘
```

Spotify plays through [librespot](https://github.com/librespot-org/librespot):
audio is streamed in-process by a native Rust core, reached over JNI. YouTube
Music plays through ExoPlayer.

`MusicBackend` is the seam: every catalogue read and the `Player` itself come
from it, so no screen has to know which service is answering. A backend that
cannot do something, as YouTube Music has no Connect device list, returns the
empty value rather than throwing, and that is what keeps one UI usable on both.

On the YouTube side the split is by what needs an account, not by preference.
Search, trending and stream URLs are public and go through NewPipeExtractor,
which is why the app works before anyone signs in and for anyone who never does.
The library is the account's own, so it goes through the vendored
[`innertube/`](../innertube/) module with the session cookie attached.

On the Spotify side the catalogue comes from the access point
(`native/src/catalog.rs`), not from `api.spotify.com`: the Web API meters
requests per application, and there is no streaming endpoint there at all. The
Web API is used only where the access point has nothing to offer: search, the
account's top tracks, the Connect device list and editing playlists. That is why
Square asks you to register an application of your own.

The player keeps no copy of the engine's state: `LibrespotPlayer` reports only
what the engine has confirmed by event. That is why the seek bar never runs
ahead of the audio.

## Building

Use JDK 21, the Android SDK and Rust with cargo-ndk. The [CI toolchain](../.github/actions/setup/action.yml) lists the same SDK components.

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi
cargo install cargo-ndk --version 4.1.2 --locked
sdkmanager --install "platforms;android-37.0" "build-tools;36.0.0" "ndk;28.2.13676358" "cmake;3.22.1"
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

The default build targets arm64. Add `-Psquare.allAbis=true` to build 32-bit ARM
and universal packages too. `cargoBuild` builds the Rust core from
[`native/`](../native/). CMake builds the time-stretch library with Bungee.
Use the [side-by-side guide](square-fix.md) to test Kotlin-only changes locally.

## Signing a release build

The Square HW release ID is `dev.lelonio.square.hw`. The public signing
certificate fingerprint (SHA-256, hexadecimal) is

```text
c6198e53f1ad78c29ba719a3939128ecebeadcb7749818d3a9fbf82bff5b982b
```

Check a downloaded APK with Android SDK Build Tools.

```sh
apksigner verify --print-certs square-hw-2.14.1-arm64-v8a.apk
```

Compare the complete **Signer #1 certificate SHA-256 digest** with the value
above. Keep the previous installation and its data if Android reports a
different certificate or application ID.

### Release workflow

The [workflow](../.github/workflows/release.yml) compiles unsigned APKs.
A fresh job without a source checkout checks their package, label, version,
ABI and alignment. Only the signing step receives key material. It signs
each APK and compares its verified certificate with the repository variable
`SQUARE_HW_CERT_SHA256`. Draft publication runs in a separate job.

The `square-hw-release` environment is restricted to `dev/square-fix` and
version tags matching `v*`. Its four secrets are `SIGNING_KEYSTORE_BASE64`
(the PKCS12 file, Base64 encoded), `SIGNING_KEY_ALIAS`, `SIGNING_STORE_PASSWORD`
and `SIGNING_KEY_PASSWORD`. Keep a separate encrypted recovery copy under the
owner's control. GitHub does not provide a way to read a stored secret back.

Select `dev/square-fix` when manually running the workflow. Manual builds
produce an artifact and its source bundle. A matching version tag on a
reviewed release commit creates a draft for [review](../THIRD_PARTY.md#release-checklist).
The original project's `master` branch is retained for syncing upstream.

### Local builds

```sh
./gradlew :app:assembleRelease -Psquare.allAbis=true
```

With no local keystore configuration this produces unsigned packages.
Keep private keys outside the checkout. If you need a separately signed
local build, Gradle accepts an ignored `keystore.properties` containing
`storeFile`, `storePassword`, `keyAlias` and `keyPassword`. For testing,
use the debug-signed developer build or the [side-by-side variant](square-fix.md).
Those builds have separate app data and do not use the release key.

## Notes for anyone reading the code

**`librespot-core` is patched.** A local copy under `native/vendor/`, wired in
with `[patch.crates-io]`. Five changes: the advertised OS is pinned to
`"linux"` so it agrees with the desktop client id, Mercury gained POST and
header fields so listening events can be posted, the session carries a language
so artwork comes back in it, a non-premium account no longer exits the process,
and audio keys are retried, remembered and their refusals reported. All five are explained in
[native/vendor/README.md](../native/vendor/README.md).

**OAuth uses the keymaster client id on a fixed port.** The redirect has to be
exactly `http://127.0.0.1:5588/login`, the only one registered for that id, and
the socket must be bound to the IPv4 loopback explicitly: on Android
`InetAddress.getLoopbackAddress()` answers `::1` and the browser then fails the
redirect with `ERR_CONNECTION_REFUSED`.

**`MediaSession.Callback` is not optional.** A session never hands a
controller's `MediaItem`s to the player directly; it asks the app to resolve
them first, and the default implementation rejects every item without a
playable URI. Ours carry only a `mediaId`, so without `onAddMediaItems` the call
vanishes silently.

**Do not rebuild the playlist in `getState()`.** It runs on every
`invalidateState`, which includes each position update: rebuilding dozens of
`MediaItemData` twice a second makes enough garbage to be heard as stuttering.
The list is cached and dropped only when the queue actually changes.

**Keep NewPipeExtractor current.** YouTube breaks extraction deliberately and
often, and a version a few months stale does not fail loudly: v0.24.6 still
searched fine while every stream answered "The page needs to be reloaded". If
YouTube playback stops working and search does not, bump that version first.

**`vergen` is pinned to 9.0.6.** `librespot-core` 0.8.0's build script does not
compile against 9.1.0, a semver-compatible bump that changed the `Add` trait.
The pin lives in `native/Cargo.lock`.

**Token refresh is serialised.** `TokenStore.validAccessToken()` takes a mutex
before refreshing. Spotify rotates refresh tokens, so without it two parallel
requests around expiry would each refresh and the loser would save a token that
is already dead. It is the bug behind the random logouts in most other clients.
