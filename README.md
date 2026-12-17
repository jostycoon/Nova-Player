# NOVA Player (Android)

Native Kotlin Android video player designed for local/offline playback.

## Features in source 1.0.0
- Local video library via MediaStore and Android document picker
- Search, favorites, and watch history stored locally
- Media3 playback controls and seeking
- Double-tap ±10 seconds
- Playback speed 0.5x–2x
- Fit, Zoom, and Fill resize modes
- Internal audio/subtitle track selection when present
- Load local SRT, VTT, or TTML subtitle files
- Picture-in-Picture on supported Android versions
- Minimum Android 7.0 (API 24)

## Offline and privacy
The app manifest does not request `android.permission.INTERNET`. It does not implement streaming, online subtitle search, login, analytics, or online downloads. Media is accessed locally using MediaStore and Android's Storage Access Framework. Favorites and history are stored in local SharedPreferences.

## Build requirements
- JDK 17
- Android SDK Platform 35
- Android Gradle Plugin 8.7.3
- Kotlin 2.0.21
- Gradle 8.9

Run `gradle --no-daemon :app:assembleDebug`. The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

GitHub Actions workflow: `.github/workflows/build-apk.yml`. It runs on pushes to main/master, pull requests, and manual dispatch. On success it uploads artifact `nova-player-debug-apk`.

## Limitations
Supported formats depend on device codecs. PiP and external subtitle support depend on Android/device support and Media3 parser compatibility. This source has not yet been verified by a successful GitHub Actions build or physical-device test. A successful workflow run is required before calling the APK build verified.

## Project structure
See `app/src/main` for Kotlin source, Android manifest, and resources. Do not commit `.env`, `local.properties`, signing keystores, tokens, passwords, or credentials. A `.gitignore` is included.
