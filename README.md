# Dial

An easy IPTV player for Android TV, Windows and the web. Sign in with your provider's Xtream Codes details.

Dial is only a player. It comes with no channels, films or subscriptions.

## What it does

- Merges duplicate channels into one entry and plays the best stream first, moving to the next if one fails
- Ready-made lists such as Local TV, Sports (CA) and Movies (CA), plus your own favourites
- Live TV with a preview, a programme guide, movies, shows, captions and a search that ignores accents
- Start over and replays, on channels where the provider keeps recordings
- Reminders, a sleep timer and larger text
- On a TV: sign in from your phone by scanning a code, and a row on the TV's home screen
- On Windows: every video format, full screen, and an icon near the clock while the window is closed
- On the web: works on laptops, phones and tablets, and can be added to the home screen like an app

The station order and ready-made lists are built around Atlantic Canada. They live in `shared/src/app/dial/tv/core`, and all three apps use that one copy.

## Which one to use

| | Plays | Reaches |
| :- | :- | :- |
| Android TV | everything your provider sends | any provider |
| Windows | everything your provider sends | any provider |
| Web | what the browser can: most channels and films, including .mkv and Dolby sound | providers that use `https` and allow web pages, or any named address through [your own relay](web/relay/README.md) |

Favourites and history stay on each device. They don't sync yet.

## Folders

- `shared` the screens, rules and data code used by Android TV and Windows
- `app` Android TV
- `desktop` Windows
- `web` the web app, `web/core` the shared rules compiled for the browser, `web/relay` the optional relay

## Build for Android TV

You need JDK 21, Gradle and the Android SDK (platform 37.1, build tools 37.0.0). There is no Gradle wrapper in the repo.

Create `local.properties` with the path to your SDK:

```
sdk.dir=/path/to/Android/Sdk
```

Then:

```
gradle :app:assembleRelease
gradle :app:testDebugUnitTest
```

The release build is signed with your own debug key, so updates have to be built on the same computer. It runs on Android 8.0 and later, on ARM devices.

The tests use a made-up provider, so no account is needed.

## Build for Windows

Windows plays video with [mpv](https://mpv.io). Download an LGPL build of `libmpv-2.dll` for x86-64 and add its folder to `local.properties`:

```
dial.mpv=C:/path/to/the/folder
```

Then:

```
gradle :desktop:createDistributable
gradle :desktop:test
```

The program and everything it needs end up in one folder, with `Dial.exe` inside. Nothing has to be installed.

## Build for the web

You need Node.js 22 or later. Compile the shared rules once, and again whenever they change:

```
gradle -Pdial.web=only :rules:compileProductionLibraryKotlinJs
```

Copy the `.mjs` files it makes, and `web/core/rules.d.mts`, to `web/rules`. Then, in `web`:

```
npm install
npm run build
```

`web/dist` is a plain folder of files that any static host can serve. `web/vercel.json` has the headers to serve it with. Your sign-in is kept in the browser and goes only to your provider.

`npm test -- <folder>` walks the app in a real browser. The folder needs two short clips: `live.ts` and `film.mp4`.

## Outside services

- Channel logos load from [tv-logo/tv-logos](https://github.com/tv-logo/tv-logos)
- Some programme pictures come from [TVmaze](https://www.tvmaze.com), and can be turned off in Settings

## Built with

Kotlin, Compose, Media3, mpv, OkHttp, Coil and ZXing. The web app uses Preact, hls.js and mpegts.js.
