package app.songhome.launcher

import android.app.Application
import android.content.res.Configuration
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.RescueScanner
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HeavyGateTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val queue = ArrayDeque<() -> Unit>()
    private val log = ArrayList<String>()

    @Before fun setUp() {
        TestSupport.reset()
        Background.executor = Executor { r -> queue.addLast { r.run() } }
        NowPlaying.factory = { FakeMediaSource() }
        UsbRescue.resetForTest()
        HomeActivity.resetForTest()
        HomeActivity.verdictProvider = { Verdict.NORMAL }
        HomeActivity.background = { queue.addLast(it) }
        RescueScanner.factory = { RescueScanner(File(tmp.root, "storage")) }
        io { SafetyLog.forContext(app).clear() }
    }

    @After fun tearDown() {
        TestSupport.reset()
        NowPlaying.factory = { NowPlaying(it) }
        HomeActivity.resetForTest()
        HomeActivity.verdictProvider = { ctx ->
            SafetyPolicy.verdict(SafetyLog.forContext(ctx).events(), System.currentTimeMillis())
        }
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        RescueScanner.factory = { RescueScanner() }
        io { SafetyLog.forContext(app).clear() }
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun runBackground() {
        while (queue.isNotEmpty()) {
            val t = queue.removeFirst()
            Thread { t() }.apply { start(); join() }
            shadowOf(Looper.getMainLooper()).idle()
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun started(): ActivityController<HomeActivity> =
        TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).create().start())

    private fun register(a: HomeActivity) =
        a.whenHeavyFeaturesAllowed({ log.add("allowed") }, { log.add("denied") })

    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    @Test fun normalAllowsImmediately() {
        val a = started().get()
        runBackground()
        register(a)
        assertEquals(listOf("allowed"), log)
    }

    @Test fun safeModeDeniesImmediately() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val a = started().get()
        runBackground()
        register(a)
        assertEquals(listOf("denied"), log)
        advance(5_000)
        assertEquals(listOf("denied"), log)
    }

    @Test fun pendingDecidedNormalWithin2sAllows() {
        val a = started().get()
        register(a)
        assertTrue(log.isEmpty())
        advance(1_000)
        runBackground()
        assertEquals(listOf("allowed"), log)
        advance(5_000)
        assertEquals(listOf("allowed"), log)
    }

    @Test fun pendingTimeoutDeniesThenLateNormalAllows() {
        val a = started().get()
        register(a)
        advance(HomeActivity.HEAVY_GATE_TIMEOUT_MS - 1)
        assertTrue(log.isEmpty())
        advance(1)
        assertEquals(listOf("denied"), log)
        runBackground()
        assertEquals(listOf("denied", "allowed"), log)
        assertEquals(StartupState.NORMAL, a.startupState)
    }

    @Test fun stoppedInstanceNeverCalled() {
        val c = started()
        val a = c.get()
        register(a)
        c.stop()
        advance(5_000)
        runBackground()
        assertTrue(log.isEmpty())
        // registering while stopped is ignored too
        register(a)
        assertTrue(log.isEmpty())
    }

    @Test fun destroyedInstanceNeverCalled() {
        val c = started()
        register(c.get())
        c.stop().destroy()
        advance(5_000)
        runBackground()
        assertTrue(log.isEmpty())
    }

    @Test fun reRegisterAfterRestartWorks() {
        val c = started()
        val a = c.get()
        runBackground()
        register(a)
        c.stop()
        c.start()
        register(a)
        assertEquals(listOf("allowed", "allowed"), log)
    }

    @Test fun bannerTapAllowsAfterSafeMode() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val a = started().get()
        runBackground()
        register(a)
        assertEquals(listOf("denied"), log)
        a.findViewById<View>(R.id.safe_banner).performClick()
        assertEquals(listOf("denied", "allowed"), log)
        a.findViewById<View>(R.id.safe_banner).performClick()
        assertEquals(listOf("denied", "allowed"), log)
    }

    @Test fun pendingThenSafeModeDeniesOnceAndNeverAllows() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val a = started().get()
        register(a)
        runBackground()
        advance(5_000)
        assertEquals(listOf("denied"), log)
    }
}
