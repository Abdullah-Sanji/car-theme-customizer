# Song Home v0.9: install guide

This guide replaces the v0.8 guide (and the v0.7, v0.6, v0.5, v0.4, v0.3.1, v0.3, v0.2 and v0.1 guides before it). It keeps everything from v0.1 to v0.8.1 that is still true. Section 2 says what is new in v0.9. For a one-page summary of everything Song Home can do, see `USER-GUIDE.md`.

Song Home is a replacement home screen for the BYD Song Plus EV (DiLink 4).
Read this guide once before you start. Do everything while the car is parked.

## 1. What Song Home does and does not do

**It does:**
- Shows a home screen made of cards: a clock, a music card, shortcut cards that open your apps, widgets, saved destinations and prayer times (v0.4).
- Has a dock (a bar of favourite apps) and an app list with every installed app.
- Has edit mode: move cards, resize them, remove them, add new ones.
- Lets you pick a wallpaper from a USB stick (a picture, or new in v0.2, a video), and an accent colour.
- Lets you make the cards see-through, and start from a ready-made layout (new in v0.2).
- Gives you up to five home pages per screen direction, with optional gestures, a roomier dock, a searchable app list with folders, and a layout lock with an optional PIN (new in v0.6).
- Lets you restyle it: card corners, glow, shadow, colours, fonts, clock faces, app icon shapes and icon packs, moving backgrounds, a picture slideshow, and a different look after sunset (new in v0.5).
- Saves your look as a theme file, backs everything up to a USB stick, and speaks Arabic, right to left (v0.8), and can make BYD's Home button open it (new in v0.9).
- Protects you from freezes (see section 9).

**It does not (yet):**
- Show vehicle data (speed, battery, doors). This is not in Song Home yet.
- Replace the instrument cluster (the screen behind the steering wheel). This was dropped on purpose, for safety.

## 2. What's new in v0.9: BYD's Home button opens Song Home

**Nothing changes by itself.** After the update the feature is **off**, and Song Home behaves exactly as in v0.8.1. It needs a one-time step from you, below. No new permission is asked: the list is still only READ_EXTERNAL_STORAGE.

### Make BYD's Home button open Song Home
BYD's Home button normally opens BYD's own home screen and ignores Android's choice. v0.9 can fix that. It uses an Android "accessibility service" (تسهيلات الاستخدام) that only learns **which app just came to the front**. When BYD's home screen comes to the front, and only then, Song Home brings its own Home forward.

