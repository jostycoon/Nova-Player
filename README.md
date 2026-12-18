# NOVA Player 1.1.0 — review candidate

NOVA Player is a native Android video player focused on local playback and a simple, beginner-friendly interface.

## New in 1.1.0

- iOS-inspired rounded bottom action sheets for player menus and confirmations.
- Video thumbnails in the local library.
- Dedicated Albums tab groups videos by their actual device folder, with folder cover thumbnails and item counts.
- Open an album to see or play only the videos in that folder; long-press for album details or play-all.
- Albums are keyed by the full MediaStore relative folder path plus bucket ID on Android 10+, with bucket ID fallback on Android 7–9; same-named folders in different paths remain separate.
- Sort library by newest, oldest, name A–Z, or longest duration.
- Clear empty-state guidance and searchable video list.
- Long-press a video for file details and quick actions.
- Resume a video from its last saved position.
- Remember playback progress locally while watching.
- Repeat off / one / all, shuffle queue, and sleep timer.
- Device-supported audio equalizer presets.
- Simplified player toolbar with a single More menu.
- At playback start the player follows Android's user/system orientation policy.
- A dedicated rotate button switches portrait ↔ landscape; More menu restores system rotation behavior.
- Video sizing is user-selectable: Fit (preserve aspect ratio), Crop/Zoom (fill display while cropping edges), and Stretch (may distort aspect ratio).
- The video view requests a fresh layout when the screen orientation changes.

## Existing playback features retained

- Local MediaStore library and Android document picker.
- Favorites and watch history.
- Media3 playback controls and seeking.
- Double-tap left/right to seek 10 seconds.
- Playback speed from 0.5× to 2.0×.
- Fit, Zoom, and Fill screen modes.
- Internal audio and subtitle track selection.
- External local subtitle picker (SRT, VTT, TTML).
- Picture-in-Picture on supported devices.

## Offline and privacy

The app manifest does not request `android.permission.INTERNET`. The app does not implement streaming, online subtitle search, login, analytics, online downloads, or cloud sync. Video access uses MediaStore and Android's Storage Access Framework. Favorites, history, and resume positions are stored locally.

The GitHub Actions build itself requires an internet connection on GitHub's runner to download Android/Gradle build dependencies. Once installed, playback and library features are designed to work offline.

## Build requirements

- JDK 17
- Android SDK Platform 35
- Android Gradle Plugin 8.7.3
- Kotlin 2.0.21
- Gradle 8.9

Build command:

```bash
gradle --no-daemon :app:assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

## Review and build approval

This version is prepared on branch `review/ios-style-player-update` for source inspection. No build has been started for this branch. After the owner approves the changes, the branch can be merged/fast-forwarded to `main`. A push to `main` starts the GitHub Actions APK workflow. The APK is considered built only after the workflow passes and its artifact is verified.

## Compatibility notes and limitations

- Minimum Android: 7.0 / API 24.
- Video codec support depends on the Android device.
- Equalizer presets depend on the device's audio-effects implementation.
- Picture-in-Picture requires Android 8.0 or newer and device support.
- Subtitle compatibility depends on subtitle format and Media3 parser support.
- The candidate source has not yet been compiled or device-tested. The previous 1.0.0 baseline build passed, but that does not validate this 1.1.0 candidate.

## Project structure

See `app/src/main` for Kotlin source, Android manifest, and resources. Do not commit `.env`, `local.properties`, signing keystores, tokens, passwords, or credentials. A `.gitignore` is included.
