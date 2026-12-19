package app.songhome.launcher

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.safety.EventKind
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.SafetyEvent
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.safety.SafetyPolicy
import app.songhome.launcher.safety.UsbRescue
import app.songhome.launcher.safety.Verdict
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
abstract class HomeActivityTestBase {
    @get:Rule val tmp = TemporaryFolder()
    protected val app: Application = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        UsbRescue.resetForTest()
        HomeActivity.verdictProvider = { Verdict.NORMAL }
        HomeActivity.background = { it() } // run inline so tests are deterministic
        RescueScanner.factory = { RescueScanner(File(tmp.root, "storage")) }
        io { SafetyLog.forContext(app).clear() }
    }

    @After fun tearDown() {
        HomeActivity.verdictProvider = { ctx ->
            SafetyPolicy.verdict(
                SafetyLog.forContext(ctx).events(), System.currentTimeMillis()
            )
        }
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        RescueScanner.factory = { RescueScanner() }
        io { SafetyLog.forContext(app).clear() }
    }

    /** The app runs main-thread StrictMode (penaltyDeath); test setup disk IO goes off-thread like production. */
    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun create() = Robolectric.buildActivity(HomeActivity::class.java).create()
    private fun banner(a: HomeActivity) = a.findViewById<View>(R.id.safe_banner)

    @Test fun aliasDisabledFinishesWithoutShowing() {
        HomeSwitch.handBackToByd(app, "x")
        shadowOf(app).clearNextStartedActivities()
        val a = create().get()
        assertTrue(a.isFinishing)
        assertNull("layout must not be inflated", a.findViewById<View>(R.id.safe_banner))
        val started = shadowOf(a).nextStartedActivity
        assertEquals(Intent.ACTION_MAIN, started.action)
        assertTrue(started.hasCategory(Intent.CATEGORY_HOME))
    }

    @Test fun handBackVerdictDisablesAliasAndFinishes() {
        HomeActivity.verdictProvider = { Verdict.HAND_BACK }
        val a = create().get()
        assertTrue(a.isFinishing)
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
    }

    @Test fun safeModeVerdictShowsBanner() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val a = create().get()
        assertFalse(a.isFinishing)
        assertTrue(a.safeMode)
        assertEquals(View.VISIBLE, banner(a).visibility)
        assertEquals(
            "Safe mode: Song Home recovered from a problem. Tap to return to normal.",
            (banner(a) as TextView).text.toString()
        )
    }

    @Test fun normalVerdictHidesBanner() {
        val a = create().get()
        assertFalse(a.isFinishing)
        assertFalse(a.safeMode)
        assertEquals(View.GONE, banner(a).visibility)
    }

    @Test fun bannerTapClearsLogAndHides() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        io { SafetyLog.forContext(app).record(SafetyEvent(EventKind.FREEZE, System.currentTimeMillis())) }
        val a = create().get()
        banner(a).performClick()
        assertEquals(View.GONE, banner(a).visibility)
        assertFalse(a.safeMode)
        assertEquals(emptyList<SafetyEvent>(), io { SafetyLog.forContext(app).events() })
        assertFalse(a.isFinishing)
    }

    @Test fun slowVerdictTimesOutToSafeMode() {
        HomeActivity.verdictProvider = { Thread.sleep(3000); Verdict.NORMAL }
        val t0 = System.nanoTime()
        val a = create().get()
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("waited $ms ms", ms < 2000)
        assertTrue(a.safeMode)
        assertEquals(View.VISIBLE, banner(a).visibility)
    }

    @Test fun throwingVerdictIsSafeMode() {
        HomeActivity.verdictProvider = { throw IllegalStateException("boom") }
        assertTrue(create().get().safeMode)
    }

    @Test fun rescueFileFinishesActivity() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        
        File(tmp.root, "storage/ABCD-1234").mkdirs()
        File(tmp.root, "storage/ABCD-1234/restore_byd_home.TXT").writeText("x")
        val a = create().get()
        assertTrue(a.isFinishing)
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
    }

    @Test fun noRescueFileKeepsActivity() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        assertFalse(create().get().isFinishing)
    }

    @Test fun backPressDoesNothing() {
        val a = create().get()
        a.onBackPressed()
        assertFalse(a.isFinishing)
    }

    @Test fun inflatesInPortraitAndLandscape() {
        val a = create().get()
        assertNotNull(a.findViewById<View>(R.id.card_area))
        assertNotNull(banner(a))
    }

    @Test fun recreateKeepsWorking() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val c = create().start().resume()
        c.recreate()
        assertEquals(View.VISIBLE, banner(c.get()).visibility)
    }
}

@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class HomeActivityLandscapeTest : HomeActivityTestBase()

@Config(sdk = [29], qualifiers = "w720dp-h1280dp-port-hdpi")
class HomeActivityPortraitTest : HomeActivityTestBase()
