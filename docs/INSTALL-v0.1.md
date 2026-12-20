> **Song Home v0.2 is out. The v0.2 guide (`INSTALL-v0.2.md`) replaces this one.**

# Song Home v0.1: install guide

Song Home is a replacement home screen for the BYD Song Plus EV (DiLink 4).
Read this guide once before you start. Do everything while the car is parked.

## 1. What v0.1 does and does not do

**It does:**
- Shows a home screen made of cards: a clock, a music card, and shortcut cards that open your apps.
- Has a dock (a bar of favourite apps) and an app list with every installed app.
- Has edit mode: move cards, resize them, remove them, add new ones.
- Lets you pick a wallpaper from a USB stick, and an accent colour.
- Protects you from freezes (see section 7).

**It does not (yet):**
- Show vehicle data (speed, battery, doors). This is not in v0.1.
- Have an animated background.
- Replace the instrument cluster (the screen behind the steering wheel). This was dropped on purpose, for safety.

## 2. Before you start

1. Park the car. Keep it switched ON / Ready.
2. **Make a rescue USB stick first.** You need it if anything goes wrong.
   - Use a USB stick formatted as FAT32 (the usual format for small sticks).
   - On the stick, create an empty file named exactly `RESTORE_BYD_HOME.txt`.
   - Put it in the main folder (the "root"), not inside another folder.
   - Keep the stick in the glovebox.
3. **Switch Kinex off first.** Kinex is the other launcher you have now. Two launchers can confuse the system.
   - Open Kinex, go to Settings, then Default Launcher, and choose BYD's launcher.
   - Or uninstall Kinex: car Settings, then Applications, then Kinex, then Uninstall.

## 3. Install

1. Copy `SongHome-v0.1.apk` to the main folder of a USB stick.
2. Plug the stick into the car.
3. Open the BYD File Manager and find the file.
4. Tap the file, then tap Install.
5. If the car asks about Google Play Protect or "unknown sources", allow it for this app only.

## 4. Make it your home screen

