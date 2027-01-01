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
