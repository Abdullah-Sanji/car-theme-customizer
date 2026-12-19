# Custom Home Screen for BYD Song Plus EV (DiLink 4): Design

## Intent
The owner of a 2024 China-market BYD Song Plus **EV** (Champion), fully electric,, running DiLink 4
(system 21.1.2), wants a home screen inspired by DiLink 5: more shortcuts, card
layout, personal look. The stock DiLink 4 launcher can't be reshaped. Third-party
launchers tried: Kinex installs, reads vehicle data after a reboot, then
**freezes the screen** on this car. Dudu is mostly Chinese. So we build our own,
in English, made for this car.

## Hard rule: safety first, UI only
The app **only draws screens and reads information**. It must never:
- send any command to the vehicle (no setters on BYD services, no climate,
  windows, drive modes, settings writes)
- change Android system settings, use root, or use ADB itself
- interfere with BYD's own screens (reverse camera, climate overlay, warnings)

Vehicle data access is **read-only** through an explicit allow-list of getter
calls. Anything not on the list is never called.

If the app fails, it must fail to "–" placeholders, never to a frozen screen.
The stock BYD launcher stays installed. Rollback is `pm disable-user
com.<our package>` from the car's ADB shell, or Settings → Default desktop.

## Rollback and freeze-proofing (user requirement)
The user must **always** be able to get back to BYD's home screen, **even if
our home screen freezes**. A frozen default launcher must never trap the user.

1. **"Use BYD home screen" option in our settings.** Turning it on disables our
   own home-screen entry (our app's HOME activity alias, via
   `PackageManager.setComponentEnabledSetting` on our own package: no special
   permission, touches nothing outside our app). Android then falls back to
   BYD's launcher. Our app stays installed and can be opened from the app list
   to switch back. A second button opens Android's "Default home app" screen as
   an alternative.
2. **Watchdog (no screen needed).** A tiny separate process (`:guard`) watches a
   heartbeat from the home screen's UI thread. If the UI doesn't respond for
   5 s, the guard kills the UI process and marks a freeze. On restart the home
   screen comes up in **safe mode** (vehicle data + animated background off).
   **Two freezes within 10 minutes → the guard switches the car back to BYD's
   home screen automatically** (same mechanism as point 1) and shows a
   notification explaining why.
3. **Boot check.** If the previous run ended in a freeze or crash (marker not
   cleared on clean shutdown), the next start is safe mode. Two bad starts in a
   row → automatic switch back to BYD's home screen, before our UI draws
   anything heavy.
4. **USB rescue file (works even when the screen is fully frozen).** If a USB
   drive containing a file named `RESTORE_BYD_HOME.txt` is plugged in, the app
   switches back to BYD's home screen. Checked at app start and when a USB drive
   is mounted (listened for in the `:guard` process, not the UI). Rescue: create
   the file on a USB stick → plug in → restart the screen.
5. **ADB fallback, from another device only.** If the screen is frozen, the
   on-car Remote ADB Shell app can't be opened, so it is **not** a rescue path.
   It's usable only when the screen works. From a phone with an ADB app on the
   same Wi-Fi as the car: `pm disable-user --user 0 <package>`.

**Rescue paths that work with a fully frozen screen:** watchdog (automatic),
boot check (automatic, after a screen restart), USB rescue file. The design
must never depend on touching the frozen screen to recover.
6. **Prevention:** no disk, network or BYD calls on the UI thread (StrictMode
   enforced in debug builds); vehicle data only in its isolated process with
   timeouts; video decoding off the UI thread.

These mechanisms only change our own app's components. They never change
system settings or BYD's apps, so they stay within the UI-only safety rule.
**Stage v0.1 ships with all six in place**, and the first install test includes
triggering the rescue file and the in-app switch-back.

## Goals
1. **Home screen (main display)**
   - Grid of cards the user arranges: navigation shortcut/card, music (art,
     title, play/pause/next via the media session), vehicle status (battery %,
     electric range, tyre pressures; the car is a full EV, so no fuel data), clock + date, shortcut panels (any installed app,
     plus BYD screens that can be opened by intent).
   - Custom dock along one edge.
   - Edit mode: long-press → drag, resize, add/remove cards. Layout saved locally.
   - Separate layouts for landscape and portrait, following screen rotation.
   - Look: wallpaper (image from USB), colour accent, icon style.
   - **Animated background**: user-supplied looping MP4 (or animated image),
     muted, paused whenever the home screen is not visible.
2. ~~**Instrument cluster**~~ (dropped after recon): show **navigation directions only** (turn arrow,
   distance to turn, street name). Nothing else on the cluster.
