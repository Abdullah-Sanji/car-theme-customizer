package app.songhome.launcher

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.res.Configuration
import android.os.Looper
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
import org.robolectric.android.controller.ActivityController
import java.io.File

@RunWith(RobolectricTestRunner::class)
abstract class HomeActivityTestBase {
    @get:Rule val tmp = TemporaryFolder()
    protected val app: Application = ApplicationProvider.getApplicationContext()
    protected abstract val expectedOrientation: Int

    private val queue = ArrayDeque<() -> Unit>()
    private var verdictCalls = 0

    @Before fun setUp() {
        UsbRescue.resetForTest()
        HomeActivity.resetForTest()
        verdictCalls = 0
        HomeActivity.verdictProvider = { verdictCalls++; Verdict.NORMAL }
        HomeActivity.background = { queue.addLast(it) } // nothing runs until runBackground()
        RescueScanner.factory = { RescueScanner(File(tmp.root, "storage")) }
        io { SafetyLog.forContext(app).clear() }
    }

    @After fun tearDown() {
        HomeActivity.resetForTest()
        HomeActivity.verdictProvider = { ctx ->
            SafetyPolicy.verdict(SafetyLog.forContext(ctx).events(), System.currentTimeMillis())
        }
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        RescueScanner.factory = { RescueScanner() }
        io { SafetyLog.forContext(app).clear() }
    }

    /** Disk IO off the main thread, like production (the app runs main-thread StrictMode with penaltyDeath). */
    protected fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    /** Runs queued background tasks on a real helper thread, then delivers their main-thread posts. */
    private fun runBackground() {
        while (queue.isNotEmpty()) {
            val t = queue.removeFirst()
            Thread { t() }.apply { start(); join() }
            shadowOf(Looper.getMainLooper()).idle()
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun create(): ActivityController<HomeActivity> =
        Robolectric.buildActivity(HomeActivity::class.java).create()
    private fun banner(a: HomeActivity) = a.findViewById<View>(R.id.safe_banner)

    @Test fun aliasDisabledFinishesWithoutShowing() {
        HomeSwitch.handBackToByd(app, "x")
        shadowOf(app).clearNextStartedActivities()
        val a = create().get()
        assertTrue(a.isFinishing)
        assertNull(a.findViewById<View>(R.id.safe_banner))
        val started = shadowOf(a).nextStartedActivity
        assertEquals(Intent.ACTION_MAIN, started.action)
        assertTrue(started.hasCategory(Intent.CATEGORY_HOME))
        assertTrue(queue.isEmpty())
    }

    @Test fun startsPendingWithoutBanner() {
        val a = create().get()
        assertEquals(StartupState.PENDING, a.startupState)
        assertFalse(a.safeMode)
        assertEquals(View.GONE, banner(a).visibility)
    }

    @Test fun lateSafeModeShowsBanner() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val a = create().get()
        runBackground()
        assertTrue(a.safeMode)
        assertEquals(View.VISIBLE, banner(a).visibility)
        assertEquals(
            "Safe mode: Song Home recovered from a problem. Tap to return to normal.",
            (banner(a) as TextView).text.toString()
        )
    }

    @Test fun lateNormalKeepsNoBanner() {
        val a = create().get()
        runBackground()
        assertEquals(StartupState.NORMAL, a.startupState)
        assertEquals(View.GONE, banner(a).visibility)
    }

    @Test fun lateHandBackHandsBackAndFinishes() {
        HomeActivity.verdictProvider = { Verdict.HAND_BACK }
        val a = create().get()
        assertFalse(a.isFinishing)
        runBackground()
        assertTrue(a.isFinishing)
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
    }

    @Test fun throwingVerdictIsSafeMode() {
        HomeActivity.verdictProvider = { throw IllegalStateException("boom") }
        val a = create().get()
        runBackground()
        assertTrue(a.safeMode)
    }

    @Test fun resultAppliedToRecreatedInstanceNotOld() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val c = create().start().resume()
        val old = c.get()
        var oldCalls = 0
        old.onStartupDecided { oldCalls++ }
        c.recreate()
        val new = c.get()
        assertNotSame(old, new)
        runBackground()
        assertTrue(new.safeMode)
        assertEquals(View.VISIBLE, banner(new).visibility)
        assertEquals(StartupState.PENDING, old.startupState)
        assertEquals(0, oldCalls)
    }

