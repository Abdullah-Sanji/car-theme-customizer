package app.songhome.launcher.timer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.settings.Prefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class TimersTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val t0 = 1_000_000_000L
    private val MIN = 60_000L
    private lateinit var prefs: Prefs
    private lateinit var timers: Timers

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    @Before fun setUp() {
        TestSupport.reset()
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit() }
        prefs = io { Prefs.load(app) }
        timers = Timers { prefs }
    }

    @After fun tearDown() = TestSupport.reset()

    @Test fun startStoresEndAndDuration() {
        assertEquals(TimerState.Idle, timers.state("a", t0))
        timers.start("a", 15, t0)
        assertEquals(TimerState.Running(900_000), timers.state("a", t0))
        assertEquals(TimerState.Running(600_000), timers.state("a", t0 + 5 * MIN))
    }

    @Test fun survivesNewPrefsInstance() {
        timers.start("a", 30, t0)
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().commit() }
        Prefs.resetForTest()
        val again = io { Prefs.load(app) }
        assertEquals(TimerState.Running(25 * MIN), Timers { again }.state("a", t0 + 5 * MIN))
    }

    @Test fun doneAfterEnd() {
        timers.start("a", 15, t0)
        assertEquals(TimerState.Running(1), timers.state("a", t0 + 15 * MIN - 1))
        assertEquals(TimerState.Done, timers.state("a", t0 + 15 * MIN))
        assertEquals(TimerState.Done, timers.state("a", t0 + 5 * 60 * MIN))
    }

    @Test fun addFiveExtendsCappedAt10h() {
        timers.start("a", 15, t0)
        timers.addFive("a", t0)
        assertEquals(TimerState.Running(20 * MIN), timers.state("a", t0))
        repeat(200) { timers.addFive("a", t0) }
        assertEquals(TimerState.Running(10 * 60 * MIN), timers.state("a", t0))
    }

    @Test fun clearReturnsIdle() {
        timers.start("a", 15, t0)
        timers.start("b", 30, t0)
        timers.clear("a")
        assertEquals(TimerState.Idle, timers.state("a", t0))
        assertEquals(TimerState.Running(30 * MIN), timers.state("b", t0))
    }

    @Test fun corruptJsonIsNoTimers() {
        prefs.timers = "{not json"
        assertEquals(TimerState.Idle, timers.state("a", t0))
        timers.start("a", 1, t0)
        assertEquals(TimerState.Running(MIN), timers.state("a", t0))
        prefs.timers = "[1,2]"
        assertEquals(TimerState.Idle, timers.state("a", t0))
        prefs.timers = "{\"a\":{\"end\":\"x\"}}"
        assertEquals(TimerState.Idle, timers.state("a", t0))
    }

    @Test fun clockBackwardsClampedToDuration() {
        timers.start("a", 15, t0)
        assertEquals(TimerState.Running(15 * MIN), timers.state("a", t0 - 60 * MIN))
    }

    @Test fun customClamped1to180() {
        timers.start("a", 0, t0)
        assertEquals(TimerState.Running(MIN), timers.state("a", t0))
        timers.start("a", 999, t0)
        assertEquals(TimerState.Running(180 * MIN), timers.state("a", t0))
        timers.start("a", -5, t0)
        assertEquals(TimerState.Running(MIN), timers.state("a", t0))
    }

    @Test fun pruneDropsUnknownIds() {
        timers.start("a", 15, t0)
        timers.start("b", 15, t0)
        timers.prune(setOf("b"))
        assertEquals(TimerState.Idle, timers.state("a", t0))
        assertEquals(TimerState.Running(15 * MIN), timers.state("b", t0))
    }

    @Test fun staleDoneEntriesDropOnNextStart() {
        timers.start("old", 1, t0)
        timers.start("b", 1, t0 + 48 * 60 * MIN)
        assertEquals(TimerState.Idle, timers.state("old", t0 + 48 * 60 * MIN))
        assertTrue(prefs.timers.contains("\"b\""))
    }

    @Test fun notLoadedPrefsIsIdleAndStartIsIgnored() {
        val none = Timers { null }
        none.start("a", 5, t0)
        assertEquals(TimerState.Idle, none.state("a", t0))
    }
}
