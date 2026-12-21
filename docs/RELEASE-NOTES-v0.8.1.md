# Song Home v0.8.1 release notes

Package `app.songhome.launcher`, versionName 0.8.1, versionCode 10. Android 10 (minSdk 29, targetSdk 29). Signed with the same project key as v0.1 to v0.8 (certificate SHA-256 `a29b8d3c…12d5`), so it installs over v0.8 with `pm install -r` (or `adb install -r`), keeping all data.
Build: `./gradlew clean testDebugUnitTest lintRelease assembleRelease && scripts/sign-release.sh` writes `dist/SongHome-v0.8.1.apk` and adds its line to `dist/SHA256SUMS.txt` (older lines kept).
Checksum: `d3dd508a16520fef8321b9d0fa90192158a44cb23335df7907ce8cfdb87003f0  SongHome-v0.8.1.apk`

Install on the car the usual way: copy the file to a USB stick, in Remote ADB Shell run `cp /storage/*/SongHome-v0.8.1.apk /data/local/tmp/` then `pm install -r /data/local/tmp/SongHome-v0.8.1.apk`.

## What's new: Quran verses in the Quote of the day
1. **Settings → Personal → Quote of the day → Quran verses** (آيات من القرآن الكريم). 31 verses, Arabic only, in the Android system font, right to left, full diacritics, with the reference below ("سورة <name> <sura>:<ayah>"; digits follow your digit setting). One verse per day, the same all day.
2. A verse is always shown whole. It shrinks (down to about 14 sp) to fit the card; if it cannot fit even then, a shorter verse that fits is shown instead. Never cut. On a card too small for any verse, the card shows that day's Arabic proverb instead.
3. **Note:** the **All** choice now also includes the verses, so after updating, a card set to All may show a verse on some days. Choose English or Arabic proverbs to avoid them.
4. Settings → Personal shows the credit: "Quran text: Tanzil Project (tanzil.net)" (Arabic: "نص القرآن: مشروع تنزيل (tanzil.net)").

## Source credit
Quran text: Tanzil Project (tanzil.net), Tanzil Quran Text (Simple, Version 1.1), CC BY 3.0, copied by script, unchanged. The full Tanzil copyright block is reproduced at the top of `QuranVerses.kt`. A unit test compares every verse, character for character, with the Tanzil extract.
The list is in `dist/QUOTES.md`.

## Upgrade note
Nothing changes until you pick Quran verses, or have All selected (which now includes verses). No new permissions, no network, nothing new on the main thread.

## Safety
Permissions: still only READ_EXTERNAL_STORAGE. `GuardMonitor.kt` is untouched. Valet, lock, idle clock and safe mode behave as before.
