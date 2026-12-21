package app.songhome.launcher

import app.songhome.launcher.ui.applyLanguageDirection
import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import app.songhome.launcher.home.HomeButtonGate
import app.songhome.launcher.home.OtherHomes
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.safety.SafetyPolicy
import app.songhome.launcher.safety.Verdict
import app.songhome.launcher.settings.HomeOptionsActivity
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.WallpaperFiles
import app.songhome.launcher.settings.WallpaperPickerActivity
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple
import app.songhome.launcher.ui.roundRect
import app.songhome.launcher.util.Lang

/**
 * Settings: switch between BYD's home screen and Song Home, check the freeze protections, and
 * personalise the look. Opened from the Song Home icon when Song Home is switched off, and from the dock button.
 * Nothing here touches the disk on the main thread.
 */
class SettingsActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))

    private lateinit var homeStatus: TextView
    private lateinit var homeMessage: TextView
    private lateinit var storageStatus: TextView
    private lateinit var storageButton: TextView
    private lateinit var storageAdb: View
    private lateinit var musicStatus: TextView
    private lateinit var musicButton: TextView
    private lateinit var musicHint: View
    private lateinit var homeHint: View
    private lateinit var logText: TextView
    private lateinit var wallpaperText: TextView
    private lateinit var transparencyLabel: TextView
    private lateinit var transparencyBar: SeekBar
    private lateinit var smootherSwitch: Switch
    private lateinit var homeButtonSwitch: Switch
    private lateinit var homeButtonStatus: TextView
    private lateinit var homeButtonBlocked: TextView
    private lateinit var hijriSwitch: Switch
    private val hijriButtons = ArrayList<Pair<Int, TextView>>()
    private val swatches = ArrayList<Pair<Int, View>>()
    private lateinit var byd: TextView
    private lateinit var song: TextView
    private lateinit var bydRow: View
    private lateinit var songRow: View
    private val needsPrefs = ArrayList<View>()
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.ensureLoading(this)
        setContentView(buildUi())
        applyLanguageDirection()
        var asked = false
        if (savedInstanceState == null && intent?.getBooleanExtra(EXTRA_FIRST_RUN, false) == true && !storageGranted()) {
            asked = true
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQ_STORAGE)
        }
        setPrefsControls(false)
        Prefs.whenLoaded(this) {
            if (isDestroyed) return@whenLoaded
            Prefs.get(this)?.let {
                if (!it.firstRunDone) {
                    // Opened first from its own icon: still ask once, then remember.
                    if (!asked && savedInstanceState == null && !storageGranted()) {
                        requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQ_STORAGE)
                    }
                    it.firstRunDone = true
                }
            }
            setPrefsControls(true)
            refreshLook()
            refreshHomeButton()
        }
    }

    private fun setPrefsControls(enabled: Boolean) {
        for (v in needsPrefs) { v.isEnabled = enabled; v.alpha = if (enabled) 1f else 0.4f }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        // singleTask: a first-run start can land on an already open Settings.
        if (intent?.getBooleanExtra(EXTRA_FIRST_RUN, false) == true && !storageGranted()) {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQ_STORAGE)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    @Deprecated("Activity result API (androidx.activity) is not on the classpath")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        refreshLook() // onResume refreshes the rest
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_STORAGE) return
        refreshStorage()
        val denied = grantResults.isEmpty() || grantResults[0] != PackageManager.PERMISSION_GRANTED
        // Denied and the system will not ask again: only ADB can grant it now.
        if (denied && !shouldShowRequestPermissionRationale(Manifest.permission.READ_EXTERNAL_STORAGE)) {
            storageAdb.visibility = View.VISIBLE
        }
    }

    // ---- status -------------------------------------------------------------------------------

    private fun storageGranted() =
        checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun musicGranted() = try {
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
    } catch (t: Throwable) {
        false
    }

    private fun refresh() {
        refreshHome()
        refreshStorage()
        refreshMusic()
        refreshLog()
        refreshLook()
        refreshHomeButton()
    }

    private enum class HomeState { CHECKING, FAILED, IS_HOME, OFF, NOT_CHOSEN }

    /** Which home screen is in charge. The PackageManager lookups run off the main thread. */
    private fun refreshHome() {
        val ctx = applicationContext
        Background.run(onError = { if (!isDestroyed) showHomeState(HomeState.FAILED) }) {
            val state = when {
                !HomeSwitch.isOurHomeEnabled(ctx) -> HomeState.OFF
                homeResolver(ctx) == ctx.packageName -> HomeState.IS_HOME
                else -> HomeState.NOT_CHOSEN
            }
            Background.post { if (!isDestroyed) showHomeState(state) }
        }
    }

    /** Switch from the pref (main thread, memory only); status line computed off the main thread. */
    private fun refreshHomeButton() {
        homeButtonSwitch.isChecked = Prefs.get(this)?.homeButtonRedirect == true
        val ctx = applicationContext
        Background.run(onError = { if (!isDestroyed) homeButtonStatus.text = "" }) {
            val (res, pkg) = homeButtonStatus(ctx)
            Background.post {
                if (isDestroyed) return@post
                homeButtonStatus.text = if (pkg == null) getString(res) else getString(res, Lang.ltr(this, pkg))
            }
        }
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            homeButtonBlocked.visibility = View.GONE
        } catch (e: ActivityNotFoundException) {
            homeButtonBlocked.visibility = View.VISIBLE
        } catch (e: SecurityException) {
            homeButtonBlocked.visibility = View.VISIBLE
        }
    }

    private fun showHomeState(state: HomeState) {
        homeStatus.text = when (state) {
            HomeState.CHECKING -> ""
            HomeState.FAILED -> getString(R.string.set_status_check_failed)
            HomeState.IS_HOME -> getString(R.string.set_status_is_home)
            HomeState.OFF -> getString(R.string.set_status_off)
            HomeState.NOT_CHOSEN -> getString(R.string.set_status_not_home)
        }
        // The way back to BYD is always reachable: only a successful check may hide it.
        bydRow.visibility = if (state == HomeState.OFF || state == HomeState.NOT_CHOSEN) View.GONE else View.VISIBLE
        val songVisible = state == HomeState.OFF || state == HomeState.NOT_CHOSEN || state == HomeState.FAILED
        songRow.visibility = if (songVisible) View.VISIBLE else View.GONE
        homeHint.visibility = songRow.visibility
    }

    private fun refreshStorage() {
        val ok = storageGranted()
        setStatus(storageStatus, ok, getString(R.string.set_allowed), getString(R.string.set_not_allowed))
        storageButton.visibility = if (ok) View.GONE else View.VISIBLE
        if (ok) storageAdb.visibility = View.GONE
    }

    private fun refreshMusic() {
        val ok = musicGranted()
        setStatus(musicStatus, ok, getString(R.string.set_allowed), getString(R.string.set_not_allowed))
        musicButton.visibility = if (ok) View.GONE else View.VISIBLE
        musicHint.visibility = if (ok) View.GONE else View.VISIBLE
    }

    private fun refreshLog() {
        val ctx = applicationContext
        Background.run {
            val log = SafetyLog.forContext(ctx).events()
            val now = System.currentTimeMillis()
            val recent = log.count { it.atMillis <= now && it.atMillis >= now - SafetyPolicy.WINDOW_MS }
            Background.post {
                if (!isDestroyed) logText.text = Lang.digits(this, getString(R.string.set_log_counts, recent, log.size))
            }
        }
    }

    private fun refreshLook() {
        val prefs = Prefs.get(this)
        wallpaperText.text = when {
            prefs?.wallpaperMode?.startsWith("scene:") == true -> getString(R.string.set_wp_scene)
            prefs?.wallpaperMode == "slideshow" -> getString(R.string.set_wp_slideshow)
            prefs?.wallpaperPath == null -> getString(R.string.set_wp_default)
            prefs.wallpaperIsVideo && prefs.videoDisabled -> getString(VIDEO_DISABLED)
            prefs.wallpaperIsVideo -> getString(R.string.set_wp_video)
            else -> getString(R.string.set_wp_picture)
        }
        // Only meaningful while a video is the wallpaper; applies the next time Home starts.
        smootherSwitch.visibility = if (prefs?.wallpaperIsVideo == true) View.VISIBLE else View.GONE
        smootherSwitch.isChecked = prefs?.smootherVideo == true
        hijriSwitch.isChecked = prefs?.showHijri != false
        val adj = prefs?.hijriAdjust ?: 0
        for ((value, b) in hijriButtons) styleHijriButton(b, value == adj)
        val accent = prefs?.accent ?: Palette.accent
        for ((color, v) in swatches) v.background = swatch(color, color == accent)
        val t = prefs?.cardTransparency ?: Prefs.DEFAULT_TRANSPARENCY
        transparencyBar.progress = t / STEP
        showTransparency(t)
    }

    private fun setStatus(v: TextView, ok: Boolean, good: String, bad: String) {
        v.text = if (ok) good else bad
        v.setTextColor(if (ok) Palette.accent else PROBLEM)
    }

    // ---- actions ------------------------------------------------------------------------------

    private fun useByd() {
        val ctx = applicationContext
        app.songhome.launcher.home.HomeButtonGate.policy.noteDeliberate(app.songhome.launcher.home.HomeButtonGate.clock())
        Background.runSwitch {
            HomeSwitch.handBackToByd(ctx, "chosen in settings")
            Background.post { if (!isDestroyed) { setHomeMessage(""); refreshHome() } }
        }
    }

    private fun useSongHome() {
        if (busy) return
        busy = true
        val ctx = applicationContext
        Background.runSwitch(onError = { busy = false; if (!isDestroyed) setHomeMessage(getString(R.string.set_switch_failed)) }) {
            // Never re-enable while the rescue file is on a USB drive: it would hand straight back.
            val blocked = RescueScanner.factory().findRescueFile() != null
            if (!blocked) {
                // A deliberate re-enable acknowledges past events; otherwise 2 recent ones hand straight back.
                HomeActivity.clearSafetyLog(ctx)
                HomeSwitch.enableOurHome(ctx)
            }
            Background.post {
                busy = false
                if (isDestroyed) return@post
                if (blocked) {
                    setHomeMessage(getString(R.string.set_rescue_remove_first, Lang.ltr(this, RescueScanner.RESCUE_FILE_NAME)))
                } else {
                    openHomeChooser()
                }
                refreshHome()
                refreshLog()
            }
        }
    }

    private fun setHomeMessage(s: String) {
        homeMessage.text = s
        homeMessage.visibility = if (s.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun openHomeChooser() {
        try {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
            setHomeMessage(getString(R.string.set_choose_in_list))
        } catch (t: Exception) { // ActivityNotFoundException (not on every DiLink build) or SecurityException
            try {
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
                setHomeMessage(getString(R.string.set_byd_defaults_hint))
            } catch (t2: Exception) {
                setHomeMessage(getString(R.string.set_press_home))
            }
        }
    }

    private fun grantStorage() {
        requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQ_STORAGE)
    }

    private fun openMusicAccess() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (e: ActivityNotFoundException) {
            musicHint.visibility = View.VISIBLE
        } catch (e: SecurityException) {
            musicHint.visibility = View.VISIBLE
        }
    }

    private fun copy(text: String) = app.songhome.launcher.ui.CopyText.copy(this, text)

    private fun clearLog() {
        val ctx = applicationContext
        Background.run {
            HomeActivity.clearSafetyLog(ctx)
            Background.post { if (!isDestroyed) refreshLog() }
        }
    }

    private fun chooseWallpaper() {
        startActivityForResult(Intent(this, WallpaperPickerActivity::class.java), REQ_WALLPAPER)
    }

    private fun defaultWallpaper() {
        val prefs = Prefs.get(this) ?: return
        WallpaperFiles.chooseDefault(applicationContext, prefs) // also supersedes any install in progress
        refreshLook()
    }

    private fun showTransparency(percent: Int) {
        transparencyLabel.text = getString(R.string.set_transparency_value, percent)
    }

    private fun pickAccent(color: Int) {
        val prefs = Prefs.get(this) ?: return
        prefs.accent = color
        recreate() // restyle this screen with the new accent
    }

    // ---- UI -----------------------------------------------------------------------------------

    private fun buildUi(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val dm = resources.displayMetrics
        val width = minOf(dm.widthPixels - dpi(32), dpi(760))
        col.addView(text(getString(R.string.settings_title), 30f, Palette.textPrimary, bold = true), lp(top = 0, bottom = 8))

        // 1. Home screen
        col.addView(sectionTitle(getString(R.string.set_home_screen)), lp(top = 24, bottom = 8))
        val home = group()
        homeStatus = text("", 18f, Palette.textSecondary)
        home.addView(row(null, homeStatus))
        byd = button(getString(R.string.set_use_byd)) { useByd() }
        song = button(getString(R.string.set_use_song_home)) { useSongHome() }
        bydRow = row(null, byd)
        songRow = row(null, song).apply { visibility = View.GONE }
        home.addView(bydRow, rowLp().apply { bottomMargin = dpi(12) })
        home.addView(songRow, rowLp().apply { bottomMargin = dpi(12) })
        homeHint = adbHint(getString(HOME_HINT), ADB_SET_HOME).apply { visibility = View.GONE }
        home.addView(homeHint, rowLp().apply { bottomMargin = dpi(12) })
        homeMessage = text("", 18f, Palette.textPrimary).apply { setTextIsSelectable(true) }
        homeMessage.visibility = View.GONE
        home.addView(homeMessage, rowLp().apply { bottomMargin = dpi(16) })
        home.addView(row(
            getString(HOME_OPTIONS_ROW), getString(HOME_OPTIONS_SUB),
            button(getString(R.string.btn_open)) { app.songhome.launcher.apps.AppLauncher.start(this, Intent(this, HomeOptionsActivity::class.java)) }
        ))
        home.addView(row(
            getString(PERSONAL_ROW), getString(PERSONAL_SUB),
            button(getString(R.string.btn_open)) { startActivity(Intent(this, app.songhome.launcher.settings.PersonalActivity::class.java)) }
        ))
        home.addView(row(
            getString(R.string.set_share_row), getString(R.string.set_share_sub),
            button(getString(R.string.btn_open)) { startActivity(Intent(this, app.songhome.launcher.share.ShareActivity::class.java)) }
        ))
        home.addView(homeButtonSwitch(), rowLp().apply { topMargin = dpi(12) })
        home.addView(text(getString(R.string.hb_sub), 16f, Palette.textSecondary), rowLp())
        homeButtonStatus = text("", 18f, Palette.textPrimary)
        home.addView(homeButtonStatus, rowLp().apply { topMargin = dpi(8) })
        home.addView(row(null, button(getString(R.string.hb_open_access)) { openAccessibilitySettings() }), rowLp())
        homeButtonBlocked = text(getString(R.string.hb_blocked), 16f, Palette.textPrimary).apply { visibility = View.GONE }
        home.addView(homeButtonBlocked, rowLp())
        home.addView(adbHint(getString(R.string.hb_adb_check), HomeButtonGate.ADB_A11Y_CHECK), rowLp().apply { topMargin = dpi(8) })
        home.addView(adbHint("", HomeButtonGate.ADB_A11Y_ON), rowLp())
        home.addView(adbHint("", HomeButtonGate.ADB_A11Y_ENABLE), rowLp())
        home.addView(text(getString(R.string.hb_adb_append, Lang.ltr(this, "settings put secure enabled_accessibility_services"), Lang.ltr(this, HB_SERVICE)), 16f, Palette.textSecondary), rowLp().apply { topMargin = dpi(8) })
        home.addView(adbHint(getString(R.string.hb_adb_off), HomeButtonGate.ADB_A11Y_OFF), rowLp().apply { bottomMargin = dpi(16) })
        col.addView(home, lp())

        // 1b. Language (not behind the prefs load, the lock or valet: it never touches layouts or the safety controls)
        col.addView(sectionTitle(getString(R.string.lang_section)), lp(top = 24, bottom = 8))
        col.addView(languageGroup(), lp())

        // 2. Protection status
        col.addView(sectionTitle(getString(R.string.set_protection)), lp(top = 24, bottom = 8))
        val prot = group()
        storageStatus = text("", 20f, Palette.textPrimary, bold = true)
        storageButton = button(getString(R.string.btn_grant)) { grantStorage() }
        prot.addView(row(getString(R.string.set_storage), getString(R.string.set_storage_sub), storageStatus, storageButton))
        storageAdb = adbText(getString(R.string.set_storage_denied), ADB_GRANT_STORAGE)
        prot.addView(storageAdb, rowLp())
        musicStatus = text("", 20f, Palette.textPrimary, bold = true)
        musicButton = button(getString(R.string.btn_open)) { openMusicAccess() }
        prot.addView(row(getString(R.string.set_music_access), getString(R.string.set_music_access_sub), musicStatus, musicButton))
        musicHint = adbHint(getString(MUSIC_HINT), ADB_MUSIC).apply { visibility = View.GONE }
        prot.addView(musicHint, rowLp())
        logText = text("", 18f, Palette.textPrimary, bold = true)
        prot.addView(row(getString(R.string.set_safety_log), getString(R.string.set_protection_sub), button(getString(R.string.btn_clear)) { clearLog() }))
        prot.addView(logText, rowLp())
        prot.addView(text(
            getString(R.string.set_rescue_hint, Lang.ltr(this, RescueScanner.RESCUE_FILE_NAME)),
            18f, Palette.textSecondary
        ), rowLp().apply { topMargin = dpi(12); bottomMargin = dpi(16) })
        col.addView(prot, lp())

        // 3. Look
        col.addView(sectionTitle(getString(R.string.set_look)), lp(top = 24, bottom = 8))
        val look = group()
        wallpaperText = text("", 18f, Palette.textSecondary)
        look.addView(row(getString(R.string.set_wallpaper), null, wallpaperText))
        val chooseBtn = button(getString(R.string.set_choose_wallpaper)) { chooseWallpaper() }
        val defaultBtn = button(getString(R.string.set_default_wallpaper)) { defaultWallpaper() }
        needsPrefs.add(chooseBtn)
        needsPrefs.add(defaultBtn)
        look.addView(row(null, chooseBtn, defaultBtn))
        smootherSwitch = Switch(this).apply {
            text = getString(SMOOTHER_VIDEO)
            textSize = 22f
            setTextColor(Palette.textPrimary)
            minHeight = dpi(72)
            thumbTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Palette.accent, 0xFFBDBDBD.toInt())
            )
            // Not a click listener: a thumb drag calls setChecked and never performs a click. refresh() sets isChecked from the
            // pref, so that write is a no-op (the setter skips unchanged values).
            setOnCheckedChangeListener { _, checked -> Prefs.get(this@SettingsActivity)?.smootherVideo = checked }
        }
        needsPrefs.add(smootherSwitch)
        look.addView(smootherSwitch.apply { visibility = View.GONE }, rowLp())
        look.addView(text(getString(R.string.set_accent), 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(12) })
        val sw = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        for (p in Prefs.ACCENTS) {
            val v = View(this).apply {
                contentDescription = getString(p.label)
                isClickable = true
                isFocusable = true
                setOnClickListener { pickAccent(p.color) }
            }
            swatches.add(p.color to v)
            needsPrefs.add(v)
            sw.addView(v, LinearLayout.LayoutParams(dpi(64), dpi(64)).apply { marginEnd = dpi(16) })
        }
        look.addView(sw, rowLp().apply { topMargin = dpi(8) })
        transparencyLabel = text("", 22f, Palette.textPrimary)
        transparencyBar = SeekBar(this).apply {
            max = Prefs.MAX_TRANSPARENCY / STEP
            progress = Prefs.DEFAULT_TRANSPARENCY / STEP
            contentDescription = getString(R.string.set_transparency)
            progressTintList = android.content.res.ColorStateList.valueOf(Palette.accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(Palette.accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { showTransparency(p * STEP) }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) { Prefs.get(this@SettingsActivity)?.cardTransparency = s.progress * STEP }
            })
        }
        needsPrefs.add(transparencyBar)
        val tRow = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; minimumHeight = dpi(72) }
        tRow.addView(transparencyLabel, LinearLayout.LayoutParams(-1, -2))
        tRow.addView(transparencyBar, LinearLayout.LayoutParams(-1, dpi(48)).apply { topMargin = dpi(4) })
        look.addView(tRow, rowLp().apply { topMargin = dpi(16); bottomMargin = dpi(16) })
        look.addView(row(
            getString(STYLE_ROW), getString(STYLE_SUB),
            button(getString(R.string.btn_open)) { startActivity(Intent(this, StyleActivity::class.java)) }
        ))
        hijriSwitch = Switch(this).apply {
            text = getString(HIJRI_SWITCH)
            textSize = 22f
            setTextColor(Palette.textPrimary)
            minHeight = dpi(72)
            thumbTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Palette.accent, 0xFFBDBDBD.toInt())
            )
            isChecked = true
            setOnCheckedChangeListener { _, checked -> Prefs.get(this@SettingsActivity)?.showHijri = checked }
        }
        needsPrefs.add(hijriSwitch)
        look.addView(hijriSwitch, rowLp())
        val adjButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((value, label) in listOf(-1 to "\u22121", 0 to "0", 1 to "+1")) {
            val b = button(label) { Prefs.get(this)?.hijriAdjust = value; refreshLook() }
            hijriButtons.add(value to b)
            needsPrefs.add(b)
            adjButtons.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = dpi(12) })
        }
        look.addView(row(getString(HIJRI_ADJUST), null, adjButtons))
        look.addView(text(getString(HIJRI_CAPTION), 16f, Palette.textSecondary),
            rowLp().apply { bottomMargin = dpi(16) })
        col.addView(look, lp())

        // 4. Widgets
        col.addView(sectionTitle(getString(app.songhome.launcher.widgets.Widgets.SETTINGS_TITLE)), lp(top = 24, bottom = 8))
        val widgets = group()
        widgets.addView(adbHint(getString(app.songhome.launcher.widgets.Widgets.SETTINGS_CAPTION), app.songhome.launcher.widgets.Widgets.ADB_GRANT_BIND),
            rowLp().apply { topMargin = dpi(16); bottomMargin = dpi(16) })
        col.addView(widgets, lp())

        col.addView(text(getString(R.string.set_version, versionName()), 16f, Palette.textSecondary).apply {
            gravity = Gravity.CENTER
        }, lp(top = 24, bottom = 32))

        val holder = FrameLayout(this)
        holder.addView(col, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        holder.setPadding(0, dpi(24), 0, 0)
        return ScrollView(this).apply {
            setBackgroundColor(Palette.background)
            isFillViewport = true
            addView(holder)
        }
    }

    private fun homeButtonSwitch(): View {
        homeButtonSwitch = Switch(this).apply {
            text = getString(R.string.hb_title)
            textSize = 22f
            setTextColor(Palette.textPrimary)
            minHeight = dpi(72)
            thumbTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Palette.accent, 0xFFBDBDBD.toInt())
            )
            // A pref write only (no version bump, no look rebuild); refreshHomeButton sets isChecked (a no-op when unchanged).
            setOnCheckedChangeListener { _, on -> Prefs.get(this@SettingsActivity)?.homeButtonRedirect = on; refreshHomeButton() }
        }
        needsPrefs.add(homeButtonSwitch)
        return homeButtonSwitch
    }

    private fun languageGroup(): View {
        val g = group()
        val choiceRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chosen = Lang.choice()
        for ((c, label) in listOf(
            Lang.Choice.SYSTEM to R.string.lang_system, Lang.Choice.EN to R.string.lang_english, Lang.Choice.AR to R.string.lang_arabic,
        )) {
            choiceRow.addView(langChip(getString(label), c == chosen) { chooseLanguage(c, Lang.digits()) }, chipLp())
        }
        g.addView(choiceRow, rowLp().apply { topMargin = dpi(16) })
        val digitsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        digitsRow.addView(text(getString(R.string.lang_digits), 22f, Palette.textPrimary),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val d = Lang.digits()
        for ((dg, label) in listOf(Lang.Digits.WESTERN to R.string.digits_western, Lang.Digits.ARABIC to R.string.digits_arabic)) {
            digitsRow.addView(langChip(getString(label), dg == d) { chooseLanguage(Lang.choice(), dg) }, chipLp())
        }
        g.addView(digitsRow, rowLp().apply { topMargin = dpi(12); bottomMargin = dpi(4) })
        g.addView(text(getString(R.string.lang_digits_caption), 16f, Palette.textSecondary),
            rowLp().apply { bottomMargin = dpi(16) })
        return g
    }

    private fun chipLp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { marginEnd = dpi(8) }

    private fun langChip(label: String, selected: Boolean, onClick: () -> Unit) = button(label, onClick).apply {
        textSize = 18f
        minimumWidth = 0
        setPadding(dpi(20), 0, dpi(20), 0)
        styleHijriButton(this, selected)
    }

    private fun chooseLanguage(c: Lang.Choice, d: Lang.Digits) {
        if (c == Lang.choice() && d == Lang.digits()) return
        Lang.save(applicationContext, c, d, onError = {
            if (!isDestroyed) Toast.makeText(this, R.string.lang_save_failed, Toast.LENGTH_LONG).show()
        }) { if (!isDestroyed) recreate() }
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (t: Exception) {
        "?"
    }

    private fun lp(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dpi(top); bottomMargin = dpi(bottom) }

    private fun rowLp() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = dpi(20); marginEnd = dpi(20) }

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = sp
        setTextColor(color)
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private fun sectionTitle(s: String) = text(s, 22f, Palette.textSecondary, bold = true).apply { setPaddingRelative(dpi(8), 0, 0, 0) }

    private fun group() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(Palette.card, dpi(24).toFloat())
    }

    /** Caption, then the command in its own always-left-to-right, selectable, monospace TextView (hidden until needed). */
    private fun adbText(caption: String, command: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(0, 0, 0, dpi(12))
        addView(text(caption.trimEnd(), 16f, Palette.textPrimary))
        addView(ltrCommand(command))
    }

    private fun ltrCommand(command: String) = text(command, 16f, Palette.textPrimary).apply {
        setTextIsSelectable(true)
        typeface = android.graphics.Typeface.MONOSPACE
        textDirection = View.TEXT_DIRECTION_LTR
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    }

    /** Caption, then the command (selectable, monospace) with a Copy button beside it. */
    private fun adbHint(caption: String, command: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        if (caption.isNotEmpty()) addView(text(caption, 16f, Palette.textSecondary))
        val cmd = ltrCommand(command)
        val line = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(cmd, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(button(getString(R.string.btn_copy)) { copy(command) }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dpi(16) })
        }
        addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dpi(8) })
    }

    /** A row at least 72 dp tall: optional label + sub line on the left, views on the right. */
    private fun row(label: String?, sub: String?, vararg right: View): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dpi(72)
        layoutParams = rowLp()
        if (label != null || sub != null) {
            val left = LinearLayout(this@SettingsActivity).apply { orientation = LinearLayout.VERTICAL }
            if (label != null) left.addView(text(label, 22f, Palette.textPrimary))
            if (sub != null) left.addView(text(sub, 16f, Palette.textSecondary))
            addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        for (v in right) addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = dpi(16) })
    }

    private fun row(label: String?, vararg right: View): View = row(label, null, *right)

    private fun button(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 20f
        gravity = Gravity.CENTER
        minHeight = dpi(56)
        minimumWidth = dpi(96)
        setPadding(dpi(24), 0, dpi(24), 0)
        isClickable = true
        isFocusable = true
        setTextColor(onAccent(Palette.accent))
        background = ripple(dpi(28).toFloat(), roundRect(Palette.accent, dpi(28).toFloat()))
        setOnClickListener { onClick() }
    }

    /** The chosen adjustment is filled with the accent; the others are outlined. */
    private fun styleHijriButton(b: TextView, selected: Boolean) {
        b.isSelected = selected
        val r = dpi(28).toFloat()
        if (selected) {
            b.setTextColor(onAccent(Palette.accent))
            b.background = ripple(r, roundRect(Palette.accent, r))
        } else {
            b.setTextColor(Palette.textPrimary)
            b.background = ripple(r, roundRect(Palette.placeholder, r))
        }
    }

    private fun swatch(color: Int, selected: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        if (selected) setStroke(dpi(5), Color.WHITE) else setStroke(dpi(2), 0x44FFFFFF)
    }

    private fun onAccent(c: Int) = if (Color.luminance(c) > 0.45f) 0xFF0E1116.toInt() else Color.WHITE

    companion object {
        /** Set by HomeActivity on first run: ask for the storage permission straight away. */
        const val EXTRA_FIRST_RUN = "app.songhome.launcher.FIRST_RUN"
        private const val REQ_STORAGE = 1
        private const val STEP = 5
        private const val REQ_WALLPAPER = 2
        /** Shown while Home has given up on the stored video (two failed plays in a row). */
        val VIDEO_DISABLED = R.string.wp_video_play_failed
        /** Draws the video wallpaper with a SurfaceView (Prefs.smootherVideo). */
        val SMOOTHER_VIDEO = R.string.set_smoother_video_sub
        val HOME_OPTIONS_ROW = R.string.set_options_row
        val HOME_OPTIONS_SUB = R.string.set_options_sub
        val PERSONAL_ROW = R.string.set_personal_row
        val PERSONAL_SUB = R.string.set_personal_sub
        val STYLE_ROW = R.string.set_style_row
        val STYLE_SUB = R.string.set_style_sub
        val HIJRI_SWITCH = R.string.set_hijri_show
        val HIJRI_ADJUST = R.string.set_hijri_adjust
        val HIJRI_CAPTION = R.string.set_hijri_caption
        const val ADB_GRANT_STORAGE = "adb shell pm grant app.songhome.launcher android.permission.READ_EXTERNAL_STORAGE"
        const val ADB_SET_HOME = "cmd package set-home-activity app.songhome.launcher/.HomeAlias"
        const val ADB_MUSIC = "cmd notification allow_listener app.songhome.launcher/app.songhome.launcher.media.MediaListenerService"
        val HOME_HINT = R.string.set_home_hint_adb
        val MUSIC_HINT = R.string.set_music_hint_adb
        val COPIED = R.string.copied
        val COPY_FAILED = R.string.copy_failed
        private val PROBLEM = 0xFFFF5A5F.toInt()

        private const val HB_SERVICE = "app.songhome.launcher/app.songhome.launcher.home.HomeButtonService"

        /**
         * Status line for the Home button (Background only: binder and disk). No Settings.Secure: the service reports itself
         * through [HomeButtonGate.connected]. Pair of string id and the detected BYD package for `hb_status_ready`.
         */
        internal fun homeButtonStatus(ctx: Context): Pair<Int, String?> {
            val gate = HomeButtonGate
            return when {
                Prefs.get(ctx)?.homeButtonRedirect != true -> R.string.hb_status_off to null
                !gate.connected -> R.string.hb_status_no_access to null
                gate.policy.backedOff(gate.clock()) -> R.string.hb_status_paused to null
                !HomeSwitch.isOurHomeEnabled(ctx) || homeResolver(ctx) != ctx.packageName -> R.string.hb_status_not_home to null
                SafetyPolicy.verdict(SafetyLog.forContext(ctx).events(), System.currentTimeMillis()) != Verdict.NORMAL ->
                    R.string.hb_status_safe_mode to null
                else -> OtherHomes.find(ctx).firstOrNull()?.let { R.string.hb_status_ready to it.pkg } ?: (R.string.hb_status_no_byd to null)
            }
        }

        /** Writes the clipboard (runs off the main thread). Test seam. */
        @Volatile
        var clipboardWriter: (Context, String) -> Unit = { c, text ->
            c.getSystemService(ClipboardManager::class.java)!!
                .setPrimaryClip(ClipData.newPlainText(c.getString(R.string.clip_label), text))
        }

        /** Package of the activity HOME currently resolves to (null if none). Test seam. */
        @Volatile
        var homeResolver: (android.content.Context) -> String? = { c ->
            c.packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY
            )?.activityInfo?.packageName
        }
    }
}
