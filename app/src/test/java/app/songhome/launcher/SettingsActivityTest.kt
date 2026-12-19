package app.songhome.launcher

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
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.Palette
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
    protected val app: Application = ApplicationProvider.getApplicationContext()
    protected abstract val expectedOrientation: Int

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        RescueScanner.factory = { RescueScanner(File(tmp.root, "storage")) }
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            SafetyLog.forContext(app).clear()
            Prefs.load(app)
        }
    }

    @After fun tearDown() {
        TestSupport.reset()
        RescueScanner.factory = { RescueScanner() }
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

    @Test fun useBydHandsBack() {
        val a = open()
        click(a, "Use BYD home screen")
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, aliasState())
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
        assertTrue(findContaining(a, "switched off")!!.text.isNotEmpty())
    }

    @Test fun useSongHomeEnablesAndOpensHomeSettings() {
        HomeSwitch.handBackToByd(app, "x")
        shadowOf(app).clearNextStartedActivities()
        val a = open()
        click(a, "Use Song Home")
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
        assertEquals(Settings.ACTION_HOME_SETTINGS, shadowOf(a).nextStartedActivity.action)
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
        val adb = findContaining(a, "adb shell pm grant app.songhome.launcher android.permission.READ_EXTERNAL_STORAGE")!!
        assertEquals(View.GONE, adb.visibility)
        assertTrue(adb.isTextSelectable)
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
        val a = open(Intent().putExtra(SettingsActivity.EXTRA_FIRST_RUN, true))
        assertNotNull(shadowOf(a).lastRequestedPermission)
        assertEquals(true, Prefs.get(app)!!.firstRunDone)

        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        val b = open(Intent().putExtra(SettingsActivity.EXTRA_FIRST_RUN, true))
        assertNull("already granted: no prompt", shadowOf(b).lastRequestedPermission)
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
        assertEquals(View.GONE, find(b, "Open").visibility)
    }

    @Test fun musicOpenLaunchesListenerSettings() {
        val a = open()
        click(a, "Open")
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, shadowOf(a).nextStartedActivity.action)
        assertEquals(View.GONE, findContaining(a, "adb shell cmd notification")!!.visibility)
    }

    @Test fun missingListenerSettingsShowsAdbCommand() {
        val a = open()
        shadowOf(app).checkActivities(true)
        click(a, "Open")
        val adb = findContaining(a, "cmd notification allow_listener")!!
        assertEquals(View.VISIBLE, adb.visibility)
        assertTrue(adb.isTextSelectable)
        assertTrue(adb.text.contains(
            "cmd notification allow_listener app.songhome.launcher/app.songhome.launcher.media.MediaListenerService"
        ))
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

    @Test fun versionIsShown() {
        val a = open()
        assertNotNull(find(a, "Song Home version 0.1"))
    }

    @Test fun accentChoiceIsSavedAndSetsPalette() {
        val a = open()
        findDescription(a, "Teal").performClick()
        assertEquals(0xFF1FC7B6.toInt(), Prefs.get(app)!!.accent)
        assertEquals(0xFF1FC7B6.toInt(), Palette.accent)
    }

    @Test fun defaultWallpaperClearsThePath() {
        Prefs.get(app)!!.wallpaperPath = "/data/x/wallpaper"
        val a = open()
        assertNotNull(find(a, "A picture is set."))
        click(a, "Default wallpaper")
        assertNull(Prefs.get(app)!!.wallpaperPath)
        assertNotNull(find(a, "Using the default background."))
    }

    @Test fun chooseWallpaperOpensThePicker() {
        val a = open()
        click(a, "Choose wallpaper")
        val i = shadowOf(a).nextStartedActivityForResult.intent
        assertEquals("app.songhome.launcher.settings.WallpaperPickerActivity", i.component!!.className)
    }

    private fun findDescription(a: SettingsActivity, d: String): View {
        fun walk(v: View): View? {
            if (v.contentDescription == d) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))?.let { return it }
            return null
        }
        return walk(a.window.decorView)!!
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
