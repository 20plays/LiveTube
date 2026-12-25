# LiveTube

A minimal Android YouTube player built for podcasts: add channels and playlists to a **Library**, tap any video, and keep listening with the screen off — or switch to **audio-only** to save data and battery.

```
Paste a link  →  Play  →  Close your phone →  keeps playing
```

## Features

- **Library** — save channels and playlists, pull down to refresh them, and scroll back as far as you like. Refreshing a channel keeps the older pages you already loaded.
- **Open anything** — paste a link, or use **Share → LiveTube** in the YouTube app. Channels and playlists are saved; videos, live streams and direct audio links play straight away.
- **Audio-only mode** — skips the video entirely to save data and battery. On by default.
- **Video up to 1080p** — with full screen, and a quality limit in Settings. The picture stops loading whenever you can't see it.
- **Background playback** — keeps going with the screen off, with lock-screen and headset controls. Pauses for calls and when headphones are unplugged.
- **Picks up where you left off** — remembers your place in every video and shows how much you've heard.
- **Made for podcasts** — back 10 / forward 30 seconds, playback speed, sleep timer, and optional auto-play through a channel or playlist.
- **Downloads** — save the audio (M4A) or the video (MP4) to your Downloads folder.
- **Never AI-dubbed** — when a video has multi-language AI dubbing, only the original language audio track is played.
- **Material 3** — follows your wallpaper colours (Android 12+) and dark mode.

## Requirements

- Android 8.0+ (API 26+); works best on Android 10+
- A YouTube link to start with :)

## Install

Download the latest `app-release.apk` from the [Releases page](https://github.com/20plays/LiveTube/releases), allow "Install unknown apps" for your browser/download manager, and open the APK.

On first launch, grant the notification permission so playback controls and download progress show up. Android 8 and 9 also ask for storage permission the first time you download something.

## Build from source

```bash
# JDK 17
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk   # path depends on your system
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleRelease
```

The signed release APK is produced at `app/build/outputs/apk/release/app-release.apk`.

> **Signing:** signing secrets are *not* in this repository (see `.gitignore`). To produce a release build locally you need your own keystore with a `keystore.properties` file at the repo root:
>
> ```properties
> storeFile=keystore/livetube.jks
> storePassword=<password>
> keyAlias=<alias>
> keyPassword=<password>
> ```
>
> Keep that keystore backed up — upgrading an installed app requires signing with the same key.

## Manual GitHub releases

The repository includes a **Build and Release APK** GitHub Action that you can start manually from the Actions tab. It builds the signed release APK, verifies its signature, creates a Git tag from `versionName`, publishes a GitHub Release with generated release notes, and attaches both the APK and a SHA-256 checksum.

### One-time signing setup

The release action uses a single repository secret named `ANDROID_SIGNING_BUNDLE_BASE64`. It contains both `keystore.properties` and `keystore/livetube.jks`, so there is only one value to configure.

Create the bundle on Linux:

```bash
mkdir -p /tmp/livetube-signing/keystore
cp keystore.properties /tmp/livetube-signing/
cp keystore/livetube.jks /tmp/livetube-signing/keystore/
tar -C /tmp/livetube-signing -czf - keystore.properties keystore/livetube.jks | base64 -w 0
```

Add the resulting one-line value under **Settings → Secrets and variables → Actions** as `ANDROID_SIGNING_BUNDLE_BASE64`.

The workflow also verifies the release APK against LiveTube's expected signing-certificate SHA-256 fingerprint before publishing. Never commit the keystore, signing bundle, or passwords to the repository.

### Publishing a release

1. Bump `versionName` and `versionCode` in `app/build.gradle.kts`.
2. Merge that change into `main`.
3. Open **Actions → Build and Release APK → Run workflow**.
4. Select `main`, optionally mark it as a pre-release, and run it.

For `versionName = "1.1"`, the workflow creates tag `v1.1` and uploads `LiveTube-v1.1.apk`. It refuses to overwrite an existing tag, so every release needs a new version.

## Usage

- **Add link** — paste a link and the button tells you what will happen: *Save to library* for channels and playlists, *Play* for videos. A video copied from inside a playlist offers both.
- **Library** — tap a channel or playlist to see its videos, tap a video to play it. The ⋮ menu next to a video downloads it.
- **Player** — tap the bar at the bottom to open it. Audio only, auto-play, speed and the sleep timer are the chips under the controls.
- **Settings** — the gear in the library: audio only, auto-play next, and the highest video quality to play and download.

### Good to know

- Downloads are ordinary MP4 (H.264) and M4A files. YouTube serves picture and sound separately; LiveTube fetches both and joins them on the phone without re-encoding.
- Live streams can't be downloaded.
- "YouTube is limiting this network" means YouTube wants a sign-in from your current IP address. It usually passes; switching between Wi-Fi and mobile data helps.

## When YouTube breaks something

YouTube changes its internals regularly. The fix is almost always a newer [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor/releases): raise `newpipeextractor` in `gradle/libs.versions.toml` and make a new release.

## Privacy

- No accounts, no telemetry, no ads. Everything is stored on-device (Room database).
- Requires network access to YouTube to fetch feeds and streams.

## Disclaimer

This app plays and downloads YouTube content through unofficial extraction of stream URLs and isn't endorsed by YouTube/Google. Background playback, audio-only streaming, and downloading YouTube content may not be permitted by YouTube's Terms of Service and may also be restricted by copyright — only download content you have the right to save. The extraction technique can break if YouTube changes its internals.

## License

See the `LICENSE` file, if present. This project's public code is provided as-is for personal use.