# Song Home v0.1.0 release notes

Package `app.songhome.launcher`, versionName 0.1.0, versionCode 1. Android 10 (minSdk 29, targetSdk 29). Signed with the project key (APK signature schemes v1 and v2).
Release signing: `./gradlew assembleRelease && scripts/sign-release.sh` (apksigner, v1+v2) writes `dist/SongHome-v0.1.apk` and `dist/SHA256SUMS.txt`.

## Features
- Card home screen: clock, music (needs music access), shortcut cards.
- Dock and app list.
- Edit mode: move, resize, add and remove cards; choose apps for shortcuts; edit the dock.
- Separate layouts for landscape and portrait.
- Wallpaper from USB (.jpg/.png/.webp, root or one folder down); five accent colours.
- Settings page with protection status, safety log and home-screen switch.

## Safety features
- Watchdog in a separate process: restarts a frozen UI after 5 s (up to 15 s while Song Home is starting).
- Safe mode banner after 1 problem in 10 minutes.
- Automatic hand-back to the BYD home screen after 2 problems in 10 minutes.
- USB rescue file `RESTORE_BYD_HOME.txt`.
- "Use BYD home screen" button in Settings.
- Only permission requested: READ_EXTERNAL_STORAGE. No vehicle (BYDAUTO) permissions. The app only changes its own components.

## Not in v0.1
Vehicle data, animated background, instrument cluster (dropped for safety).

## Tests
- 437 unit and Robolectric tests (Android API 29, landscape and portrait car-sized screens), 0 failures, 0 skipped.
- Android lint (release): no errors.
- Emulator scenarios run on a real Android 10 emulator (1920x1080, 240 dpi, software emulation): cold start; first freeze then safe-mode banner; second freeze then automatic hand-back to BYD; recovery (clear log, Use Song Home); Use BYD home screen and back; wallpaper (normal and 12000x1500 panorama, both orientations); first run with storage prompt; release build first run and DEBUG_FREEZE ignored in release; manifest permission check. Not testable on the emulator: real USB mount, music access, reverse camera.