Do this once, parked. On a computer put `adb shell` in front of each command.
1. **Make Song Home the home screen:** `cmd package set-home-activity app.songhome.launcher/.HomeAlias` (section 6).
2. **Switch the service on.** First look at what is already on:
   `settings get secure enabled_accessibility_services`
   - If it says `null` or nothing, run both of these:
     `settings put secure enabled_accessibility_services app.songhome.launcher/app.songhome.launcher.home.HomeButtonService`
     `settings put secure accessibility_enabled 1`
   - If it shows something else, **keep it**: `settings put` replaces the whole list, so your command must contain what is already there plus ours, joined by a colon. The shape is:
     `settings put secure enabled_accessibility_services WHAT_IT_SHOWED:app.songhome.launcher/app.songhome.launcher.home.HomeButtonService`
     Replace `WHAT_IT_SHOWED` with the exact text the first command printed (no spaces). Example: if it printed `com.byd.example/com.byd.example.Svc`, run
     `settings put secure enabled_accessibility_services com.byd.example/com.byd.example.Svc:app.songhome.launcher/app.songhome.launcher.home.HomeButtonService`
     Then run `settings put secure accessibility_enabled 1` too. If you leave out what was already there, that BYD service is switched off.
   (In Song Home **Settings → Home button opens Song Home** these commands are shown with **Copy** buttons. **Open accessibility settings** tries Android's own screen, but BYD may block it; the commands always work.)
3. In Song Home **Settings**, turn on **Home button opens Song Home**. The status line under it says **Off** until you turn the switch on; after that it should say **Ready** (if it says *Accessibility access is off*, redo step 2).

**Turning it off:** flip the switch off (the service stays installed but does nothing). For good: `settings put secure enabled_accessibility_services ""` or put back the list you saw in step 2 (run the first command again beforehand to see it). Running `""` on a list that had other services in it switches those off too.

**What it does and does not do**
- It only sees which app is in front. It never reads the screen, never sees what you type, and never touches any other app. Song Home never changes Android's settings itself; only the commands you run do.
- It acts **once**, only when BYD's home screen comes forward, after a short pause (0.4 s), and not more than once every 5 seconds. If BYD keeps pulling its own home screen back, Song Home gives up for **10 minutes** ("Paused for 10 minutes") and BYD's home stays.
- It does nothing while you are in another app (maps, calls, the reverse camera), after **Use BYD home screen** or an automatic hand-back, in safe mode, or when Song Home is not Android's home screen.
- If you open BYD's home screen on purpose from Song Home, or tap **Use BYD home screen**, it leaves you there until you go to another app.
- The status line says what is wrong: **Off** (the switch is off), needs the commands, paused, Song Home not home, safe mode, BYD home screen not found, or Ready. If it says Ready but the Home button still opens BYD's screen, note the package name it shows and report it.

### If the Home button stops opening Song Home
1. Open Song Home **Settings** and read the status line under **Home button opens Song Home**.
2. If it says **Accessibility access is off**, Android has switched the service off. Repeat step 2 above (check first, then the commands). This is what happens after **Force stop** in Android's app settings and possibly after a BYD memory clean-up that force-stops apps.
3. If it says **Off**, turn the switch on.
4. Other messages say why it is waiting (paused, not your home screen, safe mode).

What we saw on the test phone (Android 10): installing a new Song Home over the old one with `pm install -r` keeps the service on and it reconnects by itself; restarting Song Home's process (a crash or kill) also reconnects; **Force stop** switches it off, and then step 2 is needed again. After uninstalling and reinstalling, do step 2 again.

### Installing over v0.8.1
`pm install -r` (section 5), no uninstall. Every file you own is kept and none is changed on start (checked on the test emulator). The Home button switch is off after the update. Same signing key as before. **Going back to v0.8.1:** the setting is ignored there; if you switched the accessibility service on, switch it off first (command above), since v0.8.1 does not contain it.

## 2e. What v0.8 added (still true): share and language

**Nothing changes by itself.** After the update your home screen looks exactly as it did in v0.7, and Song Home stays in English. Everything below is something you open yourself. Nothing here needs any new permission.

### Language (English or Arabic)
**Settings → Language.** Choose **System** (follows the car, the default), **English** or **العربية**. The change is instant: Home and every screen redraw. In Arabic the text reads right to left and menus mirror. The cards, the dock, the pages and the music controls keep their places so nothing you arranged moves.
Under **Digits** pick **123** (Western, the default) or **١٢٣** (Arabic-Indic). Digits only matter when Song Home is in Arabic.
The safety messages (the freeze notice, the "Use BYD home screen" safety texts and the safety log) stay in English on purpose, so the rescue path never changes.

### Themes (your look as a file)
A theme is only the look: wallpaper (picture or video), colours, card style, icons, dock options and, if you wish, the card layout. It never contains your name, contacts, notes, photos, PIN or destinations, so it is safe to give to a friend.
- **Save:** **Settings → Themes and backup → Save current look to USB…**, type a name. Song Home writes `<name>.songtheme.zip` onto the stick. A big video takes a while; watch the percent. Stop button is there if you change your mind.
- **Where the file is:** on the stick, in `Android/data/app.songhome.launcher/files`.
- **Share it:** copy that `.songtheme.zip` to a computer or to a friend's stick. To use a file you received, put it at the **top of the stick** or in a folder named `SongHome` on the stick, plug the stick into the car and open Themes and backup. (Top-of-stick files need the storage permission: **Settings → Storage permission → Grant**, or in Remote ADB Shell `pm grant app.songhome.launcher android.permission.READ_EXTERNAL_STORAGE`.)
- **Apply:** tap a theme in the list, then **Apply**. The box **Also use its home screen layout (replaces your cards)** is **off** by default, so a theme from someone else never wipes your own cards.
- **Undo:** **Undo last change** brings back exactly how it looked and was set before. It can itself be undone.
- Apply, restore and undo are refused while the layout is locked or valet mode is on; unlock first.

### Backup and restore
- **Back up everything to USB** saves layouts, pages, folders, wallpaper, style, destinations, people, notes, photos, settings and the language into one `SongHome-backup-<date>-<time>.songbackup.zip`. **Your PIN is never saved**, and valet mode and the layout lock are not saved either. Backup is refused while valet mode is on.
- **Restore** (after a reinstall, or on a new car unit): install Song Home, set it as home, open **Settings → Themes and backup**, tap the backup under **Backups on USB**, tap **Restore**. If the backup is at the top of the stick or in the `SongHome` folder, grant the storage permission again first after a reinstall (**Settings → Storage permission → Grant**, or `pm grant app.songhome.launcher android.permission.READ_EXTERNAL_STORAGE`); otherwise it is not listed. Everything in Song Home is replaced; your PIN stays as it is (none, on a fresh install); valet is off. **Undo last change** works here too.
- **Widgets must be added again** after a restore (a widget belongs to one install). Song Home keeps a card marked "Widget unavailable — remove it in edit mode" where it was; remove it and add the widget again.
- **Before uninstalling Song Home, unplug the USB stick, or use a computer to copy the backup file into a folder named `SongHome` on the stick. Uninstalling deletes Song Home's own folder on a plugged-in stick. Updating never does.** Song Home shows this under the backup button and after every backup. (On the test emulator the folder was deleted on uninstall; the car is still to be checked.)
- A file that is damaged, too big, from a newer Song Home or not a Song Home file is refused, with nothing changed. If the car loses power during an apply or restore, the next start puts everything back as it was.

### Installing over v0.7
v0.8 installs over v0.7 with `pm install -r` (section 5), no uninstall. It keeps your layout, pages, folders, wallpaper, style and settings, and changes none of those files when it starts. (Checked on the test emulator: every file was identical before and after the update, and no `share` folder or language file was created.) Same signing key as v0.1 to v0.7. After the update, if Song Home is not the home screen, run the first command in section 6 again.
**Going back to v0.7:** v0.7 ignores the language and the share files. A restored widget gap shows "Widget unavailable" there. Nothing else changes.

## 2b. What v0.7 added (still true): personal

**Nothing changes by itself.** After the update your home screen looks exactly as it did in v0.6. Every new card and setting below is something you add or switch on yourself. Nothing here needs any new permission.

### Adding the personal cards
Long-press an empty spot (or a card) to enter edit mode, tap **+ Add card**, and scroll the list down to the **Personal** heading. Pick a card and it appears in the first free space. If there is no room you see "No free space — remove or shrink a card"; do that, or add the card on another page.

### Favourite people
Add **Favourite people**, then tap **Edit people** on the card. Type a name and a phone number for up to six people. Choose **Call** or **WhatsApp** for each one (the card shows that word under the name). You can pick a small round photo with **Photo…**.
- **Call** opens the phone app with the number already typed. **You press the green call button yourself**: Song Home never places a call on its own.
- **WhatsApp** needs the full number with the country code, for example `+962 7…`. A Jordanian number written `07…` is turned into `+962 7…` for you, but typing the country code is safer. If WhatsApp is not on the car you see "WhatsApp isn't installed". Song Home never opens a web page instead.

### Sticky note
Add **Sticky note**, then **Edit note**. Up to 280 characters. The text shows big on the card.

### Timer
Add **Timer**. Tap **15 min**, **30 min** or **60 min**, or **Custom** for 1 to 180 minutes. While it runs the card shows the time left with **+5 min** and **Stop**. When it ends the card flashes and beeps three times, but **only while Song Home is on the screen**. If you are in another app when it ends, nothing makes a sound; you see **Done** with "Tap to clear" next time you come back. The timer survives a restart of Song Home. Turn the beep off in Settings → Personal → **Beep when a timer ends**.

### Photo frame
Add **Photo frame**, then **Edit photos**. Tap **Choose folder…**, pick a folder from the USB stick (or the car's storage), choose how long each picture stays (10 s, 30 s, 1 min, 5 min) and tap **Save**. Song Home **copies** the pictures (up to 30, made smaller), so **you can take the USB stick out afterwards**. You can have two photo frames per screen direction. In safe mode the frame shows "Photos are paused in safe mode" and comes back when you leave safe mode.

### Greeting
Add **Greeting** for "Good morning / Good afternoon / Good evening". Type your name and choose the second line (None, Date or Next prayer) in **Settings → Personal**.

### Quote of the day
Add **Quote of the day**: a short English saying or Arabic proverb that stays the same all day. Choose All, English or Arabic proverbs in **Settings → Personal**. There are no Quran verses in this version (see the release notes for why).

### Music apps
Add **Music apps**, then **Edit apps** and tick up to six music apps (Anghami, Spotify, YouTube Music and others the car has). One tap opens the app.

### Valet mode
For when someone else drives the car.
1. **First set a PIN:** Settings → Home screen options → Lock → **Set PIN…**.
2. Open **Settings → Personal → Valet mode**, choose which cards and which apps to hide (by default WhatsApp, favourite people, photo frame, sticky note, greeting and destinations), and switch **Valet mode** on.
Valet hides those cards and apps everywhere (home, dock, app list, shortcuts, and the WhatsApp button on Favourite people), shows a **Valet** badge, and locks the layout. Nothing is deleted. **Settings, "Use BYD home screen" and the safety rows are never hidden.** Turning valet on needs no PIN; turning it **off**, or changing its lists, asks for the PIN.
**Forgotten PIN:** tap **Unlock settings**, then **Forgot PIN?**, and hold the button for 10 seconds. That clears the PIN and also turns valet mode off. (The command `pm enable app.songhome.launcher/.PinReset` does the same when your shell allows it.)

### Idle clock
Off by default. In **Settings → Personal → Idle clock** choose 1, 5, 10 or 30 minutes. After that long without a touch **while Song Home is on the screen**, the home screen is replaced by a dim clock that moves a little every minute. **Touch anywhere to wake it** (that touch does nothing else). It never appears over another app and does not change the screen brightness.

### Installing over v0.6
v0.7 installs over v0.6 without uninstalling (`pm install -r`, section 5). It keeps your layout, pages, folders, wallpaper, styles and settings, and changes none of those files when it starts. (Checked on the test emulator: every file was identical before and after the update, the home screen looked the same, no Valet badge, and no people or photo folders were created.) It is signed with the same key as v0.1 to v0.6. After the update, if Song Home is not the home screen, run the first command in section 6 again.
**Going back to v0.6:** v0.6 does not know the new cards, so it does not show them, and the next time you edit that page they are dropped from it. Valet mode is ignored by v0.6 and comes back if you install v0.7 again. Note any personal cards you care about first.

## 2c. What v0.6 added (still true): more space

**Nothing changes by itself.** After the update your home screen looks exactly as it did in v0.5: one page, the same dock, the app list in A to Z order, nothing locked, and every gesture off. Everything below is something you switch on yourself.

### More pages
You can have up to **5 home pages** in each screen direction (landscape and portrait are separate, like your layouts). All pages share the same dock.
1. Press and hold on the home screen to start editing, then tap **Pages**.
2. Tap **Add page**. A new empty page opens. Add cards to it the usual way (**+ Add card**).
3. In the same **Pages** menu, tap **Page 1**, **Page 2** and so on to go to a page (the page you are on has a tick). **Remove this page** asks "Remove this page and its N cards?" first. Tap **Remove** to confirm.
4. Outside edit mode, **swipe left or right** to change page. Small dots above the dock show which page you are on. With only one page there are no dots and nothing changes.
5. Pressing **Home** while you are already on the home screen takes you back to page 1.
- You cannot swipe pages while editing (use the **Pages** menu). You cannot move a card from one page to another: remove it and add it again.
- Widgets: the limit of 4 widgets counts all pages together. A widget on a page you are not looking at stays in place.
- Swipes never start on a widget card, so widgets that scroll keep working.

### Settings → Home screen options
In Song Home Settings, under Home screen, tap **Open** next to **Home screen options** ("Pages, gestures, dock, app list, lock"). It has four sections:
- **Gestures** (all off at first)
  - **Swipe up for all apps:** swipe up (about 1.5 cm or more, mostly straight up) on the home screen to open the app list.
  - **Double-tap to dim:** double-tap an empty spot to darken Song Home. Tap once more to undo. It only darkens Song Home's own screen: it does not touch the car's brightness. Leaving Home or pressing Home also undoes it.
  - **Long-press a card for quick options:** a small menu with Edit home screen, Style, Edit apps (shortcut cards), Edit places (Destinations cards) and Remove card (it asks "Remove this card?" first). Long-press on empty space or on the dock still goes straight to edit mode.
- **Dock**
  - **App slots:** 4, 5, 6 (the normal size), 7 or 8. Choosing fewer hides the extra apps but does not delete them; raise the number again and they return.
  - **Show app names:** names under the dock icons. The two fixed buttons are named **All apps** and **Song Home**.
  - **Dock position (portrait):** **Bottom** (normal) or **Left side**, a column on the driver's side. In landscape the dock is always at the bottom.
- **App list**
  - **Sort:** **A–Z** (normal) or **Most used** (counts only apps you start from Song Home).
  - **Hidden apps (N) → Manage:** shows the apps you hid, with a **Show** button for each.
  - **Clear launch counts → Clear.**
- **Lock** (see below)

### The app list: search, hide, folders
Open the app list with the grid button in the dock (or the swipe-up gesture).
- **Search apps** at the top: tap it and type. It only opens the keyboard when you tap it. "No apps found" appears if nothing matches.
- **Press and hold an app** for a menu: **Hide from list** and **Add to folder…**. To take an app out of a folder, open the folder (tap it) and press and hold the app there → **Remove from folder**. (An app that is in a folder is not in the main list; it still shows when you search for it.)
- **Hidden apps** are hidden from the app list only. Cards, the dock and the app picker can still use them. To bring one back: Settings → Home screen options → App list → **Hidden apps → Manage → Show**.
- **Folders:** **Add to folder…** then **New folder…** (name it, or keep "Folder") or pick an existing folder. A folder shows a small picture of its apps. Tap it to open a panel with its apps. Press and hold a folder for **Rename** or **Delete folder** ("Delete this folder? Its apps go back to the list."). You can have up to 20 folders with up to 12 apps each, one level only.
- **Folders on cards and in the dock:** when you choose apps for a shortcuts card (**Edit apps**) or the dock (**+**), folders are listed first under **Folders**. A folder you pick shows as a folder tile and opens its panel when tapped.

### Lock layout and PIN
Handy so that nobody (and no accidental long-press) changes your home screen.
- **Lock layout** (Settings → Home screen options → Lock) stops edit mode and the long-press menus, and the app list's press-and-hold changes. If you try, a note says "Layout is locked — unlock it in Song Home settings" (at most once every 10 seconds).
- Swiping pages, the gestures you switched on, and starting apps all keep working.
- **Settings and "Use BYD home screen" always work, locked or not, and never ask for a PIN.** The lock and the PIN can never trap you on Song Home.
- **Set PIN…** adds a 4-digit PIN. Type it twice ("New PIN", "Repeat PIN"). From then on the **Lock** section of Home screen options is greyed out until you tap **Unlock settings** and type the PIN. The PIN protects only that section. It is stored scrambled (salted and hashed), never as digits. **Change PIN…** and **Remove PIN** are there once a PIN is set.
- After 5 wrong tries in a row, Song Home says "Too many tries — wait 30 seconds".

### If you forget the PIN
1. Open Song Home Settings, then Home screen options, scroll down to **Lock** and tap **Unlock settings**.
2. In the box, tap **Forgot PIN?**.
3. **Press and hold "Hold for 10 seconds to clear the PIN"** for ten seconds without lifting your finger. A box asks "Clear the PIN and unlock the layout?" Tap **Clear**. It says "PIN cleared — layout unlocked". The PIN is gone, the layout is unlocked, and valet mode is switched off.
That is the way to recover a forgotten PIN, and it needs no root. (Below the hold button the box also shows, labelled "works only with root", the command `pm enable app.songhome.launcher/.PinReset`, which asks Song Home to clear the PIN the next time it starts. It only works if the shell you use is allowed to turn that switch on. It is refused on a plain Android 10 shell, and the car's Remote ADB Shell may or may not allow it, so do not rely on it.)
- **Very last resort:** `pm clear app.songhome.launcher` in Remote ADB Shell erases **all** Song Home settings, layouts, folders and the wallpaper setting, and the PIN with them. Use it only if nothing else works.

### Installing over v0.5
v0.6 installs over v0.5 without uninstalling (`pm install -r`, section 5). It keeps your layout, wallpaper, styles and settings and does not change any of those files when it starts. (Checked on the test emulator: every file was identical before and after the update, the home screen looked the same, and no page or folder file was created.) It is signed with the same key as v0.1 to v0.5. After the update, if Song Home is not the home screen, run the first command in section 6 again.
**Going back to v0.5:** v0.5 shows page 1 only, ignores folders and the new settings (folder tiles on cards simply do not show), and its cleanup of unused widgets **removes the widgets that were on extra pages**. Take a note of those widget cards first, or remove the extra pages yourself before going back.

## 2d. What v0.5 added (still true): your style

**Nothing changes by itself.** After the update your home screen looks exactly as it did in v0.4. Every new look below is something you switch on yourself, and **Reset style** takes you back.

### Settings → Look → Style
In Song Home Settings, under Look, tap **Open** next to **Style**. The screen has these sections:

- **Cards**
  - **Corner roundness:** Square, Small, Medium (the normal look) or Large.
  - **Border glow:** a thin glowing line in your accent colour around every card.
  - **Shadow:** a soft shadow under the cards. It shows on cards that are at most 40 % see-through (a very see-through card would look smudged).
- **Text on cards**
  - **Font:** Default, Light, Medium, Condensed, Serif or Mono.
  - **Text size:** Normal, Large or Extra large. Text never leaves its card.
- **App icons**
  - **Icon size:** Small, Medium or Large (on shortcuts cards).
  - **Icon shape:** Original, Round, Squircle or Square (everywhere an app icon shows).
  - **Show app names:** switch the names under the icons off for a cleaner look.
  - **Icon pack:** **Choose** an installed icon pack (see below).
- **Slideshow:** **Slideshow interval** (1 min, 5 min, 15 min or 1 hour). It appears once a slideshow is the wallpaper.
- **Day and night:** **Change look at sunset**, a **Night picture** and a **Night accent colour** (see below).
- **Reset style** at the bottom (see below).

### Changing one card
Press and hold on the home screen. Every card now has a **Style** button in its top-left corner. Tap it to choose, for that card only:
- **Colour:** ten dark colours (Default, Accent, Navy, Teal, Green, Plum, Wine, Brown, Graphite, Black). Text stays easy to read on all of them.
- **See-through:** keep it the same as the other cards, or set this card's own amount.
- **Clock style** (clock cards): Digital, Analog or Flip.
- **Second time zone** (clock cards): None, or a city: Mecca, Dubai, Cairo, Istanbul, London, Paris, New York, Los Angeles, Beijing or Tokyo. The clock shows a line such as "London 11:20 PM", and adds "(+1 day)" or "(−1 day)" when the date differs.

Tap **Save**. The change belongs to that card in that screen direction (landscape or portrait), like the card's position.

### Icon packs
1. Install an icon pack from the Play Store. Pick one that says it supports **Nova Launcher** or **ADW Launcher**.
2. In Style, under App icons, tap **Choose** next to **Icon pack** and pick it. **None (app icons)** goes back to the normal icons.
3. Apps the pack does not cover keep their own icon. If the pack is later uninstalled, Song Home says "Icon pack not installed — using app icons" and shows the normal icons.

### Moving backgrounds and slideshow
In Settings, tap **Choose wallpaper**. At the top of the list are:
- **Moving gradient**, **Starfield** and **Aurora** (marked "Animated"). They are drawn by Song Home, need no files, and stop when Home is not on screen. If the screen ever feels slow, pick a picture instead.
- **Slideshow from a folder…:** choose a folder from the stick or the head unit. Song Home copies up to 30 pictures (it shows "Copying 3 of 12…"), so **the stick can be removed afterwards**. Under Style → **Slideshow interval** pick 1 min, 5 min, 15 min or 1 hour. Pictures fade into each other. You need at least two usable pictures.

Choosing a picture, a video, a moving background or a slideshow replaces the previous wallpaper: only one is kept.

### Day and night
Turn on **Change look at sunset** in Style. After sunset in Amman (shown on the screen, for example "Today in Amman: sunrise 7:33 AM, sunset 5:36 PM") Song Home can show a **Night picture** instead of your wallpaper, and a **Night accent colour** instead of your accent. At sunrise it goes back. The screen rebuilds quietly; it never changes while you are editing. **Remove** takes the night picture away; **Same as day** keeps your accent at night. This uses the clock and Amman only: no location permission.

### Reset style
**Reset style** (bottom of Style) asks first, then puts card corners, glow, shadow, fonts, text size, icon settings and day/night back to the original look. It keeps your wallpaper, layouts, transparency and single-card colours.

### Installing over v0.4 (v0.5)
v0.5 installs over v0.4 without uninstalling. It keeps your layout, wallpaper, accent colour, transparency and settings, and does not change any of those files when it starts (checked on the test emulator: every file was identical before and after the update, and the home screen looked the same). It is signed with the same key as v0.1 to v0.4. After the update, if Song Home is not the home screen, run the first command in section 6 again. If you go back to v0.4, it ignores the new settings: a moving background or slideshow shows the plain background there, and card styles are simply not applied.

## 2a. What v0.4 added (still true): live cards

Your layout stays as it is, and new cards appear only when you add them. Two things change by themselves after the update: clock cards show the Hijri date (switch it off in Settings → Look), and a big music card gets the richer look (section 2b). All new cards start from edit mode: press and hold on the home screen, then tap **+ Add card**. The menu now lists: Clock, Music, Shortcuts, **Widget**, **Destinations**, **Prayer times**.

### Widget card
Shows a widget from another app (for example Google Maps traffic, a weather widget, or one of BYD's) on your home screen.
1. Edit mode, **+ Add card**, **Widget**. A list called "Choose a widget" appears. Pick one.
2. The first time, Android may ask whether Song Home may show widgets. On the car, BYD can block that question. Song Home then shows its own box: **Allow Song Home to show widgets**. It has the command to run. Tap **Copy**, paste it into Remote ADB Shell (on a computer, put `adb shell` in front), run it once, then add the widget again:
   `appwidget grantbind --package app.songhome.launcher`
   (**Ask Android** tries Android's own question instead. The same command is also in Song Home Settings, under **Widgets**, with a **Copy** button.)
3. Some widgets ask you to set them up first (for example to choose a city). That screen opens by itself.
4. A new widget card is 2 by 2. Drag its corner handle to resize it. In edit mode the widget does not react to touches, so you cannot press it by accident.
- At most 4 widgets. At the limit it says "Up to 4 widgets — remove one first".
- Some widgets are made only for BYD's own home screen and may not show properly. If a widget fails it shows "This widget can't be shown" and Song Home carries on as normal. If the app is removed, the card says "Widget unavailable — remove it in edit mode".
- In safe mode (the red banner) widgets are paused: "Widgets are paused in safe mode". Tap the banner to bring them back.
- Some widgets do not resize to fit a small card (a clock widget can look cut off). Make the card bigger or pick another widget.

### Destinations card
Up to four saved places, each one tap away from starting navigation.
1. Edit mode, **+ Add card**, **Destinations**. Tap **Edit places** on the card.
2. For each place: pick an icon, type a name (for example Home), type an address, a place name, or coordinates as `latitude,longitude`, and choose **Google Maps** or **Waze**. Tap **Save**.
3. On the home screen, tap a place to start navigating there.
- If the app you chose is not installed, Song Home tries any other map app on the car. If there is none, it says "Google Maps isn't installed" or "Waze isn't installed". It never opens a web page.
- A new Destinations card is 2 wide and 1 tall. Make it wider or taller to give the places more room. An empty card says "No destinations yet. Long-press, then Edit places."

### Prayer times card (Amman)
Shows today's prayer times for Amman (Fajr, Sunrise, Dhuhr, Asr, Maghrib, Isha), the next prayer, and how long until it ("in 1 h 05 min"). After Isha it shows tomorrow's Fajr.
- The times are **calculated** by the card on the head unit (no internet needed) with Jordan's angles (18° for Fajr and Isha, Asr by the standard method). The card header reads "Prayer times · Amman · calculated". **They are not the official call to prayer. If they differ from the Awqaf timetable or the mosque, follow the official time.** Please compare them on the car (section 10) so the difference can be corrected in a later version.
- The times are shown in the car's own time zone, the same as the clock card. If the car's time zone is wrong the times will look wrong, but the countdown stays right.

### Hijri date on the clock
The clock card now shows the Hijri date under the date (for example "11 Rajab 1448 AH") when the card is at least 2 rows tall.
- In Settings, under Look: **Hijri date on the clock** switches it off. **Hijri date adjustment** (−1, 0, +1) moves it a day, for when the date differs from Jordan's official calendar.

### A bigger music card
On a big music card (about 560 wide and 220 tall, in dp, or larger) you get a richer look: bigger buttons, a progress bar with the time played, and the name of the app that is playing. Smaller cards look exactly as before. The progress bar needs the music app to report its position; if it does not, only the buttons show.

### Installing over v0.3.1 (v0.4)
v0.4 installs over v0.3.1 without uninstalling. It keeps your layout, wallpaper, accent colour, transparency and settings. Your layout files are not changed until you edit the home screen. The first time you edit, Song Home keeps a copy of the old file next to it (`layout-landscape.json.pre-v0.4` and `layout-portrait.json.pre-v0.4`) in case you ever go back to v0.3.1. Song Home never reads those copies by itself. It is signed with the same key as v0.1 to v0.3.1. After the update, if Song Home is not the home screen, run the first command in section 6 again.

## 3. What v0.3.1 added (still true)

v0.3.1 fixes the things the first test in the car found.

### One "Song Home" icon, always there
- BYD's app list now has **one** icon called **Song Home**. It never disappears, even after Song Home has switched itself off.
- Song Home is switched on: tapping the icon opens the Song Home home screen.
- Song Home is switched off or not chosen as home (it handed back to BYD, or you tapped **Use BYD home screen**): tapping the icon opens **Song Home Settings**, with the **Use Song Home** button.
- The old second icon, "Song Home Settings", is gone. BYD's list may need a moment (or a restart of the screen) before it stops showing it.
- Song Home Settings now always opens as Settings. (Before, that icon could bring the home screen forward instead.)
- BYD's own Home button opens BYD's home screen and ignores Android's choice, unless you turn on **Home button opens Song Home** (v0.9, off by default). Without it, open Song Home from its icon in BYD's app list.

### A Song Home settings button in the dock
- At the end of the dock, after the "All apps" grid, there is a new rounded-square button with sliders on it, like "All apps". It opens **Song Home Settings**.
- It cannot be removed and does not use one of the six app places in the dock.
- It is a sliders icon, not a gear, so you will not mix it up with BYD's own Settings icon.
- BYD's own Settings can be a normal dock app. On a **fresh install** it is added to the default dock if the car has it (`com.byd.carsettings`, or `com.byd.systemsettings` if not). If you already have a saved dock, Song Home does not change it: add BYD Settings yourself in edit mode (tap **+** in the dock).

### A proper app icon
A navy square with a soft blue glow and a white house over a curved road. It is used for the app and for the "Song Home" icon.

### Commands you can copy when BYD blocks a screen
BYD blocks two Android screens (the home-screen chooser and the music-access list). Song Home cannot tell when that has happened, so Settings now shows the fix next to each one:
- **Home screen:** when Settings shows **Use Song Home** (Song Home is switched off, not chosen as home, or the check failed), under it you see: "If BYD blocks the home screen list: tap Use Song Home, then run this in Remote ADB Shell (on a computer, put adb shell in front):", then the command and a **Copy** button.
- **Music access:** when music access is not allowed, under it you see: "If BYD blocks this screen, run this in Remote ADB Shell (on a computer, put adb shell in front):", then the command and a **Copy** button.
- Tap **Copy** and Song Home says "Copied". Paste it into Remote ADB Shell. If copying fails it says "Couldn't copy. Type the command shown." The command is on the screen, so you can also type it.
- The commands are in section 6 and section 7 too.

### "Nothing playing"
When no music is playing, the music card now says **Nothing playing** instead of "Unknown title". If a paused player sends no song name, the play and next buttons still work; with no player at all they are greyed out.

### Installing over v0.3
v0.3.1 installs over v0.3 without uninstalling. It keeps your layout, wallpaper, accent colour, transparency and settings. It is signed with the same key as v0.1 to v0.3. Install it the way section 5 says. After the update, if Song Home is not the home screen, run the first command in section 6 again.

## 3a. What v0.3 added (still true)

### A video that keeps freezing turns itself off
- If Song Home freezes or crashes **while the video is showing**, Song Home remembers that the video was on screen. After it restarts, it counts one "video problem".
- After **two** video problems, Song Home stops playing the video and shows the plain background. Settings then says: "Video couldn't be played — choose another wallpaper". The cards keep working as normal.
- Only a **real freeze or crash** counts. **Switching the car off normally does not count**, and neither does the head unit going to sleep, the system closing Song Home to save memory, or installing an update. (In a rare case, if the car's clock is wrong when it starts, an old freeze can be counted. The worst that does is turn the video off; it never freezes the screen.)
- Choosing a new wallpaper (a video, a picture, or **Default wallpaper**) clears the count and Song Home tries again. A video that plays fine for a few seconds does **not** clear the count; only choosing a wallpaper does.

### The short wait after the car is switched off abruptly
- After the car was switched off (or Song Home was stopped suddenly) in the middle of the video, Song Home checks whether that was a freeze. It waits **about 2 seconds** to be sure.
- So on the next start the plain background shows for **about 2 seconds** and then the video begins. This is normal. After a normal start-up, with no abrupt shutdown, there is no extra wait.

### Cut-short video files are refused
- If a video file is cut short (for example, a copy that stopped half way), Song Home now notices when you choose it. It says "This video can't be read." and keeps your current wallpaper.
- Good files are not affected. Videos from phones, cameras and common video tools all pass.

### New switch: Smoother video (uses less power)
- In Song Home Settings, under Look, there is a switch called **Smoother video (uses less power)**. It only appears when your wallpaper is a video. It is **off** by default.
- **Try it if the video stutters on the car.** It plays the video in a different way that can be lighter on the head unit.
- The change takes effect the **next time** the home screen starts (for example after you open an app and come back, or after a restart). It never interrupts a video that is playing now.
- If it makes things worse, switch it off again.

### Installing over v0.2 (v0.3)
v0.3 installed over v0.2 without uninstalling. It keeps your layout, wallpaper, accent colour and transparency. The new switch starts off. It is signed with the same key as v0.1 and v0.2, so the car accepts it as an update (see section 5).

## 3b. What v0.2 added (still true)

### Video wallpaper
You can now use a short video as the background of the home screen. It plays quietly, over and over, behind the cards.

**How to choose one**
1. Put the video on a USB stick, in the main folder or one folder down. Videos in the head unit's own Pictures folder also work.
2. The file must end in `.mp4`.
3. Open Song Home Settings, tap **Choose wallpaper**, and tap the video. Videos have a small "Video" tag.

**What the video must be like**
- **Format:** `.mp4`, and the head unit has to be able to play it.
- **Size:** at most 1920×1080. A portrait video (1080×1920) is fine too.
- **Speed:** at most 30 frames per second (fps).
- **File size:** at most 200 MB.
- **Length:** at least 1 second.

If a video does not fit, Song Home keeps your current wallpaper and tells you why. These are the exact messages:
- "This video can't be read."
- "Video is larger than 1920×1080."
- "Video is faster than 30 fps."
- "Video file is larger than 200 MB."
- "Video is shorter than 1 second."
- "This head unit can't play this video format."

**Tips**
- **Choose a video with no sound.** The video is always muted. A video that has a sound track still works, but a silent one is the safest choice, because it cannot get in the way of your radio or music. (Please check this on the car; see "Please check on the car" below.)
- Short loops of 10 to 30 seconds are enough. Smaller files start faster.
- The picture is cropped to fill the screen, not stretched.

**When the video plays**
- It plays only while the home screen is on the screen.
- When you open an app, the video stops and is released. When you come back to the home screen it starts again **from the beginning**.
- It does not play in safe mode (see section 9). Tap the safe mode banner and it starts.
- It does not start until the screen has checked that all is well after start-up. This takes a moment.

**If the video does not work**
- If the video cannot be played, Song Home shows the plain background instead. The cards keep working as normal.
- If it fails twice in a row, Song Home stops trying. Settings then shows: "Video couldn't be played — choose another wallpaper".
- Picking a new video (or a picture) clears this and Song Home tries again. **Default wallpaper** also works.
- A video that plays fine for a few seconds and then stops counts as working, so it is tried again the next time. (v0.3 adds one more rule: a video that is on screen when Song Home freezes or crashes counts too. See section 3.)

Choosing a picture later replaces the video, and choosing a video replaces the picture. Only one wallpaper is kept.

### Card transparency
In Song Home Settings, under Look, there is a **Card transparency** slider. It goes from 0% (solid cards) to 90% (almost see-through). The starting value is 25%. It changes the card backgrounds and the dock bar only. Text, icons and buttons always stay solid so they stay easy to read. The setting is saved when you let go of the slider. It looks best with a video or a picture behind the cards.

### Layouts: Classic and Frame
1. Press and hold on the home screen to start editing.
2. Tap **Layouts** at the top. It offers **Classic** and **Frame**.
   - **Classic** is the original layout: clock, music and shortcuts.
   - **Frame** puts a clock and a shortcuts card on the left, and a music card and a shortcuts card on the right, with the middle left open so a video wallpaper shows through. In the portrait (tall) orientation Frame is different: a one-row clock across the top, a one-row shortcuts strip under it, and the music card at the bottom, with only one shortcuts card.
3. Song Home asks: "Replace this screen's layout?". Tap **Replace** to go ahead or **Cancel** to keep what you have.

Good to know:
- It only changes the screen you are looking at. Landscape and portrait have separate layouts, so do each one.
- Your dock stays as it is.
- **Replace** removes the cards that are on that screen now, including the apps you chose on its shortcuts cards. The new shortcuts cards start empty: long-press and tap **Edit apps** to fill them.
- After that, everything is still fully editable: move, resize, remove and add cards, and choose the apps on the shortcuts cards, just as before.

### Installing over v0.1
v0.2 installed over v0.1 without uninstalling. It keeps your layouts, wallpaper, accent colour and settings. One thing looks different: after the update the cards and the dock are 25% see-through by default. If you want exactly the v0.1 look, open Settings and set **Card transparency** to 0%. It is signed with the same key as v0.1, so the car accepts it as an update (see section 5).

## 4. Before you start

1. Park the car. Keep it switched ON / Ready.
2. **Make a rescue USB stick first.** You need it if anything goes wrong.
   - Use a USB stick formatted as FAT32 (the usual format for small sticks).
   - On the stick, create an empty file named exactly `RESTORE_BYD_HOME.txt`.
   - Put it in the main folder (the "root"), not inside another folder.
   - Keep the stick in the glovebox.
3. **Switch Kinex off first.** Kinex is the other launcher you have now. Two launchers can confuse the system.
   - Open Kinex, go to Settings, then Default Launcher, and choose BYD's launcher.
   - Or uninstall Kinex: car Settings, then Applications, then Kinex, then Uninstall.

## 5. Install

BYD's File Manager refuses to install home-screen apps ("Fail in installation of desktop apps"). Use the Remote ADB Shell app instead.

1. Copy `SongHome-v0.9.apk` to the main folder of a USB stick and plug it into the car.
2. Open the Remote ADB Shell app and type:
   `cp /storage/*/SongHome-v0.9.apk /data/local/tmp/`
   (The car has two storage places, the stick and the SD card. The `*` finds the file in either one.)
3. Then type:
   `pm install -r /data/local/tmp/SongHome-v0.9.apk`
   It should answer `Success`.
4. If the car asks about Google Play Protect or "unknown sources", allow it for this app only.

**Already have v0.8.1, v0.8, v0.7, v0.6, v0.5, v0.4, v0.3.1, v0.3, v0.2 or v0.1?** Do exactly the same. `pm install -r` updates in place and keeps your layout, wallpaper, accent colour and settings. Do **not** uninstall the old version first: that would erase them. The update uses the same signing key as v0.1 to v0.5. If the car ever says the app cannot be installed because of a different signature, stop: that file did not come from this project.

## 6. Make it your home screen

Remote ADB Shell is the sure way on the car. Type these (on a computer, put `adb shell` in front of each one):

1. `cmd package set-home-activity app.songhome.launcher/.HomeAlias`
2. `pm grant app.songhome.launcher android.permission.READ_EXTERNAL_STORAGE`
3. `cmd notification allow_listener app.songhome.launcher/app.songhome.launcher.media.MediaListenerService`

The first one makes Song Home Android's home screen. The second lets it read the rescue stick. The third lets the music card see what is playing. If Song Home is not home after an update, run the first one again.

**Good to know about BYD's Home button:** by default it opens BYD's own home screen and ignores Android's choice. To make it open Song Home, see section 2 (new in v0.9). Without that, open Song Home from its icon in BYD's app list.

If you prefer the screen: press the Home button, choose **Song Home**, then **Always**. If no list appears, or BYD blocks it, use the commands above. (In Song Home Settings, **Use Song Home** has a **Copy** button for the first command.)

## 7. First run

(Only on a fresh install. If you updated from an older version this is already done.)

1. Song Home opens its Settings page and asks for storage permission.
2. Tap **Allow**. Song Home needs this to read the rescue stick.
3. If the prompt does not appear or you dismissed it, open Song Home Settings and tap the **Grant** button next to Storage.
4. If you still cannot grant it, run this in Remote ADB Shell:
   `pm grant app.songhome.launcher android.permission.READ_EXTERNAL_STORAGE`
5. **Music access.** This lets the music card show what is playing.
   - Go to Song Home Settings, find "Music access", tap **Open**, and in the system list switch on **Song Home music card**.
   - If BYD blocks that screen, run in Remote ADB Shell (Settings has a **Copy** button for it):
     `cmd notification allow_listener app.songhome.launcher/app.songhome.launcher.media.MediaListenerService`

## 8. Using it

**Edit mode**
1. Press and hold on the home screen for about half a second to start editing.
2. Drag a card to move it.
3. Drag the handle in the bottom-right corner of a card to resize it.
4. Tap the **x** on a card to remove it.
5. Tap **Pages** to add, remove or switch pages (section 2). Tap **+ Add card** at the top. It offers Clock, Music, Shortcuts, Widget, Destinations and Prayer times. Each card also has a **Style** button (section 2b). If there is no room, it says "No free space — remove or shrink a card".
6. On a shortcuts card, tap **Edit apps** to choose which apps it shows. On a Destinations card, tap **Edit places**.
7. In the dock, tap **+** to add an app, or **x** on an app to remove it.
8. The sliders button and the grid button at the end of the dock stay as they are in edit mode.
9. Tap **Done** when finished. Back or Home also leave edit mode. Changes are saved instantly.

**Wallpaper**
1. Put pictures or videos on a USB stick, in the main folder or one folder down. Files in the head unit's own Pictures folder also work.
2. Pictures must end in `.jpg`, `.jpeg`, `.png` or `.webp`. Videos must end in `.mp4` (see section 3b for the video limits).
3. Open Song Home Settings, tap **Choose wallpaper**, and pick a file, a moving background or a slideshow folder (section 2b).
4. **Default wallpaper** goes back to the plain background.

**Accent colour:** in Settings, under Look, tap a colour (Blue, Teal, Amber, Red or White).

**Card transparency and layouts:** see section 3b.

**App list:** tap the grid icon in the dock to see every app. You can search it, hide apps and make folders (section 2).

**Song Home Settings:** tap the sliders icon at the end of the dock, or the **Song Home** icon in BYD's app list when Song Home is switched off.

## 9. Safety features

Song Home is built so that a freeze should never trap you.

- **Watchdog.** A second small process watches Song Home. While Song Home is starting, it waits up to 15 seconds. After that, if Song Home stops responding for 5 seconds, it is restarted.
- **Safe mode banner.** After one problem in the last 10 minutes, a red banner appears at the top. It says: "Safe mode: Song Home recovered from a problem. Tap to return to normal." In safe mode your wallpaper is hidden and a video does not play. Tap the banner to clear the problem record and bring everything back (the video starts then). If a second problem happened meanwhile, the BYD home screen returns instead.
- **Automatic switch back to BYD.** After 2 problems within 10 minutes, Song Home switches itself off and the BYD home screen returns. A notification tells you why.
- **USB rescue file.** Plug in the stick with `RESTORE_BYD_HOME.txt`. Song Home switches itself off and BYD returns. If BYD's home screen does not come back within a few seconds, restart the screen with the stick still plugged in. This only works once storage permission is granted (section 7).
- **"Use BYD home screen" button.** In Song Home Settings. Open Settings from the sliders button in the dock. When Song Home is switched off, the **Song Home** icon in BYD's app list opens Settings.
- **Last resort, from a phone (optional).** This only works if you set it up in advance, while the car screen still works:
  1. Leave the car's "Wireless adb debug switch" ON. You have already turned it on.
  2. Connect the phone to the same Wi-Fi or hotspot as the car.
  3. In an ADB app on the phone, connect to the car's IP address on port 5555.
  4. Run: `pm disable-user --user 0 app.songhome.launcher`
  To undo it later: `pm enable app.songhome.launcher`

**Getting Song Home back after a switch-back:** open Song Home Settings and tap **Use Song Home**, then choose Song Home. This clears the old problem record by itself.
- If the rescue stick is still plugged in, it refuses and says "Remove RESTORE_BYD_HOME.txt from the USB drive first". Unplug the stick first.
- **Use Song Home** is the only way back from the car screen: after a switch-back, the Home-button chooser does not list Song Home. (With ADB from a phone, tap **Clear** next to Safety log in Settings first; otherwise it switches back again, because the problems are still recent.)

## 10. First-install checklist (do it parked)

Tick each box.

- [ ] The Song Home home screen appears.
- [ ] Rotate the screen both ways. Both look right.
- [ ] Shift into Reverse. **The reverse camera must still take over the screen.** If it does not, switch back to BYD immediately and report it.
- [ ] Settings, **Use BYD home screen** works. Then **Use Song Home** brings Song Home back. While it is switched off, the **Song Home** icon in BYD's app list opens Settings.
- [ ] Plug in the rescue stick. The BYD home screen returns. Then remove the stick, open Settings and tap **Use Song Home**.
- [ ] Open and close an app from a shortcut card, and from the dock.

### Please check on the car (new in v0.9)
- Press BYD's Home button from Maps, from the app list and from a call: Song Home should come forward only from BYD's home screen. Note how long it takes.
- Reverse camera and calls while BYD's home screen is in front.
- Whether BYD lets `settings put secure` run in Remote ADB Shell, and whether it already lists accessibility services.
- Whether BYD's own accessibility screen is blocked (the Settings button).

### Please check on the car (v0.8)

These could only be tried on an emulator, so please look at them and report what you see.

- [ ] **USB folder.** Does **Themes and backup** show your USB stick (the name above the buttons)? Does saving a theme work, and do you find the file in `Android/data/app.songhome.launcher/files` on the stick?
- [ ] **Does a backup survive uninstall?** Back up, then uninstall Song Home and look at the stick. If the file is gone, copy it back from a computer into the top of the stick or a `SongHome` folder (and grant storage again after the reinstall).
- [ ] **Speed.** How long does a theme with a video take to save and to apply from the stick?
- [ ] **Arabic text.** Does Arabic show with joined letters, the right way round, and not cut off on the head unit? Do the cards, dock and music controls stay in the same places?
- [ ] **BYD's split or floating windows.** Does Song Home look right in Arabic inside them?
- [ ] **Restore.** After a restore, is your home screen as you left it (apart from widgets)?
- [ ] **Unchanged after the update.** After updating from v0.7, is your home screen exactly the same, in English?

### Still to check from v0.7

These could only be tried on an emulator, so please look at them and report what you see.

- [ ] **Call.** Tap a favourite person set to Call. Does BYD's phone app open with the number typed? Is it the number you expect?
- [ ] **WhatsApp.** If WhatsApp is on the car, does a WhatsApp person open the right chat? If it is not installed, do you see "WhatsApp isn't installed"?
- [ ] **Timer beep.** Start a 1-minute timer (Custom) and stay on Song Home. Can you hear the three beeps over the radio or navigation voice? Is the volume right? Does it stay silent when you are in another app?
- [ ] **Arabic.** Does the Arabic proverb on Quote of the day read correctly, right to left, with joined letters?
- [ ] **Photo frame.** Copy a folder from the USB stick. Does it change pictures smoothly, with no slow-down, over a long drive?
- [ ] **Idle clock.** Set 1 minute. Does the clock appear and does a touch wake it? Does it ever stay over a phone call or BYD's voice assistant?
- [ ] **Valet mode.** With a PIN set, switch valet on. Are the right cards and apps hidden? Does BYD's own launcher stay unaffected? Does turning it off ask for the PIN, and does the 10-second hold on **Forgot PIN?** clear it?
- [ ] **Real music apps.** Do your music apps show in the picker, and does a tap open them?
- [ ] **Unchanged after the update.** After updating from v0.6, is your home screen exactly the same as before?

### Still to check from v0.6

These could only be tried on an emulator, with a mouse-like touch and a slow processor, so please look at them and report what you see.

- [ ] **Swiping between pages.** Add a second page. Does a swipe feel natural on the car's touch panel? Does it ever change page by accident while you tap a card, or fail when you mean it?
- [ ] **Swipe up for all apps** and **Double-tap to dim.** Are they easy to do, and do they never trigger by accident while driving? Does the dim layer feel right at night?
- [ ] **The keyboard.** Does the app list's **Search apps** open BYD's keyboard when you tap it, and can you type?
- [ ] **Dock with 8 apps and names.** Do the icons and names fit and look right on the car's screen? Try **Left side** in portrait if you use it.
- [ ] **Lock and PIN.** Lock the layout: does a long-press now say "Layout is locked…"? Set a PIN, then check **Settings → Use BYD home screen** works without asking for it.
- [ ] **Forgotten PIN.** Try **Forgot PIN?** and hold the button for 10 seconds. Does it clear the PIN? Also tell me whether `pm enable app.songhome.launcher/.PinReset` works from the car's Remote ADB Shell.
- [ ] **Folders.** Make a folder, put it on a shortcuts card and in the dock. Does tapping it open the panel?
- [ ] **Unchanged after the update.** After updating from v0.5, is your home screen exactly the same as before?

### Still to check from v0.5

These could only be tried on an emulator (software only, no real icon packs, no real USB stick, a much slower processor), so please look at them and report what you see.

- [ ] **Icon packs.** Install an icon pack that supports Nova or ADW (write down which one you tried). Choose it in Style. Do the icons change in the dock, the app list and on shortcuts cards? Does Home stay quick? Does **None (app icons)** bring the normal icons back?
- [ ] **Shadow and glow.** Turn on Shadow and Border glow. Do they look good on the car's screen, in daylight and at night?
- [ ] **Moving backgrounds.** Try Moving gradient, Starfield and Aurora. Are they smooth, and does the car stay responsive (tap an app, open the app list, rotate)? If one is jerky, tell me which and use a picture instead. Does the screen look right when you switch to reverse and back?
- [ ] **Slideshow from a real USB stick.** Choose a folder on the stick. Does the "Copying…" count finish? Remove the stick: do the pictures keep changing and fading at the interval you chose?
- [ ] **Night look.** Turn on **Change look at sunset** with a night picture or a night accent colour. After sunset, does the look switch by itself? Does it switch back after sunrise? (The car's clock must be right; the day/night switch uses Amman time whatever time zone the car is set to.)
- [ ] **Fonts.** Try Condensed and Serif. If they look just like Default, BYD may have removed them on the car; that is fine, but please say so.
- [ ] **Clock faces and second time zone.** Try Analog and Flip, and a second city.
- [ ] **Unchanged after the update.** After updating from v0.4, is your home screen exactly the same as before?

### Still to check from v0.4

These could only be tried on an emulator (which has no real music player, no Google Maps, no BYD widgets), so please look at them and report what you see.

- [ ] **Widget permission.** Add a widget. If a box titled "Allow Song Home to show widgets" appears, run the command with **Copy** in Remote ADB Shell, then add the widget again. Does `appwidget grantbind` work on the car without errors?
- [ ] **Google Maps traffic widget.** Add "Traffic nearby" (or the Maps search widget). Does it show live? Does tapping it open Maps?
- [ ] **ArabiaWeather and BYD widgets.** Try ArabiaWeather, BYD weather, BYD media and BYD music. Which show properly? (BYD's may be built for BYD's own home screen only; if one shows "This widget can't be shown", that is expected.) Does anything slow the screen down or crash it?
- [ ] **Widgets after a restart.** Switch the car off and on. Do the widgets come back? Remove one in edit mode: does it disappear for good?
- [ ] **Navigation.** Save a place with Google Maps and one with Waze (try a street address, a place name and `lat,lng`). Does each tap start navigation? If you try a place whose app is not installed, do you get the message and no crash?
- [ ] **Prayer times.** Compare the six times with the official Awqaf timetable for today and write down the difference for each prayer (for example "Fajr 2 min early, Isha right"). A steady difference can be fixed in a later version. Also check the car's time zone is Amman.
- [ ] **Hijri date.** Does the date under the clock match Jordan's official calendar today? If it is a day off, use the adjustment (−1 or +1).
- [ ] **Music card.** Make the music card large (about 560 by 220 dp or more; for example 4 columns wide and 2 rows tall in landscape). Play something in BYD's music app. Do you see the album art, the progress bar moving, the time, and the app name?
- [ ] **Unchanged after the update.** After updating from v0.3.1, is your home screen the same as before, apart from the two expected changes: the Hijri line on clock cards (switchable in Settings → Look) and the richer look on big music cards?

### Still to check from v0.3.1

These could only be tried on an emulator, not on the car, so please look at them and report what you see.

- [ ] **The icon.** In BYD's app list there is one **Song Home** icon with the navy square and white house. Does BYD's list draw it correctly (not cut off, not a plain white square)? The old "Song Home Settings" icon should be gone. If it is still there after an update, restart the screen and look again.
- [ ] **Icon after the update.** After updating from v0.3, does the list show the new icon (and not the old one)?
- [ ] **Tap the icon.** With Song Home on, it opens Song Home. Tap **Use BYD home screen** in Settings, then tap the icon: it opens Song Home Settings.
- [ ] **The sliders button.** Tap it in the dock: Settings opens. Press Home or go to another app, come back and tap it again: Settings opens again. Check this in portrait (tall) too: the dock buttons must still fit and be easy to tap.
- [ ] **BYD Settings in the dock.** On a fresh install BYD's own Settings app icon (whatever it looks like) is in the dock (it does not appear if you update and already had a saved dock).
- [ ] **Copy buttons.** Tap **Copy** and paste into Remote ADB Shell. The command should run without errors. Does BYD show a message when you copy?
- [ ] **Music card.** With nothing playing it says "Nothing playing".

### Still to check from v0.3

- [ ] **Smoother video switch.** In Settings, turn on **Smoother video (uses less power)**, then leave and come back to the home screen. Does the video play more smoothly than before? Does it look right (cropped to fill the screen, in the right place, no black box or flicker when it starts)? In particular, watch the very first picture: it should appear in full, not as a tiny dot that jumps to full size.
- [ ] **Leave and come back many times, with the switch on.** With **Smoother video** on, open an app and come back to the home screen about 10 times in a row. The video should come back every time, and the system should not show any error or stutter. (If you can read the system log, look for errors from the video decoder, "codec" errors. If you cannot, just note whether the video ever fails to come back.)
- [ ] **Switch the car off with the video playing.** Do this twice in a row. After switching on again the video should come back (after about 2 seconds, see section 3), and Settings must **not** show "Video couldn't be played". Switching off normally does not turn the video off.
- [ ] **Smoothness, switch off and on.** Compare the video with the switch off and with the switch on, and tell us which looks better on the car.

### Still to check from v0.2

- [ ] **Smooth video.** Choose a 1920×1080, 30 fps video. Does it play smoothly, without stutter, and without making the screen sluggish? If it stutters, try a smaller video (1280×720).
- [ ] **Radio and music keep playing.** Start the radio or music. Then choose a video **with sound** as the wallpaper and go to the home screen. The radio or music must not stop, pause or get quieter. (A silent video is the safe choice either way.)
- [ ] **Video after a cold start.** Switch the car off, wait until the head unit is asleep, then switch it on and watch the home screen. The video should start. A video has up to about 10 seconds to start (about 5 seconds to load, then about 5 seconds to show its first picture); on a slow start it may give up and show the plain background. If so, it is tried again the next time you come to the home screen. Two failures in a row make Song Home stop trying (Settings shows the message).
- [ ] **Rescue file still works.** Plug in the stick with `RESTORE_BYD_HOME.txt` while a video is playing. The BYD home screen must return.
- [ ] **Reverse camera.** Shift into Reverse with a video playing. The reverse camera must still take over the screen.

## 11. Uninstall / go back to stock

0. **If you made a backup, unplug the USB stick first, or use a computer to copy the backup file into a folder named `SongHome` on the stick.** Uninstalling deletes Song Home's own folder on a plugged-in stick. Updating never does.
1. Open Song Home Settings and tap **Use BYD home screen**.
2. Go to car Settings, then Applications, then Song Home, then Uninstall.
3. After a later reinstall, grant the storage permission again before you restore a backup that is at the top of the stick or in `SongHome` (Settings → Storage permission → Grant, or the `pm grant` command in section 2).

## 12. Known limits

- The first start after install or reboot may take a few seconds.
- A short stall of the whole system is tolerated. A true freeze of Song Home is restarted (after up to 15 seconds while starting, 5 seconds after that).
- The watchdog checks that Song Home's main thread responds. It does not check graphics drawing.
- The rescue file only works after storage permission is granted.
- To install an update over this one, it must be signed with the same key. Only use APKs from this project.
- A video's size, speed and format are checked when you choose it. A file that passes the check can still fail while playing (for example, if it is damaged near the end). Then Song Home shows the plain background and may try again later.
- On the test emulator (software only) a 1920×1080 video looked jerky. The car's hardware decoder should be fine, but this has not been tried on the car. If it stutters on the car, try the **Smoother video** switch (section 3).
- A freeze that Song Home's watchdog does not see, or a power cut at the same moment as a freeze, may not be counted as a video problem. In that case the video is simply tried again.
- If the car is switched off abruptly and Song Home's record of the freeze takes more than about 2.5 seconds to write, that video problem may be missed. The video then plays again.
- Only one wallpaper is kept. Choosing a new one replaces the old one.
- Card transparency applies to every card and the dock at once.
- The **Copy** buttons only copy the command. Song Home cannot tell whether BYD blocked a screen, so the commands are shown whenever they could be needed.
- BYD's own Home button opens BYD's home screen unless **Home button opens Song Home** is switched on and working (v0.9; see section 2). Otherwise use the **Song Home** icon in BYD's app list.
- A theme or backup file larger than 320 MB is refused. Files are only read from the app folder on the stick, the top of the stick and a `SongHome` folder.
- Arabic is for Song Home's own screens; app names and the quotes are shown as they are. Safety texts stay English.
- Prayer times are calculated, not the official announcement, and only for Amman. Hijri dates can differ from Jordan's sighting by a day (use the adjustment).
- Widgets belong to other apps. Song Home cannot make a widget look good or work if the other app was not built for it.
- Destinations can only start navigation in an app that is installed. Maximum four places per card and four widgets per layout.
- Card styles (colour, see-through, clock face, second zone) belong to one card in one screen direction. Fonts and text size apply to card text only; the dock and Settings stay as they are.
- Condensed and Serif use the car's own fonts. If BYD removed them they look like Default.
- Icon packs must support Nova or ADW. Song Home shows the pack's icons as the pack draws them (it does not reshape them) and uses the app's own icon for any app the pack lacks.
- Up to 5 pages per screen direction and 20 folders (12 apps each, one level). Cards cannot be moved between pages. Folder panels show at most 12 apps.
- The layout lock and PIN are for accidents and curious fingers, not a safe: the PIN guards only the Lock section, and a forgotten PIN can be cleared by holding a button for 10 seconds.
- The "Most used" order counts only apps you start from Song Home.
- Going back to v0.6 drops the new personal cards from a page when you next edit it, and valet mode is ignored (see "Installing over v0.6").
- Going back to v0.5 drops widgets that were on extra pages (see "Installing over v0.5").
- A slideshow holds at most 30 pictures (copied smaller if they are big) and needs at least two. Day and night uses Amman's sunrise and sunset only.
