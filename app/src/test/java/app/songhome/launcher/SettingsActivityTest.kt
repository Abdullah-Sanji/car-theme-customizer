package app.songhome.launcher

import app.songhome.launcher.widgets.Widgets
import app.songhome.launcher.home.Conditions
import app.songhome.launcher.home.HomeButtonGate
import app.songhome.launcher.home.HomeTarget
import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.res.Configuration
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.safety.EventKind
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.SafetyEvent
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.settings.HomeOptionsActivity
import app.songhome.launcher.settings.Lock
import app.songhome.launcher.settings.Valet
import app.songhome.launcher.settings.PersonalActivity
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.util.Lang
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
abstract class SettingsActivityTestBase {
    @get:Rule val tmp = TemporaryFolder()
    private val realResolver = SettingsActivity.homeResolver
    private val realWriter = SettingsActivity.clipboardWriter
    protected val app: Application = ApplicationProvider.getApplicationContext()
    protected abstract val expectedOrientation: Int

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        RescueScanner.factory = { RescueScanner(File(tmp.root, "storage")) }
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            SafetyLog.forContext(app).clear()
            Prefs.load(app).firstRunDone = true // first-run prompt has its own tests
        }
    }

    @After fun tearDown() {
        TestSupport.reset()
        RescueScanner.factory = { RescueScanner() }
        SettingsActivity.homeResolver = realResolver
        SettingsActivity.clipboardWriter = realWriter
        HomeButtonGate.resetForTest()
        io { SafetyLog.forContext(app).clear() }
    }

    protected fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    protected fun open(intent: Intent? = null): SettingsActivity {
        val c = Robolectric.buildActivity(SettingsActivity::class.java, intent ?: Intent())
        TestSupport.track(c)
        c.setup()
        TestSupport.idleMain()
        return c.get()
    }

    protected fun texts(v: View): List<TextView> =
        if (v is TextView) listOf(v)
        else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    protected fun find(a: SettingsActivity, text: String): TextView =
        texts(a.window.decorView).first { it.text.toString() == text }

    protected fun findContaining(a: SettingsActivity, part: String): TextView? =
        texts(a.window.decorView).firstOrNull { it.text.toString().contains(part) }

    protected fun click(a: SettingsActivity, label: String) {
        find(a, label).performClick()
        TestSupport.idleMain()
    }

    private fun aliasState() = app.packageManager.getComponentEnabledSetting(
        ComponentName(app, "app.songhome.launcher.HomeAlias")
    )

    private val problem = 0xFFFF5A5F.toInt()

    @Test fun layoutIsAScrollViewInTheCarOrientation() {
        val a = open()
        assertEquals(expectedOrientation, a.resources.configuration.orientation)
        assertTrue(a.window.decorView.let { texts(it).isNotEmpty() })
        val scroll = (a.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0)
        assertTrue(scroll is ScrollView)
    }

    @Test fun allSectionsAndRescueTextAreShown() {
        val a = open()
        for (t in listOf("Home screen", "Protection status", "Look", "Storage permission", "Music access", "Safety log")) {
            assertNotNull(t, texts(a.window.decorView).firstOrNull { it.text.toString() == t })
        }
        assertNotNull(find(a, "Needed for the USB rescue file."))
        assertEquals(
            "If Song Home ever gets stuck: put an empty file named RESTORE_BYD_HOME.txt on a USB drive, plug it in, " +
                "and restart the screen. BYD's home screen comes back.",
            texts(a.window.decorView).first { it.text.startsWith("If Song Home") }.text.toString()
        )
    }

    @Test fun shareRowIsInTheHomeScreenSection() {
        val a = open()
        assertNotNull(find(a, "Themes and backup"))
        assertNotNull(find(a, "Save your look, share it, back up everything to USB"))
    }

    @Test fun useBydHandsBack() {
        val a = open()
        click(a, "Use BYD home screen")
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, aliasState())
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
        assertTrue(findContaining(a, "switched off")!!.text.isNotEmpty())
    }

    @Test fun valetNeverHidesSettingsSafetyRows() {
        io {
            Prefs.load(app).apply {
                valetCards = Valet.CARD_CHOICES.map { it.first.name }.toSet()
                valetApps = setOf("com.whatsapp", "com.spotify.music", "com.android.settings", "com.android.chrome", "x.y", "z.w")
                valetOn = true
            }
        }
        Prefs.resetForTest()
        val a = open()
        for (t in listOf("Use BYD home screen", "Protection status", "Safety log", "Look", "Home screen options", "Style", "Personal")) {
            val v = texts(a.window.decorView).first { it.text.toString() == t }
            assertTrue("$t visible", visible(a, t))
            assertTrue("$t enabled", v.isEnabled)
        }
        for (b in listOf("Use BYD home screen", "Clear")) assertTrue(find(a, b).isEnabled)
        click(a, "Use BYD home screen")
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, aliasState())
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
    }

    @Test fun useSongHomeEnablesAndOpensHomeSettings() {
        HomeSwitch.handBackToByd(app, "x")
        shadowOf(app).clearNextStartedActivities()
        val a = open()
        click(a, "Use Song Home")
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
        assertEquals(Settings.ACTION_HOME_SETTINGS, shadowOf(a).nextStartedActivity.action)
    }

    @Test fun useSongHomeClearsTheSafetyLogFirst() {
        io {
            val log = SafetyLog.forContext(app)
            log.record(SafetyEvent(EventKind.FREEZE, System.currentTimeMillis() - 1000))
            log.record(SafetyEvent(EventKind.FREEZE, System.currentTimeMillis() - 500))
        }
        HomeSwitch.handBackToByd(app, "x")
        val a = open()
        click(a, "Use Song Home")
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
        assertEquals(emptyList<SafetyEvent>(), io { SafetyLog.forContext(app).events() })
    }

    /** M3: Use Song Home forgets Home's cached safe-mode decision along with the log. */
    @Test fun useSongHomeForgetsCachedSafeMode() {
        HomeSwitch.handBackToByd(app, "x")
        HomeActivity.cachedDecision = StartupState.SAFE_MODE
        click(open(), "Use Song Home")
        assertNull(HomeActivity.cachedDecision)
    }

    @Test fun clearForgetsCachedSafeMode() {
        io { SafetyLog.forContext(app).record(SafetyEvent(EventKind.FREEZE, System.currentTimeMillis() - 1000)) }
        HomeActivity.cachedDecision = StartupState.SAFE_MODE
        click(open(), "Clear")
        assertNull(HomeActivity.cachedDecision)
        assertEquals(emptyList<SafetyEvent>(), io { SafetyLog.forContext(app).events() })
    }

    @Test fun rescueFileBlockKeepsTheSafetyLog() {
        io { SafetyLog.forContext(app).record(SafetyEvent(EventKind.FREEZE, System.currentTimeMillis() - 1000)) }
        HomeSwitch.handBackToByd(app, "x")
        File(tmp.root, "storage/ABCD-1234").mkdirs()
        File(tmp.root, "storage/ABCD-1234/RESTORE_BYD_HOME.txt").writeText("")
        click(open(), "Use Song Home")
        assertEquals(1, io { SafetyLog.forContext(app).events() }.size)
    }

    @Test fun useSongHomeFallsBackToHomeIntentWhenNoHomeSettingsScreen() {
        HomeSwitch.handBackToByd(app, "x")
        val a = open()
        shadowOf(app).clearNextStartedActivities()
        shadowOf(app).checkActivities(true) // ACTION_HOME_SETTINGS is not resolvable
        click(a, "Use Song Home")
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
        val i = shadowOf(a).nextStartedActivity
        assertEquals(Intent.ACTION_MAIN, i.action)
        assertTrue(i.hasCategory(Intent.CATEGORY_HOME))
    }

    @Test fun rescueFileOnUsbBlocksEnabling() {
        HomeSwitch.handBackToByd(app, "x")
        File(tmp.root, "storage/ABCD-1234").mkdirs()
        File(tmp.root, "storage/ABCD-1234/restore_byd_home.txt").writeText("")
        val a = open()
        shadowOf(app).clearNextStartedActivities()
        click(a, "Use Song Home")
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
        assertNotNull(find(a, "Remove RESTORE_BYD_HOME.txt from the USB drive first"))
        assertNull(shadowOf(a).nextStartedActivity)
    }

    @Test fun storageStatusRedThenGreen() {
        val a = open()
        val status = find(a, "Not allowed") // first match: storage (listed before music)
        assertEquals(problem, status.currentTextColor)
        assertEquals(View.VISIBLE, find(a, "Grant").visibility)

        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        val b = open()
        val ok = texts(b.window.decorView).first { it.text.toString() == "Allowed" }
        assertEquals(Palette.accent, ok.currentTextColor)
        assertEquals(View.GONE, find(b, "Grant").visibility)
    }

    @Test fun grantRequestsStoragePermissionAndShowsAdbWhenPermanentlyDenied() {
        val a = open()
        val cmd = findContaining(a, SettingsActivity.ADB_GRANT_STORAGE)!!
        assertEquals("adb shell pm grant app.songhome.launcher android.permission.READ_EXTERNAL_STORAGE", cmd.text.toString())
        val adb = cmd.parent as View // the caption + command box is what shows and hides
        assertEquals(View.GONE, adb.visibility)
        assertTrue(cmd.isTextSelectable)
        assertEquals(View.TEXT_DIRECTION_LTR, cmd.textDirection)
        click(a, "Grant")
        val req = shadowOf(a).lastRequestedPermission
        assertArrayEquals(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), req.requestedPermissions)
        // "Don't ask again" / denied for good
        a.onRequestPermissionsResult(req.requestCode, req.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
        assertEquals(View.VISIBLE, adb.visibility)
    }

    @Test fun grantedAfterRequestHidesGrantButton() {
        val a = open()
        click(a, "Grant")
        val req = shadowOf(a).lastRequestedPermission
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        a.onRequestPermissionsResult(req.requestCode, req.requestedPermissions, intArrayOf(PackageManager.PERMISSION_GRANTED))
        assertEquals(View.GONE, find(a, "Grant").visibility)
    }

    @Test fun firstRunExtraAsksForPermissionOnce() {
        Prefs.get(app)!!.firstRunDone = false
        val a = open(Intent().putExtra(SettingsActivity.EXTRA_FIRST_RUN, true))
        assertNotNull(shadowOf(a).lastRequestedPermission)
        assertEquals(true, Prefs.get(app)!!.firstRunDone)

        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        val b = open(Intent().putExtra(SettingsActivity.EXTRA_FIRST_RUN, true))
        assertNull("already granted: no prompt", shadowOf(b).lastRequestedPermission)
    }

    @Test fun opensWithWrongTypedWallpaperMode() {
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putInt("wallpaperMode", 7).putLong("nightWallpaperPath", 1L).commit() }
        Prefs.resetForTest()
        assertNotNull(open())
    }

    @Test fun firstRunExtraInNewIntentAsksForPermission() {
        val c = TestSupport.track(Robolectric.buildActivity(SettingsActivity::class.java).setup())
        TestSupport.idleMain()
        assertNull(shadowOf(c.get()).lastRequestedPermission)
        c.newIntent(Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_FIRST_RUN, true))
        assertArrayEquals(
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE),
            shadowOf(c.get()).lastRequestedPermission.requestedPermissions
        )
    }

    @Test fun firstOpenFromOwnIconAlsoAsksAndRemembers() {
        Prefs.get(app)!!.firstRunDone = false
        val a = open() // no first-run extra: Settings was opened from its launcher icon
        assertArrayEquals(
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE),
            shadowOf(a).lastRequestedPermission.requestedPermissions
        )
        assertTrue(Prefs.get(app)!!.firstRunDone)
        val b = open()
        shadowOf(b).lastRequestedPermission.let { assertNull("only once", it) }
    }

    @Test fun firstOpenWithPermissionAlreadyGrantedDoesNotAsk() {
        Prefs.get(app)!!.firstRunDone = false
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        val a = open()
        assertNull(shadowOf(a).lastRequestedPermission)
        assertTrue(Prefs.get(app)!!.firstRunDone)
    }

    private fun visible(a: SettingsActivity, label: String) =
        texts(a.window.decorView).first { it.text.toString() == label }.let { t ->
            var v: View? = t
            while (v != null && v !== a.window.decorView) { if (v.visibility != View.VISIBLE) return false; v = v.parent as? View }
            true
        }

    @Test fun homeStateIsYourHomeScreenShowsOnlyUseByd() {
        val a = open() // our alias is the only HOME candidate
        assertNotNull(find(a, "Song Home is your home screen."))
        assertTrue(visible(a, "Use BYD home screen"))
        assertFalse(visible(a, "Use Song Home"))
    }

    @Test fun homeStateSwitchedOffShowsOnlyUseSongHome() {
        HomeSwitch.handBackToByd(app, "x")
        val a = open()
        assertNotNull(find(a, "Song Home is switched off."))
        assertFalse(visible(a, "Use BYD home screen"))
        assertTrue(visible(a, "Use Song Home"))
    }

    @Test fun homeStateNotChosenShowsOnlyUseSongHome() {
        SettingsActivity.homeResolver = { "com.byd.launcher" }
        val a = open()
        assertNotNull(find(a, "Song Home isn't chosen as your home screen yet."))
        assertFalse(visible(a, "Use BYD home screen"))
        assertTrue(visible(a, "Use Song Home"))
    }

    @Test fun byDHomeButtonVisibleWhileChecking() {
        val queue = ArrayDeque<Runnable>()
        Background.executor = java.util.concurrent.Executor { queue.addLast(it) } // check never finishes
        val a = open()
        assertTrue(visible(a, "Use BYD home screen"))
        assertTrue(queue.isNotEmpty())
    }

    @Test fun checkFailureShowsBothButtons() {
        SettingsActivity.homeResolver = { throw IllegalStateException("pm died") }
        val a = open()
        assertNotNull(find(a, "Couldn't check which home screen is active."))
        assertTrue(visible(a, "Use BYD home screen"))
        assertTrue(visible(a, "Use Song Home"))
    }

    @Test fun homeStateFollowsTheSwitchAfterClicks() {
        val a = open()
        click(a, "Use BYD home screen")
        SettingsActivity.homeResolver = { "com.byd.launcher" }
        TestSupport.idleMain()
        assertNotNull(find(a, "Song Home is switched off."))
        assertTrue(visible(a, "Use Song Home"))
        assertFalse(visible(a, "Use BYD home screen"))
    }

    @Test fun missingHomeSettingsExplainsClearDefaults() {
        HomeSwitch.handBackToByd(app, "x")
        val a = open()
        shadowOf(app).checkActivities(true)
        click(a, "Use Song Home")
        val m = findContaining(a, "Clear defaults")!!
        assertEquals(
            "If BYD's home screen opens instead of a list, go to Settings \u2192 Apps \u2192 BYD launcher \u2192 " +
                "Open by default \u2192 Clear defaults, then press Home and choose Song Home.",
            m.text.toString()
        )
        assertTrue(m.isTextSelectable)
        assertEquals(View.VISIBLE, m.visibility)
    }

    @Test fun lookControlsAreDisabledUntilPrefsLoad() {
        Prefs.resetForTest()
        val queue = ArrayDeque<Runnable>()
        Background.executor = java.util.concurrent.Executor { queue.addLast(it) }
        val a = open()
        val controls = listOf("Choose wallpaper", "Default wallpaper").map { find(a, it) } +
            Prefs.ACCENTS.map { findDescription(a, it.name) }
        assertTrue(controls.all { !it.isEnabled })
        while (queue.isNotEmpty()) { val r = queue.removeFirst(); Thread { r.run() }.apply { start(); join() } }
        TestSupport.idleMain()
        assertTrue(controls.all { it.isEnabled })
    }

    @Test fun settingsNoDiskIoOnMain() {
        val main = android.os.Looper.getMainLooper()
        val violations = java.util.concurrent.CopyOnWriteArrayList<android.os.strictmode.Violation>()
        val old = android.os.StrictMode.getThreadPolicy()
        android.os.StrictMode.setThreadPolicy(
            android.os.StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites()
                .penaltyListener({ it.run() }) { violations.add(it) }.build()
        )
        val onMain = java.util.concurrent.CopyOnWriteArrayList<String>()
        RescueScanner.factory = {
            object : RescueScanner(File(tmp.root, "storage")) {
                override fun findRescueFile(): File? {
                    if (android.os.Looper.myLooper() == main) onMain.add("rescueScan")
                    return super.findRescueFile()
                }
            }
        }
        SettingsActivity.homeResolver = {
            if (android.os.Looper.myLooper() == main) onMain.add("homeResolver")
            realResolver(it)
        }
        try {
            val a = open()
            click(a, "Use BYD home screen")
            click(a, "Use Song Home")
            click(a, "Clear")
            click(a, "Default wallpaper")
            click(a, "Grant")
        } finally {
            android.os.StrictMode.setThreadPolicy(old)
        }
        assertEquals(emptyList<String>(), onMain)
        assertEquals(emptyList<Any>(), violations)
    }

    @Test fun plainOpenDoesNotPrompt() {
        assertNull(shadowOf(open()).lastRequestedPermission)
    }

    private fun listenerSetting(enabled: Boolean) {
        Settings.Secure.putString(
            app.contentResolver, "enabled_notification_listeners",
            if (enabled) "app.songhome.launcher/app.songhome.launcher.media.MediaListenerService" else ""
        )
    }

    @Test fun musicAccessStatus() {
        listenerSetting(false)
        val a = open()
        val music = texts(a.window.decorView).filter { it.text == "Not allowed" }
        assertEquals("storage and music both red", 2, music.size)
        listenerSetting(true)
        val b = open()
        assertEquals(1, texts(b.window.decorView).count { it.text == "Allowed" })
        assertEquals(View.GONE, musicOpen(b).visibility)
    }

    /** The "Open" button on the Music access row (the Home screen options row has one too). */
    private fun musicOpen(a: SettingsActivity): TextView =
        texts(find(a, "Music access").parent.parent as ViewGroup).first { it.text.toString() == "Open" }

    @Test fun musicOpenLaunchesListenerSettings() {
        val a = open()
        musicOpen(a).performClick()
        TestSupport.idleMain()
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, shadowOf(a).nextStartedActivity.action)
        assertNotNull(findContaining(a, "cmd notification allow_listener"))
    }

    @Test fun missingListenerSettingsShowsAdbCommand() {
        val a = open()
        shadowOf(app).checkActivities(true)
        musicOpen(a).performClick()
        TestSupport.idleMain()
        val adb = findContaining(a, "cmd notification allow_listener")!!
        assertEquals(View.VISIBLE, adb.visibility)
        assertTrue(adb.isTextSelectable)
        assertTrue(adb.text.contains(
            "cmd notification allow_listener app.songhome.launcher/app.songhome.launcher.media.MediaListenerService"
        ))
    }

    private fun clip(): CharSequence? =
        (app.getSystemService(android.content.ClipboardManager::class.java)).primaryClip?.getItemAt(0)?.text

    /** The Copy button in the same row as the command text. */
    private fun copyNextTo(a: SettingsActivity, command: String): TextView {
        val cmd = findContaining(a, command)!!
        val row = cmd.parent as ViewGroup
        return texts(row).first { it.text.toString() == "Copy" }
    }

    private fun shown(v: View): Boolean {
        var x: View? = v
        while (x != null) { if (x.visibility != View.VISIBLE) return false; x = x.parent as? View }
        return true
    }

    @Test fun homeHintShownWithUseSongHome() {
        HomeSwitch.handBackToByd(app, "x")
        val a = open()
        assertTrue(shown(find(a, a.getString(SettingsActivity.HOME_HINT))))
        val cmd = find(a, SettingsActivity.ADB_SET_HOME)
        assertTrue(shown(cmd))
        assertTrue(cmd.isTextSelectable)
        assertTrue(shown(copyNextTo(a, SettingsActivity.ADB_SET_HOME)))

        SettingsActivity.homeResolver = { "com.byd.launcher" }
        HomeSwitch.enableOurHome(app)
        val b = open()
        assertTrue(shown(find(b, b.getString(SettingsActivity.HOME_HINT))))
        assertTrue(shown(copyNextTo(b, SettingsActivity.ADB_SET_HOME)))

        SettingsActivity.homeResolver = { throw IllegalStateException("pm died") }
        val c = open()
        assertTrue(shown(find(c, c.getString(SettingsActivity.HOME_HINT))))
        assertTrue(shown(find(c, SettingsActivity.ADB_SET_HOME)))
    }

    @Test fun homeHintHiddenWhenSongHomeIsHome() {
        SettingsActivity.homeResolver = { app.packageName }
        val a = open()
        assertFalse(shown(find(a, a.getString(SettingsActivity.HOME_HINT))))
        assertFalse(shown(find(a, SettingsActivity.ADB_SET_HOME)))
    }

    @Test fun copyHomeCommandPutsItOnClipboard() {
        HomeSwitch.handBackToByd(app, "x")
        val a = open()
        copyNextTo(a, SettingsActivity.ADB_SET_HOME).performClick()
        TestSupport.idleMain()
        assertEquals(SettingsActivity.ADB_SET_HOME, clip().toString())
        assertEquals("Copied", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test fun musicHintShownWhileNotGranted() {
        listenerSetting(false)
        val a = open()
        assertTrue(shown(find(a, a.getString(SettingsActivity.MUSIC_HINT))))
        assertTrue(shown(find(a, SettingsActivity.ADB_MUSIC)))
        assertTrue(shown(copyNextTo(a, SettingsActivity.ADB_MUSIC)))
    }

    @Test fun musicHintHiddenWhenGranted() {
        listenerSetting(true)
        val a = open()
        assertFalse(shown(find(a, a.getString(SettingsActivity.MUSIC_HINT))))
        assertFalse(shown(find(a, SettingsActivity.ADB_MUSIC)))
    }

    @Test fun copyMusicCommandPutsItOnClipboard() {
        listenerSetting(false)
        val a = open()
        copyNextTo(a, SettingsActivity.ADB_MUSIC).performClick()
        TestSupport.idleMain()
        assertEquals(SettingsActivity.ADB_MUSIC, clip().toString())
    }

    @Test fun widgetsSectionShowsGrantBindWithCopy() {
        val a = open()
        assertTrue(shown(find(a, "Widgets")))
        assertTrue(shown(find(a, a.getString(Widgets.SETTINGS_CAPTION))))
        val cmd = find(a, Widgets.ADB_GRANT_BIND)
        assertTrue(shown(cmd))
        assertTrue(cmd.isTextSelectable)
        copyNextTo(a, Widgets.ADB_GRANT_BIND).performClick()
        TestSupport.idleMain()
        assertEquals(Widgets.ADB_GRANT_BIND, clip().toString())
    }

    @Test fun copyFailureShowsCouldntCopy() {
        listenerSetting(false)
        val a = open()
        SettingsActivity.clipboardWriter = { _, _ -> throw IllegalStateException("no clipboard") }
        copyNextTo(a, SettingsActivity.ADB_MUSIC).performClick()
        TestSupport.idleMain()
        assertEquals("Couldn't copy. Type the command shown.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test fun openAndUseButtonsStillThere() {
        HomeSwitch.handBackToByd(app, "x")
        listenerSetting(false)
        val a = open()
        assertTrue(shown(find(a, "Use Song Home")))
        assertTrue(shown(find(a, "Open")))
    }

    @Test fun safetyLogCountsRecentAndTotalAndClears() {
        val now = System.currentTimeMillis()
        io {
            val log = SafetyLog.forContext(app)
            log.record(SafetyEvent(EventKind.FREEZE, now - 60_000))
            log.record(SafetyEvent(EventKind.CRASH, now - 120_000))
            log.record(SafetyEvent(EventKind.CRASH, now - 20 * 60_000))
            log.record(SafetyEvent(EventKind.CRASH, now + 3_600_000)) // clock skew: not recent
        }
        val a = open()
        assertNotNull(find(a, "2 in the last 10 minutes, 4 in total"))
        click(a, "Clear")
        assertNotNull(find(a, "0 in the last 10 minutes, 0 in total"))
        assertEquals(emptyList<SafetyEvent>(), io { SafetyLog.forContext(app).events() })
    }

    // ---- v0.9 Home button ---------------------------------------------------------------------
    private val hbGate = HomeButtonGate
    private fun secureA11y(): String? = Settings.Secure.getString(app.contentResolver, "enabled_accessibility_services")

    private fun addHome(pkg: String, cls: String) {
        val cn = ComponentName(pkg, cls)
        val info = android.content.pm.ActivityInfo().apply {
            packageName = pkg; name = cls; enabled = true
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg; enabled = true }
        }
        val spm = shadowOf(app.packageManager)
        spm.addOrUpdateActivity(info)
        spm.addIntentFilterForActivity(cn, android.content.IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT)
        })
    }

    private fun hbStatus(a: SettingsActivity): String = a.getString(R.string.hb_status_no_access).let { _ ->
        val ids = listOf(R.string.hb_status_no_access, R.string.hb_status_paused, R.string.hb_status_not_home,
            R.string.hb_status_safe_mode, R.string.hb_status_no_byd, R.string.hb_status_off)
        val all = texts(a.window.decorView).map { it.text.toString() }
        all.firstOrNull { t -> ids.any { t == a.getString(it) } || t.startsWith("Ready.") } ?: "<none> $all"
    }

    @Test fun homeButtonRowShownAndOffByDefault() {
        val a = open()
        val title = find(a, "Home button opens Song Home")
        assertNotNull(title)
        val sw = texts(a.window.decorView).filterIsInstance<android.widget.Switch>().first { it.text.toString() == "Home button opens Song Home" }
        assertFalse(sw.isChecked)
        assertNotNull(findContaining(a, "Needs accessibility access"))
    }

    @Test fun toggleStoresPref() {
        val a = open()
        val sw = texts(a.window.decorView).filterIsInstance<android.widget.Switch>().first { it.text.toString() == "Home button opens Song Home" }
        val v0 = Prefs.version
        sw.performClick(); TestSupport.idleMain()
        assertTrue(Prefs.get(app)!!.homeButtonRedirect)
        sw.performClick(); TestSupport.idleMain()
        assertFalse(Prefs.get(app)!!.homeButtonRedirect)
        assertEquals(v0, Prefs.version)
    }

    @Test fun statusOffWhenSwitchOffEvenIfConnected() {
        hbGate.connected = true
        SettingsActivity.homeResolver = { app.packageName }
        addHome("com.android.launcher3", "com.android.launcher3.Launcher")
        val a = open()
        assertEquals(a.getString(R.string.hb_status_off), hbStatus(a))
    }

    @Test fun statusLeavesOffWhenSwitchTurnedOn() {
        hbGate.connected = true
        SettingsActivity.homeResolver = { app.packageName }
        addHome("com.android.launcher3", "com.android.launcher3.Launcher")
        val a = open()
        val sw = texts(a.window.decorView).filterIsInstance<android.widget.Switch>().first { it.text.toString() == "Home button opens Song Home" }
        sw.performClick(); TestSupport.idleMain()
        assertTrue(hbStatus(a), hbStatus(a).startsWith("Ready."))
    }

    @Test fun statusNoAccessWhenServiceNotConnected() {
        Prefs.get(app)!!.homeButtonRedirect = true
        hbGate.connected = false
        val a = open()
        assertEquals(a.getString(R.string.hb_status_no_access), hbStatus(a))
    }

    @Test fun statusReadyShowsDetectedLauncher() {
        Prefs.get(app)!!.homeButtonRedirect = true
        hbGate.connected = true
        SettingsActivity.homeResolver = { app.packageName }
        addHome("com.android.launcher3", "com.android.launcher3.Launcher")
        val a = open()
        assertTrue(hbStatus(a), hbStatus(a).contains("com.android.launcher3"))
        assertTrue(hbStatus(a).startsWith("Ready."))
    }

    @Test fun statusNoBydWhenNoTarget() {
        Prefs.get(app)!!.homeButtonRedirect = true
        hbGate.connected = true
        SettingsActivity.homeResolver = { app.packageName }
        val a = open()
        assertEquals(a.getString(R.string.hb_status_no_byd), hbStatus(a))
    }

    @Test fun statusNotHomeAfterHandBack() {
        Prefs.get(app)!!.homeButtonRedirect = true
        hbGate.connected = true
        HomeSwitch.handBackToByd(app, "x")
        SettingsActivity.homeResolver = { "com.byd.launcher" }
        val a = open()
        assertEquals(a.getString(R.string.hb_status_not_home), hbStatus(a))
    }

    @Test fun statusSafeModeWithOneEvent() {
        Prefs.get(app)!!.homeButtonRedirect = true
        hbGate.connected = true
        SettingsActivity.homeResolver = { app.packageName }
        io { SafetyLog.forContext(app).record(SafetyEvent(EventKind.FREEZE, System.currentTimeMillis() - 1000)) }
        val a = open()
        assertEquals(a.getString(R.string.hb_status_safe_mode), hbStatus(a))
    }

    @Test fun statusPausedWhileBackedOff() {
        Prefs.get(app)!!.homeButtonRedirect = true
        hbGate.connected = true
        SettingsActivity.homeResolver = { app.packageName }
        var now = 1_000_000L
        hbGate.clock = { now }
        val p = hbGate.policy
        p.targets = setOf(HomeTarget("com.byd.l", setOf("com.byd.l.Main")))
        p.onWindowStateChanged("com.maps", "com.maps.Main", now - 10)
        val g = p.onWindowStateChanged("com.byd.l", "com.byd.l.Main", now)
        assertTrue(p.shouldRedirect(g, now + 400, Conditions(true, true, true, true)))
        p.onWindowStateChanged("com.maps", "com.maps.Main", now + 500)
        p.onWindowStateChanged("com.byd.l", "com.byd.l.Main", now + 1000) // fights back within FIGHT_MS
        assertTrue(p.backedOff(now + 1100))
        now += 1100
        val a = open()
        assertEquals(a.getString(R.string.hb_status_paused), hbStatus(a))
    }

    @Test fun openAccessibilitySettingsStartsIntent() {
        val a = open()
        click(a, "Open accessibility settings")
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(a).nextStartedActivity.action)
        assertNull(secureA11y())
    }

    @Test fun openAccessibilityBlockedShowsHint() {
        val a = open()
        val hint = a.getString(R.string.hb_blocked)
        assertFalse(shown(find(a, hint)))
        shadowOf(app).checkActivities(true)
        click(a, "Open accessibility settings")
        assertTrue(shown(find(a, hint)))
    }

    @Test fun adbCommandsShownWithCopy() {
        val a = open()
        val h = HomeButtonGate
        for (c in listOf(h.ADB_A11Y_CHECK, h.ADB_A11Y_ON, h.ADB_A11Y_ENABLE, h.ADB_A11Y_OFF)) {
            assertTrue(c, shown(find(a, c)))
        }
        assertNotNull(findContaining(a, "keep it"))
        for (c in listOf(h.ADB_A11Y_ON, h.ADB_A11Y_CHECK, h.ADB_A11Y_OFF)) {
            copyNextTo(a, c).performClick()
            TestSupport.idleMain()
            assertEquals(c, clip().toString())
            assertEquals("Copied", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        }
        assertNull(secureA11y())
    }

    @Test fun settingsNeverTouchesSecureSettings() {
        Settings.Secure.putString(app.contentResolver, "enabled_accessibility_services", "x/y")
        val a = open()
        val sw = texts(a.window.decorView).filterIsInstance<android.widget.Switch>().first { it.text.toString() == "Home button opens Song Home" }
        sw.performClick(); TestSupport.idleMain()
        click(a, "Open accessibility settings")
        copyNextTo(a, HomeButtonGate.ADB_A11Y_ON).performClick()
        TestSupport.idleMain()
        assertEquals("x/y", secureA11y())
    }

    @Test fun versionIsShown() {
        val a = open()
        assertNotNull(find(a, "Song Home version 0.9.0"))
    }

    @Test fun accentChoiceIsSavedAndSetsPalette() {
        val a = open()
        findDescription(a, "Teal").performClick()
        assertEquals(0xFF1FC7B6.toInt(), Prefs.get(app)!!.accent)
        assertEquals(0xFF1FC7B6.toInt(), Palette.accent)
    }

    private fun seek(a: SettingsActivity) = findDescription(a, "Card transparency") as android.widget.SeekBar

    @Test fun sliderShowsCurrentValueAndPersists() {
        Prefs.get(app)!!.cardTransparency = 40
        val a = open()
        val bar = seek(a)
        assertEquals(18, bar.max)
        assertEquals(8, bar.progress)
        assertNotNull(find(a, "Card transparency  40%"))
        bar.progress = 12
        assertNotNull(find(a, "Card transparency  60%"))
        val fld = android.widget.SeekBar::class.java.getDeclaredField("mOnSeekBarChangeListener").apply { isAccessible = true }
        (fld.get(bar) as android.widget.SeekBar.OnSeekBarChangeListener).onStopTrackingTouch(bar)
        assertEquals(60, Prefs.get(app)!!.cardTransparency)
        assertEquals(Palette.alphaForTransparency(60), Palette.cardAlpha)
    }

    @Test fun sliderDisabledUntilPrefsLoad() {
        Prefs.resetForTest()
        val queue = ArrayDeque<Runnable>()
        Background.executor = java.util.concurrent.Executor { queue.addLast(it) }
        val a = open()
        val bar = seek(a)
        assertFalse(bar.isEnabled)
        while (queue.isNotEmpty()) { val r = queue.removeFirst(); Thread { r.run() }.apply { start(); join() } }
        TestSupport.idleMain()
        assertTrue(bar.isEnabled)
    }

    @Test fun styleRowOpensStyleScreen() {
        val a = open()
        assertNotNull(find(a, "Card corners, glow, shadow, fonts, icons, day and night"))
        shadowOf(a).clearNextStartedActivities()
        // The "Open" button on the Style row (the row's label sits in its first child).
        val styleLabel = find(a, "Style")
        val row = styleLabel.parent.parent as ViewGroup
        val open = texts(row).first { it.text.toString() == "Open" }
        open.performClick()
        TestSupport.idleMain()
        assertEquals(StyleActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
    }

    @Test fun personalRowOpensScreen() {
        val a = open()
        assertNotNull(find(a, "Greeting, quotes, timer, idle clock, valet mode"))
        shadowOf(a).clearNextStartedActivities()
        val label = find(a, "Personal")
        val row = label.parent.parent as ViewGroup
        texts(row).first { it.text.toString() == "Open" }.performClick()
        TestSupport.idleMain()
        assertEquals(PersonalActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
    }

    @Test fun lockedSettingsSafetyControlsStillWork() {
        io { Prefs.load(app) }
        Prefs.resetForTest()
        TestSupport.syncBackground()
        io { Prefs.load(app) }
        Prefs.get(app)!!.layoutLocked = true
        Lock.setPin(app, "1234") {}
        TestSupport.idleMain()
        assertTrue(Prefs.get(app)!!.hasPin)
        val a = open()
        assertTrue(find(a, "Use BYD home screen").isEnabled)
        assertTrue(find(a, "Home screen options").isEnabled)
        assertTrue(find(a, "Style").isEnabled)
        click(a, "Use BYD home screen")
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, aliasState())
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
        click(a, "Clear")
        assertNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog())
    }

    @Test fun languageChipsShown() {
        val a = open()
        assertNotNull(find(a, "System"))
        assertNotNull(find(a, "English"))
        assertNotNull(find(a, "العربية"))
        assertNotNull(find(a, "123"))
        assertNotNull(find(a, "١٢٣"))
    }

    @Test fun choosingArabicRecreatesInArabic() {
        val c = Robolectric.buildActivity(SettingsActivity::class.java).also { TestSupport.track(it) }.setup()
        TestSupport.idleMain()
        click(c.get(), "العربية") // Lang.save runs on Background (synchronous here), then recreate() posts to main
        TestSupport.idleMain()
        assertEquals(Lang.Choice.AR, Lang.choice())
        val a = c.get() // Robolectric recreate() builds a new instance inside the controller
        assertNotNull(find(a, "إعدادات Song Home"))
        assertEquals(android.view.View.LAYOUT_DIRECTION_RTL, a.window.decorView.layoutDirection)
    }

    @Test fun languageSectionVisibleWhenLockedAndInValet() {
        io { Prefs.load(app) }
        Prefs.resetForTest()
        TestSupport.syncBackground()
        io { Prefs.load(app) }
        Prefs.get(app)!!.layoutLocked = true
        Prefs.get(app)!!.valetOn = true
        val a = open()
        assertTrue(find(a, "العربية").isShown || find(a, "العربية").visibility == android.view.View.VISIBLE)
        assertTrue(find(a, "English").isEnabled)
    }

    @Test fun homeOptionsRowOpensScreen() {
        val a = open()
        assertNotNull(find(a, "Pages, gestures, dock, app list, lock"))
        shadowOf(a).clearNextStartedActivities()
        val label = find(a, "Home screen options")
        val row = label.parent.parent as ViewGroup
        texts(row).first { it.text.toString() == "Open" }.performClick()
        TestSupport.idleMain()
        assertEquals(HomeOptionsActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
    }

    @Test fun defaultWallpaperClearsThePath() {
        Prefs.get(app)!!.setWallpaper("/data/x/wallpaper", isVideo = false)
        val a = open()
        assertNotNull(find(a, "A picture is set."))
        click(a, "Default wallpaper")
        assertNull(Prefs.get(app)!!.wallpaperPath)
        assertNotNull(find(a, "Using the default background."))
    }

    @Test fun sceneShowsAnimatedText() {
        Prefs.get(app)!!.setWallpaperMode("scene:aurora")
        val a = open()
        assertNotNull(find(a, "An animated background is set."))
    }

    @Test fun slideshowShowsSlideshowText() {
        Prefs.get(app)!!.setWallpaperMode("slideshow")
        val a = open()
        assertNotNull(find(a, "A slideshow is set."))
    }

    @Test fun defaultWallpaperClearsVideoToo() {
        Prefs.get(app)!!.setWallpaper("/data/x/wallpaper.mp4", isVideo = true)
        Prefs.get(app)!!.videoDisabled = true
        val a = open()
        assertNotNull(find(a, "Video couldn't be played — choose another wallpaper"))
        click(a, "Default wallpaper")
        assertNull(Prefs.get(app)!!.wallpaperPath)
        assertFalse(Prefs.get(app)!!.wallpaperIsVideo)
        assertFalse(Prefs.get(app)!!.videoDisabled)
        assertNotNull(find(a, "Using the default background."))
    }

    @Test fun workingVideoShowsVideoIsSet() {
        Prefs.get(app)!!.setWallpaper("/data/x/wallpaper.mp4", isVideo = true)
        val a = open()
        assertNotNull(find(a, "A video is set."))
        assertNull(findContaining(a, "couldn't be played"))
    }

    private val smoother = "Smoother video (uses less power)"

    private fun smootherSwitch(a: SettingsActivity) = find(a, smoother) as android.widget.Switch

    @Test fun smootherSwitchHiddenForPhotoWallpaper() {
        Prefs.get(app)!!.setWallpaper("/data/x/wallpaper", isVideo = false)
        val a = open()
        assertFalse(smootherSwitch(a).isShown)
        click(a, "Default wallpaper")
        assertFalse("default background: still hidden", smootherSwitch(a).isShown)
    }

    @Test fun smootherSwitchShownForVideoAndPersists() {
        Prefs.get(app)!!.setWallpaper("/data/x/wallpaper.mp4", isVideo = true)
        val a = open()
        val sw = smootherSwitch(a)
        assertEquals("Smoother video (uses less power)", sw.text.toString())
        assertTrue(sw.isShown)
        assertTrue(sw.isEnabled)
        assertFalse("off by default", sw.isChecked)
        sw.performClick()
        TestSupport.idleMain()
        assertTrue(sw.isChecked)
        assertTrue(Prefs.get(app)!!.smootherVideo)
        io { assertTrue(app.getSharedPreferences(Prefs.NAME, 0).getBoolean("smootherVideo", false)) }
        // reopening shows the stored value
        val b = open()
        assertTrue(smootherSwitch(b).isChecked)
        smootherSwitch(b).performClick()
        assertFalse(Prefs.get(app)!!.smootherVideo)
        // a new photo pick hides it again
        Prefs.get(app)!!.setWallpaper("/data/x/wallpaper", isVideo = false)
        val c = open()
        assertFalse(smootherSwitch(c).isShown)
    }

    @Test fun smootherSwitchSavesWithoutAClick() {
        Prefs.get(app)!!.setWallpaper("/data/x/wallpaper.mp4", isVideo = true)
        val a = open()
        val sw = smootherSwitch(a)
        // a thumb drag calls setChecked and never performClick
        sw.isChecked = true
        TestSupport.idleMain()
        assertTrue(Prefs.get(app)!!.smootherVideo)
        sw.isChecked = false
        TestSupport.idleMain()
        assertFalse(Prefs.get(app)!!.smootherVideo)
    }

    @Test fun smootherSwitchDisabledUntilPrefsLoad() {
        Prefs.resetForTest()
        val queue = ArrayDeque<Runnable>()
        Background.executor = java.util.concurrent.Executor { queue.addLast(it) }
        val a = open()
        assertFalse(smootherSwitch(a).isShown)
        while (queue.isNotEmpty()) { val r = queue.removeFirst(); Thread { r.run() }.apply { start(); join() } }
        TestSupport.idleMain()
        assertFalse("no wallpaper set: hidden", smootherSwitch(a).isShown)
    }

    @Test fun chooseWallpaperOpensThePicker() {
        val a = open()
        click(a, "Choose wallpaper")
        val i = shadowOf(a).nextStartedActivityForResult.intent
        assertEquals("app.songhome.launcher.settings.WallpaperPickerActivity", i.component!!.className)
    }

    @Test fun newIntentKeepsOneInstanceAndRefreshes() {
        var calls = 0
        val a = open()
        TestSupport.idleMain()
        SettingsActivity.homeResolver = { calls++; "app.songhome.launcher" }
        val c = TestSupport.track(Robolectric.buildActivity(SettingsActivity::class.java).setup())
        val before = calls
        c.newIntent(Intent(app, SettingsActivity::class.java)).pause().resume()
        TestSupport.idleMain()
        assertTrue("home status recomputed", calls > before)
        assertNotNull(a)
    }

    private fun findDescription(a: SettingsActivity, d: String): View {
        fun walk(v: View): View? {
            if (v.contentDescription == d) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))?.let { return it }
            return null
        }
        return walk(a.window.decorView)!!
    }

    @Test fun hijriSwitchStoresPref() {
        val a = open()
        val sw = find(a, "Hijri date on the clock") as android.widget.Switch
        assertTrue(sw.isEnabled)
        assertTrue(sw.isChecked)
        sw.performClick()
        TestSupport.idleMain()
        assertFalse(Prefs.get(app)!!.showHijri)
    }

    @Test fun hijriAdjustButtonsStorePref() {
        val a = open()
        assertTrue(findContaining(a, "Use this if the date differs from Jordan's official calendar.") != null)
        click(a, "+1")
        assertEquals(1, Prefs.get(app)!!.hijriAdjust)
        click(a, "\u22121")
        assertEquals(-1, Prefs.get(app)!!.hijriAdjust)
        click(a, "0")
        assertEquals(0, Prefs.get(app)!!.hijriAdjust)
    }

    @Test fun hijriAdjustShowsCurrentFilled() {
        Prefs.get(app)!!.hijriAdjust = 1
        val a = open()
        assertTrue(find(a, "+1").isSelected)
        assertFalse(find(a, "0").isSelected)
    }
}

@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class SettingsActivityLandscapeTest : SettingsActivityTestBase() {
    override val expectedOrientation = Configuration.ORIENTATION_LANDSCAPE
}

@Config(sdk = [29], qualifiers = "w720dp-h1280dp-port-hdpi")
class SettingsActivityPortraitTest : SettingsActivityTestBase() {
    override val expectedOrientation = Configuration.ORIENTATION_PORTRAIT
}
