# Song Home v0.4 release notes

Package `app.songhome.launcher`, versionName 0.4.0, versionCode 5. Android 10 (minSdk 29, targetSdk 29). Signed with the same project key as v0.1 to v0.3.1 (certificate SHA-256 `a29b8d3c…12d5`), so it installs over v0.3.1 with `pm install -r` (or `adb install -r`), keeping all data.
Build: `./gradlew clean testDebugUnitTest lintRelease assembleRelease && scripts/sign-release.sh` writes `dist/SongHome-v0.4.apk` (the script drops the trailing ".0", as for v0.3) and adds its line to `dist/SHA256SUMS.txt` (older lines kept).
Install guide: `docs/INSTALL-v0.4.md` (replaces the v0.3.1 guide).

## What's new: live cards
1. **Widget card.** Hosts a widget from another app (Google Maps traffic, weather, BYD widgets…). Picker, size hints, up to 4 per orientation. A widget that crashes shows "This widget can't be shown" and cannot take Home down. Widgets are paused in safe mode. If Android's bind question is blocked, a box shows the copyable command `appwidget grantbind --package app.songhome.launcher` (also in Settings, Widgets).
2. **Destinations card.** Up to four saved places (icon, name, address / place / `lat,lng`, Google Maps or Waze). One tap starts navigation; if the app is missing it tries any map app, then shows a message. Edited in a small screen ("Edit places").
3. **Prayer times card (Amman).** Calculated on the device (no internet): Fajr, Sunrise, Dhuhr, Asr, Maghrib, Isha, the next prayer and a countdown. Jordan's angles (18°/18°, Asr standard). Not the official announcement.
4. **Hijri date on the clock** (Umm al-Qura), with a switch and a −1/0/+1 day adjustment in Settings.
5. **Bigger music card.** On cards of about 560 × 220 dp or more: bigger buttons, progress bar, times, and the playing app's name. Smaller cards are unchanged.

## Upgrade note
Your layout stays as it is and new cards appear only when you add them. Two things change by themselves: clock cards show the Hijri date (on by default; switch it off in Settings → Look), and a big music card gets the richer look. v0.3.1 layout and settings files are read as they are and are not rewritten at start. The first time v0.4 saves a layout it keeps a copy, `layout-landscape.json.pre-v0.4` / `layout-portrait.json.pre-v0.4` (one time, never read automatically), so v0.3.1 can be restored by hand. Checked on the emulator: md5 of every file under `files/` and `shared_prefs/` was identical before and after `adb install -r` over v0.3.1.

## Safety
- Unchanged: watchdog, safe mode, automatic hand-back, USB rescue file, "Use BYD home screen". `GuardMonitor.kt` is untouched.
- Permissions: still only READ_EXTERNAL_STORAGE. No new dependencies, receivers or services. The two new activities (`PlacesEditActivity`, `WidgetPickerActivity`) are not exported.
- No main-thread disk or binder work beyond the four documented AppWidgetHost calls (scoped, caught).

## Tests
- 846 unit and Robolectric tests (landscape and portrait), 0 failures, 0 skipped; Android lint (release) clean. New end-to-end tests: `liveCardsFlow` (Destinations + Prayer + widget added, restored after restart, widget id deleted on removal, portrait file untouched) and `UpgradeFromV031Test`.
- Emulator (Android 10): see `docs/v0.4-build-decisions.md`.

## Checksum
SHA-256 of `SongHome-v0.4.apk`:
`fb945873227e80b146c989689a3f72f07c7f2b62d758cd10d36a0fbbd9213158`
