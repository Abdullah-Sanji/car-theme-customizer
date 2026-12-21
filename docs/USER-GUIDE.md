# Song Home: user guide (everything so far, v0.1–v0.9)

Song Home is a replacement home screen for the BYD Song Plus EV (DiLink 4). Details and install steps: `INSTALL-v0.9.md`.

## Install in one minute
- Copy `SongHome-v0.9.apk` to a USB stick. In the car's **Remote ADB Shell** app: `cp /storage/*/SongHome-v0.9.apk /data/local/tmp/` then `pm install -r /data/local/tmp/SongHome-v0.9.apk`. (BYD's File Manager refuses home-screen apps.) Never uninstall first: updating keeps everything.
- BYD's Home button opens BYD's launcher, unless you turn on **Home button opens Song Home** (v0.9, see below). Otherwise **open Song Home from its icon** in BYD's app list.

## Home and edit mode
- Home is made of cards (clock, music, shortcuts, and more) and a dock. **Press and hold** a card to enter edit mode: move, resize, remove, add cards, change a card's style.
- Rotate the screen: portrait and landscape keep their own layouts. Start from a ready-made layout (Classic or Frame).

## Wallpaper and look
- Wallpaper from USB: a picture, a video (checked first; a video that keeps freezing turns itself off), moving built-in scenes, or a slideshow of a folder.
- Style: accent colour, card see-through, corners, glow, shadow, fonts, text size, clock faces, icon shapes, icon packs, a different look after sunset. One card can have its own style. **Reset style** undoes it all.

## Pages, gestures, dock, app list, lock
- Up to five pages per direction; swipe between them. Optional swipe-up for the app list and double-tap to dim.
- Dock of 4 to 8 apps, optional names, bottom or side in portrait.
- App list: search, hide apps, sort, folders (also on cards and in the dock).
- Lock layout (with an optional PIN) so nothing moves by accident. Forgot the PIN: Settings → hold the **Forgot PIN?** button for 10 seconds.

## Live cards
- Music (now playing, play/pause, next, previous; up to six music-app buttons).
- Destinations: tap to start navigation in Maps or Waze.
- Prayer times (Amman, calculated, offline) and Hijri date on the clock.
- Widgets from other apps (up to four per layout).

## Personal cards
- Favourite people (opens the phone app with the number ready, or WhatsApp), sticky note, timer, photo frame, greeting, quote of the day.
- **Valet mode** hides chosen cards and apps and locks the layout; a PIN guards turning it off.
- **Idle clock**: a dim clock after 1, 5, 10 or 30 minutes without a touch; touch wakes it.

## Themes and backup (v0.8)
- **Settings → Themes and backup**: save your look as a `.songtheme.zip` on the USB stick, apply one, share it (copy the file; received files go at the top of the stick or in a `SongHome` folder).
- **Back up everything to USB** and **Restore** after a reinstall. The PIN is never saved. Widgets must be added again.
- **Undo last change** after any apply or restore.
- Before uninstalling Song Home, unplug the USB stick, or use a computer to copy the backup file into a folder named `SongHome` on the stick. Uninstalling deletes Song Home's own folder on a plugged-in stick. Updating never does. After a reinstall, grant the storage permission again first (Settings → Storage permission → Grant), then restore.

## Quran verses (v0.8.1)
- **Settings → Personal → Quote of the day** has a new choice, **Quran verses** (آيات من القرآن الكريم): 31 verses, Arabic only, shown whole and right to left with the sura name and number below. **All** now includes them too. The day's verse stays the same all day.
- On a small card a long verse shrinks to fit; if it still cannot fit, a shorter verse is shown instead. It is never cut. On a card too small for any verse, an Arabic proverb is shown that day.
- Quran text: Tanzil Project (tanzil.net), Tanzil Quran Text (Simple, Version 1.1), unchanged.

## Home button (v0.9)
- BYD's Home button normally opens BYD's own home screen. Turn on **Settings → Home button opens Song Home** to make it open Song Home instead. It needs a one-time ADB step (the commands are in Settings, with Copy buttons, and in INSTALL-v0.9.md). It is **off** by default.
- It only notices which app is in front. When BYD's home screen comes forward, and Song Home is your home screen and everything is normal, Song Home comes forward. It never touches other apps.
- Status line: **Off** (switch is off); **Ready** (working, shown only once the switch is on); needs access (run the commands); **Paused for 10 minutes** (BYD kept taking over, it stops and tries again later); Song Home is not your home screen; safe mode; BYD home screen not found.
- It leaves you alone after **Use BYD home screen** or a safety hand-back, and when you open BYD's home screen on purpose, until you go to another app.
- If you already had other accessibility services on, `settings get secure enabled_accessibility_services` shows them. Keep them with `settings put secure enabled_accessibility_services WHAT_IT_SHOWED:app.songhome.launcher/app.songhome.launcher.home.HomeButtonService` (replace `WHAT_IT_SHOWED` with the exact text it printed). Otherwise `settings put` would replace the list and switch those off.
- **Turn off:** flip the switch. For good: `settings put secure enabled_accessibility_services ""`, or put back what `settings get` listed before (running `""` switches off every other listed service too).

### If the Home button stops opening Song Home
- Open **Settings** and read the status under **Home button opens Song Home**. If it says **Accessibility access is off**, Android switched the service off (this happens after **Force stop**, or after uninstalling and reinstalling Song Home). Repeat the enable commands. Updating with `pm install -r`, a restart of the car or a crash does **not** switch it off. If it says **Off**, turn the switch on.

## Language (v0.8)
- **Settings → Language**: System, English or العربية; digits 123 or ١٢٣. Arabic reads right to left; cards, dock and music controls stay in place.

## Safety
- A freeze is noticed and Song Home hands back to BYD's home screen by itself; repeated freezes start **safe mode**.
- **Use BYD home screen** (Settings) switches Song Home off; **Use Song Home** brings it back.
- **USB rescue file**: an empty file named `RESTORE_BYD_HOME.txt` on the main folder of a USB stick brings BYD's home screen back when the stick is plugged in.
- Safety messages stay in English on purpose.
- Song Home asks for one permission only: read storage (for the rescue stick and pictures).
