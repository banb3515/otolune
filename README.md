<div align="center">

<img src="docs/icon.svg" width="96" height="96" alt="Otolune icon" />

# Otolune

**An Android music player for Spotify that shows how Japanese titles are read, in romaji or Hangul**

`夜に駆ける` becomes `夜に駆ける (Yoru ni Kakeru)` or `夜に駆ける (요루니 카케루)` in the app, on home screen widgets and in the notification shade.

[![CI](https://github.com/banb3515/otolune/actions/workflows/ci.yml/badge.svg)](https://github.com/banb3515/otolune/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/banb3515/otolune?label=release)](https://github.com/banb3515/otolune/releases)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Android%2012%2B-lightgrey)](#requirements)

**English** · [한국어](README.ko.md)

[Features](#features) · [Install](#install) · [Build](#build) · [How it works](#how-it-works) · [FAQ](#faq) · [Development](#development)

<img src="docs/screenshots/en/unfolded.png" width="820" alt="Unfolded foldable: menu and playlists, song list and player side by side" />

<img src="docs/screenshots/en/home.png" width="270" alt="Home screen with shortcuts, recent songs and the floating player" /> <img src="docs/screenshots/en/player.png" width="270" alt="Player screen with the reading under the title" /> <img src="docs/screenshots/en/library.png" width="270" alt="Library" />

</div>

> [!IMPORTANT]
> - Otolune is an **unofficial** project. It is not affiliated with or endorsed by Spotify.
> - It does not stream audio. It controls the Spotify app on your phone or another Spotify Connect device, and playback control needs **Spotify Premium**.
> - The APK does not include a Spotify Client ID. **You need to create your own**, which is free, and enter it in the app.

## Features

- **Readings in romaji or Hangul.** Worked out on the device from the Japanese title. You can turn them off, or correct any reading yourself and back your corrections up to a file. Artist and album names get readings too.
- **Search by reading.** Type `tengoku` or `텐고쿠` to find `天国` among your liked songs and your own playlists. Recent searches are kept on the phone, and you can delete them.
- **English and Korean.** Follows the phone's language, or pick one in the settings on Android 13 or later.
- **Your Spotify.** Playlists, liked songs, search, recent and top songs, up next, and switching the playback device.
- **Made for foldables too.** Unfolded, the playlists, the song list and the player sit side by side.
- **Song menu.** Long-press a song to queue it, add it to a playlist, open its album or artist, share it or copy its title with the reading. Swipe a song right to queue it.
- **Playlist editing.** Create playlists, add and remove songs, and drag them into order.
- **Library your way.** List or grid, five sort orders, and long-press drag for a custom order.
- **Swipe to skip.** On the floating player, swipe left for the next song and right for the previous one.
- **Home screen widget.** The layout follows the size you give it, with a progress bar, shuffle and repeat. The largest one lists the next songs, and tapping one plays it.
- **Notification player.** Shows the reading next to the title, and stays, paused, after Spotify closes. Press play there and Spotify wakes up and picks up where you left off. Settings has shortcuts to hide Spotify’s own player and to exclude Otolune from battery saving.
- **Plays on this phone.** Pick a song and it plays on your phone, even if Spotify is closed. If you are already listening on another device, it plays there.
- **Double-tap to like.** On the player screen, double-tap the cover to like a song, or swipe it to skip.
- **Karaoke numbers.** Shows the TJ and KY numbers for Korean karaoke rooms on the player screen and in the song menu. Off by default; turn it on in settings.
- **Where a song is saved.** The song menu shows which of your playlists already have the song, and Otolune asks before adding it twice.
- **Duplicate cleanup.** The playlist editor finds songs added more than once and keeps one copy of those you choose.
- **Select several songs.** Add, move, or remove many songs at once.
- **New release alerts.** Checks once a day and notifies you when artists you choose release an album or single.
- **Find a song by voice.** Say a title in Japanese or your own language. If the song is in your library, it starts playing.
- **Pick up where you left off.** Each playlist and album remembers the last song and position you heard.
- **Word-by-word reading.** Tap a title on the player screen to see how each word is read.
- **Desk mode.** Fold a foldable phone halfway and stand it up. The inner screen puts the cover on top and the controls below; the cover screen puts them side by side. It also appears when the phone is charging on its side.
- **Sleep timer.** Pauses the music after 5 minutes to 2 hours, a time you set, or when the current song ends, with an optional fade-out.
- **Volume of other devices.** Change the volume of a computer or speaker from the device list, if it allows it.
- **Quick access.** A Quick Settings tile to play or pause, and an app icon shortcut that plays your liked songs.
- **Update notice.** Tells you when a new release is on GitHub.
- **Glass and gradients.** The colours follow the current album cover.

<div align="center">

<img src="docs/screenshots/en/widget.png" width="420" alt="Home screen widget with the reading, progress bar and controls" />

</div>

## Requirements

- Android 12 or later
- The Spotify app and Spotify Premium
- Your own Spotify Client ID (free)
- To build: the Android SDK and JDK 17 or later

## Install

1. Download the APK from [Releases](https://github.com/banb3515/otolune/releases) and install it.
2. Create an app in the [Spotify developer dashboard](https://developer.spotify.com/dashboard) and turn on **Web API** and **Android**. Otolune shows these values on its first screen, with copy buttons.
   - Redirect URI: `otolune://callback`
   - Android package: `app.otolune`
   - SHA-1: `24:0D:80:D0:30:C2:10:8A:F7:5D:FB:CD:9E:B1:83:43:29:9A:EE:E8`
3. Paste the app's Client ID into Otolune, connect Spotify and allow **notification access**.

## Build

1. Create a Spotify app as above, but register the SHA-1 of your own signing key (`./gradlew signingReport`).
2. Put the Client ID in `local.properties` to build it into the app. Without it, the app asks for one.

   ```properties
   spotify.clientId=YOUR_CLIENT_ID
   ```

3. Build and install. This build is signed with your local debug key and is meant for your own phone.

   ```sh
   ./gradlew :app:assembleRelease
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

To share a build, use `./gradlew :app:assembleDist`. It never contains your Client ID and is signed with your own key: point `signing.properties` in `local.properties` to a file with `storeFile`, `storePassword` and `keyAlias`, and keep that file out of the repository. An APK signed with a different key cannot be installed over another one, so uninstall the old one first.

## How it works

- **Readings.** [Kuromoji](https://github.com/atilika/kuromoji) with the IPADIC dictionary turns the title into kana, and Otolune writes the kana in romaji (Hepburn) or Hangul. Known exceptions are in [`overrides.tsv`](app/src/main/resources/reading/overrides.tsv).
- **Playback.** Changes on the phone come straight from Spotify's media session. The Web API fills in the rest, such as likes, the queue and other devices.
- **Login.** Authorization Code with PKCE, so there is no client secret. Tokens are stored encrypted on the device, and Otolune has no server of its own.
- **Karaoke numbers.** If you turn them on, Otolune sends song titles to [api.manana.kr](https://api.manana.kr/karaoke), an unofficial service, and to the TJ Media website when a TJ number is missing there. Numbers it finds are kept on the phone. Otolune is not affiliated with TJ Media or Kumyoung.
- **Updates.** Once a day, Otolune asks GitHub for the latest release. Nothing about you is sent, and it never installs anything by itself.

## FAQ

**Why do I need my own Client ID?**
Spotify limits a personal developer app to a handful of registered users, so one shared Client ID would not work for everyone.

**Why does it need notification access?**
Android requires it to read and control another app's media session. Otolune uses it only for Spotify.

**A reading is wrong.**
Song titles often use unusual readings. Long-press a song, or tap ⋮ on the player screen, and choose **Edit pronunciation**.

**Can the readings appear inside the Spotify app?**
No. Android does not let one app change another app's screen, which is why Otolune is a player of its own.

## Development

Debug builds talk to a local mock server, so you can try the app without a Spotify account.

```sh
node tools/mock-spotify.mjs
adb reverse tcp:8787 tcp:8787
./gradlew :app:installDebug
```

Run the tests with `./gradlew :app:testDebugUnitTest`.

## License

[MIT](LICENSE). Licences of the libraries and the dictionary are in [THIRD_PARTY_LICENSES.txt](THIRD_PARTY_LICENSES.txt).
