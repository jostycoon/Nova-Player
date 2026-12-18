# NOVA Player 1.1.0 — Review checklist

Branch: `review/ios-style-player-update`

## Added
- Dedicated Albums tab that groups videos by their actual device folder.
- Separate album cards with folder name, relative location, video count, and a video thumbnail cover.
- Open an album to browse and play only its videos; long-press an album for details or play-all.
- Folder identity uses the full RELATIVE_PATH plus BUCKET_ID on Android 10+, and BUCKET_ID fallback on Android 7–9, so same-named or nested folders remain separate.
- iOS-inspired rounded bottom action sheets for menus and confirmations.
- Video thumbnails in the device library.
- Sorting by newest, oldest, name A–Z, and longest duration.
- Resume prompt using locally saved playback positions.
- Playback position persistence during playback.
- Repeat modes: off, one video, and all videos. Explicit repeat-one/repeat-all selections retain their intentional automatic repeat/advance behavior; repeat-off pauses at each video end.
- Shuffle playback queue.
- Sleep timer that pauses playback when the countdown ends.
- Device-supported equalizer presets.
- Queue sheet to jump to another video.
- Blank-surface tap toggles the Media3 playback controls; the app toolbar and bottom action bar hide and reappear with them.
- With repeat mode off, playback pauses at the end of the current video and waits there; selecting an item from the playlist starts the chosen video.
- Long-press video details and quick actions.
- Helpful empty states for a new library, no results, favorites, and history.

## Updated
- Home screen header, search field, filters, and video cards.
- Player toolbar: replaced crowded controls with a single More menu.
- Player chrome now follows Media3 controller visibility, including the auto-hide timeout and tap-to-toggle behavior.
- Speed, resize, audio, and subtitle choices now use the rounded action sheet.
- Player starts using the Android system/user rotation setting and preserves the orientation active when playback opens.
- A dedicated bottom-bar rotate button toggles portrait ↔ landscape; the More menu can restore system Auto-rotate behavior.
- Video sizing is easier to reach and offers Fit (preserve ratio), Crop/Zoom (fill with edges cropped), and Stretch (fills without cropping).
- PlayerView recalculates layout after orientation changes so the selected video sizing mode adapts to the new screen dimensions.
- Picture-in-Picture hides the app's extra bars to keep the video area clear.
- Workflow preflight checks include the new source files.
- App version candidate: 1.1.0 / versionCode 2.

## Preserved
- Offline-first local video playback.
- MediaStore library and Android document picker.
- Favorites and history.
- Double-tap seek ±10 seconds.
- Speed options from 0.5× to 2.0×.
- Fit, Zoom, Fill.
- Internal audio/subtitle track selection and local subtitle files.
- Picture-in-Picture on supported Android versions.
- No `android.permission.INTERNET` in the app manifest.

## Files changed
- `app/src/main/java/com/novaplayer/offline/NovaActionSheet.kt` (new)
- `app/src/main/java/com/novaplayer/offline/MainActivity.kt`
- `app/src/main/java/com/novaplayer/offline/PlayerActivity.kt`
- `app/src/main/java/com/novaplayer/offline/HistoryStore.kt`
- `app/src/main/AndroidManifest.xml`
- `app/build.gradle.kts`
- `.github/workflows/build-apk.yml`
- `README.md`
- `BUILD_STATUS.txt`
- `PROJECT_STATUS.txt`

## Review and build process
1. Inspect this branch and the source files.
2. Send approval to build version 1.1.0.
3. Fast-forward/merge this branch to `main`. The `push` event for `main` starts the GitHub Actions workflow.
4. Inspect all workflow steps and compilation logs.
5. Verify that `app/build/outputs/apk/debug/app-debug.apk` exists and is non-empty.
6. Verify the `nova-player-debug-apk` artifact upload.
7. Deliver the APK only after the workflow succeeds.

## Verification boundary
The previous 1.1.0 source revision `b8c5fe7` passed GitHub Actions run #17, including APK verification and artifact upload. The newer player-controls/end-of-video revision in this branch is source-updated but has not been built or tested on a physical device. Keep it in review until inspected and explicitly approved for a new build.