1. Press the Home button.
2. A list appears. Choose **Song Home**, then **Always**.
3. If no list appears, it is because another launcher (BYD's or Kinex) is already set as "always". You have two ways to fix it. Use either one.
   - **Option A (on the car screen):** go to Settings, then Apps, then the launcher that is set (BYD's or Kinex), then **Open by default**, then **Clear defaults**. Press Home and choose **Song Home**.
   - **Option B (ADB):** open the Remote ADB Shell app (ADB is a tool that sends commands to the car) and type:
     `cmd package set-home-activity app.songhome.launcher/.HomeAlias`

## 5. First run

1. Song Home opens its Settings page and asks for storage permission.
2. Tap **Allow**. Song Home needs this to read the rescue stick.
3. If the prompt does not appear or you dismissed it, open Song Home Settings and tap the **Grant** button next to Storage.
4. If you still cannot grant it, run this in Remote ADB Shell:
   `pm grant app.songhome.launcher android.permission.READ_EXTERNAL_STORAGE`
5. **Music access.** This lets the music card show what is playing.
   - Go to Song Home Settings, find "Music access", tap **Open**, and in the system list switch on **Song Home music card**.
   - If that screen does not exist, run in Remote ADB Shell:
     `cmd notification allow_listener app.songhome.launcher/app.songhome.launcher.media.MediaListenerService`

## 6. Using it

**Edit mode**
1. Press and hold on the home screen for about half a second to start editing.
2. Drag a card to move it.
3. Drag the handle in the bottom-right corner of a card to resize it.
4. Tap the **x** on a card to remove it.
5. Tap **+ Add card** at the top. It offers Clock, Music and Shortcuts. If there is no room, it says "No free space — remove or shrink a card".
6. On a shortcuts card, tap **Edit apps** to choose which apps it shows.
7. In the dock, tap **+** to add an app, or **x** on an app to remove it.
8. Tap **Done** when finished. Back or Home also leave edit mode. Changes are saved instantly.

**Wallpaper**
1. Put pictures on a USB stick, in the main folder or one folder down. Pictures in the head unit's own Pictures folder also work.
2. Files must end in `.jpg`, `.jpeg`, `.png` or `.webp`.
3. Open Song Home Settings, tap **Choose wallpaper**, and pick a picture.
4. **Default wallpaper** goes back to the plain background.

**Accent colour:** in Settings, under Look, tap a colour (Blue, Teal, Amber, Red or White).

**App list:** tap the grid icon at the end of the dock to see every app.

## 7. Safety features

Song Home is built so that a freeze should never trap you.

- **Watchdog.** A second small process watches Song Home. While Song Home is starting, it waits up to 15 seconds. After that, if Song Home stops responding for 5 seconds, it is restarted.
- **Safe mode banner.** After one problem in the last 10 minutes, a red banner appears at the top. It says: "Safe mode: Song Home recovered from a problem. Tap to return to normal." In safe mode your wallpaper is hidden. Tap the banner to clear the problem record and bring everything back. If a second problem happened meanwhile, the BYD home screen returns instead.
- **Automatic switch back to BYD.** After 2 problems within 10 minutes, Song Home switches itself off and the BYD home screen returns. A notification tells you why.
- **USB rescue file.** Plug in the stick with `RESTORE_BYD_HOME.txt`. Song Home switches itself off and BYD returns. If BYD's home screen does not come back within a few seconds, restart the screen with the stick still plugged in. This only works once storage permission is granted (section 5).
- **"Use BYD home screen" button.** In Song Home Settings. You can also open Settings from the app list; the icon is called "Song Home Settings".
- **Last resort, from a phone (optional).** This only works if you set it up in advance, while the car screen still works:
  1. Leave the car's "Wireless adb debug switch" ON. You have already turned it on.
  2. Connect the phone to the same Wi-Fi or hotspot as the car.
  3. In an ADB app on the phone, connect to the car's IP address on port 5555.
  4. Run: `pm disable-user --user 0 app.songhome.launcher`
  To undo it later: `pm enable app.songhome.launcher`

**Getting Song Home back after a switch-back:** open Song Home Settings and tap **Use Song Home**, then choose Song Home. This clears the old problem record by itself.
- If the rescue stick is still plugged in, it refuses and says "Remove RESTORE_BYD_HOME.txt from the USB drive first". Unplug the stick first.
- **Use Song Home** is the only way back from the car screen: after a switch-back, the Home-button chooser does not list Song Home. (With ADB from a phone, tap **Clear** next to Safety log in Settings first; otherwise it switches back again, because the problems are still recent.)

## 8. First-install checklist (do it parked)

Tick each box.

- [ ] The Song Home home screen appears.
- [ ] Rotate the screen both ways. Both look right.
- [ ] Shift into Reverse. **The reverse camera must still take over the screen.** If it does not, switch back to BYD immediately and report it.
- [ ] Settings, **Use BYD home screen** works. Then **Use Song Home** brings Song Home back.
- [ ] Plug in the rescue stick. The BYD home screen returns. Then remove the stick, open Settings and tap **Use Song Home**.
- [ ] Open and close an app from a shortcut card, and from the dock.

## 9. Uninstall / go back to stock

1. Open Song Home Settings and tap **Use BYD home screen**.
2. Go to car Settings, then Applications, then Song Home, then Uninstall.

## 10. Known limits

- The first start after install or reboot may take a few seconds.
- A short stall of the whole system is tolerated. A true freeze of Song Home is restarted (after up to 15 seconds while starting, 5 seconds after that).
- The watchdog checks that Song Home's main thread responds. It does not check graphics drawing.
- The rescue file only works after storage permission is granted.
- To install an update over this one, it must be signed with the same key. Only use APKs from this project.
