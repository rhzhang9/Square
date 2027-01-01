# Square HW

An independent Android fork of [Square by Lelonio and contributors](https://github.com/Lelonio/Square).
Square HW focuses on YouTube Music search and native playback on devices where the system WebView lacks AndroidX JavaScript sandbox support.

> **Modified by [rhzhang9](https://github.com/rhzhang9) on 2027-01-02.**
> Based on [Square 2.14.1 at d4a6243](https://github.com/Lelonio/Square/tree/d4a624329d7c83d0f444a03d1c2f678595d9e5d8).
> Distributed under [GPL-3.0-or-later](LICENSE). The [lyrics view](app/src/main/java/dev/lelonio/square/ui/player/LyricsView.kt)
> retains [AGPL-3.0](app/src/main/assets/licenses/AGPL-3.0.txt). See [third-party notices and source records](THIRD_PARTY.md).

[Build Square HW](docs/square-fix.md) · [Fork releases](https://github.com/rhzhang9/Square/releases) · [Licence](#licence)

## Changes in this fork

| Area | Behaviour |
| --- | --- |
| Search | YouTube Music can infer the region when it rejects the CN parameter. Successful categories stay visible if another request fails. |
| Playback | On Android 10 or later, if AndroidX reports no JavaScript sandbox support, a private isolated process runs QuickJS. Audio stays in the native player. |
| Queue | An account error leaves the current song selected. Other playback errors have a limited retry budget. Pausing cancels pending retries. |
| Installation | The optional arm64 build keeps the existing Square Fix package and data when signed with the same key. |
| Attribution | Settings → About lists the fork, original authors, source code and offline licence texts. |

## Download and build

Use the [Square HW releases page](https://github.com/rhzhang9/Square/releases) for published builds.
If no APK is listed, follow the [build guide](docs/square-fix.md).
Official builds of this fork use `dev.lelonio.square.hw`. They install separately from
upstream Square and the earlier Square Fix debug variant. Check the
[Square HW certificate fingerprint](docs/DEVELOPMENT.md#signing-a-release-build)
before installing a release.

Development happens on [`dev/square-fix`](https://github.com/rhzhang9/Square/tree/dev/square-fix).
The fork keeps `master` for upstream sync. Target pull requests for Square HW at `rhzhang9/Square:dev/square-fix`.

## First launch

Choose a music source in the app. Spotify playback requires Premium.
YouTube Music availability depends on your account, network and the service.
The isolated engine may take a few seconds to initialise on the first play.

## Disclaimer

Square HW is maintained independently from Lelonio, Huawei, Spotify and Google.
It inherits Square's unofficial integrations. The services have their own terms and may change or restrict access.
Review the [upstream disclaimer](https://github.com/Lelonio/Square#disclaimer) before use.
The code licences grant no rights to music, album art, service accounts or trademarks.

## Features

### Two sources, one app

- **Spotify or YouTube Music**, chosen at first launch and switchable in the
  settings. Home, search, the library and the player work the same on both.
- **Spotify**: your own account, with its playlists, library and Connect
  devices. Needs Premium.
- **YouTube Music**: search and browse without signing in. Some tracks require
  an eligible signed-in account. Sign in to see your library and playlists.

### Two Spotify players

- **librespot**, the open player, on every phone.
- **Soloist**, Spotify's own official player (experimental, 64-bit phones):
  lossless FLAC, mixed playlists with automix transitions, Spotify's DJ with
  its voice, Jams with friends, smart shuffle and volume normalisation. Pick it
  in Settings → Playback → Audio → Player; a short guide sets it up.
- Downloaded songs and local files always play on librespot, and Square passes
  from one player to the other with a crossfade. If Soloist stops working,
  Square goes back to librespot by itself.

### Player

- The cover or the song's looping canvas video behind the controls.
- Music videos: switch from the song to its video in place, without losing the
  queue or the position, and keep watching in picture-in-picture.
- Radio from any song, and autoplay of similar songs when the queue ends.
- Crossfade between songs, with an option to skip trailing silence.
- A quality badge (FLAC, OGG, AAC...) with a menu to pick the quality. It shows
  when a song plays from its download, with the file's real format and bitrate.
- Sleep timer: after 5 to 60 minutes or at the end of the song, fading out
  before it stops.

### Audio effects

- Speed and pitch, each on its own, plus reverb.
- Presets, so "slowed + reverb" is one tap on any song.
- Karaoke: turn the voice down.
- Streaming quality that follows the connection, or a fixed one.
- Volume normalisation, from quiet to louder.

### Lyrics

- Synced lyrics, word by word where they exist and line by line otherwise.
- Translation into your language, under the original lines, and pronunciation
  in Latin letters for songs in other scripts (pinyin, romanised Korean, kana).
- Lyrics for your own music: a `.lrc` file beside the song (word by word with
  enhanced LRC) or lyrics stored in its tags.
- A lyrics delay, kept for each audio output, for Bluetooth headphones.

### Library and discovery

- Playlists, albums, artists and liked songs. Create, rename and delete
  playlists, add and remove songs, pin favourites, follow artists.
- A home page of shelves made for you, a **New** tab with releases and charts,
  and a **Radio** tab of stations, moods and genres.
- Search, with your recent searches kept (swipe one away to remove it).
- The music already on your phone, in a Local files shelf.
- Release dates on albums and in a song's menu.

### Offline

- Download playlists, albums and songs, from either source. A song kept by two
  playlists is downloaded once.
- Downloads over Wi-Fi only, and automatic downloads of your liked songs.
- Songs you listened to recently play offline too, from the cache (Spotify).
- Offline mode: play only what is on the phone.

### Spotify extras

- A **Connect** device, named after your phone with "(Square)": send playback
  to Square from any other device, and control your other devices (queue,
  skips, volume keys) from it. Moving playback between two phones running
  Square takes the song, the queue and the position along.
- No developer key needed: search, the library, likes, follows, the home feed
  and playlist editing go through Spotify's own services, as its apps use them.
- What your friends are listening to.
- Similar playlists at the end of each playlist.
- Song credits: performers, writers and producers.
- What you play is saved to your listening history, as it would be anywhere
  else you listen.
- Spotify links can open straight in Square.

### Android Auto

- Browse playlists and recently played, search by voice, like a song or start a
  radio from the car.

### Look and language

- Every control, the tab bar, the player, the sheets and the menus are made of
  one refracting glass, with the iOS 27 material on Android 13 and later. Blur,
  refraction, tint and frost are adjustable, with a lighter mode for slower
  phones.
- Pure black pages for OLED screens.
- Thirteen languages: English, Italian, Spanish, French, German, Portuguese,
  Russian, Turkish, Hindi, Korean, Japanese, Vietnamese and Simplified Chinese,
  chosen independently of the phone's own.

## Credits

| Project | Licence | How it is used |
| --- | --- | --- |
| [librespot](https://github.com/librespot-org/librespot) | MIT | The Spotify engine. `librespot-core`, `librespot-playback` and `librespot-connect` are vendored with local patches. |
| [Spotify Web Playback SDK](https://developer.spotify.com/documentation/web-playback-sdk) | Spotify Developer Terms | Playback for accounts Spotify refuses audio keys, through the listener's own developer app. |
| [Metrolist](https://github.com/mostafaalagamy/Metrolist) | GPL-3.0 | Its InnerTube client, vendored as [`innertube/`](innertube/), because it is published nowhere else. Powers the signed-in YouTube Music library. |
| [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) | GPL-3.0 | Anonymous YouTube Music search and stream URLs. |
| [lossless.wtf](https://lossless.wtf) | n/a | Synced lyrics timed to the word, asked first on both sources. |
| [LrcLib](https://lrclib.net) | n/a | Synced lyrics for the YouTube Music source, over its open API. |
| [Spicy Lyrics](https://github.com/Spikerko/spicy-lyrics) | AGPL-3.0 | The lyrics animation, ported to Compose by [@donutnotnut](https://github.com/donutnotnut) in [#50](https://github.com/Lelonio/Square/discussions/50). |
| [Bungee](https://github.com/bungee-audio-stretch/bungee) | MPL-2.0 | Time stretching, fetched at build time. |
| [liquid_glass_widgets](https://github.com/sdegenaar/liquid_glass_widgets) | MIT | The iOS 27 glass material, its shaders translated from Flutter, built on Tim Lehmann's liquid_glass_renderer. |
| [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) | Apache-2.0 | The glass material; the catalog components are copied with their notice. |
| [Phosphor Icons](https://phosphoricons.com) | MIT | Every icon in the app. |
| [Rive Android](https://github.com/rive-app/rive-android) | MIT | Plays the animated backgrounds of the Wrapped stories, fetched from Spotify. |
| [Roboto Flex](https://github.com/googlefonts/roboto-flex) | OFL-1.1 | The type of the Wrapped stories, set on the weights and widths the stories ask for. |
| [ebur128](https://github.com/sdroege/ebur128) | MIT | Loudness of local files, so they play at the level of the streamed tracks. |
| librespot-java | Apache-2.0 | The listening-event format, re-implemented from its `EventService` rather than copied. |
| [go-librespot](https://github.com/devgianlu/go-librespot) and [go-librespot-termux](https://github.com/SEKY443/go-librespot-termux) | GPL-3.0 | The remote sleep timer's command and state fields, the check on truncated audio keys, and how Spotify's DJ is resolved and voiced (the session service, `client-tts`, the narration metadata), re-implemented from their findings rather than copied. |
| [QuickJS Kotlin](https://github.com/dokar3/quickjs-kt/tree/v1.1.5) | Apache-2.0 | Isolated script fallback with QuickJS and c-vector (MIT). |
| [Jellyfin Media3 FFmpeg decoder](https://github.com/jellyfin/jellyfin-androidx-media/tree/af9ee4e26b2045e3ea6f2ebf4a18ac8ebfeae396) | GPL-3.0 | Native decoder and its Android bridge. |

For the original project and its community, see [Lelonio/Square](https://github.com/Lelonio/Square).
You can [support the original developer](https://ko-fi.com/lelonio).

## Building from source

- [Full toolchain and signing](docs/DEVELOPMENT.md#building)
- [Optional side-by-side build and smoke checks](docs/square-fix.md)
- [Release sources, licence texts and third-party attributions](THIRD_PARTY.md)

## Licence

Square HW carries forward [GPL-3.0-or-later](LICENSE) with the original copyright and warranty notices.
[`LyricsView.kt`](app/src/main/java/dev/lelonio/square/ui/player/LyricsView.kt) was ported by
[@donutnotnut](https://github.com/donutnotnut) from Spicy Lyrics and remains under
[AGPL-3.0](app/src/main/assets/licenses/AGPL-3.0.txt). Section 13 of both licences allows the combination.
The respective third-party licences continue to apply to their components.
