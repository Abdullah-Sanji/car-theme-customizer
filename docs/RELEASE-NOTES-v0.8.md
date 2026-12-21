# Song Home v0.8 release notes

Package `app.songhome.launcher`, versionName 0.8.0, versionCode 9. Android 10 (minSdk 29, targetSdk 29). Signed with the same project key as v0.1 to v0.7 (certificate SHA-256 `a29b8d3c…12d5`), so it installs over v0.7 with `pm install -r` (or `adb install -r`), keeping all data.
Build: `./gradlew clean testDebugUnitTest lintRelease assembleRelease && scripts/sign-release.sh` writes `dist/SongHome-v0.8.apk` (the script drops the trailing ".0", as for v0.3 to v0.7) and adds its line to `dist/SHA256SUMS.txt` (older lines kept).
Install guide: `docs/INSTALL-v0.8.md` (replaces the v0.7 guide). One-page summary of everything: `docs/USER-GUIDE.md`.
Checksum: `c0db84c0ac0384d05430bae54e9c12f2c13ceeff34d25aac4071d935c89287d4  SongHome-v0.8.apk`

Install on the car the usual way: copy the file to a USB stick, in Remote ADB Shell run `cp /storage/*/SongHome-v0.8.apk /data/local/tmp/` then `pm install -r /data/local/tmp/SongHome-v0.8.apk`. BYD's Home button opens BYD's launcher; open Song Home from its icon.

## What's new: share and language
1. **Arabic, right to left.** Settings → Language: System, English or العربية, and Western (123) or Arabic-Indic (١٢٣) digits. Every Song Home screen is translated; text and menus mirror. The card grid, dock, pages, music controls, clocks, PIN and phone fields keep their places.
2. **Themes.** Save your look (wallpaper, style, icons, dock options, optionally layout) as `<name>.songtheme.zip` on a USB stick; apply a theme from a stick. Themes carry nothing personal. "Also use its home screen layout" is off by default.
3. **Backup and restore.** One `SongHome-backup-<date>-<time>.songbackup.zip` with everything except your PIN, the lock and valet-on. Restore after a reinstall.
4. **Undo last change.** One undo slot after every apply or restore; undo can itself be undone. A crash or power cut in the middle puts everything back on the next start.
5. Settings → **Themes and backup** is the new screen. Files are found in the app folder on the stick, the top of the stick and a `SongHome` folder.

## Upgrade note
Nothing changes: with no language chosen and an English system, v0.8 looks and behaves exactly like v0.7 and stays English. Checked on the emulator: md5 of every file under `files/` and `shared_prefs/` was identical before and after `adb install -r` over the v0.7.0 release, the screen looked the same, and no `files/share` or `language.json` was created.

## Downgrade note
Going back to v0.7 is safe. v0.7 ignores `language.json` and the share files (they stay on disk, unused). Widgets restored as placeholders show "Widget unavailable — remove it in edit mode". Nothing else changes.

## Safety
- Safety texts stay English (notifications, reasons, the safety log). `GuardMonitor.kt` is untouched; `HomeSwitch` and `CrashRecorder` text is unchanged.
- Permissions: still only READ_EXTERNAL_STORAGE. No new dependencies, services or receivers in the manifest; the new screen `share.ShareActivity` is not exported.
- Files from a stick cannot harm the car: only listed file names are read, sizes are counted on real bytes, duplicate or odd names reject the file, pictures and videos are re-checked and re-written by Song Home, nothing is executed.
- Never half-applied: stage, journal, swap, commit; a crash before the prefs step puts everything back on the next start, and a crash after it is finished on the next start. Apply, restore and undo are refused while the layout is locked or valet is on; backup is refused in valet mode.
- Tests: 1800 unit tests pass (2 skipped, as before), `lintRelease` passes, including new end-to-end `shareAndLanguageFlow` and `UpgradeFromV07Test`.
