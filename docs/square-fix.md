# Building Square HW

This branch builds on Square 2.14.1 (version code 90). It includes the
YouTube Music search fix for the CN region, partial search results when a
category fails, and playback recovery that keeps the current queue item.
On Android 10 and later, when AndroidX reports that JavaScriptSandbox is
unsupported, the app runs QuickJS in a private isolated service. Gradle
resolves the Android library from Maven Central.

## Install alongside Square

Follow the [development guide](DEVELOPMENT.md) for the Android toolchain.
For an arm64 build that uses the existing native code, copy
`lib/arm64-v8a/libsquarecore.so` and `lib/arm64-v8a/libspotstretch.so` from
a matching, trusted Square 2.14.1 APK into the following layout **outside**
the checkout. Keep the native files and the signing key local.

```text
native-libs/
  arm64-v8a/
    libsquarecore.so
    libspotstretch.so
```

From the checkout root, point Gradle to the parent of `arm64-v8a`.
On Windows, use `gradlew.bat` in place of `./gradlew`.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest -Psquare.debugJniLibs=../native-libs
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

This option enables only the arm64 debug variant, labels it **Square HW**
and uses package `dev.lelonio.square.debug`. The app has its own storage
and login. Keep the same signing key for subsequent updates. A different
key cannot update an existing installation.

The local variant keeps the earlier Square Fix ID. Its application label is Square HW in all locales.
Use the [full build](DEVELOPMENT.md#building) for native development and releases.
Square HW releases use `dev.lelonio.square.hw` and developer builds use
`dev.lelonio.square.hw.dev`. These install separately from the original Square
and the local Square Fix variant. Log in separately and keep the older app
installed if it contains data you need. See [signing](DEVELOPMENT.md#signing-a-release-build).
Before distributing APKs, follow the [release source checklist](../THIRD_PARTY.md#release-checklist).

## Check the changes

- Search for a song and an artist with the device region set to CN. A
  failed category should leave matches from the other categories visible.
- On a device without AndroidX sandbox support, confirm that a signed-in
  account can start playback directly in Square HW and advance the timeline.
- Pause during a retry. The player should stay paused on the same item.
  An account error should leave the queue in place until the user acts.
- With a track playing, seek beyond the buffered audio and back, then pause,
  lock the screen and resume. The playhead should stay on the selected item.
  Closing and reopening the activity should reconnect the media controller.
- If the catalogue returns no songs, compare the public YouTube Music home
  page on the same network. A confirmed area notice is shown for empty
  results and playback refusals. An ordinary empty search keeps its usual
  message. Search again after connectivity returns. A YouTube result with
  only artists or videos must leave the song category eligible for a retry.
- Select a song from Home and immediately lock the screen. The playback
  service should keep the shelf available while it looks up the station.
  A manual queue edit, another selection or an account switch should
  prevent a pending station result from replacing the new queue.
- Switch networks at a fixed quality and reopen the stream. Neither the
  current nor the upcoming item should reuse the previous network's URL.
- Switch from a song to its music video. The video and its audio should
  follow the same upload even when a standalone song address is cached.
- Check that the song page and track menu have no web playback shortcut.
  Login and the error-only fallback are independent of these shortcuts.

### Diagnose playback timing

On devices using the isolated QuickJS service, opening the signed-in
YouTube player can prepare the previously cached script on a worker. This
does not contact a music endpoint. The regular version check still runs
when needed. On the first use there may be no script to prepare.

The encrypted account preferences can hold one temporary audio URL for a
cold restart. Reuse requires the same account and channel, device boot,
Android network handle, track and quality within 15 minutes. The server
still checks the request. Changing accounts or channels, signing out, or a
failed read invalidates the saved address. No audio is stored by this cache.

The app checks the public YouTube Music homepage only to diagnose missing
tracks or a playback refusal. That check sends no account or track details.

During playback the existing look-ahead checks the next queue item. When
that metadata request requires sign-in, an eligible audio track can also
use the current session for one player metadata request. Its address stays
in memory until selected, replaced or expired. This step makes no request
to the media URL. A long pause, a different quality, or a selection outside
the prepared queue may still require a full lookup.

If a skip arrives while the same item is being prepared, the foreground
request can wait up to 1.5 seconds for that result before falling back to
the normal lookup. This limit only covers joining the background work.
Playback still waits for the service to accept the address. Cancelling a
load during a skip keeps the existing runtime available for the next item.

On older Huawei devices the player slides as one layer. For a repeatable
UI comparison, start paused on the same screen, reset the package's frame
statistics, open and collapse the player three times and inspect
`adb -d shell dumpsys gfxinfo dev.lelonio.square.debug`. Record the build
and whether Android has already compiled it before comparing frame times.

Use filtered device logs while testing a local build.

```sh
adb -d logcat -v time SquareSession:I SquareYT:I SquareYTSignedIn:I '*:S'
```

`SquareSession` reports controller connections and retries. `SquareYT`
reports URL resolution time and whether the read starts at a nonzero offset.
`route=cache` means the current session reused a signed address.
`Next item metadata reused` identifies a hit on the upcoming item specifically.
An in-buffer seek may need no new address at all. For a fresh signed address, the script,
player request, resolution and readiness timings are in milliseconds. The
buffering-to-ready interval also includes the first media read and decoder
startup. Keep device logs private and redact identifiers before sharing.
