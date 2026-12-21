# Song Home v0.7 release notes

Package `app.songhome.launcher`, versionName 0.7.0, versionCode 8. Android 10 (minSdk 29, targetSdk 29). Signed with the same project key as v0.1 to v0.6 (certificate SHA-256 `a29b8d3c…12d5`), so it installs over v0.6 with `pm install -r` (or `adb install -r`), keeping all data.
Build: `./gradlew clean testDebugUnitTest lintRelease assembleRelease && scripts/sign-release.sh` writes `dist/SongHome-v0.7.apk` (the script drops the trailing ".0", as for v0.3 to v0.6) and adds its line to `dist/SHA256SUMS.txt` (older lines kept).
Install guide: `docs/INSTALL-v0.7.md` (replaces the v0.6 guide).
Checksum: `8b01a169ad25a6aace88c38dd96b623d358f3b5c18bdfd9c40f1d60a1da0fc9d  SongHome-v0.7.apk`

## What's new: personal
1. **Favourite people.** Up to six people with a photo; one tap opens the phone app with the number ready (you press call) or WhatsApp.
2. **Sticky note.** Up to 280 characters on a card.
3. **Timer.** 15/30/60 minutes or custom 1–180, +5 min, flash and three beeps — only while Song Home is on the screen; "Done" shown quietly if it ended while you were away.
4. **Photo frame.** Copy a folder once from USB (the stick can then be removed); a slideshow card every 10 s to 5 min. Two frames per screen direction.
5. **Greeting.** Good morning / afternoon / evening with your name, and the date or next prayer.
6. **Quote of the day.** 40 English sayings and 18 Arabic proverbs and 2 lines by Al-Mutanabbi (right to left), one per day.
7. **Music apps.** Up to six music-app buttons.
8. **Valet mode.** Hides chosen cards and apps and locks the layout; the PIN guards turning it off.
9. **Idle clock.** Optional dim clock after 1/5/10/30 minutes without a touch; touch wakes it.

New screen: **Settings → Personal** (greeting, quotes, timer beep, idle clock, valet). The add-card menu now scrolls and has **Home** and **Personal** headings.

## Upgrade note
Nothing changes until you add or turn on something: with no new card and no new setting, v0.7 looks and touches exactly like v0.6. Checked on the emulator: md5 of every file under `files/` and `shared_prefs/` was identical before and after `adb install -r` over the v0.6.0 release (two pages, a folder in the dock, a styled card, a photo wallpaper), the home screen looked the same, there was no Valet badge, and no `files/people` or `files/frames` folder was created.

## Downgrade note
Going back to v0.6 is safe: v0.6 does not know the new card kinds, so it does not show them, and when you next edit that page they are dropped from it. Everything else is kept. Valet mode is ignored by v0.6 (it has no valet) and comes back if you install v0.7 again. The new settings are ignored. Photo and people files stay on disk, unused.

## Why there are no Quran verses yet
The build had no internet and no authoritative source to check Arabic Quran text letter by letter; one wrong letter is not acceptable, and common English translations are copyrighted. The quote list is proverbs and sayings only. A later version can add verified, licensed text if you agree.

## Safety
- Unchanged: watchdog, safe mode, automatic hand-back, USB rescue file, "Use BYD home screen". `GuardMonitor.kt` is untouched.
- Permissions: still only READ_EXTERNAL_STORAGE. No new dependencies, receivers or services; new screens (`NoteEditActivity`, `ContactsEditActivity`, `PhotoFrameEditActivity`, `PersonalActivity`) are not exported.
- Calls use `ACTION_DIAL` (never `ACTION_CALL`): nothing is dialled by a tap. WhatsApp never falls back to a browser.
- No alarms, notifications or foreground service: the timer sound and flash happen only while Home is shown. The idle clock never covers another app and writes no brightness setting.
- Valet never hides Settings, the safety rows, the dock's fixed buttons or the rescue paths; the forgotten-PIN hold button (and `.PinReset`) also turns valet off.
- Tests: 1597 unit tests pass (2 skipped, as before), `lintRelease` clean, including new end-to-end `personalFlow` and `UpgradeFromV06Test`.