    @Test fun recreateWhilePendingComputesOnlyOnce() {
        var calls = 0
        HomeActivity.verdictProvider = { calls++; Verdict.NORMAL }
        val c = create().start().resume()
        c.recreate()
        runBackground()
        assertEquals(1, calls)
        assertEquals(StartupState.NORMAL, c.get().startupState)
    }

    @Test fun cachedDecisionReusedOnRecreate() {
        var calls = 0
        HomeActivity.verdictProvider = { calls++; Verdict.SAFE_MODE }
        val c = create().start().resume()
        runBackground()
        c.recreate()
        val new = c.get()
        assertTrue("applied synchronously", new.safeMode)
        assertEquals(View.VISIBLE, banner(new).visibility)
        runBackground()
        assertEquals(1, calls)
    }

    @Test fun bannerTapClearsLogWhenNotHandBack() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        io { SafetyLog.forContext(app).record(SafetyEvent(EventKind.FREEZE, System.currentTimeMillis())) }
        val a = create().get()
        runBackground()
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE } // still one problem
        banner(a).performClick()
        assertEquals("hidden immediately", View.GONE, banner(a).visibility)
        assertFalse(a.safeMode)
        assertEquals(StartupState.NORMAL, HomeActivity.cachedDecision)
        runBackground()
        assertEquals(emptyList<SafetyEvent>(), io { SafetyLog.forContext(app).events() })
        assertFalse(a.isFinishing)
    }

    @Test fun bannerTapWithHandBackVerdictHandsBackAndKeepsLog() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        io { SafetyLog.forContext(app).record(SafetyEvent(EventKind.FREEZE, System.currentTimeMillis())) }
        val a = create().get()
        runBackground()
        HomeActivity.verdictProvider = { Verdict.HAND_BACK } // a second problem arrived meanwhile
        banner(a).performClick()
        runBackground()
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
        assertTrue(a.isFinishing)
        assertEquals(1, io { SafetyLog.forContext(app).events() }.size)
    }

    @Test fun rescueFinishesCurrentInstanceAfterRotation() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        File(tmp.root, "storage/ABCD-1234").mkdirs()
        File(tmp.root, "storage/ABCD-1234/restore_byd_home.TXT").writeText("x")
        val c = create().start().resume()
        val old = c.get()
        c.recreate()
        val new = c.get()
        runBackground()
        assertTrue(new.isFinishing)
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
        assertNotSame(old, new)
    }

    @Test fun noRescueFileKeepsActivity() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        val a = create().get()
        runBackground()
        assertFalse(a.isFinishing)
    }

    @Test fun onStartupDecidedFiresOnceAndImmediatelyIfDecided() {
        val a = create().get()
        val seen = ArrayList<StartupState>()
        a.onStartupDecided { seen.add(it) }
        assertTrue(seen.isEmpty())
        runBackground()
        assertEquals(listOf(StartupState.NORMAL), seen)
        a.onStartupDecided { seen.add(it) }
        assertEquals(listOf(StartupState.NORMAL, StartupState.NORMAL), seen)
        banner(a).performClick() // no-op tap on a hidden banner must not re-fire either
        assertEquals(2, seen.size)
    }

    @Test fun backPressDoesNothing() {
        val a = create().get()
        a.onBackPressed()
        assertFalse(a.isFinishing)
    }

    @Test fun inflatesInExpectedOrientation() {
        val a = create().get()
        assertEquals(expectedOrientation, a.resources.configuration.orientation)
        assertNotNull(a.findViewById<View>(R.id.card_area))
        assertNotNull(banner(a))
    }
}

@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class HomeActivityLandscapeTest : HomeActivityTestBase() {
    override val expectedOrientation = Configuration.ORIENTATION_LANDSCAPE
}

@Config(sdk = [29], qualifiers = "w720dp-h1280dp-port-hdpi")
class HomeActivityPortraitTest : HomeActivityTestBase() {
    override val expectedOrientation = Configuration.ORIENTATION_PORTRAIT
}
