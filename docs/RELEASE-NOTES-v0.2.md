# Song Home v0.2.0 release notes

Package `app.songhome.launcher`, versionName 0.2.0, versionCode 2. Android 10 (minSdk 29, targetSdk 29). Signed with the same project key as v0.1 (certificate SHA-256 `a29b8d3c…12d5`), so it installs over v0.1 with `adb install -r` or the file manager, keeping all data.
Build: `./gradlew clean testDebugUnitTest lintRelease assembleRelease && scripts/sign-release.sh` writes `dist/SongHome-v0.2.apk` and the checksums in `dist/SHA256SUMS.txt`.
Install guide: `docs/INSTALL-v0.2.md` (replaces the v0.1 guide).

## What's new
- **Video wallpaper.** Choose an `.mp4` in Settings. It plays muted, looping and cropped to fill the screen, only while the home screen is showing, and starts again from the beginning each time.
  - Limits, checked when you choose it: at most 1920×1080 (either way up), at most 30 fps, at most 200 MB, at least 1 second, and the head unit must be able to play it. A video that does not fit is refused with a plain message and the old wallpaper stays.
  - It waits for the start-up safety check and never plays in safe mode.
  - If it fails (or does not show its first picture within about 10 seconds: about 5 s to load plus about 5 s for the first picture) the plain background is shown. After two failures in a row it stops trying and Settings says "Video couldn't be played — choose another wallpaper". Choosing another wallpaper clears this.
- **Card transparency.** A slider in Settings, 0% to 90%, default 25%. Upgraders: your cards become 25% see-through; set it to 0% for the exact v0.1 look. Applies to the card backgrounds and the dock bar; text and icons stay solid.
- **Layouts.** Edit mode has a Layouts button: **Classic** (the original) and **Frame** (landscape: clock and shortcuts left, music and shortcuts right, open middle for the video; portrait: a one-row clock across the top, a one-row shortcuts strip, the music card at the bottom, and only one shortcuts card). It asks "Replace this screen's layout?" first, changes only the screen you are on, keeps your dock, and the cards stay fully editable.

## Safety
- Unchanged from v0.1: watchdog, safe mode banner, automatic hand-back to BYD after 2 problems in 10 minutes, USB rescue file, "Use BYD home screen" button.
- Only permission: READ_EXTERNAL_STORAGE. No vehicle (BYDAUTO) permissions. No new dependencies. Only the app's own components are changed.
- Checked again on the emulator with the v0.2 debug build: one freeze is killed after about 5 seconds and Song Home returns in safe mode with no video; a second freeze hands back to the stock home screen; recovery through Settings brings Song Home and the video back.

## Tests
- 552 unit and Robolectric tests (landscape and portrait car-sized screens), 0 failures, 0 skipped. Android lint (release): no errors.
- Emulator (Android 10, 1920×1080, software only): picking and playing a video in both orientations, the app not holding a player while another app is open, Frame at 25%, a truncated file refused at pick, two player failures giving the Settings message, the freeze and hand-back checks, and the update from the v0.1 release APK with the layout kept.
- Not checked: smoothness on the real hardware decoder, behaviour of a video with sound next to the radio, cold-boot first-frame timing, the real USB rescue stick. See "Please check on the car" in the guide.

## Known limits
- On the software emulator a 1920×1080 video is jerky (the emulator has no hardware decoder). The car should be fine, but it has not been tried.
- A truncated video whose index is at the front of the file can pass the check at pick time and then fail part-way through playing. It falls back to the plain background and is tried again later.
- A video with a sound track is still muted, but a silent video is recommended.
