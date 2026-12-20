> **Superseded:** this is the v0.2 guide. The current guide is `docs/INSTALL-v0.3.md`.

# Song Home v0.2: install guide

This guide replaces the v0.1 guide. It keeps everything from v0.1 and adds a section on what is new (section 2).

Song Home is a replacement home screen for the BYD Song Plus EV (DiLink 4).
Read this guide once before you start. Do everything while the car is parked.

## 1. What Song Home does and does not do

**It does:**
- Shows a home screen made of cards: a clock, a music card, and shortcut cards that open your apps.
- Has a dock (a bar of favourite apps) and an app list with every installed app.
- Has edit mode: move cards, resize them, remove them, add new ones.
- Lets you pick a wallpaper from a USB stick (a picture, or new in v0.2, a video), and an accent colour.
- Lets you make the cards see-through, and start from a ready-made layout (new in v0.2).
- Protects you from freezes (see section 8).

**It does not (yet):**
- Show vehicle data (speed, battery, doors). This is not in Song Home yet.
- Replace the instrument cluster (the screen behind the steering wheel). This was dropped on purpose, for safety.

## 2. What's new in v0.2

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
- It does not play in safe mode (see section 8). Tap the safe mode banner and it starts.
- It does not start until the screen has checked that all is well after start-up. This takes a moment.

**If the video does not work**
- If the video cannot be played, Song Home shows the plain background instead. The cards keep working as normal.
- If it fails twice in a row, Song Home stops trying. Settings then shows: "Video couldn't be played — choose another wallpaper".
- Picking a new video (or a picture) clears this and Song Home tries again. **Default wallpaper** also works.
- A video that plays fine for a few seconds and then stops counts as working, so it is tried again the next time.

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
v0.2 installs over v0.1 without uninstalling. It keeps your layouts, wallpaper, accent colour and settings. One thing looks different: after the update the cards and the dock are 25% see-through by default. If you want exactly the v0.1 look, open Settings and set **Card transparency** to 0%. It is signed with the same key as v0.1, so the car accepts it as an update (see section 4).

## 3. Before you start

1. Park the car. Keep it switched ON / Ready.
2. **Make a rescue USB stick first.** You need it if anything goes wrong.
   - Use a USB stick formatted as FAT32 (the usual format for small sticks).
   - On the stick, create an empty file named exactly `RESTORE_BYD_HOME.txt`.
   - Put it in the main folder (the "root"), not inside another folder.
   - Keep the stick in the glovebox.
3. **Switch Kinex off first.** Kinex is the other launcher you have now. Two launchers can confuse the system.
   - Open Kinex, go to Settings, then Default Launcher, and choose BYD's launcher.
   - Or uninstall Kinex: car Settings, then Applications, then Kinex, then Uninstall.

## 4. Install

1. Copy `SongHome-v0.2.apk` to the main folder of a USB stick.
2. Plug the stick into the car.
3. Open the BYD File Manager and find the file.
4. Tap the file, then tap Install.
5. If the car asks about Google Play Protect or "unknown sources", allow it for this app only.

**Already have v0.1?** Do exactly the same. Tap Install and the car offers to update. Do **not** uninstall v0.1 first: that would erase your layout. You also do not need to do section 5 again; Song Home stays your home screen and keeps your layout. The update uses the same signing key as v0.1. If the car ever says the app cannot be installed because of a different signature, stop: that file did not come from this project.

## 5. Make it your home screen

