# Song Home v0.3.0 release notes

Package `app.songhome.launcher`, versionName 0.3.0, versionCode 3. Android 10 (minSdk 29, targetSdk 29). Signed with the same project key as v0.1 and v0.2 (certificate SHA-256 `a29b8d3c…12d5`), so it installs over v0.2 with `adb install -r` or the file manager, keeping all data.
Build: `./gradlew clean testDebugUnitTest lintRelease assembleRelease && scripts/sign-release.sh` writes `dist/SongHome-v0.3.apk` and adds its line to `dist/SHA256SUMS.txt` (the v0.1 and v0.2 lines are kept).
Install guide: `docs/INSTALL-v0.3.md` (replaces the v0.2 guide).

## What's new
- **A video that keeps freezing turns itself off.** Song Home keeps a "video on screen" mark. If Song Home then freezes or crashes while the video is showing, the watchdog or crash handler records it, and the next start counts one video death. Two deaths disable the video: Settings shows "Video couldn't be played — choose another wallpaper" and the plain background is used. Only choosing a wallpaper resets the count.
  - Only a recorded freeze or crash counts. Car power-off, suspend, an adb reinstall or a low-memory kill normally do **not** count (rare exception: a wrong clock at boot can let an old freeze record count; this only turns the video off, never freezes the screen).
  - The decision reads the safety log. The watchdog kills Home before it records the freeze, so if the first read finds nothing, Song Home reads once more about 2 seconds later. After an abrupt shutdown the video therefore starts about 2 seconds later than usual; the plain background shows meanwhile (installing a video removes any stored picture).
  - A wallpaper change during that 2-second wait does not charge the old video's death to the new wallpaper.
- **Cut-short MP4 files are refused at pick.** The file's top-level boxes are walked before probing. A truncated file gets "This video can't be read." and the old wallpaper stays. Phone and ffmpeg files (with `free`/`uuid`/`udta` boxes, faststart or not, a final `mdat` of size 0) still pass.
- **Smoother video (uses less power).** A switch in Settings, shown only with a video wallpaper, off by default. On, the video is drawn in a SurfaceView instead of a TextureView. It applies at the next Home start and never interrupts a playing video. The SurfaceView is laid out 1×1 until the first frame, then revealed, so there is no black flash.

## Safety
- Unchanged from v0.1 and v0.2: watchdog, safe mode banner, automatic hand-back to BYD after 2 problems in 10 minutes, USB rescue file, "Use BYD home screen" button. The guard code is untouched.
- Only permission: READ_EXTERNAL_STORAGE. No vehicle (BYDAUTO) permissions. No new dependencies. Only the app's own components are changed.

## Tests
- 633 unit and Robolectric tests (landscape and portrait car-sized screens), 0 failures, 0 skipped. Android lint (release): no errors.
- End-to-end tests (landscape and portrait): `videoDeathLoopEndsDisabled` (two recorded freezes disable the video, with no third play and the Settings message) and `powerOffLoopNeverDisables` (two deaths with no recorded freeze or crash leave the video enabled).
- Emulator (Android 10, 1920×1080, software only):
  - upgrade from the v0.2 release APK keeps the video, the Frame layout and wallpaper, and the switch is off;
  - on a debug build, two freezes while the video was on screen counted two video deaths and disabled the video, with the message in Settings;
  - the v0.1 freeze regression: freeze 1 gives a kill and safe mode, freeze 2 hands back to the stock home screen, and "Use Song Home" in Settings brings it back;
  - on the release build, force-stopping the process while the video played counted no death and the video played again.
- Not checked: SurfaceView smoothness on the real hardware decoder, repeated leaving with the switch on (codec errors), the reveal at the first frame on hardware, the real power-off. See "Please check on the car" in the guide.

## Known limits
- A freeze whose record takes more than about 2.5 seconds to reach the disk may be missed. The video is then tried again (the v0.2 behaviour).
- A crash of the watchdog process itself, while a video is showing and followed by an abrupt shutdown, can count as a video death. This is rare.
- On the software emulator a 1920×1080 video is jerky. The car should be fine, but it has not been tried.
- In SurfaceView mode the app may draw into an abandoned surface each time Home is left. The app side is safe; this is a car check.
