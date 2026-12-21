# Song Home v0.6 release notes

Package `app.songhome.launcher`, versionName 0.6.0, versionCode 7. Android 10 (minSdk 29, targetSdk 29). Signed with the same project key as v0.1 to v0.5 (certificate SHA-256 `a29b8d3c…12d5`), so it installs over v0.5 with `pm install -r` (or `adb install -r`), keeping all data.
Build: `./gradlew clean testDebugUnitTest lintRelease assembleRelease && scripts/sign-release.sh` writes `dist/SongHome-v0.6.apk` (the script drops the trailing ".0", as for v0.3 to v0.5) and adds its line to `dist/SHA256SUMS.txt` (older lines kept).
Install guide: `docs/INSTALL-v0.6.md` (replaces the v0.5 guide).

## What's new: more space
1. **Pages.** Up to 5 home pages per screen direction. Edit mode → **Pages** → Add page / Page N / Remove this page. Swipe between pages, with dots; Home goes back to page 1. Page 1 is your existing layout file, unchanged.
2. **Gestures (all off by default).** Swipe up for all apps; double-tap an empty spot to dim (tap to undo); long-press a card for quick options (Edit home screen, Style, Edit apps, Edit places, Remove card).
3. **Dock options.** 4 to 8 app slots, app names under icons, and in portrait the dock at the bottom or on the left side.
4. **App list.** Search, sort A–Z or Most used, hide apps (restore from Settings), and folders (up to 20 folders of 12 apps) that also work on shortcuts cards and in the dock.
5. **Lock layout and PIN.** Stops edit mode and long-press menus; optional 4-digit PIN that guards only the Lock section. "Use BYD home screen" and Settings always work. A forgotten PIN is cleared by holding **Forgot PIN?** → "Hold for 10 seconds to clear the PIN".

All of it lives in **Settings → Home screen options** (one new row) and in edit mode's **Pages** button.

## Upgrade note
Nothing changes until you turn something on: with no new setting and no manifest, v0.6 shows one page with no dots, the v0.5 dock, the A–Z list, an unlocked layout and gestures off, and touch handling is identical. Checked on the emulator: md5 of every file under `files/` and `shared_prefs/` was identical before and after `adb install -r` over the v0.5.0 release (and after Home restarted), the home screen looked the same, and no `pages-*.json` or `folders.json` was created.

## Downgrade note
Going back to v0.5 is safe for page 1: v0.5 reads page 1's layout file as it is, shows page 1 only, ignores folders and the new settings (a folder entry on a card shows nothing, like an uninstalled app), and ignores the lock. **v0.5's unused-widget cleanup removes widgets that were on extra pages**, because it does not know those pages exist. Remove the extra pages (or note their widgets) before going back.

## Safety
- Unchanged: watchdog, safe mode, automatic hand-back, USB rescue file, "Use BYD home screen". `GuardMonitor.kt` is untouched. The lock never gates Settings, hand-back or rescue (checked on the emulator: "Use BYD home screen" worked while locked, with no PIN prompt).
- Permissions: still only READ_EXTERNAL_STORAGE. No new dependencies, receivers or services. New screen `HomeOptionsActivity` is not exported; the `.PinReset` alias is disabled, not exported, no intent filter.
- The PIN is stored as a salted PBKDF2 hash (10 000 rounds), hashed off the main thread. No main-thread disk, binder or picture work (debug StrictMode on during the first emulator run).
- Page, manifest and folder files are written atomically and in order; a broken manifest shows page 1 and deletes nothing; a broken folders file is kept as `folders.json.bad`.

## Tests
- 1303 unit and Robolectric tests (landscape and portrait), 0 failures, 0 errors, 2 skipped (orientation-specific `assume` guards); Android lint (release) clean. New end-to-end tests: `moreSpaceFlow` (page 2 with a folder tile, swipe up and dim switched on, 8-slot dock with names, lock with a PIN; after a restart: two pages and the folder tile are back, dock still 8, long-press refused, swipe up opens the app list, unlocking through the PIN lets edit mode start) and `UpgradeFromV05Test` (v0.5 layout with a styled card and a widget card, v0.5 prefs: one page, dots gone, same cards and dock, A–Z, nothing hidden, unlocked, gestures off, layout bytes unchanged, no manifest or folders file).
- Emulator (Android 10): see `docs/v0.6-build-decisions.md`.

## Checksum
SHA-256 of `SongHome-v0.6.apk`:
`0b70399136d26f8ee9c996d9b5fd3b1dc3ddadeb4a8ba42b1e62a1790c8c428b`
