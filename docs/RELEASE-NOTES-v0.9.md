# Song Home v0.9 release notes

Package `app.songhome.launcher`, versionName 0.9.0, versionCode 11. Android 10 (minSdk 29, targetSdk 29). Signed with the same project key as v0.1 to v0.8.1 (certificate SHA-256 `a29b8d3c…12d5`), so it installs over v0.8.1 with `pm install -r` (or `adb install -r`), keeping all data.
Build: `./gradlew clean testDebugUnitTest lintRelease assembleRelease && scripts/sign-release.sh` writes `dist/SongHome-v0.9.apk` and adds its line to `dist/SHA256SUMS.txt` (older lines kept).
Checksum: `6b69c8254a178be07bca9dcb15fa7cd03cba251ddafbd46896c69a5e310ad431  SongHome-v0.9.apk`

Install on the car the usual way: copy the file to a USB stick, in Remote ADB Shell run `cp /storage/*/SongHome-v0.9.apk /data/local/tmp/` then `pm install -r /data/local/tmp/SongHome-v0.9.apk`.

## What's new: BYD's Home button opens Song Home
1. **Settings → Home button opens Song Home** (off by default). A small accessibility service notices when BYD's home screen comes to the front and, when everything is safe, brings Song Home's Home forward once.
2. It needs a one-time ADB step (shown in Settings with Copy buttons, and in `INSTALL-v0.9.md`): check `settings get secure enabled_accessibility_services`, then switch the service on (keeping anything already listed).
3. The status line under the switch says what is happening: Off (switch off), Ready, needs access, Paused for 10 minutes, Song Home not home, safe mode, BYD home screen not found. English and Arabic.

## Safety properties
- Acts only on a move into BYD's launcher HOME screen, confirmed after a 0.4 s settle with no newer window. Never acts on any other app, and never starts anything except Song Home's own Home.
- Needs all of: switch on, Song Home's Home enabled, Song Home is Android's default home, safety verdict normal. So it stays out of the way after "Use BYD home screen", after a hand-back, and in safe mode.
- One redirect per 5 s; if BYD's home comes back within 3 s, or a 3rd redirect would happen within a minute, it pauses for 10 minutes. It never writes the safety log.
- Opening BYD's home screen on purpose (from Song Home, or "Use BYD home screen") is respected until you leave it; rotation does not trigger it.
- Minimal service: window-state events only, no screen content, no key events, no gestures. Song Home never writes Android's settings, never calls `disableSelf` or `setServiceInfo`. Permissions: still only READ_EXTERNAL_STORAGE (the service is protected by the system's BIND_ACCESSIBILITY_SERVICE, which is not a requested permission). `GuardMonitor.kt` and everything in `safety/` are unchanged.

## Upgrade note
Installs over v0.8.1 with no uninstall. After the update the Home button switch is **off** and nothing else changes (checked on the emulator: all files identical before and after). The setting is not carried in theme or backup files.