1. Press the Home button.
2. A list appears. Choose **Song Home**, then **Always**.
3. If no list appears, it is because another launcher (BYD's or Kinex) is already set as "always". You have two ways to fix it. Use either one.
   - **Option A (on the car screen):** go to Settings, then Apps, then the launcher that is set (BYD's or Kinex), then **Open by default**, then **Clear defaults**. Press Home and choose **Song Home**.
   - **Option B (ADB):** open the Remote ADB Shell app (ADB is a tool that sends commands to the car) and type:
     `cmd package set-home-activity app.songhome.launcher/.HomeAlias`

## 6. First run

(Only on a fresh install. If you updated from v0.1 this is already done.)

1. Song Home opens its Settings page and asks for storage permission.
2. Tap **Allow**. Song Home needs this to read the rescue stick.
3. If the prompt does not appear or you dismissed it, open Song Home Settings and tap the **Grant** button next to Storage.
4. If you still cannot grant it, run this in Remote ADB Shell:
   `pm grant app.songhome.launcher android.permission.READ_EXTERNAL_STORAGE`
5. **Music access.** This lets the music card show what is playing.
   - Go to Song Home Settings, find "Music access", tap **Open**, and in the system list switch on **Song Home music card**.
   - If that screen does not exist, run in Remote ADB Shell:
     `cmd notification allow_listener app.songhome.launcher/app.songhome.launcher.media.MediaListenerService`

## 7. Using it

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
1. Put pictures or videos on a USB stick, in the main folder or one folder down. Files in the head unit's own Pictures folder also work.
2. Pictures must end in `.jpg`, `.jpeg`, `.png` or `.webp`. Videos must end in `.mp4` (see section 2 for the video limits).
3. Open Song Home Settings, tap **Choose wallpaper**, and pick a file.
4. **Default wallpaper** goes back to the plain background.

**Accent colour:** in Settings, under Look, tap a colour (Blue, Teal, Amber, Red or White).

**Card transparency and layouts:** see section 2.

**App list:** tap the grid icon at the end of the dock to see every app.

## 8. Safety features

Song Home is built so that a freeze should never trap you.

- **Watchdog.** A second small process watches Song Home. While Song Home is starting, it waits up to 15 seconds. After that, if Song Home stops responding for 5 seconds, it is restarted.
- **Safe mode banner.** After one problem in the last 10 minutes, a red banner appears at the top. It says: "Safe mode: Song Home recovered from a problem. Tap to return to normal." In safe mode your wallpaper is hidden and a video does not play. Tap the banner to clear the problem record and bring everything back (the video starts then). If a second problem happened meanwhile, the BYD home screen returns instead.
- **Automatic switch back to BYD.** After 2 problems within 10 minutes, Song Home switches itself off and the BYD home screen returns. A notification tells you why.
- **USB rescue file.** Plug in the stick with `RESTORE_BYD_HOME.txt`. Song Home switches itself off and BYD returns. If BYD's home screen does not come back within a few seconds, restart the screen with the stick still plugged in. This only works once storage permission is granted (section 6).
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

## 9. First-install checklist (do it parked)

Tick each box.

- [ ] The Song Home home screen appears.
- [ ] Rotate the screen both ways. Both look right.
- [ ] Shift into Reverse. **The reverse camera must still take over the screen.** If it does not, switch back to BYD immediately and report it.
- [ ] Settings, **Use BYD home screen** works. Then **Use Song Home** brings Song Home back.
- [ ] Plug in the rescue stick. The BYD home screen returns. Then remove the stick, open Settings and tap **Use Song Home**.
- [ ] Open and close an app from a shortcut card, and from the dock.

### Please check on the car (new in v0.2)

These could only be tried on an emulator, not on the car, so please look at them and report what you see.

- [ ] **Smooth video.** Choose a 1920×1080, 30 fps video. Does it play smoothly, without stutter, and without making the screen sluggish? If it stutters, try a smaller video (1280×720).
- [ ] **Radio and music keep playing.** Start the radio or music. Then choose a video **with sound** as the wallpaper and go to the home screen. The radio or music must not stop, pause or get quieter. (A silent video is the safe choice either way.)
- [ ] **Video after a cold start.** Switch the car off, wait until the head unit is asleep, then switch it on and watch the home screen. The video should start. A video has up to about 10 seconds to start (about 5 seconds to load, then about 5 seconds to show its first picture); on a slow start it may give up and show the plain background. If so, it is tried again the next time you come to the home screen. Two failures in a row make Song Home stop trying (Settings shows the message).
- [ ] **Rescue file still works.** Plug in the stick with `RESTORE_BYD_HOME.txt` while a video is playing. The BYD home screen must return.
- [ ] **Reverse camera.** Shift into Reverse with a video playing. The reverse camera must still take over the screen.

## 10. Uninstall / go back to stock

1. Open Song Home Settings and tap **Use BYD home screen**.
2. Go to car Settings, then Applications, then Song Home, then Uninstall.

## 11. Known limits

- The first start after install or reboot may take a few seconds.
- A short stall of the whole system is tolerated. A true freeze of Song Home is restarted (after up to 15 seconds while starting, 5 seconds after that).
- The watchdog checks that Song Home's main thread responds. It does not check graphics drawing.
- The rescue file only works after storage permission is granted.
- To install an update over this one, it must be signed with the same key. Only use APKs from this project.
- A video's size, speed and format are checked when you choose it. A file that passes the check can still fail while playing (for example, if it is damaged near the end). Then Song Home shows the plain background and may try again later.
- On the test emulator (software only) a 1920×1080 video looked jerky. The car's hardware decoder should be fine, but this has not been tried on the car.
- Only one wallpaper is kept. Choosing a new one replaces the old one.
- Card transparency applies to every card and the dock at once.