3. English UI.
4. Delivered as an **APK installed via USB** (file manager), set as default home
   app.

## Non-goals
- Changing the cluster gauges, speed, warnings, gear indicator.
- Vehicle controls of any kind.
- Replacing BYD's status bar or bottom navigation bar.
- Online accounts, cloud sync, analytics, internet access.
- Supporting other BYD models (it may work, but not a target).

## Anti-goals (failure even if it "works")
- Any freeze or lag that blocks the screen while driving.
- Any write to vehicle or system state.
- Anything that hides or delays BYD safety UI (reverse camera, warnings).

## Known facts about the target
- Android 10 (API 29). Confirmed from logcat resource config `-v29`.
- Main display: landscape config `sw720dp-w1280dp-h628dp`, `hdpi` (≈1920×~942 px
  usable), rotates to portrait. Chinese market (`mcc460`).
- APK sideload via USB file manager works on this car. ADB shell available on the
  car itself (Remote ADB Shell app → 127.0.0.1:5555), which lets us run
  read-only diagnostic commands on the car.
- Kinex obtained `com.byd.ditrainer.permission.CORE` (granted) and requested
  `android.permission.BYDACQUISITION_SEND_BUFFER/FILE` (not granted). Vehicle data
  appeared only after a reboot following permission grant. A BYD service package
  `com.byd.dienjoycarservice` exists on the system.

## Recon results (2026-12-19, from the car)
- **Android 10**, model "DiLink4.0 For BYD AUTO", physical 1920x1080, density
  240. Screen rotates (captured in portrait: 1080x1920).
- **Vehicle data source exists:** system service `autoservice`
  (`android.gui.BYDAutoServer`) plus the `android.hardware.bydauto.*`
  framework. Per-domain permissions are split into `_GET` (read) and `_SET`
  (write), e.g. `BYDAUTO_STATISTIC_GET`, `BYDAUTO_ENERGY_GET`,
  `BYDAUTO_CHARGING_GET`, `BYDAUTO_TYRE_GET`, `BYDAUTO_SPEED_GET`,
  `BYDAUTO_INSTRUMENT_GET`. A read-only content provider also exists:
  `com.byd.providers.carstatus` (permission
  `com.byd.permission.carstatus.READ_PROVIDER`).
  **Safety rule applied:** the app requests **only `_GET` permissions** (and
  the carstatus READ permission). It never requests any `_SET` permission or
  `carstatus.WRITE_PROVIDER`, so the OS itself blocks writes even if a bug
  tried one. The provider is preferred where it has the data (plain reads);
  `bydauto` getters fill the gaps. Exact class/method names: one more
  read-only command at the start of v0.3 (framework jar listing).
- **Cluster:** Android sees only the built-in screen plus one virtual display
  (`fission_bg_xdjaVirtualSurface`, 1920x720, owned by a system container
  service, `FLAG_OWN_CONTENT_ONLY`: other apps can't draw on it). **The
  cluster isn't available to apps as a screen.** Navigation on the cluster on
  this car goes through the instrument controller (`BYDAUTO_INSTRUMENT_SET`),
  a **write to a vehicle controller**, which breaks the UI-only rule. So v0.4
  is **not possible within the safety rule**. **Decision (user, 2026-12-19):
  v0.4 and the cluster goal are dropped.** For directions on the cluster, the
  user can use BYD's built-in navigation (`com.byd.automap`), which handles
  the cluster itself.

## Open items, settled by read-only recon on the car before coding
- **R1: Vehicle data interface.** Which BYD service/API provides battery,
  range, tyre pressure, and which permission it needs. Recon: `service list | grep
  -i byd`, `pm list permissions | grep -i byd`, `dumpsys package
  com.byd.dienjoycarservice`. If no usable read-only interface is found, vehicle
  cards ship disabled and everything else proceeds.
- **R2: Cluster display.** Whether the cluster is exposed to Android as a
  secondary display. Recon: `dumpsys display | grep -iE "Display Device|mDisplayId|uniqueId"`.
  If yes: draw directions with Android's Presentation API on that display.
  If no: check whether the user's navigation app already projects to the cluster
  natively; if neither, goal 2 is not achievable without touching non-UI systems
  and is dropped (by the safety rule).
- **R3: Navigation apps: Google Maps first, Waze if feasible.** Directions are
  read from the app's ongoing navigation notification: maneuver icon (bitmap),
  distance to the next turn, street/instruction text. **Google Maps is the
  primary, guaranteed source** (structured, reliable notification, no extra
  setup). **Waze is supported only if** its notification on this car carries
  usable turn information (verified on the car during v0.4); if it doesn't, Waze
  is dropped and the user is told. One parser per app behind a common
  `DirectionsSource` interface; whichever app is navigating feeds the cluster.
- *(Original R3 note:)* Source of directions: read the nav app's ongoing
  navigation notification (turn icon, distance, street) via the notification
  listener. That's UI-only and needs no nav-app integration. Which app (Google
  Maps, Waze, Amap) matters: each formats its notification differently.

