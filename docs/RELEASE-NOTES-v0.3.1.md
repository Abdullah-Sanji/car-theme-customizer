# Song Home v0.3.1 release notes

Package `app.songhome.launcher`, versionName 0.3.1, versionCode 4. Android 10 (minSdk 29, targetSdk 29). Signed with the same project key as v0.1 to v0.3 (certificate SHA-256 `a29b8d3c…12d5`), so it installs over v0.3 with `pm install -r` (or `adb install -r`), keeping all data.
Build: `./gradlew clean testDebugUnitTest lintRelease assembleRelease && scripts/sign-release.sh` writes `dist/SongHome-v0.3.1.apk` and adds its line to `dist/SHA256SUMS.txt` (older lines kept).
Install guide: `docs/INSTALL-v0.3.1.md` (replaces the v0.3 guide).

## What's new (the six fixes from the first car test)
1. **One always-present "Song Home" icon.** A small entry activity owns the only launcher icon and is never switched off. Song Home on: it opens Home with the same intent the v0.3.0 icon sent. Switched off (hand-back or "Use BYD home screen"), or if anything fails: it opens Song Home Settings. The separate "Song Home Settings" icon is gone, and Settings now runs in its own task, so opening it always shows Settings.
2. **A Song Home settings button in the dock.** A fixed sliders button after "All apps": cannot be removed, uses no app slot, opens Settings.
3. **BYD Settings in the default dock.** On a fresh install (no saved dock) the dock gets `com.byd.carsettings`, or `com.byd.systemsettings` if that is the one installed. A saved dock is never changed.
4. **A proper app icon.** Adaptive vector icon: navy, soft blue glow, white house over a curved road.
5. **Copyable ADB commands** under "Use Song Home" and under Music access, with a Copy button ("Copied" / "Couldn't copy. Type the command shown."). The copy runs off the main thread.
6. **"Nothing playing"** on the music card instead of "Unknown title".

## Upgrade note
Upgrading from v0.3.0 with `pm install -r` keeps the layout, wallpaper, accent colour, transparency, prefs and the home choice. Checked on the emulator: the md5 of every file under `files/` and `shared_prefs/` was identical before and after. If Song Home is not home after an update, run `cmd package set-home-activity app.songhome.launcher/.HomeAlias`. BYD's app list may take a moment to drop the old "Song Home Settings" icon.

## Safety
- Unchanged: watchdog, safe mode, automatic hand-back after 2 problems in 10 minutes, USB rescue file, "Use BYD home screen". `GuardMonitor.kt` is untouched. `HomeSwitch` still only toggles `.HomeAlias`; nothing disables the entry.
- Only permission: READ_EXTERNAL_STORAGE. No new dependencies.

## Tests
- 686 unit and Robolectric tests (landscape and portrait), 0 failures, 0 skipped; Android lint (release) clean. New end-to-end test `singleIconAfterHandBackOpensSettingsThenHomeAfterUseSongHome`.
- Emulator (Android 10): see `docs/v0.3.1-build-decisions.md`.

## Checksum
SHA-256 of `SongHome-v0.3.1.apk`:
`dce478b125d03d40f300f2a5dabdf9e9d3bdf2f5d1eb83d11117b3c8e39ce4ec`
