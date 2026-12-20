# Song Home v0.5 release notes

Package `app.songhome.launcher`, versionName 0.5.0, versionCode 6. Android 10 (minSdk 29, targetSdk 29). Signed with the same project key as v0.1 to v0.4 (certificate SHA-256 `a29b8d3c…12d5`), so it installs over v0.4 with `pm install -r` (or `adb install -r`), keeping all data.
Build: `./gradlew clean testDebugUnitTest lintRelease assembleRelease && scripts/sign-release.sh` writes `dist/SongHome-v0.5.apk` (the script drops the trailing ".0", as for v0.3 and v0.4) and adds its line to `dist/SHA256SUMS.txt` (older lines kept).
Install guide: `docs/INSTALL-v0.5.md` (replaces the v0.4 guide).

## What's new: your style
1. **Card style.** Corner roundness (Square / Small / Medium / Large), border glow, shadow. Settings → Look → Style.
2. **Per-card style.** A **Style** button on every card in edit mode: ten dark colours and the card's own see-through amount.
3. **Fonts and text size.** Default, Light, Medium, Condensed, Serif, Mono; Normal, Large, Extra large. Card text only.
4. **Clock faces and a second time zone.** Digital, Analog, Flip; a second city (10 to choose from) with "+1 day / −1 day".
5. **App icons.** Size, shape (Original, Round, Squircle, Square), app names on/off, and **icon packs** (Nova / ADW style).
6. **Moving backgrounds and a slideshow.** Moving gradient, Starfield, Aurora; a slideshow from a folder (up to 30 pictures, copied, so the stick can be removed) with a 1 min to 1 hour interval and a fade.
7. **Day and night.** At sunset in Amman, an optional night picture and night accent colour; back at sunrise.

Plus **Reset style** (confirm first; keeps wallpaper, layouts, transparency and single-card colours).

## Upgrade note
Nothing changes until you choose a style: with no new setting, every view looks as in v0.4. v0.4 layout and settings files are read as they are and are not rewritten at start (the card style fields are optional and left out of the file when unset). Checked on the emulator: md5 of every file under `files/` and `shared_prefs/` was identical before and after `adb install -r` over the v0.4.0 release, and the home screen looked the same.

## Downgrade note
Going back to v0.4 is safe. v0.4 ignores the new settings and the new card fields in layout files. A moving background or slideshow shows the plain default background in v0.4 (the stored picture is removed when you choose a scene or slideshow, as with "Default wallpaper"); card colours, glow, fonts and the like are simply not applied.

## Safety
- Unchanged: watchdog, safe mode, automatic hand-back, USB rescue file, "Use BYD home screen". `GuardMonitor.kt` is untouched.
- Permissions: still only READ_EXTERNAL_STORAGE. No new dependencies, receivers or services. The two new screens (`StyleActivity`, `CardStyleActivity`) are not exported.
- Moving backgrounds run only when Home is on screen and in normal (not safe) mode, at most 30 frames a second, dropping to 15 when drawing is slow. Icon packs are read as resources only, on their own thread, with size limits; any problem means the app's own icon.
- No main-thread disk, binder or picture decoding (debug StrictMode was on during the emulator run).

## Tests
- 1123 unit and Robolectric tests (landscape and portrait), 0 failures, 0 skipped; Android lint (release) clean. New end-to-end tests: `styleFlow` (corner, font, icon shape, one navy card and a scene survive a restart; Reset style restores defaults and keeps the card colour) and `UpgradeFromV04Test` (v0.4 layout with Places and Prayer cards and v0.4 prefs: same card colours, default style signature, no scene, files byte-identical after start).
- Emulator (Android 10): see `docs/v0.5-build-decisions.md`.

## Checksum
SHA-256 of `SongHome-v0.5.apk`:
`e7e014d0104df62325fcbbc9ea145aad61fd4c604cb0da51d99c80d1125d89a6`