## Approaches considered
1. **Our own native Android launcher (Kotlin) — chosen.** Full control over
   threading (fixes the Kinex freeze class), English, minimal permissions,
   built for API 29 and this screen.
2. Theme/fork an existing launcher (Kinex/Dudu). Closed source; can't fix the
   freeze; Dudu is Chinese.
3. Web-based home screen (WebView). Simpler UI work, but heavier on DiLink 4
   hardware, worse for animated backgrounds, and still needs native code for
   vehicle data and the cluster.

## Decided "how" (builder's calls stated to the user)
- Kotlin, Jetpack Compose (or Views if Compose performance on this hardware is
  poor: builder may decide after a perf check on the car), minSdk 29,
  targetSdk 29 (avoids newer background/package-visibility restrictions on this
  Android 10 unit).
- **Recon is a gate only for v0.3/v0.4.** v0.1 and v0.2 are planned and built
  now. The user runs the read-only recon commands in the car's ADB shell and
  sends photos of the output; v0.3/v0.4 are planned only after that.
- **Freeze isolation (builder's call):** the Kinex freeze could come from the BYD
  service itself, not just threading. So the vehicle reader runs in a **separate
  process** (`:vehicle`). The UI talks to it with timeouts. A settings
  **kill-switch** turns vehicle data off. **Safe mode:** if the app didn't shut
  down cleanly last time (crash/freeze marker), it starts with vehicle data and
  animated background off and shows a banner to re-enable them.
- **Hardware:** DiLink 4 is a Qualcomm msm8953 (Snapdragon 625-class) platform
  (BYD's DiLink 4 update packages use an `msm8953_64` folder). Animated
  background is capped at **1080p, H.264, ≤30 fps**; larger files are refused with
  a message. A "static background while moving" toggle isn't needed (the car is
  the user's call), but the video pauses whenever the home screen isn't visible.
- **Default home on this car:** already proven: Kinex was accepted as default
  home, and BYD's status bar and bottom bar stayed working. Reverse-camera
  takeover with our launcher as default is a **test item on first install**.
- **Signing:** self-signed release key generated for this project, kept outside
  anything shared; every update is signed with the same key so it installs over
  the previous version. (Kinex, also self-signed, installed fine.)
- **Weather:** no known offline source on this unit → no weather card.
- Vehicle data behind a `VehicleDataSource` interface: BYD implementation via
  the R1 interface (reflection/binder, read-only allow-list), plus a fake
  implementation for development. Polled on a background thread at ≤1 Hz with a
  per-call timeout; errors → "–", never block the UI thread. All BYD calls inside
  try/catch; three consecutive failures → back off to 10 s.
- Animated background: Media3/ExoPlayer on a TextureView/SurfaceView, muted,
  loop, released on `onStop`. Fallback to static wallpaper on decode error.
- Permissions requested: notification listener (music + directions), read
  storage (importing wallpaper/video from USB), the BYD read permission from R1
  if required, `QUERY_ALL_PACKAGES`-equivalent not needed on API 29.
  Nothing else.
- Build in the cloud container with Gradle + Android SDK; APK signed with a
  project release key kept out of the shared files; delivered to the user as a
  file to copy to USB.

## Delivery in stages (each a separate installable APK, tested parked)
1. v0.1: home screen: card grid, shortcuts, dock, edit mode, static wallpaper,
   clock, music card. No vehicle data, no cluster.
2. v0.2: animated background, portrait/landscape layouts, theming.
3. v0.3: vehicle data cards (after R1).
4. ~~v0.4: cluster directions~~: dropped (see Recon results).

## Testing
- Unit tests: layout model (place/move/resize/persist), data source error
  handling and back-off, notification parsing for directions.
- Debug builds run StrictMode (fail on main-thread disk/network) to catch freeze
  causes before they reach the car.
- On car, parked: user installs, uses for a few minutes, reports. Rollback path
  verified on the first install.

## Left to the builder
Package name, internal architecture, Compose vs Views after perf check, exact
card visuals (DiLink 5-inspired but original), icon assets, storage format for
layouts.
