# Dial

An IPTV player for Android TV, made to be easy with a remote. Sign in with your provider's Xtream Codes details.

Dial is only a player. It comes with no channels, films or subscriptions.

## What it does

- Merges duplicate channels into one entry and plays the best stream first, moving to the next if one fails
- Ready-made lists such as Local TV, Sports (CA) and Movies (CA), plus your own favourites
- Live TV with a preview, a programme guide, movies, shows, captions and a search that ignores accents
- Start over and replays, on channels where the provider keeps recordings
- Sign in from your phone by scanning a code on the TV
- Reminders, sleep timer, larger text, and a row on the TV's home screen

The station order and ready-made lists are built around Atlantic Canada. They live in `app/src/main/java/app/dial/tv/core`.

## Build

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

## Outside services

- Channel logos load from [tv-logo/tv-logos](https://github.com/tv-logo/tv-logos)
- Some programme pictures come from [TVmaze](https://www.tvmaze.com), and can be turned off in Settings

## Built with

Kotlin, Jetpack Compose, Media3, OkHttp, Coil and ZXing.
