<div align="center">

<img src="docs/icon.svg" width="96" height="96" alt="Otolune icon" />

# Otolune

**An Android music player for Spotify that reads Japanese titles in Hangul**

`夜に駆ける` becomes `夜に駆ける (요루니 카케루)` in the app, on home screen widgets and in the notification shade.

[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Android%2012%2B-lightgrey)](#requirements)

**English** · [한국어](README.ko.md)

[Features](#features) · [Build and install](#build-and-install) · [How it works](#how-it-works) · [FAQ](#faq) · [Development](#development)

<img src="docs/screenshots/home.png" width="270" alt="Home screen with shortcuts, recent songs and the floating player" /> <img src="docs/screenshots/player.png" width="270" alt="Player screen with the reading under the title" /> <img src="docs/screenshots/library.png" width="270" alt="Library in the grid view" />

</div>

> [!IMPORTANT]
> - Otolune is an **unofficial** project. It is not affiliated with or endorsed by Spotify.
> - It does not stream audio. It controls the Spotify app on your phone or another Spotify Connect device, and playback control needs **Spotify Premium**.
> - There is no prebuilt APK. You build it with your own Spotify Client ID.
> - The app's interface is in Korean.

## Features

- **Hangul readings.** Worked out on the device from the Japanese title. You can turn them off, or correct any reading yourself.
- **Your Spotify.** Playlists, liked songs, search, recent and top songs, up next, and switching the playback device.
- **Library your way.** List or grid, five sort orders, and long-press drag for a custom order.
- **Swipe to skip.** On the floating player, swipe left for the next song and right for the previous one.
- **Home screen widget.** The layout follows the size you give it, with a progress bar, shuffle and repeat. The largest one lists the next songs, and tapping one plays it.
- **Notification player.** Shows the reading next to the title, and stays, paused, after Spotify closes. Press play there and Spotify wakes up and picks up where you left off.
- **Double-tap to like.** On the player screen, double-tap the cover to like a song, or swipe it to skip.
- **Sleep timer.** Pauses the music after 5 minutes to 2 hours, or a time you set.
- **Glass and gradients.** The colours follow the current album cover.

<div align="center">

<img src="docs/screenshots/widgets.png" width="360" alt="Two sizes of the home screen widget" />

</div>

Screenshots use the mock server's sample data and placeholder covers.

## Requirements

- Android 12 or later
- The Spotify app and Spotify Premium
- A Spotify Client ID (free)
- To build: the Android SDK and JDK 17 or later

## Build and install

1. Create an app in the [Spotify developer dashboard](https://developer.spotify.com/dashboard) and turn on **Web API** and **Android**.
   - Redirect URI: `otolune://callback`
   - Android package: `app.otolune`, with the SHA-1 of your signing key (`./gradlew signingReport`)
2. Put the Client ID in `local.properties`, or leave it out and enter it in the app.

   ```properties
   spotify.clientId=YOUR_CLIENT_ID
   ```

3. Build and install. The release build is signed with your local debug key, so use your own key if you distribute it.

   ```sh
   ./gradlew :app:assembleRelease
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

4. Open the app, connect Spotify and allow **notification access**.

## How it works

- **Readings.** [Kuromoji](https://github.com/atilika/kuromoji) with the IPADIC dictionary turns the title into kana, and Otolune writes the kana in Hangul. Known exceptions are in [`overrides.tsv`](app/src/main/resources/reading/overrides.tsv).
- **Playback.** Changes on the phone come straight from Spotify's media session. The Web API fills in the rest, such as likes, the queue and other devices.
- **Login.** Authorization Code with PKCE, so there is no client secret. Tokens are stored encrypted on the device, and Otolune has no server of its own.

## FAQ

**Why does it need notification access?**
Android requires it to read and control another app's media session. Otolune uses it only for Spotify.

**A reading is wrong.**
Song titles often use unusual readings. Long-press a song, or tap the pencil on the player screen, and type the right one.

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

[MIT](LICENSE)
